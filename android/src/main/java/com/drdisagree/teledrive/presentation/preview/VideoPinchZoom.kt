package com.drdisagree.teledrive.presentation.preview

import kotlin.math.max

/**
 * vc235 item 9: Instagram-style video pinch zoom, pure transform math.
 *
 * The state is a scale plus a translation (pixels, relative to the stage
 * centre) applied as a GPU graphicsLayer transform over the PlayerView —
 * decoding and streaming are untouched, the same frames drawn bigger.
 * The focal math mirrors the studied HushGram ZoomView pattern
 * (Matrix.postScale(factor, factor, focusX, focusY), scale clamped
 * 1x-4x, re-anchor on pointer change so lifting a finger never jumps),
 * with the bounds clamping ZoomView lacked: the picture always covers
 * the stage, no empty gaps, no getting lost.
 */
data class PinchZoomState(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
) {
    val isZoomed: Boolean get() = scale > 1.001f

    companion object {
        val Identity = PinchZoomState()
    }
}

const val PINCH_ZOOM_MIN_SCALE = 1f
const val PINCH_ZOOM_MAX_SCALE = 4f

/**
 * One pinch/pan step. [centroidX]/[centroidY] are the fingers' centroid
 * relative to the stage centre; [panX]/[panY] its movement since the
 * last event; [zoomChange] the span ratio since the last event.
 * [contentWidth]/[contentHeight] are the picture's displayed size at
 * scale 1 (letterbox included), [stageWidth]/[stageHeight] the stage.
 *
 * Focal invariant: the picture point under the centroid stays under the
 * centroid (before bounds clamping). At scale 1 the offset is exactly 0,
 * so pinch-back and double-tap reset land exactly on fit.
 */
fun pinchZoomTransform(
    state: PinchZoomState,
    centroidX: Float,
    centroidY: Float,
    panX: Float,
    panY: Float,
    zoomChange: Float,
    stageWidth: Float,
    stageHeight: Float,
    contentWidth: Float,
    contentHeight: Float
): PinchZoomState {
    if (stageWidth <= 0f || stageHeight <= 0f) return state
    val newScale = (state.scale * zoomChange)
        .coerceIn(PINCH_ZOOM_MIN_SCALE, PINCH_ZOOM_MAX_SCALE)
    if (newScale <= PINCH_ZOOM_MIN_SCALE) return PinchZoomState.Identity
    val factor = newScale / state.scale
    val rawX = centroidX - (centroidX - state.offsetX) * factor + panX
    val rawY = centroidY - (centroidY - state.offsetY) * factor + panY
    return PinchZoomState(
        scale = newScale,
        offsetX = clampZoomOffset(rawX, contentWidth * newScale, stageWidth),
        offsetY = clampZoomOffset(rawY, contentHeight * newScale, stageHeight)
    )
}

/** Pan-only step while zoomed (one-finger drag), same bounds. */
fun pinchZoomPan(
    state: PinchZoomState,
    panX: Float,
    panY: Float,
    stageWidth: Float,
    stageHeight: Float,
    contentWidth: Float,
    contentHeight: Float
): PinchZoomState {
    if (!state.isZoomed) return state
    return state.copy(
        offsetX = clampZoomOffset(state.offsetX + panX, contentWidth * state.scale, stageWidth),
        offsetY = clampZoomOffset(state.offsetY + panY, contentHeight * state.scale, stageHeight)
    )
}

/**
 * Bounds: the scaled picture must cover the stage on this axis. When the
 * scaled picture is still smaller than the stage (letterbox axis), the
 * offset is pinned to 0 — centred, never drifting into a gap.
 */
fun clampZoomOffset(offset: Float, scaledContentSize: Float, stageSize: Float): Float {
    val maxOffset = max(0f, (scaledContentSize - stageSize) / 2f)
    return offset.coerceIn(-maxOffset, maxOffset)
}

/**
 * The picture's displayed size at scale 1 inside the stage for a resize
 * mode: FIT letterboxes (min ratio), ZOOM crops (max ratio), FILL
 * stretches to the stage. Zero video size = the whole stage.
 */
fun displayedContentSize(
    stageWidth: Float,
    stageHeight: Float,
    videoWidth: Int,
    videoHeight: Int,
    resizeMode: PlayerResizeMode
): Pair<Float, Float> {
    if (videoWidth <= 0 || videoHeight <= 0 || stageWidth <= 0f || stageHeight <= 0f) {
        return stageWidth to stageHeight
    }
    return when (resizeMode) {
        PlayerResizeMode.FILL -> stageWidth to stageHeight
        PlayerResizeMode.FIT -> {
            val ratio = minOf(stageWidth / videoWidth, stageHeight / videoHeight)
            videoWidth * ratio to videoHeight * ratio
        }
        PlayerResizeMode.ZOOM -> {
            val ratio = maxOf(stageWidth / videoWidth, stageHeight / videoHeight)
            videoWidth * ratio to videoHeight * ratio
        }
    }
}
