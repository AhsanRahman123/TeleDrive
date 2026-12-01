package com.drdisagree.teledrive.domain.model

data class MediaAlbum(
    val folderId: String?,
    val name: String?,
    val itemCount: Int,
    val coverFileId: String?,
    val latestAt: Long,
    /**
     * vc189 Note 46: total bytes of the album's counted items, backing the
     * Albums SIZE sort. (Before Note 46 the SIZE key sorted by [itemCount];
     * that meaning now belongs to the dedicated ITEM_COUNT key.)
     */
    val totalBytes: Long = 0,
    /**
     * vc189 Note 46: when the album's most recently added item was added,
     * backing the Albums DATE_ADDED sort (distinct from [latestAt], the
     * latest modification).
     */
    val latestAddedAt: Long = 0,
    /**
     * vc189 Note 48: the cover item itself (the album's first item, the same
     * row [coverFileId] points at), resolved by the Gallery view model so the
     * album tile can render the cover through the shared FileThumbnail path
     * exactly like an item tile. Null when not resolved (previews/tests that
     * construct albums by hand); the tile then falls back to loading by
     * [coverFileId].
     */
    val coverFile: DriveFile? = null,
    /**
     * Parent-folder path, set only when another album in the same list carries
     * the same display name, so same-named folders in different places can be
     * told apart. Null means the name is unique in the list — nothing to show.
     */
    val locationLabel: String? = null
)
