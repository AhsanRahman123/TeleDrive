package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.ARGB_BLACK
import com.drdisagree.teledrive.domain.model.ARGB_WHITE
import com.drdisagree.teledrive.domain.model.PlayerCustomColorsCodec
import com.drdisagree.teledrive.domain.model.PlayerTopRowButton
import com.drdisagree.teledrive.domain.model.PlayerTopRowCodec
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import com.drdisagree.teledrive.domain.model.ensureReadableArgb

/**
 * vc235 item 8: Settings -> Playback player customisation dialogs — the
 * top-row pin/reorder picker and the theme/per-button colour editor.
 * Both preview live over a pure white and a pure black scene, and every
 * colour pick passes the shared readable-glyph guard, so a custom colour
 * can never recreate the unreadable black-on-black trap (item 4).
 */

internal fun playerTopRowButtonLabel(button: PlayerTopRowButton): String = when (button) {
    PlayerTopRowButton.SPEED -> "Playback speed"
    PlayerTopRowButton.AUDIO_TRACK -> "Audio track"
    PlayerTopRowButton.SUBTITLES -> "Subtitles"
    PlayerTopRowButton.FIT -> "Fit / video scale"
    PlayerTopRowButton.SHUFFLE -> "Shuffle"
    PlayerTopRowButton.REPEAT_ALL -> "Repeat all"
    PlayerTopRowButton.REPEAT_ONE -> "Repeat one"
    PlayerTopRowButton.SLEEP_TIMER -> "Sleep timer"
    PlayerTopRowButton.PIP -> "Picture in picture"
    PlayerTopRowButton.LOCK -> "Lock controls"
    PlayerTopRowButton.MORE -> "More controls"
    PlayerTopRowButton.VIDEO_SCALE -> "Video scale preset"
    PlayerTopRowButton.VOLUME_BRIGHTNESS -> "Volume and brightness"
    PlayerTopRowButton.SEEK_INTERVAL -> "Double-tap seek interval"
    PlayerTopRowButton.BACKGROUND -> "Background playback"
    PlayerTopRowButton.QUEUE -> "Preview queue"
    PlayerTopRowButton.ROTATION -> "Screen rotation"
}

