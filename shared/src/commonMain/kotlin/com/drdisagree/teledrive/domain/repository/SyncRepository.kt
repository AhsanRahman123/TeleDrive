package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

interface SyncRepository {

    val syncing: Flow<Boolean>

    val indexedSoFar: Flow<Int>

    /**
     * vc275 (Note 6): count of files a complete sync moved to
     * Trash because their Telegram message is gone. The UI
     * announces it; nothing vanishes silently anymore.
     */
    val removalNotices: Flow<Int> get() = emptyFlow()

    /** UI acknowledged the removal notice; clear the held count. */
    fun acknowledgeRemovalNotices() {}

    /**
     * Safe after a local wipe: rows whose message vanished become local-only, missing documents are
     * inserted.
     */
    suspend fun fullResync(): AppResult<SyncStats>

    suspend fun incrementalSync(): AppResult<SyncStats>

    /** Runs on every start, so a drive that failed to index during setup does not stay empty. */
    suspend fun syncOnStart(): AppResult<SyncStats>

    /**
     * Renames and moves edit existing messages, which [incrementalSync] never reads.
     * Reports no progress, and returns null when skipped.
     */
    suspend fun catchUpWithRemote(): AppResult<SyncStats>?

    /** Runs until canceled, while the app is in the foreground. */
    suspend fun followRemoteChanges()

    /**
     * vc257: full document scan of one named main-drive channel,
     * whether or not it is the active drive, reusing the same
     * reconcile path as [fullResync] without switching the active
     * drive and without snapshot/folder-state downloads. Backup uses
     * it before judging what is missing, so files uploaded from
     * another device enter the index first. [shouldContinue] is
     * checked before every page and during flood waits; returning
     * false stops the scan and the result is partial
     * ([SyncStats.complete] false), never a false proof of currency.
     * Inserted/updated file ids are reported to the listener set via
     * [setSyncedFilesListener] after the scan.
     */
    suspend fun syncChat(
        chatId: Long,
        shouldContinue: () -> Boolean = { true }
    ): AppResult<SyncStats> =
        throw UnsupportedOperationException("syncChat is not supported by this client")

    /**
     * vc257: notified with (chatId, insertedOrUpdatedFileIds) after
     * any sync scan, so backup can enqueue clones for files that
     * arrived from another device. The listener decides pacing and
     * pause behaviour; sync itself never starts backup work.
     */
    fun setSyncedFilesListener(
        listener: (suspend (chatId: Long, fileIds: List<String>) -> Unit)?
    ) = Unit
}
