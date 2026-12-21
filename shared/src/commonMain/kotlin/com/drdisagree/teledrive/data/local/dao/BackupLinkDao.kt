package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupLinkPartEntity
import kotlinx.coroutines.flow.Flow

/** vc250 Backup Drives: light-index links and their cloned parts. */
@Dao
interface BackupLinkDao {

    @Query(
        "SELECT * FROM backup_links WHERE backupChatId = :backupChatId " +
            "ORDER BY folderPath ASC, name ASC"
    )
    fun observeForBackup(backupChatId: Long): Flow<List<BackupLinkEntity>>

    @Query("SELECT * FROM backup_links ORDER BY backupChatId ASC, folderPath ASC, name ASC")
    fun observeAll(): Flow<List<BackupLinkEntity>>

    @Query("SELECT * FROM backup_links WHERE sourceFileId = :sourceFileId")
    fun observeForFile(sourceFileId: String): Flow<List<BackupLinkEntity>>

    @Query(
        "SELECT * FROM backup_links " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun byKey(sourceFileId: String, backupChatId: Long): BackupLinkEntity?

    @Query("SELECT * FROM backup_links WHERE sourceFileId = :sourceFileId")
    suspend fun forFile(sourceFileId: String): List<BackupLinkEntity>

    @Query("SELECT * FROM backup_links WHERE backupChatId = :backupChatId")
    suspend fun forBackup(backupChatId: Long): List<BackupLinkEntity>

    @Query("SELECT * FROM backup_links WHERE state = :state")
    suspend fun byState(state: String): List<BackupLinkEntity>

    @Query("SELECT COUNT(*) FROM backup_links")
    suspend fun totalCount(): Int

    /** vc252: pending-link count for the cold-start pause check. */
    @Query("SELECT COUNT(*) FROM backup_links WHERE state = :state")
    suspend fun countByStateAll(state: String): Int

    @Query("SELECT COUNT(*) FROM backup_links WHERE backupChatId = :backupChatId")
    fun observeCountForBackup(backupChatId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM backup_links WHERE backupChatId = :backupChatId")
    suspend fun countForBackup(backupChatId: Long): Int

    @Query(
        "SELECT COUNT(*) FROM backup_links " +
            "WHERE backupChatId = :backupChatId AND state = :state"
    )
    fun observeCountByState(backupChatId: Long, state: String): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM backup_links " +
            "WHERE backupChatId = :backupChatId AND state = :state"
    )
    suspend fun countByState(backupChatId: Long, state: String): Int

    @Query("SELECT COUNT(*) FROM backup_links WHERE sourceChatId = :sourceChatId")
    suspend fun countForSource(sourceChatId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(link: BackupLinkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(links: List<BackupLinkEntity>)

    @Query(
        "UPDATE backup_links SET state = :state, lastError = :lastError, " +
            "updatedAt = :updatedAt " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun setState(
        sourceFileId: String,
        backupChatId: Long,
        state: String,
        lastError: String?,
        updatedAt: Long
    )

    @Query(
        "UPDATE backup_links SET attempts = attempts + 1, updatedAt = :updatedAt " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun incrementAttempts(sourceFileId: String, backupChatId: Long, updatedAt: Long)

    @Query(
        "DELETE FROM backup_links " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun delete(sourceFileId: String, backupChatId: Long)

    @Query("DELETE FROM backup_links WHERE sourceFileId = :sourceFileId")
    suspend fun deleteByFile(sourceFileId: String)

    @Query("DELETE FROM backup_links WHERE backupChatId = :backupChatId")
    suspend fun deleteForBackup(backupChatId: Long)

    // Cloned parts of multi-part files, same key shape plus partIndex.

    @Query(
        "SELECT * FROM backup_link_parts " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId " +
            "ORDER BY partIndex ASC"
    )
    fun observeParts(sourceFileId: String, backupChatId: Long): Flow<List<BackupLinkPartEntity>>

    @Query(
        "SELECT * FROM backup_link_parts " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId " +
            "ORDER BY partIndex ASC"
    )
    suspend fun partsFor(sourceFileId: String, backupChatId: Long): List<BackupLinkPartEntity>

    @Query(
        "SELECT COUNT(*) FROM backup_link_parts " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun partCount(sourceFileId: String, backupChatId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPart(part: BackupLinkPartEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertParts(parts: List<BackupLinkPartEntity>)

    @Query(
        "DELETE FROM backup_link_parts " +
            "WHERE sourceFileId = :sourceFileId AND backupChatId = :backupChatId"
    )
    suspend fun deleteParts(sourceFileId: String, backupChatId: Long)

    @Query("DELETE FROM backup_link_parts WHERE sourceFileId = :sourceFileId")
    suspend fun deletePartsByFile(sourceFileId: String)

    @Query("DELETE FROM backup_link_parts WHERE backupChatId = :backupChatId")
    suspend fun deletePartsForBackup(backupChatId: Long)
}
