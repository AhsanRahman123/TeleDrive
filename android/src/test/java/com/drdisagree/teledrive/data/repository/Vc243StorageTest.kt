package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.backupChannelEligible
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.model.migrateCacheLimitOnce
import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.domain.repository.CacheStats
import com.drdisagree.teledrive.presentation.settings.CacheSummaryDisplay
import com.drdisagree.teledrive.presentation.settings.cacheOverLimitBytes
import com.drdisagree.teledrive.presentation.settings.cacheSummaryDisplay
import com.drdisagree.teledrive.presentation.settings.checkBackupsEnabled
import com.drdisagree.teledrive.presentation.settings.storageHeaderDisplay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc243 planted tests for the vc242 storage failure (Free up space sat
 * on 0 B, total 1.19 GB, Telegram downloads 266.6 MB protected, cache
 * limit stored 1 GB). These run in the Android unit step CI actually
 * executes (testDebugUnitTest), unlike the shared jvmCommonTest suites.
 */
class Vc243StorageTest {

    private val root: File = Files.createTempDirectory("vc243-storage").toFile()
    private val dataDir = File(root, "data").apply { mkdirs() }
    private val filesDir = File(dataDir, "files").apply { mkdirs() }
    private val cacheDir = File(dataDir, "cache").apply { mkdirs() }
    private val tdlibFiles = File(filesDir, "tdlib/files").apply { mkdirs() }
    private val tdlibDb = File(filesDir, "tdlib/db").apply { mkdirs() }
    private val previews = File(cacheDir, "previews").apply { mkdirs() }
    private val thumbnails = File(cacheDir, "thumbnails").apply { mkdirs() }
    private val staging = File(cacheDir, "staging").apply { mkdirs() }

    @After
    fun tearDown() {
        // Restore any planted unreadable directory so cleanup works.
        root.walkTopDown().onFail { _, _ -> }.forEach {
            runCatching { it.setReadable(true, false) }
            runCatching { it.setExecutable(true, false) }
        }
        root.deleteRecursively()
    }

