package com.drdisagree.teledrive.presentation.island

/**
 * vc273 island motion/state pure logic: idle auto-close,
 * slider-vs-page-swipe ownership, expanded-card metrics,
 * slider readouts, word-safe titles. No Compose/Android.
 */

/**
 * Idle-only auto-close (point 9). Any touch, drag, scroll,
 * slider move or song change calls [touch] and restarts the
 * clock; the card closes only after a full idle window.
 * Customize-open and TalkBack hold it open (vc272 behaviour).
 */
class IslandIdleClock(private val startMillis: Long) {
    private var lastTouchMillis: Long = startMillis

    fun touch(nowMillis: Long) {
        lastTouchMillis = nowMillis
    }

    fun shouldClose(
        nowMillis: Long,
        autoCollapseSeconds: Int,
        expanded: Boolean,
        customizeOpen: Boolean,
        talkBackOn: Boolean
    ): Boolean {
        if (!expanded || customizeOpen || talkBackOn) return false
        if (autoCollapseSeconds <= 0) return false
        return nowMillis - lastTouchMillis >=
            autoCollapseSeconds * 1_000L
    }

    /** Milliseconds left before idle close; -1 = never. */
    fun remainingMillis(
        nowMillis: Long,
        autoCollapseSeconds: Int
    ): Long {
        if (autoCollapseSeconds <= 0) return -1L
        return (autoCollapseSeconds * 1_000L -
            (nowMillis - lastTouchMillis)).coerceAtLeast(0L)
    }
}

/**
 * Slider ownership (point 6): a seek/volume/customize slider
 * that received the finger-down owns the whole gesture; the
 * card body observer must not flip the page for that gesture,
 * however slow or fast the drag. A later gesture that starts
 * outside any slider may swipe the page.
 */
class IslandGestureOwnership {
    private var sliderDownAtMillis: Long = Long.MIN_VALUE
    private var sliderActive: Boolean = false

    fun onSliderDown(nowMillis: Long) {
        sliderDownAtMillis = nowMillis
        sliderActive = true
    }

    /** vc278 Note 18/83: release ends slider ownership. */
    fun onSliderUp(nowMillis: Long) {
        @Suppress("UNUSED_EXPRESSION") nowMillis
        sliderActive = false
    }

    /** True when the body swipe starting at [gestureStartMillis]
     * may flip the page (no slider claimed this gesture).
     * vc278: while a slider holds the finger the body never
     * flips, even if the slider registered after the gesture
     * started (volume/seek drags flipped the page on release
     * and the value jumped). */
    fun bodySwipeAllowed(gestureStartMillis: Long): Boolean =
        !sliderActive && sliderDownAtMillis < gestureStartMillis
}

/**
 * Expanded stays expanded (point 3): track change (prev/next/
 * auto-advance) never collapses the card or closes customize;
 * it only restarts the idle clock.
 */
data class IslandExpansion(
    val expanded: Boolean = false,
    val customizeOpen: Boolean = false
) {
    fun onTrackChanged(): IslandExpansion = this
    fun onCollapse(): IslandExpansion =
        IslandExpansion(expanded = false, customizeOpen = false)
    fun onExpand(): IslandExpansion = copy(expanded = true)
}

/** Expanded-card size metrics (point 7). Content scales with
 * [scalePercent]; tap targets never go below 40dp. */
data class IslandCardMetrics(
    val widthDp: Float,
    val maxHeightDp: Float,
    val transportDp: Float,
    val playDp: Float,
    val artworkDp: Float,
    val seekRowDp: Float,
    val titleSp: Float,
    val horizontalPaddingDp: Float
)

