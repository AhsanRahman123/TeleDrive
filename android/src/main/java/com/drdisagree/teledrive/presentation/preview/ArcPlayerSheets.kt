package com.drdisagree.teledrive.presentation.preview

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArcSheetScaffold(
    tokens: PlayerTokens,
    title: String?,
    onDismiss: () -> Unit,
    testTag: String? = null,
    content: @Composable () -> Unit
) {
    val isLandscape =
        LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
        // Arc landscape sheets are a centred ~45%-width column.
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .then(if (isLandscape) Modifier.fillMaxWidth(0.5f) else Modifier.fillMaxWidth())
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
                            .padding(start = 27.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                    )
                }
                content()
            }
        }
    }
}

@Composable
internal fun ArcSheetRow(
    tokens: PlayerTokens,
    icon: ImageVector?,
    label: String,
    onClick: () -> Unit,
    labelColor: Color = tokens.content,
    iconTint: Color = tokens.content,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 27.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(20.dp))
        }
        Text(
            text = label,
            fontSize = 16.sp,
            color = labelColor,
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
    onDismiss: () -> Unit
) {
    val presets = listOf(5, 10, 15, 30, 60, 90, 120)
    val remainingText = rememberSleepRemainingText(deadlineMs)
    // Which preset is armed is derived from the remaining time bucket the
    // user picked last; the sheet simply marks "on" via countdown text and
    // the end-of-track flag, exactly as much truth as the engine holds.
    ArcSheetScaffold(tokens, "Timer", onDismiss, ARC_TIMER_SHEET_TAG) {
        if (remainingText != null) {
            Text(
                text = "Time remaining: $remainingText",
                fontSize = 14.sp,
                color = ArcAccent,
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
                ArcRadioRow(tokens, label, selected = false) {
                    onPickMinutes(minutes); onDismiss()
                }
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
                selectedColor = ArcAccent,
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
    onDismiss: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf(false) }
    val chips = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 3.5f, 4f)
    ArcSheetScaffold(tokens, "Speed", onDismiss, ARC_SPEED_SHEET_TAG) {
        Column(modifier = Modifier.padding(horizontal = 27.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ArcStepperButton(tokens, Icons.Filled.Remove, "Slower") {
                    onSetSpeed((speed - 0.1f).coerceIn(0.25f, 4f))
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
                    onSetSpeed((speed + 0.1f).coerceIn(0.25f, 4f))
                }
            }
            if (editing) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it; customError = false },
                        label = { Text("Custom (0.25–4)") },
                        isError = customError,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val parsed = parseCustomSpeed(customText)
                        if (parsed == null) customError = true
                        else {
                            onSetSpeed(parsed.coerceIn(0.25f, 4f))
                            editing = false
                        }
                    }) { Text("Apply", color = ArcAccent) }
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
                Slider(
                    value = speed.coerceIn(0.25f, 4f),
                    onValueChange = { onSetSpeed((it * 20).roundToInt() / 20f) },
                    valueRange = 0.25f..4f,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcAccent,
                        activeTrackColor = ArcAccent,
                        inactiveTrackColor = tokens.secondary.copy(alpha = 0.4f)
                    ),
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
                                    if (selected) ArcAccent.copy(alpha = 0.25f)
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
                                    color = if (selected) ArcAccent else tokens.content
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
    showDragHandles: Boolean,
    durationsMs: List<Long> = emptyList(),
    onToggleShuffle: () -> Unit,
    onToggleRepeatAll: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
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
                    tint = if (repeatAll) ArcAccent else tokens.content
                )
            }
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Filled.Shuffle, contentDescription = "Shuffle",
                    tint = if (shuffle) ArcAccent else tokens.content
                )
            }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            itemsIndexed(items) { index, name ->
                val current = index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (showDragHandles) 64.dp else 70.dp)
                        .clickable { onSelect(index); onDismiss() }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (showDragHandles) 44.dp else 56.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(tokens.content.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (current) Icons.Filled.GraphicEq else Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = if (current) ArcAccent else tokens.secondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            fontSize = 16.sp,
                            color = if (current) ArcAccent else tokens.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val duration = durationsMs.getOrNull(index)
                        if (duration != null && duration > 0) {
                            Text(
                                formatArcTime(duration),
                                fontSize = 12.sp,
                                color = if (current) ArcAccent else tokens.secondary
                            )
                        }
                    }
                    if (showDragHandles) {
                        Icon(
                            Icons.Filled.DragHandle, contentDescription = null,
                            tint = tokens.secondary
                        )
                    }
                }
            }
        }
    }
}

