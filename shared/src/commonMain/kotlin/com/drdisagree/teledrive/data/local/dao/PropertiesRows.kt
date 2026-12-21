package com.drdisagree.teledrive.data.local.dao

import com.drdisagree.teledrive.domain.model.FileCategory

/**
 * vc255 Properties query rows. Every query behind these is an aggregate or
 * a narrow projection with bounded text columns — never SELECT * over a
 * selection (vc253 CursorWindow never-repeat).
 */

/** Projected folder row for Properties (ancestry, location, single item). */
data class FolderPropertiesRow(
    val id: String,
    val parentId: String?,
    val preTrashParentId: String?,
    val name: String,
    val chatId: Long?,
    val trashedAt: Long?,
    val isHidden: Boolean,
    val isArchived: Boolean,
    val isFavorite: Boolean,
    val isAvailableOffline: Boolean,
    val createdAt: Long,
    val modifiedAt: Long
)

/** Recursive aggregate for one selected folder root. */
data class FolderTreeAggregate(
    val rootId: String,
    val fileCount: Long,
    val folderCount: Long,
    val totalBytes: Long,
    val oldestModifiedAt: Long?,
    val newestModifiedAt: Long?
)

/** Projected file row for Properties (content, single item, coverage). */
data class FilePropertiesRow(
    val id: String,
    val folderId: String?,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory,
    val chatId: Long?,
    val trashedAt: Long?,
    val contentHash: String?,
    val partCount: Int,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val createdAt: Long,
    val modifiedAt: Long,
    val addedAt: Long,
    val isHidden: Boolean,
    val isArchived: Boolean,
    val isFavorite: Boolean,
    val isAvailableOffline: Boolean,
    val isEncrypted: Boolean,
    val hasLocalCopy: Boolean
)

/** Category aggregate over a covered file set. */
data class PropertiesCategoryRow(
    val category: FileCategory,
    val fileCount: Long,
    val totalBytes: Long
)

/** Per-drive aggregate over a covered file set, or a whole drive. */
data class PropertiesDriveRow(
    val chatId: Long?,
    val fileCount: Long,
    val totalBytes: Long
)

/** One candidate for the Top 20 tab. */
data class PropertiesTopFileRow(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val category: FileCategory,
    val folderId: String?,
    val chatId: Long?
)

/** Drive title projection. */
data class DriveTitleRow(
    val chatId: Long,
    val title: String
)
