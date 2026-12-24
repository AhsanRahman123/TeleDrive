package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * vc263 widget redo — the coordinator's pure decisions, shared by
 * Android and PC so both platforms obey one contract:
 *
 * - One safe rect (window minus system insets minus app chrome)
 *   bounds every resting place, drag, snap, panel and corner tab.
 *   Overlap with the bottom nav / top bar / keyboard is impossible
 *   by construction, not by lucky constants.
 * - Per-kind widths and snap zones: Island lives in the top zone,
 *   Clean Card in the bottom zone, Capsule on a side edge. No kind
 *   snaps into another kind's identity zone, and no face is a
 *   full-width bar on a phone.
 * - Arbitration: faces/tabs/panel never rest on each other or on
 *   a chrome obstacle (FAB, snackbar); one panel open at a time.
 * - Idle is a quiet minimal form, never a big "Nothing moving"
 *   card and never fully gone; paused/failed stay findable.
 * - The morph background is opaque at every frame and words only
 *   appear after the shape settles — no ghosting, no crossfade,
 *   no text scale.
 *
 * Everything here is Compose-free dp maths, pinned by tests at
 * phone width (360dp, 3-button nav) before any UI renders it.
 */

/** Breathing margin between a widget and the safe-rect edge. */
const val WIDGET_MARGIN_DP = 12f

/** Minimum air between two widgets (or a widget and an obstacle). */
const val WIDGET_GAP_DP = 10f

/** Hide touch target: inside the widget bounds, never clipped. */
const val WIDGET_HIDE_TARGET_DP = 48f

/** How long the Done form shows before settling to idle-minimal. */
const val WIDGET_DONE_MS = 3_200L

/** A rectangle in dp, window coordinates. */
data class WidgetRectDp(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centreX: Float get() = (left + right) / 2f
    val centreY: Float get() = (top + bottom) / 2f

    /** True when the rects overlap, keeping [gap] dp of air. */
    fun intersects(other: WidgetRectDp, gap: Float = 0f): Boolean =
        left < other.right + gap && right > other.left - gap &&
            top < other.bottom + gap && bottom > other.top - gap

    fun containsRect(other: WidgetRectDp): Boolean =
        other.left >= left - 0.01f && other.top >= top - 0.01f &&
            other.right <= right + 0.01f &&
            other.bottom <= bottom + 0.01f

    fun translated(dx: Float, dy: Float): WidgetRectDp =
        WidgetRectDp(left + dx, top + dy, right + dx, bottom + dy)
}

/**
 * The one safe rect: window minus system insets (status, nav,
 * cutout, IME — the caller passes WindowInsets.safeDrawing plus
 * the keyboard) minus app chrome zones (top bar above, bottom
 * nav pill / mini-player / selection bar below). Chrome heights
 * are reported by the app, never guessed per widget.
 */
fun widgetSafeRect(
    windowWidthDp: Float,
    windowHeightDp: Float,
    insetLeftDp: Float,
    insetTopDp: Float,
    insetRightDp: Float,
    insetBottomDp: Float,
    chromeTopDp: Float = 0f,
    chromeBottomDp: Float = 0f
): WidgetRectDp {
    val left = insetLeftDp.coerceAtLeast(0f)
    val top = insetTopDp.coerceAtLeast(0f) + chromeTopDp.coerceAtLeast(0f)
    val right = (windowWidthDp - insetRightDp.coerceAtLeast(0f))
        .coerceAtLeast(left)
    val bottom = (windowHeightDp - insetBottomDp.coerceAtLeast(0f) -
        chromeBottomDp.coerceAtLeast(0f)).coerceAtLeast(top)
    return WidgetRectDp(left, top, right, bottom)
}

/** What form a widget is in right now (panel overlays the rest). */
enum class WidgetForm {
    HIDDEN,
    IDLE_MINIMAL,
    ACTIVE,
    PAUSED,
    FAILED,
    DONE,
    PANEL
}

/**
 * Form from honest counts. Idle is quiet-minimal (approved:
 * present but small, never the big empty card, never gone);
 * paused/failed stay findable; Done is transient, then idle.
 */
