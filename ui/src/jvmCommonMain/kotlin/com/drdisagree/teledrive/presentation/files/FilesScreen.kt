package com.drdisagree.teledrive.presentation.files

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.DriveFolderUpload
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.core.publish.PublishInteractionGate
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.common.rememberPosition
import com.drdisagree.teledrive.presentation.common.resolve
import com.drdisagree.teledrive.presentation.components.ActionMenu
import com.drdisagree.teledrive.presentation.components.BlockingProgressDialog
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.ctrlClickSelect
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileGridItem
import com.drdisagree.teledrive.presentation.components.onDesktopContextClick
import com.drdisagree.teledrive.presentation.components.onDesktopEmptySpaceContextClick
import com.drdisagree.teledrive.presentation.components.SelectionBarAction
import com.drdisagree.teledrive.presentation.components.SelectionBarRow
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.FileInfoSheet
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FileDetailsItem
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.FolderGridItem
import com.drdisagree.teledrive.presentation.components.FolderInfoSheet
import com.drdisagree.teledrive.presentation.components.FolderPickerDialog
import com.drdisagree.teledrive.presentation.components.FolderPickerLoadingDialog
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.components.FileListSkeleton
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.rememberLoadTimedOut
import com.drdisagree.teledrive.presentation.components.PagingAppendLoading
import com.drdisagree.teledrive.presentation.components.pagingAppendShowsLoading
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.MenuAction
import com.drdisagree.teledrive.presentation.components.RefreshAction
import com.drdisagree.teledrive.presentation.components.RefreshableContent
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.pinchZoom
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.FabBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.platform.FileDropArea
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.LocalFileRevealer
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFolderPicker
import com.drdisagree.teledrive.presentation.platform.LocalMultiFilePicker
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.transfers.FILES_SELECTION_BAR_LIFT_DP
import com.drdisagree.teledrive.presentation.transfers.SelectionBarPresence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.item_count
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_add
import com.drdisagree.teledrive.resources.common_add_favorites
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_copy_link
import com.drdisagree.teledrive.resources.common_link_copied
import com.drdisagree.teledrive.resources.info_sync_remove_confirm_message
import com.drdisagree.teledrive.resources.info_sync_remove_confirm_title
import com.drdisagree.teledrive.resources.info_sync_remove_file
import com.drdisagree.teledrive.resources.common_create
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_free_space
import com.drdisagree.teledrive.resources.common_make_available_offline
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_remove_from_offline
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_select_range
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.common_share
import com.drdisagree.teledrive.resources.files
import com.drdisagree.teledrive.resources.files_view_details
import com.drdisagree.teledrive.resources.files_view_list
import com.drdisagree.teledrive.resources.files_view_grid
import com.drdisagree.teledrive.resources.files_change_view
import com.drdisagree.teledrive.resources.files_add_files
import com.drdisagree.teledrive.resources.files_add_folder
import com.drdisagree.teledrive.resources.files_archive
import com.drdisagree.teledrive.resources.files_back_import_appear
import com.drdisagree.teledrive.resources.files_copy
import com.drdisagree.teledrive.resources.files_copy_here
import com.drdisagree.teledrive.resources.files_copy_to
import com.drdisagree.teledrive.resources.files_delete_local
import com.drdisagree.teledrive.resources.files_delete_local_copies
import com.drdisagree.teledrive.resources.files_folder_exists_message
import com.drdisagree.teledrive.resources.files_folder_exists_title
import com.drdisagree.teledrive.resources.files_folder_keep_both
import com.drdisagree.teledrive.resources.files_folder_merge
import com.drdisagree.teledrive.resources.files_folders_exist_message
import com.drdisagree.teledrive.resources.files_folders_exist_title
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_move
import com.drdisagree.teledrive.resources.files_move_here
import com.drdisagree.teledrive.resources.files_move_to
import com.drdisagree.teledrive.resources.files_new_folder
import com.drdisagree.teledrive.resources.files_nothing_here_yet
import com.drdisagree.teledrive.resources.files_only_files_verified_telegram
import com.drdisagree.teledrive.resources.files_queued_for_download
import com.drdisagree.teledrive.resources.files_rename_file
import com.drdisagree.teledrive.resources.files_rename_folder
import com.drdisagree.teledrive.resources.files_search
import com.drdisagree.teledrive.resources.files_share_destination_confirm
import com.drdisagree.teledrive.resources.files_share_destination_title
import com.drdisagree.teledrive.resources.snackbar_view_transfers
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.info_details
import com.drdisagree.teledrive.resources.note_edit_action
import com.drdisagree.teledrive.resources.nav_files
import com.drdisagree.teledrive.resources.note_new
import com.drdisagree.teledrive.resources.preview_remove_favorites
import com.drdisagree.teledrive.resources.preview_share_chooser_title
import kotlin.time.Duration.Companion.milliseconds
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalComposeUiApi::class
)
@Composable
fun FilesScreen(
    focusFileId: String? = null,
    onOpenFolder: (String) -> Unit,
    onOpenCrumb: (String?) -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenSearch: (folderId: String?, folderName: String?) -> Unit,
    onOpenTransfers: () -> Unit,
    onViewThumbnailQueue: () -> Unit,
    onNewNote: (String?) -> Unit,
    onEditNote: (String, String) -> Unit,
    onBack: (() -> Unit)?,
    workspaceViewModel: FilesWorkspaceViewModel,
    viewModel: FilesViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectionSnapshot by viewModel.selectionSnapshot.collectAsStateWithLifecycle()
    val selectedFileIds = selectionSnapshot.fileIds
    val selectedFolderIds = selectionSnapshot.folderIds
    val selectedCount = selectionSnapshot.count
    val selectionMode = selectedCount > 0 || selectionSnapshot.selectionModeEnabled
    val touchSelectionActionBar = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    // vc189 Note 8: while the touch selection action bar is showing, claim a
    // lift so the Android transfer bottom strip displaces above this bar
    // instead of being overlapped by it. The claim lives exactly as long as
    // the bar's own gate (touchSelectionActionBar && selectionMode) holds.
    DisposableEffect(touchSelectionActionBar && selectionMode) {
        if (touchSelectionActionBar && selectionMode) {
            val token = SelectionBarPresence.acquire(FILES_SELECTION_BAR_LIFT_DP)
            onDispose { SelectionBarPresence.release(token) }
        } else {
            onDispose { }
        }
    }
    val renameTarget by viewModel.renameTarget.collectAsStateWithLifecycle()
    val files = viewModel.pagedFiles.collectAsLazyPagingItems()
    val infoTarget by viewModel.infoTarget.collectAsStateWithLifecycle()
    val infoFolderPath by viewModel.infoFolderPath.collectAsStateWithLifecycle()
    val storageAudit by viewModel.storageAudit.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val allSelected = selectionSnapshot.allSelected
    val tabs by workspaceViewModel.workspaceTabs.collectAsStateWithLifecycle()
    val selectedTabId by workspaceViewModel.selectedWorkspaceTabId.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateFolder by remember { mutableStateOf(false) }
    // vc189 Note 39: no header sort state — the top header's compact Sort
    // icon was removed (duplicate); the List/Grid row's Sort button below
    // (showSortRowMenu) is the single sort control and drives the same
    // viewModel.setSort / state.sortField / state.sortDirection.
    var showSortRowMenu by remember { mutableStateOf(false) }
    var showViewMenu by remember { mutableStateOf(false) }
    var showHeaderOverflow by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showMovePicker by remember { mutableStateOf(false) }
    var showDriveCopyPicker by remember { mutableStateOf(false) }
    var showDriveMovePicker by remember { mutableStateOf(false) }
    var showCopyPicker by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    // vc199: the parked file awaiting a Remove confirmation (see the
    // FileInfoSheet parked section).
    var removeParkedTarget by remember { mutableStateOf<DriveFile?>(null) }
    var showDuplicateManager by remember { mutableStateOf(false) }
    var showEmptyItems by remember { mutableStateOf(false) }
    var selectingAllFromShortcut by remember { mutableStateOf(false) }
    var deleteAfterSelectAll by remember { mutableStateOf(false) }
    // vc224 item 5: Copy link plumbing — the capabilities gate decides
    // whether the action exists; these only perform it.
    val clipboardManager = LocalClipboardManager.current
    val selectionScope = rememberCoroutineScope()
    val linkCopiedMessage = stringResource(Res.string.common_link_copied)
    val selectionActions = buildList {
        val editableNote = state.capabilities.canEditNote &&
            selectedCount == 1 &&
            selectedFolderIds.isEmpty()
        val filesOnly = selectedFolderIds.isEmpty()
        val selectedItemCount = selectedCount

        // vc235 item 1: Share works for files, folders and mixed selections.
        add(
            MenuAction(
                label = stringResource(Res.string.common_share),
                icon = Icons.Filled.Share
            ) { viewModel.shareSelected() }
        )
        if (state.folderInSelection || state.capabilities.canDownload) {
            add(
                MenuAction(
                    label = stringResource(Res.string.common_download),
                    icon = Icons.Filled.Download
                ) { viewModel.downloadSelected() }
            )
        }
        // vc235 item 1: Copy link for any selection; folders expand and
        // links copy together, one per line (single-file behaviour kept).
        if (selectedItemCount > 0) {
            add(
                MenuAction(
                    label = stringResource(Res.string.common_copy_link),
                    icon = Icons.Filled.Link
                ) { viewModel.copyLinksSelected() }
            )
        }
        if (selectedItemCount > 0) {
            add(
                MenuAction(
                    label = "Storage locations / Free up space",
                    icon = Icons.Filled.CleaningServices
                ) { viewModel.inspectSelectedStorage() }
            )
        }
        if (selectedItemCount == 1) {
            add(
                MenuAction(
                    label = stringResource(Res.string.common_rename),
                    icon = Icons.Filled.DriveFileRenameOutline
                ) { viewModel.requestRenameSelected() }
            )
        }
        add(
            MenuAction(
                label = "Generate thumbnails",
                icon = Icons.Filled.Image
            ) { viewModel.generateThumbnailsSelected() }
        )
        add(
            MenuAction(
                label = stringResource(Res.string.files_copy),
                icon = Icons.Filled.ContentCopy
            ) { showCopyPicker = true }
        )
        add(
            MenuAction(
                label = stringResource(Res.string.files_move_to),
                icon = Icons.AutoMirrored.Filled.DriveFileMove
            ) { showMovePicker = true }
        )
        if (filesOnly && selectedItemCount > 0) {
            add(
                MenuAction(
                    label = "Copy to another drive",
                    icon = Icons.Filled.ContentCopy
                ) { showDriveCopyPicker = true }
            )
            add(
                MenuAction(
                    label = "Move to another drive",
                    icon = Icons.AutoMirrored.Filled.DriveFileMove
                ) { showDriveMovePicker = true }
            )
        }
        add(
            MenuAction(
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
        )
        add(
            MenuAction(
                label = stringResource(
                    if (state.allSelectedAvailableOffline) {
                        Res.string.common_remove_from_offline
                    } else {
                        Res.string.common_make_available_offline
                    }
                ),
                icon = Icons.Filled.OfflinePin
            ) { viewModel.setSelectedAvailableOffline(!state.allSelectedAvailableOffline) }
        )
        add(
            MenuAction(
                label = stringResource(Res.string.files_hide),
                icon = Icons.Filled.VisibilityOff
            ) { viewModel.hideSelected(true) }
        )
        add(
            MenuAction(
                label = stringResource(Res.string.files_archive),
                icon = Icons.Filled.Archive
            ) { viewModel.archiveSelected(true) }
        )
        if (editableNote) {
            add(
                MenuAction(
                    label = stringResource(Res.string.note_edit_action),
                    icon = Icons.Filled.EditNote
                ) { viewModel.editSelectedNote() }
            )
        }
        if (selectedItemCount == 1) {
            add(
                MenuAction(
                    label = stringResource(Res.string.info_details),
                    icon = Icons.Outlined.Info
                ) { viewModel.showInfoForSelection() }
            )
        }
        if (selectedItemCount > 0) {
            add(
                MenuAction(
                    label = "Properties",
                    icon = Icons.Outlined.Info
                ) { showProperties = true }
            )
        }
        add(
            MenuAction(
                label = stringResource(Res.string.common_move_trash),
                icon = Icons.Filled.DeleteOutline
            ) { confirmTrash = true }
        )
    }

    // vc190 Note 1: the secondary normal-browsing header actions live in the
    // MoreVert overflow menu (same ActionMenu pattern as the selection
    // branch) so the TopAppBar stays inside its width budget and the title
    // gets a real slot. Labels, icons, handlers and enable conditions are
    // the exact ones the direct icon buttons carried.
    val headerOverflowActions = buildList {
        add(
            MenuAction(
                label = "Find empty files and folders",
                icon = Icons.Outlined.FolderOff
            ) { showEmptyItems = true }
        )
        add(
            MenuAction(
                label = "View thumbnail queue",
                icon = Icons.Filled.CloudQueue
            ) { onViewThumbnailQueue() }
        )
        if (state.folderId != null) {
            add(
                MenuAction(
                    label = "Find duplicate files in this folder",
                    icon = Icons.Filled.ContentCopy
                ) { showDuplicateManager = true }
            )
        }
    }

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionOverflow = false
    }
    val uploadPicker = LocalMultiFilePicker.current
    val onPickUploads = {
        uploadPicker.pick { references ->
            if (references.isNotEmpty()) viewModel.importAndUpload(references)
        }
    }
    val folderUploadPicker = LocalFolderPicker.current
    val onPickUploadFolder = {
        // vc254: several folders in one pick, uploaded into this folder.
        folderUploadPicker.pickMultiple { paths ->
            if (paths.isNotEmpty()) viewModel.importAndUpload(paths)
        }
    }

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionOverflow = false
    }

    val deleteConsentLauncher = LocalDeleteConsentLauncher.current

    val viewTransfersLabel = stringResource(Res.string.snackbar_view_transfers)
    val isThumbnailQueueMessage: (UiText) -> Boolean = { message ->
        message is UiText.Plain &&
            message.value.startsWith("Added ") &&
            message.value.contains("missing thumbnails to the priority queue")
    }
    CollectSnackbarMessages(
        messages = viewModel.messages,
        hostState = snackbarHostState,
        actionLabel = { message ->
            when {
                isThumbnailQueueMessage(message) -> "View queue"
                message is UiText.Resource &&
                    message.resource == Res.string.files_queued_for_download -> viewTransfersLabel
                else -> null
            }
        },
        onAction = { message ->
            if (isThumbnailQueueMessage(message)) onViewThumbnailQueue()
            else onOpenTransfers()
        }
    )
    LaunchedEffect(Unit) {
        viewModel.deleteConsentRequests.collect { request ->
            deleteConsentLauncher.launch(request) { granted ->
                if (granted) viewModel.retryLocalCopyRemoval()
            }
        }
    }

    val working by viewModel.working.collectAsStateWithLifecycle()
    working?.let { BlockingProgressDialog(message = it.resolve()) }


    val gridState = rememberLazyGridState()
    // While this list is scrolling, keep the publish outbox from writing to
    // the files table: each write invalidates this list's paging source and
    // forces a reload mid-gesture (F1). The gate expires on its own shortly
    // after scrolling stops, so nothing has to clear it.
    LaunchedEffect(gridState.isScrollInProgress) {
        if (gridState.isScrollInProgress) {
            while (gridState.isScrollInProgress) {
                PublishInteractionGate.keepBusy()
                delay(1_000)
            }
        }
    }
    val filesCommandFocusRequester = rememberCollectionCommandFocusRequester()
    // Folder changes are navigation now: each folder is its own destination with its
    // own ViewModel and grid state, so the screen that was left behind is never
    // emptied or reloaded. These handlers are the only places this screen asks to
    // change the visible folder. Each one marks the publish gate busy first: a
    // folder change makes the incoming list load and settle over the next few
    // seconds, and publish-outbox writes stay out of that window (F1), exactly as
    // they did when the folder swap happened in place.
    fun openFolder(folderId: String) {
        PublishInteractionGate.markBusy(4_000L)
        onOpenFolder(folderId)
    }

    fun openCrumb(folderId: String?) {
        PublishInteractionGate.markBusy(4_000L)
        onOpenCrumb(folderId)
    }

    fun navigateBackOneStep() {
        val back = onBack ?: return
        PublishInteractionGate.markBusy(4_000L)
        back()
    }

    AppBackHandler(
        enabled = showDuplicateManager || showEmptyItems || selectionMode || state.folderId != null || onBack != null
    ) {
        when {
            showDuplicateManager -> showDuplicateManager = false
            showEmptyItems -> showEmptyItems = false
            selectionMode -> viewModel.clearSelection()
            else -> navigateBackOneStep()
        }
    }
    fun activateTab(tab: FilesTabState) {
        if (tab.id == selectedTabId) return
        viewModel.clearSelection()
        workspaceViewModel.selectWorkspaceTab(tab.id)
        PublishInteractionGate.markBusy(4_000L)
        onOpenCrumb(tab.folderId)
    }
    fun createTab() {
        viewModel.clearSelection()
        workspaceViewModel.createWorkspaceTab()
        PublishInteractionGate.markBusy(4_000L)
        onOpenCrumb(null)
    }
    fun closeTab(tab: FilesTabState) {
        if (tabs.size <= 1) return
        val replacement = workspaceViewModel.closeWorkspaceTab(tab.id) ?: return
        viewModel.clearSelection()
        PublishInteractionGate.markBusy(4_000L)
        onOpenCrumb(replacement.folderId)
    }
    fun closeAllTabs() {
        workspaceViewModel.closeAllWorkspaceTabs()
        viewModel.clearSelection()
        PublishInteractionGate.markBusy(4_000L)
        onOpenCrumb(null)
    }
    val activeFolderLabel = if (state.folderId == null) {
        stringResource(Res.string.files)
    } else {
        state.breadcrumbs.lastOrNull()?.name?.resolve() ?: "Folder"
    }
    // The visible screen owns the selected tab's home: while this destination is the
    // resumed one, the tab tracks the folder it is showing, so switching away and
    // back lands where the browsing left off. Covered screens must not rewrite it,
    // so the sync waits until this entry's lifecycle reaches RESUMED.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(selectedTabId, state.folderId, activeFolderLabel, state.loaded, lifecycleOwner) {
        if (!state.loaded) return@LaunchedEffect
        snapshotFlow { lifecycleOwner.lifecycle.currentState }
            .first { it.isAtLeast(Lifecycle.State.RESUMED) }
        workspaceViewModel.updateSelectedWorkspaceTab(state.folderId, activeFolderLabel)
    }

    // Scroll positions are kept per tab and folder in the workspace store, because a
    // folder's destination is destroyed when it is popped (for example by a tab
    // switch) and the store is what puts the recreated screen back at the place the
    // user left. The restore itself is the patient one: it steps down page by page
    // as paging loads more, actively scrolls to the top when the saved place is
    // (0, 0) (vc189 Note 22 — a stored top must be enforced, not assumed), and the
    // position is written back continuously once the restore has visibly settled.
    val storedPosition = remember(selectedTabId, state.folderId) {
        workspaceViewModel.fileListPosition(selectedTabId, state.folderId) ?: (0 to 0)
    }
    gridState.rememberPosition(
        initial = storedPosition,
        itemCount = state.folders.size + files.itemCount,
        onRemember = { index, offset ->
            workspaceViewModel.saveFileListPosition(
                selectedTabId,
                state.folderId,
                index,
                offset
            )
        },
        endOfPagination = files.loadState.append.endOfPaginationReached
    )
    var fabVisible by remember { mutableStateOf(true) }
    val listScrolls by remember {
        derivedStateOf { gridState.canScrollForward || gridState.canScrollBackward }
    }
    LaunchedEffect(listScrolls) { if (!listScrolls) fabVisible = true }
    val fabScrollConnection = remember {
        object : NestedScrollConnection {
            @Suppress("SameReturnValue")
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!listScrolls) return Offset.Zero
                when {
                    available.y < -FAB_SCROLL_THRESHOLD -> fabVisible = false
                    available.y > FAB_SCROLL_THRESHOLD -> fabVisible = true
                }
                return Offset.Zero
            }
        }
    }
    val lifted by rememberToolbarLift(gridState)

    var highlightedFileId by remember(focusFileId) { mutableStateOf<String?>(null) }
    LaunchedEffect(focusFileId) {
        val target = focusFileId ?: return@LaunchedEffect
        // The effect starts before paging has anything, so wait for the first
        // page rather than giving up on an empty list.
        snapshotFlow { files.itemCount to files.loadState.refresh }
            .first { (count, refresh) -> count > 0 && refresh !is LoadState.Loading }

        var rounds = 0
        while (rounds++ < FOCUS_PAGE_LIMIT) {
            val index = (0 until files.itemCount)
                .firstOrNull { files.peek(it)?.id == target }
            if (index != null) {
                gridState.animateScrollToItem(state.folders.size + index)
                highlightedFileId = target
                delay(FOCUS_HIGHLIGHT_MS.milliseconds)
                highlightedFileId = null
                return@LaunchedEffect
            }
            if (files.loadState.append.endOfPaginationReached) return@LaunchedEffect

            val loaded = files.itemCount
            files[loaded - 1]
            val grew = withTimeoutOrNull(FOCUS_PAGE_WAIT_MS.milliseconds) {
                snapshotFlow { files.itemCount to files.loadState.append.endOfPaginationReached }
                    .first { (count, ended) -> count > loaded || ended }
            }
            if (grew == null) return@LaunchedEffect
        }
    }

    val density = LocalDensity.current
    var snackbarHeight by remember { mutableStateOf(0.dp) }
    val fabLift by animateDpAsState(targetValue = snackbarHeight, label = "fabLift")

    FileDropArea(onDropped = { references -> viewModel.importAndUpload(references) }) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .collectionCommandShortcuts(
                    focusRequester = filesCommandFocusRequester,
                    onSelectAll = {
                        if (showDuplicateManager || showEmptyItems) {
                            false
                        } else {
                            when {
                                selectingAllFromShortcut -> Unit
                                allSelected -> viewModel.clearSelection()
                                else -> {
                                    selectingAllFromShortcut = true
                                    viewModel.selectAll {
                                        selectingAllFromShortcut = false
                                        if (deleteAfterSelectAll) {
                                            deleteAfterSelectAll = false
                                            if (
                                                viewModel.selectionSnapshot.value.count > 0 &&
                                                !showCreateFolder && renameTarget == null
                                            ) {
                                                confirmTrash = true
                                            }
                                        }
                                    }
                                }
                            }
                            true
                        }
                    },
                    onDelete = {
                        when {
                            showDuplicateManager || showEmptyItems || showCreateFolder || renameTarget != null -> false
                            selectingAllFromShortcut -> {
                                deleteAfterSelectAll = true
                                true
                            }
                            selectedCount > 0 -> {
                                confirmTrash = true
                                true
                            }
                            else -> false
                        }
                    },
                    onCopy = {
                        if (showDuplicateManager || showEmptyItems) false else viewModel.copyToClipboardSelected()
                    },
                    onCut = {
                        if (showDuplicateManager || showEmptyItems) false else viewModel.cutSelected()
                    },
                    onPaste = {
                        if (!showDuplicateManager && !showEmptyItems && viewModel.hasClipboardItems()) {
                            viewModel.paste()
                            true
                        } else false
                    },
                    onNewFolder = {
                        if (showDuplicateManager || showEmptyItems) false else { showCreateFolder = true; true }
                    },
                    onNewTab = {
                        if (showDuplicateManager || showEmptyItems) false else { createTab(); true }
                    },
                    // Files has no inline text editor in this workspace (edit dialogs
                    // are separate windows), so handle shortcuts before row/button children.
                    interceptBeforeChildren = true
                )
        ) {
            Scaffold(
                snackbarHost = {},
                topBar = {
                    if (showDuplicateManager) {
                        // The active utility screen provides its own title and back control.
                    } else if (showEmptyItems) {
                        // vc189 Note 43: the shell owns the Empty items header, like
                        // every healthy section (Trash, Transfers, Free up space all
                        // draw exactly one TopAppBar with the back affordance in its
                        // navigationIcon slot). EmptyItemsScreen no longer draws a
                        // second back button of its own in the same corner — its old
                        // hand-rolled header row sat at a different inset (18 dp
                        // column padding vs the TopAppBar slot), so the corner
                        // carried two back affordances from two layers. This back
                        // flips the same state the screen's own back flipped.
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                // vc190 Note 1: same maxLines guard as the
                                // other titles in this file — this branch has
                                // no actions today, so the guard is free
                                // insurance against the crush family.
                                Text(
                                    text = "Empty items",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            navigationIcon = {
                                TooltipIconButton(
                                    tooltip = stringResource(Res.string.common_back),
                                    onClick = { showEmptyItems = false }
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = stringResource(Res.string.common_back)
                                    )
                                }
                            }
                        )
                    } else if (selectionMode) {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                SelectionTitleWithSize(
                                    count = selectedCount,
                                    fileIds = selectedFileIds,
                                    folderIds = selectedFolderIds,
                                    countText = stringResource(
                                        Res.string.common_selection_count,
                                        selectedCount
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
                                // vc203 (report 82 note 6): the select-all toggle
                                // carries DoneAll, NOT SelectAll — the dashed-square
                                // SelectAll glyph belongs to the range-fill button
                                // beside it alone, so the two remaining selection
                                // buttons never share an icon again.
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
                                            Icons.Filled.DoneAll
                                        },
                                        contentDescription = if (allSelected) {
                                            stringResource(Res.string.common_deselect_all)
                                        } else {
                                            stringResource(Res.string.common_select_all)
                                        }
                                    )
                                }
                                // Range-fill button. It is the working drag selection as a
                                // button: select one item, tap another, tap
                                // this, and the whole closed range between the
                                // selection's extremes selects. The commit
                                // lives in the VM (vc202 W5): it plans the fill
                                // in ID space over the repository's full
                                // ordered id list and commits through the same
                                // range-session state the drag uses, so the
                                // result is identical to a drag fill — complete,
                                // no skips, add-only, idempotent. (vc200 planned
                                // it here over `files.peek`, which silently
                                // dropped items in never-loaded paging pages
                                // from the range.) Disabled below two selected
                                // items: with fewer than two extremes there is
                                // no range to fill.
                                // vc205 (report 84 note 7): the button toggles
                                // like Select all — while the selection is
                                // exactly its last fill, the tooltip offers
                                // Deselect all and the tap clears (the
                                // decision lives in the ViewModel).
                                TooltipIconButton(
                                    tooltip = stringResource(
                                        if (selectionSnapshot.rangeFillArmed) {
                                            Res.string.common_deselect_all
                                        } else {
                                            Res.string.common_select_range
                                        }
                                    ),
                                    enabled = selectedCount >= 2,
                                    onClick = viewModel::fillSelectionBetweenExtremes
                                ) {
                                    Icon(
                                        Icons.Filled.SelectAll,
                                        contentDescription = stringResource(
                                            if (selectionSnapshot.rangeFillArmed) {
                                                Res.string.common_deselect_all
                                            } else {
                                                Res.string.common_select_range
                                            }
                                        )
                                    )
                                }
                                // vc203 (report 82 note 6, Pranto's instruction):
                                // the third top-bar button — Invert selection
                                // (SwapHoriz) — is DELETED from this bar, button
                                // and behaviour alike (FilesViewModel.invertSelection
                                // is removed with it; it had no other caller).
                                if (selectedCount > 0) {
                                    if (!touchSelectionActionBar) {
                                        TooltipIconButton(tooltip = stringResource(Res.string.files_move), onClick = { showMovePicker = true }) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.DriveFileMove,
                                                contentDescription = stringResource(Res.string.files_move)
                                            )
                                        }
                                    }
                                    if (!touchSelectionActionBar) {
                                        Box {
                                            TooltipIconButton(
                                                tooltip = stringResource(Res.string.common_actions),
                                                onClick = { showSelectionOverflow = true }
                                            ) {
                                                Icon(
                                                    Icons.Filled.MoreVert,
                                                    contentDescription = stringResource(Res.string.common_actions)
                                                )
                                            }
                                            ActionMenu(
                                                expanded = showSelectionOverflow,
                                                onDismissRequest = { showSelectionOverflow = false },
                                                actions = selectionActions
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                // vc190 Note 1: guard the title like the
                                // selection-branch title above — without
                                // maxLines, a narrow leftover slot soft-wraps
                                // the title one character per line.
                                Text(
                                    text = stringResource(Res.string.files),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            navigationIcon = {
                                TooltipIconButton(
                                    tooltip = stringResource(Res.string.common_back),
                                    onClick = ::navigateBackOneStep,
                                    enabled = state.folderId != null || onBack != null
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = stringResource(Res.string.common_back)
                                    )
                                }
                            },
                            actions = {
                                // vc190 Note 1: Find empty files, the
                                // thumbnail queue and (in a folder) Find
                                // duplicates moved into the MoreVert
                                // overflow at the end of this row
                                // (headerOverflowActions) — as direct icons
                                // the row totalled 7 x 48 dp of actions +
                                // 48 dp back = 384 dp on a ~360 dp bar, and
                                // the title was crushed into the leftover
                                // slot. Select, Search, New folder and View
                                // stay direct; RefreshAction self-gates to
                                // 0 dp on pull-to-refresh platforms, so it
                                // costs the phone-width budget nothing.
                                TooltipIconButton(tooltip = stringResource(Res.string.common_select), onClick = viewModel::startSelectionMode) {
                                    Icon(
                                        Icons.Filled.CheckBoxOutlineBlank,
                                        contentDescription = stringResource(Res.string.common_select)
                                    )
                                }
                                RefreshAction(
                                    refreshing = refreshing,
                                    onRefresh = viewModel::refresh
                                )
                                val searchFolderName = state.folderName.resolve()
                                TooltipIconButton(
                                    tooltip = stringResource(Res.string.files_search),
                                    onClick = {
                                        onOpenSearch(
                                            state.folderId,
                                            searchFolderName.takeIf { state.folderId != null }
                                        )
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.Search,
                                        contentDescription = stringResource(Res.string.files_search)
                                    )
                                }
                                TooltipIconButton(tooltip = stringResource(Res.string.files_new_folder), onClick = { showCreateFolder = true }) {
                                    Icon(
                                        Icons.Filled.CreateNewFolder,
                                        contentDescription = stringResource(Res.string.files_new_folder)
                                    )
                                }
                                Box {
                                    TooltipIconButton(tooltip = stringResource(Res.string.files_change_view), onClick = { showViewMenu = true }) {
                                        Icon(
                                            Icons.Filled.ViewList,
                                            contentDescription = stringResource(Res.string.files_change_view)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showViewMenu,
                                        onDismissRequest = { showViewMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.files_view_grid)) },
                                            onClick = {
                                                showViewMenu = false
                                                viewModel.setViewMode(ViewMode.GRID)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.files_view_list)) },
                                            onClick = {
                                                showViewMenu = false
                                                viewModel.setViewMode(ViewMode.LIST)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.files_view_details)) },
                                            onClick = {
                                                showViewMenu = false
                                                viewModel.setViewMode(ViewMode.DETAILS)
                                            }
                                        )
                                    }
                                }
                                Box {
                                    TooltipIconButton(
                                        tooltip = stringResource(Res.string.common_actions),
                                        onClick = { showHeaderOverflow = true }
                                    ) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            contentDescription = stringResource(Res.string.common_actions)
                                        )
                                    }
                                    ActionMenu(
                                        expanded = showHeaderOverflow,
                                        onDismissRequest = { showHeaderOverflow = false },
                                        actions = headerOverflowActions
                                    )
                                }
                                // vc189 Note 39: the compact Sort icon that
                                // used to sit here as the last header action
                                // is removed — it duplicated the List/Grid
                                // row's Sort button (same SortMenu, same
                                // state.sortField/sortDirection, same
                                // viewModel.setSort). No replacement slot:
                                // TopAppBar end-aligns its actions row, so
                                // the freed 48 dp becomes open space before
                                // the remaining icons instead of a hole at
                                // the end, and every remaining icon keeps
                                // its order, action and touch target.
                            }
                        )
                    }
                },
                floatingActionButton = {
                    AnimatedVisibility(
                        visible = !showDuplicateManager && !showEmptyItems && !selectionMode && (fabVisible || showAddMenu),
                        enter = scaleIn() + fadeIn(),
                        exit = scaleOut() + fadeOut()
                    ) {
                        FloatingActionButtonMenu(
                            expanded = showAddMenu,
                            modifier = Modifier.padding(
                                bottom = fabLift + if (LocalBottomBarInset.current > 0.dp) {
                                    FabBottomBarInset
                                } else {
                                    0.dp
                                }
                            ),
                            button = {
                                ToggleFloatingActionButton(
                                    checked = showAddMenu,
                                    onCheckedChange = { showAddMenu = it }
                                ) {
                                    Icon(
                                        imageVector = if (showAddMenu) {
                                            Icons.Filled.Close
                                        } else {
                                            Icons.Filled.Add
                                        },
                                        contentDescription = stringResource(Res.string.common_add),
                                        tint = if (showAddMenu) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }
                            }
                        ) {
                            FloatingActionButtonMenuItem(
                                onClick = {
                                    showAddMenu = false
                                    onPickUploads()
                                },
                                icon = {
                                    Icon(
                                        Icons.Filled.Upload,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                text = { Text(stringResource(Res.string.files_add_files)) }
                            )
                            FloatingActionButtonMenuItem(
                                onClick = {
                                    showAddMenu = false
                                    onPickUploadFolder()
                                },
                                icon = {
                                    Icon(
                                        Icons.Filled.DriveFolderUpload,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                text = { Text(stringResource(Res.string.files_add_folder)) }
                            )
                            FloatingActionButtonMenuItem(
                                onClick = {
                                    showAddMenu = false
                                    onNewNote(state.folderId)
                                },
                                icon = {
                                    Icon(
                                        Icons.Filled.EditNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                text = { Text(stringResource(Res.string.note_new)) }
                            )
                        }
                    }
                }
            ) { padding ->
                var everLoaded by remember(state.folderId) { mutableStateOf(false) }
                val loadingNow = !state.loaded || files.isInitialLoad
                LaunchedEffect(loadingNow) {
                    if (!loadingNow) everLoaded = true
                }
                // vc248: folders already known show at once; the full
                // Opening screen is only for a truly empty first load.
                val isLoading = loadingNow && !everLoaded &&
                    state.folders.isEmpty() && files.itemCount == 0
                val isEmpty = files.itemCount == 0 && state.folders.isEmpty() && !loadingNow
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = padding.calculateTopPadding())
                        .nestedScroll(fabScrollConnection)
                ) {
                    val duplicateManagerFolderId = state.folderId
                    if (showDuplicateManager && duplicateManagerFolderId != null) {
                        DuplicateManagerScreen(
                            folderId = duplicateManagerFolderId,
                            onBack = { showDuplicateManager = false },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (showEmptyItems) {
                        EmptyItemsScreen(
                            folderId = state.folderId,
                            onMoveSelected = { fileIds, folderIds ->
                                viewModel.selectItems(fileIds, folderIds)
                                showEmptyItems = false
                                showMovePicker = true
                            },
                            onCopySelected = { fileIds, folderIds ->
                                viewModel.selectItems(fileIds, folderIds)
                                showEmptyItems = false
                                showCopyPicker = true
                            },
                            onDeleteSelected = { fileIds, folderIds ->
                                viewModel.selectItems(fileIds, folderIds)
                                showEmptyItems = false
                                confirmTrash = true
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { tab ->
                                FileTabDropTarget(
                                    modifier = Modifier,
                                    onDrop = { payload, copy ->
                                        tab.id != selectedTabId &&
                                            viewModel.handleTabDrop(payload, tab.folderId, copy)
                                    }
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = { activateTab(tab) },
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (tab.id == selectedTabId) {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                } else {
                                                    Color.Transparent
                                                },
                                                contentColor = if (tab.id == selectedTabId) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        if (tabs.size > 1) {
                                            TooltipIconButton(tooltip = "Close ${tab.label} tab", onClick = { closeTab(tab) }, modifier = Modifier.size(28.dp)) {
                                                Icon(
                                                    Icons.Filled.Close,
                                                    contentDescription = "Close ${tab.label} tab",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TooltipIconButton(tooltip = "Open new Files tab", onClick = ::createTab) {
                            Icon(Icons.Filled.Add, contentDescription = "Open new Files tab")
                        }
                        if (tabs.size > 1) {
                            TooltipIconButton(
                                tooltip = "Close all Files tabs",
                                onClick = ::closeAllTabs
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Close all Files tabs"
                                )
                            }
                        }
                    }
                    Breadcrumbs(
                        crumbs = state.breadcrumbs,
                        onOpen = ::openCrumb,
                        itemCount = state.folders.size + files.itemCount
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = space.md, vertical = space.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SingleChoiceSegmentedButtonRow {
                            SegmentedButton(
                                selected = state.viewMode == ViewMode.LIST,
                                onClick = { viewModel.setViewMode(ViewMode.LIST) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                icon = {
                                    Icon(
                                        Icons.Filled.ViewList,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(Res.string.files_view_list)) }
                            )
                            SegmentedButton(
                                selected = state.viewMode == ViewMode.GRID,
                                onClick = { viewModel.setViewMode(ViewMode.GRID) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                icon = {
                                    Icon(
                                        Icons.Filled.GridView,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(Res.string.files_view_grid)) }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Box {
                            TextButton(onClick = { showSortRowMenu = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Sort,
                                    contentDescription = stringResource(Res.string.files_sort)
                                )
                                Spacer(Modifier.width(space.xs))
                                Text(stringResource(Res.string.files_sort))
                            }
                            SortMenu(
                                expanded = showSortRowMenu,
                                current = state.sortField,
                                direction = state.sortDirection,
                                onDismiss = { showSortRowMenu = false },
                                onSelect = { field, direction ->
                                    showSortRowMenu = false
                                    viewModel.setSort(field, direction)
                                }
                            )
                        }
                    }
                    // vc235 item 17: kind filter chips with counts, behind a
                    // manual Hide/Show strip (vc233 pattern, never auto-hide).
                    var showKindChips by remember(state.folderId) { mutableStateOf(true) }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = space.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showKindChips = !showKindChips }) {
                            Text(if (showKindChips) "Hide filters" else "Show filters")
                        }
                        if (state.kindFilter != null) {
                            Text(
                                text = "${state.kindFilter?.label} · ${files.itemCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (showKindChips) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = space.md, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = state.kindFilter == null,
                                onClick = { viewModel.setKindFilter(null) },
                                label = {
                                    Text(
                                        when {
                                            state.kindTotal <= 0 -> "All"
                                            state.includeSubfolders ->
                                                "All ${state.kindTotal} incl. subfolders"
                                            else -> "All ${state.kindTotal}"
                                        }
                                    )
                                }
                            )
                            state.kindCounts.forEach { (kind, count) ->
                                FilterChip(
                                    selected = state.kindFilter == kind,
                                    onClick = {
                                        viewModel.setKindFilter(
                                            if (state.kindFilter == kind) null else kind
                                        )
                                    },
                                    label = { Text("${kind.pluralLabel} $count") }
                                )
                            }
                            FilterChip(
                                selected = state.includeSubfolders,
                                onClick = {
                                    viewModel.setIncludeSubfolders(!state.includeSubfolders)
                                },
                                label = {
                                    Text(
                                        if (state.includeSubfolders) {
                                            "Including subfolders"
                                        } else {
                                            "This folder"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    RefreshableContent(
                        isRefreshing = refreshing,
                        onRefresh = viewModel::refresh,
                        modifier = Modifier
                            .fillMaxSize()
                            .onDesktopEmptySpaceContextClick(
                                onContextClick = {
                                    if (!selectionMode) showAddMenu = true
                                },
                                onEmptySpaceClick = {
                                    if (showAddMenu) showAddMenu = false
                                }
                            )
                    ) {
                        // Retry counter (Backup pattern): without it
                        // a retry while still loading keeps the
                        // timed-out error up — no spinner feedback.
                        var loadRetryKey by remember { mutableStateOf(0) }
                        val loadTimedOut = rememberLoadTimedOut(
                            isLoading, retryKey = loadRetryKey
                        )
                        if (isLoading && loadTimedOut) {
                            ErrorState(
                                message = "This folder is taking too long to open. " +
                                    "Your files are safe — try again.",
                                onRetry = {
                                    loadRetryKey++
                                    viewModel.retryLoad()
                                }
                            )
                        } else if (isLoading) {
                            // vc280 Note 74: opening skeleton, not blank.
                            FileListSkeleton()
                        } else if (isEmpty) {
                            EmptyState(
                                icon = Icons.Outlined.FolderOff,
                                title = stringResource(Res.string.files_nothing_here_yet),
                                description = stringResource(Res.string.files_back_import_appear)
                            )
                        } else {
                            FilesContent(
                                highlightedFileId = highlightedFileId,
                                gridState = gridState,
                                state = state,
                                selectionMode = selectionMode,
                                selectedFileIds = selectedFileIds,
                                selectedFolderIds = selectedFolderIds,
                                onShowContextMenu = { showSelectionOverflow = true },
                                files = files,
                                padding = PaddingValues(
                                    bottom = padding.calculateBottomPadding() +
                                            LocalBottomBarInset.current
                                ),
                                onOpenFolder = ::openFolder,
                                // Scroll positions are saved continuously by the
                                // rememberPosition wiring above, so opening a preview
                                // needs no save-on-exit step on any platform.
                                onSaveScrollPosition = {},
                                onOpenFile = onOpenFile,
                                onRequestTrash = { confirmTrash = true },
                                onCreateFolder = { showCreateFolder = true },
                                onCreateTab = ::createTab,
                                onBack = ::navigateBackOneStep,
                                viewModel = viewModel
                            )
                        }
                    }
                    }
                }
            }
            if (touchSelectionActionBar && selectionMode) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = space.sm)
                            // The floating nav bar measures its 88dp from above the
                            // system navigation bar (windowInsetsPadding); without the
                            // same baseline this bar slides under the pill and the
                            // system bar area on devices with a tall nav bar.
                            .navigationBarsPadding()
                            .padding(bottom = LocalBottomBarInset.current + space.sm),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 4.dp
                    ) {
                        // Contextual-bar form (spec §4, Slice 4 mini-ledger): the
                        // count sits at the leading edge, Select all / Download /
                        // Trash are direct actions, and everything else stays in
                        // the existing overflow (selectionActions). Rendering this
                        // bar never mutates the selection set — it reads
                        // selectedCount only, and it appears and
                        // disappears with selection mode exactly as the old bar
                        // did (same touchSelectionActionBar && selectionMode gate).
                        // vc191 Note 12: the shared selection-bar row
                        // (components/SelectionBar.kt) — the count and every
                        // action label get intrinsic width, single-line, and
                        // the row scrolls sideways on narrow screens instead
                        // of crushing text into equal weighted slots.
                        SelectionBarRow(
                            countText = stringResource(
                                Res.string.common_selection_count,
                                selectedCount
                            ),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = space.xs)
                        ) {
                            SelectionBarAction(
                                label = stringResource(Res.string.common_select_all),
                                icon = Icons.Filled.SelectAll,
                                onClick = viewModel::selectAll
                            )
                            SelectionBarAction(
                                label = stringResource(Res.string.common_download),
                                icon = Icons.Filled.Download,
                                enabled = selectedCount > 0 &&
                                    (state.folderInSelection || state.capabilities.canDownload),
                                onClick = viewModel::downloadSelected
                            )
                            SelectionBarAction(
                                label = "Trash",
                                icon = Icons.Filled.DeleteOutline,
                                enabled = selectedCount > 0,
                                onClick = { confirmTrash = true }
                            )
                            Box {
                                SelectionBarAction(
                                    label = "More",
                                    icon = Icons.Filled.MoreVert,
                                    enabled = selectedCount > 0,
                                    onClick = { showSelectionOverflow = true }
                                )
                                ActionMenu(
                                    expanded = showSelectionOverflow,
                                    onDismissRequest = { showSelectionOverflow = false },
                                    actions = selectionActions
                                )
                            }
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            ) {
                BottomBarSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.onSizeChanged { size ->
                        snackbarHeight = with(density) { size.height.toDp() }
                    }
                )
            }
        }
    }

    if (showProperties && selectedCount > 0) {
        PropertiesDialog(
            fileIds = selectedFileIds,
            folderIds = selectedFolderIds,
            onDismiss = { showProperties = false }
        )
    }

    if (showMovePicker || showCopyPicker) {
        val moving = showMovePicker
        FolderPickerHost(
            title = stringResource(
                if (moving) Res.string.files_move_to else Res.string.files_copy_to
            ),
            confirmLabel = stringResource(
                if (moving) Res.string.files_move_here else Res.string.files_copy_here
            ),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            excludedFolderIds = selectedFolderIds,
            memoryKey = if (moving) "files.move" else "files.copy",
            onConfirm = { target ->
                showMovePicker = false
                showCopyPicker = false
                if (moving) viewModel.moveSelected(target) else viewModel.copySelected(target)
            },
            onDismiss = {
                showMovePicker = false
                showCopyPicker = false
            }
        )
    }
    if (showDriveCopyPicker || showDriveMovePicker) {
        val movingToDrive = showDriveMovePicker
        val drives by viewModel.destinationDrives.collectAsStateWithLifecycle()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDriveCopyPicker = false; showDriveMovePicker = false },
            title = { Text(if (movingToDrive) "Move to drive" else "Copy to drive") },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    if (drives.isEmpty()) Text("No other drives found yet.")
                    drives.forEach { drive ->
                        Text(
                            text = drive.title,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    showDriveCopyPicker = false
                                    showDriveMovePicker = false
                                    if (movingToDrive) {
                                        viewModel.moveSelectedToDrive(drive.chatId)
                                    } else {
                                        viewModel.copySelectedToDrive(drive.chatId)
                                    }
                                }
                                .padding(vertical = 12.dp),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showDriveCopyPicker = false; showDriveMovePicker = false }
                ) { Text("Cancel") }
            }
        )
    }
    if (showCreateFolder) {
        RenameDialog(
            title = stringResource(Res.string.files_new_folder),
            initialValue = "",
            confirmLabel = stringResource(Res.string.common_create),
            onConfirm = {
                showCreateFolder = false
                // Enter the new folder at once (2026-12-24).
                viewModel.createFolder(it) { folder ->
                    onOpenFolder(folder.id)
                }
            },
            onDismiss = { showCreateFolder = false }
        )
    }
    renameTarget?.let { target ->
        RenameDialog(
            title = if (target.isFolder) stringResource(Res.string.files_rename_folder) else stringResource(
                Res.string.files_rename_file
            ),
            initialValue = target.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissRename
        )
    }
    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(
                Res.string.common_confirm_trash_count_title,
                selectedCount
            ),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            confirmOnEnter = true,
            onConfirm = {
                confirmTrash = false
                viewModel.trashSelected()
            },
            onDismiss = { confirmTrash = false }
        )
    }
    val fileRevealer = LocalFileRevealer.current
    storageAudit?.let { snapshot ->
        StorageAuditDialog(
            snapshot = snapshot,
            onRefresh = viewModel::refreshStorageAudit,
            onDismiss = viewModel::dismissStorageAudit,
            canReveal = fileRevealer != null,
            onReveal = { path -> fileRevealer?.reveal(path) ?: false },
            onDeleteManagedCopies = viewModel::deleteAuditedLocalCopies
        )
    }
    LaunchedEffect(Unit) {
        viewModel.editRequests.collect { request ->
            onEditNote(request.fileId, request.title)
        }
    }

    val fileSharer = LocalFileSharer.current
    val shareChooserTitle = stringResource(Res.string.preview_share_chooser_title)
    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            request.linksText?.let {
                clipboardManager.setText(AnnotatedString(it))
            }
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

    val sharedUris by viewModel.sharedUris.collectAsStateWithLifecycle()
    if (sharedUris.isNotEmpty()) {
        FolderPickerHost(
            title = stringResource(Res.string.files_share_destination_title),
            confirmLabel = stringResource(Res.string.files_share_destination_confirm),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            memoryKey = "files.share",
            onConfirm = { target -> viewModel.acceptShare(sharedUris, target) },
            onDismiss = viewModel::dismissShare
        )
    }

    val folderInfoTarget by viewModel.folderInfoTarget.collectAsStateWithLifecycle()
    folderInfoTarget?.let { folder ->
        FolderInfoSheet(folder = folder, onDismiss = viewModel::dismissFolderInfo)
    }

    infoTarget?.let { file ->
        FileInfoSheet(
            file = file,
            onDismiss = viewModel::dismissInfo,
            folderPath = infoFolderPath,
            // vc199: the parked file's resolution actions.
            onRetryParked = {
                viewModel.dismissInfo()
                viewModel.retryParkedFile(file.id)
            },
            onReplaceParked = {
                viewModel.dismissInfo()
                viewModel.replaceParkedFile(file.id)
            },
            onRemoveParked = { removeParkedTarget = file }
        )
    }
    removeParkedTarget?.let { file ->
        ConfirmDialog(
            title = stringResource(Res.string.info_sync_remove_confirm_title),
            message = stringResource(Res.string.info_sync_remove_confirm_message),
            confirmLabel = stringResource(Res.string.info_sync_remove_file),
            destructive = true,
            onConfirm = {
                removeParkedTarget = null
                viewModel.dismissInfo()
                viewModel.removeParkedFile(file.id)
            },
            onDismiss = { removeParkedTarget = null }
        )
    }
}


/** Deep trees keep only the last three folders inline, so the row never grows past one line. */
@Composable
private fun Breadcrumbs(
    crumbs: List<FolderCrumb>,
    onOpen: (String?) -> Unit,
    itemCount: Int
) {
    var showCollapsed by remember { mutableStateOf(false) }
    val inlineCount = INLINE_CRUMBS.coerceAtMost(crumbs.size)
    val collapsed = crumbs.dropLast(inlineCount)
    val inline = crumbs.takeLast(inlineCount)

    // Demo-3 path bar (spec §4): a full-width bar under the app bar on its own
    // surface step. It does not lift with the app bar (spec §3.5).
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = space.md, vertical = space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (collapsed.isNotEmpty()) {
                    Box {
                        CrumbLabel(
                            text = "…",
                            current = false,
                            onClick = { showCollapsed = true }
                        )
                        DropdownMenu(
                            expanded = showCollapsed,
                            onDismissRequest = { showCollapsed = false }
                        ) {
                            collapsed.forEach { crumb ->
                                DropdownMenuItem(
                                    text = { Text(crumb.name.resolve()) },
                                    onClick = {
                                        showCollapsed = false
                                        onOpen(crumb.id)
                                    }
                                )
                            }
                        }
                    }
                    CrumbSeparator()
                }
                inline.forEachIndexed { index, crumb ->
                    if (index > 0) CrumbSeparator()
                    CrumbLabel(
                        text = crumb.name.resolve(),
                        current = index == inline.lastIndex,
                        onClick = { onOpen(crumb.id) },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            Text(
                modifier = Modifier.padding(start = 8.dp),
                text = pluralStringResource(Res.plurals.item_count, itemCount, itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CrumbSeparator() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun CrumbLabel(
    text: String,
    current: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        // Path bar type assignment (spec §3.4): segments are labelLarge, the
        // current segment is titleSmall semibold. Every segment stays tappable.
        style = if (current) {
            MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        } else {
            MaterialTheme.typography.labelLarge
        },
        color = if (current) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.primary
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    )
}

private const val INLINE_CRUMBS = 3

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilesContent(
    highlightedFileId: String?,
    gridState: LazyGridState,
    state: FilesUiState,
    selectionMode: Boolean,
    selectedFileIds: Set<String>,
    selectedFolderIds: Set<String>,
    onShowContextMenu: () -> Unit,
    files: LazyPagingItems<DriveFile>,
    padding: PaddingValues,
    onOpenFolder: (String) -> Unit,
    onSaveScrollPosition: () -> Unit,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onRequestTrash: () -> Unit,
    onCreateFolder: () -> Unit,
    onCreateTab: () -> Unit,
    onBack: (() -> Unit)?,
    viewModel: FilesViewModel
) {
    val columns = if (state.viewMode == ViewMode.GRID) state.gridSize else 1
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    val keyboard = rememberKeyboardCollection(gridState, columns)
    val itemCount = state.folders.size + files.itemCount
    val toggleAt: (Int) -> Unit = { index ->
        if (index < state.folders.size) {
            viewModel.toggleFolderSelection(state.folders[index].id)
        } else {
            files.peek(index - state.folders.size)?.let { viewModel.toggleSelection(it.id) }
        }
    }
    val selectIfNone: (Int) -> Unit = { index -> if (!selectionMode) toggleAt(index) }
    val shortcuts = CollectionShortcuts(
        onToggleSelect = toggleAt,
        onSelectAll = viewModel::selectAll,
        onDelete = { index ->
            selectIfNone(index)
            onRequestTrash()
        },
        onRename = { index ->
            if (index < state.folders.size) {
                viewModel.requestRename(null, state.folders[index].id)
            } else {
                files.peek(index - state.folders.size)?.let { viewModel.requestRename(it.id, null) }
            }
        },
        onCopy = { index ->
            selectIfNone(index)
            viewModel.copyToClipboardSelected()
        },
        onCut = { index ->
            selectIfNone(index)
            viewModel.cutSelected()
        },
        onPaste = viewModel::paste,
        onNewFolder = onCreateFolder,
        onNewTab = onCreateTab,
        onBack = onBack,
        onClear = if (selectionMode) viewModel::clearSelection else onBack
    )
    val dragSelect = rememberDragSelect(
        gridState = gridState,
        onStart = viewModel::startRangeSelection,
        isSelected = { index ->
            if (index < state.folders.size) {
                state.folders[index].id in selectedFolderIds
            } else {
                files.peek(index - state.folders.size)?.id?.let(selectedFileIds::contains) == true
            }
        },
        onRange = { range, shouldSelect ->
            val folderIds = mutableListOf<String>()
            val fileIds = mutableListOf<String>()
            for (index in range) {
                if (index < state.folders.size) {
                    folderIds += state.folders[index].id
                } else {
                    val fileIndex = index - state.folders.size
                    if (fileIndex < files.itemCount) {
                        files.peek(fileIndex)?.let { fileIds += it.id }
                    }
                }
            }
            viewModel.extendRangeSelection(fileIds, folderIds, shouldSelect)
        },
        onEnd = viewModel::endRangeSelection,
        // File-manager mouse drags should extend the current selection, not invert it
        // when the gesture starts over an already-selected item. Resolve gaps and the
        // padded viewport edge so auto-scroll continues extending the range.
        // The starting row determines the gesture: selected anchor = deselect range;
        // unselected anchor = select range. Do not force every mouse drag to be additive.
        mouseDragAddsToSelection = false,
        resolveNearestVisibleItem = true
        // Multi-touch selection stays OFF here (the helper's default, same as the
        // picker and every other surface): with it on, any second finger touching
        // the list during a hold or drag silently added that row to the selection
        // outside the drag range, and the addition stuck for the rest of the
        // gesture. Selection here changes only by tapping a row or by the
        // contiguous drag range.
    )
    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = Modifier
            .fillMaxSize()
            .padding(end = 10.dp)
            .keyboardCollection(
                keyboard,
                itemCount,
                shortcuts,
                label = stringResource(Res.string.nav_files)
            )
            .pinchZoom(onZoomIn = viewModel::zoomIn, onZoomOut = viewModel::zoomOut)
            .then(dragSelect),
        // vc208 F2: floating-layer clearance. Elements float over this
        // list — the bottom nav pill (88 dp footprint, also carried in the
        // passed [padding] via LocalBottomBarInset), the + FAB parked above
        // it, the scroll edge pill at the side, the transfer strip (top
        // edge 146 dp above the window bottom) and, tallest, the transfer
        // bubble at its default dock (top edge 252 dp: 100 lift + 88 FAB
        // zone + 64 bubble). vc238 slice E: the named clearance below is
        // the bubble dock clearance, so the last row can always scroll
        // fully clear of every floating element.
        contentPadding = padding.add(
            horizontal = 12.dp,
            // vc209 ITEM 9: the scroll edge pill (DesktopScrollEdgeControls
            // at the call site below) is anchored TopEnd over this list —
            // vc208's F2 cleared the BOTTOM floating stack but missed this
            // top one, so the first row rested under the pill and the pill
            // sat on its filename text (Pranto's vc208 screenshot). The
            // named top clearance below is measured from the pill's own
            // footprint in code; see FILES_SCROLL_PILL_TOP_CLEARANCE.
            top = FILES_SCROLL_PILL_TOP_CLEARANCE,
            bottom = maxOf(
                FILES_FLOATING_LAYER_CLEARANCE,
                transferBubbleDockClearanceNow()
            )
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            count = state.folders.size,
            key = { "folder-${state.folders[it].id}" },
            contentType = { "folder" },
            span = {
                if (state.viewMode == ViewMode.GRID) GridItemSpan(1)
                else GridItemSpan(maxLineSpan)
            }
        ) { index ->
            val folder = state.folders[index]
            val folderSelected = folder.id in selectedFolderIds
            if (state.viewMode == ViewMode.GRID) {
                FolderGridItem(
                    folder = folder,
                    number = index + 1,
                    selected = folderSelected,
                    selectionMode = selectionMode,
                    prominentSelectionCheckbox = true,
                    onClick = {
                        if (selectionMode) viewModel.toggleFolderSelection(folder.id)
                        else onOpenFolder(folder.id)
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleFolderSelection(folder.id) },
                    onToggleSelection = { viewModel.toggleFolderSelection(folder.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .ctrlClickSelect { viewModel.toggleFolderSelection(folder.id) }
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                        .fileTabDragSource { viewModel.dragPayloadForFolder(folder.id) }
                        .onDesktopContextClick {
                            viewModel.selectFolderForContext(folder.id)
                            onShowContextMenu()
                        }
                )
            } else {
                FolderRow(
                    folder = folder,
                    number = index + 1,
                    selected = folderSelected,
                    selectionMode = selectionMode,
                    prominentSelectionCheckbox = true,
                    onClick = {
                        if (selectionMode) viewModel.toggleFolderSelection(folder.id)
                        else onOpenFolder(folder.id)
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleFolderSelection(folder.id) },
                    onToggleSelection = { viewModel.toggleFolderSelection(folder.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .ctrlClickSelect { viewModel.toggleFolderSelection(folder.id) }
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                        .fileTabDragSource { viewModel.dragPayloadForFolder(folder.id) }
                        .onDesktopContextClick {
                            viewModel.selectFolderForContext(folder.id)
                            onShowContextMenu()
                        }
                )
            }
        }

        items(
            count = files.itemCount,
            key = files.itemKey { "file-${it.id}" },
            contentType = { "file" }
        ) { index ->
            val file = files[index] ?: return@items
            val selected = file.id in selectedFileIds
            val highlighted = file.id == highlightedFileId
            if (state.viewMode == ViewMode.GRID) {
                FileGridItem(
                    file = file,
                    number = state.folders.size + index + 1,
                    location = if (state.kindFilter != null && state.includeSubfolders) {
                        state.folderPaths[file.folderId]
                    } else {
                        null
                    },
                    selected = selected,
                    selectionMode = selectionMode,
                    prominentSelectionCheckbox = true,
                    onToggleSelection = { viewModel.toggleSelection(file.id) },
                    onClick = {
                        if (selectionMode) {
                            viewModel.toggleSelection(file.id)
                        } else {
                            onSaveScrollPosition()
                            onOpenFile(
                                file.id,
                                PreviewSequence(
                                    folderId = state.folderId,
                                    filterByFolder = true,
                                    sortField = state.sortField,
                                    sortDirection = state.sortDirection,
                                    kind = state.kindFilter,
                                    folderSubtree = state.kindFilter != null &&
                                        state.includeSubfolders
                                )
                            )
                        }
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, state.folders.size + index)
                        .ctrlClickSelect { viewModel.toggleSelection(file.id) }
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                        .focusHighlight(highlighted)
                        .fileTabDragSource { viewModel.dragPayloadForFile(file.id) }
                        .onDesktopContextClick {
                            viewModel.selectFileForContext(file.id)
                            onShowContextMenu()
                        }
                )
            } else if (state.viewMode == ViewMode.LIST) {
                FileListItem(
                    file = file,
                    number = state.folders.size + index + 1,
                    location = if (state.kindFilter != null && state.includeSubfolders) {
                        state.folderPaths[file.folderId]
                    } else {
                        null
                    },
                    selected = selected,
                    prominentSelectionCheckbox = true,
                    selectionMode = selectionMode,
                    // vc189 Note 40: no prominent variant — Files LIST is the
                    // compact density (FileRowSpecs.List); DETAILS below is
                    // the spacious one.
                    onToggleSelection = { viewModel.toggleSelection(file.id) },
                    onClick = {
                        if (selectionMode) {
                            viewModel.toggleSelection(file.id)
                        } else {
                            onSaveScrollPosition()
                            onOpenFile(
                                file.id,
                                PreviewSequence(
                                    folderId = state.folderId,
                                    filterByFolder = true,
                                    sortField = state.sortField,
                                    sortDirection = state.sortDirection,
                                    kind = state.kindFilter,
                                    folderSubtree = state.kindFilter != null &&
                                        state.includeSubfolders
                                )
                            )
                        }
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, state.folders.size + index)
                        .ctrlClickSelect { viewModel.toggleSelection(file.id) }
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                        .focusHighlight(highlighted)
                        .fileTabDragSource { viewModel.dragPayloadForFile(file.id) }
                        .onDesktopContextClick {
                            viewModel.selectFileForContext(file.id)
                            onShowContextMenu()
                        }
                )
            } else {
                FileDetailsItem(
                    file = file,
                    number = state.folders.size + index + 1,
                    locationPath = if (state.kindFilter != null &&
                        state.includeSubfolders
                    ) {
                        state.folderPaths[file.folderId]
                    } else {
                        null
                    },
                    selected = selected,
                    prominentSelectionCheckbox = true,
                    selectionMode = selectionMode,
                    onToggleSelection = { viewModel.toggleSelection(file.id) },
                    onClick = {
                        if (selectionMode) {
                            viewModel.toggleSelection(file.id)
                        } else {
                            onSaveScrollPosition()
                            onOpenFile(
                                file.id,
                                PreviewSequence(
                                    folderId = state.folderId,
                                    filterByFolder = true,
                                    sortField = state.sortField,
                                    sortDirection = state.sortDirection,
                                    kind = state.kindFilter,
                                    folderSubtree = state.kindFilter != null &&
                                        state.includeSubfolders
                                )
                            )
                        }
                    },
                    onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, state.folders.size + index)
                        .ctrlClickSelect { viewModel.toggleSelection(file.id) }
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                        .focusHighlight(highlighted)
                        .fileTabDragSource { viewModel.dragPayloadForFile(file.id) }
                        .onDesktopContextClick {
                            viewModel.selectFileForContext(file.id)
                            onShowContextMenu()
                        }
                )
            }
        }
        // vc240: paging append tells loading at the list end.
        if (pagingAppendShowsLoading(
                appendLoading = files.loadState.append is LoadState.Loading,
                itemCount = files.itemCount
            )
        ) {
            item(
                key = "paging-append-loading",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                PagingAppendLoading()
            }
        }
        }
        DesktopScrollEdgeControls(
            state = gridState,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp),
            totalItemCount = { state.folders.size + files.itemCount },
            endOfPaginationReached = { files.loadState.append.endOfPaginationReached }
        )
        DesktopVerticalScrollbar(
            state = gridState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
        )
    }
}

@Composable
fun FolderPickerHost(
    title: String,
    confirmLabel: String,
    loadChildren: suspend (String?) -> List<DriveFolder>,
    createFolder: suspend (String?, String) -> DriveFolder?,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
    excludedFolderIds: Set<String> = emptySet(),
    // vc277 (Notes 82/2): this picker's memory name — Move, Copy and
    // share-destination each reopen where he last left them.
    memoryKey: String = "folderPicker"
) {
    val childrenCache = remember { mutableStateMapOf<String, List<DriveFolder>>() }
    val namesCache = remember { mutableStateMapOf<String, String>() }
    var requestedLevel by remember { mutableStateOf<String?>(ROOT_KEY) }
    var reloadToken by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val settingsRepository = koinInject<SettingsRepository>()
    val memorySurface = "folderPicker.$memoryKey"

    // vc277: read the remembered folder chain + scroll once, validate
    // the chain level by level (a deleted/moved/excluded folder
    // truncates to its parent, never a blank picker) — it opens in the
    // remembered place, not root.
    // vc277 guardian fix: the dialog itself shows immediately in a
    // loading state (below) while this validation runs; it never sits
    // invisible behind a tap that looks dead. A chain read that hangs
    // or throws falls back to the root after a timeout instead of
    // never opening, and that fallback does not overwrite the
    // remembered place (suppressed save until he navigates himself).
    var initialPlace by remember {
        mutableStateOf<Pair<List<String>, Pair<Int, Int>>?>(null)
    }
    var placeIsFallback by remember { mutableStateOf(false) }
    LaunchedEffect(memorySurface) {
        val validated = withTimeoutOrNull(FOLDER_PICKER_OPEN_TIMEOUT_MS) {
            try {
                val raw = settingsRepository.preferences.first().browsingState
                val rememberedChain = SortMemory.place(raw, memorySurface)
                    ?.split(PATH_SEPARATOR)
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                val validChain = mutableListOf<String>()
                var parentId: String? = null
                for (folderId in rememberedChain) {
                    if (folderId in excludedFolderIds) break
                    val siblings = loadChildren(parentId)
                    childrenCache[parentId ?: ROOT_KEY] = siblings
                    siblings.forEach { namesCache[it.id] = it.name }
                    if (siblings.none { it.id == folderId }) break
                    validChain += folderId
                    parentId = folderId
                }
                // Pre-load the landing folder so its rows paint with the dialog.
                val landing = loadChildren(parentId)
                childrenCache[parentId ?: ROOT_KEY] = landing
                landing.forEach { namesCache[it.id] = it.name }
                val scroll = if (validChain == rememberedChain) {
                    SortMemory.scroll(raw, memorySurface) ?: (0 to 0)
                } else {
                    0 to 0
                }
                validChain to scroll
            } catch (e: TimeoutCancellationException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        if (validated != null) {
            initialPlace = validated
        } else {
            placeIsFallback = true
            initialPlace = emptyList<String>() to (0 to 0)
        }
    }

    LaunchedEffect(requestedLevel, reloadToken) {
        val level = requestedLevel ?: return@LaunchedEffect
        if (childrenCache.containsKey(level) && reloadToken == 0) return@LaunchedEffect
        val parentId = level.takeIf { it != ROOT_KEY }
        val folders = loadChildren(parentId)
        childrenCache[level] = folders
        folders.forEach { folder ->
            namesCache[folder.id] = folder.name
        }
    }

    var saveJob by remember { mutableStateOf<Job?>(null) }
    val place = initialPlace
    if (place == null) {
        FolderPickerLoadingDialog(title = title, onDismiss = onDismiss)
        return
    }
    FolderPickerDialog(
        title = title,
        confirmLabel = confirmLabel,
        childrenOf = { parentId ->
            val key = parentId ?: ROOT_KEY
            childrenCache[key] ?: run {
                requestedLevel = key
                emptyList()
            }
        },
        nameOf = { namesCache[it].orEmpty() },
        excludedFolderIds = excludedFolderIds,
        onCreateFolder = { parentId, name ->
            val created = createFolder(parentId, name)
            if (created != null) {
                namesCache[created.id] = created.name
                childrenCache[created.id] = emptyList()
                childrenCache.remove(parentId ?: ROOT_KEY)
            }
            created
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        initialPath = place.first,
        initialScroll = place.second,
        onPlaceChange = { path, index, offset ->
            // Timeout/error fallback landed at root: do not erase the
            // remembered place just for opening slowly. Once he
            // navigates into a folder himself, saving resumes.
            if (placeIsFallback) {
                if (path.isEmpty()) return@FolderPickerDialog
                placeIsFallback = false
            }
            saveJob?.cancel()
            saveJob = scope.launch {
                delay(400)
                settingsRepository.update { prefs ->
                    var raw = SortMemory.putPlace(
                        prefs.browsingState,
                        memorySurface,
                        path.joinToString(PATH_SEPARATOR).ifEmpty { null }
                    )
                    raw = SortMemory.putScroll(raw, memorySurface, index, offset)
                    prefs.copy(browsingState = raw)
                }
            }
        }
    )
}

private const val PATH_SEPARATOR = "\u001F"

/** vc277 guardian fix: longest the picker may sit in its loading state
 * before falling back to the root instead of never opening. */
private const val FOLDER_PICKER_OPEN_TIMEOUT_MS = 4_000L

private const val ROOT_KEY = "__root__"

private const val FAB_SCROLL_THRESHOLD = 6f

/**
 * vc208 F2: bottom content padding added under the Files list so its last
 * row scrolls clear of the whole floating stack. vc238 slice E: the
 * tallest member is now the transfer bubble at its default dock — its top
 * floats 252 dp above the window bottom; the padding passed in already
 * carries the 88 dp nav-pill inset, so 168 dp here (the bubble dock
 * clearance, TransferBubbleDockClearance) clears bubble, strip, FAB and
 * pill alike. The old 160 dp stopped 4 dp short of the bubble's top edge.
 */
private val FILES_FLOATING_LAYER_CLEARANCE = 168.dp

/**
 * vc209 ITEM 9: top content padding for the Files list so its first row
 * rests fully clear of the scroll edge pill. The pill
 * (DesktopScrollEdgeControls) is anchored Alignment.TopEnd over the list
 * with padding(top = 8.dp, end = 14.dp); its footprint, measured from
 * ScrollEdgeControlRow's code, is two default Material 3 IconButtons side
 * by side at Arrangement.spacedBy(0.dp) — 48 dp tall (96 dp wide). Its
 * bottom edge therefore floats 8 + 48 = 56 dp below the list's top edge;
 * 64 dp clears it with the same 8 dp of air the pill's own top offset
 * uses. (The pill is NOT bottom-anchored, so F2's bottom clearance could
 * never cover it — this is the top-extreme twin of that fix: like bottom
 * content padding, top content padding guarantees clearance at the
 * list's resting top position.) The pill itself is not moved or resized.
 */
private val FILES_SCROLL_PILL_TOP_CLEARANCE = 64.dp


/** Draws over the item, since both item shapes paint their own background. */
@Composable
private fun Modifier.focusHighlight(active: Boolean): Modifier {
    val alpha by animateFloatAsState(
        targetValue = if (active) FOCUS_TINT_ALPHA else 0f,
        label = "focusHighlight"
    )
    val tint = MaterialTheme.colorScheme.secondary
    return drawWithContent {
        drawContent()
        if (alpha <= 0f) return@drawWithContent
        val corners = CornerRadius(FOCUS_TINT_RADIUS.toPx())
        drawRoundRect(color = tint, alpha = alpha * FOCUS_FILL_SCALE, cornerRadius = corners)
        // A tint alone disappears against a bright thumbnail, so the outline
        // carries the signal and the fill only softens it.
        drawRoundRect(
            color = tint,
            alpha = alpha,
            cornerRadius = corners,
            style = Stroke(width = FOCUS_OUTLINE_WIDTH.toPx())
        )
    }
}

private const val FOCUS_PAGE_LIMIT = 10
private const val FOCUS_PAGE_WAIT_MS = 5_000L
private const val FOCUS_HIGHLIGHT_MS = 1_800L
private const val FOCUS_TINT_ALPHA = 0.9f
private const val FOCUS_FILL_SCALE = 0.25f
private val FOCUS_OUTLINE_WIDTH = 3.dp
private val FOCUS_TINT_RADIUS = 18.dp

