package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ClosedCaptionOff
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.filled.Lock as FilledLock
import androidx.compose.material.icons.filled.LockOpen as FilledLockOpen
import androidx.compose.material.icons.filled.MusicNote as FilledMusicNote
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.ScreenLockLandscape
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import android.content.res.Configuration
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.provider.Settings
import android.view.WindowManager
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_audio_track
import com.drdisagree.teledrive.resources.player_hide_subtitles
import com.drdisagree.teledrive.resources.player_lock_controls
import com.drdisagree.teledrive.resources.player_more_controls
import com.drdisagree.teledrive.resources.player_mute
import com.drdisagree.teledrive.resources.player_pause
import com.drdisagree.teledrive.resources.player_picture_in_picture
import com.drdisagree.teledrive.resources.player_play
import com.drdisagree.teledrive.resources.player_repeat_off
import com.drdisagree.teledrive.resources.player_repeat_one
import com.drdisagree.teledrive.resources.player_replay
import com.drdisagree.teledrive.resources.player_show_subtitles
import com.drdisagree.teledrive.resources.player_subtitles
import com.drdisagree.teledrive.resources.player_subtitles_off
import com.drdisagree.teledrive.resources.player_track
import com.drdisagree.teledrive.resources.player_unmute
import com.drdisagree.teledrive.resources.player_lyrics
import com.drdisagree.teledrive.resources.player_lyrics_back_to_current_line
import com.drdisagree.teledrive.resources.player_lyrics_loading
import com.drdisagree.teledrive.resources.player_lyrics_none
import com.drdisagree.teledrive.resources.player_lyrics_not_found_on_source
import com.drdisagree.teledrive.resources.player_lyrics_source_picker_title
import com.drdisagree.teledrive.resources.player_lyrics_source_unreachable
import com.drdisagree.teledrive.resources.player_lyrics_try_another_source
import com.drdisagree.teledrive.resources.player_lyrics_try_source
import com.drdisagree.teledrive.resources.player_lyrics_unavailable
import com.drdisagree.teledrive.resources.player_lyrics_unsynced
import com.drdisagree.teledrive.resources.preview_playback_speed
import com.drdisagree.teledrive.resources.settings_background_playback
import com.drdisagree.teledrive.resources.settings_picture_in_picture
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.activeLyricIndex
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerCustomColorsCodec
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PlayerTopRowButton
import com.drdisagree.teledrive.domain.model.PlayerLoopState
import com.drdisagree.teledrive.domain.model.PlayerTopRowCodec
import com.drdisagree.teledrive.domain.model.PlayerTrayGeometry
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import com.drdisagree.teledrive.domain.model.readableGlyphArgb
import com.drdisagree.teledrive.presentation.common.Formatters
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Not the Media3 controller: it ignores window insets, leaves no side padding and anchors its popup
 * to the top.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerControls(
    player: Player,
    session: PlayerSession,
    onPreviousFile: () -> Unit = {},
    onNextFile: () -> Unit = {},
    // vc238 item 12: no hasPreviousFile — Previous always works
    // (restart fallback in the engine seam), so it has no disabled state.
    hasNextFile: Boolean = false,
    queueItems: List<String> = emptyList(),
    currentQueueIndex: Int = 0,
    onSelectQueueItem: (Int) -> Unit = {},
    visible: Boolean,
    audioOnly: Boolean,
    resizeMode: PlayerResizeMode,
    onCycleResizeMode: () -> Unit,
    onInteraction: () -> Unit,
    onLock: () -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    onSheetOpenChanged: (Boolean) -> Unit = {},
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    pillEnabled: Boolean = true,
    iconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    /** vc235 items 4/8: glass backing strength + custom colours + top row. */
    backingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    customColors: String = "",
    topRowButtons: String = "",
    onSeekStepSecondsChange: (Int) -> Unit = {},
    /** Note 37: embedded-lyrics state for the audio surface. vc204: on the
     * audio surface a null state (or the lyrics master switch being off)
     * leaves the Lyrics chip in place but DISABLED — the lyrics section
     * simply cannot open. */
    lyricsState: LyricsState? = null,
    /** vc200 Item 8: the Background playback master switch state + writer
     * (the same UserPreferences value the Settings page toggles). */
    backgroundPlayback: Boolean = false,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    /** vc202 W7 (note 12): the Picture-in-picture master switch state +
     * writer (the same UserPreferences value MainActivity observes). */
    pictureInPicture: Boolean = true,
    onPictureInPictureChange: (Boolean) -> Unit = {},
    // vc238: floating window on Back (same persisted switch as
    // Settings > Playback and the Arc More grid).
    floatingWindow: Boolean = true,
    onFloatingWindowChange: (Boolean) -> Unit = {},
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice + writer
     * (the same UserPreferences value on every player route). */
    lyricsVisible: Boolean = true,
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    /** EFFECTIVE offset (global + per-song, bug-hunt H2): highlight
     * position and tap-line seek. The More sheet shows/writes the
     * GLOBAL value below; the picker stepper writes per-song. */
    lyricsSyncOffsetMs: Long = 0L,
    lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    onLyricsSyncOffsetChange: (Long) -> Unit = {},
    /** vc265: Aa lyrics text size + queue Autoplay. */
    lyricsTextScale: Float = 1.0f,
    onLyricsTextScaleChange: (Float) -> Unit = {},
    queueAutoplay: Boolean = true,
    onQueueAutoplayChange: (Boolean) -> Unit = {},
    /** vc211: the lyrics view's manual source picker — the ENABLED source
     * labels (Settings order, disabled removed) and the pick callback.
     * A pick refetches the current song from that one source only; it
     * never writes the persisted Settings order/disabled prefs. */
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    /** vc258: full picker state + actions (entry in every state). */
    lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    /** vc215: romanization language toggles (Settings → Playback);
     * threaded to the lyrics sheet only — transport untouched. */
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    /** vc191 Note 8: reports the measured height of the audio bottom stack
     * (chips row + transport + seek) so the stage can reserve exactly that
     * band and centre its cover+title block in the space above it. Only
     * fired when [audioOnly]; the video path never reserves. */
    onAudioControlsBandChanged: (Dp) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = playerTokens(playerTheme, pillEnabled, backingStrength, customColors)
    val customColorMap = remember(customColors) { PlayerCustomColorsCodec.parse(customColors) }
    // vc189 Note 7: landscape compact scale — one slim header line, slimmer ink.
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var ended by remember(player) { mutableStateOf(player.playbackState == Player.STATE_ENDED) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var playWhenReady by remember(player) { mutableStateOf(player.playWhenReady) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var scrubTarget by remember(player) { mutableStateOf<Float?>(null) }
    // Checker fix: same stale-closure race PendingScrub fixed for Arc
    // — a fast tap fires change+finish before recomposition delivers
    // scrubTarget back, so onScrubFinished reading the captured state
    // committed nothing. The holder is written synchronously by
    // onScrubChange; finish reads it exactly once.
    val pendingScrub = remember(player) { PendingScrub() }
    var pendingSeek by remember(player) { mutableStateOf<Long?>(null) }
    var speed by session::speed
    var seekStepSeconds by session::seekStepSeconds
    var shuffle by session::shuffle
    var repeatAll by session::repeatAll
    var sleepTimerDeadlineMillis by session::sleepTimerDeadlineMillis
    var volume by remember(player) { mutableFloatStateOf(player.volume) }
    var muted by remember(player) { mutableStateOf(player.volume == 0f) }
    // vc257: the last non-zero volume, so unmute restores what the
    // user had instead of blasting to 100% (the old toggle's 1f).
    // Every volume surface — band slider, Volume chip's adjustments
    // sheet, queue/lyrics sheet rows, mute button — writes through
    // applyVolume/toggleMute below: one state, no surface can drift.
    var previousVolume by remember(player) {
        mutableFloatStateOf(if (player.volume > 0.001f) player.volume else 1f)
    }
    fun applyVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
        player.volume = volume
        muted = volumeIsMuted(volume)
        if (!muted) previousVolume = volume
        onInteraction()
    }
    fun toggleMute() {
        if (muted || volumeIsMuted(volume)) {
            applyVolume(unmutedVolume(previousVolume))
        } else {
            previousVolume = volume
            applyVolume(0f)
        }
    }
    var repeatOne by remember(player) {
        mutableStateOf(player.repeatMode == Player.REPEAT_MODE_ONE)
    }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var subtitlesOn by remember(player) { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showSpeeds by remember { mutableStateOf(false) }
    var showSeekSteps by remember { mutableStateOf(false) }
    var showResizeHint by remember { mutableStateOf(false) }
    var showAdjustments by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    // vc258: More-sheet "Lyrics source" opens the lyrics sheet with
    // the picker already open (signal, so repeat taps re-open it).
    var lyricsPickerSignal by remember { mutableIntStateOf(0) }
    var showLyricsSyncOffset by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showAudioTracks by remember { mutableStateOf(false) }
    var showTextTracks by remember { mutableStateOf(false) }
    var showSubtitleSettings by remember { mutableStateOf(false) }
    var showVideoScale by remember { mutableStateOf(false) }
    var subtitleAppearance by session::subtitleAppearance
    // Slice 10d + vc235 item 5: the ONE speed commit path. It resolves the
    // CURRENT player at commit time (never a captured instance that a
    // next/previous, track change or error rebuild may have replaced),
    // verifies the player's read-back speed, logs requested -> actual
    // with the player identity, and surfaces a failure instead of
    // silently showing a speed that is not playing.
    val currentPlayer by rememberUpdatedState(player)
    var speedCommitError by remember { mutableStateOf<String?>(null) }
    val speedCommitter = remember(session) {
        SpeedCommitter(
            writeSession = { session.speed = it },
            writePlayer = { value ->
                val target = currentPlayer
                target.setPlaybackSpeed(value)
                SafeLog.w(
                    "PlayerSpeed",
                    "commit player=${System.identityHashCode(target)} " +
                        "requested=${speedLabel(value)} " +
                        "readBack=${speedLabel(target.playbackParameters.speed)}"
                )
                target.playbackParameters.speed
            },
            log = { line -> SafeLog.w("PlayerSpeed", line) }
        )
    }
    fun commitSpeed(value: Float) {
        val result = speedCommitter.commit(value)
        speedCommitError = if (result.applied) {
            null
        } else {
            "Speed could not be applied — still playing at ${speedLabel(result.actual)}"
        }
        onInteraction()
    }
    var videoScale by session::videoScale

    // vc235 item 7: repeat-all and repeat-one are mutually exclusive in
    // every place they appear (top row, More list, audio chips) — turning
    // one on turns the other off; tapping the active one turns it off.
    fun setRepeatAll(enabled: Boolean) {
        repeatAll = enabled
        if (enabled && repeatOne) {
            repeatOne = false
            player.repeatMode = Player.REPEAT_MODE_OFF
        }
    }
    fun setRepeatOne(enabled: Boolean) {
        repeatOne = enabled
        if (enabled) repeatAll = false
        player.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    // vc240 merged loop: one control over the same two flags the More
    // sheet toggles write, so tray and sheet can never disagree.
    // Queue-end behaviour per state is the flags' existing behaviour.
    fun setLoopState(state: PlayerLoopState) {
        when (state) {
            PlayerLoopState.OFF -> {
                setRepeatAll(false)
                setRepeatOne(false)
            }
            PlayerLoopState.ALL -> setRepeatAll(true)
            PlayerLoopState.ONE -> setRepeatOne(true)
        }
    }

    // While ANY option sheet is open the controls auto-hide is suspended (reported to
    // MediaPlayer, which owns the timer): an open menu never closes on its own — it
    // closes only when the user dismisses it. Previously the More sheet was also
    // force-closed the moment the chrome auto-hid, which is exactly the "the menu
    // closes itself while I'm still using it" behaviour this replaces.
    val anySheetOpen = showMore || showSpeeds || showSeekSteps || showAdjustments ||
            showSleepTimer || showLyrics || showLyricsSyncOffset || showQueue || showAudioTracks || showTextTracks ||
            showSubtitleSettings || showVideoScale
    // vc238: Back from an open settings/More sheet closes the sheet
    // only and returns to the full player — never leaves the player
    // into the floating window / mini bar. Modal sheets composed
    // after this handler keep their own dismiss-on-back; this is
    // the guarantee for any sheet/panel without one.
    BackHandler(enabled = anySheetOpen) {
        when {
            showMore -> showMore = false
            showSpeeds -> showSpeeds = false
            showSeekSteps -> showSeekSteps = false
            showAdjustments -> showAdjustments = false
            showSleepTimer -> showSleepTimer = false
            showLyrics -> showLyrics = false
            showLyricsSyncOffset -> showLyricsSyncOffset = false
            showQueue -> showQueue = false
            showAudioTracks -> showAudioTracks = false
            showTextTracks -> showTextTracks = false
            showSubtitleSettings -> showSubtitleSettings = false
            showVideoScale -> showVideoScale = false
        }
        onInteraction()
    }
    LaunchedEffect(anySheetOpen) {
        onSheetOpenChanged(anySheetOpen)
    }

    val activity = LocalActivity.current
    val context = LocalContext.current
    var brightness by remember(activity) {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                ?: runCatching {
                    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                }.getOrDefault(0.5f)
        )
    }
    var rotation by remember(activity) {
        mutableStateOf(PlayerRotation.of(activity?.requestedOrientation))
    }
    LaunchedEffect(visible) {
        if (visible) rotation = PlayerRotation.of(activity?.requestedOrientation)
    }

    /**
     * A seek on a stream can take a moment, so the button reports waiting for data instead of
     * showing play.
     */
    val waitingForData = playbackState == Player.STATE_BUFFERING ||
            (playWhenReady && !playing && !ended && playbackState != Player.STATE_IDLE)

    val trackWord = stringResource(Res.string.player_track)
    val textTracks = tracks.playerTracks(C.TRACK_TYPE_TEXT, trackWord)
    val audioTracks = tracks.playerTracks(C.TRACK_TYPE_AUDIO, trackWord)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                ended = state == Player.STATE_ENDED
                duration = player.duration.coerceAtLeast(0)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    position = newPosition.positionMs.coerceAtLeast(0)
                    pendingSeek = null
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReadyNow: Boolean, reason: Int) {
                playWhenReady = playWhenReadyNow
            }

            override fun onTracksChanged(current: Tracks) {
                tracks = current
                subtitlesOn = current.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                // vc260 slice D: a manual advance clears repeat-one
                // on the same player; the glyph follows the player
                // instead of the remember(player) initial value.
                repeatOne = repeatMode == Player.REPEAT_MODE_ONE
            }

            override fun onVolumeChanged(volumeNow: Float) {
                volume = volumeNow.coerceIn(0f, 1f)
                muted = volumeIsMuted(volumeNow)
                // vc257: a non-zero change from anywhere (mini-player
                // slider while parked, hardware route) becomes the
                // volume unmute would restore; muting never erases it.
                if (!muted) previousVolume = volume
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, visible, playing) {
        while (visible) {
            val current = player.currentPosition.coerceAtLeast(0)
            val target = pendingSeek
            if (target == null || abs(current - target) <= SEEK_TOLERANCE_MS) {
                pendingSeek = null
                position = current
            }
            duration = player.duration.coerceAtLeast(0)
            delay(PROGRESS_INTERVAL_MS.milliseconds)
        }
    }

    LaunchedEffect(sleepTimerDeadlineMillis, player) {
        val deadline = sleepTimerDeadlineMillis
        if (deadline > 0L) {
            val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
            if (remaining > 0L) delay(remaining)
            if (session.sleepTimerDeadlineMillis == deadline) {
                player.pause()
                session.sleepTimerDeadlineMillis = 0L
            }
        }
    }
    // vc200 Item 11: the visible countdown. A SEPARATE ticker from the
    // fire-at-deadline effect above (which is untouched): once per
    // second it re-derives the remaining time from the deadline, so the
    // sleep-timer control itself shows the live mm:ss / h:mm:ss. When
    // the timer fires or is cancelled the deadline clears and this text
    // disappears with it.
    var sleepTimerRemainingText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sleepTimerDeadlineMillis) {
        val deadline = sleepTimerDeadlineMillis
        if (deadline <= 0L) {
            sleepTimerRemainingText = null
            return@LaunchedEffect
        }
        while (true) {
            val remaining = sleepTimerRemainingMillis(deadline, System.currentTimeMillis())
            if (remaining <= 0L) {
                sleepTimerRemainingText = null
                break
            }
            sleepTimerRemainingText = formatSleepTimerRemaining(remaining)
            delay(1_000L)
        }
    }
    LaunchedEffect(showResizeHint) {
        if (showResizeHint) {
            delay(1_100L)
            showResizeHint = false
        }
    }

    // vc240 glass tray: one pinned tray control. Every control also
    // stays in the More list and both places write the same state, so
    // they always agree. Toggles are two-way doors; the active state
    // swaps the outlined glyph for its filled twin on the accent
    // squircle, never colour alone.
    @Composable
    fun TopRowButton(button: PlayerTopRowButton, compact: Boolean) {
        when (button) {
            PlayerTopRowButton.SPEED -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (speed != 1f) Icons.Filled.Speed else Icons.Outlined.Speed,
                description = stringResource(Res.string.preview_playback_speed),
                label = speedLabel(speed),
                active = speed != 1f,
                onClick = { onInteraction(); showSpeeds = true }
            )
            PlayerTopRowButton.AUDIO_TRACK -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.MusicNote,
                description = stringResource(Res.string.player_audio_track),
                enabled = audioTracks.isNotEmpty(),
                onClick = { onInteraction(); showAudioTracks = true }
            )
            PlayerTopRowButton.SUBTITLES -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (subtitlesOn) {
                    Icons.Filled.ClosedCaption
                } else {
                    Icons.Outlined.ClosedCaptionOff
                },
                description = if (subtitlesOn) {
                    stringResource(Res.string.player_hide_subtitles)
                } else {
                    stringResource(Res.string.player_show_subtitles)
                },
                active = subtitlesOn,
                onClick = { onInteraction(); showTextTracks = true }
            )
            PlayerTopRowButton.FIT -> AspectButton(
                tokens = tokens, playerTheme = playerTheme, mode = resizeMode,
                button = button, compact = compact,
                onClick = {
                    onInteraction()
                    onCycleResizeMode()
                    showResizeHint = true
                }
            )
            PlayerTopRowButton.SHUFFLE -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (shuffle) Icons.Filled.Shuffle else Icons.Outlined.Shuffle,
                description = "Shuffle",
                active = shuffle,
                onClick = { onInteraction(); shuffle = !shuffle }
            )
            PlayerTopRowButton.LOOP -> {
                val loopState = PlayerLoopState.from(repeatAll, repeatOne)
                ControlButton(
                    tokens = tokens, playerTheme = playerTheme, button = button,
                    compact = compact,
                    icon = when (loopState) {
                        PlayerLoopState.OFF -> Icons.Outlined.Repeat
                        PlayerLoopState.ALL -> Icons.Filled.Repeat
                        PlayerLoopState.ONE -> Icons.Filled.RepeatOne
                    },
                    description = when (loopState) {
                        PlayerLoopState.OFF -> "Loop off"
                        PlayerLoopState.ALL -> "Loop all"
                        PlayerLoopState.ONE -> "Loop one"
                    },
                    active = loopState != PlayerLoopState.OFF,
                    onClick = {
                        onInteraction()
                        setLoopState(loopState.next())
                    },
                    onLongClick = {
                        onInteraction()
                        setLoopState(loopState.previous())
                    }
                )
            }
            PlayerTopRowButton.SLEEP_TIMER -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (sleepTimerDeadlineMillis > 0L) {
                    Icons.Filled.Timer
                } else {
                    Icons.Outlined.Timer
                },
                description = "Sleep timer",
                label = sleepTimerRemainingText,
                active = sleepTimerDeadlineMillis > 0L,
                onClick = { onInteraction(); showSleepTimer = true }
            )
            PlayerTopRowButton.PIP -> if (onEnterPip != null) {
                ControlButton(
                    tokens = tokens, playerTheme = playerTheme, button = button,
                    compact = compact,
                    icon = Icons.Outlined.PictureInPictureAlt,
                    description = stringResource(Res.string.player_picture_in_picture),
                    onClick = { onInteraction(); onEnterPip() }
                )
            }
            PlayerTopRowButton.LOCK -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.Lock,
                description = stringResource(Res.string.player_lock_controls),
                onClick = { onInteraction(); onLock() }
            )
            PlayerTopRowButton.MORE -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.MoreHoriz,
                description = stringResource(Res.string.player_more_controls),
                onClick = { onInteraction(); showMore = true }
            )
            PlayerTopRowButton.VIDEO_SCALE -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.AspectRatio, description = "Video scale",
                label = videoScale.label,
                onClick = { onInteraction(); showVideoScale = true }
            )
            PlayerTopRowButton.VOLUME_BRIGHTNESS -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.Tune, description = "Volume and brightness",
                onClick = { onInteraction(); showAdjustments = true }
            )
            PlayerTopRowButton.SEEK_INTERVAL -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = Icons.Outlined.Forward10,
                description = "Double-tap seek interval",
                label = "${seekStepSeconds}s",
                onClick = { onInteraction(); showSeekSteps = true }
            )
            // vc240: Background gets its own Headphones glyph — it used
            // to share the audio-track glyph, so the two were twins.
            PlayerTopRowButton.BACKGROUND -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (backgroundPlayback) {
                    Icons.Filled.Headphones
                } else {
                    Icons.Outlined.Headphones
                },
                description = stringResource(Res.string.settings_background_playback),
                active = backgroundPlayback,
                onClick = {
                    onInteraction()
                    onBackgroundPlaybackChange(!backgroundPlayback)
                }
            )
            PlayerTopRowButton.QUEUE -> if (queueItems.isNotEmpty()) {
                ControlButton(
                    tokens = tokens, playerTheme = playerTheme, button = button,
                    compact = compact,
                    icon = Icons.AutoMirrored.Outlined.QueueMusic,
                    description = "Preview queue",
                    label = "${currentQueueIndex + 1}/${queueItems.size}",
                    onClick = { onInteraction(); showQueue = true }
                )
            }
            PlayerTopRowButton.ROTATION -> ControlButton(
                tokens = tokens, playerTheme = playerTheme, button = button,
                compact = compact,
                icon = if (rotation != PlayerRotation.AUTO) {
                    rotation.icon
                } else {
                    rotation.outlinedIcon()
                },
                description = "Screen rotation",
                active = rotation != PlayerRotation.AUTO,
                onClick = {
                    onInteraction()
                    rotation = rotation.next()
                    activity?.requestedOrientation = rotation.orientation
                }
            )
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
      CompositionLocalProvider(
          LocalOverVideo provides !audioOnly,
          LocalPlayerIconColor provides iconColor,
          LocalPlayerCustomColors provides customColorMap
      ) {
        Box(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(
                WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)
            )
        ) {
            // MX-style chrome: the screen's app bar above this overlay carries the back
            // button, the title and the queue position. This is the player's ONE action
            // row under it, over a gradient scrim — the old wrapping grid of three rows
            // of unlabeled icons is gone; everything beyond these few actions lives in
            // the labelled "More" sheet.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(
                        TOP_BAR_HEIGHT + when {
                            audioOnly && isLandscape -> 36.dp
                            audioOnly -> 64.dp
                            isLandscape -> 56.dp
                            // vc278 Note 79: compact portrait tray
                            else -> 96.dp
                        }
                    )
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                tokens.scrimTop,
                                tokens.scrimTop.copy(alpha = 0f)
                            )
                        )
                    )
            )
            // vc240 glass tray: ONE rounded surface holding every
            // pinned control as a squircle — no grey discs, no
            // scrolling in either orientation. Portrait is two fixed
            // rows (custom pins wrap to a third row, still all
            // visible); landscape is one slim fixed row, hug-content
            // and centred, with the extra gesture inset on BOTH sides
            // so the end controls clear the strip whichever way the
            // phone is rotated (the system-bar insets are already on
            // the outer Box). The audio surface keeps PiP + More in
            // their place, in the same tray treatment; its chips row
            // below is untouched. Controls that cannot act on this
            // route (PiP with no PiP entry, queue with no queue) are
            // filtered out before layout, so they leave no hole.
            val trayButtons = (
                if (audioOnly) {
                    listOf(PlayerTopRowButton.PIP, PlayerTopRowButton.MORE)
                } else {
                    PlayerTopRowCodec.parse(topRowButtons)
                }
                ).filter { button ->
                    when (button) {
                        PlayerTopRowButton.PIP -> onEnterPip != null
                        PlayerTopRowButton.QUEUE -> queueItems.isNotEmpty()
                        else -> true
                    }
                }
            if (trayButtons.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = TOP_BAR_HEIGHT)
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isLandscape) {
                                (PlayerTrayGeometry.PORTRAIT_MARGIN_DP +
                                    PlayerTrayGeometry.LANDSCAPE_EXTRA_INSET_DP).dp
                            } else {
                                PlayerTrayGeometry.PORTRAIT_MARGIN_DP.dp
                            }
                        )
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = tokens.surface,
                        contentColor = tokens.content,
                        border = BorderStroke(1.dp, tokens.border),
                        modifier = when {
                            audioOnly -> Modifier.align(Alignment.CenterStart)
                            isLandscape -> Modifier.align(Alignment.Center)
                            else -> Modifier.fillMaxWidth()
                        }.testTag(STOCK_TRAY_TAG)
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(
                                horizontal = PlayerTrayGeometry.TRAY_PADDING_DP.dp,
                                vertical = if (isLandscape || !audioOnly) {
                                    2.dp
                                } else {
                                    PlayerTrayGeometry.TRAY_PADDING_DP.dp
                                }
                            ),
                            horizontalArrangement = Arrangement.spacedBy(
                                if (isLandscape) {
                                    PlayerTrayGeometry.LANDSCAPE_GAP_DP.dp
                                } else {
                                    PlayerTrayGeometry.PORTRAIT_GAP_DP.dp
                                },
                                Alignment.CenterHorizontally
                            ),
                            verticalArrangement = Arrangement.spacedBy(
                                if (isLandscape) {
                                    PlayerTrayGeometry.LANDSCAPE_GAP_DP.dp
                                } else {
                                    PlayerTrayGeometry.PORTRAIT_GAP_DP.dp
                                }
                            ),
                            maxItemsInEachRow = if (isLandscape) {
                                Int.MAX_VALUE
                            } else {
                                PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW
                            }
                        ) {
                            trayButtons.forEach { button ->
                                // vc278 (Note 79): portrait VIDEO
                                // trays use the slim compact cells
                                // too — top/bottom trays covered
                                // much of a portrait reel. Audio
                                // band untouched. Auto-hide is
                                // MediaPlayer's existing chrome
                                // timer.
                                TopRowButton(
                                    button,
                                    compact = isLandscape || !audioOnly
                                )
                            }
                        }
                    }
                }
            }

            if (showResizeHint) {
                Surface(
                    modifier = Modifier.align(Alignment.Center).padding(top = 104.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = tokens.surface.copy(alpha = 0.78f),
                    contentColor = tokens.content
                ) {
                    Text(
                        text = resizeMode.description,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                tokens.scrimBottom.copy(alpha = 0f),
                                tokens.scrimBottom
                            )
                        )
                    )
                    .navigationBarsPadding()
                    // vc203 CI fix (emulator gate, run after c8289ee8):
                    // for AUDIO the fixed band height wraps the vertical
                    // padding BELOW, so the band's TOTAL height — padding
                    // included — is exactly AUDIO_CONTROLS_BAND_DP, as
                    // AudioPlayerLayout.kt's contract states ("the
                    // band's own vertical padding splits half above the
                    // chips row and half below the seek row, INSIDE the
                    // band's fixed total": 10 + 52 + 80 + 56 + 10 = 208).
                    // Before this fix the height sat INSIDE the padding
                    // (applied after it, at the chain's end), so the real
                    // band was 228dp tall, its top reached 10dp into the
                    // lyrics region the stage had calculated as ending
                    // at the 208dp reserve, and lyric lines rendered in
                    // the chips row's top strip — a real overlap, proven
                    // on the API 31 emulator (lyrics bottom 1665px vs
                    // chips top 1639px at density 2.625). The VIDEO band
                    // gets no height here and is unchanged.
                    .then(
                        if (audioOnly) {
                            Modifier.height(AUDIO_CONTROLS_BAND_DP.dp).testTag(AUDIO_CONTROLS_BAND_TAG)
                        } else {
                            Modifier
                        }
                    )
                    .padding(
                        horizontal = 16.dp,
                        vertical = if (isLandscape && !audioOnly) {
                            PlayerTrayGeometry.LANDSCAPE_BOTTOM_PADDING_DP.dp
                        } else {
                            10.dp
                        }
                    )
                    // vc189 Note 23 (PORTRAIT ONLY): raise the seekbar a little
                    // for one-handed thumb reach; touch target unchanged.
                    // Landscape is governed by Note 7 compact, not this note.
                    // vc203: for AUDIO the band height is the fixed
                    // AUDIO_CONTROLS_BAND_DP constant, so the portrait
                    // raise is folded into that constant (0 here); the
                    // VIDEO band keeps its exact vc189 Note 23 raise.
                    .padding(bottom = if (!audioOnly && !isLandscape) 4.dp else 0.dp)
                    // vc191 Note 8: the audio stage reserves exactly this
                    // stack's measured height (see onAudioControlsBandChanged)
                    // — the two overlays no longer share unowned space.
                    // vc203 supersedes the measurement for audio: the
                    // callback now reports the fixed band constant (see
                    // the lambda below).
                    .onSizeChanged {
                        if (audioOnly) {
                            // vc203: the audio band's height is the fixed
                            // AUDIO_CONTROLS_BAND_DP constant, never a
                            // runtime measurement (AudioPlayerLayout.kt).
                            // This onSizeChanged point sits INSIDE the
                            // band's vertical padding, so the measured
                            // size here is the inner content height
                            // (256 - 20 = 236dp since vc257's volume region);
                            // reporting it would shrink the stage's
                            // reserve 20dp below the band's true total
                            // and reopen the overlap this slice closed.
                            // Report the constant — the same value
                            // MediaPlayer initialises the reserve with.
                            onAudioControlsBandChanged(AUDIO_CONTROLS_BAND_DP.dp)
                        }
                    }
            ) {
                // vc203 (report 82 notes 12-13): the vc202 redesign's
                // band order (seek -> transport -> chips) is REVERTED to
                // the pre-redesign, video-family order - chips row,
                // transport pill, seek row - the order the audio player
                // had at vc201. For AUDIO each section sits in its own
                // FIXED region (AudioPlayerLayout.kt): the three region
                // heights plus the band's vertical padding sum exactly
                // to AUDIO_CONTROLS_BAND_DP, the same constant the stage
                // reserves, so no section can ever touch another. The
                // VIDEO band below renders the same SeekControlsRow in
                // its exact previous position (transport, then seek).
                if (audioOnly) {
                    AudioActionRow(
                        sleepTimerOn = sleepTimerDeadlineMillis > 0L,
                        sleepTimerValue = sleepTimerRemainingText
                            ?: if (sleepTimerDeadlineMillis > 0L) "On" else "Off",
                        shuffleOn = shuffle,
                        repeatAllOn = repeatAll,
                        repeatOneOn = repeatOne,
                        speedValue = speedLabel(speed),
                        backgroundPlaybackOn = backgroundPlayback,
                        tokens = tokens,
                        playerTheme = playerTheme,
                        // vc204: the Lyrics toggle in the More sheet is
                        // the lyrics SECTION's master switch. ON: this
                        // chip opens the section (the lyrics sheet,
                        // exactly as before). OFF: the chip stays in
                        // its exact place in the row but is DISABLED
                        // and the section does not open. (vc203's
                        // fallback — with no lyrics wired, flip the
                        // persisted visibility choice — existed only to
                        // toggle the stage's inline lyrics, which the
                        // main screen no longer carries, so it is gone:
                        // with no lyrics state the chip is disabled too.)
                        lyricsEnabled = lyricsVisible && lyricsState != null,
                        onLyrics = {
                            onInteraction()
                            if (lyricsVisible && lyricsState != null) {
                                showLyrics = true
                            }
                        },
                        onSleepTimer = { onInteraction(); showSleepTimer = true },
                        onShuffleToggle = {
                            onInteraction()
                            shuffle = !shuffle
                        },
                        onRepeatAllToggle = {
                            onInteraction()
                            setRepeatAll(!repeatAll)
                        },
                        onRepeatOneToggle = {
                            onInteraction()
                            setRepeatOne(!repeatOne)
                        },
                        onSpeed = { onInteraction(); showSpeeds = true },
                        onVolume = { onInteraction(); showAdjustments = true },
                        onBackgroundPlaybackToggle = {
                            onInteraction()
                            onBackgroundPlaybackChange(!backgroundPlayback)
                        },
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .height(AUDIO_CHIPS_REGION_DP.dp)
                    )
                }
                TransportRow(
                    compact = !audioOnly,
                    tokens = tokens,
                    playerTheme = playerTheme,
                    pillEnabled = pillEnabled,
                    player = player,
                    playing = playing,
                    ended = ended,
                    waiting = waitingForData,
                    seekStepSeconds = seekStepSeconds,
                    onInteraction = onInteraction,
                    onPreviousFile = onPreviousFile,
                    onNextFile = onNextFile,
                    hasNextFile = hasNextFile,
                    modifier = if (audioOnly) {
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .height(AUDIO_TRANSPORT_REGION_DP.dp)
                            .testTag(AUDIO_TRANSPORT_REGION_TAG)
                    } else {
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 0.dp, bottom = 2.dp)
                    }
                )
                SeekControlsRow(
                    compact = !audioOnly,
                    tokens = tokens,
                    playerTheme = playerTheme,
                    audioOnly = audioOnly,
                    muted = muted,
                    // vc257: unmute restores the previous volume,
                    // never a forced 100%.
                    onMuteToggle = { toggleMute() },
                    position = position,
                    duration = duration,
                    scrubTarget = scrubTarget,
                    onScrubChange = { value ->
                        onInteraction()
                        pendingScrub.onValueChange(value.toLong())
                        scrubTarget = value
                    },
                    onScrubFinished = {
                        pendingScrub.finish()?.let { millis ->
                            position = millis
                            pendingSeek = millis
                            player.seekTo(millis)
                        }
                        scrubTarget = null
                    },
                    speed = speed,
                    rotation = rotation,
                    onRotate = {
                        onInteraction()
                        rotation = rotation.next()
                        activity?.requestedOrientation = rotation.orientation
                    },
                    modifier = if (audioOnly) {
                        Modifier
                            .height(AUDIO_SEEK_REGION_DP.dp)
                            .testTag(AUDIO_SEEK_REGION_TAG)
                    } else {
                        Modifier
                    }
                )
                // vc257: the band's VOLUME region — a visible live
                // volume slider under the seek row, in its own fixed
                // region of the band contract (AudioPlayerLayout).
                // The Volume chip above stays exactly where it was
                // and opens the adjustments sheet; chip, slider,
                // sheet and the seek row's mute all write the one
                // volume state. Audio only: the video band is
                // byte-identical to before.
                if (audioOnly) {
                    StockVolumeRow(
                        volume = volume,
                        onSetVolume = { applyVolume(it) },
                        tokens = tokens,
                        playerTheme = playerTheme,
                        modifier = Modifier
                            .height(AUDIO_VOLUME_REGION_DP.dp)
                            .testTag(AUDIO_VOLUME_REGION_TAG)
                    )
                }
            }
        }
      }
    }

    if (showMore) {
        ModalBottomSheet(onDismissRequest = { showMore = false }, containerColor = tokens.sheetContainer) {
            // vc203 (report 82 notes 14-15): for AUDIO this sheet
            // carries EVERY player-control setting, in the approved
            // order (audioMoreSheetEntries()): the video sheet's
            // rows minus the video-only ones (Subtitles, Video
            // scale, Picture in picture, Screen rotation, and
            // brightness - the audio volume row is Volume only),
            // plus the Lyrics show/hide toggle and the lyrics sync
            // offset. Nothing player-related lives anywhere else.
            // vc204: the AUDIO branch is a LazyColumn capped at 70%
            // of the screen height. vc203's scrollable Column fought
            // the sheet's own drag: any scroll attempt first expanded
            // the sheet from ~55% to ~90% of the screen before the
            // content scrolled (Pranto's recording). A LazyColumn
            // cooperates with the sheet's nested scroll, and the cap
            // means even fully expanded the sheet can never cover
            // nearly the whole screen. The VIDEO branch below keeps
            // its vc203 scrollable Column exactly.
            if (audioOnly) {
                val moreListState = rememberLazyListState()
                Box(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    state = moreListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * AUDIO_MORE_SHEET_MAX_HEIGHT_FRACTION)
                        .navigationBarsPadding()
                        .testTag(AUDIO_MORE_SHEET_LIST_TAG),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    item {
                        Text(
                            text = stringResource(Res.string.player_more_controls),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                        )
                    }
                    item {
                    MoreRow(
                        icon = Icons.Outlined.Speed,
                        label = stringResource(Res.string.preview_playback_speed),
                        value = speedLabel(speed),
                        onClick = {
                            showMore = false
                            showSpeeds = true
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.Outlined.MusicNote,
                        label = stringResource(Res.string.player_audio_track),
                        value = audioTracks.firstOrNull { it.selected }?.label,
                        enabled = audioTracks.isNotEmpty(),
                        onClick = {
                            showMore = false
                            showAudioTracks = true
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.Outlined.Forward10,
                        label = "Double-tap seek interval",
                        value = "$seekStepSeconds seconds",
                        onClick = {
                            showMore = false
                            showSeekSteps = true
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.Outlined.Timer,
                        label = "Sleep timer",
                        value = sleepTimerRemainingText
                            ?: if (sleepTimerDeadlineMillis > 0L) "On" else "Off",
                        onClick = {
                            showMore = false
                            showSleepTimer = true
                        }
                    )
                    }
                    item {
                    MoreToggleRow(
                        icon = Icons.Outlined.Headphones,
                        label = stringResource(Res.string.settings_background_playback),
                        checked = backgroundPlayback,
                        onCheckedChange = {
                            onBackgroundPlaybackChange(it)
                            onInteraction()
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.AutoMirrored.Outlined.QueueMusic,
                        label = "Preview queue",
                        value = if (queueItems.isNotEmpty()) {
                            "${currentQueueIndex + 1} / ${queueItems.size}"
                        } else {
                            null
                        },
                        enabled = queueItems.isNotEmpty(),
                        onClick = {
                            showMore = false
                            showQueue = true
                        }
                    )
                    }
                    item {
                    MoreToggleRow(
                        icon = Icons.Outlined.Shuffle,
                        label = "Shuffle",
                        checked = shuffle,
                        onCheckedChange = {
                            shuffle = it
                            onInteraction()
                        }
                    )
                    }
                    item {
                    MoreToggleRow(
                        icon = Icons.Outlined.Repeat,
                        label = "Repeat all",
                        checked = repeatAll,
                        onCheckedChange = {
                            setRepeatAll(it)
                            onInteraction()
                        }
                    )
                    }
                    item {
                    MoreToggleRow(
                        icon = Icons.Outlined.RepeatOne,
                        label = "Repeat one",
                        checked = repeatOne,
                        onCheckedChange = { enabled ->
                            setRepeatOne(enabled)
                            onInteraction()
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.AutoMirrored.Outlined.VolumeUp,
                        label = "Volume",
                        value = volumePercentLabel(volume),
                        onClick = {
                            showMore = false
                            showAdjustments = true
                        }
                    )
                    }
                    item {
                    MoreToggleRow(
                        icon = Icons.Filled.Lyrics,
                        label = stringResource(Res.string.player_lyrics),
                        checked = lyricsVisible,
                        onCheckedChange = {
                            onLyricsVisibleChange(it)
                            onInteraction()
                        }
                    )
                    }
                    item {
                    MoreRow(
                        icon = Icons.Filled.Lyrics,
                        label = "Lyrics sync offset (all songs)",
                        value = lyricsSyncOffsetLabel(lyricsGlobalOffsetMs),
                        onClick = {
                            showMore = false
                            showLyricsSyncOffset = true
                        }
                    )
                    }
                    item {
                    // vc258: lyrics source is reachable from More in
                    // every state, not only from inside the lyrics.
                    MoreRow(
                        icon = Icons.Filled.Lyrics,
                        label = "Lyrics source · Wrong lyrics?",
                        value = lyricsPickerState.originLabel,
                        onClick = {
                            showMore = false
                            lyricsPickerSignal++
                            showLyrics = true
                        }
                    )
                    }
                }
                // vc258: draggable scrollbar on the More sheet list.
                DesktopVerticalScrollbar(
                    state = moreListState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
                }
            } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    text = stringResource(Res.string.player_more_controls),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                MoreRow(
                    icon = Icons.Outlined.Speed,
                    label = stringResource(Res.string.preview_playback_speed),
                    value = speedLabel(speed),
                    onClick = {
                        showMore = false
                        showSpeeds = true
                    }
                )
                if (!audioOnly) {
                    MoreRow(
                        icon = if (subtitlesOn) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaptionOff,
                        label = stringResource(Res.string.player_subtitles),
                        value = if (subtitlesOn) "On" else "Off",
                        onClick = {
                            showMore = false
                            showTextTracks = true
                        }
                    )
                }
                MoreRow(
                    icon = Icons.Outlined.MusicNote,
                    label = stringResource(Res.string.player_audio_track),
                    value = audioTracks.firstOrNull { it.selected }?.label,
                    enabled = audioTracks.isNotEmpty(),
                    onClick = {
                        showMore = false
                        showAudioTracks = true
                    }
                )
                if (!audioOnly) {
                    MoreRow(
                        icon = Icons.Outlined.AspectRatio,
                        label = "Video scale",
                        value = videoScale.label,
                        onClick = {
                            showMore = false
                            showVideoScale = true
                        }
                    )
                }
                MoreRow(
                    icon = Icons.Outlined.Tune,
                    label = "Volume and brightness",
                    onClick = {
                        showMore = false
                        showAdjustments = true
                    }
                )
                MoreRow(
                    icon = Icons.Outlined.Forward10,
                    label = "Double-tap seek interval",
                    value = "$seekStepSeconds seconds",
                    onClick = {
                        showMore = false
                        showSeekSteps = true
                    }
                )
                MoreRow(
                    icon = Icons.Outlined.Timer,
                    label = "Sleep timer",
                    // vc200 Item 11: live remaining time while armed.
                    value = sleepTimerRemainingText
                        ?: if (sleepTimerDeadlineMillis > 0L) "On" else "Off",
                    onClick = {
                        showMore = false
                        showSleepTimer = true
                    }
                )
                // vc200 Item 8: the Background playback master switch,
                // inside the player too — it writes the same
                // UserPreferences.backgroundPlayback as the Settings page.
                MoreToggleRow(
                    icon = Icons.Outlined.Headphones,
                    label = stringResource(Res.string.settings_background_playback),
                    checked = backgroundPlayback,
                    onCheckedChange = {
                        onBackgroundPlaybackChange(it)
                        onInteraction()
                    }
                )
                // vc202 W7 (note 12): the Picture-in-picture master
                // switch, in the same family as Background playback
                // above — it writes the same
                // UserPreferences.pictureInPicture MainActivity arms
                // PiP from. OFF means leaving the player never enters
                // PiP and the PiP button hides.
                if (!audioOnly) {
                    MoreToggleRow(
                        icon = Icons.Outlined.PictureInPictureAlt,
                        label = stringResource(Res.string.settings_picture_in_picture),
                        checked = pictureInPicture,
                        onCheckedChange = {
                            onPictureInPictureChange(it)
                            onInteraction()
                        }
                    )
                    // vc238: floating window on Back — the same
                    // persisted switch Settings > Playback shows.
                    // ON + Background Play + Back floats the video;
                    // OFF continues as the audio mini bar.
                    MoreToggleRow(
                        icon = Icons.Outlined.PictureInPictureAlt,
                        label = "Video island",
                        checked = floatingWindow,
                        onCheckedChange = {
                            onFloatingWindowChange(it)
                            onInteraction()
                        }
                    )
                }
                // vc202 W2 note 3(d): hide/show the stage lyrics, beside
                // the other player switches in the More sheet — where a
                // player user looks for it. Persisted, so the choice
                // survives the track and the app restart alike. The
                // lyrics sheet itself stays reachable from the Lyrics
                // chip even while the stage region is hidden.
                if (lyricsState != null) {
                    MoreToggleRow(
                        icon = Icons.Filled.Lyrics,
                        label = stringResource(Res.string.player_lyrics),
                        checked = lyricsVisible,
                        onCheckedChange = {
                            onLyricsVisibleChange(it)
                            onInteraction()
                        }
                    )
                }
                if (queueItems.isNotEmpty()) {
                    MoreRow(
                        icon = Icons.AutoMirrored.Outlined.QueueMusic,
                        label = "Preview queue",
                        value = "${currentQueueIndex + 1} / ${queueItems.size}",
                        onClick = {
                            showMore = false
                            showQueue = true
                        }
                    )
                }
                MoreToggleRow(
                    icon = Icons.Outlined.Shuffle,
                    label = "Shuffle",
                    checked = shuffle,
                    onCheckedChange = {
                        shuffle = it
                        onInteraction()
                    }
                )
                MoreToggleRow(
                    icon = Icons.Outlined.Repeat,
                    label = "Repeat all",
                    checked = repeatAll,
                    onCheckedChange = {
                        setRepeatAll(it)
                        onInteraction()
                    }
                )
                MoreToggleRow(
                    icon = Icons.Outlined.RepeatOne,
                    label = "Repeat one",
                    checked = repeatOne,
                    onCheckedChange = { enabled ->
                        setRepeatOne(enabled)
                        onInteraction()
                    }
                )
                MoreRow(
                    icon = rotation.outlinedIcon(),
                    label = "Screen rotation",
                    value = rotation.description,
                    onClick = {
                        onInteraction()
                        rotation = rotation.next()
                        activity?.requestedOrientation = rotation.orientation
                    }
                )
                }
            }
        }
    }

    if (showAdjustments) {
        ModalBottomSheet(onDismissRequest = { showAdjustments = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
            ) {
                Text("Playback adjustments", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Volume", modifier = Modifier.weight(1f))
                    Text(volumePercentLabel(volume))
                }
                Slider(
                    value = volume,
                    // vc257: one write path for every volume surface.
                    onValueChange = { applyVolume(it) },
                    valueRange = 0f..1f,
                    modifier = Modifier.semantics { contentDescription = "Volume" }
                )
                // vc203 (report 82 note 15): brightness is video-only;
                // the audio player's adjustments are Volume only.
                if (!audioOnly) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Brightness", modifier = Modifier.weight(1f))
                        Text("${(brightness * 100).roundToInt()}%")
                    }
                    Slider(
                        value = brightness.coerceIn(0.01f, 1f),
                        onValueChange = { value ->
                            brightness = value.coerceIn(0.01f, 1f)
                            activity?.window?.let { window ->
                                window.attributes = window.attributes.apply {
                                    screenBrightness = brightness
                                }
                            }
                            onInteraction()
                        },
                        valueRange = 0.01f..1f
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSleepTimer) {
        ModalBottomSheet(onDismissRequest = { showSleepTimer = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    // vc257: scrollable so every preset and the
                    // volume footer stay reachable in landscape.
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    "Sleep timer",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                SLEEP_TIMER_PRESET_MINUTES.forEach { minutes ->
                    TextButton(
                        onClick = {
                            sleepTimerDeadlineMillis =
                                sleepTimerDeadlineFor(System.currentTimeMillis(), minutes)
                            showSleepTimer = false
                            onInteraction()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("$minutes minutes")
                    }
                }
                // vc191 Note 17: Custom free entry — his own minutes, same
                // pattern as the Note 24 custom double-tap seek interval
                // (typed value + Apply + inline error). The engine is
                // deadline-based, so any validated duration just works.
                var customSleepText by remember { mutableStateOf("") }
                var customSleepError by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    OutlinedTextField(
                        value = customSleepText,
                        onValueChange = { customSleepText = it; customSleepError = false },
                        label = { Text("Custom minutes (1 to $MAX_SLEEP_TIMER_MINUTES)") },
                        colors = playerTextFieldColors(tokens.content, tokens.secondary),
                        isError = customSleepError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val parsed = parseSleepTimerMinutes(customSleepText)
                            if (parsed == null) {
                                customSleepError = true
                            } else {
                                sleepTimerDeadlineMillis =
                                    sleepTimerDeadlineFor(System.currentTimeMillis(), parsed)
                                showSleepTimer = false
                                onInteraction()
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp)
                    ) { Text("Apply") }
                }
                if (customSleepError) {
                    Text(
                        text = "Enter a whole number of minutes, 1 to $MAX_SLEEP_TIMER_MINUTES",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
                if (sleepTimerDeadlineMillis > 0L) {
                    TextButton(
                        onClick = {
                            sleepTimerDeadlineMillis = 0L
                            showSleepTimer = false
                            onInteraction()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Turn off timer")
                    }
                }
                // vc257: volume stays reachable while this modal
                // sheet covers the band slider — same row/state.
                StockVolumeRow(
                    volume = volume,
                    onSetVolume = { applyVolume(it) },
                    tokens = tokens,
                    playerTheme = playerTheme,
                    onSheet = true,
                    modifier = Modifier
                        .height(AUDIO_VOLUME_REGION_DP.dp)
                        .padding(horizontal = 24.dp)
                        .testTag(AUDIO_SHEET_VOLUME_TAG)
                )
            }
        }
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                    .navigationBarsPadding()
            ) {
                // vc265 queue header: title/count, lock, Autoplay.
                var queueLocked by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Queue",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        Text(
                            "${currentQueueIndex + 1} of ${queueItems.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = { queueLocked = !queueLocked }) {
                        Icon(
                            imageVector = if (queueLocked) {
                                androidx.compose.material.icons.Icons.Filled.FilledLock
                            } else {
                                androidx.compose.material.icons.Icons.Filled
                                    .FilledLockOpen
                            },
                            contentDescription = if (queueLocked) {
                                "Queue locked. Tap to unlock"
                            } else {
                                "Lock queue"
                            }
                        )
                    }
                    Text(
                        "Autoplay",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1
                    )
                    Switch(
                        checked = queueAutoplay,
                        onCheckedChange = onQueueAutoplayChange,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
                val queueListState = rememberLazyListState(
                    initialFirstVisibleItemIndex =
                        queueSheetInitialIndex(currentQueueIndex, queueItems.size)
                )
                Box(modifier = Modifier.weight(1f, fill = false)) {
                LazyColumn(
                    state = queueListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        queueItems,
                        key = { index, name ->
                            "queue-$index-${name.hashCode()}"
                        }
                    ) { index, name ->
                        val current = queueRowIsCurrent(
                            index, currentQueueIndex
                        )
                        val (rowTitle, rowArtist) = queueRowTitleArtist(name)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(
                                    androidx.compose.foundation.shape
                                        .RoundedCornerShape(16.dp)
                                )
                                .background(
                                    if (current) {
                                        MaterialTheme.colorScheme.primary
                                            .copy(alpha = 0.18f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable(
                                    enabled = queueRowTapStartsSong(
                                        queueLocked
                                    )
                                ) {
                                    showQueue = false
                                    onSelectQueueItem(index)
                                    onInteraction()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(
                                        androidx.compose.foundation.shape
                                            .RoundedCornerShape(10.dp)
                                    )
                                    .background(
                                        MaterialTheme.colorScheme
                                            .surfaceContainerHighest
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (current) {
                                    QueueEqualizer(
                                        playing = playing,
                                        color = MaterialTheme.colorScheme
                                            .primary
                                    )
                                } else {
                                    Icon(
                                        imageVector = androidx.compose
                                            .material.icons.Icons.Filled
                                            .FilledMusicNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rowTitle,
                                    style = MaterialTheme.typography
                                        .bodyLarge.copy(
                                            fontWeight = if (current) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            }
                                        ),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text
                                        .style.TextOverflow.Ellipsis
                                )
                                if (rowArtist.isNotBlank()) {
                                    Text(
                                        text = rowArtist,
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text
                                            .style.TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                DesktopVerticalScrollbar(
                    state = queueListState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
                }
                StockVolumeRow(
                    volume = volume,
                    onSetVolume = { applyVolume(it) },
                    tokens = tokens,
                    playerTheme = playerTheme,
                    onSheet = true,
                    modifier = Modifier
                        .height(AUDIO_VOLUME_REGION_DP.dp)
                        .padding(horizontal = 24.dp)
                        .testTag(AUDIO_SHEET_VOLUME_TAG)
                )
            }
        }
    }

    if (showLyrics && lyricsState != null) {
        ModalBottomSheet(onDismissRequest = { showLyrics = false }, containerColor = tokens.sheetContainer) {
            // vc257: volume footer pinned under the lyrics body (the
            // sheet covers the band slider while open). The body is
            // weighted fill=false so the footer is always measured
            // and visible; the lyrics list scrolls in what remains.
            Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Box(modifier = Modifier.weight(1f, fill = false)) {
            LyricsSheetContent(
                state = lyricsState,
                // vc203 note 15: the sync offset shifts the synced
                // position, and a tap seeks to the line time minus the
                // offset. vc205: this sheet is the ONLY lyrics surface
                // (the main screen carries no lyrics), so this is the
                // one place the rule applies.
                positionMs = lyricsDisplayPositionMs(position, lyricsSyncOffsetMs),
                tokens = tokens,
                playerTheme = playerTheme,
                sourceOptions = lyricsSourceOptions,
                romanizationLanguages = lyricsRomanizationLanguages,
                pickerState = lyricsPickerState,
                pickerActions = lyricsPickerActions,
                pickerOpenSignal = lyricsPickerSignal,
                lyricsTextScale = lyricsTextScale,
                onLyricsTextScaleChange = onLyricsTextScaleChange,
                onPickSource = { sourceLabel ->
                    onLyricsSourcePick(sourceLabel)
                    onInteraction()
                },
                onSeekToLine = { targetMs ->
                    // vc202 W2 note 3(a): tap a synced line — seek there
                    // and play from there, through the same player the
                    // transport controls drive.
                    val seekMs = lyricsSeekPositionMs(targetMs, lyricsSyncOffsetMs)
                    player.seekTo(seekMs)
                    player.play()
                    position = seekMs
                    pendingSeek = seekMs
                    onInteraction()
                }
            )
            }
            StockVolumeRow(
                volume = volume,
                onSetVolume = { applyVolume(it) },
                tokens = tokens,
                playerTheme = playerTheme,
                onSheet = true,
                modifier = Modifier
                    .height(AUDIO_VOLUME_REGION_DP.dp)
                    .padding(horizontal = 24.dp)
                    .testTag(AUDIO_SHEET_VOLUME_TAG)
            )
            }
        }
    }

    if (showLyricsSyncOffset) {
        // vc203 (report 82 note 15): lyrics sync offset - shift the
        // lyrics earlier or later in 0.1s steps when a file's timings
        // are off. Persisted via UserPreferences.lyricsGlobalOffsetMs,
        // applied to the lyrics section's list — the only lyrics
        // surface since vc205 removed the stage's inline region.
        ModalBottomSheet(onDismissRequest = { showLyricsSyncOffset = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    "Lyrics sync offset (all songs)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                Text(
                    "Shift the lyrics for every song if they run ahead of or " +
                        "behind the singing. Positive shows each line earlier. " +
                        "For one song only, use Timing offset in Lyrics source.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = playerSecondaryColor(tokens, playerTheme),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        onLyricsSyncOffsetChange(
                            clampLyricsSyncOffsetMs(lyricsGlobalOffsetMs - 500L)
                        )
                        onInteraction()
                    }) { Text("-0.5s") }
                    TextButton(onClick = {
                        onLyricsSyncOffsetChange(
                            clampLyricsSyncOffsetMs(lyricsGlobalOffsetMs - LYRICS_SYNC_OFFSET_STEP_MS)
                        )
                        onInteraction()
                    }) { Text("-0.1s") }
                    Text(
                        text = lyricsSyncOffsetLabel(lyricsGlobalOffsetMs),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    TextButton(onClick = {
                        onLyricsSyncOffsetChange(
                            clampLyricsSyncOffsetMs(lyricsGlobalOffsetMs + LYRICS_SYNC_OFFSET_STEP_MS)
                        )
                        onInteraction()
                    }) { Text("+0.1s") }
                    TextButton(onClick = {
                        onLyricsSyncOffsetChange(
                            clampLyricsSyncOffsetMs(lyricsGlobalOffsetMs + 500L)
                        )
                        onInteraction()
                    }) { Text("+0.5s") }
                }
                if (lyricsGlobalOffsetMs != 0L) {
                    TextButton(
                        onClick = {
                            onLyricsSyncOffsetChange(0L)
                            onInteraction()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Reset offset") }
                }
                // vc257: volume route inside this modal sheet too.
                StockVolumeRow(
                    volume = volume,
                    onSetVolume = { applyVolume(it) },
                    tokens = tokens,
                    playerTheme = playerTheme,
                    onSheet = true,
                    modifier = Modifier
                        .height(AUDIO_VOLUME_REGION_DP.dp)
                        .padding(horizontal = 24.dp)
                        .testTag(AUDIO_SHEET_VOLUME_TAG)
                )
            }
        }
    }

    if (showSpeeds) {
        // Spec §6.4 full speed sheet: preset chips (the existing PLAYER_SPEEDS
        // values) + -/+ steppers to adjacent entries + a slider that snaps to
        // the nearest entry ON RELEASE + a custom 0.25-4.0 input. Every path
        // commits through speedCommitter, the one setter path (Slice 10d
        // ledger). Local slider/custom state never touches the session or
        // the player until a commit, so dismissing changes nothing.
        var sliderSpeed by remember(speed) { mutableFloatStateOf(speed) }
        var customSpeedText by remember { mutableStateOf("") }
        var customSpeedError by remember { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { showSpeeds = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // vc235 item 5: landscape title was clipped at the top —
                    // cap by the real screen height and pad below the
                    // sheet's drag handle in both orientations.
                    .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.85f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
            ) {
                Text(
                    text = stringResource(Res.string.preview_playback_speed),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = { commitSpeed(steppedSpeed(speed, -1)) }) { Text("−") }
                    Slider(
                        value = sliderSpeed.coerceIn(PLAYER_SPEEDS.first(), PLAYER_SPEEDS.last()),
                        onValueChange = { sliderSpeed = it },
                        onValueChangeFinished = {
                            commitSpeed(nearestListedSpeed(sliderSpeed))
                        },
                        valueRange = PLAYER_SPEEDS.first()..PLAYER_SPEEDS.last(),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { commitSpeed(steppedSpeed(speed, +1)) }) { Text("+") }
                }
                Text(
                    // While dragging, the label follows the slider so the
                    // control visibly responds before the release commit.
                    text = speedLabel(nearestListedSpeed(sliderSpeed)),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.accent,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                speedCommitError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PLAYER_SPEEDS.forEach { option ->
                        FilterChip(
                            selected = speed == option,
                            onClick = { commitSpeed(option) },
                            label = { Text(speedLabel(option)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                ) {
                    OutlinedTextField(
                        value = customSpeedText,
                        onValueChange = {
                            customSpeedText = it
                            customSpeedError = false
                        },
                        label = { Text("Custom (0.25–4)") },
                        colors = playerTextFieldColors(tokens.content, tokens.secondary),
                        isError = customSpeedError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val parsed = parseCustomSpeed(customSpeedText)
                            if (parsed == null) {
                                customSpeedError = true
                            } else {
                                commitSpeed(parsed)
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp)
                    ) { Text("Apply") }
                }
                if (customSpeedError) {
                    Text(
                        text = "Enter a number between 0.25 and 4",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                // vc257: volume route inside this modal sheet too
                // (scrolls with the sheet body in landscape).
                StockVolumeRow(
                    volume = volume,
                    onSetVolume = { applyVolume(it) },
                    tokens = tokens,
                    playerTheme = playerTheme,
                    onSheet = true,
                    modifier = Modifier
                        .height(AUDIO_VOLUME_REGION_DP.dp)
                        .testTag(AUDIO_SHEET_VOLUME_TAG)
                )
                Spacer(Modifier.navigationBarsPadding().height(8.dp))
            }
        }
    }

    if (showVideoScale) {
        ModalBottomSheet(onDismissRequest = { showVideoScale = false }, containerColor = tokens.sheetContainer) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Video scale",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
                VideoScalePreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = videoScale == preset,
                                role = Role.RadioButton,
                                onClick = {
                                    videoScale = preset
                                    onInteraction()
                                }
                            )
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = videoScale == preset, onClick = null)
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(8.dp))
            }
        }
    }

    if (showSeekSteps) {
        ModalBottomSheet(onDismissRequest = { showSeekSteps = false }, containerColor = tokens.sheetContainer) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text(
                    "Double-tap seek interval",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
                DOUBLE_TAP_SEEK_PRESETS.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = seekStepSeconds == option,
                                role = Role.RadioButton,
                                onClick = {
                                    seekStepSeconds = option
                                    onSeekStepSecondsChange(option)
                                    showSeekSteps = false
                                    onInteraction()
                                }
                            )
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = seekStepSeconds == option, onClick = null)
                        Text(
                            text = "$option seconds",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                }
                // vc189 Note 24: Custom free entry — any value from 1s up, no ceiling.
                var customSeekText by remember { mutableStateOf("") }
                var customSeekError by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    OutlinedTextField(
                        value = customSeekText,
                        onValueChange = { customSeekText = it; customSeekError = false },
                        label = { Text("Custom seconds (1 or more)") },
                        colors = playerTextFieldColors(tokens.content, tokens.secondary),
                        isError = customSeekError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val parsed = parseDoubleTapSeekSeconds(customSeekText)
                            if (parsed == null) {
                                customSeekError = true
                            } else {
                                seekStepSeconds = parsed
                                onSeekStepSecondsChange(parsed)
                                showSeekSteps = false
                                onInteraction()
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp)
                    ) { Text("Apply") }
                }
                if (customSeekError) {
                    Text(
                        text = "Enter a whole number of seconds, 1 or more",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
                if (seekStepSeconds !in DOUBLE_TAP_SEEK_PRESETS) {
                    Text(
                        text = "Current: $seekStepSeconds seconds (custom)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.navigationBarsPadding().height(8.dp))
            }
        }
    }

    if (showAudioTracks) {
        TrackPickerSheet(
            title = stringResource(Res.string.player_audio_track),
            tracks = audioTracks,
            offLabel = null,
            offSelected = false,
            onSelectOff = {},
            onSelect = { track ->
                onInteraction()
                showAudioTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .setOverrideForType(
                        TrackSelectionOverride(track.group.mediaTrackGroup, track.index)
                    )
                    .setPreferredAudioLanguage(track.language.ifEmpty { null })
                    .build()
                onPreferredAudioLanguage(track.language)
            },
            onDismiss = { showAudioTracks = false },
            // vc257: volume route inside the audio-track sheet.
            footer = {
                StockVolumeRow(
                    volume = volume,
                    onSetVolume = { applyVolume(it) },
                    tokens = tokens,
                    playerTheme = playerTheme,
                    onSheet = true,
                    modifier = Modifier
                        .height(AUDIO_VOLUME_REGION_DP.dp)
                        .padding(horizontal = 24.dp)
                        .testTag(AUDIO_SHEET_VOLUME_TAG)
                )
            }
        )
    }

    if (showTextTracks) {
        TrackPickerSheet(
            title = stringResource(Res.string.player_subtitles),
            tracks = textTracks,
            offLabel = stringResource(Res.string.player_subtitles_off),
            offSelected = !subtitlesOn,
            onSelectOff = {
                onInteraction()
                showTextTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setPreferredTextLanguage(null)
                    .build()
                subtitlesOn = false
                onPreferredSubtitleLanguage("")
            },
            onSelect = { track ->
                onInteraction()
                showTextTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setOverrideForType(
                        TrackSelectionOverride(track.group.mediaTrackGroup, track.index)
                    )
                    .setPreferredTextLanguage(track.language.ifEmpty { null })
                    .build()
                subtitlesOn = true
                onPreferredSubtitleLanguage(track.language)
            },
            onDismiss = { showTextTracks = false },
            customizeLabel = "Subtitle appearance and position",
            onCustomize = {
                showTextTracks = false
                showSubtitleSettings = true
            }
        )
    }

    if (showSubtitleSettings) {
        SubtitleSettingsSheet(
            appearance = subtitleAppearance,
            onAppearanceChange = {
                subtitleAppearance = it
                onInteraction()
            },
            onDismiss = { showSubtitleSettings = false }
        )
    }
}

/**
 * vc257: the stock volume row — volume-down/off glyph, live Material
 * slider, volume-up glyph, percent readout in a fixed-width slot.
 * One row, two homes: the audio band's VOLUME region (glass surface,
 * the seek row's exact language, so the band reads as one family)
 * and the queue/lyrics sheet footers ([onSheet]: no surface, scheme
 * ink on the sheet container). Every instance writes through the
 * caller's single applyVolume, so band, chip sheet, modal sheets
 * and mute can never disagree. Dragging to 0 is mute; the glyph
 * says so and the slider reflects it.
 */
@Composable
private fun StockVolumeRow(
    volume: Float,
    onSetVolume: (Float) -> Unit,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    modifier: Modifier = Modifier,
    onSheet: Boolean = false
) {
    val content = if (onSheet) {
        MaterialTheme.colorScheme.onSurface
    } else {
        playerContentColor(tokens, playerTheme)
    }
    val secondary = if (onSheet) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        playerSecondaryColor(tokens, playerTheme)
    }
    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (onSheet) 0.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (volumeIsMuted(volume)) {
                    Icons.AutoMirrored.Filled.VolumeOff
                } else {
                    Icons.AutoMirrored.Filled.VolumeDown
                },
                contentDescription = null,
                tint = secondary,
                modifier = Modifier.size(20.dp)
            )
            Slider(
                value = volume.coerceIn(0f, 1f),
                onValueChange = { onSetVolume(it.coerceIn(0f, 1f)) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = if (onSheet) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        tokens.seekThumb
                    },
                    activeTrackColor = if (onSheet) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        tokens.accent
                    },
                    inactiveTrackColor = if (onSheet) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        tokens.seekTrack
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .semantics { contentDescription = "Volume" }
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = null,
                tint = secondary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = volumePercentLabel(volume),
                style = MaterialTheme.typography.labelLarge,
                color = content,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(44.dp)
            )
        }
    }
    if (onSheet) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) { rowContent() }
    } else {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.extraLarge,
            color = playerSurfaceColor(tokens, playerTheme),
            contentColor = content,
            border = BorderStroke(1.dp, tokens.border)
        ) {
            Box(contentAlignment = Alignment.Center) { rowContent() }
        }
    }
}

/**
 * vc202 W8 extraction (behaviour-preserving): the seek row — mute,
 * elapsed time, slider, speed readout, total time, and (video only)
 * the rotation button — as ONE composable, so the audio band can place
 * it above the transport while the video band keeps it in its exact
 * previous place below the transport. All state stays in
 * [PlayerControls]; this row only receives values and callbacks, and
 * its content, sizes and order are the pre-W8 row's, unchanged.
 */
@Composable
private fun SeekControlsRow(
    compact: Boolean = false,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    audioOnly: Boolean,
    muted: Boolean,
    onMuteToggle: () -> Unit,
    position: Long,
    duration: Long,
    scrubTarget: Float?,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    speed: Float,
    rotation: PlayerRotation,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier
) {
    // vc235 item 4: the seek row sits on its own glass band — times, track
    // and icons never float bare over the scene, so they read on a pure
    // white scene and a pure black scene alike.
    // vc240: landscape video slims the ink only — 40dp band, 36dp
    // mute/rotate discs, 5x20 thumb, 13sp times — while every touch
    // target stays 48dp. Portrait and audio render exactly as before.
    val timeStyle = if (compact) {
        MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
    } else {
        MaterialTheme.typography.labelLarge
    }
    val rowContent: @Composable () -> Unit = {
    Row(
        modifier = Modifier.padding(
            horizontal = 6.dp,
            vertical = if (compact) 0.dp else 2.dp
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onMuteToggle,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (compact) Color.Transparent else tokens.discSurface,
                contentColor = playerContentColor(tokens, playerTheme)
            ),
            modifier = Modifier.size(if (compact) 48.dp else 40.dp)
        ) {
            Box(
                modifier = if (compact) {
                    Modifier.size(36.dp).background(tokens.discSurface, CircleShape)
                } else {
                    Modifier
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (muted) {
                        Icons.AutoMirrored.Filled.VolumeOff
                    } else {
                        Icons.AutoMirrored.Filled.VolumeUp
                    },
                    contentDescription = if (muted) {
                        stringResource(Res.string.player_unmute)
                    } else {
                        stringResource(Res.string.player_mute)
                    },
                    modifier = if (compact) Modifier.size(20.dp) else Modifier
                )
            }
        }
        // vc278 (Notes 8/53): unknown-duration contract, same
        // as Arc/mini — disabled, thumb at start, "--:--" total.
        val seekDisplay = videoSeekDisplay(
            positionMs = position,
            rawDurationMs = duration,
            scrubMs = scrubTarget?.toLong()
        )
        Text(
            text = seekDisplay.elapsedLabel,
            style = timeStyle,
            color = playerContentColor(tokens, playerTheme),
            modifier = Modifier.padding(start = 6.dp)
        )
        Slider(
            value = seekDisplay.fraction,
            enabled = seekDisplay.enabled,
            onValueChange = { fraction ->
                onScrubChange(
                    fraction * seekDisplay.durationMs.toFloat()
                )
            },
            onValueChangeFinished = onScrubFinished,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = tokens.seekThumb,
                activeTrackColor = tokens.accent,
                inactiveTrackColor = tokens.seekTrack
            ),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(
                            width = THUMB_WIDTH,
                            height = if (compact) 20.dp else THUMB_HEIGHT
                        )
                        .background(
                            color = tokens.seekThumb,
                            shape = CircleShape
                        )
                )
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
                .testTag("stock-seek")
        )
        if (speed != 1f) {
            Text(
                text = speedLabel(speed),
                style = timeStyle,
                color = playerSecondaryColor(tokens, playerTheme),
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        Text(
            text = seekDisplay.totalLabel,
            style = timeStyle,
            color = playerSecondaryColor(tokens, playerTheme)
        )
        if (!audioOnly) {
            val rotationActive = rotation != PlayerRotation.AUTO
            IconButton(
                onClick = onRotate,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = when {
                        compact -> Color.Transparent
                        rotationActive -> tokens.activeSurface
                        else -> tokens.discSurface
                    },
                    contentColor = if (rotationActive && !compact) {
                        tokens.onAccent
                    } else {
                        playerContentColor(tokens, playerTheme)
                    }
                ),
                modifier = Modifier
                    .size(if (compact) 48.dp else 40.dp)
                    .padding(start = 6.dp)
            ) {
                Box(
                    modifier = if (compact) {
                        Modifier
                            .size(36.dp)
                            .background(
                                if (rotationActive) {
                                    tokens.activeSurface
                                } else {
                                    tokens.discSurface
                                },
                                CircleShape
                            )
                    } else {
                        Modifier
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (compact && !rotationActive) {
                            rotation.outlinedIcon()
                        } else {
                            rotation.icon
                        },
                        contentDescription = rotation.description,
                        tint = if (compact && rotationActive) {
                            tokens.onAccent
                        } else {
                            LocalContentColor.current
                        },
                        modifier = if (compact) Modifier.size(20.dp) else Modifier
                    )
                }
            }
        }
    }
    }
    if (compact) {
        // 40dp of ink centred in the 48dp touch band.
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = playerSurfaceColor(tokens, playerTheme),
                contentColor = playerContentColor(tokens, playerTheme),
                border = BorderStroke(1.dp, tokens.border),
                modifier = Modifier.fillMaxWidth().height(40.dp)
            ) {}
            rowContent()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.extraLarge,
            color = playerSurfaceColor(tokens, playerTheme),
            contentColor = playerContentColor(tokens, playerTheme),
            border = BorderStroke(1.dp, tokens.border)
        ) { rowContent() }
    }
}