fun widgetFormFor(
    active: Int,
    paused: Int,
    failed: Int,
    done: Int,
    panelOpen: Boolean,
    hidden: Boolean,
    doneTransient: Boolean
): WidgetForm = when {
    hidden -> WidgetForm.HIDDEN
    panelOpen -> WidgetForm.PANEL
    active > 0 -> WidgetForm.ACTIVE
    failed > 0 -> WidgetForm.FAILED
    paused > 0 -> WidgetForm.PAUSED
    doneTransient && done > 0 -> WidgetForm.DONE
    else -> WidgetForm.IDLE_MINIMAL
}

/**
 * Per-kind face width: content-width pills, a capped card, a
 * small quiet idle form. Never a 336dp bar on a 360dp phone;
 * every width leaves at least the side margins inside the safe
 * rect, and the hide target lives inside these bounds.
 */
fun widgetFaceWidthDp(
    kind: TransferWidgetKind,
    form: WidgetForm,
    safeWidthDp: Float
): Float {
    val cap = (safeWidthDp - 2 * WIDGET_MARGIN_DP).coerceAtLeast(160f)
    val wanted = when (form) {
        WidgetForm.PANEL -> widgetPanelWidthDp(safeWidthDp)
        WidgetForm.HIDDEN -> 204f
        WidgetForm.IDLE_MINIMAL -> when (kind) {
            TransferWidgetKind.CLEAN_CARD -> 216f
            TransferWidgetKind.CAPSULE -> 184f
            TransferWidgetKind.ISLAND -> 112f
        }
        WidgetForm.PAUSED, WidgetForm.FAILED, WidgetForm.DONE ->
            when (kind) {
                TransferWidgetKind.CLEAN_CARD -> 264f
                TransferWidgetKind.CAPSULE -> 240f
                TransferWidgetKind.ISLAND -> 240f
            }
        WidgetForm.ACTIVE -> when (kind) {
            TransferWidgetKind.CLEAN_CARD -> 340f
            TransferWidgetKind.CAPSULE -> 300f
            TransferWidgetKind.ISLAND -> 300f
        }
    }
    return min(wanted, cap)
}

/** Which safe-rect edge a widget's identity zone is. */
enum class WidgetEdge { TOP, BOTTOM, LEFT, RIGHT }

/**
 * Resting place as edge + fraction along that edge. Persisted
 * through the existing centre-fraction encoding (kept), derived
 * back on read, so rotation/resize re-clamps into a legal slot
 * instead of restoring stale pixels.
 */
data class WidgetAnchor(val edge: WidgetEdge, val fraction: Float)

/** The identity edge for a kind; Capsule picks its nearer side. */
fun widgetAnchorFor(
    kind: TransferWidgetKind,
    centreXFraction: Float,
    centreYFraction: Float
): WidgetAnchor = when (kind) {
    TransferWidgetKind.ISLAND ->
        WidgetAnchor(WidgetEdge.TOP, centreXFraction.coerceIn(0f, 1f))
    TransferWidgetKind.CLEAN_CARD ->
        WidgetAnchor(WidgetEdge.BOTTOM, centreXFraction.coerceIn(0f, 1f))
    TransferWidgetKind.CAPSULE -> WidgetAnchor(
        if (centreXFraction < 0.5f) WidgetEdge.LEFT else WidgetEdge.RIGHT,
        centreYFraction.coerceIn(0f, 1f)
    )
}

/** Clamp a top-left so the whole widget sits inside [safe]. */
fun clampWidgetTopLeft(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    safe: WidgetRectDp,
    margin: Float = WIDGET_MARGIN_DP
): Pair<Float, Float> {
    val maxX = max(safe.left + margin, safe.right - margin - width)
    val maxY = max(safe.top + margin, safe.bottom - margin - height)
    // A widget wider/taller than the safe rect pins to the safe
    // edge itself rather than overflowing past the far side.
    val clampedX = if (width >= safe.width) {
        safe.left
    } else {
        x.coerceIn(safe.left + margin, maxX)
    }
    val clampedY = if (height >= safe.height) {
        safe.top
    } else {
        y.coerceIn(safe.top + margin, maxY)
    }
    return clampedX to clampedY
}

