package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.archive.ArchiveExtractionJobs
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.files.StorageInspector
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramLimits
import com.drdisagree.teledrive.core.transfer.CountingBackupSessionTracker
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.BatchSkipReason
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferSort
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.TransferTypeFilter
import com.drdisagree.teledrive.domain.usecase.ValidateUploadUseCase
import com.drdisagree.teledrive.testing.unused
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc241: Transfers paging/search over the whole table (the old 200-row cap
 * made rows unreachable and search miss them), and the batch-enqueue
 * outcome that lets the UI show skips instead of only logging them.
 */
class TransfersPagingTest {

    private val harness = SyncHarness()
    private val database = harness.database

    @After
    fun tearDown() {
        harness.close()
    }

    private fun repository() = TransferRepositoryImpl(
        transferDao = database.transferDao(),
        fileDao = database.fileDao(),
        telegramClient = object : TelegramClient by unused() {
            override suspend fun getLimits() = TelegramLimits.REGULAR
        },
        transferScheduler = object : TransferScheduler {
            override fun kick(allowMetered: Boolean) = Unit
            override fun rekick(allowMetered: Boolean) = Unit
        },
        settingsRepository = harness.settings,
        validateUpload = ValidateUploadUseCase(),
        storageInspector = StorageInspector(harness.storagePaths),
        backupSessionTracker = CountingBackupSessionTracker(
            database.transferDao(),
            database.backupDao()
        ),
        archiveExtractionJobs = ArchiveExtractionJobs()
    )

    private suspend fun row(
        id: String,
        name: String = "$id.bin",
        type: TransferType = TransferType.DOWNLOAD,
        state: TransferState = TransferState.QUEUED,
        sizeBytes: Long = 100,
        transferredBytes: Long = 0,
        priority: Int = 0,
        createdAt: Long = 1
    ) {
        database.transferDao().upsert(
            TransferEntity(
                id = id,
                type = type,
                fileId = null,
                displayName = name,
                localPath = null,
                chatId = null,
                messageId = null,
                remoteFileId = null,
                sizeBytes = sizeBytes,
                transferredBytes = transferredBytes,
                state = state,
                priority = priority,
                createdAt = createdAt,
                updatedAt = createdAt
            )
        )
    }

    private suspend fun page(
        section: TransferSection = TransferSection.ACTIVE,
        search: String = "",
        filter: TransferTypeFilter = TransferTypeFilter.ALL,
        sort: TransferSort = TransferSort.PRIORITY,
        limit: Int = 200
    ) = repository().observeSectionPage(section, search, filter, sort, limit).first()

    private suspend fun matched(
        section: TransferSection = TransferSection.ACTIVE,
        search: String = "",
        filter: TransferTypeFilter = TransferTypeFilter.ALL
    ) = repository().observeSectionMatchCount(section, search, filter).first()

    @Test
    fun `every row is reachable by growing the window, with no duplicates`() = runBlocking {
        repeat(450) { i -> row("t-%03d".format(i), createdAt = i.toLong()) }

        assertEquals(450, matched())
        val firstPage = page(limit = 200)
        val secondPage = page(limit = 400)
        val all = page(limit = 600)

        assertEquals(200, firstPage.size)
        assertEquals(400, secondPage.size)
        assertEquals(450, all.size)
        // The window is a prefix of one order: growing it never reshuffles,
        // duplicates, or skips.
        assertEquals(firstPage.map { it.id }, all.take(200).map { it.id })
        assertEquals(secondPage.map { it.id }, all.take(400).map { it.id })
        assertEquals(450, all.map { it.id }.toSet().size)
        assertEquals("t-449", all.last().id)
    }

    @Test
    fun `search finds rows beyond the first page`() = runBlocking {
        repeat(300) { i -> row("t-%03d".format(i), createdAt = i.toLong()) }
        row("needle", name = "My Needle File.mkv", createdAt = 999)

        val found = page(search = "needle")
        assertEquals(listOf("needle"), found.map { it.id })
        assertEquals(1, matched(search = "NEEDLE"))
        assertEquals(0, matched(search = "not-there"))
    }

    @Test
    fun `search treats percent and underscore as literal characters`() = runBlocking {
        row("pct", name = "100% done.bin")
        row("other", name = "1000 done.bin")
        row("under", name = "a_b.bin")
        row("axb", name = "axb.bin")

        assertEquals(listOf("pct"), page(search = "100%").map { it.id })
        assertEquals(listOf("under"), page(search = "a_b").map { it.id })
    }

