# Delivery gate — TeleDrive Android vc238 (2026-12-16)

Build: vc238 integrated slices A-E on feat/android-vc238-20261216 (base dc5ad5f7 vc237)
Version / version code: 1.5.0 / 238
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc238.apk sha256 6f16c709f08c4e86b32c158f953c182f2c5a901bd72516095596bc9d942ea1af size 179682657 signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 (matches vc237) CI run 49679120190 optimized artifact (unit 1032/1032, APK job success; emulator leg re-run of mini-floating double-tap in same run)
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc237.apk (sha256 80c95e1cd38a5957ffdf3aa355b1b89593dbd6df1defbdebc30b546a132cc8c1, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0)
Builder: integration builder (slices A-E merged, conflicts resolved semantically)
Independent checker (must not be the builder): TBD-independent (fresh-context adversarial bug hunt + checker verdict, coordinator-run)

Rules applied (Pranto 2026-12-16): universal behaviour matrix (feature x surface x reverse x state x theme), design alignment absolute (named screenshot per form or held-back named), Arc behaviour parity not theme-only, find/fix bugs before handover, precedence order recorded below. Status only pass/fail/held-back. Held-back = not proved in CI; the phone test list names exactly what Pranto will meet, nothing is claimed fixed until his phone verdict. A fail row stops delivery.

Precedence resolutions recorded: (1) vc214 free-park bubble ruling (standing) beats edge-snap idea in slice E - no edge snap shipped. (2) B More-truth label "Favorites" (vc238 item 10) beats C test expectation "Add to playlist" - test updated, absent-label list kept. (3) C Previous-restart rule (item 12) beats vc219 single-entry wrap-to-self pin - archive pin updated to null target = restart. (4) Protected current audio player untouched (standing) - Arc behaviours live in Arc themes beside it; stock floating window got the same switch/resize only. (5) Delivery gate/never-repeat (2026-12-16) beats slice-local "tests authored" claims - every row below needs CI evidence or held-back.