/**
 * vc203 (report 82 note 13): the audio player's scrollable control row
 * carries EXACTLY these 8 chips, in THIS order - Lyrics, Timer,
 * Shuffle, Repeat all, Repeat one, Playback speed, Volume, Background
 * playback (the pure order pin is [audioChipOrder]). This replaces
 * both the pre-redesign row (speed, timer, lyrics, queue, more) and
 * the vc202 redesign row (shuffle + repeat-cycle leading): the queue
 * lives in the More sheet (note 15) and the More button in the top
 * row, so neither is a chip here. Every chip writes the SAME state
 * its More-sheet entry writes - one source of truth per setting.
 */
@Composable
private fun AudioActionRow(
    sleepTimerOn: Boolean,
    /** vc200 Item 11: the Timer chip's value - the live countdown text
     * while a timer is armed, "On"/"Off" otherwise. */
    sleepTimerValue: String = if (sleepTimerOn) "On" else "Off",
    shuffleOn: Boolean,
    repeatAllOn: Boolean,
    repeatOneOn: Boolean,
    speedValue: String,
    backgroundPlaybackOn: Boolean,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    /** vc204: the lyrics section's master switch (the More sheet's
     * Lyrics toggle). False disables the Lyrics chip in place. */
    lyricsEnabled: Boolean = true,
    onLyrics: () -> Unit,
    onSleepTimer: () -> Unit,
    onShuffleToggle: () -> Unit,
    onRepeatAllToggle: () -> Unit,
    onRepeatOneToggle: () -> Unit,
    onSpeed: () -> Unit,
    onVolume: () -> Unit,
    onBackgroundPlaybackToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .testTag(AUDIO_CHIPS_ROW_TAG)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AudioActionButton(
            icon = Icons.Filled.Lyrics,
            label = stringResource(Res.string.player_lyrics),
            value = null,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onLyrics,
            enabled = lyricsEnabled,
            modifier = Modifier.testTag(audioChipTag(AudioChip.LYRICS))
        )
        AudioActionButton(
            icon = Icons.Filled.Timer,
            label = "Sleep timer",
            value = sleepTimerValue,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onSleepTimer,
            modifier = Modifier.testTag(audioChipTag(AudioChip.TIMER))
        )
        AudioToggleButton(
            icon = Icons.Filled.Shuffle,
            label = "Shuffle",
            active = shuffleOn,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onShuffleToggle,
            modifier = Modifier.testTag(audioChipTag(AudioChip.SHUFFLE))
        )
        AudioToggleButton(
            icon = Icons.Filled.Repeat,
            label = "Repeat all",
            active = repeatAllOn,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onRepeatAllToggle,
            modifier = Modifier.testTag(audioChipTag(AudioChip.REPEAT_ALL))
        )
        AudioToggleButton(
            icon = Icons.Filled.RepeatOne,
            label = "Repeat one",
            active = repeatOneOn,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onRepeatOneToggle,
            modifier = Modifier.testTag(audioChipTag(AudioChip.REPEAT_ONE))
        )
        AudioActionButton(
            icon = Icons.Filled.SlowMotionVideo,
            label = stringResource(Res.string.preview_playback_speed),
            value = speedValue,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onSpeed,
            modifier = Modifier.testTag(audioChipTag(AudioChip.PLAYBACK_SPEED))
        )
        AudioActionButton(
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            label = "Volume",
            value = null,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onVolume,
            modifier = Modifier.testTag(audioChipTag(AudioChip.VOLUME))
        )
        AudioToggleButton(
            icon = Icons.Filled.Audiotrack,
            label = stringResource(Res.string.settings_background_playback),
            active = backgroundPlaybackOn,
            tokens = tokens,
            playerTheme = playerTheme,
            onClick = onBackgroundPlaybackToggle,
            modifier = Modifier.testTag(audioChipTag(AudioChip.BACKGROUND_PLAYBACK))
        )
    }
}

