package com.drdisagree.teledrive.data.local.entity

/** Projection backing the gallery album list; not a stored table. */
data class AlbumSummary(
    val folderId: String?,
    val name: String?,
    val itemCount: Int,
    val coverFileId: String?,
    val latestAt: Long,
    /** vc189 Note 46: SUM(sizeBytes) of the counted items; 0 for empty albums. */
    val totalBytes: Long = 0,
    /** vc189 Note 46: MAX(addedAt) of the counted items; folder creation time for empty albums. */
    val latestAddedAt: Long = 0
)
