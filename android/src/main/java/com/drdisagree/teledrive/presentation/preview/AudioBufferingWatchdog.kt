package com.drdisagree.teledrive.presentation.preview

/**
 * Bounded cannot-play for Android audio (2026-12-24, LIFE
 * recordings parity with PC): ExoPlayer reports real errors,
 * but a stream that buffers forever without an error left
 * Loading with no bound and no Retry. Buffering with no
 * position advance for [AUDIO_BUFFERING_CAP_MS] — however the
 * buffering flag flickers — is a failed load; the existing
 * error surface with Retry takes over. A position advance
 * resets the clock; the user's pause never fails — and never
 * counts: pausing a loading song shifts the clock by the
 * paused span on resume (guardian HOLD 2026-12-24), so
 * resuming minutes later does not fail it instantly, while
 * buffering time already spent before the pause still does.
 */
internal const val AUDIO_BUFFERING_CAP_MS = 45_000L

internal class AudioBufferingWatchdog(
    private val capMs: Long = AUDIO_BUFFERING_CAP_MS
) {
    private var bufferingSinceMs: Long? = null
    private var pausedSinceMs: Long? = null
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
            pausedSinceMs = null
        } else if (lastPositionMs == Long.MIN_VALUE) {
            lastPositionMs = positionMs
        }
        if (playing) {
            bufferingSinceMs = null
            pausedSinceMs = null
            return false
        }
        if (!playWhenReady) {
            // User pause (guardian HOLD 2026-12-24): remember
            // when the hold began so the buffering clock can
            // shift by the whole paused span on resume. The
            // decision was already suppressed while paused;
            // the clock itself kept running, so a resume over
            // the cap later failed the song instantly.
            if (pausedSinceMs == null) pausedSinceMs = nowMs
            return false
        }
        pausedSinceMs?.let { pausedSince ->
            // Resume: shift the buffering start forward by the
            // paused span — paused time never counts, buffering
            // time before the pause still does.
            bufferingSinceMs = bufferingSinceMs?.plus(
                (nowMs - pausedSince).coerceAtLeast(0L)
            )
            pausedSinceMs = null
        }
        if (!buffering) {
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
