# Build guardian — Pranto Drive vc254

Verdict: **SEND BACK** (fix in round, re-check, then deliver; vc253 stays his app meanwhile)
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
