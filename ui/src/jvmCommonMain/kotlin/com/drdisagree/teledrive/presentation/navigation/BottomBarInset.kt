package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.transfers.MiniPlayerPresence
import com.drdisagree.teledrive.presentation.transfers.SelectionBarPresence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Added to scroll padding instead of resizing the screen, so showing the bar never moves the
 * viewport.
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }

/**
 * Resolved once per screen, so a route change never retimes the padding of a screen on its way out.
 */
val LocalBottomBarHeight = compositionLocalOf { 0.dp }

/** 12dp margin, the 64dp bar, and another 12dp margin. */
val BottomBarHeight: Dp = 88.dp

/** Scaffold already parks a FAB above the system inset with its own margin. */
val FabBottomBarInset: Dp = BottomBarHeight - 20.dp

/**
 * vc238: the mini-player bar's fixed height. vc257 gave the second
 * row to a volume slider; vc263 (Pranto 2026-12-24) gives that row
 * to a draggable seek bar instead — 56dp title/transport row (the
 * 48dp buttons keep their targets) + a 48dp seek row (full 48dp
 * touch target) = the same 104dp total, so [MiniPlayerStackHeight]
 * and every inset/lift derived from it are unchanged. At 360dp
 * wide an inline slider would crush the title between the three
 * 48dp buttons, so seek gets its own row.
 */
val MiniPlayerHeight: Dp = 104.dp

/** vc263: the mini-player's seek row height inside [MiniPlayerHeight]. */
val MiniPlayerSeekRowHeight: Dp = 48.dp

/** vc238: gap between the nav pill top and the mini-player above it. */
val MiniPlayerGap: Dp = 8.dp

/** vc238: extra bottom stack the mini-player adds over the nav pill. */
val MiniPlayerStackHeight: Dp = MiniPlayerHeight + MiniPlayerGap

/**
 * vc238: dynamic content bottom inset for the permanent nav pill +
 * mini-player overlay stack. The nav pill never moves; the
 * mini-player overlays above it (8dp gap), so content, the Files
 * selection bar and snackbars inset by both. On nav-hidden screens
 * the mini-player sits at system-inset+12dp and content insets by
 * its own shape (12 margin + mini height + 12 clear; vc257: the
 * mini is 104dp with its seek row, so 128dp — it no longer
 * matches the nav's 88dp shape).
 * With no mini-player (always the case on desktop) the values are
 * exactly the pre-vc238 ones.
 */
fun bottomStackContentInset(navVisible: Boolean, miniVisible: Boolean): Dp = when {
    navVisible && miniVisible -> BottomBarHeight + MiniPlayerStackHeight
    navVisible -> BottomBarHeight
    miniVisible -> 12.dp + MiniPlayerHeight + 12.dp
    else -> 0.dp
}

/**
 * vc238: the mini-player's bottom padding above the system
 * navigation-bar inset. Nav visible: 12 margin + 64 pill + 8 gap =
 * 84dp, so the mini-player's bottom edge sits 8dp above the pill
 * top. Nav hidden: 12dp, the same margin the pill uses.
 */
fun miniPlayerBottomPadding(navVisible: Boolean): Dp =
    if (navVisible) 12.dp + 64.dp + MiniPlayerGap else 12.dp

/**
 * vc238 slice E + checker fix: bottom content clearance a list reserves
 * ABOVE its bottom-bar inset so its last row can scroll fully clear of
 * the transfer bubble at its default dock (bottom-right, above the FAB
 * zone) — the bubble must never rest over row controls or text
 * (Pranto's 2026-12-16 Transfers screenshot).
 *
 * The clearance follows the BUBBLE's presence and lift, never the nav
 * inset: Transfers/Search/Collection/Trash/Recent are nav-hidden, so
 * their inset is 0 while the bubble dock top still sits 252dp above
 * the window bottom (100 shell lift + 88 FAB zone + 64 bubble) — gating
 * on inset>0 reserved nothing exactly where the screenshot was taken.
 * The bubble also lifts by the mini-player (112dp since vc257's
 * volume row) and the Files selection bar, and those lifts do NOT
 * grow the inset by the same amount on nav-hidden screens (mini
 * alone insets 128, not 200), so the
 * reserved total is computed from the actual lift stack:
 * total = 100 lift + mini/selection lifts + 88 FAB zone + 64 bubble
 * + 4 air; clearance above the inset = max(168 floor, total - inset).
 * Nav+no-mini: 256-88=168. Nav+mini: 368-200=168. Hidden+no-mini:
 * 256-0=256. Hidden+mini: 368-128=240. Selection adds its lift.
 * Mirrors TransferBubbleFit.dockClearanceDp on Android, which the
 * geometry tests pin at inset=0 as well as inset=88/200.
 */
val TransferBubbleDockClearance: Dp = 168.dp

/** Shell lift the Android overlay always applies (BOTTOM_NAV_LIFT_DP). */
val TransferBubbleShellLift: Dp = 100.dp

/** FAB zone under the bubble's default dock (16 margin + 56 FAB + 16 air). */
val TransferBubbleFabZone: Dp = 88.dp

/** The bubble itself. */
val TransferBubbleSize: Dp = 64.dp

fun transferBubbleDockClearance(
    bottomBarInset: Dp,
    bubblePresent: Boolean,
    miniVisible: Boolean = false,
    selectionLift: Dp = 0.dp
): Dp {
    if (!bubblePresent) return 0.dp
    val bubbleTopFromWindowBottom = TransferBubbleShellLift +
        (if (miniVisible) MiniPlayerStackHeight else 0.dp) +
        selectionLift + TransferBubbleFabZone + TransferBubbleSize + 4.dp
    return maxOf(
        TransferBubbleDockClearance,
        bubbleTopFromWindowBottom - bottomBarInset
    )
}

/**
 * "The transfer bubble/strip overlay is enabled and floating over the
 * lists" as a presence signal, same discipline as MiniPlayerPresence.
 * The Android overlay publishes it; desktop never does (its rail-form
 * lists keep their old clearance), and a disabled widget reserves
 * nothing. Media-viewer hiding does not clear it: the lists behind the
 * viewer keep a stable inset instead of jumping on return.
 */
object TransferBubblePresence {

    private val _present = MutableStateFlow(false)

    val present: StateFlow<Boolean> get() = _present.asStateFlow()

    fun setPresent(present: Boolean) {
        _present.value = present
    }
}

/**
 * The dock clearance for the list being composed, from the live stack:
 * bubble presence + mini-player + selection-bar lift against this
 * screen's bottom-bar inset. Every list the bubble floats over
 * (Transfers, Files, Gallery, Home, Search, Collection, Trash,
 * Recent) reserves inset + this, so the last row clears the dock on
 * nav-visible and nav-hidden screens alike.
 */
@Composable
fun transferBubbleDockClearanceNow(): Dp {
    val bubblePresent by TransferBubblePresence.present.collectAsState()
    val miniVisible by MiniPlayerPresence.visible.collectAsState()
    val selectionLiftDp by SelectionBarPresence.liftDp.collectAsState()
    return transferBubbleDockClearance(
        bottomBarInset = LocalBottomBarInset.current,
        bubblePresent = bubblePresent,
        miniVisible = miniVisible,
        selectionLift = selectionLiftDp.dp
    )
}
