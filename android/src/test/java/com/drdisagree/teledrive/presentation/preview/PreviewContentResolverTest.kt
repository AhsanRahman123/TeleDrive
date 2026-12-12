package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the normal-file route's auto-fetch gate after vc210 (Notes 21 +
 * 10a): the gate is by TYPE only — every viewable type (image, text,
 * APK, PDF, EPUB/OOXML) fetches on open at ANY size, so a remote copy
 * opens exactly like a local one (which never had a size gate) and a
 * just-uploaded large image tapped from Transfers lands in the viewer
 * instead of bouncing to the Download-to-view gate. The pre-vc210 caps
 * (10 MiB image/text/APK, 50 MiB PDF, 20 MiB document) are gone; types
 * with no viewer still keep the gate. The resolver itself needs
 * Telegram/storage collaborators, so the tests target the pure
 * [isAutoFetchable] predicate its resolve() uses.
 */
class PreviewContentResolverTest {

    private companion object {
        const val KIB = 1024L
        const val MIB = 1024L * 1024L
        const val GIB = 1024L * MIB

        const val PDF_MIME = "application/pdf"
        const val EPUB_MIME = "application/epub+zip"
        const val DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val PPTX_MIME =
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    }

    // ---- The remaining in-memory read budget ----

    @Test
    fun `text read budget is 32 MiB`() {
        // The one size value that remains on this route: it bounds the
        // bounded text READ (truncated notice past it), never the file.
        assertEquals(32 * 1024 * 1024, PreviewContentResolver.TEXT_LIMIT)
    }

    // ---- Images: no size gate (the Note 10a Transfers bounce) ----

    @Test
    fun `remote image fetches on open at any size`() {
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "photo.png", 10 * MIB)
        )
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "photo.png", 11 * MIB)
        )
        // The field case: a just-uploaded large photo opened from
        // Transfers -> "View in Pranto Drive".
        assertTrue(
            isAutoFetchable("image/jpeg", FileCategory.IMAGE, "IMG_0001.jpg", 48 * MIB)
        )
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "huge.png", 2 * GIB)
        )
    }

    // ---- PDF ----

    @Test
    fun `remote PDF fetches on open at any size`() {
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "tiny.pdf", 5 * KIB)
        )
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "book.pdf", 51 * MIB)
        )
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "book.pdf", 2 * GIB)
        )
    }

    // ---- EPUB / OOXML ----

    @Test
    fun `remote EPUB and OOXML fetch on open at any size`() {
        assertTrue(
            isAutoFetchable(EPUB_MIME, FileCategory.DOCUMENT, "novel.epub", 21 * MIB)
        )
        assertTrue(
            isAutoFetchable(DOCX_MIME, FileCategory.DOCUMENT, "report.docx", 21 * MIB)
        )
        assertTrue(
            isAutoFetchable(XLSX_MIME, FileCategory.DOCUMENT, "sheet.xlsx", 500 * MIB)
        )
        assertTrue(
            isAutoFetchable(PPTX_MIME, FileCategory.DOCUMENT, "deck.pptx", 500 * MIB)
        )
    }

    // ---- Text and APK ----

    @Test
    fun `text fetches on open at any size, apk never auto-fetches for its icon`() {
        assertTrue(
            isAutoFetchable("text/plain", FileCategory.DOCUMENT, "notes.txt", 11 * MIB)
        )
        assertTrue(
            isAutoFetchable("text/plain", FileCategory.DOCUMENT, "notes.txt", 2 * GIB)
        )
        // vc235 item 14: never download a whole package just to show its icon.
        assertFalse(
            isAutoFetchable(
                "application/vnd.android.package-archive",
                FileCategory.OTHER, "app.apk", 11 * MIB
            )
        )
        assertFalse(
            isAutoFetchable(
                "application/octet-stream",
                FileCategory.OTHER, "app.xapk", 182 * MIB
            )
        )
    }

    // ---- Unchanged rules ----

    @Test
    fun `unsupported small type still requires download`() {
        assertFalse(
            isAutoFetchable(
                "application/octet-stream", FileCategory.OTHER, "blob.bin", 5 * KIB
            )
        )
        assertFalse(
            isAutoFetchable(
                "application/octet-stream", FileCategory.OTHER, "blob.bin", 2 * GIB
            )
        )
        // Streamed media is routed before this gate in resolve(); the
        // predicate itself never auto-fetches it.
        assertFalse(
            isAutoFetchable("video/mp4", FileCategory.VIDEO, "movie.mp4", 5 * KIB)
        )
    }
}
