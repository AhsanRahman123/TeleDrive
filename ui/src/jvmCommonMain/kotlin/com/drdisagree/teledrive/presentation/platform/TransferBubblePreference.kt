package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.defaultWidgetColour

/** The transfer widget's shell (round 6): the floating bubble, or the bottom strip. */
enum class TransferWidgetStyle { BUBBLE, BOTTOM_STRIP }

/**
 * The transfer widget's colour preset (round 6). [APP_ACCENT] follows
 * the app's Material accent; the rest are fixed colours applied to both
 * shells' surfaces, rings and accents.
 */
enum class TransferWidgetColor { APP_ACCENT, ORANGE, BLUE, GREEN, PURPLE, GRAPHITE }

/**
 * Master switch and appearance for the floating transfer widget.
 *
 * The widget itself is a platform overlay (an in-app chat-head or
 * bottom strip with live transfer progress and controls). This hook
 * exists so the shared Settings screen can offer its controls without
 * knowing about the platform store behind it. Desktop provides an
 * implementation backed by its java.util.prefs store family; Android
 * provides one backed by its DataStore settings store. A platform that
 * provides none (the local stays null) never renders the rows.
 */
interface TransferBubblePreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)

    /** Widget shell choice; defaults keep non-desktop platforms inert. */
    fun widgetStyle(): TransferWidgetStyle = TransferWidgetStyle.BUBBLE
    fun setWidgetStyle(style: TransferWidgetStyle) {}

    /** Widget colour preset; defaults keep non-desktop platforms inert. */
    fun widgetColor(): TransferWidgetColor = TransferWidgetColor.APP_ACCENT
    fun setWidgetColor(color: TransferWidgetColor) {}

    /**
     * vc261 widget family (Clean Card / Capsule / Pranto Island).
     * [supportsWidgetFamily] gates the family settings rows: a
     * platform whose overlay still renders the legacy single
     * shell leaves it false and keeps the style/colour rows.
     */
    fun supportsWidgetFamily(): Boolean = false

    /** Enabled kinds (one, two or all three; empty = all off). */
    fun enabledWidgetKinds(): Set<TransferWidgetKind> = emptySet()
    fun setWidgetKindEnabled(kind: TransferWidgetKind, enabled: Boolean) {}

    /** One widget's colour (preset/own/fade/tone). */
    fun widgetColour(kind: TransferWidgetKind): WidgetColourSpec =
        defaultWidgetColour(kind)
    fun setWidgetColour(kind: TransferWidgetKind, spec: WidgetColourSpec) {}

    /** "Match all colours": the same spec for every widget. */
    fun setWidgetColourForAll(spec: WidgetColourSpec) {}

    /** vc263: is this widget tucked away to its corner tab? */
    fun widgetHidden(kind: TransferWidgetKind): Boolean = false

    /** Show/hide without touching transfers; hiding never pauses. */
    fun setWidgetHidden(kind: TransferWidgetKind, hidden: Boolean) {}

    /** Back to the kind's default place, shown. */
    fun resetWidgetPlacement(kind: TransferWidgetKind) {}

    /**
     * Bumps on every family change (enable/colour), so settings
     * rows re-read instead of showing a stale swatch after a
     * match-all from another widget's dialog. Null = no live rows.
     */
    fun widgetFamilyRevision(): StateFlow<Int>? = null
}

val LocalTransferBubblePreference = staticCompositionLocalOf<TransferBubblePreference?> { null }
