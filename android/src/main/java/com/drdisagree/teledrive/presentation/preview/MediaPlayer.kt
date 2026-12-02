package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.Button
import com.drdisagree.teledrive.resources.common_retry
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Rational
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import androidx.compose.ui.graphics.Brush
import android.graphics.Bitmap
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.player_codec_unsupported
import com.drdisagree.teledrive.resources.player_main10_unsupported_details
import com.drdisagree.teledrive.resources.player_playback_failed
import com.drdisagree.teledrive.resources.player_unlock_controls
import java.io.File
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * PlayerView renders only the video; controls are Compose so they follow the theme and window
 * insets.
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaPlayer(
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
    controlsVisible: Boolean = true,
    allowBackgroundPlayback: Boolean = false,
    previewBackgroundMode: PreviewBackgroundMode = PreviewBackgroundMode.THEME,
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerPillEnabled: Boolean = true,
    playerIconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    preferredAudioLanguage: String = "",
    preferredSubtitleLanguage: String = "",
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    doubleTapSeekSeconds: Int = DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
    onDownload: () -> Unit = {},
    onDoubleTapSeekSecondsChange: (Int) -> Unit = {},
    session: PlayerSession = remember { PlayerSession() },
    /** Note 37: embedded-lyrics state for the audio surface; null = no chip. */
    lyricsState: LyricsState? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePage by rememberUpdatedState(isActivePage)
    val notifyControls by rememberUpdatedState(onControlsVisibilityChanged)
    val audioLanguage by rememberUpdatedState(preferredAudioLanguage)
    val subtitleLanguage by rememberUpdatedState(preferredSubtitleLanguage)
    val playbackFinished by rememberUpdatedState(onPlaybackFinished)

    val holder = remember(content) { mutableStateOf<ExoPlayer?>(null) }
    val player = holder.value
    val failedDecoders = remember(content) { mutableSetOf<String>() }
    // vc189 Note 3: Main-10 rebuild state — declared BEFORE the creation
    // effect below that reads both (watchdog trip sets them further down).
    var useSoftwareSelector by remember(content) { mutableStateOf(false) }
    var rebuildTick by remember(content) { mutableIntStateOf(0) }
    val subtitleAppearance = session.subtitleAppearance
    var resumeReady by remember(player) { mutableStateOf(player?.playbackState == Player.STATE_READY) }
    val resumeReadyForListener by rememberUpdatedState(resumeReady)

    LaunchedEffect(holder, isActivePage, rebuildTick) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val infos = MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    .filterNot { it.name in failedDecoders }
                // vc189 Note 3 stage 2 ONLY: for video/hevc, software decoders
                // first (AOSP c2.android.hevc.decoder). Every other mime and
                // stage 1 keep the default ordering byte-for-byte.
                if (useSoftwareSelector && mimeType == "video/hevc") {
                    val ordered = orderDecodersForMain10(
                        infos.map { info ->
                            DecoderCandidate(
                                name = info.name,
                                isSoftware = if (android.os.Build.VERSION.SDK_INT >= 29) {
                                    // Media3's MediaCodecInfo exposes this as the
                                    // `softwareOnly` field (isSoftwareOnly() is the
                                    // android.media.MediaCodecInfo method).
                                    info.softwareOnly
                                } else {
                                    isSoftwareDecoderName(info.name)
                                }
                            )
                        }
                    )
                    val byName = infos.associateBy { it.name }
                    ordered.mapNotNull { byName[it.name] }
                } else {
                    infos
                }
            }
        holder.value = ExoPlayer.Builder(context, renderers).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(audioLanguage.ifEmpty { null })
                .setPreferredTextLanguage(subtitleLanguage.ifEmpty { null })
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleLanguage.isEmpty())
                .build()
            when (content) {
                is PreviewContent.LocalMedia -> {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(File(content.path))))
                }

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
                    val source = ProgressiveMediaSource.Factory(factory)
                        .createMediaSource(MediaItem.fromUri("telegram://stream"))
                    setMediaSource(source)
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
                        context,
                        fileId,
                        activePlayer.currentPosition,
                        activePlayer.duration
                    )
                }
                activePlayer.release()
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
                context,
                fileId,
                activePlayer.currentPosition,
                activePlayer.duration
            )
        }
    }

    LaunchedEffect(subtitleAppearance) {
        delay(220L)
        SubtitleAppearanceStore.save(context, subtitleAppearance)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (resumeReadyForListener && player != null) {
                    PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
                }
                if (!backgroundAllowed) player?.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val tokens = playerTokens(playerTheme, playerPillEnabled)
    // vc189 Note 32: the explicit icon-colour choice wins for MediaPlayer's
    // own over-video badges/buttons too (PlayerControls applies the same
    // precedence to the control glyphs).
    val glyphContentColor = playerIconColor.glyphColorOrNull() ?: tokens.content
    val audioOnly = when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }

    var interactionTick by remember { mutableIntStateOf(0) }

    // The manual scale preset is per-track: a new file always starts at Best fit.
    LaunchedEffect(fileId) { session.resetVideoScale() }

    // vc191 Note 8: measured height of the audio controls' bottom stack,
    // reported by PlayerControls; the AudioStage reserves it (see below).
    var audioControlsBand by remember { mutableStateOf(0.dp) }
    var locked by remember(content) { mutableStateOf(false) }
    var lockHintVisible by remember(content) { mutableStateOf(false) }
    val visibleControls by rememberUpdatedState(controlsVisible)
    var resizeMode by session::resizeMode
    LaunchedEffect(player) { player?.setPlaybackSpeed(session.speed) }
    // vc189 Note 24: the persisted Settings value is the session's interval —
    // the double-tap gesture below reads ONLY session.seekStepSeconds, so
    // syncing here is what makes the chosen value apply everywhere.
    LaunchedEffect(doubleTapSeekSeconds) {
        session.seekStepSeconds = sanitizeDoubleTapSeekSeconds(doubleTapSeekSeconds)
    }
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var sized by remember(player) { mutableStateOf((player?.videoSize?.width ?: 0) > 0) }
    var videoRatio by remember(player) {
        mutableStateOf(player?.videoSize?.toRational())
    }
    // Display size of the current video (pixel aspect applied) and of the stage the
    // PlayerView fills; the manual scale preset's factors are computed from these.
    var videoDisplaySize by remember(player) {
        mutableStateOf(player?.videoSize?.displaySize() ?: IntSize.Zero)
    }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    // True while any player option sheet is open: the controls auto-hide must never
    // fire then, so an open menu can only be closed by the user (see PlayerControls).
    var sheetOpen by remember { mutableStateOf(false) }
    var decoderFailed by remember(player) { mutableStateOf(false) }
    // vc189 Note 3: Main-10 session state (watchdog in Main10Hevc.kt).
    var main10Detected by remember(content) { mutableStateOf(false) }
    var main10Failed by remember(content) { mutableStateOf(false) }
    // useSoftwareSelector / rebuildTick are declared above, before the
    // creation effect that reads them.
    val firstFrameWatchdog = remember(content) { FirstFrameWatchdog() }
    var currentVideoDecoder by remember(content) { mutableStateOf<String?>(null) }
    var playbackFailed by remember(player) { mutableStateOf(false) }
    var playbackErrorDetails by remember(player) { mutableStateOf<String?>(null) }
    var seekFeedback by remember(player) { mutableStateOf<String?>(null) }
    var speedBoostActive by remember(player) { mutableStateOf(false) }
    // The user's selected speed, captured when a long-press boost starts so the
    // boost can hand it back on release instead of resetting to 1x (C2).
    var speedBeforeBoost by remember(player) { mutableFloatStateOf(1f) }
    var hasActiveSubtitles by remember(player) {
        mutableStateOf(
            player?.currentCues?.cues?.any { !it.text.isNullOrBlank() } == true
        )
    }
    var subtitleHitWidthFraction by remember(player) {
        mutableFloatStateOf(DEFAULT_SUBTITLE_HIT_WIDTH_FRACTION)
    }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) resumeReady = true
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
                    PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // vc189 Note 3: Main-10 detection from the selected video track.
                val format = tracks.groups
                    .firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                    ?.getTrackFormat(0)
                if (format != null) {
                    main10Detected = isMain10Hevc(
                        codecs = format.codecs,
                        mimeType = format.sampleMimeType,
                        colorTransfer = format.colorInfo?.colorTransfer
                    )
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrameWatchdog.onFirstFrame()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                sized = videoSize.width > 0 && videoSize.height > 0
                videoRatio = videoSize.toRational()
                videoDisplaySize = videoSize.displaySize()
            }

            override fun onCues(cueGroup: CueGroup) {
                val textCues = cueGroup.cues.mapNotNull { it.text?.toString() }
                    .filter { it.isNotBlank() }
                hasActiveSubtitles = textCues.isNotEmpty()
                if (textCues.isNotEmpty()) {
                    val longestLine = textCues.maxOfOrNull { text ->
                        text.lineSequence().maxOfOrNull { it.length } ?: 0
                    } ?: 0
                    subtitleHitWidthFraction =
                        (0.12f + longestLine * 0.018f).coerceIn(
                            MIN_SUBTITLE_HIT_WIDTH_FRACTION,
                            MAX_SUBTITLE_HIT_WIDTH_FRACTION
                        )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackErrorDetails = buildString {
                    append("Media3 error ${error.errorCode}: ${error.message ?: error.javaClass.simpleName}")
                    val causes = generateSequence<Throwable>(error.cause) { it.cause }
                        .take(5)
                        .map { "${it.javaClass.simpleName}: ${it.message ?: "no details"}" }
                        .toList()
                    if (causes.isNotEmpty()) {
                        append("\nCause: ${causes.joinToString(" → ")}")
                    }
                    error.failedDecoderName()?.let { decoder ->
                        append("\nDecoder: $decoder")
                    }
                }
                Log.e("TeleDriveMediaPlayer", "Playback failed: ${playbackErrorDetails}", error)
                when (error.errorCode) {
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> {
                        val decoder = error.failedDecoderName()
                        if (decoder != null && failedDecoders.add(decoder)) {
                            Log.w("TeleDriveMediaPlayer", "Retrying with decoder fallback; excluded $decoder")
                            player.prepare()
                        } else {
                            decoderFailed = true
                        }
                    }

                    else -> playbackFailed = true
                }
            }
        }
        player.addListener(listener)
        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                currentVideoDecoder = decoderName
            }
        }
        (player as? ExoPlayer)?.addAnalyticsListener(analyticsListener)
        onDispose {
            player.removeListener(listener)
            (player as? ExoPlayer)?.removeAnalyticsListener(analyticsListener)
        }
    }

    // vc189 Note 3: first-frame watchdog — armed only for a Main-10 HEVC track
    // while playback is wanted and no first frame has rendered. One trip
    // rebuilds once with the software-preferring selector; a second trip
    // lands on the codec-unsupported surface (never a silent black screen).
    LaunchedEffect(player, main10Detected, playing) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!main10Detected || audioOnly) return@LaunchedEffect
        if (firstFrameWatchdog.firstFrameRendered) return@LaunchedEffect
        if (!activePlayer.playWhenReady) return@LaunchedEffect
        delay(FIRST_FRAME_WATCHDOG_MS)
        if (firstFrameWatchdog.firstFrameRendered) return@LaunchedEffect
        if (!activePlayer.playWhenReady) return@LaunchedEffect // user paused: disarmed
        when (firstFrameWatchdog.onTimeout()) {
            WatchdogAction.REBUILD_SOFTWARE -> {
                currentVideoDecoder?.let { failedDecoders.add(it) }
                Log.w("TeleDriveMediaPlayer", "Main-10 first-frame watchdog tripped; rebuilding with software-preferring selector")
                // Save the position BEFORE release: the creation effect seeks
                // to the stored resume position, so the rebuilt player resumes here.
                PlaybackResumeStore.save(context, fileId, activePlayer.currentPosition, activePlayer.duration)
                activePlayer.release()
                holder.value = null
                useSoftwareSelector = true
                rebuildTick++
            }
            WatchdogAction.SHOW_CODEC_ERROR -> {
                main10Failed = true
                decoderFailed = true
            }
            WatchdogAction.NONE -> Unit
        }
    }

    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(750L)
            seekFeedback = null
        }
    }

    LaunchedEffect(controlsVisible, playing, interactionTick, activePage, audioOnly, sheetOpen) {
        if (!controlsVisible || !playing || !activePage || audioOnly) return@LaunchedEffect
        // An open option menu/sheet suspends the auto-hide entirely: the chrome (and
        // with it the menu's host) must stay until the user closes the menu himself.
        // When the last sheet closes this effect restarts and the normal countdown
        // resumes from that moment.
        if (sheetOpen) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        notifyControls(false)
    }

    LaunchedEffect(locked, lockHintVisible) {
        if (!locked) {
            lockHintVisible = false
            return@LaunchedEffect
        }
        if (!lockHintVisible) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        lockHintVisible = false
    }

    val pipController = koinInject<PipController>()
    val inPipMode by pipController.inPipMode.collectAsStateWithLifecycle()
    val pipAvailable by pipController.available.collectAsStateWithLifecycle()

    val pipOwner = remember { Any() }
    DisposableEffect(pipController, pipOwner, videoRatio, activePage, audioOnly) {
        pipController.offerVideo(pipOwner, videoRatio.takeIf { activePage && !audioOnly })
        onDispose { pipController.offerVideo(pipOwner, null) }
    }

    val activity = LocalActivity.current
    DisposableEffect(activity, playing, activePage, audioOnly) {
        val window = activity?.window
        val holding = playing && activePage && !audioOnly
        if (holding) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (holding) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Video always plays on a black stage, MX-style: in the light theme the themed stage
    // left the letterbox area near-white, so the overlaid controls read as a detached
    // white strip under the picture instead of chrome over the video.
    val stageColor = when {
        audioOnly -> ComposeColor.Transparent
        else -> ComposeColor.Black
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(stageColor)
    ) {
        if (audioOnly && player != null) {
            AudioStage(
                player = player,
                fallbackTitle = title,
                tokens = tokens,
                playerTheme = playerTheme,
                // vc191 Note 8: the stage centres its cover+title block in
                // the screen MINUS the controls' measured bottom band, so
                // the block and the chips row own separate vertical space.
                bottomReserve = audioControlsBand,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (!audioOnly && player != null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        this.player = player
                        // vc189 Note 29: the aspect mode is set at CREATION,
                        // not only in AndroidView's update lambda — a freshly
                        // created view must never render a frame before the
                        // session's mode (FIT by default) has been applied.
                        applyResizeMode(session.resizeMode)
                        setBackgroundColor(Color.TRANSPARENT)
                        setShutterBackgroundColor(Color.TRANSPARENT)
                        addOnLayoutChangeListener { changed, _, _, _, _, _, _, _, _ ->
                            val host = changed as PlayerView
                            host.subtitleView?.let { subtitleView ->
                                subtitleView.translationY =
                                    (session.subtitleAppearance.verticalPosition - DEFAULT_SUBTITLE_VERTICAL_POSITION) *
                                        host.height
                                applySubtitleAppearance(subtitleView, viewContext, session.subtitleAppearance)
                            }
                        }
                    }
                },
                update = { view ->
                    view.player = player
                    view.subtitleView?.let { subtitleView ->
                        subtitleView.translationY =
                            (subtitleAppearance.verticalPosition - DEFAULT_SUBTITLE_VERTICAL_POSITION) * view.height
                        applySubtitleAppearance(subtitleView, view.context, subtitleAppearance)
                    }
                    if (view.applyResizeMode(resizeMode)) {
                        view.requestLayout()
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { stageSize = it }
                    // The manual scale preset transforms the whole PlayerView; the
                    // subtitle view is a child of PlayerView, so subtitles scale with
                    // the picture. The factors are a pure function of the chosen
                    // preset, the stage size, the video size and the aspect mode —
                    // a fixed centre scale with no translation and no gesture input.
                    .graphicsLayer {
                        val (factorX, factorY) = videoScaleFactors(
                            preset = session.videoScale,
                            stageWidth = stageSize.width,
                            stageHeight = stageSize.height,
                            videoWidth = videoDisplaySize.width,
                            videoHeight = videoDisplaySize.height,
                            resizeMode = resizeMode
                        )
                        scaleX = factorX
                        scaleY = factorY
                    }
            )
        }
        if (!audioOnly && !sized) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(stageColor)
            ) {
                AsyncImage(
                    model = ThumbnailModel(fileId),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (decoderFailed || playbackFailed) {
            Column(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                    .padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(
                        if (decoderFailed) {
                            Res.string.player_codec_unsupported
                        } else {
                            Res.string.player_playback_failed
                        }
                    ),
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (main10Failed) {
                    Text(
                        text = stringResource(Res.string.player_main10_unsupported_details),
                        modifier = Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                playbackErrorDetails?.let { details ->
                    Text(
                        text = details,
                        modifier = Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (decoderFailed) {
                    Button(
                        onClick = onDownload,
                        modifier = Modifier.padding(top = 20.dp),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(Res.string.common_download))
                    }
                }
                if (playbackFailed && player != null) {
                    Button(
                        onClick = {
                            playbackErrorDetails = null
                            playbackFailed = false
                            player.prepare()
                            player.play()
                        },
                        modifier = Modifier.padding(top = 20.dp),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(Res.string.common_retry))
                    }
                }
            }
        }
        if (!inPipMode) {
            PlayerGestureArea(
                onTap = {
                    if (locked) {
                        lockHintVisible = !lockHintVisible
                    } else {
                        notifyControls(!visibleControls)
                    }
                },
                onLongPressStart = {
                    val activePlayer = player
                    if (!locked && activePlayer != null) {
                        if (!speedBoostActive) speedBeforeBoost = session.speed
                        speedBoostActive = true
                        session.speed = 2f
                        activePlayer.setPlaybackSpeed(2f)
                        interactionTick++
                    }
                },
                onLongPressEnd = {
                    if (speedBoostActive) {
                        speedBoostActive = false
                        session.speed = speedBeforeBoost
                        player?.setPlaybackSpeed(speedBeforeBoost)
                        interactionTick++
                    }
                },
                onDoubleTap = { zone ->
                    val activePlayer = player
                    if (!locked && activePlayer != null) {
                        // vc189 Note 25: centre = pause/play toggle; sides = seek
                        // by the Note 24 interval (sanitised >=1, NO 5..10 clamp —
                        // the old coerceIn(5,10) silently ignored custom values).
                        when (zone) {
                            DoubleTapZone.CENTRE -> {
                                if (activePlayer.isPlaying) activePlayer.pause() else activePlayer.play()
                                interactionTick++
                            }
                            DoubleTapZone.LEFT, DoubleTapZone.RIGHT -> {
                                val forward = zone == DoubleTapZone.RIGHT
                                val stepMs = sanitizeDoubleTapSeekSeconds(session.seekStepSeconds).toLong() * 1_000L
                                val limit = activePlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                val target = if (forward) {
                                    (activePlayer.currentPosition + stepMs).coerceAtMost(limit)
                                } else {
                                    (activePlayer.currentPosition - stepMs).coerceAtLeast(0L)
                                }
                                activePlayer.seekTo(target)
                                interactionTick++
                                seekFeedback = (if (forward) "+" else "−") + "${stepMs / 1_000L}s"
                            }
                        }
                    }
                },
                onAdjustStart = { if (visibleControls) notifyControls(false) },
                dragEnabled = !locked && !audioOnly,
                chromeVisible = controlsVisible,
                subtitleDragEnabled = hasActiveSubtitles && !locked && !audioOnly && !inPipMode,
                subtitlePosition = subtitleAppearance.verticalPosition,
                subtitleHitWidthFraction = subtitleHitWidthFraction,
                onSubtitlePositionChange = {
                    session.subtitleAppearance = session.subtitleAppearance.copy(verticalPosition = it)
                },
                modifier = Modifier.matchParentSize()
            )
        }
        if (speedBoostActive) {
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = MaterialTheme.shapes.extraLarge,
                color = tokens.surface.copy(alpha = 0.78f),
                contentColor = glyphContentColor
            ) {
                Text(
                    "2× speed",
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        }
        seekFeedback?.let { feedback ->
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = tokens.surface.copy(alpha = 0.78f),
                    contentColor = glyphContentColor
                ) {
                    Text(
                        feedback,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }
        if (player != null) {
            PlayerControls(
                player = player,
                session = session,
                onPreviousFile = onPreviousFile,
                onNextFile = onNextFile,
                hasPreviousFile = hasPreviousFile,
                hasNextFile = hasNextFile,
                queueItems = queueItems,
                currentQueueIndex = currentQueueIndex,
                onSelectQueueItem = onSelectQueueItem,
                visible = controlsVisible &&
                        !locked &&
                        !inPipMode &&
                        !decoderFailed &&
                        !playbackFailed,
                audioOnly = audioOnly,
                resizeMode = resizeMode,
                onCycleResizeMode = {
                    // The scale preset composes with the aspect mode (its factors are
                    // re-derived from the new base picture), so cycling the aspect
                    // does not clear the chosen scale.
                    resizeMode = resizeMode.next()
                },
                onInteraction = { interactionTick++ },
                onSheetOpenChanged = { sheetOpen = it },
                onEnterPip = activity
                    ?.takeIf { pipAvailable }
                    ?.let { host -> { pipController.enter(host) } },
                onLock = {
                    locked = true
                    lockHintVisible = true
                    notifyControls(false)
                },
                onPreferredAudioLanguage = onPreferredAudioLanguage,
                onPreferredSubtitleLanguage = onPreferredSubtitleLanguage,
                playerTheme = playerTheme,
                pillEnabled = playerPillEnabled,
                iconColor = playerIconColor,
                onSeekStepSecondsChange = onDoubleTapSeekSecondsChange,
                lyricsState = lyricsState,
                onAudioControlsBandChanged = { audioControlsBand = it }
            )
        }
        if (locked) {
            AnimatedVisibility(
                visible = lockHintVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .navigationBarsPadding()
                    .padding(start = 24.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        locked = false
                        lockHintVisible = false
                        notifyControls(true)
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = tokens.surface.copy(alpha = LOCK_ALPHA),
                        contentColor = glyphContentColor
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = stringResource(Res.string.player_unlock_controls)
                    )
                }
            }
        }
    }
}

/** Embedded cover art is used when present, with the track tags falling back to the file name. */
@Composable
private fun AudioStage(
    player: Player,
    fallbackTitle: String,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    modifier: Modifier = Modifier,
    /** vc191 Note 8: bottom band owned by the controls stack; the
     * cover+title block centres in the space above it, never inside it. */
    bottomReserve: Dp = 0.dp
) {
    var metadata by remember(player) { mutableStateOf(player.mediaMetadata) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                metadata = mediaMetadata
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // ONE decode of the embedded artwork (spec R13): the ImageBitmap renders
    // it and the tint below is an average sampled from this same Bitmap.
    val artworkBitmap = remember(metadata) {
        metadata.artworkData?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val artwork = remember(artworkBitmap) { artworkBitmap?.asImageBitmap() }
    val artworkTint = remember(artworkBitmap) { artworkBitmap?.let { averageColor(it) } }

    // Artwork-tint layer (spec §6.6): a soft vertical gradient of the
    // artwork's average colour at token strength over the stageBackground
    // token; the plain token colour is the fallback with no artwork.
    val tintAlpha = if (playerTheme == PlayerTheme.LIGHT) TINT_ALPHA_LIGHT else TINT_ALPHA_DARK
    val stageBrush = if (artworkTint != null) {
        Brush.verticalGradient(
            listOf(
                artworkTint.copy(alpha = tintAlpha),
                tokens.stageBackground
            )
        )
    } else {
        Brush.verticalGradient(listOf(tokens.stageBackground, tokens.stageBackground))
    }

    Box(modifier = modifier.background(stageBrush)) {
    // vc191 Note 8: ONE owned region for the cover+title block — the full
    // stage minus the controls' measured bottom band. The block centres
    // inside this region only, so its title/artist/album lines can never
    // reach the chips row beneath it. This replaces the vc189 Note 20 patch
    // (a blind -28.dp offset on a column centred in the FULL screen), which
    // changed no structure: the centred block and the bottom-anchored
    // controls stack were two independent overlays sharing unowned space,
    // so the block's lower lines still landed across the chips row.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomReserve)
    ) {
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            modifier = Modifier.size(ARTWORK_SIZE)
        ) {
            if (artwork != null) {
                Image(
                    bitmap = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AUDIO_ICON_SIZE)
                    )
                }
            }
        }
        Text(
            text = metadata.title?.toString() ?: fallbackTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 24.dp)
        )
        metadata.artist?.toString()?.let { artist ->
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        metadata.albumTitle?.toString()?.let { album ->
            Text(
                text = album,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
    }
    }
}

/** Average colour of an already-decoded bitmap, sampled (never a second decode). */
private fun averageColor(bitmap: Bitmap): ComposeColor {
    val stepX = (bitmap.width / 32).coerceAtLeast(1)
    val stepY = (bitmap.height / 32).coerceAtLeast(1)
    var r = 0L
    var g = 0L
    var b = 0L
    var count = 0L
    var x = 0
    while (x < bitmap.width) {
        var y = 0
        while (y < bitmap.height) {
            val pixel = bitmap.getPixel(x, y)
            r += Color.red(pixel)
            g += Color.green(pixel)
            b += Color.blue(pixel)
            count++
            y += stepY
        }
        x += stepX
    }
    if (count == 0L) return ComposeColor.Unspecified
    return ComposeColor(
        red = (r / count).toInt(),
        green = (g / count).toInt(),
        blue = (b / count).toInt()
    )
}

private const val TINT_ALPHA_DARK = 0.32f
private const val TINT_ALPHA_LIGHT = 0.16f

/**
 * vc189 Note 29: the ONE mapping from the session's aspect mode to the
 * Media3 surface resize mode, used at PlayerView creation AND on every
 * update, so the two can never disagree. FIT is the session default
 * (PlayerSession.resizeMode) — the surface letterboxes, never stretches.
 * Returns true when the view's mode actually changed.
 */
@androidx.annotation.OptIn(UnstableApi::class)
private fun PlayerView.applyResizeMode(mode: PlayerResizeMode): Boolean {
    val target = when (mode) {
        PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    if (resizeMode == target) return false
    resizeMode = target
    return true
}

private fun VideoSize.toRational(): Rational? =
    if (width > 0 && height > 0) Rational(width, height) else null

/** The size the video is displayed at: coded size with the pixel aspect ratio applied. */
private fun VideoSize.displaySize(): IntSize =
    if (width > 0 && height > 0) {
        IntSize((width * pixelWidthHeightRatio).roundToInt().coerceAtLeast(1), height)
    } else {
        IntSize.Zero
    }

private const val CONTROLLER_TIMEOUT_MS = 3_000L
private const val LOCK_ALPHA = 0.7f

private val AUDIO_ICON_SIZE = 96.dp

private val ARTWORK_SIZE = 260.dp

@OptIn(UnstableApi::class)
private fun PlaybackException.failedDecoderName(): String? =
    generateSequence<Throwable>(this) { it.cause }
        .firstNotNullOfOrNull { cause ->
            when (cause) {
                is MediaCodecRenderer.DecoderInitializationException -> cause.codecInfo?.name
                is MediaCodecDecoderException -> cause.codecInfo?.name
                else -> null
            }
        }
