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
    /**
     * vc251: files in the main drive, or null when not counted yet
     * (main never opened/indexed and no remote count known). Null is
     * shown as "Not counted yet" — never as a false 0, and a backup
     * with an unknown main count is never "Caught up".
     */
    val mainFiles: Int?,
    val pendingJobs: Int,
    val failedJobs: Int,
    /** vc251: "OK" or "NEEDS_ATTENTION" (marked backup this account cannot administer). */
    val accessState: String = "OK",
    val accessReason: String? = null
) {
    val needsAttention: Boolean get() = accessState == "NEEDS_ATTENTION"
    val behindBy: Int? get() = mainFiles?.let { (it - linkedFiles).coerceAtLeast(0) }
    /** Caught up only on proof: known main count, every file linked,
     * nothing pending, nothing failed, channel accessible. A proven
     * empty main (mainFiles == 0 from a completed index) qualifies. */
    val caughtUp: Boolean
        get() = !needsAttention && mainFiles != null &&
            linkedFiles >= mainFiles && pendingJobs == 0 && failedJobs == 0
}

data class BackupQueueState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val pending: Int = 0,
    val doneThisRun: Int = 0,
    val currentLabel: String? = null,
    val lastError: String? = null,
    /** vc251: truthful first-launch quarantine summary, shown until resumed. */
    val healMessage: String? = null,
    /** vc251: true while the stale pre-vc251 queue is quarantined/paused. */
    val quarantined: Boolean = false
)

data class BackupLinkInfo(
    val sourceFileId: String,
    val name: String,
    val folderPath: String,
    val sizeBytes: Long,
    val state: String,
    val orphaned: Boolean
)

/** vc251: outcome of one Adopt-existing scan. */
data class AdoptResult(
    val found: Int,
    val adopted: Int,
    val needsAttention: Int
)

interface BackupDriveRepository {
    fun observeBackupDrives(): Flow<List<BackupDriveInfo>>
    fun observeMainDrives(): Flow<List<BackupDriveInfo>>
    fun observeQueue(): Flow<BackupQueueState>
    fun observeLinks(backupChatId: Long): Flow<List<BackupLinkInfo>>
    /** Lightweight destination list (channels only, no link index). */
    fun observeDestinationDrives(): Flow<List<BackupDriveInfo>>
    /**
     * Discover #teledrive-backup / Backup N channels and register every
     * one found (accessible or needs-attention) before returning.
     * Registering never waits on queueing files, so a large main drive
     * can never hide the backups sorted after it.
     */
    suspend fun adoptExisting(): AdoptResult
    suspend fun createBackupDrive(mainChatId: Long): Long?
    /** Enqueue every backed-up main file missing/stale in this backup, then drain.
     * Explicit user action: also clears a pause/quarantine. */
    suspend fun syncNow(backupChatId: Long)
    /** Halt queue work and pending growth; persists across reopen. */
    suspend fun pauseQueue()
    /** Explicit resume: re-queue remembered pending links and drain. */
    suspend fun resumeQueue()
    /**
     * Cancel pending backup jobs only: queued rows are removed and the
     * queue stays paused. Files, channels and copies already in backup
     * drives are never touched; Sync now can queue the work again.
     */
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
