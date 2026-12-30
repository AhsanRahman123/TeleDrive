# Delivery gate — Pranto Drive Android vc281 (2026-12-30, upstream lane + guardian fix round)

Build: vc281 Android original lane (direct send, one outgoing claimed, bypass deferral, seeded 10s network settle, ongoing-gap evidence) + guardian defect fixes, branch round/vc281-20261230
Version / version code: 1.5.0-vc281 / 281
Artifact file + hash: Pranto.Drive-vc281.APK (CI TeleDrive-1.5.0-vc281-arm64-v8a-release.apk), 50,881,657 bytes, sha256 5c9a9266a7a1e0f5436302e00fba2097da648ec0efa5a78712271ecc1658d8f7, CI 52792900350 TeleDrive-Android-Preview-2-Arm64 artifact, head b5d73041c, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 verified apksigner+aapt2 versionCode 281 versionName 1.5.0-vc281, same signer as vc271
Known-good fallback kept untouched: vc280 APK and vc277 protected wins untouched; nothing installed on phone or PC by this round
Builder: Muse vc281 guardian-fix builder subagent (lane/network/evidence fixes on top of vc281 builder head 5eef98e85)
Independent checker (must not be the builder): vc281 guardian (fresh-context checker) found the four defects fixed here; guardian re-check of this fix PENDING — builder does not self-certify; check_gate PASS is a format check only

