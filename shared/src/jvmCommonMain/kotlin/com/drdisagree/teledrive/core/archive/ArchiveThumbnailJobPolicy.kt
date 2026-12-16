package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.OnlineReadException
import org.apache.commons.compress.MemoryLimitException

/**
 * vc210 (Notes 15, 16, 19, 20): the pure job model behind archive
 * thumbnail generation. Before vc210 the batch was one global run with
 * one global progress counter: opening archive B cancelled archive A's
 * run, and A's "178/257" was drawn on B's header because the screen
 * rendered the single shared progress value for every archive. The job
 * model is now keyed PER ARCHIVE end to end:
 *
 * - [ArchiveThumbnailProgressStore] holds one [ArchiveThumbJobSnapshot]
 *   per archive id; a screen reads only its own archive's snapshot.
 * - [ArchiveThumbJobMachine] is the status transition table the store's
 *   runner follows (queue, run, pause, resume, stall, complete, cancel),
 *   kept pure so pause/resume/stall semantics are host-testable.
 * - [archiveThumbStallDetected] is the supervision rule: a RUNNING job
 *   whose progress has not moved for [STALL_THRESHOLD_MS] while work
 *   remains is STALLED — an honest, resumable state, never a silent
 *   freeze (the vc209 field shape: stuck at 178/257 until the user
 *   cancelled by hand).
 *
 * The runner itself (extraction, disk cache, notifications) lives in the
 * android module's ArchiveEntryThumbnailStore; everything that decides
 * WHAT state a job is in lives here.
 */
enum class ArchiveThumbJobStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    STALLED,
    COMPLETED,
    CANCELLED,

    /**
     * vc240: the run ended with targets still unsettled (session
     * superseded, placeholder remainder). Terminal for this visit, but
     * NOT presented as finished: the header keeps the honest left count
     * and the next visit (or Resume) retries the remainder. COMPLETED
     * is reserved for settled == total.
     */
    INCOMPLETE
}

/** Whether a job in this status is still live (queued, running, paused or stalled). */
val ArchiveThumbJobStatus.isActive: Boolean
    get() = this == ArchiveThumbJobStatus.QUEUED ||
        this == ArchiveThumbJobStatus.RUNNING ||
        this == ArchiveThumbJobStatus.PAUSED ||
        this == ArchiveThumbJobStatus.STALLED

/** One archive's generation snapshot: progress plus the entry being generated right now. */
data class ArchiveThumbJobSnapshot(
    val archiveId: String,
    val done: Int,
    val total: Int,
    val status: ArchiveThumbJobStatus,
    val currentEntryName: String = "",
    val currentEntrySizeBytes: Long = 0L,
    val lastProgressAtMillis: Long = 0L,
    /** vc240 funnel counts: settled as failed (incl. NO_ART) / skipped-without-fetch. */
    val failed: Int = 0,
    val skipped: Int = 0,
    /** vc240: files in the listing / candidate set, so the header can name the automatic subset. */
    val listingTotal: Int = 0,
    /** vc240: true for the unprompted AUTO pass (header names "X of Y can generate automatically"). */
    val autoMode: Boolean = false,
    /** vc240: pause requested while a target is still in flight ("pausing — finishing current file"). */
    val pausing: Boolean = false,
    /** vc240: cancelled while a target was in flight; that file still finishes into the cache. */
    val currentWillFinish: Boolean = false,
    /** vc240: archive id whose run this run is queued behind ("" when not queued behind one). */
    val queuedBehindArchiveId: String = "",
    /** vc240: measured wire bytes pulled for this run so far (buffered-source pulled counter). */
    val wireBytesPulled: Long = 0L,
    /** vc240: measured average rate over the run's active time; 0 until a second has passed. */
    val rateBytesPerSecond: Long = 0L
) {
    /** vc240: settled = done + failed + skipped; left is what the funnel has not settled yet. */
    val settled: Int get() = done + failed + skipped
    val left: Int get() = (total - settled).coerceAtLeast(0)
    val countsSumToTotal: Boolean get() = done + failed + skipped + left == total
    val remaining: Int get() = left
    val isActive: Boolean
        get() = status == ArchiveThumbJobStatus.QUEUED ||
            status == ArchiveThumbJobStatus.RUNNING ||
            status == ArchiveThumbJobStatus.PAUSED ||
            status == ArchiveThumbJobStatus.STALLED
}

