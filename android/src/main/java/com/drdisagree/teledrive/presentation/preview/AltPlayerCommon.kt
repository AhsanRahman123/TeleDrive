package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.IconButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
internal const val ALT_LOOP_BUTTON_TAG = "altLoopButton"
internal const val ALT_VOLUME_ROW_TAG = "altVolumeRow"

/** vc257: the shared volume row's fixed height (touch target). */
internal const val ALT_VOLUME_ROW_HEIGHT_DP = 44f

/**
 * vc240 LOOP: the ONE merged loop button shared by Classic, M3 Expressive
 * and Immersive (utility row + queue pills), replacing the separate
 * Repeat all / Repeat one pair that overflowed Classic's row and clipped
 * Immersive's queue pills. Tap cycles Off -> Loop all -> Loop one -> Off
 * (Arc's existing order, so every style agrees); long-press is the
 * two-way door back: Off -> Loop one -> Loop all -> Off.
 *
 * No state-model change: the two mutually exclusive booleans stay
 * (session.repeatAll + player repeatMode), every step writes through the
 * existing onToggleRepeatAll/onToggleRepeatOne actions, and the More
 * sheet keeps its two direct toggle rows bound to the same state — so
 * button, sheet, Arc pill and queue-end behaviour always agree.
 * A dual-true input (defensive; the toggles never produce it) reads as
 * Loop one, matching arcLoopMode, and one step clears it for good.
 * State is never colour alone: Loop one carries the RepeatOne glyph
 * (and the pill's own text label), Loop all the active surface/border/
 * ink tokens, and every state has its own spoken description.
 */
internal enum class AltLoopMode { OFF, ALL, ONE }

internal fun altLoopMode(all: Boolean, one: Boolean): AltLoopMode = when {
    one -> AltLoopMode.ONE
    all -> AltLoopMode.ALL
    else -> AltLoopMode.OFF
}

internal fun nextLoopMode(all: Boolean, one: Boolean, reverse: Boolean): AltLoopMode =
    when (altLoopMode(all, one)) {
        AltLoopMode.OFF -> if (reverse) AltLoopMode.ONE else AltLoopMode.ALL
        AltLoopMode.ALL -> if (reverse) AltLoopMode.OFF else AltLoopMode.ONE
        AltLoopMode.ONE -> if (reverse) AltLoopMode.ALL else AltLoopMode.OFF
    }

internal enum class AltLoopToggle { REPEAT_ALL, REPEAT_ONE }

/**
 * The exact toggle sequence that lands on [nextLoopMode] through the
 * existing actions (toggleAll flips all and clears one when turning all
 * on; toggleOne flips one and clears all when turning one on). Normal
 * states follow Arc's proven sequence — All -> One is toggleAll then
 * toggleOne — and the dual-true input is cleared in the same step.
 * Host-tested in AltLoopRowTest against those toggle semantics.
 */
internal fun loopCycleToggles(
    all: Boolean,
    one: Boolean,
    reverse: Boolean
): List<AltLoopToggle> = when (nextLoopMode(all, one, reverse)) {
    AltLoopMode.OFF -> buildList {
        if (one) add(AltLoopToggle.REPEAT_ONE)
        if (all) add(AltLoopToggle.REPEAT_ALL)
    }
    AltLoopMode.ALL -> when {
        all && !one -> emptyList()
        // One -> All: toggleAll alone (it clears one). Dual: toggleOne
        // alone (all already on, one turns off).
        one && !all -> listOf(AltLoopToggle.REPEAT_ALL)
        one && all -> listOf(AltLoopToggle.REPEAT_ONE)
        else -> listOf(AltLoopToggle.REPEAT_ALL)
    }
    AltLoopMode.ONE -> when {
        one -> emptyList()
        // All -> One: Arc's sequence. Off -> One (reverse): toggleOne.
        all -> listOf(AltLoopToggle.REPEAT_ALL, AltLoopToggle.REPEAT_ONE)
        else -> listOf(AltLoopToggle.REPEAT_ONE)
    }
}