/** Test tag for one chip of the audio row, by its note-13 identity. */
internal fun audioChipTag(chip: AudioChip): String = "audio-chip-" + chip.name.lowercase()

/** Test tags of the audio band's fixed regions (vc203 layout proof). */
internal const val AUDIO_CONTROLS_BAND_TAG = "audio-controls-band"
internal const val AUDIO_CHIPS_ROW_TAG = "audio-chips-row"
internal const val AUDIO_TRANSPORT_REGION_TAG = "audio-transport-region"
internal const val AUDIO_SEEK_REGION_TAG = "audio-seek-region"
internal const val AUDIO_VOLUME_REGION_TAG = "audio-volume-region"
internal const val AUDIO_SHEET_VOLUME_TAG = "audio-sheet-volume"

/** vc204: test tag of the audio More sheet's scrolling list (Gate 1 sheet proof). */
internal const val AUDIO_MORE_SHEET_LIST_TAG = "audio-more-sheet-list"

/**
 * An icon-only toggle in the audio actions row, same chip
 * height and surface as [AudioActionButton]. State reads at a glance:
 * the glyph takes the accent colour while the toggle is on (the
 * reference players' convention), the plain content colour while off.
 */
@Composable
private fun AudioToggleButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = if (active) tokens.activeSurface else tokens.discSurface,
        contentColor = if (active) tokens.onAccent else playerContentColor(tokens, playerTheme),
        border = BorderStroke(1.dp, tokens.border)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .size(18.dp)
        )
    }
}

