package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.common.SelectableTextHost
import com.drdisagree.teledrive.presentation.common.SelectableTextNode
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.preview_pdf_copy
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * vc238 item 15 — app-owned TXT/MD selection, the PDF vc227
 * single-owner pattern ported to documents.
 *
 * The host (DocZoomSurface / LargeTextPreview) owns ONE controller.
 * Rendered text nodes register through SelectableText.kt; the
 * controller holds the range as (node, offset) endpoints over the
 * document-ordered nodes, so copy joins exactly (each node's
 * separator, no injected newline, the truncated notice is not a
 * node and can never be copied). Highlight, handles, toolbar pill
 * and magnifier are drawn in SCREEN space in [DocSelectionOverlay],
 * outside the zoom transform: handle size is constant dp at 100%
 * and at 500%, tips stay glued to the character corners, the pill
 * is the app's own Copy / Select all (no framework ActionMode, so
 * no injected Read aloud / Open items and no flicker), clamped
 * below the header. A tap on empty space anywhere — short-line end,
 * between blocks, below the document, large-text background —
 * clears; a tap on text keeps; a link tap opens (LinkTapText's
 * observer is untouched); Copy clears.
 */

/** A selection endpoint: node id + character offset inside it. */
data class DocNodeOffset(val nodeId: Long, val offset: Int)

/** Pure node view for copy-join tests. */
data class SelectableNodeText(
    val id: Long,
    val text: String,
    val separatorBefore: String
)

/**
 * The exact copy text for a range over document-ordered [nodes]:
 * first/last nodes substringed, every later node's own separator
 * precedes it, nothing else is injected. Reverse ranges copy in
 * document order.
 */
fun docSelectionCopyText(
    nodes: List<SelectableNodeText>,
    anchor: DocNodeOffset,
    focus: DocNodeOffset
): String {
    val anchorIndex = nodes.indexOfFirst { it.id == anchor.nodeId }
    val focusIndex = nodes.indexOfFirst { it.id == focus.nodeId }
    if (anchorIndex < 0 || focusIndex < 0) return ""
    val (startIndex, startOffset, endIndex, endOffset) =
        if (anchorIndex < focusIndex ||
            (anchorIndex == focusIndex && anchor.offset <= focus.offset)
        ) {
            listOf(anchorIndex, anchor.offset, focusIndex, focus.offset)
        } else {
            listOf(focusIndex, focus.offset, anchorIndex, anchor.offset)
        }
    val out = StringBuilder()
    for (index in startIndex..endIndex) {
        val node = nodes[index]
        if (index > startIndex) out.append(node.separatorBefore)
        val from = if (index == startIndex) {
            startOffset.coerceIn(0, node.text.length)
        } else {
            0
        }
        val to = if (index == endIndex) {
            endOffset.coerceIn(0, node.text.length)
        } else {
            node.text.length
        }
        if (to > from) out.append(node.text.substring(from, to))
    }
    return out.toString()
}

/**
 * Whether a tap at [point] (content space) lands on text of a node
 * with [bounds] whose tapped line's text ends at [lineRightPx].
 * Empty space inside a full-width node past a short line is NOT
 * text — that tap clears (the vc237 TXT defect).
 */
fun docTapOnText(
    point: Offset,
    bounds: Rect,
    lineRightPx: Float,
    lineLeftPx: Float = 0f
): Boolean =
    point.x >= bounds.left + lineLeftPx &&
        point.x <= bounds.left + lineRightPx &&
        point.y >= bounds.top && point.y <= bounds.bottom

/**
 * The character whose box an exclusive END offset's handle tip sits
 * on: the last selected character, never the first unselected one
 * (using the end offset's own character put the tip one character
 * too far, on the wrong line when the selection ended at a wrap).
 */
fun docEndCharIndex(endOffset: Int, textLength: Int): Int =
    (endOffset - 1).coerceIn(0, maxOf(0, textLength - 1))

