# Delivery gate — TeleDrive Android vc244 (2026-12-18)

Build: vc244 on feat/android-vc244-20261218 base 1391fb53 (vc243): storage measuring/stale-number honesty on Storage/Free up space/Storage Explorer/Thumbnail manager/Downloaded files/stranded copies, cache-limit enforcement logging + WorkManager retry + honest over-limit card, preview fetch latest-wins gate + foreground priority 32 + 1s elapsed ticker, thumbnail priority lanes + single-flight + 15s deadline (timeout sets no 1h rest) + honest tile loading state, search category isolation (no stale query), long-press guards Search/Collection/Trash/Recent, Gallery Favorites empty copy, bug-hunt fixes (9 confirmed); code commits c8f42e3d + 61e5e4e0 + 734a5b69 plus gate commit
Version / version code: 1.5.0 / 244
Artifact file + hash: Pranto.Drive-1.5.0-combined-vc244.apk (arm64 primary) sha256 2ae3f2530b4bdfa08a8cf8ee7d84778ba46435f811bbc1ccbac430d506523b23 size 49889309; Pranto.Drive-1.5.0-combined-vc244-universal.apk sha256 8037823490a3c7c96bf711206eebc2664e201898961877446d3c030eb8725c97 size 179210237; both package com.drdisagree.teledrive.preview2 versionCode 244 versionName 1.5.0 signer 46648f405622ce2099aad5f7af2410a3ab8120f8915d6c59329a24bb8a78f8f0 identical to vc243 (local aapt2 badging + apksigner verify on copied files); arm64 lib/ arm64-v8a only (14 libs), universal all four ABIs (14 each); CI run 50200802363 Android job success, artifacts downloaded and hash-verified at ~/workspace/your_files/Pranto_Drive_Merged/; emulator legs 33/34 green, only pdf-selection-geometry pre-existing red
Known-good fallback kept untouched: Pranto.Drive-1.5.0-combined-vc243.apk (arm64) sha256 5b49067ce015c93f06fee7bc79a5c9a560f1a0d3b365d6d5c5d2082fb2dec0ea size 49872861 versionCode 243, and vc243 universal sha256 a8404bf9fa728ee80a506e995b0f3e9f202593329059a68bd6359210bc66601f size 179193789; vc235 never sent
Builder: vc244 coordinator + 3 slice builders (storage, preview/thumbnail, search/long-press) + bug-hunt fixer; diagnoses by 3 fresh read-only agents
Independent checker (must not be the builder): independent checker subagent 2026-12-18, fresh context, built nothing in vc244, re-tried riskiest rows adversarially (enforcement safety, preview gate, thumbnail timeout/lanes, category isolation, long-press guards, protected surfaces, APK aapt2+apksigner+sha256+ABI verify, scan_bugs re-run 0 findings on 49 changed .kt files)

Rules applied (Pranto 2026-12-16): universal behaviour matrix, design alignment absolute, find/fix bugs before handover, precedence order. Status only pass/fail/held-back. Held-back = not proved here; phone list names exactly what Pranto will meet, nothing claimed fixed until his phone verdict. Diagnosis: Florence ADB batch vc243 (memory 2026-12-18 lines 272/389/418). Root causes proven: stats measured once per SettingsViewModel labelled Currently forever + partial thumb-only writers; enforcement silent transfer-guard skip, rare triggers, no post-verify; Explorer/Thumbnail/Downloaded headers default zeros; thumbnail sub-rows DB aggregates above disk headline; preview gate serial FIFO, abandoned page ahead of current, priority 16 vs 32, 54s zero-byte corridor no ticker; thumbnail Semaphore(3) FIFO visible+background, long permit holds, no single-flight, silent 1h rest, loading==failed tile; category tiles AND restored persisted query; long-press double-actor race Search/Collection/Trash/Recent.
Think-like-Pranto walk: Storage numbers measuring or true and fresh every entry, never stale 16 KB as Currently; Explorer measuring or last scan rescanning, never 0 B fact; cache over 256 MB says so with Bring-to-limit/Clear and retries after transfers drain; swipe to image, that image fetches first top priority with elapsed moving; gallery visible tiles first, spinner loading, placeholder only failed; Archives tile shows archive list, plain Search still remembers txt; long-press Search/Collection/Trash/Recent selects like Files, tap deselects, Back exits.
Bug hunt: scan_bugs.py 44 changed .kt 0 findings + fixer 23 files 0 findings, planted dead-handler calibration exit 1; fresh hunter 9 candidates, skeptic confirmed all 9, fixer fixed all 9 (timeout-rest swallow, over-limit loading gate, enforcement finally, gate NonCancellable, timeout backoff, stats ordering, stale-scan gating, desktop retry honesty, tile badge/loaded reset); CI first run caught Koin graph fake missing StorageExplorerRepository, fixed both graph tests.
Held slices named: archive batch thumbnail demotion not implemented (invasive plumbing, half-plumbing would lie; foreground ties 32); Gallery covering-exclusion edge separate slice; search folders unselectable unchanged; stale thumbnail rows named not pruned.

