package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetPlacement
import com.drdisagree.teledrive.domain.model.widgetColourFor
import com.drdisagree.teledrive.domain.model.widgetPlacementFor
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.bubble_hide
import com.drdisagree.teledrive.resources.bubble_more
import com.drdisagree.teledrive.resources.bubble_no_active
import com.drdisagree.teledrive.resources.bubble_open_transfers
import com.drdisagree.teledrive.resources.bubble_show_transfers
import com.drdisagree.teledrive.resources.common_backup_queued
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_pause
import com.drdisagree.teledrive.resources.common_resume
import com.drdisagree.teledrive.resources.transfers_section_paused
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The transfer-widget family on Android (vc261, parity with the
 * PC/shared family of 2026-12-24): Clean Card (wide flat card,
 * progress bar + honest chips, tap grows the panel upward),
 * Capsule (round pill, ring + percent, drag snaps to the nearest
 * edge, tap blooms) and Pranto Island (top-centre pill, idle dot,
 * stretch announce, live percent with Up/Down speeds, All done,
 * melt to dot). All three share one spacious panel, are draggable
 * with the place remembered per widget, hide by a separate button
 * to a corner tab (tap returns, hiding never pauses anything),
 * and never paint inside a viewer — [mediaViewerOpen] is the
 * Preview/LocalPreview presence claim (video, photo, PDF, HTML,
 * TXT and archive all live under those screens), and the gate
 * sits below every remember so panel/anchor state survives a
 * viewer visit untouched.
 *
 * The content rect is the window below the status bar and above
 * the bottom stack (floating nav + mini-player + selection bar),
 * so anchors, snap and corner tabs can never park over them.
 * Widgets only read [TransfersUiState] and call the existing
 * pause/resume/cancel/retry controls — the engine is untouched.
 */
