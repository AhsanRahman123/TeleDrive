# Delivery gate — Pranto Drive vc252 (upload-first safety round)

Build: vc252 backup safety — quarantine stale vc251 queue, durable pause, bounded scan-link-then-copy Resume/Sync, truthful counts, queue-card bubble reserve. Backup feature testing later; today upload-first.
Version / version code: 1.5.0 / 252
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc252.apk 49971237 bytes sha256 a524b571694fa97ce84527fbab0b363af7a88abd5c0d535a244dfad1bce438b0; universal 179292165 bytes sha256 a5e6bd47d487bae321dda0c295375410b976112c22e0e45de0aab1ee7b076bf5; signer SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 same as vc251; package com.drdisagree.teledrive.preview2 versionCode 252 versionName 1.5.0 verified from APK files; CI 50707767606 Android job success (unit tests, backup desktop tests vc250+vc251+vc252, render, assemble, signer verify), emulator job still running at gate fill
Known-good fallback kept untouched: vc251 APK in Pranto_Drive_Merged (DB 24; vc252 migrates 24→25 on first run, never clear data/uninstall; files/channels on Telegram untouched by queue state)
Builder: Florence vc252 builder subagent
Independent checker (must not be the builder): build guardian subagent, fresh context, did not build vc252 — guardian-vc252-report.md

Root causes (vc251 phone failure 2026-12-21):
- Resume mass-enqueue: vc251 BackupDriveRepositoryImpl.resumeQueue() called requeuePendingLinks() which inserted one outbox row per remembered PENDING link (all drives) before kickDrain() — pending 70→5505, Waiting, 0 done until enqueue finished. Sync-now enqueueDrive/enqueueAll did the same whole-drive up front.
- Pause ignored: BackupDrivesViewModel shared one busy key for Pause/Resume/Cancel; resumeQueue() suspended for the whole mass-enqueue, so Pause button stayed disabled; requeue/enqueue loops never checked the paused flag.
- Behind-by-full-count: counts came only from local links; existing forwarded copies were never bulk-linked, so 0 of 2294/4775/5157 despite copies existing. All Google Drive 0/caught-up is true (never uploaded).
- 12 done: code path process()→clone() caption probe adopts existing copy as-is (no forward) when td1 search matches, else forwardAndLabel forwards. Which of the 12 were which cannot be proven from code alone; vc252 makes duplicate-forward impossible by scan-linking td1/unique-id copies first and probing before any forward, planted forward-count-0 tests.
- Queue text clipped: Backup screen reserved no transfer-bubble dock clearance and queue card text ran full width under the bubble.