    @Test
    fun `type filter and section counts stay SQL-true`() = runBlocking {
        repeat(250) { i -> row("dl-$i", type = TransferType.DOWNLOAD, createdAt = i.toLong()) }
        repeat(30) { i -> row("ul-$i", type = TransferType.UPLOAD, createdAt = i.toLong()) }
        row("zip", type = TransferType.ARCHIVE_DOWNLOAD, createdAt = 500)
        repeat(5) { i ->
            row("failed-$i", state = TransferState.FAILED, createdAt = i.toLong())
        }

        assertEquals(281, matched())
        assertEquals(251, matched(filter = TransferTypeFilter.DOWNLOADS))
        assertEquals(30, matched(filter = TransferTypeFilter.UPLOADS))
        // FAILED filter matches only the failed section, not active rows.
        assertEquals(0, matched(filter = TransferTypeFilter.FAILED))
        assertEquals(
            5,
            matched(TransferSection.FAILED, filter = TransferTypeFilter.FAILED)
        )
        assertEquals(30, page(filter = TransferTypeFilter.UPLOADS, limit = 600).size)
    }

    @Test
    fun `sort orders apply across the whole table`() = runBlocking {
        row("small", name = "b.bin", sizeBytes = 10, createdAt = 3)
        row("large", name = "a.bin", sizeBytes = 999, createdAt = 1)
        row("mid", name = "c.bin", sizeBytes = 50, createdAt = 2)
        row(
            "half", name = "d.bin", sizeBytes = 100, transferredBytes = 50,
            state = TransferState.RUNNING, createdAt = 4
        )

        assertEquals(
            listOf("large", "half", "mid", "small"),
            page(sort = TransferSort.LARGEST).map { it.id }
        )
        assertEquals(
            listOf("large", "small", "mid", "half"),
            page(sort = TransferSort.NAME).map { it.id }
        )
        assertEquals(
            listOf("large", "mid", "small", "half"),
            page(sort = TransferSort.OLDEST).map { it.id }
        )
        assertEquals("half", page(sort = TransferSort.STATUS).first().id)
    }

    @Test
    fun `live updates while paging keep ids unique`() = runBlocking {
        repeat(250) { i -> row("t-%03d".format(i), createdAt = i.toLong()) }
        val before = page(limit = 400)
        // A row finishes (leaves ACTIVE) and a new one arrives mid-scroll.
        database.transferDao().setState("t-000", TransferState.COMPLETED, 10_000)
        row("new", createdAt = 10_001)

        val after = page(limit = 400)
        assertEquals(250, after.size)
        assertEquals(after.size, after.map { it.id }.toSet().size)
        assertTrue(after.none { it.id == "t-000" })
        assertTrue(after.any { it.id == "new" })
        assertEquals(250, before.size)
    }

    @Test
    fun `batch enqueue outcome counts added already-queued and skips by reason`() =
        runBlocking {
            suspend fun file(id: String, localPath: String?) {
                database.fileDao().upsert(
                    FileEntity(
                        id = id,
                        folderId = null,
                        name = "$id.bin",
                        sizeBytes = 100,
                        mimeType = "application/octet-stream",
                        category = FileCategory.OTHER,
                        localPath = localPath,
                        contentHash = null,
                        chatId = TEST_CHAT,
                        messageId = null,
                        remoteFileId = null,
                        remoteUniqueId = null,
                        backupState = BackupState.NONE,
                        createdAt = 1,
                        modifiedAt = 1,
                        addedAt = 1
                    )
                )
            }
            file("valid", "/tmp/valid.bin")
            file("no-local", null)
            file("already", "/tmp/already.bin")
            database.transferDao().upsert(
                TransferEntity(
                    id = "existing",
                    type = TransferType.BACKUP,
                    fileId = "already",
                    displayName = "already.bin",
                    localPath = null,
                    chatId = TEST_CHAT,
                    messageId = null,
                    remoteFileId = null,
                    sizeBytes = 100,
                    state = TransferState.QUEUED,
                    createdAt = 1,
                    updatedAt = 1
                )
            )

            val result = repository().enqueueBackupBatch(
                listOf("valid", "no-local", "already", "missing-id"),
                "session-1"
            )

            val outcome = (result as AppResult.Success).value
            assertEquals(1, outcome.added)
            assertEquals(1, outcome.alreadyQueued)
            assertEquals(2, outcome.skipped)
            assertEquals(1, outcome.skippedByReason[BatchSkipReason.NO_LOCAL_COPY])
            assertEquals(1, outcome.skippedByReason[BatchSkipReason.MISSING])
            // Nothing silently partial: every id handed in is accounted for.
            assertEquals(
                4,
                outcome.added + outcome.alreadyQueued + outcome.skipped
            )
        }
}
