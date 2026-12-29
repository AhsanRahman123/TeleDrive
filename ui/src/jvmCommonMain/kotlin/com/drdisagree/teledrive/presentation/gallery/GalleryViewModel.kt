package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.files.DeleteConsentRequest
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.batchSummaryUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueSummaryOrNull
import com.drdisagree.teledrive.presentation.common.batchSkipReasonText
import com.drdisagree.teledrive.presentation.common.batchSummaryMessage
import com.drdisagree.teledrive.presentation.common.toUiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.core.common.AppResult
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_cut_count
import com.drdisagree.teledrive.resources.files_share_needs_local
import com.drdisagree.teledrive.resources.files_kept_offline_copies
import com.drdisagree.teledrive.resources.files_removed_local_copies
import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.AudioGalleryMode
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFilePath
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.CopyLinksRequest
import com.drdisagree.teledrive.presentation.files.ShareRequest
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.ListPosition
import com.drdisagree.teledrive.presentation.components.GridZoomLevel
import com.drdisagree.teledrive.presentation.components.extremesFillIds
import com.drdisagree.teledrive.presentation.components.MAX_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.MIN_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities
import com.drdisagree.teledrive.presentation.components.planCopyLinks
import com.drdisagree.teledrive.presentation.components.planSelectionShare
import com.drdisagree.teledrive.presentation.components.zoomedIn
import com.drdisagree.teledrive.presentation.components.zoomedOut
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private const val BYTES_PER_MEGABYTE = 1024L * 1024L

/** vc240 item 17: nonblank size text that is not a non-negative number. */
internal fun gallerySizeInputInvalid(value: String): Boolean =
    value.isNotBlank() && (value.trim().toLongOrNull()?.let { it < 0 } ?: true)

/** vc240 item 17: nonblank date text that is not YYYY-MM-DD. */
internal fun galleryDateInputInvalid(value: String): Boolean =
    value.isNotBlank() &&
        runCatching { java.time.LocalDate.parse(value.trim()) }.isFailure

private fun String.toSizeBytes(): Long? = trim().toLongOrNull()
    ?.takeIf { it >= 0L }
    ?.coerceAtMost(Long.MAX_VALUE / BYTES_PER_MEGABYTE)
    ?.times(BYTES_PER_MEGABYTE)

