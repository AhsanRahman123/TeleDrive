# Delivery gate — Pranto Drive Android vc271 (2026-12-27, guardian fix round)

Build: vc271 island + lyrics round, Android-only, branch round/vc271-20261226
Version / version code: 1.5.0-vc271 / 271
Artifact file + hash: Pranto.Drive-vc271.APK, 50,627,247 bytes, sha256 088d0aab6b6d73b590b23a912a2cc39d88b8e10181d0d8b595727bf6d3100a61 (CI 52077288909 TeleDrive-Android-Preview-2-Arm64 artifact, HEAD 2e75f1c3, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 verified from APK with aapt2 + apksigner)
Known-good fallback kept untouched: vc270 APK + vc269 baseline; miniplayer restore tag vc270-miniplayer-known-good-pre-island; nothing installed on phone or PC
Builder: Muse vc271 fix builder subagent
Independent checker (must not be the builder): fresh guardian re-check PENDING — builder does not self-certify; check_gate PASS is a format check only, not checker evidence

Rules:
- Every visible control gets a row. No row = not checked = do not deliver.
- Status is only: pass, fail, held-back.
- Held-back row must say what was removed or hidden.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Island pill | pill tap (coordinates) | tap center | expands to card | collapse handle tap | pass | MiniFloatingStackTest 27/27 CI 52077288909 |
| Island pill | swipe left/right | drag | next/previous track | opposite swipe | pass | islandEveryControlByCoordinates |
| Island pill | swipe up | drag | hides, Show pill returns | Show pill tap | pass | islandEveryControlByCoordinates |
| Island bubble | transfer bubble tap itself | coordinate tap | transfers page expands | bubble tap back to media | pass | islandBubbleTapAndBodySwipeSwitchPages |
| Island card | page dots | tap dot | page switches, remembered per track | tap other dot | pass | islandDotsSwitchAndRemembered |
| Island card | body swipe | swipe card body both ways | page switches (not only handle) | opposite swipe | pass | islandBubbleTapAndBodySwipeSwitchPages + islandEveryControlByCoordinates |
| Island card | play/pause single | tap | toggles | tap again | pass | islandEveryControlByCoordinates |
| Island card | prev/next | tap | track changes | opposite button | pass | islandEveryControlByCoordinates |
| Island card | wavy seek | drag to both edges | seek lands near 0 and near end | drag back | pass | islandSeekVolumeDragToEdges |
| Island card | volume slider compact | drag to both edges | volume near 0 and near 1, page does not flip | drag back | pass | islandSeekVolumeDragToEdges + island-expanded-compact-volume.png |
| Island card | sleep set 5/15/30 + Off | coordinate taps from card | deadline armed, full Sleep m:ss countdown chip inside card (text regex + bounds asserted), Off clears | expiry pauses + clears | pass | islandSleepSetClearAndExpiryPauses + island-sleep-set.png looked at (Sleep 4:59 fully inside pill row) |
| Island card | title/artwork tap | tap | returns to full player, surface detached first | Back returns to island | pass | videoIslandRealFixtureFiveLoopsGalleryBack 5x |
| Island card | (x) hide | tap | island hides, playback continues | Show pill | pass | islandPillExpandsToCardWithHideEveryStyle every style |
| Island card | Customize toggle | coordinate tap open, sliders/toggles, coordinate tap close | panel opens, island above is live preview; close removes panel, volume returns | tap again closes (asserted panel gone) | pass | islandCustomizeEveryControlByCoordinates + customize-portrait/landscape/closed-landscape.png looked at |
| Customize panel | every slider (7) | coordinate tap at 75% each | values apply live + persist | reset restores | pass | islandCustomizeEveryControlByCoordinates |
| Customize panel | every toggle (appearance/album tint/bubble/haptics/hide-landscape/media/transfers/sleep) | coordinate tap each | setting flips; appearance visibly changes surface | reset restores | pass | islandCustomizeEveryControlByCoordinates + customize-material-appearance.png |
| Customize panel | export/import/reset | taps; invalid clipboard import | export feedback, valid import feedback, invalid = visible no-op feedback, reset defaults | — | pass | islandCustomizeEveryControlByCoordinates |
| Transfer island | pill tap | tap | expands card | collapse chevron | pass | transferIslandShowsPercentSpeedAndTapOpens |
| Transfer island | swipe up hide pill + expanded header | drag up both | hides until next batch | new batch un-hides | pass | transferIslandSwipeUpHidesPillAndExpanded |
| Transfer island | Open Transfers | tap | navigates Transfers | Back | pass | transferIslandShowsPercentSpeedAndTapOpens |
| Lyrics picker | candidate row | tap | applies, remembered pin | undo/reject refetch | pass | LyricsSourceVc258Test suite green CI unit |
| Lyrics view | tap-a-line | tap line | seek+play | tap another line | pass | alt-player-styles-smoke 0 CI 52077288909 |
| Auto-collapse | short setting + interaction | 3s setting, interact at 2s | still open at 4s, collapses after | TalkBack disables (code) | pass | islandAutoCollapseRearmsOnInteraction; TalkBack row held-back device |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Full screen Files + pill+bubble | portrait S23 360x806dp, drawn notch | light | Files header/search/list | header below pill, bubble inside 360dp, pill clear of notch | pass | screenshots/s23-portrait-files-light.png looked at |
| Full screen expanded card | portrait S23 | light | Files header | header below expanded card, readable | pass | s23-portrait-expanded-light.png looked at |
| Full screen Transfers | portrait S23 | dark | Transfers header | readable below pill | pass | s23-portrait-transfers-dark.png |
| Full screen landscape | landscape S23 806x360dp, drawn side notch | dark | Transfers header | true 806x360dp capture (density 1), header/search/list readable white-on-dark below pill, side notch clear of text (40dp fixture margin), card surface capped 560dp centred with bubble contained inside 806dp (bounds asserted), compact landscape card capped 340dp, volume+transfer strip inside 360dp (asserted) | pass | s23-landscape-transfers-dark.png + s23-landscape-expanded-dark.png looked at |
| Island card compact volume + sleep row | portrait | dark island | — | compact thin track, thumb contained, no stray capsule (old grey pill was the default Material3 slider inactive-track end + stop dot at near-max volume; custom IslandSliderTrack removed it), dots+Customize plain, full Sleep 4:59 chip inside card | pass | island-expanded-compact-volume.png + island-sleep-set.png looked at |
| Customize panel | portrait + landscape | dark | card | panel capped + scrolls, fresh scroll per orientation, first slider (Pill thickness) fully visible below transport row (bounds asserted: slider top >= play bottom, inside panel), sliders compact round thumbs | pass | customize-portrait.png + customize-landscape.png (true 806x360) looked at |
| Transfer fixture beside list | portrait full screen | light | Transfers list row | 10/50/90% island = list, non-zero mid-transfer | pass | transfer-fixture-10pct/50pct/90pct.png looked at |
| Live video island | portrait full screen Gallery header | dark | Gallery | real fixture frames move (pixel diff asserted), not black void | pass | island-video-live-fixture.png looked at |
| Lyric voice-lock fixture | portrait | dark | lyrics lines | active line follows real playback clock | pass | lyric-voice-lock-fixture.png |
| Real S23 notch/cutout | device | both | real app | displayCutout inset in shell code + drawn-notch proof | held-back | real device cutout only provable on Pranto phone |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | emulator smoke launch | pass | CI 52077288909 cold-start matrix (fresh+upgrade+force-stop, cold-start/RESULT.txt) |
| Audio players every style | alt/ytmrs/metrolist smoke classes | pass | class-results alt 0, ytmrs 0, metrolist 0 |
| Video island live surface + return | instrumented real fixture 5x | pass | MiniFloatingStackTest 27/27 |
| Background advance | instrumented | pass | background-advance 0 |
| PDF/HTML/TXT viewers | smoke classes | pass | pdf/html classes 0 except pdf-selection-geometry |
| pdf-selection-geometry | instrumented | held-back | 2 failures, identical pre-existing pair on vc269 base and every vc271 CI run; not touched this round; overall CI conclusion is FAILURE for this reason — not claimed green |
| Arc player styles / Arc more | instrumented | pass | arc classes 0 |
| Upload queue/resume | untouched locked path | pass | no transfer-engine diff; widget classes 0 |
| PC build | not built, not touched | held-back | shared changes DO affect next PC build: lyrics order/demotion, batch-completed-bytes aggregate, TeleDriveApp island padding removal, Settings island subtitle now Android-gated (PC only loses wrong island text). PC must re-prove on its next build; no desktop/ diff this round |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): fixture transfer 10/50/90 beside list + monotonic batch unit proof; no Telegram real-file run — held-back device
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): emulator fresh install + upgrade install over data + force-stop restart all pass CI 52077288909 (cold-start/ screenshots+pids, RESULT fresh+upgrade+force-stop OK); true vc270->vc271 upgrade on Pranto phone held-back device
Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): island shell-level above all routes; full-screen Files/Transfers/Gallery headers proven; Collections/search/trash visual rows held-back
Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): none with why — queue engine locked ground, untouched; no prompt added
Reference capture checked (reference screens, controls, gestures, scroll and wheel actions, and keyboard mapping captured before building and compared side by side, or none with why): Material Island/RustyIsland studies + SOLID-PLAN; bubble+dots, wavy seek, springs compared in screenshots
Batch transfer shape checked (whole nested count at start, active maximum, queued order, next starts on finish, no silent stall or dead resume, single large file continuous or mid-file wait named, or none with why): percent monotonic truthful — batch-completed bytes (DB aggregate since batch queued) ride numerator+denominator; unit: 25% -> 50% on completion, never backwards; single-file byte percent unchanged
App and cache size checked (total app plus cache and data against the user budget, in-app accounting agrees with the operating system total, or none with why): APK 50,627,247 bytes arm64; cache accounting untouched
Timed feature checked (sync against the real media clock on the proving file and source, background advance, mini and full player, or none with why): lyric voice-lock fixture song (real mp3+LRC, active line at 5s/9s crossings) + tap-line instrumented; real-song device sync held-back
Locked ground and scope checked (confirmed-working and do-not-touch surfaces and platforms named before editing, only the named scope changed, locked flows re-proved unchanged on the same real file and flow, or none with why): Android-only delivery; no desktop/ diff; shared diff named in PC row above; video loading/streaming untouched
Interactive claim proof checked (each claimed point mapped to a gate row tapped in its live state, claimed count reconciles with passing rows, repeated gestures chain with instant feedback, animated transition shown, reference behaviour actually observed, or none with why): coordinate-tap instrumented rows above, MiniFloatingStackTest 27/27; semantics-only proof banned in island tests
Limits named at completion (known limits, delays, blockers, and untested parts named in the completion message, or none): held-backs in section 6

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Batch percent monotonic | unit summary fixtures + DB aggregate code | file completes mid-batch | pass | Vc271IslandTest batchPercentNeverGoesBackwardsOnCompletion |
| Single reserved space | production IslandReservedShell full screen | expanded card + landscape + drawn notch | pass | islandReservedShellFullScreenS23 |
| Live video movement | real mp4 fixture in androidTest assets | frame pixel diff + 5x park/expand/collapse/return + Gallery-Back-mini-tap | pass | videoIslandRealFixtureFiveLoopsGalleryBack |
| Finish notification | emulator NotificationManager | active notification asserted | pass | finishNotificationPostsOnEmulator |
| Album tint | artwork colour extractor wired + toggle | no-artwork = no tint | held-back | tint code + toggle proven; visible tint on real cover held-back device; cookie artwork NOT implemented, claim removed |
| WIDE finish flash | resolveIsland FINISH_ALERT wired | old history never permanent done | pass | code + transfers tab/row gated on flash; visual flash screenshot held-back |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict: PENDING fresh guardian re-check of items 1-3 (sleep chip, customize-landscape first slider, gate/fixture/stale-verdict) — builder does not self-certify; check_gate PASS is format only; stale guardian-verdict-vc271.md removed from delivery folder (archived in hidden_files), guardian writes the new verdict
- Rows the checker changed from pass to fail/held-back: guardian FIX-THEN-DELIVER list addressed in this round (86953dcf, 6a6228ce + builder fixes 8b2a7915 density-pin/bounds, 15bba7a1 560dp surface cap replacing uncompiled align, 2e75f1c3 getOrNull import); re-check pending

