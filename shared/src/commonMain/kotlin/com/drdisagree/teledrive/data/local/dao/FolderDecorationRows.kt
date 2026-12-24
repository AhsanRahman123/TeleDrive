package com.drdisagree.teledrive.data.local.dao

/**
 * vc262: lightweight inputs for the one-pass folder decoration
 * (recursive counts / total size / download state / uploading count).
 * The repository accumulates these up the folder tree in memory, so a
 * whole-drive decoration refresh is three indexed aggregate scans —
 * not four recursive CTEs per screen per write.
 */

/** One folder's place in the tree plus its visibility flags. */
data class DecorationFolderRow(
    val id: String,
    val parentId: String?,
    val trashedAt: Long?,
    val isHidden: Boolean,
    val isArchived: Boolean
)

/**
 * Non-trashed files of one chat grouped by containing folder, split
 * by hidden/archived flags so every visibility combination the
 * folder listings use can be derived from the same pass. [folderId]
 * is null for root files (they decorate no folder).
 */
data class DecorationFileAggregate(
    val folderId: String?,
    val visibleFiles: Int,
    val hiddenFiles: Int,
    val archivedFiles: Int,
    val hiddenArchivedFiles: Int,
    val localFiles: Int,
    val totalBytes: Long
) {
    val fileCount: Int
        get() = visibleFiles + hiddenFiles + archivedFiles + hiddenArchivedFiles
}

/** Files still uploading, grouped by their containing folder. */
data class DecorationUploadingAggregate(
    val folderId: String?,
    val uploadingFiles: Int
)
