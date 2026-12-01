package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Notes 1/2/3 — the pure pinch core behind BOTH text routes
 * (TextPinch.kt): the anchored-offset fixed-point property, the guarded
 * accumulation reducer (transition events, deadband, clamps), the pan
 * clamp, and the settle contract (exactly-once commit, idempotence,
 * cancel-resets-without-committing — the stale-factor leak regression).
 */
class TextPinchTest {

    private val size = IntSize(1000, 2000)
    private val centre = Offset(500f, 1000f)

    private fun event(
        pressed: Int = 2,
        prev: Int = 2,
        zoom: Float = 1f,
        pan: Offset = Offset.Zero,
        centroid: Offset = centre
    ) = PinchEvent(
        pressedCount = pressed,
        prevPressedCount = prev,
        zoom = zoom,
        pan = pan,
        centroid = centroid
    )

    // ---- anchoredPanOffset: the fixed-point property (diagnosis §10.1) ----

    /** The graphicsLayer transform model: scale about the centre, then translate. */
    private fun screenOf(content: Offset, scale: Float, offset: Offset): Offset =
        centre + (content - centre) * scale + offset

    private fun contentAt(screen: Offset, scale: Float, offset: Offset): Offset =
        centre + (screen - centre - offset) / scale

    @Test
    fun `anchored offset keeps the content point under the centroid fixed`() {
        // For every combination: the content point under the centroid
        // before the event must land on centroid + panChange after it.
        // This is the property the old centre-scaling handler violated by
        // exactly the missing (centroid - centre) x (zoom - 1) term.
        // PLANTED-FAILURE CHECK: flipping the correction term's sign in
        // anchoredPanOffset turns this test red (verified when written:
        // the flipped formula misses by up to ~1300 px on this grid,
        // the correct one by < 0.01 px).
        for (scale in listOf(1f, 1.5f, 2.7f)) {
            for (zoom in listOf(0.8f, 1f, 1.03f, 1.6f)) {
                for (centroid in listOf(
                    Offset(0f, 0f), Offset(250f, 900f), centre,
                    Offset(900f, 1700f), Offset(1000f, 2000f)
                )) {
                    for (old in listOf(
                        Offset.Zero, Offset(-120f, 80f), Offset(200f, -300f)
                    )) {
                        val pan = Offset(12f, -7f)
                        val content = contentAt(centroid, scale, old)
                        val newOffset = anchoredPanOffset(old, centroid, centre, zoom, pan)
                        val after = screenOf(content, scale * zoom, newOffset)
                        assertEquals(
                            "x at scale=$scale zoom=$zoom centroid=$centroid old=$old",
                            centroid.x + pan.x, after.x, 0.01f
                        )
                        assertEquals(
                            "y at scale=$scale zoom=$zoom centroid=$centroid old=$old",
                            centroid.y + pan.y, after.y, 0.01f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `anchored offset degenerates correctly at centre and at zoom one`() {
        val old = Offset(40f, -25f)
        val pan = Offset(9f, 4f)
        // Pure pan (zoom 1) passes through untouched at any centroid.
        assertEquals(
            old + pan,
            anchoredPanOffset(old, Offset(10f, 1900f), centre, 1f, pan)
        )
        // At the centre the centroid term vanishes; only the existing
        // offset's own rescaling remains.
        assertEquals(
            old + pan + old * (1.5f - 1f),
            anchoredPanOffset(old, centre, centre, 1.5f, pan)
        )
    }

    // ---- clampLayerOffset (diagnosis §7.4) ----

    @Test
    fun `pan clamp is zero at factor one and below`() {
        assertEquals(Offset.Zero, clampLayerOffset(Offset(300f, -500f), 1f, size))
        assertEquals(Offset.Zero, clampLayerOffset(Offset(-9999f, 9999f), 0.8f, size))
    }

    @Test
    fun `pan clamp bound is size times factor minus one over two`() {
        // Factor 2 on a 1000x2000 layer: at most (500, 1000) per axis.
        assertEquals(
            Offset(500f, -1000f),
            clampLayerOffset(Offset(900f, -4000f), 2f, size)
        )
        // Inside the bound the offset passes through; the bound is symmetric.
        assertEquals(
            Offset(-120f, 80f),
            clampLayerOffset(Offset(-120f, 80f), 2f, size)
        )
        assertEquals(
            Offset(-500f, 1000f),
            clampLayerOffset(Offset(-900f, 4000f), 2f, size)
        )
    }

    // ---- accumulateTextPinch: the guards (diagnosis §7.2) ----

    @Test
    fun `transition events contribute neither zoom nor pan`() {
        val state = TextPinchState(factor = 1.4f, pan = Offset(20f, 10f))
        // Second finger landing (1 -> 2) with a wild span/pan artefact.
        assertEquals(
            state,
            accumulateTextPinch(
                state,
                event(pressed = 2, prev = 1, zoom = 3f, pan = Offset(400f, 400f)),
                settledScale = 1f,
                size = size
            )
        )
        // Finger leaving (2 -> 1): the centroid-teleport event.
        assertEquals(
            state,
            accumulateTextPinch(
                state,
                event(pressed = 1, prev = 2, zoom = 0.4f, pan = Offset(-400f, 0f)),
                settledScale = 1f,
                size = size
            )
        )
        // The gesture's first event (0 -> 2) is a transition too.
        assertEquals(
            TextPinchState(),
            accumulateTextPinch(
                TextPinchState(),
                event(pressed = 2, prev = 0, zoom = 2f),
                settledScale = 1f,
                size = size
            )
        )
    }

    @Test
    fun `single pointer events are never pinch events`() {
        val state = TextPinchState(factor = 1.2f)
        assertEquals(
            state,
            accumulateTextPinch(
                state,
                event(pressed = 1, prev = 1, zoom = 2f, pan = Offset(50f, 50f)),
                settledScale = 1f,
                size = size
            )
        )
    }

    @Test
    fun `sub-deadband zoom is ignored but its pan still counts`() {
        val state = TextPinchState(factor = 1.5f, pan = Offset.Zero)
        // ln(1.002) ~ 0.002 < PINCH_ZOOM_DEADBAND_LOG: no zoom change.
        assertEquals(
            state,
            accumulateTextPinch(state, event(zoom = 1.002f), 1f, size)
        )
        // The same sub-deadband event carrying a pan: pan accumulates,
        // anchored at zoom 1 (passes through), factor untouched.
        val panned = accumulateTextPinch(
            state, event(zoom = 1.002f, pan = Offset(30f, -20f)), 1f, size
        )
        assertEquals(1.5f, panned.factor, 0f)
        assertEquals(Offset(30f, -20f), panned.pan)
    }

    @Test
    fun `a steady pinch accumulates to the product of its deltas`() {
        // 60 events of x1.01 — no runaway, no loss: the product, within
        // float tolerance, is what the fingers asked for.
        var state = TextPinchState()
        repeat(60) {
            state = accumulateTextPinch(state, event(zoom = 1.01f), 1f, size)
        }
        var expected = 1f
        repeat(60) { expected *= 1.01f }
        assertEquals(expected, state.factor, 0.01f)
        assertEquals(Offset.Zero, state.pan)
    }

    @Test
    fun `accumulation honours the settled clamp at both ends`() {
        // Settled scale 2: the transient factor may reach at most 3/2.
        var state = TextPinchState()
        repeat(10) {
            state = accumulateTextPinch(state, event(zoom = 1.5f), settledScale = 2f, size = size)
        }
        assertEquals(TEXT_PREVIEW_SCALE_MAX / 2f, state.factor, 0f)
        // Settled scale 1: zooming out stops at the 0.7 floor.
        state = TextPinchState()
        repeat(10) {
            state = accumulateTextPinch(state, event(zoom = 0.5f), settledScale = 1f, size = size)
        }
        assertEquals(TEXT_PREVIEW_SCALE_MIN, state.factor, 0f)
    }

    @Test
    fun `accumulated pan is clamped to the layer overflow`() {
        // Zoom to factor 2, then drag far past the edge: the pan stops at
        // (500, 1000) — the page can no longer be dragged off-screen.
        var state = accumulateTextPinch(TextPinchState(), event(zoom = 2f), 1f, size)
        assertEquals(2f, state.factor, 0f)
        state = accumulateTextPinch(
            state, event(zoom = 1f, pan = Offset(10000f, -10000f)), 1f, size
        )
        assertEquals(Offset(500f, -1000f), state.pan)
        // Zooming back out to factor <= 1 forces the pan to zero: no
        // off-in-the-margins page at small scales (the blank-page case).
        state = accumulateTextPinch(state, event(zoom = 0.4f), 1f, size)
        assertTrue(state.factor <= 1f)
        assertEquals(Offset.Zero, state.pan)
    }

    // ---- settleTextPinch (diagnosis §7.1) ----

    @Test
    fun `settle commits the accumulated factor once through the shared clamp`() {
        val settle = settleTextPinch(
            settledScale = 1.2f,
            state = TextPinchState(factor = 1.5f, pan = Offset(10f, 10f)),
            cancelled = false
        )
        assertEquals(1.8f, settle.scale, 0.001f)
        assertEquals(TextPinchState(), settle.state)
        // And it clamps exactly like settledTextScale.
        assertEquals(
            TEXT_PREVIEW_SCALE_MAX,
            settleTextPinch(2f, TextPinchState(factor = 4f), cancelled = false).scale,
            0f
        )
    }

    @Test
    fun `settle is idempotent - settling the reset state changes nothing`() {
        // The regression test for the stale-factor leak: applying the
        // settle a second time (with the reset state) must be the
        // identity, never a second multiplication by the old factor.
        val first = settleTextPinch(1.2f, TextPinchState(factor = 1.5f), cancelled = false)
        val second = settleTextPinch(first.scale, first.state, cancelled = false)
        assertEquals(first.scale, second.scale, 0f)
        assertEquals(TextPinchState(), second.state)
    }

    @Test
    fun `a cancelled gesture resets without committing and leaks nothing`() {
        val partial = TextPinchState(factor = 1.6f, pan = Offset(30f, 0f))
        val settle = settleTextPinch(settledScale = 1.1f, state = partial, cancelled = true)
        // No commit: the scale is exactly the pre-gesture scale.
        assertEquals(1.1f, settle.scale, 0f)
        assertEquals(TextPinchState(), settle.state)
        // The NEXT gesture starts from the reset state: one x1.25 event
        // gives factor 1.25, not 1.6 x 1.25 (the leaked-factor jump).
        val next = accumulateTextPinch(settle.state, event(zoom = 1.25f), settle.scale, size)
        assertEquals(1.25f, next.factor, 0f)
    }
}
