package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ln
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc237 — browser-grade zoom for the document (TXT/MD/code/extracted-text)
 * viewers, from Pranto's Brave recording of his exam HTML: pinch deep in,
 * pinch back out, pan while zoomed, long-press word selection with handles
 * and a Copy toolbar, and the selection glued to the words through every
 * zoom and pan.
 *
 * The one law that shapes everything here: zoom is a TRANSFORM of the page
 * exactly as laid out — never a font-size change. The old text pinch
 * (TextPinch.kt) scaled a graphicsLayer only during the gesture and then
 * SETTLED into the persisted font scale, re-laying-out the document at the
 * new size: lines re-wrapped, words moved. That is the behaviour this
 * replaces on the small-document routes. Here the content is measured ONCE
 * at the viewport width (see [docLayoutWidthPx] — the layout width does not
 * depend on the zoom scale at all, so line breaks are identical at every
 * zoom level by construction), and zoom/pan are a persistent
 * scale+translation layer over that fixed layout, exactly like the
 * browser's page zoom and like the PDF viewer's viewport transform.
 *
 * The persisted textPreviewScale stays as the BASE text size the document
 * opens at (the same value the frozen HTML viewer applies as textZoom, so
 * a size chosen there is still the opening size here); the transform zoom
 * multiplies on top of it. The total (base x transform) is what the zoom
 * pill shows, clamped to [DOC_ZOOM_TOTAL_MIN]..[DOC_ZOOM_TOTAL_MAX] — so
 * pinch-out can always shrink a document that opened at a large base size
 * back down, and pinch-in reaches a deep 500% total.
 *
 * Selection is NOT reimplemented: the content keeps its existing
 * SelectionContainer + AppTextToolbar (vc212/vc214 — word selection, blue
 * highlight, two drag handles, extend across lines, Copy / Select-all
 * floating toolbar, link spans selectable through LinkTapText's
 * observe-only tap observer). Because the container lives INSIDE the
 * transformed layer, the highlight is drawn in content space and rides the
 * transform every frame — the vc229 PDF glue standard, by construction
 * rather than by per-frame re-placement. Pointer positions are
 * inverse-transformed by the layer hit test, so a long-press lands on the
 * word under the finger at any zoom.
 *
 * Gesture ownership (one owner, Initial pass, like PdfPreview's vc227
 * loop): this surface arbitrates pan vs pinch vs selection and consumes a
 * change only when the transform actually spends it.
 *  - A stationary press that reaches the long-press timeout is
 *    selection-owned: the surface yields the whole gesture unconsumed, so
 *    the SelectionContainer creates the word selection and the same
 *    gesture's drag extends it — the page never pans under a selection
 *    drag.
 *  - A press that moves beyond touch slop before the timeout is a pan
 *    (scroll at fit, pan while zoomed), with a decaying fling on release.
 *  - Two pointers are a pinch, focal-anchored at the centroid; a second
 *    finger cancels a selection yield (the existing selection itself
 *    stays, glued, through the zoom).
 *  - A quick tap is never consumed: tap-elsewhere clears the selection
 *    through the SelectionContainer's own rule and a link tap still opens
 *    through LinkTapText. There is deliberately no double-tap zoom — it
 *    would fight link taps; pinch-out and the zoom pill's minus button
 *    (stepping back to fit) are the two-way return.
 *
 * The pager locks on document pages (ViewerNavigation, vc237, the
 * HTML/PDF rule): a zoomed pan or a selection-handle drag must never
 * slide the view to the neighbouring file. The side arrows and header
 * steppers remain the file switch, as on PDF.
 *
 * Honest limit: the LARGE-text renderer (>100k chars, LargeTextPreview)
 * keeps the old font-settle pinch. Its chunks exist only near the lazy
 * viewport, so a persistent transform pan would reveal blank space where
 * uncomposed chunks should be, and composing the whole document to pan
 * over it is the vc208 Death-4 ANR that renderer exists to prevent.
 */

/** Deepest total zoom (base text size x transform), browser-like. */
const val DOC_ZOOM_TOTAL_MAX: Float = 5f

/** Smallest total zoom — the same floor the persisted text scale uses. */
const val DOC_ZOOM_TOTAL_MIN: Float = TEXT_PREVIEW_SCALE_MIN

