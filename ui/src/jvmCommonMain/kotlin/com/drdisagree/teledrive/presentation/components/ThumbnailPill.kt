package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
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
 * vc241 number tagging everywhere: ONE pill spec/component for every
 * listing surface (files, folders, albums, archive rows, transfers,
 * channels, queue sheets, pickers, settings listings). No surface may
 * draw its own number overlay; it renders [NumberPillOverlay] (on a
 * thumbnail/icon box) or [NumberPill] (inline in a text row) and passes
 * the item's 1-based position in the visible listing.
 *
 * Corner map (every surface): pill bottom-left on a real thumbnail /
 * icon box, top-left on a placeholder; selection top-right; offline
 * word pill top-left (real thumb); downloaded badge bottom-right when
 * the pill is present. The Settings toggle hides ALL of them.
 *
 * Fit tiers, measured against the tile width: full `N Kind · dur` ->
 * `N Kind` -> `N`. The number is NEVER clipped or ellipsized; the kind
 * word and duration drop first. Font floor stays 8.5sp.
 */
data class ThumbnailPillSpec(
    val text: String,
    val fontSizeSp: Float,
    val horizontalPaddingDp: Float,
    val verticalPaddingDp: Float,
    val insetDp: Float
) {
    /** Estimated rendered width (dp) — the fit rule's measurement. */
    val estimatedWidthDp: Float
        get() = pillTextWidthDp(text, fontSizeSp) + horizontalPaddingDp * 2f
}

/** Semibold advance estimate: ~0.55em average glyph. */
fun pillTextWidthDp(text: String, fontSizeSp: Float): Float =
    text.length * fontSizeSp * 0.55f

fun thumbnailPillSpec(
    number: Int,
    kindLabel: String?,
    durationMs: Long? = null,
    tileDp: Float,
    realThumbnail: Boolean,
    tileWidthDp: Float = tileDp,
    placeholderNumberOnly: Boolean = !realThumbnail
): ThumbnailPillSpec {
    val fontSize = (tileDp * 0.085f).coerceIn(8.5f, 13f)
    val hPad = (fontSize * 0.75f).coerceIn(5f, 10f)
    val inset = if (tileDp >= 96f) 6f else 4f
    val available = tileWidthDp - inset * 2f
    fun fits(text: String) = pillTextWidthDp(text, fontSize) + hPad * 2f <= available
    val duration = durationMs?.takeIf { it > 0 }?.let { Formatters.duration(it) }
    val showDuration = realThumbnail && duration != null && tileDp >= 96f &&
        (kindLabel == FileKind.VIDEO.label || kindLabel == FileKind.AUDIO.label)
    val tiers = buildList {
        if (!placeholderNumberOnly && kindLabel != null) {
            if (showDuration) add("$number $kindLabel · $duration")
            add("$number $kindLabel")
        }
        add(number.toString())
    }
    val text = tiers.firstOrNull { fits(it) } ?: number.toString()
    return ThumbnailPillSpec(
        text = text,
        fontSizeSp = fontSize,
        horizontalPaddingDp = hPad,
        verticalPaddingDp = (fontSize * 0.22f).coerceIn(1.5f, 3f),
        insetDp = inset
    )
}

fun thumbnailPillSpec(
    number: Int,
    file: DriveFile,
    tileDp: Float,
    realThumbnail: Boolean,
    tileWidthDp: Float = tileDp
): ThumbnailPillSpec = thumbnailPillSpec(
    number = number,
    kindLabel = FileKind.of(file).label,
    durationMs = file.durationMs,
    tileDp = tileDp,
    realThumbnail = realThumbnail,
    tileWidthDp = tileWidthDp,
    placeholderNumberOnly = !realThumbnail
)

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
        softWrap = false,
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

/**
 * The number pill overlaid on a thumbnail/icon box, bottom-left for a
 * real thumbnail (or an icon box, which is the item's visual), top-left
 * for a placeholder. Respects the Settings toggle.
 */
@Composable
fun BoxScope.NumberPillOverlay(
    number: Int,
    kindLabel: String?,
    tileDp: Float,
    realThumbnail: Boolean = true,
    durationMs: Long? = null,
    tileWidthDp: Float = tileDp,
    placeholderNumberOnly: Boolean = !realThumbnail
) {
    if (!LocalShowThumbnailPills.current) return
    val spec = thumbnailPillSpec(
        number = number,
        kindLabel = kindLabel,
        durationMs = durationMs,
        tileDp = tileDp,
        realThumbnail = realThumbnail,
        tileWidthDp = tileWidthDp,
        placeholderNumberOnly = placeholderNumberOnly
    )
    ThumbnailPill(
        spec = spec,
        modifier = Modifier
            .align(if (realThumbnail) Alignment.BottomStart else Alignment.TopStart)
            .padding(spec.insetDp.dp)
    )
}

/** Inline number pill for text rows (queue sheets, settings listings). */
@Composable
fun NumberPill(
    number: Int,
    kindLabel: String? = null,
    tileDp: Float = 56f,
    modifier: Modifier = Modifier
) {
    if (!LocalShowThumbnailPills.current) return
    ThumbnailPill(
        spec = thumbnailPillSpec(
            number = number,
            kindLabel = kindLabel,
            tileDp = tileDp,
            realThumbnail = true,
            tileWidthDp = Float.MAX_VALUE / 4f,
            placeholderNumberOnly = false
        ),
        modifier = modifier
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

// ---- Visible-sequence numbering (pure, unit-tested) ----

/** 1-based numbers for one visible listing of [count] items. */
fun visibleNumbers(count: Int): List<Int> = (1..count).toList()

/**
 * Sectioned listing: one sequence continues across sections in visual
 * order; section headers are unnumbered. Returns per-section numbers.
 */
fun sectionedNumbers(sectionSizes: List<Int>): List<List<Int>> {
    var next = 1
    return sectionSizes.map { size -> List(size) { next++ } }
}

/** Start number (1-based) of section [sectionIndex] in a sectioned listing. */
fun sectionStartNumber(sectionSizes: List<Int>, sectionIndex: Int): Int =
    1 + sectionSizes.take(sectionIndex).sum()

/**
 * Media-only sequence with unnumbered headers: [isMedia] true = media,
 * false = header (null), null = unloaded placeholder slot (provisional
 * next media number, corrected when the page lands).
 */
fun mediaOnlyNumbers(isMedia: List<Boolean?>): List<Int?> {
    var next = 0
    return isMedia.map { media ->
        when (media) {
            true -> ++next
            null -> ++next
            false -> null
        }
    }
}