/**
 * Per-archive progress store (vc210, Note 16): snapshots keyed by
 * archive id, so one archive's counter can never bleed onto another
 * archive's header. Thread-safe; the android store mirrors it into a
 * StateFlow for Compose and the notification.
 */
class ArchiveThumbnailProgressStore {

    private val lock = Any()
    private val snapshots = LinkedHashMap<String, ArchiveThumbJobSnapshot>()

    fun snapshot(archiveId: String): ArchiveThumbJobSnapshot? =
        synchronized(lock) { snapshots[archiveId] }

    fun all(): Map<String, ArchiveThumbJobSnapshot> =
        synchronized(lock) { LinkedHashMap(snapshots) }

    fun put(snapshot: ArchiveThumbJobSnapshot) {
        synchronized(lock) { snapshots[snapshot.archiveId] = snapshot }
    }

    /** Applies [change] to one archive's snapshot only; a no-op when that archive has none. */
    fun update(archiveId: String, change: (ArchiveThumbJobSnapshot) -> ArchiveThumbJobSnapshot) {
        synchronized(lock) {
            val current = snapshots[archiveId] ?: return
            snapshots[archiveId] = change(current)
        }
    }

    fun remove(archiveId: String) {
        synchronized(lock) { snapshots.remove(archiveId) }
    }
}

/** Events that drive one archive job's status (see [ArchiveThumbJobMachine]). */
enum class ArchiveThumbJobEvent {
    START,
    PAUSE,
    RESUME,
    STALL,
    COMPLETE,
    CANCEL,

    /** vc240: end with unsettled remainder (see [ArchiveThumbJobStatus.INCOMPLETE]). */
    FINISH_INCOMPLETE
}

/**
 * The job status transition table (vc210). Rules that matter:
 * - PAUSE only from RUNNING (a queued or stalled job is not "paused";
 *   a stalled job resumes through RESUME, which restarts supervision).
 * - RESUME from PAUSED or STALLED returns to RUNNING; RESUME from
 *   QUEUED is a no-op (the scheduler starts it with START).
 * - STALL only from RUNNING.
 * - COMPLETE only from RUNNING (a paused job must resume first).
 * - CANCEL from any active status; terminal statuses ignore everything.
 * An event that does not apply returns the status unchanged.
 */
object ArchiveThumbJobMachine {

    fun transition(
        status: ArchiveThumbJobStatus,
        event: ArchiveThumbJobEvent
    ): ArchiveThumbJobStatus = when (event) {
        ArchiveThumbJobEvent.START -> when (status) {
            ArchiveThumbJobStatus.QUEUED -> ArchiveThumbJobStatus.RUNNING
            else -> status
        }
        ArchiveThumbJobEvent.PAUSE -> when (status) {
            ArchiveThumbJobStatus.RUNNING -> ArchiveThumbJobStatus.PAUSED
            else -> status
        }
        ArchiveThumbJobEvent.RESUME -> when (status) {
            ArchiveThumbJobStatus.PAUSED,
            ArchiveThumbJobStatus.STALLED,
            ArchiveThumbJobStatus.INCOMPLETE -> ArchiveThumbJobStatus.RUNNING
            else -> status
        }
        ArchiveThumbJobEvent.STALL -> when (status) {
            ArchiveThumbJobStatus.RUNNING -> ArchiveThumbJobStatus.STALLED
            else -> status
        }
        ArchiveThumbJobEvent.COMPLETE -> when (status) {
            ArchiveThumbJobStatus.RUNNING -> ArchiveThumbJobStatus.COMPLETED
            else -> status
        }
        ArchiveThumbJobEvent.FINISH_INCOMPLETE -> when (status) {
            ArchiveThumbJobStatus.RUNNING,
            ArchiveThumbJobStatus.PAUSED,
            ArchiveThumbJobStatus.STALLED -> ArchiveThumbJobStatus.INCOMPLETE
            else -> status
        }
        ArchiveThumbJobEvent.CANCEL -> when (status) {
            ArchiveThumbJobStatus.QUEUED,
            ArchiveThumbJobStatus.RUNNING,
            ArchiveThumbJobStatus.PAUSED,
            ArchiveThumbJobStatus.STALLED -> ArchiveThumbJobStatus.CANCELLED
            else -> status
        }
    }

