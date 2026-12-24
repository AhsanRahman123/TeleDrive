package com.drdisagree.teledrive.domain.model

/**
 * The transfer-widget family (2026-12-24, Pranto's picks): Clean
 * Card replaces the bottom strip, Capsule replaces the chat-head
 * bubble, and Pranto Island is the top-centre pill. Any one, two
 * or all three may be enabled at once; each carries its own
 * colour, face tone, dragged position and hidden state. The
 * widgets only read transfer state and call the existing
 * pause/resume/cancel/retry controls — the transfer engine is
 * not involved.
 *
 * Encodings are identical to the PC/shared implementation
 * (slice D, round20261224-widgets) so a later merge keeps one
 * format. Only the legacy inputs differ: Android's legacy style
 * and colour live in its DataStore store, so migration takes the
 * already-mapped legacy kind / colour spec from the caller.
 */
enum class TransferWidgetKind {
    CLEAN_CARD,
    CAPSULE,
    ISLAND
}

/** Widget face: follow the app theme, or pin light / dark. */
enum class WidgetFaceTone {
    AUTO,
    LIGHT,
    DARK
}

/**
 * One widget's colour choice. [preset] is 0..15 for the sixteen
 * preset colours, or -1 for the user's own [customArgb].
 * [fadeArgb] non-zero turns the accent into a two-colour fade
 * from the chosen colour into [fadeArgb].
 */
data class WidgetColourSpec(
    val preset: Int,
    val customArgb: Int = 0,
    val fadeArgb: Int = 0,
    val tone: WidgetFaceTone = WidgetFaceTone.AUTO
)

/**
 * One widget's resting place: centre anchor as fractions of the
 * CONTENT area (on Android: the window above the floating nav /
 * mini-player / selection-bar lift stack), plus its own
 * hidden-to-corner state. Hiding never pauses a transfer; the
 * corner tab brings the widget back to this same anchor.
 */
data class WidgetPlacement(
    val centreX: Float,
    val centreY: Float,
    val hidden: Boolean = false
)

/** Default accent per widget, from the approved colour mock. */
fun defaultWidgetColour(kind: TransferWidgetKind): WidgetColourSpec =
    when (kind) {
        // Blue card, green capsule, orange island.
        TransferWidgetKind.CLEAN_CARD -> WidgetColourSpec(preset = 7)
        TransferWidgetKind.CAPSULE -> WidgetColourSpec(preset = 4)
        TransferWidgetKind.ISLAND -> WidgetColourSpec(preset = 0)
    }

/**
 * Default resting anchor per widget (content-area fractions).
 * Android differs from PC only for the card: the phone content
 * rect is the full width, so the wide card centres low instead
 * of hugging a sidebar-side corner.
 */
fun defaultWidgetPlacement(kind: TransferWidgetKind): WidgetPlacement =
    when (kind) {
        // Wide flat card low and centred.
        TransferWidgetKind.CLEAN_CARD -> WidgetPlacement(0.5f, 0.92f)
        // Floating pill above the card's corner.
        TransferWidgetKind.CAPSULE -> WidgetPlacement(0.82f, 0.72f)
        // Top-centre pill.
        TransferWidgetKind.ISLAND -> WidgetPlacement(0.5f, 0.05f)
    }

/**
 * Enabled set. Empty encoding = not chosen yet, so the legacy
 * single style migrates: strip becomes Clean Card, bubble
 * becomes Capsule (the caller maps its legacy style to
 * [legacyKind]). "NONE" is an explicit all-off choice and must
 * not be confused with the empty migration state.
 */
fun decodeEnabledWidgets(
    encoded: String,
    legacyKind: TransferWidgetKind
): Set<TransferWidgetKind> {
    if (encoded.isBlank()) return setOf(legacyKind)
    if (encoded == "NONE") return emptySet()
    return encoded.split(',')
        .mapNotNull { name ->
            TransferWidgetKind.entries.firstOrNull { it.name == name.trim() }
        }
        .toSet()
}

fun encodeEnabledWidgets(kinds: Set<TransferWidgetKind>): String =
    if (kinds.isEmpty()) {
        "NONE"
    } else {
        TransferWidgetKind.entries.filter { it in kinds }
            .joinToString(",") { it.name }
    }

/**
 * Per-widget colours, encoded "KIND=preset,customArgb,fadeArgb,TONE;…".
 * Malformed entries are dropped, never crash the shell; a kind
 * with no entry uses its default (or the migrated legacy colour
 * for the legacy kind, applied by the caller).
 */
