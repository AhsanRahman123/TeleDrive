package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection

/**
 * vc189 Note 46: the full Albums sort field set, in menu order. Every field
 * works in both directions; TYPE and BACKUP_STATUS stay excluded because
 * they are file-level fields with no album meaning.
 */
val ALBUM_SORT_FIELDS: List<AlbumSortField> = AlbumSortField.entries

/**
 * What choosing a field in the Albums sort menu selects: that field with the
 * direction already in effect — direction is changed only by the menu's
 * explicit Ascending/Descending items.
 */
fun albumSortFieldSelection(
    currentDirection: SortDirection,
    field: AlbumSortField
): Pair<AlbumSortField, SortDirection> = field to currentDirection

/**
 * What choosing a direction in the Albums sort menu selects: that direction
 * with the field already in effect.
 */
fun albumSortDirectionSelection(
    currentField: AlbumSortField,
    direction: SortDirection
): Pair<AlbumSortField, SortDirection> = currentField to direction

/**
 * The Albums comparator. This is the same layer the restricted pre-Note-46
 * comparator lived at: the albums flow sorts the repository's full album
 * list in memory (there is no albums paging), so ITEM_COUNT joins the other
 * keys here rather than as a UI-side resort.
 *
 * Tie-breaking is a stable, direction-independent secondary order — name
 * (case-insensitive), then folderId — so equal primary keys (notably equal
 * item counts) order identically in both directions and never reshuffle
 * between emissions.
 */
fun albumComparator(
    field: AlbumSortField,
    direction: SortDirection
): Comparator<MediaAlbum> {
    val ascending = when (field) {
        AlbumSortField.NAME ->
            compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() }
        AlbumSortField.SIZE -> compareBy<MediaAlbum> { it.totalBytes }
        AlbumSortField.DATE_MODIFIED -> compareBy<MediaAlbum> { it.latestAt }
        AlbumSortField.DATE_ADDED -> compareBy<MediaAlbum> { it.latestAddedAt }
        AlbumSortField.ITEM_COUNT -> compareBy<MediaAlbum> { it.itemCount }
    }
    val primary = if (direction == SortDirection.ASCENDING) ascending else ascending.reversed()
    return primary
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() }
        .thenBy { it.folderId.orEmpty() }
}

/** Sorts [albums] by [field]/[direction]; see [albumComparator]. */
fun sortAlbums(
    albums: List<MediaAlbum>,
    field: AlbumSortField,
    direction: SortDirection
): List<MediaAlbum> = albums.sortedWith(albumComparator(field, direction))
