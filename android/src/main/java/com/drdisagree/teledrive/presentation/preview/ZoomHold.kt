package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Note 10 — press-and-hold continuous zoom on the image viewer's
 * zoom buttons: the pure step math. Platform-free so it is host-testable
 * (ZoomHoldTest). The wiring lives in ZoomableImage.kt; pinch-to-zoom
 * (Telephoto) is untouched — hold-zoom only ever calls the same zoomBy
 * the tap path uses, in small ticks, until the finger lifts or the zoom
 * reaches the bound the pinch engine itself enforces.
 */

/** Interval between hold-zoom ticks: one tick per frame at 60 Hz. */
internal const val HOLD_ZOOM_TICK_MS = 16L

/** How long the button must stay pressed before a tap becomes a hold. */
internal const val HOLD_ZOOM_START_DELAY_MS = 300L

/**
 * Hold-zoom speed: the scale doubles (zoom in) or halves (zoom out)
 * every second of holding — the smooth exponential feel of PC
 * mouse-scroll zoom, where equal time means equal ratio.
 */
internal const val HOLD_ZOOM_RATE_PER_SECOND = 2.0f

/** The one tap step the zoom buttons have always applied (kept identical). */
internal const val HOLD_ZOOM_TAP_FACTOR = 1.2f

/**
 * The multiplicative zoom factor for one hold tick of [tickMs] in
 * [direction] (+1 = in, -1 = out, 0 = no movement). Zoom-in and
 * zoom-out ticks are exact inverses, so holding in for a second and
 * then out for a second returns to the starting scale.
 */
internal fun holdZoomTickFactor(direction: Int, tickMs: Long = HOLD_ZOOM_TICK_MS): Float {
    if (direction == 0 || tickMs <= 0L) return 1f
    val perTick = Math.pow(
        HOLD_ZOOM_RATE_PER_SECOND.toDouble(),
        tickMs / 1000.0
    ).toFloat()
    return if (direction > 0) perTick else 1f / perTick
}

/**
 * Whether hold-zoom has reached the pinch engine's bound in
 * [direction]: [zoomFraction] is Telephoto's normalized zoom position
 * (0 = minimum scale, 1 = maximum scale; null before the image is laid
 * out, which is treated as "not at the bound" so a hold still starts).
 * This is the clamp that stops the hold loop at min/max scale.
 */
internal fun holdZoomAtBound(zoomFraction: Float?, direction: Int): Boolean = when {
    direction > 0 -> (zoomFraction ?: 0f) >= 1f
    direction < 0 -> (zoomFraction ?: 1f) <= 0f
    else -> true
}
