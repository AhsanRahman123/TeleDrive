package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * vc258: touch-draggable scrollbar thumb for Android (was a no-op).
 * One shared component behind every list that already carried the
 * desktop bar — Files, Gallery, category sections/Search, Trash,
 * Collections, Recent, Transfers, Settings lists, folder pickers —
 * plus the surfaces wired in this round (Backup, archive listings,
 * queue, lyrics, sheets).
 *
 * Behaviour: always visible while the content scrolls (discoverability
 * first — his ask is a bar he can touch), hidden cleanly when the
 * content fits. The touch track is 28 dp at the edge; the visible
 * thumb is a slim rounded bar inside it, at least 48 dp long, sized
 * and positioned by viewport/content. Dragging the thumb — or
 * starting a drag on the track, which first jumps the thumb to the
 * finger — fast-scrolls proportionally; normal swipe scrolling still
 * works and the thumb follows. Release stays where it was left.
 * Drag-only by design (guardian): a plain tap on the track does
 * nothing, so right-edge row taps/actions are never stolen.
 */

private val TRACK_WIDTH = 28.dp
private val THUMB_WIDTH = 6.dp
private val MIN_THUMB_LENGTH = 48.dp

@Composable
actual fun DesktopVerticalScrollbar(
    state: ScrollableState,
    modifier: Modifier,
    onUserDragStart: (() -> Unit)?
) {
    val indicator = state.scrollIndicatorState ?: return
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableStateOf(0) }
    if (trackHeightPx == 0) {
        Box(
            modifier = modifier
                .width(TRACK_WIDTH)
                .onSizeChanged { trackHeightPx = it.height }
        )
        return
    }
    val minThumbPx = with(density) { MIN_THUMB_LENGTH.toPx() }
    val geometry = scrollbarThumbGeometry(
        contentSize = indicator.contentSize,
        viewportSize = indicator.viewportSize,
        scrollOffset = indicator.scrollOffset,
        minThumbFraction = (minThumbPx / trackHeightPx).coerceIn(0f, 1f)
    )
    if (!geometry.visible) return
    val thumbHeightPx = geometry.sizeFraction * trackHeightPx
    val thumbTopPx = geometry.offsetFraction * trackHeightPx
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }

    fun scrollToThumbTop(desiredTopPx: Float) {
        val current = state.scrollIndicatorState ?: return
        val target = scrollbarScrollOffsetForThumb(
            thumbOffsetFraction = desiredTopPx / trackHeightPx,
            sizeFraction = geometry.sizeFraction,
            contentSize = current.contentSize,
            viewportSize = current.viewportSize
        )
        val delta = target - current.scrollOffset
        if (delta == 0f) return
        scrollJob?.cancel()
        scrollJob = scope.launch {
            state.scroll { scrollBy(delta) }
        }
    }

    Box(
        modifier = modifier
            .width(TRACK_WIDTH)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height }
            .testTag("draggable-scrollbar")
            .pointerInput(state, trackHeightPx) {
                var grabDeltaPx = 0f
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onUserDragStart?.invoke()
                        val current = state.scrollIndicatorState
                        val top = if (current != null) {
                            scrollbarThumbGeometry(
                                current.contentSize,
                                current.viewportSize,
                                current.scrollOffset,
                                (minThumbPx / trackHeightPx).coerceIn(0f, 1f)
                            ).offsetFraction * trackHeightPx
                        } else {
                            thumbTopPx
                        }
                        grabDeltaPx = if (offset.y in (top - minThumbPx / 2)..
                            (top + thumbHeightPx + minThumbPx / 2)
                        ) {
                            offset.y - top
                        } else {
                            val desiredTop = offset.y - thumbHeightPx / 2
                            scrollToThumbTop(desiredTop)
                            thumbHeightPx / 2
                        }
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        scrollToThumbTop(change.position.y - grabDeltaPx)
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                .width(THUMB_WIDTH)
                .height(with(density) { thumbHeightPx.toDp() })
                .background(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (dragging) 0.85f else 0.45f
                    ),
                    shape = RoundedCornerShape(THUMB_WIDTH / 2)
                )
        )
    }
}

@Composable
actual fun DesktopHorizontalScrollbar(
    state: ScrollableState,
    modifier: Modifier,
    onUserDragStart: (() -> Unit)?
) {
    val indicator = state.scrollIndicatorState ?: return
    val density = LocalDensity.current
    var trackWidthPx by remember { mutableStateOf(0) }
    if (trackWidthPx == 0) {
        Box(
            modifier = modifier
                .height(TRACK_WIDTH)
                .onSizeChanged { trackWidthPx = it.width }
        )
        return
    }
    val minThumbPx = with(density) { MIN_THUMB_LENGTH.toPx() }
    val geometry = scrollbarThumbGeometry(
        contentSize = indicator.contentSize,
        viewportSize = indicator.viewportSize,
        scrollOffset = indicator.scrollOffset,
        minThumbFraction = (minThumbPx / trackWidthPx).coerceIn(0f, 1f)
    )
    if (!geometry.visible) return
    val thumbWidthPx = geometry.sizeFraction * trackWidthPx
    val thumbLeftPx = geometry.offsetFraction * trackWidthPx
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }

    fun scrollToThumbLeft(desiredLeftPx: Float) {
        val current = state.scrollIndicatorState ?: return
        val target = scrollbarScrollOffsetForThumb(
            thumbOffsetFraction = desiredLeftPx / trackWidthPx,
            sizeFraction = geometry.sizeFraction,
            contentSize = current.contentSize,
            viewportSize = current.viewportSize
        )
        val delta = target - current.scrollOffset
        if (delta == 0f) return
        scrollJob?.cancel()
        scrollJob = scope.launch {
            state.scroll { scrollBy(delta) }
        }
    }

    Box(
        modifier = modifier
            .height(TRACK_WIDTH)
            .fillMaxWidth()
            .onSizeChanged { trackWidthPx = it.width }
            .testTag("draggable-scrollbar-horizontal")
            .pointerInput(state, trackWidthPx) {
                var grabDeltaPx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onUserDragStart?.invoke()
                        grabDeltaPx = if (offset.x in (thumbLeftPx - minThumbPx / 2)..
                            (thumbLeftPx + thumbWidthPx + minThumbPx / 2)
                        ) {
                            offset.x - thumbLeftPx
                        } else {
                            scrollToThumbLeft(offset.x - thumbWidthPx / 2)
                            thumbWidthPx / 2
                        }
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        scrollToThumbLeft(change.position.x - grabDeltaPx)
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(thumbLeftPx.roundToInt(), 0) }
                .height(THUMB_WIDTH)
                .width(with(density) { thumbWidthPx.toDp() })
                .background(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (dragging) 0.85f else 0.45f
                    ),
                    shape = RoundedCornerShape(THUMB_WIDTH / 2)
                )
        )
    }
}
