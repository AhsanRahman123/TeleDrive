package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import com.drdisagree.teledrive.presentation.common.LocalSelectableTextHost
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
 * Selection is app-owned (vc238 item 15, DocSelection.kt — the PDF
 * vc227 single-owner pattern): rendered text nodes register with the
 * surface's controller, and highlight, constant-size handles, the
 * Copy / Select-all pill and the magnifier are drawn in screen space
 * OUTSIDE the transform, glued to the words through every zoom and
 * pan. vc237's SelectionContainer inside the layer ballooned the
 * handles with zoom, left the toolbar stale under the header with
 * framework-injected items, and never cleared on a tap in empty
 * space inside the TXT node.
 *
 * Gesture ownership (one owner, Initial pass, like PdfPreview's vc227
 * loop): this surface arbitrates pan vs pinch vs selection.
 *  - A press starting on a selection handle drags that endpoint.
 *  - A stationary press that reaches the long-press timeout creates
 *    the word selection (or clears on empty space); the same
 *    gesture's drag extends it — the page never pans under it.
 *  - A press that moves beyond touch slop before the timeout is a pan
 *    (scroll at fit, pan while zoomed), with a decaying fling on release.
 *  - Two pointers are a pinch, focal-anchored at the centroid; a second
 *    finger cancels a selection drag (the selection itself stays,
 *    glued, through the zoom).
 *  - A quick tap is never consumed: tap on empty space anywhere
 *    clears the selection, tap on text keeps it, and a link tap
 *    still opens through LinkTapText. There is deliberately no
 *    double-tap zoom — it would fight link taps; pinch-out, the
 *    pill's minus button and tap-percent reset are the return.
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
 * where it is larger than it and centres where it is smaller.
 *
 * vc239 slice B (small-TXT zoom sticking): the vertical centre for a
 * short document is a CONTINUOUS blend, not vc238's scale==1 top
 * special case. At fit the document sits at the top (offset 0); as
 * the transform moves away from fit in either direction the offset
 * eases to fully centred by one ladder rung
 * ([TEXT_ZOOM_STEP_FACTOR]) and stays centred beyond it. The old
 * special case snapped between top and centre across an epsilon of
 * scale — the sticking Pranto filmed at his 70% base. Continuity is
 * pinned by DocZoomTest (0.999/1/1.001 move <1px; restoring the
 * special case turns it red). Reset-to-fit still lands explicitly
 * at the top ([docResetOffset]).
 *
 * [inkBounds] is the rendered text's ink rect in content space, when
 * the host knows it: while the scaled ink fits the viewport width,
 * x is clamped so the ink can never be walked off either edge — a
 * one-word line in a full-width layout otherwise slides left out of
 * view under centre-focal button zoom. Full-width ink wider than
 * the viewport pans exactly as before.
 * Transform origin is the content's top-left:
 * screen = content x scale + offset.
 */
fun docClampOffset(
    offset: Offset,
    scale: Float,
    contentSize: IntSize,
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    // vc260 slice C: opaque chrome overlaying the viewport. The
    // visible band is [topInsetPx, viewportHeight - bottomInsetPx];
    // header clearance lives HERE, in unscaled screen px, never as
    // padding inside the zoom-scaled layer (at 70% total the old
    // in-layer header padding shrank to 70% and the top lines slid
    // under the opaque bar, with offset.y clamped at 0 so no pan
    // could bring them back). Hosts pass status+bar on top and
    // navigation-bar + zoom-pill clearance at the bottom; in-layer
    // contentPadding is page margins only.
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): Offset {
    if (contentSize == IntSize.Zero || viewportSize == IntSize.Zero) return offset
    val top = topInsetPx.coerceAtLeast(0f)
    val bottom = bottomInsetPx.coerceAtLeast(0f)
    val visibleHeight = (viewportSize.height - top - bottom).coerceAtLeast(0f)
    val scaledWidth = contentSize.width * scale
    val scaledHeight = contentSize.height * scale
    var x = if (scaledWidth <= viewportSize.width) {
        (viewportSize.width - scaledWidth) / 2f
    } else {
        offset.x.coerceIn(viewportSize.width - scaledWidth, 0f)
    }
    if (inkBounds != null && (inkBounds.right - inkBounds.left) * scale <= viewportSize.width) {
        val lo = -inkBounds.left * scale
        val hi = viewportSize.width - inkBounds.right * scale
        if (lo <= hi) x = x.coerceIn(lo, hi)
    }
    val y = if (scaledHeight <= visibleHeight) {
        // Short document: top-aligned in the VISIBLE band at fit
        // (offset.y == topInsetPx, first line below the bar at
        // every total zoom), easing to the visible band's centre
        // as the transform leaves fit (vc239 slice B continuity,
        // now inset-aware).
        val centre = top + (visibleHeight - scaledHeight) / 2f
        val t = if (scale > 0f) {
            (abs(ln(scale)) / ln(TEXT_ZOOM_STEP_FACTOR)).coerceIn(0f, 1f)
        } else {
            1f
        }
        top + (centre - top) * (t * t * (3f - 2f * t))
    } else {
        offset.y.coerceIn(
            viewportSize.height - bottom - scaledHeight, top
        )
    }
    return Offset(x, y)
}

