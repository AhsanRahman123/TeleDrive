package com.drdisagree.teledrive.presentation.preview

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameMillis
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.presentation.components.BufferingPill
import com.drdisagree.teledrive.presentation.components.playerShowsBuffering
import com.drdisagree.teledrive.presentation.preview.LyricsState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_playback_failed
import org.jetbrains.compose.resources.stringResource
import java.io.File
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * vc216: the alternate (Limusic-style) audio player shell. Mirrors Limusic's
 * architecture (blueprint L2): ONE state snapshot + ONE actions set, built
 * here, handed to a pure-view style composable chosen by [style]. Playback
 * lifecycle mirrors MediaPlayer's exactly — own ExoPlayer built from the
 * same two media recipes, reclaim/park through [BackgroundPlaybackController],
 * resume through [PlaybackResumeStore] — so background playback, the
 * mini-player and resume behave identically to the stock player. The stock
 * player's files are not touched; this composable is only composed when the
 * user picks an alternate style in Settings.
 *
 * Pranto's revised rule for these views ONLY (2026-12-07 02:28): the cover
 * lyric line is implemented faithfully here. vc218: his standing
 * never-auto-hide ruling wins over Limusic's 4 s transport fade — the
 * fade is REMOVED from these views; every view keeps a working transport
 * on screen at all times.
 */
internal data class AltPlayerState(
    val isPlaying: Boolean,
    val ended: Boolean,
    val buffering: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val bufferedMs: Long,
    val title: String,
    val artist: String,
    val album: String,
    val artwork: ImageBitmap?,
    /** vc265 speed rules: tiny pre-blurred cover wash (<=64px, cached
     * per song) for backdrops — never a full-screen full-res blur. */
    val artworkWash: ImageBitmap? = null,
    /** vc265 speed rules: frame-rate lyric position from the
     * extrapolated clock, read only by the lyrics surface (draw phase
     * + derived active line), so frames never recompose the player. */
    val lyricsPositionState: State<Long>? = null,
    val accent: Color,
    val accentDark: Color,
    val shuffle: Boolean,
    val repeatAll: Boolean,
    val repeatOne: Boolean,
    val speed: Float,
    val volume: Float,
    val sleepDeadlineMs: Long,
    val sleepTimerPresetMinutes: Int = 0,
    /** vc218 D26: the persisted background-playback setting, shown and
     * flipped by every style's own menu (the stock chips row's toggle). */
    val backgroundPlayback: Boolean,
    val queueItems: List<String>,
    val currentQueueIndex: Int,
    /** vc270: folder/album name for the header file count
     * ("1/168 Tina Kitsune"); blank on routes with no folder. */
    val folderName: String = "",
    /**
     * vc238 item 12: whether a previous FILE target exists (shuffle
     * history / linear / repeat-all wrap). It feeds the engine's
     * Previous decision only — layouts never gate Previous on it,
     * because Previous always works (restart fallback).
     */
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val lyricsState: LyricsState?,
    val lyricsPositionMs: Long,
    /** vc265: Aa lyrics text-size scale + queue Autoplay toggle. */
    val lyricsTextScale: Float = 1.0f,
    /** vc278 Note 52: lyrics weight/font choices from Settings. */
    val lyricsFontWeight: String = "SemiBold",
    val lyricsFontFamily: String = "Sans",
    val queueAutoplay: Boolean = true,
    /** EFFECTIVE offset (global + per-song): highlight + tap-seek. */
    val lyricsSyncOffsetMs: Long,
    /** GLOBAL offset alone: the More-sheet stepper shows/writes this. */
    val lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    val lyricsVisibleEnabled: Boolean,
    /** vc235 item 10: parity fields (defaults keep old constructions). */
    val audioTracks: List<PlayerTrack> = emptyList(),
    val seekStepSeconds: Int = 10,
    /** vc235 Arc: host favourite state; null = route has no favourite
     * record (archive/local), so Arc hides the heart. */
    val isFavourite: Boolean? = null,
    /** vc235 Arc: the live ExoPlayer audio session, for the equalizer
     * sheet's platform effects; 0 until the player exists. */
    val audioSessionId: Int = 0,
    /** vc235 Arc: the timer sheet's "End of the song" is armed — playback
     * pauses at the end of this track instead of advancing. */
    val endOfSongTimer: Boolean = false,
    /** vc240: plain playback error words, or null. Replaces buffering. */
    val error: String? = null
)

