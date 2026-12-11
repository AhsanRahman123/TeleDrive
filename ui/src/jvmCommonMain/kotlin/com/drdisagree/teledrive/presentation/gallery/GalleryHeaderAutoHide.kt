package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * vc232 — Gallery header auto-hide, the exam-HTML header rule: scrolling
 * DOWN through the results slides the whole header stack (tabs, search,
 * filter chips, Advanced filters panel) away so the grid gets the full
 * screen; scrolling back UP slides it back; at the very top it is fully
 * shown.
 *
 * The header stays composed at all times — only its reported height and
 * placement animate — so filter choices, the advanced panel's expanded
 * state and text-field contents survive hide/show untouched.
 */
class GalleryHeaderAutoHideState(
    private val thresholdPx: Float,
    private val flingThresholdPxPerSec: Float = FLING_THRESHOLD_PX_PER_SEC
) {
    var visible by mutableStateOf(true)
        private set

    /**
     * True while the user is interacting with the header itself (typing
     * in the search box or a filter field, keyboard up). Scroll deltas
     * are ignored then, so the header is never hidden out from under him.
     */
    var interactionBlocked: Boolean = false

    private var accumulatedPx = 0f

    /**
     * One nested-scroll delta from the results grid/list. Negative
     * [deltaY] means scrolling down through the content (the same
     * convention FilesScreen's FAB connection uses), positive means
     * scrolling back up. Small jitter never flips the header: the delta
     * must accumulate past the threshold in one direction, and changing
     * direction resets the accumulator.
     */
    fun onScrollDelta(deltaY: Float) {
        if (interactionBlocked || deltaY == 0f) {
            accumulatedPx = 0f
            return
        }
        if (accumulatedPx != 0f && sign(deltaY) != sign(accumulatedPx)) {
            accumulatedPx = 0f
        }
        accumulatedPx += deltaY
        when {
            accumulatedPx <= -thresholdPx -> {
                visible = false
                accumulatedPx = 0f
            }
            accumulatedPx >= thresholdPx -> {
                visible = true
                accumulatedPx = 0f
            }
        }
    }

    /**
     * A fast flick travels far on little drag; the fling itself flips
     * the header so it still gets out of the way (or comes back).
     * Velocity sign follows the scroll: negative is scrolling down.
     */
    fun onFling(velocityY: Float) {
        if (interactionBlocked) return
        when {
            velocityY <= -flingThresholdPxPerSec -> visible = false
            velocityY >= flingThresholdPxPerSec -> visible = true
            else -> return
        }
        accumulatedPx = 0f
    }

    /** Top of the list, empty/loading content, or header focus. */
    fun show() {
        visible = true
        accumulatedPx = 0f
    }

    companion object {
        const val FLING_THRESHOLD_PX_PER_SEC = 1200f
    }
}

@Composable
fun rememberGalleryHeaderAutoHideState(): GalleryHeaderAutoHideState {
    val density = LocalDensity.current
    return remember {
        GalleryHeaderAutoHideState(
            thresholdPx = with(density) { HEADER_SCROLL_THRESHOLD.toPx() }
        )
    }
}

/**
 * Observes the results area's scrolling without consuming anything, so
 * pull-to-refresh, drag-select, pinch zoom and the grid's own scrolling
 * behave exactly as before.
 */
@Composable
fun rememberGalleryHeaderScrollConnection(
    state: GalleryHeaderAutoHideState
): NestedScrollConnection = remember(state) {
    object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            state.onScrollDelta(available.y)
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            state.onFling(available.y)
            return Velocity.Zero
        }
    }
}

/** At the very top of the results the header is always fully shown. */
@Composable
fun GalleryHeaderShowAtTopEffect(atTop: Boolean, state: GalleryHeaderAutoHideState) {
    LaunchedEffect(atTop) {
        if (atTop) state.show()
    }
}

/**
 * Slides [content] up out of its own space as one stack: the content is
 * measured at full height, the reported height is full × fraction, and
 * the content is placed shifted up by exactly the hidden part and
 * clipped. The grid below therefore grows smoothly in the same frames —
 * its top edge follows the header's bottom edge, with no jump, no
 * overlap beyond the slide itself, and no cut-off first row when the
 * header returns. At fraction 0 the header leaves the semantics tree
 * (invisible controls are not announced or tappable) while staying
 * composed, so its state is preserved.
 */
@Composable
fun GalleryAutoHideHeader(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val fraction by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = HEADER_SLIDE_DURATION_MS,
            easing = FastOutSlowInEasing
        ),
        label = "galleryHeaderSlide"
    )
    val slideModifier = Modifier
        .clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minHeight = 0))
            val reportedHeight = (placeable.height * fraction).roundToInt()
                .coerceIn(0, placeable.height)
            layout(placeable.width, reportedHeight) {
                placeable.placeRelative(0, -(placeable.height - reportedHeight))
            }
        }
        .then(
            if (fraction <= 0f) Modifier.clearAndSetSemantics { } else Modifier
        )
    Box(modifier = modifier.then(slideModifier)) {
        content()
    }
}

private val HEADER_SCROLL_THRESHOLD = 32.dp
private const val HEADER_SLIDE_DURATION_MS = 250
