# Delivery gate vc283 — MTProto fast-upload proof (DRAFT)

Branch `round/vc283-20261231` from vc282 head `e30eab60f`.
versionCode 283, versionName 1.5.0-vc283. Not installed on phone
by builder; Pranto installs/tests. Fallback vc282 untouched.

## Why
Phone account confirmed Hasan alt = PC proof account
(10.4–11.3 MB/s PC), Android TDLib stalls ~1.2 MB/s average with
notch bursts. Account-throttle theory dead; choke is phone-side
path. vc283 tests whether parallel raw-MTProto media lanes beat
the TDLib single path, beside it, kill-switchable.

## What shipped in code
- Second login, own auth key: native grammers 0.12 engine
  (`native/fastupload`, JNI bridge — evidenced UniFFI equivalent:
  7 blocking calls, no JNA runtime) exports QR login token;
  TDLib confirms via `confirmQrCodeAuthentication` one tap.
  QR token internal only: never shown, logged, or deeplinked.
- NEVER reuse/copy TDLib key: engine only holds the key it
  generated; no tdlib db access (source test).
- Parallel `upload.saveBigFilePart` (512 KiB parts, >10 MiB) /
  `saveFilePart`+MD5 (≤10 MiB) lanes 1/2/4/8 selectable test
  setting (Settings > Advanced > Fast upload lanes). One TCP
  connection per lane via `connect_with_auth`, first
  InvokeWithLayer/InitConnection/GetConfig, then
  InvokeWithoutUpdates part saves only.
- Media-only lanes proven by construction: endpoints filtered
  `media_only && !tcpo_only && !ipv6` from raw session's own
  help.getConfig for home DC; none => fail closed
  (NO_MEDIA_ONLY_ENDPOINT), never main endpoint in disguise.
  FAST_UPLOAD done log carries dc + mediaEndpoint + lanes.
- Raw `messages.sendMedia` (force_file, filename attribute,
  caption as-is, persisted random_id) + TDLib reconcile
  (getMessage poll); only TDLib's document completes the upload.
  Post-sendMedia ambiguity never re-sends via TDLib.
- Session encrypted Keystore (AES-GCM via CredentialCipher),
  filesDir/fastupload, backup-excluded (allowBackup=false +
  data_extraction_rules/backup_rules exclude every domain),
  never uploaded/copied. Honest device name
  "Pranto Drive Upload" in Devices list + Settings subtitle.
- Account binding: bound userId stored with session; mismatch /
  account switch wipes raw session immediately. Revoked
  (AUTH_KEY_UNREGISTERED/SESSION_REVOKED) wipes + TDLib fallback.
- Proxy hard-disable: proxy on => fast lane never runs (native
  has no proxy feature; no silent bypass).
- Dual logout: app logout runs raw auth.logOut + wipe before
  TDLib LogOut. Disable toggle alone leaves session for re-enable;
  logout/revoke/switch kill it.
- Resume: persisted file_id + acked bitmap + random_id, identity
  (size/mtime/name/chat/random_id) must match exactly or fresh
  file_id. Cancel via nativeCancelUpload between parts/waits.
- TDLib fallback untouched: internal uploads, small files
  (≤10 MiB), disabled/proxy/no-native/revoked/pre-send failure
  all run the existing direct-send path unchanged.
- Split-evidence bug fixed: split path emits UPLOAD_DONE +
  recorder forget (was neither); per-part UPLOAD_PART at warning
  level (was debug-only samples); recorder per-transfer
  attribution (snapshotFor, partsDone/Total, movedBytes, span);
  pause/fail/cancel/error close evidence (UPLOAD_END) + forget
  on BOTH paths; split UPLOAD_GAP field parity
  (ongoing, uploadSignalsSinceIncrease).

## Protected wins
No changes to island, sorting/scroll/place memory, homepage
Videos, players/viewers, download path. Upload changes are
additive beside TDLib path + evidence logging. Settings rows
Android-only via capability flag; desktop unchanged.

