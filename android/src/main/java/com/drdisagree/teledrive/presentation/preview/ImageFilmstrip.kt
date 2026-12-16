package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.ThumbnailChangeNotifier
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.core.media.thumbnailCacheKey
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.components.LocalReducedMotion
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_filmstrip
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource

/**
 * vc242 — bottom filmstrip in the Android image viewer, PC parity
 * (teledrive-pc-v2 ImageViewer Filmstrip + FolderImageScope) with the
 * recorded deviations: centred auto-scroll (D1), no slide on open (D2),
 * neighbour-animate / far-instant tap jump (D3), strip stays on an
 * undecodable image (D4), Android bottom-chrome surface token (D5),
 * 44dp thumbs in landscape/short height (D6), tap-toggle chrome only
 * (D7), plus Pranto's 2026-12-17 setting to hide it (audit D-D).
 *
 * The strip is composed by PreviewScreen at overlay level, outside the
 * pager: one strip, one LazyListState, highlight follows the settled
 * (chrome-owner) page. Scope is the images of the current viewer
 * sequence only — never a re-query, never another folder. Thumbnails
 * come from ThumbnailModel (cached thumbnail bytes, never the file),
 * only for composed cells, so a 1,892-image folder starts no downloads.
 * No labels, no number pill, no badges on thumbs (PC parity; the
 * top-bar counter already carries position).
 */

// ---- geometry: one source for strip + bottom chrome stack ----

internal const val FilmstripThumbPortraitDp = 56
internal const val FilmstripThumbLandscapeDp = 44
internal const val FilmstripTrayPaddingVerticalDp = 6
internal const val FilmstripTrayPaddingHorizontalDp = 8
internal const val FilmstripSpacingDp = 6

/** Shared bottom-chrome geometry (ZoomableImage uses the same numbers). */
internal val ImageChromeSideMargin = 16.dp
internal val ImageChromeBottomMargin = 16.dp
internal val ImageChromeGap = 8.dp
internal val ImageToolbarHeight = 48.dp
internal val ImageZoomSliderHeight = 40.dp

internal fun filmstripThumbDp(isLandscape: Boolean): Int =
    if (isLandscape) FilmstripThumbLandscapeDp else FilmstripThumbPortraitDp

internal fun filmstripTrayHeightDp(isLandscape: Boolean): Int =
    filmstripThumbDp(isLandscape) + FilmstripTrayPaddingVerticalDp * 2

/** How far the slider+toolbar unit lifts when the strip is present. */
internal fun filmstripBottomInsetDp(stripVisible: Boolean, isLandscape: Boolean): Int =
    if (stripVisible) filmstripTrayHeightDp(isLandscape) + 8 else 0

/**
 * Landscape side-arrow lift so the centred 40dp arrows clear the taller
 * bottom stack (audit §4.3). Portrait arrows stay byte-identical vc241.
 */
internal fun filmstripArrowOffsetDp(
    isLandscape: Boolean,
    stripVisible: Boolean,
    trayHeightDp: Int
): Int = if (isLandscape && stripVisible) trayHeightDp / 2 + 4 else 0

/** Tray width: hugs few thumbs (PC behaviour), caps at available width. */
internal fun filmstripTrayWidthDp(count: Int, thumbDp: Int, availableDp: Int): Int {
    if (count <= 0 || availableDp <= 0) return 0
    val content = count * thumbDp + (count - 1) * FilmstripSpacingDp +
        FilmstripTrayPaddingHorizontalDp * 2
    return minOf(content, availableDp)
}

// ---- pure scope / sync logic (host-tested in FilmstripLogicTest) ----

internal data class FilmstripEntry(val pagerIndex: Int, val file: DriveFile)

/** Images in the current sequence only, pager order. Never re-queries. */
internal fun filmstripEntries(files: List<DriveFile>): List<FilmstripEntry> =
    files.mapIndexedNotNull { index, file ->
        if (MimeTypes.isImage(file.mimeType)) FilmstripEntry(index, file) else null
    }

/** Strip index for a pager page, or -1 when that page is not an image. */
internal fun filmstripIndexForPagerPage(entries: List<FilmstripEntry>, pagerPage: Int): Int =
    entries.indexOfFirst { it.pagerIndex == pagerPage }

internal fun filmstripVisible(
    settingEnabled: Boolean,
    chromeShown: Boolean,
    settledIsImage: Boolean,
    entryCount: Int,
    archivePreviewOpen: Boolean
): Boolean = settingEnabled && chromeShown && settledIsImage &&
    entryCount > 1 && !archivePreviewOpen

internal enum class FilmstripJump { NONE, ANIMATE, INSTANT }

/** Tap-current no-op, neighbour animates, far jump lands in one frame. */
internal fun filmstripJumpMode(fromPagerPage: Int, toPagerPage: Int): FilmstripJump =
    when (kotlin.math.abs(toPagerPage - fromPagerPage)) {
        0 -> FilmstripJump.NONE
        1 -> FilmstripJump.ANIMATE
        else -> FilmstripJump.INSTANT
    }

/** scrollToItem offset that centres a thumb of [itemPx] in [viewportPx]. */
internal fun filmstripCenterOffsetPx(viewportPx: Int, itemPx: Int): Int =
    if (viewportPx <= itemPx) 0 else -(viewportPx - itemPx) / 2

internal const val FILMSTRIP_TRAY_TAG = "imageFilmstripTray"
internal fun filmstripThumbTag(fileId: String): String = "imageFilmstripThumb-$fileId"

