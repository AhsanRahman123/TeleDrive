package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Note 11 — the bounded LRU behind the PDF rendered-page cache
 * (PdfPageCache.kt), tested with plain strings (sizeOf = length) so the
 * eviction policy is pinned without android.graphics.Bitmap: byte bound,
 * count bound, access-order eviction, and the evict callback the PDF
 * route uses to recycle bitmaps.
 */
class PdfPageCacheTest {

    private fun cache(
        maxBytes: Long = 1000,
        maxPages: Int = 100,
        evicted: MutableList<String> = mutableListOf()
    ) = BoundedLruCache<Int, String>(
        maxBytes = maxBytes,
        maxPages = maxPages,
        sizeOf = { it.length.toLong() },
        onEvict = { evicted += it }
    )

    private fun page(ch: Char, bytes: Int) = ch.toString().repeat(bytes)

    @Test
    fun `byte bound evicts the least recently used page`() {
        val evicted = mutableListOf<String>()
        val cache = cache(maxBytes = 100, evicted = evicted)
        cache.put(0, page('a', 40))
        cache.put(1, page('b', 40))
        cache.put(2, page('c', 40)) // 120 > 100: page 0 goes
        assertNull(cache.get(0))
        assertEquals(page('b', 40), cache.get(1))
        assertEquals(page('c', 40), cache.get(2))
        assertEquals(80L, cache.byteSize)
        assertEquals(listOf(page('a', 40)), evicted)
    }

    @Test
    fun `getting a page refreshes its recency`() {
        val evicted = mutableListOf<String>()
        val cache = cache(maxBytes = 100, evicted = evicted)
        cache.put(0, page('a', 40))
        cache.put(1, page('b', 40))
        cache.get(0) // page 0 is now the most recently used
        cache.put(2, page('c', 40)) // so page 1 is evicted, not page 0
        assertEquals(page('a', 40), cache.get(0))
        assertNull(cache.get(1))
        assertEquals(listOf(page('b', 40)), evicted)
    }

    @Test
    fun `count bound evicts beyond the page limit`() {
        val evicted = mutableListOf<String>()
        val cache = cache(maxPages = 2, evicted = evicted)
        cache.put(0, page('a', 1))
        cache.put(1, page('b', 1))
        cache.put(2, page('c', 1))
        assertEquals(2, cache.size)
        assertNull(cache.get(0))
        assertEquals(listOf(page('a', 1)), evicted)
    }

    @Test
    fun `replacing a page does not double count or evict itself`() {
        val evicted = mutableListOf<String>()
        val cache = cache(maxBytes = 100, evicted = evicted)
        cache.put(0, page('a', 60))
        cache.put(0, page('b', 60))
        assertEquals(1, cache.size)
        assertEquals(60L, cache.byteSize)
        assertEquals(page('b', 60), cache.get(0))
        // vc205: the REPLACED value is reported through onEvict exactly
        // once (below) — the pre-vc205 code dropped it silently, which
        // leaked the replaced bitmap and its global-budget
        // reservation. What this test still pins from the original:
        // the just-stored value is never its own eviction victim and
        // the byte count is not doubled.
        assertEquals(listOf(page('a', 60)), evicted)
    }

    // vc205: evictUnpinned frees exactly the entries no page is
    // displaying — the make-room step before a budget-tight render.
    @Test
    fun `evictUnpinned frees only unpinned entries`() {
        val evicted = mutableListOf<String>()
        val cache = BoundedLruCache<Int, String>(
            maxBytes = 1000,
            maxPages = 100,
            sizeOf = { it.length.toLong() },
            onEvict = { evicted += it },
            isPinnedKey = { it == 1 }
        )
        cache.put(0, page('a', 10))
        cache.put(1, page('b', 10)) // pinned (displayed)
        cache.put(2, page('c', 10))
        assertEquals(2, cache.evictUnpinned())
        assertEquals(1, cache.size)
        assertEquals(page('b', 10), cache.get(1))
        assertEquals(10L, cache.byteSize)
        assertEquals(listOf(page('a', 10), page('c', 10)), evicted)
        // Nothing left to free: a second call is a no-op.
        assertEquals(0, cache.evictUnpinned())
    }

    @Test
    fun `a single oversized page is kept`() {
        // One page bigger than the whole byte bound still stays: evicting
        // the only entry would make the cache useless for large pages.
        val cache = cache(maxBytes = 10)
        cache.put(0, page('a', 50))
        assertEquals(1, cache.size)
        assertEquals(page('a', 50), cache.get(0))
    }

    // vc189 Note 11: the bucket is part of the key. A page's base render
    // (bucket 0) and its settled hi-res render (bucket 20) coexist, and
    // neither lookup can return the other's bitmap. PLANTED FAILURE:
    // if PdfPageKey ever collapsed to the page index alone, the second
    // put would replace the first and the base lookup below would
    // return the hi-res string — this test would fail.
    @Test
    fun `bucket keys keep base and hi-res renders of one page apart`() {
        val cache = BoundedLruCache<PdfPageKey, String>(
            maxBytes = 1000,
            maxPages = 100,
            sizeOf = { it.length.toLong() }
        )
        cache.put(PdfPageKey(pageIndex = 3, bucketTenths = 0), "base")
        cache.put(PdfPageKey(pageIndex = 3, bucketTenths = 20), "hires")
        assertEquals(2, cache.size)
        assertEquals("base", cache.get(PdfPageKey(3, 0)))
        assertEquals("hires", cache.get(PdfPageKey(3, 20)))
        assertNull(cache.get(PdfPageKey(3, 25)))
        assertNull(cache.get(PdfPageKey(4, 0)))
    }

