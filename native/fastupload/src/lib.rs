//! vc283 fast-upload proof engine.
//!
//! A second, separate Telegram login (its own auth key, created on the
//! phone by QR confirmation from the existing TDLib session) uploads
//! file parts over parallel media-only MTProto connections and sends
//! the final message itself with `messages.sendMedia`. TDLib remains
//! the app's source of truth and reconciles the landed message.
//!
//! Hard rules baked in here:
//! - The TDLib auth key is never read, copied, or reused. This engine
//!   only ever holds the key it generated itself during QR login.
//! - The session blob is handed back to Kotlin after every operation
//!   and stored there encrypted with an Android Keystore key. This
//!   crate never writes the session (or the key) to disk and never
//!   logs it. `Debug` is never derived on session-bearing types.
//! - Upload lanes use the home DC main endpoints from
//!   `help.getConfig`, one TCP connection per lane, running no
//!   RPC other than connection init and `upload.saveFilePart` /
//!   `upload.saveBigFilePart`. vc288 official-source check:
//!   TDLib upload pool sets allow_media_only=false, Telegram
//!   Android upload connections take regular addresses only,
//!   Desktop upload shift is not a media cluster — media_only
//!   is a download preference, and DC1/3/5 offer none (Pranto
//!   vc287: fail-closed NO_MEDIA_ONLY_ENDPOINT). Media-only
//!   endpoints remain only a last-resort fallback; the kind
//!   used is named in the marker and DONE log.
//! - Progress counts server-acknowledged bytes only.
//! - `FLOOD_WAIT_X` / `FLOOD_PREMIUM_WAIT_X` are honoured per part
//!   and surfaced to the caller, never spun through.

use std::collections::{HashMap, VecDeque};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr, SocketAddrV4, SocketAddrV6};
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use grammers_client::sender::{ConnectionParams, NoRetries, SenderPool};
use grammers_client::session::types::{DcOption, PeerId, PeerInfo, UpdateState, UpdatesState};
use grammers_client::session::{BoxFuture, Session, SessionData};
use grammers_client::{Client, InvocationError};
use grammers_mtsender::{connect_with_auth, generate_temp_auth_key, Sender, ServerAddr};
use sha1::{Digest as _, Sha1};
use grammers_tl_types as tl;
use md5::{Digest, Md5};

pub const DEVICE_MODEL: &str = "Pranto Drive Upload";
pub const PART_SIZE: usize = 512 * 1024;
/// vc286 official-parity window: official Telegram Android keeps
/// an 8 MiB in-flight budget = 16 parts of 512 KiB over 4 upload
/// connections, refilled on every ack. Our lanes setting maps to
/// connections; each connection pipelines this many parts, so the
/// default 4 connections hold 16 parts in flight. Before vc286 a
/// lane held exactly 1 unacked part (grammers invoke awaited the
/// ack), capping throughput at lanes*512KiB/ack-cycle.
pub const WINDOW_PER_CONNECTION: usize = 4;
/// vc290 official pacing: total in-flight budget 16 parts
/// (8 MiB), lanes 4 free / 8 Premium. vc289 ran 8 lanes x 4
/// = 32 in flight on a free account and hit repeated
/// FLOOD_WAIT whole-file freezes (~18.5MB bursts, 15-17s waits).
pub const MAX_IN_FLIGHT: usize = 16;
pub const MAX_LANES_FREE: usize = 4;
pub const MAX_LANES_PREMIUM: usize = 8;

/// (lanes, window per connection, in-flight cap) for a request.
/// User setting respected within the official cap.
pub fn pacing(requested: usize, _premium: bool, remaining_parts: usize) -> (usize, usize, usize) {
    // vc293 Telegraph parity: 8 upload connections x window 2
    // = 16 in flight on a free account (seen FileUploadOperation
    // uploadConnectionsCount=8, maxRequestsCount=16, 512 KiB).
    let cap = MAX_LANES_PREMIUM;
    let lanes = sanitize_lanes(requested as i32).min(cap).min(remaining_parts);
    let window = if lanes == 0 { WINDOW_PER_CONNECTION } else {
        (MAX_IN_FLIGHT / lanes).clamp(1, WINDOW_PER_CONNECTION)
    };
    let in_flight = (lanes * window).min(MAX_IN_FLIGHT).min(remaining_parts);
    (lanes, window, in_flight)
}
pub const BIG_FILE_THRESHOLD: u64 = 10 * 1024 * 1024;
const MAX_PART_ATTEMPTS: u32 = 12;
const MAX_FLOOD_WAITS: u32 = 30;
/// A single flood wait longer than the executor stall watchdog
/// (180 s) must not park a lane silently: fail pre-send so the
/// TDLib fallback (which handles flood) runs; resume is saved.
const MAX_FLOOD_WAIT_SECONDS: u64 = 180;
const LANE_CONNECT_TIMEOUT: Duration = Duration::from_secs(30);
/// vc287 checker D1: whole engagement phase (resolve peer +
/// getConfig + lane connect/init) must finish well inside the
/// executor 180 s stall watchdog, or a decline becomes a
/// failed upload instead of a Normal fallback.
const ENGAGEMENT_BUDGET: Duration = Duration::from_secs(100);
const LANE_PART_TIMEOUT: Duration = Duration::from_secs(60);
/// Main-pool RPCs must never wedge the upload mutex or logout:
/// every invoke on the main session is bounded (Watcher2 HIGH1).
const MAIN_RPC_TIMEOUT: Duration = Duration::from_secs(30);
const SEND_MEDIA_TIMEOUT: Duration = Duration::from_secs(60);
const LOGOUT_TIMEOUT: Duration = Duration::from_secs(15);

// ---------------------------------------------------------------------
// Session storage: in-memory only, exported as an opaque blob that
// Kotlin encrypts with Android Keystore. Never written by this crate.
// ---------------------------------------------------------------------

pub struct BlobSession(Mutex<SessionData>);

impl BlobSession {
    fn new(data: SessionData) -> Self {
        Self(Mutex::new(data))
    }
    fn snapshot(&self) -> SessionData {
        let guard = self.0.lock().unwrap();
        SessionData {
            home_dc: guard.home_dc,
            dc_options: guard.dc_options.clone(),
            peer_infos: HashMap::new(),
            updates_state: UpdatesState::default(),
        }
    }
}

#[derive(Debug)]
pub struct BlobSessionError;
impl std::fmt::Display for BlobSessionError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "blob session lock poisoned")
    }
}
impl std::error::Error for BlobSessionError {}

impl Session for BlobSession {
    type Error = BlobSessionError;
    fn home_dc_id(&self) -> Result<i32, Self::Error> {
        Ok(self.0.lock().map_err(|_| BlobSessionError)?.home_dc)
    }
    fn set_home_dc_id(&self, dc_id: i32) -> BoxFuture<'_, Result<(), Self::Error>> {
        Box::pin(async move {
            self.0.lock().map_err(|_| BlobSessionError)?.home_dc = dc_id;
            Ok(())
        })
    }
    fn dc_option(&self, dc_id: i32) -> Result<Option<DcOption>, Self::Error> {
        Ok(self
            .0
            .lock()
            .map_err(|_| BlobSessionError)?
            .dc_options
            .get(&dc_id)
            .cloned())
    }
    fn set_dc_option(&self, dc_option: &DcOption) -> BoxFuture<'_, Result<(), Self::Error>> {
        let dc_option = dc_option.clone();
        Box::pin(async move {
            self.0
                .lock()
                .map_err(|_| BlobSessionError)?
                .dc_options
                .insert(dc_option.id, dc_option);
            Ok(())
        })
    }
    fn peer(&self, peer: PeerId) -> BoxFuture<'_, Result<Option<PeerInfo>, Self::Error>> {
        Box::pin(async move {
            Ok(self
                .0
                .lock()
                .map_err(|_| BlobSessionError)?
                .peer_infos
                .get(&peer)
                .cloned())
        })
    }
    fn cache_peer(&self, peer: PeerInfo) -> BoxFuture<'_, Result<(), Self::Error>> {
        Box::pin(async move {
            self.0
                .lock()
                .map_err(|_| BlobSessionError)?
                .peer_infos
                .insert(peer.id(), peer);
            Ok(())
        })
    }
    fn updates_state(&self) -> BoxFuture<'_, Result<UpdatesState, Self::Error>> {
        Box::pin(async move {
            Ok(self
                .0
                .lock()
                .map_err(|_| BlobSessionError)?
                .updates_state
                .clone())
        })
    }
    fn set_update_state(&self, update: UpdateState) -> BoxFuture<'_, Result<(), Self::Error>> {
        Box::pin(async move {
            let mut guard = self.0.lock().map_err(|_| BlobSessionError)?;
            match update {
                UpdateState::All(state) => guard.updates_state = state,
                UpdateState::Primary { pts, date, seq } => {
                    guard.updates_state.pts = pts;
                    guard.updates_state.date = date;
                    guard.updates_state.seq = seq;
                }
                UpdateState::Secondary { qts } => guard.updates_state.qts = qts,
                UpdateState::Channel { id, pts } => {
                    if let Some(ch) = guard.updates_state.channels.iter_mut().find(|c| c.id == id)
                    {
                        ch.pts = pts;
                    } else {
                        guard
                            .updates_state
                            .channels
                            .push(grammers_client::session::types::ChannelState { id, pts });
                    }
                }
            }
            Ok(())
        })
    }
}

/// Blob format v1: magic, home_dc, then each DC option with its auth
/// key. Peer cache and update state are deliberately not persisted:
/// peers are re-resolved per upload and this login never consumes
/// updates, so neither is needed across restarts.
pub fn serialize_session(data: &SessionData) -> Vec<u8> {
    let mut out = Vec::with_capacity(16 + data.dc_options.len() * 300);
    out.extend_from_slice(b"PDFU1");
    out.extend_from_slice(&data.home_dc.to_le_bytes());
    let mut options: Vec<&DcOption> = data.dc_options.values().collect();
    options.sort_by_key(|o| o.id);
    out.extend_from_slice(&(options.len() as u32).to_le_bytes());
    for option in options {
        out.extend_from_slice(&option.id.to_le_bytes());
        out.extend_from_slice(&option.ipv4.ip().octets());
        out.extend_from_slice(&option.ipv4.port().to_le_bytes());
        out.extend_from_slice(&option.ipv6.ip().octets());
        out.extend_from_slice(&option.ipv6.port().to_le_bytes());
        match &option.auth_key {
            Some(key) => {
                out.push(1);
                out.extend_from_slice(key);
            }
            None => out.push(0),
        }
    }
    out
}

pub fn deserialize_session(bytes: &[u8]) -> Option<SessionData> {
    let mut pos = 0usize;
    fn take2<'a>(bytes: &'a [u8], pos: &mut usize, n: usize) -> Option<&'a [u8]> {
        if *pos + n > bytes.len() {
            return None;
        }
        let slice = &bytes[*pos..*pos + n];
        *pos += n;
        Some(slice)
    }
    if take2(bytes, &mut pos, 5)? != b"PDFU1" {
        return None;
    }
    let home_dc = i32::from_le_bytes(take2(bytes, &mut pos, 4)?.try_into().ok()?);
    let count = u32::from_le_bytes(take2(bytes, &mut pos, 4)?.try_into().ok()?) as usize;
    if count > 64 {
        return None;
    }
    let mut dc_options = HashMap::new();
    for _ in 0..count {
        let id = i32::from_le_bytes(take2(bytes, &mut pos, 4)?.try_into().ok()?);
        let v4: [u8; 4] = take2(bytes, &mut pos, 4)?.try_into().ok()?;
        let p4 = u16::from_le_bytes(take2(bytes, &mut pos, 2)?.try_into().ok()?);
        let v6: [u8; 16] = take2(bytes, &mut pos, 16)?.try_into().ok()?;
        let p6 = u16::from_le_bytes(take2(bytes, &mut pos, 2)?.try_into().ok()?);
        let has_key = take2(bytes, &mut pos, 1)?[0];
        let auth_key = if has_key == 1 {
            let key: [u8; 256] = take2(bytes, &mut pos, 256)?.try_into().ok()?;
            Some(key)
        } else if has_key == 0 {
            None
        } else {
            return None;
        };
        dc_options.insert(
            id,
            DcOption {
                id,
                ipv4: SocketAddrV4::new(Ipv4Addr::from(v4), p4),
                ipv6: SocketAddrV6::new(Ipv6Addr::from(v6), p6, 0, 0),
                auth_key,
            },
        );
    }
    if pos != bytes.len() || dc_options.is_empty() {
        return None;
    }
    Some(SessionData {
        home_dc,
        dc_options,
        peer_infos: HashMap::new(),
        updates_state: UpdatesState::default(),
    })
}

// ---------------------------------------------------------------------
// Pure helpers (unit-tested on host)
// ---------------------------------------------------------------------

pub fn sanitize_lanes(lanes: i32) -> usize {
    match lanes {
        1 => 1,
        2 => 2,
        8 => 8,
        _ => 4,
    }
}

/// vc286 guardian D2: never spawn more lanes than parts still
/// queued. A resumed upload with 2 parts left must not open 4
/// sockets and claim 4 lanes / 16 in flight; lanes cap at the
/// remaining queue (0 when nothing remains, no marker fires).
pub fn capped_lanes(requested: usize, remaining_parts: usize) -> usize {
    sanitize_lanes(requested as i32).min(remaining_parts)
}

/// vc286 guardian D2: the marker's in-flight count is the real
/// ceiling, min(live lanes x window, parts remaining), so a
/// 2-part resume reads 2 in flight, never 8 or 16.
pub fn in_flight_cap(live_lanes: usize, remaining_parts: usize) -> usize {
    (live_lanes * WINDOW_PER_CONNECTION).min(remaining_parts)
}

/// vc286 guardian D1: transport-dead sweep. Parts still
/// enqueued (rx present) count one more attempt; a part whose
/// RPC error already counted its attempt has rx == None by
/// then, but it must STILL be checked for exhaustion, or a
/// part erroring every reconnect loops forever past
/// MAX_PART_ATTEMPTS. Exhausted if ANY in-flight part is at
/// the cap, regardless of rx.
fn sweep_transport_dead<'a>(
    parts: impl Iterator<Item = (&'a mut u32, bool)>,
) -> bool {
    let mut exhausted = false;
    for (attempts, enqueued) in parts {
        if enqueued {
            *attempts += 1;
        }
        if *attempts >= MAX_PART_ATTEMPTS {
            exhausted = true;
        }
    }
    exhausted
}

pub fn part_count(size: u64) -> usize {
    if size == 0 {
        return 1;
    }
    size.div_ceil(PART_SIZE as u64) as usize
}

pub fn part_len(size: u64, index: usize) -> usize {
    let offset = index as u64 * PART_SIZE as u64;
    if offset >= size {
        return 0;
    }
    ((size - offset).min(PART_SIZE as u64)) as usize
}

/// TDLib channel chat id (-100xxxxxxxxxx) to bare channel id.
/// Returns None for Saved Messages / non-channel ids.
pub fn bare_channel_id(tdlib_chat_id: i64) -> Option<i64> {
    if tdlib_chat_id < -1_000_000_000_000 {
        Some(-tdlib_chat_id - 1_000_000_000_000)
    } else {
        None
    }
}