## Evidence (builder)
- Rust host tests: 7/7 pass (lanes, part geometry, bare channel,
  base64url token, flood parse, session blob round-trip, resume
  geometry guard). `cargo test` in native/fastupload.
- arm64 .so built with NDK r26d (26.3.11579264), API 26:
  android/src/main/jniLibs/arm64-v8a/libfastupload.so 1.9 MB
  sha256 d09436311f47105f65bf7445a0c01d3947e1a15e6eabcd789a66883156c4350b
  Rebuild: scripts/build-fastupload.sh
- Kotlin unit tests added: FastUploadProofTest (lanes, proxy/
  account blocks, resume identity, ABAB kill bars),
  UploadEvidenceVc283Test (per-transfer attribution, per-part,
  gap isolation), Vc283FastUploadSourceTest (wiring guards).
- Kotlin: :shared:desktopTest FastUploadProofTest +
  UploadEvidenceVc283Test 6/6 pass. :android:testDebugUnitTest
  Vc283FastUploadSourceTest + Vc277/Vc278 upload source tests
  pass. Vc280UploadQueueTest + SplitReuploadCancelTest pass.
  UploadLiveProgressTest 2 timing failures reproduce IDENTICALLY
  on vc282 baseline e30eab60f in this VM (concurrency-3 overlap
  2, 15s timeout) — pre-existing VM timing flake, not vc283.
- APK: :android:assembleDebug BUILD SUCCESSFUL.
  TeleDrive-1.5.0-vc283-arm64-v8a-debug.apk, aapt2
  versionCode 283 / 1.5.0-vc283 / minSdk 26,
  lib/arm64-v8a/libfastupload.so packaged (1,980,592 B).
  Local signer is Android Debug 299a496d… (no KEYSTORE_FILE in
  this VM); install-over signer 46648f40… needs CI
  android-preview keystore secret or local signing env.
  Local VM Java egress needed preferIPv4 + MITM truststore
  workaround to resolve dependencies at all.

## Phone test protocol (Pranto, sustained ABAB)
1. Install vc283 over vc282 (same signer). Settings > Advanced:
   Fast upload ON. Lanes 1.
2. Same file ≥256 MiB (sustained, not burst), same drive,
   same network. Run order ABAB: lanes1, lanes8, lanes8, lanes1.
   Delete the landed copy between runs or use copies; note
   notch speed + app percent + wall time each run.
3. Export log after: FAST_UPLOAD start/done lines (lanes, dc,
   mediaEndpoint, acked, elapsedMs, floodWaits), UPLOAD_DONE /
   UPLOAD_PART / UPLOAD_GAP lines.
4. Also: revoke "Pranto Drive Upload" in Telegram Devices,
   upload again => must fall back and finish via TDLib.
   Turn proxy on => fast lane must not run. Logout/login =>
   second session must be gone from Devices.
Kill bars: 8-lane median <2x raw-1 median OR <4 MB/s => kill
the lane theory, keep TDLib path. Safety failure (duplicate
message, wrong account, proxy bypass, fallback broken,
session survives logout) => kill immediately regardless of speed.
Pass: 8-lane sustained median ≥2x 1-lane and ≥4 MB/s, message
lands once, reconcile shows in drive, fallback intact.

## Known limits / unverified
- Raw send has no thumbnail upload: document thumb may be
  absent until TDLib regenerates; caption/manifest parity kept.
- 2FA: QR confirm should not need password; if
  SESSION_PASSWORD_NEEDED appears, enable fails to fallback
  (logged), no password UI in proof.
- arm64 only .so; other ABIs fall back to TDLib.
- One fast upload at a time (parts queue); lane count is the
  experiment variable, part concurrency is not multiplied.
- Not yet phone-proven: QR enable, media endpoint availability
  on home DC, lane scaling, reconcile timing. Gate stays DRAFT
  until Pranto's ABAB verdict + guardian check.