/**
 * vc260 slice C — the reachable vertical offset range (min..max)
 * for the scrollbar and the go-to-top/bottom buttons: a tall
 * document scrolls between the bottom bound (content end above
 * the bottom inset) and [topInsetPx] (content top below the
 * header); a short document rests at the single clamp position.
 */
fun docVerticalOffsetRange(
    scale: Float,
    contentSize: IntSize,
    viewportSize: IntSize,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): ClosedFloatingPointRange<Float> {
    val top = docClampOffset(
        Offset(0f, Float.MAX_VALUE), scale, contentSize, viewportSize,
        null, topInsetPx, bottomInsetPx
    ).y
    val bottom = docClampOffset(
        Offset(0f, -Float.MAX_VALUE), scale, contentSize, viewportSize,
        null, topInsetPx, bottomInsetPx
    ).y
    return minOf(bottom, top)..maxOf(bottom, top)
}

/** Scroll distance (px) from the document top for [offsetY]. */
fun docScrollOffsetPx(
    offsetY: Float,
    range: ClosedFloatingPointRange<Float>
): Float = (range.endInclusive - offsetY)
    .coerceIn(0f, (range.endInclusive - range.start).coerceAtLeast(0f))

/** The offset.y that puts the scroll distance at [scrollPx]. */
fun docOffsetYForScrollPx(
    scrollPx: Float,
    range: ClosedFloatingPointRange<Float>
): Float = range.endInclusive - scrollPx
    .coerceIn(0f, (range.endInclusive - range.start).coerceAtLeast(0f))

/** Go-to-top target: content top below the header, x clamped. */
fun docGoToTopOffset(
    offset: Offset,
    scale: Float,
    contentSize: IntSize,
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): Offset = docClampOffset(
    Offset(offset.x, Float.MAX_VALUE), scale, contentSize, viewportSize,
    inkBounds, topInsetPx, bottomInsetPx
)

/** Go-to-bottom target: content end above the bottom inset. */
fun docGoToBottomOffset(
    offset: Offset,
    scale: Float,
    contentSize: IntSize,
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): Offset = docClampOffset(
    Offset(offset.x, -Float.MAX_VALUE), scale, contentSize, viewportSize,
    inkBounds, topInsetPx, bottomInsetPx
)

/**
 * Where reset-to-fit lands: transform 1, a short document explicitly
 * at the visible TOP below the header (never wherever the
 * centre blend left it), a tall
 * document keeping its reading position clamped into the fit scroll
 * range. The return path stays two-way and smooth because
 * animateResetToFit interpolates to exactly this offset.
 */
