package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferTotals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * vc234: true item counts for one transfer direction in the current batch —
 * how many have finished, how many the batch holds, how many are left.
 *
 * [total] is always `done + left`, and [progress] is derived from those
 * same counts, so a percent shown beside them can never disagree with
 * them, never sit pinned at 0% while items complete, and never read 100%
 * while anything is left. Before the first completion it is honestly 0,
 * next to "0 of 131".
 */
data class TransferDirectionCounts(
    val done: Int = 0,
    val left: Int = 0
) {
    val total: Int get() = done + left

    val hasWork: Boolean get() = total > 0

    /** Count fraction for rings/bars and the percent beside the counts. */
    val progress: Float
        get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Both directions' batch counts, plus the summed overall. */
data class TransferProgressCounts(
    val uploading: TransferDirectionCounts = TransferDirectionCounts(),
    val downloading: TransferDirectionCounts = TransferDirectionCounts()
) {
    val overall: TransferDirectionCounts
        get() = TransferDirectionCounts(
            done = uploading.done + downloading.done,
            left = uploading.left + downloading.left
        )

    val hasWork: Boolean get() = uploading.hasWork || downloading.hasWork
}

/**
 * vc234: turns the database's exact per-direction counts
 * ([TransferTotals.uploadingUnfinishedCount] /
 * [TransferTotals.uploadingCompletedCount] and the downloading pair) into
 * batch counts a person can read: "12 of 131 uploaded · 119 left".
 *
 * Why a session: the completed table is history — it holds every finished
 * transfer until the user clears it — so `completed / (completed +
 * unfinished)` would start a fresh batch already inflated by old work.
 * Instead, per direction, the first sight of unfinished work baselines
 * against the completed count at that moment, and each later rise in the
 * completed count is one more finished item in this batch. Items queued
 * mid-batch grow `left` (and therefore `total`); failed/cancelled items
 * leave `left` without entering `done`, so `total` shrinks truthfully and
 * a retry re-enters `left`. Clearing finished mid-batch does not reset
 * `done` — only positive completed deltas add. When a direction reaches
 * zero unfinished its session resets, so the finished/idle state is
 * exactly what it was before counts existed.
 *
 * Feeding the same totals twice is a no-op, so the bubble, panel, strip
 * and Transfers screen — which may hold different ViewModel instances —
 * can share one session (registered as a Koin single) and always agree.
 *
 * Known limit: if the app process restarts mid-batch, the session
 * re-baselines at first sight of the queue; `done` then counts from the
 * restart and `total` is what remains. The counts still climb truthfully
 * and the percent is never pinned while items complete.
 */
class TransferProgressSession {

    private class Direction {
        var active: Boolean = false
        var done: Int = 0
        var lastCompleted: Int = 0
        var left: Int = 0

        fun update(unfinished: Int, completed: Int) {
            if (unfinished <= 0) {
                active = false
                done = 0
                left = 0
                lastCompleted = completed
                return
            }
            if (!active) {
                active = true
                done = 0
                lastCompleted = completed
            } else {
                val delta = completed - lastCompleted
                if (delta > 0) done += delta
                lastCompleted = completed
            }
            left = unfinished
        }

        fun counts(): TransferDirectionCounts =
            if (active) TransferDirectionCounts(done = done, left = left)
            else TransferDirectionCounts()
    }

    private val uploading = Direction()
    private val downloading = Direction()

    private val _counts = MutableStateFlow(TransferProgressCounts())
    val counts: StateFlow<TransferProgressCounts> = _counts.asStateFlow()

    /** Feed one aggregate emission; returns the counts after it. */
    @Synchronized
    fun update(totals: TransferTotals): TransferProgressCounts {
        uploading.update(totals.uploadingUnfinishedCount, totals.uploadingCompletedCount)
        downloading.update(totals.downloadingUnfinishedCount, totals.downloadingCompletedCount)
        val next = TransferProgressCounts(
            uploading = uploading.counts(),
            downloading = downloading.counts()
        )
        _counts.value = next
        return next
    }
}
