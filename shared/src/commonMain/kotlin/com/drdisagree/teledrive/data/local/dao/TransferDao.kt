package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import kotlinx.coroutines.flow.Flow

@Dao
interface TransferDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transfer: TransferEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(transfers: List<TransferEntity>)

    @Query(
        """SELECT fileId FROM transfers
           WHERE fileId IN (:fileIds) AND state IN ('QUEUED', 'RUNNING', 'PAUSED')"""
    )
    suspend fun unfinishedFileIds(fileIds: List<String>): List<String>

    @Query(
        """UPDATE transfers SET backupSessionId = :sessionId
           WHERE fileId IN (:fileIds) AND state IN ('QUEUED', 'RUNNING')"""
    )
    suspend fun adoptIntoSession(fileIds: List<String>, sessionId: String)

    @Update
    suspend fun update(transfer: TransferEntity)

    @Query("SELECT * FROM transfers WHERE id = :id")
    suspend fun byId(id: String): TransferEntity?

    @Query("SELECT * FROM transfers WHERE id = :id")
    fun observeById(id: String): Flow<TransferEntity?>

    @Query(
        """SELECT * FROM transfers WHERE state IN ('QUEUED', 'RUNNING')
           ORDER BY priority DESC, createdAt ASC LIMIT :limit"""
    )
    fun observeActive(limit: Int): Flow<List<TransferEntity>>

    @Query(
        """SELECT * FROM transfers WHERE state = 'PAUSED'
           ORDER BY createdAt ASC LIMIT :limit"""
    )
    fun observePaused(limit: Int): Flow<List<TransferEntity>>

    @Query(
        """SELECT * FROM transfers WHERE state = 'FAILED'
           ORDER BY updatedAt DESC LIMIT :limit"""
    )
    fun observeFailed(limit: Int): Flow<List<TransferEntity>>

    @Query(
        """SELECT * FROM transfers WHERE state = 'COMPLETED'
           ORDER BY COALESCE(completedAt, updatedAt) DESC LIMIT :limit"""
    )
    fun observeCompleted(limit: Int): Flow<List<TransferEntity>>

    @Query("SELECT COUNT(*) FROM transfers WHERE state = :state")
    fun observeCountByState(state: TransferState): Flow<Int>

    /**
     * vc241: one page (a growing LIMIT window) of a Transfers section with
     * search, type filter and sort applied in SQL over the whole table, so
     * every row is reachable by scrolling and search has no false negatives
     * past the old 200-row cap. The window is always a prefix of one total
     * order (id breaks every tie), so growing it can neither duplicate nor
     * skip a row within an emission, whatever progress writes land between
     * page loads.
     *
     * [typeGroup]: 0 all, 1 downloads (DOWNLOAD/RESTORE/ARCHIVE_DOWNLOAD),
     * 2 uploads (UPLOAD/BACKUP), 3 failed only, 4 completed only.
     * [sort]: 0 priority, 1 largest, 2 smallest, 3 newest, 4 oldest,
     * 5 name, 6 by progress. [search] is a plain substring (INSTR, so % and
     * _ in a file name are literal); empty matches everything.
     */
    @Query(
        """SELECT * FROM transfers
           WHERE state IN (:states)
             AND (:search = '' OR INSTR(LOWER(displayName), LOWER(:search)) > 0)
             AND (
               :typeGroup = 0
               OR (:typeGroup = 1 AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD'))
               OR (:typeGroup = 2 AND type IN ('UPLOAD', 'BACKUP'))
               OR (:typeGroup = 3 AND state = 'FAILED')
               OR (:typeGroup = 4 AND state = 'COMPLETED')
             )
           ORDER BY
             CASE WHEN :sort = 0 THEN priority END DESC,
             CASE WHEN :sort = 1 THEN sizeBytes END DESC,
             CASE WHEN :sort = 2 THEN sizeBytes END ASC,
             CASE WHEN :sort = 3 THEN createdAt END DESC,
             CASE WHEN :sort = 4 THEN createdAt END ASC,
             CASE WHEN :sort = 5 THEN displayName END COLLATE NOCASE ASC,
             CASE WHEN :sort = 6 THEN
               CASE WHEN sizeBytes > 0 THEN transferredBytes * 1.0 / sizeBytes ELSE 0 END
             END DESC,
             createdAt ASC,
             id ASC
           LIMIT :limit"""
    )
    fun observeSectionPage(
        states: List<String>,
        search: String,
        typeGroup: Int,
        sort: Int,
        limit: Int
    ): Flow<List<TransferEntity>>

    /** vc241: SQL-true count of rows matching the same page query's filter. */
    @Query(
        """SELECT COUNT(*) FROM transfers
           WHERE state IN (:states)
             AND (:search = '' OR INSTR(LOWER(displayName), LOWER(:search)) > 0)
             AND (
               :typeGroup = 0
               OR (:typeGroup = 1 AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD'))
               OR (:typeGroup = 2 AND type IN ('UPLOAD', 'BACKUP'))
               OR (:typeGroup = 3 AND state = 'FAILED')
               OR (:typeGroup = 4 AND state = 'COMPLETED')
             )"""
    )
    fun observeSectionMatchCount(
        states: List<String>,
        search: String,
        typeGroup: Int
    ): Flow<Int>

    @Query(
        """SELECT * FROM transfers
           WHERE fileId = :fileId AND state IN ('QUEUED', 'RUNNING')
           ORDER BY createdAt ASC LIMIT 1"""
    )
    fun observeActiveForFile(fileId: String): Flow<TransferEntity?>

    @Query(
        """SELECT id FROM transfers
            WHERE fileId IN (:fileIds) AND state IN ('QUEUED', 'RUNNING', 'PAUSED')"""
    )
    suspend fun unfinishedIdsForFiles(fileIds: List<String>): List<String>

    @Query("SELECT * FROM transfers WHERE state = 'QUEUED' ORDER BY priority DESC, createdAt ASC LIMIT :limit")
    suspend fun nextQueued(limit: Int): List<TransferEntity>

    @Query(
        """SELECT * FROM transfers WHERE state = 'QUEUED' AND type != :type
           ORDER BY priority DESC, createdAt ASC LIMIT :limit"""
    )
    suspend fun nextQueuedExcept(type: TransferType, limit: Int): List<TransferEntity>

    @Query(
        """SELECT * FROM transfers WHERE state = 'QUEUED' AND type IN (:types)
           ORDER BY priority DESC, createdAt ASC LIMIT :limit"""
    )
    suspend fun nextQueuedOf(types: List<TransferType>, limit: Int): List<TransferEntity>

    /** Active incoming transfers in the same order used by TeleDrive's worker queue. */
    @Query(
        """SELECT * FROM transfers
           WHERE type IN ('DOWNLOAD', 'RESTORE') AND state = 'RUNNING'
           ORDER BY priority DESC, createdAt ASC"""
    )
    suspend fun runningIncomingTransfers(): List<TransferEntity>

    @Query("SELECT COUNT(*) FROM transfers WHERE state = 'RUNNING'")
    suspend fun runningTransferCount(): Int

    /** vc253: uploads in flight — bulk caption publish yields to these. */
    @Query(
        "SELECT COUNT(*) FROM transfers " +
            "WHERE type = 'UPLOAD' AND state IN ('QUEUED', 'RUNNING')"
    )
    suspend fun activeUploadCount(): Int

    /** All unfinished incoming jobs in the persistent app queue's priority/FIFO order. */
    @Query(
        """SELECT * FROM transfers
           WHERE type IN ('DOWNLOAD', 'RESTORE') AND state IN ('QUEUED', 'RUNNING', 'PAUSED')
           ORDER BY priority DESC, createdAt ASC"""
    )
    suspend fun incomingQueueOrder(): List<TransferEntity>

    /** Incoming jobs that may still own a native TDLib download, including recovered rows. */
    @Query(
        """SELECT * FROM transfers
           WHERE type IN ('DOWNLOAD', 'RESTORE') AND state IN ('QUEUED', 'RUNNING')"""
    )
    suspend fun activeIncomingTransfersForPause(): List<TransferEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM transfers WHERE state = 'QUEUED' AND type = :type)")
    suspend fun hasQueued(type: TransferType): Boolean

    @Query("SELECT COUNT(*) FROM transfers WHERE state IN ('QUEUED', 'RUNNING')")
    fun observeActiveCount(): Flow<Int>

    @Query(
        """SELECT * FROM transfers
           WHERE type = 'DOWNLOAD' AND fileId IS NOT NULL AND state IN ('QUEUED', 'RUNNING')"""
    )
    fun observeActiveDownloads(): Flow<List<TransferEntity>>

    @Query("UPDATE transfers SET localPath = :localPath WHERE id = :id")
    suspend fun setLocalPath(id: String, localPath: String?)

    @Query("UPDATE transfers SET priority = :priority, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setPriority(id: String, priority: Int, updatedAt: Long)

    /**
     * vc260: stage is a RUNNING-only label. Guarding the write means a
     * Pause/Cancel that lands while preparation is in flight is never
     * overwritten back into "Preparing…" on a non-running row; the state
     * writes below clear the stage as they leave RUNNING.
     */
    @Query(
        "UPDATE transfers SET stage = :stage, updatedAt = :updatedAt, " +
            // No bytes move in a stage, so a retained speed from the
            // previous attempt/part would be stale, not idle.
            "speedBytesPerSecond = CASE WHEN :stage IS NULL " +
            "THEN speedBytesPerSecond ELSE 0 END " +
            "WHERE id = :id AND state = 'RUNNING'"
    )
    suspend fun setStage(id: String, stage: TransferStage?, updatedAt: Long)

    /**
     * vc284: route marker write. Not RUNNING-guarded like the
     * stage: the marker is a fact about the attempt and must
     * survive pause/finish so the row keeps saying which
     * engine ran (or why Normal ran instead).
     */
    @Query(
        "UPDATE transfers SET uploadRoute = :route, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun setUploadRoute(id: String, route: String?, updatedAt: Long)

    /**
     * Monotonic in transferredBytes (vc181 A2): MAX() makes the stored value
     * incapable of regressing, whatever order concurrent progress writes land in.
     * No caller legitimately lowers transferredBytes through this statement —
     * retry resets go through upsert with a fresh entity.
     */
    @Query(
        """UPDATE transfers SET transferredBytes = MAX(transferredBytes, :transferred),
           speedBytesPerSecond = :speed,
           updatedAt = :updatedAt WHERE id = :id AND state = 'RUNNING'"""
    )
    suspend fun updateProgress(id: String, transferred: Long, speed: Long, updatedAt: Long)

    /**
     * vc260: refresh byte progress on EVERY TDLib progress event without
     * resetting the last valid speed sample (the 1 s ticker/meter alone
     * publishes speed). MAX() keeps the stored value monotonic exactly
     * like [updateProgress], so an out-of-order or replayed counter can
     * never drag the row backwards; retry resets go through upsert.
     */
    @Query(
        """UPDATE transfers SET transferredBytes = MAX(transferredBytes, :transferred),
           updatedAt = :updatedAt
           WHERE id = :id AND state = 'RUNNING'
             AND transferredBytes < :transferred"""
    )
    suspend fun updateTransferredBytes(id: String, transferred: Long, updatedAt: Long)

    @Query(
        """UPDATE transfers SET state = :state, stage = NULL,
           speedBytesPerSecond = CASE
               WHEN :state IN ('QUEUED', 'RUNNING', 'PAUSED', 'CANCELLED', 'FAILED') THEN 0
               ELSE speedBytesPerSecond
           END,
           updatedAt = :updatedAt WHERE id = :id"""
    )
    suspend fun setState(id: String, state: TransferState, updatedAt: Long)

    @Query(
        """UPDATE transfers SET state = :state, errorMessage = :error, stage = NULL,
           speedBytesPerSecond = 0, updatedAt = :updatedAt WHERE id = :id"""
    )
    suspend fun setFailed(id: String, state: TransferState, error: String?, updatedAt: Long)

    @Query(
        """UPDATE transfers SET state = :completed, transferredBytes = sizeBytes,
           stage = NULL, speedBytesPerSecond = 0,
           completedAt = :completedAt, updatedAt = :completedAt
           WHERE id = :id"""
    )
    suspend fun setCompleted(
        id: String,
        completedAt: Long,
        completed: TransferState = TransferState.COMPLETED
    )

    /**
     * Conditional terminal writes for the archive download tracker (vc183
     * second-pass MF-2): the state change applies ONLY where the row is still
     * RUNNING, atomically in the UPDATE itself, and the affected-row count
     * says whether it landed. This replaces the tracker's old
     * read(RUNNING)-then-write sequence, whose window let a concurrent
     * repository PAUSED/CANCELLED write land between the read and the write
     * and then be overwritten by the terminal state. Queries only — no schema
     * change.
     */
    @Query(
        """UPDATE transfers SET state = :completed, localPath = :localPath,
           transferredBytes = sizeBytes, stage = NULL, speedBytesPerSecond = 0,
           completedAt = :completedAt, updatedAt = :completedAt
           WHERE id = :id AND state = 'RUNNING'"""
    )
    suspend fun setCompletedIfRunning(
        id: String,
        localPath: String?,
        completedAt: Long,
        completed: TransferState = TransferState.COMPLETED
    ): Int

    /**
     * Conditional QUEUED -> RUNNING flip for the archive download tracker
     * (vc189 Note 28): an in-ZIP download's row is now created QUEUED at
     * acceptance and flipped to RUNNING only when its extraction actually
     * starts. Conditional in the SQL like the other tracker writes, so a
     * PAUSED/CANCELLED the transfer repository wrote for the queued row in
     * the meantime is never overwritten by the start.
     */
    @Query(
        """UPDATE transfers SET state = 'RUNNING', stage = NULL, updatedAt = :updatedAt
           WHERE id = :id AND state = 'QUEUED'"""
    )
    suspend fun setRunningIfQueued(id: String, updatedAt: Long): Int

    /**
     * Conditional QUEUED -> CANCELLED for a queued archive record whose
     * request will never start (vc189 Note 28): dropped by a bulk cancel,
     * aborted with its batch, or abandoned when its viewer went away. Only a
     * still-QUEUED row is touched; a row that started (RUNNING) or was
     * already terminated by the repository is left exactly as it is.
     */
    @Query(
        """UPDATE transfers SET state = 'CANCELLED', stage = NULL, speedBytesPerSecond = 0,
           updatedAt = :updatedAt
           WHERE id = :id AND state = 'QUEUED'"""
    )
    suspend fun setCancelledIfQueued(id: String, updatedAt: Long): Int

    @Query(
        """UPDATE transfers SET state = :state, errorMessage = :error, stage = NULL,
           speedBytesPerSecond = 0, updatedAt = :updatedAt
           WHERE id = :id AND state = 'RUNNING'"""
    )
    suspend fun setFailedIfRunning(
        id: String,
        state: TransferState,
        error: String?,
        updatedAt: Long
    ): Int

    @Query(
        """UPDATE transfers SET state = :state, stage = NULL,
           speedBytesPerSecond = CASE
               WHEN :state IN ('QUEUED', 'RUNNING', 'PAUSED', 'CANCELLED', 'FAILED') THEN 0
               ELSE speedBytesPerSecond
           END,
           updatedAt = :updatedAt WHERE id = :id AND state = 'RUNNING'"""
    )
    suspend fun setStateIfRunning(id: String, state: TransferState, updatedAt: Long): Int

    @Query("UPDATE transfers SET state = 'QUEUED', telegramFileId = NULL, stage = NULL, speedBytesPerSecond = 0 WHERE state = 'RUNNING' AND type != 'ARCHIVE_DOWNLOAD'")
    suspend fun requeueRunning()

    @Query(
        """UPDATE transfers SET state = 'FAILED', errorMessage = 'Interrupted — the app stopped while this file was being extracted from its ZIP.', stage = NULL, speedBytesPerSecond = 0, updatedAt = :updatedAt WHERE state = 'RUNNING' AND type = 'ARCHIVE_DOWNLOAD'"""
    )
    suspend fun failInterruptedArchiveDownloads(updatedAt: Long): Int

    @Query("DELETE FROM transfers WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM transfers WHERE state IN ('COMPLETED', 'CANCELLED')")
    suspend fun clearFinished()

    @Query(
        """UPDATE transfers SET state = 'PAUSED', stage = NULL, speedBytesPerSecond = 0, updatedAt = :now
           WHERE state IN ('QUEUED', 'RUNNING') AND type != 'ARCHIVE_DOWNLOAD'"""
    )
    suspend fun pauseAll(now: Long): Int

    @Query(
        """UPDATE transfers SET state = 'QUEUED', stage = NULL, speedBytesPerSecond = 0, updatedAt = :now
           WHERE state = 'PAUSED' AND type != 'ARCHIVE_DOWNLOAD'"""
    )
    suspend fun resumeAll(now: Long): Int

    @Query(
        """UPDATE transfers SET state = 'CANCELLED', stage = NULL, speedBytesPerSecond = 0, updatedAt = :now
           WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED', 'FAILED') AND type != 'ARCHIVE_DOWNLOAD'"""
    )
    suspend fun cancelAll(now: Long): Int

    @Query(
        """UPDATE transfers SET state = 'CANCELLED', stage = NULL, speedBytesPerSecond = 0, updatedAt = :updatedAt WHERE type = 'ARCHIVE_DOWNLOAD' AND state IN ('QUEUED', 'RUNNING', 'PAUSED', 'FAILED')"""
    )
    suspend fun cancelAllArchiveDownloads(updatedAt: Long): Int

    @Query("SELECT * FROM transfers WHERE backupSessionId = :sessionId")
    suspend fun bySession(sessionId: String): List<TransferEntity>

    /**
     * vc189 Note 17 §5.4.2: unfinished-work byte totals aggregated in SQL —
     * the transfer strip's totals must equal the database, not the sum of
     * the UI's 200-row-capped section lists. Direction follows the widget
     * convention: UPLOAD/BACKUP are outgoing; DOWNLOAD/RESTORE plus the
     * report-only ARCHIVE_DOWNLOAD are incoming.
     *
     * vc234: the same aggregate also returns exact per-direction item
     * counts — unfinished and completed — so progress surfaces can report
     * true counts ("12 of 131 uploaded · 119 left") instead of the old
     * unfinished-only byte ratio, which sat at 0% through most of a large
     * batch because finished items left both sides of the ratio.
     */
    @Query(
        """SELECT
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('UPLOAD', 'BACKUP') THEN transferredBytes ELSE 0 END), 0) AS uploadingTransferredBytes,
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('UPLOAD', 'BACKUP') THEN sizeBytes ELSE 0 END), 0) AS uploadingTotalBytes,
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD') THEN transferredBytes ELSE 0 END), 0) AS downloadingTransferredBytes,
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD') THEN sizeBytes ELSE 0 END), 0) AS downloadingTotalBytes,
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('UPLOAD', 'BACKUP') THEN 1 ELSE 0 END), 0) AS uploadingUnfinishedCount,
           COALESCE(SUM(CASE WHEN state IN ('QUEUED', 'RUNNING', 'PAUSED') AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD') THEN 1 ELSE 0 END), 0) AS downloadingUnfinishedCount,
           COALESCE(SUM(CASE WHEN state = 'COMPLETED' AND type IN ('UPLOAD', 'BACKUP') THEN 1 ELSE 0 END), 0) AS uploadingCompletedCount,
           COALESCE(SUM(CASE WHEN state = 'COMPLETED' AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD') THEN 1 ELSE 0 END), 0) AS downloadingCompletedCount,
           -- vc259: completed since this batch's oldest unfinished row
           -- was queued, so done/total survive a restart mid-batch
           -- instead of resetting 7 of 11 to 0 of 5.
           (SELECT COUNT(*) FROM transfers AS done
             WHERE done.state = 'COMPLETED' AND done.type IN ('UPLOAD', 'BACKUP')
               AND done.completedAt >= COALESCE(
                 (SELECT MIN(createdAt) FROM transfers
                   WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')
                     AND type IN ('UPLOAD', 'BACKUP')), 9223372036854775807)) AS uploadingBatchCompletedCount,
           (SELECT COUNT(*) FROM transfers AS done
             WHERE done.state = 'COMPLETED'
               AND done.type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD')
               AND done.completedAt >= COALESCE(
                 (SELECT MIN(createdAt) FROM transfers
                   WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')
                     AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD')),
                 9223372036854775807)) AS downloadingBatchCompletedCount,
           -- vc271 guardian fix: batch-completed BYTES, same
           -- window, so island percent stays monotonic when a
           -- file completes mid-batch.
           (SELECT COALESCE(SUM(done.sizeBytes), 0) FROM transfers AS done
             WHERE done.state = 'COMPLETED' AND done.type IN ('UPLOAD', 'BACKUP')
               AND done.completedAt >= COALESCE(
                 (SELECT MIN(createdAt) FROM transfers
                   WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')
                     AND type IN ('UPLOAD', 'BACKUP')), 9223372036854775807)) AS uploadingBatchCompletedBytes,
           (SELECT COALESCE(SUM(done.sizeBytes), 0) FROM transfers AS done
             WHERE done.state = 'COMPLETED'
               AND done.type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD')
               AND done.completedAt >= COALESCE(
                 (SELECT MIN(createdAt) FROM transfers
                   WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')
                     AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD')),
                 9223372036854775807)) AS downloadingBatchCompletedBytes,
           COALESCE(SUM(CASE WHEN state = 'RUNNING' AND type IN ('UPLOAD', 'BACKUP') THEN 1 ELSE 0 END), 0) AS runningUploadingCount,
           COALESCE(SUM(CASE WHEN state = 'RUNNING' AND type IN ('DOWNLOAD', 'RESTORE', 'ARCHIVE_DOWNLOAD') THEN 1 ELSE 0 END), 0) AS runningDownloadingCount,
           -- vc260: claimed upload slots still in local preparation
           -- (hash/thumbnail/icon/encrypt) — counted apart from truly
           -- uploading rows so the header never claims bytes are moving
           -- for a slot that has not issued its send yet.
           COALESCE(SUM(CASE WHEN state = 'RUNNING' AND stage = 'PREPARING' THEN 1 ELSE 0 END), 0) AS preparingCount,
           COALESCE(SUM(CASE WHEN state = 'RUNNING' AND stage = 'WAITING_SLOT' THEN 1 ELSE 0 END), 0) AS waitingSlotCount,
           COALESCE(SUM(CASE WHEN state = 'QUEUED' THEN 1 ELSE 0 END), 0) AS queuedCount,
           COALESCE(SUM(CASE WHEN state = 'PAUSED' THEN 1 ELSE 0 END), 0) AS pausedCount,
           COALESCE(SUM(CASE WHEN state = 'FAILED' THEN 1 ELSE 0 END), 0) AS failedCount,
           COALESCE(SUM(CASE WHEN state = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completedCount
           FROM transfers WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED', 'COMPLETED', 'FAILED')"""
    )
    fun observeUnfinishedTotals(): Flow<UnfinishedTransferTotals>

    /** vc240 item 9: any transfer whose working files must survive a cache clear. */
    @Query("SELECT COUNT(*) FROM transfers WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')")
    suspend fun unfinishedTransferCount(): Int

    /**
     * vc278 Note 50: the exact local paths unfinished transfers own,
     * so one running upload no longer blocks listing/auto-clearing
     * every other stranded copy on the phone.
     */
    @Query(
        "SELECT localPath FROM transfers WHERE localPath IS NOT NULL " +
            "AND state IN ('QUEUED', 'RUNNING', 'PAUSED')"
    )
    suspend fun unfinishedLocalPaths(): List<String>
}

/** Room row for [TransferDao.observeUnfinishedTotals]; column aliases match the field names. */
data class UnfinishedTransferTotals(
    val uploadingTransferredBytes: Long,
    val uploadingTotalBytes: Long,
    val downloadingTransferredBytes: Long,
    val downloadingTotalBytes: Long,
    val uploadingUnfinishedCount: Int = 0,
    val downloadingUnfinishedCount: Int = 0,
    val uploadingCompletedCount: Int = 0,
    val downloadingCompletedCount: Int = 0,
    val uploadingBatchCompletedCount: Int = 0,
    val downloadingBatchCompletedCount: Int = 0,
    val uploadingBatchCompletedBytes: Long = 0,
    val downloadingBatchCompletedBytes: Long = 0,
    val runningUploadingCount: Int = 0,
    val runningDownloadingCount: Int = 0,
    val preparingCount: Int = 0,
    val waitingSlotCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val completedCount: Int = 0
)
