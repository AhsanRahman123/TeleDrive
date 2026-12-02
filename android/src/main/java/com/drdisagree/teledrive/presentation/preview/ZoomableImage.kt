package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Rotate90DegreesCcw
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_image_undecodable
import com.drdisagree.teledrive.resources.preview_mirror_horizontally
import com.drdisagree.teledrive.resources.preview_mirror_vertically
import com.drdisagree.teledrive.resources.preview_rotate_clockwise
import com.drdisagree.teledrive.resources.preview_rotate_counter_clockwise
import com.drdisagree.teledrive.resources.preview_zoom_in
import com.drdisagree.teledrive.resources.preview_zoom_out
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Tiles are decoded at the current zoom, so a photo stays sharp without holding the whole image in
 * memory. Telephoto owns pinch and double-tap gestures; the buttons drive the same zoom state.
 *
 * Rotate / flip (vc183 N3, ported from PC 1.6.24): view-only transforms held
 * per image (reset when the model changes, like the PC viewer's per-file
 * state). The file itself is never modified: in the in-zip viewer the
 * transforms are for viewing only and the ZIP stays untouched. Pinch zoom
 * is NOT re-added — telephoto's configuration is unchanged.
 *
 * vc191 Note 11: the rotation now lives in the coordinate layer AROUND
 * the engine, not as a layer over its output. At a quarter turn the
 * engine is laid out in the transposed viewport (see
 * [engineViewportSize]) and that box carries the graphicsLayer rotation
 * and mirror flags, so the engine's fit, pan bounds and focal math are
 * computed in the rotated frame itself. Before, the engine planned for
 * the unrotated footprint inside the full viewport and a fit-scale
 * graphicsLayer rotated its output — in a non-square viewport the pan
 * travel and focal geometry of the two frames disagreed by (H - W) and
 * a rotated image fought the finger. The displayed fit at quarter
 * turns is unchanged: the engine's native fit in the transposed
 * viewport is min(W / imageH, H / imageW), exactly what the old
 * fit-scale compensation produced. At 0/180 degrees the layout, layer
 * values and engine configuration are exactly as before.
 *
 * vc189 Note 10 (the single amendment to this frozen viewer): the zoom
 * in/out buttons also zoom continuously while pressed-and-held, for
 * one-hand use; taps and everything else are behaviour-identical.
 * vc191 Note 3: the hold now follows the PC viewer's scroll zoom —
 * linear in zoomFraction at 0.5 of the full range per second, applied
 * as SnapSpec zoomTo targets (see ZoomHold.kt for the PC numbers).
 */
