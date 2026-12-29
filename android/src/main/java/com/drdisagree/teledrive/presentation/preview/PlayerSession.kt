package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val DEFAULT_SUBTITLE_VERTICAL_POSITION = 0.88f
const val DEFAULT_SUBTITLE_HIT_WIDTH_FRACTION = 0.62f

@Stable
class PlayerSession {
    var speed by mutableFloatStateOf(1f)
    var subtitleAppearance by mutableStateOf(SubtitleAppearance())
    var resizeMode by mutableStateOf(PlayerResizeMode.FIT)
    var seekStepSeconds by mutableIntStateOf(10)

    /**
     * vc278 Note 20: shuffle/repeat-all write through to persisted
     * preferences the moment they change, so navigating away,
     * reopening the player or restarting the app never silently
     * turns them off. Hosts seed the initial values from prefs and
     * install this callback; null (fakes/local) keeps session-only.
     */
    var onPlaybackModesChanged: ((shuffle: Boolean, repeatAll: Boolean) -> Unit)? =
        null

    private val shuffleState = mutableStateOf(false)
    var shuffle: Boolean
        get() = shuffleState.value
        set(value) {
            if (shuffleState.value == value) return
            shuffleState.value = value
            onPlaybackModesChanged?.invoke(value, repeatAll)
        }
    private val repeatAllState = mutableStateOf(false)
    var repeatAll: Boolean
        get() = repeatAllState.value
        set(value) {
            if (repeatAllState.value == value) return
            repeatAllState.value = value
            onPlaybackModesChanged?.invoke(shuffle, value)
        }

    /** Seeds persisted modes without firing the write-through. */
    fun seedPlaybackModes(shuffle: Boolean, repeatAll: Boolean) {
        shuffleState.value = shuffle
        repeatAllState.value = repeatAll
    }
    var sleepTimerDeadlineMillis by mutableLongStateOf(0L)

    // vc235 Arc video player: session-held like the fields above. Mirror
    // flips the picture horizontally, the AB points are positions in
    // ms (-1 = unset), and endOfVideoTimer stops at the end instead
    // of advancing the queue. (vc239: the night-dim state is removed
    // entirely; it was session-only, never persisted, so no upgrade
    // can resurrect a dimmed picture.)
    var mirror by mutableStateOf(false)
    var abRepeatA by mutableLongStateOf(-1L)
    var abRepeatB by mutableLongStateOf(-1L)
    var endOfVideoTimer by mutableStateOf(false)

    // vc238 item 10: the sleep-timer preset last armed (minutes, 0 =
    // none/custom) so the timer radio remembers it; and the file the
    // per-file Arc state (AB points, end-of-video timer) belongs to, so
    // switching files resets those points while rotation (same file,
    // configChanges) keeps them — mirror included.
    var sleepTimerPresetMinutes by mutableIntStateOf(0)
    var arcStateFileId by mutableStateOf<String?>(null)

    // VLC-style manual scale preset: an exact picture size calculated from the stage,
    // picked from a list — the replacement for the removed pinch zoom. Session-held
    // like the resize mode; reset to Best fit on track change.
    var videoScale by mutableStateOf(VideoScalePreset.BEST_FIT)

    fun resetVideoScale() {
        videoScale = VideoScalePreset.BEST_FIT
    }

    /**
     * vc241: a parked playback carries the session it was armed in;
     * reopening the full player creates a fresh session, so the
     * timer/AB state is copied across on reclaim. Without this the
     * countdown and AB points would vanish from the reopened UI —
     * impossible to see or cancel — and the in-player effects would
     * never resume enforcing them. The parked values are the truth
     * for that file, so they overwrite unconditionally.
     */
    fun restoreParkedTimerStateFrom(parked: PlayerSession) {
        sleepTimerDeadlineMillis = parked.sleepTimerDeadlineMillis
        sleepTimerPresetMinutes = parked.sleepTimerPresetMinutes
        abRepeatA = parked.abRepeatA
        abRepeatB = parked.abRepeatB
        endOfVideoTimer = parked.endOfVideoTimer
        arcStateFileId = parked.arcStateFileId
    }

    // vc238 item 12: the shuffle play history — queue indices in the
    // order they were left by a shuffle Next / auto-advance. Previous
    // pops it, so it returns to the file actually played before, not
    // the linear neighbour. Session-held like shuffle/repeatAll, so
    // the Files pager and the archive overlay each keep one history
    // for their scoped queue. A snapshot list, so hosts reading it
    // while computing hasPreviousFile recompose on every push/pop.
    private val shuffleHistory = mutableStateListOf<Int>()

    /** Records [index] as the file a shuffle step just left. */
    fun pushShuffleHistory(index: Int) {
        if (shuffleHistory.lastOrNull() == index) return
        shuffleHistory.add(index)
        while (shuffleHistory.size > MAX_SHUFFLE_HISTORY) {
            shuffleHistory.removeAt(0)
        }
    }

    /**
     * The most recent history entry that is a real, different file in
     * a queue of [count], consuming it and any stale entries above it
     * (the current file, or indices the queue no longer has). Null
     * when the history holds nothing usable.
     */
    fun popShuffleHistory(current: Int, count: Int): Int? {
        while (shuffleHistory.isNotEmpty()) {
            val top = shuffleHistory.removeAt(shuffleHistory.lastIndex)
            if (top in 0 until count && top != current) return top
        }
        return null
    }

    /**
     * vc260 slice D: the shuffle-history target Previous would pop,
     * without consuming it. The background advance peeks first and
     * consumes only after the swap lands, so a failed/aborted advance
     * does not eat the history entry.
     */
    fun peekShuffleHistory(current: Int, count: Int): Int? =
        shuffleHistory.lastOrNull { it in 0 until count && it != current }

    /** Consumes the history entry [peekShuffleHistory] returned. */
    fun consumeShuffleHistory(target: Int) {
        val index = shuffleHistory.lastIndexOf(target)
        if (index >= 0) shuffleHistory.removeAt(index)
    }

    /** Whether Previous has a shuffle-history file to return to. */
    fun hasShuffleHistory(current: Int, count: Int): Boolean =
        shuffleHistory.any { it in 0 until count && it != current }

    /**
     * The host's Previous navigation target: shuffle history first
     * (popped exactly once, only when this press actually navigates —
     * the engine's restart branch never reaches here), then the
     * linear/repeat-all rule of [previousQueueTarget].
     */
    fun previousFileTarget(current: Int, count: Int, repeatAll: Boolean): Int? =
        popShuffleHistory(current, count) ?: previousQueueTarget(
            position = current,
            count = count,
            repeatAll = repeatAll,
            shuffleHistoryTop = null
        )

    private companion object {
        const val MAX_SHUFFLE_HISTORY = 200
    }
}
