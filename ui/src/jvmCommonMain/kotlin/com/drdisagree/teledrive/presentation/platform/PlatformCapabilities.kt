package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

interface PlatformCapabilities {

    val supportsAutoBackup: Boolean

    val requiresPermissions: Boolean

    val supportsPullToRefresh: Boolean

    val supportsAppLock: Boolean

    val supportsScreenCaptureBlocking: Boolean

    val supportsDynamicColor: Boolean

    /** Whether returning from an item preview restores the previous collection scroll position. */
    val savesCollectionScrollOnPreview: Boolean get() = false

    /** Android file manager exposes a fixed touch-first bulk-selection action bar. */
    val supportsTouchSelectionActionBar: Boolean get() = false

    /** vc283: Android-only second-login fast-upload proof. */
    val supportsFastUploadProof: Boolean get() = false
}

val LocalPlatformCapabilities = staticCompositionLocalOf<PlatformCapabilities> {
    error("PlatformCapabilities is not provided")
}

/**
 * Requests a physical display mode exposed by Android, rather than changing only app animation
 * timing. Implementations must reject rates that are not present in the display's supported modes.
 */
interface DisplayRefreshRateController {
    fun supportedRates(): Set<Int>

    /** Returns the exact native rate matching the requested option at the current resolution. */
    fun resolveSupportedRefreshRate(refreshRate: Int): Float?

    /** Requests the selected native refresh rate for the Activity window. */
    fun requestRefreshRate(refreshRate: Int): Boolean
}

val LocalDisplayRefreshRateController = staticCompositionLocalOf<DisplayRefreshRateController?> {
    null
}

/**
 * vc284: fast-upload second-login controller (Android only;
 * null on desktop where the rows are hidden). Settings uses
 * it for eager enable, visible state, and the 2FA prompt.
 */
val LocalFastUploadController =
    staticCompositionLocalOf<
        com.drdisagree.teledrive.core.transfer.FastUploadController?
        > { null }
