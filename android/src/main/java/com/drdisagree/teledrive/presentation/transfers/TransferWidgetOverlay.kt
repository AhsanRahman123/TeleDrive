package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.TransferBubblePresence
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.bubble_counts_both
import com.drdisagree.teledrive.resources.bubble_counts_done
import com.drdisagree.teledrive.resources.bubble_counts_left_percent
import com.drdisagree.teledrive.resources.bubble_counts_of
import com.drdisagree.teledrive.resources.bubble_hide
import com.drdisagree.teledrive.resources.bubble_no_active
import com.drdisagree.teledrive.resources.bubble_show
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The floating transfer widget (vc264): the restored stable
 * pair — the circular tick-mark **bubble** and the **bottom
 * strip** — replacing the vc261-vc263 Clean Card / Capsule /
 * Pranto Island family, which could not be dragged by finger
 * (its drag was gated on a mouse button state a touch never
 * reports). The faces, drag gesture and persisted spots are
 * the pre-family pair's (vc260), adapted only at the seams
 * that changed since: exact transfer counts, the safe area
 * (system insets + nav / mini-player / selection / snackbar
 * chrome + the + button zone), and viewer suppression.
 *
 * Tap either face opens the full Transfers screen directly.
 * Long-press hides to the Show pill; the strip also carries a
 * hide button. Strip and Show pill are one widget at one
 * anchor: hiding returns Show to the strip's spot, dragging
 * either moves both, and the spot persists across screens
 * and restart. Hidden stays hidden until Show is tapped.
 * Never inside a viewer/player; it returns afterwards.
 */
@Composable
fun TransferWidgetOverlay(
    store: AndroidTransferBubbleStore,
    onOpenTransfers: () -> Unit = {}
) {
    val enabled by store.enabled.collectAsState()
    val loaded by store.loaded.collectAsState()
    // Lists reserve dock clearance from the widget's presence,
    // not the nav inset. Media-viewer hiding keeps the lists'
    // inset stable; a master-off widget reserves nothing.
    val present = enabled && loaded
    DisposableEffect(present) {
        TransferBubblePresence.setPresent(present)
        onDispose { TransferBubblePresence.setPresent(false) }
    }
    if (!present) return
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
    // the shared session; every percent/ring/bar derives from
    // them, and the exact running/waiting/paused/failed counts
    // come from the DB aggregate inside summarizeTransfers.
    val progressCounts by viewModel.progressCounts.collectAsStateWithLifecycle()
    val summary = summarizeTransfers(state, nowMillis, progressCounts)
    TransferWidgetShell(
        store = store,
        summary = summary,
        mediaViewerOpen = mediaViewerOpen,
        onOpenTransfers = onOpenTransfers
    )
}

/**
 * The pair itself, split from the ViewModel wiring so the
 * instrumented tests can drive it with finger injection and
 * seeded summaries.
 */
