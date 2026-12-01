package com.drdisagree.teledrive.core.archive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Bulk stop control for the archive viewer's in-ZIP download queue
 * (vc188 Note 4).
 *
 * Queued in-ZIP downloads are invisible to Transfers' bulk actions by
 * design: a request's Transfers record and registered extraction job are
 * created only when the request actually starts, so Pause all / Cancel all
 * could only ever stop the one step executing at that instant — the
 * viewer's queue then started the next file anyway. This control is the
 * missing signal between the two sides:
 *
 *  - TransferRepositoryImpl's bulk actions write it: [pauseAll] sets the
 *    pause latch, [resumeAll] clears it, [cancelAll] bumps the cancel
 *    generation. The per-record pause/cancel paths never touch it, which
 *    is what keeps a single-row stop from stalling the whole queue.
 *  - The viewer's drain loop and batch loop read it between units of work
 *    (never mid-extraction; the running step is still stopped through
 *    [ArchiveExtractionJobs] exactly as before): [awaitProceed] parks
 *    while the latch is set and reports a bulk cancel that landed after
 *    the caller's generation snapshot, so queued requests are dropped /
 *    remaining batch steps aborted.
 *
 * The latch governs not-yet-started work only: a step already running when
 * Pause all lands keeps the existing archive outcome (its row ends PAUSED
 * and, by the pre-existing archive rule, cannot be resumed).
 */
class ArchiveDownloadQueueControl {

    private val _paused = MutableStateFlow(false)

    /** Pause-all latch for not-yet-started archive downloads. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _cancelGeneration = MutableStateFlow(0L)

    /** Bumped by every bulk cancel; runners compare against a snapshot. */
    val cancelGeneration: StateFlow<Long> = _cancelGeneration.asStateFlow()

    fun pauseAll() {
        _paused.update { true }
    }

    fun resumeAll() {
        _paused.update { false }
    }

    fun cancelAll() {
        _cancelGeneration.update { it + 1 }
    }

    /** The generation a request snapshots when it is enqueued. */
    fun currentGeneration(): Long = _cancelGeneration.value

    /** True when a bulk cancel landed after [generation] was captured. */
    fun isCancelledSince(generation: Long): Boolean = _cancelGeneration.value != generation

    /**
     * The between-units-of-work gate the archive runner consults before
     * starting the next queued request or batch step.
     *
     * Returns false immediately when a bulk cancel landed after
     * [generation] was captured (the caller drops that unit of work).
     * While the pause latch is set, suspends until Resume all clears it —
     * then returns true — or until a bulk cancel lands, then returns
     * false. Cancellation of the awaiting coroutine itself (viewer
     * teardown) propagates as usual.
     */
    suspend fun awaitProceed(generation: Long): Boolean {
        while (true) {
            if (isCancelledSince(generation)) return false
            if (!_paused.value) return true
            // Park until the latch clears or the generation moves.
            combine(_paused, _cancelGeneration) { isPaused, current ->
                !isPaused || current != generation
            }.first { it }
        }
    }
}
