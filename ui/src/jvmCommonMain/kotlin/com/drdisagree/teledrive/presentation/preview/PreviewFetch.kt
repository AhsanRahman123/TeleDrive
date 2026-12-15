package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc238 item 13 — the preview fetch corridor.
 *
 * vc237 field bug: most remote TXT files sat on "Preparing 0 B"
 * forever. Root cause (vc237 audit): [PreviewContentResolver]'s
 * fetchToCache collected the managed download flow with no watchdog,
 * no fallback and no retry, so the known EP26 zero-byte wedge
 * (Progress(0) then silence, hardened in PostReplace vc196-198 and
 * TransferExecutor) hung the preview indefinitely, and paging
 * neighbours started competing fetches with no cap.
 *
 * This file is the hardened corridor, mirroring the proven
 * PostReplace shape:
 *  - a BYTE-progress watchdog: the first-byte window is short
 *    (18 s) so a wedged zero-byte entry falls back fast; once bytes
 *    move, only a long stall (60 s with no new byte) abandons an
 *    attempt, so a slow-but-moving download is never cut;
 *  - managed stall -> direct fallback (the direct branch drives
 *    DownloadFile with its own resumer);
 *  - both routes stalled at exactly 0 bytes -> clear the managed
 *    entry ONCE and retry managed ONCE. Any byte progress on either
 *    route forbids the clear (the partial copy is resumable);
 *  - every stage is reported immediately (queued / fetching /
 *    retrying / copying / decrypting / reading) with true speed and
 *    elapsed where they exist — never a pinned total;
 *  - [PreviewFetchGate] single-flights per file and serialises
 *    across files: one foreground preview fetch at a time, paging
 *    neighbours queue instead of competing, and one bad file cannot
 *    wedge the next (its failure releases the gate).
 */

enum class PreviewFetchStage {
    QUEUED, FETCHING, RETRYING, COPYING, DECRYPTING, READING
}

data class PreviewFetchProgress(
    val stage: PreviewFetchStage,
    val transferred: Long,
    val total: Long,
    /** Average bytes/sec since the fetch started; null until bytes move. */
    val speedBytesPerSec: Long?,
    val elapsedMs: Long
)

sealed interface PreviewFetchOutcome {
    data class Completed(val localPath: String) : PreviewFetchOutcome
    data object Failed : PreviewFetchOutcome
}

/** First-byte window: a wedged zero-byte entry falls back within this. */
const val PREVIEW_FETCH_FIRST_BYTE_WINDOW_MS: Long = 18_000L

/** No-new-byte window once bytes are moving. */
const val PREVIEW_FETCH_STALL_WINDOW_MS: Long = 60_000L

private sealed interface FetchAttempt {
    data class Completed(val localPath: String) : FetchAttempt
    data class Stalled(val highestBytes: Long) : FetchAttempt
    data class Ended(val highestBytes: Long) : FetchAttempt
    data class Threw(val highestBytes: Long) : FetchAttempt
}

/**
 * Runs the managed -> direct -> (both-zero clear + retry) corridor.
 * [attempt] receives true for the managed queue route and false for
 * the direct route. [clearManaged] is the source-aware
 * removeManagedDownload. Progress is emitted at every stage change
 * and every byte-progress event.
 */
