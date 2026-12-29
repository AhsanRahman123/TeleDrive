package com.drdisagree.teledrive.presentation.preview

/**
 * vc278 (Notes 19, 20, 21, 43, 52, 67, 78): pure decisions behind
 * the lyrics slice, host-testable without Compose.
 *
 * Note 52 decision (Pranto, 2026-12-29): ditch copying many YTM-RS
 * lyric styles; the Metrolist line-by-line animation (glyph-mask
 * sweep on the never-backwards frame clock, presentation lead) is
 * the ONE lyrics animation in every player style. Theme look
 * (colours, alignment, chrome) stays each style's own. Sync timing
 * inputs are unchanged: the same poll truth feeds the same clock
 * Metrolist always used (MetrolistPlayerLogic constants untouched).
 */

enum class LyricsAnimationKind { METROLIST_GLYPH_MASK }

/** Every selectable style, stock included, animates lyrics the
 * Metrolist way. Unknown/future styles get it too — plain or
 * drifting lyrics are never the fallback again (Note 43). */
fun lyricsAnimationForStyle(style: String): LyricsAnimationKind =
    LyricsAnimationKind.METROLIST_GLYPH_MASK

/** Lyrics settings (Note 52): line weight choices, SemiBold is the
 * long-standing look and the default. */
val LYRICS_FONT_WEIGHT_CHOICES: List<String> =
    listOf("Normal", "Medium", "SemiBold", "Bold")

fun lyricsFontWeightValue(choice: String): Int = when (choice) {
    "Normal" -> 400
    "Medium" -> 500
    "Bold" -> 700
    else -> 600
}

fun sanitizeLyricsFontWeight(choice: String): String =
    choice.takeIf { it in LYRICS_FONT_WEIGHT_CHOICES } ?: "SemiBold"

/** Lyrics settings (Note 52): font choices are the platform generic
 * families (no bundled font, Bangla fallback stays the platform's). */
val LYRICS_FONT_FAMILY_CHOICES: List<String> =
    listOf("Sans", "Serif", "Mono", "Cursive")

fun sanitizeLyricsFontFamily(choice: String): String =
    choice.takeIf { it in LYRICS_FONT_FAMILY_CHOICES } ?: "Sans"

/**
 * M3 Expressive geometry (Note 52): with the Lyrics/Queue card open
 * the artwork shrinks to a fixed cap so the card keeps the majority
 * of the flexible height and its list is visible + scrollable
 * instead of squeezed blank. Null = card closed, artwork keeps its
 * flexible region exactly as before.
 */
fun expressiveArtworkHeightDp(screenHeightDp: Int, cardOpen: Boolean): Int? {
    if (!cardOpen) return null
    return when {
        screenHeightDp >= 760 -> 180
        screenHeightDp >= 640 -> 144
        else -> 112
    }
}

/**
 * One track display identity everywhere (Notes 19/78): real tags win
 * over the filename; a raw "Artist - Title" (tag or filename, with
 * or without extension) splits; extension never shows. Returns
 * title to artist (artist "" when honestly unknown — callers show
 * their own plain fallback, never a filename dressed as a title).
 */
fun resolveTrackDisplay(
    metadataTitle: String?,
    metadataArtist: String?,
    fileName: String
): Pair<String, String> {
    val artist = metadataArtist?.trim().orEmpty()
    val taggedTitle = metadataTitle?.trim().orEmpty()
    val raw = taggedTitle.ifBlank {
        fileName.substringBeforeLast('.', fileName).trim()
    }
    if (artist.isNotBlank()) return raw to artist
    val sep = raw.indexOf(" - ")
    if (sep > 0) {
        val splitArtist = raw.substring(0, sep).trim()
        val splitTitle = raw.substring(sep + 3).trim()
        if (splitArtist.isNotEmpty() && splitTitle.isNotEmpty()) {
            return splitTitle to splitArtist
        }
    }
    return raw to ""
}

/**
 * Note 19: an audio advance swaps the same player in place, so the
 * pager sync must land instantly — animating slides a neighbour
 * page (its white Opening/loading surface) across the player.
 * Video/other advances keep their existing animated sync.
 */
fun advancePagerAnimate(isAudio: Boolean): Boolean = !isAudio

/**
 * Note 20 queue truth: the Now-Playing row is the advance handler's
 * live index (it moves the moment the swap lands), not the page
 * that happens to be composed. A negative advance index means no
 * handler truth exists (local/archive routes) — the page is truth.
 */
fun queueCurrentIndexTruth(pageIndex: Int, advanceIndex: Int): Int =
    if (advanceIndex >= 0) advanceIndex else pageIndex
