package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.Button
import com.drdisagree.teledrive.resources.common_retry
import android.content.ContentValues
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Rational
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.widget.Toast
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.draw.clip
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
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
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import androidx.compose.ui.graphics.Brush
import android.graphics.Bitmap
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.presentation.components.BufferingPill
import com.drdisagree.teledrive.presentation.components.playerShowsBuffering
import com.drdisagree.teledrive.presentation.components.stockBufferingVisible
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.player_codec_unsupported
import com.drdisagree.teledrive.resources.player_main10_unsupported_details
import com.drdisagree.teledrive.resources.player_playback_failed
import com.drdisagree.teledrive.resources.preview_open_with
import com.drdisagree.teledrive.resources.player_unlock_controls
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.milliseconds

/**
 * PlayerView renders only the video; controls are Compose so they follow the theme and window
 * insets.
 */
@OptIn(UnstableApi::class, ExperimentalLayoutApi::class)
@Composable
fun MediaPlayer(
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
    /** vc270: folder/album name for the header file count. */
    folderName: String = "",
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
    /** vc238: floating window on Back from video (initial ON); writer
     * for the in-player switch, same persisted value Settings reads. */
    floatingWindow: Boolean = true,
    onFloatingWindowChange: (Boolean) -> Unit = {},
    previewBackgroundMode: PreviewBackgroundMode = PreviewBackgroundMode.THEME,
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerPillEnabled: Boolean = true,
    playerIconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    /** vc235 items 4/7/8/9: backing, custom colours, top row, pinch zoom. */
    playerBackingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    playerCustomColors: String = "",
    playerTopRowButtons: String = "",
    playerPinchZoomEnabled: Boolean = true,
    playerPinchZoomKeepOpen: Boolean = true,
    preferredAudioLanguage: String = "",
    preferredSubtitleLanguage: String = "",
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    doubleTapSeekSeconds: Int = DEFAULT_DOUBLE_TAP_SEEK_SECONDS,
    onDownload: () -> Unit = {},
    /** vc280: open the local copy in another app; null (no local
     *  copy / streamed-only) hides the action on the failure
     *  surface. Streamed open-in-other needs a local HTTP server
     *  this app does not have — held back, never a dead button. */
    onOpenOther: (() -> Unit)? = null,
    onDoubleTapSeekSecondsChange: (Int) -> Unit = {},
    session: PlayerSession = remember { PlayerSession() },
    /** Note 37: embedded-lyrics state for the audio surface; null = no chip. */
    lyricsState: LyricsState? = null,
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice + writer. */
    lyricsVisible: Boolean = true,
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    /** vc203 (report 82 note 15): the persisted lyrics sync offset + writer. */
    lyricsSyncOffsetMs: Long = 0L,
    lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    lyricsTextScale: Float = 1.0f,
    onLyricsTextScaleChange: (Float) -> Unit = {},
    lyricsFontWeight: String = "SemiBold",
    lyricsFontFamily: String = "Sans",
    queueAutoplay: Boolean = true,
    onQueueAutoplayChange: (Boolean) -> Unit = {},
    onLyricsSyncOffsetChange: (Long) -> Unit = {},
    /** vc211: the lyrics view's manual source picker — enabled source
     * labels + pick callback, threaded to the controls unchanged. */
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    /** vc215: romanization language toggles for the lyrics sheet. */
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    /** vc235 Arc video player: "ARC" selects the Arc chrome for video;
     * anything else (default) keeps the stock chrome byte-identical. */
    videoPlayerStyle: String = "",
    /** vc235 Arc: host actions the Arc header/more-grid expose. Null
     * hides the cell (archive/local routes pass null). */
    onBack: () -> Unit = {},
    isFavourite: Boolean? = null,
    onToggleFavourite: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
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
    // vc235 item 3: NextLib extension preference + one-shot runtime recovery.
    var preferExtensionRenderer by remember(content) { mutableStateOf(false) }
    var extensionRecovered by remember(content) { mutableStateOf(false) }
    val subtitleAppearance = session.subtitleAppearance
    var resumeReady by remember(player) { mutableStateOf(player?.playbackState == Player.STATE_READY) }
    val resumeReadyForListener by rememberUpdatedState(resumeReady)

    // vc200 Item 8: the app-level controller that can adopt this player
    // when the user leaves with background playback ON (see the dispose
    // effect below), and hand it back when this file's player reopens.
    val backgroundController = koinInject<BackgroundPlaybackController>()

    // vc258: register the on-screen player with the controller so the
    // media foreground service protects it when the app is
    // backgrounded with the player still open (the vc257 stall).
    // Starts the service only under the background toggle.
    DisposableEffect(player) {
        val activePlayer = player
        val isAudioContent = when (content) {
            is PreviewContent.LocalMedia -> content.isAudio
            is PreviewContent.StreamedMedia -> content.isAudio
            else -> false
        }
        // Guardian fix: video is locked ground — no FGS registration
        // for video (PiP/background video behaviour unchanged).
        if (activePlayer == null || !isAudioContent) {
            onDispose { }
        } else {
            val registration = activePlaybackFor(activePlayer, fileId, title)
            backgroundController.registerActive(registration, backgroundAllowed)
            onDispose { backgroundController.unregisterActive(registration) }
        }
    }

    LaunchedEffect(holder, isActivePage, rebuildTick) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        // vc200 Item 8: a parked player for THIS file is reclaimed, not
        // rebuilt — same instance, position and play state preserved.
        backgroundController.reclaim(fileId)?.let { parked ->
            // vc241: the sleep deadline / AB points parked with the
            // player come back into this fresh session, so the
            // countdown shows, cancel works, and the in-player
            // effects enforce again (the parked guard has stopped).
            parked.session?.let { session.restoreParkedTimerStateFrom(it) }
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
                isMain10 = true, candidates = inventory, forceSoftware = true,
                softwareExtensionAvailable = nextLibExtensionAvailable()
            )
            useSoftwareSelector -> decideHevcRoute(
                isMain10 = true, candidates = inventory,
                softwareExtensionAvailable = nextLibExtensionAvailable()
            )
            probedMain10 -> decideHevcRoute(
                isMain10 = true, candidates = inventory,
                softwareExtensionAvailable = nextLibExtensionAvailable()
            )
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
        // vc235 item 3: hardware-first (MODE_ON) for everything; the FFmpeg
        // extension is preferred only for Main 10 with no verified platform
        // decoder, or after a runtime failure forced the recovery rebuild.
        val preferExtension = preferExtensionRenderer ||
            route == HevcPlaybackRoute.SOFTWARE_EXTENSION_MAIN10
        val renderers = nextLibRenderersFactory(context, preferExtension)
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
        holder.value = ExoPlayer.Builder(context, renderers)
            .apply {
                // vc258 background-stall hardening, AUDIO ONLY
                // (guardian: video is locked ground and keeps the
                // exact vc257 builder): wake mode holds CPU/Wi-Fi
                // locks while playing, audio attributes enable
                // audio-focus handling, deep buffer rides through
                // network hiccups instead of stalling on loading.
                val audioContent = when (content) {
                    is PreviewContent.LocalMedia -> content.isAudio
                    is PreviewContent.StreamedMedia -> content.isAudio
                    else -> false
                }
                if (audioContent) {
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
            }
            .build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(audioLanguage.ifEmpty { null })
                .setPreferredTextLanguage(subtitleLanguage.ifEmpty { null })
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleLanguage.isEmpty())
                .build()
            // vc260 slice D: the one shared media recipe
            // (buildMediaSource) — the background advance swaps the
            // same player's source through exactly this construction.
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
                // vc260 slice D ownership guard: a same-player advance
                // transferred this player to the next file. The old
                // page disposing must not save resume under the old
                // file, park it again, release it, or clear the full
                // player record — it is playing the next song.
                if (backgroundController.isTransferredAway(activePlayer, fileId)) {
                    return@let
                }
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
                        parkedPlaybackFor(
                            context = context,
                            player = activePlayer,
                            fileId = fileId,
                            title = title,
                            isAudio = isAudioNow,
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
        // vc260 slice D: when the pager syncs to the advanced-to
        // page this page goes inactive — pausing here would pause
        // the next song on the transferred player.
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
            // vc260 slice D: after a background advance this page is
            // still the pager's settled page until the ON_START sync,
            // but the player is on the next song — never write its
            // position under this file's resume key.
            if (backgroundController.isTransferredAway(activePlayer, fileId)) break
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

    val tokens = playerTokens(playerTheme, playerPillEnabled, playerBackingStrength, playerCustomColors)
    // vc189 Note 32: the explicit icon-colour choice wins for MediaPlayer's
    // own over-video badges/buttons too (PlayerControls applies the same
    // precedence to the control glyphs).
    val glyphContentColor = guardedGlyphColor(
        playerIconColor.glyphColorOrNull(), tokens.discSurface, tokens.content
    )
    val audioOnly = when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }
    // vc235 Arc video chrome: only for video, only when selected. The
    // mirror session value is read here (composition scope) so
    // toggling it in the Arc chrome recomposes the stage transform;
    // it stays inert in stock mode.
    val arcVideo = videoPlayerStyle == "ARC" && !audioOnly
    val arcMirror = arcVideo && session.mirror
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    var interactionTick by remember { mutableIntStateOf(0) }

    // The manual scale preset is per-track: a new file always starts at Best fit.
    LaunchedEffect(fileId) { session.resetVideoScale() }

    // vc238 item 10: AB points and the end-of-video timer belong to one
    // file. Switching files resets them; rotation (same file id, the
    // activity is not recreated) keeps them and the mirror.
    LaunchedEffect(fileId) {
        val previous = session.arcStateFileId
        if (previous != null && previous != fileId) {
            session.abRepeatA = -1L
            session.abRepeatB = -1L
            session.endOfVideoTimer = false
        }
        session.arcStateFileId = fileId
    }

    // vc203 (report 82 note 12e): the audio controls band's height is a
    // FIXED, calculated constant (AudioPlayerLayout.kt) — the stage
    // reserves exactly it and the band is exactly it. vc191/vc202
    // measured the band at runtime and fed the measurement back into
    // the stage's padding; the band's height is content-dependent
    // (conditional chips, the speed label), so the measurement could
    // oscillate and the two overlays relaid out against each other —
    // the flicker/overlap mechanism of report 82 note 4. The callback
    // still fires (with the same constant) for contract compatibility.
    var audioControlsBand by remember { mutableStateOf(AUDIO_CONTROLS_BAND_DP.dp) }
    var locked by remember(content) { mutableStateOf(false) }
    var lockHintVisible by remember(content) { mutableStateOf(false) }
    val visibleControls by rememberUpdatedState(controlsVisible)
    var resizeMode by session::resizeMode
    // vc235 item 9: pinch zoom state (per file; reset below).
    var pinchZoom by remember(content) { mutableStateOf(PinchZoomState.Identity) }
    val zoomScope = androidx.compose.runtime.rememberCoroutineScope()
    fun resetPinchZoom() { pinchZoom = PinchZoomState.Identity }
    LaunchedEffect(fileId, resizeMode) { resetPinchZoom() }
    androidx.activity.compose.BackHandler(enabled = pinchZoom.isZoomed && !locked) {
        resetPinchZoom()
    }
    LaunchedEffect(player) {
        // vc235 item 5: every (re)built player receives the session speed,
        // logged with its identity so a stale-instance write is visible
        // in the exported log instead of silent.
        player?.let { active ->
            active.setPlaybackSpeed(session.speed)
            SafeLog.w(
                "PlayerSpeed",
                "apply on player=${System.identityHashCode(active)} " +
                    "session=${speedLabel(session.speed)} " +
                    "readBack=${speedLabel(active.playbackParameters.speed)}"
            )
        }
    }
    // vc189 Note 24: the persisted Settings value is the session's interval —
    // the double-tap gesture below reads ONLY session.seekStepSeconds, so
    // syncing here is what makes the chosen value apply everywhere.
    LaunchedEffect(doubleTapSeekSeconds) {
        session.seekStepSeconds = sanitizeDoubleTapSeekSeconds(doubleTapSeekSeconds)
    }
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var sized by remember(player) { mutableStateOf((player?.videoSize?.width ?: 0) > 0) }
    // vc278 (Notes 8/53): poster holds until the first frame
    // renders for this file, not until video size arrives.
    // A reclaimed already-READY player has a frame; a fresh
    // streamed resume does not, however deep the position.
    var firstFrameRendered by remember(player, fileId) {
        mutableStateOf(
            player?.playbackState == Player.STATE_READY
        )
    }
    var endedState by remember(player, fileId) {
        mutableStateOf(
            player?.playbackState == Player.STATE_ENDED
        )
    }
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
    // vc235 item 9: rotation resets pinch zoom exactly to fit.
    val stageIsLandscape = stageSize.width > stageSize.height
    LaunchedEffect(stageIsLandscape) { if (stageSize != IntSize.Zero) resetPinchZoom() }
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
    // vc240: buffering incl. initial (player not built / not READY),
    // tracked here so the sign can live OUTSIDE the chrome gate.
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
    var playbackErrorDetails by remember(player) { mutableStateOf<String?>(null) }
    // Bounded cannot-play for audio (2026-12-24): buffering
    // forever with no error and no position advance fails
    // into the existing error + Retry surface instead of
    // endless Loading. Video keeps its own watchdogs.
    LaunchedEffect(player, audioOnly) {
        val activePlayer = player ?: return@LaunchedEffect
        if (!audioOnly) return@LaunchedEffect
        val watchdog = AudioBufferingWatchdog()
        while (true) {
            delay(1_000)
            if (playbackFailed || decoderFailed) continue
            val failed = watchdog.poll(
                buffering = activePlayer.playbackState ==
                    Player.STATE_BUFFERING,
                playing = activePlayer.isPlaying,
                playWhenReady = activePlayer.playWhenReady,
                positionMs = activePlayer.currentPosition,
                nowMs = android.os.SystemClock.elapsedRealtime()
            )
            if (failed) {
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    "audio buffering cap reached file=$fileId " +
                        "positionMs=${activePlayer.currentPosition} " +
                        "durationMs=${activePlayer.duration}"
                )
                playbackErrorDetails =
                    "The song could not be loaded. " +
                        "Check your connection, then try again."
                playbackFailed = true
                buffering = false
            }
        }
    }
    var seekFeedback by remember(player) { mutableStateOf<String?>(null) }
    var speedBoostActive by remember(player) { mutableStateOf(false) }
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
                endedState = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY) resumeReady = true
                buffering = playerShowsBuffering(
                    playbackBuffering = playbackState == Player.STATE_BUFFERING,
                    ready = playbackState == Player.STATE_READY ||
                        playbackState == Player.STATE_ENDED,
                    error = if (playbackFailed || decoderFailed) "failed" else null
                )
                if (playbackState == Player.STATE_ENDED) {
                    if (backgroundController.isTransferredAway(player, fileId)) {
                        // vc260 slice D: this page's player advanced
                        // to the next song in the background and THAT
                        // song just ended. Per-file state (resume key,
                        // end timer) belongs to the old file; the
                        // advance handler owns the current track's.
                        playbackFinished()
                    } else if (session.endOfVideoTimer) {
                        PlaybackResumeStore.clear(context, fileId)
                        // vc235 Arc timer "End of the video": stop here,
                        // never advance the queue.
                        session.endOfVideoTimer = false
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
                    PlaybackResumeStore.save(context, fileId, player.currentPosition, player.duration)
                }
            }

            override fun onPlaybackParametersChanged(
                playbackParameters: androidx.media3.common.PlaybackParameters
            ) {
                // vc235 item 5: the displayed speed must always be the
                // playing speed. An external change (anything but the
                // hold-to-boost, which never writes the session) syncs
                // the session to reality and is logged.
                if (!speedBoostActive &&
                    !speedsAgree(playbackParameters.speed, session.speed)
                ) {
                    SafeLog.w(
                        "PlayerSpeed",
                        "external speed change player=${System.identityHashCode(player)} " +
                            "session=${speedLabel(session.speed)} " +
                            "actual=${speedLabel(playbackParameters.speed)}; syncing session"
                    )
                    session.speed = clampSpeed(playbackParameters.speed)
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // vc280 / Note 53: a video track no renderer supports
                // must say so honestly instead of playing audio over
                // black. One extension-renderer rebuild first (the
                // same recovery decoder errors get); only then the
                // codec error surface. Audio content is untouched.
                if (PlaybackFailurePolicy.videoTrackUndecodable(
                        audioOnly = audioOnly,
                        hasVideoTrack = tracks.containsType(C.TRACK_TYPE_VIDEO),
                        videoTrackSupported = tracks.isTypeSupported(
                            C.TRACK_TYPE_VIDEO, true
                        )
                    ) && !decoderFailed
                ) {
                    if (decoderRecoveryAction(extensionRecovered) ==
                        DecoderRecoveryAction.REBUILD_PREFER_EXTENSION &&
                        !preferExtensionRenderer
                    ) {
                        SafeLog.w(
                            PlayerPlaybackLog.TAG,
                            "unsupported video track: rebuilding once " +
                                "preferring the NextLib FFmpeg extension"
                        )
                        extensionRecovered = true
                        preferExtensionRenderer = true
                        PlaybackResumeStore.save(
                            context, fileId, player.currentPosition, player.duration
                        )
                        player.release()
                        holder.value = null
                        rebuildTick++
                    } else {
                        SafeLog.e(
                            PlayerPlaybackLog.TAG,
                            "unsupported video track: no decoder on this " +
                                "device can play this video"
                        )
                        if (main10Detected) main10Failed = true
                        player.pause()
                        decoderFailed = true
                        buffering = false
                    }
                }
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
                firstFrameRendered = true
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
                    // vc280: the container itself is unsupported —
                    // retrying the same decoders cannot help, this is
                    // the honest codec surface straight away.
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                        if (main10Detected) main10Failed = true
                        decoderFailed = true
                        buffering = false
                    }

                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> {
                        val decoder = error.failedDecoderName()
                        if (decoder != null && failedDecoders.add(decoder) &&
                            !preferExtensionRenderer
                        ) {
                            Log.w("TeleDriveMediaPlayer", "Retrying with decoder fallback; excluded $decoder")
                            player.prepare()
                        } else if (!audioOnly &&
                            decoderRecoveryAction(extensionRecovered) ==
                            DecoderRecoveryAction.REBUILD_PREFER_EXTENSION
                        ) {
                            // vc235 item 3: NextLib does not recover by
                            // itself — rebuild once preferring the FFmpeg
                            // extension, position preserved.
                            SafeLog.w(
                                PlayerPlaybackLog.TAG,
                                "decoder error recovery: rebuilding once preferring " +
                                    "the NextLib FFmpeg extension, position preserved"
                            )
                            extensionRecovered = true
                            preferExtensionRenderer = true
                            PlaybackResumeStore.save(
                                context, fileId, player.currentPosition, player.duration
                            )
                            player.release()
                            holder.value = null
                            rebuildTick++
                        } else {
                            if (main10Detected) main10Failed = true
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
        val decision = decideHevcRoute(
            isMain10 = true, candidates = hevcInventory,
            softwareExtensionAvailable = nextLibExtensionAvailable()
        )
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
            HevcPlaybackRoute.SOFTWARE_EXTENSION_MAIN10 -> {
                // vc235 item 3: streamed Main 10, no verified platform
                // decoder — rebuild once with the FFmpeg extension
                // preferred, position preserved, instead of pre-empting
                // to the honest error or trusting an 8-bit decoder.
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    "route enforcement: streamed Main 10 decoder=$decoderName has no " +
                        "verified Main-10 platform decoder; rebuilding preferring " +
                        "the NextLib FFmpeg extension"
                )
                hevcRoute = decision
                preferExtensionRenderer = true
                PlaybackResumeStore.save(
                    context, fileId, activePlayer.currentPosition, activePlayer.duration
                )
                activePlayer.release()
                holder.value = null
                rebuildTick++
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

    // vc189 Note 3 + vc235 item 3: first-frame watchdog — armed for any
    // video track while playback is wanted and no first frame has
    // rendered. Main 10 keeps its original arming; other formats arm only
    // once the player is READY, so a slow stream buffering for 8s is never
    // mistaken for a dead decoder. One trip rebuilds once preferring the
    // NextLib FFmpeg extension (position preserved); a second trip lands
    // on the codec-unsupported surface (never a silent black screen).
    LaunchedEffect(player, main10Detected, playing, resumeReady) {
        val activePlayer = player ?: return@LaunchedEffect
        if (audioOnly) return@LaunchedEffect
        if (!main10Detected && !resumeReady) return@LaunchedEffect
        if (firstFrameWatchdog.firstFrameRendered) return@LaunchedEffect
        if (!activePlayer.playWhenReady) return@LaunchedEffect
        delay(FIRST_FRAME_WATCHDOG_MS)
        if (firstFrameWatchdog.firstFrameRendered) return@LaunchedEffect
        if (!activePlayer.playWhenReady) return@LaunchedEffect // user paused: disarmed
        if (!main10Detected &&
            activePlayer.playbackState != Player.STATE_READY
        ) return@LaunchedEffect // still buffering: not a decoder verdict
        when (firstFrameWatchdog.onTimeout()) {
            WatchdogAction.REBUILD_SOFTWARE -> {
                currentVideoDecoder?.let { failedDecoders.add(it) }
                SafeLog.w(
                    PlayerPlaybackLog.TAG,
                    "watchdog: no first frame from decoder=${currentVideoDecoder ?: "unknown"} " +
                        "main10=$main10Detected; rebuilding once preferring the " +
                        "NextLib FFmpeg extension, position preserved"
                )
                // Save the position BEFORE release: the creation effect seeks
                // to the stored resume position, so the rebuilt player resumes here.
                PlaybackResumeStore.save(context, fileId, activePlayer.currentPosition, activePlayer.duration)
                activePlayer.release()
                holder.value = null
                useSoftwareSelector = true
                forceSoftwareMain10 = true
                preferExtensionRenderer = true
                extensionRecovered = true
                rebuildTick++
            }
            WatchdogAction.SHOW_CODEC_ERROR -> {
                SafeLog.e(
                    PlayerPlaybackLog.TAG,
                    "watchdog: still no first frame after the extension rebuild; " +
                        "decoder=${currentVideoDecoder ?: "unknown"} — codec-unsupported surface"
                )
                if (main10Detected) main10Failed = true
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
    // vc205 (report 84 note 8): the offers are LaunchedEffects, NOT
    // DisposableEffects. In vc203 every key change (a play/pause flip,
    // a ratio re-report) ran onDispose FIRST, which cleared the offer
    // and published a PictureInPictureParams with NO aspect ratio —
    // then the effect re-ran and published again with the ratio. A
    // ratio-less publish is a bounds-reset input for the PiP window:
    // it snapped toward the default size on every interaction. A
    // LaunchedEffect key change only re-offers — one publish, ratio
    // unchanged. Clearing happens once, on real disposal, in the
    // stable-key DisposableEffect below.
    LaunchedEffect(pipController, pipOwner, videoRatio, activePage, audioOnly, pipAllowed) {
        // vc202 W7: with the PiP toggle OFF no video is offered, so
        // leaving the player cannot enter PiP (PipController's own
        // userEnabled gate, fed by MainActivity, is the second lock).
        pipController.offerVideo(
            pipOwner,
            videoRatio.takeIf { activePage && !audioOnly && pipAllowed }
        )
    }
    DisposableEffect(pipController, pipOwner) {
        onDispose {
            pipController.offerVideo(pipOwner, null)
            pipController.clearPlayback(pipOwner)
        }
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
    val hasPreviousTarget by rememberUpdatedState(hasPreviousFile)
    // vc238 item 12: the one Previous seam for stock + Arc video and
    // PiP — past 3 s / ended / nowhere to go restarts this file
    // (play state kept, resume store cleared), at/under 3 s with a
    // previous file navigates through the host callback. The chrome
    // below and the PiP handler both call this, never the raw host
    // callback, so no surface can skip the restart rule.
    val handlePrevious: () -> Unit = {
        val active = holder.value
        if (active == null) {
            if (hasPreviousTarget) previousFileCallback()
        } else {
            executePrevious(
                player = exoPreviousPlayer(active),
                hasPreviousTarget = hasPreviousTarget,
                clearResume = { PlaybackResumeStore.clear(context, fileId) },
                onPreviousFile = { previousFileCallback() }
            )
        }
    }
    // The PiP handler below is captured by its LaunchedEffect; read
    // the latest seam lambda so fileId/context can never go stale.
    val currentHandlePrevious by rememberUpdatedState(handlePrevious)
    // vc203 Note 11: the PiP rewind / fast-forward step is the SAME
    // double-tap seek interval the gesture and the transport buttons
    // use (session.seekStepSeconds, synced from the persisted
    // setting above) — never a PiP-side fixed value. It is an effect
    // key so changing the setting re-offers the actions with the new
    // titles and jumps.
    val pipSeekSeconds = sanitizeDoubleTapSeekSeconds(session.seekStepSeconds)
    // vc205 (report 84 note 8): LaunchedEffect for the same reason as
    // the video offer above — the vc203 DisposableEffect cleared the
    // playback offer (and published) on EVERY play/pause flip before
    // re-offering. The ineligible branch clears instead of onDispose.
    LaunchedEffect(
        pipController, pipOwner, player, playing, hasNextFile, hasPreviousFile,
        activePage, audioOnly, pipSeekSeconds
    ) {
        if (player != null && activePage && !audioOnly) {
            pipController.offerPlayback(
                owner = pipOwner,
                playing = playing,
                hasNext = hasNextFile,
                // vc238 item 12: Previous always works (restart
                // fallback), so PiP always offers it.
                hasPrevious = true,
                seekSeconds = pipSeekSeconds
            ) { action ->
                when (action) {
                    PipPlaybackAction.PLAY_PAUSE ->
                        if (player.isPlaying) player.pause() else player.play()
                    PipPlaybackAction.NEXT -> nextFileCallback()
                    PipPlaybackAction.PREVIOUS -> currentHandlePrevious()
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
        } else {
            pipController.clearPlayback(pipOwner)
        }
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

    // vc235 Arc screenshot: PixelCopy of the PlayerView surface, saved to
    // Pictures/Screenshot. A protected (FLAG_SECURE) or genuinely black
    // frame copies as all-black; that is reported honestly instead of
    // saving a black picture and claiming success.
    val captureArcScreenshot: () -> Unit = {
        // vc238 item 7: Arc renders on a TextureView (mirror needs a
        // transformable surface), so capture reads its bitmap; the stock
        // SurfaceView keeps the PixelCopy path. A mirrored frame is
        // flipped back so the saved picture matches what he saw.
        val textureView = playerViewRef?.videoSurfaceView as? TextureView
        val textureBitmap = textureView
            ?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { runCatching { it.bitmap }.getOrNull() }
        if (textureBitmap != null) {
            val shown = if (arcMirror) flipBitmapHorizontally(textureBitmap) else textureBitmap
            when {
                isBitmapAllBlack(shown) -> Toast.makeText(
                    context,
                    "Screenshot could not be captured: the frame is black or protected",
                    Toast.LENGTH_LONG
                ).show()
                saveScreenshotToPictures(context, shown) -> Toast.makeText(
                    context,
                    "Screenshot has been saved to Pictures/Screenshot",
                    Toast.LENGTH_LONG
                ).show()
                else -> Toast.makeText(
                    context,
                    "Screenshot could not be saved to Pictures/Screenshot",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        val surfaceView = if (textureBitmap != null) {
            null
        } else {
            playerViewRef?.videoSurfaceView as? SurfaceView
        }
        if (textureBitmap == null &&
            (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0)
        ) {
            Toast.makeText(
                context,
                "Screenshot could not be captured",
                Toast.LENGTH_LONG
            ).show()
        } else if (surfaceView != null) {
            val bitmap = Bitmap.createBitmap(
                surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888
            )
            PixelCopy.request(
                surfaceView,
                bitmap,
                { result ->
                    when {
                        result != PixelCopy.SUCCESS -> Toast.makeText(
                            context,
                            "Screenshot could not be captured",
                            Toast.LENGTH_LONG
                        ).show()
                        isBitmapAllBlack(bitmap) -> Toast.makeText(
                            context,
                            "Screenshot could not be captured: the frame is black or protected",
                            Toast.LENGTH_LONG
                        ).show()
                        saveScreenshotToPictures(context, bitmap) -> Toast.makeText(
                            context,
                            "Screenshot has been saved to Pictures/Screenshot",
                            Toast.LENGTH_LONG
                        ).show()
                        else -> Toast.makeText(
                            context,
                            "Screenshot could not be saved to Pictures/Screenshot",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }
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
                seedMetadata = backgroundController.parked?.fileId ==
                    fileId,
                tokens = tokens,
                playerTheme = playerTheme,
                // vc191 Note 8: the stage centres its cover+title block in
                // the screen MINUS the controls' measured bottom band, so
                // the block and the chips row own separate vertical space.
                bottomReserve = audioControlsBand,
                // vc204: the stage also clears the TOP chrome (preview
                // TopAppBar + the controls' top action-row zone) — in
                // vc203 it reserved nothing at the top and the artwork
                // card hid behind the TopAppBar. Lyrics are no longer
                // passed to the stage at all: the main screen carries
                // none (they live in the lyrics section only).
                topReserve = AUDIO_TOP_RESERVE_DP.dp,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (!audioOnly && player != null) {
            // vc238 item 7: Arc video renders on a TextureView — the
            // default SurfaceView plane ignores the graphicsLayer mirror
            // flip, which is why Mirror looked dead. Keyed on arcVideo so
            // switching Arc/stock recreates the surface; the stock
            // SurfaceView path is byte-identical to before. Dexter
            // smoothness / PiP on TextureView is a phone-verify flag.
            key(arcVideo) {
            AndroidView(
                factory = { viewContext ->
                    (if (arcVideo) {
                        // media3 exposes surface_type only via XML.
                        android.view.LayoutInflater.from(viewContext).inflate(
                            com.drdisagree.teledrive.R.layout.player_view_texture,
                            null
                        ) as PlayerView
                    } else {
                        PlayerView(viewContext)
                    }).apply {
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
                    // vc270 crash fix: never rebind the same player
                    // on every recompose, and unbind on release so
                    // exactly ONE PlayerView owns the surface at a
                    // time (full -> mini/floating -> full return
                    // crashed with two views bound to one player).
                    if (view.player !== player) view.player = player
                    playerViewRef = view
                    view.subtitleView?.let { subtitleView ->
                        // vc235 item 9: subtitles counter the pinch zoom so
                        // they stay readable at their normal size/place
                        // instead of blowing up off-screen with the picture.
                        // vc235 Arc mirror flips the whole PlayerView; the
                        // subtitle view is its child, so counter-flip it or
                        // captions would read mirrored. Both compose.
                        val zoom = pinchZoom.scale.coerceAtLeast(1f)
                        subtitleView.scaleX = (if (arcMirror) -1f else 1f) / zoom
                        subtitleView.scaleY = 1f / zoom
                        subtitleView.translationX = -pinchZoom.offsetX / zoom
                        subtitleView.translationY =
                            (subtitleAppearance.verticalPosition - DEFAULT_SUBTITLE_VERTICAL_POSITION) * view.height -
                                pinchZoom.offsetY / zoom
                        applySubtitleAppearance(subtitleView, view.context, subtitleAppearance)
                    }
                    if (view.applyResizeMode(resizeMode)) {
                        view.requestLayout()
                    }
                },
                onRelease = { view ->
                    if (view.player === player) view.player = null
                    if (playerViewRef === view) playerViewRef = null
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
                        // vc235 item 9: pinch zoom composes with the preset
                        // factors on the same GPU transform; decoding and
                        // streaming are untouched. Arc mirror flips X on
                        // the same transform.
                        scaleX = factorX * pinchZoom.scale * if (arcMirror) -1f else 1f
                        scaleY = factorY * pinchZoom.scale
                        translationX = pinchZoom.offsetX
                        translationY = pinchZoom.offsetY
                    }
            )
            }
        }
        // vc278: poster (crossfading out) until first frame /
        // on ENDED, with plain loading words — never a pure
        // black hold while streaming works. Streaming/decoder
        // paths untouched; this is state-to-UI only.
        AnimatedVisibility(
            visible = !audioOnly && videoPosterVisible(
                sized = sized,
                firstFrameRendered = firstFrameRendered,
                ended = endedState,
                failed = decoderFailed || playbackFailed ||
                    noMain10Decoder
            ),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.matchParentSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(stageColor),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = ThumbnailModel(fileId),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                if (!endedState) {
                    Column(
                        horizontalAlignment =
                            Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .background(
                                ComposeColor.Black.copy(alpha = 0.55f)
                            )
                            .padding(
                                horizontal = 18.dp, vertical = 10.dp
                            )
                    ) {
                        androidx.compose.material3
                            .CircularProgressIndicator(
                                color = ComposeColor.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(26.dp)
                            )
                        Text(
                            text = "Loading video\u2026",
                            color = ComposeColor.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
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
                // vc280: every failure offers the same honest exits
                // — Retry, Download, and Open with when a local copy
                // exists — instead of Download-only for codec
                // failures and Retry-only for the rest. FlowRow so
                // the three pills wrap instead of clipping in
                // landscape / at large font scales.
                FlowRow(
                    modifier = Modifier.padding(top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(
                        12.dp, Alignment.CenterHorizontally
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PlaybackFailurePolicy.actions(
                        openOtherAvailable = onOpenOther != null
                    ).forEach { action ->
                        when (action) {
                            PlaybackFailureAction.RETRY -> if (player != null) {
                                Button(
                                    onClick = {
                                        playbackErrorDetails = null
                                        playbackFailed = false
                                        decoderFailed = false
                                        player.prepare()
                                        player.play()
                                    },
                                    shapes = ButtonDefaults.shapes()
                                ) {
                                    Text(stringResource(Res.string.common_retry))
                                }
                            }

                            PlaybackFailureAction.DOWNLOAD -> Button(
                                onClick = onDownload,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(stringResource(Res.string.common_download))
                            }

                            PlaybackFailureAction.OPEN_OTHER ->
                                onOpenOther?.let { openOther ->
                                    Button(
                                        onClick = openOther,
                                        shapes = ButtonDefaults.shapes()
                                    ) {
                                        Text(
                                            stringResource(
                                                Res.string.preview_open_with
                                            )
                                        )
                                    }
                                }
                        }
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
                        speedBoostActive = true
                        // vc235 item 5: boost drives ONLY the player. The
                        // session keeps the user's chosen speed, so a
                        // boost release can never overwrite a speed picked
                        // in the sheet (the old restore race).
                        activePlayer.setPlaybackSpeed(2f)
                        interactionTick++
                    }
                },
                onLongPressEnd = {
                    if (speedBoostActive) {
                        speedBoostActive = false
                        player?.setPlaybackSpeed(session.speed)
                        interactionTick++
                    }
                },
                onDoubleTap = { zone ->
                    val activePlayer = player
                    if (!locked && pinchZoom.isZoomed) {
                        // vc235 item 9: double-tap resets zoom exactly to
                        // fit instead of seeking while zoomed.
                        resetPinchZoom()
                        interactionTick++
                    } else if (!locked && activePlayer != null) {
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
                dragEnabled = !locked && !audioOnly && !pinchZoom.isZoomed,
                pinchZoomEnabled = playerPinchZoomEnabled && !locked && !audioOnly && !inPipMode,
                isZoomed = pinchZoom.isZoomed,
                onPinchZoom = { centroidX, centroidY, panX, panY, zoomChange ->
                    val (contentW, contentH) = displayedContentSize(
                        stageWidth = stageSize.width.toFloat(),
                        stageHeight = stageSize.height.toFloat(),
                        videoWidth = videoDisplaySize.width,
                        videoHeight = videoDisplaySize.height,
                        resizeMode = resizeMode
                    )
                    pinchZoom = pinchZoomTransform(
                        state = pinchZoom,
                        centroidX = centroidX,
                        centroidY = centroidY,
                        panX = panX,
                        panY = panY,
                        zoomChange = zoomChange,
                        stageWidth = stageSize.width.toFloat(),
                        stageHeight = stageSize.height.toFloat(),
                        contentWidth = contentW,
                        contentHeight = contentH
                    )
                    interactionTick++
                },
                onZoomPan = { panX, panY ->
                    val (contentW, contentH) = displayedContentSize(
                        stageWidth = stageSize.width.toFloat(),
                        stageHeight = stageSize.height.toFloat(),
                        videoWidth = videoDisplaySize.width,
                        videoHeight = videoDisplaySize.height,
                        resizeMode = resizeMode
                    )
                    pinchZoom = pinchZoomPan(
                        state = pinchZoom,
                        panX = panX,
                        panY = panY,
                        stageWidth = stageSize.width.toFloat(),
                        stageHeight = stageSize.height.toFloat(),
                        contentWidth = contentW,
                        contentHeight = contentH
                    )
                    interactionTick++
                },
                onZoomGestureEnd = {
                    // vc235 item 9 keep-open OFF: spring back on release.
                    // ON: zoom stays until pinch-back, double-tap or Back.
                    if (!playerPinchZoomKeepOpen && pinchZoom.isZoomed) {
                        val from = pinchZoom
                        zoomScope.launch {
                            val start = System.currentTimeMillis()
                            while (true) {
                                val fraction = ((System.currentTimeMillis() - start) / 220f)
                                    .coerceIn(0f, 1f)
                                pinchZoom = PinchZoomState(
                                    scale = from.scale + (1f - from.scale) * fraction,
                                    offsetX = from.offsetX * (1f - fraction),
                                    offsetY = from.offsetY * (1f - fraction)
                                )
                                if (fraction >= 1f) break
                                delay(16L)
                            }
                            resetPinchZoom()
                        }
                    }
                },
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
                color = tokens.discSurface,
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
                    color = tokens.discSurface,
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
        if (player != null && arcVideo) {
            ArcVideoControls(
                player = player,
                session = session,
                onPreviousFile = handlePrevious,
                onNextFile = onNextFile,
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
                resizeMode = resizeMode,
                onCycleResizeMode = {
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
                backgroundPlayback = allowBackgroundPlayback,
                onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                pictureInPicture = allowPictureInPicture,
                onPictureInPictureChange = onPictureInPictureChange,
                floatingWindow = floatingWindow,
                onFloatingWindowChange = onFloatingWindowChange,
                onBack = onBack,
                title = title,
                folderName = folderName,
                isFavourite = isFavourite,
                onToggleFavourite = onToggleFavourite,
                onShare = onShare,
                onShowInfo = onShowInfo,
                onRename = onRename,
                onDelete = onDelete,
                onScreenshotRequest = captureArcScreenshot
            )
        }
        if (player != null && !arcVideo) {
            PlayerControls(
                player = player,
                session = session,
                onPreviousFile = handlePrevious,
                onNextFile = onNextFile,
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
                backingStrength = playerBackingStrength,
                customColors = playerCustomColors,
                topRowButtons = playerTopRowButtons,
                onSeekStepSecondsChange = onDoubleTapSeekSecondsChange,
                lyricsState = lyricsState,
                backgroundPlayback = allowBackgroundPlayback,
                onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                pictureInPicture = allowPictureInPicture,
                onPictureInPictureChange = onPictureInPictureChange,
                floatingWindow = floatingWindow,
                onFloatingWindowChange = onFloatingWindowChange,
                lyricsVisible = lyricsVisible,
                onLyricsVisibleChange = onLyricsVisibleChange,
                lyricsSyncOffsetMs = lyricsSyncOffsetMs,
                lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
                lyricsTextScale = lyricsTextScale,
                onLyricsTextScaleChange = onLyricsTextScaleChange,
                lyricsFontWeight = lyricsFontWeight,
                lyricsFontFamily = lyricsFontFamily,
                queueAutoplay = queueAutoplay,
                onQueueAutoplayChange = onQueueAutoplayChange,
                onLyricsSyncOffsetChange = onLyricsSyncOffsetChange,
                lyricsSourceOptions = lyricsSourceOptions,
                onLyricsSourcePick = onLyricsSourcePick,
                lyricsPickerState = lyricsPickerState,
                lyricsPickerActions = lyricsPickerActions,
                lyricsRomanizationLanguages = lyricsRomanizationLanguages,
                onAudioControlsBandChanged = { audioControlsBand = it }
            )
        }
        // vc240: buffering told even with chrome hidden. With chrome
        // up, the transport's waiting spinner already says it; this
        // pill covers the chrome-hidden case (and PiP stays clean).
        // It consumes no taps, so tap-to-show-chrome still works.
        if (stockBufferingVisible(buffering, controlsVisible) &&
            !controlsVisible && !inPipMode && !playbackFailed && !decoderFailed
        ) {
            BufferingPill(modifier = Modifier.align(Alignment.Center))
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
                        containerColor = tokens.discSurface,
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
internal fun AudioStage(
    player: Player,
    fallbackTitle: String,
    /** vc278 Note 19: seed tags only for this file's own parked
     * playback; a fresh page must not show the previous track's. */
    seedMetadata: Boolean = false,
    tokens: PlayerTokens,
    playerTheme: PlayerTheme,
    modifier: Modifier = Modifier,
    /** vc191 Note 8: bottom band owned by the controls stack; the
     * cover+title block centres in the space above it, never inside it.
     * vc203: the reserve is the FIXED AUDIO_CONTROLS_BAND_DP constant. */
    bottomReserve: Dp = 0.dp,
    /** vc204: top reserve owned by the chrome stack above the stage
     * (preview TopAppBar + the controls' top action-row zone), the
     * FIXED AUDIO_TOP_RESERVE_DP constant; the runtime status-bar
     * inset is added on top of it in the column below. In vc203 the
     * stage reserved NOTHING at the top, so the artwork region
     * started at y=0 and the artwork card hid behind the TopAppBar. */
    topReserve: Dp = 0.dp
) {
    var metadata by remember(player, fallbackTitle) {
        mutableStateOf(
            if (seedMetadata) {
                player.mediaMetadata
            } else {
                MediaMetadata.EMPTY
            }
        )
    }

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

    BoxWithConstraints(modifier = modifier.background(stageBrush)) {
        // vc204: ONE layout tree, plain and simple — the artwork
        // region at its FIXED top position, then a plain spacer down
        // to the fixed controls band. The column starts below the
        // top chrome (runtime status-bar inset + [topReserve]) and
        // ends exactly where the band begins (bottomReserve ==
        // AUDIO_CONTROLS_BAND_DP), so the artwork card can never
        // hide behind the TopAppBar or reach a control. NO lyrics on
        // this screen (Pranto's amendment): lyrics live only in the
        // lyrics section, which renders them on its own. The artwork
        // block is anchored to the TOP of its region — never centred —
        // so its card sits at one fixed position whatever the track:
        // title line count, artist/album presence, sheet state and
        // track changes cannot move it.
        // vc257: the band grew by the VOLUME region (256dp), which
        // makes landscape (~360dp tall) claim more than the height:
        // top reserve + band alone fill it. The artwork region is
        // now the flexible claim (audioArtworkRegionDp): full 320dp
        // region / 176dp card whenever the height allows (every
        // portrait phone, byte-identical), shrinking — card first,
        // then compact text, then nothing — only where the fixed
        // sizes cannot fit, so the artwork never paints over the
        // controls and every control stays reachable. Landscape
        // also clears only the landscape top reserve (the compact
        // tray's zone), not the portrait 128dp.
        val landscape = maxWidth > maxHeight
        val effectiveTopReserve = if (landscape) {
            minOf(topReserve, AUDIO_TOP_RESERVE_LANDSCAPE_DP.dp)
        } else {
            topReserve
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = effectiveTopReserve, bottom = bottomReserve)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter
            ) {
                val regionDp = audioArtworkRegionDp(maxHeight.value.toInt())
                if (regionDp >= AUDIO_ARTWORK_MIN_REGION_DP) {
                    AudioArtworkBlock(
                        metadata = metadata,
                        artwork = artwork,
                        fallbackTitle = fallbackTitle,
                        cardSize = audioArtworkCardDp(regionDp).dp,
                        compact = audioArtworkCompact(regionDp)
                    )
                }
            }
        }
    }
}

/** vc204: test tag of the stage's artwork card (Gate 1 art-bounds proof). */
internal const val AUDIO_ARTWORK_TAG = "audio-artwork"

/** vc204: test tag of the whole artwork block (card + title/artist/album). */
internal const val AUDIO_ARTWORK_BLOCK_TAG = "audio-artwork-block"

/** The audio stage's cover artwork card. */
@Composable
private fun AudioArtworkImage(
    artwork: androidx.compose.ui.graphics.ImageBitmap?,
    size: Dp
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        modifier = Modifier.size(size).testTag(AUDIO_ARTWORK_TAG)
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
}

/**
 * The audio stage's cover + title/artist/album block (Item 9 extraction).
 *
 * vc203 (report 82 note 12f): ONE form only — the centred artwork with
 * centred title/artist/album below it, at the one calculated size
 * ([AUDIO_ARTWORK_DP]) that fits the whole fixed layout. The vc202
 * compact header form is deleted ("No compact bullshit").
 * vc204: the block is anchored to the TOP of its fixed region (the
 * card is its first element), so the card's position is fixed even
 * though the block's height varies with the track's tags.
 */
@Composable
private fun AudioArtworkBlock(
    metadata: MediaMetadata,
    artwork: androidx.compose.ui.graphics.ImageBitmap?,
    fallbackTitle: String,
    modifier: Modifier = Modifier,
    /** vc257: card edge from audioArtworkCardDp — full ARTWORK_SIZE
     * whenever the height allows, smaller only in landscape/short
     * panes where the fixed region cannot fit. */
    cardSize: Dp = ARTWORK_SIZE,
    /** vc257: compact text (one title line, no artist/album) when
     * the shrunken region cannot hold the full block. */
    compact: Boolean = false
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp).testTag(AUDIO_ARTWORK_BLOCK_TAG),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (cardSize > 0.dp) {
            AudioArtworkImage(artwork = artwork, size = cardSize)
        }
        Text(
            text = resolveTrackDisplay(
                metadata.title?.toString(),
                metadata.artist?.toString(),
                fallbackTitle
            ).first,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (compact) 8.dp else 24.dp)
        )
        if (!compact) resolveTrackDisplay(
            metadata.title?.toString(),
            metadata.artist?.toString(),
            fallbackTitle
        ).second.takeIf { it.isNotBlank() }?.let { artist ->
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
        if (!compact) metadata.albumTitle?.toString()?.let { album ->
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

private val AUDIO_ICON_SIZE = 96.dp

/** vc203: the artwork edge — the one calculated size from AudioPlayerLayout.kt. */
private val ARTWORK_SIZE = AUDIO_ARTWORK_DP.dp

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

/** vc238 item 7: horizontal flip so a mirrored screenshot matches the screen. */
internal fun flipBitmapHorizontally(source: Bitmap): Bitmap {
    val matrix = android.graphics.Matrix().apply { postScale(-1f, 1f) }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

/**
 * vc235 Arc screenshot: sampled all-black check. PixelCopy of a
 * FLAG_SECURE surface yields black, as does a genuinely black frame;
 * either way saving it would be a lie, so the caller reports failure.
 */
private fun isBitmapAllBlack(bitmap: Bitmap): Boolean {
    val stepX = (bitmap.width / 32).coerceAtLeast(1)
    val stepY = (bitmap.height / 32).coerceAtLeast(1)
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            if (Color.red(pixel) > 4 || Color.green(pixel) > 4 || Color.blue(pixel) > 4) {
                return false
            }
            x += stepX
        }
        y += stepY
    }
    return true
}

/** vc235 Arc screenshot: PNG into Pictures/Screenshot via MediaStore. */
private fun saveScreenshotToPictures(
    context: android.content.Context,
    bitmap: Bitmap
): Boolean {
    val name = "Screenshot_" +
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/Screenshot"
            )
        } else {
            @Suppress("DEPRECATION")
            put(
                MediaStore.Images.Media.DATA,
                File(
                    Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_PICTURES
                    ),
                    "Screenshot/$name"
                ).absolutePath
            )
        }
    }
    val uri = context.contentResolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
    ) ?: return false
    return try {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: false
    } catch (_: Exception) {
        runCatching { context.contentResolver.delete(uri, null, null) }
        false
    }
}
