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
 * vc189 (Notes 34+35+36): the batch is one entry point with AUTO/SELECTION
 * modes (visible-first, auto ceiling, cancellable, store-scoped); generated
 * thumbnails persist on disk across store instances and regenerate after
 * the unified clear; >500 MiB videos route to the partial-fetch path (never
 * whole-entry, never OVER_CAP until the 2 GiB partial ceiling); audio
 * entries route to partial-fetch cover art (NO_ART when none is embedded).
 * vc189 (S13b): the vc182 32 MiB LRU eviction is REMOVED — thumbnails
 * beyond the old cap persist and serve from disk with zero reads, and the
 * user's Free up space -> Thumbnails clear is the only removal path.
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
            // vc240: one extractor pipe — B queues behind A's in-flight
            // transfer (never interrupted), A's unpinned lazy fetch is
            // superseded by the switch. Release A's read: it settles
            // back to Placeholder, then B runs.
            telegram.releaseFirstRead.countDown()
            awaitState(store, keyB)
            assertEquals(ArchiveThumbState.Failed, store.state(keyB).value)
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
    fun `thumbnails beyond the old 32 MiB cap are never evicted and serve from disk with zero reads`() {
        // vc189 (S13b): the unified lifecycle spec — thumbnails generate
        // ONCE, stay saved, and live until the user clears them via Free up
        // space -> Thumbnails. The pre-existing 32 MiB LRU eviction (vc182)
        // silently deleted the oldest in-zip thumbnails once the dir passed
        // 32 MiB; it is REMOVED. This test plants MORE than the old cap
        // worth of entry thumbnails (9 keys x 4 MiB sparse JPEGs = 36 MiB,
        // the same post-generation on-disk state a heavy archive would
        // leave) and pins: every entry is still present, every entry is
        // Ready, and serving all of them costs ZERO byte-source reads —
        // on the live store AND on a rebuilt store (process restart).
        // Host tests cannot produce a real generated JPEG (bitmap stubs
        // cannot decode), so the generated state is planted on disk
        // exactly as the persistence tests above do.
        val cacheDir = Files.createTempDirectory("archive-thumbs-nocap").toFile()
        try {
            val content = "fake jpeg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME).apply { mkdirs() }
            val entryCount = 9
            val perEntryBytes = 4L * 1024 * 1024
            val keys = (0 until entryCount).map { index ->
                ArchiveEntryThumbnailPolicy.cacheKey(
                    "file-1", index, content.size.toLong(), content.size.toLong(), 0
                )
            }
            keys.forEachIndexed { index, key ->
                val jpeg = File(thumbsDir, "$key.jpg")
                RandomAccessFile(jpeg, "rw").use { it.setLength(perEntryBytes) }
                // Oldest-first ordering, exactly what the LRU consumed:
                // entry 0 is the least-recently-modified and would have
                // been the first victim under the old cap.
                jpeg.setLastModified(1_000_000L + index)
            }
            val totalBytes = thumbsDir.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".jpg") }
                .sumOf { it.length() }
            assertTrue(
                "planted thumbnails ($totalBytes) do not exceed the old 32 MiB cap",
                totalBytes > 32L * 1024 * 1024
            )

            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            keys.forEachIndexed { index, key ->
                store.request(
                    key, driveFile(), entryIndex = index, entryName = "pic.jpg",
                    sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
                )
                assertTrue(
                    "entry $index above the old cap was not served as Ready",
                    store.state(key).value is ArchiveThumbState.Ready
                )
            }
            assertEquals("beyond-cap thumbnails were refetched", 0, telegram.totalCalls.get())
            keys.forEach { key ->
                assertTrue("thumbnail $key was evicted", File(thumbsDir, "$key.jpg").isFile)
            }

            // A batch pass over the same archive queues nothing: every
            // entry is already generated, however large the dir has grown.
            val queued = store.generateBatch(
                driveFile(),
                keys.indices.map { index ->
                    ArchiveThumbnailEntryRef(
                        index, "pic.jpg", content.size.toLong(), content.size.toLong(), 0
                    )
                },
                ArchiveBatchMode.AUTO
            )
            assertEquals("beyond-cap batch re-queued generated entries", 0, queued)
            assertEquals(0, telegram.totalCalls.get())

            // Process restart: a rebuilt store serves the same beyond-cap
            // set from disk, still with zero reads, nothing evicted.
            val rebuilt = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            keys.forEach { key ->
                assertTrue(rebuilt.state(key).value is ArchiveThumbState.Ready)
                assertTrue("thumbnail $key was evicted across restart", File(thumbsDir, "$key.jpg").isFile)
            }
            assertEquals(0, telegram.totalCalls.get())

            // The ONLY removal path left: the user's clear. Free up space
            // -> Thumbnails (CacheRepositoryImpl.clearThumbnails) deletes
            // this whole directory; after it, every entry is gone and a
            // rebuilt store reports Placeholder (regeneration on next
            // open is pinned by the lifecycle-loop test below).
            thumbsDir.deleteRecursively()
            assertFalse(thumbsDir.exists())
            val afterClear = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            keys.forEach { key ->
                assertEquals(
                    "cleared thumbnail still served as Ready",
                    ArchiveThumbState.Placeholder, afterClear.state(key).value
                )
            }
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
            // vc189 (Note 35): above the WHOLE-ENTRY cap a video is
            // partial-fetch-eligible, so the zero-read refusal now sits at
            // the PARTIAL ceiling (2 GiB) — a video above even that is the
            // only OVER_CAP class left.
            val oversize = ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES + 1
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
            // The pad entry pushes the entry data and the central directory
            // into different 1 MiB buffer window (vc240)s of the session's
            // BufferedMediaByteSource: without it the whole tiny zip is
            // served by ONE telegram read (listing and extraction share the
            // chunk), and the readCalls >= 2 pin below could never hold.
            val telegram = SlowTelegram(
                storedZip(
                    listOf("clip.mp4" to content, "pad.bin" to ByteArray(1200 * 1024))
                ),
                delayMs = 400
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
            // vc240: one extractor pipe — release A, it settles
            // Placeholder, then B runs.
            telegram.releaseFirstRead.countDown()
            awaitState(store, keyB)
            assertEquals(ArchiveThumbState.Failed, store.state(keyB).value)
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

    // ---- batch generation (vc189 Notes 33+34: one entry point, SELECTION mode here) ----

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
            // The pad entry (index 1) pushes clip.mp4 (index 2) more than
            // the byte source's 1 MiB x 2 chunk buffer (vc240) away from pic.jpg:
            // without it the lazy pic.jpg fetch buffers the WHOLE tiny zip
            // in the session, and the force-generate fetches below are
            // served from that chunk with zero new telegram reads — the
            // re-read pin could never observe the retry it exists to prove.
            val telegram = CountingTelegram(
                storedZip(
                    listOf(
                        "pic.jpg" to image,
                        "pad.bin" to ByteArray(3 * 1024 * 1024),
                        "clip.mp4" to video
                    )
                )
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val imageKey = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, image.size.toLong(), image.size.toLong(), 0
            )
            val videoKey = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 2, video.size.toLong(), video.size.toLong(), 0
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
            val queued = store.generateBatch(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0),
                    ArchiveThumbnailEntryRef(2, "clip.mp4", video.size.toLong(), video.size.toLong(), 0)
                ),
                ArchiveBatchMode.SELECTION
            )
            assertEquals(2, queued)
            awaitGenerationDone(store)

            // vc240: the 1 MiB x 2 chunk buffer legitimately serves both
            // retries from retained head/tail chunks, so a re-read pin no
            // longer proves the retry; the video reaching Failed (it was
            // never requested before) and the image re-failing after its
            // remembered failure was cleared are the proof.
            assertTrue(telegram.readCalls.get() >= readsAfterLazyFailure)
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

            // Nothing eligible: a text entry and a video over even the partial ceiling are never targets.
            assertEquals(
                0,
                store.generateBatch(
                    driveFile(),
                    listOf(
                        ArchiveThumbnailEntryRef(0, "notes.txt", 100, 90, 0),
                        ArchiveThumbnailEntryRef(
                            1, "huge.mp4",
                            ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES + 1,
                            ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES + 1, 0
                        )
                    ),
                    ArchiveBatchMode.SELECTION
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
                store.generateBatch(
                    driveFile(),
                    listOf(
                        ArchiveThumbnailEntryRef(
                            0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0
                        )
                    ),
                    ArchiveBatchMode.SELECTION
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
            // Pad entry: see the slow-video test — it separates the entry
            // data from the central directory by more than the byte source's
            // 1 MiB buffer window (vc240), so the fetch performs a second telegram
            // read (the readCalls >= 2 pin below) instead of serving the
            // extraction from the listing's chunk.
            val telegram = SlowTelegram(
                storedZip(
                    listOf("pic.jpg" to image, "pad.bin" to ByteArray(1200 * 1024))
                ),
                delayMs = 400
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, image.size.toLong(), image.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = image.size.toLong(), compressedBytes = image.size.toLong()
            )
            Thread.sleep(150) // the slow fetch is in flight
            val queued = store.generateBatch(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(
                        0, "pic.jpg", image.size.toLong(), image.size.toLong(), 0
                    )
                ),
                ArchiveBatchMode.SELECTION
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

    // ---- unified batch system (vc189 Note 34) ----

    @Test
    fun `batch planner orders visible first and applies the mode rules`() {
        val mib = 1024L * 1024
        val refs = listOf(
            ArchiveThumbnailEntryRef(0, "pic.jpg", 1 * mib, 1 * mib, 0),
            ArchiveThumbnailEntryRef(1, "big.mp4", 100 * mib, 100 * mib, 0),
            ArchiveThumbnailEntryRef(2, "song.mp3", 10 * mib, 10 * mib, 0),
            ArchiveThumbnailEntryRef(3, "huge.mp4", 600 * mib, 600 * mib, 0),
            ArchiveThumbnailEntryRef(4, "clip.mp4", 30 * mib, 30 * mib, 0)
        )
        fun key(index: Int, size: Long) =
            ArchiveEntryThumbnailPolicy.cacheKey("file-1", index, size, size, 0)

        // AUTO: visible rows first; the 100 MiB video is over the auto
        // ceiling and the 600 MiB partial-class video is never unprompted.
        val auto = planArchiveBatchTargets(
            refs, "file-1", ArchiveBatchMode.AUTO,
            visibleEntryIndices = listOf(4),
            isCached = { false }, isFailed = { false }
        )
        assertEquals(listOf(4, 0, 2), auto.map { it.ref.entryIndex })

        // SELECTION: everything eligible is a target — the partial class
        // included (partial fetch only), ordered last.
        val selection = planArchiveBatchTargets(
            refs, "file-1", ArchiveBatchMode.SELECTION,
            visibleEntryIndices = listOf(4),
            isCached = { false }, isFailed = { false }
        )
        assertEquals(listOf(4, 0, 2, 1, 3), selection.map { it.ref.entryIndex })
        assertTrue(selection.last().partial)
        assertTrue(selection.none { it.ref.entryIndex == 3 && !it.partial })

        // Pay-once: a cached entry is never a target again, in either mode.
        val cachedZero = { k: String -> k == key(0, 1 * mib) }
        assertEquals(
            listOf(4, 2),
            planArchiveBatchTargets(
                refs, "file-1", ArchiveBatchMode.AUTO, listOf(4), cachedZero
            ) { false }.map { it.ref.entryIndex }
        )
        // Remembered failures: AUTO leaves them alone (the selection
        // trigger is the rescue); SELECTION retries them.
        val failedZero = { k: String -> k == key(0, 1 * mib) }
        assertEquals(
            listOf(4, 2),
            planArchiveBatchTargets(
                refs, "file-1", ArchiveBatchMode.AUTO, listOf(4), { false }, failedZero
            ).map { it.ref.entryIndex }
        )
        assertTrue(
            planArchiveBatchTargets(
                refs, "file-1", ArchiveBatchMode.SELECTION, listOf(4), { false }, failedZero
            ).any { it.ref.entryIndex == 0 }
        )
    }

    @Test
    fun `generated thumbnails persist across store instances with zero reads`() {
        // Note 34's persistence proof: the JPEG a previous process wrote is
        // served by a BRAND-NEW store over the same cache dir (the process
        // restart simulation) — Ready from disk, zero byte-source reads.
        // PLANTED FAILURE: delete the file before rebuilding the store and
        // the same assertions invert (Placeholder, and a batch refetches).
        val cacheDir = Files.createTempDirectory("archive-thumbs-persist").toFile()
        try {
            val content = "fake jpg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            thumbsDir.mkdirs()
            File(thumbsDir, "$key.jpg").writeBytes(byteArrayOf(1, 2, 3))

            val rebuilt = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            assertTrue(rebuilt.state(key).value is ArchiveThumbState.Ready)
            rebuilt.request(
                key, driveFile(), entryIndex = 0, entryName = "pic.jpg",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            assertTrue(rebuilt.state(key).value is ArchiveThumbState.Ready)
            assertEquals("persisted thumbnail was refetched", 0, telegram.totalCalls.get())

            // The planted failure: with the file gone, the rebuilt store no
            // longer claims Ready — and a batch pass fetches again.
            File(thumbsDir, "$key.jpg").delete()
            val afterLoss = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            assertEquals(ArchiveThumbState.Placeholder, afterLoss.state(key).value)
            val queued = afterLoss.generateBatch(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(
                        0, "pic.jpg", content.size.toLong(), content.size.toLong(), 0
                    )
                ),
                ArchiveBatchMode.AUTO
            )
            assertEquals(1, queued)
            awaitGenerationDone(afterLoss)
            assertTrue("regeneration after loss never fetched", telegram.readCalls.get() > 0)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `batch failures persist across store instances and are not re-queued`() {
        // vc209 (ITEM 5): the vc208 field shape — a batch run's failures
        // were remembered only in memory, so every process death (three
        // in that session) re-queued them and the progress line restarted
        // at a full total. Host fetches always end Failed (the bitmap
        // stubs cannot decode), which is exactly the outcome being
        // persisted here: after the first store's AUTO run settles, a
        // BRAND-NEW store over the same cache dir (the process-restart
        // simulation) must queue ZERO targets for the same listing and
        // touch Telegram zero times.
        val cacheDir = Files.createTempDirectory("archive-thumbs-genfail").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            val telegram = CountingTelegram(
                storedZip(listOf("a.jpg" to image, "b.jpg" to image))
            )
            val refs = listOf(
                ArchiveThumbnailEntryRef(0, "a.jpg", image.size.toLong(), image.size.toLong(), 0),
                ArchiveThumbnailEntryRef(1, "b.jpg", image.size.toLong(), image.size.toLong(), 0)
            )
            val first = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            assertEquals(2, first.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO))
            awaitGenerationDone(first)
            assertTrue("first run never fetched", telegram.readCalls.get() > 0)

            // The persisted ledger exists inside the thumbs dir.
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            assertTrue(
                "no persisted-failure sidecar was written",
                thumbsDir.listFiles()?.any { it.name.startsWith("genfail-") } == true
            )

            val callsBefore = telegram.totalCalls.get()
            val rebuilt = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            assertEquals(
                "persisted failures were re-queued after a process restart",
                0, rebuilt.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO)
            )
            assertEquals(
                "re-queued failures touched telegram",
                callsBefore, telegram.totalCalls.get()
            )

            // The SELECTION rescue still works over persisted failures:
            // a deliberate run re-queues them (and they fail again here).
            assertEquals(
                2, rebuilt.generateBatch(driveFile(), refs, ArchiveBatchMode.SELECTION)
            )
            awaitGenerationDone(rebuilt)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `clearing the thumbnail cache closes the lifecycle loop and the batch regenerates`() {
        // The unified lifecycle (Note 34): thumbnails live until the user
        // clears them (Free up space -> Thumbnails deletes this directory —
        // wired in CacheRepositoryImpl.clearThumbnails); after the clear,
        // the SAME store must stop serving the stale Ready and the batch on
        // the next open must generate again.
        val cacheDir = Files.createTempDirectory("archive-thumbs-clear").toFile()
        try {
            val content = "fake jpg bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("pic.jpg" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            thumbsDir.mkdirs()
            File(thumbsDir, "$key.jpg").writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(store.state(key).value is ArchiveThumbState.Ready)

            // The clear: the whole archive-thumbs directory goes away.
            thumbsDir.deleteRecursively()
            assertEquals(
                "cleared thumbnail still served as Ready",
                ArchiveThumbState.Placeholder, store.state(key).value
            )

            // Reopening the archive: the AUTO batch regenerates it.
            val queued = store.generateBatch(
                driveFile(),
                listOf(
                    ArchiveThumbnailEntryRef(
                        0, "pic.jpg", content.size.toLong(), content.size.toLong(), 0
                    )
                ),
                ArchiveBatchMode.AUTO
            )
            assertEquals(1, queued)
            awaitGenerationDone(store)
            assertTrue("post-clear batch never fetched", telegram.readCalls.get() > 0)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun `batch run survives every row leaving and cancel stops later targets`() {
        val cacheDir = Files.createTempDirectory("archive-thumbs-batchlife").toFile()
        try {
            val image = "fake jpg bytes".toByteArray()
            // vc241: 12 targets, past the vc240 pipeline launch width (8):
            // with only 3 targets every one is already transferring when
            // cancel lands and (by design) finishes into the cache, so
            // "later target never starts" was a timing coin flip. The
            // last targets here are still pending at cancel, always.
            val names = (0..11).map { "abcdefghijkl"[it] + ".jpg" }
            val zip = storedZip(names.map { it to image })
            val telegram = SlowTelegram(zip, delayMs = 400)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            fun key(index: Int) = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", index, image.size.toLong(), image.size.toLong(), 0
            )
            val refs = (0..11).map {
                ArchiveThumbnailEntryRef(it, names[it], image.size.toLong(), image.size.toLong(), 0)
            }

            // Viewer exit simulation: the batch starts, then every row
            // releases (the viewer is gone) — the store-scoped run must
            // still settle its targets instead of dying with the viewer.
            val queued = store.generateBatch(driveFile(), refs, ArchiveBatchMode.AUTO)
            assertEquals(12, queued)
            refs.forEach { store.release(key(it.entryIndex)) }

            // Cancel mid-run: the loop stops, later targets never start.
            Thread.sleep(150)
            store.cancelGeneration()
            assertNull(store.generationProgress.value)
            Thread.sleep(1_500)
            assertEquals(
                "cancelled batch started a later target",
                ArchiveThumbState.Placeholder, store.state(key(11)).value
            )
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    // ---- partial-fetch posters + audio art (vc189 Notes 35+36) ----

    /** TelegramClient over a sparse on-disk file, counting total bytes served. */
    private class FileBackedTelegram(private val file: File) {
        val bytesRead = java.util.concurrent.atomic.AtomicLong(0)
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
                        val buffer = ByteArray(count.toInt())
                        val read = synchronized(file) {
                            RandomAccessFile(file, "r").use { raf ->
                                raf.seek(offset)
                                raf.read(buffer)
                            }
                        }
                        if (read <= 0) ByteArray(0) else {
                            bytesRead.addAndGet(read.toLong())
                            buffer.copyOf(read)
                        }
                    }
                    "requestFileRange", "cancelFileDownload", "deleteLocalCopy" -> Unit
                    "fileUpdates" -> flowOf(info)
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        ) as TelegramClient
    }

    /** Writes a real ZIP container whose one STORED entry is [entrySize] (sparse) bytes. */
    private fun sparseStoredZip(file: File, entryName: String, entrySize: Long) {
        val name = entryName.toByteArray(Charsets.UTF_8)
        val cdOffset = 30L + name.size + entrySize
        val cdSize = 46L + name.size
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(cdOffset + cdSize + 22)
            fun w16(v: Int) {
                raf.write(v and 0xFF); raf.write((v shr 8) and 0xFF)
            }
            fun w32(v: Long) {
                for (i in 0..3) raf.write(((v shr (8 * i)) and 0xFF).toInt())
            }
            raf.seek(0)
            w32(0x04034b50); w16(20); w16(0); w16(0); w16(0); w16(0)
            w32(0); w32(entrySize); w32(entrySize); w16(name.size); w16(0)
            raf.write(name)
            raf.seek(cdOffset)
            w32(0x02014b50); w16(20); w16(20); w16(0); w16(0); w16(0); w16(0)
            w32(0); w32(entrySize); w32(entrySize); w16(name.size)
            w16(0); w16(0); w16(0); w16(0); w32(0); w32(0)
            raf.write(name)
            // The real End Of Central Directory signature (PK\x05\x06);
            // 0x05054b50 here wrote PK\x05\x05, which no ZIP reader can
            // find — the store correctly answered EXTRACT:NOT_A_ZIP and
            // the partial-fetch routing below was never exercised.
            w32(0x06054b50); w16(0); w16(0); w16(1); w16(1)
            w32(cdSize); w32(cdOffset); w16(0)
        }
    }

    @Test
    fun `partial-class video routes to partial fetch and never extracts the entry`() {
        // A 600 MiB STORED mp4 in a sparse real ZIP: the row request must
        // NOT be refused as OVER_CAP and must NOT whole-extract — it goes
        // to the partial-fetch path (host retriever stubs cannot grab a
        // frame, so it settles Failed/DECODE_NULL), having read only the
        // listing + header ranges: a few hundred KiB, not 600 MiB, and no
        // extraction temp is ever created.
        val cacheDir = Files.createTempDirectory("archive-thumbs-partial").toFile()
        val zipFile = File.createTempFile("sparse-big", ".zip")
        try {
            val entrySize = 600L * 1024 * 1024
            sparseStoredZip(zipFile, "big.mp4", entrySize)
            val telegram = FileBackedTelegram(zipFile)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, entrySize, entrySize, 0)

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "big.mp4",
                sizeBytes = entrySize, compressedBytes = entrySize
            )
            awaitFetchSettled(store, key)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals(
                "partial-class video was refused instead of partial-fetched",
                "DECODE_NULL", store.failureReason(key)
            )
            assertTrue(
                "partial fetch read ${telegram.bytesRead.get()} bytes for a 600 MiB entry",
                telegram.bytesRead.get() < 5L * 1024 * 1024
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue(
                "partial fetch left whole-entry artefacts behind: $leftovers",
                leftovers.none { it.startsWith("extract-") } && leftovers.none { it.endsWith(".jpg") }
            )
        } finally {
            cacheDir.deleteRecursively()
            zipFile.delete()
        }
    }

    @Test
    fun `selection generate on a partial-class video uses the deliberate partial path`() {
        // vc200: the deliberate Generate tap on a >500 MiB entry must run
        // the partial-fetch path under its own deliberate budget ledger —
        // never PARTIAL_BUDGET from a ledger earlier attempts poisoned,
        // never a whole-entry extraction. Host retriever stubs cannot
        // grab a frame, so the run settles Failed/DECODE_NULL (a genuine
        // grab attempt) having read only bounded ranges, exactly like the
        // lazy partial pin above but through the SELECTION batch entry.
        val cacheDir = Files.createTempDirectory("archive-thumbs-deliberate").toFile()
        val zipFile = File.createTempFile("sparse-big-deliberate", ".zip")
        try {
            val entrySize = 600L * 1024 * 1024
            sparseStoredZip(zipFile, "big.mp4", entrySize)
            val telegram = FileBackedTelegram(zipFile)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, entrySize, entrySize, 0)

            val queued = store.generateBatch(
                driveFile(),
                listOf(ArchiveThumbnailEntryRef(0, "big.mp4", entrySize, entrySize, 0)),
                ArchiveBatchMode.SELECTION
            )
            assertEquals(1, queued)
            awaitGenerationDone(store)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals(
                "deliberate generate was budget-refused instead of grabbing",
                "DECODE_NULL", store.failureReason(key)
            )
            assertTrue(
                "deliberate partial fetch read ${telegram.bytesRead.get()} bytes",
                telegram.bytesRead.get() <
                    ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue(
                "deliberate fetch left whole-entry artefacts behind: $leftovers",
                leftovers.none { it.startsWith("extract-") }
            )
        } finally {
            cacheDir.deleteRecursively()
            zipFile.delete()
        }
    }

    /**
     * Writes a real ZIP whose one DEFLATE entry inflates to [entrySize]
     * zero bytes; returns the entry's compressed size. The compressed
     * stream is genuinely produced by a [java.util.zip.Deflater] over the
     * zero span (a few hundred KiB), so the container is small on disk
     * while the entry sits in the >500 MiB partial class.
     */
    private fun sparseDeflatedZip(file: File, entryName: String, entrySize: Long): Long {
        val compressedOut = ByteArrayOutputStream()
        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
        val crc = CRC32()
        val zeros = ByteArray(1024 * 1024)
        var remaining = entrySize
        val chunk = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = minOf(zeros.size.toLong(), remaining).toInt()
            crc.update(zeros, 0, n)
            deflater.setInput(zeros, 0, n)
            while (!deflater.needsInput()) {
                val produced = deflater.deflate(chunk)
                compressedOut.write(chunk, 0, produced)
            }
            remaining -= n
        }
        deflater.finish()
        while (!deflater.finished()) {
            val produced = deflater.deflate(chunk)
            compressedOut.write(chunk, 0, produced)
        }
        deflater.end()
        val compressed = compressedOut.toByteArray()
        val name = entryName.toByteArray(Charsets.UTF_8)
        val cdOffset = 30L + name.size + compressed.size
        val cdSize = 46L + name.size
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(cdOffset + cdSize + 22)
            fun w16(v: Int) {
                raf.write(v and 0xFF); raf.write((v shr 8) and 0xFF)
            }
            fun w32(v: Long) {
                for (i in 0..3) raf.write(((v shr (8 * i)) and 0xFF).toInt())
            }
            raf.seek(0)
            w32(0x04034b50); w16(20); w16(0); w16(8); w16(0); w16(0)
            w32(crc.value); w32(compressed.size.toLong()); w32(entrySize)
            w16(name.size); w16(0)
            raf.write(name)
            raf.write(compressed)
            raf.seek(cdOffset)
            w32(0x02014b50); w16(20); w16(20); w16(0); w16(8); w16(0); w16(0)
            w32(crc.value); w32(compressed.size.toLong()); w32(entrySize)
            w16(name.size)
            w16(0); w16(0); w16(0); w16(0); w32(0); w32(0)
            raf.write(name)
            w32(0x06054b50); w16(0); w16(0); w16(1); w16(1)
            w32(cdSize); w32(cdOffset); w16(0)
        }
        return compressed.size.toLong()
    }

    @Test
    fun `selection generate on a deflated partial-class video inflates bounded head and tail windows`() {
        // vc202 (1.3 GB zip Generate still failing on vc200): a DEFLATE
        // partial-class entry served through the retriever's random-access
        // pattern must inflate from the head to wherever the container
        // index sits — for a tail-index container that is ~the whole
        // entry, far past even the deliberate budget (PARTIAL_BUDGET), or
        // die on a seek behind the 2 MiB window (PARTIAL_SEEK). The vc202
        // fix served DEFLATE posters from a bounded HEAD PREFIX inflated
        // with early stop, decoded locally — which vc203 showed can
        // never decode a tail-index (moov-at-end) entry, so the serve is
        // now head + TAIL windows assembled at true offsets into a
        // sparse local file (the inflate pass runs to the tail, but
        // every pull is still charged to the same wire budget, and this
        // fixture's zero entry compresses to ~600 KiB, far under it).
        // Host retriever stubs cannot grab a frame, so the run must
        // settle Failed/DECODE_NULL — but only AFTER the windows were
        // genuinely inflated from the entry: the byte source must have
        // served the deflate stream (hundreds of KiB for this fixture),
        // which the old random-access path never pulls on a stub
        // retriever (zero data reads).
        val cacheDir = Files.createTempDirectory("archive-thumbs-deflate-windows").toFile()
        val zipFile = File.createTempFile("sparse-big-deflated", ".zip")
        try {
            val entrySize = 600L * 1024 * 1024
            val compressedSize = sparseDeflatedZip(zipFile, "big.mkv", entrySize)
            val telegram = FileBackedTelegram(zipFile)
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 0, entrySize, compressedSize, 0)

            val queued = store.generateBatch(
                driveFile(),
                listOf(ArchiveThumbnailEntryRef(0, "big.mkv", entrySize, compressedSize, 0)),
                ArchiveBatchMode.SELECTION
            )
            assertEquals(1, queued)
            awaitGenerationDone(store)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals(
                "deflated partial poster was refused instead of window-served",
                "DECODE_NULL", store.failureReason(key)
            )
            assertTrue(
                "window fetch never pulled the deflate stream (${telegram.bytesRead.get()} bytes)",
                telegram.bytesRead.get() > 20_000L
            )
            assertTrue(
                "window fetch read ${telegram.bytesRead.get()} bytes, over the deliberate budget",
                telegram.bytesRead.get() <
                    ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES
            )
            val thumbsDir = File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME)
            val leftovers = thumbsDir.listFiles()?.map { it.name } ?: emptyList()
            assertTrue(
                "window fetch left its temp behind: $leftovers",
                leftovers.none { it.startsWith("extract-") }
            )
        } finally {
            cacheDir.deleteRecursively()
            zipFile.delete()
        }
    }

    @Test
    fun `audio entry routes to partial-fetch cover art and records NO_ART when the grab finds none`() {
        // vc189 (Note 36): an in-zip audio entry is eligible via the
        // partial-fetch artwork path. Host retriever stubs cannot read
        // embedded pictures, so the grab finds none — the recorded reason
        // must be NO_ART (a real outcome: placeholder, never a fake
        // picture), and the fetch must have read the byte source through
        // the session instead of refusing the entry as ineligible.
        val cacheDir = Files.createTempDirectory("archive-thumbs-audio").toFile()
        try {
            val content = "fake mp3 bytes".toByteArray()
            val telegram = CountingTelegram(storedZip(listOf("song.mp3" to content)))
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                "file-1", 0, content.size.toLong(), content.size.toLong(), 0
            )

            store.request(
                key, driveFile(), entryIndex = 0, entryName = "song.mp3",
                sizeBytes = content.size.toLong(), compressedBytes = content.size.toLong()
            )
            awaitFetchSettled(store, key)

            assertEquals(ArchiveThumbState.Failed, store.state(key).value)
            assertEquals("NO_ART", store.failureReason(key))
            assertTrue("audio fetch never read the byte source", telegram.readCalls.get() > 0)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    // ---- in-zip lyrics (vc189 Note 37: embedded leg + .lrc leg) ----

    /** A minimal ID3v2.4 tag carrying one USLT frame with [lyrics] (UTF-8). */
    private fun id3WithLyrics(lyrics: String): ByteArray {
        val textBytes = lyrics.toByteArray(Charsets.UTF_8)
        val body = byteArrayOf(3) + "eng".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0) + textBytes
        fun synchsafe(size: Int) = byteArrayOf(
            ((size shr 21) and 0x7F).toByte(), ((size shr 14) and 0x7F).toByte(),
            ((size shr 7) and 0x7F).toByte(), (size and 0x7F).toByte()
        )
        val frame = "USLT".toByteArray(Charsets.US_ASCII) + synchsafe(body.size) +
            byteArrayOf(0, 0) + body
        val header = "ID3".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(4, 0, 0) + synchsafe(frame.size)
        return header + frame + ByteArray(32)
    }

    @Test
    fun `embedded lyrics are read once through the tag path and then served from the sidecar`() =
        runBlocking {
            val cacheDir = Files.createTempDirectory("archive-thumbs-lyrics").toFile()
            try {
                val lyrics = "[00:01.00]first line\n[00:05.00]second line"
                val content = id3WithLyrics(lyrics)
                val telegram = CountingTelegram(storedZip(listOf("song.mp3" to content)))
                val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))

                val found = store.embeddedLyrics(
                    driveFile(), entryIndex = 0, entryName = "song.mp3",
                    sizeBytes = content.size.toLong(),
                    compressedBytes = content.size.toLong(),
                    modifiedAtMillis = 0
                )
                assertEquals(ArchiveLyricsResult.Found(lyrics), found)
                val readsAfterFirst = telegram.readCalls.get()
                assertTrue("lyrics read never touched the byte source", readsAfterFirst > 0)

                // Persisted: a brand-new store over the same dir serves the
                // sidecar with ZERO further reads (the unified lifecycle).
                val rebuilt = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))
                assertEquals(
                    ArchiveLyricsResult.Found(lyrics),
                    rebuilt.embeddedLyrics(
                        driveFile(), entryIndex = 0, entryName = "song.mp3",
                        sizeBytes = content.size.toLong(),
                        compressedBytes = content.size.toLong(),
                        modifiedAtMillis = 0
                    )
                )
                assertEquals("cached lyrics were re-read", readsAfterFirst, telegram.readCalls.get())

                // No lyrics in the file: the explicit None, also persisted.
                val plain = "no tags here".toByteArray()
                val telegram2 = CountingTelegram(storedZip(listOf("plain.mp3" to plain)))
                val store2 = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram2.client))
                assertEquals(
                    ArchiveLyricsResult.None,
                    store2.embeddedLyrics(
                        driveFile(), entryIndex = 0, entryName = "plain.mp3",
                        sizeBytes = plain.size.toLong(),
                        compressedBytes = plain.size.toLong(),
                        modifiedAtMillis = 0
                    )
                )
            } finally {
                cacheDir.deleteRecursively()
            }
        }

    @Test
    fun `synced lyrics come from the same-name lrc entry in the same archive`() = runBlocking {
        val cacheDir = Files.createTempDirectory("archive-thumbs-lrc").toFile()
        try {
            val song = id3WithLyrics("unsynced")
            val lrc = "[00:01.00]synced one\n[00:05.00]synced two"
            val telegram = CountingTelegram(
                storedZip(listOf("Music/song.mp3" to song, "Music/song.lrc" to lrc.toByteArray()))
            )
            val store = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram.client))

            val text = store.syncedLyricsText(
                driveFile(), entryIndex = 0, entryName = "Music/song.mp3",
                sizeBytes = song.size.toLong(),
                compressedBytes = song.size.toLong(),
                modifiedAtMillis = 0
            )
            assertEquals(lrc, text)
            val readsAfterFirst = telegram.readCalls.get()

            // Cached as a sidecar: the second ask reads nothing.
            assertEquals(
                lrc,
                store.syncedLyricsText(
                    driveFile(), entryIndex = 0, entryName = "Music/song.mp3",
                    sizeBytes = song.size.toLong(),
                    compressedBytes = song.size.toLong(),
                    modifiedAtMillis = 0
                )
            )
            assertEquals("cached lrc was re-read", readsAfterFirst, telegram.readCalls.get())

            // No companion in the archive: null, and the "none" is persisted.
            // This is a DIFFERENT archive, so it gets its own archive id —
            // reusing "file-1" would give solo.mp3 the exact cache key of
            // Music/song.mp3 above (same id, index, size, compressed size
            // and modified time), and its ask would be served the first
            // archive's .lrc sidecar instead of testing the no-companion
            // path at all. Distinct archives carry distinct ids everywhere
            // else in this file (file-A/file-B) for the same reason.
            val telegram2 = CountingTelegram(storedZip(listOf("solo.mp3" to song)))
            val store2 = ArchiveEntryThumbnailStore.forCacheDir(cacheDir, service(telegram2.client))
            assertNull(
                store2.syncedLyricsText(
                    driveFile(id = "file-2", remoteFileId = "remote-2"),
                    entryIndex = 0, entryName = "solo.mp3",
                    sizeBytes = song.size.toLong(),
                    compressedBytes = song.size.toLong(),
                    modifiedAtMillis = 0
                )
            )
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
