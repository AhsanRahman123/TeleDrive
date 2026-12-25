package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import kotlin.math.roundToLong

/**
 * vc265 Metrolist style: the pure decisions behind the Metrolist
 * player surfaces (Now Playing / lyrics / queue / mini pill), from
 * the 2026-12-25 study of Metrolist v14.2.0 (official screenshots +
 * light-theme queue video frames) and the ytm-rs speed rules
 * (study section 4). Behaviour reimplemented in own code for his
 * files only — no YouTube catalogue, sign-in or streaming, and no
 * animated-background/canvas weight on the itel S23.
 *
 * Licence note: Metrolist is GPL-3.0 (MetrolistGroup/Metrolist).
 * This style follows its user-visible layout and the mechanisms
 * named in the study (labelled Play pill, connected pill row,
 * queue sheet, cover progress ring, glyph-mask word sweep,
 * presentation-lead compensation) with original code; no Metrolist
 * source, assets or strings are copied. If literal code is ever
 * reused, GPL-3.0 notice + source obligations must be added then.
 */

/** The giant transport pill always says what tapping it does. */
internal fun metrolistPlayPillLabel(isPlaying: Boolean, ended: Boolean): String =
    if (isPlaying && !ended) "Pause" else "Play"

/** Connected pill action row under the transport, left to right. */
internal fun metrolistActionRowLabels(): List<String> =
    listOf("Queue", "Sleep timer", "Shuffle", "Lyrics", "Repeat", "More")

/**
 * One connected-row slot's width: the row sits inside 16dp side
 * padding with 4dp gaps between its six slots.
 */
internal fun metrolistActionSlotWidthDp(screenWidthDp: Float): Float {
    val rowWidth = screenWidthDp - 32f
    return (rowWidth - 4f * 5) / 6f
}

/**
 * Queue filter chips. Metrolist's All/Familiar/Popular/Discover
 * read a streaming catalogue his files do not have; these filter
 * by queue position instead of inventing familiarity data.
 */
internal enum class MetrolistQueueFilter(val label: String) {
    ALL("All"),
    UP_NEXT("Up next"),
    PLAYED("Played")
}

/** Queue indices visible under [filter]; current row always kept. */
internal fun metrolistQueueVisibleIndices(
    itemCount: Int,
    currentIndex: Int,
    filter: MetrolistQueueFilter
): List<Int> {
    if (itemCount <= 0) return emptyList()
    // An out-of-range current index is unknown, not last: show all.
    if (currentIndex !in 0 until itemCount) {
        return (0 until itemCount).toList()
    }
    val current = currentIndex
    return when (filter) {
        MetrolistQueueFilter.ALL -> (0 until itemCount).toList()
        MetrolistQueueFilter.UP_NEXT -> (current until itemCount).toList()
        MetrolistQueueFilter.PLAYED -> (0..current).toList()
    }
}

/** Queue header count; total duration is never invented (the queue
 * carries file names, not per-track durations). */
internal fun metrolistQueueCountLabel(itemCount: Int): String =
    if (itemCount == 1) "1 track" else "$itemCount tracks"

/**
 * Presentation-lead compensation (Metrolist LyricsDisplaySync
 * mechanism): lyrics are shown ahead of the polled position by
 * two display frames so the sweep lands when the frame is actually
 * scanned out, scaled by playback speed, hard-capped at 120ms.
 */
internal fun metrolistPresentationLeadMs(refreshHz: Float, speed: Float): Long {
    if (refreshHz <= 0f || speed <= 0f) return 0L
    val lead = (2_000.0 / refreshHz) * speed
    return lead.roundToLong().coerceIn(0L, 120L)
}

/**
 * Never-backwards lyrics clock (ytm-rs section 4): position samples
 * arrive by poll (100ms in the alt shell); between samples the
 * display extrapolates at playback speed, capped at 250ms so a
 * stalled poll cannot run away. A sample behind the display is
 * jitter and never moves it backwards; an error past 250ms is a
 * seek and snaps. Paused freezes the display exactly.
 */
