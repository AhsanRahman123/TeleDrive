package com.drdisagree.teledrive.presentation.search

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import com.drdisagree.teledrive.presentation.components.DesktopHorizontalScrollbar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.AnimatedFilterBar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.FiltersStrip
import com.drdisagree.teledrive.presentation.components.SlimFilterChip
import com.drdisagree.teledrive.presentation.components.UiBreathing
import com.drdisagree.teledrive.presentation.components.rememberFiltersCollapsed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Info
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.drdisagree.teledrive.presentation.common.rememberPosition
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.ActionMenu
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.onDesktopContextClick
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.FileListSkeleton
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.FileLoading
import com.drdisagree.teledrive.presentation.components.MenuAction
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.label
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.app_backed_up
import com.drdisagree.teledrive.resources.app_no_results
import com.drdisagree.teledrive.resources.app_not_backed_up
import com.drdisagree.teledrive.resources.app_nothing_matches_search
import com.drdisagree.teledrive.resources.app_search_drive
import com.drdisagree.teledrive.resources.app_search_files
import com.drdisagree.teledrive.resources.app_search_name_filter_type
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_add_favorites
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear
import com.drdisagree.teledrive.resources.common_copy_link
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_share
import com.drdisagree.teledrive.resources.preview_share_chooser_title
import com.drdisagree.teledrive.resources.common_link_copied
import com.drdisagree.teledrive.resources.common_make_available_offline
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_remove_from_offline
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_rename_file
import com.drdisagree.teledrive.resources.files_archive
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.preview_remove_favorites
import com.drdisagree.teledrive.resources.search_open_folder
import com.drdisagree.teledrive.resources.search_section_files
import com.drdisagree.teledrive.resources.search_section_folders
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenFolder: (String, String?) -> Unit,
    viewModel: SearchViewModel = koinViewModel()
) {
    // vc244 fault 6: opened from a Home category tile, the category
    // comes from the route inside SearchViewModel (seeded at
    // construction, isolated from the persisted plain query) — the
    // screen no longer applies it with an effect after first frame.
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectionModeEnabled by viewModel.selectionModeEnabled.collectAsStateWithLifecycle()
    val selectionMode = state.selectionMode || selectionModeEnabled

    val snackbarHostState = remember { SnackbarHostState() }
    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    // vc224 item 5: Copy link plumbing for the selection bar (the bar is a
    // child composable without its own snackbar/clipboard access).
    val clipboardManager = LocalClipboardManager.current
    val copyLinkScope = rememberCoroutineScope()
    val linkCopiedMessage = stringResource(Res.string.common_link_copied)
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

    val listState = rememberLazyListState()
    val searchFiltersScrollState = rememberScrollState()
    val lifted by rememberToolbarLift(listState)
    var showSelectionMenu by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var showTypeMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionMenu = false
    }

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    val renameTarget by viewModel.renameTarget.collectAsStateWithLifecycle()
    renameTarget?.let { target ->
        RenameDialog(
            title = stringResource(Res.string.common_rename_file),
            initialValue = target.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissRename
        )
    }
    if (showProperties && state.selection.isNotEmpty()) {
        PropertiesDialog(
            fileIds = state.selection,
            folderIds = emptySet(),
            onDismiss = { showProperties = false }
        )
    }

    val folderStart = if (state.folders.isNotEmpty()) 1 else 0
    val fileStart = if (state.folders.isNotEmpty()) {
        folderStart + state.folders.size + if (state.results.isNotEmpty()) 1 else 0
    } else {
        0
    }
    val fileIdAt: (Int) -> String? = { index -> state.results.getOrNull(index - fileStart)?.id }

    // vc277 (Notes 82/64): resume this section's last scroll place and
    // keep writing it back (debounced in the ViewModel) until he moves
    // it himself. Gated on the memory having loaded so a fast first
    // result page cannot cement the top as the remembered place.
    val savedScrollLoaded by viewModel.savedScrollLoaded.collectAsStateWithLifecycle()
    val savedScroll by viewModel.savedScroll.collectAsStateWithLifecycle()
    if (savedScrollLoaded) {
        listState.rememberPosition(
            initial = savedScroll ?: (0 to 0),
            itemCount = fileStart + state.results.size,
            onRemember = viewModel::saveScroll,
            endOfPagination = !state.searching
        )
    }
    // vc244 fault 7, mirroring Files/Gallery: on touch platforms the
    // container drag-select owns the long-press, so a file row's own
    // long-click must not also toggle — the two actors raced and the
    // toggle could invert the drag. On desktop the row toggles.
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    val dragSelect = rememberDragSelect(
        listState = listState,
        onStart = viewModel::startRangeSelection,
        isSelected = { index -> fileIdAt(index)?.let(state.selection::contains) == true },
        onRange = { range, shouldSelect ->
            viewModel.extendRangeSelection(range.mapNotNull(fileIdAt), shouldSelect)
        },
        onEnd = viewModel::endRangeSelection
    )
    val keyboard = rememberKeyboardCollection(listState) { index ->
        index >= fileStart || index in folderStart until folderStart + state.folders.size
    }
    val shortcuts = CollectionShortcuts(
        onToggleSelect = { index -> fileIdAt(index)?.let(viewModel::toggleSelection) },
        onSelectAll = viewModel::selectAll,
        onCopy = { index ->
            if (!selectionMode) fileIdAt(index)?.let(viewModel::toggleSelection)
            viewModel.copyToClipboardSelected()
        },
        onCut = { index ->
            if (!selectionMode) fileIdAt(index)?.let(viewModel::toggleSelection)
            viewModel.cutSelected()
        },
        onDelete = { index ->
            if (!selectionMode) fileIdAt(index)?.let(viewModel::toggleSelection)
            viewModel.trashSelected()
        },
        onBack = onBack,
        onClear = if (selectionMode) viewModel::clearSelection else null
    )

    Scaffold(
        snackbarHost = { BottomBarSnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                SearchSelectionBar(
                    state = state,
                    lifted = lifted,
                    menuExpanded = showSelectionMenu,
                    onMenuExpandedChange = { showSelectionMenu = it },
                    viewModel = viewModel,
                    onOpenFolder = onOpenFolder,
                    onCopyLink = { viewModel.copyLinksSelected() },
                    onProperties = { showProperties = true }
                )
            } else {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = viewModel::setQuery,
                            placeholder = {
                                Text(
                                    state.scopeFolderName
                                        ?.let { "Search in $it" }
                                        ?: stringResource(Res.string.app_search_files)
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                if (state.query.isNotEmpty()) {
                                    TooltipIconButton(tooltip = stringResource(Res.string.common_clear), onClick = { viewModel.setQuery("") }) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(Res.string.common_clear)
                                        )
                                    }
                                }
                            }
                        )
                    },
                    navigationIcon = {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.common_back)
                            )
                        }
                    },
                    actions = {
                        if (state.results.isNotEmpty()) {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_select), onClick = viewModel::startSelectionMode) {
                            Icon(
                                Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = stringResource(Res.string.common_select)
                            )
                        }
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // vc280 Note 86: filter chips open collapsed by default
            // and remember his choice for Search; the strip names the
            // active category while collapsed, and Sort sits on the
            // strip row so it stays reachable either way.
            var searchFiltersCollapsed by rememberFiltersCollapsed("search")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FiltersStrip(
                    collapsed = searchFiltersCollapsed,
                    onToggle = {
                        searchFiltersCollapsed = !searchFiltersCollapsed
                    },
                    activeLabel = state.filters.category?.label()
                        ?: state.filters.fileType?.uppercase()
                )
                Spacer(Modifier.weight(1f))
                // vc226 Sort control, moved to the strip row in vc280
                // so sorting stays reachable while filters are
                // collapsed; same SortMenu/setSort state as before.
                Box {
                    TextButton(onClick = { showSortMenu = true }) {
                        Icon(
                            Icons.AutoMirrored.Filled.Sort,
                            contentDescription = stringResource(Res.string.files_sort)
                        )
                        Text(stringResource(Res.string.files_sort))
                    }
                    SortMenu(
                        expanded = showSortMenu,
                        current = state.filters.sortField,
                        direction = state.filters.sortDirection,
                        onDismiss = { showSortMenu = false },
                        onSelect = { field, direction ->
                            showSortMenu = false
                            viewModel.setSort(field, direction)
                        }
                    )
                }
            }
            AnimatedFilterBar(collapsed = searchFiltersCollapsed) {
            Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) {
                    Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(searchFiltersScrollState)
                    .padding(bottom = 8.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // vc205 (report 84 note 2): in the Documents / Archives
                // sections, a Type selector whose list is GENERATED from
                // the section's own files (state.fileTypes — every type
                // present, with its count, including types added in
                // future; no hardcoded list). Choosing one lists only
                // that type; "All types" clears it. A menu, not chips:
                // a section can hold hundreds of types, and a menu
                // scrolls through all of them without crowding the row.
                // vc240 item 17: the Type selector follows the CURRENT
                // category, not the route the screen was opened with.
                if (state.filters.category == FileCategory.DOCUMENT ||
                    state.filters.category == FileCategory.ARCHIVE
                ) {
                    Box {
                        SlimFilterChip(
                            selected = state.filters.fileType != null,
                            onClick = { showTypeMenu = true },
                            label = state.filters.fileType
                                ?.let { "Type: ${it.uppercase()}" }
                                ?: "Type: All",
                            trailingIcon = {
                                Icon(
                                    Icons.Filled.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        DropdownMenu(
                            expanded = showTypeMenu,
                            onDismissRequest = { showTypeMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All types") },
                                onClick = {
                                    viewModel.setFileType(null)
                                    showTypeMenu = false
                                }
                            )
                            state.fileTypes.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text("${type.label.uppercase()} · ${type.count}") },
                                    onClick = {
                                        viewModel.setFileType(type.label)
                                        showTypeMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                SlimFilterChip(
                    selected = state.filters.backedUpOnly,
                    onClick = { viewModel.setBackedUpOnly(!state.filters.backedUpOnly) },
                    label = stringResource(Res.string.app_backed_up)
                )
                SlimFilterChip(
                    selected = state.filters.notBackedUpOnly,
                    onClick = { viewModel.setNotBackedUpOnly(!state.filters.notBackedUpOnly) },
                    label = stringResource(Res.string.app_not_backed_up)
                )
                FileCategory.entries.filter { it != FileCategory.OTHER }.forEach { category ->
                    SlimFilterChip(
                        selected = state.filters.category == category,
                        onClick = {
                            viewModel.setCategory(
                                if (state.filters.category == category) null else category
                            )
                        },
                        label = category.label()
                    )
                }
            }
                    DesktopHorizontalScrollbar(
                        state = searchFiltersScrollState,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(8.dp)
                    )
                }
            }
            }

            val commandFocusRequester = rememberCollectionCommandFocusRequester()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .collectionCommandShortcuts(
                        focusRequester = commandFocusRequester,
                        onSelectAll = { viewModel.selectAll(); true },
                        onCopy = { if (viewModel.hasSelection()) { viewModel.copyToClipboardSelected(); true } else false },
                        onCut = { if (viewModel.hasSelection()) { viewModel.cutSelected(); true } else false }
                    )
            ) {
                when (
                    searchEmptyState(
                        searching = state.searching,
                        searched = state.searched,
                        resultCount = state.results.size,
                        folderCount = state.folders.size
                    )
                ) {
                // vc280 Notes 65/74: loading skeleton, never a
                // false "No results" while the query still runs.
                SearchEmptyState.LOADING -> FileListSkeleton()
                SearchEmptyState.IDLE -> EmptyState(
                    icon = Icons.Outlined.Search,
                    title = state.scopeFolderName
                        ?.let { "Search in $it" }
                        ?: stringResource(Res.string.app_search_drive),
                    description = stringResource(Res.string.app_search_name_filter_type)
                )

                SearchEmptyState.EMPTY -> EmptyState(
                    icon = Icons.Outlined.Search,
                    title = stringResource(Res.string.app_no_results),
                    description = stringResource(Res.string.app_nothing_matches_search)
                )

                SearchEmptyState.RESULTS -> Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 10.dp)
                        .keyboardCollection(
                            keyboard,
                            state.folders.size + state.results.size,
                            shortcuts
                        )
                        .then(dragSelect),
                    // Checker fix: nav-hidden list the bubble floats
                    // over — reserve inset + dock clearance so the
                    // last result scrolls clear of the bubble.
                    contentPadding = PaddingValues(
                        start = 8.dp,
                        end = 8.dp,
                        // vc280 Note 86: first result rests clear of
                        // the small scroll pill (was 12 dp, pill sat
                        // on the first row).
                        top = UiBreathing.scrollPillTopClearanceDp().dp,
                        bottom = 12.dp + LocalBottomBarInset.current +
                            transferBubbleDockClearanceNow()
                    )
                ) {
                    if (state.folders.isNotEmpty()) {
                        item(key = "folders_header") {
                            SearchSectionHeader(
                                title = stringResource(Res.string.search_section_folders),
                                modifier = Modifier.animateItem()
                            )
                        }
                        itemsIndexed(state.folders, key = { _, it -> "folder_${it.id}" }) { index, folder ->
                            FolderRow(
                                folder = folder,
                                number = index + 1,
                                onClick = { onOpenFolder(folder.id, null) },
                                showSelectionCheckbox = false,
                                modifier = Modifier
                                    .keyboardCollectionItem(keyboard, folderStart + index, index)
                                    .animateItem()
                            )
                        }
                        if (state.results.isNotEmpty()) {
                            item(key = "files_header") {
                                SearchSectionHeader(
                                    title = stringResource(Res.string.search_section_files),
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                    itemsIndexed(state.results, key = { _, it -> it.id }) { index, file ->
                        FileListItem(
                            file = file,
                            number = state.folders.size + index + 1,
                            selected = file.id in state.selection,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) {
                                    viewModel.toggleSelection(file.id)
                                } else {
                                    onOpenFile(
                                        file.id,
                                        // vc238 item 6: the queue is exactly
                                        // the results shown (the query spec
                                        // re-derived a wider set than the
                                        // listing, e.g. hidden/archived and
                                        // filter dimensions it did not carry).
                                        PreviewSequence(
                                            orderedFileIds = state.results.map { it.id }
                                        )
                                    )
                                }
                            },
                            onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) },
                            onToggleSelection = { viewModel.toggleSelection(file.id) },
                            modifier = Modifier
                                .keyboardCollectionItem(
                                    keyboard,
                                    fileStart + index,
                                    state.folders.size + index
                                )
                                .animateItem()
                                .onDesktopContextClick {
                                    viewModel.selectForContext(file.id)
                                    showSelectionMenu = true
                                }
                        )
                    }
                    if (state.resultsTruncated) {
                        item(key = "results_truncated") {
                            Text(
                                text = "Showing the first ${state.results.size} matches. " +
                                    "Narrow the search to see the rest.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
                DesktopScrollEdgeControls(
                    state = listState,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
                )
                DesktopVerticalScrollbar(
                    state = listState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSelectionBar(
    state: SearchUiState,
    lifted: Boolean,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    viewModel: SearchViewModel,
    onOpenFolder: (String, String?) -> Unit,
    onCopyLink: () -> Unit,
    onProperties: () -> Unit
) {
    val selectedFile = state.selectedFiles.singleOrNull()
    val folderId = selectedFile?.folderId
    // vc280: full file actions in search results, driven by the
    // pure searchResultActions list so the menu can never quietly
    // lose an action Files offers.
    val actions = searchResultActions(
        selectionCount = state.selection.size,
        hasContainingFolder = folderId != null && selectedFile?.isArchived != true,
        canDownload = state.capabilities.canDownload
    ).map { action ->
        when (action) {
            SearchResultAction.OPEN_FOLDER -> MenuAction(
                label = stringResource(Res.string.search_open_folder),
                icon = Icons.Filled.FolderOpen
            ) {
                viewModel.clearSelection()
                if (folderId != null) onOpenFolder(folderId, selectedFile?.id)
            }
            SearchResultAction.RENAME -> MenuAction(
                label = stringResource(Res.string.common_rename),
                icon = Icons.Filled.DriveFileRenameOutline
            ) { viewModel.requestRenameSelected() }
            SearchResultAction.COPY -> MenuAction(
                label = "Copy",
                icon = Icons.Filled.ContentCopy
            ) { viewModel.copyToClipboardSelected() }
            SearchResultAction.CUT -> MenuAction(
                label = "Cut",
                icon = Icons.Filled.ContentCut
            ) { viewModel.cutSelected() }
            SearchResultAction.DOWNLOAD -> MenuAction(
                label = stringResource(Res.string.common_download),
                icon = Icons.Filled.Download
            ) { viewModel.downloadSelected() }
            SearchResultAction.SHARE -> MenuAction(
                label = stringResource(Res.string.common_share),
                icon = Icons.Filled.Share
            ) { viewModel.shareSelected() }
            SearchResultAction.COPY_LINK -> MenuAction(
                label = stringResource(Res.string.common_copy_link),
                icon = Icons.Filled.Link
            ) { onCopyLink() }
            SearchResultAction.FAVORITE -> MenuAction(
                label = stringResource(
                    if (state.allSelectedFavorite) {
                        Res.string.preview_remove_favorites
                    } else {
                        Res.string.common_add_favorites
                    }
                ),
                icon = if (state.allSelectedFavorite) {
                    Icons.Filled.Star
                } else {
                    Icons.Filled.StarOutline
                }
            ) { viewModel.favoriteSelected(!state.allSelectedFavorite) }
            SearchResultAction.OFFLINE -> MenuAction(
                label = stringResource(
                    if (state.allSelectedAvailableOffline) {
                        Res.string.common_remove_from_offline
                    } else {
                        Res.string.common_make_available_offline
                    }
                ),
                icon = Icons.Filled.OfflinePin
            ) { viewModel.setSelectedAvailableOffline(!state.allSelectedAvailableOffline) }
            SearchResultAction.HIDE -> MenuAction(
                label = stringResource(Res.string.files_hide),
                icon = Icons.Filled.VisibilityOff
            ) { viewModel.hideSelected(true) }
            SearchResultAction.ARCHIVE -> MenuAction(
                label = stringResource(Res.string.files_archive),
                icon = Icons.Filled.Archive
            ) { viewModel.archiveSelected(true) }
            SearchResultAction.PROPERTIES -> MenuAction(
                label = "Properties",
                icon = Icons.Outlined.Info
            ) { onProperties() }
            SearchResultAction.TRASH -> MenuAction(
                label = stringResource(Res.string.common_move_trash),
                icon = Icons.Filled.DeleteOutline
            ) { viewModel.trashSelected() }
        }
    }

    TopAppBar(
        colors = liftedTopAppBarColors(lifted),
        title = {
            SelectionTitleWithSize(
                count = state.selection.size,
                fileIds = state.selection,
                folderIds = emptySet(),
                countText = "${state.selection.size} selected"
            )
        },
        navigationIcon = {
            TooltipIconButton(tooltip = stringResource(Res.string.common_clear), onClick = viewModel::clearSelection) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(Res.string.common_clear)
                )
            }
        },
        actions = {
            TooltipIconButton(tooltip = stringResource(Res.string.common_select_all), onClick = viewModel::selectAll) {
                Icon(
                    Icons.Filled.SelectAll,
                    contentDescription = stringResource(Res.string.common_select_all)
                )
            }
            if (state.selection.isNotEmpty()) {
                Box {
                    TooltipIconButton(tooltip = stringResource(Res.string.common_actions), onClick = { onMenuExpandedChange(true) }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(Res.string.common_actions)
                    )
                }
                ActionMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { onMenuExpandedChange(false) },
                    actions = actions
                )
                }
            }
        }
    )
}

@Composable
private fun SearchSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .padding(start = 4.dp, top = 8.dp, bottom = 6.dp)
            .semantics { heading() }
    )
}



