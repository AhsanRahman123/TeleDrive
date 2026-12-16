# Delivery gate — TeleDrive Android vc239 (2026-12-16)

Build: vc239 integrated slice A (27b056d8 Arc exact-match + Night Mode removal) + slice B (80327556 small TXT) on feat/android-vc239-20261216, base 37480558 (vc238); merges afcbb486 + 8b25d297 (no conflicts, disjoint files), version bump e3033fbb, fixer da62e3c4
Version / version code: 1.5.0 / 239
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc239.apk sha256 85e21b0c2d12542119ebb1654e4956357e06cc79192b6143d0e965e41ee8be77 size 179060069 package com.drdisagree.teledrive.preview2 versionCode 239 (binary-manifest parsed locally) signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 (CI apksigner verify, matches vc238) CI run 49726002950 optimized artifact; first run 49725280988 cancelled after compile failure (Brush.verticalGradient colour-list, fixed da62e3c4)
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc238.apk sha256 1281bdc7f025bdaa05fb78b3cc1eaa512bfd5cdfecf58d3f37009dee0054ae08 size 179682657 versionCode 238 same package and signer; vc235 never sent
Builder: vc239 integrator (merged slices A+B, did not build either slice)
Independent checker (must not be the builder): independent checker (fresh-context adversarial re-check 2026-12-16, did not build slices A/B or the integration)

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
- Checker verdict: DELIVER WITH HELD-BACKS — APK/CI claims verified by the
  checker personally; riskiest rows re-tried from code, tests and CI
  artifacts; no fail row found; held-backs below are truly held (untapped
  Arc rail/transport/landscape controls, 15 unshot visual forms, install,
  pdf-selection-geometry pre-existing red). Nothing claimed fixed until
  Pranto's phone verdict on the ordered list in section 6.
- Rows the checker changed from pass to fail/held-back: none. One evidence
  wording correction: the PDF-selection regression row says "(CI leg
  green)" — that leg is RED (pre-existing); the row status held-back is
  correct, the parenthetical is wrong. No other fabricated evidence found:
  every named screenshot exists in the CI 49726002950
  emulator-smoke-evidence artifact and the bright-frame/More shots were
  viewed by the checker.
- Checker APK verification (own parse, no builder numbers trusted):
  179060069 bytes, sha256
  85e21b0c2d12542119ebb1654e4956357e06cc79192b6143d0e965e41ee8be77,
  binary manifest package com.drdisagree.teledrive.preview2, versionName
  1.5.0, versionCode 239 (238 absent); v2 signing-block cert extracted and
  openssl-verified: sha256
  46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0
  (CN=TeleDrive Android Preview), byte-identical cert in the vc238 APK
  (179682657 bytes, sha256 1281bdc7... re-verified, fallback untouched).
- Checker CI verification: run 49726002950 head da62e3c4 (gate commit
  bd8a9819 is docs-only on top), APK job success; class-results.txt from
  the artifact read directly: 32/33 legs exit 0, only
  pdf-selection-geometry exit 1 (pre-existing, disclosed).
