package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.model.TransferType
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
    val downloading: TransferDirectionCounts = TransferDirectionCounts(),
    /** vc276: picked upload files still preparing, and their bytes. */
    val pendingCount: Int = 0,
    val pendingBytes: Long = 0L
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

        fun update(
            unfinished: Int,
            completed: Int,
            batchCompleted: Int = 0,
            holdActive: Boolean = false
        ) {
            if (unfinished <= 0) {
                if (holdActive && active) {
                    // vc276 (Note 48): picked files are still
                    // preparing; the batch is not over, so done
                    // must not reset between the last small file
                    // finishing and the big file enqueueing.
                    // Completions that landed in the same jump
                    // to zero unfinished still count.
                    val delta = completed - lastCompleted
                    if (delta > 0) done += delta
                    left = 0
                    lastCompleted = completed
                    return
                }
                active = false
                done = 0
                left = 0
                lastCompleted = completed
                return
            }
            if (!active) {
                active = true
                // vc259: restart mid-batch seeds done from the DB
                // (completed since this batch queued), no reset.
                done = batchCompleted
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

    /**
     * vc259: files picked for upload that are still being prepared
     * (copied into managed storage) and have not reached the transfer
     * queue yet. They are part of the batch the user lined up, so the
     * bubble/panel counts include them in `left` from the start —
     * never "0 of 1, 1 left" while four more files are preparing
     * (Pranto, 2026-12-24: "shouldn't all be in the queue together?").
     * Each file leaves this count as it is enqueued (and enters the
     * DB unfinished count) or fails preparation.
     */
    private var pendingImports: Int = 0

    /**
     * vc276 (Note 48): bytes of the preparing files, known at
     * pick time. The aggregate percent denominator includes
     * them from the start, so it can never read 100% while a
     * picked big file is still copying/preparing.
     */
    private var pendingImportBytes: Long = 0L

    /**
     * vc273: preparing-count race floor. A file leaves
     * [pendingImports] the moment it is enqueued, but the DB
     * totals emission that raises `unfinished` for that same
     * file can land afterwards — publishing in between showed
     * the batch total shrinking and regrowing ("0/72 done,
     * 9 left" while 74 were preparing). When a pending file is
     * enqueued, the batch total at that moment becomes a floor
     * for `done + left` until a totals update confirms the
     * queue caught up (or the batch ends). Files that fail
     * preparation use [pendingImportDropped] and set no floor:
     * they truthfully leave the batch.
     */
    private var pendingFloorTotal: Int = 0

    private val _counts = MutableStateFlow(TransferProgressCounts())
    val counts: StateFlow<TransferProgressCounts> = _counts.asStateFlow()

    private fun publish(): TransferProgressCounts {
        val queued = uploading.counts()
        val withPending = if (pendingImports > 0) {
            TransferDirectionCounts(
                done = queued.done,
                left = queued.left + pendingImports
            )
        } else {
            queued
        }
        val uploadingCounts = if (pendingFloorTotal > withPending.total) {
            TransferDirectionCounts(
                done = withPending.done,
                left = pendingFloorTotal - withPending.done
            )
        } else {
            withPending
        }
        val next = TransferProgressCounts(
            uploading = uploadingCounts,
            downloading = downloading.counts(),
            pendingCount = pendingImports,
            pendingBytes = pendingImportBytes
        )
        _counts.value = next
        return next
    }

    /** Feed one aggregate emission; returns the counts after it. */
    @Synchronized
    fun update(totals: TransferTotals): TransferProgressCounts {
        uploading.update(
            totals.uploadingUnfinishedCount, totals.uploadingCompletedCount,
            totals.uploadingBatchCompletedCount,
            holdActive = pendingImports > 0
        )
        downloading.update(
            totals.downloadingUnfinishedCount, totals.downloadingCompletedCount,
            totals.downloadingBatchCompletedCount
        )
        // The queue caught up with the preparing floor (or the
        // batch ended): the floor has done its job.
        val queued = uploading.counts()
        if (pendingImports == 0 &&
            (queued.total >= pendingFloorTotal ||
                totals.uploadingUnfinishedCount == 0)
        ) {
            pendingFloorTotal = 0
        }
        return publish()
    }

    /** Adjust preparing-to-upload files by [delta] (clamped at zero). */
    @Synchronized
    fun addPendingImports(
        delta: Int,
        bytesDelta: Long = 0L
    ): TransferProgressCounts {
        pendingImportBytes =
            (pendingImportBytes + bytesDelta).coerceAtLeast(0L)
        // Negative adjustments here are dropped/cancelled
        // preparing files (enqueued ones use
        // [pendingImportEnqueued]); they leave the batch, so
        // the floor drops with them.
        if (delta < 0 && pendingFloorTotal > 0) {
            pendingFloorTotal = maxOf(0, pendingFloorTotal + delta)
        }
        pendingImports = maxOf(0, pendingImports + delta)
        if (pendingImports == 0) pendingImportBytes = 0L
        if (pendingImports == 0 && uploading.counts().total == 0) {
            pendingFloorTotal = 0
        }
        return publish()
    }

    /**
     * One preparing file reached the transfer queue. The batch
     * total must not dip while the totals emission catches up,
     * so the current total becomes the floor (see
     * [pendingFloorTotal]).
     */
    @Synchronized
    fun pendingImportEnqueued(
        sizeBytes: Long = 0L
    ): TransferProgressCounts {
        val current = _counts.value.uploading
        if (current.total > pendingFloorTotal) {
            pendingFloorTotal = current.total
        }
        pendingImports = maxOf(0, pendingImports - 1)
        pendingImportBytes =
            (pendingImportBytes - sizeBytes).coerceAtLeast(0L)
        if (pendingImports == 0) pendingImportBytes = 0L
        return publish()
    }

    /** One preparing file failed/cancelled: it leaves the batch. */
    @Synchronized
    fun pendingImportDropped(
        sizeBytes: Long = 0L
    ): TransferProgressCounts {
        pendingImports = maxOf(0, pendingImports - 1)
        pendingImportBytes =
            (pendingImportBytes - sizeBytes).coerceAtLeast(0L)
        if (pendingImports == 0) pendingImportBytes = 0L
        if (pendingFloorTotal > 0) pendingFloorTotal -= 1
        return publish()
    }
}

/**
 * vc259: near-end upload finishing state. TDLib progress pauses around
 * 94% while the server finalizes the file, then completion lands — the
 * row sat at "94% · No recent progress" while actually finishing
 * (Pranto, 2026-12-24, 336.9 MB .obb verified complete in channel).
 * A running upload at >=90% whose progress has been quiet for over
 * [staleAfterMs] is finishing, not stalled; a genuinely dead upload
 * still fails through the executor's idle timeout and leaves RUNNING.
 */
fun isFinishingUpload(
    type: TransferType,
    state: TransferState,
    transferredBytes: Long,
    sizeBytes: Long,
    updatedAt: Long,
    nowMillis: Long,
    staleAfterMs: Long = 5_000L
): Boolean =
    state == TransferState.RUNNING &&
        (type == TransferType.UPLOAD || type == TransferType.BACKUP) &&
        sizeBytes > 0 &&
        transferredBytes * 10 >= sizeBytes * 9 &&
        nowMillis - updatedAt > staleAfterMs

/** vc259 row progress wording for a running transfer. */
enum class RunningProgressLabel {
    RUNNING,
    FINISHING_UPLOAD,
    NO_RECENT_PROGRESS,

    /** vc260: claimed slot still in local preparation, no send issued. */
    PREPARING,

    /** vc276: prepared, waiting for a byte-moving slot. */
    WAITING_SLOT,

    /**
     * vc260: send issued (preparation done) but Telegram has not moved
     * a byte yet — TDLib's own queue, not local work and not a stall.
     */
    WAITING_FOR_TELEGRAM,

    /** vc275: Telegram reconnecting; starts by itself. */
    CONNECTING,

    /** vc275: Telegram asked us to wait (flood wait). */
    FLOOD_WAIT,

    /** vc275: all bytes sent; finishing, stable, no speed. */
    FINISHING
}

/**
 * A moving upload never reads "No recent progress": that label needs a
 * full [noRecentAfterMs] with no progress write (TDLib events can be
 * sparse while bytes flow), and near-end quiet is finishing (above).
 *
 * vc260: [stage] separates the two zero-byte truths the old bare
 * "Running" hid — PREPARING while local preparation runs, and
 * WAITING_FOR_TELEGRAM once the send is issued with no bytes yet.
 * Waiting outranks "No recent progress" at zero bytes: nothing has
 * moved, so there is no progress to be recent or stale; the executor's
 * stall timeout still fails a genuinely dead send out of RUNNING.
 */
fun runningProgressLabel(
    type: TransferType,
    state: TransferState,
    transferredBytes: Long,
    sizeBytes: Long,
    updatedAt: Long,
    nowMillis: Long,
    noRecentAfterMs: Long = 15_000L,
    stage: TransferStage? = null
): RunningProgressLabel = when {
    // vc275: stage-first, so the label cannot disagree with the
    // executor's truth. Finishing latches: full bytes or the
    // persisted FINISHING stage never flips back to Running.
    state == TransferState.RUNNING &&
        (stage == TransferStage.FINISHING ||
            (sizeBytes > 0 && transferredBytes >= sizeBytes)) ->
        RunningProgressLabel.FINISHING
    state == TransferState.RUNNING && stage == TransferStage.PREPARING ->
        RunningProgressLabel.PREPARING
    state == TransferState.RUNNING &&
        stage == TransferStage.WAITING_SLOT ->
        RunningProgressLabel.WAITING_SLOT
    state == TransferState.RUNNING &&
        stage == TransferStage.WAITING_TELEGRAM ->
        RunningProgressLabel.WAITING_FOR_TELEGRAM
    state == TransferState.RUNNING && stage == TransferStage.CONNECTING ->
        RunningProgressLabel.CONNECTING
    state == TransferState.RUNNING && stage == TransferStage.FLOOD_WAIT ->
        RunningProgressLabel.FLOOD_WAIT
    isFinishingUpload(type, state, transferredBytes, sizeBytes, updatedAt, nowMillis) ->
        RunningProgressLabel.FINISHING_UPLOAD
    state == TransferState.RUNNING && stage == null &&
        (type == TransferType.UPLOAD || type == TransferType.BACKUP) &&
        transferredBytes == 0L ->
        RunningProgressLabel.WAITING_FOR_TELEGRAM
    state == TransferState.RUNNING && nowMillis - updatedAt > noRecentAfterMs ->
        RunningProgressLabel.NO_RECENT_PROGRESS
    else -> RunningProgressLabel.RUNNING
}
