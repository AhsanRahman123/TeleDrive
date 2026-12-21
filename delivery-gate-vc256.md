# Delivery gate — Pranto Drive vc256 (uploads never block + universal Properties)

Build: vc256 — vc255 universal Properties kept, blocking duplicate sheet and folder-conflict dialog cut from the upload funnel (Pranto rule 2026-12-21 evening: a huge folder sat at the duplicate-allow screen through dinner and nothing uploaded; upload files/folders exactly as they are, duplicates included, no popup/prompt/frozen screen; clean duplicates later with the Duplicate Manager). Branch feat/android-vc256-noblock-upload-20261222 off vc255 @17775ab7, commits 71ce3c00 + 03f53869. vc255 was delivered NOT installed and must not be installed; vc256 supersedes it.
Version / version code: 1.5.0 / 256
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc256.apk (arm64, 50,036,773 B, sha256 77353dcb375f2a43b5b18feb9af51cb8feafbf070905e6d31ac9d83cc4bf0679) + Pranto.Drive-1.5.0-combined-vc256-universal.apk (179,357,701 B, sha256 d6d51308c57c6ed1651ba24e4fb28208e914ae156ba95a0767041f50d14e5923) in this folder; package com.drdisagree.teledrive.preview2 versionCode 256 versionName 1.5.0 (aapt2); signer cert SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc255 (apksigner, verified by builder); CI run 50900176890 Android job success
Known-good fallback kept untouched: vc254 APK in ~/workspace/your_files/Pranto_Drive_Merged/ (phone-confirmed multi-folder upload 2026-12-21 13:18; install over, never uninstall/clear data; DB schema unchanged in vc255 and vc256, Room version stays 25, no entity/migration diff)
Builder: Florence vc256 builder subagent (did not build vc255 gate verdict; guardian separate)
Independent checker (must not be the builder): PENDING — separate fresh-context build guardian subagent to fill this line and the verdict below before delivery to Pranto

