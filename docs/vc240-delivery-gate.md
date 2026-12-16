# Delivery gate — TeleDrive Android vc240 (2026-12-16)

Build: vc240 integrated five slices on feat/android-vc240-20261216, base eb221a7d (vc239): loop c9ceb434, tray feee6127, thumb f432e46f, load 18fdb0a9, bugs 85659c23 (7 commits, items 1-18); merges 05faac93, 7b53c002, 4ab48d7d, 0325d666, 708208d3; version bump 1207acba; fixers b3e0e67f, cfa438e1, ba0640bc
Version / version code: 1.5.0 / 240
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc240.apk sha256 f4ee6079e576c6810fe48611cc99158df2dd4eb127ae50cf7d0cfcc01dd904ef size 179734285 package com.drdisagree.teledrive.preview2 versionCode 240 versionName 1.5.0 (local aapt badging) signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 (CI apksigner verify optimized, matches vc239) CI run 49822363170 optimized artifact TeleDrive-Android-Preview-2-Optimized
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc239.apk sha256 85e21b0c2d12542119ebb1654e4956357e06cc79192b6143d0e965e41ee8be77 size 179060069 versionCode 239 same package and signer; vc235 never sent
Builder: vc240 integrator (merged five slices, did not build any slice)
Independent checker (must not be the builder): independent checker vc240 (built no slice, no integration; fresh-context adversarial re-try 2026-12-16) — DELIVER WITH HELD-BACKS

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved in CI; the phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. CI: run 49810378635 cancelled (integrator conflict-script damage, see bug hunt); run 49810751571 APK job failed on 1 unit test (HtmlNoArrowInsetRouteTest pin, fixed cfa438e1), emulator cancelled; run 49811999658 APK/unit job success, emulator attempt 1 Maven 429 infra, attempt 2 legs 30/33 (pdf-selection-geometry pre-existing red, html-preview-archive-interaction copy flake, vc218-verify classic lyrics tap-scan swallowed by new Speed sheet — test fixed ba0640bc to tap tagged lyrics button); run 49822363170 APK/unit job success, emulator legs 32/33, only pdf-selection-geometry pre-existing red disclosed, not claimed fixed.

Merge conflicts (3 files, bugs slice against loop/tray/thumb/load): AltAudioPlayer.kt (load BufferingPill error surface with Retry kept as the item-3 surface, bugs playing=false and item-4 parked seek-zero kept, bugs duplicate Surface banner dropped so error never double-shows), PreviewScreen.kt (both archiveLoading/archiveLoadingName and archiveFileId params kept, call site passes all), SearchViewModel.kt (clearSelection on query/filter change plus markSearchPending plus fileType category reset all kept). Auto-merges verified: PlayerControls/AltPlayerCommon/ArcPlayerSheets queue initial index present after tray/loop rewrites, MediaPlayer parked play, FileThumbnail loading, MainActivity loading.

Precedence resolutions recorded: (1) Pranto vc240 order (merged 3-state loop everywhere, stock tray, thumb counts/speed, loading everywhere, bug items 1-18) beats slice-local shapes — where load and bugs both built an alt-audio error surface, one surface ships. (2) Delivery gate beats slice claims — untapped controls and unshot forms are held-back, not pass. (3) HTML viewer frozen: only onPageFinished host seam added by load, no layout/inset change; HtmlNoArrowInsetRouteTest pin updated to host shape, no-modifier intent kept. (4) Current audio player protected: alt styles changed only as ordered (loop row, error/buffering pill, queue index).

