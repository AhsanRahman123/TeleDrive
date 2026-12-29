package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc275 Notes 4+11: one transfer truth for row/island/bubble/notification. */
class TransferTruthEngineTest {

    private fun row(
        id: String = "a",
        transferred: Long,
        size: Long = 1_000L,
        state: TransferState = TransferState.RUNNING,
        stage: TransferStage? = null,
        updatedAt: Long = 0L,
        type: TransferType = TransferType.UPLOAD,
        name: String = "file.bin"
    ) = TransferTask(
        id = id, type = type, fileId = id, displayName = name,
        sizeBytes = size, transferredBytes = transferred, state = state,
        priority = 0, errorMessage = null, speedBytesPerSecond = 999L,
        stage = stage, createdAt = 0L, updatedAt = updatedAt,
        completedAt = null
    )

    @Test
    fun `finishing at 100 percent is stable with no speed or eta`() {
        val engine = TransferTruthEngine()
        var now = 0L
        engine.update(listOf(row(transferred = 500L)), 0, 1, now)
        now = 1_000L
        var snap = engine.update(
            listOf(row(transferred = 1_000L, updatedAt = now)), 0, 1, now
        )
        assertEquals(TransferPhase.FINISHING, snap.perTransfer["a"]!!.phase)
        assertEquals(0L, snap.perTransfer["a"]!!.speedBytesPerSecond)
        assertNull(snap.perTransfer["a"]!!.etaSeconds)
        // Repeated same-byte events for 30 s never flip back to Running.
        repeat(30) {
            now += 1_000L
            snap = engine.update(
                listOf(row(transferred = 1_000L, updatedAt = now)), 0, 1, now
            )
            assertEquals(
                TransferPhase.FINISHING, snap.perTransfer["a"]!!.phase
            )
            assertEquals(0L, snap.aggregateSpeedBytesPerSecond)
        }
    }

    @Test
    fun `near end quiet upload latches finishing`() {
        val engine = TransferTruthEngine()
        engine.update(listOf(row(transferred = 940L, updatedAt = 0L)), 0, 1, 0L)
        val snap = engine.update(
            listOf(row(transferred = 940L, updatedAt = 0L)), 0, 1, 6_000L
        )
        assertEquals(TransferPhase.FINISHING, snap.perTransfer["a"]!!.phase)
        // Later movement does not return it to Running.
        val later = engine.update(
            listOf(row(transferred = 960L, updatedAt = 7_000L)), 0, 1, 7_000L
        )
        assertEquals(TransferPhase.FINISHING, later.perTransfer["a"]!!.phase)
    }

    @Test
    fun `frozen bytes decay sustained speed including the gap`() {
        // vc276 Note 49: speed/ETA are sustained (gap included),
        // never blank and never burst-extrapolated.
        val engine = TransferTruthEngine()
        engine.update(listOf(row(transferred = 0L)), 0, 1, 0L)
        val moving = engine.update(
            listOf(row(transferred = 400L, updatedAt = 1_000L)), 0, 1, 1_000L
        )
        assertTrue(moving.aggregateSpeedBytesPerSecond > 0L)
        val frozen = engine.update(
            listOf(row(transferred = 400L, updatedAt = 1_000L)), 0, 1, 3_600L
        )
        // 400 bytes over 3.6 s sustained, ETA from that rate.
        assertTrue(
            frozen.aggregateSpeedBytesPerSecond in 80L..160L
        )
        assertTrue(frozen.aggregateEtaSeconds != null)
        assertEquals(40, frozen.aggregatePercent)
    }

