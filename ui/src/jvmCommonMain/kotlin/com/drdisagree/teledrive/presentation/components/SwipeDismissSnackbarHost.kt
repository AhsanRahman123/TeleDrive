package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * vc231: every message card in the app can be swiped away.
 *
 * Material3's [SnackbarHost] has no swipe-to-dismiss: a card with no
 * action ("Added to favorites", "Removed from favorites", "Link
 * copied", …) sat on screen for its whole timeout covering whatever
 * was under it, and the user had no way to move it. This host renders
 * the same Material3 [Snackbar] — same words, same action button,
 * same dismiss ✕ — inside a horizontal-drag wrapper: the card follows
 * the finger (fading as it goes) and dismisses on release past
 * [SWIPE_DISMISS_FRACTION] of its width, or on a fast fling in the
 * drag direction. A short drag snaps back and the card stays until
 * its timeout, exactly as before.
 */
@Composable
fun SwipeDismissSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        SwipeDismissSnackbar(data)
    }
}

@Composable
private fun SwipeDismissSnackbar(data: SnackbarData) {
    Box(modifier = Modifier.swipeToDismissHorizontal { data.dismiss() }) {
        Snackbar(snackbarData = data)
    }
}

/**
 * Horizontal swipe-to-dismiss for a transient message card: drag
 * follows the finger, release past the threshold (or a fast fling)
 * calls [onDismiss], anything shorter snaps back. Shared by the
 * snackbar host above and the PDF viewer's no-text pill.
 */
@Composable
fun Modifier.swipeToDismissHorizontal(onDismiss: () -> Unit): Modifier {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val currentOnDismiss = rememberUpdatedState(onDismiss)
    val velocityTracker = remember { VelocityTracker() }
    return this
        .offset { IntOffset(offsetX.roundToInt(), 0) }
        .graphicsLayer {
            alpha = if (widthPx > 0) {
                1f - (abs(offsetX) / widthPx).coerceIn(0f, 1f) * 0.5f
            } else {
                1f
            }
        }
        .onSizeChanged { widthPx = it.width }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { velocityTracker.resetTracking() },
                onDragEnd = {
                    val velocity = velocityTracker.calculateVelocity().x
                    if (snackbarSwipeShouldDismiss(offsetX, widthPx, velocity)) {
                        currentOnDismiss.value()
                    } else {
                        offsetX = 0f
                    }
                },
                onDragCancel = { offsetX = 0f },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount
                    // Track the card's own travel, not the pointer's
                    // position inside the moving card (which barely
                    // changes as the card follows the finger).
                    velocityTracker.addPosition(
                        change.uptimeMillis,
                        androidx.compose.ui.geometry.Offset(offsetX, 0f)
                    )
                }
            )
        }
}

/** Release past this fraction of the card's width dismisses it. */
internal const val SWIPE_DISMISS_FRACTION = 0.35f

/** A fling at least this fast (px/s) also dismisses, with less travel. */
internal const val SWIPE_DISMISS_VELOCITY_PX_PER_SEC = 1200f

/** Minimum travel for the fling path, so a flick on the action button cannot dismiss. */
internal const val SWIPE_DISMISS_FLING_MIN_FRACTION = 0.08f

/**
 * The release decision for a swipe-dragged message card, kept pure so
 * the gate can pin it without a screen: past [SWIPE_DISMISS_FRACTION]
 * of the width always dismisses; a fast fling in the same direction
 * as the drag dismisses with less travel; everything else snaps back.
 */
fun snackbarSwipeShouldDismiss(
    offsetPx: Float,
    widthPx: Int,
    velocityPxPerSec: Float
): Boolean {
    if (widthPx <= 0) return false
    val travel = abs(offsetPx)
    if (travel >= widthPx * SWIPE_DISMISS_FRACTION) return true
    return travel >= widthPx * SWIPE_DISMISS_FLING_MIN_FRACTION &&
        abs(velocityPxPerSec) >= SWIPE_DISMISS_VELOCITY_PX_PER_SEC &&
        sign(velocityPxPerSec) == sign(offsetPx)
}
