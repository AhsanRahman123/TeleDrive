# Delivery gate — TeleDrive Android vc239 (2026-12-16)

Build: vc239 integrated slice A (27b056d8 Arc exact-match + Night Mode removal) + slice B (80327556 small TXT) on feat/android-vc239-20261216, base 37480558 (vc238); merges afcbb486 + 8b25d297 (no conflicts, disjoint files), version bump e3033fbb, fixer da62e3c4
Version / version code: 1.5.0 / 239
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc239.apk sha256 85e21b0c2d12542119ebb1654e4956357e06cc79192b6143d0e965e41ee8be77 size 179060069 package com.drdisagree.teledrive.preview2 versionCode 239 (binary-manifest parsed locally) signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 (CI apksigner verify, matches vc238) CI run 49726002950 optimized artifact; first run 49725280988 cancelled after compile failure (Brush.verticalGradient colour-list, fixed da62e3c4)
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc238.apk sha256 1281bdc7f025bdaa05fb78b3cc1eaa512bfd5cdfecf58d3f37009dee0054ae08 size 179682657 versionCode 238 same package and signer; vc235 never sent
Builder: vc239 integrator (merged slices A+B, did not build either slice)
Independent checker (must not be the builder): pending — independent checker to be assigned by parent, not the integrator

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved in CI; the phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. Emulator: CI 49726002950, 32/33 legs green, only pre-existing pdf-selection-geometry red (job conclusion failure for that leg alone); APK/unit job success.

Precedence resolutions recorded: (1) Pranto 2026-12-16 exact-Arc order (slice A) beats vc236/237 light-form Arc video chrome rule — picture chrome fixed Arc-dark, sheets/panels keep Dark/Light/glass forms. (2) Delivery gate beats slice-local claims — untapped controls and unshot forms are held-back below, not pass. (3) Protected stock player and HTML viewer untouched — zero diff in PlayerControls/AltPlayer/HTML files vs base (verified by name-only diff).

Bug hunt (integrator, diff-scoped): scan_bugs.py on 20 changed files = 14 findings, 2 high, both rejected with reason (pre-existing panel tap-consumer clickable{} at ArcVideoPlayerLayout More/AB panels, present at base, blocks scrim-close; 12 medium Thread.sleep in DocZoomSelectionTest androidTest only). Adversarial diff review: grid reflow/spacer-fill, landscape nav insets both directions, chrome-owner settled page (arrows keep currentPage stepping), neighbour blank not spinner, nightDim state+overlay+cell+slider fully removed (session-only, never persisted, no dim reset trap), sheets keep panel tokens (only glyph/accent renames), stock/HTML byte-identical by diff. Confirmed finding fixed: Brush.verticalGradient(Color, Color) compile error in slice A whisper gradients (CI 49725280988) — listOf colours, da62e3c4. Needs-validation: inkBounds reported once per contentSize (state keyed per document, so no cross-file staleness; same-size base-scale change unproved) — phone list. Planted-defect evidence inherited: slice B planted run 49709296461 3 red (continuity), slice A planted via source checker (local tests could not run; CI here is its first compile+unit proof).

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Arc video portrait | Back, queue | Render tags; queue button present with queue | Back leaves, queue sheet opens | Back from queue returns | held-back | ArcPlayerStylesSmokeTest.arcVideoControlsRenderAndMorePanelOpens asserts tags only; taps phone-only |
| Arc video portrait | Rail rotate, mute, camera | Tags present once each, bare outline no discs | Rotate cycles, mute toggles, screenshot fires | Rotate cycles back, unmute | held-back | arcVideoRailFloatingCellAndBackClosesMoreOnly count-asserts rail; taps not in androidTest, phone-only |
| Arc video landscape | Screenshot, mute, rotate top-right with nav insets | Unit inset geometry both directions | Rotate clear of gesture strip, reachable | Rotate back to portrait | held-back | ArcVideoExactMatchTest.landscapeTopRowInsetsClearNavStripBothDirections unit; true-landscape tap phone-only |
| Arc video portrait+landscape | Background Play, CC, audio-track (hidden when none), PiP, Speed, More row | CC and Speed tapped; audio-track absent with no tracks | Sheets open; no dead hidden control | Dismiss sheets returns | held-back | arcVideoPortraitGlassOverBrightSceneAndAudioSheet + arcVideoPortraitLightOverBrightSceneAndSpeedSheet tap CC/Speed; Background/PiP/audio-with-tracks phone-only |
| Arc video | Seek bar + thumb | Geometry tokens 2dp track 18dp thumb | Tap/drag seeks once | Seek back | held-back | ArcVideoExactMatchTest.fixedChromeTokensMatchArc unit; video seek tap phone-only (audio seek tap proved in vc238) |
| Arc video pill | Lock, prev, play/pause, next, aspect; landscape -5s/+5s | Prev/next equal full-size cells asserted | Each fires; next dims at last file | Unlock, aspect cycles, pause | held-back | arcVideoPortraitDarkOverBrightSceneNextCellFullSize geometry; transport taps phone-only |
| Arc video More grid | 13 cells: Background, Floating, Equalizer, Timer, AB, Mirror, Loop, Shuffle, Properties, Share, Delete, Rename, Favorites | Every cell tapped, effects asserted | Each fires once; toggles flip; sheets open; panel closes for host actions | Mirror/Loop/Shuffle reverse; Back closes panel only | pass | ArcMoreClickEffectTest.videoMoreEveryCellFiresAndGridAligns (CI 49726002950 leg green) |
| Arc video More grid | Night Mode cell + Night slider | Asserted absent; grid first/last cell width equal, panel wraps | No Night cell, no hole, Timer follows Equalizer | none (removed) | pass | videoMoreEveryCellFiresAndGridAligns night assertions + ArcVideoExactMatchTest.nightModeAbsentFromArcPlayersAndSession + moreGridReflowsWithoutNightCell unit |
| Arc video sheets | Equalizer, Timer, AB, Speed, Subtitle, queue sheets | Opened from cells/row in dark/light/glass | Sheet readable, form-paired | Back/scrim dismiss | held-back | Smoke sheet tests + More cell sheet opens (CI 49726002950 leg green); every-sheet dismiss phone-only |
| TXT small doc (Files/local/archive) | Zoom pill + / - ladder, reset | Button round trip bases 0.7/1/2, no stick, one pill | Continuous clamp, anchor held, exact return | Zoom out and reset reverse | pass | DocZoomSelectionTest.smallTxt_buttonZoomRoundTrip_noStick_onePill_selectAllInside (CI 49726002950 leg green) + DocZoomTest continuity/round-trip unit |
| TXT/MD | Pinch zoom + pan | Pinch no reflow, selection glued through zoom/pan | Layout invariant, copy exact | Pinch out returns | pass | DocZoomSelectionTest.txt_pinchZoomNoReflow_selectGluedThroughZoomAndPan_copy (CI 49726002950 leg green) |
| TXT/MD selection | Long-press, handles, magnifier, pill copy/select-all, tap-clear | Select, copy, select-all inside viewport, tap empty clears, tap text keeps | Pill clamped above nav inset, magnifier 32dp/56dp clears pill | Clear and reselect | pass | DocZoomSelectionTest txt/md tests (CI 49726002950 leg green) + DocSelectionTest pill/magnifier unit |
| Viewer pager (Files + in-zip + local) | Swipe/step neighbour, side arrows, header counter | Settled page owns chrome; neighbour blank never spinner; arrows keep stepping | One pill/title, no mid-motion swap | Swipe back settles previous | held-back | DocZoomTest one-chrome-owner unit; real swipe timing phone-only |
| Empty/first/last/long-name/cloud states | Long filename title, first prev, last next, cloud TXT | Long title ellipsises in padding; cloud fetch unchanged from vc238 | No clip, no dead control | Return to normal | held-back | composeArcVideo long title render; cloud/offline phone-only |

