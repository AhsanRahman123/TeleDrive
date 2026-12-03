package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc203 (report 82 notes 12–15): pins for the RESTORED audio player's
 * pure layout contract. This file REPLACES the vc202 W8 redesign pins
 * (band order seek→transport→chips, the surface Repeat cycle, the
 * compact artwork form) — declared reason: Pranto rejected the
 * redesign outright (report 82 notes 4 + 12, "I don't need any
 * fucking redesign"), so the decisions those pins protected no longer
 * exist. What is pinned instead is his ruling: fixed calculated
 * regions that cannot overlap, the video-family band order, note 13's
 * exact 8 chips in order, note 15's complete More-sheet set, one
 * artwork size (no compact form), and the lyrics sync offset math.
 */
class AudioPlayerLayoutTest {

    // (note 12e) calculated layout: no region overlaps another --------

    @Test
    fun layoutPlanNeverOverlapsAtPhoneHeightsWithLyrics() {
        for (height in listOf(560, 640, 720, 800, 900)) {
            val plan = audioLayoutPlan(screenHeightDp = height, lyricsShown = true)
            assertTrue("height $height: $plan", audioLayoutHasNoOverlap(plan))
            val sorted = plan.sortedBy { it.topDp }
            // Stage regions are gapless (artwork -> lyrics); the band's
            // regions are gapless among themselves, with only the band's
            // own padding (half at each end) between lyrics and chips.
            val lyrics = plan.first { it.region == AudioLayoutRegion.LYRICS }
            val chips = plan.first { it.region == AudioLayoutRegion.CHIPS }
            val transport = plan.first { it.region == AudioLayoutRegion.TRANSPORT }
            val seek = plan.first { it.region == AudioLayoutRegion.SEEK }
            assertEquals(AUDIO_ARTWORK_REGION_DP, lyrics.topDp)
            assertEquals(lyrics.bottomDp + AUDIO_BAND_PADDING_DP / 2, chips.topDp)
            assertEquals(chips.bottomDp, transport.topDp)
            assertEquals(transport.bottomDp, seek.topDp)
            // The seek row ends one half-padding above the screen's
            // bottom edge - i.e. the band's fixed total fills the rest.
            assertEquals(height - AUDIO_BAND_PADDING_DP / 2, sorted.last().bottomDp)
        }
    }

    @Test
    fun layoutPlanNeverOverlapsWithoutLyrics() {
        val plan = audioLayoutPlan(screenHeightDp = 800, lyricsShown = false)
        assertTrue(audioLayoutHasNoOverlap(plan))
        assertTrue(plan.none { it.region == AudioLayoutRegion.LYRICS })
        assertEquals(800 - AUDIO_BAND_PADDING_DP / 2, plan.maxOf { it.bottomDp })
    }

    @Test
    fun lyricsRegionGetsAllStageHeightBetweenArtworkAndBand() {
        val plan = audioLayoutPlan(screenHeightDp = 800, lyricsShown = true)
        val lyrics = plan.first { it.region == AudioLayoutRegion.LYRICS }
        assertEquals(AUDIO_ARTWORK_REGION_DP, lyrics.topDp)
        assertEquals(800 - AUDIO_CONTROLS_BAND_DP - AUDIO_ARTWORK_REGION_DP, lyrics.heightDp)
        assertTrue(lyrics.heightDp >= AUDIO_LYRICS_MIN_DP)
    }

    @Test
    fun bandHeightIsTheSumOfItsFixedRegions() {
        assertEquals(
            AUDIO_CHIPS_REGION_DP + AUDIO_TRANSPORT_REGION_DP +
                AUDIO_SEEK_REGION_DP + AUDIO_BAND_PADDING_DP,
            AUDIO_CONTROLS_BAND_DP
        )
        val plan = audioLayoutPlan(screenHeightDp = 800, lyricsShown = true)
        assertEquals(
            AUDIO_CHIPS_REGION_DP,
            plan.first { it.region == AudioLayoutRegion.CHIPS }.heightDp
        )
        assertEquals(
            AUDIO_TRANSPORT_REGION_DP,
            plan.first { it.region == AudioLayoutRegion.TRANSPORT }.heightDp
        )
        assertEquals(
            AUDIO_SEEK_REGION_DP,
            plan.first { it.region == AudioLayoutRegion.SEEK }.heightDp
        )
    }

    @Test
    fun bandOrderIsThePreRedesignVideoFamilyOrder() {
        // Chips, transport, seek - the order the audio player had at
        // vc201 and the video player's family order (note 12).
        val plan = audioLayoutPlan(screenHeightDp = 800, lyricsShown = true)
        val bandRegions = plan.filter {
            it.region == AudioLayoutRegion.CHIPS ||
                it.region == AudioLayoutRegion.TRANSPORT ||
                it.region == AudioLayoutRegion.SEEK
        }.sortedBy { it.topDp }.map { it.region }
        assertEquals(
            listOf(
                AudioLayoutRegion.CHIPS,
                AudioLayoutRegion.TRANSPORT,
                AudioLayoutRegion.SEEK
            ),
            bandRegions
        )
    }

    // (note 12f) one artwork form, one size - no compact ---------------

    @Test
    fun artworkRegionIsOneFixedSize() {
        // There is exactly one artwork edge constant and the region
        // height does not depend on lyrics presence.
        val withLyrics = audioLayoutPlan(800, lyricsShown = true)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        val without = audioLayoutPlan(800, lyricsShown = false)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        assertEquals(withLyrics, without)
        assertEquals(AUDIO_ARTWORK_REGION_DP, withLyrics.heightDp)
        assertTrue(AUDIO_ARTWORK_DP in 1 until AUDIO_ARTWORK_REGION_DP)
    }

    // (note 13) the scrollable row: exactly these 8, in this order -----

    @Test
    fun chipRowIsExactlyNote13InOrder() {
        assertEquals(
            listOf(
                AudioChip.LYRICS,
                AudioChip.TIMER,
                AudioChip.SHUFFLE,
                AudioChip.REPEAT_ALL,
                AudioChip.REPEAT_ONE,
                AudioChip.PLAYBACK_SPEED,
                AudioChip.VOLUME,
                AudioChip.BACKGROUND_PLAYBACK
            ),
            audioChipOrder()
        )
        assertEquals(8, audioChipOrder().size)
        assertEquals(8, audioChipOrder().distinct().size)
    }

    // (notes 14-15) the More sheet: every setting, approved set --------

    @Test
    fun moreSheetIsExactlyNote15InOrder() {
        assertEquals(
            listOf(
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
            ),
            audioMoreSheetEntries()
        )
        assertEquals(12, audioMoreSheetEntries().distinct().size)
    }

    // (note 15) lyrics sync offset math --------------------------------

    @Test
    fun syncOffsetShiftsDisplayPositionAndSeekInversely() {
        assertEquals(10_500L, lyricsDisplayPositionMs(10_000L, 500L))
        assertEquals(9_500L, lyricsDisplayPositionMs(10_000L, -500L))
        assertEquals(0L, lyricsDisplayPositionMs(100L, -500L))
        // A tap on a line seeks so the line lands current under the offset.
        assertEquals(9_500L, lyricsSeekPositionMs(10_000L, 500L))
        assertEquals(10_500L, lyricsSeekPositionMs(10_000L, -500L))
        assertEquals(0L, lyricsSeekPositionMs(100L, 500L))
        // Round trip: display position at the seek target is the line time.
        assertEquals(
            12_000L,
            lyricsDisplayPositionMs(lyricsSeekPositionMs(12_000L, 700L), 700L)
        )
    }

    @Test
    fun syncOffsetClampsAndLabels() {
        assertEquals(LYRICS_SYNC_OFFSET_MAX_MS, clampLyricsSyncOffsetMs(999_999L))
        assertEquals(LYRICS_SYNC_OFFSET_MIN_MS, clampLyricsSyncOffsetMs(-999_999L))
        assertEquals(250L, clampLyricsSyncOffsetMs(250L))
        assertEquals("0.0s", lyricsSyncOffsetLabel(0L))
        assertEquals("+0.5s", lyricsSyncOffsetLabel(500L))
        assertEquals("-1.2s", lyricsSyncOffsetLabel(-1_200L))
        assertEquals("+2.0s", lyricsSyncOffsetLabel(2_000L))
    }
}