/** Top-left for an anchor: in-zone by construction, clamped. */
fun widgetTopLeftForAnchor(
    kind: TransferWidgetKind,
    anchor: WidgetAnchor,
    width: Float,
    height: Float,
    safe: WidgetRectDp
): Pair<Float, Float> {
    val x = when (anchor.edge) {
        WidgetEdge.LEFT -> safe.left + WIDGET_MARGIN_DP
        WidgetEdge.RIGHT -> safe.right - WIDGET_MARGIN_DP - width
        WidgetEdge.TOP, WidgetEdge.BOTTOM ->
            safe.left + anchor.fraction * safe.width - width / 2f
    }
    val y = when (anchor.edge) {
        WidgetEdge.TOP -> safe.top + WIDGET_MARGIN_DP
        WidgetEdge.BOTTOM -> safe.bottom - WIDGET_MARGIN_DP - height
        WidgetEdge.LEFT, WidgetEdge.RIGHT ->
            safe.top + anchor.fraction * safe.height - height / 2f
    }
    return clampWidgetTopLeft(x, y, width, height, safe)
}

/**
 * Snap a dragged top-left into the kind's identity zone: Island
 * to the top, Card to the bottom, Capsule to its nearer side.
 * The free axis keeps the dragged place (clamped).
 */
