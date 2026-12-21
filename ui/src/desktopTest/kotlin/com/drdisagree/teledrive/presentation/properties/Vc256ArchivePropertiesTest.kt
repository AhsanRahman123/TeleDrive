package com.drdisagree.teledrive.presentation.properties

import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc256: archive Properties selecting a parent folder and its child must
 * count each covered folder once (vc255 guardian edge: bytes/files were
 * once, folder count double-counted the overlap).
 */
class Vc256ArchivePropertiesTest {

    private fun entry(name: String, size: Long, dir: Boolean = false) = ArchiveEntry(
        name = name,
        sizeBytes = size,
        compressedBytes = size,
        isDirectory = dir
    )

    @Test
    fun `parent and child folder selected count folders once`() {
        val entries = listOf(
            entry("Show/", 0, dir = true),
            entry("Show/Season 1/", 0, dir = true),
            entry("Show/Season 1/ep1.mp4", 1_000),
            entry("Show/Season 1/ep2.mp4", 2_000),
            entry("Show/poster.jpg", 100)
        )
        val props = archiveSelectionProperties(
            archiveName = "show.zip",
            entries = entries,
            selectedEntryIndices = emptySet(),
            selectedFolderPaths = setOf("Show", "Show/Season 1")
        )
        // Show + Season 1, each once.
        assertEquals(2L, props.recursiveFolders)
        assertEquals(3L, props.recursiveFiles)
        assertEquals(3_100L, props.totalBytes)
    }

    @Test
    fun `single folder still counts itself and subfolders`() {
        val entries = listOf(
            entry("Show/", 0, dir = true),
            entry("Show/Season 1/", 0, dir = true),
            entry("Show/Season 1/ep1.mp4", 1_000)
        )
        val props = archiveSelectionProperties(
            archiveName = "show.zip",
            entries = entries,
            selectedEntryIndices = emptySet(),
            selectedFolderPaths = setOf("Show")
        )
        assertEquals(2L, props.recursiveFolders)
        assertEquals(1L, props.recursiveFiles)
    }
}