/** Constant handle radius in px for [density] — never zoom-scaled. */
fun docHandleRadiusPx(density: Float): Float = 11f * density

/** Screen-space handle tip: the character corner under the transform. */
fun docHandleTip(
    charBox: Rect,
    startHandle: Boolean,
    scale: Float,
    offset: Offset
): Offset = Offset(
    (if (startHandle) charBox.left else charBox.right) * scale + offset.x,
    charBox.bottom * scale + offset.y
)

/**
 * Toolbar pill position: above the selection when it clears the
 * header, below it otherwise; x centred on the selection. The pill
 * is coerced FULLY inside the viewport on both axes — above
 * [headerInsetPx] and above the navigation-bar [bottomInsetPx] —
 * on every branch (vc239 slice B: the margin arrives as
 * [marginPx], converted from dp by the caller, never a raw px
 * constant, and the below branch no longer clips at the bottom).
 */
fun docToolbarPosition(
    selectionTopLeft: Offset,
    selectionBottomRight: Offset,
    pillSize: IntSize,
    viewportSize: IntSize,
    headerInsetPx: Float,
    marginPx: Float,
    bottomInsetPx: Float = 0f
): Offset {
    val maxX = maxOf(0f, viewportSize.width - pillSize.width.toFloat())
    val maxY = maxOf(
        0f, viewportSize.height - bottomInsetPx - pillSize.height.toFloat()
    )
    val centreX = (selectionTopLeft.x + selectionBottomRight.x) / 2f
    val x = (centreX - pillSize.width / 2f).coerceIn(0f, maxX)
    val aboveY = selectionTopLeft.y - pillSize.height - marginPx
    val y = if (aboveY >= headerInsetPx) {
        aboveY
    } else {
        selectionBottomRight.y + marginPx
    }.coerceIn(minOf(headerInsetPx, maxY), maxY)
    return Offset(x, y)
}

/** Magnifier lens radius (vc239 slice B: 44dp covered the pill). */
const val DOC_MAGNIFIER_RADIUS_DP: Float = 32f

/** Magnifier lift above the finger character (vc239 slice B). */
const val DOC_MAGNIFIER_LIFT_DP: Float = 56f

/**
 * Magnifier lens centre: above the finger character by [liftPx],
 * clamped fully inside [viewportSize] and clear of the Copy pill
 * ([pillBounds]) — the lens rect never intersects the pill, so the
 * words under the finger and the pill stay readable together.
 * Without a viewport (pure geometry callers) it is the raw lift.
 */
fun docMagnifierCentre(
    charCentre: Offset,
    radiusPx: Float,
    liftPx: Float,
    viewportSize: IntSize = IntSize.Zero,
    pillBounds: Rect? = null
): Offset {
    val raw = Offset(charCentre.x, charCentre.y - liftPx)
    if (viewportSize == IntSize.Zero) return raw
    fun clamped(c: Offset): Offset = Offset(
        c.x.coerceIn(
            minOf(radiusPx, viewportSize.width / 2f),
            maxOf(radiusPx, viewportSize.width - radiusPx)
        ),
        c.y.coerceIn(
            minOf(radiusPx, viewportSize.height / 2f),
            maxOf(radiusPx, viewportSize.height - radiusPx)
        )
    )
    fun lens(c: Offset) = Rect(
        c.x - radiusPx, c.y - radiusPx, c.x + radiusPx, c.y + radiusPx
    )
    val centre = clamped(raw)
    val pill = pillBounds ?: return centre
    if (!lens(centre).overlaps(pill)) return centre
    // Shift clear of the pill: above it first (the lens already
    // lives above the finger), then below, then either side. Each
    // candidate is re-clamped and re-checked, so a shift that the
    // viewport edge pushes back onto the pill is never accepted.
    val candidates = listOf(
        Offset(centre.x, pill.top - radiusPx),
        Offset(centre.x, pill.bottom + radiusPx),
        Offset(pill.left - radiusPx, centre.y),
        Offset(pill.right + radiusPx, centre.y)
    )
    for (candidate in candidates) {
        val placed = clamped(candidate)
        if (!lens(placed).overlaps(pill)) return placed
    }
    return centre
}

