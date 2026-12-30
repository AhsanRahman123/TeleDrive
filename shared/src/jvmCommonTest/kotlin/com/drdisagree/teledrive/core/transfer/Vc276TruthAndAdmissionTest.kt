package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.async
import org.junit.Test

/**
 * vc276 RED (Notes 47/48/49): R1-R7 percent/counts/speed truth
 * and the timed byte-movement designs T1-T4 expressed as
 * simulations the engine/admission policy must satisfy.
 * Device rows T1-T4 (true network gaps on the itel S23) stay
 * named device-only in the delivery gate.
 */
class Vc276TruthAndAdmissionTest {

    private fun row(
        id: String,
        transferred: Long,
        size: Long,
        state: TransferState = TransferState.RUNNING,
        updatedAt: Long = 0L,
        stage: TransferStage? = null
    ) = TransferTask(
        id = id, type = TransferType.UPLOAD, fileId = id,
        displayName = "$id.bin", sizeBytes = size,
        transferredBytes = transferred, state = state,
        priority = 0, errorMessage = null, speedBytesPerSecond = 0L,
        stage = stage, createdAt = 0L, updatedAt = updatedAt,
        completedAt = null
    )

    // R1: 4 small files complete over a small denominator, then
    // the 1.8 GB file joins at 7% — percent is the true batch
    // percent (~39-40%), never the latched 100 (Note 48).
    @Test
    fun r1GrowingBatchPercentIsTrueNeverLatched100() {
        val engine = TransferTruthEngine()
        // Small files alone: 1000 of 1000 bytes, still finishing.
        engine.update(
            listOf(row("small", 1_000L, 1_000L)), 3, 1, 0L,
            batchCompletedBytes = 0L
        )
        // Small files done (1000 batch bytes), big file at
        // 126/1800: true = 1126/2800 = 40%.
        val snap = engine.update(
            listOf(row("big", 126L, 1_800L, updatedAt = 1_000L)),
            4, 1, 1_000L, batchCompletedBytes = 1_000L
        )
        assertEquals(40, snap.aggregatePercent)
        assertEquals(1_126L, snap.doneBytes)
        assertEquals(2_800L, snap.totalBytes)
    }

    // R3: empty/filtered row set + batch bytes + left>0 can
    // never produce 100. Guardian defect 1: the finishing
    // shape too — one bytes-complete row still sending/
    // finishing with left=1 (the "100% · 4/5 done · 1 left"
    // Pranto saw) caps at 99, never 100.
    @Test
    fun r3EmptyRowsWithLeftNever100() {
        val engine = TransferTruthEngine()
        val snap = engine.update(
            emptyList(), 4, 1, 0L, batchCompletedBytes = 1_000L
        )
        assertTrue(
            "percent ${snap.aggregatePercent} must be < 100 while left>0",
            snap.aggregatePercent < 100
        )
        val finishing = engine.update(
            listOf(row("big", 1_800L, 1_800L)), 4, 1, 1_000L,
            batchCompletedBytes = 1_000L
        )
        assertEquals(
            "bytes-complete finishing row with left=1 caps at 99",
            99, finishing.aggregatePercent
        )
    }

    // R6: percent < 100 while remaining bytes > 0, including
    // the finishing phase of the last-but-one file; 100 only
    // when every byte is done AND nothing is left. Guardian
    // defect 1: bytes all done but left>0 (finishing/pacer
    // wait) is 99; left=0 is the only 100.
    @Test
    fun r6PercentBelow100WhileBytesRemain() {
        val engine = TransferTruthEngine()
        val snap = engine.update(
            listOf(
                row("a", 1_000L, 1_000L),
                row("b", 900L, 1_800L, updatedAt = 0L)
            ),
            0, 2, 0L
        )
        assertTrue(snap.aggregatePercent < 100)
        assertEquals(67, snap.aggregatePercent)
        // Every byte done, one file still finishing: 99.
        val finishing = engine.update(
            listOf(row("a", 1_000L, 1_000L)), 4, 1, 1_000L,
            aggregateDoneBytes = 2_800L,
            aggregateTotalBytes = 2_800L
        )
        assertEquals(99, finishing.aggregatePercent)
        // Nothing left: 100 is allowed.
        val done = engine.update(
            emptyList(), 5, 0, 2_000L,
            aggregateDoneBytes = 2_800L,
            aggregateTotalBytes = 2_800L
        )
        assertEquals(100, done.aggregatePercent)
    }

