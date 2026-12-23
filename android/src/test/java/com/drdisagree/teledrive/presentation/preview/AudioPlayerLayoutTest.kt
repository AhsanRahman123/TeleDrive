package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc205 (report 84 note 1, building on the superseded vc204 work):
 * pins for the audio player's pure layout contract, updated
 * from the vc203 set for Pranto's two amendments: (A) no lyrics on
 * the main screen — the plan emits no LYRICS span; (B) the artwork
 * sits at a FIXED top position below a calculated TOP reserve
 * (status-bar inset + [AUDIO_TOP_RESERVE_DP]) — vc203 reserved
 * nothing at the top and the artwork card hid behind the preview
 * TopAppBar. Everything else from vc203 stands: fixed calculated
 * regions that cannot overlap, nothing compacted (the artwork edge
 * and every region height keep their exact vc203 values; vc257 adds
 * the fixed VOLUME region under seek, band 208 -> 256dp, and lets
 * the artwork region shrink only where the height cannot hold the
 * fixed sizes — landscape/split-screen — so controls never clip),
 * the video-family band order, note 13's
 * exact 8 chips in order, note 15's complete More-sheet set, and the
 * lyrics sync offset math.
 */
class AudioPlayerLayoutTest {

    // (vc204) calculated layout: top reserve + no overlap -------------

    @Test
    fun layoutPlanNeverOverlapsAtPhoneHeights() {
        // vc205 correction of the superseded vc204 pins: vc204 looped
        // 560/640dp here, where the fixed sizes CANNOT fit — artwork
        // bottom = 24 (inset) + 128 (reserve) + 300 (region) = 452dp
        // vs band top = height − 256 (vc257) — so those iterations
        // contradicted this test's own assertions by arithmetic. The
        // no-overlap guarantee holds at and above the calculated
        // floor (see layoutFitsExactlyAtTheCalculatedMinimumHeight);
        // real portrait phones sit well above it.
        for (height in listOf(720, 800, 900, 1000)) {
            val plan = audioLayoutPlan(screenHeightDp = height, statusBarInsetDp = 24)
            assertTrue("height $height: $plan", audioLayoutHasNoOverlap(plan))
            val artwork = plan.first { it.region == AudioLayoutRegion.ARTWORK }
            val chips = plan.first { it.region == AudioLayoutRegion.CHIPS }
            val transport = plan.first { it.region == AudioLayoutRegion.TRANSPORT }
            val seek = plan.first { it.region == AudioLayoutRegion.SEEK }
            val volume = plan.first { it.region == AudioLayoutRegion.VOLUME }
            // The artwork region starts at the FIXED top position:
            // status-bar inset + the top reserve — never at y=0.
            assertEquals(24 + AUDIO_TOP_RESERVE_DP, artwork.topDp)
            // The artwork region ends above the band: plain space
            // between the block and the band absorbs the difference,
            // never an element.
            assertTrue("height $height: $plan", artwork.bottomDp <= height - AUDIO_CONTROLS_BAND_DP)
            // The band's regions are gapless among themselves, with
            // only the band's own padding (half at each end) around
            // them.
            assertEquals(height - AUDIO_CONTROLS_BAND_DP + AUDIO_BAND_PADDING_DP / 2, chips.topDp)
            assertEquals(chips.bottomDp, transport.topDp)
            assertEquals(transport.bottomDp, seek.topDp)
            // vc257: the VOLUME region sits under seek, gapless.
            assertEquals(seek.bottomDp, volume.topDp)
            assertEquals(height - AUDIO_BAND_PADDING_DP / 2, volume.bottomDp)
        }
    }

    @Test
    fun layoutFitsExactlyAtTheCalculatedMinimumHeight() {
        // The floor is the sum of the three fixed vertical claims —
        // nothing compacted, only empty space above it.
        assertEquals(
            AUDIO_TOP_RESERVE_DP + AUDIO_ARTWORK_REGION_DP + AUDIO_CONTROLS_BAND_DP,
            AUDIO_LAYOUT_MIN_SCREEN_HEIGHT_DP
        )
        assertEquals(704, AUDIO_LAYOUT_MIN_SCREEN_HEIGHT_DP)
        // At exactly floor + inset, the artwork region's bottom touches
        // the band's top (zero empty space) and nothing overlaps.
        val exact = AUDIO_LAYOUT_MIN_SCREEN_HEIGHT_DP + 24
        assertTrue(audioLayoutFits(exact, statusBarInsetDp = 24))
        val plan = audioLayoutPlan(screenHeightDp = exact, statusBarInsetDp = 24)
        assertTrue(audioLayoutHasNoOverlap(plan))
        val artwork = plan.first { it.region == AudioLayoutRegion.ARTWORK }
        assertEquals(exact - AUDIO_CONTROLS_BAND_DP, artwork.bottomDp)
        // One dp below the floor the fixed sizes cannot all fit, and
        // the contract says so instead of pretending otherwise.
        assertTrue(!audioLayoutFits(exact - 1, statusBarInsetDp = 24))
    }

