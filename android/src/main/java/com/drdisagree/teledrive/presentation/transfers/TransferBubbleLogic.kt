package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle

/**
 * Pure logic for the Android transfer widget — a direct port of the Windows widget's
 * layout, summary and drag-session code (desktop TransferBubbleLayout / TransferStripLayout
 * / TransferBubbleSummary / BubbleDragSession), so both platforms behave the same and the
 * geometry is unit-testable without Compose.
 */

/** A dp offset of a top-left corner from the window's top-left. */
data class BubbleOffset(val x: Float, val y: Float)

/** What the transfer-bubble overlay shows, if anything. */
enum class BubbleVisibility { GONE, TAB, BUBBLE, PANEL }

/**
 * The overlay's visibility decision, in priority order: the Settings master switch wins
 * over everything, fullscreen video hides the widget completely, the user's hide collapses
 * it to the edge pull-tab, otherwise the bubble shows.
 *
 * vc191 S11 (Note 13): while the panel is open the bubble is HIDDEN — the panel is the
 * one overall-% surface on screen. Before this, the panel-open branch composed the
 * panel AND the bubble (bubble last, so drawn over the panel and its pause/close
 * controls), which read as two "overall" bubbles at once. [panelOpen] therefore maps
 * to [BubbleVisibility.PANEL]: panel only, no bubble. Priority stays below the
 * master switch, fullscreen and user-hide: hiding the widget while its panel is open
 * still collapses to the tab (the shell closes the panel on hide anyway).
 */
fun bubbleVisibility(
    enabled: Boolean,
    fullscreen: Boolean,
    userHidden: Boolean,
    panelOpen: Boolean = false
): BubbleVisibility = when {
    !enabled -> BubbleVisibility.GONE
    fullscreen -> BubbleVisibility.GONE
    userHidden -> BubbleVisibility.TAB
    panelOpen -> BubbleVisibility.PANEL
    else -> BubbleVisibility.BUBBLE
}

/**
 * The panel's row list in a STABLE order (vc191 S11): every active and paused task,
 * ordered by creation time, then id as a tie-break. The shared [TransfersUiState]
 * lists arrive in the Transfers screen's progress-descending order, which reshuffles
 * rows on every progress tick; the panel re-sorts its own copy so rows keep their
 * places while their values update in place. Content is unchanged — same tasks,
 * same fields — only the panel's presentation order is stable.
 */
fun panelListedTasks(state: TransfersUiState): List<TransferTask> =
    (state.active + state.paused).sortedWith(
        compareBy<TransferTask> { it.createdAt }.thenBy { it.id }
    )

/**
 * The panel queue row's session totals, as the two byte values the row renders —
 * deliberately WITHOUT direction glyphs (vc212).
 *
 * Root cause of the garble that survived vc191's and vc210's rewrites of this
 * line: the old [queueTotalsLine] embedded the unicode arrows U+2191/U+2193 as
 * TEXT inside the panel's single [androidx.compose.material3.Text]. Those two
 * glyphs are the only arrows in the whole widget drawn as text — every other
 * arrow (the strip's ↑/↓, the direction rows', the panel rows') is a Material
 * vector Icon, and in Pranto's vc211 screenshot every Icon arrow renders
 * perfectly while the queue line shows exactly two broken fragments, "ij" and
 * "′", at exactly the two arrow positions, with both byte values intact
 * ("Queue · 0 waiting  ij 9.9 GB  ′ 167.4 MB"). The fragments sat at the arrow
 * positions in the vc190/vc191 recordings too ("ij 331.5 MB ʹ 46.8 MB" — see
 * the vc191 test's own comment), through BOTH line compositions (two-Text Row
 * in vc191, single Text in vc210), because neither rewrite touched the glyphs:
 * the device's text-font fallback renders U+2191/U+2193 as clipped fragments
 * inside this line's text layout. The fix removes the glyphs from the text
 * path entirely: the composable draws the two arrows as the same Material
 * Icons the rest of the widget uses, and this function supplies only the
 * byte strings, formatted by [Formatters.bytes] like every other surface.
 */
fun queueTotalsParts(
    uploadedTotalBytes: Long,
    downloadedTotalBytes: Long
): Pair<String, String> =
    Formatters.bytes(uploadedTotalBytes) to Formatters.bytes(downloadedTotalBytes)

/** Pure layout math for the transfer bubble, in dp (ported from the Windows layout). */
object TransferBubbleLayout {
    // vc214: the resting form is the full circular bubble below — Pranto
    // rejected vc211's edge-docked pill ("that bubble strip is not showing
    // me what i wanna see. It shouldn't hide like that. Make it that circle
    // box like before. No hidden anything."), so the vc211 dock geometry
    // (dockedOffset / dockedPillOffset / DOCK_* constants) is REMOVED, not
    // dormant: there is no reduced or hidden resting form. The bubble rests
    // at its free, user-dragged position (persisted via the store), exactly
    // as in vc210 — he parks it where he wants. The vc212 strip fixes in
    // TransferStripLayout below are untouched by this revert.

    const val BUBBLE_SIZE_DP = 64f

    /** Gap kept between the bubble and every window edge. */
    const val EDGE_MARGIN_DP = 16f

    /** Smallest gap the panel/tab keep from window edges. */
    const val PANEL_MARGIN_DP = 8f

    /** Vertical gap between the bubble and its expanded panel. */
    const val PANEL_GAP_DP = 10f

    const val TAB_WIDTH_DP = 26f
    const val TAB_HEIGHT_DP = 56f

    /** Material 3 Scaffold FAB: size and margin from the window edges. */
    const val FAB_SIZE_DP = 56f
    const val FAB_MARGIN_DP = 16f

    /** Extra air between the bubble's default spot and the FAB's top edge. */
    const val FAB_CLEARANCE_DP = 16f

