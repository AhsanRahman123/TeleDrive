package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import kotlin.math.pow

/**
 * Drag-select for lazy lists and grids — vc191 S5 rebuild.
 *
 * Two behaviours live in this one helper, so every surface it serves (Files, Gallery,
 * Search, Collection, Trash, in-zip/archive browsing, the managers, Storage Explorer
 * and the upload picker) gets both:
 *
 * (a) ENDPOINT FILL — the settled Solid Explorer / ZArchiver form. Its state is the
 * committed selection itself: there is no anchor and no gesture-history bookkeeping.
 * A touch long-press on an UNSELECTED item while a selection already exists fills the
 * closed interval between the target and its nearest selected neighbours on either
 * side (the target itself is the bound on a side with no selected neighbour),
 * add-only. The fill is committed at entry (see the onEnd/onStart re-snapshot in
 * [dragSelect]) and the slide-paint below then layers on top of it. When nothing is
 * selected, a long-press behaves exactly as the normal long-press selection.
 *
 * (b) TRUE SLIDE-PAINTING — the AndroidX SelectionTracker blueprint. Entry is a
 * slop-guarded long-press: a finger that slides before the long-press timeout becomes
 * a scroll and never anchors, which (not a paint-time test) is what prevents a plain
 * hold from ticking the next row. The anchor is a stable item KEY (the lazy item's
 * key, captured at drag start and re-resolved against the visible items each paint),
 * not a bare position. State is committed selection + a snapshot taken at drag start
 * + a provisional range ([ProvisionalDragSelection]); the painted state is the
 * snapshot with the provisional range layered on, so sliding back shrinks the range
 * and RESTORES rows leaving it to their snapshot state — pre-existing selections
 * survive a retreat, they are never toggled away. Hit-testing is plain BOUNDS (the
 * laid-out item whose bounds contain the point, with the before-content-padding
 * correction our layouts need, plus the nearest-visible fallback for gaps/padding).
 * Painting is re-applied per frame, so coalesced MOVE events cannot lose rows. Edge
 * auto-scroll uses a zone of 12.5% of the viewport height per edge and a per-frame
 * step of maxStep × depthRatio^10, clamped; it self-reposts while the finger is
 * parked in the zone and the range re-extends under the parked finger as the list
 * scrolls. On release the provisional range commits (the call sites' snapshot base
 * is simply kept); on cancel the provisional range is discarded and the snapshot is
 * restored (an empty range is re-applied onto the drag-start base). After entry the
 * drag pointer's moves — and any second finger — are fully consumed here, so the
 * list scrolls ONLY via the auto-scroller during a drag and a second finger can
 * never silently select the item under it. vc203: the drag pointer's RELEASE is
 * consumed too — a drag must never also land as a tap on the row under the
 * finger, whose checkbox toggle / selection-mode click is a toggle that would
 * re-check a row the drag just painted off (report 82 note 7). The paint mode
 * is latched at entry from the drag-start snapshot ([dragPaintShouldSelect]);
 * it is never re-derived from the live painted selection mid-drag.
 *
 * [mouseDragAddsToSelection] makes desktop mouse drags additive even when they start
 * on an item that is already selected. Touch long-press selection retains its toggle
 * semantics (a drag starting on a selected anchor erases the crossed range).
 *
 * [resolveNearestVisibleItem] lets a drag keep extending through spacing and the
 * padded edge area of a lazy collection, including while edge auto-scroll is moving
 * the visible items.
 */
@Composable
fun rememberDragSelect(
    gridState: LazyGridState,
    onStart: () -> Unit,
    isSelected: (Int) -> Boolean,
    onRange: (IntRange, shouldSelect: Boolean) -> Unit,
    onEnd: () -> Unit,
    scrollPerFrame: Dp = SCROLL_PER_FRAME,
    mouseDragAddsToSelection: Boolean = false,
    resolveNearestVisibleItem: Boolean = false,
    processReleasePosition: Boolean = false
): Modifier = dragSelect(
    scrollable = gridState,
    indexAt = { offset ->
        gridItemAt(gridState, offset, resolveNearestVisibleItem)?.index
    },
    totalItemCount = { gridState.layoutInfo.totalItemsCount },
    anchorKeyAt = { index ->
        gridState.layoutInfo.visibleItemsInfo.fastFirstOrNull { it.index == index }?.key
    },
    visibleKeys = {
        gridState.layoutInfo.visibleItemsInfo.map { it.index to it.key }
    },
    onStart = onStart,
    isSelected = isSelected,
    onRange = onRange,
    onEnd = onEnd,
    scrollPerFrame = scrollPerFrame,
    mouseDragAddsToSelection = mouseDragAddsToSelection,
    processReleasePosition = processReleasePosition
)

