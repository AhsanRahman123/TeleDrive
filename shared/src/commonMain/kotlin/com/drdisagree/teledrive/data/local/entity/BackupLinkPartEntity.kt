package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * vc250 Backup Drives: one cloned part of a multi-part main-drive file inside a
 * backup channel, mirroring [FilePartEntity] part numbering on the source side.
 */
@Entity(
    tableName = "backup_link_parts",
    primaryKeys = ["sourceFileId", "backupChatId", "partIndex"],
    indices = [Index("backupChatId")]
)
data class BackupLinkPartEntity(
    val sourceFileId: String,
    val backupChatId: Long,
    val partIndex: Int,
    val cloneMessageId: Long? = null,
    val cloneRemoteUniqueId: String? = null
)
