package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc260 slice D: the same-player advance execution the
 * [BackgroundPlaybackController] runs in its own scope, plus the
 * shared media-source recipe and parked/active record factories the
 * two player engines and the advance all use — one construction
 * site per shape, so a transferred player is indistinguishable from
 * a parked/reclaimed one.
 *
 * The advance never touches the pager, composition, or lifecycle:
 * it resolves the target's terminal content through the caller's
 * [resolveContent] (PreviewScreen wires it to
 * PreviewViewModel.terminalContentForAdvance — contentFor().first
 * terminal, bypassing lifecycle collection), swaps the SAME
 * player's media source via [buildMediaSource], prepares and plays,
 * and leaves a pending pager target for the ON_START sync. vc273
 * point 14: same-kind video swaps like audio (island next/prev);
 * a cross-kind/non-media target pauses here and the pager sync on
 * return opens it through the ordinary page path.
 */

/**
 * The one media recipe, extracted from MediaPlayer/AltAudioPlayer:
 * local files play from their path, streamed files through the
 * Telegram data source (parted when the file has parts), audio
 * streamed sources ride through router restarts with more load
 * retries (vc258; streamed video keeps the default policy — locked
 * path). Returns null for non-media content.
 *
 * Local construction is [DefaultMediaSourceFactory] — exactly the
 * factory ExoPlayer.setMediaItem used before this extraction, so
 * a local HLS/DASH/SS manifest still routes to its adaptive source
 * instead of being forced through ProgressiveMediaSource (guardian
 * finding: local video is locked ground, its construction must
 * not change as a side effect of the advance sharing this recipe).
 */
@OptIn(UnstableApi::class)
internal fun buildMediaSource(
    context: Context,
    content: PreviewContent,
    title: String,
    dataSourceFactory: TelegramDataSourceFactory
): MediaSource? = when (content) {
    is PreviewContent.LocalMedia -> DefaultMediaSourceFactory(context)
        .createMediaSource(
            MediaItem.Builder()
                .setUri(Uri.fromFile(File(content.path)))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                .build()
        )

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
        val sourceFactory = ProgressiveMediaSource.Factory(factory)
        if (content.isAudio) {
            sourceFactory.setLoadErrorHandlingPolicy(
                DefaultLoadErrorHandlingPolicy(6)
            )
        }
        sourceFactory.createMediaSource(
            MediaItem.Builder()
                .setUri("telegram://stream")
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                .build()
        )
    }

    else -> null
}

/** Whether [content] is playable audio for a same-player swap. */
internal fun PreviewContent.isAudioMedia(): Boolean = when (this) {
    is PreviewContent.LocalMedia -> isAudio
    is PreviewContent.StreamedMedia -> isAudio
    else -> false
}

/** Whether [content] is playable video for a same-player swap. */
internal fun PreviewContent.isVideoMedia(): Boolean = when (this) {
    is PreviewContent.LocalMedia -> !isAudio
    is PreviewContent.StreamedMedia -> !isAudio
    else -> false
}

/**
 * vc273 point 14: a same-player swap is allowed within one kind —
 * audio to audio (existing) and video to video (the island's dead
 * next/prev). Cross-kind and non-media targets keep the old
 * stop-and-pager-sync behaviour, so a mixed queue never turns the
 * audio player into a video surface or the reverse.
 */
internal fun advanceSwapAllowed(
    currentCategory: FileCategory,
    content: PreviewContent
): Boolean = when (currentCategory) {
    FileCategory.AUDIO -> content.isAudioMedia()
    FileCategory.VIDEO -> content.isVideoMedia()
    else -> false
}

/**
 * vc265: the production ENDED watcher the controller attaches to
 * the live audio player. ENDED reports end-of-song; READY/BUFFERING
 * report leaving ENDED (replay, seek, next track loading) so the
 * controller's exactly-once latch re-arms for the next genuine end.
 */
internal fun exoEndedWatcher(
    player: ExoPlayer
): (onEnded: () -> Unit, onNotEnded: () -> Unit) -> () -> Unit =
    { onEnded, onNotEnded ->
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> onEnded()
                    Player.STATE_READY, Player.STATE_BUFFERING ->
                        onNotEnded()
                }
            }
        }
        player.addListener(listener)
        val detach: () -> Unit = { player.removeListener(listener) }
        detach
    }

/**
 * The parked record for [player] under [fileId]'s identity — the
 * exact lambdas MediaPlayer/AltAudioPlayer used to build inline at
 * their dispose sites, shared with the advance transfer.
 */
