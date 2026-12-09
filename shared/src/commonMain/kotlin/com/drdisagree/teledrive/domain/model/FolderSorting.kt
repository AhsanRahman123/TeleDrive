package com.drdisagree.teledrive.domain.model

/**
 * vc226: the folder ordering folder browsing has always used, extracted
 * from FileRepositoryImpl's private copy so Search folder results order
 * by exactly the same rule (report 162). Folders carry a recursive total
 * size; type, backup state and duration fall back to the name while
 * still honouring the chosen direction.
 */
fun List<DriveFolder>.sortedFolders(
    field: FileSortField,
    direction: SortDirection
): List<DriveFolder> {
    val ordered = when (field) {
        FileSortField.DATE_MODIFIED -> sortedBy { it.modifiedAt }
        FileSortField.DATE_ADDED -> sortedBy { it.createdAt }
        FileSortField.SIZE -> sortedBy { it.totalSizeBytes }
        else -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    return if (direction == SortDirection.ASCENDING) ordered else ordered.reversed()
}
