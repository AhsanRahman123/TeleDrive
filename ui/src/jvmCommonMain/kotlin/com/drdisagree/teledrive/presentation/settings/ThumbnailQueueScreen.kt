package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.presentation.components.rememberRememberedSort

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.ThumbnailQueueItem
import com.drdisagree.teledrive.domain.repository.ThumbnailQueueSort
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.theme.space


private fun formatThumbnailQueueEta(totalSeconds: Long): String {
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

private const val THUMBNAIL_QUEUE_PAGE_SIZE = 100
private const val MAX_THUMBNAIL_ATTEMPTS = 5

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ThumbnailQueueScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    // True when a host screen (Free up space / Thumbnail manager) already
    // supplies the page header: the queue then draws no TopAppBar of its
    // own (one header layer per usage — see the verdict comment below).
    embedded: Boolean = false
) {
    val androidLayout = LocalAndroidLayout.current
    val repository = koinInject<CacheRepository>()
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var activeQueueIds by remember { mutableStateOf(emptySet<String>()) }
    var items by remember { mutableStateOf(emptyList<ThumbnailQueueItem>()) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var failedQueueIds by remember { mutableStateOf(emptySet<String>()) }
    var offset by remember { mutableStateOf(0) }
    var pendingCount by remember { mutableStateOf(0) }
    var queuePaused by remember { mutableStateOf(false) }
    var confirmCancelAll by remember { mutableStateOf(false) }
    var selectingAll by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var queueLoadError by remember { mutableStateOf<String?>(null) }
    var sortOrder by rememberRememberedSort("thumbnails.queue", ThumbnailQueueSort.OLDEST_FIRST, ThumbnailQueueSort.entries)
    var throughputFilesPerMinute by remember { mutableStateOf(0.0) }
    var rangeSelectionBase by remember { mutableStateOf(emptySet<String>()) }
    val queueListState = rememberLazyListState()
    val queueDragSelect = rememberDragSelect(
        listState = queueListState,
        onStart = { rangeSelectionBase = selectedIds },
        isSelected = { index -> items.getOrNull(index)?.fileId?.let(selectedIds::contains) == true },
        onRange = { range, shouldSelect ->
            val ids = range.mapNotNull { items.getOrNull(it)?.fileId }.toSet()
            selectedIds = if (shouldSelect) rangeSelectionBase + ids
                else rangeSelectionBase - ids
        },
        onEnd = { rangeSelectionBase = emptySet() }
    )

    LaunchedEffect(offset, sortOrder) {
        // Do not scroll an unattached LazyColumn before its first page exists. The queue page
        // is conditionally composed only when items are available; waiting for it here can
        // leave the screen displaying its default zero/empty state forever.
        var previousCount = -1
        var previousFailedCount = 0
        var previousSampleAt = 0L
        throughputFilesPerMinute = 0.0
        while (true) {
            refreshing = true
            queueLoadError = null
            try {
                // Read the durable count first. Global pause/cancel must remain available even
                // if building the detailed page (including folder paths) takes longer.
                pendingCount = repository.thumbnailQueueCount()
                failedQueueIds = repository.thumbnailQueueFailedFileIds().toSet()
                queuePaused = repository.thumbnailQueuePaused()
                activeQueueIds = repository.thumbnailQueueActiveFileIds()

                val page = repository.thumbnailQueue(
                    offset,
                    THUMBNAIL_QUEUE_PAGE_SIZE,
                    sortOrder.name
                )
                val remainingWork = (pendingCount - failedQueueIds.size).coerceAtLeast(0)

                val sampleAt = System.currentTimeMillis()
                if (queuePaused) {
                    throughputFilesPerMinute = 0.0
                } else if (previousCount >= 0 && previousSampleAt > 0L) {
                    val elapsed = (sampleAt - previousSampleAt).coerceAtLeast(1L)
                    val removed = previousCount - pendingCount
                    if (removed > 0) {
                        val sampleRate = removed * 60_000.0 / elapsed
                        throughputFilesPerMinute = if (throughputFilesPerMinute <= 0.0) {
                            sampleRate
                        } else {
                            throughputFilesPerMinute * 0.65 + sampleRate * 0.35
                        }
                    } else if (
                        pendingCount > previousCount ||
                        failedQueueIds.size != previousFailedCount
                    ) {
                        throughputFilesPerMinute = 0.0
                    }
                }
                previousCount = pendingCount
                previousFailedCount = failedQueueIds.size
                previousSampleAt = sampleAt

                if (page.isEmpty() && offset > 0) {
                    // The live queue shrank while this page was open. Move to the last valid page,
                    // including page zero when the queue has become empty.
                    offset = if (pendingCount > 0) {
                        ((pendingCount - 1) / THUMBNAIL_QUEUE_PAGE_SIZE) *
                            THUMBNAIL_QUEUE_PAGE_SIZE
                    } else {
                        0
                    }
                } else {
                    items = page
                    if (pendingCount == 0) selectedIds = emptySet()
                    if (page.isEmpty() && pendingCount > 0) {
                        queueLoadError =
                            "The queue contains $pendingCount jobs, but this page returned no rows. " +
                            "Use Select all to manage the durable jobs, or refresh the list."
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                queueLoadError = error.message ?: "Unable to load thumbnail jobs."
            } finally {
                refreshing = false
            }
            delay(1_000L)
        }
    }

    val failedSelected = selectedIds.intersect(failedQueueIds)

    if (confirmCancelAll) {
        AlertDialog(
            onDismissRequest = { confirmCancelAll = false },
            title = { Text("Cancel all thumbnail preparation?") },
            text = {
                Text(
                    "All queued and currently running thumbnail jobs will be removed. " +
                        "Existing thumbnails and original files will remain untouched."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancelAll = false
                    scope.launch {
                        repository.cancelAllThumbnailJobs()
                        selectedIds = emptySet()
                        offset = 0
                        queuePaused = false
                    }
                }) { Text("Cancel all jobs", maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelAll = false }) { Text("Keep jobs") }
            }
        )
    }

    // vc189 Note 41 redesign: the standard section pattern used by the
    // healthy sections (Transfers, Exclusions, Free up space) — a Scaffold
    // whose TopAppBar owns the status-bar inset, the back button, the title
    // and the single header action. The old hand-rolled Row put the title,
    // two subtitle lines and three action buttons in one row with no
    // insets at all: the title was squeezed into the remainder after
    // 4 x 48 dp of buttons and the whole row started at the very top of
    // the display, under the status bar. The queue counts and ETA that
    // used to be crammed under the title now sit in a summary card in the
    // content (the Free up space total-card pattern), and the scroll
    // arrows move to the shared scroll-edge pill over the scrolling
    // content (the Cache Manager / Settings pattern), keeping the same
    // animateScrollTo actions.
    //
    // Per-usage header verdict (S20/Note 43 double-header family):
    // - Standalone route (AppNavHost Route.ThumbnailQueue): this screen's
    //   TopAppBar is the ONE header — NavHost draws none.
    // - Embedded (Free up space "Queue" tab; Thumbnail manager's queue
    //   view): the HOST's TopAppBar is the one header and this screen
    //   draws NO header at all, like ThumbnailManagerScreen deliberately
    //   does under its hosts. Both hosts already own back for this state
    //   (CacheManager.navigateBackOneStep steps QUEUE -> THUMBNAILS;
    //   ThumbnailManager reports the queue as internal-back state and its
    //   AppBackHandler returns to the manager), and the queue's own back
    //   and refresh survive as labelled in-flow buttons in the sub-header
    //   row below (the S20 "Scan again" survival pattern).
    val lifted by rememberToolbarLift(scrollState)

    val refreshQueue: () -> Unit = {
        scope.launch {
            refreshing = true
            queueLoadError = null
            try {
                pendingCount = repository.thumbnailQueueCount()
                queuePaused = repository.thumbnailQueuePaused()
                failedQueueIds = repository.thumbnailQueueFailedFileIds().toSet()
                activeQueueIds = repository.thumbnailQueueActiveFileIds()
                items = repository.thumbnailQueue(
                    offset,
                    THUMBNAIL_QUEUE_PAGE_SIZE,
                    sortOrder.name
                )
                if (items.isEmpty() && pendingCount > 0) {
                    queueLoadError =
                        "The queue contains $pendingCount jobs, but this page returned no rows. " +
                        "Use Select all to manage the durable jobs."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                queueLoadError = error.message ?: "Unable to load thumbnail jobs."
            } finally {
                refreshing = false
            }
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (!embedded) {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = {
                        Text("Thumbnail queue", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        TooltipIconButton(tooltip = "Back", onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        TooltipIconButton(tooltip = "Refresh queue", onClick = refreshQueue) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh queue")
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding()
            )
        ) {
            if (embedded) {
                // No second header under the host's TopAppBar: the queue's
                // back and refresh survive here as labelled in-flow
                // buttons (S20 survival pattern), above the summary card.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = space.lg),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        Spacer(Modifier.width(space.xs))
                        Text("Back", maxLines = 1, softWrap = false)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = refreshQueue) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh queue")
                        Spacer(Modifier.width(space.xs))
                        Text("Refresh queue", maxLines = 1, softWrap = false)
                    }
                }
            }
            // Queue summary card: the counts and ETA that used to be the
            // header's squeezed subtitle lines, given the Free up space
            // total-card treatment (headline stat, then supporting lines).
            Card(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = space.lg)
                    .padding(top = space.sm)
            ) {
                Column(
                    modifier = Modifier.padding(space.lg),
                    verticalArrangement = Arrangement.spacedBy(space.xs)
                ) {
                    Text(
                        "${(pendingCount - activeQueueIds.size).coerceAtLeast(0)} waiting · " +
                            activeQueueIds.size + " generating · " + pendingCount + " total" +
                            if (queuePaused) " · Paused" else "",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = if (androidLayout) 2 else Int.MAX_VALUE
                    )
                    val remainingWork = (pendingCount - failedQueueIds.size).coerceAtLeast(0)
                    val queueEstimate = when {
                        queuePaused -> "ETA unavailable while paused"
                        remainingWork == 0 && failedQueueIds.isNotEmpty() ->
                            "${failedQueueIds.size} failed jobs need retry · ETA unavailable"
                        remainingWork == 0 -> "All queued jobs completed"
                        throughputFilesPerMinute > 0.0 -> {
                            val etaSeconds = (remainingWork * 60.0 / throughputFilesPerMinute).toLong()
                                .coerceAtLeast(1L)
                            "Recent queue reduction: ${throughputFilesPerMinute.toInt()} files/min · " +
                                "Estimated remaining: ${formatThumbnailQueueEta(etaSeconds)}"
                        }
                        else -> "Estimating completion rate…"
                    }
                    Text(
                        queueEstimate,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (androidLayout) 2 else Int.MAX_VALUE
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = space.lg, vertical = space.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Queue sorting", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Changes the list order only; generation continues in its existing priority order.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = if (androidLayout) 2 else Int.MAX_VALUE
                    )
                }
                ThumbnailQueueSortDropdown(
                    value = sortOrder,
                    onSelect = { sortOrder = it }
                )
            }

            val commandFocusRequester = rememberCollectionCommandFocusRequester()
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = space.lg, vertical = space.sm)
                        .collectionCommandShortcuts(
                            focusRequester = commandFocusRequester,
                            onSelectAll = {
                                scope.launch {
                                    selectingAll = true
                                    try {
                                        selectedIds = repository.thumbnailQueueAllFileIds().toSet()
                                    } finally {
                                        selectingAll = false
                                    }
                                }
                                true
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                if (queuePaused) {
                    Text(
                        "Queue paused. Jobs are safely retained and will continue when resumed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (activeQueueIds.isNotEmpty()) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Working on " + activeQueueIds.size +
                            " item(s) in parallel. Jobs remain queued across app restarts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (pendingCount > 0) {
                    Text(
                        "No job is currently running. Failed items stay visible here and can be retried.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // S19/Note-14 rule: the selection count stands alone
                // full-width; the actions get their own scrollable row with
                // single-line, non-wrapping labels sized to their content.
                Text(
                    selectedIds.size.toString() + " selected",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth().then(
                        if (androidLayout) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        enabled = !selectingAll && pendingCount > 0,
                        onClick = {
                            scope.launch {
                                selectingAll = true
                                try {
                                    selectedIds = repository.thumbnailQueueAllFileIds().toSet()
                                } finally {
                                    selectingAll = false
                                }
                            }
                        }
                    ) { Text(if (selectingAll) "Selecting…" else "Select all", maxLines = 1, softWrap = false) }
                    TextButton(
                        enabled = items.isNotEmpty(),
                        onClick = {
                            val pageIds = items.map { it.fileId }.toSet()
                            selectedIds = selectedIds + pageIds
                        }
                    ) { Text("Select visible page", maxLines = 1, softWrap = false) }
                    TextButton(
                        enabled = selectedIds.isNotEmpty(),
                        onClick = { selectedIds = emptySet() }
                    ) { Text("Clear selection", maxLines = 1, softWrap = false) }
                }

                Text(
                    "Select visible page selects the rows shown here. Select all selects every job in the queue.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                if (failedQueueIds.isNotEmpty()) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val failedIds = failedQueueIds.toList()
                            scope.launch {
                                repository.retryThumbnailJobs(failedIds)
                                selectedIds = selectedIds - failedIds.toSet()
                                offset = 0
                            }
                        }
                    ) {
                        Text("Retry all failed (${failedQueueIds.size})", maxLines = 1, softWrap = false)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = pendingCount > 0 || queuePaused,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                if (queuePaused) repository.resumeAllThumbnailJobs()
                                else repository.pauseAllThumbnailJobs()
                                queuePaused = repository.thumbnailQueuePaused()
                            }
                        }
                    ) { Text(if (queuePaused) "Resume all" else "Pause all", maxLines = 1, softWrap = false) }
                    OutlinedButton(
                        enabled = pendingCount > 0,
                        modifier = Modifier.weight(1f),
                        onClick = { confirmCancelAll = true }
                    ) { Text("Cancel all jobs", maxLines = 1, softWrap = false) }
                }

                Text(
                    "Pause keeps jobs for later. Cancel removes queue entries only; original files and cached previews are not deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                if (selectedIds.isNotEmpty()) {
                    Text("Actions for all " + selectedIds.size + " selected jobs", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.then(
                            if (androidLayout) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = {
                            val ids = selectedIds.toList()
                            scope.launch { repository.pauseThumbnailJobs(ids) }
                        }) { Text("Pause selected", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = {
                            val ids = selectedIds.toList()
                            scope.launch { repository.resumeThumbnailJobs(ids) }
                        }) { Text("Resume selected", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = {
                            val ids = selectedIds.toList()
                            scope.launch {
                                repository.cancelThumbnailJobs(ids)
                                selectedIds = emptySet()
                            }
                        }) { Text("Cancel selected", maxLines = 1, softWrap = false) }
                        if (failedSelected.isNotEmpty()) {
                            OutlinedButton(onClick = {
                                val ids = failedSelected.toList()
                                scope.launch {
                                    repository.retryThumbnailJobs(ids)
                                    selectedIds = selectedIds - ids.toSet()
                                }
                            }) { Text("Retry failed", maxLines = 1, softWrap = false) }
                        }
                    }
                }

                if (items.isEmpty()) {
                    Text(
                        when {
                            refreshing -> "Loading queue…"
                            queueLoadError != null -> queueLoadError!!
                            pendingCount > 0 ->
                                "There are $pendingCount durable jobs in the queue, but no rows are visible. " +
                                    "Use Select all and the batch controls above to pause, resume, or cancel them."
                            else -> "The thumbnail queue is empty."
                        },
                        color = if (queueLoadError != null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Box(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                        LazyColumn(
                            state = queueListState,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                                .then(queueDragSelect),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(items, key = { _, item -> item.fileId }) { index, item ->
                                ThumbnailQueueRow(
                                    item = item,
                                    number = offset + index + 1,
                                    selected = item.fileId in selectedIds,
                                    active = item.fileId in activeQueueIds,
                                    globallyPaused = queuePaused,
                                    onSelect = { checked ->
                                        selectedIds = if (checked) selectedIds + item.fileId
                                        else selectedIds - item.fileId
                                    },
                                    onPause = {
                                        scope.launch { repository.pauseThumbnailJobs(listOf(item.fileId)) }
                                    },
                                    onResume = {
                                        scope.launch { repository.resumeThumbnailJobs(listOf(item.fileId)) }
                                    },
                                    onCancel = {
                                        scope.launch {
                                            repository.cancelThumbnailJobs(listOf(item.fileId))
                                            selectedIds = selectedIds - item.fileId
                                        }
                                    },
                                    onRetry = {
                                        scope.launch { repository.retryThumbnailJobs(listOf(item.fileId)) }
                                    }
                                )
                            }
                        }
                        DesktopScrollEdgeControls(
                            state = queueListState,
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 2.dp)
                        )
                        DesktopVerticalScrollbar(
                            state = queueListState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Showing " + (if (items.isEmpty()) 0 else offset + 1) +
                            "–" + (offset + items.size)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = offset > 0,
                            onClick = { offset = (offset - THUMBNAIL_QUEUE_PAGE_SIZE).coerceAtLeast(0) }
                        ) { Text("Previous", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            enabled = items.size == THUMBNAIL_QUEUE_PAGE_SIZE,
                            onClick = { offset += THUMBNAIL_QUEUE_PAGE_SIZE }
                        ) { Text("Next", maxLines = 1, softWrap = false) }
                    }
                }
                }
                // The header's old scroll-to-top/bottom buttons, in their
                // standard place: the shared scroll-edge pill over the
                // scrolling content (same ScrollState, same jumps).
                DesktopScrollEdgeControls(
                    state = scrollState,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp)
                )
                DesktopVerticalScrollbar(
                    state = scrollState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun ThumbnailQueueSortDropdown(
    value: ThumbnailQueueSort,
    onSelect: (ThumbnailQueueSort) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val label = when (value) {
        ThumbnailQueueSort.OLDEST_FIRST -> "Oldest first"
        ThumbnailQueueSort.NEWEST_FIRST -> "Newest first"
        ThumbnailQueueSort.NAME_ASC -> "Name A–Z"
        ThumbnailQueueSort.NAME_DESC -> "Name Z–A"
        ThumbnailQueueSort.SOURCE_LARGEST -> "Largest file"
        ThumbnailQueueSort.SOURCE_SMALLEST -> "Smallest file"
        ThumbnailQueueSort.FAILED_FIRST -> "Failed first"
    }
    Box {
        androidx.compose.material3.OutlinedButton(onClick = { expanded = true }) {
            Text("Sort: $label", maxLines = 1, softWrap = false)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ThumbnailQueueSort.entries.forEach { option ->
                val optionLabel = when (option) {
                    ThumbnailQueueSort.OLDEST_FIRST -> "Oldest first"
                    ThumbnailQueueSort.NEWEST_FIRST -> "Newest first"
                    ThumbnailQueueSort.NAME_ASC -> "Name A–Z"
                    ThumbnailQueueSort.NAME_DESC -> "Name Z–A"
                    ThumbnailQueueSort.SOURCE_LARGEST -> "Largest file"
                    ThumbnailQueueSort.SOURCE_SMALLEST -> "Smallest file"
                    ThumbnailQueueSort.FAILED_FIRST -> "Failed first"
                }
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun ThumbnailQueueRow(
    item: ThumbnailQueueItem,
    number: Int,
    selected: Boolean,
    active: Boolean,
    globallyPaused: Boolean,
    onSelect: (Boolean) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = selected, onCheckedChange = onSelect)
            com.drdisagree.teledrive.presentation.components.NumberPill(number = number, kindLabel = "File")
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                Text(
                    Formatters.bytes(item.fileSizeBytes) + " · " +
                        item.mimeType.ifBlank { "Unknown type" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    item.folderPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
                Text(
                    when {
                        globallyPaused -> "Paused · queue paused"
                        item.isPaused -> "Paused"
                        active -> "Generating now"
                        item.attempts >= MAX_THUMBNAIL_ATTEMPTS ->
                            "Failed after " + item.attempts + " attempts"
                        item.attempts > 0 -> "Waiting to retry · attempt " + item.attempts
                        else -> "Waiting"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Queued " + Formatters.dateTime(item.queuedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.attempts >= MAX_THUMBNAIL_ATTEMPTS) {
                TextButton(onClick = onRetry) { Text("Retry", maxLines = 1, softWrap = false) }
                TextButton(onClick = onCancel) { Text("Remove", maxLines = 1, softWrap = false) }
            } else if (item.isPaused && !globallyPaused) {
                TextButton(onClick = onResume) { Text("Resume", maxLines = 1, softWrap = false) }
                TextButton(onClick = onCancel) { Text("Cancel", maxLines = 1, softWrap = false) }
            } else if (!globallyPaused) {
                TextButton(onClick = onPause) { Text("Pause", maxLines = 1, softWrap = false) }
                TextButton(onClick = onCancel) { Text("Cancel", maxLines = 1, softWrap = false) }
            } else {
                TextButton(onClick = onCancel) { Text("Cancel", maxLines = 1, softWrap = false) }
            }
        }
    }
}
