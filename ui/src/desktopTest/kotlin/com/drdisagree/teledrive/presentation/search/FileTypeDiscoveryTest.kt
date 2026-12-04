package com.drdisagree.teledrive.presentation.search

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc205 (report 84 note 2): the Documents / Archives type-discovery
 * list is GENERATED from the files present — no hardcoded types.
 *
 * Planted-failure note: with [fileTypeCounts] replaced by a stub
 * returning an empty list, or [fileMatchesType] reduced to a name-only
 * check, the counts and MIME-derived cases below fail — the tests
 * prove the generation and the shown-label rule, not a fixture.
 */
class FileTypeDiscoveryTest {

    private fun file(name: String, mime: String?, category: FileCategory = FileCategory.DOCUMENT) =
        DriveFile(
            id = name,
            folderId = null,
            name = name,
            sizeBytes = 1L,
            mimeType = mime ?: "application/octet-stream",
            category = category,
            localPath = null,
            contentHash = null,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE,
            isHidden = false,
            isArchived = false,
            isFavorite = false,
            isEncrypted = false,
            width = null,
            height = null,
            durationMs = null,
            trashedAt = null,
            createdAt = 0L,
            modifiedAt = 0L,
            addedAt = 0L
        )

    @Test
    fun countsAreGeneratedFromTheFilesPresent() {
        val files = listOf(
            file("a.pdf", "application/pdf"),
            file("b.pdf", "application/pdf"),
            file("c.txt", "text/plain"),
            file("d.epub", "application/epub+zip"),
            file("e.pdf", "application/pdf")
        )
        assertEquals(
            listOf(FileTypeCount("pdf", 3), FileTypeCount("epub", 1), FileTypeCount("txt", 1)),
            fileTypeCounts(files)
        )
    }

    @Test
    fun aTypeNobodyHardcodedStillAppears() {
        // The whole point of the note: a type the developer never
        // listed (here a made-up future extension) shows up on its
        // own the moment a file of that type exists.
        val files = listOf(file("notes.zzqx", null))
        assertEquals(listOf(FileTypeCount("zzqx", 1)), fileTypeCounts(files))
    }

    @Test
    fun extensionlessFilesFallBackToTheMimeSubtypeTheyShow() {
        val files = listOf(file("README", "text/markdown"))
        assertEquals(listOf(FileTypeCount("markdown", 1)), fileTypeCounts(files))
        assertTrue(fileMatchesType(files.single(), "markdown"))
    }

    @Test
    fun matchingUsesTheShownLabelExactly() {
        val pdf = file("Report.PDF", "application/pdf")
        assertTrue(fileMatchesType(pdf, "pdf"))
        assertFalse(fileMatchesType(pdf, "PDF"))
        assertFalse(fileMatchesType(pdf, "txt"))
    }

    @Test
    fun emptySectionHasNoTypes() {
        assertEquals(emptyList<FileTypeCount>(), fileTypeCounts(emptyList()))
    }
}