    // R7 + ETA gate: burst 10 kB/s for 4 s, then a 16 s stall.
    // Sustained rate including the gap is ~2 kB/s, so speed and
    // ETA stay present and honest instead of blanking (row) or
    // extrapolating the burst (false 17 m, Note 49 05:02).
    @Test
    fun r7SustainedSpeedAndEtaIncludeStallGaps() {
        val engine = TransferTruthEngine()
        val size = 100_000L
        engine.update(listOf(row("big", 0L, size)), 0, 1, 0L)
        var snap = engine.update(
            listOf(row("big", 40_000L, size, updatedAt = 4_000L)),
            0, 1, 4_000L
        )
        // Full speed from the first seconds of movement.
        assertTrue(
            "early speed ${snap.aggregateSpeedBytesPerSecond}",
            snap.aggregateSpeedBytesPerSecond >= 8_000L
        )
        // 16 s of no movement: sustained ~40k/20s = 2 kB/s.
        snap = engine.update(
            listOf(row("big", 40_000L, size, updatedAt = 4_000L)),
            0, 1, 20_000L
        )
        assertTrue(
            "sustained speed ${snap.aggregateSpeedBytesPerSecond} " +
                "must stay present and include the gap",
            snap.aggregateSpeedBytesPerSecond in 1_500L..2_600L
        )
        val eta = snap.aggregateEtaSeconds
        assertTrue("ETA must stay present during a stall", eta != null)
        // Remaining 60 kB at ~2 kB/s = ~30 s, never burst ETA ~6 s.
        assertTrue("ETA $eta must include stall gaps", eta!! in 23L..40L)
    }

    // Note 75: prepared-but-slot-waiting is its own phase and
    // waiting stage, never Preparing or Waiting for Telegram.
    @Test
    fun note75WaitingSlotIsTruthfulPhase() {
        val engine = TransferTruthEngine()
        val snap = engine.update(
            listOf(
                row(
                    "big", 0L, 1_800L,
                    stage = TransferStage.WAITING_SLOT
                )
            ),
            0, 1, 0L
        )
        assertEquals(
            TransferPhase.WAITING_SLOT,
            snap.perTransfer.getValue("big").phase
        )
        assertEquals(TransferStage.WAITING_SLOT, snap.waitingStage)
        assertEquals(0L, snap.aggregateSpeedBytesPerSecond)
    }

    // T2 admission/priority (vc277 revision): large files
    // share one TDLib priority so none starves another;
    // a small file is exactly one step above because
    // equal TDLib priority is documented FIFO, which
    // defeated the byte gate's small-file overtake in
    // vc276. Claim order still favours small files.
    @Test
    fun t2UserUploadsShareOneTdlibPriority() {
        val small = UploadPriority.tdlibPriority(500_000L)
        val medium = UploadPriority.tdlibPriority(50_000_000L)
        val big = UploadPriority.tdlibPriority(1_800_000_000L)
        assertEquals(big + 1, small)
        assertEquals(medium, big)
        assertTrue(
            UploadPriority.claimPriority(500_000L) >
                UploadPriority.claimPriority(1_800_000_000L)
        )
    }

    // vc280 admission (supersedes vc276 three-large cap,
    // which collapsed movement to burst-wait-burst at
    // 1.2 MB/s average, Note 83; original app proof
    // 2026-12-30 sustained 10.4-11.3 MB/s serial): one
    // large byte lane at every user max, smalls overtake
    // beside it up to the user's maximum, max 1 serial.
    @Test
    fun t2ByteGateAdmissionPolicy() {
        val big = 1_800_000_000L
        val small = 2_000_000L
        assertTrue(UploadByteGate.canAdmit(0, big, 6))
        assertFalse(UploadByteGate.canAdmit(1, big, 6))
        assertFalse(UploadByteGate.canAdmit(2, big, 6))
        assertFalse(UploadByteGate.canAdmit(3, big, 6))
        assertTrue(UploadByteGate.canAdmit(3, small, 6))
        assertTrue(UploadByteGate.canAdmit(5, small, 6))
        assertFalse(UploadByteGate.canAdmit(6, small, 6))
        assertFalse(UploadByteGate.canAdmit(1, small, 1))
        assertFalse(UploadByteGate.canAdmit(1, big, 2))
        assertTrue(UploadByteGate.canAdmit(1, small, 2))
        assertFalse(UploadByteGate.canAdmit(2, small, 2))
    }

    // Timed simulation: big A moving, small D overtakes at
    // once, big B waits for the lane and starts the moment
    // A finishes — no preemption, small never waits for a
    // big file, next large never waits for a poll.
    @Test
    fun t2ByteGateSmallOvertakesBigWaitsForLane() =
        kotlinx.coroutines.runBlocking {
            val scope = this
            val gate = UploadByteGate()
            val big = 1_800_000_000L
            val a = gate.acquire(big, 6)
            val d = kotlinx.coroutines.withTimeout(1_000L) {
                gate.acquire(2_000_000L, 6)
            }
            val bDeferred = scope.async {
                gate.acquire(big, 6)
            }
            kotlinx.coroutines.delay(150L)
            assertTrue(!bDeferred.isCompleted)
            d.release()
            kotlinx.coroutines.delay(50L)
            assertTrue(!bDeferred.isCompleted)
            a.release()
            val b = kotlinx.coroutines.withTimeout(1_000L) {
                bDeferred.await()
            }
            b.release()
        }
}