@Composable
private fun AudioActionButton(
    icon: ImageVector,
    label: String,
    value: String?,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        color = tokens.discSurface,
        contentColor = playerContentColor(tokens, playerTheme),
        border = BorderStroke(1.dp, tokens.border)
    ) {
        Row(
            // vc190 Note 6: chip padding/spacing/icon restored to the vc188
            // values (12/9dp, 6dp, 18dp) — the vc189 trims inside the Note 31
            // pill restructure had no per-place ask.
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(18.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
            if (value != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    color = playerSecondaryColor(tokens, playerTheme)
                )
            }
        }
    }
}

/**
 * vc203 Note 12 addendum: a transport seek button's face — the
 * rewind / fast-forward arrow with the SET interval as a number
 * under it. Material's numbered glyphs (Replay10, Forward10, ...)
 * exist only for a few preset values and are exactly how the static
 * "10" shipped; drawing the number as text makes every value —
 * preset 5, preset 10, any custom value — show what it jumps.
 */
@Composable
private fun SeekStepGlyph(forward: Boolean, seconds: Int, compact: Boolean = false) {
    val label = seekStepLabel(seconds)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = if (forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
            contentDescription = if (forward) "Forward $label seconds" else "Back $label seconds",
            modifier = Modifier.size(if (compact) 18.dp else 20.dp)
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * vc240 landscape transport ink: a 40dp visual disc centred in the
 * button's 48dp touch target. Portrait renders the content bare, on
 * the button's own container disc, exactly as before.
 */
@Composable
private fun TransportDisc(
    compact: Boolean,
    container: Color,
    content: @Composable () -> Unit
) {
    if (compact) {
        Box(
            modifier = Modifier.size(40.dp).background(container, CircleShape),
            contentAlignment = Alignment.Center
        ) { content() }
    } else {
        content()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransportRow(
    compact: Boolean = false,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    pillEnabled: Boolean,
    player: Player,
    playing: Boolean,
    ended: Boolean,
    waiting: Boolean,
    seekStepSeconds: Int,
    onInteraction: () -> Unit,
    onPreviousFile: () -> Unit,
    onNextFile: () -> Unit,
    hasNextFile: Boolean,
    modifier: Modifier = Modifier
) {
    // Arc-feel (Slice 10b): the five transport controls sit in ONE grouped,
    // rounded, tinted cluster surface; buttons, order and callbacks unchanged.
    // vc189 Note 31: the pill is a user option. Pill ON = the cluster sits on
    // the Surface slab; pill OFF = the identical Row floating over the
    // bottom scrim. Only the backdrop changes — positions, sizes, spacing
    // and callbacks are the same either way. On the pill, the buttons' discs
    // take the pill's own surface colour with NO alpha override: the old
    // .copy(alpha = TRANSPORT_ALPHA) REPLACED the token's alpha with 0.7,
    // so on a translucent pill the buttons rendered as near-opaque black
    // discs fighting the glass (Note 31's original observation). Floating,
    // the discs are fully transparent — glyphs only over the scrim.
    // vc235 item 4: discs carry their own glass backing in BOTH pill
    // states — pill OFF no longer floats bare glyphs over the scene.
    // The pill choice now only adds/removes the shared slab behind them.
    val buttonContainer = tokens.discSurface
    val cluster: @Composable () -> Unit = {
    Row(
        // vc190 Note 6: row padding/spacing restored to the vc188 values
        // (12/6dp, 12dp) — see the AudioActionButton note above.
        modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // vc238 item 12: Previous always enabled at full strength.
        IconButton(
            onClick = { onInteraction(); onPreviousFile() },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (compact) Color.Transparent else buttonContainer,
                contentColor = playerContentColor(tokens, playerTheme)
            ),
            modifier = if (compact) Modifier.size(48.dp) else Modifier
        ) {
            TransportDisc(compact = compact, container = buttonContainer) {
                Icon(
                    Icons.Filled.SkipPrevious,
                    contentDescription = "Previous file",
                    modifier = if (compact) Modifier.size(22.dp) else Modifier
                )
            }
        }
        IconButton(
            onClick = {
                onInteraction()
                player.seekTo(
                    (player.currentPosition - seekStepMillis(seekStepSeconds)).coerceAtLeast(0)
                )
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (compact) Color.Transparent else buttonContainer,
                contentColor = playerContentColor(tokens, playerTheme)
            ),
            modifier = if (compact) Modifier.size(48.dp) else Modifier
        ) {
            // vc203 Note 12 addendum: the number shown is the set
            // interval itself (seekStepLabel), and the jump above
            // uses that same value — the old Replay10 glyph and the
            // fixed 10 s step showed and jumped 10 while the setting
            // said 5.
            TransportDisc(compact = compact, container = buttonContainer) {
                SeekStepGlyph(forward = false, seconds = seekStepSeconds, compact = compact)
            }
        }
        FilledIconButton(
            onClick = {
                onInteraction()
                when {
                    ended -> {
                        player.seekTo(0)
                        player.play()
                    }

                    player.isPlaying -> player.pause()
                    else -> player.play()
                }
            },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = buttonContainer,
                contentColor = playerContentColor(tokens, playerTheme)
            ),
            modifier = Modifier.size(if (compact) 48.dp else PLAY_BUTTON_SIZE)
        ) {
            // vc278: buffering ring around the glyph, never
            // morphing the play/pause icon into a spinner.
            Box(contentAlignment = Alignment.Center) {
                if (waiting) {
                    androidx.compose.material3
                        .CircularProgressIndicator(
                            color = LocalContentColor.current,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(
                                if (compact) 42.dp else 52.dp
                            )
                        )
                }
                Icon(
                    imageVector = when {
                        ended -> Icons.Filled.Replay
                        playing -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    },
                    contentDescription = when {
                        ended -> stringResource(Res.string.player_replay)
                        playing -> stringResource(Res.string.player_pause)
                        else -> stringResource(Res.string.player_play)
                    },
                    modifier = Modifier.size(if (compact) 28.dp else PLAY_ICON_SIZE)
                )
            }
        }
        IconButton(
            onClick = {
                onInteraction()
                val limit = player.duration.coerceAtLeast(0)
                val target = player.currentPosition +
                    seekStepMillis(seekStepSeconds)
                player.seekTo(
                    if (limit > 0L) target.coerceAtMost(limit)
                    else target.coerceAtLeast(0L)
                )
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (compact) Color.Transparent else buttonContainer,
                contentColor = playerContentColor(tokens, playerTheme)
            ),
            modifier = if (compact) Modifier.size(48.dp) else Modifier
        ) {
            TransportDisc(compact = compact, container = buttonContainer) {
                SeekStepGlyph(forward = true, seconds = seekStepSeconds, compact = compact)
            }
        }
        IconButton(
            modifier = if (compact) Modifier.size(48.dp) else Modifier,
            enabled = hasNextFile,
            onClick = { onInteraction(); onNextFile() },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (compact) Color.Transparent else buttonContainer,
                contentColor = playerContentColor(tokens, playerTheme),
                // vc238 item 12: disabled Next dims only its glyph;
                // the disc stays full strength.
                disabledContainerColor = if (compact) Color.Transparent else buttonContainer,
                disabledContentColor =
                    playerContentColor(tokens, playerTheme).copy(alpha = 0.4f)
            )
        ) {
            TransportDisc(compact = compact, container = buttonContainer) {
                Icon(
                    Icons.Filled.SkipNext,
                    contentDescription = "Next file",
                    modifier = if (compact) Modifier.size(22.dp) else Modifier
                )
            }
        }
    }
    }
    if (pillEnabled) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.extraLarge,
            color = tokens.surface,
            contentColor = playerContentColor(tokens, playerTheme),
            border = BorderStroke(1.dp, tokens.border)
        ) { cluster() }
    } else {
        Box(modifier = modifier) { cluster() }
    }
}

