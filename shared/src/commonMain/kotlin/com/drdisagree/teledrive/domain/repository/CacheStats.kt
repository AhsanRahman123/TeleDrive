package com.drdisagree.teledrive.domain.repository

data class CacheStats(
    val thumbnailBytes: Long,
    val previewBytes: Long,
    val streamBytes: Long,
    val tempBytes: Long,
    val tdlibBytes: Long,
    /**
     * vc243: false until the first measured snapshot lands. The UI
     * shows "Measuring storage…" while false — the initial zeros are
     * never rendered as a measured fact (the vc242 0 B failure).
     */
    val measured: Boolean = false
) {
    /** Cache managed by Storage > Clear cache; thumbnail previews are independent. */
    val nonThumbnailBytes: Long
        get() = previewBytes + streamBytes + tempBytes + tdlibBytes

    /** Combined footprint for diagnostics and overall storage accounting. */
    val totalBytes: Long
        get() = thumbnailBytes + nonThumbnailBytes
}
