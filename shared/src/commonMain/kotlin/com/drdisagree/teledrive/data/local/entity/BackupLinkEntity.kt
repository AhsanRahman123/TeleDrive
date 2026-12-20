package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * vc250 Backup Drives: light index row linking one main-drive file to its clone
 * inside one backup channel. The clone itself lives only in Telegram; this row
 * is the whole local record (no full history sync for backup drives).
 * [mirroredBase] is the source state (name/folder/size/hash fingerprint) the
 * clone was last mirrored from, so a changed source is detectable as stale.
 * [state] is a plain string (PENDING/CLONING/DONE/FAILED/ORPHANED) so new
 * states never need a schema change.
 */
@Entity(
    tableName = "backup_links",
    primaryKeys = ["sourceFileId", "backupChatId"],
    indices = [
        Index(value = ["backupChatId", "state"]),
        Index("sourceChatId")
    ]
)
data class BackupLinkEntity(
    val sourceFileId: String,
    val backupChatId: Long,
    val sourceChatId: Long,
    val cloneFileId: String? = null,
    val cloneMessageId: Long? = null,
    val cloneRemoteUniqueId: String? = null,
    val name: String = "",
    val folderPath: String = "",
    val sizeBytes: Long = 0,
    val contentHash: String? = null,
    val mirroredBase: String? = null,
    val state: String = STATE_PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val updatedAt: Long = 0,
    /** vc251: false once Telegram refused a caption edit on the clone
     * ("Message can't be edited" — forwarded by another account). The
     * copy is adopted as-is and its caption is never edited again. */
    @androidx.room.ColumnInfo(defaultValue = "1") val captionEditable: Boolean = true
) {
    companion object {
        const val STATE_PENDING = "PENDING"
        const val STATE_CLONING = "CLONING"
        const val STATE_DONE = "DONE"
        const val STATE_FAILED = "FAILED"
        const val STATE_ORPHANED = "ORPHANED"
    }
}
