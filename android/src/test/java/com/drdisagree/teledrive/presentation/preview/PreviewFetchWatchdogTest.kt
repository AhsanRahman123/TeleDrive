package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 item 13 — the preview fetch corridor. PLANTED FAILURE (the
 * vc237 field bug): a managed attempt that emits Progress(0) and then
 * silence must fall back / clear / fail, never hang. Before vc238
 * fetchToCache collected that flow with no watchdog, so this shape
 * sat on "Preparing 0 B" forever.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PreviewFetchWatchdogTest {

    private fun silenceAfterZero(): Flow<TelegramDownloadEvent> = flow {
        emit(TelegramDownloadEvent.Progress(0L, 50_000L))
        awaitCancellation()
    }

    @Test
    fun `planted Progress zero plus silence falls back then clears once retries once then fails`() =
        runTest {
            val attempts = mutableListOf<Boolean>()
            var clears = 0
            val stages = mutableListOf<PreviewFetchStage>()
            val outcome = previewFetchWithWatchdog(
                totalBytes = 50_000L,
                firstByteWindowMs = 18_000L,
                stallWindowMs = 60_000L,
                nowMs = { testScheduler.currentTime },
                attempt = { managed ->
                    attempts += managed
                    silenceAfterZero()
                },
                clearManaged = { clears++ },
                onProgress = { stages += it.stage }
            )
            // Managed -> direct fallback -> both-zero clear -> managed retry -> Failed.
            assertEquals(listOf(true, false, true), attempts)
            assertEquals(1, clears)
            assertEquals(PreviewFetchOutcome.Failed, outcome)
            assertTrue(stages.first() == PreviewFetchStage.FETCHING)
            assertTrue(PreviewFetchStage.RETRYING in stages)
        }

    @Test
    fun `direct fallback completing after managed zero stall opens the file`() = runTest {
        var clears = 0
        val outcome = previewFetchWithWatchdog(
            totalBytes = 50_000L,
            firstByteWindowMs = 18_000L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = { managed ->
                if (managed) {
                    silenceAfterZero()
                } else {
                    flow {
                        emit(TelegramDownloadEvent.Progress(25_000L, 50_000L))
                        emit(TelegramDownloadEvent.Completed("/tmp/a.txt", 50_000L))
                    }
                }
            },
            clearManaged = { clears++ },
            onProgress = {}
        )
        assertEquals(PreviewFetchOutcome.Completed("/tmp/a.txt"), outcome)
        assertEquals(0, clears)
    }

    @Test
    fun `slow but moving download is never abandoned`() = runTest {
        // A byte every 10 s: slower than the first-byte window in total,
        // but each step is inside the stall window, so no fallback.
        val attempts = mutableListOf<Boolean>()
        val outcome = previewFetchWithWatchdog(
            totalBytes = 5L,
            firstByteWindowMs = 18_000L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = { managed ->
                attempts += managed
                flow {
                    for (bytes in 1L..5L) {
                        delay(10_000L)
                        emit(TelegramDownloadEvent.Progress(bytes, 5L))
                    }
                    emit(TelegramDownloadEvent.Completed("/tmp/slow.txt", 5L))
                }
            },
            clearManaged = { error("must never clear a moving download") },
            onProgress = {}
        )
        assertEquals(PreviewFetchOutcome.Completed("/tmp/slow.txt"), outcome)
        assertEquals(listOf(true), attempts)
    }

    @Test
    fun `stalled after progress is never cleared`() = runTest {
        var clears = 0
        val attempts = mutableListOf<Boolean>()
        val outcome = previewFetchWithWatchdog(
            totalBytes = 50_000L,
            firstByteWindowMs = 18_000L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = { managed ->
                attempts += managed
                flow {
                    emit(TelegramDownloadEvent.Progress(10_000L, 50_000L))
                    awaitCancellation()
                }
            },
            clearManaged = { clears++ },
            onProgress = {}
        )
        // Managed stalls after progress -> direct tries -> stalls -> fail.
        // The partial copy is resumable: clear is forbidden.
        assertEquals(listOf(true, false), attempts)
        assertEquals(0, clears)
        assertEquals(PreviewFetchOutcome.Failed, outcome)
    }

    @Test
    fun `progress reports stage speed and elapsed truthfully`() = runTest {
        val seen = mutableListOf<PreviewFetchProgress>()
        previewFetchWithWatchdog(
            totalBytes = 100_000L,
            firstByteWindowMs = 18_000L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = {
                flow {
                    delay(2_000L)
                    emit(TelegramDownloadEvent.Progress(50_000L, 100_000L))
                    emit(TelegramDownloadEvent.Completed("/tmp/x", 100_000L))
                }
            },
            clearManaged = {},
            onProgress = { seen += it }
        )
        assertEquals(PreviewFetchStage.FETCHING, seen.first().stage)
        assertEquals(0L, seen.first().transferred)
        val moving = seen.last { it.transferred == 50_000L }
        assertEquals(25_000L, moving.speedBytesPerSec)
        assertEquals(2_000L, moving.elapsedMs)
    }

    @Test
    fun `planted total silence with no event at all still clears and retries`() =
        runTest {
            // No Progress(0), no event of any kind: the same zero-byte
            // wedge, and it must reach the both-zero clear+retry gate.
            val attempts = mutableListOf<Boolean>()
            var clears = 0
            val outcome = previewFetchWithWatchdog(
                totalBytes = 50_000L,
                firstByteWindowMs = 18_000L,
                stallWindowMs = 60_000L,
                nowMs = { testScheduler.currentTime },
                attempt = { managed ->
                    attempts += managed
                    flow { awaitCancellation() }
                },
                clearManaged = { clears++ },
                onProgress = {}
            )
            assertEquals(listOf(true, false, true), attempts)
            assertEquals(1, clears)
            assertEquals(PreviewFetchOutcome.Failed, outcome)
        }

    @Test
    fun `managed route throwing falls back to direct`() = runTest {
        var clears = 0
        val outcome = previewFetchWithWatchdog(
            totalBytes = 50_000L,
            firstByteWindowMs = 18_000L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = { managed ->
                if (managed) {
                    flow { error("tdlib boom") }
                } else {
                    flow {
                        emit(TelegramDownloadEvent.Completed("/tmp/b.txt", 50_000L))
                    }
                }
            },
            clearManaged = { clears++ },
            onProgress = {}
        )
        assertEquals(PreviewFetchOutcome.Completed("/tmp/b.txt"), outcome)
        assertEquals(0, clears)
    }

    @Test
    fun `both routes ending at zero bytes clears once and retries once`() =
        runTest {
            val attempts = mutableListOf<Boolean>()
            var clears = 0
            val outcome = previewFetchWithWatchdog(
                totalBytes = 50_000L,
                firstByteWindowMs = 18_000L,
                stallWindowMs = 60_000L,
                nowMs = { testScheduler.currentTime },
                attempt = { managed ->
                    attempts += managed
                    flow { emit(TelegramDownloadEvent.Progress(0L, 50_000L)) }
                },
                clearManaged = { clears++ },
                onProgress = {}
            )
            assertEquals(listOf(true, false, true), attempts)
            assertEquals(1, clears)
            assertEquals(PreviewFetchOutcome.Failed, outcome)
        }

    @Test
    fun `gate single-flights per file and serialises across files`() = runTest {
        val gate = PreviewFetchGate(CoroutineScope(coroutineContext))
        var runs = 0
        val first = async {
            gate.run("a", onProgress = {}) { emit ->
                runs++
                emit(
                    PreviewFetchProgress(
                        PreviewFetchStage.FETCHING, 1L, 2L, null, 0L
                    )
                )
                delay(5_000L)
                "A"
            }
        }
        val sameFile = async {
            gate.run("a", onProgress = {}) {
                runs++
                "A2"
            }
        }
        val otherStages = mutableListOf<PreviewFetchStage>()
        val other = async {
            gate.run("b", onProgress = { otherStages += it.stage }) {
                delay(1_000L)
                "B"
            }
        }
        runCurrent()
        // The neighbour is queued, not competing; same file joined.
        assertEquals(listOf(PreviewFetchStage.QUEUED), otherStages)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals("A", first.await())
        assertEquals("A", sameFile.await())
        assertEquals("B", other.await())
        assertEquals(1, runs)
    }

    @Test
    fun `one bad file does not wedge the next`() = runTest {
        val gate = PreviewFetchGate(CoroutineScope(coroutineContext))
        val bad = async {
            runCatching {
                gate.run("bad", onProgress = {}) {
                    delay(1_000L)
                    error("boom")
                }
            }
        }
        val good = async {
            gate.run("good", onProgress = {}) { "ok" }
        }
        advanceTimeBy(5_000L)
        runCurrent()
        assertTrue(bad.await().isFailure)
        assertEquals("ok", good.await())
    }
}
