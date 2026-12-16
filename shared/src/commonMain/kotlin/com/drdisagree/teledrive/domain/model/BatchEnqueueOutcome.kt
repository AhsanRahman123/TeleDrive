package com.drdisagree.teledrive.domain.model

import com.drdisagree.teledrive.core.common.AppError

/**
 * vc241: why one item of a batch enqueue did not get queued. Grouped by
 * reason so the UI can say "Skipped 3: 2 no local copy, 1 not enough free
 * space" instead of the vc240 behaviour — counted and logged, never shown,
 * so a partial batch looked like a full one.
 */
enum class BatchSkipReason {
    /** The file row no longer exists. */
    MISSING,

    /** Upload asked for, but there are no bytes on this device. */
    NO_LOCAL_COPY,

    /** Download asked for, but nothing is stored in Telegram yet. */
    NO_REMOTE_COPY,

    /** Rejected before queueing (size limit, free space, …); see [BatchEnqueueOutcome.rejected]. */
    REJECTED
}

/**
 * The honest result of one batch enqueue: what was added, what was already
 * queued (not a skip — the work is still going to happen), and what was
 * skipped with grouped reasons. added + alreadyQueued + skipped always
 * equals the number of distinct ids handed in.
 */
data class BatchEnqueueOutcome(
    val added: Int = 0,
    val alreadyQueued: Int = 0,
    val skippedByReason: Map<BatchSkipReason, Int> = emptyMap(),
    /** The distinct validation errors behind [BatchSkipReason.REJECTED], for plain wording. */
    val rejected: List<AppError> = emptyList()
) {
    val skipped: Int get() = skippedByReason.values.sum()

    companion object {
        /** Builds an outcome from per-item enqueue failures, grouped by reason. */
        fun fromErrors(added: Int, errors: List<AppError>): BatchEnqueueOutcome {
            val byReason = mutableMapOf<BatchSkipReason, Int>()
            val rejected = mutableListOf<AppError>()
            for (error in errors) {
                val reason = when (error) {
                    AppError.NoLocalCopy -> BatchSkipReason.NO_LOCAL_COPY
                    AppError.NoRemoteCopy -> BatchSkipReason.NO_REMOTE_COPY
                    AppError.NotFound -> BatchSkipReason.MISSING
                    else -> BatchSkipReason.REJECTED
                }
                byReason[reason] = (byReason[reason] ?: 0) + 1
                if (reason == BatchSkipReason.REJECTED && error !in rejected) {
                    rejected += error
                }
            }
            return BatchEnqueueOutcome(
                added = added,
                skippedByReason = byReason,
                rejected = rejected
            )
        }
    }

    operator fun plus(other: BatchEnqueueOutcome): BatchEnqueueOutcome {
        val merged = skippedByReason.toMutableMap()
        other.skippedByReason.forEach { (reason, count) ->
            merged[reason] = (merged[reason] ?: 0) + count
        }
        return BatchEnqueueOutcome(
            added = added + other.added,
            alreadyQueued = alreadyQueued + other.alreadyQueued,
            skippedByReason = merged,
            rejected = (rejected + other.rejected).distinct()
        )
    }
}