@Composable
fun rememberDragSelect(
    listState: LazyListState,
    onStart: () -> Unit,
    isSelected: (Int) -> Boolean,
    onRange: (IntRange, shouldSelect: Boolean) -> Unit,
    onEnd: () -> Unit,
    scrollPerFrame: Dp = SCROLL_PER_FRAME,
    mouseDragAddsToSelection: Boolean = false,
    resolveNearestVisibleItem: Boolean = false,
    processReleasePosition: Boolean = false
): Modifier = dragSelect(
    scrollable = listState,
    indexAt = { offset ->
        listItemAt(listState, offset, resolveNearestVisibleItem)?.index
    },
    totalItemCount = { listState.layoutInfo.totalItemsCount },
    anchorKeyAt = { index ->
        listState.layoutInfo.visibleItemsInfo.fastFirstOrNull { it.index == index }?.key
    },
    visibleKeys = {
        listState.layoutInfo.visibleItemsInfo.map { it.index to it.key }
    },
    onStart = onStart,
    isSelected = isSelected,
    onRange = onRange,
    onEnd = onEnd,
    scrollPerFrame = scrollPerFrame,
    mouseDragAddsToSelection = mouseDragAddsToSelection,
    processReleasePosition = processReleasePosition
)

@Composable
private fun dragSelect(
    scrollable: ScrollableState,
    indexAt: (Offset) -> Int?,
    totalItemCount: () -> Int,
    anchorKeyAt: (Int) -> Any?,
    visibleKeys: () -> List<Pair<Int, Any>>,
    onStart: () -> Unit,
    isSelected: (Int) -> Boolean,
    onRange: (IntRange, shouldSelect: Boolean) -> Unit,
    onEnd: () -> Unit,
    scrollPerFrame: Dp,
    mouseDragAddsToSelection: Boolean,
    processReleasePosition: Boolean
): Modifier {
    val density = LocalDensity.current
    // vc235 item 2: Android touch edge auto-scroll was too slow to use
    // (10dp/frame cap x depth^10 — real speed only at the very edge, under
    // the bottom bar). Android gets an 18dp cap and a depth^3.5 curve, so
    // holding near the edge moves at a clearly faster steady pace he can
    // still read and stop on. Desktop mouse keeps the exact old values.
    // A caller that explicitly passed a cap keeps it on both platforms.
    val androidTouch = LocalAndroidLayout.current
    val effectiveScrollPerFrame =
        if (androidTouch && scrollPerFrame == SCROLL_PER_FRAME) {
            ANDROID_SCROLL_PER_FRAME
        } else {
            scrollPerFrame
        }
    val edgeExponent =
        if (androidTouch) ANDROID_EDGE_CURVE_EXPONENT else EDGE_CURVE_EXPONENT.toFloat()
    val maxScrollPx = with(density) { effectiveScrollPerFrame.toPx() }
    var autoScroll by remember { mutableFloatStateOf(0f) }
    var activeAnchor by remember { mutableIntStateOf(-1) }
    var activeAnchorKey by remember { mutableStateOf<Any?>(null) }
    var activeShouldSelect by remember { mutableStateOf(true) }
    var latestPointerPosition by remember { mutableStateOf<Offset?>(null) }
    var touchPainting by remember { mutableStateOf(false) }
    var endpointFillApplying by remember { mutableStateOf(false) }
    val scrolling = autoScroll != 0f
    // The frame loop below runs for the whole of a touch painting gesture, not only while
    // edge auto-scroll is active. On a busy device the move events of a fast slide can be
    // batched so the gesture loop only ever sees the final finger position; re-applying the
    // anchor..current range every frame from the latest known position is what keeps the
    // painted block contiguous. It is the same mechanism that already made edge auto-scroll
    // painting reliable, extended to the whole gesture.
    val framePainting = scrolling || touchPainting

    val currentIndexAt by rememberUpdatedState(indexAt)
    val currentTotalItemCount by rememberUpdatedState(totalItemCount)
    val currentAnchorKeyAt by rememberUpdatedState(anchorKeyAt)
    val currentVisibleKeys by rememberUpdatedState(visibleKeys)
    val currentOnStart by rememberUpdatedState(onStart)
    val currentIsSelected by rememberUpdatedState(isSelected)
    val currentOnRange by rememberUpdatedState(onRange)
    val currentOnEnd by rememberUpdatedState(onEnd)

    LaunchedEffect(framePainting, scrollable) {
        while (framePainting) {
            withFrameNanos { }
            scrollable.scrollBy(autoScroll)

            // Keep extending the range while the pointer is stationary: near an edge the
            // list scrolls under the finger, and within the viewport this re-application
            // is the safety net that fills the range even when the gesture loop received
            // no intermediate move events. Files opts into nearest-item hit testing so the
            // range continues through the collection's bottom content padding instead of
            // scrolling without selecting.
            val rawAnchor = activeAnchor
            val pointer = latestPointerPosition
            val anchor = if (rawAnchor >= 0) {
                resolveAnchorIndex(rawAnchor, activeAnchorKey, currentVisibleKeys())
            } else {
                rawAnchor
            }
            val current = if (anchor >= 0 && pointer != null) {
                currentIndexAt(pointer)
            } else {
                null
            }
            if (anchor >= 0 && current != null) {
                currentOnRange(dragSelectionRange(anchor, current), activeShouldSelect)
            }
        }
    }

    return Modifier.pointerInput(scrollable) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val mouseDragStart = if (down.type == PointerType.Mouse) {
                awaitMouseDragStart(down)
            } else {
                null
            }
            val shouldStart = when {
                down.type == PointerType.Mouse -> mouseDragStart != null
                else -> awaitLongPress(down)
            }
            if (!shouldStart) {
                return@awaitEachGesture
            }

            var selectionStarted = false
            var gestureCompleted = false
            // vc203 (report 82 note 7): the drag-start snapshot, captured BEFORE
            // onStart and before any paint. The paint MODE is latched from this
            // snapshot alone (see dragPaintShouldSelect) and is never re-derived
            // from the live, already-painted selection again: a row the drag has
            // just painted OFF reads as "unselected" in live state, so any
            // live re-derivation flips an unselect drag into a select drag
            // mid-gesture and the crossed rows toggle back ON one by one —
            // Pranto's recorded 9 -> 8 -> 7 -> 6 -> 7 -> 8 -> 7 flicker. vc202
            // modelled this loop with the mode as a fixed input, so the model
            // could not see the flip; the shipped loop kept a live re-derivation
            // in its anchor fallback (now removed below).
            val entrySnapshot = selectedIndicesSnapshot(
                totalItemCount = currentTotalItemCount(),
                isSelected = currentIsSelected
            )
            // vc202 W5: snapshot restore (the cancel path in the finally block)
            // may fire ONLY on a genuine cancel — the gesture coroutine itself
            // being cancelled. That is the ONLY cancel signal this project's
            // Compose offers: PointerEventType (Compose Multiplatform 1.12.0 /
            // AndroidX BOM 2026.09.00) has no Cancel member (its members are
            // Unknown, Press, Release, Move, Enter, Exit, Scroll), and a
            // system cancel — Android ACTION_CANCEL, the node leaving the
            // composition, focus loss — reaches pointerInput code as
            // PointerInputModifierNode.onCancelPointerInput(), which for the
            // suspending node behind pointerInput/awaitEachGesture cancels
            // the handler coroutine, so awaitPointerEvent below throws
            // CancellationException into the catch that sets this flag. The vc200
            // loop treated ANY exit without a seen release as a cancel: an
            // event batch that did not contain the drag pointer broke the loop
            // and the finally block restored the drag-start snapshot, so on
            // device a whole slide-paint (select OR unselect) visibly painted
            // during the hold and then reverted on lift — the anchor row
            // toggled back and the count bounced. A vanished pointer (an event
            // batch with nothing pressed and no change for our pointer) now
            // COMMITS the painted state, exactly like a release.
            var gestureCancelled = false
            try {
                var anchor = currentIndexAt(down.position)
                currentOnStart()
                selectionStarted = true
                // Touch painting is additionally driven by the per-frame loop above;
                // mouse keeps its event-driven painting plus the auto-scroll loop.
                if (down.type == PointerType.Touch) touchPainting = true
                val clampPosition: (Offset) -> Offset = { point ->
                    Offset(
                        x = point.x.coerceIn(0f, (size.width - 1).coerceAtLeast(0).toFloat()),
                        y = point.y.coerceIn(0f, (size.height - 1).coerceAtLeast(0).toFloat())
                    )
                }
                val initialPosition = clampPosition(mouseDragStart?.position ?: down.position)
                latestPointerPosition = initialPosition
                val initialIndex = currentIndexAt(initialPosition)
                val selectionAnchor = anchor ?: initialIndex
                // Keep the resolved fallback anchor for the whole gesture. Without this,
                // a drag that starts outside an item can re-anchor on its next event after
                // the initial range has already changed the selection state, and only the
                // endpoint of the drag gets painted. Touch gestures always keep it: a
                // long-press starts on (or nearest to) a row, and that row must remain
                // the anchor for the whole slide.
                if (selectionAnchor != null &&
                    (processReleasePosition || down.type == PointerType.Touch)
                ) {
                    anchor = selectionAnchor
                }
                val additiveMouseRange = down.type == PointerType.Mouse && mouseDragAddsToSelection
                if (selectionAnchor != null) {
                    // The anchor's identity for this drag is its stable item KEY
                    // (the lazy item key), captured now; every later paint re-resolves
                    // the anchor index from that key against the visible items, so a
                    // dataset shift under the drag cannot silently move the anchor to
                    // a different item.
                    activeAnchorKey = currentAnchorKeyAt(selectionAnchor)
                    // Desktop drag-to-select is always additive when opted in. Starting on an
                    // already-selected row must not invert the gesture and erase the range.
                    // Touch long-press keeps its previous selected/unselected toggle semantics.
                    // vc203: latched from the drag-start snapshot, never from live
                    // state (see entrySnapshot) — the value is identical at entry,
                    // but it can no longer flip mid-drag.
                    activeShouldSelect =
                        additiveMouseRange || dragPaintShouldSelect(entrySnapshot, selectionAnchor)

                    // (a) ENDPOINT FILL, committed at entry. Touch only: a long-press
                    // on an unselected item while a selection exists fills the closed
                    // interval to the nearest selected neighbours, add-only. The fill
                    // is applied onto the snapshot base the call site just captured,
                    // then committed by ending and re-starting the range session, so
                    // the slide-paint below snapshots the filled selection and a
                    // retreat can never un-fill it. One re-entrancy guard: the flag
                    // stays set for the whole fill/commit/re-snapshot sequence.
                    if (down.type == PointerType.Touch && activeShouldSelect &&
                        !endpointFillApplying
                    ) {
                        // The fill plans over the same drag-start snapshot the
                        // mode was latched from (vc203) — one snapshot per drag.
                        val fillRange = endpointFillRange(entrySnapshot, selectionAnchor)
                        if (fillRange != null && fillRange != selectionAnchor..selectionAnchor) {
                            endpointFillApplying = true
                            try {
                                currentOnRange(fillRange, true)
                                currentOnEnd()
                                currentOnStart()
                            } finally {
                                endpointFillApplying = false
                            }
                        }
                    }

                    activeAnchor = selectionAnchor
                    val current = initialIndex ?: selectionAnchor
                    currentOnRange(
                        dragSelectionRange(selectionAnchor, current),
                        activeShouldSelect
                    )
                } else {
                    activeAnchor = -1
                    activeAnchorKey = null
                    activeShouldSelect = true
                }

                // The pointer movement that crosses mouse drag-slop is consumed by
                // awaitMouseDragStart(). It may be the last movement before release,
                // so initialize edge scrolling here rather than waiting for another event.
                if (mouseDragStart != null) {
                    autoScroll = edgeScrollAmount(
                        initialPosition.y,
                        size.height,
                        maxScrollPx,
                        edgeExponent
                    )
                }

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // No cancel check belongs here: a genuine system cancel
                    // (call overlay, gesture navigation, window focus loss)
                    // never arrives as an event — it cancels this coroutine
                    // and lands in the CancellationException catch below,
                    // which is the one mid-drag exit that restores the
                    // snapshot; see gestureCancelled's note above.
                    // Scroll ownership + multi-touch rule: once a drag is running,
                    // every OTHER pointer's changes are fully consumed and ignored.
                    // A second finger can therefore never reach a row's click
                    // handling and silently select (or open) the item under it, and
                    // no pointer but the auto-scroller can move the list.
                    event.changes.forEach { change ->
                        if (change.id != down.id) change.consume()
                    }
                    val change = event.changes.fastFirstOrNull { it.id == down.id }
                    if (change == null) {
                        // An event batch without our pointer (another pointer's
                        // move, a hover/stylus batch) must not end the drag —
                        // vc200 broke out here and the finally block mistook it
                        // for a cancel. Only when NOTHING is pressed anymore has
                        // our pointer vanished without a release event; that
                        // commits the painted state like a release does.
                        if (event.changes.none { it.pressed }) {
                            gestureCompleted = true
                            break
                        }
                        continue
                    }
                    val released = !change.pressed
                    // The release position is painted only for callers that opt in via
                    // processReleasePosition (picker list, Storage Explorer, Trash).
                    // For the other surfaces (Files above all) the lift-off point of a
                    // hold is thumb-peel noise, not a drag endpoint: a thumb resting in
                    // the anchor row's lower half peels downward as it lifts, and the
                    // release event can land in the next row, adding that row to a
                    // selection the user never dragged over. Painting it made a plain
                    // hold-and-lift select the row under the anchor. Drags on these
                    // surfaces are painted from move events and the per-frame loop
                    // above, so the gesture's last move position is its final range
                    // and the release adds nothing.
                    if (released && !processReleasePosition) {
                        // vc203 (report 82 note 7): the release that ends a drag
                        // is CONSUMED, like every move before it. It used to leak
                        // through to the row under the finger, whose own tap
                        // detectors are still armed for this same pointer: the
                        // row's SelectionCheckbox is a toggleable with no
                        // long-press of its own (SelectionCheckbox.kt), so its
                        // tap stays pending for the whole hold, and Files/Gallery
                        // rows' onClick in selection mode is a toggle
                        // (toggleSelection / toggleFolderSelection). A toggle
                        // landing on the release of an unselect drag re-checks
                        // a row the drag just painted OFF — the second half of
                        // the recorded off-then-on flicker, and the half vc202's
                        // harness could not see (its rows carried empty click
                        // handlers and no checkbox at all). Plain taps and holds
                        // that never enter this loop are unaffected: they never
                        // reach this code.
                        change.consume()
                        gestureCompleted = true
                        break
                    }
                    if (!released) change.consume()

                    // For callers that opted into release processing, the release event
                    // can carry the final pointer coordinate. Process it before ending
                    // the gesture so the last row is included for both select and
                    // deselect drags.
                    val position = clampPosition(change.position)
                    latestPointerPosition = position
                    // Plain BOUNDS hit testing for the range end: the item whose
                    // bounds contain the finger. No centre-crossing test — entry is
                    // slop-guarded, so a stationary hold stays inside the anchor row
                    // and paints it alone, and a slide paints the row actually under
                    // the finger with no half-row lag in either direction.
                    val knownAnchor = anchor?.let {
                        resolveAnchorIndex(it, activeAnchorKey, currentVisibleKeys())
                    }
                    val current = currentIndexAt(position)
                    if (current != null) {
                        val start = knownAnchor ?: current.also {
                            anchor = it
                            activeAnchor = it
                            activeAnchorKey = currentAnchorKeyAt(it)
                            // vc203: a late-resolved anchor latches its mode
                            // from the DRAG-START snapshot, never from the live
                            // painted selection (see entrySnapshot). Reading
                            // live state here — as this fallback used to — is
                            // what flipped an unselect drag into a select drag
                            // once its first rows were painted off.
                            activeShouldSelect =
                                additiveMouseRange || dragPaintShouldSelect(entrySnapshot, it)
                        }
                        currentOnRange(dragSelectionRange(start, current), activeShouldSelect)
                    }
                    if (released) {
                        // vc203: consumed for the same reason as the
                        // non-release-processing branch above — a drag's
                        // release must never also land as a row tap/toggle.
                        change.consume()
                        gestureCompleted = true
                        break
                    }
                    autoScroll = edgeScrollAmount(change.position.y, size.height, maxScrollPx, edgeExponent)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                gestureCancelled = true
                throw e
            } finally {
                // Always release the selection/auto-scroll state if the pointer gesture is
                // cancelled by focus changes, recomposition, or navigation. ONLY a
                // genuine cancel (this gesture's coroutine being cancelled — the
                // onCancelPointerInput signal described at gestureCancelled)
                // discards the provisional range: it is re-applied as an
                // empty range onto the drag-start snapshot base the call sites hold,
                // which restores the snapshot exactly, before the session is ended.
                // Every other exit — release seen, or the pointer vanishing without
                // one — commits the painted state (vc202 W5; see gestureCancelled).
                if (selectionStarted && !gestureCompleted && gestureCancelled) {
                    currentOnRange(IntRange.EMPTY, activeShouldSelect)
                }
                autoScroll = 0f
                touchPainting = false
                activeAnchor = -1
                activeAnchorKey = null
                latestPointerPosition = null
                if (selectionStarted) currentOnEnd()
            }
        }
    }
}

