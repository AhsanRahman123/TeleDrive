package com.drdisagree.teledrive.presentation.preview

import androidx.media3.common.Player

/**
 * vc238 item 12 — Previous always works, on every player, through this
 * one shared seam.
 *
 * Diagnosis (Pranto's vc237 verdict): the host computed
 * `hasPreviousFile = page > 0 || repeatAll`, so on the first file the
 * Previous button was disabled and its whole pill segment dimmed to
 * 0.4 alpha — greyed and shadowed at 02:19 into the track, in build
 * after build. The same logic gated Arc video, stock, the Limusic
 * styles, archive and local routes, cover swipe and PiP.
 *
 * The rule now, identical everywhere:
 *  - position past [PREVIOUS_RESTART_THRESHOLD_MS] -> restart the
 *    current file, keeping the play state (playing keeps playing,
 *    paused stays paused);
 *  - playback ended -> restart and play;
 *  - at or under the threshold with a previous file in the scoped
 *    queue -> that file (shuffle history first, then linear, then
 *    repeat-all wrap to the last file);
 *  - at or under the threshold with nowhere to go (first file, no
 *    repeat-all, no shuffle history — also the single-file local and
 *    archive routes) -> restart the current file.
 *
 * Repeat-one is deliberately not an input to any decision here: it
 * must never block Previous. The engines (MediaPlayer for stock/Arc
 * video, AltAudioPlayer for Arc/Limusic audio) adapt their ExoPlayer
 * to [PreviousPlayer] and call [executePrevious]; the host callbacks
 * only ever navigate the queue. PiP and the parked mini-player route
 * through the same executor, so no surface can drift from the table.
 *
 * `hasPreviousFile` in the host/engine contracts now means exactly
 * "a previous FILE target exists" — it feeds this decision (and the
 * PiP offer), never the button's enabled state. Previous is always
 * enabled and full strength; Next may stay disabled at the last file,
 * with only its glyph dimmed and its segment at full strength.
 */

/** Past this position, Previous restarts the current file. */
internal const val PREVIOUS_RESTART_THRESHOLD_MS = 3_000L

internal enum class PreviousAction {
    /** Seek the current file to zero (play state per [executePrevious]). */
    RESTART_CURRENT,

    /** Navigate to the previous file in the scoped queue. */
    PREVIOUS_FILE
}

/**
 * The decision table, pure so the unit tests pin the exact function
 * every surface runs. [hasPreviousTarget] is the host's truth: a
 * previous file exists via shuffle history, linear step, or
 * repeat-all wrap ([previousQueueTarget] / the session history).
 */
internal fun previousAction(
    positionMs: Long,
    ended: Boolean,
    hasPreviousTarget: Boolean
): PreviousAction = when {
    ended -> PreviousAction.RESTART_CURRENT
    positionMs > PREVIOUS_RESTART_THRESHOLD_MS -> PreviousAction.RESTART_CURRENT
    hasPreviousTarget -> PreviousAction.PREVIOUS_FILE
    else -> PreviousAction.RESTART_CURRENT
}

/**
 * The slice of a player [executePrevious] needs. The engines adapt
 * their ExoPlayer; the unit tests drive a fake and assert the exact
 * effect sequence, so the seam under repair is the one under test.
 */
internal interface PreviousPlayer {
    val positionMs: Long
    val ended: Boolean
    fun seekToStart()
    fun play()
}

/**
 * Runs one Previous press. Restart keeps the play state: a playing
 * player is only seeked (it keeps playing), a paused player stays
 * paused, and an ended player seeks and plays. [clearResume] runs on
 * every restart so the resume store follows the restart — the old
 * position must never resurrect on reopen. A previous-file press
 * touches neither the player nor the resume store; navigation is the
 * host's [onPreviousFile].
 */
internal fun executePrevious(
    player: PreviousPlayer,
    hasPreviousTarget: Boolean,
    clearResume: () -> Unit,
    onPreviousFile: () -> Unit
): PreviousAction {
    val action = previousAction(player.positionMs, player.ended, hasPreviousTarget)
    when (action) {
        PreviousAction.RESTART_CURRENT -> {
            val wasEnded = player.ended
            player.seekToStart()
            if (wasEnded) player.play()
            clearResume()
        }
        PreviousAction.PREVIOUS_FILE -> onPreviousFile()
    }
    return action
}

/**
 * The previous file in a scoped queue of [count] files at [position]:
 * the shuffle-history top when it is a real, different file, else one
 * step back, else the repeat-all wrap to the last file, else null
 * (the engine restarts the current file instead). A stale history top
 * (the current file, or out of range after the queue changed) falls
 * back to the linear/repeat rule.
 */
internal fun previousQueueTarget(
    position: Int,
    count: Int,
    repeatAll: Boolean,
    shuffleHistoryTop: Int?
): Int? = when {
    count <= 0 -> null
    shuffleHistoryTop != null && shuffleHistoryTop in 0 until count &&
        shuffleHistoryTop != position -> shuffleHistoryTop
    position > 0 -> position - 1
    // Repeat-all wraps to the last file — with one file that is the
    // current file itself, which is a restart, not a navigation:
    // return null so the engine restarts in place (a pager animate
    // to the same page would leave the position untouched).
    repeatAll && count > 1 -> count - 1
    else -> null
}

/**
 * The next file in a scoped queue: the shuffle draw ([candidate] in
 * `[0, count - 1)`, shifted past the current file so a track is never
 * its own successor), else one step forward, else the repeat-all
 * wrap, else null — playback stops at the last file and Next may stay
 * disabled there (glyph-only dim). Shuffle with a single file falls
 * through to the repeat-all rule instead of drawing from an empty
 * range. Checker fix (mirror of Previous): repeat-all with ONE file
 * is not a wrap — target 0 is the current file, and a pager animate
 * to the same page restarts nothing, so Next was enabled and dead.
 * It returns null and the host's hasNextFile carries the same
 * count>1 term, so Next disables glyph-only like the last file.
 */
internal fun nextQueueTarget(
    position: Int,
    count: Int,
    shuffle: Boolean,
    repeatAll: Boolean,
    candidate: Int
): Int? = when {
    count <= 0 -> null
    shuffle && count > 1 -> if (candidate >= position) candidate + 1 else candidate
    position < count - 1 -> position + 1
    repeatAll && count > 1 -> 0
    else -> null
}

/** Adapts a media3 [Player] to the seam. Position/ended are read live
 *  at press time, never from a polled snapshot. */
internal fun exoPreviousPlayer(player: Player): PreviousPlayer =
    object : PreviousPlayer {
        override val positionMs: Long
            get() = player.currentPosition.coerceAtLeast(0L)
        override val ended: Boolean
            get() = player.playbackState == Player.STATE_ENDED
        override fun seekToStart() = player.seekTo(0L)
        override fun play() = player.play()
    }
