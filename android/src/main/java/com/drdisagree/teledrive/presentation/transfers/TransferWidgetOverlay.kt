package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.bubble_cancel_all
import com.drdisagree.teledrive.resources.bubble_counts_both
import com.drdisagree.teledrive.resources.bubble_counts_done
import com.drdisagree.teledrive.resources.bubble_counts_downloaded
import com.drdisagree.teledrive.resources.bubble_counts_left_percent
import com.drdisagree.teledrive.resources.bubble_counts_of
import com.drdisagree.teledrive.resources.bubble_counts_uploaded
import com.drdisagree.teledrive.resources.bubble_downloading
import com.drdisagree.teledrive.resources.bubble_file_active
import com.drdisagree.teledrive.resources.bubble_files_active
import com.drdisagree.teledrive.resources.bubble_hide
import com.drdisagree.teledrive.resources.bubble_more
import com.drdisagree.teledrive.resources.bubble_no_active
import com.drdisagree.teledrive.resources.bubble_open_transfers
import com.drdisagree.teledrive.resources.bubble_queue_waiting
import com.drdisagree.teledrive.resources.bubble_show_transfers
import com.drdisagree.teledrive.resources.bubble_uploading
import com.drdisagree.teledrive.presentation.navigation.TransferBubblePresence
import com.drdisagree.teledrive.resources.common_backup_queued
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_pause
import com.drdisagree.teledrive.resources.common_resume
import com.drdisagree.teledrive.resources.transfers
import com.drdisagree.teledrive.resources.transfers_pause
import com.drdisagree.teledrive.resources.transfers_resume
import com.drdisagree.teledrive.resources.transfers_section_paused
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The floating transfer widget, ported from Windows: an in-app overlay in one of two
 * shells chosen in Settings — the draggable chat-head **bubble** or the **bottom strip**.
 * Both shells open the same panel, whose pause / resume / cancel controls call the very
 * same [TransfersViewModel] functions the Transfers screen calls, over the same
 * [TransfersUiState] the screen renders. UI only: no transfer logic lives here.
 *
 * Android adaptation: the app's floating bottom navigation occupies the bottom ~100 dp,
 * so the shells lay out in the area above it (the strip's "window bottom" is the top of
 * that nav area), and the widget's persisted position follows the same store pattern as
 * Windows (dp offsets, sanitized and clamped on read).
 *
 * vc187: the panel carries an "Open Transfers" button that routes through
 * [onOpenTransfers] to the full Transfers screen. The widget surface itself keeps
 * the pre-vc186 behaviour — tap opens the panel, drag moves, hide goes to the tab;
 * navigation lives INSIDE the panel, not on the widget's tap.
 */
@Composable
fun TransferWidgetOverlay(
    store: AndroidTransferBubbleStore,
    onOpenTransfers: () -> Unit = {},
    // vc238 slice E: the bottom stack the shells must clear, as one lift
    // value. Default is the floating nav alone (today's behaviour);
    // slice A's mini-player overlay above the permanent nav passes
    // nav + mini-player height here so bubble and strip rise with it,
    // while the lists' dock clearance above the bottom-bar inset
    // (TransferBubbleFit.DOCK_CLEARANCE_ABOVE_BOTTOM_BAR_DP) stays put.
    bottomLiftDp: Float = BOTTOM_NAV_LIFT_DP
) {
    val enabled by store.enabled.collectAsState()
    // Checker fix: lists reserve dock clearance from the bubble's
    // presence/lift, not the nav inset (nav-hidden screens inset 0
    // while the dock still floats 252dp up). Publish enabled here;
    // media-viewer hiding keeps the lists' inset stable.
    DisposableEffect(enabled) {
        TransferBubblePresence.setPresent(enabled)
        onDispose { TransferBubblePresence.setPresent(false) }
    }
    if (!enabled) return
    val viewModel: TransfersViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val style by store.style.collectAsState()
    val colorPreset by store.color.collectAsState()
    val accent = widgetAccent(colorPreset)
    // One-second clock — the cadence the Transfers screen uses for its stale-speed display.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    // vc188 Note 8: a media viewer (PreviewScreen / LocalPreviewScreen) holds a
    // MediaViewerPresence claim while it is composed; both shells hide
    // completely for exactly that span and return on exit to the file lists.
    val mediaViewerOpen by MediaViewerPresence.isOpen.collectAsState()
    // vc234: live batch counts ("12 of 131 uploaded · 119 left") from the
    // shared session; every percent/ring/bar below derives from them.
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
            onLoadMore = {
                viewModel.loadMore(
                    com.drdisagree.teledrive.domain.model.TransferSection.ACTIVE
                )
                viewModel.loadMore(
                    com.drdisagree.teledrive.domain.model.TransferSection.PAUSED
                )
            }
        )
    }
    when (style) {
        TransferWidgetStyle.BUBBLE -> BubbleShell(
            state = state,
            summary = summary,
            nowMillis = nowMillis,
            actions = actions,
            accent = accent,
            store = store,
            mediaViewerOpen = mediaViewerOpen,
            onOpenTransfers = onOpenTransfers,
            bottomLiftDp = bottomLiftDp
        )
        TransferWidgetStyle.BOTTOM_STRIP -> StripShell(
            state = state,
            summary = summary,
            nowMillis = nowMillis,
            actions = actions,
            accent = accent,
            store = store,
            mediaViewerOpen = mediaViewerOpen,
            onOpenTransfers = onOpenTransfers,
            bottomLiftDp = bottomLiftDp
        )
    }
}

private data class TransferWidgetActions(
    val onPause: (String) -> Unit,
    val onResume: (String) -> Unit,
    val onCancel: (String) -> Unit,
    val onPauseAll: () -> Unit,
    val onResumeAll: () -> Unit,
    val onCancelAll: () -> Unit,
    /** vc241: grow the panel's paging window past the first 200 rows. */
    val onLoadMore: () -> Unit = {}
)

/** Height of the floating bottom navigation area the shells must clear. */
const val BOTTOM_NAV_LIFT_DP = 100f

