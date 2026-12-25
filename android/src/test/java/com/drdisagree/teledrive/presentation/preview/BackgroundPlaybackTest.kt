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

    /**
     * vc265 video-switch regression (2026-12-25 field recording):
     * switching A -> B inside the full player settled on B while B's
     * content was still resolving, so B's MediaPlayer had not run
     * noteFullPlayerStarted(B) yet. A's page then disposed with
     * fullPlayerFileId still A, parked A, and the floating window
     * appeared over B's white "Opening…" page. The viewer now claims
     * the switch target the moment the pager moves to it
     * (noteFullPlayerClaimed), before the old page disposes: A is
     * superseded (released, never parked), no floating/mini shows
     * while B resolves, and B itself still parks on a deliberate
     * Back once it is playing.
     */
    @Test
    fun switchClaimSupersedesOldPlayerBeforeTargetResolves() {
        val controller = BackgroundPlaybackController()
        val handleA = FakeHandle()
        controller.noteFullPlayerStarted("file-a")

        // Pager moves to B; B content still resolving (no player yet).
        controller.noteFullPlayerClaimed("file-b")
        assertEquals("file-b", controller.fullPlayerFileId)
        assertFalse(
            "switched-away player must release, never park",
            controller.shouldParkOnLeave("file-a", toggleOn = true)
        )
        assertNull(controller.parked)
        assertFalse(
            "no floating window over the resolving switch target",
            FloatingWindowPolicy.shouldFloat(
                floatingWindowOn = true,
                backgroundPlayOn = true,
                hasParkedPlayback = controller.parked != null,
                parkedIsAudio = false,
                fullPlayerOnScreen = controller.fullPlayerFileId != null
            )
        )
        assertFalse(controller.miniPlayerVisible(toggleOn = true))

        // Repeated switches keep superseding; only the latest
        // target may park on a deliberate leave.
        controller.noteFullPlayerClaimed("file-c")
        assertFalse(controller.shouldParkOnLeave("file-b", toggleOn = true))
        controller.noteFullPlayerClaimed("file-b")
        assertFalse(controller.shouldParkOnLeave("file-c", toggleOn = true))
        assertTrue(controller.shouldParkOnLeave("file-b", toggleOn = true))

        // A stale page disposing must not clear the live claim.
        controller.noteFullPlayerGone("file-a")
        assertEquals("file-b", controller.fullPlayerFileId)
        // Back while B still resolving: claim clears, nothing parked,
        // no floating window is conjured over the listing.
        controller.noteFullPlayerGone("file-b")
        assertNull(controller.fullPlayerFileId)
        assertNull(controller.parked)
        assertFalse(handleA.released)
    }

    @Test
    fun expandClaimHidesFloatingWithoutStoppingParkedPlayer() {
        // Re-expand: the viewer claims the parked file before its
        // content resolves, so the floating window hides at once
        // instead of overlaying the Opening/black frame, while the
        // parked player itself survives for reclaim. Back during
        // that resolve clears the claim and the floating window
        // legitimately returns over the listing.
        val controller = BackgroundPlaybackController()
        val handle = FakeHandle()
        controller.noteFullPlayerStarted("file-a")
        controller.park(handle.parked("file-a"))
        controller.noteFullPlayerGone("file-a")
        assertTrue(controller.miniPlayerVisible(toggleOn = true))

        controller.noteFullPlayerClaimed("file-a")
        assertFalse(controller.miniPlayerVisible(toggleOn = true))
        assertFalse(handle.released)
        assertEquals("file-a", controller.parked?.fileId)

        // Back before resolve: floating returns, player untouched.
        controller.noteFullPlayerGone("file-a")
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertFalse(handle.released)

        // Expand again and let it land: reclaim hands back the
        // same handle, still unreleased.
        controller.noteFullPlayerClaimed("file-a")
        val reclaimed = controller.reclaim("file-a")
        assertSame(handle, reclaimed?.player)
        assertFalse(handle.released)
    }

    @Test
    fun claimForAnotherFileKeepsParkedUntilItsPlayerStarts() {
        // Opening B from the listing while A floats: the claim hides
        // the floating window during B's resolve but does not stop
        // A — Back during resolve returns to floating A. Only B's
        // player actually starting is the genuine move-on.
        val controller = BackgroundPlaybackController()
        val handleA = FakeHandle()
        controller.park(handleA.parked("file-a"))

        controller.noteFullPlayerClaimed("file-b")
        assertFalse(handleA.released)
        assertFalse(controller.miniPlayerVisible(toggleOn = true))

        controller.noteFullPlayerGone("file-b")
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertFalse(handleA.released)

        controller.noteFullPlayerClaimed("file-b")
        controller.noteFullPlayerStarted("file-b")
        assertTrue(handleA.released)
        assertNull(controller.parked)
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
    fun floatingWindowSessionSurvivesParkExpandBackAndResetsOnClose() {
        // vc238: pinch/drag size+spot survive park -> expand
        // (reclaim) -> Back (park again); closing resets to default.
        val controller = BackgroundPlaybackController()
        val handle = FakeHandle()
        controller.park(handle.parked("file-a"))
        controller.floatingWidthFraction = 0.92f
        controller.floatingXDp = 20f
        controller.floatingYDp = 120f

        // Expand: reclaim hands the player back; session state stays.
        val reclaimed = controller.reclaim("file-a")
        assertEquals("file-a", reclaimed?.fileId)
        assertEquals(0.92f, controller.floatingWidthFraction)
        assertEquals(20f, controller.floatingXDp)
        assertEquals(120f, controller.floatingYDp)

        // Back again: park the same playback; still remembered.
        controller.park(handle.parked("file-a"))
        assertEquals(0.92f, controller.floatingWidthFraction)

        // Close: session resets, next video starts at default.
        controller.stopParked()
        assertNull(controller.floatingWidthFraction)
        assertNull(controller.floatingXDp)
        assertNull(controller.floatingYDp)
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

    // ---- vc258: foreground-service decisions ----

    private class FakeStarter : PlaybackServiceStarter {
        var starts = 0
        var stops = 0
        override fun start(title: String, isAudio: Boolean) { starts++ }
        override fun stop() { stops++ }
    }

    private fun activePlayback(
        fileId: String = "file-a"
    ): BackgroundPlaybackController.ActivePlayback =
        BackgroundPlaybackController.ActivePlayback(
            fileId = fileId,
            title = fileId,
            isAudio = true,
            player = Any(),
            isPlaying = { true },
            playWhenReady = { true },
            play = {},
            pause = {}
        )

    @Test
    fun playbackServicePolicyMatrix() {
        // Parked session always keeps the service (notification resume).
        assertTrue(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = false, hasParkedPlayback = true,
                playWhenReady = false, isPlaying = false, isBuffering = false
            )
        )
        // Full player wanting to play keeps it (app-switch stall case).
        assertTrue(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = true, hasParkedPlayback = false,
                playWhenReady = true, isPlaying = false, isBuffering = true
            )
        )
        // Paused full player only: nothing to protect, service stops.
        assertFalse(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = true, hasParkedPlayback = false,
                playWhenReady = false, isPlaying = false, isBuffering = false
            )
        )
        // Nothing at all: stops.
        assertFalse(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = false, hasParkedPlayback = false,
                playWhenReady = true, isPlaying = true, isBuffering = false
            )
        )
    }

    @Test
    fun serviceStartsOnRegisterWithToggleOnAndStopsOnUnregister() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        val active = activePlayback()
        controller.registerActive(active, toggleOn = true)
        assertEquals(1, starter.starts)
        controller.unregisterActive(active)
        assertEquals(1, starter.stops)
    }

    @Test
    fun serviceDoesNotStartWithToggleOff() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        controller.registerActive(activePlayback(), toggleOn = false)
        assertEquals(0, starter.starts)
    }

    @Test
    fun parkStartsServiceAndStopParkedStopsIt() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        val handle = FakeHandle()
        controller.park(handle.parked("file-a"))
        assertEquals(1, starter.starts)
        controller.stopParked()
        assertEquals(1, starter.stops)
    }

    @Test
    fun unregisterWhileParkedKeepsService() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        val handle = FakeHandle()
        val active = activePlayback()
        controller.registerActive(active, toggleOn = true)
        controller.park(handle.parked("file-a"))
        controller.unregisterActive(active)
        assertEquals("parked session still needs the service", 0, starter.stops)
        controller.stopParked()
        assertEquals(1, starter.stops)
    }

    @Test
    fun staleUnregisterDoesNotDropNewerPlayer() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        val first = activePlayback("file-a")
        val second = activePlayback("file-b")
        controller.registerActive(first, toggleOn = true)
        controller.registerActive(second, toggleOn = true)
        controller.unregisterActive(first)
        assertEquals(second, controller.active)
        assertEquals(0, starter.stops)
    }

    /**
     * Guardian crash case: pause in the mini-player, tap the title to
     * reopen the full player paused. registerActive starts the FGS
     * regardless of play state, and the service policy then says stop
     * (paused full-player-only) — the service must therefore go
     * foreground FIRST in onCreate/onStartCommand before refresh can
     * stopSelf, or Android 12 throws
     * ForegroundServiceDidNotStartInTimeException. This pins the
     * decision pair that makes foreground-first necessary; the
     * service structure (ensureForegroundFirst before refresh) is
     * the fix.
     */
    @Test
    fun pausedReclaimStartsServiceThenPolicyStopsIt() {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(serviceStarter = starter)
        val paused = BackgroundPlaybackController.ActivePlayback(
            fileId = "file-a",
            title = "file-a",
            isAudio = true,
            player = Any(),
            isPlaying = { false },
            playWhenReady = { false },
            isBuffering = { false },
            play = {},
            pause = {}
        )
        controller.registerActive(paused, toggleOn = true)
        assertEquals("service start requested even while paused", 1, starter.starts)
        assertFalse(
            "policy stops a paused full-player-only service",
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = true, hasParkedPlayback = false,
                playWhenReady = false, isPlaying = false, isBuffering = false
            )
        )
    }
}
