package com.drdisagree.teledrive.presentation.preview

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
