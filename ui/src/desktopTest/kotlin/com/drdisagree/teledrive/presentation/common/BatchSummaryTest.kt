package com.drdisagree.teledrive.presentation.common

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.domain.model.BatchEnqueueOutcome
import com.drdisagree.teledrive.domain.model.BatchSkipReason
import com.drdisagree.teledrive.presentation.transfers.pruneTransferSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc241: batch actions say what was added and what was skipped, grouped by
 * reason — a partial batch never reads as a full one. Selection pruning
 * keeps bulk actions off invisible rows (vc240 item 1 class).
 */
class BatchSummaryTest {

    @Test
    fun `full batch has no skip text`() {
        assertEquals(
            "12 queued for download.",
            batchSummaryMessage(
                addedText = "12 queued for download.",
                nothingText = "Nothing was queued for download.",
                added = 12
            )
        )
    }

    @Test
    fun `partial batch groups skips by reason, largest first`() {
        assertEquals(
            "Queued 12 for download. Skipped 3: 2 no copy in Telegram yet, " +
                "1 not enough free space.",
            batchSummaryMessage(
                addedText = "Queued 12 for download.",
                nothingText = "Nothing was queued for download.",
                added = 12,
                skippedReasons = listOf(
                    batchSkipReasonText(AppError.NoRemoteCopy),
                    batchSkipReasonText(AppError.InsufficientStorage(10, 1)),
                    batchSkipReasonText(AppError.NoRemoteCopy)
                )
            )
        )
    }

    @Test
    fun `total failure is said out loud with reasons`() {
        assertEquals(
            "Nothing was queued for upload. Skipped 2: 2 no copy on this device.",
            batchSummaryMessage(
                addedText = "2 queued for upload.",
                nothingText = "Nothing was queued for upload.",
                added = 0,
                skippedReasons = listOf(
                    batchSkipReasonText(AppError.NoLocalCopy),
                    batchSkipReasonText(AppError.NoLocalCopy)
                )
            )
        )
    }

    @Test
    fun `already queued is reported separately from skips`() {
        val outcome = BatchEnqueueOutcome(
            added = 3,
            alreadyQueued = 2,
            skippedByReason = mapOf(BatchSkipReason.NO_LOCAL_COPY to 1)
        )
        assertEquals(
            "3 queued for backup. 2 were already queued. " +
                "Skipped 1: 1 no copy on this device.",
            batchEnqueueSummaryMessage(
                outcome,
                addedText = { "$it queued for backup." },
                nothingText = "Nothing new was queued for backup."
            )
        )
    }

    @Test
    fun `single rejection kind is named by its real error`() {
        val outcome = BatchEnqueueOutcome(
            added = 1,
            skippedByReason = mapOf(BatchSkipReason.REJECTED to 2),
            rejected = listOf(AppError.InsufficientStorage(10, 1))
        )
        assertEquals(
            "1 queued for backup. Skipped 2: 2 not enough free space.",
            batchEnqueueSummaryMessage(
                outcome,
                addedText = { "$it queued for backup." },
                nothingText = "Nothing new was queued for backup."
            )
        )
    }

    @Test
    fun `empty outcome reports nothing`() {
        assertNull(
            batchEnqueueSummaryOrNull(
                BatchEnqueueOutcome(),
                addedText = { "$it queued." },
                nothingText = "Nothing queued."
            )
        )
    }

    @Test
    fun `batch summaries are dismissible and enqueue ones open transfers`() {
        val enqueue = batchEnqueueUiText("3 queued for download.")
        assertEquals(true, (enqueue as UiText.Plain).dismissible)
        assertEquals(true, enqueue.isTransferMessage())
        val move = batchSummaryUiText("Moved 3 item(s).")
        assertEquals(true, (move as UiText.Plain).dismissible)
        assertEquals(false, move.isTransferMessage())
        // Plain messages that are not batch summaries keep the old shape.
        assertEquals(false, UiText.Plain("hello").isTransferMessage())
    }

    @Test
    fun `selection pruning drops invisible rows and keeps visible ones`() {
        assertEquals(
            setOf("a", "c"),
            pruneTransferSelection(setOf("a", "b", "c"), setOf("a", "c", "d"))
        )
        // Paging grows the visible set: selection survives untouched.
        assertEquals(
            setOf("a", "b"),
            pruneTransferSelection(setOf("a", "b"), setOf("a", "b", "c", "d"))
        )
        assertEquals(
            emptySet<String>(),
            pruneTransferSelection(setOf("a"), emptySet())
        )
    }
}
