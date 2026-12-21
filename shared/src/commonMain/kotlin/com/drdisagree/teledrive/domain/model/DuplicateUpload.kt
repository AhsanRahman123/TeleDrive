package com.drdisagree.teledrive.domain.model

/**
 * vc255 P0 (Pranto 2026-12-21 13:22): an upload that duplicates a file
 * already in the target drive must never be silently skipped, copied
 * instead, or revived from Trash. Detection is exact — same size and same
 * SHA-256 as a live indexed file with a remote copy in the target drive
 * (or a trashed copy with the same name, size and hash) — and the user
 * chooses once per batch: upload anyway, skip the duplicates, or cancel.
 */

/** An existing drive file whose content matches a file being uploaded. */
data class DuplicateMatch(
    val existing: DriveFile,
    /** "Pranto Drive 2 / Anime / Season 1" — where the existing copy lives. */
    val location: String,
    /** True when the only match is in Trash (it used to be silently revived). */
    val trashed: Boolean
)

/** One duplicate inside an upload batch, for the choice sheet. */
data class DuplicateUploadItem(
    /** Index into the batch's source list. */
    val sourceIndex: Int,
    val fileName: String,
    val sizeBytes: Long,
    /** Folder inside the picked batch this file belongs to, "" at the top. */
    val relativeFolder: String,
    /** Where the existing copy lives, or the earlier batch file it repeats. */
    val existingLocation: String,
    /** Existing copy's folder, for tap-to-open; null for batch repeats. */
    val existingFolderId: String?,
    val existingInTrash: Boolean,
    /** True when this repeats an earlier file in the same batch. */
    val repeatsBatchFile: Boolean
)

enum class DuplicateUploadChoice {
    /** Keep both: every duplicate uploads as its own file in the target. */
    UPLOAD_ANYWAY,

    /** Upload only the non-duplicates. */
    SKIP_DUPLICATES,

    /** Upload nothing from this batch. */
    CANCEL
}
