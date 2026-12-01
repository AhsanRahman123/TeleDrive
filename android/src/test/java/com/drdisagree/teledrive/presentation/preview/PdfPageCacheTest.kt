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
    ) = BoundedLruCache<String>(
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
        assertTrue(evicted.isEmpty())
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