internal fun parkedPlaybackFor(
    context: Context,
    player: ExoPlayer,
    fileId: String,
    title: String,
    isAudio: Boolean,
    session: PlayerSession
): BackgroundPlaybackController.ParkedPlayback =
    BackgroundPlaybackController.ParkedPlayback(
        fileId = fileId,
        title = title,
        // vc278 Note 78: island/notification read the same tag
        // identity the full player shows, live from the player so
        // metadata arriving after parking still lands.
        displayTitle = {
            resolveTrackDisplay(
                player.mediaMetadata.title?.toString(),
                player.mediaMetadata.artist?.toString(),
                title
            ).first
        },
        displayArtist = {
            resolveTrackDisplay(
                player.mediaMetadata.title?.toString(),
                player.mediaMetadata.artist?.toString(),
                title
            ).second
        },
        isAudio = isAudio,
        player = player,
        isPlaying = { player.isPlaying },
        play = {
            // vc240 item 4: ended + play() is a dead button.
            if (parkedPlayAction(
                    player.playbackState == Player.STATE_ENDED
                ) == ParkedPlayAction.SEEK_ZERO_AND_PLAY
            ) {
                player.seekTo(0)
            }
            player.play()
        },
        pause = { player.pause() },
        release = { player.release() },
        restart = {
            executePrevious(
                player = exoPreviousPlayer(player),
                hasPreviousTarget = false,
                clearResume = { PlaybackResumeStore.clear(context, fileId) },
                onPreviousFile = {}
            )
        },
        isBuffering = {
            player.playbackState == Player.STATE_BUFFERING ||
                (player.playWhenReady &&
                    player.playbackState != Player.STATE_READY &&
                    player.playbackState != Player.STATE_ENDED &&
                    player.playerError == null)
        },
        playbackError = { player.playerError?.errorCodeName },
        retry = {
            player.prepare()
            player.playWhenReady = true
        },
        // vc241: parked sleep/AB enforcement reads this session.
        session = session,
        currentPositionMs = { player.currentPosition },
        seekToMs = { target -> player.seekTo(target) },
        // vc263: mini/floating seek bar reads this same player.
        durationMs = { player.duration },
        volume = { player.volume },
        setVolume = { value -> player.volume = value.coerceIn(0f, 1f) },
        isEnded = { player.playbackState == Player.STATE_ENDED },
        addEndedWatcher = exoEndedWatcher(player)
    )

/** The active registration for an on-screen audio [player]. */
internal fun activePlaybackFor(
    player: ExoPlayer,
    fileId: String,
    title: String
): BackgroundPlaybackController.ActivePlayback =
    BackgroundPlaybackController.ActivePlayback(
        fileId = fileId,
        title = title,
        displayTitle = {
            resolveTrackDisplay(
                player.mediaMetadata.title?.toString(),
                player.mediaMetadata.artist?.toString(),
                title
            ).first
        },
        displayArtist = {
            resolveTrackDisplay(
                player.mediaMetadata.title?.toString(),
                player.mediaMetadata.artist?.toString(),
                title
            ).second
        },
        isAudio = true,
        player = player,
        isPlaying = { player.isPlaying },
        playWhenReady = { player.playWhenReady },
        isBuffering = { player.playbackState == Player.STATE_BUFFERING },
        play = { player.play() },
        pause = { player.pause() },
        isEnded = { player.playbackState == Player.STATE_ENDED },
        addEndedWatcher = exoEndedWatcher(player)
    )

/**
 * The advance handler's mutable queue position. PreviewScreen syncs
 * it from the settled pager page while the pager is the truth; a
 * background advance moves it first and the pager follows on
 * ON_START. [adoptIdentity] re-seats it from the live player
 * identity whenever they disagree (files list refreshed, screen
 * recreated), so the handler can never advance from a stale index.
 */
internal class QueueAdvanceState(initialIndex: Int) {
    var currentIndex: Int = initialIndex

    fun adoptIdentity(files: List<DriveFile>, liveFileId: String?) {
        if (liveFileId == null) return
        if (files.getOrNull(currentIndex)?.id == liveFileId) return
        val found = files.indexOfFirst { it.id == liveFileId }
        if (found >= 0) currentIndex = found
    }
}

/**
 * Bound on one advance's content resolution (guardian finding):
 * terminalContentForAdvance collects first{terminal} with no
 * bound, so a wedged resolver hung the advance forever —
 * advancePending never cleared, the FGS/wake lock held by the
 * pending policy, every later Next/ENDED coalesced. Generous:
 * a pre-resolved or local target returns instantly and a streamed
 * target on a slow network still gets half a minute; past that
 * the advance fails cleanly (see executeQueueAdvance).
 */