- Checker re-tries: (1) Bright-frame Arc chrome — only two picture
  overlays exist in ArcVideoPlayerLayout (whisper gradients 0.32/72dp top,
  0.38/132dp bottom, token-driven); the other black-alpha boxes are the
  More/AB panel dim layers (0.45, pre-existing); portrait rail buttons are
  bare (clip + clickable, no disc background); pill is black 0.52
  translucent; viewed video-portrait-light-bright.png: white outline
  glyphs + shadow readable, mid-frame bare, no fog, no white scrim.
  Contrast unit asserts >=3:1 glyph/accent/filename/times on shadowed
  whisper over pure white. (2) Landscape insets — topRowInsetsDp adds
  nav start AND end insets to the 12dp base, wired from
  WindowInsets.navigationBars calculateStart/EndPadding; unit covers
  strip-right, strip-left, both, portrait; true-landscape tap honestly
  held-back. (3) Small TXT — clamp centre blend is smoothstep in
  ln(scale): checker-computed y at scale 0.999/1/1.001 moves 0.018px for
  a 300px centre (continuous); reset lands explicitly at top
  (docResetOffset); one chrome owner = settledPage for header/counter/
  content/pill while arrows keep currentPage stepping; neighbour renders
  blank Box, never spinner (Files pager + archive overlay both);
  magnifier 32dp radius/56dp lift with pill-overlap shift-and-recheck,
  pill clamped above navigationBars bottom inset on Files/local/archive
  routes. inkBounds keyed per document state (rememberDocZoomState by
  file id), reported once per contentSize — same-size base-scale change
  remains needs-validation, on the phone list. (4) Night Mode — grep of
  HEAD main sources: no nightDim/arcNightDim/"Night Mode" cell/slider/
  overlay anywhere (only the ARC_ABSENT_LABELS guard and a removal
  comment; MainActivity uiMode is unrelated); at base it was
  session-only, never persisted, so no upgrade dim trap; More grid 13
  cells reflow 4/4/4/1 spacer-filled, screenshot viewed: Timer follows
  Equalizer, no hole, Favorites last-row cell same width (androidTest
  asserts panel wrap + first/last width + all 13 cells tapped with
  effects + Night count 0). (5) Sheets Dark/Light/glass — arcVideoChrome
  panel/sheet tokens byte-identical to base (surface floor 0.83, opaque
  panel, sheetContainer F4F4F8/202020, border, ink, accent); only the
  scrim/disc token overrides were removed and no sheet composable reads
  scrimTop/scrimBottom/discSurface (grep of ArcPlayerSheets = 0), so
  sheets cannot have changed. (6) Stock + HTML zero diff — name-only diff
  37480558..HEAD is 21 files, no PlayerControls/AltPlayer/HTML/audio-Arc
  files; vc238 passes (EQ/sheets, portrait dark, landscape audio,
  TXT/MD pinch+selection) have green CI legs in this run.
- Checker planted-defect logic: (a) 0.83 scrim restored via the whisper
  tokens goes red (cap asserts <=0.32/<=0.38 + strictly-fading +
  bare-mid-frame); a scrim Box added bypassing the tokens would NOT be
  caught by unit tests and screenshot tests capture without pixel
  asserts — gap named for next round, current code verified clean by
  grep. (b) scale==1 clamp special case goes red: continuity assert
  <1px vs a centre-height jump; actually planted in slice B (run
  49709296461, 3 red, reverted dc401553). (c) Night cell re-added goes
  red three ways: source-scan unit, androidTest tag/text count 0,
  ARC_ABSENT_LABELS; even a cell renamed "Night" trips the androidTest
  text count.
- Checker bug hunt: scan_bugs.py re-run by checker on changed main +
  androidTest files = 14 findings, 2 high, exactly as the gate states;
  both high are the pre-existing More/AB panel tap-consumer clickable{}
  (present at base 37480558, intentional scrim-close blockers), 12 medium
  are Thread.sleep in androidTest only. No confirmed new bug; no code
  changed by the checker.

## 6. Delivery statement

Working (with evidence): CI unit + debug + optimized APK success run 49726002950; More grid 13 cells tap-proved with Night Mode absent; TXT zoom/selection emulator legs (CI 49726002950 leg green); stock/HTML zero diff
Held back or hidden (user will not meet it broken): untapped Arc rail/transport/landscape controls and unshot visual forms are held-back rows above, not claimed; pdf-selection-geometry pre-existing red disclosed
Still only provable on the user's device, in one short ordered test list: 1 bright-frame Arc portrait+landscape readability, 2 landscape rotate reach both directions, 3 small TXT zoom feel portrait+landscape at 70% base, 4 neighbour swipe settle timing (one pill, no spinner), 5 Mirror flip + Share + Dexter + floating window, 6 selection pill above nav bar + magnifier, 7 install over vc238 keeping data
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc238.apk kept untouched beside vc239; vc235 never sent
