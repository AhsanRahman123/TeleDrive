package com.drdisagree.teledrive.presentation.island

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * vc273 colour-picker math (htmlcolorcodes form): HSV square +
 * hue slider + shade strip. Pure, no Compose/Android, unit
 * tested. Hex is display/copy only — never typed (Pranto rule).
 */
data class IslandHsv(
    val hue: Float,        // 0..360
    val saturation: Float, // 0..1
    val value: Float,      // 0..1 (brightness)
    val alpha: Float = 1f  // 0..1
)

fun islandArgbToHsv(argb: Long): IslandHsv {
    val a = ((argb shr 24) and 0xFF).toFloat() / 255f
    val r = ((argb shr 16) and 0xFF).toFloat() / 255f
    val g = ((argb shr 8) and 0xFF).toFloat() / 255f
    val b = (argb and 0xFF).toFloat() / 255f
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val d = mx - mn
    val hue = when {
        d == 0f -> 0f
        mx == r -> (60f * ((g - b) / d) + 360f) % 360f
        mx == g -> 60f * ((b - r) / d) + 120f
        else -> 60f * ((r - g) / d) + 240f
    }
    val sat = if (mx == 0f) 0f else d / mx
    return IslandHsv(hue, sat, mx, a)
}

fun islandHsvToArgb(hsv: IslandHsv): Long {
    val h = ((hsv.hue % 360f) + 360f) % 360f
    val s = hsv.saturation.coerceIn(0f, 1f)
    val v = hsv.value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(f: Float) = ((f + m) * 255f).toInt().coerceIn(0, 255).toLong()
    val a = (hsv.alpha.coerceIn(0f, 1f) * 255f).toInt()
        .coerceIn(0, 255).toLong()
    return (a shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** Pure hue colour for the rainbow slider / SV square corner. */
fun islandHueArgb(hue: Float): Long =
    islandHsvToArgb(IslandHsv(hue, 1f, 1f, 1f))

/**
 * Shade strip like the reference: light steps of the chosen
 * colour through the colour itself to near-black, [steps]
 * swatches, alpha preserved.
 */
fun islandShadeStrip(argb: Long, steps: Int = 10): List<Long> {
    val hsv = islandArgbToHsv(argb)
    // Keep hue; walk value/saturation from pale to dark. The
    // middle step lands on the colour itself.
    return (0 until steps).map { i ->
        val t = if (steps <= 1) 0.5f else i.toFloat() / (steps - 1)
        // t=0 pale tint, t=0.5 the colour, t=1 near black.
        val (s, v) = if (t <= 0.5f) {
            val k = t / 0.5f
            (hsv.saturation * (0.08f + 0.92f * k)) to
                (1f - (1f - hsv.value) * k)
        } else {
            val k = (t - 0.5f) / 0.5f
            hsv.saturation to (hsv.value * (1f - 0.92f * k))
        }
        islandHsvToArgb(IslandHsv(hsv.hue, s, v, hsv.alpha))
    }
}

/** "#FADD00" display form. Display/copy only, never an input. */
fun islandHexDisplay(argb: Long): String =
    "#%06X".format(argb and 0xFFFFFFL)

fun islandWithAlphaPercent(argb: Long, percent: Float): Long {
    val a = (percent.coerceIn(0f, 100f) / 100f * 255f).toInt()
        .coerceIn(0, 255).toLong()
    return (a shl 24) or (argb and 0xFFFFFFL)
}

fun islandAlphaPercent(argb: Long): Float =
    ((argb shr 24) and 0xFF).toFloat() / 255f * 100f

/**
 * vc278 Notes 59/17: Liquid opacity is FROST, not a second
 * transparency slider duplicating the Background element's
 * own picker transparency. Element alpha still multiplies
 * (his explicit transparency choice is honoured), but the
 * frost factor never drops the surface below mostly-opaque:
 * at the lowest frost (35%) the factor is ~0.86, so page
 * text can never bleed through and collide with island
 * text (the vc273 plain-translucency illegibility). The
 * glass feel comes from [islandFrostHighlightAlpha] rising
 * as frost lowers, plus the outline — cheap, no backdrop
 * blur on the itel S23. At element 100% + frost 100% this
 * is exactly 1f.
 */
fun islandSurfaceAlpha(
    elementAlpha: Float,
    opacityPercent: Float
): Float {
    val frost = opacityPercent.coerceIn(35f, 100f) / 100f
    val factor = 0.78f + 0.22f * frost
    return (elementAlpha.coerceIn(0f, 1f) * factor)
        .coerceIn(0f, 1f)
}

/** Top highlight strength: stronger glass sheen at low frost. */
fun islandFrostHighlightAlpha(opacityPercent: Float): Float {
    val frost = opacityPercent.coerceIn(35f, 100f) / 100f
    return 0.08f + 0.30f * (1f - frost)
}

/**
 * vc278 Note 60: colour-picker handle mapping. The pick
 * fraction and the handle offset are exact inverses, so the
 * handle CENTRE sits under the finger (the old x/width pick
 * against a (width-handle) offset left the handle lagging
 * the finger by up to half its size and it read as jumping
 * back on release).
 */
fun islandPickerFraction(
    positionPx: Float,
    widthPx: Float,
    handlePx: Float
): Float {
    val travel = (widthPx - handlePx).coerceAtLeast(1f)
    return ((positionPx - handlePx / 2f) / travel)
        .coerceIn(0f, 1f)
}

fun islandPickerHandleOffset(
    fraction: Float,
    widthPx: Float,
    handlePx: Float
): Float = (widthPx - handlePx).coerceAtLeast(0f) *
    fraction.coerceIn(0f, 1f)

private fun islandLuminance(argb: Long): Double {
    fun lin(channel: Long): Double {
        val c = channel.toDouble() / 255.0
        return if (c <= 0.03928) c / 12.92
        else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * lin((argb shr 16) and 0xFF) +
        0.7152 * lin((argb shr 8) and 0xFF) +
        0.0722 * lin(argb and 0xFF)
}

/** WCAG contrast ratio 1..21 between two opaque colours. */
fun islandContrastRatio(a: Long, b: Long): Float {
    val la = islandLuminance(a)
    val lb = islandLuminance(b)
    val hi = max(la, lb)
    val lo = min(la, lb)
    return ((hi + 0.05) / (lo + 0.05)).toFloat()
}

/** True when text on background would be hard/invisible. */
fun islandContrastTooLow(textArgb: Long, backgroundArgb: Long): Boolean =
    islandContrastRatio(textArgb, backgroundArgb) < 3.0f

/** Black or white, whichever reads on [backgroundArgb]. */
fun islandReadableTextOn(backgroundArgb: Long): Long =
    if (islandContrastRatio(0xFF111111L, backgroundArgb) >=
        islandContrastRatio(0xFFFFFFFFL, backgroundArgb)
    ) {
        0xFF111111L
    } else {
        0xFFFFFFFFL
    }

/** Most-recent-first, deduped, capped. */
fun islandPushRecent(
    recents: List<Long>,
    color: Long,
    max: Int = 12
): List<Long> =
    (listOf(color) + recents.filter { it != color }).take(max)

enum class IslandColorElement(val label: String) {
    BACKGROUND("Background"),
    TINT("Tint"),
    ACCENT("Accent"),
    TEXT("Text"),
    OUTLINE("Outline"),
    DOT("Dot"),
    PROGRESS("Progress"),
    BUTTONS("Buttons")
}

fun IslandSettings.colorOf(element: IslandColorElement): Long =
    when (element) {
        IslandColorElement.BACKGROUND -> backgroundArgb
        IslandColorElement.TINT -> tintArgb
        IslandColorElement.ACCENT -> accentArgb
        IslandColorElement.TEXT -> textArgb
        IslandColorElement.OUTLINE -> outlineArgb
        IslandColorElement.DOT -> dotArgb
        IslandColorElement.PROGRESS -> progressArgb
        IslandColorElement.BUTTONS -> buttonsArgb
    }

/** Picking any element colour switches to CUSTOM (live). */
fun IslandSettings.withColor(
    element: IslandColorElement,
    argb: Long
): IslandSettings = when (element) {
    IslandColorElement.BACKGROUND -> copy(
        appearance = IslandAppearance.CUSTOM, backgroundArgb = argb)
    IslandColorElement.TINT -> copy(
        appearance = IslandAppearance.CUSTOM, tintArgb = argb)
    IslandColorElement.ACCENT -> copy(
        appearance = IslandAppearance.CUSTOM, accentArgb = argb)
    IslandColorElement.TEXT -> copy(
        appearance = IslandAppearance.CUSTOM, textArgb = argb)
    IslandColorElement.OUTLINE -> copy(
        appearance = IslandAppearance.CUSTOM, outlineArgb = argb)
    IslandColorElement.DOT -> copy(
        appearance = IslandAppearance.CUSTOM, dotArgb = argb)
    IslandColorElement.PROGRESS -> copy(
        appearance = IslandAppearance.CUSTOM, progressArgb = argb)
    IslandColorElement.BUTTONS -> copy(
        appearance = IslandAppearance.CUSTOM, buttonsArgb = argb)
}

/** Reset one element to the white-first default colour. */
fun IslandSettings.resetColor(
    element: IslandColorElement
): IslandSettings =
    withColor(element, IslandSettings.DEFAULT.colorOf(element))

/** Reset every element colour (appearance back to WHITE). */
fun IslandSettings.resetAllColors(): IslandSettings = copy(
    appearance = IslandAppearance.WHITE,
    backgroundArgb = IslandSettings.DEFAULT.backgroundArgb,
    tintArgb = IslandSettings.DEFAULT.tintArgb,
    accentArgb = IslandSettings.DEFAULT.accentArgb,
    textArgb = IslandSettings.DEFAULT.textArgb,
    outlineArgb = IslandSettings.DEFAULT.outlineArgb,
    dotArgb = IslandSettings.DEFAULT.dotArgb,
    progressArgb = IslandSettings.DEFAULT.progressArgb,
    buttonsArgb = IslandSettings.DEFAULT.buttonsArgb
)
