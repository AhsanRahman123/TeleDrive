package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * vc251: durable backup-queue control state (single row, id = 1).
 * [paused] survives process death and reopen; only an explicit Resume
 * or Sync now clears it. [healedAt] is set by the first-launch
 * quarantine that dedupes the stale vc250 queue before any network
 * work; [healMessage] is the truthful on-screen summary of that heal.
 */
@Entity(tableName = "backup_queue_state")
data class BackupQueueStateEntity(
    @PrimaryKey val id: Int = 1,
    val paused: Boolean = false,
    val healedAt: Long? = null,
    val healMessage: String? = null,
    /** vc252: set once the stale vc251 queue has been quarantined/healed
     * on first vc252 launch, so reopen never re-heals or re-pauses a
     * queue the user has since resumed. */
    val healedVc252At: Long? = null,
    val updatedAt: Long = 0
)
