package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc273 never-repeat rows for vc272 points 15 + 18.
 *
 * Point 15 exact sequence: Gallery video (item in a 7,746 queue) ->
 * full player -> back -> island pill -> expanded card -> title tap
 * -> app died. The return route carried all 7,746 ids joined into
 * the navigation arguments. These tests pin: the route stays tiny,
 * the exact queue resolves back, the same item is the target, and a
 * lost memory fails closed instead of walking everything.
 */
class Vc273MediaReturnTest {

    @Test
    fun `huge gallery queue return route stays tiny and resolves exact queue`() {
        val ids = (1..7_746).map { "file-id-$it-0123456789abcdef" }
        PreviewQueueMemory.remember(ids)
        val route = PreviewQueueMemory.recall(ids[4_321])!!
            .routeFor(ids[4_321])
        // The crash payload: route argument must never again carry
        // the joined queue (was several hundred KB).
        assertTrue(
            "route ordered ids too large: ${route.orderedFileIds?.length}",
            (route.orderedFileIds?.length ?: 0) <= MAX_ROUTE_ORDERED_IDS_CHARS
        )
        assertEquals(ids[4_321], route.fileId)
        val resolved = resolveRouteOrderedIds(route.orderedFileIds)
        assertEquals(ids, resolved)
        // Same item, same position in the same list.
        assertEquals(4_321, resolved!!.indexOf(route.fileId))
        PreviewQueueMemory.clear()
    }

    @Test
    fun `marker with lost memory fails closed, never everything`() {
        PreviewQueueMemory.clear()
        assertNull(resolveRouteOrderedIds(QUEUE_MEMORY_MARKER))
    }

    @Test
    fun `small queue still rides inline unchanged`() {
        val route = PreviewSequence(
            orderedFileIds = listOf("vid1", "vid2")
        ).routeFor("vid2")
        assertEquals("vid1\nvid2", route.orderedFileIds)
        assertEquals(
            listOf("vid1", "vid2"),
            resolveRouteOrderedIds(route.orderedFileIds)
        )
    }

    @Test
    fun `repeated return taps build the same tiny route`() {
        val ids = (1..7_746).map { "id-$it" }
        PreviewQueueMemory.remember(ids)
        repeat(5) {
            val route = PreviewQueueMemory.recall(ids[100])!!
                .routeFor(ids[100])
            assertEquals(ids[100], route.fileId)
            assertTrue(
                (route.orderedFileIds?.length ?: 0) <=
                    MAX_ROUTE_ORDERED_IDS_CHARS
            )
        }
        PreviewQueueMemory.clear()
    }

    // ---- point 18: labels + skip heuristic ----

    @Test
    fun `sync kind label is word line or plain`() {
        val word = LyricsContent(
            lines = listOf(
                LyricLine(
                    1_000L, "hello world",
                    words = listOf(LyricWord(1_000L, 1_400L, "hello"))
                )
            ),
            synced = true
        )
        val line = LyricsContent(
            lines = listOf(LyricLine(1_000L, "hello")), synced = true
        )
        val plain = LyricsContent(
            lines = listOf(LyricLine(null, "hello")), synced = false
        )
        assertEquals("Word-synced", lyricsSyncKindLabel(word))
        assertEquals("Line-synced", lyricsSyncKindLabel(line))
        assertEquals("Plain text", lyricsSyncKindLabel(plain))
    }

    @Test
    fun `voice messages and instrumentals skip the lyrics attempt`() {
        assertFalse(
            lyricsAttemptWorthwhile("Voice message.ogg", 42_000L, "audio/ogg")
        )
        assertFalse(
            lyricsAttemptWorthwhile("AUD-20261227-WA0001.opus", 30_000L)
        )
        assertFalse(
            lyricsAttemptWorthwhile("Piano instrumental.mp3", 180_000L)
        )
        assertFalse(lyricsAttemptWorthwhile("123456.ogg", 20_000L, "audio/opus"))
    }

    @Test
    fun `real songs always attempt lyrics`() {
        assertTrue(
            lyricsAttemptWorthwhile(
                "Evanescence - Bring Me To Life.mp3", 237_000L, "audio/mpeg"
            )
        )
        assertTrue(lyricsAttemptWorthwhile("DRIP.m4a", 180_000L, "audio/mp4"))
        // A short real-titled interlude still attempts.
        assertTrue(lyricsAttemptWorthwhile("Intro.mp3", 45_000L, "audio/mpeg"))
    }

    @Test
    fun `tap a line seek target is the line timestamp exactly`() {
        val content = LyricsContent.fromText(
            "[00:01.00]One\n[00:05.50]Two\n[01:12.00]Three"
        )!!
        assertEquals(5_500L, lyricSeekTargetMs(content, 1))
        assertEquals(72_000L, lyricSeekTargetMs(content, 2))
        // Seeking resumes following so the view lands on that line.
        val suspended = lyricsFollowOnUserScroll(LyricsFollowState())
        assertFalse(lyricsFollowOnLineSeek(suspended).suspended)
    }
}
