package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import com.drdisagree.teledrive.presentation.preview.ArchiveEntryInfo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc238 slice B item 9: in a landscape-height window the info sheets
 * scroll so the last row is reachable, and Close dismisses explicitly.
 */
class InfoSheetLandscapeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `file info last row reachable by scroll in landscape and Close dismisses`() {
        var dismissed = false
        rule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 800.dp, height = 360.dp)) {
                    FileInfoSheet(
                        file = file(),
                        onDismiss = { dismissed = true },
                        folderPath = "Movies/Dexter"
                    )
                }
            }
        }
        rule.waitForIdle()
        // The SHA-256 row is near the bottom of ~20 rows: clipped before
        // vc238, reachable by scrolling now.
        rule.onNodeWithText(HASH).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
        rule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun `folder info Close dismisses`() {
        var dismissed = false
        rule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 800.dp, height = 360.dp)) {
                    FolderInfoSheet(
                        folder = DriveFolder(
                            id = "f1",
                            parentId = null,
                            name = "Dexter",
                            isHidden = false,
                            isArchived = false,
                            isFavorite = true,
                            trashedAt = null,
                            createdAt = 0L,
                            modifiedAt = 0L
                        ),
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Close").performClick()
        rule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun `archive entry info Close dismisses`() {
        var dismissed = false
        rule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 800.dp, height = 360.dp)) {
                    ArchiveEntryInfoSheet(
                        info = ArchiveEntryInfo(
                            entry = ArchiveEntry(
                                name = "Dexter.S01E01.mkv",
                                sizeBytes = 1_500_000_000L,
                                compressedBytes = 1_400_000_000L,
                                isDirectory = false
                            ),
                            archiveName = "Dexter.zip",
                            archiveFormat = "ZIP"
                        ),
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Close").performClick()
        rule.waitForIdle()
        assertTrue(dismissed)
    }

    private fun file() = DriveFile(
        id = "f1",
        folderId = "folder",
        name = "Dexter.S01E01.mkv",
        sizeBytes = 1_500_000_000L,
        mimeType = "video/x-matroska",
        category = FileCategory.VIDEO,
        localPath = "/storage/emulated/0/Download/Dexter.S01E01.mkv",
        contentHash = HASH,
        chatId = -1001234567890L,
        messageId = 42L,
        remoteFileId = "remote-id",
        remoteUniqueId = null,
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = 1920,
        height = 1080,
        durationMs = 3_600_000L,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )

    private companion object {
        const val HASH = "0123456789abcdef0123456789abcdef"
    }
}
