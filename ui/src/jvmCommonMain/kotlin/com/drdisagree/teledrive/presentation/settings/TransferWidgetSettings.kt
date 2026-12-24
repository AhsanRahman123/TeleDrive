package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.WidgetFaceTone
import com.drdisagree.teledrive.presentation.components.GroupedListScope
import com.drdisagree.teledrive.presentation.platform.TransferBubblePreference
import com.drdisagree.teledrive.presentation.transfers.WIDGET_PRESET_COLOURS
import com.drdisagree.teledrive.presentation.transfers.widgetAccentArgb
import com.drdisagree.teledrive.presentation.transfers.widgetFadeArgb
import com.drdisagree.teledrive.presentation.transfers.widgetHasFade
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Transfer-widget family settings (vc261): enable one, two or
 * all three widgets, and per-widget colours — sixteen presets,
 * own colour picker, two-colour fade, light/dark/auto face —
 * plus match-all. Choices apply live: the overlay collects the
 * store's flows, and the widgets floating over this Settings
 * screen are the ones being styled. No preview duplicate.
 */

private fun widgetKindName(kind: TransferWidgetKind): String = when (kind) {
    TransferWidgetKind.CLEAN_CARD -> "Clean Card"
    TransferWidgetKind.CAPSULE -> "Capsule"
    TransferWidgetKind.ISLAND -> "Pranto Island"
}

private fun widgetKindSubtitle(kind: TransferWidgetKind): String = when (kind) {
    TransferWidgetKind.CLEAN_CARD ->
        "Wide card with progress bar and counts"
    TransferWidgetKind.CAPSULE ->
        "Round pill with ring and percent, snaps to the edge"
    TransferWidgetKind.ISLAND ->
        "Top pill — quiet dot, speaks up when work moves"
}

private fun widgetColourSubtitle(spec: WidgetColourSpec): String {
    val base = if (spec.preset in 0..15) {
        WIDGET_PRESET_COLOURS[spec.preset].name
    } else {
        "Your own colour"
    }
    val fade = if (widgetHasFade(spec)) " · two-colour fade" else ""
    val tone = when (spec.tone) {
        WidgetFaceTone.AUTO -> ""
        WidgetFaceTone.LIGHT -> " · light face"
        WidgetFaceTone.DARK -> " · dark face"
    }
    return base + fade + tone
}