    /** Distance from the window bottom to the top edge of the FAB. */
    val fabTopFromBottomDp: Float = FAB_MARGIN_DP + FAB_SIZE_DP

    /**
     * The first-run position: bottom-right, sitting above the Create button with
     * [FAB_CLEARANCE_DP] of air — never covering it.
     */
    fun defaultOffset(windowWidth: Float, windowHeight: Float): BubbleOffset {
        val bottomFromWindowBottom = FAB_MARGIN_DP + FAB_SIZE_DP + FAB_CLEARANCE_DP
        return clampOffset(
            x = windowWidth - EDGE_MARGIN_DP - BUBBLE_SIZE_DP,
            y = windowHeight - bottomFromWindowBottom - BUBBLE_SIZE_DP,
            windowWidth = windowWidth,
            windowHeight = windowHeight
        )
    }

    /**
     * Keeps the whole bubble inside the window — including the queued-count
     * badge, which straddles the top-end perimeter and overhangs the 64 dp
     * box by [TransferBubbleFit.BADGE_OVERHANG_DP] on the top and right
     * (vc238 slice E). The reserve is asymmetric because the badge only
     * lives at that corner: the bubble may still park flush left/bottom,
     * and a stored pre-vc238 position at the old top/right extreme is
     * re-clamped by the overhang, never reset.
     */
    fun clampOffset(
        x: Float,
        y: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val maxX = (windowWidth - BUBBLE_SIZE_DP - TransferBubbleFit.BADGE_OVERHANG_DP)
            .coerceAtLeast(0f)
        val maxY = (windowHeight - BUBBLE_SIZE_DP).coerceAtLeast(0f)
        return BubbleOffset(
            x = x.coerceIn(0f, maxX),
            y = y.coerceIn(TransferBubbleFit.BADGE_OVERHANG_DP.coerceAtMost(maxY), maxY)
        )
    }

    /**
     * Read-time validation for a persisted bubble position: a stored point that is
     * non-finite or wholly outside the current window can only be corruption — or a
     * window that moved entirely away from where the position was saved — so it falls
     * back to the default spot instead of being trusted forever. A point at least partly
     * inside the window passes through and is clamped into view as usual.
     */
    fun sanitizePosition(
        raw: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        if (!raw.x.isFinite() || !raw.y.isFinite()) {
            return defaultOffset(windowWidth, windowHeight)
        }
        val partlyInside = raw.x + BUBBLE_SIZE_DP > 0f && raw.x < windowWidth &&
            raw.y + BUBBLE_SIZE_DP > 0f && raw.y < windowHeight
        return if (partlyInside) {
            clampOffset(raw.x, raw.y, windowWidth, windowHeight)
        } else {
            defaultOffset(windowWidth, windowHeight)
        }
    }

    /**
     * One drag step: the delta lands on the *effective* (visible, clamped) offset, never
     * on raw stored state, so state and visible position cannot diverge — and a diverged
     * state cannot appear to jump when the first drag starts.
     */
    fun movedBy(
        effective: BubbleOffset,
        dxDp: Float,
        dyDp: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset = clampOffset(
        effective.x + dxDp, effective.y + dyDp, windowWidth, windowHeight
    )

    /**
     * Where the expanded panel goes: right-aligned with the bubble, above it when that
     * fits (the bubble lives near the bottom by default), otherwise below it; always
     * clamped inside the window with [PANEL_MARGIN_DP] to spare.
     */
    fun panelOffset(
        bubble: BubbleOffset,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val rightAlignedX = bubble.x + BUBBLE_SIZE_DP - panelWidth
        val aboveY = bubble.y - PANEL_GAP_DP - panelHeight
        val belowY = bubble.y + BUBBLE_SIZE_DP + PANEL_GAP_DP
        val y = if (aboveY >= PANEL_MARGIN_DP) aboveY else belowY
        return BubbleOffset(
            x = rightAlignedX.coerceIn(
                PANEL_MARGIN_DP,
                (windowWidth - panelWidth - PANEL_MARGIN_DP).coerceAtLeast(PANEL_MARGIN_DP)
            ),
            y = y.coerceIn(
                PANEL_MARGIN_DP,
                (windowHeight - panelHeight - PANEL_MARGIN_DP).coerceAtLeast(PANEL_MARGIN_DP)
            )
        )
    }

    /**
     * The hidden state's pull-tab: flush against the window edge nearest the bubble's
     * centre, vertically centred on the bubble, clamped inside the window.
     */
    fun tabOffset(
        bubble: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val centerX = bubble.x + BUBBLE_SIZE_DP / 2f
        val centerY = bubble.y + BUBBLE_SIZE_DP / 2f
        val x = if (centerX <= windowWidth / 2f) 0f else windowWidth - TAB_WIDTH_DP
        val y = (centerY - TAB_HEIGHT_DP / 2f)
            .coerceIn(0f, (windowHeight - TAB_HEIGHT_DP).coerceAtLeast(0f))
        return BubbleOffset(x, y)
    }

    /** True when the pull-tab for this bubble position hugs the left edge. */
    fun tabOnLeftEdge(bubble: BubbleOffset, windowWidth: Float): Boolean =
        bubble.x + BUBBLE_SIZE_DP / 2f <= windowWidth / 2f
}

/**
 * vc238 slice E: the bubble's inside geometry — text fit, badge placement
 * and dock clearance — as pure dp math the composable renders from and the
 * unit tests pin.
 *
 * Root cause of Pranto's 2026-12-16 Transfers screenshot: the count text
 * was drawn at fixed type sizes inside the 64 dp circle. "62 of 88" with
 * its direction icon measures ~68 dp at labelLarge bold — wider than the
 * whole bubble, let alone the chord inside the progress ring at that
 * line's height — so the CircleShape surface clipped both lines ("62 of"
 * / "26 left" cut) and the queued badge, aligned TopEnd inside the box,
 * sat on the ring over the text's top corner. The fix never clips and
 * never changes the numbers: the composable measures each line, and
 * [fitScale] shrinks the whole text column by the one factor that puts
 * every line inside the chord at its own height. The badge moves out to
 * straddle the top-end perimeter (with a surface-coloured border, so the
 * ring reads cut around it instead of colliding), clear of every text
 * line; [TransferBubbleLayout.clampOffset] reserves its overhang so
 * bubble + badge stay fully on screen at every edge.
 */
object TransferBubbleFit {

