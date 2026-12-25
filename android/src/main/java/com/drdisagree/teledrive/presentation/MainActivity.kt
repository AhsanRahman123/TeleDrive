package com.drdisagree.teledrive.presentation

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.drdisagree.teledrive.presentation.components.BufferingPill
import com.drdisagree.teledrive.presentation.components.InlineLoading
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.LocalReducedMotion
import com.drdisagree.teledrive.presentation.components.miniShowsLoading
import com.drdisagree.teledrive.presentation.navigation.MiniPlayerHeight
import com.drdisagree.teledrive.presentation.navigation.MiniPlayerSeekRowHeight
import com.drdisagree.teledrive.presentation.navigation.miniPlayerBottomPadding
import com.drdisagree.teledrive.presentation.preview.FloatingWindowLayout
import com.drdisagree.teledrive.presentation.preview.FloatingWindowPolicy
import com.drdisagree.teledrive.presentation.preview.PendingScrub
import com.drdisagree.teledrive.presentation.preview.miniProgressFraction
import com.drdisagree.teledrive.presentation.preview.miniProgressRingSweepDegrees
import com.drdisagree.teledrive.presentation.preview.playerFrameBudget
import com.drdisagree.teledrive.presentation.preview.miniSeekCommittedSettled
import com.drdisagree.teledrive.presentation.preview.miniSeekDurationLabel
import com.drdisagree.teledrive.presentation.preview.miniSeekDurationMs
import com.drdisagree.teledrive.presentation.preview.miniSeekEnabled
import com.drdisagree.teledrive.presentation.preview.miniSeekFraction
import com.drdisagree.teledrive.presentation.preview.miniSeekPositionLabel
import com.drdisagree.teledrive.presentation.preview.miniSeekShownMs
import com.drdisagree.teledrive.presentation.preview.MINI_TITLE_MAX_LINES
import com.drdisagree.teledrive.presentation.preview.ParkedSurface
import com.drdisagree.teledrive.presentation.preview.metrolistMiniRingFraction
import com.drdisagree.teledrive.presentation.preview.miniSeekTargetMs
import com.drdisagree.teledrive.presentation.preview.parkedSurface
import com.drdisagree.teledrive.presentation.transfers.MiniPlayerPresence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_expand
import com.drdisagree.teledrive.resources.player_pause
import com.drdisagree.teledrive.resources.player_playback_failed
import com.drdisagree.teledrive.resources.player_play
import com.drdisagree.teledrive.resources.player_stop_background_playback
import com.drdisagree.teledrive.resources.preview_next
import com.drdisagree.teledrive.resources.preview_previous
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.platform.ProvidePlatformActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** BiometricPrompt requires a FragmentActivity. */
class MainActivity : FragmentActivity() {

    private val settingsRepository: SettingsRepository by inject()
    private val pipController: PipController by inject()

    // vc200 Item 8: the background-playback controller holding the parked
    // player; the mini-player bar below TeleDriveApp reads it.
    private val backgroundPlaybackController:
        com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController by inject()


