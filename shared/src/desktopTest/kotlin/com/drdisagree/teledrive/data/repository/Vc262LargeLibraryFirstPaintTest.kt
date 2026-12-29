package com.drdisagree.teledrive.data.repository

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.FileQueryBuilder
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc262 large-library proof: 12k+ folders / 110k+ files in a
 * realistic tree (plus hidden/archived/favorite/offline/trashed
 * subsets). Every section's first paint — the first emission its
 * screen waits on — must land well inside the 15 s load timeout;
 * the assert bound is 2 s on this VM (faster than his itel S23, so
 * the printed numbers, not just the bound, are the evidence).
 * Recursive counts must land after via decoration, exact.
 */
class Vc262LargeLibraryFirstPaintTest {

    @Test
    fun `every section first-paints on a 100k row library and counts land after`() =
        runBlocking {
            val dbFile = File.createTempFile("teledrive-vc262-large", ".db")
            dbFile.delete()
            // Create the current schema, then bulk-load raw. Room
            // creates tables lazily, so touch a DAO before closing.
            val schemaDb = openDatabase(dbFile)
            schemaDb.folderDao().byId("schema-touch")
            schemaDb.close()
            val counts = seed(dbFile)
            println("VC262-PERF fixture folders=${counts.first} files=${counts.second}")
            assertTrue(counts.first > 10_000)
            assertTrue(counts.second > 100_000)

            val database = openDatabase(dbFile)
            val harness = SyncHarness()
            try {
                val folders = database.folderDao()
                val files = database.fileDao()
                val repository = repository(database, harness)

                // Home inputs.
                measure("home-aggregates") { files.observeHomeAggregates(TEST_CHAT).first() }
                measure("home-storage") { files.observeUsageByCategory(TEST_CHAT).first() }
                measure("home-recent") { files.observeRecent(12, TEST_CHAT).first() }
                measure("home-favorites-rows") { folders.observeFavoriteRows(TEST_CHAT).first() }

                // Files root + folder open (rows first).
                val rootRows = measure("files-root-rows") {
                    folders.observeChildrenRowsScoped(null, TEST_CHAT, false, false).first()
                }
                // 40 top folders minus the hidden and archived ones.
                assertEquals(38, rootRows.size)
                measure("folder-open-rows") {
                    folders.observeChildrenRowsScoped("top0", TEST_CHAT, false, false).first()
                }

                // Repository listing: first emission paints, decoration
                // lands after with exact recursive totals for top0.
                val startedAt = System.currentTimeMillis()
                var firstMs = -1L
                var decoratedMs = -1L
                var directCount = -1
                var recursiveCount = -1
                try {
                    withTimeout(30_000) {
                        repository.observeFolders(
                        parentId = null, showHidden = false, showArchived = false
                    ).collect { rows ->
                        val top0 = rows.single { it.id == "top0" }
                        if (firstMs < 0) {
                            firstMs = System.currentTimeMillis() - startedAt
                            directCount = top0.fileCount
                        }
                        if (top0.totalSizeBytes > 0) {
                            decoratedMs = System.currentTimeMillis() - startedAt
                            recursiveCount = top0.fileCount
                            throw StopCollecting
                        }
                        }
                    }
                } catch (stop: StopCollecting) {
                    // Decorated emission received; stop collecting.
                }
                println(
                    "VC262-PERF files-root-repository first=${firstMs}ms " +
                        "decorated=${decoratedMs}ms direct=$directCount recursive=$recursiveCount"
                )
                assertTrue("repository first paint ${firstMs}ms", firstMs in 0L until 2_000L)
                assertTrue("recursive $recursiveCount > direct $directCount",
                    recursiveCount > directCount)

                // Gallery: albums aggregate + first paging page.
                measure("gallery-albums") {
                    files.observeAlbumsScoped(
                        false, false, TEST_CHAT,
                        listOf("IMAGE", "VIDEO", "AUDIO")
                    ).first()
                }
                measure("gallery-first-page") {
                    val source = files.pagingSource(
                        FileQueryBuilder.build(
                            FileQuerySpec(
                                chatId = TEST_CHAT,
                                categories = listOf(
                                    FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO
                                )
                            )
                        )
                    )
                    val result = source.load(
                        PagingSource.LoadParams.Refresh(
                            key = null, loadSize = 60, placeholdersEnabled = false
                        )
                    )
                    assertTrue(result is PagingSource.LoadResult.Page)
                    (result as PagingSource.LoadResult.Page).data.size
                }

                // Collections rows.
                measure("collection-favorites") { folders.observeFavoriteRows(TEST_CHAT).first() }
                measure("collection-offline") {
                    folders.observeAvailableOfflineRows(TEST_CHAT).first()
                }
                measure("collection-archived") { folders.observeArchivedRows(TEST_CHAT).first() }
                measure("collection-hidden") { folders.observeHiddenRows(TEST_CHAT).first() }

                // Trash roots.
                measure("trash-file-roots") { files.observeTrashRoots(TEST_CHAT).first() }
                measure("trash-folder-roots") { folders.observeTrashRoots(TEST_CHAT).first() }

                // Search: folder match + file match.
                measure("search-folders") {
                    folders.observeMatchingRowsScoped(
                        "%needle%", TEST_CHAT, false, false, true, 200
                    ).first()
                }
                measure("search-files") {
                    files.observeList(
                        FileQueryBuilder.build(
                            FileQuerySpec(chatId = TEST_CHAT, nameQuery = "needle")
                        )
                    ).first()
                }

                // Decoration pass itself.
                val decorationStartedAt = System.currentTimeMillis()
                val decoration = computeFolderDecoration(
                    folders.decorationFolders(TEST_CHAT),
                    folders.decorationFileAggregates(TEST_CHAT),
                    folders.decorationUploadingAggregates(TEST_CHAT)
                )
                val decorationMs = System.currentTimeMillis() - decorationStartedAt
                println(
                    "VC262-PERF decoration-pass ${decorationMs}ms " +
                        "folders=${decoration.size}"
                )
                assertTrue("decoration ${decorationMs}ms", decorationMs < 5_000)
            } finally {
                harness.close()
                database.close()
                dbFile.delete()
            }
        }

