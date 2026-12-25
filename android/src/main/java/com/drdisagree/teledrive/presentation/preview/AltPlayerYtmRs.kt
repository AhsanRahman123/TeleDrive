package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState as animateFloatState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.activeLyricIndex
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_lyrics_loading
import com.drdisagree.teledrive.resources.player_lyrics_none
import com.drdisagree.teledrive.resources.player_lyrics_not_found_on_source
import com.drdisagree.teledrive.resources.player_lyrics_source_unreachable
import com.drdisagree.teledrive.resources.player_lyrics_unavailable
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/**
 * vc265 YTM-RS view — the ytm-rs Android player experience inside
 * Pranto Drive, for his own drive files (no YouTube catalogue,
 * sign-in, streaming or radio surfaces). GPL-3.0 like ytm-rs;
 * Pranto accepted the licence 2026-12-25 (see YtmRsPlayerLogic).
 *
 * Shape (mobile.rs phone player + nowplaying.rs panel): warped-cover
 * backdrop from a 64x64 blurred texture, cover / Up next / Lyrics
 * swapping in the cover's place with the panel cross-fade and 18dp
 * rise, then the fixed cluster — title + heart, artist, thin seek
 * with times under its ends, shuffle / previous / big white circle
 * play / next / repeat evenly across, tab row. Lyrics are big
 * centred karaoke with the gradient word sweep, driven by the
 * never-backwards lyric clock on a frame loop that exists only
 * while playing (paused/hidden draws nothing).
 *
 * Pranto Drive's own player features all live inside this style
 * (2026-12-25 order, feature x style matrix): the overflow menu is
 * the ytm-rs frosted dropdown carrying lyrics source / show-lyrics /
 * timing / search-lyrics, sleep timer + end-of-song, play next,
 * speed, equalizer, volume, background playback, audio track,
 * double-tap seek interval, shuffle/repeat, share / rename / delete
 * / song info / favourite; Up next is the shared queue (autoplay,
 * lock, current row), Related lists his other queue files, lyrics
 * keep the source picker + Aa row, cover tap pauses with the fading
 * glyph, double-tap sides seek, swipe-down on the header collapses
 * to the mini bar, and the shell keeps buffering / error / background
 * advance / mini + floating switches. Nothing here touches the
 * stock player or the other styles.
 */
