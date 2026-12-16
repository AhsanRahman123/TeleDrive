package com.drdisagree.teledrive.presentation.common

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.domain.model.BatchEnqueueOutcome
import com.drdisagree.teledrive.domain.model.BatchSkipReason

/**
 * vc241: one plain summary after every batch action — what was added, what
 * was already queued, and what was skipped with reasons grouped — shown in
 * the screen's existing snackbar (the app's batch-outcome surface, same as
 * the vc240 bulk-retry messages). A partial batch never reads as a full
 * one, and a total failure is said out loud. The snackbar dismisses by
 * swipe/timeout like every other message; the queued work itself is
 * reversible from Transfers (pause/cancel), and skipped items stay where
 * they were, so nothing needs an undo to be safe.
 */

/** Short plain reason for one skipped item, for grouping ("2 no local copy"). */
fun batchSkipReasonText(error: AppError): String = when (error) {
    AppError.NoLocalCopy -> "no copy on this device"
    AppError.NoRemoteCopy -> "no copy in Telegram yet"
    AppError.NotFound -> "file no longer exists"
    is AppError.InsufficientStorage -> "not enough free space"
    is AppError.FileTooLarge -> "too large to send"
    AppError.FolderInsideItself -> "a folder can't go inside itself"
    AppError.FolderNameTaken -> "name already taken there"
    AppError.NetworkUnavailable -> "no connection"
    is AppError.RateLimited -> "Telegram asked to slow down"
    else -> "could not be queued"
}

fun batchSkipReasonText(reason: BatchSkipReason): String = when (reason) {
    BatchSkipReason.MISSING -> "file no longer exists"
    BatchSkipReason.NO_LOCAL_COPY -> "no copy on this device"
    BatchSkipReason.NO_REMOTE_COPY -> "no copy in Telegram yet"
    BatchSkipReason.REJECTED -> "rejected before queueing"
}

/** "3: 2 no copy on this device, 1 not enough free space" — grouped, largest first. */
fun groupedSkipText(reasons: List<String>): String {
    if (reasons.isEmpty()) return ""
    val grouped = reasons.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .joinToString(", ") { (reason, count) -> "$count $reason" }
    return "${reasons.size}: $grouped"
}

/**
 * The summary line. [addedText] is the finished-action phrase for the added
 * count, e.g. "Queued 12 for download"; [nothingText] replaces it when
 * nothing was added, e.g. "Nothing was queued for download".
 */
fun batchSummaryMessage(
    addedText: String,
    nothingText: String,
    added: Int,
    alreadyQueued: Int = 0,
    skippedReasons: List<String> = emptyList()
): String {
    val parts = mutableListOf(if (added > 0) addedText else nothingText)
    if (alreadyQueued > 0) {
        parts += if (alreadyQueued == 1) {
            "1 was already queued."
        } else {
            "$alreadyQueued were already queued."
        }
    }
    if (skippedReasons.isNotEmpty()) {
        parts += "Skipped ${groupedSkipText(skippedReasons)}."
    }
    return parts.joinToString(" ")
}

/** Summary for a repository batch enqueue outcome (backup / pending uploads). */
fun batchEnqueueSummaryMessage(
    outcome: BatchEnqueueOutcome,
    addedText: (Int) -> String,
    nothingText: String
): String {
    // REJECTED skips carry their real validation errors; name those instead
    // of the generic reason when there is exactly one kind. With several
    // kinds the per-kind split is not recorded, so keep the generic label
    // rather than inventing counts.
    val reasons = outcome.skippedByReason.flatMap { (reason, count) ->
        val text = if (reason == BatchSkipReason.REJECTED && outcome.rejected.size == 1) {
            batchSkipReasonText(outcome.rejected.single())
        } else {
            batchSkipReasonText(reason)
        }
        List(count) { text }
    }
    return batchSummaryMessage(
        addedText = addedText(outcome.added),
        nothingText = nothingText,
        added = outcome.added,
        alreadyQueued = outcome.alreadyQueued,
        skippedReasons = reasons
    )
}

/** Null when the batch had nothing to report (nothing added, nothing skipped). */
fun batchEnqueueSummaryOrNull(
    outcome: BatchEnqueueOutcome,
    addedText: (Int) -> String,
    nothingText: String
): String? = if (outcome.added == 0 && outcome.skipped == 0 && outcome.alreadyQueued == 0) {
    null
} else {
    batchEnqueueSummaryMessage(outcome, addedText, nothingText)
}

/** Batch summary as a dismissible snackbar message (see UiText.Plain). */
fun batchSummaryUiText(message: String): UiText =
    UiText.Plain(message, dismissible = true)

/** Batch-enqueue summary: dismissible, with the View -> Transfers action. */
fun batchEnqueueUiText(message: String): UiText =
    UiText.Plain(message, opensTransfers = true, dismissible = true)
