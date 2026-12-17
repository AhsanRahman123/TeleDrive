package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.entity.CacheEntryEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the normal-file route's auto-fetch gate after vc210 (Notes 21 +
 * 10a): the gate is by TYPE only — every viewable type (image, text,
 * APK, PDF, EPUB/OOXML) fetches on open at ANY size, so a remote copy
 * opens exactly like a local one (which never had a size gate) and a
 * just-uploaded large image tapped from Transfers lands in the viewer
 * instead of bouncing to the Download-to-view gate. The pre-vc210 caps
 * (10 MiB image/text/APK, 50 MiB PDF, 20 MiB document) are gone; types
 * with no viewer still keep the gate. The resolver itself needs
 * Telegram/storage collaborators, so the tests target the pure
 * [isAutoFetchable] predicate its resolve() uses.
 */
class PreviewContentResolverTest {

    private companion object {
        const val KIB = 1024L
        const val MIB = 1024L * 1024L
        const val GIB = 1024L * MIB

        const val PDF_MIME = "application/pdf"
        const val EPUB_MIME = "application/epub+zip"
        const val DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val PPTX_MIME =
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    }

    // ---- The remaining in-memory read budget ----

    @Test
    fun `text read budget is 32 MiB`() {
        // The one size value that remains on this route: it bounds the
        // bounded text READ (truncated notice past it), never the file.
        assertEquals(32 * 1024 * 1024, PreviewContentResolver.TEXT_LIMIT)
    }

    // ---- Images: no size gate (the Note 10a Transfers bounce) ----

