package com.drdisagree.teledrive.core.transfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc275 Notes 5+10+4: bounded zero-byte wait; same-byte writes
 * must not refresh updatedAt (the Finishing/Running flip fuel). */
class Vc275StallAndGateTest {

    @Test
    fun `repeated zero bytes are not life`() {
        val watchdog = StallWatchdog()
        assertTrue(watchdog.madeProgress(0L))
        assertFalse(watchdog.madeProgress(0L))
        assertFalse(watchdog.madeProgress(0L))
    }

    @Test
    fun `changed bytes are life repeated bytes are not`() {
        val watchdog = StallWatchdog()
        assertTrue(watchdog.madeProgress(10L))
        assertFalse(watchdog.madeProgress(10L))
        assertTrue(watchdog.madeProgress(20L))
    }

    @Test
    fun `write gate suppresses same byte interval writes`() {
        val gate = ProgressWriteGate()
        assertTrue(gate.shouldWrite(500L, 1_000L, 0L))
        assertFalse(gate.shouldWrite(500L, 1_000L, 250L))
        assertFalse(gate.shouldWrite(500L, 1_000L, 5_000L))
        assertTrue(gate.shouldWrite(600L, 1_000L, 5_250L))
    }

    @Test
    fun `write gate writes complete bytes once then suppresses repeats`() {
        val gate = ProgressWriteGate()
        assertTrue(gate.shouldWrite(900L, 1_000L, 0L))
        assertTrue(gate.shouldWrite(1_000L, 1_000L, 100L))
        assertFalse(gate.shouldWrite(1_000L, 1_000L, 400L))
        assertFalse(gate.shouldWrite(1_000L, 1_000L, 10_000L))
    }

    @Test
    fun `upload priority bands favour small files`() {
        // vc277 Note 49: every large file shares one TDLib
        // priority (strict bands starved the big file into
        // wait-burst-wait); a small file is one step above
        // because equal TDLib priority is FIFO and would
        // defeat the byte gate's overtake. Claim order
        // still favours small.
        assertTrue(
            UploadPriority.tdlibPriority(500_000L) ==
                UploadPriority.tdlibPriority(50_000_000L) + 1
        )
        assertTrue(
            UploadPriority.tdlibPriority(50_000_000L) ==
                UploadPriority.tdlibPriority(700_000_000L)
        )
        assertTrue(
            UploadPriority.claimPriority(500_000L) >
                UploadPriority.claimPriority(700_000_000L)
        )
        // Claim bands stay small so download reorder is not inverted.
        assertTrue(UploadPriority.claimPriority(1L) in 1..5)
        assertTrue(UploadPriority.claimPriority(Long.MAX_VALUE) in 1..5)
    }
}
