package com.drdisagree.teledrive.presentation.preview

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.graphics.drawable.Icon
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.presentation.MainActivity
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * vc258: the missing media foreground service.
 *
 * Root cause of the background stall (Pranto, vc257): there was NO
 * playback foreground service, no wake mode, no media session and no
 * audio-focus handling anywhere — background playback was only a
 * parked ExoPlayer in a cached process. Switching apps demoted the
 * process, Android/the OEM throttled CPU + network, the buffer
 * drained, playback sat on "loading", and returning to the app
 * restored priority so it loaded again. vc257 did not cause this;
 * the protection simply never existed.
 *
 * This service is started while the app is still foreground (when a
 * full player registers with the background toggle ON, and when a
 * player parks), so Android 12+'s background-FGS-start ban never
 * applies. It holds:
 *  - a mediaPlayback foreground notification (title, previous,
 *    play/pause, next, stop; tap opens the app) — also the visible fail-safe: if the
 *    app is frozen/restricted (e.g. Hail), the notification and the
 *    music disappear together instead of silent in-app loading;
 *  - a Media3 [MediaSession] over the live player for lock-screen /
 *    QS / Bluetooth controls, rebuilt when the player instance
 *    changes and released with the service.
 * A 1 s main-thread poll reads the controller's live lambdas and
 * stops the service when [BackgroundPlaybackPolicy.playbackServiceShouldRun]
 * says nothing needs protecting any more (full player paused/gone
 * with nothing parked). A parked session keeps the service so the
 * notification can resume it.
 */
class PlaybackForegroundService : Service(), KoinComponent {

    private val controller: BackgroundPlaybackController by inject()
    private val handler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private var sessionPlayer: Player? = null
    private var lastNotificationKey: String? = null
    /** Guardian fix: true once startForeground has run this instance. */
    private var foregroundStarted = false
    /**
     * vc260 slice D: wake locks held across an advance — from the
     * ENDED request, through content resolution (CPU + Wi-Fi must
     * not sleep mid-resolve), until the swapped player reaches
     * READY (or ENDED/error, or the cap below). ExoPlayer's own
     * WAKE_MODE_NETWORK covers steady playback; the gap it does not
     * cover is exactly ended -> resolve -> prepare.
     */
    private var advanceWakeLock: PowerManager.WakeLock? = null
    private var advanceWifiLock: WifiManager.WifiLock? = null
    private var advanceWakeUntilReady = false
    private var advanceWakeSinceMs = 0L

    private val poll = object : Runnable {
        override fun run() {
            if (!refresh()) return
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Guardian fix (crash): foreground FIRST, synchronously.
        // registerActive starts this service regardless of play state
        // (paused mini-player reclaim, ended track, quick open/close),
        // and refresh() may decide nothing needs protecting and
        // stopSelf immediately. Android 12+ throws
        // ForegroundServiceDidNotStartInTimeException if a started FGS
        // stops without ever calling startForeground, so the generic
        // notification goes up before any refresh/stop decision.
        ensureForegroundFirst()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Same guarantee on every start, before actions/refresh.
        ensureForegroundFirst()
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_STOP -> stopPlayback()
            // vc260 slice D: notification Next/Previous are the same
            // controller advance lambdas ENDED and the mini use.
            ACTION_NEXT -> {
                controller.requestNext()
                lastNotificationKey = null
            }
            ACTION_PREVIOUS -> {
                controller.requestPrevious()
                lastNotificationKey = null
            }
        }
        if (!refresh()) return START_NOT_STICKY
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        updateWakeLocks(hold = false)
        releaseSession()
        super.onDestroy()
    }

    private fun ensureForegroundFirst() {
        if (foregroundStarted) return
        foregroundStarted = true
        val title = controller.active?.title ?: controller.parked?.title
            ?: "Pranto Drive"
        startForegroundCompat(
            buildNotification(
                title, isPlaying = false, isBuffering = false,
                fileId = controller.active?.fileId
                    ?: controller.parked?.fileId
            )
        )
        // Force the next refresh to post the real title/state/style.
        lastNotificationKey = null
    }

