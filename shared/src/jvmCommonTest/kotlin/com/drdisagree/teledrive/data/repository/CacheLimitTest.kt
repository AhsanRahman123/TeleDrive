package com.drdisagree.teledrive.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * vc202 (report 79, note 9): the cache limit said "1.0 GB" while the cache
 * sat at 22.7 GB. The old enforceLimit compared the limit against a total
 * that INCLUDED the Downloaded & streamed (TDLib) pile, but its only
 * victims were DB-indexed entries — when those ran out it simply stopped,
 * leaving the big pile untouched and the limit unenforced.
 *
 * These checks pin the planner that now drives enforceLimit: indexed
 * victims first (least recently used first), and when they cannot reach
 * the limit on their own, the plan must say so and hand the SAME limit to
 * TDLib's own storage control for the Downloaded & streamed pile.
 */
class CacheLimitTest {

    private fun entry(path: String, size: Long) = CacheLimitEntry(path = path, sizeBytes = size)

    @Test
    fun `under the limit plans nothing`() {
        val plan = planCacheLimitEviction(
            totalBytes = 500,
            maxBytes = 1_000,
            indexedEntries = listOf(entry("a", 100)),
            untrackedBytes = 400
        )
        assertTrue(plan.victimPaths.isEmpty())
        assertFalse(plan.needsTelegramLimit)
    }

    @Test
    fun `indexed victims alone can reach the limit`() {
        // Total 900, limit 500: evicting the two oldest indexed entries
        // (200 + 200) reaches it; the Telegram pile is never touched.
        val plan = planCacheLimitEviction(
            totalBytes = 900,
            maxBytes = 500,
            indexedEntries = listOf(entry("old", 200), entry("mid", 200), entry("new", 100)),
            untrackedBytes = 400
        )
        assertEquals(listOf("old", "mid"), plan.victimPaths)
        assertFalse(plan.needsTelegramLimit)
    }

    @Test
    fun `when indexed victims run out the plan hands the limit to Telegram storage`() {
        // The note-9 shape: total 22_700, limit 1_000, only 300 of indexed
        // entries exist — the rest is the Downloaded & streamed pile, which
        // only TDLib's own storage control can shrink.
        val plan = planCacheLimitEviction(
            totalBytes = 22_700,
            maxBytes = 1_000,
            indexedEntries = listOf(entry("only", 300)),
            untrackedBytes = 22_400
        )
        assertEquals(listOf("only"), plan.victimPaths)
        assertTrue(plan.needsTelegramLimit)
        assertEquals(1_000L, plan.telegramLimitBytes)
    }

    @Test
    fun `no indexed entries at all still bounds the Telegram pile`() {
        val plan = planCacheLimitEviction(
            totalBytes = 5_000,
            maxBytes = 1_000,
            indexedEntries = emptyList(),
            untrackedBytes = 5_000
        )
        assertTrue(plan.victimPaths.isEmpty())
        assertTrue(plan.needsTelegramLimit)
    }

    // vc244: enforcement deferred by transfers must schedule a retry
    // with a fake Telegram client proving the guard held, and a
    // still-over re-measure must schedule one too.
    @Test
    fun `vc244 deferred and still over enforcement schedule capped retries`() = runBlocking {
        val root = Files.createTempDirectory("vc244-enforce").toFile()
        try {
            val tdlib = File(root, "tdlib/files").apply { mkdirs() }
            File(tdlib, "pile.bin").writeBytes(ByteArray(5_000) { 1 })
            val snap = buildCacheSnapshot(
                previewDir = File(root, "previews"),
                thumbnailDir = File(root, "thumbnails"),
                workingDirs = emptyList(),
                tdlibFilesDir = tdlib,
                indexed = emptyList()
            )
            val telegramCalls = mutableListOf<Long>()
            val retries = mutableListOf<Int>()
            fun enforcer(unfinished: Int) = CacheLimitEnforcer(
                maintenance = {},
                snapshot = { snap },
                indexedEntries = { emptyList() },
                deleteIndexed = {},
                unfinishedTransfers = { unfinished },
                enforceTelegramLimit = { telegramCalls += it },
                scheduleRetry = { retries += it; true },
                publish = {}
            )
            val deferred = enforcer(unfinished = 2).enforce(1_000, retryAttempt = 0)
            assertTrue(deferred.deferredByTransfers)
            assertTrue(deferred.retryScheduled)
            assertTrue(telegramCalls.isEmpty())
            assertEquals(listOf(1), retries)

            retries.clear()
            val stillOver = enforcer(unfinished = 0).enforce(1_000, retryAttempt = 0)
            assertEquals(listOf(1_000L), telegramCalls)
            assertTrue(stillOver.stillOverLimit)
            assertEquals(listOf(1), retries)
        } finally {
            root.deleteRecursively()
        }
    }

    // vc244 fixer: retryScheduled must be honest — a scheduler that
    // cannot schedule (desktop) or that throws reports false, and
    // enforcement still returns its outcome instead of escaping.
    @Test
    fun `unscheduled or failing retry reports retryScheduled false`() = runBlocking {
        val root = Files.createTempDirectory("vc244-enforce-honest").toFile()
        try {
            val tdlib = File(root, "tdlib/files").apply { mkdirs() }
            File(tdlib, "pile.bin").writeBytes(ByteArray(5_000) { 1 })
            val snap = buildCacheSnapshot(
                previewDir = File(root, "previews"),
                thumbnailDir = File(root, "thumbnails"),
                workingDirs = emptyList(),
                tdlibFilesDir = tdlib,
                indexed = emptyList()
            )
            fun enforcer(scheduleRetry: (Int) -> Boolean) = CacheLimitEnforcer(
                maintenance = {},
                snapshot = { snap },
                indexedEntries = { emptyList() },
                deleteIndexed = {},
                unfinishedTransfers = { 1 },
                enforceTelegramLimit = {},
                scheduleRetry = scheduleRetry,
                publish = {}
            )
            val noScheduler = enforcer { false }.enforce(1_000, retryAttempt = 0)
            assertTrue(noScheduler.deferredByTransfers)
            assertFalse(noScheduler.retryScheduled)

            val throwing = enforcer { throw IllegalStateException("no worker") }
                .enforce(1_000, retryAttempt = 0)
            assertTrue(throwing.deferredByTransfers)
            assertFalse(throwing.retryScheduled)
        } finally {
            root.deleteRecursively()
        }
    }
}
