package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.files.TextArrowInsetPolicy

/**
 * vc216 M3 Expressive view — Limusic's M3 Expressive re-implemented
 * clean-room. vc218 ITEM A pass:
 * - D4/D3: the player is NO LONGER one scrolling column. Header, cover,
 *   info, seek, transport and the button group are a fixed fold that can
 *   never scroll away; the Lyrics/Queue cards live in a bounded region
 *   below the fold (one at a time), and the whole page is laid out inside
 *   the real system-bar insets — nothing renders under or through the
 *   nav bar, and a working pause is on screen at all times. The sticky
 *   collapsed toolbar is gone: the real controls never leave.
 * - D17/D5/D6: ONE timer control (the button-group slot; the duplicate
 *   circle beside the title is removed) opening the sleep-timer sheet —
 *   while armed the slot shows the remaining time. The speed slot shows
 *   the current value as text and opens the speed chooser sheet.
 * - D13: the title marquee gets the full row width (no control drawn
 *   over it) and stays on one line.
 * - D20: prev/next carry the same accent fill as the play pill.
 * - D19/D26: the header's square button is a real more button opening
 *   the style's own sheet (volume, background playback).
 * - D22/D23: the cover is one fixed square in its region (no shape
 *   changes with pager state, no corner artefacts), and the cover lyric
 *   slot holds empty instead of a placeholder glyph.
 * - vc219 (vc218 Note 1): the seek row (bar + time labels) is inset to
 *   the text routes' settled 52dp-per-side clearance so it never runs
 *   under the viewer's vertically-centred ‹ › side arrows.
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
    var card by remember { mutableStateOf(AltView.Lyrics) }
    var showTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    // vc258: More-sheet lyrics-source open signal.
    var lyricsPickerSignal by remember { mutableStateOf(0) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)
    val playCorner by animateDpAsState(
        if (state.isPlaying) 22.dp else 34.dp, label = "altPlayCorner"
    )

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.fillMaxSize().background(scheme.surface)
    ) {
        val screenHeightDp = maxHeight.value.toInt()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 16.dp)
        ) {
            // Header: circle dismiss · NOW PLAYING · square more.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                        .background(scheme.surfaceContainerHigh)
                        .clickable { actions.onBack() },
                    contentAlignment = Alignment.Center
                ) {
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
                        ) ?: "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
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
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerHigh)
                        .clickable { showMoreSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.MoreVert, null, tint = contentColor)
                }
            }
            Spacer(Modifier.height(16.dp))

            // Artwork card: one fixed square inside its flexible
            // region. vc278 Note 52: with the Lyrics/Queue card open
            // the artwork is capped (expressiveArtworkHeightDp) so
            // the card keeps the majority of the height and its list
            // is visible + scrollable, never squeezed blank.
            val artworkCapDp = expressiveArtworkHeightDp(
                screenHeightDp, cardOpen = card != AltView.Player
            )
            Box(
                modifier = Modifier.fillMaxWidth().then(
                    if (artworkCapDp != null) {
                        Modifier.height(artworkCapDp.dp)
                    } else {
                        Modifier.weight(1f)
                    }
                ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(1f)
                        .altDoubleTapSeek(state, actions)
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
            }
            Spacer(Modifier.height(12.dp))

            // Cover lyric line slot, centred in the fold (empty, never a
            // placeholder glyph, when no line is current — D22).
            Box(
                modifier = Modifier.fillMaxWidth().height(
                    if (card == AltView.Lyrics) 0.dp else 40.dp
                ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (card == AltView.Lyrics) {
                        ""
                    } else {
                        currentLyricLine(state) ?: ""
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = secondaryColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))

            // Info row — full width for the title marquee (D13); the
            // duplicate timer circle that sat on the text is gone (D17).
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.playerMarquee(state.isPlaying)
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
            Spacer(Modifier.height(8.dp))

            // vc219 (vc218 Note 1): the seek row — bar + both time
            // labels — is inset clear of the ViewerSideArrows band at
            // both ends. The arrows are 40dp circles 8dp off each edge,
            // vertically centred (a 48dp band per side, TextArrowInset-
            // Policy); this fold lands the seek row at mid-screen, right
            // where the chevrons float, so the column's 24dp padding
            // left the bar running underneath them and the labels half-
            // covered. Classic/Immersive never collide: their seek rows
            // sit in the bottom cluster, far below the centred chevrons
            // (only cover art meets the arrows there). The row therefore
            // takes the text routes' settled total inset — 52dp from
            // each screen edge — as an extra (52 − 24)dp on top of the
            // column padding, mirroring that working geometry; nothing
            // else in the fold moves.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal =
                            (TextArrowInsetPolicy.textInsetDp() - 24).dp
                    )
            ) {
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
                        formatAltTime(scrubMs ?: state.positionMs),
                        style = MaterialTheme.typography.bodySmall, color = secondaryColor
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        // D8: an unloaded duration is a placeholder, never a
                        // real-looking 0:00 total.
                        if (state.durationMs > 0L) formatAltTime(state.durationMs) else "--:--",
                        style = MaterialTheme.typography.bodySmall, color = secondaryColor
                    )
                }
            }
            // vc257: visible volume slider in the fixed fold (the
            // Lyrics/Queue card below and the artwork above are the
            // flexible regions and absorb its height), live while
            // dragging, same state as the More sheet's row.
            AltVolumeRow(
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) },
                contentColor = contentColor,
                secondaryColor = secondaryColor,
                accentColor = state.accent
            )
            Spacer(Modifier.height(4.dp))

            // Connected transport group — all three segments carry the
            // cover accent, equal weight (D20).
            val onAccent = guardedGlyphColor(Color.White, state.accent, Color.Black)
            Row(
                modifier = Modifier.fillMaxWidth().height(68.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    modifier = Modifier.weight(0.55f).fillMaxSize()
                        .clip(RoundedCornerShape(34.dp))
                        .background(state.accent)
                        .clickable { actions.onPrevious() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.SkipPrevious, null, tint = onAccent, modifier = Modifier.size(32.dp))
                }
                // Metrolist piece on the Expressive surface: the giant
                // transport pill carries its word (Play/Pause), not
                // only a glyph. Classic/Immersive/Arc keep their own
                // transports — the style's standard wins inside it.
                Box(
                    modifier = Modifier.weight(1.2f).fillMaxSize()
                        .clip(RoundedCornerShape(playCorner))
                        .background(state.accent)
                        .clickable { actions.onPlayPause() }
                        .testTag("expressive-play-pill"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            null, tint = onAccent, modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = playPillLabel(state.isPlaying),
                            style = MaterialTheme.typography.titleMedium,
                            color = onAccent,
                            maxLines = 1
                        )
                    }
                }
                Box(
                    modifier = Modifier.weight(0.55f).fillMaxSize()
                        .clip(RoundedCornerShape(34.dp))
                        .background(state.accent)
                        .clickable(enabled = state.hasNext) { actions.onNext() },
                    contentAlignment = Alignment.Center
                ) {
                    // Disabled Next dims only its glyph; the segment
                    // stays full strength (vc238 item 12).
                    Icon(
                        Icons.Filled.SkipNext, null,
                        tint = if (state.hasNext) onAccent
                        else onAccent.copy(alpha = 0.45f),
                        modifier = Modifier.size(32.dp)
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
            Spacer(Modifier.height(12.dp))

            // vc240 connected button group: Timer | Shuffle | Loop
            // (merged 3-state) | Speed (second loop position) | Lyrics
            // | Queue. Six weight slots at 360dp portrait are 49.5dp
            // wide x 48dp high — above 48dp touch on both axes (the old
            // seven-slot row was 42dp wide). First/last corner radii
            // stay on Timer/Queue. (When no card is open this is the
            // page's bottom row and carries the bounds-test tag; with a
            // card open the card region carries it instead.)
            val loopMode = altLoopMode(state.repeatAll, state.repeatOne)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .then(
                        if (card == AltView.Player) {
                            Modifier.testTag(ALT_BOTTOM_ROW_TAG)
                        } else {
                            Modifier
                        }
                    ),
                horizontalArrangement = Arrangement.spacedBy(ALT_EXPRESSIVE_SLOT_GAP_DP.dp)
            ) {
                ExpressiveSlot(
                    active = state.sleepDeadlineMs > 0L,
                    first = true, last = false,
                    modifier = Modifier.weight(1f).testTag(ALT_TIMER_BUTTON_TAG),
                    onClick = { showTimerSheet = true }
                ) {
                    if (sleepRemaining != null) {
                        Text(
                            text = sleepRemaining,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary
                        )
                    } else {
                        Icon(Icons.Filled.Timer, null, tint = contentColor, modifier = Modifier.size(20.dp))
                    }
                }
                ExpressiveSlot(
                    active = state.shuffle, first = false, last = false,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onToggleShuffle() }
                ) {
                    Icon(Icons.Filled.Shuffle, null, tint = contentColor, modifier = Modifier.size(20.dp))
                }
                ExpressiveSlot(
                    active = loopMode != AltLoopMode.OFF,
                    first = false, last = false,
                    modifier = Modifier.weight(1f).testTag(ALT_LOOP_BUTTON_TAG),
                    onClick = { cycleAltLoop(state, actions, reverse = false) },
                    onLongClick = { cycleAltLoop(state, actions, reverse = true) },
                    contentDescription = altLoopContentDescription(loopMode),
                    stateDescription = altLoopLabel(loopMode)
                ) {
                    Icon(
                        if (loopMode == AltLoopMode.ONE) {
                            Icons.Filled.RepeatOne
                        } else {
                            Icons.Filled.Repeat
                        },
                        null,
                        // Active loop also takes primary ink, so the state
                        // is never carried by the surface colour alone.
                        tint = if (loopMode != AltLoopMode.OFF) scheme.primary else contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                ExpressiveSlot(
                    active = false, first = false, last = false,
                    modifier = Modifier.weight(1f).testTag(ALT_SPEED_BUTTON_TAG),
                    onClick = { showSpeedSheet = true }
                ) {
                    // D6: the current speed is always visible in M3.
                    Text(
                        text = altSpeedLabel(state.speed),
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor
                    )
                }
                ExpressiveSlot(
                    active = card == AltView.Lyrics, first = false, last = false,
                    modifier = Modifier.weight(1f).testTag(ALT_LYRICS_BUTTON_TAG),
                    onClick = { card = if (card == AltView.Lyrics) AltView.Player else AltView.Lyrics }
                ) {
                    Icon(Icons.Filled.Lyrics, null, tint = contentColor, modifier = Modifier.size(20.dp))
                }
                ExpressiveSlot(
                    active = card == AltView.Queue, first = false, last = true,
                    modifier = Modifier.weight(1f).testTag(ALT_QUEUE_BUTTON_TAG),
                    onClick = { card = if (card == AltView.Queue) AltView.Player else AltView.Queue }
                ) {
                    Icon(Icons.Filled.QueueMusic, null, tint = contentColor, modifier = Modifier.size(20.dp))
                }
            }

            // Bounded card region below the fold — the fold above never
            // moves, whatever card is open (D4).
            if (card != AltView.Player) {
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag(ALT_BOTTOM_ROW_TAG)
                        .then(
                            if (card == AltView.Lyrics) {
                                Modifier.semantics {
                                    contentDescription =
                                        "expressive-lyrics-card"
                                }
                            } else {
                                Modifier
                            }
                        )
                        .altGlassCard(
                            scheme.surfaceContainer.copy(alpha = 0.82f),
                            scheme.onSurface.copy(alpha = 0.18f)
                        )
                        .padding(15.dp)
                ) {
                    if (card == AltView.Queue) {
                        Text(
                            text = "Queue",
                            style = MaterialTheme.typography.titleSmall,
                            color = contentColor,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (card) {
                            AltView.Lyrics -> AltLyricsBody(
                                state = state,
                                actions = actions,
                                contentColor = contentColor,
                                secondaryColor = secondaryColor,
                                surfaceColor = scheme.surfaceContainer,
                                accentColor = state.accent,
                                pickerOpenSignal = lyricsPickerSignal
                            )

                            AltView.Queue -> AltQueueBody(
                                state = state,
                                actions = actions,
                                contentColor = contentColor,
                                secondaryColor = secondaryColor,
                                onPicked = { },
                                showHeader = false
                            )

                            AltView.Player -> Unit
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
                    card = AltView.Lyrics
                    lyricsPickerSignal++
                }
            )
        }
    }
}

/**
 * M3 Expressive connected-group slot. [onLongClick] is opt-in (the
 * merged loop button's reverse cycle); other slots keep plain tap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExpressiveSlot(
    active: Boolean,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    stateDescription: String? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(
        topStart = if (first) 24.dp else 6.dp,
        bottomStart = if (first) 24.dp else 6.dp,
        topEnd = if (last) 24.dp else 6.dp,
        bottomEnd = if (last) 24.dp else 6.dp
    )
    // Captured under distinct names: inside semantics{} the receiver's
    // own contentDescription property would shadow the parameters.
    val loopCd = contentDescription
    val loopSd = stateDescription
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (active) scheme.primaryContainer.copy(alpha = 0.82f) else scheme.surfaceContainerHigh.copy(alpha = 0.72f))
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
    ) { content() }
}
