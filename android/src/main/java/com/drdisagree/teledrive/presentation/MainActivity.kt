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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_expand
import com.drdisagree.teledrive.resources.player_pause
import com.drdisagree.teledrive.resources.player_play
import com.drdisagree.teledrive.resources.player_stop_background_playback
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
            CompositionLocalProvider(LocalAndroidLayout provides true) {
                ProvidePlatformActions(
                    // vc186 A6: the floating transfer widget's tap lands here;
                    // TeleDriveApp already navigates to Route.Transfers for
                    // this destination (the transfers-notification route).
                    onOpenTransfers = {
                        destination.value = AppNotifications.DESTINATION_TRANSFERS
                    }
                ) {
                    // vc200 Item 8: the mini-player bar is hosted HERE,
                    // above the shared app UI (TeleDriveApp itself is
                    // untouched), and exists only while the master toggle
                    // is ON and a parked track exists with no full player
                    // on screen (BackgroundPlaybackPolicy).
                    val appPrefs by settingsRepository.preferences
                        .collectAsStateWithLifecycle(
                            initialValue = com.drdisagree.teledrive.domain.model.UserPreferences()
                        )
                    // vc235 Arc floating player (blueprint PiP smart
                    // corners): a parked VIDEO under the Arc video
                    // theme floats as a draggable corner window over
                    // the app instead of the mini-player bar. Audio,
                    // stock video, or a parked handle that is not an
                    // ExoPlayer keep MiniPlayerBar exactly as before.
                    val parkedPlayback = backgroundPlaybackController.parked
                    val arcFloatingPlayer =
                        if (backgroundPlaybackController.miniPlayerVisible(
                                toggleOn = appPrefs.backgroundPlayback
                            ) && parkedPlayback != null && !parkedPlayback.isAudio &&
                            appPrefs.videoPlayerStyle == "ARC"
                        ) {
                            parkedPlayback.player as? ExoPlayer
                        } else {
                            null
                        }
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f)) {
                            TeleDriveApp(
                                pendingShare = pendingShare,
                                notificationDestination =
                                    destination.collectAsStateWithLifecycle().value,
                                onDestinationHandled = { destination.value = null }
                            )
                            if (parkedPlayback != null && arcFloatingPlayer != null) {
                                ArcFloatingPlayer(
                                    controller = backgroundPlaybackController,
                                    parked = parkedPlayback,
                                    player = arcFloatingPlayer,
                                    onOpen = { fileId ->
                                        destination.value =
                                            com.drdisagree.teledrive.core.common
                                                .NotificationDestinations.preview(fileId)
                                    },
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                )
                            }
                        }
                        if (arcFloatingPlayer == null &&
                            backgroundPlaybackController.miniPlayerVisible(
                                toggleOn = appPrefs.backgroundPlayback
                            )
                        ) {
                            MiniPlayerBar(
                                controller = backgroundPlaybackController,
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
 * vc200 Item 8: the persistent now-playing bar for a parked track —
 * title, play/pause, and close (stop + release). Tapping the bar opens
 * the full player for the parked file through TeleDriveApp's
 * notification-destination seam ("preview:<fileId>", handled in
 * TeleDriveApp), and MediaPlayer then reclaims the SAME parked player
 * (position and play state preserved); reopening the file from
 * Files/Gallery/Search reclaims it the same way.
 */
@Composable
private fun MiniPlayerBar(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    onOpen: (String) -> Unit
) {
    val parked = controller.parked ?: return
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    LaunchedEffect(parked) {
        while (true) {
            playing = parked.isPlaying()
            kotlinx.coroutines.delay(500L)
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpen(parked.fileId) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = Icons.Filled.MusicNote, contentDescription = null)
                Text(
                    text = parked.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
            // vc238 item 12: Previous for the parked track — the
            // shared seam's restart branch (no queue while parked).
            IconButton(
                onClick = {
                    parked.restart()
                    playing = parked.isPlaying()
                },
                modifier = Modifier.testTag("mini-player-prev")
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(Res.string.preview_previous)
                )
            }
            IconButton(
                onClick = {
                    if (parked.isPlaying()) parked.pause() else parked.play()
                    playing = parked.isPlaying()
                }
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playing) Res.string.player_pause else Res.string.player_play
                    )
                )
            }
            IconButton(
                onClick = { controller.stopParked() }
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(Res.string.player_stop_background_playback)
                )
            }
        }
    }
}

