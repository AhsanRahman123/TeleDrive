package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.transfer.TransferTruthEngine
import com.drdisagree.teledrive.core.transfer.speedLimitBannerText
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.TransferTypeFilter
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.navigation.IslandClearanceState
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.LocalIslandClearance
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.platform.LocalFileOpener
import com.drdisagree.teledrive.presentation.platform.LocalFileRevealer
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.bubble_counts_downloaded
import com.drdisagree.teledrive.resources.bubble_counts_uploaded
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_clear
import com.drdisagree.teledrive.resources.common_dismiss
import com.drdisagree.teledrive.resources.common_pause
import com.drdisagree.teledrive.resources.common_resume
import com.drdisagree.teledrive.resources.common_retry
import com.drdisagree.teledrive.resources.transfer_stage_joining
import com.drdisagree.teledrive.resources.transfer_stage_preparing
import com.drdisagree.teledrive.resources.transfer_stage_sealing
import com.drdisagree.teledrive.resources.transfer_stage_verifying
import com.drdisagree.teledrive.resources.transfer_type_backup
import com.drdisagree.teledrive.resources.transfer_type_download
import com.drdisagree.teledrive.resources.transfer_type_restore
import com.drdisagree.teledrive.resources.transfer_type_upload
import com.drdisagree.teledrive.resources.transfers
import com.drdisagree.teledrive.resources.transfers_cancel
import com.drdisagree.teledrive.resources.transfers_cancel_transfers
import com.drdisagree.teledrive.resources.transfers_clear_finished
import com.drdisagree.teledrive.resources.transfers_clear_finished_transfers
import com.drdisagree.teledrive.resources.transfers_completed_canceled_entries_removed
import com.drdisagree.teledrive.resources.transfers_failed
import com.drdisagree.teledrive.resources.transfers_failed_downloads
import com.drdisagree.teledrive.resources.transfers_failed_transfers
import com.drdisagree.teledrive.resources.transfers_failed_uploads
import com.drdisagree.teledrive.resources.transfers_no_transfers
import com.drdisagree.teledrive.resources.transfers_pause
import com.drdisagree.teledrive.resources.transfers_queued_running_paused_failed
import com.drdisagree.teledrive.resources.transfers_resume
import com.drdisagree.teledrive.resources.transfers_section_active
import com.drdisagree.teledrive.resources.transfers_section_finished
import com.drdisagree.teledrive.resources.transfers_section_paused
import com.drdisagree.teledrive.resources.transfers_uploads_downloads_appear_here
import java.util.Date
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(
    onBack: () -> Unit,
    onOpenFile: (String) -> Unit = {},
    onOpenLocalFile: (String, String) -> Unit = { _, _ -> },
    viewModel: TransfersViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // vc234: live batch counts, the same session the bubble/panel/strip read.
    val progressCounts by viewModel.progressCounts.collectAsStateWithLifecycle()
    val transferConcurrency by viewModel.transferConcurrency.collectAsStateWithLifecycle()
    val fileRevealer = LocalFileRevealer.current
    val fileOpener = LocalFileOpener.current
    val telegramClient = koinInject<TelegramClient>()
    // vc278 (Note 83): the notice expires in the client;
    // null means no fresh Telegram speed-limit signal, so
    // no banner and no Telegram blame. When one exists the
    // banner states only the recorded signal (age, count,
    // TDLib's own speedup number), never that every pause
    // is Telegram's.
    val speedLimitNotice by telegramClient.speedLimitNotifications
        .collectAsStateWithLifecycle(initialValue = null)
    var concurrencyDraft by remember { mutableIntStateOf(transferConcurrency) }
    var confirmClearFinished by remember { mutableStateOf(false) }
    var confirmCancelAll by remember { mutableStateOf(false) }
    var confirmRemoveAllFailed by remember { mutableStateOf(false) }
    // Bulk-action outcomes (field note 3) are SHOWN here, never swallowed.
    val snackbarHostState = remember { SnackbarHostState() }
    // vc210: tap-time "Open with…" failures are shown on the screen's snackbar.
    val openWithScope = rememberCoroutineScope()
    var showMenu by remember { mutableStateOf(false) }
    var showTransferSettings by remember { mutableStateOf(false) }
    // vc241: search/filter are ViewModel state — they drive the SQL page
    // query over the whole table, not an in-memory filter over 200 rows.
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val typeFilter by viewModel.typeFilter.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    var selectedTransferIds by remember { mutableStateOf(emptySet<String>()) }
    var detailsTransfer by remember { mutableStateOf<TransferTask?>(null) }
    var speedClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var draggedTransferId by remember { mutableStateOf<String?>(null) }
    var draggedOffsetY by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            speedClock = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.userMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    androidx.compose.runtime.LaunchedEffect(transferConcurrency) {
        concurrencyDraft = transferConcurrency
    }

    if (showTransferSettings) {
        AlertDialog(
            onDismissRequest = { showTransferSettings = false },
            title = { Text("Transfer concurrency") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    Text("Maximum simultaneous Telegram transfer jobs: $concurrencyDraft of 6")
                    Slider(
                        value = concurrencyDraft.toFloat(),
                        onValueChange = { concurrencyDraft = it.toInt().coerceIn(1, 6) },
                        valueRange = 1f..6f,
                        steps = 4
                    )
                    Text(
                        "Applies to uploads, backups and downloads. Telegram still manages its own network limits; higher values can use more bandwidth and disk activity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.setTransferConcurrency(concurrencyDraft)
                    showTransferSettings = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = {
                    concurrencyDraft = transferConcurrency
                    showTransferSettings = false
                }) { Text("Cancel") }
            }
        )
    }

    if (confirmClearFinished) {
        ConfirmDialog(
            title = stringResource(Res.string.transfers_clear_finished_transfers),
            message = stringResource(Res.string.transfers_completed_canceled_entries_removed),
            confirmLabel = stringResource(Res.string.common_clear),
            onConfirm = {
                confirmClearFinished = false
                viewModel.clearFinished()
            },
            onDismiss = { confirmClearFinished = false }
        )
    }

    if (detailsTransfer != null) {
        TransferDetailsDialog(
            transfer = detailsTransfer!!,
            onDismiss = { detailsTransfer = null }
        )
    }

    if (confirmCancelAll) {
        ConfirmDialog(
            title = stringResource(Res.string.transfers_cancel_transfers),
            message = stringResource(Res.string.transfers_queued_running_paused_failed),
            confirmLabel = stringResource(Res.string.transfers_cancel),
            destructive = true,
            onConfirm = {
                confirmCancelAll = false
                viewModel.cancelAll()
            },
            onDismiss = { confirmCancelAll = false }
        )
    }

    if (confirmRemoveAllFailed) {
        ConfirmDialog(
            title = "Remove all failed transfers?",
            message = "Every failed entry will be removed from Transfers. " +
                "The files themselves are not deleted.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = {
                confirmRemoveAllFailed = false
                viewModel.removeAllFailed()
            },
            onDismiss = { confirmRemoveAllFailed = false }
        )
    }

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)
    val islandClearance = LocalIslandClearance.current
    // vc278: the island shell reserves its band above the
    // whole screen, so this list needs only its scroll-pill
    // clearance (the old expanded-card push would double it).
    @Suppress("UNUSED_EXPRESSION") islandClearance
    val islandTopClearance = TRANSFERS_SCROLL_PILL_TOP_CLEARANCE

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = { Text(stringResource(Res.string.transfers)) },
                navigationIcon = {
                    TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_back)
                        )
                    }
                },
                actions = {
                    TooltipIconButton(tooltip = "Transfer settings", onClick = {
                        concurrencyDraft = transferConcurrency
                        showTransferSettings = true
                    }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Transfer settings")
                    }
                    val runningCount = state.unfinishedTotals?.let {
                        it.runningUploadingCount + it.runningDownloadingCount
                    } ?: state.active.count { it.state == TransferState.RUNNING }
                    val queuedCount = state.unfinishedTotals?.queuedCount
                        ?: state.active.count { it.state == TransferState.QUEUED }
                    if (runningCount > 0) {
                        TooltipIconButton(tooltip = stringResource(Res.string.transfers_pause), onClick = viewModel::pauseAll) {
                            Icon(
                                Icons.Filled.Pause,
                                contentDescription = stringResource(Res.string.transfers_pause)
                            )
                        }
                    } else if (
                        queuedCount > 0 ||
                        (state.unfinishedTotals?.pausedCount ?: state.pausedTotal) > 0
                    ) {
                        TooltipIconButton(tooltip = stringResource(Res.string.transfers_resume), onClick = viewModel::resumeAll) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = stringResource(Res.string.transfers_resume)
                            )
                        }
                    }
                    TooltipIconButton(tooltip = stringResource(Res.string.common_actions), onClick = { showMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(Res.string.common_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.transfers_cancel)) },
                            // Global counts: the menu acts on the whole
                            // table, so a search/filter must not disable it.
                            enabled = state.unfinishedTotals?.let {
                                it.queuedCount + it.runningUploadingCount +
                                    it.runningDownloadingCount + it.pausedCount +
                                    it.failedCount > 0
                            } ?: (state.activeTotal > 0 ||
                                    state.pausedTotal > 0 ||
                                    state.failedTotal > 0),
                            onClick = {
                                showMenu = false
                                confirmCancelAll = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.transfers_clear_finished)) },
                            enabled = (state.unfinishedTotals?.completedCount
                                ?: state.completedTotal) > 0,
                            onClick = {
                                showMenu = false
                                confirmClearFinished = true
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        val matchedTotal = state.activeTotal + state.pausedTotal +
                state.failedTotal + state.completedTotal
        val unfiltered = searchQuery.isBlank() && typeFilter == TransferTypeFilter.ALL
        if (state.loading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(space.md)
                ) {
                    CircularProgressIndicator()
                    Text(
                        "Loading transfers…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Scaffold
        }
        // Only a truly empty, unfiltered table gets the full empty state.
        // A search/filter with no matches keeps the toolbar (and its search
        // field) on screen so the user can clear it — the old code swapped
        // in the empty state and stranded the query.
        if (matchedTotal == 0 && unfiltered && state.error == null) {
            EmptyState(
                icon = Icons.Outlined.SwapVert,
                title = stringResource(Res.string.transfers_no_transfers),
                description = stringResource(Res.string.transfers_uploads_downloads_appear_here),
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }
        // vc275: speed truth (incl. decay when bytes stop) comes
        // from TransferTruthEngine in each row; the 1 s clock
        // read here keeps rows recomposing so decay is visible
        // even when the DB goes quiet.
        val truthNowMillis = speedClock
        @Suppress("UNUSED_EXPRESSION") truthNowMillis
        val visibleActive = state.active
        // vc189 Note 17 §5.3: header counts come from row states alone —
        // the old 5 s staleness split flipped RUNNING rows running↔waiting
        // every second (the 0/4/5/6 flicker) and hard-coded "downloading"
        // for uploads. Staleness above still only zeroes a displayed speed.
        // vc240 item 13: aggregate counts, not the capped/filtered list.
        val headerCounts = state.unfinishedTotals?.let { transferHeaderCounts(it) }
            ?: transferHeaderCounts(visibleActive)
        val visiblePaused = state.paused
        val visibleFailed = state.failed
        val visibleCompleted = state.completed
        val visibleTransfers = visibleActive + visiblePaused + visibleFailed + visibleCompleted
        val visibleIds = visibleTransfers.map { it.id }.toSet()
        val selectedTransfers = visibleTransfers.filter { it.id in selectedTransferIds }
        val allVisibleSelected = visibleIds.isNotEmpty() && visibleIds.all { it in selectedTransferIds }
        val activeTitle = stringResource(Res.string.transfers_section_active)
        val pausedTitle = stringResource(Res.string.transfers_section_paused)
        val finishedTitle = stringResource(Res.string.transfers_section_finished)
        // With more failed rows unloaded, the loaded window cannot honestly
        // name the section uploads- or downloads-only.
        val failedTitle = if (state.failedHasMore) {
            stringResource(Res.string.transfers_failed_transfers)
        } else {
            failedSectionTitle(visibleFailed)
        }
        // vc241: section totals are the SQL matched counts, filtered or not.
        val activeTotal = state.activeTotal
        val pausedTotal = state.pausedTotal
        val failedTotal = state.failedTotal
        val completedTotal = state.completedTotal
        val rows = buildList {
            listOf(
                visibleActive to activeTotal,
                visiblePaused to pausedTotal,
                visibleFailed to failedTotal,
                visibleCompleted to completedTotal
            ).forEach { (transfers, total) ->
                if (transfers.isEmpty()) return@forEach
                add(null)
                addAll(transfers)
                if (total > transfers.size) add(null)
            }
        }
        // vc241 (vc240 item 1 class): selection is pruned to the loaded,
        // visible rows whenever that set changes — a new search, a filter,
        // or a row leaving the table can never leave an invisible selection
        // for a bulk action to act on. Loading more only grows the set, so
        // selection survives paging; there is deliberately no
        // select-all-matching beyond what is loaded and counted on screen.
        LaunchedEffect(visibleIds) {
            selectedTransferIds = pruneTransferSelection(selectedTransferIds, visibleIds)
        }
        val keyboard = rememberKeyboardCollection(listState) { rows.getOrNull(it) != null }
        val commandFocusRequester = rememberCollectionCommandFocusRequester()
        val shortcuts = CollectionShortcuts(
            onSelectAll = { selectedTransferIds = selectedTransferIds + visibleIds },
            onDelete = { index ->
                rows.getOrNull(index)
                    ?.takeIf { it !in state.completed }
                    ?.let { viewModel.cancel(it.id) }
            },
            onBack = onBack
        )
        val itemModifier: (TransferTask) -> Modifier = { transfer ->
            Modifier.keyboardCollectionItem(keyboard, rows.indexOf(transfer))
        }
        val activeIncomingIds = visibleActive
            .filter { it.type.isIncoming }
            .map { it.id }
        val dragModifier: (TransferTask) -> Modifier = { transfer ->
            val canDrag = transfer.type.isIncoming &&
                (transfer.state == TransferState.RUNNING || transfer.state == TransferState.QUEUED)
            if (canDrag) {
                Modifier
                    .graphicsLayer {
                        translationY = if (draggedTransferId == transfer.id) draggedOffsetY else 0f
                    }
                    .pointerInput(transfer.id, activeIncomingIds) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggedTransferId = transfer.id
                                draggedOffsetY = 0f
                            },
                            onDragEnd = {
                                val items = listState.layoutInfo.visibleItemsInfo
                                val draggedInfo = items.firstOrNull {
                                    it.key == "active-${transfer.id}"
                                }
                                val draggedCenter = draggedInfo?.let {
                                    it.offset + it.size / 2 + draggedOffsetY
                                }
                                val targetId = if (draggedCenter != null) {
                                    items.asSequence()
                                        .filter { info ->
                                            val key = info.key.toString()
                                            key.startsWith("active-") &&
                                                key.removePrefix("active-") in activeIncomingIds
                                        }
                                        .minByOrNull { info ->
                                            abs(draggedCenter - (info.offset + info.size / 2))
                                        }
                                        ?.key
                                        ?.toString()
                                        ?.removePrefix("active-")
                                } else {
                                    null
                                }
                                val reordered = activeIncomingIds.toMutableList()
                                val fromIndex = reordered.indexOf(transfer.id)
                                val toIndex = targetId?.let(reordered::indexOf) ?: -1
                                if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
                                    val moved = reordered.removeAt(fromIndex)
                                    reordered.add(toIndex, moved)
                                    // Manual order becomes the active sort order after a drop.
                                    viewModel.setSortOrder("PRIORITY")
                                    viewModel.reorderDownloads(reordered)
                                }
                                draggedTransferId = null
                                draggedOffsetY = 0f
                            },
                            onDragCancel = {
                                draggedTransferId = null
                                draggedOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                if (draggedTransferId == transfer.id) {
                                    draggedOffsetY += dragAmount.y
                                }
                            }
                        )
                    }
            } else {
                Modifier
            }
        }
        val actionsFocusable: (TransferTask) -> Boolean = { transfer ->
            keyboard.current == rows.indexOf(transfer)
        }
        // vc260: the Box (list viewport, scroll edge pill and scrollbar
        // alike) starts BELOW the TopAppBar. Before, the Box filled the
        // whole Scaffold area and only the list's contentPadding carried
        // the Scaffold top inset, so the viewport ran under the bar:
        // scrolled rows passed behind it, the pill anchored at the very
        // top under the bar, and the scrollbar spanned behind it too.
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .testTag("transfers-viewport")
        ) {
                LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                        .padding(end = 10.dp)
                .collectionCommandShortcuts(
                    focusRequester = commandFocusRequester,
                    onSelectAll = { selectedTransferIds = selectedTransferIds + visibleIds; true }
                )
                .keyboardCollection(keyboard, rows.count { it != null }, shortcuts),
            // Explicit content padding: the Scaffold top inset is already
            // on the Box above, so it is NOT repeated here. Top is the
            // scroll-pill clearance (see TRANSFERS_SCROLL_PILL_TOP_CLEARANCE,
            // the Files 64 dp pattern) so the toolbar rests clear of the
            // pill. Bottom keeps vc238 slice E: the bottom-bar inset plus
            // the bubble dock clearance, like Files/Gallery/Home, so the
            // last row scrolls fully clear of the whole floating stack;
            // the Scaffold bottom inset is preserved on top of that.
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(layoutDirection) + space.lg,
                end = padding.calculateEndPadding(layoutDirection) + space.lg,
                // vc276 (Note 48): expanded island card pushes
                // search/filters clear instead of covering them.
                top = islandTopClearance,
                bottom = space.lg + padding.calculateBottomPadding() +
                    LocalBottomBarInset.current +
                    transferBubbleDockClearanceNow()
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
) {
            item(key = "transfer-toolbar") {
                TransfersToolbar(
                    speedLimitBanner = speedLimitNotice?.let { notice ->
                        speedLimitBannerText(
                            isUpload = notice.isUpload,
                            receivedAtMs = notice.receivedAtMs,
                            signalCount = notice.signalCount,
                            premiumSpeedup = notice.premiumSpeedup,
                            nowMs = speedClock
                        )
                    },
                    searchQuery = searchQuery,
                    onSearchQueryChange = viewModel::setSearchQuery,
                    typeFilter = typeFilter,
                    onTypeFilterChange = viewModel::setTypeFilter,
                    sortOrder = sortOrder,
                    onSortOrderChange = viewModel::setSortOrder,
                    allVisibleSelected = allVisibleSelected,
                    selectionEnabled = visibleIds.isNotEmpty(),
                    onSelectVisibleChange = { checked ->
                        selectedTransferIds = if (checked) {
                            selectedTransferIds + visibleIds
                        } else {
                            selectedTransferIds - visibleIds
                        }
                    },
                    // vc278 Note 83: plain words — the loaded
                    // window vs the whole list, never a bare
                    // "201 of 924 shown".
                    shownText = if (matchedTotal > visibleIds.size) {
                        "Showing first ${visibleIds.size} of " +
                            "$matchedTotal transfers — scroll " +
                            "to load more · " +
                            "${selectedTransferIds.intersect(visibleIds).size} selected"
                    } else {
                        "$matchedTotal transfers · " +
                            "${selectedTransferIds.intersect(visibleIds).size} selected"
                    },
                    headerCountsLabel = if (state.activeTotal > 0) {
                        headerCounts.label(transferConcurrency)
                    } else {
                        null
                    },
                    progressCounts = progressCounts,
                    hasSelection = selectedTransfers.isNotEmpty(),
                    canPauseSelected = selectedTransfers.any {
                        it.state == TransferState.QUEUED || it.state == TransferState.RUNNING
                    },
                    canResumeSelected = selectedTransfers.any {
                        it.state == TransferState.PAUSED
                    },
                    canRetrySelected = selectedTransfers.any {
                        it.state == TransferState.FAILED
                    },
                    canCancelSelected = selectedTransfers.any { !it.state.isTerminal },
                    canRemoveSelected = selectedTransfers.any { it.state.isTerminal },
                    onPauseSelected = {
                        viewModel.pauseSelected(selectedTransfers.map { it.id })
                    },
                    onResumeSelected = {
                        viewModel.resumeSelected(selectedTransfers.map { it.id })
                    },
                    onRetrySelected = {
                        viewModel.retrySelected(
                            selectedTransfers
                                .filter { it.state == TransferState.FAILED }
                                .map { it.id }
                        )
                    },
                    onCancelSelected = {
                        viewModel.cancelSelected(
                            selectedTransfers.filter { !it.state.isTerminal }.map { it.id }
                        )
                        selectedTransferIds = selectedTransferIds - visibleIds
                    },
                    onRemoveSelected = {
                        // Terminal records (FAILED above all) cannot be
                        // cancelled — they are REMOVED (field note 3).
                        val terminalIds = selectedTransfers
                            .filter { it.state.isTerminal }
                            .map { it.id }
                        viewModel.removeSelected(terminalIds)
                        selectedTransferIds = selectedTransferIds - terminalIds.toSet()
                    },
                    onClearSelection = { selectedTransferIds = emptySet() }
                )
            }
            if (state.error != null) {
                item(key = "transfer-error") {
                    Text(
                        "Transfers could not be loaded: ${state.error}",
                        modifier = Modifier.fillMaxWidth().padding(vertical = space.xl),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else if (visibleTransfers.isEmpty()) {
                item(key = "transfer-empty-filter") {
                    Text(
                        "No transfers match the current search or filter.",
                        modifier = Modifier.fillMaxWidth().padding(vertical = space.xl),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            section(
                "active", activeTitle, visibleActive, activeTotal,
                hasMore = state.activeHasMore,
                loadingMore = state.activeLoadingMore,
                onLoadMore = { viewModel.loadMore(TransferSection.ACTIVE) },
                startNumber = 1
            ) { transfer, number ->
                // vc189 Note 17 §0/§5.2: the row affordance reflects the row's
                // REAL state — the old code hard-coded a Pause icon for every
                // Active row, so QUEUED rows (which cannot be paused; they
                // have not started) wore a Pause button and had no resume.
                // RUNNING → Pause; QUEUED → Resume (kicks the worker, §5.2.1).
                val isQueued = transfer.state == TransferState.QUEUED
                TransferRow(
                    transfer = transfer,
                    number = number,
                    primaryIcon = if (isQueued) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    primaryLabel = stringResource(
                        if (isQueued) Res.string.common_resume else Res.string.common_pause
                    ),
                    onPrimary = {
                        if (isQueued) viewModel.resume(transfer.id) else viewModel.pause(transfer.id)
                    },
                    onCancel = { viewModel.cancel(transfer.id) },
                    onPriorityChange = { viewModel.setPriority(transfer.id, it) },
                    onMoveToTop = if (transfer.type.isIncoming) {
                        { viewModel.moveDownloadToTop(transfer.id) }
                    } else null,
                    dragEnabled = transfer.type.isIncoming,
                    selected = transfer.id in selectedTransferIds,
                    onSelect = { checked ->
                        selectedTransferIds = if (checked) selectedTransferIds + transfer.id
                            else selectedTransferIds - transfer.id
                    },
                    onDetails = { detailsTransfer = transfer },
                    actionsFocusable = actionsFocusable(transfer),
                    modifier = itemModifier(transfer).then(dragModifier(transfer))
                )
            }
            section(
                "paused", pausedTitle, visiblePaused, pausedTotal,
                hasMore = state.pausedHasMore,
                loadingMore = state.pausedLoadingMore,
                onLoadMore = { viewModel.loadMore(TransferSection.PAUSED) },
                startNumber = 1 + visibleActive.size
            ) { transfer, number ->
                TransferRow(
                    transfer = transfer,
                    number = number,
                    primaryIcon = Icons.Filled.PlayArrow,
                    primaryLabel = stringResource(Res.string.common_resume),
                    onPrimary = { viewModel.resume(transfer.id) },
                    onCancel = { viewModel.cancel(transfer.id) },
                    onPriorityChange = { viewModel.setPriority(transfer.id, it) },
                    onMoveToTop = if (transfer.type.isIncoming) {
                        { viewModel.moveDownloadToTop(transfer.id) }
                    } else null,
                    selected = transfer.id in selectedTransferIds,
                    onSelect = { checked ->
                        selectedTransferIds = if (checked) selectedTransferIds + transfer.id
                            else selectedTransferIds - transfer.id
                    },
                    onDetails = { detailsTransfer = transfer },
                    actionsFocusable = actionsFocusable(transfer),
                    modifier = itemModifier(transfer)
                )
            }
            section(
                "failed", failedTitle, visibleFailed, failedTotal,
                hasMore = state.failedHasMore,
                loadingMore = state.failedLoadingMore,
                onLoadMore = { viewModel.loadMore(TransferSection.FAILED) },
                startNumber = 1 + visibleActive.size + visiblePaused.size,
                headerActions = {
                    // The failed group's bulk actions (field note 3): retry
                    // every failed record, or remove them all. "Remove" is
                    // what "cancel" means for a record that already failed.
                    TextButton(onClick = { viewModel.retryAllFailed() }) {
                        Text("Retry all")
                    }
                    TextButton(onClick = { confirmRemoveAllFailed = true }) {
                        Text("Remove all")
                    }
                }
            ) { transfer, number ->
                TransferRow(
                    transfer = transfer,
                    number = number,
                    primaryIcon = Icons.Filled.Refresh,
                    primaryLabel = stringResource(Res.string.common_retry),
                    onPrimary = { viewModel.retry(transfer.id) },
                    onCancel = { viewModel.cancel(transfer.id) },
                    onPriorityChange = { viewModel.setPriority(transfer.id, it) },
                    selected = transfer.id in selectedTransferIds,
                    onSelect = { checked ->
                        selectedTransferIds = if (checked) selectedTransferIds + transfer.id
                            else selectedTransferIds - transfer.id
                    },
                    onDetails = { detailsTransfer = transfer },
                    actionsFocusable = actionsFocusable(transfer),
                    modifier = itemModifier(transfer)
                )
            }
            section(
                "finished", finishedTitle, visibleCompleted, completedTotal,
                hasMore = state.completedHasMore,
                loadingMore = state.completedLoadingMore,
                onLoadMore = { viewModel.loadMore(TransferSection.COMPLETED) },
                startNumber = 1 + visibleActive.size + visiblePaused.size + visibleFailed.size
            ) { transfer, number ->
                val openActions = completedTransferOpenActions(transfer, fileOpener != null)
                // vc181: the ⋮ "Open in Pranto Drive" item and a tap on the row
                // itself resolve through the same pure target — fileId rows keep
                // the exact existing route, archive rows go to the local preview.
                val rowTapTarget = completedTransferRowTap(transfer)
                val openInApp: (() -> Unit)? = when (rowTapTarget) {
                    is TransferRowTapTarget.InApp -> ({ onOpenFile(rowTapTarget.fileId) })
                    is TransferRowTapTarget.LocalPreview -> ({
                        onOpenLocalFile(rowTapTarget.localPath, rowTapTarget.displayName)
                    })
                    TransferRowTapTarget.None -> null
                }
                TransferRow(
                    transfer = transfer,
                    number = number,
                    onRowTap = openInApp,
                    onOpenInApp = if (TransferOpenAction.OPEN_IN_APP in openActions) {
                        openInApp
                    } else null,
                    // vc210: "Open with…" ALWAYS appears for a completed entry.
                    // Availability is resolved at TAP time (resolveOpenWith),
                    // never at composition time — a completed row's localPath
                    // is patched in asynchronously from the file row, which is
                    // what made the item intermittently vanish. A tap that
                    // truly cannot open anything says so honestly instead.
                    onOpenWith = {
                        when (val resolution =
                            resolveOpenWith(transfer, fileOpenerAvailable = fileOpener != null)) {
                            is OpenWithResolution.Ready -> {
                                if (fileOpener?.openWith(
                                        resolution.path, transfer.displayName, null
                                    ) != true
                                ) {
                                    openWithScope.launch {
                                        snackbarHostState.showSnackbar(
                                            OPEN_WITH_NO_HANDLER_MESSAGE
                                        )
                                    }
                                }
                            }
                            else -> openWithFailureMessage(resolution)?.let { message ->
                                openWithScope.launch {
                                    snackbarHostState.showSnackbar(message)
                                }
                            }
                        }
                    },
                    onShowInFolder = transfer.localPath?.takeIf { fileRevealer != null }?.let { path ->
                        { fileRevealer?.reveal(path) }
                    },
                    selected = transfer.id in selectedTransferIds,
                    onSelect = { checked ->
                        selectedTransferIds = if (checked) selectedTransferIds + transfer.id
                            else selectedTransferIds - transfer.id
                    },
                    onDetails = { detailsTransfer = transfer },
                    modifier = itemModifier(transfer)
                )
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

/**
 * vc260: top content padding so the first item (the toolbar) rests fully
 * clear of the scroll edge pill, the Files pattern
 * (FILES_SCROLL_PILL_TOP_CLEARANCE). The pill is anchored TopEnd with
 * padding(top = 8.dp, end = 14.dp) and is 48 dp tall, so its bottom edge
 * floats 56 dp below the viewport top; 64 dp clears it with 8 dp of air.
 * The viewport itself starts below the TopAppBar (Box top padding), so
 * this clearance is measured from below the bar, never under it.
 */
internal val TRANSFERS_SCROLL_PILL_TOP_CLEARANCE = 64.dp

/**
 * vc260: below this content width the search field gets its own full-width
 * row and filter/sort share the row under it. At 360 dp the old single row
 * left the search field about 110 dp beside the two buttons and cut its
 * placeholder; landscape/desktop widths keep the one-row layout.
 */
internal val TRANSFERS_TOOLBAR_STACK_BELOW = 560.dp

@Composable
internal fun TransfersSectionHeader(
    title: String,
    headerActions: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            // vc260: a long section title (or large font) ellipsizes on
            // one line instead of wrapping into / pushing the header
            // actions off the row.
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(top = space.sm, bottom = 2.dp)
                .semantics { heading() }
                .testTag("transfers-section-title")
        )
        headerActions?.invoke()
    }
}

/**
 * The Transfers toolbar: search/filter/sort, select-visible, the counts
 * lines and the selection actions. Extracted (vc260) so the phone-width
 * layout is render/bounds-testable without the ViewModel. Behaviour and
 * strings are unchanged; only the arrangement at narrow widths is new:
 * search full-width, counts full-width under the checkbox row (they were
 * squeezed between the checkbox and "Select visible"), and selection
 * actions wrap instead of clipping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransfersToolbar(
    speedLimitBanner: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    typeFilter: TransferTypeFilter,
    onTypeFilterChange: (TransferTypeFilter) -> Unit,
    sortOrder: String,
    onSortOrderChange: (String) -> Unit,
    allVisibleSelected: Boolean,
    selectionEnabled: Boolean,
    onSelectVisibleChange: (Boolean) -> Unit,
    shownText: String,
    headerCountsLabel: String?,
    progressCounts: TransferProgressCounts,
    hasSelection: Boolean,
    canPauseSelected: Boolean,
    canResumeSelected: Boolean,
    canRetrySelected: Boolean,
    canCancelSelected: Boolean,
    canRemoveSelected: Boolean,
    onPauseSelected: () -> Unit,
    onResumeSelected: () -> Unit,
    onRetrySelected: () -> Unit,
    onCancelSelected: () -> Unit,
    onRemoveSelected: () -> Unit,
    onClearSelection: () -> Unit
) {
    var showFilterMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
        if (speedLimitBanner != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = speedLimitBanner,
                    modifier = Modifier.padding(space.md),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stacked = maxWidth < TRANSFERS_TOOLBAR_STACK_BELOW
            val searchField: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = modifier.testTag("transfers-search"),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "Search downloads and transfers",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
            val filterButton: @Composable (Modifier, Boolean) -> Unit = { modifier, fill ->
                Box(modifier = modifier) {
                    TextButton(
                        onClick = { showFilterMenu = true },
                        modifier = if (fill) Modifier.fillMaxWidth() else Modifier
                    ) {
                        Text(
                            when (typeFilter) {
                                TransferTypeFilter.DOWNLOADS -> "Downloads"
                                TransferTypeFilter.UPLOADS -> "Uploads"
                                TransferTypeFilter.FAILED -> "Failed"
                                TransferTypeFilter.COMPLETED -> "Completed"
                                TransferTypeFilter.ALL -> "All files"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = showFilterMenu,
                        onDismissRequest = { showFilterMenu = false }
                    ) {
                        listOf(
                            TransferTypeFilter.ALL to "All files",
                            TransferTypeFilter.DOWNLOADS to "Downloads",
                            TransferTypeFilter.UPLOADS to "Uploads",
                            TransferTypeFilter.FAILED to "Failed",
                            TransferTypeFilter.COMPLETED to "Completed"
                        ).forEach { (value, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onTypeFilterChange(value)
                                    showFilterMenu = false
                                }
                            )
                        }
                    }
                }
            }
            val sortButton: @Composable (Modifier, Boolean) -> Unit = { modifier, fill ->
                Box(modifier = modifier) {
                    TextButton(
                        onClick = { showSortMenu = true },
                        modifier = if (fill) Modifier.fillMaxWidth() else Modifier
                    ) {
                        Text(
                            when (sortOrder) {
                                "PRIORITY" -> "Priority"
                                "LARGEST" -> "Largest"
                                "SMALLEST" -> "Smallest"
                                "NEWEST" -> "Newest"
                                "OLDEST" -> "Oldest"
                                "NAME" -> "Name A–Z"
                                else -> "By status"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        listOf(
                            "STATUS" to "By status", "PRIORITY" to "By priority",
                            "LARGEST" to "Largest first", "SMALLEST" to "Smallest first",
                            "NEWEST" to "Newest first", "OLDEST" to "Oldest first",
                            "NAME" to "Name A–Z"
                        ).forEach { (value, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    onSortOrderChange(value)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
                    searchField(Modifier.fillMaxWidth())
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(space.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        filterButton(Modifier.weight(1f), true)
                        sortButton(Modifier.weight(1f), true)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(space.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    searchField(Modifier.weight(1f))
                    filterButton(Modifier, false)
                    sortButton(Modifier, false)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = allVisibleSelected,
                onCheckedChange = onSelectVisibleChange,
                enabled = selectionEnabled
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(
                onClick = { onSelectVisibleChange(!allVisibleSelected) },
                enabled = selectionEnabled,
                modifier = Modifier.testTag("transfers-select-visible")
            ) {
                Text(
                    if (allVisibleSelected) "Deselect visible" else "Select visible",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // vc260: counts get the full content width under the checkbox
        // row, so every line is fully readable (wrapping if it must)
        // instead of being squeezed between checkbox and button.
        Column(
            modifier = Modifier.fillMaxWidth().testTag("transfers-counts")
        ) {
            Text(shownText, modifier = Modifier.fillMaxWidth())
            if (headerCountsLabel != null) {
                Text(
                    headerCountsLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // vc234: true batch counts while work runs — done climbing,
            // left falling — the same numbers the bubble shows. No bare
            // overall percent.
            if (progressCounts.uploading.hasWork) {
                Text(
                    stringResource(
                        Res.string.bubble_counts_uploaded,
                        progressCounts.uploading.done,
                        progressCounts.uploading.total,
                        progressCounts.uploading.left
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (progressCounts.downloading.hasWork) {
                Text(
                    stringResource(
                        Res.string.bubble_counts_downloaded,
                        progressCounts.downloading.done,
                        progressCounts.downloading.total,
                        progressCounts.downloading.left
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        if (hasSelection) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canPauseSelected) {
                    TextButton(onClick = onPauseSelected) { Text("Pause") }
                }
                if (canResumeSelected) {
                    TextButton(onClick = onResumeSelected) { Text("Resume") }
                }
                if (canRetrySelected) {
                    TextButton(onClick = onRetrySelected) { Text("Retry failed") }
                }
                TextButton(onClick = onCancelSelected, enabled = canCancelSelected) {
                    Text("Cancel")
                }
                if (canRemoveSelected) {
                    // Terminal records (FAILED above all) cannot be
                    // cancelled — they are REMOVED (field note 3).
                    TextButton(onClick = onRemoveSelected) { Text("Remove") }
                }
                TextButton(onClick = onClearSelection) { Text("Clear") }
            }
        }
    }
}

@Composable
private fun TransferDetailsDialog(
    transfer: TransferTask,
    onDismiss: () -> Unit
) {
    var tab by remember(transfer.id) { mutableStateOf("GENERAL") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(transfer.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(space.sm)) {
                Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                    TextButton(onClick = { tab = "GENERAL" }) {
                        Text(if (tab == "GENERAL") "● General" else "General")
                    }
                    TextButton(onClick = { tab = "PROGRESS" }) {
                        Text(if (tab == "PROGRESS") "● Progress" else "Progress")
                    }
                }
                if (tab == "GENERAL") {
                    TransferDetailLine("Type", transfer.type.name.lowercase().replaceFirstChar { it.uppercase() })
                    TransferDetailLine("Status", transfer.state.name.lowercase().replaceFirstChar { it.uppercase() })
                    TransferDetailLine("Size", Formatters.bytes(transfer.sizeBytes))
                    TransferDetailLine("Local path", transfer.localPath ?: "Not downloaded to this device")
                    TransferDetailLine("Added", Date(transfer.createdAt).toString())
                    TransferDetailLine("Priority", transfer.priority.toString())
                } else {
                    TransferDetailLine("Transferred", "${Formatters.bytes(transfer.transferredBytes)} / ${Formatters.bytes(transfer.sizeBytes)}")
                    TransferDetailLine("Progress", Formatters.percent(transfer.progress))
                    TransferDetailLine("Speed", if (transfer.speedBytesPerSecond > 0) Formatters.speed(transfer.speedBytesPerSecond) else "Not available")
                    TransferDetailLine("Time remaining", transfer.etaSeconds?.let { Formatters.eta(it) } ?: "Not available")
                    TransferDetailLine("Stage", transfer.stage?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "—")
                    transfer.errorMessage?.let { TransferDetailLine("Last error", it) }
                    transfer.completedAt?.let { TransferDetailLine("Completed", Date(it).toString()) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun TransferDetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun LazyListScope.section(
    sectionKey: String,
    title: String,
    transfers: List<TransferTask>,
    total: Int,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    headerActions: (@Composable () -> Unit)? = null,
    /** vc241: one sequence continues across sections; headers unnumbered. */
    startNumber: Int,
    content: @Composable (TransferTask, Int) -> Unit
) {
    if (transfers.isEmpty()) return
    item(key = "header-$sectionKey", contentType = "section-header") {
        TransfersSectionHeader(title = title, headerActions = headerActions)
    }
    itemsIndexed(
        transfers,
        key = { _, it -> "$sectionKey-${it.id}" },
        contentType = { _, _ -> "transfer-row" }
    ) { index, transfer ->
        content(transfer, startNumber + index)
    }
    val hidden = total - transfers.size
    if (hasMore && hidden > 0) {
        item(key = "more-$sectionKey", contentType = "section-more") {
            // vc241: reaching this footer loads the next page on its own;
            // the button is the same action for keyboard/desktop and for
            // anyone who wants to see it happen. The count stays honest:
            // shown of total, never a bare percent.
            LaunchedEffect(sectionKey, transfers.size) {
                if (!loadingMore) onLoadMore()
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = space.xs),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Showing ${transfers.size} of $total",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = onLoadMore, enabled = !loadingMore) {
                    Text(if (loadingMore) "Loading more…" else "Load more ($hidden more)")
                }
            }
        }
    }
}

@Composable
private fun failedSectionTitle(failed: List<TransferTask>): String {
    val uploads = failed.count {
        it.type == TransferType.UPLOAD || it.type == TransferType.BACKUP
    }
    return when {
        failed.isEmpty() -> stringResource(Res.string.transfers_failed)
        uploads == failed.size -> stringResource(Res.string.transfers_failed_uploads)
        uploads == 0 -> stringResource(Res.string.transfers_failed_downloads)
        else -> stringResource(Res.string.transfers_failed_transfers)
    }
}

@Composable
private fun transferRate(transfer: TransferTask): String {
    // vc275: one truth. Finishing/waiting phases carry no speed;
    // a frozen row decays to no speed on the engine's clock.
    val truth = TransferTruthEngine.shared
        .updateRow(transfer, System.currentTimeMillis())
    when (truth.phase) {
        com.drdisagree.teledrive.core.transfer.TransferPhase.FINISHING ->
            return "Finishing…"
        com.drdisagree.teledrive.core.transfer.TransferPhase
            .WAITING_SLOT ->
            return "Waiting for a free upload slot"
        com.drdisagree.teledrive.core.transfer.TransferPhase
            .WAITING_TELEGRAM ->
            return "Waiting for Telegram"
        com.drdisagree.teledrive.core.transfer.TransferPhase.CONNECTING ->
            return "Reconnecting…"
        com.drdisagree.teledrive.core.transfer.TransferPhase.FLOOD_WAIT ->
            return "Waiting — Telegram asked us to wait"
        else -> Unit
    }
    val stage = transfer.stage
    if (stage != null) {
        return stringResource(
            when (stage) {
                TransferStage.PREPARING -> Res.string.transfer_stage_preparing
                TransferStage.SEALING -> Res.string.transfer_stage_sealing
                TransferStage.JOINING -> Res.string.transfer_stage_joining
                TransferStage.VERIFYING -> Res.string.transfer_stage_verifying
                else -> Res.string.transfer_stage_preparing
            }
        )
    }
    if (transfer.state != TransferState.RUNNING) {
        return ""
    }
    // vc276 (Notes 48/49): a running row never blanks its
    // speed/ETA. Sustained speed (gaps included) is labelled
    // average; a stall says so in plain words beside it.
    val stalled = truth.noMovementMs >= 5_000L &&
        transfer.transferredBytes > 0L
    if (truth.speedBytesPerSecond <= 0) {
        return if (stalled) {
            "No movement right now"
        } else {
            "Waiting to move"
        }
    }
    val speed = Formatters.speed(truth.speedBytesPerSecond) +
        " average"
    val eta = truth.etaSeconds?.let { Formatters.eta(it) }
    return buildString {
        if (stalled) append("No movement right now · ")
        append(speed)
        if (eta != null) append(" · $eta")
    }
}

@Composable
private fun TransferRow(
    transfer: TransferTask,
    number: Int,
    primaryIcon: ImageVector? = null,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onPriorityChange: ((Int) -> Unit)? = null,
    onMoveToTop: (() -> Unit)? = null,
    dragEnabled: Boolean = false,
    onRowTap: (() -> Unit)? = null,
    onOpenInApp: (() -> Unit)? = null,
    onOpenWith: (() -> Unit)? = null,
    onShowInFolder: (() -> Unit)? = null,
    selected: Boolean = false,
    onSelect: ((Boolean) -> Unit)? = null,
    onDetails: (() -> Unit)? = null,
    actionsFocusable: Boolean = true,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val actions = Modifier.focusProperties { canFocus = actionsFocusable }
    var showRowMenu by remember { mutableStateOf(false) }
    Card(
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .clip(MaterialTheme.shapes.large)
            .then(
                if (onRowTap != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple()
                    ) { onRowTap() }
                } else {
                    Modifier
                        .indication(interactionSource, ripple())
                        .focusable(interactionSource = interactionSource)
                }
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onSelect != null) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = onSelect,
                        modifier = actions
                    )
                }
                if (dragEnabled) {
                    Icon(
                        Icons.Filled.DragHandle,
                        contentDescription = "Drag to reorder downloads",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(space.xs))
                }
                TransferThumbnail(transfer = transfer, number = number)
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = transfer.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        // vc273: on Android the name wraps to a
                        // second line instead of truncating to
                        // "Screenshot…" at phone width.
                        maxLines = if (LocalAndroidLayout.current) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(
                                when (transfer.type) {
                                    TransferType.UPLOAD -> stringResource(Res.string.transfer_type_upload)
                                    TransferType.DOWNLOAD -> stringResource(Res.string.transfer_type_download)
                                    TransferType.BACKUP -> stringResource(Res.string.transfer_type_backup)
                                    TransferType.RESTORE -> stringResource(Res.string.transfer_type_restore)
                                    TransferType.ARCHIVE_DOWNLOAD -> stringResource(Res.string.transfer_type_download)
                                }
                            )
                            append(" · ")
                            append(Formatters.bytes(transfer.sizeBytes))
                            append(" · ")
                            append(
                                when {
                                    transfer.state == TransferState.QUEUED ->
                                        "Waiting in queue for a free slot"
                                    // vc260: claimed but still preparing
                                    // locally, then send-issued with no
                                    // bytes yet — neither is a bare
                                    // "Running" at 0%.
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.PREPARING ->
                                        "Preparing this file on the phone…"
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.WAITING_SLOT ->
                                        "Prepared — waiting for a free upload slot"
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.FINISHING ->
                                        if (transfer.type == TransferType.DOWNLOAD ||
                                            transfer.type == TransferType.RESTORE
                                        ) {
                                            "Finishing download…"
                                        } else {
                                            "Finishing upload…"
                                        }
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.CONNECTING ->
                                        "Telegram is reconnecting — this file will start by itself"
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.FLOOD_WAIT ->
                                        "Telegram asked us to wait — then this file sends"
                                    runningProgressLabel(
                                        type = transfer.type,
                                        state = transfer.state,
                                        transferredBytes = transfer.transferredBytes,
                                        sizeBytes = transfer.sizeBytes,
                                        updatedAt = transfer.updatedAt,
                                        nowMillis = System.currentTimeMillis(),
                                        stage = transfer.stage
                                    ) == RunningProgressLabel.WAITING_FOR_TELEGRAM ->
                                        "Waiting for Telegram to start sending this file…"
                                    // vc259: near-end quiet upload is the
                                    // server finishing the file, not a
                                    // stall; "No recent progress" needs a
                                    // full 15 s quiet, never while moving.
                                    transfer.stage == null &&
                                        runningProgressLabel(
                                            type = transfer.type,
                                            state = transfer.state,
                                            transferredBytes = transfer.transferredBytes,
                                            sizeBytes = transfer.sizeBytes,
                                            updatedAt = transfer.updatedAt,
                                            nowMillis = System.currentTimeMillis()
                                        ) == RunningProgressLabel.FINISHING_UPLOAD ->
                                        "Finishing upload…"
                                    transfer.stage == null &&
                                        runningProgressLabel(
                                            type = transfer.type,
                                            state = transfer.state,
                                            transferredBytes = transfer.transferredBytes,
                                            sizeBytes = transfer.sizeBytes,
                                            updatedAt = transfer.updatedAt,
                                            nowMillis = System.currentTimeMillis()
                                        ) == RunningProgressLabel.NO_RECENT_PROGRESS ->
                                        "No recent progress"
                                    transfer.state == TransferState.RUNNING -> "Running"
                                    transfer.state == TransferState.PAUSED ->
                                        "Paused — tap play to continue"
                                    transfer.state == TransferState.FAILED -> "Failed"
                                    transfer.state == TransferState.COMPLETED -> "Completed"
                                    else -> "Canceled"
                                }
                            )
                            transfer.errorMessage?.let {
                                append(" · ")
                                append(it)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (transfer.state == TransferState.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        // vc273: the waiting reason in full
                        // plain words, never truncated away.
                        maxLines = if (LocalAndroidLayout.current) 3 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (primaryIcon != null && onPrimary != null) {
                    TooltipIconButton(tooltip = primaryLabel.orEmpty(), onClick = onPrimary, modifier = actions) {
                        Icon(primaryIcon, contentDescription = primaryLabel)
                    }
                }
                if (onCancel != null || onPriorityChange != null ||
                    onOpenInApp != null || onOpenWith != null ||
                    onShowInFolder != null || onDetails != null
                ) {
                    Box {
                        TooltipIconButton(tooltip = "Transfer actions", onClick = { showRowMenu = true }, modifier = actions) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Transfer actions")
                        }
                        DropdownMenu(
                            expanded = showRowMenu,
                            onDismissRequest = { showRowMenu = false }
                        ) {
                            onOpenInApp?.let { open ->
                                DropdownMenuItem(
                                    text = { Text("Open in Pranto Drive") },
                                    leadingIcon = { Icon(Icons.Filled.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showRowMenu = false
                                        open()
                                    }
                                )
                            }
                            onOpenWith?.let { openWith ->
                                DropdownMenuItem(
                                    text = { Text("Open with…") },
                                    leadingIcon = { Icon(Icons.Filled.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showRowMenu = false
                                        openWith()
                                    }
                                )
                            }
                            onShowInFolder?.let { reveal ->
                                DropdownMenuItem(
                                    text = { Text("Show in folder") },
                                    leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                    onClick = {
                                        showRowMenu = false
                                        reveal()
                                    }
                                )
                            }
                            onDetails?.let { details ->
                                DropdownMenuItem(
                                    text = { Text("Details") },
                                    onClick = {
                                        showRowMenu = false
                                        details()
                                    }
                                )
                            }
                            onMoveToTop?.let { move ->
                                DropdownMenuItem(
                                    text = { Text("Move to top") },
                                    leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                                    onClick = {
                                        showRowMenu = false
                                        move()
                                    }
                                )
                            }
                            if (onPriorityChange != null) {
                                DropdownMenuItem(
                                    text = { Text("Increase priority") },
                                    leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                                    enabled = transfer.priority < Int.MAX_VALUE,
                                    onClick = {
                                        showRowMenu = false
                                        onPriorityChange(transfer.priority + 1)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Lower priority") },
                                    leadingIcon = { Icon(Icons.Filled.ArrowDownward, contentDescription = null) },
                                    enabled = transfer.priority > Int.MIN_VALUE,
                                    onClick = {
                                        showRowMenu = false
                                        onPriorityChange(transfer.priority - 1)
                                    }
                                )
                            }
                            onCancel?.let { cancel ->
                                // This callback was passed by every section
                                // but never rendered, so a row had no cancel
                                // or remove action in its menu at all. For a
                                // terminal row (FAILED above all) the same
                                // repository call removes the record.
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (transfer.state.isTerminal) {
                                                "Remove record"
                                            } else {
                                                "Cancel transfer"
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Cancel,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showRowMenu = false
                                        cancel()
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (transfer.state == TransferState.RUNNING ||
                transfer.state == TransferState.PAUSED
            ) {
                Spacer(Modifier.height(10.dp))
                LinearWavyProgressIndicator(
                    progress = { transfer.progress },
                    amplitude = { if (transfer.state == TransferState.RUNNING) 1f else 0f },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        // vc234: the per-file percent with its own bytes
                        // beside it, never bare.
                        text = "${Formatters.percent(transfer.progress)} · " +
                            "${Formatters.bytes(transfer.transferredBytes)} of " +
                            Formatters.bytes(transfer.sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = transferRate(transfer),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
