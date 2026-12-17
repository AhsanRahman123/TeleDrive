# Delivery gate — TeleDrive Android vc243 (2026-12-17)

Build: vc243 on feat/android-vc243-20261217 base 329dafbd (vc242): storage measuring/error state (never 0 B as fact), fast precomputed-root classification with skip-unreadable walks, one-time cache-limit migration stored 1024 to 256 MB with plain slider note and enforcement on startup/READY/periodic worker, Downloaded & streamed pile honest clear result, breakdown rows sum exactly, backup-channel another-admin hardening with Check backups reachable independent of the summary, arm64 primary + universal fallback; code commit 51c15b17 plus this gate commit
Version / version code: 1.5.0 / 243
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc243.apk (arm64 primary) sha256 5b49067ce015c93f06fee7bc79a5c9a560f1a0d3b365d6d5c5d2082fb2dec0ea size 49872861; Pranto.Drive-1.5.0-combined-vc243-universal.apk sha256 a8404bf9fa728ee80a506e995b0f3e9f202593329059a68bd6359210bc66601f size 179193789; both package com.drdisagree.teledrive.preview2 versionCode 243 versionName 1.5.0 signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc242 (local aapt2 badging + apksigner verify on copied files); arm64 lib/ arm64-v8a only (14 libs), universal all four ABIs (14 each); CI run 50074207698 artifacts TeleDrive-Android-Preview-2-Arm64 + TeleDrive-Android-Preview-2-Optimized downloaded and hash-verified at ~/workspace/your_files/Pranto_Drive_Merged/
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc242.apk (arm64) sha256 d564563ae96566167638bac3458c90ab7d0f62f64cc77e3bd93f7d20d83a69ed size 50085853 versionCode 242, and vc241 universal sha256 13a58ee68e8ea37f3a5e39f6c17c85fdbc0f13c1e9b11e688a2c59e59b2b3067 size 179783533; vc235 never sent
Builder: vc243 builder (storage slices, this branch)
Independent checker (must not be the builder): PENDING independent checker subagent, fresh context, built nothing in vc243

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved here; phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. Diagnosis: vc242-storage-zero-diagnosis (summary rendered initial zeros with no loading/error; classify re-canonicalised file + roots per file, ~67k realpath chains on 5,588 files; walkTopDown no onFail; stored 1024 limit beat 256 default; tdlib/files 266.6 MB Protected in Explorer by design, belongs in Downloaded pile via clearDownloadedFiles). Added 2026-12-17: screenshot breakdown "Nothing measured yet", Check backups unreachable behind summary — Check backups now lives in its own card outside the summary-gated section and works while measuring/error.
Think-like-Pranto walk: open Free up space and see "Measuring storage…" with a spinner, never 0 B; numbers land in about a second or two; if measuring fails, plain error + Retry, and a refresh keeps the last real numbers on screen instead of blanking them; Check backups is right there under the summary card even while it is still measuring; the Downloaded pile shows the real 266 MB-class number and Clear says what actually freed (or plainly that transfers kept it); the cache limit slider already shows 256 MB with a plain note saying it was set from the stored 1 GB once and his raise will stay; breakdown rows add up to App & account data exactly; backup list shows members and admins, Cancel leaves everything untouched.
Bug hunt: scan_bugs.py on 24 changed .kt files: 0 findings, 0 high; planted dead-handler calibration exit 1, 1 high, scratch removed. Local compile of all main + unit-test sources succeeded (offline Gradle, JDK 21/25); planted Vc243StorageTest 9/9 green run directly with JUnitCore (Gradle test executor NPEs in this VM, pre-existing environment fault; CI testDebugUnitTest is the executor of record). 5,588-file fixture summary: 527 ms local, classify calls 302 (remainder entries + directories only, no per-cache-file classify, no canonical storm).

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| S-01 Free up space first open | Measuring card | Open page with summary delayed | Spinner + "Measuring storage…" + skeleton bars, no 0 B anywhere, piles and Clear all hidden until numbers land | Numbers land, card replaced by totals + piles | held-back | Vc243StorageTest summary-display cases; phone row |
| S-02 Free up space error | Retry button | Summary throws on first measure | Plain error card + Retry, no 0 B, Check backups still works | Retry re-measures, numbers land | held-back | cacheSummaryDisplay ERROR case; phone row |
| S-03 Free up space refresh | Refresh icon | Tap refresh with numbers on screen | Last good numbers stay, "Measuring storage… showing the last measured numbers" line | New numbers replace old; error keeps old + Retry line | held-back | NUMBERS keep-last cases; phone row |
| S-04 Backup channels card | Check backups while measuring | Tap before summary lands | Check runs, spinner beside button, list or plain none-found message | Cancel in dialog leaves everything untouched | held-back | Vc243StorageTest checkBackupsEnabled measuring/error cases; phone row |
| S-05 Backup channels card | Check backups after summary error | Tap with error card showing | Same as S-04, independent of summary state | Retry summary separately | held-back | checkBackupsEnabled error case; phone row |
| S-06 Backup confirm | Leave / Cancel | List shows title + members + admins; Cancel first | Cancel/dismiss changes nothing; Leave only listed channels, freed bytes or honest may-shrink-later | Other admin re-adds account; channels/files continue | held-back | BackupChannelsTest + Vc243StorageTest another-admin cases; phone row |
| S-07 Downloaded pile | Clear | Confirm clear of 266 MB-class tdlib/files pile | Pile drops to near 0, message freed bytes, summary + Manage cache + Explorer agree | Files download again only when opened | held-back | Vc243StorageTest pile shows/clears fixture; phone row |
| S-08 Downloaded pile transfers running | Clear | Confirm while transfer unfinished | Plain kept message with reason, never claimed cleared | Clear again after transfers finish | held-back | clearUntrackedCache skippedReason code path; phone row |
| S-09 Breakdown | Show/Hide breakdown | Toggle both ways | Rows expand/collapse, rows sum exactly to App & account data | Toggle reverses | held-back | 5,588 fixture exact-sum assertions; phone row |
| S-10 Breakdown rows | Other/Code Clear, Compact, Local Open | Tap each | Clearable rows clear + refresh keep-last, Compact honest, Open goes to Copies, Telegram row has no delete | Back returns; cache regrows bounded | held-back | vc242 paths unchanged except refresh; phone row |
| S-11 Cache limit slider | Slider + migration note | Open Settings Storage after update | Slider shows 256 MB, plain note stored 1 GB set to 256 once, Got it dismisses | Raise slider, choice stays, never re-clamped; enforcement runs on change | held-back | Vc243StorageTest migration cases; phone row |
| S-12 Manage cache rows | Manage cache / thumbnail rows | Open Settings before first measure | "Measuring storage…" subtitle, never 0 B | Measured size replaces it; agrees with Free up space after clear | held-back | CacheStats.measured default false test; phone row |
| S-13 Piles checklist | Tick piles + Clear selected | Tick Downloaded + others, clear | Sticky bar counts/bytes from landed summary only, clear reports per pile | Untick reverses; Select all/none | held-back | Piles gated on summary != null; phone row |
| S-14 First/last/empty/long-name | Empty cache, long names | Open with empty piles | Real measured 0 piles only after measuring finishes, labels wrap not clip | Normal data returns | held-back | Phone row |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| S-15 Measuring card | portrait + landscape | light + dark + glass | storage list | Spinner, stage words, skeleton bars inside card, no overlap with backup card below | held-back | phone shots owed |
| S-16 Error card + Retry | portrait + landscape | light + dark | storage list | Error text wraps, Retry reachable, backup card below untouched | held-back | phone shots owed |
| S-17 Numbers + measuring line | portrait | light + dark | storage list | Small spinner + line inside card, totals not pushed over neighbours | held-back | phone shot owed |
| S-18 Backup channels card | portrait + landscape | light + dark + glass | storage list | Title, text, button + checking spinner aligned, no overlap summary/piles | held-back | phone shots owed |
| S-19 Breakdown rows | portrait + landscape | light + dark | storage list | Rows wrap not clip, sizes/actions aligned, sheet scrolls, no Check backups button inside Telegram row | held-back | phone shots owed |
| S-20 Slider migration note | portrait + landscape | light + dark | settings list | Note text + Got it side by side, no clip at long text | held-back | phone shots owed |
| S-21 Filmstrip viewer | portrait + landscape | light + dark | bright/dark photo | vc242 PASS layout untouched by this round, strip/bar/slider no overlap | held-back | vc242 emulator shots; phone confirm row |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Filmstrip image viewer vc242 PASS | Open image, tap far thumb, drag strip, chrome hide | held-back | No viewer code in diff; CI image-filmstrip leg; phone row |
| vc241 numbering/transfers/sleep/local-archive/floating | Unit + emulator legs | held-back | CI run 50074207698 Android job success, emulator 33/34 pdf-selection-geometry pre-existing red; phone row |
| Arc/mini/floating/bubble players | Emulator legs | held-back | CI run 50074207698 emulator 33/34 pdf-selection-geometry pre-existing red; phone row |
| Trash and restore | Trash then restore | held-back | CI legs + phone row |
| Storage piles headline | Piles + breakdown + app itself = total | held-back | Exact-sum fixture tests; phone row |
| Active transfer safety | Clear downloaded/other/compact while transfer runs | held-back | Guards + skippedReason; phone row |
| Dexter streaming session | Play stream, maintenance runs | held-back | Recent-use protection unchanged; phone row |
| Backup import | Import older settings backup | held-back | Missing migration keys read defaults, clamp on read; phone row |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Measuring never zero-as-fact | Pure display state machine | delayed, error, retry, refresh-keep-last | held-back | Vc243StorageTest 9/9 local JUnitCore |
| Check backups independent of summary | Enabled-state pure function + card outside summary gate | measuring, error, both | held-back | Vc243StorageTest checkBackups cases |
| Fast classification | 5,588-file fixture, tdlib/files subdirs 4700/4701/4698 | 527 ms local, classify 302 calls, no canonical per file | held-back | Fixture test print; in-app timing log on phone |
| Skip unreadable | Locked dir + broken symlink planted | summary still returns, readable bytes counted | held-back | Vc243StorageTest unreadable case |
| Migration 1024 to 256 once | Pure migration function | clamp, second run no-op, raise-after stays, under-256 flag only | held-back | Vc243StorageTest migration case |
| Enforcement bounds Telegram pile | Plan with his numbers 321 total, 267 Telegram, 256 limit | bound 222, total lands at limit | held-back | Vc243StorageTest enforcement case |
| Downloaded pile shows + clears | tdlib/files fixture 2,341 B in 3 subdirs | pile bytes exact, after clear 0, database remainder unchanged 500 | held-back | Vc243StorageTest pile case; real 266 MB phone row |
| Breakdown sum exact | 5,588 fixture + directory bytes | rows sum to appDataBytes, entries sum exact | held-back | Fixture assertions |
| Backup another-admin | Eligibility guards | sole-admin + subscriber refused, 2 admins allowed | held-back | Vc243StorageTest + BackupChannelsTest |
| APK arm64 primary | CI artifact run 50074207698 | arm64-v8a only, signer 46648f40 identical vc242, package preview2, versionCode 243 | pass | Local aapt2/apksigner/zip verify, sha256 5b49067c, 49872861 bytes |
| APK universal fallback | CI artifact run 50074207698 | four ABIs, same signer/package/versionCode 243 | pass | Local verify, sha256 a8404bf9, 179193789 bytes |
| Scanner can fail | Planted dead onClick scratch | scan_bugs exit 1, 1 high, removed | pass | Builder calibration run 2026-12-17 |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: PENDING — independent checker to fill, builder leaves this blank
- Rows the checker changed from pass to fail/held-back: PENDING independent checker

