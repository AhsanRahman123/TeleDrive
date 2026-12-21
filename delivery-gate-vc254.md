# Delivery gate — Pranto Drive vc254 (multi-folder upload)

Build: vc254 — tick several folders in the custom upload picker, preview count/size, upload all preserving names/structure; empty folders created, parent+child overlap deduped, same-name folders never merge silently, working-copy pacing for low storage. vc253 wins preserved untouched (instant folder move, trash no crash, Backup Paused/0, upload priority).
Version / version code: 1.5.0 / 254
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc254.apk (arm64, 50,200,613 bytes, sha256 1bf95536804230d2fbe1d863348fcab00827c6e8f69dbf47b6f093e671645b45) + Pranto.Drive-1.5.0-combined-vc254-universal.apk (179,931,141 bytes, sha256 4f5220bfa09319410a1c4da5dcfb37d426aff64474efc1c7ff85e91a464c3a32) in ~/workspace/your_files/Pranto_Drive_Merged/; package com.drdisagree.teledrive.preview2, versionCode 254, versionName 1.5.0, signer SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc253 (aapt/apksigner verified from files). Guardian send-back fixes at code HEAD 1f664ee5; CI run 50726136385 Android job success (unit tests, desktop tests incl. MultiFolderImportTest 11 tests + vc250-vc253 rows, renders, APK assembly + signer verify); emulator job finished 2026-12-21 10:34 Dhaka: launch/share probes success, instrumented 33/34 green, sole red pdf-selection-geometry (known pre-existing, also red in vc253 run 50720097263 where pdf-switch-integrity was also red and is green here) — guardian re-check verified from class-results artifacts of both runs. Branch feat/android-vc254-multi-folder-upload-20261221; gate commit docs-only after CI. Sizes coincidentally equal vc253 byte counts; sha256 and versionCode differ, verified from files.
Known-good fallback kept untouched: vc253 APK in Pranto_Drive_Merged (install over, never uninstall/clear data; DB schema unchanged in vc254, files/channels on Telegram untouched)
Builder: Florence vc254 builder subagent
Independent checker (must not be the builder): build guardian subagents, fresh context, did not build vc254 — first guardian SEND BACK 169454a9, builder fixes 1f664ee5, fresh guardian re-check DELIVER (see guardian-vc254-report.md)

Picker route found: Files → Upload folder opened the custom AndroidUploadPickerDialog in single-folder mode (no checkboxes; "Use this folder" only). Android SAF OpenDocumentTree grants one tree at a time and stays the single-folder fallback behind "Use Android picker". Route he uses now: Files (root or inside a folder) → Upload folder → tick folder checkboxes (or long-press/drag, Select all) → preview line counts files/size → "Upload N folders". Selection survives opening other folders and switching internal/SD storage roots. Open button navigates; tapping a folder toggles once something is ticked; Clear unticks all; back goes up one level keeping the selection, back at a storage root closes and cancels; X cancels.

