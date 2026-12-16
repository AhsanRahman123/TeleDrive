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

/**
 * Every button that can sit on the video player's top row (items 7/8).
 * vc240: repeat-all and repeat-one merged into the one [LOOP] control
 * (tap cycles off -> all -> one, long-press reverses), the same merge
 * the audio layouts got; the More sheet keeps both toggles.
 */
enum class PlayerTopRowButton {
    SPEED, AUDIO_TRACK, SUBTITLES, FIT, SHUFFLE, LOOP,
    SLEEP_TIMER, PIP, LOCK, MORE,
    VIDEO_SCALE, VOLUME_BRIGHTNESS, SEEK_INTERVAL, BACKGROUND, QUEUE, ROTATION
}

/** The merged loop control's three states (vc240). */
enum class PlayerLoopState {
    OFF, ALL, ONE;

    /** Tap: Off -> Loop all -> Loop one -> Off. */
    fun next(): PlayerLoopState = entries[(ordinal + 1) % entries.size]

    /** Long-press: the same cycle backwards. */
    fun previous(): PlayerLoopState =
        entries[(ordinal + entries.size - 1) % entries.size]

    companion object {
        /**
         * Read the state back from the two existing flags every surface
         * already writes (tray, More sheet, audio chips). They are
         * mutually exclusive at every writer; repeat-one wins a tie
         * because it is the player's own repeat mode.
         */
        fun from(repeatAll: Boolean, repeatOne: Boolean): PlayerLoopState = when {
            repeatOne -> ONE
            repeatAll -> ALL
            else -> OFF
        }
    }
}

object PlayerTopRowCodec {
    /** vc240 default set: ten controls, most-used first, one loop. */
    val DEFAULT: List<PlayerTopRowButton> = listOf(
        PlayerTopRowButton.SPEED,
        PlayerTopRowButton.AUDIO_TRACK,
        PlayerTopRowButton.SUBTITLES,
        PlayerTopRowButton.FIT,
        PlayerTopRowButton.SHUFFLE,
        PlayerTopRowButton.LOOP,
        PlayerTopRowButton.SLEEP_TIMER,
        PlayerTopRowButton.PIP,
        PlayerTopRowButton.LOCK,
        PlayerTopRowButton.MORE
    )