/**
 * Plain bounds hit testing for grids: the item whose bounds contain [offset], or — when
 * [resolveNearest] is set — the nearest visible item, so drags keep resolving through
 * spacing and content padding. Used for anchors and for range ends alike.
 */
private fun gridItemAt(
    gridState: LazyGridState,
    offset: Offset,
    resolveNearest: Boolean
): LazyGridItemInfo? {
    val visibleItems = gridState.layoutInfo.visibleItemsInfo
    // Item offsets are measured from the start of the grid's CONTENT: they exclude
    // the before-content padding, while pointer positions are measured from the
    // container's edge and include it. Hit-test in the items' space — comparing the
    // two directly lands every hit beforeContentPadding too low (on the archive
    // list, ~100.dp against a 76.dp row stride: exactly one row too low, and past
    // the last row entirely). Proven by ArchiveDragSelectPointerTest.
    val point = Offset(offset.x, offset.y - gridState.layoutInfo.beforeContentPadding)
    return visibleItems.fastFirstOrNull { item ->
        point.x >= item.offset.x &&
                point.x <= item.offset.x + item.size.width &&
                point.y >= item.offset.y &&
                point.y <= item.offset.y + item.size.height
    } ?: if (resolveNearest) {
        visibleItems.minByOrNull { item ->
            distanceToItemSquared(
                point = point,
                left = item.offset.x.toFloat(),
                top = item.offset.y.toFloat(),
                right = (item.offset.x + item.size.width).toFloat(),
                bottom = (item.offset.y + item.size.height).toFloat()
            )
        }
    } else {
        null
    }
}

