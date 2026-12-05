package com.drdisagree.teledrive.presentation.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** vc209 Note 1: host tests for the upload picker's universal format search walk. */
class UploadPickerStorageSearchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun collect(
        root: File,
        showHidden: Boolean = false,
        matches: (File) -> Boolean = { it.extension == "mp4" },
        isCancelled: () -> Boolean = { false }
    ): List<UploadPickerSearchHit> {
        val hits = mutableListOf<UploadPickerSearchHit>()
        searchUploadPickerStorage(root, showHidden, matches, isCancelled) { hits += it }
        return hits
    }

    private fun file(path: String): File {
        val f = File(tmp.root, path)
        f.parentFile?.mkdirs()
        f.writeText("x")
        return f
    }

    @Test
    fun nestedMatchesFoundFromRoot() {
        file("a/b/c/clip.mp4")
        file("movie.mp4")
        file("a/deep/other.mp4")
        val hits = collect(tmp.root)
        assertEquals(3, hits.size)
        assertEquals(
            setOf("clip.mp4", "movie.mp4", "other.mp4"),
            hits.map { it.file.name }.toSet()
        )
    }

    @Test
    fun nonMatchingExcluded() {
        file("a/photo.jpg")
        file("a/clip.mp4")
        file("notes.txt")
        val hits = collect(tmp.root)
        assertEquals(listOf("clip.mp4"), hits.map { it.file.name })
    }

    @Test
    fun hiddenDirsAndFilesSkippedUnlessToggleOn() {
        file(".hidden/secret.mp4")
        file(".dotfile.mp4")
        file("visible/clip.mp4")
        assertEquals(listOf("clip.mp4"), collect(tmp.root, showHidden = false).map { it.file.name })
        val all = collect(tmp.root, showHidden = true).map { it.file.name }.toSet()
        assertEquals(setOf("secret.mp4", ".dotfile.mp4", "clip.mp4"), all)
    }

    @Test
    fun cancellationStopsWalkAndSuppressesFlush() {
        repeat(20) { file("d$it/f$it.mp4") }
        var cancelled = false
        val hits = mutableListOf<UploadPickerSearchHit>()
        // Cancel after the first poll inside the walk has had a chance to run:
        // flip the flag as soon as any batch/state exists, or after a few polls.
        var polls = 0
        searchUploadPickerStorage(
            tmp.root, false, { it.extension == "mp4" },
            isCancelled = { polls++; if (polls > 3) cancelled = true; cancelled }
        ) { hits += it }
        assertTrue("walk must stop early once cancelled", hits.size < 20)
    }

    @Test
    fun cancelledFromStartYieldsNothing() {
        file("a.mp4")
        assertTrue(collect(tmp.root, isCancelled = { true }).isEmpty())
    }

    @Test
    fun resultCarriesLocation() {
        val f = file("Movies/Sub/clip.mp4")
        val hits = collect(tmp.root)
        assertEquals(1, hits.size)
        assertEquals(f.parentFile!!.absolutePath, hits[0].parentPath)
        assertTrue(hits[0].parentPath.endsWith("Sub"))
    }

    @Test
    fun directoryMatchesAlsoYieldedAndDescended() {
        file("Videos/inner.mp4")
        val hits = collect(tmp.root, matches = { it.isDirectory && it.name == "Videos" || it.extension == "mp4" })
        assertTrue(hits.any { it.file.name == "Videos" && it.file.isDirectory })
        assertTrue(hits.any { it.file.name == "inner.mp4" })
    }

    @Test
    fun unreadableOrMissingRootIsSilent() {
        assertTrue(collect(File(tmp.root, "does-not-exist")).isEmpty())
        assertTrue(collect(file("lonely.mp4")).isEmpty())
    }

    @Test
    fun symlinkLoopDoesNotHangOrDuplicate() {
        file("real/clip.mp4")
        val link = File(tmp.root, "loop")
        val created = runCatching {
            java.nio.file.Files.createSymbolicLink(link.toPath(), tmp.root.toPath())
            true
        }.getOrDefault(false)
        if (!created) return // platform cannot create symlinks; nothing to prove here
        val hits = collect(tmp.root)
        assertEquals(1, hits.count { it.file.name == "clip.mp4" })
    }
}