Bug hunt (integrator, diff-scoped): scan_bugs.py on 95 changed .kt files = 10 findings, 0 high, all Thread.sleep in thumbnail store tests (rejected, test-only); planted dead-handler calibration red (exit 1) then removed. Adversarial merge-seam review found and fixed: conflict-resolution script ate ~350 lines of AltAudioPlayer (473 vs 815 lines) — restored from load merge 0325d666, bugs item-4 seek-zero and playing=false re-applied by hand, 827 lines, fixer b3e0e67f, CI run 49810378635 cancelled before it could prove anything. PreviewScreen/SearchViewModel line counts and diffs vs both parents verified as unions. HtmlNoArrowInsetRouteTest failure root-caused to load host wrapper, pin updated cfa438e1. Parked from hunt (not in vc240): sleep/AB parked enforcement, local-archive dead rows, DOCX/EPUB unbounded read, transfers 200-row paging, desktop parity stubs, backup import, repeat-one preference question, floating min-size geometry — full list in vc240-whole-app-bug-hunt.md.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Classic/M3/Immersive audio | Merged 3-state loop button | Cycle off/all/one in unit + smoke render | One button, state glyph changes, More sheet syncs | Cycle back to off | held-back | AltLoopRowTest 16 tests + AltPlayerStylesSmokeTest in CI 49822363170 unit success; taps phone-only |
| Classic/M3/Immersive audio | Speed control in second loop position | Row layout unit, no scroll at 360dp | Whole row visible, speed sheet opens | Speed back to 1x | held-back | AltLoopRowTest row-fit assertions; sheet tap phone-only |
| Stock video portrait | Glass tray two fixed rows, all controls | Smoke render + tray unit geometry | Every control visible, no scroll, smaller buttons full touch area | Tray hides/shows | held-back | StockTraySmokeTest + PlayerTrayTest in CI unit success; taps phone-only |
| Stock video landscape | One slim tray row, slim transport/seek | Unit geometry clear of gesture strip | One row, nothing clipped | Rotate back portrait | held-back | PlayerTrayTest landscape assertions; true landscape phone-only |
| Stock/Arc/alt queue sheets | Queue list opens at current track | Initial index unit/source check | Current row visible first, no scroll hunt | Close sheet, reopen | held-back | initialFirstVisibleItemIndex in PlayerControls/AltPlayerCommon/ArcPlayerSheets verified post-merge; visual phone-only |
| Archive thumbnails | Notification true count, faster generation | Store/policy unit tests, funnel counts | Count climbs honestly, partial posters over 8MiB | Cancel job, counts settle | held-back | Vc240ThumbStoreTest + Vc240ThumbPolicyTest in CI unit success; real zip phone-only |
| Every viewer switch | FileLoading stage words + cancel where cancellable | FileLoadingTest 17 tests, surfaces wired | Stage named, name shown, back cancels archive load | Cancel returns to list | held-back | FileLoadingTest + load slice wiring Files/Gallery/Search/Trash/preview/archive; real timing phone-only |
| Alt audio error | Buffering pill / error pill with Retry | Source + unit seam | Error never silent, Retry re-prepares | Dismiss by leaving, error clears on READY | held-back | AltAudioPlayer onPlayerError + BufferingPill post-merge review; real error phone-only |
| Mini/floating player | Play after ended | parkedPlayAction unit | Seek zero then play, never dead | Pause, play again | held-back | Vc240PlaybackIdentityTest + MediaPlayer/AltAudioPlayer seek-zero; parked surfaces phone-only |
| Search/Files selection | Select then change query/filter | Selection prune tests | Hidden files never acted on | Reselect visible | pass | SearchSelectionPruneTest + visibleSelectionIds in CI unit success |
| Transfers header | Counts from SQL aggregates | Header totals tests | Counts true beyond 200-row cap | Filter changes recount | pass | TransferHeaderCountsTotalsTest in CI unit success |
| Settings account row | Previously dead row | Small-cluster tests | Row acts or is clearly inert-labelled | Back returns | held-back | Vc240SmallClusterTest unit; tap phone-only |
| Empty/first/last/long-name/cloud states | Long names, first/last queue, cloud-only files | Unit edge cases in slice tests | No clip, no dead control | Return to normal | held-back | Slice unit suites green in CI 49822363170; device states phone-only |

