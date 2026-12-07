package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.drdisagree.teledrive.domain.model.PdfEngine
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage as PdfiumPage
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * vc213 — the viewer's engine abstraction (Slice C). The viewer
 * (PdfPreview.kt) never touches a concrete renderer any more: it
 * opens a [PdfDocSession] for the persisted [PdfEngine] choice and
 * renders through [PdfPageOps], so the budget/ledger/matrix math in
 * renderBasePage/renderTileForTarget stays single-sourced and the
 * BUILT-IN path (framework PdfRenderer) is behaviour-identical to
 * vc211 — it is the fallback, and its session keeps the vc206/vc208
 * drained-teardown protocol exactly.
 *
 * Threading: BOTH engines serialize through the viewer's one
 * renderMutex (every call site already holds it). PDFium's wrapper
 * additionally serializes on its own process-global lock — the two
 * locks nest in the same order everywhere (viewer mutex outside,
 * wrapper lock inside a single call), so no new lock ordering exists.
 *
 * Cancellation: NEITHER engine can abort a render mid-flight (the
 * PDFium wrapper exposes no progressive/cancel API — the native
 * FPDF_RenderPageBitmap_Start symbols exist in libpdfium.so but have
 * no JNI binding in 2.0.3). The shipped mechanism is the viewer's
 * existing one, unchanged: renders run in small bounded units
 * (one base page / one <=1024 px tile) and carry generation tokens —
 * a stale render may finish but NEVER publishes, and queued stale
 * work is dropped by the orchestrator's token checks between tiles
 * before it starts. Do not describe this as mid-flight cancellation.
 */

/** One opened page of either engine, valid only inside [PdfDocSession.withPage]. */
internal interface PdfPageOps {
    /** Page width/height in points (the space the viewer's math uses). */
    val width: Int
    val height: Int

    /** Render the whole page into [bitmap] (already sized + erased by the caller). */
    fun renderFull(bitmap: Bitmap)

    /**
     * Render one tile of the target rendering into [bitmap]. The
     * caller computes BOTH parameter sets from the same scale/offset
     * math: the built-in engine consumes [clip]+[matrix] (the exact
     * vc211 PdfRenderer call); the PDFium engine consumes
     * [startX]/[startY]/[drawSizeX]/[drawSizeY] (its offset form —
     * see PdfiumPageOps for why that form, not the matrix form).
     */
    fun renderTile(
        bitmap: Bitmap,
        clip: Rect,
        matrix: Matrix,
        startX: Int,
        startY: Int,
        drawSizeX: Int,
        drawSizeY: Int
    )

    /** The page's links, in page-fraction space (see [PdfLink]). */
    fun links(): List<PdfLink>

    /** The page's text segments for the selection overlay, in
     * page-fraction space, reading order (see PdfPageText.kt). */
    fun textSegments(): List<PdfTextSegment>

    /**
     * vc221: the page's text as per-CHARACTER cells for the
     * geometry-true selection layer (see PdfSelectionModel.kt).
     * PDFium reads FPDFText's own char boxes — the printed glyph
     * positions. The Built-in path (API 35+; empty below it, like
     * [textSegments]) subdivides its chunk bounds uniformly. A
     * failed extraction yields empty — selection simply has
     * nothing to show — and is logged like the other feeds.
     */
    fun textCells(): List<PdfCharCell>
}

/**
 * One opened document. Lifetime protocol (both impls): [closed]
 * flips FIRST in [closeDrained]; every render path checks it inside
 * the render mutex before touching the engine; the engine and the
 * ParcelFileDescriptor close only after the mutex drains; the
 * caller's cache clears run in [closeDrained]'s onDrained, after the
 * close — the vc206/vc208 teardown, preserved verbatim in shape.
 */
internal interface PdfDocSession {
    val pageCount: Int
    val closed: Boolean

    /**
     * vc219: the engine this session ACTUALLY renders through.
     * The viewer's engine pill shows the persisted PREFERENCE; this
     * is the session-side truth the render paths, the base-page
     * cache key and the viewer log all read, so a label can never
     * claim an engine the open document is not using.
     */
    val engine: PdfEngine

    /** Open page [index], run [block] with its ops, close the page. */
    fun <T> withPage(index: Int, block: (PdfPageOps) -> T): T