/** Execute one merged-loop step through the existing toggle actions. */
internal fun cycleAltLoop(state: AltPlayerState, actions: AltPlayerActions, reverse: Boolean) {
    loopCycleToggles(state.repeatAll, state.repeatOne, reverse).forEach { toggle ->
        when (toggle) {
            AltLoopToggle.REPEAT_ALL -> actions.onToggleRepeatAll()
            AltLoopToggle.REPEAT_ONE -> actions.onToggleRepeatOne()
        }
    }
}

internal fun altLoopLabel(mode: AltLoopMode): String = when (mode) {
    AltLoopMode.OFF -> "Loop off"
    AltLoopMode.ALL -> "Loop all"
    AltLoopMode.ONE -> "Loop one"
}

internal fun altLoopContentDescription(mode: AltLoopMode): String = when (mode) {
    AltLoopMode.OFF -> "Loop off. Tap for loop all, long-press for loop one"
    AltLoopMode.ALL -> "Loop all. Tap for loop one, long-press to turn loop off"
    AltLoopMode.ONE -> "Loop one. Tap to turn loop off, long-press for loop all"
}

/**
 * vc240 row geometry, shared by the layouts and AltLoopRowTest so the
 * fit proof measures the same numbers the rows are built from.
 * Every control in these rows carries a >=48dp touch target; Classic
 * keeps its 44dp squares / 46dp speed circle as the visual inside it.
 */
internal const val ALT_LOOP_TOUCH_DP = 48f

/** Classic bottom row visuals in order: Timer, Loop, Speed, Lyrics,
 * Shuffle, Queue. */
internal val ALT_CLASSIC_VISUAL_WIDTHS_DP: List<Float> =
    listOf(44f, 44f, 46f, 44f, 44f, 44f)

/** Classic cluster cap: landscape centres this width instead of
 * stretching the row across the screen (visual gaps ~10dp there). */
internal const val ALT_CLASSIC_ROW_MAX_WIDTH_DP = 320f

internal fun altClassicRowTouchGapDp(
    availableWidthDp: Float,
    visualWidthsDp: List<Float> = ALT_CLASSIC_VISUAL_WIDTHS_DP
): Float {
    if (visualWidthsDp.size < 2) return 0f
    val rowWidth = minOf(availableWidthDp, ALT_CLASSIC_ROW_MAX_WIDTH_DP)
    return (rowWidth - ALT_LOOP_TOUCH_DP * visualWidthsDp.size) /
        (visualWidthsDp.size - 1)
}

internal fun altClassicRowFits(
    availableWidthDp: Float,
    visualWidthsDp: List<Float> = ALT_CLASSIC_VISUAL_WIDTHS_DP
): Boolean =
    visualWidthsDp.all { it <= ALT_LOOP_TOUCH_DP } &&
        altClassicRowTouchGapDp(availableWidthDp, visualWidthsDp) >= 0f

/** M3 Expressive connected group: equal weight slots, 3dp gaps. */
internal const val ALT_EXPRESSIVE_SLOT_GAP_DP = 3f

internal fun altExpressiveSlotWidthDp(
    availableWidthDp: Float,
    slotCount: Int,
    gapDp: Float = ALT_EXPRESSIVE_SLOT_GAP_DP
): Float =
    if (slotCount <= 0) 0f
    else (availableWidthDp - gapDp * (slotCount - 1)) / slotCount

/** Immersive utility row: 40dp glyph visuals in 48dp touch targets,
 * 20dp between touch targets keeps the old 28dp visual gap. */
internal const val ALT_IMMERSIVE_UTILITY_TOUCH_GAP_DP = 20f

