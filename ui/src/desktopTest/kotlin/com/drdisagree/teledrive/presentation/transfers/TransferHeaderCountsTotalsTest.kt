package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferTotals
import org.junit.Test
import org.junit.Assert.assertEquals

/**
 * vc240 item 13: header counts come from the SQL aggregate, so a queue
 * larger than the 200-row visible cap (or hidden by a filter) still
 * reports the true numbers.
 */
class TransferHeaderCountsTotalsTest {

    @Test
    fun countsBeyondVisibleCapAreExact() {
        val totals = TransferTotals(
            uploadingTransferredBytes = 0,
            uploadingTotalBytes = 0,
            downloadingTransferredBytes = 0,
            downloadingTotalBytes = 0,
            runningUploadingCount = 2,
            runningDownloadingCount = 1,
            queuedCount = 450
        )
        val counts = transferHeaderCounts(totals)
        assertEquals(2, counts.uploading)
        assertEquals(1, counts.downloading)
        assertEquals(450, counts.queued)
        assertEquals("2 uploading · 1 downloading · 450 queued · max 2", counts.label(2))
    }
}