internal data class AltPlayerActions(
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSeekTo: (Long) -> Unit,
    val onSeekBy: (Long) -> Unit,
    /** vc270: tap a lyric line = seek there AND play that part
     * (ytm-rs/Metrolist behaviour), even from pause/end. Defaults
     * to the plain seek for hosts that do not wire playback. */
    val onSeekToAndPlay: (Long) -> Unit = onSeekTo,
    val onToggleShuffle: () -> Unit,
    val onToggleRepeatAll: () -> Unit,
    val onToggleRepeatOne: () -> Unit,
    /** vc218 D6: set an exact speed (the chooser's pick), never tap-step. */
    val onSetSpeed: (Float) -> Unit,
    val onSetVolume: (Float) -> Unit,
    /** vc218 D5: arm the sleep timer for [Int] minutes / cancel it — the
     * shared PlayerSession deadline engine does the rest. */
    val onSetSleepTimerMinutes: (Int) -> Unit,
    val onClearSleepTimer: () -> Unit,
    val onToggleBackgroundPlayback: () -> Unit,
    /** vc218 D19: the style's own header collapse/back affordance. */
    val onBack: () -> Unit,
    val onSelectQueueItem: (Int) -> Unit,
    val onLyricsSourcePick: (String) -> Unit,
    val lyricsSourceOptions: List<String>,
    /** vc258: picker state/actions shared by every alt look. */
    val lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    val lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    /** vc215 (merged): the user's romanization toggles, fed to the shared
     * LyricsLines exactly as the stock player's sheet feeds them. */
    val lyricsRomanizationLanguages: Set<String>,
    val playerTheme: PlayerTheme,
    val tokens: PlayerTokens,
    /** vc235 item 10: parity actions. */
    val onSelectAudioTrack: (PlayerTrack) -> Unit = {},
    val onSetSeekStepSeconds: (Int) -> Unit = {},
    val onSetLyricsVisible: (Boolean) -> Unit = {},
    val onSetLyricsSyncOffsetMs: (Long) -> Unit = {},
    val onSetLyricsTextScale: (Float) -> Unit = {},
    val onSetQueueAutoplay: (Boolean) -> Unit = {},
    /** vc235 Arc host file actions; null = not available on this route,
     * and the Arc layout hides the matching control. */
    val onToggleFavourite: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onShowInfo: (() -> Unit)? = null,
    val onRename: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
    /** vc235 Arc: arm/disarm the "End of the song" timer. */
    val onSetEndOfSongTimer: (Boolean) -> Unit = {},
    /** vc240: retry after a playback error (re-prepare + play). */
    val onRetryPlayback: () -> Unit = {}
)

/**
 * vc270: seek target clamp. A known duration clamps into the track;
 * an unknown duration (stream still resolving) must not swallow the
 * seek — vc269 ignored every seek until duration loaded, so tapping
 * a lyric line (or the seek bar) did nothing at all on streamed
 * files. The player itself bounds a seek past the real end.
 */
internal fun altSeekClampMs(targetMs: Long, durationMs: Long): Long =
    if (durationMs > 0L) {
        targetMs.coerceIn(0L, durationMs)
    } else {
        targetMs.coerceAtLeast(0L)
    }