internal fun altImmersiveUtilityWidthDp(controlCount: Int): Float =
    if (controlCount <= 0) 0f
    else ALT_LOOP_TOUCH_DP * controlCount +
        ALT_IMMERSIVE_UTILITY_TOUCH_GAP_DP * (controlCount - 1)

/**
 * Immersive queue pills: 16dp horizontal padding inside a 40dp visual
 * pill (48dp touch height). Label width is estimated conservatively at
 * 9dp per character (labelLarge) so the fit check fails safe; the old
 * three-pill row (Shuffle / Repeat all / Repeat one) must NOT fit the
 * 256dp available at 360dp portrait — that was the clipped defect.
 */
internal fun altImmersiveQueuePillsFit(
    availableWidthDp: Float,
    labels: List<String>,
    gapDp: Float = 8f
): Boolean {
    if (labels.isEmpty()) return true
    val pillsWidth = labels.sumOf { (it.length * 9 + 32).toDouble() }.toFloat()
    return pillsWidth + gapDp * (labels.size - 1) <= availableWidthDp
}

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

/**
 * vc257: THE shared alt volume row — Pranto's ruling is a visible
 * volume slider on every audio player surface, so Classic, M3
 * Expressive and Immersive (all three of its views) render this one
 * row in their fixed control cluster, and the More sheet renders it
 * too; every instance writes the same `state.volume` /
 * `actions.onSetVolume`, so they can never disagree. A Material
 * Slider (live while dragging — the old Immersive ThinSeekBar only
 * committed on release and its 18dp strip was barely touchable) in a
 * fixed 44dp row: volume-down/off glyph, slider, volume-up glyph,
 * percent readout in a fixed-width slot so the slider never resizes
 * as digits change. Colours come from the caller (theme scheme /
 * cover accent / Immersive's white-on-artwork tokens), never a
 * hardcoded white. Dragging to 0 is mute; the glyph says so.
 */
