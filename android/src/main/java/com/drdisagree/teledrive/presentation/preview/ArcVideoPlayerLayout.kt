package com.drdisagree.teledrive.presentation.preview

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.ScreenLockLandscape
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * vc235 Arc video player chrome — the Arc-layout counterpart of
 * [PlayerControls] for video only, drawn from the Arc blueprint
 * (ARC_PLAYER_BLUEPRINT.md §3): top bar (back / queue / filename /
 * rotate, mute + screenshot rail), right-aligned control row above the
 * seek bar, elapsed / −remaining times under the bar, and the
 * joined pill transport [Lock | Prev Play/Pause Next | Aspect]
 * (landscape centre gains −5s/+5s).
 *
 * vc239 exact-match (diagnosis vc238-arc-video-opacity-diagnosis.md,
 * precedence: his 2026-12-16 "exactly like Arc including portrait"
 * order beats the vc236/237 light-form chrome rule): Arc video
 * chrome has NO light form. The picture chrome — whisper gradient
 * caps only (no scrim plateau, no white scrim ever), white outline
 * icons + shadow, grey filename/times, translucent dark pill — is
 * fixed Arc-dark in Dark, Light and glass alike ([ArcVideoExact]).
 * Sheets, the More/AB panels and the resize hint keep their
 * Dark/Light/glass forms exactly ([arcVideoChrome] panel tokens);
 * the 0.79/0.83 scrim floors and rail discs are retired for video
 * chrome and kept only as panel/sheet pairing. Cast stays absent
 * (excluded feature, no dead cell).
 *
 * The state wiring (player listener, position polling, pending-seek
 * reconciliation, sleep-timer fire + countdown, tracks, volume) mirrors
 * [PlayerControls]' pattern in this file so the stock chrome stays
 * untouched. Sheet-open is reported through [onSheetOpenChanged] exactly
 * like stock, so MediaPlayer's auto-hide suspends while any Arc sheet or
 * the more-controls panel is open.
 *
 * Excluded Arc controls get no button at all: Cast, Decoder, Feedback,
 * subtitle import/download/sync, audio sync.
 */
