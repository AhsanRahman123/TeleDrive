package com.drdisagree.teledrive.core.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc210 (Notes 15, 16, 19, 20): the pure job model — per-archive progress
 * isolation, the pause/resume/stall transition table, the stall
 * supervision rule, and the cause-chain failure-tag classifier that
 * replaced the everything-is-CORRUPT log tag (item f).
 */
class ArchiveThumbnailJobPolicyTest {

    private fun snapshot(
        archiveId: String = "archive-a",
        done: Int = 0,
        total: Int = 10,
        status: ArchiveThumbJobStatus = ArchiveThumbJobStatus.RUNNING,
        lastProgressAtMillis: Long = 1_000L
    ) = ArchiveThumbJobSnapshot(
        archiveId = archiveId,
        done = done,
        total = total,
        status = status,
        lastProgressAtMillis = lastProgressAtMillis
    )

    @Test
    fun `progress store keys snapshots per archive and never bleeds across`() {
        val store = ArchiveThumbnailProgressStore()
        store.put(snapshot(archiveId = "navella", done = 40, total = 111))
        store.put(snapshot(archiveId = "big", done = 178, total = 257))

        assertEquals(111, store.snapshot("navella")!!.total)
        assertEquals(40, store.snapshot("navella")!!.done)
        assertEquals(257, store.snapshot("big")!!.total)
        assertNull(store.snapshot("never-seen"))

        store.update("navella") { it.copy(done = 41) }
        assertEquals(41, store.snapshot("navella")!!.done)
        assertEquals(178, store.snapshot("big")!!.done)

        store.remove("big")
        assertNull(store.snapshot("big"))
        assertEquals(41, store.snapshot("navella")!!.done)
    }

    @Test
    fun `machine pause only from running and resume from paused or stalled`() {
        val machine = ArchiveThumbJobMachine
        assertEquals(
            ArchiveThumbJobStatus.PAUSED,
            machine.transition(ArchiveThumbJobStatus.RUNNING, ArchiveThumbJobEvent.PAUSE)
        )
        assertEquals(
            ArchiveThumbJobStatus.QUEUED,
            machine.transition(ArchiveThumbJobStatus.QUEUED, ArchiveThumbJobEvent.PAUSE)
        )
        assertEquals(
            ArchiveThumbJobStatus.RUNNING,
            machine.transition(ArchiveThumbJobStatus.PAUSED, ArchiveThumbJobEvent.RESUME)
        )
        assertEquals(
            ArchiveThumbJobStatus.RUNNING,
            machine.transition(ArchiveThumbJobStatus.STALLED, ArchiveThumbJobEvent.RESUME)
        )
        assertEquals(
            ArchiveThumbJobStatus.RUNNING,
            machine.transition(ArchiveThumbJobStatus.RUNNING, ArchiveThumbJobEvent.RESUME)
        )
        assertTrue(machine.canPause(ArchiveThumbJobStatus.RUNNING))
        assertFalse(machine.canPause(ArchiveThumbJobStatus.PAUSED))
        assertTrue(machine.canResume(ArchiveThumbJobStatus.STALLED))
        assertFalse(machine.canResume(ArchiveThumbJobStatus.COMPLETED))
    }

