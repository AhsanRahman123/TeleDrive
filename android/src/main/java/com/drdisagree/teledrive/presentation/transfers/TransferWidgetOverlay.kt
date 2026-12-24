package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.decodeEnabledWidgets
import com.drdisagree.teledrive.presentation.navigation.TransferBubblePresence
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

/**
 * The floating transfer widgets, hosted over the whole app in
 * ProvidePlatformActions. vc261: the approved family — Clean
 * Card, Capsule and Pranto Island (see [TransferWidgetFamily]) —
 * replaces the single bubble/strip shell; the legacy style and
 * colour migrate into it through the store. UI only: the panel
 * controls call the very same [TransfersViewModel] functions the
 * Transfers screen calls, over the same [TransfersUiState].
 *
 * The shells lay out above the bottom stack (floating nav, plus
 * the mini-player / selection-bar lifts the family adds itself),
 * and never paint inside a viewer: [MediaViewerPresence] is
 * claimed by PreviewScreen / LocalPreviewScreen for exactly as
 * long as any viewer (video, photo, PDF, HTML, TXT, archive)
 * is composed.
 */
@Composable
fun TransferWidgetOverlay(
    store: AndroidTransferBubbleStore,
    onOpenTransfers: () -> Unit = {},
    // The bottom stack the widgets must clear, as one lift value.
    // Default is the floating nav alone; a mini-player overlay
    // above the permanent nav passes nav + mini-player height
    // here so the widgets rise with it.
    bottomLiftDp: Float = BOTTOM_NAV_LIFT_DP
) {
    val enabled by store.enabled.collectAsState()
    val loaded by store.loaded.collectAsState()
    val familyEnabled by store.familyEnabled.collectAsState()
    val legacyStyle by store.style.collectAsState()
    val anyKindEnabled = decodeEnabledWidgets(
        familyEnabled, legacyWidgetKind(legacyStyle)
    ).isNotEmpty()
    // Lists reserve dock clearance from the widgets' presence,
    // not the nav inset (nav-hidden screens inset 0 while the
    // widgets still float above the nav). Publish presence here;
    // media-viewer hiding keeps the lists' inset stable, and a
    // master-off / all-kinds-off widget reserves nothing.
    val present = enabled && loaded && anyKindEnabled
    DisposableEffect(present) {
        TransferBubblePresence.setPresent(present)
        onDispose { TransferBubblePresence.setPresent(false) }
    }
    if (!enabled) return
    val viewModel: TransfersViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // One-second clock — the cadence the Transfers screen uses
    // for its stale-speed display.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val mediaViewerOpen by MediaViewerPresence.isOpen.collectAsState()
    // Live batch counts ("12 of 131 uploaded · 119 left") from
    // the shared session; every percent/ring/bar derives from them.
    val progressCounts by viewModel.progressCounts.collectAsStateWithLifecycle()
    val summary = summarizeTransfers(state, nowMillis, progressCounts)
    val actions = remember(viewModel) {
        TransferWidgetActions(
            onPause = viewModel::pause,
            onResume = viewModel::resume,
            onCancel = viewModel::cancel,
            onPauseAll = viewModel::pauseAll,
            onResumeAll = viewModel::resumeAll,
            onCancelAll = viewModel::cancelAll,
            onRetryAllFailed = viewModel::retryAllFailed,
            onClearFinished = viewModel::clearFinished,
            onLoadMore = {
                viewModel.loadMore(TransferSection.ACTIVE)
                viewModel.loadMore(TransferSection.PAUSED)
            }
        )
    }
    TransferWidgetFamily(
        store = store,
        state = state,
        summary = summary,
        nowMillis = nowMillis,
        actions = actions,
        mediaViewerOpen = mediaViewerOpen,
        onOpenTransfers = onOpenTransfers,
        bottomLiftDp = bottomLiftDp
    )
}

/** Existing controls only — the engine is never touched here. */
internal data class TransferWidgetActions(
    val onPause: (String) -> Unit,
    val onResume: (String) -> Unit,
    val onCancel: (String) -> Unit,
    val onPauseAll: () -> Unit,
    val onResumeAll: () -> Unit,
    val onCancelAll: () -> Unit,
    /** Retry every failed row (exact, not a bounded list). */
    val onRetryAllFailed: () -> Unit = {},
    val onClearFinished: () -> Unit = {},
    /** Grow the panel's paging window past the first 200 rows. */
    val onLoadMore: () -> Unit = {}
)

/** Height of the floating bottom navigation area the widgets must clear. */
const val BOTTOM_NAV_LIFT_DP = 100f
