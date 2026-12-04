package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_page_number
import com.drdisagree.teledrive.resources.preview_pdf_open_failed
import java.io.File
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
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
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
 */
@Composable
fun PdfPreview(path: String, modifier: Modifier = Modifier) {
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
    var viewport by remember(path) { mutableStateOf(IntSize.Zero) }
    val sessionState = remember(path) { mutableStateOf<PdfRendererSession?>(null) }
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
                bitmapBudget.release(page.bitmap.byteCount.toLong())
                page.bitmap.recycle()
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
    // orchestration effect (below) renders them, one map holds
    // them, and replacement publishes the new set and recycles the
    // old one in the same step — there is no eviction race against
    // composition and no pin registry for tile sets at all. Their
    // bytes live in the tile ledger (PdfTileSetLedger), separate
    // from the base budget: base (<=40 MB cache bound) + tiles
    // (<=52 MB ledger) stay under the old 96 MB claim combined.
    val tileLedger = remember(path) { PdfTileSetLedger() }
    var tileSets by remember(path) {
        mutableStateOf<Map<Int, PdfHiResEntry>>(emptyMap())
    }
    val tileSetsRef = rememberUpdatedState(tileSets)
    val releaseTileSet: (PdfHiResEntry) -> Unit = { entry ->
        tileLedger.release(entry.tiles.sumOf { it.bitmap.byteCount.toLong() })
        entry.tiles.forEach { it.bitmap.recycle() }
    }
    val releaseAllTileSets: () -> Unit = {
        val sets = tileSetsRef.value
        if (sets.isNotEmpty()) {
            tileSets = emptyMap()
            sets.values.forEach(releaseTileSet)
        }
    }
    // vc189 Note 11: the last settled zoom the detector published;
    // bucket 0 (with no pages) means "show base renders".
    var settled by remember(path) {
        mutableStateOf(PdfSettledZoom(bucketTenths = 0, regions = emptyMap()))
    }

    val openFailedMessage = stringResource(Res.string.preview_pdf_open_failed)
    DisposableEffect(path) {
        val session = try {
            val descriptor = ParcelFileDescriptor.open(
                File(path),
                ParcelFileDescriptor.MODE_READ_ONLY
            )
            PdfRendererSession(PdfRenderer(descriptor), renderMutex)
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
                pageCache.clear()
                releaseAllTileSets()
            }
            sessionState.value = null
        }
    }

    error.value?.let {
        ErrorState(message = it, modifier = modifier)
        return
    }
    val session = sessionState.value ?: run {
        LoadingState(modifier = modifier)
        return
    }
    val renderer = session.renderer

    // vc188 Note 11 (cold scroll): page dimensions are read in one cheap
    // mutex-guarded pass at open (openPage + width/height only, NO
    // rendering). vc202: these dimensions are now load-bearing for the
    // whole viewer — [pdfContentLayout] turns them into the document's
    // content-space page rects, and until they land the viewer shows
    // the loading state instead of placeholders (a page whose rect is
    // unknown cannot be placed in a zoomable viewport at all).
    val pageSizes by produceState<List<IntSize>?>(initialValue = null, renderer) {
        value = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                // vc206: a closed session (file switched away) never
                // touches the renderer — its close is queued behind
                // this same mutex.
                if (session.closed) {
                    null
                } else {
                    try {
                        List(renderer.pageCount) { index ->
                            renderer.openPage(index).use { page ->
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
    val topPadPx = with(density) { (PreviewTopBarHeight + 8.dp).toPx() }.toInt()
    val spacingPx = with(density) { 8.dp.toPx() }.toInt()
    val layout = if (pageSizes != null && viewport.width > 0) {
        pdfContentLayout(
            pageSizes = pageSizes!!,
            contentWidth = viewport.width,
            topPadPx = topPadPx,
            spacingPx = spacingPx,
            bottomPadPx = spacingPx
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

    // vc206: the settled tile orchestrator — the ONLY writer of
    // tileSets. For each page in the settled set it renders the
    // page's visible region at the settled bucket's pixels-per-point
    // (renderTilesForTarget, tiles <= PDF_VIEWPORT_TILE_MAX_DIM_PX),
    // sized by pdfViewportTileTargetSizePx (hard-capped per page)
    // and admitted by the tile ledger BEFORE allocating: sets that
    // are neither settled-visible nor currently composed are dropped
    // to make room; a set that still does not fit is simply not
    // rendered and the page keeps whatever it already shows — the
    // ceiling is never exceeded and nothing degrades into a bigger
    // allocation later. vc207: the vc206 step that then dropped the
    // page's OWN previous (displayed) set to force admission is
    // removed — a displayed render is never sacrificed for another
    // page's set (see pdfTileKeysDroppableForAdmission).
    // Publication is publish-or-recycle
    // exactly once under NonCancellable: a superseded or cancelled
    // render's tiles are recycled and its reservation released in
    // the same step, so the vc205-era paths where a cancelled
    // effect leaked its entry (or a stale entry was published into
    // a cleared cache) cannot recur. Renders stay serialized on the
    // one render mutex and check the session inside it, so a file
    // switch drains instead of racing (see closeDrained).
    val currentSettled = rememberUpdatedState(settled)
    LaunchedEffect(settled, layout, session) {
        if (settled.bucketTenths <= 0) {
            releaseAllTileSets()
            return@LaunchedEffect
        }
        val lay = layout ?: return@LaunchedEffect
        val sizes = pageSizes ?: return@LaunchedEffect
        for ((pageIndex, regionOrNull) in settled.regions) {
            val region = regionOrNull ?: continue
            val existing = tileSets[pageIndex]
            if (existing != null &&
                existing.bucketTenths == settled.bucketTenths &&
                existing.region == region
            ) {
                continue
            }
            sizes.getOrNull(pageIndex) ?: continue
            val target = pdfViewportTileTargetSizePx(
                pageContentWidthPx = lay.widths[pageIndex],
                pageContentHeightPx = lay.heights[pageIndex],
                scale = settled.bucketTenths / 10f,
                region = region
            )
            val bytes = pdfViewportTileSetBytes(target.first, target.second)
            var admitted = tileLedger.tryAcquire(bytes)
            if (!admitted) {
                // vc207: make room ONLY from sets that are neither
                // settled-visible nor currently composed (the
                // composition window below uses overscan = 1, wider
                // than the settle window's overscan = 0 — a page can
                // be on screen without being in settled.regions).
                // vc206 additionally dropped THIS page's own
                // displayed set and retried, which took a sharp page
                // back to the blurry base render until its set was
                // re-rendered — the sharp -> blurry -> sharp flicker
                // in his vc206 field report. That step is GONE: a
                // displayed set is never dropped for admission (see
                // pdfTileKeysDroppableForAdmission). If nothing
                // droppable frees enough room, this page keeps
                // whatever it already shows and a later settle
                // retries — the ceiling still never yields.
                val displayedPages = pdfVisiblePageIndices(
                    lay, scale, offset, currentViewport.value, overscan = 1
                ).toSet()
                val droppable = pdfTileKeysDroppableForAdmission(
                    heldKeys = tileSets.keys,
                    settledKeys = settled.regions.keys,
                    displayedKeys = displayedPages
                )
                if (droppable.isNotEmpty()) {
                    val dropped = tileSets.filterKeys { it in droppable }
                    tileSets = tileSets - droppable
                    dropped.values.forEach(releaseTileSet)
                    admitted = tileLedger.tryAcquire(bytes)
                }
            }
            if (!admitted) continue
            var entry: PdfHiResEntry? = null
            var cancelled: CancellationException? = null
            try {
                entry = withContext(Dispatchers.IO) {
                    renderMutex.withLock {
                        if (session.closed || currentSettled.value != settled) {
                            null
                        } else {
                            try {
                                renderer.openPage(pageIndex).use { page ->
                                    renderTilesForTarget(
                                        page, region, target.first, target.second
                                    )
                                }
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
                                null
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                cancelled = ce
            }
            withContext(NonCancellable) {
                val done = entry
                if (done != null && !session.closed &&
                    currentSettled.value == settled
                ) {
                    val old = tileSets[pageIndex]
                    tileSets = tileSets + (pageIndex to done.copy(
                        bucketTenths = settled.bucketTenths
                    ))
                    old?.let(releaseTileSet)
                } else if (done != null) {
                    releaseTileSet(done)
                } else {
                    tileLedger.release(bytes)
                }
            }
            if (cancelled != null) throw cancelled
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
            .pointerInput(path) {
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
            .pointerInput(path) {
                awaitEachGesture {
                    // vc200 Item 4: Initial pass, kept — a spent event
                    // is consumed before any other Main-pass consumer
                    // can move content under the transform.
                    awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    flingJob?.cancel()
                    gestureActive = true
                    var prevPressedCount = 0
                    // vc201: steps are applied through the one-event
                    // holdback (PdfStepHoldback) — a step lands when
                    // the next non-transition event releases it; a
                    // transition or the gesture's end discards the
                    // held step, so the lift-off artefact event can
                    // never move the view.
                    val holdback = PdfStepHoldback()
                    val velocityTracker = VelocityTracker()
                    try {
                        var event = awaitPointerEvent(PointerEventPass.Initial)
                        while (event.changes.any { it.pressed }) {
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size != prevPressedCount) {
                                holdback.discard()
                                velocityTracker.resetTracking()
                            } else {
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
                            prevPressedCount = pressed.size
                            event = awaitPointerEvent(PointerEventPass.Initial)
                        }
                    } finally {
                        gestureActive = false
                    }
                    // Fling: a released single-finger drag keeps its
                    // velocity as a decaying pan over the same clamped
                    // offset — the document's page motion at lift-off,
                    // with the content-bounds clamp applied per frame
                    // so the fling dies AT the edge, never past it.
                    val velocity = velocityTracker.calculateVelocity()
                    if (prevPressedCount == 1 &&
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
                renderer = renderer,
                session = session,
                renderMutex = renderMutex,
                bitmapBudget = bitmapBudget,
                pageCache = pageCache,
                displayedKeys = displayedKeys,
                knownSize = pageSizes?.getOrNull(pageIndex),
                pageIndex = pageIndex,
                tileEntry = tileSets[pageIndex],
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
    }
    }
    }
}

@Composable
private fun PdfPage(
    renderer: PdfRenderer,
    session: PdfRendererSession,
    renderMutex: Mutex,
    bitmapBudget: PdfBitmapBudget,
    pageCache: BoundedLruCache<PdfPageKey, RenderedPage>,
    displayedKeys: MutableSet<PdfPageKey>,
    knownSize: IntSize?,
    pageIndex: Int,
    tileEntry: PdfHiResEntry?,
    onJumpToPage: (Int) -> Unit,
    pageModifier: Modifier
) {
    val uriHandler = LocalUriHandler.current
    // vc188 Note 11: a cache hit (the page was rendered recently and has
    // not been evicted) skips the mutex render entirely — this is what
    // makes scroll-back warm. A miss renders as before and is then cached.
    // vc189 Note 11: the base render lives under the bucket-0 key.
    val baseKey = PdfPageKey(pageIndex, bucketTenths = 0)
    // vc191 Note 9: while this page is composed its base render is on
    // screen (or one recomposition away), so its key stays pinned —
    // the base cache can never recycle it from under the Image below.
    DisposableEffect(baseKey) {
        displayedKeys += baseKey
        onDispose { displayedKeys -= baseKey }
    }
    val rendered by produceState<RenderedPage?>(
        initialValue = pageCache.get(baseKey),
        renderer,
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
                                renderer.openPage(pageIndex).use { page ->
                                    renderBasePage(page, bitmapBudget) {
                                        pageCache.evictUnpinned()
                                    }
                                }
                            } catch (t: Throwable) {
                                if (t is CancellationException) throw t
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

    // vc206: the settled tile set for this page arrives as
    // [tileEntry] from the viewer's central orchestrator (see
    // PdfPreview) — this page no longer renders, caches or pins
    // hi-res tiles itself. The base render below is never cleared
    // while tiles are produced: the tiles swap over it in one
    // recomposition when the orchestrator publishes them.

    val page = rendered
    if (page == null) {
        // vc202: the parent viewport owns this page's rect (its size
        // comes from the dimensions pre-pass, not the bitmap), so an
        // unrendered page is simply its blank rect — no aspect-ratio
        // placeholder math, and no layout shift when the bitmap lands.
        Box(modifier = pageModifier)
        return
    }

    BoxWithConstraints(modifier = pageModifier) {
        // vc206: the base render is ALWAYS drawn (it carries the
        // page's content description and is the fallback everywhere
        // the tile region does not cover), and the tile set — the
        // visible region at native resolution — is laid over its
        // page-fraction rects on top of it. One state value
        // ([tileEntry]) swaps atomically, so a frame never shows a
        // half-replaced set.
        Image(
            bitmap = page.bitmap.asImageBitmap(),
            contentDescription = stringResource(Res.string.preview_page_number, pageIndex + 1),
            modifier = Modifier.fillMaxSize()
        )
        tileEntry?.tiles?.forEach { tile ->
            Image(
                bitmap = tile.bitmap.asImageBitmap(),
                contentDescription = null,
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
        page.links.forEach { link ->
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
    }
}

/**
 * The platform only exposes link rectangles from Android 15; older releases render without them
 * rather than ship a parser.
 */
private fun linksOf(page: PdfRenderer.Page): List<PdfLink> {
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

private fun RectF.toLink(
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
 * vc189 Note 11 — one settled-zoom hi-res render, covering the whole
 * page ([region] = null) or only the visible region. Kept as a small
 * holder beside PdfPreview instead of widening RenderedPage: links stay
 * with the base render, whose fractional rects overlay identically at
 * any render resolution.
 *
 * vc191 Note 9 — the render is a set of tiles ([tiles], partitioning
 * the covered area), never one giant bitmap.
 *
 * vc206 — [bucketTenths] records the settled bucket the set was
 * rendered for, so the orchestrator can tell a current set from a
 * stale one without a separate key registry.
 */
internal data class PdfHiResEntry(
    val tiles: List<PdfTileBitmap>,
    val region: PdfRegionSpec?,
    val bucketTenths: Int = 0
)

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
 */
private class PdfRendererSession(
    val renderer: PdfRenderer,
    private val renderMutex: Mutex
) {
    @Volatile
    var closed: Boolean = false
        private set

    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun closeDrained(onDrained: () -> Unit) {
        if (closed) return
        closed = true
        closeScope.launch {
            renderMutex.withLock {
                runCatching { renderer.close() }
            }
            onDrained()
        }
    }
}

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
    page: PdfRenderer.Page,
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
        page.render(created, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return RenderedPage(created, linksOf(page))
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
 * before this runs), as a grid of tiles of at most
 * [PDF_VIEWPORT_TILE_MAX_DIM_PX] per side. The per-tile matrix maps
 * page points into the tile's share of the target — the vc189
 * matrix composed with the tile offset — so the region is rendered
 * at exactly the target's pixels-per-point: native resolution for
 * the settled zoom, never an upscale of a smaller bitmap and never
 * a downscale of a bigger one. A failed tile recycles the tiles
 * already rendered and throws; the caller owns the reservation.
 */
private fun renderTilesForTarget(
    page: PdfRenderer.Page,
    area: PdfRegionSpec,
    targetWidth: Int,
    targetHeight: Int
): PdfHiResEntry {
    val scaleX = targetWidth / ((area.right - area.left) * page.width)
    val scaleY = targetHeight / ((area.bottom - area.top) * page.height)
    val areaLeftPx = area.left * page.width * scaleX
    val areaTopPx = area.top * page.height * scaleY
    val tiles = mutableListOf<PdfTileBitmap>()
    try {
        for (tile in pdfTileGrid(targetWidth, targetHeight, PDF_VIEWPORT_TILE_MAX_DIM_PX)) {
            val bitmap = createBitmap(tile.widthPx, tile.heightPx)
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply {
                postScale(scaleX, scaleY)
                postTranslate(-areaLeftPx - tile.leftPx, -areaTopPx - tile.topPx)
            }
            page.render(
                bitmap,
                Rect(0, 0, tile.widthPx, tile.heightPx),
                matrix,
                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
            )
            tiles += PdfTileBitmap(
                bitmap = bitmap,
                bounds = pdfTileBounds(area, targetWidth, targetHeight, tile)
            )
        }
    } catch (t: Throwable) {
        // A failed tile must not leak the ones already rendered.
        tiles.forEach { it.bitmap.recycle() }
        throw t
    }
    return PdfHiResEntry(tiles = tiles, region = area)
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
    val spendsDrag = event.pressedCount >= 2 ||
        (moved != offset && (target > 1f || event.pressedCount == 1))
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