@Composable
internal fun TransferWidgetFamily(
    store: AndroidTransferBubbleStore,
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    nowMillis: Long,
    actions: TransferWidgetActions,
    mediaViewerOpen: Boolean,
    onOpenTransfers: () -> Unit,
    bottomLiftDp: Float
) {
    val loaded by store.loaded.collectAsState()
    // Cold start: render nothing until the persisted family set
    // has loaded. A first frame from defaults would flash the
    // wrong widget at the wrong place, then jump.
    if (!loaded) return
    val enabledEncoded by store.familyEnabled.collectAsState()
    val coloursEncoded by store.familyColours.collectAsState()
    val placementsEncoded by store.familyPlacements.collectAsState()
    val legacyStyle by store.style.collectAsState()
    val legacyColour by store.color.collectAsState()
    val legacyPosition by store.position.collectAsState()
    val legacyStripDelta by store.stripPosition.collectAsState()
    val legacyKind = legacyWidgetKind(legacyStyle)
    val enabled = visibleWidgetKinds(
        gateOpen = true,
        enabled = com.drdisagree.teledrive.domain.model.decodeEnabledWidgets(
            enabledEncoded, legacyKind
        )
    )
    if (enabled.isEmpty()) return
    val legacyAnchor = legacyWidgetAnchor(
        legacyStyle, legacyPosition, legacyStripDelta
    )
    val facts = summary.toWidgetFacts()
    val appDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val density = LocalDensity.current
    val statusTopDp = with(density) {
        WindowInsets.statusBars.getTop(density).toDp().value
    }
    val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
    val miniVisible by MiniPlayerPresence.visible.collectAsState()
    val miniLiftDp = if (miniVisible) MINI_PLAYER_LIFT_DP else 0f

    // Hidden widgets tucking to one corner stack their tabs
    // toward the centre instead of overlapping.
    val placements = TransferWidgetKind.entries.associateWith { kind ->
        widgetPlacementFor(
            placementsEncoded, kind,
            legacyAnchor = legacyAnchor,
            legacyKind = legacyKind
        )
    }
    val hiddenStackIndex = mutableMapOf<TransferWidgetKind, Int>()
    val cornerCounts = mutableMapOf<Pair<Float, Float>, Int>()
    for (kind in TransferWidgetKind.entries) {
        val placement = placements.getValue(kind)
        if (kind in enabled && placement.hidden) {
            val corner = tuckedCorner(placement)
            val index = cornerCounts.getOrDefault(corner, 0)
            hiddenStackIndex[kind] = index
            cornerCounts[corner] = index + 1
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val contentWidthDp = maxWidth.value
        val contentHeightDp = (maxHeight.value - statusTopDp -
            bottomLiftDp - selectionLiftDp - miniLiftDp).coerceAtLeast(0f)
        Box(
            Modifier
                .offset(y = statusTopDp.dp)
                .width(maxWidth)
                .height(contentHeightDp.dp)
        ) {
            for (kind in TransferWidgetKind.entries) {
                if (kind !in enabled) continue
                key(kind) {
                    val spec = widgetColourFor(
                        coloursEncoded, kind,
                        legacySpec = legacyWidgetColourSpec(legacyColour),
                        legacyKind = legacyKind
                    )
                    WidgetHost(
                        kind = kind,
                        state = state,
                        summary = summary,
                        facts = facts,
                        nowMillis = nowMillis,
                        colours = widgetFaceColours(spec, appDark),
                        placement = placements.getValue(kind),
                        hiddenStackIndex = hiddenStackIndex[kind] ?: 0,
                        contentWidthDp = contentWidthDp,
                        contentHeightDp = contentHeightDp,
                        mediaViewerOpen = mediaViewerOpen,
                        actions = actions,
                        onPlacementChange = { next ->
                            store.savePlacement(kind, next)
                        },
                        onOpenTransfers = onOpenTransfers
                    )
                }
            }
        }
    }
}

/** One widget: drag/snap/hide machinery around its face/panel. */
@Composable
private fun WidgetHost(
    kind: TransferWidgetKind,
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    facts: WidgetSummaryFacts,
    nowMillis: Long,
    colours: WidgetFaceColours,
    placement: WidgetPlacement,
    hiddenStackIndex: Int,
    contentWidthDp: Float,
    contentHeightDp: Float,
    mediaViewerOpen: Boolean,
    actions: TransferWidgetActions,
    onPlacementChange: (WidgetPlacement) -> Unit,
    onOpenTransfers: () -> Unit
) {
    var panelOpen by remember(kind) { mutableStateOf(false) }

    // Local anchor owns the resting spot; persisted emissions are
    // adopted only while resting (prefs-echo guard), so a late
    // echo never moves a widget he just placed.
    var anchor by remember(kind) {
        mutableStateOf(placement.centreX to placement.centreY)
    }
    var userMoved by remember(kind) { mutableStateOf(false) }
    var lastPersisted by remember(kind) { mutableStateOf<String?>(null) }
    LaunchedEffect(placement.centreX, placement.centreY) {
        val incoming = encodeWidgetAnchor(placement.centreX, placement.centreY)
        anchor = widgetAnchorOnPersistedEmission(
            anchor, lastPersisted, incoming, userMoved
        ) ?: anchor
    }
    fun persist(next: WidgetPlacement) {
        anchor = next.centreX to next.centreY
        userMoved = true
        lastPersisted = encodeWidgetAnchor(next.centreX, next.centreY)
        onPlacementChange(next)
    }
    fun hide() {
        panelOpen = false
        persist(
            WidgetPlacement(anchor.first, anchor.second, hidden = true)
        )
    }

    // Island announce/done deadlines (stretch on activity start,
    // All done then melt). Other kinds ignore these.
    var announceUntil by remember(kind) { mutableLongStateOf(0L) }
    var doneUntil by remember(kind) { mutableLongStateOf(0L) }
    var previousActive by remember(kind) { mutableStateOf(facts.activeCount) }
    var islandNowMs by remember(kind) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(facts.activeCount, facts.doneCount) {
        val now = System.currentTimeMillis()
        if (activityStarted(previousActive, facts.activeCount)) {
            announceUntil = now + 2_600L
        }
        if (activityFinished(previousActive, facts.activeCount, facts.doneCount)) {
            doneUntil = now + 3_200L
        }
        previousActive = facts.activeCount
        islandNowMs = now
    }
    LaunchedEffect(announceUntil, doneUntil) {
        while (System.currentTimeMillis() < maxOf(announceUntil, doneUntil)) {
            delay(200L)
            islandNowMs = System.currentTimeMillis()
        }
        islandNowMs = System.currentTimeMillis()
    }
    val island = islandFace(
        facts, panelOpen, announceUntil, doneUntil, islandNowMs
    )

    // Viewer gate below every remember above: while a viewer is
    // open the face, its corner tab and its panel all render
    // nothing, and panelOpen/anchor survive the visit.
    if (mediaViewerOpen) return

    if (placement.hidden) {
        CornerTab(
            kind = kind,
            facts = facts,
            colours = colours,
            corner = tuckedCorner(placement),
            stackIndex = hiddenStackIndex,
            contentWidthDp = contentWidthDp,
            contentHeightDp = contentHeightDp,
            onReturn = { persist(placement.copy(hidden = false)) }
        )
        return
    }

    DraggableWidget(
        anchor = anchor,
        contentWidthDp = contentWidthDp,
        contentHeightDp = contentHeightDp,
        // Clean Card panel grows UPWARD from the card: the card
        // (face) keeps its anchored centre, the panel stacks
        // above it, so the thing he tapped never jumps.
        anchorAtFaceCentre = kind == TransferWidgetKind.CLEAN_CARD,
        // While the panel is open the face press-drag would fight
        // the panel list's scroll on touch; the panel header is
        // the drag handle then (the vc210 panel-drag behaviour).
        faceDragEnabled = !panelOpen ||
            kind == TransferWidgetKind.CLEAN_CARD,
        onAnchorPersist = { centre ->
            persist(WidgetPlacement(centre.first, centre.second, hidden = false))
        },
        hideButton = { HideButton(colours, onHide = ::hide) }
    ) { dragHandle ->
        when (kind) {
            TransferWidgetKind.CLEAN_CARD -> Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = panelOpen,
                    enter = expandVertically(
                        expandFrom = Alignment.Bottom,
                        animationSpec = tween(320, easing = FastOutSlowInEasing)
                    ) + fadeIn(tween(220, delayMillis = 160)),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Bottom,
                        animationSpec = tween(240, easing = FastOutSlowInEasing)
                    ) + fadeOut(tween(120))
                ) {
                    SpaciousPanel(
                        state = state, summary = summary, facts = facts,
                        nowMillis = nowMillis, colours = colours,
                        contentWidthDp = contentWidthDp,
                        contentHeightDp = contentHeightDp,
                        actions = actions, dragHandle = dragHandle,
                        onClose = { panelOpen = false },
                        onHide = ::hide,
                        onOpenTransfers = {
                            panelOpen = false
                            onOpenTransfers()
                        }
                    )
                }
                Box(Modifier.onSizeChanged {
                    dragHandle.faceHeightPx = it.height.toFloat()
                }) {
                    CleanCardFace(
                        facts = facts, colours = colours,
                        contentWidthDp = contentWidthDp, actions = actions,
                        onTap = { panelOpen = !panelOpen }
                    )
                }
            }

            TransferWidgetKind.CAPSULE -> Box(
                Modifier.animateContentSize(
                    tween(320, easing = FastOutSlowInEasing)
                )
            ) {
                if (panelOpen) {
                    SettledWords {
                        SpaciousPanel(
                            state = state, summary = summary, facts = facts,
                            nowMillis = nowMillis, colours = colours,
                            contentWidthDp = contentWidthDp,
                            contentHeightDp = contentHeightDp,
                            actions = actions, dragHandle = dragHandle,
                            onClose = { panelOpen = false },
                            onHide = ::hide,
                            onOpenTransfers = {
                                panelOpen = false
                                onOpenTransfers()
                            }
                        )
                    }
                } else {
                    CapsuleFace(
                        facts = facts, colours = colours,
                        contentWidthDp = contentWidthDp, actions = actions,
                        onTap = { panelOpen = true }
                    )
                }
            }

            TransferWidgetKind.ISLAND -> Box(
                Modifier.animateContentSize(
                    tween(340, easing = FastOutSlowInEasing)
                )
            ) {
                when (island) {
                    IslandFace.PANEL -> SettledWords {
                        SpaciousPanel(
                            state = state, summary = summary, facts = facts,
                            nowMillis = nowMillis, colours = colours,
                            contentWidthDp = contentWidthDp,
                            contentHeightDp = contentHeightDp,
                            actions = actions, dragHandle = dragHandle,
                            onClose = { panelOpen = false },
                            onHide = ::hide,
                            onOpenTransfers = {
                                panelOpen = false
                                onOpenTransfers()
                            }
                        )
                    }
                    IslandFace.DOT -> IslandDot(
                        colours = colours,
                        onTap = { panelOpen = true }
                    )
                    IslandFace.ANNOUNCE, IslandFace.LIVE, IslandFace.DONE ->
                        IslandPill(
                            facts = facts, colours = colours,
                            contentWidthDp = contentWidthDp,
                            done = island == IslandFace.DONE,
                            announce = island == IslandFace.ANNOUNCE,
                            onTap = { panelOpen = true }
                        )
                }
            }
        }
    }
}

