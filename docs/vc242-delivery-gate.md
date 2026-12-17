# Delivery gate — TeleDrive Android vc242 (2026-12-17)

Build: vc242 on feat/android-vc242-20261217 base 2011552f (vc241): image-viewer bottom filmstrip (PC parity D1-D7 + setting) + storage breakdown/minimal footprint + backup-channel leave+forget confirm flow + arm64 APK; commits 8cf9736c, a6658062, d7ee3627, e0631df6, 07751659 plus gate commit
Version / version code: 1.5.0 / 242
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc242.apk (arm64 primary) sha256 d564563ae96566167638bac3458c90ab7d0f62f64cc77e3bd93f7d20d83a69ed size 50085853; Pranto.Drive-1.5.0-combined-vc242-universal.apk sha256 37adb220bfcbe315da1d9b380f6a0ea7afc2f4b0d3619164afe72943bcc86169 size 179816381; both package com.drdisagree.teledrive.preview2 versionCode 242 versionName 1.5.0 signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc241 (local aapt2 badging + apksigner verify on copied files); arm64 file lib/ contains arm64-v8a only, universal all four ABIs; CI run 49936138812 artifacts TeleDrive-Android-Preview-2-Arm64 + TeleDrive-Android-Preview-2-Optimized, downloaded and hash-verified at ~/workspace/your_files/Pranto_Drive_Merged/
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc241.apk sha256 13a58ee68e8ea37f3a5e39f6c17c85fdbc0f13c1e9b11e688a2c59e59b2b3067 size 179783533 versionCode 241; vc235 never sent
Builder: vc242 builder (filmstrip + storage slices, this branch)
Independent checker (must not be the builder): PENDING independent checker, fresh context, built nothing in vc242

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved in CI; phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. Deviations recorded: D1 centred auto-scroll, D2 no slide on open, D3 neighbour animate/far instant, D4 strip stays on undecodable, D5 surfaceContainerHigh 88%, D6 44dp landscape thumbs, D7 tap-toggle only; setting toggle deviates from PC parity per Pranto 2026-12-17 order (precedence: his word over parity); no number pills on strip thumbs (PC parity, flag if numbering-everywhere meant the strip); no strip in archive/local single-file (held-back, PC parity); Telegram database never deleted; backup-channel leave+forget implemented per Pranto superseding ruling 2026-12-17 (do what is best, target total under 600 MB): only hidden Backup 1/2/3 channels with no storage marker, private, creator/admin, 2+ members are ever offered; confirm dialog lists them, Cancel two-way, nothing automatic; action re-verifies eligibility, DeleteChatHistory local-only revoke=false then LeaveChat, so channel/files/other admins on server untouched; database folder measured before/after and freed bytes reported honestly; TDLib 1.8.56 has no database-vacuum function, so if the file does not shrink at once the history is still forgotten and pages are reused — no DB file deletion, no logout, ever.
Think-like-Pranto walk: jump between pics in the 1,892 folder without swipe-swipe-swipe; first sight one new row under controls he loves, nothing existing moves sideways/shrinks/changes, unit only shifts up; escapes are tap-picture (all chrome hides) and the setting; thumbs must not download the folder; strip must not steal swipe/pan; landscape chrome must not eat the picture; storage page must answer what keeps the gigabyte with rows that add up, clearable rows clear, protected rows say why in plain words; App info should show minimum data (caps/TTL background, session generous).
Bug hunt: scan_bugs.py on changed .kt files (first round 5 findings 0 high, all Thread.sleep in ImageFilmstripTest same pattern as existing tests; backup round 0 findings 0 high); planted dead-handler calibration exit 1, 1 high, scratch removed. CI-found confirmed bugs fixed: Room useWriterConnection executeSQL API (Transactor.usePrepared), filmstrip overflow item inserted at call site instead of inside PreviewPagerTopBar, Coil DiskCache directory needs okio Path, ImageFilmstripTest onAllNodes/getOrNull imports, drag test asserted scrolled-off thumb instead of pager page.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| F-01 Viewer mixed folder | Strip contents | Open image in images+video+song folder | Strip lists only that sequence's images in order | Swipe to video strip gone, back returns same scroll place | held-back | FilmstripLogicTest scope cases; phone row |
| F-02 Viewer 7+ images | Non-current thumb | Tap it | Image opens, border moves, title/counter follow | Tap previous thumb returns | held-back | ImageFilmstripTest tap (portrait test pass CI 49931331851); phone row |
| F-03 Viewer | Current thumb | Tap it | Nothing changes, zoom/rotate kept, chrome stays | n/a no-op by jump-mode NONE | held-back | FilmstripLogicTest jump mode; phone row |
| F-04 Viewer 50+ images | Far thumb | Hand-scroll, tap far | Lands directly, no page fly-through | Tap back far lands directly | held-back | Jump INSTANT unit; phone row |
| F-05 Viewer | Strip drag/fling | Drag strip sideways | Strip scrolls, page does not turn, chrome stays | Drag back; tap picture hides all, tap returns | held-back | ImageFilmstripTest drag-vs-pager pass CI 49936138812; phone row |
| F-06 Viewer zoomed | Drag starting on strip | Drag | Strip scrolls, picture does not pan | Drag on picture pans as vc241 | held-back | Overlay sibling design; phone row |
| F-07 Viewer | Picture tap | Tap picture | Top bar, arrows, slider, bar, strip hide together | Tap again all return, strip scroll kept | held-back | chromeShown single state; phone row |
| F-08 Viewer single image | Absence | Open it | No strip, controls at exact vc241 position, no empty band | 2-image scope strip appears, controls shift once | held-back | Visibility truth table unit; phone row |
| F-09 Viewer deep index | Auto-scroll | Open 30/60, arrow, strip-tap far | Current centred, no slide on open, ends clamp | Hand-scroll away, change image re-centres | held-back | Centre offset unit + 1892 instrumented pass; phone row |
| F-10 Viewer | Arrows/swipe sync | Arrow and swipe incl onto non-image and back | Border follows settled page only, strip hides/returns | Rapid double-arrow lands two over | held-back | Settled-page selection; phone row |
| F-11 Viewer | Trash current | Trash middle, down to 1, last file | Thumb removed, border on landed, at 1 strip vanishes controls drop, last closes as vc241 | Restore from Trash unchanged | held-back | Entries re-derived from state.files; phone row |
| F-12 Archive viewer | Absence | Open zip image entry, page entries | No strip, header/arrows/controls vc241 | Back to archive list unchanged | held-back | archivePreviewOpen gate unit; phone row |
| F-13 Local preview | Absence | Open single local image | No strip, controls vc241 | n/a single file | held-back | No strip composed on that route; phone row |
| F-14 Viewer cloud-only | Placeholder thumbs | Open, scroll strip, tap placeholder | Placeholders tappable, image opens normally, no bulk downloads, Transfers empty | Airplane mode placeholders stay, no crash | held-back | ThumbnailModel-only cells; phone row |
| F-15 Viewer undecodable | Strip on broken image | Open it, tap neighbour | Broken state shows, strip visible, tap escapes | Tap back broken again, strip still there | held-back | settledIsImage by mime not content; phone row |
| F-16 Viewer PiP | Absence | Enter PiP from image | No strip/chrome in PiP | Return chrome+strip restored | held-back | chromeShown false in PiP; phone row |
| F-32 Settings Playback | Image thumbnail strip switch | Toggle off, open viewer; toggle on | Strip gone with no band / returns, persisted | Overflow toggle flips same preference | held-back | Preference plumbing; phone row |
| F-33 Viewer overflow | Show/Hide thumbnail strip | Tap on image page; check video page | Label flips, strip shows/hides; absent on non-image | Tap again reverses | held-back | Overflow wiring inside PreviewPagerTopBar; phone row |
| F-34 Settings on PC | Absence | Open Playback on desktop | No filmstrip row, PC strip unchanged | n/a Android-only row | held-back | isAndroid guard; desktop check owed |
| S-01 Free up space | Show/Hide breakdown | Tap toggle both ways | Rows expand/collapse, sum equals App & account data | Toggle reverses | held-back | Breakdown sum unit test; phone row |
| S-02 Breakdown | Other cache Clear | Confirm clear | Forgotten piles cleared, rows/headline refresh live, upload thumbs kept while transfers run | Cache regrows only as used, capped | held-back | clearAppDataCache guard; phone row |
| S-03 Breakdown | Code cache Clear | Confirm clear | Code cache cleared, app keeps running, Android recreates | Regrows bounded, background clear past 64MB | held-back | deleteChildren code_cache; phone row |
| S-04 Breakdown | Drive index Compact | Confirm compact | Free pages returned, index intact, skipped with plain reason while transfers run | Compact again frees little/nothing | held-back | checkpoint+VACUUM via usePrepared; phone row |
| S-05 Breakdown | Telegram database row | Read row, look for Clear | No Clear/delete; plain sentence; Check backups is the only action | n/a protected | held-back | No DB deletion path in code; phone row |
| S-06 Breakdown | Local copies Open | Tap Open | Copies section opens with inventory | Back returns to Cache section | held-back | selectedTool wiring; phone row |
| S-07 Breakdown | Settings/keys, external, other rows | Read rows | No Clear offered, plain why | n/a protected | held-back | clearAppDataCache no-op kinds; phone row |
| S-08 Cache limit slider | Limit change | Move slider | Enforces now, oldest first, recent session copies kept | Raise limit stops eviction | held-back | planCacheLimitEviction + recent protection; phone row |
| S-09 First/last/empty/long-name/cloud/local | Strip ends, long names, empty scope | Open first/last, long-name image | Border fully visible, no labels to truncate, no strip when empty/single | Return to normal scope | held-back | Hug/ends geometry tests; phone row |
| S-12 Breakdown | Check backups | Tap with backup channels present | Confirm dialog lists each Backup 1/2/3 channel + member count, plain words, drives untouched | Cancel leaves everything exactly as it was | held-back | BackupChannelsTest eligibility; phone row |
| S-13 Backup confirm | Leave | Confirm leave | This account leaves only those channels, local history forgotten, rows/headline refresh, freed bytes or honest may-shrink-later message | Other admin re-adds account; channels/files/backups continue for them | held-back | DeleteChatHistory revoke=false + LeaveChat, re-verified at action; phone row |
| S-14 Backup confirm | None found / sole member / marked drive | Tap Check backups | Plain no-backup-channels message; marked drives and sole-member channels never listed | n/a | held-back | backupChannelEligible guards unit; phone row |
| S-15 Total size | App info after arm64 + clears + backup leave | Read Android Storage | Target under 600 MB total (arithmetic below, conditional on backup history size) | vc241 fallback APK untouched | held-back | Phone measurement owed |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| F-17 Viewer + strip | portrait | light + dark | bright/dark/busy photo | Tray readable, border visible, no overlap strip/bar/slider/top/arrows, 16dp margins one system | held-back | filmstrip-portrait.png emulator CI 49931331851; phone shots owed |
| F-18 Viewer + strip | landscape both ways | light + dark | portrait + landscape photo | 44dp thumbs, arrows lifted clear, gesture strip clear, picture dominant | held-back | filmstrip-landscape.png emulator; phone shots owed |
| F-19 Viewer + strip | portrait | black preview background | any | Tray/border contrast on black | held-back | phone shot owed |
| F-20 Viewer 2-3 images | portrait | dark | any | Tray hugs content centred, thumbs not stretched | held-back | filmstrip-two.png emulator; phone shot owed |
| F-21 First/last current | portrait | light + dark | any | Border not clipped at tray ends, no blank overscroll | held-back | phone shot owed |
| F-22 Long file names | portrait | any | any | No thumb labels, top title ellipsis unchanged | held-back | phone shot owed |
| F-35 Chrome hidden | portrait + landscape | light + dark | any | Whole picture revealed, no strip remnant | held-back | phone shot owed |
| S-10 Free up space breakdown | portrait + landscape | light + dark + glass | storage list | Rows wrap not clip, sizes/counts/actions aligned, sheet scrolls | held-back | phone shots owed |
| S-11 Breakdown dialogs | portrait small height | light + dark | storage list | Confirm dialogs fit, buttons reachable | held-back | phone shots owed |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| F-23 vc241 image viewer controls | Pinch/double-tap/pan/slider/rotate/flip/fav/info/download/trash with strip present | held-back | image-zoom-slider leg pass CI 49931331851; phone row |
| F-24 Mixed swipe + PDF/HTML swipe-lock | Swipe through neighbours, locks unchanged | held-back | pdf-pager-swipe-lock leg pass; phone row |
| F-25 Entry surfaces scope | Gallery/Search/Favourites/Trash/Recent open image | held-back | Scope = state.files filter; phone row |
| F-26 1892-image folder | Open, fling strip, tap far | held-back | 1892 instrumented composed-cells pass; real folder phone row |
| F-27 Back/reopen | Close viewer, reopen same image | held-back | Settled record untouched; phone row |
| F-28 Process death/editor return | Return over viewer | held-back | Reseat guard untouched; phone row |
| vc241 numbering/transfers/sleep/local-archive/backup/floating | Full unit + emulator legs | held-back | CI run 49936138812 Android job success (unit tests, debug, universal optimized, arm64 optimized, package/signer/arm64 verify), emulator legs 33/34, only pdf-selection-geometry pre-existing red disclosed, not claimed fixed; prior run 49931331851 legs 31/34 (html-preview-archive-interaction clipboard flake passed on rerun, image-filmstrip test bug fixed 07751659) |
| Arc/mini/floating/bubble players | Emulator legs | held-back | arc-player-styles, arc-sheet, arc-more, mini-floating legs pass CI 49931331851 |
| Trash and restore | Trash current image then restore | held-back | F-11 phone row |
| Snackbar over bottom stack | Favourite/trash message, swipe-dismiss | held-back | swipe-dismiss-snackbar leg pass; phone row |
| Backup import with new preference | Import vc241 backup | held-back | Default-on read for missing key; phone row |
| Storage piles headline | Piles + breakdown + app itself = total | held-back | Reconciliation unit tests; phone row |
| Active transfer safety | Clear other/downloaded/compact while transfer runs | held-back | Transfer guards in code; phone row |
| Dexter streaming session | Play stream, maintenance runs | held-back | Recent-use protection unit; phone row |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| F-29 Scope rule | Mixed sequence unit fixture | video/audio/doc/zip excluded, order kept | held-back | FilmstripLogicTest |
| F-30 No-download strip | ThumbnailModel cells only, composed cells only | 1892 scope virtualized | held-back | ImageFilmstripTest 1892 pass CI 49931331851; Transfers-empty phone row |
| F-31 Index mapping | Mixed/shuffle/trash-remap logic | non-image page -1, far jump instant | held-back | FilmstripLogicTest |
| Breakdown sum exact | Planted file in every bucket | rows sum to appDataBytes and entries | held-back | StorageReconciliationTest vc242 case |
| Caps/TTL bounded | Pure planners | TTL boundary, LRU cap, recent protection | held-back | CacheMaintenanceTest |
| Index compaction safe | checkpoint+VACUUM on Room DB | skipped while transfers run | held-back | Code path; phone row |
| Backup identification | Pure eligibility guards | marked drive, public, non-admin, sole-member, wrong title all refused | held-back | BackupChannelsTest |
| Backup leave server safety | DeleteChatHistory local-only revoke=false + LeaveChat only; no DeleteChat anywhere in flow | eligibility re-verified at action time | held-back | Code read; phone row with other-admin check |
| APK size audit | vc241 universal contents measured | native libs 163.9 of 170.9 MB compressed; arm64-only removes x86/x86_64/armeabi 123.4 MB | held-back | Size table below; arm64 50085853 vs universal 179816381 bytes CI 49936138812 |
| APK arm64 primary | CI arm64 artifact run 49936138812 | arm64-v8a libs only, no x86, signer 46648f40 identical vc241, package preview2, versionCode 242 | pass | Local aapt2/apksigner/zip verify on copied file, sha256 d564563a, 50085853 bytes |
| APK universal fallback | CI optimized artifact run 49936138812 | four ABIs, same signer/package/versionCode | pass | Local verify on copied file, sha256 37adb220, 179816381 bytes |
| Scanner can fail | Planted dead onClick scratch | scan_bugs exit 1, 1 high, removed | pass | Builder calibration run 2026-12-17 |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: PENDING independent checker (builder does not mark own work); re-try at minimum F-01 F-04 F-05 F-09 F-11 F-14 F-18 F-23 F-32 S-01 S-02 S-04 S-12 S-13 plus arm64/universal APK verify
- Rows the checker changed from pass to fail/held-back: none yet, checker pending

