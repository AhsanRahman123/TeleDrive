package com.drdisagree.teledrive.presentation.preview

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc241 parked playback: the sleep deadline and the AB loop are
 * enforced by the app-level controller while the player UI is parked
 * (mini bar / floating window / background), for every style — the
 * styles only arm the shared [PlayerSession] state, the guard is the
 * one enforcement path that survives UI disposal. Semantics match the
 * in-player effects: the deadline is wall-clock (pause state does not
 * stretch it), firing pauses once and clears deadline + preset, and
 * the AB watcher seeks to A whenever the position reaches B.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ParkedPlaybackGuardTest {

    private class FakeParked(
        val session: PlayerSession = PlayerSession()
    ) {
        var playing = true
        var released = false
        var pauseCount = 0
        var positionMs = 0L
        val seeks = mutableListOf<Long>()

        fun playback(fileId: String = "file-a") =
            BackgroundPlaybackController.ParkedPlayback(
                fileId = fileId,
                title = fileId,
                isAudio = false,
                player = this,
                isPlaying = { playing },
                play = { playing = true },
                pause = { pauseCount++; playing = false },
                release = { released = true; playing = false },
                session = session,
                currentPositionMs = { positionMs },
                seekToMs = { target -> seeks.add(target); positionMs = target }
            )
    }

    @Test
    fun sleepDeadlineFiresWhileParkedExactlyOnce() = runTest {
        val base = 1_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.sleepTimerDeadlineMillis = base + 5_000L
        fake.session.sleepTimerPresetMinutes = 15
        controller.park(fake.playback())
        runCurrent()

        advanceTimeBy(4_999L)
        runCurrent()
        assertTrue(fake.playing)
        assertEquals(0, fake.pauseCount)

        advanceTimeBy(1L)
        runCurrent()
        assertFalse(fake.playing)
        assertEquals(1, fake.pauseCount)
        assertEquals(0L, fake.session.sleepTimerDeadlineMillis)
        assertEquals(0, fake.session.sleepTimerPresetMinutes)

        // No double-fire: time keeps passing, nothing pauses again.
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(1, fake.pauseCount)
    }

    @Test
    fun sleepDeadlineIsWallClockEvenWhenParkedPaused() = runTest {
        // In-player behaviour: the deadline is absolute; pausing does
        // not stretch it. Parked must match, not invent playing-time.
        val base = 2_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.playing = false
        fake.session.sleepTimerDeadlineMillis = base + 3_000L
        controller.park(fake.playback())
        runCurrent()

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(1, fake.pauseCount)
        assertEquals(0L, fake.session.sleepTimerDeadlineMillis)
    }

    @Test
    fun alreadyPastDeadlineFiresOnPark() = runTest {
        val base = 3_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.sleepTimerDeadlineMillis = base - 1L
        controller.park(fake.playback())
        runCurrent()
        assertFalse(fake.playing)
        assertEquals(0L, fake.session.sleepTimerDeadlineMillis)
    }

    @Test
    fun closingParkedCancelsTheDeadline() = runTest {
        val base = 4_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.sleepTimerDeadlineMillis = base + 5_000L
        controller.park(fake.playback())
        runCurrent()
        controller.stopParked()
        advanceTimeBy(10_000L)
        runCurrent()
        assertTrue(fake.released)
        assertEquals(0, fake.pauseCount)
    }

    @Test
    fun reclaimStopsTheGuardSoTheFullPlayerOwnsItAgain() = runTest {
        val base = 5_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.sleepTimerDeadlineMillis = base + 5_000L
        controller.park(fake.playback())
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()
        val reclaimed = controller.reclaim("file-a")
        assertEquals("file-a", reclaimed?.fileId)
        // Past the deadline now: the guard must not fire — the
        // reopened full player's own effect does (state restored
        // into its session, see restore test below).
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, fake.pauseCount)
        assertTrue(fake.playing)
    }

    @Test
    fun parkingAnotherTrackStopsTheOldGuard() = runTest {
        val base = 6_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val first = FakeParked()
        first.session.sleepTimerDeadlineMillis = base + 5_000L
        controller.park(first.playback("file-a"))
        runCurrent()
        val second = FakeParked()
        controller.park(second.playback("file-b"))
        runCurrent()
        advanceTimeBy(10_000L)
        runCurrent()
        assertTrue(first.released)
        assertEquals(0, first.pauseCount)
        assertEquals(0, second.pauseCount)
    }

    @Test
    fun abLoopSeeksToAWhileParkedAndStopsWhenCleared() = runTest {
        val base = 7_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.abRepeatA = 10_000L
        fake.session.abRepeatB = 20_000L
        fake.positionMs = 19_000L
        controller.park(fake.playback())
        runCurrent()
        assertTrue(fake.seeks.isEmpty())

        // Playback crosses B while parked: seek back to A.
        fake.positionMs = 20_250L
        advanceTimeBy(250L)
        runCurrent()
        assertEquals(listOf(10_000L), fake.seeks)
        assertEquals(10_000L, fake.positionMs)

        // It loops again on the next crossing.
        fake.positionMs = 20_000L
        advanceTimeBy(250L)
        runCurrent()
        assertEquals(listOf(10_000L, 10_000L), fake.seeks)

        // Clearing the points (the cancel path) stops the loop.
        fake.session.abRepeatA = -1L
        fake.session.abRepeatB = -1L
        fake.positionMs = 25_000L
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2, fake.seeks.size)
    }

    @Test
    fun sleepFirePausesAndAbStillSeeksToA() = runTest {
        // Both armed: at the deadline playback pauses (repeat-one /
        // AB state is not cleared by the timer, matching in-player),
        // and a position past B still returns to A, paused there.
        val base = 8_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.session.sleepTimerDeadlineMillis = base + 1_000L
        fake.session.abRepeatA = 10_000L
        fake.session.abRepeatB = 20_000L
        fake.positionMs = 21_000L
        controller.park(fake.playback())
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        assertFalse(fake.playing)
        assertEquals(1, fake.pauseCount)
        assertEquals(10_000L, fake.positionMs)
        assertEquals(10_000L, fake.session.abRepeatA)
        assertEquals(20_000L, fake.session.abRepeatB)
    }

    @Test
    fun noTimerNoAbMeansNoGuardAction() = runTest {
        val base = 9_000_000L
        val controller = BackgroundPlaybackController(
            scope = backgroundScope,
            nowMillis = { base + testScheduler.currentTime }
        )
        val fake = FakeParked()
        fake.positionMs = 50_000L
        controller.park(fake.playback())
        runCurrent()
        advanceTimeBy(10_000L)
        runCurrent()
        assertTrue(fake.playing)
        assertEquals(0, fake.pauseCount)
        assertTrue(fake.seeks.isEmpty())
    }

    @Test
    fun pureDueAndSeekRules() {
        assertFalse(sleepTimerDue(0L, 100_000L))
        assertFalse(sleepTimerDue(100_001L, 100_000L))
        assertTrue(sleepTimerDue(100_000L, 100_000L))
        assertTrue(sleepTimerDue(99_999L, 100_000L))

        assertNull(abRepeatSeekTarget(-1L, -1L, 50_000L))
        assertNull(abRepeatSeekTarget(10_000L, -1L, 50_000L))
        assertNull(abRepeatSeekTarget(10_000L, 10_000L, 50_000L))
        assertNull(abRepeatSeekTarget(10_000L, 20_000L, 19_999L))
        assertEquals(10_000L, abRepeatSeekTarget(10_000L, 20_000L, 20_000L))
        assertEquals(10_000L, abRepeatSeekTarget(10_000L, 20_000L, 25_000L))
    }

    @Test
    fun reclaimRestoreCarriesTimerAndAbIntoTheNewSession() {
        // The full player's session is recreated on reopen; without
        // this copy the countdown/AB points would vanish from the UI
        // and could not be cancelled or enforced in-player again.
        val parkedSession = PlayerSession().apply {
            sleepTimerDeadlineMillis = 123_456L
            sleepTimerPresetMinutes = 30
            abRepeatA = 10_000L
            abRepeatB = 20_000L
            endOfVideoTimer = true
            arcStateFileId = "file-a"
        }
        val fresh = PlayerSession()
        fresh.restoreParkedTimerStateFrom(parkedSession)
        assertEquals(123_456L, fresh.sleepTimerDeadlineMillis)
        assertEquals(30, fresh.sleepTimerPresetMinutes)
        assertEquals(10_000L, fresh.abRepeatA)
        assertEquals(20_000L, fresh.abRepeatB)
        assertTrue(fresh.endOfVideoTimer)
        assertEquals("file-a", fresh.arcStateFileId)
    }
}