## 6. Delivery statement

Working (with evidence): local compile of all main + unit-test sources; planted Vc243StorageTest 9/9 (measuring/error/keep-last, Check backups independence, string-prefix classify, 5,588-file fixture 527 ms exact sums, unreadable skip, migration once, pile clear, enforcement bound, another-admin); scan_bugs 0 findings with planted calibration red; CI run 50074207698 Android job success (unit tests incl Vc243StorageTest, debug, universal optimized, arm64 optimized, package/signer/arm64 verify), emulator legs 33/34, only pdf-selection-geometry pre-existing red disclosed, image-filmstrip leg green. Everything phone-only held-back until checker + phone verdict
Held back or hidden (user will not meet it broken): piles and Clear all hidden until a summary lands; Telegram database has no clear/delete; backup leave confirm-only, freed bytes measured honestly, database file shrink timing not promised (no TDLib vacuum); pdf-selection-geometry pre-existing emulator red disclosed if it appears; PC parity: shared migration/slider/note/Check backups card apply on desktop, Android startup/worker enforcement has no PC worker equivalent (slider enforce-now existing)
Still only provable on the user's device, in one short ordered test list: 1 Free up space opens on Measuring, numbers land fast, no 0 B; 2 Check backups tap while measuring, Cancel first, list shows members+admins; 3 breakdown rows add up, Downloaded pile shows real number; 4 clear Downloaded, freed message, Manage cache + Explorer agree; 5 Settings slider 256 MB + note, Got it; 6 Leave backups only if list is right, read freed message + App info total; 7 filmstrip + vc241 regressions spot check
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc242.apk sha256 d564563a kept untouched, same package/signer; vc243 universal beside arm64 primary; vc235 never sent

