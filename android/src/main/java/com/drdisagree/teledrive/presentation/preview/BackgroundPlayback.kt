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
        isBuffering: Boolean,
        advancePending: Boolean = false
    ): Boolean =
        // vc260 slice D: between ENDED and the next track's prepare
        // the player is ended/paused-looking, but an advance is in
        // flight resolving the next file — the service (and its wake
        // lock) must stay up until the swap lands or gives up, or the
        // process is throttled mid-resolve and the next song never
        // starts (the background next-song root).
        advancePending ||
            hasParkedPlayback ||
            (hasActivePlayer && (playWhenReady || isPlaying || isBuffering))
}

/** vc278 (Notes 7/54): a pending pager target only belongs to
 * the queue that contains it. A foreign pending target (left by
 * a dead pager) must be dropped, never freeze queue sync. */
/** vc278 (Note 85): player-notification tap destination —
 * inside the player for the live file (audio or video), never
 * a bare app open. Null only when nothing is playing. */
internal fun playbackNotificationDestination(
    fileId: String?
): String? = fileId?.takeIf { it.isNotBlank() }?.let {
    com.drdisagree.teledrive.core.common
        .NotificationDestinations.preview(it)
}

internal fun pendingPagerBelongsToQueue(
    pendingFileId: String?,
    queueFileIds: Set<String>
): Boolean = pendingFileId != null && pendingFileId in queueFileIds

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
 * vc260 slice D: background next-song. Advance used to be pure UI
 * navigation — ENDED called back into PreviewScreen, which animated
 * the pager (frame-gated: no frames while HOME/screen-off, so the
 * scroll never ran), the new page collected content through
 * collectAsStateWithLifecycle (paused while stopped), and only then
 * built a NEW player in a LaunchedEffect. In background every step
 * stalled, the FGS poll saw an ended player and stopped, and a parked
 * track had no queue at all.
 *
 * Now the controller owns the advance: PreviewScreen registers a
 * [QueueAdvanceHandler] (the queue, session and content resolver live
 * there), and ENDED / notification / MediaSession / mini-player
 * Next-Previous all call [BackgroundPlaybackController.requestAdvance],
 * which runs the handler in the controller scope — no frames, no
 * lifecycle collection. The handler resolves the target's terminal
 * content, swaps the SAME player's media source, prepares and plays,
 * and records a pending pager target that PreviewScreen syncs on
 * ON_START (or immediately while started). The registration
 * deliberately survives PreviewScreen disposal so a parked track can
 * advance through its queue; it is replaced by the next preview
 * screen and validated against the live player identity on every
 * request, so a stale handler can never move a different player.
 */
enum class AdvanceDirection { NEXT, PREVIOUS, FINISHED }

enum class AdvanceOutcome { ADVANCED, RESTARTED, NO_TARGET, NOT_AUDIO, FAILED }

enum class AdvanceRequestResult { ACCEPTED, ALREADY_PENDING, IGNORED, NO_HANDLER }

