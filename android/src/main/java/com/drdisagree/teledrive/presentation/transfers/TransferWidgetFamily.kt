package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetPlacement
import com.drdisagree.teledrive.domain.model.widgetColourFor
import com.drdisagree.teledrive.domain.model.widgetPlacementFor
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.LocalReducedMotion
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.bubble_hide
import com.drdisagree.teledrive.resources.bubble_more
import com.drdisagree.teledrive.resources.bubble_no_active
import com.drdisagree.teledrive.resources.bubble_open_transfers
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
 * The transfer-widget family on Android, vc263 redo.
 *
 * One coordinator owns all three widgets (Clean Card, Capsule,
 * Pranto Island): the safe rect from WindowInsets.safeDrawing +
 * IME + reported app chrome (bottom nav pill zone, mini-player,
 * snackbar, top bar zone), collision arbitration so faces, tabs
 * and the panel never rest on each other or on the FAB zone, a
 * single open panel, and the suppression gates (any viewer,
 * selection mode; keyboard lifts via insets). Individual faces
 * are dumb renderers of coordinator state + [WidgetSummaryFacts];
 * the facts/counts pipeline, panel contents, colour model and
 * persistence encodings are the vc261 ones, kept.
 *
 * Idle is a quiet minimal form (never the big "Nothing moving"
 * card, never fully gone); paused/failed stay findable with
 * status on the face; the chosen colour paints the face; the
 * morph is one opaque shape — background alpha is 1 at every
 * frame, words only after the shape settles, no text scale or
 * crossfade, interruptible spring. Hide is a separate 48dp
 * target inside the widget bounds; the corner tab carries
 * status identity and unhide also lives in Settings and in
 * re-enabling. Hiding never pauses a transfer.
 */