/** Plain bounds hit testing for lists; see [gridItemAt]. */
private fun listItemAt(
    listState: LazyListState,
    offset: Offset,
    resolveNearest: Boolean
): LazyListItemInfo? {
    val visibleItems = listState.layoutInfo.visibleItemsInfo
    // Item offsets are measured from the start of the list's CONTENT: they exclude
    // the before-content padding, while pointer positions are measured from the
    // container's edge and include it. Hit-test in the items' space — comparing the
    // two directly lands every hit beforeContentPadding too low (on the archive
    // list, ~100.dp against a 76.dp row stride: exactly one row too low, and past
    // the last row entirely). Proven by ArchiveDragSelectPointerTest.
    val y = offset.y - listState.layoutInfo.beforeContentPadding
    return visibleItems.fastFirstOrNull { item ->
        y >= item.offset && y <= item.offset + item.size
    } ?: if (resolveNearest) {
        visibleItems.minByOrNull { item ->
            distanceToInterval(y, item.offset, item.offset + item.size)
        }
    } else {
        null
    }
}

private fun distanceToItemSquared(
    point: Offset,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float
): Float {
    val dx = when {
        point.x < left -> left - point.x
        point.x > right -> point.x - right
        else -> 0f
    }
    val dy = when {
        point.y < top -> top - point.y
        point.y > bottom -> point.y - bottom
        else -> 0f
    }
    return dx * dx + dy * dy
}

