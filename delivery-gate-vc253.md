# Delivery gate — Pranto Drive vc253 (trash CursorWindow + publish quarantine hotfix)

Build: vc253 hotfix — list-projection CursorWindow fix, folder move/rename folder-record only, first-open path-only publish quarantine, upload priority over bulk caption publish, guarded trash, trashed-file backup skip, targeted flow catches. Backup feature testing later; today upload-first.
Version / version code: 1.5.0 / 253
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc253.apk (arm64, 50,200,613 bytes, sha256 85baad792f9750527daa9b851b147492ab7487427448e6daf21322a751b8f5b7) + Pranto.Drive-1.5.0-combined-vc253-universal.apk (179,931,141 bytes, sha256 c9b7ad7b548b594233fa0db14f9ad5709d11351937ce23f1fad2dca218e5e884) in ~/workspace/your_files/Pranto_Drive_Merged/; package com.drdisagree.teledrive.preview2, versionCode 253, versionName 1.5.0, signer SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc252 (aapt/apksigner verified from files). CI run 50720097263 Android job success (unit tests, desktop tests, renders, APK assembly + signer verify); emulator job still running instrumented tests at handoff. Branch feat/android-vc253-trash-cursorwindow-20261221, code HEAD 451185b8; this gate commit is docs-only after CI.
Known-good fallback kept untouched: vc252 APK in Pranto_Drive_Merged (install over, never uninstall/clear data; DB schema unchanged in vc253, files/channels on Telegram untouched)
Builder: Florence vc253 builder subagent
Independent checker (must not be the builder): build guardian subagent, fresh context, did not build vc253 — verdict DELIVER, guardian-vc253-report.md

Root causes (2026-12-21 phone, debug log teledrive-log_17_dbq2.txt):
- CursorWindow crash 07:54:38: FileDao_Impl.observeList entity converter, row 712 col 0, on list refresh after trashing a pasted image in Drive 2 root (4,774 files). FileQueryBuilder built SELECT * and every list/paging/trash/recent/favorites/by-ids observation loaded full FileEntity rows including unbounded manifestExtra/remoteBase/lastPublishError/name/localPath text through Android's ~2 MB CursorWindow. One fat row (or fat rows among thousands) makes the window unreadable; which single column was fat on his phone cannot be proven from the log, so the fix removes/caps every unbounded column on every list path.
- Publish backlog 4,583: folder move/rename called markFolderContentsDirty, marking every descendant pendingPublish because captions carry folder path "p" (RemoteFileManifest p+fid). Sync resolves fid first and folders.json carries the tree, so descendant caption rewrites were waste: ~65-120 edits/min, 35-65 min remaining from 301/4583, battery drain, 5 replace-post download+re-uploads regrowing tdlib cache at 1.05 GB free. Uploads were not blocked (separate lanes, no flood-wait) but shared network/battery.
- moveFilesToTrash/moveFolderToTrash were the only trash actions not wrapped in guardTrashAction; trashSelected in Files/Collection/Search/Gallery/Preview ignored failures (Files left _working to chance).
- Publish drainer enqueueForFile after a trash caption created backup links for trashed files.
- destinationDrives/uiState/kindCounts/backup stateIn collectors had no catch: a throw killed the process.

