package com.drdisagree.teledrive.presentation.recent

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.RecentFile
import com.drdisagree.teledrive.domain.model.RecentState
import com.drdisagree.teledrive.domain.model.mergeRecentFiles
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.RecentHistoryRepository
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.AnimatedFilterBar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.FiltersStrip
import com.drdisagree.teledrive.presentation.components.SlimFilterChip
import com.drdisagree.teledrive.presentation.components.UiBreathing
import com.drdisagree.teledrive.presentation.components.rememberFiltersCollapsed
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import com.drdisagree.teledrive.presentation.components.label
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.recent_added_label
import com.drdisagree.teledrive.resources.recent_clear
import com.drdisagree.teledrive.resources.recent_clear_confirm_message
import com.drdisagree.teledrive.resources.recent_clear_confirm_title
import com.drdisagree.teledrive.resources.recent_cleared
import com.drdisagree.teledrive.resources.recent_count
import com.drdisagree.teledrive.resources.recent_empty_message
import com.drdisagree.teledrive.resources.recent_empty_title
import com.drdisagree.teledrive.resources.recent_filter_all
import com.drdisagree.teledrive.resources.recent_opened_label
import com.drdisagree.teledrive.resources.recent_remove
import com.drdisagree.teledrive.resources.recent_subtitle
import com.drdisagree.teledrive.resources.recent_title
import com.drdisagree.teledrive.resources.recent_undo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * vc235 item 23: Recent — recently opened and recently added files across
 * sections, newest first, clearable (with Undo), kind-filterable, and
 * opening a file queues exactly this listing in this order.
 *
 * Rows are the shared [FileListItem] every other listing uses, numbered by
 * their position in the current (filtered) listing via itemsIndexed, so
 * the item 15 thumbnail pills apply here the moment the browse group lands
 * them in that component — no Recent-specific pill code to drift.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecentViewModel(
    private val fileRepository: FileRepository,
    private val recentHistory: RecentHistoryRepository
) : ViewModel() {

    /** Null while the first history/index read is still loading. */
    val recent: StateFlow<List<RecentFile>?> = recentHistory.observe()
        .flatMapLatest { state ->
            val openedIds = state.opened.map { it.fileId }
            val openedFiles: Flow<List<com.drdisagree.teledrive.domain.model.DriveFile>> =
                if (openedIds.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    fileRepository.observeFilesByIds(openedIds)
                }
            combine(
                openedFiles,
                fileRepository.observeRecent(RecentState.MAX_OPENED)
            ) { opened, added -> mergeRecentFiles(state, opened, added) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()
    private val _selectionModeEnabled = MutableStateFlow(false)
    val selectionModeEnabled: StateFlow<Boolean> = _selectionModeEnabled.asStateFlow()

    /** The state before the last clear/dismiss, for Undo. */
    private var undoSnapshot: RecentState? = null

    fun startSelectionMode() = _selectionModeEnabled.update { true }

    fun toggleSelection(id: String) {
        _selection.update { if (id in it) it - id else it + id }
    }

    fun selectAll(ids: List<String>) {
        _selectionModeEnabled.update { true }
        _selection.update { ids.toSet() }
    }

    fun clearSelection() {
        _selectionModeEnabled.update { false }
        _selection.update { emptySet() }
    }

    private var rangeBase: Set<String>? = null

    fun startRangeSelection() {
        rangeBase = _selection.value
    }

    fun extendRangeSelection(ids: List<String>, shouldSelect: Boolean) {
        val base = rangeBase ?: return
        _selection.update { if (shouldSelect) base + ids else base - ids.toSet() }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    fun clearRecent(onDone: () -> Unit) {
        viewModelScope.launch {
            undoSnapshot = recentHistory.observeSnapshot()
            recentHistory.clear()
            clearSelection()
            onDone()
        }
    }

    fun removeSelected(onDone: (Int) -> Unit) {
        val ids = _selection.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            undoSnapshot = recentHistory.observeSnapshot()
            recentHistory.dismiss(ids)
            clearSelection()
            onDone(ids.size)
        }
    }

    fun undoLastChange() {
        val snapshot = undoSnapshot ?: return
        undoSnapshot = null
        viewModelScope.launch { recentHistory.restore(snapshot) }
    }

    private suspend fun RecentHistoryRepository.observeSnapshot(): RecentState =
        observe().first()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentScreen(
    onBack: () -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    viewModel: RecentViewModel = koinViewModel()
) {
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectionModeEnabled by viewModel.selectionModeEnabled.collectAsStateWithLifecycle()
    val selectionMode = selection.isNotEmpty() || selectionModeEnabled
    // vc244 fault 7, mirroring Files/Gallery: on touch platforms the
    // container drag-select owns the long-press, so a row's own
    // long-click must not also toggle — the two actors raced and the
    // toggle could invert the drag. On desktop the row toggles.
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    var kindFilter by remember { mutableStateOf<FileCategory?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clearedText = stringResource(Res.string.recent_cleared)
    val undoText = stringResource(Res.string.recent_undo)

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    if (showProperties && selection.isNotEmpty()) {
        PropertiesDialog(
            fileIds = selection,
            folderIds = emptySet(),
            onDismiss = { showProperties = false }
        )
    }

    fun showUndoSnackbar(message: String) {
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = undoText,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoLastChange()
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(Res.string.recent_clear_confirm_title),
            message = stringResource(Res.string.recent_clear_confirm_message),
            confirmLabel = stringResource(Res.string.recent_clear),
            destructive = true,
            onConfirm = {
                confirmClear = false
                viewModel.clearRecent { showUndoSnackbar(clearedText) }
            },
            onDismiss = { confirmClear = false }
        )
    }

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)
    val all = recent.orEmpty()
    val kindsPresent = remember(all) {
        FileCategory.entries.filter { category -> all.any { it.file.category == category } }
    }
    // A filter whose kind just left the listing (cleared/removed) falls
    // back to All instead of showing an empty page with no way back.
    LaunchedEffect(kindsPresent, kindFilter) {
        if (kindFilter != null && kindFilter !in kindsPresent) kindFilter = null
    }
    val shown = remember(all, kindFilter) {
        if (kindFilter == null) all else all.filter { it.file.category == kindFilter }
    }
    val allShownSelected = shown.isNotEmpty() && shown.all { it.file.id in selection }

    Scaffold(
        snackbarHost = { BottomBarSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    if (selectionMode) {
                        SelectionTitleWithSize(
                            count = selection.size,
                            fileIds = selection,
                            folderIds = emptySet(),
                            countText = stringResource(
                                Res.string.common_selection_count,
                                selection.size
                            )
                        )
                    } else {
                        Column {
                            Text(
                                text = stringResource(Res.string.recent_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(Res.string.recent_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    TooltipIconButton(
                        tooltip = if (selectionMode) {
                            stringResource(Res.string.common_clear_selection)
                        } else {
                            stringResource(Res.string.common_back)
                        },
                        onClick = {
                            if (selectionMode) viewModel.clearSelection() else onBack()
                        }
                    ) {
                        Icon(
                            imageVector = if (selectionMode) {
                                Icons.Filled.Close
                            } else {
                                Icons.AutoMirrored.Filled.ArrowBack
                            },
                            contentDescription = if (selectionMode) {
                                stringResource(Res.string.common_clear_selection)
                            } else {
                                stringResource(Res.string.common_back)
                            }
                        )
                    }
                },
                actions = {
                    if (!selectionMode) {
                        if (all.isNotEmpty()) {
                            TooltipIconButton(
                                tooltip = stringResource(Res.string.common_select),
                                onClick = viewModel::startSelectionMode
                            ) {
                                Icon(
                                    Icons.Filled.CheckBoxOutlineBlank,
                                    contentDescription = stringResource(Res.string.common_select)
                                )
                            }
                            TooltipIconButton(
                                tooltip = stringResource(Res.string.recent_clear),
                                onClick = { confirmClear = true }
                            ) {
                                Icon(
                                    Icons.Filled.DeleteSweep,
                                    contentDescription = stringResource(Res.string.recent_clear)
                                )
                            }
                        }
                    } else {
                        TooltipIconButton(
                            tooltip = stringResource(
                                if (allShownSelected) {
                                    Res.string.common_deselect_all
                                } else {
                                    Res.string.common_select_all
                                }
                            ),
                            onClick = {
                                if (allShownSelected) {
                                    viewModel.clearSelection()
                                } else {
                                    viewModel.selectAll(shown.map { it.file.id })
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (allShownSelected) {
                                    Icons.Filled.Deselect
                                } else {
                                    Icons.Filled.SelectAll
                                },
                                contentDescription = stringResource(
                                    if (allShownSelected) {
                                        Res.string.common_deselect_all
                                    } else {
                                        Res.string.common_select_all
                                    }
                                )
                            )
                        }
                        if (selection.isNotEmpty()) {
                            TooltipIconButton(
                                tooltip = stringResource(Res.string.recent_remove),
                                onClick = {
                                    viewModel.removeSelected { count ->
                                        showUndoSnackbar(
                                            "Removed $count from Recent."
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Filled.RemoveCircleOutline,
                                    contentDescription = stringResource(Res.string.recent_remove)
                                )
                            }
                        }
                        if (selection.isNotEmpty()) {
                            Box {
                                TooltipIconButton(
                                    tooltip = "Properties",
                                    onClick = { showSelectionOverflow = true }
                                ) {
                                    Icon(
                                        Icons.Filled.MoreVert,
                                        contentDescription = "Properties"
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSelectionOverflow,
                                    onDismissRequest = { showSelectionOverflow = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Properties") },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Info, contentDescription = null)
                                        },
                                        onClick = {
                                            showSelectionOverflow = false
                                            showProperties = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            recent == null -> LoadingState(modifier = Modifier.padding(padding))
            all.isEmpty() -> EmptyState(
                icon = Icons.Filled.History,
                title = stringResource(Res.string.recent_empty_title),
                description = stringResource(Res.string.recent_empty_message),
                modifier = Modifier.padding(padding)
            )
            else -> {
                val dragSelect = rememberDragSelect(
                    listState = listState,
                    onStart = viewModel::startRangeSelection,
                    isSelected = { index ->
                        shown.getOrNull(index)?.file?.id?.let(selection::contains) == true
                    },
                    onRange = { range, shouldSelect ->
                        viewModel.extendRangeSelection(
                            range.mapNotNull { shown.getOrNull(it)?.file?.id },
                            shouldSelect
                        )
                    },
                    onEnd = viewModel::endRangeSelection
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = padding.calculateTopPadding())
                ) {
                    // vc280 Note 86: kind chips open collapsed by
                    // default and remember his choice for Recent; the
                    // strip names the active kind while collapsed.
                    var recentFiltersCollapsed by
                        rememberFiltersCollapsed("recent")
                    FiltersStrip(
                        collapsed = recentFiltersCollapsed,
                        onToggle = {
                            recentFiltersCollapsed = !recentFiltersCollapsed
                        },
                        activeLabel = kindFilter?.let {
                            "${it.label()} (${shown.size})"
                        }
                    )
                    AnimatedFilterBar(collapsed = recentFiltersCollapsed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SlimFilterChip(
                            selected = kindFilter == null,
                            onClick = { kindFilter = null },
                            label = "${stringResource(Res.string.recent_filter_all)} " +
                                "(${all.size})"
                        )
                        kindsPresent.forEach { category ->
                            Spacer(Modifier.width(6.dp))
                            SlimFilterChip(
                                selected = kindFilter == category,
                                onClick = {
                                    kindFilter =
                                        if (kindFilter == category) null else category
                                },
                                label = "${category.label()} " +
                                    "(${all.count { it.file.category == category }})"
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(Res.string.recent_count, shown.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 10.dp)
                                .then(dragSelect),
                            contentPadding = PaddingValues(
                                start = 8.dp,
                                end = 8.dp,
                                // vc280 Note 86: first row clear of
                                // the small scroll pill.
                                top = UiBreathing.scrollPillTopClearanceDp().dp,
                                bottom = 8.dp + padding.calculateBottomPadding() +
                                    LocalBottomBarInset.current +
                                    transferBubbleDockClearanceNow()
                            )
                        ) {
                            itemsIndexed(
                                shown,
                                key = { _, item -> item.file.id }
                            ) { index, item ->
                                // vc241: index is the live visible number.
                                Column(modifier = Modifier.animateItem()) {
                                    FileListItem(
                                        file = item.file,
                                        number = index + 1,
                                        selected = item.file.id in selection,
                                        selectionMode = selectionMode,
                                        onClick = {
                                            if (selectionMode) {
                                                viewModel.toggleSelection(item.file.id)
                                            } else {
                                                onOpenFile(
                                                    item.file.id,
                                                    PreviewSequence(
                                                        orderedFileIds = shown.map { it.file.id }
                                                    )
                                                )
                                            }
                                        },
                                        onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(item.file.id) },
                                        onToggleSelection = {
                                            viewModel.toggleSelection(item.file.id)
                                        }
                                    )
                                    Text(
                                        text = if (item.wasOpened) {
                                            stringResource(
                                                Res.string.recent_opened_label,
                                                Formatters.dateTime(item.recentAtEpochMs)
                                            )
                                        } else {
                                            stringResource(
                                                Res.string.recent_added_label,
                                                Formatters.dateTime(item.recentAtEpochMs)
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        // vc280 Note 86: aligned under
                                        // the row text (8 list + 16 row
                                        // padding + 64 thumb + 16 spacer).
                                        modifier = Modifier.padding(
                                            start = 104.dp,
                                            bottom = 6.dp
                                        )
                                    )
                                }
                            }
                        }
                        DesktopScrollEdgeControls(
                            state = listState,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 14.dp, top = 8.dp)
                        )
                        DesktopVerticalScrollbar(
                            state = listState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}
