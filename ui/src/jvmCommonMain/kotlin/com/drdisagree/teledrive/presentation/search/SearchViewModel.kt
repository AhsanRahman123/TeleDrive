package com.drdisagree.teledrive.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.components.planCopyLinks
import com.drdisagree.teledrive.presentation.components.planSelectionShare
import com.drdisagree.teledrive.presentation.files.CopyLinksRequest
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.ShareRequest
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_queued_for_download
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.core.files.BrowsingState
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** Queries only the local index; nothing remote happens while typing. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(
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

    private val query = MutableStateFlow("")
    private val filters = MutableStateFlow(SearchFilters())

    init {
        // vc235 item 20: the search text survives force stop, written
        // continuously (debounced) as he types; clear stays two-way.
        viewModelScope.launch {
            val saved = BrowsingState.get(
                settingsRepository.preferences.first().browsingState, "search.query"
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
    private val searching = MutableStateFlow(false)

    /**
     * vc240: searching tells from the keystroke/filter tap, through
     * the 250 ms debounce — before, the flag only rose after the
     * debounce elapsed, so typing sat on stale results (or a false
     * empty) saying nothing. Blank query + no filters is not a
     * search and clears the flag at once.
     */
    private fun markSearchPending() {
        val f = filters.value
        val active = query.value.isNotBlank() || f.category != null ||
            f.backedUpOnly || f.notBackedUpOnly || f.minSizeMb != null ||
            f.fileType != null
        searching.update { active }
    }

    private val results = combine(
        query.debounce(250.milliseconds).distinctUntilChanged(),
        filters
    ) { text, filterValues -> text to filterValues }
        .flatMapLatest { (text, filterValues) ->
            if (text.isBlank() && filterValues.category == null &&
                !filterValues.backedUpOnly && !filterValues.notBackedUpOnly &&
                filterValues.minSizeMb == null
            ) {
                flowOf(emptyList())
            } else {
                searching.update { true }
                fileRepository.observeFiles(
                    FileQuerySpec(
                        nameQuery = text.takeIf { it.isNotBlank() },
                        categories = filterValues.category?.let { listOf(it) } ?: emptyList(),
                        backedUpOnly = filterValues.backedUpOnly,
                        notBackedUpOnly = filterValues.notBackedUpOnly,
                        minSizeBytes = filterValues.minSizeMb?.let { it.toLong() * 1024 * 1024 },
                        showArchived = true,
                        sortField = filterValues.sortField,
                        sortDirection = filterValues.sortDirection
                    )
                ).map { list ->
                    searching.update { false }
                    // vc205 (report 84 note 2): the discovered type
                    // filter applies BEFORE the result cap, by the
                    // same label the files show (fileMatchesType), so
                    // choosing a type lists that type's files — not
                    // the first 500 files that happen to include some.
                    val typed = filterValues.fileType?.let { type ->
                        list.filter { fileMatchesType(it, type) }
                    } ?: list
                    typed.take(500)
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
                    FileQuerySpec(
                        nameQuery = text.takeIf { it.isNotBlank() },
                        categories = listOf(category),
                        backedUpOnly = filterValues.backedUpOnly,
                        notBackedUpOnly = filterValues.notBackedUpOnly,
                        minSizeBytes = filterValues.minSizeMb?.let { it.toLong() * 1024 * 1024 },
                        showArchived = true,
                        sortField = filterValues.sortField,
                        sortDirection = filterValues.sortDirection
                    )
                ).map { list -> fileTypeCounts(list) }
            }
        }

    private val folderResults = combine(
        query.debounce(250.milliseconds).distinctUntilChanged(),
        filters
    ) { text, filterValues -> text to filterValues }
        .flatMapLatest { (text, filterValues) ->
            val fileOnlyFilterActive = filterValues.category != null ||
                    filterValues.backedUpOnly ||
                    filterValues.notBackedUpOnly ||
                    filterValues.minSizeMb != null ||
                    filterValues.fileType != null
            if (text.isBlank() || fileOnlyFilterActive) {
                flowOf(emptyList())
            } else {
                fileRepository.searchFolders(
                    text,
                    showArchived = true,
                    sortField = filterValues.sortField,
                    sortDirection = filterValues.sortDirection
                )
            }
        }

    private val base: Flow<SearchUiState> = combine(
        query,
        filters,
        results,
        searching,
        folderResults
    ) { text, filterValues, resultList, isSearching, folderList ->
        SearchUiState(
            query = text,
            filters = filterValues,
            results = resultList,
            folders = folderList,
            searching = isSearching,
            searched = text.isNotBlank() || filterValues != SearchFilters()
        )
    }.combine(availableTypes) { state, types -> state.copy(fileTypes = types) }

    val uiState: StateFlow<SearchUiState> = combine(base, selection) { state, selected ->
        // Results change as the query does, so a selection cannot outlive them.
        state.copy(selection = selected.intersect(state.results.map { it.id }.toSet()))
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

    fun hasSelection(): Boolean = selection.value.isNotEmpty()

    fun copyToClipboardSelected() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.copy(CutItems(fileIds = ids, folderIds = emptyList(), isCut = false))
        _messages.tryEmit(
            UiText.Plain("Copied ${ids.size} item(s). Navigate to Files or a Gallery folder and press Ctrl+V.")
        )
    }

    fun cutSelected() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.cut(CutItems(fileIds = ids, folderIds = emptyList()))
        _messages.tryEmit(
            UiText.Plain("Cut ${ids.size} item(s). Navigate to Files or a Gallery folder and press Ctrl+V.")
        )
    }

    /** vc235 item 1: multi-select Share with link fallback. */
    fun shareSelected() {
        val ids = selection.value.toList()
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
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val plan = planCopyLinks(fileRepository.getFiles(ids))
            _copyLinksRequests.tryEmit(CopyLinksRequest(plan.linksText, plan.message()))
        }
    }

    fun downloadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            var queued = 0
            ids.forEach { id ->
                if (transferRepository.enqueueDownload(id) is AppResult.Success) queued++
            }
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun favoriteSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesFavorite(ids, true) }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            val queued = makeAvailableOffline(ids, available = available)
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun trashSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            withContext(NonCancellable) { trashRepository.moveFilesToTrash(ids) }
        }
    }

    fun setQuery(value: String) {
        query.update { value }
        markSearchPending()
    }

    fun setCategory(category: FileCategory?) {
        filters.update { it.copy(category = category) }
        markSearchPending()
    }

    /** vc205 (report 84 note 2): choose a discovered type, or null for all types. */
    fun setFileType(type: String?) {
        filters.update { it.copy(fileType = type) }
        markSearchPending()
    }

    fun setBackedUpOnly(value: Boolean) {
        filters.update {
            it.copy(backedUpOnly = value, notBackedUpOnly = if (value) false else it.notBackedUpOnly)
        }
        markSearchPending()
    }

    fun setNotBackedUpOnly(value: Boolean) {
        filters.update {
            it.copy(notBackedUpOnly = value, backedUpOnly = if (value) false else it.backedUpOnly)
        }
        markSearchPending()
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        filters.update {
            it.copy(sortField = field, sortDirection = direction)
        }
        markSearchPending()
    }
}
