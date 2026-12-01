package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.testing.assumeStatMeasureAvailable
import com.drdisagree.teledrive.testing.statAllocatedBytes
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 13, diagnosis T-N13-2 / T-N13-5 at the Explorer seam: the scan
 * measures allocated bytes, nested directory aggregates follow the same
 * file entries, and the file entries alone sum to the headline total (the
 * property the flat "all files" view relies on after the H5 fix).
 */
class StorageExplorerAllocatedTest {

    private val root: File = Files.createTempDirectory("explorer-allocated").toFile()
    private val dataDir = File(root, "data").apply { mkdirs() }
    private val filesDir = File(dataDir, "files").apply { mkdirs() }
    private val cacheDir = File(dataDir, "cache").apply { mkdirs() }

    private val paths = object : AppStoragePaths {
        override val filesDir: File = this@StorageExplorerAllocatedTest.filesDir
        override val cacheDir: File = this@StorageExplorerAllocatedTest.cacheDir
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun oracleAllocated(file: File): Long = statAllocatedBytes(file)

    @Test
    fun `T-N13-2 explorer counts a sparse partial once at allocated bytes through the nesting chain`() =
        runBlocking {
            assumeStatMeasureAvailable()
            val tempDir = File(filesDir, "tdlib/files/temp/1606").apply { mkdirs() }
            val sparse = File(tempDir, "movie.bin")
            RandomAccessFile(sparse, "rw").use { raf ->
                val segment = ByteArray(1024 * 1024) { 1 }
                raf.seek(0L)
                raf.write(segment)
                raf.seek(999L * 1024 * 1024)
                raf.write(segment)
            }
            val full = File(filesDir, "tdlib/files/full.bin")
            full.writeBytes(ByteArray(3 * 1024 * 1024) { 1 })
            val expected = oracleAllocated(sparse) + oracleAllocated(full)
            assertTrue(sparse.length() > 900L * 1024 * 1024)

            val repository = StorageExplorerRepositoryImpl(
                storagePaths = paths,
                settingsRepository = FakeSettings(UserPreferences()),
                cacheRepository = unused<CacheRepository>(),
                telegramClient = FakeTelegram()
            )
            repository.measure = ::statAllocatedBytes
            val snapshot = repository.scan()

            // Headline == Σ roots == Σ file entries, all at allocated bytes.
            assertEquals(expected, snapshot.totalBytes)
            val fileEntries = snapshot.entries.filter { !it.isDirectory }
            assertEquals(expected, fileEntries.sumOf { it.sizeBytes })
            assertEquals(2, snapshot.fileCount)
            // Every ancestor aggregate in the chain reads the allocated
            // subtree sum — the chain is one pile, not five.
            val aggregates = snapshot.entries.filter { it.isDirectory }
                .filter { it.path.endsWith("files") || it.path.endsWith("tdlib") }
            assertTrue(aggregates.isNotEmpty())
            aggregates.forEach { aggregate ->
                assertEquals(
                    "aggregate ${aggregate.path} must equal the allocated subtree sum",
                    expected, aggregate.sizeBytes
                )
            }
            val tempAggregate = snapshot.entries.single {
                it.isDirectory && it.path.endsWith("temp")
            }
            assertEquals(oracleAllocated(sparse), tempAggregate.sizeBytes)
            // T-N13-5 (repository seam): selecting every FILE entry in the
            // flat view sums to the headline total — no aggregate double count.
            assertEquals(snapshot.totalBytes, fileEntries.sumOf { it.sizeBytes })
        }
}
