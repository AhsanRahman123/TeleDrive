package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc200 Item 9: the audio stage's inline-lyrics decision — the region
 * exists only for a Found state (embedded or online), so a track with
 * no lyrics reserves no stage space and leaves no empty void.
 */
class StageLyricsTest {

    private val content = LyricsContent.fromText("[00:01.00]One\n[00:02.00]Two")!!

    @Test
    fun foundLyricsShowInTheStage() {
        val embedded = LyricsState.Found(content)
        assertTrue(stageShowsLyrics(embedded))
        assertEquals(content, stageLyricsContent(embedded))

        val online = LyricsState.Found(
            content,
            origin = LyricsOrigin.ONLINE,
            sourceLabel = "Lyrics from LRCLIB"
        )
        assertTrue(stageShowsLyrics(online))
        assertEquals(content, stageLyricsContent(online))
    }

    @Test
    fun everyNonFoundStateReservesNoStageSpace() {
        assertFalse(stageShowsLyrics(null))
        assertFalse(stageShowsLyrics(LyricsState.Idle))
        assertFalse(stageShowsLyrics(LyricsState.Loading))
        assertFalse(stageShowsLyrics(LyricsState.None))
        assertFalse(stageShowsLyrics(LyricsState.Unavailable))
        assertNull(stageLyricsContent(LyricsState.None))
    }
}
