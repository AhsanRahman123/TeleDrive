package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.domain.model.FileCategory

/**
 * vc190 Note 3: the container is the ground truth; the name and the declared
 * MIME are only hints. Classification everywhere else in the app is a pure
 * function of the MIME string ([FileCategory.fromMimeType]), and the MP4
 * container family is the one place that function cannot be trusted: the
 * same container is stamped `audio/mp4` when the file is named `.m4a`
 * (see the MimeTypes extension table) even when it carries a full video
 * track — which is how Instagram reels named `*.m4a` landed in the Gallery
 * Audio tab.
 *
 * This is the single correction seam. Given the MIME a file was about to be
 * stamped with and the probed [MediaInfo.hasVideoTrack] fact, it returns
 * the (mimeType, category) pair to actually store:
 *
 * - probed video track + an MP4-family audio MIME -> `video/mp4` / VIDEO.
 *   The MIME must flip together with the category: FileMapper re-derives
 *   the domain category from the stored MIME on every read, so flipping
 *   only the category column would silently revert.
 * - anything else -> the stamped pair, unchanged. A probe that found no
 *   video track leaves genuine `.m4a`/`.mp3` audio exactly as stamped, and
 *   an unavailable probe (`hasVideoTrack == null`) never guesses.
 *
 * Non-MP4 audio MIMEs (mp3, ogg, flac, …) are deliberately not flipped even
 * if a probe reported a video track: those containers cannot carry one, so
 * the report cannot be trusted enough to invent a video MIME for an unknown
 * container.
 */
object MediaClassification {

    /** Audio MIMEs whose container is MP4 — the family where name/MIME can lie. */
    private val MP4_AUDIO_MIME_TYPES = setOf("audio/mp4", "audio/mpeg4", "audio/x-m4a")

    const val VIDEO_MP4_MIME_TYPE = "video/mp4"

    fun correct(stampedMimeType: String, hasVideoTrack: Boolean?): Pair<String, FileCategory> {
        val stampedCategory = FileCategory.fromMimeType(stampedMimeType)
        if (hasVideoTrack == true &&
            stampedCategory == FileCategory.AUDIO &&
            stampedMimeType.lowercase() in MP4_AUDIO_MIME_TYPES
        ) {
            return VIDEO_MP4_MIME_TYPE to FileCategory.VIDEO
        }
        return stampedMimeType to stampedCategory
    }
}
