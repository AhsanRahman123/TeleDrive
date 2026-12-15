package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc219: the pure policy behind "player styles everywhere" in the
 * in-zip overlay. [archiveEntryUsesAltPlayer] is the ONE decision the
 * overlay's player branch and its header suppression both read, so
 * they can never disagree; the step/queue helpers restate the Files
 * pager's own queue rules (PreviewScreen's onPreviousFile /
 * onNextFile / onPlaybackFinished over pager indices) for the
 * overlay's onPageSelected path. The composable half — the real
 * overlay rendering the shell — is pinned by ArchiveAltPlayerRouteTest
 * on the emulator.
 */
class ArchiveAltPlayerPolicyTest {

    private val audio = ArchiveEntryPreview.Audio(
        name = "song.mp3", path = "/tmp/song.mp3", entryIndex = 1
    )
    private val image = ArchiveEntryPreview.Image(
        name = "cover.jpg", path = "/tmp/cover.jpg", entryIndex = 0
    )
    private val video = ArchiveEntryPreview.Video(
        name = "clip.mp4", path = "/tmp/clip.mp4", entryIndex = 2
    )
    private val text = ArchiveEntryPreview.Text(
        name = "notes.txt", text = "hi", entryIndex = 3
    )
    private val pdf = ArchiveEntryPreview.Pdf(
        name = "book.pdf", path = "/tmp/book.pdf", entryIndex = 4
    )

    // ---- The branch decision: audio + alternate style, nothing else ----

    @Test
    fun `audio entries use the alt player under every alternate style`() {
        assertTrue(archiveEntryUsesAltPlayer(audio, PlayerStyle.CLASSIC))
        assertTrue(archiveEntryUsesAltPlayer(audio, PlayerStyle.M3_EXPRESSIVE))
        assertTrue(archiveEntryUsesAltPlayer(audio, PlayerStyle.IMMERSIVE))
    }

    @Test
    fun `audio entries keep the stock player when no style is picked`() {
        assertFalse(archiveEntryUsesAltPlayer(audio, PlayerStyle.STOCK))
        assertFalse(archiveEntryUsesAltPlayer(audio, ""))
        assertFalse(archiveEntryUsesAltPlayer(audio, "not-a-style"))
    }

    @Test
    fun `no other entry type ever takes the alt player`() {
        for (style in listOf(PlayerStyle.CLASSIC, PlayerStyle.M3_EXPRESSIVE, PlayerStyle.IMMERSIVE)) {
            assertFalse(archiveEntryUsesAltPlayer(image, style))
            assertFalse(archiveEntryUsesAltPlayer(video, style))
            assertFalse(archiveEntryUsesAltPlayer(text, style))
            assertFalse(archiveEntryUsesAltPlayer(pdf, style))
        }
    }

    // ---- Previous / next over the overlay sequence (Files pager rules) ----

    @Test
    fun `previous steps one entry back and stops at the first entry`() {
        assertEquals(1, archivePlayerPreviousTarget(2, 4, repeatAll = false))
        assertEquals(0, archivePlayerPreviousTarget(1, 4, repeatAll = false))
        assertNull(archivePlayerPreviousTarget(0, 4, repeatAll = false))
    }

    @Test
    fun `previous wraps to the last entry only under repeat all`() {
        assertEquals(3, archivePlayerPreviousTarget(0, 4, repeatAll = true))
        assertNull(archivePlayerPreviousTarget(0, 1, repeatAll = false))
        // vc238 item 12: a single entry has no previous FILE target
        // even under repeat-all — Previous restarts it in place
        // (null target = restart branch), never reloads itself.
        assertNull(archivePlayerPreviousTarget(0, 1, repeatAll = true))
    }

    @Test
    fun `next steps one entry forward and stops at the last entry`() {
        assertEquals(1, archivePlayerNextTarget(0, 4, repeatAll = false))
        assertEquals(3, archivePlayerNextTarget(2, 4, repeatAll = false))
        assertNull(archivePlayerNextTarget(3, 4, repeatAll = false))
    }

    @Test
    fun `next wraps to the first entry only under repeat all`() {
        assertEquals(0, archivePlayerNextTarget(3, 4, repeatAll = true))
        assertNull(archivePlayerNextTarget(0, 0, repeatAll = true))
    }

    // ---- Shuffle: the draw never lands on the current entry ----

    @Test
    fun `shuffle shifts draws at or after the current entry up by one`() {
        // Position 2 of 5: draws 0..3 map to 0,1,3,4 — never 2.
        assertEquals(0, archivePlayerShuffleTarget(2, 5, candidate = 0))
        assertEquals(1, archivePlayerShuffleTarget(2, 5, candidate = 1))
        assertEquals(3, archivePlayerShuffleTarget(2, 5, candidate = 2))
        assertEquals(4, archivePlayerShuffleTarget(2, 5, candidate = 3))
    }

    @Test
    fun `shuffle is a no-op for a single entry`() {
        assertNull(archivePlayerShuffleTarget(0, 1, candidate = 0))
        assertNull(archivePlayerShuffleTarget(0, 0, candidate = 0))
    }

    // ---- Queue labels: pager order over the listing, gaps drop out ----

    @Test
    fun `queue items follow the pager sequence over the listing`() {
        val listing = listOf("a.mp3", "b.txt", "c.mp3", "d.mp3")
        assertEquals(
            listOf("a.mp3", "c.mp3", "d.mp3"),
            archiveQueueItems(listing, listOf(0, 2, 3))
        )
        assertEquals(listing, archiveQueueItems(listing, listOf(0, 1, 2, 3)))
        assertEquals(emptyList<String>(), archiveQueueItems(listing, emptyList()))
    }

    @Test
    fun `queue items drop out-of-range indices instead of throwing`() {
        val listing = listOf("a.mp3", "c.mp3")
        assertEquals(
            listOf("a.mp3", "c.mp3"),
            archiveQueueItems(listing, listOf(0, 7, 1))
        )
        assertEquals(emptyList<String>(), archiveQueueItems(emptyList(), listOf(0)))
    }
}
