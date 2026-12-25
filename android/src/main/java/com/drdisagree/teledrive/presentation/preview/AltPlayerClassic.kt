package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * vc216 Classic view — Limusic's Classic (NowPlayingContentLimusic)
 * re-implemented clean-room on our core. vc218 ITEM A pass:
 * - D2: the whole content column is laid out inside the real system-bar
 *   insets (windowInsetsPadding) plus a 16dp bottom clearance, matching
 *   the Limusic benchmark on his phone (bottom row ends ~36px clear of
 *   the nav bar). The cover sits at the benchmark's own margins (100px =
 *   50dp at his density) inside the 24dp page margin, which also keeps it
 *   clear of the viewer's edge arrows (D9/D23).
 * - The 4 s transport fade is GONE (his standing never-auto-hide ruling):
 *   seek, transport and the utility row stay on screen in every view.
 * - D5/D6: the Timer square opens the real sleep-timer sheet (and shows
 *   the remaining time while armed); the speed circle opens the speed
 *   chooser sheet. Neither steps or cycles anything.
 * - D19: this view's own header (collapse chevron · Now Playing · more)
 *   is the only header on alt-audio pages — PreviewScreen suppresses its
 *   stock TopAppBar for these pages only. The more sheet carries volume
 *   and background playback (D26).
 * - D22: the cover lyric slot holds EMPTY when there is no current line —
 *   no placeholder glyph is drawn as content.
 */