fun islandCardMetrics(
    screenWidthDp: Float,
    screenHeightDp: Float,
    cardMarginDp: Float,
    cardWidthPercent: Float,
    cardScalePercent: Float,
    compact: Boolean
): IslandCardMetrics {
    val scale = cardScalePercent.coerceIn(60f, 100f) / 100f
    // vc278 Notes 57/61: width percent is of the SCREEN and
    // the margin subtracts in full on both sides at every
    // percent, so raising Card margin visibly shrinks the
    // card (the old percent-of-available made margin nearly
    // dead at small widths). Floor 80% / 240dp: customize
    // sliders stay usable, recovery never needs Reset.
    val width = (screenWidthDp *
        cardWidthPercent.coerceIn(80f, 100f) / 100f -
        cardMarginDp * 2f)
        .coerceIn(240f, 560f)
    val baseMaxHeight = if (compact) {
        (screenHeightDp - 108f).coerceIn(220f, 340f)
    } else {
        // vc278 Note 14: portrait card capped so the screen
        // below the island band stays usable.
        (screenHeightDp - 286f).coerceIn(320f, 520f)
    }
    return IslandCardMetrics(
        widthDp = width,
        maxHeightDp = (baseMaxHeight * (0.7f + 0.3f * scale))
            .coerceAtLeast(200f),
        transportDp = maxOf(40f, (if (compact) 40f else 52f) * scale),
        playDp = maxOf(44f, (if (compact) 48f else 60f) * scale),
        artworkDp = maxOf(32f, (if (compact) 36f else 44f) * scale),
        seekRowDp = maxOf(32f, 40f * scale),
        titleSp = maxOf(13f, 16f * scale),
        horizontalPaddingDp = maxOf(10f, 16f * scale)
    )
}

/** Hidden-state dot (point 8): tiny visual, full tap area. */
object IslandHiddenDot {
    const val VISUAL_DP = 10f
    const val TAP_DP = 48f
}

/** Live numeric readout with unit (point 12). */
fun islandSliderReadout(
    value: Float,
    unit: String,
    decimals: Int = 0
): String {
    val number = if (decimals <= 0) {
        value.toInt().toString()
    } else {
        "%.${decimals}f".format(value)
    }
    return if (unit.isEmpty()) number else "$number$unit"
}

/** Auto-collapse readout: 0 reads as Off, never a bare 0. */
fun islandAutoCollapseReadout(seconds: Int): String =
    if (seconds <= 0) "Off" else "${seconds}s"

/**
 * Word-safe shortening (extras): never cut mid-word. Returns
 * whole words plus an ellipsis, or the text unchanged.
 */
fun islandEllipsizeWords(text: String, maxChars: Int): String {
    val clean = text.trim()
    if (clean.length <= maxChars) return clean
    if (maxChars < 4) return clean.take(maxChars)
    val budget = maxChars - 1 // room for the ellipsis
    val cut = clean.take(budget)
    val lastSpace = cut.lastIndexOf(' ')
    val head = if (lastSpace > budget / 3) {
        cut.substring(0, lastSpace)
    } else {
        cut
    }.trimEnd(' ', '-', ',', '·')
    return "$head\u2026"
}

/**
 * Process-wide slider-ownership registry: every island slider
 * (seek, volume, customize, picker) registers its finger-down
 * here; the card body-swipe observer consults it before
 * flipping the page. One island, one registry.
 */
object IslandSliderOwnership {
    val ownership = IslandGestureOwnership()
    fun sliderDown(nowMillis: Long = System.currentTimeMillis()) {
        ownership.onSliderDown(nowMillis)
    }
    fun sliderUp(nowMillis: Long = System.currentTimeMillis()) {
        ownership.onSliderUp(nowMillis)
    }
    fun bodySwipeAllowed(gestureStartMillis: Long): Boolean =
        ownership.bodySwipeAllowed(gestureStartMillis)
}

/**
 * vc275 (Notes 40+44+45): island presence is a TOTAL function.
 * Exactly one of {media pill/card, transfer pill/card, red dot}
 * is always rendered in the main UI; the dot is the floor state
 * (tiny, ignorable, tap reveals), never nothing. Pure logic; the
 * host in MainActivity renders the result and owns auto-pop.
 */
enum class IslandPresence { DOT, MEDIA, TRANSFERS, DONE_FLASH }

enum class IslandPresenceSurface { MEDIA, TRANSFERS, IDLE }