## 1. Control inventory — tap/click every visible thing

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| T-01 Settings Storage | Manage cache / thumbnail rows | Enter Storage repeatedly | Re-measures entry, last numbers during refresh, partial labelled | Leave/return after download numbers move | held-back | Storage display tests; phone row |
| T-02 Free up space | Over-limit card | Counted cache over limit, settings loaded | Over-by + limit, thumbnails excluded, Bring + Clear actions | Under limit card gone; loading never shows card | held-back | CacheLimitTest + visibility test; phone row |
| T-03 Free up space | Bring cache to limit | Paused transfer present | Guard held logged, retry scheduled, honest state, no direct tdlib delete | Drain transfers retry under limit | held-back | Enforcement fake-client tests; phone row |
| T-04 Storage Explorer | Header + selection | Cold open, rescan | Measuring/last scan rescanning, never 0 B fact, selection gated while rescanning | Scan lands, selection works | held-back | Display + gating tests; phone row |
| T-05 Thumbnail manager | Headline + sub-rows | Stale DB rows planted | Measuring first, subtotal never above headline, stale named | Generate/clear refresh | held-back | Planted stale-row test; phone row |
| T-06 Downloaded files | Header + selection | Cold open | Measuring/last scan labelled, selection gated rescanning | Loaded true total | held-back | Display tests; phone row |
| T-07 Settings | Stranded copies row | First open | Counting until first count, never 0 fact | True count lands | held-back | Display tests; phone row |
| T-08 Image viewer | Swipe next image | A fetching swipe B | B first latest-wins, ticker moves, no queue wait | Swipe back parked/resume no Failed | held-back | PreviewFetchWatchdogTest 13 local; phone row |
| T-09 PDF/text/HTML viewer | Open cloud file | Fetch corridor | Priority 32, ticker, stage visible | Back cancels clean | held-back | PreviewContentResolverTest 8 local; phone row |
| T-10 Gallery | Visible tiles | Cold open | Visible first, spinner loading, placeholder failed, badge not covering spinner | Scroll background drains idle | held-back | ThumbnailGenerationGateTest local; phone row |
| T-11 Gallery Favorites | Empty state | Favourite folder only | No favorite media + starring-folder hint | Star photo outside folder appears | held-back | Copy + diagnosis; phone row |
| T-12 Home categories | Documents/Audio/Archives | Saved query txt tap tile | Full list empty query, saved txt untouched | Plain Search restores txt | held-back | SearchCategoryIsolationTest 5; phone row |
| T-13 Search | Long-press file | Hold release | Selects bar Download/Trash/More | Tap deselect Back exits | held-back | Guard tests; phone row |
| T-14 Collection/Trash/Recent | Long-press rows | Hold each | Selects like Files | Deselect Back | held-back | Guard tests; phone rows |
| T-15 Files/Gallery | Long-press regression | Hold drag retreat | Unchanged | Deselect Back | held-back | No guard change there; phone row |
| T-16 Empty/long-name | Touched screens | Empty cache/search long names | States wrap not clip | Normal data returns | held-back | Phone row |

## 2. Visual matrix — look at the real screen in every form it ships in

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| T-17 Storage/Free up/Explorer/Thumbnail | portrait + landscape | light + dark | settings list | Measuring/over-limit/partial wraps, actions reachable, bubble clear | held-back | phone shots owed |
| T-18 Image viewer fetch | portrait + landscape | light + dark | bright/dark photo | Ticker inside chrome, filmstrip/bar/slider no overlap, design frozen | held-back | phone shots owed |
| T-19 Gallery tiles | portrait + landscape | light + dark | photo grid | Spinner overlay, badge suppressed loading, no layout shift | held-back | phone shots owed |
| T-20 Search category + bar | portrait + landscape | light + dark | results | Empty query, bar fits, long names wrap | held-back | phone shots owed |
| T-21 Collection/Trash/Recent selection | portrait | light + dark | lists | Bar rows aligned nothing covered | held-back | phone shots owed |

## 3. Regression sequence — things that passed before

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Home/Files/Gallery/folder | CI Android job success; emulator 33/34 pdf-selection-geometry pre-existing red | held-back | CI 50200802363 |
| Image viewer filmstrip vc242 PASS | Swipe filmstrip chrome | held-back | No filmstrip diff; phone row |
| Video/audio mini stop | Play Back Stop | held-back | Audio untouched; phone row |
| PDF/HTML/TXT/archive | Open each | held-back | HTML frozen; phone row |
| Trash/Hidden/Archived/theme/landscape | Open theme round-trip | held-back | Phone row |
| Plain search restore selection | txt restore select deselect Back | held-back | Isolation tests; phone row |
| Check backups + migration note | Open Cancel | held-back | Paths untouched; phone row |
| vc241 numbering/transfers/sleep/local-archive/floating | CI legs | held-back | CI 50200802363 emulator 33/34, image-filmstrip leg green |
| Trash and restore | Trash restore | held-back | CI + phone row |
| Active transfer safety | Enforce clear while running | held-back | Guard tests; phone row |

