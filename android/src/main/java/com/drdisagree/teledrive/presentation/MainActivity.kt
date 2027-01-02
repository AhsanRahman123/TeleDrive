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
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.IslandClearanceState
import com.drdisagree.teledrive.presentation.navigation.LocalIslandClearance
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
import com.drdisagree.teledrive.presentation.island.IslandAppearance
import com.drdisagree.teledrive.presentation.island.islandColors
import com.drdisagree.teledrive.presentation.island.IslandPresence
import com.drdisagree.teledrive.presentation.island.IslandPresenceInput
import com.drdisagree.teledrive.presentation.island.IslandPresenceSurface
import com.drdisagree.teledrive.presentation.island.islandAutoPopTriggered
import com.drdisagree.teledrive.presentation.island.resolveIslandPresence
import com.drdisagree.teledrive.presentation.transfers.IslandOverlayPresence
import com.drdisagree.teledrive.presentation.island.islandFileDisplayName
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.island.IslandActivity
import com.drdisagree.teledrive.presentation.island.IslandActivityKind
import com.drdisagree.teledrive.presentation.island.islandSwipePage
import com.drdisagree.teledrive.presentation.island.IslandSwipeAction
import com.drdisagree.teledrive.presentation.island.IslandSwipeZone
import com.drdisagree.teledrive.presentation.island.IslandTrackSwipeOwnership
import com.drdisagree.teledrive.presentation.island.islandSwipeAction
import com.drdisagree.teledrive.presentation.island.islandVideoBoxDp
import com.drdisagree.teledrive.presentation.island.resolveIsland
import com.drdisagree.teledrive.presentation.island.IslandColorPickerPanel
import com.drdisagree.teledrive.presentation.island.IslandExpansion
import com.drdisagree.teledrive.presentation.island.IslandHiddenDot
import com.drdisagree.teledrive.presentation.island.IslandIdleClock
import com.drdisagree.teledrive.presentation.island.IslandSliderOwnership
import com.drdisagree.teledrive.presentation.island.islandAutoCollapseReadout
import com.drdisagree.teledrive.presentation.island.islandCardMetrics
import com.drdisagree.teledrive.presentation.island.islandEllipsizeWords
import com.drdisagree.teledrive.presentation.island.islandReadableTextOn
import com.drdisagree.teledrive.presentation.island.islandSliderReadout
import com.drdisagree.teledrive.presentation.island.islandSurfaceAlpha
import com.drdisagree.teledrive.presentation.island.islandFrostHighlightAlpha
import com.drdisagree.teledrive.presentation.island.IslandDragAnchor
import com.drdisagree.teledrive.presentation.island.IslandDragBounds
import com.drdisagree.teledrive.presentation.island.IslandMoveDragOwnership
import com.drdisagree.teledrive.presentation.island.islandDragAnchorFor
import com.drdisagree.teledrive.presentation.island.islandDragClampAnchor
import com.drdisagree.teledrive.presentation.island.islandDragPositionFor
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
import kotlinx.coroutines.coroutineScope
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
                    // vc271: the top island is THE parked surface
                    // for audio AND video in every style. vc270
                    // left parked video in the floating window
                    // whenever that switch was on (the default),
                    // so live video in the island never arrived
                    // on the phone. The two switches keep their
                    // meaning as island switches: audioMiniBar
                    // governs the audio island, floatingWindow
                    // governs the video island (Settings labels
                    // say so). FloatingVideoPlayer stays in code
                    // for restore; nothing routes to it now.
                    val parkedSurfaceNow = parkedPlayback?.let { parked ->
                        parkedSurface(
                            isAudio = parked.isAudio,
                            videoFloatingOn = appPrefs.floatingWindow,
                            audioMiniBarOn = appPrefs.audioMiniBar
                        )
                    }
                    val islandSettings by IslandSettingsStore.settings
                        .collectAsStateWithLifecycle()
                    val islandContext =
                        androidx.compose.ui.platform.LocalContext.current
                    LaunchedEffect(Unit) {
                        IslandSettingsStore.load(islandContext)
                    }
                    val islandLandscape =
                        androidx.compose.ui.platform.LocalConfiguration
                            .current.orientation ==
                            Configuration.ORIENTATION_LANDSCAPE
                    // vc275 (Notes 40+44): hideInLandscape and the
                    // activity toggles govern auto surfaces, never
                    // dot existence. The dot is always there in
                    // the main UI (post-onboarding), landscape
                    // included; latest explicit order wins over
                    // the older toggle.
                    val islandHiddenBySetting = false
                    @Suppress("UNUSED_EXPRESSION") islandLandscape
                    val miniVisible = parkedSurfaceNow == ParkedSurface.MINI_BAR &&
                        islandSettings.mediaActivityEnabled &&
                        !backgroundPlaybackController.miniBarHidden &&
                        backgroundPlaybackController.miniPlayerVisible(
                            toggleOn = appPrefs.backgroundPlayback
                        )
                    // vc270: the (x) hid the island; playback
                    // continues and this pill is the clear way back.
                    val miniShowPillVisible = parkedSurfaceNow == ParkedSurface.MINI_BAR &&
                        backgroundPlaybackController.miniBarHidden &&
                        backgroundPlaybackController.miniPlayerVisible(
                            toggleOn = appPrefs.backgroundPlayback
                        )
                    // vc271: ONE presence owner. vc270 had three
                    // writers fighting over MiniPlayerPresence
                    // (this LaunchedEffect, TransferIsland's
                    // DisposableEffect, onDispose) — the transfer
                    // widget and the content top padding key off
                    // it, so the fight read as flicker/ghost and
                    // the widget could return over the island.
                    // Transfer visibility is reported up; only
                    // this effect writes presence.
                    var transferIslandVisible by remember {
                        mutableStateOf(false)
                    }
                    // vc273 extra 10: island knows when he is
                    // already on Transfers (reported by
                    // TeleDriveApp route changes) so it never
                    // offers a dead "Open Transfers".
                    var islandOnTransfers by remember {
                        mutableStateOf(false)
                    }
                    // vc271 guardian fix: hidden-in-landscape
                    // reserves NOTHING and publishes no
                    // presence (the old code left the shared
                    // 54dp padding behind).
                    // vc275: MiniPlayerPresence keeps its exact
                    // meaning (pill/card showing, NOT dot) for
                    // bottom lift; IslandOverlayPresence means
                    // the host is composed (always post-
                    // onboarding) and suppresses the old bubble.
                    val islandPresent = miniVisible ||
                        transferIslandVisible
                    LaunchedEffect(islandPresent) {
                        MiniPlayerPresence.setVisible(islandPresent)
                    }
                    val islandHostPresent = appPrefs.onboardingComplete
                    LaunchedEffect(islandHostPresent) {
                        IslandOverlayPresence
                            .setVisible(islandHostPresent)
                    }
                    DisposableEffect(Unit) {
                        onDispose {
                            MiniPlayerPresence.setVisible(false)
                            IslandOverlayPresence.setVisible(false)
                        }
                    }
                    // Guardian fix: real hidden/done state
                    // reported by TransferIsland, never
                    // hardcoded false into the resolver.
                    var transferHiddenToDot by remember {
                        mutableStateOf(false)
                    }
                    var transferDoneFlash by remember {
                        mutableStateOf(false)
                    }
                    val islandPresence = resolveIslandPresence(
                        IslandPresenceInput(
                            mediaPillVisible = miniVisible,
                            mediaHiddenToDot = miniShowPillVisible,
                            transferLive = transferIslandVisible,
                            transferDoneFlash = transferDoneFlash,
                            userHidToDot = transferHiddenToDot,
                            lastHiddenSurface = when {
                                miniShowPillVisible ->
                                    IslandPresenceSurface.MEDIA
                                transferHiddenToDot ||
                                    transferIslandVisible ->
                                    IslandPresenceSurface.TRANSFERS
                                else -> null
                            },
                            fullPlayerOpen =
                                backgroundPlaybackController
                                    .fullPlayerFileId != null
                        )
                    )
                    // vc271 slice 3 + guardian fix: RESERVED
                    // SPACE, one owner (this shell). The shared
                    // TeleDriveApp 54dp padding is gone.
                    IslandReservedShell(
                        islandPresent = islandPresent,
                        hidden = islandHiddenBySetting,
                        verticalOffsetDp =
                            islandSettings.verticalOffsetDp,
                        dampingRatio = islandSettings.dampingRatio,
                        stiffness = islandSettings.stiffness,
                        island = {
                                // vc275: total branch selection.
                                // Exactly one of media pill/card,
                                // transfer pill/card, red dot —
                                // the transfer host is ALWAYS
                                // composed when media is not, so
                                // its summary collection can never
                                // be gated by its own visibility
                                // (the Note 44 circular gate).
                                if (!appPrefs.onboardingComplete) {
                                    // Named exception: no dot on
                                    // onboarding/login.
                                } else if (
                                    islandPresence.presence !=
                                        IslandPresence.MEDIA ||
                                    parkedPlayback == null
                                ) {
                                    TransferIslandWithSummary(
                                        isOnTransfers =
                                            islandOnTransfers,
                                        onOpenTransfers = {
                                            destination.value =
                                                AppNotifications
                                                    .DESTINATION_TRANSFERS
                                        },
                                        onVisibleChange = { visible ->
                                            transferIslandVisible = visible
                                        },
                                        onHiddenChange = { hidden ->
                                            transferHiddenToDot = hidden
                                        },
                                        onDoneFlashChange = { flash ->
                                            transferDoneFlash = flash
                                        },
                                        mediaHiddenToDot =
                                            miniShowPillVisible,
                                        onShowMedia = {
                                            backgroundPlaybackController
                                                .showMiniBar()
                                        }
                                    )
                                } else {
                                    IslandPlayerWithTransfers(
                                        isOnTransfers =
                                            islandOnTransfers,
                                        controller =
                                            backgroundPlaybackController,
                                        playerStyle = appPrefs.playerStyle,
                                        onOpenTransfers = {
                                            destination.value =
                                                AppNotifications
                                                    .DESTINATION_TRANSFERS
                                        },
                                        onOpen = { fileId ->
                                            destination.value =
                                                com.drdisagree.teledrive
                                                    .core.common
                                                    .NotificationDestinations
                                                    .preview(fileId)
                                        }
                                    )
                                }
                        },
                        content = {
                            TeleDriveApp(
                                onTransfersRouteChanged = { on ->
                                    islandOnTransfers = on
                                },
                                pendingShare = pendingShare,
                                notificationDestination =
                                    destination
                                        .collectAsStateWithLifecycle()
                                        .value,
                                onDestinationHandled = {
                                    destination.value = null
                                },
                                miniPlayerVisible = false,
                                miniPlayer = { }
                            )
                        }
                    )
                }
            }
            }
        }
    }
}



/**
 * vc277 DRAG (Notes 42/62/44/45): move-drag controller the
 * shell provides to the dot / pill / card handle. One owner
 * for the live anchor; the shell clamps and persists.
 */
internal class IslandDragController {
    var dragging by mutableStateOf(false)
        private set
    internal var onDelta: ((Float, Float) -> Unit)? = null
    internal var onFinish: (() -> Unit)? = null
    internal var onCancel: (() -> Unit)? = null

    fun begin() {
        if (dragging) return
        dragging = true
        IslandMoveDragOwnership.moveStart()
    }

    fun dragBy(deltaX: Float, deltaY: Float) {
        if (dragging) onDelta?.invoke(deltaX, deltaY)
    }

    fun finish() {
        if (!dragging) return
        dragging = false
        IslandMoveDragOwnership.moveEnd()
        onFinish?.invoke()
    }

    /** vc277 integrator: gesture was a swipe-up hide, not a
     * move — drop the live anchor, persist nothing. */
    fun cancel() {
        if (!dragging) return
        dragging = false
        IslandMoveDragOwnership.moveEnd()
        onCancel?.invoke()
    }
}

internal val LocalIslandDragController =
    compositionLocalOf<IslandDragController?> { null }

/**
 * vc277 DRAG: move the island by dragging its background.
 * Direct (dot, card handle/header): tap still taps, drag
 * past touch slop moves and cancels the tap — the proven
 * islandGestures pairing. Long-press (pill): tap and the
 * swipe map keep working; a held pill picks up with a
 * haptic and then follows the finger, so drag never fights
 * sliders, swipes or taps inside the island. No clickable
 * here, so no rectangular tap highlight ever; pressed tint
 * stays with each surface's own clipped shape.
 */
@Composable
private fun Modifier.islandMoveDrag(
    longPress: Boolean = false,
    onTap: (() -> Unit)? = null,
    onPickup: () -> Unit = {},
    onSwipeUp: (() -> Unit)? = null
): Modifier {
    val controller = LocalIslandDragController.current
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnPickup by rememberUpdatedState(onPickup)
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)
    // vc277 integrator: outside the shell there is no drag
    // controller, but tap (dot, handle) and swipe-up hide
    // (card header, vc272) must still work — the drag slice
    // removed their clickable/islandGestures, so returning
    // `this` left them dead on every non-shell surface.
    if (controller == null) {
        if (longPress || (onTap == null && onSwipeUp == null)) {
            return this
        }
        return pointerInput(Unit) {
            coroutineScope {
                if (currentOnTap != null) {
                    launch {
                        detectTapGestures(
                            onTap = { currentOnTap?.invoke() }
                        )
                    }
                }
                if (currentOnSwipeUp != null) {
                    launch {
                        var totalX = 0f
                        var totalY = 0f
                        var startMs = 0L
                        detectDragGestures(
                            onDragStart = {
                                totalX = 0f; totalY = 0f
                                startMs = System
                                    .currentTimeMillis()
                            },
                            onDragEnd = {
                                if (islandSwipeUpHide(
                                        totalX, totalY,
                                        System.currentTimeMillis() -
                                            startMs
                                    )
                                ) {
                                    currentOnSwipeUp?.invoke()
                                }
                            },
                            onDragCancel = {}
                        ) { change, amount ->
                            change.consume()
                            totalX += amount.x
                            totalY += amount.y
                        }
                    }
                }
            }
        }
    }
    return pointerInput(controller, longPress) {
        if (longPress) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    controller.begin()
                    currentOnPickup()
                },
                onDragEnd = { controller.finish() },
                onDragCancel = { controller.finish() }
            ) { change, amount ->
                change.consume()
                controller.dragBy(amount.x, amount.y)
            }
        } else {
            coroutineScope {
                if (currentOnTap != null) {
                    launch {
                        detectTapGestures(
                            onTap = { currentOnTap?.invoke() }
                        )
                    }
                }
                launch {
                    var totalX = 0f
                    var totalY = 0f
                    var startMs = 0L
                    detectDragGestures(
                        onDragStart = {
                            totalX = 0f; totalY = 0f
                            startMs = System.currentTimeMillis()
                            controller.begin()
                            currentOnPickup()
                        },
                        onDragEnd = {
                            // vc277 integrator: a quick
                            // swipe up on the card header is
                            // the vc272 hide gesture, never a
                            // move; a deliberate drag moves.
                            if (currentOnSwipeUp != null &&
                                islandSwipeUpHide(
                                    totalX, totalY,
                                    System.currentTimeMillis() -
                                        startMs
                                )
                            ) {
                                controller.cancel()
                                currentOnSwipeUp?.invoke()
                            } else {
                                controller.finish()
                            }
                        },
                        onDragCancel = { controller.finish() }
                    ) { change, amount ->
                        change.consume()
                        totalX += amount.x
                        totalY += amount.y
                        controller.dragBy(amount.x, amount.y)
                    }
                }
            }
        }
    }
}

/** Quick, mostly-vertical upward flick = hide (vc272). */
private fun islandSwipeUpHide(
    totalX: Float,
    totalY: Float,
    elapsedMs: Long
): Boolean = totalY < -60f &&
    kotlin.math.abs(totalY) > kotlin.math.abs(totalX) * 1.6f &&
    elapsedMs < 400L

/**
 * vc271 guardian fix: THE one reserved-space owner. Island in
 * layout flow above the app; status bar AND display cutout
 * (portrait top notch, landscape side notch) insets both
 * honoured; hidden (hide-in-landscape) reserves zero and
 * composes no island; idle reserves zero. TeleDriveApp adds
 * no island padding of its own anymore.
 */