What was cut, exactly:
- FilesViewModel: duplicate pre-scan (startImport/scanUploadDuplicates), DuplicateUploadPrompt state, resolveDuplicatePrompt, folder-conflict state, mergeIntoExistingFolders/keepBothFolders/cancelFolderImport — all deleted. importAndUpload expands picks and calls runImport directly. No hashing delay before import.
- runImport: every file imports via importLocalFileAsNew (forceNew: new row, never existing row, never revived trashed copy, never server copy, never silent skip). Same name same folder kept both, no forced rename. Summary is only "Uploading N" / "N failed" (+ grouped skip reasons for read/space failures); no duplicate wording.
- Folder name clash merges as-is: resolveImportFolder -> FolderPathResolver.resolveOrCreate returns the existing same-name folder; nested paths merge level by level. Same-named top folders from different parents inside one batch still keep both (planImportSources renames later top "Alpha (2)") so two different picked folders never merge into each other; parent+child picked uploads child once (minimalFolderRoots, vc254).
- Deleted dead code: DuplicateUploadDialog.kt, FolderConflict.kt, DuplicateUploadScan.kt, DuplicateUpload.kt model, FileRepository.findDuplicate/hasDuplicateSizeCandidate/findDuplicateMatch/folderNamesIn + impls, planKeepBothRenames. Duplicate Manager (scan-later) untouched. reviveTrashedCopy stays for backup adoption only (BackupRepositoryImpl), not reachable from upload. saveNote still uses importLocalFile (note editing, not an upload route).
- Routes audited by grep: single/multi file pick, vc254 multi-folder picker, SAF folder, share/open-with acceptShare, desktop drag-drop — all funnel importAndUpload -> runImport. Internal paste/copy (FileClipboard) is copy/move of drive items, keeps both via uniqueName, no prompt, untouched.
- vc255 edges fixed: Trash Properties donut — SelectionProperties.includesTrashed (selected file/folder trashed) makes singleDrive null, donut falls back to file-type share; totals/counts unchanged. Archive Properties parent+child folder double-count — recursiveFolders is now distinct covered folder paths.
- Backup untouched: no Backup/Transfer/publish code in diff; Paused/0 preserved, never auto-resumes; kept duplicates enqueue like any upload so auto-backup links normally while paused holds.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Upload file/folder/multi-folder/share/drag | Pick batch containing duplicates | Upload folder already in drive | No sheet/dialog; upload starts at once, duplicates kept both in target | Duplicate Manager scan later | held-back | Funnel cut in diff + Vc256NoBlockUploadTest keep-both cases; live gesture phone-only |
| Upload | Folder name clash | Upload folder whose name exists in target | Merges into existing folder as-is, no dialog, files land inside | Move files out later | pass | Vc256NoBlockUploadTest folder clash merge (resolveImportFolder twice same id, nested too) |
| Upload | Same file twice | Re-upload identical file same name same folder | Two separate copies, both upload | Trash one later | pass | Vc256NoBlockUploadTest re-upload twice + live-copy duplicate |
| Upload | Duplicate of trashed copy | Upload file matching Trash copy | New copy uploads, Trash copy stays trashed, no revive | Restore trash copy manually if wanted | pass | Vc256NoBlockUploadTest trashed duplicate |
| Upload | Zero-byte file | Upload empty file | Imports as new file, no block | Trash later | pass | Vc256NoBlockUploadTest zero-byte |
| Upload | Cancel all mid-batch | Transfers Cancel all during import | Import stops queueing (generation token), summary says cancelled | Re-pick clean | held-back | Generation check unchanged in runImport diff; live cancel phone-only |
| Upload | Low-storage pacing | Huge batch on nearly full phone | Working-copy pacing waits as vc254, never duplicate prompt | Pause/cancel in Transfers | held-back | Pacing code byte-untouched in diff; live scale phone-only |
| Files/Gallery/Collections/Search/Recent/Trash/Empty/archive selection | More -> Properties | Select items, open Properties | Four tabs, recursive totals, exact bytes, header total size | Back, selection intact | held-back | Vc255PropertiesTest rerun green in CI 50900176890 + renders looked at; live tap phone-only |
| Trash selection | Properties donut | Select trashed items bigger than live drive | File-type share donut, never selection-vs-live-drive percent | Tab away and back | pass | Vc256NoBlockUploadTest trash donut (singleDrive null, total true) + live donut still selection-vs-drive |
| Archive viewer selection | Properties folders count | Select parent folder + its child in zip | Folders counted once, files/bytes once | Deselect child | pass | Vc256ArchivePropertiesTest parent+child + single folder |
| Duplicate Manager | Scan duplicates later | Open Duplicate Manager after duplicate uploads | Scanner still there, unchanged | Back | held-back | DuplicateManagerScreen untouched in diff; live scan phone-only |
| Backup drives | Open Backup screen | Check queue state after upgrade | Still Paused / 0 pending, no auto-resume | None (do not Resume in this test) | held-back | BackupDriveVc252Test rerun green in CI; backup code untouched; live state phone-only |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Properties Information | Portrait 720px | Light | 13 items, donut, long location, bubble+nav | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear | pass | screenshots/vc255-properties-info-portrait-light.png |
| Properties Information | Portrait 720px | Dark | Same | Render regenerated in CI 50900176890, same composable as vc255 | pass | screenshots/vc255-properties-info-portrait-dark.png |
| Properties Information | Landscape 1280px | Light | Same | Render regenerated in CI 50900176890 | pass | screenshots/vc255-properties-info-landscape-light.png |
| Properties Content | Portrait 720px | Light | Long folder/file names, zero-byte row | Looked at by builder: aligned, names wrap inside, percent column clear | pass | screenshots/vc255-properties-content-portrait-light.png |
| Properties File types | Portrait 720px | Dark | Six buckets | Render regenerated in CI 50900176890 | pass | screenshots/vc255-properties-types-portrait-dark.png |
| Properties Top 20 | Portrait 720px | Light | Long names + locations | Render regenerated in CI 50900176890 | pass | screenshots/vc255-properties-top-portrait-light.png |
| Properties Top 20 | Landscape 1280px | Dark | Same | Render regenerated in CI 50900176890 | pass | screenshots/vc255-properties-top-landscape-dark.png |
| Upload funnel | Portrait phone | App theme | Duplicate batch, folder clash | No sheet/dialog exists to clip; summary snackbar unchanged shape | held-back | Dialog composables deleted in diff; live screen phone-only |

