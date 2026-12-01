package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.PendingUploadCleanupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingUploadCleanupDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: PendingUploadCleanupEntity)

    @Query("SELECT * FROM pending_upload_cleanups WHERE fileId = :fileId")
    suspend fun byFileId(fileId: String): PendingUploadCleanupEntity?

    @Query("SELECT * FROM pending_upload_cleanups ORDER BY createdAt ASC")
    suspend fun all(): List<PendingUploadCleanupEntity>

    @Query("SELECT * FROM pending_upload_cleanups ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<PendingUploadCleanupEntity>>

    @Query(
        """UPDATE pending_upload_cleanups
              SET attempts = :attempts,
                  lastAttemptAt = :lastAttemptAt,
                  lastOutcome = :lastOutcome,
                  blocked = :blocked,
                  blockedSizeBytes = :blockedSizeBytes
            WHERE fileId = :fileId"""
    )
    suspend fun recordAttempt(
        fileId: String,
        attempts: Int,
        lastAttemptAt: Long,
        lastOutcome: String,
        blocked: Boolean,
        blockedSizeBytes: Long?
    )

    @Query("DELETE FROM pending_upload_cleanups WHERE fileId = :fileId")
    suspend fun delete(fileId: String)
}
