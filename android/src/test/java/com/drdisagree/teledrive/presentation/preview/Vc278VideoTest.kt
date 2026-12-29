package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.island.IslandSwipeAction
import com.drdisagree.teledrive.presentation.island.IslandSwipeZone
import com.drdisagree.teledrive.presentation.island.islandSwipeAction
import com.drdisagree.teledrive.presentation.island.islandVideoBoxDp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc278 VIDEO slice never-repeat rows: Notes 7/54 (island
 * next/prev vanish), 8/53 (unknown-duration display + poster
 * hold), 34 (oversized video card), 55 (swipe map), 46
 * (Casual (Comic) subtitle font). Written red first against
 * the vc277 base.
 */
class Vc278VideoTest {

    private fun controller(): BackgroundPlaybackController =
        BackgroundPlaybackController(
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

    private fun parked(
        fileId: String,
        player: Any,
        isAudio: Boolean = false,
        onRelease: () -> Unit = {}
    ): BackgroundPlaybackController.ParkedPlayback =
        BackgroundPlaybackController.ParkedPlayback(
            fileId = fileId,
            title = fileId,
            isAudio = isAudio,
            player = player,
            isPlaying = { true },
            play = {},
            pause = {},
            release = onRelease,
            currentPositionMs = { 3_000L },
            durationMs = { 14_000L }
        )

    // ---- Notes 7/54: island advance never vanishes media ----

    @Test
    fun `island advance keeps island visible with next item`() {
        val controller = controller()
        val player = Any()
        controller.park(parked("vid1", player), startService = false)
        // No full player: this advance came from the island.
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "vid2",
            title = "vid2",
            pagerIndex = 1,
            parkedPlayback = parked("vid2", player),
            backgroundToggleOn = true
        )
        assertEquals("vid2", controller.parked?.fileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        // No pager exists to sync, so nothing may stay pending.
        assertNull(controller.pendingPagerFileId)
    }

    @Test
    fun `island audio next and previous keep media in island`() {
        // Note 84: audio AND video island next/prev vanished.
        val controller = controller()
        val player = Any()
        controller.park(
            parked("song1", player, isAudio = true),
            startService = false
        )
        controller.noteAdvanceTransferred(
            player = player, fileId = "song2", title = "song2",
            pagerIndex = 1,
            parkedPlayback = parked("song2", player, isAudio = true),
            backgroundToggleOn = true
        )
        assertEquals("song2", controller.parked?.fileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        controller.noteAdvanceTransferred(
            player = player, fileId = "song1", title = "song1",
            pagerIndex = 0,
            parkedPlayback = parked("song1", player, isAudio = true),
            backgroundToggleOn = true
        )
        assertEquals("song1", controller.parked?.fileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertNull(controller.pendingPagerFileId)
    }

    @Test
    fun `notification tap destination opens inside player`() {
        // Note 85 proof rows (unit): audio + video file ids map
        // to the preview destination; nothing playing = no
        // destination. Cold/background/locked are device rows.
        assertEquals(
            "preview:song1",
            playbackNotificationDestination("song1")
        )
        assertEquals(
            "preview:vid9",
            playbackNotificationDestination("vid9")
        )
        assertNull(playbackNotificationDestination(null))
        assertNull(playbackNotificationDestination("  "))
    }

    @Test
    fun `full player advance still hides stale pill until sync`() {
        val controller = controller()
        val player = Any()
        controller.park(parked("vid1", player), startService = false)
        controller.noteFullPlayerClaimed("vid1")
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "vid2",
            title = "vid2",
            pagerIndex = 1,
            parkedPlayback = parked("vid2", player),
            backgroundToggleOn = true
        )
        assertFalse(controller.miniPlayerVisible(toggleOn = true))
        controller.consumePendingPagerTarget()
        controller.noteFullPlayerGone("vid1")
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
    }

    @Test
    fun `island advance to non-media keeps playback and island`() {
        val controller = controller()
        val player = Any()
        var released = false
        controller.park(
            parked("song1", player, isAudio = true) { released = true },
            startService = false
        )
        controller.noteAdvanceNotAudio(player, 1, "doc.pdf")
        assertEquals("song1", controller.parked?.fileId)
        assertFalse(released)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertNull(controller.pendingPagerFileId)
        // The reason is surfaced in words, never a silent vanish.
        assertTrue(
            controller.advanceNotice?.contains("doc.pdf") == true
        )
    }

    @Test
    fun `island resolve timeout keeps island visible`() {
        val controller = controller()
        val player = Any()
        controller.park(parked("vid1", player), startService = false)
        controller.noteAdvanceResolveTimedOut(1, "vid2")
        assertEquals("vid1", controller.parked?.fileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertNull(controller.pendingPagerFileId)
        assertTrue(controller.advanceNotice != null)
    }

    @Test
    fun `canAdvance mirrors request guards queue membership`() {
        val controller = controller()
        val player = Any()
        controller.park(parked("foreign", player), startService = false)
        controller.registerAdvanceHandler(
            QueueAdvanceHandler(
                queueFileIds = setOf("vid1", "vid2"),
                currentFileId = { "vid1" },
                advance = { AdvanceOutcome.ADVANCED },
                hasNext = { true },
                hasPrevious = { true }
            )
        )
        // requestAdvance would return IGNORED for this identity,
        // so the button must not read pressable.
        assertFalse(controller.canAdvanceNext())
        assertFalse(controller.canAdvancePrevious())
        assertEquals(
            AdvanceRequestResult.IGNORED, controller.requestNext()
        )
    }

    @Test
    fun `failed outcome surfaces notice and keeps media`() {
        val controller = controller()
        val player = Any()
        controller.park(parked("vid1", player), startService = false)
        controller.registerAdvanceHandler(
            QueueAdvanceHandler(
                queueFileIds = setOf("vid1", "vid2"),
                currentFileId = { "vid1" },
                advance = { AdvanceOutcome.FAILED },
                hasNext = { true },
                hasPrevious = { true }
            )
        )
        assertEquals(
            AdvanceRequestResult.ACCEPTED, controller.requestNext()
        )
        assertEquals("vid1", controller.parked?.fileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertTrue(controller.advanceNotice != null)
    }

    @Test
    fun `foreign pending does not freeze queue sync`() {
        assertFalse(
            pendingPagerBelongsToQueue("other", setOf("a", "b"))
        )
        assertTrue(
            pendingPagerBelongsToQueue("a", setOf("a", "b"))
        )
        assertFalse(pendingPagerBelongsToQueue(null, setOf("a")))
    }

    // ---- Notes 8/53: unknown-duration display math ----

    @Test
    fun `deep resume unknown duration never reads minus zero`() {
        // 2:08:29 resume, duration not yet known (TIME_UNSET).
        val display = videoSeekDisplay(
            positionMs = 7_709_000L,
            rawDurationMs = -9_223_372_036_854_775_807L
        )
        assertFalse(display.enabled)
        assertEquals(0f, display.fraction, 0.001f)
        assertEquals("--:--", display.remainingLabel)
        assertEquals("--:--", display.totalLabel)
        assertEquals(7_709_000L, display.shownMs)
    }

    @Test
    fun `duration landing corrects fraction and remaining`() {
        // 2:08:29 of 6:57:49 -> ~30.7%, remaining -4:49:20.
        val display = videoSeekDisplay(
            positionMs = 7_709_000L,
            rawDurationMs = 25_069_000L
        )
        assertTrue(display.enabled)
        assertEquals(0.3075f, display.fraction, 0.001f)
        assertEquals("-4:49:20", display.remainingLabel)
        assertEquals("6:57:49", display.totalLabel)
    }

    @Test
    fun `zero duration at zero position is unknown not zero total`() {
        val display = videoSeekDisplay(0L, 0L)
        assertFalse(display.enabled)
        assertEquals("--:--", display.totalLabel)
        assertEquals("--:--", display.remainingLabel)
        assertEquals(0f, display.fraction, 0.001f)
    }

    @Test
    fun `poster holds until first frame and on ended`() {
        assertTrue(
            videoPosterVisible(
                sized = true, firstFrameRendered = false,
                ended = false, failed = false
            )
        )
        assertFalse(
            videoPosterVisible(
                sized = true, firstFrameRendered = true,
                ended = false, failed = false
            )
        )
        assertTrue(
            videoPosterVisible(
                sized = true, firstFrameRendered = true,
                ended = true, failed = false
            )
        )
        assertFalse(
            videoPosterVisible(
                sized = false, firstFrameRendered = false,
                ended = false, failed = true
            )
        )
    }

    // ---- Note 34: compact video card box ----

    @Test
    fun `video box compact at every aspect and scale`() {
        // S23 portrait card inner width ~304dp.
        val portrait = islandVideoBoxDp(
            maxWidthDp = 304f, aspect = 9f / 16f,
            scalePercent = 100f, compact = false
        )
        assertTrue("portrait height ${portrait.second}",
            portrait.second <= 132f)
        assertTrue(portrait.first <= 304f)
        val landscapeClip = islandVideoBoxDp(
            maxWidthDp = 304f, aspect = 16f / 9f,
            scalePercent = 100f, compact = false
        )
        assertTrue(landscapeClip.second <= 132f)
        // Card size setting really shrinks the video box.
        val small = islandVideoBoxDp(
            maxWidthDp = 304f, aspect = 16f / 9f,
            scalePercent = 60f, compact = false
        )
        assertTrue(small.second < landscapeClip.second)
        // Landscape phone (compact): box fits the 252dp cap rows.
        val compact = islandVideoBoxDp(
            maxWidthDp = 500f, aspect = 16f / 9f,
            scalePercent = 100f, compact = true
        )
        assertTrue("compact height ${compact.second}",
            compact.second <= 84f)
        // Aspect is preserved, never stretched.
        assertEquals(
            16f / 9f, landscapeClip.first / landscapeClip.second,
            0.01f
        )
    }

    // ---- Note 55: swipe map ----

    @Test
    fun `swipe map pill and body switch page track switches item`() {
        // Pill sideways: media <-> transfers.
        assertEquals(
            IslandSwipeAction.PAGE_FORWARD,
            islandSwipeAction(IslandSwipeZone.PILL, -120f, 10f)
        )
        assertEquals(
            IslandSwipeAction.PAGE_BACK,
            islandSwipeAction(IslandSwipeZone.PILL, 120f, 10f)
        )
        assertEquals(
            IslandSwipeAction.HIDE,
            islandSwipeAction(IslandSwipeZone.PILL, 5f, -80f)
        )
        assertEquals(
            IslandSwipeAction.EXPAND,
            islandSwipeAction(IslandSwipeZone.PILL, 5f, 80f)
        )
        // Card body sideways: media <-> transfers.
        assertEquals(
            IslandSwipeAction.PAGE_FORWARD,
            islandSwipeAction(IslandSwipeZone.CARD_BODY, -120f, 10f)
        )
        assertEquals(
            IslandSwipeAction.COLLAPSE,
            islandSwipeAction(IslandSwipeZone.CARD_BODY, 5f, -80f)
        )
        // Artwork/title/video sideways: next / previous item.
        assertEquals(
            IslandSwipeAction.NEXT,
            islandSwipeAction(IslandSwipeZone.TRACK, -120f, 10f)
        )
        assertEquals(
            IslandSwipeAction.PREVIOUS,
            islandSwipeAction(IslandSwipeZone.TRACK, 120f, 10f)
        )
        // Small or diagonal drags do nothing.
        assertEquals(
            IslandSwipeAction.NONE,
            islandSwipeAction(IslandSwipeZone.TRACK, -30f, 5f)
        )
        assertEquals(
            IslandSwipeAction.NONE,
            islandSwipeAction(IslandSwipeZone.TRACK, -100f, 90f)
        )
    }

    // ---- Note 46: Casual (Comic) subtitle font ----

    @Test
    fun `casual comic is a bundled labelled subtitle font`() {
        val options = subtitleFontOptions()
        val casualComic = options.firstOrNull {
            it.first == CASUAL_COMIC_FONT_ID
        }
        assertEquals("Casual (Comic)", casualComic?.second)
        // The old device-dependent casual stays available.
        assertTrue(options.any { it.first == "casual" })
        assertTrue(isCasualComicFont(CASUAL_COMIC_FONT_ID))
        assertFalse(isCasualComicFont("casual"))
        // Remembered value survives the store round-trip shape:
        // normalization never rewrites the font id.
        assertEquals(
            CASUAL_COMIC_FONT_ID,
            SubtitleAppearance(
                useSystemDefaults = false,
                fontFamily = CASUAL_COMIC_FONT_ID
            ).normalized().fontFamily
        )
    }
}
