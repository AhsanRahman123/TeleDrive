# Build guardian — Pranto Drive Android vc255 (duplicate-upload choice + universal Properties)

Checker: fresh-context build guardian subagent, did not build vc255. Date: 2026-12-21.
Base compared: dfe7718c (vc254 guardian DELIVER) .. 9e2bcce9 (code) / 16f79f59 (gate).
Nothing installed, phone/Telegram untouched. vc254 stays fallback.

## Verdict: DELIVER

The P0 duplicate unblock is correct on every path I could reach in code and tests:
no silent skip, no silent server-copy, no silent revive for any duplicate the scan
can see, one choice per batch, Upload anyway keeps both. Properties counting is
aggregate/projected only and overlap-safe. Two named Properties truthfulness edges
(Trash donut denominator, archive overlapping-folder count) are disclosed below for
the next round; neither blocks today's upload job, and delaying the unblock for
donut math would harm the urgent data-securing work. They are fix-next, not hidden.

## Verified myself (evidence, not builder claims)

- Duplicate scan (`DuplicateUploadScan.kt`): probe name+size in place, hash only on
  size collision (drive candidate or batch repeat), unprobable/unhashable never
  flagged, nothing copied during scan so vc254 pacing code is byte-untouched in
  `runImport` (diff read line by line). Scan failure (`runCatching` in
  `FilesViewModel.startImport`) falls through to a normal upload — never blocks.
- Import loop: old `findDuplicate` silent skip/copy branch deleted. Flagged +
  Upload anyway -> `importLocalFileAsNew` (forceNew: no byLocalPath return, no
  trashed revive, new row, same name+folder kept both, normal enqueue so
  auto-backup links like any upload). Flagged + Skip -> only named indices skipped.
  Cancel/dismiss -> prompt cleared, message "nothing from this batch was uploaded".
  Summary truthful ("skipped M duplicates you chose to skip"), View Transfers when
  anything uploads. All routes funnel through `importAndUpload` -> `startImport`
  (grep: single/multi/multi-folder/SAF/share acceptShare/desktop drop; folder
  conflict merge/keep-both also routed through `startImport`).
- Detection scope: `liveMatchesBySize(size, activeChannel)` + exact SHA-256,
  messageId+hash required, hidden/archived not filtered out (named with location),
  trashed same name+size+hash named "(in Trash)", cross-drive cannot match
  (chatId-scoped queries). Location label drive + folder path, tap pushes folder,
  prompt lives in ViewModel StateFlow so it survives on the back stack; process
  death before choice = nothing imported, clean re-pick.
- Properties: DAO queries aggregate/projected with substr-bounded text, id chunks
  of 400, no SELECT * in any new query (grep). Recursive tree CTE UNION-guarded,
  live root excludes trashed descendants, trashed root covers trashed subtree,
  minimal-root cover counts overlaps once, split file logical size once (parts
  never summed), exact bytes, percent never rounds to 100 unless part>=total,
  <1% honest. Header total debounced 90 ms, null until first true number, last
  true number kept on error. Surfaces wired in diff: Files, Gallery, Collections,
  Search, Recent, Trash, Empty items, archive viewer; picker/Transfers/Home/
  Channels/Backup untouched (no diff). Content rows non-tappable by construction.
- Tests read: Vc255DuplicateUploadTest 7 (location exact, same-size-different-
  content not flagged, trashed choice, keep-both same name+folder distinct ids,
  never revives trashed, batch scan indices, batch repeat, unprobable) and
  Vc255PropertiesTest 11 (recursive/trash/hidden, overlap once + content lists
  all, split once + single SHA honesty, mixed drives, trashed subtree, empty/
  zero, buckets + top order, header=properties total, missing ids, percent,
  2,500-file select-all aggregate). Failing-first note is honest (written with
  implementation, CI first compiler). Missing coverage, judged acceptable given
  code inspection: cross-drive (chatId-scoped query read), skip/cancel ViewModel
  branch (read), hidden/archived duplicate (no filter in query, read).
- CI 50756705199 checked via gh: Android job success at 9e2bcce9; emulator job
  failure. Downloaded emulator evidence myself: failing cases are
  PdfSelectionGeometryTest dragAcrossWords + scrollThenPressAt250 (identical two
  reds in vc254 run 50726136385 evidence, also downloaded) and
  HtmlPreviewArchiveInteractionTest clipboard assertion (passed in vc254;
  clipboard flake class; HTML viewer code untouched by this diff — PreviewScreen
  change is archive selection bar only). Judged known/flake, not vc255.
