package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.common.plainTextViewerStyle
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.LocalSelectableNodeTag
import com.drdisagree.teledrive.presentation.common.LocalSelectableTextHost
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.presentation.common.SelectableSeparator
import com.drdisagree.teledrive.presentation.common.markdownPlainText
import com.drdisagree.teledrive.presentation.common.rememberSelectableTextNode
import com.drdisagree.teledrive.presentation.common.scaledBy
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_truncated_download_view
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource

/**
 * vc209 (1b) — the large-text renderer. Used ONLY when [isLargeText] says
 * the content is large; small text keeps the exact pre-vc209 single-Text
 * path in the callers, untouched.
 *
 * How it removes the vc208 Death-4 ANR (frozen spinner, ~24 s main-thread
 * block on a 1.1 MB log):
 *  - the split into chunks runs on [Dispatchers.Default], never on the
 *    main thread — while it runs, a spinner is shown and, because the
 *    main thread is free, the spinner actually animates;
 *  - the chunks render in a [LazyColumn], so Compose only composes and
 *    measures the chunks around the viewport. The first frame costs one
 *    ~8 K-char chunk's text layout instead of the whole document's, and
 *    scrolling lays out one bounded chunk at a time — no single
 *    main-thread pass is proportional to the document size anymore.
 *
 * vc238 items 14/15:
 *  - a pill/pinch font-size change preserves the first visible chunk
 *    and the fraction scrolled into it, instead of jumping (the list
 *    kept a pixel offset into a chunk whose height had changed);
 *  - selection is the app-owned controller (DocSelection.kt), same
 *    as the small document: tap empty anywhere clears, handles are
 *    constant-size, the pill is Copy / Select all only, and Select
 *    all copies the WHOLE document (exact source for TXT, rendered
 *    plain text for MD) — never just the chunk the selection started
 *    in under a "Select all" label. The truncated notice is not a
 *    selectable node.
 *
 * [renderLinks] = false mirrors the in-archive overlay's plain `Text`
 * rendering (no link annotation there today either).
 */

/** Restore offset (px) keeping [fraction] of a chunk visible at its new height. */
fun largeTextRestoreOffsetPx(fraction: Float, newItemHeightPx: Int): Int =
    (fraction.coerceIn(0f, 1f) * newItemHeightPx).toInt()
        .coerceIn(0, maxOf(0, newItemHeightPx - 1))

/**
 * vc238 item 14: the large-text pill steps the same ladder as the
 * small document (first press after a pinch snaps to a rung, in+out
 * reverses), capped at the persisted font-scale range instead of
 * the transform total range.
 */
fun largeTextLadderTotal(currentScale: Float, zoomIn: Boolean): Float =
    docLadderTotal(currentScale, zoomIn)
        .coerceIn(TEXT_PREVIEW_SCALE_MIN, TEXT_PREVIEW_SCALE_MAX)

