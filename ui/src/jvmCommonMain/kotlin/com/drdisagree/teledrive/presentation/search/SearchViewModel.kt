package com.drdisagree.teledrive.presentation.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueSummaryOrNull
import com.drdisagree.teledrive.presentation.common.batchSkipReasonText
import com.drdisagree.teledrive.presentation.common.batchSummaryMessage
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.files.RenameTarget
import com.drdisagree.teledrive.presentation.components.planCopyLinks
import com.drdisagree.teledrive.presentation.components.planSelectionShare
import com.drdisagree.teledrive.presentation.files.CopyLinksRequest
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.ShareRequest
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.core.files.BrowsingState
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.navigation.Route
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** Queries only the local index; nothing remote happens while typing. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(
    savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()
    private val _copyLinksRequests = MutableSharedFlow<CopyLinksRequest>(extraBufferCapacity = 2)
    val copyLinksRequests = _copyLinksRequests.asSharedFlow()

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val _selectionModeEnabled = MutableStateFlow(false)
    private var rangeBase: Set<String>? = null
    val selectionModeEnabled: StateFlow<Boolean> = _selectionModeEnabled.asStateFlow()

    /**
     * vc244 fault 6: a Home category tile (Documents / Audio / Archives)
     * opens this screen as a category section. The category is read from
     * the route here — like CollectionViewModel/GalleryViewModel read
     * theirs — and seeded into the filters at construction, so the very
     * first frame is already the section (no screen effect applying it
     * after the fact). An absent or unknown category is plain Search.
     */
    private val routeCategory: FileCategory? = runCatching {
        savedStateHandle.toRoute<Route.Search>().category
    }.getOrNull()?.let { name -> FileCategory.entries.firstOrNull { it.name == name } }

    /** vc280: folder scope from the route, seeded at construction. */
    private val scopeFolderId: String? = runCatching {
        savedStateHandle.toRoute<Route.Search>().searchFolderId
    }.getOrNull()
    private val scopeFolderName: String? = runCatching {
        savedStateHandle.toRoute<Route.Search>().searchFolderName
    }.getOrNull()

    private val query = MutableStateFlow("")

    /**
     * vc277 guardian fix (first-paint sort flip): seed this surface's
     * remembered sort synchronously from the warm BrowsingState cache
     * at construction, so the first query and first painted sort label
     * are already his last sort. A cold process (cache still null)
     * falls back to the async restore in init — named gate limit.
     */
    private val seededSort: Pair<FileSortField, SortDirection>? =
        settingsRepository.cachedBrowsingState
            ?.let { SortMemory.sort(it, "search.${routeCategory?.name ?: "ALL"}") }
            ?.let { (fieldName, directionName) ->
                val field = FileSortField.entries.firstOrNull { it.name == fieldName }
                val direction = SortDirection.entries.firstOrNull { it.name == directionName }
                if (field != null && direction != null) field to direction else null
            }

    private val filters = MutableStateFlow(
        SearchFilters(
            category = routeCategory,
            sortField = seededSort?.first ?: SearchFilters().sortField,
            sortDirection = seededSort?.second ?: SearchFilters().sortDirection
        )
    )

    /**
     * vc277 (Notes 82/64): this surface's sort-memory name. A category
     * section (Documents / Audio / Videos / Archives) remembers its own
     * last sort + scroll; plain Search remembers its own under ALL.
     * Changing the category filter inside plain Search keeps the plain
     * surface's sort (the section tiles are the per-category surfaces).
     */
    private val memorySurface: String = "search.${routeCategory?.name ?: "ALL"}"

    /** True once he picks a sort here; the async restore must not win. */
    private var sortTouched = false

    /** vc277: remembered scroll for this surface, restored once by the screen. */
    private val _savedScroll = MutableStateFlow<Pair<Int, Int>?>(
        settingsRepository.cachedBrowsingState
            ?.let { SortMemory.scroll(it, memorySurface) }
    )
    val savedScroll: StateFlow<Pair<Int, Int>?> = _savedScroll.asStateFlow()

    /** True once the remembered scroll has been read (null = none stored). */
    private val _savedScrollLoaded = MutableStateFlow(
        settingsRepository.cachedBrowsingState != null
    )
    val savedScrollLoaded: StateFlow<Boolean> = _savedScrollLoaded.asStateFlow()
    private var lastSavedScroll: Pair<Int, Int>? = _savedScroll.value

    // A category section is searching from the first frame (its results
    // arrive after the query debounce); plain Search starts idle.
    private val searching = MutableStateFlow(routeCategory != null)

    init {
        // vc277: resume this surface's last sort + scroll (persisted in
        // BrowsingState, survives restart). Before this, setSort lived
        // only in the filters flow, so every section reopened at the
        // DATE_MODIFIED/DESCENDING default and the top of the list.
        viewModelScope.launch {
            val raw = (settingsRepository.preferences.firstOrNull()?.browsingState ?: "")
            SortMemory.sort(raw, memorySurface)?.let { (fieldName, directionName) ->
                val field = FileSortField.entries.firstOrNull { it.name == fieldName }
                val direction = SortDirection.entries.firstOrNull { it.name == directionName }
                if (field != null && direction != null && !sortTouched) {
                    filters.update { it.copy(sortField = field, sortDirection = direction) }
                }
            }
            _savedScroll.value = SortMemory.scroll(raw, memorySurface)
            lastSavedScroll = _savedScroll.value
            _savedScrollLoaded.value = true
        }
        // vc244 fault 6 (isolation): inside a category section the
        // persisted plain-Search query is neither restored nor written
        // back. Restoring it ANDed the stale text with the category and
        // emptied the section ("No results" over files that exist);
        // writing back would let section typing overwrite the plain
        // Search memory. Plain Search keeps vc235 item 20 exactly: the
        // search text survives force stop, written continuously
        // (debounced) as he types; clear stays two-way.
        if (routeCategory == null && scopeFolderId == null) viewModelScope.launch {
            val saved = BrowsingState.get(
                (settingsRepository.preferences.firstOrNull()?.browsingState ?: ""), "search.query"
            )
            if (!saved.isNullOrEmpty() && query.value.isEmpty()) {
                query.value = saved
                markSearchPending()
            }
            query.debounce(600.milliseconds).distinctUntilChanged().collect { text ->
                settingsRepository.update { prefs ->
                    prefs.copy(
                        browsingState = BrowsingState.put(
                            prefs.browsingState, "search.query", text.ifEmpty { null }
                        )
                    )
                }
            }
        }
    }

    /**
     * vc240: searching tells from the keystroke/filter tap, through
     * the 250 ms debounce — before, the flag only rose after the
     * debounce elapsed, so typing sat on stale results (or a false
     * empty) saying nothing. Blank query + no filters is not a
     * search and clears the flag at once.
     */
    private fun markSearchPending() {
        searching.update { searchIsActive(query.value, filters.value) }
    }

    /**
     * vc280 Note 65 false-empty fix: files and folders for one query
     * land together. Before, they were two flows and [searching]
     * cleared when the FILE flow emitted — a folder-only match (or
     * a slow folder query) painted "No results" over results that
     * existed. combine() waits for both first emissions of the
     * current query before anything is shown as settled.
     */
    private data class SearchOutcome(
        val files: List<com.drdisagree.teledrive.domain.model.DriveFile>,
        val truncated: Boolean,
        val folders: List<com.drdisagree.teledrive.domain.model.DriveFolder>
    )

    private val results = combine(
        query.debounce(250.milliseconds).distinctUntilChanged(),
        filters
    ) { text, filterValues -> text to filterValues }
        .flatMapLatest { (text, filterValues) ->
            if (!searchIsActive(text, filterValues)) {
                flowOf(SearchOutcome(emptyList(), false, emptyList()))
            } else {
                searching.update { true }
                val fileFlow = fileRepository.observeFiles(
                    searchFileQuerySpec(text, filterValues, scopeFolderId)
                ).map { list ->
                    // vc205 (report 84 note 2): the discovered type
                    // filter applies BEFORE the result cap, by the
                    // same label the files show (fileMatchesType), so
                    // choosing a type lists that type's files — not
                    // the first 500 files that happen to include some.
                    val typed = filterValues.fileType?.let { type ->
                        list.filter { fileMatchesType(it, type) }
                    } ?: list
                    typed.take(SEARCH_RESULT_LIMIT) to (typed.size > SEARCH_RESULT_LIMIT)
                }
                val fileOnlyFilterActive = filterValues.category != null ||
                        filterValues.backedUpOnly ||
                        filterValues.notBackedUpOnly ||
                        filterValues.minSizeMb != null ||
                        filterValues.fileType != null
                val folderFlow = if (text.isBlank() || fileOnlyFilterActive) {
                    flowOf(emptyList())
                } else {
                    val matched = fileRepository.searchFolders(
                        text,
                        showHidden = true,
                        showArchived = true,
                        allDrives = scopeFolderId == null,
                        sortField = filterValues.sortField,
                        sortDirection = filterValues.sortDirection
                    )
                    if (scopeFolderId == null) {
                        matched
                    } else {
                        // vc280: scoped folder results are the open
                        // folder's matching subfolders only.
                        combine(matched, fileRepository.observeAllFolders()) { folders, all ->
                            val parentById = all.associate { it.id to it.parentId }
                            folders.filter {
                                folderInSearchScope(it.id, scopeFolderId, parentById)
                            }
                        }
                    }
                }
                combine(fileFlow, folderFlow) { filePair, folderList ->
                    searching.update { false }
                    SearchOutcome(filePair.first, filePair.second, folderList)
                }
            }
        }

    /**
     * vc205 (report 84 note 2): the discovery list — the types actually
     * present in the current category section, generated from the
     * section's own files (same query and filters as the results, but
     * WITHOUT the type filter itself: choosing a type must never make
     * the other types vanish from the list he picks from). Only the
     * category sections carry it; plain Search leaves it empty.
     */
    private val availableTypes = combine(
        query.debounce(250.milliseconds).distinctUntilChanged(),
        filters
    ) { text, filterValues -> text to filterValues }
        .flatMapLatest { (text, filterValues) ->
            val category = filterValues.category
            if (category == null) {
                flowOf(emptyList())
            } else {
                fileRepository.observeFiles(
                    searchFileQuerySpec(text, filterValues, scopeFolderId)
                ).map { list -> fileTypeCounts(list) }
            }
        }
        // vc262: the type-discovery list is decoration; it must not
        // gate search results (it re-runs the whole section query).
        .onStart { emit(emptyList()) }

    private val base: Flow<SearchUiState> = combine(
        query,
        filters,
        results,
        searching
    ) { text, filterValues, outcome, isSearching ->
        SearchUiState(
            query = text,
            filters = filterValues,
            results = outcome.files,
            resultsTruncated = outcome.truncated,
            folders = outcome.folders,
            searching = isSearching,
            searched = searchIsActive(text, filterValues),
            scopeFolderId = scopeFolderId,
            scopeFolderName = scopeFolderName
        )
    }.combine(availableTypes) { state, types -> state.copy(fileTypes = types) }

    val uiState: StateFlow<SearchUiState> = combine(base, selection) { state, selected ->
        // Results change as the query does, so a selection cannot outlive them.
        state.copy(selection = visibleSelectionIds(selected, state.results.map { it.id }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun startSelectionMode() {
        _selectionModeEnabled.update { true }
    }

    fun selectForContext(id: String) {
        _selectionModeEnabled.update { true }
        if (id !in selection.value) selection.update { setOf(id) }
    }

    fun toggleSelection(id: String) = selection.update { current ->
        if (id in current) current - id else current + id
    }

    fun startRangeSelection() {
        rangeBase = selection.value
    }

    fun extendRangeSelection(ids: List<String>, shouldSelect: Boolean) {
        val base = rangeBase ?: return
        selection.update { if (shouldSelect) base + ids else base - ids.toSet() }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    fun clearSelection() {
        _selectionModeEnabled.update { false }
        selection.update { emptySet() }
    }

    fun selectAll() {
        selection.value = uiState.value.results.map { it.id }.toSet()
    }

    fun hasSelection(): Boolean = uiState.value.selection.isNotEmpty()

    fun copyToClipboardSelected() {
        val ids = uiState.value.selection.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.copy(CutItems(fileIds = ids, folderIds = emptyList(), isCut = false))
        _messages.tryEmit(
            UiText.Plain("Copied ${ids.size} item(s). Navigate to Files or a Gallery folder and press Ctrl+V.")
        )
    }

    fun cutSelected() {
        val ids = uiState.value.selection.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.cut(CutItems(fileIds = ids, folderIds = emptyList()))
        _messages.tryEmit(
            UiText.Plain("Cut ${ids.size} item(s). Navigate to Files or a Gallery folder and press Ctrl+V.")
        )
    }

    /** vc235 item 1: multi-select Share with link fallback. */
    fun shareSelected() {
        val ids = uiState.value.selection.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val plan = planSelectionShare(fileRepository.getFiles(ids))
            if (plan.hasAnything) {
                _shareRequests.tryEmit(
                    ShareRequest(plan.localPaths, plan.localMimeType,
                        plan.linksText.takeIf { plan.links.isNotEmpty() })
                )
            }
            plan.message()?.let { _messages.tryEmit(UiText.Plain(it)) }
        }
    }

    /** vc235 item 1: multi-select Copy link. */
    fun copyLinksSelected() {
        val ids = uiState.value.selection.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val plan = planCopyLinks(fileRepository.getFiles(ids))
            _copyLinksRequests.tryEmit(CopyLinksRequest(plan.linksText, plan.message()))
        }
    }

    fun downloadSelected() {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch {
            var queued = 0
            val skipped = mutableListOf<String>()
            ids.forEach { id ->
                when (val result = transferRepository.enqueueDownload(id)) {
                    is AppResult.Success -> queued++
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
            if (ids.isNotEmpty()) {
                // vc241: partial batches name the skips and their reasons.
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

    fun favoriteSelected(favorite: Boolean = true) {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesFavorite(ids, favorite) }
    }

    /** vc280 full actions: hide/archive from search, same as Files. */
    fun hideSelected(hidden: Boolean) {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesHidden(ids, hidden)
        }
    }

    fun archiveSelected(archived: Boolean) {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesArchived(ids, archived)
        }
    }

    /** vc280 full actions: rename the single selected result. */
    private val _renameTarget = MutableStateFlow<RenameTarget?>(null)
    val renameTarget: StateFlow<RenameTarget?> = _renameTarget.asStateFlow()

    fun requestRenameSelected() {
        val file = uiState.value.selectedFiles.singleOrNull() ?: return
        _renameTarget.value = RenameTarget(file.id, file.name, isFolder = false)
    }

    fun dismissRename() {
        _renameTarget.value = null
    }

    fun confirmRename(newName: String) {
        val target = _renameTarget.value ?: return
        _renameTarget.value = null
        clearSelection()
        viewModelScope.launch {
            val result = fileRepository.renameFile(target.id, newName)
            (result as? AppResult.Failure)
                ?.let { _messages.tryEmit(it.error.toUiText()) }
        }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch {
            val outcome = makeAvailableOffline(ids, available = available)
            batchEnqueueSummaryOrNull(
                        outcome,
                        addedText = { "$it queued for download." },
                        nothingText = "Nothing was queued for download."
                    )?.let { _messages.tryEmit(batchEnqueueUiText(it)) }
        }
    }

    fun trashSelected() {
        val ids = uiState.value.selection.toList()
        clearSelection()
        viewModelScope.launch {
            // vc253: surface trash failures, never throw out of the VM.
            try {
                val result = withContext(NonCancellable) {
                    trashRepository.moveFilesToTrash(ids)
                }
                (result as? AppResult.Failure)
                    ?.let { _messages.tryEmit(it.error.toUiText()) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(UiText.Plain(e.message ?: "Could not move to trash"))
            }
        }
    }

    fun setQuery(value: String) {
        // vc240 item 1: a new query hides the old results — the old
        // selection must not act on files no longer shown (Gallery
        // clears on every filter change; Search now matches).
        if (query.value != value) clearSelection()
        query.update { value }
        markSearchPending()
    }

    fun setCategory(category: FileCategory?) {
        if (filters.value.category != category) clearSelection()
        filters.update {
            it.copy(
                category = category,
                // vc240 item 17: a type chosen in Documents/Archives
                // does not follow the user into another category.
                fileType = if (category == FileCategory.DOCUMENT ||
                    category == FileCategory.ARCHIVE
                ) {
                    it.fileType
                } else {
                    null
                }
            )
        }
        markSearchPending()
    }

    /** vc205 (report 84 note 2): choose a discovered type, or null for all types. */
    fun setFileType(type: String?) {
        if (filters.value.fileType != type) clearSelection()
        filters.update { it.copy(fileType = type) }
        markSearchPending()
    }

    fun setBackedUpOnly(value: Boolean) {
        if (filters.value.backedUpOnly != value) clearSelection()
        filters.update {
            it.copy(backedUpOnly = value, notBackedUpOnly = if (value) false else it.notBackedUpOnly)
        }
        markSearchPending()
    }

    fun setNotBackedUpOnly(value: Boolean) {
        if (filters.value.notBackedUpOnly != value) clearSelection()
        filters.update {
            it.copy(notBackedUpOnly = value, backedUpOnly = if (value) false else it.backedUpOnly)
        }
        markSearchPending()
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        sortTouched = true
        filters.update {
            it.copy(sortField = field, sortDirection = direction)
        }
        markSearchPending()
        // vc277: persist per surface so the next open (and after a
        // restart) resumes exactly this sort until he changes it.
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                prefs.copy(
                    browsingState = SortMemory.putSort(
                        prefs.browsingState, memorySurface, field.name, direction.name
                    )
                )
            }
        }
    }

    private var saveScrollJob: kotlinx.coroutines.Job? = null

    /** vc277: persist this surface's scroll place, debounced so a fling
     * is one DataStore write at rest, not one per frame. */
    fun saveScroll(index: Int, offset: Int) {
        val place = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
        if (place == lastSavedScroll) return
        lastSavedScroll = place
        saveScrollJob?.cancel()
        saveScrollJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400.milliseconds)
            settingsRepository.update { prefs ->
                prefs.copy(
                    browsingState = SortMemory.putScroll(
                        prefs.browsingState, memorySurface, place.first, place.second
                    )
                )
            }
        }
    }

    companion object {
        /** vc240 item 17: the disclosed result cap. */
        const val SEARCH_RESULT_LIMIT = 500
    }
}

/**
 * vc240 item 1: the only selection an action may ever see — ids still
 * present in the visible results. The raw selection can briefly hold
 * ids a query/filter change just hid; intersecting here (and clearing
 * on every query/filter change) means trash/download/share can never
 * touch a hidden file.
 */
internal fun visibleSelectionIds(
    selection: Set<String>,
    resultIds: List<String>
): Set<String> = selection.intersect(resultIds.toSet())