## 4. Real-path proof

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Measuring never zero fact all storage surfaces | Display state functions | explorer/thumb/downloaded/stranded | held-back | Planted tests local + CI unit success |
| Enforcement deferred retry guard held | Fake client injected effects | unfinished, still-over, cap 8, within-limit | held-back | CacheLimitTest local + CI |
| Thumbnail subtotal never above headline | Snapshot files stale row | stale named unfiled orphaned disk | held-back | Planted test headline 220 |
| Latest-wins gate | Gate harness | A running B, stale queued, same-key, parked no Failed, cancel cleanup | held-back | WatchdogTest 13 local |
| Priority 32 both routes | Fake capture | managed direct default 16 | held-back | ResolverTest 8 local |
| Ticker elapsed | Fake clock | 0/1/2/3s stage flip | held-back | WatchdogTest local |
| Thumbnail lanes single-flight deadline | Gate harness | visible jumps, duplicate once, timeout no rest, backoff | held-back | GateTest + fixer tests local |
| Category isolation | Fake prefs txt | ARCHIVE/DOCUMENT/AUDIO plain typing | held-back | IsolationTest 5 local |
| Long-press guards | Source + pointer wiring | touch selects desktop toggles | held-back | Guard tests; phone/desktop rows |
| APK arm64 primary | CI artifact 50200802363 | arm64 only signer 46648f40 preview2 vc244 | pass | aapt2 apksigner sha256 2ae3f253 size 49889309 |
| APK universal fallback | CI artifact 50200802363 | four ABIs same signer vc244 | pass | sha256 80378234 size 179210237 |
| Scanner can fail | Planted dead onClick | exit 1 high removed | pass | Coordinator + checker rerun 0 findings |

## 5. Independent check

- Checker read the diff and the filled rows above, then re-tried the highest risk rows without trusting the builder's summary.
- Checker verdict: DELIVER WITH HELD-BACKS — enforcement deletes only indexed preview/stream/temp LRU + OptimizeStorage pile, guard logged retry cap 8 desktop honest false, over-limit loading-gated, finally busy reset; preview latest-wins superseded re-park QUEUED no Failed, NonCancellable refcounts, priority 32 both clients, ticker select; thumbnail 15s budget TimedOut vs NoThumbnail end-to-end, backoff cap 12, lanes single-flight both stores, tile overlay badge suppressed; category seeded construction plain persistence identical; long-press guards every surface desktop unchanged; protected surfaces untouched diff; held-backs confirmed held; APKs verified disk; scan_bugs 0 findings 49 kt. Caveats: emulator/phone behaviour unproven, favorites copy + explorer process-cache code-read only, deleteIndexed trusts cacheDao paths pre-existing
- Rows the checker changed from pass to fail/held-back: none — phone rows already held-back, APK/scanner pass confirmed

## 6. Delivery statement

Working (with evidence): CI 50200802363 Android job success (unit tests, debug, universal optimized, arm64 optimized, package/signer/arm64 verify steps), local planted suites (Watchdog 13, Resolver 8, isolation 5 + guard, thumbnail gate/cache/snapshot 28, CacheManager tool 8), scan_bugs 0 findings planted calibration red, hunter 9 confirmed all fixed, checker DELIVER WITH HELD-BACKS, APKs verified disk. Emulator legs 33/34 green (class-results artifact), only pdf-selection-geometry pre-existing red, image-filmstrip leg green
Held back or hidden (user will not meet it broken): archive batch demotion held foreground ties 32; covering-exclusion separate; search folders unselectable unchanged; stale thumbnail rows named not pruned; PC parity shared fixes land PC (category, preview, thumbnail desktop twin, guard Android-effect, storage shared, desktop retry honest no auto promise), no PC build/install this round, his recorded PC test decides
Still only provable on the user's device, in one short ordered test list: 1 Storage fresh numbers Explorer no 0 B; 2 Free up over-limit Bring limit paused transfer drain retry; 3 swipe images current first ticker; 4 Gallery cold visible spinner load; 5 Archives/Documents/Audio full list plain txt; 6 long-press Search/Collection/Trash/Recent Files regression; 7 filmstrip video/audio PDF/HTML/TXT/archive Check backups spot check
Fallback if this build is bad: Pranto.Drive-1.5.0-combined-vc243.apk sha256 5b49067c kept untouched same package/signer; vc244 universal beside arm64; vc235 never sent
