package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay

/**
 * vc235 Arc Player themes — shared Arc bottom sheets (timer, speed, queue,
 * equalizer, overflow rows), drawn from the Arc blueprint
 * (hidden_files/arc-player-rea/ARC_PLAYER_BLUEPRINT.md): #202020-class sheet
 * surface, 28dp top corners, 32x4 drag handle, accent-blue selected states,
 * 56dp rows. Surfaces/content come from [PlayerTokens] so the existing
 * Dark/Light/glass player themes compose over the Arc layouts unchanged;
 * only the Arc accent blue is fixed identity colour.
 */
internal val ArcAccent = Color(0xFF4C8CF5)

/**
 * vc237 sheet-ink source fix: sheet container and sheet ink are paired
 * here, from the player form alone. [PlayerTokens.sheetContainer] comes
 * from the app colour scheme while [PlayerTokens.content] comes from the
 * player theme, so a dark player theme over a light app scheme produced
 * white text on a white sheet (and the mirror in light). Every Arc sheet
 * normalises through this first, so container, content and secondary can
 * never disagree again, in Dark, Light or glass.
 */
internal fun arcSheetTokens(tokens: PlayerTokens): PlayerTokens {
    val ink = if (tokens.lightForm) Color.Black else Color.White
    return tokens.copy(
        sheetContainer = if (tokens.lightForm) Color(0xFFF4F4F8) else Color(0xFF202020),
        content = ink,
        secondary = ink.copy(alpha = 0.78f),
        border = ink.copy(alpha = 0.24f)
    )
}

/** Accent that reads as text on the paired sheet surface (blue on light
 *  needs the darker step; the Arc blue itself only reaches ~3.2:1 there). */
internal fun arcSheetAccent(tokens: PlayerTokens): Color =
    if (tokens.lightForm) Color(0xFF1D5FD1) else ArcAccent

/**
 * vc237: shared Arc sheet slider — 20dp round thumb, 4dp track, the same
 * geometry as the Arc audio/video seek bars. The speed, equalizer and
 * overflow-volume sliders used the default Material slider (vertical-bar
 * thumb, thick track) in Pranto's vc236 screenshots; every Arc sheet
 * slider now goes through here so they cannot drift apart again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArcSheetSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    inactive: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        enabled = enabled,
        colors = SliderDefaults.colors(
            thumbColor = accent,
            activeTrackColor = accent,
            inactiveTrackColor = inactive,
            disabledThumbColor = inactive,
            disabledActiveTrackColor = inactive,
            disabledInactiveTrackColor = inactive.copy(alpha = 0.6f)
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (enabled) accent else inactive)
            )
        },
        track = { sliderState ->
            val fraction = if (
                sliderState.valueRange.endInclusive > sliderState.valueRange.start
            ) {
                ((sliderState.value - sliderState.valueRange.start) /
                    (sliderState.valueRange.endInclusive -
                        sliderState.valueRange.start)).coerceIn(0f, 1f)
            } else {
                0f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(inactive)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (enabled) accent else inactive)
                )
            }
        },
        modifier = modifier
    )
}

internal const val ARC_VOLUME_ROW_TAG = "arc-volume-row"

/**
 * vc257: Arc's visible volume row — the portrait AND landscape
 * stacks and the queue/lyrics sheet headers all render this one row
 * (live [ArcSheetSlider] geometry, 44dp touch row, percent readout
 * in a fixed-width slot), writing the same `state.volume` /
 * `actions.onSetVolume` as the overflow sheet's slider, so surface
 * and sheet can never disagree. Colours are the caller's tokens
 * (player chrome ink on the surface, sheet ink in a sheet). The
 * landscape stack passes a 40dp [height] (still a full touch row)
 * so its whole control stack fits a 360dp-tall landscape window
 * without the pill clipping below the fold.
 */
@Composable
internal fun ArcVolumeRow(
    volume: Float,
    onSetVolume: (Float) -> Unit,
    accent: Color,
    content: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .testTag(ARC_VOLUME_ROW_TAG),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (volumeIsMuted(volume)) {
                Icons.AutoMirrored.Filled.VolumeOff
            } else {
                Icons.AutoMirrored.Filled.VolumeDown
            },
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(20.dp)
        )
        ArcSheetSlider(
            value = volume.coerceIn(0f, 1f),
            onValueChange = { onSetVolume(it.coerceIn(0f, 1f)) },
            valueRange = 0f..1f,
            accent = accent,
            inactive = secondary.copy(alpha = 0.35f),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .semantics { contentDescription = "Volume" }
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = volumePercentLabel(volume),
            fontSize = 13.sp,
            color = content,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(40.dp)
        )
    }
}

