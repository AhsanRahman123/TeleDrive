package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.fail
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
    fun `gate single-flights per file and latest key wins across files`() = runTest {
        val gate = PreviewFetchGate(CoroutineScope(coroutineContext))
        var runs = 0
        val first = async {
            runCatching {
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
        }
        val sameFile = async {
            runCatching {
                gate.run("a", onProgress = {}) {
                    runs++
                    "A2"
                }
            }
        }
        runCurrent()
        // vc244: opening B supersedes the abandoned A fetch instead of
        // queueing B behind it (the "Waiting for the current file"
        // field shot). Same-file callers still join one run.
        val other = async {
            gate.run("b", onProgress = {}) {
                delay(1_000L)
                "B"
            }
        }
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals("B", other.await())
        assertTrue(
            "superseded A must end as superseded, was ${first.await()}",
            first.await().exceptionOrNull() is PreviewFetchSupersededException
        )
        assertTrue(
            sameFile.await().exceptionOrNull() is PreviewFetchSupersededException
        )
        assertEquals(1, runs)
    }

    @Test
    fun `parked superseded fetch queues behind current without cancelling it`() = runTest {
        val gate = PreviewFetchGate(CoroutineScope(coroutineContext))
        val order = mutableListOf<String>()
        val first = async {
            runCatching {
                gate.run("a", onProgress = {}) {
                    delay(5_000L)
                    order += "A1"
                    "A1"
                }
            }
        }
        runCurrent()
        val current = async {
            gate.run("b", onProgress = {}) {
                delay(1_000L)
                order += "B"
                "B"
            }
        }
        runCurrent()
        assertTrue(first.await().exceptionOrNull() is PreviewFetchSupersededException)
        // The abandoned page re-parks (latestWins = false): it must
        // not cancel B, and it runs after B so swiping back finds it.
        val parkedStages = mutableListOf<PreviewFetchStage>()
        val parked = async {
            gate.run(
                "a",
                onProgress = { parkedStages += it.stage },
                latestWins = false
            ) {
                order += "A2"
                "A2"
            }
        }
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals("B", current.await())
        assertEquals("A2", parked.await())
        assertEquals(listOf("B", "A2"), order)
        assertTrue(PreviewFetchStage.QUEUED in parkedStages)
    }

    @Test
    fun `elapsed ticker re-emits stage and bytes every second at zero bytes`() = runTest {
        val seen = mutableListOf<PreviewFetchProgress>()
        val outcome = previewFetchWithWatchdog(
            totalBytes = 50_000L,
            firstByteWindowMs = 3_500L,
            stallWindowMs = 60_000L,
            nowMs = { testScheduler.currentTime },
            attempt = { silenceAfterZero() },
            clearManaged = {},
            onProgress = { seen += it }
        )
        assertEquals(PreviewFetchOutcome.Failed, outcome)
        // First attempt: FETCHING at 0, then a tick each second with
        // the true elapsed, so the screen never sits frozen at 0 B.
        val firstAttempt = seen.takeWhile { it.stage == PreviewFetchStage.FETCHING }
        assertEquals(
            listOf(0L, 1_000L, 2_000L, 3_000L),
            firstAttempt.map { it.elapsedMs }
        )
        assertTrue(firstAttempt.all { it.transferred == 0L && it.total == 50_000L })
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

    // vc244 fixer: a cancelled sole caller must still drop its gate
    // reference (NonCancellable cleanup) — the fetch nobody wants
    // is cancelled and the key is free for a fresh fetch.
    @Test
    fun `cancelled sole caller still drops its gate reference`() = runTest {
        val gate = PreviewFetchGate(CoroutineScope(coroutineContext))
        val started = CompletableDeferred<Unit>()
        val fetchCancelled = CompletableDeferred<Unit>()
        val caller = async {
            gate.run("file", onProgress = {}) {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    fetchCancelled.complete(Unit)
                }
            }
        }
        runCurrent()
        assertTrue(started.isCompleted)
        caller.cancel()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(fetchCancelled.isCompleted)
        val fresh = async {
            gate.run("file", onProgress = {}) { "fresh" }
        }
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals("fresh", fresh.await())
    }
}