data class IslandPresenceInput(
    val mediaPillVisible: Boolean,
    val mediaHiddenToDot: Boolean,
    val transferLive: Boolean,
    val transferDoneFlash: Boolean,
    val userHidToDot: Boolean,
    val lastHiddenSurface: IslandPresenceSurface?,
    val fullPlayerOpen: Boolean
)

data class IslandPresenceResolution(
    val presence: IslandPresence,
    /** What a dot tap reveals; never a dead tap. */
    val dotTapTarget: IslandPresenceSurface
)

fun resolveIslandPresence(
    input: IslandPresenceInput
): IslandPresenceResolution {
    val presence = when {
        // Full player suppresses the media pill only; it never
        // suppresses the dot or a transfer auto-pop.
        input.mediaPillVisible && !input.fullPlayerOpen ->
            IslandPresence.MEDIA
        input.transferLive && !input.userHidToDot ->
            IslandPresence.TRANSFERS
        input.transferDoneFlash && !input.userHidToDot ->
            IslandPresence.DONE_FLASH
        else -> IslandPresence.DOT
    }
    val dotTapTarget = when {
        input.mediaHiddenToDot &&
            input.lastHiddenSurface == IslandPresenceSurface.MEDIA ->
            IslandPresenceSurface.MEDIA
        input.transferLive &&
            input.lastHiddenSurface == IslandPresenceSurface.TRANSFERS ->
            IslandPresenceSurface.TRANSFERS
        input.mediaHiddenToDot && !input.transferLive ->
            IslandPresenceSurface.MEDIA
        input.transferLive -> IslandPresenceSurface.TRANSFERS
        else -> IslandPresenceSurface.IDLE
    }
    return IslandPresenceResolution(presence, dotTapTarget)
}

/**
 * vc275 Note 40: one rising-edge auto-pop trigger. Badge alone
 * misses paused-only batches; live alone misses a second batch
 * added while one is live; progress-only emissions never pop.
 */
fun islandAutoPopTriggered(
    previousLive: Boolean,
    live: Boolean,
    previousBadge: Int,
    badge: Int,
    previousLeft: Int,
    left: Int,
    enabled: Boolean
): Boolean = enabled && live && (
    !previousLive || badge > previousBadge || left > previousLeft
    )

/**
 * Guardian fix (never-repeat letter-wrap): one-line file name
 * for the island card. Middle-ellipsis keeps the extension
 * whole; a long name never wraps letter by letter
 * ("...28.mp" / "4" on its own line).
 */
fun islandFileDisplayName(name: String, maxChars: Int = 40): String {
    val clean = name.trim()
    if (clean.length <= maxChars) return clean
    val dot = clean.lastIndexOf('.')
    val extension = if (dot > 0 && clean.length - dot <= 8) {
        clean.substring(dot)
    } else {
        ""
    }
    val budget = (maxChars - 1 - extension.length).coerceAtLeast(8)
    val head = budget * 2 / 3
    val tail = budget - head
    val stem = clean.removeSuffix(extension)
    return stem.take(head) + "…" + stem.takeLast(tail) + extension
}

/**
 * vc277 DRAG (Notes 42/62/44/45): island placement. The
 * anchor is centre-x + top-y in px; the stored place is
 * fractions of the container, so hide/show, restart and
 * rotation all restore the same relative spot and the
 * dot -> pill -> card morph grows from the dragged centre.
 * Unplaced = the default header-clearance anchor (Note 47).
 */
data class IslandDragPosition(
    val placed: Boolean = false,
    val centerXFraction: Float = 0.5f,
    val topYFraction: Float = 0f
)

/** Safe area the whole island must stay inside (px). */
data class IslandDragBounds(
    val containerWidthPx: Float,
    val containerHeightPx: Float,
    val islandWidthPx: Float,
    val islandHeightPx: Float,
    /** Cutout-safe left edge. */
    val safeStartPx: Float,
    /** Below status bar + notch. */
    val safeTopPx: Float,
    /** Cutout-safe right edge. */
    val safeEndPx: Float,
    /** Top edge of the bottom-nav reserve. */
    val bottomLimitPx: Float
)

data class IslandDragAnchor(
    val centerXPx: Float,
    val topYPx: Float
)