/** The aspect-cycle tray control, showing the current mode's name. */
@Composable
private fun AspectButton(
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    mode: PlayerResizeMode,
    onClick: () -> Unit,
    button: PlayerTopRowButton? = null,
    compact: Boolean = false
) {
    ControlButton(
        tokens = tokens,
        playerTheme = playerTheme,
        button = button,
        compact = compact,
        icon = mode.outlinedIcon(),
        description = mode.description,
        label = mode.shortLabel,
        onClick = onClick
    )
}

/** vc240 outlined glyph per resize mode (Fit / Crop / Stretch). */
private fun PlayerResizeMode.outlinedIcon(): ImageVector = when (this) {
    PlayerResizeMode.FIT -> Icons.Outlined.FitScreen
    PlayerResizeMode.ZOOM -> Icons.Outlined.Crop
    PlayerResizeMode.FILL -> Icons.Outlined.CropFree
}

/** vc240 outlined glyph per rotation state (same set Arc uses). */
private fun PlayerRotation.outlinedIcon(): ImageVector = when (this) {
    PlayerRotation.AUTO -> Icons.Outlined.ScreenRotation
    PlayerRotation.LANDSCAPE -> Icons.Outlined.ScreenLockLandscape
    PlayerRotation.PORTRAIT -> Icons.Outlined.ScreenLockPortrait
}