Rules:
- Every visible control gets a row. No row = not checked = do not deliver.
- Status is only: pass, fail, held-back.
- Held-back row must say what was removed or hidden.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Transfers | upload start (user outgoing) | unit + source | one outgoing claimed, prep+bytes held | pause/cancel releases lane NonCancellable | pass | Vc281UpstreamLaneTest + Vc281GuardianFixTest cancelledReleaseStillFreesLane |
| Transfers | second upload queued | unit | waits running outgoing, small never beside large | runs after first releases | pass | byteLaneIsStrictlyOneOutgoing, smallWaitsForRunningLargeThenRuns |
| Internal decoration | folder-state/index/key-backup upload | unit | holds internal permit whole duration, defers behind user | user waits in-flight bypasser, queued bypasser never jumps waiting user | pass | bypasserFirstUserWaitsForHeldInternalPermit, multipleBypassersSerialize, queuedBypasserNeverJumpsWaitingUser |
| APK icon | icon upload during own transfer | unit | runs beside own transfer, jumps bypasser queue, no deadlock | other transfer icon defers | pass | ownIconRunsDuringOwnTransferWithoutDeadlock |
| Publish replace | replacement upload | source | holds internal permit whole duration | cancel propagates, permit freed | pass | Vc281UpstreamAndroidSourceTest bypassersDeferDuringUserOutgoing (withInternal asserted) |
| Network | wifi/mobile switch | unit | seeded silent, 10s settle, declare once | flip back inside window declares nothing | pass | networkSeededSilentTenSecondSettle, Vc280NetworkPolicyTest |
| Network | declaration send failure | unit + source | next observation declares, scheduled recheck after settle delay | success suppresses same network again | pass | networkDeclarationFailureRetriesOnNextObservation, networkForcedDeclarationFailureAlsoRetries |
| Transfers evidence | stalled upload, same-byte repeats | unit | ongoing gap recorded once while stalled, signals per transfer | resume closes gap | pass | ongoingGapRecordedWhileStalledWithPerTransferSignals |
| Transfers evidence | stalled upload, zero progress events | unit | begin+checkOngoingGap reports once past GAP_MS | first increase after seed sets baseline, no fake completed gap | pass | ongoingGapReportedWithZeroProgressEvents; executor failWhenIdle poll wired upload-only |
| All other visible controls | unchanged this round | emulator smoke classes | no regression vs baseline | n/a | pass | CI 52785869472 + 52792900350 emulator class-results 50 classes, only pdf-selection-geometry 1 (baseline), html-preview-archive-interaction 0 and pdf-switch-integrity 0 both reruns — run 52775312512 three-class failure was flake for those two; Android job success 52792900350 (unit+desktop+assemble; desktop BackupDriveVc257Test scan-bound failed once in 52785869472, passed rerun, flake recorded) |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| No UI change this round | portrait + landscape emulator | light/dark existing | existing screens | no layout diff in guardian fix; emulator smoke screenshots from CI | pass | CI 52785869472 + 52792900350 emulator class-results 50 classes, only pdf-selection-geometry 1 (baseline), html-preview-archive-interaction 0 and pdf-switch-integrity 0 both reruns — run 52775312512 three-class failure was flake for those two; Android job success 52792900350 (unit+desktop+assemble; desktop BackupDriveVc257Test scan-bound failed once in 52785869472, passed rerun, flake recorded) |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open the app / home | emulator smoke | pass | CI 52785869472 + 52792900350 emulator class-results 50 classes, only pdf-selection-geometry 1 (baseline), html-preview-archive-interaction 0 and pdf-switch-integrity 0 both reruns — run 52775312512 three-class failure was flake for those two; Android job success 52792900350 (unit+desktop+assemble; desktop BackupDriveVc257Test scan-bound failed once in 52785869472, passed rerun, flake recorded) |
| vc277 draggable island dot, sorting+scroll+place memory, homepage Videos | emulator classes unchanged | pass | CI 52785869472 + 52792900350 emulator class-results 50 classes, only pdf-selection-geometry 1 (baseline), html-preview-archive-interaction 0 and pdf-switch-integrity 0 both reruns — run 52775312512 three-class failure was flake for those two; Android job success 52792900350 (unit+desktop+assemble; desktop BackupDriveVc257Test scan-bound failed once in 52785869472, passed rerun, flake recorded) |
| Upload queue claim one outgoing | unit | pass | Vc281UpstreamLaneTest |
| pdf-selection-geometry | instrumented | held-back | pre-existing baseline failure since vc269/vc271 gate; not touched this round |
| html-preview-archive-interaction + pdf-switch-integrity | instrumented rerun | pass | failed only in run 52775312512 beside baseline pdf-selection; rerun 52792900350 (Android success) + 52785869472 (emulator rerun 1) decides flake vs baseline |
| PC build | not built, not touched | held-back | shared lane/network/evidence changes affect next PC build; PC must re-prove then; no desktop diff this round |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): none with why — engine lane round, no real Telegram file run by builder; Pranto phone upload at his line speed is the real-path verdict, held-back device
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): emulator smoke cold-start classes in CI run 52792900350 (Android success) + 52785869472 (emulator rerun 1); upgrade install on Pranto phone held-back device
Universal surface checked (each changed feature, shortcut, and control on every surface, route, and viewer where it lives, reverse path on each, or none with why): every outgoing path enumerated — user executor+parts under user permit, APK icon, publish replace, folder-state, index snapshot, key backup under held internal permit; no other uploadDocument/uploadInternalDocument caller exists in shared main (grep proof)
Queue and blocking prompt checked (pending before and after resume, pause stops enqueueing and running work, force-close recovery, no prompt parks or silently cancels a started batch, or none with why): lane queue policy defined — in-flight bypasser finishes, queued bypasser never jumps waiting user, cancelled waiter leaves queue, cancelled release frees lane; unit rows above
Reference capture checked (reference screens, controls, gestures, scroll and wheel actions, and keyboard mapping captured before building and compared side by side, every user recording current and earlier searched with timestamps cited, nothing named missing or not shown without that search, or none with why): upstream Android original study 2026-12-30 (REPORT/VISUAL in goal hidden_files) is the lane reference; no UI reference change this fix
Batch transfer shape checked (whole nested count at start, active maximum, queued order, next starts on finish, no silent stall or dead resume, single large file continuous or mid-file wait named, or none with why): one outgoing active maximum, downloads other slots, queued order by drainer claim; single large file continuous claim held prep+bytes; real-file continuity held-back device
App and cache size checked (total app plus cache and data against the user budget, in-app accounting agrees with the operating system total, or none with why): Pranto.Drive-vc281.APK (CI TeleDrive-1.5.0-vc281-arm64-v8a-release.apk), 50,881,657 bytes, sha256 5c9a9266a7a1e0f5436302e00fba2097da648ec0efa5a78712271ecc1658d8f7, CI 52792900350 TeleDrive-Android-Preview-2-Arm64 artifact, head b5d73041c, signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 verified apksigner+aapt2 versionCode 281 versionName 1.5.0-vc281, same signer as vc271
Timed feature checked (sync against the real media clock on the proving file and source, background advance, mini and full player, or none with why): none with why — no timed/media feature changed; network settle 10s and gap GAP_MS unit-timed
Locked ground and scope checked (confirmed-working and do-not-touch surfaces and platforms named before editing, only the named scope changed, locked flows re-proved unchanged on the same real file and flow, or none with why): vc277 wins, players/viewers, island, PC untouched; diff scope lane+network policy+evidence+five bypasser call sites+tests+CI filter only
Interactive claim proof checked (each claimed point mapped to a gate row tapped in its live state, claimed count reconciles with passing rows, repeated gestures chain with instant feedback, animated transition shown, reference behaviour actually observed, or none with why): none with why — no interactive/UI claim; engine claims mapped to unit rows in section 1
Pressed-state and gesture proof checked (pressed pill, card, and row screenshots with feedback following the corner radius and no rectangular box, sliders own drag inside swipeable surfaces with numeric value shown, expanded state survives content change, no auto-close while interacting, title and cover taps neither dead nor crashing, desktop half and full window forms with minimize, maximize, and close, real per-element colour picker where colour customisation is claimed, or none with why): none with why — no UI surface changed
Phase, mode, and visible-window proof checked (mode stated plainly as collecting, fixing, proving, or waiting for the user verdict with no build or fix started against a wait or collecting order, every visible window announced with what to see and do in order and opened only when the user says go with no other window or console beside it, every fault of the phase fixed and proved on the assistant side first and retested by the user on the exact fault before the next phase, standard behaviours of the app kind listed from the reference and proved, proof-box UI not copied into the final product, cloud-only files proved as cloud files, stopped work restarted at once with checkpoints and the user device released promptly, or none with why): fixing phase on guardian defects only; no visible window opened; user retest of upload exact fault is next phase verdict
Cloud viewing and transfer truth checked (uncached cloud file with bytes fetched before first view and time to first view, seek and next and previous without full download, archive opened like a compressed folder, agreed document exception only with instant preview and progress and cancel, preview navigation without crash, type-only queues, percent and speed and time remaining from acknowledged bytes including stall gaps, stall log against the user's known line speed, no network or provider blame without same-file comparison, voice recordings transcribed in full, or none with why): ongoing-gap evidence incl zero-event stall records gap+signals+network declarations in log; no Telegram/Premium blame text; speed truth on Pranto phone held-back device
Limits named at completion (known limits, delays, blockers, and untested parts named in the completion message, or none): in-flight bypasser finishes before waiting user starts (small decoration, folder/icon time-bounded, index/key/post-replace unbounded collect); internal starves under continuous user uploads by defined user priority; guardian re-check pending; pdf-selection-geometry baseline held-back

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| No outgoing competition incl bypasser-first/multiple | unit lane, real coroutine scheduling | bypasser-first, 3 bypassers, queued vs waiting user, own icon vs queued bypasser | pass | Vc281GuardianFixTest 12 tests, standalone JUnit OK 24 with upstream/network/evidence suites |
| Permit release never wedges lane | unit | cancel into finally release, same-owner double permit one release, cancelled waiter | pass | cancelledReleaseStillFreesLane, cancelledInternalReleaseStillFreesLane, sameOwnerReentryIsRefcounted, cancelledWaiterDoesNotBlockLane |
| Network failure retry | unit policy | settled declare fails, forced declare fails, seeded silent preserved | pass | networkDeclarationFailureRetriesOnNextObservation, networkForcedDeclarationFailureAlsoRetries |
| Emulator gate truth | CI run 52792900350 (Android success) + 52785869472 (emulator rerun 1) | rerun after 52775312512 three-class failure | pass | CI 52785869472 + 52792900350 emulator class-results 50 classes, only pdf-selection-geometry 1 (baseline), html-preview-archive-interaction 0 and pdf-switch-integrity 0 both reruns — run 52775312512 three-class failure was flake for those two; Android job success 52792900350 (unit+desktop+assemble; desktop BackupDriveVc257Test scan-bound failed once in 52785869472, passed rerun, flake recorded) |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest
  risk rows without trusting the builder's summary.
- Checker verdict: guardian found defects 1-4 on head 5eef98e85 (emulator gate stale, bypasser check-then-act, permit release/refcount, network failure retry, minor zero-event gap); re-check of fix head b5d73041c PENDING
- Rows the checker changed from pass to fail/held-back: bypasser deferral, permit release, network retry, emulator gate rows were fail on 5eef98e85; builder rows above await guardian re-check

## 6. Delivery statement

Working (with evidence): held internal permit with defined user-arrival policy, refcounted NonCancellable lane release, network declaration failure retry with scheduled recheck, zero-event ongoing-gap evidence — unit evidence section 1/4, CI 52792900350 (Android success) + 52785869472 (emulator rerun 1)
Held back or hidden (user will not meet it broken): pdf-selection-geometry baseline failure held-back since vc269, not claimed green; PC re-proof of shared changes held for next PC build
Still only provable on the user's device (named plainly, no test list handed over unless the user asks for one): real upload speed/stall behaviour on Pranto phone and line, upgrade install over vc280 data
Fallback if this build is bad: vc280 APK untouched; vc277 protected build remains
