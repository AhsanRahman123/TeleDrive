package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.core.transfer.FastUploadProof
import com.drdisagree.teledrive.core.transfer.TransferTruthEngine
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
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

/** What the transfer-widget overlay shows, if anything. */
enum class BubbleVisibility { GONE, SHOW, FACE }

/**
 * The overlay's visibility decision, in priority order: the
 * Settings master switch wins over everything, a viewer hides
 * the pair completely, the user's hide collapses it to the
 * Show pill at the same anchor, otherwise the face shows.
 * vc264: tap goes straight to the Transfers screen, so there
 * is no panel state anymore.
 */
fun bubbleVisibility(
    enabled: Boolean,
    fullscreen: Boolean,
    userHidden: Boolean
): BubbleVisibility = when {
    !enabled -> BubbleVisibility.GONE
    fullscreen -> BubbleVisibility.GONE
    userHidden -> BubbleVisibility.SHOW
    else -> BubbleVisibility.FACE
}

/**
 * vc270: the bottom chrome the widget's safe area clears — the nav
 * pill zone, the mini-player stack and the Files selection bar, the
 * exact vc260 stable-pair set. Transient chrome (a snackbar toast,
 * the keyboard) is deliberately NOT in this sum: vc264 added a
 * snackbar lift and an IME inset, so every toast and every keyboard
 * open teleported the bubble/strip up and back down — the ghost /
 * flicker Pranto reported on vc269. A toast may briefly sit under
 * the widget, exactly as it did on the stable pair; the widget
 * itself never moves unless the user drags it or a lasting stack
 * (mini-player / selection bar) appears.
 */