    @Test
    fun moreSheetListCapIsTheModalFraction() {
        // The audio More sheet's list cap: a modal overlay at most 70%
        // of the screen — never the ~90% vc203's sheet expanded to.
        assertTrue(AUDIO_MORE_SHEET_MAX_HEIGHT_FRACTION == 0.7f)
        assertTrue(AUDIO_MORE_SHEET_MAX_HEIGHT_FRACTION in 0.5f..0.8f)
    }

    @Test
    fun artworkTopIsExactlyTheTopReserveBelowTheStatusBar() {
        // No inset: the region starts exactly at the top reserve.
        val noInset = audioLayoutPlan(screenHeightDp = 800, statusBarInsetDp = 0)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        assertEquals(AUDIO_TOP_RESERVE_DP, noInset.topDp)
        // The reserve is the chrome the stage must clear: the preview
        // TopAppBar (64) + the controls' top action-row zone (64).
        assertEquals(128, AUDIO_TOP_RESERVE_DP)
        // The runtime inset ADDS to the reserve; it is never folded
        // into (or subtracted from) the constant.
        val withInset = audioLayoutPlan(screenHeightDp = 800, statusBarInsetDp = 24)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        assertEquals(AUDIO_TOP_RESERVE_DP + 24, withInset.topDp)
    }

    @Test
    fun planEmitsNoLyricsRegionOnTheMainScreen() {
        // Amendment A: lyrics live only in the lyrics section. The
        // main-screen plan is artwork + the band's three regions,
        // in that order, at every height.
        for (height in listOf(720, 800, 900)) {
            val plan = audioLayoutPlan(screenHeightDp = height, statusBarInsetDp = 24)
            assertEquals(
                listOf(
                    AudioLayoutRegion.ARTWORK,
                    AudioLayoutRegion.CHIPS,
                    AudioLayoutRegion.TRANSPORT,
                    AudioLayoutRegion.SEEK,
                    AudioLayoutRegion.VOLUME
                ),
                plan.map { it.region }
            )
        }
    }

    @Test
    fun bandHeightIsTheSumOfItsFixedRegions() {
        assertEquals(
            AUDIO_CHIPS_REGION_DP + AUDIO_TRANSPORT_REGION_DP +
                AUDIO_SEEK_REGION_DP + AUDIO_VOLUME_REGION_DP +
                AUDIO_BAND_PADDING_DP,
            AUDIO_CONTROLS_BAND_DP
        )
        // vc257: 52 + 80 + 56 + 48 (volume) + 20 padding.
        assertEquals(256, AUDIO_CONTROLS_BAND_DP)
        assertEquals(48, AUDIO_VOLUME_REGION_DP)
        val plan = audioLayoutPlan(screenHeightDp = 800, statusBarInsetDp = 24)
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
        assertEquals(
            AUDIO_VOLUME_REGION_DP,
            plan.first { it.region == AudioLayoutRegion.VOLUME }.heightDp
        )
    }

    @Test
    fun bandOrderIsThePreRedesignVideoFamilyOrder() {
        // Chips, transport, seek - the order the audio player had at
        // vc201 and the video player's family order (note 12).
        val plan = audioLayoutPlan(screenHeightDp = 800, statusBarInsetDp = 24)
        val bandRegions = plan.filter {
            it.region == AudioLayoutRegion.CHIPS ||
                it.region == AudioLayoutRegion.TRANSPORT ||
                it.region == AudioLayoutRegion.SEEK ||
                it.region == AudioLayoutRegion.VOLUME
        }.sortedBy { it.topDp }.map { it.region }
        assertEquals(
            listOf(
                AudioLayoutRegion.CHIPS,
                AudioLayoutRegion.TRANSPORT,
                AudioLayoutRegion.SEEK,
                AudioLayoutRegion.VOLUME
            ),
            bandRegions
        )
    }

    // (note 12f) one artwork form, one size - no compact ---------------

