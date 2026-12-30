package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.drdisagree.teledrive.presentation.components.SlimFilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.presentation.components.sortFieldLabelRes
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.files_sort_ascending
import com.drdisagree.teledrive.resources.files_sort_date_added
import com.drdisagree.teledrive.resources.files_sort_date_modified
import com.drdisagree.teledrive.resources.files_sort_descending
import com.drdisagree.teledrive.resources.files_sort_name
import com.drdisagree.teledrive.resources.files_sort_size
import com.drdisagree.teledrive.resources.gallery_sort_item_count
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The sort fields the Gallery advanced-filters panel offers: the same full
 * set the toolbar sort menu offers for media views. The Albums tab has no
 * advanced panel; it has its own menu ([AlbumSortMenu]) over the
 * albums-scoped [AlbumSortField] set.
 */
internal val GALLERY_PANEL_SORT_FIELDS: List<FileSortField> = FileSortField.entries

/** Label for an Albums sort field; the shared keys reuse the file sort labels. */
fun albumSortFieldLabelRes(field: AlbumSortField): StringResource =
    when (field) {
        AlbumSortField.NAME -> Res.string.files_sort_name
        AlbumSortField.SIZE -> Res.string.files_sort_size
        AlbumSortField.DATE_MODIFIED -> Res.string.files_sort_date_modified
        AlbumSortField.DATE_ADDED -> Res.string.files_sort_date_added
        AlbumSortField.ITEM_COUNT -> Res.string.gallery_sort_item_count
    }

/**
 * vc189 Note 46: the Albums tab sort menu — the five [ALBUM_SORT_FIELDS]
 * plus a visible Ascending/Descending choice, all in one dropdown.
 *
 * UI-cleanliness (the Note 46 condition): this menu adds NO element to the
 * Albums header row — it replaces the old restricted menu behind the same
 * single Sort icon button. Inside the menu every item is a standard
 * single-line DropdownMenuItem: the menu sizes to its widest item
 * ("Date modified" / "Descending" + a 24dp check slot), labels never wrap,
 * squeeze or truncate, and every row reserves the same 24dp leading slot
 * (check icon on the selected row, an empty slot of the same size on the
 * others), so all labels share one text start.
 * Choosing a field keeps the current direction and choosing a direction
 * keeps the current field (see [albumSortFieldSelection] /
 * [albumSortDirectionSelection]).
 */
@Composable
fun AlbumSortMenu(
    expanded: Boolean,
    current: AlbumSortField,
    direction: SortDirection,
    onDismiss: () -> Unit,
    onSelect: (AlbumSortField, SortDirection) -> Unit
) {
    // vc277 (Note 69): opaque menu — no list ghosting through it.
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp
    ) {
        ALBUM_SORT_FIELDS.forEach { field ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(albumSortFieldLabelRes(field)),
                        maxLines = 1
                    )
                },
                leadingIcon = {
                    if (field == current) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                    } else {
                        Box(Modifier.size(24.dp))
                    }
                },
                onClick = {
                    val (nextField, nextDirection) =
                        albumSortFieldSelection(direction, field)
                    onSelect(nextField, nextDirection)
                }
            )
        }
        HorizontalDivider()
        SortDirection.entries.forEach { candidate ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(
                            if (candidate == SortDirection.ASCENDING) {
                                Res.string.files_sort_ascending
                            } else {
                                Res.string.files_sort_descending
                            }
                        ),
                        maxLines = 1
                    )
                },
                leadingIcon = {
                    if (candidate == direction) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                    } else {
                        Box(Modifier.size(24.dp))
                    }
                },
                onClick = {
                    val (nextField, nextDirection) =
                        albumSortDirectionSelection(current, candidate)
                    onSelect(nextField, nextDirection)
                }
            )
        }
    }
}

/**
 * What choosing a field in the panel selects: that field with the direction
 * already in effect — direction is changed only by the direction chips.
 */
internal fun galleryPanelFieldSelection(
    currentDirection: SortDirection,
    field: FileSortField
): Pair<FileSortField, SortDirection> = field to currentDirection

/**
 * What choosing a direction in the panel selects: that direction with the
 * field already in effect.
 */
internal fun galleryPanelDirectionSelection(
    currentField: FileSortField,
    direction: SortDirection
): Pair<FileSortField, SortDirection> = currentField to direction

/**
 * Sort field + direction controls for Gallery's Advanced filters panel.
 * Drives the exact same state and persistence as the toolbar sort menu
 * (GalleryViewModel.setSort -> gallerySortField/gallerySortDirection), so
 * the two surfaces can never disagree.
 */
@Composable
fun GallerySortControls(
    sortField: FileSortField,
    sortDirection: SortDirection,
    onSortSelected: (FileSortField, SortDirection) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(space.sm)
    ) {
        Text(
            text = stringResource(Res.string.files_sort),
            style = MaterialTheme.typography.titleSmall
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(space.sm)
        ) {
            GALLERY_PANEL_SORT_FIELDS.forEach { field ->
                SlimFilterChip(
                    selected = field == sortField,
                    onClick = {
                        val (nextField, nextDirection) =
                            galleryPanelFieldSelection(sortDirection, field)
                        onSortSelected(nextField, nextDirection)
                    },
                    label = stringResource(sortFieldLabelRes(field))
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
            SlimFilterChip(
                selected = sortDirection == SortDirection.ASCENDING,
                onClick = {
                    val (nextField, nextDirection) =
                        galleryPanelDirectionSelection(sortField, SortDirection.ASCENDING)
                    onSortSelected(nextField, nextDirection)
                },
                label = stringResource(Res.string.files_sort_ascending)
            )
            SlimFilterChip(
                selected = sortDirection == SortDirection.DESCENDING,
                onClick = {
                    val (nextField, nextDirection) =
                        galleryPanelDirectionSelection(sortField, SortDirection.DESCENDING)
                    onSortSelected(nextField, nextDirection)
                },
                label = stringResource(Res.string.files_sort_descending)
            )
        }
    }
}