## 1. Control inventory — universal matrix rows (feature x surface x reverse x state x theme)

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Arc audio (Files/Gallery/search/trash/archive entry) | Seek bar tap | Tap 75% and 20% of row | Exactly one seek each, near tapped position | Drag commits one seek on release | pass | ArcPlayerStylesSmokeTest.arcAudioSeekTapAndDragEachCommitExactlyOneSeek green CI run 49673670995 arc-player-styles-smoke leg |
| Arc audio | Seek bar tap while paused | Tap 75% | One seek commits | Play after seek | pass | ArcPlayerStylesSmokeTest.arcAudioSeekTapWhilePausedCommitsOneSeek green run 49658447419; ArcAudioSeekCommitTest unit |
| Arc audio | Play/pause pill, prev, next | Tap each; prev on first file; next on last | Play toggles; prev restarts (never greyed/dead); next glyph dims at last | Prev again; shuffle history pop | held-back | TransportPreviousTest unit green run4; ArcSheetLandscapeTransportTest transport rows pending re-run |
| Arc audio | Timer / Equalizer / Speed cells | Tap each | Sheet opens; EQ tint reads live state; speed label truth | Back/scrim/drag dismiss each sheet | pass | ArcPlayerStylesSmokeTest timer+speed sheet tests green run4; ArcMoreTruthTest timer/speed rules |
| Arc audio overflow (More) | Favorites, Rename, Share, Delete rows | Tap each row | Action fires once, sheet closes | Reopen sheet for next row | pass | ArcMoreClickEffectTest.moreRowsFireTheirActionsAndSheetReopens green run 49673670995 arc-more-click-effect leg |
| Arc audio overflow | Background playback row + volume slider | Tap row twice | Toggles once per tap, sheet stays open, volume row present | Second tap reverses | pass | ArcMoreClickEffectTest.moreBackgroundRowTogglesOncePerTapAndStaysOpen green run4 |
| Arc audio overflow | Lyrics, Show lyrics, sync offset rows | Open lyrics sheet; toggle; offset steps and reset | Lyrics sheet fits landscape; single-fire toggle; offset label truth | Toggle back; reset offset to 0 | pass | ArcSheetLandscapeTransportTest.landscapeLyricsSheetFitsWindow green run 49673670995; ArcMoreTruthTest rules |
| Arc video portrait/landscape dark/light/glass | Rail discs (volume, camera/screenshot), lock, aspect | Render + tap in each theme over bright scene | Discs readable (alpha floor 0.88), no washout | Lock unlock; aspect cycles back | pass | ArcVideoChromeTest green run 49673670995 unit (1032/1032); ArcScrimGeometryTest unit |
| Arc video | More panel grid (Mirror, Share, Info, Floating, AB repeat, loop, shuffle, speed) | Tap Mirror (TextureView flip), Share planner, Info; absent labels checked | Every cell works or is absent; no dead label offered | Mirror back; panel Back closes panel only | held-back | ArcMoreTruthTest + SingleSharePlanTest unit; ArcPlayerStylesSmokeTest.arcVideoRailDiscsFloatingCellAndBackClosesMoreOnly; Mirror/Share real-surface click proof is phone-only (held-back reason: CI has no real video/share target) |
| Arc video | Audio-track button | Render with no tracks | Hidden, never dead | With tracks it shows (phone) | held-back | Smoke updated run5: assertCountEquals(0) with no tracks; with-tracks surface phone-only |
| Arc video | CC/subtitle, Speed sheets | Tap each in glass/dark | Sheet opens readable | Dismiss returns to player | pass | ArcPlayerStylesSmokeTest subtitle/speed sheet tests green run4 |
| Queue (Videos/Audio/Files/Gallery/search/archive) | Queue scope + park/reopen sequence | Open queue from Videos section; park and reopen | Queue stays inside its section, original sequence carried | Reopen restores same order; select queue item jumps | held-back | QueueScopeTruthTest unit green run4; real section leak proof phone-only |
| Info sheets (file/folder/archive entry) | Scroll + explicit Close, landscape | Open each of 3 sheets, scroll to end, Close | Scrolls fully, Close works, landscape capped | Reopen each | pass | InfoSheetLandscapeTest desktop unit green run4 (all 3 sheets incl archive-entry Close) |
| Floating window (Arc + stock) | Switch in Settings Playback + player settings | Toggle both places | Same state both places, default from Playback | Toggle off returns to mini | held-back | FloatingWindowLayoutTest unit; settings surface phone-only |
| Floating window | Pinch resize, drag, double-tap size, expand, close, prev, back5/fwd5, play | Pinch out, double-tap, tap buttons | Window grows, size/place remembered, buttons work, close resets session | Pinch in returns; double-tap toggles back | held-back | Pinch proved run 49673670995 (252dp to 378dp); double-tap tap landed on centre play button in test, off-centre fix re-run pending; FloatingWindowLayoutTest unit |
| Mini-player + nav pill | Permanent nav pill, mini above it, dynamic inset | Play, navigate Files/Gallery/Transfers/Home, selection bar | Nav never moves; mini overlays above; content/selection/snackbar inset by stack | Stop playback, inset returns | held-back | MiniFloatingStackTest other tests + BottomStackInsetTest unit; full navigation phone-only |
| Transfer bubble (Transfers/Files/Gallery/Home) | Bubble text fit, badge, drag clamp, dock clearance | Counts 1/2/3 digits, drag to edges, scroll lists to end | Text inside ring exact counts, badge straddles perimeter, last row clears dock 168dp | Drag back; panel open/close; hide/show tab | held-back | TransferBubbleFitTest + TransferBubbleLogicTest unit; screenshots owed CI/device, none claimed; readability shrink at 2-3 digits is Pranto call (alternative wording 62/88 not made) |
| Transfer bubble + mini + selection bar stack | Bubble lift with mini visible and selection bar | Select files while playing | Bubble/strip stack above selection bar and mini, return after | Deselect, stop playback | held-back | Merge wiring bottomLiftDp+selection+mini lifts; no CI surface proof, phone-only |
| TXT/MD viewer (cloud/local/archive) | Fetch stage, watchdog, retry | Cloud TXT Progress(0)+silence; slow-moving; stall after progress | Stage shown immediately, fallback, clear+retry once, Failed with Retry, never Preparing 0 B forever | Retry in place; cancel by leaving | pass | PreviewFetchWatchdogTest green run 49673670995 unit; real cloud file phone-only held in real-path table |
| TXT/MD viewer | Zoom buttons + pinch | Zoom in ladder, out, reset; pinch then button | Animate, anchor held, exact reverse to fit, base preserved | Zoom out returns exactly; reset keeps position | pass | DocZoomButtonsTest unit + DocZoomSelectionTest green run 49673670995 doc-zoom-selection leg |
| TXT/MD viewer | Own selection handles, pill, copy, select-all, tap-clear | Long-press, drag handles both directions, copy, select all, tap empty, tap text | Exact copy no injected newline, handles glued at zoom, tap-empty clears, tap-text keeps | Clear and reselect; zoom out selection stays | pass | DocSelectionTest unit + DocZoomSelectionTest txt tests green run4 except md pill row above |
| Preview resolve (docx/epub/txt remote) | Resolve once, progress repaint, retry generation | Progress ticks, genuine file change, retry bump | Resolve runs once per file, ticks repaint progress only | File change re-resolves | pass | PreviewResolveOnceTest + PreviewProductionRouteTest green run 49673670995 unit |
| Sheets landscape (overflow/timer/EQ/queue/speed/lyrics/info) | Cap, scroll, pinned header, dismiss back/scrim/drag | Open each in landscape, scroll, dismiss 3 ways | No clipping/overlap, handle on screen, all dismiss paths work | Reopen after each dismiss | pass | ArcSheetLandscapeTest unit + ArcSheetLandscapeTransportTest green run 49673670995 leg |
| Arc behaviour inventory (reference parity) | Artwork swipe, seek +- buttons, shuffle/repeat cluster, queue sheet toggles, speed presets/custom, timer presets/end-of-song, EQ bands/bass/virtualizer, overflow Play next/Add to queue, video gestures brightness/volume/seek/double-tap, resume prompt, AB repeat, PiP/background, aspect Fit/Fill/Stretch/Original/16:9, subtitle/audio sheets, mini-player bar | Each mapped: proved above, unit-pinned, or named here | Behaviour parity, not theme-only; missing-by-design labels absent (Decoder/Feedback/Import subtitles/Download subtitles/Subtitle sync/Audio sync/Add to playlist) | Each reverse in rows above | held-back | Inventory source arc-player-study.md + vc237 dead-button audit; gesture/resume/PiP/EQ-band surfaces phone-only, named held-back, none claimed |
| Empty/first/last/long-name/offline states | First file prev, last file next, empty queue, long title, cloud-only, offline | Render/tap each state | No dead or clipped control in any state | Return to normal state | held-back | TransportPreviousTest first/last unit; ArcPlayerStylesSmokeTest long-title test; offline/cloud phone-only |

