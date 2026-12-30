package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.power.PowerMonitor
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Transient failures retry with exponential backoff; rate limits wait the server-given delay. */
class TransferQueueDrainer(
    private val transferDao: TransferDao,
    private val fileDao: FileDao,
    private val transferExecutor: TransferExecutor,
    private val backupSessionTracker: BackupSessionTracker,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val powerMonitor: PowerMonitor,
    private val backupResumeScheduler: BackupResumeScheduler,
    // vc188 Note 6 §3: optional so direct test constructions keep compiling;
    // Koin supplies the real service in production.
    private val uploadCopyCleanup: UploadCopyCleanupService? = null
) {

    /**
     * vc263: cache-limit enforcement on transfer drain. Set by the
     * platform entry point (Application / desktop Main) to a
     * fire-and-forget launcher, so enforcement never blocks or
     * stalls uploads — the queue has already drained when it runs,
     * and the hook itself only schedules the work.
     */
    @Volatile
    var onQueueDrained: (() -> Unit)? = null

    private val claimLock = Mutex()
    private val executing = mutableMapOf<String, Pair<TransferType, Long>>()

    /**
     * The Pause-all hold (vc184 A2): while set, no drain claims new work. The
     * repository writes the rows PAUSED first; the platform scheduler then sets
     * this hold (and stops the current worker), and clears it only on an
     * explicit resume. Without it, Pause all on Android was only a row write:
     * the scheduler's pause() was a no-op, so the next kick — a new enqueue, a
     * wake, a backup-resume — restarted the worker and the queue moved again
     * behind the user's back. Desktop's scheduler has carried an equivalent
     * latch (globallyPaused) since its bulk-control fix; this is the shared
     * engine half of the same contract.
     */
    @Volatile
    private var pauseHold = false

    fun setPauseHold(hold: Boolean) {
        pauseHold = hold
    }

    fun isPauseHeld(): Boolean = pauseHold

    /**
     * vc240 item 12: the hold is also persisted — after process death
     * the in-memory latch is gone but Pause all must still mean paused
     * until Resume all. Effective hold = latch OR persisted flag.
     */
    private suspend fun effectivePauseHold(): Boolean =
        pauseHold || settingsRepository.preferences.first().transfersPauseHeld

    /**
     * Serializes drains (vc184 A2): a replacement drain must not observe the
     * previous drain's teardown window — executing entries already removed,
     * claimed rows not yet requeued by the cancellation recovery — or it
     * finds nothing to claim, exits, and the rows the recovery then requeues
     * are stranded with no drain to run them. Holding this mutex for the
     * whole drain (recovery included) means a new drain only ever starts
     * from the recovered state.
     */
    private val drainMutex = Mutex()

    suspend fun drain(
        isStopped: () -> Boolean,
        onTerminalFailure: suspend (TransferEntity) -> Unit,
        onCompleted: suspend (TransferEntity) -> Unit = {}
    ): TransferDrainResult {
        if (effectivePauseHold()) return TransferDrainResult.COMPLETED
        val result = drainMutex.withLock {
            drainLocked(isStopped, onTerminalFailure, onCompleted)
        }
        if (result == TransferDrainResult.COMPLETED) {
            // vc188 Note 6 §3: the queue draining to idle is a state change —
            // TDLib is no longer busy, so pending upload-copy cleanups get a
            // full re-verification pass. Best-effort: cleanup must never fail
            // or delay the drain's own result.
            try {
                uploadCopyCleanup?.retryPending("transfer-queue-idle")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Best-effort only; the obligation stays recorded for the next trigger.
            }
            // vc263: the pile grew freely while transfers ran and
            // enforcement deferred; drain is the moment it can hold.
            runCatching { onQueueDrained?.invoke() }
        }
        return result
    }

    private suspend fun drainLocked(
        isStopped: () -> Boolean,
        onTerminalFailure: suspend (TransferEntity) -> Unit,
        onCompleted: suspend (TransferEntity) -> Unit = {}
    ): TransferDrainResult {
        if (effectivePauseHold()) return TransferDrainResult.COMPLETED
        var interrupted = false
        var backupsHeld = false
        var scopeCompleted = false

        try {
            coroutineScope {
            List(MAX_CONCURRENCY) { slot ->
                launch {
                    var consecutiveSlotErrors = 0
                    while (true) {
                      var claimed: String? = null
                      try {
                        if (isStopped()) {
                            interrupted = true
                            return@launch
                        }
                        val prefs = settingsRepository.preferences.first()
                        if (pauseHold || prefs.transfersPauseHeld) return@launch
                        if (slot >= concurrencyOf(prefs)) {
                            if (!awaitSlot(slot)) return@launch
                            continue
                        }
                        val status = networkMonitor.currentStatus()
                        val blocked = status == NetworkStatus.UNAVAILABLE ||
                                (status == NetworkStatus.METERED && !prefs.allowMeteredTransfers)
                        if (blocked) {
                            interrupted = true
                            return@launch
                        }
                        val hold = BackupGate.hold(prefs, status, powerMonitor.isCharging())
                        val next = claimNextQueued(includeBackups = hold == null)
                        claimed = next
                        if (next == null) {
                            if (hold != null && transferDao.hasQueued(TransferType.BACKUP)) {
                                backupsHeld = true
                            }
                            if (othersBusy()) {
                                delay(IDLE_POLL_MS.milliseconds)
                                continue
                            }
                            return@launch
                        }
                        consecutiveSlotErrors = 0
                        try {
                            runTransfer(next, prefs.transferRetryCount, onTerminalFailure, onCompleted)
                        } finally {
                            withContext(NonCancellable) {
                                claimLock.withLock { executing.remove(next) }
                            }
                        }
                      } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                      } catch (error: Throwable) {
                        // vc280 (upstream 27d131aa seam): one
                        // slot dying outside the executor
                        // (network/power/settings read throwing
                        // an Error) used to cancel every
                        // sibling slot in this coroutineScope
                        // and kill the whole queue. The slot
                        // logs, backs off briefly so a poisoned
                        // read cannot busy-loop, and the queue
                        // moves on. Concurrency is unchanged:
                        // the user's 1-6 active slots stand.
                        com.drdisagree.teledrive.core.common.SafeLog.e(
                            TAG, "Transfer slot $slot failed; queue continues", error
                        )
                        // A claim that died mid-way must not
                        // leak its executing entry, or
                        // othersBusy() would hold the drain
                        // open forever.
                        claimed?.let { id ->
                            withContext(NonCancellable) {
                                claimLock.withLock { executing.remove(id) }
                            }
                        }
                        // A permanently poisoned read must
                        // not spin this slot forever: after a
                        // few consecutive failures the drain
                        // ends interrupted (rows requeue) and
                        // the next kick retries cleanly.
                        if (++consecutiveSlotErrors >= MAX_SLOT_ERRORS) {
                            interrupted = true
                            return@launch
                        }
                        delay(IDLE_POLL_MS.milliseconds)
                      }
                    }
                }
            }.joinAll()
            scopeCompleted = true
            }
        } finally {
            if (!scopeCompleted) {
                // The drain was cancelled rather than finishing: on Android this
                // is what WorkManager does to the running worker whenever a
                // resume/rekick REPLACEs it. Rows this drain had claimed stay
                // RUNNING, and nothing else requeues them until the next process
                // start — the transfer looks alive in the UI (stale-speed guard
                // shows it as merely "waiting") but never moves again, which is
                // how Resume could leave in-flight rows stranded (vc184 A2).
                // Run the interrupted path's recovery here too.
                withContext(NonCancellable) {
                    transferDao.requeueRunning()
                    transferDao.failInterruptedArchiveDownloads(System.currentTimeMillis())
                }
            }
        }
        if (backupsHeld) scheduleResume()
        if (interrupted) {
            withContext(NonCancellable) {
                transferDao.requeueRunning()
                transferDao.failInterruptedArchiveDownloads(System.currentTimeMillis())
            }
            return TransferDrainResult.INTERRUPTED
        }
        return TransferDrainResult.COMPLETED
    }

    suspend fun hasRunnableWork(): Boolean {
        val prefs = settingsRepository.preferences.first()
        if (pauseHold || prefs.transfersPauseHeld) return false
        val hold = currentHold(prefs)
        if (nextClaimable(includeBackups = hold == null) != null) return true
        if (hold != null && transferDao.hasQueued(TransferType.BACKUP)) scheduleResume()
        return false
    }

    private fun currentHold(prefs: UserPreferences) =
        BackupGate.hold(prefs, networkMonitor.currentStatus(), powerMonitor.isCharging())

    private suspend fun scheduleResume() {
        val prefs = settingsRepository.preferences.first()
        backupResumeScheduler.resumeWhen(prefs.backupChargingOnly, prefs.backupWifiOnly)
    }

    private fun concurrencyOf(prefs: UserPreferences): Int =
        prefs.transferConcurrency.coerceIn(1, MAX_CONCURRENCY)

    /**
     * Raising the setting wakes a parked slot at once; returns false once the queue drains so the
     * slot can finish.
     */
    private suspend fun awaitSlot(slot: Int): Boolean {
        val widened = withTimeoutOrNull(SLOT_WAIT_MS.milliseconds) {
            settingsRepository.preferences.first { slot < concurrencyOf(it) }
        }
        if (widened != null) return true
        val hold = currentHold(settingsRepository.preferences.first())
        return nextClaimable(includeBackups = hold == null) != null
    }

    private suspend fun nextClaimable(
        includeBackups: Boolean,
        skip: Set<String> = emptySet(),
        includeUploads: Boolean = true
    ): TransferEntity? {
        val types = TransferType.entries.filter { type ->
            type != TransferType.ARCHIVE_DOWNLOAD &&
                (includeBackups || type != TransferType.BACKUP) &&
                (includeUploads || type.isIncoming)
        }
        if (types.isEmpty()) return null
        return transferDao.nextQueuedOf(types, skip.size + 1).firstOrNull { it.id !in skip }
    }

    private suspend fun claimNextQueued(includeBackups: Boolean): String? = claimLock.withLock {
        // vc281 (upstream Android shape): one outgoing
        // claimed at a time — preparation and bytes of a
        // single upload/backup — while downloads use the
        // other slots of the user's 1-6 setting. Claim
        // order still favours a waiting small file ahead
        // of a waiting large (priority column); it just
        // never runs beside the running outgoing.
        // vc282: one large outgoing claimed; small outgoing
        // claim beside it within the user maximum (byte gate
        // enforces the same shape at byte phase).
        val prefs = settingsRepository.preferences.first()
        val max = concurrencyOf(prefs)
        val outgoing = executing.values.filter { !it.first.isIncoming }
        val largeRunning = outgoing.any {
            it.second > UploadByteGate.SMALL_FILE_BYTES
        }
        var candidate = nextClaimable(
            includeBackups = includeBackups,
            skip = executing.keys,
            includeUploads = outgoing.size < max
        )
        if (candidate != null && !candidate.type.isIncoming &&
            largeRunning &&
            candidate.sizeBytes > UploadByteGate.SMALL_FILE_BYTES
        ) {
            // A second large waits; a small or download behind
            // it may still claim.
            candidate = nextClaimable(
                includeBackups = includeBackups,
                skip = executing.keys + candidate.id,
                includeUploads = outgoing.size < max
            )?.takeIf {
                it.type.isIncoming ||
                    it.sizeBytes <= UploadByteGate.SMALL_FILE_BYTES
            }
        }
        val next = candidate ?: return@withLock null
        transferDao.setState(next.id, TransferState.RUNNING, System.currentTimeMillis())
        executing[next.id] = next.type to next.sizeBytes
        next.id
    }

    private suspend fun othersBusy(): Boolean = claimLock.withLock { executing.isNotEmpty() }

    private suspend fun runTransfer(
        transferId: String,
        maxRetries: Int,
        onTerminalFailure: suspend (TransferEntity) -> Unit,
        onCompleted: suspend (TransferEntity) -> Unit = {}
    ) {
        var attempt = 0
        while (true) {
            val current = transferDao.byId(transferId) ?: return
            if (current.state != TransferState.RUNNING) return

            // vc189 Note 17 §5.1.2 (L3): per-slot isolation. The executor now
            // converts its own failures to outcomes, but an escaped exception
            // must STILL never propagate out of this slot — inside the shared
            // coroutineScope it would cancel every sibling slot and kill the
            // whole drain. Convert it here into the exact same Failed path
            // below (single terminal write, one onTerminalFailure), so one
            // poisoned transfer fails alone and the drain continues.
            val outcome = try {
                transferExecutor.execute(current)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: com.drdisagree.teledrive.core.telegram.TelegramException) {
                com.drdisagree.teledrive.core.common.SafeLog.e(
                    TAG, "Transfer execution escaped executor boundary: id=${current.id} name=${current.displayName}", error
                )
                TransferOutcome.Failed(error.message, error.retryAfterSeconds)
            } catch (error: Exception) {
                com.drdisagree.teledrive.core.common.SafeLog.e(
                    TAG, "Transfer execution escaped executor boundary: id=${current.id} name=${current.displayName}", error
                )
                TransferOutcome.Failed(error.message ?: error::class.simpleName ?: "Transfer failed")
            } catch (error: Throwable) {
                // vc280: same per-transfer isolation for a
                // non-Exception Throwable escaping the
                // executor boundary; this transfer fails
                // alone through the normal Failed path.
                com.drdisagree.teledrive.core.common.SafeLog.e(
                    TAG, "Transfer execution escaped executor boundary: id=${current.id} name=${current.displayName}", error
                )
                TransferOutcome.Failed("The transfer stopped because of an unexpected error. Try again.")
            }

            when (outcome) {
                is TransferOutcome.Completed -> {
                    refreshSession(current.backupSessionId)
                    runCatching { onCompleted(current) }
                    return
                }

                is TransferOutcome.Paused -> {
                    // Pause already changed the row to PAUSED. Do not write PAUSED again:
                    // Resume all may have changed it back to QUEUED while the old native
                    // request was winding down. Leaving QUEUED lets this slot pick it up again.
                    return
                }

                is TransferOutcome.Canceled -> {
                    markState(transferId, TransferState.CANCELLED)
                    refreshSession(current.backupSessionId)
                    return
                }

                is TransferOutcome.Failed -> {
                    // vc240 item 11: a flood-wait is the server saying
                    // "wait", not a failure of this transfer — it must
                    // not consume retry attempts, and a single Pause
                    // during the wait must take effect at once.
                    val floodWaitSeconds = outcome.retryAfterSeconds
                    if (floodWaitSeconds != null) {
                        if (!awaitFloodWait(transferId, floodWaitSeconds)) return
                        continue
                    }
                    attempt++
                    if (attempt > maxRetries) {
                        withContext(NonCancellable) {
                            transferDao.setFailed(
                                transferId,
                                TransferState.FAILED,
                                outcome.message,
                                System.currentTimeMillis()
                            )
                            current.fileId?.let { fileId ->
                                fileDao.setBackupStateIfLocalOnly(fileId, BackupState.FAILED)
                            }
                            onTerminalFailure(current)
                        }
                        refreshSession(current.backupSessionId)
                        return
                    }
                    val backoffSeconds =
                        (BASE_BACKOFF_SECONDS shl (attempt - 1)).coerceAtMost(MAX_BACKOFF_SECONDS)
                    if (!awaitFloodWait(transferId, backoffSeconds)) return
                }
            }
        }
    }

    /**
     * vc240 item 11: waits [seconds] in short slices, watching the row:
     * returns false the moment the row leaves RUNNING (single Pause /
     * Cancel / Pause all), so the wait never ignores the user. The
     * slot stays held for the server-given wait — releasing and
     * re-claiming would hammer Telegram inside its flood window.
     */
    private suspend fun awaitFloodWait(transferId: String, seconds: Int): Boolean {
        // vc260: waiting out a flood-wait/backoff is not preparation —
        // clear any stage so the row does not read "Preparing…" while
        // the slot is only waiting to retry.
        transferDao.setStage(transferId, null, System.currentTimeMillis())
        var remainingMs = seconds.coerceAtLeast(0) * 1000L
        while (remainingMs > 0) {
            val slice = minOf(remainingMs, CONTROL_POLL_MS)
            delay(slice.milliseconds)
            remainingMs -= slice
            if (transferDao.byId(transferId)?.state != TransferState.RUNNING) return false
            if (pauseHold) return false
        }
        return transferDao.byId(transferId)?.state == TransferState.RUNNING
    }

    private suspend fun refreshSession(sessionId: String?) {
        withContext(NonCancellable) { backupSessionTracker.refresh(sessionId) }
    }

    private suspend fun markState(transferId: String, state: TransferState) {
        withContext(NonCancellable) {
            transferDao.setState(transferId, state, System.currentTimeMillis())
        }
    }

    private companion object {
        const val TAG = "TransferQueueDrainer"
        const val MAX_CONCURRENCY = 6
        const val SLOT_WAIT_MS = 5_000L
        const val IDLE_POLL_MS = 1_000L
        const val BASE_BACKOFF_SECONDS = 2
        const val MAX_BACKOFF_SECONDS = 300
        const val CONTROL_POLL_MS = 250L
        const val MAX_SLOT_ERRORS = 5
    }
}
