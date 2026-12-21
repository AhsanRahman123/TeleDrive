# Guardian report — Pranto Drive Android vc253

## Verdict: DELIVER (upload-first scope, held-backs named below)

Independent fresh-context checker; did not build vc253. Branch
`feat/android-vc253-trash-cursorwindow-20261221`, code HEAD `451185b8`,
gate commit `01c275af`. No phone/Telegram/account touched, nothing installed,
Pranto not messaged.

## Evidence verified independently

- APKs from files: arm64 `Pranto.Drive-1.5.0-combined-vc253.apk`
  50,200,613 B sha256 `85baad792f9750527daa9b851b147492ab7487427448e6daf21322a751b8f5b7`;
  universal 179,931,141 B sha256
  `c9b7ad7b548b594233fa0db14f9ad5709d11351937ce23f1fad2dca218e5e884`.
  aapt: package `com.drdisagree.teledrive.preview2`, versionCode 253,
  versionName 1.5.0. apksigner V2 cert SHA-256
  `46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0`,
  identical to the vc252 APK on disk — install-over safe.
- CI checked via gh: failing-first run 50711474788 at test-only commit
  `252bb41f` completed failure (both jobs). Green run 50720097263 headSha
  `451185b8` = code HEAD; Android job completed success; emulator smoke job
  still in_progress at guardian check — held-back, named below.
- Gate: `check_gate.py delivery-gate-vc253.md` → GATE PASS (re-run after
  checker update below). Checker field named the pending guardian, not the
  builder; every row carries evidence or an honest held-back.
- Diff scope `85607ab8..451185b8`: 21 files — FileQueryBuilder/FileDao/
  TransferDao projections, PublishOutboxDrainer, three repositories, five
  ViewModels, tests/render fixture, versionCode 252→253, CI test list, gate.
  Zero database/entity/migration files (Room version stays 25, schema
  unchanged), zero backup-engine/upload/transfer/viewer/audio/bubble/nav
  production files. Backup code touched only by the trashed-enqueue skip.
- scan_bugs rerun by guardian on the 13 changed production .kt files →
  0 findings, exit 0. Planted calibration in /tmp (dead onClick + empty
  catch) → 2 findings incl. 1 HIGH, exit 1. Scanner is awake.

## CursorWindow class — coverage scrutinised

- Every list path projects: FileQueryBuilder.build (observeList/paging,
  Files/Gallery/Collections/Search/Preview/kindCounts/EmptyItems/
  LocalCopyInventory — kindCounts confirmed to ride observeFiles) plus
  FileDao observeTrashRoots, trashedInFolders, trashInChat, trashOlderThan,
  filesInFolder, observeRecent, observeFavorites, observeByIds,
  failedPublish, strayFiles; boundRowsInChat/filesWithRemote keep
  remoteBase capped at 16,384. manifestExtra/remoteBase projected away on
  list rows; name ≤2048, localPath/remote ids/icon ≤4096, hash ≤512,
  mime ≤256, lastPublishError ≤512. Worst projected row ≈20k chars, far
  under the ~2 MB CursorWindow; the window slides, so 4,774+ rows cannot
  blow it. id/folderId/category stay uncapped by necessity (capping an id
  would corrupt actions; ids are UUIDs).
- No destructive write-back of projected rows: every consumer of a
  projected list uses ids or targeted UPDATEs (trash, stray refile,
  duplicate merge keeper check, sync detach, backup scan). Whole-entity
  upserts all source from byId/byIds full rows or fresh construction.
  Full row by id intact — fixture asserts 3 MB manifestExtra survives.
- Residual full-row paths (named, inherent): pendingPublish batch (100),
  byId/byIds, rowsReferencingFolder, liveMatchesBySize, byMessageIds/
  byRemoteUniqueIds, audioRowsWithLocalCopy, FolderDao SELECT * (folder
  rows carry no heavy column except `extra`). A single row whose fat column
  alone exceeds the CursorWindow is unreadable through any Cursor; the
  quarantine seals path-only rows before the batch fetch, so only a
  genuine fat pending row could still fault the drain. Held-back, not a
  vc253 regression.

## Quarantine distinction — scrutinised

- Seal condition: chatId+messageId present, partCount ≤1, and
  FileBase.of(row) == baseline parsed from remoteBase. Baseline is written
  only after an accepted publish (drainer setRemoteBase), sync adoption,
  upload manifest, copy relabel, or folder merge reparent — never on a
  local edit. Rename/file-move/trash/restore/flag change all move a
  FileBase field, so genuine rows stay pending; rename-back/move-back/
  trash-then-restore-before-publish seal correctly because the caption on
  Telegram never changed. No baseline, split, and local-only rows are
  kept. Capped name/remoteBase can only make equality fail (kept, safe
  direction), never falsely seal.