## 2. Visual matrix — design alignment, named screenshot per form or held-back

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Arc audio | portrait 360x800 | dark | dark artwork | pill, seek, action row in bounds | pass | CI arc-screenshots from ArcPlayerStylesSmokeTest (emulator-smoke-evidence artifact run 49658447419) |
| Arc audio | portrait 360x800 | light | bright | title/action row readable | held-back | screenshot owed device/CI re-run, none claimed |
| Arc audio | portrait 360x800 | glass | bright | discs/pill readable over bright | held-back | screenshot owed device/CI re-run, none claimed |
| Arc audio | landscape 800x360 | dark | dark | artwork left controls right, no overlap | pass | ArcPlayerStylesSmokeTest.arcAudioLandscapeHasArtworkLeftAndControlsRight green run4 |
| Arc audio | landscape 800x360 | light/glass | bright | artwork/pill in bounds | pass | arcAudioLandscapeLightGlassRenders green run4 |
| Arc video | portrait 360x800 | dark/light/glass | bright scene | rail discs, pill, next cell full size, no washout | held-back | video-portrait-glass-bright.png captured in CI test; disc alpha fix re-run pending |
| Arc video | landscape 800x360 | dark/light/glass | bright and dark scenes | scrim middle band clear, controls readable, fog gone | held-back | ArcScrimGeometryTest unit; screenshot owed device, none claimed |
| Overflow/More sheets | landscape | dark/light/glass | bright | capped width/height, rows scroll, header pinned, volume row no overlap | held-back | ArcSheetLandscapeTransportTest re-run pending; screenshot owed |
| Info sheets x3 | landscape | dark/light | busy list | scroll + Close visible, no clip | held-back | InfoSheetLandscapeTest unit; screenshot owed device |
| Floating window | portrait + landscape, min/max size | dark/light/glass | bright video | buttons inside window, no neighbour cover, pinch bounds | held-back | screenshot owed device, none claimed |
| Mini + nav pill stack | portrait | dark/light | list content | mini above pill, content inset, selection bar clear | held-back | screenshot owed device, none claimed |
| Transfer bubble | Transfers/Files/Gallery/Home portrait+landscape | dark/light | busy rows, large counts | text in ring, badge clear, dock clearance, no row cover | held-back | screenshots owed CI/device (slice E), none claimed |
| TXT/MD viewer | portrait zoomed + fit | dark/light | long document | selection glued, pill clamped, zoom buttons clear of text | pass | doc-txt-selected-zoomed.png + doc-md-zoomed.png CI screenshots (DocZoomSelectionTest) |
| Loading/empty/error | preview fetch stages, Failed+Retry, empty queue | dark/light | cloud file | stage text inside, Retry reachable | held-back | screenshot owed device, none claimed |