/** Family rows for the Appearance group. */
fun GroupedListScope.transferWidgetFamilyRows(
    preference: TransferBubblePreference
) {
    for (kind in TransferWidgetKind.entries) {
        add {
            val revision = preference.widgetFamilyRevision()
                ?.collectAsState()?.value ?: 0
            var enabled by remember(kind, revision) {
                mutableStateOf(kind in preference.enabledWidgetKinds())
            }
            SettingsSwitchRow(
                title = widgetKindName(kind),
                subtitle = widgetKindSubtitle(kind),
                checked = enabled,
                onChange = { value ->
                    enabled = value
                    preference.setWidgetKindEnabled(kind, value)
                }
            )
        }
        add {
            val revision = preference.widgetFamilyRevision()
                ?.collectAsState()?.value ?: 0
            var spec by remember(kind, revision) {
                mutableStateOf(preference.widgetColour(kind))
            }
            var showDialog by remember(kind) { mutableStateOf(false) }
            SettingsClickRow(
                title = "${widgetKindName(kind)} colour",
                subtitle = widgetColourSubtitle(spec),
                trailing = {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(widgetAccentArgb(spec)),
                                        Color(widgetFadeArgb(spec))
                                    )
                                )
                            )
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                CircleShape
                            )
                    )
                },
                onClick = { showDialog = true }
            )
            if (showDialog) {
                WidgetColourDialog(
                    kind = kind,
                    initial = spec,
                    onSpecChange = { next ->
                        spec = next
                        preference.setWidgetColour(kind, next)
                    },
                    onMatchAll = { next ->
                        spec = next
                        preference.setWidgetColourForAll(next)
                        showDialog = false
                    },
                    onDismiss = { showDialog = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WidgetColourDialog(
    kind: TransferWidgetKind,
    initial: WidgetColourSpec,
    onSpecChange: (WidgetColourSpec) -> Unit,
    onMatchAll: (WidgetColourSpec) -> Unit,
    onDismiss: () -> Unit
) {
    var spec by remember(kind) { mutableStateOf(initial) }
    var ownPickerForFade by remember(kind) { mutableStateOf<Boolean?>(null) }
    fun update(next: WidgetColourSpec) {
        spec = next
        onSpecChange(next)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${widgetKindName(kind)} colour") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live preview strip in the widget's own colours.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(widgetAccentArgb(spec)),
                                    Color(widgetFadeArgb(spec))
                                )
                            )
                        )
                )
                Text(
                    "Colour",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                PresetSwatches(
                    selectedPreset = spec.preset,
                    onPick = { preset ->
                        update(spec.copy(preset = preset, customArgb = 0))
                    }
                )
                TextButton(onClick = { ownPickerForFade = false }) {
                    Text(
                        if (spec.preset < 0) {
                            "Your own colour ✓ — change it"
                        } else {
                            "Your own colour…"
                        }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Two-colour fade",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "The colour fades into a second one",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = widgetHasFade(spec),
                        onCheckedChange = { on ->
                            update(
                                if (on) {
                                    // Default fade partner: pink,
                                    // unless the accent already is.
                                    val partner = if (
                                        widgetAccentArgb(spec) ==
                                        WIDGET_PRESET_COLOURS[10].argb
                                    ) {
                                        WIDGET_PRESET_COLOURS[9].argb
                                    } else {
                                        WIDGET_PRESET_COLOURS[10].argb
                                    }
                                    spec.copy(fadeArgb = partner)
                                } else {
                                    spec.copy(fadeArgb = 0)
                                }
                            )
                        }
                    )
                }
                if (widgetHasFade(spec)) {
                    PresetSwatches(
                        selectedPreset = WIDGET_PRESET_COLOURS
                            .indexOfFirst { it.argb == spec.fadeArgb },
                        onPick = { preset ->
                            update(
                                spec.copy(
                                    fadeArgb = WIDGET_PRESET_COLOURS[preset].argb
                                )
                            )
                        }
                    )
                    TextButton(onClick = { ownPickerForFade = true }) {
                        Text("Your own fade colour…")
                    }
                }
                Text(
                    "Face",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = spec.tone == WidgetFaceTone.AUTO,
                        onClick = {
                            update(spec.copy(tone = WidgetFaceTone.AUTO))
                        },
                        label = { Text("App theme") }
                    )
                    FilterChip(
                        selected = spec.tone == WidgetFaceTone.LIGHT,
                        onClick = {
                            update(spec.copy(tone = WidgetFaceTone.LIGHT))
                        },
                        label = { Text("Light") }
                    )
                    FilterChip(
                        selected = spec.tone == WidgetFaceTone.DARK,
                        onClick = {
                            update(spec.copy(tone = WidgetFaceTone.DARK))
                        },
                        label = { Text("Dark") }
                    )
                }
                TextButton(onClick = { onMatchAll(spec) }) {
                    Text("Match all colours to this one")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
    ownPickerForFade?.let { forFade ->
        OwnColourDialog(
            title = if (forFade) "Your own fade colour" else "Your own colour",
            initialArgb = if (forFade) {
                widgetFadeArgb(spec)
            } else {
                widgetAccentArgb(spec)
            },
            onPick = { argb ->
                ownPickerForFade = null
                update(
                    if (forFade) {
                        spec.copy(fadeArgb = argb)
                    } else {
                        spec.copy(preset = -1, customArgb = argb)
                    }
                )
            },
            onDismiss = { ownPickerForFade = null }
        )
    }
}

/** Sixteen preset swatches with names, wrapping — never cramped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetSwatches(
    selectedPreset: Int,
    onPick: (Int) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        WIDGET_PRESET_COLOURS.forEachIndexed { index, preset ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(58.dp)
                    .clickable(role = Role.Button) { onPick(index) }
                    .padding(vertical = 2.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(preset.argb))
                        .border(
                            if (index == selectedPreset) 3.dp else 1.dp,
                            if (index == selectedPreset) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            RoundedCornerShape(14.dp)
                        )
                ) {
                    if (index == selectedPreset) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = preset.name,
                            tint = if (
                                Color(preset.argb).luminance() > 0.45f
                            ) {
                                Color(0xFF14202E)
                            } else {
                                Color.White
                            }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    preset.name,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Own-colour picker: hue / saturation / lightness sliders with a
 * live preview. Exact shade, saved as ARGB.
 */
@Composable
private fun OwnColourDialog(
    title: String,
    initialArgb: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val initialHsl = remember(initialArgb) { argbToHsl(initialArgb) }
    var hue by remember(initialArgb) { mutableFloatStateOf(initialHsl[0]) }
    var saturation by remember(initialArgb) {
        mutableFloatStateOf(initialHsl[1])
    }
    var lightness by remember(initialArgb) {
        mutableFloatStateOf(initialHsl[2])
    }
    val colour = Color.hsl(hue, saturation, lightness)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colour)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(16.dp)
                        )
                )
                Text("Hue", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = hue,
                    onValueChange = { hue = it },
                    valueRange = 0f..360f
                )
                Text("Saturation", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = saturation,
                    onValueChange = { saturation = it },
                    valueRange = 0f..1f
                )
                Text("Lightness", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = lightness,
                    onValueChange = { lightness = it },
                    valueRange = 0.05f..0.95f
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(colour.toArgb()) }) {
                Text("Use this colour")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** ARGB -> [hue 0..360, saturation 0..1, lightness 0..1]. */
private fun argbToHsl(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val lightness = (maxC + minC) / 2f
    if (maxC == minC) return floatArrayOf(0f, 0f, lightness)
    val delta = maxC - minC
    val saturation = if (lightness > 0.5f) {
        delta / (2f - maxC - minC)
    } else {
        delta / (maxC + minC)
    }
    var hue = when (maxC) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    if (hue < 0f) hue += 360f
    return floatArrayOf(
        hue,
        saturation.coerceIn(0f, 1f),
        lightness.coerceIn(0.05f, 0.95f)
    ).also { check(abs(it[0]) >= 0f) }
}