pub fn base64url_nopad(bytes: &[u8]) -> String {
    const TABLE: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for chunk in bytes.chunks(3) {
        let b = [chunk[0], *chunk.get(1).unwrap_or(&0), *chunk.get(2).unwrap_or(&0)];
        let n = ((b[0] as u32) << 16) | ((b[1] as u32) << 8) | b[2] as u32;
        out.push(TABLE[(n >> 18) as usize & 63] as char);
        out.push(TABLE[(n >> 12) as usize & 63] as char);
        if chunk.len() > 1 {
            out.push(TABLE[(n >> 6) as usize & 63] as char);
        }
        if chunk.len() > 2 {
            out.push(TABLE[n as usize & 63] as char);
        }
    }
    out
}

/// Parse FLOOD_WAIT_X / FLOOD_PREMIUM_WAIT_X style names. grammers
/// strips digits into RpcError::value, so callers pass both.
pub fn flood_wait_seconds(name: &str, value: Option<u32>) -> Option<(u64, bool)> {
    let premium = name == "FLOOD_PREMIUM_WAIT";
    if premium || name == "FLOOD_WAIT" {
        value.map(|v| (v as u64, premium))
    } else {
        None
    }
}

fn random_i64() -> i64 {
    let mut buf = [0u8; 8];
    if let Ok(mut f) = File::open("/dev/urandom") {
        if f.read_exact(&mut buf).is_ok() {
            let v = i64::from_le_bytes(buf);
            if v != 0 {
                return v;
            }
        }
    }
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0x9e3779b97f4a7c15);
    (nanos ^ ((std::process::id() as u64) << 32)) as i64
}

/// Resume state persisted by Kotlin between attempts. Identity fields
/// (size/mtime/name/chat/random_id) are checked Kotlin-side before a
/// resume blob is handed back; Rust re-validates geometry here.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ResumeState {
    pub file_id: i64,
    pub total_parts: usize,
    pub acked: Vec<bool>,
}

pub fn parse_resume(json: &str, size: u64) -> Option<ResumeState> {
    // Tiny hand parser for our own flat JSON shape; no serde dep.
    let get_i64 = |key: &str| -> Option<i64> {
        let pat = format!("\"{key}\":");
        let start = json.find(&pat)? + pat.len();
        let rest = json[start..].trim_start();
        let end = rest
            .find(|c: char| !(c.is_ascii_digit() || c == '-'))
            .unwrap_or(rest.len());
        rest[..end].parse().ok()
    };
    let file_id = get_i64("fileId")?;
    let total_parts = get_i64("totalParts")? as usize;
    let part_size = get_i64("partSize")? as usize;
    let stored_size = get_i64("size")? as u64;
    if part_size != PART_SIZE || stored_size != size || total_parts != part_count(size) {
        return None;
    }
    let acked_pat = "\"acked\":\"";
    let start = json.find(acked_pat)? + acked_pat.len();
    let end = json[start..].find('"')? + start;
    let acked_str = &json[start..end];
    if acked_str.len() != total_parts || !acked_str.chars().all(|c| c == '0' || c == '1') {
        return None;
    }
    Some(ResumeState {
        file_id,
        total_parts,
        acked: acked_str.chars().map(|c| c == '1').collect(),
    })
}

pub fn resume_json(
    file_id: i64,
    size: u64,
    mtime_ms: i64,
    name: &str,
    chat_id: i64,
    random_id: i64,
    acked: &[bool],
) -> String {
    let acked_str: String = acked.iter().map(|a| if *a { '1' } else { '0' }).collect();
    let escaped = name.replace('\\', "\\\\").replace('"', "\\\"");
    format!(
        "{{\"fileId\":{file_id},\"partSize\":{PART_SIZE},\"totalParts\":{},\"size\":{size},\"mtime\":{mtime_ms},\"name\":\"{escaped}\",\"chatId\":{chat_id},\"randomId\":{random_id},\"acked\":\"{acked_str}\"}}",
        acked.len()
    )
}

// ---------------------------------------------------------------------
// Engine
// ---------------------------------------------------------------------

pub trait ProgressSink: Send + Sync {
    fn on_acked(&self, acked_bytes: u64, total_bytes: u64, part_index: usize, total_parts: usize);
    fn on_resume_state(&self, json: &str);
    fn on_wait(&self, seconds: u64, premium: bool, waiting_lanes: usize, total_lanes: usize);
    /// vc286: fired once, after every lane socket connect+init
    /// attempt resolved and at least one lane is live. The FAST
    /// marker is emitted from here, never before sockets exist,
    /// and names the ACTUAL live lane count.
    fn on_lanes_live(
        &self,
        _lanes_alive: usize,
        _lanes_requested: usize,
        _window: usize,
        _in_flight_cap: usize,
        _endpoint_kind: &str,
    ) {}
}


// vc295 Telegraph initConnection params parity (deep REA seen):
// JSON object keys data/installer/package_id (non-empty only),
// tz_offset number, perf_cat number; flags bit1 via Some(params).
pub fn init_params_value(encoded: &str) -> Option<tl::enums::Jsonvalue> {
    let parts: Vec<&str> = encoded.split('|').collect();
    if parts.len() < 5 { return None; }
    let mut value = Vec::new();
    let mut push_str = |key: &str, v: &str| {
        if !v.is_empty() {
            value.push(tl::enums::JsonobjectValue::JsonObjectValue(
                tl::types::JsonObjectValue {
                    key: key.into(),
                    value: tl::enums::Jsonvalue::JsonString(
                        tl::types::JsonString { value: v.into() }),
                }));
        }
    };
    push_str("data", parts[4]);
    push_str("installer", parts[2]);
    push_str("package_id", parts[3]);
    if let Ok(tz) = parts[0].parse::<f64>() {
        value.push(tl::enums::JsonobjectValue::JsonObjectValue(
            tl::types::JsonObjectValue {
                key: "tz_offset".into(),
                value: tl::enums::Jsonvalue::JsonNumber(
                    tl::types::JsonNumber { value: tz }),
            }));
    }
    if let Ok(perf) = parts[1].parse::<f64>() {
        value.push(tl::enums::JsonobjectValue::JsonObjectValue(
            tl::types::JsonObjectValue {
                key: "perf_cat".into(),
                value: tl::enums::Jsonvalue::JsonNumber(
                    tl::types::JsonNumber { value: perf }),
            }));
    }
    Some(tl::enums::Jsonvalue::JsonObject(
        tl::types::JsonObject { value }))
}

// vc295: Telegraph temp keys are long-lived/shared, not fresh
// per upload. Cache bound temp key in-process keyed by perm
// auth key id + dc, reuse while >1h validity remains.
static TEMP_KEY_CACHE: OnceLock<Mutex<Option<(i64, i32, [u8; 256], i64)>>> =
    OnceLock::new();
fn temp_key_cache() -> &'static Mutex<Option<(i64, i32, [u8; 256], i64)>> {
    TEMP_KEY_CACHE.get_or_init(|| Mutex::new(None))
}
// vc295 checker D2: a rejected cached temp key must not poison
// every later upload; clear on lane-connect failure so the
// next upload rebinds fresh.
fn clear_temp_key_cache() {
    *temp_key_cache().lock().unwrap() = None;
}

pub struct Engine {
    runtime: tokio::runtime::Runtime,
    session: Arc<BlobSession>,
    client: Client,
    handle: grammers_client::sender::SenderPoolHandle,
    api_id: i32,
    api_hash: String,
    device_model: String,
    system_version: String,
    app_version: String,
    init_params: String,
    cancel: Arc<AtomicBool>,
}

static ENGINE: OnceLock<Mutex<Option<Arc<Engine>>>> = OnceLock::new();

fn engine_slot() -> &'static Mutex<Option<Arc<Engine>>> {
    ENGINE.get_or_init(|| Mutex::new(None))
}

pub fn current_engine() -> Option<Arc<Engine>> {
    engine_slot().lock().unwrap().clone()
}

impl Engine {
    pub fn open(
        session_bytes: Option<&[u8]>,
        api_id: i32,
        api_hash: String,
        device_model: String,
        system_version: String,
        app_version: String,
        init_params: String,
    ) -> Result<Arc<Engine>, String> {
        let data = match session_bytes {
            Some(bytes) if !bytes.is_empty() => {
                deserialize_session(bytes).ok_or_else(|| "ERROR:BAD_SESSION_BLOB".to_string())?
            }
            _ => SessionData::default(),
        };
        let session = Arc::new(BlobSession::new(data));
        let params = ConnectionParams {
            device_model: device_model.clone(),
            system_version: system_version.clone(),
            app_version: app_version.clone(),
            system_lang_code: "en".into(),
            lang_code: "en".into(),
            init_params: init_params.clone(),
            // NoRetries: flood waits must surface to our per-part
            // handler with evidence, not sleep silently in the pool.
            retry_policy: Box::new(NoRetries),
            ..Default::default()
        };
        let pool = SenderPool::with_configuration(Arc::clone(&session), api_id, params);
        let handle = pool.handle.thin.clone();
        let client = Client::new(pool.handle.clone());
        let runtime = tokio::runtime::Builder::new_multi_thread()
            // vc286: 4 workers so pipelined lanes (socket IO +
            // JNI ack callbacks) do not stall sibling lanes on
            // the old 2-thread runtime (audit secondary #5).
            .worker_threads(4)
            .enable_all()
            .build()
            .map_err(|e| format!("ERROR:RUNTIME:{e}"))?;
        let runner = pool.runner;
        let mut updates = pool.updates;
        runtime.spawn(async move {
            runner.run().await;
        });
        // Drain updates so the bounded channel never back-pressures
        // the runner. This login consumes no updates; QR completion
        // is detected by re-exporting the login token.
        runtime.spawn(async move {
            while updates.recv().await.is_some() {}
        });
        let engine = Arc::new(Engine {
            runtime,
            session,
            client,
            handle,
            api_id,
            api_hash,
            device_model,
            system_version,
            app_version,
            init_params,
            cancel: Arc::new(AtomicBool::new(false)),
        });
        // Replacing the engine must not leak the old sender pool:
        // quit it; its runtime drops when in-flight calls release
        // their Arc. Fresh-session enable relies on replacement.
        let old = engine_slot()
            .lock()
            .unwrap()
            .replace(Arc::clone(&engine));
        if let Some(old) = old {
            old.handle.quit();
        }
        Ok(engine)
    }

    pub fn close() {
        if let Some(engine) = engine_slot().lock().unwrap().take() {
            engine.handle.quit();
        }
    }

    pub fn session_bytes(&self) -> Vec<u8> {
        serialize_session(&self.session.snapshot())
    }

    fn block_on<F: std::future::Future>(&self, fut: F) -> F::Output {
        self.runtime.block_on(fut)
    }

    /// One QR step. Returns TOKEN:<base64url> (internal only: Kotlin
    /// passes it straight to TDLib confirmQrCodeAuthentication, it is
    /// never shown, logged, or opened as a deeplink), SUCCESS:<id>,
    /// or ERROR:<name>. Migration to the account DC is handled here.
    pub fn export_login_token(&self) -> String {
        let client = self.client.clone();
        let api_id = self.api_id;
        let api_hash = self.api_hash.clone();
        let session = Arc::clone(&self.session);
        self.block_on(async move {
            let request = tl::functions::auth::ExportLoginToken {
                api_id,
                api_hash,
                except_ids: Vec::new(),
            };
            let mut answer = match tokio::time::timeout(
                MAIN_RPC_TIMEOUT,
                client.invoke(&request),
            )
            .await
            {
                Ok(r) => r,
                Err(_) => return "ERROR:TIMEOUT".to_string(),
            };
            for _migrate in 0..4 {
                match answer {
                    Ok(tl::enums::auth::LoginToken::Token(token)) => {
                        return format!("TOKEN:{}", base64url_nopad(&token.token));
                    }
                    Ok(tl::enums::auth::LoginToken::MigrateTo(to)) => {
                        // Move home first so a later logout lands on
                        // the DC that holds the authorization.
                        let _ = session.set_home_dc_id(to.dc_id).await;
                        answer = match tokio::time::timeout(
                            MAIN_RPC_TIMEOUT,
                            client.invoke_in_dc(
                                to.dc_id,
                                &tl::functions::auth::ImportLoginToken { token: to.token },
                            ),
                        )
                        .await
                        {
                            Ok(r) => r,
                            Err(_) => return "ERROR:TIMEOUT".to_string(),
                        };
                    }
                    Ok(tl::enums::auth::LoginToken::Success(success)) => {
                        let user_id = match &success.authorization {
                            tl::enums::auth::Authorization::Authorization(auth) => {
                                match &auth.user {
                                    tl::enums::User::User(user) => user.id,
                                    tl::enums::User::Empty(empty) => empty.id,
                                }
                            }
                            tl::enums::auth::Authorization::SignUpRequired(_) => 0,
                        };
                        return format!("SUCCESS:{user_id}");
                    }
                    Err(e) => return format!("ERROR:{}", rpc_name(&e)),
                }
            }
            "ERROR:MIGRATE_LOOP".to_string()
        })
    }

    /// YES:<userId> / NO / ERROR:<name>. AUTH_KEY_UNREGISTERED means
    /// the second session was revoked in Devices: caller wipes it
    /// and falls back to TDLib.
    pub fn authorized_user(&self) -> String {
        let client = self.client.clone();
        self.block_on(async move {
            match tokio::time::timeout(
                MAIN_RPC_TIMEOUT,
                client.invoke(&tl::functions::users::GetUsers {
                    id: vec![tl::enums::InputUser::UserSelf],
                }),
            )
            .await
            {
                Err(_) => "ERROR:TIMEOUT".to_string(),
                Ok(Err(e)) => {
                    let name = rpc_name(&e);
                    if name.contains("AUTH_KEY_UNREGISTERED") || name.contains("SESSION_REVOKED") {
                        format!("REVOKED:{name}")
                    } else {
                        format!("ERROR:{name}")
                    }
                }
                Ok(Ok(users)) => match users.first() {
                    Some(tl::enums::User::User(user)) => format!("YES:{}", user.id),
                    _ => "NO".to_string(),
                },
            }

        })
    }

    /// vc284 2FA password check for the parked QR login.
    /// account.getPassword + grammers SRP check_password; the
    /// password itself never leaves this call and is never
    /// logged. SUCCESS:<userId> / ERROR:<name>, with
    /// PASSWORD_HASH_INVALID naming a wrong password so the
    /// prompt can retry instead of wiping (vc283 wipe-loop).
    pub fn check_password(&self, password: &str) -> String {
        let client = self.client.clone();
        let password = password.as_bytes().to_vec();
        self.block_on(async move {
            let info = match tokio::time::timeout(
                MAIN_RPC_TIMEOUT,
                client.invoke(&tl::functions::account::GetPassword {}),
            )
            .await
            {
                Ok(Ok(info)) => info,
                Ok(Err(e)) => return format!("ERROR:{}", rpc_name(&e)),
                Err(_) => return "ERROR:TIMEOUT".to_string(),
            };
            let password_info: tl::types::account::Password = info.into();
            let token =
                grammers_client::client::PasswordToken::new(password_info);
            match tokio::time::timeout(
                MAIN_RPC_TIMEOUT,
                client.check_password(token, password),
            )
            .await
            {
                Err(_) => "ERROR:TIMEOUT".to_string(),
                Ok(Ok(_user)) => {
                    // Name the account from the server, same as
                    // authorized_user, so Kotlin binds exactly.
                    match tokio::time::timeout(
                        MAIN_RPC_TIMEOUT,
                        client.invoke(&tl::functions::users::GetUsers {
                            id: vec![tl::enums::InputUser::UserSelf],
                        }),
                    )
                    .await
                    {
                        Ok(Ok(users)) => match users.first() {
                            Some(tl::enums::User::User(user)) => {
                                format!("SUCCESS:{}", user.id)
                            }
                            _ => "ERROR:NO_USER".to_string(),
                        },
                        Ok(Err(e)) => {
                            format!("ERROR:{}", rpc_name(&e))
                        }
                        Err(_) => "ERROR:TIMEOUT".to_string(),
                    }
                }
                Ok(Err(grammers_client::SignInError::InvalidPassword(
                    _,
                ))) => "ERROR:PASSWORD_HASH_INVALID".to_string(),
                Ok(Err(grammers_client::SignInError::Other(e))) => {
                    format!("ERROR:{}", rpc_name(&e))
                }
                Ok(Err(_)) => "ERROR:PASSWORD_CHECK".to_string(),
            }
        })
    }

