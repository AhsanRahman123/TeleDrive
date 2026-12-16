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
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_content_description_available_offline
import com.drdisagree.teledrive.resources.common_content_description_favorite
import com.drdisagree.teledrive.resources.common_select
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridItem(
    file: DriveFile,
    selected: Boolean,
    showFavorite: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    location: String? = null,
    showSelectionCheckbox: Boolean = true,
    onToggleSelection: (() -> Unit)? = null,
    prominentSelectionCheckbox: Boolean = false,
    selectionMode: Boolean = false,
    number: Int
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .combinedClickable(
                onLongClickLabel = stringResource(Res.string.common_select),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .then(if (compact) Modifier.semantics { tileRole() } else Modifier)
    ) {
        BoxWithConstraints {
            FileThumbnail(
                file = file,
                number = number,
                // Corner map inputs: this tile's BackupStateBadge owns
                // BottomEnd and the selection checkbox owns TopEnd, so
                // duration/downloaded/pill/offline yield or move.
                backupBadgePresent = file.backupState != BackupState.BACKED_UP,
                selectionPresent = showSelectionCheckbox && (selectionMode || selected),
                contentDescription = if (compact) file.name else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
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
            if (file.backupState != BackupState.BACKED_UP) {
                // Size/padding follow the corner map's footprint rule
                // (shrinks under 80dp tiles, see backupBadgeFootprintDp).
                BackupStateBadge(
                    file = file,
                    sizeDp = backupBadgeSizeDp(maxWidth.value),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(backupBadgePaddingDp(maxWidth.value).dp)
                        .alpha(BADGE_ALPHA)
                )
            }
        }
        if (!compact || location != null) {
            Column(modifier = Modifier.padding(horizontal = space.sm, vertical = 6.dp)) {
                if (!compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = file.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (file.isFavorite && showFavorite) {
                            Spacer(Modifier.width(space.xs))
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = stringResource(
                                    Res.string.common_content_description_favorite
                                ),
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (file.isAvailableOffline) {
                            Spacer(Modifier.width(space.xs))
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
                        text = Formatters.bytes(file.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                location?.takeIf { it.isNotBlank() }?.let { path ->
                    Text(
                        text = path,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private const val BADGE_ALPHA = 0.6f
