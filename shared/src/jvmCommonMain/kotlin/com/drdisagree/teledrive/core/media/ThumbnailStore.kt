package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.flowOf

interface ThumbnailStore {

    suspend fun thumbnailBytes(fileId: String): ByteArray?

    suspend fun uploadThumbnailFile(fileId: String): File?

    /** Promote the temporary preview created for Telegram into the persistent local cache. */
    suspend fun cacheUploadedThumbnail(fileId: String, temporaryPath: String): Boolean = false

    /** Explicit user request; bypasses the manual-only viewing policy. */
    suspend fun generateNow(fileId: String): ByteArray? = thumbnailBytes(fileId)

    /** Refresh an existing automatic image/video thumbnail after its original is downloaded. */
    suspend fun refreshCachedThumbnailFromLocalOriginal(fileId: String) = Unit

    /** Durable, non-blocking preparation after a successful upload. */
    suspend fun enqueueAfterUpload(fileId: String) = Unit

    /** Currently executing durable preparation jobs, for the manager's live queue view. */
    fun observeActiveJobs(): Flow<Set<String>> = flowOf(emptySet())

    /** Cancel queued and currently running preparation jobs. */
    suspend fun cancelJobs(fileIds: List<String>) = Unit

    /** Pause without deleting durable queue records. */
    suspend fun pauseJobs(fileIds: List<String>) = Unit

    suspend fun pauseAllJobs() = Unit

    suspend fun resumeQueue() = Unit

    suspend fun cancelAllJobs() = Unit

    suspend fun retryJobs(fileIds: List<String>) = Unit

    /** Durable, non-blocking preparation explicitly requested by the user. */
    suspend fun enqueueManual(fileId: String) = Unit

    /** Queue an item only when its effective file/folder policy is Automatic. */
    suspend fun enqueueAutomatic(fileId: String) = Unit

    suspend fun enqueueAutomatic(fileIds: List<String>) {
        fileIds.forEach { enqueueAutomatic(it) }
    }

    suspend fun enqueueManual(fileIds: List<String>) {
        fileIds.forEach { enqueueManual(it) }
    }

}

/**
 * vc244 slice B — gallery thumbnail generation lanes.
 *
 * Before this, both stores shared one FIFO semaphore between the
 * tile the user is looking at and background/upload jobs, had no
 * per-file single-flight (the same file could generate twice), and
 * a remote fetch could hold a permit for 45-90 s. Now generation
 * runs through [ThumbnailGenerationGate]: a [PriorityPermitGate]
 * with an on-demand lane (visible tile / explicit generate) ahead
 * of the background lane (queued jobs, upload decoration), one
 * in-flight generation per key (a visible join boosts the queued
 * ticket), and remote fetches bounded by
 * [THUMBNAIL_REMOTE_DEADLINE_MS] with timeout distinguished from
 * "there is no thumbnail" so a timeout never earns the one-hour
 * failure rest ([ThumbnailFailureRest]).
 */
enum class ThumbnailLane(val priority: Int) {
    BACKGROUND(0),
    ON_DEMAND(1)
}

/** Hard bound on one remote thumbnail fetch (vc244: ~15 s, was 45-90 s). */
const val THUMBNAIL_REMOTE_DEADLINE_MS: Long = 15_000L

/** Outcome of one generation, distinguishing timeout from no-thumbnail. */
sealed interface ThumbnailGenerateResult {
    class Bytes(val bytes: ByteArray) : ThumbnailGenerateResult
    data object NoThumbnail : ThumbnailGenerateResult
    data object TimedOut : ThumbnailGenerateResult

    /** The bytes, or null for both non-success outcomes. */
    fun bytesOrNull(): ByteArray? = (this as? Bytes)?.bytes
}

/** Outcome of one deadline-bounded remote fetch. */
sealed interface ThumbnailDeadlineResult<out T> {
    data class Found<T>(val value: T) : ThumbnailDeadlineResult<T>
    data object Missing : ThumbnailDeadlineResult<Nothing>
    data object TimedOut : ThumbnailDeadlineResult<Nothing>
}

