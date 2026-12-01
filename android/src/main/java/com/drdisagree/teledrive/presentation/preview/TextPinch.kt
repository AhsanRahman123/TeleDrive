package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ln

/**
 * vc188 Notes 1/2/3/5 — the shared text pinch: one pure pinch-state reducer
 * plus a Compose holder, used by BOTH text routes (the Files viewer's
 * PreviewPage and the in-zip overlay's Text branch) so the two surfaces
 * behave identically and settle into the same persisted textPreviewScale.
 *
 * Diagnosis (D1-zoom-diagnosis §1–§5, §7.1–§7.5) — the defects this replaces:
 *  - the settle was three separate snapshot writes (commit, factor reset,
 *    pan reset), so an intermediate frame could show the new font size with
 *    the old pinch factor still applied — the mid-zoom "ghost layer";
 *  - raw calculateZoom() output was multiplied in with no slop/deadband,
 *    and the event on which a finger landed or left (pressed-count
 *    transition) fed a placement artefact into the accumulation — the
 *    70% → 199% → 200% → 126% jumps;
 *  - the reset sat after the gesture loop, not in a finally, so a cancelled
 *    gesture leaked its stale factor into the next pinch;
 *  - the pinch centroid was never read, so the layer scaled about its
 *    centre and the content drifted away from the fingers;
 *  - the accumulated pan was unclamped, so a two-finger drag could
 *    translate the whole page off-screen — the blank white page.
 *
 * Invariants kept from vc186 A7: during the gesture ONLY the transient
 * graphicsLayer transform changes (no per-event textScale writes, no
 * re-layout per frame); on release the accumulated factor is committed
 * exactly once through [settledTextScale] (clamp 0.7–3.0); the handler
 * consumes a change only while ≥2 pointers are pressed, so one-finger
 * drags still belong to verticalScroll / the pager.
 */

/**
 * One pointer event, reduced to the values the pinch math spends. A pure
 * value so the reducer is unit-testable without a pointer pipeline.
 * [prevPressedCount] is the pressed-pointer count of the previous event in
 * the same gesture; when it differs from [pressedCount] the event is a
 * finger landing/leaving transition and contributes nothing.
 */
data class PinchEvent(
    val pressedCount: Int,
    val prevPressedCount: Int,
    val zoom: Float,
    val pan: Offset,
    val centroid: Offset
)

/** The transient transform of one in-flight text pinch. */
data class TextPinchState(
    val factor: Float = 1f,
    val pan: Offset = Offset.Zero
)

/**
 * Per-event zoom deadband, in log space: an event whose zoom ratio is
 * within ~0.3% of 1.0 contributes no zoom (its pan still counts). Span
 * jitter at high polling rates is mostly sub-deadband and zero-mean;
 * multiplying it in permanently was the "scale races" mechanism. A real
 * pinch produces per-event deltas well above this within an event or two.
 */
const val PINCH_ZOOM_DEADBAND_LOG: Float = 0.003f

/**
 * The layer offset after one zoom event that keeps the content point under
 * [centroid] fixed on screen (it lands on centroid + [panChange]).
 *
 * The layer transform is `screen = centre + (content − centre) × scale +
 * offset` (graphicsLayer scales about the layer centre, then translates).
 * Solving that fixed-point condition for the new offset gives
 * `old + pan + (centroid − centre) × (1 − zoom) + old × (zoom − 1)` — the
 * same anchor equation the PDF double-tap handler already uses
 * (PdfPreview: `(centre − tap) × (target − 1)` is this formula at
 * old = Zero, scale 1 → target). Pinned by the fixed-point property test
 * in TextPinchTest: flipping the correction's sign turns that test red.
 */
fun anchoredPanOffset(
    oldOffset: Offset,
    centroid: Offset,
    centre: Offset,
    zoomChange: Float,
    panChange: Offset
): Offset =
    oldOffset + panChange +
        (centroid - centre) * (1f - zoomChange) +
        oldOffset * (zoomChange - 1f)

/**
 * Clamp a transient layer pan to the layer's real overflow at [factor]:
 * the same form as the PDF route's clampPdfOffset — bound =
 * `size × (factor − 1) / 2` per axis. At factor ≤ 1 there is no overflow,
 * so the pan is locked to zero: zooming out can never drag the page off
 * into the margins (the blank-page mechanism).
 */
