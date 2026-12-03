package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.animation.core.VectorConverter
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_page_number
import com.drdisagree.teledrive.resources.preview_pdf_open_failed
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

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
 */
@Composable
fun PdfPreview(path: String, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // vc186 A7: plain snapshot state, not Animatable. The gesture handler
    // writes these directly (no coroutine launched per pointer event, no
    // MutatorMutex contention between competing snapTo calls), and they are
    // read only inside the LazyColumn's graphicsLayer lambda below, so a
    // pinch frame invalidates the draw phase only — the same transform-only
    // update path the image viewer's zoom uses. The old code launched two
    // coroutines per transform event to snapTo Animatable values.
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    // vc200 Item 4: true while a two-pointer gesture is in flight in
    // the transform handler below; the LazyColumn's scroll is locked
    // for exactly that window (see pdfGestureStep's doc).
    var pinchActive by remember(path) { mutableStateOf(false) }
    var viewport by remember(path) { mutableStateOf(IntSize.Zero) }
    val rendererState = remember(path) { mutableStateOf<PdfRenderer?>(null) }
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
    val pageCache = remember(path) {
        BoundedLruCache<PdfPageKey, RenderedPage>(
            maxBytes = PDF_PAGE_CACHE_MAX_BYTES,
            maxPages = PDF_PAGE_CACHE_MAX_PAGES,
            sizeOf = { it.bitmap.byteCount.toLong() },
            onEvict = { it.bitmap.recycle() },
            isPinnedKey = { it in displayedKeys }
        )
    }
    DisposableEffect(pageCache) {
        onDispose { pageCache.clear() }
    }
    // vc189 Note 11: the hi-res cache for settled-zoom re-renders,
    // split from the base cache above (3 entries / 64 MB).
    // vc191 Note 9: an entry is now a tile set (PdfTiles.kt); its size
    // is the tiles' total and eviction recycles every tile.
    val hiResCache = remember(path) {
        BoundedLruCache<PdfPageKey, PdfHiResEntry>(
            maxBytes = PDF_HIRES_CACHE_MAX_BYTES,
            maxPages = PDF_HIRES_CACHE_MAX_ENTRIES,
            sizeOf = { entry -> entry.tiles.sumOf { it.bitmap.byteCount.toLong() } },
            onEvict = { entry -> entry.tiles.forEach { it.bitmap.recycle() } },
            isPinnedKey = { it in displayedKeys }
        )
    }
    DisposableEffect(hiResCache) {
        onDispose { hiResCache.clear() }
    }
    // vc189 Note 11: the last settled zoom the detector published;
    // bucket 0 (with no pages) means "show base renders".
    var settled by remember(path) {
        mutableStateOf(PdfSettledZoom(bucketTenths = 0, regions = emptyMap()))
    }

    val openFailedMessage = stringResource(Res.string.preview_pdf_open_failed)
    DisposableEffect(path) {
        try {
            val descriptor = ParcelFileDescriptor.open(
                File(path),
                ParcelFileDescriptor.MODE_READ_ONLY
            )
            rendererState.value = PdfRenderer(descriptor)
        } catch (_: Exception) {
            error.value = openFailedMessage
        }
        onDispose {
            runCatching { rendererState.value?.close() }
            rendererState.value = null
        }
    }

    error.value?.let {
        ErrorState(message = it, modifier = modifier)
        return
    }
    val renderer = rendererState.value ?: run {
        LoadingState(modifier = modifier)
        return
    }

    // vc188 Note 11 (cold scroll): page dimensions are read in one cheap
    // mutex-guarded pass at open (openPage + width/height only, NO
    // rendering), so an unrendered page's placeholder can use the page's
    // real aspect ratio instead of the fixed 0.7 guess. With the guess,
    // every page resized when its bitmap landed and the LazyColumn shifts
    // above the viewport ate the user's first swipes.
    val pageSizes by produceState<List<IntSize>?>(initialValue = null, renderer) {
        value = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                runCatching {
                    List(renderer.pageCount) { index ->
                        renderer.openPage(index).use { page ->
                            IntSize(page.width, page.height)
                        }
                    }
                }.getOrNull()
            }
        }
    }

    // vc189 Note 11: settle detector. While a pinch or scroll is in
    // motion this only resets its own timer (collectLatest cancels the
    // pending delay on every emission) — zero renders are triggered in
    // motion, so the gesture path stays bit-for-bit the vc188 one. Only
    // after scale/offset/scroll have all been quiet for
    // PDF_SETTLE_DELAY_MS does it publish the settled bucket plus, per
    // visible page, the visible-region spec for pages whose hi-res plan
    // exceeds the full-page cap.
    LaunchedEffect(path) {
        // vc201: pinchActive is part of the observed signals and a
        // publication additionally requires it to still be false after
        // the delay. Before vc201 the detector measured only STATE
        // quiet (scale/offset/scroll unchanged for the delay) — and a
        // transform the vc200 filters had frozen mid-gesture (deadband
        // eating the motion, offset clamped at an edge) counted as
        // "settled" while the fingers were still down, so a heavy
        // tiled hi-res render could start mid-pinch, saturate the
        // device into the next gesture, and swap stale-bucket tiles
        // in under a moving layer (the ghosting in his recording).
        // Now a gesture start cancels any pending publication, and
        // the quiet window only begins when the gesture has ended.
        snapshotFlow { Triple(scale, offset, listState.isScrollInProgress) to pinchActive }
            .collectLatest { (_, gestureActive) ->
                delay(PDF_SETTLE_DELAY_MS)
                if (gestureActive || pinchActive) return@collectLatest
                val bucket = pdfZoomBucketTenths(scale)
                val regions: Map<Int, PdfRegionSpec?> = if (bucket <= 0) {
                    emptyMap()
                } else {
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.associate { item ->
                        val pointSize = pageSizes?.getOrNull(item.index)
                        val plan = pointSize?.let {
                            pdfHiResPlan(it.width, it.height, bucket)
                        }
                        item.index to if (plan?.kind == PdfRenderKind.VISIBLE_REGION) {
                            pdfVisibleRegion(
                                viewportWidth = info.viewportSize.width,
                                viewportHeight = info.viewportSize.height,
                                scale = scale,
                                offsetX = offset.x,
                                offsetY = offset.y,
                                // LazyListItemInfo exposes only main-axis
                                // values: offset/size are single Ints (the
                                // item's top / height in this LazyColumn).
                                // Pages are fillMaxWidth, so the item's left
                                // is 0 and its width is the viewport width.
                                itemLeft = 0,
                                itemTop = item.offset,
                                itemWidth = info.viewportSize.width,
                                itemHeight = item.size
                            )
                        } else {
                            null
                        }
                    }
                }
                val next = PdfSettledZoom(bucketTenths = bucket, regions = regions)
                if (next != settled) settled = next
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewport = it }
            .pointerInput(path) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val zoomedIn = scale > 1f
                        val target = if (zoomedIn) 1f else DOUBLE_TAP_SCALE
                        val focus = if (zoomedIn) {
                            Offset.Zero
                        } else {
                            clampPdfOffset(
                                Offset(
                                    (viewport.width / 2f - tapOffset.x) * (target - 1f),
                                    (viewport.height / 2f - tapOffset.y) * (target - 1f)
                                ),
                                target,
                                viewport
                            )
                        }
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
            // vc186 A8: NOT detectTransformGestures. That detector consumes
            // every position change once past touch slop — including a plain
            // single-finger horizontal swipe at scale 1, where the pan it
            // reports is discarded (offset stays Zero). The pager's swipe was
            // eaten here and the viewer was trapped on the PDF page. This
            // handler consumes a change only when the transform actually
            // spends it:
            //  - two or more pointers (a real pinch), or
            //  - zoomed in past 1x and the zoom/pan really moves the layer
            //    (a pan already clamped at the page edge does NOT consume,
            //    so a swipe at the edge still escapes to the pager).
            // Anything else is left unconsumed for the LazyColumn (vertical
            // page scroll) and the pager (horizontal file switching), exactly
            // like the text viewer's pinch handler.
            // vc188 Note 11: an event whose pressed-pointer count changed
            // (a finger landing/leaving) is a transition event — it is
            // spent by nobody and falls through like an unspent drag. On
            // the 2→1 transition the centroid teleports to the remaining
            // finger, and feeding that teleport to calculatePan slammed
            // the offset into its clamp in one step: the "sticky pan".
            .pointerInput(path) {
                awaitEachGesture {
                    // vc200 Item 4: Initial pass. Pointer events travel
                    // root-to-leaf in the Initial pass and leaf-to-root
                    // in the Main pass, and the LazyColumn's scrollable
                    // spends drags in the Main pass — so in the old
                    // Main-pass handler the column had ALREADY scrolled
                    // (moving the content under the layer) before this
                    // handler could consume a pinch event, which broke
                    // the anchor formula's fixed point and built up the
                    // scroll velocity whose release fling snapped the
                    // view. In the Initial pass a spent pinch event is
                    // consumed before the column ever sees it; an
                    // unspent event is left unconsumed and reaches the
                    // column / pager exactly as before (A8 arbitration).
                    awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    // vc188 Note 11: the step math (transition guard,
                    // centroid anchoring, clamp, A8 spend rule) is the pure
                    // pdfGestureStep below; this loop only collects events
                    // and applies a step the transform actually spends.
                    var prevPressedCount = 0
                    // vc201: steps are applied through the one-event
                    // holdback (PdfStepHoldback) — a step lands when
                    // the next non-transition event releases it; a
                    // transition or the gesture's end discards the
                    // held step, so the lift-off artefact event can
                    // never move the view and no genuine travel is
                    // taxed (the vc200 deadband/clamp did both badly).
                    val holdback = PdfStepHoldback()
                    try {
                    var event = awaitPointerEvent(PointerEventPass.Initial)
                    while (event.changes.any { it.pressed }) {
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) pinchActive = true
                        if (pressed.size != prevPressedCount) {
                            // Transition event: spent by nobody (the
                            // vc188 guard inside pdfGestureStep agrees)
                            // — and whatever step was held was computed
                            // from the artefact-prone event right before
                            // this transition, so it is discarded
                            // unapplied instead of released.
                            holdback.discard()
                        } else {
                            val rawCentroid = event.calculateCentroid(useCurrent = true)
                            val centroid = if (rawCentroid.isSpecified) {
                                rawCentroid
                            } else {
                                Offset(viewport.width / 2f, viewport.height / 2f)
                            }
                            // The step is computed from the held
                            // step's absolute result when one is held
                            // (that IS the state it will land on), so
                            // holding a step changes WHEN it applies,
                            // never WHAT the stream composes to.
                            val held = holdback.pending
                            val step = pdfGestureStep(
                                scale = held?.scale ?: scale,
                                offset = held?.offset ?: offset,
                                event = PinchEvent(
                                    pressedCount = pressed.size,
                                    prevPressedCount = prevPressedCount,
                                    zoom = event.calculateZoom(),
                                    pan = event.calculatePan(),
                                    centroid = centroid
                                ),
                                viewport = viewport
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
                        // Even on cancellation (pager arbitration stole
                        // the gesture) the scroll lock must not stick.
                        pinchActive = false
                    }
                }
            }
    ) {
        LazyColumn(
            state = listState,
            // vc200 Item 4: no column scroll while a pinch is active —
            // the scroll is what moved content under the layer mid-pinch
            // (broken anchor) and what flung the page away on release.
            userScrollEnabled = !pinchActive,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentPadding = WindowInsets.systemBars
                .asPaddingValues()
                .add(top = PreviewTopBarHeight + 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(count = renderer.pageCount, key = { it }) { pageIndex ->
                PdfPage(
                    renderer = renderer,
                    renderMutex = renderMutex,
                    pageCache = pageCache,
                    hiResCache = hiResCache,
                    displayedKeys = displayedKeys,
                    knownSize = pageSizes?.getOrNull(pageIndex),
                    pageIndex = pageIndex,
                    settledBucketTenths = if (pageIndex in settled.regions) {
                        settled.bucketTenths
                    } else {
                        0
                    },
                    settledRegion = settled.regions[pageIndex],
                    onJumpToPage = { target ->
                        scope.launch { listState.animateScrollToItem(target) }
                    }
                )
            }
        }
    }
}

@Composable
private fun PdfPage(
    renderer: PdfRenderer,
    renderMutex: Mutex,
    pageCache: BoundedLruCache<PdfPageKey, RenderedPage>,
    hiResCache: BoundedLruCache<PdfPageKey, PdfHiResEntry>,
    displayedKeys: MutableSet<PdfPageKey>,
    knownSize: IntSize?,
    pageIndex: Int,
    settledBucketTenths: Int,
    settledRegion: PdfRegionSpec?,
    onJumpToPage: (Int) -> Unit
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
            value = withContext(Dispatchers.IO) {
                renderMutex.withLock {
                    runCatching {
                        renderer.openPage(pageIndex).use { page ->
                            val scale = TARGET_WIDTH.toFloat() / page.width
                            val bitmap = createBitmap(
                                TARGET_WIDTH,
                                (page.height * scale).toInt().coerceAtLeast(1)
                            )
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            RenderedPage(bitmap, linksOf(page))
                        }
                    }.getOrNull()
                }
            }
            value?.let { pageCache.put(baseKey, it) }
        }
    }

    // vc189 Note 11: the settled-zoom hi-res render for this page. The
    // base render above is NEVER cleared while this runs — the Image
    // below keeps showing the base bitmap (same aspect ratio, zero
    // layout shift) and the hi-res bitmap replaces it in a single
    // recomposition when ready. A result whose bucket/region is no
    // longer the settled one is recycled immediately, never cached,
    // never shown. Links are not re-extracted: they are stored as page
    // fractions, so the base render's list is reused as-is.
    val currentBucket = rememberUpdatedState(settledBucketTenths)
    val currentRegion = rememberUpdatedState(settledRegion)
    // Keyed on the renderer too: a new PDF must not inherit a hi-res
    // entry whose bitmap the old PDF's cache clear() just recycled.
    var hiRes by remember(pageIndex, renderer) { mutableStateOf<PdfHiResEntry?>(null) }
    // vc191 Note 9: the cache key of the entry currently displayed, so
    // it can be pinned (below) for exactly as long as it is on screen.
    var hiResKey by remember(pageIndex, renderer) { mutableStateOf<PdfPageKey?>(null) }
    DisposableEffect(hiResKey) {
        val key = hiResKey
        if (key != null) displayedKeys += key
        onDispose { if (key != null) displayedKeys -= key }
    }
    LaunchedEffect(settledBucketTenths, settledRegion, rendered) {
        if (settledBucketTenths <= 0 || rendered == null) {
            hiRes = null
            hiResKey = null
            return@LaunchedEffect
        }
        val key = PdfPageKey(
            pageIndex = pageIndex,
            bucketTenths = settledBucketTenths,
            regionKey = settledRegion?.let(::pdfRegionKey) ?: -1
        )
        hiResCache.get(key)?.let {
            hiRes = it
            hiResKey = key
            return@LaunchedEffect
        }
        val entry = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                // vc191 Note 9: the staleness gate runs INSIDE the
                // mutex, before any allocation. A render queued behind
                // another page's render that a newer settle has since
                // superseded returns here without rendering — vc189
                // rendered it in full (up to ~92 MB) and discarded it
                // afterwards, which is the pile-up behind the lag and
                // the OOM crash. Renders stay serialized on this one
                // mutex, so at most one render is ever in flight.
                if (!pdfRenderIsCurrent(key, currentBucket.value, currentRegion.value)) {
                    null
                } else {
                    runCatching {
                        renderer.openPage(pageIndex).use { page ->
                            renderSettledTiles(page, settledBucketTenths, settledRegion)
                        }
                    }.getOrNull()
                }
            }
        }
        if (entry != null &&
            pdfRenderIsCurrent(key, currentBucket.value, currentRegion.value)
        ) {
            // Publish BEFORE the cache put: the put may evict, and
            // what composition shows must already be the new entry
            // (its key is pinned above as soon as hiResKey lands).
            hiRes = entry
            hiResKey = key
            hiResCache.put(key, entry)
        } else {
            entry?.tiles?.forEach { it.bitmap.recycle() }
        }
    }

    val page = rendered
    if (page == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(
                    pdfPlaceholderRatio(knownSize?.width ?: 0, knownSize?.height ?: 0)
                )
        )
        return
    }

    val ratio = page.bitmap.width.toFloat() / page.bitmap.height
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
    ) {
        // vc189 Note 11: the displayed bitmap is the settled hi-res
        // render when one is ready, the base render otherwise — one
        // recomposition swap, never a blank. A region render covers
        // only its part of the page, so the base render stays
        // underneath it and the region is laid over its fraction of
        // the page box.
        // vc191 Note 9: the hi-res render is a TILE SET (PdfTiles.kt).
        // Exactly one settled entry is composited at a time — [hiRes]
        // is a single state value swapped atomically — and each tile
        // is laid over its own page-fraction rect (PdfTileBitmap.bounds),
        // the tiles partitioning the page (full-page entry) or the
        // region (region entry, base underneath) with no overlap.
        val hi = hiRes
        if (hi != null && hi.region != null) {
            Image(
                bitmap = page.bitmap.asImageBitmap(),
                contentDescription = stringResource(Res.string.preview_page_number, pageIndex + 1),
                modifier = Modifier.fillMaxSize()
            )
        }
        if (hi == null) {
            Image(
                bitmap = page.bitmap.asImageBitmap(),
                contentDescription = stringResource(Res.string.preview_page_number, pageIndex + 1),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            hi.tiles.forEachIndexed { index, tile ->
                Image(
                    bitmap = tile.bitmap.asImageBitmap(),
                    contentDescription = if (index == 0 && hi.region == null) {
                        stringResource(Res.string.preview_page_number, pageIndex + 1)
                    } else {
                        null
                    },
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
 */
internal data class PdfHiResEntry(val tiles: List<PdfTileBitmap>, val region: PdfRegionSpec?)

/**
 * vc189 Note 11 — render one page at a settled bucket, beside the base
 * render path (same mutex, same white background, same render mode).
 * Full-page plans render the whole page at bucket width; region plans
 * render only the visible region at the same pixels-per-point, via a
 * matrix that maps page points into the region bitmap — the on-screen
 * region is native-resolution even though the full page would exceed
 * the pixel cap.
 *
 * vc191 Note 9 — the SAME target area at the SAME pixels-per-point is
 * now rendered as a grid of tiles (pdfTileGrid, each ≤ 2048 px per
 * side) instead of one bitmap. The per-tile matrix is the vc189
 * matrix composed with the tile's offset inside the target area, so
 * the settled pixels are identical in scale and content to vc189's;
 * only the bitmap granularity changed. For region renders the scale
 * is derived from the (possibly cap-shrunk) target size itself, so
 * the matrix and the bitmap size can never disagree.
 */
private fun renderSettledTiles(
    page: PdfRenderer.Page,
    bucketTenths: Int,
    region: PdfRegionSpec?
): PdfHiResEntry {
    val area: PdfRegionSpec
    val targetWidth: Int
    val targetHeight: Int
    val plan = pdfHiResPlan(page.width, page.height, bucketTenths)
    if (region == null && plan.kind == PdfRenderKind.FULL_PAGE) {
        targetWidth = plan.renderWidth
        targetHeight = plan.renderHeight
        area = PdfRegionSpec(0f, 0f, 1f, 1f)
    } else {
        // Region render — also the fallback when the plan is a region
        // plan but no region was published (a settle that fired before
        // the page-size pre-pass landed): the whole page is rendered
        // as the "region" at the capped size instead of attempting
        // the uncapped virtual full-page size (vc189 tried exactly
        // that as one bitmap). The next settle re-renders properly.
        area = region ?: PdfRegionSpec(0f, 0f, 1f, 1f)
        val size = pdfRegionRenderSizePx(page.width, page.height, bucketTenths, area)
        targetWidth = size.first
        targetHeight = size.second
    }
    // Points -> target pixels. For a full-page render this is exactly
    // vc189's pdfRenderWidthPx(bucket) / page.width; for a region it is
    // the same value whenever the region size was not cap-shrunk.
    val scaleX = targetWidth / ((area.right - area.left) * page.width)
    val scaleY = targetHeight / ((area.bottom - area.top) * page.height)
    val areaLeftPx = area.left * page.width * scaleX
    val areaTopPx = area.top * page.height * scaleY
    val tiles = mutableListOf<PdfTileBitmap>()
    try {
        for (tile in pdfTileGrid(targetWidth, targetHeight)) {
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
    return PdfHiResEntry(tiles = tiles, region = region)
}

private const val TARGET_WIDTH = PDF_BASE_RENDER_WIDTH
private const val PLACEHOLDER_RATIO = 0.7f

// vc188 Note 11: the rendered-page cache bounds (see BoundedLruCache).
// ~8 pages covers the visible window plus scroll-back in both directions.
// vc189 Note 11: the byte bound is 48 MB (was 64 MB) — the budget is
// split with the hi-res cache (64 MB) for a ~112 MB combined ceiling.
private const val PDF_PAGE_CACHE_MAX_PAGES = 8
private const val PDF_PAGE_CACHE_MAX_BYTES = 48L * 1024 * 1024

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
 * vc188 Note 11 — one step of the PDF gesture handler, as a pure function
 * (the handler in PdfPreview only collects events and applies a step whose
 * [PdfGestureStep.spendsDrag] is true).
 *
 * Two changes over the vc186 A8 inline math, both upstream of the spend
 * rule so the A8 arbitration shape is untouched:
 *  - a pointer-count TRANSITION event (a finger landing or leaving,
 *    pressedCount != prevPressedCount) contributes no zoom and no pan and
 *    spends nothing. On the 2→1 transition calculatePan reports the
 *    centroid's teleport to the remaining finger as a pan; adding it
 *    slammed the offset into its clamp in one step — the sticky pan.
 *  - the pan is CENTROID-ANCHORED via [anchoredPanOffset] (the same
 *    fixed-point formula as the text pinch, and the same equation the
 *    double-tap handler below already uses), then clamped by the
 *    unchanged [clampPdfOffset]. Before this, pinch scaled about the
 *    LazyColumn's centre and the content drifted from the fingers.
 *
 * The spend rule itself is vc186 A8 verbatim: two or more pointers, or a
 * zoomed drag the transform really moves with — a scale-1 swipe and a pan
 * already clamped at the edge spend nothing and escape to the pager.
 *
 * vc200 Item 4: the event's zoom passes through [pdfEventZoom] first,
 * and the anchor formula's fixed point is stated in LAYER
 * space: it holds only while the layer's content does not move under
 * the layer mid-gesture. The LazyColumn's own scroll does exactly
 * that, so the handler now runs in the Initial pointer pass (it sees
 * — and, when the step spends, consumes — each event before the
 * column's Main-pass scrollable can spend it) and locks the column's
 * scroll while a pinch is active; with the column still, the layer
 * point under the centroid is the content point under the centroid
 * and the anchor holds. The column's scroll/fling was also the
 * off-screen path: [clampPdfOffset]'s bound is exact for the layer
 * (the layer IS viewport-sized; its overflow at scale s is
 * viewport x (s-1)/2 per axis regardless of how tall the column's
 * content is), but the column itself could scroll/fling the zoomed
 * page away underneath the clamped layer.
 */
internal fun pdfGestureStep(
    scale: Float,
    offset: Offset,
    event: PinchEvent,
    viewport: IntSize
): PdfGestureStep {
    if (event.pressedCount != event.prevPressedCount) {
        return PdfGestureStep(scale = scale, offset = offset, spendsDrag = false)
    }
    val zoom = pdfEventZoom(event.zoom)
    val target = pdfZoomTarget(scale, zoom)
    val moved = if (target > 1f) {
        val appliedZoom = if (scale > 0f) target / scale else 1f
        val centre = Offset(viewport.width / 2f, viewport.height / 2f)
        clampPdfOffset(
            anchoredPanOffset(offset, event.centroid, centre, appliedZoom, event.pan),
            target,
            viewport
        )
    } else {
        Offset.Zero
    }
    val spendsDrag = event.pressedCount >= 2 ||
        (target > 1f && (zoom != 1f || moved != offset))
    return PdfGestureStep(scale = target, offset = moved, spendsDrag = spendsDrag)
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
 *    [pdfGestureStep]);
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

internal fun clampPdfOffset(target: Offset, scale: Float, viewport: IntSize): Offset {
    // At (or below) 1x the layer cannot pan at all — return exact zero
    // (a computed -0.0f bound would also fail Offset equality).
    if (scale <= 1f) return Offset.Zero
    val maxX = viewport.width * (scale - 1f) / 2f
    val maxY = viewport.height * (scale - 1f) / 2f
    return Offset(
        x = target.x.coerceIn(-maxX, maxX),
        y = target.y.coerceIn(-maxY, maxY)
    )
}

private const val MAX_SCALE = 6f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val ZOOM_ANIMATION_MS = 250