/**
 * Runs [block] (a remote thumbnail fetch) under [deadlineMs].
 * A null return inside the deadline is [ThumbnailDeadlineResult.Missing]
 * (proven no thumbnail); exceeding it is
 * [ThumbnailDeadlineResult.TimedOut] — never conflated, because only
 * the former may rest. Cancellation of the caller still propagates.
 */
suspend fun <T> withThumbnailRemoteDeadline(
    deadlineMs: Long = THUMBNAIL_REMOTE_DEADLINE_MS,
    block: suspend () -> T?
): ThumbnailDeadlineResult<T> {
    val holder = arrayOfNulls<Any?>(1)
    val completed = kotlinx.coroutines.withTimeoutOrNull(deadlineMs) {
        holder[0] = block()
        true
    }
    if (completed == null) return ThumbnailDeadlineResult.TimedOut
    @Suppress("UNCHECKED_CAST")
    val value = holder[0] as T?
    return if (value == null) {
        ThumbnailDeadlineResult.Missing
    } else {
        ThumbnailDeadlineResult.Found(value)
    }
}

/**
 * Downloads a file's stored icon (APK icon etc.) for use as its
 * thumbnail, shared by both stores. Cancellation propagates —
 * including the [withThumbnailRemoteDeadline] timeout, which is a
 * [CancellationException]: swallowing it here (the old Android
 * runCatching) turned a slow icon fetch into a proven
 * no-thumbnail and rested the tile for an hour. A plain failure
 * is null (no icon), never a throw into generation. [decrypt]
 * unwraps sealed icon bytes, or returns them unchanged.
 */