@Composable
internal fun AltPlayerYtmRs(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableStateOf(YtmRsTab.Art) }
    var lyricsPickerSignal by remember { mutableStateOf(0) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val scheme = MaterialTheme.colorScheme
    // ytm-rs Now Playing stays dark over the artwork even when the
    // app theme flips light (video 5:03, instant cut): white ink on
    // the warped-cover wash in both app themes.
    val contentColor = Color.White
    val secondaryColor = contentColor.copy(alpha = 0.62f)
    val accent by animateColorAsState(
        targetValue = state.accent,
        animationSpec = tween(YTM_RS_COLOUR_FADE_MS),
        label = "ytmRsAccent"
    )

    // ---- Frame clock: extrapolated, latency-corrected, never back ----
    val clock = remember(state.title, state.currentQueueIndex) {
        YtmRsLyricClock()
    }
    val generation = remember(state.title, state.currentQueueIndex) {
        YtmRsGeneration()
    }
    var publishedMs by remember(state.title, state.currentQueueIndex) {
        mutableLongStateOf(state.positionMs)
    }
    var publishedAtMs by remember(state.title, state.currentQueueIndex) {
        mutableLongStateOf(SystemClock.uptimeMillis())
    }
    var pendingSeekMs by remember(state.title, state.currentQueueIndex) {
        mutableStateOf<Long?>(null)
    }
    var pendingSeekAtMs by remember(state.title, state.currentQueueIndex) {
        mutableLongStateOf(0L)
    }
    LaunchedEffect(state.positionMs) {
        val pending = pendingSeekMs
        val now = SystemClock.uptimeMillis()
        if (pending != null &&
            abs(state.positionMs - pending) > YTM_RS_CLOCK_SNAP_MS &&
            now - pendingSeekAtMs < 2_500L
        ) {
            // Stale publish from before the seek: dropped by the
            // generation rule, the thumb/lyrics stay on the target.
            return@LaunchedEffect
        }
        pendingSeekMs = null
        publishedMs = state.positionMs
        publishedAtMs = now
    }
    var displayMs by remember(state.title, state.currentQueueIndex) {
        mutableLongStateOf(state.positionMs)
    }
    LaunchedEffect(state.isPlaying, state.speed, tab) {
        if (!state.isPlaying) {
            // 0 fps paused: one settle, then no frame loop at all.
            displayMs = clock.tick(
                posMs = state.positionMs,
                playing = false,
                nowMs = SystemClock.uptimeMillis(),
                speed = state.speed
            )
            return@LaunchedEffect
        }
        while (true) {
            withFrameMillis { frameMs ->
                val extrapolated = ytmRsExtrapolatedMs(
                    publishedMs = publishedMs,
                    elapsedMs = frameMs - publishedAtMs,
                    speed = state.speed
                ) - ytmRsLyricLatencyMs(bufferMs = 0L, limiterLookaheadMs = 0L)
                displayMs = clock.tick(
                    posMs = extrapolated.coerceAtLeast(0L),
                    playing = true,
                    nowMs = frameMs,
                    speed = state.speed
                )
            }
        }
    }
    val lyricsClockMs = (displayMs + state.lyricsSyncOffsetMs)
        .coerceAtLeast(0L)

    fun seekTo(targetMs: Long) {
        generation.next()
        pendingSeekMs = targetMs
        pendingSeekAtMs = SystemClock.uptimeMillis()
        publishedMs = targetMs
        publishedAtMs = pendingSeekAtMs
        clock.reset()
        displayMs = targetMs
        actions.onSeekTo(targetMs)
    }

    // vc270: tapping a lyric line seeks AND plays that part, and
    // the display clock lands on the tapped line in the same frame
    // (seekTo above), exactly as a seek in Pranto's recording.
    fun seekToAndPlay(targetMs: Long) {
        generation.next()
        pendingSeekMs = targetMs
        pendingSeekAtMs = SystemClock.uptimeMillis()
        publishedMs = targetMs
        publishedAtMs = pendingSeekAtMs
        clock.reset()
        displayMs = targetMs
        actions.onSeekToAndPlay(targetMs)
    }

    // Equalizer (Pranto Drive feature, Arc seam): re-attach an
    // enabled EQ when the audio session changes under this style.
    LaunchedEffect(state.audioSessionId) {
        if (ArcEqualizer.enabled && state.audioSessionId != 0) {
            ArcEqualizer.attach(state.audioSessionId)
        }
    }
    val backdrop = remember(state.artwork) {
        state.artwork?.let { ytmRsBackdrop(it) }
    }

    Box(modifier = modifier.fillMaxSize().testTag("ytmrs-player")) {
        // Warped-cover backdrop: the 64x64 blurred texture upscaled,
        // cross-fading between songs; plain wash without artwork.
        Crossfade(
            targetState = backdrop,
            animationSpec = tween(
                YTM_RS_COLOUR_FADE_MS,
                easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
            ),
            label = "ytmRsBackdrop"
        ) { art ->
            if (art != null) {
                Image(
                    bitmap = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(accent.copy(alpha = 0.45f), scheme.background)
                        )
                    )
                )
            }
        }
        // Scrim: saturated wash up top, deepening to near-black
        // under the cluster (video frames), white ink throughout.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.18f),
                        Color.Black.copy(alpha = 0.45f),
                        Color.Black.copy(alpha = 0.78f)
                    )
                )
            )
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
        ) {
            val landscape = maxWidth > maxHeight && maxWidth > 600.dp
            if (landscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        YtmRsHeader(
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            accent = accent,
                            onOpenLyricsSource = {
                                tab = YtmRsTab.Lyrics
                                lyricsPickerSignal++
                            }
                        )
                        YtmRsPanel(
                            tab = tab,
                            state = state,
                            actions = actions,
                            contentColor = contentColor,
                            secondaryColor = secondaryColor,
                            accent = accent,
                            lyricsClockMs = lyricsClockMs,
                            lyricsPickerSignal = lyricsPickerSignal,
                            onSeekTo = ::seekToAndPlay,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.width(24.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(top = 48.dp)
                    ) {
                        YtmRsCluster(
                            state = state,
                            actions = actions,
                            tab = tab,
                            onTab = { tapped ->
                                tab = ytmRsTabAfterTap(tab, tapped)
                            },
                            contentColor = contentColor,
                            secondaryColor = secondaryColor,
                            accent = accent,
                            displayMs = displayMs,
                            scrubMs = scrubMs,
                            onScrub = { scrubMs = it },
                            onSeekTo = ::seekTo
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp)
                        .padding(top = 8.dp, bottom = 12.dp)
                ) {
                    YtmRsHeader(
                        state = state,
                        actions = actions,
                        contentColor = contentColor,
                        accent = accent,
                        onOpenLyricsSource = {
                            tab = YtmRsTab.Lyrics
                            lyricsPickerSignal++
                        }
                    )
                    YtmRsPanel(
                        tab = tab,
                        state = state,
                        actions = actions,
                        contentColor = contentColor,
                        secondaryColor = secondaryColor,
                        accent = accent,
                        lyricsClockMs = lyricsClockMs,
                        lyricsPickerSignal = lyricsPickerSignal,
                        onSeekTo = ::seekToAndPlay,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    YtmRsCluster(
                        state = state,
                        actions = actions,
                        tab = tab,
                        onTab = { tapped -> tab = ytmRsTabAfterTap(tab, tapped) },
                        contentColor = contentColor,
                        secondaryColor = secondaryColor,
                        accent = accent,
                        displayMs = displayMs,
                        scrubMs = scrubMs,
                        onScrub = { scrubMs = it },
                        onSeekTo = ::seekTo
                    )
                }
            }
        }

    }
}

/**
 * Header: collapse chevron left, frosted ... circle right (video).
 * Dragging down from the header follows the finger and collapses
 * to the mini bar past the threshold, springing back otherwise
 * (200-300 ms, no bounce). The ... opens the ytm-rs overflow menu.
 */
@Composable
private fun YtmRsHeader(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    accent: Color,
    onOpenLyricsSource: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragY = remember { Animatable(0f) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer { translationY = dragY.value }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        val dragDp = with(density) { dragY.value.toDp().value }
                        if (ytmRsCollapseOnRelease(dragDp)) {
                            actions.onBack()
                        }
                        scope.launch {
                            dragY.animateTo(
                                0f,
                                tween(250, easing = { ytmRsEaseOut(it) })
                            )
                        }
                    },
                    onDragCancel = {
                        scope.launch { dragY.animateTo(0f, tween(250)) }
                    }
                ) { change, dragAmount ->
                    if (dragAmount > 0f || dragY.value > 0f) {
                        change.consume()
                        scope.launch {
                            dragY.snapTo(
                                (dragY.value + dragAmount).coerceAtLeast(0f)
                            )
                        }
                    }
                }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = actions.onBack) {
            Icon(Icons.Filled.ExpandMore, "Back", tint = contentColor)
        }
        // vc270: header file count in the header's empty centre.
        fileCountLabel(
            state.currentQueueIndex, state.queueItems.size, state.folderName
        )?.let { countLabel ->
            Text(
                text = countLabel,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    .testTag("file-count-label")
            )
        } ?: Spacer(Modifier.weight(1f))
        Box {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.14f))
                    .clickable { menuOpen = true }
                    .semantics { contentDescription = "More" }
                    .testTag("ytmrs-more"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.MoreHoriz, null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            YtmRsMoreMenu(
                expanded = menuOpen,
                state = state,
                actions = actions,
                accent = accent,
                onDismiss = { menuOpen = false },
                onOpenLyricsSource = {
                    menuOpen = false
                    onOpenLyricsSource()
                }
            )
        }
    }
}

