package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 Note 11 — the rotation/coordinate layer (RotationTransform.kt)
 * that wraps the frozen pinch engine: at quarter turns the engine is
 * laid out in the transposed viewport and the whole box is rotated, so
 * the engine's own frame is the rotated frame.
 *
 * PLANTED FAILURE: if the 90-degree axis swap is removed from
 * rotateVector (e.g. it returns the input unchanged for every
 * rotation), the axis-swap, pan-follows-finger and focal tests below
 * go red — that is exactly the pre-fix behaviour, where the gesture
 * frame ignored the rotation.
 */
class RotationTransformTest {

    private val rotations = listOf(0, 90, 180, 270)

    // A portrait phone viewport and the engine box it implies.
    private val screenW = 1000f
    private val screenH = 2000f

    private fun engineSize(rotation: Int): Pair<Float, Float> =
        engineViewportSize(rotation, screenW, screenH)

    private fun assertVectorEquals(expected: Pair<Float, Float>, actual: Pair<Float, Float>) {
        assertEquals(expected.first, actual.first, 0.0001f)
        assertEquals(expected.second, actual.second, 0.0001f)
    }

    private fun screenPointOf(rotation: Int, engineX: Float, engineY: Float): Pair<Float, Float> {
        val (ew, eh) = engineSize(rotation)
        return engineToScreenPoint(
            rotationDegrees = rotation,
            pointX = engineX,
            pointY = engineY,
            engineCentreX = ew / 2f,
            engineCentreY = eh / 2f,
            screenCentreX = screenW / 2f,
            screenCentreY = screenH / 2f
        )
    }

    @Test
    fun `viewport swaps only at quarter turns`() {
        assertEquals(screenW to screenH, engineViewportSize(0, screenW, screenH))
        assertEquals(screenH to screenW, engineViewportSize(90, screenW, screenH))
        assertEquals(screenW to screenH, engineViewportSize(180, screenW, screenH))
        assertEquals(screenH to screenW, engineViewportSize(270, screenW, screenH))
        // Unnormalized degrees behave the same.
        assertEquals(screenH to screenW, engineViewportSize(450, screenW, screenH))
        assertEquals(screenH to screenW, engineViewportSize(-90, screenW, screenH))
        assertFalse(isQuarterTurnRotation(0))
        assertTrue(isQuarterTurnRotation(90))
        assertFalse(isQuarterTurnRotation(180))
        assertTrue(isQuarterTurnRotation(270))
    }

    @Test
    fun `rotated engine box occupies exactly the screen viewport`() {
        // The transposed box, rotated about the shared centre, must
        // cover the viewport corner-for-corner at every rotation:
        // each engine-box corner lands on a screen corner.
        for (rotation in rotations) {
            val (ew, eh) = engineSize(rotation)
            val corners = listOf(
                screenPointOf(rotation, 0f, 0f),
                screenPointOf(rotation, ew, 0f),
                screenPointOf(rotation, 0f, eh),
                screenPointOf(rotation, ew, eh)
            )
            val screenCorners = setOf(
                0f to 0f, screenW to 0f, 0f to screenH, screenW to screenH
            )
            assertEquals("rotation $rotation", screenCorners, corners.toSet())
        }
    }

    @Test
    fun `display rotation swaps and flips axes per quarter turn`() {
        // Engine +x (right in the image's own frame):
        assertVectorEquals(1f to 0f, rotateVector(0, 1f, 0f))
        assertVectorEquals(0f to 1f, rotateVector(90, 1f, 0f)) // points down the screen
        assertVectorEquals(-1f to 0f, rotateVector(180, 1f, 0f))
        assertVectorEquals(0f to -1f, rotateVector(270, 1f, 0f))
        // Engine +y (down in the image's own frame):
        assertVectorEquals(0f to 1f, rotateVector(0, 0f, 1f))
        assertVectorEquals(-1f to 0f, rotateVector(90, 0f, 1f)) // points left on screen
        assertVectorEquals(0f to -1f, rotateVector(180, 0f, 1f))
        assertVectorEquals(1f to 0f, rotateVector(270, 0f, 1f))
    }

    @Test
    fun `pan follows the finger exactly at every rotation`() {
        // The engine pans by engineDeltaForScreenDelta; displayed
        // through the rotation, the content must move by exactly the
        // finger's screen delta — no axis swap, no sign flip, no drift.
        val fingerDeltas = listOf(37f to -12f, -120f to 0f, 0f to 85f, 64f to 64f)
        for (rotation in rotations) {
            for ((dx, dy) in fingerDeltas) {
                val (ex, ey) = engineDeltaForScreenDelta(rotation, dx, dy)
                val (sx, sy) = rotateVector(rotation, ex, ey)
                assertEquals("rotation $rotation dx", dx, sx, 0.0001f)
                assertEquals("rotation $rotation dy", dy, sy, 0.0001f)
            }
        }
    }

    @Test
    fun `engine pan delta at 90 degrees is the swapped signed delta`() {
        // Finger drags right: at 90 degrees the content must travel
        // along the engine's -y axis; finger drags down: engine +x.
        assertVectorEquals(0f to -10f, engineDeltaForScreenDelta(90, 10f, 0f))
        assertVectorEquals(10f to 0f, engineDeltaForScreenDelta(90, 0f, 10f))
        assertVectorEquals(0f to 10f, engineDeltaForScreenDelta(270, 10f, 0f))
        assertVectorEquals(-10f to 0f, engineDeltaForScreenDelta(270, 0f, 10f))
        assertVectorEquals(-10f to -10f, engineDeltaForScreenDelta(180, 10f, 10f))
        assertVectorEquals(10f to 10f, engineDeltaForScreenDelta(0, 10f, 10f))
    }

