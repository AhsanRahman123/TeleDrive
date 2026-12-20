# Delivery gate — Pranto Drive vc251

Build: vc251 backup fix (quarantine stale vc250 queue, adopt all 12, adopt-as-is can't-edit, truthful counts, persistent pause)
Version / version code: 1.5.0 / 251
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc251.apk 49971237 bytes sha256 8b43ab48835901555099c001067aaaf6120103d6029b52a84c76c67bfc3b464a; universal 179292165 bytes sha256 2ddd96784558d0b3538aba275178301fe7ac2b77e0beb38652c7b8439905f2de; signer SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 same as vc250; CI 50671649180 Android job success (unit tests, backup desktop tests, render, assemble, signer verify), emulator job cancelled after Android job (failed same as vc250 in earlier runs)
Known-good fallback kept untouched: vc250 APK in Pranto_Drive_Merged (DB 23; vc249 cannot open migrated DB, files/channels safe)
Builder: Florence vc251 builder subagent
Independent checker (must not be the builder): PENDING-GUARDIAN

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Backup section | Adopt existing backups | Fixture 4 mains x Backup 1/2/3, varied creators, 1 non-admin | All 12 registered before queueing; 1 needs-attention | Re-adopt no-op, still 12 | pass | BackupDriveVc251Test adopt registers all 12 |
| Backup section | Queue Pause | Pause, auto-backup hook, reopen new repository | Pending does not grow; paused persists; no forward | Resume re-queues remembered link and drains | pass | BackupDriveVc251Test pause halts |
| Backup section | Queue Resume | Resume after pause/quarantine | Remembered PENDING links queued, drain runs | Pause again | pass | BackupDriveVc251Test pause halts |
| Backup section | Cancel pending jobs | Cancel with pending job, dialog text | Jobs removed only, queue stays paused, nothing deleted | Sync now queues again and completes | pass | BackupDriveVc251Test cancel removes |
| Backup card | Sync now | Sync with can't-edit forwarded copies | Adopted as-is DONE, no re-copy, caught up | Sync again queues 0 | pass | BackupDriveVc251Test cant-edit |
| Backup card | Sync now needs-attention | Non-admin marked backup | Button disabled, reason shown, never silently missing | Adopt after admin grant clears access | held-back | Fixture lists needs-attention; live admin change phone-only |
| Main card | Create another backup drive | Main with 3 backups | Label says another, never implies none | Create flow unchanged from vc250 | held-back | Render screenshot; live channel creation not run |
| Backup card | View files / delete clone | Expand links, delete copy | Clone deleted in backup only, main untouched | Cancel dialog | pass | BackupDriveTest delete in main/backup |
| Files selection | Copy/Move to another drive | Cross-drive copy then move | Folder kept, source deleted only after verified copy | Cancel picker | pass | BackupDriveTest cross-drive |
| Upload hook | Auto-backup enqueue | Enqueue file, enqueue again | Clone once, dedupe no second forward | Delete in main orphans link, clone stays | pass | BackupDriveTest auto-backup |
| Cold start | First launch over vc250 queue | Fixture 1750 stale rows seeded before repository | Quarantine heal before network, paused, truthful message | Reopen stays paused, no auto-resume | pass | BackupDriveVc251Test stale vc250 queue |
| Cold start | Files basics vc249 | No Files/layout/viewer code touched in diff | vc249 behaviour preserved | Back/Home | held-back | Diff scope; phone cold-start in ordered check script |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Backup cards | Portrait 720px | Light | Quarantine 1751 pending, 4775/5157/2294 counts, unknown count, needs-attention, caught up | Cards stacked, text ellipsised, buttons wrap | pass | ~/workspace/your_files/vc251-evidence/backup-portrait-light.png looked at, aligned no clipping |
| Backup cards | Portrait 720px | Dark | Same states | Same | pass | ~/workspace/your_files/vc251-evidence/backup-portrait-dark.png |
| Backup cards | Landscape 1280px | Light | Same states | Same | pass | ~/workspace/your_files/vc251-evidence/backup-landscape-light.png looked at, aligned no clipping |
| Backup section full screen | Phone portrait/landscape | Light/dark | Bubble/nav overlap, long names | Not rendered with nav shell | held-back | Florence phone check script step 4 |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | Android unit tests CI; no home code touched | pass | CI unit tests success |
| Open each file/media kind the round touches | None touched; viewers frozen | held-back | Phone check script step 8 |
| Back / close from every new panel | No new panel; dialogs unchanged shape | held-back | Phone check script step 4 |
| Trash and restore, undo, deselect (when present) | Delete per-channel fixture; trash code untouched | pass | BackupDriveTest delete rows |
| Queue stays inside its own section (media apps) | Backup queue pause/cancel/quarantine fixtures | pass | BackupDriveVc251Test |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): fixture 1750 stale queue rows, 300-file first main in 12-backup adopt, counts 2294/4775/5157 in render; live scale phone-only in check script

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade quarantine + reopen-paused fixture; fresh/paused/resume fixtures; force-stop and first-paint layout phone-only held-back

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Adopt finds 12/12 | Fixture discovery list, 4 mains x 3 | Large first main blocking registration (vc250 shape) | pass | BackupDriveVc251Test adopt |
| No false 0 / false caught up | Fixture channels unknown/remote/proven-empty | All Google Drive 0/0 shape | pass | BackupDriveVc251Test unknown main count |
| Can't-edit never loops | Mock edit throws Message can't be edited | Forwarded copies in backup | pass | BackupDriveVc251Test cant-edit |
| Pending never grows while paused | Fixture queue + hook + reopen | vc250 pending-rise shape | pass | BackupDriveVc251Test pause/repeated sync |
| Quarantine before network | 1750-row fixture DB | Zero forward/edit/search calls asserted | pass | BackupDriveVc251Test stale queue |
| Live Telegram discovery/edit rights | Real channels not touched by builder | Creator/admin variance on real account | held-back | Florence phone check script steps 3-5 |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: PENDING-GUARDIAN
- Rows the checker changed from pass to fail/held-back: none yet, guardian pending

## 6. Delivery statement

Working (with evidence): quarantine/adopt/counts/pause/cancel/cant-edit fixtures in BackupDriveVc251Test plus vc250 BackupDriveTest rows in CI
Held back or hidden (user will not meet it broken): live discovery, live create-backup, full-screen nav/bubble layout, Files cold start — all in ordered Florence phone check script; needs-attention Sync disabled with reason shown
Still only provable on the user's device, in one short ordered test list: install-over quarantine evidence, 12 drives + true counts, pending stability watch, pause force-stop/reopen, one small upload catch-up, delete-in-main clone stays, Files basics, app size
Fallback if this build is bad: vc250 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; files/channels on Telegram untouched by queue state