    private object StopCollecting : Exception()

    private suspend fun <T> measure(section: String, block: suspend () -> T): T {
        val startedAt = System.currentTimeMillis()
        val result = withTimeout(30_000) { block() }
        val elapsed = System.currentTimeMillis() - startedAt
        println("VC262-PERF $section ${elapsed}ms")
        assertTrue("$section first paint ${elapsed}ms must be < 2000ms", elapsed < 2_000)
        return result
    }

    private fun openDatabase(file: File): TeleDriveDatabase =
        Room.databaseBuilder<TeleDriveDatabase>(name = file.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

    private fun repository(database: TeleDriveDatabase, harness: SyncHarness) =
        FileRepositoryImpl(
            fileDao = database.fileDao(),
            folderDao = database.folderDao(),
            filePartDao = database.filePartDao(),
            publishScheduler = harness.scheduler,
            localCopyDeleter = object : LocalCopyDeleter {
                override fun delete(paths: List<String>) =
                    LocalCleanup(deletedCount = 0)

                override fun isGone(path: String) = true
            },
            telegramClient = harness.telegram,
            manifestCodec = harness.codec,
            folderPathResolver = harness.folderPaths,
            activeChannel = harness.activeChannel,
            noteStore = NoteStore(harness.storagePaths),
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = unused<WrappedKeyRepository>(),
            settingsRepository = harness.settings,
            fileImporter = unused<FileImporter>(),
            storagePaths = harness.storagePaths,
            mediaMetadataExtractor = object : MediaMetadataExtractor {
                override fun extract(file: File, mimeType: String) =
                    MediaInfo(null, null, null)
            },
            database = database
        )

    /** Returns folder count to file count. */
    private fun seed(dbFile: File): Pair<Int, Int> {
        var folderCount = 0
        var fileCount = 0
        BundledSQLiteDriver().open(dbFile.absolutePath).use { connection ->
            connection.execSQL("BEGIN")
            val folderStmt = connection.prepare(
                "INSERT INTO folders (id, chatId, parentId, name, isHidden, isArchived," +
                    " isFavorite, isAvailableOffline, trashedAt, preTrashParentId," +
                    " pendingPublish, createdAt, modifiedAt, changedAt, extra)" +
                    " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 0, ?, ?, ?, NULL)"
            )
            val fileStmt = connection.prepare(
                "INSERT INTO files (id, folderId, name, sizeBytes, mimeType, category," +
                    " localPath, contentHash, chatId, messageId, remoteFileId," +
                    " remoteUniqueId, backupState, isHidden, isArchived, isFavorite," +
                    " isAvailableOffline, isEncrypted, width, height, durationMs," +
                    " trashedAt, preTrashFolderId, pendingPublish, partCount," +
                    " iconFileId, createdAt, modifiedAt, addedAt, manifestExtra," +
                    " remoteBase, publishAttempts, lastPublishError, publishParked)" +
                    " VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, 'BACKED_UP'," +
                    " ?, ?, 0, 0, 0, NULL, NULL, NULL, ?, ?, 0, 0, NULL, ?, ?, ?," +
                    " NULL, NULL, 0, NULL, 0)"
            )
            fun addFolder(
                id: String,
                parentId: String?,
                name: String,
                hidden: Boolean = false,
                archived: Boolean = false,
                favorite: Boolean = false,
                offline: Boolean = false,
                trashedAt: Long? = null
            ) {
                folderStmt.bindText(1, id)
                folderStmt.bindLong(2, TEST_CHAT)
                if (parentId == null) folderStmt.bindNull(3) else folderStmt.bindText(3, parentId)
                folderStmt.bindText(4, name)
                folderStmt.bindLong(5, if (hidden) 1 else 0)
                folderStmt.bindLong(6, if (archived) 1 else 0)
                folderStmt.bindLong(7, if (favorite) 1 else 0)
                folderStmt.bindLong(8, if (offline) 1 else 0)
                if (trashedAt == null) folderStmt.bindNull(9) else folderStmt.bindLong(9, trashedAt)
                folderStmt.bindLong(10, 1_000L + folderCount)
                folderStmt.bindLong(11, 1_000L + folderCount)
                folderStmt.bindLong(12, 1_000L + folderCount)
                folderStmt.step()
                folderStmt.reset()
                folderStmt.clearBindings()
                folderCount++
            }
            val categories = listOf(
                "IMAGE" to "image/jpeg", "VIDEO" to "video/mp4",
                "AUDIO" to "audio/mpeg", "DOCUMENT" to "application/pdf"
            )
            fun addFile(
                folderId: String?,
                name: String,
                trashedAt: Long? = null,
                preTrashFolderId: String? = null
            ) {
                val (category, mime) = categories[fileCount % categories.size]
                val id = "file$fileCount"
                fileStmt.bindText(1, id)
                if (folderId == null) fileStmt.bindNull(2) else fileStmt.bindText(2, folderId)
                fileStmt.bindText(3, name)
                fileStmt.bindLong(4, 1_000L + (fileCount % 10_000))
                fileStmt.bindText(5, mime)
                fileStmt.bindText(6, category)
                if (fileCount % 7 == 0) fileStmt.bindText(7, "/data/$id")
                else fileStmt.bindNull(7)
                fileStmt.bindLong(8, TEST_CHAT)
                fileStmt.bindLong(9, 100_000L + fileCount)
                fileStmt.bindText(10, "remote-$id")
                fileStmt.bindText(11, "unique-$id")
                fileStmt.bindLong(12, if (fileCount % 997 == 0) 1 else 0)
                fileStmt.bindLong(13, if (fileCount % 991 == 0) 1 else 0)
                if (trashedAt == null) fileStmt.bindNull(14) else fileStmt.bindLong(14, trashedAt)
                if (preTrashFolderId == null) fileStmt.bindNull(15)
                else fileStmt.bindText(15, preTrashFolderId)
                fileStmt.bindLong(16, 1_000L + fileCount)
                fileStmt.bindLong(17, 1_000L + fileCount)
                fileStmt.bindLong(18, 1_000L + fileCount)
                fileStmt.step()
                fileStmt.reset()
                fileStmt.clearBindings()
                fileCount++
            }

            // 40 top x 10 x 10 x 2 leaf = 12,440 folders, 9 files each.
            for (top in 0 until 40) {
                val topId = "top$top"
                addFolder(
                    topId, null, if (top == 0) "needle-top" else "Top $top",
                    favorite = top % 8 == 0, offline = top % 10 == 0,
                    archived = top == 39, hidden = top == 38
                )
                repeat(9) { addFile(topId, "top$top-file$it.jpg") }
                for (mid in 0 until 10) {
                    val midId = "$topId-mid$mid"
                    addFolder(midId, topId, "Mid $top-$mid", favorite = mid == 0 && top % 8 == 0)
                    repeat(9) { addFile(midId, "mid-file$it.jpg") }
                    for (sub in 0 until 10) {
                        val subId = "$midId-sub$sub"
                        addFolder(subId, midId, "Sub $top-$mid-$sub")
                        repeat(9) { addFile(subId, "sub-file$it.jpg") }
                        for (leaf in 0 until 2) {
                            val leafId = "$subId-leaf$leaf"
                            addFolder(leafId, subId, "Leaf $top-$mid-$sub-$leaf")
                            repeat(9) {
                                addFile(
                                    leafId,
                                    if (it == 0 && leaf == 0 && sub == 0 && mid == 0)
                                        "needle-file-$top.jpg"
                                    else "leaf-file$it.jpg"
                                )
                            }
                        }
                    }
                }
            }
            // Root files + trash.
            repeat(500) { addFile(null, "root-file$it.jpg") }
            for (trash in 0 until 100) {
                val trashId = "trashed$trash"
                addFolder(trashId, null, "Trashed $trash", trashedAt = 5_000L + trash)
                repeat(10) {
                    addFile(null, "trashed-file$it.jpg", trashedAt = 5_000L, preTrashFolderId = trashId)
                }
            }
            repeat(1_000) { addFile(null, "trashed-root$it.jpg", trashedAt = 6_000L + it) }
            folderStmt.close()
            fileStmt.close()
            connection.execSQL("COMMIT")
        }
        return folderCount to fileCount
    }
}
