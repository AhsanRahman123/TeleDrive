package com.drdisagree.teledrive.presentation.platform

/**
 * vc210 Note 9: visibility rule for the upload picker's search-results
 * jump-to-top / jump-to-bottom pill.
 *
 * Pure logic — no Android / Compose types — so the rule is unit-tested on
 * the host, following the vc209 pattern of [searchUploadPickerStorage].
 *
 * The pill itself is the shared `DesktopScrollEdgeControls` composable the
 * Files screen uses (translucent row of two IconButtons; top animates to
 * item 0, bottom animates to the last item). This function decides only
 * WHEN it is shown in the picker:
 *
 * - Only over universal-search results ([searchMode]): unfiltered folder
 *   browsing keeps its exact previous surface, with no pill.
 * - Only when the results actually scroll ([canScrollBackward] or
 *   [canScrollForward], read off the results list/grid state): a result
 *   set that fits on one screen can be neither scrolled up nor down, so
 *   both flags are false and no pill appears. Once scrolled to the middle
 *   both are true; at either edge exactly one is true — in every one of
 *   those states a jump in at least one direction is meaningful, so the
 *   pill (which carries both arrows, like Files) is shown.
 */
fun uploadPickerScrollPillVisible(
    searchMode: Boolean,
    canScrollBackward: Boolean,
    canScrollForward: Boolean
): Boolean = searchMode && (canScrollBackward || canScrollForward)