internal const val ARC_TIMER_SHEET_TAG = "arc-timer-sheet"
internal const val ARC_SPEED_SHEET_TAG = "arc-speed-sheet"
internal const val ARC_QUEUE_SHEET_TAG = "arc-queue-sheet"
internal const val ARC_EQ_SHEET_TAG = "arc-eq-sheet"

internal fun formatArcTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/**
 * vc238 item 11 — Arc sheet geometry. Pranto's landscape window is
 * 806x360 dp: the overflow sheet's 8 rows x 56 dp (~482 dp with
 * padding) had no scroll anywhere in the scaffold, so Lyrics /
 * Background / volume clipped and overlapped (the blue volume slider
 * drawn over the Lyrics text), inside a full-width white slab whose
 * content column was only half of it (fillMaxWidth(0.5f) centred in
 * an unconstrained sheet). The Lyrics body was a fixed 480 dp in a
 * 360 dp-tall window.
 *
 * The scaffold now caps the SHEET itself in landscape
 * ([arcSheetMaxWidthDp], centred by ModalBottomSheet's own
 * sheetMaxWidth), the content column always fills the sheet, the
 * column height is capped so the drag handle stays on screen, and a
 * sheet whose body has no scroll of its own opts into
 * [ArcSheetScaffold]'s scrollable body under its pinned title/header.
 * Sheets that already scroll internally (Timer, Equalizer, Queue,
 * Subtitle/Audio track lists) keep their own scroll and never get a
 * second one — nested same-axis scroll is a measure-time crash.
 * Portrait numbers are the pre-vc238 ones. Rows are never compacted;
 * scroll is the fix.
 */
internal fun arcSheetMaxWidthDp(isLandscape: Boolean): Int? =
    if (isLandscape) 420 else null

/** Scrollable-body height cap: handle + pinned title/header + body +
 *  bottom padding stays inside the window at any height. */
internal fun arcSheetBodyMaxHeightDp(screenHeightDp: Int): Int =
    (screenHeightDp - 96).coerceAtLeast(96)

/** Whole-column height cap: the drag handle (~18 dp) stays visible. */
internal fun arcSheetColumnMaxHeightDp(screenHeightDp: Int): Int =
    (screenHeightDp - 24).coerceAtLeast(120)

/** Lyrics body: the portrait 480 dp, or what the landscape window
 *  actually holds under the pinned title. */
