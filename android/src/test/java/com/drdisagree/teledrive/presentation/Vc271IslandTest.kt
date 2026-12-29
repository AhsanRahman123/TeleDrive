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
        queued: Int = 0,
        batchCompletedBytes: Long = 0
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
        runningCount = uploadingActive + downloadingActive,
        batchCompletedBytes = batchCompletedBytes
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
        // Guardian fix: completed batch bytes ride both sides.
        // 42 done totalling 4200 bytes, unfinished 500/1000:
        // (4200+500)/(4200+1000) = 90.4%, truthful batch share.
        val batch = summary(
            counts = TransferProgressCounts(
                uploading = TransferDirectionCounts(done = 42, left = 58)
            ),
            transferred = 500,
            totalBytes = 1_000,
            queued = 57,
            batchCompletedBytes = 4_200
        )
        assertEquals(
            4_700f / 5_200f, islandTransferProgress(batch), 0.001f
        )
    }

    @Test
    fun batchPercentNeverGoesBackwardsOnCompletion() {
        // Two 1000-byte files. A at 500, B queued: 500/2000=25%.
        // A completes (leaves unfinished), B at 0:
        // (1000+0)/(1000+1000)=50%. Old math fell to 0%.
        val before = summary(
            transferred = 500, totalBytes = 2_000, queued = 1
        )
        val after = summary(
            transferred = 0, totalBytes = 1_000, queued = 0,
            batchCompletedBytes = 1_000
        )
        val later = summary(
            transferred = 900, totalBytes = 1_000,
            batchCompletedBytes = 1_000
        )
        assertEquals(0.25f, islandTransferProgress(before), 0.001f)
        assertEquals(0.5f, islandTransferProgress(after), 0.001f)
        assertEquals(0.95f, islandTransferProgress(later), 0.001f)
        assertTrue(
            islandTransferProgress(after) >=
                islandTransferProgress(before)
        )
    }

    @Test
    fun pillTitleArtistSplit() {
        assertEquals(
            "Yellow" to "Coldplay",
            islandTitleArtist("Coldplay - Yellow.mp3")
        )
        assertEquals(
            "Plain Song" to null,
            islandTitleArtist("Plain Song.mp3")
        )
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
        // vc275: binary units everywhere, same as row/notification.
        // vc276: sustained speed labelled avg; pill words short
        // enough to read whole (Note 48 truncation), left count
        // rides in done/total or the expanded card.
        assertTrue(words, words.contains("Uploading 2.4 MB/s avg"))
        assertTrue(words, words.contains("Downloading 488.3 KB/s avg"))
        assertFalse(words, words.contains("↑"))
        assertFalse(words, words.contains("↓"))
    }

    @Test
    fun pillWordsFitWithCountsAtNetworkSpeed() {
        // vc276 visual gate: default pill must show speed and
        // counts whole, not "Uploading 9.9 MB/s av…" with the
        // 4/5 counts truncated away.
        val pill = islandTransferPillWords(
            summary(
                counts = TransferProgressCounts(
                    uploading = TransferDirectionCounts(
                        done = 4, left = 1
                    )
                ),
                uploadingSpeed = 10_400_000
            )
        )
        assertEquals("Up 9.9 MB/s avg · 4/5", pill)
    }
}