@Composable
internal fun TransferWidgetFamily(
    store: AndroidTransferBubbleStore,
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    nowMillis: Long,
    actions: TransferWidgetActions,
    mediaViewerOpen: Boolean,
    onOpenTransfers: () -> Unit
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
    val enabled = com.drdisagree.teledrive.domain.model.decodeEnabledWidgets(
        enabledEncoded, legacyKind
    )
    if (enabled.isEmpty()) return
    val legacyAnchor = legacyWidgetAnchor(
        legacyStyle, legacyPosition, legacyStripDelta
    )
    val facts = summary.toWidgetFacts()
    val appDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
    val miniVisible by MiniPlayerPresence.visible.collectAsState()
    val snackbarLiftDp by WidgetChromePresence.snackbarLiftDp.collectAsState()
    val reducedMotion = LocalReducedMotion.current

    val placements = TransferWidgetKind.entries.associateWith { kind ->
        widgetPlacementFor(
            placementsEncoded, kind,
            legacyAnchor = legacyAnchor,
            legacyKind = legacyKind
        )
    }

    // Single panel + done/announce deadlines live in the
    // coordinator, below the suppression gate, so a viewer visit
    // or selection mode returns every widget exactly as it was.
    var openPanel by remember { mutableStateOf<TransferWidgetKind?>(null) }
    var announceUntil by remember { mutableLongStateOf(0L) }
    var doneUntil by remember { mutableLongStateOf(0L) }
    var previousActive by remember { mutableStateOf(facts.activeCount) }
    var clockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(facts.activeCount, facts.doneCount) {
        val now = System.currentTimeMillis()
        if (activityStarted(previousActive, facts.activeCount)) {
            announceUntil = now + 2_600L
        }
        if (activityFinished(previousActive, facts.activeCount, facts.doneCount)) {
            doneUntil = now + WIDGET_DONE_MS
        }
        previousActive = facts.activeCount
        clockMs = now
    }
    LaunchedEffect(announceUntil, doneUntil) {
        while (System.currentTimeMillis() < maxOf(announceUntil, doneUntil)) {
            delay(200L)
            clockMs = System.currentTimeMillis()
        }
        clockMs = System.currentTimeMillis()
    }
    val doneTransient = clockMs < doneUntil && facts.doneCount > 0
    val announcing = clockMs < announceUntil && facts.activeCount > 0

    fun formFor(kind: TransferWidgetKind): WidgetForm = widgetFormFor(
        active = facts.activeCount,
        paused = facts.pausedCount,
        failed = facts.failedCount,
        done = facts.doneCount,
        panelOpen = openPanel == kind,
        hidden = placements.getValue(kind).hidden,
        doneTransient = doneTransient
    )
    val forms = enabled.associateWith { formFor(it) }
    LaunchedEffect(forms) { WidgetChromePresence.publishForms(forms) }

    // Suppression gates: never inside any viewer, never over a
    // selection bar. State above survives both.
    if (mediaViewerOpen || selectionLiftDp > 0f) return

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .zIndex(10f)
    ) {
        val windowWidthDp = maxWidth.value
        val windowHeightDp = maxHeight.value
        val safeInsets = WindowInsets.safeDrawing
        val imeBottomDp = with(density) {
            WindowInsets.ime.getBottom(density).toDp().value
        }
        val insetLeft = with(density) { safeInsets.getLeft(density, layoutDirection).toDp().value }
        val insetTop = with(density) { safeInsets.getTop(density).toDp().value }
        val insetRight = with(density) { safeInsets.getRight(density, layoutDirection).toDp().value }
        val insetBottom = maxOf(
            with(density) { safeInsets.getBottom(density).toDp().value },
            imeBottomDp
        )
        // App chrome zones: top bar below the status inset; the
        // bottom nav pill zone above the system nav inset, plus
        // the mini-player stack and a showing snackbar. The
        // keyboard replaces the bottom stack (IME inset already
        // covers it, so chrome bottom drops to just air).
        val keyboardOpen = imeBottomDp > 0f
        val chromeBottom = if (keyboardOpen) {
            0f
        } else {
            BottomBarHeight.value +
                (if (miniVisible) MINI_PLAYER_LIFT_DP else 0f) +
                snackbarLiftDp
        }
        val safe = widgetSafeRect(
            windowWidthDp = windowWidthDp,
            windowHeightDp = windowHeightDp,
            insetLeftDp = insetLeft,
            insetTopDp = insetTop,
            insetRightDp = insetRight,
            insetBottomDp = insetBottom,
            chromeTopDp = WIDGET_TOP_CHROME_DP,
            chromeBottomDp = chromeBottom
        )
        // The + FAB zone (bottom-end above the nav) is an obstacle
        // the arbitration keeps every widget clear of. No FAB
        // presence signal exists without touching Files, so the
        // zone is reserved conservatively on every screen.
        val fabObstacle = if (keyboardOpen) {
            null
        } else {
            WidgetRectDp(
                safe.right - 88f, safe.bottom - 88f,
                safe.right, safe.bottom
            )
        }

        // Measured sizes per kind (face and panel separately), so
        // requested rects are the real bounds, not guesses.
        val measuredFace = remember {
            mutableStateMapOf<TransferWidgetKind, Pair<Float, Float>>()
        }
        val measuredPanel = remember {
            mutableStateMapOf<TransferWidgetKind, Pair<Float, Float>>()
        }
        fun sizeFor(kind: TransferWidgetKind, form: WidgetForm): Pair<Float, Float> {
            val width = widgetFaceWidthDp(kind, form, safe.width)
            val estimatedHeight = when (form) {
                WidgetForm.PANEL -> minOf(460f, safe.height - 24f)
                WidgetForm.HIDDEN -> 52f
                WidgetForm.IDLE_MINIMAL -> 56f
                WidgetForm.ACTIVE -> when (kind) {
                    TransferWidgetKind.CLEAN_CARD -> 112f
                    TransferWidgetKind.CAPSULE -> 80f
                    TransferWidgetKind.ISLAND -> 76f
                }
                else -> 68f
            }
            val known = if (form == WidgetForm.PANEL) {
                measuredPanel[kind]
            } else {
                measuredFace[kind]
            }
            return if (known != null) {
                width to known.second.coerceIn(48f, safe.height)
            } else {
                width to estimatedHeight
            }
        }

        val requested = enabled.associateWith { kind ->
            val form = forms.getValue(kind)
            val (width, height) = sizeFor(kind, form)
            val placement = placements.getValue(kind)
            val anchor = widgetAnchorFor(
                kind, placement.centreX, placement.centreY
            )
            val (x, y) = if (form == WidgetForm.HIDDEN) {
                // Tab tucks to its zone edge, stacked by arbitration.
                widgetTopLeftForAnchor(kind, anchor, width, height, safe)
            } else {
                widgetTopLeftForAnchor(kind, anchor, width, height, safe)
            }
            WidgetRectDp(x, y, x + width, y + height)
        }
        val priority = buildList {
            openPanel?.let { add(it) }
            add(TransferWidgetKind.ISLAND)
            add(TransferWidgetKind.CAPSULE)
            add(TransferWidgetKind.CLEAN_CARD)
        }.distinct()
        val placed = arbitrateWidgetRects(
            requested = requested,
            safe = safe,
            obstacles = listOfNotNull(fabObstacle),
            priority = priority
        )

        // List clearance from actual bottom-zone bounds.
        val bottomStackDp = insetBottom + chromeBottom
        val clearance = placed.values
            .filter { it.bottom >= safe.bottom - 180f }
            .maxOfOrNull { rect ->
                (windowHeightDp - rect.top) - bottomStackDp
            } ?: 0f
        LaunchedEffect(clearance) {
            WidgetChromePresence.publishBottomClearance(clearance)
        }

        for (kind in TransferWidgetKind.entries) {
            if (kind !in enabled) continue
            key(kind) {
                val spec = widgetColourFor(
                    coloursEncoded, kind,
                    legacySpec = legacyWidgetColourSpec(legacyColour),
                    legacyKind = legacyKind
                )
                val placement = placements.getValue(kind)
                WidgetSurface(
                    kind = kind,
                    state = state,
                    summary = summary,
                    facts = facts,
                    nowMillis = nowMillis,
                    colours = widgetFaceColours(spec, appDark),
                    form = forms.getValue(kind),
                    announcing = announcing &&
                        kind == TransferWidgetKind.ISLAND,
                    rect = placed.getValue(kind),
                    safe = safe,
                    panelOpen = openPanel == kind,
                    reducedMotion = reducedMotion,
                    actions = actions,
                    onMeasured = { widthDp, heightDp ->
                        val next = widthDp to heightDp
                        val target = if (openPanel == kind) {
                            measuredPanel
                        } else {
                            measuredFace
                        }
                        if (target[kind] != next) target[kind] = next
                    },
                    onTogglePanel = {
                        openPanel = toggleWidgetPanel(openPanel, kind)
                    },
                    onClosePanel = {
                        if (openPanel == kind) openPanel = null
                    },
                    onHide = {
                        if (openPanel == kind) openPanel = null
                        store.savePlacement(
                            kind, placement.copy(hidden = true)
                        )
                    },
                    onShow = {
                        store.savePlacement(
                            kind, placement.copy(hidden = false)
                        )
                    },
                    onPersistCentre = { centreX, centreY ->
                        store.savePlacement(
                            kind,
                            WidgetPlacement(
                                centreX, centreY,
                                hidden = placement.hidden
                            )
                        )
                    },
                    arbitrate = { candidate ->
                        val siblings = placed.filterKeys { it != kind }
                            .values.toList()
                        arbitrateWidgetRects(
                            requested = mapOf(kind to candidate),
                            safe = safe,
                            obstacles = siblings + listOfNotNull(fabObstacle),
                            priority = listOf(kind)
                        ).getValue(kind)
                    },
                    onOpenTransfers = {
                        openPanel = null
                        onOpenTransfers()
                    }
                )
            }
        }
    }
}

