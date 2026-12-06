package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.material.icons.filled.Speed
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.PlayerTheme

/**
 * vc216 M3 Expressive view — Limusic's M3 Expressive re-implemented
 * clean-room: plain surface page, 28dp artwork card, the cover lyric line
 * in the fold (faithful per Pranto's revised rule for these views), wavy
 * seek bar, the connected transport group whose play pill's corners morph
 * 22dp (playing) ↔ 34dp (paused), the six-slot connected button group, and
 * below-the-fold cards (Lyrics in a 300dp box, Queue) with a sticky
 * collapsed toolbar once the seek bar scrolls away. Limusic's heart is a
 * catalogue "like" — our files have no like, so its circle carries the
 * sleep timer instead (never a fake like). Artist/Description cards are
 * YouTube-bound and excluded.
 */
@Composable
internal fun AltPlayerExpressive(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = scheme.onSurface
    val secondaryColor = scheme.onSurfaceVariant
    val scrollState = rememberScrollState()
    var showLyricsCard by remember { mutableStateOf(true) }
    var showQueueCard by remember { mutableStateOf(false) }
    val playCorner by animateDpAsState(
        if (state.isPlaying) 22.dp else 34.dp, label = "altPlayCorner"
    )

    Box(modifier = modifier.fillMaxSize().background(scheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp)
        ) {
            // Header: circle dismiss · NOW PLAYING · square more (speed).
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.ExpandMore, null, tint = contentColor)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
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
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerHigh)
                        .clickable { actions.onCycleSpeed() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.MoreVert, null, tint = contentColor)
                }
            }
            Spacer(Modifier.height(20.dp))

            // Artwork card.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(scheme.surfaceContainer),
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
                        tint = secondaryColor, modifier = Modifier.size(72.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // Cover lyric line slot, centred in the fold.
            Box(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = currentLyricLine(state) ?: "♪",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondaryColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))

            // Info row + timer circle (Limusic's heart slot, honestly re-purposed).
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee()
                    )
                    val sub = listOf(state.artist, state.album)
                        .filter { it.isNotBlank() }.joinToString(" • ")
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.sleepDeadlineMs > 0L) scheme.primaryContainer
                            else scheme.surfaceContainerHigh
                        )
                        .clickable { actions.onCycleSleepTimer() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Timer, null, tint = contentColor, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.height(8.dp))

            WavySeekBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                bufferedMs = state.bufferedMs,
                isPlaying = state.isPlaying,
                activeColor = state.accent,
                inactiveColor = scheme.secondaryContainer,
                onSeekTo = { actions.onSeekTo(it) }
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(formatAltTime(state.positionMs), style = MaterialTheme.typography.bodySmall, color = secondaryColor)
                Spacer(Modifier.weight(1f))
                Text(formatAltTime(state.durationMs), style = MaterialTheme.typography.bodySmall, color = secondaryColor)
            }
            Spacer(Modifier.height(12.dp))

            // Connected transport group.
            Row(
                modifier = Modifier.fillMaxWidth().height(68.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier.weight(0.55f).fillMaxSize()
                        .alpha(if (state.hasPrevious) 1f else 0.4f)
                        .clip(RoundedCornerShape(34.dp))
                        .background(scheme.secondaryContainer)
                        .clickable(enabled = state.hasPrevious) { actions.onPrevious() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.SkipPrevious, null, tint = contentColor, modifier = Modifier.size(32.dp))
                }
                Box(
                    modifier = Modifier.weight(1.2f).fillMaxSize()
                        .clip(RoundedCornerShape(playCorner))
                        .background(state.accent)
                        .clickable { actions.onPlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        null, tint = Color.White, modifier = Modifier.size(34.dp)
                    )
                }
                Box(
                    modifier = Modifier.weight(0.55f).fillMaxSize()
                        .alpha(if (state.hasNext) 1f else 0.4f)
                        .clip(RoundedCornerShape(34.dp))
                        .background(scheme.secondaryContainer)
                        .clickable(enabled = state.hasNext) { actions.onNext() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.SkipNext, null, tint = contentColor, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.height(12.dp))

            // Connected button group: six slots.
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                ExpressiveSlot(
                    icon = Icons.Filled.Timer,
                    active = state.sleepDeadlineMs > 0L,
                    first = true, last = false,
                    modifier = Modifier.weight(1f)
                ) { actions.onCycleSleepTimer() }
                ExpressiveSlot(
                    icon = Icons.Filled.Speed,
                    active = false, first = false, last = false,
                    modifier = Modifier.weight(1f)
                ) { actions.onCycleSpeed() }
                ExpressiveSlot(
                    icon = Icons.Filled.Shuffle,
                    active = state.shuffle, first = false, last = false,
                    modifier = Modifier.weight(1f)
                ) { actions.onToggleShuffle() }
                ExpressiveSlot(
                    icon = if (state.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    active = state.repeatAll || state.repeatOne,
                    first = false, last = false,
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        state.repeatOne -> actions.onToggleRepeatOne()
                        state.repeatAll -> {
                            actions.onToggleRepeatAll()
                            actions.onToggleRepeatOne()
                        }
                        else -> actions.onToggleRepeatAll()
                    }
                }
                ExpressiveSlot(
                    icon = Icons.Filled.Lyrics,
                    active = showLyricsCard, first = false, last = false,
                    modifier = Modifier.weight(1f)
                ) { showLyricsCard = !showLyricsCard }
                ExpressiveSlot(
                    icon = Icons.Filled.QueueMusic,
                    active = showQueueCard, first = false, last = true,
                    modifier = Modifier.weight(1f)
                ) { showQueueCard = !showQueueCard }
            }
            Spacer(Modifier.height(16.dp))

            if (showLyricsCard) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(scheme.surfaceContainer)
                        .padding(15.dp)
                ) {
                    Text(
                        text = "Lyrics",
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor
                    )
                    Box(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                        AltLyricsBody(
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            secondaryColor = secondaryColor
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (showQueueCard) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(scheme.surfaceContainer)
                        .padding(15.dp)
                ) {
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor
                    )
                    Box(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                        AltQueueBody(
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            secondaryColor = secondaryColor,
                            onPicked = { }
                        )
                    }
                }
            }
        }

        // Sticky collapsed toolbar once the fold has scrolled away.
        if (scrollState.value > 420) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.artist.isNotBlank()) {
                            Text(
                                text = state.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape)
                            .clickable { actions.onPlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            null, tint = contentColor, modifier = Modifier.size(28.dp)
                        )
                    }
                }
                val frac = if (state.durationMs > 0L) {
                    (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
                Box(
                    modifier = Modifier.fillMaxWidth().height(1.dp)
                        .background(scheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(frac).height(1.dp)
                            .background(state.accent)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ExpressiveSlot(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(
        topStart = if (first) 24.dp else 6.dp,
        bottomStart = if (first) 24.dp else 6.dp,
        topEnd = if (last) 24.dp else 6.dp,
        bottomEnd = if (last) 24.dp else 6.dp
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (active) scheme.primaryContainer else scheme.surfaceContainerHigh)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = scheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}