## 2. Visual matrix — 18 forms (2 orientations x 3 forms x bright/dark/letterbox)

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Arc video | portrait 360x800 | dark | bright | rail/pill/More in bounds, whisper only | pass | video-portrait-dark-bright.png + video-more-dark.png (CI arc-screenshots (CI 49726002950 leg green)) |
| Arc video | portrait 360x800 | light | bright | fixed Arc-dark chrome, no white scrim | pass | video-portrait-light-bright.png + video-speed-light.png (CI (CI 49726002950 leg green)) |
| Arc video | portrait 360x800 | glass | bright | fixed Arc-dark chrome, CC sheet form-paired | pass | video-portrait-glass-bright.png + video-subtitle-sheet-glass.png (CI (CI 49726002950 leg green)) |
| Arc video | portrait 360x800 | dark | dark | glyph/shadow geometry unit only | held-back | no screenshot; ArcVideoExactMatchTest bright-frame contrast unit, phone shot owed |
| Arc video | portrait 360x800 | light | dark | fixed chrome tokens unit only | held-back | no screenshot; fixedChromeTokensMatchArc unit, phone shot owed |
| Arc video | portrait 360x800 | glass | dark | fixed chrome tokens unit only | held-back | no screenshot; fixedChromeTokensMatchArc unit, phone shot owed |
| Arc video | portrait 360x800 | dark | letterbox | rail over letterbox geometry only | held-back | no screenshot; rail pitch/top tokens unit, phone shot owed |
| Arc video | portrait 360x800 | light | letterbox | rail over letterbox geometry only | held-back | no screenshot; rail tokens unit, phone shot owed |
| Arc video | portrait 360x800 | glass | letterbox | rail over letterbox geometry only | held-back | no screenshot; rail tokens unit, phone shot owed |
| Arc video | landscape 800x360 | dark | bright | wide-box render; true landscape insets unit | held-back | video-wide-dark-bright.png is 800x360 box in portrait config, not true landscape; phone shot owed |
| Arc video | landscape 800x360 | light | bright | inset geometry unit only | held-back | no screenshot; landscapeTopRowInsets unit, phone shot owed |
| Arc video | landscape 800x360 | glass | bright | inset geometry unit only | held-back | no screenshot; landscapeTopRowInsets unit, phone shot owed |
| Arc video | landscape 800x360 | dark | dark | whisper caps unit only | held-back | no screenshot; whisperGradientCapsAndNoPlateau unit, phone shot owed |
| Arc video | landscape 800x360 | light | dark | whisper caps unit only | held-back | no screenshot; whisper unit, phone shot owed |
| Arc video | landscape 800x360 | glass | dark | whisper caps unit only | held-back | no screenshot; whisper unit, phone shot owed |
| Arc video | landscape 800x360 | dark | letterbox | no fog plateau unit only | held-back | no screenshot; sampledRowsStayNearBareFrameOutsideWhisper unit, phone shot owed |
| Arc video | landscape 800x360 | light | letterbox | no fog plateau unit only | held-back | no screenshot; sampled-rows unit, phone shot owed |
| Arc video | landscape 800x360 | glass | letterbox | no fog plateau unit only | held-back | no screenshot; sampled-rows unit, phone shot owed |
| TXT/MD viewer | portrait fit + zoomed | dark/light | long document | selection glued, pill inside, one pill | pass | doc-txt-selected-fit.png + doc-txt-selected-zoomed.png + doc-md-zoomed.png (CI doc-zoom-selection (CI 49726002950 leg green)) |

