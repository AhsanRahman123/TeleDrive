package com.drdisagree.teledrive.presentation.preview

/**
 * vc238 slice A item 5: floating-window geometry + visibility policy.
 *
 * Pure dp math so every rule is host-testable: pinch width clamped
 * 40-92% of screen width, height capped near 60% of screen height,
 * aspect from the actual video (16:9 fallback), drag clamped fully
 * on-screen with 8dp margins below the status bar and above the nav
 * clearance, centroid-anchored pinch, double-tap default<->large.
 * The composable in MainActivity only applies these numbers; the
 * session size/spot lives on [BackgroundPlaybackController] so it
 * survives park/expand/Back and resets on close / app restart.
 */
object FloatingWindowLayout {

    const val MIN_WIDTH_FRACTION = 0.40f
    const val MAX_WIDTH_FRACTION = 0.92f
    const val MAX_HEIGHT_FRACTION = 0.60f
    const val DEFAULT_WIDTH_DP = 252f
    const val MARGIN_DP = 8f

    /** Bottom clearance: nav inset + 84dp (mini-player bottom line). */
    const val BOTTOM_CLEARANCE_DP = 84f

    data class Position(val x: Float, val y: Float)

    data class PinchResult(
        val widthFraction: Float,
        val x: Float,
        val y: Float
    )

    fun heightFor(widthDp: Float, aspect: Float): Float =
        if (aspect > 0f) widthDp / aspect else widthDp * 9f / 16f

    /** Displayed aspect from the real video size; 16:9 until known. */
    fun aspectOrFallback(
        videoWidth: Int,
        videoHeight: Int,
        pixelWidthHeightRatio: Float
    ): Float {
        if (videoWidth <= 0 || videoHeight <= 0) return 16f / 9f
        val ratio = if (pixelWidthHeightRatio > 0f) pixelWidthHeightRatio else 1f
        return (videoWidth * ratio / videoHeight).coerceIn(0.4f, 2.6f)
    }

    /**
     * Width fraction clamped to 40-92% of screen width, then limited
     * so the height stays near/below 60% of screen height. The
     * height cap wins over the minimum width on short screens or
     * tall videos — a window covering the frame helps nobody.
     */
    fun clampWidthFraction(
        fraction: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float
    ): Float {
        if (screenWidthDp <= 0f || screenHeightDp <= 0f) return fraction
        val heightCapFraction =
            (MAX_HEIGHT_FRACTION * screenHeightDp * aspect) / screenWidthDp
        val maxFraction = minOf(MAX_WIDTH_FRACTION, heightCapFraction)
        val minFraction = minOf(MIN_WIDTH_FRACTION, maxFraction)
        return fraction.coerceIn(minFraction, maxFraction)
    }

    /** Today's 252dp window as a fraction, clamped to the rules. */
    fun defaultWidthFraction(
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float
    ): Float = clampWidthFraction(
        if (screenWidthDp > 0f) DEFAULT_WIDTH_DP / screenWidthDp else 0.7f,
        screenWidthDp,
        screenHeightDp,
        aspect
    )

    fun largeWidthFraction(
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float
    ): Float = clampWidthFraction(
        MAX_WIDTH_FRACTION, screenWidthDp, screenHeightDp, aspect
    )

    /** Double-tap: large -> default, anything else -> large. */
    fun doubleTapTarget(
        currentFraction: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float
    ): Float {
        val large = largeWidthFraction(screenWidthDp, screenHeightDp, aspect)
        val default = defaultWidthFraction(screenWidthDp, screenHeightDp, aspect)
        return if (currentFraction >= large - 0.01f) default else large
    }

    /** Default spot: bottom-end, 12dp end margin, 8dp above nav top. */
    fun defaultPosition(
        screenWidthDp: Float,
        screenHeightDp: Float,
        windowWidthDp: Float,
        windowHeightDp: Float,
        statusInsetDp: Float,
        navInsetDp: Float
    ): Position = clampPosition(
        x = screenWidthDp - 12f - windowWidthDp,
        y = screenHeightDp - (navInsetDp + BOTTOM_CLEARANCE_DP) - windowHeightDp,
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        windowWidthDp = windowWidthDp,
        windowHeightDp = windowHeightDp,
        statusInsetDp = statusInsetDp,
        navInsetDp = navInsetDp
    )

    /** Fully on-screen: 8dp margins, below status, above nav clearance. */
    fun clampPosition(
        x: Float,
        y: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        windowWidthDp: Float,
        windowHeightDp: Float,
        statusInsetDp: Float,
        navInsetDp: Float
    ): Position {
        val maxX = (screenWidthDp - MARGIN_DP - windowWidthDp)
            .coerceAtLeast(MARGIN_DP)
        val minY = statusInsetDp + MARGIN_DP
        val maxY = (screenHeightDp - (navInsetDp + BOTTOM_CLEARANCE_DP) -
            windowHeightDp).coerceAtLeast(minY)
        return Position(
            x = x.coerceIn(MARGIN_DP, maxX),
            y = y.coerceIn(minY, maxY)
        )
    }

    /**
     * One transform-gesture step: zoom scales the width fraction
     * (clamped), pan moves the window, and the centroid stays
     * anchored to the same relative point inside the window so the
     * picture does not jump away from the fingers.
     */
    fun pinch(
        currentFraction: Float,
        currentX: Float,
        currentY: Float,
        centroidX: Float,
        centroidY: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float,
        statusInsetDp: Float,
        navInsetDp: Float
    ): PinchResult {
        val oldWidth = currentFraction * screenWidthDp
        val oldHeight = heightFor(oldWidth, aspect)
        val newFraction = clampWidthFraction(
            currentFraction * zoom, screenWidthDp, screenHeightDp, aspect
        )
        val newWidth = newFraction * screenWidthDp
        val scale = if (oldWidth > 0f) newWidth / oldWidth else 1f
        val anchoredX = centroidX - (centroidX - currentX) * scale + panX
        val anchoredY = centroidY - (centroidY - currentY) * scale + panY
        val clamped = clampPosition(
            x = anchoredX,
            y = anchoredY,
            screenWidthDp = screenWidthDp,
            screenHeightDp = screenHeightDp,
            windowWidthDp = newWidth,
            windowHeightDp = heightFor(newWidth, aspect),
            statusInsetDp = statusInsetDp,
            navInsetDp = navInsetDp
        )
        return PinchResult(newFraction, clamped.x, clamped.y)
    }
}

/**
 * vc238: when the parked playback floats as a window instead of
 * collapsing to the audio mini bar. Floating window ON + Background
 * Play ON + parked VIDEO + no full player on screen. Applies to
 * both Arc and stock video themes (the window is the same parked
 * ExoPlayer either way); audio always uses the mini bar. System
 * PiP on Home is a separate path and is untouched.
 */
object FloatingWindowPolicy {

    fun shouldFloat(
        floatingWindowOn: Boolean,
        backgroundPlayOn: Boolean,
        hasParkedPlayback: Boolean,
        parkedIsAudio: Boolean,
        fullPlayerOnScreen: Boolean
    ): Boolean = floatingWindowOn && backgroundPlayOn &&
        hasParkedPlayback && !parkedIsAudio && !fullPlayerOnScreen
}
