package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.transfers.transferRunningWaitingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Slice E 2026-12-24 Android parity: bounded audio Loading,
 *  running/waiting headline counts. */
class SliceEAudioBufferingTest {

    @Test
    fun `buffering forever fails at the cap, flicker does not reset`() {
        val watchdog = AudioBufferingWatchdog(capMs = 45_000)
        assertFalse(watchdog.poll(true, false, true, 0, 0))
        // Flag flickers off without playing/advance: no reset.
        assertFalse(watchdog.poll(false, false, true, 0, 20_000))
        assertFalse(watchdog.poll(true, false, true, 0, 44_999))
        assertTrue(watchdog.poll(true, false, true, 0, 45_000))
    }

    @Test
    fun `position advance and user pause never fail`() {
        val watchdog = AudioBufferingWatchdog(capMs = 45_000)
        assertFalse(watchdog.poll(true, false, true, 0, 0))
        assertFalse(watchdog.poll(true, false, true, 5_000, 40_000))
        assertFalse(watchdog.poll(true, false, true, 5_000, 80_000))
        // Paused intent: held by the user, not a failure.
        val paused = AudioBufferingWatchdog(capMs = 45_000)
        assertFalse(paused.poll(true, false, false, 0, 0))
        assertFalse(paused.poll(true, false, false, 0, 90_000))
        // Playing resets.
        val playing = AudioBufferingWatchdog(capMs = 45_000)
        assertFalse(playing.poll(true, false, true, 0, 0))
        assertFalse(playing.poll(false, true, true, 100, 40_000))
        assertFalse(playing.poll(true, false, true, 100, 80_000))
    }

    @Test
    fun `headline counts running only`() {
        assertEquals(
            "4 running · 24 waiting",
            transferRunningWaitingLabel(running = 4, waiting = 24, paused = 0)
        )
        assertEquals(
            "No active transfers",
            transferRunningWaitingLabel(running = 0, waiting = 0, paused = 0)
        )
        assertEquals(
            "2 paused",
            transferRunningWaitingLabel(running = 0, waiting = 0, paused = 2)
        )
    }
}
