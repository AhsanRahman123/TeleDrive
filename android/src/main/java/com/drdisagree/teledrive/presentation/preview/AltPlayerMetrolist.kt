package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.activeLyricIndex
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_lyrics_loading
import com.drdisagree.teledrive.resources.player_lyrics_none
import com.drdisagree.teledrive.resources.player_lyrics_not_found_on_source
import com.drdisagree.teledrive.resources.player_lyrics_source_unreachable
import com.drdisagree.teledrive.resources.player_lyrics_unavailable
import org.jetbrains.compose.resources.stringResource

/**
 * vc265 Metrolist style — Metrolist v14.2.0's player experience
 * reimplemented for his files from the 2026-12-25 study evidence
 * (official Android screenshots: Now Playing, lyrics, mini pill;
 * light-theme v14.2.0 queue frames). Expressive pieces kept:
 * huge rounded cover on a cover-tinted wash, giant labelled
 * Play/Pause pill flanked by round prev/next, connected pill
 * action row (queue / sleep / shuffle / lyrics / repeat / more),
 * queue sheet with source + count + filter chips + tinted current
 * row, giant centred lyrics with a glyph-mask word sweep.
 *
 * Deliberately NOT imported (style yes, weight no, itel S23):
 * animated-gradient/liquid backgrounds, canvas video covers,
 * blur surfaces, the YouTube catalogue/sign-in/streaming, cast,
 * and the audio/video toggle (his file is audio; the centre pill
 * toggles Now Playing/Lyrics instead, so no dead control ships).
 * The wash is one static gradient; lyric layout is measured once
 * per line/width/scale and only the visible lines draw; the
 * lyrics clock extrapolates between polls and never runs
 * backwards, with presentation-lead compensation capped at
 * 120ms. Paused or off the lyrics view, no frame loop runs.
 *
 * Licence: Metrolist is GPL-3.0; this is original code following
 * its user-visible layout/mechanisms (see MetrolistPlayerLogic).
 */