private fun distanceToInterval(value: Float, start: Int, end: Int): Float = when {
    value < start -> start - value
    value > end -> value - end
    else -> 0f
}

/**
 * Mouse drag starts as soon as movement exceeds normal click slop. A simple click therefore stays
 * a normal click; touch and stylus retain the long-press gesture to avoid fighting scroll.
 */
private suspend fun AwaitPointerEventScope.awaitMouseDragStart(
    down: PointerInputChange
): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        // Shift is reserved for deliberate file-to-tab transfers. Unmodified
        // primary-button drags belong to the shared range-selection gesture.
        if (event.keyboardModifiers.isShiftPressed) return null
        if (!event.buttons.isPrimaryPressed) return null
        val change = event.changes.fastFirstOrNull { it.id == down.id } ?: return null
        if (!change.pressed) return null
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
            change.consume()
            return change
        }
    }
}

/**
 * Consumes nothing of the primary pointer while waiting, so the item still gets its
 * long press; moving past touch slop means a scroll and cancels the entry — a finger
 * that slides before the timeout NEVER anchors. Any additional touch pointer that
 * lands while waiting is consumed and ignored, so it cannot reach a row's click
 * handling and silently select the item under it before the drag even starts.
 */
private suspend fun AwaitPointerEventScope.awaitLongPress(down: PointerInputChange): Boolean =
    try {
        withTimeout(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { change ->
                    if (change.id != down.id && change.type == PointerType.Touch) {
                        change.consume()
                    }
                }
                // Only OUR pointer can end the wait: an event batch without it
                // (another pointer landing, a hover batch) says nothing about
                // this hold. vc200 ended the wait on any such batch
                // (change == null -> held = false) and the gesture silently
                // never started (vc202 W5).
                val change = event.changes.fastFirstOrNull { it.id == down.id } ?: continue
                val stillHeld = change.pressed &&
                        (change.position - down.position).getDistance() <= viewConfiguration.touchSlop
                if (!stillHeld) break
            }
            false
        }
    } catch (_: PointerEventTimeoutCancellationException) {
        true
    }