    pub fn logout(&self) -> String {
        let client = self.client.clone();
        self.block_on(async move {
            match tokio::time::timeout(
                LOGOUT_TIMEOUT,
                client.invoke(&tl::functions::auth::LogOut {}),
            )
            .await
            {
                Err(_) => "ERROR:TIMEOUT".to_string(),
                Ok(Ok(_)) => "OK".to_string(),
                Ok(Err(e)) => format!("ERROR:{}", rpc_name(&e)),
            }
        })
    }

    pub fn request_cancel(&self) {
        self.cancel.store(true, Ordering::SeqCst);
    }
}

fn rpc_name(error: &InvocationError) -> String {
    match error {
        InvocationError::Rpc(rpc) => match rpc.value {
            Some(v) => format!("{}_{}", rpc.name, v),
            None => rpc.name.clone(),
        },
        InvocationError::Io(e) => format!("IO:{e}"),
        InvocationError::Transport(e) => format!("TRANSPORT:{e}"),
        InvocationError::Deserialize(e) => format!("DESERIALIZE:{e}"),
        InvocationError::Session(e) => format!("SESSION:{e}"),
        InvocationError::Dropped(reason) => format!("DROPPED:{reason}"),
        _ => "UNKNOWN".to_string(),
    }
}

fn flood_of(error: &InvocationError) -> Option<(u64, bool)> {
    if let InvocationError::Rpc(rpc) = error {
        flood_wait_seconds(&rpc.name, rpc.value)
    } else {
        None
    }
}

pub struct UploadRequest {
    pub path: String,
    /// TDLib chat id; 0 = Saved Messages (proof stage 1).
    pub tdlib_chat_id: i64,
    pub caption: String,
    pub mime_type: String,
    pub file_name: String,
    pub lanes: usize,
    pub premium: bool,
    pub resume_json: String,
    pub random_id: i64,
    pub mtime_ms: i64,
}

pub struct UploadOutcome {
    pub message_id: i64,
    pub dc_id: i32,
    pub media_endpoint: String,
    pub acked_bytes: u64,
    pub elapsed_ms: u64,
    /// Lanes that actually acked at least one part (vc286:
    /// never the requested count).
    pub lanes_used: usize,
    pub flood_waits: u32,
    pub window_per_connection: usize,
    pub endpoint_count: usize,
    /// vc288: "media" or "main" — which endpoint tier the lanes
    /// actually used, logged in DONE, never overstated.
    pub endpoint_kind: &'static str,
    /// Per-lane evidence: ack count, ack latency p50/p95 ms,
    /// reconnects, flood waits, connect ms, endpoint.
    pub lane_stats: String,
}

impl Engine {
    pub fn upload(
        &self,
        request: UploadRequest,
        sink: Arc<dyn ProgressSink>,
    ) -> Result<UploadOutcome, String> {
        self.cancel.store(false, Ordering::SeqCst);
        let engine_cancel = Arc::clone(&self.cancel);
        let client = self.client.clone();
        let session = Arc::clone(&self.session);
        let api_id = self.api_id;
        let device_model = self.device_model.clone();
        let system_version = self.system_version.clone();
        let app_version = self.app_version.clone();
        let init_params = self.init_params.clone();
        self.block_on(async move {
            upload_async(
                client,
                session,
                api_id,
                device_model,
                system_version,
                app_version,
            init_params,
                request,
                sink,
                engine_cancel,
            )
            .await
        })
    }
}

#[allow(clippy::too_many_arguments)]
async fn upload_async(
    client: Client,
    session: Arc<BlobSession>,
    api_id: i32,
    device_model: String,
    system_version: String,
    app_version: String,
    init_params: String,
    request: UploadRequest,
    sink: Arc<dyn ProgressSink>,
    cancel: Arc<AtomicBool>,
) -> Result<UploadOutcome, String> {
    let size = std::fs::metadata(&request.path)
        .map_err(|e| format!("ERROR:STAT:{e}"))?
        .len();
    let total_parts = part_count(size);
    let big = size > BIG_FILE_THRESHOLD;
    let resume = parse_resume(&request.resume_json, size);
    let file_id = resume.as_ref().map(|r| r.file_id).unwrap_or_else(random_i64);
    let acked_init: Vec<bool> = resume
        .map(|r| r.acked)
        .unwrap_or_else(|| vec![false; total_parts]);
    let acked = Arc::new(Mutex::new(acked_init));
    let acked_bytes = Arc::new(AtomicI64::new(
        acked
            .lock()
            .unwrap()
            .iter()
            .enumerate()
            .filter(|(_, a)| **a)
            .map(|(i, _)| part_len(size, i) as i64)
            .sum(),
    ));
    let flood_waits = Arc::new(AtomicUsize::new(0));

    if cancel.load(Ordering::SeqCst) {
        return Err("ERROR:CANCELLED".to_string());
    }
    // Resolve the peer first: failing here costs no uploaded bytes.
    let engagement_deadline = Instant::now() + ENGAGEMENT_BUDGET;
    let peer = resolve_peer(
        &client,
        request.tdlib_chat_id,
        &cancel,
        engagement_deadline,
    )
    .await?;
    if cancel.load(Ordering::SeqCst) {
        return Err("ERROR:CANCELLED".to_string());
    }

    // Upload endpoints for the home DC, from the raw session's own
    // help.getConfig. vc288: main endpoints first (official
    // upload behaviour in TDLib/Android/Desktop source);
    // media-only only if no main endpoint is offered.
    // Lane i starts on endpoints[i % len] (vc286 spread);
    // reconnect rotates through the same tier.
    let home_dc = session.home_dc_id().map_err(|_| "ERROR:SESSION".to_string())?;
    let config = tokio::time::timeout(
        MAIN_RPC_TIMEOUT,
        client.invoke(&tl::functions::help::GetConfig {}),
    )
    .await
    .map_err(|_| "ERROR:GET_CONFIG_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:GET_CONFIG:{}", rpc_name(&e)))?;
    let tl::enums::Config::Config(config) = config;
    let options: Vec<&tl::types::DcOption> = config
        .dc_options
        .iter()
        .map(|tl::enums::DcOption::Option(o)| o)
        .collect();
    // vc289: tier chain cannot come up empty while the main
    // session itself is connected. Session dc_option(home)
    // address + auth key is the proven main-pool pair;
    // config.this_dc tier only with an auth key for that DC.
    let this_dc = config.this_dc;
    let session_home = session
        .dc_option(home_dc)
        .map_err(|_| "ERROR:SESSION".to_string())?;
    let session_addr = session_home.as_ref().and_then(|o| {
        let addr = SocketAddr::V4(o.ipv4);
        if o.ipv4.port() != 0 && !o.ipv4.ip().is_unspecified() {
            Some(addr)
        } else {
            None
        }
    });
    let auth_this_dc = this_dc != home_dc
        && session
            .dc_option(this_dc)
            .map_err(|_| "ERROR:SESSION".to_string())?
            .map(|o| o.auth_key.is_some())
            .unwrap_or(false);
    let mut selection = select_upload_endpoints_v2(
        &options,
        home_dc,
        this_dc,
        session_addr,
        auth_this_dc,
    );
    if selection.endpoints.is_empty()
        && !selection.hostname_candidates.is_empty()
    {
        // Last tier: hostname ip_address values, DNS-resolved
        // inside the engagement budget.
        for (host, port, dc, media_only) in selection.hostname_candidates.clone() {
            let remaining = engagement_deadline
                .saturating_duration_since(Instant::now());
            if remaining < Duration::from_secs(3) {
                break;
            }
            if let Ok(Ok(addrs)) = tokio::time::timeout(
                remaining.min(Duration::from_secs(10)),
                tokio::net::lookup_host((host.as_str(), port)),
            )
            .await
            {
                for addr in addrs {
                    if !selection.endpoints.contains(&addr) {
                        selection.endpoints.push(addr);
                    }
                }
                if !selection.endpoints.is_empty() {
                    selection.kind = EndpointKind::Hostname;
                    selection.auth_dc = dc;
                    selection.media_only = media_only;
                    break;
                }
            }
        }
    }
    if selection.endpoints.is_empty() {
        return Err(format!(
            "ERROR:NO_UPLOAD_ENDPOINT:diag={}",
            selection.diag.encode(home_dc, this_dc)
        ));
    }
    let media_endpoints = selection.endpoints.clone();
    let endpoint_kind = selection.kind;
    let auth_dc = selection.auth_dc;
    let endpoint_media_only = selection.media_only;
    let media_endpoint = media_endpoints[0];
    // Auth-key DC correctness: lanes connect to endpoints of
    // auth_dc only, with that DC's own auth key.
    let auth_key = session
        .dc_option(auth_dc)
        .map_err(|_| "ERROR:SESSION".to_string())?
        .and_then(|o| o.auth_key)
        .ok_or_else(|| "ERROR:NO_AUTH_KEY".to_string())?;

    // Elapsed measures lanes+send only: dialog paging and
    // getConfig setup are excluded so ABAB rates are clean.
    let started = Instant::now();
    // Work queue, not a claim counter: a part claimed by a lane
    // that then dies is requeued for surviving lanes (HIGH5).
    // first_error is FATAL only (cancel/flood/read); a dead lane's
    // error is recorded separately and only surfaces if parts
    // remain unacked after every lane exits.
    let queue: Arc<Mutex<VecDeque<usize>>> = Arc::new(Mutex::new(
        (0..total_parts)
            .filter(|i| !acked.lock().unwrap()[*i])
            .collect(),
    ));
    // Guardian D2: cap lanes by parts REMAINING (resume-aware),
    // not total parts, so idle sockets never inflate the marker.
    let remaining_parts = queue.lock().unwrap().len();
    let requested_lanes = sanitize_lanes(request.lanes as i32);
    let (lanes, window_per_connection, in_flight) =
        pacing(requested_lanes, request.premium, remaining_parts);
    let first_error: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
    let lane_error: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
    let fatal = Arc::new(AtomicBool::new(false));

    // vc286 connect phase FIRST: every lane socket connect+init
    // resolves before any part byte, so the FAST marker (fired
    // from on_lanes_live) names actual live sockets, never the
    // requested count. A lane that dies here is counted and
    // logged in lane_stats, not silently absorbed.
    let queue_empty = remaining_parts == 0;
    // vc291: one bound temp auth key shared by every lane
    // (official PFS shape). Created before any lane socket, trying
    // endpoints in rotation inside the engagement budget; failure
    // declines named, never silent permanent-key lanes.
    let cached_temp: Option<[u8; 256]> = {
        let now_s = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let guard = temp_key_cache().lock().unwrap();
        match *guard {
            Some((perm_id, dc, key, expires))
                if perm_id == auth_key_id_of(&auth_key)
                    && dc == auth_dc
                    && expires - now_s > 3600 =>
            {
                Some(key)
            }
            _ => None,
        }
    };
    let temp_auth_key: [u8; 256] = if queue_empty {
        auth_key
    } else if let Some(key) = cached_temp {
        key
    } else {
        let mut created: Option<[u8; 256]> = None;
        let mut last_error = "ERROR:TEMP_KEY_CONNECT".to_string();
        for endpoint in &media_endpoints {
            if cancel.load(Ordering::SeqCst) {
                return Err("ERROR:CANCELLED".to_string());
            }
            let remaining =
                engagement_deadline.saturating_duration_since(Instant::now());
            if remaining < Duration::from_secs(10) {
                last_error = "ERROR:TEMP_KEY_CONNECT_TIMEOUT".to_string();
                break;
            }
            // p_q_inner_data_temp_dc: media class is negative dc.
            let temp_dc = if endpoint_media_only {
                -auth_dc
            } else {
                auth_dc
            };
            match create_bound_temp_auth_key(
                *endpoint,
                auth_key,
                temp_dc,
                api_id,
                &device_model,
                &system_version,
                &app_version,
            &init_params,
                remaining.min(Duration::from_secs(60)),
            )
            .await
            {
                Ok(key) => {
                    created = Some(key);
                    break;
                }
                Err(msg) => last_error = msg,
            }
        }
        match created {
            Some(key) => {
                let now_s = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .map(|d| d.as_secs() as i64)
                    .unwrap_or(0);
                *temp_key_cache().lock().unwrap() = Some((
                    auth_key_id_of(&auth_key),
                    auth_dc,
                    key,
                    now_s + TEMP_KEY_EXPIRES_IN as i64 - 120,
                ));
                key
            }
            None => return Err(last_error),
        }
    };
    let mut live_lanes: Vec<(usize, LaneSender, LaneStats)> = Vec::new();
    let mut dead_stats: Vec<LaneStats> = Vec::new();
    if !queue_empty {
        let mut connect_tasks = Vec::new();
        for lane in 0..lanes {
            // vc287: a lane tries every offered endpoint in
            // rotation before dying. vc286 gave each lane one
            // spread endpoint only, so dead/refusing endpoints
            // could kill every lane while a working endpoint
            // sat unused in the same config list.
            let endpoints = media_endpoints.clone();
            let lane_cancel = Arc::clone(&cancel);
            let device_model = device_model.clone();
            let system_version = system_version.clone();
            let app_version = app_version.clone();
            let init_params = init_params.clone();
            connect_tasks.push(tokio::spawn(async move {
                let connect_started = Instant::now();
                let first = endpoints[lane % endpoints.len()];
                let mut stats = LaneStats::new(lane, first);
                let mut last_error: Option<String> = None;
                let mut connected = None;
                for attempt in 0..endpoints.len() {
                    if lane_cancel.load(Ordering::SeqCst) {
                        last_error =
                            Some("ERROR:CANCELLED".to_string());
                        break;
                    }
                    let remaining = engagement_deadline
                        .saturating_duration_since(Instant::now());
                    if remaining < Duration::from_secs(5) {
                        last_error = Some(
                            "ERROR:LANE_CONNECT_TIMEOUT".to_string(),
                        );
                        break;
                    }
                    let endpoint =
                        endpoints[(lane + attempt) % endpoints.len()];
                    // D4: stats name the endpoint last tried,
                    // matching the error recorded beside it.
                    stats.endpoint = endpoint;
                    match connect_lane_budget(
                        endpoint,
                        temp_auth_key,
                        api_id,
                        &device_model,
                        &system_version,
                        &app_version,
            &init_params,
                        remaining.min(Duration::from_secs(40)),
                    )
                    .await
                    {
                        Ok(sender) => {
                            connected = Some(sender);
                            break;
                        }
                        Err(msg) => last_error = Some(msg),
                    }
                }
                stats.connect_ms =
                    connect_started.elapsed().as_millis() as u64;
                match connected {
                    Some(sender) => (lane, Some(sender), stats, None),
                    None => {
                        let msg = last_error.unwrap_or_else(|| {
                            "ERROR:NO_LIVE_LANES".to_string()
                        });
                        stats.error = Some(msg.clone());
                        (lane, None, stats, Some(msg))
                    }
                }
            }));
        }
        for task in connect_tasks {
            match task.await {
                Ok((lane, Some(sender), stats, _)) => {
                    live_lanes.push((lane, sender, stats));
                }
                Ok((_, None, stats, msg)) => {
                    if let Some(msg) = msg {
                        set_first_error(&lane_error, msg);
                    }
                    dead_stats.push(stats);
                }
                Err(_) => {
                    set_first_error(
                        &lane_error,
                        "ERROR:LANE_CONNECT_PANICKED".to_string(),
                    );
                }
            }
        }
        if live_lanes.is_empty() {
            // vc295 D2: dead cached temp key self-heals next upload.
            clear_temp_key_cache();
            return Err(lane_error
                .lock()
                .unwrap()
                .clone()
                .unwrap_or_else(|| "ERROR:NO_LIVE_LANES".to_string()));
        }
        // Marker only now: sockets are live and counted, and
        // the in-flight ceiling is capped by parts remaining
        // (guardian D2), so the label cannot overstate.
        sink.on_lanes_live(
            live_lanes.len(),
            requested_lanes,
            window_per_connection,
            in_flight.min(live_lanes.len() * window_per_connection),
            endpoint_kind.temp_str(),
        );
    }

    let waiting_lanes = Arc::new(AtomicUsize::new(0));
    let total_live_lanes = live_lanes.len();
    let mut lane_tasks = Vec::new();
    for (lane, sender, stats) in live_lanes {
        let ctx = LaneCtx {
            acked: Arc::clone(&acked),
            acked_bytes: Arc::clone(&acked_bytes),
            flood_waits: Arc::clone(&flood_waits),
            waiting_lanes: Arc::clone(&waiting_lanes),
            total_lanes: total_live_lanes,
            window: window_per_connection,
            queue: Arc::clone(&queue),
            first_error: Arc::clone(&first_error),
            lane_error: Arc::clone(&lane_error),
            fatal: Arc::clone(&fatal),
            sink: Arc::clone(&sink),
            cancel: Arc::clone(&cancel),
            path: request.path.clone(),
            file_name: request.file_name.clone(),
            resume_chat_id: request.tdlib_chat_id,
            resume_random_id: request.random_id,
            resume_mtime_ms: request.mtime_ms,
            device_model: device_model.clone(),
            system_version: system_version.clone(),
            app_version: app_version.clone(),
            init_params: init_params.clone(),
            endpoints: media_endpoints.clone(),
            temp_auth_key,
            api_id,
            file_id,
            size,
            total_parts,
            big,
        };
        lane_tasks.push(tokio::spawn(run_lane(lane, sender, stats, ctx)));
    }
    // D3: a panicked lane is never silently swallowed. Its
    // claimed parts were requeued by ClaimedPart::drop for the
    // survivors; if parts still remain unacked after every
    // lane exits, the panic is the named fatal cause.
    let mut lane_panicked = false;
    let mut all_stats: Vec<LaneStats> = dead_stats;
    for task in lane_tasks {
        match task.await {
            Ok(stats) => all_stats.push(stats),
            Err(_) => lane_panicked = true,
        }
    }
    all_stats.sort_by_key(|s| s.lane);
    let lanes_acked = all_stats.iter().filter(|s| s.acked > 0).count();
    let lane_stats = format_lane_stats(&all_stats);
    if lane_panicked && acked.lock().unwrap().iter().any(|a| !a) {
        fatal.store(true, Ordering::SeqCst);
        set_first_error(&first_error, "ERROR:LANE_PANICKED".to_string());
    }
    if let Some(error) = first_error.lock().unwrap().clone() {
        return Err(error);
    }
    if acked.lock().unwrap().iter().any(|a| !a) {
        // Every lane died with parts unacked: surface the lane
        // cause, not a bare incomplete.
        return Err(lane_error
            .lock()
            .unwrap()
            .clone()
            .unwrap_or_else(|| "ERROR:PARTS_INCOMPLETE".to_string()));
    }

    // Finalize: raw sendMedia with the caller-persisted random_id so
    // a retry after an ambiguous failure dedupes server-side.
    let input_file = if big {
        tl::enums::InputFile::Big(tl::types::InputFileBig {
            id: file_id,
            parts: total_parts as i32,
            name: request.file_name.clone(),
        })
    } else {
        tl::enums::InputFile::File(tl::types::InputFile {
            id: file_id,
            parts: total_parts as i32,
            name: request.file_name.clone(),
            md5_checksum: md5_hex(&request.path)?,
        })
    };
    let media = tl::enums::InputMedia::UploadedDocument(tl::types::InputMediaUploadedDocument {
        nosound_video: false,
        force_file: true,
        spoiler: false,
        file: input_file,
        thumb: None,
        mime_type: request.mime_type.clone(),
        attributes: vec![tl::enums::DocumentAttribute::Filename(
            tl::types::DocumentAttributeFilename {
                file_name: request.file_name.clone(),
            },
        )],
        stickers: None,
        video_cover: None,
        video_timestamp: None,
        ttl_seconds: None,
    });
    let send = tl::functions::messages::SendMedia {
        silent: false,
        background: false,
        clear_draft: false,
        noforwards: false,
        update_stickersets_order: false,
        invert_media: false,
        allow_paid_floodskip: false,
        peer,
        reply_to: None,
        media,
        message: request.caption.clone(),
        random_id: request.random_id,
        reply_markup: None,
        entities: None,
        schedule_date: None,
        schedule_repeat_period: None,
        send_as: None,
        quick_reply_shortcut: None,
        effect: None,
        allow_paid_stars: None,
        suggested_post: None,
    };
    if cancel.load(Ordering::SeqCst) {
        return Err("ERROR:CANCELLED".to_string());
    }
    let updates = tokio::time::timeout(SEND_MEDIA_TIMEOUT, client.invoke(&send))
        .await
        .map_err(|_| "ERROR:SEND_MEDIA_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:SEND_MEDIA:{}", rpc_name(&e)))?;
    let message_id = extract_message_id(&updates, request.random_id)
        .ok_or_else(|| "ERROR:SEND_MEDIA_NO_MESSAGE_ID".to_string())?;
    Ok(UploadOutcome {
        message_id,
        dc_id: auth_dc,
        media_endpoint: media_endpoint.to_string(),
        acked_bytes: acked_bytes.load(Ordering::SeqCst) as u64,
        elapsed_ms: started.elapsed().as_millis() as u64,
        lanes_used: lanes_acked,
        window_per_connection,
        endpoint_count: media_endpoints.len(),
        endpoint_kind: if queue_empty {
            endpoint_kind.as_str()
        } else {
            endpoint_kind.temp_str()
        },
        lane_stats,
        flood_waits: flood_waits.load(Ordering::SeqCst) as u32,
    })
}

