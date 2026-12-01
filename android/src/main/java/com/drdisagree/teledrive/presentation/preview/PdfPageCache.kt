package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Note 11 — the cache key for one rendered PDF page: the page
 * index plus the render bucket it was rendered at, in tenths of the
 * base width (bucket 0 = the base render at TARGET_WIDTH; 20 = a
 * settled-zoom hi-res render at 2.0x base width). Region renders
 * (above the full-page pixel cap) additionally carry [regionKey],
 * the quantized visible-region code from `pdfRegionKey`; full-page
 * renders use regionKey -1.
 *
 * The bucket is part of the key by contract: a lookup that ignored it
 * could serve a hi-res bitmap where the base render was asked for (or
 * the blurry base where a settled hi-res render exists), which is
 * exactly the "zoomed pages never settle sharp" defect in reverse.
 */
internal data class PdfPageKey(
    val pageIndex: Int,
    val bucketTenths: Int,
    val regionKey: Int = -1
)

/**
 * vc188 Note 11 — a small byte- and count-bounded LRU for rendered PDF
 * pages. Before this, a page's bitmap lived only while the page was
 * composed ("bitmaps are kept only while visible"), so every scroll-back
 * re-rendered through the single render mutex and the first swipes of
 * every direction change felt cold. The cache keeps the most recently
 * used pages so scroll-back is a lookup, not a render.
 *
 * Bounds are part of the contract, not polish: at most [maxPages] entries
 * and at most [maxBytes] total (by [sizeOf]); a single entry larger than
 * the byte bound is still kept while it is the only entry. Evicted and
 * cleared entries are reported through [onEvict] exactly once (the PDF
 * route recycles their bitmaps there). Access-order: [get] refreshes an
 * entry's recency, so the entries evicted are the ones that left the
 * viewport longest ago.
 *
 * Generic over the key and the value so the eviction policy is
 * host-testable without android.graphics.Bitmap; the PDF route
 * instantiates it with RenderedPage, sizeOf = bitmap byte count,
 * onEvict = bitmap recycle. All operations are synchronized: renders
 * complete on Dispatchers.IO while composition reads on the main thread.
 *
 * vc189 Note 11: the key type is now a parameter (the PDF route uses
 * [PdfPageKey]) so a page's base render and its settled-zoom hi-res
 * renders live under different keys and can never be served for each
 * other — with the old page-index-only key a hi-res bitmap could be
 * returned where the base render was asked for, and vice versa.
 */
internal class BoundedLruCache<K, T>(
    private val maxBytes: Long,
    private val maxPages: Int,
    private val sizeOf: (T) -> Long,
    private val onEvict: (T) -> Unit = {}
) {
    private val entries = LinkedHashMap<K, T>(16, 0.75f, true)
    private var bytes = 0L

    val size: Int
        @Synchronized get() = entries.size

    val byteSize: Long
        @Synchronized get() = bytes

    @Synchronized
    fun get(key: K): T? = entries[key]

    @Synchronized
    fun put(key: K, value: T) {
        entries.remove(key)?.let { bytes -= sizeOf(it) }
        entries[key] = value
        bytes += sizeOf(value)
        while (entries.size > 1 && (bytes > maxBytes || entries.size > maxPages)) {
            val eldest = entries.entries.first()
            entries.remove(eldest.key)
            bytes -= sizeOf(eldest.value)
            onEvict(eldest.value)
        }
    }

    @Synchronized
    fun clear() {
        val evicted = entries.values.toList()
        entries.clear()
        bytes = 0L
        evicted.forEach(onEvict)
    }
}
