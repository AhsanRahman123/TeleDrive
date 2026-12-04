package com.drdisagree.teledrive.presentation.preview

/**
 * vc203 (report 82 notes 12–15): the audio player's FIXED layout
 * contract, kept free of Compose so it is unit-testable.
 *
 * This file REPLACES the vc202 W8 redesign decisions wholesale. The
 * redesign is rejected (report 82 note 4 + note 12: "I don't need any
 * fucking redesign"): its compact-header artwork form, its
 * seek→transport→chips band order and its surface Repeat-cycle toggle
 * are gone. What stands here instead is Pranto's ruling:
 *
 *  - The audio player uses the VIDEO player's control layout family
 *    (note 12): the scrollable chips row, the transport pill and the
 *    seek row, in the pre-redesign (vc201) order — chips, transport,
 *    seek — and the controls NEVER auto-hide for audio.
 *  - The whole layout is CALCULATED (note 12e): every region owns a
 *    fixed height decided here, in one place. The stage artwork block,
 *    the lyrics region and each control row are sequential, fixed
 *    regions of one column — no region is an overlay over another, no
 *    height is measured at runtime and fed back into the layout (the
 *    vc202 measured-band feedback loop), so no button or lyric line
 *    can overlap another BY CONSTRUCTION, not by z-order luck.
 *  - NO compact-header form (note 12f: "No compact bullshit"): the
 *    artwork block is ONE form at ONE size, with or without lyrics.
 *  - The scrollable control row carries EXACTLY the 8 chips of
 *    note 13, in his order ([audioChipOrder]).
 *  - The 3-dot (More) sheet carries EVERY player-control setting for
 *    audio (notes 14–15): [audioMoreSheetEntries] is the complete,
 *    approved set — video-only rows dropped, Lyrics show/hide and the
 *    lyrics sync offset included.
 *
 * The video player does not consume anything in this file.
 */

/** The audio stage + band's fixed regions, in on-screen top-to-bottom order. */
enum class AudioLayoutRegion {
    /** Cover artwork + title/artist/album, one fixed form (never compact). */
    ARTWORK,

    /** The dedicated lyrics region: reserved space of its own, between
     * the artwork block and the controls band. Lyrics render ONLY here. */
    LYRICS,

    /** The scrollable chips row (note 13's 8 chips). */
    CHIPS,

    /** Previous · −seek · play/pause · +seek · next (the pill). */
    TRANSPORT,

    /** Mute · elapsed time · seek slider · total time. */
    SEEK
}

/** Stage artwork edge (dp): ONE size for the whole layout, lyrics or not. */
const val AUDIO_ARTWORK_DP = 176

/**
 * vc204: the TOP reserve (dp) the audio stage must clear before its
 * fixed artwork region starts — the preview TopAppBar (64dp) plus the
 * player controls' top action-row zone (64dp), the same 128dp the
 * PlayerControls top scrim box occupies. The runtime status-bar inset
 * is added on top of this at composition time (never hardcoded). In
 * vc203 the stage reserved space only for the bottom band, so the
 * artwork region started at y=0 and the artwork card's top ~100dp hid
 * behind the opaque TopAppBar — only a sliver of the photo was visible
 * on Pranto's phone.
 */
const val AUDIO_TOP_RESERVE_DP = 128

/**
 * Height (dp) of the artwork region: top padding + the artwork edge +
 * the title/artist/album lines at their capped line counts. Fixed so
 * the region below it (lyrics) starts at a calculated position.
 */
const val AUDIO_ARTWORK_REGION_DP = 300

/** Fixed height (dp) of the scrollable chips row region. */
const val AUDIO_CHIPS_REGION_DP = 52

/** Fixed height (dp) of the transport pill region. */
const val AUDIO_TRANSPORT_REGION_DP = 80

/** Fixed height (dp) of the seek row region. */
const val AUDIO_SEEK_REGION_DP = 56

/** Vertical padding (dp) inside the controls band, top + bottom combined. */
const val AUDIO_BAND_PADDING_DP = 20