    /**
     * "" (never customised) = [DEFAULT]; unknown names are dropped,
     * dupes removed. vc240 migration: a stored REPEAT_ALL and/or
     * REPEAT_ONE parses to ONE [PlayerTopRowButton.LOOP] at the first
     * occurrence's position, so a customised order and every other pin
     * survive the merge untouched.
     */
    fun parse(stored: String): List<PlayerTopRowButton> {
        if (stored.isBlank()) return DEFAULT
        val parsed = stored.split(',')
            .mapNotNull { raw ->
                when (val name = raw.trim()) {
                    "REPEAT_ALL", "REPEAT_ONE" -> PlayerTopRowButton.LOOP
                    else -> PlayerTopRowButton.entries.firstOrNull { it.name == name }
                }
            }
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
        val parsed = stored.split(';').mapNotNull { pair ->
            val key = pair.substringBefore('=', "").trim()
            val hex = pair.substringAfter('=', "").trim()
            val value = hex.toLongOrNull(16) ?: return@mapNotNull null
            if (key.isEmpty()) null else key to (value and 0xFFFFFFFFL)
        }.toMap()
        // vc240 loop merge: a per-button colour picked for the old
        // repeat-all / repeat-one buttons carries onto the merged LOOP
        // button, unless LOOP already has its own pick.
        val migrated = parsed.toMutableMap()
        for (prefix in listOf("button.", "buttonActive.")) {
            val loopKey = prefix + PlayerTopRowButton.LOOP.name
            if (loopKey !in migrated) {
                val legacy = parsed[prefix + "REPEAT_ALL"]
                    ?: parsed[prefix + "REPEAT_ONE"]
                if (legacy != null) migrated[loopKey] = legacy
            }
        }
        return migrated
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

/**
 * vc240 stock-video glass tray geometry, pure dp arithmetic shared by
 * the tray layout and its tests. One tray surface holds the controls:
 * portrait is two fixed rows (custom pins wrap, never scroll),
 * landscape one slim fixed row. Every control keeps a 48dp touch
 * cell; only the visible ink shrinks in landscape.
 */
object PlayerTrayGeometry {
    /** Touch cell for every tray control, both orientations. */
    const val TOUCH_CELL_DP = 48

    /** Tray inner padding (portrait all sides; landscape horizontal). */
    const val TRAY_PADDING_DP = 6

    /** Tray side margin in portrait. */
    const val PORTRAIT_MARGIN_DP = 12

    /**
     * Extra landscape side inset beyond the system bars, applied to
     * BOTH sides so the end controls clear the gesture strip whichever
     * way the phone is rotated.
     */
    const val LANDSCAPE_EXTRA_INSET_DP = 24

    const val PORTRAIT_GAP_DP = 8
    const val LANDSCAPE_GAP_DP = 4

    /** Portrait wraps after six controls at the very most. */
    const val PORTRAIT_MAX_PER_ROW = 6

    /** Landscape bottom chrome: transport row visual height. */
    const val LANDSCAPE_TRANSPORT_DP = 56

    /** Landscape bottom chrome: seek row touch height (40dp ink). */
    const val LANDSCAPE_SEEK_DP = 48

    /** Landscape bottom column vertical padding, top and bottom. */
    const val LANDSCAPE_BOTTOM_PADDING_DP = 2

    /**
     * Width of one tray cell. Icon-only controls are one touch cell;
     * labelled chips (speed, Fit, timer countdown, video scale, seek
     * interval, queue) grow with their label at a safe 13sp estimate
     * (8dp per character), so the packing maths never under-counts a
     * chip and clips its neighbour.
     */
    fun cellWidthDp(label: String?, landscape: Boolean): Int {
        if (label == null) return TOUCH_CELL_DP
        val chipPadding = if (landscape) 8 else 10
        val glyph = if (landscape) 20 else 22
        val gap = if (landscape) 4 else 6
        return max(TOUCH_CELL_DP, chipPadding * 2 + glyph + gap + label.length * 8)
    }

    /** Usable tray width in portrait: screen minus margins and padding. */
    fun portraitInnerWidthDp(screenWidthDp: Int): Int =
        screenWidthDp - 2 * PORTRAIT_MARGIN_DP - 2 * TRAY_PADDING_DP

    /**
     * Usable tray width in landscape: screen minus the system-bar
     * insets (either side, rotation-proof), the extra gesture inset
     * on both sides, and the tray padding.
     */
    fun landscapeInnerWidthDp(
        screenWidthDp: Int,
        startInsetDp: Int,
        endInsetDp: Int
    ): Int = screenWidthDp - startInsetDp - endInsetDp -
        2 * (PORTRAIT_MARGIN_DP + LANDSCAPE_EXTRA_INSET_DP) - 2 * TRAY_PADDING_DP

    /**
     * Greedy fixed-row packing (the FlowRow contract): controls keep
     * their order, a row takes cells while they fit [innerWidthDp]
     * and [maxPerRow], the rest wrap to the next row. Nothing is
     * dropped, scrolled or clipped; a single cell wider than the
     * tray still gets its own row.
     */
    fun rows(
        cellWidthsDp: List<Int>,
        innerWidthDp: Int,
        gapDp: Int,
        maxPerRow: Int
    ): List<List<Int>> {
        val result = mutableListOf<List<Int>>()
        var row = mutableListOf<Int>()
        var rowWidth = 0
        cellWidthsDp.forEachIndexed { index, width ->
            val needed = if (row.isEmpty()) width else rowWidth + gapDp + width
            if (row.isNotEmpty() && (needed > innerWidthDp || row.size >= maxPerRow)) {
                result += row
                row = mutableListOf()
                rowWidth = 0
            }
            rowWidth = if (row.isEmpty()) width else rowWidth + gapDp + width
            row += index
        }
        if (row.isNotEmpty()) result += row
        return result
    }

    /**
     * Tray height for [rowCount] rows. Portrait pads 6dp top/bottom
     * (two rows = 116dp); landscape is one 48dp touch band with the
     * 36dp ink centred inside it, wrapping rows 4dp apart.
     */
    fun trayHeightDp(rowCount: Int, landscape: Boolean): Int {
        if (rowCount <= 0) return 0
        return if (landscape) {
            rowCount * TOUCH_CELL_DP + (rowCount - 1) * LANDSCAPE_GAP_DP
        } else {
            2 * TRAY_PADDING_DP + rowCount * TOUCH_CELL_DP +
                (rowCount - 1) * PORTRAIT_GAP_DP
        }
    }

    /** Whole landscape bottom band while chrome shows (<= 110dp). */
    fun landscapeBottomBandDp(): Int =
        2 * LANDSCAPE_BOTTOM_PADDING_DP + LANDSCAPE_TRANSPORT_DP + LANDSCAPE_SEEK_DP
}
