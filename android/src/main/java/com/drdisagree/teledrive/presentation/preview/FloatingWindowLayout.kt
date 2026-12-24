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
 *
 * vc241 min-size fix: the old 40% floor gave a 144x81dp window on a
 * 360dp-wide phone (16:9) — smaller than its own controls (40dp
 * corners top AND bottom, 52dp centre, Previous beside Back-5), so
 * at pinch-minimum the buttons overlapped and stole each other's
 * taps. The floor is now derived from the control geometry
 * ([minWidthDpForControls]): the smallest window in which no two
 * controls overlap, for the actual aspect. The 40% preference and
 * the 60% height cap still apply whenever they are larger; the
 * controls floor wins over the height cap only when the cap would
 * shrink the window into overlap (tall video, short screen).
 */
object FloatingWindowLayout {

    const val MIN_WIDTH_FRACTION = 0.40f
    const val MAX_WIDTH_FRACTION = 0.92f
    const val MAX_HEIGHT_FRACTION = 0.60f
    const val DEFAULT_WIDTH_DP = 252f
    const val MARGIN_DP = 8f

    /** Corner buttons (expand/close/Back-5/Forward-5/Previous). */
    const val CORNER_BUTTON_DP = 40f

    /** Centre play/pause button. */
    const val CENTRE_BUTTON_DP = 52f

    /** Previous sits this far from the start edge, beside Back-5. */
    const val PREVIOUS_OFFSET_DP = 40f

    /**
     * vc263: seek row under the video (position, slider, duration)
     * — the window grows by this instead of overlaying the bar on
     * the picture, so it can never cover the centre/corner
     * controls at pinch-minimum. Full 48dp touch target.
     */
    const val SEEK_ROW_DP = 48f

    /** Bottom clearance: nav inset + 84dp (mini-player bottom line). */
    const val BOTTOM_CLEARANCE_DP = 84f

    data class Position(val x: Float, val y: Float)

    data class PinchResult(
        val widthFraction: Float,
        val x: Float,
        val y: Float
    )

    /** Video picture height for [widthDp] at [aspect]. */
    fun heightFor(widthDp: Float, aspect: Float): Float =
        if (aspect > 0f) widthDp / aspect else widthDp * 9f / 16f

    /** Whole window height: picture + vc263 seek row under it. */
    fun windowHeightFor(widthDp: Float, aspect: Float): Float =
        heightFor(widthDp, aspect) + SEEK_ROW_DP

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
     * vc241: smallest window width (dp) whose controls never
     * overlap at [aspect]. Two shapes can satisfy the layout:
     * wide — centre clears the bottom row sideways (Previous ends
     * at 80dp, centre half-width 26dp, so width >= 212dp) and the
     * top/bottom corner rows clear each other (height >= 84dp);
     * tall — centre clears both rows vertically (height >= 132dp)
     * and clears the corner columns sideways (width >= 132dp).
     * The cheaper shape for the aspect wins. 16:9 -> 212dp,
     * 9:16 -> 132dp, 2.6:1 -> 218dp (height-bound).
     */
    fun minWidthDpForControls(aspect: Float): Float {
        val safeAspect = if (aspect > 0f) aspect else 16f / 9f
        val centreHalf = CENTRE_BUTTON_DP / 2f
        val bottomRowEnd = PREVIOUS_OFFSET_DP + CORNER_BUTTON_DP
        val wideWidth = maxOf(
            2f * (bottomRowEnd + centreHalf),
            (2f * CORNER_BUTTON_DP + MARGIN_DP / 2f) * safeAspect
        )
        val tallWidth = maxOf(
            2f * (CORNER_BUTTON_DP + centreHalf),
            (2f * CORNER_BUTTON_DP + CENTRE_BUTTON_DP) * safeAspect
        )
        return minOf(wideWidth, tallWidth)
    }

    /**
     * Width fraction clamped to 40-92% of screen width, then limited
     * so the height stays near/below 60% of screen height. The
     * height cap wins over the 40% preference on short screens or
     * tall videos — a window covering the frame helps nobody — but
     * vc241: never below [minWidthDpForControls], where the window's
     * own buttons would overlap. A remembered fraction under the
     * new floor displays at the floor (the raw value is kept, so
     * rotating to a wider screen restores the chosen size).
     */
    fun clampWidthFraction(
        fraction: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        aspect: Float
    ): Float {
        if (screenWidthDp <= 0f || screenHeightDp <= 0f) return fraction
        // vc263: the cap covers picture + seek row together.
        val heightCapFraction =
            ((MAX_HEIGHT_FRACTION * screenHeightDp - SEEK_ROW_DP)
                .coerceAtLeast(0f) * aspect) / screenWidthDp
        val controlsMinFraction =
            minWidthDpForControls(aspect) / screenWidthDp
        val maxFraction = maxOf(
            minOf(MAX_WIDTH_FRACTION, heightCapFraction),
            controlsMinFraction
        )
        val minFraction = minOf(
            maxOf(MIN_WIDTH_FRACTION, controlsMinFraction),
            maxFraction
        )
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
        navInsetDp: Float,
        navLeftInsetDp: Float = 0f,
        navRightInsetDp: Float = 0f
    ): Position = clampPosition(
        x = screenWidthDp - navRightInsetDp - 12f - windowWidthDp,
        y = screenHeightDp - (navInsetDp + BOTTOM_CLEARANCE_DP) - windowHeightDp,
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        windowWidthDp = windowWidthDp,
        windowHeightDp = windowHeightDp,
        statusInsetDp = statusInsetDp,
        navInsetDp = navInsetDp,
        navLeftInsetDp = navLeftInsetDp,
        navRightInsetDp = navRightInsetDp
    )

    /**
     * Fully on-screen: 8dp margins, below status, above nav
     * clearance. vc241: the side nav insets count too — in
     * landscape the gesture strip sits on a side edge, and a window
     * dragged to that edge put its corner buttons under the strip.
     */
    fun clampPosition(
        x: Float,
        y: Float,
        screenWidthDp: Float,
        screenHeightDp: Float,
        windowWidthDp: Float,
        windowHeightDp: Float,
        statusInsetDp: Float,
        navInsetDp: Float,
        navLeftInsetDp: Float = 0f,
        navRightInsetDp: Float = 0f
    ): Position {
        val minX = navLeftInsetDp + MARGIN_DP
        val maxX = (screenWidthDp - navRightInsetDp - MARGIN_DP - windowWidthDp)
            .coerceAtLeast(minX)
        val minY = statusInsetDp + MARGIN_DP
        val maxY = (screenHeightDp - (navInsetDp + BOTTOM_CLEARANCE_DP) -
            windowHeightDp).coerceAtLeast(minY)
        return Position(
            x = x.coerceIn(minX, maxX),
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
        navInsetDp: Float,
        navLeftInsetDp: Float = 0f,
        navRightInsetDp: Float = 0f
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
            windowHeightDp = windowHeightFor(newWidth, aspect),
            statusInsetDp = statusInsetDp,
            navInsetDp = navInsetDp,
            navLeftInsetDp = navLeftInsetDp,
            navRightInsetDp = navRightInsetDp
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