/**
 * Drag state shared between the face press-drag and the panel
 * header handle. [liveOffsetPx] is the current top-left inside
 * the content rect; the header feeds it drag deltas, the face
 * tracker feeds it absolute positions.
 */
private class WidgetDragHandle {
    var faceHeightPx: Float = 0f
    var liveOffsetPx: Pair<Float, Float> = 0f to 0f
    var onHeaderDragStart: () -> Unit = {}
    var onHeaderDrag: (Float, Float) -> Unit = { _, _ -> }
    var onHeaderDragEnd: () -> Unit = {}
    var onHeaderDragCancel: () -> Unit = {}
}

/**
 * Drag machinery shared by all three widgets: 1:1 tracking in
 * the Initial pass (buttons inside stay buttons, a press that
 * never passes slop is left to the face's own tap), clamped
 * inside the content rect, snap to the nearest content edge on
 * release, position persisted exactly once. The separate hide
 * button rides at the top-end corner, outside the drag/tap
 * surface, so hiding is never a mis-tap on the face.
 */
@Composable
private fun DraggableWidget(
    anchor: Pair<Float, Float>,
    contentWidthDp: Float,
    contentHeightDp: Float,
    anchorAtFaceCentre: Boolean,
    faceDragEnabled: Boolean,
    onAnchorPersist: (Pair<Float, Float>) -> Unit,
    hideButton: @Composable () -> Unit,
    content: @Composable (WidgetDragHandle) -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val handle = remember { WidgetDragHandle() }
    var contentWidthPx by remember { mutableFloatStateOf(0f) }
    var contentHeightPx by remember { mutableFloatStateOf(0f) }
    var dragOffset by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val currentOnPersist by rememberUpdatedState(onAnchorPersist)
    val currentFaceDragEnabled by rememberUpdatedState(faceDragEnabled)

    val containerWidthPx = contentWidthDp * density.density
    val containerHeightPx = contentHeightDp * density.density
    val marginPx = with(density) { 12.dp.toPx() }
    // Room reserved at top/end so the hide button never covers
    // the face's own words or controls.
    val reservePx = with(density) { 14.dp.toPx() }
    val totalWidthPx = contentWidthPx + reservePx
    val totalHeightPx = contentHeightPx + reservePx
    val maxXPx = (containerWidthPx - totalWidthPx - marginPx)
        .coerceAtLeast(marginPx)
    val maxYPx = (containerHeightPx - totalHeightPx - marginPx)
        .coerceAtLeast(marginPx)
    // Anchor point inside the content: face centre for the card
    // (panel grows above a stationary card), content centre for
    // the pill/island bloom.
    val anchorPointY = if (anchorAtFaceCentre && handle.faceHeightPx > 0f) {
        totalHeightPx - handle.faceHeightPx / 2f
    } else {
        totalHeightPx / 2f
    }
    val restingX = (anchor.first * containerWidthPx - totalWidthPx / 2f)
        .coerceIn(marginPx, maxXPx)
    val restingY = (anchor.second * containerHeightPx - anchorPointY)
        .coerceIn(marginPx, maxYPx)
    val liveX = dragOffset?.first ?: restingX
    val liveY = dragOffset?.second ?: restingY
    val currentLiveX by rememberUpdatedState(liveX)
    val currentLiveY by rememberUpdatedState(liveY)
    val currentMaxX by rememberUpdatedState(maxXPx)
    val currentMaxY by rememberUpdatedState(maxYPx)
    val currentTotalW by rememberUpdatedState(totalWidthPx)
    val currentTotalH by rememberUpdatedState(totalHeightPx)
    val currentAnchorPointY by rememberUpdatedState(anchorPointY)
    val currentContainerW by rememberUpdatedState(containerWidthPx)
    val currentContainerH by rememberUpdatedState(containerHeightPx)

    fun snapAndPersist(fromX: Float, fromY: Float) {
        val snapped = snapWidgetOffsetToNearestEdge(
            fromX, fromY,
            currentTotalW, currentTotalH,
            currentContainerW, currentContainerH,
            marginPx
        )
        scope.launch {
            val animX = Animatable(fromX)
            val animY = Animatable(fromY)
            launch {
                animX.animateTo(
                    snapped.first,
                    tween(200, easing = FastOutSlowInEasing)
                ) {
                    dragOffset = value to (dragOffset?.second ?: snapped.second)
                }
            }
            animY.animateTo(
                snapped.second,
                tween(200, easing = FastOutSlowInEasing)
            ) {
                dragOffset = (dragOffset?.first ?: snapped.first) to value
            }
            currentOnPersist(
                widgetCentreFraction(
                    snapped.first, currentTotalW, currentContainerW
                ) to (
                    (snapped.second + currentAnchorPointY) /
                        currentContainerH.coerceAtLeast(1f)
                    ).coerceIn(0f, 1f)
            )
            dragOffset = null
        }
    }

    // Panel header handle: deltas accumulate on the live offset,
    // clamped; release snaps and persists once, cancel restores.
    var headerStart by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    handle.liveOffsetPx = liveX to liveY
    handle.onHeaderDragStart = {
        headerStart = currentLiveX to currentLiveY
        dragOffset = headerStart
    }
    handle.onHeaderDrag = { dxPx, dyPx ->
        val current = dragOffset ?: (currentLiveX to currentLiveY)
        dragOffset = (current.first + dxPx).coerceIn(marginPx, currentMaxX) to
            (current.second + dyPx).coerceIn(marginPx, currentMaxY)
    }
    handle.onHeaderDragEnd = {
        val end = dragOffset
        headerStart = null
        if (end != null) snapAndPersist(end.first, end.second)
    }
    handle.onHeaderDragCancel = {
        dragOffset = null
        headerStart = null
    }

    Box(
        modifier = Modifier
            .offset {
                IntOffset(liveX.roundToInt(), liveY.roundToInt())
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        if (!event.buttons.isPrimaryPressed) continue
                        if (!currentFaceDragEnabled) continue
                        val down = event.changes.firstOrNull() ?: continue
                        // Clean Card with its panel open: only a
                        // press on the card face itself drags; a
                        // press in the panel belongs to the panel
                        // (list scroll, buttons, header handle).
                        if (anchorAtFaceCentre && handle.faceHeightPx > 0f) {
                            val faceTop = currentTotalH - handle.faceHeightPx
                            if (down.position.y < faceTop) continue
                        }
                        val grabX = down.position.x
                        val grabY = down.position.y
                        val startX = currentLiveX
                        val startY = currentLiveY
                        var liveOffsetX = startX
                        var liveOffsetY = startY
                        val tracker = WidgetDragTracker(grabX, grabY)
                        var released = false
                        while (!released) {
                            val moveEvent = awaitPointerEvent(
                                PointerEventPass.Initial
                            )
                            val change = moveEvent.changes
                                .firstOrNull { it.id == down.id }
                                ?: break
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            if (tracker.move(
                                    change.position.x,
                                    change.position.y
                                )
                            ) {
                                change.consume()
                                liveOffsetX = dragOffsetFromLocal(
                                    start = startX,
                                    grabLocal = grabX,
                                    currentLocal = change.position.x,
                                    currentTranslation = liveOffsetX,
                                    min = marginPx,
                                    max = currentMaxX
                                )
                                liveOffsetY = dragOffsetFromLocal(
                                    start = startY,
                                    grabLocal = grabY,
                                    currentLocal = change.position.y,
                                    currentTranslation = liveOffsetY,
                                    min = marginPx,
                                    max = currentMaxY
                                )
                                dragOffset = liveOffsetX to liveOffsetY
                            }
                        }
                        when (tracker.finish(cancelled = !released)) {
                            WidgetDragOutcome.TAP -> dragOffset = null
                            WidgetDragOutcome.PERSIST ->
                                snapAndPersist(liveOffsetX, liveOffsetY)
                            WidgetDragOutcome.RESTORE,
                            WidgetDragOutcome.NONE -> dragOffset = null
                        }
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .padding(top = 14.dp, end = 14.dp)
                .onSizeChanged {
                    contentWidthPx = it.width.toFloat()
                    contentHeightPx = it.height.toFloat()
                }
        ) {
            content(handle)
        }
        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            hideButton()
        }
    }
}

