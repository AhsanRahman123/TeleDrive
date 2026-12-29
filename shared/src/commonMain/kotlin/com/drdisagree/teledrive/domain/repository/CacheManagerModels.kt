package com.drdisagree.teledrive.domain.repository

/** A cache inventory row. One file may own several entries (preview, stream, or temporary). */
data class CacheEntryUsage(
    val path: String,
    val fileId: String?,
    val type: String,
    val sizeBytes: Long,
    val encrypted: Boolean,
    val createdAt: Long,
    val lastAccessAt: Long,
    val name: String,
    val mimeType: String,
    val category: String,
    val folderId: String?,
    val folderPath: String
)

/** A folder row with cache usage aggregated across its complete descendant tree. */
data class CacheFolderUsage(
    val id: String,
    val name: String,
    val parentId: String?,
    val totalBytes: Long,
    val entryCount: Int
)

data class CacheManagerSummary(
    val totalBytes: Long = 0L,
    val entryCount: Int = 0,
    val previewBytes: Long = 0L,
    val streamBytes: Long = 0L,
    val tempBytes: Long = 0L,
    val thumbnailBytes: Long = 0L,
    val thumbnailEntries: Int = 0,
    // vc189 Note 47: per-pile entry counts, projected from the same measured
    // snapshot as the byte figures beside them (see CacheSnapshot.bucketCount).
    val previewEntries: Int = 0,
    val streamEntries: Int = 0,
    val tempEntries: Int = 0,
    val untrackedEntries: Int = 0,
    val untrackedBytes: Long = 0L,
    /** vc188: index rows whose file is gone from disk; they contribute 0 bytes to every figure. */
    val staleIndexRows: Int = 0,
    // vc191 Note 18: the non-cache remainder from the SAME measured pass —
    // the installed app itself and the app/account data (Telegram and app
    // databases, settings, keys) that Android App info counts but the
    // cache piles never did. Information only: never clearable here.
    val appItselfBytes: Long = 0L,
    val appDataBytes: Long = 0L,
    /** totalBytes + appItselfBytes + appDataBytes: the figure App info reports. */
    val totalOnPhoneBytes: Long = 0L,
    /** vc242: breakdown of appDataBytes; rows sum to it exactly. */
    val appDataBreakdown: List<AppDataBreakdownRow> = emptyList(),
    /** The in-zip part of thumbnailBytes/thumbnailEntries, included in both. */
    val archiveThumbnailBytes: Long = 0L,
    val archiveThumbnailEntries: Int = 0,
    /** vc244: when this summary was measured (epoch ms); 0 = never. */
    val measuredAt: Long = 0L,
    /** vc244: part of a measured root was unreadable; figures are a floor. */
    val partial: Boolean = false,
    /**
     * vc263: the Downloaded & streamed pile in both rulers.
     * [downloadedAllocatedBytes] is blocks really occupied on disk;
     * [downloadedLogicalBytes] counts unfinished downloads at full
     * size. The row must show both — Android/TDLib accounting can
     * sit between them and the gap was invisible before.
     */
    val downloadedAllocatedBytes: Long = 0L,
    val downloadedLogicalBytes: Long = 0L,
    /** vc263: transfer working dirs part of untrackedBytes. */
    val workingBytes: Long = 0L,
    /**
     * vc263: Android's own StorageStatsManager figures for this app,
     * read in the same pass; null where the platform has no such
     * accounting (desktop) or the read failed.
     */
    val platformStats: PlatformStorageStats? = null,
    /** vc263: unfinished transfers at measure time (limit deferral). */
    val unfinishedTransfers: Int = 0,
    /**
     * vc263: local copies listed for clear (confirmed upload, or
     * older than 7 days with no live transfer). Listed only — never
     * silent-deleted; the Copies section is the consent route.
     */
    val strandedLocalCopyBytes: Long = 0L,
    val strandedLocalCopyCount: Int = 0,
    /** vc278 Note 50: app-measured total; headline may be Android's. */
    val measuredTotalBytes: Long = 0L
) {
    private fun rowBytes(kind: AppDataKind): Long =
        appDataBreakdown.firstOrNull { it.kind == kind }?.bytes ?: 0L

    /** vc263: forgotten cache piles (local-archive/edited/upload thumbs, root temps, external cache). */
    val otherCacheBytes: Long get() = rowBytes(AppDataKind.OTHER_CACHE)
    val codeCacheBytes: Long get() = rowBytes(AppDataKind.CODE_CACHE)
    val localCopiesBytes: Long get() = rowBytes(AppDataKind.LOCAL_COPIES)

    /**
     * vc263: everything the word "cache" must mean on this page —
     * the piles PLUS other-cache and code-cache clearable bytes.
     * No clearable pile exists outside this figure.
     */
    // vc278 Note 50: confirmed/stranded upload copies are clearable
    // here too — a 3.9 GB pile outside this figure grew forever
    // while the page claimed everything clearable was counted.
    val clearableCacheBytes: Long
        get() = totalBytes + otherCacheBytes + codeCacheBytes + strandedLocalCopyBytes
}

/**
 * vc263: the platform's own storage accounting for this app
 * (Android StorageStatsManager.queryStatsForUid). [totalBytes] is
 * the App-info figure; the gap against the app's measured total is
 * compiled code plus anything the app cannot read, and is named
 * on the Free up space page instead of hidden.
 */
data class PlatformStorageStats(
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long
) {
    val totalBytes: Long get() = appBytes + dataBytes + cacheBytes
}

/** vc242: what one slice of "App & account data" actually is. */
enum class AppDataKind {
    TELEGRAM_DATABASE,
    DRIVE_INDEX,
    LOCAL_COPIES,
    IMPORTS_NOTES,
    OTHER_CACHE,
    CODE_CACHE,
    EXTERNAL_APP_FILES,
    SETTINGS_KEYS,
    OTHER
}

/**
 * vc242: one breakdown row. Rows are bucketed in the same remainder walk
 * that measures appDataBytes, so Σ rows == appDataBytes exactly.
 */
data class AppDataBreakdownRow(
    val kind: AppDataKind,
    val bytes: Long,
    val entries: Int
)

/** Result of compacting the Pranto Drive index (checkpoint + VACUUM). */
data class BackupLeaveResult(
    val leftCount: Int = 0,
    val failedCount: Int = 0,
    /** Telegram database folder shrinkage measured around the leave. */
    val databaseFreedBytes: Long = 0L
)

data class IndexCompactionResult(
    val freedBytes: Long = 0L,
    /** Plain reason when compaction did not run (e.g. transfers active). */
    val skippedReason: String? = null
)

data class CacheRemovalResult(
    val removedEntries: Int = 0,
    val removedBytes: Long = 0L,
    /** vc243: plain reason when nothing was cleared (e.g. transfers running). */
    val skippedReason: String? = null,
    /**
     * vc263: plain note naming any measured remainder that survived
     * the clear (e.g. Telegram files TDLib kept), so a clear never
     * claims more than it freed.
     */
    val note: String? = null,
    /** vc278 Note 50: clearable bytes still present after the clear. */
    val remainingBytes: Long = 0L
)
