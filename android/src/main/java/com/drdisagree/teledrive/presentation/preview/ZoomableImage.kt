package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Download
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.drdisagree.teledrive.resources.common_download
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * vc202 Note 14 (supersedes the vc191/vc200 coordinate layer): the edit
 * is no longer applied around the engine at all. vc191 laid the engine
 * out in a transposed box under a rotating graphicsLayer and vc200
 * fixed that box's sizing, but on device pan-while-zoomed stayed
 * broken in EVERY transformed mode — quarter turns, 180, and both
 * mirrors (Pranto's verdicts 23:17 and note 14) — because the engine
 * always planned its fit, pan bounds and focal math for one image
 * while a layer showed it another. Following Pranto's prescribed
 * principle — the edited image IS the normal image — the edit is now
 * baked into the content the engine sees (EditedImageBaker.kt: an
 * EXIF orientation on a cache copy of the file, which Telephoto's
 * EXIF-aware tile decoder renders as the image's own orientation;
 * pixels themselves for models without a file). The graphicsLayer,
 * the transposed box and the engine's transform state are all gone:
 * the engine only ever sees an ordinary image, so pinch, pan,
 * double-tap and hold-zoom run the unedited code path in every mode.
 * Returning the edit to identity swaps the original model back.
 *
 * vc189 Note 10 (the single amendment to this frozen viewer): the zoom
 * in/out buttons also zoom continuously while pressed-and-held, for
 * one-hand use; taps and everything else are behaviour-identical.
 * vc191 Note 3: the hold follows the PC viewer's scroll zoom.
 * vc200 Item 6: the hold loop travels in user-zoom space through
 * zoomBy ratios (see ZoomHold.kt).
 * vc202 Note 13: the hold's RATE is now a fixed multiplicative
 * 2x per second in user-zoom space — the same screen speed for every
 * picture (see ZoomHold.kt for why the fraction-linear rate raced on
 * landscape wallpapers and crawled on portrait pictures).
 */
@Composable
fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    controlsVisible: Boolean = true,
    onTap: () -> Unit = {},
    // vc225 ITEM 2: the viewer's Download action, moved out of the
    // pager top bar into this bottom control bar (it rides the same
    // controlsVisible state, so tap-to-hide hides it with the rest
    // of the set). Null where the host has no download action (the
    // local-file route) — no button is invented there.
    onDownload: (() -> Unit)? = null,
    downloadEnabled: Boolean = true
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

    // vc202 Note 14: the model the engine actually shows. An identity
    // edit shows the original model — the exact pre-vc202 path. Any
    // edit shows the baked model once the bake lands; until then (and
    // if a bake ever fails) the previous model stays on screen, so
    // the viewer never blanks or breaks over a transform.
    var displayModel by remember(model) { mutableStateOf<Any>(model) }
    LaunchedEffect(model, rotationDegrees, mirrorHorizontally, mirrorVertically) {
        // Snapshot the edit this run is for: a bake that lands after
        // the user has already changed the edit again must not swap
        // its (now stale) result in — the relaunched run handles the
        // current edit.
        val editRotation = rotationDegrees
        val editMirrorH = mirrorHorizontally
        val editMirrorV = mirrorVertically
        if (isIdentityEdit(editRotation, editMirrorH, editMirrorV)) {
            if (displayModel != model) {
                displayModel = model
                zoomableState.resetZoom()
            }
        } else {
            val baked = withContext(Dispatchers.IO) {
                bakeEditedImageModel(
                    context = context,
                    model = model,
                    editRotationDegrees = editRotation,
                    mirrorHorizontally = editMirrorH,
                    mirrorVertically = editMirrorV
                )
            }
            if (rotationDegrees != editRotation ||
                mirrorHorizontally != editMirrorH ||
                mirrorVertically != editMirrorV
            ) {
                return@LaunchedEffect
            }
            if (baked != null && baked != displayModel) {
                displayModel = baked
                // The baked image is a new normal image: it starts
                // at fit, with the engine's transform state reset,
                // exactly as if it had been opened directly.
                zoomableState.resetZoom()
            }
        }
    }

    val request = remember(displayModel) {
        ImageRequest.Builder(context)
            .data(displayModel)
            .listener(
                onError = { _, _ -> undecodable = true }
            )
            .build()
    }

    Box(modifier = modifier.fillMaxSize()) {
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
                // vc225 ITEM 2: Download, last in the bottom set —
                // the same action the pager header used to carry
                // (the host's onDownload, unchanged path).
                if (onDownload != null) {
                    IconButton(onClick = onDownload, enabled = downloadEnabled) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = stringResource(Res.string.common_download)
                        )
                    }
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
 * a hold: vc191 Note 3 modelled the travel on the PC viewer's scroll
 * zoom (linear in zoomFraction, SnapSpec steps); vc200 Item 6 moved
 * the travel into user-zoom space through zoomBy() ratios (see
 * ZoomHold.kt for the asymmetry the base-zoom = 1 map caused);
 * vc202 Note 13 replaced the fraction-linear RATE with a fixed
 * multiplicative rate in the same user-zoom space, because the
 * fraction rate is proportional to (maxUserZoom - 1), which is set
 * by the photo's fit scale — the same hold raced on landscape
 * wallpapers and crawled on portrait pictures. Reaching fit by
 * travelled steps resets to the exact fit state, as the PC slider
 * does. The visuals match the IconButtons it replaces (40 dp circle
 * hit area, 24 dp icon, same row, same order).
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
                            // vc200 Item 6 plumbing, vc202 Note 13
                            // rate: the tick target is computed in
                            // USER-zoom space and applied as a zoomBy
                            // RATIO — the tap path's own API — but
                            // the step is a fixed multiplicative
                            // factor per tick (buttonZoomTargetUserZoom),
                            // identical for every picture, instead of
                            // the old fraction-linear step whose size
                            // was set by the photo's fit scale.
                            val transformation = zoomableState.contentTransformation
                            if (!transformation.isSpecified) {
                                delay(HOLD_ZOOM_TICK_MS)
                                continue
                            }
                            val maxUserZoom = holdZoomMaxUserZoom(
                                baseZoom = transformation.scaleMetadata.initialScale.scaleX,
                                maxFinalZoom = MAX_ZOOM
                            )
                            val currentUserZoom = transformation.scaleMetadata.userZoom
                            val currentFraction = holdZoomFractionForUserZoom(
                                currentUserZoom,
                                maxUserZoom
                            )
                            if (holdZoomAtBound(currentFraction, direction)) break
                            val targetUserZoom = buttonZoomTargetUserZoom(
                                currentUserZoom = currentUserZoom,
                                maxUserZoom = maxUserZoom,
                                direction = direction
                            )
                            if (targetUserZoom == currentUserZoom) break
                            if (targetUserZoom <= 1f) {
                                // Reachable only by travelling the
                                // same per-tick steps down to fit —
                                // the reset lands the exact fit state
                                // (zero pan) from one step away, never
                                // as a jump from a deeper zoom.
                                zoomableState.resetZoom(animationSpec = SnapSpec())
                                break
                            }
                            zoomableState.zoomBy(
                                zoomFactor = targetUserZoom / currentUserZoom,
                                animationSpec = SnapSpec()
                            )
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
