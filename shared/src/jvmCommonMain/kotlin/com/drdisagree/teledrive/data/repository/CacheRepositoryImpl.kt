package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.StorageInspector
import com.drdisagree.teledrive.core.files.allocatedBytes
import com.drdisagree.teledrive.core.media.ThumbnailMemoryCache
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailJobDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailPolicyDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.ThumbnailJobEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailPolicyEntity
import com.drdisagree.teledrive.domain.model.ThumbnailPolicy
import com.drdisagree.teledrive.domain.repository.ThumbnailEnqueueResult
import com.drdisagree.teledrive.domain.repository.ThumbnailFileUsage
import com.drdisagree.teledrive.domain.repository.ThumbnailFolderUsage
import com.drdisagree.teledrive.domain.repository.ThumbnailManagerSummary
import com.drdisagree.teledrive.domain.repository.ThumbnailTargetType
import com.drdisagree.teledrive.domain.repository.ThumbnailQueueItem
import com.drdisagree.teledrive.core.telegram.BackupChannelInfo
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailDao
import com.drdisagree.teledrive.data.local.entity.CacheEntryType
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.storageHeadline
import com.drdisagree.teledrive.domain.repository.CacheStats
import com.drdisagree.teledrive.domain.repository.CacheEntryUsage
import com.drdisagree.teledrive.domain.repository.CacheFolderUsage
import com.drdisagree.teledrive.domain.repository.CacheManagerSummary
import com.drdisagree.teledrive.domain.repository.CacheRemovalResult
import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.domain.repository.BackupLeaveResult
import com.drdisagree.teledrive.domain.repository.IndexCompactionResult
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import androidx.room.useWriterConnection
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class CacheRepositoryImpl(
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val cacheDao: CacheDao,
    private val thumbnailDao: ThumbnailDao,
    private val storageInspector: StorageInspector,
    private val thumbnailMemoryCache: ThumbnailMemoryCache,
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val thumbnailPolicyDao: ThumbnailPolicyDao,
    private val thumbnailJobDao: ThumbnailJobDao,
    private val thumbnailStore: ThumbnailStore,
    private val transferDao: TransferDao,
    private val database: TeleDriveDatabase,
    private val maintenanceScheduler: MaintenanceScheduler
) : CacheRepository {

    /**
     * vc240 item 9: staging/parts/assembly and TDLib's downloads are
     * the WORKING files of queued/running/paused transfers. Clearing
     * cache under them destroyed in-flight work with no warning.
     */
    private suspend fun hasUnfinishedTransfers(): Boolean =
        transferDao.unfinishedTransferCount() > 0

    private suspend fun unfinishedTransferCount(): Int =
        transferDao.unfinishedTransferCount()

    private val stats = MutableStateFlow(CacheStats(0, 0, 0, 0, 0))

    // vc244 fixer: snapshot ordering. The sequence is captured when
    // a snapshot STARTS; publishStats only accepts a snapshot newer
    // than every one already published, so a slow older scan can
    // never overwrite a newer scan's figures.
    private val snapshotSequence = java.util.concurrent.atomic.AtomicLong(0L)
    private val publishGate = SnapshotPublishGate()

    override fun observeStats(): Flow<CacheStats> = stats

    /**
     * vc188 Note 5: the ONE measured on-disk snapshot every cache number is
     * derived from. The DB supplies only the index (path → bucket / file /
     * folder); every byte figure is measured on disk in a single walk of the
     * explicit measured roots, so the Settings subtitle, the Cache Manager
     * headline and the folder rows can never disagree by construction.
     * Walking the roots can touch thousands of files, so it stays on IO.
     */
    private suspend fun measuredSnapshot(): CacheSnapshot {
        // Captured first, before any measuring: this is the order
        // snapshots publish in, however long each one takes.
        val sequence = snapshotSequence.incrementAndGet()
        val folderByFileId = fileDao.fileFolderRefs().associate { it.id to it.folderId }
        val indexed = buildList {
            thumbnailDao.allThumbnails().forEach { thumbnail ->
                add(
                    IndexedCacheFile(
                        path = thumbnail.path,
                        bucket = CacheBucket.THUMBNAIL,
                        fileId = thumbnail.fileId,
                        folderId = folderByFileId[thumbnail.fileId],
                        // vc244: orphaned = the drive index no longer
                        // knows this file; measured sub-rows read this.
                        fileKnown = thumbnail.fileId in folderByFileId
                    )
                )
            }
            cacheDao.allEntries().forEach { entry ->
                add(
                    IndexedCacheFile(
                        path = entry.path,
                        bucket = when (entry.type) {
                            CacheEntryType.PREVIEW -> CacheBucket.PREVIEW
                            CacheEntryType.STREAM -> CacheBucket.STREAM
                            CacheEntryType.TEMP -> CacheBucket.TEMP
                        },
                        fileId = entry.fileId,
                        folderId = entry.fileId?.let { folderByFileId[it] },
                        fileKnown = entry.fileId == null || entry.fileId in folderByFileId
                    )
                )
            }
        }
        return withContext(Dispatchers.IO) {
            buildCacheSnapshot(
                previewDir = previewDir(),
                thumbnailDir = thumbnailDir(),
                workingDirs = listOf(
                    stagingDir(),
                    partsDir(),
                    assemblyDir()
                ),
                tdlibFilesDir = tdlibFilesDir(),
                indexed = indexed,
                // vc189 (Note 34): in-zip thumbnails are part of the one
                // unified thumbnail system — measured in the Thumbnails
                // bucket, not as untracked working/temp bytes.
                archiveThumbnailDir = archiveThumbnailDir(),
                sequence = sequence
            )
        }
    }

    /**
     * vc244: the ONE stats writer. Every measured snapshot publishes
     * the full figures with its measuredAt/partial flags — the old
     * thumbnail-only partial writers left the other piles stale while
     * looking fresh, which is how "Currently" froze forever.
     */
    private fun publishStats(
        snapshot: CacheSnapshot,
        remainder: StorageRemainder? = null,
        platform: com.drdisagree.teledrive.domain.repository.PlatformStorageStats? = null
    ) {
        // A snapshot that started before one already published is
        // stale however fresh its measuredAt looks — drop it.
        if (!publishGate.tryPublish(snapshot.sequence)) return
        val previous = stats.value
        // vc263: when only the piles were re-measured (enforcement,
        // thumbnail clears), the remainder part of the last full
        // measure carries over so Settings keeps showing piles AND
        // total, never piles alone. A full measure replaces it.
        val otherCache = remainder?.breakdown
            ?.firstOrNull { it.kind == AppDataKind.OTHER_CACHE }?.bytes
            ?: previous.otherCacheBytes
        val codeCache = remainder?.breakdown
            ?.firstOrNull { it.kind == AppDataKind.CODE_CACHE }?.bytes
            ?: previous.codeCacheBytes
        val totalOnPhone = if (platform != null && remainder != null) {
            // vc278 Note 50: Settings and Free up space headline the
            // same Android-agreeing number.
            storageHeadline(
                platform, snapshot.totalBytes + remainder.totalBytes
            ).totalBytes
        } else if (remainder != null) {
            snapshot.totalBytes + remainder.totalBytes
        } else if (previous.measured && previous.totalOnPhoneBytes > 0L) {
            snapshot.totalBytes +
                (previous.totalOnPhoneBytes - previous.totalBytes).coerceAtLeast(0L)
        } else {
            0L
        }
        stats.value = CacheStats(
            thumbnailBytes = snapshot.thumbnailBytes,
            previewBytes = snapshot.previewBytes,
            streamBytes = snapshot.streamBytes,
            tempBytes = snapshot.tempBytes + snapshot.untrackedWorkingBytes,
            tdlibBytes = snapshot.untrackedTdlibBytes,
            measured = true,
            measuredAt = snapshot.measuredAt,
            // vc263: partial covers both walks.
            partial = snapshot.partial || (remainder?.partial ?: false),
            otherCacheBytes = otherCache,
            codeCacheBytes = codeCache,
            totalOnPhoneBytes = totalOnPhone
        )
    }

    /**
     * vc263: the remainder measured against THIS snapshot — its
     * measured paths AND inode identities excluded, directory bytes
     * classified by scope, skips counted. One helper so Settings
     * (refreshStats) and Free up space (summary) can never disagree.
     */
    private suspend fun measuredRemainder(snapshot: CacheSnapshot): StorageRemainder {
        val breakdownRoots = AppDataRoots(
            dataDir = storagePaths.dataDir,
            filesDir = storagePaths.filesDir,
            cacheDir = storagePaths.cacheDir,
            codeCacheDir = storagePaths.codeCacheDir,
            externalCacheDirs = storagePaths.externalCacheDirs,
            externalFilesDirs = storagePaths.externalFilesDirs,
            externalMediaDirs = storagePaths.externalMediaDirs
        )
        return withContext(Dispatchers.IO) {
            measureStorageRemainder(
                remainderRoots = listOf(storagePaths.dataDir) +
                    storagePaths.externalCacheDirs +
                    storagePaths.externalFilesDirs +
                    storagePaths.externalMediaDirs,
                appCodeFiles = storagePaths.appCodeFiles,
                alreadyMeasuredPaths = snapshot.files.map { it.path }.toSet(),
                alreadyMeasuredIdentities = snapshot.countedIdentities,
                directoryMeasure = ::allocatedBytes,
                classify = { canonicalPath ->
                    appDataKindForPath(canonicalPath, breakdownRoots)
                },
                classifyDirectory = { canonicalPath ->
                    appDataKindForDirectory(canonicalPath, breakdownRoots)
                }
            )
        }
    }

    /** vc263: Android cross-check log; plain statement past the gap threshold. */
    private fun logPlatformGap(
        snapshot: CacheSnapshot,
        remainder: StorageRemainder
    ): com.drdisagree.teledrive.domain.repository.PlatformStorageStats? {
        val platform = runCatching { storagePaths.platformStorageStats() }
            .getOrNull() ?: return null
        val appTotal = snapshot.totalBytes + remainder.totalBytes
        val gap = platformStorageGap(platform, appTotal)
        val rootsLog = (snapshot.rootStats + remainder.rootStats)
            .joinToString("; ") {
                "${it.rootPath}=${it.bytes}B/${it.entries}f" +
                    if (it.skippedNodes > 0) "/${it.skippedNodes}skipped" else ""
            }
        if (gap.significant) {
            SafeLog.w(
                TAG,
                "Storage gap vs Android: android=${platform.totalBytes} " +
                    "(app=${platform.appBytes} data=${platform.dataBytes} " +
                    "cache=${platform.cacheBytes}) measured=$appTotal " +
                    "gap=${gap.gapBytes} (compiled code + unreadable) roots=$rootsLog"
            )
        } else {
            SafeLog.d(
                TAG,
                "Storage vs Android: android=${platform.totalBytes} " +
                    "measured=$appTotal gap=${gap.gapBytes} roots=$rootsLog"
            )
        }
        return platform
    }

    override suspend fun refreshStats() {
        val snapshot = measuredSnapshot()
        // vc263: Settings shows piles AND total, so refresh measures
        // the remainder too — the piles figure alone beside
        // Android's total was the reported gap.
        val remainder = measuredRemainder(snapshot)
        val platform = logPlatformGap(snapshot, remainder)
        publishStats(snapshot, remainder, platform)
        SafeLog.d(
            TAG,
            "refreshStats at ${snapshot.measuredAt}: total=${snapshot.totalBytes} " +
                "onPhone=${snapshot.totalBytes + remainder.totalBytes} " +
                "thumbnails=${snapshot.thumbnailBytes} preview=${snapshot.previewBytes} " +
                "stream=${snapshot.streamBytes} temp=${snapshot.tempBytes} " +
                "untracked=${snapshot.untrackedBytes} " +
                "(tdlib=${snapshot.untrackedTdlibBytes} " +
                "logical=${snapshot.tdlibLogicalBytes}) " +
                "partial=${snapshot.partial || remainder.partial} " +
                "roots=" + (snapshot.rootStats + remainder.rootStats)
                    .joinToString("; ") {
                        "${it.rootPath}=${it.bytes}B/${it.entries}f" +
                            if (it.skippedNodes > 0) "/${it.skippedNodes}skipped" else ""
                    }
        )
        if (snapshot.partial || remainder.partial) {
            SafeLog.w(TAG, "refreshStats partial: unreadable nodes skipped, figures are a floor")
        }
    }

    /**
     * vc244: was a thumbnail-only partial write; the snapshot walk is
     * already paid for, so publish the full measured figures.
     */
    private suspend fun refreshThumbnailStats() {
        publishStats(measuredSnapshot())
    }

    override suspend fun clearThumbnails(): CacheRemovalResult {
        val beforeBytes = measuredSnapshot().thumbnailBytes
        withThumbnailQueueTemporarilyPaused {
            // Keep durable queue entries and generation policy rules. Only cache files are deleted.
            withContext(Dispatchers.IO) {
                thumbnailDir().deleteRecursively()
                // vc189 (Note 34): the unified thumbnail lifecycle — Free up
                // space → Thumbnails is the clear route for the WHOLE
                // system, in-zip thumbnails included. The archive store
                // revalidates its Ready states against the disk, so cleared
                // entries regenerate on the same terms (batch on open +
                // selection Generate) instead of pointing at nothing.
                archiveThumbnailDir().deleteRecursively()
            }
            thumbnailDao.deleteAll()
            thumbnailMemoryCache.clear()
            refreshThumbnailStats()
        }
        val afterBytes = measuredSnapshot().thumbnailBytes
        return CacheRemovalResult(
            removedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L),
            remainingBytes = afterBytes,
            skippedReason = if (afterBytes > 0L) {
                "Some thumbnails were recreated or kept in use."
            } else {
                null
            }
        )
    }

    override suspend fun clearLinkThumbnails() {
        for (thumbnail in thumbnailDao.textFileThumbnails()) {
            File(thumbnail.path).delete()
            thumbnailDao.delete(thumbnail.fileId)
            thumbnailMemoryCache.remove(thumbnail.fileId)
        }
        refreshThumbnailStats()
    }

    override suspend fun clearTemp(): CacheRemovalResult {
        val before = measuredSnapshot()
        val transfersActive = hasUnfinishedTransfers()
        clearType(CacheEntryType.TEMP)
        if (transfersActive) {
            SafeLog.w(TAG, "Clear temp: transfers unfinished; working dirs preserved")
        } else {
            withContext(Dispatchers.IO) {
                stagingDir().deleteRecursively()
                partsDir().deleteRecursively()
                assemblyDir().deleteRecursively()
            }
        }
        val after = measuredSnapshot()
        publishStats(after)
        val beforeBytes = before.tempBytes + before.untrackedWorkingBytes
        val afterBytes = after.tempBytes + after.untrackedWorkingBytes
        return CacheRemovalResult(
            removedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L),
            remainingBytes = afterBytes,
            skippedReason = if (transfersActive && afterBytes > 0L) {
                "Working files were kept while transfers are running."
            } else {
                null
            }
        )
    }

    override suspend fun clearAll(): CacheRemovalResult {
        // vc278 Note 50: clear EVERY clearable cache pile and report
        // measured freed/remaining. The old clear skipped other/code
        // cache entirely, preserved downloads silently while transfers
        // ran, and the UI announced "Cache cleared" regardless — a
        // fake clear while 4.8 GB stayed. Thumbnails and local copies
        // keep their own routes; they remain counted in remaining.
        val before = cacheManagerSummary()
        val transfersActive = hasUnfinishedTransfers()
        clearType(CacheEntryType.PREVIEW)
        clearType(CacheEntryType.STREAM)
        clearType(CacheEntryType.TEMP)
        if (!transfersActive) {
            withContext(Dispatchers.IO) {
                stagingDir().deleteRecursively()
                partsDir().deleteRecursively()
                assemblyDir().deleteRecursively()
            }
            runCatching { telegramClient.clearDownloadedFiles() }
                .onFailure { SafeLog.w(TAG, "Clearing Telegram's downloads failed", it) }
        } else {
            SafeLog.w(TAG, "Clear cache: transfers unfinished; Telegram downloads preserved")
        }
        clearAppDataCache(AppDataKind.OTHER_CACHE)
        clearAppDataCache(AppDataKind.CODE_CACHE)
        val after = cacheManagerSummary()
        val freed = (before.clearableCacheBytes - after.clearableCacheBytes)
            .coerceAtLeast(0L)
        SafeLog.d(
            TAG,
            "Clear cache: clearable ${before.clearableCacheBytes} -> " +
                "${after.clearableCacheBytes} (freed $freed, " +
                "transfersActive=$transfersActive)"
        )
        return CacheRemovalResult(
            removedBytes = freed,
            remainingBytes = after.clearableCacheBytes,
            skippedReason = if (transfersActive && after.clearableCacheBytes > 0L) {
                "Downloads and working files were kept while transfers " +
                    "are running; clear again when they finish. " +
                    "Thumbnails and local copies clear from their own rows."
            } else if (after.clearableCacheBytes > 0L) {
                "Thumbnails and local copies clear from their own rows."
            } else {
                null
            }
        )
    }

    /**
     * vc278 Note 50: confirmed upload copies auto-clear. Only copies
     * inside the app-owned local-copies root whose upload is confirmed
     * (BACKED_UP + remote ids), with no live transfer owning that exact
     * path and no Available Offline pin. The user's original in its
     * real place is never in this root and never touched.
     */
    private suspend fun autoClearConfirmedUploadCopies(): Pair<Int, Long> {
        val refs = runCatching { fileDao.backedUpLocalCopyRefs() }
            .getOrDefault(emptyList())
        if (refs.isEmpty()) return 0 to 0L
        val copiesRoot = runCatching {
            File(storagePaths.filesDir, "local-copies").canonicalPath
        }.getOrNull() ?: return 0 to 0L
        val livePaths = runCatching { transferDao.unfinishedLocalPaths() }
            .getOrDefault(emptyList())
            .map { runCatching { File(it).canonicalPath }.getOrElse { _ -> it } }
            .toSet()
        val keptOffline = refs.map { it.id }.chunked(JOB_BATCH_SIZE)
            .flatMap { batch ->
                runCatching { fileDao.keptOfflineIds(batch) }.getOrDefault(emptyList())
            }.toSet()
        val candidates = refs.mapNotNull { ref ->
            val canonical = runCatching { File(ref.localPath).canonicalPath }
                .getOrNull() ?: return@mapNotNull null
            if (!canonical.startsWith(copiesRoot + File.separator)) {
                return@mapNotNull null
            }
            LocalCopyCandidate(
                path = canonical,
                bytes = ref.sizeBytes,
                lastModified = 0L,
                confirmedUpload = true,
                liveTransfer = canonical in livePaths,
                keptOffline = ref.id in keptOffline
            ) to ref.id
        }
        val plan = planAutoClearUploadCopies(candidates.map { it.first })
            .map { it.path }.toSet()
        var removed = 0
        var freed = 0L
        for ((candidate, fileId) in candidates) {
            if (candidate.path !in plan) continue
            val file = File(candidate.path)
            if (!file.isFile) {
                fileDao.setLocalPath(fileId, null)
                continue
            }
            // Size gate: a copy changed since upload is not deleted
            // under the upload's authority.
            if (file.length() != candidate.bytes) continue
            val length = file.length()
            val deleted = withContext(Dispatchers.IO) { file.delete() || !file.exists() }
            if (deleted) {
                fileDao.setLocalPath(fileId, null)
                removed++
                freed += length
            }
        }
        if (removed > 0) {
            SafeLog.d(TAG, "Auto-cleared $removed confirmed upload copies, freed $freed")
        }
        return removed to freed
    }

    override suspend fun enforceLimit(maxBytes: Long) {
        enforceLimit(maxBytes, retryAttempt = 0)
    }

    override suspend fun enforceLimitUserInitiated(maxBytes: Long) {
        enforceLimitInternal(maxBytes, 0, userInitiated = true)
    }

    override suspend fun enforceLimit(maxBytes: Long, retryAttempt: Int) {
        enforceLimitInternal(maxBytes, retryAttempt, userInitiated = false)
    }

    private suspend fun enforceLimitInternal(
        maxBytes: Long, retryAttempt: Int, userInitiated: Boolean
    ) {
        // vc202 (report 79, note 9): the limit governs the WHOLE
        // non-thumbnail cache, Downloaded & streamed pile included,
        // via TDLib's own storage control when indexed eviction is not
        // enough. vc242: TTL + per-pile caps first (background
        // maintenance; recently-used entries are never evicted).
        // vc244: the run itself lives in CacheLimitEnforcer — guard
        // blocks are logged with the unfinished count, a retry is
        // scheduled when deferred/still-over, and before/after bytes
        // are re-measured against the limit. No clean transfer-drain
        // hook exists to hang this on, so the retry worker (existing
        // WorkManager route) is the mechanism.
        CacheLimitEnforcer(
            maintenance = { runCacheMaintenance() },
            snapshot = { measuredSnapshot() },
            indexedEntries = {
                withContext(Dispatchers.IO) {
                    // All indexed entries, least recently used first:
                    // the plan walks them in this order and stops at
                    // the limit. vc242: never evict a copy used in the
                    // last hour — a live session keeps its file.
                    val now = System.currentTimeMillis()
                    cacheDao.allEntries()
                        .sortedBy { it.lastAccessAt }
                        .filterNot { isRecentlyUsed(it.lastAccessAt, now) }
                        .map { CacheLimitEntry(path = it.path, sizeBytes = it.sizeBytes) }
                }
            },
            deleteIndexed = { victimPaths ->
                withContext(Dispatchers.IO) {
                    victimPaths.forEach { path -> File(path).delete() }
                }
                victimPaths.chunked(JOB_BATCH_SIZE).forEach { batch ->
                    cacheDao.deletePaths(batch)
                }
            },
            unfinishedTransfers = { unfinishedTransferCount() },
            enforceTelegramLimit = { bound -> telegramClient.enforceStorageLimit(bound) },
            scheduleRetry = { attempt -> maintenanceScheduler.scheduleCacheLimitRetry(attempt) },
            publish = { snapshot -> publishStats(snapshot) },
            telegramStatsBytes = { telegramClient.storageStatisticsBytes() }
        ).enforce(maxBytes, retryAttempt, userInitiated)
    }

    /**
     * vc242 background maintenance, run by the daily worker through
     * [enforceLimit]: every cache pile gets a TTL and/or a cap (see
     * CacheMaintenance.kt for the table). Transfer working dirs
     * (staging/parts/assembly) and upload thumbnails are preserved
     * while transfers are unfinished; recently-used entries survive.
     */
    private suspend fun runCacheMaintenance() {
        runCatching { autoClearConfirmedUploadCopies() }
            .onFailure { SafeLog.w(TAG, "Upload-copy auto-clear failed", it) }
        val now = System.currentTimeMillis()
        val transfersActive = hasUnfinishedTransfers()
        runCatching {
            val indexed = cacheDao.allEntries()
            val expired = indexed.filter { entry ->
                val ttl = if (entry.type == CacheEntryType.TEMP) {
                    TEMP_TTL_MS
                } else {
                    PREVIEW_STREAM_TTL_MS
                }
                entry.lastAccessAt < now - ttl
            }
            if (expired.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    expired.forEach { File(it.path).delete() }
                }
                expired.map { it.path }.chunked(JOB_BATCH_SIZE).forEach { batch ->
                    cacheDao.deletePaths(batch)
                }
            }
            val thumbs = thumbnailDao.allThumbnails().sortedBy { it.lastAccessAt }
            val thumbVictims = planCapEviction(
                entriesLruFirst = thumbs.map {
                    MaintenanceEntry(it.path, it.sizeBytes, it.lastAccessAt)
                },
                totalBytes = thumbs.sumOf { it.sizeBytes },
                capBytes = THUMBNAIL_CACHE_CAP_BYTES,
                protectedPaths = thumbs
                    .filter { isRecentlyUsed(it.lastAccessAt, now) }
                    .map { it.path }
                    .toSet()
            ).toSet()
            if (thumbVictims.isNotEmpty()) {
                val victims = thumbs.filter { it.path in thumbVictims }
                withContext(Dispatchers.IO) {
                    victims.forEach { File(it.path).delete() }
                }
                victims.forEach { victim ->
                    thumbnailDao.delete(victim.fileId)
                    thumbnailMemoryCache.remove(victim.fileId)
                }
            }
            withContext(Dispatchers.IO) {
                val archiveThumbs = dirFilesLruFirst(archiveThumbnailDir())
                planCapEviction(
                    entriesLruFirst = archiveThumbs,
                    totalBytes = archiveThumbs.sumOf { it.sizeBytes },
                    capBytes = ARCHIVE_THUMBNAIL_CACHE_CAP_BYTES,
                    protectedPaths = archiveThumbs
                        .filter { isRecentlyUsed(it.lastAccessAt, now) }
                        .map { it.path }
                        .toSet()
                ).forEach { File(it).delete() }
                // vc263 byte caps: local-archive-thumbs (full extracted
                // images, was count-only) and edited-preview (full-size
                // copies, was uncapped) each get 64 MB LRU. They are
                // excluded from the 32 MB other-cache pool below so the
                // caps are real, not shadowed.
                for ((dirName, cap) in listOf(
                    "local-archive-thumbs" to LOCAL_ARCHIVE_THUMB_CAP_BYTES,
                    "edited-preview" to EDITED_PREVIEW_CAP_BYTES
                )) {
                    val capped = dirFilesLruFirst(File(storagePaths.cacheDir, dirName))
                    planCapEviction(
                        entriesLruFirst = capped,
                        totalBytes = capped.sumOf { it.sizeBytes },
                        capBytes = cap,
                        protectedPaths = capped
                            .filter { isRecentlyUsed(it.lastAccessAt, now) }
                            .map { it.path }
                            .toSet()
                    ).forEach { File(it).delete() }
                }
                // vc263: loose cache-root temps are in maintenance
                // scope now (aged, or known-prefix with no transfers).
                storagePaths.cacheDir.listFiles()
                    ?.filter { isClearableCacheRootTemp(it, now, transfersActive) }
                    ?.forEach { it.delete() }
                val otherFiles = otherCacheDirs()
                    .filterNot { transfersActive && it.name == "upload-thumbs" }
                    .filterNot {
                        it.name == "local-archive-thumbs" ||
                            it.name == "edited-preview"
                    }
                    .flatMap { dirFilesLruFirst(it) }
                    .sortedBy { it.lastAccessAt }
                val otherVictims = (
                    planTtlExpiry(otherFiles, now, OTHER_CACHE_TTL_MS) +
                        planCapEviction(
                            entriesLruFirst = otherFiles,
                            totalBytes = otherFiles.sumOf { it.sizeBytes },
                            capBytes = OTHER_CACHE_CAP_BYTES,
                            protectedPaths = otherFiles
                                .filter { isRecentlyUsed(it.lastAccessAt, now) }
                                .map { it.path }
                                .toSet()
                        )
                    ).toSet()
                otherVictims.forEach { File(it).delete() }
                val codeDir = storagePaths.codeCacheDir
                    ?: File(storagePaths.dataDir, "code_cache")
                val codeBytes = dirFilesLruFirst(codeDir).sumOf { it.sizeBytes }
                if (codeBytes > CODE_CACHE_CLEAR_THRESHOLD_BYTES) {
                    deleteChildren(codeDir)
                }
            }
        }.onFailure { SafeLog.w(TAG, "Cache maintenance failed", it) }
    }

    override suspend fun cacheManagerSummary(): CacheManagerSummary {
        val startedAt = System.currentTimeMillis()
        val snapshot = measuredSnapshot()
        val remainder = measuredRemainder(snapshot)
        val reconciliation = reconcileStorage(snapshot, remainder)
        val platform = logPlatformGap(snapshot, remainder)
        publishStats(snapshot, remainder, platform)
        val unfinished = unfinishedTransferCount()
        // vc263: stranded local copies listed for clear (never
        // silent-deleted). Confirmed-upload knowledge lives in the
        // index: a copy whose file is BACKED_UP with remote ids, or
        // any copy older than 7 days while no transfer is live.
        val stranded = withContext(Dispatchers.IO) {
            val copiesDir = File(storagePaths.filesDir, "local-copies")
            val files = if (copiesDir.isDirectory) {
                copiesDir.walkTopDown().onFail { _, _ -> }
                    .filter { it.isFile }.toList()
            } else {
                emptyList()
            }
            if (files.isEmpty()) {
                emptyList()
            } else {
                val backedUpRefs = runCatching { fileDao.backedUpLocalCopyRefs() }
                    .getOrDefault(emptyList())
                val backedUpByPath = backedUpRefs.associateBy { ref ->
                    runCatching { File(ref.localPath).canonicalPath }
                        .getOrElse { ref.localPath }
                }
                // vc278 Note 50: live means THIS path is owned by an
                // unfinished transfer. The old `unfinished > 0` blocked
                // listing every stranded copy whenever anything ran.
                val livePaths = runCatching { transferDao.unfinishedLocalPaths() }
                    .getOrDefault(emptyList())
                    .map { runCatching { File(it).canonicalPath }.getOrElse { _ -> it } }
                    .toSet()
                val keptOffline = backedUpRefs.map { it.id }
                    .chunked(JOB_BATCH_SIZE)
                    .flatMap { batch ->
                        runCatching { fileDao.keptOfflineIds(batch) }
                            .getOrDefault(emptyList())
                    }.toSet()
                planStrandedLocalCopies(
                    candidates = files.map { file ->
                        val canonical = runCatching { file.canonicalPath }
                            .getOrElse { file.absolutePath }
                        LocalCopyCandidate(
                            path = canonical,
                            bytes = allocatedBytes(file),
                            lastModified = file.lastModified(),
                            confirmedUpload = canonical in backedUpByPath,
                            liveTransfer = canonical in livePaths,
                            keptOffline = backedUpByPath[canonical]?.id in keptOffline
                        )
                    },
                    nowMs = System.currentTimeMillis()
                )
            }
        }
        SafeLog.d(
            TAG,
            "cacheManagerSummary took ${System.currentTimeMillis() - startedAt} ms " +
                "(${snapshot.files.size} cache files, " +
                "${remainder.appDataEntries} app-data entries, " +
                "skipped=${remainder.skippedNodes})"
        )
        return CacheManagerSummary(
            totalBytes = snapshot.totalBytes,
            entryCount = snapshot.entryCount,
            previewBytes = snapshot.previewBytes,
            streamBytes = snapshot.streamBytes,
            tempBytes = snapshot.tempBytes,
            thumbnailBytes = snapshot.thumbnailBytes,
            thumbnailEntries = snapshot.thumbnailEntries,
            previewEntries = snapshot.previewEntries,
            streamEntries = snapshot.streamEntries,
            tempEntries = snapshot.tempEntries,
            untrackedEntries = snapshot.untrackedEntries,
            untrackedBytes = snapshot.untrackedBytes,
            staleIndexRows = snapshot.staleIndexRows,
            appItselfBytes = remainder.appItselfBytes,
            appDataBytes = remainder.appDataBytes,
            appDataBreakdown = remainder.breakdown,
            // vc278 Note 50: the headline IS Android's figure when
            // readable; the measured breakdown reconciles to it with
            // the system gap named on the page.
            totalOnPhoneBytes = storageHeadline(
                platform, reconciliation.totalOnPhoneBytes
            ).totalBytes,
            archiveThumbnailBytes = snapshot.archiveThumbnailBytes,
            archiveThumbnailEntries = snapshot.archiveThumbnailEntries,
            measuredAt = snapshot.measuredAt,
            // vc263: partial covers BOTH walks.
            partial = snapshot.partial || remainder.partial,
            downloadedAllocatedBytes = snapshot.untrackedTdlibBytes,
            downloadedLogicalBytes = snapshot.tdlibLogicalBytes,
            workingBytes = snapshot.untrackedWorkingBytes,
            platformStats = platform,
            unfinishedTransfers = unfinished,
            strandedLocalCopyBytes = stranded.sumOf { it.bytes },
            strandedLocalCopyCount = stranded.size,
            measuredTotalBytes = reconciliation.totalOnPhoneBytes
        )
    }

    /**
     * vc263: Free up space opened — maintenance + limit enforcement
     * run now. Enforcement itself runs other-cache maintenance
     * first and defers the Telegram pile honestly while transfers
     * are unfinished; uploads are never blocked by this.
     */
    override suspend fun onFreeUpSpaceOpened(limitBytes: Long) {
        // vc278 Note 50: confirmed upload copies go on their own;
        // the page must not open still holding 3.9 GB of them.
        runCatching { autoClearConfirmedUploadCopies() }
            .onFailure { SafeLog.w(TAG, "Upload-copy auto-clear failed", it) }
        if (limitBytes > 0L) enforceLimit(limitBytes)
        else runCacheMaintenance()
    }

    override suspend fun cacheFolders(
        parentId: String?,
        sortOrder: String
    ): List<CacheFolderUsage> {
        // Derived from the same measured snapshot as the headline total, so a
        // folder row can never exceed the total (vc188 Note 5).
        val snapshot = measuredSnapshot()
        val nodes = folderDao.allFoldersAnyOwner().map { folder ->
            CacheFolderNode(
                id = folder.id,
                name = folder.name,
                parentId = folder.parentId,
                trashed = folder.trashedAt != null
            )
        }
        return snapshot.folderUsage(nodes, parentId, sortOrder)
    }

    override suspend fun cacheEntries(
        folderId: String?,
        offset: Int,
        limit: Int,
        typeFilter: String,
        searchQuery: String,
        sortOrder: String
    ): List<CacheEntryUsage> {
        val requestedLimit = (offset.coerceAtLeast(0) + limit.coerceIn(1, 500))
            .coerceIn(1, 10_000)
        val trackedFilter = if (typeFilter == "THUMBNAIL") "NO_MATCH" else typeFilter
        val tracked = cacheDao.managerEntries(
            folderId = folderId,
            typeFilter = trackedFilter,
            searchQuery = searchQuery.trim(),
            sortOrder = sortOrder,
            limit = requestedLimit,
            offset = 0
        )
        val thumbnails = if (typeFilter == "ALL" || typeFilter == "THUMBNAIL") {
            thumbnailDao.managerThumbnails(
                folderId = folderId,
                searchQuery = searchQuery.trim(),
                sortOrder = sortOrder,
                limit = requestedLimit,
                offset = 0
            )
        } else {
            emptyList()
        }
        // vc189 Note 13 (§4.4 residual): the entry rows below the checklist
        // must not show DB-recorded sizes either — the DB is an index, never
        // a measure. Remap every row through the same measured snapshot as
        // the headline (missing file → 0), falling back to a direct measured
        // value for a file outside the snapshot's roots, then sort by the
        // measured sizes so row order stays truthful.
        val measuredByPath = measuredSnapshot().files.associate { it.path to it.sizeBytes }
        val combined = (tracked + thumbnails).map { row ->
            val file = File(row.path)
            val measured = measuredByPath[runCatching { file.canonicalPath }.getOrElse { file.absolutePath }]
                ?: if (file.isFile) allocatedBytes(file) else 0L
            if (measured == row.sizeBytes) row else row.copy(sizeBytes = measured)
        }
        val sorted = when (sortOrder) {
            "SMALLEST" -> combined.sortedBy { it.sizeBytes }
            "NEWEST" -> combined.sortedByDescending { it.lastAccessAt }
            "OLDEST" -> combined.sortedBy { it.lastAccessAt }
            "NAME_ASC" -> combined.sortedBy { it.name.lowercase() }
            else -> combined.sortedByDescending { it.sizeBytes }
        }
        return sorted.drop(offset.coerceAtLeast(0)).take(limit.coerceIn(1, 500))
    }

    override suspend fun cacheEntryPathsMatching(
        folderId: String?,
        typeFilter: String,
        searchQuery: String
    ): List<String> {
        val trackedFilter = if (typeFilter == "THUMBNAIL") "NO_MATCH" else typeFilter
        val tracked = cacheDao.managerEntryPathsMatching(
            folderId,
            trackedFilter,
            searchQuery.trim()
        )
        val thumbnails = if (typeFilter == "ALL" || typeFilter == "THUMBNAIL") {
            thumbnailDao.managerThumbnailPathsMatching(folderId, searchQuery.trim())
        } else {
            emptyList()
        }
        return (tracked + thumbnails).distinct()
    }

    override suspend fun cacheEntryPathsInFolderTree(
        folderId: String,
        typeFilter: String,
        searchQuery: String
    ): List<String> {
        val trackedFilter = if (typeFilter == "THUMBNAIL") "NO_MATCH" else typeFilter
        val tracked = cacheDao.managerEntryPathsInFolderTree(
            folderId,
            trackedFilter,
            searchQuery.trim()
        )
        val thumbnails = if (typeFilter == "ALL" || typeFilter == "THUMBNAIL") {
            thumbnailDao.managerThumbnailPathsInFolderTree(folderId, searchQuery.trim())
        } else {
            emptyList()
        }
        return (tracked + thumbnails).distinct()
    }

    override suspend fun removeCacheEntries(paths: List<String>): CacheRemovalResult {
        // vc189 Note 13: measure every target's allocated bytes BEFORE any
        // deletion, so the reported freed bytes are measured values for the
        // paths actually removed — never DB-recorded sizes.
        val snapshotSizes = measuredSnapshot().files.associate { it.path to it.sizeBytes }
        val measuredBeforeRemoval: Map<String, Long> = paths.distinct().associateWith { path ->
            val file = File(path)
            snapshotSizes[runCatching { file.canonicalPath }.getOrElse { file.absolutePath }]
                ?: if (file.isFile) allocatedBytes(file) else 0L
        }
        var removedEntries = 0
        var removedBytes = 0L
        val thumbnailFileIds = linkedSetOf<String>()
        val thumbnailSizesByPath = mutableMapOf<String, Long>()

        paths.distinct().chunked(JOB_BATCH_SIZE).forEach { batch ->
            val entries = cacheDao.entriesByPaths(batch)
            val removedPaths = withContext(Dispatchers.IO) {
                entries.filter { entry ->
                    val file = File(entry.path)
                    !file.exists() || file.delete()
                }.map { it.path }
            }
            if (removedPaths.isNotEmpty()) {
                val removedSet = removedPaths.toSet()
                // vc189 Note 13: report the measured allocated bytes
                // captured before removal, never the DB-recorded size.
                removedBytes += removedSet.sumOf { measuredBeforeRemoval[it] ?: 0L }
                removedEntries += removedPaths.size
                cacheDao.deletePaths(removedPaths)
            }

            thumbnailDao.entriesByPaths(batch).forEach { thumbnail ->
                thumbnailFileIds += thumbnail.fileId
                thumbnailSizesByPath[thumbnail.path] =
                    measuredBeforeRemoval[thumbnail.path]
                        ?: File(thumbnail.path).takeIf { it.isFile }?.let { allocatedBytes(it) }
                        ?: 0L
            }
        }

        // Pause/resume the thumbnail worker once for the whole selected set, not once per
        // SQLite batch. This keeps large folder selections from repeatedly interrupting it.
        if (thumbnailFileIds.isNotEmpty()) {
            removeThumbnails(thumbnailFileIds.toList())
            val thumbnailPaths = thumbnailSizesByPath.keys.toList()
            val remainingPaths = thumbnailPaths.chunked(JOB_BATCH_SIZE)
                .flatMap { thumbnailDao.entriesByPaths(it) }
                .mapTo(mutableSetOf()) { it.path }
            val removedThumbnailPaths = thumbnailPaths.filterNot { it in remainingPaths }
            removedEntries += removedThumbnailPaths.size
            removedBytes += removedThumbnailPaths.sumOf { thumbnailSizesByPath[it] ?: 0L }
        }

        refreshStats()
        return CacheRemovalResult(removedEntries, removedBytes)
    }

    override suspend fun clearUntrackedCache(): CacheRemovalResult {
        // vc242: staging/parts/assembly and Telegram's downloads are the
        // working files of unfinished transfers (vc240 protection) —
        // this clear path was missing the guard the others carry.
        if (hasUnfinishedTransfers()) {
            SafeLog.w(TAG, "Clear downloaded cache: transfers unfinished; preserved")
            refreshStats()
            return CacheRemovalResult(
                skippedReason = "Transfers are still running — downloaded files " +
                    "were kept. Clear again when they finish."
            )
        }
        // vc243: measure the pile before/after through the same snapshot
        // the page shows, so the freed figure is the pile's real drop
        // (the 266 MB-class tdlib/files pile included) and Manage cache
        // (refreshStats below) and the summary agree afterwards.
        val before = measuredSnapshot()
        withContext(Dispatchers.IO) {
            stagingDir().deleteRecursively()
            partsDir().deleteRecursively()
            assemblyDir().deleteRecursively()
        }
        runCatching { telegramClient.clearDownloadedFiles() }
            .onFailure { SafeLog.w(TAG, "Clearing Telegram's untracked downloads failed", it) }
        val after = measuredSnapshot()
        publishStats(after)
        val freed = (before.untrackedBytes - after.untrackedBytes).coerceAtLeast(0L)
        SafeLog.d(
            TAG,
            "Cleared downloaded pile: ${before.untrackedBytes} -> " +
                "${after.untrackedBytes} (freed $freed)"
        )
        return CacheRemovalResult(
            removedEntries = (before.untrackedEntries - after.untrackedEntries)
                .coerceAtLeast(0),
            removedBytes = freed,
            remainingBytes = after.untrackedBytes,
            // vc263: name any remainder TDLib kept instead of
            // claiming the whole measured pile was freed.
            note = if (after.untrackedBytes > 0L) {
                "Telegram kept ${after.untrackedBytes} bytes of downloaded " +
                    "files (still in use or recreated); they stay counted " +
                    "in the pile above."
            } else {
                null
            }
        )
    }


    /**
     * vc242: clear one clearable breakdown row. Only OTHER_CACHE (the
     * forgotten piles: upload/local-archive thumbs, settings-backup
     * staging, Coil image cache, external cache, any other cache subdir
     * that is not a measured pile or a transfer working dir) and
     * CODE_CACHE (Android recreates it) can be cleared. The Telegram
     * database, Drive index, local copies, settings and keys are
     * protected: asking to clear them is a no-op, never a deletion.
     * Upload thumbnails stay while transfers are unfinished (vc240).
     */
    override suspend fun clearAppDataCache(kind: AppDataKind): CacheRemovalResult {
        if (kind != AppDataKind.OTHER_CACHE && kind != AppDataKind.CODE_CACHE) {
            // Protected rows (Telegram database, Drive index, local
            // copies, imports/notes, settings/keys, external files,
            // other): asking to clear them is a no-op, never a
            // deletion. No delete route exists for them here.
            return CacheRemovalResult()
        }
        val transfersActive = hasUnfinishedTransfers()
        // vc263: freed is the row's before/after re-measure through
        // the same remainder walk that produced the row, so Clear
        // frees exactly its measured scope — loose cache-root temps
        // included (they were measured but unclearable before).
        val beforeSnapshot = measuredSnapshot()
        val beforeRow = measuredRemainder(beforeSnapshot).breakdown
            .firstOrNull { it.kind == kind }
        withContext(Dispatchers.IO) {
            when (kind) {
                AppDataKind.OTHER_CACHE -> {
                    for (dir in otherCacheDirs()) {
                        if (transfersActive && dir.name == "upload-thumbs") continue
                        deleteChildren(dir)
                        // The subdir itself is part of the measured
                        // scope; external cache roots stay (Android
                        // owns the root, we clear its contents).
                        if (dir.parentFile == storagePaths.cacheDir) dir.delete()
                    }
                    val now = System.currentTimeMillis()
                    storagePaths.cacheDir.listFiles()
                        ?.filter { isClearableCacheRootTemp(it, now, transfersActive) }
                        ?.forEach { it.delete() }
                }
                AppDataKind.CODE_CACHE -> {
                    val dir = storagePaths.codeCacheDir
                        ?: File(storagePaths.dataDir, "code_cache")
                    deleteChildren(dir)
                }
                else -> Unit
            }
        }
        val afterSnapshot = measuredSnapshot()
        val afterRemainder = measuredRemainder(afterSnapshot)
        publishStats(afterSnapshot, afterRemainder)
        val afterRow = afterRemainder.breakdown.firstOrNull { it.kind == kind }
        val freed = ((beforeRow?.bytes ?: 0L) - (afterRow?.bytes ?: 0L))
            .coerceAtLeast(0L)
        val removedEntries = ((beforeRow?.entries ?: 0) - (afterRow?.entries ?: 0))
            .coerceAtLeast(0)
        SafeLog.d(
            TAG,
            "Cleared $kind: ${beforeRow?.bytes ?: 0} -> ${afterRow?.bytes ?: 0} " +
                "(freed $freed, transfersActive=$transfersActive)"
        )
        return CacheRemovalResult(
            removedEntries = removedEntries,
            removedBytes = freed,
            remainingBytes = afterRow?.bytes ?: 0L,
            note = when {
                kind == AppDataKind.OTHER_CACHE && transfersActive &&
                    (afterRow?.bytes ?: 0L) > 0L ->
                    "Upload thumbnails and fresh working files were kept " +
                        "while transfers are running; the rest was cleared."
                (afterRow?.bytes ?: 0L) > 0L ->
                    "Some of this cache is in use and was kept; it stays " +
                        "counted in the row above."
                else -> null
            }
        )
    }

    /**
     * vc242: reclaim free pages in the Pranto Drive index. Checkpoint
     * folds the WAL back, VACUUM rebuilds the file without its free
     * pages, checkpoint again truncates the new WAL. Content is
     * untouched. Skipped while transfers are unfinished so the brief
     * write lock never stalls a transfer's bookkeeping.
     */
    override suspend fun listBackupChannels(): List<BackupChannelInfo> =
        telegramClient.listBackupChannels()

    override suspend fun leaveBackupChannels(chatIds: List<Long>): BackupLeaveResult {
        val dbDir = File(storagePaths.filesDir, "tdlib/db")
        fun dbBytes(): Long =
            if (!dbDir.exists()) 0L
            else dbDir.walkTopDown().onFail { _, _ -> }.filter { it.isFile }.sumOf { it.length() }
        val before = dbBytes()
        var left = 0
        for (chatId in chatIds) {
            if (telegramClient.leaveBackupChannel(chatId)) left++
        }
        if (left > 0) delay(2_000)
        val freed = (before - dbBytes()).coerceAtLeast(0L)
        SafeLog.d(TAG, "Left $left backup channels, database freed $freed bytes")
        return BackupLeaveResult(
            leftCount = left,
            failedCount = chatIds.size - left,
            databaseFreedBytes = freed
        )
    }

    override suspend fun compactDriveIndex(): IndexCompactionResult {
        if (hasUnfinishedTransfers()) {
            return IndexCompactionResult(
                skippedReason = "Transfers are still running — compact when they finish."
            )
        }
        val dbDir = File(storagePaths.dataDir, "databases")
        fun indexBytes(): Long = listOf(
            File(dbDir, "teledrive.db"),
            File(dbDir, "teledrive.db-wal"),
            File(dbDir, "teledrive.db-shm")
        ).sumOf { if (it.isFile) it.length() else 0L }
        val before = withContext(Dispatchers.IO) { indexBytes() }
        val outcome = runCatching {
            database.useWriterConnection<Unit> { transactor ->
                transactor.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() }
                transactor.usePrepared("VACUUM") { it.step() }
                transactor.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() }
            }
        }
        if (outcome.isFailure) {
            SafeLog.w(TAG, "Drive index compaction failed", outcome.exceptionOrNull())
            return IndexCompactionResult(
                skippedReason = "Compaction could not run just now — nothing was changed."
            )
        }
        val after = withContext(Dispatchers.IO) { indexBytes() }
        refreshStats()
        return IndexCompactionResult(freedBytes = (before - after).coerceAtLeast(0L))
    }

    /** Cache subdirs that are not measured piles or transfer working dirs. */
    private fun otherCacheDirs(): List<File> {
        val protectedNames = setOf(
            "previews", "thumbnails", ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME,
            "staging", "parts", "assembly"
        )
        val internal = storagePaths.cacheDir.listFiles()
            ?.filter { it.isDirectory && it.name !in protectedNames }
            .orEmpty()
        // Named forgotten piles are included even before they exist on
        // disk as directories (deleteChildren tolerates absence).
        val named = listOf(
            "upload-thumbs", "local-archive-thumbs", "edited-preview",
            "settings-backup", "image_cache", "lyrics"
        )
            .map { File(storagePaths.cacheDir, it) }
        return (internal + named + storagePaths.externalCacheDirs)
            .distinctBy { runCatching { it.canonicalPath }.getOrElse { _ -> it.absolutePath } }
    }

    /** Deletes a directory's children; returns (files removed, bytes freed). */
    private fun deleteChildren(dir: File): Pair<Int, Long> {
        if (!dir.isDirectory) return 0 to 0L
        var entries = 0
        var bytes = 0L
        dir.walkBottomUp().onFail { _, _ -> }.forEach { node ->
            if (node == dir) return@forEach
            val wasFile = node.isFile
            val size = if (wasFile) allocatedBytes(node) else 0L
            if (node.delete()) {
                if (wasFile) {
                    entries++
                    bytes += size
                }
            }
        }
        return entries to bytes
    }

    private fun dirFilesLruFirst(dir: File): List<MaintenanceEntry> {
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown()
            .onFail { _, _ -> }
            .filter { it.isFile }
            .map {
                MaintenanceEntry(
                    path = it.absolutePath,
                    sizeBytes = allocatedBytes(it),
                    lastAccessAt = it.lastModified()
                )
            }
            .sortedBy { it.lastAccessAt }
            .toList()
    }

    override suspend fun thumbnailManagerSummary(): ThumbnailManagerSummary {
        // vc191 Note 18: the headline total/count come from the SAME
        // measured snapshot as Free up space's Thumbnail pile — the whole
        // unified thumbnail system (library store + in-zip store), measured
        // on disk. Before this, this summary summed DB-recorded sizeBytes
        // over the thumbnails table only: the in-zip store has no Room rows
        // (ArchiveEntryThumbnailStore is file-only by design) and recorded
        // sizes are not measured sizes, so the two pages silently disagreed
        // (Cache tab 33.2 MB / 2033 vs this tab 25.7 MB / 1721 on his phone).
        // vc244: unfiled/orphaned are measured from the same snapshot's
        // library files. The DB aggregates summed recorded sizes of
        // rows whose files were already gone, so a sub-row could exceed
        // the disk headline. Stale rows are counted and named instead
        // of summed; they are not pruned here — a row can exist while
        // its file is being generated, and deleting records from a
        // summary read is not provably safe.
        val snapshot = measuredSnapshot()
        publishStats(snapshot)
        return ThumbnailManagerSummary(
            totalBytes = snapshot.thumbnailBytes,
            cachedFiles = snapshot.thumbnailEntries,
            archiveThumbnailBytes = snapshot.archiveThumbnailBytes,
            archiveCachedFiles = snapshot.archiveThumbnailEntries,
            pendingJobs = thumbnailJobDao.count(),
            unfiledBytes = snapshot.unfiledThumbnailBytes,
            unfiledCachedFiles = snapshot.unfiledThumbnailEntries,
            orphanedBytes = snapshot.orphanedThumbnailBytes,
            orphanedCachedFiles = snapshot.orphanedThumbnailEntries,
            staleThumbnailRows = snapshot.staleThumbnailFileIds.size,
            measuredAt = snapshot.measuredAt
        )
    }

    override suspend fun thumbnailFolders(
        parentId: String?,
        sortOrder: String
    ): List<ThumbnailFolderUsage> {
        val folders = folderDao.allFoldersAnyOwner()
        val byId = folders.associateBy { it.id }
        // vc263 ruler honesty: folder rows are MEASURED from the
        // same snapshot as the headline, not DB SUM(sizeBytes)
        // recorded sums that disagreed with the disk. A stale row
        // (file gone) contributes nothing.
        val snapshot = measuredSnapshot()
        publishStats(snapshot)
        val direct = snapshot.files
            .filter {
                it.bucket == CacheBucket.THUMBNAIL && !it.archiveThumbnail &&
                    it.folderId != null
            }
            .groupBy { it.folderId!! }
            .mapValues { (_, files) ->
                files.sumOf { it.sizeBytes } to files.size
            }
        val statusDirect = thumbnailDao.folderStatusAggregates()
            .filter { it.folderId != null }
            .associateBy { it.folderId!! }
        val totals = mutableMapOf<String, Pair<Long, Int>>()
        val statusTotals = mutableMapOf<String, Pair<Int, Int>>()
        for ((folderId, aggregate) in direct) {
            var current: String? = folderId
            while (current != null) {
                val previous = totals[current] ?: (0L to 0)
                totals[current] = (previous.first + aggregate.first) to
                    (previous.second + aggregate.second)
                current = byId[current]?.parentId
            }
        }
        for ((folderId, aggregate) in statusDirect) {
            var current: String? = folderId
            while (current != null) {
                val previous = statusTotals[current] ?: (0 to 0)
                statusTotals[current] = (previous.first + aggregate.eligibleFiles) to
                    (previous.second + aggregate.generatedFiles)
                current = byId[current]?.parentId
            }
        }
        val result = folders.asSequence()
            .filter { folder ->
                folder.parentId == parentId &&
                    (folder.trashedAt == null || (totals[folder.id]?.first ?: 0L) > 0L)
            }
            .map { folder ->
                val usage = totals[folder.id] ?: (0L to 0)
                val own = direct[folder.id]
                val status = statusTotals[folder.id] ?: (0 to 0)
                ThumbnailFolderUsage(
                    id = folder.id,
                    name = folder.name,
                    parentId = folder.parentId,
                    totalBytes = usage.first,
                    cachedFiles = usage.second,
                    directBytes = own?.first ?: 0L,
                    directCachedFiles = own?.second ?: 0,
                    eligibleFiles = status.first,
                    generatedFiles = status.second,
                    missingFiles = (status.first - status.second).coerceAtLeast(0),
                    isTrashed = folder.trashedAt != null
                )
            }
            .toList()
        val withPolicies = result.map { folder ->
            val directPolicy = thumbnailPolicyDao.policy(
                ThumbnailTargetType.FOLDER.name,
                folder.id
            )?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
                ?: ThumbnailPolicy.INHERIT
            val inheritedPolicy = thumbnailPolicyDao.inheritedFolderPolicy(folder.id)
                ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
                ?: ThumbnailPolicy.MANUAL_ONLY
            folder.copy(
                policy = directPolicy,
                effectivePolicy = if (directPolicy == ThumbnailPolicy.INHERIT) {
                    inheritedPolicy
                } else {
                    directPolicy
                }
            )
        }
        return when (sortOrder) {
            "MOST_GENERATED" -> withPolicies.sortedWith(
                compareByDescending<ThumbnailFolderUsage> { it.generatedFiles }.thenBy { it.name.lowercase() }
            )
            "MISSING_FIRST" -> withPolicies.sortedWith(
                compareByDescending<ThumbnailFolderUsage> { it.missingFiles > 0 }
                    .thenByDescending { it.missingFiles }.thenBy { it.name.lowercase() }
            )
            "GENERATED_FIRST" -> withPolicies.sortedWith(
                compareByDescending<ThumbnailFolderUsage> { it.eligibleFiles > 0 && it.missingFiles == 0 }
                    .thenByDescending { it.generatedFiles }.thenBy { it.name.lowercase() }
            )
            "CACHE_LARGEST" -> withPolicies.sortedWith(
                compareByDescending<ThumbnailFolderUsage> { it.totalBytes }.thenBy { it.name.lowercase() }
            )
            "CACHE_SMALLEST" -> withPolicies.sortedWith(
                compareBy<ThumbnailFolderUsage> { it.totalBytes }.thenBy { it.name.lowercase() }
            )
            "NAME_ASC" -> withPolicies.sortedBy { it.name.lowercase() }
            "NAME_DESC" -> withPolicies.sortedByDescending { it.name.lowercase() }
            else -> withPolicies.sortedWith(
                compareByDescending<ThumbnailFolderUsage> { it.missingFiles }
                    .thenByDescending { it.totalBytes }.thenBy { it.name.lowercase() }
            )
        }
    }

    override suspend fun thumbnailFileIds(
        folderId: String?,
        offset: Int,
        limit: Int
    ): List<String> = thumbnailDao.allFileIdsInFolder(
        folderId = folderId,
        limit = limit.coerceIn(1, 500),
        offset = offset.coerceAtLeast(0)
    )

    override suspend fun thumbnailFileIdsMatching(
        folderId: String?,
        cacheFilter: String,
        policyFilter: String,
        effectivePolicyFilter: String,
        searchQuery: String
    ): List<String> = thumbnailDao.fileIdsMatching(
        folderId = folderId,
        folderEffectivePolicy = effectiveFolderPolicy(folderId).name,
        cacheFilter = cacheFilter,
        policyFilter = policyFilter,
        effectivePolicyFilter = effectivePolicyFilter,
        searchQuery = searchQuery.trim()
    )

    override suspend fun thumbnailAllMissingFileIds(): List<String> {
        var afterAddedAt: Long? = null
        var afterFileId: String? = null
        val ids = mutableListOf<String>()
        while (true) {
            val page = thumbnailDao.allEligibleFileIdsPage(
                onlyMissing = true,
                afterAddedAt = afterAddedAt,
                afterFileId = afterFileId,
                limit = JOB_BATCH_SIZE
            )
            if (page.isEmpty()) break
            ids += page.map { it.fileId }
            val last = page.last()
            afterAddedAt = last.addedAt
            afterFileId = last.fileId
            if (page.size < JOB_BATCH_SIZE) break
        }
        return ids.distinct()
    }

    private suspend fun effectiveFolderPolicy(folderId: String?): ThumbnailPolicy {
        if (folderId == null) return ThumbnailPolicy.MANUAL_ONLY
        val direct = thumbnailPolicyDao.policy(ThumbnailTargetType.FOLDER.name, folderId)
            ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
        if (direct != null && direct != ThumbnailPolicy.INHERIT) return direct
        return thumbnailPolicyDao.inheritedFolderPolicy(folderId)
            ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
            ?: ThumbnailPolicy.MANUAL_ONLY
    }

    override suspend fun thumbnailFiles(
        folderId: String?,
        offset: Int,
        limit: Int,
        cacheFilter: String,
        policyFilter: String,
        effectivePolicyFilter: String,
        searchQuery: String,
        sortOrder: String
    ): List<ThumbnailFileUsage> = thumbnailDao.filesInFolder(
        folderId = folderId,
        folderEffectivePolicy = effectiveFolderPolicy(folderId).name,
        cacheFilter = cacheFilter,
        policyFilter = policyFilter,
        effectivePolicyFilter = effectivePolicyFilter,
        searchQuery = searchQuery.trim(),
        sortOrder = sortOrder,
        limit = limit.coerceIn(1, 500),
        offset = offset.coerceAtLeast(0)
    ).map { row ->
        val directPolicy = row.directPolicy
            .let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
            ?: ThumbnailPolicy.INHERIT
        val effectivePolicy = row.effectivePolicy
            .let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
            ?: ThumbnailPolicy.MANUAL_ONLY
        ThumbnailFileUsage(
            fileId = row.fileId,
            name = row.name,
            mimeType = row.mimeType,
            category = row.category,
            fileSizeBytes = row.fileSizeBytes,
            thumbnailSizeBytes = row.thumbnailSizeBytes,
            generatedAt = row.generatedAt,
            lastAccessAt = row.lastAccessAt,
            encrypted = row.encrypted,
            policy = directPolicy,
            effectivePolicy = effectivePolicy,
            isTrashed = row.isTrashed
        )
    }

    override suspend fun setThumbnailPolicy(
        targetType: ThumbnailTargetType,
        targetId: String,
        policy: ThumbnailPolicy
    ) {
        if (policy == ThumbnailPolicy.INHERIT) {
            thumbnailPolicyDao.delete(targetType.name, targetId)
        } else {
            thumbnailPolicyDao.upsert(
                ThumbnailPolicyEntity(
                    targetType = targetType.name,
                    targetId = targetId,
                    policy = policy.name,
                    changedAt = System.currentTimeMillis()
                )
            )
        }
        if (targetType == ThumbnailTargetType.FILE &&
            policy == ThumbnailPolicy.MANUAL_ONLY
        ) {
            thumbnailJobDao.delete(targetId)
            thumbnailPolicyDao.clearQueueItemPauses(listOf(targetId))
            thumbnailStore.cancelJobs(listOf(targetId))
        }
        if (targetType == ThumbnailTargetType.FILE &&
            policy == ThumbnailPolicy.AUTOMATIC
        ) {
            thumbnailStore.enqueueAutomatic(targetId)
        }
        if (targetType == ThumbnailTargetType.FILE &&
            policy == ThumbnailPolicy.INHERIT
        ) {
            val inherited = thumbnailPolicyDao.effectivePolicy(targetId)
                ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
            if (inherited == ThumbnailPolicy.AUTOMATIC) {
                thumbnailStore.enqueueAutomatic(targetId)
            }
        }
        if (targetType == ThumbnailTargetType.FOLDER &&
            policy == ThumbnailPolicy.MANUAL_ONLY
        ) {
            // A folder rule must not erase more-specific child-folder or file overrides.
            // Queued jobs re-check effective policy before generating and will be discarded
            // without generation when their nearest rule now resolves to Manual only.
            thumbnailPolicyDao.upsert(
                ThumbnailPolicyEntity(
                    targetType = ThumbnailTargetType.FOLDER.name,
                    targetId = targetId,
                    policy = ThumbnailPolicy.MANUAL_ONLY.name,
                    changedAt = System.currentTimeMillis()
                )
            )
        }
        if (targetType == ThumbnailTargetType.FOLDER &&
            policy == ThumbnailPolicy.AUTOMATIC
        ) {
            queueAutomaticFolderThumbnails(targetId)
        }
        if (targetType == ThumbnailTargetType.FOLDER &&
            policy == ThumbnailPolicy.INHERIT
        ) {
            val inherited = thumbnailPolicyDao.inheritedFolderPolicy(targetId)
                ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
            if (inherited == ThumbnailPolicy.AUTOMATIC) {
                queueAutomaticFolderThumbnails(targetId)
            }
        }
    }

    private suspend fun cancelFolderThumbnailJobs(folderId: String) {
        var afterFileId: String? = null
        while (true) {
            val ids = thumbnailJobDao.queuedFileIdsInFolderTreePage(
                folderId = folderId,
                afterFileId = afterFileId,
                limit = JOB_BATCH_SIZE
            )
            if (ids.isEmpty()) break
            thumbnailPolicyDao.clearQueueItemPauses(ids)
            thumbnailJobDao.delete(ids)
            thumbnailStore.cancelJobs(ids)
            afterFileId = ids.last()
            if (ids.size < JOB_BATCH_SIZE) break
        }
        thumbnailJobDao.deleteInFolderTree(folderId)
    }

    private suspend fun queueAutomaticFolderThumbnails(folderId: String) {
        var afterAddedAt: Long? = null
        var afterFileId: String? = null
        while (true) {
            val page = thumbnailDao.fileIdsInFolderTreePage(
                folderId = folderId,
                onlyMissing = true,
                afterAddedAt = afterAddedAt,
                afterFileId = afterFileId,
                limit = JOB_BATCH_SIZE
            )
            if (page.isEmpty()) break
            thumbnailStore.enqueueAutomatic(page.map { it.fileId })
            val last = page.last()
            afterAddedAt = last.addedAt
            afterFileId = last.fileId
            if (page.size < JOB_BATCH_SIZE) break
        }
    }

    override suspend fun thumbnailPolicy(
        targetType: ThumbnailTargetType,
        targetId: String
    ): ThumbnailPolicy = thumbnailPolicyDao.policy(targetType.name, targetId)
        ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
        ?: ThumbnailPolicy.INHERIT

    override suspend fun setThumbnailPolicies(
        fileIds: List<String>,
        policy: ThumbnailPolicy
    ) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            val now = System.currentTimeMillis()
            if (policy == ThumbnailPolicy.INHERIT) {
                thumbnailPolicyDao.deleteFileOverrides(batch)
            } else {
                thumbnailPolicyDao.upsert(
                    batch.map { id ->
                        ThumbnailPolicyEntity(
                            targetType = ThumbnailTargetType.FILE.name,
                            targetId = id,
                            policy = policy.name,
                            changedAt = now
                        )
                    }
                )
            }

            when (policy) {
                ThumbnailPolicy.MANUAL_ONLY -> {
                    thumbnailJobDao.delete(batch)
                    thumbnailPolicyDao.clearQueueItemPauses(batch)
                    thumbnailStore.cancelJobs(batch)
                }
                ThumbnailPolicy.AUTOMATIC,
                ThumbnailPolicy.INHERIT -> batch.forEach { thumbnailStore.enqueueAutomatic(it) }
            }
        }
    }

    /**
     * A stale thumbnail row must not make a file look generated. Validate the
     * physical preview before taking a bulk "missing" snapshot; the viewer used
     * to discover these only when each file was opened individually.
     */
    private suspend fun missingThumbnailIds(fileIds: List<String>): List<String> {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return emptyList()

        val invalidIds = withContext(Dispatchers.IO) {
            thumbnailDao.pathsForFiles(ids).filter { ref ->
                val cachedFile = File(ref.path)
                !cachedFile.isFile || cachedFile.length() <= 0L
            }.map { it.fileId }.distinct()
        }
        if (invalidIds.isNotEmpty()) {
            thumbnailDao.deleteAll(invalidIds)
            invalidIds.forEach(thumbnailMemoryCache::remove)
            refreshThumbnailStats()
        }
        return thumbnailDao.missingEligibleFileIds(ids)
    }

    override suspend fun generateThumbnail(fileId: String) {
        val missingIds = missingThumbnailIds(listOf(fileId))
        if (missingIds.isEmpty()) return
        thumbnailPolicyDao.clearQueueItemPauses(missingIds)
        thumbnailStore.enqueueManual(missingIds)
    }

    override suspend fun generateThumbnails(fileIds: List<String>): ThumbnailEnqueueResult {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return ThumbnailEnqueueResult()

        // Filter in SQLite-sized batches and repair stale cache rows before treating
        // a selected item as already generated.
        val missingIds = ids.chunked(JOB_BATCH_SIZE)
            .flatMap { batch -> missingThumbnailIds(batch) }
            .distinct()
        if (missingIds.isEmpty()) return ThumbnailEnqueueResult()

        var alreadyQueued = 0
        missingIds.chunked(JOB_BATCH_SIZE).forEach { batch ->
            alreadyQueued += thumbnailJobDao.existingFileIds(batch).size
            thumbnailPolicyDao.clearQueueItemPauses(batch)
        }
        thumbnailStore.enqueueManual(missingIds)
        return ThumbnailEnqueueResult(
            newlyQueued = (missingIds.size - alreadyQueued).coerceAtLeast(0),
            alreadyQueued = alreadyQueued
        )
    }

    override suspend fun generateFolderThumbnails(folderId: String?): ThumbnailEnqueueResult {
        var afterAddedAt: Long? = null
        var afterFileId: String? = null
        val missingIds = mutableListOf<String>()

        // Take the complete missing-file snapshot before starting any workers.
        // Previously each page was enqueued while the next page was still being queried.
        // Workers could finish and mutate the thumbnails table during that scan, making
        // a long folder operation depend on concurrent generation timing.
        while (true) {
            // Scan all eligible files so stale thumbnail DB rows are included.
            // missingThumbnailIds verifies each physical cache file before filtering.
            val page = if (folderId == null) {
                thumbnailDao.unfiledFileIdsPage(
                    onlyMissing = false,
                    afterAddedAt = afterAddedAt,
                    afterFileId = afterFileId,
                    limit = JOB_BATCH_SIZE
                )
            } else {
                thumbnailDao.fileIdsInFolderTreePage(
                    folderId = folderId,
                    onlyMissing = false,
                    afterAddedAt = afterAddedAt,
                    afterFileId = afterFileId,
                    limit = JOB_BATCH_SIZE
                )
            }
            if (page.isEmpty()) break
            missingIds += missingThumbnailIds(page.map { it.fileId })
            val last = page.last()
            afterAddedAt = last.addedAt
            afterFileId = last.fileId
            if (page.size < JOB_BATCH_SIZE) break
        }

        val ids = missingIds.distinct()
        if (ids.isEmpty()) return ThumbnailEnqueueResult()
        var alreadyQueued = 0
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            alreadyQueued += thumbnailJobDao.existingFileIds(batch).size
            thumbnailPolicyDao.clearQueueItemPauses(batch)
        }
        // One durable manual batch means the queue starts only after the full target set
        // has been discovered; the store itself inserts safely in SQLite-sized chunks.
        thumbnailStore.enqueueManual(ids)
        return ThumbnailEnqueueResult(
            newlyQueued = (ids.size - alreadyQueued).coerceAtLeast(0),
            alreadyQueued = alreadyQueued
        )
    }

    override suspend fun generateAllThumbnails(): ThumbnailEnqueueResult {
        var afterAddedAt: Long? = null
        var afterFileId: String? = null
        val missingIds = mutableListOf<String>()
        while (true) {
            // Include cached-row candidates and validate their actual files, so
            // missing/corrupt preview files are queued in this one bulk operation.
            val page = thumbnailDao.allEligibleFileIdsPage(
                onlyMissing = false,
                afterAddedAt = afterAddedAt,
                afterFileId = afterFileId,
                limit = JOB_BATCH_SIZE
            )
            if (page.isEmpty()) break
            missingIds += missingThumbnailIds(page.map { it.fileId })
            val last = page.last()
            afterAddedAt = last.addedAt
            afterFileId = last.fileId
            if (page.size < JOB_BATCH_SIZE) break
        }

        val ids = missingIds.distinct()
        if (ids.isEmpty()) return ThumbnailEnqueueResult()
        var alreadyQueued = 0
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            alreadyQueued += thumbnailJobDao.existingFileIds(batch).size
            thumbnailPolicyDao.clearQueueItemPauses(batch)
        }
        thumbnailStore.enqueueManual(ids)
        return ThumbnailEnqueueResult(
            newlyQueued = (ids.size - alreadyQueued).coerceAtLeast(0),
            alreadyQueued = alreadyQueued
        )
    }

    override suspend fun thumbnailQueue(
        offset: Int,
        limit: Int,
        sortOrder: String
    ): List<ThumbnailQueueItem> {
        val active = thumbnailStore.observeActiveJobs().first()
        val allPaused = thumbnailPolicyDao.isQueuePaused()
        return thumbnailJobDao.page(
            offset = offset.coerceAtLeast(0),
            limit = limit.coerceIn(1, 200),
            sortOrder = sortOrder
        ).map {
            it.copy(
                isProcessing = it.fileId in active,
                isPaused = allPaused || it.isPaused
            )
        }
    }

    override suspend fun thumbnailQueueCount(): Int {
        return thumbnailJobDao.count()
    }

    override suspend fun thumbnailQueueActiveFileIds(): Set<String> {
        val activeIds = thumbnailStore.observeActiveJobs().first()
        if (activeIds.isEmpty()) return emptySet()
        // A worker removes its durable queue row as soon as the cached thumbnail is committed.
        // Its in-memory active marker can survive briefly while cleanup finishes; don't report
        // those completed rows as still generating or count them as phantom queue entries.
        return thumbnailJobDao.existingFileIds(activeIds.toList()).toSet()
    }

    override suspend fun thumbnailQueueFileIds(
        offset: Int,
        limit: Int
    ): List<String> {
        return thumbnailJobDao.fileIdsPage(
            offset = offset.coerceAtLeast(0),
            limit = limit.coerceIn(1, 500)
        )
    }

    override suspend fun thumbnailQueueAllFileIds(): List<String> {
        return thumbnailJobDao.allFileIds()
    }

    override suspend fun thumbnailQueueFailedFileIds(): List<String> {
        return thumbnailJobDao.failedFileIds()
    }

    override suspend fun thumbnailQueuePaused(): Boolean =
        thumbnailPolicyDao.isQueuePaused()

    override fun observeThumbnailActiveJobs(): Flow<Set<String>> =
        thumbnailStore.observeActiveJobs()

    override suspend fun pauseThumbnailJobs(fileIds: List<String>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            val now = System.currentTimeMillis()
            thumbnailPolicyDao.upsert(
                batch.map { id ->
                    ThumbnailPolicyEntity(
                        targetType = QUEUE_ITEM_TARGET,
                        targetId = id,
                        policy = QUEUE_PAUSED,
                        changedAt = now
                    )
                }
            )
            thumbnailStore.pauseJobs(batch)
        }
    }

    override suspend fun resumeThumbnailJobs(fileIds: List<String>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            thumbnailPolicyDao.clearQueueItemPauses(batch)
        }
        thumbnailStore.resumeQueue()
    }

    override suspend fun pauseAllThumbnailJobs() {
        thumbnailPolicyDao.upsert(
            ThumbnailPolicyEntity(
                targetType = QUEUE_TARGET,
                targetId = QUEUE_GLOBAL_ID,
                policy = QUEUE_PAUSED,
                changedAt = System.currentTimeMillis()
            )
        )
        thumbnailStore.pauseAllJobs()
    }

    override suspend fun resumeAllThumbnailJobs() {
        thumbnailPolicyDao.clearGlobalQueuePause()
        thumbnailStore.resumeQueue()
    }

    override suspend fun cancelThumbnailJobs(fileIds: List<String>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            thumbnailJobDao.delete(batch)
            thumbnailPolicyDao.clearQueueItemPauses(batch)
            thumbnailStore.cancelJobs(batch)
        }
    }

    override suspend fun retryThumbnailJobs(fileIds: List<String>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
            thumbnailPolicyDao.clearQueueItemPauses(batch)
            thumbnailJobDao.retry(batch, System.currentTimeMillis())
            thumbnailStore.retryJobs(batch)
        }
    }

    override suspend fun cancelAllThumbnailJobs() {
        // Prevent new uploads/enqueues from starting while the existing queue is being cleared.
        thumbnailPolicyDao.upsert(
            ThumbnailPolicyEntity(
                targetType = QUEUE_TARGET,
                targetId = QUEUE_GLOBAL_ID,
                policy = QUEUE_PAUSED,
                changedAt = System.currentTimeMillis()
            )
        )
        thumbnailStore.cancelAllJobs()
        thumbnailJobDao.deleteAll()
        thumbnailPolicyDao.clearAllQueueItemPauses()
        thumbnailPolicyDao.clearGlobalQueuePause()
        thumbnailStore.resumeQueue()
    }

    override suspend fun removeThumbnail(fileId: String) {
        removeThumbnails(listOf(fileId))
    }

    override suspend fun removeThumbnails(fileIds: List<String>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        withThumbnailQueueTemporarilyPaused {
            ids.chunked(JOB_BATCH_SIZE).forEach { batch ->
                val paths = thumbnailDao.pathsForFiles(batch)
                val removedIds = withContext(Dispatchers.IO) {
                    paths.filter { ref ->
                        val cachedFile = File(ref.path)
                        !cachedFile.exists() || cachedFile.delete()
                    }.map { it.fileId }
                }

                if (removedIds.isNotEmpty()) {
                    thumbnailDao.deleteAll(removedIds)
                    removedIds.forEach(thumbnailMemoryCache::remove)
                }
            }
            refreshThumbnailStats()
        }
    }

    override suspend fun removeFolderThumbnails(folderId: String) {
        // Keep queue entries and policies intact; only cache files are swept.
        withThumbnailQueueTemporarilyPaused {
            var afterFileId: String? = null
            while (true) {
                val batch = thumbnailDao.cachedFilePathsInFolderTreePage(
                    folderId = folderId,
                    afterFileId = afterFileId,
                    limit = JOB_BATCH_SIZE
                )
                if (batch.isEmpty()) break
                val removedIds = withContext(Dispatchers.IO) {
                    batch.filter { ref ->
                        val cachedFile = File(ref.path)
                        !cachedFile.exists() || cachedFile.delete()
                    }.map { it.fileId }
                }
                if (removedIds.isNotEmpty()) {
                    thumbnailDao.deleteAll(removedIds)
                    removedIds.forEach(thumbnailMemoryCache::remove)
                }
                afterFileId = batch.last().fileId
                if (batch.size < JOB_BATCH_SIZE) break
            }
            refreshThumbnailStats()
        }
    }

    /**
     * Temporarily pauses the durable queue while cache files are removed. Preserve an existing
     * user pause and always restore the previous state, including when filesystem cleanup fails.
     */
    private suspend fun <T> withThumbnailQueueTemporarilyPaused(
        action: suspend () -> T
    ): T {
        val wasQueuePaused = thumbnailPolicyDao.isQueuePaused()
        if (!wasQueuePaused) {
            thumbnailPolicyDao.upsert(
                ThumbnailPolicyEntity(
                    targetType = QUEUE_TARGET,
                    targetId = QUEUE_GLOBAL_ID,
                    policy = QUEUE_PAUSED,
                    changedAt = System.currentTimeMillis()
                )
            )
        }
        return try {
            thumbnailStore.pauseAllJobs()
            action()
        } finally {
            if (!wasQueuePaused) {
                thumbnailPolicyDao.clearGlobalQueuePause()
                thumbnailStore.resumeQueue()
            }
        }
    }

    override suspend fun clearOrphanedThumbnails() {
        var afterFileId: String? = null
        while (true) {
            val batch = thumbnailDao.orphanedFilePathsPage(
                afterFileId = afterFileId,
                limit = JOB_BATCH_SIZE
            )
            if (batch.isEmpty()) break
            val removedIds = withContext(Dispatchers.IO) {
                batch.filter { ref ->
                    val cachedFile = File(ref.path)
                    !cachedFile.exists() || cachedFile.delete()
                }.map { it.fileId }
            }
            if (removedIds.isNotEmpty()) {
                thumbnailJobDao.delete(removedIds)
                thumbnailPolicyDao.clearQueueItemPauses(removedIds)
                thumbnailStore.cancelJobs(removedIds)
                thumbnailDao.deleteAll(removedIds)
                thumbnailPolicyDao.deleteFileOverrides(removedIds)
                removedIds.forEach(thumbnailMemoryCache::remove)
            }
            afterFileId = batch.last().fileId
            if (batch.size < JOB_BATCH_SIZE) break
        }
        refreshThumbnailStats()
    }

    private suspend fun clearType(type: CacheEntryType) {
        for (entry in cacheDao.byType(type)) {
            File(entry.path).delete()
            cacheDao.delete(entry.path)
        }
    }

    private fun thumbnailDir(): File = File(storagePaths.cacheDir, "thumbnails")

    /** The in-zip thumbnail cache (vc189, Note 34): part of the unified thumbnail system. */
    private fun archiveThumbnailDir(): File =
        File(storagePaths.cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)

    private fun previewDir(): File = File(storagePaths.cacheDir, "previews")

    private fun stagingDir(): File = File(storagePaths.cacheDir, "staging")

    private fun partsDir(): File = File(storagePaths.cacheDir, "parts")

    private fun assemblyDir(): File = File(storagePaths.cacheDir, "assembly")

    private fun tdlibFilesDir(): File = File(File(storagePaths.filesDir, "tdlib"), "files")

    private companion object {
        const val TAG = "CacheRepository"
        const val JOB_BATCH_SIZE = 250
        const val QUEUE_TARGET = "QUEUE"
        const val QUEUE_GLOBAL_ID = "GLOBAL"
        const val QUEUE_ITEM_TARGET = "QUEUE_ITEM"
        const val QUEUE_PAUSED = "PAUSED"
    }
}
