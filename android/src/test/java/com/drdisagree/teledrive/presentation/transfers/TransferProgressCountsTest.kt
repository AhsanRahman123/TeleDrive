package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.model.TransferType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc234: honest batch counts. The field complaint: uploading 131 images,
 * the bubble sat at "0% overall" while uploads completed, because the
 * overall percent divided unfinished transferred bytes by unfinished
 * total bytes — finished items left both sides of the ratio. These tests
 * prove the replacement: true counts that advance as items complete, a
 * percent derived from those same counts beside them, the download side
 * the same, and the finished/idle state unchanged.
 */
class TransferProgressCountsTest {

    private fun totals(
        uploadingUnfinished: Int = 0,
        uploadingCompleted: Int = 0,
        downloadingUnfinished: Int = 0,
        downloadingCompleted: Int = 0
    ) = TransferTotals(
        uploadingTransferredBytes = 0,
        uploadingTotalBytes = 0,
        downloadingTransferredBytes = 0,
        downloadingTotalBytes = 0,
        uploadingUnfinishedCount = uploadingUnfinished,
        downloadingUnfinishedCount = downloadingUnfinished,
        uploadingCompletedCount = uploadingCompleted,
        downloadingCompletedCount = downloadingCompleted
    )

    @Test
    fun `upload counts advance as items complete - 131 images`() {
        val session = TransferProgressSession()
        // History from earlier batches must not inflate this one.
        var counts = session.update(totals(uploadingUnfinished = 131, uploadingCompleted = 57))
        assertEquals(0, counts.uploading.done)
        assertEquals(131, counts.uploading.total)
        assertEquals(131, counts.uploading.left)
        assertEquals(0f, counts.uploading.progress, 0.0001f)

        counts = session.update(totals(uploadingUnfinished = 130, uploadingCompleted = 58))
        assertEquals(1, counts.uploading.done)
        assertEquals(131, counts.uploading.total)
        assertEquals(130, counts.uploading.left)
        // The percent moves at the first completion — never pinned at 0%
        // while items complete.
        assertTrue(counts.uploading.progress > 0f)
        assertEquals(1f / 131f, counts.uploading.progress, 0.0001f)

        counts = session.update(totals(uploadingUnfinished = 119, uploadingCompleted = 69))
        assertEquals(12, counts.uploading.done)
        assertEquals(131, counts.uploading.total)
        assertEquals(119, counts.uploading.left)
        assertEquals(12f / 131f, counts.uploading.progress, 0.0001f)

        counts = session.update(totals(uploadingUnfinished = 1, uploadingCompleted = 187))
        assertEquals(130, counts.uploading.done)
        assertEquals(131, counts.uploading.total)
        assertEquals(1, counts.uploading.left)
        // Never 100% while anything is left.
        assertTrue(counts.uploading.progress < 1f)

        // Batch finished: session resets, idle state exactly as before.
        counts = session.update(totals(uploadingUnfinished = 0, uploadingCompleted = 188))
        assertFalse(counts.hasWork)
        assertEquals(0, counts.uploading.total)
        assertEquals(0f, counts.overall.progress, 0.0001f)
    }

    @Test
    fun `download counts advance the same way`() {
        val session = TransferProgressSession()
        var counts = session.update(totals(downloadingUnfinished = 20, downloadingCompleted = 3))
        assertEquals(0, counts.downloading.done)
        assertEquals(20, counts.downloading.total)
        assertEquals(20, counts.downloading.left)

        counts = session.update(totals(downloadingUnfinished = 17, downloadingCompleted = 6))
        assertEquals(3, counts.downloading.done)
        assertEquals(20, counts.downloading.total)
        assertEquals(17, counts.downloading.left)
        assertEquals(3f / 20f, counts.downloading.progress, 0.0001f)
        assertEquals(3f / 20f, counts.overall.progress, 0.0001f)
    }

    @Test
    fun `mixed directions keep separate truthful counts`() {
        val session = TransferProgressSession()
        session.update(
            totals(
                uploadingUnfinished = 131, uploadingCompleted = 0,
                downloadingUnfinished = 20, downloadingCompleted = 0
            )
        )
        val counts = session.update(
            totals(
                uploadingUnfinished = 119, uploadingCompleted = 12,
                downloadingUnfinished = 17, downloadingCompleted = 3
            )
        )
        assertEquals(12, counts.uploading.done)
        assertEquals(131, counts.uploading.total)
        assertEquals(119, counts.uploading.left)
        assertEquals(3, counts.downloading.done)
        assertEquals(20, counts.downloading.total)
        assertEquals(17, counts.downloading.left)
        assertEquals(15, counts.overall.done)
        assertEquals(151, counts.overall.total)
        assertEquals(136, counts.overall.left)
        assertEquals(15f / 151f, counts.overall.progress, 0.0001f)
    }

