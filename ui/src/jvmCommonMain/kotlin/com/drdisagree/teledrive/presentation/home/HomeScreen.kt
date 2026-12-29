package com.drdisagree.teledrive.presentation.home

import com.drdisagree.teledrive.presentation.components.DesktopHorizontalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.drdisagree.teledrive.presentation.navigation.IslandClearanceState
import com.drdisagree.teledrive.presentation.navigation.ReportIslandHeaderClearance
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.telegram.TelegramConnectionState
import com.drdisagree.teledrive.domain.model.BackupHold
import com.drdisagree.teledrive.domain.model.BackupSessionStatus
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.StorageSlice
import com.drdisagree.teledrive.presentation.collection.CollectionType
import com.drdisagree.teledrive.presentation.common.AgeBucket
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.ConnectionDot
import com.drdisagree.teledrive.presentation.components.ConnectionIndicator
import com.drdisagree.teledrive.presentation.components.DriveAvatarSwitcher
import com.drdisagree.teledrive.presentation.components.FileThumbnail
import com.drdisagree.teledrive.presentation.components.GroupedList
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.rememberLoadTimedOut
import com.drdisagree.teledrive.presentation.components.PermissionWarningCard
import com.drdisagree.teledrive.presentation.components.chartColor
import com.drdisagree.teledrive.presentation.components.iconFor
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.label
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.gallery.GalleryTab
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.platform.LocalPermissionRequester
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.app_backed_up
import com.drdisagree.teledrive.resources.app_name
import com.drdisagree.teledrive.resources.app_search_drive
import com.drdisagree.teledrive.resources.backup_age_days
import com.drdisagree.teledrive.resources.backup_age_hours
import com.drdisagree.teledrive.resources.backup_age_minutes
import com.drdisagree.teledrive.resources.collection_offline_on_device
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_pause
import com.drdisagree.teledrive.resources.common_resume
import com.drdisagree.teledrive.resources.file_count
import com.drdisagree.teledrive.resources.home_active_transfers
import com.drdisagree.teledrive.resources.home_back_up_pending
import com.drdisagree.teledrive.resources.home_backing_up
import com.drdisagree.teledrive.resources.home_backup_all_in_telegram
import com.drdisagree.teledrive.resources.home_backup_at
import com.drdisagree.teledrive.resources.home_backup_auto_off
import com.drdisagree.teledrive.resources.home_backup_just_now
import com.drdisagree.teledrive.resources.home_backup_never
import com.drdisagree.teledrive.resources.home_backup_nothing_to_back_up
import com.drdisagree.teledrive.resources.home_backup_paused
import com.drdisagree.teledrive.resources.home_backup_waiting_charger
import com.drdisagree.teledrive.resources.home_backup_waiting_wifi
import com.drdisagree.teledrive.resources.home_cancel_backup_action
import com.drdisagree.teledrive.resources.home_cancel_backup_title
import com.drdisagree.teledrive.resources.home_category_downloads
import com.drdisagree.teledrive.resources.home_choose_folders
import com.drdisagree.teledrive.resources.home_deleted_files_kept_removal
import com.drdisagree.teledrive.resources.home_failed_count
import com.drdisagree.teledrive.resources.home_lock_app
import com.drdisagree.teledrive.resources.home_not_backed_up_count
import com.drdisagree.teledrive.resources.home_open_drives
import com.drdisagree.teledrive.resources.home_queued_uploads_discarded_files
import com.drdisagree.teledrive.resources.home_saving_changes
import com.drdisagree.teledrive.resources.home_saving_changes_left
import com.drdisagree.teledrive.resources.home_saving_folder_changes
import com.drdisagree.teledrive.resources.home_scan_now
import com.drdisagree.teledrive.resources.home_scanning
import com.drdisagree.teledrive.resources.home_section_favorites
import com.drdisagree.teledrive.resources.home_section_recent
import com.drdisagree.teledrive.resources.recent_subtitle
import com.drdisagree.teledrive.resources.recent_title
import com.drdisagree.teledrive.resources.home_section_storage
import com.drdisagree.teledrive.resources.home_session_progress
import com.drdisagree.teledrive.resources.home_status_connected
import com.drdisagree.teledrive.resources.home_status_connecting
import com.drdisagree.teledrive.resources.home_status_offline
import com.drdisagree.teledrive.resources.home_status_rebuilding
import com.drdisagree.teledrive.resources.home_status_syncing
import com.drdisagree.teledrive.resources.home_storage_explainer
import com.drdisagree.teledrive.resources.home_storage_other_detail
import com.drdisagree.teledrive.resources.home_storage_percent
import com.drdisagree.teledrive.resources.home_storage_percent_min
import com.drdisagree.teledrive.resources.home_storage_share
import com.drdisagree.teledrive.resources.home_storage_title
import com.drdisagree.teledrive.resources.home_storage_total
import com.drdisagree.teledrive.resources.home_retry_failed
import com.drdisagree.teledrive.resources.home_saving_changes_failed
import com.drdisagree.teledrive.resources.home_sync_now
import com.drdisagree.teledrive.resources.home_transfer_history
import com.drdisagree.teledrive.resources.home_transfer_history_subtitle
import com.drdisagree.teledrive.resources.home_waiting_count
import com.drdisagree.teledrive.resources.trash
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay

