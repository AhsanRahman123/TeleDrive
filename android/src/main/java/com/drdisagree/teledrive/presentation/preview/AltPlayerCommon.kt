package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_lyrics_loading
import com.drdisagree.teledrive.resources.player_lyrics_none
import com.drdisagree.teledrive.resources.player_lyrics_not_found_on_source
import com.drdisagree.teledrive.resources.player_lyrics_source_picker_title
import com.drdisagree.teledrive.resources.player_lyrics_source_unreachable
import com.drdisagree.teledrive.resources.player_lyrics_try_another_source
import com.drdisagree.teledrive.resources.player_lyrics_try_source
import com.drdisagree.teledrive.resources.player_lyrics_unavailable
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.sin

/**
 * vc216 shared pieces for the alternate player views: Limusic's seek bars,
 * the in-view lyrics body (same state handling + vc211 source picker as the
 * stock player's lyrics sheet, re-hosted as a full view), the queue view,
 * and the cover lyric line.
 *
 * vc218 ITEM A fixes, in this file:
 * - D1: the seek bars CONSUME every pointer change of a gesture that starts
 *   on them (the same mechanism the stock player's Material Slider uses
 *   against the PreviewScreen pager), so a seek drag can never page tracks
 *   or reset the position; the seek still commits once, on release (L11).
 * - D5/D6: the sleep-timer and speed sheets — full stock behaviour
 *   (presets + custom + remaining + cancel; the stock PLAYER_SPEEDS list as
 *   a chooser), re-implemented here because the stock sheets live in the
 *   frozen PlayerControls.kt.
 * - D26: AltMoreSheet carries the remaining stock capabilities (volume,
 *   background playback) for the styles whose own rows have no slot.
 * - D27: the lyrics body no longer prints its own "Lyrics" title on top of
 *   the shared LyricsLines source label (the doubled header).
 * - D9: lyrics/queue bodies accept a side inset so their text never runs
 *   under the viewer's edge arrows (the text routes' 48dp band rule).
 *
 * Pranto's standing ruling (vc218): audio controls NEVER auto-hide, in the
 * alternate styles too — the vc216 4 s fade is removed; every view keeps
 * its transport on screen.
 */

internal enum class AltView { Player, Lyrics, Queue }

/** Test tags for the interaction-level smoke tests. */
internal const val ALT_SEEK_BAR_TAG = "altSeekBar"
internal const val ALT_BOTTOM_ROW_TAG = "altBottomRow"
internal const val ALT_TIMER_BUTTON_TAG = "altTimerButton"
internal const val ALT_SPEED_BUTTON_TAG = "altSpeedButton"
internal const val ALT_LYRICS_BUTTON_TAG = "altLyricsButton"
internal const val ALT_QUEUE_BUTTON_TAG = "altQueueButton"

/** Wavy seek bar (Limusic Classic/M3E): the played portion waves while
 * playing, flattens while paused or scrubbing. Tap = seek now; drag = live
 * scrub, commit on release (Limusic's split onSliderChange/Finished).
 * vc218 D1: every change of a gesture that starts here is consumed, so the
 * surrounding file pager never sees the drag — the stock player's slider
 * coexists with the same pager by exactly this consumption. */