/** Separate round hide button — never part of the face tap. */
@Composable
private fun HideButton(colours: WidgetFaceColours, onHide: () -> Unit) {
    val description = stringResource(Res.string.bubble_hide)
    Surface(
        shape = CircleShape,
        color = Color(colours.textArgb),
        contentColor = Color(colours.faceArgb),
        shadowElevation = 4.dp,
        modifier = Modifier.size(28.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = onHide)
                .semantics { contentDescription = description }
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Hidden state: a small tab tucked into the nearest content
 * corner. One tap brings the widget back to its anchor.
 * Hiding never pauses, cancels or otherwise touches transfers.
 */
@Composable
private fun CornerTab(
    kind: TransferWidgetKind,
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    corner: Pair<Float, Float>,
    stackIndex: Int,
    contentWidthDp: Float,
    contentHeightDp: Float,
    onReturn: () -> Unit
) {
    val density = LocalDensity.current
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var tabHeightPx by remember { mutableFloatStateOf(0f) }
    val marginPx = with(density) { 12.dp.toPx() }
    val containerWidthPx = contentWidthDp * density.density
    val containerHeightPx = contentHeightDp * density.density
    val widthPx = if (tabWidthPx > 0f) tabWidthPx else with(density) { 110.dp.toPx() }
    val heightPx = if (tabHeightPx > 0f) tabHeightPx else with(density) { 44.dp.toPx() }
    val offsetX = widgetOffsetForCentre(
        corner.first, containerWidthPx, widthPx, marginPx
    )
    val stackPx = with(density) { (stackIndex * 54).dp.toPx() }
    val offsetY = widgetOffsetForCentre(
        corner.second, containerHeightPx, heightPx, marginPx
    ) + if (corner.second < 0.5f) stackPx else -stackPx
    val label = when (kind) {
        TransferWidgetKind.CLEAN_CARD -> "Card"
        TransferWidgetKind.CAPSULE -> "Capsule"
        TransferWidgetKind.ISLAND -> "Island"
    }
    val count = facts.activeCount + facts.pausedCount
    val description = stringResource(Res.string.bubble_show_transfers)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 6.dp,
        modifier = Modifier
            .onSizeChanged {
                tabWidthPx = it.width.toFloat()
                tabHeightPx = it.height.toFloat()
            }
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onReturn)
                .semantics { contentDescription = description }
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Color(colours.accentArgb))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (count > 0) "$label · $count" else label,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * Words appear only when the shape has settled: panel content
 * fades in after the bloom morph is mostly done (Calm Fade
 * sequencing), never mid-stretch.
 */
@Composable
private fun SettledWords(content: @Composable () -> Unit) {
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { settled = true }
    val alpha by animateFloatAsState(
        targetValue = if (settled) 1f else 0f,
        animationSpec = tween(240, delayMillis = 170),
        label = "settledWords"
    )
    Box(Modifier.graphicsLayer {
        this.alpha = settledTextAlpha(0.55f + 0.45f * alpha)
    }) {
        content()
    }
}

/** Gradient progress bar: accent into fade colour, rounded. */
@Composable
private fun GradientProgress(
    progress: Float,
    colours: WidgetFaceColours,
    heightDp: Int = 8
) {
    val track = Color(colours.mutedArgb).copy(alpha = 0.25f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(track)
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(heightDp.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(colours.accentArgb),
                            Color(colours.fadeArgb)
                        )
                    )
                )
        )
    }
}