## 3. Regression sequence — vc237 passes and basics

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open app / home, emulator launch + share probes | CI emulator smoke boot | pass | run 49658447419 Boot emulator and run smoke probes green |
| Equalizer (vc237 pass) | EQ sheet open landscape + tint truth | pass | ArcSheetLandscapeTransportTest EQ leg + ArcMoreTruthTest; no crash |
| Arc sheets portrait (vc237 pass) | Timer/speed/queue/EQ sheets | pass | ArcPlayerStylesSmokeTest sheet tests green run4 |
| Portrait dark visibility (vc237 pass) | Arc audio/video portrait dark render | pass | arcAudioPortraitDarkRenders green run4 |
| Landscape audio layout (vc237 pass) | Artwork left controls right | pass | arcAudioLandscapeHasArtworkLeftAndControlsRight green run4 |
| TXT/MD pinch zoom selection glue (vc237 pass) | Pinch, copy after zoom+pan | pass | DocZoomSelectionTest txt leg green run4 |
| Safety: Dexter/bubble/trash-restore/PDF/HTML | PDF render/engine/switch, HTML arrival/teardown/archive, bubble logic | held-back | pdf-render-smoke, pdfium, html legs green run4; Dexter smoothness on TextureView + trash-restore phone-only |
| PDF selection geometry (known red vc237) | Geometry legs | held-back | pdf-selection-geometry red run4: dragAcrossWords + scrollThenPressAt250, same leg family red in vc237, pre-existing, not claimed fixed |
| Open each media kind, folder, archive entry | Archive alt-player route, audio layout smoke, pager header | pass | archive-alt-player-route, audio-player-layout-smoke, pager-header legs green run4 |
| Back/close from every new panel | Sheet back/scrim/drag, More back, floating close | pass | ArcSheetLandscapeTransportTest back/scrim/drag dismiss green run 49673670995 |
| Trash/restore, undo, deselect | Selection deselect, bubble hide/show | held-back | unit rules only; phone-only surface |
| Queue stays in section | Videos queue scope | held-back | QueueScopeTruthTest unit; phone surface pending |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Cloud TXT no longer hangs Preparing 0 B | Planted Progress(0)+silence, total silence, slow-moving, stall-after-progress flows | both-zero clear+retry once, byte progress forbids clear | held-back | PreviewFetchWatchdogTest planted cases; real Telegram cloud file phone-only |
| Queue never leaks Videos to musics | Section-scoped queue construction + park sequence | park/reopen, shuffle history | held-back | QueueScopeTruthTest; real library phone-only |
| Mirror flips picture | TextureView surface via XML surface_type, mirrored pinch math | pinch focal/pan direction mirrored | held-back | ArcMoreTruthTest.mirroredPinchKeepsFocalPointAndPanDirection; real video flip phone-only |
| Share never silent | Single share planner | single file, selection share | held-back | SingleSharePlanTest unit; real share sheet phone-only |
| Bubble never covers rows/text | Fit-to-chord geometry, dock clearance 168dp | 2-3 digit counts, Transfers screenshot defect | held-back | TransferBubbleFitTest; device screenshot owed |
| APK installs over vc237 | Preview signing secret, stable signer | versionCode 238 over 237 | pass | apksigner verify vc238 cert 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 equals vc237; aapt versionCode 238 |

## 5. Never-repeat planted checks (A1-A17, D1-D9)