/**
 * The ytm-rs overflow menu (video 0:32 / 2:46): frosted dark sheet
 * from the top-right, icon row on top, lyrics block, then player
 * rows. Every Pranto Drive player feature is reachable here in the
 * style's design language — nothing is dropped by choosing YTM-RS,
 * and every row works (rows whose host route does not exist are
 * absent, never dead).
 */
@Composable
private fun YtmRsMoreMenu(
    expanded: Boolean,
    state: AltPlayerState,
    actions: AltPlayerActions,
    accent: Color,
    onDismiss: () -> Unit,
    onOpenLyricsSource: () -> Unit
) {
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showSeekSteps by remember { mutableStateOf(false) }
    val ink = Color.White
    val dim = Color.White.copy(alpha = 0.62f)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(300.dp)
            .background(Color(0xE61C1C1E))
            .border(1.dp, Color.White.copy(alpha = 0.14f))
            .testTag("ytmrs-more-menu")
    ) {
        // Icon row: favourite / share / song info (host routes only).
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            if (actions.onToggleFavourite != null) {
                IconButton(onClick = { actions.onToggleFavourite?.invoke() }) {
                    Icon(
                        if (state.isFavourite == true) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Filled.FavoriteBorder
                        },
                        "Favourite",
                        tint = if (state.isFavourite == true) accent else ink
                    )
                }
            }
            if (actions.onShare != null) {
                IconButton(onClick = { onDismiss(); actions.onShare?.invoke() }) {
                    Icon(Icons.Filled.Share, "Share", tint = ink)
                }
            }
            if (actions.onShowInfo != null) {
                IconButton(onClick = { onDismiss(); actions.onShowInfo?.invoke() }) {
                    Icon(Icons.Filled.Info, "Song info", tint = ink)
                }
            }
            if (actions.onRename != null) {
                IconButton(onClick = { onDismiss(); actions.onRename?.invoke() }) {
                    Icon(Icons.Filled.Edit, "Rename", tint = ink)
                }
            }
            if (actions.onDelete != null) {
                IconButton(onClick = { onDismiss(); actions.onDelete?.invoke() }) {
                    Icon(Icons.Filled.Delete, "Delete", tint = ink)
                }
            }
        }
        // Lyrics block (video 2:46).
        YtmRsMenuRow(
            "Lyrics source",
            actions.lyricsPickerState.originLabel, ink, dim
        ) { onOpenLyricsSource() }
        YtmRsMenuToggle("Show lyrics", state.lyricsVisibleEnabled, ink, accent) {
            actions.onSetLyricsVisible(!state.lyricsVisibleEnabled)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Text("Timing", color = ink, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                actions.onSetLyricsSyncOffsetMs(
                    clampLyricsSyncOffsetMs(
                        state.lyricsGlobalOffsetMs - LYRICS_SYNC_OFFSET_STEP_MS
                    )
                )
            }) { Text("‹", color = ink) }
            Text(
                lyricsSyncOffsetLabel(state.lyricsGlobalOffsetMs),
                color = dim
            )
            TextButton(onClick = {
                actions.onSetLyricsSyncOffsetMs(
                    clampLyricsSyncOffsetMs(
                        state.lyricsGlobalOffsetMs + LYRICS_SYNC_OFFSET_STEP_MS
                    )
                )
            }) { Text("›", color = ink) }
        }
        YtmRsMenuRow("Search lyrics…", null, ink, dim) {
            onOpenLyricsSource()
        }
        // Player rows.
        YtmRsMenuRow(
            "Sleep timer",
            rememberSleepRemainingText(state.sleepDeadlineMs)
                ?: if (state.endOfSongTimer) "End of song" else "Off",
            ink, dim
        ) { showSleep = true }
        YtmRsMenuToggle(
            "Stop at end of song", state.endOfSongTimer, ink, accent
        ) { actions.onSetEndOfSongTimer(!state.endOfSongTimer) }
        if (state.hasNext) {
            YtmRsMenuRow("Play next", null, ink, dim) {
                onDismiss(); actions.onNext()
            }
        }
        YtmRsMenuRow("Playback speed", altSpeedLabel(state.speed), ink, dim) {
            showSpeed = true
        }
        YtmRsMenuRow(
            "Equalizer",
            if (ArcEqualizer.enabled) "On" else "Off", ink, dim
        ) { showEqualizer = true }
        AltVolumeRow(
            volume = state.volume,
            onSetVolume = { actions.onSetVolume(it) },
            contentColor = ink,
            secondaryColor = dim,
            accentColor = accent,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        YtmRsMenuToggle(
            "Background playback", state.backgroundPlayback, ink, accent
        ) { actions.onToggleBackgroundPlayback() }
        if (state.audioTracks.isNotEmpty()) {
            YtmRsMenuRow(
                "Audio track",
                state.audioTracks.firstOrNull { it.selected }?.label
                    ?: "Default",
                ink, dim
            ) { showTracks = !showTracks }
            if (showTracks) {
                state.audioTracks.forEach { track ->
                    YtmRsMenuRow(
                        if (track.selected) "▶  ${track.label}" else track.label,
                        null, ink, dim
                    ) {
                        actions.onSelectAudioTrack(track)
                        showTracks = false
                    }
                }
            }
        }
        YtmRsMenuRow(
            "Double-tap seek interval",
            "${state.seekStepSeconds} seconds", ink, dim
        ) { showSeekSteps = !showSeekSteps }
        if (showSeekSteps) {
            DOUBLE_TAP_SEEK_PRESETS.forEach { option ->
                YtmRsMenuRow(
                    if (option == state.seekStepSeconds) {
                        "▶  $option seconds"
                    } else {
                        "$option seconds"
                    },
                    null, ink, dim
                ) {
                    actions.onSetSeekStepSeconds(option)
                    showSeekSteps = false
                }
            }
        }
        YtmRsMenuToggle("Shuffle", state.shuffle, ink, accent) {
            actions.onToggleShuffle()
        }
        YtmRsMenuToggle("Repeat all", state.repeatAll, ink, accent) {
            actions.onToggleRepeatAll()
        }
        YtmRsMenuToggle("Repeat one", state.repeatOne, ink, accent) {
            actions.onToggleRepeatOne()
        }
        if (actions.onShowInfo != null) {
            YtmRsMenuRow("Song info", null, ink, dim) {
                onDismiss(); actions.onShowInfo?.invoke()
            }
        }
    }
    if (showSpeed) {
        AltSpeedSheet(state, actions) { showSpeed = false }
    }
    if (showSleep) {
        AltSleepTimerSheet(state, actions) { showSleep = false }
    }
    if (showEqualizer) {
        ArcEqualizerSheet(
            tokens = actions.tokens,
            audioSessionId = state.audioSessionId,
            onDismiss = { showEqualizer = false },
            volume = state.volume,
            onSetVolume = { actions.onSetVolume(it) }
        )
    }
}

