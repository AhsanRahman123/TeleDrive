package com.drdisagree.teledrive.core.files

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc254 multi-folder upload: overlap dedupe, empty folders, same-name
 * collision inside one batch, counting with cancel, thousands of entries.
 */
class MultiFolderImportTest {

    private fun tree(): File {
        val root = Files.createTempDirectory("vc254").toFile()
        val a = File(root, "Alpha").apply { mkdirs() }
        File(a, "one.bin").writeBytes(ByteArray(100))
        val sub = File(a, "Sub").apply { mkdirs() }
        File(sub, "two.bin").writeBytes(ByteArray(50))
        File(a, "Empty").mkdirs()
        File(a, "zero.bin").writeBytes(ByteArray(0))
        val b = File(root, "Beta").apply { mkdirs() }
        File(b, "three.bin").writeBytes(ByteArray(25))
        File(root, "Hollow").mkdirs()
        return root
    }

    @Test
    fun `parent and child both selected upload child files once`() {
        val root = tree()
        val alpha = File(root, "Alpha").absolutePath
        val sub = File(root, "Alpha/Sub").absolutePath
        assertEquals(listOf(alpha), minimalFolderRoots(listOf(sub, alpha, alpha)))
        val sources = planImportSources(
            listOf(alpha, sub).flatMap { expandDirectory(it).orEmpty() }
        )
        val files = sources.filter { !it.folderOnly }
        assertEquals(2, files.size)
        assertEquals(
            setOf("Alpha", "Alpha/Sub"),
            files.map { it.relativeFolder }.toSet()
        )
    }

    @Test
    fun `empty folders and nested empty folders are created, zero byte files skipped`() {
        val root = tree()
        val sources = planImportSources(
            listOf("Alpha", "Hollow").flatMap {
                expandDirectory(File(root, it).absolutePath).orEmpty()
            }
        )
        val folders = sources.filter { it.folderOnly }.map { it.relativeFolder }.toSet()
        assertTrue("Alpha" in folders)
        assertTrue("Alpha/Empty" in folders)
        assertTrue("Alpha/Sub" in folders)
        assertTrue("Hollow" in folders)
        assertTrue(sources.none { it.reference.endsWith("zero.bin") })
    }

    @Test
    fun `same folder name from two parents in one batch never merges silently`() {
        val root = tree()
        val other = File(root, "elsewhere/Alpha").apply { mkdirs() }
        File(other, "other.bin").writeBytes(ByteArray(10))
        val sources = planImportSources(
            listOf(File(root, "Alpha").absolutePath, other.absolutePath)
                .flatMap { expandDirectory(it).orEmpty() }
        )
        val tops = sources.map { it.relativeFolder.substringBefore('/') }.toSet()
        assertEquals(setOf("Alpha", "Alpha (2)"), tops)
        assertEquals(3, sources.count { !it.folderOnly })
    }

    @Test
    fun `counting reports files bytes folders and empty files, deduped`() {
        val root = tree()
        val count = countFolderSelection(
            listOf(
                File(root, "Alpha").absolutePath,
                File(root, "Alpha/Sub").absolutePath,
                File(root, "Beta").absolutePath,
                File(root, "Hollow").absolutePath
            ),
            isCancelled = { false },
            onProgress = {}
        )!!
        assertEquals(3, count.files)
        assertEquals(175L, count.bytes)
        assertEquals(1, count.emptyFiles)
        // Alpha, Alpha/Sub, Alpha/Empty, Beta, Hollow
        assertEquals(5, count.folders)
    }

    @Test
    fun `counting cancels promptly and returns null`() {
        val root = tree()
        var checks = 0
        val count = countFolderSelection(
            listOf(File(root, "Alpha").absolutePath),
            isCancelled = { ++checks > 2 },
            onProgress = {}
        )
        assertNull(count)
    }

    @Test
    fun `thousands of folders count and plan without recursion blowup`() {
        val root = Files.createTempDirectory("vc254-many").toFile()
        val picks = (1..60).map { i ->
            val dir = File(root, "folder-%03d-with-a-long-name".format(i)).apply { mkdirs() }
            repeat(40) { j -> File(dir, "f$j.bin").writeBytes(ByteArray(3)) }
            dir.absolutePath
        }
        val count = countFolderSelection(picks, isCancelled = { false }, onProgress = {})!!
        assertEquals(60 * 40, count.files)
        assertEquals(60, count.folders)
        val sources = planImportSources(picks.flatMap { expandDirectory(it).orEmpty() })
        assertEquals(60 * 40, sources.count { !it.folderOnly })
        assertEquals(60, sources.count { it.folderOnly })
    }

    @Test
    fun `deselect all leaves nothing to count or upload`() {
        assertEquals(emptyList<String>(), minimalFolderRoots(emptyList()))
        val count = countFolderSelection(emptyList(), isCancelled = { false }, onProgress = {})!!
        assertEquals(0, count.files)
        assertEquals(0L, count.bytes)
        assertEquals(emptyList<ImportSource>(), planImportSources(emptyList()))
    }
}