@Composable
private fun BubbleShell(
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    nowMillis: Long,
    actions: TransferWidgetActions,
    accent: WidgetAccent?,
    store: AndroidTransferBubbleStore,
    mediaViewerOpen: Boolean,
    onOpenTransfers: () -> Unit,
    bottomLiftDp: Float
) {
    var userHidden by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    // vc191 S11: the panel's measured size is remembered at shell level, NOT inside
    // the panel-open conditional — inside, it reset to Zero on every open and the
    // panel re-anchored from its estimate on the first measured frame of every open.
    var panelSize by remember { mutableStateOf(IntSize.Zero) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val windowWidth = maxWidth.value
        // vc238 slice E: like the strip (vc189 Note 8), the bubble's layout
        // area also shrinks by the Files selection bar's claimed lift, so
        // the bubble, its tab and its panel stack above the selection bar
        // instead of covering its controls. Raw position state is untouched
        // (vc191 S11): only the clamped display offset moves, and it
        // returns when the selection bar leaves. Slice A: the mini-player
        // overlay stacks above the nav pill, so its lift adds too — the
        // bubble never sits under the mini-player (bottomLiftDp carries
        // the nav lift; the mini lift is wired through here).
        val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
        val miniVisible by MiniPlayerPresence.visible.collectAsState()
        val miniLiftDp = if (miniVisible) MINI_PLAYER_LIFT_DP else 0f
        val windowHeight = (maxHeight.value - bottomLiftDp -
            selectionLiftDp - miniLiftDp)
            .coerceAtLeast(0f)
        val density = LocalDensity.current

        var bubbleOffset by remember {
            mutableStateOf(
                TransferBubbleLayout.defaultOffset(windowWidth, windowHeight)
            )
        }
        var positionApplied by remember { mutableStateOf(false) }
        val storedPosition by store.position.collectAsState()
        // vc210: the opened panel's persisted drag delta (store-level collect,
        // like the bubble position above — never inside the panel branch).
        val storedPanelDelta by store.panelDelta.collectAsState()
        // The persisted position arrives asynchronously from DataStore; apply it once,
        // sanitized, until the user drags the bubble themselves.
        LaunchedEffect(storedPosition) {
            if (!positionApplied && storedPosition != null) {
                bubbleOffset = TransferBubbleLayout.sanitizePosition(
                    storedPosition!!, windowWidth, windowHeight
                )
                positionApplied = true
            }
        }
        // vc191 S11: the clamped offset is the DISPLAY (and drag-start) value only.
        // The old code snapped bubbleOffset itself to the clamped value during
        // composition, which permanently destroyed the real position whenever the
        // constraints transiently shrank (keyboard, rotation, split-screen): a
        // transient windowHeight <= bubble size coerced y to 0 and the bubble ended
        // up pinned to the top corner over the status bar, with nothing restoring
        // it (the stored position applies only once). Raw state now survives a
        // transient shrink; the drag handlers already clamp from live state, so a
        // drag still never starts from a phantom offset.
        val effectiveOffset = TransferBubbleLayout.clampOffset(
            bubbleOffset.x, bubbleOffset.y, windowWidth, windowHeight
        )
        val bubbleDrag = remember { BubbleDragSession() }

        // vc188 Note 8: the fullscreen seam is the viewer-presence signal — a
        // viewer being open hides the bubble, its edge tab AND its panel (the
        // panel renders only inside the PANEL branch). The gate lives here,
        // inside the shell and below every remember above, so userHidden /
        // panelOpen / position survive a viewer visit untouched.
        // vc191 S11: panelOpen is part of the visibility decision — while the panel
        // is open the bubble is hidden (PANEL branch: panel only), so exactly one
        // overall-% surface exists and nothing floats over the panel or its
        // pause/close controls. Before, the BUBBLE branch composed panel AND bubble,
        // the bubble drawn last (on top).
        when (bubbleVisibility(enabled = true, fullscreen = mediaViewerOpen, userHidden = userHidden, panelOpen = panelOpen)) {
            BubbleVisibility.GONE -> Unit
            BubbleVisibility.TAB -> {
                val onLeft = TransferBubbleLayout.tabOnLeftEdge(effectiveOffset, windowWidth)
                TransferBubbleTab(
                    offset = TransferBubbleLayout.tabOffset(effectiveOffset, windowWidth, windowHeight),
                    onLeftEdge = onLeft,
                    accent = accent,
                    onClick = { userHidden = false }
                )
            }
            BubbleVisibility.PANEL -> {
                val listedCount = (state.active + state.paused).size
                val panelHeightDp = if (panelSize == IntSize.Zero) {
                    estimatePanelHeightDp(listedCount)
                } else {
                    panelSize.height / density.density
                }
                val panelWidthDp = if (panelSize == IntSize.Zero) {
                    PANEL_WIDTH_DP
                } else {
                    panelSize.width / density.density
                }
                // vc210: the shell now supplies only the ANCHOR; the panel
                // resolves its own dragged position from the persisted delta.
                TransferBubblePanel(
                    state = state,
                    summary = summary,
                    nowMillis = nowMillis,
                    anchorOffset = TransferBubbleLayout.panelOffset(
                        bubble = effectiveOffset,
                        panelWidth = panelWidthDp,
                        panelHeight = panelHeightDp,
                        windowWidth = windowWidth,
                        windowHeight = windowHeight
                    ),
                    windowWidth = windowWidth,
                    windowHeight = windowHeight,
                    persistedPanelDelta = storedPanelDelta,
                    onSavePanelDelta = { delta -> store.savePanelDelta(delta.x, delta.y) },
                    onSizeChanged = { panelSize = it },
                    actions = actions,
                    accent = accent,
                    onHide = {
                        panelOpen = false
                        userHidden = true
                    },
                    onOpenTransfers = {
                        panelOpen = false
                        onOpenTransfers()
                    }
                )
            }
            BubbleVisibility.BUBBLE -> {
                TransferBubble(
                    summary = summary,
                    offset = effectiveOffset,
                    accent = accent,
                    onDragStart = {
                        positionApplied = true
                        bubbleDrag.begin(
                            TransferBubbleLayout.clampOffset(
                                bubbleOffset.x, bubbleOffset.y,
                                windowWidth, windowHeight
                            )
                        )
                    },
                    onDragDelta = { dxDp, dyDp ->
                        // Deltas accumulate from the EFFECTIVE (visible) offset, not raw
                        // state — the gesture callbacks outlive any single composition,
                        // so the effective offset is derived from the live state here.
                        val effective = TransferBubbleLayout.clampOffset(
                            bubbleOffset.x, bubbleOffset.y,
                            windowWidth, windowHeight
                        )
                        bubbleOffset = TransferBubbleLayout.movedBy(
                            effective, dxDp, dyDp,
                            windowWidth, windowHeight
                        )
                    },
                    onDragFinished = {
                        // Persist ONCE, on release, with the final offset.
                        bubbleDrag.complete(bubbleOffset)?.let { final ->
                            store.savePosition(final.x, final.y)
                        }
                    },
                    onDragCancelled = {
                        // A cancelled drag restores the pre-drag offset, persists nothing.
                        bubbleDrag.cancel()?.let { restore -> bubbleOffset = restore }
                    },
                    onClick = { panelOpen = !panelOpen }
                )
            }
        }
    }
}

