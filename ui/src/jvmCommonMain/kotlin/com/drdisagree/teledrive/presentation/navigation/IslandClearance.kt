package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * vc276 (Note 47): the island anchor clears the REAL header,
 * not a hard-coded 64 dp zone. Home's large flexible top bar
 * is far taller than 64 dp expanded and its title travels
 * through the old pill zone while collapsing, so the pill sat
 * over "Pranto Drive". Screens with a non-standard header
 * report its measured height (dp below the status bar) here;
 * the shell anchors dot/pill/card below it as one, gliding
 * with the collapse. The expanded card likewise reports the
 * clearance list content needs so search/filters are pushed
 * clear instead of covered (Note 48).
 */
class IslandClearanceState {
    /** Header height in dp below the status bar (64 standard). */
    var headerBottomDp by mutableFloatStateOf(STANDARD_HEADER_DP)

    /**
     * Top content clearance in dp below the header that the
     * current island form needs (pill 64, expanded card more).
     */
    var expandedClearanceDp by mutableFloatStateOf(
        STANDARD_HEADER_DP
    )

    companion object {
        const val STANDARD_HEADER_DP: Float = 64f
    }
}

val LocalIslandClearance = compositionLocalOf {
    IslandClearanceState()
}

/**
 * Report a measured header height while this screen is
 * composed; resets to the standard 64 dp on dispose so the
 * next screen never inherits a stale clearance.
 */
@Composable
fun ReportIslandHeaderClearance(headerBottomDp: Float) {
    val clearance = LocalIslandClearance.current
    SideEffect { clearance.headerBottomDp = headerBottomDp }
    DisposableEffect(clearance) {
        onDispose {
            clearance.headerBottomDp =
                IslandClearanceState.STANDARD_HEADER_DP
        }
    }
}