    fun canPause(status: ArchiveThumbJobStatus): Boolean =
        transition(status, ArchiveThumbJobEvent.PAUSE) != status

    fun canResume(status: ArchiveThumbJobStatus): Boolean =
        transition(status, ArchiveThumbJobEvent.RESUME) != status

    fun canCancel(status: ArchiveThumbJobStatus): Boolean =
        transition(status, ArchiveThumbJobEvent.CANCEL) != status
}

/**
 * How long a RUNNING job may go without a settled target before the
 * supervisor calls it stalled (vc210). Sized well above the slowest
 * honest single target: the AUTO ceiling is 50 MiB, which at a poor
 * 0.5 MB/s field link is ~100 s of transfer. vc240: the threshold is
 * STRICTLY ABOVE the batch loop's 180 s per-target deadline (before,
 * both were 180 s, so STALLED surfaced at about the moment the target
 * would time out and settle anyway) — the watchdog is
 * the backstop for a fetch that never returns at all (the pre-vc210
 * batch awaited one fetch with no deadline: whole-entry extraction is
 * deliberately not under the frame-grab deadline, so a byte source
 * that neither delivered nor errored froze the whole run silently at
 * whatever count it had reached).
 */
const val ARCHIVE_THUMB_STALL_THRESHOLD_MS: Long = 240_000L

/** The supervision rule: RUNNING, work remaining, no progress for the threshold. */
fun archiveThumbStallDetected(
    snapshot: ArchiveThumbJobSnapshot,
    nowMillis: Long,
    thresholdMs: Long = ARCHIVE_THUMB_STALL_THRESHOLD_MS
): Boolean =
    snapshot.status == ArchiveThumbJobStatus.RUNNING &&
        snapshot.remaining > 0 &&
        snapshot.lastProgressAtMillis > 0L &&
        nowMillis - snapshot.lastProgressAtMillis >= thresholdMs

/**
 * vc210 (log-driven, item f): the honest failure tag for an extraction
 * failure, replacing the store's old `"EXTRACT:${failure.kind}"` for
 * every failure whose [ArchiveException] kind says CORRUPT. Proven
 * misclassification in the pre-vc210 code: SevenZRemoteArchiveReader
 * wraps EVERY non-typed failure as ArchiveErrorKind.CORRUPT — the
 * memory-limit refusal the thumbnail cap imposes BY DESIGN (vc202),
 * an unsupported compression method, an encrypted archive, a transient
 * online-read failure and an OOM all logged as EXTRACT:CORRUPT (351
 * such lines in the field log, in ~360 ms bursts: a solid 7z block's
 * entries failing one after another at parse speed, most of them not
 * corruption at all). The reader's own [sevenZFailureMessage] already
 * distinguishes these in prose; this classifier gives the thumbnail
 * log the same distinctions as tags, from the cause chain. ZIP
 * extraction failures keep their typed kind (the ZIP reader only
 * raises CORRUPT for data-level damage, and wraps stray exceptions
 * with the original as cause, which the chain checks below catch).
 */
fun archiveExtractFailureTag(failure: Throwable): String {
    if (failure is ArchiveException && failure.kind != ArchiveErrorKind.CORRUPT) {
        return "EXTRACT:${failure.kind}"
    }
    val chain = generateSequence(failure) { it.cause }.toList()
    return when {
        chain.any { it is MemoryLimitException } -> "EXTRACT:MEMORY_LIMIT"
        chain.any { it is OutOfMemoryError } -> "OOM"
        chain.any { it is OnlineReadException } -> "EXTRACT:ONLINE_READ"
        chain.any {
            it.message?.contains("Unsupported compression method", ignoreCase = true) == true
        } -> "EXTRACT:UNSUPPORTED_METHOD"
        chain.any {
            val message = it.message.orEmpty()
            message.contains("password", ignoreCase = true) ||
                message.contains("encrypted", ignoreCase = true)
        } -> "EXTRACT:ENCRYPTED"
        failure is ArchiveException -> "EXTRACT:${failure.kind}"
        else -> "EXTRACT:${failure.javaClass.simpleName}"
    }
}