/**
 * The controls band's total fixed height (dp): chips + transport +
 * seek + the band's own vertical padding. The stage reserves EXACTLY
 * this much at the bottom and the band is exactly this tall — a
 * constant, never a runtime measurement, so the two can never drift
 * apart (the vc202 flicker/overlap mechanism).
 */
const val AUDIO_CONTROLS_BAND_DP =
    AUDIO_CHIPS_REGION_DP + AUDIO_TRANSPORT_REGION_DP + AUDIO_SEEK_REGION_DP + AUDIO_BAND_PADDING_DP

/** Minimum height (dp) the lyrics region must get for the layout to be offered as planned. */
const val AUDIO_LYRICS_MIN_DP = 96

/**
 * One fixed region of the audio layout: its top offset and height in
 * dp, derived purely from the screen height and whether lyrics are
 * shown. Regions are sequential — each starts where the previous one
 * ends — so non-overlap is a property of the arithmetic, and the unit
 * tests pin it.
 */
data class AudioRegionSpan(val region: AudioLayoutRegion, val topDp: Int, val heightDp: Int) {
    val bottomDp: Int get() = topDp + heightDp
}

/**
 * The calculated audio layout for a screen of [screenHeightDp].
 *
 * Top-to-bottom: artwork region (fixed), lyrics region (ALL the
 * remaining stage height when lyrics are shown; zero — no reserved
 * void — when they are not), then the controls band's three fixed
 * regions. The band always ends exactly at the screen's bottom edge.
 */
fun audioLayoutPlan(screenHeightDp: Int, lyricsShown: Boolean): List<AudioRegionSpan> {
    val bandTop = screenHeightDp - AUDIO_CONTROLS_BAND_DP
    val lyricsHeight = if (lyricsShown) {
        (bandTop - AUDIO_ARTWORK_REGION_DP).coerceAtLeast(0)
    } else {
        0
    }
    val spans = mutableListOf<AudioRegionSpan>()
    var top = 0
    spans += AudioRegionSpan(AudioLayoutRegion.ARTWORK, top, AUDIO_ARTWORK_REGION_DP)
    top += AUDIO_ARTWORK_REGION_DP
    if (lyricsShown) {
        spans += AudioRegionSpan(AudioLayoutRegion.LYRICS, top, lyricsHeight)
        top += lyricsHeight
    }
    // The band's own vertical padding splits half above the chips row
    // and half below the seek row, inside the band's fixed total.
    top = bandTop + AUDIO_BAND_PADDING_DP / 2
    spans += AudioRegionSpan(AudioLayoutRegion.CHIPS, top, AUDIO_CHIPS_REGION_DP)
    top += AUDIO_CHIPS_REGION_DP
    spans += AudioRegionSpan(AudioLayoutRegion.TRANSPORT, top, AUDIO_TRANSPORT_REGION_DP)
    top += AUDIO_TRANSPORT_REGION_DP
    spans += AudioRegionSpan(AudioLayoutRegion.SEEK, top, AUDIO_SEEK_REGION_DP)
    return spans
}

/** True when no two spans of [plan] intersect (touching edges is not an intersection). */
fun audioLayoutHasNoOverlap(plan: List<AudioRegionSpan>): Boolean {
    val sorted = plan.sortedBy { it.topDp }
    return sorted.zipWithNext().all { (a, b) -> a.bottomDp <= b.topDp }
}

/** The 8 chips of the audio player's scrollable control row (report 82 note 13). */
enum class AudioChip {
    LYRICS,
    TIMER,
    SHUFFLE,
    REPEAT_ALL,
    REPEAT_ONE,
    PLAYBACK_SPEED,
    VOLUME,
    BACKGROUND_PLAYBACK
}

/**
 * Note 13, verbatim order: Lyrics · Timer · Shuffle · Repeat all ·
 * Repeat one · Playback speed · Volume · Background playback. Exactly
 * these 8 — the Preview queue and More chips the pre-redesign row also
 * carried are NOT in his list (the queue lives in the More sheet, the
 * More button in the top row), so they are not here.
 */
