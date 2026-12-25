package com.drdisagree.teledrive.core.media

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc265 speed standard: latency-corrected never-backwards clock,
 * generation counters, budgeted lyrics cache. Clean-room. */
class LyricsClockVc265Test {

    @Test
    fun latencySubtractedAndExtrapolationCapped() {
        val clock = LyricsClock()
        clock.sample(positionMs = 10_000, sampledAtMs = 0, isPlaying = true, outputLatencyMs = 120)
        assertEquals(9_880L, clock.positionAt(0))
        assertEquals(9_980L, clock.positionAt(100))
        // Extrapolation caps at 250 ms past the sample.
        assertEquals(10_130L, clock.positionAt(10_000))
    }

    @Test
    fun neverRunsBackwardsOnSmallCorrection() {
        val clock = LyricsClock()
        clock.sample(10_000, 0, isPlaying = true)
        assertEquals(10_200L, clock.positionAt(200))
        // Next sample says truth is slightly behind prediction.
        clock.sample(10_150, 200, isPlaying = true)
        val shown = clock.positionAt(200)
        assertTrue("clock must not run backwards: $shown", shown >= 10_200L)
        assertTrue(clock.positionAt(300) >= shown)
    }

    @Test
    fun largeErrorSnapsAndPauseFreezes() {
        val clock = LyricsClock()
        clock.sample(10_000, 0, isPlaying = true)
        clock.positionAt(100)
        clock.sample(60_000, 100, isPlaying = true)
        assertEquals(60_000L, clock.positionAt(100))
        clock.sample(60_100, 200, isPlaying = false)
        assertEquals(clock.positionAt(200), clock.positionAt(5_000))
        clock.reset()
        assertEquals(0L, clock.positionAt(5_000))
    }

    @Test
    fun presentationLeadCappedAndSpeedScaled() {
        val clock = LyricsClock()
        // Lead 200 capped to 120, speed 1.5 -> +180 ahead.
        clock.sample(
            10_000, 0, isPlaying = true,
            presentationLeadMs = 200, playbackSpeed = 1.5f
        )
        assertEquals(10_180L, clock.positionAt(0))
    }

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
