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
    val regionKey: Int = -1,
    /**
     * vc219: the ordinal of the [com.drdisagree.teledrive.domain.model.PdfEngine]
     * that PRODUCED the cached render (-1 = unspecified, host pins
     * only). Before this, the base-render lookup ignored the engine
     * entirely: after an engine switch, PdfPage's produceState
     * re-ran for the new session, found the OLD engine's bitmap
     * under the same (page, bucket) key, served it as the new
     * engine's page and never re-rendered — the pill said PDFium
     * while the pixels (and the API-31-empty text segments) were
     * still the built-in engine's. With the engine in the key, a
     * switch is a clean miss and the page re-renders through the
     * session actually open; the stale entry is reclaimed by the
     * drained clear / normal eviction.
     */
    val engineKey: Int = -1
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
    private val onEvict: (T) -> Unit = {},
    /**
     * vc191 Note 9: keys whose values are currently DISPLAYED. The PDF
     * route's onEvict recycles bitmaps, and in vc189 a put could evict
     * (and recycle) the very entry a composed page was showing — the
     * ghost/garbage layer, and a crash when the recycled bitmap was
     * drawn. Eviction skips pinned keys entirely; if every other entry
     * is pinned the cache temporarily exceeds its bounds instead
     * (bounded in practice by the few pages on screen). The entry a
     * [put] just stored is likewise never its own victim.
     */
    private val isPinnedKey: (K) -> Boolean = { false }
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
        // vc205: a replaced value is reported through onEvict exactly
        // once, like any other removal. The old code dropped it
        // silently — in the PDF route that leaked the replaced
        // bitmap's native memory AND its global-budget reservation
        // (PdfBitmapBudget) forever. Callers only put on a cache
        // miss, so a replaced value is never the displayed one.
        entries.remove(key)?.let { old ->
            bytes -= sizeOf(old)
            onEvict(old)
        }
        entries[key] = value
        bytes += sizeOf(value)
        while (entries.size > 1 && (bytes > maxBytes || entries.size > maxPages)) {
            // Eldest entry that is neither the just-stored one nor a
            // pinned (displayed) one; if there is none, the bounds
            // yield until a later put — never recycle under a viewer.
            val victim = entries.entries.firstOrNull {
                it.key != key && !isPinnedKey(it.key)
            } ?: break
            entries.remove(victim.key)
            bytes -= sizeOf(victim.value)
            onEvict(victim.value)
        }
    }

    /**
     * vc205: evict every entry that is not pinned (displayed).
     * The PDF route calls this to make room under the global bitmap
     * budget before a render: unpinned entries are by definition not
     * on screen, so recycling them cannot tear a drawn bitmap.
     * Returns how many entries were evicted.
     */
    @Synchronized
    fun evictUnpinned(): Int {
        val victims = entries.entries
            .filter { !isPinnedKey(it.key) }
            .map { it.key to it.value }
        victims.forEach { (key, value) ->
            if (entries.remove(key) != null) {
                bytes -= sizeOf(value)
                onEvict(value)
            }
        }
        return victims.size
    }

    @Synchronized
    fun clear() {
        val evicted = entries.values.toList()
        entries.clear()
        bytes = 0L
        evicted.forEach(onEvict)
    }
}

/**
 * vc205 (report 84 note 3) — the GLOBAL bitmap budget for one PDF
 * viewer: every byte of PDF bitmap memory — base cache, hi-res
 * cache, AND the one render in flight — must be reserved here
 * BEFORE the bitmap is allocated, and is released exactly when the
 * bitmap is recycled (cache eviction / clear / replaced put /
 * discarded render / failed render). Because renders are
 * serialized on the viewer's render mutex and acquire inside it,
 * at most one in-flight reservation exists at a time, and the
 * invariant
 *
 *   reservedBytes == (bytes in base cache) + (bytes in hi-res
 *   cache) + (bytes of the in-flight render, if any)
 *
 * keeps total PDF bitmap memory <= [maxBytes] BY CONSTRUCTION,
 * however the individual caches' own bounds behave. That last
 * clause matters: a cache's own byte bound is NOT a hard bound —
 * [BoundedLruCache.put] rightly refuses to evict pinned
 * (displayed) entries, so two displayed 41 MB hi-res entries
 * (A4 at bucket 2.5) sit in the 64 MB hi-res cache at 82.5 MB,
 * and three at bucket 6's region cap would be 144 MB. The old
 * "48 + 64 = ~112 MB ceiling" was therefore only a statement
 * about unpinned steady state; pinned + in-flight memory was
 * unbounded, which is the vc205 crash arithmetic (see PdfHiRes.kt).
 * With admission control here, a render that does not fit is
 * degraded to a lower resolution (hi-res) or a narrower width
 * (base) instead of exceeding the ceiling.
 *
 * Synchronized: renders complete on Dispatchers.IO while cache
 * evictions (releases) can be triggered from composition.
 */
internal class PdfBitmapBudget(val maxBytes: Long) {
    private var reservedInternal = 0L

    val reservedBytes: Long
        @Synchronized get() = reservedInternal

    val availableBytes: Long
        @Synchronized get() = (maxBytes - reservedInternal).coerceAtLeast(0L)

    /** Atomically reserve [bytes]; false (and no change) if it would exceed [maxBytes]. */
    @Synchronized
    fun tryAcquire(bytes: Long): Boolean {
        if (bytes < 0L || bytes > maxBytes - reservedInternal) return false
        reservedInternal += bytes
        return true
    }

    /** Return a reservation previously acquired. Over-release clamps at zero. */
    @Synchronized
    fun release(bytes: Long) {
        reservedInternal = (reservedInternal - bytes).coerceAtLeast(0L)
    }
}