fun audioChipOrder(): List<AudioChip> = listOf(
    AudioChip.LYRICS,
    AudioChip.TIMER,
    AudioChip.SHUFFLE,
    AudioChip.REPEAT_ALL,
    AudioChip.REPEAT_ONE,
    AudioChip.PLAYBACK_SPEED,
    AudioChip.VOLUME,
    AudioChip.BACKGROUND_PLAYBACK
)

/** The entries of the audio player's 3-dot (More) sheet (report 82 notes 14–15). */
enum class AudioMoreEntry {
    PLAYBACK_SPEED,
    AUDIO_TRACK,
    DOUBLE_TAP_SEEK_INTERVAL,
    SLEEP_TIMER,
    BACKGROUND_PLAYBACK,
    PREVIEW_QUEUE,
    SHUFFLE,
    REPEAT_ALL,
    REPEAT_ONE,
    VOLUME,
    LYRICS_TOGGLE,
    LYRICS_SYNC_OFFSET
}

/**
 * Notes 14–15, as ruled by Pranto ("Yeah sure"): EVERY player-control
 * setting for audio, in one sheet, in the video sheet's order with the
 * video-only rows dropped (Subtitles, Video scale, Picture in
 * picture, Screen rotation, and the brightness half of "Volume and
 * brightness" — the audio row is Volume only), plus the two
 * audio-specific additions at the end: the Lyrics show/hide toggle and
 * the lyrics sync offset.
 */
fun audioMoreSheetEntries(): List<AudioMoreEntry> = listOf(
    AudioMoreEntry.PLAYBACK_SPEED,
    AudioMoreEntry.AUDIO_TRACK,
    AudioMoreEntry.DOUBLE_TAP_SEEK_INTERVAL,
    AudioMoreEntry.SLEEP_TIMER,
    AudioMoreEntry.BACKGROUND_PLAYBACK,
    AudioMoreEntry.PREVIEW_QUEUE,
    AudioMoreEntry.SHUFFLE,
    AudioMoreEntry.REPEAT_ALL,
    AudioMoreEntry.REPEAT_ONE,
    AudioMoreEntry.VOLUME,
    AudioMoreEntry.LYRICS_TOGGLE,
    AudioMoreEntry.LYRICS_SYNC_OFFSET
)

/**
 * vc203: the lyrics sync offset's step and bounds for the More-sheet
 * stepper. The offset shifts which line counts as current (display
 * position = playback position + offset); a line tap seeks to the
 * line's timestamp minus the offset, so the tapped line lands exactly
 * on the shifted display position.
 */
const val LYRICS_SYNC_OFFSET_STEP_MS = 100L
const val LYRICS_SYNC_OFFSET_MIN_MS = -30_000L
const val LYRICS_SYNC_OFFSET_MAX_MS = 30_000L

/** Clamps a candidate lyrics sync offset to the supported range. */
fun clampLyricsSyncOffsetMs(offsetMs: Long): Long =
    offsetMs.coerceIn(LYRICS_SYNC_OFFSET_MIN_MS, LYRICS_SYNC_OFFSET_MAX_MS)

/** The display position lyrics are synced against: playback position shifted by the offset. */
fun lyricsDisplayPositionMs(positionMs: Long, offsetMs: Long): Long =
    (positionMs + offsetMs).coerceAtLeast(0L)

/** The playback position to seek to so [lineStartMs] becomes the current line under [offsetMs]. */
fun lyricsSeekPositionMs(lineStartMs: Long, offsetMs: Long): Long =
    (lineStartMs - offsetMs).coerceAtLeast(0L)

/** Human label for the offset, e.g. "0.0s", "+0.5s", "-1.2s". */
fun lyricsSyncOffsetLabel(offsetMs: Long): String {
    val tenths = (offsetMs + if (offsetMs >= 0) 50 else -50) / 100
    val sign = when {
        tenths > 0 -> "+"
        tenths < 0 -> "-"
        else -> ""
    }
    val abs = kotlin.math.abs(tenths)
    return "$sign${abs / 10}.${abs % 10}s"
}
