package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * vc252: durable checkpoint for the existing-copy linking scan of one
 * backup channel. The scan pages the backup channel newest-to-oldest
 * (100 documents per page), decodes td1 captions and links copies that
 * already exist instead of re-copying them. [cursorMessageId] is the
 * next page anchor, persisted after every page, so Pause, process
 * death and reopen resume the scan where it stopped — never restart
 * it, never duplicate a link (links are keyed by file+backup).
 * [complete] is true only when the scan provably reached the end of
 * the channel or every main file was linked; until then "behind by"
 * is unproven and the UI must say not-checked / linked-so-far.
 * Light index only: one row per backup channel, no history sync.
 */
@Entity(tableName = "backup_scan_state")
data class BackupScanStateEntity(
    @PrimaryKey val backupChatId: Long,
    val cursorMessageId: Long = 0,
    val scannedCount: Int = 0,
    val complete: Boolean = false,
    val updatedAt: Long = 0
)
