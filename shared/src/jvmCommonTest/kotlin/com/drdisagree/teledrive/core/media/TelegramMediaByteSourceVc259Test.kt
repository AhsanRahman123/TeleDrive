package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.Collections
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc259 planted defect: the lyrics reader reads the 1 MiB file head through
 * its own [TelegramMediaByteSource] and closes it, which cancels the whole
 * per-file TDLib download under the player. The player's read, already
 * waiting in awaitAvailable past the 1 MiB mark (~24 s at 320 kbps), must
 * re-request the range itself instead of blocking the 30 s buffer timeout.
 */
class TelegramMediaByteSourceVc259Test {

    private val mib = 1024L * 1024L

    /**
     * One in-memory file behind a fake TDLib state: [prefixBytes] are
     * downloaded from offset 0, [active] mirrors isDownloadingActive.
     * A requestFileRange at or beyond the prefix extends it by 1 MiB and
     * marks the download active, like TDLib resuming the fetch.
     */
    private class FakeTelegramFile(val bytes: ByteArray) {
        @Volatile var prefixBytes: Long = 0
        @Volatile var active: Boolean = false
        val requests: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        val cancels: MutableList<Int> = Collections.synchronizedList(mutableListOf())

        fun info(): TelegramFileInfo = TelegramFileInfo(
            fileId = 7,
            sizeBytes = bytes.size.toLong(),
            localPath = null,
            isDownloadingCompleted = false,
            isDownloadingActive = active,
            downloadOffset = 0,
            downloadedPrefixSize = prefixBytes
        )

        fun client(): TelegramClient {
            val handler = InvocationHandler { _, method, args ->
                when (method.name) {
                    "resolveFile", "getFileInfo" -> info()
                    "requestFileRange" -> {
                        val offset = (args[1] as Number).toLong()
                        requests += offset
                        active = true
                        if (offset >= prefixBytes) {
                            prefixBytes = minOf(
                                bytes.size.toLong(),
                                maxOf(prefixBytes, offset) + 1024L * 1024L
                            )
                        }
                        Unit
                    }
                    "cancelFileDownload" -> {
                        cancels += (args[0] as Number).toInt()
                        active = false
                        Unit
                    }
                    "readFilePart" -> {
                        val offset = (args[1] as Number).toLong()
                        val count = (args[2] as Number).toLong()
                        if (offset + count > prefixBytes) {
                            throw IllegalStateException("range not downloaded")
                        }
                        bytes.copyOfRange(offset.toInt(), (offset + count).toInt())
                    }
                    // Production fileUpdates never completes; it only
                    // emits on change. Mirror that: never emit, so the
                    // 500 ms recheck timeout drives the wait loop.
                    "fileUpdates" -> flow<TelegramFileInfo> { delay(Long.MAX_VALUE) }
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
            return Proxy.newProxyInstance(
                TelegramClient::class.java.classLoader,
                arrayOf(TelegramClient::class.java),
                handler
            ) as TelegramClient
        }
    }

    private fun songBytes(): ByteArray =
        ByteArray((4 * mib).toInt()) { (it % 251).toByte() }

    @Test
    fun externalCancelMidWaitReRequestsAndReadCompletes() = runBlocking {
        val bytes = songBytes()
        val fake = FakeTelegramFile(bytes)
        // Player primes from 0; first MiB lands, download still active.
        fake.prefixBytes = mib
        fake.active = true
        val player = TelegramMediaByteSource(fake.client(), "remote-song")

        val read = async { player.read(mib, 64 * 1024) }
        delay(150)
        // Another reader of the same file closes: per-file cancel.
        fake.active = false

        val chunk = withTimeout(10_000) { read.await() }
        assertArrayEquals(
            bytes.copyOfRange(mib.toInt(), mib.toInt() + 64 * 1024),
            chunk
        )
        assertTrue(
            "expected a self-heal re-request at the read position, got ${fake.requests}",
            fake.requests.contains(mib)
        )
    }

    @Test
    fun lyricsHeadReaderCloseDuringPlaybackDoesNotStallPlayer() = runBlocking {
        val bytes = songBytes()
        val fake = FakeTelegramFile(bytes)
        fake.prefixBytes = mib
        fake.active = true
        val client = fake.client()
        val player = TelegramMediaByteSource(client, "remote-song")
        val lyrics = TelegramMediaByteSource(client, "remote-song")

        val read = async { player.read(mib, 64 * 1024) }
        delay(150)
        // Lyrics reader takes its 1 MiB head, then closes — cancelling
        // the shared per-file download under the waiting player read.
        val head = lyrics.read(0, mib.toInt())
        assertArrayEquals(bytes.copyOfRange(0, mib.toInt()), head)
        lyrics.close()
        assertTrue("lyrics close must cancel the file download", fake.cancels.isNotEmpty())

        val chunk = withTimeout(10_000) { read.await() }
        assertArrayEquals(
            bytes.copyOfRange(mib.toInt(), mib.toInt() + 64 * 1024),
            chunk
        )
        assertTrue(
            "player must re-request after the lyrics close, got ${fake.requests}",
            fake.requests.count { it == mib } >= 1
        )
    }
}
