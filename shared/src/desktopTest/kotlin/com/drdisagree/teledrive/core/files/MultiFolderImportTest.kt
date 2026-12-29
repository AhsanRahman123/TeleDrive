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

    private fun decision(
        copies: Long,
        baseline: Long,
        source: Long = 1_000_000L,
        usable: Long = 1_000_000_000L,
        noProgressMs: Long = 0L
    ) = workingCopyDecision(
        copiesBytes = copies,
        baselineBytes = baseline,
        sourceSize = source,
        usableBytes = usable,
        capBytes = 192L * 1024 * 1024,
        reserveBytes = 96L * 1024 * 1024,
        minReserveBytes = 16L * 1024 * 1024,
        noProgressMs = noProgressMs,
        noProgressLimitMs = 120_000L
    )

    @Test
    fun `pre-existing retained copies over cap never stall a small import`() {
        val retained = 500L * 1024 * 1024
        assertEquals(
            WorkingCopyDecision.READY,
            decision(copies = retained, baseline = retained)
        )
    }

    @Test
    fun `single large file proceeds when it fits`() {
        val retained = 500L * 1024 * 1024
        assertEquals(
            WorkingCopyDecision.READY,
            decision(
                copies = retained,
                baseline = retained,
                source = 600L * 1024 * 1024,
                usable = 900L * 1024 * 1024
            )
        )
    }

    @Test
    fun `waiting copies over cap still pace, no-progress escape bounds the wait`() {
        val baseline = 10L * 1024 * 1024
        val waiting = baseline + 300L * 1024 * 1024
        // vc259: pacing only when usable space is tight (below source +
        // reserve); ample space proceeds regardless of growth.
        // vc273 finding 17: a small source (default 1 MB) never
        // paces behind the big waiting copies; pacing still
        // binds a large source over the cap.
        assertEquals(
            WorkingCopyDecision.READY,
            decision(waiting, baseline, usable = 50L * 1024 * 1024)
        )
        assertEquals(
            WorkingCopyDecision.WAIT,
            decision(
                waiting, baseline,
                source = 64L * 1024 * 1024,
                usable = 100L * 1024 * 1024
            )
        )
        assertEquals(WorkingCopyDecision.READY, decision(waiting, baseline))
        assertEquals(
            WorkingCopyDecision.READY,
            decision(
                waiting, baseline,
                source = 64L * 1024 * 1024,
                usable = 100L * 1024 * 1024, noProgressMs = 120_000L
            )
        )
        assertEquals(
            WorkingCopyDecision.NO_SPACE,
            decision(
                waiting,
                baseline,
                source = 500L * 1024 * 1024,
                usable = 100L * 1024 * 1024,
                noProgressMs = 120_000L
            )
        )
    }

    @Test
    fun `vc259 batch of five that fits never serialises behind cleanup`() {
        // 337 MB .obb then four more files, phone with room for all:
        // every import decision is READY, so all five enqueue and fill
        // the configured upload slots instead of waiting one at a time.
        val mib = 1024L * 1024
        var copies = 0L
        var usable = 4_000L * mib
        val sizes = listOf(337L, 120L, 90L, 60L, 40L).map { it * mib }
        for (size in sizes) {
            assertEquals(
                WorkingCopyDecision.READY,
                decision(copies = copies, baseline = 0L, source = size, usable = usable)
            )
            copies += size
            usable -= size
        }
        // Tight phone: growth over cap paces, truthfully, until cleanup.
        assertEquals(
            WorkingCopyDecision.WAIT,
            decision(
                copies = 400L * mib, baseline = 0L,
                source = 90L * mib, usable = 120L * mib
            )
        )
    }

    @Test
    fun `vc276 first bytes order is folders then smallest known file`() {
        val big = ImportSource("big", "", sizeBytes = 1_800_000_000L)
        val unknown = ImportSource("unknown", "", sizeBytes = 0L)
        val small = ImportSource("small", "", sizeBytes = 2_000_000L)
        val folder = ImportSource("folder", "Folder", folderOnly = true)
        val medium = ImportSource("medium", "", sizeBytes = 50_000_000L)
        assertEquals(
            listOf(folder, small, medium, big, unknown),
            orderImportSourcesForFirstBytes(
                listOf(big, unknown, small, folder, medium)
            )
        )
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
