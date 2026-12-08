package com.drdisagree.teledrive.core.telegram

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc224 item 5 — JVM unit tests for the Copy link builder and its
 * selection gate.
 *
 * The ground-truth vector is this project's own record: the "TeleDrive"
 * channel is stored as TDLib chatId -1004381296065 (internal id
 * 4381296065), and the phone-log analysis (report 107) established that
 * TDLib message id 2181038080 >> 20 is server message 2080 in that
 * channel. The link must reproduce exactly that pair.
 *
 * Runs in the standard `testDebugUnitTest` step of the android CI job.
 */
class TelegramMessageLinkTest {

    private fun fixture(
        chatId: Long?,
        messageId: Long?
    ) = DriveFile(
        id = "unit-1",
        folderId = null,
        name = "report.pdf",
        sizeBytes = 2_048L,
        mimeType = "application/pdf",
        category = FileCategory.DOCUMENT,
        localPath = null,
        contentHash = null,
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-unit-1",
        remoteUniqueId = "unique-unit-1",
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

    @Test
    fun groundTruthVector_teledriveChannel() {
        assertEquals(
            "https://t.me/c/4381296065/2080",
            telegramMessageLink(-1004381296065L, 2181038080L)
        )
    }

    @Test
    fun normalFile_convertsBothIds() {
        assertEquals(
            "https://t.me/c/4459178137/12345",
            telegramMessageLink(-1004459178137L, 12345L shl 20)
        )
    }

    @Test
    fun splitFile_fileRefsAreFirstPartRefs() {
        // The publish path records the FIRST part's chat/message as the
        // file's own remote mapping, so a DriveFile carrying a first
        // part's refs links to the first message — no parts lookup.
        val splitFile = fixture(
            chatId = -1004381296065L,
            messageId = 99L shl 20
        )
        assertEquals(
            "https://t.me/c/4381296065/99",
            splitFile.telegramMessageLink()
        )
    }

    @Test
    fun absentOrInvalidRefs_returnNull() {
        assertNull(telegramMessageLink(null, 2181038080L))
        assertNull(telegramMessageLink(-1004381296065L, null))
        assertNull(telegramMessageLink(null, null))
        // Positive chatId is not a -100 channel id.
        assertNull(telegramMessageLink(4381296065L, 2181038080L))
        // Basic-group-style chatId: internal id would be <= 0.
        assertNull(telegramMessageLink(-123456L, 2181038080L))
        // Server message id 0 is not a real message.
        assertNull(telegramMessageLink(-1004381296065L, 0L))
    }

    @Test
    fun capabilitiesGate_singleRemoteFile_hasLink() {
        val remoteFile = fixture(
            chatId = -1004381296065L,
            messageId = 2181038080L
        )
        val capabilities = SelectionCapabilities.of(listOf(remoteFile))
        assertNotNull(capabilities.soleTelegramLink)
        assertEquals(
            "https://t.me/c/4381296065/2080",
            capabilities.soleTelegramLink
        )
    }

    @Test
    fun capabilitiesGate_localOnlyFile_hasNoLink() {
        val localOnlyFile = fixture(chatId = null, messageId = null)
        assertNull(
            SelectionCapabilities.of(listOf(localOnlyFile)).soleTelegramLink
        )
    }

    @Test
    fun capabilitiesGate_twoFiles_hasNoLink() {
        val remoteFile = fixture(
            chatId = -1004381296065L,
            messageId = 2181038080L
        )
        assertNull(
            SelectionCapabilities.of(listOf(remoteFile, remoteFile))
                .soleTelegramLink
        )
    }

    @Test
    fun capabilitiesGate_emptySelection_hasNoLink() {
        assertNull(SelectionCapabilities.of(emptyList()).soleTelegramLink)
    }
}
