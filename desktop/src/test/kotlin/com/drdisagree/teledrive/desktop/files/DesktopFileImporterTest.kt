package com.drdisagree.teledrive.desktop.files

import com.drdisagree.teledrive.core.files.AppStoragePaths
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopFileImporterTest {

    @Test
    fun `import copies selected source into app managed storage without owning the original`() {
        val root = Files.createTempDirectory("teledrive-import-test").toFile()
        try {
            val filesDir = File(root, "app/files").apply { mkdirs() }
            val source = File(root, "external/source.bin").apply {
                parentFile.mkdirs()
                writeBytes(byteArrayOf(1, 2, 3, 4, 5))
            }
            val importer = DesktopFileImporter(testStoragePaths(filesDir))

            val imported = importer.import(source.absolutePath)
                ?: error("Expected the source file to be imported")

            assertNotEquals(source.absolutePath, imported.path)
            assertTrue(imported.path.startsWith(File(filesDir, "local-copies").absolutePath))
            assertTrue(File(imported.path).isFile)
            assertEquals(source.readBytes().toList(), File(imported.path).readBytes().toList())
            assertTrue(source.isFile)
            assertFalse(importer.isStaged(imported.path))

            importer.discard(imported)

            assertFalse(File(imported.path).exists())
            assertTrue(source.isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `import hashes during the copy so upload preparation skips the re-read`() {
        val root = Files.createTempDirectory("teledrive-import-hash-test").toFile()
        try {
            val filesDir = File(root, "app/files").apply { mkdirs() }
            val source = File(root, "external/movie.bin").apply {
                parentFile.mkdirs()
                writeBytes(ByteArray(100_000) { (it % 251).toByte() })
            }
            val importer = DesktopFileImporter(testStoragePaths(filesDir))

            val imported = importer.import(source.absolutePath)
                ?: error("Expected the source file to be imported")

            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest(source.readBytes())
                .joinToString("") { "%02x".format(it) }
            assertEquals(expected, imported.contentHash)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun testStoragePaths(appFilesDir: File): AppStoragePaths = object : AppStoragePaths {
        override val filesDir: File = appFilesDir
        override val cacheDir: File = File(appFilesDir.parentFile, "cache")
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }
}