/** Top app-bar zone height below the status inset. */
private const val WIDGET_TOP_CHROME_DP = 56f

/**
 * One widget surface: opaque morphing shape, drag/snap, hide
 * inside bounds, corner tab when hidden. The coordinator owns
 * where it rests; this owns how it moves and reads.
 */
@Composable
private fun WidgetSurface(
    kind: TransferWidgetKind,
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    facts: WidgetSummaryFacts,
    nowMillis: Long,
    colours: WidgetFaceColours,
    form: WidgetForm,
    announcing: Boolean,
    rect: WidgetRectDp,
    safe: WidgetRectDp,
    panelOpen: Boolean,
    reducedMotion: Boolean,
    actions: TransferWidgetActions,
    onMeasured: (Float, Float) -> Unit,
    onTogglePanel: () -> Unit,
    onClosePanel: () -> Unit,
    onHide: () -> Unit,
    onShow: () -> Unit,
    onPersistCentre: (Float, Float) -> Unit,
    arbitrate: (WidgetRectDp) -> WidgetRectDp,
    onOpenTransfers: () -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val morph = remember(kind) { Animatable(if (panelOpen) 1f else 0f) }
    LaunchedEffect(panelOpen, reducedMotion) {
        val target = if (panelOpen) 1f else 0f
        if (reducedMotion) {
            morph.animateTo(
                target,
                tween(widgetMorphDurationMs(true, panelOpen).toInt())
            )
        } else {
            // Interruptible spring: a tap mid-morph reverses with
            // velocity continuity, never a jump cut.
            morph.animateTo(
                target,
                spring(dampingRatio = 0.85f, stiffness = 500f)
            )
        }
    }
    val progress = morph.value.coerceIn(0f, 1f)

    var dragOffset by remember(kind) {
        mutableStateOf<Pair<Float, Float>?>(null)
    }
    var measuredWidthDp by remember(kind) { mutableFloatStateOf(rect.width) }
    var measuredHeightDp by remember(kind) { mutableFloatStateOf(rect.height) }
    val currentRect by rememberUpdatedState(rect)
    val currentSafe by rememberUpdatedState(safe)
    val currentArbitrate by rememberUpdatedState(arbitrate)
    val currentPersist by rememberUpdatedState(onPersistCentre)

    fun settleDrag(fromX: Float, fromY: Float) {
        val width = measuredWidthDp
        val height = measuredHeightDp
        val snapped = snapWidgetToZone(
            kind, fromX, fromY, width, height, currentSafe
        )
        val candidate = WidgetRectDp(
            snapped.first, snapped.second,
            snapped.first + width, snapped.second + height
        )
        val placedRect = currentArbitrate(candidate)
        scope.launch {
            val animX = Animatable(fromX)
            val animY = Animatable(fromY)
            launch {
                animX.animateTo(
                    placedRect.left,
                    if (reducedMotion) {
                        tween(80)
                    } else {
                        spring(dampingRatio = 0.9f, stiffness = 700f)
                    }
                ) {
                    dragOffset = value to (dragOffset?.second ?: placedRect.top)
                }
            }
            animY.animateTo(
                placedRect.top,
                if (reducedMotion) {
                    tween(80)
                } else {
                    spring(dampingRatio = 0.9f, stiffness = 700f)
                }
            ) {
                dragOffset = (dragOffset?.first ?: placedRect.left) to value
            }
            val centre = widgetCentreFractions(
                placedRect.left, placedRect.top,
                placedRect.width, placedRect.height, currentSafe
            )
            currentPersist(centre.first, centre.second)
            dragOffset = null
        }
    }

    // Resting top-left interpolates face rect -> panel rect with
    // the morph, clamped so the measured shape never leaves the
    // safe rect mid-flight. No per-frame re-centring drift: the
    // anchor edge the coordinator chose stays the anchor.
    val liveX = dragOffset?.first ?: rect.left
    val liveY = dragOffset?.second ?: rect.top
    val clamped = clampWidgetTopLeft(
        liveX, liveY, measuredWidthDp, measuredHeightDp, safe, margin = 0f
    )
    val description = widgetContentDescription(
        kind = kind,
        form = form,
        active = facts.activeCount,
        paused = facts.pausedCount,
        failed = facts.failedCount,
        percent = facts.percent,
        hasProgress = facts.hasProgress
    )
    val hideLabel = stringResource(Res.string.bubble_hide)
    val customActions = buildList {
        if (form == WidgetForm.HIDDEN) {
            add(CustomAccessibilityAction("Show ${widgetKindDisplayName(kind)}") {
                onShow(); true
            })
        } else {
            add(
                CustomAccessibilityAction(
                    if (panelOpen) "Close panel" else "Open panel"
                ) { onTogglePanel(); true }
            )
            add(CustomAccessibilityAction(hideLabel) { onHide(); true })
            when {
                facts.activeCount > 0 -> add(
                    CustomAccessibilityAction("Pause all") {
                        actions.onPauseAll(); true
                    }
                )
                facts.pausedCount > 0 -> add(
                    CustomAccessibilityAction("Resume all") {
                        actions.onResumeAll(); true
                    }
                )
                facts.failedCount > 0 -> add(
                    CustomAccessibilityAction("Retry failed") {
                        actions.onRetryAllFailed(); true
                    }
                )
            }
            add(CustomAccessibilityAction("Move to start of its zone") {
                val anchor = widgetAnchorFor(kind, 0f, 0f)
                val (x, y) = widgetTopLeftForAnchor(
                    kind, anchor, measuredWidthDp, measuredHeightDp, safe
                )
                settleDrag(x, y); true
            })
            add(CustomAccessibilityAction("Move to end of its zone") {
                val anchor = widgetAnchorFor(kind, 1f, 1f)
                val (x, y) = widgetTopLeftForAnchor(
                    kind, anchor, measuredWidthDp, measuredHeightDp, safe
                )
                settleDrag(x, y); true
            })
            add(CustomAccessibilityAction("Cancel all transfers") {
                actions.onCancelAll(); true
            })
            add(CustomAccessibilityAction("Open Transfers") {
                onOpenTransfers(); true
            })
        }
    }

    val cornerRadius = when {
        form == WidgetForm.PANEL -> 26.dp
        kind == TransferWidgetKind.CLEAN_CARD -> 24.dp
        else -> 999.dp
    }
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = Color(colours.faceArgb),
        contentColor = Color(colours.textArgb),
        shadowElevation = 10.dp,
        modifier = Modifier
            .offset {
                IntOffset(
                    with(density) { clamped.first.dp.roundToPx() },
                    with(density) { clamped.second.dp.roundToPx() }
                )
            }
            .onSizeChanged { size ->
                measuredWidthDp = with(density) { size.width.toDp().value }
                measuredHeightDp = with(density) { size.height.toDp().value }
                onMeasured(measuredWidthDp, measuredHeightDp)
            }
            .animateContentSize(
                if (reducedMotion) {
                    tween(80)
                } else {
                    spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                }
            )
            .pointerInput(kind, form, panelOpen) {
                if (panelOpen) return@pointerInput
                val slopPx = with(density) { 12.dp.toPx() }
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        if (!event.buttons.isPrimaryPressed) continue
                        val down = event.changes.firstOrNull() ?: continue
                        val grabX = down.position.x
                        val grabY = down.position.y
                        val startX = currentRect.left
                        val startY = currentRect.top
                        var liveOffsetX = startX
                        var liveOffsetY = startY
                        val tracker = WidgetDragTracker(grabX, grabY, slopPx)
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
                                // Pointer positions are local to the
                                // moving surface; rebuild the screen
                                // position so tracking stays 1:1.
                                val nextX = dragOffsetFromLocal(
                                    start = startX,
                                    grabLocal = with(density) {
                                        grabX.toDp().value
                                    },
                                    currentLocal = with(density) {
                                        change.position.x.toDp().value
                                    },
                                    currentTranslation = liveOffsetX,
                                    min = currentSafe.left,
                                    max = currentSafe.right - measuredWidthDp
                                )
                                val nextY = dragOffsetFromLocal(
                                    start = startY,
                                    grabLocal = with(density) {
                                        grabY.toDp().value
                                    },
                                    currentLocal = with(density) {
                                        change.position.y.toDp().value
                                    },
                                    currentTranslation = liveOffsetY,
                                    min = currentSafe.top,
                                    max = currentSafe.bottom - measuredHeightDp
                                )
                                val next = clampWidgetTopLeft(
                                    nextX, nextY,
                                    measuredWidthDp, measuredHeightDp,
                                    currentSafe, margin = 0f
                                )
                                liveOffsetX = next.first
                                liveOffsetY = next.second
                                dragOffset = liveOffsetX to liveOffsetY
                            }
                        }
                        when (tracker.finish(cancelled = !released)) {
                            WidgetDragOutcome.PERSIST ->
                                settleDrag(liveOffsetX, liveOffsetY)
                            else -> dragOffset = null
                        }
                    }
                }
            }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    if (form == WidgetForm.HIDDEN) onShow() else onTogglePanel()
                    true
                }
                this.customActions = customActions
            }
    ) {
        // Painted face gradient, opaque at every frame. Alpha is
        // applied to words only, sequenced by the morph.
        Box(
            Modifier.background(
                Brush.horizontalGradient(
                    listOf(
                        Color(colours.faceArgb),
                        Color(colours.faceFadeArgb)
                    )
                )
            )
        ) {
            when {
                form == WidgetForm.HIDDEN -> CornerTabContent(
                    kind = kind,
                    facts = facts,
                    colours = colours,
                    safeWidthDp = safe.width,
                    onReturn = onShow
                )
                panelOpen -> Box(
                    Modifier.graphicsLayer {
                        alpha = widgetMorphWordsAlpha(progress)
                    }.pointerInput(progress < 0.99f) {
                        // Bug hunt: invisible morph words must not
                        // swallow taps meant for what is under them.
                        if (progress < 0.99f) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes
                                        .forEach { it.consume() }
                                }
                            }
                        }
                    }
                ) {
                    SpaciousPanel(
                        state = state, summary = summary, facts = facts,
                        nowMillis = nowMillis, colours = colours,
                        safe = safe,
                        actions = actions,
                        onHeaderDrag = { dxPx, dyPx ->
                            val current = dragOffset
                                ?: (currentRect.left to currentRect.top)
                            val next = clampWidgetTopLeft(
                                current.first + with(density) {
                                    dxPx.toDp().value
                                },
                                current.second + with(density) {
                                    dyPx.toDp().value
                                },
                                measuredWidthDp, measuredHeightDp,
                                currentSafe, margin = 0f
                            )
                            dragOffset = next
                        },
                        onHeaderDragEnd = {
                            val end = dragOffset
                            if (end != null) {
                                settleDrag(end.first, end.second)
                            }
                        },
                        onHeaderDragCancel = { dragOffset = null },
                        onClose = onClosePanel,
                        onHide = onHide,
                        onOpenTransfers = onOpenTransfers
                    )
                }
                else -> Box(
                    Modifier.graphicsLayer {
                        alpha = widgetMorphFaceWordsAlpha(progress)
                    }
                ) {
                    WidgetFace(
                        kind = kind,
                        form = form,
                        facts = facts,
                        colours = colours,
                        safeWidthDp = safe.width,
                        announcing = announcing,
                        actions = actions,
                        onTap = onTogglePanel,
                        onHide = onHide
                    )
                }
            }
        }
    }
}