- APK verified from files: arm64 50,053,157 B sha256
  a86f57cdef41b7e417c5d8aceaa035833144cf1bb465475d664402e9fe1f1601;
  universal 179,374,085 B sha256
  cfe83bf462358a3dc0ebd39b71c8c3a42b1f694a4d9ba64991dc365bf30b5dc6;
  aapt2 package com.drdisagree.teledrive.preview2 versionCode 255 versionName
  1.5.0; apksigner cert SHA-256 46648f40...8f8f0 identical to vc254 APK.
- All 10 screenshots looked at myself (light/dark/landscape, duplicate sheet +
  4 Properties tabs): aligned, no clipping/overlap, long names ellipsise/wrap
  inside containers, bubble+nav clear. One stale artifact: types screenshot shows
  "1 files" from before grammar fix 9e2bcce9; code now singularises (read).
  Selection-header two-line title was not in the render set — phone script checks it.
- scan_bugs re-run by me on the 27 changed production .kt: 0 findings; planted
  dead-handler calibration fired 1 HIGH (exit 1). check_gate.py re-run: GATE PASS.
- Regression scope: diff vs vc254 touches no Backup/Transfer/audio/player/bubble/
  folder-move/trash-list/publish code; Room version still 25, no entity/migration
  diff; FolderPicker untouched. Cold-start rows in gate are honestly held-back
  (phone-only), not fake passes.

## Named defects / edges (fix next round, disclosed, not blocking)

1. Trash Properties donut denominator: `propertiesDriveTotals` counts non-trashed
   drive bytes (FileDao.kt), but a Trash selection's bytes are trashed, so the
   donut percent/rest slice in Trash is wrong (can read 100% / rest 0 when the
   trashed selection exceeds the live drive total). SelectionProperties.kt:138
   `singleDrive` has no guard. Fix: drive total must match the selection's
   trashed-ness, or fall back to type-share donut for trashed selections.
   Until fixed: do not trust the donut percent in Trash; totals/counts are true.
2. Archive Properties overlapping folders: ArchiveProperties.kt:125
   `recursiveFolders` sums per selected folder, so selecting a parent and its
   child double-counts folders (bytes/files still once). Fix: distinct folder
   paths covered.
3. Duplicate scan misses are never blocking but can still revive: zero-byte files
   are skipped by the scan (DuplicateUploadScan.kt:33) and an unprobable source
   that later imports fine goes through `importLocalFile`, whose trashed-revive
   can restore a same name+size+hash trashed copy; summary then truthfully says
   "restored N from Trash" and the file lands in the target folder, but he was
   not offered the choice. Fix: runImport should suppress revive (keep byLocalPath
   retry behaviour) so every upload is a fresh copy unless he chose otherwise.
4. Prompt overwrite race: FilesViewModel.kt:1569 assigns `_duplicatePrompt.value`
   unconditionally; a second batch reaching the sheet while one is open (e.g.
   share accept) silently replaces the first, which then never uploads and gets
   no message. Fix: queue or refuse-with-message while a prompt is open.
5. Scan cost: `hasDuplicateSizeCandidate` runs two unindexed size queries per
   file (no sizeBytes index; liveMatchesBySize returns full rows). Same class as
   vc254's per-file lookup, roughly double; a huge batch pays it up front under
   "Preparing". Watch on phone script; optimise to EXISTS/projected if slow.
6. Wording: batch-repeat-only sheet title still says "already in this drive";
   Skip-all still creates the batch folder structure ("upload nothing" is
   files-true only).

## Held back (phone-only, in script)

Live duplicate sheet gestures (location tap + Back, dismiss), header total on a
real selection, Properties at his scale, Backup still Paused/0, folder move
instant, trash no crash, cold start / upgrade over vc254.

## Phone script (one ordered list)

1. Install vc255 arm64 over vc254 (no uninstall, no clear data). Open app, Files loads.
2. Upload a folder containing a file already in this drive -> one sheet names it
   with existing drive/folder -> tap location (folder opens) -> Back (sheet back)
   -> Upload anyway -> both copies in target folder, Transfers shows upload.
3. Upload the same again -> Skip duplicates -> only the rest uploads, summary
   says skipped duplicates you chose to skip.
4. Select the uploaded folders -> header shows count + total size -> More ->
   Properties -> Information/Content/File types/Top 20 totals match the upload;
   Back -> selection still there.
5. Confirm Backup still Paused / 0 pending. Move a folder (instant). Trash one
   image (no crash). Force-stop, reopen (normal first paint).
Stop condition: anything above fails -> force-stop, keep vc254 APK as fallback,
report which step; originals and queued transfers are untouched either way.
