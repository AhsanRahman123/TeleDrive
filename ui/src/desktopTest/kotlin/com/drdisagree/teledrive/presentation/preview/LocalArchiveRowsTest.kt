package com.drdisagree.teledrive.presentation.preview

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc241 local-archive rows: extract-all planning (structure, duplicates,
 * traversal parents handed to the sanitizing writer) and the shared
 * preview-kind builder every row tap routes through.
 */
class LocalArchiveRowsTest {

    private fun entry(name: String, dir: Boolean = false) =
        ArchiveEntry(name, sizeBytes = 10, compressedBytes = 5, isDirectory = dir)

    @Test
    fun `extract all plans every file with structure and skips folders`() {
        val listing = listOf(
            entry("a/", dir = true),
            entry("a/one.txt"),
            entry("a/b/two.jpg"),
            entry("top.mp4"),
            entry("dup.bin"),
            entry("dup.bin")
        )
        val plan = planArchiveExtractAll(listing)
        assertEquals(listOf(1, 2, 3, 4, 5), plan.map { it.entryIndex })
        assertEquals(
            listOf("a", "a/b", "", "", ""),
            plan.map { it.subFolderPath }
        )
        // Duplicate names keep distinct occurrences (own bytes each).
        assertEquals(listOf(0, 0), plan.takeLast(2).map { it.occurrence }.sorted())
        assertEquals(1, plan.last().occurrence)
    }

    @Test
    fun `extract all of empty and folder-only archives plans nothing`() {
        assertTrue(planArchiveExtractAll(emptyList()).isEmpty())
        assertTrue(
            planArchiveExtractAll(listOf(entry("a/", dir = true))).isEmpty()
        )
    }

    @Test
    fun `extract all traversal parent is preserved for the sanitizing writer`() {
        // The plan carries the raw parent; containment is enforced where
        // bytes land (DownloadWriter/FileNameUtils.safeSegments drops dot
        // segments — vc240 item 6). Pin that contract here so a plan change
        // cannot silently start resolving ".." itself.
        val plan = planArchiveExtractAll(listOf(entry("../escape.txt")))
        assertEquals("..", plan.single().subFolderPath)
        assertEquals(
            listOf("escape.txt"),
            com.drdisagree.teledrive.core.files.FileNameUtils
                .safeRelativeSegments("../escape.txt")
        )
    }

    @Test
    fun `every previewable kind builds its preview and text deletes its temp`() {
        fun temp(name: String, bytes: ByteArray): File {
            val file = File.createTempFile("vc241-entry-", "-$name")
            file.writeBytes(bytes)
            file.deleteOnExit()
            return file
        }
        val image = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PREVIEW_IMAGE, entry("p.jpg"), 0,
            temp("p.jpg", byteArrayOf(1))
        )
        assertTrue(image is ArchiveEntryPreview.Image)
        deleteArchiveEntryPreviewTemp(image)
        assertFalse(File((image as ArchiveEntryPreview.Image).path).exists())

        val audio = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PLAY_AUDIO, entry("s.mp3"), 1,
            temp("s.mp3", byteArrayOf(2))
        )
        assertTrue(audio is ArchiveEntryPreview.Audio)
        deleteArchiveEntryPreviewTemp(audio)

        val video = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PLAY_VIDEO, entry("v.mp4"), 2,
            temp("v.mp4", byteArrayOf(3))
        )
        assertTrue(video is ArchiveEntryPreview.Video)
        deleteArchiveEntryPreviewTemp(video)

        val pdf = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PREVIEW_PDF, entry("d.pdf"), 3,
            temp("d.pdf", byteArrayOf(4))
        )
        assertTrue(pdf is ArchiveEntryPreview.Pdf)
        deleteArchiveEntryPreviewTemp(pdf)

        val textTemp = temp("n.txt", "hello archive".toByteArray())
        val text = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PREVIEW_TEXT, entry("n.txt"), 4, textTemp
        ) as ArchiveEntryPreview.Text
        assertEquals("hello archive", text.text)
        assertFalse(text.truncated)
        assertFalse(textTemp.exists())

        val htmlTemp = temp("page.html", "<b>hi</b>".toByteArray())
        val html = buildArchiveEntryPreview(
            ArchiveEntryTapAction.PREVIEW_TEXT, entry("page.html"), 5, htmlTemp
        ) as ArchiveEntryPreview.Text
        assertTrue(html.isHtml)
    }

    @Test
    fun `unreadable document fails honestly and deletes its temp`() {
        val file = File.createTempFile("vc241-entry-", "-bad.docx")
        file.writeBytes("not a docx".toByteArray())
        try {
            buildArchiveEntryPreview(
                ArchiveEntryTapAction.PREVIEW_DOCUMENT, entry("bad.docx"), 0, file
            )
            fail("expected DocumentPreviewException")
        } catch (expected: DocumentPreviewException) {
            assertTrue(expected.message.orEmpty().contains("bad.docx"))
        }
        assertFalse(file.exists())
    }

    @Test
    fun `every file row is actionable local or remote folders expand`() {
        // The vc241 regression pin: this decision must never again depend
        // on the listing being remote.
        assertTrue(archiveFileRowActionable(isDirectory = false))
        assertFalse(archiveFileRowActionable(isDirectory = true))
    }

    @Test
    fun `tap action covers every kind with download only for the rest`() {
        fun action(name: String) = archiveEntryTapAction(entry(name))
        assertEquals(ArchiveEntryTapAction.PREVIEW_IMAGE, action("a.png"))
        assertEquals(ArchiveEntryTapAction.PLAY_AUDIO, action("a.flac"))
        assertEquals(ArchiveEntryTapAction.PLAY_VIDEO, action("a.mkv"))
        assertEquals(ArchiveEntryTapAction.PREVIEW_PDF, action("a.pdf"))
        assertEquals(ArchiveEntryTapAction.PREVIEW_TEXT, action("a.txt"))
        assertEquals(ArchiveEntryTapAction.PREVIEW_TEXT, action("a.html"))
        assertEquals(ArchiveEntryTapAction.PREVIEW_DOCUMENT, action("a.epub"))
        assertEquals(ArchiveEntryTapAction.PREVIEW_DOCUMENT, action("a.docx"))
        assertEquals(ArchiveEntryTapAction.DOWNLOAD, action("a.bin"))
        assertEquals(ArchiveEntryTapAction.DOWNLOAD, action("a.zip"))
    }
}
