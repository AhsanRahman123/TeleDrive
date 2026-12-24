package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
 * vc263: list clearance above the bottom-bar inset is derived
 * from the transfer widgets' ACTUAL visible bounds, published by
 * the widget coordinator (WidgetChromePresence.bottomClearanceDp).
 * The bubble-era fixed 168dp reserve (and its 100dp shell lift /
 * 88dp FAB zone / 64dp bubble model) is deleted: when no widget
 * sits in the bottom zone the clearance is zero, and a quiet
 * idle-minimal widget reserves only its own small height.
 */
fun transferBubbleDockClearance(
    bottomBarInset: Dp,
    bubblePresent: Boolean,
    actualClearanceDp: Float = 0f
): Dp {
    if (!bubblePresent) return 0.dp
    // The coordinator already measured against the bottom stack;
    // the inset argument stays for call-site compatibility.
    return actualClearanceDp.coerceAtLeast(0f).dp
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
    val actual by com.drdisagree.teledrive.presentation.transfers
        .WidgetChromePresence.bottomClearanceDp.collectAsState()
    return transferBubbleDockClearance(
        bottomBarInset = LocalBottomBarInset.current,
        bubblePresent = bubblePresent,
        actualClearanceDp = actual
    )
}
