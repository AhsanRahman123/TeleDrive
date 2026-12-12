package com.drdisagree.teledrive.domain.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * vc235 player items 4/7/8: pure, platform-free player customisation model.
 *
 * Everything here is plain data + arithmetic so the Android player, the
 * Settings -> Playback UI (shared jvmCommon) and host unit tests all agree
 * on exactly one encoding and one contrast rule. Colours travel as ARGB
 * [Long]s (0xAARRGGBB) inside one persisted string; no Compose/Android type
 * leaks into the shared model.
 */

/** How solid the glass backing behind player controls is (item 8). */
enum class PlayerBackingStrength { SOFT, STRONG }

/** Every button that can sit on the video player's top row (items 7/8). */
enum class PlayerTopRowButton {
    SPEED, AUDIO_TRACK, SUBTITLES, FIT, SHUFFLE, REPEAT_ALL, REPEAT_ONE,
    SLEEP_TIMER, PIP, LOCK, MORE,
    VIDEO_SCALE, VOLUME_BRIGHTNESS, SEEK_INTERVAL, BACKGROUND, QUEUE, ROTATION
}

object PlayerTopRowCodec {
    /** Item 7 default set, most-used first. */
    val DEFAULT: List<PlayerTopRowButton> = listOf(
        PlayerTopRowButton.SPEED,
        PlayerTopRowButton.AUDIO_TRACK,
        PlayerTopRowButton.SUBTITLES,
        PlayerTopRowButton.FIT,
        PlayerTopRowButton.SHUFFLE,
        PlayerTopRowButton.REPEAT_ALL,
        PlayerTopRowButton.REPEAT_ONE,
        PlayerTopRowButton.SLEEP_TIMER,
        PlayerTopRowButton.PIP,
        PlayerTopRowButton.LOCK,
        PlayerTopRowButton.MORE
    )

    /** "" (never customised) = [DEFAULT]; unknown names are dropped, dupes removed. */
    fun parse(stored: String): List<PlayerTopRowButton> {
        if (stored.isBlank()) return DEFAULT
        val parsed = stored.split(',')
            .mapNotNull { name -> PlayerTopRowButton.entries.firstOrNull { it.name == name.trim() } }
            .distinct()
        return parsed
    }

    fun serialize(buttons: List<PlayerTopRowButton>): String =
        buttons.distinct().joinToString(",") { it.name }

    /** Two-way door: pin appends, unpin removes; order of the rest is kept. */
    fun toggle(buttons: List<PlayerTopRowButton>, button: PlayerTopRowButton): List<PlayerTopRowButton> =
        if (button in buttons) buttons - button else buttons + button

    /** Move one step (-1/+1); at either end the list is returned unchanged. */
    fun move(buttons: List<PlayerTopRowButton>, button: PlayerTopRowButton, delta: Int): List<PlayerTopRowButton> {
        val from = buttons.indexOf(button)
        if (from < 0) return buttons
        val to = from + delta
        if (to !in buttons.indices) return buttons
        val copy = buttons.toMutableList()
        copy.removeAt(from)
        copy.add(to, button)
        return copy
    }
}

/**
 * Custom player colours, one persisted string of `key=ARGBHEX` pairs.
 * Keys: `dark.accent|surface|icon|seekTrack|seekThumb`, the same under
 * `light.`, plus per-button overrides `button.<NAME>` (disc colour) and
 * `buttonActive.<NAME>` (active-state colour). Absent key = theme default.
 */
object PlayerCustomColorsCodec {
    fun parse(stored: String): Map<String, Long> {
        if (stored.isBlank()) return emptyMap()
        return stored.split(';').mapNotNull { pair ->
            val key = pair.substringBefore('=', "").trim()
            val hex = pair.substringAfter('=', "").trim()
            val value = hex.toLongOrNull(16) ?: return@mapNotNull null
            if (key.isEmpty()) null else key to (value and 0xFFFFFFFFL)
        }.toMap()
    }

    fun serialize(colors: Map<String, Long>): String =
        colors.entries.sortedBy { it.key }
            .joinToString(";") { (key, value) -> "$key=${(value and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0')}" }

    fun withValue(stored: String, key: String, argb: Long?): String {
        val map = parse(stored).toMutableMap()
        if (argb == null) map.remove(key) else map[key] = argb and 0xFFFFFFFFL
        return serialize(map)
    }

    fun themeKey(lightForm: Boolean, role: String): String =
        (if (lightForm) "light." else "dark.") + role

    fun buttonKey(button: PlayerTopRowButton, active: Boolean): String =
        (if (active) "buttonActive." else "button.") + button.name
}

/** WCAG relative luminance of an ARGB colour (alpha ignored). */
fun argbRelativeLuminance(argb: Long): Double {
    fun channel(shift: Int): Double {
        val c = ((argb shr shift) and 0xFFL).toDouble() / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

/** WCAG contrast ratio between two ARGB colours, 1.0..21.0. */
fun argbContrastRatio(first: Long, second: Long): Double {
    val l1 = argbRelativeLuminance(first)
    val l2 = argbRelativeLuminance(second)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

const val ARGB_BLACK: Long = 0xFF000000L
const val ARGB_WHITE: Long = 0xFFFFFFFFL

/** Black or white, whichever reads better on [backgroundArgb]. */
fun readableGlyphArgb(backgroundArgb: Long): Long =
    if (argbContrastRatio(ARGB_BLACK, backgroundArgb) >= argbContrastRatio(ARGB_WHITE, backgroundArgb)) {
        ARGB_BLACK
    } else {
        ARGB_WHITE
    }

/**
 * The item 4/8 guard: [foregroundArgb] is kept only while it reads on
 * [backgroundArgb] at [minRatio]; otherwise the readable black/white is
 * substituted. A custom colour can therefore never recreate the
 * black-on-black / white-on-white trap.
 */
fun ensureReadableArgb(foregroundArgb: Long, backgroundArgb: Long, minRatio: Double = 4.5): Long =
    if (argbContrastRatio(foregroundArgb, backgroundArgb) >= minRatio) {
        foregroundArgb
    } else {
        readableGlyphArgb(backgroundArgb)
    }

/** Composite [foregroundArgb] (with its alpha) over an opaque [backgroundArgb]. */
fun compositeArgbOver(foregroundArgb: Long, backgroundArgb: Long): Long {
    val alpha = ((foregroundArgb shr 24) and 0xFFL).toDouble() / 255.0
    fun channel(shift: Int): Long {
        val fg = ((foregroundArgb shr shift) and 0xFFL).toDouble()
        val bg = ((backgroundArgb shr shift) and 0xFFL).toDouble()
        return (fg * alpha + bg * (1.0 - alpha)).toLong().coerceIn(0L, 255L)
    }
    return 0xFF000000L or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/**
 * True when [glyphArgb] reads on [surfaceArgb] over BOTH a pure white and a
 * pure black scene — the item 4 guarantee in one check.
 */
fun glyphReadsOnAnyScene(glyphArgb: Long, surfaceArgb: Long, minRatio: Double = 4.5): Boolean =
    argbContrastRatio(glyphArgb, compositeArgbOver(surfaceArgb, ARGB_WHITE)) >= minRatio &&
        argbContrastRatio(glyphArgb, compositeArgbOver(surfaceArgb, ARGB_BLACK)) >= minRatio