A1 dead controls: control inventory + ArcMoreClickEffectTest + absent-label scan (planted label in ArcMoreTruth list caught the scan itself, fixed to exclude owner). A2 basics regression: section 3 sequence in CI. A3 queue leak: QueueScopeTruthTest. A4 tap-seek dead: seek tap tests playing+paused. A5 cloud TXT hang: watchdog planted silence. A6 Previous greyed: TransportPreviousTest first-file restart. A7 one-way: reverse column every row. A8 rotated pan/zoom: mirrored pinch + DocSelection handles at zoom (image rotate surface not in round, held-back). A9 protected player: stock untouched except floating switch, precedence recorded. A10 EQ crash/speed dead: EQ sheet + speed stepper identity fix. A11 PC player: not applicable, Android round only, PC parity held-back named. A12 Arc-only trap: finalisation features regression legs green. A13 Android/PC parity drift: shared ui code changed (PreviewFetch, BottomBarInset, info sheets) - desktop compile not in CI workflow, held-back named. A14 LibreGet: not applicable. A15 patched APK invalid: signer/versionCode check pending APK. A16 debug performance judging: no performance claim made, phone verdict only. A17 sync wedge: fetch gate one-bad-file test. D1 washout: chrome contrast test + disc floor. D2 clipped sheets: landscape sheet tests. D3 nav pill: BottomStackInsetTest + mini stack. D4 compacting: no compacting, sheets scroll instead. D5 mockup drift: no mockup, reference behaviour inventory. D6 flat design: Arc parity inventory. D7 taste without gate: this gate + check_gate.py. D8 header behaviour: gallery-header-manual leg green run4. D9 bubble form: bubble fit/badge/dock rows, free-park preserved.

## 6. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: TBD-independent (coordinator fresh-context adversarial bug hunt next; builder does not mark own work)
- Rows the checker changed from pass to fail/held-back: TBD-independent

Suspected seams for checker: PreviewFetchGate forwarding/cancel races; channelFlow progress ordering vs final content; TextureView PiP/Dexter smoothness and subtitle layer; floating pinch vs double-tap detector arbitration; bubble lift stack with selection+mini+nav-hidden; Arc More cells with real tracks/share targets; desktop compile of shared ui changes; speed custom input vs stepper grid.

## 7. Delivery statement

Working (with evidence): CI run 49673670995 unit 1032/1032, APK job success, emulator 31/33 legs green (red: pdf-selection-geometry pre-existing vc237, mini-floating double-tap test geometry fix re-run pending); rows marked pass name their test/leg
Held back or hidden (user will not meet it broken): every held-back row above is named with reason; absent-by-design More labels stay absent; audio-track button hidden with no tracks; nothing held-back is claimed fixed
Still only provable on the user's device, in one short ordered test list: 1 install over vc237 2 Arc audio tap-seek + prev first/next last 3 Arc video Mirror/Share/Info/More cells landscape+portrait all themes 4 queue from Videos stays Videos, park/reopen 5 floating switch both places, pinch/drag/double-tap Arc+stock 6 mini above nav pill + selection bar 7 bubble on Transfers/Files/Gallery/Home counts+drag+panel 8 cloud TXT stage/retry, zoom buttons, selection copy 9 info sheets scroll/Close landscape 10 PDF/HTML/trash-restore basics
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc237.apk untouched in Pranto_Drive_Merged, reinstall it; vc235 never sent

## 8. Think-like-Pranto walk + bug-hunt prep (2026-12-16 skills)

Walk (sourced from his vc237 verdict + bubble screenshot, hypothesis labelled where his test decides): Job - open a file from terabytes on a modest phone and trust every button. First sight - nav pill permanent, mini above it, bubble text inside its ring, nothing covering rows. First annoyance candidates - bubble shrink text at 2-3 digits (his call, alternative wording not made), floating window centre play button intercepting pinch/double-tap starts (hypothesis - his test decides), TextureView smoothness. Next tap - seek tap, Previous on first file, Mirror, Share: each must visibly do its thing in one tap. Pushed hard - rapid seek taps, drag bubble to edges, rotate mid-sheet, switch theme mid-flow, background/return, offline cloud TXT. States - first/last/empty/long-name/3-digit/cloud/local/offline rows in section 1. Reverse - every row. Kill criteria - audio-track hidden with no tracks, absent More labels stay absent, bubble free-park with hide tab. Universal - Files/Gallery/Collections/search/trash/archive/HTML/text/media rows; PC parity held-back named (shared ui compile not in CI).

Bug-hunt prep for independent checker: scope = 75+ files diff dc5ad5f7..HEAD; deterministic evidence already run = unit 1032, emulator 33 legs, absent-label scan, contrast/geometry unit tests; planted-defect calibration examples that went red this round = dead-label scan catching its own list, flow-invariant failure, gate supervisor leak, disc alpha quantization. Hunter lenses + suspected seams listed in section 6. Checker verdict rows left TBD-independent by design.
