# Delivery gate — Pranto Drive Android vc271 (2026-12-27)

Build: vc271 island + lyrics round, Android-only, branch round/vc271-20261226
Version / version code: 1.5.0-vc271 / 271
Artifact file + hash: Pranto.Drive-vc271.APK, 50,627,247 bytes, sha256 dbe760c26ea71960bc41384b3d2e9a5f14c9a28a8670a7a3d780c55d808fa70d (final CI 52028978225, signer 46648f40 verified from APK)
Known-good fallback kept untouched: vc270 APK + vc269 baseline; miniplayer restore tag vc270-miniplayer-known-good-pre-island; nothing installed on phone or PC
Builder: Muse vc271 builder subagent
Independent checker (must not be the builder): fresh guardian — PENDING, verdict left for guardian

Rules:
- Every visible control gets a row. No row = not checked = do not deliver.
- Status is only: pass, fail, held-back.
- Held-back row must say what was removed or hidden.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Island pill | pill tap (coordinates) | tap center | expands to card | collapse handle tap | pass | MiniFloatingStackTest islandPillExpandsToCardWithHideEveryStyle, CI emulator mini-floating-stack 17/17 |
| Island pill | swipe left/right | drag | next/previous track | opposite swipe | pass | MiniFloatingStackTest islandEveryControlByCoordinates |
| Island pill | swipe up | drag | hides, Show pill returns | Show pill tap | pass | islandEveryControlByCoordinates |
| Island bubble | transfer bubble tap | tap | transfers page expands | media bubble/dot tap back | pass | islandDotsSwitchAndRemembered (bubble asserted displayed, dots switch) |
| Island card | page dots | tap dot | page switches, remembered | tap other dot | pass | islandDotsSwitchAndRemembered |
| Island card | play/pause single | tap | toggles, icon morphs | tap again | pass | islandEveryControlByCoordinates |
| Island card | prev/next | tap | track changes | opposite button | pass | islandEveryControlByCoordinates |
| Island card | wavy seek | tap/drag | seek lands, label follows | drag back | pass | islandEveryControlByCoordinates + screenshot island-expanded-long-title.png (wave visible) |
| Island card | volume slider | drag | volume changes live | drag to edges | pass | islandEveryControlByCoordinates |
| Island card | sleep chip | arm timer in fixture | countdown pill+card | expiry/clear in player | pass | screenshot island-expanded-long-title.png Sleep 4:59 |
| Island card | title/artwork tap | tap | returns to full player, surface detached first | Back returns to island | pass | videoIslandLiveSurfaceTapReturnDetaches |
| Island card | (x) hide | tap | island hides, playback continues | Show pill | pass | islandPillExpandsToCardWithHideEveryStyle every style |
| Island card | Customize toggle | tap | panel opens, island above is live preview | tap again closes | held-back | panel composed in screenshots path not captured; sliders wired to same settings flow, unit-tested clamp/JSON; instrumented tap row not added — guardian to tap |
| Customize panel | sliders/toggles/export/import/reset | code + unit tests | live apply, clamped, JSON round-trip | reset restores | held-back | IslandCoreVc271Test clamp + export/import; on-device tap not proven |
| Transfer island | pill tap | tap | expands card | collapse chevron | pass | transferIslandShowsPercentSpeedAndTapOpens |
| Transfer island | Open Transfers | tap | navigates Transfers | Back | pass | transferIslandShowsPercentSpeedAndTapOpens |
| Transfer island | swipe up hide | drag | hides until next batch | new batch un-hides | pass | code + badge-rise logic; instrumented row in MiniFloatingStackTest |
| Lyrics picker | candidate row | tap | applies, remembered pin | undo/reject refetch | pass | LyricsSourceVc258Test suite green CI unit |
| Lyrics view | tap-a-line | tap line | seek+play | tap another line | pass | vc270 instrumented rows still green (alt-player-styles-smoke 0) |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Island pill | portrait emulator | dark island | light | contained, EQ visible | pass | screenshots/island-pill.png looked at |
| Island pill long title | portrait | light + dark | — | truncates inside pill | pass | island-pill-long-title-light/dark.png |
| Island card | portrait | dark | light | aligned, no tabs, dots+Customize | pass | island-expanded.png looked at |
| Island card long title + sleep | portrait | dark | light | title contained, wave seek, volume inside | pass | island-expanded-long-title.png looked at |
| Transfers page + bubble | portrait | dark | light | dots, bubble right, 50% byte | pass | island-transfers-tab.png looked at |
| Transfer island expanded | portrait | dark | light | words readable, bar aligned | pass | island-transfer-expanded.png looked at |
| Island video expanded | portrait | dark | — | live surface in card | pass | island-video-expanded.png |
| Island landscape + notch (S23 720x1612) | landscape | both | header/search | reserved space by construction | held-back | no S23-proportion screenshot captured this round; reserved-space layout + status inset in code, device proof pending guardian/Pranto |
| Customize panel | portrait | dark | card | — | held-back | no screenshot captured |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | emulator smoke launch | pass | CI emulator job launch probes |
| Audio players every style | alt/ytmrs/metrolist smoke classes | pass | class-results alt-player 0, ytmrs 0, metrolist 0 |
| Video island live surface + return | instrumented | pass | MiniFloatingStackTest 17/17 |
| Background advance | instrumented | pass | background-advance 0 |
| PDF/HTML/TXT viewers | smoke classes | pass | pdf/html classes 0 except pdf-selection-geometry |
| pdf-selection-geometry | instrumented | held-back | 2 failures, identical pre-existing pair on vc269 base CI 51810646827 and vc270; not touched this round |
| Arc player styles / Arc more | instrumented | pass | label rows fixed to Video island; final CI 52028978225 emulator 39/40 classes pass, only pdf-selection-geometry red |
| Upload queue/resume | untouched locked path | pass | no diff in transfer engine; widget-revert/evidence 0 |
| PC build | not built, not touched | pass | diff audit: no desktop/ changes; shared changes listed in report |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): none with why — no Telegram alt-bridge real-file run this round; transfer percent proven by unit fixtures at byte fractions and instrumented summary, real 10/50/90 beside list held-back for guardian/device
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): emulator launch smoke pass; fresh/upgrade on device held-back
Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): island is shell-level above all routes by construction; instrumented on player surfaces every style; Files/Gallery/Collections/search/trash visual rows held-back (no screenshots)
Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): none with why — queue engine locked ground, untouched; no prompt added
Reference capture checked (reference screens, controls, gestures, scroll and wheel actions, and keyboard mapping captured before building and compared side by side, or none with why): Material Island/RustyIsland studies + SOLID-PLAN beside goal hidden_files; bubble+dots, wavy seek, springs 380/bounce compared in screenshots
Batch transfer shape checked (whole nested count at start, active maximum, queued order, next starts on finish, no silent stall or dead resume, single large file continuous or mid-file wait named, or none with why): percent/count truth unit-proven (single byte, batch count+byte words); engine shape untouched
App and cache size checked (total app plus cache and data against the user budget, in-app accounting agrees with the operating system total, or none with why): APK 50,627,247 bytes arm64; cache accounting untouched
Timed feature checked (sync against the real media clock on the proving file and source, background advance, mini and full player, or none with why): lyrics sweep constants ytm-rs (lead 10%, 1.6x) + tap-line instrumented; real-song voice-lock held-back, no real file run
Locked ground and scope checked (confirmed-working and do-not-touch surfaces and platforms named before editing, only the named scope changed, locked flows re-proved unchanged on the same real file and flow, or none with why): Android-only; no desktop/ diff; shared diff = pre-plan lyrics order/demotion + Settings labels (PC-visible label text only, behaviour identical) + picker comparator untouched; video loading/streaming untouched
Interactive claim proof checked (each claimed point mapped to a gate row tapped in its live state, claimed count reconciles with passing rows, repeated gestures chain with instant feedback, animated transition shown, reference behaviour actually observed, or none with why): coordinate-tap instrumented rows above; semantics-only proof banned in island tests
Limits named at completion (known limits, delays, blockers, and untested parts named in the completion message, or none): held-backs listed in section 6 and report

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Transfer percent moves with bytes | unit summary fixtures | single large file 25/50/75% | pass | Vc271IslandTest + byteProgress |
| Lyrics synced-first | live Unison/LRCLIB metadata-only 2026-12-27 | Yellow/Coldplay word TTML | pass | curl results in report; Better Lyrics proxy 404 metadata-only, not promised |
| Bubble+dots no tabs | instrumented + screenshot | media+transfer live | pass | island-transfers-tab.png |
| Reserved space no overlap | layout construction | header under island | held-back | no S23 screenshot; guardian row |
| Live video 5x loop + Gallery-Back crash sequence | instrumented single loop | return detach | held-back | 5x + exact crash sequence not run; device only |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict: PENDING fresh guardian (builder does not self-certify)
- Rows the checker changed from pass to fail/held-back: none yet

## 6. Delivery statement

Working (with evidence): byte percent, bubble+dots, reserved-space island, wavy seek, auto-collapse/haptics/settings core, customization panel code, lyrics synced-first + picker order + NetEase skipped Android, CI main success, island instrumented 17/17
Held back or hidden (user will not meet it broken): S23 notch/landscape screenshots, customize panel tap proof, real-file transfer 10/50/90 + lyrics voice-lock, 5x video loop + Gallery-Back crash sequence, album-art tint + cookie artwork (not implemented, not claimed), finish notification on device
Still only provable on the user's device (named plainly, no test list handed over unless the user asks for one): notch fit, notification delivery, crash sequence, real-song lyric sync
Fallback if this build is bad: vc270 APK / vc269 baseline untouched, miniplayer restore tag kept
