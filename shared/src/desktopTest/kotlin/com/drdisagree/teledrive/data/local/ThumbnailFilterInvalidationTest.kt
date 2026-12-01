package com.drdisagree.teledrive.data.local

import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingSource.LoadParams
import androidx.paging.PagingSource.LoadResult
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailEntity
import com.drdisagree.teledrive.data.repository.SyncHarness
import com.drdisagree.teledrive.data.repository.TEST_CHAT
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 44 regression tests.
 *
 * The Gallery "No thumbnail" filter's SQL reads the thumbnails table, but the
 * plain @RawQuery paging source observes only files/folders, so a thumbnail
 * generated on display (the tile renderer's on-demand generation upserts a
 * thumbnails row) never invalidated the filtered listing: the item stayed,
 * now showing its new thumbnail. These tests drive the thumbnail-aware DAO
 * variants the repository routes thumbnail-filtered specs to, against a real
 * Room database — the same thumbnails-table state the renderer writes.
 */
class ThumbnailFilterInvalidationTest {

    private val harness = SyncHarness()
    private val files = harness.database.fileDao()
    private val thumbnails = harness.database.thumbnailDao()
    private val config = PagingConfig(
        pageSize = 60,
        prefetchDistance = 120,
        enablePlaceholders = false
    )

    @After
    fun tearDown() = harness.close()

    @Test
    fun `no-thumbnail gallery listing drops an item once its thumbnail exists`() = runBlocking {
        files.upsert(file("plain"))
        files.upsert(file("cached"))
        thumbnails.upsert(thumbnail("cached"))

        val missingSpec = FileQuerySpec(chatId = TEST_CHAT, missingThumbnailOnly = true)
        val source = files.pagingSourceWithThumbnails(FileQueryBuilder.build(missingSpec))
        assertEquals(listOf("plain"), loadIds(source))
        assertFalse(source.invalid)

        // What the tile renderer does on display: generate + cache a thumbnail.
        thumbnails.upsert(thumbnail("plain"))
        awaitInvalid(source)

        val refreshed = files.pagingSourceWithThumbnails(FileQueryBuilder.build(missingSpec))
        assertEquals(emptyList<String>(), loadIds(refreshed))

        val withSpec = FileQuerySpec(chatId = TEST_CHAT, withThumbnailOnly = true)
        val withSource = files.pagingSourceWithThumbnails(FileQueryBuilder.build(withSpec))
        assertEquals(setOf("plain", "cached"), loadIds(withSource).toSet())
    }

    @Test
    fun `no-thumbnail album listing drops an item once its thumbnail exists`() = runBlocking {
        harness.database.folderDao().upsert(
            FolderEntity(
                id = "album",
                chatId = TEST_CHAT,
                parentId = null,
                name = "local send",
                createdAt = 1L,
                modifiedAt = 1L
            )
        )
        files.upsert(file("in-album", folderId = "album"))
        files.upsert(file("outside", folderId = null))

        val albumSpec = FileQuerySpec(
            chatId = TEST_CHAT,
            folderId = "album",
            filterByFolder = true,
            missingThumbnailOnly = true
        )
        val source = files.pagingSourceWithThumbnails(FileQueryBuilder.build(albumSpec))
        assertEquals(listOf("in-album"), loadIds(source))

        thumbnails.upsert(thumbnail("in-album"))
        awaitInvalid(source)

        val refreshed = files.pagingSourceWithThumbnails(FileQueryBuilder.build(albumSpec))
        assertEquals(emptyList<String>(), loadIds(refreshed))
    }

    @Test
    fun `no-thumbnail observe list re-emits without an item once its thumbnail exists`() =
        runBlocking {
            files.upsert(file("plain"))
            val spec = FileQuerySpec(chatId = TEST_CHAT, missingThumbnailOnly = true)
            val flow = files.observeListWithThumbnails(FileQueryBuilder.build(spec))
            assertEquals(listOf("plain"), flow.first().map { it.id })

            val next = async { flow.first { rows -> rows.none { it.id == "plain" } } }
            thumbnails.upsert(thumbnail("plain"))
            withTimeout(10_000) { next.await() }
        }

    @Test
    fun `plain paging source does not invalidate on thumbnail writes - the pre-fix defect`() =
        runBlocking {
            files.upsert(file("plain"))
            val spec = FileQuerySpec(chatId = TEST_CHAT, missingThumbnailOnly = true)
            val source = files.pagingSource(FileQueryBuilder.build(spec))
            assertEquals(listOf("plain"), loadIds(source))

            thumbnails.upsert(thumbnail("plain"))
            // Give the invalidation tracker ample time: it must NOT fire for the
            // plain source, whose observedEntities omit the thumbnails table.
            repeat(20) { delay(100) }
            assertFalse(
                "plain source must stay valid on thumbnails writes (Note 44 defect pin)",
                source.invalid
            )
        }

    private suspend fun loadIds(source: PagingSource<Int, FileEntity>): List<String> {
        val result = source.load(LoadParams.Refresh(0, config.initialLoadSize, false))
        return (result as LoadResult.Page).data.map { it.id }
    }

    private suspend fun awaitInvalid(source: PagingSource<Int, FileEntity>) {
        withTimeout(10_000) {
            while (!source.invalid) delay(50)
        }
        assertTrue(source.invalid)
    }

    private fun file(id: String, folderId: String? = null) = FileEntity(
        id = id,
        folderId = folderId,
        name = "$id.jpg",
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = TEST_CHAT,
        messageId = null,
        remoteFileId = "r-$id",
        remoteUniqueId = "u-$id",
        backupState = BackupState.BACKED_UP,
        createdAt = 1,
        modifiedAt = 1,
        addedAt = 1
    )

    private fun thumbnail(fileId: String) = ThumbnailEntity(
        fileId = fileId,
        path = "/cache/$fileId.thumb",
        encrypted = false,
        width = 512,
        height = 512,
        sizeBytes = 1_024L,
        generatedAt = 10L,
        lastAccessAt = 20L
    )
}