    /**
     * The launch theme can only name a static color, so the window is repainted with the theme's
     * color to hide the seam.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window.decorView.requestApplyInsets()
    }

    private fun applyWindowBackground() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val dark = nightMode == Configuration.UI_MODE_NIGHT_YES
        val scheme = if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
        window.setBackgroundDrawable(scheme.background.toArgb().toDrawable())
    }

    private fun observeScreenshotProtection() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.preferences
                    .map { it.appLockEnabled || it.blockScreenCapture }
                    .distinctUntilChanged()
                    .collect { locked ->
                        if (locked) {
                            window.setFlags(
                                WindowManager.LayoutParams.FLAG_SECURE,
                                WindowManager.LayoutParams.FLAG_SECURE
                            )
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                        pipController.setSecureWindow(locked)
                    }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipController.enter(this)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipController.onModeChanged(isInPictureInPictureMode)
    }

    private val pendingShare: PendingShare by inject()

    private val destination = MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val shared = sharedUris(intent)
        val sharedText = intent?.takeIf { it.action == Intent.ACTION_SEND }
            ?.getStringExtra(Intent.EXTRA_TEXT)
        pendingShare.offer(shared.map { it.toString() })
        pendingShare.offerText(sharedText)
        destination.value = when {
            shared.isNotEmpty() -> AppNotifications.DESTINATION_FILES
            !sharedText.isNullOrBlank() -> AppNotifications.DESTINATION_NOTE
            else -> destinationOf(intent)
        }
    }

    private fun sharedUris(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(
                IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )
            )

        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(
                intent,
                Intent.EXTRA_STREAM,
                Uri::class.java
            ).orEmpty()

        else -> emptyList()
    }

    private fun destinationOf(intent: Intent?): String? = intent
        ?.takeIf { it.action == AppNotifications.ACTION_OPEN_DESTINATION }
        ?.getStringExtra(AppNotifications.EXTRA_DESTINATION)

    /**
     * vc200 Item 8: the master switch is real in both directions — when
     * Background playback is turned OFF (from Settings or from a player),
     * any parked playback is stopped and released: OFF means no
     * background audio at all, including an already-parked track.
     */
    private fun observeBackgroundPlaybackMasterSwitch() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.preferences
                    .map { it.backgroundPlayback }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (!enabled) backgroundPlaybackController.stopParked()
                    }
            }
        }
    }

    /**
     * vc202 W7 (note 12): the PiP toggle is a real master switch — when
     * Picture-in-picture is turned OFF (from a player's More sheet),
     * PipController disarms both entry paths (onUserLeaveHint's enter()
     * and the Android 12+ auto-enter params it publishes).
     */
    private fun observePictureInPicturePreference() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.preferences
                    .map { it.pictureInPicture }
                    .distinctUntilChanged()
                    .collect { enabled -> pipController.setUserEnabled(enabled) }
            }
        }
    }

    override fun onDestroy() {
        pipController.unregisterActivity(this)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pipController.registerActivity(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        applyWindowBackground()
        observeScreenshotProtection()
        observeBackgroundPlaybackMasterSwitch()
        observePictureInPicturePreference()
        handleIntent(intent)
        setContent {
            // vc214 (item 2): the app provides its own TextToolbar at
            // the root (AppTextToolbar) so the selection menu — Copy
            // included — is deterministic from a text file's FIRST
            // open; the platform default offered only "Select all" on
            // first composition. See TextToolbarPolicy.
            ProvideAppTextToolbar {
            CompositionLocalProvider(
                LocalAndroidLayout provides true,
                // vc240: system animator scale 0 = reduced motion;
                // loading signs go still instead of spinning.
                LocalReducedMotion provides (
                    android.provider.Settings.Global.getFloat(
                        contentResolver,
                        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f
                    ) == 0f
                )
            ) {
                ProvidePlatformActions(
                    // vc186 A6: the floating transfer widget's tap lands here;
                    // TeleDriveApp already navigates to Route.Transfers for
                    // this destination (the transfers-notification route).
                    onOpenTransfers = {
                        destination.value = AppNotifications.DESTINATION_TRANSFERS
                    }
                ) {
                    // vc238: bottom stack — the nav pill inside
                    // TeleDriveApp is permanent at the bottom and
                    // never moves; the mini-player overlays ABOVE it
                    // (8dp gap) through TeleDriveApp's miniPlayer
                    // slot, and the app content never resizes. (The
                    // old Column hosted the mini bar BELOW the whole
                    // app: stack inverted, nav jumped up when the
                    // bar appeared, gap double-counted the inset.)
                    val appPrefs by settingsRepository.preferences
                        .collectAsStateWithLifecycle(
                            initialValue = com.drdisagree.teledrive.domain.model.UserPreferences()
                        )
                    val parkedPlayback = backgroundPlaybackController.parked
                    // vc238 floating window: ON (Settings > Playback /
                    // in-player switch, initial ON) + Background Play
                    // ON + Back from video = resizable floating
                    // window, Arc AND stock themes alike. OFF (or
                    // audio) = audio mini bar above the nav pill.
                    // System PiP on Home is unchanged.
                    val floatingPlayer = if (
                        FloatingWindowPolicy.shouldFloat(
                            floatingWindowOn = appPrefs.floatingWindow,
                            backgroundPlayOn = appPrefs.backgroundPlayback,
                            hasParkedPlayback = parkedPlayback != null,
                            parkedIsAudio = parkedPlayback?.isAudio == true,
                            fullPlayerOnScreen =
                                backgroundPlaybackController.fullPlayerFileId != null
                        )
                    ) {
                        parkedPlayback?.player as? ExoPlayer
                    } else {
                        null
                    }
                    // Bug-hunt H7: two independent switches. The
                    // audio switch decides only the audio bar; the
                    // video switch decides only floating window vs
                    // the video's own bar. Neither hides or
                    // resurrects the other's surface, in any of the
                    // four combinations (parkedSurface). Both need
                    // Background playback on to park at all — the
                    // Settings subtitles say so explicitly.
                    val parkedSurfaceNow = parkedPlayback?.let { parked ->
                        parkedSurface(
                            isAudio = parked.isAudio,
                            videoFloatingOn = appPrefs.floatingWindow,
                            audioMiniBarOn = appPrefs.audioMiniBar
                        )
                    }
                    val miniVisible = floatingPlayer == null &&
                        parkedSurfaceNow == ParkedSurface.MINI_BAR &&
                        !backgroundPlaybackController.miniBarHidden &&
                        backgroundPlaybackController.miniPlayerVisible(
                            toggleOn = appPrefs.backgroundPlayback
                        )
                    // vc270: the (x) hid the mini bar; playback
                    // continues and this pill is the clear way back.
                    val miniShowPillVisible = floatingPlayer == null &&
                        parkedSurfaceNow == ParkedSurface.MINI_BAR &&
                        backgroundPlaybackController.miniBarHidden &&
                        backgroundPlaybackController.miniPlayerVisible(
                            toggleOn = appPrefs.backgroundPlayback
                        )
                    // Transfer bubble/strip clear the mini-player.
                    // vc270 island at the top carries transfers
                    // itself; the bubble/strip widget hides while
                    // the island is present (one island, no double).
                    LaunchedEffect(miniVisible) {
                        MiniPlayerPresence.setVisible(miniVisible)
                    }
                    DisposableEffect(Unit) {
                        onDispose { MiniPlayerPresence.setVisible(false) }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        TeleDriveApp(
                            pendingShare = pendingShare,
                            notificationDestination =
                                destination.collectAsStateWithLifecycle().value,
                            onDestinationHandled = { destination.value = null },
                            miniPlayerVisible = false, // vc270 island: top, no bottom inset
                            miniPlayer = { navVisible ->
                                if (miniShowPillVisible) {
                                    MiniPlayerShowPill(
                                        controller = backgroundPlaybackController,
                                        navVisible = false,
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .statusBarsPadding()
                                            .padding(top = 6.dp)
                                    )
                                }
                                if (!miniVisible && !miniShowPillVisible) {
                                    TransferIslandWithSummary(
                                        onOpenTransfers = {
                                            destination.value =
                                                AppNotifications.DESTINATION_TRANSFERS
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .statusBarsPadding()
                                            .padding(top = 6.dp)
                                    )
                                }
                                if (miniVisible && parkedPlayback != null) {
                                    IslandPlayerWithTransfers(
                                        controller = backgroundPlaybackController,
                                        playerStyle = appPrefs.playerStyle,
                                        onOpenTransfers = {
                                            destination.value =
                                                AppNotifications.DESTINATION_TRANSFERS
                                        },
                                        onOpen = { fileId ->
                                            destination.value =
                                                com.drdisagree.teledrive.core.common
                                                    .NotificationDestinations
                                                    .preview(fileId)
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .statusBarsPadding()
                                            .padding(top = 6.dp)
                                    )
                                }
                            }
                        )
                        if (parkedPlayback != null && floatingPlayer != null) {
                            FloatingVideoPlayer(
                                controller = backgroundPlaybackController,
                                parked = parkedPlayback,
                                player = floatingPlayer,
                                onOpen = { fileId ->
                                    destination.value =
                                        com.drdisagree.teledrive.core.common
                                            .NotificationDestinations.preview(fileId)
                                }
                            )
                        }
                    }
                }
            }
            }
        }
    }
}


/**
 * vc263: THE mini seek row, shared by the mini bar (audio, and
 * video when the floating window is off) and the floating video
 * window — one scrubber, the full players' contract: Material
 * slider over the track fraction (Arc audio), tap lands at the
 * tapped fraction, drag follows the finger with the position
 * label live, release commits exactly one seek through
 * [PendingScrub] (stock/Arc video), paused or playing. Unknown
 * duration = disabled slider and an honest "--:--" total, never a
 * fake one. The committed target holds the thumb until the poll
 * catches up (or a short timeout), so it never jumps back.
 * TalkBack gets the slider's native adjustable seek actions.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun MiniSeekRow(
    positionMs: Long,
    rawDurationMs: Long,
    onSeekTo: (Long) -> Unit,
    resetKey: Any,
    testTag: String,
    modifier: Modifier = Modifier,
    contentColor: ComposeColor = MaterialTheme.colorScheme.onSurface,
    mutedColor: ComposeColor = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: ComposeColor = MaterialTheme.colorScheme.primary,
    horizontalPaddingDp: Int = 20
) {
    val durationMs = miniSeekDurationMs(rawDurationMs)
    val enabled = miniSeekEnabled(durationMs)
    var scrubMs by remember(resetKey) { mutableStateOf<Long?>(null) }
    var committedMs by remember(resetKey) { mutableStateOf<Long?>(null) }
    val pendingScrub = remember(resetKey) { PendingScrub() }
    // Settle the committed hold when the poll lands near it.
    LaunchedEffect(positionMs, committedMs) {
        val committed = committedMs
        if (committed != null &&
            miniSeekCommittedSettled(committed, positionMs)
        ) {
            committedMs = null
        }
    }
    // A seek the player could not honour must not pin the thumb.
    LaunchedEffect(committedMs) {
        if (committedMs != null) {
            kotlinx.coroutines.delay(2_500L)
            committedMs = null
        }
    }
    // A cancelled gesture / disposal mid-drag clears the scrub so
    // the thumb returns to the live position (vc257's lesson).
    DisposableEffect(resetKey) {
        onDispose { scrubMs = null }
    }
    val shownMs = miniSeekShownMs(scrubMs, committedMs, positionMs, durationMs)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(MiniPlayerSeekRowHeight)
            .padding(horizontal = horizontalPaddingDp.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = miniSeekPositionLabel(shownMs),
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
        Slider(
            value = miniSeekFraction(shownMs, durationMs),
            onValueChange = { fraction ->
                miniSeekTargetMs(fraction, durationMs)?.let { target ->
                    pendingScrub.onValueChange(target)
                    scrubMs = target
                }
            },
            onValueChangeFinished = {
                pendingScrub.finish()?.let { target ->
                    committedMs = target
                    onSeekTo(target)
                }
                scrubMs = null
            },
            valueRange = 0f..1f,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = mutedColor.copy(alpha = 0.35f),
                disabledThumbColor = mutedColor,
                disabledActiveTrackColor = mutedColor,
                disabledInactiveTrackColor = mutedColor.copy(alpha = 0.35f)
            ),
            // vc265: a normal round thumb. The Material default
            // rendered as a tall line crossing above and below the
            // track, which read as a glitch at mini-bar size.
            thumb = {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(accentColor)
                )
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = "Seek" }
        )
        Text(
            text = miniSeekDurationLabel(durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = mutedColor,
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
    }
}




/** vc270 transfer-only island: no media parked, transfers live at
 * the top — animated ring/percent/speed for upload+download,
 * done tick settles then hides. Tap opens Transfers. */
@Composable
internal fun TransferIsland(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary,
    onOpenTransfers: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDone by remember { mutableStateOf(false) }
    var lastCompleted by remember { mutableIntStateOf(-1) }
    LaunchedEffect(summary.completedHistoryCount, summary.hasUnfinishedWork) {
        if (!summary.hasUnfinishedWork &&
            summary.completedHistoryCount > 0 &&
            lastCompleted >= 0 &&
            summary.completedHistoryCount > lastCompleted
        ) {
            showDone = true
            kotlinx.coroutines.delay(4_000L)
            showDone = false
        }
        lastCompleted = summary.completedHistoryCount
    }
    val visible = summary.hasUnfinishedWork || showDone
    DisposableEffect(visible) {
        MiniPlayerPresence.setVisible(visible)
        onDispose { MiniPlayerPresence.setVisible(false) }
    }
    if (!visible) return
    Surface(
        color = ComposeColor.Black.copy(alpha = 0.92f),
        contentColor = ComposeColor.White,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50.dp),
        shadowElevation = 8.dp,
        modifier = modifier
            .padding(horizontal = 12.dp)
            .animateContentSize(
                animationSpec = spring(dampingRatio = 0.68f, stiffness = 380f)
            )
            .testTag("transfer-island")
    ) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .clickable { onOpenTransfers() }
                .semantics { contentDescription = "Open transfers" }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (summary.hasUnfinishedWork) {
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = {
                            summary.overallProgress.coerceIn(0f, 1f)
                        },
                        color = ComposeColor.White,
                        trackColor = ComposeColor.White.copy(alpha = 0.25f),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "${(summary.overallProgress * 100).toInt()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ComposeColor.White
                    )
                }
                Spacer(Modifier.width(8.dp))
                val up = summary.uploadingSpeedBytesPerSecond
                val down = summary.downloadingSpeedBytesPerSecond
                Text(
                    text = buildString {
                        if (summary.uploadingActive > 0 || up > 0) {
                            append("↑ ${islandSpeed(up)}")
                        }
                        if (summary.downloadingActive > 0 || down > 0) {
                            if (isNotEmpty()) append("  ")
                            append("↓ ${islandSpeed(down)}")
                        }
                        if (isEmpty()) append("${summary.badgeCount} waiting")
                        append(" · ${summary.badgeCount} left")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = ComposeColor.White,
                    maxLines = 1
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Transfers done",
                    tint = ComposeColor.White,
                    modifier = Modifier.size(20.dp)
                        .testTag("transfer-island-done")
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Transfers done",
                    style = MaterialTheme.typography.labelMedium,
                    color = ComposeColor.White
                )
            }
        }
    }
}