@Composable
fun ArcVideoControls(
    player: Player,
    session: PlayerSession,
    onPreviousFile: () -> Unit = {},
    onNextFile: () -> Unit = {},
    // vc238 item 12: no hasPreviousFile — Previous always works
    // (restart fallback), so there is no disabled state to feed.
    hasNextFile: Boolean = false,
    queueItems: List<String> = emptyList(),
    currentQueueIndex: Int = 0,
    onSelectQueueItem: (Int) -> Unit = {},
    visible: Boolean,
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
    backgroundPlayback: Boolean = false,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    pictureInPicture: Boolean = true,
    onPictureInPictureChange: (Boolean) -> Unit = {},
    // vc238: floating window on Back (same persisted switch as
    // Settings > Playback). ON + Background Play + Back from video
    // floats a resizable window; OFF leaves the audio mini bar.
    floatingWindow: Boolean = true,
    onFloatingWindowChange: (Boolean) -> Unit = {},
    // Host callbacks (Arc owns the header, so file actions live here).
    // Null = the route has no such action and the cell is hidden.
    onBack: () -> Unit = {},
    title: String = "",
    /** vc270: folder/album name for the header file count. */
    folderName: String = "",
    isFavourite: Boolean? = null,
    onToggleFavourite: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    /** MediaPlayer owns the PlayerView, so it performs the PixelCopy. */
    onScreenshotRequest: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Panel/sheet tokens keep the Dark/Light/glass forms; the
    // picture chrome itself is fixed Arc-dark (ArcVideoExact).
    val chrome = arcVideoChrome(playerTokens(playerTheme, pillEnabled), iconColor)
    val tokens = chrome.tokens
    val panelGlyph = chrome.glyph
    val panelAccent = chrome.accent
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var ended by remember(player) { mutableStateOf(player.playbackState == Player.STATE_ENDED) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var playWhenReady by remember(player) { mutableStateOf(player.playWhenReady) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var scrubTarget by remember(player) { mutableStateOf<Float?>(null) }
    var pendingSeek by remember(player) { mutableStateOf<Long?>(null) }
    var speed by session::speed
    var shuffle by session::shuffle
    var repeatAll by session::repeatAll
    var sleepTimerDeadlineMillis by session::sleepTimerDeadlineMillis
    var mirror by session::mirror
    var abRepeatA by session::abRepeatA
    var abRepeatB by session::abRepeatB
    var endOfVideoTimer by session::endOfVideoTimer
    var subtitleAppearance by session::subtitleAppearance
    var volume by remember(player) { mutableFloatStateOf(player.volume) }
    var muted by remember(player) { mutableStateOf(player.volume == 0f) }
    var repeatOne by remember(player) {
        mutableStateOf(player.repeatMode == Player.REPEAT_MODE_ONE)
    }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var subtitlesOn by remember(player) {
        mutableStateOf(
            player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
        )
    }
    var audioDisabled by remember(player) {
        mutableStateOf(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
    }
    var showQueue by remember { mutableStateOf(false) }
    var showSubtitles by remember { mutableStateOf(false) }
    var showAudioTracks by remember { mutableStateOf(false) }
    var showSubtitleSettings by remember { mutableStateOf(false) }
    var showSpeeds by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showAbRepeat by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var showResizeHint by remember { mutableStateOf(false) }
    val speedCommitter = remember(player, session) {
        SpeedCommitter(
            writeSession = { session.speed = it },
            writePlayer = {
                player.setPlaybackSpeed(it)
                player.playbackParameters.speed
            }
        )
    }

    // vc238 item 10: Back closes the More/AB panel first, never the player.
    androidx.activity.compose.BackHandler(enabled = showMore) { showMore = false }
    androidx.activity.compose.BackHandler(enabled = showAbRepeat) { showAbRepeat = false }

    // vc238 item 10: re-attach the equalizer when the audio session
    // changes under an enabled EQ (player rebuild), instead of leaving
    // effects on the dead session until the sheet is reopened.
    LaunchedEffect(player) {
        val sessionId = (player as? ExoPlayer)?.audioSessionId ?: 0
        if (ArcEqualizer.enabled && sessionId != 0) ArcEqualizer.attach(sessionId)
    }

    val anySheetOpen = showQueue || showSubtitles || showAudioTracks ||
        showSubtitleSettings || showSpeeds || showTimer || showEqualizer ||
        showMore || showAbRepeat || showAddToPlaylist
    // vc238: Back from an open settings/More sheet closes the sheet
    // only and returns to the full player — it must never leave the
    // player (which would park it into the floating window / mini
    // bar). The More panel is a custom overlay with no back handling
    // of its own, so without this the host's BackHandler popped the
    // whole player. Modal sheets composed after this handler keep
    // their own dismiss-on-back (later registration wins); this
    // handler covers the panel and any sheet that does not.
    BackHandler(enabled = anySheetOpen) {
        when {
            showMore -> showMore = false
            showAbRepeat -> showAbRepeat = false
            showAddToPlaylist -> showAddToPlaylist = false
            showEqualizer -> showEqualizer = false
            showTimer -> showTimer = false
            showSpeeds -> showSpeeds = false
            showAudioTracks -> showAudioTracks = false
            showSubtitleSettings -> showSubtitleSettings = false
            showSubtitles -> showSubtitles = false
            showQueue -> showQueue = false
        }
        onInteraction()
    }
    LaunchedEffect(anySheetOpen) { onSheetOpenChanged(anySheetOpen) }
    DisposableEffect(Unit) {
        onDispose { onSheetOpenChanged(false) }
    }

    val activity = LocalActivity.current
    var rotation by remember(activity) {
        mutableStateOf(PlayerRotation.of(activity?.requestedOrientation))
    }
    LaunchedEffect(visible) {
        if (visible) rotation = PlayerRotation.of(activity?.requestedOrientation)
    }

    val waitingForData = playbackState == Player.STATE_BUFFERING ||
        (playWhenReady && !playing && !ended && playbackState != Player.STATE_IDLE)
    val textTracks = tracks.playerTracks(C.TRACK_TYPE_TEXT, "Track")
    val audioTracks = tracks.playerTracks(C.TRACK_TYPE_AUDIO, "Track")
    // Headphones reads active when a non-default (not first) audio track
    // is the selected one, per the blueprint's blue-headphones state.
    val nonDefaultAudioTrack = audioTracks.indexOfFirst { it.selected } > 0

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                ended = state == Player.STATE_ENDED
                duration = player.duration.coerceAtLeast(0)
                if (state == Player.STATE_ENDED && session.endOfVideoTimer) {
                    // MediaPlayer's listener (registered first) has already
                    // skipped the queue advance and cleared the flag; pause
                    // here too so the end state is settled either way.
                    player.pause()
                    session.endOfVideoTimer = false
                }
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

            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                audioDisabled = C.TRACK_TYPE_AUDIO in parameters.disabledTrackTypes
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                repeatOne = repeatMode == Player.REPEAT_MODE_ONE
            }

            override fun onVolumeChanged(volumeNow: Float) {
                volume = volumeNow.coerceIn(0f, 1f)
                muted = volumeNow <= 0.001f
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, visible, playing) {
        while (visible) {
            val current = player.currentPosition.coerceAtLeast(0)
            val target = pendingSeek
            if (target == null || abs(current - target) <= ARC_SEEK_TOLERANCE_MS) {
                pendingSeek = null
                position = current
            }
            duration = player.duration.coerceAtLeast(0)
            delay(ARC_PROGRESS_INTERVAL_MS.milliseconds)
        }
    }

    // AB repeat watcher: independent of chrome visibility, because the
    // chrome auto-hides while watching and the loop must still fire.
    // vc241: while parked the controller guard enforces the same
    // abRepeatSeekTarget rule; this watcher owns the full player.
    LaunchedEffect(player, abRepeatA, abRepeatB) {
        val a = abRepeatA
        val b = abRepeatB
        if (abRepeatActive(a, b)) {
            while (true) {
                val target = abRepeatSeekTarget(a, b, player.currentPosition)
                if (target != null) {
                    pendingSeek = target
                    position = target
                    player.seekTo(target)
                }
                delay(ARC_PROGRESS_INTERVAL_MS.milliseconds)
            }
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
    val sleepTimerRemainingText = rememberSleepRemainingText(sleepTimerDeadlineMillis)

    LaunchedEffect(showResizeHint) {
        if (showResizeHint) {
            delay(1_100L)
            showResizeHint = false
        }
    }

    fun seekBy(deltaMs: Long) {
        // vc278: unknown duration must not clamp a seek to 0.
        val limit = player.duration.coerceAtLeast(0)
        val target = if (limit > 0L) {
            (player.currentPosition + deltaMs).coerceIn(0L, limit)
        } else {
            (player.currentPosition + deltaMs).coerceAtLeast(0L)
        }
        pendingSeek = target
        position = target
        player.seekTo(target)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().testTag("arc-video-root")
        ) {
            // vc239: NO scrim bands (Arc has none; the vc238
            // 0.79/0.83 plateaus were the fog in Pranto's landscape
            // screenshots). Only the diagnosis whisper gradients:
            // black 0.32 -> 0 over 72dp top, 0.38 -> 0 over 132dp
            // bottom, both orientations, all forms — bright-frame
            // insurance behind the white outline glyphs, invisible
            // on normal frames, capped by ArcVideoExactMatchTest.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(ArcVideoExact.whisperTopHeightDp.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = ArcVideoExact.whisperTopAlpha),
                                Color.Black.copy(alpha = 0f)
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(ArcVideoExact.whisperBottomHeightDp.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0f),
                                Color.Black.copy(alpha = ArcVideoExact.whisperBottomAlpha)
                            )
                        )
                    )
            )

            // Top bar (Arc): grey filename centred on its own line
            // at the very top, back / queue below-left; landscape
            // adds screenshot, mute, rotate below-right (portrait
            // rotate lives on the right rail). The title ellipsises
            // inside wide side padding, so a long filename can never
            // run under or through the right-side icons. Landscape
            // row padding carries the navigation-bar start AND end
            // insets: whichever side the gesture strip sits on
            // (both rotation directions), back and rotate stay
            // fully clear of it and reachable — vc238 rotate sat
            // under the strip, clipped in Pranto's screenshot.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 2.dp)
            ) {
                Text(
                    text = title,
                    fontSize = ArcVideoExact.filenameSp.sp,
                    color = ArcVideoExact.filename,
                    style = arcVideoTextShadowStyle(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 88.dp)
                        .testTag("arc-video-title")
                )
                // vc270: "1/168 Tina Kitsune" under the filename,
                // live from the queue position/total + folder.
                fileCountLabel(currentQueueIndex, queueItems.size, folderName)
                    ?.let { countLabel ->
                        Text(
                            text = countLabel,
                            fontSize = ArcVideoExact.filenameSp.sp,
                            color = ArcVideoExact.filename,
                            style = arcVideoTextShadowStyle(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 88.dp)
                                .testTag("file-count-label")
                        )
                    }
                val navInsets = WindowInsets.navigationBars.asPaddingValues()
                val layoutDirection = LocalLayoutDirection.current
                val (rowStartDp, rowEndDp) = ArcVideoExact.topRowInsetsDp(
                    landscape = isLandscape,
                    navStartDp = navInsets.calculateStartPadding(layoutDirection).value,
                    navEndDp = navInsets.calculateEndPadding(layoutDirection).value
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = rowStartDp.dp, end = rowEndDp.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArcIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        description = "Back",
                        tint = ArcVideoExact.glyph,
                        onClick = { onInteraction(); onBack() }
                    )
                    if (queueItems.isNotEmpty()) {
                        ArcIconButton(
                            icon = Icons.AutoMirrored.Outlined.QueueMusic,
                            description = "Playing queue",
                            tint = ArcVideoExact.glyph,
                            testTag = "arc-video-queue-btn",
                            onClick = { onInteraction(); showQueue = true }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (isLandscape) {
                        ArcIconButton(
                            icon = Icons.Outlined.PhotoCamera,
                            description = "Screenshot",
                            tint = ArcVideoExact.glyph,
                            onClick = { onInteraction(); onScreenshotRequest() }
                        )
                        ArcIconButton(
                            icon = if (muted) {
                                Icons.AutoMirrored.Outlined.VolumeOff
                            } else {
                                Icons.AutoMirrored.Outlined.VolumeUp
                            },
                            description = if (muted) "Unmute" else "Mute",
                            tint = if (muted) ArcVideoExact.accent else ArcVideoExact.glyph,
                            onClick = {
                                onInteraction()
                                muted = !muted
                                player.volume = if (muted) 0f else 1f
                            }
                        )
                        ArcIconButton(
                            icon = rotation.outlineIcon(),
                            description = rotation.description,
                            tint = if (rotation != PlayerRotation.AUTO) {
                                ArcVideoExact.accent
                            } else {
                                ArcVideoExact.glyph
                            },
                            testTag = "arc-video-rotate",
                            onClick = {
                                onInteraction()
                                rotation = rotation.next()
                                activity?.requestedOrientation = rotation.orientation
                            }
                        )
                    }
                }
            }

            // Portrait right rail (Arc): rotate, mute, screenshot —
            // bare white outline icons on the picture/letterbox, no
            // discs (vc238 discs retired; shadow + whisper carry a
            // bright frame). Cast excluded, no dead cell.
            if (!isLandscape) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = ArcVideoExact.railTopDp.dp, end = 12.dp)
                ) {
                    ArcIconButton(
                        icon = rotation.outlineIcon(),
                        description = rotation.description,
                        tint = if (rotation != PlayerRotation.AUTO) {
                            ArcVideoExact.accent
                        } else {
                            ArcVideoExact.glyph
                        },
                        testTag = "arc-video-rail-rotate",
                        sizeDp = ArcVideoExact.railPitchDp,
                        onClick = {
                            onInteraction()
                            rotation = rotation.next()
                            activity?.requestedOrientation = rotation.orientation
                        }
                    )
                    ArcIconButton(
                        icon = if (muted) {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        },
                        description = if (muted) "Unmute" else "Mute",
                        tint = if (muted) ArcVideoExact.accent else ArcVideoExact.glyph,
                        testTag = "arc-video-rail-volume",
                        sizeDp = ArcVideoExact.railPitchDp,
                        onClick = {
                            onInteraction()
                            muted = !muted
                            player.volume = if (muted) 0f else 1f
                        }
                    )
                    ArcIconButton(
                        icon = Icons.Outlined.PhotoCamera,
                        description = "Screenshot",
                        tint = ArcVideoExact.glyph,
                        testTag = "arc-video-rail-camera",
                        sizeDp = ArcVideoExact.railPitchDp,
                        onClick = { onInteraction(); onScreenshotRequest() }
                    )
                }
            }

            if (showResizeHint) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(50))
                        .background(chrome.panel)
                        .border(1.dp, tokens.border, RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = resizeMode.description,
                        fontSize = 14.sp,
                        color = panelGlyph
                    )
                }
            }

            // Bottom block: control row, seek, times, pill transport.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    // 48dp cells + 4dp gap = Arc 52dp pitch.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ArcControlButton(
                            icon = Icons.Outlined.MusicNote,
                            description = "Background Play",
                            tint = if (backgroundPlayback) ArcVideoExact.accent else ArcVideoExact.glyph,
                            onClick = {
                                onInteraction()
                                onBackgroundPlaybackChange(!backgroundPlayback)
                            }
                        )
                        ArcControlButton(
                            icon = Icons.Outlined.ClosedCaption,
                            description = "Subtitle",
                            tint = if (subtitlesOn) ArcVideoExact.accent else ArcVideoExact.glyph,
                            testTag = "arc-video-cc",
                            onClick = { onInteraction(); showSubtitles = true }
                        )
                        if (audioTracks.isNotEmpty()) {
                            ArcControlButton(
                                icon = Icons.Outlined.Headphones,
                                description = "Audio track",
                                tint = if (nonDefaultAudioTrack) ArcVideoExact.accent else ArcVideoExact.glyph,
                                testTag = "arc-video-audio-track",
                                onClick = { onInteraction(); showAudioTracks = true }
                            )
                        }
                        if (onEnterPip != null && pictureInPicture) {
                            ArcControlButton(
                                icon = Icons.Outlined.PictureInPictureAlt,
                                description = "Picture in picture",
                                tint = ArcVideoExact.glyph,
                                onClick = { onInteraction(); onEnterPip() }
                            )
                        }
                        ArcControlButton(
                            icon = Icons.Outlined.Speed,
                            description = "Speed",
                            tint = if (speed != 1f) ArcVideoExact.accent else ArcVideoExact.glyph,
                            label = if (speed != 1f) speedLabel(speed) else null,
                            testTag = "arc-video-speed",
                            onClick = { onInteraction(); showSpeeds = true }
                        )
                        ArcControlButton(
                            icon = Icons.Outlined.Settings,
                            description = "More controls",
                            tint = if (showMore) ArcVideoExact.accent else ArcVideoExact.glyph,
                            testTag = "arc-video-more",
                            onClick = { onInteraction(); showMore = true }
                        )
                    }
                }

                // vc278 (Notes 8/53): unknown-duration contract —
                // thumb parked at start, seek disabled, remaining
                // "--:--", never far-right thumb + "-00:00".
                val seekDisplay = videoSeekDisplay(
                    positionMs = position,
                    rawDurationMs = duration,
                    scrubMs = scrubTarget?.toLong()
                )
                // vc238: synchronous pending holder, same tap race
                // as Arc audio — a tap's finish can run before
                // recomposition delivers the new scrubTarget.
                val pendingScrub = remember(player) { PendingScrub() }
                Slider(
                    value = seekDisplay.fraction,
                    enabled = seekDisplay.enabled,
                    onValueChange = { fraction ->
                        onInteraction()
                        val value = fraction *
                            seekDisplay.durationMs.toFloat()
                        scrubTarget = value
                        pendingScrub.onValueChange(value.toLong())
                    },
                    onValueChangeFinished = {
                        pendingScrub.finish()?.let { millis ->
                            position = millis
                            pendingSeek = millis
                            player.seekTo(millis)
                        }
                        scrubTarget = null
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcVideoExact.glyph,
                        activeTrackColor = ArcVideoExact.glyph,
                        inactiveTrackColor = ArcVideoExact.seekInactive
                    ),
                    thumb = {
                        // Plain white 18dp thumb, no border (Arc).
                        Box(
                            modifier = Modifier
                                .size(ArcVideoExact.seekThumbDp.dp)
                                .clip(CircleShape)
                                .background(ArcVideoExact.glyph)
                        )
                    },
                    track = { state ->
                        val fraction = if (state.valueRange.endInclusive > state.valueRange.start) {
                            ((state.value - state.valueRange.start) /
                                (state.valueRange.endInclusive - state.valueRange.start))
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(ArcVideoExact.seekTrackDp.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(ArcVideoExact.seekInactive)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(ArcVideoExact.glyph)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = seekDisplay.elapsedLabel,
                        fontSize = ArcVideoExact.timesSp.sp,
                        color = ArcVideoExact.times,
                        style = arcVideoTextShadowStyle()
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = seekDisplay.remainingLabel,
                        fontSize = ArcVideoExact.timesSp.sp,
                        color = ArcVideoExact.times,
                        style = arcVideoTextShadowStyle()
                    )
                }
                Spacer(Modifier.height(12.dp))

                // Pill transport: ONE joined bar (Arc), lock and aspect
                // as fixed 56dp end segments divided from a weighted
                // centre whose buttons each take an equal weight cell.
                // vc236 gave the centre segment a fixed-content row
                // (48+28+48+28+48 + padding = 252dp) inside a ~210dp
                // portrait remainder, so Compose squeezed the last
                // child — Next — to a few dp (the speck in Pranto's
                // portrait screenshots, dark and light). Equal weight
                // cells cannot squeeze one button: prev, play and next
                // always get the same full-size cell.
                Row(
                    modifier = Modifier
                        .then(
                            if (isLandscape) {
                                Modifier.fillMaxWidth(0.58f)
                                    .align(Alignment.CenterHorizontally)
                            } else {
                                Modifier.fillMaxWidth()
                            }
                        )
                        .height(56.dp)
                        .clip(RoundedCornerShape(ArcVideoExact.pillRadiusDp.dp))
                        .background(ArcVideoExact.pill)
                        .testTag("arc-video-pill"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .testTag("arc-video-lock")
                            .clickable { onInteraction(); onLock() },
                        contentAlignment = Alignment.Center
                    ) {
                        ArcShadowIcon(
                            Icons.Filled.Lock,
                            description = "Lock controls",
                            tint = ArcVideoExact.glyph,
                            sizeDp = 24f
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(ArcVideoExact.divider)
                    )
                    Row(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLandscape) {
                            ArcTransportButton(
                                icon = Icons.Filled.Replay5,
                                description = "Back 5 seconds",
                                tint = ArcVideoExact.glyph,
                                modifier = Modifier.weight(1f),
                                onClick = { onInteraction(); seekBy(-5_000L) }
                            )
                        }
                        // vc238 item 12: Previous always works
                        // (restart fallback in the engine seam), so it
                        // is always enabled at full strength.
                        ArcTransportButton(
                            icon = Icons.Filled.SkipPrevious,
                            description = "Previous file",
                            tint = ArcVideoExact.glyph,
                            enabled = true,
                            testTag = "arc-video-prev",
                            modifier = Modifier.weight(1f),
                            onClick = { onInteraction(); onPreviousFile() }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("arc-video-play")
                                .clickable {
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
                            contentAlignment = Alignment.Center
                        ) {
                            // vc278: buffering is its own ring
                            // around the glyph; the play/pause
                            // icon never morphs into a crescent.
                            if (waitingForData) {
                                CircularProgressIndicator(
                                    color = ArcVideoExact.glyph,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(46.dp)
                                )
                            }
                            run {
                                ArcShadowIcon(
                                    icon = when {
                                        ended -> Icons.Filled.Replay
                                        playing -> Icons.Filled.Pause
                                        else -> Icons.Filled.PlayArrow
                                    },
                                    description = when {
                                        ended -> "Replay"
                                        playing -> "Pause"
                                        else -> "Play"
                                    },
                                    tint = ArcVideoExact.glyph,
                                    sizeDp = 36f
                                )
                            }
                        }
                        ArcTransportButton(
                            icon = Icons.Filled.SkipNext,
                            description = "Next file",
                            tint = ArcVideoExact.glyph,
                            enabled = hasNextFile,
                            testTag = "arc-video-next",
                            modifier = Modifier.weight(1f),
                            onClick = { onInteraction(); onNextFile() }
                        )
                        if (isLandscape) {
                            ArcTransportButton(
                                icon = Icons.Filled.Forward5,
                                description = "Forward 5 seconds",
                                tint = ArcVideoExact.glyph,
                                modifier = Modifier.weight(1f),
                                onClick = { onInteraction(); seekBy(5_000L) }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(ArcVideoExact.divider)
                    )
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .testTag("arc-video-aspect")
                            .clickable {
                                onInteraction()
                                onCycleResizeMode()
                                showResizeHint = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        ArcShadowIcon(
                            Icons.Outlined.AspectRatio,
                            description = resizeMode.description,
                            tint = ArcVideoExact.glyph,
                            sizeDp = 24f
                        )
                    }
                }
            }

            // More-controls floating panel (not a sheet): 4-column grid.
            if (showMore) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        // Dim layer: the panel sits cleanly above the
                        // chrome; seek bar / filename / pill behind it
                        // are muted, never bleeding through the panel.
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { showMore = false },
                    contentAlignment = Alignment.Center
                ) {
                    val cells = buildList<ArcMoreCell> {
                        add(
                            ArcMoreCell(
                                icon = Icons.Filled.Headphones,
                                label = "Background Play",
                                active = backgroundPlayback
                            ) {
                                onInteraction()
                                onBackgroundPlaybackChange(!backgroundPlayback)
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = Icons.Filled.PictureInPictureAlt,
                                label = "Video island",
                                active = floatingWindow
                            ) {
                                onInteraction()
                                onFloatingWindowChange(!floatingWindow)
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = Icons.Filled.GraphicEq,
                                label = "Equalizer",
                                active = ArcEqualizer.enabled
                            ) {
                                onInteraction(); showMore = false; showEqualizer = true
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = Icons.Filled.Timer,
                                label = sleepTimerRemainingText ?: "Timer",
                                active = sleepTimerDeadlineMillis > 0L || endOfVideoTimer
                            ) {
                                onInteraction(); showMore = false; showTimer = true
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = null,
                                glyphText = "A-B",
                                label = "AB Repeat",
                                active = abRepeatActive(abRepeatA, abRepeatB)
                            ) {
                                onInteraction(); showMore = false; showAbRepeat = true
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = Icons.Filled.Flip,
                                label = "Mirror",
                                active = mirror
                            ) {
                                // vc238 item 7: close the panel so the
                                // flip is visible at once.
                                onInteraction(); mirror = !mirror; showMore = false
                            }
                        )
                        add(
                            ArcMoreCell(
                                icon = if (repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                label = when (arcLoopMode(repeatAll, repeatOne)) {
                                    ArcLoopMode.ONE -> "Loop one"
                                    ArcLoopMode.ALL -> "Loop all"
                                    ArcLoopMode.OFF -> "Loop"
                                },
                                active = arcLoopMode(repeatAll, repeatOne) != ArcLoopMode.OFF
                            ) {
                                onInteraction()
                                // One state only: a dual repeatAll+repeatOne
                                // clears on this tap (nextArcLoopMode).
                                when (nextArcLoopMode(repeatAll, repeatOne)) {
                                    ArcLoopMode.ALL -> {
                                        repeatAll = true
                                        repeatOne = false
                                        player.repeatMode = Player.REPEAT_MODE_OFF
                                    }
                                    ArcLoopMode.ONE -> {
                                        repeatAll = false
                                        repeatOne = true
                                        // End-of-video timer vs loop-one:
                                        // loop-one wins, timer disarms.
                                        endOfVideoTimer = false
                                        player.repeatMode = Player.REPEAT_MODE_ONE
                                    }
                                    ArcLoopMode.OFF -> {
                                        repeatAll = false
                                        repeatOne = false
                                        player.repeatMode = Player.REPEAT_MODE_OFF
                                    }
                                }
                            }
                        )
                        // vc238 item 10: shuffle on archive/local/single
                        // queues can do nothing — hide it truthfully.
                        if (arcShuffleCapable(queueItems.size)) {
                            add(
                                ArcMoreCell(
                                    icon = Icons.Filled.Shuffle,
                                    label = "Shuffle",
                                    active = shuffle
                                ) {
                                    onInteraction(); shuffle = !shuffle
                                }
                            )
                        }
                        if (onShowInfo != null) {
                            add(
                                ArcMoreCell(Icons.Filled.Info, "Properties", false) {
                                    onInteraction(); showMore = false; onShowInfo()
                                }
                            )
                        }
                        if (onShare != null) {
                            add(
                                ArcMoreCell(Icons.Filled.Share, "Share", false) {
                                    onInteraction(); showMore = false; onShare()
                                }
                            )
                        }
                        if (onDelete != null) {
                            add(
                                ArcMoreCell(Icons.Filled.Delete, "Delete", false) {
                                    onInteraction(); showMore = false; onDelete()
                                }
                            )
                        }
                        if (onRename != null) {
                            add(
                                ArcMoreCell(Icons.Filled.Edit, "Rename", false) {
                                    onInteraction(); showMore = false; onRename()
                                }
                            )
                        }
                        if (onToggleFavourite != null) {
                            // Checker LOW dedupe: one Favorites cell
                            // (the sheet toggles), not Favorite +
                            // Favorites duplicates side by side.
                            add(
                                ArcMoreCell(
                                    Icons.Filled.PlaylistAdd,
                                    if (isFavourite == true) {
                                        "Remove from Favorites"
                                    } else {
                                        "Favorites"
                                    },
                                    isFavourite == true
                                ) {
                                    onInteraction(); showMore = false; showAddToPlaylist = true
                                }
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth(if (isLandscape) 0.5f else 0.92f)
                            // Checker design fix: wrap the grid height,
                            // capped at 92% (scrolls past that) —
                            // fillMaxHeight(0.92f) left a mostly-empty
                            // panel in portrait.
                            .heightIn(max = maxHeight * 0.92f)
                            .testTag("arc-video-more-panel")
                            .shadow(16.dp, RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(chrome.panel)
                            .border(1.dp, tokens.border, RoundedCornerShape(16.dp))
                            .clickable { }
                            .padding(horizontal = 12.dp, vertical = 16.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        // Fixed 4-column grid; row sizes from the
                        // cell count so removal of a cell reflows
                        // with no hole and the
                        // last row spacer-fills to grid width.
                        var cellIndex = 0
                        arcMoreGridRowSizes(cells.size, 4).forEach { rowSize ->
                            val rowCells = cells.subList(cellIndex, cellIndex + rowSize)
                            cellIndex += rowSize
                            Row(modifier = Modifier.fillMaxWidth()) {
                                rowCells.forEach { cell ->
                                    val cellColor = if (cell.active) panelAccent else panelGlyph
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .testTag(
                                                "arc-video-more-cell-" + cell.label
                                            )
                                            .semantics {
                                                stateDescription =
                                                    if (cell.active) {
                                                        "active"
                                                    } else {
                                                        "inactive"
                                                    }
                                            }
                                            .clickable { cell.onClick() }
                                            .padding(vertical = 12.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        if (cell.icon != null) {
                                            Icon(
                                                cell.icon,
                                                contentDescription = cell.label,
                                                tint = cellColor,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        } else {
                                            Text(
                                                text = cell.glyphText.orEmpty(),
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = cellColor,
                                                modifier = Modifier.height(24.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = cell.label,
                                            fontSize = 11.sp,
                                            color = cellColor,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2
                                        )
                                    }
                                }
                                // Fixed 4-column grid: spacer-fill the
                                // last row so its cells keep the grid
                                // width instead of stretching.
                                repeat(4 - rowCells.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // AB repeat floating panel.
            if (showAbRepeat) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { showAbRepeat = false },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .width(328.dp)
                            .shadow(16.dp, RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(chrome.panel)
                            .border(1.dp, tokens.border, RoundedCornerShape(16.dp))
                            .clickable { }
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "AB Repeat",
                            fontSize = 18.sp,
                            color = panelGlyph
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ArcAbButton(
                                label = "Set A",
                                value = if (abRepeatA >= 0L) formatArcTime(abRepeatA) else "--:--",
                                active = abRepeatA >= 0L,
                                tokens = tokens,
                                glyph = panelGlyph,
                                accent = panelAccent,
                                modifier = Modifier.weight(1f)
                            ) {
                                onInteraction()
                                abRepeatA = player.currentPosition.coerceAtLeast(0)
                                if (abRepeatB in 0..abRepeatA) abRepeatB = -1L
                            }
                            ArcAbButton(
                                label = "Set B",
                                value = if (abRepeatB >= 0L) formatArcTime(abRepeatB) else "--:--",
                                active = abRepeatActive(abRepeatA, abRepeatB),
                                tokens = tokens,
                                glyph = panelGlyph,
                                accent = panelAccent,
                                modifier = Modifier.weight(1f),
                                enabled = abSetBEnabled(
                                    abRepeatA, player.currentPosition.coerceAtLeast(0)
                                )
                            ) {
                                onInteraction()
                                val now = player.currentPosition.coerceAtLeast(0)
                                if (abSetBEnabled(abRepeatA, now)) abRepeatB = now
                            }
                        }
                        abSetBHint(
                            abRepeatA, player.currentPosition.coerceAtLeast(0)
                        )?.let { hint ->
                            Spacer(Modifier.height(10.dp))
                            Text(text = hint, fontSize = 13.sp, color = tokens.secondary)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                text = "Clear",
                                fontSize = 14.sp,
                                color = panelAccent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        onInteraction()
                                        abRepeatA = -1L
                                        abRepeatB = -1L
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                            Text(
                                text = "Close",
                                fontSize = 14.sp,
                                color = panelGlyph,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showAbRepeat = false }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQueue) {
        ArcQueueSheet(
            tokens = tokens,
            items = queueItems,
            currentIndex = currentQueueIndex,
            shuffle = shuffle,
            repeatAll = repeatAll,
            onToggleShuffle = { onInteraction(); shuffle = !shuffle },
            onToggleRepeatAll = {
                onInteraction()
                when (toggledRepeatAll(repeatAll, repeatOne)) {
                    ArcLoopMode.ALL -> {
                        repeatAll = true
                        repeatOne = false
                        player.repeatMode = Player.REPEAT_MODE_OFF
                    }
                    else -> repeatAll = false
                }
            },
            onSelect = { index ->
                onInteraction()
                onSelectQueueItem(index)
            },
            onDismiss = { showQueue = false }
        )
    }

    if (showSubtitles) {
        ArcSheetScaffold(tokens, "Subtitle", onDismiss = { showSubtitles = false }) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ArcTrackRadioRow(
                    tokens = tokens,
                    label = "Disable",
                    selected = !subtitlesOn
                ) {
                    onInteraction()
                    showSubtitles = false
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .setPreferredTextLanguage(null)
                        .build()
                    subtitlesOn = false
                    onPreferredSubtitleLanguage("")
                }
                if (textTracks.isEmpty()) {
                    Text(
                        text = "No subtitle tracks are available in this video.",
                        fontSize = 14.sp,
                        color = tokens.secondary,
                        modifier = Modifier.padding(horizontal = 27.dp, vertical = 12.dp)
                    )
                }
                textTracks.forEach { track ->
                    ArcTrackRadioRow(
                        tokens = tokens,
                        label = track.label,
                        selected = subtitlesOn && track.selected
                    ) {
                        onInteraction()
                        showSubtitles = false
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
                        // vc238 item 10: an unlabelled track has no
                        // language to persist; writing "" persisted
                        // "subtitles disabled" for the next file.
                        if (track.language.isNotEmpty()) {
                            onPreferredSubtitleLanguage(track.language)
                        }
                    }
                }
                ArcSheetRow(
                    tokens = tokens,
                    icon = Icons.Filled.Tune,
                    label = "Customization",
                    onClick = {
                        onInteraction()
                        showSubtitles = false
                        showSubtitleSettings = true
                    },
                    trailing = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = tokens.secondary
                        )
                    }
                )
            }
        }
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

    if (showAudioTracks) {
        ArcSheetScaffold(tokens, "Audio", onDismiss = { showAudioTracks = false }) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ArcTrackRadioRow(
                    tokens = tokens,
                    label = "Disable",
                    selected = audioDisabled
                ) {
                    onInteraction()
                    showAudioTracks = false
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                        .build()
                    audioDisabled = true
                }
                if (audioTracks.isEmpty()) {
                    Text(
                        text = "No audio tracks are available in this video.",
                        fontSize = 14.sp,
                        color = tokens.secondary,
                        modifier = Modifier.padding(horizontal = 27.dp, vertical = 12.dp)
                    )
                }
                audioTracks.forEach { track ->
                    ArcTrackRadioRow(
                        tokens = tokens,
                        label = track.label,
                        selected = !audioDisabled && track.selected
                    ) {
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
                        audioDisabled = false
                        if (track.language.isNotEmpty()) {
                            onPreferredAudioLanguage(track.language)
                        }
                    }
                }
            }
        }
    }

    if (showSpeeds) {
        ArcSpeedSheet(
            tokens = tokens,
            speed = speed,
            onSetSpeed = { value ->
                onInteraction()
                speedCommitter.commit(value)
            },
            onDismiss = { showSpeeds = false },
            volume = volume,
            onSetVolume = { value ->
                onInteraction()
                volume = value.coerceIn(0f, 1f)
                muted = volume <= 0.001f
                player.volume = volume
            }
        )
    }

    if (showTimer) {
        ArcTimerSheet(
            tokens = tokens,
            deadlineMs = sleepTimerDeadlineMillis,
            endOfTrackSelected = endOfVideoTimer,
            endLabel = "End of the video",
            onPickMinutes = { minutes ->
                onInteraction()
                endOfVideoTimer = false
                session.sleepTimerPresetMinutes = minutes
                sleepTimerDeadlineMillis =
                    sleepTimerDeadlineFor(System.currentTimeMillis(), minutes)
            },
            onPickEndOfTrack = {
                onInteraction()
                sleepTimerDeadlineMillis = 0L
                session.sleepTimerPresetMinutes = 0
                endOfVideoTimer = true
                // End-of-video vs loop-one conflict: timer wins here.
                if (repeatOne) {
                    repeatOne = false
                    player.repeatMode = Player.REPEAT_MODE_OFF
                }
            },
            onTurnOff = {
                onInteraction()
                sleepTimerDeadlineMillis = 0L
                session.sleepTimerPresetMinutes = 0
                endOfVideoTimer = false
            },
            onDismiss = { showTimer = false },
            armedPresetMinutes = session.sleepTimerPresetMinutes,
            volume = volume,
            onSetVolume = { value ->
                onInteraction()
                volume = value.coerceIn(0f, 1f)
                muted = volume <= 0.001f
                player.volume = volume
            }
        )
    }

    if (showEqualizer) {
        ArcEqualizerSheet(
            tokens = tokens,
            audioSessionId = (player as? ExoPlayer)?.audioSessionId ?: 0,
            onDismiss = { showEqualizer = false },
            volume = volume,
            onSetVolume = { value ->
                onInteraction()
                volume = value.coerceIn(0f, 1f)
                muted = volume <= 0.001f
                player.volume = volume
            }
        )
    }

    if (showAddToPlaylist) {
        ArcAddToPlaylistSheet(
            tokens = tokens,
            isFavourite = isFavourite,
            onToggleFavourite = onToggleFavourite,
            onDismiss = { showAddToPlaylist = false },
            volume = volume,
            onSetVolume = { value ->
                onInteraction()
                volume = value.coerceIn(0f, 1f)
                muted = volume <= 0.001f
                player.volume = volume
            }
        )
    }
}

private data class ArcMoreCell(
    val icon: ImageVector?,
    val label: String,
    val active: Boolean,
    val glyphText: String? = null,
    val onClick: () -> Unit
)

/**
 * White outline glyph with its soft dark shadow: the same glyph in
 * black alpha 0.45 offset 1dp behind (Arc readability over a bright
 * frame comes from glyph + shadow, never a scrim band). The shadow
 * copy carries no content description.
 */
@Composable
private fun ArcShadowIcon(
    icon: ImageVector,
    description: String?,
    tint: Color,
    sizeDp: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Icon(
            icon,
            contentDescription = null,
            tint = ArcVideoExact.iconShadow,
            modifier = Modifier.size(sizeDp.dp).offset(y = 1.dp)
        )
        Icon(
            icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(sizeDp.dp)
        )
    }
}

/** Filename/times text shadow, same recipe as [ArcShadowIcon]. */
@Composable
private fun arcVideoTextShadowStyle(): TextStyle = TextStyle(
    shadow = Shadow(
        color = ArcVideoExact.iconShadow,
        offset = Offset(0f, 2f),
        blurRadius = 2f
    )
)

/**
 * Outline variant of the rotation glyph for Arc video chrome. The
 * shared [PlayerRotation] enum keeps its filled icons for the stock
 * player (untouched); only the Arc paint swaps.
 */
private fun PlayerRotation.outlineIcon(): ImageVector = when (this) {
    PlayerRotation.AUTO -> Icons.Outlined.ScreenRotation
    PlayerRotation.LANDSCAPE -> Icons.Outlined.ScreenLockLandscape
    PlayerRotation.PORTRAIT -> Icons.Outlined.ScreenLockPortrait
}

@Composable
private fun ArcIconButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    testTag: String? = null,
    sizeDp: Float = 48f,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        ArcShadowIcon(icon, description, tint, sizeDp = 24f)
    }
}

/** Control-row button; [label] (speed value) sits under the glyph. */
@Composable
private fun ArcControlButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    label: String? = null,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 48.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ArcShadowIcon(icon, description, tint, sizeDp = 24f)
            if (label != null) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    color = tint,
                    style = arcVideoTextShadowStyle()
                )
            }
        }
    }
}

@Composable
private fun ArcTransportButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    enabled: Boolean = true,
    testTag: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // vc238 item 12: a disabled transport button (Next at the
        // last file) dims only its glyph, never the whole segment.
        ArcShadowIcon(
            icon = icon,
            description = description,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            sizeDp = 28f
        )
    }
}

