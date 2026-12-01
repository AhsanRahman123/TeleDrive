package com.drdisagree.teledrive.presentation.preview

import kotlin.math.min

/**
 * vc189 Note 29: the aspect-fit decision, as pure math.
 *
 * The video surface must preserve the video's original aspect ratio by
 * default: the picture is scaled uniformly until it fits INSIDE the
 * container (letterbox/pillarbox), never stretched to fill it. Media3's
 * AspectRatioFrameLayout RESIZE_MODE_FIT implements exactly this on the
 * surface; this function is the same decision in testable form, and
 * [videoScaleFactors] derives its FIT base picture from it, so the pure
 * math and the rendered picture cannot drift apart.
 */
data class FittedRect(
    val width: Float,
    val height: Float,
    /** Offset of the fitted picture's left edge inside the container. */
    val left: Float,
    /** Offset of the fitted picture's top edge inside the container. */
    val top: Float
)

/**
 * The largest rect with the video's aspect ratio that fits inside the
 * container, centred. Any degenerate input (a size not known yet) yields
 * the full container rect — the neutral fallback, matching the scale
 * factors' (1, 1) behaviour for unknown sizes.
 */
fun fittedRect(
    videoWidth: Int,
    videoHeight: Int,
    containerWidth: Int,
    containerHeight: Int
): FittedRect {
    if (videoWidth <= 0 || videoHeight <= 0 || containerWidth <= 0 || containerHeight <= 0) {
        return FittedRect(
            width = containerWidth.coerceAtLeast(0).toFloat(),
            height = containerHeight.coerceAtLeast(0).toFloat(),
            left = 0f,
            top = 0f
        )
    }
    val scale = min(
        containerWidth.toFloat() / videoWidth,
        containerHeight.toFloat() / videoHeight
    )
    val width = videoWidth * scale
    val height = videoHeight * scale
    return FittedRect(
        width = width,
        height = height,
        left = (containerWidth - width) / 2f,
        top = (containerHeight - height) / 2f
    )
}
