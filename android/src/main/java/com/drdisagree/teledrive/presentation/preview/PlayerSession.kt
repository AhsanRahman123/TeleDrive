package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
    var shuffle by mutableStateOf(false)
    var repeatAll by mutableStateOf(false)
    var sleepTimerDeadlineMillis by mutableLongStateOf(0L)

    // vc235 Arc video player: session-held like the fields above. Mirror
    // flips the picture horizontally, nightDim is the black-overlay alpha
    // (0..0.8), the AB points are positions in ms (-1 = unset), and
    // endOfVideoTimer stops at the end instead of advancing the queue.
    var mirror by mutableStateOf(false)
    var nightDim by mutableFloatStateOf(0f)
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
}
