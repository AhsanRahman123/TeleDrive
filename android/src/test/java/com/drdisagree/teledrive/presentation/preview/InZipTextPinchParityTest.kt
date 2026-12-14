package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc188 Note 5 — in-zip / normal-route text pinch parity, in the style of
 * InZipPagerSealedTest: parity is structural in production code, and this
 * test pins it at the production entry points both surfaces call.
 *
 * Both routes drive the ONE shared pinch core — PreviewPage and the
 * overlay's Text branch both obtain their modifiers from
 * rememberTextPinchModifiers (TextPinch.kt), which accumulates through
 * [accumulateTextPinch] and settles through [settleTextPinch] into the
 * surface's scale state (textScale / overlayTextScale — the same persisted
 * preference the buttons step). There is no second pinch implementation
 * for the routes to diverge through; this test drives that shared core
 * twice, once per surface, and pins that the same gesture produces the
 * same settled scale on both, through the same settle function the
 * buttons' clamp uses.
 *
 * vc237 scope note: this font-settle pinch now serves only the
 * LARGE-text renderer on both routes (plus the local route's large
 * branch). Small documents zoom on the DocZoom transform instead —
 * DocZoomTest pins that core, and both routes share the one
 * DocZoomSurface there too.
 */
class InZipTextPinchParityTest {

    private val size = IntSize(1000, 2000)
    private val centre = Offset(500f, 1000f)

    /** One surface's pinch session, driven exactly as the shared holder drives it. */
    private class Surface(var scale: Float, val layerSize: IntSize) {
        var pinch: TextPinchState = TextPinchState()

        fun gesture(events: List<PinchEvent>, cancelled: Boolean = false) {
            for (event in events) {
                pinch = accumulateTextPinch(pinch, event, scale, layerSize)
            }
            val settle = settleTextPinch(scale, pinch, cancelled)
            scale = settle.scale
            pinch = settle.state
        }
    }

    private fun pinchEvents(vararg zooms: Float): List<PinchEvent> =
        zooms.map {
            PinchEvent(
                pressedCount = 2,
                prevPressedCount = 2,
                zoom = it,
                pan = Offset.Zero,
                centroid = centre
            )
        }

    @Test
    fun `the same pinch settles to the same scale on both routes`() {
        val normalRoute = Surface(scale = 1f, layerSize = size)
        val inZipRoute = Surface(scale = 1f, layerSize = size)
        val gesture = pinchEvents(1.2f, 1.2f, 1.2f, 1.2f, 1.2f)
        normalRoute.gesture(gesture)
        inZipRoute.gesture(gesture)
        assertEquals(normalRoute.scale, inZipRoute.scale, 0f)
        // And it is the shared settle of the accumulated product — the
        // same value the buttons' clamp would persist.
        var product = 1f
        repeat(5) { product *= 1.2f }
        assertEquals(settledTextScale(1f, product), normalRoute.scale, 0.001f)
    }

    @Test
    fun `both routes settle through the shared clamp from any start scale`() {
        // Gesture chosen to stay inside the per-event accumulated clamp
        // for every start scale, so the settle is the plain product.
        for (start in listOf(0.8f, 1f, 1.7f, 2.9f)) {
            val normalRoute = Surface(scale = start, layerSize = size)
            val inZipRoute = Surface(scale = start, layerSize = size)
            val gesture = pinchEvents(0.95f, 0.95f, 1.02f)
            normalRoute.gesture(gesture)
            inZipRoute.gesture(gesture)
            assertEquals("start=$start", normalRoute.scale, inZipRoute.scale, 0f)
            assertEquals(
                "start=$start",
                settledTextScale(start, 0.95f * 0.95f * 1.02f),
                normalRoute.scale,
                0.001f
            )
        }
    }

    @Test
    fun `both routes apply the shipped per-event ceiling identically`() {
        // The accumulated factor is clamped DURING the gesture to
        // MIN..MAX relative to the settled scale (the vc186 clamp, kept):
        // from 2.9 a x1.3 event already hits the 3/2.9 ceiling, so the
        // following x1.3 is spent against the ceiling and the final x0.8
        // settles at 2.9 x (3/2.9) x 0.8 = 2.4 — NOT the naive product
        // clamped at the end (3.0). Both routes must agree on this too.
        val normalRoute = Surface(scale = 2.9f, layerSize = size)
        val inZipRoute = Surface(scale = 2.9f, layerSize = size)
        val gesture = pinchEvents(1.3f, 1.3f, 0.8f)
        normalRoute.gesture(gesture)
        inZipRoute.gesture(gesture)
        assertEquals(normalRoute.scale, inZipRoute.scale, 0f)
        assertEquals(2.4f, normalRoute.scale, 0.001f)
    }

    @Test
    fun `a cancelled pinch leaves both routes at their pre-gesture scale`() {
        val normalRoute = Surface(scale = 1.4f, layerSize = size)
        val inZipRoute = Surface(scale = 1.4f, layerSize = size)
        val gesture = pinchEvents(1.5f, 1.5f)
        normalRoute.gesture(gesture, cancelled = true)
        inZipRoute.gesture(gesture, cancelled = true)
        assertEquals(1.4f, normalRoute.scale, 0f)
        assertEquals(1.4f, inZipRoute.scale, 0f)
        // Neither route carries a stale factor into its next gesture.
        val next = pinchEvents(1.25f)
        normalRoute.gesture(next)
        inZipRoute.gesture(next)
        assertEquals(normalRoute.scale, inZipRoute.scale, 0f)
        assertEquals(settledTextScale(1.4f, 1.25f), normalRoute.scale, 0.001f)
    }
}
