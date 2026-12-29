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
 * word and duration drop first. Font floor stays 8.5sp until the bare
 * number itself cannot fit (5+ digits in a 38-45dp slot): then the
 * number-only overflow tier shrinks inset, padding and finally font so
 * the whole number stays inside the tile, beside any opposite-corner
 * badge the caller reserves width for ([reservedEndDp]).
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

/** Pill inset from the tile edge at the normal (non-overflow) tier. */
fun pillInsetDp(tileDp: Float): Float = if (tileDp >= 96f) 6f else 4f

fun thumbnailPillSpec(
    number: Int,
    kindLabel: String?,
    durationMs: Long? = null,
    tileDp: Float,
    realThumbnail: Boolean,
    tileWidthDp: Float = tileDp,
    placeholderNumberOnly: Boolean = !realThumbnail,
    // Width held for an opposite-corner badge on the pill's row, beyond
    // the pill's own right inset (badge width + its padding + a gap,
    // minus that inset). The pill must fit BESIDE it, never under it.
    reservedEndDp: Float = 0f
): ThumbnailPillSpec {
    val fontSize = (tileDp * 0.085f).coerceIn(8.5f, 13f)
    val hPad = (fontSize * 0.75f).coerceIn(5f, 10f)
    val inset = pillInsetDp(tileDp)
    val available = tileWidthDp - inset * 2f - reservedEndDp
    fun fits(text: String) = pillTextWidthDp(text, fontSize) + hPad * 2f <= available
    val duration = durationMs?.takeIf { it > 0 }?.let { Formatters.duration(it) }
    val showDuration = realThumbnail && duration != null && tileDp >= 96f &&
        (kindLabel == FileKind.VIDEO.label || kindLabel == FileKind.AUDIO.label)
    val tiers = buildList {
        if (!placeholderNumberOnly && kindLabel != null) {
            if (showDuration) add("$number $kindLabel · $duration")
            // vc279 Note 71: "9 Album" read as nine albums. The
            // album pill names the kind first, then its number.
            if (kindLabel == "Album") add("Album #$number")
            else add("$number $kindLabel")
        }
        add(number.toString())
    }
    val fitted = tiers.firstOrNull { fits(it) }
    if (fitted != null) {
        return ThumbnailPillSpec(
            text = fitted,
            fontSizeSp = fontSize,
            horizontalPaddingDp = hPad,
            verticalPaddingDp = (fontSize * 0.22f).coerceIn(1.5f, 3f),
            insetDp = inset
        )
    }
    // Number-only overflow tier (vc241 fixer): even the bare number does
    // not fit at the normal tier (5+ digits, small slot, opposite badge
    // reserved). Shrink inset and padding first, then the font below
    // the 8.5sp floor by exactly the amount the whole number needs —
    // the number is never clipped, ellipsized or drawn under the badge.
    val bare = number.toString()
    val tightInset = minOf(inset, 2f)
    val tightPad = 3f
    val textBudget = tileWidthDp - tightInset * 2f - reservedEndDp - tightPad * 2f
    val tightFont = minOf(
        fontSize,
        textBudget / (bare.length * 0.55f)
    ).coerceAtLeast(1f)
    return ThumbnailPillSpec(
        text = bare,
        fontSizeSp = tightFont,
        horizontalPaddingDp = tightPad,
        verticalPaddingDp = 1f,
        insetDp = tightInset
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
    placeholderNumberOnly: Boolean = !realThumbnail,
    reservedEndDp: Float = 0f,
    // Corner-map override (selection owns TopEnd, so a placeholder pill
    // moves to BottomStart instead of shrinking under the checkbox).
    pillAtBottomStart: Boolean = realThumbnail
) {
    if (!LocalShowThumbnailPills.current) return
    val spec = thumbnailPillSpec(
        number = number,
        kindLabel = kindLabel,
        durationMs = durationMs,
        tileDp = tileDp,
        realThumbnail = realThumbnail,
        tileWidthDp = tileWidthDp,
        placeholderNumberOnly = placeholderNumberOnly,
        reservedEndDp = reservedEndDp
    )
    ThumbnailPill(
        spec = spec,
        modifier = Modifier
            .align(if (pillAtBottomStart) Alignment.BottomStart else Alignment.TopStart)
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

/**
 * The word "Offline" in the same frosted pill (never a pin/tick icon).
 * Shrinks padding then font to fit beside whatever owns TopEnd
 * (selection checkbox / moved downloaded badge, [reservedEndDp] beyond
 * the right inset); below a readable 7sp it is suppressed for that
 * state instead of overlapping or clipping — the row's offline pin
 * still carries the fact. Null = suppressed.
 */
fun offlinePillSpec(tileDp: Float, tileWidthDp: Float = tileDp, reservedEndDp: Float = 0f): ThumbnailPillSpec? {
    val fontSize = (tileDp * 0.085f).coerceIn(8.5f, 12f)
    val hPad = (fontSize * 0.75f).coerceIn(5f, 10f)
    val inset = pillInsetDp(tileDp)
    if (pillTextWidthDp("Offline", fontSize) + hPad * 2f <= tileWidthDp - inset * 2f - reservedEndDp) {
        return ThumbnailPillSpec(
            text = "Offline",
            fontSizeSp = fontSize,
            horizontalPaddingDp = hPad,
            verticalPaddingDp = (fontSize * 0.22f).coerceIn(1.5f, 3f),
            insetDp = inset
        )
    }
    val tightInset = minOf(inset, 2f)
    val tightPad = 3f
    val textBudget = tileWidthDp - tightInset * 2f - reservedEndDp - tightPad * 2f
    val tightFont = minOf(fontSize, textBudget / ("Offline".length * 0.55f))
    if (tightFont < OFFLINE_MIN_FONT_SP) return null
    return ThumbnailPillSpec(
        text = "Offline",
        fontSizeSp = tightFont,
        horizontalPaddingDp = tightPad,
        verticalPaddingDp = 1f,
        insetDp = tightInset
    )
}

const val OFFLINE_MIN_FONT_SP = 7f

/** Below this pill font an opposite badge moves to a free corner instead. */
const val PILL_READABLE_FONT_SP = 7f

@Composable
fun OfflinePill(tileDp: Float, modifier: Modifier = Modifier) {
    val spec = offlinePillSpec(tileDp) ?: return
    ThumbnailPill(spec = spec, modifier = modifier)
}


// ---- Tile corner map (vc241 fixer, pure + geometry-tested) ----
//
// One owner per corner, every tile size and state. BottomEnd priority:
// BackupStateBadge (grid) > downloaded badge > standalone duration.
// The duration is suppressed whenever a badge owns BottomEnd (at
// >=96dp the pill itself carries it when it fits; when the pill tier
// drops it, the standalone chip returns only if BottomEnd is free).
// The number pill reserves the BottomEnd owner's width on its row, so
// it shrinks/drops kind instead of sliding under the badge; if even
// the bare number would fall below a readable font beside the
// downloaded badge and TopEnd is free, the downloaded badge moves to
// TopEnd. A placeholder pill moves from TopStart to BottomStart when
// selection owns TopEnd. Offline shrinks beside TopEnd's owner or is
// suppressed below readable size (see [offlinePillSpec]).

enum class PillCorner { NONE, BOTTOM_START, TOP_START }

enum class BadgeCorner { NONE, BOTTOM_END, BOTTOM_START, TOP_END }

data class TileCornerMap(
    val pillCorner: PillCorner,
    val pillReservedEndDp: Float,
    val downloadedCorner: BadgeCorner,
    val showStandaloneDuration: Boolean,
    val offlineSpec: ThumbnailPillSpec?
)

/** Downloaded badge diameter at [tileDp] (mirrors FileThumbnail sizing). */
fun downloadedBadgeSizeDp(tileDp: Float): Float =
    maxOf(14f, minOf(tileDp * 0.34f, 44f) * 0.6f)

/** BackupStateBadge footprint on a grid tile: 18dp icon + 6dp padding,
 * shrinking to 14dp + 4dp under 80dp so its top corner cannot reach a
 * top-left placeholder pill (~38dp tile) or the 48dp selection
 * checkbox's bottom edge (72-79dp tiles). */
const val BACKUP_BADGE_FOOTPRINT_DP = 24f

fun backupBadgeFootprintDp(tileDp: Float): Float =
    if (tileDp < 80f) 18f else BACKUP_BADGE_FOOTPRINT_DP

fun backupBadgeSizeDp(tileDp: Float): Float = if (tileDp < 80f) 14f else 18f

fun backupBadgePaddingDp(tileDp: Float): Float = if (tileDp < 80f) 4f else 6f

/** Selection checkbox footprint on a grid tile: 48dp box + 2dp padding. */
const val SELECTION_FOOTPRINT_DP = 50f

/** Standalone duration chip footprint: labelSmall text + chip/outer padding. */
fun durationChipFootprintDp(durationMs: Long): Float =
    pillTextWidthDp(Formatters.duration(durationMs), 11f) + 12f

fun tileCornerMap(
    number: Int?,
    kindLabel: String?,
    durationMs: Long?,
    tileDp: Float,
    tileWidthDp: Float = tileDp,
    loaded: Boolean,
    showPills: Boolean,
    hasLocalCopy: Boolean,
    backupBadgePresent: Boolean = false,
    isOffline: Boolean = false,
    selectionPresent: Boolean = false,
    isVideo: Boolean = false
): TileCornerMap {
    val pillPresent = showPills && number != null
    val pillCorner = when {
        !pillPresent -> PillCorner.NONE
        loaded || selectionPresent -> PillCorner.BOTTOM_START
        else -> PillCorner.TOP_START
    }
    val downloadedFootprint = downloadedBadgeSizeDp(tileDp) + 4f
    val durationCandidate = isVideo && durationMs != null && durationMs > 0 && tileDp >= 72f
    val durationFootprint = if (durationCandidate) durationChipFootprintDp(durationMs) else 0f
    val inset = pillInsetDp(tileDp)

    var downloadedCorner = when {
        !hasLocalCopy -> BadgeCorner.NONE
        // Backup owns BottomEnd and the pill owns BottomStart: the
        // downloaded badge is the one suppressed (backup state is the
        // more urgent fact; it implies the local copy it is waiting on).
        backupBadgePresent && pillCorner == PillCorner.BOTTOM_START -> BadgeCorner.NONE
        pillCorner == PillCorner.BOTTOM_START -> BadgeCorner.BOTTOM_END
        else -> BadgeCorner.BOTTOM_START
    }

    // Narrow tile, pill not on the bottom row: BottomStart downloaded
    // and BottomEnd backup would meet in the middle — move/suppress
    // the downloaded badge, backup keeps its corner.
    if (backupBadgePresent && downloadedCorner == BadgeCorner.BOTTOM_START &&
        downloadedFootprint + 2f + backupBadgeFootprintDp(tileDp) > tileWidthDp
    ) {
        // TopEnd only if a top-left placeholder pill still fits beside
        // it; otherwise the downloaded badge yields to backup + pill.
        val pillBesideTopEnd = pillCorner != PillCorner.TOP_START || run {
            val spec = thumbnailPillSpec(
                number = number!!, kindLabel = kindLabel, durationMs = durationMs,
                tileDp = tileDp, realThumbnail = loaded, tileWidthDp = tileWidthDp,
                placeholderNumberOnly = !loaded
            )
            spec.insetDp + spec.estimatedWidthDp + 2f + downloadedFootprint <= tileWidthDp
        }
        downloadedCorner = if (!selectionPresent && pillBesideTopEnd) {
            BadgeCorner.TOP_END
        } else {
            BadgeCorner.NONE
        }
    }

    fun pillSpec(reservedEndDp: Float): ThumbnailPillSpec? =
        if (pillPresent) thumbnailPillSpec(
            number = number!!,
            kindLabel = kindLabel,
            durationMs = durationMs,
            tileDp = tileDp,
            realThumbnail = loaded,
            tileWidthDp = tileWidthDp,
            placeholderNumberOnly = !loaded,
            reservedEndDp = reservedEndDp
        ) else null

    // BottomEnd owner width on the pill's row (0 when the pill is not
    // on the bottom row or BottomEnd is free for the duration chip,
    // which is decided below once the pill tier is known).
    fun bottomEndReserved(ownerFootprint: Float): Float =
        if (pillCorner == PillCorner.BOTTOM_START && ownerFootprint > 0f) {
            (ownerFootprint + 2f - inset).coerceAtLeast(0f)
        } else {
            0f
        }

    var showDuration = false
    var pillReserved = 0f
    when {
        backupBadgePresent -> {
            // Backup owns BottomEnd: no standalone duration, ever.
            pillReserved = bottomEndReserved(backupBadgeFootprintDp(tileDp))
        }
        downloadedCorner == BadgeCorner.BOTTOM_END -> {
            // Downloaded owns BottomEnd: no standalone duration (the
            // 72-95dp cover-up the checker caught).
            pillReserved = bottomEndReserved(downloadedFootprint)
            // Tiny slot + long number: move the badge to free TopEnd
            // rather than shrink the number below readable.
            val spec = pillSpec(pillReserved)
            if (spec != null && spec.fontSizeSp < PILL_READABLE_FONT_SP && !selectionPresent) {
                downloadedCorner = BadgeCorner.TOP_END
                pillReserved = 0f
            }
        }
        durationCandidate -> {
            // BottomEnd free: standalone duration unless the pill
            // already carries it, and unless it would run into a
            // BottomStart downloaded badge on a narrow tile.
            val pillCarriesDuration = pillSpec(0f)?.text?.contains(
                Formatters.duration(durationMs)
            ) == true
            val collidesBottomStart = downloadedCorner == BadgeCorner.BOTTOM_START &&
                downloadedFootprint + 2f + durationFootprint > tileWidthDp
            showDuration = !pillCarriesDuration && !collidesBottomStart
            if (showDuration) {
                pillReserved = bottomEndReserved(durationFootprint)
                // Number wins over a long duration chip: if reserving
                // the chip would shrink the number below readable, the
                // chip is suppressed instead.
                val spec = pillSpec(pillReserved)
                if (spec != null && spec.fontSizeSp < PILL_READABLE_FONT_SP) {
                    showDuration = false
                    pillReserved = 0f
                }
            }
        }
    }

    val offlineSpec = if (pillPresent && loaded && isOffline) {
        val topEndFootprint = (if (selectionPresent) SELECTION_FOOTPRINT_DP else 0f) +
            (if (downloadedCorner == BadgeCorner.TOP_END) downloadedFootprint else 0f)
        offlinePillSpec(
            tileDp = tileDp,
            tileWidthDp = tileWidthDp,
            reservedEndDp = (topEndFootprint + 2f - inset).coerceAtLeast(0f)
        )
    } else {
        null
    }

    return TileCornerMap(
        pillCorner = pillCorner,
        pillReservedEndDp = pillReserved,
        downloadedCorner = downloadedCorner,
        showStandaloneDuration = showDuration,
        offlineSpec = offlineSpec
    )
}


/**
 * Folder tiles/rows: the download badge sits BottomEnd beside the
 * bottom-left pill, whose fit reserves the badge footprint. On a tiny
 * slot with a long number that would shrink the number below readable,
 * so the badge moves to TopEnd when that corner is free (folder row
 * always; folder grid only outside selection mode). Returns
 * (badgeAtTopEnd, pillReservedEndDp).
 */
fun folderBadgePlacement(
    number: Int,
    tileDp: Float,
    tileWidthDp: Float,
    badgeFootprintDp: Float,
    badgePresent: Boolean,
    showPills: Boolean,
    topEndFree: Boolean
): Pair<Boolean, Float> {
    if (!badgePresent || !showPills) return false to 0f
    val reserved = (badgeFootprintDp + 2f - pillInsetDp(tileDp)).coerceAtLeast(0f)
    val spec = thumbnailPillSpec(
        number = number,
        kindLabel = "Folder",
        tileDp = tileDp,
        realThumbnail = true,
        tileWidthDp = tileWidthDp,
        placeholderNumberOnly = false,
        reservedEndDp = reserved
    )
    return if (spec.fontSizeSp < PILL_READABLE_FONT_SP && topEndFree) {
        true to 0f
    } else {
        false to reserved
    }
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