    @Test
    fun `remote image fetches on open at any size`() {
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "photo.png", 10 * MIB)
        )
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "photo.png", 11 * MIB)
        )
        // The field case: a just-uploaded large photo opened from
        // Transfers -> "View in Pranto Drive".
        assertTrue(
            isAutoFetchable("image/jpeg", FileCategory.IMAGE, "IMG_0001.jpg", 48 * MIB)
        )
        assertTrue(
            isAutoFetchable("image/png", FileCategory.IMAGE, "huge.png", 2 * GIB)
        )
    }

    // ---- PDF ----

    @Test
    fun `remote PDF fetches on open at any size`() {
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "tiny.pdf", 5 * KIB)
        )
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "book.pdf", 51 * MIB)
        )
        assertTrue(
            isAutoFetchable(PDF_MIME, FileCategory.DOCUMENT, "book.pdf", 2 * GIB)
        )
    }

    // ---- EPUB / OOXML ----

    @Test
    fun `remote EPUB and OOXML fetch on open at any size`() {
        assertTrue(
            isAutoFetchable(EPUB_MIME, FileCategory.DOCUMENT, "novel.epub", 21 * MIB)
        )
        assertTrue(
            isAutoFetchable(DOCX_MIME, FileCategory.DOCUMENT, "report.docx", 21 * MIB)
        )
        assertTrue(
            isAutoFetchable(XLSX_MIME, FileCategory.DOCUMENT, "sheet.xlsx", 500 * MIB)
        )
        assertTrue(
            isAutoFetchable(PPTX_MIME, FileCategory.DOCUMENT, "deck.pptx", 500 * MIB)
        )
    }

    // ---- Text and APK ----

    @Test
    fun `text fetches on open at any size, apk never auto-fetches for its icon`() {
        assertTrue(
            isAutoFetchable("text/plain", FileCategory.DOCUMENT, "notes.txt", 11 * MIB)
        )
        assertTrue(
            isAutoFetchable("text/plain", FileCategory.DOCUMENT, "notes.txt", 2 * GIB)
        )
        // vc235 item 14: never download a whole package just to show its icon.
        assertFalse(
            isAutoFetchable(
                "application/vnd.android.package-archive",
                FileCategory.OTHER, "app.apk", 11 * MIB
            )
        )
        assertFalse(
            isAutoFetchable(
                "application/octet-stream",
                FileCategory.OTHER, "app.xapk", 182 * MIB
            )
        )
    }

    // ---- Unchanged rules ----

    @Test
    fun `unsupported small type still requires download`() {
        assertFalse(
            isAutoFetchable(
                "application/octet-stream", FileCategory.OTHER, "blob.bin", 5 * KIB
            )
        )
        assertFalse(
            isAutoFetchable(
                "application/octet-stream", FileCategory.OTHER, "blob.bin", 2 * GIB
            )
        )
        // Streamed media is routed before this gate in resolve(); the
        // predicate itself never auto-fetches it.
        assertFalse(
            isAutoFetchable("video/mp4", FileCategory.VIDEO, "movie.mp4", 5 * KIB)
        )
    }

    // ---- vc244 slice B: foreground priority + latest-wins ----

    private class Vc244Settings : SettingsRepository by unused() {
        override val preferences: Flow<UserPreferences> =
            MutableStateFlow(UserPreferences())
    }

    private class Vc244CacheDao : CacheDao by unused() {
        override suspend fun upsert(entry: CacheEntryEntity) = Unit
        override suspend fun touch(path: String, accessedAt: Long) = Unit
    }

    private class Vc244FilePartDao : FilePartDao by unused() {
        override suspend fun partsOf(fileId: String): List<FilePartEntity> = emptyList()
    }

    private class Vc244StoragePaths(root: File) : AppStoragePaths {
        override val filesDir: File = File(root, "files").apply { mkdirs() }
        override val cacheDir: File = File(root, "cache").apply { mkdirs() }
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }

    private object Vc244Dispatchers : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Default
        override val io: CoroutineDispatcher = Dispatchers.Default
        override val default: CoroutineDispatcher = Dispatchers.Default
    }

    /**
     * Records every downloadDocument call as (remoteFileId, priority).
     * The first call for [hangFirstFor] never emits (the abandoned
     * page's wedged fetch); later calls complete from [downloaded].
     */
    private class Vc244Telegram(
        private val downloaded: File,
        private val hangFirstFor: String? = null
    ) : TelegramClient by unused() {
        val calls = mutableListOf<Pair<String, Int>>()
        private var hung = false

        override fun downloadDocument(
            remoteFileId: String,
            chatId: Long?,
            messageId: Long?,
            queuePriority: Int
        ): Flow<TelegramDownloadEvent> {
            synchronized(calls) { calls += remoteFileId to queuePriority }
            return if (remoteFileId == hangFirstFor && !hung) {
                hung = true
                flow { awaitCancellation() }
            } else {
                flowOf(
                    TelegramDownloadEvent.Completed(
                        downloaded.absolutePath,
                        downloaded.length()
                    )
                )
            }
        }

        override suspend fun deleteLocalCopy(remoteFileId: String) = Unit
    }

    private fun vc244Resolver(root: File, telegram: TelegramClient) =
        PreviewContentResolver(
            storagePaths = Vc244StoragePaths(root),
            telegramClient = telegram,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = object : WrappedKeyRepository by unused() {},
            cacheDao = Vc244CacheDao(),
            filePartDao = Vc244FilePartDao(),
            settingsRepository = Vc244Settings(),
            dispatchers = Vc244Dispatchers,
            remoteArchiveService = RemoteArchiveService(
                telegramClient = telegram,
                filePartDao = Vc244FilePartDao(),
                downloadWriter = object : DownloadWriter by unused() {},
                folderPathResolver = FolderPathResolver(
                    unused<FolderDao>(),
                    ActiveChannel(unused<SettingsRepository>()),
                    unused<FolderTombstoneDao>()
                )
            )
        )

    private fun vc244RemoteText(id: String, sizeBytes: Long) = DriveFile(
        id = id,
        folderId = null,
        name = "$id.txt",
        sizeBytes = sizeBytes,
        mimeType = "text/plain",
        category = FileCategory.DOCUMENT,
        localPath = null,
        contentHash = null,
        chatId = 100L,
        messageId = 200L,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0,
        modifiedAt = 0,
        addedAt = 0
    )

    @Test
    fun `foreground preview fetch asks telegram at priority 32`() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("preview-priority").toFile()
        val downloaded = File(root, "tdlib.txt").apply { writeText("hello preview") }
        val telegram = Vc244Telegram(downloaded)
        val file = vc244RemoteText("a", downloaded.length())
        val contents = vc244Resolver(root, telegram).resolve(file).toList()
        assertTrue(contents.last() is PreviewContent.PlainText)
        assertEquals(listOf("remote-a" to 32), telegram.calls)
        assertEquals(32, PREVIEW_FOREGROUND_QUEUE_PRIORITY)
    }

    @Test
    fun `superseded page emits no Failed and completes after the current page`() =
        runBlocking {
            val root = java.nio.file.Files.createTempDirectory("preview-latest").toFile()
            val downloaded = File(root, "tdlib.txt").apply { writeText("hello preview") }
            val telegram = Vc244Telegram(downloaded, hangFirstFor = "remote-a")
            val resolver = vc244Resolver(root, telegram)
            val abandoned = async {
                resolver.resolve(vc244RemoteText("a", downloaded.length())).toList()
            }
            delay(150)
            val current = async {
                resolver.resolve(vc244RemoteText("b", downloaded.length())).toList()
            }
            val currentContents = current.await()
            assertTrue(currentContents.last() is PreviewContent.PlainText)
            val abandonedContents = abandoned.await()
            assertTrue(
                "superseded page must not emit Failed: $abandonedContents",
                abandonedContents.none { it is PreviewContent.Failed }
            )
            assertTrue(
                "parked page should say it is queued: $abandonedContents",
                abandonedContents.any {
                    it is PreviewContent.DownloadProgress &&
                        it.stage == PreviewFetchStage.QUEUED
                }
            )
            assertTrue(abandonedContents.last() is PreviewContent.PlainText)
            assertTrue(telegram.calls.all { it.second == 32 })
        }
}
