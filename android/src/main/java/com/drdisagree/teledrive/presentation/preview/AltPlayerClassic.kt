package com.drdisagree.teledrive.presentation.preview

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * vc216 Classic view — Limusic's Classic (NowPlayingContentLimusic)
 * re-implemented clean-room on our core: square cover on its own frosted
 * blur, the cover lyric line under the artwork (faithful per Pranto's
 * 2026-12-07 revised rule for these views; word sweep arrives with vc215's
 * word timings — until then the line renders whole, as a line-synced line),
 * wavy seek bar, three filled capsule transport pills in the cover's
 * colour, and the outlined-square utility row. Player/Lyrics/Queue swap in
 * place above the fixed controls; on Lyrics/Queue the transport cluster
 * fades after 4 s without a touch, exactly as Limusic does (revised rule).
 * Excluded as YouTube-bound: comments, add-to-playlist, Song|Video switch.
 */
@Composable
internal fun AltPlayerClassic(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    var view by remember { mutableStateOf(AltView.Player) }
    var poke by remember { mutableIntStateOf(0) }
    val controlsVisible = rememberAltControlsVisible(view, poke)
    val touch = { poke++ }
    val scheme = MaterialTheme.colorScheme
    val contentColor = scheme.onSurface
    val secondaryColor = scheme.onSurfaceVariant

    Box(modifier = modifier.fillMaxSize()) {
        // Frosted cover backdrop (gradient stands in pre-Android 12).
        if (state.artwork != null && Build.VERSION.SDK_INT >= 31) {
            Image(
                bitmap = state.artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(80.dp)
            )
            Box(
                Modifier.fillMaxSize()
                    .background(scheme.background.copy(alpha = 0.62f))
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(state.accent.copy(alpha = 0.55f), scheme.background)
                    )
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 12.dp)
        ) {
            // Header: "Now Playing" + the queue position line.
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondaryColor
                )
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee()
                )
            }
            Spacer(Modifier.height(12.dp))

            // Body: the three views swap in place.
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    AltView.Player -> Box(
                        modifier = Modifier.fillMaxSize(),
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

                    AltView.Lyrics -> AltLyricsBody(
                        state = state,
                        actions = actions,
                        contentColor = contentColor,
                        secondaryColor = secondaryColor
                    )

                    AltView.Queue -> AltQueueBody(
                        state = state,
                        actions = actions,
                        contentColor = contentColor,
                        secondaryColor = secondaryColor,
                        onPicked = { view = AltView.Player; touch() }
                    )
                }
            }

            if (view == AltView.Player) {
                // The cover lyric line: a fixed two-line slot so the title
                // never moves (Limusic's CoverLyricLine).
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = currentLyricLine(state) ?: "♪",
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // Title / artist.
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee()
                )
                if (state.artist.isNotBlank()) {
                    Text(
                        text = state.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee()
                    )
                }
            }

            // Fixed control cluster — fades on Lyrics/Queue after 4 s idle
            // (Limusic's rule for these views), never on the Player view.
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    WavySeekBar(
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        bufferedMs = state.bufferedMs,
                        isPlaying = state.isPlaying,
                        activeColor = state.accent,
                        inactiveColor = scheme.secondaryContainer,
                        onSeekTo = { actions.onSeekTo(it); touch() }
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = formatAltTime(state.positionMs),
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
                            text = formatAltTime(state.durationMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryColor
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Transport: three filled pills in the cover's colour.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AltPill(
                            enabled = state.hasPrevious,
                            width = 80,
                            height = 64,
                            color = state.accent,
                            onClick = { actions.onPrevious(); touch() }
                        ) {
                            Icon(Icons.Filled.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                        AltPill(
                            enabled = true,
                            width = 120,
                            height = 80,
                            color = state.accent,
                            onClick = { actions.onPlayPause(); touch() }
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                null, tint = Color.White, modifier = Modifier.size(42.dp)
                            )
                        }
                        AltPill(
                            enabled = state.hasNext,
                            width = 80,
                            height = 64,
                            color = state.accent,
                            onClick = { actions.onNext(); touch() }
                        ) {
                            Icon(Icons.Filled.SkipNext, null, tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    // Utility squares + the filled speed circle.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AltSquare(
                            active = state.sleepDeadlineMs > 0L,
                            onClick = { actions.onCycleSleepTimer(); touch() }
                        ) {
                            Icon(Icons.Filled.Timer, null, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        AltSquare(
                            active = state.repeatAll || state.repeatOne,
                            onClick = {
                                when {
                                    state.repeatOne -> actions.onToggleRepeatOne()
                                    state.repeatAll -> {
                                        actions.onToggleRepeatAll()
                                        actions.onToggleRepeatOne()
                                    }
                                    else -> actions.onToggleRepeatAll()
                                }
                                touch()
                            }
                        ) {
                            Icon(
                                if (state.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                null, modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        AltSquare(
                            active = view == AltView.Lyrics,
                            onClick = {
                                view = if (view == AltView.Lyrics) AltView.Player else AltView.Lyrics
                                touch()
                            }
                        ) {
                            Icon(Icons.Filled.Lyrics, null, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        AltSquare(
                            active = state.shuffle,
                            onClick = { actions.onToggleShuffle(); touch() }
                        ) {
                            Icon(Icons.Filled.Shuffle, null, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        AltSquare(
                            active = view == AltView.Queue,
                            onClick = {
                                view = if (view == AltView.Queue) AltView.Player else AltView.Queue
                                touch()
                            }
                        ) {
                            Icon(Icons.Filled.QueueMusic, null, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(state.accent)
                                .clickable { actions.onCycleSpeed(); touch() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = altSpeedLabel(state.speed),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }
                }
            }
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
    Box(
        modifier = modifier
            .width(width.dp)
            .height(height.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(color)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
internal fun AltSquare(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(
                1.dp,
                if (active) scheme.primary else scheme.onSurface.copy(alpha = 0.3f),
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides
                if (active) scheme.primary else scheme.onSurface
        ) { content() }
    }
}

internal fun altSpeedLabel(speed: Float): String =
    if (speed == speed.toLong().toFloat()) "${speed.toLong()}×" else "${speed}×"