suspend fun previewFetchWithWatchdog(
    totalBytes: Long,
    firstByteWindowMs: Long = PREVIEW_FETCH_FIRST_BYTE_WINDOW_MS,
    stallWindowMs: Long = PREVIEW_FETCH_STALL_WINDOW_MS,
    nowMs: () -> Long = System::currentTimeMillis,
    attempt: (managed: Boolean) -> Flow<TelegramDownloadEvent>,
    clearManaged: suspend () -> Unit,
    onProgress: suspend (PreviewFetchProgress) -> Unit
): PreviewFetchOutcome {
    val startedAt = nowMs()
    var highestOverall = 0L

    suspend fun emit(stage: PreviewFetchStage, transferred: Long, total: Long) {
        val now = nowMs()
        // Average speed since the fetch started, shown only once bytes
        // have actually moved; it decays truthfully during a stall
        // instead of freezing at the last burst.
        val seconds = (now - startedAt) / 1000.0
        val speed = if (transferred > 0 && seconds > 0) {
            (transferred / seconds).toLong()
        } else {
            null
        }
        onProgress(
            PreviewFetchProgress(
                stage = stage,
                transferred = transferred,
                total = if (total > 0) total else totalBytes,
                speedBytesPerSec = speed,
                elapsedMs = now - startedAt
            )
        )
    }

    @OptIn(FlowPreview::class)
    suspend fun runAttempt(managed: Boolean, retrying: Boolean): FetchAttempt =
        coroutineScope {
            // Zero until a byte proves otherwise: an attempt that
            // emits NOTHING at all is the same zero-byte wedge as
            // Progress(0) plus silence, and must reach the both-zero
            // clear+retry gate (a -1 sentinel here skipped it).
            var highest = 0L
            var total = totalBytes
            var lastByteProgressAt = nowMs()
            // The producer is supervised: a download flow that THROWS
            // must close the channel with that exception (caught
            // below as Threw, so the corridor falls back), not cancel
            // this scope and escape the corridor entirely.
            val producerJob = SupervisorJob(coroutineContext[Job])
            val producerScope = CoroutineScope(coroutineContext + producerJob)
            var events: ReceiveChannel<TelegramDownloadEvent>? = null
            try {
                emit(
                    if (retrying) {
                        PreviewFetchStage.RETRYING
                    } else {
                        PreviewFetchStage.FETCHING
                    },
                    highestOverall,
                    totalBytes
                )
                val channel = attempt(managed).produceIn(producerScope)
                events = channel
                while (true) {
                    val window = if (highest > 0) stallWindowMs else firstByteWindowMs
                    val remaining = window - (nowMs() - lastByteProgressAt)
                    if (remaining <= 0) {
                        return@coroutineScope FetchAttempt.Stalled(highest)
                    }
                    val event = withTimeoutOrNull(remaining) { channel.receive() }
                        ?: return@coroutineScope FetchAttempt.Stalled(highest)
                    when (event) {
                        is TelegramDownloadEvent.Completed ->
                            return@coroutineScope FetchAttempt.Completed(event.localPath)
                        is TelegramDownloadEvent.Progress -> {
                            if (event.totalBytes > 0) total = event.totalBytes
                            if (event.transferredBytes > highest) {
                                highest = event.transferredBytes
                                if (highest > highestOverall) {
                                    highestOverall = highest
                                }
                                if (highest > 0) {
                                    // Only real byte progress restarts
                                    // the watchdog; resumer-poke events
                                    // at the same size do not (vc197).
                                    lastByteProgressAt = nowMs()
                                }
                                emit(
                                    if (retrying) {
                                        PreviewFetchStage.RETRYING
                                    } else {
                                        PreviewFetchStage.FETCHING
                                    },
                                    highest,
                                    total
                                )
                            }
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                FetchAttempt.Ended(highest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ClosedReceiveChannelException) {
                FetchAttempt.Ended(highest)
            } catch (e: Exception) {
                SafeLog.w("PreviewFetch", "Preview download attempt threw", e)
                FetchAttempt.Threw(highest)
            } finally {
                events?.cancel()
                producerScope.cancel()
                producerJob.complete()
            }
        }

    fun highestOf(attempt: FetchAttempt): Long = when (attempt) {
        is FetchAttempt.Completed -> Long.MAX_VALUE
        is FetchAttempt.Stalled -> attempt.highestBytes
        is FetchAttempt.Ended -> attempt.highestBytes
        is FetchAttempt.Threw -> attempt.highestBytes
    }

    // Any non-completion of the managed route — stall, silent end or
    // a thrown TDLib error — falls back to the direct route; the
    // corridor is bounded at three attempts whatever the failure mode.
    val managed = runAttempt(managed = true, retrying = false)
    if (managed is FetchAttempt.Completed) {
        return PreviewFetchOutcome.Completed(managed.localPath)
    }
    SafeLog.w(
        "PreviewFetch",
        "Managed preview download did not complete " +
            "(${highestOf(managed)} bytes); trying the direct path"
    )
    val direct = runAttempt(managed = false, retrying = true)
    if (direct is FetchAttempt.Completed) {
        return PreviewFetchOutcome.Completed(direct.localPath)
    }
    // Both-zero gate: only a proven zero-byte wedge on BOTH routes may
    // clear the managed entry. Any byte anywhere forbids it.
    if (highestOf(managed) != 0L || highestOf(direct) != 0L) {
        return PreviewFetchOutcome.Failed
    }
    SafeLog.w(
        "PreviewFetch",
        "Both preview download routes stalled at 0 bytes; clearing the " +
            "managed entry once and retrying"
    )
    val cleared = try {
        clearManaged()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SafeLog.w("PreviewFetch", "Clearing managed preview download failed", e)
        false
    }
    if (!cleared) return PreviewFetchOutcome.Failed
    return when (val retry = runAttempt(managed = true, retrying = true)) {
        is FetchAttempt.Completed -> PreviewFetchOutcome.Completed(retry.localPath)
        else -> PreviewFetchOutcome.Failed
    }
}

/**
 * One foreground preview fetch at a time, single-flight per file.
 *
 * The first caller for a key runs [block]; concurrent callers for
 * the same key join it and receive the same progress and result.
 * Callers for other keys queue (QUEUED stage immediately) behind
 * the running fetch instead of competing with it. When the last
 * interested caller leaves, the fetch is cancelled so a page the
 * user swiped away from cannot wedge the next file; a failure
 * releases the gate the same way.
 */
class PreviewFetchGate(private val scope: CoroutineScope) {

    private class Entry<T>(
        val deferred: Deferred<T>,
        val progress: MutableSharedFlow<PreviewFetchProgress>
    ) {
        var refCount: Int = 0

        @Volatile
        var started: Boolean = false
    }

    private val mapMutex = Mutex()
    private val foregroundMutex = Mutex()
    private val entries = mutableMapOf<String, Entry<*>>()

    suspend fun <T> run(
        key: String,
        totalBytes: Long = 0L,
        onProgress: suspend (PreviewFetchProgress) -> Unit,
        block: suspend (emit: suspend (PreviewFetchProgress) -> Unit) -> T
    ): T {
        val entry: Entry<T>
        mapMutex.withLock {
            @Suppress("UNCHECKED_CAST")
            val existing = entries[key] as Entry<T>?
            if (existing != null && !existing.deferred.isCompleted) {
                entry = existing
            } else {
                val progress = MutableSharedFlow<PreviewFetchProgress>(
                    replay = 1,
                    extraBufferCapacity = 64
                )
                lateinit var self: Entry<T>
                // Supervised: a failed fetch reports through await()
                // to its callers only, never into the gate scope, so
                // one bad file cannot wedge or crash the next.
                val supervisor = SupervisorJob(scope.coroutineContext[Job])
                val supervised = CoroutineScope(
                    scope.coroutineContext + supervisor
                )
                // LAZY: the body reads `self`, so it must not run
                // before the entry exists — an eager async on the IO
                // dispatcher could win that race and crash the fetch.
                val deferred = supervised.async(
                    start = kotlinx.coroutines.CoroutineStart.LAZY
                ) {
                    foregroundMutex.withLock {
                        self.started = true
                        block { update -> progress.tryEmit(update) }
                    }
                }
                // Complete the supervisor with the fetch so the gate
                // never leaks an active job into its scope.
                deferred.invokeOnCompletion { supervisor.complete() }
                self = Entry(deferred, progress)
                entries[key] = self
                entry = self
            }
            entry.refCount++
            // No-op for a joined entry (already started); starts a
            // fresh one now that it is registered and refcounted.
            entry.deferred.start()
        }
        if (!entry.started) {
            onProgress(
                PreviewFetchProgress(
                    stage = PreviewFetchStage.QUEUED,
                    transferred = 0L,
                    total = totalBytes,
                    speedBytesPerSec = null,
                    elapsedMs = 0L
                )
            )
        }
        return try {
            coroutineScope {
                val forwarding = async {
                    entry.progress.collect { update -> onProgress(update) }
                }
                try {
                    entry.deferred.await()
                } finally {
                    forwarding.cancel()
                }
            }
        } finally {
            var cancelFetch = false
            mapMutex.withLock {
                entry.refCount--
                if (entry.refCount <= 0) {
                    if (entries[key] === entry) entries.remove(key)
                    cancelFetch = !entry.deferred.isCompleted
                }
            }
            if (cancelFetch) entry.deferred.cancel()
        }
    }
}
