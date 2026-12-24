package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.AudioGalleryMode
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities

enum class GalleryMediaType {
    ALL,
    PHOTOS,
    VIDEOS,
    AUDIO
}

data class GalleryFilters(
    val mediaType: GalleryMediaType = GalleryMediaType.ALL,
    val searchQuery: String = "",
    val favoritesOnly: Boolean = false,
    val availableOfflineOnly: Boolean = false,
    val backedUpOnly: Boolean = false,
    val notBackedUpOnly: Boolean = false,
    val missingThumbnailOnly: Boolean = false,
    val withThumbnailOnly: Boolean = false,
    val extensionQuery: String = "",
    val minSizeMb: String = "",
    val maxSizeMb: String = "",
    val modifiedAfterDate: String = "",
    val modifiedBeforeDate: String = ""
)

data class GalleryUiState(
    val tab: GalleryTab = GalleryTab.ALL,
    val albums: List<MediaAlbum> = emptyList(),
    /**
     * vc191 Note 6: true once the albums pipeline has emitted at least
     * once. Tracked separately from [loaded] so the media tabs' first
     * emission no longer waits for the whole-library albums load; only
     * the Albums tab gates on this.
     */
    val albumsLoaded: Boolean = false,
    val albumTitle: String? = null,
    val viewMode: ViewMode = ViewMode.GRID,
    val isAlbumView: Boolean = false,
    val gridSize: Int = 3,
    val albumGridSize: Int = 3,
    val loaded: Boolean = false,
    val capabilities: SelectionCapabilities = SelectionCapabilities(),
    val sortField: FileSortField = FileSortField.DATE_MODIFIED,
    val sortDirection: SortDirection = SortDirection.DESCENDING,
    /** vc189 Note 46: the Albums tab's own sort (see AlbumSortField). */
    val albumSortField: AlbumSortField = AlbumSortField.DATE_MODIFIED,
    val albumSortDirection: SortDirection = SortDirection.DESCENDING,
    val filters: GalleryFilters = GalleryFilters(),
    /** vc240: typed query not yet through the debounce (or refreshing). */
    val searching: Boolean = false,
    val selection: Set<String> = emptySet(),
    val albumSelection: Set<String> = emptySet(),
    /** vc263: Audio tab All/Folders mode (persisted, default ALL). */
    val audioMode: AudioGalleryMode = AudioGalleryMode.ALL,
    /** vc263: nested audio folder tree; decoupled load like albums. */
    val audioTree: AudioFolderTree? = null,
    val audioFoldersLoaded: Boolean = false,
    val audioFolderSortField: AlbumSortField = AlbumSortField.DATE_MODIFIED,
    val audioFolderSortDirection: SortDirection = SortDirection.DESCENDING,
    /** vc263: true inside Route.GalleryAudioFolder. */
    val isAudioFolderView: Boolean = false,
    val audioFolderId: String? = null
) {
    val selectionCount: Int get() = selection.size + albumSelection.size
    val selectionMode: Boolean get() = selectionCount > 0
    val allSelectedFavorite: Boolean get() = selectionMode && !capabilities.anyUnfavorited
    val allSelectedAvailableOffline: Boolean get() = selectionMode && !capabilities.anyNotAvailableOffline
    val hasActiveFilters: Boolean get() =
        filters.mediaType != GalleryMediaType.ALL ||
                filters.searchQuery.isNotBlank() ||
                filters.favoritesOnly ||
                filters.availableOfflineOnly ||
                filters.backedUpOnly ||
                filters.notBackedUpOnly ||
                filters.missingThumbnailOnly ||
                filters.withThumbnailOnly ||
                filters.extensionQuery.isNotBlank() ||
                filters.minSizeMb.isNotBlank() ||
                filters.maxSizeMb.isNotBlank() ||
                filters.modifiedAfterDate.isNotBlank() ||
                filters.modifiedBeforeDate.isNotBlank()
}
