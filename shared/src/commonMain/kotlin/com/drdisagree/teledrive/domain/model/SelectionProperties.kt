package com.drdisagree.teledrive.domain.model

/**
 * vc255: universal Properties for any selection (Solid Explorer behaviour
 * parity, clean-room from Pranto's recording 2026-12-21). Every number here
 * is counted from the local index; nothing is estimated and a split file's
 * logical [DriveFile.sizeBytes] is counted once, never per part.
 *
 * Counting rules, decided once for every surface:
 * - A selected folder covers its whole subtree. A selected file inside a
 *   selected folder, and a selected folder inside another selected folder,
 *   are counted once in the totals (the Content tab still lists every
 *   selected item with its own recursive size, like Solid).
 * - A live (non-trashed) folder's contents exclude trashed descendants —
 *   they are in Trash, not in the folder — matching the folder size the
 *   Files list already shows. A trashed folder covers its trashed subtree,
 *   so Properties in Trash tells the truth about what is in there.
 * - Hidden and archived descendants count: they are in the folder, only
 *   filtered out of some views.
 * - Zero-byte files count as files with 0 bytes.
 */

/** File-types tab buckets. Audio is its own bucket: the index knows it. */
enum class PropertiesTypeBucket(val label: String) {
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives"),
    OTHER("Other");

    companion object {
        fun of(category: FileCategory): PropertiesTypeBucket = when (category) {
            FileCategory.IMAGE -> IMAGES
            FileCategory.VIDEO -> VIDEOS
            FileCategory.AUDIO -> AUDIO
            FileCategory.DOCUMENT -> DOCUMENTS
            FileCategory.ARCHIVE -> ARCHIVES
            FileCategory.OTHER -> OTHER
        }
    }
}

/** One selected item on the Content tab, sorted by size descending. */
data class PropertiesContentItem(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    /** Recursive file count for a folder; 1 for a file. */
    val fileCount: Long,
    /** Recursive folder count including the folder itself; 0 for a file. */
    val folderCount: Long,
    val sizeBytes: Long,
    val category: FileCategory?
)

data class PropertiesTypeSlice(
    val bucket: PropertiesTypeBucket,
    val fileCount: Long,
    val sizeBytes: Long
)

/** One of the largest individual files inside the selection (Top 20 tab). */
data class PropertiesTopFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val category: FileCategory,
    /** Drive + folder path of the file, when it could be resolved. */
    val location: String?
)

/**
 * The selection's share of one drive. [driveTotalBytes] is the whole drive's
 * non-trashed indexed size, so the donut can show selection vs rest of
 * drive honestly — there is no phone free-space number in a cloud drive.
 */
data class PropertiesDriveSlice(
    val chatId: Long?,
    val driveName: String,
    val selectedBytes: Long,
    val selectedFiles: Long,
    val driveTotalBytes: Long,
    val driveTotalFiles: Long
)

/** Extra truthful detail when exactly one item is selected. */
data class SingleItemProperties(
    val name: String,
    val isFolder: Boolean,
    val mimeType: String?,
    val category: FileCategory?,
    val sizeBytes: Long,
    val createdAt: Long,
    val modifiedAt: Long,
    val addedAt: Long?,
    /** Recorded content hash, or null when none was ever recorded. */
    val contentHash: String?,
    /** Split-file part count; 0 or 1 means a single Telegram message. */
    val partCount: Int,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val isFavorite: Boolean,
    val isHidden: Boolean,
    val isArchived: Boolean,
    val isAvailableOffline: Boolean,
    val isEncrypted: Boolean,
    val hasLocalCopy: Boolean,
    val trashedAt: Long?
)

data class SelectionProperties(
    /** Items the user selected (files + folders), as tapped. */
    val selectedCount: Int,
    val selectedFiles: Int,
    val selectedFolders: Int,
    /** Selected ids that no longer exist in the index (deleted mid-selection). */
    val missingCount: Int,
    val totalBytes: Long,
    /** Every file the selection covers, recursively, counted once. */
    val recursiveFiles: Long,
    /** Selected folders plus every descendant folder, counted once. */
    val recursiveFolders: Long,
    val content: List<PropertiesContentItem>,
    val types: List<PropertiesTypeSlice>,
    val topFiles: List<PropertiesTopFile>,
    val drives: List<PropertiesDriveSlice>,
    /** "Drive 1 / Movies" when one place, "Multiple locations" when not. */
    val locationLabel: String,
    /** Parent folder name when every selected item shares one, else null. */
    val parentLabel: String?,
    val oldestModifiedAt: Long?,
    val newestModifiedAt: Long?,
    val single: SingleItemProperties?,
    /**
     * vc256: true when the selection covers trashed items. Drive totals
     * count non-trashed bytes only, so a trashed selection divided by a
     * live drive total lies (vc255 Trash donut could read 100%, rest 0).
     * Such selections use the file-type share donut instead.
     */
    val includesTrashed: Boolean = false
) {
    /** True when the donut can honestly show selection vs rest of one drive. */
    val singleDrive: PropertiesDriveSlice?
        get() = if (includesTrashed) {
            null
        } else {
            drives.singleOrNull()?.takeIf { it.driveTotalBytes > 0 }
        }
}

/**
 * Honest whole-percent label: a real share under 1% reads "<1%", a share
 * that is not everything never rounds up to "100%", and 0 of something
 * reads "0%". Each label is true on its own; they may not sum to 100.
 */
fun propertiesPercentLabel(part: Long, total: Long): String {
    if (total <= 0L || part <= 0L) return "0%"
    if (part >= total) return "100%"
    val percent = part.toDouble() * 100.0 / total.toDouble()
    if (percent < 1.0) return "<1%"
    val rounded = kotlin.math.round(percent).toInt()
    return "${rounded.coerceIn(1, 99)}%"
}

/** Exact byte count with thousands separators, e.g. 115,719,401. */
fun propertiesExactBytes(bytes: Long): String {
    val digits = bytes.toString()
    val sign = if (digits.startsWith("-")) "-" else ""
    val body = digits.removePrefix("-")
    val grouped = body.reversed().chunked(3).joinToString(",").reversed()
    return sign + grouped
}
