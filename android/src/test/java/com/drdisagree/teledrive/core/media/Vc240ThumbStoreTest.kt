package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobStatus
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.archive.isActive
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.testing.unused
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc240 thumb slice, store level: funnel counts from lazy settles,
 * eligible-only totals, partial wire caps (no whole >8 MiB AUTO),
 * pause/cancel truth, offset-ordered planner. Host decode stubs fail
 * every grab, so settles land in failed — exactly the counting path.
 */
class Vc240ThumbStoreTest {

    private class FakeFilePartDao : FilePartDao {
        override suspend fun partsOf(fileId: String): List<FilePartEntity> = emptyList()
        override suspend fun upsert(part: FilePartEntity) = throw UnsupportedOperationException()
        override suspend fun partsOfAll(fileIds: List<String>): List<FilePartEntity> =
            throw UnsupportedOperationException()
        override suspend fun countOf(fileId: String): Int = 0
        override suspend fun deleteFor(fileIds: List<String>) =
            throw UnsupportedOperationException()
        override suspend fun byRemoteUniqueId(uniqueId: String): FilePartEntity? =
            throw UnsupportedOperationException()
        override suspend fun byPart(fileId: String, partIndex: Int): FilePartEntity? =
            throw UnsupportedOperationException()
    }

    /** In-memory Telegram counting calls and served bytes; optional per-read delay. */
    private class CountingTelegram(
        private val bytes: ByteArray,
        private val delayMs: Long = 0L
    ) {
        val readCalls = AtomicInteger(0)
        val bytesRead = AtomicLong(0)

        val client: TelegramClient = Proxy.newProxyInstance(
            TelegramClient::class.java.classLoader,
            arrayOf(TelegramClient::class.java),
            InvocationHandler { _, method, args ->
                val info = TelegramFileInfo(
                    fileId = 7,
                    sizeBytes = bytes.size.toLong(),
                    localPath = null,
                    isDownloadingCompleted = true,
                    isDownloadingActive = false,
                    downloadOffset = 0,
                    downloadedPrefixSize = bytes.size.toLong()
                )
                when (method.name) {
                    "resolveFile", "getFileInfo" -> info
                    "readFilePart" -> {
                        readCalls.incrementAndGet()
                        if (delayMs > 0) Thread.sleep(delayMs)
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset >= bytes.size) {
                            ByteArray(0)
                        } else {
                            val chunk = bytes.copyOfRange(
                                offset.toInt(),
                                minOf(offset + count, bytes.size.toLong()).toInt()
                            )
                            bytesRead.addAndGet(chunk.size.toLong())
                            chunk
                        }
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> flowOf(info)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    /** File-backed Telegram for sparse big-entry fixtures, counting served bytes. */
    private class FileTelegram(private val file: File) {
        val bytesRead = AtomicLong(0)
        val client: TelegramClient = Proxy.newProxyInstance(
            TelegramClient::class.java.classLoader,
            arrayOf(TelegramClient::class.java),
            InvocationHandler { _, method, args ->
                val info = TelegramFileInfo(
                    fileId = 7,
                    sizeBytes = file.length(),
                    localPath = null,
                    isDownloadingCompleted = true,
                    isDownloadingActive = false,
                    downloadOffset = 0,
                    downloadedPrefixSize = file.length()
                )
                when (method.name) {
                    "resolveFile", "getFileInfo" -> info
                    "readFilePart" -> {
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset >= file.length()) {
                            ByteArray(0)
                        } else {
                            val want = minOf(count, file.length() - offset).toInt()
                            val chunk = ByteArray(want)
                            RandomAccessFile(file, "r").use { raf ->
                                raf.seek(offset)
                                raf.readFully(chunk)
                            }
                            bytesRead.addAndGet(chunk.size.toLong())
                            chunk
                        }
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> flowOf(info)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    private fun driveFile(id: String = "file-1") = DriveFile(
        id = id,
        folderId = null,
        name = "bundle.zip",
        sizeBytes = 1234,
        mimeType = "application/zip",
        category = FileCategory.ARCHIVE,
        localPath = null,
        contentHash = null,
        chatId = 100L,
        messageId = 200L,
        remoteFileId = "remote-1",
        remoteUniqueId = "unique-1",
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

    private fun service(telegram: TelegramClient) = RemoteArchiveService(
        telegramClient = telegram,
        filePartDao = FakeFilePartDao(),
        downloadWriter = unused<DownloadWriter>(),
        folderPathResolver = FolderPathResolver(
            unused<FolderDao>(),
            ActiveChannel(unused<SettingsRepository>()),
            unused<FolderTombstoneDao>()
        )
    )

    private fun storedZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                val entry = ZipEntry(name)
                entry.method = ZipEntry.STORED
                entry.size = data.size.toLong()
                entry.compressedSize = data.size.toLong()
                val crc = CRC32(); crc.update(data); entry.crc = crc.value
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Sparse stored zip with one big entry (zeros), written without holding it in memory. */
    private fun sparseStoredZip(file: File, entryName: String, entrySize: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            fun w16(v: Int) { raf.write(v and 0xFF); raf.write((v shr 8) and 0xFF) }
            fun w32(v: Long) { for (i in 0 until 4) raf.write(((v shr (8 * i)) and 0xFF).toInt()) }
            val name = entryName.toByteArray(Charsets.UTF_8)
            w32(0x04034b50); w16(20); w16(0x800); w16(0); w16(0); w16(0)
            w32(0); w32(entrySize); w32(entrySize); w16(name.size); w16(0)
            raf.write(name)
            val dataStart = raf.filePointer
            raf.setLength(dataStart + entrySize)
            raf.seek(dataStart + entrySize)
            val cdStart = raf.filePointer
            w32(0x02014b50); w16(20); w16(20); w16(0x800); w16(0); w16(0); w16(0)
            w32(0); w32(entrySize); w32(entrySize)
            w16(name.size); w16(0); w16(0); w16(0); w16(0); w32(0); w32(0)
            raf.write(name)
            val cdSize = raf.filePointer - cdStart
            w32(0x06054b50); w16(0); w16(0); w16(1); w16(1); w32(cdSize); w32(cdStart); w16(0)
        }
    }

    private fun awaitGeneration(
        store: ArchiveEntryThumbnailStore,
        archiveId: String = "file-1",
        timeoutMs: Long = 20_000,
        condition: (ArchiveThumbnailGeneration) -> Boolean
    ): ArchiveThumbnailGeneration {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last: ArchiveThumbnailGeneration? = null
        while (System.currentTimeMillis() < deadline) {
            last = store.generationProgressByArchive.value[archiveId]
            if (last != null && condition(last)) return last
            Thread.sleep(25)
        }
        throw AssertionError("generation condition never met; last=$last")
    }

    @Test
    fun `funnel counts lazy settles and sum invariant holds with eligible-only total`() {
        val cacheDir = Files.createTempDirectory("vc240-funnel").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val entries = listOf(
                "a.jpg" to image, "b.jpg" to image, "c.jpg" to image,
                "notes.txt" to image, "big.mp4" to image
            )
            val telegram = CountingTelegram(storedZip(entries))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            // Listing: 3 images (eligible), txt (ineligible), big.mp4
            // claimed 100 MiB (AUTO-excluded). Total must be 3, listing 5.
            val refs = listOf(
                ArchiveThumbnailEntryRef(0, "a.jpg", image.size.toLong(), image.size.toLong(), 0),
                ArchiveThumbnailEntryRef(1, "b.jpg", image.size.toLong(), image.size.toLong(), 0),
                ArchiveThumbnailEntryRef(2, "c.jpg", image.size.toLong(), image.size.toLong(), 0),
                ArchiveThumbnailEntryRef(3, "notes.txt", image.size.toLong(), image.size.toLong(), 0),
                ArchiveThumbnailEntryRef(
                    4, "big.mp4", 100L * 1024 * 1024, 100L * 1024 * 1024, 0
                )
            )
            val queued = store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO)
            assertEquals(3, queued)
            // A lazy row request for a target joins the same fetch.
            val keyB = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 1, image.size.toLong(), image.size.toLong(), 0
            )
            store.request(
                keyB, driveFile(), 1, "b.jpg", image.size.toLong(), image.size.toLong()
            )
            val terminal = awaitGeneration(store) { !it.status.isActive }
            assertEquals(ArchiveThumbJobStatus.COMPLETED, terminal.status)
            assertEquals(3, terminal.total)
            assertEquals(5, terminal.listingTotal)
            assertEquals(0, terminal.done)
            assertEquals(3, terminal.failed)
            assertEquals(0, terminal.left)
            assertEquals(
                terminal.total,
                terminal.done + terminal.failed + terminal.skipped + terminal.left
            )
            assertTrue("wire not accounted", terminal.wireBytesPulled > 0)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `planner sweeps by data offset with cheap-first lookahead`() {
        val mib = 1024L * 1024
        // Offsets deliberately reverse listing order; visible row first.
        val refs = listOf(
            ArchiveThumbnailEntryRef(0, "a.jpg", 1 * mib, 1 * mib, 0, dataOffset = 90 * mib),
            ArchiveThumbnailEntryRef(1, "b.mp4", 30 * mib, 30 * mib, 0, dataOffset = 10 * mib),
            ArchiveThumbnailEntryRef(2, "c.jpg", 1 * mib, 1 * mib, 0, dataOffset = 50 * mib),
            ArchiveThumbnailEntryRef(3, "d.opus", 4 * mib, 4 * mib, 0, dataOffset = 20 * mib)
        )
        val plan = planArchiveBatchTargets(
            refs, "file-1", ArchiveBatchMode.AUTO,
            visibleEntryIndices = listOf(0),
            isCached = { false }, isFailed = { false }
        )
        // Visible 0 first; rest in one lookahead window, cheap-first by
        // expected wire: c.jpg 1 MiB, d.opus 2 MiB cap, b.mp4 12 MiB cap.
        assertEquals(listOf(0, 2, 3, 1), plan.map { it.ref.entryIndex })
        assertTrue(plan.first { it.ref.entryIndex == 1 }.partial)
    }

    @Test
    fun `auto video over 8 MiB never downloads whole entry`() {
        val cacheDir = Files.createTempDirectory("vc240-wire-video").toFile()
        val zipFile = Files.createTempFile("vc240-video", ".zip").toFile()
        try {
            val entrySize = 40L * 1024 * 1024
            sparseStoredZip(zipFile, "clip.mp4", entrySize)
            val telegram = FileTelegram(zipFile)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val refs = listOf(
                ArchiveThumbnailEntryRef(0, "clip.mp4", entrySize, entrySize, 0, dataOffset = 0)
            )
            assertEquals(1, store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            val terminal = awaitGeneration(store) { !it.status.isActive }
            assertEquals(1, terminal.failed)
            // Wire assertion: partial budget 12 MiB + listing/chunk slack,
            // far below the 40 MiB whole entry.
            assertTrue(
                "whole entry pulled: ${telegram.bytesRead.get()}",
                telegram.bytesRead.get() <= 14L * 1024 * 1024
            )
        } finally {
            cacheDir.deleteRecursively()
            zipFile.delete()
        }
    }

    @Test
    fun `auto audio settles inside the 2 MiB head budget`() {
        val cacheDir = Files.createTempDirectory("vc240-wire-audio").toFile()
        val zipFile = Files.createTempFile("vc240-audio", ".zip").toFile()
        try {
            val entrySize = 20L * 1024 * 1024
            sparseStoredZip(zipFile, "song.opus", entrySize)
            val telegram = FileTelegram(zipFile)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val refs = listOf(
                ArchiveThumbnailEntryRef(0, "song.opus", entrySize, entrySize, 0, dataOffset = 0)
            )
            assertEquals(1, store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            val terminal = awaitGeneration(store) { !it.status.isActive }
            assertEquals(1, terminal.failed)
            assertTrue(
                "audio head budget blown: ${telegram.bytesRead.get()}",
                telegram.bytesRead.get() <= 4L * 1024 * 1024
            )
        } finally {
            cacheDir.deleteRecursively()
            zipFile.delete()
        }
    }

    @Test
    fun `pause reads pausing while current finishes then parks and resume completes`() {
        val cacheDir = Files.createTempDirectory("vc240-pause").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            // Slow reads + pad so each fetch takes real time.
            val zip = storedZip(
                listOf(
                    "a.jpg" to image,
                    "pad.bin" to ByteArray(1200 * 1024),
                    "b.jpg" to image,
                    "pad2.bin" to ByteArray(1200 * 1024),
                    "c.jpg" to image
                )
            )
            val telegram = CountingTelegram(zip, delayMs = 300)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val refs = listOf(0, 2, 4).map { index ->
                ArchiveThumbnailEntryRef(
                    index, "abc"[index / 2] + ".jpg",
                    image.size.toLong(), image.size.toLong(), 0
                )
            }
            assertEquals(3, store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            Thread.sleep(150)
            store.pauseGeneration("file-1")
            val pausing = awaitGeneration(store) { it.pausing || it.status == ArchiveThumbJobStatus.PAUSED }
            assertTrue(pausing.status == ArchiveThumbJobStatus.RUNNING || pausing.pausing ||
                pausing.status == ArchiveThumbJobStatus.PAUSED)
            val parked = awaitGeneration(store) { it.status == ArchiveThumbJobStatus.PAUSED }
            assertTrue("parked with work left", parked.left > 0 || parked.settled == 3)
            store.resumeGeneration("file-1")
            val terminal = awaitGeneration(store) { !it.status.isActive }
            assertEquals(3, terminal.settled)
            assertEquals(0, terminal.left)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `cancel stops everything and count stays frozen`() {
        val cacheDir = Files.createTempDirectory("vc240-cancel").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val zip = storedZip(
                listOf(
                    "a.jpg" to image,
                    "pad.bin" to ByteArray(1200 * 1024),
                    "b.jpg" to image,
                    "pad2.bin" to ByteArray(1200 * 1024),
                    "c.jpg" to image
                )
            )
            val telegram = CountingTelegram(zip, delayMs = 400)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val refs = listOf(0, 2, 4).map { index ->
                ArchiveThumbnailEntryRef(
                    index, "abc"[index / 2] + ".jpg",
                    image.size.toLong(), image.size.toLong(), 0
                )
            }
            assertEquals(3, store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            // Wait until a file is genuinely transferring, then cancel.
            awaitGeneration(store) { it.currentEntryName.isNotBlank() }
            store.cancelGeneration("file-1")
            val cancelled = awaitGeneration(store) {
                it.status == ArchiveThumbJobStatus.CANCELLED
            }
            assertEquals(3, cancelled.total)
            // vc245: cancelled means cancelled — in-flight fetches are
            // cancelled too, count frozen, reopening (AUTO) no restart.
            Thread.sleep(900)
            val after = store.generationProgressByArchive.value["file-1"] ?: cancelled
            assertEquals("count advanced after cancel", cancelled.settled, after.settled)
            assertEquals(0, store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            assertEquals(
                after.total, after.done + after.failed + after.skipped + after.left
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