@Composable
internal fun AltPlayerMetrolist(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var view by remember { mutableStateOf(AltView.Player) }
    var showQueue by remember { mutableStateOf(false) }
    var showTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var lyricsPickerSignal by remember { mutableStateOf(0) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)

    // Cover-tinted wash: static gradient, no blur, no animation.
    val wash = Brush.verticalGradient(
        listOf(
            state.accentDark.copy(alpha = 0.85f),
            scheme.surface
        )
    )

    Box(modifier = modifier.fillMaxSize().background(wash)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val landscape = metrolistIsLandscape(
                maxWidth.value, maxHeight.value
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 16.dp)
            ) {
                MetrolistHeader(
                    state = state,
                    view = view,
                    onBack = actions.onBack,
                    onView = { view = it },
                    onMore = { showMoreSheet = true }
                )
                // vc270: header file count under the header row.
                fileCountLabel(
                    state.currentQueueIndex,
                    state.queueItems.size,
                    state.folderName
                )?.let { countLabel ->
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                            .padding(top = 6.dp)
                            .testTag("file-count-label")
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (landscape && view == AltView.Player) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            MetrolistCover(state, actions)
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(modifier = Modifier.weight(1.15f)) {
                            Spacer(Modifier.weight(1f))
                            MetrolistTitleRow(state, actions)
                            Spacer(Modifier.height(8.dp))
                            MetrolistSeek(state, actions, scrubMs) {
                                scrubMs = it
                            }
                            MetrolistVolume(state, actions)
                            Spacer(Modifier.height(8.dp))
                            MetrolistSkipSpeedRow(state, actions) {
                                showSpeedSheet = true
                            }
                            Spacer(Modifier.height(8.dp))
                            MetrolistSkipSpeedRow(state, actions) {
                        showSpeedSheet = true
                    }
                    Spacer(Modifier.height(8.dp))
                    MetrolistTransport(state, actions)
                            Spacer(Modifier.height(12.dp))
                            MetrolistActionRow(
                                state, actions, view, showQueue,
                                sleepRemaining,
                                onQueue = { showQueue = !showQueue },
                                onTimer = { showTimerSheet = true },
                                onLyrics = {
                                    view = if (view == AltView.Lyrics) {
                                        AltView.Player
                                    } else {
                                        AltView.Lyrics
                                    }
                                },
                                onMore = { showMoreSheet = true }
                            )
                        }
                    }
                } else {
                    // Flexible region: cover, or the giant lyrics.
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (view == AltView.Lyrics) {
                            MetrolistLyrics(
                                state = state,
                                actions = actions,
                                pickerOpenSignal = lyricsPickerSignal,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            MetrolistCover(state, actions)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (view == AltView.Lyrics) {
                        MetrolistMiniTitleRow(state)
                        Spacer(Modifier.height(4.dp))
                    } else {
                        MetrolistTitleRow(state, actions)
                        Spacer(Modifier.height(8.dp))
                    }
                    MetrolistSeek(state, actions, scrubMs) { scrubMs = it }
                    if (view == AltView.Player) {
                        MetrolistVolume(state, actions)
                    }
                    Spacer(Modifier.height(8.dp))
                    MetrolistSkipSpeedRow(state, actions) {
                        showSpeedSheet = true
                    }
                    Spacer(Modifier.height(8.dp))
                    MetrolistTransport(state, actions)
                    Spacer(Modifier.height(12.dp))
                    MetrolistActionRow(
                        state, actions, view, showQueue, sleepRemaining,
                        onQueue = { showQueue = !showQueue },
                        onTimer = { showTimerSheet = true },
                        onLyrics = {
                            view = if (view == AltView.Lyrics) {
                                AltView.Player
                            } else {
                                AltView.Lyrics
                            }
                        },
                        onMore = { showMoreSheet = true }
                    )
                }
            }

            if (showQueue) {
                MetrolistQueueSheet(
                    state = state,
                    actions = actions,
                    onClose = { showQueue = false },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 40.dp)
                )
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
private fun MetrolistHeader(
    state: AltPlayerState,
    view: AltView,
    onBack: () -> Unit,
    onView: (AltView) -> Unit,
    onMore: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                .clickable { onBack() }
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.ExpandMore, null, tint = scheme.onSurface)
        }
        Spacer(Modifier.weight(1f))
        // Centre segmented pill (Metrolist's audio/video toggle
        // position): Now Playing | Lyrics, both real views.
        Row(
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                .padding(4.dp)
        ) {
            listOf(AltView.Player to "Playing", AltView.Lyrics to "Lyrics")
                .forEach { (target, label) ->
                    val selected = view == target
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(
                                if (selected) scheme.onSurface
                                else Color.Transparent
                            )
                            .clickable { onView(target) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag(
                                if (target == AltView.Lyrics) {
                                    "metrolist-lyrics-toggle"
                                } else {
                                    "metrolist-playing-toggle"
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) scheme.surface
                            else scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                .clickable { onMore() }
                .semantics { contentDescription = "More" },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MoreVert, null, tint = scheme.onSurface)
        }
    }
}

@Composable
private fun MetrolistCover(state: AltPlayerState, actions: AltPlayerActions) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .aspectRatio(1f)
            .altDoubleTapSeek(state, actions)
            .clip(RoundedCornerShape(28.dp))
            .background(scheme.surfaceContainer)
            .testTag("metrolist-cover"),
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
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(72.dp)
            )
        }
    }
}