    @Test
    fun `items queued mid-batch grow the total, done never drops`() {
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 10, uploadingCompleted = 0))
        var counts = session.update(totals(uploadingUnfinished = 5, uploadingCompleted = 5))
        assertEquals(5, counts.uploading.done)
        assertEquals(10, counts.uploading.total)

        // Ten more queued while five remain: total grows, done holds.
        counts = session.update(totals(uploadingUnfinished = 15, uploadingCompleted = 5))
        assertEquals(5, counts.uploading.done)
        assertEquals(20, counts.uploading.total)
        assertEquals(15, counts.uploading.left)
    }

    @Test
    fun `clearing finished mid-batch does not reset done`() {
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 10, uploadingCompleted = 40))
        var counts = session.update(totals(uploadingUnfinished = 6, uploadingCompleted = 44))
        assertEquals(4, counts.uploading.done)

        // User clears finished: completed history drops to zero.
        counts = session.update(totals(uploadingUnfinished = 6, uploadingCompleted = 0))
        assertEquals(4, counts.uploading.done)
        assertEquals(10, counts.uploading.total)
        assertEquals(6, counts.uploading.left)

        counts = session.update(totals(uploadingUnfinished = 5, uploadingCompleted = 1))
        assertEquals(5, counts.uploading.done)
        assertEquals(10, counts.uploading.total)
    }

    @Test
    fun `failed items leave the batch and retry re-enters it`() {
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 10, uploadingCompleted = 0))
        // Two complete, one fails: left falls by three, done rises by two.
        var counts = session.update(totals(uploadingUnfinished = 7, uploadingCompleted = 2))
        assertEquals(2, counts.uploading.done)
        assertEquals(9, counts.uploading.total)
        assertEquals(7, counts.uploading.left)

        // The failed item is retried: back into left and total.
        counts = session.update(totals(uploadingUnfinished = 8, uploadingCompleted = 2))
        assertEquals(2, counts.uploading.done)
        assertEquals(10, counts.uploading.total)
        assertEquals(8, counts.uploading.left)
    }

    @Test
    fun `feeding identical totals twice is a no-op`() {
        // The bubble and the Transfers screen hold different ViewModel
        // instances feeding one shared session; double-feeding must not
        // double-count completions.
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 10, uploadingCompleted = 0))
        val first = session.update(totals(uploadingUnfinished = 8, uploadingCompleted = 2))
        val second = session.update(totals(uploadingUnfinished = 8, uploadingCompleted = 2))
        assertEquals(first, second)
        assertEquals(2, second.uploading.done)
    }

    @Test
    fun `a new batch after idle re-baselines against history`() {
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 5, uploadingCompleted = 100))
        session.update(totals(uploadingUnfinished = 0, uploadingCompleted = 105))
        val counts = session.update(totals(uploadingUnfinished = 3, uploadingCompleted = 105))
        assertEquals(0, counts.uploading.done)
        assertEquals(3, counts.uploading.total)
        assertEquals(3, counts.uploading.left)
    }

    @Test
    fun `summary percent derives from the counts and finished state is unchanged`() {
        fun task(id: String, state: TransferState) = TransferTask(
            id = id, type = TransferType.UPLOAD, fileId = "file-$id",
            displayName = id, sizeBytes = 100, transferredBytes = 0,
            state = state, priority = 0, errorMessage = null,
            speedBytesPerSecond = 0, createdAt = 0, updatedAt = 0,
            completedAt = null
        )
        val counts = TransferProgressCounts(
            uploading = TransferDirectionCounts(done = 12, left = 119)
        )
        val running = summarizeTransfers(
            TransfersUiState(
                active = listOf(task("up", TransferState.RUNNING)),
                activeTotal = 119,
                loading = false
            ),
            nowMillis = 0,
            counts = counts
        )
        assertTrue(running.hasUnfinishedWork)
        assertTrue(running.hasOverallProgress)
        assertEquals(12, running.counts.uploading.done)
        assertEquals(131, running.counts.uploading.total)
        assertEquals(119, running.counts.uploading.left)
        assertEquals(12f / 131f, running.overallProgress, 0.0001f)
        assertEquals(12f / 131f, running.uploadingProgress, 0.0001f)
        assertEquals(0f, running.downloadingProgress, 0.0001f)

        // Finished: no unfinished work, no percent — the bubble's check
        // state, exactly as vc233.
        val finished = summarizeTransfers(
            TransfersUiState(
                completed = listOf(task("done", TransferState.COMPLETED)),
                completedTotal = 1,
                loading = false
            ),
            nowMillis = 0,
            counts = TransferProgressCounts()
        )
        assertFalse(finished.hasUnfinishedWork)
        assertFalse(finished.hasOverallProgress)
        assertEquals(0f, finished.overallProgress, 0.0001f)
    }

    @Test
    fun `vc259 preparing files count in batch total from the start`() {
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 0, uploadingCompleted = 10))
        // Five picked, still preparing: bubble/panel/toast agree on 5.
        var counts = session.addPendingImports(5)
        assertEquals(5, counts.uploading.total)
        assertEquals(5, counts.uploading.left)
        assertEquals(0, counts.uploading.done)
        // First file enqueues: pending 4 + queued 1, total still 5.
        session.addPendingImports(-1)
        counts = session.update(totals(uploadingUnfinished = 1, uploadingCompleted = 10))
        assertEquals(5, counts.uploading.total)
        assertEquals(5, counts.uploading.left)
        // Rest enqueue, then completions advance done, total steady.
        session.addPendingImports(-4)
        counts = session.update(totals(uploadingUnfinished = 5, uploadingCompleted = 10))
        assertEquals(5, counts.uploading.total)
        counts = session.update(totals(uploadingUnfinished = 3, uploadingCompleted = 12))
        assertEquals(2, counts.uploading.done)
        assertEquals(5, counts.uploading.total)
        assertEquals(3, counts.uploading.left)
        // Cancel mid-preparation never leaves phantom counts.
        session.addPendingImports(2)
        counts = session.addPendingImports(-2)
        assertEquals(3, counts.uploading.left)
    }

    @Test
    fun `vc276 pending bytes and done survive staggered enqueue`() {
        // Note 48 shape: 4 small + 1 big picked; smalls finish
        // while the big file is still preparing.
        val session = TransferProgressSession()
        session.update(totals(uploadingUnfinished = 0, uploadingCompleted = 10))
        var counts = session.addPendingImports(5, 2_800L)
        assertEquals(5, counts.pendingCount)
        assertEquals(2_800L, counts.pendingBytes)
        // Smalls enqueue and complete; big still preparing.
        repeat(4) { session.pendingImportEnqueued(250L) }
        counts = session.update(
            totals(uploadingUnfinished = 4, uploadingCompleted = 10)
        )
        assertEquals(1_800L, counts.pendingBytes)
        counts = session.update(
            totals(uploadingUnfinished = 0, uploadingCompleted = 14)
        )
        // Done must not reset while the big file prepares.
        assertEquals(4, counts.uploading.done)
        assertEquals(5, counts.uploading.total)
        assertEquals(1, counts.uploading.left)
        // Big enqueues: pending clears, counts stay 4 of 5.
        session.pendingImportEnqueued(1_800L)
        counts = session.update(
            totals(uploadingUnfinished = 1, uploadingCompleted = 14)
        )
        assertEquals(0L, counts.pendingBytes)
        assertEquals(4, counts.uploading.done)
        assertEquals(5, counts.uploading.total)
    }

    @Test
    fun `vc259 moving upload never reads no recent progress`() {
        val now = 1_000_000L
        // Bytes advancing, progress write 6 s ago: still Running.
        assertEquals(
            RunningProgressLabel.RUNNING,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 670, sizeBytes = 1000,
                updatedAt = now - 6_000, nowMillis = now
            )
        )
        // 94% and quiet 6 s: finishing, not stalled.
        assertEquals(
            RunningProgressLabel.FINISHING_UPLOAD,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 940, sizeBytes = 1000,
                updatedAt = now - 6_000, nowMillis = now
            )
        )
        // Truly quiet past the defined 15 s window at 67%: stalled label.
        assertEquals(
            RunningProgressLabel.NO_RECENT_PROGRESS,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 670, sizeBytes = 1000,
                updatedAt = now - 16_000, nowMillis = now
            )
        )
    }

    @Test
    fun `vc260 preparing and waiting for telegram are distinct zero byte truths`() {
        val now = 1_000_000L
        // Claimed slot, local preparation: Preparing, however long it
        // takes — never "No recent progress" at zero bytes.
        assertEquals(
            RunningProgressLabel.PREPARING,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 0, sizeBytes = 1000,
                updatedAt = now - 60_000, nowMillis = now,
                stage = TransferStage.PREPARING
            )
        )
        // Send issued, Telegram has not moved a byte: waiting, and it
        // outranks the stalled label at zero bytes.
        assertEquals(
            RunningProgressLabel.WAITING_FOR_TELEGRAM,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 0, sizeBytes = 1000,
                updatedAt = now - 60_000, nowMillis = now,
                stage = null
            )
        )
        assertEquals(
            RunningProgressLabel.WAITING_FOR_TELEGRAM,
            runningProgressLabel(
                TransferType.BACKUP, TransferState.RUNNING,
                transferredBytes = 0, sizeBytes = 1000,
                updatedAt = now, nowMillis = now,
                stage = null
            )
        )
        // Bytes moving: plain Running. Downloads keep their wording.
        assertEquals(
            RunningProgressLabel.RUNNING,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.RUNNING,
                transferredBytes = 10, sizeBytes = 1000,
                updatedAt = now, nowMillis = now,
                stage = null
            )
        )
        assertEquals(
            RunningProgressLabel.RUNNING,
            runningProgressLabel(
                TransferType.DOWNLOAD, TransferState.RUNNING,
                transferredBytes = 0, sizeBytes = 1000,
                updatedAt = now, nowMillis = now,
                stage = null
            )
        )
        // A paused row is never Preparing.
        assertEquals(
            RunningProgressLabel.RUNNING,
            runningProgressLabel(
                TransferType.UPLOAD, TransferState.PAUSED,
                transferredBytes = 0, sizeBytes = 1000,
                updatedAt = now, nowMillis = now,
                stage = TransferStage.PREPARING
            )
        )
    }
}