/**
 * Whether a failure tag names a TRANSIENT condition that says nothing
 * about the entry itself (vc210, item f): a transient failure must not
 * be written to the archive's persisted-failure sidecar, or a bad
 * network minute would poison entries until a deliberate SELECTION
 * rescue. Entry-intrinsic failures (corruption, no art, partial-fetch
 * refusals, memory limit, timeouts) DO persist, so they are never
 * re-attempted on every visit.
 */
fun archiveFailureTagIsTransient(tag: String): Boolean =
    tag == "EXTRACT:ONLINE_READ"

/** vc240: how one target settled at the funnel. */
enum class ArchiveThumbOutcome { DONE, FAILED, SKIPPED }

/**
 * vc240: the funnel counter for one run. Every fetch settle for a key in
 * [targetKeys] — whoever produced it (batch pipeline, lazy row,
 * selection) — settles here exactly once; the batch loop no longer IS
 * the counter (the vc239 NAVELLA shape: lazy row thumbnails landed
 * visibly while the header sat at 0/59 because only the sequential loop
 * counted). Invariant at every publish:
 * done + failed + skipped + left == total.
 */
class ArchiveThumbRunCounter(
    val total: Int,
    baseDone: Int,
    baseFailed: Int,
    baseSkipped: Int,
    targetKeys: Set<String>
) {
    private val lock = Any()
    private val targetKeys: Set<String> = targetKeys.toSet()
    private val settledKeys = HashSet<String>()

    var done: Int = baseDone
        private set
    var failed: Int = baseFailed
        private set
    var skipped: Int = baseSkipped
        private set

    val settled: Int get() = synchronized(lock) { done + failed + skipped }
    val left: Int get() = synchronized(lock) { (total - done - failed - skipped).coerceAtLeast(0) }
    val isComplete: Boolean get() = left == 0
    fun contains(cacheKey: String): Boolean = cacheKey in targetKeys
    fun isSettled(cacheKey: String): Boolean = synchronized(lock) { cacheKey in settledKeys }

    /** Settles [cacheKey] once; false when unknown or already settled. */
    fun settle(cacheKey: String, outcome: ArchiveThumbOutcome): Boolean = synchronized(lock) {
        if (cacheKey !in targetKeys || !settledKeys.add(cacheKey)) {
            false
        } else {
            when (outcome) {
                ArchiveThumbOutcome.DONE -> done += 1
                ArchiveThumbOutcome.FAILED -> failed += 1
                ArchiveThumbOutcome.SKIPPED -> skipped += 1
            }
            true
        }
    }
}

/**
 * vc240: failure tags that mean "settled without a fetch being possible"
 * (ineligible record, over the partial ceiling, partial path unsupported
 * on 7z, encrypted / unsupported method) — counted as SKIPPED, separate
 * from FAILED (a fetch ran and produced no thumbnail: NO_ART,
 * PARTIAL_BUDGET, DECODE_NULL, extraction failures).
 */
fun archiveThumbFailureIsSkipped(tag: String): Boolean =
    tag == "OVER_CAP" ||
        tag == "PARTIAL_UNSUPPORTED" ||
        tag.startsWith("INELIGIBLE") ||
        tag == "EXTRACT:ENCRYPTED" ||
        tag == "EXTRACT:UNSUPPORTED_METHOD"

/**
 * vc240: measured average rate for the header/notification. Zero until
 * at least a second of active time has passed — no invented rate from a
 * sub-second burst.
 */
fun archiveThumbRateBytesPerSecond(wireBytesPulled: Long, activeMillis: Long): Long =
    if (wireBytesPulled <= 0L || activeMillis < 1_000L) {
        0L
    } else {
        wireBytesPulled * 1_000L / activeMillis
    }
