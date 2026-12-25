# Metrolist style — feature × style matrix (vc265)

Pranto's order (2026-12-25): exact Metrolist experience, but
Pranto Drive's own player features live inside it — nothing lost,
no dead buttons. Every row is a real current feature (inventoried
from AltPlayerState/AltPlayerActions, the shared sheets, and the
shell); the Metrolist column is its placement there. Other styles
keep their existing placements; shared-sheet additions (file
actions, end-of-song) reach every alt style at once.

| Feature | Metrolist placement | Reverse / states |
|---|---|---|
| Play/Pause | Giant labelled pill (Play/Pause word + glyph) | Ended → Play restarts; buffering pill from shell |
| Previous | Round button left of pill; shared restart rule (>3 s restarts) | Always enabled |
| Next | Round button right of pill | Disabled glyph dimmed when no next |
| Seek | Slim bar + position/total under title | Drag scrub label, commit on release; `--:--` until duration loads |
| Skip back/forward | Labelled pills in parity row above transport | Interval from his setting; double-tap cover sides too |
| Double-tap seek | Cover left/right thirds | Centre does nothing |
| Speed | Current value pill in parity row → chooser sheet | Custom 0.25–4 in sheet; also in More |
| Volume | Visible slider row on Now Playing (landscape too) | Mute at 0; same row in More sheet |
| Shuffle | Connected action row slot | Active container + primary ink; toggle in More agrees |
| Repeat all/one | Connected action row slot, merged 3-state | Tap cycles, long-press reverse; glyph + spoken state |
| Sleep timer | Connected action row slot → sheet | Presets, custom, remaining in slot, turn off |
| End of the song | Sleep sheet row (shared, all alt styles) | Tap toggles; loop-one conflict resolved in shell |
| Queue | Connected action row slot → sheet | Close chevron; bottom mini transport in sheet |
| Queue source/count | Sheet header (album or "Queue", N tracks, x of y) | Total duration not invented (names only) |
| Queue filter chips | All / Up next / Played | Current row always visible under every chip |
| Queue current row | Accent tint + bold + equalizer + GraphicEq | Identity = currentQueueIndex everywhere |
| Queue tap-to-play | Row tap | Locked queue blocks taps |
| Queue lock | Lock button in sheet header | Lock/unlock toggle, accent when locked |
| Queue autoplay | Switch beside chips | Same persisted toggle as other styles |
| Lyrics view | Centre segmented pill + action-row slot | Back via Playing pill or slot again |
| Word sweep | Glyph-mask clip over cached layout, centred giant type | Line-synced sweeps span; untimed plain |
| Lyrics clock | Never-backwards extrapolation + presentation lead ≤120 ms | Seek snaps >250 ms; paused frozen, 0 fps |
| Romanization | Reading under each line (his language toggles) | Off when toggles off |
| Lyrics source/fallback | Source entry row under lyrics → picker | Provider chain + manual search + undo (shared) |
| Lyrics text size (Aa) | Aa control beside source row | 85/100/115/130% steps, live |
| Lyrics sync offset | Picker footer + More sheet | ±0.1/±0.5 s, reset |
| Show/hide lyrics | More sheet toggle | Stage space follows the setting |
| Tap lyric line | Seeks to line timestamp | Untimed lines never seek |
| Lyrics free scroll | Drag suspends follow; return pill | No timer yanks the view back |
| Background playback | More sheet toggle | Mini pill / notification take over |
| Audio track | More sheet row → track list | Disabled honestly when none |
| Seek-step setting | More sheet (presets + custom) | Skip pills + double-tap read it live |
| Favourite | Heart pill beside title (host routes) | Hidden when route has no favourite record |
| Share | Share pill beside title (host routes) | Hidden when route cannot share |
| Song details / Rename / Delete | More sheet rows (shared, host routes) | Hidden when route cannot; never dead |
| Buffering / error | Shell pill; error carries Retry | Same in every style |
| Mini player | Floating pill, circular cover + progress ring, prev/play/next | Seek row kept below; long-press pill stops (no close button in Metrolist pill); tap opens player |
| Resume / background advance | Shell (unchanged) | Same parked player reclaimed |
| Adapt colours to artwork | Shell accent drives wash/tint/ring | Off switch keeps stable accent |
| Themes | Scheme colours throughout (light queue sheet, dark wash) | Light/dark follow app/player theme |
| Landscape | Cover pane + controls pane; lyrics full-width | Portrait stacks; transport never leaves |

Held back, named (never half-working):
- **Lyrics translation** — no translation pipeline exists in any
  style today (no provider, no stored field). Sequence: add a
  provider + per-line translation field first, then render under
  the line beside romanization in every style. Romanization is
  live now.
- **Queue total duration + Familiar/Popular/Discover chips** —
  his queue carries file names, not durations or catalogue data;
  chips filter by position instead of faking it.
- **Cast / audio-video toggle / animated backgrounds / canvas
  covers** — streaming-service or weight features; the centre
  pill toggles Playing/Lyrics so no dead control ships.
