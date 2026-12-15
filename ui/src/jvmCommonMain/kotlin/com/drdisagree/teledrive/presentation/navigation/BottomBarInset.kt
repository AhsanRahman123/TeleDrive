package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
 * vc238 slice E: bottom content clearance a list reserves ABOVE its
 * bottom-bar inset so its last row can scroll fully clear of the transfer
 * bubble at its default dock (bottom-right, above the FAB zone) — the
 * bubble must never rest over row controls or text (Pranto's 2026-12-16
 * Transfers screenshot: the bubble over the rows, its own text clipped).
 * Stack above the inset: shell lift margin (100 - 88) + FAB zone (88) +
 * bubble (64) = 164 dp, rounded up with air. Mirrors
 * TransferBubbleFit.DOCK_CLEARANCE_ABOVE_BOTTOM_BAR_DP on Android, which
 * the geometry tests pin; when the mini-player grows the inset and the
 * bubble lift together, this clearance above the inset is unchanged.
 * Consumed by the Transfers, Files, Gallery and Home lists — every
 * surface the bubble floats over.
 */
val TransferBubbleDockClearance: Dp = 168.dp

/** [TransferBubbleDockClearance] in the bottom-bar form, nothing in the rail form. */
fun transferBubbleDockClearance(bottomBarInset: Dp): Dp =
    if (bottomBarInset > 0.dp) TransferBubbleDockClearance else 0.dp
