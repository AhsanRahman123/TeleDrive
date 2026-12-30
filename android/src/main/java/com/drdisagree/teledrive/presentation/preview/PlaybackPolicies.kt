package com.drdisagree.teledrive.presentation.preview

import androidx.media3.common.PlaybackException

/**
 * vc280 PLAYBACK: the resume-where-left-off decision, shared by the
 * full player, the alternate audio player, background advance, the
 * island and the media notification — they all read/write the one
 * [PlaybackResumeStore] checkpoint for a file and drive the one
 * ExoPlayer instance, so their positions cannot disagree.
 *
 * Rules (upstream 1.8.0 playback_positions, fitted to this app):
 * a checkpoint under [MIN_POSITION_MS] is not worth resuming, and a
 * checkpoint at/after [FINISHED_FRACTION] of the duration — or inside
 * the last [COMPLETION_MARGIN_MS] on short files — counts as
 * finished and clears, so reopening starts from the beginning.
 * Unlike upstream there is no minimum-duration floor: a short clip
 * stopped halfway still resumes. An unknown duration (streaming
 * before READY) never erases a real checkpoint.
 */
internal object PlaybackResumePolicy {
    const val MIN_POSITION_MS = 5_000L
    const val COMPLETION_MARGIN_MS = 2_500L
    const val FINISHED_FRACTION = 0.95

    /** True when [positionMs] should be stored as the resume point. */
    fun keep(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs < MIN_POSITION_MS) return false
        if (durationMs <= 0L) return true
        if (positionMs >= durationMs) return false
        if (positionMs >= durationMs * FINISHED_FRACTION) return false
        if (positionMs >= durationMs - COMPLETION_MARGIN_MS) return false
        return true
    }

    /** Where playback starts on reopen: the checkpoint, or 0. */
    fun resumeTarget(savedPositionMs: Long, durationMs: Long): Long =
        if (keep(savedPositionMs, durationMs)) savedPositionMs else 0L
}

/** Actions the honest playback-failure surface offers, in order. */
internal enum class PlaybackFailureAction { RETRY, DOWNLOAD, OPEN_OTHER }

/**
 * vc280 PLAYBACK / Note 53: which failures mean "this device cannot
 * decode this video" — shown as the honest codec error with
 * Retry / Download / Open-with actions — instead of a black screen
 * or audio-only playback. Mirrors upstream 1.7.0 (unsupported video
 * track and container/decoder error codes), plus the
 * exceeds-capabilities code upstream leaves to the generic surface.
 */
internal object PlaybackFailurePolicy {

    fun isUndecodableErrorCode(errorCode: Int): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> true
        else -> false
    }

    /**
     * A video whose video track no renderer supports would otherwise
     * play audio over black. Audio content, a supported video track,
     * and a file with no video track at all are not this failure.
     */
    fun videoTrackUndecodable(
        audioOnly: Boolean,
        hasVideoTrack: Boolean,
        videoTrackSupported: Boolean
    ): Boolean = !audioOnly && hasVideoTrack && !videoTrackSupported

    /** Retry and Download always; Open-with only when a local copy exists. */
    fun actions(openOtherAvailable: Boolean): List<PlaybackFailureAction> =
        if (openOtherAvailable) {
            listOf(
                PlaybackFailureAction.RETRY,
                PlaybackFailureAction.DOWNLOAD,
                PlaybackFailureAction.OPEN_OTHER
            )
        } else {
            listOf(PlaybackFailureAction.RETRY, PlaybackFailureAction.DOWNLOAD)
        }
}
