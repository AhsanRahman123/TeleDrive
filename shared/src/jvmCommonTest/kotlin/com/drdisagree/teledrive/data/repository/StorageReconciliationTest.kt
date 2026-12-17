package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.domain.repository.CacheManagerSummary
import com.drdisagree.teledrive.domain.repository.ThumbnailManagerSummary
import com.drdisagree.teledrive.testing.assumeStatMeasureAvailable
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc191 Note 18 (diagnosis checks T-S13-1…5) against the pure seams:
 * [buildCacheSnapshot] + [measureStorageRemainder] + [reconcileStorage].
 *
 * The fixture is a miniature of his phone's app data: a dataDir holding the
 * cache roots the snapshot measures, the tdlib/files root, AND the things
 * the snapshot deliberately never measured (tdlib/db, the app database,
 * shared prefs), plus an installed APK living outside the dataDir.
 * T-S13-1's planted failure is the old behaviour: reporting the snapshot
 * total alone as "on this phone" — it under-reports by exactly the
 * remainder (on his phone ≈0.85 GB against App info's 4.75 GB).
 */
class StorageReconciliationTest {

    private val root: File = Files.createTempDirectory("storage-reconciliation").toFile()
    private val dataDir = File(root, "data").apply { mkdirs() }
    private val previews = File(dataDir, "cache/previews").apply { mkdirs() }
    private val thumbnails = File(dataDir, "cache/thumbnails").apply { mkdirs() }
    private val archiveThumbs = File(dataDir, "cache/archive-thumbs").apply { mkdirs() }
    private val staging = File(dataDir, "cache/staging").apply { mkdirs() }
    private val tdlibFiles = File(dataDir, "files/tdlib/files").apply { mkdirs() }
    private val tdlibDb = File(dataDir, "files/tdlib/db").apply { mkdirs() }
    private val databases = File(dataDir, "databases").apply { mkdirs() }
    private val sharedPrefs = File(dataDir, "shared_prefs").apply { mkdirs() }
    private val externalFiles = File(root, "sdcard/Android/data/pkg/files").apply { mkdirs() }
    private val externalMedia = File(root, "sdcard/Android/media/pkg").apply { mkdirs() }
    private val apk = File(root, "app/base.apk")

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun write(dir: File, name: String, bytes: Int): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes) { 1 }) }

    private fun snapshot() = buildCacheSnapshot(
        previewDir = previews,
        thumbnailDir = thumbnails,
        workingDirs = listOf(staging),
        tdlibFilesDir = tdlibFiles,
        indexed = emptyList(),
        archiveThumbnailDir = archiveThumbs
    )

    private fun remainderFor(snapshot: CacheSnapshot) = measureStorageRemainder(
        remainderRoots = listOf(dataDir),
        appCodeFiles = listOf(apk),
        alreadyMeasuredPaths = snapshot.files.map { it.path }.toSet()
    )

    @Test
    fun `T-S13-1 page total is piles plus remainder and every fixture file is counted exactly once`() {
        write(previews, "preview.bin", 100)          // cache pile
        write(tdlibFiles, "downloaded.bin", 50)      // cache pile (untracked tdlib)
        write(thumbnails, "library.thumb", 10)       // cache pile
        write(tdlibDb, "db.sqlite", 500)             // remainder: TDLib database
        write(databases, "teledrive.db", 700)        // remainder: app database
        write(sharedPrefs, "prefs.xml", 20)          // remainder: settings
        write(File(root, "app").apply { mkdirs() }, "base.apk", 900) // remainder: app itself

        val snap = snapshot()
        val remainder = remainderFor(snap)
        val reconciliation = reconcileStorage(snap, remainder)

        assertEquals(160L, snap.totalBytes)
        assertEquals(500L + 700L + 20L, remainder.appDataBytes)
        assertEquals(3, remainder.appDataEntries)
        assertEquals(900L, remainder.appItselfBytes)
        // The reconciled total is the sum of its parts, remainder included.
        assertEquals(
            snap.totalBytes + remainder.appItselfBytes + remainder.appDataBytes,
            reconciliation.totalOnPhoneBytes
        )
        // …and equals the size of every real file in the fixture, once each:
        // nothing missing (the old headline's failure) and nothing doubled.
        assertEquals(100L + 50L + 10L + 500L + 700L + 20L + 900L, reconciliation.totalOnPhoneBytes)
    }

    @Test
    fun `T-S13-2 snapshot-measured files under the data root are never counted again as remainder`() {
        write(previews, "preview.bin", 100)
        write(staging, "work.bin", 30)
        write(tdlibDb, "db.sqlite", 500)

        val snap = snapshot()
        val remainder = remainderFor(snap)

        assertEquals(130L, snap.totalBytes)
        assertEquals(500L, remainder.appDataBytes)
        assertEquals(1, remainder.appDataEntries)
        assertEquals(0L, remainder.appItselfBytes) // no APK written in this fixture
    }

    @Test
    fun `T-S13-10 vc202 folder entries themselves are counted in the remainder`() {
        // Report 79 note 5: the gap vs Android App info scales with the
        // Downloaded & streamed pile. Both walks filtered to regular files
        // only, so the folder entries (directories) inside and around the
        // TDLib tree — which Android's accounting includes — were counted
        // nowhere. The remainder now measures directories too, through
        // their own injected ruler.
        write(tdlibDb, "db.sqlite", 500)
        val dirMeasure: (File) -> Long = { 100L }

        val remainder = measureStorageRemainder(
            remainderRoots = listOf(tdlibDb),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = emptySet(),
            measure = { it.length() },
            directoryMeasure = dirMeasure
        )

        // The file (500) plus the tdlibDb directory entry itself (100).
        assertEquals(600L, remainder.appDataBytes)
        assertEquals(1, remainder.appDataEntries)
        assertEquals(1, remainder.appDataDirectories)
    }

    @Test
    fun `T-S13-3 both thumbnail surfaces project the same whole-system universe from one snapshot`() {
        write(thumbnails, "a.thumb", 10)
        write(thumbnails, "b.thumb", 20)
        write(archiveThumbs, "in-zip-1.jpg", 7)
        write(archiveThumbs, "in-zip-2.jpg", 8)
        write(archiveThumbs, "in-zip-3.jpg", 9)

        val snap = snapshot()

        // The split: library store vs in-zip store, from the same walk.
        assertEquals(30L, snap.libraryThumbnailBytes)
        assertEquals(2, snap.libraryThumbnailEntries)
        assertEquals(24L, snap.archiveThumbnailBytes)
        assertEquals(3, snap.archiveThumbnailEntries)
        assertEquals(54L, snap.thumbnailBytes)
        assertEquals(5, snap.thumbnailEntries)

        // The exact projections CacheRepositoryImpl uses for the two pages:
        // they must agree byte-for-byte and count-for-count. (The old
        // Thumbnails tab summed DB rows over the library store only —
        // it would have reported 30 / 2 here, silently missing the zips.)
        val cacheSummary = CacheManagerSummary(
            thumbnailBytes = snap.thumbnailBytes,
            thumbnailEntries = snap.thumbnailEntries,
            archiveThumbnailBytes = snap.archiveThumbnailBytes,
            archiveThumbnailEntries = snap.archiveThumbnailEntries
        )
        val thumbnailSummary = ThumbnailManagerSummary(
            totalBytes = snap.thumbnailBytes,
            cachedFiles = snap.thumbnailEntries,
            archiveThumbnailBytes = snap.archiveThumbnailBytes,
            archiveCachedFiles = snap.archiveThumbnailEntries
        )
        assertEquals(cacheSummary.thumbnailBytes, thumbnailSummary.totalBytes)
        assertEquals(cacheSummary.thumbnailEntries, thumbnailSummary.cachedFiles)
        assertEquals(cacheSummary.archiveThumbnailBytes, thumbnailSummary.archiveThumbnailBytes)
        assertEquals(cacheSummary.archiveThumbnailEntries, thumbnailSummary.archiveCachedFiles)
    }

    @Test
    fun `T-S13-4 missing roots and missing app files measure as zero`() {
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(File(root, "no-such-dir")),
            appCodeFiles = listOf(File(root, "no-such.apk")),
            alreadyMeasuredPaths = emptySet()
        )
        assertEquals(0L, remainder.appDataBytes)
        assertEquals(0, remainder.appDataEntries)
        assertEquals(0L, remainder.appItselfBytes)
        assertEquals(0L, remainder.totalBytes)

        val empty = snapshot()
        assertEquals(0L, reconcileStorage(empty, remainder).totalOnPhoneBytes)
    }

    @Test
    fun `T-S13-6 vc200 a file under an external files root is counted once in the remainder`() {
        // The vc194 shortfall: Android App info counts Android/data/<pkg>/files
        // as app data, but the pre-vc200 remainder roots (dataDir + external
        // cache dirs only) never walked it, so these bytes appeared nowhere.
        write(externalFiles, "backed-up-copy.bin", 640)
        write(tdlibDb, "db.sqlite", 500)

        val snap = snapshot()
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir, externalFiles),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = snap.files.map { it.path }.toSet()
        )

        assertEquals(640L + 500L, remainder.appDataBytes)
        assertEquals(2, remainder.appDataEntries)
        assertEquals(0L, remainder.appItselfBytes)
        assertEquals(
            640L + 500L,
            reconcileStorage(snap, remainder).totalOnPhoneBytes
        )
    }

    @Test
    fun `T-S13-7 vc200 a file reachable from two remainder roots is counted once`() {
        // Overlapping roots are real on device (e.g. a root listed per volume
        // plus its parent): the canonical-path dedupe must hold across roots,
        // not just within one walk.
        write(externalFiles, "shared.bin", 320)
        val parent = externalFiles.parentFile // sdcard/Android/data/pkg

        val remainder = measureStorageRemainder(
            remainderRoots = listOf(externalFiles, parent, externalFiles),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = emptySet()
        )

        assertEquals(320L, remainder.appDataBytes)
        assertEquals(1, remainder.appDataEntries)
    }

    @Test
    fun `T-S13-8 vc200 snapshot-measured paths under an external root stay excluded from the remainder`() {
        // Per-pile honesty: a file the snapshot already measured must not be
        // re-counted as remainder just because its root is now walked.
        val measured = write(externalFiles, "already-in-a-pile.bin", 200)
        write(externalFiles, "remainder-only.bin", 90)
        val measuredPath = runCatching { measured.canonicalPath }
            .getOrElse { measured.absolutePath }

        val remainder = measureStorageRemainder(
            remainderRoots = listOf(externalFiles, externalMedia),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = setOf(measuredPath)
        )

        assertEquals(90L, remainder.appDataBytes)
        assertEquals(1, remainder.appDataEntries)
    }

    @Test
    fun `T-S13-9 vc200 app code files are unchanged by the new roots - app itself only, never app data`() {
        write(File(root, "app").apply { mkdirs() }, "base.apk", 900)
        write(externalFiles, "ext.bin", 110)
        write(externalMedia, "media.bin", 70)

        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir, externalFiles, externalMedia),
            appCodeFiles = listOf(apk, apk), // listed twice: still counted once
            alreadyMeasuredPaths = emptySet()
        )

        assertEquals(900L, remainder.appItselfBytes)
        assertEquals(110L + 70L, remainder.appDataBytes)
        assertEquals(2, remainder.appDataEntries) // the APK is not an app-data entry
        assertEquals(900L + 110L + 70L, remainder.totalBytes)
    }

    @Test
    fun `T-S13-5 a hardlinked second name in the remainder is counted once`() {
        assumeStatMeasureAvailable()
        val original = write(tdlibDb, "db.sqlite", 4 * 1024)
        val link = File(tdlibDb, "db-link.sqlite")
        Files.createLink(link.toPath(), original.toPath())

        val snap = snapshot()
        val remainder = remainderFor(snap)

        assertEquals(4L * 1024, remainder.appDataBytes)
        assertEquals(1, remainder.appDataEntries)
    }

    @Test
    fun `vc242 breakdown rows sum exactly to app data with every bucket planted`() {
        // One planted file in every breakdown bucket, plus cache-pile
        // files the snapshot measures (excluded from the remainder).
        write(previews, "preview.bin", 100)
        write(tdlibDb, "db.sqlite", 500)
        write(tdlibDb, "db.sqlite-wal", 50)
        write(databases, "teledrive.db", 700)
        write(databases, "teledrive.db-wal", 70)
        write(File(dataDir, "files/local-copies").apply { mkdirs() }, "copy.bin", 300)
        write(File(dataDir, "files/imports").apply { mkdirs() }, "import.bin", 30)
        write(File(dataDir, "files/notes").apply { mkdirs() }, "note.md", 3)
        write(File(dataDir, "cache/upload-thumbs").apply { mkdirs() }, "u.jpg", 11)
        write(File(dataDir, "cache/local-archive-thumbs").apply { mkdirs() }, "a.jpg", 12)
        write(File(dataDir, "cache/settings-backup").apply { mkdirs() }, "b.json", 13)
        write(File(dataDir, "cache/image_cache").apply { mkdirs() }, "coil.bin", 14)
        write(File(dataDir, "code_cache").apply { mkdirs() }, "compiled.bin", 200)
        write(externalFiles, "ext.bin", 110)
        write(externalMedia, "media.bin", 70)
        write(sharedPrefs, "prefs.xml", 20)
        write(File(dataDir, "files/datastore").apply { mkdirs() }, "settings.preferences_pb", 2)
        write(File(dataDir, "files/keys").apply { mkdirs() }, "wrapped.key", 4)
        write(File(dataDir, "files/mystery").apply { mkdirs() }, "unknown.bin", 9)

        val snap = snapshot()
        val remainder = measureStorageRemainder(
            remainderRoots = listOf(dataDir, externalFiles, externalMedia),
            appCodeFiles = emptyList(),
            alreadyMeasuredPaths = snap.files.map { it.path }.toSet(),
            classify = { canonicalPath ->
                appDataKindForPath(
                    canonicalPath,
                    AppDataRoots(
                        dataDir = dataDir,
                        filesDir = File(dataDir, "files"),
                        cacheDir = File(dataDir, "cache"),
                        codeCacheDir = File(dataDir, "code_cache"),
                        externalCacheDirs = emptyList(),
                        externalFilesDirs = listOf(externalFiles),
                        externalMediaDirs = listOf(externalMedia)
                    )
                )
            }
        )

        val byKind = remainder.breakdown.associate { it.kind to it.bytes }
        assertEquals(550L, byKind[AppDataKind.TELEGRAM_DATABASE])
        assertEquals(770L, byKind[AppDataKind.DRIVE_INDEX])
        assertEquals(300L, byKind[AppDataKind.LOCAL_COPIES])
        assertEquals(33L, byKind[AppDataKind.IMPORTS_NOTES])
        assertEquals(50L, byKind[AppDataKind.OTHER_CACHE])
        assertEquals(200L, byKind[AppDataKind.CODE_CACHE])
        assertEquals(180L, byKind[AppDataKind.EXTERNAL_APP_FILES])
        assertEquals(26L, byKind[AppDataKind.SETTINGS_KEYS])
        assertEquals(9L, byKind[AppDataKind.OTHER])
        // The headline promise: rows sum EXACTLY to App & account data,
        // and the preview pile file is in no row.
        assertEquals(remainder.appDataBytes, remainder.breakdown.sumOf { it.bytes })
        assertEquals(550L + 770 + 300 + 33 + 50 + 200 + 180 + 26 + 9, remainder.appDataBytes)
        assertEquals(
            remainder.appDataEntries,
            remainder.breakdown.sumOf { it.entries }
        )
    }
}
