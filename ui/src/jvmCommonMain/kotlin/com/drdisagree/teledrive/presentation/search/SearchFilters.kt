package com.drdisagree.teledrive.presentation.search

import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection

data class SearchFilters(
    val category: FileCategory? = null,
    val backedUpOnly: Boolean = false,
    val notBackedUpOnly: Boolean = false,
    val minSizeMb: Int? = null,
    val sortField: FileSortField = FileSortField.DATE_MODIFIED,
    val sortDirection: SortDirection = SortDirection.DESCENDING,
    /**
     * vc205 (report 84 note 2): the discovered file-type filter — a
     * [fileTypeLabel] value chosen from the section's own generated
     * type list (see FileTypeDiscovery.kt), or null for all types.
     * Never an enum and never a hardcoded list: any type a file can
     * show is a type that can be chosen.
     */
    val fileType: String? = null
)

/**
 * vc279 Note 65: a typed name search spans every drive and hidden
 * folders — "sparkle" said No results while Sparkle was playing
 * from another drive. A category section with no typed query
 * stays on the active drive, whose counts it shows.
 */
fun searchFileQuerySpec(text: String, filters: SearchFilters): FileQuerySpec {
    val named = text.isNotBlank()
    return FileQuerySpec(
        nameQuery = text.takeIf { it.isNotBlank() },
        categories = filters.category?.let { listOf(it) } ?: emptyList(),
        backedUpOnly = filters.backedUpOnly,
        notBackedUpOnly = filters.notBackedUpOnly,
        minSizeBytes = filters.minSizeMb?.let { it.toLong() * 1024 * 1024 },
        showArchived = true,
        showHidden = named,
        allDrives = named,
        sortField = filters.sortField,
        sortDirection = filters.sortDirection
    )
}