class QueueAdvanceHandler(
    /** File ids of the scoped queue this handler can advance within. */
    val queueFileIds: Set<String>,
    /** The queue file the handler believes is current, or null. */
    val currentFileId: () -> String?,
    /** Executes one advance; runs in the controller scope. */
    val advance: suspend (AdvanceDirection) -> AdvanceOutcome,
    /** Warms the predicted next file's content cache; no playback. */
    val preResolveNext: (suspend () -> Unit)? = null,
    val hasNext: () -> Boolean = { false },
    val hasPrevious: () -> Boolean = { false },
    /**
     * Bug-hunt H1: the queue Autoplay switch, read live at track
     * end (the handler outlives the screen while parked, so a
     * captured Boolean would go stale). OFF stops at the end of
     * the current song — FINISHED never advances — while manual
     * Next/Previous keep working and repeat-one still loops in
     * the player (it never reports ENDED).
     */
    val queueAutoplay: () -> Boolean = { true }
)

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
        /** vc278 Note 78: live tag identity (title/artist) resolved
         * through resolveTrackDisplay; defaults keep fakes honest. */
        // vc278 integrator: no live-tag seam supplied still
        // resolves the filename identity (Artist - Title split,
        // extension stripped) — never blank artist/raw name.
        val displayTitle: () -> String = {
            resolveTrackDisplay(null, null, title).first
        },
        val displayArtist: () -> String = {
            resolveTrackDisplay(null, null, title).second
        },
        val isAudio: Boolean,
        val player: Any,
        val isPlaying: () -> Boolean,
        val playWhenReady: () -> Boolean,
        val isBuffering: () -> Boolean = { false },
        val play: () -> Unit,
        val pause: () -> Unit,
        /** vc260 slice D: live ENDED, for the double-ENDED guard. */
        val isEnded: () -> Boolean = { false },
        /**
         * vc265: controller-owned ENDED watcher seam. The controller
         * attaches it while this record is the live audio playback
         * and detaches on replace/unregister, so end-of-song advance
         * never depends on a player page composition staying alive
         * (parked/mini/backgrounded). Returns the detach action.
         * onNotEnded fires when the player leaves ENDED (replay /
         * seek / next track buffering), re-arming exactly-once.
         */
        val addEndedWatcher: (
            onEnded: () -> Unit,
            onNotEnded: () -> Unit
        ) -> () -> Unit = { _, _ -> {} }
    )

    var active: ActivePlayback? by mutableStateOf(null)
        private set

    /**
     * A full player appeared. With the background toggle ON the
     * foreground service starts NOW, while the app is foreground —
     * Android 12+ forbids starting it after backgrounding.
     */
    fun registerActive(playback: ActivePlayback, toggleOn: Boolean) {
        active?.takeIf { it !== playback }?.let { detachEndedWatcher(it) }
        active = playback
        attachEndedWatcher(playback)
        if (toggleOn) serviceStarter?.start(playback.displayTitle(), playback.isAudio)
    }

    /** The full player left; stop the service unless a parked
     * session still needs it. Identity-checked so a pager swipe's
     * old player cannot unregister the new one. */
    fun unregisterActive(playback: ActivePlayback) {
        if (active !== playback) return
        detachEndedWatcher(playback)
        active = null
        // vc260 slice D: an in-flight advance still needs the service.
        if (parked == null && !advancePending) serviceStarter?.stop()
    }

    class ParkedPlayback(
        val fileId: String,
        val title: String,
        /** vc278 Note 78: see ActivePlayback.displayTitle. */
        // vc278 integrator: no live-tag seam supplied still
        // resolves the filename identity (Artist - Title split,
        // extension stripped) — never blank artist/raw name.
        val displayTitle: () -> String = {
            resolveTrackDisplay(null, null, title).first
        },
        val displayArtist: () -> String = {
            resolveTrackDisplay(null, null, title).second
        },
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
        /** vc241: seek for the parked AB watcher (back to A);
         * vc263: also the mini/floating seek bar's commit. */
        val seekToMs: (Long) -> Unit = {},
        /** vc263: live duration for the mini/floating seek bar;
         * <= 0 (ExoPlayer TIME_UNSET) = unknown, bar disabled. */
        val durationMs: () -> Long = { -1L },
        /**
         * vc257: live player volume (0..1) — the SAME
         * ExoPlayer.volume the full player drives, so parking/
         * reclaiming never resets or forks the level. vc263: the
         * mini bar no longer renders a volume slider (seek took
         * its row); the wiring stays for the parked record.
         */
        val volume: () -> Float = { 1f },
        /** vc257: set the parked player's volume (clamped by caller). */
        val setVolume: (Float) -> Unit = {},
        /** vc260 slice D: live ENDED, for the double-ENDED guard. */
        val isEnded: () -> Boolean = { false },
        /** vc265: controller-owned ENDED watcher; see ActivePlayback. */
        val addEndedWatcher: (
            onEnded: () -> Unit,
            onNotEnded: () -> Unit
        ) -> () -> Unit = { _, _ -> {} }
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
     * vc270: the mini bar's (x) hides the bar while playback
     * continues (Pranto vc269: no hide button at all in the
     * Metrolist mini, and the other styles' (x) stopped playback).
     * Hide is per parked track: parking a new track, reclaiming,
     * or stopping clears it, so the next song's bar always shows.
     * The way back is the Show pill MainActivity renders while
     * this is true (plus the notification / reopening the song).
     * The two Playback switches keep their meaning: this state
     * only exists while a mini bar would otherwise show.
     */
    var miniBarHidden: Boolean by mutableStateOf(false)
        private set

    fun hideMiniBar() {
        if (parked != null) miniBarHidden = true
    }

    fun showMiniBar() {
        miniBarHidden = false
    }

    /**
     * A full player for [fileId] appeared. A parked playback for a
     * DIFFERENT file is stopped and released: the user has moved on to
     * something else, so the parked track must not keep playing under it.
     */
    fun noteFullPlayerStarted(fileId: String) {
        fullPlayerFileId = fileId
        val current = parked
        // A different full player starting is a genuine move-on:
        // release the parked/transferred player even if a pager
        // sync was pending for it (the toggle-off guard in
        // stopParked must not leak it playing under the new file).
        if (current != null && current.fileId != fileId) {
            stopParked(forceRelease = true)
        }
    }

    /**
     * vc265 video-switch fix: the viewer claims [fileId] as the
     * full-player surface BEFORE its content resolves — on viewer
     * entry (route target) and the moment the pager moves to a
     * switch target. Before this, the claim only landed in
     * [noteFullPlayerStarted] after the target's MediaPlayer
     * composed, so a switch to a still-resolving streamed video
     * disposed the old page with [fullPlayerFileId] still naming
     * it: the old player parked and the floating window appeared
     * over the target's white "Opening…" page (2026-12-25 field
     * recording), and re-expanding showed the mini controls over
     * the Opening/black frame the same way. Claiming first makes
     * the switched-away player superseded (released, never
     * parked) and hides floating/mini while the target resolves.
     *
     * Deliberately non-destructive, unlike [noteFullPlayerStarted]:
     * a parked playback is NOT stopped by a claim. Expanding the
     * floating window claims its own file and then reclaims the
     * same player; opening a different file claims it while the
     * parked one keeps playing hidden, so Back during the resolve
     * returns to the floating window untouched. Only the target
     * player's actual start is the genuine move-on. Clearing is
     * [noteFullPlayerGone] (identity-checked, so a stale page can
     * never clear a newer claim).
     */
    fun noteFullPlayerClaimed(fileId: String) {
        fullPlayerFileId = fileId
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

    /**
     * Adopts [playback]; a previously parked playback is released
     * first. [startService] is false only for a foreground advance
     * with the background toggle OFF (guardian finding): the parked
     * record is still required — the page the pager syncs to
     * reclaims this same player from it, and without it that page
     * would build a second player over the still-playing first —
     * but parking must not conjure the foreground service /
     * notification the user turned off. The mini-player already
     * stays hidden under toggle OFF (miniPlayerVisible).
     */
    fun park(playback: ParkedPlayback, startService: Boolean = true) {
        stopGuard()
        val old = parked
        if (old != null && old !== playback) detachEndedWatcher(old)
        // vc260 slice D: a background advance re-parks the SAME player
        // under the next file's identity — releasing the old record
        // would release the player that just started the next song.
        if (old != null && old !== playback && old.player !== playback.player) {
            old.release()
        }
        parked = playback
        miniBarHidden = false
        advanceNotice = null
        attachEndedWatcher(playback)
        startGuard(playback)
        // vc258: parking implies the toggle was ON; make sure the
        // foreground service protects the parked session.
        if (startService) {
            serviceStarter?.start(playback.title, playback.isAudio)
        }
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
        detachEndedWatcher(current)
        parked = null
        miniBarHidden = false
        return current
    }

    /**
     * Stops and releases the parked playback (mini-player close, or the
     * master toggle turned OFF — OFF means no background audio at all).
     *
     * vc260 slice D ownership guard: after a same-player advance the
     * parked record is the transferred player, possibly while its full
     * player page is on screen (pending pager sync / just synced).
     * Toggling background playback OFF then must only drop the parked
     * record — releasing would kill the song playing in front of the
     * user. The record is released only when no full player owns it.
     * [clearPendingPager] is false only for the advance-to-non-audio
     * path, which parks the pager target for the return sync.
     */
    fun stopParked(clearPendingPager: Boolean = true, forceRelease: Boolean = false) {
        val current = parked
        val fullPlayerOwnsIt = !forceRelease && current != null &&
            fullPlayerFileId != null &&
            (current.fileId == fullPlayerFileId ||
                current.fileId == pendingPagerFileId)
        if (!fullPlayerOwnsIt) {
            // A real stop (mini close / toggle off with nothing on
            // screen) also cancels an in-flight advance: the user
            // said stop, the next song must not start after it.
            cancelAdvance()
        }
        stopGuard()
        if (current != null) detachEndedWatcher(current)
        if (current != null && !fullPlayerOwnsIt) current.release()
        parked = null
        miniBarHidden = false
        if (clearPendingPager) {
            pendingPagerIndex = null
            pendingPagerFileId = null
        }
        if (active == null && !advancePending) serviceStarter?.stop()
        // vc238: closing the floating window / mini bar ends the
        // session — the next parked video starts at the default
        // size and spot again.
        resetFloatingWindow()
    }

    /**
     * The mini-player visibility predicate, evaluated against live
     * state. vc273 point 18d: a pending pager target means an
     * advance just transferred playback to the next file while its
     * full-player page is still syncing — the island must not pop
     * over that page (the stale pill over the next song's lyrics).
     * It returns when the sync consumes the target and the page
     * either claims the file or the user leaves the player.
     *
     * vc278 Note 84/54 (island slice, seam with video slice):
     * the pending target only suppresses while a full player is
     * actually on screen to sync it. Island Next/Previous with
     * no full player composed records the same pending target
     * and nothing ever consumes it, so the old predicate hid
     * the media island for good (music kept playing, island
     * flipped to transfers-empty) for audio AND video. With no
     * full player the island stays and shows the new track;
     * the pending target still syncs the pager on return.
     */
    fun miniPlayerVisible(toggleOn: Boolean): Boolean =
        BackgroundPlaybackPolicy.miniPlayerVisible(
            toggleOn = toggleOn,
            hasParkedPlayback = parked != null,
            // vc278 (Notes 7/54): pending only hides the island
            // while a full player is on screen to consume it.
            // An island-origin advance has no pager; hiding the
            // island there vanished playing media (10:21).
            fullPlayerOnScreen = fullPlayerFileId != null
        )

    // ---- vc260 slice D: controller-owned queue advance ----

    private var advanceHandler: QueueAdvanceHandler? = null
    private var advanceJob: Job? = null
    // Identity of the in-flight advance, set BEFORE launch: the
    // handler can complete without ever suspending (cached/local
    // content resolve), and on Dispatchers.Main.immediate that runs
    // the whole launch body — finally included — before launch
    // returns, so the finally must never reference the Job itself.
    private var advanceToken: Any? = null
    private var preResolveJob: Job? = null

    /**
     * True from an accepted advance request until the handler settles
     * (swap prepared, restart, no target, or failure). The FGS policy
     * and wake lock key off this, and a second request while pending
     * is coalesced — double ENDED advances exactly once.
     */
    var advancePending: Boolean by mutableStateOf(false)
        private set

    /**
     * vc278 (Notes 7/54): plain words for the island when an
     * advance cannot land (next is not playable here, resolve
     * timed out, failed, end of queue). The media stays; this
     * is shown in the card instead of the island vanishing or
     * a dead pressable button. Cleared on a landed transfer,
     * a new park, or stop.
     */
    var advanceNotice: String? by mutableStateOf(null)
        private set

    fun noteAdvanceNotice(text: String?) {
        advanceNotice = text
    }

    /**
     * The pager page the advance moved playback to while the preview
     * was stopped; PreviewScreen scrolls there on ON_START and
     * consumes it. Null when the pager is already in sync.
     */
    var pendingPagerIndex: Int? by mutableStateOf(null)
        private set
    var pendingPagerFileId: String? by mutableStateOf(null)
        private set

    // ---- vc265: controller-owned ENDED watcher ----
    //
    // Root cause of the vc263 background stop: the only
    // STATE_ENDED listeners in the app lived in the MediaPlayer /
    // AltAudioPlayer page compositions (DisposableEffect(player)).
    // Leaving the player parked the ExoPlayer and disposed the
    // page, removing the listener — a parked/mini track that ended
    // while Pranto used another app (screen on) had nobody to call
    // requestAdvance(FINISHED), so it stopped instead of switching.
    // The vc260 instrumented proof masked this by hand-adding its
    // own permanent ENDED listener in the test.
    //
    // Now the controller attaches its own watcher to the live audio
    // player (active and/or parked record) and owns the seam for
    // exactly as long as that record is current. The page listener
    // remains as a second reporter; the finished latch above makes
    // the pair exactly-once per ENDED episode.
    private val endedWatcherDetaches =
        java.util.IdentityHashMap<Any, () -> Unit>()

    /**
     * vc265 generation counter (speed standard): bumped whenever
     * the live playback identity changes. A watcher captured under
     * an older generation is stale and its ENDED report is dropped
     * by construction, even if detach raced the callback. The
     * background logic itself runs undrawn — no UI state is read
     * or written on this path beyond the controller's own records.
     */
    private var playbackGeneration: Long = 0L
    private val watcherGenerations =
        java.util.IdentityHashMap<Any, Long>()

    /** Current playback generation (gate evidence / tests). */
    val currentPlaybackGeneration: Long get() = playbackGeneration
    private var finishedLatch: Pair<Any, String>? = null

    private fun attachEndedWatcher(playback: ActivePlayback) {
        if (!playback.isAudio) return
        if (endedWatcherDetaches.containsKey(playback)) return
        val generation = ++playbackGeneration
        watcherGenerations[playback] = generation
        endedWatcherDetaches[playback] = playback.addEndedWatcher(
            {
                if (active === playback &&
                    watcherGenerations[playback] == generation
                ) {
                    requestAdvance(AdvanceDirection.FINISHED)
                }
            },
            {
                if (finishedLatch?.first === playback.player) {
                    finishedLatch = null
                }
            }
        )
    }

    private fun attachEndedWatcher(playback: ParkedPlayback) {
        if (!playback.isAudio) return
        if (endedWatcherDetaches.containsKey(playback)) return
        val generation = ++playbackGeneration
        watcherGenerations[playback] = generation
        endedWatcherDetaches[playback] = playback.addEndedWatcher(
            {
                if (parked === playback &&
                    watcherGenerations[playback] == generation
                ) {
                    requestAdvance(AdvanceDirection.FINISHED)
                }
            },
            {
                if (finishedLatch?.first === playback.player) {
                    finishedLatch = null
                }
            }
        )
    }

    private fun detachEndedWatcher(record: Any) {
        val detach = endedWatcherDetaches.remove(record) ?: return
        // This record's watcher is stale from here on; other live
        // records keep their own generation and stay armed.
        watcherGenerations.remove(record)
        playbackGeneration++
        detach.invoke()
    }

    /**
     * Registers [handler] as the queue advance owner, replacing any
     * previous preview screen's. Deliberately NOT unregistered on
     * PreviewScreen disposal: a parked track advances through this
     * handler after the screen is gone. Every request re-validates
     * the handler against the live active/parked player identity.
     */
    fun registerAdvanceHandler(handler: QueueAdvanceHandler) {
        advanceHandler = handler
        preResolvePredictedNext()
    }

    /** Whether a queue handler is registered (notification actions). */
    val hasAdvanceHandler: Boolean get() = advanceHandler != null

    // vc278 (Note 7): can-advance mirrors the request guards —
    // live identity inside the handler queue and no advance
    // already in flight — so a pressable button never returns
    // a silent IGNORED/ALREADY_PENDING.
    fun canAdvanceNext(): Boolean {
        val handler = advanceHandler ?: return false
        val identity = currentIdentity(audioOnly = false)?.first
            ?: return false
        return !advancePending &&
            identity.first in handler.queueFileIds &&
            handler.hasNext()
    }

    fun canAdvancePrevious(): Boolean {
        val handler = advanceHandler ?: return false
        val identity = currentIdentity(audioOnly = false)?.first
            ?: return false
        return !advancePending &&
            identity.first in handler.queueFileIds &&
            handler.hasPrevious()
    }

    /**
     * The live playback identity: (fileId, player, ended) + isAudio.
     * Active (full player, possibly backgrounded) wins over parked;
     * after a transfer both carry the new file id.
     *
     * vc273 point 14: manual Next/Previous include VIDEO — the old
     * audio-only identity is why the island's video next/prev were
     * dead pressable buttons (every request returned IGNORED).
     * FINISHED stays audio-only: video end behaviour (pager step in
     * the full player, stop when parked) is locked ground.
     */
    private fun currentIdentity(
        audioOnly: Boolean
    ): Pair<Triple<String, Any, Boolean>, Boolean>? {
        // Island context (no full player): the parked record is the
        // one the buttons act on. Full-player context: active wins.
        val parkedFirst = fullPlayerFileId == null
        val records = if (parkedFirst) {
            listOf(
                parked?.let {
                    Triple(it.fileId, it.player, it.isEnded()) to it.isAudio
                },
                active?.let {
                    Triple(it.fileId, it.player, it.isEnded()) to it.isAudio
                }
            )
        } else {
            listOf(
                active?.let {
                    Triple(it.fileId, it.player, it.isEnded()) to it.isAudio
                },
                parked?.let {
                    Triple(it.fileId, it.player, it.isEnded()) to it.isAudio
                }
            )
        }
        return records.firstOrNull {
            it != null && (!audioOnly || it.second)
        }
    }

    /** The file id [player] is currently owned for, or null. */
    fun playbackFileIdFor(player: Any): String? = when {
        parked?.player === player -> parked?.fileId
        active?.player === player -> active?.fileId
        else -> null
    }

    /**
     * Ownership guard for the old page after a same-player advance:
     * [player] now belongs to a different file, so the old page's
     * dispose / inactive-pause / resume-save must not touch it.
     */
    fun isTransferredAway(player: Any, fileId: String): Boolean {
        val owner = playbackFileIdFor(player) ?: return false
        return owner != fileId
    }

    /** Whether [player] is still the live active/parked player. */
    fun isCurrentPlaybackPlayer(player: Any): Boolean =
        active?.player === player || parked?.player === player

    /**
     * Requests one queue advance. Runs the registered handler in the
     * controller scope (main), never in a composition/lifecycle
     * scope, so HOME/screen-off/parked all advance the same way.
     *
     * Guards, in order: no handler -> [AdvanceRequestResult.NO_HANDLER]
     * (the caller may fall back to pager navigation); already pending
     * -> coalesced; no live audio player, handler queue does not
     * contain the live file, or (FINISHED only) the player is not
     * actually ENDED -> ignored. The ENDED check is what makes a
     * duplicated ENDED callback after the swap harmless: by then the
     * player is buffering/ready on the next song.
     */
    fun requestAdvance(direction: AdvanceDirection): AdvanceRequestResult {
        val handler = advanceHandler ?: return AdvanceRequestResult.NO_HANDLER
        if (advancePending) return AdvanceRequestResult.ALREADY_PENDING
        val identity = currentIdentity(
            audioOnly = direction == AdvanceDirection.FINISHED
        )?.first ?: return AdvanceRequestResult.IGNORED
        if (identity.first !in handler.queueFileIds) {
            return AdvanceRequestResult.IGNORED
        }
        if (direction == AdvanceDirection.FINISHED && !identity.third) {
            return AdvanceRequestResult.IGNORED
        }
        // Bug-hunt H1: queue Autoplay OFF honoured at track end.
        // The latch below still arms via the FINISHED branch when
        // autoplay is on; here the end is simply not an advance —
        // executeQueueAdvance's own gate pauses cleanly if a page
        // listener reaches it by another path. Manual Next/Prev
        // are never gated.
        if (direction == AdvanceDirection.FINISHED &&
            !handler.queueAutoplay()
        ) {
            finishedLatch = identity.second to identity.first
            return AdvanceRequestResult.IGNORED
        }
        // vc265 exactly-once per ENDED episode: the controller
        // watcher and a still-composed page listener can both report
        // the same end. After a NO_TARGET/FAILED/NOT_AUDIO outcome
        // the player is still ENDED under the same identity, so a
        // duplicate report must not run the advance again (that is
        // how an end-of-song timer would be overridden). The latch
        // clears when the player leaves ENDED, when an advance
        // actually lands on the next track, or on a manual
        // Next/Previous.
        if (direction == AdvanceDirection.FINISHED) {
            val latch = finishedLatch
            if (latch != null && latch.first === identity.second &&
                latch.second == identity.first
            ) {
                return AdvanceRequestResult.IGNORED
            }
            finishedLatch = identity.second to identity.first
        } else {
            finishedLatch = null
        }
        advancePending = true
        val token = Any()
        advanceToken = token
        val job = guardScope.launch {
            try {
                val outcome = handler.advance(direction)
                // vc278: a manual advance that cannot land says
                // so in the island; media never just vanishes.
                if (direction != AdvanceDirection.FINISHED) {
                    advanceNotice = when (outcome) {
                        AdvanceOutcome.ADVANCED,
                        AdvanceOutcome.RESTARTED -> null
                        AdvanceOutcome.NO_TARGET ->
                            if (direction == AdvanceDirection.NEXT) {
                                "End of queue — nothing after this"
                            } else {
                                "Start of queue — nothing before this"
                            }
                        AdvanceOutcome.NOT_AUDIO -> advanceNotice
                        AdvanceOutcome.FAILED -> advanceNotice
                            ?: "That one could not load — still here"
                    }
                }
                if (outcome == AdvanceOutcome.ADVANCED) {
                    // Identity moved to the next track; its own end
                    // is a new episode.
                    finishedLatch = null
                    // Warm the following track while this one plays,
                    // so the next ENDED (possibly parked, preview
                    // long gone) resolves from cache.
                    preResolvePredictedNext()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The handler owns its failure surface (player error
                // state / pending pager); a thrown advance must never
                // strand advancePending or kill the controller scope.
            } finally {
                // Identity-checked: a cancelled advance's finally
                // must not clear a newer advance's pending/job.
                // Token, not the Job: a handler that never suspends
                // reaches here before launch has returned the Job
                // (the vc260 emulator failure — finally threw on the
                // unassigned lateinit, advancePending stuck true,
                // and the next track's ENDED coalesced forever).
                if (advanceToken === token) {
                    advanceToken = null
                    advancePending = false
                    advanceJob = null
                }
            }
        }
        // A synchronously-completed advance already cleared itself
        // above; do not resurrect its finished Job as in-flight.
        if (!job.isCompleted) advanceJob = job
        return AdvanceRequestResult.ACCEPTED
    }

    fun requestNext(): AdvanceRequestResult = requestAdvance(AdvanceDirection.NEXT)

    fun requestPrevious(): AdvanceRequestResult =
        requestAdvance(AdvanceDirection.PREVIOUS)

    /** Cancels an in-flight advance (notification stop / mini close). */
    fun cancelAdvance() {
        advanceJob?.cancel()
        advanceJob = null
        advanceToken = null
        advancePending = false
        preResolveJob?.cancel()
        preResolveJob = null
    }

    /**
     * Warms the predicted next file's content while the current track
     * plays, so ENDED does not wait on resolution. One job at a time;
     * a newer prediction supersedes the older. Never sets
     * [advancePending] — this is cache warming, not an advance.
     */
    fun preResolvePredictedNext() {
        val handler = advanceHandler ?: return
        // Autoplay OFF: the next track will not start by itself, so
        // warming it is wasted network (bug-hunt H1).
        if (!handler.queueAutoplay()) return
        val preResolve = handler.preResolveNext ?: return
        if (currentIdentity(audioOnly = true) == null) return
        preResolveJob?.cancel()
        preResolveJob = guardScope.launch {
            try {
                preResolve()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Cache warming is best-effort; the advance itself
                // resolves again and surfaces any real failure.
            }
        }
    }

    /**
     * Records a completed same-player transfer: [player] now plays
     * [fileId]. The parked record is replaced under the new identity
     * (the new page reclaims the same instance from it; the parked
     * guard re-arms sleep/AB from the carried session), the active
     * registration's identity follows so the notification title and
     * the old page's unregister stay truthful, and the pager target
     * is left pending for the ON_START sync.
     */
    fun noteAdvanceTransferred(
        player: Any,
        fileId: String,
        title: String,
        pagerIndex: Int,
        parkedPlayback: ParkedPlayback,
        // Master background toggle. The service starts only under
        // it, or for an already-parked background session (parked
        // record for this player, no full player on screen — that
        // session parked under toggle ON and still needs its
        // protection). A foreground advance under toggle OFF
        // records the transfer for reclaim and starts nothing,
        // including chained advances before the pager sync lands
        // (full player still on screen then). See park.
        backgroundToggleOn: Boolean = true
    ) {
        park(
            parkedPlayback,
            startService = backgroundToggleOn ||
                (parked?.player === player && fullPlayerFileId == null)
        )
        active?.takeIf { it.player === player }?.let { old ->
            detachEndedWatcher(old)
            active = ActivePlayback(
                fileId = fileId,
                title = title,
                displayTitle = parkedPlayback.displayTitle,
                displayArtist = parkedPlayback.displayArtist,
                isAudio = old.isAudio,
                player = old.player,
                isPlaying = old.isPlaying,
                playWhenReady = old.playWhenReady,
                isBuffering = old.isBuffering,
                play = old.play,
                pause = old.pause,
                isEnded = old.isEnded,
                addEndedWatcher = old.addEndedWatcher
            )
            active?.let { attachEndedWatcher(it) }
        }
        // vc278: pending is a pager-sync note; with no full
        // player (island advance) there is no pager to sync and
        // a pending target only hid the island forever.
        if (fullPlayerFileId != null) {
            pendingPagerIndex = pagerIndex
            pendingPagerFileId = fileId
        } else {
            pendingPagerIndex = null
            pendingPagerFileId = null
        }
        advanceNotice = null
    }

    /**
     * Advance landed on a non-audio file: playback stops here (the
     * handler pauses), the pager target stays pending for the return
     * sync, and the parked record is dropped — released only when no
     * full player still owns the player.
     */
    fun noteAdvanceNotAudio(
        player: Any,
        pagerIndex: Int,
        fileId: String,
        displayName: String = fileId
    ) {
        if (fullPlayerFileId == null) {
            // vc278 (Notes 7/54): island-origin advance onto a
            // non-playable item keeps the current media playing
            // and says why, instead of killing playback and
            // flipping the island to transfers-empty.
            advanceNotice =
                "Next is $displayName — open it in the player"
            return
        }
        pendingPagerIndex = pagerIndex
        pendingPagerFileId = fileId
        val current = parked
        if (current != null && current.player === player) {
            stopGuard()
            detachEndedWatcher(current)
            if (active?.player !== player) current.release()
            parked = null
        }
    }

    /**
     * Advance resolution timed out (guardian finding): the player
     * is left paused/ended under its old identity — never released,
     * never swapped — and the target stays as the pending pager
     * page, so the return sync (or the immediate foreground sync)
     * opens it through the ordinary page path with its own loading
     * surface instead of the advance hanging forever.
     */
    fun noteAdvanceResolveTimedOut(pagerIndex: Int, fileId: String) {
        if (fullPlayerFileId == null) {
            // Island advance: keep current media + island, say so.
            advanceNotice =
                "Next took too long to load — still here"
            return
        }
        pendingPagerIndex = pagerIndex
        pendingPagerFileId = fileId
    }

    /** Takes the pending pager target, if any, clearing it. */
    fun consumePendingPagerTarget(): Pair<Int, String>? {
        val index = pendingPagerIndex ?: return null
        val fileId = pendingPagerFileId ?: return null
        pendingPagerIndex = null
        pendingPagerFileId = null
        return index to fileId
    }


    private companion object {
        /** Same poll as the Arc in-player AB watcher. */
        const val PARKED_AB_POLL_MS = 250L
        const val PARKED_SLEEP_POLL_CAP_MS = 1_000L
    }
}
