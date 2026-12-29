package com.drdisagree.teledrive.presentation.preview

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc260 slice D: controller-owned background advance — exactly-once
 * under double ENDED, advancePending FGS policy, and the ownership
 * guards that keep the old page / toggle-off / mini-close from
 * killing a transferred player. The swap itself (same ExoPlayer,
 * next source, HOME/screen-off) is proven instrumented in
 * BackgroundAdvanceInstrumentedTest.
 */
class BackgroundAdvanceTest {

    private class FakeStarter : PlaybackServiceStarter {
        var starts = 0
        var stops = 0
        override fun start(title: String, isAudio: Boolean) { starts++ }
        override fun stop() { stops++ }
    }

    private fun active(
        fileId: String,
        player: Any,
        ended: () -> Boolean = { false }
    ) = BackgroundPlaybackController.ActivePlayback(
        fileId = fileId,
        title = fileId,
        isAudio = true,
        player = player,
        isPlaying = { true },
        playWhenReady = { true },
        play = {},
        pause = {},
        isEnded = ended
    )

    private fun parked(
        fileId: String,
        player: Any,
        released: () -> Unit = {},
        ended: () -> Boolean = { false }
    ) = BackgroundPlaybackController.ParkedPlayback(
        fileId = fileId,
        title = fileId,
        isAudio = true,
        player = player,
        isPlaying = { true },
        play = {},
        pause = {},
        release = released,
        isEnded = ended
    )

    private fun handler(
        queue: Set<String> = setOf("a", "b", "c"),
        advance: suspend (AdvanceDirection) -> AdvanceOutcome,
        preResolveNext: (suspend () -> Unit)? = null,
        queueAutoplay: () -> Boolean = { true }
    ) = QueueAdvanceHandler(
        queueFileIds = queue,
        currentFileId = { "a" },
        advance = advance,
        preResolveNext = preResolveNext,
        hasNext = { true },
        hasPrevious = { true },
        queueAutoplay = queueAutoplay
    )

    @Test
    fun queueAutoplayOffStopsAtTrackEndManualNextStillWorks() = runTest {
        // Bug-hunt H1: Autoplay OFF was a dead switch — the engine
        // advanced anyway. FINISHED must not advance; manual Next must.
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        controller.registerActive(active("a", player) { true }, toggleOn = true)
        var autoplay = false
        val directions = mutableListOf<AdvanceDirection>()
        controller.registerAdvanceHandler(
            handler(
                advance = { directions += it; AdvanceOutcome.ADVANCED },
                queueAutoplay = { autoplay }
            )
        )
        assertEquals(
            AdvanceRequestResult.IGNORED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        advanceUntilIdle()
        assertTrue("autoplay off: no advance at track end", directions.isEmpty())
        // Manual Next still works with Autoplay off.
        assertEquals(AdvanceRequestResult.ACCEPTED, controller.requestNext())
        advanceUntilIdle()
        assertEquals(listOf(AdvanceDirection.NEXT), directions)
        // Turning Autoplay back on re-arms track-end advance.
        autoplay = true
        assertEquals(
            AdvanceRequestResult.ACCEPTED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        advanceUntilIdle()
        assertEquals(
            listOf(AdvanceDirection.NEXT, AdvanceDirection.FINISHED), directions
        )
    }

    @Test
    fun doubleEndedAdvancesExactlyOnce() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var ended = true
        controller.registerActive(active("a", player) { ended }, toggleOn = true)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = {
                calls++
                gate.await()
                ended = false
                AdvanceOutcome.ADVANCED
            })
        )