suspend fun fetchThumbnailIconBytes(
    telegramClient: TelegramClient,
    iconFileId: String,
    decrypt: (ByteArray) -> ByteArray?
): ByteArray? {
    var readyPath: String? = null
    val rawRemoteFileId = iconFileId.substringBefore(":")
    try {
        telegramClient.downloadDocument(rawRemoteFileId).collect { event ->
            if (event is TelegramDownloadEvent.Completed) {
                readyPath = event.localPath
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }
    val path = readyPath ?: return null
    val rawBytes = runCatching { File(path).readBytes() }.getOrNull() ?: return null
    return decrypt(rawBytes)
}

/**
 * Telegram's own thumbnail for a message, shared by both stores.
 * Cancellation (including the remote-deadline timeout) propagates
 * for the same reason as [fetchThumbnailIconBytes]; a plain
 * failure is null.
 */
suspend fun fetchRemoteThumbnailBytes(
    telegramClient: TelegramClient,
    chatId: Long,
    messageId: Long
): ByteArray? = try {
    telegramClient.fetchThumbnail(chatId, messageId)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/**
 * Background-job timeout retries (both stores): a remote-fetch
 * timeout is not proof there is no thumbnail, so it must not burn
 * one of the job's few durable attempts — three slow fetches used
 * to delete the job for good. Timeouts reschedule with growing
 * backoff instead, up to a high timeout-only cap; past the cap
 * the caller falls back to consuming a durable attempt, so a
 * permanently hanging fetch still terminates. Counts are
 * in-memory: a restart re-arms the cap, which only ever grants
 * more retries, never fewer.
 */
class ThumbnailTimeoutBackoff(
    private val maxTimeoutRetries: Int = MAX_TIMEOUT_RETRIES,
    private val baseDelayMs: Long = BASE_DELAY_MS,
    private val maxDelayMs: Long = MAX_DELAY_MS
) {
    private val timeoutCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Records one timeout for [fileId] and returns how long to
     * wait before retrying, or null when the timeout-only cap is
     * exhausted (the caller then consumes a durable attempt).
     * Once exhausted it stays exhausted until [clear], so mixed
     * timeout/failure sequences cannot re-arm forever.
     */
    fun onTimeout(fileId: String): Long? {
        val count = timeoutCounts.merge(fileId, 1) { old, one -> old + one } ?: 1
        if (count > maxTimeoutRetries) return null
        val shift = (count - 1).coerceAtMost(20)
        return (baseDelayMs shl shift).coerceAtMost(maxDelayMs)
    }

    fun clear(fileId: String) {
        timeoutCounts.remove(fileId)
    }

    companion object {
        /** ~12 timeouts at a 15 s deadline each, then attempts apply. */
        const val MAX_TIMEOUT_RETRIES = 12
        const val BASE_DELAY_MS = 15_000L
        const val MAX_DELAY_MS = 5L * 60L * 1000L
    }
}

/**
 * The one-hour rest for proven no-thumbnail files (Android store).
 * A timeout records nothing: it is not proof there is no thumbnail,
 * and resting it hid tiles for an hour after one slow fetch.
 */
class ThumbnailFailureRest(
    private val restMs: Long = 60L * 60L * 1000L
) {
    private val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun record(fileId: String, result: ThumbnailGenerateResult, nowMs: Long) {
        when (result) {
            is ThumbnailGenerateResult.Bytes -> failedAt.remove(fileId)
            ThumbnailGenerateResult.NoThumbnail -> failedAt[fileId] = nowMs
            ThumbnailGenerateResult.TimedOut -> Unit
        }
    }

    fun isResting(fileId: String, nowMs: Long): Boolean {
        val at = failedAt[fileId] ?: return false
        return nowMs - at < restMs
    }

    fun clear(fileId: String) {
        failedAt.remove(fileId)
    }
}

/**
 * Priority-lane permits + per-key single-flight for thumbnail
 * generation. [permits] bounds concurrent generations (Android 3;
 * desktop keeps its CPU/heap-derived count). Callers for a key
 * already in flight join it; an on-demand join boosts its queued
 * ticket ahead of background work. When the last caller for a key
 * leaves, the generation is cancelled, so pause-all and tile
 * scroll-away still stop work nobody wants.
 */
class ThumbnailGenerationGate(
    permits: Int,
    private val scope: kotlinx.coroutines.CoroutineScope
) {
    private val permitsGate =
        com.drdisagree.teledrive.core.archive.PriorityPermitGate(permits)

    private class Entry<T>(
        val deferred: kotlinx.coroutines.Deferred<T>,
        val ticket: com.drdisagree.teledrive.core.archive.PriorityPermitGate.Ticket
    ) {
        var refCount: Int = 0
    }

    private val mapMutex = kotlinx.coroutines.sync.Mutex()
    private val entries = mutableMapOf<String, Entry<*>>()

    suspend fun <T> run(
        key: String,
        lane: ThumbnailLane,
        block: suspend () -> T
    ): T {
        val entry: Entry<T>
        mapMutex.withLock {
            @Suppress("UNCHECKED_CAST")
            val existing = entries[key] as Entry<T>?
            if (existing != null && !existing.deferred.isCompleted) {
                entry = existing
                // A visible tile joining queued background work
                // boosts it; a background join never demotes.
                existing.ticket.boost(lane.priority)
            } else {
                val ticket = permitsGate.acquireTicket(lane.priority)
                val supervisor = kotlinx.coroutines.SupervisorJob(
                    scope.coroutineContext[kotlinx.coroutines.Job]
                )
                val supervised = kotlinx.coroutines.CoroutineScope(
                    scope.coroutineContext + supervisor
                )
                val deferred = supervised.async(
                    start = kotlinx.coroutines.CoroutineStart.LAZY
                ) {
                    try {
                        ticket.await()
                        block()
                    } finally {
                        ticket.release()
                    }
                }
                deferred.invokeOnCompletion { supervisor.complete() }
                entry = Entry(deferred, ticket)
                entries[key] = entry
            }
            entry.refCount++
            entry.deferred.start()
        }
        return try {
            entry.deferred.await()
        } finally {
            // NonCancellable: a cancelled caller (tile scrolled away,
            // pause-all) must still drop its reference — withLock is
            // cancellable, so without this the decrement could be
            // skipped, leaking the entry and never cancelling a
            // generation nobody wants any more.
            withContext(NonCancellable) {
                var cancelGeneration = false
                mapMutex.withLock {
                    entry.refCount--
                    if (entry.refCount <= 0) {
                        if (entries[key] === entry) entries.remove(key)
                        cancelGeneration = !entry.deferred.isCompleted
                    }
                }
                if (cancelGeneration) entry.deferred.cancel()
            }
        }
    }
}
