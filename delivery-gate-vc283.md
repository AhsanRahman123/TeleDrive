# Delivery gate vc283 — MTProto fast-upload proof

Build: vc283 MTProto fast-upload proof, branch round/vc283-20261231, head 32072db22 (guardian fixes 61a266389 + Watcher2 HIGH fixes 6e7c96ada + guardian D1-D3 fix-then-deliver 32072db22)
Version / version code: 1.5.0-vc283 / 283
Artifact file + hash: Pranto.Drive-vc283.APK, 53241177 bytes, sha256 ff699de9c29690202142d2a55e096090e38038149422877901d54e9f2785fbf4, CI 52963443210 Android job success head 32072db22, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 same as vc282 verified apksigner+aapt2 versionCode 283 versionName 1.5.0-vc283 package com.drdisagree.teledrive.preview2
Known-good fallback kept untouched: vc282 e30eab60f plus in-app TDLib upload path unchanged as fallback
Builder: Builder A (vc283 subagent)
Independent checker (must not be the builder): Build guardian (8 defects, then D1-D3 fix-then-deliver) + Watcher2 HOLD (HIGH1-5), all fixed in-round before APK; checker re-verdict on D1-D3 commit 32072db22 owed

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Settings Advanced Android | Fast upload toggle off to on | Code path plus source test, no device tap | Second login created lazily on first large upload, subtitle names Pranto Drive Upload | Toggle off rechecked inside upload mutex, falls back | held-back | Vc283FastUploadSourceTest guardianDefectsWiring pass, device tap still owed |
| Settings Advanced Android | Fast upload lanes slider 1 2 4 8 | sanitizeLanes unit tests | Snaps to proof set, fresh value re-read inside mutex | Slider back to 1 | pass | FastUploadProofTest lanes snap pass |
| Settings Advanced desktop | Fast upload rows | Capability flag false on desktop | Rows hidden, no dead control | n/a desktop unchanged | pass | supportsFastUploadProof Android-only override in diff |
| Upload large file | Fast lane start | Native engine plus manager code, no account run | Media-only lanes, acked progress, raw sendMedia, TDLib reconcile raw id shl 20 verified | Pre-send failure falls back to TDLib | held-back | parseDone and reconcileMatches unit tests pass, phone ABAB owed |
| Upload small or internal | Normal upload | Eligibility gate code | TDLib path unchanged | n/a | pass | MIN_FAST_BYTES gate plus Vc277/Vc278 source tests pass |
| Proxy on | Upload attempt | blockReason unit test | Hard-disable, never bypass proxy | Proxy off re-enables | pass | FastUploadProofTest proxy hard-disables pass |
| Account switch | Upload attempt with mismatched binding | blockReason order unit test | Mismatch outranks disabled and proxy, raw session wiped immediately | Switch back re-enables fresh | pass | guardian mismatch outranks disabled and proxy pass |
| Logout | App logout | Checked raw logout retry code | auth.logOut checked 3 attempts, wipe regardless, honest log | Login again creates fresh only on enable | held-back | guardianDefectsWiring LOGOUT_ATTEMPTS assert pass, device check owed |
| Telegram Devices | Revoke Pranto Drive Upload | Revoked-state code path | Wipe plus TDLib fallback, re-enable fresh | Re-enable QR | held-back | corrupt/revoked wipe code plus source test, device check owed |
| Pause cancel resume | Cancel during lanes | Native cancel hook code | Cancel reaches lanes, resume identity stable across staging mtime drift | Resume reuses bitmap only on exact identity | held-back | chooseIdentity and staging-drift unit tests pass, device check owed |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Settings Advanced fast upload rows | Portrait phone | Existing app themes | Long subtitle text | Existing SettingsSwitchRow and SettingsSliderRow components reused, no new surface | held-back | No device screenshot yet, owed on phone |
| Settings Advanced lanes slider | Landscape phone | Existing app themes | Lane labels 1 2 4 8 | Existing slider component, pressed feedback follows element shape | held-back | No device screenshot yet, owed on phone |
| Upload progress island | Portrait phone | Existing island | Acked progress and flood wait | Existing progress events reused | held-back | No device screenshot yet, owed on phone |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc277 upload source guards | Android unit tests | pass | Vc277UploadSourceTest pass in combined run |
| vc278 upload proof guards | Android unit tests | pass | Vc278UploadProofSourceTest pass in combined run |
| vc280 upload queue | Desktop tests earlier round | pass | Vc280UploadQueueTest plus SplitReuploadCancelTest BUILD SUCCESSFUL |
| Split upload evidence | Per-site GAP parity source test | pass | everyUploadGapSiteHasParityFields 3 sites pass |
| UploadLiveProgress timing | Desktop test on vc283 and vc282 baseline | held-back | 2 timing failures reproduce identically on vc282 e30eab60f in this VM, pre-existing flake |
| Protected vc277 wins island sorting videos | Diff scope check | pass | No island sorting player download files in vc283 diff |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): none yet, phone ABAB with file at least 256 MiB owed, kill bars 8-lane median under 2x raw-1 or under 4 MB/s
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): none, no device install by builder order
Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): Settings rows Android-only by capability, desktop hidden, upload routing non-internal large files only, reverse paths in control table
Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): one fast upload at a time under mutex, prefs rechecked inside mutex, cancel hook to native lanes, resume identity tests pass, device queue check owed
Reference capture checked (reference screens, controls, gestures, scroll and wheel actions, and keyboard mapping captured before building and compared side by side, every user recording current and earlier searched with timestamps cited, nothing named missing or not shown without that search, or none with why): none, proof beside existing engine, PC original speed 10.4 to 11.3 MB/s is the reference standard from Pranto recordings
Batch transfer shape checked (whole nested count at start, active maximum, queued order, next starts on finish, no silent stall or dead resume, single large file continuous or mid-file wait named, or none with why): parts queue at manager boundary, lanes 1 2 4 8 inside one file, flood wait over 180 s fails pre-send to TDLib fallback, lane connect 30 s and part 60 s timeouts
App and cache size checked (total app plus cache and data against the user budget, in-app accounting agrees with the operating system total, or none with why): arm64 APK 53241177 bytes, libfastupload.so 2317240 bytes packaged sha256 64d16ca26a2c0c822ec9f02394ae8da3583490d0403ad8b2a00c6975a1c85966 extracted from the APK and identical to committed jniLibs source; correction: previous gate claimed packaged 1995656 bytes sha256 f2daf7adb961158b7d80a26f1458e26fd99bc08dd41619fd4944fa5d8d26fd08, that was the jniLibs source file, actual packaged .so in that APK was 1995640 bytes sha256 b5418c10ec25ad90a7f0eef5540f50fdb695441a3665e49eef59a124dc7dac51
Timed feature checked (sync against the real media clock on the proving file and source, background advance, mini and full player, or none with why): none, no timed feature in this round
Locked ground and scope checked (confirmed-working and do-not-touch surfaces and platforms named before editing, only the named scope changed, locked flows re-proved unchanged on the same real file and flow, or none with why): island sorting scroll place memory homepage Videos players download untouched, TDLib upload path untouched as fallback, vc277 vc278 source tests pass
Interactive claim proof checked (each claimed point mapped to a gate row tapped in its live state, claimed count reconciles with passing rows, repeated gestures chain with instant feedback, animated transition shown, reference behaviour actually observed, or none with why): claims mapped to control rows, live taps held-back pending phone, unit and source tests named per row
Pressed-state and gesture proof checked (pressed pill, card, and row screenshots with feedback following the corner radius and no rectangular box, sliders own drag inside swipeable surfaces with numeric value shown, expanded state survives content change, no auto-close while interacting, title and cover taps neither dead nor crashing, desktop half and full window forms with minimize, maximize, and close, real per-element colour picker where colour customisation is claimed, or none with why): none yet, existing row and slider components reused, pressed-state screenshot owed on phone
Phase, mode, and visible-window proof checked (mode stated plainly as collecting, fixing, proving, or waiting for the user verdict with no build or fix started against a wait or collecting order, every visible window announced with what to see and do in order and opened only when the user says go with no other window or console beside it, every fault of the phase fixed and proved on the assistant side first and retested by the user on the exact fault before the next phase, standard behaviours of the app kind listed from the reference and proved, proof-box UI not copied into the final product, cloud-only files proved as cloud files, stopped work restarted at once with checkpoints and the user device released promptly, or none with why): proving phase, guardian 8 defects fixed in-round, no phone install by builder, Pranto ABAB verdict decides
Cloud viewing and transfer truth checked (uncached cloud file with bytes fetched before first view and time to first view, seek and next and previous without full download, archive opened like a compressed folder, agreed document exception only with instant preview and progress and cancel, preview navigation without crash, type-only queues, percent and speed and time remaining from acknowledged bytes including stall gaps, stall log against the user's known line speed, no network or provider blame without same-file comparison, voice recordings transcribed in full, or none with why): progress counts server-acknowledged bytes only, FAST_UPLOAD done log carries dc media endpoint acked elapsed lanes flood waits, ABAB same file same account sustained median owed
Long work and fresh window proof checked (two watchers beside builder and coordinator verifying process, log, and file times, stopped authorised work restarted at once without duplicate, checkpoints landed in the user chat on every stage, stall, failure, overrun, popup, and estimate change, stale workers stopped, builder and checker agreed the frozen stopping point with solid proof before compiling on the user's device and the user told before that compile, fresh new window smoked across every core section with no warm state, proof findings checked maximised, scrolled, and on both panes, controls the assistant cannot operate marked untested instead of dead, bulk file rules scoped to the named folders and kinds with exact destination preview and companion files together, roomy workspace with no window inside a window, reference studied on the platform being fixed, separate reference install with its own shortcut and no installer that removes the current app, or none with why): watcher gate rows and guardian defects incorporated, device controls marked held-back not dead, no compile on Pranto PC or phone
Limits named at completion (known limits, delays, blockers, and untested parts named in the completion message, or none): no thumbnail on raw send, 2FA password path falls back, arm64 only native library, encrypted large files keep split TDLib path, speed unproven until phone ABAB, desktop archive queue timing test failure pre-existing unrelated

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Reconcile lands exact message | Unit fixture raw id 99 | Unshifted neighbour wrong size rejected | pass | guardian reconcile raw id shifts and verifies |
| DONE outcome parses endpoint | Unit fixture endpoint with port colon | Pipe separator, colon form rejected | pass | guardian DONE pipe separator keeps endpoint colon |
| Resume identity stable and safe | Unit fixtures staging mtime drift and mismatch | Fresh random id on mismatch | pass | guardian fresh random id on identity mismatch |
| Account binding kills raw session | Unit fixtures disabled plus proxy plus mismatch | Mismatch outranks both | pass | guardian mismatch outranks disabled and proxy |
| QR success binds exact account | Unit fixtures 0 null other exact | Only exact passes | pass | guardian qr success must equal current account |
| Split GAP evidence parity | Real TransferExecutor source, 3 sites | Every site fields asserted | pass | everyUploadGapSiteHasParityFields |
| Watcher2 HIGH1 main RPC bounded | Native source plus Rust tests | Dialogs config send logout token timeout, cancel before send | pass | MAIN_RPC_TIMEOUT SEND_MEDIA_TIMEOUT LOGOUT_TIMEOUT, watcher2HighDefectsWiring |
| Watcher2 HIGH2 dead session repairs | Manager ensureEnabled routing | Revoked unauthorized corrupt wipe re-enable | pass | session-unready routing, AuthState.Unauthorized |
| Watcher2 HIGH3 transient no wipe | Unit fixtures null account | ACCOUNT_UNKNOWN fallback, session kept | pass | watcher2 transient unknown test |
| Watcher2 HIGH4 split exclusion whole file | Unit caption fixtures plus executor | Split parts TDLib, whole plain file unsplit when enabled, queued waiting, elapsed lanes only | held-back | isSplitPart tests pass, but queued row held-back until proven on device (guardian D1: queued wait was stall-killed at 180 s, fixed in 32072db22, device proof still owed) |
| Watcher2 HIGH5 lane requeue | Native queue source | Claimed part requeued, fatal vs lane error split | pass | push_back index, lane_error |
| Guardian D1 queued wait not stall-killed | Executor test concurrency 2, queue 4 s vs stall 1.5 s (production shape queue over 180 s) | QueuedBehindFastUpload distinct reason, watchdog suspended while queued, re-arms on Connecting | pass | Vc273TransfersTest vc283 queued-behind test pass in CI 52963443210 Android unit tests, guardianD1D2D3Wiring source test pass |
| Guardian D2 wipe wins over in-flight persist | SessionGenerationGuard unit tests | Stale persistSession and saveResume after wipe/logout are no-ops, fresh generation writes | pass | SessionGenerationGuardTest 3 tests pass in CI 52963443210, disableAndLogout invalidates before retries, wipe bump+delete atomic |
| Guardian D3 panicking lane part requeues | Rust catch_unwind test plus lane source | ClaimedPart drop requeues unacked part exactly once, panic unwind not abort, join error named LANE_PANICKED if parts remain | pass | cargo test 8 of 8 local including claimed_part_requeues_on_lane_panic_drop, panic=unwind in Cargo.toml, no let _ = task.await |
| Lane speed beats TDLib stall | No account run yet | ABAB 256 MiB sustained median | held-back | Phone protocol and kill bars in delivery statement |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: guardian raised 8 defects then D1-D3 fix-then-deliver, builder fixed all in-round (D1 queued stall, D2 session generation, D3 lane panic requeue), checker re-verdict owed on commit 32072db22; HIGH4 queued row moved pass to held-back until device-proven
- Rows the checker changed from pass to fail/held-back: reconcile DONE separator random-id logout mismatch-order prefs-recheck SUCCESS-id GAP-parity gate-formality all moved to held-back until fixed, now fixed with tests

## 6. Delivery statement

Working (with evidence): Rust 8 of 8 local, CI 52963443210 Android job success head 32072db22 (unit tests including D1 queued-behind and D2 generation tests, plus debug optimized arm64 APKs, signer verified in CI and locally apksigner 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0), emulator smoke baseline failure recorded: CI 52963443210 smoke job failure with 49 of 50 classes pass, only pdf-selection-geometry exit 1 (PdfSelectionGeometryTest), same failure on vc282 baseline, pre-existing and unrelated to vc283 diff, held-back, build.yml run 52955784441 Android unit tests passed then packageDebug failed on its misnamed keystore secret (preview workflow is the signing route, same as vc282), desktop full suite AndroidArchiveQueueTest timing failure both OS in build.yml unrelated to vc283 diff held-back, versionCode 283, libfastupload packaged
Held back or hidden (user will not meet it broken): fast upload default off, desktop rows hidden, small and internal uploads stay TDLib, proxy on hard-disables, flood over 180 s falls back
Still only provable on the user's device (named plainly, no test list handed over unless the user asks for one): QR second-login enable, media endpoint on home DC, lane scaling ABAB 1 8 8 1 on at least 256 MiB, revoke and logout in Devices, settings screenshots
Fallback if this build is bad: vc282 untouched, toggle off or proxy on returns every upload to the existing TDLib path, raw session wipe on mismatch revoke logout
