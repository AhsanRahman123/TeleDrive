package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.SnapSpec
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Flip
    import androidx.compose.material.icons.filled.FlipCameraAndroid
    import androidx.compose.material.icons.filled.Rotate90DegreesCcw
    import androidx.compose.material.icons.filled.Rotate90DegreesCw
    import androidx.compose.material3.Icon
    import androidx.compose.material3.IconButton
    import androidx.compose.material3.MaterialTheme
    import androidx.compose.runtime.Composable
    import androidx.compose.runtime.LaunchedEffect
    import androidx.compose.runtime.getValue
    import androidx.compose.runtime.mutableFloatStateOf
    import androidx.compose.runtime.mutableIntStateOf
    import androidx.compose.runtime.mutableStateOf
    import androidx.compose.runtime.remember
    import androidx.compose.runtime.rememberCoroutineScope
    import androidx.compose.runtime.rememberUpdatedState
    import androidx.compose.runtime.setValue
    import androidx.compose.ui.Alignment
    import androidx.compose.ui.Modifier
    import androidx.compose.ui.draw.clip
    import androidx.compose.ui.geometry.Offset
    import androidx.compose.ui.graphics.StrokeCap
    import androidx.compose.ui.input.pointer.pointerInput
    import androidx.compose.ui.platform.LocalContext
    import androidx.compose.ui.platform.testTag
    import androidx.compose.ui.semantics.ProgressBarRangeInfo
    import androidx.compose.ui.semantics.contentDescription
    import androidx.compose.ui.semantics.progressBarRangeInfo
    import androidx.compose.ui.semantics.semantics
    import androidx.compose.ui.semantics.setProgress
    import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
    import coil3.request.ImageRequest
    import com.drdisagree.teledrive.presentation.components.EmptyState
    import com.drdisagree.teledrive.presentation.components.InlineLoading
        import com.drdisagree.teledrive.presentation.components.LoadingStage
    import com.drdisagree.teledrive.presentation.components.imageDecodeShowsLoading
    import com.drdisagree.teledrive.presentation.components.rememberLoadingVisible
    import com.drdisagree.teledrive.resources.Res
    import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.preview_add_favorites
