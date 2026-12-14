package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * vc235 Arc audio now-playing layout (blueprint §2), a pure view over the
 * same [AltPlayerState]/[AltPlayerActions] snapshot the other alternate
 * styles consume. Artwork-tinted background over the token stage colour,
 * square cover (swipe = previous/next track), Add/Timer/Equalizer/Speed
 * action row, ±10 s seek row, and the five-cell 50 dp pill transport.
 * Surfaces and content come from [PlayerTokens] so Dark/Light/glass keep
 * working; [ArcAccent] is the active-state colour. Controls never
 * auto-hide (the alternate styles' standing rule).
 */
@Composable
internal fun ArcAudioPlayerLayout(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    val tokens = actions.tokens
    val content = tokens.content
    val secondary = tokens.secondary
    // Light content means a dark stage (and vice versa): tint the stage
    // with the artwork colour in the direction the theme can read.
    val darkStage = content.luminance() > 0.5f
    val tint = if (darkStage) {
        state.accentDark.copy(alpha = 0.55f)
    } else {
        state.accent.copy(alpha = 0.18f)
    }

    var showQueueSheet by remember { mutableStateOf(false) }
    var showTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showOverflowSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)
    val timerArmed = state.sleepDeadlineMs > 0L || state.endOfSongTimer

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.stageBackground)
            .testTag("arc-audio-root")
    ) {
        Box(Modifier.fillMaxSize().background(tint))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
        ) {
            // Top row: collapse, queue, (spacer), favourite, overflow.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { actions.onBack() }) {
                    Icon(Icons.Filled.ExpandMore, "Collapse", tint = content)
                }
                IconButton(
                    onClick = { showQueueSheet = true },
                    modifier = Modifier.testTag("arc-audio-queue-btn")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.QueueMusic, "Playing queue",
                        tint = content
                    )
                }
                Spacer(Modifier.weight(1f))
                if (actions.onToggleFavourite != null) {
                    IconButton(onClick = { actions.onToggleFavourite?.invoke() }) {
                        Icon(
                            if (state.isFavourite == true) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Filled.FavoriteBorder
                            },
                            contentDescription = "Favourite",
                            tint = if (state.isFavourite == true) ArcAccent else content
                        )
                    }
                }
                IconButton(
                    onClick = { showOverflowSheet = true },
                    modifier = Modifier.testTag("arc-audio-overflow")
                ) {
                    Icon(Icons.Filled.MoreVert, "More", tint = content)
                }
            }

            // Cover: square, ~16 dp side margins, shrinks with the space
            // left over on short screens. Swipe left/right changes track.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                val coverSize = minOf(maxWidth, maxHeight)
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.surface)
                        .pointerInput(state.hasPrevious, state.hasNext) {
                            var dragTotal = 0f
                            val threshold = 64.dp.toPx()
                            detectHorizontalDragGestures(
                                onDragStart = { dragTotal = 0f },
                                onDragEnd = {
                                    when {
                                        dragTotal <= -threshold && state.hasNext ->
                                            actions.onNext()
                                        dragTotal >= threshold && state.hasPrevious ->
                                            actions.onPrevious()
                                    }
                                    dragTotal = 0f
                                },
                                onDragCancel = { dragTotal = 0f }
                            ) { change, dragAmount ->
                                change.consume()
                                dragTotal += dragAmount
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (state.artwork != null) {
                        Image(
                            bitmap = state.artwork,
                            contentDescription = state.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Filled.MusicNote, null,
                            tint = secondary,
                            modifier = Modifier.size(96.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = state.title,
                fontSize = 22.sp,
                color = content,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .basicMarquee()
            )
            Text(
                text = state.artist.ifBlank { state.album }.ifBlank { " " },
                fontSize = 14.sp,
                color = secondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )

            Spacer(Modifier.height(12.dp))
            // Action row: Add / Timer / Equalizer / Speed, four equal cells.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArcActionCell(
                    icon = Icons.Filled.PlaylistAdd,
                    label = "Add",
                    tint = content,
                    modifier = Modifier.weight(1f)
                ) { showAddSheet = true }
                ArcActionCell(
                    icon = Icons.Filled.Timer,
                    label = when {
                        sleepRemaining != null -> sleepRemaining
                        state.endOfSongTimer -> "End"
                        else -> "Timer"
                    },
                    tint = if (timerArmed) ArcAccent else content,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arc-audio-timer")
                ) { showTimerSheet = true }
                ArcActionCell(
                    icon = Icons.Filled.GraphicEq,
                    label = "Equalizer",
                    tint = content,
                    modifier = Modifier.weight(1f)
                ) { showEqualizerSheet = true }
                ArcActionCell(
                    icon = Icons.Filled.Speed,
                    label = if (state.speed != 1f) speedLabel(state.speed) else "Speed",
                    tint = if (state.speed != 1f) ArcAccent else content,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arc-audio-speed")
                ) { showSpeedSheet = true }
            }

            Spacer(Modifier.height(8.dp))
            // Seek row: −10 s, slider (scrub commits on release, as the
            // other styles' seek bars do), +10 s; times under the bar ends.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { actions.onSeekBy(-10_000L) }) {
                    Icon(Icons.Filled.Replay10, "Back 10 seconds", tint = content)
                }
                val duration = state.durationMs
                val shownMs = scrubMs ?: state.positionMs
                Slider(
                    value = if (duration > 0L) {
                        (shownMs.toFloat() / duration).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    onValueChange = { fraction ->
                        if (duration > 0L) scrubMs = (fraction * duration).toLong()
                    },
                    onValueChangeFinished = {
                        scrubMs?.let { actions.onSeekTo(it) }
                        scrubMs = null
                    },
                    valueRange = 0f..1f,
                    enabled = duration > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = content,
                        activeTrackColor = content,
                        inactiveTrackColor = secondary.copy(alpha = 0.5f),
                        disabledThumbColor = secondary,
                        disabledActiveTrackColor = secondary,
                        disabledInactiveTrackColor = secondary.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { actions.onSeekBy(10_000L) }) {
                    Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = content)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // Aligned to the seek bar's ends: side margin + the
                    // 48 dp seek-step buttons flanking the bar.
                    .padding(horizontal = 64.dp)
            ) {
                Text(
                    text = formatArcTime(scrubMs ?: state.positionMs),
                    fontSize = 14.sp,
                    color = secondary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (state.durationMs > 0L) {
                        formatArcTime(state.durationMs)
                    } else {
                        "--:--"
                    },
                    fontSize = 14.sp,
                    color = secondary
                )
            }

            Spacer(Modifier.height(12.dp))
            // Pill transport: Shuffle | Previous | Play/Pause | Next |
            // Repeat, five equal cells, 2 dp gaps after Shuffle and before
            // Repeat, 16 dp outer corners.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
                    .height(50.dp)
                    .testTag("arc-audio-pill"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArcPillCell(
                    shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                    fill = tokens.surface,
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onToggleShuffle() }
                ) {
                    Icon(
                        Icons.Filled.Shuffle, "Shuffle",
                        tint = if (state.shuffle) ArcAccent else content,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
                ArcPillCell(
                    shape = RoundedCornerShape(0.dp),
                    fill = tokens.surface,
                    enabled = state.hasPrevious,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onPrevious() }
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious, "Previous",
                        tint = content,
                        modifier = Modifier.size(28.dp)
                    )
                }
                ArcPillCell(
                    shape = RoundedCornerShape(0.dp),
                    fill = tokens.surface,
                    enabled = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arc-audio-play"),
                    onClick = { actions.onPlayPause() }
                ) {
                    when {
                        state.buffering -> CircularProgressIndicator(
                            color = content,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp)
                        )
                        state.ended -> Icon(
                            Icons.Filled.Replay, "Replay",
                            tint = content,
                            modifier = Modifier.size(30.dp)
                        )
                        state.isPlaying -> Icon(
                            Icons.Filled.Pause, "Pause",
                            tint = content,
                            modifier = Modifier.size(32.dp)
                        )
                        else -> Icon(
                            Icons.Filled.PlayArrow, "Play",
                            tint = content,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                ArcPillCell(
                    shape = RoundedCornerShape(0.dp),
                    fill = tokens.surface,
                    enabled = state.hasNext,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onNext() }
                ) {
                    Icon(
                        Icons.Filled.SkipNext, "Next",
                        tint = content,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.width(2.dp))
                ArcPillCell(
                    shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                    fill = tokens.surface,
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        // Same off → repeat-all → repeat-one → off cycle as
                        // the Classic style's repeat square.
                        when {
                            state.repeatOne -> actions.onToggleRepeatOne()
                            state.repeatAll -> {
                                actions.onToggleRepeatAll()
                                actions.onToggleRepeatOne()
                            }
                            else -> actions.onToggleRepeatAll()
                        }
                    }
                ) {
                    Icon(
                        if (state.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = if (state.repeatAll || state.repeatOne) {
                            ArcAccent
                        } else {
                            content
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        if (showQueueSheet) {
            ArcQueueSheet(
                tokens = tokens,
                items = state.queueItems,
                currentIndex = state.currentQueueIndex,
                shuffle = state.shuffle,
                repeatAll = state.repeatAll,
                showDragHandles = true,
                onToggleShuffle = { actions.onToggleShuffle() },
                onToggleRepeatAll = { actions.onToggleRepeatAll() },
                onSelect = { actions.onSelectQueueItem(it) },
                onDismiss = { showQueueSheet = false }
            )
        }
        if (showTimerSheet) {
            ArcTimerSheet(
                tokens = tokens,
                deadlineMs = state.sleepDeadlineMs,
                endOfTrackSelected = state.endOfSongTimer,
                endLabel = "End of the song",
                onPickMinutes = { minutes ->
                    actions.onSetEndOfSongTimer(false)
                    actions.onSetSleepTimerMinutes(minutes)
                },
                onPickEndOfTrack = {
                    actions.onClearSleepTimer()
                    actions.onSetEndOfSongTimer(true)
                },
                onTurnOff = {
                    actions.onClearSleepTimer()
                    actions.onSetEndOfSongTimer(false)
                },
                onDismiss = { showTimerSheet = false }
            )
        }
        if (showSpeedSheet) {
            ArcSpeedSheet(
                tokens = tokens,
                speed = state.speed,
                onSetSpeed = { actions.onSetSpeed(it) },
                onDismiss = { showSpeedSheet = false }
            )
        }
        if (showEqualizerSheet) {
            ArcEqualizerSheet(
                tokens = tokens,
                audioSessionId = state.audioSessionId,
                onDismiss = { showEqualizerSheet = false }
            )
        }
        if (showAddSheet) {
            ArcAddToPlaylistSheet(
                tokens = tokens,
                isFavourite = state.isFavourite,
                onToggleFavourite = actions.onToggleFavourite,
                onDismiss = { showAddSheet = false }
            )
        }
        if (showLyricsSheet) {
            ArcSheetScaffold(tokens, "Lyrics", onDismiss = { showLyricsSheet = false }) {
                AltLyricsBody(
                    state = state,
                    actions = actions,
                    contentColor = content,
                    secondaryColor = secondary,
                    modifier = Modifier.height(480.dp)
                )
            }
        }
        if (showOverflowSheet) {
            ArcSheetScaffold(tokens, null, onDismiss = { showOverflowSheet = false }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(start = 27.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.title,
                        fontSize = 18.sp,
                        color = content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (actions.onShowInfo != null) {
                        IconButton(onClick = {
                            showOverflowSheet = false
                            actions.onShowInfo?.invoke()
                        }) {
                            Icon(Icons.Filled.Info, "Properties", tint = content)
                        }
                    }
                }
                ArcSheetRow(tokens, Icons.Filled.PlaylistAdd, "Add to playlist", onClick = {
                    showOverflowSheet = false
                    showAddSheet = true
                })
                if (actions.onRename != null) {
                    ArcSheetRow(tokens, Icons.Filled.Edit, "Rename", onClick = {
                        showOverflowSheet = false
                        actions.onRename?.invoke()
                    })
                }
                if (actions.onShare != null) {
                    ArcSheetRow(tokens, Icons.Filled.Share, "Share", onClick = {
                        showOverflowSheet = false
                        actions.onShare?.invoke()
                    })
                }
                if (actions.onDelete != null) {
                    ArcSheetRow(tokens, Icons.Filled.Delete, "Delete", onClick = {
                        showOverflowSheet = false
                        actions.onDelete?.invoke()
                    })
                }
                if (state.lyricsState != null) {
                    ArcSheetRow(tokens, Icons.Filled.Lyrics, "Lyrics", onClick = {
                        showOverflowSheet = false
                        showLyricsSheet = true
                    })
                }
                ArcSheetRow(
                    tokens = tokens,
                    icon = null,
                    label = "Background playback",
                    onClick = { actions.onToggleBackgroundPlayback() },
                    trailing = {
                        Switch(
                            checked = state.backgroundPlayback,
                            onCheckedChange = { actions.onToggleBackgroundPlayback() },
                            colors = SwitchDefaults.colors(checkedThumbColor = ArcAccent)
                        )
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 27.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeDown, null,
                        tint = content, modifier = Modifier.size(24.dp)
                    )
                    Slider(
                        value = state.volume,
                        onValueChange = { actions.onSetVolume(it) },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = ArcAccent,
                            activeTrackColor = ArcAccent,
                            inactiveTrackColor = secondary.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp, null,
                        tint = content, modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

/** One Add/Timer/Equalizer/Speed cell: 24 dp icon over a 12 sp label. */
@Composable
private fun ArcActionCell(
    icon: ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** One cell of the pill transport bar. */
@Composable
private fun ArcPillCell(
    shape: RoundedCornerShape,
    fill: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(fill)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}
