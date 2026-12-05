package com.drdisagree.teledrive.presentation.preview

/**
 * vc209 (1b) — pure chunking for large text previews.
 *
 * Why this exists: the vc208 field video proved an ANR in the TXT viewer —
 * switching into a 1.1 MB log left a blank screen with the loading spinner
 * pixel-frozen for ~24 s (spinner-region pixel diff exactly 0.0 over 10 s),
 * i.e. the main thread was hard-blocked. The extraction/read side of both
 * text routes already runs off the main thread (the resolver flow is
 * `flowOn(dispatchers.io)`; the in-archive entry read runs inside
 * `withContext(Dispatchers.IO)` in PreviewViewModel). What remained on the
 * main thread was the RENDER: one single Compose `Text` / `LinkedText`
 * holding the whole string, inside a `verticalScroll` Column — a Column
 * measures every child eagerly, so the entire document's text layout
 * (plus, for LinkedText, the whole-string link annotation built in
 * `remember`) happens in one main-thread pass before the first frame.
 *
 * The fix renders large text as a list of bounded chunks in a LazyColumn
 * (see LargeTextPreview.kt): only the chunks near the viewport are ever
 * composed/measured, so the first frame costs one chunk's layout, not the
 * document's. Small text never reaches this code — it keeps the exact
 * existing single-Text path (see [isLargeText]).
 */

/**
 * Texts longer than this (in chars) take the chunked large-text renderer;
 * at or below it the existing single-Text path renders, byte-for-byte the
 * behaviour every phone-verified build has shipped.
 *
 * Justification from the vc208 field evidence: every text file ≤ ~70 KB
 * survived the same session (largest survivor 69.8 KB); the fatal file was
 * 1.1 MB. 100_000 chars sits above every proven-good size and an order of
 * magnitude below the proven-fatal one. (The normal Files route is also
 * capped at 256 KiB by PreviewContentResolver, so this threshold covers
 * its whole upper range; the in-archive route admits up to 10 MiB.)
 */
const val LARGE_TEXT_THRESHOLD_CHARS: Int = 100_000

/**
 * Soft chunk size: a chunk ends at the first line boundary at or after
 * this many chars, so chunks break between lines, never mid-line, in the
 * normal case. ~8 K chars is a few screens of monospace text — small
 * enough that one chunk's layout is a few ms, large enough that a 1.1 MB
 * log is only ~140 lazy items.
 */
const val LARGE_TEXT_CHUNK_TARGET_CHARS: Int = 8_000

/**
 * Hard chunk cap: a single line longer than this (e.g. a minified JSON
 * line or a log line with no newline for megabytes) is split mid-line at
 * exactly this many chars, so no chunk handed to Compose text layout can
 * exceed it. Mid-line splits are exact char boundaries — concatenation
 * still reproduces the original.
 */
const val LARGE_TEXT_CHUNK_MAX_CHARS: Int = 16_000

/** True when [text] must take the chunked renderer instead of the single-Text path. */
fun isLargeText(text: String): Boolean = text.length > LARGE_TEXT_THRESHOLD_CHARS

/**
 * Partition [text] into consecutive chunks whose concatenation is EXACTLY
 * [text] — chunks are substrings on a single advancing index, so no char
 * can be lost, duplicated or reordered, whatever the input (empty text
 * yields an empty list; CRLF, trailing newlines and newline-free text are
 * all just chars here).
 *
 * Each chunk ends at the first line boundary at or after its target size
 * when that boundary still fits within the hard cap (the normal case:
 * chunks end just after a '\n'); otherwise the chunk ends at the hard
 * cap. Every chunk is non-empty and at most [maxChars] long.
 */
fun splitLargeText(
    text: String,
    targetChars: Int = LARGE_TEXT_CHUNK_TARGET_CHARS,
    maxChars: Int = LARGE_TEXT_CHUNK_MAX_CHARS
): List<String> {
    require(targetChars >= 1) { "targetChars must be >= 1" }
    require(maxChars >= targetChars) { "maxChars must be >= targetChars" }
    if (text.isEmpty()) return emptyList()
    val chunks = ArrayList<String>(text.length / targetChars + 2)
    var start = 0
    while (start < text.length) {
        var end = minOf(start + maxChars, text.length)
        if (end < text.length) {
            // Prefer a line boundary: the first '\n' at or after the target
            // point, when it still fits inside the hard cap, ends the chunk
            // just after it — chunks stay near the target size AND
            // line-aligned. If that newline would exceed the cap (or there
            // is none — one giant line), the hard cap stands and the chunk
            // ends mid-line at exactly maxChars.
            val newline = text.indexOf('\n', start + targetChars)
            if (newline >= 0 && newline + 1 <= end) end = newline + 1
        }
        chunks.add(text.substring(start, end))
        start = end
    }
    return chunks
}
