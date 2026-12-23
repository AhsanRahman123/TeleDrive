package com.drdisagree.teledrive.presentation.preview

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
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
    val lyricsSyncOffsetMs: Long,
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
            val registration = BackgroundPlaybackController.ActivePlayback(
                fileId = fileId,
                title = title,
                isAudio = true,
                player = activePlayer,
                isPlaying = { activePlayer.isPlaying },
                playWhenReady = { activePlayer.playWhenReady },
                isBuffering = {
                    activePlayer.playbackState == Player.STATE_BUFFERING
                },
                play = { activePlayer.play() },
                pause = { activePlayer.pause() }
            )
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
            when (content) {
                is PreviewContent.LocalMedia ->
                    setMediaItem(
                        MediaItem.Builder()
                            .setUri(Uri.fromFile(File(content.path)))
                            .setMediaMetadata(
                                MediaMetadata.Builder().setTitle(title).build()
                            )
                            .build()
                    )

                is PreviewContent.StreamedMedia -> {
                    val factory = if (content.parts.isNotEmpty()) {
                        dataSourceFactory.createParted(
                            parts = content.parts,
                            encrypted = content.encrypted
                        )
                    } else {
                        dataSourceFactory.create(
                            content.remoteFileId,
                            content.chatId,
                            content.messageId
                        )
                    }
                    setMediaSource(
                        ProgressiveMediaSource.Factory(factory)
                            // vc258: ride through router restarts.
                            .setLoadErrorHandlingPolicy(
                                DefaultLoadErrorHandlingPolicy(6)
                            )
                            .createMediaSource(
                                MediaItem.Builder()
                                    .setUri("telegram://stream")
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(title)
                                            .build()
                                    )
                                    .build()
                            )
                    )
                }

                else -> Unit
            }
            val resumePosition = PlaybackResumeStore.load(context, fileId)
            if (resumePosition > 0L) seekTo(resumePosition)
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(holder) {
        onDispose {
            holder.value?.let { activePlayer ->
                if (resumeReadyForListener) {
                    PlaybackResumeStore.save(
                        context, fileId, activePlayer.currentPosition, activePlayer.duration
                    )
                }
                if (backgroundController.shouldParkOnLeave(fileId, backgroundAllowed)) {
                    backgroundController.park(
                        BackgroundPlaybackController.ParkedPlayback(
                            fileId = fileId,
                            title = title,
                            isAudio = true,
                            player = activePlayer,
                            isPlaying = { activePlayer.isPlaying },
                            play = {
                                // vc240 item 4: ended + play() is a
                                // dead button; restart from zero.
                                if (parkedPlayAction(
                                        activePlayer.playbackState ==
                                            androidx.media3.common.Player.STATE_ENDED
                                    ) == ParkedPlayAction.SEEK_ZERO_AND_PLAY
                                ) {
                                    activePlayer.seekTo(0)
                                }
                                activePlayer.play()
                            },
                            pause = { activePlayer.pause() },
                            release = { activePlayer.release() },
                            restart = {
                                executePrevious(
                                    player = exoPreviousPlayer(activePlayer),
                                    hasPreviousTarget = false,
                                    clearResume = {
                                        PlaybackResumeStore.clear(context, fileId)
                                    },
                                    onPreviousFile = {}
                                )
                            },
                            isBuffering = {
                                activePlayer.playbackState == Player.STATE_BUFFERING ||
                                    (activePlayer.playWhenReady &&
                                        activePlayer.playbackState != Player.STATE_READY &&
                                        activePlayer.playbackState != Player.STATE_ENDED &&
                                        activePlayer.playerError == null)
                            },
                            playbackError = { activePlayer.playerError?.errorCodeName },
                            retry = {
                                activePlayer.prepare()
                                activePlayer.playWhenReady = true
                            },
                            // vc241: parked sleep enforcement — the
                            // controller guard reads this session
                            // while the player UI is gone (all alt
                            // styles arm the same deadline).
                            session = session,
                            currentPositionMs = { activePlayer.currentPosition },
                            seekToMs = { target -> activePlayer.seekTo(target) },
                            // vc257: mini-player volume slider drives
                            // this same player's volume.
                            volume = { activePlayer.volume },
                            setVolume = { value ->
                                activePlayer.volume = value.coerceIn(0f, 1f)
                            }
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
        if (!isActivePage) {
            if (player != null && resumeReady) {
                PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
            }
            player?.pause()
        }
        onDispose {
            if (player != null && resumeReady) {
                PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
            }
        }
    }

    LaunchedEffect(player, isActivePage, resumeReady, fileId) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!isActivePage || !resumeReady) return@LaunchedEffect
        while (true) {
            delay(1_000L)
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
    var metadata by remember(player) { mutableStateOf(player?.mediaMetadata) }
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
    val endOfSongTimerState = remember(fileId) { mutableStateOf(false) }
    val endOfSongTimer by endOfSongTimerState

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
                    PlaybackResumeStore.clear(context, fileId)
                    if (endOfSongTimerState.value) {
                        // vc235 Arc end-of-song timer: pause here, clear
                        // the flag, and do NOT advance to the next file
                        // (nor replay a single-item repeat-all queue).
                        endOfSongTimerState.value = false
                        player.pause()
                    } else if (session.repeatAll && queueItems.size <= 1) {
                        // vc238 item 10: Loop-all with no queue
                        // (archive/local single) restarts the file
                        // instead of highlighting a dead state.
                        player.seekTo(0)
                        player.play()
                    } else {
                        playbackFinished()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (!isPlaying && resumeReadyForListener) {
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

            override fun onTracksChanged(newTracks: androidx.media3.common.Tracks) {
                tracks = newTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, isActivePage) {
        val activePlayer = player ?: return@LaunchedEffect
        while (isActivePage) {
            positionMs = activePlayer.currentPosition.coerceAtLeast(0L)
            durationMs = activePlayer.duration.coerceAtLeast(0L)
            bufferedMs = activePlayer.bufferedPosition.coerceAtLeast(0L)
            delay(250L)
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

    // Artwork + palette (AudioStage's recipe: one decode of the metadata bytes).
    val artworkBitmap = remember(metadata) {
        metadata?.artworkData?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val artwork = remember(artworkBitmap) { artworkBitmap?.asImageBitmap() }
    // vc218 D18: per-track dynamic colour — the cover palette when artwork
    // exists; for art-less tracks a stable colour derived from the track's
    // own title (the defined no-art fallback), so Classic and Immersive
    // recolour per track exactly as M3 does instead of wearing one fixed
    // lavender/purple gradient for every song.
    val accent = remember(artworkBitmap, title) {
        if (artworkBitmap != null) {
            extractAccentColor(artworkBitmap)
        } else {
            fallbackAccentFor(title)
        }
    }
    val accentDark = remember(accent) { darken(accent, 0.45f) }

    // vc218 D24: one consistent metadata read for every style — when the
    // tags carry no artist and the title is a raw "Artist - Title" file
    // name, split it (the Immersive Shameless case); an album that merely
    // repeats the title is dropped (the M3 duplicated sub-line).
    val rawTitle = metadata?.title?.toString()?.takeIf { it.isNotBlank() } ?: title
    val rawArtist = metadata?.artist?.toString().orEmpty()
    val displayTitle: String
    val displayArtist: String
    if (rawArtist.isBlank() && rawTitle.contains(" - ")) {
        displayArtist = rawTitle.substringBefore(" - ").trim()
        displayTitle = rawTitle.substringAfter(" - ").trim().ifBlank { rawTitle }
    } else {
        displayTitle = rawTitle
        displayArtist = rawArtist
    }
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
        hasPrevious = hasPreviousFile,
        hasNext = hasNextFile,
        lyricsState = lyricsState,
        lyricsPositionMs = lyricsDisplayPositionMs(positionMs, lyricsSyncOffsetMs),
        lyricsSyncOffsetMs = lyricsSyncOffsetMs,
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
            // vc218 D7/D15: while the duration is not loaded yet a seek has
            // no honest target — the old clamp squeezed every seek to 0
            // and reset the position. Ignore the seek until the duration
            // exists; the views show the placeholder readout meanwhile.
            if (durationMs > 0L) {
                player?.seekTo(target.coerceIn(0L, durationMs))
            }
        },
        onSeekBy = { delta ->
            if (durationMs > 0L) {
                player?.let {
                    it.seekTo((it.currentPosition + delta).coerceIn(0L, durationMs))
                }
            }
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
            else -> AltPlayerClassic(state, actions, Modifier.fillMaxSize())
        }
        // vc240: Expressive/Immersive had no buffering sign at all;
        // Classic/Arc already show it in their transport. The error
        // surface shows in every style. The pill consumes no taps.
        val showBufferingPill = state.error == null && state.buffering &&
            (style == PlayerStyle.M3_EXPRESSIVE || style == PlayerStyle.IMMERSIVE)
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