vc253 design:
- LIST_PROJECTION (FileQueryBuilder) for observeList/paging (Files, Gallery, Collections, Search, Preview, kindCounts, EmptyItems, LocalCopyInventory) and the same projection in FileDao for observeTrashRoots, trashedInFolders, trashInChat, trashOlderThan, filesInFolder, observeRecent, observeFavorites, observeByIds, failedPublish; boundRowsInChat/filesWithRemote keep capped remoteBase (keeper/baseline checks), strayFiles qualified projection. manifestExtra/remoteBase projected away on list rows, name capped 2048, localPath/remote ids/icon 4096, contentHash 512, mime 256, lastPublishError 512. Full rows still load by id for actions/publish. pendingPublish batch (100, publish path) and byId/byIds stay full by design.
- Folder move/rename: folder record + folders index only, zero descendant enqueues (test asserts 0 with 2,000 descendants). Copy-folder still marks copied contents (new posts need captions).
- First-open quarantine in the drainer before any caption edit and before the file phase: pending rows whose name/folder/hidden/archived/favorite/trashedAt equal the last-published remoteBase baseline are path-only obsolete (only caption "p" stale; fid + folders.json authoritative) and are sealed locally in chunked writes, zero Telegram edits, log line with sealed/kept counts, progress counts them truthfully. Genuine rows (baseline differs, no baseline, split partCount>1, local-only) stay pending and publish. Durable, idempotent, nothing deleted; next natural change republishes the caption whole. Folders index phase now runs before file captions (one small upload) and again at drain end.
- Upload priority: bulk backlog (>20 genuine pending) yields to active uploads in bounded 120 s windows, then stops the drain; durable queue resumes next drain, nothing lost. Small backlogs publish immediately. Replace-post/empty-caption repair (download+re-upload) deferred during bulk drains; failure recorded as before, small drain or per-file Retry runs the corridor. Edit rate not raised.
- Trash repository actions all guarded; VMs surface AppResult.Failure, Files clears _working in finally.
- enqueueForFile returns immediately for trashed files; drainer also skips the hook for trash captions.
- Targeted catches with SafeLog + degrade: Files destinationDrives, kindCounts, uiState; BackupDrives main/backup/queue/expanded-links flows. No blanket swallow.
- vc252 preserved: backup quarantine/paused/0 pending, bounded resume scan-link/chunk-10, Pause every stage, delete per-channel only, All Google Drive true 0/Caught up 0 of 0, 12/12 adopt — backup code untouched except trashed enqueue skip; vc250/vc251/vc252 tests rerun in CI.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Files root Drive 2 | List refresh after trash, 4,774 rows | Fixture 4,774 rows + 3 MB manifestExtra/remoteBase/lastPublishError + 100k name, observe, trash one, observe again | 4,773 rows, no throw, heavy columns absent/capped, full row intact by id | Restore path unchanged (guarded, existing tests) | pass | Vc253HotfixTest list observation 4774 |
| Trash | Trash roots list | Fixture huge trashed row, observeTrashRoots | Row listed, manifestExtra absent | Restore/delete guarded paths existing | pass | Vc253HotfixTest list observation (trash roots) |
| Files/Gallery/Collection/Search/Preview | Trash selected | Throwing DAO fixture at repository; VM failure surfacing code | AppResult.Failure, no throw, _working cleared, message shown, no false success | Deselect/cancel unchanged | pass | Vc253HotfixTest trash actions return failure; VM diff |
| Files | Move folder with 2,000 descendants | Fixture move + rename | Folder parent/name updated, 0 file publishes enqueued | Move back same path | pass | Vc253HotfixTest folder move and rename enqueue zero |
| Home Saving changes | First open with 4,583 path-only + 4 genuine pending | Fixture drain | Path-only sealed locally, exactly 4 caption edits (rename/trash/no-baseline/split), pending 0, folder tree intact, second drain edits nothing | Genuine rows publish; sealed file republishes on next natural change | pass | Vc253HotfixTest first open quarantines 4583 |
| Uploads | Large upload while bulk publish backlog exists | Fixture 50 genuine pending + RUNNING upload transfer | Drain yields, 0 caption edits, pending preserved; upload row removed, drain completes 50/50 | Pause/cancel upload unchanged | pass | Vc253HotfixTest bulk publish yields |
| Backup section | First open over vc252 state | vc252 fixtures rerun; queue card render Paused 0 pending | Paused, 0 pending, nothing auto-resumes | Resume/Sync bounded as vc252 | pass | BackupDriveVc252Test CI; vc253-backup-portrait-light.png |
| Backup hook | Trash caption publish | Fixture trashed file enqueueForFile | Zero links, zero outbox jobs | Restore then enqueue works (existing vc250 rows) | pass | Vc253HotfixTest trashed file creates zero backup links |
| Files selection | Copy/Move to another drive | Existing vc250 rows rerun | Unchanged | Cancel picker | pass | BackupDriveTest CI |
| Files | Large upload end-to-end live | Upload/transfer code untouched except drainer yield | vc252 upload behaviour preserved | — | held-back | Diff scope; phone script large-upload row, not live-proven |
| Home | Manual publish pause/resume button | Not shipped in vc253 | User never meets it broken; force-stop is safe (durable queue), quarantine+upload-yield are the mitigation | — | held-back | Named held-back; vc254 candidate with durable flag + notification action |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Files root 4,774 items | Portrait 720px | Light | Folder 4,583 count, long folder/file names, selected row, bubble+nav overlay | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-files-portrait-light.png |
| Files root 4,774 items | Portrait 720px | Dark | Same | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-files-portrait-dark.png |
| Files root 4,774 items | Landscape 1280px | Light | Same | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-files-landscape-light.png |
| Trash | Portrait 720px | Light | Trashed pasted image row, bubble+nav | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-trash-portrait-light.png |
| Trash | Portrait 720px | Dark | Same | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-trash-portrait-dark.png |
| Backup queue Paused 0 pending | Portrait 720px | Light | Queue card, bubble+nav | Looked at: names ellipsize, counts inside rows, selected row clear, bubble clear of nav, no clipping/overlap | pass | vc253-backup-portrait-light.png |
| Backup cards vc252 states | Portrait/landscape | Light/dark | Quarantine/checking/caught-up/needs-attention | Rerun render, looked at in vc252 | pass | BackupDrivesRenderTest CI screenshots |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | Android unit tests CI green; emulator instrumented tests still running at handoff | held-back | CI 50720097263 Android job success; emulator pending |
| Upload large file, progress, appears in folder | Transfer code untouched; drainer yield fixture; live phone-only | held-back | Vc253HotfixTest bulk publish yields; phone script |
| Trash and restore, undo, deselect | Guarded trash fixture; PublishOutboxNote1Test 362 restore rerun | pass | Vc253HotfixTest; PublishOutboxNote1Test CI |
| vc252 quarantine/paused/bounded resume/adopt 12/12 | vc250+vc251+vc252 backup tests rerun CI | pass | CI 50720097263 desktop tests green (32 tests) |
| All Google Drive true 0 / Caught up 0 of 0 | BackupDriveVc252Test All Google row rerun | pass | CI 50720097263 desktop tests green |
| Delete per-channel only | BackupDriveTest delete rows rerun | pass | CI 50720097263 desktop tests green |
| Publish poison/dead-letter/park corridors | PublishOutboxNote1Test rerun; bulk defer only above 20 pending | pass | PublishOutboxNote1Test CI |
| Queue stays inside its own section | Backup render + queue fixtures | pass | BackupDrivesRenderTest, BackupDriveVc252Test |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): fixtures 4,774-row list with 3 MB heavy columns, 4,583 path-only + 4 genuine pending quarantine, 2,000-descendant folder move, 50-row bulk yield; live Drive 2 scale phone-only in record script

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade first-open quarantine fixture (4,583 path-only sealed, genuine kept, zero mass edits, idempotent second drain) and vc252 upgrade-paused fixtures; fresh install, force-stop restart, first-paint layout and populated scroll phone/emulator-only held-back

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| CursorWindow trash-refresh crash impossible on list paths | 4,774-row fixture DB | 3 MB manifestExtra/remoteBase/error + 100k name at row 712 shape, trash refresh | pass | Vc253HotfixTest list observation |
| vc253 first open resumes 4,282 caption rewrites — impossible | 4,583 path-only + 4 genuine fixture | Zero edits for path-only, exactly 4 genuine edits, second drain zero | pass | Vc253HotfixTest first open quarantines |
| Folder move enqueues thousands — impossible | 2,000 descendants fixture | Move + rename enqueue 0 | pass | Vc253HotfixTest folder move |
| Upload completes while publish backlog exists | 50 genuine pending + RUNNING upload fixture | Yield, preserve, resume 50/50 | pass | Vc253HotfixTest bulk publish yields |
| Publish pause/resume loses nothing | Durable pendingPublish rows; yield/quarantine fixtures | Force-stop safe by design; manual pause UI held-back | held-back | Fixture + code; phone script stop conditions |
| Failing-first | Tests committed before fixes (252bb41f), CI 50711474788 on test-only commit | 5 of 6 Vc253 tests red on vc252 code (list, quarantine, folder move, trash guard, upload yield); trashed-backup passed weakly then strengthened (wait-for-init) and green after; Note1 bulk also red there (pre-existing kicks race, fixed capture point) | pass | CI 50711474788 log; green CI 50720097263 |
| Live Telegram caption/folders.json at scale | Real channels/phone not touched | Partially updated captions (301 done) fid-first sync | held-back | Record script; stop conditions named |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: DELIVER (fresh-context guardian, did not build vc253; evidence in guardian-vc253-report.md — gate/APK/CI/scan_bugs/screenshots re-verified independently, projection coverage and quarantine distinction scrutinised in code)
- Rows the checker changed from pass to fail/held-back: none; checker added named residuals (pendingPublish full-row single-fat-row limit, parked path-only rows seal only via Retry, bulkDrain computed pre-quarantine may defer one replace-post attempt on first drain, screenshots are render fixtures)