## 6. Delivery statement

Working (with evidence): CI run 49936138812 Android job success incl unit tests and both APK builds/verifies; emulator legs 33/34 (only pdf-selection-geometry pre-existing red); filmstrip instrumented 5/5 incl 1892 virtualized, portrait/landscape/two screenshots; breakdown sum, caps/TTL, backup eligibility unit tests green in unit step; both APKs copied and locally verified (hashes/signer/package/versionCode/ABIs above). Everything else held-back until checker + phone verdict
Held back or hidden (user will not meet it broken): archive/local strip absent by parity decision; Telegram database has no clear/delete; backup-channel leave+forget is confirm-only and its freed bytes are measured in-app, file shrink timing not promised (no TDLib vacuum API); every tap/visual/real-data row held-back until phone verdict; pdf-selection-geometry pre-existing red disclosed
Still only provable on the user's device, in one short ordered test list: 1 filmstrip in 1892 pics folder tap far/drag/chrome hide; 2 landscape strip+arrows; 3 zoom/rotate/trash/fav with strip; 4 setting off/on + overflow; 5 Free up space breakdown rows add up, clear other/code, compact index; 6 Check backups list, Cancel first, then Leave if list is right, read freed message + App info total; 7 vc241 regressions numbering/transfers/Arc/bubble
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc241.apk sha256 13a58ee6 kept untouched, same package/signer; vc242 universal file beside arm64 primary; vc235 never sent

