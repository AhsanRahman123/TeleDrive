package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.BackupScanStateEntity
import kotlinx.coroutines.flow.Flow

/** vc252: linking-scan checkpoints, one row per backup channel. */
@Dao
interface BackupScanStateDao {

    @Query("SELECT * FROM backup_scan_state")
    fun observeAll(): Flow<List<BackupScanStateEntity>>

    @Query("SELECT * FROM backup_scan_state")
    suspend fun all(): List<BackupScanStateEntity>

    @Query("SELECT * FROM backup_scan_state WHERE backupChatId = :backupChatId")
    suspend fun byId(backupChatId: Long): BackupScanStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: BackupScanStateEntity)

    @Query("DELETE FROM backup_scan_state WHERE backupChatId = :backupChatId")
    suspend fun delete(backupChatId: Long)
}
