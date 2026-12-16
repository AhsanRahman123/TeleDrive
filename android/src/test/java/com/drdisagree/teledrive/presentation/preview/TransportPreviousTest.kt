package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 item 12: Previous always works, on every player, through the one
 * shared seam ([executePrevious] over [previousAction] /
 * [previousQueueTarget] / [nextQueueTarget] and the session shuffle
 * history). The decision table is pinned here first; the engines
 * (MediaPlayer stock/Arc-video, AltAudioPlayer Arc/Limusic audio) only
 * adapt their ExoPlayer to [PreviousPlayer] and hand the host callback
 * in, so a green table here is the behaviour every surface gets.
 *
 * Table (position, ended, previous-file target exists):
 *  - position > 3 s            -> restart current, play state kept
 *  - ended (any position)      -> restart current and play
 *  - position <= 3 s + target  -> previous file in the scoped queue
 *  - position <= 3 s, no target (first file, no repeat-all, no shuffle
 *    history; also the single-file local/archive routes)
 *                              -> restart current
 * Repeat-one is deliberately NOT an input: it must never block Previous.
 */
class TransportPreviousTest {

    private class FakePlayer(
        override var positionMs: Long,
        override var ended: Boolean = false,
        var playing: Boolean = true
    ) : PreviousPlayer {
        val events = mutableListOf<String>()
        override fun seekToStart() {
            events += "seek0"
            positionMs = 0L
            ended = false
        }
        override fun play() {
            events += "play"
            playing = true
        }
    }

    private fun runPrevious(
        player: FakePlayer,
        hasPreviousTarget: Boolean
    ): Triple<PreviousAction, Int, Int> {
        var previousFileCalls = 0
        var resumeClears = 0
        val action = executePrevious(
            player = player,
            hasPreviousTarget = hasPreviousTarget,
            clearResume = { resumeClears++ },
            onPreviousFile = { previousFileCalls++ }
        )
        return Triple(action, previousFileCalls, resumeClears)
    }

    // ---- The decision table ----