@Composable
fun LargeTextPreview(
    text: String,
    isMarkdown: Boolean,
    fileName: String = "",
    truncated: Boolean,
    textScale: Float,
    pinch: TextPinchModifiers,
    contentPadding: PaddingValues,
    onOpenUrl: (String) -> Unit,
    renderLinks: Boolean = true,
    // vc260 slice C: status + host bar over the viewport top and
    // navigation + zoom-pill clearance over the bottom — the
    // scrollbar track and selection pill live in that band. The
    // list's own contentPadding carries the same clearance for
    // the text itself (unscaled dp, so no DocZoom-style shrink).
    topInsetPx: Float = 0f,
    bottomInsetPx: Float = 0f,
    // vc260 slice C: settled-page go-to registration into the
    // host top bar (null = no buttons, e.g. a neighbour page).
    goToRegistrar: DocGoToRegistrar? = null,
    // vc265 document Find registration into the host toolbar
    // (null = no find button). Corpus: the chunk texts (rendered
    // plain text per chunk for Markdown).
    findRegistrar: DocFindRegistrar? = null,
    modifier: Modifier = Modifier
) {
    var chunks by remember(text) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(text) {
        chunks = withContext(Dispatchers.Default) { splitLargeText(text) }
    }
    val ready = chunks
    if (ready == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val plainStyle = plainTextViewerStyle(fileName, textScale)

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var scrollbarScrollJob by remember(text) { mutableStateOf<Job?>(null) }

    // vc260 slice C: go-to-top/bottom for the host top bar. Jumps
    // are instant scrollToItem (the list edge-controls pattern):
    // animating through a huge document would compose every chunk
    // on the way. Bottom lands on the true end, past the last
    // chunk's top, so the final lines clear nav + zoom pill via
    // the content padding.
    val lastItemIndex = ready.lastIndex + if (truncated) 1 else 0
    val goToActions = remember(listState, lastItemIndex, scope) {
        DocGoToActions(
            goToTop = {
                scrollbarScrollJob?.cancel()
                scope.launch { listState.scrollToItem(0, 0) }
            },
            goToBottom = {
                scrollbarScrollJob?.cancel()
                scope.launch {
                    if (lastItemIndex >= 0) {
                        listState.scrollToItem(lastItemIndex, 0)
                        listState.scroll { scrollBy(1_000_000f) }
                    }
                }
            }
        )
    }
    DisposableEffect(goToRegistrar, goToActions) {
        goToRegistrar?.register(goToActions)
        onDispose { goToRegistrar?.unregister(goToActions) }
    }

    // vc238 item 14: track the first visible chunk + fraction while
    // the scale is stable; on a scale change restore the same chunk
    // at the same fraction of its new height.
    var anchorIndex by remember(text) { mutableStateOf(0) }
    var anchorFraction by remember(text) { mutableStateOf(0f) }
    var anchorScale by remember(text) { mutableStateOf(textScale) }
    val currentScale by rememberUpdatedState(textScale)
    LaunchedEffect(listState, text) {
        snapshotFlow {
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                info?.size ?: 0
            )
        }.collectLatest { (index, offset, size) ->
            if (anchorScale == currentScale && size > 0) {
                anchorIndex = index
                anchorFraction = offset.toFloat() / size
            }
        }
    }
    LaunchedEffect(textScale, ready) {
        if (anchorScale != textScale) {
            // Let the re-layout at the new size land, then restore.
            withFrameNanos { }
            withFrameNanos { }
            val itemHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == anchorIndex }?.size
            if (itemHeight != null && itemHeight > 0) {
                listState.scrollToItem(
                    anchorIndex,
                    largeTextRestoreOffsetPx(anchorFraction, itemHeight)
                )
            } else {
                listState.scrollToItem(anchorIndex, 0)
            }
            anchorScale = textScale
        }
    }

    // vc238 item 15: own selection over the composed chunks; Select
    // all copies the whole document from the source string.
    val selection = remember(text) { DocSelectionController() }
    var rootCoordinates by remember(text) {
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
            nodeCoordinates.positionInRoot() - root.positionInRoot()
        }
    }
    selection.screenPointOf = { it }
    selection.contentScale = { 1f }
    selection.wholeDocumentText = {
        if (isMarkdown) markdownPlainText(text) else text
    }

    // vc265 document Find over the whole document, chunk-mapped:
    // the corpus is built off the main thread (a 10 MiB entry must
    // never block typing), matches carry their chunk, reveal
    // scrolls the chunk in then refines by the match's own top
    // once its nodes compose. Highlights resolve per chunk tag.
    val findController = remember(text) { DocFindController() }
    var findSegments by remember(text) {
        mutableStateOf<List<DocFindSegment>>(emptyList())
    }
    DisposableEffect(findRegistrar, findController) {
        findRegistrar?.register(findController)
        onDispose {
            findRegistrar?.unregister(findController)
            findController.close()
        }
    }
    LaunchedEffect(findController, text, ready, isMarkdown) {
        var matches: List<DocFindChunkCorpus.Located> = emptyList()
        var current = -1
        var searchJob: Job? = null
        var revealJob: Job? = null
        fun publish() {
            findSegments = matches.mapIndexed { index, located ->
                DocFindSegment(
                    located.chunkIndex,
                    located.localStart,
                    located.localEnd,
                    index == current
                )
            }
            findController.publish(matches.size, current)
        }
        fun reveal() {
            val located = matches.getOrNull(current) ?: return
            revealJob?.cancel()
            revealJob = scope.launch {
                listState.scrollToItem(located.chunkIndex, 0)
                withFrameNanos { }
                withFrameNanos { }
                val top = docFindSegmentContentTop(
                    selection,
                    DocFindSegment(
                        located.chunkIndex,
                        located.localStart,
                        located.localEnd,
                        true
                    )
                ) ?: return@launch
                val viewportHeight =
                    listState.layoutInfo.viewportSize.height.toFloat()
                val target = topInsetPx +
                    (viewportHeight - topInsetPx - bottomInsetPx) / 3f
                val delta = top - target
                if (delta != 0f) listState.scroll { scrollBy(delta) }
            }
        }
        fun search(query: String) {
            searchJob?.cancel()
            if (query.isBlank()) {
                matches = emptyList()
                current = -1
                publish()
                return
            }
            findController.publish(matches.size, current, searching = true)
            searchJob = scope.launch {
                val located = withContext(Dispatchers.Default) {
                    val chunkTexts = if (isMarkdown) {
                        ready.map { markdownPlainText(it) }
                    } else {
                        ready
                    }
                    val corpus = docFindChunkCorpus(chunkTexts)
                    docFindMatches(corpus.text, query)
                        .map { corpus.locate(it) }
                }
                matches = located
                current = if (located.isEmpty()) -1 else 0
                publish()
                reveal()
            }
        }
        findController.onQueryChanged = { search(it) }
        findController.onOpened = {
            if (findController.query.isNotBlank()) {
                search(findController.query)
            }
        }
        findController.onStep = { delta ->
            current = docFindStepIndex(current, matches.size, delta)
            publish()
            reveal()
        }
        findController.onClosed = {
            searchJob?.cancel()
            revealJob?.cancel()
            matches = emptyList()
            current = -1
            findSegments = emptyList()
            findController.publish(0, -1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { rootCoordinates = it }
            // Tap-empty-clears in the Final pass (chrome taps never clear).
            .docSelectionTapClear(selection) { it }
            .pointerInput(selection) {
                // One gesture owner, Initial pass, observe-first: a
                // scroll or pinch is never consumed; only a handle
                // drag, a long-press selection drag, and its extend
                // consume. A quick tap on empty space clears.
                awaitEachGesture {
                    val firstDown = awaitFirstDown(
                        requireUnconsumed = false,
                        PointerEventPass.Initial
                    )
                    val downPosition = firstDown.position
                    val downTime = firstDown.uptimeMillis
                    // A press on the Copy / Select-all pill is chrome.
                    val chromeOwned = selection.isOnPill(downPosition)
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
                    var selectionOwned = false
                    var yielded = false
                    var maxPressed = 1
                    var lastTime = downTime
                    // Same shape as PdfPreview's nextEvent(): the
                    // long-press timeout raced against the next event
                    // inside a local AwaitPointerEventScope extension.
                    suspend fun AwaitPointerEventScope.nextEvent(): PointerEvent {
                        val remaining = viewConfiguration.longPressTimeoutMillis -
                            (lastTime - downTime)
                        if (selectionOwned || handleDrag != null ||
                            yielded || chromeOwned || maxPressed > 1 ||
                            remaining <= 0
                        ) {
                            return awaitPointerEvent(PointerEventPass.Initial)
                        }
                        val ev = withTimeoutOrNull(remaining) {
                            awaitPointerEvent(PointerEventPass.Initial)
                        }
                        if (ev != null) return ev
                        // Stationary long-press: own selection.
                        if (!selection.selectWordAt(downPosition)) {
                            selection.clear()
                        }
                        selectionOwned = true
                        return awaitPointerEvent(PointerEventPass.Initial)
                    }
                    while (true) {
                        val event = nextEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size > maxPressed) maxPressed = pressed.size
                        lastTime = maxOf(
                            lastTime,
                            event.changes.maxOfOrNull { it.uptimeMillis } ?: lastTime
                        )
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            selectionOwned = false
                            handleDrag = null
                            yielded = true
                            selection.hideMagnifier()
                            continue
                        }
                        val position = pressed.first().position
                        when {
                            chromeOwned && pressed.size == 1 -> Unit
                            handleDrag != null -> {
                                selection.moveHandle(handleDrag == true, position)
                                event.changes.forEach { it.consume() }
                            }
                            selectionOwned -> {
                                selection.extendTo(position)
                                event.changes.forEach { it.consume() }
                            }
                            (position - downPosition).getDistance() >
                                viewConfiguration.touchSlop -> yielded = true
                        }
                    }
                    selection.hideMagnifier()
                    // Tap-empty-clears: Final-pass observer above.
                }
            }
    ) {
        CompositionLocalProvider(LocalSelectableTextHost provides selection) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(pinch.input)
                    .then(pinch.transform),
                contentPadding = contentPadding
            ) {
                itemsIndexed(ready) { chunkIndex, chunk ->
                  CompositionLocalProvider(
                    LocalSelectableNodeTag provides chunkIndex
                  ) {
                    when {
                        isMarkdown -> MarkdownText(
                            text = chunk,
                            textScale = textScale,
                            onOpenUrl = onOpenUrl
                        )
                        renderLinks -> SelectableSeparator("") {
                            LinkedText(
                                text = chunk,
                                style = plainStyle,
                                linkColor = linkColor,
                                onOpenUrl = onOpenUrl
                            )
                        }
                        else -> SelectableSeparator("") {
                            val (selectableModifier, onSelectableLayout) =
                                rememberSelectableTextNode(chunk)
                            Text(
                                text = chunk,
                                style = plainStyle,
                                modifier = selectableModifier,
                                onTextLayout = onSelectableLayout
                            )
                        }
                    }
                  }
                }
                if (truncated) {
                    item {
                        // Outside selection: never copied.
                        Text(
                            text = stringResource(
                                Res.string.preview_truncated_download_view
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        // vc260 slice C: fraction scrollbar (isolated below so
        // scroll frames recompose only the bar, not the chunks).
        LargeTextScrollbar(
            listState = listState,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx,
            modifier = Modifier.align(Alignment.CenterEnd)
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

/**
 * vc260 slice C: the large-text fraction scrollbar, reading the
 * list's own scroll indicator (content/viewport/offset px,
 * content padding included) in its own composition so a scroll
 * frame recomposes only the bar. Track below the header / above
 * nav + zoom pill; dragging scrolls by the exact delta through
 * the list's scroll mutex, which cancels any fling.
 */
@Composable
private fun LargeTextScrollbar(
    listState: androidx.compose.foundation.lazy.LazyListState,
    topInsetPx: Float,
    bottomInsetPx: Float,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var scrollJob by remember(listState) { mutableStateOf<Job?>(null) }
    val indicator = listState.scrollIndicatorState ?: return
    FractionVerticalScrollbar(
        // Shift both by the insets so the thumb fraction is of
        // the visible band; the scroll range is unchanged.
        contentSizePx = indicator.contentSize - topInsetPx - bottomInsetPx,
        viewportSizePx = indicator.viewportSize - topInsetPx - bottomInsetPx,
        scrollOffsetPx = indicator.scrollOffset.toFloat(),
        topInsetPx = topInsetPx,
        bottomInsetPx = bottomInsetPx,
        onDragStart = { scrollJob?.cancel() },
        onScrollOffsetChange = { target ->
            val current = listState.scrollIndicatorState
            if (current != null) {
                val delta = target - current.scrollOffset
                if (delta != 0f) {
                    scrollJob?.cancel()
                    scrollJob = scope.launch {
                        listState.scroll { scrollBy(delta) }
                    }
                }
            }
        },
        modifier = modifier
    )
}
