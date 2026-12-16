package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_fetch_failed
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Note 14: the pager swipe lock behind the HTML viewer fix. The
 * predicates are the whole fix's safety surface — mis-keying one would
 * either leave HTML pages switching files on scroll (the bug) or trap a
 * non-HTML page with no swipe (the regression the diagnosis flags as #1),
 * so every settled content type is pinned, on both pagers.
 *
 * vc228: PDF pages/entries join HTML under the lock (Pranto's order —
 * a selection-handle drag must never slide the view to the next file);
 * both PDF assertions below pin that, and PDF stays OUT of the
 * keeps-swipe lists so the two can never silently disagree.
 *
 * vc237: document (PlainText / non-HTML Text) pages/entries join the
 * lock — browser-grade zoom pans in both axes and selection handles
 * drag sideways, the same drift. Document types stay OUT of the
 * keeps-swipe lists below for the same reason.
 */
class PagerUserScrollEnabledTest {

    // ---- Files pager: pagerUserScrollEnabled(PreviewContent) ----

    @Test
    fun `a settled HTML page locks pager swipe`() {
        assertFalse(pagerUserScrollEnabled(PreviewContent.Html("<p>x</p>", truncated = false)))
        assertFalse(pagerUserScrollEnabled(PreviewContent.Html("<p>x</p>", truncated = true)))
    }

    @Test
    fun `a settled PDF page locks pager swipe`() {
        // vc228: same lock as HTML — the file changes only via the
        // side-arrow step while a PDF is showing.
        assertFalse(pagerUserScrollEnabled(PreviewContent.Pdf(path = "/tmp/a.pdf")))
    }

    @Test
    fun `a settled document page locks pager swipe`() {
        // vc237: TXT/MD/code/extracted text — DocZoom pan + selection
        // handles must never slide the view to the next file.
        assertFalse(
            pagerUserScrollEnabled(PreviewContent.PlainText(text = "hello", truncated = false))
        )
        assertFalse(
            pagerUserScrollEnabled(PreviewContent.PlainText(text = "# hi", truncated = true))
        )
    }

    @Test
    fun `a page whose type is not known yet keeps pager swipe`() {
        // Loading must default to enabled: the settled type is not known,
        // and a page must never be trapped by an unresolved type.
        assertTrue(pagerUserScrollEnabled(PreviewContent.Loading()))
        assertTrue(pagerUserScrollEnabled(PreviewContent.DownloadProgress(1L, 10L)))
    }

    @Test
    fun `every other settled Files content type keeps pager swipe`() {
        val others: List<PreviewContent> = listOf(
            PreviewContent.Image(model = "cover.jpg"),
            PreviewContent.LocalMedia(path = "/tmp/a.mp3", isAudio = true),
            PreviewContent.LocalMedia(path = "/tmp/a.mp4", isAudio = false),
            PreviewContent.StreamedMedia(remoteFileId = "42", isAudio = false),
            PreviewContent.StreamedMedia(remoteFileId = "43", isAudio = true),
            PreviewContent.Archive(entries = emptyList(), format = "ZIP"),
            PreviewContent.RequiresDownload(sizeBytes = 10L),
            PreviewContent.Unsupported(reasonRes = Res.string.preview_fetch_failed),
            PreviewContent.Failed(messageRes = Res.string.preview_fetch_failed)
        )
        for (content in others) {
            assertTrue("swipe must stay enabled for $content", pagerUserScrollEnabled(content))
        }
    }

    // ---- In-zip pager: archivePagerUserScrollEnabled(ArchiveEntryPreview) ----

    @Test
    fun `a settled in-zip HTML entry locks pager swipe`() {
        val html = ArchiveEntryPreview.Text(
            name = "checklist.html",
            text = "<p>x</p>",
            entryIndex = 3,
            isHtml = true
        )
        assertFalse(archivePagerUserScrollEnabled(html))
    }

    @Test
    fun `a settled in-zip PDF entry locks pager swipe`() {
        // vc228: the in-zip PDF renders the same PdfPreview with the
        // same selection, so it takes the same lock as the Files route.
        val pdf = ArchiveEntryPreview.Pdf(name = "a.pdf", path = "/tmp/a.pdf", entryIndex = 6)
        assertFalse(archivePagerUserScrollEnabled(pdf))
    }

    @Test
    fun `a settled in-zip document entry locks pager swipe`() {
        // vc237: the in-zip TXT/MD twin of the Files document lock.
        assertFalse(
            archivePagerUserScrollEnabled(
                ArchiveEntryPreview.Text(
                    name = "notes.txt", text = "hello", entryIndex = 0, isHtml = false
                )
            )
        )
        assertFalse(
            archivePagerUserScrollEnabled(
                ArchiveEntryPreview.Text(
                    name = "readme.md", text = "# hi", entryIndex = 1,
                    isMarkdown = true, isHtml = false
                )
            )
        )
    }

    @Test
    fun `every other settled in-zip entry type keeps pager swipe`() {
        val others: List<ArchiveEntryPreview> = listOf(
            ArchiveEntryPreview.Image(name = "a.jpg", path = "/tmp/a.jpg", entryIndex = 2),
            ArchiveEntryPreview.Audio(name = "a.mp3", path = "/tmp/a.mp3", entryIndex = 3),
            ArchiveEntryPreview.Video(name = "a.mp4", path = "/tmp/a.mp4", entryIndex = 4),
            ArchiveEntryPreview.VideoPlaceholder(name = "b.mp4", entryIndex = 5, sizeBytes = 10L)
        )
        for (preview in others) {
            assertTrue("swipe must stay enabled for $preview", archivePagerUserScrollEnabled(preview))
        }
    }

    // ---- vc212: archiveHtmlComposedDirectly(ArchiveEntryPreview) ----

    @Test
    fun `a settled in-zip HTML entry is composed directly, not in the pager`() {
        val html = ArchiveEntryPreview.Text(
            name = "checklist.html",
            text = "<p>x</p>",
            entryIndex = 3,
            isHtml = true
        )
        assertTrue(archiveHtmlComposedDirectly(html))
    }

    @Test
    fun `every other settled in-zip entry type keeps the pager host`() {
        val others: List<ArchiveEntryPreview> = listOf(
            ArchiveEntryPreview.Text(
                name = "notes.txt", text = "hello", entryIndex = 0, isHtml = false
            ),
            ArchiveEntryPreview.Text(
                name = "readme.md", text = "# hi", entryIndex = 1,
                isMarkdown = true, isHtml = false
            ),
            ArchiveEntryPreview.Image(name = "a.jpg", path = "/tmp/a.jpg", entryIndex = 2),
            ArchiveEntryPreview.Audio(name = "a.mp3", path = "/tmp/a.mp3", entryIndex = 3),
            ArchiveEntryPreview.Video(name = "a.mp4", path = "/tmp/a.mp4", entryIndex = 4),
            ArchiveEntryPreview.VideoPlaceholder(name = "b.mp4", entryIndex = 5, sizeBytes = 10L),
            ArchiveEntryPreview.Pdf(name = "a.pdf", path = "/tmp/a.pdf", entryIndex = 6)
        )
        for (preview in others) {
            assertFalse("pager host must be kept for $preview", archiveHtmlComposedDirectly(preview))
        }
    }
}
