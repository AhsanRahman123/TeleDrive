package com.drdisagree.teledrive.domain.repository

import kotlinx.coroutines.flow.Flow

/** vc250 Backup Drives (Pranto design 2026-12-18): separate Backup section,
 * light index only, delete per-channel never cloned. */
enum class DriveKind { MAIN, BACKUP }

data class BackupDriveInfo(
    val chatId: Long,
    val title: String,
    val backupOfChatId: Long?,
    val backupOfTitle: String?,
    val linkedFiles: Int,
    val mainFiles: Int,
    val pendingJobs: Int,
    val failedJobs: Int
) {
    val behindBy: Int get() = (mainFiles - linkedFiles).coerceAtLeast(0)
    val caughtUp: Boolean get() = pendingJobs == 0 && behindBy == 0
}

data class BackupQueueState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val pending: Int = 0,
    val doneThisRun: Int = 0,
    val currentLabel: String? = null,
    val lastError: String? = null
)

data class BackupLinkInfo(
    val sourceFileId: String,
    val name: String,
    val folderPath: String,
    val sizeBytes: Long,
    val state: String,
    val orphaned: Boolean
)

interface BackupDriveRepository {
    fun observeBackupDrives(): Flow<List<BackupDriveInfo>>
    fun observeMainDrives(): Flow<List<BackupDriveInfo>>
    fun observeQueue(): Flow<BackupQueueState>
    fun observeLinks(backupChatId: Long): Flow<List<BackupLinkInfo>>
    /** Lightweight destination list (channels only, no link index). */
    fun observeDestinationDrives(): Flow<List<BackupDriveInfo>>
    /** Discover #teledrive-backup / Backup N channels and adopt without re-copying. Returns adopted count. */
    suspend fun adoptExisting(): Int
    suspend fun createBackupDrive(mainChatId: Long): Long?
    /** Enqueue every backed-up main file missing/stale in this backup, then drain. */
    suspend fun syncNow(backupChatId: Long)
    suspend fun pauseQueue()
    suspend fun resumeQueue()
    /** Cancel truly cancels: pending jobs deleted, in-flight forward cleaned up. */
    suspend fun cancelQueue()
    /** Delete clone inside backup only; main untouched. */
    suspend fun deleteClone(backupChatId: Long, sourceFileId: String): Boolean
    /** Cross-drive copy/move of files to a destination drive+folder path. Move deletes source message only after verified copy. */
    suspend fun copyToDrive(fileIds: List<String>, destChatId: Long, destFolderPath: String): Int
    suspend fun moveToDrive(fileIds: List<String>, destChatId: Long, destFolderPath: String): Int
    /** Hook: enqueue clone/mirror for a file in a main drive. Never called by delete paths. */
    suspend fun enqueueForFile(fileId: String)
    /** Permanent delete in main: cancel pending jobs, orphan links, clone kept. */
    suspend fun onSourceDeleted(fileIds: List<String>)
}
