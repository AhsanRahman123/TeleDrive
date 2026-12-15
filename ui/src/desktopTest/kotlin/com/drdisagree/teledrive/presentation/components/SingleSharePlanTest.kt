package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc238 slice B item 8: player Share never ends in silence. */
class SingleSharePlanTest {

    @Test
    fun `local existing file shares the file with resolved mime`() {
        val plan = planSingleShare(
            file(localPath = "/tmp/movie.mkv", mimeType = "application/octet-stream"),
            localFileExists = true
        )
        assertEquals(SingleShareKind.FILE, plan.kind)
        assertEquals("/tmp/movie.mkv", plan.localPath)
        assertEquals("video/x-matroska", plan.mimeType)
    }

    @Test
    fun `remote only file shares its telegram link`() {
        val plan = planSingleShare(file(localPath = null), localFileExists = false)
        assertEquals(SingleShareKind.LINK, plan.kind)
        assertTrue(plan.link!!.startsWith("https://t.me/c/"))
    }

    @Test
    fun `stale local path falls back to the link instead of silence`() {
        val plan = planSingleShare(
            file(localPath = "/gone/movie.mkv"),
            localFileExists = false
        )
        assertEquals(SingleShareKind.LINK, plan.kind)
    }

    @Test
    fun `no local copy and no link is an honest failure message`() {
        val plan = planSingleShare(
            file(localPath = null, chatId = null, messageId = null),
            localFileExists = false
        )
        assertEquals(SingleShareKind.UNAVAILABLE, plan.kind)
        assertTrue(plan.failureMessage!!.contains("movie.mkv"))
    }

    private fun file(
        localPath: String?,
        mimeType: String = "video/x-matroska",
        chatId: Long? = -1001234567890L,
        messageId: Long? = 42L shl 20
    ) = DriveFile(
        id = "f1",
        folderId = "folder",
        name = "movie.mkv",
        sizeBytes = 1L,
        mimeType = mimeType,
        category = FileCategory.VIDEO,
        localPath = localPath,
        contentHash = null,
        chatId = chatId,
        messageId = messageId,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.BACKED_UP,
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
}