## 2. Visual matrix — forms the round ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Alt audio loop rows Classic/M3/Immersive | portrait 360dp | dark/light/glass | bright/dark | Row fits no scroll, unit geometry | held-back | no screenshot; AltLoopRowTest geometry, phone shot owed |
| Stock video tray | portrait 360dp two rows | glass | bright/dark video | All controls visible unit | held-back | no screenshot; StockTraySmokeTest render, phone shot owed |
| Stock video tray + transport | landscape 800x360 one slim row | glass | bright/dark video | Clear of gesture strip unit | held-back | no screenshot; PlayerTrayTest, phone shot owed |
| FileLoading overlay | portrait + landscape | dark/light | bright/dark/busy | Stage words, name ellipsises, cancel reachable | held-back | no screenshot; FileLoadingTest, phone shot owed |
| Archive loading over list | portrait | dark/light | archive list | Below header band, back tappable | held-back | no screenshot; PreviewScreen padding-top seam, phone shot owed |
| PDF pill right edge | portrait | dark/light | document | Clamped like DocSelection | held-back | no screenshot; bugs item 15 unit, phone shot owed |
| Queue sheets at current | portrait + landscape | dark/light/glass | player | Opens at current, no clip | held-back | no screenshot; phone shot owed |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open app / home, emulator launch + share probes | CI emulator legs | pass | run 49822363170 legs 32/33, launch/share probes green |
| vc239 Arc exact-match + Night Mode removal | Arc smoke/unit suites in CI unit job | held-back | Unit job success + emulator legs 32/33 run 49822363170 |
| vc239 small TXT zoom/selection | DocZoom suites in unit job | held-back | Unit job success; doc-zoom-selection leg green run 49822363170 |
| HTML viewer frozen geometry | HtmlNoArrowInsetRouteTest updated pin | pass | CI unit success after cfa438e1; no modifier, no inset |
| Stock player basics | Tray rewrite unit + smoke | held-back | PlayerTrayTest/StockTraySmokeTest; phone transport owed |
| Trash/restore, bubble, floating window | Unchanged paths, bugs item 4 parked play | held-back | Unit success; phone surfaces owed |
| PDF selection geometry (known red) | Emulator leg | held-back | Pre-existing red disclosed, not claimed fixed |
| Queue stays inside its own section | Queue index + identity tests | pass | Vc240PlaybackIdentityTest in CI unit success |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Five slices compile and unit-pass together | CI run 49822363170 unit+debug+optimized jobs | 97 files, 7095 insertions vs base | pass | APK job all steps success incl. unit tests, ffmpeg, optimized assemble, signer verify |
| Merge conflicts kept all scope | Diff vs both parents, line counts, seam greps | AltAudioPlayer restore after script damage | pass | b3e0e67f fixer; queue index/parked play/search prune verified in tree |
| APK installs over vc239 | Same package/signer, versionCode 240 over 239 | Optimized release artifact from CI | held-back | aapt badging + CI apksigner 46648f40; install itself phone-only, not done |
| Scanner can fail | Planted dead onClick in scratch file | scan_bugs.py exit 1, 1 high | pass | Planted calibration run by integrator, scratch removed |
| Emulator surface legs | CI run 49822363170 emulator job | pdf-selection-geometry pre-existing red | held-back | Legs 32/33 green; only pdf-selection-geometry red, disclosed not claimed fixed |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict: DELIVER WITH HELD-BACKS — data-loss items 1-4 fixes real in code+tests (Search prune at uiState + clear on query/filter, Files kind/subtree clear both selections, channel delete remote count, single alt-audio BufferingPill error with Retry + playing=false, parked seek-zero in MediaPlayer+AltAudioPlayer); loop cycle/toggle plan matches real toggle semantics incl. dual-true, More-sheet sync via shared state; tray pin migration REPEAT_ALL/ONE to one LOOP at first occurrence, geometry/insets in PlayerControls FlowRow (no scroll, landscape extra inset both sides); thumb funnel exactly-once counter, base keys excluded from targets, invariant done+failed+skipped+left=total, wire caps 12MiB AUTO/32MiB deliberate >8MiB partial, audio 2/8MiB; loading wired Preview/Local/Search/Trash/Gallery/Files/mini-floating, HTML diff is onPageFinished seam only (frozen); merge seams AltAudioPlayer 827 lines single error surface, PreviewScreen both archive params, SearchViewModel clear+pending+category reset; protected Arc sheets queue-index only, ZoomableImage additions only; APK sha256 f4ee6079 size 179734285 byte-identical to CI 49822363170 optimized artifact, signer cert 46648f40 parsed locally from signing block and identical to vc239, package/versionCode 240 from CI aapt verify + build.gradle; CI evidence class-results.txt 32/33, only pdf-selection-geometry red, same leg red in vc239 CI 49726002950 (pre-existing); scan_bugs on 97 changed .kt = 16 findings 0 high (all test Thread.sleep), planted dead handler red exit 1; planted-defect assertions in loop/tray/thumb tests would go red. Nothing tap/visual claimed — all such rows stay held-back for Pranto phone verdict
- Rows the checker changed from pass to fail/held-back: none — pass rows are unit/CI-proved only, tap/visual rows were already held-back and stay held-back; stale counts noted (gate says 97 files/7095 insertions and scanner 95 files/10 findings; actual 101 files vs base incl. gate, 97 changed .kt, scanner 16 findings 0 high) — wording only, no row state affected

## 6. Delivery statement

Working (with evidence): five slices merged with conflicts resolved keeping all scope; CI 49822363170 unit tests, debug and optimized APK assembly, package/signer verify all success, emulator legs 32/33; APK f4ee6079 versionCode 240 saved as Pranto.Drive-1.5.0-combined-vc240.apk; scan_bugs diff-scoped 0 high with planted calibration red
Held back or hidden (user will not meet it broken): every tap/visual/real-data row above is held-back until phone test; pdf-selection-geometry pre-existing red disclosed; parked hunt items (sleep/AB parked, local-archive rows, DOCX/EPUB OOM, transfers paging, desktop parity) not in this build and not claimed
Still only provable on the user's device, in one short ordered test list: 1 loop button cycle in Classic/M3/Immersive + speed position, row fits; 2 stock video tray portrait two rows + landscape one slim row, transport; 3 zip thumbnails count climbs true + speed; 4 switch files every kind/surface, loading stage words + cancel; 5 queue sheet opens at current, mini/floating play after song ends; 6 search select then change query, trash acts only on visible; 7 alt audio error Retry; 8 basics regression open folder/media kinds/trash restore
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc239.apk sha256 85e21b0c kept untouched, same package/signer; vc235 never sent