Design:
- FolderPicker.pickMultiple (default single-pick fallback); Android custom picker multiFolderMode; desktop JFileChooser multi-directory. Settings/exclusions/download-location single-folder picks unchanged.
- Counting: countFolderSelection on IO thread over deduped minimal roots, iterative walk with visited set (deep trees/symlink cycles safe), progress every 200 files, Stop counting cancels, stale counts token-guarded. Preview shows files, bytes, folders, empty-files-skipped, unreadable.
- Import: minimalFolderRoots (parent+child = parent only), planImportSources dedupes files by reference and renames same-named top folders from different parents in one batch (Alpha, Alpha (2)); clash with an existing drive folder keeps the existing Merge / Keep both dialog, Keep-both renames seeded with batch top names too (guardian fix: drive Alpha + batch Alpha/Alpha (2) -> Alpha (3)) — never silent overwrite or merge. expandDirectory emits folderOnly sources for every directory incl. empty nested, so empty folders are created; zero-byte files stay skipped (existing uploader behaviour, counted in preview).
- Low storage: imports copy into managed local-copies before upload and auto-remove after confirmed upload (existing vc188 cleanup). vc254 paces importing on growth above the baseline present at batch start (guardian fix: retained offline/old/paused copies are in the baseline and never stall an import): while waiting-copy growth exceeds 192 MB or free space would fall under source+96 MB, importing waits (message shown) until uploads clear copies, with a 120 s no-progress escape (proceed if the copy fits, else skip truthfully) so the wait is always bounded; a single large file proceeds when it fits; if the copy cannot fit at all the file is skipped with "not enough free space for a working copy" instead of filling the phone. Originals are never deleted (cleanup only inside managed roots, unchanged).
- Queue: existing Transfers screen — per-file progress, overall counts/bytes (DB-aggregated totals), Pause all / Resume, Cancel all (advances generation; vc254 import loop checks it every file and stops importing), failed section with Retry failed. Batch-specific pause/cancel is the global Transfers control, named plainly.
- Rotation: activity configChanges handles orientation, picker state kept. Process death mid-selection: picker closes, nothing uploaded, re-pick (no duplicates — duplicate detection on re-import). Process death mid-upload: queued transfers are durable and resume; files not yet imported from the batch are not auto-resumed — re-pick the folders, already-uploaded files dedupe. Named held-back.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Files root + inside folder | Upload folder | Opens multi-folder picker | Title "Choose folders to upload", hint, checkboxes on folders only | X/back at root cancels, nothing queued | pass | Code route FilesScreen pickMultiple; render fixture vc254-picker-* |
| Picker list | Folder checkbox | Tick/untick several folders | Count updates, preview recounts | Untick all returns hint + "Use this folder" | pass | MultiFolderImportTest deselect-all; picker code |
| Picker list | Long-press + drag | Paint range of folders | Folders ticked, files never ticked in folder mode | Drag from ticked row erases | held-back | Drag-select shared helper, folder filter in onRange; phone-only gesture proof |
| Picker | Select all / Clear | Select all visible folders, then Clear | All visible folders ticked; Clear empties selection | Select-all again after clear | pass | selectableEntries logic; deselect-all test |
| Picker | Select all then untick one | Select all visible folders, untick one checkbox | Count drops by one, preview recounts without it, Upload N-1 folders | Re-tick restores count | held-back | Checkbox toggle + token-guarded recount code; gesture phone-only |
| Picker | Rotation mid-selection | Rotate portrait/landscape with folders ticked | configChanges keeps activity + picker state, selection/preview intact | Rotate back | held-back | AndroidManifest configChanges; live rotation phone-only |
| Picker | Process death mid-selection | Kill app with folders ticked, reopen | Picker closed, nothing uploaded, re-pick cleanly, no duplicates | Re-pick same folders | held-back | Design named; live kill phone-only |
| Upload | Process death mid-upload | Kill app while batch uploading, reopen | Queued transfers durable and resume; not-yet-imported files need re-pick, dedupe protects | Re-pick folders | held-back | Durable transfer queue existing; live kill phone-only |
| Picker | Open button / folder tap | Open navigates keeping selection; tap toggles once ticked | Selection survives navigation + storage-root switch | Back up a level keeps selection | pass | openEntry/navigateBack multi-mode code |
| Picker preview | Counting line + Stop counting | Tick large folders | "Counting… N files · size · folders" updates off UI thread; Stop counting cancels, upload still works | Re-tick recounts fresh (token guard) | pass | countFolderSelection cancel test; preview code |
| Picker | Upload N folders | Upload ticked folders into current drive folder | Names/structure preserved, empty folders created | Cancel all in Transfers stops batch | pass | MultiFolderImportTest empty/overlap; runImport folderOnly |
| Picker | Use this folder (nothing ticked) | Single current folder upload | Existing single-folder behaviour | — | pass | onFolderSelected path unchanged |
| Picker | Use Android picker | SAF single tree | One folder uploads; multi-select is custom picker only | Cancel SAF returns nothing | held-back | Provider code; SAF phone-only |
| Import | Parent + child both ticked | Upload | Child files once | — | pass | MultiFolderImportTest parent and child |
| Import | Same folder name, two parents | Upload both | Alpha + Alpha (2), no silent merge | — | pass | MultiFolderImportTest same folder name |
| Import | Name clashes with existing drive folder | Upload | Existing Merge / Keep both dialog | Cancel dialog imports nothing | pass | FolderConflict flow unchanged, fed planned sources |
| Import | Empty folder + nested empty | Upload | Folders created, summary says created count | — | pass | MultiFolderImportTest empty folders |
| Import | Thousands of folders/files | 60 folders × 40 files count + plan | Exact counts, iterative walk, no recursion | Counting cancel returns null | pass | MultiFolderImportTest thousands |
| Import | Cancel mid-batch | Cancel all in Transfers during import | Import loop stops at generation check, summary cancelled | Re-pick dedupes already-uploaded | held-back | Generation check code; live cancel phone-only |
| Transfers | Pause all / Resume / Cancel all / Retry failed | Existing controls over batch queue | Queue pauses/resumes/cancels; failures listed with retry | Resume after pause | held-back | TransfersScreen existing; not re-proven live this round |
| Transfers | Overall + per-file progress | Batch uploading | Files done/total + bytes from DB totals; per-file bars | — | held-back | TransferTotals existing; render fixture vc254-queue-* |
| Low storage | Working-copy pacing | Batch larger than free space | Import waits for cleanup, message shown; no-space file skipped truthfully | Cancel all breaks the wait | held-back | awaitWorkingCopyRoom code; 1.05 GB phone-only proof |
| Picker grid view | Folder checkbox | Tick in grid | Selection works; no Open button in grid (switch to list to navigate while ticked) | List view restores Open | held-back | Grid item code; named limitation |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Picker selection + preview | Portrait 720px | Light | 3 ticked folders, long name, counting line, bubble+nav | Looked at by builder: checkboxes/count/preview/buttons aligned, long name ellipsizes, no clipping; fixture bubble overlaps Upload button edge — real picker is a full-screen dialog above the bubble/nav, so no overlap on device | pass | vc254-picker-portrait-light.png |
| Picker selection + preview | Portrait 720px | Dark | Same | Looked at by builder: checkboxes/count/preview/buttons aligned, long name ellipsizes, no clipping; fixture bubble overlaps Upload button edge — real picker is a full-screen dialog above the bubble/nav, so no overlap on device | pass | vc254-picker-portrait-dark.png |
| Picker selection + preview | Landscape 1280px | Light | Same | Looked at by builder: checkboxes/count/preview/buttons aligned, long name ellipsizes, no clipping; fixture bubble overlaps Upload button edge — real picker is a full-screen dialog above the bubble/nav, so no overlap on device | pass | vc254-picker-landscape-light.png |
| Picker selection + preview | Landscape 1280px | Dark | Same | Looked at by builder: checkboxes/count/preview/buttons aligned, long name ellipsizes, no clipping; fixture bubble overlaps Upload button edge — real picker is a full-screen dialog above the bubble/nav, so no overlap on device | pass | vc254-picker-landscape-dark.png |
| Queue overall + per-file + failed | Portrait 720px | Light | 1,204/12,408 files, bytes, failed retry, bubble+nav | Looked at by builder: overall files/bytes line, per-file bar, failed+Retry, Pause/Cancel reachable, bubble+nav clear, no clipping | pass | vc254-queue-portrait-light.png |
| Queue overall + per-file + failed | Portrait 720px | Dark | Same | Looked at by builder: overall files/bytes line, per-file bar, failed+Retry, Pause/Cancel reachable, bubble+nav clear, no clipping | pass | vc254-queue-portrait-dark.png |