/** Fling starts only above this release velocity (px/s), as in PdfPreview. */
private const val DOC_FLING_MIN_VELOCITY: Float = 50f

/**
 * The width the document is laid out at, for a viewport [viewportWidthPx]
 * wide at transform [scale]: always the viewport width. The scale is a
 * draw/layer transform over that fixed layout, so no line ever re-wraps
 * as zoom changes. Pinned by DocZoomTest's line-break invariance test —
 * making the layout width a function of the scale (the font-zoom
 * mechanism) turns it red.
 */
fun docLayoutWidthPx(viewportWidthPx: Int, scale: Float): Int = viewportWidthPx

/** The transform-scale range for a document opened at [baseScale]. */
fun docTransformScaleRange(baseScale: Float): ClosedFloatingPointRange<Float> {
    val base = baseScale.coerceIn(TEXT_PREVIEW_SCALE_MIN, TEXT_PREVIEW_SCALE_MAX)
    return (DOC_ZOOM_TOTAL_MIN / base)..(DOC_ZOOM_TOTAL_MAX / base)
}

/** [scale] clamped so base x transform stays inside the total range. */
fun clampDocTransformScale(scale: Float, baseScale: Float): Float =
    scale.coerceIn(docTransformScaleRange(baseScale))

/**
 * Clamp the layer [offset] so the scaled content covers the viewport
 * where it is larger than it, centres horizontally where it is narrower
 * (zoomed out below fit), and top-aligns where it is shorter (a short
 * document never floats down the screen). Transform origin is the
 * content's top-left: screen = content x scale + offset.
 */
fun docClampOffset(
    offset: Offset,
    scale: Float,
    contentSize: IntSize,
    viewportSize: IntSize
): Offset {
    if (contentSize == IntSize.Zero || viewportSize == IntSize.Zero) return offset
    val scaledWidth = contentSize.width * scale
    val scaledHeight = contentSize.height * scale
    val x = if (scaledWidth <= viewportSize.width) {
        (viewportSize.width - scaledWidth) / 2f
    } else {
        offset.x.coerceIn(viewportSize.width - scaledWidth, 0f)
    }
    val y = if (scaledHeight <= viewportSize.height) {
        0f
    } else {
        offset.y.coerceIn(viewportSize.height - scaledHeight, 0f)
    }
    return Offset(x, y)
}

/** Where a content-space point lands on screen under the transform. */
fun docContentToScreen(point: Offset, scale: Float, offset: Offset): Offset =
    point * scale + offset

/** The content-space point under a screen point (the inverse transform). */
fun docScreenToContent(point: Offset, scale: Float, offset: Offset): Offset =
    (point - offset) / scale

/** The outcome of one gesture event (or button step) on the transform. */
data class DocZoomStep(
    val scale: Float,
    val offset: Offset,
    /** True when the transform actually spent the event (consume it). */
    val spendsDrag: Boolean
)

/**
 * One pointer event applied to the transform. Pure, so the focal maths,
 * clamps and arbitration are unit-pinned (DocZoomTest).
 *
 * Guards mirror TextPinch's proven accumulation: a pointer-count
 * transition event (finger landing/leaving) contributes nothing, and a
 * sub-deadband zoom ratio is jitter, not intent (its pan still counts).
 * The focal anchor uses the zoom ratio actually applied after clamping,
 * so pushing against the zoom limit does not drift the page.
 */
