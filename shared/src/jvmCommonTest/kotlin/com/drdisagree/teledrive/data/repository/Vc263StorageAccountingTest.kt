package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.repository.AppDataBreakdownRow
import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.domain.repository.CacheManagerSummary
import com.drdisagree.teledrive.domain.repository.PlatformStorageStats
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc263 storage slice failing checks (diagnosis 2026-12-24): every
 * clearable pile inside one headline, measured = clearable scope,
 * partial/stale never final, limit holds after drain.
 */
class Vc263StorageAccountingTest {

    private val root: File = Files.createTempDirectory("vc263-storage").toFile()
    private val dataDir = File(root, "data").apply { mkdirs() }
    private val cacheDir = File(dataDir, "cache").apply { mkdirs() }
    private val filesDir = File(dataDir, "files").apply { mkdirs() }

    @After
    fun tearDown() {
        root.setReadable(true, false)
        root.deleteRecursively()
    }

    private fun write(dir: File, name: String, bytes: Int): File {
        dir.mkdirs()
        return File(dir, name).apply { writeBytes(ByteArray(bytes) { 1 }) }
    }

    private fun roots() = AppDataRoots(
        dataDir = dataDir,
        filesDir = filesDir,
        cacheDir = cacheDir,
        codeCacheDir = File(dataDir, "code_cache"),
        externalCacheDirs = listOf(File(root, "ext/cache")),
        externalFilesDirs = listOf(File(root, "ext/files")),
        externalMediaDirs = emptyList()
    )