@Composable
internal fun WavySeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isPlaying: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onScrubPosition: ((Long?) -> Unit)? = null
) {
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = scrubFraction
        ?: if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction =
        if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val waveTarget = if (isPlaying && scrubFraction == null) 1f else 0f
    val wave by animateFloatAsState(waveTarget, tween(300), label = "altWave")

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .testTag(ALT_SEEK_BAR_TAG)
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    scrubFraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    if (durationMs > 0L) {
                        onScrubPosition?.invoke((scrubFraction!! * durationMs).toLong())
                    }
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        if (change.pressed) {
                            scrubFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                            if (durationMs > 0L) {
                                onScrubPosition?.invoke((scrubFraction!! * durationMs).toLong())
                            }
                        } else {
                            up = true
                        }
                    }
                    val commit = scrubFraction
                    scrubFraction = null
                    onScrubPosition?.invoke(null)
                    if (commit != null && durationMs > 0L) {
                        onSeekTo((commit * durationMs).toLong())
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val midY = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val playedWidth = size.width * fraction
            // buffered underlay
            drawRoundRect(
                color = inactiveColor.copy(alpha = 0.45f),
                topLeft = Offset(0f, midY - trackHeight / 2f),
                size = Size(size.width * bufferedFraction, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )
            // remaining track
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(playedWidth, midY - trackHeight / 2f),
                size = Size(size.width - playedWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )
            // played portion: wave or flat line
            if (playedWidth > 0f) {
                val amplitude = 3.dp.toPx() * wave
                if (amplitude < 0.3f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(0f, midY - trackHeight / 2f),
                        size = Size(playedWidth, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    )
                } else {
                    val wavelength = 26.dp.toPx()
                    var x = 0f
                    val step = 4f
                    var prev = Offset(0f, midY + amplitude * sin(0.0).toFloat())
                    while (x < playedWidth) {
                        val nx = minOf(x + step, playedWidth)
                        val ny = midY + amplitude *
                            sin((nx / wavelength) * 2f * PI.toFloat())
                        drawLine(
                            color = activeColor,
                            start = prev,
                            end = Offset(nx, ny),
                            strokeWidth = trackHeight
                        )
                        prev = Offset(nx, ny)
                        x = nx
                    }
                }
            }
            // thumb: circle, morphs to a bar while scrubbing
            val thumbX = playedWidth
            if (scrubFraction != null) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(thumbX - 3.dp.toPx(), midY - 11.dp.toPx()),
                    size = Size(6.dp.toPx(), 22.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
            } else {
                drawCircle(color = activeColor, radius = 7.dp.toPx(), center = Offset(thumbX, midY))
            }
        }
    }
}

/** Immersive's thumbless thin slider: 8.4dp track swelling to 16.8dp under
 * the finger; also used for its volume row. vc218 D1: consumes its gesture
 * exactly like [WavySeekBar], so it can never page the file pager. */
@Composable
internal fun ThinSeekBar(
    fraction: Float,
    onSeekFraction: (Float) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    onScrubFraction: ((Float?) -> Unit)? = null
) {
    var pressed by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = dragFraction ?: fraction.coerceIn(0f, 1f)
    val thickness by animateFloatAsState(if (pressed) 16.8f else 8.4f, label = "altThin")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(18.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pressed = true
                    dragFraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    onScrubFraction?.invoke(dragFraction)
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        if (change.pressed) {
                            dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                            onScrubFraction?.invoke(dragFraction)
                        } else {
                            up = true
                        }
                    }
                    dragFraction?.let { onSeekFraction(it) }
                    dragFraction = null
                    onScrubFraction?.invoke(null)
                    pressed = false
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val midY = size.height / 2f
            val h = thickness.dp.toPx()
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, midY - h / 2f),
                size = Size(size.width, h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(0f, midY - h / 2f),
                size = Size(size.width * shown, h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )
        }
    }
}

/** The current synced lyric line for the cover slot (Classic/M3E) and the
 * Immersive strip. Renders through the shared LyricsLines in the lyrics
 * views, where vc215's word-by-word sweep lives; this one-line slot shows
 * the line whole, as a line-synced slot does in Limusic. Before the first
 * line / unsynced / missing, returns null and the views hold the slot
 * EMPTY (vc218 D22: no placeholder music-note glyph drawn as content). */
@Composable
internal fun currentLyricLine(state: AltPlayerState): String? {
    val found = state.lyricsState as? LyricsState.Found ?: return null
    if (!found.content.synced) return null
    val lines = found.content.lines
    if (lines.isEmpty()) return null
    val index = lines.indexOfLast { line ->
        line.timeMs?.let { it <= state.lyricsPositionMs } == true
    }
    return if (index >= 0) lines[index].text else null
}

/** vc218 D5: the live remaining-time text for an armed sleep timer,
 * ticking once a second; null while no timer is armed. Pure display —
 * the engine is the shared PlayerSession deadline the shell counts down. */
@Composable
internal fun rememberSleepRemainingText(deadlineMs: Long): String? {
    var nowMs by remember(deadlineMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadlineMs) {
        while (deadlineMs > 0L) {
            nowMs = System.currentTimeMillis()
            if (sleepTimerRemainingMillis(deadlineMs, nowMs) <= 0L) break
            delay(1_000L)
        }
    }
    if (deadlineMs <= 0L) return null
    val remaining = sleepTimerRemainingMillis(deadlineMs, nowMs)
    return if (remaining > 0L) formatSleepTimerRemaining(remaining) else null
}