@Composable
internal fun AltVolumeRow(
    volume: Float,
    onSetVolume: (Float) -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    secondaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ALT_VOLUME_ROW_HEIGHT_DP.dp)
            .testTag(ALT_VOLUME_ROW_TAG),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (volumeIsMuted(volume)) {
                Icons.AutoMirrored.Filled.VolumeOff
            } else {
                Icons.AutoMirrored.Filled.VolumeDown
            },
            contentDescription = null,
            tint = secondaryColor,
            modifier = Modifier.size(20.dp)
        )
        Slider(
            value = volume.coerceIn(0f, 1f),
            onValueChange = { onSetVolume(it.coerceIn(0f, 1f)) },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = secondaryColor.copy(alpha = 0.35f)
            ),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = "Volume" }
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = null,
            tint = secondaryColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = volumePercentLabel(volume),
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(40.dp)
        )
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
                // vc278 Note 67: scrollable + IME-aware so the custom
                // duration row is reachable on small screens and
                // above the keyboard (it sat below the fold before).
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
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
                    colors = playerTextFieldColors(
                        MaterialTheme.colorScheme.onSurface,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    isError = customError,
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text
                        .KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input
                                .KeyboardType.Number
                        ),
                    modifier = Modifier.weight(1f)
                        .testTag("sleep-custom-minutes")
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
            // vc265 feature parity: Arc's "End of the song" timer
            // in every alt style's sleep sheet, same engine.
            TextButton(
                onClick = {
                    actions.onSetEndOfSongTimer(!state.endOfSongTimer)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (state.endOfSongTimer) {
                        "End of the song: on (tap to turn off)"
                    } else {
                        "End of the song"
                    }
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
                    colors = playerTextFieldColors(
                        MaterialTheme.colorScheme.onSurface,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    ),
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

/** vc218 D26 + vc235 item 10: the alternate styles' own "more" sheet —
 * FULL stock parity. Every stock audio More control is reachable here:
 * speed, audio track, double-tap seek interval, sleep timer, volume,
 * background playback, shuffle, repeat all, repeat one (separate,
 * mutually exclusive), lyrics show/hide and lyrics sync offset. Rows use
 * the item-6 stacked label/value placement so nothing overlaps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AltMoreSheet(
    state: AltPlayerState,
    actions: AltPlayerActions,
    onDismiss: () -> Unit,
    /** vc258: open the lyrics view with the source picker open. */
    onOpenLyricsSource: () -> Unit = {}
) {
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showSeekSteps by remember { mutableStateOf(false) }
    var showSyncOffset by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val moreScrollState = rememberScrollState()
        Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(moreScrollState)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = "Player",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            // vc265 feature parity: host file actions live in every
            // style's More sheet when the route provides them
            // (Metrolist details-sheet placement); routes without
            // them show nothing, never a dead row.
            actions.onShowInfo?.let { showInfo ->
                AltMoreRow("Song details", null) {
                    onDismiss()
                    showInfo()
                }
            }
            actions.onRename?.let { rename ->
                AltMoreRow("Rename", null) {
                    onDismiss()
                    rename()
                }
            }
            actions.onDelete?.let { delete ->
                AltMoreRow("Delete", null) {
                    onDismiss()
                    delete()
                }
            }
            AltMoreRow("Playback speed", altSpeedLabel(state.speed)) { showSpeed = true }
            AltMoreRow(
                "Audio track",
                state.audioTracks.firstOrNull { it.selected }?.label
                    ?: if (state.audioTracks.isEmpty()) "No audio tracks" else "Default",
                enabled = state.audioTracks.isNotEmpty()
            ) { showTracks = true }
            if (showTracks) {
                state.audioTracks.forEach { track ->
                    TextButton(
                        onClick = {
                            actions.onSelectAudioTrack(track)
                            showTracks = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (track.selected) "▶  ${track.label}" else track.label,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            AltMoreRow(
                "Double-tap seek interval",
                "${state.seekStepSeconds} seconds"
            ) { showSeekSteps = !showSeekSteps }
            if (showSeekSteps) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DOUBLE_TAP_SEEK_PRESETS.forEach { option ->
                        TextButton(onClick = { actions.onSetSeekStepSeconds(option) }) {
                            Text(
                                text = if (option == state.seekStepSeconds) {
                                    "▶  $option seconds"
                                } else {
                                    "$option seconds"
                                }
                            )
                        }
                    }
                }
                var customText by remember { mutableStateOf("") }
                var customError by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it; customError = false },
                        label = { Text("Custom seconds (1 or more)") },
                    colors = playerTextFieldColors(
                        MaterialTheme.colorScheme.onSurface,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                        isError = customError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val parsed = parseDoubleTapSeekSeconds(customText)
                            if (parsed == null) {
                                customError = true
                            } else {
                                actions.onSetSeekStepSeconds(parsed)
                                showSeekSteps = false
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp)
                    ) { Text("Apply") }
                }
                if (customError) {
                    Text(
                        text = "Enter a whole number of seconds, 1 or more",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            AltMoreRow(
                "Sleep timer",
                rememberSleepRemainingText(state.sleepDeadlineMs) ?: "Off"
            ) { showSleep = true }
            // vc257: the same shared row the fixed cluster shows —
            // one volume state, one row, sheet and surface agree.
            AltVolumeRow(
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) },
                modifier = Modifier.padding(top = 8.dp)
            )
            AltMoreToggleRow("Background playback", state.backgroundPlayback) {
                actions.onToggleBackgroundPlayback()
            }
            AltMoreToggleRow("Shuffle", state.shuffle) { actions.onToggleShuffle() }
            AltMoreToggleRow("Repeat all", state.repeatAll) { actions.onToggleRepeatAll() }
            AltMoreToggleRow("Repeat one", state.repeatOne) { actions.onToggleRepeatOne() }
            AltMoreToggleRow("Show lyrics", state.lyricsVisibleEnabled) {
                actions.onSetLyricsVisible(!state.lyricsVisibleEnabled)
            }
            AltMoreRow(
                "Lyrics sync offset (all songs)",
                lyricsSyncOffsetLabel(state.lyricsGlobalOffsetMs)
            ) { showSyncOffset = !showSyncOffset }
            // vc258: lyrics source from More, every state.
            AltMoreRow(
                "Lyrics source · Wrong lyrics?",
                actions.lyricsPickerState.originLabel
            ) {
                onDismiss()
                onOpenLyricsSource()
            }
            if (showSyncOffset) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = {
                        actions.onSetLyricsSyncOffsetMs(
                            clampLyricsSyncOffsetMs(state.lyricsGlobalOffsetMs - 500L)
                        )
                    }) { Text("-0.5s") }
                    TextButton(onClick = {
                        actions.onSetLyricsSyncOffsetMs(
                            clampLyricsSyncOffsetMs(
                                state.lyricsGlobalOffsetMs - LYRICS_SYNC_OFFSET_STEP_MS
                            )
                        )
                    }) { Text("-0.1s") }
                    Text(
                        text = lyricsSyncOffsetLabel(state.lyricsGlobalOffsetMs),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        actions.onSetLyricsSyncOffsetMs(
                            clampLyricsSyncOffsetMs(
                                state.lyricsGlobalOffsetMs + LYRICS_SYNC_OFFSET_STEP_MS
                            )
                        )
                    }) { Text("+0.1s") }
                    TextButton(onClick = {
                        actions.onSetLyricsSyncOffsetMs(
                            clampLyricsSyncOffsetMs(state.lyricsGlobalOffsetMs + 500L)
                        )
                    }) { Text("+0.5s") }
                }
                if (state.lyricsGlobalOffsetMs != 0L) {
                    TextButton(
                        onClick = { actions.onSetLyricsSyncOffsetMs(0L) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Reset offset") }
                }
            }
        }
        // vc258: draggable scrollbar on the More sheet.
        DesktopVerticalScrollbar(
            state = moreScrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
        )
        }
    }
    if (showSpeed) {
        AltSpeedSheet(state, actions) { showSpeed = false }
    }
    if (showSleep) {
        AltSleepTimerSheet(state, actions) { showSleep = false }
    }
}