    @Test
    fun `planted every pile headline is sum and each row is its planted bytes`() {
        // Piles (snapshot scope)
        write(File(cacheDir, "previews"), "p.bin", 100)
        write(File(cacheDir, "thumbnails"), "t.bin", 110)
        write(File(cacheDir, "archive-thumbs"), "a.bin", 120)
        write(File(cacheDir, "staging"), "s.bin", 130)
        val tdlibFiles = File(filesDir, "tdlib/files")
        write(tdlibFiles, "d.bin", 140)
        // Sparse tdlib partial: logical >> allocated.
        val sparse = File(tdlibFiles, "sparse.part").apply { parentFile.mkdirs() }
        RandomAccessFile(sparse, "rw").use { it.setLength(1_000_000) }
        // Non-pile clearable + protected remainder
        write(File(cacheDir, "local-archive-thumbs"), "la.jpg", 200)
        write(File(cacheDir, "edited-preview"), "e.jpg", 210)
        write(File(cacheDir, "upload-thumbs"), "u.jpg", 220)
        write(cacheDir, "local-entry-123.tmp", 230) // cache-root temp
        write(cacheDir, "td-duplicate-x.assembled", 240) // cache-root temp
        write(File(filesDir, "local-copies"), "copy.bin", 250)
        write(File(root, "ext/cache"), "ext.bin", 260)
        write(File(dataDir, "code_cache"), "code.bin", 270)
        write(File(filesDir, "tdlib/db"), "db.sqlite", 280) // protected
        write(File(dataDir, "databases"), "teledrive.db", 290) // protected-ish
        write(File(filesDir, "keys"), "key.bin", 300) // protected
        write(File(filesDir, "notes"), "note.txt", 310) // user data
        val apk = write(File(root, "app"), "base.apk", 320)

        val snapshot = buildCacheSnapshot(
            previewDir = File(cacheDir, "previews"),
            thumbnailDir = File(cacheDir, "thumbnails"),
            workingDirs = listOf(File(cacheDir, "staging")),
            tdlibFilesDir = tdlibFiles,
            indexed = emptyList(),
            archiveThumbnailDir = File(cacheDir, "archive-thumbs"),
            // Desktop JVM cannot read st_blocks; inject the Android
            // allocated ruler (sparse partial occupies ~nothing).
            measure = { file ->
                if (file.name == "sparse.part") 0L else file.length()
            }
        )
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir, File(root, "ext/cache"), File(root, "ext/files")),
            appCodeFiles = listOf(apk),
            alreadyMeasuredPaths = snapshot.files.map { it.path }.toSet(),
            alreadyMeasuredIdentities = snapshot.countedIdentities,
            classify = { appDataKindForPath(it, roots()) }
        )
        val plantedPiles = 100L + 110 + 120 + 130 + 140 // sparse allocated ~0
        assertTrue(
            "piles ${snapshot.totalBytes} vs planted $plantedPiles",
            snapshot.totalBytes in plantedPiles..plantedPiles + 8192
        )
        // tdlib logical names the sparse full size; allocated does not.
        assertTrue(snapshot.tdlibLogicalBytes >= 1_000_000L)
        assertTrue(snapshot.untrackedTdlibBytes < snapshot.tdlibLogicalBytes)

        fun row(kind: AppDataKind) =
            remainder.breakdown.firstOrNull { it.kind == kind }?.bytes ?: 0L
        // OTHER_CACHE = local-archive + edited + upload + root temps + external cache
        assertEquals(200L + 210 + 220 + 230 + 240 + 260, row(AppDataKind.OTHER_CACHE))
        assertEquals(270L, row(AppDataKind.CODE_CACHE))
        assertEquals(250L, row(AppDataKind.LOCAL_COPIES))
        assertEquals(280L, row(AppDataKind.TELEGRAM_DATABASE))
        assertEquals(290L, row(AppDataKind.DRIVE_INDEX))
        assertEquals(300L, row(AppDataKind.SETTINGS_KEYS))
        assertEquals(310L, row(AppDataKind.IMPORTS_NOTES))
        assertEquals(320L, remainder.appItselfBytes)

        val summary = CacheManagerSummary(
            totalBytes = snapshot.totalBytes,
            appItselfBytes = remainder.appItselfBytes,
            appDataBytes = remainder.appDataBytes,
            appDataBreakdown = remainder.breakdown,
            totalOnPhoneBytes = snapshot.totalBytes + remainder.totalBytes
        )
        // No clearable pile outside the headline cache figure.
        assertEquals(
            summary.totalBytes + row(AppDataKind.OTHER_CACHE) + row(AppDataKind.CODE_CACHE),
            summary.clearableCacheBytes
        )
        assertEquals(row(AppDataKind.OTHER_CACHE), summary.otherCacheBytes)
        assertEquals(row(AppDataKind.CODE_CACHE), summary.codeCacheBytes)
        assertEquals(250L, summary.localCopiesBytes)
    }

    @Test
    fun `hardlink pair counted once across snapshot and remainder`() {
        val previews = File(cacheDir, "previews").apply { mkdirs() }
        val original = write(previews, "orig.bin", 500)
        val linkDir = File(cacheDir, "local-archive-thumbs").apply { mkdirs() }
        val link = File(linkDir, "link.bin")
        runCatching { Files.createLink(link.toPath(), original.toPath()) }
            .getOrElse { return } // filesystem without hardlinks: nothing to prove
        val snapshot = buildCacheSnapshot(
            previewDir = previews,
            thumbnailDir = File(cacheDir, "thumbnails"),
            workingDirs = emptyList(),
            tdlibFilesDir = File(filesDir, "tdlib/files"),
            indexed = emptyList()
        )
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = snapshot.files.map { it.path }.toSet(),
            alreadyMeasuredIdentities = snapshot.countedIdentities,
            classify = { appDataKindForPath(it, roots()) }
        )
        assertEquals(500L, snapshot.totalBytes)
        assertEquals(
            "hardlink second name must not reappear in remainder",
            0L, remainder.appDataBytes
        )
    }

    @Test
    fun `unreadable node sets remainder partial with skip count and root stats`() {
        write(File(filesDir, "tdlib/db"), "db.sqlite", 100)
        val locked = File(dataDir, "locked").apply { mkdirs() }
        write(locked, "secret.bin", 100)
        locked.setReadable(false, false)
        locked.setExecutable(false, false)
        try {
            val remainder = measureStorageRemainder(
                remainderRoots = listOf(dataDir),
                appCodeFiles = emptyList(),
                alreadyMeasuredPaths = emptySet(),
                classify = { appDataKindForPath(it, roots()) }
            )
            if (File(locked, "secret.bin").canRead()) return // running as root
            assertTrue(remainder.partial)
            assertTrue(remainder.skippedNodes > 0)
            assertTrue(remainder.rootStats.isNotEmpty())
            assertTrue(remainder.rootStats.any { it.skippedNodes > 0 })
        } finally {
            locked.setReadable(true, false)
            locked.setExecutable(true, false)
        }
    }

    @Test
    fun `breakdown expands by default only when a non-pile row is large`() {
        val small = listOf(AppDataBreakdownRow(AppDataKind.OTHER_CACHE, 10_000_000, 3))
        val large = listOf(AppDataBreakdownRow(AppDataKind.OTHER_CACHE, 60_000_000, 3))
        assertFalse(breakdownExpandedByDefault(small))
        assertTrue(breakdownExpandedByDefault(large))
        assertFalse(breakdownExpandedByDefault(emptyList()))
    }

    @Test
    fun `android stats gap is named and significant past five percent or 100MB`() {
        val platform = PlatformStorageStats(appBytes = 50_000_000, dataBytes = 900_000_000, cacheBytes = 100_000_000)
        val close = platformStorageGap(platform, appTotalBytes = 1_040_000_000)
        assertEquals(10_000_000L, close.gapBytes)
        assertFalse(close.significant)
        val far = platformStorageGap(platform, appTotalBytes = 600_000_000)
        assertEquals(450_000_000L, far.gapBytes)
        assertTrue(far.significant)
        // >100MB even when under 5% of a huge total.
        val huge = PlatformStorageStats(0, 10_000_000_000, 0)
        assertTrue(platformStorageGap(huge, 9_850_000_000).significant)
    }

    @Test
    fun `cache root temps clearable scope matches measured scope`() {
        val now = 10_000_000_000L
        val freshKnown = write(cacheDir, "local-entry-fresh.tmp", 10)
        freshKnown.setLastModified(now)
        val freshUnknown = write(cacheDir, "mystery.bin", 10)
        freshUnknown.setLastModified(now)
        val oldUnknown = write(cacheDir, "old.bin", 10)
        oldUnknown.setLastModified(now - 2 * 3600_000L)
        // No transfers: known prefixes clear at any age; unknown only past 1h.
        assertTrue(isClearableCacheRootTemp(freshKnown, now, transfersActive = false))
        assertFalse(isClearableCacheRootTemp(freshUnknown, now, transfersActive = false))
        assertTrue(isClearableCacheRootTemp(oldUnknown, now, transfersActive = false))
        // Transfers live: a fresh known temp may be owned; only aged ones clear.
        assertFalse(isClearableCacheRootTemp(freshKnown, now, transfersActive = true))
        assertTrue(isClearableCacheRootTemp(oldUnknown, now, transfersActive = true))
        // Startup sweep is age-gated for local-entry/td-duplicate.
        assertFalse(isStartupSweepTemp(freshKnown, now))
        val oldKnown = write(cacheDir, "td-duplicate-old.assembled", 10)
        oldKnown.setLastModified(now - 2 * 3600_000L)
        assertTrue(isStartupSweepTemp(oldKnown, now))
    }

    @Test
    fun `byte caps bound local archive thumbs and edited previews`() {
        assertEquals(64L * 1024 * 1024, LOCAL_ARCHIVE_THUMB_CAP_BYTES)
        assertEquals(64L * 1024 * 1024, EDITED_PREVIEW_CAP_BYTES)
        val now = 10_000_000_000L
        val entries = (0 until 4).map { i ->
            MaintenanceEntry("/x/$i", 32L * 1024 * 1024, now - (10 - i) * 3600_000L)
        }
        val victims = planCapEviction(
            entriesLruFirst = entries,
            totalBytes = entries.sumOf { it.sizeBytes },
            capBytes = LOCAL_ARCHIVE_THUMB_CAP_BYTES,
            protectedPaths = entries.filter { isRecentlyUsed(it.lastAccessAt, now) }
                .map { it.path }.toSet()
        )
        assertEquals(listOf("/x/0", "/x/1"), victims)
    }

    @Test
    fun `stranded local copies listed never silent deleted`() {
        val now = 100L * 24 * 3600_000
        val confirmed = LocalCopyCandidate("/c/a", 10, now, confirmedUpload = true, liveTransfer = false)
        val old = LocalCopyCandidate("/c/b", 20, now - 8L * 24 * 3600_000, false, false)
        val fresh = LocalCopyCandidate("/c/c", 30, now, false, false)
        val live = LocalCopyCandidate("/c/d", 40, now - 30L * 24 * 3600_000, true, true)
        val listed = planStrandedLocalCopies(listOf(confirmed, old, fresh, live), now)
        assertEquals(listOf("/c/a", "/c/b"), listed.map { it.path })
    }

    @Test
    fun `telegram bound comes from tdlib accounting when available`() {
        // TDLib counts 900 (logical), allocated sees 500, excess over limit 300:
        // bound in TDLib's ruler is 600, not the allocated 200.
        assertEquals(600L, telegramBoundBytes(tdlibStatsBytes = 900, allocatedBytes = 500, excessBytes = 300))
        assertEquals(200L, telegramBoundBytes(tdlibStatsBytes = null, allocatedBytes = 500, excessBytes = 300))
        // Bug hunt: tiny stats reading is distrusted, allocated ruler wins
        assertEquals(200L, telegramBoundBytes(tdlibStatsBytes = 100, allocatedBytes = 500, excessBytes = 300))
        assertEquals(200L, telegramBoundBytes(tdlibStatsBytes = 0, allocatedBytes = 500, excessBytes = 300))
    }

    @Test
    fun `limit deferred by transfers then drain returns pile to limit`() = runBlocking {
        val tdlib = File(root, "tdlib/files").apply { mkdirs() }
        val pile = File(tdlib, "pile.bin")
        pile.writeBytes(ByteArray(5_000) { 1 })
        fun snap() = buildCacheSnapshot(
            previewDir = File(root, "previews"),
            thumbnailDir = File(root, "thumbnails"),
            workingDirs = emptyList(),
            tdlibFilesDir = tdlib,
            indexed = emptyList()
        )
        var unfinished = 2
        val bounds = mutableListOf<Long>()
        val enforcer = CacheLimitEnforcer(
            maintenance = {},
            snapshot = { snap() },
            indexedEntries = { emptyList() },
            deleteIndexed = {},
            unfinishedTransfers = { unfinished },
            enforceTelegramLimit = { bound ->
                bounds += bound
                // Fake TDLib: shrink the pile to the bound.
                RandomAccessFile(pile, "rw").use { it.setLength(bound) }
            },
            scheduleRetry = { true },
            publish = {},
            telegramStatsBytes = { 5_000L }
        )
        val deferred = enforcer.enforce(1_000)
        assertTrue(deferred.deferredByTransfers)
        assertEquals(2, deferred.unfinishedTransfers)
        assertTrue(bounds.isEmpty())
        unfinished = 0 // drain
        val drained = enforcer.enforce(1_000)
        assertFalse(drained.deferredByTransfers)
        assertEquals(listOf(1_000L), bounds)
        assertTrue("after=${drained.afterBytes}", drained.afterBytes <= 1_000L)
    }
}
