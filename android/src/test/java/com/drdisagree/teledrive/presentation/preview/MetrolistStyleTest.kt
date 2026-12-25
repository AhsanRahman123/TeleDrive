package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265 Metrolist style failing checks (written before the style,
 * red on base c10fcf92): no METROLIST style existed beside
 * stock/Classic/M3 Expressive/Immersive/Arc, no labelled Play pill
 * contract, no queue filter chips, no presentation-lead /
 * never-backwards lyrics clock, no glyph-mask sweep fraction, no
 * cover progress-ring mini geometry, no frame-budget states.
 * Evidence: metrolist-study-2026-12-25 (v14.2.0 screenshots +
 * light-theme queue frames); speed rules ytm-rs study section 4.
 */
class MetrolistStyleTest {

    @Test
    fun metrolistIsAlternateBesideExistingStyles() {
        assertEquals("METROLIST", PlayerStyle.METROLIST)
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.METROLIST))
        // Existing styles and the stock default are untouched.
        assertEquals("", PlayerStyle.STOCK)
        assertFalse(PlayerStyle.isAlternate(PlayerStyle.STOCK))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.CLASSIC))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.M3_EXPRESSIVE))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.IMMERSIVE))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.ARC))
        assertFalse(PlayerStyle.isAlternate("YTM_RS_UNKNOWN_FUTURE"))
        assertFalse(PlayerStyle.isAlternate("garbage"))
    }

    @Test
    fun giantPlayPillIsLabelledBothWays() {
        assertEquals("Play", metrolistPlayPillLabel(isPlaying = false, ended = false))
        assertEquals("Pause", metrolistPlayPillLabel(isPlaying = true, ended = false))
        assertEquals("Play", metrolistPlayPillLabel(isPlaying = false, ended = true))
        // Connected pill action row: queue, sleep, shuffle, lyrics,
        // repeat, overflow — six slots, each >=48dp at 360dp wide
        // with the row's 4dp gaps inside 20dp side padding.
        assertEquals(
            listOf("Queue", "Sleep timer", "Shuffle", "Lyrics", "Repeat", "More"),
            metrolistActionRowLabels()
        )
        assertTrue(metrolistActionSlotWidthDp(360f) >= 48f)
        assertTrue(metrolistActionSlotWidthDp(320f) >= 44f)
    }

    @Test
    fun queueChipsFilterHonestlyFromHisFiles() {
        // Metrolist's All/Familiar/Popular/Discover chips read a
        // streaming catalogue; his queue has no such data, so the
        // chips filter by queue position instead of faking it.
        assertEquals(
            listOf("All", "Up next", "Played"),
            MetrolistQueueFilter.entries.map { it.label }
        )
        assertEquals(
            listOf(0, 1, 2, 3, 4),
            metrolistQueueVisibleIndices(5, 2, MetrolistQueueFilter.ALL)
        )
        assertEquals(
            listOf(2, 3, 4),
            metrolistQueueVisibleIndices(5, 2, MetrolistQueueFilter.UP_NEXT)
        )
        assertEquals(
            listOf(0, 1, 2),
            metrolistQueueVisibleIndices(5, 2, MetrolistQueueFilter.PLAYED)
        )
        // Empty queue and out-of-range current stay safe.
        assertEquals(
            emptyList<Int>(),
            metrolistQueueVisibleIndices(0, 0, MetrolistQueueFilter.ALL)
        )
        assertEquals(
            listOf(0, 1),
            metrolistQueueVisibleIndices(2, 9, MetrolistQueueFilter.UP_NEXT)
        )
        // Header: source + count, never an invented total duration.
        assertEquals("112 tracks", metrolistQueueCountLabel(112))
        assertEquals("1 track", metrolistQueueCountLabel(1))
        assertEquals("0 tracks", metrolistQueueCountLabel(0))
    }

    @Test
    fun presentationLeadIsCappedAndSpeedScaled() {
        // Two display frames of lead, scaled by playback speed,
        // hard-capped at 120ms (Metrolist LyricsDisplaySync rule).
        assertEquals(33L, metrolistPresentationLeadMs(60f, 1f))
        assertEquals(67L, metrolistPresentationLeadMs(60f, 2f))
        assertEquals(120L, metrolistPresentationLeadMs(60f, 4f))
        assertEquals(17L, metrolistPresentationLeadMs(120f, 1f))
        assertEquals(0L, metrolistPresentationLeadMs(0f, 1f))
        assertEquals(0L, metrolistPresentationLeadMs(60f, 0f))
    }

    @Test
    fun lyricsClockNeverRunsBackwardsAndSnapsOnSeek() {
        val clock = MetrolistLyricsClock()
        // First sample lands as-is.
        assertEquals(10_000L, clock.update(10_000L, true, 1f, 0L))
        // Extrapolation between 100ms polls, capped at 250ms.
        assertEquals(10_050L, clock.displayAt(50L))
        assertEquals(10_250L, clock.displayAt(10_000L))
        // A jittery poll behind the display never moves it back.
        assertEquals(10_250L, clock.update(10_100L, true, 1f, 10_000L))
        // A real seek (error past 250ms) snaps.
        assertEquals(30_000L, clock.update(30_000L, true, 1f, 10_100L))
        // Paused: frozen, no extrapolation.
        assertEquals(30_000L, clock.update(30_000L, false, 1f, 10_200L))
        assertEquals(30_000L, clock.displayAt(99_000L))
        // Speed scales extrapolation.
        val fast = MetrolistLyricsClock()
        fast.update(0L, true, 2f, 0L)
        assertEquals(200L, fast.displayAt(100L))
    }

    @Test
    fun glyphMaskSweepFollowsWordTimings() {
        val line = LyricLine(
            timeMs = 1_000L,
            text = "Trying not to freak",
            words = listOf(
                LyricWord(1_000L, 1_400L, "Trying "),
                LyricWord(1_400L, 1_700L, "not "),
                LyricWord(1_700L, 1_900L, "to "),
                LyricWord(1_900L, 2_600L, "freak")
            )
        )
        assertEquals(0f, metrolistLineSweepFraction(line, 2_600L, 500L), 0.001f)
        // Mid first word: half of 7 of 19 chars.
        assertEquals(
            3.5f / 19f,
            metrolistLineSweepFraction(line, 2_600L, 1_200L),
            0.001f
        )
        assertEquals(1f, metrolistLineSweepFraction(line, 2_600L, 2_600L), 0.001f)
        assertEquals(1f, metrolistLineSweepFraction(line, 2_600L, 9_000L), 0.001f)
        // Line-synced (no words): sweep across the line span.
        val plain = LyricLine(timeMs = 1_000L, text = "hello")
        assertEquals(0.5f, metrolistLineSweepFraction(plain, 3_000L, 2_000L), 0.001f)
        // Untimed / degenerate spans never divide by zero.
        assertEquals(
            0f,
            metrolistLineSweepFraction(LyricLine(null, "x"), null, 2_000L),
            0.001f
        )
        assertEquals(1f, metrolistLineSweepFraction(plain, 1_000L, 1_000L), 0.001f)
    }

    @Test
    fun miniPillRingAndGeometry() {
        assertEquals(0f, metrolistMiniRingFraction(0L, 0L), 0.001f)
        assertEquals(0.5f, metrolistMiniRingFraction(30_000L, 60_000L), 0.001f)
        assertEquals(1f, metrolistMiniRingFraction(90_000L, 60_000L), 0.001f)
        assertEquals(0f, metrolistMiniRingFraction(-5L, 60_000L), 0.001f)
        // Pill fits 320dp: ring cover + title + prev/play/next
        // touch targets, title keeps a readable minimum.
        assertTrue(metrolistMiniTitleWidthDp(320f) >= 72f)
        assertTrue(metrolistMiniTitleWidthDp(360f) >= 112f)
    }

    @Test
    fun frameBudgetStates() {
        // ytm-rs section 4: 0fps paused/hidden, ~60 only while a
        // lyric word fills, ~30 moving player, ~10 idle browse.
        assertEquals(0L, metrolistFrameIntervalMs(false, true, true))
        assertEquals(0L, metrolistFrameIntervalMs(true, false, true))
        assertEquals(16L, metrolistFrameIntervalMs(true, true, true))
        assertEquals(33L, metrolistFrameIntervalMs(true, true, false))
    }

    @Test
    fun landscapeUsesTwoPanesPortraitStacks() {
        assertTrue(metrolistIsLandscape(800f, 360f))
        assertFalse(metrolistIsLandscape(360f, 800f))
        assertFalse(metrolistIsLandscape(600f, 600f))
    }
}