/** Where a screen point lands inside the magnifier lens. */
fun docMagnifierMapPoint(
    point: Offset,
    charCentre: Offset,
    lensCentre: Offset,
    magnification: Float
): Offset = lensCentre + (point - charCentre) * magnification

/** Word range (inclusive) around [offset], for long-press selection. */
fun docWordRangeAt(text: String, offset: Int): IntRange {
    if (text.isEmpty()) return 0..-1
    val at = offset.coerceIn(0, text.length - 1)
    if (!text[at].isLetterOrDigit()) return at..at
    var start = at
    while (start > 0 && text[start - 1].isLetterOrDigit()) start--
    var end = at
    while (end < text.length - 1 && text[end + 1].isLetterOrDigit()) end++
    return start..end
}

/**
 * The selection controller one document host owns. Geometry comes
 * from the host through [contentOriginOf] / [screenPointOf] so the
 * same controller serves the transform-zoomed small document and
 * the scrolling large-text list.
 */
class DocSelectionController : SelectableTextHost {

    private val nodes = mutableMapOf<Long, SelectableTextNode>()

    /** Bumped on register/layout so the overlay redraws. */
    var version by mutableIntStateOf(0)
        private set

    var anchor by mutableStateOf<DocNodeOffset?>(null)
        private set
    var focus by mutableStateOf<DocNodeOffset?>(null)
        private set

    /** Whole-document copy override (large Select all). */
    var wholeDocumentCopy by mutableStateOf<String?>(null)
        private set

    /** While dragging: the node/offset under the finger, for the magnifier. */
    var magnifier by mutableStateOf<DocNodeOffset?>(null)
        private set
    var magnifierPoint by mutableStateOf(Offset.Zero)
        private set

    /** Host geometry: node origin in content space, or null. */
    var contentOriginOf: (SelectableTextNode) -> Offset? = { null }

    /** Host geometry: content point -> screen point. */
    var screenPointOf: (Offset) -> Offset = { it }

    /** Host geometry: content scale (1 for the large list). */
    var contentScale: () -> Float = { 1f }

    /** Whole-document text for Select all, when the host has it. */
    var wholeDocumentText: (() -> String)? = null

    /**
     * The Copy / Select-all pill's bounds in host (screen) space,
     * registered by the overlay. A press starting on the pill is
     * chrome, never document: it must not clear, re-select, pan or
     * drag a handle underneath the pill.
     */
    var pillBounds: Rect? = null

    fun isOnPill(screenPoint: Offset): Boolean =
        pillBounds?.contains(screenPoint) == true

    val isActive: Boolean get() = anchor != null && focus != null

    override fun register(node: SelectableTextNode) {
        nodes[node.id] = node
        version++
    }

    override fun unregister(node: SelectableTextNode) {
        nodes.remove(node.id)
        // A whole-document Select all survives its anchor chunk
        // scrolling out of composition: the copy text is already
        // captured and the pill falls back to a fixed spot. Any
        // other selection whose endpoint leaves composition ends.
        if (wholeDocumentCopy == null &&
            (anchor?.nodeId == node.id || focus?.nodeId == node.id)
        ) {
            clear()
        }
        version++
    }

    override fun layoutChanged(node: SelectableTextNode) {
        version++
    }

    /** Nodes in document order (top-to-bottom, then left-to-right). */
    fun orderedNodes(): List<SelectableTextNode> =
        nodes.values
            .mapNotNull { node -> contentOriginOf(node)?.let { node to it } }
            .sortedWith(compareBy({ it.second.y }, { it.second.x }))
            .map { it.first }

    private fun nodeBounds(node: SelectableTextNode): Rect? {
        val origin = contentOriginOf(node) ?: return null
        val size = node.coordinates?.size ?: return null
        return Rect(
            origin.x, origin.y,
            origin.x + size.width, origin.y + size.height
        )
    }

