package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 Note 14 — the orientation algebra behind "the edited image
 * IS the normal image" (EditedImageOrientation.kt). This class
 * REPLACES RotationTransformTest with a declared reason: that class
 * pinned the vc191/vc200 layer-frame model (transposed engine box +
 * graphicsLayer rotation), whose pan-follows-finger properties were
 * proven on paper twice and refuted on Pranto's phone twice (vc194
 * verdict, vc200 field verdict 23:17 "same issue", widened by note
 * 14 to every transformed mode including mirror). The layer frame is
 * gone; what needs pinning now is that the EXIF value baked into the
 * edited copy composes the user's edit with the file's existing
 * orientation exactly as the old layer displayed it.
 *
 * PLANTED FAILURE: if composedExifOrientation ignored the existing
 * orientation (treated every file as orientation 1 — the naive
 * bake), the existing-EXIF tests below go red; if the flip/rotation
 * order were swapped (rotate first, then flip — the other plausible
 * reading), the transpose/transverse expectations (values 5 and 7)
 * swap and go red.
 */
class EditedImageOrientationTest {

    private val rotations = listOf(0, 90, 180, 270)
    private val booleans = listOf(false, true)

    @Test
    fun `decomposition matches the androidx 1_4_2 table telephoto consumes`() {
        // ExifInterface.getRotationDegrees()/isFlipped() in
        // androidx.exifinterface 1.4.2, read from the library source:
        // flipped first, then rotated clockwise by rotationDegrees.
        assertEquals(0 to false, decomposeExifOrientation(1))
        assertEquals(0 to true, decomposeExifOrientation(2))
        assertEquals(180 to false, decomposeExifOrientation(3))
        assertEquals(180 to true, decomposeExifOrientation(4))
        assertEquals(270 to true, decomposeExifOrientation(5))
        assertEquals(90 to false, decomposeExifOrientation(6))
        assertEquals(90 to true, decomposeExifOrientation(7))
        assertEquals(270 to false, decomposeExifOrientation(8))
        // Undefined/absent orientation is identity, as in androidx.
        assertEquals(0 to false, decomposeExifOrientation(0))
        assertEquals(0 to false, decomposeExifOrientation(-1))
    }

    @Test
    fun `value and decomposition are exact inverses for all eight orientations`() {
        for (value in 1..8) {
            val (theta, flipped) = decomposeExifOrientation(value)
            assertEquals("value $value", value, exifOrientationValue(theta, flipped))
        }
    }

    @Test
    fun `edits on an identity file produce their own orientation values`() {
        assertEquals(1, composedExifOrientation(1, 0, false, false))
        assertEquals(6, composedExifOrientation(1, 90, false, false))
        assertEquals(3, composedExifOrientation(1, 180, false, false))
        assertEquals(8, composedExifOrientation(1, 270, false, false))
        assertEquals(2, composedExifOrientation(1, 0, true, false)) // mirror horizontal
        assertEquals(4, composedExifOrientation(1, 0, false, true)) // mirror vertical
        // Rotate 90 CW after a horizontal mirror is the transverse
        // transform; after a vertical mirror it is the transpose.
        assertEquals(7, composedExifOrientation(1, 90, true, false))
        assertEquals(5, composedExifOrientation(1, 90, false, true))
        // Both mirrors together are a 180 rotation, at any rotation.
        assertEquals(3, composedExifOrientation(1, 0, true, true))
        assertEquals(8, composedExifOrientation(1, 90, true, true))
    }

    @Test
    fun `the edit composes on top of the file's existing exif orientation`() {
        // A camera photo stored sideways (EXIF 6 = display rotated
        // 90 CW): one more viewer rotation of 90 CW displays it at
        // 180, so the baked copy must carry orientation 3 — a bake
        // that ignored the existing tag would write 6 and the engine
        // would show the photo 90 degrees off.
        assertEquals(3, composedExifOrientation(6, 90, false, false))
        assertEquals(1, composedExifOrientation(6, 270, false, false))
        assertEquals(6, composedExifOrientation(3, 270, false, false))
        // Mirroring a sideways photo: flip applied in DISPLAY space,
        // on top of the EXIF display transform.
        assertEquals(5, composedExifOrientation(6, 0, true, false))
        assertEquals(7, composedExifOrientation(6, 0, false, true))
        // Mirroring a mirrored file cancels back to normal.
        assertEquals(1, composedExifOrientation(2, 0, true, false))
        assertEquals(1, composedExifOrientation(3, 180, false, false))
        // No edit never changes the stored orientation.
        for (value in 1..8) {
            assertEquals(value, composedExifOrientation(value, 0, false, false))
        }
    }

    @Test
    fun `every composition is invertible by some edit in the same control set`() {
        // The viewer offers exactly (quarter rotation x mirrorH x
        // mirrorV) = 16 edits; the dihedral group is closed, so for
        // every existing orientation and every edit there must be an
        // edit in the same set that composes back to the original —
        // the user can always undo a transform with the same buttons.
        for (existing in 1..8) {
            for (rotation in rotations) {
                for (mh in booleans) {
                    for (mv in booleans) {
                        val composed = composedExifOrientation(existing, rotation, mh, mv)
                        var undoExists = false
                        for (r2 in rotations) {
                            for (mh2 in booleans) {
                                for (mv2 in booleans) {
                                    if (composedExifOrientation(composed, r2, mh2, mv2) == existing) {
                                        undoExists = true
                                    }
                                }
                            }
                        }
                        assertTrue(
                            "no undo for existing $existing edit ($rotation, $mh, $mv) -> $composed",
                            undoExists
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `quarter turn orientations swap the displayed dimensions`() {
        for (value in listOf(5, 6, 7, 8)) {
            assertTrue("value $value", exifOrientationSwapsDimensions(value))
        }
        for (value in listOf(1, 2, 3, 4)) {
            assertFalse("value $value", exifOrientationSwapsDimensions(value))
        }
    }

    @Test
    fun `identity edit detection follows the controls`() {
        assertTrue(isIdentityEdit(0, false, false))
        assertTrue(isIdentityEdit(360, false, false))
        assertFalse(isIdentityEdit(90, false, false))
        assertFalse(isIdentityEdit(0, true, false))
        assertFalse(isIdentityEdit(0, false, true))
    }
}
