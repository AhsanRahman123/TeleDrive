package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc278 island slice (Note 83 + Notes 13-18, 30, 31, 56-62,
 * 66, 70, 76, 84): pure-logic pins for the fixes. Written red
 * first against vc277 behaviour.
 */
class Vc278IslandTest {

    // Note 57/9: card width can never squeeze customize into
    // an unusable column; a stored 55% migrates to the floor.
    @Test fun cardWidthFloorIsUsable() {
        assertEquals(
            80f,
            IslandSettings(cardWidthPercent = 55f)
                .clamped().cardWidthPercent,
            0.01f
        )
        val min = islandCardMetrics(
            screenWidthDp = 360f, screenHeightDp = 806f,
            cardMarginDp = 24f, cardWidthPercent = 55f,
            cardScalePercent = 60f, compact = false
        )
        assertTrue(
            "min card ${min.widthDp}dp too narrow for sliders",
            min.widthDp >= 240f
        )
    }

    // Note 61: card margin truly shrinks the card, full
    // margin on both sides at every width percent.
    @Test fun cardMarginShrinksCard() {
        val small = islandCardMetrics(
            360f, 806f, cardMarginDp = 10f,
            cardWidthPercent = 100f, cardScalePercent = 100f,
            compact = false
        )
        val big = islandCardMetrics(
            360f, 806f, cardMarginDp = 24f,
            cardWidthPercent = 100f, cardScalePercent = 100f,
            compact = false
        )
        assertEquals(28f, small.widthDp - big.widthDp, 0.01f)
        val halfSmall = islandCardMetrics(
            360f, 806f, cardMarginDp = 10f,
            cardWidthPercent = 80f, cardScalePercent = 100f,
            compact = false
        )
        val halfBig = islandCardMetrics(
            360f, 806f, cardMarginDp = 24f,
            cardWidthPercent = 80f, cardScalePercent = 100f,
            compact = false
        )
        assertEquals(28f, halfSmall.widthDp - halfBig.widthDp, 0.01f)
    }

    // Note 14/61: portrait card height cap leaves the screen
    // usable below the island band.
    @Test fun portraitCardHeightCapped() {
        val m = islandCardMetrics(
            360f, 806f, 12f, 100f, 100f, compact = false
        )
        assertTrue(m.maxHeightDp <= 520f)
    }

    // Note 59/17: liquid frost never makes text illegible;
    // lowest frost still mostly opaque, full frost solid.
    @Test fun liquidFrostKeepsTextReadable() {
        assertTrue(islandSurfaceAlpha(1f, 35f) >= 0.75f)
        assertEquals(1f, islandSurfaceAlpha(1f, 100f), 0.001f)
        // Element transparency still multiplies (not duplicate):
        // a half-transparent element stays half at full frost.
        assertEquals(0.5f, islandSurfaceAlpha(0.5f, 100f), 0.001f)
        // Frost highlight strengthens as opacity lowers.
        assertTrue(
            islandFrostHighlightAlpha(35f) >
                islandFrostHighlightAlpha(100f)
        )
    }

    // Note 60: colour handle centre tracks the finger exactly
    // (pick mapping and handle offset are inverses).
    @Test fun colourHandleCentreTracksFinger() {
        val width = 300f
        val handle = 26f
        for (x in listOf(13f, 75f, 150f, 225f, 287f)) {
            val fraction = islandPickerFraction(x, width, handle)
            val centre = islandPickerHandleOffset(
                fraction, width, handle
            ) + handle / 2f
            assertEquals(x, centre, 0.01f)
        }
        assertEquals(
            0f, islandPickerFraction(0f, width, handle), 0.001f
        )
        assertEquals(
            1f, islandPickerFraction(width, width, handle), 0.001f
        )
    }

    // Note 18/83: a slider that took the finger owns the whole
    // gesture; the body swipe stands down until release, even
    // when the slider registered after the gesture started.
    @Test fun sliderOwnsGestureUntilRelease() {
        val ownership = IslandGestureOwnership()
        ownership.onSliderDown(nowMillis = 1_000L)
        assertFalse(ownership.bodySwipeAllowed(gestureStartMillis = 900L))
        assertFalse(ownership.bodySwipeAllowed(gestureStartMillis = 1_100L))
        ownership.onSliderUp(nowMillis = 1_200L)
        assertTrue(ownership.bodySwipeAllowed(gestureStartMillis = 1_300L))
        // A swipe that started before the slider touch is the
        // slider's gesture, never a page flip.
        assertFalse(ownership.bodySwipeAllowed(gestureStartMillis = 900L))
    }

    // Note 84/54: island Next/Previous must not vanish the
    // media island. The advance records a pending pager target
    // for the full player to sync on return; with NO full
    // player on screen nothing consumes it, so it must not
    // suppress the island. With a full player on screen the
    // pending sync still hides the stale pill over its page.
    @Test fun islandSurvivesTrackChange() {
        val controller = com.drdisagree.teledrive.presentation
            .preview.BackgroundPlaybackController()
        val player = Any()
        fun parked(id: String, audio: Boolean) =
            com.drdisagree.teledrive.presentation.preview
                .BackgroundPlaybackController.ParkedPlayback(
                    fileId = id,
                    title = id,
                    isAudio = audio,
                    player = player,
                    isPlaying = { true },
                    currentPositionMs = { 0L },
                    durationMs = { 60_000L },
                    play = {},
                    pause = {},
                    release = {}
                )
        for (audio in listOf(true, false)) {
            controller.park(parked("a", audio), startService = false)
            assertTrue(controller.miniPlayerVisible(toggleOn = true))
            controller.noteAdvanceTransferred(
                player = player,
                fileId = "b",
                title = "b",
                pagerIndex = 1,
                parkedPlayback = parked("b", audio),
                backgroundToggleOn = false
            )
            // No full player: island stays, showing the new track.
            assertTrue(
                "island vanished after Next (audio=$audio)",
                controller.miniPlayerVisible(toggleOn = true)
            )
            assertEquals("b", controller.parked?.fileId)
            // Full player on screen syncing: pill stays hidden.
            controller.noteFullPlayerClaimed("b")
            assertFalse(controller.miniPlayerVisible(toggleOn = true))
            controller.noteFullPlayerGone("b")
            assertTrue(controller.miniPlayerVisible(toggleOn = true))
            controller.consumePendingPagerTarget()
        }
    }
}
