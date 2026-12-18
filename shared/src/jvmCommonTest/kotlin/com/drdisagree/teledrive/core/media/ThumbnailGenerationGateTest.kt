package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc244 slice B: gallery thumbnail generation lanes. Before this the
 * stores shared one FIFO Semaphore(3) between visible tiles and
 * background jobs, had no per-file single-flight, and a remote fetch
 * could hold a permit for 45-90 s, so visible tiles queued behind
 * invisible work and then rested as failures for an hour.
 */
class ThumbnailGenerationGateTest {

    private fun gateScope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun `on-demand tile jumps queued background work`() = runBlocking {
        val gate = ThumbnailGenerationGate(permits = 1, scope = gateScope())
        val holderStarted = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        val holder = async {
            gate.run("holder", ThumbnailLane.BACKGROUND) {
                holderStarted.complete(Unit)
                releaseHolder.await()
                order += "holder"
            }
        }
        holderStarted.await()
        val background = async {
            gate.run("bg", ThumbnailLane.BACKGROUND) { order += "bg" }
        }
        delay(50)
        val visible = async {
            gate.run("visible", ThumbnailLane.ON_DEMAND) { order += "visible" }
        }
        delay(50)
        releaseHolder.complete(Unit)
        holder.await(); background.await(); visible.await()
        assertEquals(listOf("holder", "visible", "bg"), order)
    }

    @Test
    fun `same file single-flights and a visible join boosts the queued ticket`() =
        runBlocking {
            val gate = ThumbnailGenerationGate(permits = 1, scope = gateScope())
            val holderStarted = CompletableDeferred<Unit>()
            val releaseHolder = CompletableDeferred<Unit>()
            val order = mutableListOf<String>()
            var runs = 0
            val holder = async {
                gate.run("holder", ThumbnailLane.BACKGROUND) {
                    holderStarted.complete(Unit)
                    releaseHolder.await()
                    order += "holder"
                }
            }
            holderStarted.await()
            val queuedBackground = async {
                gate.run("other-bg", ThumbnailLane.BACKGROUND) { order += "other-bg" }
            }
            delay(50)
            // Background generation for "same" queues first...
            val backgroundSame = async {
                gate.run("same", ThumbnailLane.BACKGROUND) {
                    runs++
                    order += "same"
                    "bytes"
                }
            }
            delay(50)
            // ...then the visible tile joins it: one run, boosted
            // ahead of the other queued background job.
            val visibleSame = async {
                gate.run("same", ThumbnailLane.ON_DEMAND) {
                    runs++
                    "other"
                }
            }
            delay(50)
            releaseHolder.complete(Unit)
            holder.await(); queuedBackground.await()
            assertEquals("bytes", backgroundSame.await())
            assertEquals("bytes", visibleSame.await())
            assertEquals(1, runs)
            assertEquals(listOf("holder", "same", "other-bg"), order)
        }

    @Test
    fun `remote deadline distinguishes timeout from no thumbnail`() = runBlocking {
        val found = withThumbnailRemoteDeadline(1_000L) { "thumb" }
        assertEquals(ThumbnailDeadlineResult.Found("thumb"), found)

        val missing = withThumbnailRemoteDeadline<String>(1_000L) { null }
        assertEquals(ThumbnailDeadlineResult.Missing, missing)

        val timedOut = withThumbnailRemoteDeadline<String>(50L) {
            awaitCancellation()
        }
        assertEquals(ThumbnailDeadlineResult.TimedOut, timedOut)
        assertEquals(15_000L, THUMBNAIL_REMOTE_DEADLINE_MS)
    }

    @Test
    fun `timeout never sets the one hour failure rest`() {
        val rest = ThumbnailFailureRest()
        val now = 1_000_000L
        // A timeout is not proof there is no thumbnail: no rest, the
        // next bind may retry.
        rest.record("timed-out", ThumbnailGenerateResult.TimedOut, now)
        assertFalse(rest.isResting("timed-out", now))
        assertFalse(rest.isResting("timed-out", now + 1_000L))

        // A proven no-thumbnail rests for an hour, then retries.
        rest.record("none", ThumbnailGenerateResult.NoThumbnail, now)
        assertTrue(rest.isResting("none", now + 1_000L))
        assertTrue(rest.isResting("none", now + 59L * 60L * 1000L))
        assertFalse(rest.isResting("none", now + 61L * 60L * 1000L))

        // A later timeout (explicit generate) does not erase a proven
        // no-thumbnail rest, and a success clears it.
        rest.record("none", ThumbnailGenerateResult.TimedOut, now + 2_000L)
        assertTrue(rest.isResting("none", now + 3_000L))
        rest.record(
            "none",
            ThumbnailGenerateResult.Bytes(byteArrayOf(1)),
            now + 4_000L
        )
        assertFalse(rest.isResting("none", now + 5_000L))
    }

