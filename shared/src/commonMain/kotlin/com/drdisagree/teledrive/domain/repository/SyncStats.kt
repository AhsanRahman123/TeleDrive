package com.drdisagree.teledrive.domain.repository

data class SyncStats(
    val inserted: Int,
    val updated: Int,
    val detachedFromRemote: Int,
    /** Encrypted files skipped because the key backup is not restored yet. */
    val lockedFiles: Int = 0,
    /**
     * vc257: true only when the scan provably reached the end of the
     * channel. A paused, capped or incremental scan is partial and
     * must never be read as "the local index is current".
     */
    val complete: Boolean = true
)
