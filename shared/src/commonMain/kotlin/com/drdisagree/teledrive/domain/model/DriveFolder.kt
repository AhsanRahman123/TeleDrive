package com.drdisagree.teledrive.domain.model

data class DriveFolder(
    val id: String,
    val parentId: String?,
    val name: String,
    val isHidden: Boolean,
    val isArchived: Boolean,
    val isFavorite: Boolean,
    val isAvailableOffline: Boolean = false,
    val trashedAt: Long?,
    val createdAt: Long,
    val modifiedAt: Long,
    val fileCount: Int = 0,
    val folderCount: Int = 0,
    /** Recursive total of files.sizeBytes over this folder and all descendants. */
    val totalSizeBytes: Long = 0,
    /** vc224: recursive downloaded-presence over the whole subtree (FolderDao counts). */
    val downloadState: FolderDownloadState = FolderDownloadState.NONE,
    /** vc259: files still uploading into this subtree (0 when settled). */
    val uploadingCount: Int = 0
) {
    val isTrashed: Boolean get() = trashedAt != null
}