fun docResetOffset(
    offset: Offset,
    contentSize: IntSize,
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): Offset {
    if (contentSize == IntSize.Zero || viewportSize == IntSize.Zero) {
        return Offset(0f, offset.y)
    }
    val top = topInsetPx.coerceAtLeast(0f)
    val bottom = bottomInsetPx.coerceAtLeast(0f)
    val visibleHeight = (viewportSize.height - top - bottom).coerceAtLeast(0f)
    val x = docClampOffset(
        Offset.Zero, 1f, contentSize, viewportSize, inkBounds,
        topInsetPx, bottomInsetPx
    ).x
    val y = if (contentSize.height <= visibleHeight) {
        // Explicitly at the visible top, below the header.
        top
    } else {
        offset.y.coerceIn(
            viewportSize.height - bottom - contentSize.height, top
        )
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
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): DocZoomStep {
    val unchanged = DocZoomStep(scale, offset, spendsDrag = false)
    if (event.pressedCount < 1) return unchanged
    if (event.pressedCount != event.prevPressedCount) return unchanged
    if (event.pressedCount == 1) {
        if (event.pan == Offset.Zero) return unchanged
        val newOffset = docClampOffset(
            offset + event.pan, scale, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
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
        viewportSize,
        inkBounds,
        topInsetPx,
        bottomInsetPx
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
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): DocZoomStep {
    val newScale = clampDocTransformScale(targetScale, baseScale)
    val contentPoint = docScreenToContent(focal, scale, offset)
    val newOffset = docClampOffset(
        focal - contentPoint * newScale,
        newScale,
        contentSize,
        viewportSize,
        inkBounds,
        topInsetPx,
        bottomInsetPx
    )
    return DocZoomStep(
        newScale,
        newOffset,
        spendsDrag = newScale != scale || newOffset != offset
    )
}

/**
 * vc238 item 14 — the button ladder: totals reachable by button from
 * 100% stepping [TEXT_ZOOM_STEP_FACTOR]. The first press after a
 * pinch snaps to the next rung instead of multiplying the pinch's
 * arbitrary total (219% x 1.25 = an odd 274% nobody chose).
 */
fun docLadderTotal(currentTotal: Float, zoomIn: Boolean): Float {
    val rungs = generateSequence(1f) { it * TEXT_ZOOM_STEP_FACTOR }
        .takeWhile { it <= DOC_ZOOM_TOTAL_MAX }
        .toList()
    val all = (rungs.map { 1f / it } + rungs).distinct().sorted()
    val eps = 0.0001f
    val target = if (zoomIn) {
        all.firstOrNull { it > currentTotal + eps } ?: DOC_ZOOM_TOTAL_MAX
    } else {
        all.lastOrNull { it < currentTotal - eps } ?: DOC_ZOOM_TOTAL_MIN
    }
    return target.coerceIn(DOC_ZOOM_TOTAL_MIN, DOC_ZOOM_TOTAL_MAX)
}

/** The pill percent: rounded, never truncated (219.6% reads 220%). */
fun docZoomPercent(totalScale: Float): Int =
    kotlin.math.round(totalScale * 100f).toInt()

/**
 * One frame of a button-zoom animation: log-interpolate the scale
 * from [startScale] toward [targetScale] and solve the offset from
 * the fixed [focal] each frame, so the content point under the focal
 * never moves during the ~200 ms animation.
 */
fun docZoomInterpolate(
    startScale: Float,
    startOffset: Offset,
    targetScale: Float,
    fraction: Float,
    focal: Offset,
    baseScale: Float,
    contentSize: IntSize,
    viewportSize: IntSize,
    inkBounds: Rect? = null,
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f
): DocZoomStep {
    val f = fraction.coerceIn(0f, 1f)
    val scale = kotlin.math.exp(
        ln(startScale) + (ln(targetScale) - ln(startScale)) * f
    )
    return docZoomTo(
        startScale, startOffset, scale, focal, baseScale, contentSize, viewportSize,
        inkBounds, topInsetPx, bottomInsetPx
    )
}

/**
 * The hoisted zoom state one document surface and its zoom pill share.
 * [baseScale] is the persisted text size the document opened at; [scale]
 * is the persistent transform zoom on top of it (1 = the page exactly as
 * laid out). Keyed per document by [rememberDocZoomState], so switching
 * files/entries starts back at fit, at the top.
 */
class DocZoomState internal constructor(initialBaseScale: Float) {

    /**
     * The persisted text size the document opened at. vc238 item 14:
     * updatable in place — a base change (the persisted size settling
     * after open) preserves the total zoom and offset instead of
     * recreating the state and flying back to the top (vc237 RC4).
     */
    var baseScale: Float by mutableFloatStateOf(initialBaseScale)
        private set

    var scale by mutableFloatStateOf(1f)
        internal set

    var offset by mutableStateOf(Offset.Zero)
        internal set

    /** Last measured viewport/content sizes, for the clamp and pill steps. */
    var viewportSize by mutableStateOf(IntSize.Zero)
        internal set

    var contentSize by mutableStateOf(IntSize.Zero)
        internal set

    /**
     * Rendered-text ink bounds in content space, reported by the
     * surface from the selection nodes (vc239 slice B): the clamp
     * keeps short-line ink on screen while it fits the viewport.
     * Null (saved-link card, not yet laid out) pans as before.
     */
    var inkBounds by mutableStateOf<Rect?>(null)
        internal set

    /** What the zoom pill shows: base text size x transform zoom. */
    val totalScale: Float get() = baseScale * scale

    /** True while zoomed away from the as-laid-out page. */
    val isZoomed: Boolean get() = abs(scale - 1f) > 0.001f

    /**
     * vc238 item 14: the live selection centre in screen space, set
     * by the surface while a selection exists. Button zoom anchors
     * on it so the selected words stay put; null falls back to the
     * visible centre.
     */
    var selectionCentre: (() -> Offset?)? = null

    /**
     * vc260 slice C: opaque chrome over the viewport top (status
     * bar + host top bar), in px, reported by the surface. The
     * clamp, reset, go-to and scrollbar all work in the visible
     * band below it.
     */
    var topInsetPx by mutableFloatStateOf(0f)
        internal set

    /** Navigation bar + zoom-pill clearance over the bottom, px. */
    var bottomInsetPx by mutableFloatStateOf(0f)
        internal set

    /**
     * The surface's fling canceller, so a scrollbar drag or a
     * go-to-top/bottom press from the host's top bar stops an
     * in-flight fling instead of fighting it.
     */
    var cancelFling: (() -> Unit)? = null

    /**
     * vc260 slice C landing bookkeeping for [landInVisibleBand]:
     * whether the opening landing has happened, and the top bound
     * it last landed/clamped against (so a later inset growth can
     * tell "sitting at the document top" from mid-document).
     */
    private var hasLandedInBand: Boolean = false
    private var lastTopBoundY: Float = 0f

    private var animationJob: Job? = null

    /**
     * The total an in-flight button animation is heading to. A rapid
     * second press ladders from HERE, not from the mid-animation
     * total — otherwise two quick presses land on the same rung as
     * one (the second press re-targets the rung already in flight).
     */
    private var pendingTargetTotal: Float? = null

    /** The button-zoom focal: selection centre, else visible centre. */
    fun buttonFocal(): Offset =
        selectionCentre?.invoke() ?: Offset(
            viewportSize.width / 2f,
            topInsetPx + (viewportSize.height - topInsetPx - bottomInsetPx) / 2f
        )

    /** A base-size change keeps the total zoom and offset exactly. */
    fun updateBaseScale(newBaseScale: Float) {
        val clamped = newBaseScale.coerceIn(
            TEXT_PREVIEW_SCALE_MIN, TEXT_PREVIEW_SCALE_MAX
        )
        if (abs(clamped - baseScale) <= 0.0001f) return
        val total = totalScale
        baseScale = clamped
        scale = clampDocTransformScale(total / clamped, clamped)
        // Offset untouched: the content re-lays-out at the new base
        // size and the inverse transform keeps every word in place.
    }

    private fun stepTo(targetTotal: Float) {
        cancelAnimation()
        pendingTargetTotal = null
        val step = docZoomTo(
            scale, offset, targetTotal / baseScale, buttonFocal(),
            baseScale, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
        scale = step.scale
        offset = step.offset
    }

    /** One pill press in: the next ladder rung above the total. */
    fun zoomIn() = stepTo(docLadderTotal(totalScale, zoomIn = true))

    /** One pill press out: the next ladder rung below the total. */
    fun zoomOut() = stepTo(docLadderTotal(totalScale, zoomIn = false))

    /** Back to the page exactly as laid out, keeping the reading position. */
    fun resetToFit() {
        cancelAnimation()
        pendingTargetTotal = null
        scale = 1f
        offset = docResetOffset(
            offset, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
    }

    fun cancelAnimation() {
        animationJob?.cancel()
        animationJob = null
        pendingTargetTotal = null
    }

    /**
     * vc260 slice C: land the offset in the visible band when the
     * insets/sizes become known or change. The OPENING landing is
     * the document top below the header — a plain clamp cannot do
     * it, because the fresh offset 0 is already inside the tall
     * document's clamp range (max = topInsetPx) and clamps to
     * itself, leaving the first lines under the opaque bar (the
     * vc260 emulator failure: offset.y 0, expected the inset).
     * Later changes (rotation, bar height, base re-layout) keep a
     * document sitting at its top glued to the new top bound and
     * clamp a mid-document position into the new range.
     */
    fun landInVisibleBand(topInsetPx: Float, bottomInsetPx: Float) {
        if (contentSize == IntSize.Zero || viewportSize == IntSize.Zero) return
        val topBound = docGoToTopOffset(
            offset, scale, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
        offset = if (!hasLandedInBand || offset.y >= lastTopBoundY - 0.5f) {
            topBound
        } else {
            docClampOffset(
                offset, scale, contentSize, viewportSize, inkBounds,
                topInsetPx, bottomInsetPx
            )
        }
        lastTopBoundY = topBound.y
        hasLandedInBand = true
    }

    /** Reachable vertical range for scrollbar / go-to (slice C). */
    fun verticalOffsetRange(): ClosedFloatingPointRange<Float> =
        docVerticalOffsetRange(
            scale, contentSize, viewportSize, topInsetPx, bottomInsetPx
        )

    /**
     * Scrollbar drag landing: [scrollPx] from the document top,
     * through the same clamp as a pan. Cancels any button
     * animation; the surface cancels the fling on drag start.
     */
    fun scrollToScrollPx(scrollPx: Float) {
        cancelAnimation()
        val range = verticalOffsetRange()
        offset = docClampOffset(
            Offset(offset.x, docOffsetYForScrollPx(scrollPx, range)),
            scale, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
    }

    /** Animated go-to-top (host top-bar button): first line below the bar. */
    fun goToTop(scope: kotlinx.coroutines.CoroutineScope) =
        animateOffsetTo(
            scope,
            docGoToTopOffset(
                offset, scale, contentSize, viewportSize, inkBounds,
                topInsetPx, bottomInsetPx
            )
        )

    /**
     * vc265 document Find: animated reveal of a content-space Y
     * (a match's top), landed a third down the visible band through
     * the same clamp as a pan. Scale and x are untouched.
     */
    fun scrollToContentY(scope: kotlinx.coroutines.CoroutineScope, contentY: Float) {
        val band = (viewportSize.height - topInsetPx - bottomInsetPx)
            .coerceAtLeast(0f)
        val target = docClampOffset(
            Offset(offset.x, topInsetPx + band / 3f - contentY * scale),
            scale, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
        animateOffsetTo(scope, target)
    }

    /** Animated go-to-bottom: last line above nav + zoom pill. */
    fun goToBottom(scope: kotlinx.coroutines.CoroutineScope) =
        animateOffsetTo(
            scope,
            docGoToBottomOffset(
                offset, scale, contentSize, viewportSize, inkBounds,
                topInsetPx, bottomInsetPx
            )
        )

    private fun animateOffsetTo(
        scope: kotlinx.coroutines.CoroutineScope,
        targetOffset: Offset
    ) {
        cancelFling?.invoke()
        cancelAnimation()
        val startOffset = offset
        if (startOffset == targetOffset) return
        // Frame-clock Animatable, not a delay() loop: the delay
        // loop froze mid-flight on the emulator (runs 51490875565
        // and 51495477242 both stopped at the identical offset,
        // still frozen after a 15s poll) — delay on the
        // composition scope's frame-clock dispatcher only resumes
        // when a frame is scheduled, and nothing schedules frames
        // between its steps once the surface is otherwise idle.
        // Animatable drives its own frames and lands exactly.
        animationJob = scope.launch {
            Animatable(0f).animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = DOC_ZOOM_ANIMATION_FRAMES *
                        DOC_ZOOM_ANIMATION_FRAME_MS.toInt(),
                    easing = FastOutSlowInEasing
                )
            ) {
                offset = Offset(
                    startOffset.x + (targetOffset.x - startOffset.x) * value,
                    startOffset.y + (targetOffset.y - startOffset.y) * value
                )
            }
            offset = targetOffset
        }
    }

    /**
     * Animated button zoom (~200 ms): scale and offset move together
     * with the focal stationary (docZoomInterpolate). A new press
     * retargets from the current frame; a pinch/pan cancels via
     * [cancelAnimation] from the surface.
     */
    fun animateZoom(scope: kotlinx.coroutines.CoroutineScope, zoomIn: Boolean) {
        val targetTotal = docLadderTotal(pendingTargetTotal ?: totalScale, zoomIn)
        animateTo(scope, targetTotal / baseScale, buttonFocal())
        pendingTargetTotal = targetTotal
    }

    /** Animated tap-percent reset back to fit, reading position kept. */
    fun animateResetToFit(scope: kotlinx.coroutines.CoroutineScope) {
        cancelAnimation()
        pendingTargetTotal = baseScale
        val startScale = scale
        val startOffset = offset
        val targetOffset = docResetOffset(
            offset, contentSize, viewportSize, inkBounds,
            topInsetPx, bottomInsetPx
        )
        animationJob = scope.launch {
            val frames = DOC_ZOOM_ANIMATION_FRAMES
            for (frame in 1..frames) {
                kotlinx.coroutines.delay(DOC_ZOOM_ANIMATION_FRAME_MS)
                val f = frame.toFloat() / frames
                val eased = f * f * (3f - 2f * f)
                scale = kotlin.math.exp(
                    ln(startScale) + (ln(1f) - ln(startScale)) * eased
                )
                offset = Offset(
                    startOffset.x + (targetOffset.x - startOffset.x) * eased,
                    startOffset.y + (targetOffset.y - startOffset.y) * eased
                )
            }
            scale = 1f
            offset = targetOffset
            pendingTargetTotal = null
        }
    }

    private fun animateTo(
        scope: kotlinx.coroutines.CoroutineScope,
        targetScale: Float,
        focal: Offset
    ) {
        cancelAnimation()
        val startScale = scale
        val startOffset = offset
        animationJob = scope.launch {
            val frames = DOC_ZOOM_ANIMATION_FRAMES
            for (frame in 1..frames) {
                kotlinx.coroutines.delay(DOC_ZOOM_ANIMATION_FRAME_MS)
                val f = frame.toFloat() / frames
                val eased = f * f * (3f - 2f * f)
                val step = docZoomInterpolate(
                    startScale, startOffset, targetScale, eased, focal,
                    baseScale, contentSize, viewportSize, inkBounds,
                    topInsetPx, bottomInsetPx
                )
                scale = step.scale
                offset = step.offset
            }
            pendingTargetTotal = null
        }
    }
}

/** ~200 ms button-zoom animation: 13 frames of 16 ms. */
private const val DOC_ZOOM_ANIMATION_FRAMES: Int = 13
private const val DOC_ZOOM_ANIMATION_FRAME_MS: Long = 16L

@Composable
fun rememberDocZoomState(key: Any, baseScale: Float): DocZoomState {
    // Keyed by document only: a base-scale change updates the state
    // in place, preserving total zoom and offset (vc238 item 14).
    val state = remember(key) { DocZoomState(baseScale) }
    androidx.compose.runtime.LaunchedEffect(state, baseScale) {
        state.updateBaseScale(baseScale)
    }
    return state
}

/**
 * The zoomable document surface: [content] measured once at the viewport
 * width with unbounded height (the fixed layout — line breaks never move),
 * placed under the persistent scale+translation layer, clipped to the
 * viewport, with the gesture arbitration described in the file header.
 * [contentPadding] is inside the layer, so the page margins scale with
 * the page, as in the browser. vc260 slice C: it is page margins ONLY
 * — header/bottom clearance is [topInsetPx]/[bottomInsetPx] in the
 * clamp, in unscaled screen px, so the first line sits below the
 * opaque bar at every total zoom (70% included) and the last line
 * above the navigation bar + zoom pill. The fraction scrollbar
 * overlays the scaled content in the same visible band.
 */
@Composable
fun DocZoomSurface(
    state: DocZoomState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    // vc260 slice C: status bar + host top bar overlaying the
    // viewport top (0 when the host stage already sits below its
    // bar, the local route). Drives the clamp/reset/go-to/
    // scrollbar and the selection pill's below-header clamp.
    topInsetPx: Float = 0f,
    // vc260 slice C: navigation bar + zoom-pill clearance over
    // the viewport bottom, same consumers as the top inset.
    bottomInsetPx: Float = 0f,
    // vc265 document Find: registration into the host toolbar
    // (null = no find button, e.g. the saved-link card, a neighbour
    // page, or a bare test host). The search corpus is this
    // surface's rendered nodes; behaviour otherwise frozen.
    findRegistrar: DocFindRegistrar? = null,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    var flingJob by remember(state) { mutableStateOf<Job?>(null) }
    // vc238 item 15: the app-owned selection (DocSelection.kt). The
    // controller's geometry bridges content space (fixed layout) and
    // screen space (the live transform); the overlay draws outside
    // the transform so handles stay constant-size and glued.
    val selection = remember(state) { DocSelectionController() }
    // vc265 document Find over the rendered nodes (TXT/code/MD/
    // extracted text alike — the corpus is what is on screen).
    val findController = remember(state) { DocFindController() }
    var findSegments by remember(state) {
        mutableStateOf<List<DocFindSegment>>(emptyList())
    }
    val findScope = rememberCoroutineScope()
    DisposableEffect(findRegistrar, findController) {
        findRegistrar?.register(findController)
        onDispose {
            findRegistrar?.unregister(findController)
            findController.close()
        }
    }
    LaunchedEffect(findController, selection, state) {
        var matches: List<DocFindMatch> = emptyList()
        var current = -1
        fun publish(reveal: Boolean) {
            findSegments = matches.mapIndexed { index, match ->
                DocFindSegment(null, match.start, match.end, index == current)
            }
            findController.publish(matches.size, current)
            if (reveal && current in matches.indices) {
                val match = matches[current]
                docFindSegmentContentTop(
                    selection,
                    DocFindSegment(null, match.start, match.end, true)
                )?.let { top -> state.scrollToContentY(findScope, top) }
            }
        }
        fun search(query: String) {
            val corpus = docFindNodeCorpus(
                selection.orderedNodes().map {
                    SelectableNodeText(it.id, it.text, it.separatorBefore)
                }
            )
            matches = docFindMatches(corpus.text, query)
            current = if (matches.isEmpty()) -1 else 0
            publish(reveal = true)
        }
        findController.onQueryChanged = { search(it) }
        findController.onOpened = {
            if (findController.query.isNotBlank()) search(findController.query)
        }
        findController.onStep = { delta ->
            current = docFindStepIndex(current, matches.size, delta)
            publish(reveal = true)
        }
        findController.onClosed = {
            matches = emptyList()
            current = -1
            findSegments = emptyList()
            findController.publish(0, -1)
        }
    }
    var rootCoordinates by remember(state) {
        mutableStateOf<LayoutCoordinates?>(null)
    }
    selection.contentOriginOf = { node ->
        val nodeCoordinates = node.coordinates
        val root = rootCoordinates
        if (nodeCoordinates == null || root == null ||
            !nodeCoordinates.isAttached || !root.isAttached
        ) {
            null
        } else {
            val screenOrigin =
                nodeCoordinates.positionInRoot() - root.positionInRoot()
            docScreenToContent(screenOrigin, state.scale, state.offset)
        }
    }
    selection.screenPointOf = { point ->
        docContentToScreen(point, state.scale, state.offset)
    }
    selection.contentScale = { state.scale }
    // vc239 slice B: report the ink bounds once per laid-out size
    // (content space, so pan/zoom frames do not recompute them) for
    // the clamp's short-line x anchor.
    var inkReportedFor by remember(state) { mutableStateOf(IntSize.Zero) }
    androidx.compose.runtime.LaunchedEffect(selection.version, state.contentSize) {
        if (state.contentSize != IntSize.Zero &&
            state.contentSize != inkReportedFor
        ) {
            selection.inkBounds()?.let { ink ->
                state.inkBounds = ink
                inkReportedFor = state.contentSize
            }
        }
    }
    state.selectionCentre = { selection.selectionCentreScreen() }
    state.topInsetPx = topInsetPx
    state.bottomInsetPx = bottomInsetPx
    state.cancelFling = { flingJob?.cancel() }
    // vc260 slice C: land inside the visible band as soon as the
    // insets and sizes are known (open: offset 0 -> topInsetPx, so
    // the first line is below the bar before any pan), and keep
    // landing there when they change (rotation, bar height, base
    // re-layout). Mid-document positions clamp to themselves.
    // landInVisibleBand, not a bare clamp: 0 is inside the tall
    // clamp range, so clamping the fresh offset left it at 0.
    androidx.compose.runtime.LaunchedEffect(
        state, topInsetPx, bottomInsetPx, state.contentSize, state.viewportSize
    ) {
        state.landInVisibleBand(topInsetPx, bottomInsetPx)
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            // Tap-empty-clears in the Final pass on the OUTER box,
            // so a tap claimed by chrome above the document never
            // clears (DocSelection) — and so the vc260 scrollbar
            // strip over the right edge, a sibling of the document
            // layout, cannot swallow the tap: a plain tap on its
            // track is empty space and clears, a drag passes the
            // slop check and never does. Box and layout share an
            // origin, so the point mapping is unchanged.
            .docSelectionTapClear(selection) { point ->
                docScreenToContent(point, state.scale, state.offset)
            }
    ) {
    Layout(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onGloballyPositioned { rootCoordinates = it }
            .onSizeChanged { state.viewportSize = it }
            .pointerInput(state) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    val downPosition = firstDown.position
                    // A press on the Copy / Select-all pill is chrome:
                    // it drains here and never pans, selects or clears
                    // the document underneath it.
                    val chromeOwned = selection.isOnPill(downPosition)
                    if (!chromeOwned) {
                        flingJob?.cancel()
                        state.cancelAnimation()
                    }
                    val downTimeMillis = firstDown.uptimeMillis
                    var lastEventTimeMillis = downTimeMillis
                    var prevPressedCount = 1
                    var maxPressedCount = 1
                    var withinSlop = true
                    var panOwned = false
                    var selectionOwned = false
                    // vc238 item 15: a press starting on a selection
                    // handle drags that endpoint (true = start).
                    var handleDrag: Boolean? = if (chromeOwned) {
                        null
                    } else {
                        selection.handleTips()
                    }?.let { (startTip, endTip) ->
                            when {
                                docHandleHit(downPosition, startTip, density) -> true
                                docHandleHit(downPosition, endTip, density) -> false
                                else -> null
                            }
                        }
                    fun beginSelection() {
                        if (chromeOwned) return
                        // Long-press: own word selection, or clear on
                        // empty space. The drag then extends it.
                        val contentPoint = docScreenToContent(
                            downPosition, state.scale, state.offset
                        )
                        if (!selection.selectWordAt(contentPoint)) {
                            selection.clear()
                        }
                        selectionOwned = true
                    }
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
                            owned = selectionOwned || panOwned || chromeOwned ||
                                maxPressedCount > 1,
                            remainingMillis =
                                viewConfiguration.longPressTimeoutMillis -
                                    (lastEventTimeMillis - downTimeMillis)
                        )
                        if (yielded && handleDrag == null) beginSelection()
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
                                if (pressed.size >= 2) {
                                    // Pinch wins; the selection itself
                                    // stays, glued through the zoom.
                                    selectionOwned = false
                                    handleDrag = null
                                    selection.hideMagnifier()
                                }
                            } else if (chromeOwned && pressed.size == 1) {
                                // Pill press: drain, spend nothing.
                            } else if (handleDrag != null && pressed.size == 1) {
                                val contentPoint = docScreenToContent(
                                    pressed.first().position,
                                    state.scale, state.offset
                                )
                                selection.moveHandle(handleDrag == true, contentPoint)
                                event.changes.forEach { it.consume() }
                            } else if (selectionOwned && pressed.size == 1) {
                                val contentPoint = docScreenToContent(
                                    pressed.first().position,
                                    state.scale, state.offset
                                )
                                selection.extendTo(contentPoint)
                                event.changes.forEach { it.consume() }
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
                                            beginSelection()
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
                                        viewportSize = state.viewportSize,
                                        inkBounds = state.inkBounds,
                                        topInsetPx = topInsetPx,
                                        bottomInsetPx = bottomInsetPx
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
                                owned = selectionOwned || panOwned || chromeOwned ||
                                    handleDrag != null || maxPressedCount > 1,
                                remainingMillis =
                                    viewConfiguration.longPressTimeoutMillis -
                                        (lastEventTimeMillis - downTimeMillis)
                            )
                            event = next.first
                            if (next.second && handleDrag == null) beginSelection()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    }
                    selection.hideMagnifier()
                    // Tap-empty-clears lives in the Final-pass
                    // observer on this surface (docSelectionTapClear):
                    // only an unclaimed tap clears, so the pill, zoom
                    // buttons and header never clear by being tapped.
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
                            state.viewportSize.height - topInsetPx - bottomInsetPx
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
                                    state.viewportSize,
                                    state.inkBounds,
                                    topInsetPx,
                                    bottomInsetPx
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
            androidx.compose.runtime.CompositionLocalProvider(
                LocalSelectableTextHost provides selection
            ) {
                Column(
                    modifier = Modifier
                        .onSizeChanged { state.contentSize = it }
                        .padding(contentPadding)
                ) {
                    content()
                }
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
    // vc260 slice C: draggable scrollbar over the scaled content,
    // track below the header / above nav + zoom pill; dragging
    // lands through the same clamp as a pan and cancels the fling.
    // Isolated composable: reading offset/scale here must not
    // recompose the document surface on every pan frame.
    DocZoomScrollbar(
        state = state,
        topInsetPx = topInsetPx,
        bottomInsetPx = bottomInsetPx,
        onDragStart = {
            flingJob?.cancel()
            state.cancelAnimation()
        },
        modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd)
    )
    DocFindHighlightOverlay(
        selection = selection,
        segments = findSegments
    )
    DocSelectionOverlay(
        controller = selection,
        headerInsetPx = topInsetPx,
        bottomInsetPx = bottomInsetPx
    )
    }
}

@Composable
private fun DocZoomScrollbar(
    state: DocZoomState,
    topInsetPx: Float,
    bottomInsetPx: Float,
    onDragStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    FractionVerticalScrollbar(
        contentSizePx = state.contentSize.height * state.scale,
        viewportSizePx = (state.viewportSize.height - topInsetPx - bottomInsetPx)
            .coerceAtLeast(0f),
        scrollOffsetPx = docScrollOffsetPx(
            state.offset.y, state.verticalOffsetRange()
        ),
        topInsetPx = topInsetPx,
        bottomInsetPx = bottomInsetPx,
        onDragStart = onDragStart,
        onScrollOffsetChange = { state.scrollToScrollPx(it) },
        modifier = modifier
    )
}

/**
 * The zoom pill for a [DocZoomState], isolated in its own composable so
 * reading the live total scale recomposes only the pill on a pinch
 * frame — never the host page around it.
 */
@Composable
internal fun DocZoomButtons(state: DocZoomState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    TextZoomButtons(
        scale = state.totalScale,
        // vc238 item 14: animated ladder zoom anchored on the
        // selection centre (else visible centre), rounded percent,
        // tap percent resets to fit.
        onZoomIn = { state.animateZoom(scope, zoomIn = true) },
        onZoomOut = { state.animateZoom(scope, zoomIn = false) },
        modifier = modifier,
        minScale = DOC_ZOOM_TOTAL_MIN,
        maxScale = DOC_ZOOM_TOTAL_MAX,
        roundPercent = true,
        onPercentTap = { state.animateResetToFit(scope) }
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