/** vc218 D5: the sleep-timer sheet — the stock player's exact behaviour
 * (preset list, custom minutes with the same validation, remaining-time
 * display, turn-off), re-implemented inside the alt surface because the
 * stock sheet lives in the frozen PlayerControls.kt. Driven by the same
 * PlayerSession deadline engine the shell already counts down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AltSleepTimerSheet(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onDismiss: () -> Unit
) {
    val remainingText = rememberSleepRemainingText(state.sleepDeadlineMs)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        ) {
            Text(
                text = "Sleep timer",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            if (remainingText != null) {
                Text(
                    text = "Time remaining: $remainingText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
            SLEEP_TIMER_PRESET_MINUTES.forEach { minutes ->
                TextButton(
                    onClick = {
                        actions.onSetSleepTimerMinutes(minutes)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("$minutes minutes")
                }
            }
            var customText by remember { mutableStateOf("") }
            var customError by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it; customError = false },
                    label = { Text("Custom minutes (1 to $MAX_SLEEP_TIMER_MINUTES)") },
                    isError = customError,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        val parsed = parseSleepTimerMinutes(customText)
                        if (parsed == null) {
                            customError = true
                        } else {
                            actions.onSetSleepTimerMinutes(parsed)
                            onDismiss()
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp)
                ) { Text("Apply") }
            }
            if (customError) {
                Text(
                    text = "Enter a whole number of minutes, 1 to $MAX_SLEEP_TIMER_MINUTES",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
            if (state.sleepDeadlineMs > 0L) {
                TextButton(
                    onClick = {
                        actions.onClearSleepTimer()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Turn off timer")
                }
            }
        }
    }
}

/** vc218 D6: the playback-speed sheet — a chooser over the stock player's
 * exact PLAYER_SPEEDS list (current value marked) plus the stock custom
 * entry (0.25–4). No tap-stepping anywhere in the alt styles any more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AltSpeedSheet(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        ) {
            Text(
                text = "Playback speed",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                itemsIndexed(PLAYER_SPEEDS) { _, option ->
                    val selected = state.speed == option
                    TextButton(
                        onClick = {
                            actions.onSetSpeed(option)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (selected) {
                                "▶  ${altSpeedLabel(option)}"
                            } else {
                                altSpeedLabel(option)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
            var customText by remember { mutableStateOf("") }
            var customError by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it; customError = false },
                    label = { Text("Custom (0.25–4)") },
                    isError = customError,
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        val parsed = parseCustomSpeed(customText)
                        if (parsed == null) {
                            customError = true
                        } else {
                            actions.onSetSpeed(parsed)
                            onDismiss()
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp)
                ) { Text("Apply") }
            }
            if (customError) {
                Text(
                    text = "Enter a number between 0.25 and 4",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    }
}

/** vc218 D26: the alternate styles' own "more" sheet — the stock
 * capabilities that have no slot in a style's own rows: volume (a live
 * slider on the same player volume the stock adjustments sheet drives)
 * and the background-playback toggle (the same persisted setting the
 * stock chips row flips). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AltMoreSheet(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = "Player",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                androidx.compose.material3.Icon(
                    Icons.AutoMirrored.Filled.VolumeDown, null,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Slider(
                    value = state.volume,
                    onValueChange = { actions.onSetVolume(it) },
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f)
                )
                androidx.compose.material3.Icon(
                    Icons.AutoMirrored.Filled.VolumeUp, null,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(
                    text = "Background playback",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.backgroundPlayback,
                    onCheckedChange = { actions.onToggleBackgroundPlayback() }
                )
            }
        }
    }
}

/** The lyrics body for the alternate views: identical state handling and
 * vc211 source-picker behaviour to the stock player's LyricsSheetContent,
 * hosted as a full view instead of a sheet. vc218 D27: no "Lyrics" title
 * of its own — the shared LyricsLines already carries the source label;
 * the only header this body prints is the source picker's own title while
 * the picker is open. [sideInset] keeps lyric text clear of the viewer's
 * edge arrows (D9), following the text routes' arrow-band rule. */
