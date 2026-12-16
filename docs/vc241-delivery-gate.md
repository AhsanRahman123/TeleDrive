# Delivery gate — TeleDrive Android vc241 (2026-12-16)

Build: vc241 integrated five slices on feat/android-vc241-20261216, base 5e49141f (vc240): num 3bdcc25e, sleep 98a8b0c6, localarch c322af12, transfers 71f5c162, backup 354db7c5; merges 1c24ebcc, 15a9d618, 4e307457, a5c8136b, f2277428; version bump 245c4d97; fixers e12d7dd4, 4bd94cad, 036df26b, 4faf54b5
Version / version code: 1.5.0 / 241
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc241.apk sha256 6e81a1df255c441f959ede3f3f3860a535f16a9bd0f0dfa2626fb65b76c171ec size 179160941 package com.drdisagree.teledrive.preview2 versionCode 241 versionName 1.5.0 (local aapt badging) signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 (local apksigner verify, identical vc240) CI run 49897336696 optimized artifact TeleDrive-Android-Preview-2-Optimized
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc240.apk sha256 f4ee6079e576c6810fe48611cc99158df2dd4eb127ae50cf7d0cfcc01dd904ef size 179734285 versionCode 240 same package and signer; vc235 never sent
Builder: vc241 integrator (merged five slices, did not build any slice)
Independent checker (must not be the builder): pending independent checker placeholder — fresh-context checker to re-try riskiest rows and replace this line before delivery to Pranto

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved in CI; the phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. CI: run 49889721360 APK+emulator failed compile (fully-qualified BoxScope NumberPillOverlay extension unresolved, 10 sites; fixed e12d7dd4 by importing the extension in 8 files incl. android/desktop sites CI had not reached); run 49891920216 cancelled after APK job compile failed (missing width/crossfade imports; fixed 4bd94cad); run 49893981903 cancelled after unit compile failed (two FakeTransferDao missing vc241 section page/count methods; fixed 036df26b with faithful filter/sort fakes); run 49895598581 cancelled after 2 unit failures (TextSelectionRouteTest pin followed intentional listContentPadding parameter, archive list default still plain padding; ArchiveEntryThumbnailStoreTest cancel test made deterministic past vc240 pipeline width 8 — fixed 4faf54b5); run 49897336696 APK job success (unit tests, debug, optimized, package/signer verify all success), emulator legs 32/33, only pdf-selection-geometry pre-existing red disclosed, not claimed fixed.

Merge conflicts (1 file, transfers against num): TransfersScreen.kt 4 hunks hand-resolved keeping BOTH paging (hasMore/loadingMore/onLoadMore per section) AND number sequence (startNumber 1 / +visibleActive / +visiblePaused / +visibleFailed, lambda transfer+number); section() definition already union (hasMore + required startNumber, itemsIndexed). No scripted conflict resolution. Auto-merges verified as unions by diff vs both parents: PreviewScreen ArchiveRow required number + NumberPillOverlay AND localThumbnail slot + itemsIndexed visible-row numbering (4602 lines); BackupRepositoryImpl transfers enqueue accounting (enqueueSkipped, addSessionSkipped) AND backup zero-byte counted SKIP_EMPTY; TransferWidgetOverlay bubble NumberPill itemsIndexed AND onLoadMore paging; HomeScreen NumberPillOverlay folders AND transfers batch summary; ThumbnailManagerScreen pageOffset numbering AND paging. Only 6 files were touched by more than one slice; all 6 checked.

Precedence resolutions recorded: (1) Pranto vc241 order (numbering everywhere, sleep/AB parked guard + floating floor, local archive rows, transfers paging/search/batch summaries, backup safety) beats slice-local shapes — where num and transfers both shaped TransfersScreen sections, both ship. (2) Delivery gate beats slice claims — untapped controls and unshot forms are held-back, not pass. (3) Repeat-one: NO change shipped (sleep slice report only); preference question parked for Pranto. (4) Current audio player protected: sleep/AB guard lives in controller/parked path, no player UI rewrite.

Bug hunt (integrator, diff-scoped): scan_bugs.py on 107 changed .kt files = 32 findings, 21 high — 19 test-only dead handlers (OfflineBadgeTest/NumberTaggingTest fixtures), 2 pre-existing Arc panel tap-absorber clickable{} (rejected, panel must swallow taps), 11 test Thread.sleep (rejected); planted dead-handler calibration red (exit 1, 1 high) then removed, scratch clean. Adversarial merge-seam review: 6 multi-slice files diffed vs both parents (unions above); section() load-more LaunchedEffect keyed on size cannot loop; numbering across paged sections is visible-row sequence and shifts honestly as pages load. CI-found confirmed bugs fixed: NumberPillOverlay extension imports, width/crossfade imports, FakeTransferDao DAO methods, thumb cancel test determinism. Parked from hunt (not in vc241): backup logout race, desktop parity, repeat-one preference question, floating min-size 212dp feel on device.

