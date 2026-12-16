package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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
}

/**
 * Koin singleton holding at most one parked player. The player itself is
 * carried as an opaque handle plus the operations the mini-player and
 * the reclaim path need, so the state decisions are host-testable with a
 * fake handle (the production handle is the page's ExoPlayer).
 */
class BackgroundPlaybackController {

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
        val retry: () -> Unit = {}
    )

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
        val old = parked
        if (old != null && old !== playback) old.release()
        parked = playback
    }

    /**
     * Hands the parked playback for [fileId] back to a newly opened full
     * player (the same player instance, position and state preserved).
     * Returns null when nothing is parked for that file.
     */
    fun reclaim(fileId: String): ParkedPlayback? {
        val current = parked ?: return null
        if (current.fileId != fileId) return null
        parked = null
        return current
    }

    /** Stops and releases the parked playback (mini-player close, or the
     * master toggle turned OFF — OFF means no background audio at all). */
    fun stopParked() {
        parked?.release()
        parked = null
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
}
