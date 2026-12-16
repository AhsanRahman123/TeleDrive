package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals

data class TransfersUiState(
    val active: List<TransferTask> = emptyList(),
    val paused: List<TransferTask> = emptyList(),
    val failed: List<TransferTask> = emptyList(),
    val completed: List<TransferTask> = emptyList(),
    /**
     * vc241: SQL counts of rows matching the current search/filter in each
     * section (the whole section when unfiltered). The lists above are one
     * loaded window of that total; [activeHasMore] and friends say whether
     * scrolling can reach more.
     */
    val activeTotal: Int = 0,
    val pausedTotal: Int = 0,
    val failedTotal: Int = 0,
    val completedTotal: Int = 0,
    val activeHasMore: Boolean = false,
    val pausedHasMore: Boolean = false,
    val failedHasMore: Boolean = false,
    val completedHasMore: Boolean = false,
    /** A bigger window was asked for and has not landed yet. */
    val activeLoadingMore: Boolean = false,
    val pausedLoadingMore: Boolean = false,
    val failedLoadingMore: Boolean = false,
    val completedLoadingMore: Boolean = false,
    val loading: Boolean = true,
    /** Set when the transfers query failed; the list must not look empty. */
    val error: String? = null,
    /**
     * vc189 Note 17 §5.4.2: DB-aggregated unfinished byte totals; null until
     * the first aggregate emission lands, in which case surfaces fall back
     * to summing the (capped) section lists as before.
     */
    val unfinishedTotals: TransferTotals? = null
)