        assertEquals(
            AdvanceRequestResult.ACCEPTED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        runCurrent()
        assertTrue(controller.advancePending)
        // Second ENDED (duplicate callback) and a notification Next
        // while resolving coalesce into the in-flight advance.
        assertEquals(
            AdvanceRequestResult.ALREADY_PENDING,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertEquals(
            AdvanceRequestResult.ALREADY_PENDING,
            controller.requestNext()
        )

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertFalse(controller.advancePending)

        // A spurious ENDED after the swap (player ready/buffering on
        // the next song) is ignored, not a second advance.
        assertEquals(
            AdvanceRequestResult.IGNORED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertEquals(1, calls)
    }

    @Test
    fun synchronousAdvanceClearsPendingSoNextTrackCanAdvance() {
        // vc260 emulator failure: a handler that completes without
        // suspending (cached/local resolve) on an immediate
        // dispatcher runs its finally BEFORE launch returns. The
        // old finally read the not-yet-assigned lateinit Job, threw,
        // and advancePending stuck true — track b ended and its
        // ENDED coalesced as ALREADY_PENDING, so track c never
        // started. Unconfined reproduces Main.immediate's inline
        // execution; runTest's queued dispatcher cannot.
        val controller = BackgroundPlaybackController(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
        val player = Any()
        controller.registerActive(active("a", player) { true }, toggleOn = true)
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = { calls++; AdvanceOutcome.ADVANCED })
        )

        assertEquals(
            AdvanceRequestResult.ACCEPTED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertEquals(1, calls)
        assertFalse(
            "synchronous advance must clear pending",
            controller.advancePending
        )
        // The next track ending advances again, not coalesced.
        assertEquals(
            AdvanceRequestResult.ACCEPTED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertEquals(2, calls)
        assertFalse(controller.advancePending)
    }

    @Test
    fun finishedRequiresEndedAndQueueMembership() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        controller.registerActive(active("a", player) { false }, toggleOn = true)
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = { calls++; AdvanceOutcome.ADVANCED })
        )
        // Not ended: FINISHED is spurious; manual Next still works.
        assertEquals(
            AdvanceRequestResult.IGNORED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertEquals(AdvanceRequestResult.ACCEPTED, controller.requestNext())
        advanceUntilIdle()
        assertEquals(1, calls)

        // A handler whose queue does not contain the live file (stale
        // registration from another preview) can never move it.
        controller.registerAdvanceHandler(
            handler(queue = setOf("x", "y"), advance = {
                calls++; AdvanceOutcome.ADVANCED
            })
        )
        assertEquals(AdvanceRequestResult.IGNORED, controller.requestNext())
        assertEquals(1, calls)
    }

    @Test
    fun noHandlerIsReportedForPagerFallback() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        controller.registerActive(active("a", Any()) { true }, toggleOn = true)
        assertEquals(
            AdvanceRequestResult.NO_HANDLER,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertFalse(controller.canAdvanceNext())
    }

    @Test
    fun advancePendingKeepsForegroundServiceAlive() {
        // The ENDED gap: ended player, nothing playing/buffering,
        // playWhenReady already false — only advancePending keeps
        // the service (and wake lock) up until the swap lands.
        assertTrue(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = true,
                hasParkedPlayback = false,
                playWhenReady = false,
                isPlaying = false,
                isBuffering = false,
                advancePending = true
            )
        )
        assertTrue(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = false,
                hasParkedPlayback = false,
                playWhenReady = false,
                isPlaying = false,
                isBuffering = false,
                advancePending = true
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.playbackServiceShouldRun(
                hasActivePlayer = true,
                hasParkedPlayback = false,
                playWhenReady = false,
                isPlaying = false,
                isBuffering = false,
                advancePending = false
            )
        )
    }

    @Test
    fun unregisterDuringAdvanceDoesNotStopService() = runTest {
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(
            scope = this,
            serviceStarter = starter
        )
        val player = Any()
        val registration = active("a", player) { true }
        controller.registerActive(registration, toggleOn = true)
        val gate = CompletableDeferred<Unit>()
        controller.registerAdvanceHandler(
            handler(advance = { gate.await(); AdvanceOutcome.ADVANCED })
        )
        assertEquals(AdvanceRequestResult.ACCEPTED, controller.requestNext())
        runCurrent()
        controller.unregisterActive(registration)
        assertEquals(0, starter.stops)
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(controller.advancePending)
    }

