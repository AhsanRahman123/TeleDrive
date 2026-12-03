package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc200 Item 8: the background-playback controller's pure state
 * decisions, driven through a fake player handle — park on leave only
 * under the master toggle and only when no newer player took over;
 * mini-player visibility is toggle + parked + no-full-player; reclaim
 * hands the same handle back to the same file's player; turning the
 * toggle off (stopParked) releases.
 */
class BackgroundPlaybackTest {

    private class FakeHandle {
        var playing = true
        var released = false
        fun parked(fileId: String, title: String = fileId): BackgroundPlaybackController.ParkedPlayback =
            BackgroundPlaybackController.ParkedPlayback(
                fileId = fileId,
                title = title,
                isAudio = true,
                player = this,
                isPlaying = { playing },
                play = { playing = true },
                pause = { playing = false },
                release = { released = true; playing = false }
            )
    }

    @Test
    fun parkPolicyRequiresToggleOnAndNoNewerPlayer() {
        assertTrue(BackgroundPlaybackPolicy.shouldParkOnLeave(toggleOn = true, supersededByNewerPlayer = false))
        assertFalse(BackgroundPlaybackPolicy.shouldParkOnLeave(toggleOn = false, supersededByNewerPlayer = false))
        assertFalse(BackgroundPlaybackPolicy.shouldParkOnLeave(toggleOn = true, supersededByNewerPlayer = true))
        assertFalse(BackgroundPlaybackPolicy.shouldParkOnLeave(toggleOn = false, supersededByNewerPlayer = true))
    }

    @Test
    fun miniPlayerVisibilityPredicate() {
        assertTrue(
            BackgroundPlaybackPolicy.miniPlayerVisible(
                toggleOn = true, hasParkedPlayback = true, fullPlayerOnScreen = false
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.miniPlayerVisible(
                toggleOn = false, hasParkedPlayback = true, fullPlayerOnScreen = false
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.miniPlayerVisible(
                toggleOn = true, hasParkedPlayback = false, fullPlayerOnScreen = false
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.miniPlayerVisible(
                toggleOn = true, hasParkedPlayback = true, fullPlayerOnScreen = true
            )
        )
    }

    @Test
    fun leavingWithToggleOnParksAndReclaimReturnsTheSameHandle() {
        val controller = BackgroundPlaybackController()
        val handle = FakeHandle()
        controller.noteFullPlayerStarted("file-a")
        assertTrue(controller.shouldParkOnLeave("file-a", toggleOn = true))
        controller.park(handle.parked("file-a"))
        controller.noteFullPlayerGone("file-a")

        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertFalse(controller.miniPlayerVisible(toggleOn = false))

        val reclaimed = controller.reclaim("file-a")
        assertSame(handle, reclaimed?.player)
        assertNull(controller.parked)
        assertFalse(handle.released)
    }

    @Test
    fun leavingWithToggleOffDoesNotPark() {
        val controller = BackgroundPlaybackController()
        controller.noteFullPlayerStarted("file-a")
        assertFalse(controller.shouldParkOnLeave("file-a", toggleOn = false))
    }

    @Test
    fun aNewerPlayerSupersedesTheParkDecision() {
        val controller = BackgroundPlaybackController()
        controller.noteFullPlayerStarted("file-a")
        controller.noteFullPlayerStarted("file-b") // pager swipe: B took over
        assertFalse(controller.shouldParkOnLeave("file-a", toggleOn = true))
        assertTrue(controller.shouldParkOnLeave("file-b", toggleOn = true))
    }

    @Test
    fun startingADifferentFileStopsTheParkedOne() {
        val controller = BackgroundPlaybackController()
        val handleA = FakeHandle()
        controller.noteFullPlayerStarted("file-a")
        controller.park(handleA.parked("file-a"))
        controller.noteFullPlayerGone("file-a")

        controller.noteFullPlayerStarted("file-b")
        assertTrue(handleA.released)
        assertNull(controller.parked)
    }

    @Test
    fun stopParkedReleasesAndHidesTheMiniPlayer() {
        val controller = BackgroundPlaybackController()
        val handle = FakeHandle()
        controller.park(handle.parked("file-a"))
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        controller.stopParked()
        assertTrue(handle.released)
        assertNull(controller.parked)
        assertFalse(controller.miniPlayerVisible(toggleOn = true))
    }

    @Test
    fun parkingASecondTrackReleasesTheFirst() {
        val controller = BackgroundPlaybackController()
        val first = FakeHandle()
        val second = FakeHandle()
        controller.park(first.parked("file-a"))
        controller.park(second.parked("file-b"))
        assertTrue(first.released)
        assertFalse(second.released)
        assertEquals("file-b", controller.parked?.fileId)
    }

    @Test
    fun reclaimForAnotherFileReturnsNullAndKeepsTheParkedTrack() {
        val controller = BackgroundPlaybackController()
        val handle = FakeHandle()
        controller.park(handle.parked("file-a"))
        assertNull(controller.reclaim("file-b"))
        assertEquals("file-a", controller.parked?.fileId)
        assertFalse(handle.released)
    }
}
