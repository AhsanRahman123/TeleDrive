package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import kotlinx.coroutines.flow.Flow

/** vc250 Backup Drives: durable clone/mirror job queue, oldest first. */
@Dao
interface BackupOutboxDao {

    @Query("SELECT * FROM backup_outbox ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<BackupOutboxEntity>>

    @Query(
        "SELECT * FROM backup_outbox WHERE backupChatId = :backupChatId " +
            "ORDER BY createdAt ASC, id ASC"
    )
    fun observeForBackup(backupChatId: Long): Flow<List<BackupOutboxEntity>>

    @Query("SELECT COUNT(*) FROM backup_outbox")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM backup_outbox WHERE backupChatId = :backupChatId")
    fun observeCountForBackup(backupChatId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM backup_outbox")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM backup_outbox WHERE backupChatId = :backupChatId")
    suspend fun countForBackup(backupChatId: Long): Int

    /** The next job to run, or null when the queue is empty. */
    @Query("SELECT * FROM backup_outbox ORDER BY createdAt ASC, id ASC LIMIT 1")
    suspend fun oldest(): BackupOutboxEntity?

    /** vc252: next queued job for one backup drive, oldest first. */
    @Query(
        "SELECT * FROM backup_outbox WHERE backupChatId = :backupChatId " +
            "ORDER BY createdAt ASC, id ASC LIMIT 1"
    )
    suspend fun oldestForBackup(backupChatId: Long): BackupOutboxEntity?

    @Query("SELECT * FROM backup_outbox ORDER BY createdAt ASC, id ASC LIMIT :limit")
    suspend fun pending(limit: Int): List<BackupOutboxEntity>

    @Query(
        "SELECT * FROM backup_outbox WHERE backupChatId = :backupChatId " +
            "ORDER BY createdAt ASC, id ASC LIMIT :limit"
    )
    suspend fun pendingForBackup(backupChatId: Long, limit: Int): List<BackupOutboxEntity>

    @Query(
        "SELECT * FROM backup_outbox WHERE sourceFileId = :sourceFileId " +
            "AND backupChatId = :backupChatId AND jobType = :jobType"
    )
    suspend fun byKey(
        sourceFileId: String,
        backupChatId: Long,
        jobType: String
    ): BackupOutboxEntity?

    /**
     * Enqueue unless the same (file, backup, job type) is already queued.
     * Returns the new row id, or -1 when the job was already pending.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(job: BackupOutboxEntity): Long

    /** vc251: batch enqueue (IGNORE per row) for whole-drive sync. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueueAll(jobs: List<BackupOutboxEntity>)

    @Query(
        "SELECT * FROM backup_outbox WHERE sourceFileId = :sourceFileId " +
            "AND backupChatId = :backupChatId"
    )
    suspend fun byFileAndBackup(
        sourceFileId: String,
        backupChatId: Long
    ): BackupOutboxEntity?

    @Query("UPDATE backup_outbox SET jobType = :jobType WHERE id = :id")
    suspend fun setJobType(id: Long, jobType: String)

    @Query("SELECT * FROM backup_outbox ORDER BY createdAt ASC, id ASC")
    suspend fun all(): List<BackupOutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: BackupOutboxEntity)

    @Query("UPDATE backup_outbox SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementAttempts(id: Long)

    @Query("DELETE FROM backup_outbox WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** vc257: delete exactly these rows (Cancel's own generation).
     * Ids are AUTOINCREMENT, never reused, so a row queued by a
     * Resume that raced the Cancel can never match a captured id. */
    @Query("DELETE FROM backup_outbox WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query(
        "DELETE FROM backup_outbox WHERE sourceFileId = :sourceFileId " +
            "AND backupChatId = :backupChatId AND jobType = :jobType"
    )
    suspend fun delete(sourceFileId: String, backupChatId: Long, jobType: String)

    @Query("DELETE FROM backup_outbox WHERE sourceFileId = :sourceFileId")
    suspend fun deleteByFile(sourceFileId: String)

    @Query(
        "DELETE FROM backup_outbox WHERE sourceFileId = :sourceFileId " +
            "AND backupChatId = :backupChatId"
    )
    suspend fun deleteByFileAndBackup(sourceFileId: String, backupChatId: Long)

    /** vc252: drop queued jobs whose copy the linking scan just proved
     * already exists. Jobs only — files and copies are never touched. */
    @Query(
        "DELETE FROM backup_outbox WHERE backupChatId = :backupChatId " +
            "AND sourceFileId IN (:sourceFileIds)"
    )
    suspend fun deleteByFilesAndBackup(backupChatId: Long, sourceFileIds: List<String>)

    @Query("DELETE FROM backup_outbox WHERE backupChatId = :backupChatId")
    suspend fun deleteForBackup(backupChatId: Long)

    @Query("DELETE FROM backup_outbox")
    suspend fun deleteAll()
}
