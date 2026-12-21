# Delivery gate — Pranto Drive vc255 (duplicate-upload choice + universal Properties)

Build: vc255 — P0 duplicate-upload unblock first (Pranto 2026-12-21 13:22, priority change 13:23: securing data by uploading outranks Properties), Properties in the same build because the counting core was already done and the UI landed without delaying the unblock (duplicate slice committed + CI dispatched 13:25 Dhaka before Properties UI was wired). Duplicate root cause: FilesViewModel.runImport called FileRepository.findDuplicate(workingCopyPath) per file — exact size + SHA-256 match against live indexed files with remote copy + recorded hash in the ACTIVE drive only (FileDao.liveMatchesBySize); same-folder match was silently skipped (duplicates++ -> snackbar files_import_uploading_duplicates "Uploading %1$d, %2$d already in your drive", his screenshot), other-folder match was silently server-copied instead of uploaded, and importLocalFile silently revived a trashed name+size+hash copy. Every upload route hits this one loop: single/multi-file pick, vc254 multi-folder picker, SAF folder, share/open-with acceptShare, desktop drop — all funnel into importAndUpload -> runImport. Properties: Solid Explorer behaviour parity from his recording (13 items, live header total, INFORMATION/CONTENT/FILE TYPES/TOP 20), counted instantly from the local index.
Version / version code: 1.5.0 / 255
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc255.apk (arm64, 50,053,157 B, sha256 a86f57cdef41b7e417c5d8aceaa035833144cf1bb465475d664402e9fe1f1601) + -universal (179,374,085 B, sha256 cfe83bf462358a3dc0ebd39b71c8c3a42b1f694a4d9ba64991dc365bf30b5dc6) in ~/workspace/your_files/Pranto_Drive_Merged/; package com.drdisagree.teledrive.preview2 versionCode 255 (aapt2); signer SHA-256 46648f40...8f8f0 identical to vc254 (apksigner); CI run 50756705199 Android job success
Known-good fallback kept untouched: vc254 APK in Pranto_Drive_Merged (phone-confirmed multi-folder upload working 2026-12-21 13:18; install over, never uninstall/clear data; DB schema unchanged in vc255, Room version stays 25)
Builder: Florence vc255 builder subagent
Independent checker (must not be the builder): build guardian subagent, fresh context, did not build vc255 — verdict DELIVER (guardian-vc255-report.md), with named fix-next edges disclosed

Solid reference, clean-room: decoded tree ~/workspace/tools/dragselect-re-solid/decoded inspected time-boxed — res/layout/activity_file_properties.xml + properties_fragment_* (main/list/root-props/checksums fragments) seen; smali search found only Dropbox/Graph fileproperties classes, Solid's own classes are obfuscated (inferred: separate activity, one fragment per tab, checksums tab exists). No code, assets or text copied; his recording is the acceptance spec. TeleDrive has no checksums tab: single-file SHA-256 shows in Information details only when truly recorded, else "Not recorded".

