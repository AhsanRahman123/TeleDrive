package com.drdisagree.teledrive.presentation.collection

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.onDesktopContextClick
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.collection_empty_title
import com.drdisagree.teledrive.resources.collection_offline_download_missing
import com.drdisagree.teledrive.resources.collection_remove_from
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_copy_link
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_share
import com.drdisagree.teledrive.resources.preview_share_chooser_title
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onBack: () -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenFolder: (String) -> Unit,
    viewModel: CollectionViewModel = koinViewModel()
) {
    val files = viewModel.files.collectAsLazyPagingItems()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val folderSelection by viewModel.folderSelection.collectAsStateWithLifecycle()
    val selectionModeEnabled by viewModel.selectionModeEnabled.collectAsStateWithLifecycle()
    val selectionMode = selection.isNotEmpty() || folderSelection.isNotEmpty() || selectionModeEnabled
    val selectionCount = selection.size + folderSelection.size
    val allSelected by viewModel.allSelected.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val missingCount by viewModel.missingCount.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    CollectSnackbarMessages(viewModel.messages, snackbarHostState)
    val clipboardManager = LocalClipboardManager.current
    val fileSharer = LocalFileSharer.current
    val shareChooserTitle = stringResource(Res.string.preview_share_chooser_title)
    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            request.linksText?.let { clipboardManager.setText(AnnotatedString(it)) }
            if (request.paths.isNotEmpty()) {
                fileSharer.share(request.paths, request.mimeType, shareChooserTitle)
            }
        }
    }
    LaunchedEffect(Unit) {
        viewModel.copyLinksRequests.collect { request ->
            if (request.linksText.isNotEmpty()) {
                clipboardManager.setText(AnnotatedString(request.linksText))
            }
            snackbarHostState.showSnackbar(request.message)
        }
    }
    val offline = viewModel.type == CollectionType.AVAILABLE_OFFLINE
    var confirmTrash by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionOverflow = false
    }

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    if (showProperties && selectionCount > 0) {
        PropertiesDialog(
            fileIds = selection,
            folderIds = folderSelection,
            onDismiss = { showProperties = false }
        )
    }

    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(Res.string.common_confirm_trash_count_title, selectionCount),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                confirmTrash = false
                viewModel.trashSelected()
            },
            onDismiss = { confirmTrash = false }
        )
    }

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)

    Scaffold(
        snackbarHost = { BottomBarSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    if (selectionMode) {
                        SelectionTitleWithSize(
                            count = selectionCount,
                            fileIds = selection,
                            folderIds = folderSelection,
                            countText = stringResource(
                                Res.string.common_selection_count, selectionCount
                            )
                        )
                    } else {
                        Text(
                            text = stringResource(viewModel.type.titleRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    TooltipIconButton(
                        tooltip = if (selectionMode) stringResource(Res.string.common_clear_selection) else stringResource(Res.string.common_back),
                        onClick = { if (selectionMode) viewModel.clearSelection() else onBack() }
                    ) {
                        Icon(
                            imageVector = if (selectionMode) {
                                Icons.Filled.Close
                            } else {
                                Icons.AutoMirrored.Filled.ArrowBack
                            },
                            contentDescription = if (selectionMode) stringResource(Res.string.common_clear_selection) else stringResource(
                                Res.string.common_back
                            )
                        )
                    }
                },
                actions = {
                    AnimatedVisibility(
                        visible = !selectionMode && missingCount > 0,
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut()
                    ) {
                        TooltipIconButton(tooltip = stringResource(Res.string.collection_offline_download_missing), onClick = viewModel::downloadMissing) {
                            Icon(
                                Icons.Filled.CloudDownload,
                                contentDescription = stringResource(
                                    Res.string.collection_offline_download_missing
                                )
                            )
                        }
                    }
                    // vc240 item 17: no Select dead-end on an empty list.
                    if (!selectionMode && (files.itemCount > 0 || folders.isNotEmpty())) {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_select), onClick = viewModel::startSelectionMode) {
                            Icon(
                                Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = stringResource(Res.string.common_select)
                            )
                        }
                    } else {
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
                        if (selectionCount > 0) {
                            TooltipIconButton(tooltip = stringResource(Res.string.collection_remove_from, stringResource(viewModel.type.titleRes)), onClick = viewModel::removeFromCollection) {
                                Icon(
                                    Icons.Filled.RemoveCircleOutline,
                                    contentDescription = stringResource(
                                        Res.string.collection_remove_from,
                                        stringResource(viewModel.type.titleRes)
                                    )
                                )
                            }
                            TooltipIconButton(tooltip = stringResource(Res.string.common_move_trash), onClick = { confirmTrash = true }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(Res.string.common_move_trash)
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
                                        text = { Text(stringResource(Res.string.common_share)) },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Share, contentDescription = null)
                                        },
                                        onClick = {
                                            showSelectionOverflow = false
                                            viewModel.shareSelected()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.common_copy_link)) },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Link, contentDescription = null)
                                        },
                                        onClick = {
                                            showSelectionOverflow = false
                                            viewModel.copyLinksSelected()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.common_download)) },
                                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                        onClick = {
                                            showSelectionOverflow = false
                                            viewModel.downloadSelected()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    Res.string.collection_remove_from,
                                                    stringResource(viewModel.type.titleRes)
                                                )
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Filled.RemoveCircleOutline, contentDescription = null)
                                        },
                                        onClick = {
                                            showSelectionOverflow = false
                                            viewModel.removeFromCollection()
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
                                        text = { Text(stringResource(Res.string.common_move_trash)) },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Delete, contentDescription = null)
                                        },
                                        onClick = {
                                            showSelectionOverflow = false
                                            confirmTrash = true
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
        if (files.isInitialLoad) {
            LoadingState()
            return@Scaffold
        }
        if (files.itemCount == 0 && folders.isEmpty()) {
            EmptyState(
                icon = viewModel.type.icon,
                title = stringResource(
                    Res.string.collection_empty_title,
                    stringResource(viewModel.type.titleRes).lowercase()
                ),
                description = stringResource(viewModel.type.emptyMessageRes),
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }
        // vc244 fault 7, mirroring Files/Gallery: on touch platforms
        // the container drag-select owns the long-press, so a row's own
        // long-click must not also toggle — the two actors raced and
        // the toggle could invert the drag. On desktop rows toggle.
        val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
        val dragSelect = rememberDragSelect(
            listState = listState,
            onStart = viewModel::startRangeSelection,
            isSelected = { index ->
                if (index < folders.size) {
                    folders[index].id in folderSelection
                } else {
                    files.peek(index - folders.size)?.id?.let(selection::contains) == true
                }
            },
            onRange = { range, shouldSelect ->
                val folderIds = mutableListOf<String>()
                val fileIds = mutableListOf<String>()
                for (index in range) {
                    if (index < folders.size) {
                        folderIds += folders[index].id
                    } else {
                        val fileIndex = index - folders.size
                        if (fileIndex < files.itemCount) {
                            files.peek(fileIndex)?.let { fileIds += it.id }
                        }
                    }
                }
                viewModel.extendRangeSelection(fileIds, folderIds, shouldSelect)
            },
            onEnd = viewModel::endRangeSelection
        )
        val keyboard = rememberKeyboardCollection(listState)
        val toggleAt: (Int) -> Unit = { index ->
            if (index < folders.size) {
                viewModel.toggleFolderSelection(folders[index].id)
            } else {
                files.peek(index - folders.size)?.let { viewModel.toggleSelection(it.id) }
            }
        }
        val shortcuts = CollectionShortcuts(
            onToggleSelect = toggleAt,
            onSelectAll = viewModel::selectAll,
            onDelete = { index ->
                if (!selectionMode) toggleAt(index)
                confirmTrash = true
            },
            onCopy = { index ->
                if (!selectionMode) toggleAt(index)
                viewModel.copyToClipboardSelected()
            },
            onCut = { index ->
                if (!selectionMode) toggleAt(index)
                viewModel.cutSelected()
            },
            onPaste = viewModel::paste,
            onBack = onBack,
            onClear = if (selectionMode) viewModel::clearSelection else null
        )
        val commandFocusRequester = rememberCollectionCommandFocusRequester()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .collectionCommandShortcuts(
                    focusRequester = commandFocusRequester,
                    onSelectAll = { viewModel.selectAll(); true },
                    onCopy = { if (viewModel.hasSelection()) { viewModel.copyToClipboardSelected(); true } else false },
                    onCut = { if (viewModel.hasSelection()) { viewModel.cutSelected(); true } else false },
                    onPaste = { if (viewModel.hasClipboardItems()) { viewModel.paste(); true } else false }
                )
        ) {
                LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                        .padding(end = 10.dp)
                .padding(top = padding.calculateTopPadding())
                .keyboardCollection(keyboard, folders.size + files.itemCount, shortcuts)
                .then(dragSelect),
            // Checker fix: nav-hidden list the bubble floats over.
            contentPadding = PaddingValues(
                start = 8.dp,
                end = 8.dp,
                top = 8.dp,
                bottom = 8.dp + padding.calculateBottomPadding() +
                    LocalBottomBarInset.current +
                    transferBubbleDockClearanceNow()
            )
        ) {
            itemsIndexed(folders, key = { _, it -> "folder-${it.id}" }) { index, folder ->
                FolderRow(
                    folder = folder,
                    number = index + 1,
                    selected = folder.id in folderSelection,
                    selectionMode = selectionMode,
                    showFavorite = viewModel.type != CollectionType.FAVORITES,
                    showAvailableOffline = !offline,
                    onClick = {
                        if (selectionMode) viewModel.toggleFolderSelection(folder.id)
                        else onOpenFolder(folder.id)
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleFolderSelection(folder.id) },
                    onToggleSelection = { viewModel.toggleFolderSelection(folder.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .animateItem()
                        .onDesktopContextClick {
                            viewModel.selectFolderForContext(folder.id)
                            showSelectionOverflow = true
                        }
                )
            }
            items(
                count = files.itemCount,
                key = files.itemKey { it.id }
            ) { index ->
                val file = files[index] ?: return@items
                FileListItem(
                    file = file,
                    number = folders.size + index + 1,
                    selected = file.id in selection,
                    selectionMode = selectionMode,
                    onClick = {
                        if (selectionMode) viewModel.toggleSelection(file.id)
                        else onOpenFile(file.id, viewModel.previewSequence)
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) },
                    onToggleSelection = { viewModel.toggleSelection(file.id) },
                    showFavorite = viewModel.type != CollectionType.FAVORITES,
                    showAvailableOffline = !offline,
                    status = if (offline) {
                        {
                            OfflineFileStatus(
                                onDevice = file.hasLocalCopy,
                                downloading = file.id in downloads,
                                progress = downloads[file.id]
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, folders.size + index)
                        .animateItem()
                        .onDesktopContextClick {
                            viewModel.selectFileForContext(file.id)
                            showSelectionOverflow = true
                        }
                )
            }
        }
                DesktopScrollEdgeControls(
                    state = listState,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp),
                    totalItemCount = { folders.size + files.itemCount },
                    endOfPaginationReached = {
                        files.loadState.append.endOfPaginationReached
                    }
                )
                DesktopVerticalScrollbar(
                    state = listState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
    }
}