    @Test
    fun foregroundAdvanceToggleOffStartsNoServiceButStaysReclaimable() = runTest {
        // Guardian finding: noteAdvanceTransferred -> park started
        // the FGS/notification unconditionally, so a foreground
        // next-song with the background toggle OFF conjured the
        // notification the user turned off. The parked record must
        // still exist (the synced page reclaims the same player;
        // without it a second player builds over the first), only
        // the service start is gated — including a chained second
        // advance before the pager sync/reclaim lands.
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(
            scope = this,
            serviceStarter = starter
        )
        val player = Any()
        controller.noteFullPlayerStarted("a")
        controller.registerActive(active("a", player), toggleOn = false)
        assertEquals(0, starter.starts)

        controller.noteAdvanceTransferred(
            player = player,
            fileId = "b",
            title = "b",
            pagerIndex = 1,
            parkedPlayback = parked("b", player),
            backgroundToggleOn = false
        )
        assertEquals("toggle OFF foreground: no FGS", 0, starter.starts)
        assertEquals("b", controller.parked?.fileId)
        assertEquals("b", controller.active?.fileId)

        // Chained advance, full player still on screen, toggle OFF.
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "c",
            title = "c",
            pagerIndex = 2,
            parkedPlayback = parked("c", player),
            backgroundToggleOn = false
        )
        assertEquals(0, starter.starts)
        assertEquals("c", controller.parked?.fileId)
    }

    @Test
    fun parkedBackgroundAdvanceKeepsServiceProtection() = runTest {
        // Already-parked session (parked under toggle ON, no full
        // player on screen): the transfer re-starts/keeps the FGS
        // even if the handler's toggle snapshot reads OFF.
        val starter = FakeStarter()
        val controller = BackgroundPlaybackController(
            scope = this,
            serviceStarter = starter
        )
        val player = Any()
        controller.park(parked("a", player))
        assertEquals(1, starter.starts)
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "b",
            title = "b",
            pagerIndex = 1,
            parkedPlayback = parked("b", player),
            backgroundToggleOn = false
        )
        assertEquals(2, starter.starts)
        assertEquals("b", controller.parked?.fileId)
    }

    @Test
    fun advanceResolveIsBoundedByTimeout() = runTest {
        // Guardian finding: first{terminal} with no bound hung the
        // advance (pending/FGS held, later requests coalesced).
        val wedged = resolveAdvanceContent(timeoutMs = 1_000L) {
            kotlinx.coroutines.delay(60_000L)
            PreviewContent.Loading(name = "b")
        }
        assertNull("wedged resolve must time out to null/FAILED", wedged)
        val fast = resolveAdvanceContent(timeoutMs = 1_000L) {
            PreviewContent.RequiresDownload(sizeBytes = 1)
        }
        assertTrue(fast is PreviewContent.RequiresDownload)
    }

    @Test
    fun transferredPlayerOwnershipGuards() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var releases = 0
        controller.noteFullPlayerStarted("a")
        controller.registerActive(active("a", player), toggleOn = true)
        controller.park(parked("a", player, released = { releases++ }))

        // Advance lands on b: same player, new identity everywhere.
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "b",
            title = "b",
            pagerIndex = 1,
            parkedPlayback = parked("b", player, released = { releases++ })
        )
        assertEquals(0, releases)
        assertEquals("b", controller.parked?.fileId)
        assertEquals("b", controller.active?.fileId)
        assertSame(player, controller.parked?.player)
        // Old page is transferred away; new page owns the player.
        assertTrue(controller.isTransferredAway(player, "a"))
        assertFalse(controller.isTransferredAway(player, "b"))
        assertEquals(1, controller.pendingPagerIndex)
        assertEquals("b", controller.pendingPagerFileId)

        // Toggle-off stopParked while the full player owns the
        // transferred player drops the record, never releases.
        controller.noteFullPlayerStarted("b")
        controller.stopParked()
        assertEquals(0, releases)
        assertNull(controller.parked)

        // Arrival at b consumed the pending target (noteFullPlayerStarted).
        assertNull(controller.consumePendingPagerTarget())
    }

    @Test
    fun openingDifferentFileReleasesTransferredPlayerDespitePendingSync() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var releases = 0
        controller.noteFullPlayerStarted("a")
        controller.registerActive(active("a", player), toggleOn = true)
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "b",
            title = "b",
            pagerIndex = 1,
            parkedPlayback = parked("b", player, released = { releases++ })
        )
        // User opens a different file instead of returning to the
        // pending page: the transferred player must not leak.
        controller.noteFullPlayerStarted("c")
        assertEquals(1, releases)
        assertNull(controller.parked)
        assertNull(controller.pendingPagerFileId)
    }

    @Test
    fun stopParkedReleasesAndCancelsAdvanceWhenNothingOnScreen() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var releases = 0
        controller.park(parked("a", player, released = { releases++ }) { true })
        val gate = CompletableDeferred<Unit>()
        var handlerFinished = false
        controller.registerAdvanceHandler(
            handler(advance = {
                gate.await()
                handlerFinished = true
                AdvanceOutcome.ADVANCED
            })
        )
        assertEquals(
            AdvanceRequestResult.ACCEPTED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        runCurrent()
        assertTrue(controller.advancePending)

        // Mini close mid-advance: cancel + release + pending cleared.
        controller.stopParked()
        advanceUntilIdle()
        assertEquals(1, releases)
        assertFalse(controller.advancePending)
        assertFalse(handlerFinished)
        assertNull(controller.parked)
        assertNull(controller.pendingPagerFileId)
    }

    @Test
    fun advanceToNonAudioFromIslandKeepsParkedAndShowsNotice() = runTest {
        // vc278 Notes 7/54/84: island Next onto a non-media item must
        // never make the playing media vanish from the island.
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var releases = 0
        controller.park(parked("a", player, released = { releases++ }))
        controller.noteAdvanceNotAudio(player, pagerIndex = 1, fileId = "v", displayName = "notes.txt")
        assertEquals(0, releases)
        assertEquals("a", controller.parked?.fileId)
        assertNull(controller.pendingPagerFileId)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        assertTrue(controller.advanceNotice!!.contains("notes.txt"))
    }

    @Test
    fun advanceToNonAudioWithFullPlayerDropsParkedAndKeepsPendingPager() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        var releases = 0
        controller.noteFullPlayerStarted("a")
        controller.park(parked("a", player, released = { releases++ }))
        controller.noteAdvanceNotAudio(player, pagerIndex = 1, fileId = "v")
        assertEquals(1, releases)
        assertNull(controller.parked)
        assertEquals(1 to "v", controller.consumePendingPagerTarget())
    }

    @Test
    fun preResolveRunsOnRegisterAndAfterAdvance() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        controller.registerActive(active("a", player), toggleOn = true)
        var preResolves = 0
        controller.registerAdvanceHandler(
            handler(
                advance = { AdvanceOutcome.ADVANCED },
                preResolveNext = { preResolves++ }
            )
        )
        advanceUntilIdle()
        assertEquals(1, preResolves)
        assertEquals(AdvanceRequestResult.ACCEPTED, controller.requestNext())
        advanceUntilIdle()
        assertEquals(2, preResolves)
        assertFalse(controller.advancePending)
    }

    @Test
    fun shuffleHistoryPeekDoesNotConsumeUntilSwapLands() {
        val session = PlayerSession()
        session.pushShuffleHistory(0)
        session.pushShuffleHistory(2)
        assertEquals(2, session.peekShuffleHistory(current = 1, count = 3))
        // Peek again: still there (a failed advance keeps it).
        assertEquals(2, session.peekShuffleHistory(current = 1, count = 3))
        session.consumeShuffleHistory(2)
        assertEquals(0, session.peekShuffleHistory(current = 1, count = 3))
    }

    @Test
    fun terminalContentPredicate() {
        assertFalse(PreviewContent.Loading(name = "a").isTerminalForAdvance())
        assertFalse(
            PreviewContent.DownloadProgress(transferred = 1, total = 2)
                .isTerminalForAdvance()
        )
        assertTrue(
            PreviewContent.LocalMedia(path = "/tmp/a.mp3", isAudio = true)
                .isTerminalForAdvance()
        )
        assertTrue(PreviewContent.RequiresDownload(sizeBytes = 1).isTerminalForAdvance())
    }

    @Test
    fun queueAdvanceStateAdoptsLiveIdentity() {
        val files = listOf("a", "b", "c").map { id ->
            com.drdisagree.teledrive.domain.model.DriveFile(
                id = id,
                folderId = null,
                name = "$id.mp3",
                sizeBytes = 1,
                mimeType = "audio/mpeg",
                category = com.drdisagree.teledrive.domain.model.FileCategory.AUDIO,
                localPath = null,
                contentHash = null,
                chatId = null,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState =
                    com.drdisagree.teledrive.domain.model.BackupState.NONE,
                isHidden = false,
                isArchived = false,
                isFavorite = false,
                isEncrypted = false,
                width = null,
                height = null,
                durationMs = null,
                trashedAt = null,
                createdAt = 0,
                modifiedAt = 0,
                addedAt = 0
            )
        }
        val state = QueueAdvanceState(initialIndex = 0)
        state.adoptIdentity(files, "c")
        assertEquals(2, state.currentIndex)
        // Unknown identity leaves the position alone.
        state.adoptIdentity(files, "zzz")
        assertEquals(2, state.currentIndex)
    }

    // vc265: the ENDED -> advance seam must be owned by the
    // controller, not by a player page composition. Pranto vc263:
    // song plays backgrounded (screen on, another app in front),
    // stops at the end, never switches. The only ENDED listeners
    // lived in MediaPlayer/AltAudioPlayer DisposableEffects, so a
    // parked (mini-bar / left-the-player) track had NO listener at
    // all and its end advanced nothing.
    private class FakeEndedWatcher {
        var onEnded: (() -> Unit)? = null
        var onNotEnded: (() -> Unit)? = null
        var detached = false
        fun attach(ended: () -> Unit, notEnded: () -> Unit): () -> Unit {
            onEnded = ended
            onNotEnded = notEnded
            detached = false
            return { detached = true }
        }
        fun fireEnded() { if (!detached) onEnded?.invoke() }
        fun fireNotEnded() { if (!detached) onNotEnded?.invoke() }
    }

    private fun parkedWatched(
        fileId: String,
        player: Any,
        watcher: FakeEndedWatcher,
        ended: () -> Boolean
    ) = BackgroundPlaybackController.ParkedPlayback(
        fileId = fileId,
        title = fileId,
        isAudio = true,
        player = player,
        isPlaying = { true },
        play = {},
        pause = {},
        release = {},
        isEnded = ended,
        addEndedWatcher = watcher::attach
    )

    @Test
    fun parkedTrackEndAdvancesWithNoPlayerPage() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        val watcher = FakeEndedWatcher()
        var ended = false
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = { calls++; AdvanceOutcome.ADVANCED })
        )
        // Left the player: parked, no page composition, no listener
        // but the controller's own watcher.
        controller.park(parkedWatched("a", player, watcher) { ended })
        ended = true
        watcher.fireEnded()
        advanceUntilIdle()
        assertEquals(1, calls)
    }

    @Test
    fun duplicateEndedAfterNoTargetDoesNotAdvanceTwice() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        val watcher = FakeEndedWatcher()
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = { calls++; AdvanceOutcome.NO_TARGET })
        )
        controller.park(parkedWatched("c", player, watcher) { true })
        // Controller watcher and a still-composed page listener both
        // report the same ENDED episode (end-of-song timer / last
        // track): exactly one advance request may run.
        watcher.fireEnded()
        advanceUntilIdle()
        assertEquals(
            AdvanceRequestResult.IGNORED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        watcher.fireEnded()
        advanceUntilIdle()
        assertEquals(1, calls)
        // Replay: leaving ENDED re-arms, the next genuine end runs.
        watcher.fireNotEnded()
        watcher.fireEnded()
        advanceUntilIdle()
        assertEquals(2, calls)
    }

    @Test
    fun endedWatcherDetachesOnReclaimAndStop() = runTest {
        val controller = BackgroundPlaybackController(scope = this)
        val player = Any()
        val watcher = FakeEndedWatcher()
        var calls = 0
        controller.registerAdvanceHandler(
            handler(advance = { calls++; AdvanceOutcome.ADVANCED })
        )
        controller.park(parkedWatched("a", player, watcher) { true })
        controller.reclaim("a")
        assertTrue(watcher.detached)
        watcher.fireEnded()
        advanceUntilIdle()
        assertEquals(0, calls)

        val watcher2 = FakeEndedWatcher()
        controller.park(parkedWatched("a", player, watcher2) { true })
        controller.stopParked()
        assertTrue(watcher2.detached)
        watcher2.fireEnded()
        advanceUntilIdle()
        assertEquals(0, calls)
    }
}
