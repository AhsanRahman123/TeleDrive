package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 item 11: Arc sheet geometry in landscape. Pranto's phone is
 * 806x360 dp landscape: the overflow sheet's 8 rows x 56 dp (~482 dp
 * with padding) clipped with the volume slider drawn over the Lyrics
 * row, inside a full-width white slab whose content column was only
 * half of it; the Lyrics body was a fixed 480 dp in a 360 dp-tall
 * window. The scaffold now caps the SHEET width in landscape, caps
 * the scrollable body height so rows scroll under a pinned title, and
 * the Lyrics body takes min(480, available). Portrait numbers are the
 * old ones — nothing shrinks there. Rows are never compacted; scroll
 * is the fix.
 */
class ArcSheetLandscapeTest {

    @Test
    fun `landscape sheet width is capped portrait keeps the material default`() {
        assertEquals(420, arcSheetMaxWidthDp(isLandscape = true))
        // Portrait: null = BottomSheetDefaults.SheetMaxWidth, the exact
        // pre-vc238 behaviour (full width on a phone).
        assertEquals(null, arcSheetMaxWidthDp(isLandscape = false))
    }

    @Test
    fun `overflow body scrolls in landscape and fits whole in portrait`() {
        // 7 overflow rows under the pinned title row = 392 dp of rows.
        val overflowRowsDp = 7 * 56
        val landscapeCap = arcSheetBodyMaxHeightDp(screenHeightDp = 360)
        assertTrue(
            "landscape cap $landscapeCap must force scroll of $overflowRowsDp",
            landscapeCap < overflowRowsDp
        )
        // Drag handle (~18) + pinned title row (56) + body cap +
        // bottom padding (16) stays inside the 360 dp window.
        assertTrue(18 + 56 + landscapeCap + 16 <= 360)
        // Portrait 800 dp: the whole overflow fits, no scroll needed —
        // every row visible at once exactly as before.
        assertTrue(arcSheetBodyMaxHeightDp(screenHeightDp = 800) >= overflowRowsDp)
    }

    @Test
    fun `sheet column height cap leaves the drag handle on screen`() {
        assertTrue(arcSheetColumnMaxHeightDp(screenHeightDp = 360) <= 360 - 18)
        assertTrue(arcSheetColumnMaxHeightDp(screenHeightDp = 800) >= 480 + 56)
        // Degenerate split-screen panes floor instead of going negative.
        assertTrue(arcSheetColumnMaxHeightDp(screenHeightDp = 100) > 0)
        assertTrue(arcSheetBodyMaxHeightDp(screenHeightDp = 100) > 0)
    }

    @Test
    fun `lyrics body is 480 in portrait and fits the landscape window`() {
        assertEquals(480, arcLyricsSheetHeightDp(screenHeightDp = 800))
        val landscape = arcLyricsSheetHeightDp(screenHeightDp = 360)
        assertTrue("landscape lyrics $landscape", landscape < 480)
        // Handle + title + body + padding inside 360.
        assertTrue(18 + 56 + landscape + 16 <= 360)
        assertTrue(arcLyricsSheetHeightDp(screenHeightDp = 100) > 0)
    }
}