private fun String.toStartOfDayMillis(): Long? = trim().takeIf { it.isNotEmpty() }
    ?.let { value ->
        runCatching {
            java.time.LocalDate.parse(value)
                .atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

private fun String.toEndOfDayMillis(): Long? = trim().takeIf { it.isNotEmpty() }
    ?.let { value ->
        runCatching {
            java.time.LocalDate.parse(value).plusDays(1)
                .atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli() - 1L
        }.getOrNull()
    }

private data class GalleryBrowseState(
    val tab: GalleryTab,
    val sortField: FileSortField,
    val sortDirection: SortDirection,
    val filters: GalleryFilters,
    val searching: Boolean = false
)

/** vc191 Note 6: the albums slice of uiState, decoupled from its load. */
private data class GalleryAudioState(
    val tree: AudioFolderTree?,
    val loaded: Boolean,
    val mode: AudioGalleryMode,
    val sort: Pair<AlbumSortField, SortDirection>
)

private data class GalleryAlbumsState(
    val albums: List<MediaAlbum>,
    val albumsLoaded: Boolean,
    val viewMode: com.drdisagree.teledrive.domain.model.ViewMode,
    val albumSortField: AlbumSortField,
    val albumSortDirection: SortDirection
)

/**
 * The categories a gallery listing may show: the tab's category set intersected
 * with the album media-type filter's set. With the filter at
 * [GalleryMediaType.ALL] this is exactly the tab behaviour that predates the
 * filter, so the root Gallery is unchanged; inside an album (tab stuck at
 * [GalleryTab.ALL]) PHOTOS narrows to images and VIDEOS to videos.
 *
 * Note 37: the AUDIO tab is a first-class media section beside PHOTOS/VIDEOS,
 * populated with [FileCategory.AUDIO] only. The ALL/ALBUMS base set stays
 * images+videos, so the root All listing is byte-identical to before. Inside
 * an album the tab is stuck at the untyped ALL, so a chosen media-type filter
 * decides on its own there — that is what lets the album view's Audio chip
 * list the folder's audio files (the folder view for audios) even though the
 * base set is images+videos. On a typed tab (PHOTOS/VIDEOS/AUDIO) the two
 * sets still intersect, so a conflicting filter narrows to nothing.
 */
/**
 * vc190 Note 2: the tab a Gallery destination opens on, parsed from
 * [Route.Gallery.tab] (a [GalleryTab] name, as written by the Home
 * Photos/Videos tiles). Null, blank or unknown names fall back to
 * [GalleryTab.ALL] — the plain Gallery (bottom bar / rail, which passes no
 * tab) therefore keeps landing on All, exactly as before. This is only the
 * seed: once landed, the user can still switch tabs freely via
 * [GalleryViewModel.setTab].
 */
fun galleryTabFromRouteName(name: String?): GalleryTab =
    GalleryTab.entries.firstOrNull { it.name == name } ?: GalleryTab.ALL

/** The search debounce every non-initial Gallery query/filter change pays. */
const val GALLERY_SEARCH_DEBOUNCE_MS: Long = 250L

/**
 * vc191 Note 6: the debounce a search-query value pays before it may drive
 * a load. The construction-time initial query is statically known to be
 * blank, so it pays nothing — charging it the typing debounce put a hard
 * 250 ms floor under every Gallery landing (D-tile-delay.md, seam 5).
 * Every typed (non-blank) value pays the full typing debounce, exactly as
 * before; clearing back to blank applies at once.
 */
fun gallerySearchDebounceMillis(query: String): Long =
    if (query.isEmpty()) 0L else GALLERY_SEARCH_DEBOUNCE_MS

/**
 * vc191 Note 6: the debounce a (query-stripped) filter set pays. The
 * construction-time initial value is the default [GalleryFilters], so it
 * pays nothing (same landing floor as [gallerySearchDebounceMillis]); any
 * user-changed filter set pays the full debounce, exactly as before.
 */
fun galleryFilterDebounceMillis(filters: GalleryFilters): Long =
    if (filters == GalleryFilters()) 0L else GALLERY_SEARCH_DEBOUNCE_MS

/**
 * vc191 Note 6: the [GalleryUiState] a fresh Gallery entry shows before
 * its first combined emission — it already carries the tab the ViewModel
 * was seeded with (vc190), so the first frame's tab selector shows the
 * requested tab selected instead of flashing All. `loaded` and
 * `albumsLoaded` stay false: the content area keeps its honest loading
 * state until the corresponding load actually lands.
 */
fun galleryInitialUiState(
    tab: GalleryTab,
    isAlbumView: Boolean,
    albumTitle: String?
): GalleryUiState = GalleryUiState(
    tab = tab,
    isAlbumView = isAlbumView,
    albumTitle = albumTitle
)

fun mediaCategories(tab: GalleryTab, mediaType: GalleryMediaType): List<FileCategory> {
    val tabCategories = when (tab) {
        GalleryTab.PHOTOS -> listOf(FileCategory.IMAGE)
        GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
        GalleryTab.AUDIO -> listOf(FileCategory.AUDIO)
        else -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
    }
    val mediaTypeCategories = when (mediaType) {
        GalleryMediaType.PHOTOS -> listOf(FileCategory.IMAGE)
        GalleryMediaType.VIDEOS -> listOf(FileCategory.VIDEO)
        GalleryMediaType.AUDIO -> listOf(FileCategory.AUDIO)
        // ALL must contain every category any tab can show, AUDIO included,
        // or the intersection below would empty that tab's listing.
        GalleryMediaType.ALL -> listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO)
    }
    return if (mediaType != GalleryMediaType.ALL &&
        (tab == GalleryTab.ALL || tab == GalleryTab.ALBUMS)
    ) {
        mediaTypeCategories
    } else {
        tabCategories.filter { it in mediaTypeCategories }
    }
}

/**
 * vc235 item 12 + vc238 item 6: the categories a viewer QUEUE opened from
 * Gallery may walk — exactly the listing it came from. Album-All lists
 * image+video (audio only under its chip), so its queue is image+video
 * too; the vc235 image+audio+video album queue walked onto audio files
 * the listing never showed. A single-type section stays single-type; a
 * media-type chip narrows either. Never empty for a real section, so the
 * queue scope can never be lost to the old "empty means everything".
 */
fun galleryQueueCategories(
    tab: GalleryTab,
    mediaType: GalleryMediaType,
    isAlbumView: Boolean
): List<FileCategory> {
    // Pranto 2026-12-24: Albums is viewing photos/videos only — audio is
    // hidden there even in a mixed folder, whatever chip state survives.
    if (isAlbumView) return when (mediaType) {
        GalleryMediaType.PHOTOS -> listOf(FileCategory.IMAGE)
        GalleryMediaType.VIDEOS -> listOf(FileCategory.VIDEO)
        else -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
    }
    if (mediaType != GalleryMediaType.ALL) {
        return mediaCategories(tab, mediaType)
            .ifEmpty { listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO) }
    }
    return when {
        tab == GalleryTab.PHOTOS -> listOf(FileCategory.IMAGE)
        tab == GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
        tab == GalleryTab.AUDIO -> listOf(FileCategory.AUDIO)
        else -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
    }
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class GalleryViewModel(
    savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val cacheRepository: CacheRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val syncRepository: SyncRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard
) : ViewModel() {

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()

    private val _copyLinksRequests = MutableSharedFlow<CopyLinksRequest>(extraBufferCapacity = 2)
    val copyLinksRequests = _copyLinksRequests.asSharedFlow()

    private val _deleteConsentRequests = MutableSharedFlow<DeleteConsentRequest>(extraBufferCapacity = 1)
    val deleteConsentRequests = _deleteConsentRequests.asSharedFlow()
    private var pendingLocalCopyIds: List<String> = emptyList()

    private val _infoTarget = MutableStateFlow<DriveFile?>(null)
    val infoTarget: StateFlow<DriveFile?> = _infoTarget.asStateFlow()
    private val _infoFolderPath = MutableStateFlow<String?>(null)
    val infoFolderPath: StateFlow<String?> = _infoFolderPath.asStateFlow()
    // Location labels are cached per folder id, but a cached path goes stale the moment any
    // folder on the path is renamed or moved (C4). The cache is therefore cleared whenever
    // the folder structure (id -> name/parent) changes — see the collector in init — and is
    // concurrent + size-capped so it can neither corrupt nor grow without bound.
    private val folderPathCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun cacheFolderPath(folderId: String, path: String) {
        if (folderPathCache.size >= MAX_FOLDER_PATH_CACHE_ENTRIES) folderPathCache.clear()
        folderPathCache[folderId] = path
    }

    suspend fun folderPathLabel(folderId: String?): String {
        if (folderId == null) return "Drive root"
        folderPathCache[folderId]?.let { return it }
        return folderPathFor(folderId).orEmpty().ifBlank { "Unknown folder" }
            .also { cacheFolderPath(folderId, it) }
    }

    private suspend fun folderPathFor(folderId: String?): String? {
        if (folderId == null) return DriveFilePath.ROOT_LABEL
        folderPathCache[folderId]?.let { return it }
        // vc191 S2: the walk itself is the shared pure derivation
        // (DriveFilePath) over the library's folder rows, so Gallery, Files
        // and the viewers all derive the same path for the same file.
        val foldersById = fileRepository.observeAllFolders().first().associateBy { it.id }
        return DriveFilePath.folderPath(folderId, foldersById)
            ?.also { cacheFolderPath(folderId, it) }
    }

    /**
     * Albums are one row per folder, shown flat with no parent context, so two
     * different folders that share a name (an "Instagram" under two different
     * parents, say) are indistinguishable in the list. When a display name
     * repeats, attach the parent folder's path so they can be told apart.
     * Nothing is merged here: same-named folders under different parents are
     * legitimate, and only the sync-time merger converges same-parent
     * duplicates, where a merge is provably safe.
     */
    private suspend fun labelDuplicateAlbums(albums: List<MediaAlbum>): List<MediaAlbum> {
        val counts = albums.groupingBy { duplicateAlbumKey(it.name) }.eachCount()
        if (counts.values.none { it > 1 }) return albums
        // vc262: one folder-table read for every duplicate, not one
        // whole-table read (plus a folder lookup) per duplicate album
        // — that gated the Albums tab on a large library.
        val foldersById = fileRepository.observeAllFolders().first().associateBy { it.id }
        return albums.map { album ->
            if ((counts[duplicateAlbumKey(album.name)] ?: 0) < 2) return@map album
            val parentId = album.folderId?.let { foldersById[it]?.parentId }
            val label = when {
                parentId == null -> "Drive root"
                else -> DriveFilePath.folderPath(parentId, foldersById)
                    .orEmpty().ifBlank { "Unknown folder" }
            }
            album.copy(locationLabel = label)
        }
    }

    /**
     * vc189 Note 48: resolve each album's cover item (its first item, chosen
     * by the albums query) to its full file row, so AlbumCard can render the
     * cover through the shared FileThumbnail path — the same eligibility,
     * on-demand generation and change-notifier recovery an item tile gets —
     * instead of a cover-only loader that can sit on a placeholder where the
     * item itself would render. Albums whose cover row cannot be resolved
     * keep a null coverFile and the tile falls back to the id-based loader.
     */
    // vc278 Note 72: covers whose thumbnail is missing are queued
    // once per cover set, so album tiles get real thumbs from the
    // parallel queue instead of sitting on generic icons until the
    // album is opened. ThumbnailChangeNotifier repaints the tile.
    private var queuedCoverIds: Set<String> = emptySet()

    private suspend fun attachCoverFiles(albums: List<MediaAlbum>): List<MediaAlbum> {
        val coverIds = albums.mapNotNull { it.coverFileId }.distinct()
        if (coverIds.isEmpty()) return albums
        val unqueued = coverIds.filter { it !in queuedCoverIds }
        if (unqueued.isNotEmpty()) {
            queuedCoverIds = queuedCoverIds + unqueued
            runCatching { cacheRepository.generateThumbnails(unqueued) }
        }
        val coversById = fileRepository.getFiles(coverIds).associateBy { it.id }
        if (coversById.isEmpty()) return albums
        return albums.map { album ->
            val cover = album.coverFileId?.let { coversById[it] }
            if (cover == null) album else album.copy(coverFile = cover)
        }
    }

    private fun duplicateAlbumKey(name: String?): String =
        name?.trim()?.lowercase().orEmpty()

    private fun report(error: AppError) {
        _messages.tryEmit(error.toUiText())
    }

    private fun AppResult<*>.reportFailure() {
        if (this is AppResult.Failure) report(error)
    }

    private val route: Route.GalleryAlbum? = runCatching {
        savedStateHandle.toRoute<Route.GalleryAlbum>()
    }.getOrNull()

    // vc190 Note 2: beside the album read above, the plain Gallery route
    // carries the tab the Home Photos/Videos tiles asked for. Seeding the
    // tab flow here (not from a screen effect) means the very first frame
    // already shows the requested tab — no All -> Photos/Videos flip. On an
    // album entry this parse yields no tab (GalleryAlbum has no tab
    // argument), and the album view keeps its stuck-at-ALL assumption.
    private val galleryRoute: Route.Gallery? = runCatching {
        savedStateHandle.toRoute<Route.Gallery>()
    }.getOrNull()

    private val albumFolderId: String? = route?.folderId
    private val isAlbumView: Boolean = route != null

    // vc263: the audio folder route (never GalleryAlbum — see Route docs).
    private val audioRoute: Route.GalleryAudioFolder? = runCatching {
        savedStateHandle.toRoute<Route.GalleryAudioFolder>()
    }.getOrNull()
    private val isAudioFolderView: Boolean = audioRoute != null
    private val audioFolderId: String? = audioRoute?.audioFolderId
    /** Folder the media spec is scoped to (album or audio folder). */
    private val scopedFolderId: String? =
        if (isAudioFolderView) audioFolderId else albumFolderId
    private val isFolderScopedView: Boolean = isAlbumView || isAudioFolderView

    /**
     * Bug-hunt H4: the explicitly opened folder itself. Hidden /
     * archived contents are shown ONLY when this folder is itself
     * hidden / archived (a dot folder opened on purpose, the
     * false-empty cause) — never blanket in every album/audio
     * folder, which leaked hidden/archived material into normal
     * listings and queues. Normal Albums/Audio listings are
     * unchanged; separation (Albums photos/videos, Audio songs)
     * is untouched. Same rule FilesViewModel already uses.
     */
    private val scopedFolder: Flow<DriveFolder?> =
        scopedFolderId?.let { fileRepository.observeFolder(it) }
            ?: flowOf(null)

    private val tab = MutableStateFlow(
        when {
            isAlbumView -> GalleryTab.ALL
            isAudioFolderView -> GalleryTab.AUDIO
            else -> galleryTabFromRouteName(galleryRoute?.tab)
        }
    )
    private val sort = settingsRepository.preferences
        .map { it.gallerySortField to it.gallerySortDirection }
        .distinctUntilChanged()
    // vc189 Note 46: the Albums tab has its own sort state (its field set
    // includes the albums-only ITEM_COUNT), persisted separately from the
    // gallery media sort above.
    private val albumSort = settingsRepository.preferences
        .map { it.albumSortField to it.albumSortDirection }
        .distinctUntilChanged()
    private val filters = MutableStateFlow(GalleryFilters())

    /**
     * vc233: whether he has put the Gallery header stack away with the
     * strip under it. Persisted like the gallery sort/view mode, so the
     * choice holds across leaving and returning to Gallery (bottom-bar
     * navigation pops the Gallery entry, so in-memory state would not)
     * and across app restarts. Null until the stored value loads — the
     * screen applies that first value without animating. Only
     * [setGalleryHeaderCollapsed] (the strip tap) ever changes it;
     * scrolling, tab switches and content state have no say.
     */
    val galleryHeaderCollapsed: StateFlow<Boolean?> = settingsRepository.preferences
        .map { it.galleryHeaderCollapsed }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setGalleryHeaderCollapsed(collapsed: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(galleryHeaderCollapsed = collapsed) }
        }
    }

    // Pinch zoom is a temporary, in-session adjustment only. The persisted Settings values
    // (galleryGridSize / albumGridSize) stay the single source of truth for the column counts:
    // a pinch records an override here instead of rewriting the setting, and any later
    // Settings change clears the override so the new value applies immediately.
    private val mediaZoomOverride = MutableStateFlow<Int?>(null)
    private val albumZoomOverride = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            settingsRepository.preferences
                .map { it.galleryGridSize }
                .distinctUntilChanged()
                .collect { mediaZoomOverride.value = null }
        }
        viewModelScope.launch {
            settingsRepository.preferences
                .map { it.albumGridSize }
                .distinctUntilChanged()
                .collect { albumZoomOverride.value = null }
        }
        // C4: folder location labels must follow renames/moves immediately, not at the
        // next process restart. Any change to the folder structure invalidates the
        // cached paths; unchanged emissions are filtered out by the signature.
        viewModelScope.launch {
            fileRepository.observeAllFolders()
                .map { folders ->
                    folders.mapTo(HashSet()) { Triple(it.id, it.name, it.parentId) }
                }
                .distinctUntilChanged()
                .collect { folderPathCache.clear() }
        }
    }

    private val effectiveGridSizes: Flow<Pair<Int, Int>> = combine(
        settingsRepository.preferences
            .map { it.galleryGridSize to it.albumGridSize }
            .distinctUntilChanged(),
        mediaZoomOverride,
        albumZoomOverride
    ) { persisted, mediaOverride, albumOverride ->
        (mediaOverride ?: persisted.first) to (albumOverride ?: persisted.second)
    }
    // vc191 Note 6: the debounce timeout is per-value — the known initial
    // values (blank query / default filters) emit immediately, so a fresh
    // Gallery entry starts its first load at once; typed changes keep the
    // full 250 ms debounce (see gallerySearchDebounceMillis /
    // galleryFilterDebounceMillis).
    private val debouncedQuery = filters
        .map { it.searchQuery }
        .debounce { gallerySearchDebounceMillis(it).milliseconds }
        .distinctUntilChanged()
    private val filterOptions = filters
        .map { it.copy(searchQuery = "") }
        .distinctUntilChanged()
        .debounce { galleryFilterDebounceMillis(it).milliseconds }

    val listPosition = ListPosition(savedStateHandle)

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val albumSelection = MutableStateFlow<Set<String>>(emptySet())
    private val _selectionModeEnabled = MutableStateFlow(false)
    val selectionModeEnabled: StateFlow<Boolean> = _selectionModeEnabled.asStateFlow()
    private var rangeBase: Set<String>? = null
    private var albumRangeBase: Set<String>? = null
    private val _allSelected = MutableStateFlow(false)
    val allSelected: StateFlow<Boolean> = _allSelected.asStateFlow()

    private val spec: Flow<FileQuerySpec> = combine(
        tab,
        sort,
        debouncedQuery,
        filterOptions,
        scopedFolder
    ) { currentTab, (field, direction), query, currentFilters, folder ->
        // vc263: inside an audio folder the listing is that folder's direct
        // songs only; favourite/offline/advanced filters live in All view.
        // vc265: a non-blank query in an audio context is a Files-style
        // GLOBAL song search (name substring across every folder), exactly
        // like Files search scoped to AUDIO. Before this, Folders-root
        // search matched folder names only and inside-folder search saw
        // only that folder's direct songs, so a song in a subfolder or
        // another folder was unfindable from Gallery Audio. Clearing the
        // query returns to the folder/root listing untouched.
        val audioSearch = query.isNotBlank() &&
            (isAudioFolderView || currentTab == GalleryTab.AUDIO)
        val f = if (isAudioFolderView) GalleryFilters() else currentFilters
        FileQuerySpec(
            folderId = if (audioSearch) null else scopedFolderId,
            filterByFolder = isFolderScopedView && !audioSearch,
            categories = if (isAudioFolderView || audioSearch) {
                listOf(FileCategory.AUDIO)
            } else if (isAlbumView) {
                // Albums viewing only: mixed folder shows photos/videos.
                mediaCategories(currentTab, currentFilters.mediaType)
                    .filter { it != FileCategory.AUDIO }
                    .ifEmpty { listOf(FileCategory.IMAGE, FileCategory.VIDEO) }
            } else {
                mediaCategories(currentTab, currentFilters.mediaType)
            },
            nameQuery = query.takeIf { it.isNotBlank() },
            favoritesOnly = f.favoritesOnly,
            availableOfflineOnly = f.availableOfflineOnly,
            backedUpOnly = f.backedUpOnly,
            notBackedUpOnly = f.notBackedUpOnly,
            missingThumbnailOnly = f.missingThumbnailOnly,
            withThumbnailOnly = f.withThumbnailOnly,
            extension = f.extensionQuery.trim().removePrefix(".")
                .takeIf { it.isNotBlank() },
            minSizeBytes = f.minSizeMb.toSizeBytes(),
            maxSizeBytes = f.maxSizeMb.toSizeBytes(),
            modifiedAfter = f.modifiedAfterDate.toStartOfDayMillis(),
            modifiedBefore = f.modifiedBeforeDate.toEndOfDayMillis(),
            // Bug-hunt H4: only the opened folder's OWN hidden /
            // archived state unhides its contents; a normal album
            // or audio folder listing is exactly as before, and
            // global audio search keeps Files-search hidden rules.
            showHidden = folder?.isHidden == true && !audioSearch,
            showArchived = folder?.isArchived == true && !audioSearch,
            sortField = field,
            sortDirection = direction
        )
    }.distinctUntilChanged()

    private val albums: Flow<List<MediaAlbum>> = combine(debouncedQuery, albumSort) { query, sortValue ->
        query to sortValue
    }.flatMapLatest { (query, sortValue) ->
        if (isFolderScopedView) {
            flowOf(emptyList())
        } else {
            // vc263 clarification: Albums = photos/videos viewing only.
            // Audio-only folders never appear here; mixed folders count
            // and cover from photos/videos alone.
            fileRepository.observeAlbums(
                showHidden = false,
                showArchived = false,
                categories = listOf(FileCategory.IMAGE, FileCategory.VIDEO)
            ).map { rows ->
                // Sorting applies to whatever rows the albums query emits
                // (Note 45's per-section empty-album hiding composes: it
                // only narrows the visible set this sort then orders).
                val filtered = rows.filter { album ->
                    query.isBlank() || album.name?.contains(query, ignoreCase = true) == true
                }
                attachCoverFiles(labelDuplicateAlbums(sortAlbums(filtered, sortValue.first, sortValue.second)))
            }
        }
    }

    // vc191 Note 6: albums are collected into holders that emit immediately
    // (empty / not-loaded), instead of feeding uiState's combine directly.
    // The albums pipeline — a whole-library GROUP BY plus per-album cover
    // resolution — was the slowest input to that combine, so `loaded`
    // (and with it the Photos/Videos landing) waited on work those tabs
    // never display. The Albums tab now gates on albumsLoaded alone and
    // keeps showing its loading state until the first albums emission.
    private val albumsState = MutableStateFlow<List<MediaAlbum>>(emptyList())
    private val albumsLoaded = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            albums.collect { rows ->
                albumsState.value = rows
                albumsLoaded.value = true
            }
        }
    }

    // vc263 Audio Folders: persisted mode + own sort, and a decoupled tree
    // pipeline (same lesson as albumsLoaded: the whole-library AUDIO
    // aggregate + folder structure never gate media first paint). Active
    // only in Folders mode / inside an audio folder, so All view pays
    // nothing. First emission carries direct counts; subtree decoration
    // merges in the second, off the paint path on Default.
    private val audioModePref = settingsRepository.preferences
        .map { it.audioGalleryMode }.distinctUntilChanged()
    private val audioFolderSort = settingsRepository.preferences
        .map { it.audioFolderSortField to it.audioFolderSortDirection }
        .distinctUntilChanged()
    private val audioTreeState = MutableStateFlow<AudioFolderTree?>(null)
    private val audioFoldersLoaded = MutableStateFlow(false)

    private val audioTreeFlow: Flow<AudioFolderTree?> = combine(
        tab, audioModePref
    ) { currentTab, mode ->
        isAudioFolderView ||
            (currentTab == GalleryTab.AUDIO && mode == AudioGalleryMode.FOLDERS)
    }.distinctUntilChanged().flatMapLatest { active ->
        if (!active) {
            flowOf(null)
        } else {
            combine(
                fileRepository.observeAlbums(
                    showHidden = false,
                    showArchived = false,
                    categories = listOf(FileCategory.AUDIO)
                ),
                fileRepository.observeAllFolders()
            ) { rows, folders -> rows to folders }
                .distinctUntilChanged()
                .flatMapLatest { (rows, folders) ->
                    flow {
                        val withCovers = attachCoverFiles(rows)
                        emit(buildAudioFolderTree(withCovers, folders, false))
                        emit(buildAudioFolderTree(withCovers, folders, true))
                    }
                }
                .flowOn(Dispatchers.Default)
        }
    }

    init {
        viewModelScope.launch {
            audioTreeFlow.collect { tree ->
                if (tree != null) {
                    audioTreeState.value = tree
                    audioFoldersLoaded.value = true
                }
            }
        }
    }

    fun setAudioMode(mode: AudioGalleryMode) {
        clearSelection()
        viewModelScope.launch {
            settingsRepository.update { it.copy(audioGalleryMode = mode) }
        }
    }

    fun setAudioFolderSort(field: AlbumSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(
                    audioFolderSortField = field,
                    audioFolderSortDirection = direction
                )
            }
        }
    }

    /**
     * vc263 Play all / Shuffle inside an audio folder. Direct songs only,
     * unless [subtree] (the explicit "Play all in subfolders" button when
     * the folder has no direct songs). Search text narrows both the ids
     * drawn from and the sequence, so the queue follows the listing.
     */
    suspend fun audioFolderPlayTarget(
        shuffle: Boolean,
        subtree: Boolean
    ): Pair<String, PreviewSequence>? {
        val (field, direction) = sort.first()
        val query = filters.value.searchQuery.takeIf { it.isNotBlank() }
        // vc265: with search text, Play all/Shuffle play the global
        // search results (the listing on screen); without it, this
        // folder only, hidden contents included (explicit opening).
        val openedFolder = audioFolderId?.let {
            fileRepository.getFolder(it)
        }
        val ids = fileRepository.fileIds(
            FileQuerySpec(
                folderId = if (query != null) null else audioFolderId,
                filterByFolder = query == null,
                folderSubtree = subtree && query == null,
                categories = listOf(FileCategory.AUDIO),
                nameQuery = query,
                // Bug-hunt H4: scoped to the opened folder itself.
                showHidden = query == null &&
                    openedFolder?.isHidden == true,
                showArchived = query == null &&
                    openedFolder?.isArchived == true,
                sortField = field,
                sortDirection = direction
            )
        )
        if (ids.isEmpty()) return null
        val target = if (shuffle) ids.random() else ids.first()
        return target to if (query != null) {
            audioSearchSequence(query, field, direction, shuffle)
        } else {
            audioFolderSequence(
                folderId = audioFolderId,
                sortField = field,
                sortDirection = direction,
                nameQuery = null,
                shuffle = shuffle,
                subtree = subtree,
                showHidden = openedFolder?.isHidden == true,
                showArchived = openedFolder?.isArchived == true
            )
        }
    }

    val previewSequence: StateFlow<PreviewSequence> = combine(
        tab, sort, filters, scopedFolder
    ) { current, (field, dir), currentFilters, folder ->
        if (isAudioFolderView) {
            // vc265: tap-song queue follows the listing on screen —
            // global search results while searching, this folder's
            // audio otherwise. Never everything, never photos/videos.
            val q = currentFilters.searchQuery.takeIf { it.isNotBlank() }
            return@combine if (q != null) {
                audioSearchSequence(q, field, dir, shuffle = false)
            } else {
                audioFolderSequence(
                    folderId = audioFolderId,
                    sortField = field,
                    sortDirection = dir,
                    nameQuery = null,
                    shuffle = false,
                    subtree = false,
                    showHidden = folder?.isHidden == true,
                    showArchived = folder?.isArchived == true
                )
            }
        }
        if (current == GalleryTab.AUDIO &&
            currentFilters.searchQuery.isNotBlank()
        ) {
            // Folders-root / All-mode song search queue = the results.
            return@combine audioSearchSequence(
                currentFilters.searchQuery, field, dir, shuffle = false
            )
        }
        PreviewSequence(
            folderId = albumFolderId,
            filterByFolder = isAlbumView,
            nameQuery = currentFilters.searchQuery.takeIf { it.isNotBlank() },
            categories = galleryQueueCategories(current, currentFilters.mediaType, isAlbumView),
            favoritesOnly = currentFilters.favoritesOnly,
            availableOfflineOnly = currentFilters.availableOfflineOnly,
            backedUpOnly = currentFilters.backedUpOnly,
            notBackedUpOnly = currentFilters.notBackedUpOnly,
            missingThumbnailOnly = currentFilters.missingThumbnailOnly,
            withThumbnailOnly = currentFilters.withThumbnailOnly,
            extension = currentFilters.extensionQuery.trim().removePrefix(".")
                .takeIf { it.isNotBlank() },
            minSizeBytes = currentFilters.minSizeMb.toSizeBytes(),
            maxSizeBytes = currentFilters.maxSizeMb.toSizeBytes(),
            modifiedAfter = currentFilters.modifiedAfterDate.toStartOfDayMillis(),
            modifiedBefore = currentFilters.modifiedBeforeDate.toEndOfDayMillis(),
            // Bug-hunt H4: album queue follows the opened album's
            // own hidden/archived state only.
            showHidden = folder?.isHidden == true,
            showArchived = folder?.isArchived == true,
            sortField = field,
            sortDirection = dir
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        // vc235 item 12: never an empty (="everything") initial scope.
        if (isAudioFolderView) {
            audioFolderSequence(
                folderId = audioFolderId,
                sortField = FileSortField.DATE_MODIFIED,
                sortDirection = SortDirection.DESCENDING,
                nameQuery = null,
                shuffle = false,
                subtree = false
            )
        } else {
            PreviewSequence(
                folderId = albumFolderId,
                filterByFolder = isAlbumView,
                categories = galleryQueueCategories(
                    tab.value, GalleryMediaType.ALL, isAlbumView
                )
            )
        }
    )

    val pagedMedia: Flow<PagingData<GalleryListItem>> = spec
        .flatMapLatest { current ->
            fileRepository.pagedFiles(current).map { data -> withDayHeaders(data, current) }
        }
        .cachedIn(viewModelScope)

    private val selectionCapabilities: Flow<Pair<Set<String>, SelectionCapabilities>> = selection
        .flatMapLatest { ids ->
            // vc191 Note 6: the empty-selection fast path FilesViewModel
            // already has — the initial empty selection must not cost a DB
            // round-trip inside uiState's gating combine.
            if (ids.isEmpty()) {
                flowOf(ids to SelectionCapabilities.of(emptyList()))
            } else {
                flow {
                    emit(ids to SelectionCapabilities.of(fileRepository.getFiles(ids.toList())))
                }
            }
        }

    // vc240: searching = typed query still inside the debounce window,
    // so the screen can say so from the keystroke instead of sitting
    // on stale results saying nothing.
    private val browseState = combine(
        tab, sort, filters, debouncedQuery
    ) { currentTab, sortValue, currentFilters, debounced ->
        GalleryBrowseState(
            tab = currentTab,
            sortField = sortValue.first,
            sortDirection = sortValue.second,
            filters = currentFilters,
            searching = currentFilters.searchQuery != debounced
        )
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        browseState,
        selectionCapabilities,
        albumSelection,
        effectiveGridSizes,
        combine(
            combine(
                albumsState,
                albumsLoaded,
                settingsRepository.preferences.map { it.galleryViewMode }
                    .distinctUntilChanged(),
                albumSort
            ) { albumList, loadedAlbums, mode, currentAlbumSort ->
                GalleryAlbumsState(
                    albums = albumList,
                    albumsLoaded = loadedAlbums,
                    viewMode = mode,
                    albumSortField = currentAlbumSort.first,
                    albumSortDirection = currentAlbumSort.second
                )
            },
            combine(
                audioTreeState, audioFoldersLoaded, audioModePref, audioFolderSort
            ) { tree, loadedAudio, mode, folderSort ->
                GalleryAudioState(tree, loadedAudio, mode, folderSort)
            }
        ) { albumsExtras, audioExtras -> albumsExtras to audioExtras }
    ) { browse, selectionState, selectedAlbums, sizes, extrasPair ->
        val (extras, audio) = extrasPair
        val (selected, capabilities) = selectionState
        val (gridSize, albumGridSize) = sizes
        GalleryUiState(
            tab = browse.tab,
            albums = extras.albums,
            albumsLoaded = extras.albumsLoaded,
            albumTitle = route?.title ?: audioRoute?.audioTitle,
            viewMode = extras.viewMode,
            isAlbumView = isAlbumView,
            gridSize = gridSize,
            albumGridSize = albumGridSize,
            sortField = browse.sortField,
            sortDirection = browse.sortDirection,
            albumSortField = extras.albumSortField,
            albumSortDirection = extras.albumSortDirection,
            filters = browse.filters,
            searching = browse.searching,
            selection = selected,
            albumSelection = selectedAlbums,
            capabilities = capabilities,
            audioMode = audio.mode,
            audioTree = audio.tree,
            audioFoldersLoaded = audio.loaded,
            audioFolderSortField = audio.sort.first,
            audioFolderSortDirection = audio.sort.second,
            isAudioFolderView = isAudioFolderView,
            audioFolderId = audioFolderId,
            loaded = true
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        galleryInitialUiState(
            tab.value, isAlbumView, route?.title ?: audioRoute?.audioTitle
        ).copy(isAudioFolderView = isAudioFolderView, audioFolderId = audioFolderId)
    )

    private fun withDayHeaders(
        data: PagingData<DriveFile>,
        spec: FileQuerySpec
    ): PagingData<GalleryListItem> {
        val scope = spec.categories.joinToString("+") { it.name }
        val mapped = data.map<DriveFile, GalleryListItem> { GalleryListItem.Media(it, scope) }
        if (spec.sortField != FileSortField.DATE_MODIFIED &&
            spec.sortField != FileSortField.DATE_ADDED
        ) {
            return mapped
        }
        return mapped.insertSeparators { before, after ->
            val next = (after as? GalleryListItem.Media)?.file ?: return@insertSeparators null
            val nextDay = Formatters.dayStart(timestampFor(next, spec.sortField))
            val previous = (before as? GalleryListItem.Media)?.file
            val previousDay = previous
                ?.let { Formatters.dayStart(timestampFor(it, spec.sortField)) }
            if (previousDay == nextDay) null else GalleryListItem.DayHeader(nextDay, scope)
        }
    }

    private fun timestampFor(file: DriveFile, sortField: FileSortField): Long =
        if (sortField == FileSortField.DATE_ADDED) file.addedAt else file.modifiedAt

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.update { true }
        viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            syncRepository.fullResync()
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_REFRESH_VISIBLE_MS) delay((MIN_REFRESH_VISIBLE_MS - elapsed).milliseconds)
            _refreshing.update { false }
        }
    }

    fun setTab(value: GalleryTab) {
        clearSelection()
        tab.update { value }
    }

    /**
     * Note 37 Shuffle-all entry point (Musicolet pattern): a random file from
     * the current listing plus the listing's preview sequence marked
     * shuffled, so the player opens on that file with the rest of the queue
     * in random order. Null when the listing is empty.
     */
    suspend fun shuffleAllTarget(): Pair<String, PreviewSequence>? {
        // vc235 item 12 + vc238 item 6: shuffle draws from the queue scope,
        // which now equals the listing scope (album-All = image+video).
        val queueSpec = spec.first().copy(
            categories = galleryQueueCategories(
                tab.value, filters.value.mediaType, isAlbumView
            )
        )
        val ids = fileRepository.fileIds(queueSpec)
        if (ids.isEmpty()) return null
        return ids.random() to previewSequence.value.copy(shuffleQueue = true)
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(gallerySortField = field, gallerySortDirection = direction)
            }
        }
    }

    /** vc189 Note 46: the Albums tab's own sort, persisted as its own pair. */
    fun setAlbumSort(field: AlbumSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(albumSortField = field, albumSortDirection = direction)
            }
        }
    }

    fun setSearchQuery(value: String) {
        if (filters.value.searchQuery != value) clearSelection()
        filters.update { it.copy(searchQuery = value) }
    }

    fun setMediaTypeFilter(value: GalleryMediaType) {
        clearSelection()
        filters.update { it.copy(mediaType = value) }
    }

    fun setFavoritesFilter(enabled: Boolean) {
        clearSelection()
        filters.update { it.copy(favoritesOnly = enabled) }
    }

    fun setMissingThumbnailFilter(enabled: Boolean) {
        clearSelection()
        filters.update {
            it.copy(
                missingThumbnailOnly = enabled,
                withThumbnailOnly = if (enabled) false else it.withThumbnailOnly
            )
        }
    }

    fun setWithThumbnailFilter(enabled: Boolean) {
        clearSelection()
        filters.update {
            it.copy(
                withThumbnailOnly = enabled,
                missingThumbnailOnly = if (enabled) false else it.missingThumbnailOnly
            )
        }
    }

    fun setOfflineFilter(enabled: Boolean) {
        clearSelection()
        filters.update { it.copy(availableOfflineOnly = enabled) }
    }

    fun setBackedUpFilter(enabled: Boolean) {
        clearSelection()
        filters.update {
            it.copy(backedUpOnly = enabled, notBackedUpOnly = if (enabled) false else it.notBackedUpOnly)
        }
    }

    fun setNotBackedUpFilter(enabled: Boolean) {
        clearSelection()
        filters.update {
            it.copy(notBackedUpOnly = enabled, backedUpOnly = if (enabled) false else it.backedUpOnly)
        }
    }

    fun setAdvancedFilters(
        extension: String = filters.value.extensionQuery,
        minSizeMb: String = filters.value.minSizeMb,
        maxSizeMb: String = filters.value.maxSizeMb,
        modifiedAfterDate: String = filters.value.modifiedAfterDate,
        modifiedBeforeDate: String = filters.value.modifiedBeforeDate
    ) {
        clearSelection()
        filters.update {
            it.copy(
                extensionQuery = extension,
                minSizeMb = minSizeMb,
                maxSizeMb = maxSizeMb,
                modifiedAfterDate = modifiedAfterDate,
                modifiedBeforeDate = modifiedBeforeDate
            )
        }
    }

    fun clearFilters() {
        clearSelection()
        filters.update { GalleryFilters() }
    }

    fun setViewMode(mode: com.drdisagree.teledrive.domain.model.ViewMode) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(galleryViewMode = mode) }
        }
    }

    fun zoomIn() = applyZoom(GridZoomLevel::zoomedIn)

    fun zoomOut() = applyZoom(GridZoomLevel::zoomedOut)

    fun zoomAlbumsIn() = stepAlbumColumns(-1)

    fun zoomAlbumsOut() = stepAlbumColumns(1)

    private fun stepAlbumColumns(step: Int) {
        viewModelScope.launch {
            val persisted = settingsRepository.preferences.first().albumGridSize
            albumZoomOverride.value = ((albumZoomOverride.value ?: persisted) + step)
                .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        }
    }

    private fun applyZoom(transform: (GridZoomLevel) -> GridZoomLevel) {
        viewModelScope.launch {
            val prefs = settingsRepository.preferences.first()
            val next = transform(
                GridZoomLevel(
                    prefs.galleryViewMode,
                    mediaZoomOverride.value ?: prefs.galleryGridSize
                )
            )
            // Only the grid/list mode switch stays persisted (it is the view-mode setting);
            // the column count itself becomes a session-local override so a stray pinch can
            // never silently rewrite the Settings value again.
            mediaZoomOverride.value = next.gridSize
            if (next.viewMode != prefs.galleryViewMode) {
                settingsRepository.update { it.copy(galleryViewMode = next.viewMode) }
            }
        }
    }

    fun startSelectionMode() {
        _selectionModeEnabled.update { true }
    }

    fun selectFileForContext(id: String) {
        albumSelection.update { emptySet() }
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        if (id !in selection.value) selection.update { setOf(id) }
    }

    fun toggleSelection(id: String) {
        albumSelection.update { emptySet() }
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        selection.update { if (id in it) it - id else it + id }
    }

    fun toggleAlbumSelection(folderId: String) {
        selection.update { emptySet() }
        _allSelected.update { false }
        albumSelection.update { current ->
            if (folderId in current) current - folderId else current + folderId
        }
        _selectionModeEnabled.update { albumSelection.value.isNotEmpty() }
    }

    fun startAlbumRangeSelection() {
        albumRangeBase = albumSelection.value
        selection.update { emptySet() }
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
    }

    fun extendAlbumRangeSelection(folderIds: List<String>, shouldSelect: Boolean) {
        val base = albumRangeBase ?: return
        albumSelection.update {
            if (shouldSelect) base + folderIds else base - folderIds.toSet()
        }
        _selectionModeEnabled.update { albumSelection.value.isNotEmpty() }
    }

    fun endAlbumRangeSelection() {
        albumRangeBase = null
    }

    fun clearSelection() {
        _selectionModeEnabled.update { false }
        _allSelected.update { false }
        selection.update { emptySet() }
        albumSelection.update { emptySet() }
    }

    fun hasSelection(): Boolean = selection.value.isNotEmpty() || albumSelection.value.isNotEmpty()

    fun hasClipboardItems(): Boolean = clipboard.peek() != null

    private fun takeSelection(): Pair<List<String>, List<String>> {
        val fileIds = selection.value.toList()
        val folderIds = albumSelection.value.toList()
        clearSelection()
        return fileIds to folderIds
    }

    fun generateThumbnailsSelected() {
        val (ids, folders) = takeSelection()
        if (ids.isEmpty() && folders.isEmpty()) return
        viewModelScope.launch {
            var newlyQueued = 0
            var alreadyQueued = 0
            if (ids.isNotEmpty()) {
                val result = cacheRepository.generateThumbnails(ids)
                newlyQueued += result.newlyQueued
                alreadyQueued += result.alreadyQueued
            }
            folders.forEach { folderId ->
                val result = cacheRepository.generateFolderThumbnails(folderId)
                newlyQueued += result.newlyQueued
                alreadyQueued += result.alreadyQueued
            }
            val submitted = newlyQueued + alreadyQueued
            _messages.tryEmit(
                UiText.Plain(
                    if (submitted > 0) {
                        "Added $submitted missing thumbnails to the priority queue."
                    } else {
                        "No eligible missing thumbnails were found in the selection."
                    }
                )
            )
        }
    }

    fun selectAll() {
        viewModelScope.launch {
            if (tab.value == GalleryTab.AUDIO && !isFolderScopedView &&
                filters.value.searchQuery.isBlank() &&
                audioModePref.first() == AudioGalleryMode.FOLDERS
            ) {
                // Folder cards: select every folder the tree shows (search
                // narrows to its flat results); Drive root is not selectable,
                // exactly like the unfiled album card.
                val tree = audioTreeState.value
                val query = filters.value.searchQuery
                val folders = when {
                    tree == null -> emptySet()
                    query.isNotBlank() ->
                        tree.search(query).mapNotNull { it.folderId }.toSet()
                    else -> tree.roots.mapNotNull { it.folderId }.toSet()
                }
                selection.update { emptySet() }
                albumSelection.value = folders
                _selectionModeEnabled.value = folders.isNotEmpty()
                _allSelected.update { folders.isNotEmpty() }
            } else if (tab.value == GalleryTab.ALBUMS && !isAlbumView) {
                val folders = fileRepository.observeAlbums(
                    showHidden = false,
                    showArchived = false,
                    categories = listOf(FileCategory.IMAGE, FileCategory.VIDEO)
                ).first().mapNotNull { it.folderId }.toSet()
                selection.update { emptySet() }
                albumSelection.value = folders
                _selectionModeEnabled.value = folders.isNotEmpty()
                _allSelected.update { folders.isNotEmpty() }
            } else {
                albumSelection.update { emptySet() }
                selection.update { fileRepository.fileIds(spec.first()).toSet() }
                _selectionModeEnabled.update { true }
                _allSelected.update { true }
            }
        }
    }

    fun startRangeSelection() {
        rangeBase = selection.value
    }

    fun extendRangeSelection(ids: List<String>, shouldSelect: Boolean) {
        val base = rangeBase ?: return
        _allSelected.update { false }
        selection.update { if (shouldSelect) base + ids else base - ids.toSet() }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    /**
     * The range-fill button for media (vc202 W5): the complete closed range
     * between the selection's extremes over the repository's full ordered id
     * list for the current spec — the same fix as Files. The vc200 button
     * resolved ids through `media.peek`, which returns null for items in
     * never-loaded pages (and for the day-header rows interleaved in the
     * paging list), so a fill could skip items. Id space has no loading
     * state: the fill is deterministic, add-only and idempotent, committed
     * through the same range-session state as a drag fill.
     */
    fun fillSelectionBetweenExtremes() {
        viewModelScope.launch {
            val fill = extremesFillIds(
                orderedIds = fileRepository.fileIds(spec.first()),
                selectedIds = selection.value
            ) ?: return@launch
            startRangeSelection()
            extendRangeSelection(fill, shouldSelect = true)
            endRangeSelection()
        }
    }

    /** The range-fill button for the albums list: same contract, album ids. */
    fun fillAlbumSelectionBetweenExtremes() {
        val fill = extremesFillIds(
            orderedIds = uiState.value.albums.mapNotNull { it.folderId },
            selectedIds = albumSelection.value
        ) ?: return
        startAlbumRangeSelection()
        extendAlbumRangeSelection(fill, shouldSelect = true)
        endAlbumRangeSelection()
    }

    // vc277 (Notes 82/2): the Move/Copy picker lists folders in the
    // remembered Files sort (field + direction), not always Name —
    // the picker's order resumes until he changes the Files sort.
    suspend fun childFolders(parentId: String?): List<DriveFolder> {
        val prefs = settingsRepository.preferences.first()
        return fileRepository.observeFolders(
            parentId,
            showHidden = true,
            showArchived = true,
            sortField = prefs.sortField,
            sortDirection = prefs.sortDirection
        ).first()
    }

    suspend fun createFolderIn(parentId: String?, name: String): DriveFolder? =
        when (val result = fileRepository.createFolder(parentId, name)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> {
                report(result.error)
                null
            }
        }

    fun createAlbum(name: String) {
        viewModelScope.launch {
            createFolderIn(parentId = null, name = name)
        }
    }

    fun moveSelected(targetFolderId: String?) {
        val (ids, folders) = takeSelection()
        if (ids.isEmpty() && folders.isEmpty()) return
        viewModelScope.launch {
            var moved = 0
            val skipped = mutableListOf<String>()
            if (ids.isNotEmpty()) {
                when (val result = fileRepository.moveFiles(ids, targetFolderId)) {
                    is AppResult.Success -> {
                        val existing = fileRepository.getFiles(ids).size
                        moved += existing
                        repeat(ids.size - existing) { skipped += "file no longer exists" }
                    }
                    is AppResult.Failure ->
                        repeat(ids.size) { skipped += batchSkipReasonText(result.error) }
                }
            }
            folders.forEach { folderId ->
                when (val result = fileRepository.moveFolder(folderId, targetFolderId)) {
                    is AppResult.Success ->
                        if (fileRepository.getFolder(folderId) != null) moved++
                        else skipped += "folder no longer exists"
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
            _messages.tryEmit(
                batchSummaryUiText(
                    batchSummaryMessage(
                        addedText = "Moved $moved item(s).",
                        nothingText = "Nothing was moved.",
                        added = moved,
                        skippedReasons = skipped
                    )
                )
            )
        }
    }

    fun cutSelected() {
        val (ids, folders) = takeSelection()
        val total = ids.size + folders.size
        if (total == 0) return
        clipboard.cut(CutItems(ids, folders))
        _messages.tryEmit(UiText.Resource(Res.string.files_cut_count, total))
    }

    fun trashSelected() {
        val (ids, folders) = takeSelection()
        if (ids.isEmpty() && folders.isEmpty()) return
        viewModelScope.launch {
            // vc253: surface trash failures, never throw out of the VM.
            try {
                if (ids.isNotEmpty()) trashRepository.moveFilesToTrash(ids).reportFailure()
                folders.forEach { trashRepository.moveFolderToTrash(it).reportFailure() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(UiText.Plain(e.message ?: "Could not move to trash"))
            }
        }
    }

    fun copyToClipboardSelected() {
        val (ids, folders) = takeSelection()
        val total = ids.size + folders.size
        if (total == 0) return
        clipboard.copy(CutItems(ids, folders, isCut = false))
        _messages.tryEmit(UiText.Plain("Copied $total item(s). Navigate to a Gallery album and press Ctrl+V."))
    }

    fun paste() {
        val items = clipboard.peek() ?: return
        if (items.isCut) {
            viewModelScope.launch {
                var moved = 0
                val skipped = mutableListOf<String>()
                if (items.fileIds.isNotEmpty()) {
                    when (val result = fileRepository.moveFiles(items.fileIds, scopedFolderId)) {
                        is AppResult.Success -> {
                            val existing = fileRepository.getFiles(items.fileIds).size
                            moved += existing
                            repeat(items.fileIds.size - existing) {
                                skipped += "file no longer exists"
                            }
                        }
                        is AppResult.Failure ->
                            repeat(items.fileIds.size) {
                                skipped += batchSkipReasonText(result.error)
                            }
                    }
                }
                items.folderIds.forEach { folderId ->
                    when (val result = fileRepository.moveFolder(folderId, scopedFolderId)) {
                        is AppResult.Success ->
                            if (fileRepository.getFolder(folderId) != null) moved++
                            else skipped += "folder no longer exists"
                        is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                    }
                }
                _messages.tryEmit(
                    batchSummaryUiText(
                        batchSummaryMessage(
                            addedText = "Moved $moved item(s).",
                            nothingText = "Nothing was moved.",
                            added = moved,
                            skippedReasons = skipped
                        )
                    )
                )
                if (skipped.isEmpty()) clipboard.clearIfMatches(items)
            }
        } else {
            copyItems(items.fileIds, items.folderIds, scopedFolderId)
        }
    }

    fun copySelected(targetFolderId: String?) {
        val (ids, folders) = takeSelection()
        copyItems(ids, folders, targetFolderId)
    }

    private fun copyItems(ids: List<String>, folders: List<String>, targetFolderId: String?) {
        if (ids.isEmpty() && folders.isEmpty()) return
        viewModelScope.launch {
            var copied = 0
            var total = ids.size
            val skipped = mutableListOf<String>()
            if (ids.isNotEmpty()) {
                when (val result = fileRepository.copyFiles(ids, targetFolderId)) {
                    is AppResult.Success -> {
                        copied += result.value
                        repeat(ids.size - result.value) {
                            skipped += "could not be copied"
                        }
                    }
                    is AppResult.Failure ->
                        repeat(ids.size) { skipped += batchSkipReasonText(result.error) }
                }
            }
            folders.forEach { folderId ->
                when (val result = fileRepository.copyFolder(folderId, targetFolderId)) {
                    is AppResult.Success -> {
                        copied += result.value.copiedItems
                        total += result.value.totalItems
                        repeat(result.value.totalItems - result.value.copiedItems) {
                            skipped += "could not be copied"
                        }
                    }
                    is AppResult.Failure -> {
                        total += 1
                        skipped += batchSkipReasonText(result.error)
                    }
                }
            }
            if (total > 0) {
                _messages.tryEmit(
                    batchSummaryUiText(
                        batchSummaryMessage(
                            addedText = "Copied $copied of $total item(s).",
                            nothingText = "Nothing was copied.",
                            added = copied,
                            skippedReasons = skipped
                        )
                    )
                )
            }
        }
    }

    fun shareSelected() {
        val (fileIds, folderIds) = takeSelection()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
            val files = fileRepository.getFiles(ids)
            if (files.isEmpty()) {
                _messages.tryEmit(UiText.Plain("Nothing to share in that selection."))
                return@launch
            }
            // vc235 item 1: never refuse the whole selection; local files
            // share, the rest fall back to copied links, left-outs named.
            val plan = planSelectionShare(files)
            if (plan.hasAnything) {
                _shareRequests.tryEmit(
                    ShareRequest(
                        paths = plan.localPaths,
                        mimeType = plan.localMimeType,
                        linksText = plan.linksText.takeIf { plan.links.isNotEmpty() }
                    )
                )
            }
            plan.message()?.let { _messages.tryEmit(UiText.Plain(it)) }
        }
    }

    /** vc235 item 1: multi-file/multi-folder/mixed Copy link. */
    fun copyLinksSelected() {
        val (fileIds, folderIds) = takeSelection()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
            val plan = planCopyLinks(fileRepository.getFiles(ids))
            _copyLinksRequests.tryEmit(CopyLinksRequest(plan.linksText, plan.message()))
        }
    }

    fun deleteLocalCopies() {
        val (fileIds, folderIds) = takeSelection()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
            removeLocalCopies(ids)
        }
    }

    fun retryLocalCopyRemoval() {
        removeLocalCopies(pendingLocalCopyIds)
    }

    private fun removeLocalCopies(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            when (val result = fileRepository.deleteLocalCopy(ids)) {
                is AppResult.Success -> {
                    val consent = result.value.consentRequest
                    if (consent != null) {
                        pendingLocalCopyIds = ids
                        _deleteConsentRequests.tryEmit(consent)
                    } else {
                        pendingLocalCopyIds = emptyList()
                        val kept = result.value.keptOffline
                        _messages.tryEmit(
                            if (kept > 0 && result.value.deletedCount == 0) {
                                UiText.Resource(Res.string.files_kept_offline_copies, kept)
                            } else {
                                UiText.Resource(
                                    Res.string.files_removed_local_copies,
                                    result.value.deletedCount
                                )
                            }
                        )
                    }
                }
                is AppResult.Failure -> report(result.error)
            }
        }
    }

    fun showInfoForSelection() {
        val fileId = selection.value.singleOrNull() ?: return
        viewModelScope.launch {
            val file = fileRepository.getFile(fileId)
            if (file != null) {
                _infoTarget.value = file
                _infoFolderPath.value = folderPathFor(file.folderId)
            }
            clearSelection()
        }
    }

    fun dismissInfo() {
        _infoTarget.value = null
        _infoFolderPath.value = null
    }

    fun downloadSelected() {
        val (fileIds, folderIds) = takeSelection()
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
            var queued = 0
            val skipped = mutableListOf<String>()
            ids.forEach { id ->
                when (val result = transferRepository.enqueueDownload(id)) {
                    is AppResult.Success -> queued++
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
            if (ids.isNotEmpty()) {
                _messages.tryEmit(
                    batchEnqueueUiText(
                        batchSummaryMessage(
                            addedText = "$queued queued for download.",
                            nothingText = "Nothing was queued for download.",
                            added = queued,
                            skippedReasons = skipped
                        )
                    )
                )
            }
        }
    }

    fun uploadSelected() {
        val (fileIds, folderIds) = takeSelection()
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
            var queued = 0
            val skipped = mutableListOf<String>()
            ids.forEach { id ->
                when (val result = transferRepository.enqueueUpload(id)) {
                    is AppResult.Success -> queued++
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
            if (ids.isNotEmpty()) {
                _messages.tryEmit(
                    batchEnqueueUiText(
                        batchSummaryMessage(
                            addedText = "$queued queued for upload.",
                            nothingText = "Nothing was queued for upload.",
                            added = queued,
                            skippedReasons = skipped
                        )
                    )
                )
            }
        }
    }

    private val _renameTarget = MutableStateFlow<DriveFile?>(null)
    val renameTarget: StateFlow<DriveFile?> = _renameTarget.asStateFlow()

    fun requestRenameSelected() {
        requestRename(selection.value.singleOrNull() ?: return)
    }

    fun requestRename(id: String) {
        viewModelScope.launch { _renameTarget.value = fileRepository.getFile(id) }
    }

    fun dismissRename() {
        _renameTarget.value = null
    }

    fun confirmRename(newName: String) {
        val target = _renameTarget.value ?: return
        _renameTarget.value = null
        clearSelection()
        viewModelScope.launch { fileRepository.renameFile(target.id, newName).reportFailure() }
    }

    fun favoriteSelected(favorite: Boolean) {
        val (ids, folders) = takeSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesFavorite(ids, favorite)
            folders.forEach { fileRepository.setFolderFavorite(it, favorite) }
        }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val (ids, folders) = takeSelection()
        viewModelScope.launch {
            val outcome = makeAvailableOffline(ids, folders, available)
            batchEnqueueSummaryOrNull(
                outcome,
                addedText = { "$it queued for download." },
                nothingText = "Nothing was queued for download."
            )?.let { _messages.tryEmit(batchEnqueueUiText(it)) }
        }
    }

    fun hideSelected(hidden: Boolean) {
        val (ids, folders) = takeSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesHidden(ids, hidden)
            folders.forEach { fileRepository.setFolderHidden(it, hidden) }
        }
    }

    fun archiveSelected(archived: Boolean) {
        val (ids, folders) = takeSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesArchived(ids, archived)
            folders.forEach { fileRepository.setFolderArchived(it, archived) }
        }
    }

    companion object {
        private const val MIN_REFRESH_VISIBLE_MS = 700L
        private const val MAX_FOLDER_PATH_CACHE_ENTRIES = 512
    }
}