/**
 * Edge auto-scroll amount for one frame. The scroll zone is [EDGE_ZONE_RATIO] (12.5%)
 * of the viewport height at each edge; inside a zone the per-frame step is
 * [maxScrollPx] × depthRatio^10, clamped to [maxScrollPx] — near-zero at zone entry,
 * maximum only at the very edge. Outside the zones the amount is 0. The frame loop
 * re-applies this every frame while the finger is parked in a zone, and each frame's
 * range re-application extends the range to whatever item has scrolled under the
 * parked finger.
 */
internal fun edgeScrollAmount(
    y: Float,
    viewportHeight: Int,
    maxScrollPx: Float,
    exponent: Float = EDGE_CURVE_EXPONENT.toFloat()
): Float {
    if (viewportHeight <= 0 || maxScrollPx <= 0f) return 0f
    val zone = viewportHeight * EDGE_ZONE_RATIO
    if (zone <= 0f) return 0f
    return when {
        y < zone -> -maxScrollPx * ((zone - y) / zone).coerceIn(0f, 1f).pow(exponent)
        y > viewportHeight - zone ->
            maxScrollPx * ((y - (viewportHeight - zone)) / zone).coerceIn(0f, 1f)
                .pow(exponent)

        else -> 0f
    }
}

/**
 * Inclusive range between an anchor and the current pointer item. min/max makes
 * upward and downward sweeps produce the same range.
 */
internal fun dragSelectionRange(anchorIndex: Int, currentIndex: Int): IntRange =
    minOf(anchorIndex, currentIndex)..maxOf(anchorIndex, currentIndex)

/**
 * The endpoint-fill interval for [target] against the committed [selected] set, or
 * null when no fill applies (nothing selected, or the target is already selected).
 * The bounds are the nearest selected index on either side of the target; a side
 * with no selected neighbour is bounded by the target itself. Filling this closed
 * interval is add-only — see [endpointFillSelection].
 */