    private fun write(dir: File, name: String, bytes: Int): File =
        File(dir, name).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(bytes) { 1 })
        }

    private fun roots() = AppDataRoots(
        dataDir = dataDir,
        filesDir = filesDir,
        cacheDir = cacheDir,
        codeCacheDir = File(dataDir, "code_cache"),
        externalCacheDirs = emptyList(),
        externalFilesDirs = emptyList(),
        externalMediaDirs = emptyList()
    )

    private fun snapshot() = buildCacheSnapshot(
        previewDir = previews,
        thumbnailDir = thumbnails,
        workingDirs = listOf(staging),
        tdlibFilesDir = tdlibFiles,
        indexed = emptyList()
    )

    @Test
    fun `summary delayed shows measuring never zero as fact`() {
        // No summary yet + loading = measuring skeleton, not 0 B piles.
        assertEquals(
            CacheSummaryDisplay.MEASURING,
            cacheSummaryDisplay(hasSummary = false, loading = true, hasError = false)
        )
        // Failed first measure = error with Retry, not 0 B.
        assertEquals(
            CacheSummaryDisplay.ERROR,
            cacheSummaryDisplay(hasSummary = false, loading = false, hasError = true)
        )
        // Retry in flight after an error = measuring again.
        assertEquals(
            CacheSummaryDisplay.MEASURING,
            cacheSummaryDisplay(hasSummary = false, loading = true, hasError = true)
        )
        // Last good numbers stay through refresh and through error.
        assertEquals(
            CacheSummaryDisplay.NUMBERS,
            cacheSummaryDisplay(hasSummary = true, loading = true, hasError = false)
        )
        assertEquals(
            CacheSummaryDisplay.NUMBERS,
            cacheSummaryDisplay(hasSummary = true, loading = false, hasError = true)
        )
        // Manage cache stats start unmeasured: UI says Measuring, not 0 B.
        assertFalse(CacheStats(0, 0, 0, 0, 0).measured)
    }

    @Test
    fun `check backups reachable while summary measuring or failed`() {
        // The vc242 screenshot: breakdown said "Nothing measured yet"
        // and Check backups was unreachable behind the summary.
        assertTrue(
            checkBackupsEnabled(
                summaryLoading = true, summaryHasError = false,
                busy = false, checkingBackups = false
            )
        )
        assertTrue(
            checkBackupsEnabled(
                summaryLoading = false, summaryHasError = true,
                busy = false, checkingBackups = false
            )
        )
        assertTrue(
            checkBackupsEnabled(
                summaryLoading = true, summaryHasError = true,
                busy = false, checkingBackups = false
            )
        )
        // Only an in-flight check/leave disables it.
        assertFalse(
            checkBackupsEnabled(
                summaryLoading = false, summaryHasError = false,
                busy = false, checkingBackups = true
            )
        )
        assertFalse(
            checkBackupsEnabled(
                summaryLoading = false, summaryHasError = false,
                busy = true, checkingBackups = false
            )
        )
    }

    @Test
    fun `classify is pure string prefix on precomputed roots`() {
        val roots = roots()
        // Paths that do not exist on disk classify by prefix alone:
        // no canonicalPath/realpath call can be happening per file.
        val sep = File.separator
        assertEquals(
            AppDataKind.TELEGRAM_DATABASE,
            appDataKindForPath(
                File(tdlibDb, "no-such-file.sqlite").absolutePath, roots
            )
        )
        assertEquals(
            AppDataKind.DRIVE_INDEX,
            appDataKindForPath(
                dataDir.absolutePath + sep + "databases" + sep + "teledrive.db",
                roots
            )
        )
        assertEquals(
            AppDataKind.OTHER_CACHE,
            appDataKindForPath(
                cacheDir.absolutePath + sep + "image_cache" + sep + "x.bin",
                roots
            )
        )
        // A sibling sharing a name prefix is not "under" the root:
        // cache2 must not classify as cache (separator-boundary proof).
        assertEquals(
            AppDataKind.OTHER,
            appDataKindForPath(
                dataDir.absolutePath + sep + "cache2" + sep + "x.bin",
                roots
            )
        )
    }

    @Test
    fun `5588 file fixture summary lands fast and rows sum exactly`() {
        // His Explorer count: 5,588 files, most under tdlib/files.
        var planted = 0
        for (sub in listOf("4700", "4701", "4698", "4699")) {
            val dir = File(tdlibFiles, sub).apply { mkdirs() }
            repeat(1_300) { i -> write(dir, "f$i.bin", 10); planted++ }
        }
        repeat(200) { i -> write(tdlibDb, "db$i.bin", 10); planted++ }
        repeat(100) { i -> write(previews, "p$i.bin", 10); planted++ }
        repeat(88) { i ->
            write(File(dataDir, "databases").apply { mkdirs() }, "idx$i.bin", 10)
            planted++
        }
        assertEquals(5_588, planted)

        val startedAt = System.currentTimeMillis()
        val snap = snapshot()
        var classifyCalls = 0
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = snap.files.map { it.path }.toSet(),
            directoryMeasure = { 4L },
            classify = { canonicalPath ->
                classifyCalls++
                appDataKindForPath(canonicalPath, roots())
            }
        )
        val elapsedMs = System.currentTimeMillis() - startedAt
        println(
            "vc243 5588-file summary fixture: $elapsedMs ms, " +
                "classifyCalls=$classifyCalls"
        )
        // Target: summary under 2 s. The fixture host is faster than
        // his itel S23, so this pins the algorithm (no per-file
        // canonical storm), and the in-app timing log proves his phone.
        assertTrue("summary fixture took $elapsedMs ms", elapsedMs < 2_000)
        // Downloaded pile shows the tdlib/files bytes (5,200 x 10).
        assertEquals(52_000L, snap.untrackedTdlibBytes)
        assertEquals(5_200, snap.untrackedTdlibEntries)
        // Breakdown rows sum EXACTLY to App & account data, directory
        // bytes included; entries sum to the entry count.
        assertEquals(remainder.appDataBytes, remainder.breakdown.sumOf { it.bytes })
        assertEquals(
            remainder.appDataEntries,
            remainder.breakdown.sumOf { it.entries }
        )
        val byKind = remainder.breakdown.associate { it.kind to it.bytes }
        // Directory entries land in the same row: tdlib, tdlib/files,
        // its four subdirs and tdlib/db (7 x 4).
        assertEquals(2_000L + 28L, byKind[AppDataKind.TELEGRAM_DATABASE])
        assertEquals(880L + 4L, byKind[AppDataKind.DRIVE_INDEX])
    }

    @Test
    fun `unreadable and broken nodes are skipped summary still returns`() {
        write(tdlibDb, "db.sqlite", 500)
        val locked = File(filesDir, "locked").apply { mkdirs() }
        write(locked, "secret.bin", 999)
        locked.setReadable(false, false)
        locked.setExecutable(false, false)
        // Broken symlink: deterministic unreadable node on every host.
        runCatching {
            Files.createSymbolicLink(
                File(filesDir, "broken-link").toPath(),
                File(filesDir, "no-such-target").toPath()
            )
        }
        val snap = snapshot()
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = snap.files.map { it.path }.toSet(),
            classify = { appDataKindForPath(it, roots()) }
        )
        // The readable database file is counted; the walk did not die.
        assertTrue(remainder.appDataBytes >= 500L)
        assertEquals(remainder.appDataBytes, remainder.breakdown.sumOf { it.bytes })
    }

    @Test
    fun `stored 1024 limit migrates to 256 once and raise after stays`() {
        val stored = UserPreferences(maxCacheSizeMb = 1024)
        val migrated = migrateCacheLimitOnce(stored)
        assertTrue(migrated.clamped)
        assertTrue(migrated.changed)
        assertEquals(256, migrated.preferences.maxCacheSizeMb)
        assertTrue(migrated.preferences.cacheLimit256MigrationDone)
        assertTrue(migrated.preferences.cacheLimitMigrationNotePending)
        // Second run: no-op.
        val again = migrateCacheLimitOnce(migrated.preferences)
        assertFalse(again.clamped)
        assertFalse(again.changed)
        // He raises the slider back to 1024: respected, never re-clamped.
        val raised = migrated.preferences.copy(
            maxCacheSizeMb = 1024,
            cacheLimitMigrationNotePending = false
        )
        val afterRaise = migrateCacheLimitOnce(raised)
        assertFalse(afterRaise.clamped)
        assertEquals(1024, afterRaise.preferences.maxCacheSizeMb)
        // Already under 256: flag only, no note, value untouched.
        val small = migrateCacheLimitOnce(UserPreferences(maxCacheSizeMb = 256))
        assertFalse(small.clamped)
        assertTrue(small.changed)
        assertFalse(small.preferences.cacheLimitMigrationNotePending)
        assertEquals(256, small.preferences.maxCacheSizeMb)
    }

    @Test
    fun `downloaded pile shows tdlib files and clears to zero`() {
        // 266 MB-class pile in miniature: tdlib/files subdirs like his.
        write(File(tdlibFiles, "4700").apply { mkdirs() }, "a.mp4", 1_271)
        write(File(tdlibFiles, "4701").apply { mkdirs() }, "b.mp4", 751)
        write(File(tdlibFiles, "4698").apply { mkdirs() }, "c.mp4", 319)
        write(tdlibDb, "db.sqlite", 500)

        val before = snapshot()
        assertEquals(2_341L, before.untrackedTdlibBytes)
        assertEquals(2_341L, before.untrackedBytes)
        assertEquals(3, before.untrackedEntries)
        // The remainder must not double-count the pile as database.
        val remainderBefore = measureStorageRemainder(
            remainderRoots = listOf(dataDir),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = before.files.map { it.path }.toSet(),
            classify = { appDataKindForPath(it, roots()) }
        )
        assertEquals(500L, remainderBefore.appDataBytes)

        // clearDownloadedFiles route effect: Telegram's files go, the
        // database stays. After clear, pile/summary/remainder agree.
        tdlibFiles.deleteRecursively()
        val after = snapshot()
        assertEquals(0L, after.untrackedTdlibBytes)
        assertEquals(0L, after.untrackedBytes)
        val remainderAfter = measureStorageRemainder(
            remainderRoots = listOf(dataDir),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = after.files.map { it.path }.toSet(),
            classify = { appDataKindForPath(it, roots()) }
        )
        assertEquals(500L, remainderAfter.appDataBytes)
        assertEquals(
            remainderAfter.appDataBytes,
            remainderAfter.breakdown.sumOf { it.bytes }
        )
    }

    @Test
    fun `enforcement bounds telegram pile by excess not by limit alone`() {
        // His numbers in MB: cache 373 (thumbnails excluded from the
        // limit total), Telegram downloads 266.6, limit migrated 256.
        val mb = 1024L * 1024
        val plan = planCacheLimitEviction(
            totalBytes = 321 * mb,
            maxBytes = 256 * mb,
            indexedEntries = listOf(CacheLimitEntry("preview", 20 * mb)),
            untrackedBytes = 267 * mb,
            untrackedTdlibBytes = 267 * mb
        )
        assertTrue(plan.needsTelegramLimit)
        // Remaining after indexed eviction 301, excess 45, so Telegram
        // is bounded at 267 - 45 = 222, bringing the total to 256.
        assertEquals(222 * mb, plan.telegramLimitBytes)
        assertTrue(plan.telegramLimitBytes < 256 * mb)
    }

    @Test
    fun `backup eligibility needs another administrator`() {
        fun eligible(members: Int, administrators: Int) = backupChannelEligible(
            title = "TeleDrive Pranto Drive 1 Backup 1",
            hasStorageMarker = false,
            isChannel = true,
            isPrivate = true,
            isCreatorOrAdministrator = true,
            memberCount = members,
            administratorCount = administrators
        )
        assertTrue(eligible(members = 6, administrators = 6))
        assertTrue(eligible(members = 2, administrators = 2))
        // Sole admin + plain subscriber: leaving would orphan adminship.
        assertFalse(eligible(members = 2, administrators = 1))
        assertFalse(eligible(members = 6, administrators = 1))
        assertFalse(eligible(members = 1, administrators = 1))
    }

    // ---- vc244 slice A planted tests ----

    @Test
    fun `vc244 explorer thumbnail downloaded stranded headers measure never zero`() {
        // Every storage header shares this display rule: no value yet is
        // MEASURING (never a rendered 0 B / 0 count), a landed value stays
        // on screen through a rescan, a failed first measure is ERROR.
        assertEquals(
            CacheSummaryDisplay.MEASURING,
            storageHeaderDisplay(hasValue = false, loading = true, hasError = false)
        )
        assertEquals(
            CacheSummaryDisplay.ERROR,
            storageHeaderDisplay(hasValue = false, loading = false, hasError = true)
        )
        assertEquals(
            CacheSummaryDisplay.NUMBERS,
            storageHeaderDisplay(hasValue = true, loading = true, hasError = false)
        )
        assertEquals(
            CacheSummaryDisplay.NUMBERS,
            storageHeaderDisplay(hasValue = true, loading = false, hasError = true)
        )
        // Unmeasured stats carry no measuredAt; the UI cannot claim a time.
        assertEquals(0L, CacheStats(0, 0, 0, 0, 0).measuredAt)
        assertFalse(CacheStats(0, 0, 0, 0, 0).partial)
    }

    @Test
    fun `vc244 thumbnail sub rows come from measured files and never exceed headline`() {
        val archiveThumbs = File(cacheDir, "archive-thumbs").apply { mkdirs() }
        val unfiled = write(thumbnails, "unfiled.thumb", 100)
        val orphaned = write(thumbnails, "orphaned.thumb", 50)
        val filed = write(thumbnails, "filed.thumb", 40)
        write(archiveThumbs, "zip.thumb", 30)
        val snap = buildCacheSnapshot(
            previewDir = previews,
            thumbnailDir = thumbnails,
            workingDirs = listOf(staging),
            tdlibFilesDir = tdlibFiles,
            indexed = listOf(
                IndexedCacheFile(unfiled.path, CacheBucket.THUMBNAIL, "f-unfiled", null, fileKnown = true),
                IndexedCacheFile(orphaned.path, CacheBucket.THUMBNAIL, "f-gone", null, fileKnown = false),
                IndexedCacheFile(filed.path, CacheBucket.THUMBNAIL, "f-filed", "folder-1", fileKnown = true),
                // Stale row: DB record whose file is already gone. It must
                // contribute 0 to every figure and be named as stale.
                IndexedCacheFile(
                    File(thumbnails, "stale.thumb").path,
                    CacheBucket.THUMBNAIL, "f-stale", null, fileKnown = true
                )
            ),
            archiveThumbnailDir = archiveThumbs
        )
        assertEquals(220L, snap.thumbnailBytes)
        assertEquals(100L, snap.unfiledThumbnailBytes)
        assertEquals(1, snap.unfiledThumbnailEntries)
        assertEquals(50L, snap.orphanedThumbnailBytes)
        assertEquals(1, snap.orphanedThumbnailEntries)
        assertTrue(
            snap.unfiledThumbnailBytes + snap.orphanedThumbnailBytes <= snap.thumbnailBytes
        )
        assertEquals(listOf("f-stale"), snap.staleThumbnailFileIds)
        // Per-root log data: every measured root is named with its bytes.
        assertTrue(snap.rootStats.isNotEmpty())
        assertEquals(snap.totalBytes, snap.rootStats.sumOf { it.bytes })
        assertFalse(snap.partial)
    }

    private fun enforcerFixture(
        snapshots: List<CacheSnapshot>,
        unfinished: Int,
        telegramCalls: MutableList<Long>,
        retries: MutableList<Int>,
        published: MutableList<CacheSnapshot> = mutableListOf()
    ): CacheLimitEnforcer {
        var index = 0
        return CacheLimitEnforcer(
            maintenance = {},
            snapshot = { snapshots[minOf(index++, snapshots.lastIndex)] },
            indexedEntries = { emptyList() },
            deleteIndexed = {},
            unfinishedTransfers = { unfinished },
            enforceTelegramLimit = { bound -> telegramCalls += bound },
            scheduleRetry = { attempt -> retries += attempt; true },
            publish = { published += it }
        )
    }

    private fun pileSnapshot(tdlibBytes: Int): CacheSnapshot {
        tdlibFiles.deleteRecursively(); tdlibFiles.mkdirs()
        if (tdlibBytes > 0) write(tdlibFiles, "pile.bin", tdlibBytes)
        return snapshot()
    }

    @Test
    fun `vc244 enforcement blocked by transfers defers logs and schedules retry`() = runBlocking {
        val telegramCalls = mutableListOf<Long>()
        val retries = mutableListOf<Int>()
        val outcome = enforcerFixture(
            snapshots = listOf(pileSnapshot(5_000)),
            unfinished = 3,
            telegramCalls = telegramCalls,
            retries = retries
        ).enforce(maxBytes = 1_000, retryAttempt = 0)
        // Guard held: TDLib storage control was NOT called under transfers,
        // the deferral is reported, and a retry is scheduled (not silence).
        assertTrue(telegramCalls.isEmpty())
        assertTrue(outcome.deferredByTransfers)
        assertEquals(3, outcome.unfinishedTransfers)
        assertTrue(outcome.stillOverLimit)
        assertTrue(outcome.retryScheduled)
        assertEquals(listOf(1), retries)
    }

    @Test
    fun `vc244 enforcement still over after telegram bound schedules retry`() = runBlocking {
        val telegramCalls = mutableListOf<Long>()
        val retries = mutableListOf<Int>()
        val over = pileSnapshot(5_000)
        val outcome = enforcerFixture(
            snapshots = listOf(over, over),
            unfinished = 0,
            telegramCalls = telegramCalls,
            retries = retries
        ).enforce(maxBytes = 1_000, retryAttempt = 0)
        assertEquals(listOf(1_000L), telegramCalls)
        assertFalse(outcome.deferredByTransfers)
        assertTrue(outcome.stillOverLimit)
        assertEquals(listOf(1), retries)
        // Retry attempts are capped: a pile that cannot shrink does not
        // schedule worker runs forever.
        val cappedRetries = mutableListOf<Int>()
        val capped = enforcerFixture(
            snapshots = listOf(over, over),
            unfinished = 0,
            telegramCalls = mutableListOf(),
            retries = cappedRetries
        ).enforce(maxBytes = 1_000, retryAttempt = CacheLimitEnforcer.MAX_RETRY_ATTEMPTS)
        assertTrue(capped.stillOverLimit)
        assertFalse(capped.retryScheduled)
        assertTrue(cappedRetries.isEmpty())
    }

    @Test
    fun `vc244 enforcement within limit calls nothing and schedules nothing`() = runBlocking {
        val telegramCalls = mutableListOf<Long>()
        val retries = mutableListOf<Int>()
        val outcome = enforcerFixture(
            snapshots = listOf(pileSnapshot(500)),
            unfinished = 0,
            telegramCalls = telegramCalls,
            retries = retries
        ).enforce(maxBytes = 1_000, retryAttempt = 0)
        assertTrue(telegramCalls.isEmpty())
        assertTrue(retries.isEmpty())
        assertFalse(outcome.stillOverLimit)
    }

    @Test
    fun `vc244 over limit state excludes thumbnails own limit`() {
        val mb = 1024L * 1024
        // Cache 597 MB of which thumbnails 200 MB, limit 256 MB:
        // counted cache is 397 MB, over by 141 MB.
        assertEquals(141 * mb, cacheOverLimitBytes(597 * mb, 200 * mb, 256 * mb))
        // Thumbnails alone over the slider value is not over this limit.
        assertEquals(0L, cacheOverLimitBytes(400 * mb, 200 * mb, 256 * mb))
        assertEquals(0L, cacheOverLimitBytes(256 * mb, 0L, 256 * mb))
    }
}
