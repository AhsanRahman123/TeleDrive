# Delivery gate — Pranto Drive vc250

Build: vc250 Backup Drives phase 1 (separate Backup section, Main/Backup sections, cross-drive copy/move, auto-backup queue, adopt existing, light index)
Version / version code: 1.5.0 / 250
Artifact file + hash: pending CI packaging (filled at delivery)
Known-good fallback kept untouched: vc249 phone-confirmed, APK in Pranto_Drive_Merged
Builder: Florence vc250 builder subagent
Independent checker (must not be the builder): build guardian subagent, FIX-THEN-DELIVER, fixes applied in-round

## 1. Control inventory

| Screen / route | Control | Action tried | Expected result | Reverse path tried | Status | Evidence |
|---|---|---|---|---|---|---|
| Backup section | Bottom bar Backup tab | Open section | Main + Backup groups, queue card | Back/Home tab | held-back | Route+TopLevel+compact icon-only unselected; phone screenshot |
| Backup section | Adopt existing backups | Discover Backup N / #teledrive-backup | Adopted, indexed rows dropped, sync queued | Re-adopt no-op | pass | listAdoptable both clients; adopt deletes files/folders rows, syncNow |
| Backup section | Create backup drive | Per main drive | Channel created no storage marker, sync queued | — | pass | createBackupChannel both twins, #teledrive-backup description |
| Backup section | Sync now | Seed queue | Paced clone/mirror, progress counts | Pause/Resume/Cancel | pass | Durable outbox, jitter, flood retry, cancel deletes jobs |
| Backup section | View files / delete clone | Expand links, delete | Clone deleted in backup only | Cancel dialog | pass | BackupDriveTest delete-in-backup keeps main |
| Files selection | Copy/Move to another drive | Drive picker | Server-side forward, fresh td1, folder kept | Cancel picker | pass | BackupDriveTest cross-drive copy/move |
| Upload/move/rename/copy | Auto-backup hook | Enqueue clone/mirror | Backup catches up, no manual step | Delete never enqueues | pass | TransferExecutor + publish-accepted + copy hooks; test auto-backup |
| Cold start | Force-stop with pending queue | Reopen | Drain resumes from outbox | Pause persists in queue state | pass | Repository init kick; checkpoint rows |
| Cold start resume | vc249 resume/layout | Unchanged code | Home first, chosen layout first paint | Back | pass | No resume/layout code touched in diff |

## 2. Visual matrix

| Screen | Portrait/landscape or window size | Theme | Content behind it | Clipping / overlap / scroll checked | Status | Screenshot |
|---|---|---|---|---|---|---|
| Backup section | Portrait 720x1612 | Light/dark | busy/empty | Ellipsize titles, FlowRow buttons, LazyColumn | held-back | Phone screenshot at delivery |
| Bottom bar 5 items | Portrait phone width | Light/dark | busy | Compact icon-only unselected, selected label | held-back | Phone screenshot at delivery |
| Backup landscape | Landscape wide | Light/dark | busy | 760dp capped column centered | held-back | Code cap; phone confirm |
| Drive picker | Portrait | Light | many drives | Scrollable column, ellipsize | pass | verticalScroll added guardian round |

## 3. Regression sequence

| Previously passed flow | Tried again on this build | Status | Evidence |
|---|---|---|---|
| vc249 resume dead-state fixed | Diff scope | pass | No navigation-resume code touched |
| Files first-paint layout/scroll | Diff scope + picker only | pass | FilesScreen only selection menu + dialog added |
| Explorer/Copies 521MB | Diff scope | pass | No storage code touched; backup light index only |
| Viewers/HTML frozen/audio | Diff scope | pass | No viewer code touched |
| Delete per-channel | Unit test | pass | BackupDriveTest both directions |
| Discovery never adopts backup as main | Guardian fix | pass | validateCandidates excludes backup titles both clients |
| Migration 22 to 23 | Schema compare | pass | SQL matches 23.json, both modules registered |

## 4. Real-path proof

Real-data scale checked (item count and time to first true number, or none with why): existing 12 backup channels (10 tagged, 2 auto-marking), ~39k forwarded messages adopted by caption probe without re-copy; light index one row per file, no history sync.

| Claim | Real data/server/file used | Hard case used | Status | Evidence |
|---|---|---|---|---|
| Adopt without re-copy | Forwarded copies keep source td1 | Caption probe retag fresh id | pass | clone() probe path; multipart excluded |
| Auto-backup after upload | Upload completion hook | Split-file upload | pass | Both TransferExecutor completion sites |
| Delete main stays in backup | Permanent delete | Rate-limited delete | pass | onSourceDeleted after success, orphan link |
| Copy between drives keeps folder | Forward + caption rewrite | Split parts | pass | partManifests, test folder path |
| Size stays light | No fetchDocuments/openChat on backups | 12 backups | pass | Only exact-address calls in engine |

## 5. Independent check

- Checker verdict: guardian FIX-THEN-DELIVER (discovery re-adopt, dishonest counts, retry-forever, stale-bytes mirror, multipart adopt, queue process-death, 5-item bar clip, deleteClone scope, heavy index on adopt, cross-drive silence); all fixed in-round, re-check pending
- PC parity: shared UI + shared engine + desktop client twin changes land same round; desktop compile in CI, MSI packaging held-back named (PC install only on his word)

Rows the checker changed from pass to fail/held-back: bottom-bar layout, status counts, queue resume — fixed, phone screenshot held-back
Working (with evidence): Backup section, adopt, create, sync queue, cross-drive copy/move, auto-backup hooks, delete per-channel — BackupDriveTest + CI
Held back or hidden (user will not meet it broken): PC MSI packaging, restore/health-check phase 2, folder cross-drive copy (files only in picker)
Still only provable on the user's device, in one short ordered test list: install vc250, open Backup tab, Adopt existing, watch counts, upload one file, check backup catches up, delete in main stays in backup
Cold start checked (fresh, upgrade, force-stop restart, resume, first paint layout, populated scroll, or none with why): upgrade migration 22-23 schema-proven, queue resume on init, vc249 resume/layout untouched; phone cold-start held-back
Fallback if this build is bad: vc249 APK untouched in Pranto_Drive_Merged, install over keeping data
