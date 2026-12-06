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

Originals also kept at
`~/workspace/goals/teledrive-feature-build-on-clean-official-source/hidden_files/vc211-html-repro/`
(`in-zip_*` and `standalone_*` copies). Do not edit the assets: the repro
is only evidence while the bytes are the field bytes.
