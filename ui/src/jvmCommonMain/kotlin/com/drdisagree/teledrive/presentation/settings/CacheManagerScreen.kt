package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.presentation.components.rememberRememberedSortValue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.telegram.BackupChannelInfo
import com.drdisagree.teledrive.domain.repository.CacheEntryUsage
import com.drdisagree.teledrive.domain.repository.CacheFolderUsage
import com.drdisagree.teledrive.domain.repository.CacheManagerSummary
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.honestClearMessage
import com.drdisagree.teledrive.domain.repository.nextSelectAllSelection
import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.common.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel


private fun formatCacheQueueEta(totalSeconds: Long): String {
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

private const val CACHE_MANAGER_PAGE_SIZE = 60

/**
 * vc203 Note 5: which section ("tool") of this screen an incoming
 * navigation argument opens on. The Storage settings rows pass the
 * argument through Route.CacheManager(initialFilter): "Manage cache"
 * passes "ALL" and must land on the Cache section (vc202 shipped
 * that correctly), but "Manage thumbnail cache" passes "THUMBNAIL" —
 * vc202 fed it ONLY to the Cache section's type filter while the
 * section itself always started on "CACHE", so the thumbnail row
 * landed on the Cache section instead of the Thumbnails section
 * (Pranto: "I end up in cache"). The argument now seeds the section
 * as well: THUMBNAIL -> the Thumbnails section, LOCAL_COPIES -> the
 * Copies section (the stranded-copies row passes that argument and
 * had the same latent defect), QUEUE -> the Queue section; every
 * cache-type filter value and anything unknown lands on Cache.
 */
fun cacheManagerInitialTool(initialFilter: String?): String = when (initialFilter) {
    "THUMBNAIL" -> "THUMBNAILS"
    "LOCAL_COPIES" -> "LOCAL_COPIES"
    "QUEUE" -> "QUEUE"
    else -> "CACHE"
}

/**
 * vc203 Note 5: the Cache section's type filter an incoming argument
 * seeds. Only real cache-type filters survive; a section argument
 * (LOCAL_COPIES / QUEUE) or an unknown value must not become a type
 * filter the repository cannot match — it falls back to "ALL".
 * "THUMBNAIL" stays a filter too, so switching from the Thumbnails
 * section to Cache keeps the thumbnail focus the row promised.
 */
fun cacheManagerInitialTypeFilter(initialFilter: String?): String =
    when (initialFilter) {
        "ALL", "THUMBNAIL", "PREVIEW", "STREAM", "TEMP" -> initialFilter ?: "ALL"
        else -> "ALL"
    }

/**
 * vc243: what the Free up space summary area shows. A summary that has
 * not landed yet is MEASURING (spinner + stage words) or ERROR (retry) —
 * never the initial all-zero summary rendered as fact, which is how
 * vc242 showed 0 B while the real count was still running. Once a
 * summary has landed it stays on screen through refreshes and errors
 * (last good numbers), with the measuring/error state shown beside it.
 */
enum class CacheSummaryDisplay { MEASURING, ERROR, NUMBERS }

fun cacheSummaryDisplay(
    hasSummary: Boolean,
    loading: Boolean,
    hasError: Boolean
): CacheSummaryDisplay = when {
    hasSummary -> CacheSummaryDisplay.NUMBERS
    hasError && !loading -> CacheSummaryDisplay.ERROR
    else -> CacheSummaryDisplay.MEASURING
}

/**
 * vc244: the same measuring rule for every storage header (Storage
 * Explorer, Thumbnail manager, Downloaded files, stranded copies):
 * no landed value yet = MEASURING, never default zeros as fact; a
 * landed value stays through rescans and errors.
 */
fun storageHeaderDisplay(
    hasValue: Boolean,
    loading: Boolean,
    hasError: Boolean
): CacheSummaryDisplay = cacheSummaryDisplay(hasValue, loading, hasError)

/**
 * vc244: how far the counted cache sits over the user's slider limit.
 * Thumbnails have their own limit and are not counted here, so they
 * are excluded from both sides. 0 = within the limit.
 */
fun cacheOverLimitBytes(
    totalCacheBytes: Long,
    thumbnailBytes: Long,
    limitBytes: Long
): Long = ((totalCacheBytes - thumbnailBytes) - limitBytes).coerceAtLeast(0L)

/**
 * vc244 fixer: the over-limit card (and its enforce button) shows
 * only once settings have loaded. Before that, preferences carry
 * the default 256 MB limit — enforcing against a limit the user
 * may never have chosen must never be offered.
 */
fun cacheOverLimitVisible(overBytes: Long, settingsLoading: Boolean): Boolean =
    overBytes > 0L && !settingsLoading

/**
 * vc244 fixer: what happens while transfers block enforcement,
 * per platform. Android schedules a background retry; desktop has
 * no background scheduler, so the card must not promise one.
 */
/**
 * vc263: breakdown expanded by default when any non-pile row is
 * over 50 MB — where the GBs sit is never one tap deep again.
 */
fun breakdownExpandedByDefault(
    rows: List<com.drdisagree.teledrive.domain.repository.AppDataBreakdownRow>
): Boolean = rows.any { it.bytes > 50L * 1024 * 1024 }

/**
 * vc263: gap between Android's accounting and the app's measured
 * total; significant past 5% or 100 MB, stated plainly on the page.
 */
fun androidStorageGapSignificant(platformTotal: Long, appTotal: Long): Boolean {
    val gap = platformTotal - appTotal
    return gap > 100L * 1024 * 1024 ||
        (platformTotal > 0 && gap * 20 > platformTotal)
}

/** vc263: deferred-by-transfers line for the over-limit card. */
fun cacheLimitDeferredText(unfinishedTransfers: Int): String? =
    if (unfinishedTransfers > 0) {
        "Bringing it down is waiting for $unfinishedTransfers unfinished " +
            "transfer(s) to finish — Telegram's downloaded copies are kept " +
            "until then, and the limit is enforced when they drain."
    } else {
        null
    }

fun cacheOverLimitRetryText(android: Boolean): String = if (android) {
    "while transfers are running, Telegram's downloaded copies are " +
        "kept and the cleanup retries on its own."
} else {
    "while transfers are running, Telegram's downloaded copies are " +
        "kept; bring the cache to the limit again once they finish."
}

/**
 * vc243: Check backups must be reachable independent of the storage
 * summary — it lives outside the summary-gated section and works while
 * the summary is measuring or after it failed. Only an in-flight
 * check/leave (busy/checking) disables it.
 */
fun checkBackupsEnabled(
    summaryLoading: Boolean,
    summaryHasError: Boolean,
    busy: Boolean,
    checkingBackups: Boolean
): Boolean = !busy && !checkingBackups

/**
 * vc188 Slice 8 (Option C cleanup checklist): one checklist pile.
 * Every [bytes] value comes from the single Note 5 [CacheManagerSummary]
 * snapshot — the piles are its buckets, so Σ piles == totalBytes by
 * construction and no second accounting is introduced here.
 * vc189 Note 47: every pile also carries [countLabel] — the number of
 * measured files behind its bytes, projected from that same snapshot
 * (CacheSnapshot.bucketCount over the same measured file list), so a
 * count can never disagree with the size beside it. The wording follows
 * this screen's existing conventions ("N cached entries" on folder rows,
 * the thumbnails pile's own pre-existing "N cached thumbnails"); a pile
 * with nothing in it reads "0 files" (resp. "0 cached thumbnails").
 * This screen's strings are hard-coded literals throughout (no string
 * resources are used here), so the count labels follow suit.
 */
private data class CachePile(
    val key: String,
    val name: String,
    val description: String,
    val bytes: Long,
    val countLabel: String
)

private fun cachePiles(summary: CacheManagerSummary): List<CachePile> = listOf(
    CachePile(
        key = "DOWNLOADED",
        name = "Downloaded & streamed files",
        // vc263 ruler honesty: allocated on disk, and logical
        // counting unfinished downloads at full size.
        description = "Copies Telegram kept of files you opened or played, plus working files from unfinished jobs. " +
            "${Formatters.bytes(summary.downloadedAllocatedBytes)} on disk " +
            "(${Formatters.bytes(summary.downloadedLogicalBytes)} counting unfinished downloads at full size)",
        bytes = summary.untrackedBytes,
        countLabel = "${summary.untrackedEntries} files"
    ),
    CachePile(
        key = "PREVIEW",
        name = "Preview copies",
        description = "Files fetched to view, including inside zips",
        bytes = summary.previewBytes,
        countLabel = "${summary.previewEntries} files"
    ),
    CachePile(
        key = "STREAM",
        name = "Stream cache",
        description = "Parts fetched while playing, kept for replay",
        bytes = summary.streamBytes,
        countLabel = "${summary.streamEntries} files"
    ),
    CachePile(
        key = "TEMP",
        name = "Temp files",
        description = "Working files and leftovers from stopped jobs",
        bytes = summary.tempBytes,
        countLabel = "${summary.tempEntries} files"
    ),
    CachePile(
        key = "THUMBNAIL",
        name = "Thumbnail cache",
        description = "Generated previews shown in file lists, including thumbnails inside zips",
        bytes = summary.thumbnailBytes,
        // vc191 Note 18: same universe as the Thumbnails tab — library +
        // in-zip stores — and the label says the in-zip part is included.
        countLabel = if (summary.archiveThumbnailEntries > 0) {
            "${summary.thumbnailEntries} cached thumbnails (incl. ${summary.archiveThumbnailEntries} inside zips)"
        } else {
            "${summary.thumbnailEntries} cached thumbnails"
        }
    )
).sortedByDescending { it.bytes }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CacheManagerScreen(
    onBack: () -> Unit,
    initialFilter: String = "ALL",
    modifier: Modifier = Modifier
) {
    val androidLayout = LocalAndroidLayout.current
    val repository = koinInject<CacheRepository>()
    val settingsViewModel = koinViewModel<SettingsViewModel>()
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val commandFocusRequester = rememberCollectionCommandFocusRequester()
    val snackbarHostState = remember { SnackbarHostState() }
    // vc203 Note 5: the section is seeded from the navigation
    // argument (see cacheManagerInitialTool) — the thumbnail row
    // must open on Thumbnails, not on Cache with a thumbnail filter.
    var selectedTool by remember(initialFilter) {
        mutableStateOf(cacheManagerInitialTool(initialFilter))
    }
    var thumbnailManagerHasInternalBack by remember { mutableStateOf(false) }
    var thumbnailManagerBackAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmClearAllCache by remember { mutableStateOf(false) }
    var confirmClearThumbnailCache by remember { mutableStateOf(false) }
    // Option C checklist state: UI-local tick set over the snapshot piles.
    var selectedPiles by remember { mutableStateOf(emptySet<String>()) }
    var confirmClearPile by remember { mutableStateOf<String?>(null) }
    var confirmClearSelectedPiles by remember { mutableStateOf(false) }
    // vc242: App & account data breakdown expand + row actions.
    // vc263: null = automatic (expanded when a non-pile row is
    // large); the user's tap overrides for this visit.
    var breakdownOverride by remember { mutableStateOf<Boolean?>(null) }
    var confirmClearAppData by remember { mutableStateOf<AppDataKind?>(null) }
    var confirmCompactIndex by remember { mutableStateOf(false) }
    // vc242: backup-channel leave+forget confirm flow (never automatic).
    var backupChannels by remember { mutableStateOf<List<BackupChannelInfo>?>(null) }
    var checkingBackups by remember { mutableStateOf(false) }
    // Note 6 status line data — the same permanent counter Settings shows.
    val strandedCopies by settingsViewModel.strandedUploadCopies.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()

    // vc243: null until the first measured summary lands — the page
    // shows "Measuring storage…" instead of a zero summary as fact,
    // and keeps the last good summary through refreshes and errors.
    var summary by remember { mutableStateOf<CacheManagerSummary?>(null) }
    var summaryLoading by remember { mutableStateOf(true) }
    var summaryError by remember { mutableStateOf<String?>(null) }
    var thumbnailQueueCount by remember { mutableStateOf(0) }
    var thumbnailQueueEstimate by remember { mutableStateOf("Estimating completion rate…") }
    var folderPath by remember { mutableStateOf(emptyList<CacheFolderUsage>()) }
    var folders by remember { mutableStateOf(emptyList<CacheFolderUsage>()) }
    var entries by remember { mutableStateOf(emptyList<CacheEntryUsage>()) }
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var selectedFolderIds by remember { mutableStateOf(emptySet<String>()) }
    var searchInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var typeFilter by remember(initialFilter) {
        mutableStateOf(cacheManagerInitialTypeFilter(initialFilter))
    }
    var sortOrder by rememberRememberedSortValue(
        "cacheManager", "LARGEST",
        setOf("LARGEST", "SMALLEST", "NEWEST", "OLDEST", "NAME_ASC")
    )
    var pageOffset by remember { mutableStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmUntracked by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    var rangeSelectionBase by remember { mutableStateOf(emptySet<String>()) }
    var folderRangeSelectionBase by remember { mutableStateOf(emptySet<String>()) }
    val cacheEntryListState = rememberLazyListState()
    val folderListState = rememberLazyListState()

    CollectSnackbarMessages(
        messages = settingsViewModel.messages,
        hostState = snackbarHostState
    )

    val folderId = folderPath.lastOrNull()?.id

    fun navigateBackOneStep() {
        when {
            selectedTool == "QUEUE" -> selectedTool = "THUMBNAILS"
            selectedTool == "THUMBNAILS" && thumbnailManagerHasInternalBack -> {
                thumbnailManagerBackAction?.invoke()
            }
            selectedTool != "CACHE" -> selectedTool = "CACHE"
            folderPath.isNotEmpty() -> {
                folderPath = folderPath.dropLast(1)
                pageOffset = 0
                selectedPaths = emptySet()
                selectedFolderIds = emptySet()
            }
            else -> onBack()
        }
    }

    suspend fun refreshSummary() {
        summaryLoading = true
        try {
            summary = repository.cacheManagerSummary()
            summaryError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            summaryError = "Could not measure storage just now."
        } finally {
            summaryLoading = false
        }
    }

    LaunchedEffect(selectedTool) {
        if (selectedTool != "THUMBNAILS") {
            thumbnailManagerHasInternalBack = false
            thumbnailManagerBackAction = null
        }
        if (selectedTool == "CACHE") commandFocusRequester.requestFocus()
    }
    AppBackHandler { navigateBackOneStep() }
    val folderDragSelect = rememberDragSelect(
        listState = folderListState,
        onStart = { folderRangeSelectionBase = selectedFolderIds },
        isSelected = { index ->
            folders.getOrNull(index)?.id?.let(selectedFolderIds::contains) == true
        },
        onRange = { range, shouldSelect ->
            val ids = range.mapNotNull { folders.getOrNull(it)?.id }.toSet()
            selectedFolderIds = if (shouldSelect) folderRangeSelectionBase + ids
                else folderRangeSelectionBase - ids
        },
        onEnd = { folderRangeSelectionBase = emptySet() }
    )
    val cacheEntryDragSelect = rememberDragSelect(
        listState = cacheEntryListState,
        onStart = { rangeSelectionBase = selectedPaths },
        isSelected = { index -> entries.getOrNull(index)?.path?.let(selectedPaths::contains) == true },
        onRange = { range, shouldSelect ->
            val paths = range.mapNotNull { entries.getOrNull(it)?.path }.toSet()
            selectedPaths = if (shouldSelect) rangeSelectionBase + paths
                else rangeSelectionBase - paths
        },
        onEnd = { rangeSelectionBase = emptySet() }
    )

    LaunchedEffect(folderId) {
        folderListState.scrollToItem(0)
        cacheEntryListState.scrollToItem(0)
        selectedPaths = emptySet()
        selectedFolderIds = emptySet()
    }

    LaunchedEffect(searchInput) {
        delay(300L)
        val normalized = searchInput.trim()
        if (normalized != searchQuery) {
            searchQuery = normalized
            pageOffset = 0
            selectedPaths = emptySet()
        }
    }

    LaunchedEffect(refreshKey) {
        refreshSummary()
    }

    // vc263: opening Free up space runs other-cache maintenance +
    // limit enforcement (deferred honestly while transfers run),
    // once per visit and only against the real loaded limit.
    var freeUpOpenEnforced by remember { mutableStateOf(false) }
    LaunchedEffect(settingsState.loading) {
        if (!settingsState.loading && !freeUpOpenEnforced) {
            freeUpOpenEnforced = true
            val limitBytes =
                settingsState.preferences.maxCacheSizeMb.toLong() * 1024 * 1024
            scope.launch {
                runCatching { repository.onFreeUpSpaceOpened(limitBytes) }
                refreshKey++
            }
        }
    }

    // Keep the queue estimate live on this page as well as on Thumbnail Manager
    // and View Queue. The rate is based on completed queue rows, not guessed network KB/s.
    LaunchedEffect(folderId) {
        var previousCount = -1
        var previousSampleAt = 0L
        var throughputFilesPerMinute = 0.0
        while (true) {
            val count = repository.thumbnailQueueCount()
            val paused = repository.thumbnailQueuePaused()
            val sampleAt = System.currentTimeMillis()
            if (paused) {
                throughputFilesPerMinute = 0.0
            } else if (previousCount >= 0 && previousSampleAt > 0L) {
                val elapsed = (sampleAt - previousSampleAt).coerceAtLeast(1L)
                val removed = previousCount - count
                if (removed > 0) {
                    val sampleRate = removed * 60_000.0 / elapsed
                    throughputFilesPerMinute = if (throughputFilesPerMinute <= 0.0) {
                        sampleRate
                    } else {
                        throughputFilesPerMinute * 0.65 + sampleRate * 0.35
                    }
                } else if (count > previousCount) {
                    throughputFilesPerMinute = 0.0
                }
            }
            thumbnailQueueCount = count
            thumbnailQueueEstimate = when {
                paused -> "ETA unavailable while paused"
                count == 0 -> "No thumbnail jobs pending"
                throughputFilesPerMinute > 0.0 -> {
                    val etaSeconds = (count * 60.0 / throughputFilesPerMinute)
                        .toLong().coerceAtLeast(1L)
                    "Recent queue reduction: ${throughputFilesPerMinute.toInt()} files/min · " +
                        "Estimated remaining: ${formatCacheQueueEta(etaSeconds)}"
                }
                else -> "Estimating completion rate…"
            }
            previousCount = count
            previousSampleAt = sampleAt
            delay(1_000L)
        }
    }

    LaunchedEffect(folderId, typeFilter, sortOrder, searchQuery, pageOffset, refreshKey) {
        loading = true
        try {
        folders = repository.cacheFolders(folderId, sortOrder)
        val page = repository.cacheEntries(
            folderId = folderId,
            offset = pageOffset,
            limit = CACHE_MANAGER_PAGE_SIZE + 1,
            typeFilter = typeFilter,
            searchQuery = searchQuery,
            sortOrder = sortOrder
        )
        if (page.isEmpty() && pageOffset > 0) {
            pageOffset = (pageOffset - CACHE_MANAGER_PAGE_SIZE).coerceAtLeast(0)
            loading = false
            return@LaunchedEffect
        }
        entries = if (pageOffset == 0) page.take(CACHE_MANAGER_PAGE_SIZE)
            else entries + page.take(CACHE_MANAGER_PAGE_SIZE)
        hasMore = page.size > CACHE_MANAGER_PAGE_SIZE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "Could not load cache entries just now."
        } finally {
            loading = false
        }
    }

    /**
     * Clears one checklist pile through the exact mechanism that already
     * existed for that pile before this layout — no new deletion path:
     * Preview/Stream go through the same matching-paths + removeCacheEntries
     * flow as "Remove selected", Temp through [CacheRepository.clearTemp],
     * Downloaded through [CacheRepository.clearUntrackedCache] (the old
     * "Clear other cache"), Thumbnails through the ViewModel's existing
     * clearThumbnails, and the snapshot is then re-read via refreshKey.
     */
    fun clearPile(key: String) {
        if (key == "THUMBNAIL") {
            settingsViewModel.clearThumbnails { refreshKey++ }
            return
        }
        scope.launch {
            busy = true
            try {
                // vc278 Note 50: every pile clear reports measured
                // freed/remaining — no silent or fake clears.
                val pile = summary?.let { cachePiles(it) }
                    ?.firstOrNull { it.key == key }
                val result = when (key) {
                    "PREVIEW", "STREAM" -> {
                        val paths = repository.cacheEntryPathsMatching(null, key, "")
                        if (paths.isEmpty()) {
                            com.drdisagree.teledrive.domain.repository
                                .CacheRemovalResult(remainingBytes = pile?.bytes ?: 0L)
                        } else {
                            repository.removeCacheEntries(paths)
                        }
                    }
                    "TEMP" -> repository.clearTemp()
                    "DOWNLOADED" -> repository.clearUntrackedCache()
                    else -> com.drdisagree.teledrive.domain.repository
                        .CacheRemovalResult()
                }
                val remaining = if (key == "PREVIEW" || key == "STREAM") {
                    ((pile?.bytes ?: 0L) - result.removedBytes).coerceAtLeast(0L)
                } else {
                    result.remainingBytes
                }
                message = honestClearMessage(
                    label = pile?.name ?: "Cache",
                    freedBytes = result.removedBytes,
                    remainingBytes = remaining,
                    skippedReason = result.skippedReason ?: result.note,
                    formatBytes = Formatters::bytes
                )
                selectedPiles = selectedPiles - key
                pageOffset = 0
                refreshKey++
            } finally {
                busy = false
            }
        }
    }

    fun sortLabel(): String = when (sortOrder) {
        "SMALLEST" -> "Smallest first"
        "NEWEST" -> "Recently used"
        "OLDEST" -> "Least recently used"
        "NAME_ASC" -> "Name"
        else -> "Largest first"
    }

    // The checklist piles for the sticky bar, derived from the same snapshot.
    val piles = summary?.let { cachePiles(it) } ?: emptyList()
    val selectedPileBytes = piles.filter { it.key in selectedPiles }.sumOf { it.bytes }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        bottomBar = {
            // Option C sticky bar: always visible on the Cache section,
            // showing the ticked piles and the one Clear selected action.
            if (selectedTool == "CACHE") {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            // vc202 (report 79, note 6): the app is
                            // edge-to-edge and the Scaffold bottomBar slot
                            // gets no navigation-bar inset of its own, so
                            // this bar rendered under the Android
                            // navigation bar and "Clear selected" could
                            // not be tapped. Same fix the Files screen's
                            // bottom bars already use.
                            .navigationBarsPadding()
                            .padding(horizontal = space.lg, vertical = space.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (summary == null) {
                                // vc243: no zero-as-fact in the sticky bar either.
                                Text(
                                    if (summaryError != null && !summaryLoading) {
                                        "Storage not measured yet"
                                    } else {
                                        "Measuring storage…"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            } else {
                                Text(
                                    "${selectedPiles.size} piles selected",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    "${Formatters.bytes(selectedPileBytes)} will be freed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            enabled = selectedPiles.isNotEmpty() && !busy,
                            onClick = { confirmClearSelectedPiles = true }
                        ) { Text("Clear selected") }
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text("Free up space") },
                navigationIcon = {
                    TooltipIconButton(tooltip = "Back", onClick = ::navigateBackOneStep) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedTool == "CACHE") {
                        TooltipIconButton(tooltip = "Refresh cache inventory", onClick = {
                            pageOffset = 0
                            entries = emptyList()
                            refreshKey++
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh cache inventory")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding()
            )
        ) {
            // Option C: one switch at the top across the four sections.
            // Same selectedTool values and tap behaviour as the old chips.
            // vc278 guardian: all four segments fit the phone width
            // inside the same 18dp inset as the cards below — the old
            // horizontally scrolling row ran Copies/Queue off the
            // right edge. Unequal weights give "Thumbnails" its label
            // width (no check icon eating it) without truncating.
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                listOf(
                    Triple("CACHE", "Cache", 0.82f),
                    Triple("THUMBNAILS", "Thumbnails", 1.38f),
                    Triple("LOCAL_COPIES", "Copies", 0.90f),
                    Triple("QUEUE", "Queue", 0.90f)
                ).forEachIndexed { index, (tool, label, weight) ->
                    SegmentedButton(
                        selected = selectedTool == tool,
                        onClick = { selectedTool = tool },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = 4),
                        icon = {},
                        label = {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        modifier = Modifier.weight(weight)
                    )
                }
            }
            when (selectedTool) {
                // vc202 (note 6): the other tabs have no bottom bar, so
                // their content gets the navigation-bar inset directly —
                // the last rows must never sit under the Android
                // navigation bar on any tab of this screen.
                "LOCAL_COPIES" -> LocalCopyInventoryScreen(
                    modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()
                )
                "THUMBNAILS" -> ThumbnailManagerScreen(
                    onBack = { selectedTool = "CACHE" },
                    modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                    onInternalBackStateChange = { canGoBack, action ->
                        thumbnailManagerHasInternalBack = canGoBack
                        thumbnailManagerBackAction = action.takeIf { canGoBack }
                    }
                )
                "QUEUE" -> ThumbnailQueueScreen(
                    onBack = { selectedTool = "THUMBNAILS" },
                    modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                    embedded = true
                )
                else -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                            .collectionCommandShortcuts(
                                focusRequester = commandFocusRequester,
                                onSelectAll = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            val paths = repository.cacheEntryPathsMatching(
                                                folderId, typeFilter, searchQuery
                                            ).toMutableSet()
                                            if (folderId == null) {
                                                folders.forEach { folder ->
                                                    paths += repository.cacheEntryPathsInFolderTree(
                                                        folder.id, typeFilter, searchQuery
                                                    )
                                                }
                                            }
                                            selectedPaths = paths
                                            selectedFolderIds = folders.map { it.id }.toSet()
                                        } finally {
                                            busy = false
                                        }
                                    }
                                    true
                                }
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
            // Option C total: the single Note 5 snapshot total. The piles
            // below are that snapshot's buckets, so they add up to it.
            // vc191 Note 18: the headline is now piles + the non-cache
            // remainder measured in the same pass, so it reconciles with
            // Android App info. The remainder lines live inside this same
            // card as text only — no new card, no Clear action for them:
            // the app and its account data are not cache.
            // vc243: measuring and error are first-class states. The
            // numbers card (and the piles below) render only from a
            // landed summary; a refresh keeps the last good numbers
            // with a measuring line beside them.
            when (cacheSummaryDisplay(summary != null, summaryLoading, summaryError != null)) {
                CacheSummaryDisplay.MEASURING -> Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.width(20.dp).height(20.dp))
                            Spacer(Modifier.width(space.sm))
                            Text(
                                "Measuring storage…",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            "Counting every cache pile and app data file. " +
                                "The numbers appear when the count finishes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(
                            Modifier.fillMaxWidth().height(14.dp).background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(6.dp)
                            )
                        )
                        Box(
                            Modifier.fillMaxWidth(0.6f).height(14.dp).background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(6.dp)
                            )
                        )
                    }
                }
                CacheSummaryDisplay.ERROR -> Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Storage could not be measured",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            summaryError ?: "Could not measure storage just now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { refreshKey++ }) { Text("Retry") }
                    }
                }
                CacheSummaryDisplay.NUMBERS -> summary?.let { summary ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (summaryLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.width(16.dp).height(16.dp))
                            Spacer(Modifier.width(space.sm))
                            Text(
                                "Measuring storage… showing the last measured numbers",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (summaryError != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "$summaryError Showing the last measured numbers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { refreshKey++ }) { Text("Retry") }
                        }
                    }
                    Text(
                        "${Formatters.bytes(summary.totalOnPhoneBytes)} on this phone",
                        style = MaterialTheme.typography.headlineSmall,
                        // vc278 integrator: end padding so the
                        // scroll-edge pill never covers the
                        // headline (screenshot proof).
                        modifier = Modifier.padding(end = 104.dp)
                    )
                    Text(
                        // vc263: "cache" means everything clearable —
                        // piles plus other-cache and code-cache rows.
                        "${Formatters.bytes(summary.clearableCacheBytes)} of it is cache you can clear here " +
                            "(${Formatters.bytes(summary.totalBytes)} in the piles below, " +
                            "${Formatters.bytes(summary.otherCacheBytes)} other cache, " +
                            "${Formatters.bytes(summary.codeCacheBytes)} code cache), " +
                            "across ${summary.previewEntries + summary.streamEntries + summary.tempEntries + summary.thumbnailEntries + summary.untrackedEntries} files " +
                            "(${summary.entryCount} of them tracked in the index" +
                            (if (summary.staleIndexRows > 0) {
                                "; ${summary.staleIndexRows} old index records point at files already gone and take no space"
                            } else {
                                ""
                            }) +
                            "). The rest is the app itself and its account data, " +
                            "shown below. Android Settings → Apps → Pranto Drive → Storage & cache shows " +
                            "this same total, split into app, data and cache below." +
                            (if (summary.partial) {
                                " Part of the storage could not be read just now, so these numbers are a floor, not the whole count."
                            } else {
                                ""
                            }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "App itself: ${Formatters.bytes(summary.appItselfBytes)} — the installed app. Not cache, not cleared here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "App & account data: ${Formatters.bytes(summary.appDataBytes)} — everything else the app " +
                            "keeps on this phone. The breakdown below names every part of it; the rows add up " +
                            "to that number exactly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // vc263: Android's own number beside ours. Its
                    // app + data + cache parts sum to the headline on
                    // the face of the card; vc278 guardian: no separate
                    // difference figure — it never reconciled against
                    // the rounded parts shown.
                    val platform = summary.platformStats
                    if (platform != null) {
                        val gap = platform.totalBytes - summary.measuredTotalBytes
                        Text(
                            "Android counts ${Formatters.bytes(platform.totalBytes)} for this app " +
                                "(app ${Formatters.bytes(platform.appBytes)}, data " +
                                "${Formatters.bytes(platform.dataBytes)}, cache " +
                                "${Formatters.bytes(platform.cacheBytes)}). " +
                                when {
                                    androidStorageGapSignificant(
                                        platform.totalBytes, summary.measuredTotalBytes
                                    ) -> "That is more than counted here — " +
                                        "compiled code and files the app cannot read. " +
                                        "The breakdown below names everything the app can see."
                                    gap > 0L -> "Compiled code and files the app " +
                                        "cannot read make up the rest."
                                    gap < 0L -> "Counted here is a little more — " +
                                        "folder structure Android attributes differently."
                                    else -> "The two counts agree."
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (androidStorageGapSignificant(
                                    platform.totalBytes, summary.measuredTotalBytes
                                )
                            ) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    } else if (androidLayout) {
                        Text(
                            "Android's own storage count could not be read just now, " +
                                "so there is no cross-check number this visit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.strandedLocalCopyCount > 0) {
                        Text(
                            "${summary.strandedLocalCopyCount} local cop" +
                                (if (summary.strandedLocalCopyCount == 1) "y" else "ies") +
                                " (${Formatters.bytes(summary.strandedLocalCopyBytes)}) " +
                                "finished uploading or sat over a week — confirmed " +
                                "upload copies clear on their own; the rest are " +
                                "listed in Copies for you to clear.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val showAppDataBreakdown = breakdownOverride
                        ?: breakdownExpandedByDefault(summary.appDataBreakdown)
                    TextButton(onClick = { breakdownOverride = !showAppDataBreakdown }) {
                        Text(if (showAppDataBreakdown) "Hide breakdown" else "Show breakdown")
                    }
                    if (showAppDataBreakdown) {
                        summary.appDataBreakdown.forEach { row ->
                            val (rowName, rowDescription) = appDataRowText(row.kind)
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = space.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rowName, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        rowDescription,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "${row.entries} files",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    Formatters.bytes(row.bytes),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                                when (row.kind) {
                                    AppDataKind.OTHER_CACHE, AppDataKind.CODE_CACHE -> {
                                        Spacer(Modifier.width(space.sm))
                                        TextButton(
                                            enabled = row.bytes > 0L && !busy,
                                            onClick = { confirmClearAppData = row.kind }
                                        ) { Text("Clear") }
                                    }
                                    AppDataKind.DRIVE_INDEX -> {
                                        Spacer(Modifier.width(space.sm))
                                        TextButton(
                                            enabled = !busy,
                                            onClick = { confirmCompactIndex = true }
                                        ) { Text("Compact") }
                                    }
                                    // vc243: Check backups lives in its own
                                    // card outside this summary-gated
                                    // breakdown, reachable while measuring
                                    // or after a measuring error.
                                    AppDataKind.TELEGRAM_DATABASE -> Unit
                                    AppDataKind.LOCAL_COPIES -> {
                                        Spacer(Modifier.width(space.sm))
                                        TextButton(onClick = { selectedTool = "LOCAL_COPIES" }) {
                                            Text("Open")
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        }
                        if (summary.appDataBreakdown.isEmpty()) {
                            Text(
                                "No app & account data was measured on this phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
                }
            }

            // vc244: honest over-limit state. When the counted cache
            // (thumbnails excluded — own limit) sits over the slider
            // limit, say so with the numbers and offer the clear action
            // here, instead of implying the limit already holds.
            summary?.let { landed ->
                val limitBytes =
                    settingsState.preferences.maxCacheSizeMb.toLong() * 1024 * 1024
                val overBytes = cacheOverLimitBytes(
                    landed.totalBytes, landed.thumbnailBytes, limitBytes
                )
                // Never against the pre-load default limit: the card
                // and its enforce button wait for real preferences.
                if (cacheOverLimitVisible(overBytes, settingsState.loading)) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Cache is over your limit",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                "Counted cache is " +
                                    Formatters.bytes(landed.totalBytes - landed.thumbnailBytes) +
                                    ", which is " + Formatters.bytes(overBytes) +
                                    " over your " + Formatters.bytes(limitBytes) +
                                    " limit. Thumbnails (" +
                                    Formatters.bytes(landed.thumbnailBytes) +
                                    ") have their own limit and are not counted here. " +
                                    "Bringing it down removes the oldest copies first; " +
                                    cacheOverLimitRetryText(androidLayout) +
                                    (cacheLimitDeferredText(landed.unfinishedTransfers)
                                        ?.let { " $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        busy = true
                                        settingsViewModel.enforceCacheLimitNow(limitBytes, userInitiated = true) {
                                            busy = false
                                            refreshKey++
                                        }
                                    }
                                ) { Text("Bring cache to limit", maxLines = 1) }
                                OutlinedButton(
                                    enabled = !busy,
                                    onClick = { confirmUntracked = true }
                                ) { Text("Clear downloaded", maxLines = 1) }
                            }
                        }
                    }
                }
            }

            // vc243: backup channels are reachable independent of the
            // storage summary — this card is outside the summary-gated
            // section above and its button works while measuring and
            // after a measuring error (the vc242 screenshot had it
            // buried in the breakdown behind a summary that never
            // landed).
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Backup channels", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Hidden Backup 1/2/3 channels keep their full message history " +
                            "in the Telegram database on this phone. Check which ones " +
                            "this account is in; leaving is confirmed with the list " +
                            "first and never touches your drives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            enabled = checkBackupsEnabled(
                                summaryLoading = summaryLoading,
                                summaryHasError = summaryError != null,
                                busy = busy,
                                checkingBackups = checkingBackups
                            ),
                            onClick = {
                                scope.launch {
                                    checkingBackups = true
                                    try {
                                        val found = repository.listBackupChannels()
                                        if (found.isEmpty()) {
                                            message = "No backup channels found for this account."
                                        } else {
                                            backupChannels = found
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        message = "Could not check backup channels just now."
                                    } finally {
                                        checkingBackups = false
                                    }
                                }
                            }
                        ) { Text(if (checkingBackups) "Checking…" else "Check backups") }
                        if (checkingBackups) {
                            Spacer(Modifier.width(space.sm))
                            CircularProgressIndicator(Modifier.width(16.dp).height(16.dp))
                        }
                    }
                }
            }

            if (summary != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Largest first", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton(
                    onClick = {
                        selectedPiles = nextSelectAllSelection(
                            selectedPiles,
                            piles.map { it.key }.toSet(),
                            piles.size
                        )
                    }
                ) { Text(if (selectedPiles.size == piles.size && piles.isNotEmpty()) "Select none" else "Select all") }
            }

            // Option C checklist: one row per pile, largest first, each with
            // its own size from the snapshot and its own Clear action.
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    piles.forEachIndexed { index, pile ->
                        if (index > 0) HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .toggleable(
                                    value = pile.key in selectedPiles,
                                    role = Role.Checkbox,
                                    onValueChange = { checked ->
                                        selectedPiles = if (checked) selectedPiles + pile.key
                                            else selectedPiles - pile.key
                                    }
                                )
                                .padding(vertical = space.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = pile.key in selectedPiles, onCheckedChange = null)
                            Spacer(Modifier.width(space.sm))
                            Column(Modifier.weight(1f)) {
                                Text(pile.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    pile.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                // vc189 Note 47: the count sits on the
                                // subtitle line under the description (the
                                // slot the thumbnails pile already used),
                                // NOT beside the size text on the right —
                                // so size + count never compete for the
                                // row's width and no label is squeezed
                                // into truncation (Note 14).
                                Text(
                                    pile.countLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                Formatters.bytes(pile.bytes),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1
                            )
                            Spacer(Modifier.width(space.sm))
                            TextButton(
                                enabled = pile.bytes > 0L && !busy,
                                onClick = {
                                    // Thumbnails and Downloaded keep their
                                    // existing dedicated confirmations; the
                                    // rest share the per-pile one below.
                                    when (pile.key) {
                                        "THUMBNAIL" -> confirmClearThumbnailCache = true
                                        "DOWNLOADED" -> confirmUntracked = true
                                        else -> confirmClearPile = pile.key
                                    }
                                }
                            ) { Text("Clear") }
                        }
                    }
                }
            }

            Text(
                "Unticked piles stay. Original files in their real place, Telegram cloud files, " +
                    "Downloads and Available Offline files are never in this list and are never deleted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = { confirmClearAllCache = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Clear all cache") }
            }

            // Note 6 status line: one line, no file list. The button appears
            // only when leftovers exist and opens the Copies section, whose
            // existing consent flow is the clear action for app copies.
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        strandedCopies?.let { "Copies left after upload: ${it.count}" }
                            ?: "Copies left after upload: counting…",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        when {
                            strandedCopies == null ->
                                "Counting copies left after upload…"
                            strandedCopies!!.count > 0 ->
                                "${Formatters.bytes(strandedCopies!!.measuredBytes)} left over. Copies are deleted " +
                                    "automatically after each upload — this should be 0. Originals are never touched."
                            else ->
                                "Copies are deleted automatically after each upload — nothing is left over. " +
                                    "Originals are never touched."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if ((strandedCopies?.count ?: 0) > 0) {
                        OutlinedButton(onClick = { selectedTool = "LOCAL_COPIES" }) {
                            Text("Review and clear app copies only")
                        }
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // vc189 Note 14: headers wrap instead of clipping.
                        Text("Thumbnail preparation queue", style = MaterialTheme.typography.labelMedium, maxLines = 2)
                        Text(
                            "$thumbnailQueueCount queued + running",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2
                        )
                        Text(
                            thumbnailQueueEstimate,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { selectedTool = "QUEUE" }) { Text("View queue") }
                }
            }

            Text(
                "Individual files",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Search, filter by type, sort and browse by folder to pick individual cached files.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = searchInput,
                onValueChange = { searchInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Search cached files") }
            )

            Row(
                modifier = Modifier.then(if (androidLayout) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL", "THUMBNAIL", "PREVIEW", "STREAM", "TEMP").forEach { filter ->
                    FilterChip(
                        selected = typeFilter == filter,
                        onClick = {
                            typeFilter = filter
                            pageOffset = 0
                            selectedPaths = emptySet()
                        },
                        label = { Text(if (filter == "ALL") "All types" else filter.lowercase().replaceFirstChar { it.uppercase() }, maxLines = if (androidLayout) 1 else Int.MAX_VALUE, softWrap = !androidLayout) }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sort: ${sortLabel()}", modifier = Modifier.weight(1f), maxLines = if (androidLayout) 1 else Int.MAX_VALUE, overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip)
                TextButton(onClick = {
                    sortOrder = when (sortOrder) {
                        "LARGEST" -> "SMALLEST"
                        "SMALLEST" -> "NEWEST"
                        "NEWEST" -> "OLDEST"
                        "OLDEST" -> "NAME_ASC"
                        else -> "LARGEST"
                    }
                    pageOffset = 0
                }) { Text("Change") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (folderPath.isEmpty()) "All cache folders" else folderPath.joinToString("  ›  ") { it.name },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = if (androidLayout) 1 else Int.MAX_VALUE,
                    overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip
                )
                if (folderPath.isNotEmpty()) {
                    TextButton(onClick = { folderPath = folderPath.dropLast(1); pageOffset = 0 }) {
                        Text("Up")
                    }
                }
            }

            if (folders.isNotEmpty()) {
                Text("Folders", style = MaterialTheme.typography.titleMedium)
                Box(modifier = Modifier.fillMaxWidth().height(280.dp)) {
                    LazyColumn(
                        state = folderListState,
                        modifier = Modifier.fillMaxSize().then(folderDragSelect),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(folders, key = { _, folder -> folder.id }) { index, folder ->
                            Card {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        folderPath = folderPath + folder
                                        pageOffset = 0
                                        selectedPaths = emptySet()
                                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = folder.id in selectedFolderIds,
                                        onCheckedChange = { checked ->
                                            selectedFolderIds = if (checked) selectedFolderIds + folder.id
                                                else selectedFolderIds - folder.id
                                        }
                                    )
                                    com.drdisagree.teledrive.presentation.components.NumberPill(number = index + 1, kindLabel = "Folder")
                                    Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = if (androidLayout) 1 else Int.MAX_VALUE, overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip)
                                        Text(
                                            "${folder.entryCount} cached entries · ${Formatters.bytes(folder.totalBytes)} including subfolders",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = if (androidLayout) 2 else Int.MAX_VALUE,
                                            overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip
                                        )
                                    }
                                    TextButton(onClick = {
                                        folderPath = folderPath + folder
                                        pageOffset = 0
                                        selectedPaths = emptySet()
                                    }) { Text("Open") }
                                }
                            }
                        }
                    }
                    DesktopScrollEdgeControls(
                        state = folderListState,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 2.dp)
                    )
                    DesktopVerticalScrollbar(
                        state = folderListState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }

            Column {
                Text(
                    "${selectedPaths.size} entries · ${selectedFolderIds.size} folders selected",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = if (androidLayout) 1 else Int.MAX_VALUE,
                    overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip
                )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    enabled = !loading && (entries.isNotEmpty() || folders.isNotEmpty()),
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                val paths = repository.cacheEntryPathsMatching(
                                    folderId, typeFilter, searchQuery
                                ).toMutableSet()
                                if (folderId == null) {
                                    folders.forEach { folder ->
                                        paths += repository.cacheEntryPathsInFolderTree(folder.id, typeFilter, searchQuery)
                                    }
                                }
                                selectedPaths = paths
                                selectedFolderIds = emptySet()
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Select matching", maxLines = 1) }
                TextButton(
                    enabled = entries.isNotEmpty(),
                    onClick = { selectedPaths = selectedPaths + entries.map { it.path } }
                ) { Text("Select visible", maxLines = 1) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    enabled = folders.isNotEmpty(),
                    onClick = { selectedFolderIds = selectedFolderIds + folders.map { it.id } }
                ) { Text("Select folders", maxLines = 1) }
                TextButton(
                    enabled = selectedPaths.isNotEmpty() || selectedFolderIds.isNotEmpty(),
                    onClick = {
                        selectedPaths = emptySet()
                        selectedFolderIds = emptySet()
                    }
                ) { Text("Clear", maxLines = 1) }
            }
            }

            if (selectedPaths.isNotEmpty() || selectedFolderIds.isNotEmpty()) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { confirmRemove = true }
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Remove selected cache")
                }
            }

            if (message.isNotBlank()) {
                Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }

            Text("Cache entries", style = MaterialTheme.typography.titleMedium)
            if (loading) {
                CircularProgressIndicator()
            } else if (entries.isEmpty()) {
                Text("No indexed cache entries in this folder match the current filters.")
            } else {
                Box(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    LazyColumn(
                        state = cacheEntryListState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                            .then(cacheEntryDragSelect),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(entries, key = { _, entry -> entry.path }) { index, entry ->
                            CacheEntryRow(
                                entry = entry,
                                number = folders.size + index + 1,
                                selected = entry.path in selectedPaths,
                                onSelected = { checked ->
                                    selectedPaths = if (checked) selectedPaths + entry.path
                                        else selectedPaths - entry.path
                                }
                            )
                        }
                        if (hasMore) {
                            item {
                                OutlinedButton(
                                    enabled = !loading,
                                    onClick = { pageOffset += CACHE_MANAGER_PAGE_SIZE }
                                ) { Text("Load more") }
                            }
                        }
                    }
                    DesktopScrollEdgeControls(
                        state = cacheEntryListState,
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 2.dp)
                    )
                    DesktopVerticalScrollbar(
                        state = cacheEntryListState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }

            // The old "Other app-managed cache" card is gone: those bytes are
            // the checklist's Downloaded pile above, with the same Clear
            // action and confirmation (confirmUntracked).
            Spacer(Modifier.height(24.dp))
                    }
                    DesktopScrollEdgeControls(
                        state = scrollState,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp)
                    )
                    DesktopVerticalScrollbar(
                        state = scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }
        }
    }

    if (confirmClearAllCache) {
        AlertDialog(
            onDismissRequest = { confirmClearAllCache = false },
            title = { Text("Clear all app cache?") },
            text = {
                Text("This clears preview copies, stream cache, temp files and Telegram-managed downloads. Thumbnails are cleared separately with their own Clear. It never deletes originals in their real place, Telegram cloud files, Downloads or Available Offline files. A cleared file downloads again only when you open it.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmClearAllCache = false
                    settingsViewModel.clearCache { refreshKey++ }
                }) { Text("Clear all cache") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAllCache = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmClearThumbnailCache) {
        AlertDialog(
            onDismissRequest = { confirmClearThumbnailCache = false },
            title = { Text("Clear thumbnail cache?") },
            text = {
                Text("This removes generated thumbnail previews only. It never deletes the original media, Telegram cloud files, Downloads or Available Offline files, and it does not cancel queued thumbnail jobs. Thumbnails are generated again when needed while browsing.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmClearThumbnailCache = false
                    settingsViewModel.clearThumbnails { refreshKey++ }
                }) { Text("Clear thumbnails") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearThumbnailCache = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove selected cache?") },
            text = {
                Text("Only the selected cache entries and the contents of selected folders will be removed. It never deletes originals in their real place, Telegram cloud files, Downloads or Available Offline files. A removed file downloads again only when you open it.")
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmRemove = false
                        scope.launch {
                            busy = true
                            try {
                                val paths = selectedPaths.toMutableSet()
                                selectedFolderIds.forEach { id ->
                                    paths += repository.cacheEntryPathsInFolderTree(id, typeFilter, "")
                                }
                                val result = repository.removeCacheEntries(paths.toList())
                                selectedPaths = emptySet()
                                selectedFolderIds = emptySet()
                                message = "Removed ${result.removedEntries} entries · ${Formatters.bytes(result.removedBytes)}"
                                pageOffset = 0
                                refreshKey++
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Remove selected") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmUntracked) {
        AlertDialog(
            onDismissRequest = { confirmUntracked = false },
            title = { Text("Clear downloaded & streamed files?") },
            text = {
                Text("This removes temporary working files and Telegram-managed downloaded cache. Wait until active downloads and transfers finish first. It never deletes originals in their real place, Telegram cloud files, Downloads, Available Offline files or thumbnail previews. A cleared file downloads again only when you open it.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmUntracked = false
                    scope.launch {
                        busy = true
                        try {
                            val result = repository.clearUntrackedCache()
                            message = result.skippedReason
                                ?: ("Downloaded & streamed files cleared · freed " +
                                    Formatters.bytes(result.removedBytes) +
                                    (result.note?.let { " $it" } ?: ""))
                            // Summary + Manage cache + entries re-read
                            // together; last good numbers stay while
                            // measuring (vc243).
                            refreshKey++
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Clear downloaded", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUntracked = false }) { Text("Cancel") }
            }
        )
    }

    confirmClearAppData?.let { kind ->
        val (rowName, _) = appDataRowText(kind)
        AlertDialog(
            onDismissRequest = { confirmClearAppData = null },
            title = { Text("Clear $rowName?") },
            text = {
                Text(
                    if (kind == AppDataKind.CODE_CACHE) {
                        "This clears compiled code Android kept to start the app faster. " +
                            "Android makes it again as needed. Nothing of yours is deleted."
                    } else {
                        "This clears small working caches (upload and archive thumbnails, " +
                            "backup staging, image cache). They are made again when needed. " +
                            "Upload thumbnails stay while a transfer is running. " +
                            "Nothing of yours is deleted."
                    }
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmClearAppData = null
                        scope.launch {
                            busy = true
                            try {
                                val result = repository.clearAppDataCache(kind)
                                message = "Cleared $rowName · freed ${Formatters.bytes(result.removedBytes)}" +
                                    (result.note?.let { " $it" } ?: "")
                                refreshKey++
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAppData = null }) { Text("Cancel") }
            }
        )
    }

    if (confirmCompactIndex) {
        AlertDialog(
            onDismissRequest = { confirmCompactIndex = false },
            title = { Text("Compact Pranto Drive index?") },
            text = {
                Text(
                    "This gives back the empty space inside the app's index file. " +
                        "Your files, folders and history stay exactly as they are. " +
                        "It runs only while no transfer is running."
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmCompactIndex = false
                        scope.launch {
                            busy = true
                            try {
                                val result = repository.compactDriveIndex()
                                message = result.skippedReason
                                    ?: "Index compacted · freed ${Formatters.bytes(result.freedBytes)}"
                                refreshKey++
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Compact") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCompactIndex = false }) { Text("Cancel") }
            }
        )
    }

    backupChannels?.let { channels ->
        AlertDialog(
            onDismissRequest = { backupChannels = null },
            title = { Text("Leave backup channels on this account?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "These hidden backup channels keep their full message history " +
                            "inside the Telegram database on this phone, even though the " +
                            "app never reads them. That history is a big part of the " +
                            "database size on this phone."
                    )
                    channels.forEach { channel ->
                        Text(
                            "• ${channel.title} (${channel.memberCount} members, " +
                                "${channel.administratorCount} admins)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        "Leaving removes only this account from them and forgets their " +
                            "history on this phone. The channels, their files and the " +
                            "other admins stay exactly as they are, and backups keep " +
                            "working for them. This account will no longer see the " +
                            "backups; another admin can add it back any time. Your " +
                            "drives are not touched. Nothing happens until you tap Leave."
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        val ids = channels.map { it.chatId }
                        backupChannels = null
                        scope.launch {
                            busy = true
                            try {
                                val result = repository.leaveBackupChannels(ids)
                                message = when {
                                    result.leftCount == 0 ->
                                        "No backup channel was left — nothing changed."
                                    result.databaseFreedBytes > 0L ->
                                        "Left ${result.leftCount} backup channels · database " +
                                            "freed ${Formatters.bytes(result.databaseFreedBytes)}"
                                    else ->
                                        "Left ${result.leftCount} backup channels · their " +
                                            "history is forgotten; the database file may " +
                                            "shrink on a later pass."
                                }
                                refreshKey++
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Leave") }
            },
            dismissButton = {
                TextButton(onClick = { backupChannels = null }) { Text("Cancel") }
            }
        )
    }

    confirmClearPile?.let { pileKey ->
        val pile = piles.firstOrNull { it.key == pileKey }
        AlertDialog(
            onDismissRequest = { confirmClearPile = null },
            title = { Text("Clear ${pile?.name ?: "cache"}?") },
            text = {
                Text(
                    "This clears ${pile?.name?.lowercase() ?: "this cache"} (${Formatters.bytes(pile?.bytes ?: 0L)}). " +
                        "It never deletes originals in their real place, Telegram cloud files, Downloads or " +
                        "Available Offline files. A cleared file downloads again only when you open it."
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmClearPile = null
                        pileKey.let { clearPile(it) }
                    }
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearPile = null }) { Text("Cancel") }
            }
        )
    }

    if (confirmClearSelectedPiles) {
        AlertDialog(
            onDismissRequest = { confirmClearSelectedPiles = false },
            title = { Text("Clear selected piles?") },
            text = {
                Text(
                    "This clears the ${selectedPiles.size} ticked piles (${Formatters.bytes(selectedPileBytes)}). " +
                        "Unticked piles stay. If Downloaded & streamed files is ticked, wait until active downloads " +
                        "and transfers finish first. It never deletes originals in their real place, Telegram cloud files, " +
                        "Downloads or Available Offline files. A cleared file downloads again only when you open it."
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmClearSelectedPiles = false
                        // Snapshot the tick set: clearPile unticks as it goes.
                        val keys = selectedPiles.toList()
                        keys.forEach { clearPile(it) }
                        selectedPiles = emptySet()
                    }
                ) { Text("Clear selected") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSelectedPiles = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * vc242 breakdown row wording: every row says plainly whether it can be
 * cleared and why not when it cannot. The Telegram database row is the
 * honest sentence from the audit — no shrink is promised that the
 * bundled TDLib has not proven.
 */
internal fun appDataRowText(kind: AppDataKind): Pair<String, String> = when (kind) {
    AppDataKind.TELEGRAM_DATABASE -> "Telegram database" to
        "Telegram's message database and its folder structure — grows with your " +
            "drives and with hidden backup channels. It is never deleted; Check " +
            "backups above can leave those channels on this account and forget " +
            "their history here."
    AppDataKind.DRIVE_INDEX -> "Pranto Drive index" to
        "The app's own list of your files and folders. Compact gives back its empty space."
    AppDataKind.LOCAL_COPIES -> "Local copies" to
        "Copies of files kept on this phone for upload. Open Copies to check " +
            "or remove them — originals in their real place are never touched."
    AppDataKind.IMPORTS_NOTES -> "Imports and notes" to
        "Staged imports and your notes. Not cache."
    AppDataKind.OTHER_CACHE -> "Other cache" to
        "Working caches outside the piles: archive and edited-image previews, " +
            "upload thumbnails, backup staging, image cache, loose temp files " +
            "and external cache. Safe to clear."
    AppDataKind.CODE_CACHE -> "Code cache" to
        "Compiled code Android keeps to start the app faster. Android makes it again. Safe to clear."
    AppDataKind.EXTERNAL_APP_FILES -> "External app files" to
        "Files the app keeps in Android/data and Android/media. Not cleared here."
    AppDataKind.SETTINGS_KEYS -> "Settings and keys" to
        "Your settings and wrapped keys. Never cleared here."
    AppDataKind.OTHER -> "Other" to
        "Everything else under the app's data. Not cleared here."
}

@Composable
private fun CacheEntryRow(
    entry: CacheEntryUsage,
    number: Int,
    selected: Boolean,
    onSelected: (Boolean) -> Unit
) {
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = selected,
                    role = Role.Checkbox,
                    onValueChange = onSelected
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = selected, onCheckedChange = null)
            com.drdisagree.teledrive.presentation.components.NumberPill(number = number, kindLabel = "File")
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${entry.type.lowercase().replaceFirstChar { it.uppercase() }} · ${Formatters.bytes(entry.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    entry.folderPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
