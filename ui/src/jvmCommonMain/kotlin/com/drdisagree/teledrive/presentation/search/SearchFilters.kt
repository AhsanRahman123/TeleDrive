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
 *
 * vc280 (upstream 1.8.0): opened from inside a folder, the search
 * is scoped to that folder's whole subtree instead — the folder he
 * is standing in is the scope he asked for, so it never widens to
 * other drives and never narrows to direct children only.
 */
fun searchFileQuerySpec(
    text: String,
    filters: SearchFilters,
    folderId: String? = null
): FileQuerySpec {
    val named = text.isNotBlank()
    val scoped = folderId != null
    return FileQuerySpec(
        nameQuery = text.takeIf { it.isNotBlank() },
        categories = filters.category?.let { listOf(it) } ?: emptyList(),
        backedUpOnly = filters.backedUpOnly,
        notBackedUpOnly = filters.notBackedUpOnly,
        minSizeBytes = filters.minSizeMb?.let { it.toLong() * 1024 * 1024 },
        folderId = folderId,
        filterByFolder = scoped,
        folderSubtree = scoped,
        showArchived = true,
        showHidden = named || scoped,
        allDrives = named && !scoped,
        sortField = filters.sortField,
        sortDirection = filters.sortDirection
    )
}

/**
 * vc280: is [folderId] inside the search scope? A scoped search
 * lists matching subfolders of the open folder (any depth), never
 * the open folder itself and never folders elsewhere. Unscoped
 * search keeps every match. A parent cycle terminates as
 * out-of-scope instead of hanging the search.
 */
fun folderInSearchScope(
    folderId: String,
    scopeFolderId: String?,
    parentById: Map<String, String?>
): Boolean {
    if (scopeFolderId == null) return true
    if (folderId == scopeFolderId) return false
    val seen = mutableSetOf<String>()
    var cursor: String? = folderId
    while (cursor != null && seen.add(cursor)) {
        val parent = parentById[cursor] ?: return false
        if (parent == scopeFolderId) return true
        cursor = parent
    }
    return false
}

/**
 * vc280 Note 65: whether a search is actually running. Sort is not
 * a search — changing only the sort over a blank query used to mark
 * the screen "searched" and paint a false "No results".
 */
fun searchIsActive(text: String, filters: SearchFilters): Boolean =
    text.isNotBlank() || filters.category != null || filters.backedUpOnly ||
        filters.notBackedUpOnly || filters.minSizeMb != null ||
        filters.fileType != null

/** What the results area may say. LOADING always wins over EMPTY. */
enum class SearchEmptyState { LOADING, IDLE, EMPTY, RESULTS }

/**
 * vc280 Note 65 false-empty fix: while files OR folders for the
 * current query are still loading, zero results is a loading
 * skeleton, never "No results" over files that exist.
 */
fun searchEmptyState(
    searching: Boolean,
    searched: Boolean,
    resultCount: Int,
    folderCount: Int
): SearchEmptyState = when {
    searching -> SearchEmptyState.LOADING
    resultCount > 0 || folderCount > 0 -> SearchEmptyState.RESULTS
    searched -> SearchEmptyState.EMPTY
    else -> SearchEmptyState.IDLE
}

/**
 * vc280 (upstream 1.8.0): the full file-action set a search result
 * carries — the same actions Files offers, so finding a file in
 * search never means walking back to its folder to act on it.
 * Rename and Open-containing-folder are single-file actions; the
 * rest work on any selection size. Copy/Cut arm the same clipboard
 * Files pastes from (Ctrl+V in a folder).
 */
enum class SearchResultAction {
    OPEN_FOLDER, RENAME, COPY, CUT, DOWNLOAD, SHARE, COPY_LINK,
    FAVORITE, OFFLINE, HIDE, ARCHIVE, PROPERTIES, TRASH
}

fun searchResultActions(
    selectionCount: Int,
    hasContainingFolder: Boolean,
    canDownload: Boolean
): List<SearchResultAction> {
    if (selectionCount <= 0) return emptyList()
    return buildList {
        if (selectionCount == 1 && hasContainingFolder) {
            add(SearchResultAction.OPEN_FOLDER)
        }
        if (selectionCount == 1) add(SearchResultAction.RENAME)
        add(SearchResultAction.COPY)
        add(SearchResultAction.CUT)
        if (canDownload) add(SearchResultAction.DOWNLOAD)
        add(SearchResultAction.SHARE)
        add(SearchResultAction.COPY_LINK)
        add(SearchResultAction.FAVORITE)
        add(SearchResultAction.OFFLINE)
        add(SearchResultAction.HIDE)
        add(SearchResultAction.ARCHIVE)
        add(SearchResultAction.PROPERTIES)
        add(SearchResultAction.TRASH)
    }
}
