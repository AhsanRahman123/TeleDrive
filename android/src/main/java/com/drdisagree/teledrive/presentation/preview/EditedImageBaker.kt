package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/**
 * vc202 Note 14 — the platform half of "the edited image IS the
 * normal image" (the pure algebra is EditedImageOrientation.kt).
 *
 * Given the viewer's edit state, this produces a model the pinch
 * engine treats as an ordinary, unedited image:
 *
 *  - File models (the viewer's normal case: Telegram files, local
 *    files, extracted archive entries): the file is COPIED
 *    byte-for-byte into the cache and the copy's EXIF orientation is
 *    set to the composed value (existing orientation after the edit).
 *    No pixel is decoded or re-encoded, so the bake is a streaming
 *    copy — cheap and lossless even for huge photos — and Telephoto's
 *    EXIF-aware sub-sampling decoder renders the copy at full
 *    resolution with the transform already inside, exactly as it
 *    renders a camera photo whose EXIF turns it. The original file is
 *    never touched (the viewer's transforms are view-only, vc183).
 *  - Models with no file to tag (ByteArray payloads, or a file whose
 *    format carries no writable EXIF, e.g. GIF): the pixels
 *    themselves are baked into a Bitmap with the same composed
 *    orientation, decoded at a bounded size (see
 *    [MAX_BAKED_BITMAP_PIXELS]) so a huge image cannot OOM the
 *    viewer; the engine then shows that bitmap as a normal image.
 *    A GIF baked this way shows its first frame — the documented
 *    cost of editing an animation, whose alternative was the broken
 *    layer transform.
 *
 * Returns the baked model (a File or a Bitmap), or null when no bake
 * is possible (undecodable bytes, unsupported model); the caller then
 * keeps showing the unedited image rather than failing the viewer.
 * Runs on a background dispatcher (the caller arranges that).
 */
internal fun bakeEditedImageModel(
    context: Context,
    model: Any,
    editRotationDegrees: Int,
    mirrorHorizontally: Boolean,
    mirrorVertically: Boolean
): Any? {
    val sourceFile = when (model) {
        is File -> model
        is String -> File(model).takeIf { it.isFile }
        else -> null
    }
    if (sourceFile != null) {
        bakeEditedFileCopy(context, sourceFile, editRotationDegrees, mirrorHorizontally, mirrorVertically)
            ?.let { return it }
        // The EXIF route failed (unsupported format): fall through to
        // the pixel bake from the same file's bytes.
        return bakeEditedBitmap(
            decode = { decodeBoundedBitmap(sourceFile.readBytes()) },
            readExistingOrientation = { readExifOrientation(sourceFile) },
            editRotationDegrees = editRotationDegrees,
            mirrorHorizontally = mirrorHorizontally,
            mirrorVertically = mirrorVertically
        )
    }
    if (model is ByteArray) {
        return bakeEditedBitmap(
            decode = { decodeBoundedBitmap(model) },
            readExistingOrientation = {
                runCatching {
                    ExifInterface(model.inputStream())
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            },
            editRotationDegrees = editRotationDegrees,
            mirrorHorizontally = mirrorHorizontally,
            mirrorVertically = mirrorVertically
        )
    }
    return null
}

/**
 * The EXIF route: copy [source] into the preview-transform cache with
 * its orientation tag set to the composed value. The copy is keyed by
 * the source's identity (path, length, mtime) and the target
 * orientation, so re-entering the same edit reuses it. Returns null
 * when the format cannot carry the tag or any IO step fails.
 */
private fun bakeEditedFileCopy(
    context: Context,
    source: File,
    editRotationDegrees: Int,
    mirrorHorizontally: Boolean,
    mirrorVertically: Boolean
): File? = runCatching {
    val existing = readExifOrientation(source)
    val composed = composedExifOrientation(
        existingOrientation = existing,
        editRotationDegrees = editRotationDegrees,
        mirrorHorizontally = mirrorHorizontally,
        mirrorVertically = mirrorVertically
    )
    val dir = File(context.cacheDir, EDITED_PREVIEW_CACHE_DIR).apply { mkdirs() }
    val extension = source.extension.ifBlank { "img" }
    val target = File(
        dir,
        "edited_${source.absolutePath.hashCode().toUInt()}" +
            "_${source.length()}_${source.lastModified()}_o$composed.$extension"
    )
    if (!target.isFile || target.length() != source.length()) {
        source.inputStream().use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        val exif = ExifInterface(target)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, composed.toString())
        exif.saveAttributes()
        pruneEditedPreviewCache(dir, keep = target)
    }
    target
}.getOrNull()