fun docZoomStep(
    scale: Float,
    offset: Offset,
    event: PinchEvent,
    baseScale: Float,
    contentSize: IntSize,
    viewportSize: IntSize
): DocZoomStep {
    val unchanged = DocZoomStep(scale, offset, spendsDrag = false)
    if (event.pressedCount < 1) return unchanged
    if (event.pressedCount != event.prevPressedCount) return unchanged
    if (event.pressedCount == 1) {
        if (event.pan == Offset.Zero) return unchanged
        val newOffset = docClampOffset(offset + event.pan, scale, contentSize, viewportSize)
        return DocZoomStep(scale, newOffset, spendsDrag = newOffset != offset)
    }
    val zoom = if (event.zoom <= 0f || abs(ln(event.zoom)) < PINCH_ZOOM_DEADBAND_LOG) {
        1f
    } else {
        event.zoom
    }
    if (zoom == 1f && event.pan == Offset.Zero) return unchanged
    val newScale = clampDocTransformScale(scale * zoom, baseScale)
    // The content point under the centroid stays under the centroid
    // (plus the fingers' own pan): solve offset' from
    // centroid + pan = contentPoint x newScale + offset'.
    val contentPoint = docScreenToContent(event.centroid, scale, offset)
    val newOffset = docClampOffset(
        event.centroid + event.pan - contentPoint * newScale,
        newScale,
        contentSize,
        viewportSize
    )
    return DocZoomStep(
        newScale,
        newOffset,
        spendsDrag = newScale != scale || newOffset != offset
    )
}

/**
 * Zoom to an absolute transform [targetScale] keeping the content point
 * under [focal] fixed — the zoom pill's step and the return-to-fit path.
 */
fun docZoomTo(
    scale: Float,
    offset: Offset,
    targetScale: Float,
    focal: Offset,
    baseScale: Float,
    contentSize: IntSize,
    viewportSize: IntSize
): DocZoomStep {
    val newScale = clampDocTransformScale(targetScale, baseScale)
    val contentPoint = docScreenToContent(focal, scale, offset)
    val newOffset = docClampOffset(
        focal - contentPoint * newScale,
        newScale,
        contentSize,
        viewportSize
    )
    return DocZoomStep(
        newScale,
        newOffset,
        spendsDrag = newScale != scale || newOffset != offset
    )
}

/**
 * The hoisted zoom state one document surface and its zoom pill share.
 * [baseScale] is the persisted text size the document opened at; [scale]
 * is the persistent transform zoom on top of it (1 = the page exactly as
 * laid out). Keyed per document by [rememberDocZoomState], so switching
 * files/entries starts back at fit, at the top.
 */
class DocZoomState internal constructor(val baseScale: Float) {

    var scale by mutableFloatStateOf(1f)
        internal set

    var offset by mutableStateOf(Offset.Zero)
        internal set

    /** Last measured viewport/content sizes, for the clamp and pill steps. */
    var viewportSize by mutableStateOf(IntSize.Zero)
        internal set

    var contentSize by mutableStateOf(IntSize.Zero)
        internal set

    /** What the zoom pill shows: base text size x transform zoom. */
    val totalScale: Float get() = baseScale * scale

    /** True while zoomed away from the as-laid-out page. */
    val isZoomed: Boolean get() = abs(scale - 1f) > 0.001f

    private fun stepTo(targetScale: Float) {
        val focal = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
        val step = docZoomTo(
            scale, offset, targetScale, focal, baseScale, contentSize, viewportSize
        )
        scale = step.scale
        offset = step.offset
    }

    /** One pill press in: the shared step factor, focal at screen centre. */
    fun zoomIn() = stepTo(scale * TEXT_ZOOM_STEP_FACTOR)

    /** One pill press out — stepping back through fit to the floor. */
    fun zoomOut() = stepTo(scale / TEXT_ZOOM_STEP_FACTOR)

    /** Back to the page exactly as laid out, keeping the reading position. */
    fun resetToFit() {
        scale = 1f
        offset = docClampOffset(Offset(0f, offset.y), 1f, contentSize, viewportSize)
    }
}

@Composable
fun rememberDocZoomState(key: Any, baseScale: Float): DocZoomState =
    remember(key, baseScale) { DocZoomState(baseScale) }

/**
 * The zoomable document surface: [content] measured once at the viewport
 * width with unbounded height (the fixed layout — line breaks never move),
 * placed under the persistent scale+translation layer, clipped to the
 * viewport, with the gesture arbitration described in the file header.
 * [contentPadding] is inside the layer, so the page margins scale with
 * the page, as in the browser.
 */