/**
 * Drag-vs-click for the bubble: movement past the touch slop is a drag (the release then
 * does NOT toggle the panel); anything less is a click.
 *
 * Phantom-drag hardening (the Windows 1.6.16 lessons): only an *unclaimed* press may arm
 * a drag — a press already consumed by another interaction must not turn into a drag —
 * and the initial down is consumed here so no other handler can claim the same press.
 * A drag whose tracked change vanishes without an up is a cancellation: the shell
 * restores the pre-drag offset and nothing is persisted.
 */
private fun Modifier.bubbleGestures(
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        down.consume()
        var dragged = false
        var upChange: PointerInputChange? = null
        var cancelled = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                // The tracked pointer vanished without an up: a cancellation.
                cancelled = true
                break
            }
            if (!change.pressed) {
                upChange = change
                break
            }
            val delta = change.position - change.previousPosition
            if (!dragged &&
                (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            ) {
                dragged = true
                onDragStart()
            }
            if (dragged && delta != Offset.Zero) {
                onDragDelta(delta.x / density, delta.y / density)
                change.consume()
            }
        }
        when {
            cancelled -> if (dragged) onDragCancelled()
            upChange != null -> if (dragged) onDragFinished() else onClick()
            else -> Unit
        }
    }
}

@Composable
private fun accentColor(accent: WidgetAccent?): androidx.compose.ui.graphics.Color =
    accent?.accent ?: MaterialTheme.colorScheme.primary

@Composable
private fun onAccentColor(accent: WidgetAccent?): androidx.compose.ui.graphics.Color =
    accent?.onAccent ?: MaterialTheme.colorScheme.onPrimary

@Composable
private fun TransferBubble(
    summary: TransferBubbleSummary,
    offset: BubbleOffset,
    accent: WidgetAccent?,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit
) {
    val primary = accentColor(accent)
    val secondary = MaterialTheme.colorScheme.secondary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val bubbleDescription = stringResource(Res.string.bubble_show_transfers)
    // vc238 slice E: the outer Box owns offset/size/gestures and the
    // circular Surface fills it; the queued-count badge is a SIBLING of
    // the Surface (vc234: inside, CircleShape clipped it), now offset out
    // to straddle the top-end perimeter with a surface-coloured border so
    // the ring reads cut around it. Its overhang past the box is reserved
    // by TransferBubbleLayout.clampOffset, so bubble + badge stay fully
    // on screen at every edge, and TransferBubbleFit.badgeRect keeps it
    // clear of every text line at any digit count.
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .size(TransferBubbleLayout.BUBBLE_SIZE_DP.dp)
            .bubbleGestures(
                onDragStart, onDragDelta, onDragFinished, onDragCancelled, onClick
            )
            .semantics {
                contentDescription = bubbleDescription
            }
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CircleShape,
            color = surface,
            shadowElevation = 6.dp
        ) {
            Box(Modifier.fillMaxSize()) {
                Canvas(
                    Modifier.fillMaxSize()
                        .padding(TransferBubbleFit.RING_INSET_DP.dp)
                ) {
                    val stroke = Stroke(
                        width = TransferBubbleFit.RING_STROKE_DP.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawArc(
                        color = track,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        color = primary,
                        startAngle = -90f,
                        sweepAngle = 360f * summary.overallProgress.coerceIn(0f, 1f),
                        useCenter = false,
                        style = stroke
                    )
                }
                if (summary.hasUnfinishedWork) {
                    BubbleCountText(summary, primary, secondary)
                } else {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.Center).size(26.dp),
                        tint = primary
                    )
                }
            }
        }
        if (summary.queuedCount > 0) {
            // vc234: a pill, not a fixed 20 dp circle — width grows with
            // the label so the full actual number fits whole (9, 57, 107,
            // 1234, larger), one line, never wrapped or ellipsized.
            // wrapContentWidth(unbounded = true) lets a long number widen
            // the pill leftward from its anchored right edge instead of
            // being constrained by the 64 dp box. The outer box is the
            // surface-coloured border (TransferBubbleFit.BADGE_BORDER_DP)
            // that separates badge from ring; total height stays
            // BADGE_HEIGHT_DP so the geometry tests hold.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(
                        x = TransferBubbleFit.BADGE_OVERHANG_DP.dp,
                        y = (-TransferBubbleFit.BADGE_OVERHANG_DP).dp
                    )
                    .wrapContentWidth(unbounded = true)
                    .height(TransferBubbleFit.BADGE_HEIGHT_DP.dp)
                    .widthIn(min = TransferBubbleFit.BADGE_HEIGHT_DP.dp)
                    .background(surface, RoundedCornerShape(percent = 50))
                    .padding(TransferBubbleFit.BADGE_BORDER_DP.dp)
                    .background(primary, RoundedCornerShape(percent = 50))
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = Formatters.badgeCount(summary.queuedCount),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = onAccentColor(accent),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** One line of the bubble's count column, before fit scaling. */
private data class BubbleTextLine(
    val text: String,
    val style: androidx.compose.ui.text.TextStyle,
    val color: androidx.compose.ui.graphics.Color?,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?,
    val iconSizeDp: Float,
    val iconTint: androidx.compose.ui.graphics.Color?
)