    /** Canvas padding around the progress ring, dp. */
    const val RING_INSET_DP = 3f

    /** Progress ring stroke width, dp. */
    const val RING_STROKE_DP = 4f

    /** Air kept between a text line's ends and the ring's inner edge, dp. */
    const val TEXT_SAFETY_DP = 2f

    /** Radius of the clear disc inside the ring, dp. */
    val innerRadiusDp: Float =
        TransferBubbleLayout.BUBBLE_SIZE_DP / 2f - RING_INSET_DP - RING_STROKE_DP / 2f

    /** Queued-count badge pill height, border included, dp. */
    const val BADGE_HEIGHT_DP = 20f

    /** Surface-coloured border that cuts the ring around the badge, dp. */
    const val BADGE_BORDER_DP = 2f

    /**
     * How far the badge extends past the bubble box at the top and right,
     * dp. Sized so the badge's bottom edge stays above the top text line
     * of even the three-line both-directions column, while its closest
     * corner still overlaps the circle so it reads attached.
     */
    const val BADGE_OVERHANG_DP = 10f

    /**
     * Bottom content clearance a list reserves above its bottom-bar inset
     * so its last row can scroll clear of the bubble at its default dock:
     * shell lift margin over the inset (100 - 88) + FAB zone (88) + bubble
     * (64) = 164, rounded up with air. Mirrored as
     * `TransferBubbleDockClearance` in the shared UI's BottomBarInset.kt,
     * which every list the bubble floats over consumes (Transfers, Files,
     * Gallery, Home, Search, Collection, Trash, Recent). This is the
     * floor; nav-hidden screens reserve more (see dockClearanceDp).
     */
    const val DOCK_CLEARANCE_ABOVE_BOTTOM_BAR_DP = 168f

    /** One measured text line: width at design size, centre offset from the bubble centre. */
    data class Line(val measuredWidthDp: Float, val centerOffsetDp: Float)

    /** An axis-aligned rect in bubble-box dp coordinates (origin = box top-left). */
    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun intersects(other: Rect): Boolean =
            left < other.right && other.left < right &&
                top < other.bottom && other.top < bottom
    }

    /** Usable text width at [centerOffsetDp] from the centre: the inner chord, minus safety. */
    fun chordWidthDp(centerOffsetDp: Float): Float {
        val r = innerRadiusDp
        if (kotlin.math.abs(centerOffsetDp) >= r) return 0f
        val half = kotlin.math.sqrt(r * r - centerOffsetDp * centerOffsetDp)
        return (half * 2f - TEXT_SAFETY_DP * 2f).coerceAtLeast(0f)
    }

    /**
     * The one scale factor (never above 1) that puts every measured line
     * inside its chord. Offsets are taken at design size; scaled lines sit
     * closer to the centre where chords are wider, so the result is
     * conservative — text can only end up with more air, never clipped.
     * There is no floor: at extreme counts the type gets small, but the
     * counts stay exact and whole.
     */
    fun fitScale(lines: List<Line>): Float {
        var scale = 1f
        for (line in lines) {
            if (line.measuredWidthDp > 0f) {
                scale = minOf(scale, chordWidthDp(line.centerOffsetDp) / line.measuredWidthDp)
            }
        }
        return scale
    }

    /** Badge bounds for a pill [badgeWidthDp] wide, in bubble-box coordinates. */
    fun badgeRect(badgeWidthDp: Float): Rect {
        val size = TransferBubbleLayout.BUBBLE_SIZE_DP
        return Rect(
            left = size + BADGE_OVERHANG_DP - badgeWidthDp,
            top = -BADGE_OVERHANG_DP,
            right = size + BADGE_OVERHANG_DP,
            bottom = -BADGE_OVERHANG_DP + BADGE_HEIGHT_DP
        )
    }

    /** Bounds of a centred text line, in bubble-box coordinates. */
    fun textLineRect(scaledWidthDp: Float, centerOffsetDp: Float, lineHeightDp: Float): Rect {
        val centre = TransferBubbleLayout.BUBBLE_SIZE_DP / 2f
        val lineCentreY = centre + centerOffsetDp
        return Rect(
            left = centre - scaledWidthDp / 2f,
            top = lineCentreY - lineHeightDp / 2f,
            right = centre + scaledWidthDp / 2f,
            bottom = lineCentreY + lineHeightDp / 2f
        )
    }

    /**
     * Clearance to reserve above a bottom-bar inset of [bottomBarInsetDp].
     * Checker fix: this follows the bubble's presence and lift, never
     * the nav inset — nav-hidden screens (Transfers/Search/Collection/
     * Trash/Recent) inset 0 while the dock top still floats 252dp up
     * (100 lift + 88 FAB zone + 64 bubble), so gating on inset>0
     * reserved nothing there. Mini/selection lifts raise the bubble
     * without growing a nav-hidden inset by the same amount, so the
     * total is computed from the lift stack. Mirrors
     * transferBubbleDockClearance in the shared UI's BottomBarInset.kt.
     */
    fun dockClearanceDp(
        bottomBarInsetDp: Float,
        bubblePresent: Boolean,
        miniVisible: Boolean = false,
        selectionLiftDp: Float = 0f
    ): Float {
        if (!bubblePresent) return 0f
        val bubbleTopFromWindowBottom = 100f +
            (if (miniVisible) 112f else 0f) + selectionLiftDp +
            88f + TransferBubbleLayout.BUBBLE_SIZE_DP + 4f
        return maxOf(
            DOCK_CLEARANCE_ABOVE_BOTTOM_BAR_DP,
            bubbleTopFromWindowBottom - bottomBarInsetDp
        )
    }
}

