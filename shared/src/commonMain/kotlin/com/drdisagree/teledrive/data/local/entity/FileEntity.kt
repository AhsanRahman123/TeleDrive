package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory

@Entity(
    tableName = "files",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        // vc262: every section query filters files by chatId (and usually
        // folderId); without a chatId-leading index each one scanned the
        // whole table, and the recursive folder-count CTEs starved the
        // Room executor so no section painted on a large library.
        Index(value = ["chatId", "folderId"]),
        // vc262: Home aggregates / storage / Trash roots filter
        // chatId + trashedAt.
        Index(value = ["chatId", "trashedAt"]),
        Index("folderId"),
        Index("name"),
        Index("category"),
        Index("backupState"),
        Index("trashedAt"),
        Index("remoteUniqueId"),
        Index(value = ["localPath"], unique = false),
        Index(value = ["contentHash"]),
        Index("pendingPublish")
    ]
)
data class FileEntity(
    @PrimaryKey val id: String,
    val folderId: String?,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory,
    val localPath: String?,
    val contentHash: String?,
    val chatId: Long?,
    val messageId: Long?,
    val remoteFileId: String?,
    val remoteUniqueId: String?,
    val backupState: BackupState,
    val isHidden: Boolean = false,
    val isArchived: Boolean = false,
    val isFavorite: Boolean = false,
    val isAvailableOffline: Boolean = false,
    val isEncrypted: Boolean = false,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val trashedAt: Long? = null,
    val preTrashFolderId: String? = null,
    val pendingPublish: Boolean = false,
    val partCount: Int = 0,
    val iconFileId: String? = null,
    val createdAt: Long,
    val modifiedAt: Long,
    val addedAt: Long,
    val manifestExtra: String? = null,
    val remoteBase: String? = null,
    /** vc189 Note 1: permanent publish failures are counted, never silently dropped. */
    val publishAttempts: Int = 0,
    val lastPublishError: String? = null,
    /**
     * vc199: durable park. A row whose publish failed terminally (the
     * heal/repair corridor's verdict, or the attempt cap reached on a
     * corridor-judged failure, or a vc194 dead-letter) is parked: it stays
     * pending and visible, but automatic drains, the drainer's dead-letter
     * revival fallback and Sync now all skip it. Only an explicit per-file
     * user action (Retry now / Replace from local copy / Remove) or a fresh
     * user edit of the file lifts the park.
     */
    val publishParked: Boolean = false
)
