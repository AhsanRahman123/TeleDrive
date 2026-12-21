# Build guardian — Pranto Drive vc254

Verdict: **DELIVER** (re-check after fix round; first verdict SEND BACK below, kept for record)
Guardian: fresh context, did not build vc254. Code HEAD checked: 0d6b38b7, gate commit f14cd9bd.
Nothing installed, phone/Telegram untouched.

## Why send back — exact defects

### 1. Working-copy pacing can wait forever on copies that will never clear (critical path)
`ui/.../FilesViewModel.kt:1713-1743` `awaitWorkingCopyRoom` counts **every** file in
`local-copies` (`copiesBytes`, line 1722) against the 192 MB cap (line 1940), not just
copies waiting for upload. Retained copies (Available Offline pins are respected by
cleanup, `TransferExecutor.releaseLocalCopy`; old/downloaded local copies; copies of
paused/failed transfers) never clear. If they total >192 MB, every import — including a
single-file upload, a vc253 win — loops forever: `overCap` stays true, `copiesBytes != 0`
so the NO_SPACE/READY escape at line 1728 never fires, one snackbar shows, nothing queues,
only Cancel all breaks it. On his nearly full phone with existing local copies this is the
exact upload he needs today stalling silently.
Required fix: pace only on copies actually waiting for upload (or baseline the pre-existing
copies bytes at import start and cap growth above baseline), plus a no-progress escape
(timeout/skip-with-reason) so the loop can never wait forever. Add a test: pre-existing
>192 MB retained copies + small import proceeds; waiting copies over cap still pace.

### 2. Keep-both rename can merge two batch folders silently (collision class)
`FilesViewModel.kt:1530`: `taken` is seeded only from existing drive folder names, not
from the batch's own top names. Case: drive already has `Alpha`; batch picks `Alpha` from
two parents, planned as `Alpha` + `Alpha (2)`; clash dialog renames `Alpha -> Alpha (2)`
because `Alpha (2)` is not in `taken`; Keep both then merges both batch folders into
`Alpha (2)` — the silent merge vc254 exists to prevent.
Required fix: seed `taken` with all batch top names (lowercase) before generating renames.
Add a test for existing-Alpha + two batch Alphas + Keep both -> three distinct folders.

### 3. Gate corrections (with the fix round)
- No explicit rows for rotation / process-death mid-selection and mid-upload (design text
  + cold-start line only), and no select-all-then-untick-one row. Add rows, held-back where
  phone-only.
- Visual-matrix queue rows carry copy-pasted picker evidence text; correct them.
- Re-run CI on the fixed HEAD, refill gate with new APK hashes, re-run check_gate.py.

## Checks that passed (evidence, independently verified)

1. Gate: read fully; re-ran `check_gate.py delivery-gate-vc254.md` myself -> GATE PASS.
   vc253 five wins each have their own regression row; thousands/empty/overlap/cancel/
   collision/low-storage/long-name rows present (rotation/process-death gap above).
2. Diff 8c45a74a..0d6b38b7: 13 files, picker/import/planning + versionCode + CI test
   filters only. Folder-move, trash/list projection, publish quarantine, backup code
   untouched. No DB schema change (Room version 25 unchanged, no entity/DAO files in
   diff). No delete of originals: cleanup stays inside managed roots; discard only
   managed copies. Working-copy cleanup intact.
3. Code read: counting walk iterative + canonical visited set (deep/symlink safe),
   cancellation checked per dir/file, stale-token guard on preview, zero-byte/unreadable
   counted separately and shown; overlap dedupe via minimal roots + per-file reference;
   in-batch same-name rename Alpha/Alpha (2) correct incl. literal "Alpha (2)" cases;
   cancel generation checked per source and inside pacing wait; selection survives
   navigation/root switch (only cleared when not multi mode), rotation via
   configChanges + remember state. Defects 1-2 above are the exceptions.
4. APKs from files: arm64 49,987,621 B sha256
   c02b66385a15f384508325a78f108a2af5e2b0f8268bb9cf57c37db3dc7cfcdd; universal
   179,308,549 B sha256 36122ad68584117235befadc65dae5fad99da04072a7908f11247f66f475e5b6.
   aapt: package com.drdisagree.teledrive.preview2, versionCode 254, versionName 1.5.0.
   apksigner SHA-256 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0,
   identical to vc253 APK checked the same way. ABIs: arm64-only / universal
   arm64+armeabi-v7a+x86+x86_64. All builder claims exact.
5. CI 50723456211: headSha 0d6b38b7ededd3d385c2012d62c7b623ec5c2aaf = code HEAD;
   Android job completed/success; emulator job still in_progress (instrumented tests)
   at guardian check -> held-back, not a pass. MultiFolderImportTest has 7 tests in diff
   and is wired into CI filters with vc250-vc253 regression tests.
6. Screenshots looked at (all 6): picker portrait/landscape light/dark aligned,
   checkboxes/Open/count/preview/buttons clear, long name ellipsizes in portrait;
   queue rows aligned, long filename fits, Pause/Cancel/Retry reachable. Fixture bubble
   overlaps the Upload button edge in the renders; real picker is a full-screen Dialog
   (usePlatformDefaultWidth=false, Surface fillMaxSize, system-bars insets) above the
   bubble/nav, so Upload is reachable on device — claim accepted, fixture is not proof.
7. scan_bugs re-run on 8 changed production .kt: 0 findings; planted dead-handler file
   fired 1 high (calibration valid).

