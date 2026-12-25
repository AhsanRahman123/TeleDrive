package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.album_not_in_folder
import com.drdisagree.teledrive.resources.item_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumCard(
    album: MediaAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onSelectionChange: ((Boolean) -> Unit)? = null,
    onLongClick: () -> Unit = {},
    /** vc241: 1-based position in the albums listing (own sequence). */
    number: Int,
    /** vc265: badge kind label. Albums keeps "Album" (locked ground);
     * audio folder cards pass null — no "N Album" badge on a folder. */
    kindLabel: String? = "Album"
) {
    val albumName = album.name ?: stringResource(Res.string.album_not_in_folder)
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            // combinedClickable, not clickable — the same contract as the Files
            // rows (FileListItem/FileGridItem) and the archive rows: a plain
            // clickable has no long-press handling, so the press that the
            // container's drag-select turned into a selection on long-press
            // ALSO fired onClick when the finger lifted, and that click
            // toggled the just-selected album back off. With a long-click
            // handler present, the long-press is absorbed here and no click
            // follows it.
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            AlbumCover(album = album, albumName = albumName)
            NumberPillOverlay(
                number = number,
                kindLabel = kindLabel,
                tileDp = minOf(maxWidth, maxHeight).value,
                tileWidthDp = maxWidth.value,
                realThumbnail = true,
                placeholderNumberOnly = false
            )
            if (selectionMode && album.folderId != null && onSelectionChange != null) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = onSelectionChange,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) {
            Text(
                text = albumName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pluralStringResource(Res.plurals.item_count, album.itemCount, album.itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            album.locationLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumListItem(
    album: MediaAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onSelectionChange: ((Boolean) -> Unit)? = null,
    onLongClick: () -> Unit = {},
    /** vc241: 1-based position in the albums listing (own sequence). */
    number: Int
) {
    val albumName = album.name ?: stringResource(Res.string.album_not_in_folder)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            // See AlbumCard: combinedClickable so a selection long-press is
            // not followed by a click on release.
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode && album.folderId != null && onSelectionChange != null) {
            Checkbox(
                checked = selected,
                onCheckedChange = onSelectionChange
            )
        }
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            AlbumCover(album = album, albumName = albumName)
            NumberPillOverlay(
                number = number,
                kindLabel = "Album",
                tileDp = 76f,
                realThumbnail = true,
                placeholderNumberOnly = false
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp)
        ) {
            Text(
                text = albumName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pluralStringResource(Res.plurals.item_count, album.itemCount, album.itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            album.locationLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * vc189 Note 48: the album cover is the album's first item, rendered through
 * the SAME FileThumbnail path as an item tile (same eligibility gates, same
 * on-demand generation via the thumbnail fetcher, same change-notifier
 * recovery), so a video cover shows its poster and an audio cover its
 * embedded art exactly as the item itself does. The cover-only
 * [AlbumCoverImage] loader remains only as the fallback for albums whose
 * cover row was not resolved (coverFile == null); a listed album always
 * has a cover item (Note 45), so the plain placeholder below is reached
 * only when there is no cover id at all.
 */
@Composable
private fun AlbumCover(album: MediaAlbum, albumName: String) {
    val coverFile = album.coverFile
    val coverFileId = album.coverFileId
    when {
        coverFile != null -> com.drdisagree.teledrive.presentation.components.FileThumbnail(
            file = coverFile,
            modifier = Modifier.fillMaxSize(),
            contentDescription = albumName,
            // vc222: an album card is not a file — never badge it with its
            // cover file's downloaded state.
            showDownloadedBadge = false,
            showDurationBadge = false,
            // The album's own listing pill is drawn by the card; the
            // cover file itself is not a listing item here.
            number = null
        )
        coverFileId != null -> AlbumCoverImage(coverFileId = coverFileId, albumName = albumName)
        else -> Icon(
            imageVector = Icons.Outlined.PhotoLibrary,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Album cover that recovers when its thumbnail arrives later: subscribes to
 * thumbnail change events and bumps the Coil model revision (the desktop
 * keyer is revision-aware), mirroring FileThumbnail's behaviour.
 */
@Composable
private fun AlbumCoverImage(coverFileId: String, albumName: String) {
    var revision by remember(coverFileId) { mutableStateOf(0L) }
    var failed by remember(coverFileId) { mutableStateOf(false) }
    LaunchedEffect(coverFileId) {
        com.drdisagree.teledrive.core.media.ThumbnailChangeNotifier.eventsFor(coverFileId)
            .collect { change ->
                if (change.fileId == coverFileId) {
                    failed = false
                    revision++
                }
            }
    }
    if (!failed) {
        AsyncImage(
            model = ThumbnailModel(coverFileId, revision),
            contentDescription = albumName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onError = { failed = true }
        )
    } else {
        Icon(
            imageVector = Icons.Outlined.PhotoLibrary,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
