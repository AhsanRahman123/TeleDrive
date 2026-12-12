package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.common.Formatters

/** vc235 item 15: Settings toggle (default on), provided at the app root. */
val LocalShowThumbnailPills = compositionLocalOf { true }

/**
 * Pill text + size for a tile of [tileDp] (mockups files-grid-pills.png
 * approved, gallery-pills-aligned-final, grid-5col/7col): number first,
 * kind as a word, duration last and first to drop at small sizes. Number
 * and kind always stay. Pure so the density rule is unit-testable.
 */
data class ThumbnailPillSpec(
    val text: String,
    val fontSizeSp: Float,
    val horizontalPaddingDp: Float,
    val verticalPaddingDp: Float,
    val insetDp: Float
)

fun thumbnailPillSpec(
    number: Int,
    file: DriveFile,
    tileDp: Float,
    realThumbnail: Boolean
): ThumbnailPillSpec {
    val kind = FileKind.of(file)
    val duration = file.durationMs?.takeIf { it > 0 }?.let { Formatters.duration(it) }
    val showDuration = realThumbnail && duration != null && tileDp >= 96f &&
        (kind == FileKind.VIDEO || kind == FileKind.AUDIO)
    val text = when {
        !realThumbnail -> number.toString()
        showDuration -> "$number ${kind.label} · $duration"
        else -> "$number ${kind.label}"
    }
    // Scales with density: ~13sp on a 2-col tile, ~9sp at 7-col, floored
    // so it stays readable; inset/padding shrink with it, alignment fixed.
    val fontSize = (tileDp * 0.085f).coerceIn(8.5f, 13f)
    return ThumbnailPillSpec(
        text = text,
        fontSizeSp = fontSize,
        horizontalPaddingDp = (fontSize * 0.75f).coerceIn(5f, 10f),
        verticalPaddingDp = (fontSize * 0.22f).coerceIn(1.5f, 3f),
        insetDp = if (tileDp >= 96f) 6f else 4f
    )
}

/** Frosted white glass chip, dark text — reads on bright and dark thumbs. */
@Composable
fun ThumbnailPill(spec: ThumbnailPillSpec, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Text(
        text = spec.text,
        color = Color(0xFF1A1A1A),
        fontSize = spec.fontSizeSp.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.72f))
            .border(0.5.dp, Color.White.copy(alpha = 0.65f), shape)
            .padding(
                horizontal = spec.horizontalPaddingDp.dp,
                vertical = spec.verticalPaddingDp.dp
            )
    )
}

/** The word "Offline" in the same frosted pill (never a pin/tick icon). */
@Composable
fun OfflinePill(tileDp: Float, modifier: Modifier = Modifier) {
    val fontSize = (tileDp * 0.085f).coerceIn(8.5f, 12f)
    ThumbnailPill(
        spec = ThumbnailPillSpec(
            text = "Offline",
            fontSizeSp = fontSize,
            horizontalPaddingDp = (fontSize * 0.75f).coerceIn(5f, 10f),
            verticalPaddingDp = (fontSize * 0.22f).coerceIn(1.5f, 3f),
            insetDp = 6f
        ),
        modifier = modifier
    )
}
