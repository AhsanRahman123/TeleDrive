package com.drdisagree.teledrive.data.repository

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 (report 79, notes 7+8): the public download folder (Teledrive
 * Downloads / TeleDrive) must be counted as "Files you've downloaded" —
 * the whole folder, files and total — separately from the Android
 * App-info comparison total, where it does not belong.
 */
class DownloadedFilesMeasureTest {

    private val root: File = Files.createTempDirectory("downloaded-files").toFile()
    private val folder = File(root, "TeleDrive")

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `counts every file in the folder tree with the injected measure`() {
        File(folder, "sub").mkdirs()
        File(folder, "a.bin").writeBytes(ByteArray(10))
        File(folder, "sub/b.bin").writeBytes(ByteArray(20))

        val inventory = measureDownloadedFiles(folder) { it.length() }

        assertEquals(30L, inventory.totalBytes)
        assertEquals(2, inventory.fileCount)
        assertEquals(setOf("a.bin", "b.bin"), inventory.entries.map { it.name }.toSet())
        assertEquals(20L, inventory.entries.first { it.name == "b.bin" }.sizeBytes)
    }

    @Test
    fun `missing folder measures as empty`() {
        val inventory = measureDownloadedFiles(File(root, "nope")) { it.length() }
        assertEquals(0L, inventory.totalBytes)
        assertEquals(0, inventory.fileCount)
        assertTrue(inventory.entries.isEmpty())
    }

    @Test
    fun `entries are largest first so the screen needs no second accounting`() {
        folder.mkdirs()
        File(folder, "small.bin").writeBytes(ByteArray(1))
        File(folder, "big.bin").writeBytes(ByteArray(100))

        val inventory = measureDownloadedFiles(folder) { it.length() }
        assertEquals("big.bin", inventory.entries.first().name)
    }
}