@Composable
private fun ArcTrackRadioRow(
    tokens: PlayerTokens,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 27.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = arcSheetAccent(tokens),
                unselectedColor = tokens.secondary
            )
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontSize = 16.sp,
            color = tokens.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArcAbButton(
    label: String,
    value: String,
    active: Boolean,
    tokens: PlayerTokens,
    glyph: Color,
    accent: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .background(if (active) accent else tokens.content.copy(alpha = 0.10f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (active) Color.White else glyph
        )
        Text(
            text = value,
            fontSize = 12.sp,
            color = if (active) Color.White else tokens.secondary
        )
    }
}

/**
 * Arc video PANEL/SHEET colours (vc237 pairing, kept exactly in
 * vc239): the More/AB panels, resize hint and shared sheets keep
 * Dark/Light/glass forms — form ink on a floored form surface,
 * opaque panel, sheet container/ink paired by form, accent blue
 * with a darker step on light. The picture chrome no longer reads
 * these tokens; it is fixed Arc-dark ([ArcVideoExact]), so the
 * old scrim/disc floors are gone from here.
 */
internal data class ArcVideoChrome(
    val tokens: PlayerTokens,
    val glyph: Color,
    val accent: Color,
    val panel: Color
)

internal fun arcVideoChrome(base: PlayerTokens, iconColor: PlayerIconColor): ArcVideoChrome {
    val ink = if (base.lightForm) Color.Black else Color.White
    val surface = (if (base.lightForm) Color.White else Color(0xFF262626))
        .copy(alpha = maxOf(base.surface.alpha, 0.83f))
    val tokens = base.copy(
        surface = surface,
        border = if (base.lightForm) {
            Color.Black.copy(alpha = 0.36f)
        } else {
            Color.White.copy(alpha = 0.45f)
        },
        content = ink,
        secondary = ink.copy(alpha = 0.85f),
        sheetContainer = if (base.lightForm) Color(0xFFF4F4F8) else Color(0xFF202020)
    )
    return ArcVideoChrome(
        tokens = tokens,
        glyph = guardedGlyphColor(iconColor.glyphColorOrNull(), surface, ink),
        accent = if (base.lightForm) arcSheetAccent(base) else Color(0xFF8AB8FF),
        panel = surface.copy(alpha = 1f)
    )
}

