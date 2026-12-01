package com.drdisagree.teledrive.presentation.preview

/**
 * Button zoom for the text/document viewers (vc184 P5), shared pure logic so
 * both platforms step identically. The scale itself is the existing persisted
 * [com.drdisagree.teledrive.domain.model.UserPreferences.textPreviewScale]:
 * one value drives every text surface (EPUB/OOXML extraction, Markdown,
 * plain text/code, subtitles, JSON/XML pretty-print — all of them reach the
 * viewer as text), in the normal route and inside a ZIP alike, so a size
 * chosen in one viewer is the size in all of them.
 *
 * Buttons step by [TEXT_ZOOM_STEP_FACTOR]. The Android text pinch
 * (vc186 A7, rebuilt vc188 in TextPinch.kt) is a separate gesture layer
 * that writes the same value through the same clamp — on the normal route
 * and in the in-zip overlay alike — so buttons and pinch never disagree.
 */
const val TEXT_PREVIEW_SCALE_MIN: Float = 0.7f
const val TEXT_PREVIEW_SCALE_MAX: Float = 3f
const val TEXT_ZOOM_STEP_FACTOR: Float = 1.25f

fun clampTextPreviewScale(scale: Float): Float =
    scale.coerceIn(TEXT_PREVIEW_SCALE_MIN, TEXT_PREVIEW_SCALE_MAX)

/** One zoom-in button press from [scale], clamped at the maximum. */
fun textZoomIn(scale: Float): Float =
    clampTextPreviewScale(scale * TEXT_ZOOM_STEP_FACTOR)

/** One zoom-out button press from [scale], clamped at the minimum. */
fun textZoomOut(scale: Float): Float =
    clampTextPreviewScale(scale / TEXT_ZOOM_STEP_FACTOR)