/** Direction icon chip in the widget's accent (gradient if fade). */
@Composable
private fun DirectionChip(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    sizeDp: Int = 42
) {
    val icon = when (widgetMoment(facts)) {
        WidgetMoment.DOWNLOADING -> Icons.Filled.ArrowDownward
        WidgetMoment.ALL_DONE -> Icons.Filled.Check
        WidgetMoment.BOTH_WAYS, WidgetMoment.IDLE -> Icons.Filled.SwapVert
        else -> Icons.Filled.ArrowUpward
    }
    val accent = Color(colours.accentArgb)
    val onAccent = if (accent.luminance() > 0.45f) {
        Color(0xFF14202E)
    } else {
        Color.White
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(accent, Color(colours.fadeArgb))
                )
            )
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = onAccent,
            modifier = Modifier.size((sizeDp * 0.55f).dp)
        )
    }
}

/** Pause / play / retry: one tap, only the control that applies. */
@Composable
private fun PrimaryControl(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    actions: TransferWidgetActions
) {
    when {
        facts.activeCount > 0 -> IconButton(
            onClick = actions.onPauseAll,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                Icons.Filled.Pause,
                contentDescription = stringResource(Res.string.common_pause),
                tint = Color(colours.textArgb)
            )
        }
        facts.pausedCount > 0 -> IconButton(
            onClick = actions.onResumeAll,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(Res.string.common_resume),
                tint = Color(colours.textArgb)
            )
        }
        facts.failedCount > 0 -> IconButton(
            onClick = actions.onRetryAllFailed,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "Retry failed",
                tint = Color(colours.accentArgb)
            )
        }
        else -> Unit
    }
}

private fun headlineFor(facts: WidgetSummaryFacts): WidgetHeadline =
    widgetHeadline(
        facts = facts,
        speedLabel = if (facts.speedBytesPerSecond > 0) {
            Formatters.speed(facts.speedBytesPerSecond)
        } else {
            null
        },
        etaLabel = etaPlainWords(widgetEtaSeconds(facts))
    )