    private fun offsetAt(node: SelectableTextNode, contentPoint: Offset): Int? {
        val layout = node.layout ?: return null
        val origin = contentOriginOf(node) ?: return null
        return layout.getOffsetForPosition(contentPoint - origin)
            .coerceIn(0, node.text.length)
    }

    /** Strict hit: the node whose bounds contain [contentPoint]. */
    private fun nodeAt(contentPoint: Offset): SelectableTextNode? =
        orderedNodes().firstOrNull { node ->
            nodeBounds(node)?.contains(contentPoint) == true
        }

    /** Clamped hit for drags: nearest node by vertical distance. */
    private fun nearestNodeAt(contentPoint: Offset): SelectableTextNode? {
        val ordered = orderedNodes()
        if (ordered.isEmpty()) return null
        return ordered.minByOrNull { node ->
            val bounds = nodeBounds(node) ?: return@minByOrNull Float.MAX_VALUE
            when {
                contentPoint.y < bounds.top -> bounds.top - contentPoint.y
                contentPoint.y > bounds.bottom -> contentPoint.y - bounds.bottom
                else -> 0f
            }
        }
    }

    /** True when [contentPoint] is on rendered text (tap keeps selection). */
    fun isOnText(contentPoint: Offset): Boolean {
        val node = nodeAt(contentPoint) ?: return false
        val layout = node.layout ?: return false
        val origin = contentOriginOf(node) ?: return false
        val bounds = nodeBounds(node) ?: return false
        val local = contentPoint - origin
        val line = layout.getLineForVerticalPosition(local.y)
        return docTapOnText(
            contentPoint, bounds,
            layout.getLineRight(line), layout.getLineLeft(line)
        )
    }

    /**
     * Long-press: select the word under [contentPoint]. False when
     * the press is on empty space (the caller clears instead).
     */
    fun selectWordAt(contentPoint: Offset): Boolean {
        val node = nodeAt(contentPoint) ?: return false
        if (!isOnText(contentPoint)) return false
        val offset = offsetAt(node, contentPoint) ?: return false
        val layout = node.layout
        val range = if (layout != null && node.text.isNotEmpty()) {
            val boundary = layout.getWordBoundary(
                offset.coerceIn(0, node.text.length - 1)
            )
            if (boundary.length > 0) {
                boundary.start..(boundary.end - 1)
            } else {
                docWordRangeAt(node.text, offset)
            }
        } else {
            docWordRangeAt(node.text, offset)
        }
        if (range.isEmpty()) return false
        anchor = DocNodeOffset(node.id, range.first)
        focus = DocNodeOffset(node.id, range.last + 1)
        wholeDocumentCopy = null
        setMagnifier(contentPoint)
        return true
    }

    /** Drag: move the focus endpoint to [contentPoint] (clamped). */
    fun extendTo(contentPoint: Offset) {
        val node = nearestNodeAt(contentPoint) ?: return
        val offset = offsetAt(node, contentPoint) ?: return
        focus = DocNodeOffset(node.id, offset)
        wholeDocumentCopy = null
        setMagnifier(contentPoint)
    }

    /** Handle drag: move one endpoint ([startHandle] = document start). */
    fun moveHandle(startHandle: Boolean, contentPoint: Offset) {
        val ordered = orderedEndpoints() ?: return
        val node = nearestNodeAt(contentPoint) ?: return
        val offset = offsetAt(node, contentPoint) ?: return
        val moved = DocNodeOffset(node.id, offset)
        if (startHandle) {
            anchor = moved
            focus = ordered.second
        } else {
            anchor = ordered.first
            focus = moved
        }
        wholeDocumentCopy = null
        setMagnifier(contentPoint)
    }

    fun setMagnifier(contentPoint: Offset) {
        val node = nearestNodeAt(contentPoint)
        val offset = node?.let { offsetAt(it, contentPoint) }
        magnifier = if (node != null && offset != null) {
            DocNodeOffset(node.id, offset)
        } else {
            null
        }
        magnifierPoint = screenPointOf(contentPoint)
    }

