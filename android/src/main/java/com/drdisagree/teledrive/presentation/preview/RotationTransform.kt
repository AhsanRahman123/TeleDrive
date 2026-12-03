package com.drdisagree.teledrive.presentation.preview

/**
 * vc191 Note 11 — the rotation/coordinate layer around the frozen
 * pinch engine (ZoomableImage.kt).
 *
 * The defect, proven from the pre-fix code: Telephoto computes its
 * fit, its pan bounds and its focal (centroid) math from the
 * UNROTATED image footprint inside the W x H viewport, while the
 * viewer's graphicsLayer then rotated the rendered result. At a
 * quarter turn the displayed footprint is the transpose of the
 * footprint the engine planned for, and in a non-square viewport the
 * two frames disagree: the engine allows pan travel of
 * (contentW - W) x (contentH - H) in its own frame, which the
 * rotation displays as travel along the wrong screen axes, short by
 * (H - W) on one axis and long by (H - W) on the other — the finger
 * fights the view, the view runs into blank or wrongly-oriented
 * passages, and pinch focal points land off the finger.
 *
 * The fix never touches the engine: at 90/270 degrees the engine is
 * LAID OUT in the transposed viewport (H x W) and that whole box is
 * rotated by the graphicsLayer, so the engine's own coordinate frame
 * IS the rotated frame — its fit is the rotated fit (the resulting
 * displayed scale is identical to the old fit-scale compensation:
 * both are min(W / imageH, H / imageW)), its pan bounds are the
 * rotated bounds, and its centroid math happens where the finger is.
 * At 0/180 degrees the layout is the viewport exactly as before.
 *
 * This file is the pure specification of that frame change,
 * host-testable (RotationTransformTest): the vector/point maps below
 * are the display transform the layout+layer composition implements,
 * and the tests prove pan-follows-finger and focal-fixedness for it
 * at every quarter turn.
 *
 * vc200 Item 7: the vc191 layout never delivered this frame on
 * device — the transposed box was requested with Modifier.size,
 * whose preferred size the viewport's constraints coerced to a
 * square (see [coercedPreferredSize]). ZoomableImage requests the
 * box with Modifier.requiredSize now, so the measured engine box is
 * [engineViewportSize] exactly, as specified here.
 */

/** [degrees] normalized into [0, 360). */
internal fun normalizeRotationDegrees(degrees: Int): Int = ((degrees % 360) + 360) % 360

/** True at 90/270 degrees, where the displayed footprint transposes. */
internal fun isQuarterTurnRotation(degrees: Int): Boolean =
    normalizeRotationDegrees(degrees) % 180 != 0

/**
 * The (width, height) the pinch engine must be laid out in for a
 * screen viewport of ([viewportWidth], [viewportHeight]) when the
 * image is rotated by [rotationDegrees]: swapped at quarter turns,
 * unchanged at 0/180. This is the production decision ZoomableImage
 * applies; rotating that transposed box by [rotationDegrees] makes
 * it occupy exactly the screen viewport again.
 */
internal fun engineViewportSize(
    rotationDegrees: Int,
    viewportWidth: Float,
    viewportHeight: Float
): Pair<Float, Float> =
    if (isQuarterTurnRotation(rotationDegrees)) {
        viewportHeight to viewportWidth
    } else {
        viewportWidth to viewportHeight
    }

/**
 * vc200 Item 7 — what a PREFERRED size (Modifier.size) actually
 * becomes inside a parent whose constraints cap it at
 * ([maxWidth], [maxHeight]): each axis is coerced into the incoming
 * constraints ("size is only respected when the incoming constraints
 * allow it" — the requiredSize API doc). This is the rule that
 * silently defeated vc191: the transposed engine box (H x W) asked
 * for with Modifier.size inside the W x H viewport came out as
 * (W x W) — the engine ran in a square frame, not the rotated one.
 * Modelled purely so the defect, and the fix, are pinned by tests:
 * ZoomableImage now requests the engine box with
 * Modifier.requiredSize, whose measured size is exactly
 * [engineViewportSize] (the parent is told a coerced size and the
 * real content is centred on the assigned space, so the box stays
 * concentric with the viewport).
 */
internal fun coercedPreferredSize(
    preferredWidth: Float,
    preferredHeight: Float,
    maxWidth: Float,
    maxHeight: Float
): Pair<Float, Float> =
    preferredWidth.coerceIn(0f, maxWidth) to preferredHeight.coerceIn(0f, maxHeight)

/**
 * The display rotation R(rotation) applied to an engine-frame vector:
 * where an engine-frame displacement appears on screen. Compose's
 * rotationZ is clockwise in screen coordinates (y down), so
 * R(90): (x, y) -> (-y, x) — the engine's +x axis points DOWN the
 * screen, its +y axis points LEFT.
 */
internal fun rotateVector(rotationDegrees: Int, x: Float, y: Float): Pair<Float, Float> =
    when (normalizeRotationDegrees(rotationDegrees)) {
        90 -> -y to x
        180 -> -x to -y
        270 -> y to -x
        else -> x to y
    }

/**
 * The engine-frame pan delta that makes the content follow a finger
 * dragged by ([screenDx], [screenDy]) on screen: the inverse display
 * rotation. At 90 degrees a rightward finger drag must move the
 * content along the engine's -y axis; at 180 both signs flip.
 */
internal fun engineDeltaForScreenDelta(
    rotationDegrees: Int,
    screenDx: Float,
    screenDy: Float
): Pair<Float, Float> = rotateVector(-rotationDegrees, screenDx, screenDy)

/**
 * Maps an engine-frame point to its screen position under the
 * display transform: rotation about the shared centre (the engine
 * box and the screen viewport are concentric by construction — see
 * [engineViewportSize]). ([engineCentreX], [engineCentreY]) is the
 * centre in engine coordinates, ([screenCentreX], [screenCentreY])
 * the centre in screen coordinates.
 */
internal fun engineToScreenPoint(
    rotationDegrees: Int,
    pointX: Float,
    pointY: Float,
    engineCentreX: Float,
    engineCentreY: Float,
    screenCentreX: Float,
    screenCentreY: Float
): Pair<Float, Float> {
    val (rx, ry) = rotateVector(rotationDegrees, pointX - engineCentreX, pointY - engineCentreY)
    return (screenCentreX + rx) to (screenCentreY + ry)
}

/**
 * Where a content point displayed at engine position ([pointX],
 * [pointY]) moves when the engine zooms by [zoomFactor] about the
 * engine-frame focal point ([focalX], [focalY]): the focal point
 * itself does not move, every other point moves radially away from
 * (or toward) it by the factor. This is the engine's own zoom rule,
 * stated purely so the focal-fixedness of the composed transform can
 * be tested at every rotation.
 */
internal fun zoomedDisplayPoint(
    pointX: Float,
    pointY: Float,
    focalX: Float,
    focalY: Float,
    zoomFactor: Float
): Pair<Float, Float> =
    (focalX + (pointX - focalX) * zoomFactor) to (focalY + (pointY - focalY) * zoomFactor)