/** Arc "Add to playlist" sheet — favourites is the one real collection. */
@Composable
internal fun ArcAddToPlaylistSheet(
    tokens: PlayerTokens,
    isFavourite: Boolean?,
    onToggleFavourite: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    ArcSheetScaffold(tokens, "Add to playlist", onDismiss) {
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
                        tint = if (isFavourite == true) ArcAccent else tokens.secondary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Favorites", fontSize = 16.sp, color = tokens.content)
                    Text(
                        if (isFavourite == true) "Added" else "Tap to add",
                        fontSize = 13.sp, color = tokens.secondary
                    )
                }
                if (isFavourite == true) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = ArcAccent)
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
 * Equalizer state + platform effects. One process-wide holder so the Arc
 * audio and video sheets drive the same settings; effects attach to the
 * live player's audio session and are released when the session changes.
 */
internal object ArcEqualizer {
    var enabled: Boolean = false
    var presetIndex: Int = -1
    var bandLevels: ShortArray = ShortArray(0)
    var bassStrength: Short = 0
    var virtualizerStrength: Short = 0

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var attachedSession: Int = 0

    /** Returns the live Equalizer for [sessionId], or null if unavailable. */
    fun attach(sessionId: Int): Equalizer? {
        if (sessionId == 0) return null
        if (attachedSession == sessionId && equalizer != null) return equalizer
        release()
        return try {
            val eq = Equalizer(0, sessionId)
            if (bandLevels.size != eq.numberOfBands.toInt()) {
                bandLevels = ShortArray(eq.numberOfBands.toInt()) { eq.getBandLevel(it.toShort()) }
            }
            bandLevels.forEachIndexed { band, level ->
                runCatching { eq.setBandLevel(band.toShort(), level) }
            }
            eq.enabled = enabled
            equalizer = eq
            bassBoost = runCatching {
                BassBoost(0, sessionId).apply {
                    setStrength(bassStrength); enabled = this@ArcEqualizer.enabled
                }
            }.getOrNull()
            virtualizer = runCatching {
                Virtualizer(0, sessionId).apply {
                    setStrength(virtualizerStrength); enabled = this@ArcEqualizer.enabled
                }
            }.getOrNull()
            attachedSession = sessionId
            eq
        } catch (e: Exception) {
            release()
            null
        }
    }

    fun applyEnabled(value: Boolean) {
        enabled = value
        runCatching { equalizer?.enabled = value }
        runCatching { bassBoost?.enabled = value }
        runCatching { virtualizer?.enabled = value }
    }

    fun setBand(band: Int, level: Short) {
        if (band in bandLevels.indices) bandLevels[band] = level
        runCatching { equalizer?.setBandLevel(band.toShort(), level) }
    }

    fun setBass(strength: Short) {
        bassStrength = strength
        runCatching { bassBoost?.setStrength(strength) }
    }

    fun setVirtualizer(strength: Short) {
        virtualizerStrength = strength
        runCatching { virtualizer?.setStrength(strength) }
    }

