package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.swipeToDismissHorizontal
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_page_number
import com.drdisagree.teledrive.resources.preview_pdf_open_failed
import com.drdisagree.teledrive.resources.preview_pdf_no_text_builtin_engine
import com.drdisagree.teledrive.resources.preview_pdf_no_text_on_page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Rendering is serialized because PdfRenderer is not thread-safe.
 * vc188 Note 11: rendered pages are additionally kept in a bounded LRU
 * (see [BoundedLruCache]: at most PDF_PAGE_CACHE_MAX_PAGES pages /
 * PDF_PAGE_CACHE_MAX_BYTES bytes, evicted bitmaps recycled) so scrolling
 * back to a recent page is a cache hit instead of a re-render through the
 * mutex — the old "bitmaps are kept only while visible" posture made
 * every direction change re-pay the full cold-render cost.
 *
 * vc189 Note 11: zoom used to be a graphicsLayer upscale of that one
 * 1080-px render, so a zoomed page could never settle sharp. The motion
 * path is unchanged (same base renders, same transform-only layer
 * writes — the praised vc188 speed is a protected pass), but when the
 * view settles (scale/offset/scroll quiet for PDF_SETTLE_DELAY_MS) the
 * visible pages re-render at the settled zoom bucket into a separate
 * hi-res cache (PdfHiRes.kt) and swap over the base bitmap in one
 * recomposition; the base bitmap is never blanked while waiting. Above
 * the full-page pixel cap the visible region is rendered at native
 * resolution instead, so on-screen pixels are always full quality.
 *
 * vc191 Note 9 (S9, diagnosis D-pdf.md): at deep zoom those settled
 * renders were single bitmaps of up to ~92 MB, stale renders ran to
 * completion behind the mutex, and cache eviction recycled bitmaps
 * still on screen — ghost layers, lag, then an OOM crash on the itel
 * S23. The settled render is now TILED (PdfTiles.kt): same target
 * area, same pixels-per-point as vc189, but no bitmap over 2048 px
 * per side; the full-page threshold is 12 MP; a queued render whose
 * bucket/region a newer settle superseded is skipped inside the
 * mutex before allocating; and eviction skips the entries pages are
 * currently displaying, so a displayed bitmap is never recycled.
 *
 * vc201 (PDF zoom lag): the motion path is the vc188 one — transform-
 * only layer writes over the base render, renders only at settle —
 * but vc200's per-event deadband + clamp taxed it (see pdfEventZoom)
 * and the settle detector could declare a settle mid-gesture. vc201
 * spends raw per-event ratios, applies steps through a one-event
 * holdback (PdfStepHoldback) so release still cannot move the view,
 * and gates settle publication on no gesture being in flight.
 *
 * vc202 (report 79 notes 4 + 11 — Drive is the target): vc201 fixed
 * the event math and his phone still failed the feel, so the
 * ARCHITECTURE changed, not the constants. The old stack scaled the
 * whole LazyColumn as one centre-origin graphicsLayer: every page
 * shared one transform, the offset clamp was a viewport-only bound
 * that knew nothing about the document, the column's own scroll
 * position was a second, hidden offset under the layer, and a
 * mid-gesture settle swap replaced tiles under a moving layer
 * (the ghost/double image in his comparison recording). Drive's
 * viewer (study: TileBoard/ZoomView in the Drive APK, plus the
 * AndroidX PdfView it also embeds) is a single zoomable viewport
 * over the document: one scale + one content-space offset, pages
 * composited per page under that transform, tiles refined per
 * zoom level after the gesture ends. This viewer is now the same
 * shape: [pdfContentLayout] gives every page a content-space rect,
 * [pdfViewportStep] moves ONE scale/offset pair in content
 * coordinates with the centroid as the fixed point, and
 * [pdfClampViewportOffset] clamps that offset against the CONTENT
 * bounds — the document can never be panned or flung off-screen,
 * because there is no second scroll offset left to lose it in.
 * Only pages intersecting the viewport are composed (manual
 * virtualisation from the dimensions pre-pass), each drawn with
 * its own draw-phase graphicsLayer, so a pinch frame is still a
 * pure transform of existing bitmaps — no re-layout, no re-render
 * in motion — and the settled hi-res tile swap (unchanged vc191
 * pipeline) still lands only in gesture-free quiet.
 *
 * vc205 (report 84 note 3 — vc203 PDFs open but the app force-closes
 * while scrolling / staying in a real scanned book): the vc203
 * composition-deadlock fix above is untouched, but the memory
 * arithmetic was never actually bounded. The two caches' byte
 * budgets (48 + 64 MB) do not bind pinned (displayed) entries —
 * two displayed A4 hi-res entries at bucket 2.5 are 82.5 MB in a
 * "64 MB" cache — and the in-flight tile set (up to 48 MB) lived
 * in no budget at all: ~240 MB worst case on the itel S23. Now
 * every bitmap is reserved against ONE global budget
 * (PdfBitmapBudget, 96 MB) before allocation, inside the render
 * mutex; renders that do not fit degrade in resolution/width
 * instead of exceeding the ceiling, and replaced cache entries
 * report through onEvict so no bitmap (or reservation) leaks.
 *
 * vc206 (report 87 note 5 — vc205 STILL crashed mid-reading, zoomed
 * into a 38.6 MB / 58-page scanned book, and again on PDF->TXT
 * switching): the vc205 ledger counted honestly but the render
 * model it fed was the flaw — settled renders were FULL-PAGE (or
 * half-page-quantized region) bitmaps whose size grows with page
 * area x zoom^2, re-rendered on every reading pause, double-residing
 * beside the pinned set they replaced, with PdfRenderer's native
 * scratch and the hardware renderer's GPU texture copies in NO
 * ledger at all (see PdfViewportTiles.kt for the full mechanism).
 * The surface is now rebuilt on the image viewer's disciplines
 * (Telephoto subsampling, the viewer Pranto cited as stable for
 * huge images): a settled render covers ONLY the visible region of
 * a page (plus a pan margin), rendered at the zoom's native
 * pixels-per-point in <=1024 px tiles, hard-capped per page
 * (PDF_TILE_PIXELS_PER_PAGE) and in total (PdfTileSetLedger) with
 * NO pin exception — the displayed sets fit by construction, so
 * the ceiling never has to yield. Tile sets are owned centrally by
 * the viewer (single writer: publish and recycle happen in the
 * same main-thread step, so the vc205-era pin-registration race —
 * a DisposableEffect pin landing a recomposition AFTER an IO-thread
 * eviction had already recycled the bitmap — has no window left).
 * And the renderer is owned by a PdfRendererSession: leaving the
 * file marks the session closed (new renders refuse inside the
 * mutex) and closes the PdfRenderer only after the render mutex
 * drains, so file switching can no longer close the renderer — or
 * clear the caches — under an in-flight render. The vc202 viewport
 * model (one scale/offset, centroid anchor, content-bounds clamp),
 * the vc203 composition fix and the settle-only render timing are
 * unchanged.
 *
 * vc207 (his vc206 field verdict — PDF no longer crashes, but text
 * is blurry even at normal zoom and rendering flickers / won't stay
 * stable): two surgical changes, nothing else. (1) The settle
 * bucket floor is now 1.0x (pdfZoomBucketTenths): vc206 published
 * bucket 0 at every scale <= 1.05, so at normal zoom the tile
 * pipeline above never ran and the page stayed on the fixed-width
 * base render forever. A 1x settle now renders the visible region
 * at exactly the displayed pixels-per-point, like every other
 * zoom. (2) Ledger admission may no longer drop a DISPLAYED tile
 * set to admit another page's set (pdfTileKeysDroppableForAdmission):
 * vc206 dropped the requesting page's own on-screen set in that
 * case, so a sharp page fell back to the blurry base and later
 * re-sharpened — the oscillation he filmed as flicker. A displayed
 * set now leaves only by atomic replacement with its own page's
 * fully-rendered successor. The render mutex, the session drain,
 * the settle-only timing and every budget ceiling are untouched,
 * so the vc206 crash fixes stand as they were.
 *
 * vc208 (Moon+ REA blueprint §5/§10 — his vc207 field verdict:
 * sharp AT REST, but low-res base only during scroll and 0.26–1.37 s
 * of frozen blur after each stop, then a single-frame pop): the
 * renderer did not change; its SCHEDULING did. Tiles are now
 * requested for the LIVE window (visible pages + ~one screenful of
 * overscan, more in the scroll direction — PdfLiveWindow.kt),
 * recomputed from the live offset/scale DURING motion, at the live
 * scale's bucket; each finished tile is published into composition
 * individually the moment it lands (per-tile publication via
 * pdfPublishTile — no whole-set atomic swap anywhere); the settle
 * detector stays and its pass is the TOP-PRIORITY one (visible
 * pages first, overscan after); render work carries a per-page
 * token (PdfTileToken) — a page that leaves the window beyond the
 * exit hysteresis has its queued work dropped, and a tile whose
 * token went stale while rendering is recycled UNPUBLISHED, never
 * composed. A new pass never clears a page's tiles: the old set
 * becomes the state's previous layer, drawn underneath until the
 * new pass completes. The continuous content layout (vc202), the
 * gesture/zoom behaviour, page restore and link taps are untouched.
 *
 * vc208 crash hunt (no logcat exists; findings labelled in the
 * slice note): bitmaps that have been PUBLISHED to composition are
 * no longer recycled anywhere — not by the base cache's onEvict,
 * not by tile-state replacement/eviction, not by the drained cache
 * clear. A frame already handed to the hardware renderer can still
 * draw a bitmap after the state that held it moved on, and
 * recycling it there is the hard "trying to use a recycled bitmap"
 * crash matching the field dialog; published bitmaps are reclaimed
 * by the GC instead, while their ledger/budget reservations are
 * still released exactly once. Bitmaps that were never published
 * (failed renders, stale-token tiles, renders completing into a
 * closed session) are still recycled immediately — they have no
 * compositor reference. The session's drained close now also
 * closes the ParcelFileDescriptor (PdfRenderer.close does not own
 * it), after the renderer close, inside the same drained step.
 *
 * vc209 (his vc208 phone verdict + video forensics §3/§5: no
 * crash, rest pages sharp and rock-stable, time-to-sharp median
 * ~0.05 s — all protected — but a motion-coupled artifact family
 * remains): (G1/G5) per-tile publication now BATCHES the
 * strictly-visible tiles of a visible page (pdfPublishTile holds
 * them until the visible set completes, then flushes them as one
 * step over the previous layer) and renders each page's tiles
 * centre-out from the visible rect (pdfCentreOutTileOrder), so a
 * stop's sharpening lands as one coherent wave instead of
 * instalments ~0.2–0.3 s apart with ~1 s stragglers; overscan
 * tiles still publish per tile. (G3) the previous layer's draw
 * list is clipped by pdfPreviousLayerVisible to the current
 * pass's region and drops tiles a landed tile already covers,
 * inside the same page layer/clip as the live tiles. (G4) a page
 * whose base render and tiles have not landed yet shows
 * LoadingState in its page area (pdfPageShowsLoading) instead of
 * a bare white rect, and tiles now compose even before the base
 * render lands. Budgets, ceilings, the 6-page window, the ledger
 * admission rule, stale-token rejection and the gesture/zoom/
 * restore/link code are unchanged.
 *
 * vc213 (Slice C — the PDFium engine + the white-page fix): the
 * viewer now renders through the PdfEngine.kt abstraction —
 * the framework PdfRenderer path (BUILT-IN, the default, every
 * scheduling/publication rule above unchanged) or the bundled
 * PDFium engine (PDFIUM), chosen in Settings and persisted
 * (vc220: the choice moved out of the viewer into Settings).
 * renderBasePage/renderTileForTarget are shared over PdfPageOps,
 * so budgets, ledgers and tile math stay single-sourced; the
 * PDFium path additionally feeds the selection overlay from
 * FPDFText at every API level (the built-in path keeps its API-35
 * gate). Renders on both engines are bounded units + generation
 * abandonment — no mid-flight cancellation exists in either.
 * White-page fix (vc212 recording: a file sat frozen pure-white
 * for 13.67 s with no spinner and no error): the document-level
 * LoadingState (session open / dimensions pre-pass) and the
 * per-page LoadingState (pdfPageShowsLoading — a page with no
 * base, no tiles, no previous layer) already existed since
 * vc209/vc210 and are kept; what was missing was the failure
 * path — the open error rendered text with NO retry. It now
 * carries ErrorState's Retry, which re-runs the open effect.
 * A stall is not a failure: while content is not ready the
 * loading indicators simply stay up, however long it takes.
 *
 * vc210 (his vc209 phone verdict: very fast, rest sharp and
 * stable, but flicker still arrives around movement — the whole
 * remaining family lives in the ~1 s tail after each gesture):
 * the pass now executes in TWO PHASES (pdfPassRenderOrder):
 * phase 1 renders ONLY the strictly-visible missing tiles of ALL
 * visible pages — the Moon+ gl_sync synchronous fill — before any
 * margin or overscan tile of any page (vc209 rendered each page's
 * full region before the next page, so the second visible page's
 * wave waited behind the first page's margin tiles). When motion
 * has ended (pdfSyncFillApplies: no gesture in flight, transform
 * unmoved through the coalesce window), phase-1 tiles are
 * collected and published in ONE burst, so every visible page's
 * vc209 held set flushes in the same publication step instead of
 * page-by-page waves; a superseded fill publishes what it already
 * rendered (token-gated) rather than stranding it. Motion passes
 * keep vc208/209's immediate per-tile publication exactly — the
 * praised scroll speed is untouched. (G3 residual) the previous
 * layer's coverage test is now union coverage
 * (pdfRectCoveredByUnion — a zoom change's new grid covers an old
 * tile by several tiles together, never one), and tile images
 * draw with ContentScale.FillBounds so sub-pixel aspect rounding
 * cannot open seams at tile boundaries for the layer beneath to
 * show through. Budgets, ceilings, the window, ledger admission,
 * stale-token rejection, never-recycle-published and the
 * gesture/zoom/restore/link code are unchanged.
 *
 * vc224 ITEM 1 (the vc221 field verdict: selection handles
 * ballooned at 250% zoom, drags felt chunky, the toolbar was a
 * custom pill): the selection layer is REBUILT on the TXT viewer's
 * method — real Compose text layouts inside a SelectionContainer,
 * so the platform SelectionManager owns the handles (native
 * teardrops, constant screen size), the hit-testing, the drags
 * and the text toolbar (the app-level AppTextToolbar's Copy /
 * Select all; Select all covers the page the selection lives on,
 * as vc221's did). Foundation's Selectable is internal, so the
 * page's canonical per-char model (PdfSelectionModel, unchanged)
 * is split into one transparent Text per LINE
 * (PdfTextModel.lines — the line's exact page-text slice), and
 * each Text's layout is forced onto its line's printed glyph box
 * by a measure-then-scale graphicsLayer: the manager's geometry,
 * which flows through LayoutCoordinates, IS the printed geometry.
 * Round 3 (CI run 48093432579): the first cut rendered one Text
 * per WORD segment (PdfTextModel.wordSegments), and its copy was
 * dirty — the manager's getSelectedText() appends each
 * selectable's selected range and inserts a '\n' BETWEEN
 * selectables, so every word boundary injected a newline and each
 * segment's trailing space / '\n' rode along verbatim (drag copy
 * 'FIRST  \n\nBRAVO  SECOND ' for 'FIRST LINE\nBRAVO SECOND').
 * Per line — the vc220 layer's shape, whose behaviour was
 * phone-verified — a copy is the start line's substring, one
 * manager '\n' per line boundary, the end line's substring:
 * exactly the page text, as in the TXT viewer.
 * Deleted with the old layer: its pointerInput hit-testing, its
 * in-layer handles, its toolbar pill, the PdfSelectionUi report
 * and the clear/select-all epochs, and the transform handler's
 * handle gate (native handle drags are popup-window touches that
 * never reach the handler; the vc220 long-press yield stays).
 * Session/cache/tile rendering is untouched — zero diff outside
 * the selection layer.
 *
 * vc227 (blueprint report 163): the SelectionManager mechanism
 * above is REPLACED — the user's vc225 phone recording proved its
 * two defects are architectural (the page pans during a handle
 * drag because the transform loop and the manager are two gesture
 * owners; the selection extends in whole-line jumps because it
 * lives one selectable per line). The replacement copies the
 * MuPDF/Radaee mechanism: single-owner, index-based selection in
 * page space. Selection state ((pageIndex, IntRange) + the
 * in-flight drag) is hoisted into PdfPreview; the transform loop
 * arbitrates handle grabs at awaitFirstDown, creates the selection
 * itself on the long-press timeout, drags through
 * PdfTextModel.hitCell at character granularity across lines, and
 * clears on an unclaimed tap; a Canvas inside the vc225 overlay
 * placement draws the highlight rects and two constant-size
 * teardrop handles from the indices; an own pill provides Copy
 * (PdfTextModel.textInRange verbatim) / Select all. Extraction,
 * engines, rendering/session/tile code are untouched.
 */

// ---------------------------------------------------------------------------
// vc227 — single-owner, index-based selection (blueprint report 163 §3).
// Selection state is (pageIndex, IntRange) over the page's canonical
// PdfTextModel cells, hoisted to PdfPreview level; the transform loop is
// the ONE gesture owner (handle grab / long-press creation / drag update
// all arbitrate inside it), and a Canvas overlay in the placed overlay box
// draws the highlight rects and the two teardrop handles from the indices
// alone. Handle geometry is defined in DP so the drawn size is constant
// at every zoom: the tip sits ON the anchor (the model's startHandle /
// endHandle fraction, mapped through the LIVE transform); the body —
// a circle of [PDF_HANDLE_RADIUS_DP] — hangs below the line, its centre
// leaned [PDF_HANDLE_LEAN_DP] AWAY from the selection (end handle leans
// right, start handle mirrored to the left) and dropped
// [PDF_HANDLE_DROP_DP] below the anchor.
// ---------------------------------------------------------------------------

internal const val PDF_HANDLE_RADIUS_DP = 12f
internal const val PDF_HANDLE_LEAN_DP = 7f
internal const val PDF_HANDLE_DROP_DP = 15f
internal const val PDF_HANDLE_GRAB_SLOP_DP = 28f

/** The end handle's drawn bounds (px) for a root-space [anchor] px. */
internal fun pdfEndHandleBounds(anchor: Offset, density: androidx.compose.ui.unit.Density): ComposeRect {
    val r = with(density) { PDF_HANDLE_RADIUS_DP.dp.toPx() }
    val lean = with(density) { PDF_HANDLE_LEAN_DP.dp.toPx() }
    val drop = with(density) { PDF_HANDLE_DROP_DP.dp.toPx() }
    return ComposeRect(
        left = anchor.x + lean - r,
        top = anchor.y,
        right = anchor.x + lean + r,
        bottom = anchor.y + drop + r
    )
}

/** The start handle's drawn bounds (px): the end handle mirrored. */
internal fun pdfStartHandleBounds(anchor: Offset, density: androidx.compose.ui.unit.Density): ComposeRect {
    val r = with(density) { PDF_HANDLE_RADIUS_DP.dp.toPx() }
    val lean = with(density) { PDF_HANDLE_LEAN_DP.dp.toPx() }
    val drop = with(density) { PDF_HANDLE_DROP_DP.dp.toPx() }
    return ComposeRect(
        left = anchor.x - lean - r,
        top = anchor.y,
        right = anchor.x - lean + r,
        bottom = anchor.y + drop + r
    )
}

/** Page-fraction point -> the screen (content-box) point the overlay is
 * placed at: the same live-transform mapping PdfPageSelectionOverlay
 * bakes into its Layout placement. */
internal fun pdfFractionToScreen(
    frac: Offset,
    scale: Float,
    offset: Offset,
    pageLeftPx: Int,
    pageTopPx: Int,
    pageWidthPx: Int,
    pageHeightPx: Int
): Offset = Offset(
    offset.x + scale * (pageLeftPx + frac.x * pageWidthPx),
    offset.y + scale * (pageTopPx + frac.y * pageHeightPx)
)

/** Inverse of [pdfFractionToScreen]: a screen point -> page fractions. */
internal fun pdfScreenToFraction(
    pos: Offset,
    scale: Float,
    offset: Offset,
    pageLeftPx: Int,
    pageTopPx: Int,
    pageWidthPx: Int,
    pageHeightPx: Int
): Offset = Offset(
    ((pos.x - offset.x) / scale - pageLeftPx) / pageWidthPx,
    ((pos.y - offset.y) / scale - pageTopPx) / pageHeightPx
)

/** vc227: the hoisted selection — one page, one canonical index range. */
internal data class PdfSelectionState(val pageIndex: Int, val range: IntRange)

/** vc265: one Find hit — page, cell range, page-fraction rects. */
internal data class PdfFindHit(
    val pageIndex: Int,
    val range: IntRange,
    val rects: List<PdfTextRect>
)

/**
 * vc227: an in-flight selection drag (a handle grab, or the drag half of
 * the long-press that created the selection). [fixedIndex] is the
 * canonical index of the end that is NOT moving; [dragIndex] is the
 * moving end's current index — the range normalizes the two, so the
 * dragged end can cross the fixed end and keeps its identity when it
 * crosses back. [grabOffsetFrac] is (down point − anchor) in page
 * fractions at grab time, preserved on every move so the handle never
 * jumps under the finger.
 */
internal class PdfSelectionDrag(
    val pageIndex: Int,
    val model: PdfTextModel,
    val fixedIndex: Int,
    var dragIndex: Int,
    val grabOffsetFrac: Offset
) {
    fun range(): IntRange =
        if (dragIndex <= fixedIndex) dragIndex..fixedIndex else fixedIndex..dragIndex
}

/** Test/evidence seam: the drawn handle bounds (root px) and anchor
 * points (root px) of the live selection, published by the selection
 * overlay's semantics node ("pdf-page-layer"). */
internal val PdfStartHandleBoundsKey =
    SemanticsPropertyKey<ComposeRect>("PdfStartHandleBounds")
internal val PdfEndHandleBoundsKey =
    SemanticsPropertyKey<ComposeRect>("PdfEndHandleBounds")
internal val PdfStartHandleAnchorKey =
    SemanticsPropertyKey<Offset>("PdfStartHandleAnchor")
internal val PdfEndHandleAnchorKey =
    SemanticsPropertyKey<Offset>("PdfEndHandleAnchor")

@Composable
fun PdfPreview(
    path: String,
    modifier: Modifier = Modifier,
    // vc220: retained for host call-site compatibility — the
    // Engine/Select row it positioned was removed (the engine choice
    // moved to Settings; selection is automatic), so nothing in the
    // viewer reads it any more.
    // vc218 ITEM B: the height of the HOST's top chrome (below the
    // status bar) that the Engine/Select row must clear. Every real
    // host overlays an OPAQUE top bar over this full-bleed viewer
    // (vc214): PreviewScreen's TopAppBar and the in-archive header
    // both draw over the viewer's top edge, so a row pinned to the
    // viewer's own TopEnd at 8.dp sat UNDER that bar — composed,
    // but invisible and unreachable (the vc217 field defect; the
    // bare-composable tests never saw it because they compose no
    // host bar). The row now sits below the status-bar inset plus
    // this padding, on an opaque pill, in every host. Hosts whose
    // content area already starts below their bar (LocalPreviewScreen
    // pads its stage by statusBars + 64.dp) pass 0.dp.
    chromeTopPadding: androidx.compose.ui.unit.Dp = PreviewTopBarHeight,
    // vc260 slice C: settled-page go-to registration into the
    // host top bar (null = no buttons, e.g. a neighbour page or
    // a bare test host).
    goToRegistrar: DocGoToRegistrar? = null,
    // vc265 document Find registration into the host toolbar
    // (null = no find button). Text extraction runs on its own
    // PDFium session (see below), never the render session.
    findRegistrar: DocFindRegistrar? = null
) {
    val scope = rememberCoroutineScope()
    // vc202: ONE scale + ONE content-space offset for the whole
    // document (see the file header). Plain snapshot state, read
    // inside each visible page's graphicsLayer lambda (draw phase
    // only), so a pinch frame invalidates no layout and no page
    // recomposition — the transform-only motion path is preserved,
    // but it now transforms per page about the content origin
    // instead of scaling a scrolling column about its centre.
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    // vc202: true while any pointer gesture is in flight in the
    // transform handler below; the settle detector publishes only
    // in gesture-free quiet (the vc201 pinchActive gate, widened to
    // every gesture because pan/scroll is now this handler's too).
    var gestureActive by remember(path) { mutableStateOf(false) }
    // vc220: text selection is AUTOMATIC — no mode, no button. Each
    // rendered page that carries text segments always shows its
    // selectable overlay, and the transform handler below YIELDS a
    // gesture that becomes a long-press to the overlay (see the
    // gesture-yield in the transform handler). This state is the
    // no-text pill's trigger instead: a long-press on a page WITHOUT
    // extractable text records (pageIndex, timestamp) here, and
    // that page alone shows the explanatory pill briefly.
    var noTextNote by remember(path) { mutableStateOf<Pair<Int, Long>?>(null) }
    // vc220: the no-text pill auto-dismisses ~2.5 s after the
    // long-press that summoned it (and the remember(path) above
    // clears it on a path change).
    LaunchedEffect(noTextNote) {
        if (noTextNote != null) {
            delay(2_500)
            noTextNote = null
        }
    }
    // vc227: the selection state is HOISTED here — (pageIndex,
    // range) over the page's canonical cells, plus the in-flight
    // drag (which end, grab offset). The transform handler below is
    // the single gesture owner and must read this state synchronously
    // at awaitFirstDown (handle hit-test) — that is why it cannot
    // live inside a per-page layer any more. Cleared when the engine
    // (session) changes, so a range can never point at the old
    // session's cells (survey 163b §7.3).
    var pdfSelection by remember(path) { mutableStateOf<PdfSelectionState?>(null) }
    var selectionDrag by remember(path) { mutableStateOf<PdfSelectionDrag?>(null) }
    var viewport by remember(path) { mutableStateOf(IntSize.Zero) }
    // vc225 ITEM 1: each PdfPage reports its landed base render here so
    // the selection layer can be composed OUTSIDE the page's scaled
    // graphicsLayer, in unscaled screen space (see
    // PdfPageSelectionOverlay and report 159's research amendment).
    var renderedPages by remember(path) {
        mutableStateOf<Map<Int, RenderedPage>>(emptyMap())
    }
    // vc229 (selection glue): the selection overlays and the Copy
    // pill are placed from the LIVE scale/offset above, at every
    // frame — pinch, pan, scroll, fling and zoom animation alike —
    // so the highlight and handles ride the page bitmap exactly
    // and never slide off the words mid-gesture. History: vc225
    // froze the overlay layout on a settled-transform snapshot
    // during gestures (its SelectionContainer text model being
    // replaced mid-gesture was the poison, reports 159/160), with
    // the residual live-vs-settled transform meant to ride a
    // draw-phase graphicsLayer on the overlay root. The vc227
    // Canvas replacement kept the frozen snapshot but dropped
    // that residual layer, so during any pinch/pan the page moved
    // under a stationary highlight and the overlay snapped onto
    // the words only at gesture settle — the user's vc228 field
    // defect. The Canvas layer has no text model to poison and
    // no gesture handling of its own (the transform loop above
    // is the one owner), so the snapshot is gone: the overlay
    // box re-places from the live transform each frame (this
    // composition already reads scale/offset per frame for the
    // visible-page window), the highlight fractions map onto the
    // same glyphs at every instant, and the dp-sized handles
    // keep their constant screen size with no settle pop.
    val sessionState = remember(path) { mutableStateOf<PdfDocSession?>(null) }
    // vc213: the persisted engine choice (LocalPreviewScreen pattern:
    // koinInject + collectAsStateWithLifecycle). The session's
    // remember/effect keys below include it, so switching engines
    // closes the old session through the SAME drained path as a file
    // switch (caches clear via onDrained) — while scale/offset and
    // every other state keyed by `path` alone survives, so the
    // reader keeps their page position across the switch (position
    // derives from scale/offset over the content layout, which is
    // engine-independent: both engines report page sizes in points).
    val settingsRepository = koinInject<SettingsRepository>()
    val preferences by settingsRepository.preferences
        .collectAsStateWithLifecycle(initialValue = UserPreferences())
    val pdfEngine = preferences.pdfEngine
    // vc227: an engine switch replaces the session — a hoisted range
    // must never point at the old session's cells.
    LaunchedEffect(pdfEngine) {
        pdfSelection = null
        selectionDrag = null
    }
    val clipboardManager = LocalClipboardManager.current
    // vc213 (white-page fix): an open failure's Retry bumps this,
    // re-running the open effect below for the same path+engine.
    var openAttempt by remember(path) { mutableIntStateOf(0) }
    val renderMutex = remember(path) { Mutex() }
    val error = remember(path) { mutableStateOf<String?>(null) }
    // vc188 Note 11: bounded rendered-page cache (see the file header).
    // vc189 Note 11: keyed by PdfPageKey (page, bucket) and retuned to
    // 48 MB — the hi-res cache below owns the other 64 MB of the split
    // budget, so hi-res renders can never evict these base pages.
    // vc191 Note 9: the cache keys whose bitmaps are on screen right
    // now (registered by PdfPage). Both caches skip these on eviction:
    // a displayed bitmap must never be recycled under its Image.
    val displayedKeys = remember(path) {
        java.util.Collections.synchronizedSet(mutableSetOf<PdfPageKey>())
    }
    // vc205 (report 84 note 3): the global bitmap budget every PDF
    // bitmap — cached or in flight — is reserved against BEFORE
    // allocation (see PdfBitmapBudget / PDF_GLOBAL_BITMAP_BUDGET_BYTES).
    // Both caches release an entry's reservation in their onEvict,
    // which BoundedLruCache now fires for evictions, clears AND
    // replaced puts alike, so reservation and bitmap lifetimes match.
    val bitmapBudget = remember(path) { PdfBitmapBudget(PDF_GLOBAL_BITMAP_BUDGET_BYTES) }
    val pageCache = remember(path) {
        BoundedLruCache<PdfPageKey, RenderedPage>(
            maxBytes = PDF_PAGE_CACHE_MAX_BYTES,
            maxPages = PDF_PAGE_CACHE_MAX_PAGES,
            sizeOf = { it.bitmap.byteCount.toLong() },
            onEvict = { page ->
                // vc208 crash fix: NO recycle here. Every entry in
                // this cache has been published to composition (the
                // producing PdfPage composed it), and a frame the
                // hardware renderer already took can still draw it
                // after eviction — recycling it is the hard
                // "trying to use a recycled bitmap" crash. The
                // budget reservation is released exactly once; the
                // bitmap itself is reclaimed by the GC.
                bitmapBudget.release(page.bitmap.byteCount.toLong())
            },
            isPinnedKey = { it in displayedKeys }
        )
    }
    // vc206: pageCache is cleared ONLY by the session's drained
    // close (see the open effect below) — the vc205-era immediate
    // DisposableEffect clear here could recycle bitmaps while an
    // in-flight render was still producing pages for the cache.
    // vc206: settled-zoom tile sets are owned CENTRALLY by the
    // viewer, not by per-page effects feeding a shared cache. One
    // orchestration effect (below) renders them and one map holds
    // them — there is no eviction race against composition and no
    // pin registry for tile sets at all. Their bytes live in the
    // tile ledger (PdfTileSetLedger), separate from the base
    // budget: base (<=40 MB cache bound) + tiles (<=52 MB ledger)
    // stay under the old 96 MB claim combined. vc208: the map now
    // holds per-tile state (below) and published bitmaps are never
    // recycled — see the crash-fix notes.
    val tileLedger = remember(path) { PdfTileSetLedger() }
    // vc208: tile state is PER-TILE (PdfPageTileState, PdfLiveWindow.kt):
    // one entry per page holding the pass token, the tiles published
    // SO FAR (each lands individually), and the previous pass's tiles
    // kept composed underneath until the new pass completes. There is
    // no whole-set swap anywhere in this path any more.
    var tileStates by remember(path) {
        mutableStateOf<Map<Int, PdfPageTileState<PdfTileBitmap>>>(emptyMap())
    }
    // vc219 ROOT-CAUSE FIX 2 (report 135): the orchestrator's
    // AUTHORITATIVE tile-state store — a plain map, NOT snapshot
    // state. Before this, every orchestrator read went through
    // `rememberUpdatedState(tileStates)`, whose value updates only
    // when a recomposition applies, and every write built the new
    // map FROM that same lagging ref. The prep loop therefore
    // wrote each page's begun state over the previous page's
    // (each write started from the stale map), and the execution
    // loop's token gate read a map that did not contain the states
    // the prep loop had just begun — every run broke at its first
    // tile with "no live state" and the pass published nothing
    // (CI evidence, run 47856405776: gate breaks on all pages,
    // tiles=0/4, 0/2, 0/2, no failure, no refusal). On a real
    // device the frame clock usually masked the lag; under any
    // UI-thread starvation — a loaded low-end phone, a test
    // harness's controlled clock — it is deterministic. The
    // orchestrator is the single writer, so it now keeps its own
    // store: prep writes, gate reads, publish writes and the
    // drained clear all hit THIS map synchronously, and the
    // snapshot [tileStates] is a one-way MIRROR for composition,
    // republished in full on every mutation (syncTileStates).
    val tileStateStore = remember(path) {
        mutableMapOf<Int, PdfPageTileState<PdfTileBitmap>>()
    }
    val syncTileStates: () -> Unit = {
        tileStates = tileStateStore.toMap()
    }
    // Ledger reservations per page, owned by the orchestrator (the
    // single writer of tileStates): page -> reserved bytes of its
    // current target. Released exactly once when the page's state is
    // dropped or its target changes size.
    val tileReservations = remember(path) { mutableMapOf<Int, Long>() }
    // vc208 crash fix: dropping a page's tile state releases ONLY its
    // ledger reservation. Its bitmaps were published to composition
    // and are NEVER recycled (see the pageCache onEvict note) — the
    // GC reclaims them once the compositor lets go.
    val dropTileState: (Int) -> Unit = { pageIndex ->
        tileReservations.remove(pageIndex)?.let { tileLedger.release(it) }
        if (tileStateStore.remove(pageIndex) != null) {
            syncTileStates()
        }
    }
    val releaseAllTileStates: () -> Unit = {
        tileReservations.values.forEach { tileLedger.release(it) }
        tileReservations.clear()
        if (tileStateStore.isNotEmpty()) {
            tileStateStore.clear()
            syncTileStates()
        }
    }
    // vc189 Note 11: the last settled zoom the detector published;
    // bucket 0 (with no pages) means "show base renders".
    var settled by remember(path) {
        mutableStateOf(PdfSettledZoom(bucketTenths = 0, regions = emptyMap()))
    }

    val openFailedMessage = stringResource(Res.string.preview_pdf_open_failed)
    DisposableEffect(path, pdfEngine, openAttempt) {
        val session = try {
            openPdfSession(path, pdfEngine, renderMutex)
                .also { sessionState.value = it }
        } catch (_: Exception) {
            error.value = openFailedMessage
            null
        }
        onDispose {
            // vc206: teardown is DRAINED, never racy. The session is
            // marked closed first (every render path checks it inside
            // the render mutex and refuses), and the PdfRenderer is
            // closed only once the mutex is free — an in-flight
            // render always finishes against a live renderer. The
            // caches are cleared in the same drained step, after the
            // last render, so no bitmap is recycled under a render
            // and no completed render can publish into a cleared
            // cache (the publish paths check closed too). vc205
            // closed the renderer synchronously here while IO renders
            // could still be inside page.render — the PDF->TXT
            // switch crash.
            session?.closeDrained {
                // vc219: this clear runs ASYNCHRONOUSLY, after the
                // render mutex drains — and an engine switch (or an
                // open Retry) installs the successor session BEFORE
                // the drain on a slow device, whose fresh renders
                // then publish into these same caches. Clearing
                // unconditionally wiped the NEW session's pages and
                // tile states seconds after the switch, leaving the
                // zoom on the blurry base render with no pass left
                // to re-render it. The clear now runs only when no
                // successor has taken over (sessionState is null, or
                // still this session); a successor's own teardown
                // clears when IT closes, and its stale entries are
                // unreachable meanwhile (engine-keyed base cache,
                // token-keyed tile passes).
                val successor = sessionState.value
                if (successor == null || successor === session) {
                    pageCache.clear()
                    releaseAllTileStates()
                } else {
                    PdfViewerLog.drainedClearSkipped(session.engine)
                }
            }
            sessionState.value = null
        }
    }

    error.value?.let {
        // vc213 (white-page fix): the error state carries a RETRY
        // affordance — it clears the error and re-runs the open
        // effect (openAttempt is one of its keys). Before vc213 this
        // call passed no onRetry, so a failed open was a dead end.
        ErrorState(
            message = it,
            modifier = modifier,
            onRetry = {
                error.value = null
                openAttempt += 1
            }
        )
        return
    }
    // vc225: a new session (open / engine switch / retry) must not
    // inherit the previous session's selection overlays.
    LaunchedEffect(sessionState.value) { renderedPages = emptyMap() }
    val session = sessionState.value ?: run {
        LoadingState(modifier = modifier)
        return
    }

    // vc188 Note 11 (cold scroll): page dimensions are read in one cheap
    // mutex-guarded pass at open (openPage + width/height only, NO
    // rendering). vc202: these dimensions are now load-bearing for the
    // whole viewer — [pdfContentLayout] turns them into the document's
    // content-space page rects, and until they land the viewer shows
    // the loading state instead of placeholders (a page whose rect is
    // unknown cannot be placed in a zoomable viewport at all).
    val pageSizes by produceState<List<IntSize>?>(initialValue = null, session) {
        value = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                // vc206: a closed session (file switched away) never
                // touches the renderer — its close is queued behind
                // this same mutex.
                if (session.closed) {
                    null
                } else {
                    try {
                        List(session.pageCount) { index ->
                            session.withPage(index) { page ->
                                IntSize(page.width, page.height)
                            }
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        null
                    }
                }
            }
        }
    }

    val density = LocalDensity.current
    // vc240 item 15: honour the host's chrome padding (archive 56dp,
    // local 0dp) instead of always assuming the main preview's bar.
    // vc260 slice C: hosts pass status-bar inset + bar height in
    // chromeTopPadding (local passes 0 — its stage already sits
    // below status + bar), so the first page clears the opaque
    // bar; the tail pad carries the navigation-bar inset so the
    // last page clears it at the bottom bound.
    val topPadPx = with(density) { (chromeTopPadding + 8.dp).toPx() }.toInt()
    val spacingPx = with(density) { 8.dp.toPx() }.toInt()
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val layout = if (pageSizes != null && viewport.width > 0) {
        pdfContentLayout(
            pageSizes = pageSizes!!,
            contentWidth = viewport.width,
            topPadPx = topPadPx,
            spacingPx = spacingPx,
            bottomPadPx = spacingPx + navBottomPx
        )
    } else {
        null
    }
    val currentLayout = rememberUpdatedState(layout)
    val currentViewport = rememberUpdatedState(viewport)

    // vc189 Note 11: settle detector, vc202 form. While a gesture is
    // in motion this only resets its own timer (collectLatest cancels
    // the pending delay on every emission) — zero renders are
    // triggered in motion. Only after scale/offset have been quiet
    // for PDF_SETTLE_DELAY_MS with no gesture in flight does it
    // publish the settled bucket plus, per visible page, the
    // visible-region spec for pages whose hi-res plan exceeds the
    // full-page cap. The vc201 lesson is kept: publication requires
    // gesture-free quiet, so a hi-res tile set can never swap in
    // under a moving transform (the ghosting in his recording).
    LaunchedEffect(path) {
        snapshotFlow { Triple(scale, offset, gestureActive) }
            .collectLatest { (_, _, active) ->
                delay(PDF_SETTLE_DELAY_MS)
                if (active || gestureActive) return@collectLatest
                val lay = currentLayout.value ?: return@collectLatest
                val vp = currentViewport.value
                if (vp.width <= 0 || vp.height <= 0) return@collectLatest
                val bucket = pdfZoomBucketTenths(scale)
                // vc206: EVERY visible page gets a tile region at
                // any zoom above base — the region is the page's
                // visible fraction plus the pan margin, quantized to
                // sixteenth-page steps (pdfViewportTileRegion). There
                // is no full-page plan any more: the region IS the
                // render, at every bucket, which is what keeps the
                // rendered pixel count viewport-bounded.
                val regions: Map<Int, PdfRegionSpec?> = if (bucket <= 0) {
                    emptyMap()
                } else {
                    pdfVisiblePageIndices(lay, scale, offset, vp, overscan = 0)
                        .associate { pageIndex ->
                            pageIndex to pdfViewportTileRegion(
                                viewport = vp,
                                scale = scale,
                                offset = offset,
                                pageLeft = lay.lefts[pageIndex],
                                pageTop = lay.tops[pageIndex],
                                pageWidth = lay.widths[pageIndex],
                                pageHeight = lay.heights[pageIndex]
                            )
                        }
                }
                val next = PdfSettledZoom(bucketTenths = bucket, regions = regions)
                if (next != settled) settled = next
            }
    }

    // vc208: the LIVE tile orchestrator — the ONLY writer of
    // tileStates, replacing the vc206 settled-only orchestrator.
    // It follows the transform (scale/offset/gesture) plus the
    // settle publication through one snapshotFlow:
    //  - DURING motion it recomputes the live window from the live
    //    offset (pdfLiveWindowPages: visible + ~1 screenful of
    //    overscan, +1 more in the scroll direction, bounded to
    //    PDF_LIVE_WINDOW_MAX_PAGES) and renders missing tiles for
    //    it at the live scale's bucket — a short coalescing delay
    //    keeps a fling from starting a pass per frame, and
    //    collectLatest cancels the superseded pass;
    //  - AT REST (a settle publication, or motion simply ending)
    //    the same pass runs immediately with pdfSettlePriorityOrder:
    //    still-missing VISIBLE tiles render ahead of any overscan
    //    work — the settle detector's top-priority fill;
    //  - pages that left the window beyond the exit hysteresis are
    //    dropped (pdfPagesToCancel): their queued work dies with
    //    the cancelled pass, their state and reservation are
    //    released (bitmaps NOT recycled — published, see above);
    //  - each page's tiles render sequentially under the one render
    //    mutex, and EACH finished tile is published individually
    //    (pdfPublishTile) before the next tile starts; the token is
    //    re-checked between tiles, and a tile that lands under a
    //    stale token is recycled unpublished. PdfRenderer calls are
    //    not interruptible, so a tile mid-render when its pass is
    //    superseded still completes — and is then discarded by the
    //    token check, never published.
    // Ledger admission keeps the vc207 rule (see
    // pdfTileKeysDroppableForAdmission): a displayed/composed set is
    // never dropped to admit another; a page whose set does not fit
    // keeps whatever it already shows and a later pass retries. The
    // per-page reservation is delta-adjusted when a page's target
    // changes size, so a re-render never double-reserves.
    // vc210: execution is two-phase (see the pass body): the
    // strictly-visible tiles of every visible page render first
    // (the sync fill), and on a motion-ended pass they publish in
    // one burst when the fill completes; margin/overscan work
    // follows. Motion passes publish per tile exactly as vc208.
    // vc219 ROOT-CAUSE FIX (report 135): this effect is keyed by
    // (path, session) — NOT path alone. The pass body captures the
    // enclosing `session` val and renders/publishes through it
    // (every run checks session.closed, every publish is gated on
    // it). Keyed by path alone, the effect NEVER restarted on an
    // engine switch or an open Retry: it kept the FIRST session
    // forever, that session was closed by the switch's drained
    // teardown, and from then on every tile run early-returned and
    // every publish was gated off — silently (the catch below
    // swallowed, nothing logged). The zoom stayed on the blurry
    // base render for the rest of the viewing, under BOTH engine
    // labels, exactly Pranto's vc218 recording (he had already
    // switched engines before the recording started). Keying by
    // session restarts the orchestrator against the live session
    // on every open, switch and retry.
    var renderGeneration by remember(path) { mutableIntStateOf(0) }
    LaunchedEffect(path, session) {
        var lastOffsetY = offset.y
        snapshotFlow { Triple(scale, offset, gestureActive) to settled }
            .collectLatest { (triple, _) ->
                val (curScale, curOffset, active) = triple
                val lay = currentLayout.value ?: return@collectLatest
                val vp = currentViewport.value
                if (vp.width <= 0 || vp.height <= 0) return@collectLatest
                val sizes = pageSizes ?: return@collectLatest
                val direction = when {
                    curOffset.y < lastOffsetY -> 1
                    curOffset.y > lastOffsetY -> -1
                    else -> 0
                }
                lastOffsetY = curOffset.y
                // Coalesce motion frames (drag and fling alike:
                // offset changes every frame in both); at rest there
                // is no delay — the settle fill starts immediately.
                // vc210: remember where this pass STARTED; after the
                // coalesce window, a transform that has not moved
                // since (and no gesture in flight) means motion has
                // ENDED at this position — the pass is the sync fill
                // (pdfSyncFillApplies), not another motion pass.
                val startScale = curScale
                val startOffset = curOffset
                if (active || direction != 0) delay(30)
                val syncFill = pdfSyncFillApplies(
                    gestureActive = gestureActive,
                    transformMovedDuringCoalesce =
                        scale != startScale || offset != startOffset
                )
                val bucket = pdfZoomBucketTenths(curScale)
                if (bucket <= 0) {
                    releaseAllTileStates()
                    return@collectLatest
                }
                renderGeneration += 1
                val generation = renderGeneration
                val visiblePages = pdfVisiblePageIndices(
                    lay, curScale, curOffset, vp, overscan = 0
                )
                val visiblePageSet = visiblePages.toSet()
                val windowPages = pdfLiveWindowPages(
                    tops = lay.tops,
                    heights = lay.heights,
                    scale = curScale,
                    offsetY = curOffset.y,
                    viewportHeight = vp.height,
                    scrollDirection = direction
                )
                // Cancellation/eviction first: pages beyond the
                // window + hysteresis lose their state and their
                // reservation before any new work is admitted.
                pdfPagesToCancel(tileStateStore.keys.toSet(), windowPages)
                    .forEach(dropTileState)
                val order = pdfSettlePriorityOrder(visiblePages, windowPages)
                val displayedPages = pdfVisiblePageIndices(
                    lay, curScale, curOffset, vp, overscan = 1
                ).toSet()
                // vc210: the pass is PREPARED for every page first
                // (admission + pass begin + the missing split), then
                // EXECUTED in pdfPassRenderOrder's two phases — the
                // strictly-visible tiles of ALL visible pages render
                // before any margin/overscan tile (the gl_sync fill),
                // instead of vc209's page-by-page walk through each
                // page's full region.
                val work = mutableListOf<PdfPageRenderWork>()
                val pagePlans = mutableMapOf<Int, PdfPassPagePlan>()
                for (pageIndex in order) {
                    sizes.getOrNull(pageIndex) ?: continue
                    val region = pdfViewportTileRegion(
                        viewport = vp,
                        scale = curScale,
                        offset = curOffset,
                        pageLeft = lay.lefts[pageIndex],
                        pageTop = lay.tops[pageIndex],
                        pageWidth = lay.widths[pageIndex],
                        pageHeight = lay.heights[pageIndex]
                    )
                    val target = pdfViewportTileTargetSizePx(
                        pageContentWidthPx = lay.widths[pageIndex],
                        pageContentHeightPx = lay.heights[pageIndex],
                        scale = bucket / 10f,
                        region = region
                    )
                    val grid = pdfTileGrid(
                        target.first, target.second, PDF_VIEWPORT_TILE_MAX_DIM_PX
                    )
                    if (grid.isEmpty()) continue
                    val existing = tileStateStore[pageIndex]
                    val token = if (existing != null &&
                        existing.token.bucketTenths == bucket &&
                        existing.token.regionKey == pdfViewportTileRegionKey(region)
                    ) {
                        // Same bucket + region as the live pass:
                        // resume under the existing token and render
                        // only the missing tiles.
                        existing.token
                    } else {
                        PdfTileToken(
                            generation = generation,
                            bucketTenths = bucket,
                            regionKey = pdfViewportTileRegionKey(region)
                        )
                    }
                    if (existing != null && existing.token == token && existing.isComplete) {
                        continue
                    }
                    // Ledger admission (delta against this page's
                    // current reservation), vc207 droppable rule.
                    val bytes = pdfViewportTileSetBytes(target.first, target.second)
                    val heldBytes = tileReservations[pageIndex] ?: 0L
                    val delta = bytes - heldBytes
                    var admitted = delta <= 0L || tileLedger.tryAcquire(delta)
                    if (!admitted) {
                        val droppable = pdfTileKeysDroppableForAdmission(
                            heldKeys = tileStateStore.keys.toSet(),
                            settledKeys = visiblePages.toSet() + pageIndex,
                            displayedKeys = displayedPages
                        )
                        droppable.forEach(dropTileState)
                        admitted = tileLedger.tryAcquire(delta)
                    }
                    if (!admitted) {
                        // vc219: a refused VISIBLE page is logged —
                        // it keeps the blurry base render this pass,
                        // and "the ledger refused" must not look
                        // identical to "the pipeline is dead".
                        if (pageIndex in visiblePageSet) {
                            PdfViewerLog.tileAdmissionRefused(
                                session.engine, pageIndex, bytes,
                                tileLedger.reservedBytes
                            )
                        }
                        continue
                    }
                    if (delta < 0L) tileLedger.release(-delta)
                    tileReservations[pageIndex] = bytes
                    // vc209 (G1/G5): for a VISIBLE page, compute
                    // the strictly-visible tile set (no margin, no
                    // quantization — pdfStrictVisibleRegion): those
                    // tiles are held by pdfPublishTile until the
                    // set completes and then publish as one wave;
                    // overscan pages get an empty set and keep
                    // vc208's per-tile publication. The pass also
                    // carries its region so PdfPage can clip the
                    // previous layer to the current page viewport
                    // (G3, pdfPreviousLayerVisible).
                    val strictVisible = if (pageIndex in visiblePageSet) {
                        pdfStrictVisibleRegion(
                            viewport = vp,
                            scale = curScale,
                            offset = curOffset,
                            pageLeft = lay.lefts[pageIndex],
                            pageTop = lay.tops[pageIndex],
                            pageWidth = lay.widths[pageIndex],
                            pageHeight = lay.heights[pageIndex]
                        )
                    } else {
                        null
                    }
                    val visibleTileSet = strictVisible?.let {
                        pdfVisibleTileIndices(
                            grid, target.first, target.second, region, it
                        )
                    } ?: emptySet()
                    // Begin (or resume) the pass: a token change
                    // moves the old tiles to the previous layer —
                    // nothing on screen is cleared.
                    val begun = pdfBeginTilePass(
                        existing, token, grid.size, visibleTileSet, region,
                        // vc211 (M2): the previous layer merges by
                        // tile bounds — a partial pass adds
                        // placeholder coverage, never collapses it.
                        boundsOf = { it.bounds }
                    )
                    if (begun !== existing) {
                        tileStateStore[pageIndex] = begun
                        syncTileStates()
                    }
                    // vc209: render centre-out from the visible
                    // rect (the region itself for overscan pages),
                    // so the visible set finishes first, as one
                    // fast wave, instead of grid order's
                    // top-to-bottom instalments. vc210: the ordered
                    // missing list is SPLIT — strictly-visible tiles
                    // vs the rest — and queued as this page's work;
                    // execution below runs every page's visible
                    // tiles (phase 1) before any page's rest
                    // (phase 2).
                    val missing = pdfCentreOutTileOrder(
                        pdfMissingTileIndices(begun),
                        grid, target.first, target.second, region,
                        focus = strictVisible ?: region
                    )
                    if (missing.isEmpty()) continue
                    work += PdfPageRenderWork(
                        pageIndex = pageIndex,
                        visibleMissing = missing.filter { it in visibleTileSet },
                        otherMissing = missing.filter { it !in visibleTileSet }
                    )
                    pagePlans[pageIndex] = PdfPassPagePlan(
                        token = token,
                        region = region,
                        targetWidth = target.first,
                        targetHeight = target.second,
                        grid = grid
                    )
                }
                // ---- vc210: execute the prepared pass in the
                // two-phase order. Publication: on a MOTION pass
                // every tile publishes the moment it lands (vc208,
                // unchanged). On the SYNC-FILL pass (motion ended),
                // phase-1 tiles are COLLECTED and published in one
                // burst when the fill completes — every visible
                // page's held set flushes in the same publication
                // step, so the viewport sharpens coherently instead
                // of page-by-page waves; a cancelled fill still
                // publishes what it rendered (the token gate inside
                // decides), never strands it.
                val renderOrder = pdfPassRenderOrder(work)
                if (syncFill && work.isNotEmpty()) {
                    PdfViewerLog.tilePassBegin(session.engine, bucket, work.size)
                }
                val pendingSyncFill = mutableListOf<PdfPendingTile>()
                fun publishRenderedTile(pending: PdfPendingTile) {
                    val current = tileStateStore[pending.pageIndex]
                    if (current != null &&
                        !session.closed &&
                        pdfTileResultIsCurrent(pending.token, current.token)
                    ) {
                        val next = pdfPublishTile(
                            current, pending.tileIndex, pending.tile, pending.token
                        )
                        if (next !== current) {
                            tileStateStore[pending.pageIndex] = next
                            syncTileStates()
                            if (next.isComplete) {
                                PdfViewerLog.tilePassCompleted(
                                    session.engine, pending.pageIndex,
                                    next.token.bucketTenths
                                )
                            }
                        } else {
                            // Duplicate index: never published,
                            // safe to recycle.
                            pending.tile.bitmap.recycle()
                        }
                    } else {
                        // Stale token / closed session: the tile was
                        // never published — recycle it, publish
                        // nothing.
                        pending.tile.bitmap.recycle()
                    }
                }
                fun flushSyncFill() {
                    if (pendingSyncFill.isEmpty()) return
                    val burst = pendingSyncFill.toList()
                    pendingSyncFill.clear()
                    // vc211: the burst publishes through the
                    // BATCH reducer (pdfPublishTiles), grouped by
                    // page — ONE state write per page, so no
                    // intermediate held/partial state of a page's
                    // burst is ever observable (publication
                    // coherence). Stale-token tiles, tiles for a
                    // dropped page, duplicates of already-landed
                    // indices and superseded duplicates inside
                    // the burst are recycled unpublished, exactly
                    // as publishRenderedTile treated them.
                    for ((pageIndex, items) in burst.groupBy { it.pageIndex }) {
                        val current = tileStateStore[pageIndex]
                        if (current == null || session.closed) {
                            PdfViewerLog.tileFlushRejected(
                                session.engine, pageIndex, items.size,
                                if (current == null) "no-state" else "session-closed"
                            )
                            items.forEach { it.tile.bitmap.recycle() }
                            continue
                        }
                        val (valid, stale) = items.partition {
                            pdfTileResultIsCurrent(it.token, current.token)
                        }
                        if (stale.isNotEmpty()) {
                            PdfViewerLog.tileFlushRejected(
                                session.engine, pageIndex, stale.size, "stale-token"
                            )
                        }
                        stale.forEach { it.tile.bitmap.recycle() }
                        if (valid.isEmpty()) continue
                        // One render per index: a later duplicate
                        // in the burst supersedes the earlier one,
                        // which was never published — recycle it.
                        val byIndex = LinkedHashMap<Int, PdfPendingTile>()
                        for (item in valid) {
                            val superseded = byIndex.put(item.tileIndex, item)
                            if (superseded != null) superseded.tile.bitmap.recycle()
                        }
                        val fresh = byIndex.values.filter {
                            it.tileIndex !in current.tiles.keys &&
                                it.tileIndex !in current.heldTiles.keys
                        }
                        byIndex.values.filter { it !in fresh }
                            .forEach { it.tile.bitmap.recycle() }
                        if (fresh.isEmpty()) continue
                        val next = pdfPublishTiles(
                            current,
                            fresh.associate { it.tileIndex to it.tile },
                            fresh.first().token
                        )
                        if (next !== current) {
                            tileStateStore[pageIndex] = next
                            syncTileStates()
                            // vc219: the zoom-sharpness proof line —
                            // a completed pass is what turns a zoomed
                            // page sharp; logging it makes a dead tile
                            // pipeline visible in any future field log.
                            if (next.isComplete) {
                                PdfViewerLog.tilePassCompleted(
                                    session.engine, pageIndex,
                                    next.token.bucketTenths
                                )
                            }
                        } else {
                            fresh.forEach { it.tile.bitmap.recycle() }
                        }
                    }
                }
                try {
                    var runStart = 0
                    while (runStart < renderOrder.size) {
                        val first = renderOrder[runStart]
                        if (!first.syncFill) {
                            // Phase boundary: the fill is complete —
                            // publish its burst before any phase-2
                            // tile can land.
                            flushSyncFill()
                        }
                        // One run = consecutive tiles of one page in
                        // one phase, rendered under one mutex hold
                        // and one page open (as vc208/209 did per
                        // page).
                        var runEnd = runStart + 1
                        while (runEnd < renderOrder.size &&
                            renderOrder[runEnd].pageIndex == first.pageIndex &&
                            renderOrder[runEnd].syncFill == first.syncFill
                        ) {
                            runEnd++
                        }
                        val plan = pagePlans.getValue(first.pageIndex)
                        try {
                            withContext(Dispatchers.IO) {
                                renderMutex.withLock {
                                    if (session.closed) return@withLock
                                    try {
                                        session.withPage(first.pageIndex) { page ->
                                            for (i in runStart until runEnd) {
                                                val item = renderOrder[i]
                                                // Cooperative cancellation
                                                // between tiles: the pass's
                                                // token must still be the
                                                // page's live token.
                                                val live =
                                                    tileStateStore[item.pageIndex]
                                                if (live == null) {
                                                    PdfViewerLog.tileGateBreak(
                                                        session.engine, item.pageIndex,
                                                        "no-live-state", -1,
                                                        plan.token.generation
                                                    )
                                                    break
                                                }
                                                if (live.token != plan.token) {
                                                    PdfViewerLog.tileGateBreak(
                                                        session.engine, item.pageIndex,
                                                        "token-mismatch",
                                                        live.token.generation,
                                                        plan.token.generation
                                                    )
                                                    break
                                                }
                                                val tile = renderTileForTarget(
                                                    page, plan.region,
                                                    plan.targetWidth, plan.targetHeight,
                                                    plan.grid[item.tileIndex]
                                                )
                                                val rendered = PdfPendingTile(
                                                    pageIndex = item.pageIndex,
                                                    tileIndex = item.tileIndex,
                                                    tile = tile,
                                                    token = plan.token
                                                )
                                                if (item.syncFill && syncFill) {
                                                    pendingSyncFill += rendered
                                                } else {
                                                    publishRenderedTile(rendered)
                                                }
                                            }
                                        }
                                    } catch (t: Throwable) {
                                        if (t is CancellationException) throw t
                                        // A failed page render keeps whatever
                                        // the page already shows; a later pass
                                        // retries the missing tiles. vc219:
                                        // the failure is LOGGED now — this
                                        // swallow is one of the places the
                                        // vc218 defect hid (a tile render
                                        // dying on device left no trace
                                        // anywhere, in-app or in the log).
                                        PdfViewerLog.tileRenderFailed(
                                            session.engine, first.pageIndex, t
                                        )
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        }
                        runStart = runEnd
                    }
                    flushSyncFill()
                    if (syncFill) {
                        for ((pageIndex, plan) in pagePlans) {
                            val state = tileStateStore[pageIndex]
                            PdfViewerLog.tilePassEnd(
                                session.engine, pageIndex,
                                complete = state?.isComplete == true,
                                tiles = state?.tiles?.size ?: 0,
                                expected = state?.expectedTiles ?: plan.grid.size
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    // The fill was superseded mid-flight (a new
                    // gesture, a settle republication): publish what
                    // it already rendered — the token gate in
                    // publishRenderedTile recycles anything stale —
                    // instead of stranding finished visible tiles
                    // until the next pass re-renders them.
                    withContext(NonCancellable) { flushSyncFill() }
                    throw ce
                }
            }
    }

    // vc203 REPAIR (report 82 note 3 — vc202 opened NO pdf on device):
    // the vc202 body returned LoadingState here whenever layout was
    // null, but layout requires viewport.width > 0 and viewport was
    // ONLY ever written by the onSizeChanged of the Box BELOW that
    // early return — a box that was therefore never composed. The
    // state could never become non-zero: layout stayed null forever
    // and every PDF sat on the spinner permanently (deterministic,
    // every file, every device; the vc202 unit pins never composed
    // this function, they only fed explicit viewports to the pure
    // helpers). vc201 rendered because its Box/LazyColumn composed
    // unconditionally and pageSizes only fed placeholders.
    // Fix: the measuring Box is composed UNCONDITIONALLY (it owns
    // onSizeChanged), the loading state lives INSIDE it while the
    // layout is unknown, and the gesture/page Box exists only once
    // a layout exists. No transform math changed.
    val contentSize = layout?.let { IntSize(it.contentWidth, it.contentHeight) }
        ?: IntSize.Zero
    var flingJob by remember(path) { mutableStateOf<Job?>(null) }

    // vc260 slice C: go-to-top/bottom for the host top bar,
    // animated over the same clamped offset as a fling (the
    // onJumpToPage shape); a press cancels any in-flight fling.
    val pdfGoToActions = remember(path, scope) {
        fun animateTo(targetY: Float) {
            val lay = currentLayout.value ?: return
            flingJob?.cancel()
            val dest = pdfClampViewportOffset(
                Offset(offset.x, targetY),
                scale,
                IntSize(lay.contentWidth, lay.contentHeight),
                currentViewport.value
            )
            scope.launch {
                animate(
                    Offset.VectorConverter,
                    offset,
                    dest,
                    Offset.Zero,
                    animationSpec = tween(ZOOM_ANIMATION_MS)
                ) { value, _ -> offset = value }
            }
        }
        DocGoToActions(
            goToTop = { animateTo(0f) },
            goToBottom = {
                val lay = currentLayout.value
                if (lay != null) animateTo(-lay.contentHeight * scale)
            }
        )
    }
    DisposableEffect(goToRegistrar, pdfGoToActions) {
        goToRegistrar?.register(pdfGoToActions)
        onDispose { goToRegistrar?.unregister(pdfGoToActions) }
    }

    // vc265 document Find. Extraction opens a SEPARATE PDFium
    // session lazily on the first query: the render session, its
    // mutex, caches and tiles are locked ground and stay untouched,
    // and Find works at every API level under either render engine
    // (the Built-in engine exposes no text below API 35 — the
    // selection layer's honest limit — but FPDFText does). Pages
    // are extracted in order on IO, publishing the running count;
    // the first hit reveals as soon as it lands. A scanned PDF
    // with no text layer truthfully reports 0 of 0 (no OCR faked).
    val findController = remember(path) { DocFindController() }
    var findHits by remember(path) {
        mutableStateOf<List<PdfFindHit>>(emptyList())
    }
    var findCurrent by remember(path) { mutableIntStateOf(-1) }
    DisposableEffect(findRegistrar, findController) {
        findRegistrar?.register(findController)
        onDispose {
            findRegistrar?.unregister(findController)
            findController.close()
        }
    }
    LaunchedEffect(findController, path) {
        val findMutex = Mutex()
        var findSession: PdfDocSession? = null
        var searchJob: Job? = null
        fun reveal(hit: PdfFindHit) {
            val lay = currentLayout.value ?: return
            if (hit.pageIndex !in lay.tops.indices) return
            val rect = hit.rects.firstOrNull() ?: return
            val contentY = lay.tops[hit.pageIndex] +
                rect.top * lay.heights[hit.pageIndex]
            val vp = currentViewport.value
            val target = pdfClampViewportOffset(
                Offset(
                    offset.x,
                    vp.height / 3f - contentY * scale
                ),
                scale,
                IntSize(lay.contentWidth, lay.contentHeight),
                vp
            )
            flingJob?.cancel()
            scope.launch {
                animate(
                    Offset.VectorConverter,
                    offset,
                    target,
                    Offset.Zero,
                    animationSpec = tween(ZOOM_ANIMATION_MS)
                ) { value, _ -> offset = value }
            }
        }
        fun search(query: String) {
            searchJob?.cancel()
            if (query.isBlank()) {
                findHits = emptyList()
                findCurrent = -1
                findController.publish(0, -1)
                return
            }
            findController.publish(findHits.size, findCurrent, searching = true)
            searchJob = scope.launch {
                val hits = ArrayList<PdfFindHit>()
                var revealed = false
                try {
                    withContext(Dispatchers.IO) {
                        val session = findSession ?: openPdfSession(
                            path, PdfEngine.PDFIUM, findMutex
                        ).also { findSession = it }
                        for (pageIndex in 0 until session.pageCount) {
                            val model = findMutex.withLock {
                                if (session.closed) {
                                    null
                                } else {
                                    session.withPage(pageIndex) { page ->
                                        pdfBuildTextModel(page.textCells())
                                    }
                                }
                            } ?: break
                            if (!model.isEmpty) {
                                for (match in docFindMatches(
                                    model.pageText, query
                                )) {
                                    val range = pdfFindCellRange(model, match)
                                        ?: continue
                                    hits += PdfFindHit(
                                        pageIndex,
                                        range,
                                        model.highlightRects(range)
                                    )
                                }
                            }
                            val snapshot = hits.toList()
                            withContext(Dispatchers.Main) {
                                findHits = snapshot
                                if (snapshot.isNotEmpty() && !revealed) {
                                    revealed = true
                                    findCurrent = 0
                                    reveal(snapshot[0])
                                }
                                findController.publish(
                                    snapshot.size,
                                    findCurrent,
                                    searching = true
                                )
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Extraction failure: the count stays truthful
                    // for the pages read; never a crash, never a
                    // faked total.
                }
                findHits = hits.toList()
                if (hits.isEmpty()) findCurrent = -1
                else if (findCurrent !in hits.indices) findCurrent = 0
                findController.publish(hits.size, findCurrent)
            }
        }
        findController.onQueryChanged = { search(it) }
        findController.onOpened = {
            if (findController.query.isNotBlank()) {
                search(findController.query)
            }
        }
        findController.onStep = { delta ->
            findCurrent = docFindStepIndex(
                findCurrent, findHits.size, delta
            )
            findController.publish(findHits.size, findCurrent)
            findHits.getOrNull(findCurrent)?.let { reveal(it) }
        }
        findController.onClosed = {
            searchJob?.cancel()
            findHits = emptyList()
            findCurrent = -1
            findController.publish(0, -1)
        }
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            searchJob?.cancel()
            findSession?.closeDrained { }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewport = it }
            .clipToBounds()
    ) {
    if (layout == null) {
        LoadingState(modifier = Modifier.fillMaxSize())
    } else {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                Modifier.pointerInput(path) {
                    detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        flingJob?.cancel()
                        // vc202: the double tap CYCLES three levels
                        // (1 -> mid -> max -> 1), the documented
                        // modern-viewer pattern (AndroidPdfViewer's
                        // min/mid/max cycle: a scale between levels
                        // goes to the next level up). The target is
                        // the pure pdfDoubleTapTarget; the animation
                        // uses the same content-space anchor math as
                        // the pinch — the tapped content point stays
                        // under the tap while zooming in, the return
                        // to 1x re-anchors on the viewport centre, and
                        // the result is clamped against the content
                        // bounds like any step.
                        val target = pdfDoubleTapTarget(scale)
                        val anchor = if (target <= 1f) {
                            Offset(viewport.width / 2f, viewport.height / 2f)
                        } else {
                            tapOffset
                        }
                        val focus = pdfClampViewportOffset(
                            pdfAnchoredOffset(offset, scale, target, anchor, Offset.Zero),
                            target,
                            contentSize,
                            viewport
                        )
                        val startScale = scale
                        val startOffset = offset
                        scope.launch {
                            launch {
                                animate(
                                    startScale,
                                    target,
                                    animationSpec = tween(ZOOM_ANIMATION_MS)
                                ) { value, _ -> scale = value }
                            }
                            launch {
                                animate(
                                    Offset.VectorConverter,
                                    startOffset,
                                    focus,
                                    Offset.Zero,
                                    animationSpec = tween(ZOOM_ANIMATION_MS)
                                ) { value, _ -> offset = value }
                            }
                        }
                    }
                    )
                }
            )
            // vc186 A8 arbitration, kept: this handler consumes a
            // change only when the transform actually spends it —
            // two or more pointers (a real pinch), or a drag the
            // transform really moves with. A horizontal swipe at
            // scale 1 moves nothing (the content is exactly
            // viewport-wide, so X is locked) and a drag already
            // clamped at the document edge moves nothing; both are
            // left unconsumed for the pager (horizontal file
            // switching). Vertical drags at any scale ARE the scroll
            // now — there is no LazyColumn left to hand them to.
            // vc188 Note 11: a pointer-count transition event is
            // spent by nobody (see pdfViewportStep).
            .then(
                Modifier.pointerInput(path) {
                    // vc227: the handle grab slop, in this scope's
                    // density (PointerInputScope is a Density; the
                    // gesture scope below is not).
                    val handleGrabSlopPx = PDF_HANDLE_GRAB_SLOP_DP.dp.toPx()
                    awaitEachGesture {
                    // vc200 Item 4: Initial pass, kept — a spent event
                    // is consumed before any other Main-pass consumer
                    // can move content under the transform.
                    val firstDown = awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    flingJob?.cancel()
                    gestureActive = true
                    // vc227 — ONE gesture owner (blueprint 163 §3.4).
                    // This loop arbitrates every gesture in the
                    // Initial pass, in this order:
                    //  (a) HANDLE GRAB at awaitFirstDown: if a
                    //      selection exists and the down lands within
                    //      the grab slop of either handle anchor
                    //      (screen space, through the same transform
                    //      the overlay is placed with), the gesture
                    //      is selection-owned from its first event —
                    //      the transform drains and every move updates
                    //      the dragged end through hitCell, so the
                    //      page cannot pan under a handle (the vc225
                    //      phone defect, whose cause was two owners).
                    //  (b) LONG-PRESS: a stationary press on a text
                    //      cell that reaches the long-press timeout
                    //      becomes selection-owned and CREATES the
                    //      selection here (wordRange of the pressed
                    //      cell); the same gesture's moves then drag
                    //      the end, character by character, across
                    //      lines — no child detector is involved.
                    //  (c) TAP: a quick within-slop tap with no claim
                    //      clears the selection (state only — the tap
                    //      itself is never consumed here, so pager and
                    //      link behaviour is untouched).
                    //  (d) PINCH: a pointer-count change cancels any
                    //      selection-owned gesture, as the vc220
                    //      yield's cancellation already did.
                    // Stationary presses before the timeout are never
                    // consumed: a no-movement event spends no drag in
                    // pdfViewportStep (spendsDrag=false), and the
                    // consume below is gated on spendsDrag.
                    val downTimeMillis = firstDown.uptimeMillis
                    val downPosition = firstDown.position
                    var withinSlop = true
                    var selectionOwned = false
                    var prevPressedCount = 0
                    // vc227: starts at 1 — the firstDown IS one
                    // pressed pointer. (A test-injected instantaneous
                    // tap can deliver its up-change as the loop's
                    // first event, so the loop body may never run;
                    // the tap-clear below must not depend on it.)
                    var maxPressedCount = 1
                    var lastEventTimeMillis = downTimeMillis
                    // vc227 (b): the (page, model, cell) the down
                    // landed on, resolved at first down — the
                    // long-press candidate. Null when the down is not
                    // on selectable text.
                    var longPressCandidate: Triple<Int, PdfTextModel, Int>? = null
                    // vc201: steps are applied through the one-event
                    // holdback (PdfStepHoldback) — a step lands when
                    // the next non-transition event releases it; a
                    // transition or the gesture's end discards the
                    // held step, so the lift-off artefact event can
                    // never move the view.
                    val holdback = PdfStepHoldback()
                    val velocityTracker = VelocityTracker()
                    fun fireLongPress() {
                        val cand = longPressCandidate ?: return
                        longPressCandidate = null
                        val word = cand.second.wordRange(cand.third)
                        pdfSelection = PdfSelectionState(cand.first, word)
                        selectionDrag = PdfSelectionDrag(
                            pageIndex = cand.first,
                            model = cand.second,
                            fixedIndex = word.first,
                            dragIndex = word.last,
                            grabOffsetFrac = Offset.Zero
                        )
                        selectionOwned = true
                        holdback.discard()
                    }
                    // vc227 (a): handle grab, decided AT first down —
                    // a handle drag can move beyond slop immediately,
                    // so the decision cannot wait for the loop.
                    run {
                        val lay0 = currentLayout.value
                        val sel0 = pdfSelection
                        if (sel0 != null && lay0 != null &&
                            sel0.pageIndex in lay0.tops.indices
                        ) {
                            val rp0 = renderedPages[sel0.pageIndex]
                            if (rp0 != null && rp0.textCells.isNotEmpty()) {
                                val model0 = pdfBuildTextModel(rp0.textCells)
                                if (!model0.isEmpty &&
                                    sel0.range.first in model0.cells.indices &&
                                    sel0.range.last in model0.cells.indices
                                ) {
                                    val pl = lay0.lefts[sel0.pageIndex]
                                    val pt = lay0.tops[sel0.pageIndex]
                                    val pw = lay0.widths[sel0.pageIndex]
                                    val ph = lay0.heights[sel0.pageIndex]
                                    val (sfx, sfy) = model0.startHandle(sel0.range)
                                    val (efx, efy) = model0.endHandle(sel0.range)
                                    val startAnchor = pdfFractionToScreen(
                                        Offset(sfx, sfy), scale, offset, pl, pt, pw, ph
                                    )
                                    val endAnchor = pdfFractionToScreen(
                                        Offset(efx, efy), scale, offset, pl, pt, pw, ph
                                    )
                                    val dStart = (downPosition - startAnchor).getDistance()
                                    val dEnd = (downPosition - endAnchor).getDistance()
                                    if (minOf(dStart, dEnd) <= handleGrabSlopPx) {
                                        val grabStart = dStart <= dEnd
                                        val downFrac = pdfScreenToFraction(
                                            downPosition, scale, offset, pl, pt, pw, ph
                                        )
                                        selectionDrag = PdfSelectionDrag(
                                            pageIndex = sel0.pageIndex,
                                            model = model0,
                                            fixedIndex = if (grabStart) {
                                                sel0.range.last
                                            } else {
                                                sel0.range.first
                                            },
                                            dragIndex = if (grabStart) {
                                                sel0.range.first
                                            } else {
                                                sel0.range.last
                                            },
                                            grabOffsetFrac = if (grabStart) {
                                                downFrac - Offset(sfx, sfy)
                                            } else {
                                                downFrac - Offset(efx, efy)
                                            }
                                        )
                                        selectionOwned = true
                                    }
                                }
                            }
                        }
                    }
                    // vc227 (b): long-press candidate — the page and
                    // cell under the down, if any.
                    if (!selectionOwned) {
                        val lay0 = currentLayout.value
                        if (lay0 != null) {
                            for ((pageIndex, rp) in renderedPages) {
                                if (rp.textCells.isEmpty()) continue
                                if (pageIndex !in lay0.tops.indices) continue
                                val frac = pdfScreenToFraction(
                                    downPosition, scale, offset,
                                    lay0.lefts[pageIndex], lay0.tops[pageIndex],
                                    lay0.widths[pageIndex], lay0.heights[pageIndex]
                                )
                                if (frac.x < -0.05f || frac.x > 1.05f ||
                                    frac.y < -0.05f || frac.y > 1.05f
                                ) continue
                                val model = pdfBuildTextModel(rp.textCells)
                                if (model.isEmpty) continue
                                val cell = model.hitCell(frac.x, frac.y) ?: continue
                                longPressCandidate = Triple(pageIndex, model, cell)
                                break
                            }
                        }
                    }
                    // The next event, with the long-press timeout
                    // raced against it: a perfectly still press
                    // produces no events, so the timeout itself must
                    // be able to fire the creation (the vc220 yield
                    // could lean on the child's own detector timeout;
                    // the single owner has to own the clock too).
                    suspend fun AwaitPointerEventScope.nextEvent(): PointerEvent {
                        if (longPressCandidate == null || selectionOwned) {
                            return awaitPointerEvent(PointerEventPass.Initial)
                        }
                        val remaining = viewConfiguration.longPressTimeoutMillis -
                            (lastEventTimeMillis - downTimeMillis)
                        if (remaining <= 0L) {
                            fireLongPress()
                            return awaitPointerEvent(PointerEventPass.Initial)
                        }
                        val ev = withTimeoutOrNull(remaining) {
                            awaitPointerEvent(PointerEventPass.Initial)
                        }
                        if (ev == null) {
                            fireLongPress()
                            return awaitPointerEvent(PointerEventPass.Initial)
                        }
                        return ev
                    }
                    try {
                        var event = nextEvent()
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
                                holdback.discard()
                                velocityTracker.resetTracking()
                                // vc220: a pointer-count change (a
                                // pinch starting or ending) cancels
                                // any selection yield. The 0 -> 1
                                // "transition" is the gesture's own
                                // first event, not a change — it must
                                // not cancel a yield earned at that
                                // very down.
                                if (prevPressedCount != 0) {
                                    // vc227 (d): pinch cancels a
                                    // selection-owned gesture; the
                                    // range itself stays as it was.
                                    selectionOwned = false
                                    selectionDrag = null
                                    longPressCandidate = null
                                }
                            } else if (selectionOwned) {
                                // vc227: selection-owned gesture —
                                // drain only: consume nothing, apply
                                // no transform step. A live drag
                                // updates the dragged end through the
                                // inverse transform -> hitCell, with
                                // the grab offset preserved; the range
                                // normalizes, so the end can cross the
                                // fixed end and keeps its identity.
                                val drag = selectionDrag
                                if (drag != null && pressed.size == 1) {
                                    val layD = currentLayout.value
                                    if (layD != null &&
                                        drag.pageIndex in layD.tops.indices
                                    ) {
                                        val frac = pdfScreenToFraction(
                                            pressed.first().position, scale, offset,
                                            layD.lefts[drag.pageIndex],
                                            layD.tops[drag.pageIndex],
                                            layD.widths[drag.pageIndex],
                                            layD.heights[drag.pageIndex]
                                        )
                                        val target = frac - drag.grabOffsetFrac
                                        val cell = drag.model.hitCell(target.x, target.y)
                                        if (cell != null && cell != drag.dragIndex) {
                                            drag.dragIndex = cell
                                            pdfSelection = PdfSelectionState(
                                                drag.pageIndex, drag.range()
                                            )
                                        }
                                    }
                                }
                            } else {
                                // vc227 (b): creation check BEFORE
                                // this event's own movement updates
                                // the slop state — a press that was
                                // within slop at the timeout is
                                // selection, even if the first
                                // post-timeout event is the selection
                                // drag itself. (nextEvent's timeout
                                // race covers the perfectly-still
                                // case, where no event arrives.)
                                if (longPressCandidate != null &&
                                    pressed.size == 1 &&
                                    withinSlop &&
                                    pressed.first().uptimeMillis - downTimeMillis >=
                                        viewConfiguration.longPressTimeoutMillis
                                ) {
                                    fireLongPress()
                                } else if (pressed.size == 1 &&
                                    (pressed.first().position - downPosition)
                                        .getDistance() > viewConfiguration.touchSlop
                                ) {
                                    withinSlop = false
                                    longPressCandidate = null
                                }
                                if (!selectionOwned) {
                                val rawCentroid = event.calculateCentroid(useCurrent = true)
                                val centroid = if (rawCentroid.isSpecified) {
                                    rawCentroid
                                } else {
                                    Offset(viewport.width / 2f, viewport.height / 2f)
                                }
                                if (pressed.size == 1) {
                                    velocityTracker.addPosition(
                                        event.changes.first().uptimeMillis,
                                        centroid
                                    )
                                }
                                val held = holdback.pending
                                val step = pdfViewportStep(
                                    scale = held?.scale ?: scale,
                                    offset = held?.offset ?: offset,
                                    event = PinchEvent(
                                        pressedCount = pressed.size,
                                        prevPressedCount = prevPressedCount,
                                        zoom = event.calculateZoom(),
                                        pan = event.calculatePan(),
                                        centroid = centroid
                                    ),
                                    viewport = viewport,
                                    contentSize = contentSize
                                )
                                val released = holdback.rotate(step)
                                if (released != null) {
                                    scale = released.scale
                                    offset = released.offset
                                }
                                if (step.spendsDrag && pressed.any { !it.isConsumed }) {
                                    event.changes.forEach { it.consume() }
                                }
                                }
                            }
                            prevPressedCount = pressed.size
                            event = nextEvent()
                        }
                    } finally {
                        gestureActive = false
                        // vc227: the drag ends with its gesture;
                        // the RANGE persists (handles + pill show).
                        selectionDrag = null
                    }
                    // vc227 (c): a quick tap with no claim clears the
                    // selection — state only; this handler never
                    // consumed the tap, so pager/link taps are intact.
                    if (!selectionOwned && maxPressedCount == 1 &&
                        withinSlop && pdfSelection != null
                    ) {
                        pdfSelection = null
                    }
                    // Fling: a released single-finger drag keeps its
                    // velocity as a decaying pan over the same clamped
                    // offset — the document's page motion at lift-off,
                    // with the content-bounds clamp applied per frame
                    // so the fling dies AT the edge, never past it.
                    val velocity = velocityTracker.calculateVelocity()
                    if (!selectionOwned && prevPressedCount == 1 &&
                        (abs(velocity.x) > PDF_FLING_MIN_VELOCITY ||
                            abs(velocity.y) > PDF_FLING_MIN_VELOCITY)
                    ) {
                        val startOffset = offset
                        flingJob = scope.launch {
                            val anim = Animatable(startOffset, Offset.VectorConverter)
                            var last = startOffset
                            anim.animateDecay(
                                initialVelocity = Offset(velocity.x, velocity.y),
                                animationSpec = exponentialDecay()
                            ) {
                                val clamped = pdfClampViewportOffset(
                                    value, scale, contentSize, viewport
                                )
                                if (clamped == last && value != last) {
                                    // Animatable.animateDecay's block
                                    // receiver is the Animatable itself
                                    // in the pinned Compose version
                                    // (BOM 2026.09.00), which has no
                                    // cancelAnimation() — that lives on
                                    // AnimationScope, the receiver of
                                    // AnimationState.animateDecay. Cancelling
                                    // the fling job is the same stop the
                                    // rest of this file already uses for
                                    // this job, and it lands identically:
                                    // the loop exits before another frame
                                    // is applied, with offset already
                                    // holding the clamped edge value.
                                    flingJob?.cancel()
                                }
                                last = clamped
                                offset = clamped
                            }
                        }
                    }
                    }
                }
            )
    ) {
        // Windowed composition: only pages intersecting the visible
        // content window (plus one page of overscan each way) are
        // composed, each under its own draw-phase graphicsLayer —
        // translation = offset + the page's content position scaled
        // about the content origin (transformOrigin 0,0), so the
        // composed pages move as one document while a pinch frame
        // stays a pure GPU transform of existing bitmaps.
        val visible = pdfVisiblePageIndices(layout, scale, offset, viewport, overscan = 1)
        for (pageIndex in visible) {
            val pageTop = layout.tops[pageIndex]
            val pageWidth = layout.widths[pageIndex]
            val pageHeight = layout.heights[pageIndex]
            PdfPage(
                session = session,
                renderMutex = renderMutex,
                bitmapBudget = bitmapBudget,
                pageCache = pageCache,
                displayedKeys = displayedKeys,
                knownSize = pageSizes?.getOrNull(pageIndex),
                pageIndex = pageIndex,
                onRendered = { rp ->
                    if (rp == null) {
                        if (renderedPages.containsKey(pageIndex)) {
                            renderedPages = renderedPages - pageIndex
                        }
                    } else if (renderedPages[pageIndex] !== rp) {
                        renderedPages = renderedPages + (pageIndex to rp)
                    }
                },
                tileState = tileStates[pageIndex],
                noTextNoteVisible = noTextNote?.first == pageIndex,
                onNoTextLongPress = {
                    noTextNote = pageIndex to System.currentTimeMillis()
                },
                onNoTextNoteDismiss = { noTextNote = null },
                onJumpToPage = { target ->
                    val lay = currentLayout.value
                    if (lay != null && target in lay.tops.indices) {
                        flingJob?.cancel()
                        val dest = pdfClampViewportOffset(
                            Offset(offset.x, -lay.tops[target] * scale),
                            scale,
                            IntSize(lay.contentWidth, lay.contentHeight),
                            viewport
                        )
                        scope.launch {
                            animate(
                                Offset.VectorConverter,
                                offset,
                                dest,
                                Offset.Zero,
                                animationSpec = tween(ZOOM_ANIMATION_MS)
                            ) { value, _ -> offset = value }
                        }
                    }
                },
                pageModifier = Modifier
                    .offset { IntOffset(0, pageTop) }
                    .size(
                        width = with(density) { pageWidth.toDp() },
                        height = with(density) { pageHeight.toDp() }
                    )
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = offset.x
                        translationY = offset.y + pageTop * (scale - 1f)
                    }
            )
        }
        // vc227: the selection overlays, composed AFTER every page
        // so they sit above all page bitmaps, and OUTSIDE every
        // page's scaled graphicsLayer (the vc225 placement, kept):
        // each overlay is a plain layout box in unscaled screen
        // space whose position/size carry the LIVE transform
        // (vc229: glued to the page at every frame, see above).
        // Inside it, a Canvas draws the hoisted selection's
        // highlight + handles from the canonical indices alone.
        // vc265 Find highlights: screen-space rects from the
        // extraction model's own geometry, glued through the live
        // transform exactly like the selection overlay below.
        if (findHits.isNotEmpty()) {
            val light = MaterialTheme.colorScheme.tertiary
                .copy(alpha = 0.35f)
            val strong = MaterialTheme.colorScheme.tertiary
                .copy(alpha = 0.75f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                findHits.forEachIndexed { index, hit ->
                    if (hit.pageIndex !in layout.tops.indices) {
                        return@forEachIndexed
                    }
                    val color = if (index == findCurrent) strong else light
                    for (rect in hit.rects) {
                        val left = offset.x + scale * (
                            layout.lefts[hit.pageIndex] +
                                rect.left * layout.widths[hit.pageIndex]
                            )
                        val top = offset.y + scale * (
                            layout.tops[hit.pageIndex] +
                                rect.top * layout.heights[hit.pageIndex]
                            )
                        drawRect(
                            color = color,
                            topLeft = Offset(left, top),
                            size = Size(
                                scale * (rect.right - rect.left) *
                                    layout.widths[hit.pageIndex],
                                scale * (rect.bottom - rect.top) *
                                    layout.heights[hit.pageIndex]
                            )
                        )
                    }
                }
            }
        }
        for (pageIndex in visible) {
            val rp = renderedPages[pageIndex] ?: continue
            if (rp.textCells.isEmpty()) continue
            PdfPageSelectionOverlay(
                cells = rp.textCells,
                pageLeftPx = layout.lefts[pageIndex],
                pageTopPx = layout.tops[pageIndex],
                pageWidthPx = layout.widths[pageIndex],
                pageHeightPx = layout.heights[pageIndex],
                scale = scale,
                offset = offset,
                selection = pdfSelection
                    ?.takeIf { it.pageIndex == pageIndex }?.range
            )
        }
    }
    // vc260 slice C: draggable scrollbar over the scaled pages,
    // track below the host header / above the navigation bar;
    // dragging lands through the same content clamp as a pan and
    // cancels the fling. Content/viewport are shifted by the
    // insets so the thumb fraction is of the visible band (the
    // scroll range itself is unchanged).
    if (layout != null) {
        val topInsetPx = with(density) { chromeTopPadding.toPx() }
        FractionVerticalScrollbar(
            contentSizePx = layout.contentHeight * scale -
                topInsetPx - navBottomPx,
            viewportSizePx = viewport.height - topInsetPx - navBottomPx,
            scrollOffsetPx = -offset.y,
            topInsetPx = topInsetPx,
            bottomInsetPx = navBottomPx.toFloat(),
            onDragStart = { flingJob?.cancel() },
            onScrollOffsetChange = { target ->
                offset = pdfClampViewportOffset(
                    Offset(offset.x, -target), scale, contentSize, viewport
                )
            },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
    // vc227: the selection toolbar pill — our own (Copy / Select
    // all), shown when a selection exists and no gesture/drag is in
    // flight, sitting above the selection's first line in root
    // coordinates (the live transform, like the overlay — vc229,
    // so it also tracks fling/zoom-animation frames).
    val selPill = pdfSelection
    if (selPill != null && selectionDrag == null && !gestureActive &&
        layout != null && selPill.pageIndex in layout.tops.indices
    ) {
        val rp = renderedPages[selPill.pageIndex]
        val pillModel = rp?.let { remember(it.textCells) { pdfBuildTextModel(it.textCells) } }
        if (pillModel != null && !pillModel.isEmpty &&
            selPill.range.first in pillModel.cells.indices &&
            selPill.range.last in pillModel.cells.indices
        ) {
            val firstLine = pillModel.lineRect(pillModel.lineOf(selPill.range.first))
            val anchorX = offset.x + scale *
                (layout.lefts[selPill.pageIndex] + firstLine.left * layout.widths[selPill.pageIndex])
            val lineTopY = offset.y + scale *
                (layout.tops[selPill.pageIndex] + firstLine.top * layout.heights[selPill.pageIndex])
            var pillHeightPx by remember { mutableIntStateOf(0) }
            var pillWidthPx by remember { mutableIntStateOf(0) }
            val densityPill = LocalDensity.current
            val gapPx = with(densityPill) { 8.dp.toPx() }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                // Flat by design: no shadow — the pill's drawn
                // pixels are exactly its layout bounds (the test
                // suites exclude it from highlight masks by those
                // bounds; a shadow would bleed past them).
                shadowElevation = 0.dp,
                modifier = Modifier
                    .offset {
                        // vc240 item 15: clamp inside the viewport on
                        // BOTH edges — a selection at the right edge
                        // pushed the pill off-screen (clipped Copy).
                        IntOffset(
                            pdfPillClamp(
                                anchorX.roundToInt(), pillWidthPx, viewport.width
                            ),
                            pdfPillClamp(
                                (lineTopY - pillHeightPx - gapPx).roundToInt(),
                                pillHeightPx,
                                viewport.height
                            )
                        )
                    }
                    .onSizeChanged {
                        pillHeightPx = it.height
                        pillWidthPx = it.width
                    }
                    // The tests' chrome-exclusion seam: the pill's
                    // exact root bounds, so highlight masks can
                    // subtract the pill precisely.
                    .semantics { contentDescription = "pdf-selection-pill" }
            ) {
                Row {
                    TextButton(onClick = {
                        clipboardManager.setText(
                            AnnotatedString(pillModel.textInRange(selPill.range))
                        )
                        // Like the old ActionMode's finish: Copy
                        // completes the selection interaction.
                        pdfSelection = null
                    }) {
                        Text("Copy")
                    }
                    TextButton(onClick = {
                        pdfSelection = PdfSelectionState(
                            selPill.pageIndex,
                            pillModel.cells.indices
                        )
                    }) {
                        Text("Select all")
                    }
                }
            }
        }
    }
    }
    }
}

@Composable
private fun PdfPage(
    session: PdfDocSession,
    renderMutex: Mutex,
    bitmapBudget: PdfBitmapBudget,
    pageCache: BoundedLruCache<PdfPageKey, RenderedPage>,
    displayedKeys: MutableSet<PdfPageKey>,
    knownSize: IntSize?,
    pageIndex: Int,
    // vc225 ITEM 1: reports the landed base render up so the viewer
    // can compose this page's selection layer in unscaled screen
    // space, outside this page's scaled graphicsLayer.
    onRendered: (RenderedPage?) -> Unit = {},
    tileState: PdfPageTileState<PdfTileBitmap>?,
    noTextNoteVisible: Boolean,
    onNoTextLongPress: () -> Unit,
    // vc231: swipe-dismiss for the no-text pill (presentation only).
    onNoTextNoteDismiss: () -> Unit = {},
    // vc227: the selection layer needs no wiring from PdfPage —
    // the viewer composes it from renderedPages (see
    // PdfPageSelectionOverlay).
    onJumpToPage: (Int) -> Unit,
    pageModifier: Modifier
) {
    val uriHandler = LocalUriHandler.current
    // vc188 Note 11: a cache hit (the page was rendered recently and has
    // not been evicted) skips the mutex render entirely — this is what
    // makes scroll-back warm. A miss renders as before and is then cached.
    // vc189 Note 11: the base render lives under the bucket-0 key.
    // vc219: the key also carries the SESSION's engine (see
    // PdfPageKey.engineKey) — a cache hit must never serve one
    // engine's render (or its text segments) as another engine's.
    val baseKey = PdfPageKey(
        pageIndex, bucketTenths = 0, engineKey = session.engine.ordinal
    )
    // vc191 Note 9: while this page is composed its base render is on
    // screen (or one recomposition away), so its key stays pinned —
    // the base cache can never recycle it from under the Image below.
    DisposableEffect(baseKey) {
        displayedKeys += baseKey
        onDispose { displayedKeys -= baseKey }
    }
    val rendered by produceState<RenderedPage?>(
        initialValue = pageCache.get(baseKey),
        session,
        pageIndex
    ) {
        val cached = pageCache.get(baseKey)
        if (cached != null) {
            value = cached
        } else {
            // vc205: the bitmap is allocated by renderBasePage only
            // after its exact byte count is reserved in the global
            // budget (inside this same mutex, so at most one
            // in-flight reservation exists); renderBasePage releases
            // it itself on every failure path.
            // vc206: the render refuses on a closed session (checked
            // inside the mutex, so it can never race the drained
            // renderer close), CancellationException is rethrown
            // instead of being swallowed by runCatching, and the
            // result is published-or-recycled exactly once under
            // NonCancellable — a render that completes as the file
            // is switched away recycles its bitmap and releases its
            // reservation instead of putting into a cleared cache.
            var produced: RenderedPage? = null
            var cancelled: CancellationException? = null
            try {
                produced = withContext(Dispatchers.IO) {
                    renderMutex.withLock {
                        if (session.closed) {
                            null
                        } else {
                            try {
                                session.withPage(pageIndex) { page ->
                                    renderBasePage(page, bitmapBudget) {
                                        pageCache.evictUnpinned()
                                    }
                                }
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
                                // vc219: logged, not just swallowed —
                                // a base render dying on device (the
                                // page then sits on the loading state)
                                // must leave a trace in the app log.
                                PdfViewerLog.baseRenderFailed(
                                    session.engine, pageIndex, t
                                )
                                null
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                cancelled = ce
            }
            withContext(NonCancellable) {
                val done = produced
                if (done != null) {
                    if (session.closed) {
                        bitmapBudget.release(done.bitmap.byteCount.toLong())
                        done.bitmap.recycle()
                    } else {
                        value = done
                        pageCache.put(baseKey, done)
                    }
                }
            }
            if (cancelled != null) throw cancelled
        }
    }

    // vc206: the settled tile set for this page arrives from the
    // viewer's central orchestrator (see PdfPreview) — this page no
    // longer renders, caches or pins hi-res tiles itself.
    // vc208: it now arrives as [tileState] and grows TILE BY TILE:
    // the base render below is never cleared, the previous pass's
    // tiles stay composed underneath, and each newly published tile
    // replaces its own region as it lands.

    val page = rendered
    LaunchedEffect(page) { onRendered(page) }
    // vc209 (G4): the early return this replaces drew an unrendered
    // page as a BARE WHITE rect and hid any tiles that had already
    // landed for it. The page now always composes its rect: tiles
    // draw as soon as they exist (base or no base), and while the
    // page has no content at all the page area shows the viewer's
    // loading state (pdfPageShowsLoading) instead of white — the
    // open/switch flash and the in-scroll blank episodes were this
    // rect sitting empty until the base render landed.
    // vc220: on a page WITHOUT extractable text, an observe-only
    // Initial-pass long-press detector on the page root summons the
    // no-text pill (onNoTextLongPress). It consumes NOTHING, ever —
    // the vc217 TXT-link lesson: an Initial-pass consumer here would
    // starve the page's own link taps and the outer transform. The
    // detector is composed only in the no-text branch; on text pages
    // the selection overlay owns long-presses and this never fires.
    // vc221: "has text" reads BOTH feeds — the layer lives on the
    // char cells, the pill on their absence; a page must never run
    // the no-text detector while its selection layer is composed.
    val pageHasText = page != null &&
        (pdfPageHasText(page.textSegments) || page.textCells.isNotEmpty())
    val rootModifier = if (page != null && !pageHasText) {
        pageModifier.pointerInput(pageIndex) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    PointerEventPass.Initial
                )
                if (pdfAwaitLongPress(
                        down,
                        viewConfiguration.longPressTimeoutMillis,
                        viewConfiguration.touchSlop
                    )
                ) {
                    onNoTextLongPress()
                    // Drain the rest of the gesture, still
                    // consuming nothing.
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
        }
    } else {
        pageModifier
    }
    BoxWithConstraints(modifier = rootModifier) {
        // vc206: the base render, once landed, is ALWAYS drawn (it
        // carries the page's content description and is the
        // fallback everywhere the tile region does not cover).
        // vc208: over it, the PREVIOUS pass's tiles (the
        // placeholder layer — never cleared by a new pass), then
        // the current pass's tiles as they land, each over its own
        // page-fraction rect.
        if (page != null) {
            Image(
                bitmap = page.bitmap.asImageBitmap(),
                contentDescription = stringResource(
                    Res.string.preview_page_number, pageIndex + 1
                ),
                modifier = Modifier.fillMaxSize()
            )
        }
        val state = tileState
        if (state != null && (state.previous.isNotEmpty() || state.tiles.isNotEmpty())) {
            // vc209 (G3): both tile layers are drawn inside ONE
            // clipToBounds box — the page's own rect, under the
            // same page graphicsLayer transform as the base — and
            // the previous layer's draw list is
            // pdfPreviousLayerVisible: only previous tiles that
            // intersect the CURRENT pass's region (the current
            // visible page rect) and are not yet covered by a
            // landed current tile. vc208 drew every previous tile
            // unconditionally for the whole pass, so a superseded
            // region's copy could paint outside the current page
            // viewport as an offset second copy (the ghost bands
            // in the field frames).
            // vc209 CI fix: the page size is hoisted into plain
            // locals BEFORE the nested Box below — inside that
            // BoxScope lambda the BoxWithConstraintsScope maxWidth/
            // maxHeight are no longer reachable through the implicit
            // receiver (DSL scope violation).
            val pageMaxWidth = maxWidth
            val pageMaxHeight = maxHeight
            Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
                val clip = state.region ?: PdfRegionSpec(0f, 0f, 1f, 1f)
                val landedBounds = state.tiles.values.map { it.bounds }
                pdfPreviousLayerVisible(
                    state.previous.map { it.bounds }, landedBounds, clip
                ).forEach { index ->
                    PdfTileImage(
                        tile = state.previous[index],
                        maxWidth = pageMaxWidth, maxHeight = pageMaxHeight
                    )
                }
                state.tiles.values.forEach { tile ->
                    PdfTileImage(tile = tile, maxWidth = pageMaxWidth, maxHeight = pageMaxHeight)
                }
            }
        }
        if (pdfPageShowsLoading(
                hasBase = page != null,
                hasTileContent = state != null &&
                    (state.tiles.isNotEmpty() || state.previous.isNotEmpty())
            )
        ) {
            LoadingState(modifier = Modifier.fillMaxSize())
        }
        (page?.links ?: emptyList()).forEach { link ->
            val linkLabel = link.uri
                ?: link.targetPage?.let { stringResource(Res.string.preview_page_number, it + 1) }
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * link.left, y = maxHeight * link.top)
                    .size(
                        width = maxWidth * (link.right - link.left),
                        height = maxHeight * (link.bottom - link.top)
                    )
                    .clickable(role = Role.Button) {
                        link.uri?.let { uriHandler.openUri(it) }
                            ?: link.targetPage?.let(onJumpToPage)
                    }
                    .semantics { linkLabel?.let { contentDescription = it } }
            )
        }
        // vc225 ITEM 1: the native selection layer NO LONGER lives
        // here. In vc224 it was composed inside this page's scaled
        // graphicsLayer, and the platform SelectionManager — which
        // anchors its handles assuming a translation-only
        // container→window mapping — ballooned and detached them
        // under zoom (report 159, research amendment: androidx.pdf
        // counter-scales its handles by 1/zoom; MuPDF keeps one
        // document coordinate space; Compose offers no counter-scale
        // API for its foundation-owned handle popups). The layer is
        // now composed by the viewer in unscaled screen space (see
        // PdfPageSelectionOverlay), fed by the onRendered report.
        // Everything else in this page — bitmap, tiles, links, the
        // no-text pill below — is untouched.
        // vc219: a page with NO segments used to show literally
        // nothing in selection mode — indistinguishable from a
        // broken feature (Pranto's vc218 verdict: "select text is
        // also a useless feature. None of them works."). vc220: the
        // pill is long-press-triggered (see the detector on the page
        // root): a page whose document has no text layer (a scanned
        // book) says so plainly, and under the Built-in engine below
        // API 35 — where the framework exposes no text at all — the
        // pill names the working alternative (PDFium, in Settings,
        // reads text at every API level).
        // vc220: the pill shows only when this page's long-press
        // detector fired (noTextNoteVisible) — never merely because
        // the page has no text.
        if (noTextNoteVisible && page != null && !pageHasText) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                    // vc231: the pill can be swiped away like every
                    // other message card; trigger, words and the
                    // 2.5 s auto-dismiss are unchanged.
                    .swipeToDismissHorizontal(onNoTextNoteDismiss)
            ) {
                Text(
                    text = stringResource(
                        if (session.engine == PdfEngine.BUILTIN &&
                            Build.VERSION.SDK_INT <
                            Build.VERSION_CODES.VANILLA_ICE_CREAM
                        ) {
                            Res.string.preview_pdf_no_text_builtin_engine
                        } else {
                            Res.string.preview_pdf_no_text_on_page
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * vc227 — one page's selection overlay, composed in UNSCALED SCREEN
 * SPACE (the vc225 placement shell, kept verbatim in shape): a raw
 * Layout measures the layer at the page's screen size and
 * place()s it at the page's screen origin — absolute placement,
 * so nothing in the chain can re-align it (rounds 1–16 of vc225
 * established that an oversized child of a Box is centre-placed
 * and floats off the bitmap above 100% zoom).
 *
 * vc229: the box is placed from the LIVE scale/offset, re-placed
 * every frame of a pinch/pan/scroll/fling/zoom animation, so the
 * Canvas content (highlight rects + constant-size teardrop
 * handles, drawn from the hoisted (pageIndex, IntRange) selection
 * alone) stays glued to the same glyphs at every instant, with
 * no snap when the gesture settles. vc227 placed this box from a
 * settled-transform snapshot frozen during gestures and carried
 * no residual-transform layer, so the page slid under a
 * stationary selection mid-gesture (see the vc229 note at the
 * scale/offset state). No key() recreation is needed — that
 * existed to appease the discarded SelectionManager; a Canvas
 * holding its range in hoisted snapshot state redraws in place.
 */
@Composable
private fun PdfPageSelectionOverlay(
    cells: List<PdfCharCell>,
    pageLeftPx: Int,
    pageTopPx: Int,
    pageWidthPx: Int,
    pageHeightPx: Int,
    scale: Float,
    offset: Offset,
    selection: IntRange?
) {
    val widthPx = (pageWidthPx * scale).roundToInt()
    val heightPx = (pageHeightPx * scale).roundToInt()
    val xPx = (offset.x + scale * pageLeftPx).roundToInt()
    val yPx = (offset.y + scale * pageTopPx).roundToInt()
    Layout(
        content = {
            PdfSelectionCanvasLayer(
                cells = cells,
                selection = selection,
                boxWidthPx = widthPx,
                boxHeightPx = heightPx,
                originXPx = xPx,
                originYPx = yPx
            )
        },
        modifier = Modifier.fillMaxSize()
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(
            Constraints.fixed(widthPx, heightPx)
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(xPx, yPx)
        }
    }
}

/**
 * vc227 — the selection layer itself: a Canvas over the page's
 * live screen box (vc229). Draws, from the canonical indices alone:
 *  - the highlight: [PdfTextModel.highlightRects] (page fractions)
 *    mapped fraction -> overlay px, primary at 35% (the colour the
 *    vc221/vc224 layers used);
 *  - the two teardrop handles at the model's startHandle/endHandle
 *    anchors, drawn at a CONSTANT screen size (dp-defined, see
 *    pdfStartHandleBounds/pdfEndHandleBounds) with the tip ON the
 *    anchor, the start handle mirrored against the end handle, in
 *    the app primary colour — the platform-style look of vc225's
 *    accepted handles.
 * The layer also carries the page's text as a semantics node
 * ("pdf-page-layer": the geometry suite's page ruler, and screen
 * readers get the page text from the same node — the vc220 seam),
 * plus the drawn handle bounds/anchors in root px as semantics
 * properties (the evidence seam the rewritten handle tests read).
 */
@Composable
private fun PdfSelectionCanvasLayer(
    cells: List<PdfCharCell>,
    selection: IntRange?,
    boxWidthPx: Int,
    boxHeightPx: Int,
    originXPx: Int,
    originYPx: Int
) {
    val model = remember(cells) { pdfBuildTextModel(cells) }
    if (model.isEmpty) return
    val density = LocalDensity.current
    val primary = MaterialTheme.colorScheme.primary
    val range = selection?.takeIf {
        it.first in model.cells.indices && it.last in model.cells.indices
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "pdf-page-layer"
                text = AnnotatedString(model.pageText)
                if (range != null) {
                    val (sfx, sfy) = model.startHandle(range)
                    val (efx, efy) = model.endHandle(range)
                    val startAnchor = Offset(
                        originXPx + sfx * boxWidthPx,
                        originYPx + sfy * boxHeightPx
                    )
                    val endAnchor = Offset(
                        originXPx + efx * boxWidthPx,
                        originYPx + efy * boxHeightPx
                    )
                    this[PdfStartHandleAnchorKey] = startAnchor
                    this[PdfEndHandleAnchorKey] = endAnchor
                    this[PdfStartHandleBoundsKey] =
                        pdfStartHandleBounds(startAnchor, density)
                    this[PdfEndHandleBoundsKey] =
                        pdfEndHandleBounds(endAnchor, density)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (range != null) {
                val highlight = primary.copy(alpha = 0.35f)
                for (rect in model.highlightRects(range)) {
                    drawRect(
                        color = highlight,
                        topLeft = Offset(
                            rect.left * size.width,
                            rect.top * size.height
                        ),
                        size = Size(
                            (rect.right - rect.left) * size.width,
                            (rect.bottom - rect.top) * size.height
                        )
                    )
                }
                val (sfx, sfy) = model.startHandle(range)
                val (efx, efy) = model.endHandle(range)
                drawPdfHandle(
                    anchor = Offset(sfx * size.width, sfy * size.height),
                    leanSign = -1f,
                    color = primary
                )
                drawPdfHandle(
                    anchor = Offset(efx * size.width, efy * size.height),
                    leanSign = 1f,
                    color = primary
                )
            }
        }
    }
}

/**
 * vc227 — one teardrop handle: tip ON [anchor], body a circle of
 * PDF_HANDLE_RADIUS_DP hanging PDF_HANDLE_DROP_DP below the anchor
 * and leaned [leanSign] x PDF_HANDLE_LEAN_DP away from the selection
 * (end handle +1/right, start handle -1/left — the platform's
 * mirrored pair). All sizes are dp, so the drawn handle is the same
 * screen size at every zoom.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPdfHandle(
    anchor: Offset,
    leanSign: Float,
    color: UiColor
) {
    val r = PDF_HANDLE_RADIUS_DP.dp.toPx()
    val lean = PDF_HANDLE_LEAN_DP.dp.toPx()
    val drop = PDF_HANDLE_DROP_DP.dp.toPx()
    val cx = anchor.x + leanSign * lean
    val cy = anchor.y + drop
    val neck = Path().apply {
        moveTo(anchor.x, anchor.y)
        lineTo(cx - r * 0.62f, cy - r * 0.45f)
        lineTo(cx + r * 0.62f, cy - r * 0.45f)
        close()
    }
    drawPath(neck, color)
    drawCircle(color, r, Offset(cx, cy))
}

/**
 * vc220 — observe-only long-press watch for the no-text pill: waits
 * on the Initial pass for [down] to survive [timeoutMillis] without
 * lifting and without moving beyond [touchSlop]. Consumes nothing.
 * Returns true when the press qualifies as a long-press (including
 * the perfectly-still case, where no further event arrives and the
 * wait itself times out while the pointer is still down).
 */
internal suspend fun AwaitPointerEventScope.pdfAwaitLongPress(
    down: PointerInputChange,
    timeoutMillis: Long,
    touchSlop: Float,
    // vc224: only the no-text detector calls this now (the native
    // selection layer has its own platform detectors); it keeps
    // the Initial-pass default. The parameter stays for the
    // Main-pass watch the vc221 layer used, should a future
    // observer need it.
    pass: PointerEventPass = PointerEventPass.Initial
): Boolean {
    var lastUptime = down.uptimeMillis
    while (true) {
        val remaining = timeoutMillis - (lastUptime - down.uptimeMillis)
        if (remaining <= 0L) return true
        val event = withTimeoutOrNull(remaining) {
            awaitPointerEvent(pass)
        } ?: return true
        val change = event.changes.firstOrNull { it.id == down.id } ?: continue
        lastUptime = change.uptimeMillis
        if (!change.pressed) return false
        if ((change.position - down.position).getDistance() > touchSlop) return false
        if (change.isConsumed) return false
        if (change.uptimeMillis - down.uptimeMillis >= timeoutMillis) return true
    }
}

/** vc208: one published tile drawn over its page-fraction rect.
 * vc210 (G3 residual): the tile is drawn with
 * [ContentScale.FillBounds] — tiles partition their page rect
 * exactly by construction (pdfTileBounds), so the bitmap must
 * cover its rect edge to edge. The default Fit scale can
 * letterbox a tile by a sub-pixel amount when integer rounding
 * makes the bitmap's aspect differ hairline-far from the rect's,
 * leaving seams at tile boundaries through which the layer
 * beneath (previous pass / base render) shows as a faint
 * double-image line; FillBounds closes those seams with a
 * sub-pixel stretch that is not perceptible in page content. */
@Composable
private fun PdfTileImage(
    tile: PdfTileBitmap,
    maxWidth: androidx.compose.ui.unit.Dp,
    maxHeight: androidx.compose.ui.unit.Dp
) {
    Image(
        bitmap = tile.bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .offset(
                x = maxWidth * tile.bounds.left,
                y = maxHeight * tile.bounds.top
            )
            .size(
                width = maxWidth * (tile.bounds.right - tile.bounds.left),
                height = maxHeight * (tile.bounds.bottom - tile.bounds.top)
            )
    )
}

/**
 * The platform only exposes link rectangles from Android 15; older releases render without them
 * rather than ship a parser.
 */
internal fun linksOf(page: PdfRenderer.Page): List<PdfLink> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
    val width = page.width.toFloat()
    val height = page.height.toFloat()
    if (width <= 0f || height <= 0f) return emptyList()

    return runCatching {
        val external = page.linkContents.flatMap { content ->
            content.bounds.map { bounds -> bounds to content.uri.toString() }
        }.map { (bounds, uri) -> bounds.toLink(width, height, uri = uri) }

        val internal = page.gotoLinks.flatMap { content ->
            content.bounds.map { bounds -> bounds to content.destination.pageNumber }
        }.map { (bounds, target) -> bounds.toLink(width, height, targetPage = target) }

        external + internal
    }.getOrDefault(emptyList())
}

/**
 * vc212: the page's own text segments for the selection overlay, from
 * the same Android V (API 35) feature set as [linksOf] — before API 35
 * `PdfRenderer.Page` exposes no text at all, so the page honestly gets
 * no segments (and no overlay). Bounds are converted to the
 * page-fraction space [PdfLink] uses. Runs inside the render mutex at
 * base-render time, like [linksOf]; any failure yields no text rather
 * than failing the render.
 */
internal fun textSegmentsOf(page: PdfRenderer.Page): List<PdfTextSegment> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return emptyList()
    val width = page.width.toFloat()
    val height = page.height.toFloat()
    if (width <= 0f || height <= 0f) return emptyList()
    return runCatching {
        page.textContents.flatMap { content ->
            val text = content.text ?: return@flatMap emptyList()
            if (text.isBlank()) return@flatMap emptyList()
            content.bounds.map { bounds ->
                PdfTextSegment(
                    text = text,
                    left = (bounds.left / width).coerceIn(0f, 1f),
                    top = (bounds.top / height).coerceIn(0f, 1f),
                    right = (bounds.right / width).coerceIn(0f, 1f),
                    bottom = (bounds.bottom / height).coerceIn(0f, 1f)
                )
            }
        }
    }.getOrDefault(emptyList())
}

internal fun RectF.toLink(
    pageWidth: Float,
    pageHeight: Float,
    uri: String? = null,
    targetPage: Int? = null
): PdfLink = PdfLink(
    left = (left / pageWidth).coerceIn(0f, 1f),
    top = (top / pageHeight).coerceIn(0f, 1f),
    right = (right / pageWidth).coerceIn(0f, 1f),
    bottom = (bottom / pageHeight).coerceIn(0f, 1f),
    uri = uri,
    targetPage = targetPage
)

/** One tile of a settled render: its bitmap plus the page-fraction
 * rect it covers ([PdfRegionSpec] reused as a plain fraction rect). */
internal data class PdfTileBitmap(val bitmap: Bitmap, val bounds: PdfRegionSpec)

/**
 * vc210 — one page's prepared render plan for a single live
 * orchestrator pass: everything the execution phase needs to
 * render that page's tiles without recomputing the prep (region,
 * target size, grid, and the pass token the tiles render under).
 */
private data class PdfPassPagePlan(
    val token: PdfTileToken,
    val region: PdfRegionSpec,
    val targetWidth: Int,
    val targetHeight: Int,
    val grid: List<PdfTileRect>
)

/**
 * vc210 — a tile that has been rendered but not yet published:
 * on the sync-fill pass, phase-1 tiles are collected as these
 * and published in one burst when the fill completes (or, on
 * cancellation, immediately — the publish gate recycles any
 * whose token went stale). Never published ⇒ the bitmap may
 * still be recycled; once published it never is (vc208 rule).
 */
private data class PdfPendingTile(
    val pageIndex: Int,
    val tileIndex: Int,
    val tile: PdfTileBitmap,
    val token: PdfTileToken
)

/**
 * vc205 — render one base page under the global bitmap budget.
 * The render's exact byte count is reserved BEFORE [createBitmap];
 * if the full-width render does not fit, unpinned cache entries are
 * evicted ([makeRoom]) and the width degrades down the
 * [pdfBaseRenderWidthForBudget] ladder instead of the allocation
 * exceeding the ceiling. Returns null when even the narrowest width
 * cannot be reserved (the page stays a blank rect for this
 * composition; the ceiling is never exceeded). On success the
 * reservation TRANSFERS to the caller's cache put; on any failure
 * after reservation the bitmap is recycled and the reservation
 * released here — the pre-vc205 path leaked the bitmap when
 * `page.render` threw, because nothing recycled it.
 */
private fun renderBasePage(
    page: PdfPageOps,
    bitmapBudget: PdfBitmapBudget,
    makeRoom: () -> Unit
): RenderedPage? {
    var width = pdfBaseRenderWidthForBudget(
        page.width, page.height, bitmapBudget.availableBytes, TARGET_WIDTH
    )
    if (width == null) {
        makeRoom()
        width = pdfBaseRenderWidthForBudget(
            page.width, page.height, bitmapBudget.availableBytes, TARGET_WIDTH
        )
    }
    val renderWidth = width ?: return null
    val scale = renderWidth.toFloat() / page.width
    val renderHeight = (page.height * scale).toInt().coerceAtLeast(1)
    val bytes = pdfBitmapBytes(renderWidth, renderHeight)
    if (!bitmapBudget.tryAcquire(bytes)) return null
    var bitmap: Bitmap? = null
    try {
        val created = createBitmap(renderWidth, renderHeight)
        bitmap = created
        created.eraseColor(Color.WHITE)
        page.renderFull(created)
        return RenderedPage(
            created, page.links(), page.textSegments(), page.textCells()
        )
    } catch (t: Throwable) {
        bitmap?.recycle()
        bitmapBudget.release(bytes)
        throw t
    }
}

/**
 * vc206 — render [area] of one page into an explicit pixel target
 * ([targetWidth] x [targetHeight], chosen by the caller through
 * pdfViewportTileTargetSizePx and reserved in the tile ledger
 * before this runs). vc208: this renders ONE tile ([tile], at most
 * [PDF_VIEWPORT_TILE_MAX_DIM_PX] per side — the per-tile pixel cap
 * holds on this path by construction of pdfTileGrid) so the
 * orchestrator can publish each tile the moment it lands. The
 * per-tile matrix maps page points into the tile's share of the
 * target — the vc189 matrix composed with the tile offset — so the
 * region is rendered at exactly the target's pixels-per-point:
 * native resolution for the zoom, never an upscale of a smaller
 * bitmap and never a downscale of a bigger one. On failure the
 * tile's bitmap is recycled (it was never published) and the
 * exception propagates to the orchestrator.
 */
private fun renderTileForTarget(
    page: PdfPageOps,
    area: PdfRegionSpec,
    targetWidth: Int,
    targetHeight: Int,
    tile: PdfTileRect
): PdfTileBitmap {
    val scaleX = targetWidth / ((area.right - area.left) * page.width)
    val scaleY = targetHeight / ((area.bottom - area.top) * page.height)
    val areaLeftPx = area.left * page.width * scaleX
    val areaTopPx = area.top * page.height * scaleY
    val bitmap = createBitmap(tile.widthPx, tile.heightPx)
    try {
        bitmap.eraseColor(Color.WHITE)
        val matrix = Matrix().apply {
            postScale(scaleX, scaleY)
            postTranslate(-areaLeftPx - tile.leftPx, -areaTopPx - tile.topPx)
        }
        // vc213: both engines consume this one mapping. The built-in
        // engine takes the matrix+clip (the exact vc211 call); the
        // PDFium engine takes the equivalent offset form — the page
        // rendered at (scaleX x page.width) x (scaleY x page.height)
        // (the full target rendering of [area] plus the page area
        // around it at the same pixels-per-point) windowed at
        // -(areaLeftPx + tile.leftPx), -(areaTopPx + tile.topPx).
        page.renderTile(
            bitmap,
            Rect(0, 0, tile.widthPx, tile.heightPx),
            matrix,
            startX = (-areaLeftPx - tile.leftPx).toInt(),
            startY = (-areaTopPx - tile.topPx).toInt(),
            drawSizeX = (page.width * scaleX).toInt().coerceAtLeast(1),
            drawSizeY = (page.height * scaleY).toInt().coerceAtLeast(1)
        )
    } catch (t: Throwable) {
        bitmap.recycle()
        throw t
    }
    return PdfTileBitmap(
        bitmap = bitmap,
        bounds = pdfTileBounds(area, targetWidth, targetHeight, tile)
    )
}

private const val TARGET_WIDTH = PDF_BASE_RENDER_WIDTH
private const val PLACEHOLDER_RATIO = 0.7f

// vc188 Note 11: the rendered-page cache bounds (see BoundedLruCache).
// ~8 pages covers the visible window plus scroll-back in both directions.
// vc189 Note 11: the byte bound is 48 MB (was 64 MB) — the budget is
// split with the hi-res cache (64 MB) for a ~112 MB combined ceiling.
// vc206: the byte bound is 40 MB — the split is now with the tile
// ledger (52 MB, PdfViewportTiles.kt) for a 92 MB combined ceiling,
// and the page-count bound still covers the visible window plus
// scroll-back (an A4 base page is 6.6 MB, so 40 MB holds ~6).
private const val PDF_PAGE_CACHE_MAX_PAGES = 8
private const val PDF_PAGE_CACHE_MAX_BYTES = 40L * 1024 * 1024

/**
 * vc188 Note 11 — the aspect ratio an unrendered page's placeholder uses:
 * the page's real width/height once the dimensions pre-pass has read them,
 * falling back to the historical 0.7 guess only when the dimensions are
 * unknown or non-positive (pre-pass not finished yet, or a broken page).
 */
internal fun pdfPlaceholderRatio(pageWidth: Int, pageHeight: Int): Float =
    if (pageWidth > 0 && pageHeight > 0) {
        pageWidth.toFloat() / pageHeight.toFloat()
    } else {
        PLACEHOLDER_RATIO
    }

/** The outcome of one PDF gesture event: the new transform, and whether the transform spends the drag. */
internal data class PdfGestureStep(
    val scale: Float,
    val offset: Offset,
    val spendsDrag: Boolean
)

/**
 * vc202 — the document's content-space layout: every page's rect in
 * unscaled content coordinates. Pages are laid out at the viewport's
 * width (the fillMaxWidth posture every version of this viewer has
 * used), stacked with [spacingPx] between them under a [topPadPx]
 * head and a [bottomPadPx] tail. [lefts] is always 0 today (pages
 * are exactly content-wide) but is carried explicitly so the region
 * math never assumes it.
 */
internal data class PdfContentLayout(
    val contentWidth: Int,
    val contentHeight: Int,
    val lefts: List<Int>,
    val tops: List<Int>,
    val widths: List<Int>,
    val heights: List<Int>
)

internal fun pdfContentLayout(
    pageSizes: List<IntSize>,
    contentWidth: Int,
    topPadPx: Int,
    spacingPx: Int,
    bottomPadPx: Int
): PdfContentLayout {
    val lefts = ArrayList<Int>(pageSizes.size)
    val tops = ArrayList<Int>(pageSizes.size)
    val widths = ArrayList<Int>(pageSizes.size)
    val heights = ArrayList<Int>(pageSizes.size)
    var y = topPadPx
    pageSizes.forEachIndexed { index, size ->
        val height = if (size.width > 0 && size.height > 0 && contentWidth > 0) {
            (contentWidth.toLong() * size.height / size.width).toInt().coerceAtLeast(1)
        } else {
            // Degenerate dimensions: fall back to the placeholder
            // ratio so the page still owns a sane rect.
            (contentWidth / pdfPlaceholderRatio(0, 0)).toInt().coerceAtLeast(1)
        }
        lefts += 0
        tops += y
        widths += contentWidth
        heights += height
        y += height
        if (index != pageSizes.lastIndex) y += spacingPx
    }
    return PdfContentLayout(
        contentWidth = contentWidth,
        contentHeight = y + bottomPadPx,
        lefts = lefts,
        tops = tops,
        widths = widths,
        heights = heights
    )
}

/**
 * vc202 — clamp a content-space [offset] (the translation of the
 * content's origin in viewport pixels) so the scaled content always
 * covers the viewport on any axis where it is larger, and is
 * CENTRED on any axis where it is smaller. This is the "page can
 * never be lost" contract stated as one function: for every scale,
 * every reachable offset keeps the viewport intersecting the
 * content, and an axis whose content fits cannot drift at all.
 * Replaces vc188's clampPdfOffset, whose bound was exact only for a
 * viewport-sized layer scaled about its centre — the old model,
 * where the LazyColumn underneath owned a second, unclamped scroll
 * offset that could (and did) carry the page away.
 */
internal fun pdfClampViewportOffset(
    target: Offset,
    scale: Float,
    contentSize: IntSize,
    viewport: IntSize
): Offset {
    if (scale <= 0f || viewport.width <= 0 || viewport.height <= 0) return Offset.Zero
    fun clampAxis(targetAxis: Float, contentAxis: Int, viewportAxis: Int): Float {
        val scaled = contentAxis * scale
        return if (scaled <= viewportAxis) {
            (viewportAxis - scaled) / 2f
        } else {
            targetAxis.coerceIn(viewportAxis - scaled, 0f)
        }
    }
    return Offset(
        x = clampAxis(target.x, contentSize.width, viewport.width),
        y = clampAxis(target.y, contentSize.height, viewport.height)
    )
}

/**
 * vc202 — the anchored offset for a scale change: the content point
 * under [anchor] (a viewport-space point, normally the pinch
 * centroid or the double-tap point) is the same content point after
 * the change, plus [pan]. This is the fixed-point equation the whole
 * viewer's feel rests on: content = (anchor - offset) / scale
 * before, anchor - content * newScale + pan after.
 */
internal fun pdfAnchoredOffset(
    offset: Offset,
    scale: Float,
    newScale: Float,
    anchor: Offset,
    pan: Offset
): Offset {
    if (scale <= 0f) return offset + pan
    val ratio = newScale / scale
    return Offset(
        x = anchor.x - (anchor.x - offset.x) * ratio + pan.x,
        y = anchor.y - (anchor.y - offset.y) * ratio + pan.y
    )
}

/**
 * vc202 — one step of the PDF gesture handler, as a pure function
 * (the handler in PdfPreview only collects events and applies a
 * step whose [PdfGestureStep.spendsDrag] is true).
 *
 * The step, in order:
 *  - a pointer-count TRANSITION event (a finger landing or leaving)
 *    contributes no zoom and no pan and spends nothing (vc188,
 *    kept: on the 2→1 transition calculatePan reports the
 *    centroid's teleport to the remaining finger as a pan);
 *  - the event's zoom passes through [pdfEventZoom] (vc201 raw
 *    ratios, kept) into [pdfZoomTarget]'s 1..6 range;
 *  - the new offset is [pdfAnchoredOffset] about the event's
 *    centroid — the content under the fingers stays under the
 *    fingers, at every scale, in both axes, because pan and zoom
 *    live in ONE content-space offset now (the old model split
 *    vertical motion between this offset and the LazyColumn's
 *    scroll, so the anchor only held while the column sat still);
 *  - the offset is clamped by [pdfClampViewportOffset] against the
 *    CONTENT bounds.
 *
 * The spend rule is vc186 A8 in the new coordinates: two or more
 * pointers, or a drag the transform really moves with — a
 * horizontal scale-1 swipe (X locked, content exactly
 * viewport-wide) and a drag already clamped at the document edge
 * spend nothing and escape to the pager.
 */
internal fun pdfViewportStep(
    scale: Float,
    offset: Offset,
    event: PinchEvent,
    viewport: IntSize,
    contentSize: IntSize
): PdfGestureStep {
    if (event.pressedCount != event.prevPressedCount) {
        return PdfGestureStep(scale = scale, offset = offset, spendsDrag = false)
    }
    val zoom = pdfEventZoom(event.zoom)
    val target = pdfZoomTarget(scale, zoom)
    val moved = pdfClampViewportOffset(
        pdfAnchoredOffset(offset, scale, target, event.centroid, event.pan),
        target,
        contentSize,
        viewport
    )
    // vc225 (round 26): a step spends the drag only if the EVENT
    // ITSELF carries motion (a real pan or zoom request) and the
    // step actually applies some of it. The old test —
    // `moved != offset` alone — is an exact float comparison on
    // an offset recomputed through a divide/multiply round trip
    // (pdfAnchoredOffset): at any scale != 1 the recomputation
    // differs from the stored offset by float noise on EVERY
    // event, so every zero-pan move event of a stationary hold
    // was "spent" and consumed by the gesture loop. A real
    // finger's hold is full of such micro-move events, and the
    // first consumed one aborts the selection layer's
    // awaitLongPressOrCancellation (foundation
    // DragGestureDetector: any consumed change before the
    // timeout cancels the long-press) — text selection at zoom
    // was dead for real fingers, not just in tests (UiAutomator
    // hold-drag evidence, report 160). At scale 1 the round
    // trip is exact, which is why 100% always worked. A
    // stationary event (pan == 0, zoom == 1) now never spends,
    // at any scale; real pans and pinches spend exactly as
    // before.
    val requestsMotion = event.pan != Offset.Zero || event.zoom != 1f
    val spendsDrag = event.pressedCount >= 2 ||
        (requestsMotion && (moved != offset || target != scale) &&
            (target > 1f || event.pressedCount == 1))
    return PdfGestureStep(scale = target, offset = moved, spendsDrag = spendsDrag)
}

/**
 * vc202 — the pages whose content rects intersect the visible
 * window, widened by [overscan] pages on each side. The visible
 * window in content coordinates is the viewport mapped back through
 * the transform: [(-offset)/scale, (viewport - offset)/scale].
 */
internal fun pdfVisiblePageIndices(
    layout: PdfContentLayout,
    scale: Float,
    offset: Offset,
    viewport: IntSize,
    overscan: Int
): List<Int> {
    if (scale <= 0f || viewport.width <= 0 || viewport.height <= 0) return emptyList()
    val visibleTop = (-offset.y / scale).toInt()
    val visibleBottom = ((viewport.height - offset.y) / scale).toInt()
    val first = layout.tops.indexOfLast { it <= visibleTop }
        .let { if (it < 0) 0 else it }
    val last = layout.tops.indexOfFirst { it >= visibleBottom }
        .let { if (it < 0) layout.tops.lastIndex else (it - 1).coerceAtLeast(first) }
    val from = (first - overscan).coerceAtLeast(0)
    val to = (last + overscan).coerceAtMost(layout.tops.lastIndex)
    return (from..to).toList()
}

/**
 * vc202 — the region of one page that is on screen, as page
 * fractions quantized to half-page steps (the same quantization
 * contract as [pdfVisibleRegion], so region cache keys stay stable
 * across small pans), computed in the viewport model's coordinates:
 * screen = offset + scale * content. Degenerate inputs yield the
 * full page.
 */
internal fun pdfVisibleRegionViewport(
    viewport: IntSize,
    scale: Float,
    offset: Offset,
    pageLeft: Int,
    pageTop: Int,
    pageWidth: Int,
    pageHeight: Int
): PdfRegionSpec {
    val full = PdfRegionSpec(0f, 0f, 1f, 1f)
    if (scale <= 0f || viewport.width <= 0 || viewport.height <= 0 ||
        pageWidth <= 0 || pageHeight <= 0
    ) {
        return full
    }
    val visibleLeft = -offset.x / scale
    val visibleRight = (viewport.width - offset.x) / scale
    val visibleTop = -offset.y / scale
    val visibleBottom = (viewport.height - offset.y) / scale
    var left = ((visibleLeft - pageLeft) / pageWidth).coerceIn(0f, 1f)
    var right = ((visibleRight - pageLeft) / pageWidth).coerceIn(0f, 1f)
    var top = ((visibleTop - pageTop) / pageHeight).coerceIn(0f, 1f)
    var bottom = ((visibleBottom - pageTop) / pageHeight).coerceIn(0f, 1f)
    left = floor(left * 2f) / 2f
    top = floor(top * 2f) / 2f
    right = ceil(right * 2f) / 2f
    bottom = ceil(bottom * 2f) / 2f
    if (right <= left) {
        if (right < 1f) right += 0.5f else left -= 0.5f
    }
    if (bottom <= top) {
        if (bottom < 1f) bottom += 0.5f else top -= 0.5f
    }
    return PdfRegionSpec(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f)
    )
}

/** The scale one pinch step lands on, clamped to the viewer's range. */
internal fun pdfZoomTarget(currentScale: Float, zoomChange: Float): Float =
    (currentScale * zoomChange).coerceIn(1f, MAX_SCALE)

/**
 * vc201 — the zoom ratio ONE pinch event spends: the raw
 * `calculateZoom()` ratio, sanitized only against degenerate values.
 *
 * vc200 Item 4 put two guards here (a log-space deadband and a 1.5x
 * per-event clamp), and his vc200 field test showed the cost: HUGE
 * zoom lag, the page trailing the fingers. The mechanism, proven from
 * how `calculateZoom()` is defined: each event's ratio is measured
 * against the PREVIOUS DELIVERED event's span, so an increment a
 * guard drops is gone permanently — the next event's ratio starts
 * from the new span and never repays it. A pinch's slow phases (the
 * start, the end, a deliberate careful zoom on a book page) produce
 * per-event ratios of ~0.1–0.3% at 60–120 delivered events a second —
 * exactly the deadband's range — so a large share of the fingers'
 * travel was discarded and the view stopped short and late. The
 * clamp bit the same way whenever the main thread was loaded and
 * Android coalesced touch samples into fewer, larger events: under
 * load the zoom fell further behind, which is when he felt it most.
 *
 * Both guards are therefore REMOVED. What the guards were protecting
 * against is covered elsewhere, without taxing genuine travel:
 *  - the first-event span inflation and the land/lift teleports are
 *    transition events, no-ops since vc188 (pressedCount guard in
 *    [pdfViewportStep]);
 *  - symmetric span jitter under raw accumulation is a bounded
 *    random walk around the true scale, not the vc194 race (that
 *    race was the transition artefacts above);
 *  - the lift-off span plunge in the last two-finger event is held
 *    back by [PdfStepHoldback] and discarded at the transition, so
 *    release still cannot move the view — exactly, not boundedly.
 *
 * Only a degenerate ratio (zero/negative — a broken span report)
 * still spends nothing instead of poisoning the scale.
 */
internal fun pdfEventZoom(rawZoom: Float): Float {
    if (rawZoom <= 0f) return 1f
    return rawZoom
}

/**
 * vc201 — the one-event holdback the PDF gesture handler applies its
 * steps through. A computed step is not applied when it is computed;
 * it is applied when the NEXT non-transition event arrives (that
 * event's arrival proves the step was genuine finger travel, and the
 * next step is then computed from the held step's absolute result,
 * so the composition is exact). A transition event (a finger landing
 * or leaving) or the end of the gesture discards the held step
 * unapplied.
 *
 * This is what lets [pdfEventZoom] spend raw ratios safely: the one
 * event whose ratio cannot be trusted is the last two-finger event
 * before a lift-off, whose measured span can plunge as the leaving
 * finger's contact patch collapses (the vc194 release snap). vc200
 * bounded that event with a per-event clamp — and bounded every
 * genuine fast event with it. The holdback instead identifies the
 * event by its position (it is the one immediately followed by a
 * transition or by the gesture's end) and drops exactly it. Cost: a
 * fixed one-event latency (one delivered event, ~a frame) instead of
 * a cumulative travel loss — the transform still follows the fingers
 * step for step, and release itself now changes nothing at all.
 */
internal class PdfStepHoldback {
    /** The held step, computed but not yet applied. */
    var pending: PdfGestureStep? = null
        private set

    /** Hold [step]; returns the previously held step, now safe to apply. */
    fun rotate(step: PdfGestureStep): PdfGestureStep? {
        val released = pending
        pending = step
        return released
    }

    /** Drop the held step unapplied (transition event / gesture end). */
    fun discard() {
        pending = null
    }
}

/**
 * vc202 — the double-tap zoom cycle's next level: the three-level
 * cycle modern viewers document (min -> mid -> max -> min; a scale
 * sitting between two levels goes to the NEXT level up, so a
 * pinch-zoomed 3x double-taps to max, not back to 1). Levels are
 * this viewer's own: min 1, mid [DOUBLE_TAP_SCALE], max [MAX_SCALE].
 */
internal fun pdfDoubleTapTarget(currentScale: Float): Float = when {
    currentScale < DOUBLE_TAP_SCALE -> DOUBLE_TAP_SCALE
    currentScale < MAX_SCALE -> MAX_SCALE
    else -> 1f
}

private const val MAX_SCALE = 6f

/** vc202: fling starts only above this release velocity (px/s). */
private const val PDF_FLING_MIN_VELOCITY = 50f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val ZOOM_ANIMATION_MS = 250


/**
 * vc240 item 15: clamp a pill's offset so the whole pill stays inside
 * the viewport; a pill wider than the viewport pins to the start edge.
 */
internal fun pdfPillClamp(offsetPx: Int, pillPx: Int, viewportPx: Int): Int =
    offsetPx.coerceIn(0, maxOf(0, viewportPx - pillPx))
