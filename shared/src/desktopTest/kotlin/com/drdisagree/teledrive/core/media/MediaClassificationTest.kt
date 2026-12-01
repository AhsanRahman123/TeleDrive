package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc190 Note 3: the pure reclassification decision. The container probe is
 * the ground truth, the stamped MIME is a hint, and an unavailable probe
 * never guesses.
 */
class MediaClassificationTest {

    @Test
    fun `mp4-family audio with a video track becomes video`() {
        val (mime, category) = MediaClassification.correct("audio/mp4", hasVideoTrack = true)
        assertEquals("video/mp4", mime)
        assertEquals(FileCategory.VIDEO, category)
    }

    @Test
    fun `x-m4a alias with a video track becomes video`() {
        val (mime, category) = MediaClassification.correct("audio/x-m4a", hasVideoTrack = true)
        assertEquals("video/mp4", mime)
        assertEquals(FileCategory.VIDEO, category)
    }

    @Test
    fun `genuine m4a audio without a video track stays audio`() {
        val (mime, category) = MediaClassification.correct("audio/mp4", hasVideoTrack = false)
        assertEquals("audio/mp4", mime)
        assertEquals(FileCategory.AUDIO, category)
    }

    @Test
    fun `unavailable probe keeps the stamped classification`() {
        val (mime, category) = MediaClassification.correct("audio/mp4", hasVideoTrack = null)
        assertEquals("audio/mp4", mime)
        assertEquals(FileCategory.AUDIO, category)
    }

    @Test
    fun `mp3 audio is never flipped - its container cannot carry video`() {
        val (mime, category) = MediaClassification.correct("audio/mpeg", hasVideoTrack = true)
        assertEquals("audio/mpeg", mime)
        assertEquals(FileCategory.AUDIO, category)
    }

    @Test
    fun `non-audio stamps pass through untouched`() {
        assertEquals(
            "video/mp4" to FileCategory.VIDEO,
            MediaClassification.correct("video/mp4", hasVideoTrack = true)
        )
        assertEquals(
            "image/jpeg" to FileCategory.IMAGE,
            MediaClassification.correct("image/jpeg", hasVideoTrack = null)
        )
        assertEquals(
            "application/pdf" to FileCategory.DOCUMENT,
            MediaClassification.correct("application/pdf", hasVideoTrack = false)
        )
    }
}