@Composable
internal fun TransferWidgetShell(
    store: AndroidTransferBubbleStore,
    summary: TransferBubbleSummary,
    mediaViewerOpen: Boolean,
    onOpenTransfers: () -> Unit
) {
    val enabled by store.enabled.collectAsState()
    val loaded by store.loaded.collectAsState()
    val style by store.style.collectAsState()
    val colorPreset by store.color.collectAsState()
    val hidden by store.hidden.collectAsState()
    val accent = widgetAccent(colorPreset)
    if (!loaded || !enabled) return

    // Anchor state lives at shell level, below no conditional,
    // so a viewer visit or a style switch returns the widget
    // exactly where it was. Raw state is never snapped by a
    // transient shrink (keyboard, rotation): only the clamped
    // display offset moves, and it returns when the safe area
    // grows back.
    var bubbleRaw by remember { mutableStateOf<BubbleOffset?>(null) }
    var bubbleApplied by remember { mutableStateOf(false) }
    val storedBubble by store.position.collectAsState()
    LaunchedEffect(storedBubble) {
        if (!bubbleApplied && storedBubble != null) {
            bubbleRaw = storedBubble
            bubbleApplied = true
        }
    }
    var stripDelta by remember { mutableStateOf<BubbleOffset?>(null) }
    var stripApplied by remember { mutableStateOf(false) }
    val storedStrip by store.stripPosition.collectAsState()
    LaunchedEffect(storedStrip) {
        if (!stripApplied && storedStrip != null) {
            stripDelta = storedStrip
            stripApplied = true
        }
    }
    val drag = remember { BubbleDragSession() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .zIndex(10f)
    ) {
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
        val miniVisible by MiniPlayerPresence.visible.collectAsState()
        val snackbarLiftDp by WidgetChromePresence.snackbarLiftDp.collectAsState()
        val safeInsets = WindowInsets.safeDrawing
        val imeBottomDp = with(density) {
            WindowInsets.ime.getBottom(density).toDp().value
        }
        val insetLeft = with(density) {
            safeInsets.getLeft(density, layoutDirection).toDp().value
        }
        val insetTop = with(density) {
            safeInsets.getTop(density).toDp().value
        }
        val insetRight = with(density) {
            safeInsets.getRight(density, layoutDirection).toDp().value
        }
        val insetBottom = maxOf(
            with(density) { safeInsets.getBottom(density).toDp().value },
            imeBottomDp
        )
        // App chrome below the safe area: the bottom nav pill
        // zone, the mini-player stack, the Files selection bar
        // and a showing snackbar. The keyboard replaces the
        // bottom stack (the IME inset already covers it).
        val keyboardOpen = imeBottomDp > 0f
        val chromeBottom = if (keyboardOpen) {
            8f
        } else {
            BottomBarHeight.value +
                (if (miniVisible) MINI_PLAYER_LIFT_DP else 0f) +
                selectionLiftDp + snackbarLiftDp
        }
        val safe = WidgetSafeArea(
            left = insetLeft,
            top = insetTop,
            right = (maxWidth.value - insetRight).coerceAtLeast(insetLeft),
            bottom = (maxHeight.value - insetBottom - chromeBottom)
                .coerceAtLeast(insetTop)
        )

        // Effective (visible) top-lefts, clamped into the safe
        // area and clear of the + button zone on every frame.
        fun bubbleEffective(): BubbleOffset {
            val raw = bubbleRaw ?: run {
                val home = TransferBubbleLayout.defaultOffset(
                    safe.width, safe.height
                )
                BubbleOffset(safe.left + home.x, safe.top + home.y)
            }
            // The old clamp reserves the badge overhang at the
            // top/right; run it in safe-area coordinates, then
            // the safe clamp clears the + zone.
            val inSafe = TransferBubbleLayout.clampOffset(
                raw.x - safe.left, raw.y - safe.top,
                safe.width, safe.height
            )
            return clampWidgetInSafeArea(
                BubbleOffset(safe.left + inSafe.x, safe.top + inSafe.y),
                TransferBubbleLayout.BUBBLE_SIZE_DP,
                TransferBubbleLayout.BUBBLE_SIZE_DP,
                safe
            )
        }

        fun stripEffective(): BubbleOffset {
            val resolved = TransferStripLayout.resolveStripOffset(
                stripDelta, safe.width, safe.height
            )
            return clampWidgetInSafeArea(
                BubbleOffset(safe.left + resolved.x, safe.top + resolved.y),
                TransferStripLayout.stripWidth(safe.width),
                TransferStripLayout.BAR_HEIGHT_DP,
                safe
            )
        }

        fun moveBubbleBy(dxDp: Float, dyDp: Float) {
            val effective = bubbleEffective()
            bubbleRaw = clampWidgetInSafeArea(
                BubbleOffset(effective.x + dxDp, effective.y + dyDp),
                TransferBubbleLayout.BUBBLE_SIZE_DP,
                TransferBubbleLayout.BUBBLE_SIZE_DP,
                safe
            )
        }

        fun moveStripBy(dxDp: Float, dyDp: Float) {
            val effective = stripEffective()
            val moved = clampWidgetInSafeArea(
                BubbleOffset(effective.x + dxDp, effective.y + dyDp),
                TransferStripLayout.stripWidth(safe.width),
                TransferStripLayout.BAR_HEIGHT_DP,
                safe
            )
            stripDelta = TransferStripLayout.deltaForOffset(
                BubbleOffset(moved.x - safe.left, moved.y - safe.top),
                safe.width, safe.height
            )
        }

        when (
            bubbleVisibility(
                enabled = true,
                fullscreen = mediaViewerOpen,
                userHidden = hidden
            )
        ) {
            BubbleVisibility.GONE -> Unit
            BubbleVisibility.SHOW -> {
                // One anchor: the pill sits at the widget's
                // top-left; dragging it moves the widget's
                // anchor, tapping it opens the widget there.
                val anchor = when (style) {
                    TransferWidgetStyle.BUBBLE -> bubbleEffective()
                    TransferWidgetStyle.BOTTOM_STRIP -> stripEffective()
                }
                ShowPill(
                    offset = clampWidgetInSafeArea(
                        anchor, SHOW_PILL_WIDTH_DP, SHOW_PILL_HEIGHT_DP, safe
                    ),
                    accent = accent,
                    onDragStart = {
                        bubbleApplied = true
                        stripApplied = true
                        drag.begin(anchor)
                    },
                    onDragDelta = { dx, dy ->
                        when (style) {
                            TransferWidgetStyle.BUBBLE -> moveBubbleBy(dx, dy)
                            TransferWidgetStyle.BOTTOM_STRIP ->
                                moveStripBy(dx, dy)
                        }
                    },
                    onDragFinished = {
                        drag.complete(
                            when (style) {
                                TransferWidgetStyle.BUBBLE ->
                                    bubbleEffective()
                                TransferWidgetStyle.BOTTOM_STRIP ->
                                    stripEffective()
                            }
                        )?.let {
                            when (style) {
                                TransferWidgetStyle.BUBBLE -> {
                                    val pos = bubbleEffective()
                                    store.savePosition(pos.x, pos.y)
                                }
                                TransferWidgetStyle.BOTTOM_STRIP ->
                                    stripDelta?.let { delta ->
                                        store.saveStripPosition(
                                            delta.x, delta.y
                                        )
                                    }
                            }
                        }
                    },
                    onDragCancelled = {
                        drag.cancel()?.let { restore ->
                            when (style) {
                                TransferWidgetStyle.BUBBLE ->
                                    bubbleRaw = restore
                                TransferWidgetStyle.BOTTOM_STRIP ->
                                    stripDelta =
                                        TransferStripLayout.deltaForOffset(
                                            BubbleOffset(
                                                restore.x - safe.left,
                                                restore.y - safe.top
                                            ),
                                            safe.width, safe.height
                                        )
                            }
                        }
                    },
                    onClick = { store.setHidden(false) }
                )
            }
            BubbleVisibility.FACE -> when (style) {
                TransferWidgetStyle.BUBBLE -> TransferBubble(
                    summary = summary,
                    offset = bubbleEffective(),
                    accent = accent,
                    onDragStart = {
                        bubbleApplied = true
                        drag.begin(bubbleEffective())
                    },
                    onDragDelta = { dx, dy -> moveBubbleBy(dx, dy) },
                    onDragFinished = {
                        drag.complete(bubbleEffective())?.let { final ->
                            store.savePosition(final.x, final.y)
                        }
                    },
                    onDragCancelled = {
                        drag.cancel()?.let { restore ->
                            bubbleRaw = restore
                        }
                    },
                    onClick = onOpenTransfers,
                    onLongPress = { store.setHidden(true) }
                )
                TransferWidgetStyle.BOTTOM_STRIP -> TransferStrip(
                    summary = summary,
                    offset = stripEffective(),
                    widthDp = TransferStripLayout.stripWidth(safe.width),
                    accent = accent,
                    onDragStart = {
                        stripApplied = true
                        drag.begin(stripEffective())
                    },
                    onDragDelta = { dx, dy -> moveStripBy(dx, dy) },
                    onDragFinished = {
                        drag.complete(stripEffective())?.let {
                            stripDelta?.let { delta ->
                                store.saveStripPosition(delta.x, delta.y)
                            }
                        }
                    },
                    onDragCancelled = {
                        drag.cancel()?.let { restore ->
                            stripDelta = TransferStripLayout.deltaForOffset(
                                BubbleOffset(
                                    restore.x - safe.left,
                                    restore.y - safe.top
                                ),
                                safe.width, safe.height
                            )
                        }
                    },
                    onClick = onOpenTransfers,
                    onLongPress = { store.setHidden(true) },
                    onHide = { store.setHidden(true) }
                )
            }
        }
    }
}

