package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.PlayerTheme

/**
 * vc216 Immersive view — Limusic's Immersive (APPLE_MUSIC) re-implemented
 * clean-room. vc218 ITEM A pass:
 * - D2: the content column is laid out inside the real system-bar insets
 *   plus a 16dp bottom clearance — the dock no longer sits in the nav
 *   bar. The backdrop stays full-bleed, as an immersive surface should.
 * - The bottom cluster NEVER auto-hides (his standing ruling) and the
 *   seek + transport are present in EVERY view, Lyrics and Queue
 *   included — a working pause is always on screen.
 * - D17: timer and speed exist exactly once — the dock capsule (with a
 *   divider between its two halves). The duplicate glyphs beside the
 *   title are removed. Timer opens the sleep-timer sheet (remaining time
 *   shows in the capsule while armed); speed opens the chooser sheet
 *   (D5/D6 — no tap-stepping).
 * - D21: prev/next are skip glyphs (⏮/⏭), not fast-forward/rewind; the
 *   unexplained centre label under the seek bar (album one track, title
 *   the next) is removed — elapsed left, remaining right, benchmark form.
 * - D7: the remaining readout is only printed when a duration exists;
 *   before that it reads 0:00 — never the −0:00 artefact, and the seek
 *   bar shows no fake progress.
 * - D26: shuffle, repeat and background playback join the main view as a
 *   bare-glyph utility row (they were missing entirely); volume stays.
 * - D11: the queue is a view inside the player with a real header
 *   (AltQueueBody), not a headerless full-screen overlay.
 * - D22: the lyric strip holds empty when no line is current.
 */