internal fun arcLyricsSheetHeightDp(screenHeightDp: Int): Int =
    minOf(480, screenHeightDp - 120).coerceAtLeast(120)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArcSheetScaffold(
    tokens: PlayerTokens,
    title: String?,
    onDismiss: () -> Unit,
    testTag: String? = null,
    /**
     * vc238 item 11: true when the body has no scroll of its own
     * (overflow rows, Speed) — the scaffold scrolls it under the
     * pinned title/header with a height cap. False for bodies that
     * scroll internally (Timer/EQ/Queue/track lists/Lyrics): wrapping
     * those in a second vertical scroll crashes at measure time.
     */
    bodyScrollable: Boolean = false,
    /** Pinned above the body, under the title (the overflow sheet's
     *  track-title row). Never scrolls away. */
    header: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val tokens = arcSheetTokens(tokens)
    val configuration = LocalConfiguration.current
    val isLandscape =
        configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // vc238 item 11: cap the sheet itself in landscape (420 dp,
        // centred by the sheet's own alignment) instead of a
        // full-width slab with a half-width column inside it.
        // Portrait keeps the Material default exactly as before.
        sheetMaxWidth = arcSheetMaxWidthDp(isLandscape)?.dp
            ?: BottomSheetDefaults.SheetMaxWidth,
        containerColor = tokens.sheetContainer,
        contentColor = tokens.content,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(tokens.secondary.copy(alpha = 0.5f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = arcSheetColumnMaxHeightDp(configuration.screenHeightDp).dp)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .padding(bottom = 16.dp)
        ) {
            if (title != null) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    color = tokens.secondary,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("arc-sheet-title")
                        .padding(start = 27.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                )
            }
            header?.invoke()
            if (bodyScrollable) {
                Column(
                    modifier = Modifier
                        .heightIn(
                            max = arcSheetBodyMaxHeightDp(
                                configuration.screenHeightDp
                            ).dp
                        )
                        .verticalScroll(rememberScrollState())
                        .testTag(ARC_SHEET_SCROLL_TAG)
                ) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}

internal const val ARC_SHEET_SCROLL_TAG = "arc-sheet-scroll"

@Composable
internal fun ArcSheetRow(
    tokens: PlayerTokens,
    icon: ImageVector?,
    label: String,
    onClick: () -> Unit,
    labelColor: Color? = null,
    iconTint: Color? = null,
    testTag: String? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val tokens = arcSheetTokens(tokens)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 27.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint ?: tokens.content, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(20.dp))
        }
        Text(
            text = label,
            fontSize = 16.sp,
            color = labelColor ?: tokens.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/** Arc timer sheet: Turn off / 5 / 10 / 15 / 30 / 60 / 90 / 120 / end. */
@Composable
internal fun ArcTimerSheet(
    tokens: PlayerTokens,
    deadlineMs: Long,
    endOfTrackSelected: Boolean,
    endLabel: String,
    onPickMinutes: (Int) -> Unit,
    onPickEndOfTrack: () -> Unit,
    onTurnOff: () -> Unit,
    onDismiss: () -> Unit,
    // vc238 item 10: the preset last armed (session-remembered), so its
    // radio stays selected while the timer runs. 0 = none/custom.
    armedPresetMinutes: Int = 0,
    /** vc257: live volume for the pinned header row; null = no
     * row (callers that do not wire volume keep the old sheet). */
    volume: Float? = null,
    onSetVolume: ((Float) -> Unit)? = null
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    val presets = listOf(5, 10, 15, 30, 60, 90, 120)
    val remainingText = rememberSleepRemainingText(deadlineMs)
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf(false) }
    // vc257: volume stays reachable while this modal sheet
    // covers the player's slider — pinned header row, same
    // state/write path as the surface row.
    val volumeHeader: @Composable (() -> Unit)? =
        volume?.let { wiredVolume ->
            onSetVolume?.let { wiredSetter ->
                {
                    ArcVolumeRow(
                        volume = wiredVolume,
                        onSetVolume = wiredSetter,
                        accent = accent,
                        content = tokens.content,
                        secondary = tokens.secondary,
                        modifier = Modifier.padding(start = 27.dp, end = 16.dp)
                    )
                }
            }
        }
    ArcSheetScaffold(
        tokens, "Timer", onDismiss, ARC_TIMER_SHEET_TAG,
        header = volumeHeader
    ) {
        if (remainingText != null) {
            Text(
                text = "Time remaining: $remainingText",
                fontSize = 14.sp,
                color = accent,
                modifier = Modifier.padding(start = 27.dp, bottom = 4.dp)
            )
        }
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            ArcRadioRow(tokens, "Turn off", selected = deadlineMs <= 0L && !endOfTrackSelected) {
                onTurnOff(); onDismiss()
            }
            presets.forEach { minutes ->
                val label = when (minutes) {
                    60 -> "1 hour"
                    else -> "$minutes minutes"
                }
                ArcRadioRow(
                    tokens, label,
                    selected = arcTimerPresetSelected(
                        minutes, armedPresetMinutes, deadlineMs, endOfTrackSelected
                    )
                ) {
                    onPickMinutes(minutes); onDismiss()
                }
            }
            // vc238 item 10: custom minutes, validated by the stock
            // parser (parseSleepTimerMinutes) with a shown error.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 27.dp, vertical = 4.dp)
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it; customError = false },
                    label = { Text("Custom minutes (1 to $MAX_SLEEP_TIMER_MINUTES)") },
                    colors = playerTextFieldColors(tokens.content, tokens.secondary),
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
                            onPickMinutes(parsed); onDismiss()
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp)
                ) { Text("Apply", color = accent) }
            }
            if (customError) {
                Text(
                    text = "Enter a whole number of minutes, 1 to $MAX_SLEEP_TIMER_MINUTES",
                    fontSize = 12.sp,
                    color = Color(0xFFE57373),
                    modifier = Modifier.padding(horizontal = 27.dp)
                )
            }
            ArcRadioRow(tokens, endLabel, selected = endOfTrackSelected) {
                onPickEndOfTrack(); onDismiss()
            }
        }
    }
}