/**
 * vc239 Arc video exact-match tokens (diagnosis
 * vc238-arc-video-opacity-diagnosis.md): fixed Arc-dark picture
 * chrome in every form. No scrim plateau — whisper gradient caps
 * only; white outline glyphs + shadow; grey filename/times;
 * translucent black pill, no border, no shadow. Pinned by
 * ArcVideoExactMatchTest (pixel caps, bright-frame contrast,
 * landscape nav insets both directions).
 */
internal object ArcVideoExact {
    val glyph: Color = Color.White
    val accent: Color = Color(0xFF8AB8FF)
    val filename: Color = Color.White.copy(alpha = 0.60f)
    val times: Color = Color.White.copy(alpha = 0.65f)
    val pill: Color = Color.Black.copy(alpha = 0.52f)
    val divider: Color = Color.White.copy(alpha = 0.15f)
    val seekInactive: Color = Color.White.copy(alpha = 0.40f)
    val iconShadow: Color = Color.Black.copy(alpha = 0.45f)

    const val whisperTopAlpha: Float = 0.32f
    const val whisperTopHeightDp: Float = 72f
    const val whisperBottomAlpha: Float = 0.38f
    const val whisperBottomHeightDp: Float = 132f
    const val pillRadiusDp: Float = 14f
    const val seekTrackDp: Float = 2f
    const val seekThumbDp: Float = 18f
    const val filenameSp: Float = 13f
    const val timesSp: Float = 13f
    const val controlPitchDp: Float = 52f
    const val railPitchDp: Float = 44f
    const val railTopDp: Float = 28f