## 7. Total projection under 600 MB — arithmetic from his numbers (honest)

His vc242 numbers: Android total 1.19 GB, base.apk 47.8 MB (arm64 saving realised), Manage cache 373.0 MB including thumbnails 52.0 (non-thumbnail 321), Telegram downloaded cache clearable 266.6 MB (tdlib/files 4700:127.1 + 4701:75.1 + 4698:31.9 + rest), local-copy mp4 45.6 MB, teledrive.db 7.3 MB, Explorer 1.1 GB / 5,588 files.

Step 1, clear Downloaded pile: 1190 − 266.6 = 923.4 MB. Clearing thumbnails too: 923.4 − 52.0 = 871.4 MB.
Step 2, backup forget must therefore shrink the Telegram database file by at least 323.4 MB (or 271.4 MB if thumbnails also cleared) to land under 600 MB. That is the deciding number and it is not measured yet, because the vc242 summary never landed.
Estimate of what is available to shrink: app & account data ≈ 1190 − 47.8 (app itself) − 373.0 (cache) − ~64 (compiled code, vc242 audit figure) ≈ 705 MB. Minus local copies 45.6 and Drive index 7.3 leaves ≈ 652 MB for Telegram database + other cache + code cache + settings/external. If other/code/settings take 50–100 MB, the Telegram database is roughly 550–600 MB. Twelve backup channels mirror four drives, so backup message history is about 3 copies against 1 main copy per drive — roughly three quarters of message-history bytes. If history dominates the database, forgettable history is on the order of 410–450 MB, which would put the projection at 923.4 − ~430 ≈ 490 MB, under 600.
Honest limits: DeleteChatHistory (local-only, revoke=false) + LeaveChat forgets the history, but TDLib 1.8.56 has no database-vacuum function, so the file may not shrink at once — freed pages are reused first and the measured freed figure in the app says what actually happened. If the file shrinks by only half the estimate (~215 MB), total lands near 708 MB, above 600, and the remaining levers are his own cache/offline deletion and time for pages to be reused. Cache regrowth is now bounded: non-thumbnail cache at the migrated 256 MB limit (enforced on startup, on TDLib READY, daily worker, and slider change), thumbnails 192 MB cap, other cache 32 MB, code cache cleared past 64 MB — so the total cannot silently regrow the way it did from 1.04 to 1.19 GB. No number in this section is claimed as measured on his phone.
