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
    val measured: Boolean = false,
    /** vc244: when this snapshot was measured (epoch ms); 0 = never. */
    val measuredAt: Long = 0L,
    /**
     * vc244: true when part of a measured root could not be read, so the
     * figures are a floor, not the whole truth. The UI must say so
     * instead of presenting a partial count as exact.
     */
    val partial: Boolean = false,
    /**
     * vc263: clearable cache outside the piles (other-cache piles +
     * code cache), measured in the same pass as [totalOnPhoneBytes].
     * Settings must never show the piles figure alone beside
     * Android's total again.
     */
    val otherCacheBytes: Long = 0L,
    val codeCacheBytes: Long = 0L,
    /** vc263: piles + remainder + app itself; 0 until measured. */
    val totalOnPhoneBytes: Long = 0L
) {
    /** vc263: piles + other-cache + code-cache: all clearable cache. */
    val clearableCacheBytes: Long
        get() = totalBytes + otherCacheBytes + codeCacheBytes

    /** Cache managed by Storage > Clear cache; thumbnail previews are independent. */
    val nonThumbnailBytes: Long
        get() = previewBytes + streamBytes + tempBytes + tdlibBytes

    /** Combined footprint for diagnostics and overall storage accounting. */
    val totalBytes: Long
        get() = thumbnailBytes + nonThumbnailBytes
}