internal fun islandSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_000_000 ->
        "%.1f MB/s".format(bytesPerSecond / 1_000_000.0)
    bytesPerSecond >= 1_000 ->
        "%.0f KB/s".format(bytesPerSecond / 1_000.0)
    else -> "$bytesPerSecond B/s"
}

@Composable
internal fun TransferIslandWithSummary(
    onOpenTransfers: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: com.drdisagree.teledrive.presentation.transfers
        .TransfersViewModel = org.koin.compose.viewmodel.koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val counts by viewModel.progressCounts.collectAsStateWithLifecycle()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = state.active.isNotEmpty()
    LaunchedEffect(ticking) {
        if (!ticking) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }
    TransferIsland(
        summary = com.drdisagree.teledrive.presentation.transfers
            .summarizeTransfers(state, nowMillis, counts),
        onOpenTransfers = onOpenTransfers,
        modifier = modifier
    )
}

/** Production island: live transfer summary from the same VM the
 * widget uses; media controls are never blocked by the row. */
@Composable
internal fun IslandPlayerWithTransfers(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    playerStyle: String,
    onOpen: (String) -> Unit,
    onOpenTransfers: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: com.drdisagree.teledrive.presentation.transfers
        .TransfersViewModel = org.koin.compose.viewmodel.koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val counts by viewModel.progressCounts.collectAsStateWithLifecycle()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = state.active.isNotEmpty()
    LaunchedEffect(ticking) {
        if (!ticking) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }
    IslandPlayer(
        controller = controller,
        playerStyle = playerStyle,
        onOpen = onOpen,
        modifier = modifier,
        transferSummary = com.drdisagree.teledrive.presentation.transfers
            .summarizeTransfers(state, nowMillis, counts),
        onOpenTransfers = onOpenTransfers
    )
}

/**
 * vc270 Dynamic Island (study 2026-12-26, best method): ONE in-app
 * top island replaces the bottom mini bars for audio+video in
 * every style — no overlay/accessibility permission. Collapsed
 * pill (cover/poster + title + EQ/remaining) spring-morphs
 * (damping 0.68, stiffness 380 — Material Island's constants) to
 * an expanded card reusing the proven MiniPlayerBar controls,
 * seek, (x) hide and live video surface: the same player, one
 * surface owner, never a second instance. Tap pill expands,
 * swipe up collapses/hides, horizontal swipe next/prev, expanded
 * auto-collapses after 6s idle. EQ animation runs only while
 * playing and visible. Below the status bar/notch, centred.
 * Backup of the bottom miniplayer: tag
 * vc270-miniplayer-known-good-pre-island.
 */
