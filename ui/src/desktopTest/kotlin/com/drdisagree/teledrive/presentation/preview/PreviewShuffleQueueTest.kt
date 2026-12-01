package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewShuffleQueueTest {

    private val files = (1..8).map { file("song-$it") }

    @Test
    fun `shuffle off returns the sequence untouched`() {
        assertEquals(files, applyShuffleQueue(files, "song-3", shuffle = false))
    }

    @Test
    fun `shuffle starts at the target and keeps every file exactly once`() {
        val result = applyShuffleQueue(files, "song-3", shuffle = true, random = Random(42))
        assertEquals("song-3", result.first().id)
        assertEquals(files.map { it.id }.toSet(), result.map { it.id }.toSet())
        assertEquals(files.size, result.size)
    }

    @Test
    fun `shuffle with a seeded random actually reorders the tail`() {
        val result = applyShuffleQueue(files, "song-1", shuffle = true, random = Random(7))
        assertTrue(result.drop(1).map { it.id } != files.drop(1).map { it.id })
    }

    @Test
    fun `shuffle is a no-op for single files and unknown targets`() {
        val single = listOf(file("only"))
        assertEquals(single, applyShuffleQueue(single, "only", shuffle = true))
        assertEquals(files, applyShuffleQueue(files, "missing", shuffle = true, random = Random(1)))
    }

    @Test
    fun `route carries the shuffle flag from the sequence`() {
        val sequence = PreviewSequence(
            categories = listOf(FileCategory.AUDIO),
            shuffleQueue = true
        )
        val route = sequence.routeFor("song-1")
        assertEquals("song-1", route.fileId)
        assertEquals("AUDIO", route.categories)
        assertTrue(route.shuffleQueue)
    }

    private fun file(id: String) = DriveFile(
        id = id,
        folderId = "folder",
        name = id,
        sizeBytes = 1L,
        mimeType = "audio/mpeg",
        category = FileCategory.AUDIO,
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
}