/**
 * The bubble's drag lifecycle as pure state, kept Compose-free so the gesture hardening
 * is unit-testable: a drag begins by remembering the pre-drag offset; completing a drag
 * yields the final offset exactly once (the shell persists it); cancelling a drag yields
 * the pre-drag offset (the shell restores it) and persists nothing — a phantom or
 * interrupted drag can never move the bubble permanently.
 */
class BubbleDragSession {

    private var startOffset: BubbleOffset? = null

    /** True between [begin] and the drag's completion or cancellation. */
    val active: Boolean get() = startOffset != null

    /** Arms a drag at [offset] — the visible, clamped position. */
    fun begin(offset: BubbleOffset) {
        startOffset = offset
    }

    /**
     * The drag ended with a pointer-up. Returns the offset to persist, or null when no
     * drag was in progress (nothing to persist).
     */
    fun complete(finalOffset: BubbleOffset): BubbleOffset? =
        startOffset?.let {
            startOffset = null
            finalOffset
        }

    /**
     * The drag was cancelled — pointer cancel, or the tracked change vanished without an
     * up. Returns the pre-drag offset to restore, or null when no drag was in progress.
     * Never persists.
     */
    fun cancel(): BubbleOffset? =
        startOffset?.also { startOffset = null }
}

/** Pure layout math for the bottom-strip transfer widget, in dp (ported from Windows). */
object TransferStripLayout {

    /** The bar never grows past this wide, however wide the window is. */
    const val MAX_WIDTH_DP = 560f

    /** Air kept between the bar and the window's side edges. */
    const val SIDE_MARGIN_DP = 16f

    /** The bar floats this far above the window's bottom edge. */
    const val BOTTOM_MARGIN_DP = 10f

    /**
     * vc189 Note 9: the strip is compact — 36 dp tall instead of 44. The row's
     * content (labelMedium speeds, bodySmall count, 6 dp progress bar, 18 dp
     * chevron) centres comfortably in 36 dp, and the bar is one wide tap
     * target end to end, so the smaller height stays easy to hit while the
     * strip's footprint over the file lists shrinks by ~23% (36 + 10 margin
     * vs 44 + 12). Content and tap behaviour are unchanged.
     */
    const val BAR_HEIGHT_DP = 36f

    /** The hidden state's handle tab. */
    const val TAB_WIDTH_DP = 84f
    const val TAB_HEIGHT_DP = 24f

    /** Vertical gap between the bar and the panel it expands into. */
    const val PANEL_GAP_DP = 8f

    fun stripWidth(windowWidth: Float): Float =
        minOf(MAX_WIDTH_DP, (windowWidth - SIDE_MARGIN_DP * 2f).coerceAtLeast(0f))

    /** Top-left of the bar: horizontally centred, [BOTTOM_MARGIN_DP] off the bottom. */
    fun stripOffset(windowWidth: Float, windowHeight: Float): BubbleOffset = BubbleOffset(
        x = (windowWidth - stripWidth(windowWidth)) / 2f,
        y = (windowHeight - BOTTOM_MARGIN_DP - BAR_HEIGHT_DP).coerceAtLeast(0f)
    )

    /** Top-left of the handle tab: centred, flush with the bottom edge. */
    fun tabOffset(windowWidth: Float, windowHeight: Float): BubbleOffset = BubbleOffset(
        x = (windowWidth - TAB_WIDTH_DP) / 2f,
        y = (windowHeight - TAB_HEIGHT_DP).coerceAtLeast(0f)
    )