@Composable
private fun YtmRsMenuRow(
    label: String,
    value: String?,
    ink: Color,
    dim: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    label, color = ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!value.isNullOrBlank()) {
                    Text(
                        value, color = dim, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("  ›", color = dim)
                }
            }
        },
        onClick = onClick
    )
}

@Composable
private fun YtmRsMenuToggle(
    label: String,
    checked: Boolean,
    ink: Color,
    accent: Color,
    onToggle: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Text(label, color = ink, modifier = Modifier.weight(1f), maxLines = 1)
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

/** Cover / Up next / Lyrics swapping in one place, panel cross-fade
 * with the incoming panel rising 18dp (nowplaying.rs). */
@Composable
private fun YtmRsPanel(
    tab: YtmRsTab,
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    accent: Color,
    lyricsClockMs: Long,
    lyricsPickerSignal: Int,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedContent(
        targetState = tab,
        transitionSpec = {
            (fadeIn(
                animationSpec = tween(
                    YTM_RS_PANEL_FADE_MS,
                    easing = { ytmRsEaseOut(it) }
                )
            ) + slideInVertically(
                animationSpec = tween(
                    YTM_RS_PANEL_FADE_MS,
                    easing = { ytmRsEaseOut(it) }
                ),
                initialOffsetY = { YTM_RS_PANEL_RISE_DP.roundToInt() }
            )) togetherWith fadeOut(
                animationSpec = tween(
                    (YTM_RS_PANEL_FADE_MS * 0.55f).roundToInt()
                )
            )
        },
        label = "ytmRsPanel",
        modifier = modifier
    ) { current ->
        when (current) {
            YtmRsTab.Art -> {
              var glyphPulse by remember { mutableStateOf(0) }
              val glyphAlpha by animateFloatState(
                targetValue = if (glyphPulse == 0) 0f else 1f,
                animationSpec = tween(YTM_RS_COVER_GLYPH_IN_MS),
                label = "ytmRsCoverGlyph"
              )
              LaunchedEffect(glyphPulse) {
                if (glyphPulse > 0) {
                    delay(
                        (YTM_RS_COVER_GLYPH_IN_MS +
                            YTM_RS_COVER_GLYPH_HOLD_MS).toLong()
                    )
                    glyphPulse = 0
                }
              }
              Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.seekStepSeconds) {
                        detectTapGestures(
                            onTap = {
                                glyphPulse++
                                actions.onPlayPause()
                            },
                            onDoubleTap = { offset ->
                                val fraction = if (size.width > 0) {
                                    offset.x / size.width
                                } else {
                                    0.5f
                                }
                                val stepMs =
                                    state.seekStepSeconds.toLong() * 1_000L
                                when {
                                    fraction < 0.4f ->
                                        actions.onSeekBy(-stepMs)
                                    fraction > 0.6f ->
                                        actions.onSeekBy(stepMs)
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
              ) {
                val coverMod = Modifier
                    .fillMaxWidth(0.92f)
                    .aspectRatio(1f)
                if (state.artwork != null) {
                    Crossfade(
                        targetState = state.artwork,
                        animationSpec = tween(
                            YTM_RS_NP_PANEL_MS,
                            easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
                        ),
                        label = "ytmRsCover"
                    ) { art ->
                        if (art != null) {
                            Image(
                                bitmap = art,
                                contentDescription = state.title,
                                contentScale = ContentScale.Crop,
                                modifier = coverMod
                                    .shadow(
                                        24.dp,
                                        RoundedCornerShape(12.dp),
                                        ambientColor = accent,
                                        spotColor = accent
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = coverMod
                            .clip(RoundedCornerShape(12.dp))
                            .background(contentColor.copy(alpha = 0.10f))
                            .border(
                                1.dp,
                                contentColor.copy(alpha = 0.18f),
                                RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.MusicNote, null,
                            tint = secondaryColor,
                            modifier = Modifier.size(72.dp)
                        )
                    }
                }
                // Cover-tap glyph overlay (video 0:40): dark circle,
                // glyph fades in ~100 ms, holds, fades out.
                if (glyphAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .alpha(glyphAlpha)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) {
                                Icons.Filled.Pause
                            } else {
                                Icons.Filled.PlayArrow
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
              }
            }

            YtmRsTab.Lyrics -> YtmRsLyricsBody(
                state = state,
                actions = actions,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                accent = accent,
                lyricsClockMs = lyricsClockMs,
                pickerOpenSignal = lyricsPickerSignal,
                onSeekTo = onSeekTo,
                modifier = Modifier.fillMaxSize()
            )

            YtmRsTab.Related -> YtmRsRelatedBody(
                state = state,
                actions = actions,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                modifier = Modifier.fillMaxSize()
            )

            YtmRsTab.UpNext -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .altGlassCard(
                        contentColor.copy(alpha = 0.08f),
                        contentColor.copy(alpha = 0.18f)
                    )
                    .padding(8.dp)
            ) {
                AltQueueBody(
                    state = state,
                    actions = actions,
                    contentColor = contentColor,
                    secondaryColor = secondaryColor,
                    onPicked = { },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}


/**
 * Related (video 0:50 pattern, adapted): "You might also like" —
 * his other files in the current queue/folder, tap starts that
 * exact file. No YouTube catalogue, no radio.
 */
@Composable
private fun YtmRsRelatedBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val related = ytmRsRelatedIndices(
        state.queueItems.size, state.currentQueueIndex
    )
    Column(modifier = modifier) {
        Text(
            text = "You might also like",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
        )
        if (related.isEmpty()) {
            Text(
                text = "No other songs in this folder",
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(
                    related,
                    key = { _, index -> "related-$index" }
                ) { _, index ->
                    val (rowTitle, rowArtist) =
                        queueRowTitleArtist(state.queueItems[index])
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { actions.onSelectQueueItem(index) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                            .testTag("ytmrs-related-$index")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(contentColor.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.MusicNote, null,
                                tint = secondaryColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                rowTitle, color = contentColor, maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rowArtist.isNotBlank()) {
                                Text(
                                    rowArtist, color = secondaryColor,
                                    fontSize = 13.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The fixed cluster under the panel (mobile.rs PLAYER_H shape):
 * title + heart, artist, seek + times, transport, volume, tabs. */
@Composable
private fun YtmRsCluster(
    state: AltPlayerState,
    actions: AltPlayerActions,
    tab: YtmRsTab,
    onTab: (YtmRsTab) -> Unit,
    contentColor: Color,
    secondaryColor: Color,
    accent: Color,
    displayMs: Long,
    scrubMs: Long?,
    onScrub: (Long?) -> Unit,
    onSeekTo: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = state.title,
                fontSize = YTM_RS_TITLE_SP.sp,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (actions.onToggleFavourite != null) {
                IconButton(onClick = { actions.onToggleFavourite?.invoke() }) {
                    Icon(
                        imageVector = if (state.isFavourite == true) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Filled.FavoriteBorder
                        },
                        contentDescription = "Favourite",
                        tint = if (state.isFavourite == true) {
                            accent
                        } else {
                            contentColor
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        if (state.artist.isNotBlank()) {
            Text(
                text = state.artist,
                fontSize = YTM_RS_ARTIST_SP.sp,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        YtmRsSeekBar(
            positionMs = scrubMs ?: displayMs,
            durationMs = state.durationMs,
            bufferedMs = state.bufferedMs,
            fillColor = contentColor,
            onSeekTo = onSeekTo,
            onScrubPosition = onScrub
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatAltTime(scrubMs ?: displayMs),
                fontSize = YTM_RS_TIME_SP.sp,
                color = secondaryColor
            )
            Spacer(Modifier.weight(1f))
            if (state.buffering) {
                Text(
                    text = "Loading…",
                    fontSize = YTM_RS_TIME_SP.sp,
                    color = accent
                )
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = if (state.durationMs > 0L) {
                    formatAltTime(state.durationMs)
                } else {
                    "--:--"
                },
                fontSize = YTM_RS_TIME_SP.sp,
                color = secondaryColor
            )
        }
        Spacer(Modifier.height(10.dp))
        // Shuffle, previous, play, next, repeat — evenly across.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            YtmRsTransportButton(
                onClick = actions.onToggleShuffle,
                contentDescription = "Shuffle",
                targetDp = YTM_RS_TOUCH_TARGET_DP
            ) { alpha ->
                Icon(
                    Icons.Filled.Shuffle, null,
                    tint = (if (state.shuffle) accent else contentColor)
                        .copy(alpha = alpha),
                    modifier = Modifier.size(21.dp)
                )
            }
            YtmRsTransportButton(
                onClick = actions.onPrevious,
                contentDescription = "Previous",
                targetDp = 56f
            ) { alpha ->
                Icon(
                    Icons.Filled.SkipPrevious, null,
                    tint = contentColor.copy(alpha = alpha),
                    modifier = Modifier.size(28.dp)
                )
            }
            // Big white circle play (dark glyph), 68dp in a 72dp target;
            // pressed it shrinks to 64dp (mobile.rs radius 34 -> 32).
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playSize by animateFloatAsState(
                targetValue = if (playPressed) 64f else YTM_RS_PLAY_CIRCLE_DP,
                animationSpec = tween(97),
                label = "ytmRsPlaySize"
            )
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = null
                    ) { actions.onPlayPause() }
                    .semantics {
                        contentDescription =
                            if (state.isPlaying) "Pause" else "Play"
                    }
                    .testTag("ytmrs-play"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(playSize.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.buffering && state.error == null) {
                        CircularProgressIndicator(
                            color = Color(0xFF0F0F0F),
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) {
                                Icons.Filled.Pause
                            } else {
                                Icons.Filled.PlayArrow
                            },
                            contentDescription = null,
                            tint = Color(0xFF0F0F0F),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
            YtmRsTransportButton(
                onClick = actions.onNext,
                contentDescription = "Next",
                targetDp = 56f,
                enabled = state.hasNext
            ) { alpha ->
                Icon(
                    Icons.Filled.SkipNext, null,
                    tint = contentColor.copy(
                        alpha = if (state.hasNext) alpha else alpha * 0.4f
                    ),
                    modifier = Modifier.size(28.dp)
                )
            }
            val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
            YtmRsTransportButton(
                onClick = { cycleAltLoop(state, actions, reverse = false) },
                contentDescription = altLoopContentDescription(loopMode),
                targetDp = YTM_RS_TOUCH_TARGET_DP
            ) { alpha ->
                Icon(
                    imageVector = if (loopMode == AltLoopMode.ONE) {
                        Icons.Filled.RepeatOne
                    } else {
                        Icons.Filled.Repeat
                    },
                    contentDescription = null,
                    tint = (if (loopMode != AltLoopMode.OFF) {
                        accent
                    } else {
                        contentColor
                    }).copy(alpha = alpha),
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        // Volume lives in the overflow menu in this style (exact
        // cluster has no volume row; feature kept, placement in the
        // style's menu — feature x style matrix).
        Spacer(Modifier.height(6.dp))
        // Tab row: Up next | Lyrics | Related, glass pill on open tab.
        Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            ytmRsTabs().forEach { candidate ->
                val on = tab == candidate
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 3.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (on) {
                                contentColor.copy(alpha = 0.14f)
                            } else {
                                Color.Transparent
                            }
                        )
                        .clickable { onTab(candidate) }
                        .semantics {
                            contentDescription = ytmRsTabLabel(candidate)
                        }
                        .testTag("ytmrs-tab-${candidate.name}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ytmRsTabLabel(candidate),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (on) contentColor else secondaryColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun YtmRsTransportButton(
    onClick: () -> Unit,
    contentDescription: String,
    targetDp: Float,
    enabled: Boolean = true,
    content: @Composable (alpha: Float) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(targetDp.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) { onClick() }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        content(if (pressed) YTM_RS_PRESS_ALPHA else 1f)
    }
}

/**
 * Thin seek line (nowplaying.rs seek_line): 3dp track swelling to
 * 5dp under the finger, white fill over white-25% track, round
 * thumb, drag scrubs live and commits once on release, tap seeks
 * now. The gesture is consumed so the file pager never pages.
 */
@Composable
private fun YtmRsSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    fillColor: Color,
    onSeekTo: (Long) -> Unit,
    onScrubPosition: (Long?) -> Unit
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var pressed by remember { mutableStateOf(false) }
    val fraction = scrubFraction
        ?: if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
    val bufferedFraction = if (durationMs > 0L) {
        (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val thickness by animateFloatAsState(
        targetValue = if (pressed) 5f else 2.5f,
        animationSpec = tween(98),
        label = "ytmRsSeekThick"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .testTag("ytmrs-seek")
            .semantics { contentDescription = "Seek" }
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pressed = true
                    scrubFraction = (down.position.x / size.width)
                        .coerceIn(0f, 1f)
                    if (durationMs > 0L) {
                        onScrubPosition(
                            (scrubFraction!! * durationMs).toLong()
                        )
                    }
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        if (change.pressed) {
                            scrubFraction = (change.position.x / size.width)
                                .coerceIn(0f, 1f)
                            if (durationMs > 0L) {
                                onScrubPosition(
                                    (scrubFraction!! * durationMs).toLong()
                                )
                            }
                        } else {
                            up = true
                        }
                    }
                    val commit = scrubFraction
                    scrubFraction = null
                    pressed = false
                    onScrubPosition(null)
                    if (commit != null && durationMs > 0L) {
                        onSeekTo((commit * durationMs).toLong())
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val midY = size.height / 2f
            val trackHeight = thickness.dp.toPx()
            drawRoundRect(
                color = fillColor.copy(alpha = 0.25f),
                topLeft = Offset(0f, midY - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )
            if (bufferedFraction > fraction) {
                drawRoundRect(
                    color = fillColor.copy(alpha = 0.38f),
                    topLeft = Offset(0f, midY - trackHeight / 2f),
                    size = Size(size.width * bufferedFraction, trackHeight),
                    cornerRadius = CornerRadius(
                        trackHeight / 2f, trackHeight / 2f
                    )
                )
            }
            val playedWidth = size.width * fraction
            if (playedWidth > 0f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(0f, midY - trackHeight / 2f),
                    size = Size(playedWidth, trackHeight),
                    cornerRadius = CornerRadius(
                        trackHeight / 2f, trackHeight / 2f
                    )
                )
            }
            drawCircle(
                color = fillColor,
                radius = if (pressed) 6.5.dp.toPx() else 4.dp.toPx(),
                center = Offset(playedWidth, midY)
            )
        }
    }
}

/**
 * Big centred karaoke (Encore/Grace lyrics panel): one weight for
 * every line so heights never jump, current line full strength with
 * the gradient word sweep, past/future dimmed as a group, tap a
 * line to seek, long-press for Copy line / Copy lyrics / This line
 * is now. The source chip + Aa row stay fixed under the lyrics.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YtmRsLyricsBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    accent: Color,
    lyricsClockMs: Long,
    pickerOpenSignal: Int,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showSourcePicker by remember { mutableStateOf(false) }
    LaunchedEffect(pickerOpenSignal) {
        if (pickerOpenSignal > 0) showSourcePicker = true
    }
    Column(modifier = modifier) {
        if (showSourcePicker) {
            LyricsSourcePicker(
                picker = actions.lyricsPickerState,
                actions = actions.lyricsPickerActions,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                onClose = { showSourcePicker = false },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                timingOffsetMs = actions.lyricsPickerState.perSongOffsetMs,
                onTimingOffsetChange = {
                    actions.lyricsPickerActions.onSetPerSongOffsetMs(it)
                }
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (val lyricsState = state.lyricsState) {
                    null -> YtmRsLyricsMessage(
                        stringResource(Res.string.player_lyrics_unavailable),
                        secondaryColor
                    )
                    LyricsState.Idle, LyricsState.Loading -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = secondaryColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(
                                Res.string.player_lyrics_loading
                            ),
                            color = secondaryColor,
                            textAlign = TextAlign.Center
                        )
                    }
                    LyricsState.None -> YtmRsLyricsMessage(
                        stringResource(Res.string.player_lyrics_none),
                        secondaryColor
                    )
                    LyricsState.Unavailable -> YtmRsLyricsMessage(
                        stringResource(Res.string.player_lyrics_unavailable),
                        secondaryColor
                    )
                    is LyricsState.NotFoundOnSource -> YtmRsLyricsMessage(
                        stringResource(
                            if (lyricsState.failed) {
                                Res.string.player_lyrics_source_unreachable
                            } else {
                                Res.string.player_lyrics_not_found_on_source
                            },
                            lyricsState.sourceLabel
                        ),
                        secondaryColor
                    )
                    is LyricsState.Found -> YtmRsKaraokeLines(
                        lines = lyricsState.content.lines,
                        synced = lyricsState.content.synced,
                        credit = lyricsState.content.credit,
                        positionMs = lyricsClockMs,
                        rawPositionMs = state.positionMs,
                        syncOffsetMs = state.lyricsSyncOffsetMs,
                        textScale = state.lyricsTextScale,
                        contentColor = contentColor,
                        secondaryColor = secondaryColor,
                        romanizationLanguages =
                            actions.lyricsRomanizationLanguages,
                        content = lyricsState.content,
                        onSeekTo = onSeekTo,
                        onSetSyncOffsetMs = actions.onSetLyricsSyncOffsetMs,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricsSourceEntryRow(
                picker = actions.lyricsPickerState,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                onOpen = { showSourcePicker = true },
                modifier = Modifier.weight(1f)
            )
            LyricsTextSizeControl(
                scale = state.lyricsTextScale,
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                onScaleChange = { actions.onSetLyricsTextScale(it) }
            )
        }
    }
}

@Composable
private fun YtmRsLyricsMessage(text: String, color: Color) {
    Box(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = color,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YtmRsKaraokeLines(
    lines: List<LyricLine>,
    synced: Boolean,
    credit: String?,
    positionMs: Long,
    rawPositionMs: Long,
    syncOffsetMs: Long,
    textScale: Float,
    contentColor: Color,
    secondaryColor: Color,
    romanizationLanguages: Set<String>,
    content: com.drdisagree.teledrive.core.media.LyricsContent,
    onSeekTo: (Long) -> Unit,
    onSetSyncOffsetMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val activeIndex = if (synced) activeLyricIndex(lines, positionMs) else -1
    var follow by remember(content) { mutableStateOf(LyricsFollowState()) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is
                androidx.compose.foundation.interaction.DragInteraction.Start
            ) {
                follow = lyricsFollowOnUserScroll(follow)
            }
        }
    }
    LaunchedEffect(activeIndex, follow) {
        if (lyricsShouldAutoScroll(follow, synced, activeIndex)) {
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
    val romanizations = remember(content, romanizationLanguages) {
        lyricsRomanizations(content, romanizationLanguages) { text, script ->
            LyricsRomanizer.romanize(text, script)
        }
    }
    val clipboard = LocalClipboardManager.current
    val fontSize = (24f * textScale).sp
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            itemsIndexed(
                lines,
                key = { index, line ->
                    lyricsLineKey(index, line.timeMs, line.text)
                }
            ) { index, line ->
                val active = index == activeIndex
                val distance = if (activeIndex >= 0) {
                    kotlin.math.abs(index - activeIndex)
                } else {
                    0
                }
                val lineScale by animateFloatState(
                    targetValue = if (active || !synced) 1f else 0.95f,
                    animationSpec = tween(166),
                    label = "ytmRsLineScale"
                )
                var menuOpen by remember(line) { mutableStateOf(false) }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = lineScale
                            scaleY = lineScale
                        }
                        .combinedClickable(
                            onClick = {
                                val target = line.timeMs
                                if (synced && target != null) {
                                    follow = lyricsFollowOnLineSeek(follow)
                                    onSeekTo(
                                        lyricsSeekPositionMs(
                                            target, syncOffsetMs
                                        )
                                    )
                                }
                            },
                            onLongClick = { menuOpen = true }
                        )
                        .padding(vertical = 4.dp)
                ) {
                    val words = line.words
                    if (active && synced) {
                        // vc270: the active line always carries the
                        // animated sweep — word timings when the
                        // source has them, the line interval when
                        // it only has line timings. Before, a
                        // line-synced song showed a static white
                        // line: no animated sync at all.
                        Text(
                            text = ytmRsSweepText(
                                line = line,
                                nextLineStartMs = lines
                                    .getOrNull(index + 1)?.timeMs,
                                positionMs = positionMs,
                                litColor = contentColor,
                                dimColor = contentColor.copy(alpha = 0.38f)
                            ),
                            fontSize = fontSize,
                            lineHeight = fontSize * 1.333f,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = contentColor
                        )
                    } else {
                        Text(
                            text = line.text,
                            fontSize = fontSize,
                            lineHeight = fontSize * 1.333f,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = contentColor.copy(
                                alpha = ytmRsLyricLineAlpha(distance, synced)
                            )
                        )
                    }
                    val reading = romanizations.getOrNull(index)
                    if (reading != null) {
                        // Romanization sub-line in a bordered pill,
                        // left-aligned (video 0:06).
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    1.dp,
                                    contentColor.copy(alpha = 0.22f),
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = reading,
                                fontSize = (14f * textScale).sp,
                                color = contentColor.copy(
                                    alpha = if (active) 0.85f else 0.5f
                                ),
                                textAlign = TextAlign.Start
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy line") },
                            onClick = {
                                clipboard.setText(AnnotatedString(line.text))
                                menuOpen = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy lyrics") },
                            onClick = {
                                clipboard.setText(
                                    AnnotatedString(
                                        lines.joinToString("\n") { it.text }
                                    )
                                )
                                menuOpen = false
                            }
                        )
                        if (synced && line.timeMs != null) {
                            DropdownMenuItem(
                                text = { Text("This line is now") },
                                onClick = {
                                    // Offset so this line is current at
                                    // the raw playback position.
                                    onSetSyncOffsetMs(
                                        line.timeMs!! - rawPositionMs
                                    )
                                    menuOpen = false
                                }
                            )
                        }
                    }
                }
            }
            if (credit != null) {
                item {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.labelMedium,
                        color = secondaryColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    )
                }
            }
        }
        if (lyricsShouldShowReturnToCurrentLine(follow, synced, activeIndex)) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(contentColor.copy(alpha = 0.14f))
                    .border(
                        1.dp,
                        contentColor.copy(alpha = 0.22f),
                        RoundedCornerShape(50)
                    )
                    .clickable {
                        follow = lyricsFollowOnReturnToCurrentLine(follow)
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Resume autoscroll",
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor
                )
            }
        }
    }
}

/**
 * Active-line text with the gradient word sweep: sung words full
 * strength, the word being sung fills through a soft gradient band
 * (karaoke.rs ramp), upcoming words dim. Only the active line's
 * spans rebuild per frame; every other line is static text.
 */
private fun ytmRsSweepText(
    line: LyricLine,
    nextLineStartMs: Long?,
    positionMs: Long,
    litColor: Color,
    dimColor: Color
): AnnotatedString {
    val words = line.words
    if (words.isNullOrEmpty()) {
        // Line-synced: gradient fill travels the line across its
        // own interval (ytmRsLineSweepFraction), soft band at the
        // edge, same ramp shape as the word sweep.
        val fraction = ytmRsLineSweepFraction(
            line, nextLineStartMs, positionMs
        )
        val text = line.text
        if (text.isEmpty()) return AnnotatedString(text)
        return buildAnnotatedString {
            text.forEachIndexed { charIndex, ch ->
                val charFraction = if (text.length <= 1) {
                    0.5f
                } else {
                    charIndex.toFloat() / (text.length - 1)
                }
                val lit = ((fraction + 0.175f - charFraction) / 0.35f)
                    .coerceIn(0f, 1f)
                val alpha = dimColor.alpha +
                    (litColor.alpha - dimColor.alpha) * lit
                withStyle(
                    SpanStyle(color = litColor.copy(alpha = alpha))
                ) {
                    append(ch)
                }
            }
        }
    }
    return buildAnnotatedString {
        words.forEachIndexed { wordIndex, word ->
            val wordEnd = word.endMs
                ?: words.getOrNull(wordIndex + 1)?.startMs
                ?: (word.startMs + 1L)
            val p = ytmRsWordSweepP(word.startMs, wordEnd, positionMs)
            when {
                p >= 1f -> withStyle(SpanStyle(color = litColor)) {
                    append(word.text)
                }
                p <= 0f -> withStyle(SpanStyle(color = dimColor)) {
                    append(word.text)
                }
                else -> {
                    val (lo, hi) = ytmRsSweepRamp(p)
                    val text = word.text
                    text.forEachIndexed { charIndex, ch ->
                        val charFraction = if (text.length <= 1) {
                            0.5f
                        } else {
                            charIndex.toFloat() / (text.length - 1)
                        }
                        val lit = ((hi - charFraction) /
                            (hi - lo).coerceAtLeast(0.01f))
                            .coerceIn(0f, 1f)
                        val alpha = dimColor.alpha +
                            (litColor.alpha - dimColor.alpha) * lit
                        withStyle(
                            SpanStyle(color = litColor.copy(alpha = alpha))
                        ) {
                            append(ch)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Backdrop texture: artwork reduced to 64x64 and box-blurred once
 * per song (backdrop.rs Kawarp source), so the full-screen wash is
 * a bilinear upscale of a tiny texture, never a full-res blur.
 */
private fun ytmRsBackdrop(artwork: ImageBitmap): ImageBitmap? =
    runCatching {
        val source = artwork.asAndroidBitmap()
        val small = Bitmap.createScaledBitmap(
            source, YTM_RS_BACKDROP_PX, YTM_RS_BACKDROP_PX, true
        )
        val blurred = ytmRsBoxBlur(small, radius = 4)
        ytmRsBoxBlur(blurred, radius = 4).asImageBitmap()
    }.getOrNull()

private fun ytmRsBoxBlur(source: Bitmap, radius: Int): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val out = IntArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            var r = 0
            var g = 0
            var b = 0
            var count = 0
            for (dy in -radius..radius) {
                val yy = (y + dy).coerceIn(0, height - 1)
                for (dx in -radius..radius) {
                    val xx = (x + dx).coerceIn(0, width - 1)
                    val px = pixels[yy * width + xx]
                    r += android.graphics.Color.red(px)
                    g += android.graphics.Color.green(px)
                    b += android.graphics.Color.blue(px)
                    count++
                }
            }
            out[y * width + x] = android.graphics.Color.rgb(
                r / count, g / count, b / count
            )
        }
    }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setPixels(out, 0, width, 0, 0, width, height)
    return result
}
