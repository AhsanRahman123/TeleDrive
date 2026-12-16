package com.drdisagree.teledrive.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc242 minimal-footprint maintenance planners: TTL expiry and LRU cap
 * eviction for every cache pile, with recently-used entries protected so
 * a live session (streaming, browsing thumbs) is never evicted under
 * the user. Pure plans; deletion lives in CacheRepositoryImpl.
 */
class CacheMaintenanceTest {

    private fun entry(path: String, size: Long, lastAccessAt: Long) =
        MaintenanceEntry(path = path, sizeBytes = size, lastAccessAt = lastAccessAt)

    @Test
    fun `ttl expiry takes only entries older than the ttl`() {
        val now = 100L * 24 * 3600 * 1000
        val entries = listOf(
            entry("fresh", 10, now - 1_000),
            entry("week-old", 10, now - PREVIEW_STREAM_TTL_MS - 1),
            entry("exactly-ttl", 10, now - PREVIEW_STREAM_TTL_MS),
            entry("ancient", 10, 0L)
        )
        assertEquals(
            listOf("week-old", "ancient"),
            planTtlExpiry(entries, nowMs = now, ttlMs = PREVIEW_STREAM_TTL_MS)
        )
    }

    @Test
    fun `cap eviction is lru first and stops at the cap`() {
        val entries = listOf(
            entry("oldest", 100, 1),
            entry("mid", 100, 2),
            entry("newest", 100, 3)
        )
        assertEquals(
            listOf("oldest", "mid"),
            planCapEviction(entries, totalBytes = 300, capBytes = 100)
        )
        assertTrue(planCapEviction(entries, totalBytes = 100, capBytes = 100).isEmpty())
        assertTrue(planCapEviction(entries, totalBytes = 50, capBytes = 100).isEmpty())
    }

    @Test
    fun `cap eviction never takes protected recent entries`() {
        val entries = listOf(
            entry("playing-now", 100, 1),
            entry("old", 100, 2),
            entry("newest", 100, 3)
        )
        // Even though it is LRU-first, the protected entry survives;
        // eviction takes the next oldest instead.
        assertEquals(
            listOf("old"),
            planCapEviction(
                entries, totalBytes = 300, capBytes = 200,
                protectedPaths = setOf("playing-now")
            )
        )
    }

    @Test
    fun `recent protection window covers a live session`() {
        val now = 10_000_000L
        assertTrue(isRecentlyUsed(now - 1_000, now))
        assertTrue(isRecentlyUsed(now - RECENT_USE_PROTECT_MS + 1, now))
        assertFalse(isRecentlyUsed(now - RECENT_USE_PROTECT_MS - 1, now))
    }

    @Test
    fun `caps are generous for a session but bounded`() {
        // Thumbnail cap holds a 1,892-image folder's thumbs with room.
        assertTrue(THUMBNAIL_CACHE_CAP_BYTES >= 128L * 1024 * 1024)
        assertTrue(ARCHIVE_THUMBNAIL_CACHE_CAP_BYTES in 1..THUMBNAIL_CACHE_CAP_BYTES)
        assertTrue(OTHER_CACHE_CAP_BYTES in 1..64L * 1024 * 1024)
        assertTrue(PREVIEW_STREAM_TTL_MS >= 7L * 24 * 3600 * 1000)
        assertTrue(CODE_CACHE_CLEAR_THRESHOLD_BYTES > 0)
    }

    @Test
    fun `index compaction threshold needs real free pages`() {
        assertFalse(shouldCompactIndex(freePages = 0, pageCount = 10_000))
        assertFalse(shouldCompactIndex(freePages = 100, pageCount = 10_000))
        assertTrue(shouldCompactIndex(freePages = 2_000, pageCount = 10_000))
        assertFalse(shouldCompactIndex(freePages = 2_000, pageCount = 0))
    }
}