/** Separate hide button inside the bounds: 48dp target, attached. */
@Composable
private fun HideButton(colours: WidgetFaceColours, onHide: () -> Unit) {
    val description = stringResource(Res.string.bubble_hide)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clickable(role = Role.Button, onClick = onHide)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(colours.faceArgb))
                .border(
                    1.dp,
                    Color(colours.mutedArgb).copy(alpha = 0.55f),
                    CircleShape
                )
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = description,
                tint = Color(colours.textArgb),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Hidden state: corner tab with status identity (direction,
 * count, percent / paused / failed), one tap returns, drag
 * moves it along its zone. Hiding never touches transfers.
 */
@Composable
private fun CornerTabContent(
    kind: TransferWidgetKind,
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    safeWidthDp: Float,
    onReturn: () -> Unit
) {
    val label = widgetTabLabel(
        kind = kind,
        active = facts.activeCount,
        paused = facts.pausedCount,
        failed = facts.failedCount,
        done = facts.doneCount,
        percent = facts.percent,
        hasProgress = facts.hasProgress,
        uploading = facts.uploadingRunning > 0,
        downloading = facts.downloadingRunning > 0
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .width(widgetFaceWidthDp(kind, WidgetForm.HIDDEN, safeWidthDp).dp)
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onReturn)
            .padding(horizontal = 14.dp, vertical = 6.dp)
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
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(colours.textArgb),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
        WidgetMoment.FAILED -> Icons.Filled.Refresh
        WidgetMoment.PAUSED -> Icons.Filled.Pause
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

/** Pause / play / retry: one tap, 48dp, only what applies. */
@Composable
private fun PrimaryControl(
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    actions: TransferWidgetActions
) {
    when {
        facts.activeCount > 0 -> IconButton(
            onClick = actions.onPauseAll,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Filled.Pause,
                contentDescription = stringResource(Res.string.common_pause),
                tint = Color(colours.textArgb)
            )
        }
        facts.pausedCount > 0 -> IconButton(
            onClick = actions.onResumeAll,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(Res.string.common_resume),
                tint = Color(colours.textArgb)
            )
        }
        facts.failedCount > 0 -> IconButton(
            onClick = actions.onRetryAllFailed,
            modifier = Modifier.size(48.dp)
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
 * The face for every form. Idle-minimal is small and quiet with
 * the colour visible; active shows ring/bar + honest percent +
 * counts on the face itself; paused/failed are minimal but
 * findable with their control. Hide rides inside the bounds.
 */
@Composable
private fun WidgetFace(
    kind: TransferWidgetKind,
    form: WidgetForm,
    facts: WidgetSummaryFacts,
    colours: WidgetFaceColours,
    safeWidthDp: Float,
    announcing: Boolean,
    actions: TransferWidgetActions,
    onTap: () -> Unit,
    onHide: () -> Unit
) {
    val headline = headlineFor(facts)
    val width = widgetFaceWidthDp(kind, form, safeWidthDp).dp
    Box(
        Modifier
            .width(width)
            .clickable(role = Role.Button, onClick = onTap)
    ) {
        when {
            form == WidgetForm.IDLE_MINIMAL &&
                kind == TransferWidgetKind.ISLAND -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(start = 16.dp, end = 2.dp)
            ) {
                Box(
                    Modifier
                        .size(14.dp)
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
                Spacer(Modifier.weight(1f))
                HideButton(colours, onHide)
            }

            form == WidgetForm.IDLE_MINIMAL -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(start = 12.dp, end = 2.dp)
            ) {
                DirectionChip(facts, colours, sizeDp = 36)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Transfers",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(colours.textArgb),
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                HideButton(colours, onHide)
            }

            kind == TransferWidgetKind.CLEAN_CARD -> Column(
                modifier = Modifier.padding(
                    start = 16.dp, end = 6.dp, top = 8.dp, bottom = 14.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DirectionChip(facts, colours)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (form == WidgetForm.DONE) {
                                "All done"
                            } else {
                                headline.title
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(colours.textArgb),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            headline.subtitle,
                            fontSize = 14.sp,
                            color = Color(colours.mutedArgb),
                            maxLines = 2
                        )
                    }
                    PrimaryControl(facts, colours, actions)
                    HideButton(colours, onHide)
                }
                if (facts.hasProgress || facts.activeCount > 0) {
                    GradientProgress(facts.progress, colours)
                }
                CountChips(facts, colours)
            }

            kind == TransferWidgetKind.CAPSULE -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
            ) {
                ProgressRing(facts, colours)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (form == WidgetForm.DONE) {
                            "All done"
                        } else {
                            headline.title
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(colours.textArgb),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        headline.subtitle,
                        fontSize = 13.sp,
                        color = Color(colours.mutedArgb),
                        maxLines = 2
                    )
                }
                PrimaryControl(facts, colours, actions)
                HideButton(colours, onHide)
            }

            else -> Column(
                modifier = Modifier.padding(
                    start = 14.dp, end = 6.dp, top = 6.dp, bottom = 10.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DirectionChip(facts, colours, sizeDp = 38)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when {
                                form == WidgetForm.DONE -> "All done"
                                announcing -> headline.title + " started"
                                else -> headline.title
                            },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(colours.textArgb),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                form == WidgetForm.DONE ->
                                    "${facts.doneCount} done"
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
                            color = Color(colours.mutedArgb),
                            maxLines = 2
                        )
                    }
                    if (facts.hasProgress && form != WidgetForm.DONE && !announcing) {
                        Text(
                            "${facts.percent}%",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(colours.accentArgb)
                        )
                    }
                    HideButton(colours, onHide)
                }
                if (form != WidgetForm.DONE &&
                    (facts.hasProgress || facts.activeCount > 0)
                ) {
                    GradientProgress(facts.progress, colours, heightDp = 6)
                }
            }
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
                facts.pausedCount > 0 -> "${facts.pausedCount}"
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

