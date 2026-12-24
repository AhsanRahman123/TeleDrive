package com.drdisagree.teledrive.domain.repository

data class StorageExplorerRoot(
    val id: String,
    val name: String,
    val path: String,
    val category: String,
    val exists: Boolean,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val fileCount: Int,
    val directoryCount: Int,
    val canDeleteContents: Boolean,
    val protectionReason: String? = null
)

data class StorageExplorerEntry(
    val path: String,
    val rootId: String,
    val parentPath: String,
    val name: String,
    val category: String,
    val sizeBytes: Long,
    val lastModifiedAt: Long,
    val isDirectory: Boolean,
    val fileCount: Int = 0,
    val canDelete: Boolean = false,
    val protectionReason: String? = null
)

data class StorageExplorerSnapshot(
    val scannedAt: Long = 0L,
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val directoryCount: Int = 0,
    val roots: List<StorageExplorerRoot> = emptyList(),
    val entries: List<StorageExplorerEntry> = emptyList(),
    val warnings: List<String> = emptyList(),
    /**
     * vc263: false for an in-progress partial scan. A partial
     * snapshot renders as "Measuring… X so far", never as the
     * headline total — that rendering path showed 57 MB while GBs
     * existed. Only a landed scan is complete.
     */
    val complete: Boolean = true
)

data class StorageExplorerDeleteResult(
    val deletedFiles: Int = 0,
    val deletedBytes: Long = 0L,
    val skippedItems: Int = 0,
    val failedPaths: List<String> = emptyList()
)

/** One file inside the public download folder (vc202, report 79 notes 7+8). */
data class DownloadedFileEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * The whole public download folder, counted on its own: these are the
 * user's downloaded files in shared storage. Android does not count them
 * as part of the app, so this inventory is never added into the App-info
 * comparison total — it backs the "Files you've downloaded" row only.
 */
data class DownloadedFilesInventory(
    val folderPath: String? = null,
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val entries: List<DownloadedFileEntry> = emptyList()
)

interface StorageExplorerRepository {

    /** Scans physical app-owned paths once; overlapping roots are excluded from the totals. */
    suspend fun scan(): StorageExplorerSnapshot

    /**
     * vc244: the last landed scan in this process, if any. The screen
     * opens on these numbers (with a rescanning note) instead of
     * rendering default zeros while the first scan runs.
     */
    fun lastSnapshot(): StorageExplorerSnapshot? = null
    /** vc249: in-progress partial scan, never a completed result. */
    fun partialSnapshot(): StorageExplorerSnapshot? = null

    /** vc244: the last landed downloaded-files inventory in this process. */
    fun lastDownloadedFiles(): DownloadedFilesInventory? = null

    /**
     * Drops the process caches above. Called when they stop
     * describing reality: the download folder changed, or the
     * account logged out — the next screen/account must measure
     * fresh instead of opening on the previous one's numbers.
     */
    fun clearProcessCaches() = Unit

    /** The public download folder's files and their total (vc202, notes 7+8). */
    suspend fun downloadedFiles(): DownloadedFilesInventory

    /** Deletes only paths inside the explicit cache and TeleDrive-download allowlist. */
    suspend fun delete(paths: List<String>): StorageExplorerDeleteResult

    /** Clears TDLib's downloaded cache through TDLib, never by deleting its files directly. */
    suspend fun clearTelegramDownloads(): Boolean
}
