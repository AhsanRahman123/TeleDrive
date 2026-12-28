package com.drdisagree.teledrive.presentation.island

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * vc273 per-element colour picker in the exact
 * htmlcolorcodes.com/color-picker form Pranto chose:
 * big saturation/brightness square with a round handle,
 * rainbow hue slider below it, shade strip of the chosen
 * colour, hex shown as display/copy ONLY (never typed),
 * transparency slider with numeric percent, recent colours,
 * white-first presets, reset per element + reset all, live
 * preview pill/card/dot, contrast warning. Cheap gradients
 * only — no blur, light for the itel S23.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IslandColorPickerPanel(
    settings: IslandSettings,
    onApply: (IslandSettings) -> Unit
) {
    val colors = islandColors(settings)
    val fg = Color(colors.text)
    var element by remember {
        mutableStateOf(IslandColorElement.BACKGROUND)
    }
    // When a preset appearance is active, start picking from
    // the colours actually on screen, not stale CUSTOM values.
    val currentArgb = if (
        settings.appearance == IslandAppearance.CUSTOM
    ) {
        settings.colorOf(element)
    } else {
        when (element) {
            IslandColorElement.BACKGROUND -> colors.background
            IslandColorElement.TINT -> colors.tint
            IslandColorElement.ACCENT -> colors.accent
            IslandColorElement.TEXT -> colors.text
            IslandColorElement.OUTLINE -> colors.outline
            IslandColorElement.DOT -> colors.dot
            IslandColorElement.PROGRESS -> colors.progress
            IslandColorElement.BUTTONS -> colors.buttons
        }
    }
    val hsv = islandArgbToHsv(currentArgb)
    // Hue must survive dragging into grey/black corners where
    // hue is undefined; remember the last real hue per element.
    var heldHue by remember(element) { mutableStateOf(hsv.hue) }
    if (hsv.saturation > 0.02f && hsv.value > 0.02f) {
        heldHue = hsv.hue
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember(element, currentArgb) {
        mutableStateOf(false)
    }

    fun applyColor(argb: Long, commitRecent: Boolean = false) {
        var next = settings.withColor(element, argb)
        if (commitRecent) next = next.withRecent(argb)
        onApply(next)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Colour picker — tap an element",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IslandColorElement.entries.forEach { item ->
                val selected = item == element
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .background(
                            if (selected) fg.copy(alpha = 0.28f)
                            else fg.copy(alpha = 0.12f)
                        )
                        .border(
                            1.dp,
                            if (selected) fg
                            else fg.copy(alpha = 0.25f),
                            RoundedCornerShape(50.dp)
                        )
                        .clickable { element = item }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .semantics {
                            contentDescription =
                                "Pick ${item.label} colour"
                        }
                ) {
                    Box(
                        modifier = Modifier.size(14.dp)
                            .clip(CircleShape)
                            .background(
                                Color(settings.colorOf(item))
                            )
                            .border(
                                1.dp, fg.copy(alpha = 0.4f),
                                CircleShape
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Saturation/brightness square, round handle.
        IslandSvSquare(
            hue = heldHue,
            saturation = hsv.saturation,
            value = hsv.value,
            handleColor = Color(currentArgb),
            onPick = { s, v ->
                applyColor(
                    islandHsvToArgb(
                        IslandHsv(heldHue, s, v, hsv.alpha)
                    )
                )
            },
            onPickEnd = { s, v ->
                applyColor(
                    islandHsvToArgb(
                        IslandHsv(heldHue, s, v, hsv.alpha)
                    ),
                    commitRecent = true
                )
            }
        )
        Spacer(Modifier.height(10.dp))

        // Rainbow hue slider.
        IslandHueSlider(
            hue = heldHue,
            handleColor = Color(islandHueArgb(heldHue)),
            onPick = { h ->
                heldHue = h
                applyColor(
                    islandHsvToArgb(
                        IslandHsv(
                            h,
                            hsv.saturation.coerceAtLeast(0.65f),
                            hsv.value.coerceAtLeast(0.65f),
                            hsv.alpha
                        )
                    )
                )
            },
            onPickEnd = { h ->
                applyColor(
                    islandHsvToArgb(
                        IslandHsv(
                            h,
                            hsv.saturation.coerceAtLeast(0.65f),
                            hsv.value.coerceAtLeast(0.65f),
                            hsv.alpha
                        )
                    ),
                    commitRecent = true
                )
            }
        )
        Spacer(Modifier.height(10.dp))

        // Shade strip: light steps to dark of the chosen colour.
        Row(
            modifier = Modifier.fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(50.dp))
                .border(
                    1.dp, fg.copy(alpha = 0.25f),
                    RoundedCornerShape(50.dp)
                )
        ) {
            islandShadeStrip(currentArgb).forEachIndexed { i, shade ->
                Box(
                    modifier = Modifier.weight(1f)
                        .fillMaxSize()
                        .background(Color(shade))
                        .clickable {
                            IslandSliderOwnership.sliderDown()
                            applyColor(shade, commitRecent = true)
                        }
                        .semantics {
                            contentDescription =
                                "${element.label} shade ${i + 1}"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (shade == currentArgb) {
                        Box(
                            modifier = Modifier.size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    Color(
                                        islandReadableTextOn(shade)
                                    )
                                )
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Hex display + copy only. Never a text field.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier.size(34.dp)
                    .clip(CircleShape)
                    .background(Color(currentArgb))
                    .border(1.dp, fg.copy(alpha = 0.35f), CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = islandHexDisplay(currentArgb),
                style = MaterialTheme.typography.titleMedium,
                color = fg,
                maxLines = 1,
                modifier = Modifier.semantics {
                    contentDescription =
                        "${element.label} hex code " +
                            islandHexDisplay(currentArgb)
                }
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (copied) "Copied" else "Copy",
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(fg.copy(alpha = 0.16f))
                    .clickable {
                        clipboard.setText(
                            AnnotatedString(
                                islandHexDisplay(currentArgb)
                            )
                        )
                        copied = true
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .semantics {
                        contentDescription = "Copy hex code"
                    }
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "Reset ${element.label}",
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(fg.copy(alpha = 0.16f))
                    .clickable {
                        onApply(settings.resetColor(element))
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics {
                        contentDescription =
                            "Reset ${element.label} colour"
                    }
            )
        }
        Spacer(Modifier.height(4.dp))

        // Transparency for this element, numeric percent.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Transparency",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                modifier = Modifier.width(110.dp)
            )
            Slider(
                value = islandAlphaPercent(currentArgb),
                onValueChange = { percent ->
                    IslandSliderOwnership.sliderDown()
                    applyColor(
                        islandWithAlphaPercent(currentArgb, percent)
                    )
                },
                valueRange = 10f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = fg,
                    activeTrackColor = fg,
                    inactiveTrackColor = fg.copy(alpha = 0.3f)
                ),
                thumb = {
                    Box(
                        modifier = Modifier.size(18.dp)
                            .clip(CircleShape)
                            .background(fg)
                    )
                },
                modifier = Modifier.weight(1f)
                    .semantics {
                        contentDescription =
                            "${element.label} transparency percent"
                    }
            )
            Text(
                text = islandSliderReadout(
                    islandAlphaPercent(currentArgb), "%"
                ),
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = Modifier.width(52.dp)
            )
        }

        // White-first presets for this element.
        Text(
            text = "Presets",
            style = MaterialTheme.typography.labelMedium,
            color = fg.copy(alpha = 0.8f),
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        // FlowRow: ten 26dp presets overflow one row on a
        // 360dp card and clipped the last preset.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0xFFFFFFFFL, 0xFFFFF8E1L, 0xFFE8F5E9L, 0xFFE3F2FDL,
                0xFFFCE4ECL, 0xFF111111L, 0xFF3F51B5L, 0xFFE91E63L,
                0xFF009688L, 0xFFFF9800L
            ).forEach { preset ->
                Box(
                    modifier = Modifier.size(26.dp)
                        .clip(CircleShape)
                        .background(Color(preset))
                        .border(
                            1.dp, fg.copy(alpha = 0.35f), CircleShape
                        )
                        .clickable {
                            applyColor(preset, commitRecent = true)
                        }
                        .semantics {
                            contentDescription =
                                "${element.label} preset " +
                                    islandHexDisplay(preset)
                        }
                )
            }
        }

        // Recent colours.
        if (settings.recentColors.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Recent colours",
                style = MaterialTheme.typography.labelMedium,
                color = fg.copy(alpha = 0.8f),
                maxLines = 1
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                settings.recentColors.forEach { recent ->
                    Box(
                        modifier = Modifier.size(26.dp)
                            .clip(CircleShape)
                            .background(Color(recent))
                            .border(
                                1.dp, fg.copy(alpha = 0.35f),
                                CircleShape
                            )
                            .clickable {
                                applyColor(
                                    recent, commitRecent = true
                                )
                            }
                            .semantics {
                                contentDescription =
                                    "Recent colour " +
                                        islandHexDisplay(recent)
                            }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Live preview: pill + card + dot in current colours.
        IslandColorPreview(settings)
        Spacer(Modifier.height(8.dp))

        // Contrast guard: invisible text is warned, one tap fix.
        if (islandContrastTooLow(colors.text, colors.background)) {
            Text(
                text = "Text is hard to read on this background",
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 2,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFFFC107).copy(alpha = 0.35f))
                    .border(
                        1.dp, Color(0xFFFF8F00),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Make text readable",
                style = MaterialTheme.typography.labelLarge,
                color = Color(
                    islandReadableTextOn(colors.buttons)
                ),
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(Color(colors.buttons))
                    .clickable {
                        onApply(
                            settings.withColor(
                                IslandColorElement.TEXT,
                                islandReadableTextOn(
                                    colors.background
                                )
                            )
                        )
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .semantics {
                        contentDescription = "Make text readable"
                    }
            )
            Spacer(Modifier.height(8.dp))
        }

        Text(
            text = "Reset all colours",
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(50.dp))
                .background(fg.copy(alpha = 0.16f))
                .clickable { onApply(settings.resetAllColors()) }
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .semantics {
                    contentDescription = "Reset all colours"
                }
        )
    }
}

@Composable
private fun IslandSvSquare(
    hue: Float,
    saturation: Float,
    value: Float,
    handleColor: Color,
    onPick: (Float, Float) -> Unit,
    onPickEnd: (Float, Float) -> Unit
) {
    val currentOnPick by rememberUpdatedState(onPick)
    val currentOnPickEnd by rememberUpdatedState(onPickEnd)
    Box(
        modifier = Modifier.fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(16.dp))
            .semantics {
                contentDescription =
                    "Saturation and brightness square"
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val change = down.changes.firstOrNull()
                            ?: continue
                        if (!change.pressed) continue
                        IslandSliderOwnership.sliderDown()
                        var last = change.position
                        val start = change.position
                        fun emit(end: Boolean) {
                            val s = (last.x / size.width)
                                .coerceIn(0f, 1f)
                            val v = (1f - last.y / size.height)
                                .coerceIn(0f, 1f)
                            if (end) currentOnPickEnd(s, v)
                            else currentOnPick(s, v)
                        }
                        // vc273: direction lock. A vertical-
                        // dominant drag starting here belongs
                        // to the customize panel scroll, not
                        // the picker — otherwise the tall
                        // picker traps the panel and rows
                        // below it are unreachable by finger.
                        // Tap and diagonal/horizontal drags
                        // pick; once picking, every move picks.
                        var locked: Boolean? = null
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull()
                                ?: break
                            last = c.position
                            if (!c.pressed) {
                                up = true
                                if (locked != false) {
                                    c.consume()
                                    emit(true)
                                }
                                break
                            }
                            if (locked == null) {
                                val dx = last.x - start.x
                                val dy = last.y - start.y
                                val slop = viewConfiguration
                                    .touchSlop
                                if (kotlin.math.abs(dx) > slop ||
                                    kotlin.math.abs(dy) > slop
                                ) {
                                    locked = !(
                                        kotlin.math.abs(dy) >
                                            kotlin.math.abs(dx) * 1.5f
                                        )
                                }
                            }
                            if (locked == true) {
                                c.consume()
                                emit(false)
                            }
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.White, Color(islandHueArgb(hue)))
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black)
                )
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val handleDp = 26.dp
            Box(
                modifier = Modifier
                    .offset(
                        x = (maxWidth - handleDp) * saturation,
                        y = (maxHeight - handleDp) * (1f - value)
                    )
                    .size(handleDp)
                    .clip(CircleShape)
                    .background(handleColor)
                    .border(3.dp, Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun IslandHueSlider(
    hue: Float,
    handleColor: Color,
    onPick: (Float) -> Unit,
    onPickEnd: (Float) -> Unit
) {
    val currentOnPick by rememberUpdatedState(onPick)
    val currentOnPickEnd by rememberUpdatedState(onPickEnd)
    Box(
        modifier = Modifier.fillMaxWidth()
            .height(34.dp)
            .semantics { contentDescription = "Hue slider" }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val change = down.changes.firstOrNull()
                            ?: continue
                        if (!change.pressed) continue
                        IslandSliderOwnership.sliderDown()
                        var last = change.position
                        val start = change.position
                        fun emit(end: Boolean) {
                            val h = (last.x / size.width)
                                .coerceIn(0f, 1f) * 360f
                            if (end) currentOnPickEnd(h)
                            else currentOnPick(h)
                        }
                        // vc273: vertical drags scroll the
                        // customize panel (see SV square);
                        // tap/horizontal picks the hue.
                        var locked: Boolean? = null
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull()
                                ?: break
                            last = c.position
                            if (!c.pressed) {
                                up = true
                                if (locked != false) {
                                    c.consume()
                                    emit(true)
                                }
                                break
                            }
                            if (locked == null) {
                                val dx = last.x - start.x
                                val dy = last.y - start.y
                                val slop = viewConfiguration
                                    .touchSlop
                                if (kotlin.math.abs(dx) > slop ||
                                    kotlin.math.abs(dy) > slop
                                ) {
                                    locked = !(
                                        kotlin.math.abs(dy) >
                                            kotlin.math.abs(dx) * 1.5f
                                        )
                                }
                            }
                            if (locked == true) {
                                c.consume()
                                emit(false)
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier.fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(50.dp))
                .background(
                    Brush.horizontalGradient(
                        (0..12).map {
                            Color(islandHueArgb(it * 30f))
                        }
                    )
                )
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val handleDp = 28.dp
            Box(
                modifier = Modifier
                    .offset(
                        x = (maxWidth - handleDp) * (hue / 360f),
                        y = (maxHeight - handleDp) / 2
                    )
                    .size(handleDp)
                    .clip(CircleShape)
                    .background(handleColor)
                    .border(3.dp, Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun IslandColorPreview(settings: IslandSettings) {
    val colors = islandColors(settings)
    // Same multiply as IslandSurface: preview must not
    // drift from the real island (guardian fix).
    val bg = Color(colors.background).copy(
        alpha = islandSurfaceAlpha(
            Color(colors.background).alpha,
            settings.opacityPercent
        )
    )
    val fg = Color(colors.text)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
            .semantics {
                contentDescription = "Island colour preview"
            }
    ) {
        // Preview pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50.dp))
                .background(bg)
                .border(
                    1.dp, Color(colors.outline),
                    RoundedCornerShape(50.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier.size(16.dp)
                    .clip(CircleShape)
                    .background(Color(colors.tint))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Song title",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.size(18.dp)
                    .clip(CircleShape)
                    .background(Color(colors.buttons))
            )
        }
        // Preview card
        Column(
            modifier = Modifier.weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(bg)
                .border(
                    1.dp, Color(colors.outline),
                    RoundedCornerShape(16.dp)
                )
                .padding(10.dp)
        ) {
            Text(
                text = "Preview card",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier.fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .background(fg.copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(0.6f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(Color(colors.progress))
                )
            }
        }
        // Preview hidden dot
        Box(
            modifier = Modifier.size(34.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(IslandHiddenDot.VISUAL_DP.dp)
                    .clip(CircleShape)
                    .background(Color(colors.dot))
            )
        }
    }
}
