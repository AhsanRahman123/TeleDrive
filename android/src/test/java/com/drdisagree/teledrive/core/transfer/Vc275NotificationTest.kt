package com.drdisagree.teledrive.core.transfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc275 Note 12: LocalSend-shape notification, title carries essentials. */
class Vc275NotificationTest {

    @Test
    fun titleCarriesPercentSpeedAndEta() {
        val content = transferNotificationContent(
            uploading = true, downloading = false,
            currentName = "movie.mkv",
            doneBytes = 193_000_000L, totalBytes = 460_000_000L,
            speedBytesPerSecond = 8_400_000L,
            runningCount = 2, queuedCount = 1,
            doneCount = 3, totalCount = 12
        )
        assertTrue(content.title.contains("41%"))
        assertTrue(content.title.contains("/s"))
        assertTrue(content.title.contains("left"))
        assertTrue(content.text.contains("movie.mkv"))
        assertTrue(content.text.contains("3 of 12"))
        // Percent appears once in title, never duplicated in text/subText.
        assertFalse(content.text.contains("41%"))
        assertFalse(content.subText.contains("%"))
    }

    @Test
    fun finishingTitleHasNoSpeed() {
        val content = transferNotificationContent(
            uploading = true, downloading = false,
            currentName = "movie.mkv",
            doneBytes = 460_000_000L, totalBytes = 460_000_000L,
            speedBytesPerSecond = 0L,
            runningCount = 1, queuedCount = 0,
            doneCount = 0, totalCount = 1,
            finishing = true
        )
        assertTrue(content.title.contains("Finishing"))
        assertFalse(content.title.contains("/s"))
    }

    @Test
    fun waitingTitleHasNoFakeSpeed() {
        val content = transferNotificationContent(
            uploading = true, downloading = false,
            currentName = "movie.mkv",
            doneBytes = 0L, totalBytes = 460_000_000L,
            speedBytesPerSecond = 0L,
            runningCount = 1, queuedCount = 0,
            doneCount = 0, totalCount = 1,
            waitingReason = "waiting for Telegram"
        )
        assertTrue(content.title.contains("0%"))
        assertTrue(content.title.contains("waiting for Telegram"))
        assertFalse(content.title.contains("/s"))
    }

    @Test
    fun vc276Never100WhileBytesRemainAndStalledWords() {
        // Note 48: 1.5 of 2.8 GB is 53%, never 100; counts
        // 4 of 5; sustained speed labelled avg; stall named.
        val content = transferNotificationContent(
            uploading = true, downloading = false,
            currentName = "big.mp4",
            doneBytes = 1_500_000_000L,
            totalBytes = 2_800_000_000L,
            speedBytesPerSecond = 1_200_000L,
            runningCount = 1, queuedCount = 0,
            doneCount = 4, totalCount = 5,
            percentOverride = 53,
            etaSeconds = 1_080L,
            stalled = true
        )
        assertTrue(content.title.contains("53%"))
        assertTrue(content.title.contains("no movement"))
        assertTrue(content.title.contains("/s avg"))
        assertTrue(content.title.contains("left"))
        assertTrue(content.text.contains("4 of 5"))
        assertTrue(content.percent == 53)
    }
}
