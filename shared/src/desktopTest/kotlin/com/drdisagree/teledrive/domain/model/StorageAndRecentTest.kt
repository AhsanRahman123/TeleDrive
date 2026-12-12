package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc235 items 22/23: storage-by-kind aggregation and the Recent merge.
 */
class StorageAndRecentTest {

    private fun channel(
        chatId: Long,
        title: String,
        active: Boolean = false,
        indexed: Boolean = true
    ) = DriveChannel(
        chatId = chatId,
        title = title,
        fileCount = 0,
        remoteFileCount = 0,
        storedBytes = 0,
        backupFolders = emptySet(),
        photoPath = null,
        isActive = active,
        isIndexed = indexed,
        lastOpenedAt = 0
    )

    @Test
    fun `storage groups per channel zero-fills kinds and splits trash`() {
        val rows = listOf(
            ChannelKindUsage(1L, FileCategory.VIDEO, 10, 1_000, 2, 50),
            ChannelKindUsage(1L, FileCategory.IMAGE, 5, 100, 0, 0),
            ChannelKindUsage(2L, FileCategory.AUDIO, 3, 300, 0, 0),
            ChannelKindUsage(null, FileCategory.DOCUMENT, 1, 10, 0, 0)
        )
        val channels = listOf(
            channel(1L, "TeleDrive Main", active = true),
            channel(2L, "TeleDrive Music"),
            channel(3L, "TeleDrive Empty", indexed = false)
        )
        val result = aggregateStorageByKind(rows, channels)

        // Active first, then by size, local-only last; empty channel kept.
        assertEquals(listOf(1L, 2L, 3L, null), result.map { it.chatId })
        val main = result[0]
        assertEquals(15, main.totalFiles)
        assertEquals(1_100L, main.totalBytes)
        assertEquals(2, main.trashedFiles)
        assertEquals(50L, main.trashedBytes)
        assertEquals(FileCategory.entries.size, main.kinds.size)
        assertEquals(
            0,
            main.kinds.first { it.category == FileCategory.ARCHIVE }.fileCount
        )
        assertTrue(result[2].indexMayBeIncomplete)
        assertFalse(main.indexMayBeIncomplete)
        assertTrue(result[3].isLocalOnly)
        val video = main.kinds.first { it.category == FileCategory.VIDEO }
        assertEquals(1000f / 1100f, video.shareOf(main.totalBytes), 0.0001f)
        assertEquals(0f, video.shareOf(0L), 0f)
    }

    @Test
    fun `storage keeps index rows for unregistered channels`() {
        val result = aggregateStorageByKind(
            listOf(ChannelKindUsage(99L, FileCategory.OTHER, 1, 7, 0, 0)),
            emptyList()
        )
        assertEquals(1, result.size)
        assertEquals(99L, result[0].chatId)
        assertEquals(null, result[0].channel)
        assertEquals(7L, result[0].totalBytes)
    }

    private fun file(
        id: String,
        addedAt: Long,
        hidden: Boolean = false,
        archived: Boolean = false,
        trashedAt: Long? = null
    ) = DriveFile(
        id = id,
        folderId = null,
        name = "$id.mp4",
        sizeBytes = 1,
        mimeType = "video/mp4",
        category = FileCategory.VIDEO,
        localPath = null,
        contentHash = null,
        chatId = 1L,
        messageId = 1L,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.BACKED_UP,
        isHidden = hidden,
        isArchived = archived,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = trashedAt,
        createdAt = addedAt,
        modifiedAt = addedAt,
        addedAt = addedAt
    )

    @Test
    fun `recent merges opened and added newest first`() {
        val state = RecentState(
            opened = listOf(RecentEntry("old-but-opened", 500L))
        )
        val merged = mergeRecentFiles(
            state = state,
            openedFiles = listOf(file("old-but-opened", addedAt = 10L)),
            recentlyAdded = listOf(
                file("new-add", addedAt = 400L),
                file("older-add", addedAt = 100L)
            )
        )
        assertEquals(
            listOf("old-but-opened", "new-add", "older-add"),
            merged.map { it.file.id }
        )
        assertTrue(merged[0].wasOpened)
        assertFalse(merged[1].wasOpened)
    }

    @Test
    fun `recent clear hides old adds and history but not new activity`() {
        val state = RecentState(
            opened = listOf(RecentEntry("a", 100L)),
            clearedAtEpochMs = 200L
        )
        val merged = mergeRecentFiles(
            state = state,
            openedFiles = listOf(file("a", addedAt = 50L)),
            recentlyAdded = listOf(
                file("before-clear", addedAt = 150L),
                file("after-clear", addedAt = 250L)
            )
        )
        // "a" was opened before the clear watermark only via history the
        // clear would have emptied; with history present it still shows by
        // its opened time. The added half honours the watermark.
        assertEquals(listOf("after-clear", "a"), merged.map { it.file.id })

        val cleared = state.cleared(nowEpochMs = 300L)
        val afterClear = mergeRecentFiles(
            state = cleared,
            openedFiles = emptyList(),
            recentlyAdded = listOf(
                file("after-clear", addedAt = 250L),
                file("brand-new", addedAt = 350L)
            )
        )
        assertEquals(listOf("brand-new"), afterClear.map { it.file.id })
    }

    @Test
    fun `recent dismiss hides until reopened and put-away files never show`() {
        val state = RecentState(dismissed = mapOf("a" to 200L))
        val merged = mergeRecentFiles(
            state = state,
            openedFiles = emptyList(),
            recentlyAdded = listOf(
                file("a", addedAt = 100L),
                file("hidden", addedAt = 900L, hidden = true),
                file("archived", addedAt = 900L, archived = true),
                file("trashed", addedAt = 900L, trashedAt = 950L),
                file("visible", addedAt = 300L)
            )
        )
        assertEquals(listOf("visible"), merged.map { it.file.id })

        val reopened = state.recordOpened("a", nowEpochMs = 400L)
        assertFalse(reopened.dismissed.containsKey("a"))
        assertEquals("a", reopened.opened.first().fileId)
    }

    @Test
    fun `recent state codec round-trips and tolerates damage`() {
        val state = RecentState(
            opened = listOf(RecentEntry("id\twith\ttabs", 5L), RecentEntry("b", 4L)),
            clearedAtEpochMs = 3L,
            dismissed = mapOf("c" to 2L)
        )
        assertEquals(state, RecentStateCodec.decode(RecentStateCodec.encode(state)))
        assertEquals(RecentState(), RecentStateCodec.decode(null))
        assertEquals(RecentState(), RecentStateCodec.decode("garbage"))
        val damaged = RecentStateCodec.encode(state) + "opened\tNaN\tx\nbroken-line\n"
        assertEquals(state, RecentStateCodec.decode(damaged))
    }

    @Test
    fun `recent record caps history and moves reopened to front`() {
        var state = RecentState()
        repeat(RecentState.MAX_OPENED + 10) { i ->
            state = state.recordOpened("f$i", nowEpochMs = i.toLong())
        }
        assertEquals(RecentState.MAX_OPENED, state.opened.size)
        state = state.recordOpened("f150", nowEpochMs = 9999L)
        assertEquals("f150", state.opened.first().fileId)
        assertEquals(1, state.opened.count { it.fileId == "f150" })
    }
}
