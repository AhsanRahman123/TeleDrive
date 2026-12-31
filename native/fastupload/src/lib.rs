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
//! - Upload lanes are pinned to `media_only` DC endpoints from
//!   `help.getConfig` for the account's home DC, one TCP connection
//!   per lane, and run no RPC other than connection init and
//!   `upload.saveFilePart` / `upload.saveBigFilePart`. If no
//!   media-only endpoint exists the upload fails closed instead of
//!   silently using a main endpoint and claiming media lanes.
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
use grammers_mtsender::{connect_with_auth, ServerAddr};
use grammers_tl_types as tl;
use md5::{Digest, Md5};

pub const DEVICE_MODEL: &str = "Pranto Drive Upload";
pub const PART_SIZE: usize = 512 * 1024;
pub const BIG_FILE_THRESHOLD: u64 = 10 * 1024 * 1024;
const MAX_PART_ATTEMPTS: u32 = 12;
const MAX_FLOOD_WAITS: u32 = 30;
/// A single flood wait longer than the executor stall watchdog
/// (180 s) must not park a lane silently: fail pre-send so the
/// TDLib fallback (which handles flood) runs; resume is saved.
const MAX_FLOOD_WAIT_SECONDS: u64 = 180;
const LANE_CONNECT_TIMEOUT: Duration = Duration::from_secs(30);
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
    fn on_wait(&self, seconds: u64, premium: bool);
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
            // NoRetries: flood waits must surface to our per-part
            // handler with evidence, not sleep silently in the pool.
            retry_policy: Box::new(NoRetries),
            ..Default::default()
        };
        let pool = SenderPool::with_configuration(Arc::clone(&session), api_id, params);
        let handle = pool.handle.thin.clone();
        let client = Client::new(pool.handle.clone());
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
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
    pub lanes_used: usize,
    pub flood_waits: u32,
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
        self.block_on(async move {
            upload_async(
                client,
                session,
                api_id,
                device_model,
                system_version,
                app_version,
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
    let peer = resolve_peer(&client, request.tdlib_chat_id).await?;
    if cancel.load(Ordering::SeqCst) {
        return Err("ERROR:CANCELLED".to_string());
    }

    // Media-only endpoint for the home DC, from the raw session's own
    // help.getConfig. Fail closed if none: never claim media lanes
    // over a main endpoint.
    let home_dc = session.home_dc_id().map_err(|_| "ERROR:SESSION".to_string())?;
    let config = tokio::time::timeout(
        MAIN_RPC_TIMEOUT,
        client.invoke(&tl::functions::help::GetConfig {}),
    )
    .await
    .map_err(|_| "ERROR:GET_CONFIG_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:GET_CONFIG:{}", rpc_name(&e)))?;
    let tl::enums::Config::Config(config) = config;
    let media_endpoint = config
        .dc_options
        .iter()
        .map(|tl::enums::DcOption::Option(o)| o)
        .filter(|o| o.id == home_dc && o.media_only && !o.tcpo_only && !o.ipv6)
        .filter_map(|o| {
            o.ip_address
                .parse::<Ipv4Addr>()
                .ok()
                .map(|ip| SocketAddr::V4(SocketAddrV4::new(ip, o.port as u16)))
        })
        .next()
        .ok_or_else(|| "ERROR:NO_MEDIA_ONLY_ENDPOINT".to_string())?;
    let auth_key = session
        .dc_option(home_dc)
        .map_err(|_| "ERROR:SESSION".to_string())?
        .and_then(|o| o.auth_key)
        .ok_or_else(|| "ERROR:NO_AUTH_KEY".to_string())?;

    // Elapsed measures lanes+send only: dialog paging and
    // getConfig setup are excluded so ABAB rates are clean.
    let started = Instant::now();
    let lanes = sanitize_lanes(request.lanes as i32).min(total_parts.max(1));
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
    let first_error: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
    let lane_error: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
    let fatal = Arc::new(AtomicBool::new(false));

    let mut lane_tasks = Vec::new();
    for _lane in 0..lanes {
        let acked = Arc::clone(&acked);
        let acked_bytes = Arc::clone(&acked_bytes);
        let flood_waits = Arc::clone(&flood_waits);
        let queue = Arc::clone(&queue);
        let first_error = Arc::clone(&first_error);
        let lane_error = Arc::clone(&lane_error);
        let fatal = Arc::clone(&fatal);
        let sink = Arc::clone(&sink);
        let cancel = Arc::clone(&cancel);
        let path = request.path.clone();
        let file_name = request.file_name.clone();
        let resume_chat_id = request.tdlib_chat_id;
        let resume_random_id = request.random_id;
        let resume_mtime_ms = request.mtime_ms;
        let device_model = device_model.clone();
        let system_version = system_version.clone();
        let app_version = app_version.clone();
        lane_tasks.push(tokio::spawn(async move {
            // One TCP connection per lane, media-only endpoint, the
            // raw session's OWN auth key, random MTProto session id
            // generated inside grammers per connection.
            let mut sender = match tokio::time::timeout(
                LANE_CONNECT_TIMEOUT,
                connect_with_auth(
                    grammers_mtproto_transport(),
                    ServerAddr::Tcp {
                        address: media_endpoint,
                    },
                    auth_key,
                ),
            )
            .await
            {
                Err(_) => {
                    set_first_error(
                        &lane_error,
                        "ERROR:LANE_CONNECT_TIMEOUT".to_string(),
                    );
                    return;
                }
                Ok(Ok(s)) => s,
                Ok(Err(e)) => {
                    set_first_error(&lane_error, format!("ERROR:LANE_CONNECT:{e}"));
                    return;
                }
            };
            // Connection init carries no account RPC beyond config;
            // after this the lane runs save*FilePart only.
            let init = tl::functions::InvokeWithLayer {
                layer: tl::LAYER,
                query: tl::functions::InitConnection {
                    api_id,
                    device_model: device_model.clone(),
                    system_version: system_version.clone(),
                    app_version: app_version.clone(),
                    system_lang_code: "en".into(),
                    lang_pack: "".into(),
                    lang_code: "en".into(),
                    proxy: None,
                    params: None,
                    query: tl::functions::help::GetConfig {},
                },
            };
            match tokio::time::timeout(LANE_CONNECT_TIMEOUT, sender.invoke(&init)).await {
                Err(_) => {
                    set_first_error(
                        &lane_error,
                        "ERROR:LANE_INIT_TIMEOUT".to_string(),
                    );
                    return;
                }
                Ok(Err(e)) => {
                    set_first_error(
                        &lane_error,
                        format!("ERROR:LANE_INIT:{}", rpc_name(&e)),
                    );
                    return;
                }
                Ok(Ok(_)) => {}
            }
            // D3: requeues a claimed part if this lane panics.
            let mut claimed = ClaimedPart::new(
                Arc::clone(&queue),
                Arc::clone(&acked),
            );
            let mut file = match File::open(&path) {
                Ok(f) => f,
                Err(e) => {
                    fatal.store(true, Ordering::SeqCst);
                    set_first_error(&first_error, format!("ERROR:OPEN:{e}"));
                    return;
                }
            };
            loop {
                if cancel.load(Ordering::SeqCst) {
                    fatal.store(true, Ordering::SeqCst);
                    set_first_error(&first_error, "ERROR:CANCELLED".to_string());
                    return;
                }
                if fatal.load(Ordering::SeqCst) {
                    return;
                }
                // Claim from the queue; empty queue with parts
                // still in flight on other lanes means wait: a
                // dying lane requeues its claimed part here.
                let index = loop {
                    if let Some(i) = queue.lock().unwrap().pop_front() {
                        break i;
                    }
                    if fatal.load(Ordering::SeqCst)
                        || cancel.load(Ordering::SeqCst)
                        || acked.lock().unwrap().iter().all(|a| *a)
                    {
                        return;
                    }
                    tokio::time::sleep(Duration::from_millis(50)).await;
                };
                claimed.claim(index);
                let len = part_len(size, index);
                let mut bytes = vec![0u8; len];
                if file
                    .seek(SeekFrom::Start(index as u64 * PART_SIZE as u64))
                    .is_err()
                    || file.read_exact(&mut bytes).is_err()
                {
                    fatal.store(true, Ordering::SeqCst);
                    set_first_error(&first_error, "ERROR:READ_PART".to_string());
                    return;
                }
                let mut attempts = 0u32;
                let mut waits = 0u32;
                loop {
                    if cancel.load(Ordering::SeqCst) {
                        fatal.store(true, Ordering::SeqCst);
                        set_first_error(&first_error, "ERROR:CANCELLED".to_string());
                        return;
                    }
                    // invokeWithoutUpdates: media lanes never pull
                    // updates (official media-session rule).
                    let invoke = async {
                        if big {
                            sender
                                .invoke(&tl::functions::InvokeWithoutUpdates {
                                    query: tl::functions::upload::SaveBigFilePart {
                                        file_id,
                                        file_part: index as i32,
                                        file_total_parts: total_parts as i32,
                                        bytes: bytes.clone(),
                                    },
                                })
                                .await
                        } else {
                            sender
                                .invoke(&tl::functions::InvokeWithoutUpdates {
                                    query: tl::functions::upload::SaveFilePart {
                                        file_id,
                                        file_part: index as i32,
                                        bytes: bytes.clone(),
                                    },
                                })
                                .await
                        }
                    };
                    let result = match tokio::time::timeout(
                        LANE_PART_TIMEOUT,
                        invoke,
                    )
                    .await
                    {
                        Ok(r) => r,
                        Err(_) => {
                            // Dead lane: count as attempt and
                            // reconnect below via the error path
                            // is complex; fail the lane honestly,
                            // resume keeps acked parts.
                            attempts += 1;
                            if attempts >= MAX_PART_ATTEMPTS {
                                set_first_error(
                                    &lane_error,
                                    format!("ERROR:PART_TIMEOUT:{index}"),
                                );
                                claimed.release();
                                queue.lock().unwrap().push_back(index);
                                return;
                            }
                            match reconnect_lane(
                                media_endpoint,
                                auth_key,
                                api_id,
                                &device_model,
                                &system_version,
                                &app_version,
                            )
                            .await
                            {
                                Ok(s2) => {
                                    sender = s2;
                                    continue;
                                }
                                Err(msg) => {
                                    set_first_error(&lane_error, msg);
                                    claimed.release();
                                queue.lock().unwrap().push_back(index);
                                    return;
                                }
                            }
                        }
                    };
                    match result {
                        Ok(true) => break,
                        Ok(false) => {
                            attempts += 1;
                            if attempts >= MAX_PART_ATTEMPTS {
                                set_first_error(
                                    &lane_error,
                                    format!("ERROR:PART_REJECTED:{index}"),
                                );
                                claimed.release();
                                queue.lock().unwrap().push_back(index);
                                return;
                            }
                        }
                        Err(e) => {
                            if let Some((seconds, premium)) = flood_of(&e) {
                                waits += 1;
                                flood_waits.fetch_add(1, Ordering::SeqCst);
                                if waits > MAX_FLOOD_WAITS {
                                    fatal.store(true, Ordering::SeqCst);
                                    set_first_error(
                                        &first_error,
                                        format!("ERROR:FLOOD_WAIT_EXHAUSTED:{seconds}"),
                                    );
                                    return;
                                }
                                if seconds > MAX_FLOOD_WAIT_SECONDS {
                                    fatal.store(true, Ordering::SeqCst);
                                    set_first_error(
                                        &first_error,
                                        format!(
                                            "ERROR:FLOOD_WAIT_TOO_LONG:{seconds}"
                                        ),
                                    );
                                    return;
                                }
                                sink.on_wait(seconds, premium);
                                // Honour the wait, interruptibly.
                                let mut remaining = seconds;
                                while remaining > 0 {
                                    if cancel.load(Ordering::SeqCst) {
                                        fatal.store(true, Ordering::SeqCst);
                                        set_first_error(
                                            &first_error,
                                            "ERROR:CANCELLED".to_string(),
                                        );
                                        return;
                                    }
                                    let step = remaining.min(1);
                                    tokio::time::sleep(Duration::from_secs(step)).await;
                                    remaining -= step;
                                }
                                continue;
                            }
                            attempts += 1;
                            if attempts >= MAX_PART_ATTEMPTS {
                                set_first_error(
                                    &lane_error,
                                    format!("ERROR:PART_{index}:{}", rpc_name(&e)),
                                );
                                claimed.release();
                                queue.lock().unwrap().push_back(index);
                                return;
                            }
                            tokio::time::sleep(Duration::from_millis(250 * attempts as u64))
                                .await;
                            // A dead lane connection must be rebuilt;
                            // grammers Sender is not reusable after a
                            // transport error, so reconnect this lane.
                            match reconnect_lane(
                                media_endpoint,
                                auth_key,
                                api_id,
                                &device_model,
                                &system_version,
                                &app_version,
                            )
                            .await
                            {
                                Ok(s) => sender = s,
                                Err(msg) => {
                                    set_first_error(&lane_error, msg);
                                    claimed.release();
                                queue.lock().unwrap().push_back(index);
                                    return;
                                }
                            }
                        }
                    }
                }
                let (acked_snapshot, total_acked) = {
                    let mut guard = acked.lock().unwrap();
                    guard[index] = true;
                    let total = acked_bytes.fetch_add(len as i64, Ordering::SeqCst) + len as i64;
                    (guard.clone(), total)
                };
                claimed.release();
                sink.on_resume_state(&resume_json(
                    file_id,
                    size,
                    resume_mtime_ms,
                    &file_name,
                    resume_chat_id,
                    resume_random_id,
                    &acked_snapshot,
                ));
                sink.on_acked(total_acked as u64, size, index, total_parts);
            }
        }));
    }
    // D3: a panicked lane is never silently swallowed. Its
    // claimed part was requeued by ClaimedPart::drop for the
    // survivors; if parts still remain unacked after every
    // lane exits, the panic is the named fatal cause instead
    // of survivors polling forever or a bare incomplete.
    let mut lane_panicked = false;
    for task in lane_tasks {
        if task.await.is_err() {
            lane_panicked = true;
        }
    }
    if lane_panicked && acked.lock().unwrap().iter().any(|a| !a) {
        fatal.store(true, Ordering::SeqCst);
        set_first_error(
            &first_error,
            "ERROR:LANE_PANICKED".to_string(),
        );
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
        dc_id: home_dc,
        media_endpoint: media_endpoint.to_string(),
        acked_bytes: acked_bytes.load(Ordering::SeqCst) as u64,
        elapsed_ms: started.elapsed().as_millis() as u64,
        lanes_used: lanes,
        flood_waits: flood_waits.load(Ordering::SeqCst) as u32,
    })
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

async fn reconnect_lane(
    endpoint: SocketAddr,
    auth_key: [u8; 256],
    api_id: i32,
    device_model: &str,
    system_version: &str,
    app_version: &str,
) -> Result<
    grammers_mtsender::Sender<grammers_mtproto::transport::Full, grammers_mtproto::mtp::Encrypted>,
    String,
> {
    let mut sender = tokio::time::timeout(
        LANE_CONNECT_TIMEOUT,
        connect_with_auth(
            grammers_mtproto_transport(),
            ServerAddr::Tcp { address: endpoint },
            auth_key,
        ),
    )
    .await
    .map_err(|_| "ERROR:LANE_RECONNECT_TIMEOUT".to_string())?
    .map_err(|e| format!("ERROR:LANE_RECONNECT:{e}"))?;
    let init = tl::functions::InvokeWithLayer {
        layer: tl::LAYER,
        query: tl::functions::InitConnection {
            api_id,
            device_model: device_model.into(),
            system_version: system_version.into(),
            app_version: app_version.into(),
            system_lang_code: "en".into(),
            lang_pack: "".into(),
            lang_code: "en".into(),
            proxy: None,
            params: None,
            query: tl::functions::help::GetConfig {},
        },
    };
    tokio::time::timeout(LANE_CONNECT_TIMEOUT, sender.invoke(&init))
        .await
        .map_err(|_| "ERROR:LANE_REINIT_TIMEOUT".to_string())?
        .map_err(|e| format!("ERROR:LANE_REINIT:{}", rpc_name(&e)))?;
    Ok(sender)
}

async fn resolve_peer(
    client: &Client,
    tdlib_chat_id: i64,
) -> Result<tl::enums::InputPeer, String> {
    if tdlib_chat_id == 0 {
        return Ok(tl::enums::InputPeer::PeerSelf);
    }
    let bare = bare_channel_id(tdlib_chat_id)
        .ok_or_else(|| "ERROR:UNSUPPORTED_CHAT_ID".to_string())?;
    // The access hash must come from THIS session: page dialogs
    // until the channel appears. Never borrow TDLib's hash.
    let mut offset_date = 0i32;
    let mut offset_id = 0i32;
    let mut offset_peer = tl::enums::InputPeer::Empty;
    for _page in 0..50 {
        let dialogs = tokio::time::timeout(
            MAIN_RPC_TIMEOUT,
            client.invoke(&tl::functions::messages::GetDialogs {
                exclude_pinned: false,
                folder_id: None,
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
        let (chats, messages, count) = match dialogs {
            tl::enums::messages::Dialogs::Dialogs(d) => (d.chats, d.messages, None),
            tl::enums::messages::Dialogs::Slice(d) => (d.chats, d.messages, Some(d.count)),
            tl::enums::messages::Dialogs::NotModified(_) => {
                return Err("ERROR:DIALOGS_NOT_MODIFIED".to_string())
            }
        };
        for chat in &chats {
            if let tl::enums::Chat::Channel(channel) = chat {
                if channel.id == bare {
                    if let Some(access_hash) = channel.access_hash {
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
        // Advance the offset from the last message, or stop.
        match messages.last() {
            Some(tl::enums::Message::Message(m)) => {
                offset_date = m.date;
                offset_id = m.id;
                offset_peer = match &m.peer_id {
                    tl::enums::Peer::Channel(p) => {
                        let hash = chats.iter().find_map(|c| match c {
                            tl::enums::Chat::Channel(ch) if ch.id == p.channel_id => {
                                ch.access_hash
                            }
                            _ => None,
                        });
                        match hash {
                            Some(access_hash) => tl::enums::InputPeer::Channel(
                                tl::types::InputPeerChannel {
                                    channel_id: p.channel_id,
                                    access_hash,
                                },
                            ),
                            None => return Err("ERROR:CHANNEL_NOT_FOUND".to_string()),
                        }
                    }
                    _ => tl::enums::InputPeer::Empty,
                };
                if count.is_some_and(|c| c <= 100) || messages.len() < 100 {
                    break;
                }
            }
            _ => break,
        }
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
        fn on_wait(&self, seconds: u64, premium: bool) {
            self.call(
                "onWait",
                "(JZ)V",
                &[JValue::Long(seconds as i64), JValue::Bool(premium as u8)],
            );
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_com_drdisagree_teledrive_core_fastupload_FastUploadNative_nativeVersion(
        env: JNIEnv,
        _class: JClass,
    ) -> jni::sys::jstring {
        env.new_string("fastupload-0.1.0 grammers-0.12 lanes=1,2,4,8 media-only")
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
            resume_json: to_string(&mut env, &resume_json),
            random_id,
            mtime_ms,
        };
        let value = match engine.upload(request, sink) {
            Ok(outcome) => format!(
                "DONE|{}|{}|{}|{}|{}|{}|{}",
                outcome.message_id,
                outcome.dc_id,
                outcome.media_endpoint,
                outcome.acked_bytes,
                outcome.elapsed_ms,
                outcome.lanes_used,
                outcome.flood_waits
            ),
            Err(error) => error,
        };
        string_result(&mut env, value)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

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
}
