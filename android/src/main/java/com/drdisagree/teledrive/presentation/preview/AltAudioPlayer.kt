package com.drdisagree.teledrive.presentation.preview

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.presentation.preview.LyricsState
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
 * Pranto's revised rule for these views ONLY (2026-12-07 02:28): Limusic's
 * 4 s transport fade on Queue/Lyrics views and the cover lyric line are
 * implemented faithfully here; his never-auto-hide / no-main-screen-lyrics
 * rulings continue to govern the stock player untouched.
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
    val queueItems: List<String>,
    val currentQueueIndex: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val lyricsState: LyricsState?,
    val lyricsPositionMs: Long,
    val lyricsSyncOffsetMs: Long,
    val lyricsVisibleEnabled: Boolean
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
    val onCycleSpeed: () -> Unit,
    val onSetVolume: (Float) -> Unit,
    val onCycleSleepTimer: () -> Unit,
    val onSelectQueueItem: (Int) -> Unit,
    val onLyricsSourcePick: (String) -> Unit,
    val lyricsSourceOptions: List<String>,
    /** vc215 (merged): the user's romanization toggles, fed to the shared
     * LyricsLines exactly as the stock player's sheet feeds them. */
    val lyricsRomanizationLanguages: Set<String>,
    val playerTheme: PlayerTheme,
    val tokens: PlayerTokens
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
    hasPreviousFile: Boolean = false,
    hasNextFile: Boolean = false,
    queueItems: List<String> = emptyList(),
    currentQueueIndex: Int = 0,
    onSelectQueueItem: (Int) -> Unit = {},
    onPlaybackFinished: () -> Unit = {},
    allowBackgroundPlayback: Boolean = false,
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerPillEnabled: Boolean = true,
    session: PlayerSession = remember { PlayerSession() },
    lyricsState: LyricsState? = null,
    lyricsVisible: Boolean = true,
    lyricsSyncOffsetMs: Long = 0L,
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
    val playbackFinished by rememberUpdatedState(onPlaybackFinished)

    val holder = remember(content) { mutableStateOf<ExoPlayer?>(null) }
    val player = holder.value
    var resumeReady by remember(player) { mutableStateOf(player?.playbackState == Player.STATE_READY) }
    val resumeReadyForListener by rememberUpdatedState(resumeReady)
    val backgroundController = koinInject<BackgroundPlaybackController>()

    LaunchedEffect(holder, isActivePage) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        backgroundController.reclaim(fileId)?.let { parked ->
            holder.value = parked.player as ExoPlayer
            backgroundController.noteFullPlayerStarted(fileId)
            return@LaunchedEffect
        }
        backgroundController.noteFullPlayerStarted(fileId)
        holder.value = ExoPlayer.Builder(context).build().apply {
            when (content) {
                is PreviewContent.LocalMedia ->
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(File(content.path))))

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
                            .createMediaSource(MediaItem.fromUri("telegram://stream"))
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
                            play = { activePlayer.play() },
                            pause = { activePlayer.pause() },
                            release = { activePlayer.release() }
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

    // ---- polled player state (PlayerControls' pattern: listener + 250 ms poll)
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var ended by remember(player) { mutableStateOf(false) }
    var buffering by remember(player) { mutableStateOf(false) }
    var positionMs by remember(player) { mutableLongStateOf(0L) }
    var durationMs by remember(player) { mutableLongStateOf(0L) }
    var bufferedMs by remember(player) { mutableLongStateOf(0L) }
    var volume by remember(player) { mutableFloatStateOf(player?.volume ?: 1f) }
    var repeatOne by remember(player) {
        mutableStateOf(player?.repeatMode == Player.REPEAT_MODE_ONE)
    }
    var metadata by remember(player) { mutableStateOf(player?.mediaMetadata) }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) resumeReady = true
                buffering = playbackState == Player.STATE_BUFFERING
                ended = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_ENDED) {
                    PlaybackResumeStore.clear(context, fileId)
                    if (session.repeatAll && queueItems.size == 1) {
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
        } else {
            delay(remaining)
            if (session.sleepTimerDeadlineMillis == sleepDeadline) {
                activePlayer.pause()
                session.sleepTimerDeadlineMillis = 0L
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
    val accent = remember(artworkBitmap) { extractAccentColor(artworkBitmap) }
    val accentDark = remember(accent) { darken(accent, 0.45f) }

    val tokens = playerTokens(playerTheme, playerPillEnabled)
    val state = AltPlayerState(
        isPlaying = playing,
        ended = ended,
        buffering = buffering,
        positionMs = positionMs,
        durationMs = durationMs,
        bufferedMs = bufferedMs,
        title = metadata?.title?.toString()?.takeIf { it.isNotBlank() } ?: title,
        artist = metadata?.artist?.toString().orEmpty(),
        album = metadata?.albumTitle?.toString().orEmpty(),
        artwork = artwork,
        accent = accent,
        accentDark = accentDark,
        shuffle = session.shuffle,
        repeatAll = session.repeatAll,
        repeatOne = repeatOne,
        speed = session.speed,
        volume = volume,
        sleepDeadlineMs = sleepDeadline,
        queueItems = queueItems,
        currentQueueIndex = currentQueueIndex,
        hasPrevious = hasPreviousFile,
        hasNext = hasNextFile,
        lyricsState = lyricsState,
        lyricsPositionMs = lyricsDisplayPositionMs(positionMs, lyricsSyncOffsetMs),
        lyricsSyncOffsetMs = lyricsSyncOffsetMs,
        lyricsVisibleEnabled = lyricsVisible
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
        onPrevious = onPreviousFile,
        onSeekTo = { player?.seekTo(it.coerceIn(0L, durationMs.coerceAtLeast(0L))) },
        onSeekBy = { delta ->
            player?.let {
                it.seekTo((it.currentPosition + delta).coerceIn(0L, durationMs.coerceAtLeast(0L)))
            }
        },
        onToggleShuffle = { session.shuffle = !session.shuffle },
        onToggleRepeatAll = { session.repeatAll = !session.repeatAll },
        onToggleRepeatOne = {
            player?.let {
                val next = it.repeatMode != Player.REPEAT_MODE_ONE
                it.repeatMode = if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                repeatOne = next
            }
        },
        onCycleSpeed = {
            player?.let {
                val committer = SpeedCommitter(
                    writeSession = { value -> session.speed = value },
                    writePlayer = { value -> it.setPlaybackSpeed(value) }
                )
                val speeds = PLAYER_SPEEDS
                val next = speeds.firstOrNull { s -> s > session.speed + 0.001f } ?: speeds.first()
                committer.commit(next)
            }
        },
        onSetVolume = { value -> player?.volume = value.coerceIn(0f, 1f) },
        onCycleSleepTimer = {
            session.sleepTimerDeadlineMillis = if (sleepDeadline > 0L) {
                0L
            } else {
                sleepTimerDeadlineFor(System.currentTimeMillis(), SLEEP_TIMER_PRESET_MINUTES.first())
            }
        },
        onSelectQueueItem = onSelectQueueItem,
        onLyricsSourcePick = onLyricsSourcePick,
        lyricsSourceOptions = lyricsSourceOptions,
        lyricsRomanizationLanguages = lyricsRomanizationLanguages,
        playerTheme = playerTheme,
        tokens = tokens
    )

    when (style) {
        PlayerStyle.M3_EXPRESSIVE -> AltPlayerExpressive(state, actions, modifier)
        PlayerStyle.IMMERSIVE -> AltPlayerImmersive(state, actions, modifier)
        else -> AltPlayerClassic(state, actions, modifier)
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