/** Count chips: labelled facts only, wrapping, never truncated. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountChips(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours
) {
    val chips = widgetChips(facts)
    if (chips.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (chip in chips) {
            val isDone = chip.endsWith(" done")
            val isFailed = chip.endsWith(" failed")
            val bg = when {
                isDone -> Color(0xFF16A34A).copy(alpha = 0.16f)
                isFailed -> Color(0xFFDC2626).copy(alpha = 0.16f)
                else -> Color(colours.accentArgb).copy(alpha = 0.14f)
            }
            val fg = when {
                isDone -> if (colours.darkFace) {
                    Color(0xFF4ADE80)
                } else {
                    Color(0xFF15803D)
                }
                isFailed -> if (colours.darkFace) {
                    Color(0xFFF87171)
                } else {
                    Color(0xFFB91C1C)
                }
                else -> Color(colours.textArgb)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    chip,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Clean Card: wide flat card — icon, plain title/subtitle,
 * gradient progress bar, active/waiting/done chips. Tap grows
 * the panel upward (host stacks it above this card).
 */
@Composable
private fun CleanCardFace(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    contentWidthDp: Float,
    actions: TransferWidgetActions,
    onTap: () -> Unit
) {
    val headline = headlineFor(facts)
    val description = stringResource(Res.string.bubble_show_transfers)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 10.dp,
        modifier = Modifier
            .width(cleanCardWidthDp(contentWidthDp).dp)
            .clickable(role = Role.Button, onClick = onTap)
            .semantics { contentDescription = description }
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DirectionChip(facts, colours)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        headline.title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(colours.textArgb)
                    )
                    Text(
                        headline.subtitle,
                        fontSize = 14.sp,
                        color = Color(colours.mutedArgb)
                    )
                }
                PrimaryControl(facts, colours, actions)
            }
            if (facts.hasProgress || facts.activeCount > 0) {
                GradientProgress(facts.progress, colours)
            }
            CountChips(facts, colours)
        }
    }
}

/**
 * Capsule: round pill with progress ring + percent and plain
 * words beside it — a rectangle for text, so nothing truncates
 * the way the old circle did. Drag snaps to the nearest edge;
 * tap blooms into the shared panel.
 */
@Composable
private fun CapsuleFace(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    contentWidthDp: Float,
    actions: TransferWidgetActions,
    onTap: () -> Unit
) {
    val headline = headlineFor(facts)
    val description = stringResource(Res.string.bubble_show_transfers)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 10.dp,
        modifier = Modifier
            .width(pillWidthDp(contentWidthDp).dp)
            .clickable(role = Role.Button, onClick = onTap)
            .semantics { contentDescription = description }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(
                start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp
            )
        ) {
            ProgressRing(facts, colours)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    headline.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(colours.textArgb)
                )
                Text(
                    headline.subtitle,
                    fontSize = 13.sp,
                    color = Color(colours.mutedArgb)
                )
            }
            PrimaryControl(facts, colours, actions)
        }
    }
}

@Composable
private fun ProgressRing(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours
) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(54.dp)) {
        Canvas(Modifier.size(54.dp)) {
            val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = Color(colours.mutedArgb).copy(alpha = 0.25f),
                startAngle = -90f, sweepAngle = 360f, useCenter = false,
                style = stroke
            )
            val sweep = 360f * facts.progress.coerceIn(0f, 1f)
            if (sweep > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color(colours.accentArgb),
                            Color(colours.fadeArgb)
                        )
                    ),
                    startAngle = -90f, sweepAngle = sweep,
                    useCenter = false, style = stroke
                )
            }
        }
        Text(
            text = when {
                facts.hasProgress -> "${facts.percent}%"
                facts.failedCount > 0 && facts.activeCount == 0 ->
                    "${facts.failedCount}"
                else -> "0%"
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color(colours.textArgb),
            maxLines = 1
        )
        if (facts.failedCount > 0 && facts.activeCount > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFDC2626))
            ) {
                Text(
                    "${facts.failedCount}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}

/** Island at rest: a tiny dot. Tap blooms the panel. */
@Composable
private fun IslandDot(
    colours: WidgetFaceColours,
    onTap: () -> Unit
) {
    val description = stringResource(Res.string.bubble_show_transfers)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 6.dp,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onTap)
            .semantics { contentDescription = description }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(colours.accentArgb),
                                Color(colours.fadeArgb)
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Island live/announce/done pill: stretch announcement on
 * activity start, live percent + up/down speeds together while
 * work moves, All done before melting back to the dot.
 */
@Composable
private fun IslandPill(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    contentWidthDp: Float,
    done: Boolean,
    announce: Boolean,
    onTap: () -> Unit
) {
    val headline = headlineFor(facts)
    val description = stringResource(Res.string.bubble_show_transfers)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 10.dp,
        modifier = Modifier
            .width(pillWidthDp(contentWidthDp).dp)
            .clickable(role = Role.Button, onClick = onTap)
            .semantics { contentDescription = description }
    ) {
        Column(
            modifier = Modifier.padding(
                start = 14.dp, end = 18.dp, top = 12.dp, bottom = 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DirectionChip(facts, colours, sizeDp = 38)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            done -> "All done"
                            announce -> headline.title + " started"
                            else -> headline.title
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(colours.textArgb)
                    )
                    Text(
                        text = when {
                            done -> "${facts.doneCount} done"
                            facts.uploadSpeedBytesPerSecond > 0 &&
                                facts.downloadSpeedBytesPerSecond > 0 ->
                                "Up " + Formatters.speed(
                                    facts.uploadSpeedBytesPerSecond
                                ) + " · Down " + Formatters.speed(
                                    facts.downloadSpeedBytesPerSecond
                                )
                            else -> headline.subtitle
                        },
                        fontSize = 13.sp,
                        color = Color(colours.mutedArgb)
                    )
                }
                if (facts.hasProgress && !done) {
                    Text(
                        "${facts.percent}%",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(colours.accentArgb)
                    )
                }
            }
            if (!done && (facts.hasProgress || facts.activeCount > 0)) {
                GradientProgress(facts.progress, colours, heightDp = 6)
            }
        }
    }
}

