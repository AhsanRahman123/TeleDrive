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
    CANCELLED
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
    val lastProgressAtMillis: Long = 0L
) {
    val remaining: Int get() = (total - done).coerceAtLeast(0)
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
    CANCEL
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
            ArchiveThumbJobStatus.STALLED -> ArchiveThumbJobStatus.RUNNING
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
 * 0.5 MB/s field link is ~100 s of transfer, and the batch loop ALSO
 * applies a per-target deadline of the same order — the watchdog is
 * the backstop for a fetch that never returns at all (the pre-vc210
 * batch awaited one fetch with no deadline: whole-entry extraction is
 * deliberately not under the frame-grab deadline, so a byte source
 * that neither delivered nor errored froze the whole run silently at
 * whatever count it had reached).
 */
const val ARCHIVE_THUMB_STALL_THRESHOLD_MS: Long = 180_000L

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