/**
 * vc263: edited previews are full-size copies; the pile gets a
 * 64 MB byte cap (mirrors EDITED_PREVIEW_CAP_BYTES maintenance).
 * Oldest go first; the just-baked file is never pruned.
 */
private const val EDITED_PREVIEW_MAX_BYTES = 64L * 1024 * 1024

private fun pruneEditedPreviewCache(dir: File, keep: File) {
    val files = dir.listFiles()?.filter { it.isFile } ?: return
    var remaining = files.sumOf { it.length() }
    for (file in files.sortedBy { it.lastModified() }) {
        if (remaining <= EDITED_PREVIEW_MAX_BYTES) break
        if (file.absolutePath == keep.absolutePath) continue
        val size = file.length()
        if (file.delete()) remaining -= size
    }
}

private fun readExifOrientation(file: File): Int = runCatching {
    ExifInterface(file)
        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

/** Pixel ceiling for the bitmap bake: ~16.7 MP, a 67 MB ARGB bitmap at most. */
private const val MAX_BAKED_BITMAP_PIXELS = 4096 * 4096

/**
 * Decodes [bytes] at the largest power-of-two sample size that keeps
 * the result within [MAX_BAKED_BITMAP_PIXELS] (the two-pass decode
 * BitmapFactory requires for sampling). Returns null for
 * undecodable bytes.
 */
private fun decodeBoundedBitmap(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize * (bounds.outHeight / sampleSize) > MAX_BAKED_BITMAP_PIXELS) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    )
}

/**
 * The pixel bake: decode (bounded), then apply the composed
 * orientation to the raw pixels — flip horizontally first (if the
 * composed value flips), then rotate clockwise, the same order the
 * EXIF path declares.
 */
private fun bakeEditedBitmap(
    decode: () -> Bitmap?,
    readExistingOrientation: () -> Int,
    editRotationDegrees: Int,
    mirrorHorizontally: Boolean,
    mirrorVertically: Boolean
): Bitmap? = runCatching {
    val source = decode() ?: return null
    val composed = composedExifOrientation(
        existingOrientation = readExistingOrientation(),
        editRotationDegrees = editRotationDegrees,
        mirrorHorizontally = mirrorHorizontally,
        mirrorVertically = mirrorVertically
    )
    val (theta, flipped) = decomposeExifOrientation(composed)
    if (theta == 0 && !flipped) return source
    // Point order must match the EXIF display transform: flip first,
    // then rotate. android.graphics.Matrix post* calls apply to
    // points in posting order (first posted, first applied — the
    // order Telephoto's own EXIF tile painter, createRotationMatrix,
    // relies on: its translate, flip, rotate sequence only lands
    // tiles correctly read that way), so the flip is posted first.
    val matrix = Matrix()
    if (flipped) matrix.postScale(-1f, 1f)
    matrix.postRotate(theta.toFloat())
    // Map the source rect through the matrix and re-anchor the
    // (possibly negative) origin at (0, 0) of the new bitmap.
    val rect = android.graphics.RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
    matrix.mapRect(rect)
    matrix.postTranslate(-rect.left, -rect.top)
    Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}.getOrNull()

private const val EDITED_PREVIEW_CACHE_DIR = "edited-preview"
