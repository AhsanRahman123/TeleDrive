package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc182 item 6: the store's no-read guarantees. A cache hit and an oversize entry
 * must not touch the Telegram byte source at all; an eligible fetch must clean
 * its extraction temp up even when decoding fails (host tests cannot decode —
 * the Android bitmap stubs fail — so a fetch here always ends in Failed, which
 * is exactly the cleanup path being pinned).
 * vc188 (Note 9): the same guarantees for video entries — the size cap, the
 * retriever-supported extension set, the extension-bearing temp name, and the
 * timeout-vs-cancellation distinction.
 * vc189 (Note 19): the cap is 200 MiB uncompressed-only (the compressed half
 * is gone — pinned by its reversal test below), the 30 s deadline covers only
 * the frame grab (a slow extraction must still reach decode — pinned below),
 * and every failure records its reason tag (OVER_CAP / DECODE_NULL / ...).
 * vc189 (Note 33): force-generate fetches every eligible entry without any
 * row composing, retries a process-remembered failure, respects the policy
 * and the disk cache, and its fetches survive a row's scroll-away release.
 */
class ArchiveEntryThumbnailStoreTest {

    private class FakeFilePartDao : FilePartDao {
        override suspend fun partsOf(fileId: String): List<FilePartEntity> = emptyList()
        override suspend fun upsert(part: FilePartEntity) = throw UnsupportedOperationException()
        override suspend fun partsOfAll(fileIds: List<String>): List<FilePartEntity> =
            throw UnsupportedOperationException()
        override suspend fun countOf(fileId: String): Int = 0
        override suspend fun deleteFor(fileIds: List<String>) = throw UnsupportedOperationException()
        override suspend fun byRemoteUniqueId(uniqueId: String): FilePartEntity? =
            throw UnsupportedOperationException()
        override suspend fun byPart(fileId: String, partIndex: Int): FilePartEntity? =
            throw UnsupportedOperationException()
    }

    /** TelegramClient serving one in-memory file as fully downloaded, counting every call. */
    private class CountingTelegram(private val bytes: ByteArray) {
        val totalCalls = AtomicInteger(0)
        val readCalls = AtomicInteger(0)

