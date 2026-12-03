package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Note 10 / vc191 Note 3 — press-and-hold continuous zoom on the
 * image viewer's zoom buttons: the pure step math. Platform-free so it
 * is host-testable (ZoomHoldTest). The wiring lives in ZoomableImage.kt;
 * pinch-to-zoom (Telephoto) is untouched — hold-zoom only ever drives
 * the same ZoomableState the tap path uses.
 *
 * vc191 Note 3 (the buttons "zoom too slow and too little — micro
 * scale") — the rate model is now the PC viewer's own scroll zoom,
 * measured from the desktop code (DesktopPreviewScreen.kt,
 * VerticalZoomSlider's PointerEventType.Scroll handler and the image's
 * left-drag zoom):
 *
 *  - Per wheel notch the PC moves zoomFraction by a fixed step of
 *    0.08 (additive in fraction space, clamped to [0, 1]).
 *  - The PC maps fraction to scale LINEARLY: zoomFactor =
 *    1 + (maxZoomFactor - 1) * fraction (desktop: 1 + 3f at its 4x
 *    max; Android's engine max is 6x, so 1 + 5f here). Equal fraction
 *    steps are the PC's "easing": no exponential acceleration.
 *  - Every PC zoomTo / resetZoom / panBy call passes SnapSpec(), so a
 *    step lands instantly. The old Android hold loop instead fired
 *    small animated zoomBy ticks (2x-per-second exponential, ~1.1%
 *    per 16 ms tick, each tick retargeting a running animation),
 *    which is why a hold crawled in micro steps on the phone.
 *
 * A hold is therefore modelled as a steady PC scroll: a continuous
 * stream of notch equivalents at 0.5 of
 * the full fraction range per second, applied as absolute zoomTo
 * targets with SnapSpec() by the wiring. Min-to-max (or back) takes
 * 1 / 0.5 = 2 seconds of holding, in both directions.
 *
 * vc202 Note 13 (supersedes the RATE LAW above; the vc200 user-zoom
 * plumbing below is unchanged): the fraction-linear rate made the
 * hold speed depend on the picture. Travelling linearly in fraction
 * space means the user zoom advances by (maxUserZoom - 1) x 0.5 per
 * second, and maxUserZoom = MAX_ZOOM / baseZoom, where baseZoom is
 * the photo's FIT scale — a function of the photo's aspect and
 * resolution against the viewport. A landscape wallpaper fitted by
 * width (baseZoom ~0.28, maxUserZoom ~21) therefore started a hold
 * at ~10x per second, while a portrait screenshot at or below
 * viewport size (baseZoom ~1.5, maxUserZoom ~4) crawled at ~1.5x
 * per second and decayed from there — Pranto's video verdict:
 * wallpapers race, portraits crawl. The button zoom is now defined
 * in SCREEN terms instead: a hold multiplies the user zoom by a
 * fixed [HOLD_ZOOM_FACTOR_PER_SECOND] per second, whatever the
 * picture, applied per tick as a zoomBy ratio in user-zoom space —
 * the same space and the same API the vc200 fix established, so the
 * travel is still base-zoom independent in plumbing and is now
 * base-zoom independent in SPEED as well. 2x per second sits a
 * little above the old slow case (~1.5x/s) and five times below the
 * old fast case (~10x/s): the neutral middle Pranto asked for.
 *
 * vc203 Note 9 (supersedes the RATE VALUE above; the law and the
 * plumbing are unchanged): on device, the uniform 2.0x/s still read
 * as TOO SLOW — uniformly, on every picture. Pranto's spec is
 * unchanged (one consistent, smooth, middle speed for every
 * picture), so only the constant moves up: the geometric middle of
 * the old slow case (~1.5x/s) and the old fast case (~10x/s) is
 * sqrt(1.5 x 10) ≈ 3.87x/s, so the rate is now 3.9x/s — the middle
 * in the multiplicative space this law lives in (the arithmetic
 * middle, ~5.75x/s, would sit far closer in feel to the too-fast
 * case, because perceived zoom speed is multiplicative).
 * The fraction helpers stay for the bound checks and the tests
 * that pin the vc200 space; the hold loop's travel itself is
 * [buttonZoomTargetUserZoom]. The vc191 fraction-linear travel
 * functions (holdZoomTargetFraction and its rate constants) are
 * removed: the law they implemented is the note-13 defect.
 */

/** Interval between hold-zoom ticks: one tick per frame at 60 Hz. */
internal const val HOLD_ZOOM_TICK_MS = 16L

/** How long the button must stay pressed before a tap becomes a hold. */
internal const val HOLD_ZOOM_START_DELAY_MS = 300L

/** The one tap step the zoom buttons have always applied (kept identical). */
internal const val HOLD_ZOOM_TAP_FACTOR = 1.2f

/**
 * The absolute scale the pinch engine must show at [zoomFraction]
 * for an engine whose maximum zoom factor is [maxZoomFactor] — the
 * PC's linear fraction-to-scale map (DesktopPreviewScreen.kt:
 * zoomFactor = 1 + 3 * fraction at the desktop's 4x maximum).
 * Fraction 0 is the fitted scale (1x); fraction 1 is the maximum.
 *
 * vc200 Item 6: this map is the BASE-ZOOM = 1 SPECIAL CASE, and that
 * is why the Android hold loop built on it was asymmetric. Telephoto's
 * zoomTo() takes a FINAL zoom (a ratio of the content's original
 * size: ZoomSpec's maximum is documented in ZoomSpec.kt as "a
 * percentage of the content's unscaled/original size", and
 * RealZoomableState.zoomTo converts through
 * ContentZoomFactor.forFinalZoom(baseZoom, zoomFactor)), while
 * zoomFraction lives in USER-zoom space (1 = fit, maxUserZoom =
 * maximum / baseZoom). On the PC the content fills its layout bounds
 * (Modifier.zoomable's SameAsLayoutBounds), so baseZoom is exactly 1
 * and the two spaces coincide — the map is correct there. In the
 * Android ZoomableImage the content location is the photo's intrinsic
 * size, so baseZoom is the fit scale (about 0.13–0.35 for a camera
 * photo) and the spaces diverge: zoomTo(1 + 5f) from fit (f = 0)
 * already meant userZoom = 1.04 / baseZoom ≈ 3–8x in ONE tick, and
 * each following tick re-read the jumped fraction and compounded —
 * hold-in raced. Hold-out's targets landed at final zooms ABOVE the
 * current one for most of the range (any target fraction below ~0.9
 * maps to a final zoom over 1, deeper than a typical pinch position),
 * so the view crept the wrong way or barely moved until the loop's
 * target fraction finally reached 0 and resetZoom fired from wherever
 * it sat — the snap. The functions below do the same linear-fraction
 * travel in user-zoom space, which is base-zoom independent; the
 * wiring drives them through zoomBy() ratios, the tap path's API.
 */
internal fun holdZoomScaleForFraction(zoomFraction: Float, maxZoomFactor: Float): Float {
    val fraction = zoomFraction.coerceIn(0f, 1f)
    return 1f + (maxZoomFactor - 1f) * fraction
}

/**
 * vc200 Item 6 — the engine's maximum USER zoom for a content whose
 * fit (base) zoom is [baseZoom] and whose ZoomSpec maximum is
 * [maxFinalZoom] in final-zoom space: userZoom tops out where
 * baseZoom x userZoom = maxFinalZoom. A non-positive or degenerate
 * base (content not laid out yet) yields 1 — no travel possible.
 */
internal fun holdZoomMaxUserZoom(baseZoom: Float, maxFinalZoom: Float): Float {
    if (baseZoom <= 0f || maxFinalZoom <= 0f) return 1f
    return (maxFinalZoom / baseZoom).coerceAtLeast(1f)
}

/**
 * vc200 Item 6 — the zoomFraction of a USER zoom: fraction 0 at
 * userZoom 1 (fit), fraction 1 at [maxUserZoom]. This is the same
 * normalization Telephoto's own zoomFraction performs
 * (RealZoomableState: (userZoom - min) / (max - min) with min = 1),
 * stated purely so the hold loop's travel can be unit-tested.
 */
internal fun holdZoomFractionForUserZoom(userZoom: Float, maxUserZoom: Float): Float {
    if (maxUserZoom <= 1f) return 0f
    return ((userZoom - 1f) / (maxUserZoom - 1f)).coerceIn(0f, 1f)
}

/** vc200 Item 6 — the USER zoom at [zoomFraction]; inverse of [holdZoomFractionForUserZoom]. */
internal fun holdZoomUserZoomForFraction(zoomFraction: Float, maxUserZoom: Float): Float {
    val fraction = zoomFraction.coerceIn(0f, 1f)
    return 1f + (maxUserZoom - 1f) * fraction
}

/**
 * vc202 Note 13 — the button-zoom rate in screen terms: one second
 * of holding multiplies the user zoom by this factor (or divides,
 * zooming out), for every picture regardless of shape or size.
 * vc203 Note 9: the value is the geometric middle of the old
 * picture-dependent range (~1.5x/s for portrait screenshots up to
 * ~10x/s for landscape wallpapers), sqrt(1.5 x 10) ≈ 3.87 — the
 * 2.0x/s vc202 shipped sat below that middle and read as uniformly
 * too slow on device. Only this constant changed; the
 * multiplicative law, the tick and the tap step are untouched.
 */
internal const val HOLD_ZOOM_FACTOR_PER_SECOND = 3.9f

/** vc202 Note 13 — the multiplicative user-zoom step of one [tickMs] hold tick. */
internal fun buttonZoomStepFactor(tickMs: Long = HOLD_ZOOM_TICK_MS): Float {
    if (tickMs <= 0L) return 1f
    return Math.pow(HOLD_ZOOM_FACTOR_PER_SECOND.toDouble(), tickMs / 1000.0).toFloat()
}

/**
 * vc202 Note 13 — one button-hold tick in user-zoom space: the user
 * zoom after one more [tickMs] tick from [currentUserZoom] in
 * [direction] (+1 in, -1 out), multiplying by [buttonZoomStepFactor]
 * and clamped to [1, maxUserZoom]. The RELATIVE step is the same at
 * every depth and for every picture — that invariance is the fix —
 * so holding in for N ticks then out for N ticks returns to the
 * starting user zoom exactly (up to the clamps), and one second of
 * holding always lands on current x [HOLD_ZOOM_FACTOR_PER_SECOND]
 * (or its reciprocal), whatever the base zoom. The wiring applies
 * the result as a zoomBy() ratio (target / current), the vc200
 * plumbing, unchanged.
 */
internal fun buttonZoomTargetUserZoom(
    currentUserZoom: Float,
    maxUserZoom: Float,
    direction: Int,
    tickMs: Long = HOLD_ZOOM_TICK_MS
): Float {
    val max = maxUserZoom.coerceAtLeast(1f)
    val current = currentUserZoom.coerceIn(1f, max)
    if (direction == 0) return current
    val step = buttonZoomStepFactor(tickMs)
    return (if (direction > 0) current * step else current / step).coerceIn(1f, max)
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