@Composable
private fun AltMoreRow(
    label: String,
    value: String?,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AltMoreToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

/** vc235 item 10: labelled skip back/forward button for every alternate
 * style's transport — glass disc (item 11) with the interval printed on
 * it, so the button says exactly how far it jumps. */
@Composable
internal fun AltSkipButton(
    forward: Boolean,
    seconds: Int,
    tokens: PlayerTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(52.dp),
        shape = CircleShape,
        color = tokens.discSurface,
        contentColor = tokens.content,
        border = BorderStroke(1.dp, tokens.border)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                contentDescription = if (forward) {
                    "Forward $seconds seconds"
                } else {
                    "Back $seconds seconds"
                },
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "${seconds}s",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/** vc235 item 10: double-tap the artwork/stage — left side skips back,
 * right side skips forward by the chosen interval; the centre does
 * nothing (existing controls keep their behaviour). */
internal fun Modifier.altDoubleTapSeek(
    state: AltPlayerState,
    actions: AltPlayerActions
): Modifier = this.pointerInput(state.seekStepSeconds) {
    detectTapGestures(
        onDoubleTap = { offset ->
            val fraction = if (size.width > 0) offset.x / size.width else 0.5f
            val stepMs = state.seekStepSeconds.toLong() * 1_000L
            when {
                fraction < 0.4f -> actions.onSeekBy(-stepMs)
                fraction > 0.6f -> actions.onSeekBy(stepMs)
            }
        }
    )
}

/** vc235 item 11: frosted-glass card backing for alternate-style lyrics
 * and queue regions — tinted translucency with an edge, never a plain
 * opaque container that can strand white text on white. */
internal fun Modifier.altGlassCard(surface: Color, border: Color): Modifier = this
    .clip(RoundedCornerShape(20.dp))
    .background(surface)
    .border(1.dp, border, RoundedCornerShape(20.dp))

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
    sideInset: Dp = 0.dp,
    /** vc235 item 11: the surface these lyrics sit on, so the active-line
     * accent is guarded against it instead of assumed. */
    surfaceColor: Color = Color.Unspecified,
    accentColor: Color = Color.Unspecified,
    /** vc258: More-sheet open signal for the source picker. */
    pickerOpenSignal: Int = 0
) {
    val lyricsState = state.lyricsState
    // vc258: picker mode, opened from the always-visible entry row
    // (or the More row via signal); not keyed on state, so settling
    // never yanks it away mid-search.
    var showSourcePicker by remember { mutableStateOf(false) }
    LaunchedEffect(pickerOpenSignal) {
        if (pickerOpenSignal > 0) showSourcePicker = true
    }
    Column(modifier = modifier.fillMaxSize().padding(horizontal = sideInset)) {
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
            return@Column
        }
        // vc265: the source chip + Aa text size live in a fixed row
        // UNDER the lyrics (see the bottom of this column), with the
        // host's seek/transport fixed under that — controls never
        // auto-hide and never scroll away with the lyrics.
        if (lyricsState == null) {
            Text(
                text = stringResource(Res.string.player_lyrics_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
        } else when (lyricsState) {
            LyricsState.Idle, LyricsState.Loading -> LyricsLoadingMessage(
                stageLabel = actions.lyricsPickerState.loadingStageLabel,
                contentColor = contentColor
            )

            LyricsState.None -> Text(
                text = stringResource(Res.string.player_lyrics_none),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )

            LyricsState.Unavailable -> Text(
                text = stringResource(Res.string.player_lyrics_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )

            is LyricsState.NotFoundOnSource -> Text(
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

            is LyricsState.Found -> LyricsLines(
                content = lyricsState.content,
                positionMs = state.lyricsPositionMs,
                // vc265 speed rules: frame-rate clock position, read
                // in the draw phase only (see LyricsLines).
                positionState = state.lyricsPositionState,
                tokens = actions.tokens,
                playerTheme = actions.playerTheme,
                // vc258: origin lives in the entry row above.
                sourceLabel = null,
                modifier = Modifier.weight(1f),
                onSeekToLine = { lineMs ->
                    actions.onSeekToAndPlay(lyricsSeekPositionMs(lineMs, state.lyricsSyncOffsetMs))
                },
                onSourceLabelClick = null,
                romanizationLanguages = actions.lyricsRomanizationLanguages,
                contentColorOverride = contentColor,
                secondaryColorOverride = secondaryColor,
                accentColorOverride = accentColor.takeIf { it != Color.Unspecified },
                surfaceColor = surfaceColor.takeIf { it != Color.Unspecified },
                textScale = state.lyricsTextScale,
                isPlaying = state.isPlaying,
                speed = state.speed,
                fontWeightChoice = state.lyricsFontWeight,
                fontFamilyChoice = state.lyricsFontFamily
            )
        }
        // vc265 fixed footer: source chip (left) + Aa text size
        // (right), always visible in every lyrics state.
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

/** vc265 Aa control: − 100% + stepping the live lyrics text size. */
@Composable
internal fun LyricsTextSizeControl(
    scale: Float,
    contentColor: Color,
    secondaryColor: Color,
    onScaleChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(contentColor.copy(alpha = 0.08f))
            .padding(horizontal = 4.dp)
            .testTag("lyrics-text-size")
    ) {
        Text(
            text = "Aa",
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            modifier = Modifier.padding(start = 8.dp, end = 2.dp)
        )
        // Guardian visual: compact steppers — default TextButton
        // min-width/padding made the pill clip at 360dp beside the
        // source entry row.
        TextButton(
            onClick = { onScaleChange(lyricsTextScaleStep(scale, -1)) },
            modifier = Modifier.widthIn(min = 40.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) { Text("−", color = contentColor) }
        Text(
            text = lyricsTextScaleLabel(scale),
            style = MaterialTheme.typography.labelMedium,
            color = secondaryColor,
            maxLines = 1
        )
        TextButton(
            onClick = { onScaleChange(lyricsTextScaleStep(scale, +1)) },
            modifier = Modifier.widthIn(min = 40.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) { Text("+", color = contentColor) }
    }
}

/**
 * vc265 queue body (Limusic pattern, clean-room): cover + title + artist
 * rows, the current row a full-width rounded tint of the cover/theme
 * colour with an equalizer overlay on its artwork and a bold title,
 * Autoplay toggle + lock in the header, free scroll while playing with
 * a "Now Playing" pill to return, tap a row to start it (the host
 * cluster's seek/transport stay fixed under the queue in every style).
 * Identity: the highlighted row is state.currentQueueIndex — the same
 * index the header, artwork and lyrics render from.
 */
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
    var locked by remember { mutableStateOf(false) }
    // Metrolist piece: queue filter chips (All / Up next / Played —
    // honest position filters; recommendation chips need data this
    // app does not have). Original indices are preserved, so the
    // tinted current row and tap-to-play identity never renumber.
    var queueFilter by remember { mutableStateOf(QueueFilter.ALL) }
    val visibleQueueIndices = remember(
        state.queueItems.size, state.currentQueueIndex, queueFilter
    ) {
        queueFilterIndices(
            state.queueItems.size, state.currentQueueIndex, queueFilter
        )
    }
    // vc278 Note 20: his manual queue scroll stays where he put it
    // across view switches/track changes; first open lands on the
    // current row, the Now Playing pill returns on demand only.
    val queueListState = androidx.compose.runtime.saveable
        .rememberSaveable(
            saver = androidx.compose.foundation.lazy.LazyListState.Saver
        ) {
            androidx.compose.foundation.lazy.LazyListState(
                firstVisibleItemIndex = queueSheetInitialIndex(
                    state.currentQueueIndex, state.queueItems.size
                )
            )
        }
    val scope = rememberCoroutineScope()
    Column(modifier = modifier.fillMaxSize().padding(horizontal = sideInset)) {
        if (showHeader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                        maxLines = 1
                    )
                    Text(
                        text = "${state.currentQueueIndex + 1} of " +
                            "${state.queueItems.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor,
                        maxLines = 1
                    )
                }
                IconButton(onClick = { locked = !locked }) {
                    Icon(
                        imageVector = if (locked) {
                            Icons.Filled.Lock
                        } else {
                            Icons.Filled.LockOpen
                        },
                        contentDescription = if (locked) {
                            "Queue locked. Tap to unlock"
                        } else {
                            "Lock queue"
                        },
                        tint = if (locked) state.accent else secondaryColor
                    )
                }
                Text(
                    text = "Autoplay",
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    maxLines = 1
                )
                Switch(
                    checked = state.queueAutoplay,
                    onCheckedChange = { actions.onSetQueueAutoplay(it) },
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .testTag("queue-autoplay")
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QueueFilter.values().forEach { filter ->
                val selected = queueFilter == filter
                val count = queueFilterIndices(
                    state.queueItems.size, state.currentQueueIndex, filter
                ).size
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) {
                                state.accent.copy(alpha = 0.28f)
                            } else {
                                contentColor.copy(alpha = 0.08f)
                            }
                        )
                        .clickable { queueFilter = filter }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("queue-filter-${filter.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${queueFilterLabel(filter)} $count",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) contentColor else secondaryColor,
                        maxLines = 1
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = queueListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp, end = 12.dp, top = 6.dp, bottom = 64.dp
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (visibleQueueIndices.isEmpty() &&
                    state.queueItems.isNotEmpty()
                ) {
                    item {
                        Text(
                            text = "Nothing here yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryColor,
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 12.dp
                            )
                        )
                    }
                }
                itemsIndexed(
                    visibleQueueIndices,
                    key = { _, index ->
                        "queue-$index-${state.queueItems[index].hashCode()}"
                    }
                ) { _, index ->
                    val name = state.queueItems[index]
                    val current = queueRowIsCurrent(index, state.currentQueueIndex)
                    val (rowTitle, rowArtist) = if (current) {
                        state.title to state.artist
                    } else {
                        queueRowTitleArtist(name)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (current) {
                                    state.accent.copy(alpha = 0.22f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable(enabled = queueRowTapStartsSong(locked)) {
                                actions.onSelectQueueItem(index)
                                onPicked()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag(
                                if (current) "queue-row-current"
                                else "queue-row-$index"
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    contentColor.copy(alpha = 0.10f)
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
                                    imageVector = Icons.Filled.MusicNote,
                                    contentDescription = null,
                                    tint = secondaryColor,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            if (current) {
                                // Equalizer overlay on the artwork.
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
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
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(
                                        fontWeight = if (current) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        }
                                    ),
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rowArtist.isNotBlank()) {
                                Text(
                                    text = rowArtist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = secondaryColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (current) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = "Now playing",
                                tint = state.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                if (state.queueItems.isEmpty()) {
                    item {
                        Text(
                            text = "—",
                            color = secondaryColor,
                            modifier = Modifier.padding(
                                horizontal = 24.dp, vertical = 12.dp
                            )
                        )
                    }
                }
            }
            DesktopVerticalScrollbar(
                state = queueListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
            // Free scroll while playing: when the current row leaves
            // the viewport the pill returns to it; it never yanks the
            // list back on its own.
            val visible = queueListState.layoutInfo.visibleItemsInfo
            if (queueFilter != QueueFilter.ALL ||
                queueNowPlayingPillVisible(
                    currentIndex = state.currentQueueIndex,
                    firstVisibleIndex = visible.firstOrNull()?.index ?: 0,
                    lastVisibleIndex = visible.lastOrNull()?.index ?: -1
                )
            ) {
                Surface(
                    onClick = {
                        queueFilter = QueueFilter.ALL
                        scope.launch {
                            queueListState.animateScrollToItem(
                                state.currentQueueIndex
                            )
                        }
                    },
                    shape = RoundedCornerShape(50),
                    color = state.accent,
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .testTag("queue-now-playing-pill")
                ) {
                    Text(
                        text = "Now Playing",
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
 * vc265 speed rules: title marquee is an infinite animation, so it
 * runs only while playing. Paused, the title sits still (ellipsised)
 * and draws nothing; hidden surfaces are not composed at all.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.playerMarquee(playing: Boolean): Modifier =
    if (playing) this.basicMarquee() else this

/** Three equalizer bars, animated while playing, still when paused. */
@Composable
internal fun QueueEqualizer(playing: Boolean, color: Color) {
    val heights = listOf(0.55f, 1f, 0.7f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(18.dp)
    ) {
        heights.forEachIndexed { index, base ->
            val animated = if (playing) {
                val transition = androidx.compose.animation.core
                    .rememberInfiniteTransition(label = "eq$index")
                transition.animateFloat(
                    initialValue = 0.35f,
                    targetValue = base,
                    animationSpec = androidx.compose.animation.core
                        .infiniteRepeatable(
                            animation = tween(420 + index * 130),
                            repeatMode = androidx.compose.animation.core
                                .RepeatMode.Reverse
                        ),
                    label = "eqBar$index"
                ).value
            } else {
                base
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(animated.coerceIn(0.15f, 1f))
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}