@OptIn(UnstableApi::class)
@Composable
internal fun AltAudioPlayer(
    style: String,
    content: PreviewContent,
    title: String,
    fileId: String,
    dataSourceFactory: TelegramDataSourceFactory,
    isActivePage: Boolean,
    onPreviousFile: () -> Unit = {},
    onNextFile: () -> Unit = {},
    /** vc238 item 12: a previous FILE target exists (shuffle
     *  history / linear / repeat-all wrap). Feeds the Previous
     *  decision only — the button is always enabled. */
    hasPreviousFile: Boolean = false,
    hasNextFile: Boolean = false,
    queueItems: List<String> = emptyList(),
    currentQueueIndex: Int = 0,
    folderName: String = "",
    onSelectQueueItem: (Int) -> Unit = {},
    onPlaybackFinished: () -> Unit = {},
    allowBackgroundPlayback: Boolean = false,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    onBack: () -> Unit = {},
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerPillEnabled: Boolean = true,
    playerBackingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    playerCustomColors: String = "",
    doubleTapSeekSeconds: Int = 10,
    onDoubleTapSeekSecondsChange: (Int) -> Unit = {},
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    onLyricsSyncOffsetChange: (Long) -> Unit = {},
    onPreferredAudioLanguage: (String) -> Unit = {},
    session: PlayerSession = remember { PlayerSession() },
    lyricsState: LyricsState? = null,
    lyricsVisible: Boolean = true,
    lyricsSyncOffsetMs: Long = 0L,
    lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    lyricsTextScale: Float = 1.0f,
    onLyricsTextScaleChange: (Float) -> Unit = {},
    lyricsFontWeight: String = "SemiBold",
    lyricsFontFamily: String = "Sans",
    queueAutoplay: Boolean = true,
    onQueueAutoplayChange: (Boolean) -> Unit = {},
    adaptColorsToArtwork: Boolean = true,
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    /** vc235 Arc host file actions (see [AltPlayerActions]); the
     * integration slice wires these from the host routes. */
    isFavourite: Boolean? = null,
    onToggleFavourite: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
    val playbackFinished by rememberUpdatedState(onPlaybackFinished)

    val holder = remember(content) { mutableStateOf<ExoPlayer?>(null) }
    val player = holder.value
    var resumeReady by remember(player) { mutableStateOf(player?.playbackState == Player.STATE_READY) }
    val resumeReadyForListener by rememberUpdatedState(resumeReady)
    val backgroundController = koinInject<BackgroundPlaybackController>()

    // vc258: register the on-screen player so the media foreground
    // service protects it when the app is backgrounded with the
    // player still open (the vc257 stall). Toggle-gated start.
    DisposableEffect(player) {
        val activePlayer = player
        if (activePlayer == null) {
            onDispose { }
        } else {
            val registration = activePlaybackFor(activePlayer, fileId, title)
            backgroundController.registerActive(registration, backgroundAllowed)
            onDispose { backgroundController.unregisterActive(registration) }
        }
    }

    // vc258: the alt looks had NO lifecycle observer — with the
    // background toggle OFF, switching apps left audio playing in a
    // throttled cached process (stalling on loading) instead of
    // pausing like the stock player. Same rule as MediaPlayer now.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !backgroundAllowed) {
                holder.value?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(holder, isActivePage) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        backgroundController.reclaim(fileId)?.let { parked ->
            // vc241: restore the parked sleep deadline into this
            // fresh session (see MediaPlayer) — countdown, cancel
            // and in-player enforcement all resume from it.
            parked.session?.let { session.restoreParkedTimerStateFrom(it) }
            holder.value = parked.player as ExoPlayer
            backgroundController.noteFullPlayerStarted(fileId)
            return@LaunchedEffect
        }
        backgroundController.noteFullPlayerStarted(fileId)
        holder.value = ExoPlayer.Builder(
            context,
            nextLibRenderersFactory(context, preferExtension = false)
        )
            .apply {
                // vc258 background-stall hardening (see MediaPlayer):
                // wake mode, audio focus, deep audio buffer.
                setWakeMode(C.WAKE_MODE_NETWORK)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true
                )
                setLoadControl(
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(60_000, 120_000, 2_500, 5_000)
                        .build()
                )
            }
            .build().apply {
            // vc260 slice D: the one shared media recipe
            // (buildMediaSource), same as the stock player and the
            // background advance swap.
            buildMediaSource(context, content, title, dataSourceFactory)
                ?.let { setMediaSource(it) }
            val resumePosition = PlaybackResumeStore.load(context, fileId)
            if (resumePosition > 0L) seekTo(resumePosition)
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(holder) {
        onDispose {
            holder.value?.let { activePlayer ->
                // vc260 slice D ownership guard: transferred to the
                // next song by a background advance — the old page
                // must not save/park/release it (see MediaPlayer).
                if (backgroundController.isTransferredAway(activePlayer, fileId)) {
                    return@let
                }
                if (resumeReadyForListener) {
                    PlaybackResumeStore.save(
                        context, fileId, activePlayer.currentPosition, activePlayer.duration
                    )
                }
                if (backgroundController.shouldParkOnLeave(fileId, backgroundAllowed)) {
                    backgroundController.park(
                        parkedPlaybackFor(
                            context = context,
                            player = activePlayer,
                            fileId = fileId,
                            title = title,
                            isAudio = true,
                            session = session
                        )
                    )
                } else {
                    activePlayer.release()
                }
                backgroundController.noteFullPlayerGone(fileId)
            }
        }
    }

    DisposableEffect(player, isActivePage, resumeReady) {
        // vc260 slice D: pager sync to the advanced-to page makes
        // this page inactive; pausing would pause the next song.
        val transferredAway = player != null &&
            backgroundController.isTransferredAway(player, fileId)
        if (!isActivePage && !transferredAway) {
            if (player != null && resumeReady) {
                PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
            }
            player?.pause()
        }
        onDispose {
            if (player != null && resumeReady &&
                !backgroundController.isTransferredAway(player, fileId)
            ) {
                PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
            }
        }
    }

    LaunchedEffect(player, isActivePage, resumeReady, fileId) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!isActivePage || !resumeReady) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            // vc260 slice D: never write the next song's position
            // under this file's resume key after a background advance.
            if (backgroundController.isTransferredAway(activePlayer, fileId)) break
            PlaybackResumeStore.save(
                context, fileId, activePlayer.currentPosition, activePlayer.duration
            )
        }
    }

    LaunchedEffect(player) { player?.setPlaybackSpeed(session.speed) }
    // vc235 item 10: the persisted interval is the session's interval in
    // the alternate styles too (skip buttons + double-tap read it).
    LaunchedEffect(doubleTapSeekSeconds) {
        session.seekStepSeconds = sanitizeDoubleTapSeekSeconds(doubleTapSeekSeconds)
    }
    var tracks by remember(player) { mutableStateOf(player?.currentTracks) }

    // ---- polled player state (PlayerControls' pattern: listener + 250 ms poll)
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var ended by remember(player) { mutableStateOf(false) }
    // vc240: initial buffering counts — before first READY (or before
    // the player exists) the track IS loading, even if no
    // STATE_BUFFERING transition is ever delivered to the listener
    // below (it is attached after prepare()).
    var buffering by remember(player) {
        mutableStateOf(
            playerShowsBuffering(
                playbackBuffering = player?.playbackState == Player.STATE_BUFFERING,
                ready = player?.playbackState == Player.STATE_READY ||
                    player?.playbackState == Player.STATE_ENDED,
                error = null
            )
        )
    }
    var playbackError by remember(player) { mutableStateOf<String?>(null) }
    var positionMs by remember(player) { mutableLongStateOf(0L) }
    var durationMs by remember(player) { mutableLongStateOf(0L) }
    var bufferedMs by remember(player) { mutableLongStateOf(0L) }
    var volume by remember(player) { mutableFloatStateOf(player?.volume ?: 1f) }
    var repeatOne by remember(player) {
        mutableStateOf(player?.repeatMode == Player.REPEAT_MODE_ONE)
    }
    // vc278 Note 19: never carry the previous track's tags into a
    // new page (stale title/artist/art on Next). The player's
    // metadata seeds this page only when it is this file's own
    // parked playback being reclaimed; a fresh/advanced page starts
    // from its filename identity and the listener fills real tags.
    var metadata by remember(player, fileId) {
        mutableStateOf(
            if (backgroundController.parked?.fileId == fileId) {
                player?.mediaMetadata
            } else {
                null
            }
        )
    }
    // vc218 D14: the play/pause GLYPH state — the raw isPlaying flag drops
    // transiently while a seek buffers, which made the centre button flash
    // ▶ mid-gesture while the track was playing. The glyph (and the seek
    // wave, D29) follow this stabilised value: it only changes while the
    // player is NOT buffering, so it always reports the settled play state.
    var glyphPlaying by remember(player) { mutableStateOf(player?.isPlaying == true) }
    LaunchedEffect(playing, buffering) {
        if (!buffering) glyphPlaying = playing
    }
    // vc235 Arc "End of the song" timer: shell-held, per file. The player
    // listener below reads this holder directly (it outlives recompositions
    // of the state snapshot), so arming it never needs a listener rebind.
    val endOfSongTimerState = remember(fileId) {
        mutableStateOf(session.endOfVideoTimer)
    }
    val endOfSongTimer by endOfSongTimerState
    // vc265 seam: mirror the end-of-song arm into the session, so
    // the controller-owned ENDED watcher (parked/background, no
    // page) honours it in executeQueueAdvance exactly as this
    // page's listener does. Session is also what parks/reclaims.
    LaunchedEffect(endOfSongTimer) {
        session.endOfVideoTimer = endOfSongTimer
    }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // vc240: an error surface with Retry, never a silent
                // stuck player. Plain words; the code stays in logs.
                playbackError = error.errorCodeName
                buffering = false
                playing = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    resumeReady = true
                    playbackError = null
                }
                buffering = playerShowsBuffering(
                    playbackBuffering = playbackState == Player.STATE_BUFFERING,
                    ready = playbackState == Player.STATE_READY ||
                        playbackState == Player.STATE_ENDED,
                    error = playbackError
                )
                ended = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_ENDED) {
                    if (backgroundController.isTransferredAway(player, fileId)) {
                        // vc260 slice D: the advanced-to song ended;
                        // this page's end-of-song flag and resume key
                        // belong to the old file (see MediaPlayer).
                        playbackFinished()
                    } else if (endOfSongTimerState.value) {
                        PlaybackResumeStore.clear(context, fileId)
                        // vc235 Arc end-of-song timer: pause here, clear
                        // the flag, and do NOT advance to the next file
                        // (nor replay a single-item repeat-all queue).
                        endOfSongTimerState.value = false
                        player.pause()
                    } else if (session.repeatAll && queueItems.size <= 1) {
                        PlaybackResumeStore.clear(context, fileId)
                        // vc238 item 10: Loop-all with no queue
                        // (archive/local single) restarts the file
                        // instead of highlighting a dead state.
                        player.seekTo(0)
                        player.play()
                    } else {
                        PlaybackResumeStore.clear(context, fileId)
                        playbackFinished()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (!isPlaying && resumeReadyForListener &&
                    !backgroundController.isTransferredAway(player, fileId)
                ) {
                    PlaybackResumeStore.save(
                        context, fileId, player.currentPosition, player.duration
                    )
                }
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                metadata = mediaMetadata
            }

            override fun onVolumeChanged(newVolume: Float) {
                volume = newVolume
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                // vc260 slice D: a manual advance clears repeat-one
                // on the same player; the glyph follows the player.
                repeatOne = repeatMode == Player.REPEAT_MODE_ONE
            }

            override fun onTracksChanged(newTracks: androidx.media3.common.Tracks) {
                tracks = newTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // vc265 speed rules: frame-budget states. Position is polled only
    // while visible and playing (100 ms truth; the lyric sweep frames
    // between polls come from the extrapolated clock below). Paused
    // reads once and stops; hidden/background polls and draws nothing.
    val lyricsClock = remember(fileId) { LyricsPositionClock() }
    val lyricsFramePosition = remember(fileId) { mutableLongStateOf(0L) }
    LaunchedEffect(player, isActivePage, playing, buffering) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!isActivePage) return@LaunchedEffect
        val budget = playerFrameBudget(
            visible = true,
            playing = playing,
            buffering = buffering,
            lyricWordFilling = false,
            miniBar = false
        )
        val pollMs = budget.positionPollMs
        if (pollMs == null) {
            // Paused: one truth read so the readout/seek settle, then
            // zero polling and zero drawing until play resumes.
            positionMs = activePlayer.currentPosition.coerceAtLeast(0L)
            durationMs = activePlayer.duration.coerceAtLeast(0L)
            bufferedMs = activePlayer.bufferedPosition.coerceAtLeast(0L)
            lyricsClock.onTruth(
                positionMs, SystemClock.elapsedRealtime(),
                playing = false, speed = session.speed
            )
            lyricsFramePosition.longValue =
                lyricsDisplayPositionMs(positionMs, lyricsSyncOffsetMs)
            return@LaunchedEffect
        }
        while (true) {
            positionMs = activePlayer.currentPosition.coerceAtLeast(0L)
            durationMs = activePlayer.duration.coerceAtLeast(0L)
            bufferedMs = activePlayer.bufferedPosition.coerceAtLeast(0L)
            lyricsClock.onTruth(
                positionMs, SystemClock.elapsedRealtime(),
                playing = playing, speed = session.speed
            )
            delay(pollMs)
        }
    }

    // vc265 speed rules: full frame rate only while a lyric word is
    // filling. Between fills the ticker sleeps until the next word
    // starts (capped, so line highlight stays fresh); paused, hidden
    // or buffering cancels it outright — zero drawing.
    LaunchedEffect(player, isActivePage, playing, buffering, lyricsState, lyricsSyncOffsetMs) {
        if (!isActivePage || !playing || buffering) return@LaunchedEffect
        val lines = (lyricsState as? LyricsState.Found)?.content?.lines
            ?: return@LaunchedEffect
        if (lines.none { it.words != null }) {
            // Line-synced only: no word fill exists, so no frame
            // ticker; the 100 ms truth poll drives the highlight.
            while (true) {
                lyricsFramePosition.longValue = lyricsDisplayPositionMs(
                    lyricsClock.displayMs(SystemClock.elapsedRealtime()),
                    lyricsSyncOffsetMs
                )
                delay(100L)
            }
        }
        while (true) {
            val display = lyricsDisplayPositionMs(
                lyricsClock.displayMs(SystemClock.elapsedRealtime()),
                lyricsSyncOffsetMs
            )
            lyricsFramePosition.longValue = display
            if (lyricWordFillingAt(lines, display)) {
                withFrameMillis { }
            } else {
                val nextStart = nextLyricWordStartMs(lines, display)
                val waitMs = if (nextStart == null) {
                    100L
                } else {
                    (nextStart - display).coerceIn(16L, 100L)
                }
                delay(waitMs)
            }
        }
    }

    // Sleep-timer engine (same contract as PlayerControls: hit the deadline,
    // pause, clear the deadline).
    val sleepDeadline = session.sleepTimerDeadlineMillis
    LaunchedEffect(sleepDeadline, player) {
        val activePlayer = player ?: return@LaunchedEffect
        if (sleepDeadline <= 0L) return@LaunchedEffect
        val remaining = sleepDeadline - System.currentTimeMillis()
        if (remaining <= 0L) {
            activePlayer.pause()
            session.sleepTimerDeadlineMillis = 0L
            session.sleepTimerPresetMinutes = 0
        } else {
            delay(remaining)
            if (session.sleepTimerDeadlineMillis == sleepDeadline) {
                activePlayer.pause()
                session.sleepTimerDeadlineMillis = 0L
                session.sleepTimerPresetMinutes = 0
            }
        }
    }

    // Artwork + palette. vc265 speed rules: bounded decode (a 3000px
    // embedded cover never lands full-size), tiny pre-blurred wash and
    // palette served from hard-budgeted per-song caches, and a
    // generation gate bumped per song so stale cover work can never
    // land on the new song.
    val generationGate = remember { GenerationGate() }
    val songGeneration = remember(fileId) { generationGate.next() }
    val artworkKey = remember(metadata, fileId) {
        artworkCacheKey(fileId, metadata?.artworkData)
    }
    val artworkBitmap = remember(metadata) {
        metadata?.artworkData?.let { bytes -> decodeArtworkBounded(bytes) }
    }
    val artwork = remember(artworkBitmap) { artworkBitmap?.asImageBitmap() }
    val artworkWash = remember(artworkBitmap, artworkKey, songGeneration) {
        val bitmap = artworkBitmap ?: return@remember null
        PlayerCoverCache.wash.get(artworkKey) ?: buildCoverWash(bitmap).also { wash ->
            if (generationGate.isCurrent(songGeneration)) {
                PlayerCoverCache.wash.put(artworkKey, wash)
            }
        }
    }
    // vc218 D18: per-track dynamic colour — the cover palette when artwork
    // exists; for art-less tracks a stable colour derived from the track's
    // own title (the defined no-art fallback), so Classic and Immersive
    // recolour per track exactly as M3 does instead of wearing one fixed
    // lavender/purple gradient for every song.
    // vc265: "Adapt colors to artwork" off switch — off keeps one
    // stable theme accent (the no-art fallback) for every song, so
    // seek/transport/wash stop changing with the cover.
    val accent = remember(artworkBitmap, artworkKey, songGeneration, title, adaptColorsToArtwork) {
        if (!adaptColorsToArtwork) {
            fallbackAccentFor("Pranto Drive")
        } else if (artworkBitmap != null) {
            PlayerCoverCache.palette.get(artworkKey)
                ?: extractAccentColor(artworkBitmap).also { colour ->
                    if (generationGate.isCurrent(songGeneration)) {
                        PlayerCoverCache.palette.put(artworkKey, colour)
                    }
                }
        } else {
            fallbackAccentFor(title)
        }
    }
    val accentDark = remember(accent) { darken(accent, 0.45f) }

    // vc218 D24: one consistent metadata read for every style — when the
    // tags carry no artist and the title is a raw "Artist - Title" file
    // name, split it (the Immersive Shameless case); an album that merely
    // repeats the title is dropped (the M3 duplicated sub-line).
    // vc278 Note 78: the ONE display identity (tags over filename,
    // "Artist - Title" split, no extension) — island/notification
    // resolve through the same function.
    val (displayTitle, displayArtist) = resolveTrackDisplay(
        metadata?.title?.toString(),
        metadata?.artist?.toString(),
        title
    )
    val displayAlbum = metadata?.albumTitle?.toString().orEmpty()
        .takeIf { it.isNotBlank() && it != displayTitle }.orEmpty()

    val tokens = playerTokens(playerTheme, playerPillEnabled, playerBackingStrength, playerCustomColors)
    val state = AltPlayerState(
        isPlaying = glyphPlaying,
        ended = ended,
        buffering = buffering,
        positionMs = positionMs,
        durationMs = durationMs,
        bufferedMs = bufferedMs,
        title = displayTitle,
        artist = displayArtist,
        album = displayAlbum,
        artwork = artwork,
        artworkWash = artworkWash,
        lyricsPositionState = lyricsFramePosition,
        accent = accent,
        accentDark = accentDark,
        shuffle = session.shuffle,
        repeatAll = session.repeatAll,
        repeatOne = repeatOne,
        speed = session.speed,
        volume = volume,
        sleepDeadlineMs = sleepDeadline,
        sleepTimerPresetMinutes = session.sleepTimerPresetMinutes,
        backgroundPlayback = allowBackgroundPlayback,
        queueItems = queueItems,
        currentQueueIndex = currentQueueIndex,
        folderName = folderName,
        hasPrevious = hasPreviousFile,
        hasNext = hasNextFile,
        lyricsState = lyricsState,
        lyricsPositionMs = lyricsDisplayPositionMs(positionMs, lyricsSyncOffsetMs),
        lyricsTextScale = lyricsTextScale,
        lyricsFontWeight = lyricsFontWeight,
        lyricsFontFamily = lyricsFontFamily,
        queueAutoplay = queueAutoplay,
        lyricsSyncOffsetMs = lyricsSyncOffsetMs,
        lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
        lyricsVisibleEnabled = lyricsVisible,
        audioTracks = tracks?.playerTracks(
            androidx.media3.common.C.TRACK_TYPE_AUDIO, "Track"
        ) ?: emptyList(),
        seekStepSeconds = session.seekStepSeconds,
        isFavourite = isFavourite,
        audioSessionId = player?.audioSessionId ?: 0,
        endOfSongTimer = endOfSongTimer,
        error = playbackError?.let { stringResource(Res.string.player_playback_failed) }
    )
    val actions = AltPlayerActions(
        onPlayPause = {
            player?.let {
                if (ended) {
                    it.seekTo(0)
                    it.play()
                } else if (it.isPlaying) {
                    it.pause()
                } else {
                    it.play()
                }
            }
        },
        onNext = onNextFile,
        // vc238 item 12: every Previous press (pill, cover swipe, any
        // style) goes through the shared seam — past 3 s or ended or
        // nowhere to go restarts this track, at/under 3 s with a
        // previous file navigates. Repeat-one never blocks it.
        onPrevious = {
            val active = player
            if (active == null) {
                if (hasPreviousFile) onPreviousFile()
            } else {
                executePrevious(
                    player = exoPreviousPlayer(active),
                    hasPreviousTarget = hasPreviousFile,
                    clearResume = { PlaybackResumeStore.clear(context, fileId) },
                    onPreviousFile = onPreviousFile
                )
            }
        },
        onSeekTo = { target ->
            // vc270: clamp with altSeekClampMs — unknown duration no
            // longer swallows the seek (vc218's squeeze-to-0 is still
            // impossible: the target itself is honoured).
            val clamped = altSeekClampMs(target, durationMs)
            player?.seekTo(clamped)
            // vc265 speed rules: an explicit seek snaps the lyric
            // clock, however small the jump.
            lyricsClock.onTruth(
                clamped, SystemClock.elapsedRealtime(),
                playing = playing, speed = session.speed, seek = true
            )
            positionMs = clamped
        },
        onSeekBy = { delta ->
            player?.let {
                val clamped = altSeekClampMs(
                    it.currentPosition + delta, durationMs
                )
                it.seekTo(clamped)
                lyricsClock.onTruth(
                    clamped, SystemClock.elapsedRealtime(),
                    playing = playing, speed = session.speed, seek = true
                )
                positionMs = clamped
            }
        },
        onSeekToAndPlay = { target ->
            val clamped = altSeekClampMs(target, durationMs)
            player?.let {
                it.seekTo(clamped)
                it.play()
            }
            lyricsClock.onTruth(
                clamped, SystemClock.elapsedRealtime(),
                playing = true, speed = session.speed, seek = true
            )
            positionMs = clamped
        },
        onToggleShuffle = { session.shuffle = !session.shuffle },
        onToggleRepeatAll = {
            session.repeatAll = !session.repeatAll
            if (session.repeatAll && repeatOne) {
                repeatOne = false
                player?.repeatMode = Player.REPEAT_MODE_OFF
            }
        },
        onToggleRepeatOne = {
            val live = player
            val next = if (live != null) {
                live.repeatMode != Player.REPEAT_MODE_ONE
            } else {
                !repeatOne
            }
            live?.repeatMode =
                if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            repeatOne = next
            if (next) {
                session.repeatAll = false
                // End-of-song timer vs loop-one: loop-one wins here.
                endOfSongTimerState.value = false
            }
        },
        onSetSpeed = { value ->
            // vc238 item 10: a pre-player speed tap still applies —
            // write the session; LaunchedEffect(player) applies it
            // when the player is built.
            val live = player
            if (live != null) {
                SpeedCommitter(
                    writeSession = { v -> session.speed = v },
                    writePlayer = { v ->
                        live.setPlaybackSpeed(v)
                        live.playbackParameters.speed
                    }
                ).commit(value)
            } else {
                session.speed = value
            }
        },
        onSetVolume = { value -> player?.volume = value.coerceIn(0f, 1f) },
        onSetSleepTimerMinutes = { minutes ->
            endOfSongTimerState.value = false
            session.sleepTimerPresetMinutes = minutes
            session.sleepTimerDeadlineMillis =
                sleepTimerDeadlineFor(System.currentTimeMillis(), minutes)
        },
        onClearSleepTimer = {
            session.sleepTimerDeadlineMillis = 0L
            session.sleepTimerPresetMinutes = 0
        },
        onToggleBackgroundPlayback = {
            onBackgroundPlaybackChange(!allowBackgroundPlayback)
        },
        onBack = onBack,
        onSelectQueueItem = onSelectQueueItem,
        onLyricsSourcePick = onLyricsSourcePick,
        lyricsSourceOptions = lyricsSourceOptions,
        lyricsPickerState = lyricsPickerState,
        lyricsPickerActions = lyricsPickerActions,
        lyricsRomanizationLanguages = lyricsRomanizationLanguages,
        playerTheme = playerTheme,
        tokens = tokens,
        onSelectAudioTrack = { track ->
            player?.let { active ->
                active.trackSelectionParameters = active.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, false)
                    .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO)
                    .setOverrideForType(
                        androidx.media3.common.TrackSelectionOverride(
                            track.group.mediaTrackGroup, track.index
                        )
                    )
                    .setPreferredAudioLanguage(track.language.ifEmpty { null })
                    .build()
                // Unlabelled track: "" would persist as a disable.
                if (track.language.isNotEmpty()) {
                    onPreferredAudioLanguage(track.language)
                }
            }
        },
        onSetSeekStepSeconds = { seconds ->
            val sanitized = sanitizeDoubleTapSeekSeconds(seconds)
            session.seekStepSeconds = sanitized
            onDoubleTapSeekSecondsChange(sanitized)
        },
        onSetLyricsVisible = onLyricsVisibleChange,
        onSetLyricsSyncOffsetMs = onLyricsSyncOffsetChange,
        onSetLyricsTextScale = onLyricsTextScaleChange,
        onSetQueueAutoplay = onQueueAutoplayChange,
        onToggleFavourite = onToggleFavourite,
        onShare = onShare,
        onShowInfo = onShowInfo,
        onRename = onRename,
        onDelete = onDelete,
        onRetryPlayback = {
            playbackError = null
            buffering = true
            player?.let {
                it.prepare()
                it.playWhenReady = true
            }
        },
        onSetEndOfSongTimer = { armed ->
            endOfSongTimerState.value = armed
            if (armed) {
                session.sleepTimerDeadlineMillis = 0L
                session.sleepTimerPresetMinutes = 0
                // End-of-song vs loop-one conflict: timer wins here.
                if (repeatOne) {
                    repeatOne = false
                    player?.repeatMode = Player.REPEAT_MODE_OFF
                }
            }
        }
    )

    Box(modifier = modifier.fillMaxSize()) {
        when (style) {
            PlayerStyle.M3_EXPRESSIVE -> AltPlayerExpressive(state, actions, Modifier.fillMaxSize())
            PlayerStyle.IMMERSIVE -> AltPlayerImmersive(state, actions, Modifier.fillMaxSize())
            // vc235 Arc layout; literal until PlayerStyle.ARC lands (other slice).
            "ARC" -> ArcAudioPlayerLayout(state, actions, Modifier.fillMaxSize())
            PlayerStyle.YTM_RS -> AltPlayerYtmRs(state, actions, Modifier.fillMaxSize())
            PlayerStyle.METROLIST ->
                AltPlayerMetrolist(state, actions, Modifier.fillMaxSize())
            else -> AltPlayerClassic(state, actions, Modifier.fillMaxSize())
        }
        // vc240: Expressive/Immersive had no buffering sign at all;
        // Classic/Arc already show it in their transport. The error
        // surface shows in every style. The pill consumes no taps.
        val showBufferingPill = state.error == null && state.buffering &&
            (style == PlayerStyle.M3_EXPRESSIVE || style == PlayerStyle.IMMERSIVE ||
                style == PlayerStyle.METROLIST)
        if (showBufferingPill || state.error != null) {
            BufferingPill(
                error = state.error,
                onRetry = if (state.error != null) actions.onRetryPlayback else null,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

/** Dominant saturated colour of the artwork (16×16 downscale vote), or the
 * app primary when there is no artwork. Clean-room palette, not Limusic's. */
internal fun extractAccentColor(bitmap: android.graphics.Bitmap?): Color {
    if (bitmap == null) return Color(0xFF6750A4)
    val small = android.graphics.Bitmap.createScaledBitmap(bitmap, 16, 16, true)
    var bestScore = -1f
    var best = Color(0xFF6750A4)
    var rSum = 0
    var gSum = 0
    var bSum = 0
    var count = 0
    for (x in 0 until 16) {
        for (y in 0 until 16) {
            val px = small.getPixel(x, y)
            val r = android.graphics.Color.red(px)
            val g = android.graphics.Color.green(px)
            val b = android.graphics.Color.blue(px)
            rSum += r; gSum += g; bSum += b; count++
            val mx = maxOf(r, g, b)
            val mn = minOf(r, g, b)
            if (mx < 40 || mx > 245) continue
            val saturation = if (mx == 0) 0f else (mx - mn).toFloat() / mx
            val score = saturation * mx
            if (score > bestScore) {
                bestScore = score
                best = Color(r, g, b)
            }
        }
    }
    if (bestScore <= 0f && count > 0) {
        best = Color(rSum / count, gSum / count, bSum / count)
    }
    return best
}

/** vc218 D18: the defined no-artwork fallback for the per-track accent —
 * a stable, muted colour derived from the track title's hash, so two
 * different art-less tracks never share one fixed gradient, and the same
 * track always gets the same colour. */
internal fun fallbackAccentFor(title: String): Color {
    val hue = ((title.hashCode().toLong() and 0xFFFFFFFFL) % 360L).toFloat()
    val hsv = floatArrayOf(hue, 0.45f, 0.55f)
    val argb = android.graphics.Color.HSVToColor(hsv)
    return Color(
        red = android.graphics.Color.red(argb),
        green = android.graphics.Color.green(argb),
        blue = android.graphics.Color.blue(argb)
    )
}

internal fun darken(color: Color, factor: Float): Color = Color(
    red = color.red * factor,
    green = color.green * factor,
    blue = color.blue * factor,
    alpha = 1f
)

internal fun formatAltTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

internal fun Color.toLongArgb(): Long = toArgb().toLong()