fun snapWidgetToZone(
    kind: TransferWidgetKind,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    safe: WidgetRectDp
): Pair<Float, Float> {
    val centreX = x + width / 2f
    val centreY = y + height / 2f
    val fractionX = if (safe.width > 0f) {
        ((centreX - safe.left) / safe.width).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val fractionY = if (safe.height > 0f) {
        ((centreY - safe.top) / safe.height).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    return widgetTopLeftForAnchor(
        kind, widgetAnchorFor(kind, fractionX, fractionY),
        width, height, safe
    )
}

/**
 * Centre fractions (of the safe rect) for a resting top-left —
 * the persisted encoding. Reading them back through
 * [widgetAnchorFor] legalises legacy places into the zone.
 */
fun widgetCentreFractions(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    safe: WidgetRectDp
): Pair<Float, Float> {
    val fx = if (safe.width > 0f) {
        ((x + width / 2f - safe.left) / safe.width).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val fy = if (safe.height > 0f) {
        ((y + height / 2f - safe.top) / safe.height).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    return fx to fy
}

/**
 * Collision arbitration: place widgets in [priority] order at
 * their requested rects; a rect that would rest on an already
 * placed sibling or a chrome [obstacles] rect (FAB, snackbar)
 * moves to the nearest free slot inside [safe]. Deterministic —
 * same input, same placement — and landing exactly on a sibling
 * is impossible.
 */
fun arbitrateWidgetRects(
    requested: Map<TransferWidgetKind, WidgetRectDp>,
    safe: WidgetRectDp,
    obstacles: List<WidgetRectDp> = emptyList(),
    priority: List<TransferWidgetKind> = TransferWidgetKind.entries
): Map<TransferWidgetKind, WidgetRectDp> {
    val placed = mutableMapOf<TransferWidgetKind, WidgetRectDp>()
    val taken = obstacles.toMutableList()
    val order = priority.filter { it in requested } +
        requested.keys.filter { it !in priority }
    for (kind in order) {
        val want = requested.getValue(kind)
        val (clampedX, clampedY) = clampWidgetTopLeft(
            want.left, want.top, want.width, want.height, safe,
            margin = 0f
        )
        val clamped = WidgetRectDp(
            clampedX, clampedY,
            clampedX + want.width, clampedY + want.height
        )
        val chosen = if (taken.none { clamped.intersects(it, WIDGET_GAP_DP) }) {
            clamped
        } else {
            nearestFreeSlot(clamped, safe, taken) ?: clamped
        }
        placed[kind] = chosen
        taken += chosen
    }
    return placed
}

private fun nearestFreeSlot(
    want: WidgetRectDp,
    safe: WidgetRectDp,
    taken: List<WidgetRectDp>
): WidgetRectDp? {
    // Candidate slots: just past each taken rect on every side,
    // then a coarse grid over the safe rect, nearest first.
    val candidates = mutableListOf<WidgetRectDp>()
    for (other in taken) {
        candidates += want.translated(0f, other.bottom + WIDGET_GAP_DP - want.top)
        candidates += want.translated(0f, other.top - WIDGET_GAP_DP - want.bottom)
        candidates += want.translated(other.right + WIDGET_GAP_DP - want.left, 0f)
        candidates += want.translated(other.left - WIDGET_GAP_DP - want.right, 0f)
    }
    var gridY = safe.top + WIDGET_MARGIN_DP
    while (gridY + want.height <= safe.bottom - WIDGET_MARGIN_DP + 0.01f) {
        var gridX = safe.left + WIDGET_MARGIN_DP
        while (gridX + want.width <= safe.right - WIDGET_MARGIN_DP + 0.01f) {
            candidates += WidgetRectDp(
                gridX, gridY, gridX + want.width, gridY + want.height
            )
            gridX += 24f
        }
        gridY += 24f
    }
    // Edge-aligned slots too, so a full-width panel still fits.
    candidates += WidgetRectDp(
        safe.left + WIDGET_MARGIN_DP, safe.top + WIDGET_MARGIN_DP,
        safe.left + WIDGET_MARGIN_DP + want.width,
        safe.top + WIDGET_MARGIN_DP + want.height
    )
    candidates += WidgetRectDp(
        safe.right - WIDGET_MARGIN_DP - want.width,
        safe.bottom - WIDGET_MARGIN_DP - want.height,
        safe.right - WIDGET_MARGIN_DP, safe.bottom - WIDGET_MARGIN_DP
    )
    return candidates
        .map { candidate ->
            val (cx, cy) = clampWidgetTopLeft(
                candidate.left, candidate.top,
                candidate.width, candidate.height, safe, margin = 0f
            )
            WidgetRectDp(cx, cy, cx + candidate.width, cy + candidate.height)
        }
        .filter { candidate ->
            safe.containsRect(candidate) &&
                taken.none { candidate.intersects(it, WIDGET_GAP_DP) }
        }
        .minByOrNull { candidate ->
            val dx = candidate.centreX - want.centreX
            val dy = candidate.centreY - want.centreY
            dx * dx + dy * dy
        }
}

/** The hide target: inside the widget's top-end, 48dp, attached. */
fun hideButtonRectDp(widget: WidgetRectDp): WidgetRectDp {
    val size = min(
        WIDGET_HIDE_TARGET_DP, min(widget.width, widget.height)
    ).coerceAtLeast(0f)
    return WidgetRectDp(
        widget.right - size, widget.top, widget.right, widget.top + size
    )
}

/** One panel at a time: opening one closes the others. */
fun toggleWidgetPanel(
    open: TransferWidgetKind?,
    kind: TransferWidgetKind
): TransferWidgetKind? = if (open == kind) null else kind

/**
 * Morph sequencing (words after shape): the background surface
 * is opaque at every frame — alpha applies to words only.
 */
fun widgetMorphBackgroundAlpha(progress: Float): Float = 1f

/** Panel words: absent until the shape has mostly settled. */
fun widgetMorphWordsAlpha(progress: Float): Float =
    ((progress.coerceIn(0f, 1f) - 0.7f) / 0.3f).coerceIn(0f, 1f)

/** Face words leave fast; never a crossfade at equal alpha. */
fun widgetMorphFaceWordsAlpha(progress: Float): Float =
    (1f - progress.coerceIn(0f, 1f) / 0.3f).coerceIn(0f, 1f)

/** Morph duration; reduced motion swaps (nearly) instantly. */
fun widgetMorphDurationMs(reducedMotion: Boolean, expanding: Boolean): Long =
    when {
        reducedMotion -> 80L
        expanding -> 360L
        else -> 260L
    }

fun widgetKindDisplayName(kind: TransferWidgetKind): String = when (kind) {
    TransferWidgetKind.CLEAN_CARD -> "Clean Card"
    TransferWidgetKind.CAPSULE -> "Capsule"
    TransferWidgetKind.ISLAND -> "Pranto Island"
}

private fun widgetKindShortName(kind: TransferWidgetKind): String =
    when (kind) {
        TransferWidgetKind.CLEAN_CARD -> "Card"
        TransferWidgetKind.CAPSULE -> "Capsule"
        TransferWidgetKind.ISLAND -> "Island"
    }

/**
 * Corner-tab identity: name plus live status (direction, count,
 * percent / paused / failed), never a bare name label.
 */
fun widgetTabLabel(
    kind: TransferWidgetKind,
    active: Int,
    paused: Int,
    failed: Int,
    done: Int,
    percent: Int,
    hasProgress: Boolean,
    uploading: Boolean,
    downloading: Boolean
): String {
    val name = widgetKindShortName(kind)
    return when {
        active > 0 -> {
            val arrow = when {
                uploading && downloading -> "↑↓"
                downloading -> "↓"
                else -> "↑"
            }
            val pct = if (hasProgress) " · $percent%" else ""
            "$name $arrow $active$pct"
        }
        failed > 0 -> "$name · $failed failed"
        paused > 0 -> "$name · Paused $paused"
        done > 0 -> "$name · ✓ $done done"
        else -> "$name · idle"
    }
}

/** Settings row state, said out loud — hidden is never a trap. */
fun widgetSettingsStateLabel(
    enabled: Boolean,
    hidden: Boolean,
    form: WidgetForm
): String = when {
    !enabled -> "Off"
    hidden -> "Hidden — Show brings it back"
    form == WidgetForm.ACTIVE -> "On · moving now"
    form == WidgetForm.PAUSED -> "On · paused"
    form == WidgetForm.FAILED -> "On · needs attention"
    form == WidgetForm.DONE -> "On · just finished"
    else -> "On · quiet when idle"
}

/** One TalkBack node: name, state and counts in plain words. */
fun widgetContentDescription(
    kind: TransferWidgetKind,
    form: WidgetForm,
    active: Int,
    paused: Int,
    failed: Int,
    percent: Int,
    hasProgress: Boolean
): String {
    val name = widgetKindDisplayName(kind)
    val counts = buildList {
        if (active > 0) add("$active moving")
        if (paused > 0) add("$paused paused")
        if (failed > 0) add("$failed failed")
    }.joinToString(", ")
    val pct = if (hasProgress && active > 0) ", $percent percent" else ""
    return when (form) {
        WidgetForm.HIDDEN ->
            "$name hidden" +
                (if (counts.isEmpty()) "" else ", $counts") +
                ". Activate to show it."
        WidgetForm.IDLE_MINIMAL -> "$name, nothing moving. Activate to open transfers."
        WidgetForm.PANEL -> "$name panel open" +
            (if (counts.isEmpty()) "" else ", $counts") + pct + "."
        else -> "$name, $counts$pct. Activate to open transfers."
    }
}

/** Mix two ARGB colours; [fraction] 0 = [a], 1 = [b]. */
fun mixArgb(a: Int, b: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val av = (a ushr shift) and 0xFF
        val bv = (b ushr shift) and 0xFF
        return (av + (bv - av) * f).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (channel(16) shl 16) or
        (channel(8) shl 8) or channel(0)
}

private fun relativeLuminance(argb: Int): Double {
    fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linear((argb ushr 16) and 0xFF) +
        0.7152 * linear((argb ushr 8) and 0xFF) +
        0.0722 * linear(argb and 0xFF)
}

/** WCAG contrast ratio between two opaque ARGB colours. */
fun contrastRatioArgb(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

/** True when two rects are the same place (arbitration stable). */
fun widgetRectsNear(a: WidgetRectDp, b: WidgetRectDp): Boolean =
    abs(a.left - b.left) < 0.5f && abs(a.top - b.top) < 0.5f &&
        abs(a.right - b.right) < 0.5f && abs(a.bottom - b.bottom) < 0.5f