    /**
     * Whisper alpha [distanceDp] from the top (or bottom) edge:
     * linear from the cap to exactly 0 at the whisper height, 0
     * beyond — no plateau anywhere.
     */
    fun whisperAlphaAt(fromTop: Boolean, distanceDp: Float): Float {
        val cap = if (fromTop) whisperTopAlpha else whisperBottomAlpha
        val height = if (fromTop) whisperTopHeightDp else whisperBottomHeightDp
        if (distanceDp >= height) return 0f
        return cap * (1f - distanceDp.coerceAtLeast(0f) / height)
    }

    /**
     * Landscape top-row start/end padding: plain 12dp plus the
     * navigation-bar inset on each side, so back and rotate clear
     * the gesture strip in both rotation directions. Portrait
     * keeps plain 12dp (nav bar is at the bottom there).
     */
    fun topRowInsetsDp(
        landscape: Boolean,
        navStartDp: Float,
        navEndDp: Float
    ): Pair<Float, Float> = if (landscape) {
        (12f + navStartDp.coerceAtLeast(0f)) to (12f + navEndDp.coerceAtLeast(0f))
    } else {
        12f to 12f
    }
}

/**
 * More-grid row sizes for [cellCount] cells in [columns] columns:
 * full rows first, one short last row (spacer-filled by the
 * caller). Removing a cell reflows every later cell up — no hole.
 */
