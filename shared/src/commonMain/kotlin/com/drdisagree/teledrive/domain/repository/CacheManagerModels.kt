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
    /** The in-zip part of thumbnailBytes/thumbnailEntries, included in both. */
    val archiveThumbnailBytes: Long = 0L,
    val archiveThumbnailEntries: Int = 0
)

data class CacheRemovalResult(
    val removedEntries: Int = 0,
    val removedBytes: Long = 0L
)
