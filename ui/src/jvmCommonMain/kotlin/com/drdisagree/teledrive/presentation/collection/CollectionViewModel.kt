package com.drdisagree.teledrive.presentation.collection

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.common.batchSummaryUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueSummaryOrNull
import com.drdisagree.teledrive.presentation.common.batchSkipReasonText
import com.drdisagree.teledrive.presentation.common.batchSummaryMessage
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.components.planCopyLinks
import com.drdisagree.teledrive.presentation.components.planSelectionShare
import com.drdisagree.teledrive.presentation.files.CopyLinksRequest
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.ShareRequest
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CollectionViewModel(
    savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard
) : ViewModel() {

    val type: CollectionType = runCatching {
        CollectionType.valueOf(savedStateHandle.toRoute<Route.Collection>().type)
    }.getOrDefault(CollectionType.FAVORITES)

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()
    private val _copyLinksRequests = MutableSharedFlow<CopyLinksRequest>(extraBufferCapacity = 2)
    val copyLinksRequests = _copyLinksRequests.asSharedFlow()

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()
    private val _selectionModeEnabled = MutableStateFlow(false)
    val selectionModeEnabled: StateFlow<Boolean> = _selectionModeEnabled.asStateFlow()

    private val _folderSelection = MutableStateFlow<Set<String>>(emptySet())
    val folderSelection: StateFlow<Set<String>> = _folderSelection.asStateFlow()

    val folders: StateFlow<List<DriveFolder>> = when (type) {
        CollectionType.FAVORITES -> fileRepository.observeFavoriteFolders()
        CollectionType.AVAILABLE_OFFLINE -> fileRepository.observeAvailableOfflineFolders()
        CollectionType.ARCHIVED -> fileRepository.observeArchivedFolders()
        CollectionType.HIDDEN -> fileRepository.observeHiddenFolders()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _allSelected = MutableStateFlow(false)
    val allSelected: StateFlow<Boolean> = _allSelected.asStateFlow()

    private var rangeBase: Pair<Set<String>, Set<String>>? = null

    private val spec = FileQuerySpec(
        favoritesOnly = type == CollectionType.FAVORITES,
        availableOfflineOnly = type == CollectionType.AVAILABLE_OFFLINE,
        hiddenOnly = type == CollectionType.HIDDEN,
        archivedOnly = type == CollectionType.ARCHIVED,
        showHidden = type == CollectionType.HIDDEN,
        showArchived = type == CollectionType.ARCHIVED,
        sortField = FileSortField.DATE_ADDED,
        sortDirection = SortDirection.DESCENDING
    )

    val previewSequence = PreviewSequence(
        favoritesOnly = type == CollectionType.FAVORITES,
        availableOfflineOnly = type == CollectionType.AVAILABLE_OFFLINE,
        hiddenOnly = type == CollectionType.HIDDEN,
        archivedOnly = type == CollectionType.ARCHIVED,
        sortField = FileSortField.DATE_ADDED,
        sortDirection = SortDirection.DESCENDING
    )

    val files: Flow<PagingData<DriveFile>> = fileRepository.pagedFiles(spec)
        .cachedIn(viewModelScope)

    /** Files on their way down, keyed by id; a null progress means not started yet. */
    val downloads: StateFlow<Map<String, Float?>> =
        if (type == CollectionType.AVAILABLE_OFFLINE) {
            transferRepository.observeActiveDownloads().map { tasks ->
                tasks.associate { task ->
                    task.fileId.orEmpty() to task.progress.takeIf {
                        task.state == TransferState.RUNNING && it > 0f
                    }
                }
            }
        } else {
            flowOf(emptyMap())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val missingCount: StateFlow<Int> =
        if (type == CollectionType.AVAILABLE_OFFLINE) {
            combine(fileRepository.observeAvailableOfflineMissingIds(), downloads) { ids, active ->
                ids.count { it !in active }
            }
        } else {
            flowOf(0)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun downloadMissing() {
        viewModelScope.launch {
            val outcome = makeAvailableOffline.downloadMissing()
            batchEnqueueSummaryOrNull(
                        outcome,
                        addedText = { "$it queued for download." },
                        nothingText = "Nothing was queued for download."
                    )?.let { _messages.tryEmit(batchEnqueueUiText(it)) }
        }
    }

    fun startSelectionMode() {
        _selectionModeEnabled.update { true }
    }

    fun selectFileForContext(id: String) {
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        if (id !in _selection.value) {
            _selection.update { setOf(id) }
            _folderSelection.update { emptySet() }
        }
    }

    fun selectFolderForContext(id: String) {
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        if (id !in _folderSelection.value) {
            _selection.update { emptySet() }
            _folderSelection.update { setOf(id) }
        }
    }

    fun toggleSelection(id: String) {
        _allSelected.update { false }
        _selection.update { if (id in it) it - id else it + id }
    }

    fun toggleFolderSelection(id: String) {
        _allSelected.update { false }
        _folderSelection.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        _selectionModeEnabled.update { false }
        _allSelected.update { false }
        _selection.update { emptySet() }
        _folderSelection.update { emptySet() }
    }

    /** Selects every file in this collection, including pages not loaded yet. */
    fun selectAll() {
        viewModelScope.launch {
            _selection.update { fileRepository.fileIds(spec).toSet() }
            _folderSelection.update { folders.value.map { folder -> folder.id }.toSet() }
            _allSelected.update { true }
        }
    }

    fun startRangeSelection() {
        rangeBase = _selection.value to _folderSelection.value
    }

    fun extendRangeSelection(
        fileIds: List<String>,
        folderIds: List<String>,
        shouldSelect: Boolean
    ) {
        val base = rangeBase ?: return
        _allSelected.update { false }
        _selection.update { if (shouldSelect) base.first + fileIds else base.first - fileIds.toSet() }
        _folderSelection.update { if (shouldSelect) base.second + folderIds else base.second - folderIds.toSet() }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    fun hasSelection(): Boolean = _selection.value.isNotEmpty() || _folderSelection.value.isNotEmpty()

    fun hasClipboardItems(): Boolean = clipboard.peek() != null

    fun copyToClipboardSelected() {
        val items = CutItems(
            fileIds = _selection.value.toList(),
            folderIds = _folderSelection.value.toList(),
            isCut = false
        )
        if (items.fileIds.isEmpty() && items.folderIds.isEmpty()) return
        clearSelection()
        clipboard.copy(items)
        _messages.tryEmit(
            UiText.Plain("Copied ${items.fileIds.size + items.folderIds.size} item(s). Navigate to Files and press Ctrl+V.")
        )
    }

    fun cutSelected() {
        val items = CutItems(
            fileIds = _selection.value.toList(),
            folderIds = _folderSelection.value.toList()
        )
        if (items.fileIds.isEmpty() && items.folderIds.isEmpty()) return
        clearSelection()
        clipboard.cut(items)
        _messages.tryEmit(
            UiText.Plain("Cut ${items.fileIds.size + items.folderIds.size} item(s). Navigate to Files and press Ctrl+V.")
        )
    }

    fun paste() {
        val items = clipboard.peek() ?: return
        val targetFolderId: String? = null
        if (items.isCut) {
            viewModelScope.launch {
                var moved = 0
                val skipped = mutableListOf<String>()
                if (items.fileIds.isNotEmpty()) {
                    when (val result = fileRepository.moveFiles(items.fileIds, targetFolderId)) {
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
                if (skipped.isEmpty()) clipboard.clearIfMatches(items)
            }
        } else {
            copyItems(items.fileIds, items.folderIds, targetFolderId)
        }
    }

    private fun copyItems(
        fileIds: List<String>,
        folderIds: List<String>,
        targetFolderId: String?
    ) {
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        viewModelScope.launch {
            // vc241: copy reports what landed and what was skipped, once.
            var copied = 0
            var total = fileIds.size
            val skipped = mutableListOf<String>()
            if (fileIds.isNotEmpty()) {
                when (val result = fileRepository.copyFiles(fileIds, targetFolderId)) {
                    is AppResult.Success -> {
                        copied += result.value
                        repeat(fileIds.size - result.value) {
                            skipped += "could not be copied"
                        }
                    }
                    is AppResult.Failure ->
                        repeat(fileIds.size) { skipped += batchSkipReasonText(result.error) }
                }
            }
            folderIds.forEach { folderId ->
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

    /** vc235 item 1: folders expand, local share + link fallback. */
    fun shareSelected() {
        val fileIds = _selection.value.toList()
        val folderIds = _folderSelection.value.toList()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap {
                fileRepository.fileIdsInTree(it)
            }).distinct()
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

    /** vc235 item 1: multi-select Copy link, folders expanded. */
    fun copyLinksSelected() {
        val fileIds = _selection.value.toList()
        val folderIds = _folderSelection.value.toList()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val ids = (fileIds + folderIds.flatMap {
                fileRepository.fileIdsInTree(it)
            }).distinct()
            val plan = planCopyLinks(fileRepository.getFiles(ids))
            _copyLinksRequests.tryEmit(CopyLinksRequest(plan.linksText, plan.message()))
        }
    }

    fun downloadSelected() {
        val fileIds = _selection.value.toList()
        val folderIds = _folderSelection.value.toList()
        clearSelection()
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

    fun removeFromCollection() {
        val ids = _selection.value.toList()
        val folderIds = _folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            when (type) {
                CollectionType.FAVORITES -> {
                    if (ids.isNotEmpty()) fileRepository.setFilesFavorite(ids, false)
                    folderIds.forEach { fileRepository.setFolderFavorite(it, false) }
                }

                CollectionType.AVAILABLE_OFFLINE ->
                    makeAvailableOffline(ids, folderIds, available = false)

                CollectionType.ARCHIVED -> {
                    if (ids.isNotEmpty()) fileRepository.setFilesArchived(ids, false)
                    folderIds.forEach { fileRepository.setFolderArchived(it, false) }
                }

                CollectionType.HIDDEN -> {
                    if (ids.isNotEmpty()) fileRepository.setFilesHidden(ids, false)
                    folderIds.forEach { fileRepository.setFolderHidden(it, false) }
                }
            }
        }
    }

    fun trashSelected() {
        val ids = _selection.value.toList()
        val folderIds = _folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            // vc253: surface trash failures, never throw out of the VM.
            try {
                if (ids.isNotEmpty()) {
                    (trashRepository.moveFilesToTrash(ids) as? AppResult.Failure)
                        ?.let { _messages.tryEmit(it.error.toUiText()) }
                }
                folderIds.forEach { folderId ->
                    (trashRepository.moveFolderToTrash(folderId) as? AppResult.Failure)
                        ?.let { _messages.tryEmit(it.error.toUiText()) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(UiText.Plain(e.message ?: "Could not move to trash"))
            }
        }
    }
}
