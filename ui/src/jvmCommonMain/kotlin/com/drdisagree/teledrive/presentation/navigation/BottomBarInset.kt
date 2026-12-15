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

/** vc238: the mini-player bar's fixed height (same as the nav pill). */
val MiniPlayerHeight: Dp = 64.dp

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
 * the same 88dp shape as the nav (12 margin + 64 bar + 12 clear).
 * With no mini-player (always the case on desktop) the values are
 * exactly the pre-vc238 ones.
 */
fun bottomStackContentInset(navVisible: Boolean, miniVisible: Boolean): Dp = when {
    navVisible && miniVisible -> BottomBarHeight + MiniPlayerStackHeight
    navVisible -> BottomBarHeight
    miniVisible -> BottomBarHeight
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
