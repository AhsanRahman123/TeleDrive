package com.drdisagree.teledrive.presentation.files

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.publish.ParkedPublishActions
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.publish.ReplacePostResult
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.files.DeleteConsentRequest
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.ImportSource
import com.drdisagree.teledrive.core.files.minimalFolderRoots
import com.drdisagree.teledrive.core.files.WorkingCopyDecision
import com.drdisagree.teledrive.core.transfer.UploadCopyCleanupService
import com.drdisagree.teledrive.presentation.transfers.TransferProgressSession
import com.drdisagree.teledrive.core.files.orderImportSourcesForFirstBytes
import com.drdisagree.teledrive.core.files.planImportSources
import com.drdisagree.teledrive.core.files.workingCopyDecision
import com.drdisagree.teledrive.core.files.BrowsingState
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.fileKindCounts
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFilePath
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.common.ListPosition
import com.drdisagree.teledrive.presentation.common.batchSummaryUiText
import com.drdisagree.teledrive.presentation.common.batchEnqueueUiText
import com.drdisagree.teledrive.presentation.common.batchSkipReasonText
import com.drdisagree.teledrive.presentation.common.batchEnqueueSummaryOrNull
import com.drdisagree.teledrive.presentation.common.batchSummaryMessage
import com.drdisagree.teledrive.presentation.common.groupedSkipText
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.load
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.components.GridZoomLevel
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities
import com.drdisagree.teledrive.presentation.components.planCopyLinks
import com.drdisagree.teledrive.presentation.components.planSelectionShare
import com.drdisagree.teledrive.presentation.components.RangeFillTap
import com.drdisagree.teledrive.presentation.components.extremesFillSelection
import com.drdisagree.teledrive.presentation.components.rangeFillTapAction
import com.drdisagree.teledrive.presentation.components.zoomedIn
import com.drdisagree.teledrive.presentation.components.zoomedOut
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.info_sync_removed
import com.drdisagree.teledrive.resources.info_sync_replace_failed
import com.drdisagree.teledrive.resources.info_sync_replaced
import com.drdisagree.teledrive.resources.info_sync_retry_started
import com.drdisagree.teledrive.resources.files_cut_count
import com.drdisagree.teledrive.resources.files_import_failed
import com.drdisagree.teledrive.resources.files_import_preparing
import com.drdisagree.teledrive.resources.files_import_upload_cancelled
import com.drdisagree.teledrive.resources.files_moving_to_trash
import com.drdisagree.teledrive.resources.files_kept_offline_copies
import com.drdisagree.teledrive.resources.files_removed_local_copies
import com.drdisagree.teledrive.resources.files_root_name
import com.drdisagree.teledrive.resources.files_share_needs_local
import com.drdisagree.teledrive.resources.files_sync_result
import com.drdisagree.teledrive.resources.message_moved_to_trash_count
import com.drdisagree.teledrive.resources.message_nothing_to_download
import com.drdisagree.teledrive.resources.note_not_editable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import com.drdisagree.teledrive.core.common.SafeLog
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

internal data class FilesSelectionSnapshot(
    val fileIds: Set<String> = emptySet(),
    val folderIds: Set<String> = emptySet(),
    val selectionModeEnabled: Boolean = false,
    val allSelected: Boolean = false,
    /**
     * vc205 (report 84 note 7): true while the selection is exactly
     * what the range-fill button's last fill produced — the next tap
     * on that button then unselects everything (its tooltip says so).
     */
    val rangeFillArmed: Boolean = false
) {
    val count: Int get() = fileIds.size + folderIds.size
}

/** Selection mode remains visible throughout a range gesture, even when its range is empty. */
internal fun keepFilesSelectionMode(
    rangeSelectionActive: Boolean,
    selectedFileCount: Int,
    selectedFolderCount: Int
): Boolean = rangeSelectionActive || selectedFileCount > 0 || selectedFolderCount > 0

private data class KindBrowseState(
    val folders: List<DriveFolder>,
    val kind: FileKind?,
    val subtree: Boolean,
    val counts: List<Pair<FileKind, Int>>,
    val total: Int,
    val paths: Map<String, String>
)