Render proof uses the real PropertiesContent composable; duplicate-sheet renders removed with the sheet. Desktop render theme primary is blue; phone app theme is orange/white — layout/alignment evidence only.

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc254 multi-folder picker select all/clear, preview, empty folders, pacing | MultiFolderImportTest rerun; picker + pacing untouched | pass | CI 50900176890 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc256NoBlockUpload/Vc255Properties/PublishOutbox) + Android unit tests green |
| vc254 phone-confirmed folder upload working | Upload loop identical except always-new import, no prompt | held-back | Diff scope; phone script |
| vc253 folder move instant, no thousands of Saving changes | Vc253HotfixTest rerun; move/publish code untouched | pass | CI 50900176890 desktop tests green |
| vc253 trash image no crash | Vc253HotfixTest rerun; trash code untouched | pass | CI 50900176890 desktop tests green |
| Backup Paused / 0 pending, never auto-resume | BackupDriveVc252Test rerun; backup code untouched | pass | CI 50900176890 desktop tests green |
| vc249 baseline basics (open folder/media, bubble, viewers, audio) | No viewer/player/bubble/Files-list code in diff | held-back | Diff scope (19 files, upload funnel + Properties edges + version + CI list); phone script |
| Open the app / home | Android unit tests green; emulator smoke 33/34 classes pass, sole red pdf-selection-geometry (2 failures, same known reds as vc254/vc255) | held-back | CI 50900176890 Android job success; emulator 33/34, sole red pdf-selection-geometry known reds |
| Properties counting (vc255) | Vc255PropertiesTest rerun green | pass | CI 50900176890 desktop tests green |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): Properties fixture 2,500 selected files aggregate exact in Vc255PropertiesTest (rerun green); upload pre-scan deleted so no per-file size queries or hashing before import at any batch size; live huge-folder upload on his phone in script.

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade over vc254 schema-unchanged (Room 25, no migration); no prompt state exists to restore dead; live cold-start proof held-back to phone script and guardian.

Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): upload routes enumerated by grep (file/folder/multi-folder/SAF/share/drag all one funnel; paste is internal copy/move keeping both); Properties surfaces unchanged from vc255 (Files/Gallery/Collections/Search/Recent/Trash/Empty/archive); reverse paths are Duplicate Manager later, trash a kept duplicate, move merged files out.

Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): no blocking prompt remains in the upload funnel by construction (sheet + dialog + pre-scan deleted); Cancel-all generation token still stops import queueing; Backup queue untouched and stays Paused/0; live pending counts phone-only.

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Duplicate uploads keep both, no prompt | Fixture live copy same name same folder | Re-upload same local file twice | pass | Vc256NoBlockUploadTest keep-both cases, CI 50900176890 green |
| Trashed copy never revived by upload | Fixture trashed copy | Same name+size+hash in Trash | pass | Vc256NoBlockUploadTest trashed duplicate |
| Folder clash merges as-is | Fixture Anime folder | Nested Anime/Season 1 twice | pass | Vc256NoBlockUploadTest folder clash merge |
| Trash donut percent honest | Trashed 9,999 B vs live 100 B | Selection bigger than live drive | pass | Vc256NoBlockUploadTest trash donut + live donut |
| Archive folders counted once | Zip listing Show + Show/Season 1 | Parent and child both selected | pass | Vc256ArchivePropertiesTest, CI 50900176890 green |
| Failing-first | Tests written before implementation; local Gradle SSL-blocked (services.gradle.org, same as vc253-vc255), CI first compiler; trash-donut and archive tests fail by construction on vc255 code (singleDrive non-null, folders 3 not 2) | scan_bugs 0 findings on 8 changed production .kt | held-back | Builder session outputs; CI 50894448301 first run caught render-helper deletion, fixed in 03f53869; CI 50897689736 transient plugin-repo failure, rerun 50900176890 Android success |
| Live Telegram upload at his scale | Real channels/phone not touched | Huge folder with duplicates, low storage | held-back | Phone script; stop conditions named |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: PENDING — separate build guardian must verify diff, tests, APK signer/hash, renders, emulator result, then replace this line with DELIVER / FIX-THEN-DELIVER / HOLD before Pranto is told to install
- Rows the checker changed from pass to fail/held-back: PENDING guardian

## 6. Delivery statement

Working (with evidence): uploads never block (sheet/dialog/pre-scan deleted, always importLocalFileAsNew, folder clash merges, Vc256NoBlockUploadTest 7 tests), Properties 4 tabs + header total kept (Vc255PropertiesTest rerun), Trash donut + archive folder-count edges fixed (Vc256 tests), CI 50900176890 Android job success, APK package/versionCode 256/signer verified = vc255
Held back or hidden (user will not meet it broken): duplicate choice sheet and folder keep-both dialog removed by his rule (merge + keep-both-files is the behaviour, Duplicate Manager cleans later); upload-picker Properties, Duplicate-manager/Transfers Properties, Top 20 thumbnails, checksums tab as vc255; emulator smoke 33/34 with known pdf-selection-geometry reds only
Still only provable on the user's device, in one short ordered test list: install vc256 arm64 over vc254 (no uninstall, no clear data; do not install vc255); upload a folder containing files already in the drive -> no sheet, upload starts, both copies in target; upload a folder whose name already exists -> merges inside, no dialog; select uploaded folders -> header total size -> More -> Properties totals match; Trash select items -> Properties donut is file-type share; confirm Backup still Paused/0; move a folder (instant, Saving changes small); trash one image (no crash); force-stop, reopen normal
Fallback if this build is bad: vc254 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; force-stop and report; queued transfers durable, originals untouched, duplicates can be cleaned later

Never-repeat additions: blocking duplicate/folder prompt parking a started upload batch; pre-scan hashing delay before import; silent duplicate skip/copy/revive; Trash donut dividing trashed bytes by live drive total; archive parent+child folder double-count; vc253/vc254 rows carried forward.