@Composable
private fun ArcRadioRow(
    tokens: PlayerTokens,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 27.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = accent,
                unselectedColor = tokens.secondary
            )
        )
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 16.sp, color = tokens.content)
    }
}

/** Arc speed sheet: value pill + custom edit, steppers, slider, chips. */
@Composable
internal fun ArcSpeedSheet(
    tokens: PlayerTokens,
    speed: Float,
    onSetSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
    /** vc257: live volume for the pinned header row; null = no
     * row (callers that do not wire volume keep the old sheet). */
    volume: Float? = null,
    onSetVolume: ((Float) -> Unit)? = null
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    var editing by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf(false) }
    val chips = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 3.5f, 4f)
    // vc238 item 11: no scroll of its own — with the custom-speed
    // editor open it outgrows a 360 dp landscape window, so the
    // scaffold scrolls the body under the pinned title.
    // vc257: volume stays reachable while this modal sheet
    // covers the player's slider — pinned header row, same
    // state/write path as the surface row.
    val volumeHeader: @Composable (() -> Unit)? =
        volume?.let { wiredVolume ->
            onSetVolume?.let { wiredSetter ->
                {
                    ArcVolumeRow(
                        volume = wiredVolume,
                        onSetVolume = wiredSetter,
                        accent = accent,
                        content = tokens.content,
                        secondary = tokens.secondary,
                        modifier = Modifier.padding(start = 27.dp, end = 16.dp)
                    )
                }
            }
        }
    ArcSheetScaffold(
        tokens, "Speed", onDismiss, ARC_SPEED_SHEET_TAG,
        bodyScrollable = true,
        header = volumeHeader
    ) {
        Column(modifier = Modifier.padding(horizontal = 27.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ArcStepperButton(tokens, Icons.Filled.Remove, "Slower") {
                    onSetSpeed(steppedArcSpeed(speed, -1))
                }
                Row(
                    modifier = Modifier
                        .width(140.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(tokens.content.copy(alpha = 0.10f))
                        .clickable { editing = true; customText = speedLabel(speed).removeSuffix("x") },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "${speedLabel(speed).removeSuffix("x")} x",
                        fontSize = 20.sp,
                        color = tokens.content
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Filled.Edit, contentDescription = "Custom speed",
                        tint = tokens.content, modifier = Modifier.size(20.dp))
                }
                ArcStepperButton(tokens, Icons.Filled.Add, "Faster") {
                    onSetSpeed(steppedArcSpeed(speed, +1))
                }
            }
            if (editing) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it; customError = false },
                        label = { Text("Custom (0.25–4)") },
                        colors = playerTextFieldColors(tokens.content, tokens.secondary),
                        isError = customError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        // parseCustomSpeed range-validates: out-of-range
                        // is the shown error, never a silent clamp.
                        val parsed = parseCustomSpeed(customText)
                        if (parsed == null) customError = true
                        else {
                            onSetSpeed(parsed)
                            editing = false
                        }
                    }) { Text("Apply", color = accent) }
                }
                if (customError) {
                    Text(
                        "Enter a number between 0.25 and 4",
                        fontSize = 12.sp,
                        color = Color(0xFFE57373)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("0.25x", fontSize = 13.sp, color = tokens.secondary)
                ArcSheetSlider(
                    value = speed.coerceIn(0.25f, 4f),
                    onValueChange = { onSetSpeed((it * 20).roundToInt() / 20f) },
                    valueRange = 0.25f..4f,
                    accent = accent,
                    inactive = tokens.secondary.copy(alpha = 0.4f),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                Text("4x", fontSize = 13.sp, color = tokens.secondary)
            }
            Spacer(Modifier.height(6.dp))
            chips.chunked(4).forEach { rowChips ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowChips.forEach { chip ->
                        val selected = speed == chip
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (selected) accent.copy(alpha = 0.25f)
                                    else tokens.content.copy(alpha = 0.10f)
                                )
                                .clickable { onSetSpeed(chip) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = speedLabel(chip),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (selected) accent else tokens.content
                                )
                                if (chip == 1f) {
                                    Text("Normal", fontSize = 8.sp, color = tokens.secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArcStepperButton(
    tokens: PlayerTokens,
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    val tokens = arcSheetTokens(tokens)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(tokens.content.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tokens.content)
    }
}

/** Arc playing-queue sheet: repeat/shuffle header toggles, blue current. */
@Composable
internal fun ArcQueueSheet(
    tokens: PlayerTokens,
    items: List<String>,
    currentIndex: Int,
    shuffle: Boolean,
    repeatAll: Boolean,
    durationsMs: List<Long> = emptyList(),
    onToggleShuffle: () -> Unit,
    onToggleRepeatAll: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    /**
     * vc257: live volume for the sheet header row (the sheet covers
     * the player's slider while open). Null = no row (callers that
     * do not wire volume keep the exact previous sheet).
     */
    volume: Float? = null,
    onSetVolume: ((Float) -> Unit)? = null,
    /** vc265: Autoplay toggle in the queue header (audio route). */
    autoplay: Boolean? = null,
    onAutoplayChange: ((Boolean) -> Unit)? = null,
    isPlaying: Boolean = false
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    ArcSheetScaffold(tokens, null, onDismiss, ARC_QUEUE_SHEET_TAG) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 27.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Playing queue",
                fontSize = 18.sp,
                color = tokens.secondary,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onToggleRepeatAll) {
                Icon(
                    Icons.Filled.Repeat, contentDescription = "Repeat",
                    tint = if (repeatAll) accent else tokens.content
                )
            }
            // vc238 item 10: shuffle with 0/1 items can do nothing —
            // no dead toggle is shown for it.
            if (arcShuffleCapable(items.size)) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Filled.Shuffle, contentDescription = "Shuffle",
                        tint = if (shuffle) accent else tokens.content
                    )
                }
            }
        }
        // vc265: lock + Autoplay in the queue header.
        var queueLocked by remember { mutableStateOf(false) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 27.dp, end = 12.dp)
        ) {
            IconButton(onClick = { queueLocked = !queueLocked }) {
                Icon(
                    imageVector = if (queueLocked) {
                        Icons.Filled.Lock
                    } else {
                        Icons.Filled.LockOpen
                    },
                    contentDescription = if (queueLocked) {
                        "Queue locked. Tap to unlock"
                    } else {
                        "Lock queue"
                    },
                    tint = if (queueLocked) accent else tokens.content
                )
            }
            if (autoplay != null && onAutoplayChange != null) {
                Text(
                    text = "Autoplay",
                    fontSize = 15.sp,
                    color = tokens.content,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = autoplay,
                    onCheckedChange = onAutoplayChange
                )
            }
        }
        // vc257: volume stays reachable while the queue sheet covers
        // the player's slider — pinned under the header, above the
        // scrolling list, same state as the surface row.
        if (volume != null && onSetVolume != null) {
            ArcVolumeRow(
                volume = volume,
                onSetVolume = onSetVolume,
                accent = accent,
                content = tokens.content,
                secondary = tokens.secondary,
                modifier = Modifier.padding(start = 27.dp, end = 16.dp)
            )
        }
        // vc240 item 14: open at the current track, not the top.
        val queueListState = rememberLazyListState(
            initialFirstVisibleItemIndex =
                queueSheetInitialIndex(currentIndex, items.size)
        )
        Box(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
        LazyColumn(
            state = queueListState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)
        ) {
            itemsIndexed(
                items,
                key = { index, name -> "queue-$index-${name.hashCode()}" }
            ) { index, name ->
                val current = queueRowIsCurrent(index, currentIndex)
                val (rowTitle, rowArtist) = queueRowTitleArtist(name)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (current) accent.copy(alpha = 0.20f)
                            else Color.Transparent
                        )
                        .height(70.dp)
                        .clickable(
                            enabled = queueRowTapStartsSong(queueLocked)
                        ) { onSelect(index); onDismiss() }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(tokens.content.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (current) {
                            QueueEqualizer(
                                playing = isPlaying,
                                color = accent
                            )
                        } else {
                            Icon(
                                Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = tokens.secondary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        // vc241: number pill bottom-left on the icon box;
                        // current marker (GraphicEq/accent) kept.
                        NumberPillOverlay(
                            number = index + 1,
                            kindLabel = null,
                            tileDp = 56f,
                            realThumbnail = true,
                            placeholderNumberOnly = false
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rowTitle,
                            fontSize = 16.sp,
                            fontWeight = if (current) {
                                androidx.compose.ui.text.font.FontWeight.Bold
                            } else {
                                androidx.compose.ui.text.font.FontWeight.Normal
                            },
                            color = tokens.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (rowArtist.isNotBlank()) {
                            Text(
                                text = rowArtist,
                                fontSize = 13.sp,
                                color = tokens.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val duration = durationsMs.getOrNull(index)
                        if (duration != null && duration > 0) {
                            Text(
                                formatArcTime(duration),
                                fontSize = 12.sp,
                                color = if (current) accent else tokens.secondary
                            )
                        }
                    }
                }
            }
        }
        // vc258: draggable scrollbar on the Arc queue list.
        DesktopVerticalScrollbar(
            state = queueListState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
        )
        }
    }
}