@Composable
internal fun AltLyricsBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
    sideInset: Dp = 0.dp
) {
    val lyricsState = state.lyricsState
    var showSourcePicker by remember(lyricsState) { mutableStateOf(false) }
    val pickerAvailable = actions.lyricsSourceOptions.isNotEmpty()
    val currentSourceLabel = when (lyricsState) {
        is LyricsState.Found -> lyricsState.sourceLabel?.removePrefix("Lyrics from ")
        is LyricsState.NotFoundOnSource -> lyricsState.sourceLabel
        else -> null
    }
    Column(modifier = modifier.fillMaxSize().padding(horizontal = sideInset)) {
        if (showSourcePicker && pickerAvailable) {
            Text(
                text = stringResource(Res.string.player_lyrics_source_picker_title),
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
        }
        if (lyricsState == null) {
            Text(
                text = stringResource(Res.string.player_lyrics_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            return@Column
        }
        if (showSourcePicker && pickerAvailable) {
            LazyColumn {
                itemsIndexed(actions.lyricsSourceOptions) { _, label ->
                    TextButton(
                        onClick = {
                            showSourcePicker = false
                            actions.onLyricsSourcePick(label)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (label == currentSourceLabel) "▶  $label" else label,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (label == currentSourceLabel) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                contentColor
                            }
                        )
                    }
                }
            }
        } else when (lyricsState) {
            LyricsState.Idle, LyricsState.Loading -> Text(
                text = stringResource(Res.string.player_lyrics_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )

            LyricsState.None -> Column {
                Text(
                    text = stringResource(Res.string.player_lyrics_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryColor,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
                if (pickerAvailable) {
                    TextButton(
                        onClick = { showSourcePicker = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) { Text(text = stringResource(Res.string.player_lyrics_try_source)) }
                }
            }

            LyricsState.Unavailable -> Text(
                text = stringResource(Res.string.player_lyrics_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )

            is LyricsState.NotFoundOnSource -> Column {
                Text(
                    text = stringResource(
                        if (lyricsState.failed) {
                            Res.string.player_lyrics_source_unreachable
                        } else {
                            Res.string.player_lyrics_not_found_on_source
                        },
                        lyricsState.sourceLabel
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryColor,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
                if (pickerAvailable) {
                    TextButton(
                        onClick = { showSourcePicker = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) { Text(text = stringResource(Res.string.player_lyrics_try_another_source)) }
                }
            }

            is LyricsState.Found -> LyricsLines(
                content = lyricsState.content,
                positionMs = state.lyricsPositionMs,
                tokens = actions.tokens,
                playerTheme = actions.playerTheme,
                sourceLabel = lyricsState.sourceLabel,
                modifier = Modifier.weight(1f),
                onSeekToLine = { lineMs ->
                    actions.onSeekTo(lyricsSeekPositionMs(lineMs, state.lyricsSyncOffsetMs))
                },
                onSourceLabelClick = if (pickerAvailable) {
                    { showSourcePicker = true }
                } else {
                    null
                },
                romanizationLanguages = actions.lyricsRomanizationLanguages
            )
        }
    }
}

/** The queue body for the alternate views: the preview sequence, current
 * entry marked, tap jumps (the pager's onSelectQueueItem — the shared
 * queue model is never mutated). vc218 D11/D25: a real header ("Queue" +
 * position) when [showHeader] — the M3 card supplies its own — and
 * [sideInset] keeps rows clear of the viewer's edge arrows (D9). */
@Composable
internal fun AltQueueBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    sideInset: Dp = 0.dp
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = sideInset)) {
        if (showHeader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Queue",
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "${state.currentQueueIndex + 1} of ${state.queueItems.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryColor
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            itemsIndexed(state.queueItems) { index, name ->
                val current = index == state.currentQueueIndex
                Text(
                    text = if (current) "▶  $name" else name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (current) MaterialTheme.colorScheme.primary else contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            actions.onSelectQueueItem(index)
                            onPicked()
                        }
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                )
            }
            if (state.queueItems.isEmpty()) {
                item {
                    Text(
                        text = "—",
                        color = secondaryColor,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}