vc252 design: one bounded coordinator. CHECKING_EXISTING pages backup channel 100/page, decodes td1, batch-links existing copies as-is (no caption edits), deletes their queued jobs, persists cursor+scanned after every page (Pause/process-death resume mid-scan, per-run bound max(2000, 2×main) docs). COPYING drains queued jobs then queues proven-missing in chunks of 10, copying each chunk before queueing next; pending rises by at most one chunk, stage/counts/total visible, done moves from first page/file. Scan-incomplete drive never queues new copies (missing unproven). Pause flag checked before every page/chunk/job, Pause button never busy-gated, persists, cold start with work waiting starts Paused, queue never auto-resumes on open. Sync-now scoped to one backup. Upload hook while paused remembers held link only, pending unchanged, never blocks upload (deferred before init). Counts: not-checked/linked-so-far until scan complete proves Behind; proven-empty All Google Drive stays Caught up 0/0.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Backup section | First open over vc251 queue | Fixture 5505 stale rows seeded before repository | Quarantine heal removes ALL 5505 job rows (0 kept, links kept), Paused, removed/kept message, zero fetch/forward/edit/search | Reopen new repository: still paused, pending frozen, zero network | pass | BackupDriveVc252Test stale vc251 5505 |
| Backup section | Cold start, stored unpaused, work waiting | Fixture healed + queued job | Starts Paused, no auto-resume | Explicit Resume runs bounded work | pass | BackupDriveVc252Test stored unpaused; resume links |
| Backup queue card | Resume | 2294 pending links, all copies exist | Checking stage, pending ≤10 sampled, linked/done rise, caught up, forward count 0 | Re-resume/re-sync: 0 rows, 0 forwards | pass | BackupDriveVc252Test resume links existing |
| Backup queue card | Pause mid-scan | Pause inside 5th page fetch, 4775 scale | Frozen pages/pending/linked, Paused shown | Resume continues from saved cursor (first fetch = cursor) | pass | BackupDriveVc252Test pause mid-scan |
| Backup queue card | Pause mid-copy | Pause inside first forward, 10 missing of 300 | Forwards/pending freeze, copy total 10 truthful | Resume copies exactly missing 291-300, no duplicates | pass | BackupDriveVc252Test pause mid-copy |
| Backup queue card | Pause button enabled | Code: Pause never busy-gated in VM/screen | Tappable in enqueue/waiting/checking/copying | Resume busy key separate | pass | Diff BackupDrivesViewModel/Screen; render checking card |
| Backup queue card | Cancel pending jobs | Cancel after partial scan | Jobs removed only, stays paused, scan checkpoint+links kept, nothing deleted | Resume can queue again | pass | BackupDriveVc252Test cancel keeps checking |
| Backup card | Sync now | Scoped one backup, scan then copy missing | Only that drive worked; needs-attention skipped | Sync again idempotent | pass | BackupDriveVc252Test pause mid-copy, needs-attention, All Google |
| Backup section | Adopt existing backups | Fixture 4 mains × 3, one needs-attention | 12/12 registered, needs-attention listed | Re-adopt no-op | pass | BackupDriveVc251Test adopt registers all 12 (CI) |
| Upload hook | Auto-backup after upload while paused | Hook with 3 backups paused | Held PENDING link each, pending unchanged, zero forward/fetch, returns promptly | Resume later links/copies bounded | pass | BackupDriveVc252Test upload complete hook held |
| Backup card | View files / delete clone | Expand links, delete copy | Clone deleted in backup only, main untouched | Cancel dialog | pass | BackupDriveTest delete in main/backup (CI) |
| Files selection | Copy/Move to another drive | Cross-drive copy then move | Folder kept, source deleted only after verified copy | Cancel picker | pass | BackupDriveTest cross-drive (CI) |
| Files | Large upload end-to-end | Upload/Files/viewer code untouched in diff; Android unit tests CI | vc249 upload behaviour preserved | — | held-back | Diff scope (no Files/upload/viewer files); phone large-upload row in record script, not live-proven |
| Main card | Create another backup drive | Main with 3 backups | Label truthful; create flow unchanged, sync scoped bounded | — | held-back | Render + code; live channel creation not run |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Backup cards quarantine | Portrait 720px | Light | 5505 pending, heal message, not-checked 0/2294, caught up 5157, All Google 0/0, needs-attention | Queue text wraps clear of bubble reserve, no clipping | pass | ~/workspace/your_files/vc252-evidence/backup-portrait-light.png looked at: queue text fully visible, heal message complete, not-checked wording, no clipping |
| Backup cards quarantine | Portrait 720px | Dark | Same | Same | pass | ~/workspace/your_files/vc252-evidence/backup-portrait-dark.png looked at: dark readable, no clipping |
| Backup cards | Landscape 1280px | Light | Same | Same | pass | ~/workspace/your_files/vc252-evidence/backup-landscape-light.png looked at: aligned, no clipping |
| Backup checking stage | Portrait 720px | Light | Checking 1400 checked/linked, Pause visible | Stage line fully visible | pass | ~/workspace/your_files/vc252-evidence/backup-checking-portrait-light.png looked at: checking stage counts + Pause visible |
| Backup bubble/nav overlay | Portrait 720px | Light | 64dp bubble bottom-right + nav pill over cards | Queue text clear of bubble; bottom clearance reserved in list | pass | ~/workspace/your_files/vc252-evidence/backup-bubble-nav-overlay.png looked at: bubble/nav clear of cards; full app shell phone-only held-back |
| Backup list scroll ghost | Phone portrait | Light/dark | Rapid count updates | contentType+stable keys+distinct emissions; no mass-enqueue update storm | held-back | Phone scroll in record script; ghost not proven gone on device |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | Android unit tests CI; no home/Files code touched | pass | CI 50707767606 Android job success |
| Upload large file, progress, appears in folder | Diff scope + unit tests; live large upload phone-only | held-back | Record script step; not claimed live-proven |
| Open each file/media kind | Viewers untouched in diff | held-back | Phone check in record script |
| Trash/restore, delete per-channel | BackupDriveTest delete rows CI | pass | CI 50707767606 Android job success |
| Adopt 12/12, needs-attention, can't-edit adopt-as-is | vc251 test rows rerun CI | pass | CI 50707767606 Android job success |
| Queue stays paused, cancel jobs-only | vc252 rows | pass | BackupDriveVc252Test |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): fixtures 5505 stale queue rows, 2294/4775 linking scans, 5157 counts in render, 300-file copy stage; live scale phone-only in record script

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade quarantine + reopen-paused + stored-unpaused-work-waiting fixtures; fresh unpaused fixture; force-stop/first-paint/populated scroll phone-only held-back

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Quarantine before network | 5505-row fixture DB | Zero fetch/forward/edit/search asserted | pass | BackupDriveVc252Test stale 5505 |
| Resume pending cannot explode | 2294 pending links, copies exist | vc251 70→5505 shape, pending sampled ≤10 | pass | BackupDriveVc252Test resume links |
| Duplicate-forward impossible | Existing td1 copies 2294/4775 | Forward count 0, edit count 0 | pass | BackupDriveVc252Test resume/pause-mid-scan |
| Pause every stage | Pause inside page fetch + inside forward | Pending/linked/forwards freeze | pass | BackupDriveVc252Test pause rows |
| Upload hook held | Paused, 3 backups | Pending unchanged, zero network | pass | BackupDriveVc252Test upload hook |
| Migration 24→25 | sqlite simulation, 5505 rows | Rows preserved, scan table created | pass | Builder simulation log in report |
| Live Telegram scan paging/upload | Real channels/phone not touched | TDLib search paging at 5157 scale | held-back | Record script; stop conditions named |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: DELIVER (upload-first scope) — guardian independently verified APK sha256/size/aapt2 vc252/signer = vc251, CI 50707767606 Android success at code HEAD 69e1f05a (post-CI diff gate+schema only), backup-only diff, quarantine/pause/bounded-scan/chunk/hook code seams, 5 screenshots looked at, scan_bugs 0/19 + planted red, gate PASS; emulator job still running at check, held-back named in guardian-vc252-report.md
- Rows the checker changed from pass to fail/held-back: none; checker narrowed "duplicate-forward impossible" (probe single-part non-encrypted; multi-part/encrypted rely on scan-link+fingerprint, residual path narrow/pre-existing) and noted render fixture inconsistency (queue 0 pending vs card 70 waiting) — neither blocks upload-first delivery

## 6. Delivery statement

Working (with evidence): quarantine/pause/bounded resume/scan-link/counts/upload-hook-held fixtures in BackupDriveVc252Test plus vc250/vc251 rows in CI; scan_bugs 0 findings on 19 changed .kt with planted dead-handler calibration red
Held back or hidden (user will not meet it broken): live large upload, live Telegram scan at full scale, full-shell bubble/nav, scroll ghost on device, live create-backup — record script covers; Resume/Sync are bounded, not held, but backup feature testing is later per Pranto
Still only provable on the user's device, in one short ordered test list: install-over quarantine + pending stable, Files large upload to completion + file appears + pending unchanged, Files basics
Fallback if this build is bad: vc251 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; force-stop and report; files/channels on Telegram untouched by queue state

Never-repeat additions (vc251 did not append to evals file; listed here for guardian): Resume mass-enqueue 70→5505 0 done; Pause disabled by shared busy key during enqueue; Behind-by-full-count with existing unlinked copies; queue text clipped behind bubble; scroll ghost under update storm; cold-start auto-resume of waiting queue.