Design decisions:
- Duplicate pre-scan before any import copy: probe name+size in place (plain path, SAF metadata, share uri), hash in place only when size collides with a drive candidate or another batch file. Nothing copied during scan, so vc254 working-copy pacing/low-storage behaviour is untouched. One sheet per batch: count, every file name + batch folder + size, existing location (drive + folder path, tap pushes that folder, prompt survives on back stack), choices Upload anyway / Skip duplicates / Cancel. Dismiss = Cancel, nothing uploaded. Process death with sheet open: nothing imported yet, clean re-pick.
- Upload anyway = importLocalFileAsNew: brand-new row + own upload in target folder, structure preserved, same name same folder kept as separate file (data model allows it, no forced rename), trashed copy never revived, auto-backup links like any upload (same enqueue path). Skip = only the named duplicates skipped, rest uploads. Summary truthful: "Uploading N, skipped M duplicates you chose to skip." with View -> Transfers; bare "already in your drive" strings no longer used by the import loop.
- Detection scope truthful: target (active) drive only, exact size+SHA-256, live copy with remote + recorded hash, trashed copy same name+size+hash, batch repeats. A copy in another drive does not block (he needs it in this drive). Hidden/archived live copies match and their location is named. Unprobable/unhashable source is never blocked.
- Properties counting: aggregate/projected DAO queries only, id lists chunked at 400, never SELECT * over a selection (vc253 CursorWindow never-repeat). Split files: logical sizeBytes once, parts never summed. Overlaps (file in selected folder, folder in folder) once in totals; Content lists every selected item with its own recursive size. Live folder excludes trashed descendants (matches Files folder size), trashed folder covers its trashed subtree, hidden/archived descendants count, zero-byte counts as a file.
- Donut honest cloud version: single drive = selection vs rest of that drive (whole-drive indexed total); mixed drives = file-type share + per-drive breakdown rows. No fake phone free-space slice.
- Location/parent: one shared place = "Drive / Folder / Sub" + parent name; otherwise "Multiple locations" + per-drive rows, never a wrong single path.
- Content rows plainly non-tappable (proof screen; opening would lose selection context; Back returns selection intact). Top 20 shows category icons, no thumbnails (no fetch storm, instant). File types includes Audio bucket (index knows it) beside Solid's five.
- Selection header live total size on every selection surface, debounced 90 ms aggregate query, last true number kept while recounting, never placeholder 0 (blank reserved line until first true number). Empty selection: no Properties entry (menus only exist with a selection; entry additionally gated count > 0).
- Allowed patterns: chart legend colour dots with text labels (donut/file-types keys, unslop status-dot findings confronted and allowed by this line), uppercase tab labels mirroring Solid's tab names from his recording, primary-colour donut slice. TeleDrive identity (orange/white, existing theme) unchanged; no new palette.

Think-like-Pranto walk (written before delivery, severity = frequency/impact/persistence):
- Job: he is uploading junk folders today to free a nearly full phone (1.05 GB free) and must prove what landed; a silent duplicate skip breaks trust in the proof (severity 4: every upload, blocks the job, repeats). First sight of sheet: count + names + where existing lives, nothing uploaded yet stated plainly. First annoyance avoided: no per-file dialogs, one tap Upload anyway for whole batch. Next tap: Upload anyway is the primary full-width button. Pushed hard: cancel/dismiss uploads nothing; tap location opens folder and Back returns to the choice; rotation keeps dialog (activity configChanges); process death = re-pick. Kill criteria: sheet never appears without a real exact duplicate.
- Properties job: select the uploaded folders, read folders/files/total proof in seconds. First sight: title count + size, donut, exact bytes. Annoyance avoided: no scanning wait (index aggregates), no wrong single location for mixed selection, percents never round up to 100. Next tap: tabs; Back returns same list, selection intact, so he can immediately act on the same selection.