type LaneSender = grammers_mtsender::Sender<
    grammers_mtproto::transport::Full,
    grammers_mtproto::mtp::Encrypted,
>;

/// vc286 per-lane evidence, returned by every lane task (live or
/// dead at connect) and rendered into DONE lane_stats.
struct LaneStats {
    lane: usize,
    endpoint: SocketAddr,
    connect_ms: u64,
    acked: usize,
    ack_latency_ms: Vec<u64>,
    reconnects: u32,
    floods: u32,
    error: Option<String>,
}

impl LaneStats {
    fn new(lane: usize, endpoint: SocketAddr) -> Self {
        Self {
            lane,
            endpoint,
            connect_ms: 0,
            acked: 0,
            ack_latency_ms: Vec::new(),
            reconnects: 0,
            floods: 0,
            error: None,
        }
    }
}

pub fn percentile_ms(sorted: &[u64], pct: usize) -> u64 {
    if sorted.is_empty() {
        return 0;
    }
    let rank = (pct * sorted.len()).div_ceil(100).max(1);
    sorted[(rank - 1).min(sorted.len() - 1)]
}

fn format_lane_stats(all: &[LaneStats]) -> String {
    all.iter()
        .map(|s| {
            let mut lat = s.ack_latency_ms.clone();
            lat.sort_unstable();
            format!(
                "lane{}:ep={}:connMs={}:ack={}:p50={}:p95={}:rec={}:flood={}{}",
                s.lane,
                s.endpoint,
                s.connect_ms,
                s.acked,
                percentile_ms(&lat, 50),
                percentile_ms(&lat, 95),
                s.reconnects,
                s.floods,
                s.error
                    .as_ref()
                    .map(|e| format!(":err={}", e.replace(['|', ',', ':'], "_")))
                    .unwrap_or_default()
            )
        })
        .collect::<Vec<_>>()
        .join(",")
}

struct LaneCtx {
    acked: Arc<Mutex<Vec<bool>>>,
    acked_bytes: Arc<AtomicI64>,
    flood_waits: Arc<AtomicUsize>,
    waiting_lanes: Arc<AtomicUsize>,
    total_lanes: usize,
    window: usize,
    queue: Arc<Mutex<VecDeque<usize>>>,
    first_error: Arc<Mutex<Option<String>>>,
    lane_error: Arc<Mutex<Option<String>>>,
    fatal: Arc<AtomicBool>,
    sink: Arc<dyn ProgressSink>,
    cancel: Arc<AtomicBool>,
    path: String,
    file_name: String,
    resume_chat_id: i64,
    resume_random_id: i64,
    resume_mtime_ms: i64,
    device_model: String,
    system_version: String,
    app_version: String,
    init_params: String,
    endpoints: Vec<SocketAddr>,
    /// vc291: bound temp auth key shared by every lane
    /// (official PFS shape), never the permanent key.
    temp_auth_key: [u8; 256],
    api_id: i32,
    file_id: i64,
    size: u64,
    total_parts: usize,
    big: bool,
}

/// One claimed part. `rx` is Some while enqueued on the current
/// sender; None while delayed (flood requeue) or awaiting
/// re-enqueue after a reconnect.
struct Inflight {
    index: usize,
    bytes: Vec<u8>,
    attempts: u32,
    waits: u32,
    sent_at: Instant,
    retry_at: Option<Instant>,
    rx: Option<tokio::sync::oneshot::Receiver<Result<Vec<u8>, InvocationError>>>,
    claimed: ClaimedPart,
}

