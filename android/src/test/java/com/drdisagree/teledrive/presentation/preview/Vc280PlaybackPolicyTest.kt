package com.drdisagree.teledrive.presentation.preview

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 PLAYBACK: resume-where-left-off policy (audio + video share
 * [PlaybackResumeStore]) and the honest undecodable-video verdict
 * (Note 53: never black screen / audio-only for a video this device
 * cannot decode). Pure decisions; the player wiring is proven by the
 * existing instrumented player suites plus compile.
 */
class Vc280PlaybackPolicyTest {

    // ---- resume: keep -------------------------------------------------

    @Test
    fun `mid-file position is kept for long video and song`() {
        assertTrue(PlaybackResumePolicy.keep(30 * 60_000L, 60 * 60_000L))
        assertTrue(PlaybackResumePolicy.keep(90_000L, 240_000L))
    }

    @Test
    fun `short file mid position is kept`() {
        // Upstream drops everything under 60 s; a 40 s clip stopped at
        // 20 s still resumes here.
        assertTrue(PlaybackResumePolicy.keep(20_000L, 40_000L))
    }

    @Test
    fun `unknown duration keeps a real position`() {
        // Streaming before READY reports TIME_UNSET / 0; that must not
        // erase a checkpoint.
        assertTrue(PlaybackResumePolicy.keep(120_000L, 0L))
        assertTrue(PlaybackResumePolicy.keep(120_000L, Long.MIN_VALUE + 1))
    }

    // ---- resume: clear ------------------------------------------------

    @Test
    fun `position under five seconds clears`() {
        assertFalse(PlaybackResumePolicy.keep(0L, 240_000L))
        assertFalse(PlaybackResumePolicy.keep(4_999L, 240_000L))
        assertTrue(PlaybackResumePolicy.keep(5_000L, 240_000L))
    }

    @Test
    fun `near end clears at ninety five percent`() {
        val duration = 60 * 60_000L
        assertTrue(PlaybackResumePolicy.keep((duration * 0.94).toLong(), duration))
        assertFalse(PlaybackResumePolicy.keep((duration * 0.95).toLong(), duration))
        assertFalse(PlaybackResumePolicy.keep(duration - 1, duration))
        assertFalse(PlaybackResumePolicy.keep(duration, duration))
    }

    @Test
    fun `near end clears inside completion margin on short files`() {
        // 40 s clip: 95% is 38 s, the 2.5 s margin bites at 37.5 s.
        assertTrue(PlaybackResumePolicy.keep(37_499L, 40_000L))
        assertFalse(PlaybackResumePolicy.keep(37_500L, 40_000L))
    }

    @Test
    fun `negative position clears`() {
        assertFalse(PlaybackResumePolicy.keep(-1L, 240_000L))
    }

    // ---- resume: target on reopen -------------------------------------

    @Test
    fun `resume target is the saved position when worth resuming`() {
        assertEquals(90_000L, PlaybackResumePolicy.resumeTarget(90_000L, 240_000L))
        assertEquals(90_000L, PlaybackResumePolicy.resumeTarget(90_000L, 0L))
    }

    @Test
    fun `resume target is start for stale or finished checkpoints`() {
        assertEquals(0L, PlaybackResumePolicy.resumeTarget(0L, 240_000L))
        assertEquals(0L, PlaybackResumePolicy.resumeTarget(3_000L, 240_000L))
        assertEquals(0L, PlaybackResumePolicy.resumeTarget(239_000L, 240_000L))
        assertEquals(0L, PlaybackResumePolicy.resumeTarget(300_000L, 240_000L))
    }

    // ---- undecodable verdict ------------------------------------------

    @Test
    fun `decoder and container error codes are undecodable`() {
        val codes = listOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        )
        codes.forEach { code ->
            assertTrue("code=$code", PlaybackFailurePolicy.isUndecodableErrorCode(code))
        }
    }

    @Test
    fun `network and io error codes are not undecodable`() {
        val codes = listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_UNSPECIFIED
        )
        codes.forEach { code ->
            assertFalse("code=$code", PlaybackFailurePolicy.isUndecodableErrorCode(code))
        }
    }

    @Test
    fun `unsupported video track is undecodable even when audio plays`() {
        // The Note 53 shape: video track present, no decoder supports
        // it, audio track fine -> honest error, not audio-only black.
        assertTrue(
            PlaybackFailurePolicy.videoTrackUndecodable(
                audioOnly = false, hasVideoTrack = true, videoTrackSupported = false
            )
        )
    }

    @Test
    fun `supported video, audio-only and no-video-track are not undecodable`() {
        assertFalse(
            PlaybackFailurePolicy.videoTrackUndecodable(
                audioOnly = false, hasVideoTrack = true, videoTrackSupported = true
            )
        )
        assertFalse(
            PlaybackFailurePolicy.videoTrackUndecodable(
                audioOnly = true, hasVideoTrack = true, videoTrackSupported = false
            )
        )
        assertFalse(
            PlaybackFailurePolicy.videoTrackUndecodable(
                audioOnly = false, hasVideoTrack = false, videoTrackSupported = false
            )
        )
    }

    // ---- error surface actions ----------------------------------------

    @Test
    fun `failure surface always offers retry and download, open-other when wired`() {
        val withOther = PlaybackFailurePolicy.actions(openOtherAvailable = true)
        assertEquals(
            listOf(
                PlaybackFailureAction.RETRY,
                PlaybackFailureAction.DOWNLOAD,
                PlaybackFailureAction.OPEN_OTHER
            ),
            withOther
        )
        val withoutOther = PlaybackFailurePolicy.actions(openOtherAvailable = false)
        assertEquals(
            listOf(PlaybackFailureAction.RETRY, PlaybackFailureAction.DOWNLOAD),
            withoutOther
        )
    }
}
