package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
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

@Composable
fun FolderRow(
    folder: DriveFolder,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    showFavorite: Boolean = true,
    showAvailableOffline: Boolean = true,
    onLongClick: () -> Unit = {},
    showSelectionCheckbox: Boolean = true,
    onToggleSelection: (() -> Unit)? = null,
    prominentSelectionCheckbox: Boolean = false,
    selectionMode: Boolean = false,
    /** vc241: 1-based position in the visible mixed folder+file listing. */
    number: Int
) {
    val compact = LocalCompactLayout.current
    val showPills = LocalShowThumbnailPills.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else Color.Transparent
            )
            .semantics { if (selected) this.selected = true }
            .combinedClickable(
                onLongClickLabel = stringResource(Res.string.common_select),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(
                // vc280 Note 86: same breathing padding as file rows;
                // Compact density unchanged.
                horizontal = if (compact) space.md
                else FileRowSpecs.List.horizontalPaddingDp.dp,
                vertical = if (compact) space.xs
                else FileRowSpecs.List.verticalPaddingDp.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showSelectionCheckbox && (selectionMode || selected)) {
            SelectionCheckbox(
                checked = selected,
                onClick = onToggleSelection ?: onClick,
                highContrast = prominentSelectionCheckbox,
                modifier = Modifier.padding(end = space.xs)
            )
        }
        Box(
            modifier = Modifier
                .size(
                    if (compact) 38.dp
                    else UiBreathing.FolderIconBoxDp.dp
                )
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(
                    if (compact) 24.dp else UiBreathing.FolderIconDp.dp
                )
            )
            // vc241 corner map: pill bottom-left (reserving the badge
            // footprint), badge bottom-right when the pill is present —
            // or top-right in this 38/56dp slot when a long number
            // would otherwise shrink below readable (selection lives
            // outside this box, so TopEnd is free here).
            val slotDp = if (compact) 38f
            else UiBreathing.FolderIconBoxDp.toFloat()
            val (badgeAtTopEnd, pillReserved) = folderBadgePlacement(
                number = number,
                tileDp = slotDp,
                tileWidthDp = slotDp,
                badgeFootprintDp = if (compact) 16f else 18f,
                badgePresent = folder.downloadState != FolderDownloadState.NONE,
                showPills = showPills,
                topEndFree = true
            )
            NumberPillOverlay(
                number = number,
                kindLabel = "Folder",
                tileDp = slotDp,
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
                    .padding(2.dp),
                size = if (compact) 14.dp else 16.dp
            )
        }
        Spacer(
            Modifier.width(
                if (compact) 10.dp
                else FileRowSpecs.List.thumbnailSpacerDp.dp
            )
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = folder.contentsLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (folder.isFavorite && showFavorite) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = stringResource(Res.string.common_content_description_favorite),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.tertiary
            )
        }
        if (folder.isAvailableOffline && showAvailableOffline) {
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
}
