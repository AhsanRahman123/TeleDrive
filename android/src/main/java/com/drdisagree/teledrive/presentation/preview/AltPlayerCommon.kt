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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_lyrics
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
 * the cover lyric line, and the 4 s transport auto-hide Limusic applies on
 * its Queue/Lyrics views (Pranto's revised rule, these views only).
 */

internal enum class AltView { Player, Lyrics, Queue }

/** Limusic Classic rule: on Queue/Lyrics views the transport cluster fades
 * after 4 s without a touch and returns on any interaction. The Player view
 * never hides. [poke] is a monotonically increasing interaction counter. */
@Composable
internal fun rememberAltControlsVisible(view: AltView, poke: Int): Boolean {
    var visible by remember(view) { mutableStateOf(true) }
    LaunchedEffect(view, poke) {
        if (view == AltView.Player) {
            visible = true
        } else {
            visible = true
            delay(4_000L)
            visible = false
        }
    }
    return visible
}

/** Wavy seek bar (Limusic Classic/M3E): the played portion waves while
 * playing, flattens while paused or scrubbing. Tap = seek now; drag = live
 * scrub, commit on release (Limusic's split onSliderChange/Finished). */
@Composable
internal fun WavySeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isPlaying: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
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
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    scrubFraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (change.pressed) {
                            scrubFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        } else {
                            up = true
                        }
                    }
                    val commit = scrubFraction
                    scrubFraction = null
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
 * the finger; also used for its volume row. */
@Composable
internal fun ThinSeekBar(
    fraction: Float,
    onSeekFraction: (Float) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier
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
                    pressed = true
                    dragFraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    var up = false
                    while (!up) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (change.pressed) {
                            dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        } else {
                            up = true
                        }
                    }
                    dragFraction?.let { onSeekFraction(it) }
                    dragFraction = null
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
 * Immersive strip. Word-by-word sweep needs word timings, which arrive with
 * vc215's lyrics pipeline; until then the line renders whole, as a
 * LINE_SYNCED line does in Limusic. Before the first line / unsynced /
 * missing, a music note holds the slot so the layout never jumps. */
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

/** The lyrics body for the alternate views: identical state handling and
 * vc211 source-picker behaviour to the stock player's LyricsSheetContent,
 * hosted as a full view instead of a sheet. */
@Composable
internal fun AltLyricsBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val lyricsState = state.lyricsState
    var showSourcePicker by remember(lyricsState) { mutableStateOf(false) }
    val pickerAvailable = actions.lyricsSourceOptions.isNotEmpty()
    val currentSourceLabel = when (lyricsState) {
        is LyricsState.Found -> lyricsState.sourceLabel?.removePrefix("Lyrics from ")
        is LyricsState.NotFoundOnSource -> lyricsState.sourceLabel
        else -> null
    }
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = stringResource(
                if (showSourcePicker && pickerAvailable) {
                    Res.string.player_lyrics_source_picker_title
                } else {
                    Res.string.player_lyrics
                }
            ),
            style = MaterialTheme.typography.titleMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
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
 * entry marked, tap jumps (the pager's onSelectQueueItem). */
@Composable
internal fun AltQueueBody(
    state: AltPlayerState,
    actions: AltPlayerActions,
    contentColor: Color,
    secondaryColor: Color,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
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
