package com.drdisagree.teledrive.presentation.transfers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferSort
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTypeFilter
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TransfersViewModel(
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    // vc234: shared batch-count session (Koin single in production, so the
    // bubble/panel/strip and this screen always show the same counts; the
    // default keeps direct constructions in tests working).
    private val progressSession: TransferProgressSession = TransferProgressSession()
) : ViewModel() {

    /**
     * vc234: live batch counts per direction ("12 of 131 uploaded · 119
     * left"), fed from the same DB aggregate that feeds [uiState]. Every
     * ViewModel instance feeds the shared session; feeding identical
     * totals twice is a no-op.
     */
    val progressCounts: StateFlow<TransferProgressCounts> = progressSession.counts

    init {
        viewModelScope.launch {
            transferRepository.observeUnfinishedTotals().collect { totals ->
                progressSession.update(totals)
            }
        }
    }

    val transferConcurrency: StateFlow<Int> = settingsRepository.preferences
        .map { it.transferConcurrency.coerceIn(1, 6) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 2)

    fun setTransferConcurrency(value: Int) = launch {
        settingsRepository.update { it.copy(transferConcurrency = value.coerceIn(1, 6)) }
        transferRepository.wakeWorker()
    }

    val sortOrder: StateFlow<String> = settingsRepository.preferences
        .map { it.transfersSortOrder }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "PRIORITY")

    fun setSortOrder(value: String) = launch {
        resetLimits()
        settingsRepository.update { it.copy(transfersSortOrder = value) }
    }

    // vc241: search/filter live here, not in the screen, because they are
    // part of the SQL page query over the whole table. The old screen-side
    // filter only ever saw the first 200 rows of each section, so anything
    // past the cap was unreachable and search missed it silently.
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _typeFilter = MutableStateFlow(TransferTypeFilter.ALL)
    val typeFilter: StateFlow<TransferTypeFilter> = _typeFilter

    fun setSearchQuery(value: String) {
        if (_searchQuery.value == value) return
        _searchQuery.value = value
        resetLimits()
    }

    fun setTypeFilter(value: TransferTypeFilter) {
        if (_typeFilter.value == value) return
        _typeFilter.value = value
        resetLimits()
    }

    /**
     * Per-section window size. Paging grows the LIMIT window instead of
     * OFFSET pages: the window is always a prefix of one total SQL order,
     * so live progress/state writes between page loads can reorder rows
     * but can never duplicate or skip one inside an emission, and already
     * loaded rows (and their selection) stay loaded.
     */
    private val _limits = MutableStateFlow(
        TransferSection.entries.associateWith { PAGE_SIZE }
    )

    fun loadMore(section: TransferSection) {
        _limits.value = _limits.value.toMutableMap().apply {
            this[section] = (this[section] ?: PAGE_SIZE) + PAGE_SIZE
        }
    }

    private fun resetLimits() {
        _limits.value = TransferSection.entries.associateWith { PAGE_SIZE }
    }

    private data class SectionsData(
        val sections: List<List<TransferTask>> = List(4) { emptyList() },
        val matchedTotals: List<Int> = List(4) { 0 },
        val limits: List<Int> = List(4) { PAGE_SIZE },
        val error: String? = null
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sectionsData = combine(
        _searchQuery, _typeFilter, sortOrder, _limits
    ) { search, filter, sort, limits ->
        Query(search, filter, TransferSort.fromStorage(sort), limits)
    }.flatMapLatest { query ->
        val sections = TransferSection.entries
        combine(
            sections.map { section ->
                transferRepository.observeSectionPage(
                    section = section,
                    search = query.search,
                    filter = query.filter,
                    sort = query.sort,
                    limit = query.limits[section] ?: PAGE_SIZE
                )
            } + sections.map { section ->
                transferRepository.observeSectionMatchCount(
                    section = section,
                    search = query.search,
                    filter = query.filter
                )
            }
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val pages = values.take(4) as List<List<TransferTask>>
            val counts = values.drop(4).map { it as Int }
            val seen = mutableSetOf<String>()
            SectionsData(
                sections = pages.map { page -> page.filter { seen.add(it.id) } },
                matchedTotals = counts,
                limits = sections.map { query.limits[it] ?: PAGE_SIZE }
            )
        }.catch { error ->
            // Honest error state instead of a frozen or empty-looking list.
            // Caught per query, inside flatMapLatest: a catch outside would
            // complete the whole flow, so clearing the search after one
            // failure could never load again.
            emit(SectionsData(error = error.message ?: "Transfers could not be loaded."))
        }
    }

    private data class Query(
        val search: String,
        val filter: TransferTypeFilter,
        val sort: TransferSort,
        val limits: Map<TransferSection, Int>
    )

    val uiState: StateFlow<TransfersUiState> = combine(
        sectionsData, transferRepository.observeUnfinishedTotals(), _limits
    ) { data, unfinishedTotals, requestedLimits ->
        fun hasMore(index: Int) =
            data.sections[index].size < data.matchedTotals[index]
        // A bigger window was asked for than the one that produced the
        // loaded rows: that page is genuinely still loading. (Comparing
        // against the loaded size alone could never be true — a full page
        // is exactly limit-sized.)
        fun loadingMore(index: Int) = hasMore(index) &&
            (requestedLimits[TransferSection.entries[index]] ?: PAGE_SIZE) >
            data.limits[index]
        TransfersUiState(
            active = data.sections[0],
            paused = data.sections[1],
            failed = data.sections[2],
            completed = data.sections[3],
            activeTotal = data.matchedTotals[0],
            pausedTotal = data.matchedTotals[1],
            failedTotal = data.matchedTotals[2],
            completedTotal = data.matchedTotals[3],
            activeHasMore = hasMore(0),
            pausedHasMore = hasMore(1),
            failedHasMore = hasMore(2),
            completedHasMore = hasMore(3),
            activeLoadingMore = loadingMore(0),
            pausedLoadingMore = loadingMore(1),
            failedLoadingMore = loadingMore(2),
            completedLoadingMore = loadingMore(3),
            loading = false,
            error = data.error,
            unfinishedTotals = unfinishedTotals
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransfersUiState())

    fun pause(id: String) = launch { transferRepository.pause(id) }

    fun resume(id: String) = launch { transferRepository.resume(id) }

    fun cancel(id: String) = launch { transferRepository.cancel(id) }

    fun retry(id: String) = launch { transferRepository.retry(id) }

    fun setPriority(id: String, priority: Int) =
        launch { transferRepository.setPriority(id, priority) }

    fun reorderDownloads(orderedIds: List<String>) =
        launch { transferRepository.reorderDownloads(orderedIds) }

    fun moveDownloadToTop(id: String) =
        launch { transferRepository.moveDownloadToTop(id) }

    fun pauseSelected(ids: List<String>) = launch {
        ids.forEach { transferRepository.pause(it) }
    }

    fun resumeSelected(ids: List<String>) = launch {
        ids.forEach { transferRepository.resume(it) }
    }

    fun cancelSelected(ids: List<String>) = launch {
        ids.forEach { transferRepository.cancel(it) }
    }

    fun retrySelected(ids: List<String>) = launch {
        // Bulk retry goes through the repository's per-type dispatch (ported
        // from PC 1.6.24, field note 3): engine rows re-queue; report-only
        // ARCHIVE_DOWNLOAD rows are skipped and the skip is SHOWN, because a
        // failed archive record retains no archive/entry identity to retry
        // from — the user downloads the file again from its ZIP.
        val outcome = transferRepository.retryFailedTransfers(ids)
        if (outcome.skippedArchiveDownloads > 0) {
            _userMessages.emit(archiveRetrySkipMessage(outcome.skippedArchiveDownloads))
        }
    }

    /** Removes the selected terminal records (field note 3: selected FAILED rows). */
    fun removeSelected(ids: List<String>) = launch {
        transferRepository.deleteTransfers(ids)
    }

    /** "Retry all" for the failed group: engine rows re-queue, archive rows are reported as skipped. */
    fun retryAllFailed() = launch {
        val outcome = transferRepository.retryAllFailed()
        val message = retryAllFailedMessage(outcome.requeued, outcome.skippedArchiveDownloads)
        if (message != null) _userMessages.emit(message)
    }

    /** "Remove all" for the failed group: every FAILED record is removed. */
    fun removeAllFailed() = launch {
        val removed = transferRepository.removeAllFailed()
        if (removed > 0) {
            _userMessages.emit(
                if (removed == 1) "Removed 1 failed transfer."
                else "Removed $removed failed transfers."
            )
        }
    }

    /**
     * One-line outcomes the screen must SHOW, never swallow (field note 3):
     * bulk-retry results and the archive-retry skip. The screen collects this
     * into its snackbar.
     */
    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    fun pauseAll() = launch { transferRepository.pauseAll() }

    fun resumeAll() = launch { transferRepository.resumeAll() }

    fun cancelAll() = launch { transferRepository.cancelAll() }

    fun clearFinished() = launch { transferRepository.clearFinished() }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }


    private companion object {
        /**
         * One page of a section. The window only grows as the user scrolls
         * (or taps Load more), so a backup queue of tens of thousands never
         * lands in one cursor unless the user actually scrolls through it.
         */
        const val PAGE_SIZE = 200
    }
}