private const val SHOW_PILL_WIDTH_DP = 68f
private const val SHOW_PILL_HEIGHT_DP = 36f

/**
 * Drag-vs-tap-vs-long-press for the pair, the pre-family
 * gesture: movement past the touch slop is a drag (the
 * release then does NOT tap); a press held past the long-press
 * timeout without moving hides; anything less is a tap. Only
 * an unclaimed press may arm it, so the strip's hide button
 * keeps its own click. A drag whose tracked change vanishes
 * without an up is a cancellation: the shell restores the
 * pre-drag offset and nothing is persisted.
 *
 * No mouse-button gate anywhere: a finger reports no button
 * state, which is exactly how the family widgets became
 * immovable.
 */
private fun Modifier.widgetGestures(
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        down.consume()
        var dragged = false
        var longPressed = false
        var upChange: PointerInputChange? = null
        var cancelled = false
        val downWallTime = System.currentTimeMillis()
        while (true) {
            val remaining = viewConfiguration.longPressTimeoutMillis -
                (System.currentTimeMillis() - downWallTime)
            val event = if (!dragged && !longPressed && remaining > 0) {
                withTimeoutOrNull(remaining) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                // Held still past the long-press timeout.
                longPressed = true
                onLongPress()
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                cancelled = true
                break
            }
            if (!change.pressed) {
                // A hold that produced no move events (and no
                // timeout wakeup) still counts as a long-press
                // by event time, never as a tap.
                if (!dragged && !longPressed &&
                    change.uptimeMillis - down.uptimeMillis >=
                    viewConfiguration.longPressTimeoutMillis
                ) {
                    longPressed = true
                    onLongPress()
                }
                upChange = change
                break
            }
            if (longPressed) continue
            val delta = change.position - change.previousPosition
            if (!dragged &&
                (change.position - down.position).getDistance() >
                viewConfiguration.touchSlop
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
            upChange != null -> when {
                dragged -> onDragFinished()
                longPressed -> Unit
                else -> onClick()
            }
            else -> Unit
        }
    }
}