@Composable
internal fun PlayerTopRowPickerDialog(
    stored: String,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pinned = PlayerTopRowCodec.parse(stored)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Player top row buttons") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Pinned buttons show on the video player's top row, " +
                        "in this order. Everything stays in More controls too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                // Live preview over white and black scenes.
                listOf(Color.White, Color.Black).forEach { scene ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(scene)
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (pinned.isEmpty()) {
                            Text(
                                text = "No buttons pinned",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (scene == Color.White) Color.Black else Color.White
                            )
                        }
                        pinned.forEach { button ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = playerTopRowButtonLabel(button),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    text = "Pinned",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                pinned.forEachIndexed { index, button ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = playerTopRowButtonLabel(button),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = {
                                onChange(
                                    PlayerTopRowCodec.serialize(
                                        PlayerTopRowCodec.move(pinned, button, -1)
                                    )
                                )
                            },
                            enabled = index > 0
                        ) { Text("Up") }
                        TextButton(
                            onClick = {
                                onChange(
                                    PlayerTopRowCodec.serialize(
                                        PlayerTopRowCodec.move(pinned, button, +1)
                                    )
                                )
                            },
                            enabled = index < pinned.lastIndex
                        ) { Text("Down") }
                        Switch(
                            checked = true,
                            onCheckedChange = {
                                onChange(
                                    PlayerTopRowCodec.serialize(
                                        PlayerTopRowCodec.toggle(pinned, button)
                                    )
                                )
                            }
                        )
                    }
                }
                val unpinned = PlayerTopRowButton.entries.filter { it !in pinned }
                if (unpinned.isNotEmpty()) {
                    Text(
                        text = "Not pinned",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                    unpinned.forEach { button ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = playerTopRowButtonLabel(button),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Switch(
                                checked = false,
                                onCheckedChange = {
                                    onChange(
                                        PlayerTopRowCodec.serialize(
                                            PlayerTopRowCodec.toggle(pinned, button)
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
                TextButton(
                    onClick = {
                        onChange(PlayerTopRowCodec.serialize(PlayerTopRowCodec.DEFAULT))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Reset to default row") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

private val PLAYER_COLOR_PRESETS: List<Long> = listOf(
    0xFF6750A4L, 0xFF1E7A46L, 0xFF1565C0L, 0xFFB3261EL, 0xFFF57C00L,
    0xFF00838FL, 0xFF6A1B9AL, 0xFFAD1457L, 0xFF2E7D32L, 0xFF37474FL,
    ARGB_BLACK, ARGB_WHITE, 0xFF212121L, 0xFFF5F5F5L, 0xFFFFD54FL, 0xFF4FC3F7L
)

private fun argbColor(argb: Long): Color = Color(argb.toInt())

@Composable
internal fun PlayerColorsDialog(
    stored: String,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PlayerCustomColorsCodec.parse(stored)
    var lightForm by remember { mutableStateOf(false) }
    var selectedButton by remember { mutableStateOf<PlayerTopRowButton?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Player colours") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { lightForm = false }) {
                        Text(if (!lightForm) "▶ Dark player" else "Dark player")
                    }
                    TextButton(onClick = { lightForm = true }) {
                        Text(if (lightForm) "▶ Light player" else "Light player")
                    }
                }
                PlayerColorsPreview(colors = colors, lightForm = lightForm)
                Spacer(Modifier.height(8.dp))
                val roles = listOf(
                    "accent" to "Accent (active states)",
                    "surface" to "Control surface / disc",
                    "icon" to "Icon colour",
                    "seekTrack" to "Seek track",
                    "seekThumb" to "Seek thumb"
                )
                roles.forEach { (role, label) ->
                    val key = PlayerCustomColorsCodec.themeKey(lightForm, role)
                    ColorRoleEditor(
                        label = label,
                        current = colors[key],
                        onPick = { argb ->
                            onChange(PlayerCustomColorsCodec.withValue(stored, key, argb))
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Per-button colours",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Pick a button, then set its disc and active colours. " +
                        "Reset returns it to the theme colours.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PlayerTopRowButton.entries.forEach { button ->
                        val selected = button == selectedButton
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    }
                                )
                                .clickable { selectedButton = if (selected) null else button }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = playerTopRowButtonLabel(button),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
                selectedButton?.let { button ->
                    val discKey = PlayerCustomColorsCodec.buttonKey(button, active = false)
                    val activeKey = PlayerCustomColorsCodec.buttonKey(button, active = true)
                    ColorRoleEditor(
                        label = "${playerTopRowButtonLabel(button)} disc",
                        current = colors[discKey],
                        onPick = { argb ->
                            onChange(PlayerCustomColorsCodec.withValue(stored, discKey, argb))
                        }
                    )
                    ColorRoleEditor(
                        label = "${playerTopRowButtonLabel(button)} active",
                        current = colors[activeKey],
                        onPick = { argb ->
                            onChange(PlayerCustomColorsCodec.withValue(stored, activeKey, argb))
                        }
                    )
                }
                TextButton(
                    onClick = { onChange("") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Reset all player colours") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

/** White/black scene preview of the guarded result: surface disc, icon
 * glyph and accent active disc exactly as the player will draw them. */
@Composable
private fun PlayerColorsPreview(colors: Map<String, Long>, lightForm: Boolean) {
    val surface = colors[PlayerCustomColorsCodec.themeKey(lightForm, "surface")]
        ?: if (lightForm) 0xE6FFFFFFL else 0xB3212121L
    val icon = colors[PlayerCustomColorsCodec.themeKey(lightForm, "icon")]
        ?: if (lightForm) ARGB_BLACK else ARGB_WHITE
    val accent = colors[PlayerCustomColorsCodec.themeKey(lightForm, "accent")]
        ?: 0xFF6750A4L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(ARGB_WHITE, ARGB_BLACK).forEach { scene ->
            val discOnScene = compositeArgbOver(surface, scene)
            val glyph = ensureReadableArgb(icon, discOnScene)
            val onAccent = ensureReadableArgb(ARGB_WHITE, accent)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(argbColor(scene))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(argbColor(surface))
                        .border(
                            1.dp,
                            argbColor(glyph).copy(alpha = 0.55f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("▶", color = argbColor(glyph))
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(argbColor(accent)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("♪", color = argbColor(onAccent))
                }
                Text(
                    text = "1:23 / 4:56",
                    style = MaterialTheme.typography.labelMedium,
                    color = argbColor(glyph),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(argbColor(surface))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ColorRoleEditor(
    label: String,
    current: Long?,
    onPick: (Long?) -> Unit
) {
    var expanded by remember(label) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(current?.let { argbColor(it) } ?: Color.Transparent)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (current == null) {
                    Text("—", style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = current?.let {
                        "#" + (it and 0xFFFFFFL).toString(16).uppercase().padStart(6, '0')
                    } ?: "Theme default",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (expanded) "Close" else "Change",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (expanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PLAYER_COLOR_PRESETS.forEach { preset ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(argbColor(preset))
                            .border(
                                if (current == preset) 3.dp else 1.dp,
                                if (current == preset) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                CircleShape
                            )
                            .clickable { onPick(preset) }
                    )
                }
            }
            // Custom colour: RGB sliders, committed on release so the
            // preference store is not written on every tick.
            val base = current ?: 0xFF6750A4L
            var red by remember(label, current) {
                mutableStateOf(((base shr 16) and 0xFFL).toFloat())
            }
            var green by remember(label, current) {
                mutableStateOf(((base shr 8) and 0xFFL).toFloat())
            }
            var blue by remember(label, current) {
                mutableStateOf((base and 0xFFL).toFloat())
            }
            fun commit() {
                onPick(
                    0xFF000000L or
                        (red.toLong().coerceIn(0L, 255L) shl 16) or
                        (green.toLong().coerceIn(0L, 255L) shl 8) or
                        blue.toLong().coerceIn(0L, 255L)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            Color(
                                red = red.toInt().coerceIn(0, 255),
                                green = green.toInt().coerceIn(0, 255),
                                blue = blue.toInt().coerceIn(0, 255)
                            )
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Custom colour",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            listOf(
                "Red" to red,
                "Green" to green,
                "Blue" to blue
            ).forEach { (channel, value) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = channel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.width(52.dp)
                    )
                    Slider(
                        value = value,
                        onValueChange = { next ->
                            when (channel) {
                                "Red" -> red = next
                                "Green" -> green = next
                                else -> blue = next
                            }
                        },
                        onValueChangeFinished = { commit() },
                        valueRange = 0f..255f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = value.toInt().toString(),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.width(36.dp)
                    )
                }
            }
            if (current != null) {
                TextButton(onClick = { onPick(null) }) {
                    Text("Reset to theme default")
                }
            }
        }
    }
}