    @Test
    fun `region keys keep two regions of one page and bucket apart`() {
        val cache = BoundedLruCache<PdfPageKey, String>(
            maxBytes = 1000,
            maxPages = 100,
            sizeOf = { it.length.toLong() }
        )
        cache.put(PdfPageKey(3, 40, regionKey = 85), "top")
        cache.put(PdfPageKey(3, 40, regionKey = 170), "bottom")
        assertEquals("top", cache.get(PdfPageKey(3, 40, 85)))
        assertEquals("bottom", cache.get(PdfPageKey(3, 40, 170)))
        // A full-page entry (regionKey -1) is a third, distinct entry.
        assertNull(cache.get(PdfPageKey(3, 40, -1)))
    }

    // vc189 Note 11: the split budgets are independent caches — filling
    // and evicting the hi-res cache must never touch a base entry.
    @Test
    fun `hi-res cache eviction never touches the base cache`() {
        val baseEvicted = mutableListOf<String>()
        val baseCache = BoundedLruCache<PdfPageKey, String>(
            maxBytes = 100,
            maxPages = 100,
            sizeOf = { it.length.toLong() },
            onEvict = { baseEvicted += it }
        )
        val hiResCache = BoundedLruCache<PdfPageKey, String>(
            maxBytes = 30,
            maxPages = 100,
            sizeOf = { it.length.toLong() }
        )
        baseCache.put(PdfPageKey(0, 0), page('a', 40))
        hiResCache.put(PdfPageKey(0, 20), page('b', 20))
        hiResCache.put(PdfPageKey(1, 20), page('c', 20)) // over 30: evicts b
        assertNull(hiResCache.get(PdfPageKey(0, 20)))
        assertEquals(page('a', 40), baseCache.get(PdfPageKey(0, 0)))
        assertTrue(baseEvicted.isEmpty())
    }

    // vc191 Note 9: eviction must never recycle a bitmap a page is
    // currently displaying — pinned keys are skipped, and if every
    // other entry is pinned the bounds yield instead of evicting one.
    @Test
    fun `pinned entries are never evicted`() {
        val evicted = mutableListOf<String>()
        val cache = BoundedLruCache<Int, String>(
            maxBytes = 100,
            maxPages = 100,
            sizeOf = { it.length.toLong() },
            onEvict = { evicted += it },
            isPinnedKey = { it == 0 }
        )
        cache.put(0, page('a', 40)) // pinned (displayed)
        cache.put(1, page('b', 40))
        cache.put(2, page('c', 40)) // 120 > 100: page 1 goes, NOT pinned page 0
        assertEquals(page('a', 40), cache.get(0))
        assertNull(cache.get(1))
        assertEquals(page('c', 40), cache.get(2))
        assertEquals(listOf(page('b', 40)), evicted)
    }

    @Test
    fun `bounds yield when every other entry is pinned`() {
        val evicted = mutableListOf<String>()
        val cache = BoundedLruCache<Int, String>(
            maxBytes = 50,
            maxPages = 100,
            sizeOf = { it.length.toLong() },
            onEvict = { evicted += it },
            isPinnedKey = { it == 0 }
        )
        cache.put(0, page('a', 40)) // pinned
        cache.put(1, page('b', 40)) // 80 > 50, but the only victim would be pinned
        assertEquals(page('a', 40), cache.get(0))
        assertEquals(page('b', 40), cache.get(1))
        assertEquals(80L, cache.byteSize)
        assertTrue(evicted.isEmpty())
    }

    @Test
    fun `a put never evicts the entry it just stored`() {
        val evicted = mutableListOf<String>()
        val cache = cache(maxBytes = 50, evicted = evicted)
        cache.put(0, page('a', 40))
        // The new entry alone exceeds what fits beside page 0 under the
        // bound; page 0 is the victim, never the just-stored page 1.
        cache.put(1, page('b', 40))
        assertNull(cache.get(0))
        assertEquals(page('b', 40), cache.get(1))
        assertEquals(listOf(page('a', 40)), evicted)
    }

    @Test
    fun `clear evicts everything exactly once`() {
        val evicted = mutableListOf<String>()
        val cache = cache(evicted = evicted)
        cache.put(0, page('a', 10))
        cache.put(1, page('b', 10))
        cache.clear()
        assertEquals(0, cache.size)
        assertEquals(0L, cache.byteSize)
        assertEquals(listOf(page('a', 10), page('b', 10)), evicted)
        // A second clear has nothing left to report.
        cache.clear()
        assertEquals(2, evicted.size)
    }
}
