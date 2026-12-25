package com.drdisagree.teledrive.presentation.preview

import kotlin.math.ln
import kotlin.math.pow

/**
 * vc269 image-viewer restore: pure decisions behind the four defects
 * in Pranto's vc263 recording. The viewer pieces themselves
 * (filmstrip, side arrows, rotate/flip/trash/info/favourite toolbar,
 * zoom slider) are the vc242 phone-confirmed set and stay; what was
 * broken around them:
 *
 * 1. The chrome stack never hid itself — slider + toolbar + filmstrip
 *    sat over every image until a tap. No auto-hide ever existed.
 * 2. The favourite snackbar padded only for the navigation bar, so it
 *    landed on top of the vc242 filmstrip tray.
 * 3. The zoom slider mapped fraction LINEARLY in user zoom, so on a
 *    camera photo (max user zoom ~30x) the first 10% of travel
 *    quadrupled the picture and half travel was a 15x crop.
 * 4. An unresolved neighbour/settled image page was the full-screen
 *    "Opening…" page, flashing between images on every swipe.
 *
 * Host-tested in ImageChromeLogicTest.
 */

/** Idle time before image chrome hides itself; any touch resets it. */
internal const val IMAGE_CHROME_AUTO_HIDE_MS: Long = 3_500L

/**
 * Auto-hide applies to the settled image page only. Video/audio/doc
 * chrome is locked ground with its own rules; a dialog/sheet or the
 * in-archive overlay keeps chrome put; already-hidden chrome is never
 * resurrected by paging.
 */
internal fun shouldAutoHideImageChrome(
    settledIsImage: Boolean,
    chromeVisible: Boolean,
    dialogOpen: Boolean,
    archivePreviewOpen: Boolean
): Boolean = settledIsImage && chromeVisible && !dialogOpen && !archivePreviewOpen

/**
 * Bottom padding (dp, above the navigation-bar inset the host already
 * applies) that lifts the snackbar clear of the whole bottom chrome
 * stack: bottom margin + filmstrip tray (when shown) + gap + toolbar
 * + gap + zoom slider. Geometry constants are the shared
 * ImageFilmstrip ones, so the stack and the clearance cannot drift.
 */
internal fun imageSnackbarBottomPaddingDp(
    filmstripShown: Boolean,
    isLandscape: Boolean
): Int {
    val tray = if (filmstripShown) filmstripTrayHeightDp(isLandscape) + 8 else 0
    return 16 + tray + 48 + 8 + 40
}

/**
 * Geometric slider map: fraction is a position in log user-zoom
 * space, so equal travel multiplies zoom by an equal factor at every
 * depth (the perceived-zoom law the hold-zoom rate already uses).
 * Fraction 0 = fit (user zoom 1), fraction 1 = [maxUserZoom].
 */
internal fun userZoomForSliderFraction(fraction: Float, maxUserZoom: Float): Float {
    val max = maxUserZoom.coerceAtLeast(1f)
    if (max <= 1f) return 1f
    return max.pow(fraction.coerceIn(0f, 1f))
}

/** Inverse of [userZoomForSliderFraction]: thumb position for a zoom. */
internal fun sliderFractionForUserZoom(userZoom: Float, maxUserZoom: Float): Float {
    val max = maxUserZoom.coerceAtLeast(1f)
    if (max <= 1f) return 0f
    val zoom = userZoom.coerceIn(1f, max)
    return (ln(zoom) / ln(max)).coerceIn(0f, 1f)
}

internal enum class ImageLoadingStyle { THUMBNAIL_BACKDROP, FULL_SCREEN }

/**
 * An image page that is still resolving shows its thumbnail as the
 * page backdrop (the picture itself, soft) with a compact delayed
 * progress pill — never the full-screen Opening page between images.
 * Every other kind keeps its existing loading page exactly.
 */
internal fun imageLoadingStyle(isImage: Boolean): ImageLoadingStyle =
    if (isImage) ImageLoadingStyle.THUMBNAIL_BACKDROP else ImageLoadingStyle.FULL_SCREEN