internal fun arcMoreGridRowSizes(cellCount: Int, columns: Int): List<Int> {
    if (cellCount <= 0 || columns <= 0) return emptyList()
    val rows = mutableListOf<Int>()
    var remaining = cellCount
    while (remaining > 0) {
        val row = minOf(columns, remaining)
        rows.add(row)
        remaining -= row
    }
    return rows
}

/** Fixed end-segment width of the joined pill (lock / aspect). */
internal const val ARC_PILL_END_SEGMENT_DP = 56f

/**
 * Width of one centre button cell in the joined pill. The centre Row
 * gives every button an equal weight, so prev / play / next (plus
 * −5s/+5s in landscape) always share the remainder equally — the
 * portrait Next speck cannot recur. At 360dp portrait (328dp pill
 * inside 16dp margins) each cell is ~71dp; even at 320dp it is ~58dp,
 * above the 48dp full-size floor.
 */
internal fun arcPillCentreButtonWidthDp(pillWidthDp: Float, landscape: Boolean): Float {
    val centreButtons = if (landscape) 5 else 3
    return (pillWidthDp - 2 * ARC_PILL_END_SEGMENT_DP - 2f) / centreButtons
}

private const val ARC_PROGRESS_INTERVAL_MS = 250L
private const val ARC_SEEK_TOLERANCE_MS = 500L
