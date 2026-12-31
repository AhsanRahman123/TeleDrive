package com.drdisagree.teledrive.core.transfer

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramSession
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.data.mapper.toDomain
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.transfers.TransferProgressSession
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Expedited with a dataSync foreground service, so long transfers survive app death. */
class TransferQueueWorker(
    appContext: Context,
    params: WorkerParameters,
    private val drainer: TransferQueueDrainer,
    private val settingsRepository: SettingsRepository,
    private val appNotifications: AppNotifications,
    private val transferDao: TransferDao,
    private val telegramSession: TelegramSession,
    // vc276 (Note 48): the ONE counts owner the Transfers
    // screen and island render (Koin single). The worker used
    // to derive done/total from the SQL completed-since-window,
    // which dropped early completions when a big file was
    // enqueued late ("3 of 4" vs Transfers "4 of 5").
    private val progressSession: TransferProgressSession =
        TransferProgressSession()
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        try {
            if (!drainer.hasRunnableWork()) return Result.success()
            if (!telegramSession.ensureReady()) return Result.retry()
            appNotifications.createChannels()
            runCatching { setForeground(getForegroundInfo()) }

            val finishedNames = mutableListOf<String>()
            val result = coroutineScope {
                val progress = launch { showProgress() }
                drainer.drain(
                    isStopped = { isStopped },
                    onCompleted = { transfer ->
                        val total = synchronized(finishedNames) {
                            finishedNames += transfer.displayName
                            finishedNames.size
                        }
                        val verb = when (transfer.type) {
                            TransferType.UPLOAD, TransferType.BACKUP ->
                                "Upload done"
                            TransferType.DOWNLOAD, TransferType.RESTORE,
                            TransferType.ARCHIVE_DOWNLOAD -> "Download done"
                        }
                        // vc275: batch done/total from the same
                        // totals the live notification renders.
                        val totals = runCatching {
                            transferDao.observeUnfinishedTotals().first()
                        }.getOrNull()
                        val sessionCounts = totals?.let {
                            progressSession.update(it.toTotals())
                        }
                        val batchDone =
                            sessionCounts?.overall?.done ?: total
                        val batchTotal =
                            sessionCounts?.overall?.total ?: total
                        appNotifications.notifyTransferFinished(
                            title = if (batchTotal <= 1) verb
                                else "$verb · $batchDone of $batchTotal",
                            message = "${transfer.displayName} · " +
                                formatBytes(transfer.sizeBytes) +
                                if (batchTotal > 1) {
                                    " · $batchDone of $batchTotal done"
                                } else {
                                    ""
                                }
                        )
                    },
                    onTerminalFailure = { transfer ->
                        if (settingsRepository.preferences.first().failureNotifications) {
                            appNotifications.notifyFailure(
                                title = applicationContext.getString(
                                    when (transfer.type) {
                                        TransferType.UPLOAD,
                                        TransferType.BACKUP -> R.string.notification_upload_failed

                                        TransferType.DOWNLOAD,
                                        TransferType.RESTORE,
                                        TransferType.ARCHIVE_DOWNLOAD -> R.string.notification_download_failed
                                    }
                                ),
                                message = transfer.displayName
                            )
                        }
                    }
                ).also { progress.cancel() }
            }
            return when (result) {
                // vc259: a drain that ends while runnable rows remain
                // (slot exit races, hold flips) must not strand the
                // queue at 0 active — ask WorkManager to run again.
                TransferDrainResult.COMPLETED ->
                    if (drainer.hasRunnableWork()) Result.retry() else Result.success()
                TransferDrainResult.INTERRUPTED -> Result.retry()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // WorkManager cancellation (REPLACE / stop) is not a failure.
            throw cancelled
        } catch (error: Exception) {
            // vc189 Note 17 §5.1.3: an exception escaping doWork() used to be
            // recorded by WorkManager as an unretried failure, silently
            // killing the queue until the next manual kick. Log it and ask
            // WorkManager for a bounded, backed-off retry instead.
            SafeLog.e(TAG, "Transfer queue worker failed; scheduling retry", error)
            return Result.retry()
        } finally {
            SafeLog.d(TAG, "Transfer queue worker ending (stopped=$isStopped)")
            clearBannerIfQueueEmpty()
        }
    }

    /**
     * The banner is this worker's foreground notification and nothing else ever
     * removes it. When a run ends with an empty active set — drained normally,
     * cancelled down to empty, or failed on the way out — the banner ends with the
     * run instead of freezing at its last frame. A non-empty set means work is
     * still queued (e.g. this run is retrying), and the next run re-posts it.
     */
    private suspend fun clearBannerIfQueueEmpty() {
        val activeEmpty = withContext(NonCancellable) {
            runCatching { transferDao.observeActive(1).first().isEmpty() }
                .getOrDefault(false)
        }
        if (activeEmpty) {
            appNotifications.cancelTransfers()
            SafeLog.d(TAG, "Transfer queue empty at worker end; transfers banner cleared")
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(
        appNotifications.transferProgressNotification(
            title = applicationContext.getString(
                R.string.notification_transfers_active
            ),
            text = "",
            bigText = "",
            subText = "",
            percent = 0,
            resumeAction = false
        )
    )

    /**
     * vc273 (finding 19): LocalSend-shape live notification —
     * percent, done/total size, time left, live speed — from
     * the same DB aggregate the island and Transfers screen
     * read, so every surface agrees. Updates are throttled to
     * one post per second and skipped entirely when nothing
     * visible changed: no busy polling, no ghost digits, no
     * battery burn from reposting on every progress write.
     * Speed is measured from byte deltas over the sample
     * window, never carried forward while bytes are still.
     */
    private suspend fun showProgress() {
        // vc275 (Notes 4+11+12): render the ONE truth snapshot
        // (TransferTruthEngine.shared) row and island render; no
        // private meter, no private percent latch. A 500 ms tick
        // drives decay/finishing posts even when the DB is quiet,
        // so the notification can never freeze claiming a speed.
        var lastPosted: TransferNotificationContent? = null
        var lastPostAt = 0L
        var lastActionState: String? = null
        val tick = kotlinx.coroutines.flow.flow {
            while (true) {
                emit(System.currentTimeMillis())
                delay(500L.milliseconds)
            }
        }
        kotlinx.coroutines.flow.combine(
            transferDao.observeActive(PROGRESS_ROW_LIMIT),
            transferDao.observeUnfinishedTotals(),
            tick
        ) { active, totals, now -> Triple(active, totals, now) }
            .conflate()
            .collect { (active, totals, now) ->
                val running = active.filter {
                    it.state == TransferState.RUNNING
                }
                if (active.isEmpty() && totals.pausedCount == 0) {
                    // Guardian fix: observe idle so the percent
                    // latch resets; early return alone left a
                    // stale 100% for the next batch.
                    TransferTruthEngine.shared.update(
                        rows = emptyList(),
                        doneCount = 0,
                        leftCount = 0,
                        nowMillis = now
                    )
                    return@collect
                }
                // vc276: counts from the shared session (same
                // owner as Transfers/island, pending imports
                // included); percent denominator from DB totals
                // (paused included) + pending bytes. The active
                // row list (no paused) feeds per-file truth only.
                val counts = progressSession.update(totals.toTotals())
                val doneCount = counts.overall.done
                val leftCount = counts.overall.left
                val snapshot = TransferTruthEngine.shared.update(
                    rows = active.map { it.toDomain() },
                    doneCount = doneCount,
                    leftCount = leftCount,
                    nowMillis = now,
                    batchCompletedBytes =
                        totals.uploadingBatchCompletedBytes +
                            totals.downloadingBatchCompletedBytes,
                    aggregateDoneBytes =
                        totals.uploadingTransferredBytes +
                            totals.downloadingTransferredBytes +
                            totals.uploadingBatchCompletedBytes +
                            totals.downloadingBatchCompletedBytes,
                    aggregateTotalBytes =
                        totals.uploadingTotalBytes +
                            totals.downloadingTotalBytes +
                            totals.uploadingBatchCompletedBytes +
                            totals.downloadingBatchCompletedBytes,
                    pendingBytes = counts.pendingBytes,
                    pendingCount = counts.pendingCount
                )
                val waitingReason = when {
                    snapshot.anyStalled -> "no movement right now"
                    else -> when (snapshot.waitingStage) {
                    TransferStage.CONNECTING ->
                        "Telegram is reconnecting"
                    TransferStage.FLOOD_WAIT ->
                        "Telegram asked us to wait"
                    TransferStage.WAITING_TELEGRAM ->
                        "waiting for Telegram"
                    TransferStage.PREPARING ->
                        "preparing this file on the phone"
                    TransferStage.WAITING_SLOT ->
                        "waiting for a free upload slot"
                    TransferStage.ENABLING_FAST_UPLOAD ->
                        "setting up fast upload second login"
                    else -> null
                    }
                }
                // vc284: notification carries the Fast/Normal
                // marker of the running upload.
                val routeLabel = active.firstOrNull {
                    it.state == TransferState.RUNNING &&
                        it.uploadRoute != null
                }?.uploadRoute
                    ?.takeIf { it != FastUploadProof.ROUTE_ENABLING }
                    ?.let { FastUploadProof.routeLabel(it) }
                val waitingWithRoute = waitingReason
                val content = transferNotificationContent(
                    uploading = active.any { it.type.isUpload },
                    downloading = active.any { !it.type.isUpload },
                    currentName = snapshot.currentName,
                    doneBytes = snapshot.doneBytes,
                    totalBytes = snapshot.totalBytes,
                    speedBytesPerSecond =
                        snapshot.aggregateSpeedBytesPerSecond,
                    runningCount = snapshot.runningCount,
                    queuedCount = snapshot.queuedCount,
                    doneCount = doneCount,
                    totalCount = doneCount + leftCount,
                    finishing = snapshot.anyFinishing,
                    waitingReason = waitingWithRoute,
                    routeLabel = routeLabel,
                    stalled = snapshot.anyStalled,
                    percentOverride = snapshot.aggregatePercent,
                    etaSeconds = snapshot.aggregateEtaSeconds
                )
                val actionState = when {
                    totals.pausedCount > 0 && running.isEmpty() ->
                        "resume"
                    else -> "pause"
                }
                val changed = content != lastPosted ||
                    actionState != lastActionState
                if (changed && now - lastPostAt >= PROGRESS_INTERVAL_MS) {
                    lastPosted = content
                    lastActionState = actionState
                    lastPostAt = now
                    val notification =
                        appNotifications.transferProgressNotification(
                            title = content.title,
                            text = content.text,
                            bigText = content.bigText,
                            subText = content.subText,
                            percent = content.percent,
                            resumeAction = actionState == "resume"
                        )
                    runCatching {
                        setForeground(foregroundInfo(notification))
                    }
                }
            }
    }

    private fun foregroundInfo(notification: Notification): ForegroundInfo {
        val id = AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    private fun com.drdisagree.teledrive.data.local.dao
        .UnfinishedTransferTotals.toTotals(): TransferTotals =
        TransferTotals(
            uploadingTransferredBytes = uploadingTransferredBytes,
            uploadingTotalBytes = uploadingTotalBytes,
            downloadingTransferredBytes = downloadingTransferredBytes,
            downloadingTotalBytes = downloadingTotalBytes,
            uploadingUnfinishedCount = uploadingUnfinishedCount,
            downloadingUnfinishedCount = downloadingUnfinishedCount,
            uploadingCompletedCount = uploadingCompletedCount,
            downloadingCompletedCount = downloadingCompletedCount,
            uploadingBatchCompletedCount = uploadingBatchCompletedCount,
            downloadingBatchCompletedCount =
                downloadingBatchCompletedCount,
            uploadingBatchCompletedBytes = uploadingBatchCompletedBytes,
            downloadingBatchCompletedBytes =
                downloadingBatchCompletedBytes,
            runningUploadingCount = runningUploadingCount,
            runningDownloadingCount = runningDownloadingCount,
            preparingCount = preparingCount,
            queuedCount = queuedCount,
            pausedCount = pausedCount,
            failedCount = failedCount,
            completedCount = completedCount
        )

    private val TransferType.isUpload: Boolean
        get() = this == TransferType.UPLOAD || this == TransferType.BACKUP

    companion object {
        const val UNIQUE_NAME = "transfer_queue"
        private const val TAG = "TransferQueueWorker"
        private const val QUEUE_REQUEST_CODE = 3
        private const val PROGRESS_ROW_LIMIT = 1000
        private const val PROGRESS_INTERVAL_MS = 1_000L
    }
}