## 6. Delivery statement

Working (with evidence): list projection on every list/paging/trash path, folder-record-only move/rename, first-open path-only quarantine with genuine rows preserved, upload yield, bulk replace-post defer, guarded trash, trashed backup skip, targeted flow catches — Vc253HotfixTest fixtures; scan_bugs 0 findings on 13 changed production .kt files (render fixture empty onClick handlers flagged as expected fixture false positives), planted calibration red (2 findings incl. 1 high on planted file); local Gradle unavailable (SSL proxy), CI used for all test/build evidence
Held back or hidden (user will not meet it broken): manual publish pause/resume UI (force-stop safe, quarantine removes the mass backlog), live large upload, live Telegram at full scale, kindCounts still loads projected rows instead of SQL aggregate (crash-safe, optimisation later), full caption-path redesign audit for vc254 (sync/rebuild readers of "p", migration, tests — interim fid+folders.json authority shipped)
Still only provable on the user's device, in one short ordered test list: install over vc252 (no uninstall/clear data), open Drive 2 Files root and trash one image, upload one large file to completion, confirm Backup still Paused/0 pending and Saving changes does not resume thousands
Fallback if this build is bad: vc252 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; force-stop and report; pending publish rows are durable and nothing was deleted

Never-repeat additions: CursorWindow trash-refresh crash at 4,774 rows (SELECT * list observation); folder move/rename enqueuing descendant caption edits (4,583); vc253 first open resuming 4,282 caption rewrites; unguarded trash throw killing process; trashed file creating backup links; bulk replace-post download/re-upload eating storage; vc252 quarantine/upload/resume rows carried forward.