@Composable
private fun MetrolistTitleRow(state: AltPlayerState, actions: AltPlayerActions) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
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
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val shareAction = actions.onShare
        if (shareAction != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                    .clickable { shareAction() }
                    .semantics { contentDescription = "Share" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Share, null,
                    tint = scheme.onSurface, modifier = Modifier.size(20.dp)
                )
            }
        }
        val favourite = state.isFavourite
        val toggleFavourite = actions.onToggleFavourite
        if (favourite != null && toggleFavourite != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                    .clickable { toggleFavourite() }
                    .semantics {
                        contentDescription = if (favourite) {
                            "Remove from favourites"
                        } else {
                            "Add to favourites"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (favourite) Icons.Filled.Favorite
                    else Icons.Filled.FavoriteBorder,
                    null,
                    tint = if (favourite) state.accent
                    else scheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Lyrics view's small cover + title above the seek bar (seen). */
@Composable
private fun MetrolistMiniTitleRow(state: AltPlayerState) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (state.artwork != null) {
                Image(
                    bitmap = state.artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Filled.MusicNote, null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (state.artist.isNotBlank()) {
                Text(
                    text = state.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MetrolistSeek(
    state: AltPlayerState,
    actions: AltPlayerActions,
    scrubMs: Long?,
    onScrub: (Long?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val fraction = if (state.durationMs > 0L) {
        ((scrubMs ?: state.positionMs).toFloat() / state.durationMs)
            .coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        ThinSeekBar(
            fraction = fraction,
            onSeekFraction = { f ->
                if (state.durationMs > 0L) {
                    actions.onSeekTo((f * state.durationMs).toLong())
                }
            },
            activeColor = scheme.onSurface,
            inactiveColor = scheme.onSurface.copy(alpha = 0.3f),
            modifier = Modifier.testTag("metrolist-seek"),
            onScrubFraction = { f ->
                onScrub(
                    if (f != null && state.durationMs > 0L) {
                        (f * state.durationMs).toLong()
                    } else {
                        null
                    }
                )
            }
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                formatAltTime(scrubMs ?: state.positionMs),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (state.durationMs > 0L) {
                    formatAltTime(state.durationMs)
                } else {
                    "--:--"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetrolistVolume(state: AltPlayerState, actions: AltPlayerActions) {
    val scheme = MaterialTheme.colorScheme
    AltVolumeRow(
        volume = state.volume,
        onSetVolume = { actions.onSetVolume(it) },
        contentColor = scheme.onSurface,
        secondaryColor = scheme.onSurfaceVariant,
        accentColor = state.accent
    )
}

/** Giant labelled Play/Pause pill flanked by round prev/next. */
@Composable
private fun MetrolistTransport(
    state: AltPlayerState,
    actions: AltPlayerActions
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(72.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.85f))
                .clickable { actions.onPrevious() }
                .testTag("metrolist-prev")
                .semantics { contentDescription = "Previous" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.SkipPrevious, null,
                tint = scheme.onSurface, modifier = Modifier.size(30.dp)
            )
        }
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(scheme.onSurface)
                .clickable { actions.onPlayPause() }
                .testTag("metrolist-play-pill")
                .semantics {
                    contentDescription =
                        metrolistPlayPillLabel(state.isPlaying, state.ended)
                },
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (state.isPlaying && !state.ended) {
                        Icons.Filled.Pause
                    } else {
                        Icons.Filled.PlayArrow
                    },
                    null,
                    tint = scheme.surface,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = metrolistPlayPillLabel(
                        state.isPlaying, state.ended
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.surface,
                    maxLines = 1
                )
            }
        }
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.85f))
                .clickable(enabled = state.hasNext) { actions.onNext() }
                .testTag("metrolist-next")
                .semantics { contentDescription = "Next" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.SkipNext, null,
                tint = scheme.onSurface.copy(
                    alpha = if (state.hasNext) 1f else 0.4f
                ),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

/** Connected pill action row: queue/sleep/shuffle/lyrics/repeat/more. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MetrolistActionRow(
    state: AltPlayerState,
    actions: AltPlayerActions,
    view: AltView,
    queueOpen: Boolean,
    sleepRemaining: String?,
    onQueue: () -> Unit,
    onTimer: () -> Unit,
    onLyrics: () -> Unit,
    onMore: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
    val labels = metrolistActionRowLabels()
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp)
            .testTag("metrolist-action-row"),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val active = when (index) {
                0 -> queueOpen
                1 -> state.sleepDeadlineMs > 0L
                2 -> state.shuffle
                3 -> view == AltView.Lyrics
                4 -> loopMode != AltLoopMode.OFF
                else -> false
            }
            val shape = RoundedCornerShape(
                topStart = if (index == 0) 26.dp else 8.dp,
                bottomStart = if (index == 0) 26.dp else 8.dp,
                topEnd = if (index == labels.lastIndex) 26.dp else 8.dp,
                bottomEnd = if (index == labels.lastIndex) 26.dp else 8.dp
            )
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .clip(shape)
                    .background(
                        if (active) {
                            scheme.primaryContainer.copy(alpha = 0.9f)
                        } else {
                            scheme.surfaceContainerHigh.copy(alpha = 0.75f)
                        }
                    )
                    .then(
                        if (index == 4) {
                            Modifier.semantics(mergeDescendants = true) {
                                contentDescription =
                                    altLoopContentDescription(loopMode)
                                stateDescription = altLoopLabel(loopMode)
                            }
                        } else {
                            Modifier.semantics {
                                contentDescription = label
                            }
                        }
                    )
                    .combinedClickable(
                        onClick = {
                            when (index) {
                                0 -> onQueue()
                                1 -> onTimer()
                                2 -> actions.onToggleShuffle()
                                3 -> onLyrics()
                                4 -> cycleAltLoop(
                                    state, actions, reverse = false
                                )
                                else -> onMore()
                            }
                        },
                        onLongClick = if (index == 4) {
                            { cycleAltLoop(state, actions, reverse = true) }
                        } else {
                            null
                        }
                    )
                    .testTag("metrolist-action-$index"),
                contentAlignment = Alignment.Center
            ) {
                val tint = if (active) scheme.primary else scheme.onSurface
                when (index) {
                    0 -> Icon(
                        Icons.Filled.QueueMusic, null,
                        tint = tint, modifier = Modifier.size(22.dp)
                    )
                    1 -> if (sleepRemaining != null) {
                        Text(
                            text = sleepRemaining,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint, maxLines = 1
                        )
                    } else {
                        Icon(
                            Icons.Filled.Timer, null,
                            tint = tint, modifier = Modifier.size(22.dp)
                        )
                    }
                    2 -> Icon(
                        Icons.Filled.Shuffle, null,
                        tint = tint, modifier = Modifier.size(22.dp)
                    )
                    3 -> Icon(
                        Icons.Filled.Lyrics, null,
                        tint = tint, modifier = Modifier.size(22.dp)
                    )
                    4 -> Icon(
                        if (loopMode == AltLoopMode.ONE) {
                            Icons.Filled.RepeatOne
                        } else {
                            Icons.Filled.Repeat
                        },
                        null, tint = tint, modifier = Modifier.size(22.dp)
                    )
                    else -> Icon(
                        Icons.Filled.MoreVert, null,
                        tint = tint, modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Queue sheet (light-theme frames): source title, track count,
 * filter chips, tinted current row with equalizer, bottom mini
 * transport. Rows are his queue files; per-track durations and
 * catalogue filters do not exist for them and are not invented.
 */
@Composable
private fun MetrolistQueueSheet(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var filter by remember { mutableStateOf(MetrolistQueueFilter.ALL) }
    var locked by remember { mutableStateOf(false) }
    val visible = metrolistQueueVisibleIndices(
        state.queueItems.size, state.currentQueueIndex, filter
    )
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = visible
            .indexOf(state.currentQueueIndex).coerceAtLeast(0)
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(scheme.surface)
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp, bottom = 12.dp)
            .testTag("metrolist-queue-sheet")
    ) {
        Box(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(scheme.onSurfaceVariant.copy(alpha = 0.4f))
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.album.ifBlank { "Queue" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = metrolistQueueCountLabel(state.queueItems.size) +
                        if (state.queueItems.isNotEmpty()) {
                            " · ${state.currentQueueIndex + 1} of " +
                                "${state.queueItems.size}"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(scheme.surfaceContainerHigh)
                    .clickable { locked = !locked }
                    .testTag("metrolist-queue-lock")
                    .semantics {
                        contentDescription = if (locked) {
                            "Queue locked. Tap to unlock"
                        } else {
                            "Lock queue"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (locked) Icons.Filled.Lock
                    else Icons.Filled.LockOpen,
                    null,
                    tint = if (locked) state.accent
                    else scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape)
                    .background(scheme.surfaceContainerHigh)
                    .clickable { onClose() }
                    .testTag("metrolist-queue-close")
                    .semantics { contentDescription = "Close queue" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.ExpandMore, null, tint = scheme.onSurface
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetrolistQueueFilter.entries.forEach { chip ->
                val selected = filter == chip
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(
                            if (selected) scheme.primaryContainer
                            else scheme.surfaceContainerHigh
                        )
                        .clickable { filter = chip }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("metrolist-queue-chip-${chip.name}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chip.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) {
                            scheme.onPrimaryContainer
                        } else {
                            scheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // Autoplay + lock parity with the other styles' queue.
            Text(
                text = "Autoplay",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            androidx.compose.material3.Switch(
                checked = state.queueAutoplay,
                onCheckedChange = { actions.onSetQueueAutoplay(it) },
                modifier = Modifier.testTag("queue-autoplay")
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (state.queueItems.isEmpty()) {
                Text(
                    text = "No queue — this file is playing on its own.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(
                    visible,
                    key = { index ->
                        "metrolist-queue-$index-" +
                            state.queueItems[index].hashCode()
                    }
                ) { index ->
                    val current = queueRowIsCurrent(
                        index, state.currentQueueIndex
                    )
                    val (rowTitle, rowArtist) = if (current) {
                        state.title to state.artist
                    } else {
                        queueRowTitleArtist(state.queueItems[index])
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (current) {
                                    state.accent.copy(alpha = 0.22f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable(
                                enabled = queueRowTapStartsSong(locked)
                            ) {
                                actions.onSelectQueueItem(index)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag(
                                if (current) "queue-row-current"
                                else "queue-row-$index"
                            )
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    scheme.onSurface.copy(alpha = 0.08f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (current && state.artwork != null) {
                                Image(
                                    bitmap = state.artwork,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    Icons.Filled.MusicNote, null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            if (current) {
                                Box(
                                    modifier = Modifier.fillMaxSize()
                                        .background(
                                            Color.Black.copy(alpha = 0.35f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    QueueEqualizer(
                                        playing = state.isPlaying,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rowTitle,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (current) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rowArtist.isNotBlank()) {
                                Text(
                                    text = rowArtist,
                                    style = MaterialTheme
                                        .typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (current) {
                            Icon(
                                Icons.Filled.GraphicEq,
                                contentDescription = "Now playing",
                                tint = state.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            DesktopVerticalScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight()
            )
        }
        // Bottom mini transport inside the sheet (seen in frames).
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp)
                .clip(RoundedCornerShape(50))
                .background(scheme.surfaceContainerHigh)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 12.dp)
            )
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .clickable { actions.onPrevious() }
                    .semantics { contentDescription = "Previous" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.SkipPrevious, null,
                    tint = scheme.onSurface
                )
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .background(scheme.onSurface)
                    .clickable { actions.onPlayPause() }
                    .semantics {
                        contentDescription = metrolistPlayPillLabel(
                            state.isPlaying, state.ended
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (state.isPlaying && !state.ended) {
                        Icons.Filled.Pause
                    } else {
                        Icons.Filled.PlayArrow
                    },
                    null, tint = scheme.surface
                )
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .clickable(enabled = state.hasNext) {
                        actions.onNext()
                    }
                    .semantics { contentDescription = "Next" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.SkipNext, null,
                    tint = scheme.onSurface.copy(
                        alpha = if (state.hasNext) 1f else 0.4f
                    )
                )
            }
        }
    }
}

/**
 * Giant centred lyrics with glyph-mask word sweep. Layout is
 * measured once per line/width/text-scale (cached), only visible
 * lines draw, and the sweep is a clip over the cached glyphs —
 * no text re-shaping per frame. The display clock extrapolates
 * between the shell's 100ms polls, never runs backwards, and adds
 * presentation-lead compensation; the frame loop runs only while
 * playing on this view (frame budget: 0fps paused).
 */
@Composable
private fun MetrolistLyrics(
    state: AltPlayerState,
    actions: AltPlayerActions,
    pickerOpenSignal: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var showSourcePicker by remember { mutableStateOf(false) }
    LaunchedEffect(pickerOpenSignal) {
        if (pickerOpenSignal > 0) showSourcePicker = true
    }
    Column(modifier = modifier) {
        if (showSourcePicker) {
            LyricsSourcePicker(
                picker = actions.lyricsPickerState,
                actions = actions.lyricsPickerActions,
                contentColor = scheme.onSurface,
                secondaryColor = scheme.onSurfaceVariant,
                onClose = { showSourcePicker = false },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                timingOffsetMs = actions.lyricsPickerState.perSongOffsetMs,
                onTimingOffsetChange = {
                    actions.lyricsPickerActions.onSetPerSongOffsetMs(it)
                }
            )
            return@Column
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (val lyricsState = state.lyricsState) {
                null -> MetrolistLyricsMessage(
                    stringResource(Res.string.player_lyrics_unavailable)
                )
                LyricsState.Idle, LyricsState.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    LyricsLoadingMessage(
                        stageLabel = actions.lyricsPickerState
                            .loadingStageLabel,
                        contentColor = scheme.onSurface
                    )
                }
                LyricsState.None -> MetrolistLyricsMessage(
                    stringResource(Res.string.player_lyrics_none)
                )
                LyricsState.Unavailable -> MetrolistLyricsMessage(
                    stringResource(Res.string.player_lyrics_unavailable)
                )
                is LyricsState.NotFoundOnSource ->
                    MetrolistLyricsMessage(
                        stringResource(
                            if (lyricsState.failed) {
                                Res.string
                                    .player_lyrics_source_unreachable
                            } else {
                                Res.string
                                    .player_lyrics_not_found_on_source
                            },
                            lyricsState.sourceLabel
                        )
                    )
                is LyricsState.Found -> MetrolistLyricsLines(
                    state = state,
                    actions = actions,
                    content = lyricsState.content,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricsSourceEntryRow(
                picker = actions.lyricsPickerState,
                contentColor = scheme.onSurface,
                secondaryColor = scheme.onSurfaceVariant,
                onOpen = { showSourcePicker = true },
                modifier = Modifier.weight(1f)
            )
            LyricsTextSizeControl(
                scale = state.lyricsTextScale,
                contentColor = scheme.onSurface,
                secondaryColor = scheme.onSurfaceVariant,
                onScaleChange = { actions.onSetLyricsTextScale(it) }
            )
        }
    }
}

@Composable
private fun MetrolistLyricsMessage(text: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MetrolistLyricsLines(
    state: AltPlayerState,
    actions: AltPlayerActions,
    content: com.drdisagree.teledrive.core.media.LyricsContent,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    // Never-backwards display clock + presentation lead.
    val clock = remember { MetrolistLyricsClock() }
    var displayMs by remember {
        mutableLongStateOf(state.lyricsPositionMs)
    }
    LaunchedEffect(
        state.lyricsPositionMs, state.isPlaying, state.speed
    ) {
        clock.update(
            positionMs = state.lyricsPositionMs,
            isPlaying = state.isPlaying,
            speed = state.speed,
            nowMs = System.currentTimeMillis()
        )
        if (!state.isPlaying) {
            displayMs = state.lyricsPositionMs
        }
    }
    LaunchedEffect(state.isPlaying) {
        if (!state.isPlaying) return@LaunchedEffect
        while (true) {
            withFrameMillis { }
            displayMs = clock.displayAt(System.currentTimeMillis()) +
                metrolistPresentationLeadMs(60f, state.speed)
        }
    }
    val romanizations = remember(
        content, actions.lyricsRomanizationLanguages
    ) {
        lyricsRomanizations(
            content, actions.lyricsRomanizationLanguages
        ) { text, script -> LyricsRomanizer.romanize(text, script) }
    }
    val activeIndex = if (content.synced) {
        activeLyricIndex(content.lines, displayMs)
    } else {
        -1
    }
    val listState = rememberLazyListState()
    var follow by remember(content) {
        mutableStateOf(LyricsFollowState())
    }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                follow = lyricsFollowOnUserScroll(follow)
            }
        }
    }
    LaunchedEffect(activeIndex, follow) {
        if (lyricsShouldAutoScroll(follow, content.synced, activeIndex)) {
            val viewportPx = listState.layoutInfo.viewportSize.height
            listState.animateScrollToItem(
                activeIndex,
                scrollOffset = if (viewportPx > 0) {
                    lyricsScrollOffsetPx(viewportPx)
                } else {
                    0
                }
            )
        }
    }
    // vc273 point 18d: the return chip lives in layout under the
    // list, never overlaid on a lyric line.
    Column(modifier = modifier) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
                .testTag("metrolist-lyrics-lines"),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp, top = 24.dp, bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            itemsIndexed(
                content.lines,
                key = { index, line ->
                    lyricsLineKey(index, line.timeMs, line.text)
                }
            ) { index, line ->
                val seekTarget = lyricSeekTargetMs(content, index)
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (seekTarget != null) {
                                Modifier.clickable {
                                    // vc270: tap a line = seek there
                                    // and play that part.
                                    follow = lyricsFollowOnLineSeek(follow)
                                    actions.onSeekToAndPlay(
                                        lyricsSeekPositionMs(
                                            seekTarget,
                                            state.lyricsSyncOffsetMs
                                        )
                                    )
                                }
                            } else {
                                Modifier
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (index == activeIndex && content.synced) {
                        MetrolistGlyphMaskLine(
                            line = line,
                            nextLineStartMs = content.lines
                                .getOrNull(index + 1)?.timeMs,
                            positionMs = displayMs,
                            textScale = state.lyricsTextScale,
                            brightColor = scheme.onSurface,
                            dimColor = scheme.onSurface.copy(alpha = 0.45f)
                        )
                    } else {
                        Text(
                            text = line.text,
                            style = TextStyle(
                                fontSize = lyricsFontSizeSp(state.lyricsTextScale).sp,
                                lineHeight =
                                    lyricsLineHeightSp(state.lyricsTextScale).sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            ),
                            color = scheme.onSurface.copy(
                                alpha = lyricsLineAlpha(
                                    isCurrent = index == activeIndex
                                )
                            ),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val reading = romanizations.getOrNull(index)
                    if (reading != null) {
                        Text(
                            text = reading,
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            val credit = content.credit
            if (credit != null) {
                item {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        DesktopVerticalScrollbar(
            state = listState,
            modifier = Modifier.align(Alignment.CenterEnd)
                .fillMaxHeight(),
            onUserDragStart = {
                follow = lyricsFollowOnUserScroll(follow)
            }
        )
        }
        if (lyricsShouldShowReturnToCurrentLine(
                follow, content.synced, activeIndex
            )
        ) {
            Box(
                modifier = Modifier.fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
            Surface(
                onClick = {
                    follow = lyricsFollowOnReturnToCurrentLine(follow)
                },
                shape = RoundedCornerShape(50),
                color = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface
            ) {
                Text(
                    text = "Back to current line",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 8.dp
                    )
                )
            }
            }
        }
    }
}

/**
 * One active lyric line as a glyph mask: the text is measured
 * once (cached per text/width/scale), drawn dim, then redrawn
 * bright through a clip that advances across the glyphs in
 * reading order — partial-word fill with no per-frame shaping.
 */
@Composable
private fun MetrolistGlyphMaskLine(
    line: LyricLine,
    nextLineStartMs: Long?,
    positionMs: Long,
    textScale: Float,
    brightColor: Color,
    dimColor: Color
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val widthPx = with(density) { maxWidth.roundToPx() }
        val style = TextStyle(
            fontSize = lyricsFontSizeSp(textScale).sp,
            lineHeight = lyricsLineHeightSp(textScale).sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        val layout = remember(line.text, widthPx, textScale) {
            measurer.measure(
                text = line.text,
                style = style,
                constraints = Constraints(maxWidth = widthPx)
            )
        }
        val fraction = metrolistLineSweepFraction(
            line, nextLineStartMs, positionMs
        )
        val heightDp = with(density) { layout.size.height.toDp() }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(heightDp)
                .semantics { contentDescription = line.text }
        ) {
            drawText(layout, color = dimColor)
            if (fraction > 0f) {
                var totalWidth = 0f
                for (i in 0 until layout.lineCount) {
                    totalWidth += layout.getLineRight(i) -
                        layout.getLineLeft(i)
                }
                var litRemaining = fraction * totalWidth
                for (i in 0 until layout.lineCount) {
                    if (litRemaining <= 0f) break
                    val left = layout.getLineLeft(i)
                    val lineWidth = layout.getLineRight(i) - left
                    val lit = minOf(litRemaining, lineWidth)
                    clipRect(
                        left = left,
                        top = layout.getLineTop(i),
                        right = left + lit,
                        bottom = layout.getLineBottom(i)
                    ) {
                        drawText(layout, color = brightColor)
                    }
                    litRemaining -= lineWidth
                }
            }
        }
    }
}


/**
 * Pranto Drive parity row in Metrolist's pill language: labelled
 * skip back/forward (his chosen interval) and the current speed
 * opening the speed chooser — visible, never buried, in both
 * orientations and under the lyrics.
 */
@Composable
private fun MetrolistSkipSpeedRow(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onSpeed: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(44.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.75f))
                .clickable {
                    actions.onSeekBy(
                        -state.seekStepSeconds.toLong() * 1_000L
                    )
                }
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("metrolist-skip-back")
                .semantics {
                    contentDescription =
                        "Back ${state.seekStepSeconds} seconds"
                },
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.FastRewind, null,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "${state.seekStepSeconds}s",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface, maxLines = 1
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.75f))
                .clickable { onSpeed() }
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("metrolist-speed")
                .semantics {
                    contentDescription =
                        "Playback speed ${altSpeedLabel(state.speed)}"
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = altSpeedLabel(state.speed),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface, maxLines = 1
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.75f))
                .clickable {
                    actions.onSeekBy(
                        state.seekStepSeconds.toLong() * 1_000L
                    )
                }
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("metrolist-skip-forward")
                .semantics {
                    contentDescription =
                        "Forward ${state.seekStepSeconds} seconds"
                },
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${state.seekStepSeconds}s",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface, maxLines = 1
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Filled.FastForward, null,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
