package com.drdisagree.teledrive.domain.model

/**
 * Byte totals over ALL unfinished transfers (QUEUED / RUNNING / PAUSED),
 * aggregated in the database (vc189 Note 17 §5.4.2, L10).
 *
 * The transfer strip used to sum the Transfers screen's section lists, which
 * the view model caps at 200 rows per section — with a larger queue the
 * strip's totals silently disagreed with reality. These aggregates never
 * materialize rows, so they stay exact at any queue size.
 *
 * vc234: the aggregate also carries exact per-direction item counts —
 * unfinished (QUEUED / RUNNING / PAUSED) and completed — because progress
 * is reported as true counts ("12 of 131 uploaded · 119 left"). The old
 * overall percent divided unfinished transferred bytes by unfinished total
 * bytes; finished items left both sides of that ratio, so it sat at 0%
 * through most of a large batch. Counts default to 0 for constructions
 * that predate them.
 */
data class TransferTotals(
    val uploadingTransferredBytes: Long,
    val uploadingTotalBytes: Long,
    val downloadingTransferredBytes: Long,
    val downloadingTotalBytes: Long,
    val uploadingUnfinishedCount: Int = 0,
    val downloadingUnfinishedCount: Int = 0,
    val uploadingCompletedCount: Int = 0,
    val downloadingCompletedCount: Int = 0,
    /** vc259: completed since the current batch queued (restart-proof done). */
    val uploadingBatchCompletedCount: Int = 0,
    val downloadingBatchCompletedCount: Int = 0,
    /**
     * vc271 guardian fix: bytes of batch-completed items (same
     * since-batch-queued window as the counts above). Island
     * percent = (unfinished transferred + these) /
     * (unfinished total + these), so a file completing
     * mid-batch can never send the percent backwards.
     */
    val uploadingBatchCompletedBytes: Long = 0,
    val downloadingBatchCompletedBytes: Long = 0,
    /** vc240 item 13: exact header counts, never the capped/filtered list. */
    val runningUploadingCount: Int = 0,
    val runningDownloadingCount: Int = 0,
    /**
     * vc260: RUNNING upload slots still in local preparation (stage
     * PREPARING), a subset of [runningUploadingCount]. The header counts
     * them apart so "uploading" only ever means the send is issued.
     */
    val preparingCount: Int = 0,
    /** vc276: prepared uploads waiting for a byte slot. */
    val waitingSlotCount: Int = 0,
    val queuedCount: Int = 0,
    /** vc241: global section counts for top-bar/menu enablement, filter-proof. */
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val completedCount: Int = 0
) {
    val transferredBytes: Long get() = uploadingTransferredBytes + downloadingTransferredBytes
    val totalBytes: Long get() = uploadingTotalBytes + downloadingTotalBytes
    val batchCompletedBytes: Long
        get() = uploadingBatchCompletedBytes + downloadingBatchCompletedBytes

    companion object {
        val ZERO = TransferTotals(0, 0, 0, 0)
    }
}