/**
 * Clamp an anchor so the WHOLE island (dot, pill or card,
 * by its measured size) stays clear of notch/status bar,
 * side cutouts and the bottom nav. An island wider than
 * the safe area centres in it; taller pins to the safe top.
 */
fun islandDragClampAnchor(
    anchor: IslandDragAnchor,
    bounds: IslandDragBounds
): IslandDragAnchor {
    val halfWidth = bounds.islandWidthPx / 2f
    val minCenter = bounds.safeStartPx + halfWidth
    val maxCenter = bounds.safeEndPx - halfWidth
    val centerX = if (minCenter > maxCenter) {
        (bounds.safeStartPx + bounds.safeEndPx) / 2f
    } else {
        anchor.centerXPx.coerceIn(minCenter, maxCenter)
    }
    val maxTop = bounds.bottomLimitPx - bounds.islandHeightPx
    val topY = if (maxTop < bounds.safeTopPx) {
        bounds.safeTopPx
    } else {
        anchor.topYPx.coerceIn(bounds.safeTopPx, maxTop)
    }
    return IslandDragAnchor(centerX, topY)
}

/** Anchor for a stored place (or the default), clamped. */
fun islandDragAnchorFor(
    position: IslandDragPosition,
    bounds: IslandDragBounds,
    defaultAnchor: IslandDragAnchor
): IslandDragAnchor {
    val raw = if (position.placed) {
        IslandDragAnchor(
            centerXPx = position.centerXFraction
                .coerceIn(0f, 1f) * bounds.containerWidthPx,
            topYPx = position.topYFraction
                .coerceIn(0f, 1f) * bounds.containerHeightPx
        )
    } else {
        defaultAnchor
    }
    return islandDragClampAnchor(raw, bounds)
}

/** Stored fractions for a (clamped) anchor after a drag. */
fun islandDragPositionFor(
    anchor: IslandDragAnchor,
    bounds: IslandDragBounds
): IslandDragPosition {
    val clamped = islandDragClampAnchor(anchor, bounds)
    return IslandDragPosition(
        placed = true,
        centerXFraction = if (bounds.containerWidthPx > 0f) {
            (clamped.centerXPx / bounds.containerWidthPx)
                .coerceIn(0f, 1f)
        } else {
            0.5f
        },
        topYFraction = if (bounds.containerHeightPx > 0f) {
            (clamped.topYPx / bounds.containerHeightPx)
                .coerceIn(0f, 1f)
        } else {
            0f
        }
    )
}

/**
 * Move-drag ownership (Notes 42/55): while a drag moves the
 * island, the pill/body swipe observers stand down for that
 * same gesture, so one finger never both moves the island
 * and flips a page / hides it. Later gestures swipe again.
 * Sliders keep their own ownership registry untouched.
 */
class IslandMoveOwnership {
    private var moveActive: Boolean = false
    private var lastMoveEndMillis: Long = Long.MIN_VALUE

    fun onMoveDragStart(nowMillis: Long) {
        moveActive = true
        @Suppress("UNUSED_EXPRESSION") nowMillis
    }

    fun onMoveDragEnd(nowMillis: Long) {
        moveActive = false
        lastMoveEndMillis = nowMillis
    }

    /** True when a swipe starting at [gestureStartMillis]
     * may act (no move drag carried this gesture). */
    fun swipeAllowed(gestureStartMillis: Long): Boolean =
        !moveActive && lastMoveEndMillis < gestureStartMillis
}

/** Process-wide move ownership: one island, one registry. */
object IslandMoveDragOwnership {
    val ownership = IslandMoveOwnership()
    fun moveStart(nowMillis: Long = System.currentTimeMillis()) =
        ownership.onMoveDragStart(nowMillis)
    fun moveEnd(nowMillis: Long = System.currentTimeMillis()) =
        ownership.onMoveDragEnd(nowMillis)
    fun swipeAllowed(gestureStartMillis: Long): Boolean =
        ownership.swipeAllowed(gestureStartMillis)
}