@Composable
fun DocZoomSurface(
    state: DocZoomState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    var flingJob by remember(state) { mutableStateOf<Job?>(null) }
    Layout(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { state.viewportSize = it }
            .pointerInput(state) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    flingJob?.cancel()
                    val downPosition = firstDown.position
                    val downTimeMillis = firstDown.uptimeMillis
                    var lastEventTimeMillis = downTimeMillis
                    var prevPressedCount = 1
                    var maxPressedCount = 1
                    var withinSlop = true
                    var panOwned = false
                    var selectionOwned = false
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(downTimeMillis, downPosition)

                    // The next event, with the long-press timeout raced
                    // against it (the PdfPreview vc227 pattern): a
                    // perfectly still press produces no events, so the
                    // timeout itself must be able to yield the gesture
                    // to selection. Once the gesture is owned either
                    // way, events are awaited plainly. The await lives
                    // in the top-level AwaitPointerEventScope extension
                    // below — a local suspend fun cannot call the
                    // restricted-scope awaitPointerEvent.
                    try {
                        var (event, yielded) = docZoomNextEvent(
                            owned = selectionOwned || panOwned ||
                                maxPressedCount > 1,
                            remainingMillis =
                                viewConfiguration.longPressTimeoutMillis -
                                    (lastEventTimeMillis - downTimeMillis)
                        )
                        if (yielded) selectionOwned = true
                        while (event.changes.any { it.pressed }) {
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size > maxPressedCount) {
                                maxPressedCount = pressed.size
                            }
                            lastEventTimeMillis = maxOf(
                                lastEventTimeMillis,
                                event.changes.maxOfOrNull { it.uptimeMillis }
                                    ?: lastEventTimeMillis
                            )
                            if (pressed.size != prevPressedCount) {
                                // Finger landing/leaving: the event's
                                // span/centroid are placement artefacts
                                // and spend nothing. A second finger
                                // cancels a selection yield (pinch wins;
                                // the selection itself stays glued).
                                velocityTracker.resetTracking()
                                if (pressed.size >= 2) selectionOwned = false
                            } else if (!selectionOwned) {
                                if (pressed.size == 1 && !panOwned) {
                                    val moved = (pressed.first().position - downPosition)
                                        .getDistance()
                                    when {
                                        moved > viewConfiguration.touchSlop -> {
                                            withinSlop = false
                                            panOwned = true
                                        }
                                        withinSlop &&
                                            pressed.first().uptimeMillis - downTimeMillis >=
                                            viewConfiguration.longPressTimeoutMillis ->
                                            selectionOwned = true
                                    }
                                }
                                if (!selectionOwned && (panOwned || pressed.size >= 2)) {
                                    val rawCentroid =
                                        event.calculateCentroid(useCurrent = true)
                                    val centroid = if (rawCentroid.isSpecified) {
                                        rawCentroid
                                    } else {
                                        Offset(
                                            state.viewportSize.width / 2f,
                                            state.viewportSize.height / 2f
                                        )
                                    }
                                    if (pressed.size == 1) {
                                        velocityTracker.addPosition(
                                            pressed.first().uptimeMillis,
                                            centroid
                                        )
                                    }
                                    val step = docZoomStep(
                                        scale = state.scale,
                                        offset = state.offset,
                                        event = PinchEvent(
                                            pressedCount = pressed.size,
                                            prevPressedCount = prevPressedCount,
                                            zoom = event.calculateZoom(),
                                            pan = event.calculatePan(),
                                            centroid = centroid
                                        ),
                                        baseScale = state.baseScale,
                                        contentSize = state.contentSize,
                                        viewportSize = state.viewportSize
                                    )
                                    if (step.spendsDrag) {
                                        state.scale = step.scale
                                        state.offset = step.offset
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                            prevPressedCount = pressed.size
                            val next = docZoomNextEvent(
                                owned = selectionOwned || panOwned ||
                                    maxPressedCount > 1,
                                remainingMillis =
                                    viewConfiguration.longPressTimeoutMillis -
                                        (lastEventTimeMillis - downTimeMillis)
                            )
                            event = next.first
                            if (next.second) selectionOwned = true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    }
                    // Fling: a released pan keeps its velocity as a
                    // decaying offset over the same clamp, dying at the
                    // content edge. A selection gesture never flings.
                    val rawVelocity = velocityTracker.calculateVelocity()
                    // A velocity component that cannot move the content
                    // (axis locked at fit, or already at the edge it
                    // pushes against) is dropped, so it cannot cancel
                    // the other axis's fling on the first frame.
                    val velocity = Offset(
                        x = if (state.contentSize.width * state.scale <=
                            state.viewportSize.width
                        ) {
                            0f
                        } else {
                            rawVelocity.x
                        },
                        y = if (state.contentSize.height * state.scale <=
                            state.viewportSize.height
                        ) {
                            0f
                        } else {
                            rawVelocity.y
                        }
                    )
                    if (!selectionOwned && panOwned && maxPressedCount == 1 &&
                        prevPressedCount == 1 &&
                        (abs(velocity.x) > DOC_FLING_MIN_VELOCITY ||
                            abs(velocity.y) > DOC_FLING_MIN_VELOCITY)
                    ) {
                        val startOffset = state.offset
                        flingJob = scope.launch {
                            val anim = Animatable(startOffset, Offset.VectorConverter)
                            var last = startOffset
                            anim.animateDecay(
                                initialVelocity = velocity,
                                animationSpec = exponentialDecay()
                            ) {
                                val clamped = docClampOffset(
                                    value,
                                    state.scale,
                                    state.contentSize,
                                    state.viewportSize
                                )
                                if (clamped == last && value != last) {
                                    flingJob?.cancel()
                                }
                                last = clamped
                                state.offset = clamped
                            }
                        }
                    }
                }
            },
        content = {
            Column(
                modifier = Modifier
                    .onSizeChanged { state.contentSize = it }
                    .padding(contentPadding)
            ) {
                content()
            }
        }
    ) { measurables, constraints ->
        val viewportWidth = constraints.maxWidth
        val viewportHeight = constraints.maxHeight
        // The fixed layout: measured at the viewport width whatever the
        // zoom scale is, with unbounded height so the whole document
        // lays out once. Only the layer below scales it.
        // withoutReadObservation: the scale must not invalidate this
        // measure — a pinch frame is a layer transform only, never a
        // re-layout (that is the whole no-reflow law).
        val layoutWidth = Snapshot.withoutReadObservation {
            docLayoutWidthPx(viewportWidth, state.scale)
        }
        val placeable = measurables.first().measure(
            Constraints(
                minWidth = layoutWidth,
                maxWidth = layoutWidth,
                minHeight = 0,
                maxHeight = Constraints.Infinity
            )
        )
        layout(viewportWidth, viewportHeight) {
            placeable.placeWithLayer(0, 0) {
                scaleX = state.scale
                scaleY = state.scale
                translationX = state.offset.x
                translationY = state.offset.y
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/**
 * The zoom pill for a [DocZoomState], isolated in its own composable so
 * reading the live total scale recomposes only the pill on a pinch
 * frame — never the host page around it.
 */
@Composable
internal fun DocZoomButtons(state: DocZoomState, modifier: Modifier = Modifier) {
    TextZoomButtons(
        scale = state.totalScale,
        onZoomIn = { state.zoomIn() },
        onZoomOut = { state.zoomOut() },
        modifier = modifier,
        minScale = DOC_ZOOM_TOTAL_MIN,
        maxScale = DOC_ZOOM_TOTAL_MAX
    )
}

/**
 * vc237 — the next pointer event for the doc-zoom gesture, with the
 * long-press timeout raced against it (the PdfPreview vc227 pattern):
 * a perfectly still press produces no events, so the timeout itself
 * must be able to yield the gesture to selection. Returns the event
 * and whether the gesture yielded to selection on this wait. Once the
 * gesture is [owned] either way, events are awaited plainly. Top-level
 * AwaitPointerEventScope extension because a local suspend fun cannot
 * call the restricted-scope awaitPointerEvent.
 */
private suspend fun AwaitPointerEventScope.docZoomNextEvent(
    owned: Boolean,
    remainingMillis: Long
): Pair<PointerEvent, Boolean> {
    if (owned) {
        return awaitPointerEvent(PointerEventPass.Initial) to false
    }
    if (remainingMillis <= 0L) {
        return awaitPointerEvent(PointerEventPass.Initial) to true
    }
    val event = withTimeoutOrNull(remainingMillis) {
        awaitPointerEvent(PointerEventPass.Initial)
    }
    if (event == null) {
        return awaitPointerEvent(PointerEventPass.Initial) to true
    }
    return event to false
}