    fun closeDrained(onDrained: () -> Unit)
}

/** Open [path] with the chosen [engine]. Throws on any open failure —
 * the caller (PdfPreview's open effect) maps that to its error state.
 * vc219: the open is LOGGED with its outcome (PdfViewerLog) — before
 * this the viewer logged nothing at all, so a field report could
 * never prove which engine a session really opened through. */
internal fun openPdfSession(
    path: String,
    engine: PdfEngine,
    renderMutex: Mutex
): PdfDocSession {
    val descriptor = ParcelFileDescriptor.open(
        File(path),
        ParcelFileDescriptor.MODE_READ_ONLY
    )
    return try {
        val session = when (engine) {
            PdfEngine.BUILTIN -> PdfRendererSession(
                PdfRenderer(descriptor), descriptor, renderMutex
            )
            PdfEngine.PDFIUM -> PdfiumSession(
                PdfiumCore().newDocument(descriptor), descriptor, renderMutex
            )
        }
        PdfViewerLog.sessionOpened(engine, session.pageCount)
        session
    } catch (t: Throwable) {
        runCatching { descriptor.close() }
        PdfViewerLog.sessionOpenFailed(engine, t)
        throw t
    }
}

// ---------------------------------------------------------------------
// Built-in engine: framework PdfRenderer (the vc211 path, unchanged).
// ---------------------------------------------------------------------

private class BuiltinPageOps(private val page: PdfRenderer.Page) : PdfPageOps {
    override val width: Int get() = page.width
    override val height: Int get() = page.height

