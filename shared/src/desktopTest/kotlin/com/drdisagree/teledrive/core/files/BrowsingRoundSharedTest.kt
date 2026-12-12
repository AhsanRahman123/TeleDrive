package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun file(
    id: String,
    name: String,
    mime: String,
    category: FileCategory
) = DriveFile(
    id = id, folderId = null, name = name, sizeBytes = 10, mimeType = mime,
    category = category, localPath = null, contentHash = null, chatId = -1001,
    messageId = 7, remoteFileId = "r", remoteUniqueId = "u",
    backupState = BackupState.BACKED_UP, isHidden = false, isArchived = false,
    isFavorite = false, isEncrypted = false, width = null, height = null,
    durationMs = null, trashedAt = null, createdAt = 0, modifiedAt = 0, addedAt = 0
)

class FileKindTest {
    @Test fun kindsByNameAndMime() {
        assertEquals(FileKind.VIDEO, FileKind.of(file("1", "a.webm", "video/webm", FileCategory.VIDEO)))
        assertEquals(FileKind.PDF, FileKind.of(file("2", "a.pdf", "application/pdf", FileCategory.DOCUMENT)))
        assertEquals(FileKind.APK, FileKind.of(file("3", "a.apk", "application/octet-stream", FileCategory.OTHER)))
        assertEquals(FileKind.XAPK, FileKind.of(file("4", "a.xapk", "application/octet-stream", FileCategory.OTHER)))
        assertEquals(FileKind.ARCHIVE, FileKind.of(file("5", "a.cbz", "application/vnd.comicbook+zip", FileCategory.ARCHIVE)))
    }

    @Test fun documentAndOtherDoNotDoubleCount() {
        val pdf = file("1", "a.pdf", "application/pdf", FileCategory.DOCUMENT)
        assertFalse(FileKind.DOCUMENT.matches(pdf))
        val apk = file("2", "a.apk", "application/octet-stream", FileCategory.OTHER)
        assertFalse(FileKind.OTHER.matches(apk))
        val counts = fileKindCounts(listOf(pdf, apk)).toMap()
        assertEquals(1, counts[FileKind.PDF])
        assertEquals(1, counts[FileKind.APK])
        assertNull(counts[FileKind.DOCUMENT])
    }

    @Test fun placeholderTitlesNameTheKind() {
        assertEquals("XAPK app package", FileKind.placeholderTitle("a.xapk", "", FileCategory.OTHER))
        assertEquals("ZIP archive", FileKind.placeholderTitle("a.zip", "application/zip", FileCategory.ARCHIVE))
        assertEquals("XYZ file", FileKind.placeholderTitle("a.xyz", "", FileCategory.OTHER))
    }

    @Test fun thumbnailPlanNeverWholeFile() {
        assertEquals(
            ThumbnailSource.RANGED_REMOTE,
            thumbnailPlan(FileKind.VIDEO, hasLocalCopy = false, hasRemoteCopy = true, isEncrypted = false)
        )
        assertEquals(
            ThumbnailSource.NONE,
            thumbnailPlan(FileKind.VIDEO, hasLocalCopy = false, hasRemoteCopy = true, isEncrypted = true)
        )
        assertEquals(
            ThumbnailSource.LOCAL_DECODE,
            thumbnailPlan(FileKind.PDF, hasLocalCopy = true, hasRemoteCopy = true, isEncrypted = false)
        )
    }
}

class BrowsingStateTest {
    @Test fun roundTripEscapes() {
        var state = ""
        state = BrowsingState.put(state, "search.query", "a=b%c\nd")
        state = BrowsingState.put(state, "nav.section", "FILES")
        assertEquals("a=b%c\nd", BrowsingState.get(state, "search.query"))
        assertEquals("FILES", BrowsingState.get(state, "nav.section"))
        state = BrowsingState.put(state, "search.query", null)
        assertNull(BrowsingState.get(state, "search.query"))
        assertTrue(state.contains("nav.section"))
    }

    @Test fun malformedLinesSkipped() {
        assertEquals("x", BrowsingState.get("garbage\nk=x\n=nope", "k"))
    }
}