    fun hideMagnifier() {
        magnifier = null
    }

    /** Endpoints in document order, or null when inactive. */
    fun orderedEndpoints(): Pair<DocNodeOffset, DocNodeOffset>? {
        val a = anchor ?: return null
        val f = focus ?: return null
        val ordered = orderedNodes()
        val ai = ordered.indexOfFirst { it.id == a.nodeId }
        val fi = ordered.indexOfFirst { it.id == f.nodeId }
        if (ai < 0 || fi < 0) return null
        return if (ai < fi || (ai == fi && a.offset <= f.offset)) {
            a to f
        } else {
            f to a
        }
    }

    /** Select all: whole document range; copy is the whole document. */
    fun selectAll() {
        val ordered = orderedNodes()
        if (ordered.isEmpty()) return
        anchor = DocNodeOffset(ordered.first().id, 0)
        focus = DocNodeOffset(ordered.last().id, ordered.last().text.length)
        wholeDocumentCopy = wholeDocumentText?.invoke()
    }

    fun copyText(): String {
        wholeDocumentCopy?.let { return it }
        val a = anchor ?: return ""
        val f = focus ?: return ""
        return docSelectionCopyText(
            orderedNodes().map {
                SelectableNodeText(it.id, it.text, it.separatorBefore)
            },
            a, f
        )
    }

    fun clear() {
        anchor = null
        focus = null
        wholeDocumentCopy = null
        magnifier = null
    }

    /** Character box (content space) at an endpoint. */
    fun charBox(endpoint: DocNodeOffset): Rect? =
        charBoxAt(endpoint, endpoint.offset)

    /** Box of the last selected character before an exclusive end. */
    fun endCharBox(endpoint: DocNodeOffset): Rect? {
        val node = nodes[endpoint.nodeId] ?: return null
        return charBoxAt(
            endpoint, docEndCharIndex(endpoint.offset, node.text.length)
        )
    }

    private fun charBoxAt(endpoint: DocNodeOffset, charIndex: Int): Rect? {
        val node = nodes[endpoint.nodeId] ?: return null
        val layout = node.layout ?: return null
        val origin = contentOriginOf(node) ?: return null
        if (node.text.isEmpty()) return Rect(origin, origin)
        val at = charIndex.coerceIn(0, node.text.length - 1)
        val box = layout.getBoundingBox(at)
        return Rect(
            origin.x + box.left, origin.y + box.top,
            origin.x + box.right, origin.y + box.bottom
        )
    }

    /** Screen-space handle tips (start, end), or null when inactive. */
    fun handleTips(): Pair<Offset, Offset>? {
        if (wholeDocumentCopy != null) return null
        val (start, end) = orderedEndpoints() ?: return null
        val startBox = charBox(start) ?: return null
        val endBox = endCharBox(end) ?: return null
        val scale = contentScale()
        // charBox is content space; screenPointOf maps its corner.
        val startTip = screenPointOf(Offset(startBox.left, startBox.bottom))
        val endTip = screenPointOf(Offset(endBox.right, endBox.bottom))
        @Suppress("UNUSED_VARIABLE") val unused = scale
        return startTip to endTip
    }

    /** Selection centre in screen space, for button-zoom anchoring. */
    fun selectionCentreScreen(): Offset? {
        val (start, end) = orderedEndpoints() ?: return null
        val startBox = charBox(start) ?: return null
        val endBox = endCharBox(end) ?: return null
        val centre = Offset(
            (startBox.left + endBox.right) / 2f,
            (startBox.top + endBox.bottom) / 2f
        )
        return screenPointOf(centre)
    }