@Composable
internal fun IslandReservedShell(
    islandPresent: Boolean,
    hidden: Boolean,
    verticalOffsetDp: Float,
    dampingRatio: Float,
    stiffness: Float,
    island: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    // vc278 Notes 83/13/62 (placement clearance): the island
    // lives in a RESERVED BAND below the status bar and the
    // app content is pushed below the band, so pill/card can
    // never cover the screen's title, search, Sort or rows on
    // ANY surface (the vc272 float-below-header design put
    // the pill exactly over Files search/Sort and the card
    // over Transfers search whenever the media island, which
    // reported no clearance, was the live one). The band
    // tracks the measured island height with the same spring
    // as the morph, so content glides clear as it expands.
    // Dot state reserves only the status inset (tiny dot over
    // the header centre, title left). A place he DRAGGED to
    // is respected exactly: no band, no push, island floats
    // there until Customize reset returns it to the band.
    // vc277 DRAG (Notes 42/62/44/45): that anchor is now the
    // DEFAULT place only. Dragging the dot (direct), the
    // pill (long-press pickup) or the card handle/header
    // (direct) moves the whole island anywhere above the
    // bottom nav; the place is stored as container fractions
    // in IslandSettings, so hide/show, restart and rotation
    // restore it, and the morph grows from the dragged
    // centre. Clamp keeps the whole measured island clear of
    // status bar/notch, side cutouts and the bottom nav.
    // Customize carries the reset-position path.
    val clearance = remember { IslandClearanceState() }
    val dragController = remember { IslandDragController() }
    val islandSettings by IslandSettingsStore.settings
        .collectAsStateWithLifecycle()
    val shellContext =
        androidx.compose.ui.platform.LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    CompositionLocalProvider(
        LocalIslandClearance provides clearance,
        LocalIslandDragController provides dragController
    ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val statusTop = WindowInsets.statusBars
            .asPaddingValues().calculateTopPadding()
        val cutoutTopEarly = WindowInsets.displayCutout
            .asPaddingValues().calculateTopPadding()
        var islandWidthPx by remember { mutableFloatStateOf(0f) }
        var islandHeightPx by remember { mutableFloatStateOf(0f) }
        // Reserved band height (px from screen top): status
        // inset alone at dot/dragged, island bottom + air when
        // pill/card rests in the band.
        val bandAnchorTopPx = with(density) {
            (maxOf(statusTop, cutoutTopEarly, 24.dp) + 6.dp +
                verticalOffsetDp.dp).toPx()
        }
        val bandTargetPx = if (
            islandPresent && !islandSettings.dragPlaced &&
            !dragController.dragging
        ) {
            bandAnchorTopPx + maxOf(
                islandHeightPx,
                with(density) {
                    islandSettings.pillThicknessDp.dp.toPx()
                }
            ) + with(density) { 8.dp.toPx() }
        } else {
            with(density) { statusTop.toPx() }
        }
        val bandPx by androidx.compose.animation.core
            .animateFloatAsState(
                targetValue = bandTargetPx,
                animationSpec = if (reducedMotion) {
                    tween(0)
                } else {
                    spring(
                        dampingRatio = dampingRatio,
                        stiffness = stiffness
                    )
                },
                label = "island-band"
            )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    // vc278 integrator: band spring can overshoot
                    // below zero when the band collapses (drag
                    // placed / dot); padding must never go
                    // negative (island-drag crash).
                    top = with(density) {
                        bandPx.coerceAtLeast(0f).toDp()
                    }
                )
                // The band already carries the status inset;
                // screens must not add it a second time.
                .consumeWindowInsets(WindowInsets.statusBars)
                .testTag("island-band-content")
        ) { content() }
        // vc275: the shell always composes its island box;
        // content decides dot vs pill vs card.
        @Suppress("UNUSED_EXPRESSION") hidden
        if (true) {
            val cutout = WindowInsets.displayCutout
                .asPaddingValues()
            val cutoutTop = cutoutTopEarly
            val cutoutStart = cutout.calculateLeftPadding(
                androidx.compose.ui.unit.LayoutDirection.Ltr
            )
            val cutoutEnd = cutout.calculateRightPadding(
                androidx.compose.ui.unit.LayoutDirection.Ltr
            )
            val navBottom = WindowInsets.navigationBars
                .asPaddingValues().calculateBottomPadding()
            val containerWidthPx = with(density) {
                maxWidth.toPx()
            }
            val containerHeightPx = with(density) {
                maxHeight.toPx()
            }
            val bounds = IslandDragBounds(
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                islandWidthPx = islandWidthPx,
                islandHeightPx = islandHeightPx,
                safeStartPx = with(density) {
                    (cutoutStart + 4.dp).toPx()
                },
                safeTopPx = with(density) {
                    // 20dp floor: fixtures/edge-to-edge with
                    // no status inset still keep the island
                    // clear of the notch zone.
                    (maxOf(statusTop, cutoutTop, 20.dp) + 4.dp)
                        .toPx()
                },
                safeEndPx = containerWidthPx - with(density) {
                    (cutoutEnd + 4.dp).toPx()
                },
                // Anywhere above the bottom nav pill: its
                // full reserve plus the system nav inset.
                bottomLimitPx = containerHeightPx -
                    with(density) {
                        (BottomBarHeight + navBottom).toPx()
                    }
            )
            // vc278: default anchor is the band top, below
            // status/notch only; content is pushed below it.
            val defaultAnchor = IslandDragAnchor(
                centerXPx = containerWidthPx / 2f,
                topYPx = bandAnchorTopPx
            )
            // vc277 integrator: the UNPLACED default anchor
            // is never clamped — in landscape the card is
            // taller than the safe area and clamping pulled
            // it up over the header (vc276 Note 47 break).
            // Only a place he dragged to is clamped.
            val restingAnchor = if (
                islandSettings.dragPlaced
            ) {
                islandDragAnchorFor(
                    islandSettings.dragPosition,
                    bounds,
                    defaultAnchor
                )
            } else {
                defaultAnchor
            }
            // Live anchor while the finger is down; null at
            // rest so the stored/default place rules.
            val liveAnchorState = remember {
                mutableStateOf<IslandDragAnchor?>(null)
            }
            val currentBounds by rememberUpdatedState(bounds)
            val currentResting by rememberUpdatedState(
                restingAnchor
            )
            val currentSettings by rememberUpdatedState(
                islandSettings
            )
            DisposableEffect(dragController) {
                dragController.onDelta = { deltaX, deltaY ->
                    val base = liveAnchorState.value ?: currentResting
                    liveAnchorState.value = islandDragClampAnchor(
                        IslandDragAnchor(
                            base.centerXPx + deltaX,
                            base.topYPx + deltaY
                        ),
                        currentBounds
                    )
                }
                dragController.onFinish = {
                    val dropped = liveAnchorState.value
                    liveAnchorState.value = null
                    if (dropped != null) {
                        IslandSettingsStore.update(
                            shellContext,
                            currentSettings.withDragPosition(
                                islandDragPositionFor(
                                    dropped, currentBounds
                                )
                            )
                        )
                    }
                }
                dragController.onCancel = {
                    liveAnchorState.value = null
                }
                onDispose {
                    dragController.onDelta = null
                    dragController.onFinish = null
                    dragController.onCancel = null
                }
            }
            val targetAnchor = liveAnchorState.value ?: restingAnchor
            // One spring for header glide, morph re-centre,
            // rotation and reset; the finger itself is never
            // spring-lagged (dragging = direct follow).
            val animatedOffset by animateIntOffsetAsState(
                targetValue = IntOffset(
                    x = (targetAnchor.centerXPx -
                        containerWidthPx / 2f).toInt(),
                    y = targetAnchor.topYPx.toInt()
                ),
                animationSpec = if (
                    dragController.dragging || reducedMotion
                ) {
                    tween(0)
                } else {
                    spring(
                        dampingRatio = dampingRatio,
                        stiffness = stiffness
                    )
                },
                label = "island-drag-anchor"
            )
            val liftScale by androidx.compose.animation.core
                .animateFloatAsState(
                    targetValue = if (dragController.dragging) {
                        1.03f
                    } else {
                        1f
                    },
                    animationSpec = tween(
                        if (reducedMotion) 0 else 140
                    ),
                    label = "island-drag-lift"
                )
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { animatedOffset }
                    .graphicsLayer {
                        scaleX = liftScale
                        scaleY = liftScale
                        transformOrigin =
                            androidx.compose.ui.graphics
                                .TransformOrigin(0.5f, 0.5f)
                    }
                    .onSizeChanged { size ->
                        islandWidthPx = size.width.toFloat()
                        islandHeightPx = size.height.toFloat()
                    }
                    // vc273 point 1/5: NO animateContentSize
                    // here. The shell animating AND the island
                    // animating was the double-spring flicker,
                    // and animateContentSize clips everything
                    // inside it to a RECTANGLE — including the
                    // island shadow, which is the box halo.
                    // One shape, one spring, inside the island.
                    .testTag("island-overlay"),
                contentAlignment = Alignment.TopCenter
            ) {
                island()
            }
        }
    }
    }
}

/**
 * vc273 points 1/4/5/11: ONE island shape, ONE spring.
 * The shadow lives OUTSIDE the size animation and follows
 * the animated corner radius exactly (never a rectangular
 * halo — vc272 put animateContentSize outside the shadowed
 * Surface, clipping its shadow to a box). Content swaps
 * inside the morphing shape with a fade-in only: no blank
 * card, no vanish frame, no crossfade ghost overlap, no
 * half-expanded outline (radius springs with the size).
 * Liquid transparency is cheap alpha + a top highlight
 * gradient; no blur anywhere (itel S23).
 */
@Composable
internal fun IslandSurface(
    expanded: Boolean,
    settings: IslandSettings,
    background: ComposeColor,
    outline: ComposeColor,
    modifier: Modifier = Modifier,
    testTag: String,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val targetRadius = if (expanded) {
        settings.cornerRadiusDp
    } else {
        settings.pillThicknessDp / 2f
    }
    val radiusDp by androidx.compose.animation.core
        .animateFloatAsState(
            targetValue = targetRadius,
            animationSpec = spring(
                dampingRatio = settings.dampingRatio,
                stiffness = settings.stiffness
            ),
            label = "island-radius"
        )
    val shape = androidx.compose.foundation.shape
        .RoundedCornerShape(radiusDp.dp)
    // vc273 guardian fix: element transparency x liquid
    // opacity, full alpha at 100%/100% (no bleed-through;
    // liquid feel from the top highlight below, not a
    // permanent 0.9 gradient stop).
    val surfaceAlpha = islandSurfaceAlpha(
        background.alpha, settings.opacityPercent
    )
    val liquid = Brush.verticalGradient(
        listOf(
            background.copy(alpha = surfaceAlpha),
            background.copy(alpha = surfaceAlpha)
        )
    )
    // vc273 guardian fix: collapsed pill pressed feedback.
    // The pill is a gesture surface (no clickable ripple);
    // a non-consuming Initial-pass observer tints it while
    // held, clipped to the pill radius — never a rectangle.
    // Expanded card controls keep their own clipped ripples.
    var pillPressed by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) pillPressed = false }
    val pillPressAlpha by androidx.compose.animation.core
        .animateFloatAsState(
            targetValue = if (pillPressed && !expanded) {
                0.10f
            } else {
                0f
            },
            animationSpec = tween(
                if (reducedMotion) 0 else 120
            ),
            label = "island-pill-pressed"
        )
    // vc278 Notes 83/16/66 (morph ghosting): NO entrance
    // scale and NO content fade. The vc275 scale-from-0.35
    // plus 0.35-alpha fade ran on EVERY surface composition
    // (media<->transfers branch switch, customize, track
    // change), so two text layers were readable through each
    // other mid-morph. The morph is the size+radius spring
    // alone, content opaque and present from the first frame;
    // dot->pill grows by that same spring at the band anchor.
    Box(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = shape,
                clip = false,
                ambientColor = ComposeColor.Black.copy(alpha = 0.14f),
                spotColor = ComposeColor.Black.copy(alpha = 0.20f)
            )
            .background(liquid, shape)
            // Outline element transparency multiplies too;
            // replacing it made that slider dead as well.
            .border(
                1.dp,
                outline.copy(alpha = outline.alpha * 0.9f),
                shape
            )
            .clip(shape)
            .testTag(testTag)
            .pointerInput(expanded) {
                if (expanded) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(
                            androidx.compose.ui.input.pointer
                                .PointerEventPass.Initial
                        )
                        pillPressed = event.changes
                            .any { it.pressed }
                    }
                }
            }
    ) {
        // Liquid top highlight: one cheap gradient overlay.
        Box(
            modifier = Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ComposeColor.White.copy(
                                alpha = islandFrostHighlightAlpha(
                                    settings.opacityPercent
                                ) * surfaceAlpha
                            ),
                            ComposeColor.Transparent
                        ),
                        startY = 0f,
                        endY = 90f
                    )
                )
        )
        Box(
            modifier = Modifier.animateContentSize(
                animationSpec = spring(
                    dampingRatio = settings.dampingRatio,
                    stiffness = settings.stiffness
                ),
                alignment = Alignment.TopCenter
            )
        ) {
            // Opaque swap inside the springing shape: one
            // content layer at a time, never a fade ghost.
            Box { content() }
        }
        // Pressed tint, clipped by the surface shape above.
        if (pillPressAlpha > 0f) {
            val tint = if (
                background.red + background.green +
                    background.blue > 1.5f
            ) {
                ComposeColor.Black
            } else {
                ComposeColor.White
            }
            Box(
                modifier = Modifier.matchParentSize()
                    .background(
                        tint.copy(alpha = pillPressAlpha)
                    )
            )
        }
    }
}

/** Custom progress bar: no Material stop-indicator dot. */
@Composable
internal fun IslandProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val cols = islandColors(
        IslandSettingsStore.settings.collectAsStateWithLifecycle().value
    )
    Box(
        modifier = modifier
            .height(6.dp)
            .clip(
                androidx.compose.foundation.shape
                    .RoundedCornerShape(50.dp)
            )
            .background(ComposeColor(cols.text).copy(alpha = 0.25f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(50.dp)
                )
                .background(ComposeColor(cols.progress))
        )
    }
}

/**
 * Observe a horizontal body swipe without consuming touches:
 * buttons/sliders underneath keep working; a slider drag
 * reports through [suppress] so it never flips the page.
 */