@OptIn(ExperimentalCoroutinesApi::class)
class FilesViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val cacheRepository: CacheRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val syncRepository: SyncRepository,
    private val fileImporter: FileImporter,
    private val pendingShare: PendingShare,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard,
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    // vc199: per-file resolution of a durably parked publish (see
    // FileInfoSheet's parked section): the DAO owns the park state, the
    // scheduler re-runs the drain after an unpark, and
    // ParkedPublishActions owns the replace-from-local-copy machinery.
    private val fileDao: FileDao,
    private val publishScheduler: PublishScheduler,
    private val parkedPublishActions: ParkedPublishActions,
    private val backupDrives: com.drdisagree.teledrive.domain.repository.BackupDriveRepository? = null,
    // vc259: shared batch-count session + upload-copy cleanup, so files
    // still preparing count in the bubble/panel totals from the start
    // and leftover finished copies clear when a new batch begins.
    // Defaults keep direct constructions in tests working.
    private val progressSession: TransferProgressSession = TransferProgressSession(),
    private val uploadCopyCleanup: UploadCopyCleanupService? = null
) : ViewModel() {

    /**
     * This screen's folder, fixed by its navigation route: one destination (and one
     * ViewModel) per folder, as in the official app. Opening another folder is
     * navigation to a new destination, never a swap of this value. The workspace tabs
     * and their scroll positions live in [FilesWorkspaceViewModel], which outlives
     * any single folder destination.
     */
    private val folderId: String? = savedStateHandle.toRoute<Route.Files>().folderId

    val listPosition = ListPosition(savedStateHandle)

    // vc235 item 17: kind filter for this place, remembered per place in
    // the browsing-state memory (item 20). Subtree gathering is the default.
    private val placeKey: String = folderId ?: "root"
    private val kindFilter = MutableStateFlow<FileKind?>(null)
    private val includeSubfolders = MutableStateFlow(true)
    private var kindFilterTouched = false

    fun setKindFilter(kind: FileKind?) {
        kindFilterTouched = true
        // vc240 item 1: changing what is shown clears the selection —
        // a hidden file must never be acted on (Gallery parity; the
        // old code cleared only folders, leaving hidden files live).
        if (kindFilter.value != kind) clearSelection()
        kindFilter.value = kind
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                prefs.copy(
                    browsingState = BrowsingState.put(
                        prefs.browsingState, "files.kind.$placeKey", kind?.name
                    )
                )
            }
        }
    }

    fun setIncludeSubfolders(include: Boolean) {
        kindFilterTouched = true
        if (includeSubfolders.value != include) clearSelection()
        includeSubfolders.value = include
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                prefs.copy(
                    browsingState = BrowsingState.put(
                        prefs.browsingState,
                        "files.subtree.$placeKey",
                        include.toString()
                    )
                )
            }
        }
    }

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private val folderSelection = MutableStateFlow<Set<String>>(emptySet())
    val selectedFileIds: StateFlow<Set<String>> = selection.asStateFlow()
    val selectedFolderIds: StateFlow<Set<String>> = folderSelection.asStateFlow()
    private val _selectionModeEnabled = MutableStateFlow(false)
    val selectionModeEnabled: StateFlow<Boolean> = _selectionModeEnabled.asStateFlow()

    private val _working = MutableStateFlow<UiText?>(null)
    val working: StateFlow<UiText?> = _working.asStateFlow()

    private var rangeBase: Pair<Set<String>, Set<String>>? = null

    /**
     * vc205 (report 84 note 7): the (files, folders) pair the range-
     * fill button's last fill committed — the button's toggle memory.
     * Any other selection change clears it (see rangeFillTapAction).
     */
    private var lastRangeFill: Pair<Set<String>, Set<String>>? = null
    private val multiTouchAddedFiles = mutableSetOf<String>()
    private val multiTouchAddedFolders = mutableSetOf<String>()
    /**
     * Range selection is a gesture-level mode, not a consequence of the current range size.
     * In particular, dragging from an already-selected item temporarily removes items. The
     * selection toolbar must stay mounted until the pointer gesture ends, even if the range
     * momentarily becomes empty.
     */
    private var rangeSelectionActive = false
    private val _allSelected = MutableStateFlow(false)
    val allSelected: StateFlow<Boolean> = _allSelected.asStateFlow()

    private val _selectionSnapshot = MutableStateFlow(FilesSelectionSnapshot())
    internal val selectionSnapshot: StateFlow<FilesSelectionSnapshot> = _selectionSnapshot.asStateFlow()

    private fun publishSelectionSnapshot() {
        _selectionSnapshot.value = FilesSelectionSnapshot(
            fileIds = selection.value,
            folderIds = folderSelection.value,
            selectionModeEnabled = _selectionModeEnabled.value,
            allSelected = _allSelected.value,
            rangeFillArmed = rangeFillTapAction(
                lastRangeFill, selection.value, folderSelection.value
            ) == RangeFillTap.CLEAR
        )
    }

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    /** vc240 item 17: surface a plain message (e.g. unreadable pick). */
    fun notify(message: UiText) {
        _messages.tryEmit(message)
    }

    private val _folderInfoTarget = MutableStateFlow<DriveFolder?>(null)
    val folderInfoTarget: StateFlow<DriveFolder?> = _folderInfoTarget.asStateFlow()

    private val _editRequests = MutableSharedFlow<EditNoteRequest>(extraBufferCapacity = 2)
    val editRequests = _editRequests.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 2)
    val shareRequests = _shareRequests.asSharedFlow()

    private val _copyLinksRequests = MutableSharedFlow<CopyLinksRequest>(extraBufferCapacity = 2)
    val copyLinksRequests = _copyLinksRequests.asSharedFlow()

    private val _infoTarget = MutableStateFlow<DriveFile?>(null)
    val infoTarget: StateFlow<DriveFile?> = _infoTarget.asStateFlow()

    // vc191 S2 (Note 1): the info target's Drive folder path, derived from
    // the folder ancestry (DriveFilePath) when the sheet is opened.
    private val _infoFolderPath = MutableStateFlow<String?>(null)
    val infoFolderPath: StateFlow<String?> = _infoFolderPath.asStateFlow()

    private val _storageAudit = MutableStateFlow<StorageAuditSnapshot?>(null)
    val storageAudit: StateFlow<StorageAuditSnapshot?> = _storageAudit.asStateFlow()
    private var storageAuditFileIds: List<String> = emptyList()
    private var refreshAuditAfterConsent = false

    private val _copying = MutableStateFlow(false)
    val copying: StateFlow<Boolean> = _copying.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.update { true }
        viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            when (val result = syncRepository.fullResync()) {
                is AppResult.Success -> {
                    val stats = result.value
                    if (stats.inserted > 0 || stats.updated > 0) {
                        _messages.tryEmit(
                            UiText.Resource(
                                Res.string.files_sync_result,
                                stats.inserted,
                                stats.updated
                            )
                        )
                    }
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_REFRESH_VISIBLE_MS) delay((MIN_REFRESH_VISIBLE_MS - elapsed).milliseconds)
            _refreshing.update { false }
        }
    }

    private val currentFolder: Flow<DriveFolder?> =
        folderId?.let { fileRepository.observeFolder(it) }
            ?: MutableStateFlow<DriveFolder?>(null)

    private val querySpec: Flow<FileQuerySpec> =
        combine(
            settingsRepository.preferences,
            currentFolder,
            kindFilter,
            includeSubfolders
        ) { prefs, folder, kind, subtree ->
            FileQuerySpec(
                folderId = folderId,
                filterByFolder = true,
                folderSubtree = kind != null && subtree,
                categories = kind?.categories.orEmpty(),
                extensions = kind?.extensions.orEmpty(),
                excludeExtensions = kind?.excludeExtensions.orEmpty(),
                showHidden = folder?.isHidden == true,
                showArchived = folder?.isArchived == true,
                sortField = prefs.sortField,
                sortDirection = prefs.sortDirection
            )
        }.distinctUntilChanged()

    /** vc235 item 17: chip counts for the kinds present in this place. */
    private val kindCountsFlow: Flow<Pair<List<Pair<FileKind, Int>>, Int>> =
        combine(currentFolder, includeSubfolders) { folder, subtree -> folder to subtree }
            .flatMapLatest { (folder, subtree) ->
                fileRepository.observeFiles(
                    FileQuerySpec(
                        folderId = folderId,
                        filterByFolder = true,
                        folderSubtree = subtree,
                        showHidden = folder?.isHidden == true,
                        showArchived = folder?.isArchived == true
                    )
                ).map { files -> fileKindCounts(files) to files.size }
            }
            // vc248: chip counts scan the whole subtree; they must never
            // gate the folder's first paint. Empty counts first, real
            // counts land when the scan finishes.
            .flowOn(kotlinx.coroutines.Dispatchers.Default)
            // vc253: kind counts are decoration; a throw (e.g. a list
            // read failure) degrades to empty counts, never a crash.
            .catch { e ->
                if (e is CancellationException) throw e
                SafeLog.w("FilesViewModel", "Kind counts failed", e)
                emit(emptyList<Pair<FileKind, Int>>() to 0)
            }
            .onStart { emit(emptyList<Pair<FileKind, Int>>() to 0) }

    private val folderPathsFlow: Flow<Map<String, String>> =
        fileRepository.observeAllFolders()
            // vc262: paths only depend on (id, parentId, name); a
            // folders-table write that changes none of those (pending
            // publish flags, clocks) must not recompute every path in
            // a large library, and the computation itself is memoized
            // (one walk per folder chain, not one per folder).
            .map { folders -> folders.map { Triple(it.id, it.parentId, it.name) } }
            .distinctUntilChanged()
            .map { rows ->
                val byId = rows.associateBy { it.first }
                val memo = HashMap<String, String?>()
                fun pathOf(id: String, visiting: MutableSet<String>): String? {
                    memo[id]?.let { return it }
                    if (id in memo) return null
                    val row = byId[id] ?: return null
                    if (!visiting.add(id)) return null
                    val parentPath = row.second?.let { parentId ->
                        if (parentId in byId) pathOf(parentId, visiting) else null
                    }
                    visiting.remove(id)
                    val path = if (parentPath == null) row.third
                    else parentPath + DriveFilePath.SEPARATOR + row.third
                    memo[id] = path
                    return path
                }
                rows.mapNotNull { row ->
                    pathOf(row.first, mutableSetOf())?.let { row.first to it }
                }.toMap()
            }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)
            // vc248: all-folder paths are decoration for rows, not a gate.
            .onStart { emit(emptyMap()) }

    // vc260: Retry after a timed-out first load re-subscribes the
    // folder and paging queries instead of leaving the screen on an
    // endless Opening spinner.
    private val loadRetryGeneration = MutableStateFlow(0)

    fun retryLoad() {
        loadRetryGeneration.update { it + 1 }
    }

    private val currentFolders = combine(
        settingsRepository.preferences
            .map { it.sortField to it.sortDirection }.distinctUntilChanged(),
        currentFolder,
        loadRetryGeneration
    ) { sort, folder, _ -> sort to folder }.flatMapLatest { (sort, folder) ->
        val (sortField, sortDirection) = sort
        fileRepository.observeFolders(
            parentId = folderId,
            showHidden = folder?.isHidden == true,
            showArchived = folder?.isArchived == true,
            sortField = sortField,
            sortDirection = sortDirection
        )
    }

    val pagedFiles: Flow<PagingData<DriveFile>> =
        combine(querySpec, loadRetryGeneration) { spec, _ -> spec }
        .flatMapLatest { fileRepository.pagedFiles(it) }
        .cachedIn(viewModelScope)

    /**
     * Follows the selected rows, so an action taken from the menu updates the menu that is still
     * open.
     */
    private val selectionCapabilities: Flow<Pair<Set<String>, SelectionCapabilities>> = selection
        .flatMapLatest { ids ->
            if (ids.isEmpty()) {
                flowOf(ids to SelectionCapabilities.of(emptyList()))
            } else {
                flow {
                    fileRepository.reconcileLocalCopies(ids.toList())
                    emitAll(
                        fileRepository.observeFilesByIds(ids.toList())
                            .map { files -> ids to SelectionCapabilities.of(files) }
                    )
                }
            }
        }

    // Pinch zoom is a temporary, in-session adjustment only (same reconciliation as the
    // Gallery fix): the persisted Settings value (gridSize) stays the single source of
    // truth for the Files column count — a pinch records an override here instead of
    // rewriting the setting, and any later Settings change clears the override so the
    // new value applies immediately.
    private val gridZoomOverride = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            val prefs = settingsRepository.preferences.first()
            if (!kindFilterTouched) {
                kindFilter.value = FileKind.fromName(
                    BrowsingState.get(prefs.browsingState, "files.kind.$placeKey")
                )
                includeSubfolders.value =
                    BrowsingState.get(prefs.browsingState, "files.subtree.$placeKey")
                        ?.toBooleanStrictOrNull() ?: true
            }
        }
        viewModelScope.launch {
            settingsRepository.preferences
                .map { it.gridSize }
                .distinctUntilChanged()
                .collect { gridZoomOverride.value = null }
        }
    }

    private val effectivePreferences: Flow<UserPreferences> = combine(
        settingsRepository.preferences,
        gridZoomOverride
    ) { prefs, override ->
        if (override == null || override == prefs.gridSize) prefs
        else prefs.copy(gridSize = override)
    }

    val uiState: StateFlow<FilesUiState> = combine(
        effectivePreferences,
        selectionCapabilities,
        folderSelection,
        currentFolder,
        combine(
            currentFolders, kindFilter, includeSubfolders, kindCountsFlow, folderPathsFlow
        ) { folders, kind, subtree, counts, paths ->
            KindBrowseState(folders, kind, subtree, counts.first, counts.second, paths)
        }
    ) { prefs: UserPreferences, selectionState, selectedFolders, folder, browse ->
        val (selected, capabilities) = selectionState
        lastViewMode = prefs.viewMode; lastGridSize = prefs.gridSize
        FilesUiState(
            folderId = folderId,
            folderName = folder?.name?.let(UiText::Plain)
                ?: UiText.Resource(Res.string.files_root_name),
            breadcrumbs = breadcrumbsFor(folder),
            // Filtering is a view of files only; folders return on All.
            folders = if (browse.kind == null) browse.folders else emptyList(),
            kindFilter = browse.kind,
            includeSubfolders = browse.subtree,
            kindCounts = browse.counts,
            kindTotal = browse.total,
            folderPaths = browse.paths,
            selection = selected,
            folderSelection = selectedFolders,
            viewMode = prefs.viewMode,
            gridSize = prefs.gridSize,
            sortField = prefs.sortField,
            sortDirection = prefs.sortDirection,
            showHidden = prefs.showHiddenFiles,
            loaded = true,
            capabilities = capabilities
        )
    }.distinctUntilChanged()
        // vc253: last-resort guard — a combine throw keeps the previous
        // state instead of killing the process; the error is logged.
        .catch { e ->
            if (e is CancellationException) throw e
            SafeLog.w("FilesViewModel", "Files uiState failed", e)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesUiState(folderId = folderId, viewMode = lastViewMode, gridSize = lastGridSize))

    private suspend fun breadcrumbsFor(folder: DriveFolder?): List<FolderCrumb> {
        // vc193 Item 1c: this runs inside the uiState combine — a folder whose
        // parent chain hits a tangled/deleted row mid-walk must not take the
        // whole Files screen down with it. Degrade to the root-only trail;
        // the folder's own contents still load through the paging source.
        val trail = ArrayDeque<FolderCrumb>()
        var current = folder
        var guard = 0
        try {
            while (current != null && guard++ < MAX_BREADCRUMB_DEPTH) {
                trail.addFirst(FolderCrumb(current.id, UiText.Plain(current.name)))
                current = current.parentId?.let { fileRepository.getFolder(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trail.clear()
        }
        trail.addFirst(FolderCrumb(null, UiText.Resource(Res.string.files_root_name)))
        return trail.toList()
    }

    fun startSelectionMode() {
        _selectionModeEnabled.update { true }
        publishSelectionSnapshot()
    }

    fun selectFileForContext(fileId: String) {
        lastRangeFill = null
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        if (fileId !in selection.value) {
            selection.update { setOf(fileId) }
            folderSelection.update { emptySet() }
        }
        publishSelectionSnapshot()
    }

    fun selectFolderForContext(folderId: String) {
        lastRangeFill = null
        _selectionModeEnabled.update { true }
        _allSelected.update { false }
        if (folderId !in folderSelection.value) {
            selection.update { emptySet() }
            folderSelection.update { setOf(folderId) }
        }
        publishSelectionSnapshot()
    }

    fun toggleSelection(fileId: String) {
        lastRangeFill = null
        _allSelected.update { false }
        selection.update { current ->
            if (fileId in current) current - fileId else current + fileId
        }
        _selectionModeEnabled.value = keepFilesSelectionMode(
            rangeSelectionActive,
            selection.value.size,
            folderSelection.value.size
        )
        publishSelectionSnapshot()
    }

    fun toggleFolderSelection(folderId: String) {
        lastRangeFill = null
        _allSelected.update { false }
        folderSelection.update { current ->
            if (folderId in current) current - folderId else current + folderId
        }
        _selectionModeEnabled.value = keepFilesSelectionMode(
            rangeSelectionActive,
            selection.value.size,
            folderSelection.value.size
        )
        publishSelectionSnapshot()
    }

    /**
     * Multi-touch selection is additive: touching an already-selected item never removes it.
     * During a range gesture, these IDs are retained as additions to the range baseline.
     */
    fun selectFileForMultiTouch(fileId: String) {
        lastRangeFill = null
        _allSelected.value = false
        selection.update { it + fileId }
        if (rangeSelectionActive) multiTouchAddedFiles += fileId
        _selectionModeEnabled.value = true
        publishSelectionSnapshot()
    }

    fun selectFolderForMultiTouch(folderId: String) {
        lastRangeFill = null
        _allSelected.value = false
        folderSelection.update { it + folderId }
        if (rangeSelectionActive) multiTouchAddedFolders += folderId
        _selectionModeEnabled.value = true
        publishSelectionSnapshot()
    }

    fun clearSelection() {
        lastRangeFill = null
        rangeBase = null
        rangeSelectionActive = false
        multiTouchAddedFiles.clear()
        multiTouchAddedFolders.clear()
        _selectionModeEnabled.value = false
        _allSelected.value = false
        selection.value = emptySet()
        folderSelection.value = emptySet()
        publishSelectionSnapshot()
    }

    /**
     * Replaces the current selection with items discovered outside the visible folder listing,
     * such as results from the Empty Items scanner. The normal Files toolbar then owns all actions.
     */
    fun selectItems(fileIds: List<String>, folderIds: List<String>) {
        lastRangeFill = null
        rangeBase = null
        rangeSelectionActive = false
        selection.value = fileIds.toSet()
        folderSelection.value = folderIds.toSet()
        _allSelected.value = false
        _selectionModeEnabled.value = selection.value.isNotEmpty() || folderSelection.value.isNotEmpty()
        publishSelectionSnapshot()
    }

    fun selectAll() = selectAll(onComplete = null)

    fun selectAll(onComplete: (() -> Unit)?) {
        lastRangeFill = null
        viewModelScope.launch {
            try {
                val ids = fileRepository.fileIds(querySpec.first())
                folderSelection.update { uiState.value.folders.map { folder -> folder.id }.toSet() }
                selection.update { ids.toSet() }
                _selectionModeEnabled.update { ids.isNotEmpty() || folderSelection.value.isNotEmpty() }
                _allSelected.update { true }
                publishSelectionSnapshot()
            } finally {
                onComplete?.invoke()
            }
        }
    }

    // vc203 (report 82 note 6): invertSelection() was deleted with its only
    // caller, the selection top bar's Invert (SwapHoriz) button — Pranto
    // ordered the button and its behaviour removed.

    fun startRangeSelection() {
        lastRangeFill = null
        rangeBase = selection.value to folderSelection.value
        multiTouchAddedFiles.clear()
        multiTouchAddedFolders.clear()
        rangeSelectionActive = true
        _selectionModeEnabled.value = true
        publishSelectionSnapshot()
    }

    fun extendRangeSelection(
        fileIds: List<String>,
        folderIds: List<String>,
        shouldSelect: Boolean
    ) {
        val base = rangeBase ?: return
        _allSelected.update { false }
        selection.update {
            (if (shouldSelect) base.first + fileIds else base.first - fileIds.toSet()) +
                    multiTouchAddedFiles
        }
        folderSelection.update {
            (if (shouldSelect) base.second + folderIds else base.second - folderIds.toSet()) +
                    multiTouchAddedFolders
        }
        _selectionModeEnabled.value = keepFilesSelectionMode(
            rangeSelectionActive,
            selection.value.size,
            folderSelection.value.size
        )
        publishSelectionSnapshot()
    }

    fun endRangeSelection() {
        rangeBase = null
        rangeSelectionActive = false
        multiTouchAddedFiles.clear()
        multiTouchAddedFolders.clear()
        _selectionModeEnabled.value = keepFilesSelectionMode(
            rangeSelectionActive = false,
            selectedFileCount = selection.value.size,
            selectedFolderCount = folderSelection.value.size
        )
        publishSelectionSnapshot()
    }

    /**
     * The range-fill button (vc202 W5): selects the complete closed range
     * between the current selection's extremes — every folder and file from
     * the first selected item to the last, in the surface's combined order
     * (folders first, then files, exactly the drag's index space). The plan
     * is computed in ID space over the repository's full ordered id list
     * ([com.drdisagree.teledrive.presentation.components.extremesFillSelection]),
     * NOT over the paging items the header can peek: peek returns null for
     * items in never-loaded pages, and the vc200 button silently dropped
     * those from the fill, leaving a middle item unselected between two
     * selected neighbours. The commit goes through the same range-session
     * state as a drag fill (start -> extend -> end over the committed
     * snapshot), and is add-only.
     *
     * vc205 (report 84 note 7): the button also TOGGLES, like Select
     * all — a tap while the selection is still exactly what this
     * button's last fill produced unselects everything instead. The
     * decision is the pure [rangeFillTapAction]; any other selection
     * change disarms the toggle (see the mutators clearing
     * [lastRangeFill]), and the fill below is otherwise unchanged.
     */
    fun fillSelectionBetweenExtremes() {
        if (rangeFillTapAction(lastRangeFill, selection.value, folderSelection.value) ==
            RangeFillTap.CLEAR
        ) {
            clearSelection()
            return
        }
        viewModelScope.launch {
            val plan = extremesFillSelection(
                orderedFolderIds = uiState.value.folders.map { it.id },
                orderedFileIds = fileRepository.fileIds(querySpec.first()),
                selectedFolderIds = folderSelection.value,
                selectedFileIds = selection.value
            ) ?: return@launch
            startRangeSelection()
            extendRangeSelection(plan.second, plan.first, shouldSelect = true)
            endRangeSelection()
            lastRangeFill = selection.value to folderSelection.value
            publishSelectionSnapshot()
        }
    }

    fun zoomIn() = applyZoom(GridZoomLevel::zoomedIn)

    fun zoomOut() = applyZoom(GridZoomLevel::zoomedOut)

    private fun applyZoom(transform: (GridZoomLevel) -> GridZoomLevel) {
        viewModelScope.launch {
            val prefs = settingsRepository.preferences.first()
            val next = transform(
                GridZoomLevel(prefs.viewMode, gridZoomOverride.value ?: prefs.gridSize)
            )
            // Only the grid/list mode switch stays persisted (it is the view-mode
            // setting); the column count itself becomes a session-local override so a
            // stray pinch can never silently rewrite the Settings value.
            gridZoomOverride.value = next.gridSize
            if (next.viewMode != prefs.viewMode) {
                settingsRepository.update { it.copy(viewMode = next.viewMode) }
            }
        }
    }

    fun setViewMode(mode: ViewMode) {
        lastViewMode = mode
        updatePrefs { it.copy(viewMode = mode) }
    }

    fun setSort(field: FileSortField, direction: SortDirection) =
        updatePrefs { it.copy(sortField = field, sortDirection = direction) }

    /** vc259: returns the created folder so pickers can navigate into it. */
    suspend fun createFolderIn(parentId: String?, name: String): DriveFolder? =
        when (val result = fileRepository.createFolder(parentId, name)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> {
                _messages.tryEmit(result.error.toUiText())
                null
            }
        }

    fun createFolder(
        name: String,
        onCreated: (DriveFolder) -> Unit = {}
    ) {
        viewModelScope.launch {
            when (val result = fileRepository.createFolder(folderId, name)) {
                is AppResult.Success -> onCreated(result.value)
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    private val _renameTarget = MutableStateFlow<RenameTarget?>(null)
    val renameTarget: StateFlow<RenameTarget?> = _renameTarget.asStateFlow()

    fun requestRenameSelected() =
        requestRename(selection.value.singleOrNull(), folderSelection.value.singleOrNull())

    fun requestRename(fileId: String?, folderId: String?) {
        viewModelScope.launch {
            _renameTarget.value = when {
                fileId != null && folderId == null ->
                    fileRepository.getFile(fileId)?.let {
                        RenameTarget(it.id, it.name, isFolder = false)
                    }

                folderId != null && fileId == null ->
                    fileRepository.getFolder(folderId)?.let {
                        RenameTarget(it.id, it.name, isFolder = true)
                    }

                else -> null
            }
        }
    }

    fun dismissRename() {
        _renameTarget.value = null
    }

    fun confirmRename(newName: String) {
        val target = _renameTarget.value ?: return
        _renameTarget.value = null
        clearSelection()
        if (target.isFolder) renameFolder(target.id, newName) else renameFile(target.id, newName)
    }

    fun renameFile(fileId: String, newName: String) {
        viewModelScope.launch {
            fileRepository.renameFile(fileId, newName).let {
                if (it is AppResult.Failure) _messages.tryEmit(it.error.toUiText())
            }
        }
    }

    fun renameFolder(id: String, newName: String) {
        viewModelScope.launch {
            fileRepository.renameFolder(id, newName).let {
                if (it is AppResult.Failure) _messages.tryEmit(it.error.toUiText())
            }
        }
    }

    fun trashSelected() {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        val total = ids.size + folderIds.size
        clearSelection()
        _working.value = UiText.Resource(Res.string.files_moving_to_trash, total)
        viewModelScope.launch {
            // vc253: a trash failure must surface and must never leave
            // the working banner stuck or kill the process.
            var failure: AppResult.Failure? = null
            var threw = false
            try {
                withContext(NonCancellable) {
                    if (ids.isNotEmpty()) {
                        (trashRepository.moveFilesToTrash(ids) as? AppResult.Failure)
                            ?.let { failure = it }
                    }
                    folderIds.forEach { folderId ->
                        (trashRepository.moveFolderToTrash(folderId) as? AppResult.Failure)
                            ?.let { failure = it }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                threw = true
                SafeLog.w("FilesViewModel", "Trash selected failed", e)
                _messages.tryEmit(UiText.Plain(e.message ?: "Could not move to trash"))
            } finally {
                _working.value = null
            }
            when {
                failure != null -> _messages.tryEmit(failure!!.error.toUiText())
                !threw -> _messages.tryEmit(
                    UiText.Resource(Res.string.message_moved_to_trash_count, total)
                )
            }
        }
    }

    fun generateThumbnailsSelected() {
        val fileIds = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        if (fileIds.isEmpty() && folderIds.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            var newlyQueued = 0
            var alreadyQueued = 0
            if (fileIds.isNotEmpty()) {
                val result = cacheRepository.generateThumbnails(fileIds)
                newlyQueued += result.newlyQueued
                alreadyQueued += result.alreadyQueued
            }
            folderIds.forEach { id ->
                val result = cacheRepository.generateFolderThumbnails(id)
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

    fun uploadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            var queued = 0
            val skipped = mutableListOf<String>()
            ids.forEach { id ->
                when (val result = transferRepository.enqueueUpload(id)) {
                    is AppResult.Success -> queued++
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
            // vc241: a partial batch says what was skipped and why, grouped.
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

    fun downloadSelected() {
        val fileIds = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            val ids = (
                    fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }
                    ).distinct()
            if (ids.isEmpty()) {
                _messages.tryEmit(UiText.Resource(Res.string.message_nothing_to_download))
                return@launch
            }
            var queued = 0
            val skipped = mutableListOf<String>()
            ids.forEach { id ->
                when (val result = transferRepository.enqueueDownload(id)) {
                    is AppResult.Success -> queued++
                    is AppResult.Failure -> skipped += batchSkipReasonText(result.error)
                }
            }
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

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            val outcome = makeAvailableOffline(ids, folderIds, available)
            batchEnqueueSummaryOrNull(
                        outcome,
                        addedText = { "$it queued for download." },
                        nothingText = "Nothing was queued for download."
                    )?.let { _messages.tryEmit(batchEnqueueUiText(it)) }
        }
    }

    fun favoriteSelected(favorite: Boolean) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesFavorite(ids, favorite)
            folderIds.forEach { fileRepository.setFolderFavorite(it, favorite) }
        }
    }

    fun hideSelected(hidden: Boolean) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesHidden(ids, hidden)
            folderIds.forEach { fileRepository.setFolderHidden(it, hidden) }
        }
    }

    fun archiveSelected(archived: Boolean) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        viewModelScope.launch {
            if (ids.isNotEmpty()) fileRepository.setFilesArchived(ids, archived)
            folderIds.forEach { fileRepository.setFolderArchived(it, archived) }
        }
    }

    /** vc250: destination drives for cross-drive copy/move. */
    val destinationDrives: kotlinx.coroutines.flow.StateFlow<List<com.drdisagree.teledrive.domain.repository.BackupDriveInfo>> =
        kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    init {
        val repo = backupDrives
        if (repo != null) {
            viewModelScope.launch {
                // vc253: a collector throw here must degrade to an empty
                // destination list, never kill the process.
                repo.observeDestinationDrives()
                    .catch { e ->
                        if (e is CancellationException) throw e
                        SafeLog.w("FilesViewModel", "Destination drives failed", e)
                        emit(emptyList())
                    }
                    .collect { (destinationDrives as kotlinx.coroutines.flow.MutableStateFlow).value = it }
            }
        }
    }
    fun copySelectedToDrive(destChatId: Long) {
        val ids = selection.value.toList(); clearSelection()
        viewModelScope.launch { runCatching { backupDrives?.copyToDrive(ids, destChatId, "") } }
    }
    fun moveSelectedToDrive(destChatId: Long) {
        val ids = selection.value.toList(); clearSelection()
        viewModelScope.launch { runCatching { backupDrives?.moveToDrive(ids, destChatId, "") } }
    }

    fun moveSelected(targetFolderId: String?) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        move(ids, folderIds, targetFolderId)
    }

    fun cutSelected(): Boolean {
        val items = CutItems(selection.value.toList(), folderSelection.value.toList())
        val total = items.fileIds.size + items.folderIds.size
        if (total == 0) return false
        // Publish clipboard state before clearing selection so the action is immediately visible
        // to a following Ctrl+V without waiting for Compose to recompose.
        clipboard.cut(items)
        clearSelection()
        _messages.tryEmit(UiText.Resource(Res.string.files_cut_count, total))
        return true
    }

    fun copyToClipboardSelected(): Boolean {
        val items = CutItems(selection.value.toList(), folderSelection.value.toList(), isCut = false)
        val total = items.fileIds.size + items.folderIds.size
        if (total == 0) return false
        clipboard.copy(items)
        clearSelection()
        _messages.tryEmit(UiText.Plain("Copied $total item(s). Navigate to a destination and press Ctrl+V."))
        return true
    }

    fun dragPayloadForFile(fileId: String): String {
        val selectedFiles = selection.value
        val selectedFolders = folderSelection.value
        val includeSelection = fileId in selectedFiles
        return FileTabDragData(
            fileIds = if (includeSelection) selectedFiles.toList() else listOf(fileId),
            folderIds = if (includeSelection) selectedFolders.toList() else emptyList()
        ).encode()
    }

    fun dragPayloadForFolder(folderId: String): String {
        val selectedFiles = selection.value
        val selectedFolders = folderSelection.value
        val includeSelection = folderId in selectedFolders
        return FileTabDragData(
            fileIds = if (includeSelection) selectedFiles.toList() else emptyList(),
            folderIds = if (includeSelection) selectedFolders.toList() else listOf(folderId)
        ).encode()
    }

    fun handleTabDrop(payload: String, targetFolderId: String?, copy: Boolean): Boolean {
        val items = FileTabDragData.decode(payload) ?: return false
        if (items.fileIds.isEmpty() && items.folderIds.isEmpty()) return false
        clearSelection()
        if (copy) {
            copyItems(items.fileIds, items.folderIds, targetFolderId)
        } else {
            move(items.fileIds, items.folderIds, targetFolderId)
        }
        return true
    }

    fun hasClipboardItems(): Boolean = clipboard.peek() != null

    fun paste() {
        val items = clipboard.peek() ?: return
        if (items.isCut) {
            // Keep the cut payload until every requested move succeeds. If a destination
            // conflict or repository failure occurs, the user can retry without reselecting.
            move(items.fileIds, items.folderIds, folderId) {
                clipboard.clearIfMatches(items)
            }
        } else {
            copyItems(items.fileIds, items.folderIds, folderId)
        }
    }

    private fun move(
        ids: List<String>,
        folderIds: List<String>,
        targetFolderId: String?,
        onSuccess: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            // vc241: one summary — moved count is what actually exists and
            // moved, skips are grouped with reasons. onSuccess (clipboard
            // clear) still requires a fully clean move.
            var moved = 0
            val skipped = mutableListOf<String>()
            if (ids.isNotEmpty()) {
                when (val result = fileRepository.moveFiles(ids, targetFolderId)) {
                    is AppResult.Success -> {
                        val existing = fileRepository.getFiles(ids).size
                        moved += existing
                        repeat(ids.size - existing) { skipped += "file no longer exists" }
                    }
                    is AppResult.Failure -> {
                        _messages.tryEmit(result.error.toUiText())
                        return@launch
                    }
                }
            }
            folderIds.forEach { id ->
                when (val result = fileRepository.moveFolder(id, targetFolderId)) {
                    is AppResult.Success ->
                        if (fileRepository.getFolder(id) != null) moved++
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
            if (skipped.isEmpty()) onSuccess?.invoke()
        }
    }

    fun copySelected(targetFolderId: String?) {
        val ids = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        clearSelection()
        copyItems(ids, folderIds, targetFolderId)
    }

    private fun copyItems(ids: List<String>, folderIds: List<String>, targetFolderId: String?) {
        if (ids.isEmpty() && folderIds.isEmpty()) return
        _copying.update { true }
        viewModelScope.launch {
            try {
                var copiedItems = 0
                var totalItems = ids.size
                val skipped = mutableListOf<String>()

                if (ids.isNotEmpty()) {
                    when (val result = fileRepository.copyFiles(ids, targetFolderId)) {
                        is AppResult.Success -> {
                            copiedItems += result.value
                            repeat(ids.size - result.value) {
                                skipped += "could not be copied"
                            }
                        }
                        is AppResult.Failure ->
                            repeat(ids.size) { skipped += batchSkipReasonText(result.error) }
                    }
                }

                folderIds.forEach { sourceFolderId ->
                    when (val result = fileRepository.copyFolder(sourceFolderId, targetFolderId)) {
                        is AppResult.Success -> {
                            copiedItems += result.value.copiedItems
                            totalItems += result.value.totalItems
                            repeat(result.value.totalItems - result.value.copiedItems) {
                                skipped += "could not be copied"
                            }
                        }
                        is AppResult.Failure -> {
                            totalItems += 1
                            skipped += batchSkipReasonText(result.error)
                        }
                    }
                }

                if (totalItems > 0) {
                    _messages.tryEmit(
                        batchSummaryUiText(
                            batchSummaryMessage(
                                addedText = "Copied $copiedItems of $totalItems item(s).",
                                nothingText = "Nothing was copied.",
                                added = copiedItems,
                                skippedReasons = skipped
                            )
                        )
                    )
                }
            } finally {
                _copying.update { false }
            }
        }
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

    suspend fun folderName(id: String): String =
        fileRepository.getFolder(id)?.name.orEmpty()

    suspend fun parentFolderId(id: String): String? = fileRepository.getFolder(id)?.parentId

    private val _deleteConsentRequests =
        MutableSharedFlow<DeleteConsentRequest>(extraBufferCapacity = 1)
    val deleteConsentRequests = _deleteConsentRequests.asSharedFlow()
    private var pendingLocalCopyIds: List<String> = emptyList()

    fun inspectSelectedStorage() {
        val fileIds = selection.value.toList()
        val folderIds = folderSelection.value.toList()
        viewModelScope.launch {
            // A folder audit expands to all library files beneath that folder so the user
            // can inspect each managed copy and TDLib path before choosing what to keep.
            storageAuditFileIds = (fileIds + folderIds.flatMap { folderId ->
                fileRepository.fileIdsInTree(folderId)
            }).distinct()
            loadStorageAudit(storageAuditFileIds)
        }
    }

    fun refreshStorageAudit() {
        if (storageAuditFileIds.isNotEmpty()) loadStorageAudit(storageAuditFileIds)
    }

    fun dismissStorageAudit() {
        _storageAudit.value = null
        storageAuditFileIds = emptyList()
    }

    fun deleteAuditedLocalCopies() {
        val ids = storageAuditFileIds
        if (ids.isEmpty()) return
        refreshAuditAfterConsent = true
        removeLocalCopies(ids, refreshAudit = true)
    }

    fun deleteLocalCopies() {
        val ids = selection.value.toList()
        clearSelection()
        removeLocalCopies(ids)
    }

    fun retryLocalCopyRemoval() {
        removeLocalCopies(pendingLocalCopyIds, refreshAudit = refreshAuditAfterConsent)
    }

    private fun removeLocalCopies(ids: List<String>, refreshAudit: Boolean = false) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            when (val result = fileRepository.deleteLocalCopy(ids)) {
                is AppResult.Success -> {
                    val consent = result.value.consentRequest
                    if (consent != null) {
                        pendingLocalCopyIds = ids
                        refreshAuditAfterConsent = refreshAudit
                        _deleteConsentRequests.tryEmit(consent)
                    } else {
                        pendingLocalCopyIds = emptyList()
                        refreshAuditAfterConsent = false
                        val cleanup = result.value
                        val summary = buildString {
                            append("Removed ")
                            append(cleanup.deletedCount)
                            append(" Pranto Drive-managed local copies.")
                            if (cleanup.keptOffline > 0) {
                                append(" Kept ")
                                append(cleanup.keptOffline)
                                append(" Available Offline files.")
                            }
                            if (cleanup.keptUnmanaged > 0) {
                                append(" Preserved ")
                                append(cleanup.keptUnmanaged)
                                append(" external/original locations because Pranto Drive does not own those files.")
                            }
                            if (cleanup.unverifiedCount > 0) {
                                append(" Left ")
                                append(cleanup.unverifiedCount)
                                append(" files untouched because their TDLib location could not be verified.")
                            }
                            if (cleanup.failedCount > 0) {
                                append(" ")
                                append(cleanup.failedCount)
                                append(" cleanup operations failed; refresh the storage audit to inspect them.")
                            }
                        }
                        _messages.tryEmit(UiText.Plain(summary))
                        if (refreshAudit) loadStorageAudit(ids)
                    }
                }

                is AppResult.Failure -> {
                    _messages.tryEmit(result.error.toUiText())
                    if (refreshAudit) loadStorageAudit(ids)
                }
            }
        }
    }

    private fun loadStorageAudit(ids: List<String>) {
        if (ids.isEmpty()) return
        _storageAudit.update { current -> current?.copy(loading = true) }
        viewModelScope.launch {
            val files = try {
                fileRepository.getFiles(ids)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _storageAudit.value = StorageAuditSnapshot(
                    loading = false,
                    instanceRoot = storagePaths.filesDir.parentFile?.absolutePath.orEmpty(),
                    roots = emptyList(),
                    files = emptyList(),
                    lastCheckedAt = System.currentTimeMillis(),
                    error = error.message ?: "Could not load file records"
                )
                return@launch
            }

            val preferences = settingsRepository.preferences.first()
            val configuredDownloads = preferences.downloadDirectory
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
            val downloadsBase = configuredDownloads
                ?: storagePaths.externalStorageRoot?.let { root -> File(root, "Download") }
                ?: File(System.getProperty("user.home").orEmpty(), "Downloads")
            val downloadsRoot = File(downloadsBase, "TeleDrive")
            val appDataRoot = storagePaths.filesDir.parentFile ?: storagePaths.filesDir
            val appDataEnvironmentProfile = System.getenv("APPDATA")
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it, "TeleDrive") }
            val typicalWindowsProfile = System.getProperty("os.name").orEmpty()
                .contains("win", ignoreCase = true)
                .takeIf { it }
                ?.let {
                    File(System.getProperty("user.home").orEmpty(), "AppData/Roaming/TeleDrive")
                }
            val tdlibRoot = File(storagePaths.filesDir, "tdlib")
            val tdlibFiles = File(tdlibRoot, "files")
            val roots = buildList {
                add(StorageAuditRoot("This app instance / profile", appDataRoot.absolutePath, appDataRoot.exists(), true))
                add(StorageAuditRoot("Build working directory", System.getProperty("user.dir").orEmpty(), File(System.getProperty("user.dir").orEmpty()).isDirectory, true))
                appDataEnvironmentProfile?.let {
                    add(
                        StorageAuditRoot(
                            "Current process APPDATA profile",
                            it.absolutePath,
                            it.exists(),
                            true
                        )
                    )
                }
                typicalWindowsProfile?.let {
                    add(
                        StorageAuditRoot(
                            "Typical Windows installed-app profile",
                            it.absolutePath,
                            it.exists(),
                            true
                        )
                    )
                }
                add(StorageAuditRoot("App files and database", storagePaths.filesDir.absolutePath, storagePaths.filesDir.exists(), true))
                add(StorageAuditRoot("Room database", File(storagePaths.filesDir, "teledrive.db").absolutePath, File(storagePaths.filesDir, "teledrive.db").isFile, false, File(storagePaths.filesDir, "teledrive.db").length()))
                add(StorageAuditRoot("Settings file", File(File(storagePaths.filesDir, "datastore"), "settings.preferences_pb").absolutePath, File(File(storagePaths.filesDir, "datastore"), "settings.preferences_pb").isFile, false, File(File(storagePaths.filesDir, "datastore"), "settings.preferences_pb").length()))
                add(StorageAuditRoot("TDLib database", File(tdlibRoot, "db").absolutePath, File(tdlibRoot, "db").isDirectory, true))
                add(StorageAuditRoot("TDLib local file cache", tdlibFiles.absolutePath, tdlibFiles.isDirectory, true))
                add(StorageAuditRoot("Pranto Drive-owned upload copies", File(storagePaths.filesDir, "local-copies").absolutePath, File(storagePaths.filesDir, "local-copies").isDirectory, true))
                add(StorageAuditRoot("App cache", storagePaths.cacheDir.absolutePath, storagePaths.cacheDir.isDirectory, true))
                add(StorageAuditRoot("Download destination", downloadsRoot.absolutePath, downloadsRoot.isDirectory, true))
            }
            val managedRoots = roots
                .filter { it.label in setOf(
                    "TDLib local file cache",
                    "Pranto Drive-owned upload copies",
                    "Download destination"
                ) }
                .map { File(it.path) } +
                listOf(File(storagePaths.filesDir, "imports"), File(storagePaths.filesDir, "notes"))

            val entries = files.map { driveFile ->
                val localFile = driveFile.localPath?.let(::File)
                val remoteInfoResult = driveFile.remoteFileId?.let { remoteId ->
                    try {
                        Result.success(telegramClient.resolveFile(remoteId))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                }
                val remoteInfo = remoteInfoResult?.getOrNull()
                val tdlibPath = remoteInfo?.localPath
                val nativeFile = tdlibPath?.let(::File)
                val localManaged = driveFile.localPath?.let { path ->
                    isWithinManagedRoots(path, managedRoots)
                } ?: false
                StorageAuditFile(
                    id = driveFile.id,
                    name = driveFile.name,
                    expectedSizeBytes = driveFile.sizeBytes,
                    localPath = driveFile.localPath,
                    localExists = localFile?.isFile == true,
                    localSizeBytes = localFile?.takeIf { it.isFile }?.length(),
                    localIsTeleDriveManaged = localManaged,
                    telegramChatId = driveFile.chatId,
                    telegramMessageId = driveFile.messageId,
                    telegramRemoteFileId = driveFile.remoteFileId,
                    tdlibFileId = remoteInfo?.fileId,
                    tdlibPath = tdlibPath,
                    tdlibPathExists = nativeFile?.isFile == true,
                    tdlibPathIsTeleDriveManaged = remoteInfo != null &&
                            (tdlibPath == null ||
                                    isWithinManagedRoots(tdlibPath, managedRoots)),
                    tdlibSizeBytes = nativeFile?.takeIf { it.isFile }?.length(),
                    tdlibDownloadComplete = remoteInfo?.isDownloadingCompleted,
                    tdlibCanBeDeleted = remoteInfo?.canBeDeleted,
                    tdlibError = remoteInfoResult?.exceptionOrNull()?.message
                )
            }

            _storageAudit.value = StorageAuditSnapshot(
                loading = false,
                instanceRoot = appDataRoot.absolutePath,
                roots = roots,
                files = entries,
                lastCheckedAt = System.currentTimeMillis()
            )
        }
    }

    private fun isWithinManagedRoots(path: String, roots: List<File>): Boolean {
        val candidate = runCatching { File(path).canonicalFile.toPath() }.getOrNull()
            ?: return false
        return roots.any { root ->
            val normalizedRoot = runCatching { root.canonicalFile.toPath() }.getOrNull()
                ?: return@any false
            candidate.startsWith(normalizedRoot)
        }
    }

    val sharedUris: StateFlow<List<String>> = pendingShare.uris

    fun acceptShare(uris: List<String>, target: String?) {
        pendingShare.clear()
        importAndUpload(uris, target)
    }

    fun dismissShare() = pendingShare.clear()

    /**
     * Imports run outside viewModelScope: preparing a large pick can take
     * minutes, and leaving this screen must not silently cancel it.
     */
    private val importScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * vc256 (Pranto 2026-12-21 evening): uploads NEVER block. No duplicate
     * sheet, no folder-conflict dialog, no pre-scan hashing delay — the
     * batch he picked uploads exactly as it is, duplicates included, and
     * a folder name clash merges into the existing folder as-is
     * (resolveImportFolder). Duplicates are cleaned later with the
     * Duplicate Manager. Every route (file/folder/multi-folder picker,
     * share acceptShare, desktop drop) funnels through here.
     */
    fun importAndUpload(uris: List<String>, target: String? = folderId) {
        if (uris.isEmpty()) return
        importScope.launch {
            // Capture before expanding. Cancel all invalidates this token
            // even if the import has not reached its first upload yet.
            val uploadGeneration = transferRepository.uploadQueueGeneration()
            // vc254: parent + child both picked uploads the child once;
            // same-named folders from different parents in one batch keep
            // both (planImportSources renames the later top, never merges
            // two different picked folders into one).
            val plainPaths = uris.filter { it.startsWith("/") }
            val roots = if (plainPaths.size == uris.size) minimalFolderRoots(uris) else uris
            val sources = planImportSources(roots.flatMap { uri -> fileImporter.expand(uri) })
            runImport(sources, target, uploadGeneration)
        }
    }

    private suspend fun runImport(
        sources: List<ImportSource>,
        target: String?,
        uploadGeneration: Long
    ) {
        // vc279 Note 35: no "Preparing…" snackbar — it sat over
        // rows/nav and went stale beside the island. The island,
        // Transfers and the folder counts carry preparing live.
        // vc259: leftover finished-upload copies clear now, in the
        // background, instead of gating this batch later. Only proven
        // managed working copies are touched (cleanup service gates);
        // originals are never deleted.
        uploadCopyCleanup?.let { cleanup ->
            importScope.launch { runCatching { cleanup.retryPending("import-start") } }
        }
        // vc259: every picked file counts in the batch totals from the
        // start, while it is still preparing — bubble, panel and toast
        // agree on the total instead of growing one file at a time.
        val pendingFiles = sources.count { !it.folderOnly }
        // vc276: pending bytes join the percent denominator
        // from pick time (Note 48 false 100%).
        val pendingBytes = sources
            .filter { !it.folderOnly }.sumOf { it.sizeBytes }
        progressSession.addPendingImports(pendingFiles, pendingBytes)
        // vc276 (Note 75): smallest known file imports/enqueues
        // first; a large first pick must not delay first bytes
        // for the whole batch behind its managed-storage copy.
        val orderedSources = orderImportSourcesForFirstBytes(sources)
        var pendingRemaining = pendingFiles
        var pendingRemainingBytes = pendingBytes
        try {
        var imported = 0
        var emptyPlaceholders = 0
        var localImports = 0
        var uploadsCancelled = false
        var failed = 0
        var foldersCreated = 0
        var spaceWaitingAnnounced = false
        // Guardian fix: pacing caps growth above this baseline; retained
        // copies already on the phone never stall the batch.
        val workingCopyBaseline = managedCopiesBytes()
        val failedReasons = mutableListOf<String>()
        for (source in orderedSources) {
          // vc273: how this source leaves the preparing count —
          // enqueued (batch total must not dip while the DB
          // totals catch up) or dropped (truthfully leaves).
          var pendingEnqueued = false
          try {
            // vc254 cancel mid-batch: Cancel all in Transfers advances the
            // generation; stop importing instead of queueing behind it.
            if (transferRepository.uploadQueueGeneration() != uploadGeneration) {
                uploadsCancelled = true
                break
            }
            val destination = fileRepository.resolveImportFolder(
                source.relativeFolder,
                target
            )
            if (source.folderOnly) {
                foldersCreated++
                continue
            }
            // vc254 low-storage pacing: imports copy into managed storage
            // before upload, so a big batch must not copy gigabytes ahead of
            // the queue on a nearly full phone. Wait for uploaded copies to
            // be cleaned up; originals are never touched.
            when (awaitWorkingCopyRoom(source, uploadGeneration, workingCopyBaseline) {
                if (!spaceWaitingAnnounced) {
                    spaceWaitingAnnounced = true
                    uploadCopyCleanup?.let { cleanup ->
                        importScope.launch {
                            runCatching { cleanup.retryPending("import-space-wait") }
                        }
                    }
                    _messages.tryEmit(
                        UiText.Plain(
                            "Preparing your files. Phone space is low, so " +
                                "finished upload copies are being cleared first."
                        )
                    )
                }
            }) {
                WorkingCopyRoom.CANCELLED -> {
                    uploadsCancelled = true
                    break
                }
                WorkingCopyRoom.NO_SPACE -> {
                    failed++
                    failedReasons += "not enough free space for a working copy"
                    continue
                }
                WorkingCopyRoom.READY -> Unit
            }
            val file = fileImporter.import(source.reference)
            if (file == null) {
                failed++
                failedReasons += "could not be read"
                continue
            }
            // vc256: always a brand-new file. Never the existing row,
            // never a revived trashed copy, never a server copy instead,
            // never a silent skip — a duplicate uploads as its own copy
            // in the target folder, same name kept both.
            val importResult =
                fileRepository.importLocalFileAsNew(
                    file.path, destination, file.name, file.contentHash
                )
            when (
                val result = importResult
            ) {
                is AppResult.Success -> {
                    val drive = result.value
                    localImports++
                    if (drive.sizeBytes == 0L) {
                        // Zero-byte placeholder (2026-12-24):
                        // kept in the folder list for structure
                        // and counts, never queued — Telegram
                        // cannot store a 0-byte file. Not a
                        // failure, never blocks the batch.
                        emptyPlaceholders++
                    } else if (!uploadsCancelled) {
                        when (
                            val result = transferRepository.enqueueUploadForGeneration(
                                drive.id,
                                uploadGeneration
                            )
                        ) {
                            is AppResult.Success -> {
                                if (result.value) {
                                    imported++
                                    pendingEnqueued = true
                                } else uploadsCancelled = true
                            }
                            is AppResult.Failure -> {
                                failed++
                                failedReasons += batchSkipReasonText(result.error)
                            }
                        }
                    }
                }

                is AppResult.Failure -> {
                    fileImporter.discard(file)
                    failed++
                    failedReasons += batchSkipReasonText(result.error)
                }
            }
          } finally {
            if (!source.folderOnly && pendingRemaining > 0) {
                pendingRemaining--
                pendingRemainingBytes -= source.sizeBytes
                if (pendingEnqueued) {
                    progressSession.pendingImportEnqueued(
                        source.sizeBytes
                    )
                } else {
                    progressSession.pendingImportDropped(
                        source.sizeBytes
                    )
                }
            }
          }
        }
        val summary = if (!uploadsCancelled && imported == 0 &&
            failed == 0 && emptyPlaceholders > 0 && foldersCreated == 0
        ) {
            UiText.Plain(emptyPlaceholderText(emptyPlaceholders))
        } else if (!uploadsCancelled && imported == 0 && failed == 0 &&
            foldersCreated > 0
        ) {
            UiText.Plain(
                if (foldersCreated == 1) "Created 1 empty folder."
                else "Created $foldersCreated folders."
            )
        } else if (uploadsCancelled) {
            UiText.Resource(Res.string.files_import_upload_cancelled, localImports)
        } else {
            importSummary(imported, failed)
        }
        // vc241: one message — the summary plus the grouped skip reasons.
        // (Two emits would replace each other on the snackbar host, so the
        // first would never be read.)
        val summaryWithPlaceholders = if (
            emptyPlaceholders > 0 && imported > 0
        ) {
            UiText.Plain(
                summary.load() + ". " +
                    emptyPlaceholderText(emptyPlaceholders)
            )
        } else {
            summary
        }
        _messages.tryEmit(
            if (failedReasons.isEmpty()) {
                summaryWithPlaceholders
            } else {
                batchEnqueueUiText(
                    summaryWithPlaceholders.load() + " Skipped ${groupedSkipText(failedReasons)}."
                )
            }
        )
        } finally {
            // Cancel/exception paths: never leave phantom preparing
            // files in the batch counts.
            if (pendingRemaining > 0) {
                progressSession.addPendingImports(
                    -pendingRemaining, -pendingRemainingBytes
                )
                pendingRemaining = 0
                pendingRemainingBytes = 0L
            }
        }
    }

    private enum class WorkingCopyRoom { READY, CANCELLED, NO_SPACE }

    /**
     * vc254: bounds growth of managed working copies waiting for upload
     * above the batch baseline (retained copies never stall), with a
     * no-progress escape so the wait is always bounded.
     * Only platforms that auto-remove managed copies after upload pace here;
     * elsewhere copies are user-controlled and behaviour is unchanged.
     */
    private fun managedCopiesBytes(): Long =
        File(storagePaths.filesDir, "local-copies").listFiles().orEmpty()
            .sumOf { if (it.isFile) it.length() else 0L }

    private suspend fun awaitWorkingCopyRoom(
        source: ImportSource,
        uploadGeneration: Long,
        baselineBytes: Long,
        onWaiting: () -> Unit
    ): WorkingCopyRoom {
        if (!storagePaths.autoRemoveManagedCopiesAfterUpload) return WorkingCopyRoom.READY
        val sourceSize = runCatching { File(source.reference).length() }.getOrDefault(0L)
        var bestCopiesBytes = Long.MAX_VALUE
        var lastProgressAt = System.currentTimeMillis()
        while (true) {
            val copiesBytes = managedCopiesBytes()
            if (copiesBytes < bestCopiesBytes) {
                bestCopiesBytes = copiesBytes
                lastProgressAt = System.currentTimeMillis()
            }
            val usable = runCatching { storagePaths.filesDir.usableSpace }
                .getOrDefault(Long.MAX_VALUE)
            when (
                workingCopyDecision(
                    copiesBytes = copiesBytes,
                    baselineBytes = baselineBytes,
                    sourceSize = sourceSize,
                    usableBytes = usable,
                    capBytes = WORKING_COPY_CAP_BYTES,
                    reserveBytes = WORKING_COPY_RESERVE_BYTES,
                    minReserveBytes = WORKING_COPY_MIN_RESERVE_BYTES,
                    noProgressMs = System.currentTimeMillis() - lastProgressAt,
                    noProgressLimitMs = WORKING_COPY_NO_PROGRESS_MS
                )
            ) {
                WorkingCopyDecision.READY -> return WorkingCopyRoom.READY
                WorkingCopyDecision.NO_SPACE -> return WorkingCopyRoom.NO_SPACE
                WorkingCopyDecision.WAIT -> Unit
            }
            onWaiting()
            delay(1_500)
            if (transferRepository.uploadQueueGeneration() != uploadGeneration) {
                return WorkingCopyRoom.CANCELLED
            }
        }
    }

    /**
     * vc256 truthful completion: what is uploading and what failed —
     * duplicates are never skipped, so there is no duplicate wording.
     * View opens Transfers (opensTransfers).
     */
    private fun importSummary(imported: Int, failed: Int): UiText {
        val parts = mutableListOf<String>()
        if (imported > 0) parts += "Uploading $imported"
        if (failed > 0) parts += "$failed failed"
        if (parts.isEmpty()) return UiText.Resource(Res.string.files_import_failed)
        val text = parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        return UiText.Plain(
            text,
            opensTransfers = imported > 0,
            dismissible = failed > 0
        )
    }

    fun editSelectedNote() {
        val fileId = selection.value.singleOrNull() ?: return
        clearSelection()
        viewModelScope.launch {
            val file = fileRepository.getFiles(listOf(fileId)).firstOrNull() ?: return@launch
            if (!MimeTypes.isText(file.mimeType)) {
                _messages.tryEmit(UiText.Resource(Res.string.note_not_editable))
                return@launch
            }
            _editRequests.tryEmit(
                EditNoteRequest(fileId = file.id, title = file.name.substringBeforeLast('.'))
            )
        }
    }

    /** vc235 item 1: expand folders, dedupe, local share + link fallback. */
    private suspend fun expandedSelectionFiles(): List<DriveFile> {
        val ids = (selection.value.toList() +
            folderSelection.value.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
        return fileRepository.getFiles(ids)
    }

    fun shareSelected() {
        if (selection.value.isEmpty() && folderSelection.value.isEmpty()) return
        viewModelScope.launch {
            val files = expandedSelectionFiles()
            clearSelection()
            if (files.isEmpty()) {
                _messages.tryEmit(UiText.Plain("Nothing to share in that selection."))
                return@launch
            }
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
        if (selection.value.isEmpty() && folderSelection.value.isEmpty()) return
        viewModelScope.launch {
            val files = expandedSelectionFiles()
            clearSelection()
            val plan = planCopyLinks(files)
            _copyLinksRequests.tryEmit(CopyLinksRequest(plan.linksText, plan.message()))
        }
    }

    /** vc191 S2 (Note 1): the Drive folder path of [file], from the real folder ancestry. */
    private suspend fun infoFolderPathFor(file: DriveFile): String? =
        DriveFilePath.folderPath(
            file.folderId,
            fileRepository.observeAllFolders().first().associateBy { it.id }
        )

    fun showInfo(file: DriveFile) {
        viewModelScope.launch {
            _infoFolderPath.update { infoFolderPathFor(file) }
            _infoTarget.update { file }
        }
    }

    fun showInfoForSelection() {
        val fileId = selection.value.singleOrNull()
        val folderId = folderSelection.value.singleOrNull()
        viewModelScope.launch {
            when {
                fileId != null ->
                    fileRepository.getFiles(listOf(fileId)).firstOrNull()?.let { file ->
                        _infoFolderPath.update { infoFolderPathFor(file) }
                        _infoTarget.update { file }
                    }

                folderId != null ->
                    uiState.value.folders.firstOrNull { it.id == folderId }?.let { folder ->
                        _folderInfoTarget.update { folder }
                    }
            }
            clearSelection()
        }
    }

    fun dismissFolderInfo() = _folderInfoTarget.update { null }

    fun dismissInfo() {
        _infoTarget.update { null }
        _infoFolderPath.update { null }
    }

    /**
     * vc199 "Retry now" on a parked file: lift exactly this row's park
     * (the DAO leaves it one recorded failure below the cap) and kick the
     * scheduler — the next drain gives it exactly one fresh attempt
     * through the normal publish path. Success seals and un-parks it; a
     * terminal failure re-parks it in that same drain.
     */
    fun retryParkedFile(id: String) {
        viewModelScope.launch {
            if (fileDao.unparkPublish(id) > 0) {
                publishScheduler.kick()
                _messages.tryEmit(UiText.Resource(Res.string.info_sync_retry_started))
            }
        }
    }

    /**
     * vc199 "Replace from a local copy" on a parked file: re-upload the
     * verified local copy as a fresh manifested post through the tested
     * replace machinery; the dead post is deleted only after the new one
     * verifies. A failure leaves the row parked, with the other actions
     * still available.
     */
    fun replaceParkedFile(id: String) {
        viewModelScope.launch {
            val result = parkedPublishActions.replaceFromLocalCopy(id)
            _messages.tryEmit(
                if (result is ReplacePostResult.Replaced) {
                    UiText.Resource(Res.string.info_sync_replaced)
                } else {
                    UiText.Resource(Res.string.info_sync_replace_failed)
                }
            )
        }
    }

    /**
     * vc199 "Remove file" on a parked file: the existing permanent-delete
     * flow (row, Telegram post, staged copies) — sync is clean again and
     * nothing remains pending on this file.
     */
    fun removeParkedFile(id: String) {
        viewModelScope.launch {
            val result = trashRepository.deleteFilesPermanently(listOf(id))
            _messages.tryEmit(
                when (result) {
                    is AppResult.Success -> UiText.Resource(Res.string.info_sync_removed)
                    is AppResult.Failure -> result.error.toUiText()
                }
            )
        }
    }

    private fun updatePrefs(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    companion object {
        // vc249: last-known layout, seeded into first paint so a folder
        // never flashes GRID then snaps to the chosen DETAILS/LIST.
        @Volatile var lastViewMode: ViewMode = ViewMode.GRID
        @Volatile var lastGridSize: Int = 3

        private const val MIN_REFRESH_VISIBLE_MS = 700L
        private const val MAX_BREADCRUMB_DEPTH = 64
        // vc254 working-copy pacing (see awaitWorkingCopyRoom).
        private const val WORKING_COPY_CAP_BYTES = 192L * 1024 * 1024
        private const val WORKING_COPY_RESERVE_BYTES = 96L * 1024 * 1024
        private const val WORKING_COPY_MIN_RESERVE_BYTES = 16L * 1024 * 1024
        private const val WORKING_COPY_NO_PROGRESS_MS = 120_000L
    }
}

/**
 * Plain wording for zero-byte placeholders (2026-12-24): the
 * file is kept in the folder list so structure and counts
 * stay true; Telegram itself cannot store a 0-byte file.
 */
internal fun emptyPlaceholderText(count: Int): String =
    "Kept $count empty file" + (if (count == 1) "" else "s") +
        " in the folder list. Telegram cannot store a 0-byte " +
        "file, so " + (if (count == 1) "it stays" else "they stay") +
        " as a placeholder only"
