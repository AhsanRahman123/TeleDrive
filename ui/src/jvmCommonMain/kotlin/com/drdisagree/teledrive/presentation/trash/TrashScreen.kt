package com.drdisagree.teledrive.presentation.trash

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.LocalCompactLayout
import com.drdisagree.teledrive.presentation.components.UiBreathing
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import com.drdisagree.teledrive.domain.model.TrashItem
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.resolve
import com.drdisagree.teledrive.presentation.components.BlockingProgressDialog
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.ctrlClickSelect
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileLoading
import com.drdisagree.teledrive.presentation.components.FileLoadingState
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.presentation.components.trashShowsLoading
import com.drdisagree.teledrive.presentation.components.FileThumbnail
import com.drdisagree.teledrive.presentation.components.SelectionCheckbox
import com.drdisagree.teledrive.presentation.components.onDesktopContextClick
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_collapse
import com.drdisagree.teledrive.resources.common_delete_forever
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_expand
import com.drdisagree.teledrive.resources.common_restore
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.trash
import com.drdisagree.teledrive.resources.trash_auto_clear_after_days
import com.drdisagree.teledrive.resources.trash_delete_permanently
import com.drdisagree.teledrive.resources.trash_delete_selected_message
import com.drdisagree.teledrive.resources.trash_empty
import com.drdisagree.teledrive.resources.trash_empty_trash_action
import com.drdisagree.teledrive.resources.trash_empty_trash_title
import com.drdisagree.teledrive.resources.trash_items_permanently_deleted_device
import com.drdisagree.teledrive.resources.trash_kept_until_removed
import com.drdisagree.teledrive.resources.trash_restores_with_folder
import com.drdisagree.teledrive.resources.trash_trashed_at
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(
    onBack: () -> Unit,
    viewModel: TrashViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectionModeEnabled by viewModel.selectionModeEnabled.collectAsStateWithLifecycle()
    val selectionMode = state.selectionMode || selectionModeEnabled
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionOverflow = false
    }

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    state.working?.let { message ->
        BlockingProgressDialog(message = message.resolve())
    }

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    if (showProperties && state.selection.isNotEmpty()) {
        PropertiesDialog(
            fileIds = state.items.filterIsInstance<TrashItem.File>()
                .map { it.id }.filter { it in state.selection }.toSet(),
            folderIds = state.items.filterIsInstance<TrashItem.Folder>()
                .map { it.id }.filter { it in state.selection }.toSet(),
            onDismiss = { showProperties = false }
        )
    }

    // Use the same one-column LazyVerticalGrid as Files LIST mode. This deliberately
    // shares Files' x/y hit-testing, nearest-visible-item resolution and edge auto-scroll
    // instead of Trash's former y-only LazyColumn drag path.
    val gridState = rememberLazyGridState()
    val lifted by rememberToolbarLift(gridState)
    val allSelected = state.rows.any { it.selectable } &&
            state.selection.size == state.rows.count { it.selectable }
    // vc244 fault 7, mirroring Files/Gallery: on touch platforms the
    // container drag-select owns the long-press, so a row's own
    // long-click must not also toggle — the two actors raced and the
    // toggle could invert the drag. On desktop the row toggles.
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    val dragSelect = rememberDragSelect(
        gridState = gridState,
        onStart = viewModel::startRangeSelection,
        isSelected = { index ->
            state.rows.getOrNull(index)?.takeIf { it.selectable }?.item?.id
                ?.let(state.selection::contains) == true
        },
        onRange = { range, shouldSelect ->
            viewModel.extendRangeSelection(
                range.mapNotNull { index ->
                    state.rows.getOrNull(index)?.takeIf { it.selectable }?.item?.id
                },
                shouldSelect
            )
        },
        onEnd = viewModel::endRangeSelection,
        mouseDragAddsToSelection = false,
        resolveNearestVisibleItem = true,
        processReleasePosition = true
    )
    val keyboard = rememberKeyboardCollection(gridState, columns = 1)
    val selectableIdAt: (Int) -> String? = { index ->
        state.rows.getOrNull(index)?.takeIf { it.selectable }?.item?.id
    }
    val shortcuts = CollectionShortcuts(
        onToggleSelect = { index -> selectableIdAt(index)?.let(viewModel::toggleSelection) },
        onSelectAll = viewModel::selectAll,
        onDelete = { index ->
            if (!selectionMode) selectableIdAt(index)?.let(viewModel::toggleSelection)
            if (selectionMode || selectableIdAt(index) != null) confirmDeleteSelected = true
        },
        onExpand = { index ->
            state.rows.getOrNull(index)?.takeIf { it.expandable && !it.expanded }
                ?.let { viewModel.toggleExpanded(it.item.id) }
        },
        onCollapse = { index ->
            state.rows.getOrNull(index)?.takeIf { it.expandable && it.expanded }
                ?.let { viewModel.toggleExpanded(it.item.id) }
        },
        onBack = onBack,
        onClear = if (selectionMode) viewModel::clearSelection else null
    )

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = {
                        // vc191 Note 12 audit: same maxLines guard as the
                        // other selection titles (vc190 Note 1 family) — an
                        // unguarded title soft-wraps in a narrow slot.
                        SelectionTitleWithSize(
                            count = state.selection.size,
                            fileIds = state.items
                                .filterIsInstance<TrashItem.File>()
                                .map { it.id }
                                .filter { it in state.selection }
                                .toSet(),
                            folderIds = state.items
                                .filterIsInstance<TrashItem.Folder>()
                                .map { it.id }
                                .filter { it in state.selection }
                                .toSet(),
                            countText = stringResource(
                                Res.string.common_selection_count, state.selection.size
                            )
                        )
                    },
                    navigationIcon = {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_clear_selection), onClick = viewModel::clearSelection) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(Res.string.common_clear_selection)
                            )
                        }
                    },
                    actions = {
                        TooltipIconButton(
                            tooltip = stringResource(if (allSelected) Res.string.common_deselect_all else Res.string.common_select_all),
                            onClick = {
                                if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                            }
                        ) {
                            Icon(
                                imageVector = if (allSelected) {
                                    Icons.Filled.Deselect
                                } else {
                                    Icons.Filled.SelectAll
                                },
                                contentDescription = if (allSelected) {
                                    stringResource(Res.string.common_deselect_all)
                                } else {
                                    stringResource(Res.string.common_select_all)
                                }
                            )
                        }
                        if (state.selection.isNotEmpty()) {
                            TooltipIconButton(tooltip = stringResource(Res.string.common_restore), onClick = viewModel::restoreSelected) {
                                Icon(
                                    Icons.Filled.RestoreFromTrash,
                                    contentDescription = stringResource(Res.string.common_restore)
                                )
                            }
                            TooltipIconButton(tooltip = stringResource(Res.string.common_delete_forever), onClick = { confirmDeleteSelected = true }) {
                            Icon(
                                Icons.Filled.DeleteForever,
                                contentDescription = stringResource(Res.string.common_delete_forever)
                            )
                        }
                        Box {
                            TooltipIconButton(tooltip = stringResource(Res.string.common_actions), onClick = { showSelectionOverflow = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(Res.string.common_actions)
                                )
                            }
                            DropdownMenu(
                                expanded = showSelectionOverflow,
                                onDismissRequest = { showSelectionOverflow = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.common_restore)) },
                                    leadingIcon = { Icon(Icons.Filled.RestoreFromTrash, contentDescription = null) },
                                    onClick = {
                                        showSelectionOverflow = false
                                        viewModel.restoreSelected()
                                    }
                                )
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
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.common_delete_forever)) },
                                    leadingIcon = { Icon(Icons.Filled.DeleteForever, contentDescription = null) },
                                    onClick = {
                                        showSelectionOverflow = false
                                        confirmDeleteSelected = true
                                    }
                                )
                            }
                        }
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = { Text(stringResource(Res.string.trash)) },
                    navigationIcon = {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.common_back)
                            )
                        }
                    },
                    actions = {
                        if (state.rows.any { it.selectable }) {
                            TooltipIconButton(tooltip = stringResource(Res.string.common_select), onClick = viewModel::startSelectionMode) {
                                Icon(
                                    Icons.Filled.CheckBoxOutlineBlank,
                                    contentDescription = stringResource(Res.string.common_select)
                                )
                            }
                        }
                        if (state.items.isNotEmpty()) {
                            TooltipIconButton(tooltip = stringResource(Res.string.trash_empty_trash_action), onClick = { confirmEmpty = true }) {
                                Icon(
                                    Icons.Filled.DeleteForever,
                                    contentDescription = stringResource(Res.string.trash_empty_trash_action)
                                )
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        // vc240: first load is a loading screen with plain words,
        // never a blank grid (and never a false "Trash is empty").
        if (trashShowsLoading(state.loading, state.items.size)) {
            FileLoading(
                state = FileLoadingState(stage = LoadingStage.OPENING),
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }
        if (state.items.isEmpty() && !state.loading) {
            EmptyState(
                icon = Icons.Outlined.Delete,
                title = stringResource(Res.string.trash_empty),
                description = if (state.autoClearDays > 0) {
                    stringResource(Res.string.trash_auto_clear_after_days, state.autoClearDays)
                } else {
                    stringResource(Res.string.trash_kept_until_removed)
                },
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }
        val commandFocusRequester = rememberCollectionCommandFocusRequester()
        // vc260: same latent viewport bug as Transfers — the Box (grid,
        // scroll pill, scrollbar) starts below the TopAppBar instead of
        // running under it with only contentPadding carrying the inset.
        val layoutDirection = LocalLayoutDirection.current
        // vc280 Note 86: comfortable trash rows match file rows;
        // Compact density keeps the old 44 dp slot.
        val compactRows = LocalCompactLayout.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .collectionCommandShortcuts(
                    focusRequester = commandFocusRequester,
                    onSelectAll = {
                        if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                        true
                    }
                )
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 10.dp)
                    .keyboardCollection(keyboard, state.rows.size, shortcuts)
                    .then(dragSelect),
                // Explicit: Scaffold top inset is on the Box, not
                // repeated. vc280 Note 86: top derives from the small
                // scroll pill; bottom keeps the checker fix (nav-hidden
                // list the bubble floats over) plus the Scaffold inset.
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection) + 8.dp,
                    end = padding.calculateEndPadding(layoutDirection) + 8.dp,
                    top = UiBreathing.scrollPillTopClearanceDp().dp,
                    bottom = 12.dp + padding.calculateBottomPadding() +
                        LocalBottomBarInset.current +
                        transferBubbleDockClearanceNow()
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    count = state.rows.size,
                    key = { index -> state.rows[index].key },
                    span = { GridItemSpan(maxLineSpan) }
                ) { index ->
                    val row = state.rows[index]
                val item = row.item
                val selected = row.selectable && item.id in state.selection
                val expandLabel = stringResource(Res.string.common_expand)
                val collapseLabel = stringResource(Res.string.common_collapse)
                Row(
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .then(
                            if (row.selectable) {
                                Modifier.ctrlClickSelect { viewModel.toggleSelection(item.id) }
                            } else {
                                Modifier
                            }
                        )
                        .animateItem()
                        .fillMaxWidth()
                        .padding(start = (row.depth * 20).dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(
                            if (selected) MaterialTheme.colorScheme.secondaryContainer
                            else Color.Transparent
                        )
                        .semantics {
                            if (selected) this.selected = true
                            if (row.expandable) {
                                if (row.expanded) {
                                    collapse(collapseLabel) {
                                        viewModel.toggleExpanded(item.id)
                                        true
                                    }
                                } else {
                                    expand(expandLabel) {
                                        viewModel.toggleExpanded(item.id)
                                        true
                                    }
                                }
                            }
                        }
                        .combinedClickable(
                            onClick = {
                                when {
                                    selectionMode && row.selectable ->
                                        viewModel.toggleSelection(item.id)

                                    row.expandable -> viewModel.toggleExpanded(item.id)
                                }
                            },
                            onLongClickLabel = if (row.selectable) {
                                stringResource(Res.string.common_select)
                            } else {
                                null
                            },
                            onLongClick = {
                                if (!touchRangeSelection && row.selectable) {
                                    viewModel.toggleSelection(item.id)
                                }
                            }
                        )
                        .onDesktopContextClick {
                            if (row.selectable) {
                                viewModel.selectForContext(item.id)
                                showSelectionOverflow = true
                            }
                        }
                        .padding(
                            horizontal = if (compactRows) space.md else 16.dp,
                            vertical = if (compactRows) space.sm else 12.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (row.selectable) {
                        SelectionCheckbox(
                            checked = selected,
                            onClick = { viewModel.toggleSelection(item.id) },
                            highContrast = true,
                            modifier = Modifier.padding(end = space.xs)
                        )
                    }
                    when (item) {
                        is TrashItem.File -> FileThumbnail(
                            file = item.file,
                            number = index + 1,
                            contentDescription = null,
                            modifier = Modifier
                                .size(if (compactRows) 44.dp else UiBreathing.FolderIconBoxDp.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )

                        is TrashItem.Folder -> Box(
                            modifier = Modifier
                                .size(if (compactRows) 44.dp else UiBreathing.FolderIconBoxDp.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(
                                    if (compactRows) 24.dp
                                    else UiBreathing.FolderIconDp.dp
                                )
                            )
                            NumberPillOverlay(
                                number = index + 1,
                                kindLabel = "Folder",
                                tileDp = if (compactRows) 44f
                                else UiBreathing.FolderIconBoxDp.toFloat(),
                                realThumbnail = true,
                                placeholderNumberOnly = false
                            )
                        }
                    }
                    Spacer(Modifier.width(if (compactRows) 14.dp else 16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (row.depth == 0) {
                                stringResource(
                                    Res.string.trash_trashed_at,
                                    Formatters.dateTime(item.trashedAt)
                                )
                            } else {
                                stringResource(Res.string.trash_restores_with_folder)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (row.expandable) {
                        TooltipIconButton(
                            tooltip = if (row.expanded) "Collapse folder" else "Expand folder",
                            onClick = { viewModel.toggleExpanded(item.id) },
                            modifier = Modifier.focusProperties { canFocus = false }
                        ) {
                            Icon(
                                imageVector = if (row.expanded) {
                                    Icons.Filled.ExpandLess
                                } else {
                                    Icons.Filled.ExpandMore
                                },
                                contentDescription = if (row.expanded) collapseLabel else expandLabel
                            )
                        }
                    }
                }
            }
        }
                DesktopScrollEdgeControls(
                    state = gridState,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
                )
                DesktopVerticalScrollbar(
                    state = gridState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
    }

    if (confirmEmpty) {
        ConfirmDialog(
            title = stringResource(Res.string.trash_empty_trash_title),
            message = stringResource(Res.string.trash_items_permanently_deleted_device),
            confirmLabel = stringResource(Res.string.trash_empty_trash_action),
            destructive = true,
            onConfirm = {
                confirmEmpty = false
                viewModel.emptyTrash()
            },
            onDismiss = { confirmEmpty = false }
        )
    }
    if (confirmDeleteSelected) {
        ConfirmDialog(
            title = stringResource(Res.string.trash_delete_permanently),
            message = stringResource(
                Res.string.trash_delete_selected_message,
                state.selection.size
            ),
            confirmLabel = stringResource(Res.string.common_delete_forever),
            destructive = true,
            onConfirm = {
                confirmDeleteSelected = false
                viewModel.deleteSelectedForever()
            },
            onDismiss = { confirmDeleteSelected = false }
        )
    }
}