Render fixtures mirror the Android dialog strings/layout (the dialog cannot render in desktop tests); named plainly, guardian to judge.

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc253 (1) folder move instant, no thousands of Saving-changes updates | Vc253HotfixTest folder-move row rerun in CI; move code untouched in vc254 diff | pass | CI 50726136385 Android job success |
| vc253 (2) trash image in Drive 2 parent Files, no crash, image in Trash | Vc253HotfixTest list/trash rows rerun in CI; trash code untouched | pass | CI 50726136385 Android job success |
| vc253 (3) Saving changes stays small on folder move/rename | Vc253HotfixTest quarantine + move rows rerun; publish code untouched | pass | CI 50726136385 Android job success |
| vc253 (4) Backup Paused / 0 pending untouched, no auto-resume | BackupDriveVc252Test + Vc253 rows rerun; backup code untouched in diff | pass | CI 50726136385 Android job success |
| vc253 (5) single large upload completes, file appears | Transfer code untouched; single-folder "Use this folder" path unchanged; live completion phone-only | held-back | Diff scope; phone script |
| Upload priority over bulk publish | Vc253HotfixTest bulk-yield row rerun | pass | CI 50726136385 Android job success |
| First-open quarantine behaviour | Vc253HotfixTest first-open row rerun | pass | CI 50726136385 Android job success |
| Single file / multi-file upload pick | File-mode picker untouched except shared select-all entries list | pass | Diff scope; Android unit tests CI 50726136385 Android job success |
| Settings/exclusions/download folder pick (single) | pick() path unchanged | pass | Diff scope |
| Open the app / home | Android unit tests + emulator smoke | pass | CI 50726136385 Android job success; emulator launch/share probes success, instrumented 33/34, sole red pdf-selection-geometry known pre-existing (vc253 run same red) |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): counting/plan fixture 60 folders × 40 files = 2,400 files exact; preview progress every 200 files off UI thread; live thousands on his phone in script

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade over vc253 schema-unchanged; rotation state kept via configChanges; process-death mid-selection/mid-upload behaviour named in design, live proof held-back

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Parent+child overlap uploads once | Fixture tree Alpha/Sub | Both ticked, dedupe by minimal roots + reference | pass | MultiFolderImportTest parent and child |
| Empty folders created | Fixture Alpha/Empty + Hollow | Nested empty + top empty | pass | MultiFolderImportTest empty folders |
| Same-name batch folders never merge silently | Alpha from two parents | Renamed Alpha (2) | pass | MultiFolderImportTest same folder name |
| Counting thousands without freeze/OOM | 2,400-file fixture, iterative walk | Cancel mid-count returns null | pass | MultiFolderImportTest thousands + cancel |
| Working copies cannot fill the phone | Pacing cap 192 MB + reserve, cleanup after upload | Batch bigger than free space waits/skips truthfully | held-back | Code; live 1.05 GB phone-only |
| Retained copies over cap never stall import | Pure decision fixture: 500 MB retained baseline + small file; single 600 MB file | Growth 0 over baseline proceeds; waiting growth over cap paces; 120 s no-progress escape READY/NO_SPACE | pass | MultiFolderImportTest retained/single-large/pacing tests CI 50726136385 Android job success |
| Keep both never merges batch folders | Drive Alpha + batch Alpha/Alpha (2) | Rename to Alpha (3), three distinct folders | pass | MultiFolderImportTest keep both CI 50726136385 Android job success |
| Cancel mid-batch loses/duplicates nothing | Generation check per file | Cancel during import | held-back | Code; live phone-only |
| Failing-first | Tests written before implementation; local Gradle SSL-blocked (as vc253), no separate red CI run this round for speed | Planted scan_bugs calibration fired (1 finding on planted file) | held-back | scan_bugs 0 findings on 8 changed production .kt; planted calibration |
| Live Telegram multi-folder upload at scale | Real channels/phone not touched | Thousands of junk files, low storage | held-back | Phone script; stop conditions named |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: DELIVER — fresh guardian re-check 2026-12-21 (did not build vc254; re-ran check_gate.py GATE PASS, verified APK hash/package/versionCode/signer vs vc253 from files, read fix diff 169454a9..1f664ee5, looked at all 6 screenshots, scan_bugs 0 findings on 9 changed production .kt with planted calibration firing, CI 50726136385 headSha=1f664ee5 Android success + emulator 33/34 sole known red)
- Rows the checker changed from pass to fail/held-back: none changed to fail; open-app row moved held-back -> pass on finished emulator evidence; live rows stay held-back as marked (large upload, cancel/pause live, rotation/process-death gestures, SAF, grid navigate, low-storage live)

## 6. Delivery statement

Working (with evidence): CI 50726136385 Android job success on code HEAD 1f664ee5; emulator launch/share success, instrumented 33/34 (sole red pdf-selection-geometry, known pre-existing); guardian re-check DELIVER
Held back or hidden (user will not meet it broken): SAF multi-tree (Android grants one tree; custom picker is the multi route), batch-specific pause/cancel (global Transfers controls), process-death auto-resume of not-yet-imported batch files (re-pick, dedupe protects), grid-view navigate-while-ticked (list view Open button), zero-byte files skipped with preview count
Still only provable on the user's device, in one short ordered test list: install over vc253 (no uninstall/clear data); Files → Upload folder → tick 2-3 folders incl. one empty → check preview count → Upload; watch Transfers progress, pause/resume once; confirm folders/structure/empty folder in drive; confirm Backup still Paused/0; move a folder (instant, Saving changes small); trash one image (no crash)
Fallback if this build is bad: vc253 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; force-stop and report; queued transfers and pending publish rows are durable, originals untouched

Never-repeat additions: folder picker single-choice only; empty folders dropped by expansion; same-named batch folders merging silently; import copying gigabytes ahead of the upload queue on a nearly full phone; vc253 rows carried forward.