@Composable
internal fun AltPlayerImmersive(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    var view by remember { mutableStateOf(AltView.Player) }
    var showTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    // vc258: More-sheet lyrics-source open signal.
    var lyricsPickerSignal by remember { mutableStateOf(0) }
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val white = Color.White
    val whiteSecondary = Color.White.copy(alpha = 0.88f)
    val darkTokens = playerTokens(PlayerTheme.DARK, true)
    val darkActions = actions.copy(playerTheme = PlayerTheme.DARK, tokens = darkTokens)
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        // Frosted cover backdrop under a seed-tinted gradient:
        // vc265 speed rules — tiny pre-blurred wash, cached per song,
        // never a full-screen full-resolution blur.
        val wash = state.artworkWash ?: state.artwork
        if (wash != null) {
            Image(
                bitmap = wash,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        state.accent.copy(alpha = 0.62f),
                        state.accentDark.copy(alpha = 0.85f),
                        Color(0xFF14100E)
                    )
                )
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(bottom = 16.dp)
        ) {
            // Grabber.
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp).height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.35f))
                )
            }

            // vc270: header file count under the grabber.
            fileCountLabel(
                state.currentQueueIndex,
                state.queueItems.size,
                state.folderName
            )?.let { countLabel ->
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = 6.dp, start = 24.dp, end = 24.dp)
                        .testTag("file-count-label")
                )
            }

            // Body.
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    AltView.Player -> {
                        // Edge-to-edge artwork melting downward.
                        Box(
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f)
                                .altDoubleTapSeek(state, actions)
                        ) {
                            if (state.artwork != null) {
                                Image(
                                    bitmap = state.artwork,
                                    contentDescription = state.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                // Soft melt edge: the tiny pre-blurred
                                // wash over the cover's lower region
                                // (region-only, cached — vc265 speed
                                // rules), under the gradient below.
                                if (state.artworkWash != null) {
                                    Image(
                                        bitmap = state.artworkWash,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight(0.35f)
                                            .align(Alignment.BottomCenter)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(0.45f)
                                        .align(Alignment.BottomCenter)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    state.accentDark.copy(alpha = 0.9f)
                                                )
                                            )
                                        )
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.MusicNote, null,
                                        tint = whiteSecondary,
                                        modifier = Modifier.size(72.dp)
                                    )
                                }
                            }
                        }
                    }

                    AltView.Lyrics -> Box(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)
                            .altGlassCard(darkTokens.surface, darkTokens.border)
                            .padding(8.dp)
                    ) {
                        AltLyricsBody(
                            state = state,
                            actions = darkActions,
                            contentColor = white,
                            secondaryColor = whiteSecondary,
                            sideInset = 0.dp, // vc265: arrows gone, lyrics use full width
                            surfaceColor = darkTokens.surface,
                            accentColor = state.accent,
                            pickerOpenSignal = lyricsPickerSignal
                        )
                    }

                    AltView.Queue -> Column(modifier = Modifier.fillMaxSize()) {
                        // vc240: Shuffle | Loop pill (merged 3-state, the
                        // label itself carries the state). Two pills fit
                        // the 256dp available at 360dp portrait; the old
                        // three-pill row clipped its right pill. Tap
                        // cycles, long-press reverses.
                        val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 52.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ImmersivePill(
                                label = "Shuffle",
                                active = state.shuffle,
                                onClick = { actions.onToggleShuffle() }
                            )
                            ImmersivePill(
                                label = altLoopLabel(loopMode),
                                active = loopMode != AltLoopMode.OFF,
                                onClick = { cycleAltLoop(state, actions, reverse = false) },
                                onLongClick = { cycleAltLoop(state, actions, reverse = true) },
                                contentDescription = altLoopContentDescription(loopMode),
                                stateDescription = altLoopLabel(loopMode),
                                modifier = Modifier.testTag(ALT_LOOP_BUTTON_TAG)
                            )
                        }
                        AltQueueBody(
                            state = state,
                            actions = actions,
                            contentColor = white,
                            secondaryColor = whiteSecondary,
                            onPicked = { view = AltView.Player },
                            sideInset = 0.dp
                        )
                    }
                }
            }

            // Bottom cluster — always on screen (never-auto-hide ruling);
            // seek + transport are shared by all three views.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                if (view == AltView.Player) {
                    // Title row — text only; timer/speed live in the dock
                    // and nowhere else (D17).
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = white,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.playerMarquee(state.isPlaying)
                        )
                        if (state.artist.isNotBlank()) {
                            Text(
                                text = state.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = whiteSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    // Lyric strip (empty, never a glyph, when no line is
                    // current — D22).
                    Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
                        Text(
                            text = currentLyricLine(state) ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = white,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                val shownPositionMs = if (scrubFraction != null && state.durationMs > 0L) {
                    (scrubFraction!! * state.durationMs).toLong()
                } else {
                    state.positionMs
                }
                ThinSeekBar(
                    fraction = if (state.durationMs > 0L) {
                        state.positionMs.toFloat() / state.durationMs
                    } else {
                        0f
                    },
                    onSeekFraction = { f ->
                        if (state.durationMs > 0L) {
                            actions.onSeekTo((f * state.durationMs).toLong())
                        }
                    },
                    activeColor = Color.White,
                    inactiveColor = Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.testTag(ALT_SEEK_BAR_TAG),
                    onScrubFraction = { scrubFraction = it }
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        formatAltTime(shownPositionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = whiteSecondary
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        // D7: remaining only exists once a duration does.
                        if (state.durationMs > 0L) {
                            "-" + formatAltTime(
                                (state.durationMs - shownPositionMs).coerceAtLeast(0L)
                            )
                        } else {
                            "0:00"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = whiteSecondary
                    )
                }
                Spacer(Modifier.height(10.dp))
                ImmersiveTransport(state = state, actions = actions)
                // vc257: the volume row leaves the Player-only block —
                // Player, Lyrics and Queue all show it (the Lyrics/
                // Queue views had NO volume route at all), as the
                // shared live Material slider in a 44dp touch row
                // instead of the release-only 18dp ThinSeekBar. The
                // body above is weight(1f) and absorbs its height.
                Spacer(Modifier.height(8.dp))
                AltVolumeRow(
                    volume = state.volume,
                    onSetVolume = { actions.onSetVolume(it) },
                    contentColor = white,
                    secondaryColor = whiteSecondary,
                    accentColor = white
                )
                if (view == AltView.Player) {
                    Spacer(Modifier.height(10.dp))
                    // vc240 utility row: Shuffle | Loop (merged 3-state)
                    // | More | Background. 40dp glyph visuals in 48dp
                    // touch targets; 20dp between touch targets keeps
                    // the old 28dp visual gap, centred, never stretched.
                    // Speed stays in the dock capsule below — no second
                    // speed button, and it never clipped there.
                    val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            ALT_IMMERSIVE_UTILITY_TOUCH_GAP_DP.dp,
                            Alignment.CenterHorizontally
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ImmersiveGlyphButton(
                            active = state.shuffle,
                            onClick = { actions.onToggleShuffle() }
                        ) {
                            Icon(Icons.Filled.Shuffle, null, modifier = Modifier.size(22.dp))
                        }
                        ImmersiveGlyphButton(
                            active = loopMode != AltLoopMode.OFF,
                            onClick = { cycleAltLoop(state, actions, reverse = false) },
                            onLongClick = { cycleAltLoop(state, actions, reverse = true) },
                            contentDescription = altLoopContentDescription(loopMode),
                            stateDescription = altLoopLabel(loopMode),
                            modifier = Modifier.testTag(ALT_LOOP_BUTTON_TAG)
                        ) {
                            Icon(
                                if (loopMode == AltLoopMode.ONE) {
                                    Icons.Filled.RepeatOne
                                } else {
                                    Icons.Filled.Repeat
                                },
                                null,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        ImmersiveGlyphButton(
                            active = false,
                            onClick = { showMoreSheet = true }
                        ) {
                            Icon(Icons.Filled.MoreVert, "More controls", modifier = Modifier.size(22.dp))
                        }
                        ImmersiveGlyphButton(
                            active = state.backgroundPlayback,
                            onClick = { actions.onToggleBackgroundPlayback() }
                        ) {
                            Icon(Icons.Filled.PlayCircle, null, modifier = Modifier.size(22.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                } else {
                    // Lyrics/Queue: same air between volume row and dock.
                    Spacer(Modifier.height(10.dp))
                }

                // Dock: Lyrics circle · Timer|Speed capsule · Queue circle.
                Row(
                    modifier = Modifier.fillMaxWidth().testTag(ALT_BOTTOM_ROW_TAG),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ImmersiveDockCircle(
                        active = view == AltView.Lyrics,
                        onClick = {
                            view = if (view == AltView.Lyrics) AltView.Player else AltView.Lyrics
                        },
                        modifier = Modifier.testTag(ALT_LYRICS_BUTTON_TAG)
                    ) {
                        Icon(Icons.Filled.Lyrics, null, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(64.dp).height(40.dp)
                                .testTag(ALT_TIMER_BUTTON_TAG)
                                .clickable { showTimerSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            if (sleepRemaining != null) {
                                Text(
                                    text = sleepRemaining,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = white
                                )
                            } else {
                                Icon(
                                    Icons.Filled.Timer, null,
                                    tint = if (state.sleepDeadlineMs > 0L) white else whiteSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp).height(24.dp)
                                .background(Color.White.copy(alpha = 0.25f))
                        )
                        Box(
                            modifier = Modifier
                                .width(64.dp).height(40.dp)
                                .testTag(ALT_SPEED_BUTTON_TAG)
                                .clickable { showSpeedSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = altSpeedLabel(state.speed),
                                style = MaterialTheme.typography.labelLarge,
                                color = white
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    ImmersiveDockCircle(
                        active = view == AltView.Queue,
                        onClick = {
                            view = if (view == AltView.Queue) AltView.Player else AltView.Queue
                        },
                        modifier = Modifier.testTag(ALT_QUEUE_BUTTON_TAG)
                    ) {
                        Icon(Icons.Filled.QueueMusic, null, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        if (showTimerSheet) {
            AltSleepTimerSheet(state, actions) { showTimerSheet = false }
        }
        if (showSpeedSheet) {
            AltSpeedSheet(state, actions) { showSpeedSheet = false }
        }
        if (showMoreSheet) {
            AltMoreSheet(
                state, actions,
                onDismiss = { showMoreSheet = false },
                onOpenLyricsSource = {
                    view = AltView.Lyrics
                    lyricsPickerSignal++
                }
            )
        }
    }
}

/** Immersive transport: bare white SKIP glyphs (D21 — never the
 * fast-forward/rewind pair). */
@Composable
private fun ImmersiveTransport(
    state: AltPlayerState,
    actions: AltPlayerActions
) {
    val white = Color.White
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AltSkipButton(
            forward = false,
            seconds = state.seekStepSeconds,
            tokens = actions.tokens,
            onClick = { actions.onSeekBy(-state.seekStepSeconds.toLong() * 1_000L) },
            modifier = Modifier.size(48.dp)
        )
        // vc238 item 12: Previous always works, full strength.
        Box(
            modifier = Modifier.size(48.dp)
                .clickable { actions.onPrevious() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.SkipPrevious, null, tint = white, modifier = Modifier.size(40.dp))
        }
        Box(
            modifier = Modifier.size(68.dp)
                .clickable { actions.onPlayPause() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                null, tint = white, modifier = Modifier.size(58.dp)
            )
        }
        Box(
            modifier = Modifier.size(48.dp)
                .clickable(enabled = state.hasNext) { actions.onNext() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.SkipNext, null,
                tint = if (state.hasNext) white else white.copy(alpha = 0.45f),
                modifier = Modifier.size(40.dp)
            )
        }
        AltSkipButton(
            forward = true,
            seconds = state.seekStepSeconds,
            tokens = actions.tokens,
            onClick = { actions.onSeekBy(state.seekStepSeconds.toLong() * 1_000L) },
            modifier = Modifier.size(48.dp)
        )
    }
}

/**
 * Immersive utility glyph: 40dp visual centred in a 48dp touch target
 * (vc240). [onLongClick] is opt-in (the merged loop button's reverse
 * cycle); other glyphs keep plain tap behaviour.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImmersiveGlyphButton(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    stateDescription: String? = null,
    content: @Composable () -> Unit
) {
    // Captured under distinct names: inside semantics{} the receiver's
    // own contentDescription property would shadow the parameters.
    val loopCd = contentDescription
    val loopSd = stateDescription
    Box(
        modifier = modifier
            .size(ALT_LOOP_TOUCH_DP.dp)
            .clip(CircleShape)
            .then(
                if (loopCd != null || loopSd != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        if (loopCd != null) this.contentDescription = loopCd
                        if (loopSd != null) this.stateDescription = loopSd
                    }
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (active) Color.White.copy(alpha = 0.88f)
                    else Color.Black.copy(alpha = 0.38f)
                ),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides
                    if (active) Color.Black else Color.White
            ) { content() }
        }
    }
}

/**
 * Immersive queue pill: 40dp visual height in a 48dp touch height
 * (vc240). [onLongClick] is opt-in (the merged loop pill's reverse
 * cycle); the Shuffle pill keeps plain tap behaviour.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImmersivePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    stateDescription: String? = null
) {
    // Captured under distinct names: inside semantics{} the receiver's
    // own contentDescription property would shadow the parameters.
    val loopCd = contentDescription
    val loopSd = stateDescription
    Box(
        modifier = modifier
            .height(ALT_LOOP_TOUCH_DP.dp)
            .clip(RoundedCornerShape(24.dp))
            .then(
                if (loopCd != null || loopSd != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        if (loopCd != null) this.contentDescription = loopCd
                        if (loopSd != null) this.stateDescription = loopSd
                    }
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    if (active) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f)
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) Color.Black else Color.White
            )
        }
    }
}

@Composable
internal fun ImmersiveDockCircle(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(
                if (active) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides
                if (active) Color.Black else Color.White
        ) { content() }
    }
}
