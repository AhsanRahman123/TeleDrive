package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals

/**
 * vc189 Note 17 §5.3 (L8/L9): the Transfers header counts, as a pure function
 * of row STATES only.
 *
 * The old header re-derived "running" from a 5-second `updatedAt` staleness
 * window ticking every second, so a RUNNING row flipped running↔waiting as
 * its last progress write aged — the counts flickered 0/4/5/6 with no real
 * change — and the word was hard-coded "downloading" even for uploads.
 *
 * Here: running rows are counted by direction (uploads as "uploading",
 * downloads — including report-only archive downloads, the widget's
 * convention — as "downloading"), queued rows as "queued". Staleness still
 * zeroes a displayed SPEED elsewhere; it never reclassifies a state here.
 * Zero-count direction segments are omitted, so an upload-only queue's line
 * never contains the word "downloading" at all.
 */
data class TransferHeaderCounts(
    val uploading: Int,
    val downloading: Int,
    val queued: Int,
    /**
     * vc260: claimed upload slots still preparing locally (hash /
     * thumbnail / icon / encrypt), counted apart from [uploading] so
     * the header never claims bytes are moving before a send exists.
     */
    val preparing: Int = 0
) {
    /** The header line, e.g. "2 uploading · 1 preparing · 3 queued · max 2". */
    fun label(maxConcurrency: Int): String {
        val parts = mutableListOf<String>()
        if (uploading > 0) parts += "$uploading uploading"
        if (preparing > 0) parts += "$preparing preparing"
        if (downloading > 0) parts += "$downloading downloading"
        parts += "$queued queued"
        parts += "max $maxConcurrency"
        return parts.joinToString(" · ")
    }
}

fun transferHeaderCounts(active: List<TransferTask>): TransferHeaderCounts {
    var uploading = 0
    var downloading = 0
    var queued = 0
    var preparing = 0
    for (task in active) {
        when (task.state) {
            TransferState.RUNNING -> when {
                task.stage == TransferStage.PREPARING -> preparing++
                task.stage == TransferStage.WAITING_SLOT -> queued++
                task.type.isIncoming || task.type.isReportOnly -> downloading++
                else -> uploading++
            }
            TransferState.QUEUED -> queued++
            else -> Unit
        }
    }
    return TransferHeaderCounts(
        uploading = uploading, downloading = downloading,
        queued = queued, preparing = preparing
    )
}


/**
 * vc240 item 13: header counts from the SQL aggregate — exact at any
 * queue size and unaffected by the screen's search/type filter, unlike
 * counting the 200-row-capped visible list.
 */
fun transferHeaderCounts(totals: TransferTotals): TransferHeaderCounts =
    TransferHeaderCounts(
        // Preparing slots are a subset of running uploads in the
        // aggregate; subtract so each slot is named exactly once.
        uploading = (totals.runningUploadingCount -
            totals.preparingCount - totals.waitingSlotCount)
            .coerceAtLeast(0),
        downloading = totals.runningDownloadingCount,
        queued = totals.queuedCount + totals.waitingSlotCount,
        preparing = totals.preparingCount
    )
