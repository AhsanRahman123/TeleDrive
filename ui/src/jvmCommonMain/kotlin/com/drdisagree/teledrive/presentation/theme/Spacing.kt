package com.drdisagree.teledrive.presentation.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The spacing scale for the reskin (design-system spec §3.2).
 *
 * Values are the app's own dominant measurements, not imported: 12dp is the
 * current FileListItem horizontal padding, 16dp the current player
 * bottom-chrome padding, 24dp the current settings section spacer and player
 * sheet horizontal padding, and 32dp the current AudioStage horizontal
 * padding. Grid: 4dp base.
 *
 * Additive only: nothing consumes these tokens until a surface opts in.
 */
data class Spacing(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp
)

val TeleDriveSpacing = Spacing()

/** Short alias matching the spec's `space.xs` / `space.lg` notation. */
val space: Spacing = TeleDriveSpacing
