package com.drdisagree.teledrive.domain.model

/**
 * Byte totals over ALL unfinished transfers (QUEUED / RUNNING / PAUSED),
 * aggregated in the database (vc189 Note 17 §5.4.2, L10).
 *
 * The transfer strip used to sum the Transfers screen's section lists, which
 * the view model caps at 200 rows per section — with a larger queue the
 * strip's totals silently disagreed with reality. These aggregates never
 * materialize rows, so they stay exact at any queue size.
 */
data class TransferTotals(
    val uploadingTransferredBytes: Long,
    val uploadingTotalBytes: Long,
    val downloadingTransferredBytes: Long,
    val downloadingTotalBytes: Long
) {
    val transferredBytes: Long get() = uploadingTransferredBytes + downloadingTransferredBytes
    val totalBytes: Long get() = uploadingTotalBytes + downloadingTotalBytes

    companion object {
        val ZERO = TransferTotals(0, 0, 0, 0)
    }
}