    /** Returns false when the service stopped itself. */
    private fun refresh(): Boolean {
        val active = controller.active
        val parked = controller.parked
        val playWhenReady = active?.playWhenReady?.invoke()
            ?: parked?.let { (it.player as? Player)?.playWhenReady }
            ?: false
        val isPlaying = active?.isPlaying?.invoke() ?: parked?.isPlaying?.invoke() ?: false
        val isBuffering = active?.isBuffering?.invoke()
            ?: parked?.isBuffering?.invoke() ?: false
        val shouldRun = BackgroundPlaybackPolicy.playbackServiceShouldRun(
            hasActivePlayer = active != null,
            hasParkedPlayback = parked != null,
            playWhenReady = playWhenReady,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            advancePending = controller.advancePending
        )
        if (!shouldRun) {
            SafeLog.d(TAG, "playback service stopping: nothing to protect")
            updateWakeLocks(hold = false)
            releaseSession()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return false
        }
        val title = active?.title ?: parked?.title ?: "Pranto Drive"
        val fileId = active?.fileId ?: parked?.fileId
        val player = (active?.player ?: parked?.player) as? Player
        updateSession(player)
        // vc260 slice D: hold CPU/Wi-Fi across the advance until the
        // swapped player is READY (capped, so a wedged resolve can
        // never pin the locks forever).
        val nowMs = System.currentTimeMillis()
        if (controller.advancePending) {
            if (!advanceWakeUntilReady) advanceWakeSinceMs = nowMs
            advanceWakeUntilReady = true
        }
        val playerSettled = player == null ||
            player.playbackState == Player.STATE_READY ||
            player.playbackState == Player.STATE_ENDED ||
            player.playerError != null
        val holdWake = controller.advancePending ||
            (advanceWakeUntilReady && !playerSettled &&
                nowMs - advanceWakeSinceMs < ADVANCE_WAKE_CAP_MS)
        if (!holdWake) advanceWakeUntilReady = false
        updateWakeLocks(holdWake)
        val advancePending = controller.advancePending
        val hasNext = controller.canAdvanceNext()
        val hasPrevious = controller.canAdvancePrevious()
        val key = "$title|$fileId|$isPlaying|$isBuffering|" +
            "${mediaSession != null}" +
            "|$advancePending|$hasNext|$hasPrevious"
        if (key != lastNotificationKey) {
            lastNotificationKey = key
            startForegroundCompat(
                buildNotification(
                    title = title,
                    fileId = fileId,
                    isPlaying = isPlaying,
                    // An advance in flight is loading the next song.
                    isBuffering = isBuffering || advancePending,
                    hasNext = hasNext,
                    hasPrevious = hasPrevious
                )
            )
        }
        return true
    }

    private fun togglePlayPause() {
        // vc260 slice D: pause during an advance cancels it — the
        // next song must not start playing over the user's pause.
        if (controller.advancePending) controller.cancelAdvance()
        val active = controller.active
        val parked = controller.parked
        when {
            active != null ->
                if (active.isPlaying() || active.playWhenReady()) active.pause()
                else active.play()
            parked != null ->
                if (parked.isPlaying()) parked.pause() else parked.play()
        }
        lastNotificationKey = null
    }

    private fun stopPlayback() {
        controller.cancelAdvance()
        val active = controller.active
        if (active != null) {
            // The full player UI owns closing; from the notification
            // we pause it (the poll then stops the service).
            active.pause()
        } else {
            controller.stopParked()
        }
        lastNotificationKey = null
    }

