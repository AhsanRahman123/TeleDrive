# Provenance — real field HTML files for the vc211 arrival-crash repro

These two files are Pranto's REAL files, fetched 2026-12-06 by the vc211
HTML slice agent through the TeleDrive bridge (alt account) from the
"TeleDrive" channel (id 4381296065). They are the exact documents whose
opening crashed Pranto Drive vc210 on his phone (log
`teledrive-log-2026-12-06.txt`, crashes 02:19:30 / 02:21:59 / 02:23:47,
`IllegalStateException: LayoutNode should be attached to an owner`).

Both live inside `NAVELLA.zip` (channel message 2080, 499,658,859 bytes —
the same message the vc210 log shows being re-resolved ~22× in the 100 s
before crash #1) and also exist as standalone channel files. The in-zip
extractions and the standalone downloads are byte-identical (SHA-256
below), verified against the ZIP central directory CRC32 at fetch time.

| asset | in-zip entry | standalone msg | bytes | SHA-256 |
|---|---|---|---|---|
| `app_reinstall_tracker.html` | `NAVELLA/app_reinstall_tracker.html` | 2159 | 102,290 (99.9 KiB) | `e53bd403b784e4d41be6296d8f617c0b6c5beb454f2dc62db7df5262d732415d` |
| `PoliticalScience4_Ka.html` | `NAVELLA/PoliticalScience4_Ka.html` | 2151 | 117,461 (114.7 KiB) | `16292db9a716d95eb5160cf92aeca77996204eec34197ba5feb34ef83eb4218e` |

## vc212 addition — `bookmarks_links.html` (CONSTRUCTED, not a field file)

Pranto's real Bookmarks file (`Bookmarks_2026-10-2….html`, seen in his
vc211 screen recording at pager 7/111) was not fetched for vc212; this
asset is a faithful construction of its shape for the interaction
repro: 300 `<a href="https://exampleN.org/bookmark-N">` links with
short link texts and minimal plain text (one marker paragraph), 27,522
bytes. It stands in for the links-heavy page in
`HtmlPreviewArchiveInteractionTest` (long-press/copy on plain text vs
anchor text). Do not mistake it for field bytes.

## vc214 addition — `bookmarks_full.html` (REAL field file)

Pranto's real in-archive Bookmarks file: the `bookmarks.html` entry of
`NAVELLA/…` inside `NAVELLA.zip` (channel 4381296065, message 2080) —
the exact file whose in-archive opening renders a completely white
page on his phone (16.7 MB class: 17,507,361 bytes unpacked,
3,467,797 bytes packed). Fetched 2026-12-06 by the vc214 HTML slice
through the TeleDrive bridge (alt account) with a ranged download of
only the ZIP end-of-central-directory, central directory and this
entry's compressed range; integrity proven against the central
directory (CRC32 `4f04bff1` matches the decompressed bytes,
unpacked size matches). SHA-256:
`bff94b48cfc847244bbbf218cedb9480296035045c60bffed03989752ca2857d`.
A plain Netscape bookmark export: 18,675 `<A HREF>` anchors, no
scripts, no styles. Used by `HtmlPreviewArchiveLargeHtmlTest`.

Originals also kept at
`~/workspace/goals/teledrive-feature-build-on-clean-official-source/hidden_files/vc211-html-repro/`
(`in-zip_*` and `standalone_*` copies). Do not edit the assets: the repro
is only evidence while the bytes are the field bytes.