    @Test
    fun `completion and queued preexisting bytes do not spike speed`() {
        val engine = TransferTruthEngine()
        engine.update(listOf(row(transferred = 0L)), 0, 1, 0L)
        engine.update(
            listOf(row(transferred = 500L, updatedAt = 1_000L)), 0, 1, 1_000L
        )
        // File completes: leaves rows, batch-completed bytes jump.
        val done = engine.update(
            emptyList(), 1, 0, 2_000L, batchCompletedBytes = 1_000L
        )
        assertEquals(0L, done.aggregateSpeedBytesPerSecond)
        // A queued row joining with pre-existing bytes creates no speed.
        val joined = engine.update(
            listOf(
                row(
                    id = "b", transferred = 900L,
                    state = TransferState.QUEUED, updatedAt = 3_000L
                )
            ),
            1, 1, 3_000L, batchCompletedBytes = 1_000L
        )
        assertEquals(0L, joined.aggregateSpeedBytesPerSecond)
    }

    @Test
    fun `aggregate percent is true when batch grows`() {
        // vc276 Note 48: this test previously locked in the
        // false-100 latch. A grown denominator must read the
        // true percent (800/2000 = 40), never a held high-water.
        val engine = TransferTruthEngine()
        val first = engine.update(
            listOf(row(transferred = 800L, updatedAt = 0L)), 0, 1, 0L
        )
        assertEquals(80, first.aggregatePercent)
        val grown = engine.update(
            listOf(
                row(transferred = 800L, updatedAt = 1_000L),
                row(id = "b", transferred = 0L, updatedAt = 1_000L)
            ),
            0, 2, 1_000L
        )
        assertEquals(40, grown.aggregatePercent)
        assertEquals(2, grown.totalCount)
    }

    @Test
    fun `agreement invariant row sum equals aggregate`() {
        val engine = TransferTruthEngine()
        engine.update(
            listOf(row(transferred = 0L), row(id = "b", transferred = 0L)),
            0, 2, 0L
        )
        val snap = engine.update(
            listOf(
                row(transferred = 300L, updatedAt = 1_000L),
                row(id = "b", transferred = 100L, updatedAt = 1_000L)
            ),
            0, 2, 1_000L
        )
        assertEquals(
            snap.perTransfer.values.sumOf { it.speedBytesPerSecond },
            snap.aggregateSpeedBytesPerSecond
        )
        assertEquals("file.bin", snap.currentName)
        assertEquals(2, snap.runningCount)
    }

    @Test
    fun `waiting stage is the phase and carries no speed`() {
        val engine = TransferTruthEngine()
        val snap = engine.update(
            listOf(
                row(
                    transferred = 0L,
                    stage = TransferStage.WAITING_TELEGRAM
                )
            ),
            0, 1, 0L
        )
        assertEquals(
            TransferPhase.WAITING_TELEGRAM, snap.perTransfer["a"]!!.phase
        )
        assertEquals(0L, snap.perTransfer["a"]!!.speedBytesPerSecond)
    }

    @Test
    fun `new batch after finished batch does not inherit stale 100`() {
        val engine = TransferTruthEngine()
        val full = engine.update(
            listOf(row(transferred = 1_000L, updatedAt = 0L)), 0, 1, 0L
        )
        // Guardian defect 1: bytes complete but left=1
        // (finishing) caps the aggregate at 99, never 100.
        assertEquals(99, full.aggregatePercent)
        // Worker early-returned on empty active, so no idle
        // update was ever observed; a disjoint new batch at
        // 10% must read 10, not the stale latch.
        val next = engine.update(
            listOf(
                row(
                    id = "b", transferred = 100L, updatedAt = 1_000L
                )
            ),
            0, 1, 1_000L
        )
        assertEquals(10, next.aggregatePercent)
    }

    @Test
    fun `concurrent row and snapshot updates stay consistent`() {
        val engine = TransferTruthEngine()
        val errors = java.util.Collections.synchronizedList(
            mutableListOf<Throwable>()
        )
        val threads = (0 until 8).map { t ->
            Thread {
                try {
                    repeat(500) { i ->
                        val r = row(
                            id = "r${t % 3}",
                            transferred = (i % 900).toLong(),
                            updatedAt = i.toLong()
                        )
                        engine.updateRow(r, i.toLong())
                        engine.update(listOf(r), 0, 1, i.toLong())
                    }
                } catch (e: Throwable) {
                    errors += e
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(errors.isEmpty())
    }
}