/**
 * vc278 (Note 34): compact island video box. Height is capped
 * well under the old fixed 190dp and scales with the card-size
 * setting, so the size setting really shrinks the video card;
 * compact (landscape phone) caps lower so every row fits the
 * card height cap with nothing clipped. Aspect is preserved;
 * a portrait clip gets a narrow box the card hugs, never a
 * tall still in a wide dead-space card.
 * Returns (widthDp, heightDp).
 */
fun islandVideoBoxDp(
    maxWidthDp: Float,
    aspect: Float,
    scalePercent: Float,
    compact: Boolean
): Pair<Float, Float> {
    val scale = scalePercent.coerceIn(60f, 100f) / 100f
    val safeAspect = aspect.coerceIn(9f / 16f, 21f / 9f)
    val heightCap = (if (compact) 84f else 132f) * scale
    val widthCap = maxWidthDp.coerceAtLeast(80f)
    var height = minOf(heightCap, widthCap / safeAspect)
    var width = height * safeAspect
    if (width > widthCap) {
        width = widthCap
        height = width / safeAspect
    }
    return width to height
}

/**
 * vc278 (Note 55): the island swipe map, one pure decision.
 * Pill sideways and card-body sideways switch media <->
 * transfers (remembered page); artwork/title/video sideways
 * switches next/previous item; pill up hides, pill down
 * expands, card-body up collapses. Small or diagonal drags
 * do nothing, so taps, sliders and the move-drag keep their
 * gestures. Thresholds match the shipped observers (60px
 * pill, 90px body/track, horizontal-dominant).
 */
enum class IslandSwipeZone { PILL, CARD_BODY, TRACK }

enum class IslandSwipeAction {
    NONE, PAGE_FORWARD, PAGE_BACK, NEXT, PREVIOUS,
    HIDE, EXPAND, COLLAPSE
}

fun islandSwipeAction(
    zone: IslandSwipeZone,
    dragX: Float,
    dragY: Float
): IslandSwipeAction {
    val horizontalThreshold = if (zone == IslandSwipeZone.PILL) {
        60f
    } else {
        90f
    }
    val dominance = if (zone == IslandSwipeZone.PILL) 1.0f else 1.6f
    val horizontal = kotlin.math.abs(dragX) > horizontalThreshold &&
        kotlin.math.abs(dragX) > kotlin.math.abs(dragY) * dominance
    if (horizontal) {
        return when (zone) {
            IslandSwipeZone.TRACK ->
                if (dragX < 0f) {
                    IslandSwipeAction.NEXT
                } else {
                    IslandSwipeAction.PREVIOUS
                }
            IslandSwipeZone.PILL, IslandSwipeZone.CARD_BODY ->
                if (dragX < 0f) {
                    IslandSwipeAction.PAGE_FORWARD
                } else {
                    IslandSwipeAction.PAGE_BACK
                }
        }
    }
    return when (zone) {
        IslandSwipeZone.PILL -> when {
            dragY < -40f && kotlin.math.abs(dragY) >
                kotlin.math.abs(dragX) -> IslandSwipeAction.HIDE
            dragY > 40f && kotlin.math.abs(dragY) >
                kotlin.math.abs(dragX) -> IslandSwipeAction.EXPAND
            else -> IslandSwipeAction.NONE
        }
        IslandSwipeZone.CARD_BODY ->
            if (dragY < -60f) {
                IslandSwipeAction.COLLAPSE
            } else {
                IslandSwipeAction.NONE
            }
        IslandSwipeZone.TRACK -> IslandSwipeAction.NONE
    }
}

/**
 * vc278 (Note 55): track-swipe ownership, same shape as the
 * slider registry — a sideways swipe that started on the
 * artwork/title/video owns the gesture, so the card-body
 * observer must not also flip media<->transfers for it.
 */
object IslandTrackSwipeOwnership {
    private val ownership = IslandGestureOwnership()
    fun trackSwipeDown(
        nowMillis: Long = System.currentTimeMillis()
    ) {
        ownership.onSliderDown(nowMillis)
    }
    fun bodySwipeAllowed(gestureStartMillis: Long): Boolean =
        ownership.bodySwipeAllowed(gestureStartMillis)
}