## Held-backs confirmed
SAF single-tree only; batch controls are global Transfers controls; process-death
not-yet-imported files need re-pick (dedupe protects); grid view no Open while ticked;
live behaviours phone-only; emulator pending; no red failing-first CI. All named plainly
in the gate; none is a reason to send back by itself.

## Phone script (after fix round passes re-check)
Install over vc253 (no uninstall/clear data) -> Files -> Upload folder -> tick 2-3
folders incl. one empty -> check preview count -> Upload -> Transfers progress,
pause/resume once -> folders/structure/empty folder present -> Backup still Paused/0 ->
move a folder (instant, Saving changes small) -> trash one image (no crash).
Stop and report if: import waits with no queue movement, count never finishes,
anything crashes, Backup leaves Paused/0.

## Re-check 2026-12-21 ~11:20 Dhaka — fresh guardian, did not build vc254

Code HEAD 1f664ee5, gate commit 8306b549, branch feat/android-vc254-multi-folder-upload-20261221.
Nothing installed, phone/Telegram untouched, Pranto not messaged. vc253 stays fallback.

Both send-back defects truly fixed, judged from the diff (169454a9..1f664ee5, 3 files):
1. Pacing: pure `workingCopyDecision` caps growth above the batch-start baseline
   (`managedCopiesBytes()` at runImport start). Retained >192 MB + small import:
   growth 0 -> READY when it fits with 16 MB min reserve, else truthful NO_SPACE.
   Single large file: growth 0, proceeds when it fits. Waiting growth over cap:
   WAIT while copies shrink (progress resets the timer); 120 s no-progress escape
   -> READY if fits else NO_SPACE. The wait is always bounded; Cancel all still
   breaks it via the generation check. Residual, accepted: if baseline copies
   clear mid-batch, growth room rises by that amount — still bounded by the
   usable-space reserve check on every file.
2. Keep-both: `planKeepBothRenames` seeds taken with existing + batch top names
   (lowercase, updated per rename). Drive Alpha + batch Alpha/Alpha (2) -> Alpha (3);
   case variants and a literal batch "Alpha (2)" also land on Alpha (3). Batch tops
   come from the planned sources, so renamed tops are included.
3. Gate corrections present: rotation, process-death mid-selection/mid-upload and
   select-all-then-untick rows (held-back, phone-only); queue visual rows corrected.

Evidence re-verified from files, not claims:
- APK arm64 50,200,613 B sha256 1bf95536804230d2fbe1d863348fcab00827c6e8f69dbf47b6f093e671645b45;
  universal 179,931,141 B sha256 4f5220bfa09319410a1c4da5dcfb37d426aff64474efc1c7ff85e91a464c3a32.
  aapt: com.drdisagree.teledrive.preview2, versionCode 254, versionName 1.5.0.
  apksigner SHA-256 46648f40...f8f0 identical to vc253 checked the same way.
  ABIs arm64-only / universal 4-ABI. Hashes/sizes equal the gate exactly.
- check_gate.py re-run by guardian: GATE PASS (before and after checker rows filled).
- CI 50726136385 headSha 1f664ee5: Android job success (unit + desktop tests incl.
  MultiFolderImportTest 11 tests with the 4 new guardian-fix tests, vc250-vc253
  regression rows, renders, APK + signer). Emulator job finished after the gate
  refill: launch/share probes success; instrumented class-results 33/34 green,
  sole red pdf-selection-geometry — known pre-existing (red in vc253 run
  50720097263 too, where pdf-switch-integrity was also red; it is green here).
  No new emulator failure from vc254.
- vc253 wins: diff 8c45a74a..1f664ee5 touches picker/import/planning, versionCode,
  CI filters, renders only — folder-move, trash/list projection, publish
  quarantine, backup code untouched; no DB schema change. Regression tests rerun
  green in CI. Live large upload stays phone-only held-back.
- Screenshots: all 6 looked at (picker portrait/landscape light/dark, queue
  portrait light/dark): checkboxes/Open/count/preview/buttons aligned, long name
  ellipsizes in portrait, queue overall/per-file/failed+Retry/Pause/Cancel clear,
  no clipping. Fixture bubble overlaps the Upload button edge; real picker is a
  full-screen dialog (usePlatformDefaultWidth=false, fillMaxSize) above bubble/nav.
- scan_bugs on 9 changed production .kt: 0 findings; planted dead-handler fired
  1 high (calibration valid).

Held-backs (named, none blocks delivery): live large/multi-folder upload at scale
on his phone; live cancel/pause/rotation/process-death/SAF/grid-navigate gestures;
low-storage live proof at 1.05 GB free; SAF single-tree; batch controls are global
Transfers controls; process-death not-yet-imported files need re-pick (dedupe
protects); zero-byte files skipped with preview count; pdf-selection-geometry
instrumented red pre-existing; no separate red failing-first CI this round.

Phone script: install vc254 arm64 over vc253 (no uninstall, no clear data) ->
Files -> Upload folder -> tick 2-3 folders incl. one empty -> check preview
count/size -> Upload N folders -> Transfers: progress moving, Pause all once,
Resume -> folders/structure/empty folder present in drive -> Backup still
Paused/0 -> move a folder (instant, Saving changes small) -> trash one image
(no crash). Stop, force-stop (safe) and report if: import waits with no queue
movement over ~2 minutes, count never finishes, crash, Backup leaves Paused/0,
storage dropping fast, anything disappears or merges that should not.
