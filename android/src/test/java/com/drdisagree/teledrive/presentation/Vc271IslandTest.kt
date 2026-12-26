package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.presentation.transfers.TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers.TransferDirectionCounts
import com.drdisagree.teledrive.presentation.transfers.TransferProgressCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc271 island checks (Pranto vc270 verdict: pill arrived but
 * dead, garbled text, 0 ring): the transfer percent must move
 * while bytes move, and the words must be readable words.
 */
class Vc271IslandTest {

    private fun summary(
        counts: TransferProgressCounts = TransferProgressCounts(),
        uploadingActive: Int = 1,
        uploadingSpeed: Long = 2_500_000,
        downloadingActive: Int = 0,
        downloadingSpeed: Long = 0,
        transferred: Long = 0,
        totalBytes: Long = 0,
        queued: Int = 0
    ) = TransferBubbleSummary(
        hasUnfinishedWork = true,
        counts = counts,
        overallProgress = counts.overall.progress,
        uploadingActive = uploadingActive,
        uploadingSpeedBytesPerSecond = uploadingSpeed,
        uploadingTransferredBytes = transferred,
        uploadingTotalBytes = totalBytes,
        downloadingActive = downloadingActive,
        downloadingSpeedBytesPerSecond = downloadingSpeed,
        downloadingTransferredBytes = 0,
        downloadingTotalBytes = 0,
        queuedCount = queued,
        pausedCount = 0,
        uploadedTotalBytes = 0,
        downloadedTotalBytes = 0,
        anyRunning = true,
        anyQueued = queued > 0,
        runningCount = uploadingActive + downloadingActive
    )

    @Test
    fun singleLargeFileRingMovesWithBytes() {
        // vc270: one file, count fraction 0/1 = 0 ring all the
        // way until done. Byte fraction must show through.
        val half = summary(
            counts = TransferProgressCounts(
                uploading = TransferDirectionCounts(done = 0, left = 1)
            ),
            transferred = 500,
            totalBytes = 1_000
        )
        assertEquals(0.5f, islandTransferProgress(half), 0.001f)
        val quarter = summary(
            counts = TransferProgressCounts(
                uploading = TransferDirectionCounts(done = 0, left = 1)
            ),
            transferred = 250,
            totalBytes = 1_000
        )
        assertEquals(0.25f, islandTransferProgress(quarter), 0.001f)
    }

    @Test
    fun batchProgressCountsItemsPlusCurrentShare() {
        // vc271 slice 1: percent is byte progress of unfinished
        // work (same as list rows); batch count rides in words.
        // 42 of 100 done, unfinished bytes half -> 50%.
        val batch = summary(
            counts = TransferProgressCounts(
                uploading = TransferDirectionCounts(done = 42, left = 58)
            ),
            transferred = 500,
            totalBytes = 1_000,
            queued = 57
        )
        val progress = islandTransferProgress(batch)
        assertEquals(0.5f, progress, 0.001f)
    }

    @Test
    fun noCountsFallsBackToBytes() {
        val noCounts = summary(transferred = 750, totalBytes = 1_000)
        assertEquals(0.75f, islandTransferProgress(noCounts), 0.001f)
        val unknown = summary()
        assertEquals(0f, islandTransferProgress(unknown), 0.001f)
    }

    @Test
    fun transferWordsAreReadableWordsNotArrows() {
        val words = islandTransferWords(
            summary(
                downloadingActive = 1,
                downloadingSpeed = 500_000,
                queued = 4
            )
        )
        assertTrue(words, words.contains("Up 2.5 MB/s"))
        assertTrue(words, words.contains("Down 500 KB/s"))
        assertTrue(words, words.contains("6 left"))
        assertFalse(words, words.contains("↑"))
        assertFalse(words, words.contains("↓"))
    }
}