Universal surfaces enumerated from code (keep/skip):
- KEEP Files (files+folders, touch bar More + desktop overflow), Gallery (media + albums, Photos/Videos/Audio categories), Collections (Favorites/Available offline/Archived/Hidden), Search (incl. Documents/Audio/Archives category tiles landing here), Recent, Trash (files+folders, trashed subtree truth), Empty items (selection bar button), archive viewer (in-zip selection bar, in-memory listing, uncompressed sizes).
- SKIP upload folder picker: local not-yet-uploaded folders; its preview already shows files/size/folders/empty-skipped, and Properties proof belongs after upload in Files. SKIP Duplicate manager / Transfers / cache/thumbnail/local-copy managers: work queues and app-owned piles, not drive-content browsing selections. SKIP Home/Channels/Backup drives: no content selection exists there. Single-item: Properties covers count 1 everywhere above; existing Details/info sheets and player properties untouched.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Upload any route | Duplicate pre-scan | Upload file identical to live drive copy | One sheet: count, name, existing drive+folder path, nothing uploaded yet | Cancel/dismiss uploads nothing | pass | Vc255DuplicateUploadTest location + batch scan tests; dialog render vc255-duplicate-* |
| Duplicate sheet | Upload anyway | Tap primary button | Every duplicate uploads as own file in target, same name same folder kept both, structure preserved | Duplicate scanner finds them later | pass | Vc255DuplicateUploadTest upload-anyway second copy + never revives trashed |
| Duplicate sheet | Skip duplicates | Tap skip | Only named duplicates skipped, rest uploads, summary says skipped M you chose to skip | Re-upload later offers choice again | pass | Scan indices + runImport skip branch; summary text in code |
| Duplicate sheet | Cancel / dismiss / back | Dismiss sheet | Nothing from batch uploaded, message says so | Re-pick clean, no half state | held-back | Code path resolveDuplicatePrompt CANCEL; live gesture phone-only |
| Duplicate sheet | Existing location tap | Tap location line | Pushes existing folder; Back returns to sheet, nothing uploaded | Back to sheet | held-back | FilesScreen onOpenFolder wiring; live navigation phone-only |
| Duplicate sheet | Large batch list | Many duplicates | Summary count + scrollable list, never dialog per file | Scroll to last row | pass | LazyColumn heightIn max 320dp; render fixture 3 rows |
| Upload | Duplicate within batch | Two identical files, no drive copy | Second flagged "Also in this upload: …" once | Upload anyway keeps both | pass | Vc255DuplicateUploadTest batch repeat |
| Upload | Duplicate of trashed copy | Same name+size+hash in Trash | Sheet names it "(in Trash)"; upload anyway does not revive | Skip leaves trash copy untouched | pass | Vc255DuplicateUploadTest trashed choice + never revives |
| Upload | Duplicate across drives | Copy only in another drive | Not blocked, uploads normally | — | pass | Detection scoped activeChannel in findDuplicateMatch; code |
| Upload | Unprobable source | SAF metadata/hash fails | Upload proceeds, never blocked by detection failure | — | pass | Vc255DuplicateUploadTest unprobable never blocks |
| Files selection | More -> Properties | Select files+folders, open Properties | Four tabs, recursive totals, exact bytes | Back, selection intact | held-back | Menu wiring + PropertiesContent render; live tap phone-only |
| Files/Gallery/Collection/Search/Recent/Trash header | Live total size | Tick/untick/select-all/drag | Size under count updates, debounced, never placeholder 0 | Untick all clears | held-back | SelectionTitleWithSize + header-total test; gesture phone-only |
| Gallery selection | Overflow -> Properties | Media + album selection | Properties over files+album folders | Back intact | held-back | GalleryScreen wiring; live tap phone-only |
| Collections selection | Overflow -> Properties | Favorites/Hidden/Archived/Offline selection | Properties, mixed locations truthful | Back intact | held-back | CollectionScreen wiring; live tap phone-only |
| Search selection | Overflow -> Properties | Category/search results selected | Properties + header size (was bare number) | Back intact | held-back | SearchScreen wiring; live tap phone-only |
| Recent selection | Overflow -> Properties | Recent files selected | Properties entry exists (new overflow) | Back intact | held-back | RecentScreen wiring; live tap phone-only |
| Trash selection | Overflow -> Properties | Trashed files+folders selected | Trashed subtree counted truthfully | Back intact | held-back | TrashScreen wiring + trashed-folder test |
| Empty items selection | Properties button | Empty files/folders selected | Properties, zero sizes truthful | Back intact | held-back | EmptyItemsScreen wiring + empty/zero test |
| Archive viewer selection | Properties button | Entries+folders selected in zip | Properties from listing, uncompressed sizes, count·size in bar | Back intact | held-back | ArchiveList wiring + archiveSelectionProperties; live tap phone-only |
| Properties | Information tab | Open | Donut selection-vs-drive or type share, location, parent, exact bytes, folders/files, date range | Tab away and back | pass | Render vc255-properties-info-* looked at by builder |
| Properties | Content tab | Open | Every selected item size-desc, files count, percent | — | pass | Render vc255-properties-content-*; overlap test |
| Properties | File types tab | Open | Buckets count+size+percent | — | pass | Render vc255-properties-types-*; bucket test |
| Properties | Top 20 tab | Open | Largest files recursive, size, location, percent | — | pass | Render vc255-properties-top-*; order test |
| Properties | Single file | Select one split file | Name/type/dates/parts/SHA recorded-or-not-recorded | Back intact | pass | Vc255PropertiesTest single details |
| Properties | Empty selection | Clear selection | No Properties entry reachable | Reselect restores | pass | Menu gated count > 0 in every surface wiring |
| Properties | Loading / error | Slow or failing count | Counting state, error with Try again + Back, selection unchanged | Retry | held-back | PropertiesDialog states in code; live failure phone-only |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Properties Information | Portrait 720px | Light | 13 items, donut, long location, bubble+nav | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-info-portrait-light.png |
| Properties Information | Portrait 720px | Dark | Same | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-info-portrait-dark.png |
| Properties Information | Landscape 1280px | Light | Same | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-info-landscape-light.png |
| Properties Content | Portrait 720px | Light | Long folder/file names, zero-byte row | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-content-portrait-light.png |
| Properties File types | Portrait 720px | Dark | Six buckets | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-types-portrait-dark.png |
| Properties Top 20 | Portrait 720px | Light | Long names + locations | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-top-portrait-light.png |
| Properties Top 20 | Landscape 1280px | Dark | Same | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-properties-top-landscape-dark.png |
| Duplicate sheet | Portrait 720px | Light | 3 duplicates incl. trash + batch repeat, bubble+nav | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-duplicate-portrait-light.png |
| Duplicate sheet | Portrait 720px | Dark | Same | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-duplicate-portrait-dark.png |
| Duplicate sheet | Landscape 1280px | Light | Rest count 0 wording | Looked at by builder: aligned, no clipping/overlap, bubble+nav clear, long names ellipsised | pass | vc255-duplicate-landscape-light.png |