/**
 * vc235 Arc floating player — the blueprint's PiP smart corners as an
 * in-app overlay for a parked VIDEO under the Arc video theme (the
 * system PiP window keeps its own three RemoteActions; this replaces
 * only the mini-player bar while the app is in front). A 252dp 16:9
 * rounded window parked bottom-end above the navigation bar,
 * draggable anywhere (loosely clamped so it can never be lost
 * off-screen), with gradient scrims and four corner buttons —
 * expand (top-left, reopens the full player and reclaims this same
 * player), close (top-right, stop + release), −5s / +5s (bottom
 * corners) — and a centre play/pause toggle polling the parked
 * state exactly like [MiniPlayerBar]. The PlayerView binds the
 * parked ExoPlayer with no controller of its own and detaches on
 * dispose, so reclaiming or closing never leaves a dead surface
 * attached.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun ArcFloatingPlayer(
    controller: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController,
    parked: com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController.ParkedPlayback,
    player: ExoPlayer,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var playing by remember(parked) { mutableStateOf(parked.isPlaying()) }
    LaunchedEffect(parked) {
        while (true) {
            playing = parked.isPlaying()
            kotlinx.coroutines.delay(500L)
        }
    }
    var dragOffset by remember(parked) { mutableStateOf(IntOffset.Zero) }
    Box(
        modifier = modifier
            .navigationBarsPadding()
            .padding(end = 12.dp, bottom = 84.dp)
            .offset { dragOffset }
            .width(252.dp)
            .aspectRatio(16f / 9f)
            .shadow(12.dp, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(ComposeColor.Black)
            .pointerInput(parked) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    // Loose clamp: the window may roam the screen but
                    // never fully off it (bottom-end is home, so up
                    // and left are the long directions).
                    dragOffset = IntOffset(
                        (dragOffset.x + dragAmount.x.roundToInt())
                            .coerceIn(-size.width * 3, size.width / 2),
                        (dragOffset.y + dragAmount.y.roundToInt())
                            .coerceIn(-size.height * 6, size.height / 2)
                    )
                }
            }
            .testTag("arc-floating-player")
    ) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    this.player = player
                }
            },
            update = { playerView ->
                if (playerView.player !== player) playerView.player = player
            },
            onRelease = { playerView -> playerView.player = null },
            modifier = Modifier.fillMaxSize()
        )
        // Gradient scrims so the corner buttons stay readable over
        // bright frames.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 4.5f)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(ComposeColor.Black.copy(alpha = 0.55f), ComposeColor.Transparent)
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
                        listOf(ComposeColor.Transparent, ComposeColor.Black.copy(alpha = 0.55f))
                    )
                )
        )
        IconButton(
            onClick = { onOpen(parked.fileId) },
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(40.dp)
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
                .size(40.dp)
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
                .size(40.dp)
                .testTag("arc-floating-back5")
        ) {
            Icon(
                imageVector = Icons.Filled.Replay5,
                contentDescription = "Back 5 seconds",
                tint = ComposeColor.White
            )
        }
        // vc238 item 12: Previous for the parked video — the shared
        // seam's restart branch, beside the -5 s corner button.
        IconButton(
            onClick = {
                parked.restart()
                playing = parked.isPlaying()
            },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 40.dp)
                .size(40.dp)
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
                .size(40.dp)
                .testTag("arc-floating-fwd5")
        ) {
            Icon(
                imageVector = Icons.Filled.Forward5,
                contentDescription = "Forward 5 seconds",
                tint = ComposeColor.White
            )
        }
        IconButton(
            onClick = {
                if (parked.isPlaying()) parked.pause() else parked.play()
                playing = parked.isPlaying()
            },
            modifier = Modifier
                .align(Alignment.Center)
                .size(52.dp)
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
}