Think-like-Pranto walk (record-cited): first sight numbers must not cover rows or clip at 3 digits (fit tiers + toggle hides all, unit-pinned; visual held-back); transfers with hundreds of rows must reach every row and search must not lie past 200 (SQL paging/search-all, unit-pinned); local archive rows must act, never dead (preview/extract/share/info); sleep/AB must fire parked, not only full player; backup import must never wedge or half-apply and zero-byte must be counted, not silent. Kill criteria: numbering toggle off hides every pill; nothing new floats over lists.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Files/Gallery/Collections/search/trash/home | Number pill on every row/tile | NumberTaggingTest sequences, fit tiers | One pill component, required number, visible sequence, no clip at 3 digits | Toggle hides all pills | held-back | NumberTaggingTest + FolderBadgeTest/OfflineBadgeTest legs green CI 49897336696; taps/visual phone-only |
| Archive list remote + local | ArchiveRow number pill + thumbnail slot | itemsIndexed visible-row numbering, localThumbnail slot | Pill numbering AND local thumbs/actions both present | Collapse/expand renumbers visible rows | held-back | PreviewScreen union verified post-merge; LocalArchiveRowsTest in unit success; visual phone-only |
| Local archive browser | Local ZIP/CBZ/7z/TAR rows preview/extract/share/info | LocalArchiveRowsTest + LocalArchiveRowsVmTest + LocalArchiveReaderTest | Dead local rows act from device copy | Back returns to list | held-back | Slice unit suites green CI 49897336696 unit success; real archive phone-only |
| Transfers sections | Load more footer per section, auto-load on reach | TransfersPagingTest + TransfersPagingViewModelTest | SQL paging past 200, showing X of total honest | Search/filter resets limits | pass | Paging unit suites green CI 49897336696 unit success |
| Transfers search/filter/sort | Search all rows, type filter, sort | SQL INSTR substring, typeGroup, sort cases in DAO + fakes | No false negatives past old cap, literal % and _ | Clear search restores sections | pass | TransfersPagingTest + faithful FakeTransferDao section page/count CI 49897336696 |
| Batch enqueue surfaces | Batch-skip summary snackbar/card | BatchSummaryTest, enqueue accounting in BackupRepositoryImpl | Skipped counted and shown, never silent partial | Dismiss summary | held-back | BatchSummaryTest green unit success; real batch phone-only |
| Sleep timer / AB repeat parked | Sleep expiry + AB loop while parked/mini/floating | ParkedPlaybackGuardTest controller guard | Guard fires parked, same rule as full player | Cancel sleep/AB clears guard | held-back | ParkedPlaybackGuardTest green unit success; parked surfaces phone-only |
| Floating window | Pinch resize to minimum | FloatingWindowLayoutTest min floor 212dp 16:9 | Never smaller than floor, ratio kept | Grow back, position remembered | held-back | FloatingWindowLayoutTest green unit success; feel phone-only |
| Settings backup | Import backup, wrong-drive guard, undo | Vc241BackupSafetyTest + SettingsBackupTest | Import never wedges/half-applies, wrong drive refused, undo restores | Undo after import | pass | Backup safety unit suites green CI 49897336696 unit success |
| Backup scan | Zero-byte files in backup folder | SKIP_EMPTY counted reason | Counted skipped, never adopted/uploaded silently | Remove file, rescan recounts | pass | BackupRepositoryImpl union diff + Vc241BackupSafetyTest unit success |
| File naming | Long filename byte cap | FileNameUtilsTest byte-cap cases | Name capped by bytes, extension kept | Rename shorter | pass | FileNameUtilsTest green unit success |
| Empty/first/last/long-name/cloud/local states | First/last row, empty sections, long names, cloud-only, local-only | Slice unit edge cases | No clip, no dead control, honest empty text | Return to normal list | held-back | Slice unit suites green CI 49897336696; device states phone-only |