    @Test
    fun `a panned content point moves on screen by the finger delta at every rotation`() {
        // Full composition: a content point displayed at engine
        // position p, panned by the engine delta for a finger drag,
        // must appear on screen displaced by exactly that drag.
        for (rotation in rotations) {
            val (ew, eh) = engineSize(rotation)
            val startEngine = (ew * 0.3f) to (eh * 0.7f)
            val finger = 45f to -30f
            val (ex, ey) = engineDeltaForScreenDelta(rotation, finger.first, finger.second)
            val before = screenPointOf(rotation, startEngine.first, startEngine.second)
            val after = screenPointOf(
                rotation,
                startEngine.first + ex,
                startEngine.second + ey
            )
            assertEquals("rotation $rotation dx", finger.first, after.first - before.first, 0.001f)
            assertEquals("rotation $rotation dy", finger.second, after.second - before.second, 0.001f)
        }
    }

    @Test
    fun `pinch focal point stays fixed on screen at every rotation`() {
        // Zooming about an engine-frame focal point must keep the
        // content point under the finger at the same screen position,
        // exactly as at 0 degrees.
        for (rotation in rotations) {
            val (ew, eh) = engineSize(rotation)
            val focal = (ew * 0.62f) to (eh * 0.38f)
            val before = screenPointOf(rotation, focal.first, focal.second)
            val zoomed = zoomedDisplayPoint(focal.first, focal.second, focal.first, focal.second, 2.5f)
            val after = screenPointOf(rotation, zoomed.first, zoomed.second)
            assertEquals("rotation $rotation focal x", before.first, after.first, 0.001f)
            assertEquals("rotation $rotation focal y", before.second, after.second, 0.001f)
        }
    }

    @Test
    fun `pinch spreads other points radially by the zoom factor at every rotation`() {
        // A non-focal point's screen distance from the focal's screen
        // position scales by exactly the zoom factor — the focal zoom
        // is a pure radial spread in the rotated frame too.
        for (rotation in rotations) {
            val (ew, eh) = engineSize(rotation)
            val focal = (ew * 0.5f) to (eh * 0.5f)
            val point = (ew * 0.75f) to (eh * 0.25f)
            val focalScreen = screenPointOf(rotation, focal.first, focal.second)
            val beforeScreen = screenPointOf(rotation, point.first, point.second)
            val zoomed = zoomedDisplayPoint(point.first, point.second, focal.first, focal.second, 2f)
            val afterScreen = screenPointOf(rotation, zoomed.first, zoomed.second)
            val beforeDist = kotlin.math.hypot(
                (beforeScreen.first - focalScreen.first).toDouble(),
                (beforeScreen.second - focalScreen.second).toDouble()
            )
            val afterDist = kotlin.math.hypot(
                (afterScreen.first - focalScreen.first).toDouble(),
                (afterScreen.second - focalScreen.second).toDouble()
            )
            assertEquals("rotation $rotation spread", beforeDist * 2.0, afterDist, 0.01)
        }
    }

    // ---- vc200 Item 7: the size-coercion defect and the requiredSize fix ----

    @Test
    fun `a preferred size request for the transposed box collapses to a square`() {
        // THE vc191 DEFECT, stated in Compose's own sizing rule: the
        // engine box was requested with Modifier.size (a preferred
        // size) inside the W x H viewport, so each axis was coerced
        // into the viewport's constraints — the "transposed" box the
        // engine actually got was (W x W), never (H x W). Its fit,
        // viewport and pan bounds were a square's, and rotating that
        // square's geometry onto the screen is the vc194 verdict:
        // pan axes/travel wrong at quarter turns, inside and outside
        // zip (both routes share ZoomableImage).
        // PLANTED FAILURE: if coercedPreferredSize stopped coercing
        // (returned its input), this test goes red — and so would the
        // premise of the requiredSize fix in ZoomableImage.
        for (rotation in listOf(90, 270)) {
            val (ew, eh) = engineSize(rotation)
            assertEquals(screenW to screenW, coercedPreferredSize(ew, eh, screenW, screenH))
        }
        // At 0/180 the request already fits the constraints, so the
        // coercion is a no-op — which is why only quarter turns broke
        // and why the fix must (and does) leave 0/180 untouched.
        for (rotation in listOf(0, 180)) {
            val (ew, eh) = engineSize(rotation)
            assertEquals(ew to eh, coercedPreferredSize(ew, eh, screenW, screenH))
        }
    }

    @Test
    fun `the required engine box is the transposed viewport at quarter turns`() {
        // What Modifier.requiredSize measures, and what ZoomableImage
        // now requests: exactly engineViewportSize, unconverged by the
        // parent constraints — the frame every other test in this
        // class specifies (corners, pan-follows-finger, focal
        // fixedness). At 0/180 it is the viewport itself, identical
        // to what Modifier.size produced there.
        for (rotation in rotations) {
            val (ew, eh) = engineSize(rotation)
            if (isQuarterTurnRotation(rotation)) {
                assertEquals(screenH to screenW, ew to eh)
            } else {
                assertEquals(screenW to screenH, ew to eh)
            }
        }
        // A square viewport is the degenerate case: transpose and
        // coercion agree there, so the defect could never show on one.
        assertEquals(
            1000f to 1000f,
            coercedPreferredSize(1000f, 1000f, 1000f, 1000f)
        )
    }

    @Test
    fun `rotation round trip returns the original vector`() {
        for (rotation in rotations) {
            val (x, y) = rotateVector(rotation, 13f, -29f)
            val (bx, by) = rotateVector(-rotation, x, y)
            assertEquals(13f, bx, 0.0001f)
            assertEquals(-29f, by, 0.0001f)
        }
    }
}
