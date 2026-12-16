package com.drdisagree.teledrive.core.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobStatus
import com.drdisagree.teledrive.core.common.AppNotifications
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * vc210 (Note 20): posts the thumbnail-generation notification for the
 * store's per-archive snapshots. Wired as the store's
 * [ArchiveEntryThumbnailStore.generationListener] in MediaModule.
 *
 * One notification id serves the ACTIVE run (the store runs one archive
 * at a time; queued runs post when they start). Posts are throttled:
 * a snapshot is posted when the current file changes, the status
 * changes, or a second has passed since the last post — the store
 * publishes on every settled target, and a fast archive settles several
 * per second. A terminal snapshot (COMPLETED / CANCELLED) removes the
 * banner, following the transfers worker's rule that the banner ends
 * with the work instead of freezing at its last frame.
 */
class ArchiveThumbnailNotifier(
    private val appNotifications: AppNotifications
) {
    private var lastPostedKey: String? = null
    private var lastPostedAtMillis: Long = 0L

    fun onSnapshot(generation: ArchiveThumbnailGeneration) {
        when (generation.status) {
            ArchiveThumbJobStatus.COMPLETED -> {
                lastPostedKey = null
                appNotifications.cancelThumbnails()
                return
            }
            ArchiveThumbJobStatus.CANCELLED -> {
                // vc240: a cancelled run whose current file still
                // finishes posts that truth once; a plain cancel clears.
                if (!generation.currentWillFinish) {
                    lastPostedKey = null
                    appNotifications.cancelThumbnails()
                    return
                }
            }
            // Queued runs do not steal the active run's banner; their
            // queued-behind state lives in their archive's header.
            ArchiveThumbJobStatus.QUEUED -> return
            else -> Unit
        }
        val key = "${generation.archiveId}|${generation.status}|" +
            "${generation.currentEntryName}|${generation.settled}|" +
            "${generation.pausing}|${generation.currentWillFinish}"
        val now = System.currentTimeMillis()
        if (key == lastPostedKey && now - lastPostedAtMillis < MIN_POST_INTERVAL_MS) return
        lastPostedKey = key
        lastPostedAtMillis = now
        appNotifications.createChannels()
        appNotifications.notifyThumbnailGeneration(
            archiveId = generation.archiveId,
            done = generation.done,
            total = generation.total,
            status = generation.status,
            currentEntryName = generation.currentEntryName,
            currentEntrySizeBytes = generation.currentEntrySizeBytes,
            failed = generation.failed,
            skipped = generation.skipped,
            left = generation.left,
            pausing = generation.pausing,
            currentWillFinish = generation.currentWillFinish,
            wireBytesPulled = generation.wireBytesPulled,
            rateBytesPerSecond = generation.rateBytesPerSecond
        )
    }

    private companion object {
        const val MIN_POST_INTERVAL_MS: Long = 1_000L
    }
}

/**
 * vc210 (Note 20): the thumbnail notification's Pause / Resume / Cancel
 * actions, routed to the same store jobs the archive header buttons
 * drive. Mirrors UpdateSkipReceiver's KoinComponent shape.
 */
class ArchiveThumbnailActionReceiver : BroadcastReceiver(), KoinComponent {

    private val thumbnailStore: ArchiveEntryThumbnailStore by inject()
    private val appNotifications: AppNotifications by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val archiveId = intent.getStringExtra(AppNotifications.EXTRA_ARCHIVE_ID).orEmpty()
        if (archiveId.isBlank()) return
        when (intent.action) {
            AppNotifications.ACTION_THUMBNAIL_PAUSE -> thumbnailStore.pauseGeneration(archiveId)
            AppNotifications.ACTION_THUMBNAIL_RESUME -> thumbnailStore.resumeGeneration(archiveId)
            AppNotifications.ACTION_THUMBNAIL_CANCEL -> {
                thumbnailStore.cancelGeneration(archiveId)
                appNotifications.cancelThumbnails()
            }
        }
    }
}
