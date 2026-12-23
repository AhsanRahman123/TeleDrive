package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Draggable scrollbar on every platform. Desktop renders the Compose
 * mouse bar; Android (vc258) renders a touch-draggable thumb — before
 * vc258 the Android actual was a no-op, so phone lists had no bar to
 * grab at all (Pranto's ask: "everywhere there should be a scroll bar
 * he can touch and drag"). [onUserDragStart] lets a surface react to
 * a thumb grab (lyrics pauses auto-follow while dragging).
 */
@Composable
expect fun DesktopVerticalScrollbar(
    state: ScrollableState,
    modifier: Modifier = Modifier,
    onUserDragStart: (() -> Unit)? = null
)

@Composable
expect fun DesktopHorizontalScrollbar(
    state: ScrollableState,
    modifier: Modifier = Modifier,
    onUserDragStart: (() -> Unit)? = null
)

/** vc258: pure scrollbar thumb geometry, host-tested at 10 and 10,000 items. */
data class ScrollbarThumbGeometry(
    val visible: Boolean,
    /** Thumb size as a fraction of the track, 0..1. */
    val sizeFraction: Float,
    /** Thumb start as a fraction of the track, 0..1-sizeFraction. */
    val offsetFraction: Float
)

/**
 * Thumb for [contentSize]/[viewportSize]/[scrollOffset] (pixels, as
 * ScrollIndicatorState reports). Hidden when the content fits the
 * viewport (empty/short lists show nothing). The thumb never shrinks
 * below [minThumbFraction] of the track, so a 10,000-item list still
 * has a grabbable thumb.
 */
fun scrollbarThumbGeometry(
    contentSize: Int,
    viewportSize: Int,
    scrollOffset: Int,
    minThumbFraction: Float = 0.08f
): ScrollbarThumbGeometry {
    if (contentSize <= 0 || viewportSize <= 0 || contentSize <= viewportSize) {
        return ScrollbarThumbGeometry(false, 1f, 0f)
    }
    val sizeFraction = (viewportSize.toFloat() / contentSize)
        .coerceIn(minThumbFraction.coerceIn(0f, 1f), 1f)
    val maxOffset = (contentSize - viewportSize).toFloat()
    val progress = (scrollOffset / maxOffset).coerceIn(0f, 1f)
    return ScrollbarThumbGeometry(
        visible = true,
        sizeFraction = sizeFraction,
        offsetFraction = progress * (1f - sizeFraction)
    )
}

/**
 * Inverse mapping for dragging: the scroll offset (pixels) that puts
 * the thumb's start at [thumbOffsetFraction] of the track.
 */
fun scrollbarScrollOffsetForThumb(
    thumbOffsetFraction: Float,
    sizeFraction: Float,
    contentSize: Int,
    viewportSize: Int
): Float {
    val maxOffset = (contentSize - viewportSize).coerceAtLeast(0).toFloat()
    val travel = (1f - sizeFraction).coerceAtLeast(0.0001f)
    val progress = (thumbOffsetFraction / travel).coerceIn(0f, 1f)
    return progress * maxOffset
}


/** Wrap any vertical scrollable so the desktop mouse scrollbar is always available. */
@Composable
fun DesktopVerticalScrollContainer(
    state: ScrollableState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier) {
        content()
        DesktopVerticalScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
        )
    }
}

/** Wrap any horizontal scrollable so the desktop mouse scrollbar is always available. */
@Composable
fun DesktopHorizontalScrollContainer(
    state: ScrollableState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier) {
        content()
        DesktopHorizontalScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        )
    }
}
