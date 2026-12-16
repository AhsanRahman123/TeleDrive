package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** vc240 items 4+5: parked play after ended, archive entry identity. */
class Vc240PlaybackIdentityTest {
    @Test
    fun `same name in different archives or indices never collides`() {
        assertNotEquals(
            archiveEntryPlaybackId("archive-1", 3, "song.mp3"),
            archiveEntryPlaybackId("archive-2", 3, "song.mp3")
        )
        assertNotEquals(
            archiveEntryPlaybackId("archive-1", 3, "song.mp3"),
            archiveEntryPlaybackId("archive-1", 4, "song.mp3")
        )
        assertEquals(
            archiveEntryPlaybackId("archive-1", 3, "song.mp3"),
            archiveEntryPlaybackId("archive-1", 3, "renamed.mp3")
        )
    }

    @Test
    fun `parked play seeks to zero only when ended`() {
        assertEquals(ParkedPlayAction.SEEK_ZERO_AND_PLAY, parkedPlayAction(ended = true))
        assertEquals(ParkedPlayAction.PLAY, parkedPlayAction(ended = false))
    }

    @Test
    fun `queue sheet starts at current index clamped`() {
        assertEquals(0, queueSheetInitialIndex(currentIndex = -1, itemCount = 10))
        assertEquals(7, queueSheetInitialIndex(currentIndex = 7, itemCount = 10))
        assertEquals(9, queueSheetInitialIndex(currentIndex = 99, itemCount = 10))
        assertEquals(0, queueSheetInitialIndex(currentIndex = 3, itemCount = 0))
    }
}