    /** Selection bounds in screen space, for the toolbar pill. */
    fun selectionScreenBounds(): Rect? {
        val (start, end) = orderedEndpoints() ?: return null
        val startBox = charBox(start) ?: return null
        val endBox = endCharBox(end) ?: return null
        val topLeft = screenPointOf(Offset(startBox.left, startBox.top))
        val bottomRight = screenPointOf(Offset(endBox.right, endBox.bottom))
        return Rect(topLeft, bottomRight)
    }

    /** Highlight paths in screen space, one per selected node. */
    fun highlightPaths(): List<Path> {
        val (start, end) = orderedEndpoints() ?: return emptyList()
        val ordered = orderedNodes()
        val startIndex = ordered.indexOfFirst { it.id == start.nodeId }
        val endIndex = ordered.indexOfFirst { it.id == end.nodeId }
        if (startIndex < 0 || endIndex < 0) return emptyList()
        val scale = contentScale()
        val paths = mutableListOf<Path>()
        for (index in startIndex..endIndex) {
            val node = ordered[index]
            val layout = node.layout ?: continue
            val origin = contentOriginOf(node) ?: continue
            val from = if (index == startIndex) start.offset else 0
            val to = if (index == endIndex) end.offset else node.text.length
            if (to <= from) continue
            val path = layout.getPathForRange(
                from.coerceIn(0, node.text.length),
                to.coerceIn(0, node.text.length)
            )
            val screenOrigin = screenPointOf(origin)
            path.transform(
                Matrix().apply {
                    translate(screenOrigin.x, screenOrigin.y)
                    scale(scale, scale, 1f)
                }
            )
            paths += path
        }
        return paths
    }

    /**
     * Union of every rendered line's ink rect in content space
     * (vc239 slice B), or null before any node lays out. The zoom
     * clamp uses it to keep short-line ink on screen; line rects
     * (not node bounds) are what make a one-word line in a
     * full-width node read as short.
     */
    fun inkBounds(): Rect? {
        var union: Rect? = null
        for (node in orderedNodes()) {
            val layout = node.layout ?: continue
            val origin = contentOriginOf(node) ?: continue
            for (line in 0 until layout.lineCount) {
                val left = layout.getLineLeft(line)
                val right = layout.getLineRight(line)
                if (right <= left) continue
                val rect = Rect(
                    origin.x + left,
                    origin.y + layout.getLineTop(line),
                    origin.x + right,
                    origin.y + layout.getLineBottom(line)
                )
                union = union?.let {
                    Rect(
                        minOf(it.left, rect.left), minOf(it.top, rect.top),
                        maxOf(it.right, rect.right), maxOf(it.bottom, rect.bottom)
                    )
                } ?: rect
            }
        }
        return union
    }

    /** Magnifier draw data: node layout + screen origin + char centre. */
    fun magnifierData(): Triple<SelectableTextNode, Offset, Offset>? {
        val at = magnifier ?: return null
        val node = nodes[at.nodeId] ?: return null
        val origin = contentOriginOf(node) ?: return null
        val box = charBox(at) ?: return null
        val charCentre = screenPointOf(
            Offset((box.left + box.right) / 2f, (box.top + box.bottom) / 2f)
        )
        return Triple(node, screenPointOf(origin), charCentre)
    }
}

/**
 * The screen-space selection overlay: highlight, constant-size
 * handles with glued tips, magnifier, and the app's own stable
 * Copy / Select all pill clamped below [headerInsetPx]. It never
 * intercepts touches except on the pill itself; the host's gesture
 * owner drives selection, so pinch/pan/scroll arbitration stays in
 * one place. The pill registers its bounds on the controller so a
 * press on it is chrome, never document.
 */