@Composable
internal fun AltPlayerClassic(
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
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val scheme = MaterialTheme.colorScheme
    val contentColor = scheme.onSurface
    val secondaryColor = scheme.onSurfaceVariant
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)

    Box(modifier = modifier.fillMaxSize()) {
        // Frosted cover backdrop: vc265 speed rules — the tiny
        // pre-blurred wash (<=64px, cached per song) stretched behind
        // the player, never the full cover under a full-screen blur.
        val wash = state.artworkWash ?: state.artwork
        if (wash != null) {
            Image(
                bitmap = wash,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize()
                    .background(scheme.background.copy(alpha = 0.62f))
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                        state.accent.copy(
                            alpha = coverWashAlpha(
                                darkTheme = scheme.background.luminance() < 0.5f,
                                transparentTheme = false
                            )
                        ),
                        scheme.background
                    )
                    )
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 16.dp)
        ) {
            // The style's own header (benchmark: collapse chevron ·
            // centred Now Playing · one action on the right).
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { actions.onBack() }) {
                    Icon(Icons.Filled.ExpandMore, null, tint = contentColor)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = fileCountLabel(
                            state.currentQueueIndex,
                            state.queueItems.size,
                            state.folderName
                        ) ?: "Now Playing",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryColor
                    )
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.playerMarquee(state.isPlaying)
                    )
                }
                IconButton(onClick = { showMoreSheet = true }) {
                    Icon(Icons.Filled.MoreVert, null, tint = contentColor)
                }
            }
            Spacer(Modifier.height(12.dp))

            // Body: the three views swap in place.
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    AltView.Player -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .altDoubleTapSeek(state, actions)
                            .padding(horizontal = 26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.artwork != null) {
                            Image(
                                bitmap = state.artwork,
                                contentDescription = state.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = state.accent, spotColor = state.accent)
                                    .clip(RoundedCornerShape(16.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.MusicNote, null,
                                    tint = secondaryColor,
                                    modifier = Modifier.size(72.dp)
                                )
                            }
                        }
                    }

                    AltView.Lyrics -> Box(
                        modifier = Modifier.fillMaxSize().altGlassCard(
                            scheme.surfaceContainer.copy(alpha = 0.78f),
                            scheme.onSurface.copy(alpha = 0.18f)
                        ).padding(8.dp)
                    ) {
                        AltLyricsBody(
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            secondaryColor = secondaryColor,
                            surfaceColor = scheme.surfaceContainer,
                            accentColor = state.accent,
                            pickerOpenSignal = lyricsPickerSignal
                        )
                    }

                    AltView.Queue -> Box(
                        modifier = Modifier.fillMaxSize().altGlassCard(
                            scheme.surfaceContainer.copy(alpha = 0.78f),
                            scheme.onSurface.copy(alpha = 0.18f)
                        ).padding(8.dp)
                    ) {
                        AltQueueBody(
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            secondaryColor = secondaryColor,
                            onPicked = { view = AltView.Player }
                        )
                    }
                }
            }

            if (view == AltView.Player) {
                // The cover lyric line: a fixed two-line slot so the title
                // never moves (Limusic's CoverLyricLine). Empty — never a
                // placeholder glyph — when no line is current (D22).
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = currentLyricLine(state) ?: "",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Title / artist + heart (vc265: favourite beside the
                // title, Limusic's Now Playing pattern; hidden only
                // where the route has no favourite record).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.playerMarquee(state.isPlaying)
                        )
                        if (state.artist.isNotBlank()) {
                            Text(
                                text = state.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = secondaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.playerMarquee(state.isPlaying)
                            )
                        }
                    }
                    if (actions.onToggleFavourite != null) {
                        IconButton(
                            onClick = {
                                actions.onToggleFavourite?.invoke()
                            }
                        ) {
                            Icon(
                                imageVector = if (
                                    state.isFavourite == true
                                ) {
                                    Icons.Filled.Favorite
                                } else {
                                    Icons.Filled.FavoriteBorder
                                },
                                contentDescription = "Favourite",
                                tint = if (state.isFavourite == true) {
                                    state.accent
                                } else {
                                    secondaryColor
                                }
                            )
                        }
                    }
                }
            }

            // Fixed control cluster — always on screen, in every view
            // (never-auto-hide ruling).
            Column {
                WavySeekBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    bufferedMs = state.bufferedMs,
                    isPlaying = state.isPlaying,
                    activeColor = state.accent,
                    inactiveColor = scheme.secondaryContainer,
                    onSeekTo = { actions.onSeekTo(it) },
                    onScrubPosition = { scrubMs = it }
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = formatAltTime(scrubMs ?: state.positionMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor
                    )
                    Spacer(Modifier.weight(1f))
                    if (state.buffering) {
                        Text(
                            text = "Loading…",
                            style = MaterialTheme.typography.bodySmall,
                            color = state.accent
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    Text(
                        // D7/D8: an unloaded duration reads as a
                        // placeholder, never as a real 0:00 total.
                        text = if (state.durationMs > 0L) {
                            formatAltTime(state.durationMs)
                        } else {
                            "--:--"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor
                    )
                }
                // vc257: visible volume slider in the fixed cluster
                // (every view — Player/Lyrics/Queue share this
                // cluster), live while dragging, same state as the
                // More sheet's row. The artwork body above is the
                // flexible region and absorbs its height.
                AltVolumeRow(
                    volume = state.volume,
                    onSetVolume = { actions.onSetVolume(it) },
                    contentColor = contentColor,
                    secondaryColor = secondaryColor,
                    accentColor = state.accent
                )
                Spacer(Modifier.height(8.dp))
                // Transport: three filled pills in the cover's colour —
                // equal weight, as the benchmark's are (D20).
                val onAccent = guardedGlyphColor(Color.White, state.accent, Color.Black)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AltSkipButton(
                        forward = false,
                        seconds = state.seekStepSeconds,
                        tokens = actions.tokens,
                        onClick = { actions.onSeekBy(-state.seekStepSeconds.toLong() * 1_000L) },
                        modifier = Modifier.size(42.dp)
                    )
                    // vc238 item 12: Previous always works.
                    AltPill(
                        enabled = true,
                        width = 52,
                        height = 56,
                        color = state.accent,
                        onClick = { actions.onPrevious() }
                    ) {
                        Icon(Icons.Filled.SkipPrevious, null, tint = onAccent, modifier = Modifier.size(28.dp))
                    }
                    AltPill(
                        enabled = true,
                        width = 92,
                        height = 72,
                        color = state.accent,
                        onClick = { actions.onPlayPause() }
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            null, tint = onAccent, modifier = Modifier.size(38.dp)
                        )
                    }
                    AltPill(
                        enabled = state.hasNext,
                        width = 52,
                        height = 56,
                        color = state.accent,
                        onClick = { actions.onNext() }
                    ) {
                        Icon(
                            Icons.Filled.SkipNext, null,
                            // Disabled Next dims only its glyph.
                            tint = if (state.hasNext) onAccent
                            else onAccent.copy(alpha = 0.45f),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    AltSkipButton(
                        forward = true,
                        seconds = state.seekStepSeconds,
                        tokens = actions.tokens,
                        onClick = { actions.onSeekBy(state.seekStepSeconds.toLong() * 1_000L) },
                        modifier = Modifier.size(42.dp)
                    )
                }
                // vc257: 20 -> 12dp, part of the volume row's height
                // reclaimed from air so the cluster grows by 36dp net.
                Spacer(Modifier.height(12.dp))
                // vc240: Timer | Loop (merged 3-state) | Speed (second
                // loop position) | Lyrics | Shuffle | Queue. The whole
                // row is visible without scrolling at 360dp portrait
                // (312dp available: six 48dp touch targets, 44/46dp
                // visuals centred inside) and landscape centres the
                // capped cluster instead of stretching. The old row
                // overflowed by 48dp behind a horizontal scroll, which
                // left the speed circle half off-screen.
                val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = ALT_CLASSIC_ROW_MAX_WIDTH_DP.dp)
                            .fillMaxWidth()
                            .testTag(ALT_BOTTOM_ROW_TAG),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AltSquare(
                            active = state.sleepDeadlineMs > 0L,
                            onClick = { showTimerSheet = true },
                            modifier = Modifier.testTag(ALT_TIMER_BUTTON_TAG)
                        ) {
                            if (sleepRemaining != null) {
                                Text(
                                    text = sleepRemaining,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.primary
                                )
                            } else {
                                Icon(Icons.Filled.Timer, null, modifier = Modifier.size(22.dp))
                            }
                        }
                        AltSquare(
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
                        // Speed circle: 46dp visual in a 48dp touch target,
                        // centre aligned with the squares.
                        Box(
                            modifier = Modifier
                                .size(ALT_LOOP_TOUCH_DP.dp)
                                .clip(CircleShape)
                                .testTag(ALT_SPEED_BUTTON_TAG)
                                .clickable { showSpeedSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(state.accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = altSpeedLabel(state.speed),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = guardedGlyphColor(Color.White, state.accent, Color.Black)
                                )
                            }
                        }
                        AltSquare(
                            active = view == AltView.Lyrics,
                            onClick = {
                                view = if (view == AltView.Lyrics) AltView.Player else AltView.Lyrics
                            },
                            modifier = Modifier.testTag(ALT_LYRICS_BUTTON_TAG)
                        ) {
                            Icon(Icons.Filled.Lyrics, null, modifier = Modifier.size(22.dp))
                        }
                        AltSquare(
                            active = state.shuffle,
                            onClick = { actions.onToggleShuffle() }
                        ) {
                            Icon(Icons.Filled.Shuffle, null, modifier = Modifier.size(22.dp))
                        }
                        AltSquare(
                            active = view == AltView.Queue,
                            onClick = {
                                view = if (view == AltView.Queue) AltView.Player else AltView.Queue
                            },
                            modifier = Modifier.testTag(ALT_QUEUE_BUTTON_TAG)
                        ) {
                            Icon(Icons.Filled.QueueMusic, null, modifier = Modifier.size(22.dp))
                        }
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

@Composable
internal fun AltPill(
    enabled: Boolean,
    width: Int,
    height: Int,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // vc238 item 12: the pill segment is always full strength; a
    // disabled cell dims only its glyph (caller's tint).
    Box(
        modifier = modifier
            .width(width.dp)
            .height(height.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * Classic utility square: 44dp visual centred in a 48dp touch target
 * (vc240). [onLongClick] is opt-in (the merged loop button's reverse
 * cycle); squares without it keep plain tap behaviour.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AltSquare(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    stateDescription: String? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    // Captured under distinct names: inside semantics{} the receiver's
    // own contentDescription property would shadow the parameters.
    val loopCd = contentDescription
    val loopSd = stateDescription
    Box(
        modifier = modifier
            .size(ALT_LOOP_TOUCH_DP.dp)
            .clip(RoundedCornerShape(14.dp))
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
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (active) scheme.primaryContainer.copy(alpha = 0.72f)
                    else scheme.surfaceContainerHigh.copy(alpha = 0.55f)
                )
                .border(
                    1.dp,
                    if (active) scheme.primary else scheme.onSurface.copy(alpha = 0.3f),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides
                    if (active) scheme.primary else scheme.onSurface
            ) { content() }
        }
    }
}

internal fun altSpeedLabel(speed: Float): String =
    if (speed == speed.toLong().toFloat()) "${speed.toLong()}×" else "${speed}×"