/**
 * The one spacious panel inside all three widgets: roomy rows
 * with a progress bar under each row's words, counts as chips,
 * and bottom actions as separated pill buttons below a divider
 * that wrap instead of cramming. No blank lines when idle, no
 * ellipsised totals, "+N more" instead of a silent row cap.
 * The header is the drag handle while the panel is open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpaciousPanel(
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    facts: WidgetSummaryFacts,
    nowMillis: Long,
    colours: WidgetFaceColours,
    contentWidthDp: Float,
    contentHeightDp: Float,
    actions: TransferWidgetActions,
    dragHandle: WidgetDragHandle,
    onClose: () -> Unit,
    onHide: () -> Unit,
    onOpenTransfers: () -> Unit
) {
    val headline = headlineFor(facts)
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 14.dp,
        modifier = Modifier.width(widgetPanelWidthDp(contentWidthDp).dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (widgetMoment(facts)) {
                        WidgetMoment.UPLOADING -> "Uploads"
                        WidgetMoment.DOWNLOADING -> "Downloads"
                        WidgetMoment.BOTH_WAYS -> "Uploads + Downloads"
                        else -> "Transfers"
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(colours.textArgb),
                    modifier = Modifier
                        .weight(1f)
                        .pointerInput(dragHandle) {
                            detectDragGestures(
                                onDragStart = { dragHandle.onHeaderDragStart() },
                                onDragEnd = { dragHandle.onHeaderDragEnd() },
                                onDragCancel = {
                                    dragHandle.onHeaderDragCancel()
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragHandle.onHeaderDrag(
                                        dragAmount.x, dragAmount.y
                                    )
                                }
                            )
                        }
                )
                if (facts.hasProgress) {
                    Text(
                        "${facts.percent}%",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(colours.accentArgb)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Close panel",
                        tint = Color(colours.mutedArgb)
                    )
                }
            }
            if (facts.hasProgress || facts.totalBytes > 0) {
                GradientProgress(facts.progress, colours, heightDp = 10)
                Text(
                    text = buildString {
                        val overall = summary.counts.overall
                        if (overall.hasWork) {
                            append("${overall.done} of ${overall.total} done")
                            append(" · ${overall.left} left")
                        }
                        if (facts.totalBytes > 0) {
                            if (isNotEmpty()) append(" · ")
                            append(Formatters.bytes(facts.transferredBytes))
                            append(" of ")
                            append(Formatters.bytes(facts.totalBytes))
                        }
                        if (facts.speedBytesPerSecond > 0) {
                            append(" · ")
                            append(Formatters.speed(facts.speedBytesPerSecond))
                        }
                        etaPlainWords(widgetEtaSeconds(facts))?.let {
                            append(" · ")
                            append(it)
                        }
                        facts.stageLabel?.let {
                            append(" · ")
                            append(it)
                        }
                    },
                    fontSize = 14.sp,
                    color = Color(colours.mutedArgb)
                )
            } else {
                Text(
                    headline.subtitle,
                    fontSize = 14.sp,
                    color = Color(colours.mutedArgb)
                )
            }
            // Per-direction batch truth, wrapping — the counts the
            // old panel's direction rows carried.
            val uploading = summary.counts.uploading
            val downloading = summary.counts.downloading
            if (uploading.hasWork && downloading.hasWork) {
                Text(
                    text = "Uploading ${uploading.done} of ${uploading.total}" +
                        " · Downloading ${downloading.done} of " +
                        "${downloading.total}",
                    fontSize = 13.sp,
                    color = Color(colours.mutedArgb)
                )
            }
            CountChips(facts, colours)
            val listed = panelListedTasks(state)
            if (listed.isNotEmpty()) {
                HorizontalDivider(
                    color = Color(colours.mutedArgb).copy(alpha = 0.25f)
                )
                val totalRows = facts.activeCount + facts.pausedCount
                LazyColumn(
                    modifier = Modifier.heightIn(
                        max = minOf(
                            380f,
                            (contentHeightDp - 360f).coerceAtLeast(120f)
                        ).dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(listed, key = { it.id }) { task ->
                        PanelTaskRow(task, nowMillis, colours, actions)
                    }
                }
                val extra = totalRows - listed.size
                if (extra > 0) {
                    // Rows past the loaded window are reachable here
                    // too (vc241), and the count is said out loud.
                    LaunchedEffect(listed.size) { actions.onLoadMore() }
                    Text(
                        text = stringResource(Res.string.bubble_more, extra) +
                            " in Transfers — load more",
                        fontSize = 13.sp,
                        color = Color(colours.mutedArgb),
                        modifier = Modifier
                            .clickable(role = Role.Button) {
                                actions.onLoadMore()
                            }
                            .padding(vertical = 4.dp)
                    )
                }
            } else if (facts.activeCount == 0 && facts.pausedCount == 0) {
                Text(
                    text = stringResource(Res.string.bubble_no_active),
                    fontSize = 14.sp,
                    color = Color(colours.mutedArgb)
                )
            }
            HorizontalDivider(
                color = Color(colours.mutedArgb).copy(alpha = 0.25f)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (facts.activeCount > 0) {
                    PillAction("Pause all", colours, filled = false) {
                        actions.onPauseAll()
                    }
                }
                if (facts.pausedCount > 0) {
                    PillAction("Resume all", colours, filled = false) {
                        actions.onResumeAll()
                    }
                }
                if (facts.failedCount > 0) {
                    PillAction(
                        "Retry ${facts.failedCount} failed",
                        colours, filled = false
                    ) { actions.onRetryAllFailed() }
                }
                if (summary.completedHistoryCount > 0 &&
                    facts.activeCount == 0 && facts.pausedCount == 0
                ) {
                    PillAction("Clear done", colours, filled = false) {
                        actions.onClearFinished()
                    }
                }
                if (facts.anyCancellable) {
                    PillAction("Cancel all", colours, filled = false) {
                        actions.onCancelAll()
                    }
                }
                PillAction(
                    stringResource(Res.string.bubble_hide),
                    colours, filled = false
                ) { onHide() }
                PillAction(
                    stringResource(Res.string.bubble_open_transfers),
                    colours, filled = true
                ) { onOpenTransfers() }
            }
        }
    }
}

/** Separated pill button below the panel divider. */
@Composable
private fun PillAction(
    label: String,
    colours: WidgetFaceColours,
    filled: Boolean,
    onClick: () -> Unit
) {
    val accent = Color(colours.accentArgb)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (filled) accent else Color.Transparent,
        contentColor = if (filled) {
            if (accent.luminance() > 0.45f) Color(0xFF14202E) else Color.White
        } else {
            Color(colours.textArgb)
        },
        modifier = Modifier
            .then(
                if (filled) {
                    Modifier
                } else {
                    Modifier.border(
                        1.dp,
                        Color(colours.mutedArgb).copy(alpha = 0.45f),
                        RoundedCornerShape(999.dp)
                    )
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

/** One roomy panel row: words first, its own bar underneath. */
@Composable
private fun PanelTaskRow(
    task: TransferTask,
    nowMillis: Long,
    colours: WidgetFaceColours,
    actions: TransferWidgetActions
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(colours.accentArgb).copy(alpha = 0.14f))
        ) {
            Icon(
                if (task.type.isIncoming || task.type.isReportOnly) {
                    Icons.Filled.ArrowDownward
                } else {
                    Icons.Filled.ArrowUpward
                },
                contentDescription = null,
                tint = Color(colours.accentArgb),
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                task.displayName,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(colours.textArgb),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = panelTaskSublabel(task, nowMillis),
                fontSize = 13.sp,
                color = Color(colours.mutedArgb)
            )
            if (task.sizeBytes > 0) {
                GradientProgress(task.progress, colours, heightDp = 6)
            }
        }
        Spacer(Modifier.width(6.dp))
        when (task.state) {
            TransferState.RUNNING -> IconButton(
                onClick = { actions.onPause(task.id) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Filled.Pause,
                    contentDescription = stringResource(Res.string.common_pause),
                    tint = Color(colours.textArgb)
                )
            }
            // QUEUED rows get a real resume action too — resume(id)
            // kicks the worker for them, the recovery path when a
            // worker died with rows still queued.
            TransferState.PAUSED, TransferState.QUEUED -> IconButton(
                onClick = { actions.onResume(task.id) },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(Res.string.common_resume),
                    tint = Color(colours.textArgb)
                )
            }
            else -> Unit
        }
        IconButton(
            onClick = { actions.onCancel(task.id) },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(Res.string.common_cancel),
                tint = Color(colours.mutedArgb)
            )
        }
    }
}

@Composable
private fun panelTaskSublabel(task: TransferTask, nowMillis: Long): String =
    when (task.state) {
        TransferState.RUNNING -> {
            val speed = effectiveSpeedBytesPerSecond(task, nowMillis)
            val stage = task.stage?.let {
                when (it.name) {
                    "PREPARING" -> "Preparing…"
                    "SEALING" -> "Sealing…"
                    "JOINING" -> "Joining…"
                    "VERIFYING" -> "Verifying…"
                    else -> null
                }
            }
            buildString {
                if (stage != null) append("$stage · ")
                append("${(task.progress * 100).toInt()}% · ")
                append(Formatters.bytes(task.transferredBytes))
                append(" of ")
                append(Formatters.bytes(task.sizeBytes))
                if (speed > 0) {
                    append(" · ")
                    append(Formatters.speed(speed))
                }
            }
        }
        TransferState.QUEUED ->
            "${stringResource(Res.string.common_backup_queued)} · " +
                Formatters.bytes(task.sizeBytes)
        TransferState.PAUSED ->
            "${stringResource(Res.string.transfers_section_paused)} · " +
                "${(task.progress * 100).toInt()}%"
        else -> task.state.name.lowercase()
            .replaceFirstChar { it.uppercase() }
    }
