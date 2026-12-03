package com.drdisagree.teledrive.presentation.preview

/**
 * vc202 W8 (audio player UI redesign): the redesign's pure layout
 * decisions, kept free of Compose so they are unit-testable. The
 * redesign itself is presentation only — play/pause, seek, speed,
 * sleep timer, shuffle, repeat, background playback and all lyrics
 * behaviours keep their existing logic; this file only decides WHERE
 * the audio surface puts things and how its one new surface toggle
 * (Repeat) walks the pre-existing repeat state.
 *
 * The video player does not consume anything in this file: its layout
 * in PlayerControls is unchanged.
 */

/** The audio controls band's sections, in on-screen top-to-bottom order. */
enum class AudioControlSection {
    /** Mute · elapsed time · seek slider · total time. */
    SEEK,

    /** Previous · −10 s · play/pause · +10 s · next (the pill). */
    TRANSPORT,

    /** The scrollable chips row: shuffle, repeat, speed, sleep timer, lyrics, queue, more. */
    SECONDARY_ACTIONS
}

/**
 * The audio band's section order: seek first (directly under the stage,
 * beside the transport it belongs to — the order every reference player
 * studied for this round uses), transport second, secondary actions
 * last, farthest from the stage's lyrics region so the chips can never
 * sit against a lyric line. The video band keeps its own order and does
 * not read this.
 */
fun audioControlSections(): List<AudioControlSection> = listOf(
    AudioControlSection.SEEK,
    AudioControlSection.TRANSPORT,
    AudioControlSection.SECONDARY_ACTIONS
)

/**
 * The repeat state as ONE value for the audio surface's cycle toggle.
 * It is a view over the two pre-existing states — the session's
 * repeat-all flag (queue wrap, owned by PreviewScreen's pager) and the
 * player's repeat-one mode — never a third store of its own.
 */
enum class PlayerRepeatMode {
    OFF,
    ALL,
    ONE;

    /** The cycle the surface toggle walks: Off → All → One → Off. */
    fun next(): PlayerRepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

/**
 * Derives the surface [PlayerRepeatMode] from the existing state.
 * Repeat-one wins over repeat-all: it is the player's own repeat mode,
 * and if both were set independently (the More sheet's two toggles can
 * do that) the cycle must clear repeat-one first on its way to OFF.
 */
fun playerRepeatMode(repeatAll: Boolean, repeatOne: Boolean): PlayerRepeatMode = when {
    repeatOne -> PlayerRepeatMode.ONE
    repeatAll -> PlayerRepeatMode.ALL
    else -> PlayerRepeatMode.OFF
}

/** Stage artwork edge (dp) with no lyrics on stage: the full centred artwork. */
const val AUDIO_ARTWORK_FULL_DP = 260

/** Stage artwork edge (dp) in the compact header row shown while lyrics are on stage. */
const val AUDIO_ARTWORK_COMPACT_DP = 64

/**
 * Whether the stage uses the compact artwork header (small artwork
 * beside the title/artist/album) instead of the full centred block.
 * Compact exactly when lyrics occupy the stage: the lyrics region —
 * the feature the stage exists to show — gets the height the full
 * artwork block would otherwise take, instead of ~3 visible lines.
 */
fun audioArtworkCompact(hasLyrics: Boolean): Boolean = hasLyrics

/** The stage artwork edge in dp for the current stage content. */
fun audioArtworkSizeDp(hasLyrics: Boolean): Int =
    if (audioArtworkCompact(hasLyrics)) AUDIO_ARTWORK_COMPACT_DP else AUDIO_ARTWORK_FULL_DP