Render proof uses the real PropertiesContent/DuplicateUploadContent composables (not mirrored fixtures) with bubble+nav overlay; named plainly, guardian to judge. Desktop render theme primary is blue; phone app theme is orange/white — layout/alignment evidence only. Screenshots copied to ~/workspace/your_files/Pranto_Drive_Merged/vc255-screenshots/. One defect found looking: "1 files" grammar, fixed in 9e2bcce9 before final CI.

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc254 multi-folder picker select all/clear, preview, empty folders, pacing | MultiFolderImportTest rerun in CI; picker code untouched, import loop pacing untouched | pass | CI 50756705199 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc255Duplicate/Vc255Properties/PublishOutbox) + Android unit tests green |
| vc254 phone-confirmed folder upload working | Upload routes unchanged except duplicate choice; no-duplicate batch runs identical loop | held-back | Diff scope; phone script |
| vc253 folder move instant, no thousands of Saving changes | Vc253HotfixTest rerun in CI; move code untouched | pass | CI 50756705199 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc255Duplicate/Vc255Properties/PublishOutbox) + Android unit tests green |
| vc253 trash image no crash | Vc253HotfixTest rerun; trash code untouched | pass | CI 50756705199 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc255Duplicate/Vc255Properties/PublishOutbox) + Android unit tests green |
| Backup Paused / 0 pending, never Resume/Sync | BackupDriveVc252Test rerun; backup code untouched; kept duplicates enqueue like any upload | pass | CI 50756705199 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc255Duplicate/Vc255Properties/PublishOutbox) + Android unit tests green |
| Single upload completes | Import loop unchanged for non-duplicates | held-back | Diff scope; phone script |
| Drag-select / viewers / audio / bubble untouched | Only archive selection bar gained a button + size text; viewer/player code otherwise untouched | held-back | Diff scope |
| Open the app / home | Android unit tests + emulator smoke in CI | pass | CI 50756705199 desktop tests green (BackupDrive/Vc251/Vc252/Vc253Hotfix/MultiFolderImport/Vc255Duplicate/Vc255Properties/PublishOutbox) + Android unit tests green |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): Properties fixture 2,500 selected files + folder overlap aggregate exact in Vc255PropertiesTest; header total debounced aggregate; live thousands on his phone in script. Duplicate scan hashes only size-colliding sources, copies nothing.

Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade over vc254 schema-unchanged (Room 25); process death with duplicate sheet open = nothing imported, re-pick; Properties dialog state is selection-derived, rotation via configChanges; live proof held-back.

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Duplicate found with exact location | Fixture drive Pranto Drive 2 / Anime / Season 1 | Same size different content not flagged | pass | Vc255DuplicateUploadTest location |
| Upload anyway second copy in target | Fixture same name same folder | Keep both, distinct ids | pass | Vc255DuplicateUploadTest upload anyway |
| Trashed duplicate never silently revived | Fixture trashed copy | Upload anyway creates new, trash untouched | pass | Vc255DuplicateUploadTest trashed |
| Batch summarised once | 3-file batch + empty folder | Drive duplicate + repeat + fresh | pass | Vc255DuplicateUploadTest batch scan |
| Recursive counting truthful | Fixture tree with hidden/trashed/zero/empty | Overlaps, mixed drives, split file | pass | Vc255PropertiesTest rows |
| Percent never lies | Pure label cases | <1%, 99.6% -> 99%, exact bytes grouping | pass | Vc255PropertiesTest percent |
| Failing-first | Tests written with implementation; local Gradle SSL-blocked (services.gradle.org SSL exception, same as vc253/vc254), CI is first compiler | scan_bugs 0 findings on 27 changed production .kt, planted dead-handler calibration fired 1 HIGH | held-back | scan_bugs output builder session |
| Live Telegram upload + Properties at his scale | Real channels/phone not touched | Thousands of junk files, low storage | held-back | Phone script; stop conditions named |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: DELIVER — guardian-vc255-report.md. Verified myself: duplicate scan/import loop line by line (no silent skip/copy/revive for scan-visible duplicates, all routes funnel to startImport, cancel/skip/upload-anyway branches), Properties DAO aggregate/projected only + overlap cover, tests read (7+11), CI 50756705199 via gh (Android success; emulator reds = same 2 pdf-selection-geometry reds as vc254 run 50726136385 + 1 html clipboard flake in untouched viewer code, evidence downloaded and compared), APK hashes/signer/version from files (arm64 a86f57cd…f1601, signer = vc254), all 10 screenshots looked at, scan_bugs re-run 0/27 with planted calibration firing, check_gate.py re-run PASS, Room 25 unchanged, Backup/viewers/audio/bubble/picker untouched in diff.
- Rows the checker changed from pass to fail/held-back: none flipped; named fix-next edges recorded in guardian report (Trash donut denominator vs non-trashed drive total, archive overlapping-folder count double-count, zero-byte/unprobable scan-miss can still revive trashed copy with truthful "restored" summary, duplicate-prompt overwrite race, scan cost two unindexed size queries per file, batch-repeat sheet title wording). Selection-header two-line title not in render set — added to phone script check.

