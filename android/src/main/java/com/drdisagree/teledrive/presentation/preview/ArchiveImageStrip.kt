package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy

/**
 * vc278 Note 72: the image thumbnail strip ("image glass") inside the
 * archive viewer. The setting was ON yet the archive image view had
 * no strip at all — [filmstripVisible] explicitly excluded the
 * archive overlay. This strip renders the pager's image entries with
 * real generated thumbnails (the same local archive thumb source the
 * listing rows use), selected ring on the current image, tap to jump.
 * Pure scope rule below is host-testable.
 */

/** Pager positions that are image entries, in pager order. */
internal fun archiveImageStripPositions(
    pagerIndices: List<Int>,
    entryNames: List<String>
): List<Int> = pagerIndices.mapIndexedNotNull { position, entryIndex ->
    val name = entryNames.getOrNull(entryIndex) ?: return@mapIndexedNotNull null
    if (ArchiveEntryThumbnailPolicy.isImageEntryName(name)) position else null
}

/** Strip shows only for an image preview with the setting on and 2+ images. */
internal fun archiveImageStripVisible(
    settingEnabled: Boolean,
    previewIsImage: Boolean,
    imageCount: Int
): Boolean = settingEnabled && previewIsImage && imageCount > 1

@Composable
internal fun ArchiveImageStrip(
    listing: List<ArchiveEntry>,
    pagerIndices: List<Int>,
    pagerPosition: Int,
    source: LocalArchiveThumbSource,
    onSelectPosition: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    ArchiveImageStripRow(listing, pagerIndices, pagerPosition, onSelectPosition, modifier) { entry, entryIndex ->
        if (localArchiveThumbEligible(entry.name, entry.sizeBytes)) {
            LocalArchiveEntryThumbnail(
                source = source,
                entryIndex = entryIndex,
                entryName = entry.name,
                sizeBytes = entry.sizeBytes,
                compressedBytes = entry.compressedBytes,
                modifiedAtMillis = entry.modifiedAtMillis,
                placeholder = { ArchiveStripPlaceholder(entry.name) }
            )
        } else {
            ArchiveStripPlaceholder(entry.name)
        }
    }
}

@Composable
internal fun ArchiveStripPlaceholder(entryName: String) {
    Text(
        text = entryName.substringAfterLast('.', "").uppercase().take(4),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Shared strip row; [thumb] renders one entry's real thumbnail. */
@Composable
internal fun ArchiveImageStripRow(
    listing: List<ArchiveEntry>,
    pagerIndices: List<Int>,
    pagerPosition: Int,
    onSelectPosition: (Int) -> Unit,
    modifier: Modifier = Modifier,
    thumb: @Composable (entry: ArchiveEntry, entryIndex: Int) -> Unit
) {
    val positions = archiveImageStripPositions(pagerIndices, listing.map { it.name })
    if (positions.size <= 1) return
    val selectedStripIndex = positions.indexOf(pagerPosition)
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = selectedStripIndex.coerceAtLeast(0)
    )
    LaunchedEffect(selectedStripIndex) {
        if (selectedStripIndex >= 0) {
            listState.animateScrollToItem(selectedStripIndex)
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(vertical = 6.dp)
    ) {
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(positions, key = { _, position -> position }) { _, position ->
                val entryIndex = pagerIndices[position]
                val entry = listing[entryIndex]
                val selected = position == pagerPosition
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(8.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelectPosition(position) },
                    contentAlignment = Alignment.Center
                ) {
                    thumb(entry, entryIndex)
                }
            }
        }
    }
}