    @Test
    fun `past three seconds restarts current even with a previous file`() {
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 3_001L, ended = false, hasPreviousTarget = true)
        )
        // Pranto's field case: first file at 02:19, Previous greyed out.
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 139_000L, ended = false, hasPreviousTarget = false)
        )
    }

    @Test
    fun `at or under three seconds goes to the previous file`() {
        assertEquals(
            PreviousAction.PREVIOUS_FILE,
            previousAction(positionMs = 3_000L, ended = false, hasPreviousTarget = true)
        )
        assertEquals(
            PreviousAction.PREVIOUS_FILE,
            previousAction(positionMs = 0L, ended = false, hasPreviousTarget = true)
        )
    }

    @Test
    fun `first file with no repeat restarts instead of doing nothing`() {
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 1_000L, ended = false, hasPreviousTarget = false)
        )
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 0L, ended = false, hasPreviousTarget = false)
        )
    }

    @Test
    fun `ended restarts even under three seconds and even with a target`() {
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 2_000L, ended = true, hasPreviousTarget = true)
        )
        assertEquals(
            PreviousAction.RESTART_CURRENT,
            previousAction(positionMs = 180_000L, ended = true, hasPreviousTarget = true)
        )
    }

    // ---- Effects through the fake player ----

    @Test
    fun `restart while playing seeks to zero and keeps playing`() {
        val player = FakePlayer(positionMs = 139_000L, playing = true)
        val (action, previousCalls, resumeClears) = runPrevious(player, hasPreviousTarget = false)
        assertEquals(PreviousAction.RESTART_CURRENT, action)
        assertEquals(listOf("seek0"), player.events)
        assertTrue(player.playing)
        assertEquals(0, previousCalls)
        // The resume store follows the restart: no resurrecting 02:19.
        assertEquals(1, resumeClears)
    }

    @Test
    fun `restart while paused seeks to zero and stays paused`() {
        val player = FakePlayer(positionMs = 60_000L, playing = false)
        val (action, _, resumeClears) = runPrevious(player, hasPreviousTarget = true)
        assertEquals(PreviousAction.RESTART_CURRENT, action)
        assertEquals(listOf("seek0"), player.events)
        assertFalse(player.playing)
        assertEquals(1, resumeClears)
    }

    @Test
    fun `ended restart seeks to zero and plays`() {
        val player = FakePlayer(positionMs = 180_000L, ended = true, playing = false)
        val (action, previousCalls, resumeClears) = runPrevious(player, hasPreviousTarget = true)
        assertEquals(PreviousAction.RESTART_CURRENT, action)
        assertEquals(listOf("seek0", "play"), player.events)
        assertTrue(player.playing)
        assertEquals(0, previousCalls)
        assertEquals(1, resumeClears)
    }

    @Test
    fun `previous file press touches neither the player nor the resume store`() {
        val player = FakePlayer(positionMs = 1_500L, playing = true)
        val (action, previousCalls, resumeClears) = runPrevious(player, hasPreviousTarget = true)
        assertEquals(PreviousAction.PREVIOUS_FILE, action)
        assertEquals(emptyList<String>(), player.events)
        assertEquals(1, previousCalls)
        assertEquals(0, resumeClears)
    }

    // ---- Host queue targets (scoped queue = pager sequence) ----

    @Test
    fun `previous target steps back and wraps only under repeat all`() {
        assertEquals(1, previousQueueTarget(2, 4, repeatAll = false, shuffleHistoryTop = null))
        assertEquals(0, previousQueueTarget(1, 4, repeatAll = false, shuffleHistoryTop = null))
        assertNull(previousQueueTarget(0, 4, repeatAll = false, shuffleHistoryTop = null))
        assertEquals(3, previousQueueTarget(0, 4, repeatAll = true, shuffleHistoryTop = null))
        assertNull(previousQueueTarget(0, 0, repeatAll = true, shuffleHistoryTop = null))
        // Single file + repeat-all: the wrap target is the file itself,
        // which is a restart, not a navigation — null, so the engine
        // restarts in place instead of animating a pager to its own
        // page and leaving the position untouched.
        assertNull(previousQueueTarget(0, 1, repeatAll = true, shuffleHistoryTop = null))
    }

    @Test
    fun `shuffle history top wins over the linear step`() {
        // Played 0 -> shuffle -> 3; Previous from 3 returns to 0, not 2.
        assertEquals(0, previousQueueTarget(3, 5, repeatAll = false, shuffleHistoryTop = 0))
        // A stale top (the current file itself, or out of range after
        // the queue changed) falls back to the linear/repeat rule.
        assertEquals(2, previousQueueTarget(3, 5, repeatAll = false, shuffleHistoryTop = 3))
        assertEquals(2, previousQueueTarget(3, 5, repeatAll = false, shuffleHistoryTop = 9))
        assertEquals(4, previousQueueTarget(0, 5, repeatAll = true, shuffleHistoryTop = -1))
    }

    @Test
    fun `next target shuffles wraps and stops at the last file`() {
        // Shuffle draw mapping: never the current file.
        assertEquals(0, nextQueueTarget(2, 5, shuffle = true, repeatAll = false, candidate = 0))
        assertEquals(3, nextQueueTarget(2, 5, shuffle = true, repeatAll = false, candidate = 2))
        // Linear, repeat-all wrap, and the honest stop at the end
        // (Next may stay disabled there — glyph-only dim, item 12).
        assertEquals(3, nextQueueTarget(2, 5, shuffle = false, repeatAll = false, candidate = 0))
        assertNull(nextQueueTarget(4, 5, shuffle = false, repeatAll = false, candidate = 0))
        assertEquals(0, nextQueueTarget(4, 5, shuffle = false, repeatAll = true, candidate = 0))
        // Shuffle with one file has nowhere to go; repeat-all restarts it.
        assertNull(nextQueueTarget(0, 1, shuffle = true, repeatAll = false, candidate = 0))
        // Checker mirror of Previous: single-file repeat-all is not a
        // wrap (target 0 = current file, pager animate restarts
        // nothing) — null, so Next disables glyph-only, main+archive.
        assertNull(nextQueueTarget(0, 1, shuffle = true, repeatAll = true, candidate = 0))
        assertNull(nextQueueTarget(0, 1, shuffle = false, repeatAll = true, candidate = 0))
        assertNull(nextQueueTarget(0, 0, shuffle = false, repeatAll = true, candidate = 0))
    }

    // ---- Session shuffle history: push on next/auto, pop on previous ----

    @Test
    fun `shuffle history pops in reverse play order`() {
        val session = PlayerSession()
        session.pushShuffleHistory(0)
        session.pushShuffleHistory(3)
        assertTrue(session.hasShuffleHistory(current = 1, count = 5))
        assertEquals(3, session.popShuffleHistory(current = 1, count = 5))
        assertEquals(0, session.popShuffleHistory(current = 3, count = 5))
        assertNull(session.popShuffleHistory(current = 0, count = 5))
        assertFalse(session.hasShuffleHistory(current = 0, count = 5))
    }

    @Test
    fun `shuffle history skips stale entries and duplicate pushes`() {
        val session = PlayerSession()
        session.pushShuffleHistory(2)
        session.pushShuffleHistory(2)
        session.pushShuffleHistory(9)
        // 9 is out of range for a 5-file queue: dropped, 2 is next.
        assertEquals(2, session.popShuffleHistory(current = 4, count = 5))
        // The duplicate 2 was never stacked twice.
        assertNull(session.popShuffleHistory(current = 4, count = 5))
    }

    @Test
    fun `previous target through the session pops history exactly once`() {
        val session = PlayerSession()
        session.pushShuffleHistory(0)
        // From 3 (reached by shuffle from 0) Previous returns to 0 and
        // consumes the entry; a second Previous is the linear rule.
        assertEquals(0, session.previousFileTarget(current = 3, count = 5, repeatAll = false))
        assertNull(session.previousFileTarget(current = 0, count = 5, repeatAll = false))
        assertEquals(4, session.previousFileTarget(current = 0, count = 5, repeatAll = true))
    }
}
