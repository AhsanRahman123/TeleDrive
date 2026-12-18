# Delivery gate — Pranto Drive vc245

Build: vc245 fix round (thumbnail flash, Copies all drives, cache limit, Explorer safety, Recent long-press, archive thumbnail cancel/pause)
Version / version code: 1.5.0 / 245
Artifact file + hash: PENDING-CI
Known-good fallback kept untouched: vc244 APK in Pranto_Drive_Merged, installed on phone untouched
Builder: Florence vc245 builder subagent
Independent checker (must not be the builder): independent checker subagent (DELIVER WITH HELD-BACKS, fixes applied after)

## 1. Control inventory

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Files/Gallery/Home tiles | Thumbnail | Second visit same session | Loaded thumbnail instant, no spinner flash | Revision change removes loaded mark | pass | LoadedThumbnailIds + 700ms delay; local compile BUILD SUCCESSFUL |
| Free up space Copies | Copies list | Open with Drive 3 active | Local copies from all drives, only existing copies | Search narrows, clear restores | pass | allDrives to chatId=null; checker verified |
| Copies | Select all copies | Tap | Only managed non-offline selected | Tap again clears | pass | Removable-only select-all and Ctrl+A |
| Copies | Checkbox unmanaged/offline | Tap | Disabled, never selected | none | pass | enabled gate |
| Copies | Free up selected | Confirm dialog | Only app copies removed after Telegram check | Keep files cancels | held-back | Repository protection unchanged; phone test |
| Free up space | Bring cache to limit | Tap over limit | Enforcement not deferred by transfers | Clear downloaded remains | pass | enforceLimitUserInitiated; slider keeps guard |
| Storage Explorer | Select safe items | Tap | Only canDelete items selected | Clear all deselects | pass | canDelete gates; checker verified |
| Storage Explorer | Protected rows | Browse flat/search/folder | No delete path shown | Locations lists totals | pass | Flat/search canDelete only |
| Home Recent | Tile tap | Tap | Opens file with strip queue | Back returns | pass | onClick unchanged |
| Home Recent | Tile long-press | Long-press | Opens Recent list, file not opened | Back; long-press there selects | pass | onLongClick onOpenRecent |
| Archive viewer | Pause generation | Tap mid-generation | Fetches cancelled/requeued, count stops | Resume only on tap | held-back | Code; phone test |
| Archive viewer | Cancel generation | Tap mid-generation | In-flight cancelled, count frozen, notification clears | Selection run restarts | held-back | cancelledArchives; phone test |
| Archive viewer | Reopen after cancel | Open again | No auto-restart | Selection generate restarts | held-back | AUTO returns 0; phone test |

## 2. Visual matrix

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Copies/Explorer headers | Portrait phone | Light/dark | busy | Label text only change | held-back | Pranto phone test |
| Home Recent strip | Portrait/landscape | Light/dark | busy | No layout change | pass | Diff click handling only |
| Archive header | Portrait | Light/dark | busy | No layout change | pass | Diff store logic only |

## 3. Regression sequence

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| Open app/home | Compile and diff | held-back | Phone test |
| Audio/HTML/image viewer, bubble, filmstrip | Diff file list | pass | Checker untouched |
| Check backups, settings backup | Diff file list | pass | Checker untouched |
| Selection deselect | Copies/Explorer toggle | pass | Code and checker |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): vc244 phone real counts 5157 shown, 268 copies 573.1 MB, cache 446.4 vs 256 MB, Explorer 4785 selected; vc245 proof is ordered phone test.

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Copies spans drives | vc244 screenshot 5157/0B | Other-drive copies invisible | held-back | Phone Copies count |
| Explorer safety | vc244 4785 selected Delete 1493 | Select-all danger | held-back | Phone safety test |
| Archive cancel freezes | Video 32 to 45/170 after cancel | Cancel and reopen | held-back | Phone count watch |
| Cache limit | 446.4 MB vs 256 MB | Over-limit card | held-back | Phone before/after |

## 5. Independent check

- Checker verdict: DELIVER WITH HELD-BACKS
- Rows the checker changed from pass to fail/held-back: thumbnail revision (fixed), Copies Ctrl+A (fixed), cache slider scope (fixed), Explorer copy (fixed), TDLib-only copies hidden (held-back), no new tests (held-back)

## 6. Delivery statement

Working (with evidence): Six fixes compiled locally; checker DELIVER WITH HELD-BACKS, named fixes applied.
Held back or hidden (user will not meet it broken): TDLib-only copies not listed in Copies; no new automated tests; phone visual rows pending.
Still only provable on the user's device, in one short ordered test list: size, Copies, Explorer safety, thumbnail, Recent, archive pause/cancel.
Fallback if this build is bad: vc244 APK kept untouched, stays installed until he installs vc245.
