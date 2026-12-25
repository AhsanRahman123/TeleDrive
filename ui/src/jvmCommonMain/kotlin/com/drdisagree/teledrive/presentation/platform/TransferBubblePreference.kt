package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

/** The transfer widget's shell: the floating bubble, or the bottom strip. */
enum class TransferWidgetStyle { BUBBLE, BOTTOM_STRIP }

/**
 * The transfer widget's colour preset. [APP_ACCENT] follows
 * the app's Material accent; the rest are fixed colours
 * applied to both shells' rings and accents.
 */
enum class TransferWidgetColor { APP_ACCENT, ORANGE, BLUE, GREEN, PURPLE, GRAPHITE }

/**
 * Master switch and appearance for the floating transfer widget.
 *
 * The widget itself is a platform overlay (the bubble or the
 * bottom strip with live transfer progress; tap opens the
 * Transfers screen). This hook exists so the shared Settings
 * screen can offer its controls without knowing about the
 * platform store behind it. Android provides one backed by
 * its DataStore settings store. A platform that provides none
 * (the local stays null) never renders the rows.
 */
interface TransferBubblePreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)

    /** Widget shell choice; defaults keep other platforms inert. */
    fun widgetStyle(): TransferWidgetStyle = TransferWidgetStyle.BUBBLE
    fun setWidgetStyle(style: TransferWidgetStyle) {}

    /** Widget colour preset; defaults keep other platforms inert. */
    fun widgetColor(): TransferWidgetColor = TransferWidgetColor.APP_ACCENT
    fun setWidgetColor(color: TransferWidgetColor) {}

    /**
     * Bumps when the stored values are rewritten outside
     * Settings (the vc264 family migration), so the rows
     * re-read instead of showing a stale style/colour/switch.
     * Null = no live rows.
     */
    fun widgetRevision(): StateFlow<Int>? = null
}

val LocalTransferBubblePreference = staticCompositionLocalOf<TransferBubblePreference?> { null }
