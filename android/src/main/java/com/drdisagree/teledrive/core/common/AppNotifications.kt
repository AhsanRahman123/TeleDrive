package com.drdisagree.teledrive.core.common

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobStatus
import com.drdisagree.teledrive.presentation.MainActivity
import com.drdisagree.teledrive.core.update.UpdateSkipReceiver

class AppNotifications(
    private val context: Context
) {

    @SuppressLint("MissingPermission")
    fun notifyFailure(title: String, message: String) {
        if (!hasPermission()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_FAILURES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(sanitizeNotificationText(message))
            .setContentIntent(screenIntent(DESTINATION_TRANSFERS, REQUEST_FAILURE))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP_FAILURES)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_FAILURE, notification)
        }
    }

    /**
     * vc270: transfer-finished like Windows — says what finished,
     * tap opens Transfers. Grouped into ONE updating notification
     * (same id + group + only-alert-once), so a 168-file batch is
     * one quiet entry, never 168 pings. No permission = silent.
     */
    @SuppressLint("MissingPermission")
    fun notifyTransferFinished(title: String, message: String) {
        if (!hasPermission()) return
        createChannels()
        val notification = NotificationCompat.Builder(context, CHANNEL_TRANSFERS_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(sanitizeNotificationText(message))
            .setStyle(NotificationCompat.BigTextStyle().bigText(sanitizeNotificationText(message)))
            .setContentIntent(screenIntent(DESTINATION_TRANSFERS, REQUEST_FINISHED))
            .setAutoCancel(true)
            .setGroup(GROUP_TRANSFERS_FINISHED)
            .setOnlyAlertOnce(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(NOTIFICATION_ID_TRANSFER_FINISHED, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyBackupResult(title: String, message: String) {
        if (!hasPermission()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_BACKUP)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(sanitizeNotificationText(message))
            .setContentIntent(screenIntent(DESTINATION_TRANSFERS, REQUEST_BACKUP))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP_BACKUP)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_BACKUP, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyUpdate(title: String, message: String, version: String) {
        if (!hasPermission()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(sanitizeNotificationText(message))
            .setContentIntent(screenIntent(DESTINATION_UPDATE, REQUEST_UPDATE))
            .addAction(
                0,
                context.getString(R.string.notification_update_skip),
                skipIntent(version)
            )
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP_UPDATES)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, notification)
        }
    }

    private fun skipIntent(version: String): PendingIntent {
        val intent = Intent(context, UpdateSkipReceiver::class.java)
            .putExtra(EXTRA_VERSION, version)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_SKIP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun screenIntent(destination: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_DESTINATION
            putExtra(EXTRA_DESTINATION, destination)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED

    /**
     * vc210 (Note 20): the archive-thumbnail generation banner — an ongoing
     * progress notification on its own channel, following the transfers
     * banner's pattern (small icon, only-alert-once, tap opens the place
     * the work is happening). It names the CURRENT file and its size, so
     * the cost of the running generation can be judged at a glance, and
     * carries Pause / Resume / Cancel actions routed to
     * ArchiveThumbnailActionReceiver. Tapping opens the archive's own
     * preview screen through the existing preview:<fileId> destination —
     * the same seam the mini-player uses — so other generation contexts
     * can plug in by posting their own destination the same way.
     * Generation itself lives in the app-singleton thumbnail store's
     * scope (it runs while the app is open, independent of any screen),
     * so this is a plain ongoing notification, not a foreground service:
     * the transfers FGS exists because WorkManager must survive process
     * death, which thumbnail generation deliberately does not promise —
     * vc209's persisted cache/failures are its resume mechanism.
     */
    @SuppressLint("MissingPermission")
    fun notifyThumbnailGeneration(
        archiveId: String,
        done: Int,
        total: Int,
        status: ArchiveThumbJobStatus,
        currentEntryName: String,
        currentEntrySizeBytes: Long,
        failed: Int = 0,
        skipped: Int = 0,
        left: Int = (total - done - failed - skipped).coerceAtLeast(0),
        pausing: Boolean = false,
        currentWillFinish: Boolean = false,
        wireBytesPulled: Long = 0L,
        rateBytesPerSecond: Long = 0L
    ) {
        if (!hasPermission()) return
        // vc240: terminal-but-honest states post once, non-ongoing,
        // instead of the banner vanishing as if finished.
        val terminal = status == ArchiveThumbJobStatus.INCOMPLETE ||
            (status == ArchiveThumbJobStatus.CANCELLED && currentWillFinish)
        val title = when {
            pausing ->
                context.getString(R.string.notification_thumbnails_pausing, done, total)
            status == ArchiveThumbJobStatus.PAUSED ->
                context.getString(R.string.notification_thumbnails_paused, done, total)
            status == ArchiveThumbJobStatus.QUEUED ->
                context.getString(R.string.notification_thumbnails_queued, done, total)
            status == ArchiveThumbJobStatus.STALLED ->
                context.getString(R.string.notification_thumbnails_stalled, done, total)
            status == ArchiveThumbJobStatus.INCOMPLETE ->
                context.getString(R.string.notification_thumbnails_incomplete, done, total)
            status == ArchiveThumbJobStatus.CANCELLED ->
                context.getString(
                    R.string.notification_thumbnails_cancelled_finish, done, total
                )
            else -> context.getString(R.string.notification_thumbnails_title, done, total)
        }
        val settled = done + failed + skipped
        val builder = NotificationCompat.Builder(context, CHANNEL_THUMBNAILS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setOngoing(!terminal)
            .setAutoCancel(terminal)
            .setOnlyAlertOnce(true)
            .setProgress(total.coerceAtLeast(1), settled, false)
            .setContentIntent(
                screenIntent(NotificationDestinations.preview(archiveId), REQUEST_THUMBNAILS)
            )
        // vc240: the same funnel counts + measured wire/rate as the header.
        val detail = buildString {
            if (currentEntryName.isNotBlank()) {
                append(
                    context.getString(
                        R.string.notification_thumbnails_current,
                        currentEntryName,
                        formatBytes(currentEntrySizeBytes)
                    )
                )
            }
            if (failed > 0 || skipped > 0 || left > 0) {
                if (isNotEmpty()) append(" • ")
                append(
                    context.getString(
                        R.string.notification_thumbnails_counts, failed, skipped, left
                    )
                )
            }
            if (wireBytesPulled > 0L) {
                if (isNotEmpty()) append(" • ")
                append(
                    context.getString(
                        R.string.notification_thumbnails_pulled,
                        formatBytes(wireBytesPulled),
                        formatBytes(rateBytesPerSecond)
                    )
                )
            }
        }
        if (detail.isNotBlank()) {
            builder.setContentText(detail)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(detail))
        }
        if (!terminal) {
            val resumable = pausing || status == ArchiveThumbJobStatus.PAUSED ||
                status == ArchiveThumbJobStatus.STALLED
            if (resumable) {
                builder.addAction(
                    0,
                    context.getString(R.string.notification_thumbnails_resume),
                    thumbnailActionIntent(
                        ACTION_THUMBNAIL_RESUME, archiveId, REQUEST_THUMBNAIL_RESUME
                    )
                )
            } else {
                builder.addAction(
                    0,
                    context.getString(R.string.notification_thumbnails_pause),
                    thumbnailActionIntent(
                        ACTION_THUMBNAIL_PAUSE, archiveId, REQUEST_THUMBNAIL_PAUSE
                    )
                )
            }
            builder.addAction(
                0,
                context.getString(R.string.notification_thumbnails_cancel),
                thumbnailActionIntent(
                    ACTION_THUMBNAIL_CANCEL, archiveId, REQUEST_THUMBNAIL_CANCEL
                )
            )
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_THUMBNAILS, builder.build())
        }
    }

    /** Removes the thumbnail-generation banner (the run settled or was cancelled). */
    fun cancelThumbnails() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_THUMBNAILS)
        }
    }

    private fun thumbnailActionIntent(
        action: String,
        archiveId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, com.drdisagree.teledrive.core.media.ArchiveThumbnailActionReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_ARCHIVE_ID, archiveId)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit += 1
        }
        return if (unit < 0) {
            "$bytes B"
        } else {
            String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
        }
    }

    /**
     * Removes the publish worker's foreground banner. That banner is posted only by
     * PublishOutboxWorker and nothing else in the app ever removes it, so the worker
     * clears it on every exit — a run that ended without draining (or a process that
     * died mid-run) must not leave it frozen on screen.
     */
    fun cancelPublish() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_PUBLISH)
        }
    }

    /**
     * Removes the transfers worker's foreground banner. Same reasoning as
     * [cancelPublish]: that banner is posted only by TransferQueueWorker and nothing
     * else in the app ever removes it, so the worker clears it on every exit that
     * leaves the queue empty — otherwise it stays frozen at its last frame
     * ("Uploading 1 of 3 files • 0%") after the work is gone.
     */
    fun cancelTransfers() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_TRANSFER_QUEUE)
        }
    }

    /** vc275 (Note 12): Pause/Resume/Cancel actions for the live
     * transfer notification (LocalSend parity). */
    /**
     * vc275 (Notes 4+11+12): the one live transfer notification
     * shape — title carries percent/speed/ETA, BigText carries
     * file and counts, Pause/Resume + Cancel actions. Built
     * here so the worker and the instrumented proof post the
     * identical notification.
     */
    fun transferProgressNotification(
        title: String,
        text: String,
        bigText: String,
        subText: String,
        percent: Int,
        resumeAction: Boolean
    ): android.app.Notification {
        val builder = NotificationCompat.Builder(
            context, CHANNEL_TRANSFERS_LIVE
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(
                screenIntent(DESTINATION_TRANSFERS, 3)
            )
            .setForegroundServiceBehavior(
                NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
            )
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(bigText)
            )
            .setProgress(100, percent, false)
        if (subText.isNotEmpty()) builder.setSubText(subText)
        if (resumeAction) {
            builder.addAction(
                0, "Resume",
                transferActionIntent(
                    ACTION_TRANSFER_RESUME_ALL, REQUEST_TRANSFER_RESUME
                )
            )
        } else {
            builder.addAction(
                0, "Pause all",
                transferActionIntent(
                    ACTION_TRANSFER_PAUSE_ALL, REQUEST_TRANSFER_PAUSE
                )
            )
        }
        builder.addAction(
            0, "Cancel all",
            transferActionIntent(
                ACTION_TRANSFER_CANCEL_ALL, REQUEST_TRANSFER_CANCEL
            )
        )
        return builder.build()
    }

    fun transferActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(
            context,
            com.drdisagree.teledrive.core.transfer
                .TransferActionReceiver::class.java
        ).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Guardian fix: publish progress posts on the LIVE
     * transfers channel. It used the legacy "transfers"
     * channel this class deletes during migration, so the
     * publish banner was dropped/invisible.
     */
    fun publishNotification(
        title: String,
        text: String,
        subText: String?,
        progressMax: Int,
        progress: Int,
        indeterminate: Boolean
    ): android.app.Notification =
        NotificationCompat.Builder(context, CHANNEL_TRANSFERS_LIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(subText)
            .setProgress(progressMax, progress, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(
                screenIntent(DESTINATION_FILES, REQUEST_PUBLISH)
            )
            .setForegroundServiceBehavior(
                NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
            )
            .build()

    fun createChannels() {
        val manager = NotificationManagerCompat.from(context)
        // vc275 (Note 12): importance cannot be raised on the old
        // LOW channel (it filed the live notification under
        // SILENT/minimised: "Uploading 2% · 2%"), so live and done
        // move to DEFAULT channels with the same visible name;
        // the builder stays silent + only-alert-once so updates
        // never ping. The old channel is deleted after migration.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TRANSFERS_LIVE,
                context.getString(R.string.notification_channel_transfers),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_transfers_desc)
                setSound(null, null)
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TRANSFERS_DONE,
                context.getString(R.string.notification_channel_transfers),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_transfers_desc)
            }
        )
        manager.deleteNotificationChannel(CHANNEL_TRANSFERS_LEGACY)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BACKUP,
                context.getString(R.string.notification_channel_backup),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.notification_channel_backup_desc) }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_UPDATES,
                context.getString(R.string.notification_channel_updates),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.notification_channel_updates_desc) }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_THUMBNAILS,
                context.getString(R.string.notification_channel_thumbnails),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.notification_channel_thumbnails_desc) }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_FAILURES,
                context.getString(R.string.notification_channel_failures),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = context.getString(R.string.notification_channel_failures_desc) }
        )
    }

    companion object {
        const val ACTION_OPEN_DESTINATION = "com.drdisagree.teledrive.OPEN"
        const val EXTRA_DESTINATION = "destination"
        const val EXTRA_VERSION = "version"
        const val DESTINATION_TRANSFERS = NotificationDestinations.TRANSFERS
        const val DESTINATION_FILES = NotificationDestinations.FILES
        const val DESTINATION_NOTE = NotificationDestinations.NOTE
        const val DESTINATION_UPDATE = NotificationDestinations.UPDATE
        private const val REQUEST_FAILURE = 1
        private const val REQUEST_BACKUP = 2
        private const val REQUEST_QUEUE = 3
        private const val REQUEST_UPDATE = 4
        private const val REQUEST_SKIP = 5
        private const val REQUEST_PUBLISH = 6
        // Deleted after migration; nothing may post on it.
        const val CHANNEL_TRANSFERS_LEGACY = "transfers"
        const val CHANNEL_TRANSFERS_LIVE = "transfers_live"
        const val CHANNEL_TRANSFERS_DONE = "transfers_done"
        const val ACTION_TRANSFER_PAUSE_ALL =
            "com.drdisagree.teledrive.TRANSFERS_PAUSE_ALL"
        const val ACTION_TRANSFER_RESUME_ALL =
            "com.drdisagree.teledrive.TRANSFERS_RESUME_ALL"
        const val ACTION_TRANSFER_CANCEL_ALL =
            "com.drdisagree.teledrive.TRANSFERS_CANCEL_ALL"
        const val REQUEST_TRANSFER_PAUSE = 21
        const val REQUEST_TRANSFER_RESUME = 22
        const val REQUEST_TRANSFER_CANCEL = 23
        const val CHANNEL_BACKUP = "backup"
        const val CHANNEL_FAILURES = "failures"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_THUMBNAILS = "thumbnails"
        const val NOTIFICATION_ID_TRANSFER_QUEUE = 1001
        const val NOTIFICATION_ID_BACKUP = 1002
        const val NOTIFICATION_ID_FAILURE = 1003
        const val NOTIFICATION_ID_UPDATE = 1004
        const val NOTIFICATION_ID_PUBLISH = 1005
        const val NOTIFICATION_ID_THUMBNAILS = 1006
        const val NOTIFICATION_ID_TRANSFER_FINISHED = 1007
        private const val GROUP_TRANSFERS_FINISHED = "transfers-finished"
        // vc279 Note 77: every kind groups into one entry and
        // alerts once; repeats update in place, never ping again.
        private const val GROUP_FAILURES = "failures"
        private const val GROUP_BACKUP = "backup"
        private const val GROUP_UPDATES = "updates"
        private const val REQUEST_FINISHED = 10
        const val EXTRA_ARCHIVE_ID = "archive_id"
        const val ACTION_THUMBNAIL_PAUSE = "com.drdisagree.teledrive.THUMBNAILS_PAUSE"
        const val ACTION_THUMBNAIL_RESUME = "com.drdisagree.teledrive.THUMBNAILS_RESUME"
        const val ACTION_THUMBNAIL_CANCEL = "com.drdisagree.teledrive.THUMBNAILS_CANCEL"
        private const val REQUEST_THUMBNAILS = 6
        private const val REQUEST_THUMBNAIL_PAUSE = 7
        private const val REQUEST_THUMBNAIL_RESUME = 8
        private const val REQUEST_THUMBNAIL_CANCEL = 9
    }
}

/** vc272: raw td1 manifest JSON never reaches a notification body. */
internal fun sanitizeNotificationText(text: String): String =
    if (text.trimStart().startsWith("td1:") || text.trimStart().startsWith("tde1:")) "TeleDrive update" else text
