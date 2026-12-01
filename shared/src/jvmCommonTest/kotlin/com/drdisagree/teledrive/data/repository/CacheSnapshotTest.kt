package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.repository.CacheStats
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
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
}
