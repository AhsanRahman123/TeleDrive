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
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.repository.SettingsRepository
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
    private val telegramSession: TelegramSession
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
                        appNotifications.notifyTransferFinished(
                            title = if (total == 1) verb
                                else "$total transfers done",
                            message = if (total == 1) {
                                "${transfer.displayName} · " +
                                    formatBytes(transfer.sizeBytes)
                            } else {
                                "$verb: ${transfer.displayName} · " +
                                    formatBytes(transfer.sizeBytes)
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
        baseNotification()
            .setContentTitle(applicationContext.getString(R.string.notification_transfers_active))
            .setProgress(0, 0, true)
            .build()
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
        var windowBytes = -1L
        var windowAt = 0L
        var speed = 0L
        var lastMoveAt = 0L
        var highWaterPercent = 0
        var lastPosted: TransferNotificationContent? = null
        kotlinx.coroutines.flow.combine(
            transferDao.observeActive(PROGRESS_ROW_LIMIT),
            transferDao.observeUnfinishedTotals()
        ) { active, totals -> active to totals }
            .conflate()
            .collect { (active, totals) ->
                val running = active.filter { it.state == TransferState.RUNNING }
                if (running.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    val doneBytes = totals.uploadingTransferredBytes +
                        totals.downloadingTransferredBytes +
                        totals.uploadingBatchCompletedBytes +
                        totals.downloadingBatchCompletedBytes
                    val totalBytes = totals.uploadingTotalBytes +
                        totals.downloadingTotalBytes +
                        totals.uploadingBatchCompletedBytes +
                        totals.downloadingBatchCompletedBytes
                    if (windowBytes < 0L || doneBytes < windowBytes) {
                        windowBytes = doneBytes
                        windowAt = now
                        lastMoveAt = now
                        speed = 0L
                    } else {
                        val dt = now - windowAt
                        if (doneBytes > windowBytes) lastMoveAt = now
                        if (dt >= PROGRESS_INTERVAL_MS) {
                            val moved = doneBytes - windowBytes
                            val sample = if (moved > 0L) {
                                moved * 1000L / dt
                            } else {
                                0L
                            }
                            speed = if (speed == 0L) {
                                sample
                            } else {
                                (speed + sample) / 2L
                            }
                            windowBytes = doneBytes
                            windowAt = now
                        }
                        if (now - lastMoveAt > SPEED_STALE_MS) speed = 0L
                    }
                    val doneCount = totals.uploadingBatchCompletedCount +
                        totals.downloadingBatchCompletedCount
                    val leftCount = totals.uploadingUnfinishedCount +
                        totals.downloadingUnfinishedCount
                    val content = transferNotificationContent(
                        uploading = active.any { it.type.isUpload },
                        downloading = active.any { !it.type.isUpload },
                        currentName = running.first().displayName,
                        doneBytes = doneBytes,
                        totalBytes = totalBytes,
                        speedBytesPerSecond = speed,
                        runningCount = running.size,
                        queuedCount = totals.queuedCount,
                        doneCount = doneCount,
                        totalCount = doneCount + leftCount
                    )
                    // Percent never walks backwards when a new
                    // batch grows the total mid-run.
                    if (content.percent > highWaterPercent) {
                        highWaterPercent = content.percent
                    }
                    val shown = content.copy(
                        percent = highWaterPercent,
                        title = content.title.replace(
                            "${content.percent}%", "$highWaterPercent%"
                        )
                    )
                    if (shown != lastPosted) {
                        lastPosted = shown
                        val notification = baseNotification()
                            .setContentTitle(shown.title)
                            .setContentText(shown.text)
                            .setStyle(
                                NotificationCompat.BigTextStyle()
                                    .bigText(shown.bigText)
                            )
                            .setSubText("${shown.percent}%")
                            .setProgress(100, shown.percent, false)
                            .build()
                        runCatching {
                            setForeground(foregroundInfo(notification))
                        }
                    }
                }
                delay(PROGRESS_INTERVAL_MS.milliseconds)
            }
    }

    private fun baseNotification(): NotificationCompat.Builder =
        NotificationCompat.Builder(applicationContext, AppNotifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                appNotifications.screenIntent(
                    AppNotifications.DESTINATION_TRANSFERS,
                    QUEUE_REQUEST_CODE
                )
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun foregroundInfo(notification: Notification): ForegroundInfo {
        val id = AppNotifications.NOTIFICATION_ID_TRANSFER_QUEUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    private val TransferType.isUpload: Boolean
        get() = this == TransferType.UPLOAD || this == TransferType.BACKUP

    companion object {
        const val UNIQUE_NAME = "transfer_queue"
        private const val TAG = "TransferQueueWorker"
        private const val QUEUE_REQUEST_CODE = 3
        private const val PROGRESS_ROW_LIMIT = 1000
        private const val PROGRESS_INTERVAL_MS = 1_000L
        private const val SPEED_STALE_MS = 2_500L
    }
}