/**
 * Auto-centre driver, hoisted in PreviewScreen so its memory survives
 * the tray hiding with the chrome: hiding/showing keeps the hand-scrolled
 * place (same selection = no re-centre), a selection change while hidden
 * centres instantly on return, a selection change while visible animates
 * (instant under reduced motion), and first placement never slides.
 * Hand-scrolling the strip changes no selection, so nothing fights it
 * until the next image change re-centres (PC contract).
 */
@Composable
internal fun FilmstripAutoCenter(
    listState: LazyListState,
    selectedIndex: Int,
    selectedFileId: String?,
    visible: Boolean,
    thumbSize: Dp
) {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val thumbPx = with(density) { thumbSize.roundToPx() }
    // Key of the selection the strip was last centred on (file + thumb
    // size, so rotation re-centres and trash-to-neighbour re-centres
    // even when the numeric index stays the same).
    var centeredKey by remember { mutableStateOf<String?>(null) }
    var wasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex, selectedFileId, visible, thumbPx, reducedMotion) {
        if (!visible || selectedIndex < 0 || selectedFileId == null) {
            wasVisible = visible
            return@LaunchedEffect
        }
        val key = "$selectedFileId:$thumbPx"
        val animate = wasVisible && centeredKey != null && !reducedMotion
        wasVisible = true
        if (centeredKey == key) return@LaunchedEffect
        // Wait for the tray to lay out (first composition has no
        // viewport yet; the initial list index already placed the
        // selected thumb, this only centres it without a slide).
        val viewport = snapshotFlow { listState.layoutInfo.viewportSize.width }
            .first { it > 0 }
        val offset = filmstripCenterOffsetPx(viewport, thumbPx)
        if (animate) {
            listState.animateScrollToItem(selectedIndex, offset)
        } else {
            listState.scrollToItem(selectedIndex, offset)
        }
        centeredKey = key
    }
}

/**
 * The tray itself. Order in the bottom stack (bottom to top): this
 * strip, 8dp, icon toolbar, 8dp, zoom slider — the existing unit lifts
 * by [filmstripBottomInsetDp], nothing inside it changes.
 */
@Composable
internal fun ImageFilmstrip(
    entries: List<FilmstripEntry>,
    selectedIndex: Int,
    listState: LazyListState,
    isLandscape: Boolean,
    onSelect: (FilmstripEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val thumbDp = filmstripThumbDp(isLandscape)
    val trayHeight = filmstripTrayHeightDp(isLandscape).dp
    val stripLabel = stringResource(Res.string.preview_filmstrip)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = ImageChromeSideMargin)
            .padding(bottom = ImageChromeBottomMargin)
    ) {
        val availableDp = maxWidth.value.toInt()
        val trayWidth = filmstripTrayWidthDp(entries.size, thumbDp, availableDp).dp
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(trayWidth)
                .height(trayHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                )
                .semantics { contentDescription = stripLabel }
                .testTag(FILMSTRIP_TRAY_TAG)
        ) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(FilmstripSpacingDp.dp),
                contentPadding = PaddingValues(
                    horizontal = FilmstripTrayPaddingHorizontalDp.dp
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(
                    entries,
                    key = { _, entry -> entry.file.id },
                    contentType = { _, _ -> "filmstrip-thumb" }
                ) { index, entry ->
                    FilmstripThumb(
                        file = entry.file,
                        selected = index == selectedIndex,
                        thumbSize = thumbDp.dp,
                        trayHeight = trayHeight,
                        onClick = { onSelect(entry) }
                    )
                }
            }
        }
    }
}

/**
 * One strip cell: fixed square, crop, 8dp corners, current = 2dp primary
 * border inside the bounds, no label/pill/badge. The clickable fills the
 * tray height so the landscape 44dp thumb still has a 44x56dp target.
 * Missing thumbnail = placeholder cell, still tappable, fills in live
 * when the thumbnail worker produces it.
 */
@Composable
private fun FilmstripThumb(
    file: DriveFile,
    selected: Boolean,
    thumbSize: Dp,
    trayHeight: Dp,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val thumbPx = with(density) { thumbSize.roundToPx() }
    var failed by remember(file.id) { mutableStateOf(false) }
    var revision by remember(file.id) { mutableStateOf(0L) }
    LaunchedEffect(file.id) {
        ThumbnailChangeNotifier.eventsFor(file.id).collect { change ->
            if (change.fileId == file.id) {
                failed = false
                revision++
            }
        }
    }
    Box(
        modifier = Modifier
            .width(thumbSize)
            .height(trayHeight)
            .semantics {
                contentDescription = file.name
                this.selected = selected
            }
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(filmstripThumbTag(file.id)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(thumbSize)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(
                    if (selected) {
                        Modifier.border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp)
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(thumbSize / 2)
            )
            if (!failed && (file.hasLocalCopy || file.hasRemoteCopy)) {
                val request = remember(file.id, revision, thumbPx) {
                    ImageRequest.Builder(context)
                        .data(ThumbnailModel(file.id, revision))
                        // Decode at cell size, never the 512dp store
                        // bitmap and never the original file.
                        .size(thumbPx, thumbPx)
                        .crossfade(false)
                        // The loader keyer drops revision; key the
                        // memory cache by revision here (strip only)
                        // so a late-generated thumb replaces the
                        // placeholder instead of serving the failure.
                        .memoryCacheKey(thumbnailCacheKey(file.id, revision))
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (selected) {
                // Border above the picture as well as the placeholder:
                // redrawn last so a loaded thumb cannot cover it.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp)
                        )
                )
            }
        }
    }
}
