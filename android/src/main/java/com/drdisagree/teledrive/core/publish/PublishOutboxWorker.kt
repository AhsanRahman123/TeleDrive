package com.drdisagree.teledrive.core.publish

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
import kotlinx.coroutines.CancellationException

class PublishOutboxWorker(
    appContext: Context,
    params: WorkerParameters,
    private val drainer: PublishOutboxDrainer,
    private val appNotifications: AppNotifications,
    private val telegramSession: TelegramSession,
    private val publishScheduler: PublishScheduler
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        try {
            if (!telegramSession.ensureReady()) return Result.retry()
            var channelsReady = false
            var lastPublished = 0
            var lastTotal = 0
            suspend fun show(info: ForegroundInfo) {
                if (!channelsReady) {
                    appNotifications.createChannels()
                    channelsReady = true
                }
                runCatching { setForeground(info) }
            }
            val outcome = drainer.drainOutcome(
                isStopped = { isStopped },
                onProgress = { published, total ->
                    lastPublished = published
                    lastTotal = total
                    // vc199: every active drain posts its real progress,
                    // even a single-file one — the notification is the
                    // user's truthful working/not-working window (report
                    // 76). The old FOREGROUND_MIN_FILES >= 10 gate hid
                    // exactly the drains that mattered most: one file
                    // syncing, or one file stuck. The finally block below
                    // still clears it the moment the run ends, and a drain
                    // whose only pending rows are parked ends as drained.
                    show(foregroundInfo(published, total))
                },
                onWaiting = { secondsLeft ->
                    show(foregroundInfo(lastPublished, lastTotal, secondsLeft))
                }
            )
            // vc189 Note 1 fix 7: a progress-making run re-kicks immediately
            // (fresh request, no exponential backoff) so a bulk queue drains
            // continuously; backoff is reserved for zero-progress runs.
            return when {
                outcome.drained -> Result.success()
                outcome.madeProgress -> {
                    publishScheduler.kick()
                    Result.success()
                }
                else -> Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // vc190 Note 9 fix 4: an exception escaping the drainer used to
            // propagate out of doWork() and be recorded by WorkManager as a
            // silent FAILURE (no backoff retry). Log it under the publish tag
            // and return retry() so the queue is rescheduled instead.
            SafeLog.e(TAG, "Publish worker run failed; scheduling a retry", e)
            return Result.retry()
        } finally {
            // The banner this worker posts has no other owner and no other removal
            // path: whatever made this run end — drained, retrying, failed, or an
            // exception on the way out — the banner ends with the run.
            appNotifications.cancelPublish()
        }
    }

    private fun foregroundInfo(
        published: Int,
        total: Int,
        waitSeconds: Int? = null
    ): ForegroundInfo {
        val progressText = applicationContext.getString(
            R.string.notification_publish_progress,
            published,
            total
        )
        val text = waitSeconds?.let {
            applicationContext.getString(
                R.string.notification_publish_waiting,
                "%d:%02d".format(it / 60, it % 60)
            )
        } ?: progressText
        val notification = NotificationCompat.Builder(
            applicationContext,
            AppNotifications.CHANNEL_TRANSFERS
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.notification_publish_title))
            .setContentText(text)
            .setSubText(if (waitSeconds != null && total > 0) progressText else null)
            .setProgress(total, published, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                appNotifications.screenIntent(AppNotifications.DESTINATION_FILES, REQUEST_CODE)
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        val id = AppNotifications.NOTIFICATION_ID_PUBLISH
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    companion object {
        const val UNIQUE_NAME = "publish-outbox"
        private const val TAG = "PublishOutbox"
        private const val REQUEST_CODE = 6
    }
}