/// vc286 pipelined lane: up to WINDOW_PER_CONNECTION parts are
/// enqueued on this connection at once (refilled on every ack
/// and after every socket write flush, because enqueue does not
/// wait for the ack), matching the official client's in-flight
/// window. Flood waits requeue the part delayed while the lane
/// keeps moving other parts; a transport death reconnects
/// (rotating endpoints) and re-enqueues everything in flight.
async fn run_lane(
    lane: usize,
    mut sender: LaneSender,
    mut stats: LaneStats,
    ctx: LaneCtx,
) -> LaneStats {
    let mut file = match File::open(&ctx.path) {
        Ok(f) => f,
        Err(e) => {
            ctx.fatal.store(true, Ordering::SeqCst);
            set_first_error(&ctx.first_error, format!("ERROR:OPEN:{e}"));
            stats.error = Some("ERROR:OPEN".to_string());
            return stats;
        }
    };
    let mut inflight: Vec<Inflight> = Vec::new();
    let mut delayed: Vec<Inflight> = Vec::new();
    // vc290: flood pauses THIS lane only. While paused it
    // claims no fresh parts (vc289 refilled straight into the
    // same flood); other lanes keep sending.
    let mut flood_pause_until: Option<Instant> = None;
    let mut counted_waiting = false;
    let mut endpoint_cursor = lane % ctx.endpoints.len().max(1);

    'lane: loop {
        if ctx.cancel.load(Ordering::SeqCst) {
            ctx.fatal.store(true, Ordering::SeqCst);
            set_first_error(&ctx.first_error, "ERROR:CANCELLED".to_string());
            break 'lane;
        }
        if ctx.fatal.load(Ordering::SeqCst) {
            break 'lane;
        }
        // Refill the window: delayed flood parts whose wait has
        // elapsed first, then fresh claims from the queue.
        let now = Instant::now();
        let mut d = 0;
        while d < delayed.len() && inflight.len() < ctx.window {
            if delayed[d].retry_at.map(|t| t <= now).unwrap_or(true) {
                let mut part = delayed.remove(d);
                part.retry_at = None;
                enqueue_part(&mut sender, &ctx, &mut part);
                inflight.push(part);
            } else {
                d += 1;
            }
        }
        let lane_paused = flood_pause_until.map(|t| t > now).unwrap_or(false);
        if !lane_paused && counted_waiting {
            counted_waiting = false;
            let left = ctx.waiting_lanes.fetch_sub(1, Ordering::SeqCst) - 1;
            ctx.sink.on_wait(0, false, left, ctx.total_lanes);
        }
        while !lane_paused && inflight.len() < ctx.window {
            let index = match ctx.queue.lock().unwrap().pop_front() {
                Some(i) => i,
                None => break,
            };
            let len = part_len(ctx.size, index);
            let mut bytes = vec![0u8; len];
            if file
                .seek(SeekFrom::Start(index as u64 * PART_SIZE as u64))
                .is_err()
                || file.read_exact(&mut bytes).is_err()
            {
                ctx.fatal.store(true, Ordering::SeqCst);
                set_first_error(&ctx.first_error, "ERROR:READ_PART".to_string());
                ctx.queue.lock().unwrap().push_back(index);
                break 'lane;
            }
            let mut claimed = ClaimedPart::new(
                Arc::clone(&ctx.queue),
                Arc::clone(&ctx.acked),
            );
            claimed.claim(index);
            let mut part = Inflight {
                index,
                bytes,
                attempts: 0,
                waits: 0,
                sent_at: Instant::now(),
                retry_at: None,
                rx: None,
                claimed,
            };
            enqueue_part(&mut sender, &ctx, &mut part);
            inflight.push(part);
        }
        if inflight.is_empty() {
            if delayed.is_empty()
                && ctx.acked.lock().unwrap().iter().all(|a| *a)
            {
                break 'lane;
            }
            // Queue empty but parts in flight on other lanes (or
            // this lane's flood-delayed parts): wait, a dying
            // lane requeues its claims here.
            tokio::time::sleep(Duration::from_millis(50)).await;
            continue 'lane;
        }
        // Drive socket IO without waiting for any single ack.
        // The short timeout keeps cancel/flood-retry responsive;
        // dropping a pending step future consumes no bytes.
        let step_result =
            tokio::time::timeout(Duration::from_millis(250), sender.step()).await;
        let mut transport_dead: Option<String> = None;
        if let Ok(Err(e)) = &step_result {
            transport_dead = Some(format!("ERROR:LANE_STEP:{e}"));
        }
        // Collect every ack/error that landed.
        let mut i = 0;
        while i < inflight.len() {
            let outcome = match inflight[i].rx.as_mut() {
                Some(rx) => match rx.try_recv() {
                    Ok(r) => Some(r),
                    Err(tokio::sync::oneshot::error::TryRecvError::Empty) => None,
                    Err(tokio::sync::oneshot::error::TryRecvError::Closed) => {
                        Some(Err(InvocationError::Dropped("lane channel closed")))
                    }
                },
                None => None,
            };
            let Some(outcome) = outcome else {
                i += 1;
                continue;
            };
            inflight[i].rx = None;
            match outcome {
                Ok(body) => {
                    let accepted = <bool as tl::Deserializable>::from_bytes(&body)
                        .unwrap_or(false);
                    if accepted {
                        let part = inflight.remove(i);
                        let latency =
                            part.sent_at.elapsed().as_millis() as u64;
                        stats.acked += 1;
                        stats.ack_latency_ms.push(latency);
                        let len = part.bytes.len();
                        let acked_index = part.index;
                        let (snapshot, total) = {
                            let mut guard = ctx.acked.lock().unwrap();
                            guard[part.index] = true;
                            let total = ctx
                                .acked_bytes
                                .fetch_add(len as i64, Ordering::SeqCst)
                                + len as i64;
                            (guard.clone(), total)
                        };
                        drop(part);
                        ctx.sink.on_resume_state(&resume_json(
                            ctx.file_id,
                            ctx.size,
                            ctx.resume_mtime_ms,
                            &ctx.file_name,
                            ctx.resume_chat_id,
                            ctx.resume_random_id,
                            &snapshot,
                        ));
                        ctx.sink.on_acked(
                            total as u64,
                            ctx.size,
                            acked_index,
                            ctx.total_parts,
                        );
                        continue;
                    }
                    inflight[i].attempts += 1;
                    if inflight[i].attempts >= MAX_PART_ATTEMPTS {
                        let mut part = inflight.remove(i);
                        let index = part.index;
                        part.claimed.release();
                        ctx.queue.lock().unwrap().push_back(index);
                        set_first_error(
                            &ctx.lane_error,
                            format!("ERROR:PART_REJECTED:{index}"),
                        );
                        stats.error =
                            Some(format!("ERROR:PART_REJECTED:{index}"));
                        break 'lane;
                    }
                    enqueue_part(&mut sender, &ctx, &mut inflight[i]);
                    i += 1;
                }
                Err(e) => {
                    if let Some((seconds, premium)) = flood_of(&e) {
                        inflight[i].waits += 1;
                        stats.floods += 1;
                        ctx.flood_waits.fetch_add(1, Ordering::SeqCst);
                        if inflight[i].waits > MAX_FLOOD_WAITS {
                            ctx.fatal.store(true, Ordering::SeqCst);
                            set_first_error(
                                &ctx.first_error,
                                format!("ERROR:FLOOD_WAIT_EXHAUSTED:{seconds}"),
                            );
                            break 'lane;
                        }
                        if seconds > MAX_FLOOD_WAIT_SECONDS {
                            ctx.fatal.store(true, Ordering::SeqCst);
                            set_first_error(
                                &ctx.first_error,
                                format!("ERROR:FLOOD_WAIT_TOO_LONG:{seconds}"),
                            );
                            break 'lane;
                        }
                        // vc290 per-lane backoff: pause this lane
                        // for the exact wait plus a small lane
                        // stagger so lanes do not all retry in
                        // the same second and re-flood together.
                        let pause = Duration::from_secs(seconds)
                            + Duration::from_millis(250 * lane as u64);
                        flood_pause_until = Some(Instant::now() + pause);
                        if !counted_waiting {
                            counted_waiting = true;
                            ctx.waiting_lanes.fetch_add(1, Ordering::SeqCst);
                        }
                        ctx.sink.on_wait(
                            seconds,
                            premium,
                            ctx.waiting_lanes.load(Ordering::SeqCst),
                            ctx.total_lanes,
                        );
                        let mut part = inflight.remove(i);
                        part.retry_at = Some(Instant::now() + pause);
                        delayed.push(part);
                        continue;
                    }
                    // Count this part's attempt here: its rx
                    // is already None, so the transport-dead
                    // sweep below would miss it and a repeated
                    // RPC error could reconnect forever.
                    inflight[i].attempts += 1;
                    transport_dead = Some(format!(
                        "ERROR:PART_{}:{}",
                        inflight[i].index,
                        rpc_name(&e)
                    ));
                    i += 1;
                }
            }
        }
        // Part timeout: oldest enqueued part unacked too long
        // means the connection is presumed dead.
        if transport_dead.is_none() {
            if let Some(oldest) = inflight
                .iter()
                .filter(|p| p.rx.is_some())
                .map(|p| p.sent_at)
                .min()
            {
                if oldest.elapsed() > LANE_PART_TIMEOUT {
                    transport_dead =
                        Some("ERROR:PART_TIMEOUT".to_string());
                }
            }
        }
        if let Some(dead) = transport_dead {
            // Every enqueued in-flight part counts an attempt;
            // exhaustion is checked for EVERY in-flight part
            // regardless of rx (guardian D1): the part whose
            // RPC error killed the transport already counted
            // its attempt and has rx == None here. An exhausted
            // part requeues (drop) and this lane exits for
            // survivors (existing vc283 semantics).
            let exhausted = sweep_transport_dead(
                inflight.iter_mut().map(|part| {
                    let enqueued = part.rx.is_some();
                    part.rx = None;
                    (&mut part.attempts, enqueued)
                }),
            );
            if exhausted {
                set_first_error(&ctx.lane_error, dead.clone());
                stats.error = Some(dead);
                break 'lane;
            }
            tokio::time::sleep(Duration::from_millis(250)).await;
            // Reconnect, rotating endpoints on failure.
            let mut reconnected = None;
            for _ in 0..ctx.endpoints.len().max(1) {
                endpoint_cursor =
                    (endpoint_cursor + 1) % ctx.endpoints.len().max(1);
                let endpoint = ctx.endpoints[endpoint_cursor];
                match connect_lane(
                    endpoint,
                    ctx.temp_auth_key,
                    ctx.api_id,
                    &ctx.device_model,
                    &ctx.system_version,
                    &ctx.app_version,
                    &ctx.init_params,
                )
                .await
                {
                    Ok(s) => {
                        stats.endpoint = endpoint;
                        reconnected = Some(s);
                        break;
                    }
                    Err(msg) => {
                        set_first_error(&ctx.lane_error, msg);
                    }
                }
            }
            match reconnected {
                Some(s) => {
                    sender = s;
                    stats.reconnects += 1;
                    for part in inflight.iter_mut() {
                        enqueue_part(&mut sender, &ctx, part);
                    }
                }
                None => {
                    set_first_error(&ctx.lane_error, dead.clone());
                    stats.error = Some(dead);
                    break 'lane;
                }
            }
        }
    }
    // Dropping inflight requeues every unacked claimed part via
    // ClaimedPart::drop for surviving lanes.
    if counted_waiting {
        // vc293 checker: lane death while paused must signal
        // waiting-left like pause expiry, else the flood
        // label stays stale for the rest of the upload.
        let left = ctx.waiting_lanes.fetch_sub(1, Ordering::SeqCst) - 1;
        ctx.sink.on_wait(0, false, left, ctx.total_lanes);
    }
    drop(inflight);
    drop(delayed);
    stats
}

fn enqueue_part(sender: &mut LaneSender, ctx: &LaneCtx, part: &mut Inflight) {
    part.sent_at = Instant::now();
    let result = if ctx.big {
        sender.enqueue(&tl::functions::upload::SaveBigFilePart {
            file_id: ctx.file_id,
            file_part: part.index as i32,
            file_total_parts: ctx.total_parts as i32,
            bytes: part.bytes.clone(),
        })
    } else {
        sender.enqueue(&tl::functions::upload::SaveFilePart {
            file_id: ctx.file_id,
            file_part: part.index as i32,
            bytes: part.bytes.clone(),
        })
    };
    match result {
        Ok(rx) => part.rx = Some(rx),
        Err(_) => {
            // Body too large cannot happen at 512 KiB; treat as
            // immediate retryable error via a closed channel.
            let (tx, rx) = tokio::sync::oneshot::channel();
            drop(tx);
            part.rx = Some(rx);
        }
    }
}


// --------------------------------------------------------------------
// vc291 temp auth key (official PFS shape, seen in tgnet Defines.h
// PFS_ENABLED + Datacenter authKeyTemp shared by upload connections,
// core.telegram.org/api/pfs): ONE temporary key for the DC main
// class, generated with p_q_inner_data_temp_dc, bound to the
// second-login permanent key with auth.bindTempAuthKey, shared by
// every upload lane with distinct session ids. vc289/vc290 lanes
// used the permanent key directly and hit identical ~18.5MB
// FLOOD_WAIT bursts at 8 and 4 lanes; official Android (temp key)
// and default TDLib (use_pfs=false, permanent) split exactly on
// this line. Per-lane temp keys are NOT official shape.
// --------------------------------------------------------------------

pub const TEMP_KEY_EXPIRES_IN: i32 = 24 * 60 * 60;

pub fn auth_key_id_of(key: &[u8; 256]) -> i64 {
    let sha = Sha1::digest(key);
    i64::from_le_bytes(sha[12..20].try_into().unwrap())
}

/// MTProto v1 KDF (bind envelope only), x=0 client side.
fn keys_v1(auth_key: &[u8; 256], msg_key: &[u8; 16]) -> ([u8; 32], [u8; 32]) {
    let sha = |parts: &[&[u8]]| -> [u8; 20] {
        let mut h = Sha1::new();
        for part in parts {
            h.update(part);
        }
        h.finalize().into()
    };
    let a = sha(&[msg_key, &auth_key[0..32]]);
    let b = sha(&[&auth_key[32..48], msg_key, &auth_key[48..64]]);
    let c = sha(&[&auth_key[64..96], msg_key]);
    let d = sha(&[msg_key, &auth_key[96..128]]);
    let mut key = [0u8; 32];
    key[0..8].copy_from_slice(&a[0..8]);
    key[8..20].copy_from_slice(&b[8..20]);
    key[20..32].copy_from_slice(&c[4..16]);
    let mut iv = [0u8; 32];
    iv[0..12].copy_from_slice(&a[8..20]);
    iv[12..20].copy_from_slice(&b[0..8]);
    iv[20..24].copy_from_slice(&c[16..20]);
    iv[24..32].copy_from_slice(&d[0..8]);
    (key, iv)
}

/// bind_auth_key_inner#75a3f765 encrypted with MTProto v1 under the
/// permanent key (core.telegram.org/method/auth.bindTempAuthKey):
/// random:int128 + msg_id + seqno 0 + msg_len 40 + inner, msg_key =
/// substr(sha1(plaintext),4,16) before padding, AES-IGE, result =
/// perm_auth_key_id + msg_key + encrypted_data.
#[allow(clippy::too_many_arguments)]
pub fn bind_encrypted_message(
    perm_key: &[u8; 256],
    msg_id: i64,
    nonce: i64,
    temp_auth_key_id: i64,
    perm_auth_key_id: i64,
    temp_session_id: i64,
    expires_at: i32,
    random_prefix: [u8; 16],
    padding: &[u8],
) -> Vec<u8> {
    let mut inner = Vec::with_capacity(40);
    inner.extend_from_slice(&0x75a3f765u32.to_le_bytes());
    inner.extend_from_slice(&nonce.to_le_bytes());
    inner.extend_from_slice(&temp_auth_key_id.to_le_bytes());
    inner.extend_from_slice(&perm_auth_key_id.to_le_bytes());
    inner.extend_from_slice(&temp_session_id.to_le_bytes());
    inner.extend_from_slice(&expires_at.to_le_bytes());
    debug_assert_eq!(inner.len(), 40);
    let mut plain = Vec::new();
    plain.extend_from_slice(&random_prefix);
    plain.extend_from_slice(&msg_id.to_le_bytes());
    plain.extend_from_slice(&0i32.to_le_bytes());
    plain.extend_from_slice(&40i32.to_le_bytes());
    plain.extend_from_slice(&inner);
    let msg_key: [u8; 16] = Sha1::digest(&plain)[4..20].try_into().unwrap();
    let pad_len = (16 - plain.len() % 16) % 16;
    for i in 0..pad_len {
        plain.push(padding.get(i).copied().unwrap_or(0));
    }
    let (key, iv) = keys_v1(perm_key, &msg_key);
    grammers_crypto::aes::ige_encrypt(&mut plain, &key, &iv);
    let mut out = Vec::new();
    out.extend_from_slice(&perm_auth_key_id.to_le_bytes());
    out.extend_from_slice(&msg_key);
    out.extend_from_slice(&plain);
    out
}

fn tl_bytes(out: &mut Vec<u8>, bytes: &[u8]) {
    if bytes.len() < 254 {
        out.push(bytes.len() as u8);
    } else {
        out.push(254);
        out.extend_from_slice(&(bytes.len() as u32).to_le_bytes()[..3]);
    }
    out.extend_from_slice(bytes);
    while out.len() % 4 != 0 {
        out.push(0);
    }
}

fn random_bytes<const N: usize>() -> [u8; N] {
    let mut buf = [0u8; N];
    if let Ok(mut f) = File::open("/dev/urandom") {
        let _ = f.read_exact(&mut buf);
    }
    buf
}

/// Generate + bind the one temp key for this upload on a dedicated
/// connection (dropped after initConnection rewrite), returning the
/// temp key every lane then shares. Decline is named, never a
/// silent permanent-key fallback: the phone test must distinguish.
#[allow(clippy::too_many_arguments)]
async fn create_bound_temp_auth_key(
    endpoint: SocketAddr,
    perm_key: [u8; 256],
    auth_dc: i32,
    api_id: i32,
    device_model: &str,
    system_version: &str,
    app_version: &str,
    init_params: &str,
    budget: Duration,
) -> Result<[u8; 256], String> {
    let third = budget / 4;
    let plain = tokio::time::timeout(
        third,
        Sender::connect(
            grammers_mtproto_transport(),
            grammers_mtproto::mtp::Plain::new(),
            ServerAddr::Tcp { address: endpoint },
        ),
    )
    .await
    .map_err(|_| "ERROR:TEMP_KEY_CONNECT_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:TEMP_KEY_CONNECT:{e}"))?;
    let mut sender = tokio::time::timeout(
        third,
        generate_temp_auth_key(plain, auth_dc, TEMP_KEY_EXPIRES_IN),
    )
    .await
    .map_err(|_| "ERROR:TEMP_KEY_GEN_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:TEMP_KEY_GEN:{}", rpc_name(&e)))?;
    let temp_auth_key = sender.auth_key();
    let temp_session_id = sender.session_id();
    let perm_auth_key_id = auth_key_id_of(&perm_key);
    let temp_auth_key_id = auth_key_id_of(&temp_auth_key);
    let nonce = random_i64();
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    let expires_at = (now + TEMP_KEY_EXPIRES_IN as i64 - 120) as i32;
    // Valid client msg_id (mod 4 == 0), forced so the bind
    // envelope carries the exact request msg_id docs require.
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.subsec_nanos() as i64)
        .unwrap_or(0);
    let msg_id = (now << 32) | (nanos & !3);
    let encrypted = bind_encrypted_message(
        &perm_key,
        msg_id,
        nonce,
        temp_auth_key_id,
        perm_auth_key_id,
        temp_session_id,
        expires_at,
        random_bytes::<16>(),
        &random_bytes::<16>(),
    );
    // auth.bindTempAuthKey#cdd42a05 perm_auth_key_id:long
    // nonce:long expires_at:int encrypted_message:bytes = Bool
    let mut body = Vec::new();
    body.extend_from_slice(&0xcdd42a05u32.to_le_bytes());
    body.extend_from_slice(&perm_auth_key_id.to_le_bytes());
    body.extend_from_slice(&nonce.to_le_bytes());
    body.extend_from_slice(&expires_at.to_le_bytes());
    tl_bytes(&mut body, &encrypted);
    sender.set_forced_next_msg_id(msg_id);
    let response = tokio::time::timeout(third, sender.invoke_body(body))
        .await
        .map_err(|_| "ERROR:TEMP_KEY_BIND_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:TEMP_KEY_BIND:{}", rpc_name(&e)))?;
    let ctor = response
        .get(..4)
        .map(|b| u32::from_le_bytes(b.try_into().unwrap()))
        .unwrap_or(0);
    if ctor != 0x997275b5 {
        return Err(format!("ERROR:TEMP_KEY_BIND:bool{ctor:08x}"));
    }
    // Docs: rewrite client info with initConnection after binding.
    let init = tl::functions::InvokeWithLayer {
        layer: tl::LAYER,
        query: tl::functions::InitConnection {
            api_id,
            device_model: device_model.into(),
            system_version: system_version.into(),
            app_version: app_version.into(),
            system_lang_code: "en".into(),
            lang_pack: "android".into(),
            lang_code: "en".into(),
            proxy: None,
            params: init_params_value(init_params),
            query: tl::functions::help::GetConfig {},
        },
    };
    tokio::time::timeout(third, sender.invoke(&init))
        .await
        .map_err(|_| "ERROR:TEMP_KEY_INIT_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:TEMP_KEY_INIT:{}", rpc_name(&e)))?;
    Ok(temp_auth_key)
}