@Composable
private fun Modifier.islandBodySwipe(
    onSwipe: (forward: Boolean, startMs: Long, dx: Float, dy: Float) -> Unit,
    onAnyInteraction: () -> Unit
): Modifier {
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentOnAny by rememberUpdatedState(onAnyInteraction)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(
                    androidx.compose.ui.input.pointer
                        .PointerEventPass.Initial
                )
                val change = down.changes.firstOrNull()
                    ?: continue
                if (!change.pressed) continue
                val start = change.position
                val startMs = System.currentTimeMillis()
                var last = start
                currentOnAny()
                var up = false
                while (!up) {
                    val event = awaitPointerEvent(
                        androidx.compose.ui.input.pointer
                            .PointerEventPass.Initial
                    )
                    val c = event.changes.firstOrNull() ?: break
                    last = c.position
                    // Any movement is use: idle clock resets
                    // through the whole drag/scroll, not only
                    // at finger-down (vc273 point 9).
                    if (c.pressed) currentOnAny()
                    if (!c.pressed) up = true
                }
                val dx = last.x - start.x
                val dy = last.y - start.y
                // vc272 point 4/5: direction-locked by first
                // movement. Horizontal-dominant = page swipe.
                // Vertical is NEVER page/hide here: sliders and
                // the customize scroll own vertical drags; hide
                // lives on pill/handle only.
                // vc277 DRAG: a move drag from the handle/
                // header owns this gesture; never also flip
                // the page or collapse from the same finger.
                if (IslandMoveDragOwnership
                        .swipeAllowed(startMs) &&
                    ((kotlin.math.abs(dx) > 90f &&
                        kotlin.math.abs(dx) >
                        kotlin.math.abs(dy) * 1.6f) ||
                        // vc278 (Note 55): swipe-up collapse
                        // must actually reach the handler; the
                        // old horizontal-only gate ate it.
                        (dy < -60f &&
                            kotlin.math.abs(dy) >
                            kotlin.math.abs(dx)))
                ) {
                    currentOnSwipe(dx < 0f, startMs, dx, dy)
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




/**
 * vc271 island gestures: ONE pointerInput carrying tap + drag
 * together (the proven Compose pairing — drag consumes after
 * touch slop and cancels the tap; a clean tap never reaches the
 * drag detector). vc270 stacked clickable + a horizontal drag
 * detector + a vertical drag detector on the same pill, and a
 * vertical drag detector over the whole expanded card including
 * its buttons; the instrumented tests used semantics
 * performClick, which bypasses touch entirely, so dead finger
 * taps passed CI and reached the phone. Every vc271 island test
 * taps by coordinates instead.
 */
@Composable
private fun Modifier.islandGestures(
    onTap: () -> Unit,
    onDragEnd: (dragX: Float, dragY: Float) -> Unit,
    onDragStart: () -> Unit = {}
): Modifier {
    // Callbacks read through rememberUpdatedState: the island
    // recomposes on its 500ms play poll, and a pointerInput keyed
    // on fresh lambdas would restart mid-gesture and eat the tap.
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    return pointerInput(Unit) {
    coroutineScope {
        launch {
            detectTapGestures(onTap = { currentOnTap() })
        }
        launch {
            var dragX = 0f
            var dragY = 0f
            var dragStartMs = 0L
            detectDragGestures(
                onDragStart = {
                    dragX = 0f; dragY = 0f
                    dragStartMs = System.currentTimeMillis()
                    currentOnDragStart()
                },
                onDragEnd = {
                    // vc277 DRAG: a long-press move drag on
                    // the pill owns this gesture; the swipe
                    // map (page/hide/expand) stands down.
                    if (IslandMoveDragOwnership
                            .swipeAllowed(dragStartMs)
                    ) {
                        currentOnDragEnd(dragX, dragY)
                    }
                },
                onDragCancel = { dragX = 0f; dragY = 0f }
            ) { change, amount ->
                change.consume()
                dragX += amount.x
                dragY += amount.y
            }
        }
    }
    }
}

/**
 * vc271 slice 1/5: island percent IS byte progress — the same
 * transferred/total bytes the Transfers list shows
 * ([TransferBubbleSummary.byteProgress]). vc270 showed the
 * file-count fraction, so one large file sat at 0% until done.
 * Batch count rides beside it in words, both truthful.
 */
internal fun islandTransferProgress(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary
): Float = summary.byteProgress

/** Readable transfer words — vc270's tiny up/down arrows read
 * as garbled "ij" on the phone. Words, never arrow glyphs.
 * Count + percent together for batches ("3/12 left"). */
internal fun islandTransferWords(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary
): String = buildString {
    val up = summary.uploadingSpeedBytesPerSecond
    val down = summary.downloadingSpeedBytesPerSecond
    // vc273: a running transfer never reads "waiting". Speed 0
    // while running means preparing/finishing/between TDLib
    // steps — say that, in full plain words.
    if (summary.uploadingActive > 0 || up > 0) {
        append(
            when {
                // vc293 checker D2: partial-lane flood keeps
                // speed > 0; exact token still leads.
                summary.stageLabel?.startsWith("FLOOD_") == true ->
                    summary.stageLabel
                summary.anyFinishing -> "Finishing upload…"
                summary.anyStalled && up > 0 ->
                    "No movement · ${islandSpeed(up)} avg"
                summary.anyStalled -> "No movement right now"
                up > 0 -> "Uploading ${islandSpeed(up)} avg"
                summary.preparingCount > 0 -> "Preparing upload…"
                summary.stageLabel != null -> summary.stageLabel
                else -> "Uploading…"
            }
        )
    }
    if (summary.downloadingActive > 0 || down > 0) {
        if (isNotEmpty()) append("  \u00b7  ")
        append(
            when {
                summary.anyFinishing &&
                    summary.uploadingActive == 0 ->
                    "Finishing download…"
                down > 0 ->
                    "Downloading ${islandSpeed(down)} avg"
                else -> "Downloading…"
            }
        )
    }
    if (isEmpty()) {
        append(
            summary.stageLabel ?: when {
                summary.pendingCount > 0 ->
                    "Preparing upload…"
                summary.queuedCount > 0 ->
                    "Waiting in queue"
                summary.pausedCount > 0 -> "Paused"
                summary.runningCount > 0 ->
                    "Waiting for data"
                else -> "Waiting"
            }
        )
    }
    val overall = summary.counts.overall
    // vc276: pill words stay short enough to read whole at
    // phone width ("100 Uploadin…" truncation, Note 48):
    // done/total carries the left count for batches.
    if (overall.total > 1) {
        append("  \u00b7  ${overall.done}/${overall.total} done")
    } else if (summary.badgeCount > 0 &&
        summary.runningCount == 0
    ) {
        append("  \u00b7  ${summary.badgeCount} left")
    }
}

/**
 * vc276 visual gate: collapsed pill words must fit whole at
 * the default 220 dp pill width beside the percent ring.
 * Full words stay in the expanded card; the pill carries the
 * same speed truth and done/total counts in short form, so
 * percent + counts agree without truncation (Note 48).
 */
internal fun islandTransferPillWords(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary
): String {
    val up = summary.uploadingSpeedBytesPerSecond
    val down = summary.downloadingSpeedBytesPerSecond
    val base = when {
        summary.stageLabel?.startsWith("FLOOD_") == true ->
            summary.stageLabel
        summary.anyFinishing -> "Finishing"
        summary.anyStalled && up > 0 ->
            "No movement · ${islandSpeed(up)} avg"
        summary.anyStalled -> "No movement"
        up > 0 && down > 0 ->
            "Up ${islandSpeed(up)} · Down ${islandSpeed(down)}"
        up > 0 -> "Up ${islandSpeed(up)} avg"
        down > 0 -> "Down ${islandSpeed(down)} avg"
        summary.preparingCount > 0 || summary.pendingCount > 0 ->
            "Preparing"
        summary.stageLabel?.contains("free upload slot") == true ->
            "Waiting for slot"
        summary.stageLabel?.contains("reconnecting") == true ->
            "Reconnecting"
        summary.stageLabel?.contains("asked us to wait") == true ->
            "Telegram wait"
        summary.stageLabel?.contains("Waiting for Telegram") == true ->
            "Waiting Telegram"
        summary.stageLabel != null -> summary.stageLabel
        summary.queuedCount > 0 -> "Waiting in queue"
        summary.pausedCount > 0 -> "Paused"
        summary.uploadingActive > 0 -> "Uploading"
        summary.downloadingActive > 0 -> "Downloading"
        else -> "Waiting"
    }
    val overall = summary.counts.overall
    return if (overall.total > 1) {
        "$base · ${overall.done}/${overall.total}"
    } else {
        base
    }
}

/** vc271 transfer-only island: no media parked, transfers live
 * at the top. Collapsed pill: ring with a moving percent +
 * readable Up/Down words. Tap EXPANDS to a card (vc270's tap
 * only navigated to Transfers — a visible no-op when already
 * there, so it read as a dead notification); the card carries
 * the percent bar, counts, speeds, Open Transfers and a
 * collapse chevron. Swipe up on the pill hides it until the
 * next transfer change; done tick settles then hides. */
@Composable
internal fun TransferIsland(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary,
    onOpenTransfers: () -> Unit,
    modifier: Modifier = Modifier,
    onVisibleChange: (Boolean) -> Unit = {},
    isOnTransfers: Boolean = false,
    mediaHiddenToDot: Boolean = false,
    onShowMedia: () -> Unit = {},
    onHiddenChange: (Boolean) -> Unit = {},
    onDoneFlashChange: (Boolean) -> Unit = {},
    // vc278 Note 56: pause/resume/cancel from pill and card.
    onPauseAllTransfers: () -> Unit = {},
    onResumeAllTransfers: () -> Unit = {},
    onCancelAllTransfers: () -> Unit = {}
) {
    val islandSettings by IslandSettingsStore.settings
        .collectAsStateWithLifecycle()
    var showDone by remember { mutableStateOf(false) }
    var lastCompleted by remember { mutableIntStateOf(-1) }
    var expanded by remember { mutableStateOf(false) }
    var hiddenBySwipe by remember { mutableStateOf(false) }
    // vc275: idle dot tap expands the idle card; never a dead tap.
    var showIdleCard by remember { mutableStateOf(false) }
    var idleCustomizeOpen by remember { mutableStateOf(false) }
    // Auto-pop collapses after 4s only if untouched; a
    // finger on the card holds it open.
    var popInteracted by remember { mutableStateOf(false) }
    var doneGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(summary.completedHistoryCount, summary.hasUnfinishedWork) {
        if (!summary.hasUnfinishedWork &&
            summary.completedHistoryCount > 0 &&
            lastCompleted >= 0 &&
            summary.completedHistoryCount > lastCompleted
        ) {
            showDone = true
            hiddenBySwipe = false
            doneGeneration++
        }
        lastCompleted = summary.completedHistoryCount
    }
    // Guardian fix: the settle delay lives in its own effect;
    // a count change cannot cancel it and strand the card.
    LaunchedEffect(doneGeneration) {
        if (doneGeneration > 0) {
            kotlinx.coroutines.delay(4_000L)
            showDone = false
            expanded = false
        }
    }
    // A rising left-count is a new batch: un-hide a swipe-hidden
    // pill. The swipe itself never changes the count.
    // Guardian fix: starts at 0 so a transfer already live
    // at first compose auto-pops expanded once, exactly like
    // a new batch rising while the island is composed.
    var lastBadge by remember { mutableIntStateOf(0) }
    var lastLive by remember { mutableStateOf(false) }
    var lastLeft by remember { mutableIntStateOf(0) }
    var popGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(
        summary.badgeCount,
        summary.hasUnfinishedWork,
        summary.counts.overall.left
    ) {
        // vc275 Note 40: one rising-edge trigger (live, badge or
        // left rising), respecting his transfers-activity toggle.
        // Cold start with work live pops once (last* start at 0).
        // Guardian fix: this effect only POPS. The collapse
        // delay is a separate effect keyed by popGeneration,
        // so a badge/left change inside the window cannot
        // cancel the collapse and strand the expanded card.
        // A rise while already expanded untouched does not
        // restart the deadline either.
        if (islandAutoPopTriggered(
                previousLive = lastLive,
                live = summary.hasUnfinishedWork,
                previousBadge = lastBadge,
                badge = summary.badgeCount,
                previousLeft = lastLeft,
                left = summary.counts.overall.left,
                enabled = islandSettings.transfersActivityEnabled
            )
        ) {
            val wasHidden = hiddenBySwipe || !expanded
            hiddenBySwipe = false
            showIdleCard = false
            expanded = true
            if (wasHidden) {
                popInteracted = false
                popGeneration++
            }
        }
        lastBadge = summary.badgeCount
        lastLive = summary.hasUnfinishedWork
        lastLeft = summary.counts.overall.left
    }
    LaunchedEffect(popGeneration) {
        if (popGeneration > 0) {
            kotlinx.coroutines.delay(4_000L)
            if (!popInteracted) expanded = false
        }
    }
    LaunchedEffect(hiddenBySwipe) { onHiddenChange(hiddenBySwipe) }
    LaunchedEffect(showDone) { onDoneFlashChange(showDone) }
    LaunchedEffect(summary.hasUnfinishedWork) {
        if (!summary.hasUnfinishedWork) expanded = false
    }
    val visible = (summary.hasUnfinishedWork || showDone) &&
        !hiddenBySwipe
    LaunchedEffect(visible) { onVisibleChange(visible) }
    DisposableEffect(Unit) {
        onDispose { onVisibleChange(false) }
    }
    if (!visible && !showIdleCard) {
        // vc275 (Notes 44+45): the red dot floor. Tiny, static,
        // ignorable, always there; tap reveals the last hidden
        // surface or the idle card. Morph grows from this same
        // top-centre anchor (IslandSurface entrance scale).
        IslandDot(
            modifier = modifier,
            contentDescription = when {
                summary.hasUnfinishedWork ->
                    "Show island, ${summary.badgeCount} transfers left"
                mediaHiddenToDot -> "Show island, music paused"
                else -> "Show island"
            },
            onTap = {
                when {
                    hiddenBySwipe && summary.hasUnfinishedWork -> {
                        hiddenBySwipe = false
                        expanded = true
                        popInteracted = true
                    }
                    mediaHiddenToDot -> onShowMedia()
                    else -> {
                        showIdleCard = true
                        expanded = true
                    }
                }
            }
        )
        return
    }
    // vc276: percent from the truth engine's raw true value.
    val progress = islandTransferProgress(summary)
    // vc276 (Note 48): while expanded, list content (Transfers
    // search/filters, Files header rows) is pushed below the
    // card instead of covered by it. Measured card height +
    // shell gap/air; pill/dot need only the standard 64.
    val islandClearance = LocalIslandClearance.current
    val islandDensity = LocalDensity.current
    var islandHeightDp by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(
        expanded, islandHeightDp, islandSettings.dragPlaced
    ) {
        // vc277 DRAG: a dragged-away card no longer sits over
        // the header, so it must not push list content down.
        islandClearance.expandedClearanceDp = if (
            expanded && !islandSettings.dragPlaced
        ) {
            islandHeightDp + 22f
        } else {
            IslandClearanceState.STANDARD_HEADER_DP
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            islandClearance.expandedClearanceDp =
                IslandClearanceState.STANDARD_HEADER_DP
        }
    }
    val colors = islandColors(islandSettings)
    val fg = ComposeColor(colors.text)
    val accent = ComposeColor(colors.buttons)
    val transferConfig =
        androidx.compose.ui.platform.LocalConfiguration.current
    val transferMetrics = islandCardMetrics(
        screenWidthDp = transferConfig.screenWidthDp.toFloat(),
        screenHeightDp = transferConfig.screenHeightDp.toFloat(),
        cardMarginDp = islandSettings.cardMarginDp,
        cardWidthPercent = islandSettings.cardWidthPercent,
        cardScalePercent = islandSettings.cardScalePercent,
        compact = transferConfig.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
    )
    IslandSurface(
        expanded = expanded,
        settings = islandSettings,
        background = ComposeColor(colors.background),
        outline = ComposeColor(colors.outline),
        modifier = modifier
            .onSizeChanged { size ->
                islandHeightDp =
                    with(islandDensity) { size.height.toDp().value }
            }
            .padding(horizontal = islandSettings.cardMarginDp.dp)
            .then(
                if (expanded) {
                    Modifier.width(transferMetrics.widthDp.dp)
                } else {
                    Modifier.widthIn(
                        max = islandSettings.pillWidthDp.dp
                    )
                }
            ),
        testTag = if (expanded) {
            "transfer-island-expanded"
        } else {
            "transfer-island"
        }
    ) {
        if (!expanded) {
            Row(
                modifier = Modifier
                    .height(islandSettings.pillThicknessDp.dp)
                    .islandGestures(
                        onTap = { popInteracted = true; expanded = true },
                        onDragEnd = { _, dragY ->
                            if (dragY < -40f) hiddenBySwipe = true
                        }
                    )
                    // vc277 DRAG: hold the pill to pick it up
                    // and move it; tap/swipe above unchanged.
                    .islandMoveDrag(longPress = true)
                    .semantics {
                        contentDescription = "Expand transfers island"
                    }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (summary.hasUnfinishedWork) {
                    Box(contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(
                            progress = { progress },
                            color = fg,
                            trackColor = fg.copy(alpha = 0.25f),
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = "${(progress * 100).toInt()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = islandTransferPillWords(summary),
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // vc278 Note 56: pause/resume right in
                    // the pill, no need to expand first.
                    IconButton(
                        onClick = {
                            popInteracted = true
                            if (summary.runningCount > 0) {
                                onPauseAllTransfers()
                            } else {
                                onResumeAllTransfers()
                            }
                        },
                        modifier = Modifier.size(40.dp)
                            .testTag("transfer-pill-pause")
                    ) {
                        Icon(
                            imageVector = if (
                                summary.runningCount > 0
                            ) {
                                Icons.Filled.Pause
                            } else {
                                Icons.Filled.PlayArrow
                            },
                            contentDescription = if (
                                summary.runningCount > 0
                            ) {
                                "Pause transfers"
                            } else {
                                "Resume transfers"
                            },
                            tint = fg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Transfers done",
                        tint = fg,
                        modifier = Modifier.size(20.dp)
                            .testTag("transfer-island-done")
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Transfers done",
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .islandBodySwipe(
                        onSwipe = { _, _, _, _ -> },
                        onAnyInteraction = { popInteracted = true }
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        // vc277 DRAG: drag the card by its
                        // header; the collapse chevron and
                        // every control below keep their taps.
                        // Quick swipe up still hides (vc272).
                        .islandMoveDrag(
                            onSwipeUp = {
                                hiddenBySwipe = true
                                expanded = false
                                showIdleCard = false
                            }
                        )
                        .semantics {
                            contentDescription =
                                "Drag to move island"
                        }
                        .testTag("transfer-island-header")
                ) {
                    // vc278 Notes 56/76: Customize always
                    // reachable (left), collapse chevron, and
                    // X collapses straight to the dot (right).
                    Text(
                        text = "Customize",
                        style = MaterialTheme.typography.labelLarge,
                        color = fg.copy(alpha = 0.85f),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .clickable {
                                popInteracted = true
                                idleCustomizeOpen =
                                    !idleCustomizeOpen
                            }
                            .semantics {
                                contentDescription =
                                    "Customize island"
                            }
                            .padding(
                                horizontal = 10.dp, vertical = 8.dp
                            )
                            .testTag("transfer-island-customize")
                    )
                    Text(
                        text = when {
                            summary.hasUnfinishedWork ->
                                "Transfers  ${(progress * 100).toInt()}%"
                            showIdleCard -> "Island"
                            else -> "Transfers done"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center
                    )
                    IconButton(
                        onClick = {
                            popInteracted = true
                            expanded = false
                            showIdleCard = false
                            idleCustomizeOpen = false
                        },
                        modifier = Modifier.size(40.dp)
                            .testTag("transfer-island-collapse")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = "Collapse transfers island",
                            tint = fg
                        )
                    }
                    IconButton(
                        onClick = {
                            popInteracted = true
                            expanded = false
                            showIdleCard = false
                            idleCustomizeOpen = false
                            hiddenBySwipe = true
                        },
                        modifier = Modifier.size(40.dp)
                            .testTag("transfer-island-hide-dot")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription =
                                "Hide island to dot",
                            tint = fg
                        )
                    }
                }
                if (showIdleCard && !summary.hasUnfinishedWork) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "No transfers running",
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (idleCustomizeOpen) {
                            "Hide customize"
                        } else {
                            "Customize island"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        modifier = Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .clickable {
                                idleCustomizeOpen = !idleCustomizeOpen
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .testTag("island-idle-customize")
                    )
                    if (idleCustomizeOpen) {
                        IslandCustomizePanel()
                    }
                }
                if (summary.hasUnfinishedWork) {
                    Spacer(Modifier.height(8.dp))
                    IslandProgressBar(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    // vc273 (point 10): full transfer data —
                    // current file name, done/total size, live
                    // speed, time left, direction and counts —
                    // wrapping in full words, never truncated.
                    summary.currentName?.let { name ->
                        Text(
                            text = islandFileDisplayName(name),
                            style = MaterialTheme.typography.bodyMedium,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                    Text(
                        text = islandTransferWords(summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = fg,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = buildString {
                            append(
                                "${islandBytes(summary.doneBytes)} of " +
                                    islandBytes(summary.totalBytes)
                            )
                            summary.etaSeconds?.let { eta ->
                                append("  ·  ${islandEta(eta)} left")
                            }
                            append(
                                "  ·  ${summary.runningCount} running" +
                                    "  ·  ${summary.queuedCount} waiting"
                            )
                            if (summary.pausedCount > 0) {
                                append("  ·  ${summary.pausedCount} paused")
                            }
                            if (summary.failedCount > 0) {
                                append("  ·  ${summary.failedCount} failed")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = fg.copy(alpha = 0.75f),
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
                if (idleCustomizeOpen &&
                    summary.hasUnfinishedWork
                ) {
                    IslandCustomizePanel()
                }
                if (summary.hasUnfinishedWork) {
                    Spacer(Modifier.height(10.dp))
                    IslandTransferActions(
                        summary = summary,
                        fg = fg,
                        onPauseAll = onPauseAllTransfers,
                        onResumeAll = onResumeAllTransfers,
                        onCancelAll = onCancelAllTransfers
                    )
                }
                if (!isOnTransfers) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Open Transfers",
                        style = MaterialTheme.typography.labelLarge,
                        color = ComposeColor(
                            islandReadableTextOn(colors.buttons)
                        ),
                        modifier = Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .background(accent)
                            .clickable {
                                popInteracted = true
                                onOpenTransfers()
                            }
                            .padding(
                                horizontal = 18.dp, vertical = 10.dp
                            )
                            .testTag("transfer-island-open")
                    )
                }
            }
        }
    }
}

internal fun islandBytes(bytes: Long): String =
    com.drdisagree.teledrive.core.transfer.formatBytes(bytes)

internal fun islandEta(totalSeconds: Long): String =
    com.drdisagree.teledrive.core.transfer.formatEta(totalSeconds)

internal fun islandSpeed(bytesPerSecond: Long): String =
    // vc275: binary units everywhere, same formatter as row and
    // notification (the decimal island speed is deleted).
    com.drdisagree.teledrive.core.transfer
        .formatBytes(bytesPerSecond) + "/s"

/**
 * vc278 Note 56: pause/resume + cancel for the whole batch
 * from the island card / transfers tab. Rounded pill
 * buttons, pressed shape follows the pill (Note 31).
 */
@Composable
internal fun IslandTransferActions(
    summary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary,
    fg: ComposeColor,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit
) {
    Row(
        horizontalArrangement = androidx.compose.foundation
            .layout.Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("island-transfer-actions")
    ) {
        val pauseLabel = if (summary.runningCount > 0) {
            "Pause all"
        } else {
            "Resume all"
        }
        Text(
            text = pauseLabel,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            modifier = Modifier
                .clip(
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(50.dp)
                )
                .background(fg.copy(alpha = 0.16f))
                .clickable {
                    if (summary.runningCount > 0) {
                        onPauseAll()
                    } else {
                        onResumeAll()
                    }
                }
                .semantics {
                    contentDescription = pauseLabel
                }
                .padding(horizontal = 16.dp, vertical = 9.dp)
                .testTag("island-transfers-pause-all")
        )
        Text(
            text = "Cancel all",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            modifier = Modifier
                .clip(
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(50.dp)
                )
                .background(fg.copy(alpha = 0.16f))
                .clickable { onCancelAll() }
                .semantics {
                    contentDescription = "Cancel all transfers"
                }
                .padding(horizontal = 16.dp, vertical = 9.dp)
                .testTag("island-transfers-cancel-all")
        )
    }
}

@Composable
internal fun TransferIslandWithSummary(
    onOpenTransfers: () -> Unit,
    modifier: Modifier = Modifier,
    onVisibleChange: (Boolean) -> Unit = {},
    isOnTransfers: Boolean = false,
    mediaHiddenToDot: Boolean = false,
    onShowMedia: () -> Unit = {},
    onHiddenChange: (Boolean) -> Unit = {},
    onDoneFlashChange: (Boolean) -> Unit = {}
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
    // vc275: summarizeTransfers renders the truth snapshot.
    val summary = com.drdisagree.teledrive.presentation.transfers
        .summarizeTransfers(state, nowMillis, counts)
    TransferIsland(
        summary = summary,
        onOpenTransfers = onOpenTransfers,
        modifier = modifier,
        onVisibleChange = onVisibleChange,
        isOnTransfers = isOnTransfers,
        mediaHiddenToDot = mediaHiddenToDot,
        onShowMedia = onShowMedia,
        onHiddenChange = onHiddenChange,
        onDoneFlashChange = onDoneFlashChange,
        onPauseAllTransfers = viewModel::pauseAll,
        onResumeAllTransfers = viewModel::resumeAll,
        onCancelAllTransfers = viewModel::cancelAll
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
    modifier: Modifier = Modifier,
    isOnTransfers: Boolean = false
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
    val summary = com.drdisagree.teledrive.presentation.transfers
        .summarizeTransfers(state, nowMillis, counts)
    IslandPlayer(
        controller = controller,
        playerStyle = playerStyle,
        onOpen = onOpen,
        modifier = modifier,
        transferSummary = summary,
        onOpenTransfers = onOpenTransfers,
        isOnTransfers = isOnTransfers,
        onPauseAllTransfers = viewModel::pauseAll,
        onResumeAllTransfers = viewModel::resumeAll,
        onCancelAllTransfers = viewModel::cancelAll
    )
}

/**
 * vc271 Dynamic Island: ONE in-app top island for parked audio
 * AND video in every style — no overlay/accessibility
 * permission. Collapsed pill (cover/poster + title + EQ or
 * pause + transfer badge + sleep countdown) spring-morphs
 * (damping 0.68, stiffness 380) to an expanded card with
 * island-native controls: Media/Transfers tabs (tap + swipe,
 * remembered), prev / single play-pause / next / (x) hide,
 * seekbar, volume, sleep countdown, and for video the LIVE
 * PlayerView surface (same player, one surface owner) whose
 * tap — like the title tap — detaches the surface first and
 * returns to the full player. Tap pill expands; swipe left/
 * right on the pill is next/previous; swipe up hides (playback
 * continues, Show pill returns). No auto-collapse: vc270
 * collapsed the card 6s after expanding whether or not a
 * finger was on its way to a control, which read as dead.
 * EQ animation runs only while playing and visible.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun IslandPlayer(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    playerStyle: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    transferSummary: com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary? = null,
    onOpenTransfers: () -> Unit = {},
    isOnTransfers: Boolean = false,
    onPauseAllTransfers: () -> Unit = {},
    onResumeAllTransfers: () -> Unit = {},
    onCancelAllTransfers: () -> Unit = {}
) {
    val parked = controller.parked ?: return
    val islandSettings by IslandSettingsStore.settings
        .collectAsStateWithLifecycle()
    val islandHaptics =
        androidx.compose.ui.platform.LocalHapticFeedback.current
    fun islandHaptic() {
        if (islandSettings.hapticsEnabled) {
            islandHaptics.performHapticFeedback(
                androidx.compose.ui.hapticfeedback
                    .HapticFeedbackType.LongPress
            )
        }
    }
    // vc273 points 3/14 ROOT CAUSE (A+B agree): these were
    // remember(parked.fileId), so every prev/next/auto-advance
    // recreated them false and the card minimised itself.
    // Expansion is island state, not track state: it survives
    // track changes (IslandExpansion.onTrackChanged) and only
    // his gesture or true idle closes it.
    var expansion by remember { mutableStateOf(IslandExpansion()) }
    var expanded by remember { mutableStateOf(false) }
    var customizeOpen by remember { mutableStateOf(false) }
    LaunchedEffect(parked.fileId) {
        expansion = expansion.onTrackChanged()
        expanded = expansion.expanded || expanded
        customizeOpen = expansion.customizeOpen || customizeOpen
    }
    LaunchedEffect(expanded, customizeOpen) {
        expansion = IslandExpansion(expanded, customizeOpen)
    }
    // Remembered across collapse/expand for this track, never
    // restored stale into a new session/track.
    var islandTab by remember {
        mutableStateOf(islandSettings.preferredPage)
    }
    // Settings load async after first compose: sync the
    // remembered page when the stored value lands, so a
    // restart really restores his page (never stale media).
    LaunchedEffect(islandSettings.preferredPage) {
        islandTab = islandSettings.preferredPage
    }
    // Guardian fix: transfer auto-pop is TRANSIENT. It shows
    // transfers expanded without touching the persisted
    // preferredPage; collapse (manual or auto) or transfer
    // finish restores his remembered page. Only his own
    // swipe/dot/bubble/row choice persists a page.
    var transientTransfers by remember { mutableStateOf(false) }
    val islandTabEffective =
        if (transientTransfers) "transfers" else islandTab
    val islandCtx2 = androidx.compose.ui.platform.LocalContext.current
    fun setIslandTab(tab: String) {
        islandTab = tab
        transientTransfers = false
        IslandSettingsStore.update(
            islandCtx2,
            islandSettings.copy(preferredPage = tab)
        )
    }
    // vc272: collapse always closes customize; every expand
    // is the compact card. Transfer start auto-pops transfers.
    LaunchedEffect(expanded) {
        if (!expanded) {
            customizeOpen = false
            transientTransfers = false
        }
    }
    // Starts false: a transfer already live at first compose
    // auto-pops too, not only a later start transition.
    var lastTransferLive by remember { mutableStateOf(false) }
    LaunchedEffect(transferSummary?.hasUnfinishedWork) {
        val live = transferSummary?.hasUnfinishedWork == true
        if (live && !lastTransferLive) {
            transientTransfers = true
            expanded = true
        }
        if (!live) transientTransfers = false
        lastTransferLive = live
    }
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    var positionMs by remember(parked) {
        mutableLongStateOf(parked.currentPositionMs().coerceAtLeast(0L))
    }
    var durationMs by remember(parked) {
        mutableLongStateOf(parked.durationMs())
    }
    // vc273 point 14: the video's real aspect (portrait clips were
    // tiny in a fixed 16:9 box with thick black bars) and whether
    // it is buffering (first expanded frame was pure black).
    var videoAspect by remember(parked) { mutableStateOf(16f / 9f) }
    var videoBuffering by remember(parked) { mutableStateOf(false) }
    LaunchedEffect(parked) {
        while (true) {
            playing = parked.isPlaying()
            positionMs = parked.currentPositionMs().coerceAtLeast(0L)
            durationMs = parked.durationMs()
            videoBuffering = parked.isBuffering()
            (parked.player as? ExoPlayer)?.videoSize?.let { size ->
                if (size.width > 0 && size.height > 0) {
                    videoAspect = (size.width.toFloat() / size.height)
                        .coerceIn(9f / 16f, 21f / 9f)
                }
            }
            // 250 ms: seek time must read truthfully, not stuck at
            // 0:00 / jumping in half-second steps on short clips.
            kotlinx.coroutines.delay(250L)
        }
    }
    // vc270 crash seam, kept: the island video surface detaches
    // BEFORE the full player opens, so two PlayerViews never own
    // one player's surface (Back -> island -> tap return).
    var islandSurfaceBound by remember(parked) { mutableStateOf(true) }
    fun returnToFullPlayer() {
        islandSurfaceBound = false
        onOpen(parked.fileId)
    }
    // vc271 guardian fix: auto-collapse re-arms on ANY card
    // interaction (body observer bumps the tick), never while
    // TalkBack touch exploration is on, customize holds open.
    var interactionTick by remember { mutableIntStateOf(0) }
    val idleClock = remember {
        IslandIdleClock(System.currentTimeMillis())
    }
    // Song change is use: restart the idle clock, stay open.
    LaunchedEffect(parked.fileId) {
        idleClock.touch(System.currentTimeMillis())
        interactionTick++
    }
    val islandContext =
        androidx.compose.ui.platform.LocalContext.current
    val talkBackOn = remember(islandContext) {
        val manager = islandContext.getSystemService(
            android.content.Context.ACCESSIBILITY_SERVICE
        ) as? android.view.accessibility.AccessibilityManager
        manager?.isTouchExplorationEnabled == true
    }
    // vc273 point 9: idle ONLY. Every touch/drag/scroll/
    // slider/song change bumps interactionTick and touches
    // the clock; the effect re-arms from the last touch.
    LaunchedEffect(
        expanded, customizeOpen, interactionTick,
        islandSettings.autoCollapseSeconds
    ) {
        val seconds = islandSettings.autoCollapseSeconds
        if (expanded && seconds > 0) {
            val wait = idleClock.remainingMillis(
                System.currentTimeMillis(), seconds
            )
            if (wait > 0) kotlinx.coroutines.delay(wait)
            if (idleClock.shouldClose(
                    System.currentTimeMillis(), seconds,
                    expanded, customizeOpen, talkBackOn
                )
            ) {
                expanded = false
            }
        }
    }
    // Sleep expiry from the island itself: deadline reached
    // while parked pauses and clears (full-player guard does
    // the same when open; this covers island-only arming).
    var sleepTick by remember(parked.fileId) { mutableIntStateOf(0) }
    LaunchedEffect(parked, sleepTick) {
        val session = parked.session ?: return@LaunchedEffect
        if (session.sleepTimerDeadlineMillis <= 0L) {
            return@LaunchedEffect
        }
        // Poll: deadline can be shortened/cleared from the
        // card or full player while parked.
        while (session.sleepTimerDeadlineMillis >
            System.currentTimeMillis()
        ) {
            kotlinx.coroutines.delay(250L)
        }
        if (session.sleepTimerDeadlineMillis > 0L) {
            session.sleepTimerDeadlineMillis = 0L
            session.sleepTimerPresetMinutes = 0
            parked.pause()
            playing = parked.isPlaying()
        }
    }
    // Finish flash (WIDE): transfers completing while media
    // lives flash "Transfers done" on the pill for 4s. Only a
    // rise seen in this session counts — old completed
    // history never shows a permanent done state.
    var finishFlash by remember { mutableStateOf(false) }
    var lastCompletedSeen by remember { mutableIntStateOf(-1) }
    LaunchedEffect(
        transferSummary?.completedHistoryCount,
        transferSummary?.hasUnfinishedWork
    ) {
        val summary = transferSummary ?: return@LaunchedEffect
        if (!summary.hasUnfinishedWork &&
            summary.completedHistoryCount > 0 &&
            lastCompletedSeen >= 0 &&
            summary.completedHistoryCount > lastCompletedSeen
        ) {
            finishFlash = true
            kotlinx.coroutines.delay(4_000L)
            finishFlash = false
        }
        lastCompletedSeen = summary.completedHistoryCount
    }
    // Album tint: real artwork colour (same extractor the
    // players use), darkened into the island surface. Off =
    // plain appearance colour. No artwork = no tint.
    var albumTintColor by remember(parked.fileId) {
        mutableStateOf<ComposeColor?>(null)
    }
    LaunchedEffect(parked.fileId, islandSettings.albumTint) {
        albumTintColor = null
        if (!islandSettings.albumTint || !parked.isAudio ||
            islandSettings.appearance == IslandAppearance.WHITE ||
            islandSettings.appearance == IslandAppearance.LIGHT ||
            islandSettings.appearance == IslandAppearance.CUSTOM
        ) {
            return@LaunchedEffect
        }
        runCatching {
            val loader = coil3.SingletonImageLoader.get(
                islandContext
            )
            val request = coil3.request.ImageRequest
                .Builder(islandContext)
                .data(
                    com.drdisagree.teledrive.core.media
                        .ThumbnailModel(parked.fileId, 0L)
                )
                .size(96, 96)
                .build()
            val result = loader.execute(request)
            val bitmap = (result.image as?
                coil3.BitmapImage)?.bitmap
            if (bitmap != null) {
                val accent = com.drdisagree.teledrive
                    .presentation.preview
                    .extractAccentColor(bitmap)
                albumTintColor = ComposeColor(
                    red = accent.red * 0.35f,
                    green = accent.green * 0.35f,
                    blue = accent.blue * 0.35f
                )
            }
        }
    }
    val videoPlayer = if (!parked.isAudio) {
        parked.player as? ExoPlayer
    } else {
        null
    }
    val transfersLive = transferSummary?.hasUnfinishedWork == true &&
        islandSettings.transfersActivityEnabled
    // vc271 guardian fix: the pure core is WIRED, not dead —
    // resolveIsland decides primary/bubble/pages from the
    // live activities + settings; islandSwipePage moves
    // between pages for handle AND body swipes.
    val resolution = resolveIsland(
        activities = buildList {
            add(IslandActivity(IslandActivityKind.MEDIA, 1L))
            // Transfers page always exists (idle page says
            // so); bubble display gates on live work.
            add(IslandActivity(IslandActivityKind.TRANSFERS, 2L))
            if (finishFlash) {
                add(
                    IslandActivity(
                        IslandActivityKind.FINISH_ALERT, 3L
                    )
                )
            }
            if (islandSettings.sleepTimerEnabled &&
                (parked.session?.sleepTimerDeadlineMillis ?: 0L) >
                System.currentTimeMillis()
            ) {
                add(
                    IslandActivity(
                        IslandActivityKind.SLEEP_TIMER, 4L
                    )
                )
            }
        },
        preferred = if (islandTabEffective == "transfers") {
            IslandActivityKind.TRANSFERS
        } else {
            IslandActivityKind.MEDIA
        },
        expanded = expanded,
        bubbleEnabled = islandSettings.bubbleEnabled,
        mediaEnabled = islandSettings.mediaActivityEnabled,
        transfersEnabled =
            islandSettings.transfersActivityEnabled
    )
    fun switchIslandPage(forward: Boolean) {
        val current = if (islandTabEffective == "transfers") {
            IslandActivityKind.TRANSFERS
        } else {
            IslandActivityKind.MEDIA
        }
        val next = islandSwipePage(
            resolution.pages, current, forward
        )
        setIslandTab(
            when {
                next == IslandActivityKind.TRANSFERS -> "transfers"
                next == current &&
                    islandSettings.transfersActivityEnabled &&
                    current == IslandActivityKind.MEDIA -> "transfers"
                else -> "media"
            }
        )
    }
    // vc271 guardian fix: landscape (S23 806x360dp) card is
    // compact so no row clips inside the height cap.
    val islandConfig =
        androidx.compose.ui.platform.LocalConfiguration.current
    val islandCompactCard =
        islandConfig.orientation ==
            Configuration.ORIENTATION_LANDSCAPE ||
            islandConfig.screenHeightDp in 1 until 500
    // Guardian fix: the card floats below the header zone
    // (status/notch + 64dp bar + gaps, ~108dp), so its cap
    // is the screen height minus that zone. Landscape
    // 360dp -> 252dp card, bottom inside the screen with
    // the header still visible and tappable above it.
    // vc273 point 7: card width/height scale from settings;
    // content scales with it (metrics), never clips.
    val islandMetrics = islandCardMetrics(
        screenWidthDp = islandConfig.screenWidthDp.toFloat(),
        screenHeightDp = islandConfig.screenHeightDp.toFloat(),
        cardMarginDp = islandSettings.cardMarginDp,
        cardWidthPercent = islandSettings.cardWidthPercent,
        cardScalePercent = islandSettings.cardScalePercent,
        compact = islandCompactCard
    )
    val islandMaxCardHeightDp = islandMetrics.maxHeightDp
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = androidx.compose.foundation.layout
            .Arrangement.Center,
        // vc277 DRAG: wrap the island itself (was fillMaxWidth)
        // so the shell anchor centres the real pill/card.
        modifier = modifier
            .padding(horizontal = islandSettings.cardMarginDp.dp)
    ) {
    val islandColorsNow = islandColors(islandSettings)
    val fg = ComposeColor(islandColorsNow.text)
    val accent = ComposeColor(islandColorsNow.accent)
    IslandSurface(
        expanded = expanded,
        settings = islandSettings,
        background = albumTintColor
            ?: ComposeColor(islandColorsNow.background),
        outline = ComposeColor(islandColorsNow.outline),
        modifier = Modifier.then(
            if (expanded) {
                Modifier.width(islandMetrics.widthDp.dp)
            } else {
                Modifier.widthIn(
                    max = islandSettings.pillWidthDp.dp
                )
            }
        ),
        testTag = if (expanded) "island-expanded" else "island-pill"
    ) {
        if (!expanded) {
            Row(
                modifier = Modifier
                    .height(islandSettings.pillThicknessDp.dp)
                    .islandGestures(
                        onTap = { islandHaptic(); expanded = true },
                        onDragEnd = { dragX, dragY ->
                            // vc278 (Note 55) swipe map: pill
                            // sideways = media<->transfers,
                            // up = hide, down = expand. Track
                            // change lives on the expanded
                            // artwork/title/video (TRACK zone).
                            when (islandSwipeAction(
                                IslandSwipeZone.PILL, dragX, dragY
                            )) {
                                IslandSwipeAction.PAGE_FORWARD ->
                                    switchIslandPage(true)
                                IslandSwipeAction.PAGE_BACK ->
                                    switchIslandPage(false)
                                IslandSwipeAction.HIDE ->
                                    controller.hideMiniBar()
                                IslandSwipeAction.EXPAND ->
                                    expanded = true
                                else -> Unit
                            }
                        }
                    )
                    // vc277 DRAG: hold the pill to pick it up
                    // and move it; tap/swipe above unchanged.
                    .islandMoveDrag(
                        longPress = true,
                        onPickup = { islandHaptic() }
                    )
                    .semantics {
                        contentDescription = "Expand player island"
                    }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(32.dp)
                        .clip(
                            if (parked.isAudio) {
                                androidx.compose.foundation.shape.CircleShape
                            } else {
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(8.dp)
                            }
                        )
                        .background(ComposeColor.DarkGray),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (parked.isAudio) {
                            Icons.Filled.MusicNote
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        contentDescription = null,
                        tint = fg.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                    coil3.compose.AsyncImage(
                        model = com.drdisagree.teledrive.core.media
                            .ThumbnailModel(parked.fileId, 0L),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(
                    modifier = Modifier.weight(1f)
                        .padding(horizontal = 10.dp)
                ) {
                    if (islandTabEffective == "transfers" &&
                        transferSummary?.hasUnfinishedWork == true
                    ) {
                        Text(
                            text = "${(islandTransferProgress(transferSummary) * 100).toInt()}%  ·  " +
                                islandTransferPillWords(transferSummary),
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("island-pill-transfer")
                        )
                    } else if (finishFlash && !transfersLive) {
                        // WIDE finish flash (resolveIsland
                        // FINISH_ALERT): pill widens its words
                        // for 4s, then media returns.
                        Text(
                            text = "Transfers done",
                            style = MaterialTheme.typography
                                .labelLarge,
                            color = fg,
                            maxLines = 1,
                            modifier = Modifier
                                .testTag("island-finish-flash")
                        )
                    } else {
                        val pillTitle = parked.displayTitle()
                        val pillArtist = parked.displayArtist()
                            .ifBlank { null }
                        Text(
                            text = islandEllipsizeWords(pillTitle, 34),
                            style = MaterialTheme.typography
                                .labelLarge,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (pillArtist != null) {
                            Text(
                                text = pillArtist,
                                style = MaterialTheme.typography
                                    .labelSmall,
                                color = fg
                                    .copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                                    .testTag("island-pill-artist")
                            )
                        }
                    }
                }
                if (islandSettings.sleepTimerEnabled) {
                    IslandSleepChip(parked)
                }
                // vc278 Note 56: pause/resume right in the
                // pill (was a dead pause glyph when paused).
                IconButton(
                    onClick = {
                        islandHaptic()
                        if (parked.playbackError() != null) {
                            parked.retry()
                        } else if (parked.isPlaying()) {
                            parked.pause()
                        } else {
                            parked.play()
                        }
                        playing = parked.isPlaying()
                    },
                    modifier = Modifier.size(40.dp)
                        .testTag("island-pill-play-pause")
                ) {
                    Icon(
                        imageVector = if (playing) {
                            Icons.Filled.Pause
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        contentDescription = if (playing) {
                            "Pause"
                        } else {
                            "Play"
                        },
                        tint = fg,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    // Body swipe switches page (not only the
                    // handle); observer never consumes, slider
                    // drags own their gesture (ownership registry). Any
                    // touch re-arms auto-collapse.
                    .islandBodySwipe(
                        onSwipe = { forward, startMs, dx, dy ->
                            // vc278 (Note 55) swipe map: card
                            // body sideways = media<->transfers,
                            // up = collapse. Slider and track
                            // (artwork/title/video) gestures own
                            // their finger-down and never flip
                            // the page as a side effect.
                            if (!IslandSliderOwnership
                                    .bodySwipeAllowed(startMs) ||
                                !IslandTrackSwipeOwnership
                                    .bodySwipeAllowed(startMs)
                            ) {
                                return@islandBodySwipe
                            }
                            when (islandSwipeAction(
                                IslandSwipeZone.CARD_BODY, dx, dy
                            )) {
                                IslandSwipeAction.PAGE_FORWARD ->
                                    switchIslandPage(true)
                                IslandSwipeAction.PAGE_BACK ->
                                    switchIslandPage(false)
                                IslandSwipeAction.COLLAPSE ->
                                    // vc278 integrator: the
                                    // customize panel scroll owns
                                    // vertical drags; a panel
                                    // finger-scroll must never
                                    // collapse the card under it.
                                    if (!customizeOpen) {
                                        expanded = false
                                    }
                                else -> Unit
                            }
                        },
                        onAnyInteraction = {
                            idleClock.touch(
                                System.currentTimeMillis()
                            )
                            interactionTick++
                        }
                    )
                    .heightIn(max = islandMaxCardHeightDp.dp)
                    // No card scroll: it ate handle swipes;
                    // customize panel scrolls itself.
            ) {
                // Drag handle: tap or swipe up collapses,
                // horizontal swipe switches tabs. It is its own
                // strip so no drag detector ever wraps the
                // buttons/slider below (vc270 dead-control class).
                val handleDragging =
                    LocalIslandDragController.current
                        ?.dragging == true
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (islandCompactCard) 20.dp else 32.dp)
                        .clip(
                            androidx.compose.foundation.shape
                                .RoundedCornerShape(50.dp)
                        )
                        // vc277 DRAG: tap collapses, drag moves
                        // the card. Pressed/dragging tint is
                        // clipped to the handle pill shape —
                        // never a rectangular box.
                        .background(
                            if (handleDragging) {
                                fg.copy(alpha = 0.14f)
                            } else {
                                ComposeColor.Transparent
                            },
                            androidx.compose.foundation.shape
                                .RoundedCornerShape(50.dp)
                        )
                        .islandMoveDrag(
                            onTap = { expanded = false },
                            onPickup = { islandHaptic() }
                        )
                        .semantics {
                            contentDescription =
                                "Collapse player island. " +
                                    "Drag to move island"
                            onClick {
                                expanded = false
                                true
                            }
                        }
                        .testTag("island-collapse-handle"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(5.dp)
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .background(fg.copy(alpha = 0.45f))
                    )
                }
                // vc271: page dots, not tabs (approved choice).
                // Swipe the handle sideways or tap the bubble /
                // a dot to switch activity.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("island-dots"),
                    horizontalArrangement = androidx.compose.foundation
                        .layout.Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // vc278 Note 56: Customize left-of-X exit
                    // row; X (below) collapses to the dot,
                    // handle tap collapses to the pill, title
                    // long-press stops media (separate exit).
                    Text(
                        text = "Customize",
                        style = MaterialTheme.typography.labelLarge,
                        color = fg
                            .copy(alpha = 0.85f),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(50.dp)
                            )
                            .clickable {
                                islandHaptic()
                                customizeOpen = !customizeOpen
                            }
                            .semantics {
                                contentDescription =
                                    "Customize island"
                            }
                            .padding(
                                horizontal = 10.dp,
                                vertical = if (islandCompactCard) {
                                    4.dp
                                } else {
                                    8.dp
                                }
                            )
                            .testTag("island-customize")
                    )
                    if (transfersLive) {
                        listOf("media", "transfers").forEach { id ->
                            val selected = islandTabEffective == id
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .size(if (selected) 9.dp else 7.dp)
                                    .clip(
                                        androidx.compose.foundation
                                            .shape.CircleShape
                                    )
                                    .background(
                                        if (selected) {
                                            ComposeColor(
                                                islandColorsNow.dot
                                            )
                                        } else {
                                            ComposeColor(
                                                islandColorsNow.dot
                                            ).copy(alpha = 0.35f)
                                        }
                                    )
                                    .clickable {
                                        islandHaptic()
                                        setIslandTab(id)
                                    }
                                    .semantics {
                                        contentDescription =
                                            "Island $id page"
                                    }
                                    .testTag("island-dot-$id")
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            islandHaptic()
                            customizeOpen = false
                            expanded = false
                            controller.hideMiniBar()
                        },
                        modifier = Modifier.size(40.dp)
                            .testTag("island-hide-dot")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription =
                                "Hide island to dot",
                            tint = fg
                        )
                    }
                }
                // vc278 Note 56: customize panel directly
                // under its toggle, before tab content, so it
                // is never clipped/dead below a tall video or
                // transfers page.
                if (customizeOpen) {
                    IslandCustomizePanel()
                }
                if (islandTabEffective == "media") {
                    if (videoPlayer != null && islandSurfaceBound) {
                        // vc273 point 14: the box takes the video's
                        // real aspect (capped height), centred — a
                        // portrait clip fills its box instead of
                        // sitting tiny between thick black bars. The
                        // poster thumbnail sits behind a transparent
                        // shutter, so the first expanded frame is the
                        // poster, never pure black; buffering shows
                        // its spinner over the poster.
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            // vc278 (Note 34): compact box that
                            // scales with card size and fits
                            // landscape rows without clipping.
                            val (videoWidthDp, videoHeightDp) =
                                islandVideoBoxDp(
                                    maxWidthDp = maxWidth.value,
                                    aspect = videoAspect,
                                    scalePercent = islandSettings
                                        .cardScalePercent,
                                    compact = islandCompactCard
                                )
                            val videoHeight = videoHeightDp.dp
                            val videoWidth = videoWidthDp.dp
                            Box(
                                modifier = Modifier
                                    .width(videoWidth)
                                    .height(videoHeight)
                                    .clip(
                                        androidx.compose.foundation.shape
                                            .RoundedCornerShape(16.dp)
                                    )
                                    .background(ComposeColor.Black)
                                    .islandGestures(
                                        onTap = { returnToFullPlayer() },
                                        onDragStart = {
                                            IslandTrackSwipeOwnership
                                                .trackSwipeDown()
                                        },
                                        onDragEnd = { dragX, dragY ->
                                            when (islandSwipeAction(
                                                IslandSwipeZone.TRACK,
                                                dragX, dragY
                                            )) {
                                                IslandSwipeAction.NEXT ->
                                                    controller.requestNext()
                                                IslandSwipeAction.PREVIOUS ->
                                                    controller
                                                        .requestPrevious()
                                                else -> Unit
                                            }
                                        }
                                    )
                                    .semantics {
                                        contentDescription =
                                            "Open full player. Swipe sideways for next or previous"
                                    }
                                    .testTag("island-video-surface"),
                                contentAlignment = Alignment.Center
                            ) {
                                coil3.compose.AsyncImage(
                                    model = com.drdisagree.teledrive
                                        .core.media.ThumbnailModel(
                                            parked.fileId, 0L
                                        ),
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui
                                        .layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                AndroidView(
                                    factory = { viewContext ->
                                        (android.view.LayoutInflater
                                            .from(viewContext)
                                            .inflate(
                                                com.drdisagree.teledrive
                                                    .R.layout
                                                    .player_view_texture,
                                                null
                                            ) as PlayerView).apply {
                                            useController = false
                                            player = videoPlayer
                                            setShutterBackgroundColor(
                                                android.graphics.Color
                                                    .TRANSPARENT
                                            )
                                        }
                                    },
                                    update = { view ->
                                        if (view.player !== videoPlayer) {
                                            view.player = videoPlayer
                                        }
                                    },
                                    onRelease = { view ->
                                        if (view.player === videoPlayer) {
                                            view.player = null
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (videoBuffering) {
                                    androidx.compose.material3
                                        .CircularProgressIndicator(
                                            color = ComposeColor.White,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .testTag(
                                                    "island-video-buffering"
                                                )
                                        )
                                }
                            }
                        }
                    }
                    if (!(islandCompactCard && customizeOpen)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = if (islandCompactCard) {
                                    0.dp
                                } else {
                                    8.dp
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(
                                    androidx.compose.foundation.shape
                                        .RoundedCornerShape(16.dp)
                                )
                                .islandGestures(
                                    onTap = { returnToFullPlayer() },
                                    onDragStart = {
                                        IslandTrackSwipeOwnership
                                            .trackSwipeDown()
                                    },
                                    onDragEnd = { dragX, dragY ->
                                        // vc278 (Note 55): artwork/
                                        // title sideways = next/prev.
                                        when (islandSwipeAction(
                                            IslandSwipeZone.TRACK,
                                            dragX, dragY
                                        )) {
                                            IslandSwipeAction.NEXT ->
                                                controller.requestNext()
                                            IslandSwipeAction.PREVIOUS ->
                                                controller.requestPrevious()
                                            else -> Unit
                                        }
                                    }
                                )
                                .semantics {
                                    contentDescription =
                                        "Open player. Swipe sideways for next or previous"
                                }
                                .testTag("island-title"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (videoPlayer == null) {
                                Box(
                                    modifier = Modifier.size(
                                            islandMetrics.artworkDp.dp
                                        )
                                        .clip(
                                            androidx.compose.foundation.shape
                                                .CircleShape
                                        )
                                        .background(ComposeColor.DarkGray),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        tint = fg
                                            .copy(alpha = 0.7f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    coil3.compose.AsyncImage(
                                        model = com.drdisagree.teledrive.core
                                            .media.ThumbnailModel(
                                                parked.fileId, 0L
                                            ),
                                        contentDescription = null,
                                        contentScale = androidx.compose.ui
                                            .layout.ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                // vc273 extras: never truncated
                                // mid-word; artist always shown.
                                Text(
                                    text = islandEllipsizeWords(
                                        parked.displayTitle(),
                                        64
                                    ),
                                    style = MaterialTheme.typography
                                        .titleMedium.copy(
                                            fontSize = islandMetrics
                                                .titleSp.sp
                                        ),
                                    color = fg,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = parked.displayArtist()
                                        .ifBlank { null }
                                        ?: if (durationMs <= 0L) {
                                            "Preparing\u2026"
                                        } else if (parked.isAudio) {
                                            // A: artist line never
                                            // blank; B: real duration
                                            // sublabel, not generic.
                                            "Unknown artist \u00b7 " +
                                                miniSeekDurationLabel(
                                                    miniSeekDurationMs(durationMs)
                                                )
                                        } else {
                                            "Video \u00b7 " +
                                                miniSeekDurationLabel(
                                                    miniSeekDurationMs(durationMs)
                                                )
                                        },
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    color = fg
                                        .copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .testTag("island-artist")
                                )
                            }
                        }
                    }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = androidx.compose.foundation
                            .layout.Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                val result = controller.requestPrevious()
                                if (result == com.drdisagree.teledrive
                                        .presentation.preview
                                        .AdvanceRequestResult.NO_HANDLER ||
                                    result == com.drdisagree.teledrive
                                        .presentation.preview
                                        .AdvanceRequestResult.IGNORED
                                ) {
                                    parked.restart()
                                }
                                playing = parked.isPlaying()
                            },
                            modifier = Modifier.size(
                                islandMetrics.transportDp.dp
                            )
                                .testTag("mini-player-prev")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = stringResource(
                                    Res.string.preview_previous
                                ),
                                tint = fg,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (parked.playbackError() != null) {
                                    parked.retry()
                                } else if (parked.isPlaying()) {
                                    parked.pause()
                                } else {
                                    parked.play()
                                }
                                playing = parked.isPlaying()
                            },
                            modifier = Modifier.size(
                                islandMetrics.playDp.dp
                            )
                                .clip(
                                    androidx.compose.foundation.shape
                                        .CircleShape
                                )
                                .background(
                                    ComposeColor(
                                        islandColorsNow.buttons
                                    )
                                )
                                .testTag("island-play-pause")
                        ) {
                            Icon(
                                imageVector = if (playing) {
                                    Icons.Filled.Pause
                                } else {
                                    Icons.Filled.PlayArrow
                                },
                                contentDescription = stringResource(
                                    if (playing) Res.string.player_pause
                                    else Res.string.player_play
                                ),
                                tint = ComposeColor(
                                    islandReadableTextOn(
                                        islandColorsNow.buttons
                                    )
                                ),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        // vc273 point 14: no-next is greyed with
                        // its reason, never a dead pressable.
                        val islandCanNext = controller.canAdvanceNext()
                        IconButton(
                            onClick = {
                                val result = controller.requestNext()
                                if (result != com.drdisagree.teledrive
                                        .presentation.preview
                                        .AdvanceRequestResult.ACCEPTED
                                ) {
                                    controller.noteAdvanceNotice(
                                        "Next unavailable here — " +
                                            "still on this one"
                                    )
                                }
                                playing = parked.isPlaying()
                            },
                            enabled = islandCanNext,
                            modifier = Modifier.size(
                                islandMetrics.transportDp.dp
                            )
                                .semantics {
                                    contentDescription = if (islandCanNext) {
                                        "Next"
                                    } else {
                                        "Next unavailable: last in queue"
                                    }
                                }
                                .testTag("mini-player-next")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = stringResource(
                                    Res.string.preview_next
                                ),
                                tint = fg.copy(
                                    alpha = if (islandCanNext) 1f else 0.35f
                                ),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    // vc278 (Notes 7/54): advance that could not
                    // land says why here; media stays put.
                    controller.advanceNotice?.let { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography
                                .labelMedium,
                            color = fg.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = 16.dp,
                                    vertical = 4.dp
                                )
                                .testTag("island-advance-notice")
                        )
                    }
                    // Compact + customize: panel gets the
                    // height; seek/volume return on close.
                    if (!(islandCompactCard && customizeOpen)) {
                        IslandWavySeek(
                            positionMs = positionMs,
                            rawDurationMs = durationMs,
                            playing = playing,
                            onSeekTo = { target -> parked.seekToMs(target) },
                            resetKey = parked,
                            onScrubbing = {
                                IslandSliderOwnership.sliderDown()
                                idleClock.touch(
                                    System.currentTimeMillis()
                                )
                                interactionTick++
                            }
                        )
                        var islandVolume by remember(parked) {
                            mutableFloatStateOf(
                                parked.volume().coerceIn(0f, 1f)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(
                                    if (islandCompactCard) {
                                        36.dp
                                    } else {
                                        44.dp
                                    }
                                )
                                .padding(horizontal = 20.dp, vertical = 2.dp)
                                .testTag("island-volume"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Volume",
                                style = MaterialTheme.typography.labelMedium,
                                color = fg
                                    .copy(alpha = 0.8f),
                                maxLines = 1
                            )
                            Spacer(Modifier.width(10.dp))
                            Slider(
                                value = islandVolume,
                                onValueChange = { value ->
                                    IslandSliderOwnership.sliderDown()
                                    idleClock.touch(
                                        System.currentTimeMillis()
                                    )
                                    islandVolume = value
                                    parked.setVolume(value.coerceIn(0f, 1f))
                                },
                                valueRange = 0f..1f,
                                onValueChangeFinished = {
                                    IslandSliderOwnership.sliderUp()
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = accent
                                        .copy(alpha = 0.3f)
                                ),
                                thumb = {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(
                                                androidx.compose.foundation.shape
                                                    .CircleShape
                                            )
                                            .background(accent)
                                    )
                                },
                                track = {
                                    IslandSliderTrack(islandVolume)
                                },
                                // Compact: never the oversized
                                // full-width slider.
                                modifier = Modifier
                                    .widthIn(max = 170.dp)
                                    .weight(1f, fill = false)
                                    .semantics {
                                        contentDescription = "Volume"
                                    }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = islandSliderReadout(
                                    islandVolume * 100f, "%"
                                ),
                                style = MaterialTheme.typography
                                    .labelLarge,
                                color = fg,
                                maxLines = 1,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(48.dp)
                                    .testTag("island-volume-value")
                            )
                        }
                        if (!islandCompactCard &&
                            islandSettings.sleepTimerEnabled
                        ) {
                            IslandSleepRow(
                                parked = parked,
                                onChanged = { sleepTick++ }
                            )
                        }
                        Spacer(
                            Modifier.height(
                                if (islandCompactCard) 4.dp else 10.dp
                            )
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .testTag("island-transfers-tab"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val summary = transferSummary
                        Text(
                            text = when {
                                summary == null ||
                                    !summary.hasUnfinishedWork ->
                                    // Old history is NOT a
                                    // permanent done state.
                                    if (finishFlash) {
                                        "Transfers done"
                                    } else {
                                        "No transfers running"
                                    }
                                else ->
                                    "${(islandTransferProgress(summary) * 100).toInt()}%  ·  " +
                                        islandTransferWords(summary)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = fg,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        if (summary?.hasUnfinishedWork == true) {
                            Spacer(Modifier.height(10.dp))
                            IslandProgressBar(
                                    progress =
                                        islandTransferProgress(summary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            // vc273 (point 10): full data, full
                            // words — name, done/total, time
                            // left, running/waiting counts.
                            summary.currentName?.let { name ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = islandFileDisplayName(name),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = fg,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                text = buildString {
                                    append(
                                        "${islandBytes(summary.doneBytes)} of " +
                                            islandBytes(summary.totalBytes)
                                    )
                                    summary.etaSeconds?.let { eta ->
                                        append(
                                            "  ·  ${islandEta(eta)} left"
                                        )
                                    }
                                    append(
                                        "  ·  ${summary.runningCount} running" +
                                            "  ·  ${summary.queuedCount} waiting"
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = fg.copy(alpha = 0.75f),
                                maxLines = 2,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (summary?.hasUnfinishedWork == true) {
                            Spacer(Modifier.height(10.dp))
                            IslandTransferActions(
                                summary = summary,
                                fg = fg,
                                onPauseAll = onPauseAllTransfers,
                                onResumeAll = onResumeAllTransfers,
                                onCancelAll = onCancelAllTransfers
                            )
                        }
                        if (!isOnTransfers) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Open Transfers",
                                style = MaterialTheme.typography
                                    .labelLarge,
                                color = ComposeColor(
                                    islandReadableTextOn(
                                        islandColorsNow.buttons
                                    )
                                ),
                                modifier = Modifier
                                    .clip(
                                        androidx.compose.foundation
                                            .shape
                                            .RoundedCornerShape(50.dp)
                                    )
                                    .background(
                                        ComposeColor(
                                            islandColorsNow.buttons
                                        )
                                    )
                                    .clickable { onOpenTransfers() }
                                    .padding(
                                        horizontal = 18.dp,
                                        vertical = 10.dp
                                    )
                                    .testTag("island-open-transfers")
                            )
                        }
                    }
                }
                if (!(islandCompactCard && customizeOpen) &&
                    islandTabEffective == "media" &&
                    transferSummary != null &&
                    (transferSummary.hasUnfinishedWork || finishFlash)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(16.dp)
                            )
                            .clickable { setIslandTab("transfers") }
                            .semantics {
                                contentDescription = "Show transfers tab"
                            }
                            .padding(
                                horizontal = 18.dp,
                                vertical = if (islandCompactCard) {
                                    4.dp
                                } else {
                                    12.dp
                                }
                            )
                            .testTag("island-transfers"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (transferSummary.hasUnfinishedWork) {
                            // vc278 Note 83: labelled in words
                            // so this bar can never read as the
                            // song's own progress.
                            Text(
                                text = "Transfers",
                                style = MaterialTheme.typography
                                    .labelLarge,
                                color = fg.copy(alpha = 0.85f),
                                maxLines = 1
                            )
                            Spacer(Modifier.width(10.dp))
                            IslandProgressBar(
                                    progress =
                                        islandTransferProgress(transferSummary),
                                    modifier = Modifier.weight(1f)
                                )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${(islandTransferProgress(transferSummary) * 100).toInt()}%  ·  " +
                                    "${transferSummary.badgeCount} files left",
                                style = MaterialTheme.typography.labelLarge,
                                color = fg,
                                maxLines = 1
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Transfers done",
                                tint = fg,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Transfers done",
                                style = MaterialTheme.typography.labelLarge,
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
    // vc273 extra 9: satellite bubble REMOVED. One island;
    // transfers live on the pill words, the page dots and the
    // transfer strip inside the card. No detached circle.
    }
}


/**
 * vc271 slice 4: wavy seek bar (Material Island form). Wave
 * animates only while playing; flat paused/dragging. Tap or
 * drag seeks, thumb label follows the finger, release commits
 * exactly one seek. Unknown duration: honest --:--, disabled.
 */
@Composable
internal fun IslandWavySeek(
    positionMs: Long,
    rawDurationMs: Long,
    playing: Boolean,
    onSeekTo: (Long) -> Unit,
    resetKey: Any,
    onScrubbing: () -> Unit = {}
) {
    val islandCols = islandColors(
        IslandSettingsStore.settings.collectAsStateWithLifecycle().value
    )
    val fg = ComposeColor(islandCols.text)
    val accent = ComposeColor(islandCols.progress)
    val durationMs = miniSeekDurationMs(rawDurationMs)
    val enabled = miniSeekEnabled(durationMs)
    var scrubMs by remember(resetKey) { mutableStateOf<Long?>(null) }
    // vc278 Note 83/18: committed hold like MiniSeekRow. The
    // old release cleared scrub at once and the stale poll
    // snapped the thumb back, then forward — seek jumps.
    var committedMs by remember(resetKey) {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(positionMs, committedMs) {
        val committed = committedMs
        if (committed != null &&
            miniSeekCommittedSettled(committed, positionMs)
        ) {
            committedMs = null
        }
    }
    LaunchedEffect(committedMs) {
        if (committedMs != null) {
            kotlinx.coroutines.delay(2_500L)
            committedMs = null
        }
    }
    val shownMs = miniSeekShownMs(
        scrubMs, committedMs, positionMs, durationMs
    )
    val fraction = miniSeekFraction(shownMs, durationMs)
    val transition = rememberInfiniteTransition(label = "island-wave")
    val phase by if (playing && scrubMs == null) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Restart
            ),
            label = "wave-phase"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            // vc278 guardian: 20dp inset + wider label slots so
            // position/duration/percent never clip at the card
            // edge or crowd the track ends in portrait.
            .padding(horizontal = 20.dp)
            .testTag("mini-player-seek"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = miniSeekPositionLabel(shownMs),
            style = MaterialTheme.typography.bodySmall,
            color = accent,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(48.dp)
        )
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .padding(horizontal = 10.dp)
                // vc273 point 6: the seek bar OWNS its gesture.
                // One pointer loop consumes down/move/up at
                // any speed (slow drag included — the old
                // tap+drag detector pair let the card body
                // observer flip the page), registers slider
                // ownership, tap seeks on release, drag
                // follows the finger and commits once.
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent()
                            val change = down.changes
                                .firstOrNull() ?: continue
                            if (!change.pressed) continue
                            IslandSliderOwnership.sliderDown()
                            onScrubbing()
                            var last = change.position
                            var moved = false
                            change.consume()
                            scrubMs = miniSeekTargetMs(
                                (last.x / size.width)
                                    .coerceIn(0f, 1f),
                                durationMs
                            )
                            var up = false
                            while (!up) {
                                val event = awaitPointerEvent()
                                val c = event.changes
                                    .firstOrNull() ?: break
                                last = c.position
                                c.consume()
                                onScrubbing()
                                if (c.pressed) {
                                    moved = true
                                    scrubMs = miniSeekTargetMs(
                                        (last.x / size.width)
                                            .coerceIn(0f, 1f),
                                        durationMs
                                    )
                                } else {
                                    up = true
                                }
                            }
                            // Tap and drag both commit exactly
                            // the finger position, once.
                            @Suppress("UNUSED_EXPRESSION") moved
                            scrubMs?.let { target ->
                                committedMs = target
                                onSeekTo(target)
                            }
                            scrubMs = null
                            IslandSliderOwnership.sliderUp()
                        }
                    }
                }
                .semantics { contentDescription = "Seek" }
) {
            val midY = size.height / 2f
            val amp = if (playing && scrubMs == null) 4f else 0f
            val activeEnd = size.width * fraction
            val path = androidx.compose.ui.graphics.Path()
            var x = 0f
            while (x <= activeEnd) {
                val y = midY + amp * kotlin.math.sin(
                    x / 14f + phase
                )
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += 4f
            }
            drawPath(
                path = path,
                color = accent,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 4f,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            )
            drawLine(
                color = fg.copy(alpha = 0.3f),
                start = androidx.compose.ui.geometry.Offset(
                    activeEnd, midY
                ),
                end = androidx.compose.ui.geometry.Offset(
                    size.width, midY
                ),
                strokeWidth = 4f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
            drawCircle(
                color = accent,
                radius = 7f,
                center = androidx.compose.ui.geometry.Offset(
                    activeEnd, midY
                )
            )
        }
        Text(
            text = miniSeekDurationLabel(durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = fg.copy(alpha = 0.7f),
            maxLines = 1,
            modifier = Modifier.width(48.dp)
        )
        Text(
            text = islandSliderReadout(fraction * 100f, "%"),
            style = MaterialTheme.typography.bodySmall,
            color = accent,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp)
                .testTag("island-seek-value")
        )
    }
}

/**
 * vc271 slice 7: customization subset inside the card. The
 * island above this panel IS the live preview — same
 * composable, same settings flow, so preview cannot drift
 * from reality. Export/import JSON via clipboard; reset.
 */
/**
 * vc278 Note 58: true-scale preview (360dp screen mapped to
 * panel width) of pill + card geometry and frost, updating
 * live from the draft while a geometry slider drags.
 */
@Composable
private fun IslandPreviewShape(
    label: String,
    widthDp: Float,
    heightDp: Float,
    cornerDp: Float,
    bg: ComposeColor,
    outline: ComposeColor,
    fg: ComposeColor
) {
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(
                androidx.compose.foundation.shape
                    .RoundedCornerShape(cornerDp.dp)
            )
            .background(bg)
            .border(
                1.dp,
                outline,
                androidx.compose.foundation.shape
                    .RoundedCornerShape(cornerDp.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
internal fun IslandCustomizePreview(
    draft: IslandSettings,
    compact: Boolean = false
) {
    val colors = islandColors(draft)
    val bg = ComposeColor(colors.background).copy(
        alpha = islandSurfaceAlpha(
            ComposeColor(colors.background).alpha,
            draft.opacityPercent
        )
    )
    val fg = ComposeColor(colors.text)
    val outline = ComposeColor(colors.outline)
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            // Compact (landscape) preview keeps its truth but
            // takes less panel height, so the first two slider
            // rows fit whole (vc278 guardian thumb half-cut).
            .padding(vertical = if (compact) 4.dp else 8.dp)
            .testTag("island-customize-preview")
    ) {
        // Landscape: pill and card side by side at half the
        // portrait scale (same relative geometry), one row
        // tall instead of two — the panel viewport then holds
        // the Pill length slider whole.
        val scale = maxWidth.value / if (compact) 720f else 360f
        val pillWidth = draft.pillWidthDp * scale
        val pillHeight = if (compact) {
            18f
        } else {
            maxOf(26f, draft.pillThicknessDp * scale)
        }
        val cardWidth =
            (360f * draft.cardWidthPercent / 100f -
                draft.cardMarginDp * 2f) * scale
        val cardHeight = if (compact) {
            22f
        } else {
            54f * draft.cardScalePercent / 100f
        }
        if (compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation
                    .layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IslandPreviewShape(
                    "Pill", pillWidth, pillHeight, 50f,
                    bg, outline, fg
                )
                Spacer(Modifier.width(12.dp))
                IslandPreviewShape(
                    "Card", cardWidth, cardHeight,
                    draft.cornerRadiusDp, bg, outline, fg
                )
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                IslandPreviewShape(
                    "Pill", pillWidth, pillHeight, 50f,
                    bg, outline, fg
                )
                Spacer(Modifier.height(8.dp))
                IslandPreviewShape(
                    "Card", cardWidth, cardHeight,
                    draft.cornerRadiusDp, bg, outline, fg
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun IslandCustomizePanel() {
    val settings by IslandSettingsStore.settings
        .collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard =
        androidx.compose.ui.platform.LocalClipboardManager.current
    var feedback by remember { mutableStateOf<String?>(null) }
    fun apply(next: IslandSettings) =
        IslandSettingsStore.update(context, next)
    val landscape = androidx.compose.ui.platform
        .LocalConfiguration.current.let {
            it.orientation ==
                Configuration.ORIENTATION_LANDSCAPE ||
                it.screenHeightDp in 1 until 500
        }
    // Fresh scroll position per orientation: a panel scrolled
    // to the bottom in portrait must not open in landscape
    // with its first visible slider row half-clipped under
    // the transport row (guardian re-check defect).
    // vc272 point 5: scroll position kept across reopen.
    // One ScrollState per orientation, kept across reopen.
    val panelScroll = if (landscape) {
        IslandCustomizeScroll.landscapeState
    } else {
        IslandCustomizeScroll.portraitState
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // vc278 integrator: 260dp portrait so header +
            // panel + title + transport + seek + volume fit
            // the portrait card cap without clipping the
            // transport row (picker screenshot proof).
            .heightIn(max = if (landscape) 190.dp else 260.dp)
            // Padding OUTSIDE the scroll viewport: clipped
            // rows can never touch the play button above.
            // vc278 guardian: landscape insets trimmed so the
            // Pill length slider thumb sits whole inside the
            // panel instead of half-cut at its bottom edge.
            .padding(
                start = 18.dp, end = 18.dp,
                top = if (landscape) 8.dp else 10.dp,
                bottom = if (landscape) 6.dp else 10.dp
            )
            .verticalScroll(panelScroll)
            .testTag("island-customize-panel")
    ) {
        Text(
            text = "Island customization",
            style = MaterialTheme.typography.titleSmall,
            color = ComposeColor(islandColors(settings).text),
            maxLines = 1
        )
        // vc278 Note 58: preview truth. Geometry drags update
        // this draft preview live (pill thickness/length,
        // card width/margin/size, corner, frost — none of
        // which were visible in the expanded card before) and
        // apply to the real island on release.
        var draft by remember(settings) {
            mutableStateOf(settings)
        }
        IslandCustomizePreview(draft, compact = landscape)
        IslandSettingSlider(
            label = "Pill thickness", unit = "dp", decimals = 0,
            value = draft.pillThicknessDp,
            range = 40f..60f,
            tag = "island-set-thickness",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(pillThicknessDp = it) }
        IslandSettingSlider(
            label = "Pill length", unit = "dp", decimals = 0,
            value = draft.pillWidthDp,
            range = 140f..320f,
            tag = "island-set-pillwidth",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(pillWidthDp = it) }
        IslandSettingSlider(
            label = "Card width", unit = "%", decimals = 0,
            value = draft.cardWidthPercent,
            range = 80f..100f,
            tag = "island-set-cardwidth",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(cardWidthPercent = it) }
        IslandSettingSlider(
            label = "Card size", unit = "%", decimals = 0,
            value = draft.cardScalePercent,
            range = 60f..100f,
            tag = "island-set-cardscale",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(cardScalePercent = it) }
        IslandSettingSlider(
            label = "Liquid frost", unit = "%", decimals = 0,
            value = settings.opacityPercent,
            range = 35f..100f,
            tag = "island-set-opacity"
        ) { apply(settings.copy(opacityPercent = it)) }
        Text(
            text = "Colours (white first)",
            style = MaterialTheme.typography.labelLarge,
            color = ComposeColor(islandColors(settings).text),
            maxLines = 1
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                IslandAppearance.WHITE, IslandAppearance.LIGHT,
                IslandAppearance.MATERIAL, IslandAppearance.AMOLED,
                IslandAppearance.CUSTOM
            ).forEach { preset ->
                IslandSettingToggle(
                    label = preset.name.lowercase()
                        .replaceFirstChar { it.uppercase() } +
                        if (settings.appearance == preset) " \u2713" else "",
                    tag = "island-set-appearance-" +
                        preset.name.lowercase()
                ) { apply(settings.copy(appearance = preset)) }
            }
        }
        // vc273 point 13: real per-element picker
        // (htmlcolorcodes form) replaces the swatch rows.
        IslandColorPickerPanel(settings) { apply(it) }
        Spacer(Modifier.height(8.dp))
        IslandSettingSlider(
            label = "Card margin", unit = "dp", decimals = 0,
            value = draft.cardMarginDp,
            range = 10f..24f,
            tag = "island-set-margin",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(cardMarginDp = it) }
        IslandSettingSlider(
            label = "Corner radius", unit = "dp", decimals = 0,
            value = draft.cornerRadiusDp,
            range = 12f..40f,
            tag = "island-set-corner",
            onFinished = { apply(draft) }
        ) { draft = draft.copy(cornerRadiusDp = it) }
        IslandSettingSlider(
            label = "Vertical offset", unit = "dp", decimals = 0,
            value = settings.verticalOffsetDp,
            range = 0f..24f,
            tag = "island-set-offset"
        ) { apply(settings.copy(verticalOffsetDp = it)) }
        // vc277 DRAG (Notes 42/62): how to move it, and the
        // way back. The place itself is set by dragging.
        Text(
            text = "Drag the red dot or the card handle to " +
                "move the island. Hold the pill to move it. " +
                "The place is remembered.",
            style = MaterialTheme.typography.labelMedium,
            color = ComposeColor(islandColors(settings).text)
                .copy(alpha = 0.8f),
            modifier = Modifier
                .padding(vertical = 4.dp)
                .testTag("island-set-drag-hint")
        )
        IslandSettingToggle(
            label = "Reset island position",
            tag = "island-set-reset-position"
        ) {
            apply(settings.withDragPositionReset())
            feedback = "Island position reset"
        }
        Spacer(Modifier.height(8.dp))
        IslandSettingSlider(
            label = "Bounce", unit = "%", decimals = 0,
            value = settings.bouncePercent,
            range = 0f..90f,
            tag = "island-set-bounce"
        ) { apply(settings.copy(bouncePercent = it)) }
        IslandSettingSlider(
            label = "Animation speed", unit = "x", decimals = 1,
            value = settings.speedMultiplier,
            range = 0.5f..2.5f,
            tag = "island-set-speed"
        ) { apply(settings.copy(speedMultiplier = it)) }
        IslandSettingSlider(
            label = "Auto-collapse", unit = "s", decimals = 0,
            value = settings.autoCollapseSeconds.toFloat(),
            range = 0f..60f,
            tag = "island-set-autocollapse"
        ) { apply(settings.copy(autoCollapseSeconds = it.toInt())) }
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            IslandSettingToggle(
                label = settings.appearance.name.lowercase()
                    .replaceFirstChar { it.uppercase() },
                tag = "island-set-appearance"
            ) {
                apply(
                    settings.copy(
                        appearance = IslandAppearance.entries[
                            (settings.appearance.ordinal + 1) %
                                IslandAppearance.entries.size
                        ]
                    )
                )
            }
            IslandSettingToggle(
                label = "Album tint ${if (settings.albumTint) "on" else "off"}",
                tag = "island-set-albumtint"
            ) {
                apply(settings.copy(albumTint = !settings.albumTint))
            }
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            IslandSettingToggle(
                label = "Haptics ${if (settings.hapticsEnabled) "on" else "off"}",
                tag = "island-set-haptics"
            ) {
                apply(
                    settings.copy(
                        hapticsEnabled = !settings.hapticsEnabled
                    )
                )
            }
            IslandSettingToggle(
                label = "Hide landscape ${if (settings.hideInLandscape) "on" else "off"}",
                tag = "island-set-hidelandscape"
            ) {
                apply(
                    settings.copy(
                        hideInLandscape = !settings.hideInLandscape
                    )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            IslandSettingToggle(
                label = "Media ${if (settings.mediaActivityEnabled) "on" else "off"}",
                tag = "island-set-media"
            ) {
                apply(
                    settings.copy(
                        mediaActivityEnabled =
                            !settings.mediaActivityEnabled
                    )
                )
            }
            IslandSettingToggle(
                label = "Transfers ${if (settings.transfersActivityEnabled) "on" else "off"}",
                tag = "island-set-transfers"
            ) {
                apply(
                    settings.copy(
                        transfersActivityEnabled =
                            !settings.transfersActivityEnabled
                    )
                )
            }
            IslandSettingToggle(
                label = "Sleep ${if (settings.sleepTimerEnabled) "on" else "off"}",
                tag = "island-set-sleep"
            ) {
                apply(
                    settings.copy(
                        sleepTimerEnabled =
                            !settings.sleepTimerEnabled
                    )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            IslandSettingToggle("Export", "island-set-export") {
                clipboard.setText(
                    androidx.compose.ui.text.AnnotatedString(
                        settings.toJson()
                    )
                )
                feedback = "Exported to clipboard"
            }
            IslandSettingToggle("Import", "island-set-import") {
                val text = clipboard.getText()?.text
                val imported = text?.let {
                    IslandSettings.tryFromJson(it)
                }
                if (imported != null) {
                    apply(imported)
                    feedback = "Imported island settings"
                } else {
                    // Invalid import is a visible no-op, never
                    // a silent reset to defaults.
                    feedback =
                        "Import failed: clipboard is not " +
                            "island settings"
                }
            }
            IslandSettingToggle("Reset", "island-set-reset") {
                IslandSettingsStore.reset(context)
                feedback = "Reset to defaults"
            }
        }
        // vc279 Note 63: many named preset FILES in internal
        // storage, plus export/import through the file picker.
        // Clipboard stays as the quick one-slot route above.
        val presetStore = remember(context) {
            com.drdisagree.teledrive.presentation.island
                .IslandPresetStore.from(context)
        }
        var presetNames by remember { mutableStateOf(presetStore.list()) }
        val exportFileLauncher =
            androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts
                    .CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    val ok = runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(settings.toJson().toByteArray())
                        } != null
                    }.getOrDefault(false)
                    feedback = if (ok) "Exported island settings to file"
                    else "Export failed"
                }
            }
        val importFileLauncher =
            androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts
                    .OpenDocument()
            ) { uri ->
                if (uri != null) {
                    val text = runCatching {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText()
                    }.getOrNull()
                    val imported = text?.let { IslandSettings.tryFromJson(it) }
                    if (imported != null) {
                        apply(imported)
                        feedback = "Imported island settings from file"
                    } else {
                        feedback = "Import failed: file is not island settings"
                    }
                }
            }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Presets (saved as files)",
            style = MaterialTheme.typography.labelLarge,
            color = ComposeColor(islandColors(settings).text),
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp),
            verticalArrangement = androidx.compose.foundation.layout
                .Arrangement.spacedBy(8.dp)
        ) {
            IslandSettingToggle("Save preset", "island-preset-save") {
                val name = presetStore.save(
                    presetStore.nextAutoName(), settings
                )
                presetNames = presetStore.list()
                feedback = if (name != null) "Saved preset $name"
                else "Preset could not be saved"
            }
            IslandSettingToggle("Export file", "island-preset-export-file") {
                exportFileLauncher.launch("island-settings.json")
            }
            IslandSettingToggle("Import file", "island-preset-import-file") {
                importFileLauncher.launch(arrayOf("application/json", "*/*"))
            }
            presetNames.forEach { name ->
                IslandSettingToggle(name, "island-preset-$name") {
                    val loaded = presetStore.load(name)
                    if (loaded != null) {
                        apply(loaded)
                        feedback = "Applied preset $name"
                    } else {
                        feedback = "Preset $name could not be read"
                    }
                }
                IslandSettingToggle("Delete $name", "island-preset-delete-$name") {
                    val deleted = presetStore.delete(name)
                    presetNames = presetStore.list()
                    feedback = if (deleted) "Deleted preset $name"
                    else "Preset $name could not be deleted"
                }
            }
        }
        feedback?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelMedium,
                color = ComposeColor(islandColors(settings).text).copy(alpha = 0.85f),
                modifier = Modifier.testTag("island-set-feedback")
            )
        }
    }
}

internal object IslandCustomizeScroll {
    val portraitState = androidx.compose.foundation.ScrollState(0)
    val landscapeState = androidx.compose.foundation.ScrollState(0)
}

/** Compact slider track: thin, thumb contained, no stop dot. */
@Composable
private fun IslandSliderTrack(fraction: Float) {
    val cols = islandColors(
        IslandSettingsStore.settings.collectAsStateWithLifecycle().value
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(
                androidx.compose.foundation.shape
                    .RoundedCornerShape(50.dp)
            )
            .background(ComposeColor(cols.text).copy(alpha = 0.3f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(50.dp)
                )
                .background(ComposeColor(cols.accent))
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun IslandSettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tag: String,
    unit: String = "",
    decimals: Int = 0,
    // vc278 Notes 18/58: geometry sliders report drags to a
    // draft preview and apply only on release, so the card
    // never resizes under the finger and remaps the value.
    onFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit
) {
    val fg = ComposeColor(
        islandColors(
            IslandSettingsStore.settings
                .collectAsStateWithLifecycle().value
        ).text
    )
    var dragging by remember(tag) { mutableStateOf(false) }
    var localValue by remember(tag) { mutableFloatStateOf(value) }
    LaunchedEffect(value) {
        if (!dragging) localValue = value
    }
    // vc278 Note 57: stacked row — label + readout above a
    // full-width slider, usable even at minimum card width
    // (the old 118dp label + 56dp readout left a stub track).
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (label == "Auto-collapse") {
                    islandAutoCollapseReadout(localValue.toInt())
                } else {
                    islandSliderReadout(localValue, unit, decimals)
                },
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = Modifier.testTag("$tag-value")
            )
        }
        Slider(
            value = localValue.coerceIn(
                range.start, range.endInclusive
            ),
            onValueChange = { next ->
                // Customize sliders own their gesture too:
                // dragging one never flips the island page
                // or scrolls the panel.
                IslandSliderOwnership.sliderDown()
                dragging = true
                localValue = next
                onChange(next)
            },
            onValueChangeFinished = {
                dragging = false
                IslandSliderOwnership.sliderUp()
                onFinished?.invoke()
            },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = fg,
                activeTrackColor = fg,
                inactiveTrackColor = fg.copy(alpha = 0.3f)
            ),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(
                            androidx.compose.foundation.shape
                                .CircleShape
                        )
                        .background(fg)
                )
            },
            track = {
                IslandSliderTrack(
                    (localValue - range.start) /
                        (range.endInclusive - range.start)
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .semantics { contentDescription = label }
                .testTag(tag)
        )
    }
}

@Composable
private fun IslandSettingToggle(
    label: String,
    tag: String,
    onTap: () -> Unit
) {
    val fg = ComposeColor(
        islandColors(
            IslandSettingsStore.settings
                .collectAsStateWithLifecycle().value
        ).text
    )
    // Guardian vc279: pressed feedback must be a real, visible
    // frame — the pill deepens while held (animated, clipped
    // to its own rounded shape, never a rectangular box).
    val interaction = remember {
        androidx.compose.foundation.interaction
            .MutableInteractionSource()
    }
    val pressed by interaction.collectIsPressedAsState()
    val pillAlpha by androidx.compose.animation.core
        .animateFloatAsState(
            targetValue = if (pressed) 0.38f else 0.18f,
            animationSpec = tween(durationMillis = 120),
            label = "island-chip-pressed"
        )
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(
                androidx.compose.foundation.shape.RoundedCornerShape(
                    50.dp
                )
            )
            .background(fg.copy(alpha = pillAlpha))
            .clickable(
                interactionSource = interaction,
                indication = null
            ) { onTap() }
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag)
    )
}


/** "Artist - Title.mp3" -> (Title, Artist); else (title, null). */
internal fun islandTitleArtist(
    rawTitle: String
): Pair<String, String?> {
    val clean = islandFileDisplayName(
        rawTitle.substringBeforeLast('.', rawTitle)
    )
    val sep = clean.indexOf(" - ")
    if (sep <= 0) return clean to null
    val artist = clean.substring(0, sep).trim()
    val title = clean.substring(sep + 3).trim()
    return if (artist.isEmpty() || title.isEmpty()) {
        clean to null
    } else {
        title to artist
    }
}

/**
 * vc271 guardian fix: sleep set/clear FROM the card. Preset
 * chips arm the session deadline (expiry pauses in
 * IslandPlayer); Off clears. Countdown chip rides beside.
 */
@Composable
private fun IslandSleepRow(
    parked: com.drdisagree.teledrive.presentation.preview
        .BackgroundPlaybackController.ParkedPlayback,
    onChanged: () -> Unit
) {
    val session = parked.session ?: return
    val fg = ComposeColor(
        islandColors(
            IslandSettingsStore.settings
                .collectAsStateWithLifecycle().value
        ).text
    )
    var armed by remember(parked) {
        mutableStateOf(session.sleepTimerDeadlineMillis > 0L)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("island-sleep-row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout
            .Arrangement.spacedBy(6.dp)
    ) {
        // Armed chip already reads "Sleep m:ss"; keeping the
        // leading label too overflowed the 360dp card and
        // clipped the countdown (guardian re-check defect).
        if (!armed) {
            Text(
                text = "Sleep",
                style = MaterialTheme.typography.labelMedium,
                color = fg.copy(alpha = 0.8f),
                maxLines = 1,
                softWrap = false
            )
        }
        listOf(5, 15, 30).forEach { minutes ->
            Text(
                text = "${minutes}m",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                modifier = Modifier
                    .clip(
                        androidx.compose.foundation.shape
                            .RoundedCornerShape(50.dp)
                    )
                    .background(
                        fg.copy(alpha = 0.16f)
                    )
                    .clickable {
                        session.sleepTimerPresetMinutes = minutes
                        session.sleepTimerDeadlineMillis =
                            System.currentTimeMillis() +
                                minutes * 60_000L
                        armed = true
                        onChanged()
                    }
                    .semantics {
                        contentDescription =
                            "Sleep timer $minutes minutes"
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("island-sleep-set-$minutes")
            )
        }
        Text(
            text = "Off",
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            modifier = Modifier
                .clip(
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(50.dp)
                )
                .background(
                    fg.copy(alpha = 0.16f)
                )
                .clickable {
                    session.sleepTimerDeadlineMillis = 0L
                    session.sleepTimerPresetMinutes = 0
                    armed = false
                    onChanged()
                }
                .semantics {
                    contentDescription = "Sleep timer off"
                }
                .padding(horizontal = 8.dp, vertical = 5.dp)
                .testTag("island-sleep-clear")
        )
        if (armed) {
            IslandSleepChip(parked, trailingSpacer = false)
        }
    }
}

/** Sleep countdown chip, collapsed pill + expanded header. */
@Composable
private fun IslandSleepChip(
    parked: com.drdisagree.teledrive.presentation.preview
        .BackgroundPlaybackController.ParkedPlayback,
    trailingSpacer: Boolean = true
) {
    val sleepDeadline = parked.session?.sleepTimerDeadlineMillis ?: 0L
    if (sleepDeadline <= System.currentTimeMillis()) return
    var sleepNow by remember(parked) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(sleepDeadline) {
        while (System.currentTimeMillis() < sleepDeadline) {
            sleepNow = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }
    val leftSec = ((sleepDeadline - sleepNow) / 1000).coerceAtLeast(0)
    Text(
        text = "Sleep %d:%02d".format(leftSec / 60, leftSec % 60),
        style = MaterialTheme.typography.labelMedium,
        color = ComposeColor(
            islandColors(
                IslandSettingsStore.settings
                    .collectAsStateWithLifecycle().value
            ).text
        ),
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50.dp))
            .background(
                ComposeColor(
                    islandColors(
                        IslandSettingsStore.settings
                            .collectAsStateWithLifecycle().value
                    ).text
                ).copy(alpha = 0.22f)
            )
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .testTag("island-sleep-timer")
    )
    if (trailingSpacer) {
        Spacer(Modifier.width(7.dp))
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
                    .background(
                    ComposeColor(
                        islandColors(
                            IslandSettingsStore.settings
                                .collectAsStateWithLifecycle().value
                        ).accent
                    )
                )
            )
        }
    }
}

/**
 * vc270: the way back after the mini bar's (x) hid it — a small
 * pill at the island's top spot. Playback
 * never stopped; tapping brings the bar back exactly as it was.
 */
/**
 * vc275 (Notes 44+45): the always-present red dot. 10dp visual
 * + small chevron-down (standing dot+arrow rule) inside a 48dp
 * tap target, circular clip, no shadow, pressed tint clipped to
 * the circle (never a rectangular box). Static at idle: no
 * pulse, no badge, nothing demanding attention.
 */
@Composable
internal fun IslandDot(
    modifier: Modifier = Modifier,
    contentDescription: String = "Show island",
    onTap: () -> Unit
) {
    val colors = islandColors(
        IslandSettingsStore.settings.collectAsStateWithLifecycle().value
    )
    val reducedMotion = LocalReducedMotion.current
    // vc277 DRAG (Note 42/62): the dot itself drags directly
    // anywhere above the bottom nav; a clean tap still opens
    // the island at the dragged place. Pressed tint is
    // clipped to the circle — never a rectangular box.
    var dotPressed by remember { mutableStateOf(false) }
    val dotPressAlpha by androidx.compose.animation.core
        .animateFloatAsState(
            targetValue = if (dotPressed) 0.14f else 0f,
            animationSpec = tween(
                if (reducedMotion) 0 else 120
            ),
            label = "island-dot-pressed"
        )
    Box(
        modifier = modifier
            .size(IslandHiddenDot.TAP_DP.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(
                ComposeColor(colors.dot)
                    .copy(alpha = dotPressAlpha),
                androidx.compose.foundation.shape.CircleShape
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(
                            androidx.compose.ui.input.pointer
                                .PointerEventPass.Initial
                        )
                        dotPressed = event.changes
                            .any { it.pressed }
                    }
                }
            }
            .islandMoveDrag(onTap = onTap)
            .semantics {
                this.contentDescription =
                    "$contentDescription. Drag to move island"
                onClick {
                    onTap()
                    true
                }
            }
            .testTag("island-hidden-dot"),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(IslandHiddenDot.VISUAL_DP.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(ComposeColor(colors.dot))
                    .border(
                        1.dp,
                        ComposeColor(colors.outline),
                        androidx.compose.foundation.shape.CircleShape
                    )
                    .testTag("island-hidden-dot-visual")
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = ComposeColor(colors.dot),
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
internal fun MiniPlayerShowPill(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    navVisible: Boolean,
    modifier: Modifier = Modifier
) {
    // vc273 point 8: hidden = tiny visible dot (10dp, dot
    // element colour, no arrow, no shadow box) inside the
    // same generous 48dp tap area. Tap reveals.
    val colors = islandColors(
        IslandSettingsStore.settings.collectAsStateWithLifecycle().value
    )
    Box(modifier = modifier.testTag("mini-player-show-pill")) {
    Box(
        modifier = Modifier
            .size(IslandHiddenDot.TAP_DP.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .islandMoveDrag(
                onTap = { controller.showMiniBar() }
            )
            .semantics {
                contentDescription =
                    "Show player island. Drag to move island"
                onClick {
                    controller.showMiniBar()
                    true
                }
            }
            .testTag("island-hidden-dot"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(IslandHiddenDot.VISUAL_DP.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(ComposeColor(colors.dot))
                .border(
                    1.dp,
                    ComposeColor(colors.outline),
                    androidx.compose.foundation.shape.CircleShape
                )
                .testTag("island-hidden-dot-visual")
        )
    }
    }
}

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
            val miniCanNext = controller.canAdvanceNext()
            IconButton(
                onClick = {
                    val result = controller.requestNext()
                    if (result != com.drdisagree.teledrive
                            .presentation.preview
                            .AdvanceRequestResult.ACCEPTED
                    ) {
                        controller.noteAdvanceNotice(
                            "Next unavailable here — still on this one"
                        )
                    }
                    playing = parked.isPlaying()
                },
                enabled = miniCanNext,
                modifier = Modifier
                    .semantics {
                        contentDescription = if (miniCanNext) {
                            "Next"
                        } else {
                            "Next unavailable: last in queue"
                        }
                    }
                    .testTag("mini-player-next")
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
