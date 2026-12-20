package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.BackupQueueStateEntity
import kotlinx.coroutines.flow.Flow

/** vc251: durable pause/quarantine state for the backup queue. */
@Dao
interface BackupQueueStateDao {

    @Query("SELECT * FROM backup_queue_state WHERE id = 1")
    fun observe(): Flow<BackupQueueStateEntity?>

    @Query("SELECT * FROM backup_queue_state WHERE id = 1")
    suspend fun current(): BackupQueueStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: BackupQueueStateEntity)
}
