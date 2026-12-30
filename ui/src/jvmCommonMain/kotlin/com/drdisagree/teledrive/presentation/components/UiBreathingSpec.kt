package com.drdisagree.teledrive.presentation.components

/**
 * vc280 Note 86 (UI breathing): Pranto compared the original
 * TeleDrive with ours — the original feels spacious, ours compact
 * and cluttered. Diff-auditing upstream 1.6.0 shows its rows are not
 * bigger (48 dp thumb / 12 dp side / 8 dp vertical / 14 dp spacer);
 * the spacious feel is how little chrome stacks over the list. Ours
 * piled tabs + breadcrumbs + a segmented row + a filter strip +
 * filter chips + a big scroll pill with a 64 dp top gap over rows
 * squeezed to a 56 dp thumb / 8 dp vertical padding.
 *
 * This object is the one seam every browsing surface reads so the
 * breathing cannot drift apart again:
 *  - comfortable rows are original-class or roomier ([FileRowSpecs],
 *    folder/picker rows below); the Compact density setting keeps
 *    its own tighter values in the row composables, untouched;
 *  - filter bars open collapsed by default and remember his choice
 *    per surface ([rememberFiltersCollapsed], [FiltersStrip]);
 *  - chips are slim ([SlimFilterChip]);
 *  - the scroll pill's visual is small while its touch target stays
 *    48 dp per half, and list top clearance derives from the pill;
 *  - bottom clearance always lets the last row scroll fully clear
 *    of the FAB and the bottom nav ([listBottomClearanceDp]).
 */
object UiBreathing {

    /** Folder-row icon box (comfortable); aligns beside file thumbs. */
    const val FolderIconBoxDp = 56
    const val FolderIconDp = 28

    /** Upload/folder picker rows (comfortable). */
    const val PickerRowThumbDp = 60
    const val PickerRowVerticalPaddingDp = 10
    const val FolderPickerIconBoxDp = 52
    const val FolderPickerIconDp = 26

    /** Slim chip: visual below Material's 32 dp, touch stays real. */
    const val ChipVisualHeightDp = 28
    const val ChipTouchHeightDp = 40

    /** Scroll pill: small visual, unchanged 48 dp touch per half. */
    const val ScrollPillVisualWidthDp = 64
    const val ScrollPillVisualHeightDp = 26
    const val ScrollPillArrowDp = 16
    const val ScrollPillTouchWidthDp = 96
    const val ScrollPillTouchHeightDp = 48

    /** Every pill call site anchors TopEnd with this top offset. */
    const val ScrollPillTopOffsetDp = 8

    /**
     * Top content padding for a list with the scroll pill floating
     * over its top end: the pill visual's bottom edge plus 8 dp of
     * air. The visual is centred in its 48 dp touch box, so this is
     * 8 + 11 + 26 + 8 = 53 dp — the first row rests clear of the
     * pill he can see, without vc209's 64 dp dead gap.
     */
    fun scrollPillTopClearanceDp(): Int =
        ScrollPillTopOffsetDp +
            (ScrollPillTouchHeightDp - ScrollPillVisualHeightDp) / 2 +
            ScrollPillVisualHeightDp + 8

    /**
     * The FAB zone a list's last row must clear even with no bottom
     * bar: the + FAB (56 dp) plus its parking gap above the nav
     * inset. Matches the floor Files/Home already reserved.
     */
    const val FabZoneDp = 88

    /**
     * Bottom content padding (dp) so the last row scrolls fully
     * clear of everything floating over the list bottom: the bottom
     * nav inset is always carried, and above it whichever is taller
     * of the FAB zone and the transfer bubble's dock clearance.
     */
    fun listBottomClearanceDp(
        bottomBarInsetDp: Int,
        bubbleClearanceDp: Int
    ): Int = bottomBarInsetDp + maxOf(FabZoneDp, bubbleClearanceDp)
}

