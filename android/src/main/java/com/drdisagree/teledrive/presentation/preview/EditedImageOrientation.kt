package com.drdisagree.teledrive.presentation.preview

/**
 * vc202 Note 14 — the edited image IS the normal image: the pure
 * orientation algebra behind the bake (EditedImageBaker.kt).
 *
 * Pranto's prescribed principle: once a photo is mirrored or rotated,
 * the app treats the result as the NORMAL image — the edit changes
 * how the photo looks, never how it behaves. The implementation bakes
 * the edit into the content the pinch engine (Telephoto) sees, as an
 * EXIF orientation on a copy of the file (or, for models without a
 * file, into the decoded pixels), and the engine's own transform
 * state stays at identity. Every gesture — pinch, pan, double-tap,
 * hold-zoom — then runs the exact code path it runs for an unedited
 * photo, because to the engine there is no edit.
 *
 * Why EXIF can carry the whole edit: Telephoto's sub-sampling decoder
 * is itself EXIF-aware (AndroidImageRegionDecoder: "Exif
 * transformations (rotation, flipping) of images are transparent to
 * consumers of ImageRegionDecoder" — tiles are decoded already
 * rotated/flipped, and the image size it reports is the DISPLAYED
 * size). An image whose EXIF says "rotate 90, flip" is, to the
 * engine, simply an image that is that shape — the same way a camera
 * photo shot sideways is a normal photo. The previous approach
 * (vc191/vc200) instead kept the edit in a graphicsLayer around the
 * engine and tried to make the engine's frame match the layer; two
 * device rounds (vc194, vc200 field test) proved the composed frames
 * still fight the finger in every transformed mode, mirror included.
 *
 * The algebra: an EXIF orientation is one of the 8 dihedral
 * transforms. androidx.exifinterface 1.4.2 (the version this app
 * depends on) decomposes a value into (rotationDegrees, isFlipped)
 * with the documented order "flipped horizontally first, and then
 * rotate clockwise" (ExifInterface.getRotationDegrees KDoc, verified
 * against the 1.4.2 source), and Telephoto's tile painter applies
 * exactly that order (flip, then rotate) — so a value's DISPLAY
 * transform is D(v) = RotCW(theta) after FlipH^flip:
 *
 *   value  theta  flipped     value  theta  flipped
 *     1      0      no          5     270      yes
 *     2      0      yes         6      90       no
 *     3    180      no          7      90       yes
 *     4    180      yes         8     270       no
 *
 * The viewer's edit, as the old graphicsLayer applied it to the
 * already-EXIF-displayed image, is E = RotCW(editRotation) after
 * Scale(mirrorH, mirrorV): a graphicsLayer's transform is the
 * platform RenderNode transform, whose documented construction
 * (setTranslate, then preRotate, then preScale) is the matrix
 * T x R x S — scale applies to points first, then rotation. The
 * baked file must therefore carry the value whose
 * display transform is E after D(existing) — [composedExifOrientation]
 * multiplies the two 2x2 signed-permutation matrices and looks the
 * product back up in the table above. All math is exact integer math
 * on quarter turns; there is no floating point anywhere in the bake.
 */

/** A 2x2 signed-permutation matrix: (x, y) -> (a*x + b*y, c*x + d*y), y down. */
private data class Mat(val a: Int, val b: Int, val c: Int, val d: Int) {
    /** this after other: points are transformed by [other] first, then by this. */
    operator fun times(other: Mat): Mat = Mat(
        a = a * other.a + b * other.c,
        b = a * other.b + b * other.d,
        c = c * other.a + d * other.c,
        d = c * other.b + d * other.d
    )
}

private val IDENTITY = Mat(1, 0, 0, 1)
private val FLIP_H = Mat(-1, 0, 0, 1)

/** Clockwise rotation by [degrees] (a multiple of 90) in y-down screen coordinates. */
private fun rotCw(degrees: Int): Mat = when (normalizeRotationDegrees(degrees)) {
    90 -> Mat(0, -1, 1, 0)
    180 -> Mat(-1, 0, 0, -1)
    270 -> Mat(0, 1, -1, 0)
    else -> IDENTITY
}

/** [degrees] normalized into [0, 360). */
internal fun normalizeRotationDegrees(degrees: Int): Int = ((degrees % 360) + 360) % 360

/**
 * The (rotationDegrees, flippedHorizontally) decomposition of an
 * EXIF [orientation] value — androidx.exifinterface 1.4.2's
 * getRotationDegrees()/isFlipped() table, stated purely so the bake
 * is host-testable. Unknown/undefined values decompose as identity,
 * matching androidx's default of ORIENTATION_NORMAL.
 */
internal fun decomposeExifOrientation(orientation: Int): Pair<Int, Boolean> = when (orientation) {
    2 -> 0 to true
    3 -> 180 to false
    4 -> 180 to true
    5 -> 270 to true
    6 -> 90 to false
    7 -> 90 to true
    8 -> 270 to false
    else -> 0 to false
}

/** The EXIF orientation value for a (rotationDegrees, flippedHorizontally) pair; inverse of [decomposeExifOrientation]. */
internal fun exifOrientationValue(rotationDegrees: Int, flippedHorizontally: Boolean): Int =
    when (normalizeRotationDegrees(rotationDegrees) to flippedHorizontally) {
        (0 to true) -> 2
        (180 to false) -> 3
        (180 to true) -> 4
        (270 to true) -> 5
        (90 to false) -> 6
        (90 to true) -> 7
        (270 to false) -> 8
        else -> 1
    }

/** The display transform D(v) of an EXIF value: flip horizontally first (if flipped), then rotate clockwise. */
private fun displayMatrix(orientation: Int): Mat {
    val (theta, flipped) = decomposeExifOrientation(orientation)
    return rotCw(theta) * (if (flipped) FLIP_H else IDENTITY)
}

/**
 * The EXIF orientation a baked copy must carry so the engine displays
 * exactly what the old graphicsLayer showed: the user's edit
 * ([editRotationDegrees] clockwise, [mirrorHorizontally] /
 * [mirrorVertically]) applied on top of the image's existing
 * [existingOrientation]. With no edit this returns
 * [existingOrientation] unchanged (normalized into 1..8); with an
 * identity existing orientation it returns the edit's own value.
 */
internal fun composedExifOrientation(
    existingOrientation: Int,
    editRotationDegrees: Int,
    mirrorHorizontally: Boolean,
    mirrorVertically: Boolean
): Int {
    val scale = Mat(
        a = if (mirrorHorizontally) -1 else 1, b = 0,
        c = 0, d = if (mirrorVertically) -1 else 1
    )
    val edit = rotCw(editRotationDegrees) * scale
    val composed = edit * displayMatrix(existingOrientation)
    for (value in 1..8) {
        if (displayMatrix(value) == composed) return value
    }
    // The dihedral group is closed under composition, so one of the
    // 8 values always matches; reaching here would mean a bug in the
    // tables above, and EditedImageOrientationTest pins all 8x16
    // combinations so it cannot pass silently.
    error("No EXIF orientation for composed transform $composed")
}

/** True when [orientation]'s display transform swaps width and height (quarter turns). */
internal fun exifOrientationSwapsDimensions(orientation: Int): Boolean =
    decomposeExifOrientation(orientation).first % 180 != 0

/** Whether the user's edit (rotation + mirrors) is the identity — no bake needed. */
internal fun isIdentityEdit(
    editRotationDegrees: Int,
    mirrorHorizontally: Boolean,
    mirrorVertically: Boolean
): Boolean =
    normalizeRotationDegrees(editRotationDegrees) == 0 && !mirrorHorizontally && !mirrorVertically
