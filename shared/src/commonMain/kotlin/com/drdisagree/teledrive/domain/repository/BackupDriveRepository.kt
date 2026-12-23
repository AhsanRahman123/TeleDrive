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
    val accessReason: String? = null,
    /**
     * vc252: true only when the existing-copy linking scan provably
     * finished for this backup (reached channel end, or every main
     * file linked). Until then [behindBy] is unproven — existing
     * forwarded copies may simply not be linked yet — and the UI
     * shows not-checked / linked-so-far instead of Behind-by-full.
     */
    val scanComplete: Boolean = false,
    /** vc252: backup-channel documents the linking scan has checked. */
    val scanChecked: Int = 0,
    /**
     * vc257: the main channel holds more documents remotely than the
     * local index knows (e.g. uploaded from the PC) and no completed
     * main-drive sync this session has proven the local index current.
     * While true the backup is never "Caught up", however complete the
     * local links look.
     */
    val mainUnchecked: Boolean = false,
    /**
     * vc257: a backup channel that could not be matched to any main
     * drive. Shown as needs-attention with no counts claimed.
     */
    val unmatched: Boolean = false
) {
    val needsAttention: Boolean get() = accessState == "NEEDS_ATTENTION" || unmatched
    val behindBy: Int? get() = mainFiles?.let { (it - linkedFiles).coerceAtLeast(0) }
    /** Caught up only on proof: known main count, main index proven
     * current against the remote count, every file linked, nothing
     * pending, nothing failed, channel accessible and matched. A
     * proven empty main (mainFiles == 0 from a completed index)
     * qualifies. */
    val caughtUp: Boolean
        get() = !needsAttention && !mainUnchecked && mainFiles != null &&
            linkedFiles >= mainFiles && pendingJobs == 0 && failedJobs == 0
    /** vc252/vc257: existing copies or the main drive itself not yet
     * fully checked, so a shortfall is not proven missing and a full
     * local link count is not proven caught up. Proven-empty mains
     * are exempt. */
    val notCheckedYet: Boolean
        get() = !needsAttention && mainFiles != null && mainFiles > 0 &&
            (mainUnchecked || (!scanComplete && linkedFiles < mainFiles))
}

/** vc252: what the backup worker is visibly doing right now. */
enum class BackupStage {
    IDLE,
    /** vc257: syncing the main drive first, so files uploaded from
     * another device are in the index before missing is judged. */
    SYNCING_MAIN,
    /** Paging a backup channel, linking copies that already exist. */
    CHECKING_EXISTING,
    /** Queueing a bounded chunk of proven-missing files. */
    QUEUEING_MISSING,
    /** Copying proven-missing files / draining queued jobs. */
    COPYING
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
    val quarantined: Boolean = false,
    /** vc252: current visible stage; IDLE when nothing is running. */
    val stage: BackupStage = BackupStage.IDLE,
    /** vc252: backup drive the stage is working on, for the label. */
    val stageDriveTitle: String? = null,
    val stageDriveChatId: Long? = null,
    /** vc252: documents checked in the current linking scan (this run
     * plus earlier checkpointed pages for this drive). */
    val checkedCount: Int = 0,
    /** vc252: existing copies linked by the scan this run. */
    val linkedThisRun: Int = 0,
    /** vc252: proven-missing files to copy in the current drive, when
     * known (after its scan completes); null while still checking. */
    val copyTotal: Int? = null,
    /** vc252: of [copyTotal], how many are done for the current drive. */
    val copyDone: Int = 0,
    /**
     * vc257: seconds left in a Telegram flood wait, ticking down live;
     * null when not flood-waiting. Pause interrupts the wait at once.
     */
    val floodWaitSeconds: Int? = null,
    /** vc257: why the queue is flood-waiting, in plain words. */
    val floodWaitReason: String? = null,
    /**
     * vc257: plain-words scope notice, e.g. a Sync-now run that only
     * ran one drive while the rest stayed paused.
     */
    val notice: String? = null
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
    /**
     * vc252: check this backup for existing copies (bounded paged
     * scan), then copy only proven-missing files in bounded chunks.
     * Scoped to this backup only; clears a pause/quarantine for this
     * run. Returns once the work is started — progress is on
     * [observeQueue], Pause halts it at the next page/file.
     */
    suspend fun syncNow(backupChatId: Long)
    /** Halt queue work and pending growth; persists across reopen. */
    suspend fun pauseQueue()
    /**
     * vc252 explicit resume: bounded checking/copying across backups.
     * Never mass-enqueues: pending can only fall or rise by one small
     * chunk of proven-missing files at a time. Returns once started.
     */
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
