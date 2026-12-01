package com.drdisagree.teledrive.domain.model

/**
 * vc189 Note 46: the sort keys for the Gallery Albums tab.
 *
 * Albums-scoped on purpose: [ITEM_COUNT] is an album-level key (the count
 * shown on the album tile) and must not pollute [FileSortField], whose keys
 * are applied to individual files. The other four keys mirror the applicable
 * file fields; the file-level TYPE and BACKUP_STATUS stay excluded because an
 * album has neither a single type nor a single backup status.
 *
 * Semantics against [MediaAlbum]:
 * - [NAME] — album name, case-insensitive.
 * - [SIZE] — the album's total bytes ([MediaAlbum.totalBytes]).
 * - [DATE_MODIFIED] — the album's latest file modification
 *   ([MediaAlbum.latestAt]).
 * - [DATE_ADDED] — the album's latest file addition
 *   ([MediaAlbum.latestAddedAt]).
 * - [ITEM_COUNT] — the item count displayed on the tile
 *   ([MediaAlbum.itemCount], the IMAGE+VIDEO+AUDIO total; the albums model
 *   carries this one count, so every Gallery tab sorts by it consistently).
 */
enum class AlbumSortField {
    NAME,
    SIZE,
    DATE_MODIFIED,
    DATE_ADDED,
    ITEM_COUNT;

    companion object {
        /**
         * The album key a stored file-level gallery sort corresponds to, used
         * to seed the albums sort from the pre-Note-46 shared gallery sort.
         * File-only fields (TYPE, BACKUP_STATUS, DURATION) have no album
         * meaning and fall back to [DATE_MODIFIED], the gallery default.
         */
        fun fromFileSortField(field: FileSortField): AlbumSortField = when (field) {
            FileSortField.NAME -> NAME
            FileSortField.SIZE -> SIZE
            FileSortField.DATE_MODIFIED -> DATE_MODIFIED
            FileSortField.DATE_ADDED -> DATE_ADDED
            FileSortField.TYPE,
            FileSortField.BACKUP_STATUS,
            FileSortField.DURATION -> DATE_MODIFIED
        }
    }
}