internal const val ADVANCE_RESOLVE_TIMEOUT_MS: Long = 30_000L

/** [resolve] bounded by [timeoutMs]; null on timeout. */
internal suspend fun resolveAdvanceContent(
    timeoutMs: Long = ADVANCE_RESOLVE_TIMEOUT_MS,
    resolve: suspend () -> PreviewContent
): PreviewContent? = withTimeoutOrNull(timeoutMs) { resolve() }

/**
 * Executes one advance for the Files-pager queue. Called only
 * through [BackgroundPlaybackController.requestAdvance], in the
 * controller scope.
 *
 * Preserved rules: repeat-one never reaches here on FINISHED (the
 * player loops in place; a manual skip clears it, matching the old
 * new-player-per-page semantics), repeat-all wraps, shuffle history
 * is pushed/consumed exactly once and only after the swap lands,
 * the sleep deadline carries across tracks (and if it fell due
 * during resolution the next track loads paused), per-file AB /
 * end-timer state resets, the last track stops (paused, so the FGS
 * poll can retire the service), and a non-audio target is never
 * swapped into the audio player.
 */
internal suspend fun executeQueueAdvance(
    direction: AdvanceDirection,
    files: List<DriveFile>,
    state: QueueAdvanceState,
    session: PlayerSession,
    controller: BackgroundPlaybackController,
    context: Context,
    dataSourceFactory: TelegramDataSourceFactory,
    resolveContent: suspend (DriveFile) -> PreviewContent,
    isStarted: () -> Boolean,
    syncPager: (index: Int, animate: Boolean) -> Unit,
    // Master background-playback toggle at registration (the
    // handler is re-registered when it flips). Governs only the
    // FGS/notification start on transfer — see noteAdvanceTransferred.
    backgroundToggleOn: Boolean = true,
    // Bug-hunt H1: queue Autoplay, read live by the handler lambda.
    queueAutoplay: () -> Boolean = { true },
    candidate: () -> Int = {
        if (files.size > 1) Random.nextInt(files.size - 1) else 0
    }
): AdvanceOutcome {
    // vc273 point 14: the live record is the parked one when no
    // full player is on screen (island next/prev, audio or video),
    // else the active full-player record (audio; video full-player
    // next/prev keep the pager step and never reach here).
    val liveFileId = if (controller.fullPlayerFileId == null) {
        controller.parked?.fileId ?: controller.active?.fileId
    } else {
        controller.active?.fileId ?: controller.parked?.fileId
    }
    state.adoptIdentity(files, liveFileId)
    val currentIndex = state.currentIndex
    val current = files.getOrNull(currentIndex) ?: return AdvanceOutcome.FAILED
    if (liveFileId != current.id) return AdvanceOutcome.FAILED
    val player = (if (controller.fullPlayerFileId == null) {
        controller.parked?.player ?: controller.active?.player
    } else {
        controller.active?.player ?: controller.parked?.player
    }) as? ExoPlayer ?: return AdvanceOutcome.FAILED
    if (!controller.isCurrentPlaybackPlayer(player)) return AdvanceOutcome.FAILED

    // vc265: end-of-song timer armed — stop here, never advance.
    // The page listener used to own this check, but the controller
    // watcher now reports ENDED too (parked has no page), so the
    // handler itself must honour it or a parked end-of-song would
    // advance over the timer.
    if (direction == AdvanceDirection.FINISHED && session.endOfVideoTimer) {
        session.endOfVideoTimer = false
        PlaybackResumeStore.clear(context, current.id)
        player.pause()
        return AdvanceOutcome.NO_TARGET
    }

    // Bug-hunt H1: queue Autoplay OFF — stop at the end of this
    // song. Manual Next/Previous never reach this gate, and
    // repeat-one loops inside the player without reporting ENDED,
    // so it keeps looping. Repeat-all does not override the
    // switch: wrapping to the next song is exactly the autoplay
    // the user turned off. Pausing clears playWhenReady so the
    // FGS policy retires instead of lingering on an ended player.
    if (direction == AdvanceDirection.FINISHED && !queueAutoplay()) {
        PlaybackResumeStore.clear(context, current.id)
        player.pause()
        return AdvanceOutcome.NO_TARGET
    }

    var shuffleHistoryTarget: Int? = null
    val targetIndex: Int? = when (direction) {
        AdvanceDirection.NEXT, AdvanceDirection.FINISHED -> nextQueueTarget(
            position = currentIndex,
            count = files.size,
            shuffle = session.shuffle,
            repeatAll = session.repeatAll,
            candidate = candidate()
        )

        AdvanceDirection.PREVIOUS -> {
            // The shared Previous seam decides restart vs navigate
            // with the live position/ended state, exactly as the
            // in-player button does.
            val historyTarget = session.peekShuffleHistory(currentIndex, files.size)
            val hasPreviousTarget = historyTarget != null || currentIndex > 0 ||
                (session.repeatAll && files.size > 1)
            val action = executePrevious(
                player = exoPreviousPlayer(player),
                hasPreviousTarget = hasPreviousTarget,
                clearResume = { PlaybackResumeStore.clear(context, current.id) },
                onPreviousFile = {}
            )
            if (action == PreviousAction.RESTART_CURRENT) {
                return AdvanceOutcome.RESTARTED
            }
            shuffleHistoryTarget = historyTarget
            historyTarget ?: previousQueueTarget(
                position = currentIndex,
                count = files.size,
                repeatAll = session.repeatAll,
                shuffleHistoryTop = null
            )
        }
    }

    if (targetIndex == null) {
        if (direction == AdvanceDirection.FINISHED) {
            if (session.repeatAll && files.size <= 1) {
                // vc265: repeat-all with a single-song queue restarts
                // it (the page listener's rule), parked included.
                PlaybackResumeStore.clear(context, current.id)
                player.seekTo(0)
                player.playWhenReady = true
                player.play()
                return AdvanceOutcome.RESTARTED
            }
            // Last track: stop for real. Pausing clears playWhenReady
            // so the FGS policy retires the service instead of
            // lingering on an ended player.
            PlaybackResumeStore.clear(context, current.id)
            player.pause()
        }
        return AdvanceOutcome.NO_TARGET
    }
    val target = files.getOrNull(targetIndex) ?: return AdvanceOutcome.FAILED

    val content = resolveAdvanceContent { resolveContent(target) }
        ?: run {
            // Resolution wedged past the bound: fail the advance
            // (pending clears in the controller), leave the player
            // paused/ended under its old identity, and park the
            // target as the pending pager page so the return sync
            // opens it through the ordinary page path. Foreground:
            // sync now, the page shows its own loading surface.
            if (controller.isCurrentPlaybackPlayer(player) &&
                controller.playbackFileIdFor(player) == current.id
            ) {
                if (controller.fullPlayerFileId == null &&
                    direction != AdvanceDirection.FINISHED
                ) {
                    // vc278 (Notes 7/54): island advance timeout
                    // keeps the current media playing in place;
                    // no pause, no queue move, words in island.
                    controller.noteAdvanceResolveTimedOut(
                        targetIndex, target.id
                    )
                } else {
                    player.pause()
                    state.currentIndex = targetIndex
                    controller.noteAdvanceResolveTimedOut(
                        targetIndex, target.id
                    )
                    if (isStarted()) {
                        controller.consumePendingPagerTarget()
                        // vc278 lyrics Note 19: audio advance syncs
                        // pager instantly, video keeps animation.
                        syncPager(
                            targetIndex,
                            advancePagerAnimate(
                                target.category == FileCategory.AUDIO
                            )
                        )
                    }
                }
                }
            }
            return AdvanceOutcome.FAILED
        }

    // The user may have moved on while content resolved (pager swipe
    // built a new player, mini close released this one): never swap
    // a player that is no longer the live playback.
    if (!controller.isCurrentPlaybackPlayer(player)) return AdvanceOutcome.FAILED
    if (controller.playbackFileIdFor(player) != current.id) {
        return AdvanceOutcome.FAILED
    }

    if (!advanceSwapAllowed(current.category, content)) {
        // vc278 (Notes 7/54): a manual island advance onto a
        // cross-kind/non-media item must not kill playback or
        // vanish the island — stay on the current item, keep
        // playing, and surface plain words. Full-player and
        // FINISHED behaviour below is locked ground.
        if (controller.fullPlayerFileId == null &&
            direction != AdvanceDirection.FINISHED
        ) {
            controller.noteAdvanceNotAudio(
                player, targetIndex, target.id, target.name
            )
            return AdvanceOutcome.NOT_AUDIO
        }
        // Cross-kind or non-media target: stop here, leave the
        // pager target pending, and let the return sync open it
        // through its ordinary page. Same-kind video swaps below
        // exactly like audio (vc273 point 14).
        if (direction == AdvanceDirection.FINISHED) {
            PlaybackResumeStore.clear(context, current.id)
        } else {
            saveResume(context, current.id, player)
        }
        player.pause()
        state.currentIndex = targetIndex
        controller.noteAdvanceNotAudio(player, targetIndex, target.id)
        if (isStarted()) {
            controller.consumePendingPagerTarget()
            syncPager(
                        targetIndex,
                        advancePagerAnimate(
                            target.category == FileCategory.AUDIO
                        )
                    )
        }
        return AdvanceOutcome.NOT_AUDIO
    }

    val source = buildMediaSource(context, content, target.name, dataSourceFactory)
        ?: return AdvanceOutcome.FAILED

    // Resume bookkeeping for the track being left, mirroring the old
    // page-dispose saves: finished clears, a manual skip remembers.
    if (direction == AdvanceDirection.FINISHED) {
        PlaybackResumeStore.clear(context, current.id)
    } else {
        saveResume(context, current.id, player)
    }

    // Per-file state does not carry to the next track (the same reset
    // MediaPlayer's fileId effect runs on a pager switch); the sleep
    // deadline, shuffle and repeat-all are session state and carry.
    session.abRepeatA = -1L
    session.abRepeatB = -1L
    session.endOfVideoTimer = false
    session.arcStateFileId = target.id
    if (direction != AdvanceDirection.FINISHED &&
        player.repeatMode == Player.REPEAT_MODE_ONE
    ) {
        // A manual skip leaves repeat-one behind, as it did when the
        // next page built a fresh player. (FINISHED never fires
        // under repeat-one — the player loops in place.)
        player.repeatMode = Player.REPEAT_MODE_OFF
    }

    // A sleep deadline that fell due while resolving wins over
    // autoplay: load the next track paused, deadline consumed.
    val sleepDue = sleepTimerDue(
        session.sleepTimerDeadlineMillis,
        System.currentTimeMillis()
    )
    if (sleepDue) {
        session.sleepTimerDeadlineMillis = 0L
        session.sleepTimerPresetMinutes = 0
    }

    player.setMediaSource(source)
    val resumePosition = PlaybackResumeStore.load(context, target.id)
    if (resumePosition > 0L) player.seekTo(resumePosition)
    player.prepare()
    player.playWhenReady = !sleepDue
    if (!sleepDue) player.play()

    // Shuffle history moves exactly once, after the swap has landed.
    if (direction != AdvanceDirection.PREVIOUS &&
        session.shuffle && files.size > 1
    ) {
        session.pushShuffleHistory(currentIndex)
    }
    shuffleHistoryTarget?.let { session.consumeShuffleHistory(it) }

    state.currentIndex = targetIndex
    controller.noteAdvanceTransferred(
        player = player,
        fileId = target.id,
        title = target.name,
        pagerIndex = targetIndex,
        parkedPlayback = parkedPlaybackFor(
            context = context,
            player = player,
            fileId = target.id,
            title = target.name,
            isAudio = target.category == FileCategory.AUDIO,
            session = session
        ),
        // Guardian finding: a foreground advance with the toggle
        // OFF must not start the FGS/notification; the controller
        // decides from the toggle + parked/full-player state.
        backgroundToggleOn = backgroundToggleOn
    )
    if (isStarted()) {
        controller.consumePendingPagerTarget()
        syncPager(
                        targetIndex,
                        advancePagerAnimate(
                            target.category == FileCategory.AUDIO
                        )
                    )
    }
    return AdvanceOutcome.ADVANCED
}

