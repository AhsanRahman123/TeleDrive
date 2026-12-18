package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
 *  - [PreviewFetchGate] single-flights per file and is latest-wins
 *    across files (vc244): opening a new page cancels the abandoned
 *    page's not-yet-completed fetch instead of queueing the current
 *    page behind it. The superseded caller re-parks behind the
 *    current fetch (never cancelling it), so swiping back finds the
 *    fetch done or running, and it never emits Failed for being
 *    superseded. One bad file cannot wedge the next.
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

/**
 * vc244: how often the watchdog re-emits stage/bytes/elapsed while an
 * attempt is silent, so a zero-byte wait shows a living elapsed
 * counter instead of a frozen "0 B" for the whole corridor.
 */
const val PREVIEW_FETCH_TICK_MS: Long = 1_000L

/**
 * vc244: the foreground preview fetch asks TDLib at the top priority
 * (32, the same as streaming/ranged reads and user transfers), not
 * the downloadDocument default 16 it used to queue behind them at.
 */
const val PREVIEW_FOREGROUND_QUEUE_PRIORITY: Int = 32

/**
 * vc244: this fetch was superseded by a newer page opening
 * (latest-wins). Deliberately NOT a [CancellationException]: the
 * collector is usually still alive (WhileSubscribed grace / parked
 * re-queue), and a CancellationException would terminate its
 * sharing flow. Callers must not surface this as Failed.
 */
class PreviewFetchSupersededException :
    Exception("Preview fetch superseded by a newer page")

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
    tickMs: Long = PREVIEW_FETCH_TICK_MS,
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

    @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    suspend fun runAttempt(managed: Boolean, retrying: Boolean): FetchAttempt =
        coroutineScope {
            // Zero until a byte proves otherwise: an attempt that
            // emits NOTHING at all is the same zero-byte wedge as
            // Progress(0) plus silence, and must reach the both-zero
            // clear+retry gate (a -1 sentinel here skipped it).
            var highest = 0L
            var total = totalBytes
            var lastByteProgressAt = nowMs()
            var lastEmitAt = nowMs()
            val stage = if (retrying) {
                PreviewFetchStage.RETRYING
            } else {
                PreviewFetchStage.FETCHING
            }
            // The producer is supervised: a download flow that THROWS
            // must close the channel with that exception (caught
            // below as Threw, so the corridor falls back), not cancel
            // this scope and escape the corridor entirely.
            val producerJob = SupervisorJob(coroutineContext[Job])
            val producerScope = CoroutineScope(coroutineContext + producerJob)
            var events: ReceiveChannel<TelegramDownloadEvent>? = null
            try {
                emit(stage, highestOverall, totalBytes)
                lastEmitAt = nowMs()
                val channel = attempt(managed).produceIn(producerScope)
                events = channel
                while (true) {
                    val window = if (highest > 0) stallWindowMs else firstByteWindowMs
                    val remaining = window - (nowMs() - lastByteProgressAt)
                    if (remaining <= 0) {
                        return@coroutineScope FetchAttempt.Stalled(highest)
                    }
                    // vc244 ticker: wake at least every tickMs to
                    // re-emit stage/bytes/elapsed, so silence still
                    // shows a living counter. The watchdog window
                    // itself is unchanged.
                    val tickWait = tickMs - (nowMs() - lastEmitAt)
                    val wait = minOf(remaining, tickWait.coerceAtLeast(1L))
                    // select, not withTimeoutOrNull(receive): a
                    // cancelled receive can swallow an event that
                    // lands at the tick instant; a losing onReceive
                    // clause never consumes.
                    val event = select<TelegramDownloadEvent?> {
                        channel.onReceive { it }
                        onTimeout(wait) { null }
                    }
                    if (event == null) {
                        if (nowMs() - lastByteProgressAt >= window) {
                            return@coroutineScope FetchAttempt.Stalled(highest)
                        }
                        emit(stage, highestOverall, total)
                        lastEmitAt = nowMs()
                        continue
                    }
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
                                emit(stage, highest, total)
                                lastEmitAt = nowMs()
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
 * One foreground preview fetch at a time, single-flight per file,
 * latest-wins across files (vc244).
 *
 * The first caller for a key runs [block]; concurrent callers for
 * the same key join it and receive the same progress and result.
 * A caller for a NEW key with [run]'s latestWins = true (the page
 * the user just opened) cancels every other not-yet-completed
 * entry: the abandoned page's fetch must never queue ahead of the
 * current page (the vc243 field shot sat on "Waiting for the
 * current file to finish…" behind a page already swiped away,
 * kept alive by WhileSubscribed(5000)). Cancelled callers surface
 * [PreviewFetchSupersededException], never a failure, and the
 * resolver re-parks them with latestWins = false: queued behind
 * the current fetch without cancelling it, so swiping back finds
 * the fetch done or running. A parked entry is itself superseded
 * by the next latest-wins page. When the last interested caller
 * leaves, the fetch is cancelled; a failure releases the gate.
 *
 * Cancelling an entry does not pause its managed TDLib download:
 * that download may be shared with a user transfer, so it keeps
 * running in TDLib's queue (demotion is a separate, held step).
 */
class PreviewFetchGate(private val scope: CoroutineScope) {

    private class Entry<T>(
        val deferred: Deferred<T>,
        val progress: MutableSharedFlow<PreviewFetchProgress>
    ) {
        var refCount: Int = 0

        @Volatile
        var started: Boolean = false

        @Volatile
        var superseded: Boolean = false
    }

    private val mapMutex = Mutex()
    private val foregroundMutex = Mutex()
    private val entries = mutableMapOf<String, Entry<*>>()

    suspend fun <T> run(
        key: String,
        totalBytes: Long = 0L,
        onProgress: suspend (PreviewFetchProgress) -> Unit,
        latestWins: Boolean = true,
        block: suspend (emit: suspend (PreviewFetchProgress) -> Unit) -> T
    ): T {
        val entry: Entry<T>
        val supersededEntries = mutableListOf<Entry<*>>()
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
            if (latestWins) {
                // Latest-wins: every other not-yet-completed entry
                // is abandoned work. It is removed now (a fresh
                // caller for that key starts a new entry instead of
                // joining a cancelled one) and cancelled after the
                // lock drops, below. A same-key join also lands
                // here: re-opening a parked page promotes it by
                // superseding whatever is ahead of it.
                val others = entries.entries
                    .filter { (otherKey, other) ->
                        otherKey != key && !other.deferred.isCompleted
                    }
                others.forEach { (otherKey, other) ->
                    entries.remove(otherKey)
                    other.superseded = true
                    supersededEntries += other
                }
            }
            entry.refCount++
            // No-op for a joined entry (already started); starts a
            // fresh one now that it is registered and refcounted.
            entry.deferred.start()
        }
        // Cancel outside the lock: the superseded callers' cleanup
        // takes mapMutex, and the new entry waits on foregroundMutex
        // only until the superseded fetch unwinds.
        supersededEntries.forEach { it.deferred.cancel() }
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
        } catch (cancelled: CancellationException) {
            // Our own collector leaving is real cancellation. The
            // entry being superseded while this caller is still
            // alive is not: surface it as superseded so the caller
            // can re-park instead of emitting Failed.
            currentCoroutineContext().ensureActive()
            if (entry.superseded) throw PreviewFetchSupersededException()
            throw cancelled
        } finally {
            // NonCancellable: a cancelled caller must still drop its
            // reference — withLock is cancellable, so without this
            // the decrement could be skipped, leaking the entry and
            // never cancelling a fetch nobody wants any more.
            withContext(NonCancellable) {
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
}