    /** Fake client whose icon download is [download]. */
    private fun iconClient(
        download: () -> kotlinx.coroutines.flow.Flow<TelegramDownloadEvent>
    ): TelegramClient = Proxy.newProxyInstance(
        TelegramClient::class.java.classLoader,
        arrayOf(TelegramClient::class.java)
    ) { _, method, _ ->
        when (method.name) {
            "downloadDocument" -> download()
            else -> throw UnsupportedOperationException(method.name)
        }
    } as TelegramClient

    @Test
    fun `hanging icon download times out instead of reading as no thumbnail`() =
        runBlocking {
            // The vc244 hunter HIGH: Android's runCatching swallowed
            // the deadline's TimeoutCancellationException, so a slow
            // icon fetch read as Missing and rested the tile an hour.
            val hanging = iconClient { flow { awaitCancellation() } }
            val result = withThumbnailRemoteDeadline(50L) {
                fetchThumbnailIconBytes(hanging, "icon-1:2") { it }
            }
            assertEquals(ThumbnailDeadlineResult.TimedOut, result)

            // And that outcome earns no failure rest.
            val rest = ThumbnailFailureRest()
            rest.record("file", ThumbnailGenerateResult.TimedOut, 1_000L)
            assertFalse(rest.isResting("file", 2_000L))

            // A plain failure is still Missing, not a throw.
            val failing = iconClient {
                flow { throw java.io.IOException("no icon") }
            }
            assertEquals(
                ThumbnailDeadlineResult.Missing,
                withThumbnailRemoteDeadline(1_000L) {
                    fetchThumbnailIconBytes(failing, "icon-1") { it }
                }
            )

            // A completed icon download returns its bytes.
            val iconFile = Files.createTempFile("icon", ".jpg").toFile()
            try {
                iconFile.writeBytes(byteArrayOf(7, 8, 9))
                val completing = iconClient {
                    flow {
                        emit(
                            TelegramDownloadEvent.Completed(
                                iconFile.absolutePath, 3L
                            )
                        )
                    }
                }
                val found = withThumbnailRemoteDeadline(1_000L) {
                    fetchThumbnailIconBytes(completing, "icon-1") { it }
                }
                assertTrue(found is ThumbnailDeadlineResult.Found)
                assertEquals(
                    listOf<Byte>(7, 8, 9),
                    (found as ThumbnailDeadlineResult.Found).value.toList()
                )
            } finally {
                iconFile.delete()
            }
        }

    @Test
    fun `background timeouts back off without consuming attempts up to a cap`() {
        val backoff = ThumbnailTimeoutBackoff(
            maxTimeoutRetries = 3,
            baseDelayMs = 100L,
            maxDelayMs = 250L
        )
        assertEquals(100L, backoff.onTimeout("a"))
        assertEquals(200L, backoff.onTimeout("a"))
        assertEquals(250L, backoff.onTimeout("a")) // capped delay
        // Cap exhausted: caller consumes a durable attempt now, and
        // it stays exhausted until cleared (no re-arming).
        assertEquals(null, backoff.onTimeout("a"))
        assertEquals(null, backoff.onTimeout("a"))
        // Other files are independent; clear re-arms.
        assertEquals(100L, backoff.onTimeout("b"))
        backoff.clear("a")
        assertEquals(100L, backoff.onTimeout("a"))
    }

    @Test
    fun `cancelled sole caller still drops its gate reference`() = runBlocking {
        val gate = ThumbnailGenerationGate(permits = 1, scope = gateScope())
        val started = CompletableDeferred<Unit>()
        val blockCancelled = CompletableDeferred<Unit>()
        val caller = async {
            gate.run("file", ThumbnailLane.ON_DEMAND) {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    blockCancelled.complete(Unit)
                }
            }
        }
        started.await()
        caller.cancel()
        // The generation nobody wants is cancelled, not leaked...
        blockCancelled.await()
        // ...and the key is free for a fresh generation.
        assertEquals(
            "fresh",
            gate.run("file", ThumbnailLane.ON_DEMAND) { "fresh" }
        )
    }
}
