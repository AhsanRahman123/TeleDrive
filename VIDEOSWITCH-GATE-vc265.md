# Video-switch gate — vc265 slice (base vc263 41de678d)

Bug (2026-12-25 recording): switching to another video in the full
player showed a white "Opening…" screen and dropped into the
floating mini player over the listing instead of staying
full-screen; mini resize/drag/seek odd, buffering; re-expand +
switch again could land on a black screen with mini controls
overlaid.

## Cause (proven in code)

The full-player claim (`BackgroundPlaybackController.fullPlayerFileId`)
only landed in `noteFullPlayerStarted`, called from MediaPlayer's
creation effect — i.e. after the switch target's content had
resolved and its player composed. Switching A -> B (next /
previous / swipe / queue pick) settled on B while B was still
resolving (streamed video: `PreviewContent.Loading`, white
"Opening…" page, no MediaPlayer yet). A's page disposed with the
claim still naming A, so `shouldParkOnLeave(A)` was true: A parked,
the claim cleared, and `FloatingWindowPolicy.shouldFloat` turned
true over B's Opening page. Re-expanding had the same hole in
reverse: the floating window stayed visible over the Opening/black
frame until the reclaimed player composed. The archive-entry
overlay had the same transient park on entry switch. PC had the
identical seam (dispose-time park in RestoredVideoPlayer while the
switch target resolved).

## Fix (smallest seam; streaming engine untouched)

- `noteFullPlayerClaimed(fileId)`: non-destructive claim. The
  viewer claims the route target on entry (before queue ready)
  and the pager target the moment `currentPage` moves (SideEffect,
  recorded ahead of pager-child disposal); the archive overlay
  claims the published entry id. Switched-away player is
  superseded -> released, never parked. Floating/mini hidden
  while any claim stands. Claim never stops a parked player:
  expand claims its own file then reclaims it; opening another
  file claims it while the parked one plays hidden, so Back
  during resolve returns to the floating window untouched. Only
  the target player's actual start (`noteFullPlayerStarted`) is
  the genuine move-on, as before.
- Leaving while a target resolves clears the claim
  (identity-checked): nothing parked, no floating conjured.
- Video loading (route Opening, pager neighbour/settled Loading,
  DownloadProgress) renders on the black player stage with white
  words — no white Opening flash between full-screen videos.
- MediaPlayer / ExoPlayer construction, data source, buffering:
  untouched (locked ground).

## Matrix

| Row | Evidence | Verdict |
|---|---|---|
| Switch next/prev/swipe/queue repeatedly, target resolving | BackgroundPlaybackTest.switchClaimSupersedesOldPlayerBeforeTargetResolves (A->B->C->B claims; old never parks; no float/mini) | PASS (unit) |
| Floating ON, deliberate Back from playing video | existing park/reclaim tests + claim test (latest target may park) | PASS (unit) |
| Floating OFF | FloatingWindowLayoutTest policy rows (unchanged) + claim hides mini regardless | PASS (unit) |
| Re-expand floating | expandClaimHidesFloatingWithoutStoppingParkedPlayer (hide at claim, reclaim same handle, Back-during-resolve returns floating) | PASS (unit) |
| Open different file while floating | claimForAnotherFileKeepsParkedUntilItsPlayerStarts | PASS (unit) |
| Back during switch resolve | claim test tail (claim clears, parked null) | PASS (unit) |
| Archive entry switch | claim wiring in overlay call site (code-read; no unit seam) | UNVERIFIED on device |
| Portrait/landscape, streamed videos, mini resize/drag/seek when deliberately floating | mini/floating geometry untouched (FloatingWindowLayout + MiniFloatingStackTest unchanged); no device run in this slice | HELD BACK — phone proof owed |
| Screenshots | none captured (no emulator/device run; load/OOM in VM) | HELD BACK |

## Red -> green

- Red: new tests against base controller — kotlinc unresolved
  reference `noteFullPlayerClaimed` (exit 1).
- Green: standalone kotlinc compile of the actual
  BackgroundPlayback/FloatingWindowLayout/SleepTimer/ArcMoreTruth/
  PlaybackSpeed sources + BackgroundPlaybackTest, JUnitCore
  OK (20 tests). Gradle :android:testDebugUnitTest run recorded
  in the slice report (VM load/OOM caveats there).