@Composable
internal fun IslandPlayer(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    playerStyle: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    transferSummary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary? = null,
    onOpenTransfers: () -> Unit = {}
) {
    val parked = controller.parked ?: return
    var expanded by remember(parked.fileId) { mutableStateOf(false) }
    // vc270 island tabs: remembered across collapse/expand and
    // track changes within the session.
    var islandTab by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf("media")
    }
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    LaunchedEffect(parked) {
        while (true) {
            playing = parked.isPlaying()
            kotlinx.coroutines.delay(500L)
        }
    }
    LaunchedEffect(expanded, parked.fileId) {
        if (expanded) {
            kotlinx.coroutines.delay(6_000L)
            expanded = false
        }
    }
    Surface(
        color = ComposeColor.Black.copy(alpha = 0.92f),
        contentColor = ComposeColor.White,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(
            if (expanded) 28.dp else 50.dp
        ),
        shadowElevation = 8.dp,
        modifier = modifier
            .padding(horizontal = 12.dp)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.68f, stiffness = 380f
                )
            )
            .testTag(if (expanded) "island-expanded" else "island-pill")
    ) {
        if (!expanded) {
            var dragX by remember(parked.fileId) { mutableFloatStateOf(0f) }
            var dragY by remember(parked.fileId) { mutableFloatStateOf(0f) }
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .widthIn(min = 150.dp, max = 330.dp)
                    .clickable { expanded = true }
                    .semantics {
                        contentDescription = "Expand player island"
                    }
                    .pointerInput(parked.fileId) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when {
                                    dragX < -60f -> controller.requestNext()
                                    dragX > 60f -> controller.requestPrevious()
                                }
                                dragX = 0f
                            }
                        ) { change, amount ->
                            change.consume()
                            dragX += amount
                        }
                    }
                    .pointerInput(parked.fileId) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragY < -40f) controller.hideMiniBar()
                                dragY = 0f
                            }
                        ) { change, amount ->
                            change.consume()
                            dragY += amount
                        }
                    }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(28.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(ComposeColor.DarkGray),
                    contentAlignment = Alignment.Center
                ) {
                    coil3.compose.AsyncImage(
                        model = com.drdisagree.teledrive.core.media
                            .ThumbnailModel(parked.fileId, 0L),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Text(
                    text = parked.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = ComposeColor.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                val sleepDeadline = parked.session?.sleepTimerDeadlineMillis ?: 0L
                if (sleepDeadline > System.currentTimeMillis()) {
                    var sleepNow by remember(parked) {
                        mutableLongStateOf(System.currentTimeMillis())
                    }
                    LaunchedEffect(sleepDeadline) {
                        while (System.currentTimeMillis() < sleepDeadline) {
                            sleepNow = System.currentTimeMillis()
                            kotlinx.coroutines.delay(1_000L)
                        }
                    }
                    val leftSec = ((sleepDeadline - sleepNow) / 1000)
                        .coerceAtLeast(0)
                    Text(
                        text = "Sleep %d:%02d".format(leftSec / 60, leftSec % 60),
                        style = MaterialTheme.typography.labelSmall,
                        color = ComposeColor.White,
                        modifier = Modifier.testTag("island-sleep-timer")
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (transferSummary?.hasUnfinishedWork == true) {
                    Text(
                        text = "${(transferSummary.overallProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = ComposeColor.White,
                        modifier = Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50.dp))
                            .background(ComposeColor.White.copy(alpha = 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("island-transfer-badge")
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (playing) {
                    IslandEqBars()
                } else {
                    Icon(
                        imageVector = Icons.Filled.Pause,
                        contentDescription = "Paused",
                        tint = ComposeColor.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .pointerInput(parked.fileId) {
                        var dragY = 0f
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragY < -40f) expanded = false
                                dragY = 0f
                            }
                        ) { change, amount ->
                            change.consume()
                            dragY += amount
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            var dragX = 0f
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragX < -50f -> islandTab = "transfers"
                                        dragX > 50f -> islandTab = "media"
                                    }
                                    dragX = 0f
                                }
                            ) { change, amount ->
                                change.consume()
                                dragX += amount
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("island-tabs"),
                    horizontalArrangement = androidx.compose.foundation.layout
                        .Arrangement.spacedBy(8.dp)
                ) {
                    listOf("media" to "Media", "transfers" to "Transfers")
                        .forEach { (id, label) ->
                            val selected = islandTab == id
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) ComposeColor.Black
                                    else ComposeColor.White,
                                modifier = Modifier
                                    .clip(androidx.compose.foundation.shape
                                        .RoundedCornerShape(50.dp))
                                    .background(
                                        if (selected) ComposeColor.White
                                        else ComposeColor.White
                                            .copy(alpha = 0.18f)
                                    )
                                    .clickable { islandTab = id }
                                    .semantics {
                                        contentDescription =
                                            "Island $label tab"
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                                    .testTag("island-tab-$id")
                            )
                        }
                }
                if (islandTab == "media") {
                MiniPlayerBar(
                    controller = controller,
                    navVisible = false,
                    onOpen = onOpen,
                    playerStyle = playerStyle
                )
                var islandVolume by remember(parked) {
                    mutableFloatStateOf(parked.volume().coerceIn(0f, 1f))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("island-volume"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Volume",
                        style = MaterialTheme.typography.labelMedium,
                        color = ComposeColor.White
                    )
                    Spacer(Modifier.width(10.dp))
                    androidx.compose.material3.Slider(
                        value = islandVolume,
                        onValueChange = { value ->
                            islandVolume = value
                            parked.setVolume(value.coerceIn(0f, 1f))
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f)
                    )
                }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("island-transfers-tab")
                    ) {
                        val summary = transferSummary
                        Text(
                            text = when {
                                summary == null ||
                                    (!summary.hasUnfinishedWork &&
                                        summary.completedHistoryCount == 0) ->
                                    "No transfers running"
                                summary.hasUnfinishedWork ->
                                    "${(summary.overallProgress * 100).toInt()}% · " +
                                        "${summary.badgeCount} left · " +
                                        "${summary.runningCount} running"
                                else -> "Transfers done"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = ComposeColor.White
                        )
                        if (summary?.hasUnfinishedWork == true) {
                            Spacer(Modifier.height(10.dp))
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = {
                                    summary.overallProgress.coerceIn(0f, 1f)
                                },
                                color = ComposeColor.White,
                                trackColor = ComposeColor.White
                                    .copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Open Transfers",
                            style = MaterialTheme.typography.labelLarge,
                            color = ComposeColor.Black,
                            modifier = Modifier
                                .clip(androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp))
                                .background(ComposeColor.White)
                                .clickable { onOpenTransfers() }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("island-open-transfers")
                        )
                    }
                }
                if (transferSummary != null &&
                    (transferSummary.hasUnfinishedWork ||
                        transferSummary.completedHistoryCount > 0)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTransfers() }
                            .semantics {
                                contentDescription = "Open transfers"
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("island-transfers"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (transferSummary.hasUnfinishedWork) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = {
                                    transferSummary.overallProgress
                                        .coerceIn(0f, 1f)
                                },
                                color = ComposeColor.White,
                                trackColor = ComposeColor.White
                                    .copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${(transferSummary.overallProgress * 100).toInt()}% · " +
                                    "${transferSummary.badgeCount} left",
                                style = MaterialTheme.typography.labelMedium,
                                color = ComposeColor.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Transfers done",
                                tint = ComposeColor.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Transfers done",
                                style = MaterialTheme.typography.labelMedium,
                                color = ComposeColor.White
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Animated EQ bars; composed only while playing + visible. */
@Composable
private fun IslandEqBars() {
    val transition = rememberInfiniteTransition(label = "island-eq")
    Row(
        horizontalArrangement = androidx.compose.foundation.layout
            .Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("island-eq")
    ) {
        repeat(4) { index ->
            val height by transition.animateFloat(
                initialValue = 4f,
                targetValue = 14f,
                animationSpec = infiniteRepeatable(
                    animation = tween(280 + index * 90),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "eq-$index"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                    .background(ComposeColor.White)
            )
        }
    }
}

/**
 * vc270: the way back after the mini bar's (x) hid it — a small
 * pill above the nav pill, same stack spot the bar used. Playback
 * never stopped; tapping brings the bar back exactly as it was.
 */
@Composable
internal fun MiniPlayerShowPill(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    navVisible: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50.dp),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = miniPlayerBottomPadding(navVisible))
            .testTag("mini-player-show-pill")
    ) {
        Row(
            modifier = Modifier
                .clickable { controller.showMiniBar() }
                .semantics {
                    contentDescription = "Show mini player"
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Show player",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 8.dp),
                maxLines = 1
            )
        }
    }
}

/**
 * vc200 Item 8, vc238 stack: the persistent now-playing bar for a
 * parked track — title, play/pause, close (stop + release), and
 * (vc263, replacing vc257's volume row on Pranto's order) a
 * draggable seek row under them. It is
 * an OVERLAY above the permanent nav pill (8dp gap, 104dp tall,
 * same 12dp side margins as the pill), or at system-inset+12dp on
 * nav-hidden screens; the app content behind it never resizes, so
 * the nav pill cannot jump. Tapping the bar opens the full player
 * through TeleDriveApp's notification-destination seam
 * ("preview:<fileId>") and MediaPlayer reclaims the SAME parked
 * player (position and play state preserved).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MiniPlayerBar(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    navVisible: Boolean,
    onOpen: (String) -> Unit,
    playerStyle: String = ""
) {
    val parked = controller.parked ?: return
    // vc265 YTM-RS mini: glass bar, thin accent progress on its top
    // edge, 48dp cover (mobile.rs). Audio only; every other style
    // and parked video keep the bar exactly as before. The seek row,
    // previous/play/next/close and tap-to-open are unchanged.
    val ytmRsMini = playerStyle ==
        com.drdisagree.teledrive.presentation.preview.PlayerStyle.YTM_RS &&
        parked.isAudio
    // vc265 Metrolist style: the parked AUDIO bar becomes the
    // floating pill (circular cover with progress ring, filled
    // play circle); every other style and parked video keep the
    // exact bar below. Seek row and heights are shared; vc270
    // the pill carries the same (x) hide as every style — stop
    // is long-press on the title row, plus the notification.
    val metrolistMini = playerStyle == "METROLIST" && parked.isAudio
    // vc270: a parked VIDEO in the mini bar shows the video itself
    // playing (live PlayerView filling the bar behind its controls),
    // never a thumbnail on a tiny round icon. Same bar height, same
    // control places; only the cover circle goes away for video.
    val videoMiniPlayer = if (!parked.isAudio) {
        parked.player as? ExoPlayer
    } else {
        null
    }
    // vc270 crash fix: detach the mini surface BEFORE opening the
    // full player, so the full PlayerView never binds while this
    // one still owns the player's surface.
    var miniSurfaceBound by remember(parked) { mutableStateOf(true) }
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    // vc240: mini state — buffering spinner / error words, polled with
    // the play state (the parked player is an opaque handle here).
    var buffering by remember(parked) { mutableStateOf(parked.isBuffering()) }
    var playbackError by remember(parked) { mutableStateOf(parked.playbackError()) }
    // vc263: mini seek — the parked player's own position/duration,
    // polled with the rest. While scrubbing the row shows the
    // finger, not this poll (MiniSeekRow owns that state).
    var positionMs by remember(parked) {
        mutableLongStateOf(parked.currentPositionMs().coerceAtLeast(0L))
    }
    var durationMs by remember(parked) {
        mutableLongStateOf(parked.durationMs())
    }
    // vc265 speed rules: frame-budget states on the mini bar. Playing
    // polls position at the cheap browsing rate; paused reads position
    // once, then only a slow play-state check (so a notification
    // resume is noticed) — no position poll, and unchanged state
    // draws nothing. The floating VIDEO window below is a locked
    // path and keeps its own poll untouched.
    LaunchedEffect(parked, playing, buffering) {
        val budget = playerFrameBudget(
            visible = true,
            playing = playing,
            buffering = buffering,
            lyricWordFilling = false,
            miniBar = true
        )
        val pollMs = budget.positionPollMs
        if (pollMs == null) {
            positionMs = parked.currentPositionMs().coerceAtLeast(0L)
            durationMs = parked.durationMs()
            while (true) {
                playing = parked.isPlaying()
                buffering = parked.isBuffering()
                playbackError = parked.playbackError()
                kotlinx.coroutines.delay(budget.stateCheckMs ?: 1_000L)
            }
        }
        while (true) {
            playing = parked.isPlaying()
            buffering = parked.isBuffering()
            playbackError = parked.playbackError()
            positionMs = parked.currentPositionMs().coerceAtLeast(0L)
            durationMs = parked.durationMs()
            kotlinx.coroutines.delay(pollMs)
        }
    }
    Surface(
        color = if (ytmRsMini) {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(
            when {
                ytmRsMini -> 16.dp
                metrolistMini -> 50.dp
                else -> 36.dp
            }
        ),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                start = 12.dp,
                end = 12.dp,
                bottom = miniPlayerBottomPadding(navVisible)
            )
            .height(MiniPlayerHeight)
            .testTag("mini-player")
    ) {
        // vc263: two rows — the title/transport row (56dp; the
        // 48dp buttons keep their targets) on top, a 48dp seek
        // row under it (full touch target). At 360dp wide the
        // bar's inner width is ~304dp; the title and three 48dp
        // buttons already claim it, so an inline slider would
        // crush the title to nothing — seek gets its own row and
        // MiniPlayerHeight (104dp, unchanged) is the one constant
        // every inset/lift derives from.
        Box(modifier = Modifier.fillMaxSize()) {
        if (videoMiniPlayer != null && miniSurfaceBound) {
            AndroidView(
                factory = { viewContext ->
                    (android.view.LayoutInflater.from(viewContext).inflate(
                        com.drdisagree.teledrive.R.layout.player_view_texture,
                        null
                    ) as PlayerView).apply {
                        useController = false
                        player = videoMiniPlayer
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { view ->
                    if (view.player !== videoMiniPlayer) {
                        view.player = videoMiniPlayer
                    }
                },
                onRelease = { view -> if (view.player === videoMiniPlayer) view.player = null },
                modifier = Modifier.fillMaxSize()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(36.dp))
                    .background(ComposeColor.Black)
                    .testTag("mini-player-video-surface")
            )
            // Scrim so title/transport/seek stay readable over
            // bright frames, left-to-right and bottom-weighted.
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                ComposeColor.Black.copy(alpha = 0.72f),
                                ComposeColor.Black.copy(alpha = 0.25f),
                                ComposeColor.Black.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
        }
        Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MiniPlayerHeight - MiniPlayerSeekRowHeight)
                .padding(horizontal = if (metrolistMini) 8.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    // vc270: long-press stops in every style (the
                    // (x) now hides, so stop needs its own path
                    // beside the notification).
                    .combinedClickable(
                        onClick = {
                            miniSurfaceBound = false
                            onOpen(parked.fileId)
                        },
                        onLongClick = { controller.stopParked() }
                    ).semantics {
                        contentDescription =
                            "Open player. Long-press to stop"
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // vc265: the actual item, not a generic music note —
                // cover art for audio, thumbnail/poster for video,
                // through the same Coil thumbnail model the filmstrip
                // uses. The note/movie glyph stays only as the
                // placeholder behind a missing thumbnail.
                // Metrolist piece: circular cover with a progress
                // ring around it. The ring redraws only at the mini
                // browsing poll (500 ms) and is static while paused —
                // speed rules keep the expressive shape cheap.
                if (videoMiniPlayer == null) Box(
                    // Guardian visual: the box is the cover's own
                    // size — Metrolist's 52dp cover was clipped by
                    // construction inside a 48dp box.
                    modifier = Modifier.size(
                        when {
                            metrolistMini -> 52.dp
                            ytmRsMini -> 48.dp
                            else -> 48.dp
                        }
                    ),
                    contentAlignment = Alignment.Center
                ) {
                  Box(
                    modifier = Modifier
                        .size(
                            when {
                                metrolistMini -> 52.dp
                                ytmRsMini -> 48.dp
                                else -> 40.dp
                            }
                        )
                        .clip(
                            if (ytmRsMini) {
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(8.dp)
                            } else {
                                androidx.compose.foundation.shape.CircleShape
                            }
                        )
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                    contentAlignment = Alignment.Center
                  ) {
                    Icon(
                        imageVector = if (parked.isAudio) {
                            Icons.Filled.MusicNote
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    coil3.compose.AsyncImage(
                        model = com.drdisagree.teledrive.core.media
                            .ThumbnailModel(parked.fileId, 0L),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout
                            .ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (metrolistMini) {
                        // Cover progress ring (Metrolist mini pill).
                        val ringFraction = metrolistMiniRingFraction(
                            positionMs, durationMs
                        )
                        val ringColor = MaterialTheme.colorScheme.primary
                        val ringTrack = MaterialTheme.colorScheme
                            .onSurface.copy(alpha = 0.25f)
                        androidx.compose.foundation.Canvas(
                            modifier = Modifier.fillMaxSize()
                                .testTag("metrolist-mini-ring")
                        ) {
                            val stroke = 3.dp.toPx()
                            val inset = stroke / 2f
                            drawArc(
                                color = ringTrack,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = androidx.compose.ui.geometry
                                    .Offset(inset, inset),
                                size = androidx.compose.ui.geometry.Size(
                                    size.width - stroke,
                                    size.height - stroke
                                ),
                                style = androidx.compose.ui.graphics
                                    .drawscope.Stroke(stroke)
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * ringFraction,
                                useCenter = false,
                                topLeft = androidx.compose.ui.geometry
                                    .Offset(inset, inset),
                                size = androidx.compose.ui.geometry.Size(
                                    size.width - stroke,
                                    size.height - stroke
                                ),
                                style = androidx.compose.ui.graphics
                                    .drawscope.Stroke(
                                        stroke,
                                        cap = androidx.compose.ui.graphics
                                            .StrokeCap.Round
                                    )
                            )
                        }
                    }
                    if (miniShowsLoading(buffering, playbackError)) {
                        InlineLoading(
                            stage = LoadingStage.BUFFERING,
                            name = if (playbackError != null) {
                                stringResource(
                                    Res.string.player_playback_failed
                                )
                            } else {
                                null
                            }
                        )
                    }
                  }
                  // Guardian visual: ONE ring only. Metrolist draws
                  // its own inside the cover; YTM-RS has a square
                  // cover + top-edge progress. The outer ring is
                  // the default style's alone.
                  if (!metrolistMini && !ytmRsMini) {
                  val ringColor = MaterialTheme.colorScheme.primary
                  val ringTrack =
                      MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                  val ringFraction =
                      miniProgressFraction(positionMs, durationMs)
                  androidx.compose.foundation.Canvas(
                      modifier = Modifier
                          .fillMaxSize()
                          .testTag("mini-player-progress-ring")
                  ) {
                      val stroke = 3.dp.toPx()
                      val inset = stroke / 2f
                      drawArc(
                          color = ringTrack,
                          startAngle = -90f,
                          sweepAngle = 360f,
                          useCenter = false,
                          topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                          size = androidx.compose.ui.geometry.Size(
                              size.width - stroke, size.height - stroke
                          ),
                          style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
                      )
                      drawArc(
                          color = ringColor,
                          startAngle = -90f,
                          sweepAngle = miniProgressRingSweepDegrees(ringFraction),
                          useCenter = false,
                          topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                          size = androidx.compose.ui.geometry.Size(
                              size.width - stroke, size.height - stroke
                          ),
                          style = androidx.compose.ui.graphics.drawscope.Stroke(
                              width = stroke,
                              cap = androidx.compose.ui.graphics.StrokeCap.Round
                          )
                      )
                  }
                  }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    // Guardian visual: two title lines + label must
                    // fit the fixed 56dp row without clipping or
                    // touching the transport buttons (the title
                    // column is weighted, buttons keep their size).
                    Text(
                        text = parked.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            lineHeight = 18.sp
                        ),
                        color = if (videoMiniPlayer != null) {
                            ComposeColor.White
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = MINI_TITLE_MAX_LINES,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (parked.isAudio) "Audio" else "Video",
                        style = MaterialTheme.typography.labelSmall.copy(
                            lineHeight = 14.sp
                        ),
                        color = if (videoMiniPlayer != null) {
                            ComposeColor.White.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }
            // vc238 item 12: Previous for the parked track. vc260
            // slice D: a parked track now has its queue — Previous
            // goes through the controller advance (restart past 3 s,
            // previous file at/under it); with no queue handler it
            // is the shared seam's restart branch, as before.
            IconButton(
                onClick = {
                    val result = controller.requestPrevious()
                    if (result ==
                        com.drdisagree.teledrive.presentation.preview
                            .AdvanceRequestResult.NO_HANDLER ||
                        result ==
                        com.drdisagree.teledrive.presentation.preview
                            .AdvanceRequestResult.IGNORED
                    ) {
                        parked.restart()
                    }
                    playing = parked.isPlaying()
                },
                modifier = Modifier.testTag("mini-player-prev")
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(Res.string.preview_previous),
                    tint = if (videoMiniPlayer != null) {
                        ComposeColor.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            IconButton(
                onClick = {
                    if (playbackError != null) {
                        parked.retry()
                        playbackError = null
                        buffering = true
                    } else if (parked.isPlaying()) parked.pause() else parked.play()
                    playing = parked.isPlaying()
                }
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playing) Res.string.player_pause else Res.string.player_play
                    ),
                    tint = if (videoMiniPlayer != null) {
                        ComposeColor.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            // vc265: Next — missing in vc263 (previous/pause/close
            // only). Same controller advance the notification and
            // background engine use, so identity follows the queue.
            IconButton(
                onClick = {
                    controller.requestNext()
                    playing = parked.isPlaying()
                },
                modifier = Modifier.testTag("mini-player-next")
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = stringResource(Res.string.preview_next),
                    tint = if (videoMiniPlayer != null) {
                        ComposeColor.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            // vc270: the (x) hides the mini bar in EVERY style
            // (Metrolist had none) and playback continues; the
            // Show pill brings it back. Stop is long-press on
            // the title row / the notification.
            IconButton(
                onClick = { controller.hideMiniBar() },
                modifier = Modifier.testTag("mini-player-hide")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Hide mini player",
                    tint = if (videoMiniPlayer != null) {
                        ComposeColor.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
        // vc263 seek row: outside the title row's clickable so a
        // drag can never open the full player (the slider consumes
        // its own gesture). Same parked player the full player
        // drives — reclaim keeps the seeked position; lyrics and
        // queue follow the player, untouched here.
        MiniSeekRow(
            positionMs = positionMs,
            rawDurationMs = durationMs,
            onSeekTo = { target -> parked.seekToMs(target) },
            resetKey = parked,
            testTag = "mini-player-seek",
            contentColor = if (videoMiniPlayer != null) {
                ComposeColor.White
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            mutedColor = if (videoMiniPlayer != null) {
                ComposeColor.White.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        }
        if (ytmRsMini) {
            // Thin accent progress line on the bar's top edge.
            val fraction = if (durationMs > 0L) {
                (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            } else {
                0f
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth(fraction)
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.primary)
                    .testTag("mini-player-ytmrs-progress")
            )
        }
        }
    }
}

/**
 * vc235 Arc floating player, vc238 resizable + both themes: a
 * parked VIDEO (Arc or stock) floats as a window over the app when
 * the Floating window switch and Background Play are both ON and
 * the user backs out of the player. Pinch resizes (40-92% of
 * screen width, height capped near 60%; vc241: never below the
 * width its own controls need, so buttons cannot overlap at
 * pinch-minimum), drag moves it (clamped fully on-screen, below
 * the status bar, clear of the side gesture strip, bottom above
 * the nav clearance), double-tap toggles default<->large.
 * Aspect comes from the actual video size (16:9 until known).
 * vc263: a seek row (position, draggable slider, duration) sits
 * under the picture — the window grows by it, so it never covers
 * the centre/corner controls; scrubbing seeks through the parked
 * seam only, the loading/streaming path is untouched.
 * Size/spot live on the controller, so they survive
 * park -> expand -> Back and reset on close / app restart. Corner
 * buttons (expand, close, -5s/+5s) and the centre play/pause keep
 * their clicks: gestures live on the video surface layer under the
 * buttons. System PiP on Home is a separate path, unchanged.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun FloatingVideoPlayer(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    parked: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController.ParkedPlayback,
    player: ExoPlayer,
    onOpen: (String) -> Unit
) {
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    var buffering by remember(parked) { mutableStateOf(parked.isBuffering()) }
    var playbackError by remember(parked) { mutableStateOf(parked.playbackError()) }
    // vc263: seek row state, polled with the rest.
    var positionMs by remember(parked) {
        mutableLongStateOf(parked.currentPositionMs().coerceAtLeast(0L))
    }
    var durationMs by remember(parked) {
        mutableLongStateOf(parked.durationMs())
    }
    LaunchedEffect(parked) {
        while (true) {
            playing = parked.isPlaying()
            buffering = parked.isBuffering()
            playbackError = parked.playbackError()
            positionMs = parked.currentPositionMs().coerceAtLeast(0L)
            durationMs = parked.durationMs()
            kotlinx.coroutines.delay(500L)
        }
    }
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    // vc270 crash fix: detach before expand (see MiniPlayerBar).
    var floatingSurfaceBound by remember(parked) { mutableStateOf(true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val aspect = FloatingWindowLayout.aspectOrFallback(
        videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio
    )
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidthDp = maxWidth.value
        val screenHeightDp = maxHeight.value
        val statusInsetDp = WindowInsets.statusBars
            .asPaddingValues().calculateTopPadding().value
        val navInsets = WindowInsets.navigationBars.asPaddingValues()
        val navInsetDp = navInsets.calculateBottomPadding().value
        // vc241: landscape gesture strip sits on a side edge; the
        // window (and its corner buttons) must stay clear of it.
        // Physical left/right: the window offset is physical, so
        // start/end (which swap in RTL) would guard the wrong edge.
        val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val navLeftInsetDp = navInsets.calculateLeftPadding(layoutDirection).value
        val navRightInsetDp = navInsets.calculateRightPadding(layoutDirection).value

        val targetFraction = controller.floatingWidthFraction
            ?.let {
                FloatingWindowLayout.clampWidthFraction(
                    it, screenWidthDp, screenHeightDp, aspect
                )
            }
            ?: FloatingWindowLayout.defaultWidthFraction(
                screenWidthDp, screenHeightDp, aspect
            )
        // Animated only for double-tap; pinch/drag snap. The
        // controller holds the settled target fraction.
        // Synchronous state, not Animatable.snapTo in a launched
        // coroutine: pinch steps must land in the same frame they
        // are read back for the next step, or zoom accumulates
        // against a stale fraction (vc238 CI pinch proof).
        var displayFractionState by remember(parked) {
            mutableFloatStateOf(targetFraction)
        }
        var animCentre by remember {
            mutableStateOf<Pair<Float, Float>?>(null)
        }
        // Checker fix: the double-tap Animatable job is owned and
        // cancelled by pinch / a second double-tap / rotate, instead
        // of fighting displayFractionState to its stale target.
        var animJob by remember { mutableStateOf<Job?>(null) }
        var lastCentreTapMs by remember { mutableStateOf(0L) }
        // Checker fix: re-clamp the DISPLAYED fraction on every
        // composition from the live screen size + aspect, so rotate /
        // aspect / window-size changes can never leave the window
        // wider/taller than the caps. The raw state (and the
        // controller's remembered fraction) is preserved, so rotating
        // back restores the chosen size.
        val displayFraction = FloatingWindowLayout.clampWidthFraction(
            displayFractionState, screenWidthDp, screenHeightDp, aspect
        )
        LaunchedEffect(screenWidthDp, screenHeightDp, aspect) {
            animJob?.cancel()
            animJob = null
            animCentre = null
        }
        val windowWidthDp = displayFraction * screenWidthDp
        val windowHeightDp = FloatingWindowLayout
            .windowHeightFor(windowWidthDp, aspect)

        val settledPosition = if (
            controller.floatingXDp != null && controller.floatingYDp != null
        ) {
            FloatingWindowLayout.clampPosition(
                x = controller.floatingXDp!!,
                y = controller.floatingYDp!!,
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                windowWidthDp = windowWidthDp,
                windowHeightDp = windowHeightDp,
                statusInsetDp = statusInsetDp,
                navInsetDp = navInsetDp,
                navLeftInsetDp = navLeftInsetDp,
                navRightInsetDp = navRightInsetDp
            )
        } else {
            FloatingWindowLayout.defaultPosition(
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                windowWidthDp = windowWidthDp,
                windowHeightDp = windowHeightDp,
                statusInsetDp = statusInsetDp,
                navInsetDp = navInsetDp,
                navLeftInsetDp = navLeftInsetDp,
                navRightInsetDp = navRightInsetDp
            )
        }
        // While a double-tap animation runs, keep the window centre
        // fixed so it grows/shrinks in place.
        val position = animCentre?.let { (centreX, centreY) ->
            FloatingWindowLayout.clampPosition(
                x = centreX - windowWidthDp / 2f,
                y = centreY - windowHeightDp / 2f,
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                windowWidthDp = windowWidthDp,
                windowHeightDp = windowHeightDp,
                statusInsetDp = statusInsetDp,
                navInsetDp = navInsetDp,
                navLeftInsetDp = navLeftInsetDp,
                navRightInsetDp = navRightInsetDp
            )
        } ?: settledPosition
        // Gesture detectors are keyed on the parked playback, not on
        // position (restarting mid-drag would drop the gesture), so
        // they read the live position/size through updated state.
        val currentPosition by rememberUpdatedState(position)
        val currentWindowWidthDp by rememberUpdatedState(windowWidthDp)
        val currentWindowHeightDp by rememberUpdatedState(windowHeightDp)
        val currentDisplayFraction by rememberUpdatedState(displayFraction)

        // One double-tap size toggle for the whole window, centre
        // included (checker decision: double-tap anywhere resizes;
        // centre single tap stays play/pause).
        fun toggleFloatingSize() {
            animJob?.cancel()
            val target = FloatingWindowLayout.doubleTapTarget(
                currentFraction = currentDisplayFraction,
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                aspect = aspect
            )
            val centreX = currentPosition.x + currentWindowWidthDp / 2f
            val centreY = currentPosition.y + currentWindowHeightDp / 2f
            animCentre = centreX to centreY
            controller.floatingWidthFraction = target
            val targetWidth = target * screenWidthDp
            val targetHeight = FloatingWindowLayout
                .windowHeightFor(targetWidth, aspect)
            val targetPosition = FloatingWindowLayout
                .clampPosition(
                    x = centreX - targetWidth / 2f,
                    y = centreY - targetHeight / 2f,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    windowWidthDp = targetWidth,
                    windowHeightDp = targetHeight,
                    statusInsetDp = statusInsetDp,
                    navInsetDp = navInsetDp,
                    navLeftInsetDp = navLeftInsetDp,
                    navRightInsetDp = navRightInsetDp
                )
            controller.floatingXDp = targetPosition.x
            controller.floatingYDp = targetPosition.y
            animJob = scope.launch {
                Animatable(currentDisplayFraction).animateTo(
                    target,
                    tween(300)
                ) { displayFractionState = value }
                animCentre = null
                animJob = null
            }
        }
        fun toggleFloatingPlay() {
            if (parked.isPlaying()) parked.pause() else parked.play()
            playing = parked.isPlaying()
        }

        Column(
            modifier = Modifier
                .offset(x = position.x.dp, y = position.y.dp)
                .width(windowWidthDp.dp)
                .height(windowHeightDp.dp)
                .shadow(12.dp, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .background(ComposeColor.Black)
                .testTag("arc-floating-player")
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
        ) {
            if (floatingSurfaceBound) AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        this.player = player
                    }
                },
                update = { playerView ->
                    if (playerView.player !== player) playerView.player = player
                },
                onRelease = { playerView -> if (playerView.player === player) playerView.player = null },
                modifier = Modifier.fillMaxSize()
            )
            // Gradient scrims so the corner buttons stay readable
            // over bright frames.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 4.5f)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                ComposeColor.Black.copy(alpha = 0.55f),
                                ComposeColor.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 4.5f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                ComposeColor.Transparent,
                                ComposeColor.Black.copy(alpha = 0.55f)
                            )
                        )
                    )
            )
            // Gesture layer over the video, under the buttons:
            // pinch + drag (transform) and double-tap size toggle.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(parked, aspect, screenWidthDp, screenHeightDp) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            animJob?.cancel()
                            animJob = null
                            animCentre = null
                            val result = FloatingWindowLayout.pinch(
                                currentFraction = currentDisplayFraction,
                                currentX = currentPosition.x,
                                currentY = currentPosition.y,
                                centroidX = currentPosition.x +
                                    with(density) { centroid.x.toDp().value },
                                centroidY = currentPosition.y +
                                    with(density) { centroid.y.toDp().value },
                                zoom = zoom,
                                panX = with(density) { pan.x.toDp().value },
                                panY = with(density) { pan.y.toDp().value },
                                screenWidthDp = screenWidthDp,
                                screenHeightDp = screenHeightDp,
                                aspect = aspect,
                                statusInsetDp = statusInsetDp,
                                navInsetDp = navInsetDp,
                                navLeftInsetDp = navLeftInsetDp,
                                navRightInsetDp = navRightInsetDp
                            )
                            controller.floatingWidthFraction = result.widthFraction
                            controller.floatingXDp = result.x
                            controller.floatingYDp = result.y
                            displayFractionState = result.widthFraction
                        }
                    }
                    .pointerInput(parked, aspect, screenWidthDp, screenHeightDp) {
                        detectTapGestures(
                            onDoubleTap = { toggleFloatingSize() }
                        )
                    }
                    .testTag("floating-window-surface")
            )
            IconButton(
                onClick = {
                    floatingSurfaceBound = false
                    onOpen(parked.fileId)
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(FloatingWindowLayout.CORNER_BUTTON_DP.dp)
                    .testTag("arc-floating-expand")
            ) {
                Icon(
                    imageVector = Icons.Filled.Fullscreen,
                    contentDescription = stringResource(Res.string.common_expand),
                    tint = ComposeColor.White
                )
            }
            IconButton(
                onClick = { controller.stopParked() },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(FloatingWindowLayout.CORNER_BUTTON_DP.dp)
                    .testTag("arc-floating-close")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(
                        Res.string.player_stop_background_playback
                    ),
                    tint = ComposeColor.White
                )
            }
            IconButton(
                onClick = {
                    player.seekTo((player.currentPosition - 5_000L).coerceAtLeast(0L))
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(FloatingWindowLayout.CORNER_BUTTON_DP.dp)
                    .testTag("arc-floating-back5")
            ) {
                Icon(
                    imageVector = Icons.Filled.Replay5,
                    contentDescription = "Back 5 seconds",
                    tint = ComposeColor.White
                )
            }
            // vc238 item 12: Previous for the parked video - the shared
            // seam's restart branch, beside the -5 s corner button.
            IconButton(
                onClick = {
                    parked.restart()
                    playing = parked.isPlaying()
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = FloatingWindowLayout.PREVIOUS_OFFSET_DP.dp)
                    .size(FloatingWindowLayout.CORNER_BUTTON_DP.dp)
                    .testTag("arc-floating-prev")
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(Res.string.preview_previous),
                    tint = ComposeColor.White
                )
            }
            IconButton(
                onClick = { player.seekTo(player.currentPosition + 5_000L) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(FloatingWindowLayout.CORNER_BUTTON_DP.dp)
                    .testTag("arc-floating-fwd5")
            ) {
                Icon(
                    imageVector = Icons.Filled.Forward5,
                    contentDescription = "Forward 5 seconds",
                    tint = ComposeColor.White
                )
            }
            // vc240: floating buffering/error sign, centre, tap-through
            // (the centre play button below composes after it).
            if (miniShowsLoading(buffering, playbackError)) {
                BufferingPill(
                    error = playbackError?.let {
                        stringResource(Res.string.player_playback_failed)
                    },
                    onRetry = if (playbackError != null) {
                        {
                            parked.retry()
                            playbackError = null
                            buffering = true
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            IconButton(
                onClick = {
                    // Checker decision: centre double-tap resizes
                    // like everywhere else; centre single tap is
                    // play/pause, instantly (no double-tap wait).
                    // The second tap undoes the first tap's toggle,
                    // so play state is unchanged by a resize.
                    val now = System.currentTimeMillis()
                    if (now - lastCentreTapMs < 350L) {
                        lastCentreTapMs = 0L
                        toggleFloatingPlay()
                        toggleFloatingSize()
                    } else {
                        lastCentreTapMs = now
                        toggleFloatingPlay()
                    }
                },
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(FloatingWindowLayout.CENTRE_BUTTON_DP.dp)
                    .testTag("arc-floating-play")
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playing) Res.string.player_pause else Res.string.player_play
                    ),
                    tint = ComposeColor.White,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        // vc263 seek row under the picture: white-on-black like the
        // corner buttons, outside the gesture layer so pinch/drag/
        // double-tap on the video are untouched.
        MiniSeekRow(
            positionMs = positionMs,
            rawDurationMs = durationMs,
            onSeekTo = { target -> parked.seekToMs(target) },
            resetKey = parked,
            testTag = "floating-player-seek",
            contentColor = ComposeColor.White,
            mutedColor = ComposeColor.White.copy(alpha = 0.75f),
            accentColor = ComposeColor.White,
            // Pinch-minimum window is 212dp wide; the slider keeps
            // every spare dp.
            horizontalPaddingDp = 8
        )
        }
    }
}