/**
 * vc238 slice E: the bubble's count text, measured and auto-shrunk to fit
 * inside the ring. vc234's true batch counts stay word-for-word ("62 of
 * 88", "26 left - 70%"); what changes is that the column is scaled by
 * [TransferBubbleFit.fitScale] over the measured line widths, so every
 * line sits inside the chord at its own height at 1/2/3-digit and long
 * counts, any font scale, Dark/Light/glass (colours come from the theme
 * and accent as before). Before this, fixed type sizes overflowed the
 * circle and CircleShape clipped the text — Pranto's 2026-12-16
 * Transfers screenshot. One line each, softWrap off: wrapping inside a
 * circle is the same garble class.
 */
@Composable
private fun BubbleCountText(
    summary: TransferBubbleSummary,
    primary: androidx.compose.ui.graphics.Color,
    secondary: androidx.compose.ui.graphics.Color
) {
    val uploading = summary.counts.uploading
    val downloading = summary.counts.downloading
    val labelLarge = MaterialTheme.typography.labelLarge
    val labelMedium = MaterialTheme.typography.labelMedium
    val labelSmall = MaterialTheme.typography.labelSmall
    val subColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lines: List<BubbleTextLine> = when {
        uploading.hasWork && downloading.hasWork -> listOf(
            BubbleTextLine(
                text = stringResource(
                    Res.string.bubble_counts_of, uploading.done, uploading.total
                ),
                style = labelMedium.copy(fontWeight = FontWeight.Bold),
                color = null,
                icon = Icons.Filled.ArrowUpward, iconSizeDp = 11f, iconTint = primary
            ),
            BubbleTextLine(
                text = stringResource(
                    Res.string.bubble_counts_of, downloading.done, downloading.total
                ),
                style = labelMedium.copy(fontWeight = FontWeight.Bold),
                color = null,
                icon = Icons.Filled.ArrowDownward, iconSizeDp = 11f, iconTint = secondary
            ),
            BubbleTextLine(
                text = Formatters.percent(summary.overallProgress),
                style = labelSmall,
                color = subColor,
                icon = null, iconSizeDp = 0f, iconTint = null
            )
        )
        !uploading.hasWork && !downloading.hasWork -> emptyList()
        else -> {
            val direction = if (uploading.hasWork) uploading else downloading
            listOf(
                BubbleTextLine(
                    text = stringResource(
                        Res.string.bubble_counts_of, direction.done, direction.total
                    ),
                    style = labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = null,
                    icon = if (uploading.hasWork) {
                        Icons.Filled.ArrowUpward
                    } else {
                        Icons.Filled.ArrowDownward
                    },
                    iconSizeDp = 12f,
                    iconTint = if (uploading.hasWork) primary else secondary
                ),
                BubbleTextLine(
                    text = stringResource(
                        Res.string.bubble_counts_left_percent,
                        direction.left,
                        Formatters.percent(direction.progress)
                    ),
                    style = labelSmall,
                    color = subColor,
                    icon = null, iconSizeDp = 0f, iconTint = null
                )
            )
        }
    }
    if (lines.isEmpty()) {
        // Work exists but the first counts emission has not landed yet:
        // show the direction arrows only rather than an invented number.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row {
                Icon(
                    Icons.Filled.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = primary
                )
                Icon(
                    Icons.Filled.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = secondary
                )
            }
        }
        return
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val measured = lines.map { line ->
        val result = textMeasurer.measure(
            text = androidx.compose.ui.text.AnnotatedString(line.text),
            style = line.style,
            maxLines = 1,
            softWrap = false
        )
        (result.size.width / density.density + line.iconSizeDp) to
            (result.size.height / density.density)
    }
    val totalHeight = measured.sumOf { it.second.toDouble() }.toFloat()
    var cursor = -totalHeight / 2f
    val fitLines = measured.map { (width, height) ->
        val centreOffset = cursor + height / 2f
        cursor += height
        TransferBubbleFit.Line(width, centreOffset)
    }
    val scale = TransferBubbleFit.fitScale(fitLines)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            for (line in lines) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (line.icon != null) {
                        Icon(
                            line.icon,
                            contentDescription = null,
                            modifier = Modifier.size(
                                (line.iconSizeDp * scale).coerceAtLeast(7f).dp
                            ),
                            tint = line.iconTint ?: primary
                        )
                    }
                    Text(
                        text = line.text,
                        style = line.style.copy(
                            fontSize = line.style.fontSize * scale,
                            lineHeight = line.style.lineHeight * scale
                        ),
                        color = line.color ?: androidx.compose.ui.graphics.Color.Unspecified,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferBubbleTab(
    offset: BubbleOffset,
    onLeftEdge: Boolean,
    accent: WidgetAccent?,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .size(
                TransferBubbleLayout.TAB_WIDTH_DP.dp,
                TransferBubbleLayout.TAB_HEIGHT_DP.dp
            )
            .clickable(onClick = onClick),
        shape = if (onLeftEdge) {
            RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
        } else {
            RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
        },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                if (onLeftEdge) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(Res.string.bubble_show_transfers),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Filled.SwapVert,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accentColor(accent)
            )
        }
    }
}

