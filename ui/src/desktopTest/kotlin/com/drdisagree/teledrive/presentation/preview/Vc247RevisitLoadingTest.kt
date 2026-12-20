package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class Vc247RevisitLoadingTest {
    private fun file() = DriveFile(
        id = "f1", folderId = null, name = "a.jpg", sizeBytes = 10,
        mimeType = "image/jpeg", category = FileCategory.IMAGE,
        localPath = "/tmp/a.jpg", contentHash = null, chatId = 1, messageId = 2,
        remoteFileId = "r1", remoteUniqueId = null,
        backupState = BackupState.BACKED_UP, isHidden = false, isArchived = false,
        isFavorite = false, isEncrypted = false, width = null, height = null,
        durationMs = null, trashedAt = null, createdAt = 0, modifiedAt = 0, addedAt = 0
    )

    @Test
    fun revisitNeverBlanksTerminalContentWithLoading() = runBlocking {
        var calls = 0
        val out = resolvedPreviewContentFlow(
            fileFlow = flowOf(file()),
            incomingFlow = flowOf(null),
            resolve = {
                calls++
                flow {
                    emit(PreviewContent.Loading(name = "a.jpg"))
                    emit(PreviewContent.Image("/tmp/a.jpg"))
                    // Re-resolve on revisit emits Loading again first.
                    emit(PreviewContent.Loading(name = "a.jpg"))
                    emit(PreviewContent.Image("/tmp/a.jpg"))
                }
            }
        ).toList()
        val afterTerminal = out.dropWhile { it is PreviewContent.Loading }
        assertTrue(
            "Loading after terminal content = double-loading flash: $out",
            afterTerminal.none { it is PreviewContent.Loading }
        )
        assertEquals(PreviewContent.Image("/tmp/a.jpg"), out.last())
    }
}