    private fun updateSession(player: Player?) {
        if (player === sessionPlayer) return
        releaseSession()
        if (player != null) {
            mediaSession = runCatching {
                MediaSession.Builder(this, player)
                    .setId(SESSION_ID)
                    // vc278 (Note 85): QS/lock-screen tap opens
                    // inside the player too, same destination.
                    .setSessionActivity(
                        PendingIntent.getActivity(
                            this,
                            REQUEST_OPEN,
                            Intent(
                                this, MainActivity::class.java
                            ).apply {
                                val destination =
                                    playbackNotificationDestination(
                                        controller.active?.fileId
                                            ?: controller.parked
                                                ?.fileId
                                    )
                                if (destination != null) {
                                    action = AppNotifications
                                        .ACTION_OPEN_DESTINATION
                                    putExtra(
                                        AppNotifications
                                            .EXTRA_DESTINATION,
                                        destination
                                    )
                                }
                                flags =
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or
                                PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                    // vc260 slice D: the player holds one item, so
                    // seek-to-next/previous are not player commands
                    // by default. Advertise them and route them to
                    // the same controller advance the notification
                    // actions use — lock screen / QS / Bluetooth
                    // Next-Previous move the queue, not the item.
                    .setCallback(object : MediaSession.Callback {
                        override fun onConnect(
                            session: MediaSession,
                            controllerInfo: MediaSession.ControllerInfo
                        ): MediaSession.ConnectionResult {
                            val playerCommands =
                                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                                    .buildUpon()
                                    .add(Player.COMMAND_SEEK_TO_NEXT)
                                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                                    .build()
                            return MediaSession.ConnectionResult
                                .AcceptedResultBuilder(session)
                                .setAvailablePlayerCommands(playerCommands)
                                .build()
                        }

                        override fun onPlayerCommandRequest(
                            session: MediaSession,
                            controllerInfo: MediaSession.ControllerInfo,
                            playerCommand: Int
                        ): Int = when (playerCommand) {
                            Player.COMMAND_SEEK_TO_NEXT -> {
                                controller.requestNext()
                                SessionResult.RESULT_SUCCESS
                            }
                            Player.COMMAND_SEEK_TO_PREVIOUS -> {
                                controller.requestPrevious()
                                SessionResult.RESULT_SUCCESS
                            }
                            else -> super.onPlayerCommandRequest(
                                session, controllerInfo, playerCommand
                            )
                        }
                    })
                    .build()
            }.onFailure { SafeLog.w(TAG, "media session build failed: ${it.message}") }
                .getOrNull()
            sessionPlayer = if (mediaSession != null) player else null
        }
    }

    /** Acquires/releases the advance wake + Wi-Fi locks together. */
    private fun updateWakeLocks(hold: Boolean) {
        runCatching {
            if (hold) {
                val wakeLock = advanceWakeLock ?: run {
                    val power = getSystemService(PowerManager::class.java)
                    power?.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "PrantoDrive:advance"
                    )?.apply { setReferenceCounted(false) }
                        .also { advanceWakeLock = it }
                }
                // Timeout as a backstop; refresh re-acquires while held.
                wakeLock?.acquire(ADVANCE_WAKE_CAP_MS)
                val wifiLock = advanceWifiLock ?: run {
                    val wifi = applicationContext
                        .getSystemService(WifiManager::class.java)
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL
                    }
                    wifi?.createWifiLock(mode, "PrantoDrive:advance")
                        ?.apply { setReferenceCounted(false) }
                        .also { advanceWifiLock = it }
                }
                if (wifiLock?.isHeld != true) wifiLock?.acquire()
            } else {
                if (advanceWakeLock?.isHeld == true) advanceWakeLock?.release()
                if (advanceWifiLock?.isHeld == true) advanceWifiLock?.release()
            }
        }.onFailure {
            SafeLog.w(TAG, "advance wake lock update failed: ${it.message}")
        }
    }

    private fun releaseSession() {
        runCatching { mediaSession?.release() }
        mediaSession = null
        sessionPlayer = null
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { SafeLog.w(TAG, "startForeground failed: ${it.message}") }
    }

    private fun buildNotification(
        title: String,
        isPlaying: Boolean,
        isBuffering: Boolean,
        hasNext: Boolean = false,
        hasPrevious: Boolean = false,
        fileId: String? = null
    ): Notification {
        ensureChannel()
        // vc278 (Note 85): tap opens INSIDE the player for the
        // live file (audio/video), cold/background/locked —
        // the preview destination MainActivity/TeleDriveApp
        // already route, reclaiming the parked player. The old
        // bare CLEAR_TOP open landed wherever the app was (or
        // nowhere visible) and read as "tap does nothing".
        val destination = playbackNotificationDestination(fileId)
        val openIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java).apply {
                if (destination != null) {
                    action = AppNotifications.ACTION_OPEN_DESTINATION
                    putExtra(
                        AppNotifications.EXTRA_DESTINATION,
                        destination
                    )
                    data = android.net.Uri.parse(
                        "teledrive://playback/$fileId"
                    )
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        // Platform Notification + MediaStyle carrying the Media3
        // session's platform token, so lock-screen/QS media controls
        // bind to the same session (guardian: claim must match code).
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(
                when {
                    isBuffering -> "Loading…"
                    isPlaying -> "Playing"
                    else -> "Paused"
                }
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
        // vc260 slice D: Previous / Play-Pause / Next / Stop. Next
        // and Previous appear only when a queue handler can move
        // (Previous always can — restart fallback); compact view
        // shows the transport trio, never Stop.
        var actionIndex = 0
        val compactIndices = mutableListOf<Int>()
        if (hasPrevious) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_pip_previous),
                    "Previous",
                    serviceIntent(ACTION_PREVIOUS, REQUEST_PREVIOUS)
                ).build()
            )
            compactIndices.add(actionIndex++)
        }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(
                    this,
                    if (isPlaying) R.drawable.ic_pip_pause
                    else R.drawable.ic_pip_play
                ),
                if (isPlaying) "Pause" else "Play",
                serviceIntent(ACTION_PLAY_PAUSE, REQUEST_PLAY_PAUSE)
            ).build()
        )
        compactIndices.add(actionIndex++)
        if (hasNext) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_pip_next),
                    "Next",
                    serviceIntent(ACTION_NEXT, REQUEST_NEXT)
                ).build()
            )
            compactIndices.add(actionIndex++)
        }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_notification),
                "Stop",
                serviceIntent(ACTION_STOP, REQUEST_STOP)
            ).build()
        )
        mediaSession?.platformToken?.let { token ->
            builder.setStyle(
                Notification.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(
                        *compactIndices.toIntArray()
                    )
            )
        }
        return builder.build()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, PlaybackForegroundService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Background playback controls" }
            )
        }
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 25801
        private const val SESSION_ID = "pranto-drive-playback"
        private const val POLL_MS = 1_000L
        private const val REQUEST_OPEN = 25802
        private const val REQUEST_PLAY_PAUSE = 25803
        private const val REQUEST_STOP = 25804
        private const val REQUEST_NEXT = 25805
        private const val REQUEST_PREVIOUS = 25806
        /** Cap on holding advance wake locks for one advance. */
        private const val ADVANCE_WAKE_CAP_MS = 120_000L
        const val ACTION_PLAY_PAUSE = "com.drdisagree.teledrive.playback.PLAY_PAUSE"
        const val ACTION_STOP = "com.drdisagree.teledrive.playback.STOP"
        const val ACTION_NEXT = "com.drdisagree.teledrive.playback.NEXT"
        const val ACTION_PREVIOUS = "com.drdisagree.teledrive.playback.PREVIOUS"
    }
}

/** Production [PlaybackServiceStarter]: starts/stops the FGS above. */
class AndroidPlaybackServiceStarter(
    private val context: Context
) : PlaybackServiceStarter {

    override fun start(title: String, isAudio: Boolean) {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, PlaybackForegroundService::class.java)
            )
        }.onFailure {
            // Visible in log, never silent: without the service the
            // process can be throttled in background (the vc257 stall).
            SafeLog.w("PlaybackService", "FGS start failed: ${it.message}")
        }
    }

    override fun stop() {
        runCatching {
            context.stopService(Intent(context, PlaybackForegroundService::class.java))
        }
    }
}
