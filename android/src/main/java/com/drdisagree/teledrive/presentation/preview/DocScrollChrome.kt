package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.components.scrollbarScrollOffsetForThumb
import com.drdisagree.teledrive.presentation.components.scrollbarThumbGeometry
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_go_to_bottom
import com.drdisagree.teledrive.resources.preview_go_to_top
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/**
 * vc260 slice C — document scroll chrome shared by the three
 * document routes (Files pager, in-archive overlay, local viewer):
 * go-to-top/bottom actions registered by the settled document page
 * into its host's top bar, and the fraction-based draggable
 * scrollbar for the transform surfaces (DocZoom, PDF) and the
 * large-text list, whose scroll positions are not a ScrollableState
 * the shared DesktopVerticalScrollbar can read.
 *
 * Registration follows the archiveBackHandler pattern: the host
 * holds the current actions in state and the settled page registers
 * its own, unregistering on dispose. Unregister is identity-checked
 * so an outgoing page disposing after its successor registered can
 * never clear the successor's buttons (the pager neighbour race).
 * Only Pdf / PlainText settled pages register — HTML is frozen and
 * registers nothing, media/archive-list pages register nothing.
 */
class DocGoToActions(
    val goToTop: () -> Unit,
    val goToBottom: () -> Unit
)

class DocGoToRegistrar(
    private val onRegister: (DocGoToActions) -> Unit,
    private val onUnregister: (DocGoToActions) -> Unit
) {
    fun register(actions: DocGoToActions) = onRegister(actions)
    fun unregister(actions: DocGoToActions) = onUnregister(actions)
}

/** Host-side registrar bound to a state holder (archiveBackHandler shape). */
fun docGoToRegistrar(
    current: () -> DocGoToActions?,
    set: (DocGoToActions?) -> Unit
): DocGoToRegistrar = DocGoToRegistrar(
    onRegister = { set(it) },
    onUnregister = { if (current() === it) set(null) }
)

/** The two top-bar buttons, in the bar's empty action space. */
@Composable
internal fun DocGoToButtons(actions: DocGoToActions) {
    IconButton(onClick = actions.goToTop) {
        Icon(
            Icons.Filled.KeyboardArrowUp,
            contentDescription = stringResource(Res.string.preview_go_to_top)
        )
    }
    IconButton(onClick = actions.goToBottom) {
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(Res.string.preview_go_to_bottom)
        )
    }
}

private val DOC_SCROLLBAR_TRACK_WIDTH = 28.dp
private val DOC_SCROLLBAR_THUMB_WIDTH = 6.dp
private val DOC_SCROLLBAR_MIN_THUMB = 48.dp

/**
 * Fraction-based draggable scrollbar over scaled content: the
 * caller reports the scaled [contentSizePx], the visible band
 * [viewportSizePx] (viewport minus header/bottom insets) and the
 * current [scrollOffsetPx] from the document top; dragging reports
 * the target scroll offset through [onScrollOffsetChange], which
 * the caller lands through its own clamp (DocZoom / PDF / lazy
 * list). Thumb geometry is the shared [scrollbarThumbGeometry] the
 * list scrollbar uses, so size/position/drag maths cannot drift
 * between lists and documents. The track is inset below the
 * header and above the bottom chrome (nav + zoom pill) by
 * [topInsetPx]/[bottomInsetPx]. Drag-only like the list bar: a
 * plain tap on the track steals nothing; starting a drag on the
 * track jumps the thumb to the finger. [onDragStart] cancels the
 * surface's fling so the drag never fights it.
 */
@Composable
internal fun FractionVerticalScrollbar(
    contentSizePx: Float,
    viewportSizePx: Float,
    scrollOffsetPx: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
    onDragStart: () -> Unit,
    onScrollOffsetChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var trackHeightPx by remember { mutableStateOf(0) }
    val topPad = with(density) { topInsetPx.coerceAtLeast(0f).toDp() }
    val bottomPad = with(density) { bottomInsetPx.coerceAtLeast(0f).toDp() }
    if (trackHeightPx == 0) {
        Box(
            modifier = modifier
                .width(DOC_SCROLLBAR_TRACK_WIDTH)
                .fillMaxHeight()
                .padding(top = topPad, bottom = bottomPad)
                .onSizeChanged { trackHeightPx = it.height }
        )
        return
    }
    val minThumbPx = with(density) { DOC_SCROLLBAR_MIN_THUMB.toPx() }
    val geometry = scrollbarThumbGeometry(
        contentSize = contentSizePx.roundToInt(),
        viewportSize = viewportSizePx.roundToInt(),
        scrollOffset = scrollOffsetPx.roundToInt(),
        minThumbFraction = (minThumbPx / trackHeightPx).coerceIn(0f, 1f)
    )
    if (!geometry.visible) return
    val thumbHeightPx = geometry.sizeFraction * trackHeightPx
    val thumbTopPx = geometry.offsetFraction * trackHeightPx
    var dragging by remember { mutableStateOf(false) }
    // The drag callbacks below capture these through updated-state
    // holders: pointerInput does not restart on a pan/scroll frame,
    // so a plain capture would grab against a stale thumb position
    // (the DesktopScrollbars.android recompute-at-grab lesson).
    val currentThumbTopPx by rememberUpdatedState(thumbTopPx)
    val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)
    val currentSizeFraction by rememberUpdatedState(geometry.sizeFraction)
    val currentContentSizePx by rememberUpdatedState(contentSizePx)
    val currentViewportSizePx by rememberUpdatedState(viewportSizePx)
    val currentOnScrollOffsetChange by rememberUpdatedState(onScrollOffsetChange)
    val currentOnDragStart by rememberUpdatedState(onDragStart)

    fun scrollToThumbTop(desiredTopPx: Float) {
        val target = scrollbarScrollOffsetForThumb(
            thumbOffsetFraction = desiredTopPx / trackHeightPx,
            sizeFraction = currentSizeFraction,
            contentSize = currentContentSizePx.roundToInt(),
            viewportSize = currentViewportSizePx.roundToInt()
        )
        currentOnScrollOffsetChange(target)
    }

    Box(
        modifier = modifier
            .width(DOC_SCROLLBAR_TRACK_WIDTH)
            .fillMaxHeight()
            .padding(top = topPad, bottom = bottomPad)
            .onSizeChanged { trackHeightPx = it.height }
            .testTag("doc-scrollbar")
            .pointerInput(trackHeightPx) {
                var grabDeltaPx = 0f
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        currentOnDragStart()
                        val top = currentThumbTopPx
                        val height = currentThumbHeightPx
                        grabDeltaPx = if (offset.y in (top - minThumbPx / 2)..
                            (top + height + minThumbPx / 2)
                        ) {
                            offset.y - top
                        } else {
                            scrollToThumbTop(offset.y - height / 2)
                            height / 2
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
                .width(DOC_SCROLLBAR_THUMB_WIDTH)
                .height(with(density) { thumbHeightPx.toDp() })
                .background(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (dragging) 0.85f else 0.45f
                    ),
                    shape = RoundedCornerShape(DOC_SCROLLBAR_THUMB_WIDTH / 2)
                )
        )
    }
}