internal fun endpointFillRange(selected: Set<Int>, target: Int): IntRange? {
    if (selected.isEmpty() || target in selected) return null
    val lower = selected.filter { it < target }.maxOrNull() ?: target
    val upper = selected.filter { it > target }.minOrNull() ?: target
    return lower..upper
}

/** [selected] with the endpoint-fill interval for [target] added; never removes. */
internal fun endpointFillSelection(selected: Set<Int>, target: Int): Set<Int> {
    val range = endpointFillRange(selected, target) ?: return selected
    return selected + range.toSet()
}

/**
 * The range-fill button's interval (vc200 Item 10a): the closed interval between
 * the extremes of the committed [selected] index set — min..max — or null when
 * fewer than two items are selected (a single item, or nothing, has no range to
 * fill). This is [endpointFillSelection] generalised from a drag target to the
 * committed selection itself: filling it is add-only and idempotent, so an
 * already-contiguous selection is returned unchanged.
 */
internal fun selectionExtremesFillRange(selected: Set<Int>): IntRange? {
    if (selected.size < 2) return null
    val lower = selected.minOrNull() ?: return null
    val upper = selected.maxOrNull() ?: return null
    return lower..upper
}

/** [selected] with every index between its extremes added; never removes. */
internal fun fillSelectionBetweenExtremes(selected: Set<Int>): Set<Int> {
    val range = selectionExtremesFillRange(selected) ?: return selected
    return selected + range.toSet()
}

/**
 * The range-fill button's commit plan, in ID space (vc202 W5): the ids of the
 * closed range between the extremes of [selectedIds] within [orderedIds] —
 * every id from the lowest selected position to the highest, in list order,
 * with NO skips — or null when fewer than two selected ids are present in the
 * list (no range to fill). This is [selectionExtremesFillRange] over the
 * surface's FULL ordered id list (the repository order the drag's index space
 * is built from), NOT over the paging items currently loaded: the vc200
 * button resolved ids through `LazyPagingItems.peek`, which returns null for
 * items in pages that were never loaded, so a fill over an unloaded page
 * silently dropped those items from the range — the middle item stayed
 * unselected between two selected neighbours. Id space has no loading state,
 * so the fill is deterministic: applying it is add-only, and applying it a
 * second time plans exactly the already-filled range (idempotent).
 */
internal fun extremesFillIds(orderedIds: List<String>, selectedIds: Set<String>): List<String>? {
    var lower = Int.MAX_VALUE
    var upper = Int.MIN_VALUE
    orderedIds.forEachIndexed { index, id ->
        if (id in selectedIds) {
            if (index < lower) lower = index
            if (index > upper) upper = index
        }
    }
    if (lower == Int.MAX_VALUE || lower == upper) return null
    return orderedIds.subList(lower, upper + 1)
}

/**
 * The Files range-fill commit plan: [extremesFillIds] generalised to Files'
 * combined index space (folders first, then files offset by the folder
 * count — the exact mapping FilesContent's drag onRange uses). Returns the
 * (folderIds, fileIds) of the closed range between the selection's extremes,
 * or null when the combined selection has fewer than two items. Add-only and
 * idempotent for the same reasons as [extremesFillIds].
 */
/** What one tap on the range-fill button should do (vc205, report 84 note 7). */
enum class RangeFillTap { FILL, CLEAR }

/**
 * vc205 (report 84 note 7): the range-fill button toggles like Select
 * all does. Pranto's words: "when I am gonna click on that drag
 * selection button again after selecting it should unselect
 * everything like what it right now works with the select all button."
 *
 * The toggle is keyed to the fill's OWN result, not to the selection
 * merely LOOKING complete: [lastFill] is the (files, folders) pair the
 * button's last fill committed, and only an untouched selection that
 * still equals it makes the next tap a CLEAR. Any other selection
 * change disarms the toggle (the caller drops [lastFill]), so a hand-
 * built selection that happens to be a complete range still gets a
 * FILL — the fill itself is unchanged in every case.
 */
fun rangeFillTapAction(
    lastFill: Pair<Set<String>, Set<String>>?,
    selectedFiles: Set<String>,
    selectedFolders: Set<String>
): RangeFillTap =
    if (lastFill != null && lastFill.first == selectedFiles && lastFill.second == selectedFolders) {
        RangeFillTap.CLEAR
    } else {
        RangeFillTap.FILL
    }

internal fun extremesFillSelection(
    orderedFolderIds: List<String>,
    orderedFileIds: List<String>,
    selectedFolderIds: Set<String>,
    selectedFileIds: Set<String>
): Pair<List<String>, List<String>>? {
    val ordered = orderedFolderIds + orderedFileIds
    val selected = selectedFolderIds + selectedFileIds
    val fill = extremesFillIds(ordered, selected) ?: return null
    val folderIdSet = orderedFolderIds.toSet()
    return fill.filter { it in folderIdSet } to fill.filter { it !in folderIdSet }
}

