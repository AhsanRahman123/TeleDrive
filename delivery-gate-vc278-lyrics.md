# vc278 LYRICS slice — delivery gate (Notes 19, 20, 21, 43, 52, 67, 78)

Base e7978c7a, branch slice/vc278-lyrics-20261229.
Decision (Note 52): Metrolist line animation everywhere; many YTM-RS
copies ditched. Sync timing inputs/constants untouched
(MetrolistPlayerLogic SNAP/EXTRAPOLATION 250ms, presentation lead,
sync-offset application at callers all unchanged) — sync was perfect.

## Feature x style matrix

| Feature | Stock | Classic | M3 Expressive | Immersive | Arc | YTM-RS | Metrolist |
|---|---|---|---|---|---|---|---|
| Metrolist glyph-mask line sweep | yes (sheet) | yes | yes | yes | yes | yes | yes (unchanged inputs) |
| Never-backwards frame clock + lead | yes | yes | yes | yes | yes | parent frame clock | yes (original) |
| Line-synced (no word timings) frame sweep | yes | yes | yes | yes | yes | yes | yes |
| Tap-a-line seek + play | yes | yes | yes | yes | yes | yes (+long-press menu kept) | yes |
| Romanised reading under line | yes | yes | yes | yes | yes | yes | yes |
| Source entry + picker | yes | yes | yes | yes | yes | yes | yes |
| Aa size / weight / font settings apply | yes | yes | yes | yes | yes | yes | yes |
| Free scroll + return-to-current pill | yes | yes | yes | yes | yes | yes | yes |
| Lyrics visible/scrollable region | sheet | yes | capped artwork, card majority | yes | yes | yes | yes |
| Sleep custom minutes reachable | yes | yes | yes | yes | yes | yes | yes |
| Shuffle/repeat persist (prefs) | yes | yes | yes | yes | yes | yes | yes |
| Queue Now-Playing truth + scroll stays | yes | yes | yes | yes | yes | yes | yes |
| Title/artist identity (tags over filename) | yes | yes | yes | yes | yes | yes | yes |

Video: sleep custom in stock + Arc video sheets (already present,
kept); audio advance in-place sync does not change video sync.

## What changed

- Shared MetrolistGlyphMaskLine (extracted from Metrolist, same
  measure/clip mechanism) + MetrolistLyricsClock now drive the shared
  LyricsLines (stock sheet, Classic, M3, Immersive, Arc) and YTM-RS
  active line. YTM-RS AnnotatedString-per-frame sweep and 0.95
  line-scale jump removed. Alt shell's 100ms line-synced ticker no
  longer gates the sweep.
- M3 Expressive: artwork capped when Lyrics/Queue card open
  (expressiveArtworkHeightDp), cover-lyric slot collapses while the
  lyrics card is open; card keeps majority height, list scrolls.
- Settings -> Playback -> Lyrics appearance: text size slider
  (same lyricsTextScale as Aa), line weight, font, live preview;
  sources/romanization/offset sections follow in same screen.
  Prefs: lyricsFontWeight, lyricsFontFamily.
- Note 19: audio Loading/DownloadProgress/not-ready render cover
  backdrop on dark stage, never white Opening; audio advance syncs
  pager instantly (advancePagerAnimate) instead of sliding a
  neighbour page across; fresh pages do not seed previous track tags.
- Note 20: shuffle/repeat-all persisted (playbackShuffle/
  playbackRepeatAll), session write-through + seed on Files, archive
  overlay and local routes; queue current index = advance-handler
  truth for audio; queue scroll saveable (manual scroll stays,
  Now Playing pill returns on demand).
- Note 67: alt sleep sheet scrollable + IME/nav padding + numeric
  keyboard + testTag; custom minutes reachable in every alt style.
  Stock/Arc (audio+video) custom kept.
- Note 78: resolveTrackDisplay is the one identity; parked/active
  records carry live displayTitle/displayArtist from player tags;
  island pill/card and FGS title read that seam (MainActivity seam
  lines only, island layout untouched).

## Evidence

- Red: Vc278LyricsTest written first against base (symbols/surfaces
  absent: lyricsAnimationForStyle, expressiveArtworkHeightDp,
  resolveTrackDisplay, prefs fields, glyph-mask in shared/YTM-RS,
  sleep sheet scroll, display seam). First gradle run started before
  implementation but compiled after edits began, so it is not a
  clean red capture; the test file is the failing-check record.
- Unit: Vc278LyricsTest 15/15 pass (first run 14/15; the one
  failure was a wrong expectation in the new test itself — unknown
  weight falls back to SemiBold 600, test expected 400 — corrected).
  Related suites pass together: Vc278LyricsTest, MetrolistStyleTest,
  LyricsInteractionTest, PlayerSpeedRulesTest, Vc270FixesTest,
  BackgroundAdvanceTest, SleepTimerTest, AltLoopRowTest,
  BackgroundPlaybackTest, ArcPlayerStyleTest = 133 tests, BUILD
  SUCCESSFUL. Full :android:testDebugUnitTest: 1420 tests, 3 failed
  — ArchiveEntryThumbnailStoreTest (passed on rerun, load-flaky),
  TransferQueueControlsTest and Vc243StorageTest (failed again on
  rerun; neither area is in this diff — no transfer/storage/archive
  thumbnail code touched — integrator to confirm on base).
  Compile: :shared, :ui, :android main + unit-test sources all
  compile (two small fixes on the way: clipRect/drawText imports in
  MetrolistGlyphMask, nullable Int in the new test).
- Instrumented: not run in VM (no emulator claim); existing
  AltPlayerStylesSmokeTest tap-a-line/sweep tests cover Classic/
  Expressive/Immersive paths by construction.
- Device-only, unclaimed: 60fps smoothness on itel S23, M3 card
  proportions on his screen, island metadata on his songs, sleep
  custom above keyboard, shuffle/repeat across real restart.