- Runs at drain start, before folder phase, deletes, and any caption edit;
  cursor-paginated (addedAt,id) batches of 500, chunked 400-id writes,
  idempotent, zero Telegram edits for sealed rows, log line with
  sealed/kept counts, progress published/total includes sealed rows
  truthfully. Fixture is real: 4,583 path-only + rename/trash/no-baseline/
  split genuine → exactly 4 caption edits, pending 0, folder tree intact,
  second drain edits nothing. Parked path-only rows are excluded from the
  scan and stay visible in the failed surface for per-file Retry — named.
- Folder move/rename now mark only the folder record + folders index
  (markFolderContentsDirty survives for copy-folder only); fixture with
  2,000 descendants asserts 0 enqueues for both. Sync resolves manifest
  fid before the legacy "p" path (SyncRepositoryImpl folderId resolution),
  folders.json phase runs before file captions and again at drain end with
  the snapshot guard; partially updated captions (301 done) stay safe.

## Trash, backup skip, upload priority

- moveFilesToTrash/moveFolderToTrash now go through guardTrashAction
  (Cancellation rethrown, Telegram/unknown → AppResult.Failure + SafeLog).
  Files VM clears _working in finally and shows success only when no
  failure/thrown; Collection/Search/Gallery/Preview surface Failure and
  never throw out of the VM. Throwing-DAO fixture returns Failure for both
  entry points.
- Trashed file creates zero backup links twice over: drainer skips the
  hook for trash captions, enqueueForFile returns on trashedAt. Fixture
  asserts no link row and 0 outbox jobs after queue init.
- Upload yield: bulk (>20 pending) drains poll activeUploadCount
  (QUEUED+RUNNING uploads) in 5 s polls up to a bounded 120 s window per
  batch, then stop; durable queue resumes, nothing lost. TransferDao is
  bound in DaosModule and Koin singleOf injects it in production — the
  yield is live, not test-only. Fixture: 50 genuine + RUNNING upload →
  0 edits, 50 preserved; upload removed → 50/50 published. Replace-post
  and empty-caption repair deferred only in bulk drains, failure recorded
  as before; edit rate untouched (no rate/delay constants changed).
  Minor: bulkDrain is computed before quarantine, so on the first drain a
  small genuine remainder may see one deferred replace-post attempt —
  recorded, corridor runs next drain. Not a blocker.
- Flow catches are targeted (Files destinationDrives/kindCounts/uiState,
  BackupDrives main/backup/queue/expanded-links), log via SafeLog, degrade
  to empty/loading/paused, rethrow Cancellation. No blanket swallow.

## vc252 preservation

Backup engine untouched except the trashed skip; quarantine/paused/0,
bounded resume, per-channel delete, All Google true 0 rows rerun in the
green CI desktop tests (BackupDriveTest/Vc251/Vc252 + Vc253HotfixTest +
PublishOutboxNote1Test now in the CI list). Upload/transfer code untouched
except the drainer yield. DB schema unchanged, vc252 APK kept as fallback.

## Screenshots looked at by guardian

All six in `~/workspace/your_files/vc253-evidence/` opened and looked at:
Files portrait light/dark, landscape light (4,774 items, 4,583-file folder,
long names ellipsize inside rows, selected row clear, bubble clear of nav),
Trash portrait light/dark, Backup queue Paused / 0 pending with Resume and
Cancel pending jobs fully inside the card. No clipping, overlap, or bubble
covering controls in any form. Honest note: these are render-fixture
screens, not the live app; no composable layout code changed in this diff
(ViewModel logic only), so layout regression risk is minimal and the
phone test remains the layout verdict.

## Held-backs (honest, user will not meet them broken)

- Manual publish pause/resume UI absent; force-stop is safe (durable
  queue), quarantine + upload yield are the mitigation. vc254 candidate.
- Emulator smoke CI job still in progress at guardian check; live large
  upload and live Telegram at Drive 2 scale are phone-only proof.
- Caption "p" retirement audit (sync/rebuild readers, migration) is vc254;
  interim fid + folders.json authority shipped.
- pendingPublish batch and other by-id/full-row paths keep the inherent
  single-fat-row CursorWindow residual named above.
- kindCounts still loads projected rows instead of a SQL aggregate
  (crash-safe now, optimisation later). Parked path-only rows seal only
  via per-file Retry. Cold-start matrix beyond the upgrade-quarantine
  fixture (fresh install, force-stop restart, first-paint layout,
  populated scroll) is phone/emulator proof.

## Phone test list (one ordered pass, install over vc252, no uninstall/clear)

1. Open the app; Saving changes must finish in seconds, not resume
   thousands of caption edits. Backup still Paused, 0 pending.
2. Drive 2 Files root opens; trash one image; list refreshes, no crash.
3. Upload one large file to completion; it appears in its folder.
4. Move or rename a folder; Saving changes stays small.

Fallback: vc252 APK in Pranto_Drive_Merged; force-stop and report; pending
publish rows are durable and nothing was deleted.

Never-repeat additions carried in the gate: CursorWindow trash-refresh
crash at 4,774 rows, folder move/rename enqueuing 4,583 descendant caption
edits, first open resuming 4,282 caption rewrites, unguarded trash throw,
trashed file creating backup links, bulk replace-post eating storage.
