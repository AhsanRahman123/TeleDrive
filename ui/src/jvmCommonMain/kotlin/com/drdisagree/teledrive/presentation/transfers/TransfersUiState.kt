package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals

data class TransfersUiState(
    val active: List<TransferTask> = emptyList(),
    val paused: List<TransferTask> = emptyList(),
    val failed: List<TransferTask> = emptyList(),
    val completed: List<TransferTask> = emptyList(),
    val activeTotal: Int = 0,
    val pausedTotal: Int = 0,
    val failedTotal: Int = 0,
    val completedTotal: Int = 0,
    val loading: Boolean = true,
    /**
     * vc189 Note 17 §5.4.2: DB-aggregated unfinished byte totals; null until
     * the first aggregate emission lands, in which case surfaces fall back
     * to summing the (capped) section lists as before.
     */
    val unfinishedTotals: TransferTotals? = null
)
