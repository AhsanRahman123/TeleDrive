package com.drdisagree.teledrive.core.media

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc265 speed standard: generation counters + budgeted lyrics
 * cache. (The dead shared LyricsClock was removed, bug-hunt H8.) */
class LyricsClockVc265Test {

    @Test
    fun generationCounterDropsStale() {
        val generations = GenerationCounter()
        val first = generations.next()
        val second = generations.next()
        assertFalse(generations.isCurrent(first))
        assertTrue(generations.isCurrent(second))
    }

    @Test
    fun lyricsCacheBudgetEvictsOldest() = runBlocking {
        val dir = Files.createTempDirectory("lyrics-budget-test").toFile()
        try {
            val cache = FileOnlineLyricsCache(
                File(dir, "lyrics"), maxBytes = 10_000, maxEntries = 2
            )
            fun entry(text: String) = CachedOnlineLyrics(
                sourceLabel = "LRCLIB", plainText = text
            )
            cache.put("a", entry("one"))
            Thread.sleep(5)
            cache.put("b", entry("two"))
            Thread.sleep(5)
            cache.put("c", entry("three"))
            assertNull("oldest evicted over entry cap", cache.get("a"))
            assertEquals("two", cache.get("b")!!.plainText)
            assertEquals("three", cache.get("c")!!.plainText)
        } finally {
            dir.deleteRecursively()
        }
    }
}