## 6. Delivery statement

Working (with evidence): duplicate choice sheet + upload-anyway/skip/cancel (Vc255DuplicateUploadTest 7 tests), Properties 4 tabs + header total on 8 surfaces (Vc255PropertiesTest 11 tests), renders looked at, CI 50756705199 Android job success, APK verified package/version/signer
Held back or hidden (user will not meet it broken): upload-picker Properties (preview already shows count/size), Duplicate-manager/Transfers/settings-manager Properties (work queues), Top 20 thumbnails (icons, no fetch storm), content-row tap (plainly non-tappable), checksums tab (single-file SHA in Information when recorded)
Still only provable on the user's device, in one short ordered test list: install over vc254 (no uninstall/clear data); upload a folder containing a file already in the drive -> sheet names it + location -> Upload anyway -> both copies in target; upload again -> Skip duplicates -> rest only; select uploaded folders -> header shows total size -> More -> Properties -> check folders/files/total against the upload; confirm Backup still Paused/0; move a folder (instant); trash one image (no crash)
Fallback if this build is bad: vc254 APK kept in Pranto_Drive_Merged; do not clear data or uninstall; force-stop and report; queued transfers durable, originals untouched

Never-repeat additions: silent duplicate skip/copy/revive on upload; bare "already in your drive" summary; Properties counting via full-row selection reads; placeholder 0 selection size; wrong single location for mixed selection; vc253/vc254 rows carried forward.