    fun applyPreset(eq: Equalizer, preset: Short) {
        presetIndex = preset.toInt()
        runCatching {
            eq.usePreset(preset)
            bandLevels = ShortArray(eq.numberOfBands.toInt()) { eq.getBandLevel(it.toShort()) }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null; bassBoost = null; virtualizer = null
        attachedSession = 0
    }
}

@Composable
internal fun ArcEqualizerSheet(
    tokens: PlayerTokens,
    audioSessionId: Int,
    onDismiss: () -> Unit
) {
    val eq = remember(audioSessionId) { ArcEqualizer.attach(audioSessionId) }
    var enabled by remember { mutableStateOf(ArcEqualizer.enabled) }
    var bass by remember { mutableFloatStateOf(ArcEqualizer.bassStrength.toFloat()) }
    var virt by remember { mutableFloatStateOf(ArcEqualizer.virtualizerStrength.toFloat()) }
    var refresh by remember { mutableIntStateOf(0) }
    ArcSheetScaffold(tokens, "Equalizer", onDismiss, ARC_EQ_SHEET_TAG) {
        if (eq == null) {
            Text(
                "Equalizer is not available for this playback session yet. " +
                    "Start playback, then open it again.",
                fontSize = 14.sp, color = tokens.secondary,
                modifier = Modifier.padding(horizontal = 27.dp, vertical = 12.dp)
            )
            return@ArcSheetScaffold
        }
        Column(
            modifier = Modifier
                .padding(horizontal = 27.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Equalizer", fontSize = 16.sp, color = tokens.content,
                    modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it; ArcEqualizer.applyEnabled(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = ArcAccent)
                )
            }
            val range = eq.bandLevelRange
            val minLevel = range[0].toFloat()
            val maxLevel = range[1].toFloat()
            // Re-read band levels when refresh changes (preset applied).
            val levels = remember(refresh, eq) { ArcEqualizer.bandLevels.copyOf() }
            for (band in 0 until eq.numberOfBands) {
                val freqHz = runCatching { eq.getCenterFreq(band.toShort()) / 1000 }.getOrDefault(0)
                var level by remember(band, refresh) {
                    mutableFloatStateOf(levels.getOrElse(band) { 0 }.toFloat())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (freqHz >= 1000) "${freqHz / 1000}kHz" else "${freqHz}Hz",
                        fontSize = 12.sp, color = tokens.secondary,
                        modifier = Modifier.width(52.dp)
                    )
                    Slider(
                        value = level,
                        onValueChange = {
                            level = it
                            ArcEqualizer.setBand(band, it.roundToInt().toShort())
                        },
                        valueRange = minLevel..maxLevel,
                        enabled = enabled,
                        colors = SliderDefaults.colors(
                            thumbColor = ArcAccent, activeTrackColor = ArcAccent,
                            inactiveTrackColor = tokens.secondary.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${(level / 100).roundToInt()}dB",
                        fontSize = 12.sp, color = tokens.secondary,
                        modifier = Modifier.width(44.dp)
                    )
                }
            }
            HorizontalDivider(color = tokens.secondary.copy(alpha = 0.25f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bass Boost", fontSize = 14.sp, color = tokens.content,
                    modifier = Modifier.width(92.dp))
                Slider(
                    value = bass,
                    onValueChange = { bass = it; ArcEqualizer.setBass(it.roundToInt().toShort()) },
                    valueRange = 0f..1000f, enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcAccent, activeTrackColor = ArcAccent,
                        inactiveTrackColor = tokens.secondary.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Virtualizer", fontSize = 14.sp, color = tokens.content,
                    modifier = Modifier.width(92.dp))
                Slider(
                    value = virt,
                    onValueChange = {
                        virt = it; ArcEqualizer.setVirtualizer(it.roundToInt().toShort())
                    },
                    valueRange = 0f..1000f, enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcAccent, activeTrackColor = ArcAccent,
                        inactiveTrackColor = tokens.secondary.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
            val presetCount = runCatching { eq.numberOfPresets.toInt() }.getOrDefault(0)
            if (presetCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text("Presets", fontSize = 14.sp, color = tokens.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(max = 120.dp)
                ) {
                    Column {
                        for (preset in 0 until presetCount) {
                            val name = runCatching { eq.getPresetName(preset.toShort()) }
                                .getOrDefault("Preset ${preset + 1}")
                            Text(
                                text = name,
                                fontSize = 14.sp,
                                color = if (ArcEqualizer.presetIndex == preset) ArcAccent
                                else tokens.content,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        ArcEqualizer.applyPreset(eq, preset.toShort())
                                        refresh++
                                    }
                                    .padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
