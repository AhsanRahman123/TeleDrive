# Guardian report — Pranto Drive Android vc252

## Verdict: DELIVER (upload-first scope, held-backs named below)

Independent fresh-context checker; did not build vc252. Branch
`feat/android-vc252-backup-resume-fix-20261221`, code HEAD `69e1f05a`,
gate commit `21f610c8`. No phone/Telegram/account touched, nothing installed.

## Evidence verified independently

- APKs: arm64 `Pranto.Drive-1.5.0-combined-vc252.apk` 49,971,237 B
  sha256 `a524b571694fa97ce84527fbab0b363af7a88abd5c0d535a244dfad1bce438b0`;
  universal 179,292,165 B sha256
  `a5e6bd47d487bae321dda0c295375410b976112c22e0e45de0aab1ee7b076bf5`.
  aapt2: package `com.drdisagree.teledrive.preview2`, versionCode 252,
  versionName 1.5.0, minSdk 26. apksigner V2 cert SHA-256
  `46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0`,
  identical to vc251 APK (vc251 sha256 `8b43ab48…`, vc 251) — install-over safe.
- CI run 50707767606, headSha `69e1f05a` = code HEAD; Android job completed
  success (unit tests, backup desktop tests, render, assemble debug+release
  +arm64, signer verify). Post-CI diff `69e1f05a..21f610c8` is gate file +
  Room schema 25.json only — no code. Emulator smoke job still in_progress
  at guardian check (started 01:29Z) — held-back, named below.
- Diff scope `180d4f56..HEAD`: 23 files, backup-only + version/CI/schema/gate.
  Zero Files/upload/viewer/audio/bubble/nav production files. Backup screen
  adds bubble dock clearance (`transferBubbleDockClearanceNow`,
  BackupDrivesScreen.kt:181-189) + LazyColumn contentTypes.
- Gate: `check_gate.py delivery-gate-vc252.md` → GATE PASS (re-run after
  checker update below). scan_bugs on 19 changed .kt → 0 findings;
  planted dead-handler in /tmp → HIGH DEAD_HANDLER, exit 1 (calibration red).
- Screenshots: all 5 in `~/workspace/your_files/vc252-evidence/` looked at
  (portrait light/dark, landscape, checking, bubble/nav overlay). No clipping,
  no overlap, queue text fully visible, Pause visible in checking stage,
  All Google Drive Caught up 0/0, needs-attention Sync disabled.
  Fixture inconsistency (evidence flaw, not production): queue card says
  "0 pending" while Drive 1 Backup 1 card says "Paused — 70 waiting / 70
  pending" and bubble shows 70. Render fixture mixes states; real counts come
  from one DAO flow (`observeQueue` combine + distinctUntilChanged).

## Code seams read (BackupDriveRepositoryImpl.kt)

- Quarantine before network: `paused=true` at construction (:80), init in
  scope (:116); initialize (:137) heals first launch — `healStaleQueue`
  (:214) deletes ALL outbox job rows only (`outboxDao.deleteAll()`), links
  kept, can't-edit-with-clone links restored DONE; paused+quarantined,
  heal message with removed/kept. No fetch/forward/edit in heal.
- Never auto-resume: initialize ends with no drain kick; later cold start
  with jobs/pending-links/incomplete scan forces Paused + persists (:172-189);
  fail-closed on init error (:200). Pause tap during init wins via
  `userPauseOverride` (:193); Resume/Sync/Adopt await `initDone`.
- Bounded coordinator: CHECKING_EXISTING 100/page, cursor+scanned persisted
  per page, per-run bound `max(2000, 2×main)`, no-progress page stops,
  scan-incomplete never queues copies (missing unproven, :733-805);
  COPYING chunks of 10, drain before next chunk, pending rises ≤ chunk.
  Pause checked before every page/chunk/job; fetch flood-wait loop and
  auth wait re-check paused. Pause button never busy-gated
  (BackupDrivesScreen.kt:522, ViewModel pause path separate from busy keys).
- Duplicate-forward: scan links td1/unique-id copies as-is
  (`captionEditable=false`, no caption edit), deletes their jobs; `process`
  fingerprint-skip restores DONE (:1192), known clone mirrors never forwards;
  `clone` probes caption search (td1 or unique-id+size) before forward.
  Claim narrowing: probe covers single-part non-encrypted only; multi-part /
  encrypted rely on scan-linking + fingerprint. After quarantine there are
  zero pre-queued jobs, and a brand-new upload's copy cannot pre-exist, so
  the residual duplicate path is narrow and pre-existing, not a vc252
  regression. "Impossible" in gate is overstated for that corner — backup
  testing later covers it; not a blocker for upload-first.
- Upload hook held: `enqueueForFile` defers before init (never blocks
  upload), paused → `rememberPendingLink` only, pending unchanged, zero
  network; unpaused → one job per backup + scoped startWork. Callers
  (TransferExecutor, PublishOutboxDrainer, FileRepositoryImpl) unchanged.
- Variant hunt: no other mass-enqueue path. Adopt registers all first, work
  only if unpaused, bounded coordinator. Sync scoped to one backup (clears
  global pause — explicit user action; other drives not worked). Create
  backup calls syncNow (explicit action, scoped to the new drive; also
  clears pause — noted, non-blocking). Cross-drive copy/move unchanged,
  per-file, probe-first into backup dest. Cancel = jobs-only, stays paused,
  checkpoint kept (in-flight chunk may leave ≤10 rows, paused — bounded).
  Needs-attention excluded in resume/sync/adopt/hook/workBackup.
- Counts: linked-so-far/not-checked until scan complete; main count unknown
  never renders 0; proven-empty All Google Drive stays Caught up 0/0.
- Migration 24→25: additive column + new scan table, registered Android +
  desktop; deletes nothing. DB 25 schema committed.
- Tests: BackupDriveVc252Test 9 rows, 80 asserts — 5505 quarantine
  zero-network + reopen paused, resume pending ≤10 sampled + forward 0,
  pause mid-scan checkpoint resume, pause mid-copy exact missing,
  All Google true-empty, needs-attention skip + fingerprint DONE restore,
  cancel keeps checkpoint, cold-start stored-unpaused starts paused,
  upload hook held. All green in CI Android job. Local Gradle not run in VM;
  substitute evidence = CI at exact code HEAD + code read. Not faked.

## Held back (phone-only, in record script)

Live large upload end-to-end; live Telegram scan paging at 2294–5157 scale;
full-shell bubble/nav on device; scroll ghost on device; live create-backup;
emulator smoke job result (still running at check); PC packaging (not in
this Android round). Backup feature testing later per Pranto — Resume/Sync
are bounded but he should not need them today.

## Record script for Pranto (short, ordered)

1. Install vc252 APK over vc251. Do not uninstall, do not clear data.
2. Open app → Backup: expect Paused, "Old backup queue cleaned: … stale jobs
   removed, 0 kept", 0 pending. Wait 1 minute — pending stays 0, nothing moves.
   Stop + force-stop + report if pending climbs or anything starts copying.
3. Files: upload one large file; progress moves truthfully, upload completes,
   file appears in folder.
4. Backup again: still Paused, 0 pending (auto-backup held, no explosion).
   All Google Drive still Caught up 0/0.
5. Do not press Resume/Sync today unless he wants backup testing.
   Stop conditions: pending rising on its own, upload stuck/fails, app crash
   — force-stop and report; vc251 APK kept, files/channels untouched.