/**
 * The one spacious panel inside all three widgets (contents kept
 * from vc261): roomy rows with a progress bar under each row's
 * words, counts as chips, bottom actions as separated pill
 * buttons that wrap. Panel bounds are clamped into the safe
 * rect by the coordinator before the morph starts; the header
 * is the drag handle while the panel is open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpaciousPanel(
    state: TransfersUiState,
    summary: TransferBubbleSummary,
    facts: WidgetSummaryFacts,
    nowMillis: Long,
    colours: WidgetFaceColours,
    safe: WidgetRectDp,
    actions: TransferWidgetActions,
    onHeaderDrag: (Float, Float) -> Unit,
    onHeaderDragEnd: () -> Unit,
    onHeaderDragCancel: () -> Unit,
    onClose: () -> Unit,
    onHide: () -> Unit,
    onOpenTransfers: () -> Unit
) {
    val headline = headlineFor(facts)
    Column(
        modifier = Modifier
            .width(widgetPanelWidthDp(safe.width).dp)
            .heightIn(max = (safe.height - 24f).coerceAtLeast(240f).dp)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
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
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = onHeaderDragEnd,
                            onDragCancel = onHeaderDragCancel,
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onHeaderDrag(dragAmount.x, dragAmount.y)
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
                modifier = Modifier.size(48.dp)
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
                        (safe.height - 360f).coerceAtLeast(120f)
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
                        .padding(vertical = 12.dp)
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

/** Separated pill button below the panel divider, 48dp tall. */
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
            .heightIn(min = 48.dp)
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
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
            )
        }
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
                modifier = Modifier.size(48.dp)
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
                modifier = Modifier.size(48.dp)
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
            modifier = Modifier.size(48.dp)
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