## 7. Size audit and under-600 MB arithmetic (2026-12-17 rulings)

APK contributors measured on vc241 universal (179,783,533 bytes; compressed entries 170.9 MB):
native libs 163.9 MB (x86_64 46.5 + x86 45.5 + arm64-v8a 40.5 + armeabi-v7a 31.4), dex 5.5 MB, resources 1.1 MB, assets/other 0.4 MB.
Arm64 lib set, all mapped to live features, none removed: libtdjni 20.7 (Telegram), libavcodec 5.4 + libavformat 2.4 + libass 2.5 + libswscale 1.1 + libavutil 0.7 + libswresample 0.1 + libffmpegJNI 1.1 (Dexter/Arc/stock/audio decoding incl HEVC), libpdfium 4.5 + libpdfiumandroid 0.4 (PDF viewer), libsqliteJni 1.2 (index), libmedia3ext 0.3 (players), datastore/graphics-path 0.02. R8 minify + resource shrink already on. Dead weight found = the three non-arm64 ABI sets only; removing them is the arm64 primary APK (~50 MB), universal kept as fallback. No viewer/player component removed, so Dexter HEVC/Arc/stock/audio/PDF/HTML/TXT/archive paths are byte-identical code.
Cache caps balanced for performance: thumbnails 192 MB LRU (smooth scroll kept), preview/stream inside 256 MB limit with 7-day TTL, archive thumbs 64 MB, other cache 32 MB, Coil image cache 32 MB, code cache background-clear past 64 MB, recent-session copies protected 1 h.

Projected total from audit (1.04 GB = app itself 171.6 + cache 105 + app & account data 699.2 + compiled code ~64):
arm64 app itself ~48.6 (−123), cache after caps/clears ~30–80 (−25 to −75), compiled code unchanged ~64, app & account data 699.2 minus other/code clears, index vacuum, and backup-channel history forgotten (unknown X, the deciding number).
Total ≈ 48.6 + 64 + 55 + (699.2 − X − clears). Under 600 needs X + clears ≳ 267 MB. Twelve backup channels mirroring four drives plausibly hold that much local history, but it is not proven until his phone measures it: the flow reports database freed bytes and the breakdown re-reads live. If X is smaller, total lands above 600 and the remaining lever is his own cache/offline deletion, which he reserved to himself. No number here is claimed as measured on his phone.