internal class MetrolistLyricsClock {
    private var anchorPositionMs: Long = 0L
    private var anchorAtMs: Long = 0L
    private var playing: Boolean = false
    private var speed: Float = 1f
    private var started: Boolean = false

    fun update(
        positionMs: Long,
        isPlaying: Boolean,
        speed: Float,
        nowMs: Long
    ): Long {
        val shown = if (started) displayAt(nowMs) else positionMs
        val error = positionMs - shown
        anchorPositionMs = when {
            // Paused position is truth: freeze exactly there.
            !isPlaying -> positionMs
            !started -> positionMs
            error > SNAP_MS || error < -SNAP_MS -> positionMs
            // Jitter behind the display: hold the display, re-anchor
            // there so extrapolation continues from what is shown.
            error < 0L -> shown
            else -> positionMs
        }
        anchorAtMs = nowMs
        playing = isPlaying
        this.speed = if (speed > 0f) speed else 1f
        started = true
        return anchorPositionMs
    }

    fun displayAt(nowMs: Long): Long {
        if (!started || !playing) return anchorPositionMs
        val elapsed = (nowMs - anchorAtMs).coerceAtLeast(0L)
        val extrapolated = (elapsed * speed).roundToLong()
            .coerceAtMost(EXTRAPOLATION_CAP_MS)
        return anchorPositionMs + extrapolated
    }

    private companion object {
        const val SNAP_MS = 250L
        const val EXTRAPOLATION_CAP_MS = 250L
    }
}

/**
 * Glyph-mask sweep fraction for one lyric line at [positionMs]:
 * the share of the line's characters already sung. Word-timed
 * lines sweep word by word (partial word proportional to its own
 * timing); line-synced lines sweep across [line start, next line
 * start). Timings are the source's own, never fabricated.
 */
internal fun metrolistLineSweepFraction(
    line: LyricLine,
    nextLineStartMs: Long?,
    positionMs: Long
): Float {
    val start = line.timeMs ?: return 0f
    if (positionMs < start) return 0f
    val words = line.words
    if (!words.isNullOrEmpty()) {
        val totalChars = words.sumOf { it.text.length }
        if (totalChars <= 0) return 0f
        var sungChars = 0f
        words.forEachIndexed { index, word ->
            val wordEnd = word.endMs
                ?: words.getOrNull(index + 1)?.startMs
                ?: nextLineStartMs
                ?: (word.startMs + 1L)
            sungChars += lyricWordSweepFraction(
                word.startMs, wordEnd, positionMs
            ) * word.text.length
        }
        return (sungChars / totalChars).coerceIn(0f, 1f)
    }
    val end = nextLineStartMs ?: return 1f
    if (end <= start) return 1f
    return ((positionMs - start).toFloat() / (end - start))
        .coerceIn(0f, 1f)
}

/** Mini-pill cover progress ring fraction. */
internal fun metrolistMiniRingFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L || positionMs <= 0L) return 0f
    return (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

/**
 * Mini-pill title width at a screen width: 12dp bar margins, 8dp
 * pill padding each side, 52dp ring cover, 10dp gap, three 48dp
 * touch targets (prev/play/next — the Metrolist pill has no close
 * button; stopping is long-press on the pill, as in Metrolist's
 * swipe-away mini player, and the notification stop stays).
 * What remains is title.
 */
internal fun metrolistMiniTitleWidthDp(screenWidthDp: Float): Float =
    screenWidthDp - 24f - 16f - 52f - 10f - 3f * 48f

/**
 * Frame budget (ytm-rs section 4): no redraws while paused or
 * hidden, ~60fps only while a lyric word is filling, ~30fps for
 * the moving player. 0 means draw-on-demand only.
 */
internal fun metrolistFrameIntervalMs(
    isPlaying: Boolean,
    visible: Boolean,
    lyricsFilling: Boolean
): Long = when {
    !isPlaying || !visible -> 0L
    lyricsFilling -> 16L
    else -> 33L
}

/** Landscape gets cover pane + controls pane; portrait stacks. */
internal fun metrolistIsLandscape(widthDp: Float, heightDp: Float): Boolean =
    widthDp > heightDp