/** The committed selection as a set of indices, probed through [isSelected]. */
internal fun selectedIndicesSnapshot(totalItemCount: Int, isSelected: (Int) -> Boolean): Set<Int> =
    (0 until totalItemCount.coerceAtLeast(0)).filterTo(mutableSetOf()) { isSelected(it) }

/**
 * Re-resolves the anchor index from its stable item [anchorKey] against the visible
 * items' (index, key) pairs. If the item currently at [anchorIndex] still carries
 * the anchor key, the anchor is unchanged; if the key now sits at another visible
 * index (the dataset shifted under the drag), that index is the anchor; if the key
 * is not visible, the last known index is kept.
 */
internal fun resolveAnchorIndex(
    anchorIndex: Int,
    anchorKey: Any?,
    visibleKeys: List<Pair<Int, Any>>
): Int {
    if (anchorKey == null) return anchorIndex
    if (visibleKeys.any { it.first == anchorIndex && it.second == anchorKey }) return anchorIndex
    return visibleKeys.firstOrNull { it.second == anchorKey }?.first ?: anchorIndex
}

/**
 * The paint MODE of a drag, as a pure function of the drag-start [snapshot] and
 * the [anchorIndex]: the drag selects when its anchor was NOT selected at drag
 * start, and unselects when it was. This is the ONLY way the gesture loop in
 * [dragSelect] derives the mode (vc203, report 82 note 7): it is latched at
 * entry from the snapshot captured before the first paint, and a late-resolved
 * anchor latches from that same snapshot — never from the live, already-painted
 * selection, whose rows the drag itself has already flipped (the recorded
 * off-then-on flicker: live re-derivation reads a just-unselected row as an
 * unselected anchor and flips the whole drag back to selecting).
 */
internal fun dragPaintShouldSelect(snapshot: Set<Int>, anchorIndex: Int): Boolean =
    anchorIndex !in snapshot

/**
 * The painted selection of a drag, as a pure function of (the latched mode
 * [shouldSelect], the drag-start [snapshot], the anchor and the current index):
 * the snapshot with the closed anchor..current range layered on. Re-crossing a
 * row already inside the range changes nothing (the range is a set, not a
 * toggle), so in unselect mode crossed rows stay OFF for as long as the range
 * covers them — the exact mirror of select. This is the specification the
 * gesture loop's onRange calls implement through the view models' range
 * sessions (their base IS [snapshot]); it delegates to [ProvisionalDragSelection]
 * so the loop and the pinned tests share one definition.
 */
internal fun dragPaintedSelection(
    snapshot: Set<Int>,
    anchorIndex: Int,
    currentIndex: Int,
    shouldSelect: Boolean
): Set<Int> = ProvisionalDragSelection(snapshot, anchorIndex, shouldSelect).paintTo(currentIndex)

/**
 * The slide-painting state machine, in index space: a drag-start [snapshot] of the
 * committed selection, a stable [anchorIndex], the anchor's target state, and the
 * provisional range. The painted selection is a PURE function of these — never an
 * accumulation of toggles — so retreating the finger restores every row that leaves
 * the provisional range to its snapshot state, and [cancel] returns the snapshot
 * untouched.
 */
internal class ProvisionalDragSelection(
    val snapshot: Set<Int>,
    val anchorIndex: Int,
    val shouldSelect: Boolean
) {
    var provisionalRange: IntRange = anchorIndex..anchorIndex
        private set

    var isClosed: Boolean = false
        private set

    /** Moves the provisional end to [currentIndex]; returns the painted selection. */
    fun paintTo(currentIndex: Int): Set<Int> {
        check(!isClosed) { "drag already closed" }
        provisionalRange = dragSelectionRange(anchorIndex, currentIndex)
        return painted()
    }

    /** Snapshot with the provisional range layered on. */
    fun painted(): Set<Int> =
        if (shouldSelect) {
            snapshot + provisionalRange.toSet()
        } else {
            snapshot - provisionalRange.toSet()
        }

    /** Release: the painted selection becomes the committed selection. */
    fun commit(): Set<Int> {
        isClosed = true
        return painted()
    }

    /** Cancel: the provisional range is discarded; the snapshot is restored. */
    fun cancel(): Set<Int> {
        isClosed = true
        return snapshot
    }
}

/** Zone height per edge, as a fraction of the viewport height (SelectionTracker form). */
internal const val EDGE_ZONE_RATIO = 0.125f

/** Depth-curve exponent for the edge auto-scroll step (SelectionTracker form). */
internal const val EDGE_CURVE_EXPONENT = 10

/** Maximum edge auto-scroll step per frame; the curve scales this down inside the zone. */
private val SCROLL_PER_FRAME = 10.dp

/** vc235 item 2: Android touch cap (desktop mouse keeps [SCROLL_PER_FRAME]). */
internal val ANDROID_SCROLL_PER_FRAME = 18.dp

/** vc235 item 2: Android touch depth curve (desktop keeps [EDGE_CURVE_EXPONENT]). */
internal const val ANDROID_EDGE_CURVE_EXPONENT = 3.5f
