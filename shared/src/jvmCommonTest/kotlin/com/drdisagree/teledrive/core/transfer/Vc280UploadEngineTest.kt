package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 upload-engine RED, from the 2026-12-30 proof:
 * original TeleDrive 1.8.1 PC sustained 10.4-11.3 MB/s on a
 * 2.4 GB file, same PC/network/account, no zero gaps, queued
 * smalls seconds each; Pranto Drive averaged 1.2 MB/s in
 * bursts with "No movement" gaps (Note 83).
 *
 * Diff-audit cause (upstream-src vs ours): upstream claims
 * uploads SERIAL (TransferQueueDrainer includeUploads =
 * !uploading, "uploads remain serial even with six configured
 * slots") and lets TDLib parallelise parts inside the one
 * file. Ours removed the serial lane: up to 6 claimed
 * uploads, byte gate admitting 3 large files at once. Each
 * extra large file multiplies in-flight saveFilePart
 * requests; the server answers parts with
 * FLOOD_PREMIUM_WAIT_X (the recorded speed-limit signals),
 * so movement becomes burst-wait-burst at a fraction of
 * line speed. The fix restores one large byte lane (the
 * proven upstream shape) inside the user's 1-6 active
 * slots: preparation and small files still run beside the
 * big file, the next large starts the moment the lane
 * frees, and no banner blames Telegram/Premium.
 */
class Vc280UploadEngineTest {

    private val big = 2_400_000_000L
    private val small = 2_000_000L

    @Test
    fun oneLargeByteLaneAtEveryUserMax() {
        for (userMax in 1..6) {
            assertTrue(
                "first large admitted at max $userMax",
                UploadByteGate.canAdmit(0, big, userMax)
            )
            assertFalse(
                "second large never admitted at max $userMax",
                UploadByteGate.canAdmit(1, 1, big, userMax)
            )
            assertFalse(UploadByteGate.canAdmit(3, 1, big, userMax))
        }
        assertEquals(1, UploadByteGate.MAX_BYTE_SLOTS)
    }

    @Test
    fun smallNeverBesideBigVc281() {
        // vc281 supersedes the vc280 overtake: one
        // outgoing at a time, every size, every max.
        assertTrue(UploadByteGate.canAdmit(1, 1, small, 2)) // vc282
        assertTrue(UploadByteGate.canAdmit(5, 1, small, 6)) // vc282
        assertFalse(UploadByteGate.canAdmit(1, small, 1))
        assertTrue(UploadByteGate.canAdmit(0, small, 1))
    }

    @Test
    fun nextOutgoingStartsInstantlyVc281() =
        runBlocking {
            val gate = UploadByteGate()
            val a = gate.acquire(big, 6)
            val sDeferred = async { gate.acquire(small, 6) }
            delay(120L)
            assertTrue(sDeferred.isCompleted) // vc282 small beside
            a.release()
            val s1 = withTimeout(1_000L) { sDeferred.await() }
            s1.release()
        }

    @Test
    fun fifoOrderVc281() = runBlocking {
        val gate = UploadByteGate()
        val a = gate.acquire(big, 2)
        val bDeferred = async { gate.acquire(big, 2) }
        delay(80L)
        val sDeferred = async { gate.acquire(small, 2) }
        delay(120L)
        assertFalse(bDeferred.isCompleted)
        assertTrue(sDeferred.isCompleted) // vc282 small overtakes waiting large
        a.release()
        val b = withTimeout(1_000L) { bDeferred.await() }
        b.release()
        val s1 = withTimeout(1_000L) { sDeferred.await() }
        s1.release()
    }

    @Test
    fun percentIs100OnlyWhenFinished() {
        val engine = TransferTruthEngine()
        fun row(state: TransferState) = TransferTask(
            id = "a", type = TransferType.UPLOAD, fileId = "a",
            displayName = "file.bin", sizeBytes = 1_000L,
            transferredBytes = 1_000L, state = state,
            priority = 0, errorMessage = null,
            speedBytesPerSecond = 0L, stage = null,
            createdAt = 0L, updatedAt = 0L, completedAt = null
        )
        val running = engine.update(
            listOf(row(TransferState.RUNNING)), 0, 1, 0L
        )
        assertEquals(
            "bytes up but not finished: never 100",
            99, running.perTransfer["a"]!!.percent
        )
        val done = engine.update(
            listOf(row(TransferState.COMPLETED)), 0, 1, 1_000L
        )
        assertEquals(100, done.perTransfer["a"]!!.percent)
    }

    @Test
    fun noMovementTextBlamesNobody() {
        val text = noMovementText(12_000L)
        assertTrue(text.contains("No movement for 12s"))
        assertFalse(text.contains("Telegram"))
        assertFalse(text.contains("Premium"))
    }
}
