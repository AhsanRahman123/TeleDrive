# Delivery gate vc284 — visible fast-upload engagement

Build: vc284 visible fast-upload engagement, branch round/vc284-20261231, CI head 18ce09518 (schema v27 commit 7ffe4d52c after CI, no code change), on vc283 head 2facc00c7
Version / version code: 1.5.0-vc284 / 284
Artifact file + hash: Pranto.Drive-vc284.APK, 53093705 bytes, sha256 fd2c8c105fa3c22d90475123cfa8405216a1546c97b2fa9957de54f607332390, CI 52989048548 Android job success head 18ce09518, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 same as vc283 verified apksigner, aapt2 versionCode 284 versionName 1.5.0-vc284 package com.drdisagree.teledrive.preview2, packaged libfastupload.so sha256 2ae5a411efb0a99c1025bfafbf1de22e066e9e7e6d0f3cac7e22b128bd02934c identical to committed jniLibs, nativeCheckPassword symbol present
Known-good fallback kept untouched: vc283 and vc282 builds untouched, in-app TDLib upload path unchanged as fallback, toggle off or proxy on returns every upload to Normal
Builder: Builder vc284 subagent (depth 2)
Independent checker (must not be the builder): NOT DONE by builder — depth-2 subagent cannot spawn a checker child; parent must spawn fresh guardian on head 7ffe4d52c before Pranto installs, builder self-review found and fixed eager-enable engine replacement risk in b9d7f7a45

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Settings Advanced Android | Fast upload toggle off to on | Code path plus source test, no device tap | Eager second-login setup starts at once, state row shows Setting up then Ready or named failure | Toggle off, state refresh, uploads Normal fast-off | held-back | Vc284FastUploadSourceTest settingsStateEagerEnableAndPasswordPrompt pass in CI 52989048548, device tap owed |
| Settings Advanced Android | Second login state row tap | Code path plus source test | Not set up or Failed tap retries setup, NeedsPassword tap opens password dialog, Enabling tap does nothing | Cancel dialog leaves prompt state | held-back | SettingsSectionScreen state row plus dialog in diff, device tap owed |
| Settings Advanced Android | 2FA password dialog Confirm | Native SRP check code plus Rust compile | Wrong password keeps prompt with Wrong password note, right password binds Ready, password never stored or logged | Cancel keeps parked session | held-back | nativeCheckPassword symbol in packaged so, cargo test 8 of 8, device 2FA run owed |
| Settings Advanced Android | Fast upload lanes slider 1 2 4 8 | Existing slider unchanged | Snaps to proof set, marker shows chosen lanes | Slider back to 1 | pass | FastUploadProofTest lanes snap pass in CI desktopTest |
| Settings Advanced desktop | Fast upload rows | Capability flag false on desktop | Rows hidden, no dead control | n/a desktop unchanged | pass | supportsFastUploadProof Android-only, controller local null on desktop |
| Upload large file fast ready | Row island notification marker | Route event plus persisted uploadRoute code | Fast upload with lane count on row, island, notification in every phase | Mid-flow fallback flips marker to Normal with plain reason | held-back | Vc284FastUploadSourceTest routeMarkerPersistedAndShownEverywhere pass, phone marker sighting owed |
| Upload large file proxy or encryption on | Split decision marker | splitNormalReason unit tests | Normal upload proxy is on or encryption is on, never silent 4-part split | Proxy or encryption off, next upload re-decides | pass | FastUploadProofTest split decision names its blocker pass |
| Upload already-split retry | Split decision marker | splitNormalReason unit test | Normal upload this file was already split into parts | Fresh pick of same file can fast-lane | pass | already-split case in split decision test |
| Upload small or internal | Normal marker | Executor initial route code | Normal upload small file or fast off named on row | Large file re-decides | held-back | initialRoute in TransferExecutor, device sighting owed |
| QR setup during Reconnecting | Confirm retry machine | QrEnableMachine unit test | One false confirm retries fresh token, rotated token re-confirms, only 5 failed confirms give up named | Deadline 120 s named timeout failure | pass | qr machine retries confirm and reconfirms rotation test pass |
| Proxy on | Upload attempt and Settings row | blockReason plus state row code | Blocked proxy is on in Settings, Normal proxy marker on row, never bypass | Proxy off re-enables setup | pass | FastUploadProofTest proxy hard-disables pass |
| Account switch | Upload attempt mismatched binding | Existing vc283 code plus state Failed | Raw session wiped, state names another account, Normal marker | Set up again binds new account | held-back | vc283 mismatch tests pass, device switch owed |
| Logout | App logout | Existing dual logout plus state reset | Raw logout checked, wipe, state NotEnabled | Login again, setup fresh only on enable | held-back | disableAndLogout state reset in diff, device check owed |
| Pause cancel resume | Cancel during setup or lanes | Cancellation rethrow code plus native cancel hook unchanged | Cancel during QR confirm cancels instead of wipe-fallback, resume re-decides marker at preparation | Resume rewrites initial route | held-back | CancellationException rethrow in ensureEnabled, device check owed |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Settings Advanced fast upload rows | Portrait phone | Existing app themes | Long state subtitle text | Existing SettingsSwitchRow SettingsClickRow SettingsSliderRow components reused, no new surface | held-back | No device screenshot yet, owed on phone |
| Settings Advanced state row | Landscape phone | Existing app themes | Failed reason long text | Existing row component wraps subtitle | held-back | No device screenshot yet, owed on phone |
| 2FA password dialog | Portrait phone keyboard open | Existing app themes | Password field | Standard AlertDialog plus OutlinedTextField, password masked | held-back | No device screenshot yet, owed on phone |
| Transfer row marker | Portrait phone | Existing app themes | Long file name plus rate line | Marker appended to existing rate line, no new element to overlap | held-back | No device screenshot yet, owed on phone |
| Island marker | Portrait phone | Existing island | Stage label plus route | Appended to existing stage label text | held-back | No device screenshot yet, owed on phone |
| Notification marker | Collapsed and expanded | System | Title plus route | Appended to existing title text | held-back | No device screenshot yet, owed on phone |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc283 fast-upload source guards | Android unit tests CI 52989048548 | pass | Vc283FastUploadSourceTest pass after version assertion update |
| vc277 vc278 upload source guards | Android unit tests CI 52989048548 | pass | testDebugUnitTest success, failure-details step skipped |
| Shared desktop tests incl FastUploadProofTest | CI desktopTest step | pass | Android job success, desktop failure-details skipped |
| Room upgrade v10 to current | ReleaseUpgradeMigrationTest with MIGRATION_26_27 | pass | desktopTest success in CI 52989048548 |
| Rust engine tests | cargo test local | pass | 8 of 8 including claimed_part_requeues_on_lane_panic_drop |
| Protected vc277 wins island sorting videos lyrics colour picker | Diff scope check | pass | No island dot drag Next Previous, sorting, scroll, homepage Videos, lyrics, colour picker files in vc284 diff; island change is stage-label text only |
| Failing check before, same check after | check_vc284.py 14 wiring checks | pass | 0 of 14 on vc283 code, 14 of 14 after, hidden_files vc284-upload check_vc284.py |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): none yet, phone decisive test owed, same 128 MB file lanes 4 then 8 against notch with marker proving Fast
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): none, no device install by builder order; DB v26 to v27 migration covered by ReleaseUpgradeMigrationTest in CI
Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): marker on row island notification, Settings state Android-only desktop hidden, split and whole-file and small and internal routes named, reverse paths in control table
Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): 2FA prompt parks only second-login setup, uploads fall back Normal needs-password and never block; parked flag persisted in session store across restart; queue behaviour unchanged
Reference capture checked (reference screens, controls, gestures, scroll and wheel actions, and keyboard mapping captured before building and compared side by side, every user recording current and earlier searched with timestamps cited, nothing named missing or not shown without that search, or none with why): audit A-engagement-audit.md from Pranto vc283 videos is the reference; freeze pattern and invisible engagement are the faults fixed, no new reference app
Batch transfer shape checked (whole nested count at start, active maximum, queued order, next starts on finish, no silent stall or dead resume, single large file continuous or mid-file wait named, or none with why): one fast upload at a time unchanged, setup stage named per QR attempt so stall watchdog sees life, 120 s setup deadline under 180 s watchdog
App and cache size checked (total app plus cache and data against the user budget, in-app accounting agrees with the operating system total, or none with why): arm64 APK 53093705 bytes, libfastupload.so 2383096 bytes packaged identical sha to committed source
Timed feature checked (sync against the real media clock on the proving file and source, background advance, mini and full player, or none with why): none, no timed feature in this round
Locked ground and scope checked (confirmed-working and do-not-touch surfaces and platforms named before editing, only the named scope changed, locked flows re-proved unchanged on the same real file and flow, or none with why): island dot drag Next Previous notification tap, sorting scroll place memory, homepage Videos, lyrics, colour picker, TDLib fallback, honest speed, no rectangular tap box, light animation all untouched; diff is fast-upload engagement, marker surfaces, DB column, settings rows
Interactive claim proof checked (each claimed point mapped to a gate row tapped in its live state, claimed count reconciles with passing rows, repeated gestures chain with instant feedback, animated transition shown, reference behaviour actually observed, or none with why): claims mapped to control rows, live taps held-back pending phone, unit and source tests named per row
Pressed-state and gesture proof checked (pressed pill, card, and row screenshots with feedback following the corner radius and no rectangular box, sliders own drag inside swipeable surfaces with numeric value shown, expanded state survives content change, no auto-close while interacting, title and cover taps neither dead nor crashing, desktop half and full window forms with minimize, maximize, and close, real per-element colour picker where colour customisation is claimed, or none with why): none yet, existing row slider dialog components reused, pressed-state screenshot owed on phone
Phase, mode, and visible-window proof checked (mode stated plainly as collecting, fixing, proving, or waiting for the user verdict with no build or fix started against a wait or collecting order, every visible window announced with what to see and do in order and opened only when the user says go with no other window or console beside it, every fault of the phase fixed and proved on the assistant side first and retested by the user on the exact fault before the next phase, standard behaviours of the app kind listed from the reference and proved, proof-box UI not copied into the final product, cloud-only files proved as cloud files, stopped work restarted at once with checkpoints and the user device released promptly, or none with why): proving phase on Pranto explicit go 2026-12-31 20:49, no phone install by builder, Pranto marker plus speed verdict decides
Cloud viewing and transfer truth checked (uncached cloud file with bytes fetched before first view and time to first view, seek and next and previous without full download, archive opened like a compressed folder, agreed document exception only with instant preview and progress and cancel, preview navigation without crash, type-only queues, percent and speed and time remaining from acknowledged bytes including stall gaps, stall log against the user's known line speed, no network or provider blame without same-file comparison, voice recordings transcribed in full, or none with why): speed and percent code untouched, marker adds engine truth beside existing acked-byte progress, decisive phone run compares marker lanes against notch
Long work and fresh window proof checked (two watchers beside builder and coordinator verifying process, log, and file times, stopped authorised work restarted at once without duplicate, checkpoints landed in the user chat on every stage, stall, failure, overrun, popup, and estimate change, stale workers stopped, builder and checker agreed the frozen stopping point with solid proof before compiling on the user's device and the user told before that compile, fresh new window smoked across every core section with no warm state, proof findings checked maximised, scrolled, and on both panes, controls the assistant cannot operate marked untested instead of dead, bulk file rules scoped to the named folders and kinds with exact destination preview and companion files together, roomy workspace with no window inside a window, reference studied on the platform being fixed, separate reference install with its own shortcut and no installer that removes the current app, or none with why): builder checkpoints to parent at every stage, no compile on Pranto PC or phone, device controls marked held-back not dead, independent guardian still owed from parent
Limits named at completion (known limits, delays, blockers, and untested parts named in the completion message, or none): engagement now visible but lane speed itself unproven until phone run, 2FA prompt unproven on a real 2FA account, encrypted large files still Normal by design now named, arm64 only native library, no thumbnail on raw send unchanged, independent guardian not run by builder

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Route label names Fast lanes and Normal reason | Unit fixtures all audit codes | Raw code never leaks into label | pass | route label names fast lanes and normal reason test |
| Split decision names blocker | Unit fixtures already-split encryption proxy fast-off | Encryption plus proxy order named once | pass | split decision names its blocker test |
| QR retry and rotation re-confirm | QrEnableMachine fixtures | False confirm, rotated token, attempts exhausted | pass | qr machine retries confirm and reconfirms rotation test |
| Marker persisted and shown row island notification | Source wiring test | DB v27 column plus migration | pass | Vc284FastUploadSourceTest routeMarkerPersistedAndShownEverywhere |
| Settings eager enable state password | Source wiring test | Toggle-on race waits for pref write | pass | settingsStateEagerEnableAndPasswordPrompt plus eager wait in manager |
| Native 2FA check packaged | Packaged so symbol table | Wrong password code PASSWORD_HASH_INVALID named | pass | llvm-nm nativeCheckPassword in APK so, sha identical to committed |
| Eager enable cannot kill running upload | Code guard b9d7f7a45 | Ready re-tap no-op, engine not replaced | held-back | Guard in ensureEnabled, device concurrent run owed |
| Lane speed beats Normal stall | No account run yet | Same 128 MB lanes 4 then 8 vs notch, marker Fast | held-back | Phone decisive test in delivery statement |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: NOT RUN — builder is depth-2 and cannot spawn a checker child; parent must spawn fresh guardian on head 7ffe4d52c and re-try marker, eager enable, QR retry, 2FA park, migration rows before Pranto installs
- Rows the checker changed from pass to fail/held-back: none yet, checker owed; builder self-review moved eager-enable concurrency to held-back and fixed engine replacement risk

## 6. Delivery statement

Working (with evidence): CI 52989048548 Android job success head 18ce09518 unit tests desktop tests APK assembly signer verify, Rust 8 of 8, failing check 0 of 14 before and 14 of 14 after, APK 53093705 bytes sha256 fd2c8c105fa3c22d90475123cfa8405216a1546c97b2fa9957de54f607332390 signer same as vc283, marker state QR-retry 2FA code plus tests in diff
Held back or hidden (user will not meet it broken): fast upload default off, desktop rows hidden, small and internal uploads Normal named, proxy and encryption Normal named, 2FA setup parks to prompt instead of wipe-loop
Still only provable on the user's device (named plainly, no test list handed over unless the user asks for one): enable Fast upload in Settings Advanced and watch second login state reach Ready or named reason, then same 128 MB file lanes 4 then 8, marker must show Fast upload with lane count on row and island while notch speed is compared; if marker shows Normal, its plain reason is the answer
Fallback if this build is bad: vc283 and vc282 untouched, toggle off or proxy on returns every upload to the existing TDLib path, raw session wipe on mismatch revoke logout