    override fun renderFull(bitmap: Bitmap) {
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    override fun renderTile(
        bitmap: Bitmap,
        clip: Rect,
        matrix: Matrix,
        startX: Int,
        startY: Int,
        drawSizeX: Int,
        drawSizeY: Int
    ) {
        page.render(bitmap, clip, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    override fun links(): List<PdfLink> = linksOf(page)

    override fun textSegments(): List<PdfTextSegment> = textSegmentsOf(page)

    // vc221: the platform exposes no char boxes — subdivide the
    // same chunks textSegments() returns (already page fractions),
    // so the selection layer's hit-test, highlight and handles all
    // read one self-consistent geometry (see pdfCellsFromChunks).
    override fun textCells(): List<PdfCharCell> =
        pdfCellsFromChunks(textSegmentsOf(page))
}

/**
 * vc206 — the owner of one opened PdfRenderer and its lifetime.
 *
 * The vc205 teardown closed the renderer synchronously in
 * DisposableEffect.onDispose while Dispatchers.IO renders could
 * still be inside `page.render` on the render mutex (a settle
 * render is exactly what is in flight when a zoomed reader switches
 * files) — a use-after-close in native pdfium, and the PDF->TXT
 * switch crash. This session makes teardown a protocol instead:
 *
 *  1. [closeDrained] flips [closed] FIRST. Every render path checks
 *     [closed] INSIDE the render mutex before touching the
 *     renderer, so no new render can start once closing begins.
 *  2. The actual `renderer.close()` runs on the session's own scope
 *     (never the composition's, which is already being disposed)
 *     and only after acquiring the render mutex — an in-flight
 *     render always completes against a live renderer.
 *  3. [onDrained] (the cache clears) runs after the close, so no
 *     completed render can publish into a cleared cache: publish
 *     paths check [closed] in their NonCancellable step and recycle
 *     instead.
 *
 * vc213: the class now sits behind [PdfDocSession]; the protocol
 * above is untouched.
 */
internal class PdfRendererSession(
    val renderer: PdfRenderer,
    private val descriptor: ParcelFileDescriptor,
    private val renderMutex: Mutex
) : PdfDocSession {
    override val engine: PdfEngine = PdfEngine.BUILTIN
    @Volatile
    override var closed: Boolean = false
        private set

    override val pageCount: Int get() = renderer.pageCount

    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun <T> withPage(index: Int, block: (PdfPageOps) -> T): T =
        renderer.openPage(index).use { page -> block(BuiltinPageOps(page)) }

    override fun closeDrained(onDrained: () -> Unit) {
        if (closed) return
        closed = true
        closeScope.launch {
            renderMutex.withLock {
                runCatching { renderer.close() }
                // vc208: PdfRenderer.close() does not own the
                // ParcelFileDescriptor it was opened from; close it
                // here, after the renderer, inside the same drained
                // step (previously it leaked on every PDF open).
                runCatching { descriptor.close() }
            }
            onDrained()
        }
    }
}

// ---------------------------------------------------------------------
// PDFium engine: io.legere:pdfiumandroid 2.0.3 (Apache-2.0 wrapper).
// ---------------------------------------------------------------------

private class PdfiumPageOps(private val page: PdfiumPage) : PdfPageOps {
    override val width: Int get() = page.getPageWidthPoint()
    override val height: Int get() = page.getPageHeightPoint()

    override fun renderFull(bitmap: Bitmap) {
        // Offset form at (0,0) with the draw size = the bitmap: the
        // whole page rendered into the bitmap, PDFium handling the
        // PDF (bottom-left) -> bitmap (top-left) y-flip internally,
        // exactly as the framework renderer does.
        page.renderPageBitmap(
            bitmap,
            startX = 0,
            startY = 0,
            drawSizeX = bitmap.width,
            drawSizeY = bitmap.height,
            renderAnnot = false,
            canvasColor = Color.WHITE,
            pageBackgroundColor = Color.WHITE
        )
    }

    override fun renderTile(
        bitmap: Bitmap,
        clip: Rect,
        matrix: Matrix,
        startX: Int,
        startY: Int,
        drawSizeX: Int,
        drawSizeY: Int
    ) {
        // The OFFSET form, deliberately NOT the wrapper's
        // matrix/clipRect form: that form forwards the Android
        // Matrix values raw into FPDF_RenderPageBitmapWithMatrix,
        // whose FS_MATRIX lives in PDF page space (bottom-left
        // origin, y up) — the viewer's matrix is built for
        // PdfRenderer's y-down device space, so feeding it across
        // would need a y-flip composed in, with the clip rect's
        // space equally ambiguous from the sources. The offset form
        // takes no matrix at all: the page is rendered at
        // drawSizeX x drawSizeY (the caller's full target rendering
        // of the requested area) and placed at (startX, startY) —
        // negative offsets window into it, the classic barteksc
        // tile mechanism — and PDFium performs the y-flip itself,
        // identically to renderFull. Same mapping, no flip trap.
        page.renderPageBitmap(
            bitmap,
            startX = startX,
            startY = startY,
            drawSizeX = drawSizeX,
            drawSizeY = drawSizeY,
            renderAnnot = false,
            canvasColor = Color.WHITE,
            pageBackgroundColor = Color.WHITE
        )
    }

    override fun links(): List<PdfLink> {
        val pageWidth = width.toFloat()
        val pageHeight = height.toFloat()
        if (pageWidth <= 0f || pageHeight <= 0f) return emptyList()
        // vc219: a failed extraction still yields no links (the
        // render must not fail over it), but the failure is LOGGED
        // instead of swallowed — "no links" and "extraction died"
        // are different field facts.
        return try {
            page.getPageLinks().mapNotNull { link ->
                // Link bounds arrive in page space (points,
                // bottom-left origin), same space as FPDFText
                // rects: normalize bottom/top by min/max (the
                // wrapper's RectF field order for native rects is
                // positional, not semantic) and convert through
                // the one pure converter.
                val bounds = link.bounds
                val segment = pdfiumRectToSegment(
                    text = "x",
                    left = bounds.left,
                    bottom = minOf(bounds.top, bounds.bottom),
                    right = bounds.right,
                    top = maxOf(bounds.top, bounds.bottom),
                    pageWidth = pageWidth,
                    pageHeight = pageHeight
                ) ?: return@mapNotNull null
                PdfLink(
                    left = segment.left,
                    top = segment.top,
                    right = segment.right,
                    bottom = segment.bottom,
                    uri = link.uri,
                    targetPage = link.destPageIdx
                )
            }
        } catch (t: Throwable) {
            PdfViewerLog.linksExtractionFailed(PdfEngine.PDFIUM, t)
            emptyList()
        }
    }

    override fun textSegments(): List<PdfTextSegment> {
        val pageWidth = width.toFloat()
        val pageHeight = height.toFloat()
        if (pageWidth <= 0f || pageHeight <= 0f) return emptyList()
        // vc219: same rule as links() — a dead extraction returns
        // empty (selection simply has nothing to show) but is
        // LOGGED, so "this page has no text layer" and "FPDFText
        // threw on this device" stop looking identical in the field.
        return try {
            page.openTextPage().use { textPage ->
                val charCount = textPage.textPageCountChars()
                if (charCount <= 0) return@use emptyList()
                val rectCount = textPage.textPageCountRects(0, charCount)
                if (rectCount <= 0) return@use emptyList()
                val raw = ArrayList<PdfTextSegment>(rectCount)
                for (rectIndex in 0 until rectCount) {
                    val rect: RectF = textPage.textPageGetRect(rectIndex) ?: continue
                    // Bounded text round-trips through the SAME
                    // wrapper rect the rect came from (the native
                    // call takes the rect in page space).
                    val text = textPage.textPageGetBoundedText(rect, charCount)
                        ?.trim { it <= ' ' }
                        ?.takeIf { it.isNotBlank() }
                        ?: continue
                    pdfiumRectToSegment(
                        text = text,
                        left = rect.left,
                        bottom = minOf(rect.top, rect.bottom),
                        right = rect.right,
                        top = maxOf(rect.top, rect.bottom),
                        pageWidth = pageWidth,
                        pageHeight = pageHeight
                    )?.let { raw += it }
                }
                pdfGroupSegmentsIntoLines(raw)
            }
        } catch (t: Throwable) {
            PdfViewerLog.textExtractionFailed(PdfEngine.PDFIUM, t)
            emptyList()
        }
    }

    // vc221: per-char cells from FPDFText's own char boxes — the
    // printed glyph positions the geometry-true selection layer
    // hit-tests against (report 140). Same failure contract as
    // textSegments(): empty + logged, never a render failure.
    override fun textCells(): List<PdfCharCell> {
        val pageWidth = width.toFloat()
        val pageHeight = height.toFloat()
        if (pageWidth <= 0f || pageHeight <= 0f) return emptyList()
        return try {
            page.openTextPage().use { textPage ->
                val charCount = textPage.textPageCountChars()
                if (charCount <= 0) return@use emptyList()
                val cells = ArrayList<PdfCharCell>(charCount)
                for (index in 0 until charCount) {
                    val box: RectF = textPage.textPageGetCharBox(index) ?: continue
                    pdfiumCharBoxToCell(
                        char = textPage.textPageGetUnicode(index),
                        left = box.left,
                        bottom = minOf(box.top, box.bottom),
                        right = box.right,
                        top = maxOf(box.top, box.bottom),
                        pageWidth = pageWidth,
                        pageHeight = pageHeight
                    )?.let { cells += it }
                }
                cells
            }
        } catch (t: Throwable) {
            PdfViewerLog.textExtractionFailed(PdfEngine.PDFIUM, t)
            emptyList()
        }
    }
}

/**
 * The PDFium session: owns the [PdfDocument] and the descriptor.
 * The PdfiumCore is created at session open (in [openPdfSession]),
 * never at app start; it is a stateless factory over the wrapper's
 * global lock and has no close of its own — closing the document
 * releases the native document. Teardown mirrors the built-in
 * session's drained protocol: [closed] first, then document close,
 * then the descriptor, inside the drained mutex step.
 */
private class PdfiumSession(
    private val document: PdfDocument,
    private val descriptor: ParcelFileDescriptor,
    private val renderMutex: Mutex
) : PdfDocSession {
    override val engine: PdfEngine = PdfEngine.PDFIUM
    @Volatile
    override var closed: Boolean = false
        private set

    override val pageCount: Int get() = document.getPageCount()

    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun <T> withPage(index: Int, block: (PdfPageOps) -> T): T {
        val page = document.openPage(index)
            ?: throw IllegalStateException("PDFium openPage($index) returned null")
        return page.use { block(PdfiumPageOps(it)) }
    }

    override fun closeDrained(onDrained: () -> Unit) {
        if (closed) return
        closed = true
        closeScope.launch {
            renderMutex.withLock {
                runCatching { document.close() }
                runCatching { descriptor.close() }
            }
            onDrained()
        }
    }
}