private fun saveResume(context: Context, fileId: String, player: ExoPlayer) {
    if (player.playbackState == Player.STATE_READY ||
        player.playbackState == Player.STATE_BUFFERING
    ) {
        PlaybackResumeStore.save(
            context,
            fileId,
            player.currentPosition,
            player.duration
        )
    }
}

/**
 * Warms the predicted next track's content while the current one
 * plays. Prediction is exact only without shuffle (a shuffle draw
 * cannot be known ahead), and only audio targets are resolved — a
 * predicted video/image is left for its page, never pre-fetched.
 */
internal suspend fun preResolvePredictedNext(
    files: List<DriveFile>,
    state: QueueAdvanceState,
    session: PlayerSession,
    controller: BackgroundPlaybackController,
    resolveContent: suspend (DriveFile) -> PreviewContent
) {
    if (session.shuffle) return
    val liveFileId = controller.active?.takeIf { it.isAudio }?.fileId
        ?: controller.parked?.takeIf { it.isAudio }?.fileId
        ?: return
    state.adoptIdentity(files, liveFileId)
    val targetIndex = nextQueueTarget(
        position = state.currentIndex,
        count = files.size,
        shuffle = false,
        repeatAll = session.repeatAll,
        candidate = 0
    ) ?: return
    val target = files.getOrNull(targetIndex) ?: return
    if (target.category != FileCategory.AUDIO) return
    // Same bound as the advance itself: a wedged warm-up must not
    // hang its job until the next prediction cancels it.
    resolveAdvanceContent { resolveContent(target) }
}
