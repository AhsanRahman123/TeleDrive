package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_zoom_in
import com.drdisagree.teledrive.resources.preview_zoom_out
import org.jetbrains.compose.resources.stringResource

/**
 * Zoom in/out buttons for a text viewer (vc184 P5): one press steps the
 * shared text scale by the shared step factor; the current size is shown
 * between the buttons. Buttons only — no pinch gesture is attached here.
 *
 * vc208: extracted from PreviewScreen.kt (where it was `private`) into its
 * own file, unchanged, so the local-file route (LocalPreviewScreen) shows
 * the very same pill for its HTML view; the HTML branches of all three
 * routes (Files pager, in-archive overlay, local viewer) use it too,
 * stepping the one persisted textPreviewScale.
 *
 * vc237: [minScale]/[maxScale] parameterise the enable bounds. The HTML
 * branches keep the persisted-scale bounds (the defaults, unchanged);
 * the document branches pass the DocZoom total range (0.7..5.0), because
 * their pill steps the transform zoom, whose total runs deeper than the
 * old font scale ever did.
 */
@Composable
internal fun TextZoomButtons(
    scale: Float,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    modifier: Modifier = Modifier,
    minScale: Float = TEXT_PREVIEW_SCALE_MIN,
    maxScale: Float = TEXT_PREVIEW_SCALE_MAX
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = modifier
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onZoomOut, enabled = scale > minScale) {
                Icon(
                    Icons.Filled.ZoomOut,
                    contentDescription = stringResource(Res.string.preview_zoom_out)
                )
            }
            Text(
                text = "${(scale * 100).toInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onZoomIn, enabled = scale < maxScale) {
                Icon(
                    Icons.Filled.ZoomIn,
                    contentDescription = stringResource(Res.string.preview_zoom_in)
                )
            }
        }
    }
}