import com.drdisagree.teledrive.resources.preview_file_info
import com.drdisagree.teledrive.resources.preview_remove_favorites
    import com.drdisagree.teledrive.resources.preview_image_undecodable
    import com.drdisagree.teledrive.resources.preview_mirror_horizontally
    import com.drdisagree.teledrive.resources.preview_mirror_vertically
    import com.drdisagree.teledrive.resources.preview_rotate_clockwise
    import com.drdisagree.teledrive.resources.preview_rotate_counter_clockwise
    import com.drdisagree.teledrive.resources.preview_zoom
    import me.saket.telephoto.zoomable.ZoomSpec
    import me.saket.telephoto.zoomable.ZoomableState
    import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
    import me.saket.telephoto.zoomable.rememberZoomableImageState
    import me.saket.telephoto.zoomable.rememberZoomableState
    import kotlinx.coroutines.Dispatchers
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
        downloadEnabled: Boolean = true,
        // vc230 amendment: trash / file info / favourite join the
        // bottom bar where the zoom buttons were, wired by the host
        // to the SAME actions its overflow menu already uses
        // (confirm-then-trash, the info sheet, setFavorite). Null
        // where the host has no such action for the shown item (a
        // local file; an in-archive entry, whose ZIP is never
        // modified — its info action still applies) — no button is
        // invented there, as with Download.
        onMoveToTrash: (() -> Unit)? = null,
        onShowInfo: (() -> Unit)? = null,
        isFavorite: Boolean = false,
        onToggleFavorite: (() -> Unit)? = null,
        // vc242: when the host shows the bottom filmstrip, the whole
        // slider+toolbar unit lifts by tray+gap; 0 = exact vc241 place.
        bottomChromeInset: Dp = 0.dp
    ) {
        var undecodable by remember(model) { mutableStateOf(false) }
        // vc240: decode state for the FIRST picture of this model.
        // Later displayModel swaps (rotate/flip bakes) keep the
        // previous picture up (vc202 never-blank rule), so only the
        // initial decode shows the loading screen.
        var decoded by remember(model) { mutableStateOf(false) }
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

        // vc230 zoom slider state, vc269 geometric map. The engine's
        // user zoom is the single source of truth: while the thumb is
        // not being dragged the slider mirrors it through
        // sliderFractionForUserZoom (log space), so pinch-zoom and the
        // double-tap reset move the thumb too and equal travel always
        // multiplies zoom equally — the old linear-in-user-zoom map
        // quadrupled a camera photo in the first 10% of travel and put
        // a 15x crop at half travel (the vc263 extreme-crop jumps).
        // While dragging, the thumb follows the finger and each
        // position is applied to the engine as an absolute user-zoom
        // target (the vc200 user-zoom plumbing) with SnapSpec, so the
        // picture grows/shrinks in place, centred, exactly following
        // the drag — continuous, never stepped.
        val engineTransformation = zoomableState.contentTransformation
        val engineZoomFraction = if (engineTransformation.isSpecified) {
            sliderFractionForUserZoom(
                userZoom = engineTransformation.scaleMetadata.userZoom,
                maxUserZoom = holdZoomMaxUserZoom(
                    baseZoom = engineTransformation.scaleMetadata.initialScale.scaleX,
                    maxFinalZoom = MAX_ZOOM
                )
            )
        } else {
            0f
        }
        var sliderDragging by remember(model) { mutableStateOf(false) }
        var sliderFraction by remember(model) { mutableFloatStateOf(0f) }
        LaunchedEffect(engineZoomFraction, sliderDragging) {
            if (!sliderDragging) sliderFraction = engineZoomFraction
        }
        fun applySliderFraction(fraction: Float) {
            val target = fraction.coerceIn(0f, 1f)
            sliderFraction = target
            zoomScope.launch {
                val transformation = zoomableState.contentTransformation
                if (!transformation.isSpecified) return@launch
                if (target <= 0f) {
                    // Dragged all the way back: the exact fit state,
                    // zero pan, as the PC slider does at its end.
                    zoomableState.resetZoom(animationSpec = SnapSpec())
                    return@launch
                }
                val maxUserZoom = holdZoomMaxUserZoom(
                    baseZoom = transformation.scaleMetadata.initialScale.scaleX,
                    maxFinalZoom = MAX_ZOOM
                )
                val currentUserZoom = transformation.scaleMetadata.userZoom
                if (currentUserZoom <= 0f) return@launch
                val targetUserZoom = userZoomForSliderFraction(target, maxUserZoom)
                if (targetUserZoom == currentUserZoom) return@launch
                zoomableState.zoomBy(
                    zoomFactor = targetUserZoom / currentUserZoom,
                    animationSpec = SnapSpec()
                )
            }
        }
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
                    onSuccess = { _, _ -> decoded = true },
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
        // vc240/vc269: until the first decode lands, a compact
        // delayed pill over the (still empty) picture area — never
        // the old opaque full-screen Preparing page flashing between
        // images. Anti-flash via rememberLoadingVisible; the controls
        // below compose after, so they stay reachable, and this layer
        // consumes no taps.
        val showDecodeLoading = rememberLoadingVisible(
            loading = imageDecodeShowsLoading(decoded, undecodable),
            immediate = false, // vc247: no guaranteed Preparing flash on cached revisit
            key = model
        )
        if (showDecodeLoading) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag(IMAGE_DECODE_PILL_TAG)
            ) {
                InlineLoading(stage = LoadingStage.DECODING)
            }
        }
        if (controlsVisible) {
            // vc230: one composed control set. The column carries the
            // SAME 16 dp side/bottom margins the bottom bar has always
            // had, so the slider band above and the bar below share
            // their right edge and the bar sits exactly where it sat;
            // the slider spans the full width between those margins,
            // track and thumb centred in its band, 8 dp clear of the
            // bar — aligned, not floating. Both hide/show together
            // with the rest of the chrome on tap.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = ImageChromeSideMargin)
                    .padding(bottom = ImageChromeBottomMargin + bottomChromeInset),
                verticalArrangement = Arrangement.spacedBy(ImageChromeGap)
            ) {
                ZoomSlider(
                    fraction = sliderFraction,
                    onFractionChange = { applySliderFraction(it) },
                    onDraggingChange = { sliderDragging = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ImageToolbarHeight)
                        .clip(CircleShape)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                        ),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(modifier = Modifier.weight(1f), onClick = { rotationDegrees = (rotationDegrees + 270) % 360 }) {
                        Icon(
                            imageVector = Icons.Filled.Rotate90DegreesCcw,
                            contentDescription = stringResource(
                                Res.string.preview_rotate_counter_clockwise
                            )
                        )
                    }
                    IconButton(modifier = Modifier.weight(1f), onClick = { rotationDegrees = (rotationDegrees + 90) % 360 }) {
                        Icon(
                            imageVector = Icons.Filled.Rotate90DegreesCw,
                            contentDescription = stringResource(
                                Res.string.preview_rotate_clockwise
                            )
                        )
                    }
                    IconButton(modifier = Modifier.weight(1f), onClick = { mirrorHorizontally = !mirrorHorizontally }) {
                        Icon(
                            imageVector = Icons.Filled.Flip,
                            contentDescription = stringResource(
                                Res.string.preview_mirror_horizontally
                            ),
                            tint = if (mirrorHorizontally) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    IconButton(modifier = Modifier.weight(1f), onClick = { mirrorVertically = !mirrorVertically }) {
                        Icon(
                            imageVector = Icons.Filled.FlipCameraAndroid,
                            contentDescription = stringResource(
                                Res.string.preview_mirror_vertically
                            ),
                            tint = if (mirrorVertically) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    if (onMoveToTrash != null) {
                        IconButton(modifier = Modifier.weight(1f), onClick = onMoveToTrash) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(
                                    Res.string.common_move_trash
                                )
                            )
                        }
                    }
                    if (onShowInfo != null) {
                        IconButton(modifier = Modifier.weight(1f), onClick = onShowInfo) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = stringResource(
                                    Res.string.preview_file_info
                                )
                            )
                        }
                    }
                    if (onToggleFavorite != null) {
                        // Two-way: filled star in the accent colour
                        // when the file is a favourite, outline when
                        // not; the label names the tap's direction.
                        IconButton(modifier = Modifier.weight(1f), onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (isFavorite) {
                                    Icons.Filled.Star
                                } else {
                                    Icons.Outlined.StarBorder
                                },
                                contentDescription = stringResource(
                                    if (isFavorite) {
                                        Res.string.preview_remove_favorites
                                    } else {
                                        Res.string.preview_add_favorites
                                    }
                                ),
                                tint = if (isFavorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                    // vc225 ITEM 2: Download, last in the bottom set —
                    // the same action the pager header used to carry
                    // (the host's onDownload, unchanged path).
                    if (onDownload != null) {
                        IconButton(modifier = Modifier.weight(1f), onClick = onDownload, enabled = downloadEnabled) {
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
}

/**
 * vc230 — the horizontal zoom slider, modelled on the PC viewer's
 * zoom slider (DesktopPreviewScreen's VerticalZoomSlider: tap or drag
 * anywhere on the track sets the fraction from the pointer position,
 * the filled track runs from the fit end to the thumb). Laid
 * horizontal in the band above the bottom control bar: a 40 dp pill
 * in the bar's own surface, track inset 20 dp at each end so the
 * thumb (11 dp radius, easy to grab) never crowds the pill's edge,
 * track and thumb vertically centred in the band. The whole band is
 * the touch target; it sits in the chrome band only, so it never
 * covers the picture's panning area beyond that band.
 */
@Composable
private fun ZoomSlider(
    fraction: Float,
    onFractionChange: (Float) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnChange = rememberUpdatedState(onFractionChange)
    val latestOnDragging = rememberUpdatedState(onDraggingChange)
    val thumbColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val label = stringResource(Res.string.preview_zoom)
    val value = fraction.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(ImageZoomSliderHeight)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f))
            .testTag(ZOOM_SLIDER_TAG)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { target ->
                    latestOnChange.value(target.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { position ->
                    val inset = ZOOM_SLIDER_TRACK_INSET_DP.dp.toPx()
                    val range = (size.width - inset * 2).coerceAtLeast(1f)
                    latestOnChange.value(
                        ((position.x - inset) / range).coerceIn(0f, 1f)
                    )
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { position ->
                        latestOnDragging.value(true)
                        val inset = ZOOM_SLIDER_TRACK_INSET_DP.dp.toPx()
                        val range = (size.width - inset * 2).coerceAtLeast(1f)
                        latestOnChange.value(
                            ((position.x - inset) / range).coerceIn(0f, 1f)
                        )
                    },
                    onDragEnd = { latestOnDragging.value(false) },
                    onDragCancel = { latestOnDragging.value(false) }
                ) { change, _ ->
                    change.consume()
                    val inset = ZOOM_SLIDER_TRACK_INSET_DP.dp.toPx()
                    val range = (size.width - inset * 2).coerceAtLeast(1f)
                    latestOnChange.value(
                        ((change.position.x - inset) / range).coerceIn(0f, 1f)
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = ZOOM_SLIDER_TRACK_INSET_DP.dp.toPx()
            val left = inset
            val right = size.width - inset
            val centerY = size.height / 2f
            val thumbX = left + value * (right - left)
            drawLine(
                color = trackColor,
                start = Offset(left, centerY),
                end = Offset(right, centerY),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = thumbColor,
                start = Offset(left, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = surfaceColor,
                radius = 11.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = thumbColor,
                radius = 9.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
        }
    }
}

internal const val ZOOM_SLIDER_TAG = "imageZoomSlider"

internal const val IMAGE_DECODE_PILL_TAG = "imageDecodePill"

private const val ZOOM_SLIDER_TRACK_INSET_DP = 20

private const val MAX_ZOOM = 6f
