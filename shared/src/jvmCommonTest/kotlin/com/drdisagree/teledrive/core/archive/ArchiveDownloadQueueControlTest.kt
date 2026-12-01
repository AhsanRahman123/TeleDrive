package com.drdisagree.teledrive.core.archive

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Note 4: the pure decision unit behind the archive queue's bulk
 * Pause all / Cancel all gate — the latch, the cancel generation, and the
 * parking behaviour of [ArchiveDownloadQueueControl.awaitProceed]. The
 * ViewModel-level wiring is pinned in AndroidArchiveQueueTest; the
 * repository writer side in TransferRepositoryArchiveTest.
 */
class ArchiveDownloadQueueControlTest {

    @Test
    fun `gate is open when neither paused nor cancelled`() = runBlocking {
        val control = ArchiveDownloadQueueControl()
        assertFalse(control.paused.value)
        assertTrue(control.awaitProceed(control.currentGeneration()))
    }

    @Test
    fun `a cancel after the snapshot closes the gate for that snapshot`() = runBlocking {
        val control = ArchiveDownloadQueueControl()
        val snapshot = control.currentGeneration()

        control.cancelAll()

        assertTrue(control.isCancelledSince(snapshot))
        assertFalse(control.awaitProceed(snapshot))
    }

    @Test
    fun `a snapshot taken after a cancel still passes the gate`() = runBlocking {
        // Post-cancel enqueue (diagnosis §5.4): work enqueued after Cancel
        // all carries the new generation and must not be killed by the
        // earlier bump.
        val control = ArchiveDownloadQueueControl()
        control.cancelAll()

        val snapshot = control.currentGeneration()

        assertFalse(control.isCancelledSince(snapshot))
        assertTrue(control.awaitProceed(snapshot))
    }

    @Test
    fun `gate parks while paused and opens on resume`() = runBlocking {
        val control = ArchiveDownloadQueueControl()
        val snapshot = control.currentGeneration()
        control.pauseAll()

        val gate = async { control.awaitProceed(snapshot) }
        delay(300)
        assertTrue("gate must stay parked while the latch is set", gate.isActive)

        control.resumeAll()

        assertTrue(withTimeout(5_000) { gate.await() })
    }

    @Test
    fun `a cancel landing while parked wakes the gate with false`() = runBlocking {
        val control = ArchiveDownloadQueueControl()
        val snapshot = control.currentGeneration()
        control.pauseAll()

        val gate = async { control.awaitProceed(snapshot) }
        delay(300)
        assertTrue(gate.isActive)

        control.cancelAll()

        assertFalse(withTimeout(5_000) { gate.await() })
    }

    @Test
    fun `resume clears the latch and cancel bumps the generation monotonically`() {
        val control = ArchiveDownloadQueueControl()
        val start = control.currentGeneration()

        control.pauseAll()
        assertTrue(control.paused.value)
        control.resumeAll()
        assertFalse(control.paused.value)

        control.cancelAll()
        control.cancelAll()
        assertEquals(start + 2, control.currentGeneration())
    }
}
