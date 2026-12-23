package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * vc200 Item 8: background playback — the pure decisions and the
 * app-level controller that owns a PARKED player.
 *
 * Diagnosis of the old behaviour (proven from code): the Settings toggle
 * wrote `UserPreferences.backgroundPlayback`, PreviewViewModel exposed
 * it, and PreviewScreen passed it into MediaPlayer — but MediaPlayer's
 * ON_STOP observer was registered in `DisposableEffect(lifecycleOwner)`
 * while closing over the `player` value of the FIRST composition, when
 * the holder was still null (the player is built later, in a
 * LaunchedEffect). The effect never re-ran (its only key was the
 * lifecycle owner), so the observer paused a null reference forever and
 * OFF never paused anything. Two surfaces also never received the
 * preference at all: LocalPreviewScreen called MediaPlayer with the
 * default `allowBackgroundPlayback = false`, and the in-zip overlay did
 * the same. And nothing existed for the in-app case: leaving the player
 * disposed the composable and released the player unconditionally.
 *
 * The fix's shape: MediaPlayer's observer now reads the CURRENT player
 * through rememberUpdatedState; on dispose, a player whose toggle is ON
 * is PARKED here (adopted by this Koin singleton) instead of released,
 * and a player for the same file reclaims it when its full player is
 * opened again. No media service is built in this round (per spec).
 */
/** vc240 item 4: what a parked Play press must do. */
enum class ParkedPlayAction { PLAY, SEEK_ZERO_AND_PLAY }

/**
 * vc240 item 4: ExoPlayer.play() in STATE_ENDED does nothing — the
 * mini/floating Play looked dead after a track ended. Ended means
 * seek to zero first, then play (the full player's own rule).
 */
fun parkedPlayAction(ended: Boolean): ParkedPlayAction =
    if (ended) ParkedPlayAction.SEEK_ZERO_AND_PLAY else ParkedPlayAction.PLAY

/**
 * vc240 item 5: an archive entry's playback/resume/reclaim identity.
 * Bare entry name collided across archives and across duplicate names
 * in one archive; archive id + listing index cannot. The name is
 * deliberately not part of it, so a rename keeps the resume point.
 */
fun archiveEntryPlaybackId(archiveFileId: String?, entryIndex: Int, name: String): String =
    "archive-entry-${archiveFileId ?: "local"}-$entryIndex"

/** vc240 item 14: first visible queue row = the current track, clamped. */
fun queueSheetInitialIndex(currentIndex: Int, itemCount: Int): Int =
    if (itemCount <= 0) 0 else currentIndex.coerceIn(0, itemCount - 1)

object BackgroundPlaybackPolicy {

    /**
     * Park on leave only when the master toggle is ON and no newer
     * player has taken over (a pager swipe starts the next file's
     * player first — the swiped-away player must be released, not
     * parked, or two tracks would play at once).
     */
    fun shouldParkOnLeave(toggleOn: Boolean, supersededByNewerPlayer: Boolean): Boolean =
        toggleOn && !supersededByNewerPlayer

    /** The mini-player exists only under the master toggle, with a
     * parked track, while the full player is not on screen. */
    fun miniPlayerVisible(
        toggleOn: Boolean,
        hasParkedPlayback: Boolean,
        fullPlayerOnScreen: Boolean
    ): Boolean = toggleOn && hasParkedPlayback && !fullPlayerOnScreen

    /**
     * vc258: when the media foreground service must stay up. A parked
     * session always keeps it (the notification is how a paused
     * parked track resumes, and its presence is the visible
     * fail-safe if the app is frozen/restricted). A full player keeps
     * it only while it wants to play — paused full-player-only means
     * nothing needs background protection, so the service stops and
     * no stale notification lingers.
     */
    fun playbackServiceShouldRun(
        hasActivePlayer: Boolean,
        hasParkedPlayback: Boolean,
        playWhenReady: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean
    ): Boolean =
        hasParkedPlayback ||
            (hasActivePlayer && (playWhenReady || isPlaying || isBuffering))
}

/**
 * vc258: seam between the controller (host-testable) and the Android
 * media foreground service. Production is
 * [AndroidPlaybackServiceStarter]; tests use a fake and assert the
 * start/stop decisions without an Android service.
 */
interface PlaybackServiceStarter {
    fun start(title: String, isAudio: Boolean)
    fun stop()
}

/**
 * Koin singleton holding at most one parked player. The player itself is
 * carried as an opaque handle plus the operations the mini-player and
 * the reclaim path need, so the state decisions are host-testable with a
 * fake handle (the production handle is the page's ExoPlayer).
 *
 * vc241: the controller also owns parked enforcement of the sleep
 * deadline and the AB loop. Before this, both lived only in player-UI
 * LaunchedEffects (PlayerControls / AltAudioPlayer / ArcVideo), so
 * parking the player (mini bar, floating window, background) disposed
 * the effects and the timer/loop silently died — and the session
 * holding the deadline died with the preview screen. The parked
 * playback now carries its [PlayerSession]; while parked, the guard
 * below enforces exactly the in-player rules (wall-clock deadline,
 * pause once + clear deadline/preset; AB seek to A at B). Reclaim
 * stops the guard and the reopened player restores the state into its
 * fresh session, so enforcement hands back with no double-fire and
 * the countdown/points stay visible and cancellable.
 *
 * [scope]/[nowMillis] are test seams; production runs the guard on
 * the main dispatcher (ExoPlayer is main-thread only).
 */