@Composable
fun DocSelectionOverlay(
    controller: DocSelectionController,
    headerInsetPx: Float,
    modifier: Modifier = Modifier,
    bottomInsetPx: Float = 0f
) {
    // Read version so register/layout changes redraw the overlay.
    @Suppress("UNUSED_VARIABLE") val version = controller.version
    if (!controller.isActive) {
        controller.pillBounds = null
        return
    }
    val density = LocalDensity.current
    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val handleColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val clipboard = LocalClipboardManager.current

    DisposableEffect(controller) {
        onDispose { controller.pillBounds = null }
    }
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (path in controller.highlightPaths()) {
                drawPath(path, highlightColor)
            }
            val radius = docHandleRadiusPx(density.density)
            controller.handleTips()?.let { (startTip, endTip) ->
                for (tip in listOf(startTip, endTip)) {
                    // Stem from the glued tip down to the constant-size
                    // handle circle: same dp at every zoom.
                    drawLine(
                        color = handleColor,
                        start = tip,
                        end = Offset(tip.x, tip.y + radius),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(
                        color = handleColor,
                        radius = radius,
                        center = Offset(tip.x, tip.y + radius * 2f)
                    )
                }
            }
            // Magnifier: a lens above the finger showing the text
            // around the finger's character, centred on that
            // character at ANY zoom. The layout is drawn at its
            // screen origin scaled by the content scale first (that
            // is where the glyphs actually are on screen), then
            // magnified around the character centre into the lens;
            // without the content-scale step the lens showed the
            // wrong text as soon as the document was zoomed.
            controller.magnifierData()?.let { (node, screenOrigin, charCentre) ->
                val layout = node.layout ?: return@let
                // vc239 slice B: 32dp radius / 56dp lift, clamped
                // inside the viewport and clear of the Copy pill
                // (pillBounds is registered in the pill's layout
                // phase, before this draw).
                val lensRadius = DOC_MAGNIFIER_RADIUS_DP.dp.toPx()
                val lensCentre = docMagnifierCentre(
                    charCentre = charCentre,
                    radiusPx = lensRadius,
                    liftPx = DOC_MAGNIFIER_LIFT_DP.dp.toPx(),
                    viewportSize = IntSize(
                        size.width.roundToInt(), size.height.roundToInt()
                    ),
                    pillBounds = controller.pillBounds
                )
                val lensPath = Path().apply {
                    addOval(
                        Rect(
                            lensCentre.x - lensRadius, lensCentre.y - lensRadius,
                            lensCentre.x + lensRadius, lensCentre.y + lensRadius
                        )
                    )
                }
                drawPath(lensPath, surfaceColor)
                clipPath(lensPath) {
                    withTransform({
                        translate(lensCentre.x, lensCentre.y)
                        scale(1.6f, 1.6f, pivot = Offset.Zero)
                        translate(-charCentre.x, -charCentre.y)
                        val contentScale = controller.contentScale()
                        scale(contentScale, contentScale, pivot = screenOrigin)
                    }) {
                        drawText(
                            textLayoutResult = layout,
                            color = onSurfaceColor,
                            topLeft = screenOrigin
                        )
                    }
                }
                drawPath(lensPath, handleColor, style = Stroke(width = 2.dp.toPx()))
            }
        }

        // Pill bounds: the selection's, or — for a whole-document
        // Select all whose anchor chunk scrolled away — a fixed
        // anchor one margin above the navigation inset, so Copy
        // stays reachable and fully inside the viewport.
        // vc239 slice B: the pill is MEASURED in its own layout
        // pass before it is placed or drawn (no 176x44dp fallback
        // size shifting on the second frame, the 'CopyCopy' jump),
        // and its registered bounds are the placed bounds.
        val selectionBounds = controller.selectionScreenBounds()
        if (selectionBounds != null || controller.wholeDocumentCopy != null) {
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = surfaceColor,
                        tonalElevation = 4.dp
                    ) {
                        Row {
                            Text(
                                text = stringResource(Res.string.preview_pdf_copy),
                                style = MaterialTheme.typography.labelLarge,
                                color = onSurfaceColor,
                                modifier = Modifier
                                    .clickable {
                                        clipboard.setText(
                                            AnnotatedString(controller.copyText())
                                        )
                                        controller.clear()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                            Text(
                                text = stringResource(Res.string.common_select_all),
                                style = MaterialTheme.typography.labelLarge,
                                color = onSurfaceColor,
                                modifier = Modifier
                                    .clickable { controller.selectAll() }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            ) { measurables, constraints ->
                val placeable = measurables.first().measure(
                    Constraints(
                        maxWidth = constraints.maxWidth,
                        maxHeight = constraints.maxHeight
                    )
                )
                val marginPx = 12.dp.toPx()
                val bounds = selectionBounds ?: run {
                    val cx = constraints.maxWidth / 2f
                    val cy = constraints.maxHeight - bottomInsetPx - marginPx
                    Rect(cx, cy, cx, cy)
                }
                val position = docToolbarPosition(
                    selectionTopLeft = bounds.topLeft,
                    selectionBottomRight = bounds.bottomRight,
                    pillSize = IntSize(placeable.width, placeable.height),
                    viewportSize = IntSize(
                        constraints.maxWidth, constraints.maxHeight
                    ),
                    headerInsetPx = headerInsetPx,
                    marginPx = marginPx,
                    bottomInsetPx = bottomInsetPx
                )
                controller.pillBounds = Rect(
                    position.x, position.y,
                    position.x + placeable.width,
                    position.y + placeable.height
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(
                        position.x.roundToInt(), position.y.roundToInt()
                    )
                }
            }
        } else {
            controller.pillBounds = null
        }
    }
}

/**
 * Tap-empty-clears, observed in the FINAL pointer pass: by then a
 * tap claimed by chrome (the selection pill, zoom buttons, header
 * actions — anything clickable above the document) is consumed and
 * never clears, while an unclaimed tap on empty space clears and a
 * tap on text (links included) keeps. The hosts' Initial-pass
 * gesture owners cannot make that distinction: at Initial time the
 * click has not consumed anything yet, so a zoom-button tap over
 * empty space used to clear the selection it was about to anchor on.
 * [screenToContent] maps the tap into the controller's space.
 */
fun Modifier.docSelectionTapClear(
    controller: DocSelectionController,
    screenToContent: (Offset) -> Offset
): Modifier = pointerInput(controller) {
    awaitPointerEventScope {
        while (true) {
            val downEvent = awaitPointerEvent(PointerEventPass.Final)
            val down = downEvent.changes.firstOrNull { it.changedToDown() }
                ?: continue
            val downPosition = down.position
            val downTime = down.uptimeMillis
            var claimed = down.isConsumed
            var multiTouch = false
            var movedBeyondSlop = false
            var upTime: Long? = null
            while (upTime == null) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                for (change in event.changes) {
                    if (change.id != down.id) {
                        if (change.changedToDown()) multiTouch = true
                        continue
                    }
                    if (change.isConsumed) claimed = true
                    if ((change.position - downPosition).getDistance() >
                        viewConfiguration.touchSlop
                    ) {
                        movedBeyondSlop = true
                    }
                    if (change.changedToUp()) upTime = change.uptimeMillis
                }
            }
            val releasedAt = upTime ?: continue
            if (claimed || multiTouch || movedBeyondSlop) continue
            if (releasedAt - downTime >=
                viewConfiguration.longPressTimeoutMillis
            ) {
                continue
            }
            if (!controller.isActive) continue
            if (controller.isOnPill(downPosition)) continue
            val onHandle = controller.handleTips()?.let { (startTip, endTip) ->
                docHandleHit(downPosition, startTip, density) ||
                    docHandleHit(downPosition, endTip, density)
            } == true
            if (onHandle) continue
            if (!controller.isOnText(screenToContent(downPosition))) {
                controller.clear()
            }
        }
    }
}

/** True when [screenPoint] is within the handle touch target of [tip]. */
fun docHandleHit(screenPoint: Offset, tip: Offset, density: Float): Boolean {
    val target = 28f * density
    return abs(screenPoint.x - tip.x) <= target &&
        screenPoint.y >= tip.y - target &&
        screenPoint.y <= tip.y + docHandleRadiusPx(density) * 3f + target
}