fun decodeWidgetColours(encoded: String): Map<TransferWidgetKind, WidgetColourSpec> {
    if (encoded.isBlank()) return emptyMap()
    val result = mutableMapOf<TransferWidgetKind, WidgetColourSpec>()
    for (entry in encoded.split(';')) {
        val parts = entry.split('=')
        if (parts.size != 2) continue
        val kind = TransferWidgetKind.entries
            .firstOrNull { it.name == parts[0].trim() } ?: continue
        val fields = parts[1].split(',')
        if (fields.size != 4) continue
        val preset = fields[0].toIntOrNull() ?: continue
        val custom = fields[1].toIntOrNull() ?: continue
        val fade = fields[2].toIntOrNull() ?: continue
        val tone = WidgetFaceTone.entries
            .firstOrNull { it.name == fields[3].trim() } ?: WidgetFaceTone.AUTO
        result[kind] = WidgetColourSpec(
            preset = preset.coerceIn(-1, 15),
            customArgb = custom,
            fadeArgb = fade,
            tone = tone
        )
    }
    return result
}

fun encodeWidgetColours(
    colours: Map<TransferWidgetKind, WidgetColourSpec>
): String = TransferWidgetKind.entries
    .filter { it in colours }
    .joinToString(";") { kind ->
        val spec = colours.getValue(kind)
        "${kind.name}=${spec.preset.coerceIn(-1, 15)}," +
            "${spec.customArgb},${spec.fadeArgb},${spec.tone.name}"
    }

/** The colour a widget actually uses: its own entry or its default. */
fun widgetColourFor(
    encoded: String,
    kind: TransferWidgetKind,
    legacySpec: WidgetColourSpec? = null,
    legacyKind: TransferWidgetKind? = null
): WidgetColourSpec = decodeWidgetColours(encoded)[kind]
    ?: (if (kind == legacyKind) legacySpec else null)
    ?: defaultWidgetColour(kind)

/** Replace one widget's colour, keeping the others untouched. */
fun withWidgetColour(
    encoded: String,
    kind: TransferWidgetKind,
    spec: WidgetColourSpec
): String = encodeWidgetColours(decodeWidgetColours(encoded) + (kind to spec))

/** One spec for every widget ("match all colours"). */
fun matchAllWidgetColours(spec: WidgetColourSpec): String =
    encodeWidgetColours(TransferWidgetKind.entries.associateWith { spec })

/**
 * Per-widget placements, encoded "KIND=centreX,centreY,hidden;…"
 * with hidden 0/1. Malformed entries are dropped; non-finite
 * fractions are corruption and drop the entry too.
 */
fun decodeWidgetPlacements(
    encoded: String
): Map<TransferWidgetKind, WidgetPlacement> {
    if (encoded.isBlank()) return emptyMap()
    val result = mutableMapOf<TransferWidgetKind, WidgetPlacement>()
    for (entry in encoded.split(';')) {
        val parts = entry.split('=')
        if (parts.size != 2) continue
        val kind = TransferWidgetKind.entries
            .firstOrNull { it.name == parts[0].trim() } ?: continue
        val fields = parts[1].split(',')
        if (fields.size != 3) continue
        val x = fields[0].toFloatOrNull() ?: continue
        val y = fields[1].toFloatOrNull() ?: continue
        if (!x.isFinite() || !y.isFinite()) continue
        result[kind] = WidgetPlacement(
            centreX = x.coerceIn(0f, 1f),
            centreY = y.coerceIn(0f, 1f),
            hidden = fields[2].trim() == "1"
        )
    }
    return result
}

fun encodeWidgetPlacements(
    placements: Map<TransferWidgetKind, WidgetPlacement>
): String = TransferWidgetKind.entries
    .filter { it in placements }
    .joinToString(";") { kind ->
        val placement = placements.getValue(kind)
        "${kind.name}=${placement.centreX.coerceIn(0f, 1f)}," +
            "${placement.centreY.coerceIn(0f, 1f)}," +
            if (placement.hidden) "1" else "0"
    }

/**
 * The placement a widget actually rests at: its own entry, else
 * the migrated legacy anchor/hidden for the legacy kind, else
 * its default anchor.
 */
fun widgetPlacementFor(
    encoded: String,
    kind: TransferWidgetKind,
    legacyAnchor: Pair<Float, Float>? = null,
    legacyHidden: Boolean = false,
    legacyKind: TransferWidgetKind? = null
): WidgetPlacement = decodeWidgetPlacements(encoded)[kind]
    ?: if (kind == legacyKind && legacyAnchor != null) {
        WidgetPlacement(legacyAnchor.first, legacyAnchor.second, legacyHidden)
    } else {
        defaultWidgetPlacement(kind).copy(
            hidden = kind == legacyKind && legacyHidden
        )
    }

/** Replace one widget's placement, keeping the others untouched. */
fun withWidgetPlacement(
    encoded: String,
    kind: TransferWidgetKind,
    placement: WidgetPlacement
): String = encodeWidgetPlacements(
    decodeWidgetPlacements(encoded) + (kind to placement)
)