@Composable
private fun accentColor(accent: WidgetAccent?) =
    accent?.accent ?: MaterialTheme.colorScheme.primary

@Composable
private fun onAccentColor(accent: WidgetAccent?) =
    accent?.onAccent ?: MaterialTheme.colorScheme.onPrimary

private fun widgetStatusText(summary: TransferBubbleSummary): String =
    when (bubbleFace(summary)) {
        BubbleFace.TICK -> "nothing moving"
        BubbleFace.PAUSED -> "${summary.pausedCount} paused"
        BubbleFace.FAILED -> "${summary.failedCount} failed"
        BubbleFace.COUNTS -> transferRunningWaitingLabel(
            running = summary.runningCount,
            waiting = summary.queuedCount,
            paused = summary.pausedCount,
            failed = summary.failedCount
        )
    }

@Composable
private fun TransferBubble(
    summary: TransferBubbleSummary,
    offset: BubbleOffset,
    accent: WidgetAccent?,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    val primary = accentColor(accent)
    val secondary = MaterialTheme.colorScheme.secondary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val hideLabel = stringResource(Res.string.bubble_hide)
    val description = "Transfer widget bubble, " +
        "${widgetStatusText(summary)}. Tap to open Transfers. " +
        "Long-press to hide."
    // The outer Box owns offset/size/gestures and the circular
    // Surface fills it; the count badge is a SIBLING of the
    // Surface (inside, CircleShape would clip it), straddling
    // the top-end perimeter with a surface-coloured border.
    // Its overhang is reserved by the clamp, so bubble + badge
    // stay fully on screen at every edge.
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .size(TransferBubbleLayout.BUBBLE_SIZE_DP.dp)
            .widgetGestures(
                onDragStart, onDragDelta, onDragFinished,
                onDragCancelled, onClick, onLongPress
            )
            .semantics {
                contentDescription = description
                role = Role.Button
                onLongClick(label = hideLabel) {
                    onLongPress()
                    true
                }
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
                    if (bubbleFace(summary) == BubbleFace.COUNTS) {
                        drawArc(
                            color = primary,
                            startAngle = -90f,
                            sweepAngle = 360f *
                                summary.overallProgress.coerceIn(0f, 1f),
                            useCenter = false,
                            style = stroke
                        )
                    }
                }
                when (bubbleFace(summary)) {
                    BubbleFace.TICK -> Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.Center)
                            .size(26.dp),
                        tint = primary
                    )
                    BubbleFace.PAUSED -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = primary
                        )
                        Text(
                            text = "${summary.pausedCount} paused",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    BubbleFace.FAILED -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "${summary.failedCount} failed",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    BubbleFace.COUNTS ->
                        BubbleCountText(summary, primary, secondary)
                }
            }
        }
        if (summary.badgeCount > 0) {
            // A pill, not a fixed circle — width grows with the
            // label so the full actual number (uploading +
            // waiting) fits whole, one line, never wrapped,
            // ellipsized or capped.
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
                    text = Formatters.badgeCount(summary.badgeCount),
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
 * The bubble's count text, measured and auto-shrunk to fit
 * inside the ring (vc238): the true batch counts stay
 * word-for-word ("62 of 88", "26 left - 70%") and the column
 * scales by [TransferBubbleFit.fitScale] so every line sits
 * inside the chord at its own height. One line each, softWrap
 * off: wrapping inside a circle is garble.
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
                icon = Icons.Filled.ArrowUpward, iconSizeDp = 11f,
                iconTint = primary
            ),
            BubbleTextLine(
                text = stringResource(
                    Res.string.bubble_counts_of,
                    downloading.done, downloading.total
                ),
                style = labelMedium.copy(fontWeight = FontWeight.Bold),
                color = null,
                icon = Icons.Filled.ArrowDownward, iconSizeDp = 11f,
                iconTint = secondary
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
                        Res.string.bubble_counts_of,
                        direction.done, direction.total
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
        // Work exists but the first counts emission has not
        // landed yet: direction arrows only, no invented number.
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
                        color = line.color
                            ?: androidx.compose.ui.graphics.Color.Unspecified,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferStrip(
    summary: TransferBubbleSummary,
    offset: BubbleOffset,
    widthDp: Float,
    accent: WidgetAccent?,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onHide: () -> Unit
) {
    val accentCol = accentColor(accent)
    val hideLabel = stringResource(Res.string.bubble_hide)
    val description = "Transfer widget strip, " +
        "${widgetStatusText(summary)}. Tap to open Transfers. " +
        "Long-press to hide."
    Surface(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .width(widthDp.dp)
            .height(TransferStripLayout.BAR_HEIGHT_DP.dp)
            .widgetGestures(
                onDragStart, onDragDelta, onDragFinished,
                onDragCancelled, onClick, onLongPress
            )
            .semantics {
                contentDescription = description
                role = Role.Button
                onLongClick(label = hideLabel) {
                    onLongPress()
                    true
                }
            },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 4.dp),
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
                softWrap = false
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
                softWrap = false
            )
            Text(
                // Running is running only: queued+running+paused
                // labelled "active" read as that many uploads at
                // once. Paused/failed ride along in words.
                text = summary.stageLabel ?: transferRunningWaitingLabel(
                    running = summary.runningCount,
                    waiting = summary.queuedCount,
                    paused = summary.pausedCount,
                    failed = summary.failedCount
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            LinearProgressIndicator(
                progress = { summary.overallProgress },
                modifier = Modifier.weight(1f).height(4.dp),
                color = accentCol,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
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
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            // Hide button: its own click, consumed before the
            // strip's tap/drag gesture can claim the press, so
            // hiding never opens Transfers.
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onHide)
                    .semantics {
                        contentDescription = "Hide transfer widget"
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.VisibilityOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * The hidden state's Show pill, at the widget's own anchor:
 * tap brings the widget back at this spot, drag moves the
 * anchor (and so the widget) with it.
 */
@Composable
private fun ShowPill(
    offset: BubbleOffset,
    accent: WidgetAccent?,
    onDragStart: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragFinished: () -> Unit,
    onDragCancelled: () -> Unit,
    onClick: () -> Unit
) {
    val accentCol = accentColor(accent)
    Surface(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x * density).roundToInt(),
                    (offset.y * density).roundToInt()
                )
            }
            .size(SHOW_PILL_WIDTH_DP.dp, SHOW_PILL_HEIGHT_DP.dp)
            .widgetGestures(
                onDragStart, onDragDelta, onDragFinished,
                onDragCancelled, onClick,
                // Holding Show is still asking to show.
                onLongPress = onClick
            )
            .semantics {
                contentDescription =
                    "Show transfer widget. Tap to show it here. " +
                        "Drag to move it."
                role = Role.Button
            },
        shape = RoundedCornerShape(percent = 50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Filled.Visibility,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accentCol
            )
            Text(
                text = stringResource(Res.string.bubble_show),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}