## 6. Delivery statement

Working (with evidence): single reserve owner + cutout inset + hide-in-landscape zero reserve, monotonic batch percent, bubble/body/handle swipes, sleep set/clear/expiry, seek/volume edge drags, compact volume, contained bubble, custom progress bars (no stop dot), pill artist line, customize every control + invalid-import feedback + appearance visible, album tint/media/sleep settings wired, resolveIsland/islandSwipePage wired, WIDE finish flash, old-history done fixed, auto-collapse re-arm + TalkBack disable, S23 full-screen shots, transfer 10/50/90, finish notification emulator, 5x real-video loop, lyric voice-lock fixture, MiniFloatingStackTest 27/27, main CI job success
Held back or hidden (user will not meet it broken): real S23 cutout, TalkBack auto-collapse device proof, album tint visible on real cover, cookie artwork (not implemented, not claimed), WIDE flash screenshot, Collections/search/trash visual rows, pdf-selection-geometry x2 pre-existing (overall CI FAILURE for that class only), PC re-proof of shared changes on next PC build
Still only provable on the user's device (named plainly, no test list handed over unless the user asks for one): real notch fit, notification delivery on phone, real-song lyric sync, real Telegram transfer percent beside list
Fallback if this build is bad: vc270 APK / vc269 baseline untouched, miniplayer restore tag kept
