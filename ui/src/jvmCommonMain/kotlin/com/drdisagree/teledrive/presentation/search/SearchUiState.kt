package com.drdisagree.teledrive.presentation.search

import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities

data class SearchUiState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val results: List<DriveFile> = emptyList(),
    val folders: List<DriveFolder> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val selection: Set<String> = emptySet(),
    /**
     * vc205 (report 84 note 2): the file types actually present in the
     * current section (generated from its files, with counts) — the
     * discovery list behind the Type selector. Empty outside the
     * category sections.
     */
    val fileTypes: List<FileTypeCount> = emptyList(),
    /** vc240 item 17: more matches exist than the shown cap. */
    val resultsTruncated: Boolean = false,
    /** vc280: folder this search is scoped to, null = everywhere. */
    val scopeFolderId: String? = null,
    val scopeFolderName: String? = null
) {
    val selectionMode: Boolean get() = selection.isNotEmpty()
    val selectedFiles: List<DriveFile> get() = results.filter { it.id in selection }
    val capabilities: SelectionCapabilities get() = SelectionCapabilities.of(selectedFiles)
    val allSelectedAvailableOffline: Boolean get() = selectionMode && !capabilities.anyNotAvailableOffline
    val soleFolderId: String? get() = selectedFiles.singleOrNull()?.folderId
    val allSelectedFavorite: Boolean
        get() = selectionMode && selectedFiles.all { it.isFavorite }
}