    /**
     * Where the expanded panel goes: centred on the strip, directly above it, clamped
     * inside the window with [TransferBubbleLayout.PANEL_MARGIN_DP] to spare.
     */
    fun panelOffset(
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset = panelOffset(
        strip = stripOffset(windowWidth, windowHeight),
        panelWidth = panelWidth,
        panelHeight = panelHeight,
        windowWidth = windowWidth,
        windowHeight = windowHeight
    )

    /**
     * vc208 F3: the same panel placement, anchored on the strip's CURRENT
     * top-left (the strip is draggable now, so the panel follows the bar
     * instead of the first-run spot).
     */
    fun panelOffset(
        strip: BubbleOffset,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val margin = TransferBubbleLayout.PANEL_MARGIN_DP
        return BubbleOffset(
            x = (strip.x + stripWidth(windowWidth) / 2f - panelWidth / 2f).coerceIn(
                margin,
                (windowWidth - panelWidth - margin).coerceAtLeast(margin)
            ),
            y = (strip.y - PANEL_GAP_DP - panelHeight).coerceIn(
                margin,
                (windowHeight - panelHeight - margin).coerceAtLeast(margin)
            )
        )
    }

    // vc208 F3: the strip is FREE — the user drags it wherever they want
    // (field complaint vc207: the fixed spot sat too high to reach
    // comfortably, so the bar kept having to be closed with its (x)).
    // The persisted value is a DELTA from the default [stripOffset]:
    // a zero delta is exactly today's default position behaviour, and a
    // delta survives window-size changes sanely (the bar keeps its
    // displacement from home instead of an absolute spot that may no
    // longer exist). All math here is pure, mirroring the bubble's
    // clamp / sanitize / movedBy discipline above.

    /** Keeps the whole bar inside the window at the given [stripWidth]. */
    fun clampStripOffset(
        x: Float,
        y: Float,
        windowWidth: Float,
        windowHeight: Float,
        stripWidth: Float
    ): BubbleOffset = BubbleOffset(
        x = x.coerceIn(0f, (windowWidth - stripWidth).coerceAtLeast(0f)),
        y = y.coerceIn(0f, (windowHeight - BAR_HEIGHT_DP).coerceAtLeast(0f))
    )

    /**
     * The bar's effective top-left for a persisted [delta] (null = never
     * dragged): the default spot displaced by the delta, validated by
     * [sanitizeStripDelta] and clamped fully inside the current window.
     */
    fun resolveStripOffset(
        delta: BubbleOffset?,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val base = stripOffset(windowWidth, windowHeight)
        if (delta == null) return base
        val clean = sanitizeStripDelta(delta, windowWidth, windowHeight)
        return clampStripOffset(
            base.x + clean.x, base.y + clean.y,
            windowWidth, windowHeight, stripWidth(windowWidth)
        )
    }

    /**
     * Read-time validation for a persisted strip delta, the strip analogue
     * of [TransferBubbleLayout.sanitizePosition]: a non-finite delta is
     * corruption, and a delta that would put the bar wholly outside the
     * current window (saved on a bigger window, say) falls back to zero —
     * the default spot — instead of stranding the bar off-screen. A delta
     * landing the bar at least partly inside passes through, re-clamped so
     * the whole bar is on screen, expressed again as a delta.
     */
    fun sanitizeStripDelta(
        raw: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        if (!raw.x.isFinite() || !raw.y.isFinite()) return BubbleOffset(0f, 0f)
        val base = stripOffset(windowWidth, windowHeight)
        val width = stripWidth(windowWidth)
        val candidateX = base.x + raw.x
        val candidateY = base.y + raw.y
        val partlyInside = candidateX + width > 0f && candidateX < windowWidth &&
            candidateY + BAR_HEIGHT_DP > 0f && candidateY < windowHeight
        if (!partlyInside) return BubbleOffset(0f, 0f)
        val clamped = clampStripOffset(
            candidateX, candidateY, windowWidth, windowHeight, width
        )
        return BubbleOffset(clamped.x - base.x, clamped.y - base.y)
    }

    /**
     * One drag step for the strip: the delta lands on the *effective*
     * (visible, clamped) offset, never on raw stored state — the same
     * discipline as [TransferBubbleLayout.movedBy].
     */
    fun stripMovedBy(
        effective: BubbleOffset,
        dxDp: Float,
        dyDp: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset = clampStripOffset(
        effective.x + dxDp, effective.y + dyDp,
        windowWidth, windowHeight, stripWidth(windowWidth)
    )

    /** The delta to persist for an effective (visible) top-left. */
    fun deltaForOffset(
        effective: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val base = stripOffset(windowWidth, windowHeight)
        return BubbleOffset(effective.x - base.x, effective.y - base.y)
    }

    // vc212: the strip and its opened panel are never on screen together.
    //
    // Root cause of the vc211 field overlap: StripShell composed the panel
    // AND, unconditionally after it, the strip bar — composition order is
    // z-order in the shell's Box, so the bar drew ON TOP of the panel
    // wherever their bounds intersected, and the panel's own drag clamp
    // (TransferPanelLayout, window-only) lets the panel's bottom band —
    // where the "Open Transfers" button lives — slide into the bar's band
    // ([stripOffset] y .. +BAR_HEIGHT_DP). The screenshot shows exactly
    // that: the bar cutting the purple button in half, the panel's bottom
    // continuing below the bar over the bottom navigation. The bubble shell
    // never had this defect because its visibility machine replaces the
    // bubble with the panel (BubbleVisibility.PANEL); the strip shell now
    // follows the same rule.

    /**
     * Whether the collapsed bar itself is composed: only while the panel is
     * closed and the widget is not user-hidden. While the panel is open the
     * bar is NOT composed at all, so no placement of either surface can put
     * one over the other.
     */
    fun stripBarVisible(panelOpen: Boolean, userHidden: Boolean): Boolean =
        !panelOpen && !userHidden

    /**
     * The height budget the strip shell hands the opened panel as its
     * window height: the real (nav-lifted) window height minus the strip's
     * own home band ([BAR_HEIGHT_DP] + [BOTTOM_MARGIN_DP]) and the
     * [PANEL_GAP_DP] above it. The panel's anchor already sits above the
     * bar; with this budget its vc210 drag clamp also cannot pull the
     * panel's bottom into the band the bar returns to when the panel
     * closes, nor down over the navigation area the shell's window height
     * already excludes.
     */
    fun panelWindowHeight(windowHeight: Float): Float =
        (windowHeight - BAR_HEIGHT_DP - BOTTOM_MARGIN_DP - PANEL_GAP_DP)
            .coerceAtLeast(0f)
}

/**
 * vc210: pure layout math for the OPENED transfers panel's own drag.
 *
 * vc208 made the collapsed STRIP draggable — the wrong element: the user's
 * clarification (2026-12-05 23:55) is that the OPENED PANEL is what they grab
 * and move. The panel therefore gets the strip's exact discipline, extended:
 * the persisted value is a DELTA from the panel's anchor (the spot the owning
 * shell — bubble or strip — would have placed it at untouched), so a zero /
 * absent delta is exactly the pre-vc210 anchored behaviour, and the delta
 * survives anchor and window-size changes sanely. The visible offset is the
 * sanitized, clamped resolution of anchor + delta on every frame; raw delta
 * state is never snapped by a transient shrink (the vc191 S11 discipline).
 */
object TransferPanelLayout {

    /** Keeps the whole panel inside the window, with the panel margin to spare. */
    fun clampPanelOffset(
        x: Float,
        y: Float,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val margin = TransferBubbleLayout.PANEL_MARGIN_DP
        return BubbleOffset(
            x = x.coerceIn(
                margin,
                (windowWidth - panelWidth - margin).coerceAtLeast(margin)
            ),
            y = y.coerceIn(
                margin,
                (windowHeight - panelHeight - margin).coerceAtLeast(margin)
            )
        )
    }

    /**
     * The panel's effective top-left for a persisted [delta] (null = never
     * dragged): the [anchor] displaced by the delta, validated by
     * [sanitizePanelDelta] and clamped fully inside the current window.
     */
    fun resolvePanelOffset(
        anchor: BubbleOffset,
        delta: BubbleOffset?,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        if (delta == null) {
            return clampPanelOffset(
                anchor.x, anchor.y, panelWidth, panelHeight, windowWidth, windowHeight
            )
        }
        val clean = sanitizePanelDelta(
            delta, anchor, panelWidth, panelHeight, windowWidth, windowHeight
        )
        return clampPanelOffset(
            anchor.x + clean.x, anchor.y + clean.y,
            panelWidth, panelHeight, windowWidth, windowHeight
        )
    }

    /**
     * Read-time validation for a persisted panel delta, the panel analogue of
     * [TransferStripLayout.sanitizeStripDelta]: a non-finite delta is
     * corruption, and a delta that would put the panel wholly outside the
     * current window falls back to zero — the anchored spot — instead of
     * stranding the panel off-screen. A delta landing the panel at least
     * partly inside passes through, re-clamped so the whole panel is on
     * screen, expressed again as a delta from [anchor].
     */
    fun sanitizePanelDelta(
        raw: BubbleOffset,
        anchor: BubbleOffset,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        if (!raw.x.isFinite() || !raw.y.isFinite()) return BubbleOffset(0f, 0f)
        val candidateX = anchor.x + raw.x
        val candidateY = anchor.y + raw.y
        val partlyInside = candidateX + panelWidth > 0f && candidateX < windowWidth &&
            candidateY + panelHeight > 0f && candidateY < windowHeight
        if (!partlyInside) return BubbleOffset(0f, 0f)
        val clamped = clampPanelOffset(
            candidateX, candidateY, panelWidth, panelHeight, windowWidth, windowHeight
        )
        return BubbleOffset(clamped.x - anchor.x, clamped.y - anchor.y)
    }

    /**
     * One drag step for the panel: the delta lands on the *effective*
     * (visible, clamped) offset, never on raw stored state — the same
     * discipline as [TransferBubbleLayout.movedBy].
     */
    fun panelMovedBy(
        effective: BubbleOffset,
        dxDp: Float,
        dyDp: Float,
        panelWidth: Float,
        panelHeight: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset = clampPanelOffset(
        effective.x + dxDp, effective.y + dyDp,
        panelWidth, panelHeight, windowWidth, windowHeight
    )

    /** The delta to persist for an effective (visible) top-left. */
    fun deltaForPanelOffset(
        effective: BubbleOffset,
        anchor: BubbleOffset
    ): BubbleOffset = BubbleOffset(effective.x - anchor.x, effective.y - anchor.y)
}

/**
 * Everything the transfer widget renders, derived from [TransfersUiState] — the exact
 * state the Transfers screen renders. Presentation arithmetic only: sums and counts over
 * the screen's own task lists. Direction follows the app-wide convention: incoming =
 * DOWNLOAD/RESTORE, outgoing = UPLOAD/BACKUP (see TransferType.isIncoming) — plus
 * report-only ARCHIVE_DOWNLOAD rows, which are downloads in every user-visible
 * sense and count as such here (vc181 A2; they were previously bucketed as
 * uploads because isIncoming is false for them). A RUNNING
 * task whose last progress update is older than [SPEED_STALE_AFTER_MS] displays speed 0 —
 * the same rule, with the same threshold, as the Transfers screen.
 */
data class TransferBubbleSummary(
    val hasUnfinishedWork: Boolean,
    /**
     * vc234: batch item counts per direction ("12 of 131 uploaded · 119
     * left") from [TransferProgressSession]. Every percent/ring/bar in the
     * widget derives from these counts. The old overall percent divided
     * unfinished transferred bytes by unfinished total bytes; finished
     * items left both sides of that ratio, so it sat at 0% through most of
     * a large batch while uploads visibly completed.
     */
    val counts: TransferProgressCounts,
    val overallProgress: Float,
    val uploadingActive: Int,
    val uploadingSpeedBytesPerSecond: Long,
    val uploadingTransferredBytes: Long,
    val uploadingTotalBytes: Long,
    val downloadingActive: Int,
    val downloadingSpeedBytesPerSecond: Long,
    val downloadingTransferredBytes: Long,
    val downloadingTotalBytes: Long,
    val queuedCount: Int,
    val pausedCount: Int,
    val uploadedTotalBytes: Long,
    val downloadedTotalBytes: Long,
    val anyRunning: Boolean,
    val anyQueued: Boolean,
    /**
     * vc261 widget family: exact counts for the honest chips —
     * running is rows actually running, failed is the DB failed
     * count, never capped-list sizes when the aggregate landed.
     */
    val runningCount: Int = 0,
    val failedCount: Int = 0,
    /** Completed history rows (Clear done enablement), exact. */
    val completedHistoryCount: Int = 0,
    /** Plain stage word while running work moves no bytes yet. */
    val stageLabel: String? = null
) {
    val anyCancellable: Boolean
        get() = anyRunning || anyQueued || pausedCount > 0

    /**
     * vc212: whether an overall percentage means anything right now. It does
     * only while unfinished work exists; in the idle state (nothing active,
     * nothing paused, no unfinished totals) the panel header shows NO
     * percentage at all instead of the stale "100%" the old summary produced
     * by reporting idle as complete (see [summarizeTransfers]).
     */
    val hasOverallProgress: Boolean
        get() = hasUnfinishedWork

    /** vc234: count fraction of the uploading batch (done / total). */
    val uploadingProgress: Float
        get() = counts.uploading.progress

    /** vc234: count fraction of the downloading batch (done / total). */
    val downloadingProgress: Float
        get() = counts.downloading.progress
}

fun summarizeTransfers(
    state: TransfersUiState,
    nowMillis: Long,
    counts: TransferProgressCounts = TransferProgressCounts()
): TransferBubbleSummary {
    val unfinished = state.active + state.paused
    val uploading = unfinished.filter { !it.type.isIncoming && !it.type.isReportOnly }
    val downloading = unfinished.filter { it.type.isIncoming || it.type.isReportOnly }

    fun List<TransferTask>.running(): List<TransferTask> =
        filter { it.state == TransferState.RUNNING }

    fun List<TransferTask>.speed(): Long = sumOf { effectiveSpeedBytesPerSecond(it, nowMillis) }

    // vc189 Note 17 §5.4.2 (L10): byte totals come from the DB aggregate
    // when it has arrived — the section lists above are capped at 200 rows
    // by the view model, so their sums silently under-report a large queue.
    // Counts and speeds still derive from the visible rows (they are state
    // counts, exact for what is shown); only byte totals switch source.
    val totals = state.unfinishedTotals
    // vc261: exact state counts from the same DB aggregate (vc240
    // header counts / vc241 global counts), so the family chips
    // stay honest past the 200-row list cap and under a Transfers
    // search filter. Older totals constructions carry zero counts;
    // only trust the aggregate counts when it carries any, else
    // fall back to the visible rows exactly as before.
    val totalsCountsPresent = totals != null && (
        totals.runningUploadingCount + totals.runningDownloadingCount +
            totals.queuedCount + totals.pausedCount + totals.failedCount +
            totals.completedCount + totals.uploadingUnfinishedCount +
            totals.downloadingUnfinishedCount > 0
        )
    val runningUploading = if (totalsCountsPresent) {
        totals!!.runningUploadingCount
    } else {
        uploading.running().size
    }
    val runningDownloading = if (totalsCountsPresent) {
        totals!!.runningDownloadingCount
    } else {
        downloading.running().size
    }
    val queuedExact = if (totalsCountsPresent) {
        totals!!.queuedCount
    } else {
        state.active.count { it.state == TransferState.QUEUED }
    }
    val pausedExact = if (totalsCountsPresent) {
        totals!!.pausedCount
    } else {
        state.paused.size
    }
    val failedExact = if (totalsCountsPresent) {
        totals!!.failedCount
    } else {
        state.failed.size
    }
    // Stage word only while nothing is actually moving bytes:
    // a preparing/sealing row beside a moving one must not
    // relabel the whole widget as waiting.
    val anySpeed = uploading.speed() + downloading.speed() > 0
    val stageLabel = if (anySpeed) {
        null
    } else {
        state.active.firstOrNull {
            it.state == TransferState.RUNNING && it.stage != null
        }?.stage?.let { stage ->
            when (stage) {
                TransferStage.PREPARING -> "Preparing…"
                TransferStage.SEALING -> "Sealing…"
                TransferStage.JOINING -> "Joining…"
                TransferStage.VERIFYING -> "Verifying…"
            }
        }
    }

    return TransferBubbleSummary(
        hasUnfinishedWork = unfinished.isNotEmpty() || (totals != null && totals.totalBytes > 0),
        counts = counts,
        // vc234: overall progress is the batch count fraction (done /
        // total across both directions), shown beside those counts. The
        // old unfinished-only byte ratio sat at 0% through most of a large
        // batch because finished items left both sides of it. vc212 still
        // holds: idle is 0, not 1 — with nothing unfinished there is no
        // progress to report and the header hides the percentage entirely
        // ([TransferBubbleSummary.hasOverallProgress]); the counts session
        // also resets to empty at idle, so this is 0f there by construction.
        overallProgress = counts.overall.progress,
        uploadingActive = runningUploading,
        uploadingSpeedBytesPerSecond = uploading.speed(),
        uploadingTransferredBytes = totals?.uploadingTransferredBytes
            ?: uploading.sumOf { it.transferredBytes },
        uploadingTotalBytes = totals?.uploadingTotalBytes ?: uploading.sumOf { it.sizeBytes },
        downloadingActive = runningDownloading,
        downloadingSpeedBytesPerSecond = downloading.speed(),
        downloadingTransferredBytes = totals?.downloadingTransferredBytes
            ?: downloading.sumOf { it.transferredBytes },
        downloadingTotalBytes = totals?.downloadingTotalBytes ?: downloading.sumOf { it.sizeBytes },
        queuedCount = queuedExact,
        pausedCount = pausedExact,
        uploadedTotalBytes = state.completed
            .filter { !it.type.isIncoming && !it.type.isReportOnly }
            .sumOf { it.transferredBytes },
        downloadedTotalBytes = state.completed
            .filter { it.type.isIncoming || it.type.isReportOnly }
            .sumOf { it.transferredBytes },
        anyRunning = runningUploading + runningDownloading > 0,
        anyQueued = queuedExact > 0,
        runningCount = runningUploading + runningDownloading,
        failedCount = failedExact,
        completedHistoryCount = if (totalsCountsPresent) {
            totals!!.completedCount
        } else {
            state.completed.size
        },
        stageLabel = stageLabel
    )
}

/** Mirrors TransfersScreen's SPEED_STALE_AFTER_MS (same rule, same value). */
internal const val SPEED_STALE_AFTER_MS = 5_000L

/**
 * The speed the UI may show for [task] at [nowMillis]: the engine's rate for a RUNNING
 * task, zeroed when the task's last progress update is older than [SPEED_STALE_AFTER_MS]
 * and for every non-running state.
 */
internal fun effectiveSpeedBytesPerSecond(task: TransferTask, nowMillis: Long): Long =
    when {
        task.state != TransferState.RUNNING -> 0L
        task.speedBytesPerSecond > 0L &&
            nowMillis - task.updatedAt > SPEED_STALE_AFTER_MS -> 0L
        else -> task.speedBytesPerSecond
    }

/** The widget's colour presets resolved to actual accents (ported from Windows). */
data class WidgetAccent(val accent: Color, val onAccent: Color)

/** [TransferWidgetColor.APP_ACCENT] resolves to null: "use the app's Material accent". */
fun widgetAccent(preset: TransferWidgetColor): WidgetAccent? = when (preset) {
    TransferWidgetColor.APP_ACCENT -> null
    TransferWidgetColor.ORANGE -> WidgetAccent(Color(0xFFFF7000), Color.White)
    TransferWidgetColor.BLUE -> WidgetAccent(Color(0xFF2563EB), Color.White)
    TransferWidgetColor.GREEN -> WidgetAccent(Color(0xFF16A34A), Color.White)
    TransferWidgetColor.PURPLE -> WidgetAccent(Color(0xFF7C3AED), Color.White)
    TransferWidgetColor.GRAPHITE -> WidgetAccent(Color(0xFF4B5563), Color.White)
}

/**
 * Strip headline counts (2026-12-24): running is rows actually
 * running, waiting is queued — never queued+running+paused
 * relabelled "active".
 */
fun transferRunningWaitingLabel(
    running: Int,
    waiting: Int,
    paused: Int
): String = when {
    running > 0 && waiting > 0 -> "$running running · $waiting waiting"
    running > 0 -> "$running running"
    waiting > 0 -> "$waiting waiting"
    paused > 0 -> "$paused paused"
    else -> "No active transfers"
}

/**
 * vc261: the family faces' plain facts from this summary. Done is
 * the current batch's finished count (vc234 session), percent is
 * the batch count fraction, speeds stay per-direction apart for
 * the Island. Byte totals are unfinished-only (queue included)
 * and feed only the ETA / panel totals line.
 */
fun TransferBubbleSummary.toWidgetFacts(): WidgetSummaryFacts =
    WidgetSummaryFacts(
        activeCount = runningCount + queuedCount,
        runningCount = runningCount,
        queuedCount = queuedCount,
        pausedCount = pausedCount,
        failedCount = failedCount,
        doneCount = counts.overall.done,
        uploadingRunning = uploadingActive,
        downloadingRunning = downloadingActive,
        progress = overallProgress,
        hasProgress = hasOverallProgress && counts.overall.hasWork,
        transferredBytes = uploadingTransferredBytes + downloadingTransferredBytes,
        totalBytes = uploadingTotalBytes + downloadingTotalBytes,
        speedBytesPerSecond =
            uploadingSpeedBytesPerSecond + downloadingSpeedBytesPerSecond,
        uploadSpeedBytesPerSecond = uploadingSpeedBytesPerSecond,
        downloadSpeedBytesPerSecond = downloadingSpeedBytesPerSecond,
        stageLabel = stageLabel
    )

/** Legacy single style -> the family kind it migrates to. */
fun legacyWidgetKind(style: TransferWidgetStyle): TransferWidgetKind =
    when (style) {
        TransferWidgetStyle.BOTTOM_STRIP -> TransferWidgetKind.CLEAN_CARD
        TransferWidgetStyle.BUBBLE -> TransferWidgetKind.CAPSULE
    }

/**
 * Legacy single colour -> the sixteen presets, so an existing
 * colour choice survives the family upgrade. APP_ACCENT followed
 * the theme, so it becomes the kind's default accent (null).
 */
fun legacyWidgetColourSpec(color: TransferWidgetColor): WidgetColourSpec? =
    when (color) {
        TransferWidgetColor.APP_ACCENT -> null
        TransferWidgetColor.ORANGE -> WidgetColourSpec(preset = 0)
        TransferWidgetColor.BLUE -> WidgetColourSpec(preset = 7)
        TransferWidgetColor.GREEN -> WidgetColourSpec(preset = 4)
        TransferWidgetColor.PURPLE -> WidgetColourSpec(preset = 9)
        TransferWidgetColor.GRAPHITE -> WidgetColourSpec(preset = 13)
    }

/**
 * Legacy dragged spot -> centre-fraction anchor for the migrated
 * kind. The bubble stored an absolute dp top-left, the strip a
 * delta from its centred home; both are approximated against a
 * nominal phone content rect for one restart, then the first
 * drag/snap writes an exact centre. Null = never dragged, the
 * kind's default anchor applies.
 */
fun legacyWidgetAnchor(
    style: TransferWidgetStyle,
    bubblePosition: BubbleOffset?,
    stripDelta: BubbleOffset?,
    contentWidthDp: Float = 400f,
    contentHeightDp: Float = 700f
): Pair<Float, Float>? {
    val width = contentWidthDp.coerceAtLeast(1f)
    val height = contentHeightDp.coerceAtLeast(1f)
    return when (style) {
        TransferWidgetStyle.BUBBLE -> bubblePosition?.let { pos ->
            val size = TransferBubbleLayout.BUBBLE_SIZE_DP
            ((pos.x + size / 2f) / width).coerceIn(0f, 1f) to
                ((pos.y + size / 2f) / height).coerceIn(0f, 1f)
        }
        TransferWidgetStyle.BOTTOM_STRIP -> stripDelta?.let { delta ->
            val home = TransferStripLayout.stripOffset(width, height)
            val barWidth = TransferStripLayout.stripWidth(width)
            ((home.x + delta.x + barWidth / 2f) / width).coerceIn(0f, 1f) to
                ((home.y + delta.y + TransferStripLayout.BAR_HEIGHT_DP / 2f) /
                    height).coerceIn(0f, 1f)
        }
    }
}