class BackgroundPlaybackController(
    private val scope: CoroutineScope? = null,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    /** vc258: foreground-service starter; null in host tests/fakes. */
    private val serviceStarter: PlaybackServiceStarter? = null
) {

    /**
     * vc258: the full player currently on screen, registered so the
     * foreground service can protect it when the user switches apps
     * WITHOUT leaving the player (the exact vc257 stall: full player
     * composed, app backgrounded, cached process throttled, buffer
     * drained). Live lambdas only — the service polls them, so no
     * state-update plumbing can go stale.
     */
    class ActivePlayback(
        val fileId: String,
        val title: String,
        val isAudio: Boolean,
        val player: Any,
        val isPlaying: () -> Boolean,
        val playWhenReady: () -> Boolean,
        val isBuffering: () -> Boolean = { false },
        val play: () -> Unit,
        val pause: () -> Unit
    )

    var active: ActivePlayback? by mutableStateOf(null)
        private set

    /**
     * A full player appeared. With the background toggle ON the
     * foreground service starts NOW, while the app is foreground —
     * Android 12+ forbids starting it after backgrounding.
     */
    fun registerActive(playback: ActivePlayback, toggleOn: Boolean) {
        active = playback
        if (toggleOn) serviceStarter?.start(playback.title, playback.isAudio)
    }

    /** The full player left; stop the service unless a parked
     * session still needs it. Identity-checked so a pager swipe's
     * old player cannot unregister the new one. */
    fun unregisterActive(playback: ActivePlayback) {
        if (active !== playback) return
        active = null
        if (parked == null) serviceStarter?.stop()
    }

    class ParkedPlayback(
        val fileId: String,
        val title: String,
        val isAudio: Boolean,
        val player: Any,
        val isPlaying: () -> Boolean,
        val play: () -> Unit,
        val pause: () -> Unit,
        val release: () -> Unit,
        /**
         * vc238 item 12: Previous for a parked track. There is no
         * queue while parked, so it is the shared seam's restart
         * branch (seek to zero, play state kept, ended restarts and
         * plays, resume store cleared) — the mini-player and the Arc
         * floating player call exactly this.
         */
        val restart: () -> Unit = {},
        /** vc240: live buffering for the mini/floating sign. */
        val isBuffering: () -> Boolean = { false },
        /** vc240: live playback-error code name, or null. */
        val playbackError: () -> String? = { null },
        /** vc240: retry a failed parked track (re-prepare + play). */
        val retry: () -> Unit = {},
        /**
         * vc241: the session the sleep deadline / AB points were
         * armed in. The guard reads it live while parked (so clearing
         * the points/deadline stops enforcement) and reclaim restores
         * it into the reopened player's fresh session. Null in fakes
         * that never arm a timer — no guard runs for them.
         */
        val session: PlayerSession? = null,
        /** vc241: live position for the parked AB watcher. */
        val currentPositionMs: () -> Long = { -1L },
        /** vc241: seek for the parked AB watcher (back to A). */
        val seekToMs: (Long) -> Unit = {},
        /**
         * vc257: live player volume (0..1) for the mini-player's
         * slider — the SAME ExoPlayer.volume the full player drives,
         * so parking/reclaiming never resets or forks the level.
         * Defaults keep fakes and old call sites compiling; both
         * production park sites (stock MediaPlayer, alt
         * AltAudioPlayer) wire the real player.
         */
        val volume: () -> Float = { 1f },
        /** vc257: set the parked player's volume (clamped by caller). */
        val setVolume: (Float) -> Unit = {}
    )

    private val guardScope: CoroutineScope by lazy {
        scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
    private var guardJob: Job? = null

    private fun stopGuard() {
        guardJob?.cancel()
        guardJob = null
    }

    /**
     * vc241 parked guard: while [playback] stays parked, fire the
     * sleep deadline and the AB loop with the in-player rules. One
     * job, main thread, so it can never race the (disposed) UI
     * effects; clearing the deadline before pausing makes a second
     * fire impossible even if a tick repeats. Ends on reclaim,
     * close, replacement, or when nothing is armed any more.
     */
    private fun startGuard(playback: ParkedPlayback) {
        stopGuard()
        val session = playback.session ?: return
        if (session.sleepTimerDeadlineMillis <= 0L &&
            !abRepeatActive(session.abRepeatA, session.abRepeatB)
        ) {
            return
        }
        guardJob = guardScope.launch {
            while (isActive && parked === playback) {
                val now = nowMillis()
                if (sleepTimerDue(session.sleepTimerDeadlineMillis, now)) {
                    session.sleepTimerDeadlineMillis = 0L
                    session.sleepTimerPresetMinutes = 0
                    playback.pause()
                }
                val abTarget = abRepeatSeekTarget(
                    session.abRepeatA,
                    session.abRepeatB,
                    playback.currentPositionMs()
                )
                if (abTarget != null) playback.seekToMs(abTarget)

                val deadline = session.sleepTimerDeadlineMillis
                val abArmed = abRepeatActive(session.abRepeatA, session.abRepeatB)
                if (deadline <= 0L && !abArmed) break
                // AB polls at the Arc watcher's 250 ms; a lone sleep
                // deadline wakes at the deadline itself (capped at
                // 1 s so an external cancel is noticed promptly).
                val waitMs = if (abArmed) {
                    PARKED_AB_POLL_MS
                } else {
                    sleepTimerRemainingMillis(deadline, nowMillis())
                        .coerceIn(1L, PARKED_SLEEP_POLL_CAP_MS)
                }
                delay(waitMs)
            }
        }
    }

    /** The parked playback, if any. Compose state: the mini-player in
     * MainActivity recomposes when this changes. */
    var parked: ParkedPlayback? by mutableStateOf(null)
        private set

    /** File id of the full player currently on screen, if any. */
    var fullPlayerFileId: String? by mutableStateOf(null)
        private set

    /**
     * vc238 floating-window session state: the size/spot the user
     * pinched/dragged the window to. Lives here (not in the
     * composable) so it survives park -> expand -> Back cycles;
     * reset when playback is closed/stopped and on app restart
     * (this controller is in-memory only). Null = default size/spot.
     */
    var floatingWidthFraction: Float? by mutableStateOf(null)
    var floatingXDp: Float? by mutableStateOf(null)
    var floatingYDp: Float? by mutableStateOf(null)

    fun resetFloatingWindow() {
        floatingWidthFraction = null
        floatingXDp = null
        floatingYDp = null
    }

    /**
     * A full player for [fileId] appeared. A parked playback for a
     * DIFFERENT file is stopped and released: the user has moved on to
     * something else, so the parked track must not keep playing under it.
     */
    fun noteFullPlayerStarted(fileId: String) {
        fullPlayerFileId = fileId
        val current = parked
        if (current != null && current.fileId != fileId) stopParked()
    }

    /** The full player for [fileId] left the screen (parked or released). */
    fun noteFullPlayerGone(fileId: String) {
        if (fullPlayerFileId == fileId) fullPlayerFileId = null
    }

    /** Whether leaving the player for [fileId] parks instead of releasing. */
    fun shouldParkOnLeave(fileId: String, toggleOn: Boolean): Boolean =
        BackgroundPlaybackPolicy.shouldParkOnLeave(
            toggleOn = toggleOn,
            supersededByNewerPlayer = fullPlayerFileId != null && fullPlayerFileId != fileId
        )

    /** Adopts [playback]; a previously parked playback is released first. */
    fun park(playback: ParkedPlayback) {
        stopGuard()
        val old = parked
        if (old != null && old !== playback) old.release()
        parked = playback
        startGuard(playback)
        // vc258: parking implies the toggle was ON; make sure the
        // foreground service protects the parked session.
        serviceStarter?.start(playback.title, playback.isAudio)
    }

    /**
     * Hands the parked playback for [fileId] back to a newly opened full
     * player (the same player instance, position and state preserved).
     * Returns null when nothing is parked for that file.
     */
    fun reclaim(fileId: String): ParkedPlayback? {
        val current = parked ?: return null
        if (current.fileId != fileId) return null
        // vc241: the full player owns enforcement again from here
        // (its session is restored from the parked one); the guard
        // stopping first is what prevents a double-fire.
        stopGuard()
        parked = null
        return current
    }

    /** Stops and releases the parked playback (mini-player close, or the
     * master toggle turned OFF — OFF means no background audio at all). */
    fun stopParked() {
        stopGuard()
        parked?.release()
        parked = null
        if (active == null) serviceStarter?.stop()
        // vc238: closing the floating window / mini bar ends the
        // session — the next parked video starts at the default
        // size and spot again.
        resetFloatingWindow()
    }

    /** The mini-player visibility predicate, evaluated against live state. */
    fun miniPlayerVisible(toggleOn: Boolean): Boolean =
        BackgroundPlaybackPolicy.miniPlayerVisible(
            toggleOn = toggleOn,
            hasParkedPlayback = parked != null,
            fullPlayerOnScreen = fullPlayerFileId != null
        )

    private companion object {
        /** Same poll as the Arc in-player AB watcher. */
        const val PARKED_AB_POLL_MS = 250L
        const val PARKED_SLEEP_POLL_CAP_MS = 1_000L
    }
}
