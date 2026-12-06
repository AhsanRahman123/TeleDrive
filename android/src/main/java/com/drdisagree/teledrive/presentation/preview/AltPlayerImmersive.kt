package com.drdisagree.teledrive.presentation.preview

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.PlayerTheme

/**
 * vc216 Immersive view — Limusic's Immersive (APPLE_MUSIC) re-implemented
 * clean-room: always dark, no containers, the edge-to-edge cover melting
 * into its own frosted backdrop, bare white glyphs, the thumbless thin
 * slider that swells under the finger, a volume row (OUR player's volume —
 * Limusic drives the device volume; the difference is stated in the round
 * report), and the bottom dock swapping Main/Lyrics/Queue bodies. On the
 * Lyrics view the bottom cluster auto-hides when untouched, as Limusic's
 * does (Pranto's revised rule for these views). The centre dock capsule
 * carries Timer | Speed where Limusic carries Output | Listen Together —
 * Listen Together is a hosted service and does not transfer; the output
 * caption is omitted (no output-routing sheet exists in our player).
 */
@Composable
internal fun AltPlayerImmersive(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    var view by remember { mutableStateOf(AltView.Player) }
    var poke by remember { mutableIntStateOf(0) }
    val controlsVisible = rememberAltControlsVisible(view, poke)
    val touch = { poke++ }
    val white = Color.White
    val whiteSecondary = Color.White.copy(alpha = 0.7f)
    val darkTokens = playerTokens(PlayerTheme.DARK, true)
    val darkActions = actions.copy(playerTheme = PlayerTheme.DARK, tokens = darkTokens)

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        // Frosted cover backdrop under a seed-tinted gradient.
        if (state.artwork != null && Build.VERSION.SDK_INT >= 31) {
            Image(
                bitmap = state.artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(80.dp)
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

        Column(modifier = Modifier.fillMaxSize()) {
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

            // Body.
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    AltView.Player -> {
                        // Edge-to-edge artwork melting downward.
                        Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
                            if (state.artwork != null) {
                                Image(
                                    bitmap = state.artwork,
                                    contentDescription = state.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                // Soft + heavy blur copies at the melt edge.
                                if (Build.VERSION.SDK_INT >= 31) {
                                    Image(
                                        bitmap = state.artwork,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight(0.35f)
                                            .align(Alignment.BottomCenter)
                                            .blur(40.dp)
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

                    AltView.Lyrics -> AltLyricsBody(
                        state = state,
                        actions = darkActions,
                        contentColor = white,
                        secondaryColor = whiteSecondary
                    )

                    AltView.Queue -> Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ImmersivePill(
                                label = "Shuffle",
                                active = state.shuffle,
                                onClick = { actions.onToggleShuffle(); touch() }
                            )
                            ImmersivePill(
                                label = if (state.repeatOne) "Repeat one" else "Repeat",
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
                            )
                        }
                        AltQueueBody(
                            state = state,
                            actions = actions,
                            contentColor = white,
                            secondaryColor = whiteSecondary,
                            onPicked = { view = AltView.Player; touch() }
                        )
                    }
                }
            }

            // Bottom cluster — auto-hides on the Lyrics view when untouched
            // (Limusic's rule), always present on Main/Queue.
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 36.dp)
                ) {
                    if (view == AltView.Player) {
                        // Title row: bare glyphs on the right (timer, speed).
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = white,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.basicMarquee()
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
                            Box(
                                modifier = Modifier.size(40.dp)
                                    .clickable { actions.onCycleSleepTimer(); touch() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Timer, null,
                                    tint = if (state.sleepDeadlineMs > 0L) white else whiteSecondary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Box(
                                modifier = Modifier.size(40.dp)
                                    .clickable { actions.onCycleSpeed(); touch() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = altSpeedLabel(state.speed),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = white
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        // Lyric strip.
                        Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
                            Text(
                                text = currentLyricLine(state) ?: "♪",
                                style = MaterialTheme.typography.bodyMedium,
                                color = white,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(2.dp))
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
                                touch()
                            },
                            activeColor = Color.White,
                            inactiveColor = Color.White.copy(alpha = 0.3f)
                        )
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                formatAltTime(state.positionMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = whiteSecondary
                            )
                            Spacer(Modifier.weight(1f))
                            if (state.album.isNotBlank()) {
                                Text(
                                    state.album,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.45f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.weight(1f))
                            }
                            Text(
                                "-" + formatAltTime(
                                    (state.durationMs - state.positionMs).coerceAtLeast(0L)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = whiteSecondary
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        // Transport: bare white glyphs.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(58.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(56.dp)
                                    .alpha(if (state.hasPrevious) 1f else 0.4f)
                                    .clickable(enabled = state.hasPrevious) {
                                        actions.onPrevious(); touch()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.FastRewind, null, tint = white, modifier = Modifier.size(46.dp))
                            }
                            Box(
                                modifier = Modifier.size(76.dp)
                                    .clickable { actions.onPlayPause(); touch() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    null, tint = white, modifier = Modifier.size(66.dp)
                                )
                            }
                            Box(
                                modifier = Modifier.size(56.dp)
                                    .alpha(if (state.hasNext) 1f else 0.4f)
                                    .clickable(enabled = state.hasNext) {
                                        actions.onNext(); touch()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.FastForward, null, tint = white, modifier = Modifier.size(46.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        // Volume row (player volume).
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeDown, null,
                                tint = whiteSecondary, modifier = Modifier.size(18.dp)
                            )
                            ThinSeekBar(
                                fraction = state.volume,
                                onSeekFraction = { actions.onSetVolume(it) },
                                activeColor = Color.White,
                                inactiveColor = Color.White.copy(alpha = 0.3f),
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp, null,
                                tint = whiteSecondary, modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                    }

                    // Dock: Lyrics circle · Timer|Speed capsule · Queue circle.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ImmersiveDockCircle(
                            active = view == AltView.Lyrics,
                            onClick = {
                                view = if (view == AltView.Lyrics) AltView.Player else AltView.Lyrics
                                touch()
                            }
                        ) {
                            Icon(Icons.Filled.Lyrics, null, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Box(
                                modifier = Modifier.width(64.dp).height(40.dp)
                                    .clickable { actions.onCycleSleepTimer(); touch() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Timer, null,
                                    tint = if (state.sleepDeadlineMs > 0L) white else whiteSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Box(
                                modifier = Modifier.width(64.dp).height(40.dp)
                                    .clickable { actions.onCycleSpeed(); touch() },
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
                                touch()
                            }
                        ) {
                            Icon(Icons.Filled.QueueMusic, null, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImmersivePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (active) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f)
            )
            .clickable { onClick() }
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

@Composable
internal fun ImmersiveDockCircle(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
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