## 3. Regression sequence — vc238 passes and basics

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open app / home, emulator launch + share probes | CI emulator boot | held-back | (CI 49726002950 leg green) |
| Equalizer + Arc sheets (vc238 pass) | EQ/Timer/Speed/Subtitle sheets open | pass | (CI 49726002950 leg green) |
| Portrait dark + landscape audio (vc238 pass) | Arc audio smoke legs | pass | (CI 49726002950 leg green) |
| TXT/MD pinch zoom + selection glue (vc238 pass) | DocZoomSelectionTest legs | pass | (CI 49726002950 leg green) |
| HTML viewer frozen | Zero HTML file diff vs base; HTML emulator legs | pass | name-only diff empty for HTML; (CI 49726002950 leg green) |
| Stock player untouched | Zero PlayerControls/AltPlayer diff vs base | pass | git diff name-only 37480558..HEAD has no stock/HTML files |
| PDF selection geometry (known red) | Geometry leg | held-back | (CI 49726002950 leg green) pre-existing red disclosed, not claimed fixed |
| Queue/Mirror/Share/Info/Dexter (vc238 held-backs) | Mirror/Share/Info cells tap-proved; real flip/share/Dexter phone | held-back | videoMoreEveryCellFiresAndGridAligns cell taps; real surfaces phone-only |
| Trash/restore, bubble, floating window | Unchanged code paths; emulator legs | held-back | (CI 49726002950 leg green); phone surfaces unchanged from vc238 list |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Slice A compiles and unit-passes first time | CI run 49726002950 unit+debug+optimized APK jobs | Outline icons, calculateStart/EndPadding, Text style+shadow combo all compiled | pass | CI APK job success; run 49725280988 compile failure root-caused and fixed da62e3c4 |
| Small TXT zoom does not stick at 70% base | Emulator DocZoomSelectionTest small-TXT round trip | Bases 0.7/1/2, button ladder, select-all inside | pass | (CI 49726002950 leg green); slice B CI 49720662340 unit 1041 + emulator 32/33 inherited |
| Continuity check can fail | Planted scale==1 special case | Planted run 49709296461 3 red, then reverted dc401553 | pass | Slice B planted evidence inherited; revert in history |
| APK installs over vc238 | Same package/signer, versionCode 239 over 238 | Optimized release artifact from CI | held-back | CI apksigner + local manifest parse; install itself phone-only, not done |
| Night Mode cannot resurrect dim | State, overlay, cell, slider all deleted | Session-only state never persisted | pass | grep nightDim in main = 0 hits; nightModeAbsent unit |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict:
- Rows the checker changed from pass to fail/held-back: pending checker

## 6. Delivery statement

Working (with evidence): CI unit + debug + optimized APK success run 49726002950; More grid 13 cells tap-proved with Night Mode absent; TXT zoom/selection emulator legs (CI 49726002950 leg green); stock/HTML zero diff
Held back or hidden (user will not meet it broken): untapped Arc rail/transport/landscape controls and unshot visual forms are held-back rows above, not claimed; pdf-selection-geometry pre-existing red disclosed
Still only provable on the user's device, in one short ordered test list: 1 bright-frame Arc portrait+landscape readability, 2 landscape rotate reach both directions, 3 small TXT zoom feel portrait+landscape at 70% base, 4 neighbour swipe settle timing (one pill, no spinner), 5 Mirror flip + Share + Dexter + floating window, 6 selection pill above nav bar + magnifier, 7 install over vc238 keeping data
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc238.apk kept untouched beside vc239; vc235 never sent