fun widgetChromeBottomDp(miniVisible: Boolean, selectionLiftDp: Float): Float =
    BottomBarHeight.value +
        (if (miniVisible) MINI_PLAYER_LIFT_DP else 0f) +
        selectionLiftDp.coerceAtLeast(0f)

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

    /**
     * Fit scale for the paused/failed face: a 20dp icon over
     * one text line ("1000 paused"), shrunk as one column by
     * [fitScale] exactly like the counts face, so a large
     * count never clips against the ring.
     */
    fun statusFaceScale(
        textWidthDp: Float,
        textHeightDp: Float,
        iconSizeDp: Float = 20f,
        gapDp: Float = 2f
    ): Float {
        val totalHeight = iconSizeDp + gapDp + textHeightDp
        val iconCentre = -totalHeight / 2f + iconSizeDp / 2f
        val textCentre = -totalHeight / 2f + iconSizeDp + gapDp +
            textHeightDp / 2f
        return fitScale(
            listOf(
                Line(iconSizeDp, iconCentre),
                Line(textWidthDp, textCentre)
            )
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

    fun stripWidth(windowWidth: Float): Float =
        minOf(MAX_WIDTH_DP, (windowWidth - SIDE_MARGIN_DP * 2f).coerceAtLeast(0f))

    /** Top-left of the bar: horizontally centred, [BOTTOM_MARGIN_DP] off the bottom. */
    fun stripOffset(windowWidth: Float, windowHeight: Float): BubbleOffset = BubbleOffset(
        x = (windowWidth - stripWidth(windowWidth)) / 2f,
        y = (windowHeight - BOTTOM_MARGIN_DP - BAR_HEIGHT_DP).coerceAtLeast(0f)
    )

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
     * Exact counts for the honest faces — running is rows
     * actually running, failed is the DB failed count, never
     * capped-list sizes when the aggregate landed.
     */
    val runningCount: Int = 0,
    val failedCount: Int = 0,
    /** Completed history rows (Clear done enablement), exact. */
    val completedHistoryCount: Int = 0,
    /** Plain stage word while running work moves no bytes yet. */
    val stageLabel: String? = null,
    /**
     * vc271 guardian fix: bytes already completed in THIS
     * batch (DB aggregate, since-batch-queued window). Both
     * sides of [byteProgress] include them.
     */
    val batchCompletedBytes: Long = 0,
    /** vc273: name of the first running file, for the island card. */
    val currentName: String? = null,
    /** vc273: claimed slots still preparing locally (subset of running). */
    val preparingCount: Int = 0,
    /** vc273: per-direction batch-completed bytes for speed truth. */
    val uploadingBatchCompletedBytes: Long = 0,
    val downloadingBatchCompletedBytes: Long = 0,
    /** vc276: truth-engine aggregate percent/ETA (raw true). */
    val truthPercent: Int? = null,
    val truthEtaSeconds: Long? = null,
    val anyFinishing: Boolean = false,
    /** vc276: picked files still preparing (bytes in total). */
    val pendingBytes: Long = 0,
    val pendingCount: Int = 0,
    /** vc276: running bytes have not moved recently. */
    val anyStalled: Boolean = false
) {
    /** Bytes done in this batch, completed files included. */
    val doneBytes: Long
        get() = uploadingTransferredBytes + downloadingTransferredBytes +
            batchCompletedBytes

    /** Bytes in this batch, completed + preparing included. */
    val totalBytes: Long
        get() = uploadingTotalBytes + downloadingTotalBytes +
            batchCompletedBytes + pendingBytes

    /** Combined live speed, both directions. */
    val speedBytesPerSecond: Long
        get() = uploadingSpeedBytesPerSecond + downloadingSpeedBytesPerSecond

    /** Seconds left at the current speed; null when no speed is known. */
    val etaSeconds: Long?
        get() {
            truthEtaSeconds?.let { return it }
            val speed = speedBytesPerSecond
            val remaining = (totalBytes - doneBytes).coerceAtLeast(0L)
            return if (speed > 0L && remaining > 0L) {
                (remaining + speed - 1L) / speed
            } else {
                null
            }
        }
    val anyCancellable: Boolean
        get() = anyRunning || anyQueued || pausedCount > 0

    /**
     * vc264: the bubble badge — files actually moving plus
     * files waiting, exact and uncapped (never "99+"). The
     * pill widens to fit the whole number.
     */
    val badgeCount: Int
        get() = runningCount + queuedCount

    /**
     * vc212: whether an overall percentage means anything right now. It does
     * only while unfinished work exists; in the idle state (nothing active,
     * nothing paused, no unfinished totals) the face shows NO
     * percentage at all instead of the stale "100%" the old summary produced
     * by reporting idle as complete (see [summarizeTransfers]).
     */
    val hasOverallProgress: Boolean
        get() = hasUnfinishedWork

    /**
     * vc271 slice 1 (audit root cause #1): byte progress of the
     * unfinished work — the same transferred/total bytes the
     * Transfers list rows show, so island and list can never
     * disagree. One large file at half its bytes reads 50% here
     * while the count fraction still reads 0/1. Batch truth is
     * shown as count AND this percent together ("3/12 · 46%"),
     * never one number pretending to be both.
     */
    val byteProgress: Float
        get() {
            // vc276: the truth engine's raw true percent over
            // DB totals + pending bytes (no latch).
            truthPercent?.let { return (it / 100f).coerceIn(0f, 1f) }
            // Completed batch bytes ride BOTH sides: when a
            // file finishes it leaves the unfinished sums, and
            // without this the percent fell backwards
            // (guardian repro: 75% -> 50% on completion).
            val transferred = uploadingTransferredBytes +
                downloadingTransferredBytes + batchCompletedBytes
            val total = uploadingTotalBytes + downloadingTotalBytes +
                batchCompletedBytes + pendingBytes
            return if (total > 0L) {
                (transferred.toFloat() / total.toFloat())
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
        }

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

    // vc276 (Notes 48/49): speeds/percent/ETA from the ONE
    // truth engine snapshot row and notification also render.
    // The aggregate denominator is the DB totals (unfiltered,
    // uncapped, paused included) plus pending-import bytes;
    // the visible row list never moves percent.
    val dbTotals = state.unfinishedTotals
    val truthSnapshot = TransferTruthEngine.shared.update(
        rows = unfinished,
        doneCount = counts.overall.done,
        leftCount = counts.overall.left,
        nowMillis = nowMillis,
        batchCompletedBytes = (dbTotals
            ?.uploadingBatchCompletedBytes ?: 0L) +
            (dbTotals?.downloadingBatchCompletedBytes ?: 0L),
        aggregateDoneBytes = dbTotals?.let {
            it.uploadingTransferredBytes +
                it.downloadingTransferredBytes +
                it.batchCompletedBytes
        } ?: -1L,
        aggregateTotalBytes = dbTotals?.let {
            it.uploadingTotalBytes + it.downloadingTotalBytes +
                it.batchCompletedBytes
        } ?: -1L,
        pendingBytes = counts.pendingBytes,
        pendingCount = counts.pendingCount
    )
    fun List<TransferTask>.speed(): Long = sumOf {
        truthSnapshot.perTransfer[it.id]?.speedBytesPerSecond ?: 0L
    }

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
    val stageLabel = when {
        truthSnapshot.anyFinishing -> "Finishing…"
        truthSnapshot.anyStalled -> "No movement right now"
        anySpeed -> null
        else -> state.active.firstOrNull {
            it.state == TransferState.RUNNING && it.stage != null
        }?.stage?.let { stage ->
            when (stage) {
                TransferStage.PREPARING ->
                    "Preparing this file on the phone…"
                TransferStage.WAITING_SLOT ->
                    "Waiting for a free upload slot"
                TransferStage.SEALING -> "Sealing…"
                TransferStage.JOINING -> "Joining…"
                TransferStage.VERIFYING -> "Verifying…"
                TransferStage.WAITING_TELEGRAM ->
                    "Waiting for Telegram to start sending this file"
                TransferStage.CONNECTING ->
                    "Telegram is reconnecting — this file will " +
                        "start by itself"
                TransferStage.FLOOD_WAIT ->
                    "Telegram asked us to wait — then this file sends"
                TransferStage.FINISHING -> "Finishing…"
                TransferStage.ENABLING_FAST_UPLOAD ->
                    "Setting up fast upload second login…"
            }
        }
    }
    // vc284: island carries the Fast/Normal marker of the
    // running upload, moving or waiting, so engagement is
    // visible without opening Transfers.
    val routeLabel = state.active.firstOrNull {
        it.state == TransferState.RUNNING && it.uploadRoute != null
    }?.uploadRoute
        ?.takeIf { it != FastUploadProof.ROUTE_ENABLING }
        ?.let { FastUploadProof.routeLabel(it) }
    // vc293: flood marker leads, never buried behind the
    // long wait phrase where truncation hid it (vc292).
    val stageLabelWithRoute = FastUploadProof
        .composeStageRoute(stageLabel, routeLabel)

    return TransferBubbleSummary(
        hasUnfinishedWork = unfinished.isNotEmpty() ||
            counts.pendingCount > 0 ||
            (totals != null && totals.totalBytes > 0),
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
        stageLabel = stageLabelWithRoute,
        batchCompletedBytes = totals?.batchCompletedBytes ?: 0L,
        currentName = truthSnapshot.currentName
            ?: state.active.firstOrNull {
                it.state == TransferState.RUNNING
            }?.displayName,
        preparingCount = totals?.preparingCount ?: state.active.count {
            it.state == TransferState.RUNNING && it.stage != null
        },
        uploadingBatchCompletedBytes =
            totals?.uploadingBatchCompletedBytes ?: 0L,
        downloadingBatchCompletedBytes =
            totals?.downloadingBatchCompletedBytes ?: 0L,
        truthPercent = truthSnapshot.aggregatePercent,
        truthEtaSeconds = truthSnapshot.aggregateEtaSeconds,
        anyFinishing = truthSnapshot.anyFinishing,
        pendingBytes = counts.pendingBytes,
        pendingCount = counts.pendingCount,
        anyStalled = truthSnapshot.anyStalled
    )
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
    paused: Int,
    failed: Int = 0
): String {
    val parts = mutableListOf<String>()
    if (running > 0) parts += "$running running"
    if (waiting > 0) parts += "$waiting waiting"
    if (paused > 0) parts += "$paused paused"
    if (failed > 0) parts += "$failed failed"
    return if (parts.isEmpty()) {
        "No active transfers"
    } else {
        parts.joinToString(" · ")
    }
}

/**
 * Strip headline: the stage word ("Preparing…") leads, the
 * exact running/waiting/paused/failed counts follow — the
 * stage word alone hid how much work was behind it.
 */
fun stripHeadlineLabel(
    stageLabel: String?,
    running: Int,
    waiting: Int,
    paused: Int,
    failed: Int = 0
): String {
    val counts = transferRunningWaitingLabel(
        running = running, waiting = waiting,
        paused = paused, failed = failed
    )
    return when {
        stageLabel == null -> counts
        running + waiting + paused + failed == 0 -> stageLabel
        else -> "$stageLabel · $counts"
    }
}

/**
 * What the bubble face shows in its centre (vc264): the tick
 * only when nothing is unfinished and nothing failed — a tick
 * over failed work would lie. Paused-only and failed-only get
 * their own faces so those states stay findable; live work
 * keeps the counts + percent face.
 */
enum class BubbleFace { TICK, COUNTS, PAUSED, FAILED }

fun bubbleFace(summary: TransferBubbleSummary): BubbleFace = when {
    summary.runningCount > 0 || summary.queuedCount > 0 ->
        BubbleFace.COUNTS
    summary.pausedCount > 0 -> BubbleFace.PAUSED
    summary.failedCount > 0 -> BubbleFace.FAILED
    summary.hasUnfinishedWork -> BubbleFace.COUNTS
    else -> BubbleFace.TICK
}

/**
 * The rectangle the pair may rest in, in window dp: inside the
 * system insets (status, 3-button nav, display cutout, IME)
 * and above the app chrome stack (bottom nav pill zone,
 * mini-player, selection bar, snackbar). The shell computes it
 * from WindowInsets + reported chrome; the maths here is pure.
 */
data class WidgetSafeArea(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

/**
 * The + (create) button zone: bottom-end of the safe area.
 * The pair never rests on it — the bubble's default dock sits
 * above it (vc238) and a drag that would land there is pushed
 * clear instead of covering the button.
 */
fun fabObstacleRect(safe: WidgetSafeArea): TransferBubbleFit.Rect =
    TransferBubbleFit.Rect(
        left = safe.right - 88f,
        top = safe.bottom - 64f,
        right = safe.right,
        bottom = safe.bottom
    )

/**
 * Clamp a widget top-left into [safe], clear of the + zone.
 * Inside the safe area the widget stays exactly where it was
 * dropped (no snap-to-edge); only the safe bounds and the +
 * zone push it, by the smallest move that clears them.
 */
fun clampWidgetInSafeArea(
    offset: BubbleOffset,
    widthDp: Float,
    heightDp: Float,
    safe: WidgetSafeArea
): BubbleOffset {
    val maxX = (safe.right - widthDp).coerceAtLeast(safe.left)
    val maxY = (safe.bottom - heightDp).coerceAtLeast(safe.top)
    var x = offset.x.coerceIn(safe.left, maxX)
    var y = offset.y.coerceIn(safe.top, maxY)
    val fab = fabObstacleRect(safe)
    val overlaps = x < fab.right && fab.left < x + widthDp &&
        y < fab.bottom && fab.top < y + heightDp
    if (overlaps) {
        // Candidate escapes: above the zone, or left of it.
        // Take the smaller displacement that stays in the safe
        // area; a wide strip can only go above.
        val aboveY = fab.top - 8f - heightDp
        val leftX = fab.left - 8f - widthDp
        val aboveOk = aboveY >= safe.top
        val leftOk = leftX >= safe.left
        when {
            aboveOk && leftOk ->
                if (y - aboveY <= x - leftX) y = aboveY else x = leftX
            aboveOk -> y = aboveY
            leftOk -> x = leftX
            else -> y = aboveY.coerceAtLeast(safe.top)
        }
    }
    return BubbleOffset(x, y)
}

/**
 * The hidden state's Show pill geometry. The pill is its own
 * 68x36 widget while hidden: it drags clamped by its own
 * size across the whole safe area, and converts to/from the
 * face's anchor by relative position (fraction across each
 * one's travel range). Clamping the pill by the face size
 * pinned it in strip style — the 328dp strip's left edge
 * only travels 0..32dp on a 360dp phone, so the pill could
 * barely move sideways — and in bubble style it could never
 * reach the safe top (the badge reserve held it 10dp down).
 * Relative conversion keeps the spot's meaning both ways:
 * pill hard right is face hard right, centred is centred,
 * and the round trip is exact.
 */
object ShowPillLayout {

    const val WIDTH_DP = 68f
    const val HEIGHT_DP = 36f

    /** The pill clamped into [safe] by its own size, clear of +. */
    fun clampPill(offset: BubbleOffset, safe: WidgetSafeArea): BubbleOffset =
        clampWidgetInSafeArea(offset, WIDTH_DP, HEIGHT_DP, safe)

    /**
     * Where the pill sits for a face resting at [face].
     * [faceTopReserveDp]/[faceRightReserveDp] shrink the
     * face's travel range (the bubble's badge overhang), so
     * the face's highest/rightmost spot maps to the pill's.
     */
    fun pillOffsetForFace(
        face: BubbleOffset,
        faceWidthDp: Float,
        faceHeightDp: Float,
        safe: WidgetSafeArea,
        faceTopReserveDp: Float = 0f,
        faceRightReserveDp: Float = 0f
    ): BubbleOffset = BubbleOffset(
        x = mapRange(
            face.x,
            fromMin = safe.left,
            fromMax = safe.right - faceWidthDp - faceRightReserveDp,
            toMin = safe.left,
            toMax = safe.right - WIDTH_DP
        ),
        y = mapRange(
            face.y,
            fromMin = safe.top + faceTopReserveDp,
            fromMax = safe.bottom - faceHeightDp,
            toMin = safe.top,
            toMax = safe.bottom - HEIGHT_DP
        )
    )

    /** The face anchor a pill resting at [pill] converts to. */
    fun faceOffsetForPill(
        pill: BubbleOffset,
        faceWidthDp: Float,
        faceHeightDp: Float,
        safe: WidgetSafeArea,
        faceTopReserveDp: Float = 0f,
        faceRightReserveDp: Float = 0f
    ): BubbleOffset = BubbleOffset(
        x = mapRange(
            pill.x,
            fromMin = safe.left,
            fromMax = safe.right - WIDTH_DP,
            toMin = safe.left,
            toMax = safe.right - faceWidthDp - faceRightReserveDp
        ),
        y = mapRange(
            pill.y,
            fromMin = safe.top,
            fromMax = safe.bottom - HEIGHT_DP,
            toMin = safe.top + faceTopReserveDp,
            toMax = safe.bottom - faceHeightDp
        )
    )

    private fun mapRange(
        value: Float,
        fromMin: Float,
        fromMax: Float,
        toMin: Float,
        toMax: Float
    ): Float {
        val fromSpan = fromMax - fromMin
        val toSpan = toMax - toMin
        if (fromSpan <= 0f || toSpan <= 0f) return toMin
        val fraction = ((value - fromMin) / fromSpan).coerceIn(0f, 1f)
        return toMin + fraction * toSpan
    }
}

/**
 * vc264 migration: the saved vc261-vc263 widget-family state
 * (Clean Card / Capsule / Pranto Island — removed because the
 * family could not be dragged by finger on the phone) folded
 * back onto the restored bubble / bottom-strip pair.
 *
 * Map: Capsule and Island become the bubble, Clean Card
 * becomes the bottom strip. Several kinds enabled: precedence
 * Capsule > Island > Clean Card, preferring a visible kind;
 * hidden only when every enabled kind was hidden. "NONE"
 * (explicitly all off) turns the master switch off and clears
 * hidden, so turning it back on shows the face. Blank family
 * state leaves the legacy pair untouched. The anchor comes
 * from the chosen kind's saved placement (centre fractions of
 * the content area) transformed onto the pair's own stored
 * form; the colour comes from the chosen kind when one was
 * saved, mapped onto the pair's six presets, else the legacy
 * colour. Malformed encodings are dropped, never crash, and
 * never produce an invisible or stuck-hidden widget: the
 * caller clears the family keys after applying the result so
 * the family state cannot re-override the pair.
 */
data class FamilyWidgetMigration(
    val style: TransferWidgetStyle,
    val color: TransferWidgetColor,
    val enabled: Boolean,
    val hidden: Boolean,
    val bubblePosition: BubbleOffset?,
    val stripDelta: BubbleOffset?,
    val clearFamilyState: Boolean
)

private data class FamilyPlacement(
    val centreX: Float,
    val centreY: Float,
    val hidden: Boolean
)

private fun parseFamilyPlacements(
    encoded: String
): Map<String, FamilyPlacement> {
    if (encoded.isBlank()) return emptyMap()
    val result = mutableMapOf<String, FamilyPlacement>()
    for (entry in encoded.split(';')) {
        val parts = entry.split('=')
        if (parts.size != 2) continue
        val kind = parts[0].trim()
        if (kind !in FAMILY_KIND_PRECEDENCE) continue
        val fields = parts[1].split(',')
        if (fields.size != 3) continue
        val x = fields[0].toFloatOrNull() ?: continue
        val y = fields[1].toFloatOrNull() ?: continue
        if (!x.isFinite() || !y.isFinite()) continue
        result[kind] = FamilyPlacement(
            centreX = x.coerceIn(0f, 1f),
            centreY = y.coerceIn(0f, 1f),
            hidden = fields[2].trim() == "1"
        )
    }
    return result
}

private fun parseFamilyColours(encoded: String): Map<String, Pair<Int, Int>> {
    if (encoded.isBlank()) return emptyMap()
    val result = mutableMapOf<String, Pair<Int, Int>>()
    for (entry in encoded.split(';')) {
        val parts = entry.split('=')
        if (parts.size != 2) continue
        val kind = parts[0].trim()
        if (kind !in FAMILY_KIND_PRECEDENCE) continue
        val fields = parts[1].split(',')
        if (fields.size != 4) continue
        val preset = fields[0].toIntOrNull() ?: continue
        val custom = fields[1].toIntOrNull() ?: continue
        result[kind] = preset.coerceIn(-1, 15) to custom
    }
    return result
}

/** Family precedence when several kinds were enabled. */
private val FAMILY_KIND_PRECEDENCE = listOf("CAPSULE", "ISLAND", "CLEAN_CARD")

/**
 * The sixteen family presets onto the pair's six colours, by
 * hue family. A custom colour maps to the nearest preset.
 */
private fun familyColourToLegacy(
    preset: Int,
    customArgb: Int
): TransferWidgetColor? = when {
    preset in 0..15 -> when (preset) {
        // Orange, Amber, Yellow, Red, Brown.
        0, 1, 2, 11, 12 -> TransferWidgetColor.ORANGE
        // Lime, Green, Teal.
        3, 4, 5 -> TransferWidgetColor.GREEN
        // Cyan, Blue, Indigo.
        6, 7, 8 -> TransferWidgetColor.BLUE
        // Purple, Pink.
        9, 10 -> TransferWidgetColor.PURPLE
        // Slate, Black, White.
        else -> TransferWidgetColor.GRAPHITE
    }
    customArgb != 0 -> nearestLegacyColour(customArgb)
    else -> null
}

private fun nearestLegacyColour(argb: Int): TransferWidgetColor {
    val palette = listOf(
        TransferWidgetColor.ORANGE to 0xFFFF7000.toInt(),
        TransferWidgetColor.BLUE to 0xFF2563EB.toInt(),
        TransferWidgetColor.GREEN to 0xFF16A34A.toInt(),
        TransferWidgetColor.PURPLE to 0xFF7C3AED.toInt(),
        TransferWidgetColor.GRAPHITE to 0xFF4B5563.toInt()
    )
    fun channel(value: Int, shift: Int): Int = (value shr shift) and 0xFF
    return palette.minByOrNull { (_, candidate) ->
        var distance = 0
        for (shift in listOf(16, 8, 0)) {
            val delta = channel(argb, shift) - channel(candidate, shift)
            distance += delta * delta
        }
        distance
    }!!.first
}

fun migrateFamilyWidgetState(
    familyEnabled: String,
    familyColours: String,
    familyPlacements: String,
    legacyStyle: TransferWidgetStyle,
    legacyColor: TransferWidgetColor,
    legacyEnabled: Boolean,
    legacyHidden: Boolean,
    legacyBubblePosition: BubbleOffset?,
    legacyStripDelta: BubbleOffset?,
    // Nominal phone content rect the family centre fractions
    // were saved against; the shell clamps into the real safe
    // area on the first frame, so this only needs to be close.
    contentWidthDp: Float = 360f,
    contentHeightDp: Float = 680f
): FamilyWidgetMigration {
    val hasFamilyState = familyEnabled.isNotBlank() ||
        familyColours.isNotBlank() || familyPlacements.isNotBlank()
    if (!hasFamilyState) {
        return FamilyWidgetMigration(
            style = legacyStyle,
            color = legacyColor,
            enabled = legacyEnabled,
            hidden = legacyHidden,
            bubblePosition = legacyBubblePosition,
            stripDelta = legacyStripDelta,
            clearFamilyState = false
        )
    }
    val placements = parseFamilyPlacements(familyPlacements)
    val colours = parseFamilyColours(familyColours)
    val legacyKind = when (legacyStyle) {
        TransferWidgetStyle.BUBBLE -> "CAPSULE"
        TransferWidgetStyle.BOTTOM_STRIP -> "CLEAN_CARD"
    }

    if (familyEnabled.trim() == "NONE") {
        return FamilyWidgetMigration(
            style = legacyStyle,
            color = legacyColor,
            enabled = false,
            hidden = false,
            bubblePosition = legacyBubblePosition,
            stripDelta = legacyStripDelta,
            clearFamilyState = true
        )
    }

    val enabledKinds = familyEnabled.split(',')
        .map { it.trim() }
        .filter { it in FAMILY_KIND_PRECEDENCE }
        .toSet()
    // Blank (never chosen) or garbage-only: the legacy kind is
    // the chosen one, so its saved placement/colour — written
    // when the family rendered the migrated legacy widget —
    // still survives; style and master switch stay legacy.
    val chosen = if (enabledKinds.isEmpty()) {
        legacyKind
    } else {
        FAMILY_KIND_PRECEDENCE.firstOrNull { kind ->
            kind in enabledKinds && placements[kind]?.hidden != true
        } ?: FAMILY_KIND_PRECEDENCE.first { it in enabledKinds }
    }
    val style = when (chosen) {
        "CLEAN_CARD" -> TransferWidgetStyle.BOTTOM_STRIP
        else -> TransferWidgetStyle.BUBBLE
    }
    val placement = placements[chosen]
    // Blank/garbage enabled: vc263's hide wrote only the
    // family placement (hidden=1), so the placement decides
    // when one exists; legacy hidden is only the fallback
    // when no placement was ever saved. Reading legacyHidden
    // first resurrected a hidden widget on upgrade.
    val hidden = when {
        enabledKinds.isEmpty() -> placement?.hidden ?: legacyHidden
        placement != null -> placement.hidden
        else -> false
    }
    val colour = colours[chosen]?.let { (preset, custom) ->
        familyColourToLegacy(preset, custom)
    } ?: legacyColor

    var bubblePosition = legacyBubblePosition
    var stripDelta = legacyStripDelta
    if (placement != null) {
        val width = contentWidthDp.coerceAtLeast(1f)
        val height = contentHeightDp.coerceAtLeast(1f)
        when (style) {
            TransferWidgetStyle.BUBBLE -> {
                val size = TransferBubbleLayout.BUBBLE_SIZE_DP
                bubblePosition = BubbleOffset(
                    x = placement.centreX * width - size / 2f,
                    y = placement.centreY * height - size / 2f
                )
            }
            TransferWidgetStyle.BOTTOM_STRIP -> {
                val home = TransferStripLayout.stripOffset(width, height)
                val barWidth = TransferStripLayout.stripWidth(width)
                val topLeft = BubbleOffset(
                    x = placement.centreX * width - barWidth / 2f,
                    y = placement.centreY * height -
                        TransferStripLayout.BAR_HEIGHT_DP / 2f
                )
                stripDelta = BubbleOffset(
                    topLeft.x - home.x, topLeft.y - home.y
                )
            }
        }
    }
    return FamilyWidgetMigration(
        style = style,
        color = colour,
        enabled = legacyEnabled,
        hidden = hidden,
        bubblePosition = bubblePosition,
        stripDelta = stripDelta,
        clearFamilyState = true
    )
}
