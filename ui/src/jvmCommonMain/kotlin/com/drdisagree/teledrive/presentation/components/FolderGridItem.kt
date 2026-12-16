package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_content_description_available_offline
import com.drdisagree.teledrive.resources.common_content_description_favorite
import com.drdisagree.teledrive.resources.common_select
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderGridItem(
    folder: DriveFolder,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    showSelectionCheckbox: Boolean = true,
    onToggleSelection: (() -> Unit)? = null,
    prominentSelectionCheckbox: Boolean = false,
    selectionMode: Boolean = false,
    /** vc241: 1-based position in the visible mixed folder+file listing. */
    number: Int
) {
    val showPills = LocalShowThumbnailPills.current
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .semantics { if (selected) this.selected = true }
            .combinedClickable(
                onLongClickLabel = stringResource(Res.string.common_select),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            if (showSelectionCheckbox && (selectionMode || selected)) {
                SelectionCheckbox(
                    checked = selected,
                    onClick = onToggleSelection ?: onClick,
                    highContrast = prominentSelectionCheckbox,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                )
            }
            // vc241 corner map: number pill bottom-left (reserving the
            // badge footprint), selection top-right, downloaded badge
            // bottom-right when pill present — or top-right on a tiny
            // tile with a long number when selection is not shown.
            val selectionShown = showSelectionCheckbox && (selectionMode || selected)
            val (badgeAtTopEnd, pillReserved) = folderBadgePlacement(
                number = number,
                tileDp = minOf(maxWidth, maxHeight).value,
                tileWidthDp = maxWidth.value,
                badgeFootprintDp = 28f,
                badgePresent = folder.downloadState != FolderDownloadState.NONE,
                showPills = showPills,
                topEndFree = !selectionShown
            )
            NumberPillOverlay(
                number = number,
                kindLabel = "Folder",
                tileDp = minOf(maxWidth, maxHeight).value,
                tileWidthDp = maxWidth.value,
                realThumbnail = true,
                placeholderNumberOnly = false,
                reservedEndDp = pillReserved
            )
            FolderDownloadBadge(
                state = folder.downloadState,
                modifier = Modifier
                    .align(
                        when {
                            badgeAtTopEnd -> Alignment.TopEnd
                            showPills -> Alignment.BottomEnd
                            else -> Alignment.BottomStart
                        }
                    )
                    .padding(6.dp),
                size = 22.dp
            )
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = space.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (folder.isFavorite) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(Res.string.common_content_description_favorite),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (folder.isAvailableOffline) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.OfflinePin,
                        contentDescription = stringResource(
                            Res.string.common_content_description_available_offline
                        ),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Text(
                text = folder.contentsLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