/**
 * vc277 (Note 82): which homepage category tiles jump into Gallery.
 * Only Photos does. Videos shows a list like Audio/Documents (same
 * section behaviour, sorting and memory) instead of jumping straight
 * to Gallery videos. Pure, pinned by HomeCategoryRouteTest.
 */
internal fun homeCategoryOpensGallery(category: FileCategory): Boolean =
    category == FileCategory.IMAGE

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenCollection: (CollectionType) -> Unit,
    onOpenBackupSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSearchCategory: (FileCategory) -> Unit,
    onOpenGallery: (GalleryTab) -> Unit,
    onOpenRecent: () -> Unit = {},
    viewModel: HomeViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var lastConnectionStatus by remember { mutableStateOf<ConnectionStatus?>(null) }
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val pendingSync by viewModel.pendingSync.collectAsStateWithLifecycle()
    var shownSync by remember { mutableStateOf(pendingSync) }
    if (pendingSync.visible) shownSync = pendingSync
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val lifecycleOwner = LocalLifecycleOwner.current
    val permissionRequester = LocalPermissionRequester.current
    val capabilities = LocalPlatformCapabilities.current

    var confirmCancelBackup by remember { mutableStateOf<String?>(null) }
    confirmCancelBackup?.let { sessionId ->
        ConfirmDialog(
            title = stringResource(Res.string.home_cancel_backup_title),
            message = stringResource(Res.string.home_queued_uploads_discarded_files),
            confirmLabel = stringResource(Res.string.home_cancel_backup_action),
            destructive = true,
            onConfirm = {
                confirmCancelBackup = null
                viewModel.cancelBackup(sessionId)
            },
            onDismiss = { confirmCancelBackup = null }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val homeListState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    // vc276 (Note 47): report the large bar's measured height
    // (below the status bar) so the island anchors below the
    // title expanded, collapsing and collapsed alike.
    val islandDensity = LocalDensity.current
    val statusTopDp = WindowInsets.statusBars.asPaddingValues()
        .calculateTopPadding().value
    var headerHeightDp by remember {
        mutableFloatStateOf(IslandClearanceState.STANDARD_HEADER_DP)
    }
    ReportIslandHeaderClearance(
        (headerHeightDp - statusTopDp).coerceAtLeast(
            IslandClearanceState.STANDARD_HEADER_DP
        )
    )
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { BottomBarSnackbarHost(snackbarHostState) },
        topBar = {
            LargeFlexibleTopAppBar(
                modifier = Modifier.onSizeChanged { size ->
                    headerHeightDp = with(islandDensity) {
                        size.height.toDp().value
                    }
                },
                title = { Text(stringResource(Res.string.app_name)) },
                subtitle = {
                    val status = rememberConnectionStatus(
                        offline = state.offline,
                        connection = state.connection,
                        known = !state.loading
                    )
                    AnimatedVisibility(
                        visible = status != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        val shown = status ?: lastConnectionStatus
                        if (shown != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ConnectionDot(status = shown.indicator)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(shown.labelRes))
                            }
                        }
                    }
                    lastConnectionStatus = status ?: lastConnectionStatus
                },
                actions = {
                    if (state.appLockEnabled) {
                        TooltipIconButton(tooltip = stringResource(Res.string.home_lock_app), onClick = viewModel::lockNow) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = stringResource(Res.string.home_lock_app)
                            )
                        }
                    }
                    state.activeChannel?.let { channel ->
                        val driveCount by viewModel.driveCount.collectAsStateWithLifecycle()
                        TooltipIconButton(
                            tooltip = stringResource(Res.string.home_open_drives),
                            onClick = onOpenChannels,
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            DriveAvatarSwitcher(
                                channel = channel,
                                canCycle = driveCount > 1,
                                onCycle = { direction, onResult ->
                                    viewModel.cycleDrive(direction, onResult)
                                },
                                size = AVATAR_SIZE,
                                contentDescription = stringResource(
                                    Res.string.home_open_drives
                                )
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        if (state.loading) {
            // Retry counter (Backup pattern): spinner returns on
            // retry instead of the timed-out error sticking.
            var loadRetryKey by remember { mutableStateOf(0) }
            if (rememberLoadTimedOut(state.loading, retryKey = loadRetryKey)) {
                ErrorState(
                    message = "Home is taking too long to open. " +
                        "Your files are safe — try again.",
                    modifier = Modifier.padding(padding),
                    onRetry = {
                        loadRetryKey++
                        viewModel.retryLoad()
                    }
                )
            } else {
                LoadingState(modifier = Modifier.padding(padding))
            }
            return@Scaffold
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
            state = homeListState,
            modifier = Modifier.fillMaxSize().padding(end = 10.dp),
            contentPadding = padding.add(
                horizontal = 16.dp,
                top = 8.dp,
                // vc208 F2: floating-layer clearance (64 + 88 = 152
                // cleared the transfer strip's top edge at 146 dp).
                // vc238 slice E: the bubble's default dock is taller —
                // its top floats 252 dp above the window bottom (100 lift
                // + 88 FAB zone + 64 bubble) — so reserve the bubble dock
                // clearance above the inset (168 + 88 = 256), keeping the
                // old 64 dp floor in the rail form.
                bottom = maxOf(
                    64.dp,
                    transferBubbleDockClearanceNow()
                ) + LocalBottomBarInset.current
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.missingPermissions.isNotEmpty()) {
                item(key = "permissions") {
                    Column(Modifier.animateItem()) {
                        PermissionWarningCard(
                            missing = state.missingPermissions,
                            onGrant = {
                                permissionRequester.request(state.missingPermissions) {
                                    viewModel.refreshPermissions()
                                }
                            }
                        )
                    }
                }
            }
            item(key = "search") {
                Column(Modifier.animateItem()) {
                    SearchEntryPill(onClick = onOpenSearch)
                }
            }
            item(key = "categories") {
                Column(Modifier.animateItem()) {
                    CategoryTiles(
                        counts = remember(state.storage) {
                            state.storage.associate { it.category to it.fileCount }
                        },
                        offlineBytes = state.offlineBytes,
                        // vc189 Note 12: the Downloads tile is the Transfers
                        // files section now, not the offline-files collection.
                        onOpenDownloads = onOpenTransfers,
                        onOpenCategory = { category ->
                            if (homeCategoryOpensGallery(category)) {
                                // vc190 Note 2: Photos opens Gallery on
                                // its own tab.
                                onOpenGallery(GalleryTab.PHOTOS)
                            } else {
                                // vc277 Note 82: Videos (like Documents/
                                // Audio/Archives) opens its list section
                                // with that category's filter pre-applied,
                                // same sorting/memory as Audio — no jump
                                // straight into Gallery.
                                onOpenSearchCategory(category)
                            }
                        }
                    )
                }
            }
            if (pendingSync.visible) {
                item(key = "pending-sync") {
                    Column(Modifier.animateItem()) {
                        PendingSyncCard(
                            pending = shownSync,
                            onSyncNow = viewModel::syncNow,
                            onRetryFailed = viewModel::retryFailedSync
                        )
                    }
                }
            }
            if (capabilities.supportsAutoBackup) {
                item(key = "backup") {
                    Column(Modifier.animateItem()) {
                        BackupCard(
                            state = state,
                            scanning = scanning,
                            onChooseFolders = onOpenBackupSettings,
                            onScanNow = viewModel::scanNow,
                            onBackUpPending = viewModel::backUpPending,
                            onPause = viewModel::pauseBackup,
                            onResume = viewModel::resumeBackup,
                            onCancel = { confirmCancelBackup = it }
                        )
                    }
                }
            }
            if (state.favoriteFolders.isNotEmpty()) {
                item(key = "favorites") {
                    Column(Modifier.animateItem()) {
                        SectionHeader(stringResource(Res.string.home_section_favorites))
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.favoriteFolders.take(5).forEachIndexed { folderIndex, folder ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable(role = Role.Button) { onOpenFolder(folder.id) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.size(44.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        NumberPillOverlay(
                                            number = folderIndex + 1,
                                            kindLabel = "Folder",
                                            tileDp = 44f,
                                            realThumbnail = true,
                                            placeholderNumberOnly = false
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        folder.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (state.showRecentSection && state.recentFiles.isNotEmpty()) {
                item(key = "recent") {
                    Column(Modifier.animateItem()) {
                        SectionHeader(stringResource(Res.string.home_section_recent))
                        Spacer(Modifier.height(8.dp))
                        val recentState = rememberLazyListState()
                        val recentKeyboard = rememberKeyboardCollection(recentState, horizontal = true)
                        Box(modifier = Modifier.fillMaxWidth()) {
                                                    LazyRow(
                            state = recentState,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).keyboardCollection(
                                recentKeyboard,
                                state.recentFiles.size
                            )
                        ) {
                            itemsIndexed(state.recentFiles, key = { _, it -> it.id }) { index, file ->
                                Column(
                                    modifier = Modifier
                                        .keyboardCollectionItem(recentKeyboard, index)
                                        .width(112.dp)
                                        .clip(MaterialTheme.shapes.large)
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .combinedClickable(
                                            role = Role.Button,
                                            // vc245: long-press must not open
                                            // the file; it goes to the Recent
                                            // list where selection works.
                                            onLongClick = { onOpenRecent() }
                                        ) {
                                            onOpenFile(
                                                file.id,
                                                // vc238 item 6: the queue is
                                                // exactly the strip he sees,
                                                // never the whole library.
                                                PreviewSequence(
                                                    orderedFileIds = state.recentFiles.map { it.id }
                                                )
                                            )
                                        }
                                        .padding(6.dp)
                                ) {
                                    FileThumbnail(
                                        file = file,
                                        number = index + 1,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(100.dp)
                                            .clip(MaterialTheme.shapes.medium)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                        }
                            DesktopHorizontalScrollbar(
                                state = recentState,
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(8.dp)
                            )
                        }
                    }
                }
            }
            if (state.storage.isNotEmpty()) {
                item(key = "storage") {
                    Column(Modifier.animateItem()) {
                        SectionHeader(stringResource(Res.string.home_section_storage))
                        Spacer(Modifier.height(8.dp))
                        StorageCard(slices = state.storage)
                    }
                }
            }
            item(key = "collections") {
                Column(Modifier.animateItem()) {
                    CollectionLinks(
                        showArchived = state.showArchivedSection,
                        showHidden = state.showHiddenSection,
                        offlineBytes = state.offlineBytes,
                        onOpenCollection = onOpenCollection,
                        onOpenTrash = onOpenTrash,
                        onOpenRecent = onOpenRecent
                    )
                }
            }
            item(key = "transfers") {
                Column(Modifier.animateItem()) {
                    TransfersSection(
                        activeTransferCount = state.activeTransferCount,
                        onOpenTransfers = onOpenTransfers
                    )
                }
            }
        }
            DesktopScrollEdgeControls(
                state = homeListState,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
            )
            DesktopVerticalScrollbar(
                state = homeListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }
    }
}

/** Contained pill that opens the existing Search route; it is an entry, not a text field. */
@Composable
private fun SearchEntryPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = space.lg, vertical = space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(space.sm))
        Text(
            text = stringResource(Res.string.app_search_drive),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Demo-2 category tiles, in the demo's order. Counts come only from the existing
 * storage state already on this screen (per-category file counts); a category with
 * no slice in that state shows no count rather than an invented number. Downloads
 * has no [FileCategory]: vc189 Note 12 makes it the Transfers files section, so
 * it opens Transfers and shows the existing offline byte total as its detail.
 */
@Composable
private fun CategoryTiles(
    counts: Map<FileCategory, Int>,
    offlineBytes: Long,
    onOpenDownloads: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit
) {
    val categories = listOf(
        FileCategory.DOCUMENT,
        FileCategory.IMAGE,
        FileCategory.VIDEO,
        FileCategory.AUDIO,
        FileCategory.ARCHIVE
    )
    Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
            CategoryTile(
                icon = Icons.Filled.Download,
                tint = FileCategory.OTHER.chartColor(),
                label = stringResource(Res.string.home_category_downloads),
                detail = if (offlineBytes > 0) Formatters.bytes(offlineBytes) else null,
                onClick = onOpenDownloads,
                modifier = Modifier.weight(1f)
            )
            CategoryTile(
                category = categories[0],
                count = counts[categories[0]],
                onClick = { onOpenCategory(categories[0]) },
                modifier = Modifier.weight(1f)
            )
            CategoryTile(
                category = categories[1],
                count = counts[categories[1]],
                onClick = { onOpenCategory(categories[1]) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
            categories.drop(2).forEach { category ->
                CategoryTile(
                    category = category,
                    count = counts[category],
                    onClick = { onOpenCategory(category) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CategoryTile(
    category: FileCategory,
    count: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    CategoryTile(
        icon = iconFor(category),
        tint = category.chartColor(),
        label = category.label(),
        detail = count?.let {
            pluralStringResource(Res.plurals.file_count, it, it)
        },
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
private fun CategoryTile(
    icon: ImageVector,
    tint: Color,
    label: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(space.md)
    ) {
        // vc208 F1: fixed-geometry slots, so every card in a row lines up
        // optically. Before this, the icon sat in its own glyph box (each
        // glyph's ink sits at a different height/weight in the same 24 dp),
        // and the detail line existed only when a count did — Downloads has
        // no count, Documents shows "58 files" — so labels shifted up/down
        // from card to card and the grid read as crooked even though the
        // card boxes themselves were straight. The icon now centres in the
        // same fixed slot on every card, and the detail slot is ALWAYS
        // composed (empty text when there is no count), so icon, label and
        // detail baselines are identical across the row.
        Box(
            modifier = Modifier.size(CATEGORY_ICON_SLOT),
            contentAlignment = Alignment.CenterStart
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(CATEGORY_ICON_SIZE)
            )
        }
        Spacer(Modifier.height(space.sm))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = detail.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = CATEGORY_DETAIL_SLOT_MIN_HEIGHT)
        )
    }
}

/**
 * The transfers summary at the bottom of Home (Demo-2 order). Fed only by the
 * existing active-transfer count: above zero it reports that count, at zero it
 * shows the settled uploads/downloads line. Either way it opens Transfers.
 */
@Composable
private fun TransfersSection(activeTransferCount: Int, onOpenTransfers: () -> Unit) {
    GroupedList(horizontalPadding = 0.dp) {
        add {
            CollectionRow(
                icon = Icons.Filled.SwapVert,
                title = stringResource(Res.string.home_transfer_history),
                subtitle = if (activeTransferCount > 0) {
                    pluralStringResource(Res.plurals.home_active_transfers, activeTransferCount, activeTransferCount)
                } else {
                    stringResource(Res.string.home_transfer_history_subtitle)
                },
                onClick = onOpenTransfers
            )
        }
    }
}

@Composable
private fun CollectionLinks(
    showArchived: Boolean,
    showHidden: Boolean,
    offlineBytes: Long,
    onOpenCollection: (CollectionType) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenRecent: () -> Unit = {}
) {
    GroupedList(horizontalPadding = 0.dp) {
        // vc235 item 23: Recent sits with the other collections.
        add {
            CollectionRow(
                icon = Icons.Filled.History,
                title = stringResource(Res.string.recent_title),
                subtitle = stringResource(Res.string.recent_subtitle),
                onClick = onOpenRecent
            )
        }
        CollectionType.entries.forEach { collection ->
            val visible = when (collection) {
                CollectionType.ARCHIVED -> showArchived
                CollectionType.HIDDEN -> showHidden
                else -> true
            }
            add(visible = visible) {
                CollectionRow(
                    icon = collection.icon,
                    title = stringResource(collection.titleRes),
                    subtitle = if (
                        collection == CollectionType.AVAILABLE_OFFLINE && offlineBytes > 0
                    ) {
                        stringResource(
                            Res.string.collection_offline_on_device,
                            Formatters.bytes(offlineBytes)
                        )
                    } else {
                        stringResource(collection.subtitleRes)
                    },
                    onClick = { onOpenCollection(collection) }
                )
            }
        }
        add {
            CollectionRow(
                icon = Icons.Filled.Delete,
                title = stringResource(Res.string.trash),
                subtitle = stringResource(Res.string.home_deleted_files_kept_removal),
                onClick = onOpenTrash
            )
        }
    }
}

@Composable
private fun PendingSyncCard(
    pending: PendingSync,
    onSyncNow: () -> Unit,
    onRetryFailed: () -> Unit = {}
) {
    GroupedList(horizontalPadding = 0.dp) {
        add {
            // vc191 S1: the two rows must live in a Column. GroupedList puts
            // each add{} block inside a Surface, whose children stack on top
            // of each other — the failed-count row was drawn OVER the title
            // row. Layout only; no size or spacing values changed.
            Column(modifier = Modifier.fillMaxWidth()) {
            // vc199: the "Saving changes" header row renders only while
            // something is still awaiting automatic publishing. When the
            // only remainder is failed/parked files, the card is just the
            // attention row below — sync has honestly finished, and the
            // parked files wait visibly instead of the card claiming
            // forever that changes are still being saved.
            if (pending.files > 0 || pending.folders) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudSync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.home_saving_changes),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = if (pending.files > 0) {
                            pluralStringResource(
                                Res.plurals.home_saving_changes_left,
                                pending.files,
                                pending.files
                            )
                        } else {
                            stringResource(Res.string.home_saving_folder_changes)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onSyncNow, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.home_sync_now))
                }
            }
            }
            // vc189 Note 1: dead-lettered rows get a distinct line + manual
            // retry in this same card — never hidden, never a new screen.
            if (pending.failedFiles > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            Res.string.home_saving_changes_failed,
                            pending.failedFiles
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetryFailed, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.home_retry_failed))
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun CollectionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackupCard(
    state: HomeUiState,
    scanning: Boolean,
    onChooseFolders: () -> Unit,
    onScanNow: () -> Unit,
    onBackUpPending: () -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        val statusIcon = when {
            state.rebuilding -> Icons.Filled.CloudSync
            state.failedCount > 0 -> Icons.Outlined.ErrorOutline
            state.activeBackup?.status == BackupSessionStatus.PAUSED -> Icons.Filled.CloudSync
            state.pendingCount > 0 -> Icons.Filled.CloudUpload
            state.offline -> Icons.Filled.CloudOff
            else -> Icons.Filled.CloudDone
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.secondaryContainer
                        )
                    )
                )
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
                        )
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = when {
                            state.activeBackup?.status == BackupSessionStatus.RUNNING ->
                                stringResource(
                                    when (state.backupHold) {
                                        BackupHold.CHARGER -> Res.string.home_backup_waiting_charger
                                        BackupHold.WIFI -> Res.string.home_backup_waiting_wifi
                                        null -> Res.string.home_backing_up
                                    }
                                )

                            state.activeBackup?.status == BackupSessionStatus.PAUSED ->
                                stringResource(Res.string.home_backup_paused)

                            state.rebuilding -> stringResource(Res.string.home_status_rebuilding)
                            state.totalFiles == 0 ->
                                stringResource(Res.string.home_backup_nothing_to_back_up)

                            state.failedCount > 0 ->
                                stringResource(Res.string.home_failed_count, state.failedCount)

                            state.pendingCount > 0 ->
                                stringResource(Res.string.home_waiting_count, state.pendingCount)

                            state.backedUpCount < state.totalFiles -> stringResource(
                                Res.string.home_not_backed_up_count,
                                state.totalFiles - state.backedUpCount
                            )

                            else -> stringResource(Res.string.app_backed_up)
                        },
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = backupFreshnessLabel(
                            autoBackupEnabled = state.autoBackupEnabled,
                            lastBackupAt = state.lastBackupAt,
                            totalFiles = state.totalFiles,
                            backedUpCount = state.backedUpCount
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
            var lastSession by remember { mutableStateOf(state.activeBackup) }
            state.activeBackup?.let { lastSession = it }
            AnimatedVisibility(
                visible = state.activeBackup != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                lastSession?.let { session ->
                    Column {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val sessionButtonColors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                contentColor = MaterialTheme.colorScheme.primaryContainer
                            )
                            if (session.status == BackupSessionStatus.PAUSED) {
                                Button(
                                    onClick = { onResume(session.id) },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = sessionButtonColors
                                ) { Text(stringResource(Res.string.common_resume)) }
                            } else {
                                Button(
                                    onClick = { onPause(session.id) },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = sessionButtonColors
                                ) { Text(stringResource(Res.string.common_pause)) }
                            }
                            OutlinedButton(
                                onClick = { onCancel(session.id) },
                                shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                        .copy(alpha = 0.5f)
                                )
                            ) { Text(stringResource(Res.string.common_cancel)) }
                        }
                        Spacer(Modifier.height(12.dp))
                        LinearWavyProgressIndicator(
                            progress = { session.progress },
                            amplitude = {
                                if (session.status == BackupSessionStatus.RUNNING) 1f else 0f
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                Res.string.home_session_progress,
                                session.completedFiles,
                                session.totalFiles
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        if (session.skippedFiles > 0) {
                            // vc241: scan + enqueue skips, said on the card
                            // itself — a partial backup never looks complete.
                            Text(
                                text = if (session.skippedFiles == 1) {
                                    "1 file skipped"
                                } else {
                                    "${session.skippedFiles} files skipped"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                    .copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = state.rebuilding && state.activeBackup == null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            AnimatedVisibility(
                visible = state.activeBackup == null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    val foldersSelected = state.backupFoldersSelected
                    val pending = state.localOnlyCount
                    Button(
                        onClick = when {
                            pending > 0 -> onBackUpPending
                            foldersSelected -> onScanNow
                            else -> onChooseFolders
                        },
                        shapes = ButtonDefaults.shapes(),
                        enabled = !scanning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            contentColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Text(
                            when {
                                scanning -> stringResource(Res.string.home_scanning)
                                pending > 0 -> pluralStringResource(
                                    Res.plurals.home_back_up_pending,
                                    pending,
                                    pending
                                )

                                foldersSelected -> stringResource(Res.string.home_scan_now)
                                else -> stringResource(Res.string.home_choose_folders)
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Only shown when connectivity needs attention; a recovery shows briefly, then the row goes. */
@Composable
private fun rememberConnectionStatus(
    offline: Boolean,
    connection: TelegramConnectionState,
    known: Boolean
): ConnectionStatus? {
    if (!known) return null
    val settled = !offline && connection == TelegramConnectionState.READY
    var wasSettled by rememberSaveable { mutableStateOf(settled) }
    var showRecovered by remember { mutableStateOf(false) }

    LaunchedEffect(settled) {
        if (settled && !wasSettled) {
            showRecovered = true
            delay(RECOVERED_VISIBLE_MS.milliseconds)
            showRecovered = false
        }
        wasSettled = settled
    }

    return when {
        offline -> ConnectionStatus(
            ConnectionIndicator.OFFLINE,
            Res.string.home_status_offline
        )

        connection == TelegramConnectionState.UPDATING -> ConnectionStatus(
            ConnectionIndicator.WORKING,
            Res.string.home_status_syncing
        )

        connection != TelegramConnectionState.READY -> ConnectionStatus(
            ConnectionIndicator.WORKING,
            Res.string.home_status_connecting
        )

        showRecovered -> ConnectionStatus(
            ConnectionIndicator.CONNECTED,
            Res.string.home_status_connected
        )

        else -> null
    }
}

@Composable
private fun StorageCard(slices: List<StorageSlice>, modifier: Modifier = Modifier) {
    val totalBytes = remember(slices) { slices.sumOf { it.totalBytes } }
    val totalFiles = remember(slices) { slices.sumOf { it.fileCount } }
    if (totalBytes <= 0L) return

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            // Note 10: the old card was a bare number over a coloured bar, and
            // nothing said what the number measured. It is the size of the
            // whole Telegram-backed library (the observeUsageByCategory sum),
            // not space used on this phone and not free space — so the card
            // now says exactly that in words first, and the bar is only a
            // small decoration under the full text explanation.
            Text(
                text = stringResource(Res.string.home_storage_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    Res.string.home_storage_total,
                    Formatters.bytes(totalBytes),
                    pluralStringResource(Res.plurals.file_count, totalFiles, totalFiles)
                ),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.home_storage_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            StorageLegend(slices = slices, totalBytes = totalBytes)
            Spacer(Modifier.height(20.dp))
            StorageBar(slices = slices, totalBytes = totalBytes)
        }
    }
}

/** Every slice keeps a sliver, so nothing vanishes entirely. */
@Composable
private fun StorageBar(slices: List<StorageSlice>, totalBytes: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(BAR_GAP)
    ) {
        slices.forEach { slice ->
            val fraction = (slice.totalBytes.toFloat() / totalBytes).coerceAtLeast(MIN_SLICE)
            Box(
                modifier = Modifier
                    .weight(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(slice.category.chartColor())
            )
        }
    }
}

private val LegendTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge

@Composable
private fun StorageLegend(slices: List<StorageSlice>, totalBytes: Long) {
    // One roomy block per category (the Free-up-space page's spacing is the
    // model): the name and its size on one line, then its share of the
    // library in words underneath. No meaning is carried by the colour dot
    // alone — a reader who ignores colour loses nothing. "Other" is the
    // leftover bucket, so its block also says what lands in it.
    Column(modifier = Modifier.fillMaxWidth()) {
        slices.forEach { slice ->
            val percent = slice.totalBytes * 100f / totalBytes
            val percentText = if (percent < 1f) {
                stringResource(Res.string.home_storage_percent_min)
            } else {
                stringResource(Res.string.home_storage_percent, percent.roundToInt())
            }
            Column(modifier = Modifier.padding(vertical = LEGEND_ROW_GAP)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(LEGEND_DOT)
                            .clip(CircleShape)
                            .background(slice.category.chartColor())
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = slice.category.label(),
                        style = LegendTextStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = Formatters.bytes(slice.totalBytes),
                        style = LegendTextStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
                Text(
                    text = if (slice.category == FileCategory.OTHER) {
                        stringResource(Res.string.home_storage_other_detail) + " — " +
                            stringResource(Res.string.home_storage_share, percentText)
                    } else {
                        stringResource(Res.string.home_storage_share, percentText)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = LEGEND_DOT + 12.dp, top = 4.dp)
                )
            }
        }
    }
}

/**
 * A disabled schedule outranks a stale timestamp, which means nothing while nothing is scheduled.
 */
@Composable
private fun backupFreshnessLabel(
    autoBackupEnabled: Boolean,
    lastBackupAt: Long?,
    totalFiles: Int,
    backedUpCount: Int
): String = when (
    backupFreshnessKind(autoBackupEnabled, lastBackupAt, totalFiles, backedUpCount)
) {
    BackupFreshnessKind.AUTO_OFF ->
        stringResource(Res.string.home_backup_auto_off)
    /* Files indexed from an existing channel are already safe even though
       this device never ran a session, and a finished backup with the
       schedule off is still finished (Note 27). */
    BackupFreshnessKind.ALL_IN_TELEGRAM ->
        stringResource(Res.string.home_backup_all_in_telegram)
    BackupFreshnessKind.NEVER -> stringResource(Res.string.home_backup_never)
    BackupFreshnessKind.AGE -> when (val age = Formatters.relativeAge(lastBackupAt!!)) {
        AgeBucket.JustNow -> stringResource(Res.string.home_backup_just_now)
        is AgeBucket.Minutes -> stringResource(
            Res.string.home_backup_at,
            pluralStringResource(Res.plurals.backup_age_minutes, age.value, age.value)
        )

        is AgeBucket.Hours -> stringResource(
            Res.string.home_backup_at,
            pluralStringResource(Res.plurals.backup_age_hours, age.value, age.value)
        )

        is AgeBucket.Days -> stringResource(
            Res.string.home_backup_at,
            pluralStringResource(Res.plurals.backup_age_days, age.value, age.value)
        )

        is AgeBucket.Longer -> stringResource(
            Res.string.home_backup_at,
            Formatters.date(age.epochMillis)
        )
    }
}

private val AVATAR_SIZE = 32.dp

/** vc208 F1: the category tile's fixed icon slot (glyph centred in it) and glyph size. */
private val CATEGORY_ICON_SLOT = 32.dp
private val CATEGORY_ICON_SIZE = 24.dp

/** vc208 F1: floor for the always-composed detail slot (bodySmall's line height). */
private val CATEGORY_DETAIL_SLOT_MIN_HEIGHT = 16.dp
private const val RECOVERED_VISIBLE_MS = 2_000L
private val BAR_HEIGHT = 8.dp
private val BAR_GAP = 3.dp
private val LEGEND_DOT = 12.dp
private const val MIN_SLICE = 0.02f
private val LEGEND_ROW_GAP = 8.dp