/** vc238 item 10: Arc Favorites sheet — favourites is the one real
 * collection; the old add-to-playlist label promised playlists that
 * do not exist. Callers hide the entry entirely when incapable. */
@Composable
internal fun ArcAddToPlaylistSheet(
    tokens: PlayerTokens,
    isFavourite: Boolean?,
    onToggleFavourite: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** vc257: live volume for the pinned header row; null = no
     * row (callers that do not wire volume keep the old sheet). */
    volume: Float? = null,
    onSetVolume: ((Float) -> Unit)? = null
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    // vc257: volume stays reachable while this modal sheet
    // covers the player's slider — pinned header row, same
    // state/write path as the surface row.
    val volumeHeader: @Composable (() -> Unit)? =
        volume?.let { wiredVolume ->
            onSetVolume?.let { wiredSetter ->
                {
                    ArcVolumeRow(
                        volume = wiredVolume,
                        onSetVolume = wiredSetter,
                        accent = accent,
                        content = tokens.content,
                        secondary = tokens.secondary,
                        modifier = Modifier.padding(start = 27.dp, end = 16.dp)
                    )
                }
            }
        }
    ArcSheetScaffold(
        tokens, "Favorites", onDismiss,
        header = volumeHeader
    ) {
        if (onToggleFavourite != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clickable { onToggleFavourite(); onDismiss() }
                    .padding(horizontal = 27.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tokens.content.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isFavourite == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isFavourite == true) accent else tokens.secondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Favorites", fontSize = 16.sp, color = tokens.content)
                    Text(
                        if (isFavourite == true) {
                            "Added — tap to remove from Favorites"
                        } else {
                            "Tap to add to Favorites"
                        },
                        fontSize = 13.sp, color = tokens.secondary
                    )
                }
                if (isFavourite == true) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
                }
            }
        } else {
            Text(
                "Favourites are available from the file list for this route.",
                fontSize = 14.sp, color = tokens.secondary,
                modifier = Modifier.padding(horizontal = 27.dp, vertical = 12.dp)
            )
        }
    }
}