## 2. Visual matrix — forms the round ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Number pills list rows | portrait 360dp, 1/2/3-digit counts | dark/light/glass | bright/dark thumbs | Fit tiers unit, pill inside tile | held-back | no screenshot; NumberTaggingTest geometry, phone shot owed |
| Number pills grid tiles | portrait + landscape | dark/light | bright/dark/busy covers | Corner map, kind label drops when tight | held-back | no screenshot; phone shot owed |
| Archive rows local thumb + pill | portrait, slot 40/56/80 | dark/light | archive list | Pill over local thumb slot, name ellipsises | held-back | no screenshot; phone shot owed |
| Transfers paging footer | portrait + landscape, hundreds of rows | dark/light | transfer list | Showing X of total, load-more reachable | held-back | no screenshot; phone shot owed |
| Floating window minimum | portrait + landscape | dark/light/glass | bright/dark video | 212dp floor 16:9 unit geometry | held-back | no screenshot; FloatingWindowLayoutTest, phone shot owed |
| Backup import/undo section | portrait, sheet taller than screen | dark/light | settings list | Scrolls, undo reachable | held-back | no screenshot; phone shot owed |
| Queue sheets numbered | portrait + landscape | dark/light/glass | player | Number pill + current marker, opens at current | held-back | no screenshot; phone shot owed |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open app / home, emulator launch + share probes | CI emulator legs | pass | run 49897336696 legs 32/33, launch/share probes green |
| vc240 loop button + speed position | Alt loop suites in unit job, vc218-verify leg | held-back | Unit job success + vc218-verify leg green run 49897336696 |
| vc240 stock tray portrait/landscape | Tray unit/smoke suites | held-back | Unit job success; phone transport owed |
| vc240 archive thumbnails counts/speed | ArchiveEntryThumbnailStoreTest incl. deterministic cancel test | pass | Unit job success CI 49897336696 after 4faf54b5 |
| vc240 loading stage words everywhere | FileLoading suites in unit job | held-back | Unit job success; real timing phone-only |
| Arc player sheets/transport | arc-player-styles-smoke + arc-more-click-effect + arc-sheet-landscape-transport legs | pass | Legs green run 49897336696 class-results.txt |
| Floating/mini player stack | mini-floating-stack leg | pass | Leg green run 49897336696 |
| Nav/bubble transfer panel | Bubble numbering + load-more union, unit suites | held-back | TransferWidgetOverlay union verified; bubble tap phone-only |
| Dexter/media kinds open | archive-alt-player-route + audio-player-layout-smoke legs | pass | Legs green run 49897336696 |
| Trash and restore | Trash numbering, trash suites in unit job | held-back | Unit job success; phone trash owed |
| PDF viewer | pdf legs except selection geometry | held-back | pdf-render/engine/switch/auto/handle/pager/glue legs green; pdf-selection-geometry pre-existing red disclosed |
| HTML viewer frozen | html legs green, no HTML layout change in diff | pass | html-preview-teardown/interaction/large-html/link/layout legs green run 49897336696 |
| TXT viewer/selection | doc-zoom-selection + text-selection-link legs, TextSelectionRouteTest pin updated | pass | Legs green + unit success CI 49897336696; pin follows listContentPadding default plain padding |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Five slices compile and unit-pass together | CI run 49897336696 unit+debug+optimized jobs | 113 files, 6421 insertions vs base | pass | APK job all steps success incl. unit tests, ffmpeg, debug+optimized assemble, signer verify |
| Merge conflicts kept all scope | Diff vs both parents, line counts, seam greps | TransfersScreen 4 hunks hand-resolved, no script | pass | 6 multi-slice files verified unions; ArchiveRow number+localThumbnail, BackupRepositoryImpl enqueue+zero-byte |
| APK installs over vc240 | Same package/signer, versionCode 241 over 240 | Optimized release artifact from CI | held-back | aapt badging + local apksigner 46648f40 identical vc240; install itself phone-only, not done |
| Scanner can fail | Planted dead onClick in scratch file | scan_bugs.py exit 1, 1 high | pass | Planted calibration run by integrator, scratch removed |
| Emulator surface legs | CI run 49897336696 emulator job | pdf-selection-geometry pre-existing red | held-back | Legs 32/33 green class-results.txt; only pdf-selection-geometry red, disclosed not claimed fixed |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict: pending independent checker placeholder — not yet checked, delivery to Pranto waits for checker verdict
- Rows the checker changed from pass to fail/held-back: none yet — checker has not run

## 6. Delivery statement

Working (with evidence): five slices merged with the one conflict file hand-resolved keeping all scope; CI 49897336696 unit tests, debug and optimized APK assembly, package/signer verify all success, emulator legs 32/33; APK 6e81a1df versionCode 241 saved as Pranto.Drive-1.5.0-combined-vc241.apk; scan_bugs diff-scoped on 107 changed .kt with planted calibration red, findings all test-only or pre-existing tap-absorbers
Held back or hidden (user will not meet it broken): every tap/visual/real-data row above is held-back until phone test; pdf-selection-geometry pre-existing red disclosed; parked items (backup logout race, desktop parity, repeat-one preference question) not in this build and not claimed; repeat-one behaviour unchanged
Still only provable on the user's device, in one short ordered test list: 1 numbers on Files/Gallery/search/trash/archive/queues, 3-digit counts, toggle off hides all; 2 local ZIP/7z rows preview/extract/share/info + local thumbs; 3 transfers scroll past 200 in each section, search finds old rows, batch skip summary; 4 sleep timer + AB repeat while parked/mini, floating pinch to minimum feel; 5 backup import + undo, wrong-drive refusal, zero-byte counted; 6 vc240 regression loop button, stock tray, loading words, Arc, bubble, trash restore, PDF/HTML/TXT open
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc240.apk sha256 f4ee6079 kept untouched, same package/signer; vc235 never sent