@Composable
fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    controlsVisible: Boolean = true,
    onTap: () -> Unit = {}
) {
    var undecodable by remember(model) { mutableStateOf(false) }
    if (undecodable) {
        EmptyState(
            icon = Icons.Filled.BrokenImage,
            title = stringResource(Res.string.preview_image_undecodable),
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val zoomableState = rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = MAX_ZOOM))
    val zoomScope = rememberCoroutineScope()
    val context = LocalContext.current
    var rotationDegrees by remember(model) { mutableIntStateOf(0) }
    var mirrorHorizontally by remember(model) { mutableStateOf(false) }
    var mirrorVertically by remember(model) { mutableStateOf(false) }
    val request = remember(model) {
        ImageRequest.Builder(context)
            .data(model)
            .listener(
                onError = { _, _ -> undecodable = true }
            )
            .build()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // vc191 Note 11: the engine's layout box is the rotated frame.
        // At a quarter turn it is sized as the transposed viewport and
        // the graphicsLayer rotation on THIS box turns it back into
        // exactly the screen viewport, so Telephoto's fit, pan bounds
        // and centroid math are all computed where the finger is. At
        // 0/180 the box is the viewport itself, sized and layered
        // exactly as the pre-vc191 viewer layered the image directly.
        val (engineWidth, engineHeight) = engineViewportSize(
            rotationDegrees = rotationDegrees,
            viewportWidth = maxWidth.value,
            viewportHeight = maxHeight.value
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(engineWidth.dp, engineHeight.dp)
                .graphicsLayer {
                    rotationZ = rotationDegrees.toFloat()
                    scaleX = if (mirrorHorizontally) -1f else 1f
                    scaleY = if (mirrorVertically) -1f else 1f
                }
        ) {
            ZoomableAsyncImage(
                model = request,
                contentDescription = contentDescription,
                state = rememberZoomableImageState(zoomableState),
                onClick = { onTap() },
                onDoubleClick = { state, centroid ->
                    zoomScope.launch {
                        if ((state.zoomFraction ?: 0f) > 0f) {
                            state.resetZoom()
                        } else {
                            state.zoomBy(zoomFactor = 2f, centroid = centroid)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        if (controlsVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // vc189 Note 10: the two zoom buttons additionally
                // zoom continuously while held (see ZoomHoldButton);
                // a tap still applies exactly the old 1.2x step.
                ZoomHoldButton(
                    direction = 1,
                    icon = Icons.Filled.ZoomIn,
                    label = stringResource(Res.string.preview_zoom_in),
                    zoomableState = zoomableState,
                    scope = zoomScope
                )
                ZoomHoldButton(
                    direction = -1,
                    icon = Icons.Filled.ZoomOut,
                    label = stringResource(Res.string.preview_zoom_out),
                    zoomableState = zoomableState,
                    scope = zoomScope
                )
                IconButton(onClick = { rotationDegrees = (rotationDegrees + 270) % 360 }) {
                    Icon(
                        imageVector = Icons.Filled.Rotate90DegreesCcw,
                        contentDescription = stringResource(Res.string.preview_rotate_counter_clockwise)
                    )
                }
                IconButton(onClick = { rotationDegrees = (rotationDegrees + 90) % 360 }) {
                    Icon(
                        imageVector = Icons.Filled.Rotate90DegreesCw,
                        contentDescription = stringResource(Res.string.preview_rotate_clockwise)
                    )
                }
                IconButton(onClick = { mirrorHorizontally = !mirrorHorizontally }) {
                    Icon(
                        imageVector = Icons.Filled.Flip,
                        contentDescription = stringResource(Res.string.preview_mirror_horizontally),
                        tint = if (mirrorHorizontally) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
                IconButton(onClick = { mirrorVertically = !mirrorVertically }) {
                    Icon(
                        imageVector = Icons.Filled.FlipCameraAndroid,
                        contentDescription = stringResource(Res.string.preview_mirror_vertically),
                        tint = if (mirrorVertically) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}

/**
 * vc189 Note 10 — a zoom button that keeps the old tap behaviour and
 * adds press-and-hold continuous zoom (the single amendment to this
 * otherwise frozen viewer; the pinch engine is not touched — the hold
 * loop only drives the same [ZoomableState] the tap path uses).
 *
 * A press released before [HOLD_ZOOM_START_DELAY_MS] is a tap and
 * applies exactly one [HOLD_ZOOM_TAP_FACTOR] step, as the old
 * IconButton onClick did. A press still down after that delay becomes
 * a hold: vc191 Note 3 — one tick per [HOLD_ZOOM_TICK_MS] advances
 * zoomFraction toward [holdZoomTargetFraction] and applies it as an
 * absolute zoomTo with SnapSpec(), the PC viewer's own scroll-zoom
 * mechanism (linear in fraction space, steps land instantly), until
 * the finger lifts or [holdZoomAtBound] reports the pinch engine's
 * min/max scale; reaching fraction 0 resets to the exact fit state,
 * as the PC slider does. The visuals match the IconButtons it
 * replaces (40 dp circle hit area, 24 dp icon, same row, same order).
 */
@Composable
private fun ZoomHoldButton(
    direction: Int,
    icon: ImageVector,
    label: String,
    zoomableState: ZoomableState,
    scope: CoroutineScope
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .pointerInput(direction) {
                awaitEachGesture {
                    awaitFirstDown()
                    var held = false
                    val holdJob = scope.launch {
                        delay(HOLD_ZOOM_START_DELAY_MS)
                        held = true
                        while (isActive) {
                            if (holdZoomAtBound(zoomableState.zoomFraction, direction)) break
                            val currentFraction = zoomableState.zoomFraction
                                ?: if (direction > 0) 0f else 1f
                            val targetFraction = holdZoomTargetFraction(
                                currentFraction = currentFraction,
                                direction = direction
                            )
                            if (targetFraction <= 0f) {
                                zoomableState.resetZoom(animationSpec = SnapSpec())
                                break
                            }
                            zoomableState.zoomTo(
                                zoomFactor = holdZoomScaleForFraction(
                                    zoomFraction = targetFraction,
                                    maxZoomFactor = MAX_ZOOM
                                ),
                                animationSpec = SnapSpec()
                            )
                            if (targetFraction == currentFraction) break
                            delay(HOLD_ZOOM_TICK_MS)
                        }
                    }
                    val up = waitForUpOrCancellation()
                    holdJob.cancel()
                    if (up != null && !held) {
                        scope.launch {
                            zoomableState.zoomBy(
                                zoomFactor = if (direction > 0) {
                                    HOLD_ZOOM_TAP_FACTOR
                                } else {
                                    1f / HOLD_ZOOM_TAP_FACTOR
                                }
                            )
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null)
    }
}

private const val MAX_ZOOM = 6f
