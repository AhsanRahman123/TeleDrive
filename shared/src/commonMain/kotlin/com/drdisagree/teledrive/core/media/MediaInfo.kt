package com.drdisagree.teledrive.core.media

data class MediaInfo(
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    /**
     * vc190 Note 3: whether the container actually carries a video track, as
     * probed from the file itself (Android: MediaMetadataRetriever
     * METADATA_KEY_HAS_VIDEO). `null` means the probe could not answer (no
     * extractor support, unreadable file) — callers must treat that as
     * "unknown" and keep the name/MIME-derived classification, never guess.
     */
    val hasVideoTrack: Boolean? = null
)