/**
 * The plain message for skipped archive downloads in a bulk retry (field
 * note 3): a failed in-ZIP download retains no archive or entry identity, so
 * it cannot be retried — the user downloads it again from its ZIP.
 */
internal fun archiveRetrySkipMessage(skipped: Int): String =
    if (skipped == 1) {
        "1 failed ZIP download can't be retried — download it again from its ZIP."
    } else {
        "$skipped failed ZIP downloads can't be retried — download them again from their ZIP."
    }

/** The one-line result of "Retry all failed"; null when there was nothing to report. */
internal fun retryAllFailedMessage(requeued: Int, skippedArchiveDownloads: Int): String? {
    val parts = mutableListOf<String>()
    if (requeued > 0) {
        parts += if (requeued == 1) "Retrying 1 failed transfer." else "Retrying $requeued failed transfers."
    }
    if (skippedArchiveDownloads > 0) {
        parts += archiveRetrySkipMessage(skippedArchiveDownloads)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

/**
 * vc241 (vc240 item 1 class): selection may only ever name loaded, visible
 * rows. Paging grows the visible set, so selection survives it; a new
 * search/filter or a row leaving the table prunes anything invisible
 * before a bulk action can act on it.
 */
internal fun pruneTransferSelection(
    selected: Set<String>,
    visibleIds: Set<String>
): Set<String> = if (selected.all { it in visibleIds }) selected
else selected.intersect(visibleIds)