    @Test
    fun artworkRegionIsOneFixedSize() {
        // Exactly one artwork edge constant, and the region height
        // does not depend on screen height or inset — only its top
        // position shifts, by exactly the inset.
        val a = audioLayoutPlan(800, statusBarInsetDp = 0)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        val b = audioLayoutPlan(900, statusBarInsetDp = 24)
            .first { it.region == AudioLayoutRegion.ARTWORK }
        assertEquals(AUDIO_ARTWORK_REGION_DP, a.heightDp)
        assertEquals(AUDIO_ARTWORK_REGION_DP, b.heightDp)
        assertEquals(a.topDp + 24, b.topDp)
        // Nothing compacted: the artwork edge keeps its exact vc203 size.
        assertEquals(176, AUDIO_ARTWORK_DP)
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

    // (vc257) landscape / short-height artwork shrink ----------------

    @Test
    fun landscapePlanNeverOverlapsAndControlsKeepFullHeight() {
        // Phone landscape ~360dp tall: landscape top reserve (108) +
        // band (256) claim the whole height, so the artwork region
        // shrinks to zero instead of painting over the controls.
        // Every control region keeps its fixed height and the band
        // still ends at the bottom edge — all controls reachable.
        for (height in listOf(320, 360, 400, 480, 600)) {
            val plan = audioLayoutPlan(
                screenHeightDp = height,
                statusBarInsetDp = 0,
                landscape = true
            )
            assertTrue("height $height: $plan", audioLayoutHasNoOverlap(plan))
            val artwork = plan.first { it.region == AudioLayoutRegion.ARTWORK }
            // Top reserve, clamped to the band top on very short
            // panes so the spans stay sequential.
            assertEquals(
                minOf(AUDIO_TOP_RESERVE_LANDSCAPE_DP, height - AUDIO_CONTROLS_BAND_DP),
                artwork.topDp
            )
            assertTrue(
                "height $height: $plan",
                artwork.bottomDp <= height - AUDIO_CONTROLS_BAND_DP
            )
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
            val volume = plan.first { it.region == AudioLayoutRegion.VOLUME }
            assertEquals(AUDIO_VOLUME_REGION_DP, volume.heightDp)
            assertEquals(height - AUDIO_BAND_PADDING_DP / 2, volume.bottomDp)
        }
        // Exactly 360: no room for artwork at all, band top at 104,
        // clear of the compact landscape tray zone.
        val phone = audioLayoutPlan(360, statusBarInsetDp = 0, landscape = true)
        assertEquals(
            0,
            phone.first { it.region == AudioLayoutRegion.ARTWORK }.heightDp
        )
        assertEquals(
            104,
            phone.first { it.region == AudioLayoutRegion.CHIPS }.topDp -
                AUDIO_BAND_PADDING_DP / 2
        )
    }

    @Test
    fun artworkShrinksOnlyBelowTheFullFitHeight() {
        // Full region/card whenever the height allows (portrait).
        assertEquals(AUDIO_ARTWORK_REGION_DP, audioArtworkRegionDp(320))
        assertEquals(AUDIO_ARTWORK_REGION_DP, audioArtworkRegionDp(900))
        assertEquals(AUDIO_ARTWORK_DP, audioArtworkCardDp(320))
        // vc257 hunter fix: the text reserve is 144dp (the real
        // title/artist/album block), not the old under-counted
        // 124dp; the card is still the full 176dp at full region.
        assertEquals(144, AUDIO_ARTWORK_TEXT_RESERVE_DP)
        // Card gives up height first; text reserve is kept.
        assertEquals(250, audioArtworkRegionDp(250))
        assertEquals(106, audioArtworkCardDp(250))
        assertEquals(0, audioArtworkCardDp(144))
        assertEquals(0, audioArtworkRegionDp(-40))
        assertEquals(0, audioArtworkCardDp(0))
        // Compact text below 200, hidden below the minimum region.
        assertTrue(audioArtworkCompact(199))
        assertTrue(!audioArtworkCompact(200))
        assertTrue(AUDIO_ARTWORK_MIN_REGION_DP in 1 until AUDIO_ARTWORK_COMPACT_REGION_DP)
        // Portrait short pane also shrinks instead of overlapping.
        val short = audioLayoutPlan(560, statusBarInsetDp = 24)
        assertTrue(audioLayoutHasNoOverlap(short))
        assertEquals(
            560 - AUDIO_CONTROLS_BAND_DP - 24 - AUDIO_TOP_RESERVE_DP,
            short.first { it.region == AudioLayoutRegion.ARTWORK }.heightDp
        )
    }

    // (vc257) volume companions --------------------------------------

    @Test
    fun unmuteRestoresPreviousVolumeNeverForcedFull() {
        assertEquals(0.35f, unmutedVolume(0.35f), 0.0001f)
        assertEquals(1f, unmutedVolume(1f), 0.0001f)
        // Muted from the start: no previous level, full is the fallback.
        assertEquals(1f, unmutedVolume(0f), 0.0001f)
        assertEquals(1f, unmutedVolume(-1f), 0.0001f)
        assertEquals(1f, unmutedVolume(2f), 0.0001f)
        assertTrue(volumeIsMuted(0f))
        assertTrue(!volumeIsMuted(0.5f))
        assertEquals("0%", volumePercentLabel(0f))
        assertEquals("35%", volumePercentLabel(0.35f))
        assertEquals("100%", volumePercentLabel(1f))
        assertEquals("100%", volumePercentLabel(1.4f))
    }
}
