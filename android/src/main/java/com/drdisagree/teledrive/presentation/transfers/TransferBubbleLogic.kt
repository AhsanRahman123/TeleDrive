package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor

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

    /** Keeps the whole bubble inside the window. */
    fun clampOffset(
        x: Float,
        y: Float,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset = BubbleOffset(
        x = x.coerceIn(0f, (windowWidth - BUBBLE_SIZE_DP).coerceAtLeast(0f)),
        y = y.coerceIn(0f, (windowHeight - BUBBLE_SIZE_DP).coerceAtLeast(0f))
    )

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

    // vc211: edge docking — the fix for the overlap defect class in Pranto's
    // vc210 field screenshots (the full 64 dp bubble resting ON content: over
    // the Transfers first entry card's ⋮ menu, and over the Settings →
    // Playback "Double-tap seek interval" row text). The bubble's RESTING
    // state is no longer the full circle at a free position: it docks flush
    // to the nearest window edge and only a [DOCK_VISIBLE_WIDTH_DP]-wide
    // pill of it shows. The full circle exists only while the user's finger
    // is down dragging it (transient, finger-driven), and a drag release
    // snaps straight back to a dock. No idle timer is involved, so the
    // resting footprint is docked by construction, not by timeout.
    //
    // Why 28 dp is safe on the reported screens (horizontal disjointness —
    // the pill can sit at ANY height without covering content):
    //  - Settings rows: the group card is inset 16 dp from the window edge
    //    (GroupedList horizontalPadding = space.lg) and every row adds its
    //    own 16 dp horizontal padding (SettingsComponents), so all row
    //    content — text AND trailing switches/values — lives inside
    //    [32, windowWidth − 32]. A 28 dp pill at either edge is disjoint.
    //  - Transfers list: the list inset is 16 dp (contentPadding space.lg)
    //    and the card's inner padding is 14 dp, so the first card's ⋮
    //    button (48 dp) spans [windowWidth − 78, windowWidth − 30] and its
    //    glyph [windowWidth − 66, windowWidth − 42]; card content on the
    //    left starts at x = 30. A 28 dp pill at either edge touches neither
    //    the button nor the glyph, at any height.
    // 28 < 30 (the Transfers clearance) and 28 < 32 (the Settings
    // clearance), so both hold with margin. The full 64 dp bubble satisfies
    // neither — that is exactly the reported defect.

    /** Width of the bubble's docked resting pill — the part that shows at rest. */
    const val DOCK_VISIBLE_WIDTH_DP = 28f

    /** Height of the docked resting pill (the hidden pull-tab's height). */
    const val DOCK_HEIGHT_DP = 56f

    /** True when [offset]'s nearest window edge — its dock edge — is the left. */
    fun dockOnLeftEdge(offset: BubbleOffset, windowWidth: Float): Boolean =
        tabOnLeftEdge(offset, windowWidth)

    /**
     * The bubble's logical offset in its docked (resting) form: clamped
     * inside the window as usual, then snapped horizontally flush against
     * the nearest edge. The vertical position is the user's, untouched
     * apart from the clamp. Idempotent — docking a docked offset returns
     * it unchanged — so the shell can derive the resting form from any
     * stored or dragged offset without persisting a second value: the
     * persisted position IS a docked offset (a drag persists its snapped
     * result), and a legacy free position from before vc211 docks on read.
     */
    fun dockedOffset(
        offset: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val clamped = clampOffset(offset.x, offset.y, windowWidth, windowHeight)
        val x = if (dockOnLeftEdge(clamped, windowWidth)) {
            0f
        } else {
            (windowWidth - BUBBLE_SIZE_DP).coerceAtLeast(0f)
        }
        return BubbleOffset(x, clamped.y)
    }

    /**
     * Top-left of the docked resting pill for a [docked] logical offset:
     * flush against the dock edge, [DOCK_VISIBLE_WIDTH_DP] wide, vertically
     * centred on the bubble's centre (so the full circle, when a drag
     * raises it, appears centred on the pill the finger is holding — no
     * jump), clamped inside the window.
     */
    fun dockedPillOffset(
        docked: BubbleOffset,
        windowWidth: Float,
        windowHeight: Float
    ): BubbleOffset {
        val centerY = docked.y + BUBBLE_SIZE_DP / 2f
        val x = if (dockOnLeftEdge(docked, windowWidth)) {
            0f
        } else {
            (windowWidth - DOCK_VISIBLE_WIDTH_DP).coerceAtLeast(0f)
        }
        val y = (centerY - DOCK_HEIGHT_DP / 2f)
            .coerceIn(0f, (windowHeight - DOCK_HEIGHT_DP).coerceAtLeast(0f))
        return BubbleOffset(x, y)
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
    val anyQueued: Boolean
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

    val uploadingProgress: Float
        get() = directionProgress(uploadingTransferredBytes, uploadingTotalBytes)

    val downloadingProgress: Float
        get() = directionProgress(downloadingTransferredBytes, downloadingTotalBytes)

    private fun directionProgress(transferred: Long, total: Long): Float =
        if (total > 0) (transferred.toFloat() / total).coerceIn(0f, 1f) else 0f
}

fun summarizeTransfers(state: TransfersUiState, nowMillis: Long): TransferBubbleSummary {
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
    val totalBytes = totals?.totalBytes ?: unfinished.sumOf { it.sizeBytes }
    val transferredBytes = totals?.transferredBytes ?: unfinished.sumOf { it.transferredBytes }

    return TransferBubbleSummary(
        hasUnfinishedWork = unfinished.isNotEmpty() || (totals != null && totals.totalBytes > 0),
        // vc212: idle is 0, not 1. The old branches reported an empty queue
        // as 100% complete, which the panel header rendered as a stale
        // "100%" over "0 files active" and the strip/bubble progress rings
        // as full. With nothing unfinished there is no progress to report:
        // 0f, and the header hides the percentage entirely
        // ([TransferBubbleSummary.hasOverallProgress]).
        overallProgress = when {
            totalBytes > 0L -> (transferredBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            else -> 0f
        },
        uploadingActive = uploading.running().size,
        uploadingSpeedBytesPerSecond = uploading.speed(),
        uploadingTransferredBytes = totals?.uploadingTransferredBytes
            ?: uploading.sumOf { it.transferredBytes },
        uploadingTotalBytes = totals?.uploadingTotalBytes ?: uploading.sumOf { it.sizeBytes },
        downloadingActive = downloading.running().size,
        downloadingSpeedBytesPerSecond = downloading.speed(),
        downloadingTransferredBytes = totals?.downloadingTransferredBytes
            ?: downloading.sumOf { it.transferredBytes },
        downloadingTotalBytes = totals?.downloadingTotalBytes ?: downloading.sumOf { it.sizeBytes },
        queuedCount = state.active.count { it.state == TransferState.QUEUED },
        pausedCount = state.paused.size,
        uploadedTotalBytes = state.completed
            .filter { !it.type.isIncoming && !it.type.isReportOnly }
            .sumOf { it.transferredBytes },
        downloadedTotalBytes = state.completed
            .filter { it.type.isIncoming || it.type.isReportOnly }
            .sumOf { it.transferredBytes },
        anyRunning = state.active.any { it.state == TransferState.RUNNING },
        anyQueued = state.active.any { it.state == TransferState.QUEUED }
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