/**
 * One labelled row in the "More" sheet: icon + name + current value, tap
 * to open its picker. vc235 item 6 (text placement ONLY — list, contents
 * and order unchanged): label and value stack in one column, the value
 * under its label, so a long value (audio track, subtitle track, queue
 * position) can never wrap over the label again. The full value stays
 * reachable in the row's own picker sheet.
 */
@Composable
private fun MoreRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            },
            modifier = Modifier.size(22.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                },
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            if (value != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** One labelled toggle row in the "More" sheet (item 6 placement). */
@Composable
private fun MoreToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 12.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * One tray control (vc240): a squircle inside the glass tray, never a
 * circle. Inactive is transparent — the tray is the backing, at the
 * tokens.surface glass alpha — active is the accent surface with the
 * filled glyph twin. A per-button custom colour still wins its cell,
 * and every glyph colour passes the readable guard against the
 * surface it actually sits on. Touch is always a 48dp cell; the ink
 * is 44dp portrait / 36dp landscape. Labels (speed, Fit, timer
 * countdown, video scale, seek interval, queue) are 13sp medium on
 * one line. Disabled keeps its cell, glyph at 0.38 alpha, no fill.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControlButton(
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    button: PlayerTopRowButton? = null,
    label: String? = null,
    compact: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val custom = button?.let {
        LocalPlayerCustomColors.current[
            PlayerCustomColorsCodec.buttonKey(it, active)
        ]
    }
    val fill = when {
        custom != null -> Color(custom).let { picked ->
            picked.copy(alpha = picked.alpha.coerceIn(tokens.discSurface.alpha, 0.92f))
        }
        active -> tokens.activeSurface
        else -> Color.Transparent
    }
    // The glyph reads on the fill when there is one, on the tray
    // surface when the cell is transparent.
    val backing = if (fill == Color.Transparent) tokens.surface else fill
    val fallback = if (fill == Color.Transparent) {
        tokens.content
    } else {
        Color(
            readableGlyphArgb(
                compositeArgbOver(
                    fill.toArgb().toLong() and 0xFFFFFFFFL, 0xFF808080L
                )
            )
        )
    }
    val glyph = guardedGlyphColor(
        LocalPlayerIconColor.current.glyphColorOrNull(),
        backing,
        fallback
    )
    val shape = RoundedCornerShape(if (compact) 12.dp else 14.dp)
    Box(
        modifier = Modifier
            .height(PlayerTrayGeometry.TOUCH_CELL_DP.dp)
            .widthIn(min = PlayerTrayGeometry.TOUCH_CELL_DP.dp)
            .clip(shape)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = if (onLongClick != null) {
                    "Loop previous state"
                } else {
                    null
                },
                onLongClick = onLongClick,
                onClick = onClick
            )
            .then(
                if (button != null) {
                    Modifier.testTag(stockTrayButtonTag(button))
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = shape,
            color = fill,
            contentColor = if (enabled) glyph else glyph.copy(alpha = 0.38f),
            border = if (fill == Color.Transparent) {
                null
            } else {
                BorderStroke(1.dp, tokens.border)
            },
            modifier = Modifier
                .height(if (compact) 36.dp else 44.dp)
                .widthIn(min = if (compact) 36.dp else 44.dp)
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (label == null) {
                        0.dp
                    } else if (compact) {
                        8.dp
                    } else {
                        10.dp
                    }
                ),
                horizontalArrangement = Arrangement.spacedBy(
                    if (compact) 4.dp else 6.dp,
                    Alignment.CenterHorizontally
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = description,
                    modifier = Modifier.size(if (compact) 20.dp else 22.dp)
                )
                if (label != null) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Test tag of the stock video glass tray (vc240 geometry proof). */
internal const val STOCK_TRAY_TAG = "stock-video-tray"

/** Test tag of one tray control, by its pin identity. */
internal fun stockTrayButtonTag(button: PlayerTopRowButton): String =
    "stock-tray-" + button.name.lowercase()

private val LocalOverVideo = compositionLocalOf { true }

/** vc189 Note 32: the user's explicit icon-colour choice, provided once at the controls root. */
private val LocalPlayerIconColor = compositionLocalOf { PlayerIconColor.THEME_DEFAULT }

/** vc235 item 8: parsed custom player colours, provided once at the controls root. */
private val LocalPlayerCustomColors = compositionLocalOf<Map<String, Long>> { emptyMap() }

/**
 * Over video the resolved [PlayerTokens] drive the chrome; on the audio
 * page the dark form keeps the app scheme colours (its stage is the app
 * surface, not a video scene), the light form uses its tokens. vc235:
 * AUTO resolves through tokens.lightForm, and the explicit icon colour
 * is applied only where it reads on the disc backing (item 4 guard).
 */
@Composable
private fun playerSurfaceColor(tokens: PlayerTokens, playerTheme: PlayerTheme): Color =
    if (LocalOverVideo.current || tokens.lightForm || playerTheme == PlayerTheme.TRANSPARENT) {
        tokens.surface
    } else {
        MaterialTheme.colorScheme.surface
    }

@Composable
private fun playerContentColor(tokens: PlayerTokens, playerTheme: PlayerTheme): Color {
    val base = if (LocalOverVideo.current || tokens.lightForm ||
        playerTheme == PlayerTheme.TRANSPARENT
    ) {
        tokens.content
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    return guardedGlyphColor(
        LocalPlayerIconColor.current.glyphColorOrNull(),
        tokens.discSurface,
        base
    )
}

@Composable
private fun playerSecondaryColor(tokens: PlayerTokens, playerTheme: PlayerTheme): Color =
    if (LocalOverVideo.current || tokens.lightForm || playerTheme == PlayerTheme.TRANSPARENT) {
        tokens.secondary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

private const val PROGRESS_INTERVAL_MS = 250L
private const val SEEK_TOLERANCE_MS = 500L

/**
 * Note 37: the embedded-lyrics sheet. Synced lyrics (real timestamps only)
 * highlight the line being sung and auto-scroll to it, driven by the
 * player's own position state; untimed lyrics render plainly and are
 * labelled unsynced — timings are never estimated.
 */
@Composable
private fun LyricsSheetContent(
    state: LyricsState,
    positionMs: Long,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    onSeekToLine: ((Long) -> Unit)? = null,
    /** vc211: the manual source picker's enabled labels + pick callback. */
    sourceOptions: List<String> = emptyList(),
    onPickSource: ((String) -> Unit)? = null,
    /** vc215: romanization language toggles for the sheet's readings. */
    romanizationLanguages: Set<String> = emptySet(),
    /** vc258: picker state/actions + More-sheet open signal. */
    pickerState: LyricsPickerUiState = LyricsPickerUiState(),
    pickerActions: LyricsPickerActions = LyricsPickerActions(),
    pickerOpenSignal: Int = 0,
    lyricsTextScale: Float = 1.0f,
    onLyricsTextScaleChange: ((Float) -> Unit)? = null
) {
    // vc235 item 11: this sheet sits on the scheme sheet container, not
    // over video — its text takes scheme colours, never the dark-stage
    // token white that vanished on light surfaces.
    val lyricsContent = MaterialTheme.colorScheme.onSurface
    val lyricsSecondary = MaterialTheme.colorScheme.onSurfaceVariant
    // vc258: the picker is a mode of THIS sheet, opened from the
    // always-visible source entry below (or the More-sheet row via
    // [pickerOpenSignal]). It is NOT keyed on [state]: settling a
    // result must not yank the picker away mid-search; picking a row
    // closes it explicitly.
    var showSourcePicker by remember { mutableStateOf(false) }
    LaunchedEffect(pickerOpenSignal) {
        if (pickerOpenSignal > 0) showSourcePicker = true
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 560.dp)
            .navigationBarsPadding()
            .imePadding()
    ) {
        Text(
            text = stringResource(Res.string.player_lyrics),
            style = MaterialTheme.typography.titleMedium,
            color = lyricsContent,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        if (showSourcePicker) {
            LyricsSourcePicker(
                picker = pickerState,
                actions = pickerActions,
                contentColor = lyricsContent,
                secondaryColor = lyricsSecondary,
                onClose = { showSourcePicker = false },
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                timingOffsetMs = pickerState.perSongOffsetMs,
                onTimingOffsetChange = pickerActions.onSetPerSongOffsetMs
            )
        } else {
            // vc258: ALWAYS-visible explicit source entry, every state
            // (embedded / online / none / loading / unavailable), with
            // the current origin under it. This replaces vc257's
            // online-only tappable label.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                LyricsSourceEntryRow(
                    picker = pickerState,
                    contentColor = lyricsContent,
                    secondaryColor = lyricsSecondary,
                    onOpen = { showSourcePicker = true },
                    modifier = Modifier.weight(1f)
                )
                if (onLyricsTextScaleChange != null) {
                    LyricsTextSizeControl(
                        scale = lyricsTextScale,
                        contentColor = lyricsContent,
                        secondaryColor = lyricsSecondary,
                        onScaleChange = onLyricsTextScaleChange
                    )
                }
            }
            when (state) {
                LyricsState.Idle, LyricsState.Loading -> LyricsLoadingMessage(
                    stageLabel = pickerState.loadingStageLabel,
                    contentColor = lyricsContent
                )

                LyricsState.None -> Text(
                    text = stringResource(Res.string.player_lyrics_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = lyricsSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )

                LyricsState.Unavailable -> Text(
                    text = stringResource(Res.string.player_lyrics_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = lyricsSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )

                // vc211: a manual pick missed — say so against the PICKED
                // source (never dressed up as another source's result).
                is LyricsState.NotFoundOnSource -> Text(
                    text = stringResource(
                        if (state.failed) {
                            Res.string.player_lyrics_source_unreachable
                        } else {
                            Res.string.player_lyrics_not_found_on_source
                        },
                        state.sourceLabel
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = lyricsSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )

                is LyricsState.Found -> LyricsLines(
                    content = state.content,
                    positionMs = positionMs,
                    tokens = tokens,
                    playerTheme = playerTheme,
                    // vc258: origin lives in the entry row above; the
                    // in-list label would duplicate it.
                    sourceLabel = null,
                    romanizationLanguages = romanizationLanguages,
                    onSeekToLine = onSeekToLine,
                    onSourceLabelClick = null,
                    contentColorOverride = lyricsContent,
                    secondaryColorOverride = lyricsSecondary,
                    accentColorOverride = MaterialTheme.colorScheme.primary,
                    surfaceColor = tokens.sheetContainer,
                    // vc258: bounded by the sheet column so the entry
                    // row + list + volume footer never overlap/clip.
                    modifier = Modifier.weight(1f, fill = false),
                    textScale = lyricsTextScale
                )
            }
        }
    }
}

/**
 * vc200 Item 9: the lyrics rendering of the lyrics section (the Lyrics
 * chip's bottom sheet). vc204: the audio stage's inline copy is gone —
 * the main screen carries no lyrics — so this is now the ONE lyrics
 * surface, unchanged: synced highlight/auto-scroll, tap-a-line seek,
 * free scroll.
 */
@Composable
internal fun LyricsLines(
    content: LyricsContent,
    positionMs: Long,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    sourceLabel: String? = null,
    modifier: Modifier = Modifier,
    /** vc202 W2 note 3(a): tap-to-seek for synced lines; null = no seek
     * wired (the line taps then do nothing, as for unsynced lyrics). */
    onSeekToLine: ((Long) -> Unit)? = null,
    /** vc211: when wired, the source label becomes the manual source
     * picker's entry point (tap → picker), marked with a drop-down
     * caret in the label's own visual language; null = the label is
     * the plain read-only marker it has always been. */
    onSourceLabelClick: (() -> Unit)? = null,
    /** vc215: the user's romanization language toggles (Settings →
     * Playback). Synced lines in an enabled script get a Latin-script
     * reading under the line. Display-only; empty = off. */
    romanizationLanguages: Set<String> = emptySet(),
    /** vc235 item 11: colours readable on the surface the lyrics actually
     * sit on (sheet container / alt-style card). Null = token colours.
     * This is what kills white-on-light lyrics: the caller names its
     * surface colours instead of the dark-stage token defaults. */
    contentColorOverride: Color? = null,
    secondaryColorOverride: Color? = null,
    accentColorOverride: Color? = null,
    surfaceColor: Color? = null,
    /** vc265: Aa text-size scale, applied live to every line. */
    textScale: Float = 1.0f,
    /** vc265 speed rules: frame-rate lyric position from the
     * extrapolated clock (alt styles). Read in the draw phase and by
     * a derived active-line index only, so 60 fps word fill never
     * recomposes the list. Null = the poll-rate [positionMs] drives
     * everything, as the stock sheet has always done. */
    positionState: State<Long>? = null
) {
    val lyricsContent = contentColorOverride ?: playerContentColor(tokens, playerTheme)
    val lyricsSecondary = secondaryColorOverride ?: playerSecondaryColor(tokens, playerTheme)
    val lyricsAccent = if (accentColorOverride != null && surfaceColor != null) {
        Color(
            com.drdisagree.teledrive.domain.model.ensureReadableArgb(
                accentColorOverride.toArgbLong(),
                surfaceColor.toArgbLong(),
                minRatio = 3.0
            )
        )
    } else {
        accentColorOverride ?: tokens.accent
    }
    // vc212 (vc211 Note 5 tweak): UNSYNCED lyrics leave this shared
    // composable here and render through their own extracted path
    // (UnsyncedLyricsLines below) — one selectable, freely scrollable
    // text block with the platform selection toolbar. Everything below
    // this branch is the SYNCED path and is unchanged: per-line
    // LazyColumn, highlight/auto-scroll, tap-a-line-to-jump.
    if (!content.synced) {
        UnsyncedLyricsLines(
            content = content,
            tokens = tokens,
            playerTheme = playerTheme,
            sourceLabel = sourceLabel,
            modifier = modifier,
            onSourceLabelClick = onSourceLabelClick,
            contentColorOverride = lyricsContent,
            secondaryColorOverride = lyricsSecondary,
            textScale = textScale
        )
        return
    }
    // vc202 W2 note 3(c): ONE self-contained, bounded region. Before this
    // the caller's sizing modifier landed only on the inner LazyColumn
    // while the source/unsynced labels were emitted as loose siblings in
    // the caller's column and the list had no bottom content padding, so
    // the region's true extent was never the space the stage reserved
    // for it and a line could render flush against — visually behind —
    // the controls chips row. Now [modifier] bounds the whole region
    // (labels + list) exactly once, and the list pads its own content.
    // vc215: per-line Latin-script readings for the enabled languages,
    // computed once per (content, toggles) — the pure decision layer
    // (LyricsState.lyricsRomanizations) with the platform ICU engine
    // injected. Readings are display data; content is never modified.
    val romanizations = remember(content, romanizationLanguages) {
        lyricsRomanizations(content, romanizationLanguages) { text, script ->
            LyricsRomanizer.romanize(text, script)
        }
    }
    // vc265 speed rules: cached lyric layout per song/width/text-size.
    // Word char ranges are built once; a frame only moves the fill
    // edge over the active line (SweepLyricLine), and LazyColumn
    // already composes visible lines only.
    var lyricsWidthPx by remember { mutableIntStateOf(0) }
    val lineLayouts = remember(content, lyricsWidthPx, textScale) {
        PlayerCoverCache.lyricLayouts.getOrBuild(
            LyricLayoutKey(
                songKey = lyricSongKey(content.lines),
                widthPx = lyricsWidthPx,
                textScaleBucket = lyricTextScaleBucket(textScale)
            ),
            content.lines
        ).first
    }
    val effectivePositionState = positionState ?: rememberUpdatedState(positionMs)
    Box(
        modifier = modifier.onSizeChanged { lyricsWidthPx = it.width }
    ) {
        // vc202 fix: the lyrics scroll state lives in the Box scope, not
        // inside the Column below — the return pill is a direct Box child
        // (it needs the BoxScope BottomCenter alignment to overlay the
        // bounded region's bottom edge), so state declared inside the
        // Column lambda is invisible to it and failed compilation.
        val listState = rememberLazyListState()
        // vc265 speed rules: the active line is derived state — frame
        // position updates notify only when the line actually changes.
        val activeIndex by remember(content, effectivePositionState) {
            derivedStateOf {
                if (content.synced) {
                    activeLyricIndex(content.lines, effectivePositionState.value)
                } else {
                    -1
                }
            }
        }
        // vc202 W2 note 3(b): free scrolling, modelled on the
        // reference players (Spotify-style take-control; Cantus /
        // CueWee lyrics views). A genuine user drag suspends
        // auto-scroll — programmatic scrolls emit no DragInteraction,
        // so only the user's own drags suspend — and following stays
        // suspended while the song plays on, until the user taps
        // the return pill below or taps a line to seek. No timer
        // ever yanks the view back.
        var follow by remember(content) { mutableStateOf(LyricsFollowState()) }
        LaunchedEffect(listState) {
            listState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    follow = lyricsFollowOnUserScroll(follow)
                }
            }
        }
        // vc265: smooth scroll keeping the current line in the focus
        // area (~37% down), not flush at the top. The viewport height
        // is read from the list layout once known; before that the
        // plain scroll still lands on the correct line.
        LaunchedEffect(activeIndex, follow) {
            if (lyricsShouldAutoScroll(follow, content.synced, activeIndex)) {
                val viewportPx = listState.layoutInfo.viewportSize.height
                listState.animateScrollToItem(
                    activeIndex,
                    scrollOffset = if (viewportPx > 0) {
                        lyricsScrollOffsetPx(viewportPx)
                    } else {
                        0
                    }
                )
            }
        }
        Column(modifier = Modifier.fillMaxSize()) {
            // vc191 S8: fetched lyrics carry their honest source marker
            // (e.g. "Lyrics from LRCLIB"); embedded lyrics pass null.
            // vc211: with the source picker wired, the same label is the
            // picker's entry point — same text, same style and colours,
            // plus a caret; the row wraps its content, so nothing else
            // in the region moves or overlaps.
            if (sourceLabel != null) {
                if (onSourceLabelClick != null) {
                    Row(
                        modifier = Modifier
                            .clickable { onSourceLabelClick() }
                            .padding(horizontal = 24.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = lyricsSecondary
                        )
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                            tint = lyricsSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = lyricsSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }
            }
            if (!content.synced) {
                Text(
                    text = stringResource(Res.string.player_lyrics_unsynced),
                    style = MaterialTheme.typography.labelMedium,
                    color = lyricsSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                // Bottom padding inside the scroll area: the last lines
                // can scroll fully into the region, never under its edge.
                contentPadding = PaddingValues(
                    start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp
                )
            ) {
                itemsIndexed(
                    content.lines,
                    // vc265: stable keys — a line keeps its identity
                    // across line changes, so Compose never reuses a
                    // row for a different line mid-scroll (ghosting).
                    key = { index, line ->
                        lyricsLineKey(index, line.timeMs, line.text)
                    }
                ) { index, line ->
                    val active = index == activeIndex
                    // vc202 W2 note 3(a): only a synced line has a seek
                    // target; unsynced lines get no click action at all
                    // (their timings are never estimated).
                    val seekTarget = lyricSeekTargetMs(content, index)
                    // vc215: the row is a column — the line, plus its
                    // Latin-script reading under it when romanization
                    // produced one. The seek tap covers the whole row;
                    // position, follow and scroll behaviour unchanged.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (seekTarget != null && onSeekToLine != null) {
                                    Modifier.clickable {
                                        follow = lyricsFollowOnLineSeek(follow)
                                        onSeekToLine(seekTarget)
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 6.dp)
                    ) {
                        // vc265: ONE weight for every line. SemiBold-only
                        // -current re-wrapped lines at each change and
                        // the height jump ghosted outgoing/incoming
                        // lines through each other. Current is bold
                        // near-black (content colour, full alpha);
                        // past/future are grey as a group.
                        val baseStyle = MaterialTheme.typography.bodyLarge
                        // vc273 point 18c: shared base size x his
                        // Aa scale, same in every style.
                        val lineStyle = baseStyle.copy(
                            fontWeight = androidx.compose.ui.text.font
                                .FontWeight.SemiBold,
                            fontSize = lyricsFontSizeSp(textScale).sp,
                            lineHeight = lyricsLineHeightSp(textScale).sp
                        )
                        // vc270: every active synced line sweeps —
                        // word-timed by word, line-synced across
                        // its interval (stock + Limusic/Classic +
                        // Expressive + Immersive + Arc share this).
                        if (active) {
                            // vc265 word-by-word sweep with partial-word
                            // fill, speed-rules rendering: dim + lit
                            // copies of the SAME cached layout, the lit
                            // copy clipped at the fill edge in the draw
                            // phase. No AnnotatedString rebuild, no
                            // re-shape or re-wrap per frame; timings are
                            // the source's own, never derived.
                            SweepLyricLine(
                                layout = lineLayouts[index],
                                style = lineStyle,
                                litColor = lyricsContent,
                                dimColor = lyricsContent.copy(
                                    alpha = lyricsLineAlpha(isCurrent = false)
                                ),
                                positionState = effectivePositionState
                            )
                        } else {
                            Text(
                                text = line.text,
                                style = lineStyle,
                                color = lyricsContent.copy(
                                    alpha = lyricsLineAlpha(isCurrent = active)
                                )
                            )
                        }
                        val reading = romanizations.getOrNull(index)
                        if (reading != null) {
                            Text(
                                text = reading,
                                style = MaterialTheme.typography.bodyMedium,
                                color = lyricsSecondary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
                // vc215: the source's own credit line (e.g. Unison's
                // submitter credit, which its terms require) — a small
                // footer after the last line, never a lyrics line.
                val credit = content.credit
                if (credit != null) {
                    item {
                        Text(
                            text = credit,
                            style = MaterialTheme.typography.labelMedium,
                            color = lyricsSecondary,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }
            }
            // vc273 point 18d: return chip in layout under the
            // list, never overlaid on a lyric line.
        // The return affordance: shown only while the user holds the
        // scroll (pure predicate in LyricsState.kt, unit-tested).
            if (lyricsShouldShowReturnToCurrentLine(follow, content.synced, activeIndex)) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
            Surface(
                onClick = { follow = lyricsFollowOnReturnToCurrentLine(follow) },
                shape = MaterialTheme.shapes.extraLarge,
                color = playerSurfaceColor(tokens, playerTheme),
                contentColor = lyricsContent,
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(Res.string.player_lyrics_back_to_current_line),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
                }
            }
        }
        // vc258: draggable scrollbar on the lyrics list; grabbing it
        // pauses auto-follow exactly like a user drag, and the
        // Back-to-current-line pill below restores following.
        DesktopVerticalScrollbar(
            state = listState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            onUserDragStart = { follow = lyricsFollowOnUserScroll(follow) }
        )
    }
}

/**
 * vc265 speed rules: the active word-timed line. Two copies of one
 * cached text layout — dim under, lit over — and the lit copy is
 * clipped at the sweep fill edge inside the draw phase, per visual
 * line band (wrapped lines fill band by band; RTL fills from the
 * right). A frame therefore paints only this line's clip edge: no
 * string rebuild, no re-shape, no re-wrap, no recomposition.
 */
@Composable
private fun SweepLyricLine(
    layout: LyricLineLayout,
    style: TextStyle,
    litColor: Color,
    dimColor: Color,
    positionState: State<Long>
) {
    var textLayout by remember(layout, style) {
        mutableStateOf<TextLayoutResult?>(null)
    }
    // vc265: the sweep is draw-phase clip, so no span styles exist
    // for semantics/tests to read. Expose the sung-word count as
    // stateDescription via derivedStateOf — it recomposes only at
    // word boundaries, never per position poll.
    val sungWords by remember(layout) {
        derivedStateOf {
            layout.words.count { positionState.value >= it.startMs }
        }
    }
    Box(
        modifier = Modifier.semantics {
            stateDescription =
                "lyrics sweep sung $sungWords of ${layout.words.size}"
        }
    ) {
        Text(
            text = layout.text,
            style = style,
            color = dimColor,
            onTextLayout = { textLayout = it }
        )
        Text(
            text = layout.text,
            style = style,
            color = litColor,
            // vc270 guardian fix: the lit copy is paint only — the
            // dim copy above already carries the line's text in
            // semantics. Without this the active line reads twice
            // (screen reader + vc218 romanization row found 2 nodes
            // once line-synced lines started sweeping too).
            modifier = Modifier.clearAndSetSemantics { }.drawWithContent {
                val result = textLayout ?: return@drawWithContent
                val charPos = lyricSweepCharPosition(layout, positionState.value)
                if (charPos <= 0f) return@drawWithContent
                val rtl = layout.text.isNotEmpty() &&
                    result.getParagraphDirection(0) == ResolvedTextDirection.Rtl
                for (visualLine in 0 until result.lineCount) {
                    val lineStart = result.getLineStart(visualLine)
                    val lineEnd = result.getLineEnd(visualLine)
                    val top = result.getLineTop(visualLine)
                    val bottom = result.getLineBottom(visualLine)
                    when {
                        charPos >= lineEnd -> clipRect(top = top, bottom = bottom) {
                            this@drawWithContent.drawContent()
                        }
                        charPos > lineStart -> {
                            val charIndex = charPos.toInt()
                                .coerceIn(lineStart, maxOf(lineStart, lineEnd - 1))
                            val fraction = (charPos - charIndex).coerceIn(0f, 1f)
                            val x0 = result.getHorizontalPosition(
                                charIndex, usePrimaryDirection = true
                            )
                            val x1 = result.getHorizontalPosition(
                                minOf(charIndex + 1, layout.text.length),
                                usePrimaryDirection = true
                            )
                            val edgeX = x0 + (x1 - x0) * fraction
                            if (rtl) {
                                clipRect(left = edgeX, top = top, bottom = bottom) {
                                    this@drawWithContent.drawContent()
                                }
                            } else {
                                clipRect(right = edgeX, top = top, bottom = bottom) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                        }
                    }
                }
            }
        )
    }
}

/**
 * vc212 (vc211 Note 5 tweak): the UNSYNCED lyrics rendering — extracted
 * out of [LyricsLines] so the synced path above stays byte-for-byte the
 * vc205/vc211 behaviour. What was dead before: the unsynced lines went
 * through the synced LazyColumn as individual plain `Text`s — no
 * `SelectionContainer` anywhere in the lyrics sheet, so a long-press
 * selected nothing, no Copy / Select-all toolbar ever appeared, and no
 * line carried any interaction at all ("just plain white, like I can't
 * do anything with this one").
 *
 * Delivered interaction set, labelled honestly: FREE SCROLL + LONG-PRESS
 * TEXT SELECTION with the standard platform selection toolbar (Copy,
 * Select all). No tap-to-jump and no fake sync: untimed lyrics have no
 * timestamps and timings are never estimated (Note 37 hard rule).
 *
 * Shape: the lines render as ONE text block ([LyricsContent.plainText],
 * line-for-line) inside a [SelectionContainer] — selection therefore
 * spans lines and Select-all selects the whole song, which per-line
 * items in a LazyColumn could never offer. Scroll is a plain
 * `verticalScroll` column, the same scroll-inside-a-sheet pattern this
 * file's playback-speed ModalBottomSheet already uses: the scroll state
 * participates in nested scrolling, so a drag on the text scrolls the
 * text first and the sheet's own drag/dismiss handling only takes over
 * at the scroll edge — the sheet does not swallow the text's gestures,
 * and the drag handle keeps its own. The "Unsynced lyrics" honest label
 * and the source label (with the vc211 source-picker tap when wired)
 * render exactly as on the synced path.
 */
@Composable
private fun UnsyncedLyricsLines(
    content: LyricsContent,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    sourceLabel: String? = null,
    modifier: Modifier = Modifier,
    onSourceLabelClick: (() -> Unit)? = null,
    contentColorOverride: Color? = null,
    secondaryColorOverride: Color? = null,
    textScale: Float = 1.0f
) {
    val lyricsContent = contentColorOverride ?: playerContentColor(tokens, playerTheme)
    val lyricsSecondary = secondaryColorOverride ?: playerSecondaryColor(tokens, playerTheme)
    val interaction = unsyncedLyricsInteraction(content) ?: return
    val scrollState = rememberScrollState()
    Column(modifier = modifier.fillMaxSize()) {
        if (sourceLabel != null) {
            if (onSourceLabelClick != null) {
                Row(
                    modifier = Modifier
                        .clickable { onSourceLabelClick() }
                        .padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = lyricsSecondary
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = lyricsSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = lyricsSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
        }
        Text(
            text = stringResource(Res.string.player_lyrics_unsynced),
            style = MaterialTheme.typography.labelMedium,
            color = lyricsSecondary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
        )
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Text(
                text = interaction.selectableText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = lyricsFontSizeSp(textScale).sp,
                    lineHeight = lyricsLineHeightSp(textScale).sp
                ),
                color = lyricsContent,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (interaction.scrollable) {
                            Modifier.verticalScroll(scrollState)
                        } else {
                            Modifier
                        }
                    )
                    // Padding inside the scroll area: the last lines
                    // scroll fully into the region, never under its edge.
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp)
            )
        }
        // vc215: the source credit (see LyricsLines) — under the text
        // block, outside the selection container.
        val credit = content.credit
        if (credit != null) {
            Text(
                text = credit,
                style = MaterialTheme.typography.labelMedium,
                color = lyricsSecondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
            )
        }
    }
}

private val THUMB_WIDTH = 5.dp
private val THUMB_HEIGHT = 26.dp
private val PLAY_BUTTON_SIZE = 64.dp
private val PLAY_ICON_SIZE = 32.dp
private val TOP_BAR_HEIGHT = 64.dp

/** ARGB Long form for the shared contrast helpers. */
internal fun Color.toArgbLong(): Long = toArgb().toLong() and 0xFFFFFFFFL
