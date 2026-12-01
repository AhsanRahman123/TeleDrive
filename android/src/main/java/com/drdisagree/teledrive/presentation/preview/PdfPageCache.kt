package com.drdisagree.teledrive.presentation.preview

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
 * Generic over the value so the eviction policy is host-testable without
 * android.graphics.Bitmap; the PDF route instantiates it with
 * RenderedPage, sizeOf = bitmap byte count, onEvict = bitmap recycle.
 * All operations are synchronized: renders complete on Dispatchers.IO
 * while composition reads on the main thread.
 */
internal class BoundedLruCache<T>(
    private val maxBytes: Long,
    private val maxPages: Int,
    private val sizeOf: (T) -> Long,
    private val onEvict: (T) -> Unit = {}
) {
    private val entries = LinkedHashMap<Int, T>(16, 0.75f, true)
    private var bytes = 0L

    val size: Int
        @Synchronized get() = entries.size

    val byteSize: Long
        @Synchronized get() = bytes

    @Synchronized
    fun get(index: Int): T? = entries[index]

    @Synchronized
    fun put(index: Int, value: T) {
        entries.remove(index)?.let { bytes -= sizeOf(it) }
        entries[index] = value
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
