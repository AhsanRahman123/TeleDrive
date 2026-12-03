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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.media.PipAspectRatio
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.PipPlaybackAction
import com.drdisagree.teledrive.core.media.PipSeek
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
    /** vc200 Item 8: writer for the in-player Background playback switch
     * (the same UserPreferences value [allowBackgroundPlayback] reads). */
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    allowPictureInPicture: Boolean = true,
    /** vc202 W7 (note 12): writer for the in-player Picture-in-picture
     * switch (the same UserPreferences value [allowPictureInPicture] reads). */
    onPictureInPictureChange: (Boolean) -> Unit = {},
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
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice + writer. */
    lyricsVisible: Boolean = true,
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePage by rememberUpdatedState(isActivePage)
    val notifyControls by rememberUpdatedState(onControlsVisibilityChanged)
    // vc200 Item 8: declared before every effect that reads it (the old
    // declaration sat below the dispose effect that now consults it).
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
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
    // vc191 S14: profile-aware HEVC route + the device inventory it was
    // decided from (declared before the creation effect that computes both).
    var hevcRoute by remember(content) { mutableStateOf(HevcPlaybackRoute.DEFAULT) }
    var hevcInventory by remember(content) { mutableStateOf<List<DecoderCandidate>>(emptyList()) }
    var noMain10Decoder by remember(content) { mutableStateOf(false) }
    var forceSoftwareMain10 by remember(content) { mutableStateOf(false) }
    val subtitleAppearance = session.subtitleAppearance
    var resumeReady by remember(player) { mutableStateOf(player?.playbackState == Player.STATE_READY) }
    val resumeReadyForListener by rememberUpdatedState(resumeReady)

    // vc200 Item 8: the app-level controller that can adopt this player
    // when the user leaves with background playback ON (see the dispose
    // effect below), and hand it back when this file's player reopens.
    val backgroundController = koinInject<BackgroundPlaybackController>()

    LaunchedEffect(holder, isActivePage, rebuildTick) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        // vc200 Item 8: a parked player for THIS file is reclaimed, not
        // rebuilt — same instance, position and play state preserved.
        backgroundController.reclaim(fileId)?.let { parked ->
            holder.value = parked.player as ExoPlayer
            backgroundController.noteFullPlayerStarted(fileId)
            return@LaunchedEffect
        }
        backgroundController.noteFullPlayerStarted(fileId)
        // vc191 S14: inventory + (for local files) format probe BEFORE the
        // player is built, so a Main-10 route is decided before prepare(),
        // not after a failure. Every line goes through SafeLog under
        // PlayerPlayback so it lands in the exported app log.
        val inventory = hevcDecoderInventory()
        hevcInventory = inventory
        val localProbe = (content as? PreviewContent.LocalMedia)
            ?.takeIf { !it.isAudio }
            ?.let { probeLocalVideoFormat(it.path) }
        val probedMain10 = localProbe != null && isMain10Hevc(
            codecs = null,
            mimeType = localProbe.mimeType,
            profileIsMain10 = localProbe.profileIsMain10
        )
        val route = when {
            // Watchdog rebuild: the previously trusted decoder rendered no
            // frame, so the route is re-decided with software forced.
            forceSoftwareMain10 -> decideHevcRoute(
                isMain10 = true, candidates = inventory, forceSoftware = true
            )
            useSoftwareSelector -> decideHevcRoute(isMain10 = true, candidates = inventory)
            probedMain10 -> decideHevcRoute(isMain10 = true, candidates = inventory)
            else -> hevcRoute
        }
        hevcRoute = route
        SafeLog.w(
            PlayerPlaybackLog.TAG,
            PlayerPlaybackLog.attemptLine(
                sourceKind = when (content) {
                    is PreviewContent.LocalMedia -> "local"
                    is PreviewContent.StreamedMedia -> "streamed"
                    else -> "other"
                },
                route = route,
                candidates = inventory
            )
        )
        if (probedMain10) {
            SafeLog.w(
                PlayerPlaybackLog.TAG,
                PlayerPlaybackLog.trackLine(
                    codecs = null, mimeType = localProbe?.mimeType, colorTransfer = null,
                    width = localProbe?.width ?: 0, height = localProbe?.height ?: 0,
                    isMain10 = true
                )
            )
        }
        if (route == HevcPlaybackRoute.NO_MAIN10_DECODER) {
            // Honest end of the line, before any black screen: no decoder on
            // this device verifies Main 10 for this content.
            SafeLog.e(
                PlayerPlaybackLog.TAG,
                "no Main-10-capable HEVC decoder on this device; " +
                    PlayerPlaybackLog.inventoryLine(inventory)
            )
            noMain10Decoder = true
            return@LaunchedEffect
        }
        val inventoryByName = inventory.associateBy { it.name }
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val infos = MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    .filterNot { it.name in failedDecoders }
                // vc191 S14: for video/hevc on a Main-10 route, the selector
                // serves ONLY verified Main-10 decoders, selected one first
                // (profile-aware, decided above). Every other mime and the
                // DEFAULT route keep the default ordering byte-for-byte.
                if (mimeType == "video/hevc" &&
                    (route == HevcPlaybackRoute.HARDWARE_MAIN10 ||
                        route == HevcPlaybackRoute.SOFTWARE_MAIN10)
                ) {
                    val candidates = infos.map { info ->
                        inventoryByName[info.name] ?: DecoderCandidate(
                            name = info.name,
                            isSoftware = if (android.os.Build.VERSION.SDK_INT >= 29) {
                                info.softwareOnly
                            } else {
                                isSoftwareDecoderName(info.name)
                            }
                        )
                    }
                    val ordered = orderDecodersForRoute(candidates, route)
                    SafeLog.w(
                        PlayerPlaybackLog.TAG,
                        "selector route=$route chosen=${ordered.firstOrNull()?.name ?: "none"} " +
                            "candidates=${ordered.joinToString(",") { it.name }}"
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
                // vc200 Item 8: leaving the player with the master toggle
                // ON parks the player in the app-level controller instead
                // of releasing it — playback continues while the user
                // browses the app, the mini-player (MainActivity) controls
                // it, and reopening this file reclaims the same instance.
                // Toggle OFF (or a newer player already took over, e.g. a
                // pager swipe) releases exactly as before.
                val isAudioNow = when (content) {
                    is PreviewContent.LocalMedia -> content.isAudio
                    is PreviewContent.StreamedMedia -> content.isAudio
                    else -> false
                }
                if (backgroundController.shouldParkOnLeave(fileId, backgroundAllowed)) {
                    backgroundController.park(
                        BackgroundPlaybackController.ParkedPlayback(
                            fileId = fileId,
                            title = title,
                            isAudio = isAudioNow,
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
    // vc200 Item 8 (diagnosis A): this observer previously closed over the
    // `player` value of the first composition — null, because the player
    // is built in a LaunchedEffect afterwards — and DisposableEffect's
    // only key was the lifecycle owner, so it NEVER re-ran with a real
    // player: ON_STOP paused a null reference and the Settings toggle's
    // OFF state never stopped background audio. It now reads the current
    // player through rememberUpdatedState, like the other effects here.
    val currentPlayer by rememberUpdatedState(player)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val activePlayer = currentPlayer
                if (resumeReadyForListener && activePlayer != null) {
                    PlaybackResumeStore.save(
                        context, fileId, activePlayer.currentPosition, activePlayer.duration
                    )
                }
                if (!backgroundAllowed) activePlayer?.pause()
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
    // vc203 Note 10: the selected video track's rotation metadata
    // (Format.rotationDegrees, fed from onTracksChanged below).
    // VideoSize carries no usable rotation in Media3 1.11 — its
    // unappliedRotationDegrees is deprecated and always zero — so
    // the track format is the only place the displayed orientation
    // can be learned. 0 until the tracks arrive; onTracksChanged
    // refreshes the ratio/display size the moment it lands.
    var videoRotationDegrees by remember(player) { mutableIntStateOf(0) }
    var videoRatio by remember(player) {
        mutableStateOf(player?.videoSize?.toRational(videoRotationDegrees))
    }
    // Display size of the current video (pixel aspect applied) and of the stage the
    // PlayerView fills; the manual scale preset's factors are computed from these.
    var videoDisplaySize by remember(player) {
        mutableStateOf(player?.videoSize?.displaySize(videoRotationDegrees) ?: IntSize.Zero)
    }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    // vc202 W7: the stage's window bounds, offered to PipController as
    // the PiP sourceRectHint (transition polish only; never a publish
    // trigger, so layout churn cannot reset the PiP window).
    var stageBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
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
                    // vc203 Note 10: the track's rotation metadata —
                    // the displayed shape's missing half. Refresh the
                    // ratio/display size from the last known coded
                    // size so a rotated video publishes its DISPLAYED
                    // (e.g. portrait) ratio, not its coded one.
                    videoRotationDegrees =
                        if (format.rotationDegrees == androidx.media3.common.Format.NO_VALUE) {
                            0
                        } else {
                            format.rotationDegrees
                        }
                    val currentSize = player.videoSize
                    if (currentSize.width > 0 && currentSize.height > 0) {
                        videoRatio = currentSize.toRational(videoRotationDegrees)
                        videoDisplaySize = currentSize.displaySize(videoRotationDegrees)
                    }
                    main10Detected = isMain10Hevc(
                        codecs = format.codecs,
                        mimeType = format.sampleMimeType,
                        colorTransfer = format.colorInfo?.colorTransfer
                    )
                    // vc191 S14: the selected format, in the exported log.
                    SafeLog.w(
                        PlayerPlaybackLog.TAG,
                        PlayerPlaybackLog.trackLine(
                            codecs = format.codecs,
                            mimeType = format.sampleMimeType,
                            colorTransfer = format.colorInfo?.colorTransfer,
                            width = format.width, height = format.height,
                            isMain10 = main10Detected
                        )
                    )
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrameWatchdog.onFirstFrame()
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    "firstFrame rendered decoder=${currentVideoDecoder ?: "unknown"} route=$hevcRoute"
                )
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                sized = videoSize.width > 0 && videoSize.height > 0
                videoRatio = videoSize.toRational(videoRotationDegrees)
                videoDisplaySize = videoSize.displaySize(videoRotationDegrees)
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
                // vc191 S14: the same failure, with the full cause chain,
                // through SafeLog so it is in his exported app log.
                SafeLog.e(
                    PlayerPlaybackLog.TAG,
                    PlayerPlaybackLog.errorLine(
                        error.errorCode,
                        PlaybackException.getErrorCodeName(error.errorCode),
                        error
                    ) + " decoder=${currentVideoDecoder ?: "unknown"} route=$hevcRoute",
                    error
                )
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
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    PlayerPlaybackLog.decoderLine(
                        decoderName,
                        hevcInventory.firstOrNull { it.name == decoderName }
                    ) + " route=$hevcRoute"
                )
            }
        }
        (player as? ExoPlayer)?.addAnalyticsListener(analyticsListener)
        onDispose {
            player.removeListener(listener)
            (player as? ExoPlayer)?.removeAnalyticsListener(analyticsListener)
        }
    }

    // vc191 S14: streamed media cannot be probed before the player exists,
    // so the route is enforced the moment BOTH the Main-10 track and the
    // actually-initialized decoder are known — before the first frame is
    // due, not after 8 s of black. If the initialized decoder is not the
    // profile-aware selection, rebuild once on the correct route; if no
    // decoder verifies Main 10, go straight to the honest codec surface.
    LaunchedEffect(player, main10Detected, currentVideoDecoder) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!main10Detected || audioOnly) return@LaunchedEffect
        if (hevcRoute != HevcPlaybackRoute.DEFAULT) return@LaunchedEffect
        // An empty inventory means the codec-list query failed, not that no
        // decoder exists — never turn "unknown" into the honest-error path.
        if (hevcInventory.isEmpty()) return@LaunchedEffect
        val decoderName = currentVideoDecoder ?: return@LaunchedEffect
        val decision = decideHevcRoute(isMain10 = true, candidates = hevcInventory)
        when (decision) {
            HevcPlaybackRoute.NO_MAIN10_DECODER -> {
                SafeLog.e(
                    PlayerPlaybackLog.TAG,
                    "no Main-10-capable HEVC decoder on this device; " +
                        PlayerPlaybackLog.inventoryLine(hevcInventory)
                )
                hevcRoute = decision
                noMain10Decoder = true
                main10Failed = true
                decoderFailed = true
                activePlayer.pause()
            }
            else -> {
                val selected = selectedDecoderForRoute(decision, hevcInventory)
                if (selected != null && selected.name != decoderName) {
                    SafeLog.w(
                        PlayerPlaybackLog.TAG,
                        "route enforcement: decoder=$decoderName is not the Main-10 " +
                            "selection ${selected.name}; rebuilding on route=$decision"
                    )
                    hevcRoute = decision
                    PlaybackResumeStore.save(
                        context, fileId, activePlayer.currentPosition, activePlayer.duration
                    )
                    activePlayer.release()
                    holder.value = null
                    rebuildTick++
                } else {
                    // The running decoder already IS the selection: pin the
                    // route so any later rebuild of this content serves the
                    // same verified Main-10 list from its selector.
                    hevcRoute = decision
                    SafeLog.w(
                        PlayerPlaybackLog.TAG,
                        "route enforcement: decoder=$decoderName already matches route=$decision"
                    )
                }
            }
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
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    "watchdog: no first frame from decoder=${currentVideoDecoder ?: "unknown"}; " +
                        "rebuilding with the verified software Main-10 decoder forced"
                )
                // Save the position BEFORE release: the creation effect seeks
                // to the stored resume position, so the rebuilt player resumes here.
                PlaybackResumeStore.save(context, fileId, activePlayer.currentPosition, activePlayer.duration)
                activePlayer.release()
                holder.value = null
                useSoftwareSelector = true
                forceSoftwareMain10 = true
                rebuildTick++
            }
            WatchdogAction.SHOW_CODEC_ERROR -> {
                SafeLog.e(
                    PlayerPlaybackLog.TAG,
                    "watchdog: still no first frame after the software Main-10 rebuild; " +
                        "decoder=${currentVideoDecoder ?: "unknown"} — codec-unsupported surface"
                )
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

    val pipAllowed by rememberUpdatedState(allowPictureInPicture)
    val pipOwner = remember { Any() }
    DisposableEffect(pipController, pipOwner, videoRatio, activePage, audioOnly, pipAllowed) {
        // vc202 W7: with the PiP toggle OFF no video is offered, so
        // leaving the player cannot enter PiP (PipController's own
        // userEnabled gate, fed by MainActivity, is the second lock).
        pipController.offerVideo(
            pipOwner,
            videoRatio.takeIf { activePage && !audioOnly && pipAllowed }
        )
        onDispose { pipController.offerVideo(pipOwner, null) }
    }

    // vc202 W7: keep the PiP sourceRectHint fresh (stored only — the
    // controller never republishes params for a rect change).
    LaunchedEffect(stageBounds, pipOwner) {
        pipController.offerSourceRect(
            pipOwner,
            stageBounds?.let { bounds ->
                android.graphics.Rect(
                    bounds.left.toInt(), bounds.top.toInt(),
                    bounds.right.toInt(), bounds.bottom.toInt()
                )
            }
        )
    }

    // vc202 W7: offer playback state so the PiP window carries working
    // play/pause (and prev/next where this player has them) as
    // RemoteActions. PiP-window only — nothing here touches the
    // player's own UI or behaviour.
    val nextFileCallback by rememberUpdatedState(onNextFile)
    val previousFileCallback by rememberUpdatedState(onPreviousFile)
    // vc203 Note 11: the PiP rewind / fast-forward step is the SAME
    // double-tap seek interval the gesture and the transport buttons
    // use (session.seekStepSeconds, synced from the persisted
    // setting above) — never a PiP-side fixed value. It is an effect
    // key so changing the setting re-offers the actions with the new
    // titles and jumps.
    val pipSeekSeconds = sanitizeDoubleTapSeekSeconds(session.seekStepSeconds)
    DisposableEffect(
        pipController, pipOwner, player, playing, hasNextFile, hasPreviousFile,
        activePage, audioOnly, pipSeekSeconds
    ) {
        if (player != null && activePage && !audioOnly) {
            pipController.offerPlayback(
                owner = pipOwner,
                playing = playing,
                hasNext = hasNextFile,
                hasPrevious = hasPreviousFile,
                seekSeconds = pipSeekSeconds
            ) { action ->
                when (action) {
                    PipPlaybackAction.PLAY_PAUSE ->
                        if (player.isPlaying) player.pause() else player.play()
                    PipPlaybackAction.NEXT -> nextFileCallback()
                    PipPlaybackAction.PREVIOUS -> previousFileCallback()
                    PipPlaybackAction.REWIND -> player.seekTo(
                        PipSeek.targetMs(
                            positionMs = player.currentPosition,
                            durationMs = player.duration,
                            seekSeconds = pipSeekSeconds,
                            forward = false
                        )
                    )
                    PipPlaybackAction.FAST_FORWARD -> player.seekTo(
                        PipSeek.targetMs(
                            positionMs = player.currentPosition,
                            durationMs = player.duration,
                            seekSeconds = pipSeekSeconds,
                            forward = true
                        )
                    )
                }
            }
        }
        onDispose { pipController.clearPlayback(pipOwner) }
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
                lyricsState = lyricsState,
                lyricsVisible = lyricsVisible,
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
                    .onGloballyPositioned { stageBounds = it.boundsInWindow() }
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
        if (decoderFailed || playbackFailed || noMain10Decoder) {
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
                        if (decoderFailed || noMain10Decoder) {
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
                if (main10Failed || noMain10Decoder) {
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
                if (decoderFailed || noMain10Decoder) {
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
                        !noMain10Decoder &&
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
                backgroundPlayback = allowBackgroundPlayback,
                onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                pictureInPicture = allowPictureInPicture,
                onPictureInPictureChange = onPictureInPictureChange,
                lyricsVisible = lyricsVisible,
                onLyricsVisibleChange = onLyricsVisibleChange,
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
    bottomReserve: Dp = 0.dp,
    /** vc200 Item 9: lyrics state for the stage's inline lyrics region. */
    lyricsState: LyricsState? = null,
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice. */
    lyricsVisible: Boolean = true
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

    // vc200 Item 9: the stage is the lyrics' home. When lyrics exist they
    // render IN the stage's flexible space below the artwork block (the
    // same LyricsLines rendering as the bottom sheet, which stays as the
    // expanded view); when they do not, NO space is reserved — the
    // artwork block centres in the full stage exactly as before, so a
    // track without lyrics leaves no empty void.
    // vc202 W2 note 3(d): hidden lyrics reserve no stage space, exactly
    // like a track with no lyrics (predicate in LyricsState.kt).
    val stageLyrics = stageLyricsContent(lyricsState, lyricsVisible)
    var stagePositionMs by remember(player) {
        mutableLongStateOf(player.currentPosition.coerceAtLeast(0L))
    }
    LaunchedEffect(player, stageLyrics) {
        if (stageLyrics == null) return@LaunchedEffect
        while (true) {
            stagePositionMs = player.currentPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }

    Box(modifier = modifier.background(stageBrush)) {
        // vc191 Note 8: ONE owned region — the full stage minus the
        // controls' measured bottom band, so the artwork block's
        // title/artist/album lines can never reach the chips row beneath
        // it (this replaced the vc189 Note 20 blind-offset patch, whose
        // centred block and bottom-anchored controls were two independent
        // overlays sharing unowned space).
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomReserve)
        ) {
            if (stageLyrics != null) {
                // vc200 Item 9: artwork block on top, lyrics region taking
                // the stage's remaining flexible space below it.
                // vc202 W8: the block is the COMPACT header (small artwork
                // beside the title/artist/album) while lyrics are on stage,
                // so the bounded lyrics region below gets the height the
                // full artwork block would otherwise take — the same
                // shrink-for-lyrics form the reference players use.
                AudioArtworkBlock(
                    metadata = metadata,
                    artwork = artwork,
                    fallbackTitle = fallbackTitle,
                    compact = audioArtworkCompact(hasLyrics = true),
                    modifier = Modifier.padding(top = 20.dp)
                )
                LyricsLines(
                    content = stageLyrics,
                    positionMs = stagePositionMs,
                    tokens = tokens,
                    playerTheme = playerTheme,
                    sourceLabel = (lyricsState as? LyricsState.Found)?.sourceLabel,
                    modifier = Modifier.weight(1f),
                    // vc202 W2 note 3(a): tap a synced line on the stage —
                    // seek the stage's own player there and play from there.
                    onSeekToLine = { targetMs ->
                        player.seekTo(targetMs)
                        player.play()
                    }
                )
            } else {
                // No lyrics: no reserved gap — the block centres in the
                // full stage region exactly as before Item 9.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AudioArtworkBlock(
                        metadata = metadata,
                        artwork = artwork,
                        fallbackTitle = fallbackTitle,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

/** The audio stage's cover artwork card, shared by both block forms below. */
@Composable
private fun AudioArtworkImage(
    artwork: androidx.compose.ui.graphics.ImageBitmap?,
    size: Dp
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        modifier = Modifier.size(size)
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
                    modifier = Modifier.size(if (size <= COMPACT_ARTWORK_SIZE) 28.dp else AUDIO_ICON_SIZE)
                )
            }
        }
    }
}

/**
 * The audio stage's cover + title/artist/album block (Item 9 extraction).
 *
 * vc202 W8: two forms of the SAME block, chosen by the pure
 * [audioArtworkCompact] decision. Full (no lyrics on stage): the centred
 * 260dp artwork with centred title/artist/album below it, exactly as
 * before. Compact (lyrics on stage): a header row — the 64dp artwork
 * with the title/artist/album left-aligned beside it — so the lyrics
 * region owns the stage height instead of the artwork.
 */
@Composable
private fun AudioArtworkBlock(
    metadata: MediaMetadata,
    artwork: androidx.compose.ui.graphics.ImageBitmap?,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (compact) {
        Row(
            modifier = modifier.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AudioArtworkImage(artwork = artwork, size = COMPACT_ARTWORK_SIZE)
            Column(modifier = Modifier.padding(start = 16.dp)) {
                Text(
                    text = metadata.title?.toString() ?: fallbackTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                metadata.artist?.toString()?.let { artist ->
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                metadata.albumTitle?.toString()?.let { album ->
                    Text(
                        text = album,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
        return
    }
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AudioArtworkImage(artwork = artwork, size = ARTWORK_SIZE)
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

/** vc202 W7: the PiP ratio is the DISPLAYED shape — coded size with the
 * pixel aspect ratio applied — so anamorphic videos get a PiP window
 * shaped like the picture the user actually sees.
 * vc203 Note 10: the displayed shape also honours the rotation
 * metadata: a video coded landscape whose track carries rotation
 * 90/270 displays PORTRAIT, and vc202 published the un-rotated
 * landscape ratio for it — the PiP window took the wrong orientation
 * class, which the framework then refuses to change while PiP is
 * shown. The rotation comes from the selected track's
 * Format.rotationDegrees (fed in by the caller): VideoSize itself
 * carries none in Media3 1.11 — its unappliedRotationDegrees field
 * is deprecated and always zero. The swap lives in the pure
 * PipAspectRatio.displayedSize so it is unit-pinned. */
private fun VideoSize.toRational(rotationDegrees: Int): Rational? {
    val display = displaySize(rotationDegrees)
    return if (display.width > 0 && display.height > 0) {
        Rational(display.width, display.height)
    } else {
        null
    }
}

/** The size the video is displayed at: coded size with the pixel aspect
 * ratio applied and the track rotation honoured (90/270 swap axes). */
private fun VideoSize.displaySize(rotationDegrees: Int): IntSize {
    val displayed = PipAspectRatio.displayedSize(
        width = width,
        height = height,
        pixelWidthHeightRatio = pixelWidthHeightRatio,
        rotationDegrees = rotationDegrees
    )
    return displayed?.let { IntSize(it.first, it.second) } ?: IntSize.Zero
}

private const val CONTROLLER_TIMEOUT_MS = 3_000L
private const val LOCK_ALPHA = 0.7f

private val AUDIO_ICON_SIZE = 96.dp

private val ARTWORK_SIZE = AUDIO_ARTWORK_FULL_DP.dp

/** vc202 W8: the compact header's artwork edge (see [audioArtworkSizeDp]). */
private val COMPACT_ARTWORK_SIZE = AUDIO_ARTWORK_COMPACT_DP.dp

/**
 * vc191 S14: the device's HEVC decoder inventory with VERIFIED Main-10
 * capability, read from the platform codec list (advertised profile levels
 * include an HEVC Main 10 profile). This is the capability check vc189
 * never made. Pure decision-making on this list lives in Main10Hevc.kt.
 */
private fun hevcDecoderInventory(): List<DecoderCandidate> = runCatching {
    val main10Profiles = setOf(
        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
    )
    android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos
        .filter { !it.isEncoder }
        .filter { info -> info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) } }
        .map { info ->
            val capabilities = runCatching {
                info.getCapabilitiesForType("video/hevc")
            }.getOrNull()
            DecoderCandidate(
                name = info.name,
                isSoftware = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    info.isSoftwareOnly
                } else {
                    isSoftwareDecoderName(info.name)
                },
                supportsMain10 = capabilities?.profileLevels
                    ?.any { it.profile in main10Profiles } == true
            )
        }
}.getOrDefault(emptyList())

/** Result of the pre-playback local-file probe (vc191 S14). */
private data class LocalVideoProbe(
    val mimeType: String?,
    val profileIsMain10: Boolean,
    val width: Int,
    val height: Int
)

/**
 * vc191 S14: probe a local file's video track BEFORE the player is built.
 * The platform-reported codec profile is the signal vc189 lacked for SDR
 * Main 10 (its detection needed a codecs string or an HDR transfer, and
 * SDR rips have neither guarantee). Returns null when no video track can
 * be read; the caller then falls back to the track-selection route.
 */
private fun probeLocalVideoFormat(path: String): LocalVideoProbe? {
    val extractor = android.media.MediaExtractor()
    return try {
        extractor.setDataSource(path)
        var probe: LocalVideoProbe? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME)
            if (mime?.startsWith("video/") == true) {
                val profile = if (format.containsKey(android.media.MediaFormat.KEY_PROFILE)) {
                    format.getInteger(android.media.MediaFormat.KEY_PROFILE)
                } else {
                    null
                }
                probe = LocalVideoProbe(
                    mimeType = mime,
                    profileIsMain10 = profile ==
                        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                        profile ==
                        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                    width = if (format.containsKey(android.media.MediaFormat.KEY_WIDTH)) {
                        format.getInteger(android.media.MediaFormat.KEY_WIDTH)
                    } else 0,
                    height = if (format.containsKey(android.media.MediaFormat.KEY_HEIGHT)) {
                        format.getInteger(android.media.MediaFormat.KEY_HEIGHT)
                    } else 0
                )
                break
            }
        }
        probe
    } catch (_: Exception) {
        null
    } finally {
        extractor.release()
    }
}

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