/// Connect + initConnection(getConfig) for one lane socket.
async fn connect_lane(
    endpoint: SocketAddr,
    auth_key: [u8; 256],
    api_id: i32,
    device_model: &str,
    system_version: &str,
    app_version: &str,
    init_params: &str,
) -> Result<LaneSender, String> {
    connect_lane_budget(
        endpoint,
        auth_key,
        api_id,
        device_model,
        system_version,
        app_version,
        init_params,
        LANE_CONNECT_TIMEOUT * 2,
    )
    .await
}

/// Connect + init inside one total budget (checker D1):
/// half for the socket, half for initConnection.
#[allow(clippy::too_many_arguments)]
async fn connect_lane_budget(
    endpoint: SocketAddr,
    auth_key: [u8; 256],
    api_id: i32,
    device_model: &str,
    system_version: &str,
    app_version: &str,
    init_params: &str,
    budget: Duration,
) -> Result<LaneSender, String> {
    let half = budget / 2;
    let mut sender = tokio::time::timeout(
        half,
        connect_with_auth(
            grammers_mtproto_transport(),
            ServerAddr::Tcp { address: endpoint },
            auth_key,
        ),
    )
    .await
    .map_err(|_| "ERROR:LANE_CONNECT_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:LANE_CONNECT:{e}"))?;
    let init = tl::functions::InvokeWithLayer {
        layer: tl::LAYER,
        query: tl::functions::InitConnection {
            api_id,
            device_model: device_model.into(),
            system_version: system_version.into(),
            app_version: app_version.into(),
            system_lang_code: "en".into(),
            lang_pack: "android".into(),
            lang_code: "en".into(),
            proxy: None,
            params: init_params_value(init_params),
            query: tl::functions::help::GetConfig {},
        },
    };
    tokio::time::timeout(half, sender.invoke(&init))
        .await
        .map_err(|_| "ERROR:LANE_INIT_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:LANE_INIT:{}", rpc_name(&e)))?;
    Ok(sender)
}

/// vc283 guardian D3: a claimed part must never die with its
/// lane. If the lane task panics (or returns early) while
/// holding a claim that was neither acked nor explicitly
/// requeued, Drop returns the part to the queue so surviving
/// lanes pick it up instead of polling an empty queue forever
/// waiting for a part nobody owns.
struct ClaimedPart {
    index: Option<usize>,
    queue: Arc<Mutex<VecDeque<usize>>>,
    acked: Arc<Mutex<Vec<bool>>>,
}

impl ClaimedPart {
    fn new(
        queue: Arc<Mutex<VecDeque<usize>>>,
        acked: Arc<Mutex<Vec<bool>>>,
    ) -> Self {
        Self { index: None, queue, acked }
    }
    fn claim(&mut self, index: usize) {
        self.index = Some(index);
    }
    /// Acked or explicitly requeued by the lane: no Drop action.
    fn release(&mut self) {
        self.index = None;
    }
}

impl Drop for ClaimedPart {
    fn drop(&mut self) {
        if let Some(index) = self.index.take() {
            let already_acked = self
                .acked
                .lock()
                .map(|a| a.get(index).copied().unwrap_or(false))
                .unwrap_or(false);
            if !already_acked {
                if let Ok(mut q) = self.queue.lock() {
                    q.push_back(index);
                }
            }
        }
    }
}

fn set_first_error(slot: &Arc<Mutex<Option<String>>>, error: String) {
    let mut guard = slot.lock().unwrap();
    if guard.is_none() {
        *guard = Some(error);
    }
}

fn grammers_mtproto_transport() -> grammers_mtproto::transport::Full {
    grammers_mtproto::transport::Full::new()
}

async fn resolve_peer(
    client: &Client,
    tdlib_chat_id: i64,
    cancel: &AtomicBool,
    deadline: Instant,
) -> Result<tl::enums::InputPeer, String> {
    if tdlib_chat_id == 0 {
        return Ok(tl::enums::InputPeer::PeerSelf);
    }
    let bare = bare_channel_id(tdlib_chat_id)
        .ok_or_else(|| "ERROR:UNSUPPORTED_CHAT_ID".to_string())?;
    // The access hash must come from THIS session. Never borrow
    // TDLib's hash.
    //
    // vc287: first ask channels.getChannels directly (works
    // when the channel is public or already known to this
    // session), then page dialogs with the upstream iterator.
    // The vc286 hand-rolled paging discarded the dialogs list,
    // offset from an arbitrary last message, never set
    // exclude_pinned after page one (pinned dialogs repeat on
    // every page), and stopped early when a page carried fewer
    // than 100 top messages: a drive channel beyond the first
    // page was unreachable and the upload fell back to Normal
    // with the cause masked.
    if let Ok(chats) = tokio::time::timeout(
        MAIN_RPC_TIMEOUT.min(
            deadline.saturating_duration_since(Instant::now()),
        ),
        client.invoke(&tl::functions::channels::GetChannels {
            id: vec![tl::enums::InputChannel::Channel(
                tl::types::InputChannel {
                    channel_id: bare,
                    access_hash: 0,
                },
            )],
        }),
    )
    .await
    {
        if let Ok(chats) = chats {
            let list = match chats {
                tl::enums::messages::Chats::Chats(c) => c.chats,
                tl::enums::messages::Chats::Slice(c) => c.chats,
            };
            for chat in &list {
                if let tl::enums::Chat::Channel(channel) = chat {
                    // Checker D3: a min channel hash is not
                    // valid for sendMedia; keep scanning.
                    if channel.id == bare && !channel.min {
                        if let Some(access_hash) = channel.access_hash {
                            if access_hash != 0 {
                                return Ok(tl::enums::InputPeer::Channel(
                                    tl::types::InputPeerChannel {
                                        channel_id: bare,
                                        access_hash,
                                    },
                                ));
                            }
                        }
                    }
                }
            }
        }
    }
    let mut dialogs = client.iter_dialogs();
    for _ in 0..5000 {
        if cancel.load(Ordering::SeqCst) {
            return Err("ERROR:CANCELLED".to_string());
        }
        if Instant::now() >= deadline {
            return Err("ERROR:GET_DIALOGS_TIMEOUT".to_string());
        }
        let next = tokio::time::timeout(
            MAIN_RPC_TIMEOUT.min(
                deadline.saturating_duration_since(Instant::now()),
            ),
            dialogs.next(),
        )
            .await
            .map_err(|_| "ERROR:GET_DIALOGS_TIMEOUT".to_string())?
            .map_err(|e| format!("ERROR:GET_DIALOGS:{}", rpc_name(&e)))?;
        let Some(dialog) = next else {
            break;
        };
        let found = match &dialog.peer {
            grammers_client::peer::Peer::Channel(channel)
                if channel.raw.id == bare && !channel.raw.min =>
            {
                channel.raw.access_hash
            }
            grammers_client::peer::Peer::Group(group) => match &group.raw {
                tl::enums::Chat::Channel(channel)
                    if channel.id == bare && !channel.min =>
                {
                    channel.access_hash
                }
                _ => None,
            },
            _ => None,
        };
        if let Some(access_hash) = found {
            if access_hash != 0 {
                return Ok(tl::enums::InputPeer::Channel(
                    tl::types::InputPeerChannel {
                        channel_id: bare,
                        access_hash,
                    },
                ));
            }
        }
    }
    // vc287: archived-folder pass. iter_dialogs pages the main
    // list only; a drive channel the user archived is not in
    // it. Page folder 1 with upstream offset rules: offset
    // from the LAST DIALOG (peer + its top message),
    // exclude_pinned after page one, continue while a full
    // page came back regardless of top-message count.
    let mut offset_date = 0i32;
    let mut offset_id = 0i32;
    let mut offset_peer = tl::enums::InputPeer::Empty;
    let mut exclude_pinned = false;
    for _page in 0..50 {
        if cancel.load(Ordering::SeqCst) {
            return Err("ERROR:CANCELLED".to_string());
        }
        if Instant::now() >= deadline {
            return Err("ERROR:GET_DIALOGS_TIMEOUT".to_string());
        }
        let dialogs = tokio::time::timeout(
            MAIN_RPC_TIMEOUT.min(
                deadline.saturating_duration_since(Instant::now()),
            ),
            client.invoke(&tl::functions::messages::GetDialogs {
                exclude_pinned,
                folder_id: Some(1),
                offset_date,
                offset_id,
                offset_peer: offset_peer.clone(),
                limit: 100,
                hash: 0,
            }),
        )
        .await
        .map_err(|_| "ERROR:GET_DIALOGS_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:GET_DIALOGS:{}", rpc_name(&e)))?;
        let (dialog_list, chats, messages, users) = match dialogs {
            tl::enums::messages::Dialogs::Dialogs(d) => {
                (d.dialogs, d.chats, d.messages, d.users)
            }
            tl::enums::messages::Dialogs::Slice(d) => {
                (d.dialogs, d.chats, d.messages, d.users)
            }
            tl::enums::messages::Dialogs::NotModified(_) => {
                return Err("ERROR:DIALOGS_NOT_MODIFIED".to_string())
            }
        };
        for chat in &chats {
            if let tl::enums::Chat::Channel(channel) = chat {
                if channel.id == bare && !channel.min {
                    if let Some(access_hash) = channel.access_hash {
                        if access_hash != 0 {
                            return Ok(tl::enums::InputPeer::Channel(
                                tl::types::InputPeerChannel {
                                    channel_id: bare,
                                    access_hash,
                                },
                            ));
                        }
                    }
                }
            }
        }
        if dialog_list.len() < 100 {
            break;
        }
        exclude_pinned = true;
        let Some(tl::enums::Dialog::Dialog(last)) = dialog_list.last()
        else {
            break;
        };
        // Checker D2: message ids are per-peer, so match the
        // top message by peer AND id; a service/empty top
        // message cannot form a consistent offset triple, so
        // stop paging instead of repeating pages.
        let top = messages.iter().find_map(|m| match m {
            tl::enums::Message::Message(msg)
                if msg.id == last.top_message
                    && msg.peer_id == last.peer =>
            {
                Some(msg)
            }
            _ => None,
        });
        match top {
            Some(top) => {
                offset_date = top.date;
                offset_id = top.id;
            }
            None => break,
        }
        offset_peer = match &last.peer {
            tl::enums::Peer::Channel(peer) => {
                let hash = chats.iter().find_map(|c| match c {
                    tl::enums::Chat::Channel(ch)
                        if ch.id == peer.channel_id =>
                    {
                        ch.access_hash
                    }
                    _ => None,
                });
                match hash {
                    Some(access_hash) => {
                        tl::enums::InputPeer::Channel(
                            tl::types::InputPeerChannel {
                                channel_id: peer.channel_id,
                                access_hash,
                            },
                        )
                    }
                    None => break,
                }
            }
            tl::enums::Peer::User(peer) => {
                let hash = users.iter().find_map(|u| match u {
                    tl::enums::User::User(user)
                        if user.id == peer.user_id =>
                    {
                        user.access_hash
                    }
                    _ => None,
                });
                match hash {
                    Some(access_hash) => tl::enums::InputPeer::User(
                        tl::types::InputPeerUser {
                            user_id: peer.user_id,
                            access_hash,
                        },
                    ),
                    None => break,
                }
            }
            tl::enums::Peer::Chat(peer) => {
                tl::enums::InputPeer::Chat(tl::types::InputPeerChat {
                    chat_id: peer.chat_id,
                })
            }
        };
    }
    Err("ERROR:CHANNEL_NOT_FOUND".to_string())
}

fn extract_message_id(updates: &tl::enums::Updates, random_id: i64) -> Option<i64> {
    let list: Vec<&tl::enums::Update> = match updates {
        tl::enums::Updates::Updates(u) => u.updates.iter().collect(),
        tl::enums::Updates::Combined(u) => u.updates.iter().collect(),
        tl::enums::Updates::UpdateShortMessage(u) => return Some(u.id as i64),
        tl::enums::Updates::UpdateShortChatMessage(u) => return Some(u.id as i64),
        tl::enums::Updates::UpdateShort(u) => vec![&u.update],
        tl::enums::Updates::TooLong => vec![],
        tl::enums::Updates::UpdateShortSentMessage(u) => return Some(u.id as i64),
    };
    for update in &list {
        if let tl::enums::Update::MessageId(m) = update {
            if m.random_id == random_id {
                return Some(m.id as i64);
            }
        }
    }
    for update in &list {
        match update {
            tl::enums::Update::NewChannelMessage(m) => {
                if let tl::enums::Message::Message(msg) = &m.message {
                    return Some(msg.id as i64);
                }
            }
            tl::enums::Update::NewMessage(m) => {
                if let tl::enums::Message::Message(msg) = &m.message {
                    return Some(msg.id as i64);
                }
            }
            _ => {}
        }
    }
    None
}

