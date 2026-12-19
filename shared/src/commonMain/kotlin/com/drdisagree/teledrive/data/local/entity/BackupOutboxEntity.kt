package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * vc250 Backup Drives: durable queue of backup work (clone/mirror jobs), so
 * process death cannot strand a half-mirrored file. One row per
 * (file, backup channel, job type): re-enqueueing the same job is a no-op.
 * Deletes are never enqueued here; a delete stays inside its own channel.
 */
@Entity(
    tableName = "backup_outbox",
    indices = [
        Index(
            value = ["sourceFileId", "backupChatId", "jobType"],
            unique = true
        ),
        Index("backupChatId"),
        Index("createdAt")
    ]
)
data class BackupOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceFileId: String,
    val backupChatId: Long,
    val jobType: String,
    val createdAt: Long,
    val attempts: Int = 0
) {
    companion object {
        const val JOB_CLONE = "CLONE"
        const val JOB_MIRROR = "MIRROR"
    }
}