        val client: TelegramClient = Proxy.newProxyInstance(
            TelegramClient::class.java.classLoader,
            arrayOf(TelegramClient::class.java),
            InvocationHandler { _, method, args ->
                totalCalls.incrementAndGet()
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
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset >= bytes.size) ByteArray(0)
                        else bytes.copyOfRange(
                            offset.toInt(),
                            minOf(offset + count, bytes.size.toLong()).toInt()
                        )
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> flowOf(info)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    /**
     * TelegramClient serving several archives keyed by remote file id (MF-1).
     * The FIRST read of [blockedFileId] parks on [releaseFirstRead] after
     * counting down [enteredFirstRead], so a test can hold one archive's
     * central-directory parse in flight while another archive's session is
     * opened — which closes the first archive's session underneath it. When
     * the parked read is released, the parse finishes from the buffered chunk
     * and the fetch then runs into the closed session at extract time.
     */
    private class BlockingFirstReadTelegram(
        private val bytesByRemoteId: Map<String, ByteArray>,
        private val fileIdByRemoteId: Map<String, Int>,
        private val blockedFileId: Int
    ) {
        val enteredFirstRead = CountDownLatch(1)
        val releaseFirstRead = CountDownLatch(1)
        private val firstReadSeen = AtomicBoolean(false)
        private val readsByFileId = ConcurrentHashMap<Int, AtomicInteger>()

        fun readCalls(fileId: Int): Int = readsByFileId[fileId]?.get() ?: 0

        private fun bytesFor(fileId: Int): ByteArray =
            bytesByRemoteId.entries.first { fileIdByRemoteId[it.key] == fileId }.value

        private fun info(fileId: Int, bytes: ByteArray) = TelegramFileInfo(
            fileId = fileId,
            sizeBytes = bytes.size.toLong(),
            localPath = null,
            isDownloadingCompleted = true,
            isDownloadingActive = false,
            downloadOffset = 0,
            downloadedPrefixSize = bytes.size.toLong()
        )

        val client: TelegramClient = Proxy.newProxyInstance(
            TelegramClient::class.java.classLoader,
            arrayOf(TelegramClient::class.java),
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "resolveFile" -> {
                        val remoteId = args[0] as String
                        info(fileIdByRemoteId.getValue(remoteId), bytesByRemoteId.getValue(remoteId))
                    }
                    "getFileInfo" -> {
                        val fileId = (args[0] as Number).toInt()
                        info(fileId, bytesFor(fileId))
                    }
                    "readFilePart" -> {
                        val fileId = (args[0] as Number).toInt()
                        readsByFileId.computeIfAbsent(fileId) { AtomicInteger(0) }.incrementAndGet()
                        if (fileId == blockedFileId && firstReadSeen.compareAndSet(false, true)) {
                            enteredFirstRead.countDown()
                            // Bounded wait: a broken test must fail, never hang CI.
                            releaseFirstRead.await(15, TimeUnit.SECONDS)
                        }
                        val bytes = bytesFor(fileId)
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset >= bytes.size) ByteArray(0)
                        else bytes.copyOfRange(
                            offset.toInt(),
                            minOf(offset + count, bytes.size.toLong()).toInt()
                        )
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> {
                        val fileId = (args[0] as Number).toInt()
                        flowOf(info(fileId, bytesFor(fileId)))
                    }
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    private fun driveFile(id: String = "file-1", remoteFileId: String = "remote-1") = DriveFile(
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
        remoteFileId = remoteFileId,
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

    private fun awaitState(store: ArchiveEntryThumbnailStore, key: String, timeoutMs: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (store.state(key).value != ArchiveThumbState.Placeholder) return
            Thread.sleep(25)
        }
    }

    /**
     * Waits until the in-flight fetch for [key] has fully settled (MF-1: a
     * superseded fetch ends back on Placeholder, which [awaitState] cannot
     * observe). Reads the store's in-flight map reflectively — the test pins
     * lifecycle behaviour, and completion of the Deferred is the exact signal.
     */
    private fun awaitFetchSettled(store: ArchiveEntryThumbnailStore, key: String, timeoutMs: Long = 10_000) {
        val field = ArchiveEntryThumbnailStore::class.java.getDeclaredField("inFlight")
        field.isAccessible = true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            @Suppress("UNCHECKED_CAST")
            val inFlight = field.get(store) as Map<String, Deferred<Unit>>
            val fetch = inFlight[key]
            if (fetch == null || fetch.isCompleted) return
            Thread.sleep(25)
        }
        throw AssertionError("fetch for $key never settled")
    }

    /**
     * Runs the store's throttled eviction check (MF-2). Eviction only runs on
     * every 8th successful write and host tests cannot produce a successful
     * write (bitmap stubs cannot decode), so the private check is invoked
     * directly until the throttle lets one run.
     */
    private fun runEvictionCheck(store: ArchiveEntryThumbnailStore) {
        val method = ArchiveEntryThumbnailStore::class.java
            .getDeclaredMethod("evictIfNeededThrottled")
        method.isAccessible = true
        repeat(8) { method.invoke(store) }
    }

    @Test
    fun `cache hit performs zero telegram calls`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-hit").toFile()
        try {
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to byteArrayOf(1, 2, 3))))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, 3, 3, 0)
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME).apply { mkdirs() }
            File(thumbsDir, "$key.jpg").writeBytes(byteArrayOf(9, 9, 9))

            store.request(key, driveFile(), entryIndex = 0, entryName = "pic.jpg", sizeBytes = 3, compressedBytes = 3)

            assertTrue(store.state(key).value is ArchiveThumbState.Ready)
            assertEquals("cache hit touched telegram", 0, telegram.totalCalls.get())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `oversize entry performs zero telegram calls and is marked failed`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-big").toFile()
        try {
            val telegram = CountingTelegram(storedZip(listOf("big.jpg" to byteArrayOf(1))))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val oversize = ArchiveEntryThumbnailPolicy.MAX_ENTRY_BYTES + 1
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, oversize, oversize, 0)

            store.request(key, driveFile(), entryIndex = 0, entryName = "big.jpg", sizeBytes = oversize, compressedBytes = oversize)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals("oversize entry touched telegram", 0, telegram.totalCalls.get())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `eligible fetch reads the entry and always deletes its extraction temp`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-fetch").toFile()
        try {
            val content = "fake jpeg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            awaitState(store, key)

            // Host bitmap stubs cannot decode, so the fetch ends in Failed — but it
            // must have read the entry, produced no cache file, and left no temp.
            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue("fetch never read the byte source", telegram.readCalls.get() > 0)
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue("extraction temp left behind: $leftovers", leftovers.none { it.startsWith("extract-") })
            assertTrue("failed fetch wrote a cache file: $leftovers", leftovers.none { it.endsWith(".jpg") })
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `archive switch mid-fetch does not mark the key failed and a later request retries`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-switch").toFile()
        try {
            val contentA = "archive a image bytes".toByteArray()
            val contentB = "archive b image bytes".toByteArray()
            val telegram = BlockingFirstReadTelegram(
                bytesByRemoteId = mapOf(
                    "remote-A" to storedZip(listOf("pic.jpg" to contentA)),
                    "remote-B" to storedZip(listOf("pic.jpg" to contentB))
                ),
                fileIdByRemoteId = mapOf("remote-A" to 71, "remote-B" to 72),
                blockedFileId = 71
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val keyA = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-A", 0, contentA.size.toLong(), contentA.size.toLong(), 0
            )
            val keyB = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-B", 0, contentB.size.toLong(), contentB.size.toLong(), 0
            )

            // Archive A's fetch parks inside its first byte-source read, with
            // the central-directory parse (and the session mutex) in flight.
            store.request(
                keyA, driveFile(id = "file-A", remoteFileId = "remote-A"),
                entryIndex = 0, entryName = "pic.jpg", sizeBytes = contentA.size.toLong(), compressedBytes = contentA.size.toLong()
            )
            assertTrue(
                "archive A fetch never reached its first read",
                telegram.enteredFirstRead.await(10, TimeUnit.SECONDS)
            )

            // Opening archive B closes A's session underneath the parked fetch.
            // B's own fetch runs to completion (Failed on host: no decode), which
            // proves B's sessionFor — and therefore A's close — has happened.
            store.request(
                keyB, driveFile(id = "file-B", remoteFileId = "remote-B"),
                entryIndex = 0, entryName = "pic.jpg", sizeBytes = contentB.size.toLong(), compressedBytes = contentB.size.toLong()
            )
            awaitState(store, keyB)
            assertEquals(ArchiveThumbState.Failed, store.state(keyB).value)

            // Release A's read: the parse completes, then extraction hits the
            // closed session. That failure must stay retryable.
            telegram.releaseFirstRead.countDown()
            awaitFetchSettled(store, keyA)
            assertEquals(
                "superseded fetch was marked Failed",
                ArchiveThumbState.Placeholder, store.state(keyA).value
            )

            // A later request for the same key must retry — read the byte source
            // again — rather than short-circuiting on a remembered failure. (On
            // host the retry itself ends Failed at decode; the pin is that it
            // was attempted at all.)
            val readsBeforeRetry = telegram.readCalls(71)
            store.request(
                keyA, driveFile(id = "file-A", remoteFileId = "remote-A"),
                entryIndex = 0, entryName = "pic.jpg", sizeBytes = contentA.size.toLong(), compressedBytes = contentA.size.toLong()
            )
            awaitState(store, keyA)
            assertEquals(ArchiveThumbState.Failed, store.state(keyA).value)
            assertTrue(
                "retry after archive switch never re-read the byte source",
                telegram.readCalls(71) > readsBeforeRetry
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `ready key whose cache file disappeared refetches on request`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-missing").toFile()
        try {
            val content = "fake jpeg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME).apply { mkdirs() }
            val cached = File(thumbsDir, "$key.jpg")
            cached.writeBytes(byteArrayOf(9, 9, 9))

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            assertTrue(store.state(key).value is ArchiveThumbState.Ready)
            assertEquals("cache hit touched telegram", 0, telegram.totalCalls.get())

            // The file vanishes while the process lives (external cache clear):
            // the stale Ready must not strand the row — the next request falls
            // through to a real fetch (Failed on host at decode, but attempted).
            assertTrue(cached.delete())
            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            // The stale Ready stays visible until the refetch settles, so wait
            // on the fetch itself, not on a state change.
            awaitFetchSettled(store, key)
            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue(
                "ready-with-missing-file never refetched",
                telegram.readCalls.get() > 0
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `eviction of a ready key resets it to placeholder and a later request refetches`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-evict").toFile()
        try {
            val content = "fake jpeg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME).apply { mkdirs() }

            // The victim is Ready and least-recently-modified; a sparse filler
            // pushes the dir just over the 32 MiB cap, so evicting only the
            // victim brings it back under.
            val victim = File(thumbsDir, "$key.jpg")
            victim.writeBytes(byteArrayOf(9, 9, 9))
            victim.setLastModified(1_000_000L)
            val filler = File(thumbsDir, "filler.jpg")
            RandomAccessFile(filler, "rw").use { it.setLength(32L * 1024 * 1024) }
            filler.setLastModified(System.currentTimeMillis())
            assertTrue(store.state(key).value is ArchiveThumbState.Ready)

            runEvictionCheck(store)

            assertFalse("eviction did not delete the victim", victim.exists())
            assertEquals(
                "evicted Ready key kept its stale Ready state",
                ArchiveThumbState.Placeholder, store.state(key).value
            )

            // And the reset is functional: the next request refetches.
            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            awaitFetchSettled(store, key)
            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue(
                "request after eviction never refetched",
                telegram.readCalls.get() > 0
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    // ---- video entries (vc188 Note 9) ----

    @Test
    fun `oversize video performs zero telegram calls and is marked failed`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-bigvideo").toFile()
        try {
            val telegram = CountingTelegram(storedZip(listOf("big.mp4" to byteArrayOf(1))))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val oversize = ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES + 1
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, oversize, oversize, 0)

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "big.mp4",
                sizeBytes = oversize, compressedBytes = oversize
            )

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals("oversize video touched telegram", 0, telegram.totalCalls.get())
            // vc189: the failure carries its reason — the cap drop is named,
            // not silent (the vc188 field failure was undiagnosable).
            assertEquals("OVER_CAP", store.failureReason(key))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `video over the old compressed cap but under the uncompressed cap now fetches`() {
        // vc189 (Note 19) reversal of the vc188 pin: the compressed-size half
        // of the cap is REMOVED, so a video whose compressed size exceeds the
        // cap (even the whole 200 MiB) is fetched like any eligible video —
        // it reads the byte source and ends in Failed only because host
        // bitmap stubs cannot grab a frame (reason DECODE_NULL).
        val cacheDir = Files.createTempDirectory("archive-thumbs-bigcomp").toFile()
        try {
            val content = "fake mp4 bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("clip.mp4" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val overCompressed = ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES + 1
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), overCompressed, 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = content.size.toLong(), compressedBytes = overCompressed
            )
            awaitState(store, key)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue(
                "compressed-over-cap video was never fetched (compressed cap back?)",
                telegram.readCalls.get() > 0
            )
            assertEquals("DECODE_NULL", store.failureReason(key))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    /**
     * TelegramClient like [CountingTelegram] but every part read sleeps
     * [delayMs] first, so a whole-entry extraction takes far longer than a
     * short fetch deadline while each individual read still succeeds.
     */
    private class SlowTelegram(
        private val bytes: ByteArray,
        private val delayMs: Long
    ) {
        val readCalls = AtomicInteger(0)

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
                        Thread.sleep(delayMs)
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset >= bytes.size) ByteArray(0)
                        else bytes.copyOfRange(
                            offset.toInt(),
                            minOf(offset + count, bytes.size.toLong()).toInt()
                        )
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> flowOf(info)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    @Test
    fun `slow video extraction past the deadline still reaches decode`() {
        // vc189 (Note 19) pin for the timeout rescope: every part read sleeps
        // 400 ms and the store's deadline is 100 ms, so extraction alone far
        // exceeds the deadline. Under the vc188 whole-fetch timeout this
        // fetch died as a timeout; now extraction must complete and the
        // fetch must reach the decode step — which fails on host stubs, so
        // the recorded reason is DECODE_NULL, never TIMEOUT.
        val cacheDir = Files.createTempDirectory("archive-thumbs-slowvideo").toFile()
        try {
            val content = "fake mp4 bytes".toByteArray()
            val telegram = SlowTelegram(
                storedZip(listOf("clip.mp4" to content)), delayMs = 400
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(
                cacheDir, service(telegram.client), videoFetchTimeoutMs = 100
            )
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            awaitState(store, key)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue(
                "extraction never read past the listing",
                telegram.readCalls.get() >= 2
            )
            assertEquals(
                "slow extraction was killed by the decode deadline",
                "DECODE_NULL", store.failureReason(key)
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `image entry of a remote 7z fetches through the 7z session backend`() {
        // vc189 (Note 2): the store needs no 7z-specific wiring — the session
        // carries the backend. The fixture is a REAL 7z (102 bytes, COPY
        // method, one "pic.jpg" entry holding "fake jpg bytes"), embedded as
        // Base64 because this module's test classpath has no 7z writer. The
        // fetch must read the byte source through the 7z reader and reach
        // image decode (which fails on host stubs -> DECODE_NULL), leaving
        // no extraction temp behind.
        val cacheDir = Files.createTempDirectory("archive-thumbs-sevenz").toFile()
        try {
            val sevenZBytes = java.util.Base64.getDecoder().decode(
                "N3q8ryccAAJlZdJvDgAAAAAAAAA4AAAAAAAAAFx2arJmYWtlIGpwZyBieXRlcwEEBgABCQ4KAQsWxBoABwsBAAEBAAwOCgELFsQaAAgAAAUBEREAcABpAGMALgBqAHAAZwAAAAAA"
            )
            val telegram = CountingTelegram(sevenZBytes)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val content = "fake jpg bytes".toByteArray()
            // A 7z listing records compressedBytes = 0 (unknown) — the row's
            // own values, exactly as the UI would pass them.
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), 0, 0
            )
            val archive7z = driveFile().copy(
                name = "bundle.7z",
                mimeType = "application/x-7z-compressed"
            )

            store.request(
                key, archive7z, entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = 0
            )
            awaitState(store, key)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue("7z fetch never read the byte source", telegram.readCalls.get() > 0)
            assertEquals("DECODE_NULL", store.failureReason(key))
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue("extraction temp left behind: $leftovers", leftovers.none { it.startsWith("extract-") })
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `out-of-set video performs zero telegram calls and is marked failed`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-rmvb").toFile()
        try {
            val telegram = CountingTelegram(storedZip(listOf("clip.rmvb" to byteArrayOf(1))))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, 1_000, 900, 0)

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "clip.rmvb",
                sizeBytes = 1_000, compressedBytes = 900
            )

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals("out-of-set video touched telegram", 0, telegram.totalCalls.get())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `eligible video fetch reads the entry and always deletes its extraction temp`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-videofetch").toFile()
        try {
            val content = "fake mp4 bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("clip.mp4" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            awaitState(store, key)

            // Host bitmap/retriever stubs cannot grab a frame, so the fetch ends
            // in Failed — but it must have read the entry, produced no cache
            // file, and left no temp (the temp now carries the entry's
            // extension: extract-<key>-thumb.mp4).
            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertTrue("video fetch never read the byte source", telegram.readCalls.get() > 0)
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue("extraction temp left behind: $leftovers", leftovers.none { it.startsWith("extract-") })
            assertTrue("failed video fetch wrote a cache file: $leftovers", leftovers.none { it.endsWith(".jpg") })
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `archive switch mid-video-fetch does not mark the key failed and a later request retries`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-videoswitch").toFile()
        try {
            val contentA = "archive a video bytes".toByteArray()
            val contentB = "archive b video bytes".toByteArray()
            val telegram = BlockingFirstReadTelegram(
                bytesByRemoteId = mapOf(
                    "remote-A" to storedZip(listOf("clip.mp4" to contentA)),
                    "remote-B" to storedZip(listOf("clip.mp4" to contentB))
                ),
                fileIdByRemoteId = mapOf("remote-A" to 71, "remote-B" to 72),
                blockedFileId = 71
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val keyA = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-A", 0, contentA.size.toLong(), contentA.size.toLong(), 0
            )
            val keyB = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-B", 0, contentB.size.toLong(), contentB.size.toLong(), 0
            )

            // Mirror of the MF-1 image test on the video path: A's fetch parks
            // in its first read; opening B closes A's session underneath it.
            store.request(
                keyA, driveFile(id = "file-A", remoteFileId = "remote-A"),
                entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = contentA.size.toLong(), compressedBytes = contentA.size.toLong()
            )
            assertTrue(
                "archive A video fetch never reached its first read",
                telegram.enteredFirstRead.await(10, TimeUnit.SECONDS)
            )
            store.request(
                keyB, driveFile(id = "file-B", remoteFileId = "remote-B"),
                entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = contentB.size.toLong(), compressedBytes = contentB.size.toLong()
            )
            awaitState(store, keyB)
            assertEquals(ArchiveThumbState.Failed, store.state(keyB).value)

            telegram.releaseFirstRead.countDown()
            awaitFetchSettled(store, keyA)
            assertEquals(
                "superseded video fetch was marked Failed",
                ArchiveThumbState.Placeholder, store.state(keyA).value
            )

            val readsBeforeRetry = telegram.readCalls(71)
            store.request(
                keyA, driveFile(id = "file-A", remoteFileId = "remote-A"),
                entryIndex = 0, entryName = "clip.mp4",
                sizeBytes = contentA.size.toLong(), compressedBytes = contentA.size.toLong()
            )
            awaitState(store, keyA)
            assertEquals(ArchiveThumbState.Failed, store.state(keyA).value)
            assertTrue(
                "retry after archive switch never re-read the byte source",
                telegram.readCalls(71) > readsBeforeRetry
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    // ---- force-generate (vc189 Note 33) ----

    private fun awaitGenerationDone(
        store: ArchiveEntryThumbnailStore,
        timeoutMs: Long = 15_000
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (store.generationProgress.value == null) return
            Thread.sleep(25)
        }
        throw AssertionError("force-generate run never settled")
    }

    @Test
    fun `force-generate fetches every eligible entry and retries a remembered failure`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-forcegen").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val video = "fake mp4 bytes".toByteArray()
            val telegram = CountingTelegram(
                storedZip(listOf("pic.jpg" to image, "clip.mp4" to video))
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val imageKey = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, image.size.toLong(), image.size.toLong(), 0
            )
            val videoKey = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 1, video.size.toLong(), video.size.toLong(), 0
            )

            // The lazy path tries the image once and fails (host decode) —
            // the failure is remembered for the process, the sometimes-never
            // state from the field.
            store.request(
                imageKey, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = image.size.toLong(), compressedBytes = image.size.toLong()
            )
            awaitState(store, imageKey)
            assertEquals(ArchiveThumbState.Failed, store.state(imageKey).value)
            assertEquals("DECODE_NULL", store.failureReason(imageKey))
            val readsAfterLazyFailure = telegram.readCalls.get()

            // Force-generate: BOTH entries are targets (the failed image is
            // retried, the never-composed video is fetched too) — no row
            // needs to be on screen for either.
            val queued = store.generateAll(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0),
                    ArchiveThumbnailEntryRef(1, "clip.mp4", video.size.toLong(), video.size.toLong(), 0)
                )
            )
            assertEquals(2, queued)
            awaitGenerationDone(store)

            assertTrue(
                "force-generate never re-read the byte source",
                telegram.readCalls.get() > readsAfterLazyFailure
            )
            // Host decode still fails both — but both were genuinely retried.
            assertEquals(ArchiveThumbState.Failed, store.state(imageKey).value)
            assertEquals(ArchiveThumbState.Failed, store.state(videoKey).value)
            assertEquals("DECODE_NULL", store.failureReason(videoKey))
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `force-generate respects the policy and skips already-cached entries`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-forcegen-skip").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to image)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))

            // Nothing eligible: a text entry and an over-cap video are never targets.
            assertEquals(
                0,
                store.generateAll(
                    driveFile(),
                    listOf(
                        ArchiveThumbnailEntryRef(0, "notes.txt", 100, 90, 0),
                        ArchiveThumbnailEntryRef(
                            1, "huge.mp4",
                            ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES + 1,
                            ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES + 1, 0
                        )
                    )
                )
            )
            assertEquals("ineligible force-generate touched telegram", 0, telegram.totalCalls.get())

            // Already cached: the key's JPEG exists, so the entry is not a target.
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, image.size.toLong(), image.size.toLong(), 0
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            thumbsDir.mkdirs()
            File(thumbsDir, "$key.jpg").writeBytes(byteArrayOf(1, 2, 3))
            assertEquals(
                0,
                store.generateAll(
                    driveFile(),
                    listOf(
                        ArchiveThumbnailEntryRef(
                            0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0
                        )
                    )
                )
            )
            assertEquals("cached force-generate touched telegram", 0, telegram.totalCalls.get())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `force-generate pinned fetch survives the row scroll-away release`() {
        // The lazy path's sometimes-never mechanism: a row disposing mid-fetch
        // cancels it and the work is discarded. Once force-generate has joined
        // the fetch, the same release must NOT cancel it — the fetch settles
        // (Failed here only because host stubs cannot decode).
        val cacheDir = Files.createTempDirectory("archive-thumbs-forcegen-pin").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val telegram = SlowTelegram(storedZip(listOf("pic.jpg" to image)), delayMs = 400)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, image.size.toLong(), image.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = image.size.toLong(), compressedBytes = image.size.toLong()
            )
            Thread.sleep(150) // the slow fetch is in flight
            val queued = store.generateAll(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(
                        0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0
                    )
                )
            )
            assertEquals(1, queued)
            // The row scrolls away while the pinned fetch is still running.
            store.release(key)

            awaitGenerationDone(store)
            assertEquals(
                "pinned fetch was cancelled by the scroll-away release",
                ArchiveThumbState.Failed, store.state(key).value
            )
            assertTrue(telegram.readCalls.get() >= 2)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `video fetch timeout converts to failure while external cancellation propagates`() = runBlocking {
        // A block that finishes inside the deadline returns its value.
        assertEquals(42, runWithVideoFetchTimeout(5_000) { 42 })
        // A block that outlives the deadline comes back null — the signal the
        // store's video branch treats as a (remembered) failure, NOT as a
        // scroll-away cancellation.
        assertNull(runWithVideoFetchTimeout(100) { delay(30_000); 42 })
        // A genuine external cancellation propagates as CancellationException
        // and is never converted to the failure signal, so a scrolled-away
        // row stays retryable.
        val deferred = async { runWithVideoFetchTimeout(60_000) { delay(60_000); 42 } }
        deferred.cancel()
        var propagated = false
        try {
            deferred.await()
        } catch (cancelled: CancellationException) {
            propagated = true
        }
        assertTrue("external cancellation was swallowed by the timeout conversion", propagated)
    }
}