    @Test
    fun `machine stall complete and cancel follow the active rules`() {
        val machine = ArchiveThumbJobMachine
        assertEquals(
            ArchiveThumbJobStatus.STALLED,
            machine.transition(ArchiveThumbJobStatus.RUNNING, ArchiveThumbJobEvent.STALL)
        )
        assertEquals(
            ArchiveThumbJobStatus.PAUSED,
            machine.transition(ArchiveThumbJobStatus.PAUSED, ArchiveThumbJobEvent.STALL)
        )
        assertEquals(
            ArchiveThumbJobStatus.COMPLETED,
            machine.transition(ArchiveThumbJobStatus.RUNNING, ArchiveThumbJobEvent.COMPLETE)
        )
        assertEquals(
            ArchiveThumbJobStatus.PAUSED,
            machine.transition(ArchiveThumbJobStatus.PAUSED, ArchiveThumbJobEvent.COMPLETE)
        )
        for (active in listOf(
            ArchiveThumbJobStatus.QUEUED,
            ArchiveThumbJobStatus.RUNNING,
            ArchiveThumbJobStatus.PAUSED,
            ArchiveThumbJobStatus.STALLED
        )) {
            assertEquals(
                ArchiveThumbJobStatus.CANCELLED,
                machine.transition(active, ArchiveThumbJobEvent.CANCEL)
            )
        }
        assertEquals(
            ArchiveThumbJobStatus.COMPLETED,
            machine.transition(ArchiveThumbJobStatus.COMPLETED, ArchiveThumbJobEvent.CANCEL)
        )
        assertEquals(
            ArchiveThumbJobStatus.RUNNING,
            machine.transition(ArchiveThumbJobStatus.QUEUED, ArchiveThumbJobEvent.START)
        )
    }

    @Test
    fun `stall is detected only for a running job with remaining work past the threshold`() {
        val running = snapshot(done = 178, total = 257, lastProgressAtMillis = 10_000L)
        // vc240: threshold (240 s) is strictly above the 180 s per-target
        // deadline, so a target settles STALL_TIMEOUT before STALLED.
        assertFalse(archiveThumbStallDetected(running, nowMillis = 10_000L + 180_000L))
        assertFalse(archiveThumbStallDetected(running, nowMillis = 10_000L + 239_999L))
        assertTrue(archiveThumbStallDetected(running, nowMillis = 10_000L + 240_000L))
        assertFalse(
            archiveThumbStallDetected(
                running.copy(done = 257), nowMillis = 10_000L + 999_999L
            )
        )
        assertFalse(
            archiveThumbStallDetected(
                running.copy(status = ArchiveThumbJobStatus.PAUSED),
                nowMillis = 10_000L + 999_999L
            )
        )
        assertFalse(
            archiveThumbStallDetected(
                running.copy(lastProgressAtMillis = 0L), nowMillis = 999_999L
            )
        )
    }

    @Test
    fun `failure tag classifier separates the classes the 7z reader used to merge into CORRUPT`() {
        // A typed non-corrupt kind keeps its kind.
        assertEquals(
            "EXTRACT:CRC_MISMATCH",
            archiveExtractFailureTag(
                ArchiveException(ArchiveErrorKind.CRC_MISMATCH, "crc")
            )
        )
        // Memory-limit refusal wrapped as CORRUPT (the thumbnail cap's
        // by-design refusal) is NOT corruption.
        val memory = ArchiveException(
            ArchiveErrorKind.CORRUPT,
            "memory",
            org.apache.commons.compress.MemoryLimitException(1, 2)
        )
        assertEquals("EXTRACT:MEMORY_LIMIT", archiveExtractFailureTag(memory))
        // A transient online-read failure wrapped as CORRUPT is transient.
        val online = ArchiveException(
            ArchiveErrorKind.CORRUPT,
            "read",
            com.drdisagree.teledrive.core.media.OnlineReadException("empty read")
        )
        assertEquals("EXTRACT:ONLINE_READ", archiveExtractFailureTag(online))
        assertTrue(archiveFailureTagIsTransient(archiveExtractFailureTag(online)))
        assertFalse(archiveFailureTagIsTransient("EXTRACT:CORRUPT"))
        assertFalse(archiveFailureTagIsTransient("NO_ART"))
        // Unsupported method and encryption get their own tags.
        val unsupported = ArchiveException(
            ArchiveErrorKind.CORRUPT,
            "Unsupported compression method: PPMd"
        )
        assertEquals("EXTRACT:UNSUPPORTED_METHOD", archiveExtractFailureTag(unsupported))
        // Genuine corruption stays corruption.
        assertEquals(
            "EXTRACT:CORRUPT",
            archiveExtractFailureTag(
                ArchiveException(ArchiveErrorKind.CORRUPT, "The ZIP central directory is damaged.")
            )
        )
    }
}
