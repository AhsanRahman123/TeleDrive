# Player style references and licences

The selectable audio-player styles follow the user-visible layout
and behaviour of reference players, reimplemented in original
code for Pranto Drive's own files. No reference app's source,
assets, or strings are copied into this project.

- **Metrolist style (vc265)** — layout/mechanism reference:
  Metrolist v14.2.0 by MetrolistGroup
  (https://github.com/MetrolistGroup/Metrolist), licensed under
  GPL-3.0. Pieces followed: giant labelled Play/Pause pill,
  connected pill action row, queue sheet with source/count/filter
  chips and tinted current row, floating mini pill with cover
  progress ring, giant centred lyrics with glyph-mask word sweep,
  presentation-lead latency compensation (capped 120 ms).
  If literal Metrolist code is ever reused, GPL-3.0 obligations
  (licence text, copyright notices, corresponding source) must be
  added at that time; none is reused today.
- **Classic / M3 Expressive / Immersive styles (vc216)** —
  Limusic layout reference, same original-code rule.
- **Speed rules** — frame budgets, cached lyric layout, and the
  never-backwards latency-corrected clock follow the mechanisms
  documented in the ytm-rs study (GPL-3.0 upstream; behaviour
  only, no code copied).