/**
 * Arc equalizer sheet. All platform effect work lives in
 * [ArcEqualizerController] (ArcEqualizer.kt), which never throws: this
 * sheet only renders the snapshot it returns, so opening it can never
 * crash the app — on a device that refuses the effects it shows the
 * unavailable message instead. The preset list is part of the sheet's
 * one scrolling column; the old nested vertically-scrolling preset row
 * crashed at measure time on any device reporting presets (vc236).
 */
@Composable
internal fun ArcEqualizerSheet(
    tokens: PlayerTokens,
    audioSessionId: Int,
    onDismiss: () -> Unit,
    /** vc257: live volume for the pinned header row; null = no
     * row (callers that do not wire volume keep the old sheet). */
    volume: Float? = null,
    onSetVolume: ((Float) -> Unit)? = null
) {
    val tokens = arcSheetTokens(tokens)
    val accent = arcSheetAccent(tokens)
    var snapshot by remember(audioSessionId) {
        mutableStateOf(
            runCatching { ArcEqualizer.attach(audioSessionId) }.getOrElse {
                ArcEqualizerSnapshot.unavailable(
                    ArcEqualizerUnavailable.EFFECT_FAILED
                )
            }
        )
    }
    // vc257: volume stays reachable while this modal sheet
    // covers the player's slider — pinned header row, same
    // state/write path as the surface row.
    val volumeHeader: @Composable (() -> Unit)? =
        volume?.let { wiredVolume ->
            onSetVolume?.let { wiredSetter ->
                {
                    ArcVolumeRow(
                        volume = wiredVolume,
                        onSetVolume = wiredSetter,
                        accent = accent,
                        content = tokens.content,
                        secondary = tokens.secondary,
                        modifier = Modifier.padding(start = 27.dp, end = 16.dp)
                    )
                }
            }
        }
    ArcSheetScaffold(
        tokens, "Equalizer", onDismiss, ARC_EQ_SHEET_TAG,
        header = volumeHeader
    ) {
        if (!snapshot.available) {
            Text(
                text = if (snapshot.unavailable ==
                    ArcEqualizerUnavailable.NO_SESSION
                ) {
                    "Equalizer is not available for this playback session yet. " +
                        "Start playback, then open it again."
                } else {
                    "Equalizer is not available on this device."
                },
                fontSize = 14.sp, color = tokens.secondary,
                modifier = Modifier.padding(horizontal = 27.dp, vertical = 12.dp)
            )
            return@ArcSheetScaffold
        }
        val minLevel = snapshot.minLevel.toFloat()
        val maxLevel = snapshot.maxLevel.toFloat()
        Column(
            modifier = Modifier
                .padding(horizontal = 27.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Equalizer", fontSize = 16.sp, color = tokens.content,
                    modifier = Modifier.weight(1f))
                Switch(
                    checked = snapshot.enabled,
                    onCheckedChange = { snapshot = ArcEqualizer.applyEnabled(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = accent)
                )
            }
            snapshot.bandLevels.forEachIndexed { band, level ->
                val freqHz = snapshot.bandFreqsHz.getOrElse(band) { 0 }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when {
                            freqHz >= 1000 -> "${freqHz / 1000}kHz"
                            freqHz > 0 -> "${freqHz}Hz"
                            else -> "Band ${band + 1}"
                        },
                        fontSize = 12.sp, color = tokens.secondary,
                        modifier = Modifier.width(52.dp)
                    )
                    ArcSheetSlider(
                        value = level.toFloat().coerceIn(minLevel, maxLevel),
                        onValueChange = {
                            snapshot = ArcEqualizer.setBand(
                                band, it.roundToInt().toShort()
                            )
                        },
                        valueRange = minLevel..maxLevel,
                        accent = accent,
                        inactive = tokens.secondary.copy(alpha = 0.4f),
                        enabled = snapshot.enabled,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${(level / 100f).roundToInt()}dB",
                        fontSize = 12.sp, color = tokens.secondary,
                        modifier = Modifier.width(44.dp)
                    )
                }
            }
            HorizontalDivider(color = tokens.secondary.copy(alpha = 0.25f))
            ArcStrengthRow(
                tokens = tokens,
                label = "Bass Boost",
                available = snapshot.bassAvailable,
                strength = snapshot.bassStrength,
                enabled = snapshot.enabled,
                onStrength = { snapshot = ArcEqualizer.setBass(it) }
            )
            ArcStrengthRow(
                tokens = tokens,
                label = "Virtualizer",
                available = snapshot.virtualizerAvailable,
                strength = snapshot.virtualizerStrength,
                enabled = snapshot.enabled,
                onStrength = { snapshot = ArcEqualizer.setVirtualizer(it) }
            )
            if (snapshot.presetNames.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Presets", fontSize = 14.sp, color = tokens.secondary)
                snapshot.presetNames.forEachIndexed { preset, name ->
                    Text(
                        text = name,
                        fontSize = 14.sp,
                        // vc238 item 10: presets are disabled while the
                        // equalizer is off — tapping one must not pretend
                        // to change a sound that is not being processed.
                        color = when {
                            !snapshot.enabled -> tokens.secondary.copy(alpha = 0.5f)
                            snapshot.presetIndex == preset -> accent
                            else -> tokens.content
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = snapshot.enabled) {
                                snapshot = ArcEqualizer.applyPreset(preset)
                            }
                            .padding(vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * One Bass Boost / Virtualizer row. When that effect failed on this
 * device the slider is disabled and labelled, never left pretending.
 */
@Composable
private fun ArcStrengthRow(
    tokens: PlayerTokens,
    label: String,
    available: Boolean,
    strength: Short,
    enabled: Boolean,
    onStrength: (Short) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (available) label else "$label (not available)",
            fontSize = 14.sp,
            color = if (available) tokens.content else tokens.secondary,
            modifier = Modifier.width(92.dp)
        )
        ArcSheetSlider(
            value = strength.toFloat().coerceIn(0f, 1000f),
            onValueChange = { onStrength(it.roundToInt().toShort()) },
            valueRange = 0f..1000f,
            accent = arcSheetAccent(tokens),
            inactive = tokens.secondary.copy(alpha = 0.4f),
            enabled = enabled && available,
            modifier = Modifier.weight(1f)
        )
    }
}
