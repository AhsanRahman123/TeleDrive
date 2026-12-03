package com.drdisagree.teledrive.domain.model

data class DriveFile(
    val id: String,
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
    val isHidden: Boolean,
    val isArchived: Boolean,
    val isFavorite: Boolean,
    val isAvailableOffline: Boolean = false,
    val isEncrypted: Boolean,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val trashedAt: Long?,
    val iconFileId: String? = null,
    val createdAt: Long,
    val modifiedAt: Long,
    val addedAt: Long,
    /**
     * vc199: this file's publish is durably parked after a terminal
     * failure — sync skips it until the user resolves it from the file's
     * details (Retry now / Replace from local copy / Remove).
     */
    val publishParked: Boolean = false,
    /** vc199: the recorded reason the parked publish stopped, when any. */
    val lastPublishError: String? = null
) {
    val hasLocalCopy: Boolean get() = localPath != null
    val hasRemoteCopy: Boolean get() = messageId != null && chatId != null
    val isTrashed: Boolean get() = trashedAt != null
    val extension: String get() = name.substringAfterLast('.', "")
}
