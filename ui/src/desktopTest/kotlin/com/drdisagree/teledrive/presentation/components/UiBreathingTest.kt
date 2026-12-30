package com.drdisagree.teledrive.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 Note 86 (UI breathing): the original TeleDrive felt spacious
 * because little chrome stacked over the list — ours piled tabs,
 * breadcrumbs, a segmented row, a filter strip, filter chips and a
 * 48 dp scroll pill with a 64 dp top gap over compact rows. These
 * tests pin the breathing seam every surface reads: original-class
 * rows, slim chips, a small scroll pill whose touch target does not
 * shrink, and bottom clearance that always lets the last row scroll
 * fully clear of the FAB + bottom nav.
 */
class UiBreathingTest {

    @Test
    fun `scroll pill visual is small but its touch target is unchanged`() {
        // Was 76x30 visual / 18 dp arrows (vc278). Smaller visual now…
        assertTrue(UiBreathing.ScrollPillVisualWidthDp < 76)
        assertTrue(UiBreathing.ScrollPillVisualHeightDp < 30)
        assertTrue(UiBreathing.ScrollPillArrowDp <= 16)
        // …same 48 dp touch point per half, so tapping never got harder.
        assertEquals(96, UiBreathing.ScrollPillTouchWidthDp)
        assertEquals(48, UiBreathing.ScrollPillTouchHeightDp)
        assertTrue(
            UiBreathing.ScrollPillVisualWidthDp <
                UiBreathing.ScrollPillTouchWidthDp
        )
        assertTrue(
            UiBreathing.ScrollPillVisualHeightDp <
                UiBreathing.ScrollPillTouchHeightDp
        )
    }

    @Test
    fun `top clearance clears the pill visual with air and beats the old gap`() {
        // Pill anchored top = 8 dp; its visual is centred in the 48 dp
        // touch box. The first row must rest below the visual bottom
        // plus air, and the whole gap must be smaller than vc209's 64.
        val visualBottom = UiBreathing.ScrollPillTopOffsetDp +
            (UiBreathing.ScrollPillTouchHeightDp -
                UiBreathing.ScrollPillVisualHeightDp) / 2 +
            UiBreathing.ScrollPillVisualHeightDp
        assertTrue(UiBreathing.scrollPillTopClearanceDp() >= visualBottom + 4)
        assertTrue(UiBreathing.scrollPillTopClearanceDp() < 64)
    }

    @Test
    fun `chips are slim with a real touch target`() {
        // Material FilterChip renders 32 dp tall; slim chips sit below
        // that while keeping a >= 40 dp touch height.
        assertTrue(UiBreathing.ChipVisualHeightDp < 32)
        assertTrue(UiBreathing.ChipTouchHeightDp >= 40)
        assertTrue(
            UiBreathing.ChipTouchHeightDp >= UiBreathing.ChipVisualHeightDp
        )
    }

    @Test
    fun `bottom clearance always clears fab and bottom nav`() {
        // No bottom bar (rail form): still clears the FAB zone.
        assertTrue(
            UiBreathing.listBottomClearanceDp(
                bottomBarInsetDp = 0,
                bubbleClearanceDp = 0
            ) >= UiBreathing.FabZoneDp
        )
        // Bottom nav present: inset is carried, never eaten.
        val withNav = UiBreathing.listBottomClearanceDp(
            bottomBarInsetDp = 88,
            bubbleClearanceDp = 0
        )
        assertTrue(withNav >= 88 + UiBreathing.FabZoneDp)
        // Transfer bubble docked taller than the FAB: bubble wins.
        val withBubble = UiBreathing.listBottomClearanceDp(
            bottomBarInsetDp = 88,
            bubbleClearanceDp = 168
        )
        assertEquals(88 + 168, withBubble)
    }

    @Test
    fun `comfortable rows are original class or roomier`() {
        // Upstream 1.6.0 rows: 48 dp thumb, 12 dp horizontal, 8 dp
        // vertical, 14 dp spacer. Comfortable must never sit below
        // that class again; folder and picker rows match it too.
        assertTrue(FileRowSpecs.List.thumbnailDp >= 56)
        assertTrue(FileRowSpecs.List.horizontalPaddingDp >= 12)
        assertTrue(FileRowSpecs.List.verticalPaddingDp >= 10)
        assertTrue(FileRowSpecs.List.thumbnailSpacerDp >= 14)
        assertTrue(FileRowSpecs.List.rowHeightDp >= 80)
        assertTrue(UiBreathing.FolderIconBoxDp >= 48)
        assertTrue(UiBreathing.PickerRowThumbDp >= 54)
        assertTrue(UiBreathing.PickerRowVerticalPaddingDp >= 10)
        // Details stays the roomier variant (vc189 Note 40 distinction).
        assertTrue(
            FileRowSpecs.Details.rowHeightDp > FileRowSpecs.List.rowHeightDp
        )
    }
}
