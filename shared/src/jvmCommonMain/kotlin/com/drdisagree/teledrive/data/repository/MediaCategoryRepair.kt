package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.media.MediaClassification
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.dao.FileDao
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * vc190 Note 3 heal pass for rows that were already stored wrong.
 *
 * Ingest now probes the container before stamping a category (backup
 * registration, local import, sync with a local copy), but rows indexed
 * before that fix keep `category = AUDIO` / `mimeType = audio/mp4` for an
 * MP4 that carries a video track — the reels sitting in the Audio tab.
 * This pass re-probes exactly those rows: stored AUDIO, local copy still
 * on disk. A probed video track flips the row to VIDEO / video/mp4 via
 * [MediaClassification]; anything else is left bit-identical.
 *
 * Safety and bounds:
 * - Only rows WITH a local copy are candidates. A sync-only row (no local
 *   copy, no container to open) is unprovable and is left alone; it is
 *   corrected later by the sync/backup probe the moment a local copy
 *   exists. Nothing is ever flipped on a guess.
 * - At most [BATCH_LIMIT] rows per run, newest first. Flipped rows leave
 *   the AUDIO set, so the pass is idempotent and the backlog drains over
 *   successive app starts instead of blocking one start on a full scan.
 * - Runs on the IO dispatcher from the app-start maintenance block (next
 *   to FolderOwnershipRepair), never on a UI path; failures are logged
 *   and swallowed so a bad file cannot break startup.
 */
class MediaCategoryRepair(
    private val fileDao: FileDao,
    private val mediaMetadataExtractor: MediaMetadataExtractor
) {

    suspend fun repairMisclassifiedAudio(): Int = withContext(Dispatchers.IO) {
        runCatching { repair() }
            .onFailure { SafeLog.w(TAG, "Audio/video category repair failed", it) }
            .getOrDefault(0)
    }

    private suspend fun repair(): Int {
        var flipped = 0
        for (row in fileDao.audioRowsWithLocalCopy(BATCH_LIMIT)) {
            val localFile = row.localPath?.let { File(it) }?.takeIf { it.isFile } ?: continue
            val media = runCatching {
                mediaMetadataExtractor.extract(localFile, row.mimeType)
            }.getOrNull() ?: continue
            val (mime, category) = MediaClassification.correct(row.mimeType, media.hasVideoTrack)
            if (mime == row.mimeType && category == row.category) continue
            fileDao.upsert(
                row.copy(
                    mimeType = mime,
                    category = category,
                    width = row.width ?: media.width,
                    height = row.height ?: media.height,
                    durationMs = row.durationMs ?: media.durationMs
                )
            )
            flipped++
        }
        if (flipped > 0) {
            SafeLog.d(TAG, "Reclassified $flipped audio-stamped files as video (video track probed)")
        }
        return flipped
    }

    private companion object {
        const val TAG = "MediaCategoryRepair"
        const val BATCH_LIMIT = 500
    }
}
