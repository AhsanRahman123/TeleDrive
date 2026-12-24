package com.drdisagree.teledrive.presentation.preview

/**
 * Bounded cannot-play for Android audio (2026-12-24, LIFE
 * recordings parity with PC): ExoPlayer reports real errors,
 * but a stream that buffers forever without an error left
 * Loading with no bound and no Retry. Buffering with no
 * position advance for [AUDIO_BUFFERING_CAP_MS] — however the
 * buffering flag flickers — is a failed load; the existing
 * error surface with Retry takes over. A position advance
 * resets the clock; the user's pause never fails.
 */
internal const val AUDIO_BUFFERING_CAP_MS = 45_000L

internal class AudioBufferingWatchdog(
    private val capMs: Long = AUDIO_BUFFERING_CAP_MS
) {
    private var bufferingSinceMs: Long? = null
    private var lastPositionMs: Long = Long.MIN_VALUE

    /**
     * Feed one poll; true when the load must fail now.
     * [buffering] is the player's buffering state,
     * [playWhenReady] the user's intent, [positionMs] the
     * current position, [nowMs] a monotonic clock.
     */
    fun poll(
        buffering: Boolean,
        playing: Boolean,
        playWhenReady: Boolean,
        positionMs: Long,
        nowMs: Long
    ): Boolean {
        if (positionMs > lastPositionMs + 250L) {
            lastPositionMs = positionMs
            bufferingSinceMs = null
        } else if (lastPositionMs == Long.MIN_VALUE) {
            lastPositionMs = positionMs
        }
        if (playing) {
            bufferingSinceMs = null
            return false
        }
        if (!buffering || !playWhenReady) {
            // A buffering-flag flicker without playing or a
            // position advance does not reset the clock.
            return false
        }
        val since = bufferingSinceMs ?: nowMs.also {
            bufferingSinceMs = it
        }
        return nowMs - since >= capMs
    }
}