fn md5_hex(path: &str) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("ERROR:OPEN:{e}"))?;
    let mut hasher = Md5::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = file.read(&mut buf).map_err(|e| format!("ERROR:READ:{e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect())
}

#[cfg(target_os = "android")]
mod jni_bridge {
    use super::*;
    use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue};
    use jni::sys::{jint, jlong};
    use jni::{JNIEnv, JavaVM};

    fn to_string(env: &mut JNIEnv, s: &JString) -> String {
        env.get_string(s).map(|v| v.into()).unwrap_or_default()
    }

    struct JniSink {
        vm: JavaVM,
        callback: GlobalRef,
    }

    impl JniSink {
        fn call(&self, method: &str, sig: &str, args: &[JValue]) {
            if let Ok(mut env) = self.vm.attach_current_thread() {
                let _ = env.call_method(&self.callback, method, sig, args);
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                }
            }
        }
    }

    impl ProgressSink for JniSink {
        fn on_acked(&self, acked: u64, total: u64, part: usize, parts: usize) {
            self.call(
                "onAcked",
                "(JJII)V",
                &[
                    JValue::Long(acked as i64),
                    JValue::Long(total as i64),
                    JValue::Int(part as i32),
                    JValue::Int(parts as i32),
                ],
            );
        }
        fn on_resume_state(&self, json: &str) {
            if let Ok(mut env) = self.vm.attach_current_thread() {
                if let Ok(jstr) = env.new_string(json) {
                    let _ = env.call_method(
                        &self.callback,
                        "onResumeState",
                        "(Ljava/lang/String;)V",
                        &[JValue::Object(&JObject::from(jstr))],
                    );
                    if env.exception_check().unwrap_or(false) {
                        let _ = env.exception_clear();
                    }
                }
            }
        }
        fn on_lanes_live(
            &self,
            alive: usize,
            requested: usize,
            window: usize,
            in_flight_cap: usize,
            endpoint_kind: &str,
        ) {
            if let Ok(mut env) = self.vm.attach_current_thread() {
                if let Ok(jstr) = env.new_string(endpoint_kind) {
                    let _ = env.call_method(
                        &self.callback,
                        "onLanesLive",
                        "(IIIILjava/lang/String;)V",
                        &[
                            JValue::Int(alive as i32),
                            JValue::Int(requested as i32),
                            JValue::Int(window as i32),
                            JValue::Int(in_flight_cap as i32),
                            JValue::Object(&JObject::from(jstr)),
                        ],
                    );
                    if env.exception_check().unwrap_or(false) {
                        let _ = env.exception_clear();
                    }
                }
            }
        }
        fn on_wait(&self, seconds: u64, premium: bool, waiting_lanes: usize, total_lanes: usize) {
            self.call(
                "onWait",
                "(JZII)V",
                &[
                    JValue::Long(seconds as i64),
                    JValue::Bool(premium as u8),
                    JValue::Int(waiting_lanes as i32),
                    JValue::Int(total_lanes as i32),
                ],
            );
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeVersion(
        env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jstring {
        env.new_string("fastupload-0.4.0 grammers-0.12+enqueue lanes=1,2,4,8 window=4 pacing=8conn-16inflight flood-per-lane temp-key-bound vc295-telegraph-route perf_cat tz_offset")
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeOpen(
        mut env: JNIEnv,
        _class: JClass,
        session: JByteArray,
        api_id: jint,
        api_hash: JString,
        device_model: JString,
        system_version: JString,
        app_version: JString,
        init_params: JString,
    ) -> jni::sys::jbyteArray {
        let bytes = if session.is_null() {
            None
        } else {
            env.convert_byte_array(&session).ok()
        };
        match Engine::open(
            bytes.as_deref(),
            api_id,
            to_string(&mut env, &api_hash),
            to_string(&mut env, &device_model),
            to_string(&mut env, &system_version),
            to_string(&mut env, &app_version),
            to_string(&mut env, &init_params),
        ) {
            Ok(engine) => env
                .byte_array_from_slice(&engine.session_bytes())
                .map(|a| a.into_raw())
                .unwrap_or(std::ptr::null_mut()),
            Err(_) => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeSessionBytes(
        env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jbyteArray {
        match current_engine() {
            Some(engine) => env
                .byte_array_from_slice(&engine.session_bytes())
                .map(|a| a.into_raw())
                .unwrap_or(std::ptr::null_mut()),
            None => std::ptr::null_mut(),
        }
    }

    fn string_result(env: &mut JNIEnv, value: String) -> jni::sys::jstring {
        env.new_string(value)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeExportLoginToken(
        mut env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jstring {
        let value = current_engine()
            .map(|e| e.export_login_token())
            .unwrap_or_else(|| "ERROR:NOT_OPEN".into());
        string_result(&mut env, value)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeAuthorizedUser(
        mut env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jstring {
        let value = current_engine()
            .map(|e| e.authorized_user())
            .unwrap_or_else(|| "ERROR:NOT_OPEN".into());
        string_result(&mut env, value)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeLogout(
        mut env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jstring {
        let value = current_engine()
            .map(|e| e.logout())
            .unwrap_or_else(|| "ERROR:NOT_OPEN".into());
        string_result(&mut env, value)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeCheckPassword(
        mut env: JNIEnv,
        _class: JClass,
        password: JString,
    ) -> jni::sys::jstring {
        let password = to_string(&mut env, &password);
        let value = current_engine()
            .map(|e| e.check_password(&password))
            .unwrap_or_else(|| "ERROR:NOT_OPEN".into());
        string_result(&mut env, value)
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeClose(
        _env: JNIEnv,
        _class: JClass,
    ) {
        Engine::close();
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeCancelUpload(
        _env: JNIEnv,
        _class: JClass,
    ) {
        if let Some(engine) = current_engine() {
            engine.request_cancel();
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeUpload(
        mut env: JNIEnv,
        _class: JClass,
        path: JString,
        tdlib_chat_id: jlong,
        caption: JString,
        mime_type: JString,
        file_name: JString,
        lanes: jint,
        premium: jni::sys::jboolean,
        resume_json: JString,
        random_id: jlong,
        mtime_ms: jlong,
        callback: JObject,
    ) -> jni::sys::jstring {
        let Some(engine) = current_engine() else {
            return string_result(&mut env, "ERROR:NOT_OPEN".into());
        };
        let vm = match env.get_java_vm() {
            Ok(vm) => vm,
            Err(_) => return string_result(&mut env, "ERROR:JVM".into()),
        };
        let callback_ref = match env.new_global_ref(&callback) {
            Ok(r) => r,
            Err(_) => return string_result(&mut env, "ERROR:CALLBACK".into()),
        };
        let sink: Arc<dyn ProgressSink> = Arc::new(JniSink {
            vm,
            callback: callback_ref,
        });
        let request = UploadRequest {
            path: to_string(&mut env, &path),
            tdlib_chat_id,
            caption: to_string(&mut env, &caption),
            mime_type: to_string(&mut env, &mime_type),
            file_name: to_string(&mut env, &file_name),
            lanes: sanitize_lanes(lanes),
            premium: premium != 0,
            resume_json: to_string(&mut env, &resume_json),
            random_id,
            mtime_ms,
        };
        let value = match engine.upload(request, sink) {
            Ok(outcome) => format!(
                "DONE|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}",
                outcome.message_id,
                outcome.dc_id,
                outcome.media_endpoint,
                outcome.acked_bytes,
                outcome.elapsed_ms,
                outcome.lanes_used,
                outcome.flood_waits,
                outcome.window_per_connection,
                outcome.endpoint_count,
                outcome.lane_stats,
                outcome.endpoint_kind
            ),
            Err(error) => error,
        };
        string_result(&mut env, value)
    }
}


/// vc288/vc289 endpoint tier actually used by the lanes.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum EndpointKind {
    MediaOnly,
    Main,
    ThisDc,
    Session,
    Hostname,
}

impl EndpointKind {
    /// vc291: lanes run on the bound temp key; marker/DONE name
    /// it truthfully beside the endpoint tier.
    pub fn temp_str(&self) -> &'static str {
        match self {
            EndpointKind::MediaOnly => "media-temp",
            EndpointKind::Main => "main-temp",
            EndpointKind::ThisDc => "thisdc-temp",
            EndpointKind::Session => "session-temp",
            EndpointKind::Hostname => "hostname-temp",
        }
    }

    pub fn as_str(&self) -> &'static str {
        match self {
            EndpointKind::MediaOnly => "media",
            EndpointKind::Main => "main",
            EndpointKind::ThisDc => "thisdc",
            EndpointKind::Session => "session",
            EndpointKind::Hostname => "hostname",
        }
    }
}

/// vc289 diagnostic counts for the decline marker: why
/// selection came up empty, decisive in Pranto's next video
/// (vc287/vc288 plain text was identical, no version shown).
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct EndpointDiag {
    pub total: usize,
    pub home_opts: usize,
    pub this_opts: usize,
    pub main_usable: usize,
    pub media_usable: usize,
    pub excl_tcpo: usize,
    pub excl_cdn: usize,
    pub excl_secret: usize,
    pub excl_badport: usize,
    pub hostname: usize,
    pub session_addr: bool,
    pub auth_this: bool,
}

impl EndpointDiag {
    pub fn encode(&self, home_dc: i32, this_dc: i32) -> String {
        format!(
            "home{}.this{}.total{}.homeopts{}.thisopts{}.main{}.media{}.tcpo{}.cdn{}.secret{}.badport{}.host{}.sess{}.auththis{}",
            home_dc,
            this_dc,
            self.total,
            self.home_opts,
            self.this_opts,
            self.main_usable,
            self.media_usable,
            self.excl_tcpo,
            self.excl_cdn,
            self.excl_secret,
            self.excl_badport,
            self.hostname,
            self.session_addr as u8,
            self.auth_this as u8,
        )
    }
}

pub struct EndpointSelection {
    pub endpoints: Vec<SocketAddr>,
    pub kind: EndpointKind,
    /// DC whose auth key the lanes must use; endpoints are
    /// always that DC's (session tier: proven home pair).
    pub auth_dc: i32,
    /// Server class of the winning tier: media-only endpoints
    /// need negative dc in p_q_inner_data_temp_dc (vc291),
    /// whatever the tier label says.
    pub media_only: bool,
    pub diag: EndpointDiag,
    pub hostname_candidates: Vec<(String, u16, i32, bool)>,
}

fn parse_option_addr(o: &tl::types::DcOption) -> Option<SocketAddr> {
    if let Ok(ip) = o.ip_address.parse::<Ipv4Addr>() {
        Some(SocketAddr::V4(SocketAddrV4::new(ip, o.port as u16)))
    } else if let Ok(ip) = o.ip_address.parse::<Ipv6Addr>() {
        Some(SocketAddr::V6(SocketAddrV6::new(
            ip,
            o.port as u16,
            0,
            0,
        )))
    } else {
        None
    }
}

fn is_hostname(value: &str) -> bool {
    !value.is_empty()
        && value.len() <= 253
        && value
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '-')
        && value.chars().any(|c| c.is_ascii_alphabetic())
}

/// vc289 tier chain: config main home -> config media home ->
/// config this_dc (only when session holds an auth key for
/// that DC, so lanes never present the wrong DC's key) ->
/// session dc_option(home) address (proven main-pool pair) ->
/// hostname candidates for DNS. tcpo/cdn/secret/bad-port
/// options are never usable plain lane endpoints; IPv6
/// literals are parsed (vc288 excluded them). Deduped in
/// config order. Empty only when every tier is empty, and
/// then diag names the counts.
pub fn select_upload_endpoints_v2(
    options: &[&tl::types::DcOption],
    home_dc: i32,
    this_dc: i32,
    session_addr: Option<SocketAddr>,
    auth_this_dc: bool,
) -> EndpointSelection {
    let mut diag = EndpointDiag {
        total: options.len(),
        session_addr: session_addr.is_some(),
        auth_this: auth_this_dc,
        ..Default::default()
    };
    let flags_ok = |o: &tl::types::DcOption| {
        !o.tcpo_only
            && !o.cdn
            && o.secret.is_none()
            && (1..=65535).contains(&o.port)
    };
    for o in options {
        if o.id == home_dc {
            diag.home_opts += 1;
        }
        if o.id == this_dc {
            diag.this_opts += 1;
        }
        if o.id == home_dc || o.id == this_dc {
            if o.tcpo_only {
                diag.excl_tcpo += 1;
            }
            if o.cdn {
                diag.excl_cdn += 1;
            }
            if o.secret.is_some() {
                diag.excl_secret += 1;
            }
            if !(1..=65535).contains(&o.port) {
                diag.excl_badport += 1;
            }
            if flags_ok(o) && parse_option_addr(o).is_none() {
                if is_hostname(&o.ip_address) {
                    diag.hostname += 1;
                }
            }
            if o.id == home_dc && flags_ok(o) {
                if parse_option_addr(o).is_some() {
                    if o.media_only {
                        diag.media_usable += 1;
                    } else {
                        diag.main_usable += 1;
                    }
                }
            }
        }
    }
    let tier = |dc: i32, want_media: bool| -> Vec<SocketAddr> {
        let mut out: Vec<SocketAddr> = Vec::new();
        for o in options
            .iter()
            .filter(|o| o.id == dc && o.media_only == want_media && flags_ok(o))
        {
            if let Some(addr) = parse_option_addr(o) {
                if !out.contains(&addr) {
                    out.push(addr);
                }
            }
        }
        out
    };
    let mut hostname_candidates: Vec<(String, u16, i32, bool)> = Vec::new();
    let mut host_dcs = vec![home_dc];
    if this_dc != home_dc && auth_this_dc {
        host_dcs.push(this_dc);
    }
    for dc in host_dcs {
        for want_media in [false, true] {
            for o in options.iter().filter(|o| {
                o.id == dc && o.media_only == want_media && flags_ok(o)
            }) {
                if parse_option_addr(o).is_none()
                    && is_hostname(&o.ip_address)
                {
                    let cand = (o.ip_address.clone(), o.port as u16, dc, want_media);
                    if !hostname_candidates.contains(&cand) {
                        hostname_candidates.push(cand);
                    }
                }
            }
        }
    }
    let mut tiers: Vec<(Vec<SocketAddr>, EndpointKind, i32, bool)> = vec![
        (tier(home_dc, false), EndpointKind::Main, home_dc, false),
        (tier(home_dc, true), EndpointKind::MediaOnly, home_dc, true),
    ];
    if this_dc != home_dc && auth_this_dc {
        tiers.push((tier(this_dc, false), EndpointKind::ThisDc, this_dc, false));
        tiers.push((tier(this_dc, true), EndpointKind::ThisDc, this_dc, true));
    }
    if let Some(addr) = session_addr {
        tiers.push((vec![addr], EndpointKind::Session, home_dc, false));
    }
    for (endpoints, kind, auth_dc, media_only) in tiers {
        if !endpoints.is_empty() {
            return EndpointSelection {
                endpoints,
                kind,
                auth_dc,
                media_only,
                diag,
                hostname_candidates,
            };
        }
    }
    EndpointSelection {
        endpoints: Vec::new(),
        kind: EndpointKind::Main,
        auth_dc: home_dc,
        media_only: false,
        diag,
        hostname_candidates,
    }
}

/// vc288 wrapper kept for its tests/callers.
pub fn select_upload_endpoints(
    options: &[&tl::types::DcOption],
    home_dc: i32,
) -> (Vec<SocketAddr>, EndpointKind) {
    let sel = select_upload_endpoints_v2(options, home_dc, home_dc, None, false);
    (sel.endpoints, sel.kind)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn dc_option(
        id: i32,
        ip: &str,
        media_only: bool,
    ) -> tl::types::DcOption {
        tl::types::DcOption {
            ipv6: false,
            media_only,
            tcpo_only: false,
            cdn: false,
            r#static: false,
            this_port_only: false,
            id,
            ip_address: ip.to_string(),
            port: 443,
            secret: None,
        }
    }

    #[test]
    fn vc288_no_media_only_falls_back_to_home_main_endpoints() {
        // Pranto vc287 config shape: home DC 5, main only.
        let mut tcpo = dc_option(5, "91.108.56.102", false);
        tcpo.tcpo_only = true;
        let mut v6 = dc_option(5, "2001:db8::1", false);
        v6.ipv6 = true;
        let mut cdn = dc_option(5, "91.108.56.103", false);
        cdn.cdn = true;
        let mut secret = dc_option(5, "91.108.56.104", false);
        secret.secret = Some(vec![1, 2, 3]);
        let opts = vec![
            dc_option(5, "91.108.56.100", false),
            dc_option(5, "91.108.56.101", false),
            dc_option(5, "91.108.56.100", false), // duplicate
            tcpo,
            v6,
            cdn,
            secret,
            dc_option(2, "149.154.167.51", true), // other DC media
        ];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let (endpoints, kind) = select_upload_endpoints(&refs, 5);
        assert_eq!(kind, EndpointKind::Main);
        assert_eq!(
            endpoints.iter().map(|a| a.to_string()).collect::<Vec<_>>(),
            vec![
                "91.108.56.100:443",
                "91.108.56.101:443",
                "[2001:db8::1]:443"
            ]
        );
    }

    #[test]
    fn vc288_main_preferred_media_only_last_resort() {
        // Official upload behaviour: regular endpoints even
        // when media-only ones are offered (DC2/DC4 shape).
        let opts = vec![
            dc_option(4, "91.108.56.200", true),
            dc_option(4, "91.108.56.100", false),
        ];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let (endpoints, kind) = select_upload_endpoints(&refs, 4);
        assert_eq!(kind, EndpointKind::Main);
        assert_eq!(endpoints.len(), 1);
        assert_eq!(endpoints[0].to_string(), "91.108.56.100:443");
        // Media-only alone still engages rather than failing.
        let opts = vec![dc_option(4, "91.108.56.200", true)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let (endpoints, kind) = select_upload_endpoints(&refs, 4);
        assert_eq!(kind, EndpointKind::MediaOnly);
        assert_eq!(endpoints.len(), 1);
    }

    #[test]
    fn vc288_nothing_usable_selects_empty() {
        let mut tcpo = dc_option(5, "91.108.56.102", true);
        tcpo.tcpo_only = true;
        let opts = vec![tcpo, dc_option(2, "149.154.167.51", false)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let (endpoints, _) = select_upload_endpoints(&refs, 5);
        assert!(endpoints.is_empty());
    }


    #[test]
    fn vc289_home_this_mismatch_uses_this_dc_only_with_auth() {
        // Shape A: home 5, config this_dc 2, usable only id 2.
        let opts = vec![dc_option(2, "149.154.167.51", false)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        // Without auth key for DC2: never present home key there.
        let sel = select_upload_endpoints_v2(&refs, 5, 2, None, false);
        assert!(sel.endpoints.is_empty());
        assert_eq!(sel.diag.home_opts, 0);
        assert_eq!(sel.diag.this_opts, 1);
        // With DC2 auth key: this_dc tier, auth_dc=2.
        let sel = select_upload_endpoints_v2(&refs, 5, 2, None, true);
        assert_eq!(sel.kind, EndpointKind::ThisDc);
        assert_eq!(sel.auth_dc, 2);
        assert_eq!(sel.endpoints.len(), 1);
    }

    #[test]
    fn vc289_all_home_excluded_falls_to_session_address() {
        // Shape B: home options tcpo/cdn/secret only.
        let mut tcpo = dc_option(5, "91.108.56.102", false);
        tcpo.tcpo_only = true;
        let mut cdn = dc_option(5, "91.108.56.103", false);
        cdn.cdn = true;
        let mut secret = dc_option(5, "91.108.56.104", false);
        secret.secret = Some(vec![1]);
        let opts = vec![tcpo, cdn, secret];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let session_addr: SocketAddr = "91.108.56.100:443".parse().unwrap();
        let sel =
            select_upload_endpoints_v2(&refs, 5, 5, Some(session_addr), false);
        assert_eq!(sel.kind, EndpointKind::Session);
        assert_eq!(sel.auth_dc, 5);
        assert_eq!(sel.endpoints, vec![session_addr]);
        assert_eq!(sel.diag.excl_tcpo, 1);
        assert_eq!(sel.diag.excl_cdn, 1);
        assert_eq!(sel.diag.excl_secret, 1);
        assert!(sel.diag.encode(5, 5).contains("sess1"));
    }

    #[test]
    fn vc289_hostname_and_ipv6_shapes() {
        // Shape C: hostname ip_address -> DNS candidates, diag host1.
        let opts = vec![dc_option(5, "dc5.example.invalid", false)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let sel = select_upload_endpoints_v2(&refs, 5, 5, None, false);
        assert!(sel.endpoints.is_empty());
        assert_eq!(sel.hostname_candidates.len(), 1);
        assert_eq!(sel.hostname_candidates[0].2, 5);
        assert_eq!(sel.diag.hostname, 1);
        // Shape D: IPv6-only home engages directly.
        let mut v6 = dc_option(5, "2001:db8::9", false);
        v6.ipv6 = true;
        let opts = vec![v6];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let sel = select_upload_endpoints_v2(&refs, 5, 5, None, false);
        assert_eq!(sel.kind, EndpointKind::Main);
        assert_eq!(sel.endpoints[0].to_string(), "[2001:db8::9]:443");
    }

    #[test]
    fn vc291_media_class_flag_follows_winning_tier() {
        // this_dc media-only tier: kind ThisDc, class media.
        let opts = vec![dc_option(2, "149.154.167.51", true)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let sel = select_upload_endpoints_v2(&refs, 5, 2, None, true);
        assert_eq!(sel.kind, EndpointKind::ThisDc);
        assert!(sel.media_only);
        // Hostname media candidate carries its class.
        let opts = vec![dc_option(5, "dc5.example.invalid", true)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let sel = select_upload_endpoints_v2(&refs, 5, 5, None, false);
        assert_eq!(sel.hostname_candidates.len(), 1);
        assert!(sel.hostname_candidates[0].3);
        // Main tier stays main class.
        let opts = vec![dc_option(5, "91.108.56.100", false)];
        let refs: Vec<&tl::types::DcOption> = opts.iter().collect();
        let sel = select_upload_endpoints_v2(&refs, 5, 5, None, false);
        assert!(!sel.media_only);
    }

    #[test]
    fn claimed_part_requeues_on_lane_panic_drop() {
        // D3: lane claims part 3, panics; Drop must return it
        // to the queue for surviving lanes, exactly once.
        let queue: Arc<Mutex<VecDeque<usize>>> =
            Arc::new(Mutex::new(VecDeque::from([4usize])));
        let acked: Arc<Mutex<Vec<bool>>> =
            Arc::new(Mutex::new(vec![false; 5]));
        let q2 = Arc::clone(&queue);
        let a2 = Arc::clone(&acked);
        let result = std::panic::catch_unwind(move || {
            let mut claimed = ClaimedPart::new(q2, a2);
            claimed.claim(3);
            panic!("lane died holding part 3");
        });
        assert!(result.is_err());
        let q: Vec<usize> =
            queue.lock().unwrap().iter().copied().collect();
        assert_eq!(q, vec![4, 3]);
        // Acked/released claims never requeue.
        let mut done = ClaimedPart::new(
            Arc::clone(&queue),
            Arc::clone(&acked),
        );
        done.claim(4);
        done.release();
        drop(done);
        let q: Vec<usize> =
            queue.lock().unwrap().iter().copied().collect();
        assert_eq!(q, vec![4, 3]);
    }

    #[test]
    fn vc286_window_is_official_shape() {
        // 4 connections x 4 in flight = 16 parts = 8 MiB budget.
        assert_eq!(WINDOW_PER_CONNECTION, 4);
        assert_eq!(4 * WINDOW_PER_CONNECTION * PART_SIZE, 8 * 1024 * 1024);
        assert_eq!(percentile_ms(&[], 95), 0);
        assert_eq!(percentile_ms(&[10, 20, 30, 40], 50), 20);
        assert_eq!(percentile_ms(&[10, 20, 30, 40], 95), 40);
        let mut stats = LaneStats::new(
            2,
            "1.2.3.4:443".parse().unwrap(),
        );
        stats.acked = 3;
        stats.ack_latency_ms = vec![100, 300, 200];
        let rendered = format_lane_stats(&[stats]);
        assert!(rendered.contains("lane2:ep=1.2.3.4:443"), "{rendered}");
        assert!(rendered.contains("ack=3:p50=200:p95=300"), "{rendered}");
        assert!(!rendered.contains('|'));
    }

    #[test]
    fn guardian_d1_exhausted_regardless_of_rx() {
        // Errored part: attempt already counted, rx == None
        // (enqueued=false) at the cap -> exhausted, no recount.
        let mut parts = vec![(MAX_PART_ATTEMPTS, false), (0, true)];
        assert!(sweep_transport_dead(
            parts.iter_mut().map(|(a, e)| (a, *e))
        ));
        assert_eq!(parts, vec![(MAX_PART_ATTEMPTS, false), (1, true)]);
        // Enqueued part reaching the cap in the sweep.
        let mut parts = vec![(MAX_PART_ATTEMPTS - 1, true)];
        assert!(sweep_transport_dead(
            parts.iter_mut().map(|(a, e)| (a, *e))
        ));
        // Below the cap either way: not exhausted, rx-None part
        // is not double-counted.
        let mut parts = vec![(MAX_PART_ATTEMPTS - 1, false), (0, true)];
        assert!(!sweep_transport_dead(
            parts.iter_mut().map(|(a, e)| (a, *e))
        ));
        assert_eq!(
            parts,
            vec![(MAX_PART_ATTEMPTS - 1, false), (1, true)]
        );
    }

    #[test]
    fn guardian_d2_lanes_capped_by_remaining_queue() {
        assert_eq!(capped_lanes(4, 256), 4);
        assert_eq!(capped_lanes(4, 2), 2);
        assert_eq!(capped_lanes(8, 3), 3);
        assert_eq!(capped_lanes(4, 1), 1);
        assert_eq!(capped_lanes(4, 0), 0);
        assert_eq!(in_flight_cap(4, 256), 16);
        assert_eq!(in_flight_cap(2, 2), 2);
        assert_eq!(in_flight_cap(3, 5), 5);
        assert_eq!(in_flight_cap(1, 1), 1);
    }

    #[test]
    fn lanes_snap_to_proof_set() {
        assert_eq!(sanitize_lanes(1), 1);
        assert_eq!(sanitize_lanes(2), 2);
        assert_eq!(sanitize_lanes(4), 4);
        assert_eq!(sanitize_lanes(8), 8);
        assert_eq!(sanitize_lanes(3), 4);
        assert_eq!(sanitize_lanes(0), 4);
        assert_eq!(sanitize_lanes(64), 4);
    }

    #[test]
    fn part_geometry_128mb() {
        let size = 128 * 1024 * 1024u64;
        assert_eq!(part_count(size), 256);
        assert_eq!(part_len(size, 255), PART_SIZE);
        assert_eq!(part_len(size + 1, 256), 1);
        assert_eq!(part_count(0), 1);
    }

    #[test]
    fn bare_channel_conversion() {
        assert_eq!(bare_channel_id(-1001234567890), Some(1234567890));
        assert_eq!(bare_channel_id(0), None);
        assert_eq!(bare_channel_id(-12345), None);
    }

    #[test]
    fn base64url_token_shape() {
        assert_eq!(base64url_nopad(b""), "");
        assert_eq!(base64url_nopad(b"f"), "Zg");
        assert_eq!(base64url_nopad(b"fo"), "Zm8");
        assert_eq!(base64url_nopad(b"foo"), "Zm9v");
        assert_eq!(base64url_nopad(&[0xfb, 0xff]), "-_8");
    }

    #[test]
    #[test]
    fn pacing_caps_free_and_premium() {
        // vc293 Telegraph shape: 8 requested free -> 8 lanes
        // x window 2, 16 in flight.
        assert_eq!(pacing(8, false, 251), (8, 2, 16));
        assert_eq!(pacing(8, true, 251), (8, 2, 16));
        assert_eq!(pacing(4, false, 251), (4, 4, 16));
        assert_eq!(pacing(2, false, 251), (2, 4, 8));
        assert_eq!(pacing(1, false, 251), (1, 4, 4));
        assert_eq!(pacing(8, false, 2), (2, 4, 2));
        assert_eq!(pacing(8, true, 0).0, 0);
    }

    #[test]
    fn flood_parse() {
        assert_eq!(flood_wait_seconds("FLOOD_WAIT", Some(7)), Some((7, false)));
        assert_eq!(
            flood_wait_seconds("FLOOD_PREMIUM_WAIT", Some(30)),
            Some((30, true))
        );
        assert_eq!(flood_wait_seconds("PEER_FLOOD", Some(7)), None);
    }

    #[test]
    fn session_blob_round_trip() {
        let mut data = SessionData::default();
        data.home_dc = 4;
        let option = data.dc_options.get_mut(&4).unwrap();
        option.auth_key = Some([7u8; 256]);
        let bytes = serialize_session(&data);
        let back = deserialize_session(&bytes).expect("round trip");
        assert_eq!(back.home_dc, 4);
        assert_eq!(back.dc_options[&4].auth_key, Some([7u8; 256]));
        assert_eq!(back.dc_options[&4].ipv4, data.dc_options[&4].ipv4);
        assert!(deserialize_session(b"garbage").is_none());
        assert!(deserialize_session(&bytes[..bytes.len() - 1]).is_none());
    }

    #[test]
    fn resume_round_trip_and_geometry_guard() {
        let size = 3 * PART_SIZE as u64 + 5;
        let acked = vec![true, false, true, false];
        let json = resume_json(42, size, 123, "a\"b.bin", -1001, 99, &acked);
        let parsed = parse_resume(&json, size).expect("parse");
        assert_eq!(parsed.file_id, 42);
        assert_eq!(parsed.acked, acked);
        assert!(parse_resume(&json, size + 1).is_none());
        assert!(parse_resume("{}", size).is_none());
    }

    #[test]
    fn vc291_bind_envelope_round_trip() {
        // vc291: bind_auth_key_inner encrypted MTProto v1 under the
        // permanent key must decrypt back to the exact fields, with
        // perm id + msg_key prefix and 16-byte alignment.
        let perm_key: [u8; 256] = std::array::from_fn(|i| (i * 7 + 3) as u8);
        let perm_id = auth_key_id_of(&perm_key);
        let msg_id = 0x1234_5678_9abc_def0i64;
        let out = bind_encrypted_message(
            &perm_key,
            msg_id,
            424242,
            -987654321,
            perm_id,
            555000111,
            1_800_000_000,
            [9u8; 16],
            &[5u8; 16],
        );
        assert_eq!(i64::from_le_bytes(out[0..8].try_into().unwrap()), perm_id);
        let msg_key: [u8; 16] = out[8..24].try_into().unwrap();
        let mut plain = out[24..].to_vec();
        assert_eq!(plain.len() % 16, 0);
        let (key, iv) = keys_v1(&perm_key, &msg_key);
        grammers_crypto::aes::ige_decrypt(&mut plain, &key, &iv);
        // msg_key = substr(sha1(unpadded plaintext),4,16); unpadded
        // length = 16 random + 8 msg_id + 4 seqno + 4 len + 40 inner.
        let expect: [u8; 16] = Sha1::digest(&plain[..72])[4..20].try_into().unwrap();
        assert_eq!(msg_key, expect);
        assert_eq!(i64::from_le_bytes(plain[16..24].try_into().unwrap()), msg_id);
        assert_eq!(i32::from_le_bytes(plain[24..28].try_into().unwrap()), 0);
        assert_eq!(i32::from_le_bytes(plain[28..32].try_into().unwrap()), 40);
        let inner = &plain[32..72];
        assert_eq!(
            u32::from_le_bytes(inner[0..4].try_into().unwrap()),
            0x75a3f765
        );
        assert_eq!(i64::from_le_bytes(inner[4..12].try_into().unwrap()), 424242);
        assert_eq!(
            i64::from_le_bytes(inner[12..20].try_into().unwrap()),
            -987654321
        );
        assert_eq!(i64::from_le_bytes(inner[20..28].try_into().unwrap()), perm_id);
        assert_eq!(
            i64::from_le_bytes(inner[28..36].try_into().unwrap()),
            555000111
        );
        assert_eq!(
            i32::from_le_bytes(inner[36..40].try_into().unwrap()),
            1_800_000_000
        );
        assert_eq!(EndpointKind::Main.temp_str(), "main-temp");
        assert_eq!(TEMP_KEY_EXPIRES_IN, 86400);
    }
}
