package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * vc265 speed rules, cover side: hard-budgeted caches for the tiny
 * blurred cover wash and the cover palette, plus a bounded artwork
 * decode. Budgets live in PlayerSpeedRules.kt; a song change bumps
 * the generation gate in AltAudioPlayer so stale work never lands
 * on the new song's caches.
 */
internal object PlayerCoverCache {
    /** Tiny pre-blurred wash per song (at most 64x64 px each). */
    val wash = BoundedCache<String, ImageBitmap>(
        maxEntries = COVER_WASH_CACHE_MAX_ENTRIES,
        maxBytes = COVER_WASH_CACHE_MAX_BYTES,
        sizeOf = { bitmap -> bitmap.width.toLong() * bitmap.height.toLong() * 4L }
    )

    /** Dominant cover colour per song. */
    val palette = BoundedCache<String, Color>(
        maxEntries = PALETTE_CACHE_MAX_ENTRIES,
        maxBytes = PALETTE_CACHE_MAX_BYTES,
        sizeOf = { 16L }
    )

    /** Cached lyric layouts, keyed song/width/text-size. */
    val lyricLayouts = LyricLayoutCache()
}

/** Cache identity for one song's artwork bytes. */
internal fun artworkCacheKey(fileId: String, artworkBytes: ByteArray?): String =
    if (artworkBytes == null) {
        "$fileId:none"
    } else {
        "$fileId:${artworkBytes.size}:${artworkBytes.contentHashCode()}"
    }

/**
 * Decode embedded artwork bounded to [ARTWORK_MAX_EDGE_PX]: bounds
 * first, then a sampled decode, so a 3000px embedded cover never
 * lands in memory at full size for a 360dp slot.
 */
internal fun decodeArtworkBounded(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = artworkDecodeSampleSize(bounds.outWidth, bounds.outHeight)
    }
    return runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()
}

/**
 * The cover wash: downscale to at most 64px, box-blur that tiny
 * bitmap once, cache it per song, stretch it behind the player.
 * Replaces the old full-size cover under a full-screen 80dp
 * RenderEffect blur (and works pre-Android-12, where the wash used
 * to fall back to a plain gradient).
 */
internal fun buildCoverWash(source: Bitmap): ImageBitmap {
    val (width, height) = coverWashSize(source.width, source.height)
    val small = Bitmap.createScaledBitmap(source, width, height, true)
    val pixels = IntArray(width * height)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    val blurred = boxBlurArgb(pixels, width, height, radius = 6, passes = 2)
    return Bitmap.createBitmap(blurred, width, height, Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}