@Composable
private fun TransferBubblePanel(
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    nowMillis: Long,
    anchorOffset: BubbleOffset,
    windowWidth: Float,
    windowHeight: Float,
    persistedPanelDelta: BubbleOffset?,
    onSavePanelDelta: (BubbleOffset) -> Unit,
    onSizeChanged: (IntSize) -> Unit,
    actions: TransferWidgetActions,
    accent: WidgetAccent?,
    onHide: () -> Unit,
    onOpenTransfers: () -> Unit,
    widthDp: Float = PANEL_WIDTH_DP
) {
    // vc210: the OPENED panel itself is draggable (the vc208 strip drag was
    // the wrong element — user clarification 2026-12-05 23:55). The panel's
    // displacement from its anchor persists as a delta (TransferPanelLayout,
    // the vc208 strip pattern extended to the panel); the visible offset is
    // the sanitized, clamped resolution of anchor + delta on every frame,
    // and raw delta state survives transient window shrinks untouched.
    var panelDelta by remember { mutableStateOf<BubbleOffset?>(null) }
    var panelDeltaApplied by remember { mutableStateOf(false) }
    var panelOwnSize by remember { mutableStateOf(IntSize.Zero) }
    val panelDrag = remember { BubbleDragSession() }
    LaunchedEffect(persistedPanelDelta) {
        if (!panelDeltaApplied && persistedPanelDelta != null) {
            panelDelta = persistedPanelDelta
            panelDeltaApplied = true
        }
    }
    val densityFloat = LocalDensity.current.density
    val panelWidthDp = if (panelOwnSize == IntSize.Zero) {
        widthDp
    } else {
        panelOwnSize.width / densityFloat
    }
    val panelHeightDp = if (panelOwnSize == IntSize.Zero) {
        estimatePanelHeightDp(panelListedTasks(state).size)
    } else {
        panelOwnSize.height / densityFloat
    }
    // Derived from live state in one place; the gesture callbacks below call
    // this so a drag never starts from a stale captured offset.
    fun effectivePanelOffset(): BubbleOffset = TransferPanelLayout.resolvePanelOffset(
        anchorOffset, panelDelta, panelWidthDp, panelHeightDp, windowWidth, windowHeight
    )
    val offset = effectivePanelOffset()
    Surface(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .width(widthDp.dp)
            .onSizeChanged { size ->
                panelOwnSize = size
                onSizeChanged(size)
            },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 8.dp
    ) {
        Column(Modifier.padding(space.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // vc210: the drag handle — the leading icon + title area. It
                // carries no tap or button of its own, so a plain drag
                // gesture here cannot steal the ✕ close, the pause/resume
                // bulk button (both outside this row), entry taps or the
                // queue controls. pointerInput is keyed on the anchor and
                // the panel's measured size so the gesture always derives
                // from the panel's current effective offset, never a stale
                // first-composition capture.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(
                            anchorOffset, windowWidth, windowHeight,
                            panelWidthDp, panelHeightDp
                        ) {
                            detectDragGestures(
                                onDragStart = {
                                    panelDeltaApplied = true
                                    panelDrag.begin(effectivePanelOffset())
                                },
                                onDragEnd = {
                                    // Persist ONCE, on release, as a delta
                                    // from the anchor.
                                    panelDrag.complete(effectivePanelOffset())?.let { final ->
                                        onSavePanelDelta(
                                            TransferPanelLayout.deltaForPanelOffset(
                                                final, anchorOffset
                                            )
                                        )
                                    }
                                },
                                onDragCancel = {
                                    // A cancelled drag restores the pre-drag
                                    // delta and persists nothing.
                                    panelDrag.cancel()?.let { restore ->
                                        panelDelta = TransferPanelLayout.deltaForPanelOffset(
                                            restore, anchorOffset
                                        )
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val effective = effectivePanelOffset()
                                    val moved = TransferPanelLayout.panelMovedBy(
                                        effective,
                                        dragAmount.x / density, dragAmount.y / density,
                                        panelWidthDp, panelHeightDp,
                                        windowWidth, windowHeight
                                    )
                                    panelDelta = TransferPanelLayout.deltaForPanelOffset(
                                        moved, anchorOffset
                                    )
                                }
                            )
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(accentColor(accent), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.SwapVert,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = onAccentColor(accent)
                        )
                    }
                    Spacer(Modifier.width(space.md))
                    Text(
                        text = stringResource(Res.string.transfers),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        // vc210 (c): one ellipsized line — same garble class
                        // as the queue line below.
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                // vc212: no percentage in the idle state — with nothing
                // unfinished there is no overall progress to state, and the
                // old unconditional text read as a stale "100%" over an
                // empty queue. While work exists the percentage shows as
                // before.
                if (summary.hasOverallProgress) {
                    Text(
                        text = Formatters.percent(summary.overallProgress),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = accentColor(accent),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // The same bulk actions, under the same conditions, as the Transfers
                // screen's top bar.
                if (summary.anyRunning) {
                    IconButton(onClick = actions.onPauseAll) {
                        Icon(
                            Icons.Filled.Pause,
                            contentDescription = stringResource(Res.string.transfers_pause)
                        )
                    }
                } else if (summary.anyQueued || state.paused.isNotEmpty()) {
                    IconButton(onClick = actions.onResumeAll) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = stringResource(Res.string.transfers_resume)
                        )
                    }
                }
                IconButton(onClick = onHide) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(Res.string.bubble_hide)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { summary.overallProgress },
                modifier = Modifier.fillMaxWidth(),
                color = accentColor(accent)
            )
            Spacer(Modifier.height(14.dp))
            BubbleDirectionRow(
                uploading = true,
                activeCount = summary.uploadingActive,
                speedBytesPerSecond = summary.uploadingSpeedBytesPerSecond,
                counts = summary.counts.uploading
            )
            Spacer(Modifier.height(12.dp))
            BubbleDirectionRow(
                uploading = false,
                activeCount = summary.downloadingActive,
                speedBytesPerSecond = summary.downloadingSpeedBytesPerSecond,
                counts = summary.counts.downloading
            )
            HorizontalDivider(Modifier.padding(vertical = space.md))
            // vc212: the queue line is ONE Row on ONE line — a weighted
            // label Text, the two direction arrows as Material Icons, and
            // the two totals Texts. vc210's single-Text rewrite did not cure
            // the field garble ("Queue · 0 waiting  ij 9.9 GB  ′ 167.4 MB"
            // in the vc211 screenshot) because the collision theory was
            // wrong: the fragments sit at the two positions of the unicode
            // arrows U+2191/U+2193 that queueTotalsLine embedded as TEXT —
            // the only text-drawn arrows in the widget; every Icon arrow in
            // the same screenshot (strip, direction rows) renders cleanly,
            // and the same fragments appear at the arrow positions in the
            // vc191 two-Text recording too. The arrows therefore leave the
            // text path entirely (see queueTotalsParts): the label keeps
            // the weight so IT ellipsizes first, the icons are fixed-size,
            // and the totals are single ellipsized lines — no element in
            // this row can draw over another.
            val queueTotals = queueTotalsParts(
                summary.uploadedTotalBytes,
                summary.downloadedTotalBytes
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        Res.string.bubble_queue_waiting,
                        summary.queuedCount
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(12.dp))
                Icon(
                    Icons.Filled.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = queueTotals.first,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(12.dp))
                Icon(
                    Icons.Filled.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = queueTotals.second,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (summary.anyCancellable) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = actions.onCancelAll) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(Res.string.bubble_cancel_all),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            // Every active and paused transfer the shared state holds — queued rows
            // included, each with its own Pause / Resume / Cancel. The list scrolls
            // under a height cap instead of truncating at a fixed count.
            // vc191 S11: panelListedTasks re-sorts into a stable (createdAt, id)
            // order — the shared state's progress-descending order reshuffled the
            // rows on every progress tick, which read as panel flicker.
            val listed = panelListedTasks(state)
            if (listed.isEmpty()) {
                Text(
                    text = stringResource(Res.string.bubble_no_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            } else {
                Spacer(Modifier.height(space.sm))
                LazyColumn(
                    modifier = Modifier.heightIn(max = PANEL_LIST_MAX_HEIGHT_DP.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(listed, key = { _, it -> it.id }) { index, task ->
                        BubbleTransferRow(
                            task = task,
                            number = index + 1,
                            nowMillis = nowMillis,
                            onPause = actions.onPause,
                            onResume = actions.onResume,
                            onCancel = actions.onCancel
                        )
                    }
                    val extra = (state.activeTotal - state.active.size) +
                        (state.pausedTotal - state.paused.size)
                    if (extra > 0) {
                        item(key = "panel-load-more") {
                            // vc241: scrolling to the panel's end loads the
                            // next page; the button is the same action
                            // explicitly. Rows past 200 are reachable here
                            // too, not only on the Transfers screen.
                            LaunchedEffect(listed.size) { actions.onLoadMore() }
                            TextButton(onClick = actions.onLoadMore) {
                                Text(
                                    text = stringResource(
                                        Res.string.bubble_more, extra
                                    ) + " — load more",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
            // vc187: the way OUT of the panel to the full Transfers screen — an
            // explicit option inside the panel (Pranto's actual A6 ask), not the
            // widget's tap. The shells close the panel before navigating.
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onOpenTransfers,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Filled.SwapVert,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(space.sm))
                Text(text = stringResource(Res.string.bubble_open_transfers))
            }
        }
    }
}

@Composable
private fun BubbleDirectionRow(
    uploading: Boolean,
    activeCount: Int,
    speedBytesPerSecond: Long,
    counts: TransferDirectionCounts
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    if (uploading) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (uploading) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (uploading) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
            )
        }
        Spacer(Modifier.width(space.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        if (uploading) {
                            Res.string.bubble_uploading
                        } else {
                            Res.string.bubble_downloading
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    // vc210 (c): neighbouring-line audit — this label shared
                    // a row with the unweighted speed text with no line
                    // discipline at all; pin both to one ellipsized line.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = Formatters.speed(speedBytesPerSecond),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // vc234: true batch counts ("12 of 131 uploaded · 119
                // left") instead of the unfinished-only byte line whose
                // percent sat at 0% through most of a large batch. The bar
                // below is the same counts' fraction.
                Text(
                    text = if (counts.hasWork) {
                        stringResource(
                            if (uploading) {
                                Res.string.bubble_counts_uploaded
                            } else {
                                Res.string.bubble_counts_downloaded
                            },
                            counts.done,
                            counts.total,
                            counts.left
                        )
                    } else {
                        stringResource(Res.string.bubble_no_active)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // vc191 S11: one line — wrapping here changed the panel's
                    // height (and anchor) as byte values grew digits per tick.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(
                        if (activeCount == 1) {
                            Res.string.bubble_file_active
                        } else {
                            Res.string.bubble_files_active
                        },
                        activeCount
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // vc210 (c): neighbouring-line audit — the count text
                    // beside the weighted transferred-of text gets the same
                    // one-line discipline.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(space.xs))
            LinearProgressIndicator(
                progress = { counts.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun BubbleTransferRow(
    task: TransferTask,
    number: Int,
    nowMillis: Long,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (task.type.isIncoming) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(space.sm))
        com.drdisagree.teledrive.presentation.components.NumberPill(number = number)
        Spacer(Modifier.width(space.sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = task.displayName,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = bubbleTransferSublabel(task, nowMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // vc191 S11: fixed row height — a wrapping sublabel changed the
                // row (and panel) height as speed digits changed per tick.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        when (task.state) {
            TransferState.RUNNING -> IconButton(
                onClick = { onPause(task.id) },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Filled.Pause,
                    contentDescription = stringResource(Res.string.common_pause),
                    modifier = Modifier.size(16.dp)
                )
            }
            TransferState.PAUSED -> IconButton(
                onClick = { onResume(task.id) },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(Res.string.common_resume),
                    modifier = Modifier.size(16.dp)
                )
            }
            // vc189 Note 17 §5.2.2: QUEUED rows get a real resume action too —
            // resume(id) now kicks the worker for them (§5.2.1), which is the
            // recovery path when a worker died with rows still queued.
            TransferState.QUEUED -> IconButton(
                onClick = { onResume(task.id) },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(Res.string.common_resume),
                    modifier = Modifier.size(16.dp)
                )
            }
            else -> Unit
        }
        if (
            task.state == TransferState.RUNNING ||
            task.state == TransferState.QUEUED ||
            task.state == TransferState.PAUSED
        ) {
            IconButton(
                onClick = { onCancel(task.id) },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(Res.string.common_cancel),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun bubbleTransferSublabel(task: TransferTask, nowMillis: Long): String =
    when (task.state) {
        TransferState.RUNNING -> {
            val speed = effectiveSpeedBytesPerSecond(task, nowMillis)
            if (speed > 0) {
                "${Formatters.percent(task.progress)} · ${Formatters.speed(speed)}"
            } else {
                Formatters.percent(task.progress)
            }
        }
        TransferState.QUEUED ->
            "${stringResource(Res.string.common_backup_queued)} · ${Formatters.percent(task.progress)}"
        TransferState.PAUSED ->
            "${stringResource(Res.string.transfers_section_paused)} · ${Formatters.percent(task.progress)}"
        else -> Formatters.percent(task.progress)
    }

/**
 * The bottom strip: a slim bar centred at the bottom of the content area — live ↑/↓
 * speeds, the active count, the overall progress bar and the session totals — that
 * expands upward into the SAME panel the bubble opens and hides to a small centred
 * handle tab. A second shell over the shared panel, not a second implementation.
 *
 * vc208 F3: the bar is draggable (bubbleGestures drag-vs-tap, like the bubble) and
 * its displacement from the default spot persists in the store; the centred bottom
 * spot above is only the first-run / zero-delta position.
 */
@Composable
private fun StripShell(
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    nowMillis: Long,
    actions: TransferWidgetActions,
    accent: WidgetAccent?,
    store: AndroidTransferBubbleStore,
    mediaViewerOpen: Boolean,
    onOpenTransfers: () -> Unit,
    bottomLiftDp: Float
) {
    var userHidden by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    // vc191 S11: measured panel size at shell level, not inside the panel-open
    // conditional (same reset-on-every-open re-anchor as the bubble shell had).
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    // vc208 F3: the strip's dragged delta from its default spot (null = never
    // dragged), restored from the store once, exactly like the bubble's
    // position in BubbleShell; the visible offset is always the sanitized,
    // clamped resolution of this raw state (TransferStripLayout).
    var stripDelta by remember { mutableStateOf<BubbleOffset?>(null) }
    var stripPositionApplied by remember { mutableStateOf(false) }
    val storedStripPosition by store.stripPosition.collectAsState()
    // vc210: the opened panel's persisted drag delta (store-level collect).
    val storedPanelDelta by store.panelDelta.collectAsState()
    LaunchedEffect(storedStripPosition) {
        if (!stripPositionApplied && storedStripPosition != null) {
            stripDelta = storedStripPosition
            stripPositionApplied = true
        }
    }
    val stripDrag = remember { BubbleDragSession() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // vc188 Note 8: the strip has no bubbleVisibility seam, so this is its
        // equivalent gate — the first statement inside the layout, below the
        // userHidden / panelOpen remembers above, so that state survives a
        // viewer visit. While a media viewer is open the strip, its accent
        // handle tab and its panel all render nothing.
        if (mediaViewerOpen) return@BoxWithConstraints
        val windowWidth = maxWidth.value
        // vc189 Note 8: while the Files selection action bar is showing, the
        // strip's whole layout area shrinks by the claimed lift, so the bar,
        // its expanded panel and its hidden handle tab all stack ABOVE the
        // selection bar instead of being overlapped by it. Nothing about the
        // strip's own behaviour changes — same content, same tap, same panel.
        val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
        // vc238: the mini-player and the selection bar stack
        // (selection above mini), so their lifts add on top of the
        // nav lift carried by bottomLiftDp (slice E param).
        val miniVisible by MiniPlayerPresence.visible.collectAsState()
        val miniLiftDp = if (miniVisible) MINI_PLAYER_LIFT_DP else 0f
        val windowHeight = (maxHeight.value - bottomLiftDp -
            selectionLiftDp - miniLiftDp).coerceAtLeast(0f)
        val densityFloat = LocalDensity.current.density
        val accentCol = accentColor(accent)

        if (userHidden) {
            val tab = TransferStripLayout.tabOffset(windowWidth, windowHeight)
            Surface(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (tab.x * density).roundToInt(),
                            (tab.y * density).roundToInt()
                        )
                    }
                    .size(
                        TransferStripLayout.TAB_WIDTH_DP.dp,
                        TransferStripLayout.TAB_HEIGHT_DP.dp
                    )
                    .clickable { userHidden = false },
                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                color = accentCol,
                shadowElevation = 6.dp
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = stringResource(Res.string.bubble_show_transfers),
                        modifier = Modifier.size(16.dp),
                        tint = onAccentColor(accent)
                    )
                }
            }
            return@BoxWithConstraints
        }

        val stripWidth = TransferStripLayout.stripWidth(windowWidth)
        // vc208 F3: the bar's visible top-left — the default spot displaced
        // by the persisted drag delta, sanitized and clamped into the
        // current window on every frame (raw delta state survives a
        // transient shrink untouched, same discipline as the bubble shell).
        val strip = TransferStripLayout.resolveStripOffset(
            stripDelta, windowWidth, windowHeight
        )
        if (panelOpen) {
            val panelHeightDp = if (panelSize == IntSize.Zero) {
                estimatePanelHeightDp((state.active + state.paused).size)
            } else {
                panelSize.height / densityFloat
            }
            val panelWidthDp = if (panelSize == IntSize.Zero) {
                stripWidth
            } else {
                panelSize.width / densityFloat
            }
            TransferBubblePanel(
                state = state,
                summary = summary,
                nowMillis = nowMillis,
                // vc208 F3: the panel anchors on the bar's CURRENT spot,
                // so it follows the bar wherever it was dragged.
                // vc210: the shell supplies only that ANCHOR; the panel
                // resolves its own dragged position from the persisted delta.
                anchorOffset = TransferStripLayout.panelOffset(
                    strip = strip,
                    panelWidth = panelWidthDp,
                    panelHeight = panelHeightDp,
                    windowWidth = windowWidth,
                    windowHeight = windowHeight
                ),
                windowWidth = windowWidth,
                // vc212: the panel's drag/clamp budget excludes the strip's
                // home band (see TransferStripLayout.panelWindowHeight), so
                // even a dragged panel cannot slide down over the spot the
                // bar returns to, nor over the bottom navigation.
                windowHeight = TransferStripLayout.panelWindowHeight(windowHeight),
                persistedPanelDelta = storedPanelDelta,
                onSavePanelDelta = { delta -> store.savePanelDelta(delta.x, delta.y) },
                onSizeChanged = { panelSize = it },
                actions = actions,
                accent = accent,
                onHide = {
                    panelOpen = false
                    userHidden = true
                },
                onOpenTransfers = {
                    panelOpen = false
                    onOpenTransfers()
                },
                widthDp = stripWidth
            )
        }

        // vc212: while the panel is open the bar is not composed at all —
        // the panel is the one transfers surface, exactly as the bubble
        // shell's PANEL branch replaces the bubble. Before, the bar was
        // composed unconditionally AFTER the panel, so it drew over the
        // panel's bottom band and cut the "Open Transfers" button in half
        // whenever the (draggable) panel's bottom entered the bar's band.
        if (TransferStripLayout.stripBarVisible(panelOpen, userHidden)) {
        Surface(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (strip.x * density).roundToInt(),
                        (strip.y * density).roundToInt()
                    )
                }
                .width(stripWidth.dp)
                .height(TransferStripLayout.BAR_HEIGHT_DP.dp)
                // vc208 F3: the bar is FREE — drag it anywhere. It reuses the
                // bubble's drag-vs-tap gesture (bubbleGestures): movement
                // past the touch slop is a drag, anything less is the tap
                // the bar has always had (toggle the panel), so no tap or
                // button behaviour is stolen — the bar carries no buttons of
                // its own, its whole row IS the tap target, and the drag
                // lives on that same row's background. The panel's own list
                // scrolling is untouched: the gesture sits on the bar only,
                // never on the panel. Persist happens ONCE on release, as a
                // delta from the default spot; a cancelled drag restores
                // the pre-drag delta and persists nothing.
                .bubbleGestures(
                    onDragStart = {
                        stripPositionApplied = true
                        stripDrag.begin(
                            TransferStripLayout.resolveStripOffset(
                                stripDelta, windowWidth, windowHeight
                            )
                        )
                    },
                    onDragDelta = { dxDp, dyDp ->
                        // Deltas accumulate from the EFFECTIVE (visible)
                        // offset, derived from live state here — the same
                        // discipline as the bubble shell's drag.
                        val effective = TransferStripLayout.resolveStripOffset(
                            stripDelta, windowWidth, windowHeight
                        )
                        val moved = TransferStripLayout.stripMovedBy(
                            effective, dxDp, dyDp, windowWidth, windowHeight
                        )
                        stripDelta = TransferStripLayout.deltaForOffset(
                            moved, windowWidth, windowHeight
                        )
                    },
                    onDragFinished = {
                        val effective = TransferStripLayout.resolveStripOffset(
                            stripDelta, windowWidth, windowHeight
                        )
                        stripDrag.complete(effective)?.let { final ->
                            val delta = TransferStripLayout.deltaForOffset(
                                final, windowWidth, windowHeight
                            )
                            store.saveStripPosition(delta.x, delta.y)
                        }
                    },
                    onDragCancelled = {
                        stripDrag.cancel()?.let { restore ->
                            stripDelta = TransferStripLayout.deltaForOffset(
                                restore, windowWidth, windowHeight
                            )
                        }
                    },
                    onClick = { panelOpen = !panelOpen }
                ),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    // vc189 Note 9: tighter horizontal rhythm to match the
                    // compact 36 dp bar height — same children, same order.
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = accentCol
                )
                Text(
                    text = Formatters.speed(summary.uploadingSpeedBytesPerSecond),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    Icons.Filled.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = Formatters.speed(summary.downloadingSpeedBytesPerSecond),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    // Running is running only (2026-12-24):
                    // queued+running+paused labelled "active"
                    // read as that many uploads at once.
                    text = transferRunningWaitingLabel(
                        running = state.unfinishedTotals?.let {
                            it.runningUploadingCount +
                                it.runningDownloadingCount
                        } ?: (summary.uploadingActive +
                            summary.downloadingActive),
                        waiting = state.unfinishedTotals?.queuedCount
                            ?: summary.queuedCount,
                        paused = state.pausedTotal
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { summary.overallProgress },
                    modifier = Modifier.weight(1f).height(4.dp),
                    color = accentCol,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                // vc234: batch counts instead of the unfinished-only byte
                // totals (whose numerator reset as each file finished).
                // Both directions running: one compact count pair each;
                // otherwise the summed "done of total · left".
                Text(
                    text = when {
                        summary.counts.uploading.hasWork &&
                            summary.counts.downloading.hasWork ->
                            stringResource(
                                Res.string.bubble_counts_both,
                                summary.counts.uploading.done,
                                summary.counts.uploading.total,
                                summary.counts.downloading.done,
                                summary.counts.downloading.total
                            )
                        summary.counts.hasWork -> stringResource(
                            Res.string.bubble_counts_done,
                            summary.counts.overall.done,
                            summary.counts.overall.total,
                            summary.counts.overall.left
                        )
                        else -> stringResource(Res.string.bubble_no_active)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    // vc189 Note 17 §5.4.1: ellipsize cleanly instead of the
                    // default Clip, which cut the text mid-glyph at the bar's
                    // right edge (the garbled totals in the field recording).
                    // weight(fill=false) lets this text shrink/ellipsize
                    // before the progress bar is starved to zero width.
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    if (panelOpen) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    contentDescription = stringResource(Res.string.bubble_show_transfers),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        } // vc212: end of stripBarVisible — bar composed only while panel closed.
    }
}

/** First-frame estimate; the measured size replaces it after one layout. */
private fun estimatePanelHeightDp(listedCount: Int): Float =
    // 330f baseline + ~62f for the vc187 "Open Transfers" button row.
    392f + minOf(listedCount, PANEL_LIST_VISIBLE_ROWS) * 40f

private const val PANEL_WIDTH_DP = 352f

/** The panel list's height cap: rows scroll beneath it, none are dropped. */
private const val PANEL_LIST_MAX_HEIGHT_DP = 240f

/** Rows visible under the height cap — only for the first-frame estimate. */
private const val PANEL_LIST_VISIBLE_ROWS = 6
