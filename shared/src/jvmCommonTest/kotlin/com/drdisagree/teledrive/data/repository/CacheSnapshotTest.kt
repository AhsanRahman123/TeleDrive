package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.repository.CacheManagerSummary
import com.drdisagree.teledrive.domain.repository.CacheStats
import com.drdisagree.teledrive.testing.assumeStatMeasureAvailable
import com.drdisagree.teledrive.testing.statAllocatedBytes
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Note 5 (diagnosis checks T-A1–T-A4) against the pure snapshot builder:
 * one measured pass over temp-dir roots, DB rows used only as an index.
 * T-A3 is covered at this seam: both the CacheStats mapping and the summary
 * mapping are derived from the same snapshot instance here exactly as
 * CacheRepositoryImpl derives them, so their totals cannot diverge.
 * T-A5/T-A6 are device checks and are not covered here.
 */
class CacheSnapshotTest {

    private val root: File = Files.createTempDirectory("cache-snapshot").toFile()
    private val previews = File(root, "cache/previews").apply { mkdirs() }
    private val thumbnails = File(root, "cache/thumbnails").apply { mkdirs() }
    private val staging = File(root, "cache/staging").apply { mkdirs() }
    private val parts = File(root, "cache/parts").apply { mkdirs() }
    private val assembly = File(root, "cache/assembly").apply { mkdirs() }
    private val archiveThumbs = File(root, "cache/archive-thumbs").apply { mkdirs() }
    private val tdlibFiles = File(root, "files/tdlib/files").apply { mkdirs() }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun write(dir: File, name: String, bytes: Int): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes) { 1 }) }

    private fun snapshot(indexed: List<IndexedCacheFile>) = buildCacheSnapshot(
        previewDir = previews,
        thumbnailDir = thumbnails,
        workingDirs = listOf(staging, parts, assembly, archiveThumbs),
        tdlibFilesDir = tdlibFiles,
        indexed = indexed
    )

    @Test
    fun `T-A1 total is the sum of buckets and each file is counted once at measured size`() {
        val preview = write(previews, "a.bin", 100)
        val tdlibTracked = write(tdlibFiles, "b.bin", 50)
        val thumb = write(thumbnails, "c.thumb", 10)
        write(staging, "d.bin", 30)

        val snap = snapshot(
            listOf(
                // DB claims 999 bytes; the measured 100 must win.
                IndexedCacheFile(preview.absolutePath, CacheBucket.PREVIEW, "f1", "folder-1"),
                // Tracked row living inside tdlib/files: counted once, as STREAM,
                // at measured size — not again in the tdlib walk.
                IndexedCacheFile(tdlibTracked.absolutePath, CacheBucket.STREAM, "f2", "folder-1"),
                IndexedCacheFile(thumb.absolutePath, CacheBucket.THUMBNAIL, "f3", "folder-1"),
                // Row whose file is gone: 0 bytes, one stale row.
                IndexedCacheFile(
                    File(previews, "gone.bin").absolutePath,
                    CacheBucket.PREVIEW, "f4", "folder-1"
                )
            )
        )

        assertEquals(100L, snap.previewBytes)
        assertEquals(50L, snap.streamBytes)
        assertEquals(10L, snap.thumbnailBytes)
        assertEquals(30L, snap.untrackedWorkingBytes)
        assertEquals(0L, snap.untrackedTdlibBytes)
        assertEquals(190L, snap.totalBytes)
        assertEquals(
            snap.totalBytes,
            snap.previewBytes + snap.streamBytes + snap.tempBytes + snap.thumbnailBytes +
                snap.untrackedBytes
        )
        assertEquals(3, snap.entryCount)
        assertEquals(1, snap.staleIndexRows)
    }

    @Test
    fun `T-N34-1 archive thumbnails measure in the thumbnail bucket when passed as the archive thumbnail dir`() {
        // vc189 (Note 34): the unified thumbnail system — in-zip thumbnails
        // are thumbnail bytes (Free up space -> Thumbnails is their clear
        // route), not untracked working/temp bytes. Production passes the
        // dir as archiveThumbnailDir and no longer lists it as a working dir.
        write(archiveThumbs, "entry.jpg", 70)
        write(staging, "work.bin", 30)

        val snap = buildCacheSnapshot(
            previewDir = previews,
            thumbnailDir = thumbnails,
            workingDirs = listOf(staging, parts, assembly),
            tdlibFilesDir = tdlibFiles,
            indexed = emptyList(),
            archiveThumbnailDir = archiveThumbs
        )

        assertEquals(70L, snap.thumbnailBytes)
        assertEquals(30L, snap.untrackedWorkingBytes)
        assertEquals(100L, snap.totalBytes)
    }

    @Test
    fun `T-A2 folder rows derive from the same snapshot and cannot exceed the total`() {
        val inChild = write(previews, "child.bin", 40)
        val inRoot = write(thumbnails, "root.thumb", 10)
        val unfiled = write(previews, "unfiled.bin", 5)
        write(staging, "work.bin", 7)

        val snap = snapshot(
            listOf(
                IndexedCacheFile(inChild.absolutePath, CacheBucket.PREVIEW, "f1", "child"),
                IndexedCacheFile(inRoot.absolutePath, CacheBucket.THUMBNAIL, "f2", "root-folder"),
                IndexedCacheFile(unfiled.absolutePath, CacheBucket.PREVIEW, "f3", null)
            )
        )
        val nodes = listOf(
            CacheFolderNode("root-folder", "Root", null, false),
            CacheFolderNode("child", "Child", "root-folder", false)
        )

        val topRows = snap.folderUsage(nodes, parentId = null, sortOrder = "LARGEST")
        assertEquals(1, topRows.size)
        assertEquals(50L, topRows[0].totalBytes) // 40 in child subtree + 10 direct
        assertEquals(2, topRows[0].entryCount)
        assertTrue(topRows.all { it.totalBytes <= snap.totalBytes })
        // Σ top-level rows + unfiled tracked + untracked == total
        assertEquals(
            snap.totalBytes,
            topRows.sumOf { it.totalBytes } + snap.unfiledTrackedBytes + snap.untrackedBytes
        )

        val childRows = snap.folderUsage(nodes, parentId = "root-folder", sortOrder = "LARGEST")
        assertEquals(1, childRows.size)
        assertEquals(40L, childRows[0].totalBytes)
    }

    @Test
    fun `T-A3 stats and summary totals agree when derived from one snapshot`() {
        write(previews, "a.bin", 11)
        write(tdlibFiles, "b.bin", 13)
        write(parts, "c.part", 17)
        val snap = snapshot(emptyList())

        // The exact mappings CacheRepositoryImpl uses for both surfaces.
        val stats = CacheStats(
            thumbnailBytes = snap.thumbnailBytes,
            previewBytes = snap.previewBytes,
            streamBytes = snap.streamBytes,
            tempBytes = snap.tempBytes + snap.untrackedWorkingBytes,
            tdlibBytes = snap.untrackedTdlibBytes
        )
        assertEquals(snap.totalBytes, stats.totalBytes)
        assertEquals(41L, stats.totalBytes)
    }

    @Test
    fun `T-A4 deleting a file on disk drops the total and marks its row stale`() {
        val preview = write(previews, "a.bin", 64)
        val indexed = listOf(
            IndexedCacheFile(preview.absolutePath, CacheBucket.PREVIEW, "f1", null)
        )
        assertEquals(64L, snapshot(indexed).totalBytes)
        assertEquals(0, snapshot(indexed).staleIndexRows)

        preview.delete()
        val after = snapshot(indexed)
        assertEquals(0L, after.totalBytes)
        assertEquals(1, after.staleIndexRows)
        assertEquals(0, after.entryCount)
    }

    // ---- vc189 Note 13 (diagnosis T-N13-1/2/3/4) ----
    // Independent oracle: allocated bytes from the OS `stat` tool, never
    // from the code under test (see testing/StatMeasure.kt for why the
    // JDK's unix:blocks attribute cannot serve here). The snapshot is fed
    // the same stat-backed ruler as its injected measure; the planted
    // failure is re-running these fixtures with a length() measure.
    private fun oracleAllocated(file: File): Long = statAllocatedBytes(file)

    private fun snapshotAllocated(indexed: List<IndexedCacheFile>) = buildCacheSnapshot(
        previewDir = previews,
        thumbnailDir = thumbnails,
        workingDirs = listOf(staging, parts, assembly, archiveThumbs),
        tdlibFilesDir = tdlibFiles,
        indexed = indexed,
        measure = ::statAllocatedBytes
    )

    /** A true sparse partial: 1 MiB at offset 0 and 1 MiB at offset 999 MiB. */
    private fun writeSparsePartial(dir: File, name: String): File {
        val file = File(dir, name)
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { raf ->
            val segment = ByteArray(1024 * 1024) { 1 }
            raf.seek(0L)
            raf.write(segment)
            raf.seek(999L * 1024 * 1024)
            raf.write(segment)
        }
        return file
    }

    @Test
    fun `T-N13-1 sparse tdlib partial is measured at allocated bytes not logical length`() {
        assumeStatMeasureAvailable()
        val tempDir = File(tdlibFiles, "temp/1606").apply { mkdirs() }
        val sparse = writeSparsePartial(tempDir, "movie.bin")
        val full = write(tdlibFiles, "full.bin", 3 * 1024 * 1024)
        assertTrue("fixture must be sparse", sparse.length() > 900L * 1024 * 1024)
        assertTrue("fixture allocated must be small", oracleAllocated(sparse) < 20L * 1024 * 1024)

        val snap = snapshotAllocated(emptyList())

        val expected = oracleAllocated(sparse) + oracleAllocated(full)
        assertEquals(expected, snap.untrackedTdlibBytes)
        assertEquals(expected, snap.totalBytes)
        assertTrue("holes must not be counted", snap.totalBytes < 20L * 1024 * 1024)
        assertEquals(
            snap.totalBytes,
            snap.previewBytes + snap.streamBytes + snap.tempBytes + snap.thumbnailBytes +
                snap.untrackedBytes
        )
    }

    @Test
    fun `T-N13-2 nested roots measure the same sparse file exactly once`() {
        assumeStatMeasureAvailable()
        val tempDir = File(tdlibFiles, "temp/1606").apply { mkdirs() }
        val sparse = writeSparsePartial(tempDir, "movie.bin")
        // An ancestor of tdlib/files passed as an extra root: the walk reaches
        // the sparse file twice, the canonical-path dedupe must count it once.
        val snap = buildCacheSnapshot(
            previewDir = previews,
            thumbnailDir = thumbnails,
            workingDirs = listOf(File(root, "files")),
            tdlibFilesDir = tdlibFiles,
            indexed = emptyList(),
            measure = ::statAllocatedBytes
        )
        assertEquals(oracleAllocated(sparse), snap.totalBytes)
        assertEquals(1, snap.files.size)
    }

    @Test
    fun `T-N13-3 inflated DB rows cannot inject bytes`() {
        assumeStatMeasureAvailable()
        val preview = write(previews, "small.bin", 100)
        val tempDir = File(tdlibFiles, "temp").apply { mkdirs() }
        val sparse = writeSparsePartial(tempDir, "partial.bin")
        val snap = snapshotAllocated(
            listOf(
                // (a) a row claiming ~999 GB for a real 100-byte file: the
                // index carries no size at all, and the measure is on disk.
                IndexedCacheFile(preview.absolutePath, CacheBucket.PREVIEW, "f1", null),
                // (b) a row for a missing file: 0 bytes, one stale row.
                IndexedCacheFile(
                    File(previews, "gone.bin").absolutePath,
                    CacheBucket.PREVIEW, "f2", null
                ),
                // (c) a row pointing at the sparse partial: allocated wins.
                IndexedCacheFile(sparse.absolutePath, CacheBucket.STREAM, "f3", null)
            )
        )
        assertEquals(oracleAllocated(preview), snap.previewBytes)
        assertEquals(oracleAllocated(sparse), snap.streamBytes)
        assertEquals(oracleAllocated(preview) + oracleAllocated(sparse), snap.totalBytes)
        assertEquals(1, snap.staleIndexRows)
    }

    @Test
    fun `T-N13-4 hardlinked names of one inode are counted once`() {
        assumeStatMeasureAvailable()
        val original = write(tdlibFiles, "original.bin", 4 * 1024 * 1024)
        val link = File(tdlibFiles, "link.bin")
        Files.createLink(link.toPath(), original.toPath())

        val snap = snapshotAllocated(
            listOf(
                IndexedCacheFile(original.absolutePath, CacheBucket.STREAM, "f1", null),
                IndexedCacheFile(link.absolutePath, CacheBucket.STREAM, "f2", null)
            )
        )
        // Chosen contract (diagnosis T-N13-4): dedupe by (device, inode), so
        // the inode's allocated bytes are counted once, matching Android —
        // and neither name's index row is stale, the file is on disk.
        assertEquals(oracleAllocated(original), snap.totalBytes)
        assertEquals(1, snap.files.size)
        assertEquals(0, snap.staleIndexRows)
    }

    // ---- vc189 Note 47 (per-pile entry counts from the same snapshot) ----

    @Test
    fun `T-N47-1 every pile count is the number of measured files behind its bytes`() {
        val preview = write(previews, "p.bin", 100)
        val stream = write(tdlibFiles, "s.bin", 50)
        val temp = write(previews, "t.bin", 20)
        val thumb = write(thumbnails, "c.thumb", 10)
        write(staging, "work.bin", 30) // untracked working
        write(tdlibFiles, "loose.bin", 40) // untracked tdlib

        val snap = snapshot(
            listOf(
                IndexedCacheFile(preview.absolutePath, CacheBucket.PREVIEW, "f1", null),
                IndexedCacheFile(stream.absolutePath, CacheBucket.STREAM, "f2", null),
                IndexedCacheFile(temp.absolutePath, CacheBucket.TEMP, "f3", null),
                IndexedCacheFile(thumb.absolutePath, CacheBucket.THUMBNAIL, "f4", null)
            )
        )

        // Each count equals the number of measured files in that bucket —
        // the same list bucketBytes sums over, so count and size pair up.
        assertEquals(1, snap.previewEntries)
        assertEquals(1, snap.streamEntries)
        assertEquals(1, snap.tempEntries)
        assertEquals(1, snap.thumbnailEntries)
        assertEquals(1, snap.untrackedWorkingEntries)
        assertEquals(1, snap.untrackedTdlibEntries)
        assertEquals(2, snap.untrackedEntries)
        assertEquals(4, snap.entryCount) // tracked buckets only, as before
        // Σ per-bucket counts == every measured file, exactly once.
        assertEquals(snap.files.size, CacheBucket.entries.sumOf { snap.bucketCount(it) })
        assertEquals(6, snap.files.size)
        // The exact projection CacheRepositoryImpl.cacheManagerSummary uses.
        val summary = CacheManagerSummary(
            totalBytes = snap.totalBytes,
            entryCount = snap.entryCount,
            previewBytes = snap.previewBytes,
            streamBytes = snap.streamBytes,
            tempBytes = snap.tempBytes,
            thumbnailBytes = snap.thumbnailBytes,
            thumbnailEntries = snap.thumbnailEntries,
            previewEntries = snap.previewEntries,
            streamEntries = snap.streamEntries,
            tempEntries = snap.tempEntries,
            untrackedEntries = snap.untrackedEntries,
            untrackedBytes = snap.untrackedBytes,
            staleIndexRows = snap.staleIndexRows
        )
        assertEquals(250L, summary.totalBytes)
        assertEquals(1, summary.previewEntries)
        assertEquals(1, summary.streamEntries)
        assertEquals(1, summary.tempEntries)
        assertEquals(2, summary.untrackedEntries)
    }

    @Test
    fun `T-N47-2 hardlinked names count as one entry, matching the one-time size`() {
        assumeStatMeasureAvailable()
        val original = write(tdlibFiles, "original.bin", 4 * 1024 * 1024)
        val link = File(tdlibFiles, "link.bin")
        Files.createLink(link.toPath(), original.toPath())

        val snap = snapshotAllocated(
            listOf(
                IndexedCacheFile(original.absolutePath, CacheBucket.STREAM, "f1", null),
                IndexedCacheFile(link.absolutePath, CacheBucket.STREAM, "f2", null)
            )
        )
        // Same dedupe as the bytes (T-N13-4): one inode, one entry.
        assertEquals(1, snap.streamEntries)
        assertEquals(1, snap.entryCount)
        assertEquals(1, snap.files.size)
    }

    @Test
    fun `T-N47-3 sparse holes do not change the entry count`() {
        assumeStatMeasureAvailable()
        val tempDir = File(tdlibFiles, "temp/1606").apply { mkdirs() }
        val sparse = writeSparsePartial(tempDir, "movie.bin")
        write(tdlibFiles, "full.bin", 3 * 1024 * 1024)
        assertTrue("fixture must be sparse", sparse.length() > 900L * 1024 * 1024)

        val snap = snapshotAllocated(emptyList())

        // Two real files on disk: two entries, however much of the sparse
        // file is holes (its allocated size stays far below its length).
        assertEquals(2, snap.untrackedTdlibEntries)
        assertEquals(2, snap.files.size)
        assertTrue(snap.totalBytes < 20L * 1024 * 1024)
    }

    @Test
    fun `T-N47-4 empty snapshot reports zero entries for every pile`() {
        val snap = snapshot(emptyList())
        assertEquals(0, snap.previewEntries)
        assertEquals(0, snap.streamEntries)
        assertEquals(0, snap.tempEntries)
        assertEquals(0, snap.thumbnailEntries)
        assertEquals(0, snap.untrackedEntries)
        assertEquals(0, snap.entryCount)
        assertEquals(0L, snap.totalBytes)
    }

    @Test
    fun `protected app data outside the measured roots is never measured`() {
        // tdlib/db and teledrive.db sit next to the measured tdlib/files root.
        val dbDir = File(root, "files/tdlib/db").apply { mkdirs() }
        write(dbDir, "db.sqlite", 500)
        write(File(root, "files"), "teledrive.db", 700)
        write(tdlibFiles, "real.bin", 3)

        val snap = snapshot(emptyList())
        assertEquals(3L, snap.totalBytes)
        assertEquals(3L, snap.untrackedTdlibBytes)
    }

    // vc244 fixer: publish ordering is by snapshot START sequence,
    // not finish time — a slow older scan must not overwrite a
    // newer scan's figures.
    @Test
    fun `publish gate accepts only newer-started snapshots`() {
        val gate = SnapshotPublishGate()
        assertTrue(gate.tryPublish(1L))
        assertTrue(gate.tryPublish(3L))
        // The slow scan that started second finishes last: dropped.
        assertFalse(gate.tryPublish(2L))
        assertFalse(gate.tryPublish(3L))
        assertTrue(gate.tryPublish(4L))
        // Unsequenced snapshots (fixtures) always publish and never
        // block a sequenced one.
        assertTrue(gate.tryPublish(0L))
        assertTrue(gate.tryPublish(5L))
    }
}