fun clampLayerOffset(offset: Offset, factor: Float, size: IntSize): Offset {
    if (factor <= 1f) return Offset.Zero
    val maxX = size.width * (factor - 1f) / 2f
    val maxY = size.height * (factor - 1f) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

/**
 * Accumulate one event into the pinch state. Pure: the screens feed it the
 * exact events their pointer handlers collect.
 *
 * Guards (diagnosis §7.2):
 *  - fewer than 2 pressed pointers: not a pinch event — state unchanged
 *    (the handler also never consumes such an event);
 *  - pressed-count transition (a finger just landed or left): the event's
 *    span/centroid are placement artefacts — state unchanged;
 *  - sub-deadband zoom: treated as no zoom for this event (pan still
 *    accumulates, anchored at zoom 1, i.e. passes through untouched).
 *
 * The accumulated factor keeps the shipped clamp
 * (TEXT_PREVIEW_SCALE_MIN..MAX relative to the settled [settledScale]),
 * and the anchor term uses the zoom ratio actually applied after that
 * clamp, so a pinch pushing against the clamp does not drift either.
 */
fun accumulateTextPinch(
    state: TextPinchState,
    event: PinchEvent,
    settledScale: Float,
    size: IntSize
): TextPinchState {
    if (event.pressedCount < 2) return state
    if (event.pressedCount != event.prevPressedCount) return state
    val zoom = if (event.zoom <= 0f || abs(ln(event.zoom)) < PINCH_ZOOM_DEADBAND_LOG) {
        1f
    } else {
        event.zoom
    }
    if (zoom == 1f && event.pan == Offset.Zero) return state
    val newFactor = (state.factor * zoom).coerceIn(
        TEXT_PREVIEW_SCALE_MIN / settledScale,
        TEXT_PREVIEW_SCALE_MAX / settledScale
    )
    val appliedZoom = if (state.factor != 0f) newFactor / state.factor else 1f
    val centre = Offset(size.width / 2f, size.height / 2f)
    val newPan = clampLayerOffset(
        anchoredPanOffset(state.pan, event.centroid, centre, appliedZoom, event.pan),
        newFactor,
        size
    )
    return if (newFactor == state.factor && newPan == state.pan) {
        state
    } else {
        TextPinchState(factor = newFactor, pan = newPan)
    }
}

/** The outcome of ending a pinch: the scale to commit and the reset state. */
data class TextPinchSettle(val scale: Float, val state: TextPinchState)

/**
 * End-of-gesture settle (diagnosis §7.1). Not cancelled: commit the
 * accumulated factor exactly once through [settledTextScale] and reset.
 * Cancelled (pager arbitration stole the gesture, page left composition):
 * reset WITHOUT committing — a stolen gesture was not a finished pinch,
 * and committing its partial factor (or worse, leaking it into the next
 * gesture) produced scales the user's fingers never asked for.
 *
 * Idempotent by construction: settling the returned reset state again is
 * the identity, because its factor is 1.
 */
fun settleTextPinch(
    settledScale: Float,
    state: TextPinchState,
    cancelled: Boolean
): TextPinchSettle =
    if (cancelled) {
        TextPinchSettle(scale = settledScale, state = TextPinchState())
    } else {
        TextPinchSettle(
            scale = settledTextScale(settledScale, state.factor),
            state = TextPinchState()
        )
    }

/** The two modifiers a text surface applies, in order: input, then transform. */
class TextPinchModifiers(val input: Modifier, val transform: Modifier)

/**
 * The shared pinch holder both text routes use. [currentScale] reads the
 * surface's settled scale; [onSettle] commits the settled scale back to it
 * (the Files route's textScale, the overlay's overlayTextScale — both are
 * the one persisted preference, so buttons and pinch never disagree).
 *
 * The settle is atomic: the commit and the transient-state reset are
 * written inside one mutable snapshot, so no frame can show the new font
 * size with the old pinch factor still applied (the ghost layer). The
 * settle/reset runs in a finally, so a cancelled gesture can never leak a
 * stale factor into the next pinch.
 */
@Composable
fun rememberTextPinchModifiers(
    key: Any,
    currentScale: () -> Float,
    onSettle: (Float) -> Unit
): TextPinchModifiers {
    var pinch by remember(key) { mutableStateOf(TextPinchState()) }
    val input = Modifier.pointerInput(key) {
        awaitEachGesture {
            var prevPressedCount = 0
            var cancelled = false
            try {
                do {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount >= 2) {
                        val rawCentroid = event.calculateCentroid(useTouchSlop = false)
                        val centroid = if (rawCentroid.isSpecified) {
                            rawCentroid
                        } else {
                            Offset(size.width / 2f, size.height / 2f)
                        }
                        val next = accumulateTextPinch(
                            state = pinch,
                            event = PinchEvent(
                                pressedCount = pressedCount,
                                prevPressedCount = prevPressedCount,
                                zoom = event.calculateZoom(),
                                pan = event.calculatePan(),
                                centroid = centroid
                            ),
                            settledScale = currentScale(),
                            size = size
                        )
                        if (next != pinch) {
                            pinch = next
                            event.changes.forEach { it.consume() }
                        }
                    }
                    prevPressedCount = pressedCount
                } while (event.changes.any { it.pressed })
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } finally {
                val settle = settleTextPinch(currentScale(), pinch, cancelled)
                Snapshot.withMutableSnapshot {
                    if (!cancelled && settle.scale != currentScale()) {
                        onSettle(settle.scale)
                    }
                    pinch = settle.state
                }
            }
        }
    }
    val transform = Modifier.graphicsLayer {
        scaleX = pinch.factor
        scaleY = pinch.factor
        translationX = pinch.pan.x
        translationY = pinch.pan.y
    }
    return TextPinchModifiers(input = input, transform = transform)
}
