package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 W8 (audio player UI redesign): pins for the redesign's pure
 * layout decisions — the audio controls band's section order, the
 * surface Repeat toggle's cycle over the existing repeat state, and
 * the stage artwork form with/without lyrics. Presentation only: every
 * behaviour behind these decisions is the pre-existing one.
 */
class AudioPlayerLayoutTest {

    @Test
    fun audioBandOrderIsSeekThenTransportThenSecondaryActions() {
        // The modern now-playing order (every reference player studied
        // for this round): the seek row sits directly with the transport
        // it belongs to, and the secondary-actions (chips) row is last —
        // farthest from the stage's lyrics region.
        assertEquals(
            listOf(
                AudioControlSection.SEEK,
                AudioControlSection.TRANSPORT,
                AudioControlSection.SECONDARY_ACTIONS
            ),
            audioControlSections()
        )
    }

    @Test
    fun repeatCycleWalksOffAllOneAndBackToOff() {
        assertEquals(PlayerRepeatMode.ALL, PlayerRepeatMode.OFF.next())
        assertEquals(PlayerRepeatMode.ONE, PlayerRepeatMode.ALL.next())
        assertEquals(PlayerRepeatMode.OFF, PlayerRepeatMode.ONE.next())
    }

    @Test
    fun repeatModeDerivesFromTheExistingState() {
        assertEquals(PlayerRepeatMode.OFF, playerRepeatMode(repeatAll = false, repeatOne = false))
        assertEquals(PlayerRepeatMode.ALL, playerRepeatMode(repeatAll = true, repeatOne = false))
        assertEquals(PlayerRepeatMode.ONE, playerRepeatMode(repeatAll = false, repeatOne = true))
        // Repeat-one is a player repeat mode and wins over the queue
        // wrap flag if both were ever set (the More sheet can set them
        // independently); the cycle then clears both on the way to OFF.
        assertEquals(PlayerRepeatMode.ONE, playerRepeatMode(repeatAll = true, repeatOne = true))
    }

    @Test
    fun artworkIsFullWithoutLyricsAndCompactWithLyrics() {
        assertEquals(260, audioArtworkSizeDp(hasLyrics = false))
        assertEquals(64, audioArtworkSizeDp(hasLyrics = true))
        assertFalse(audioArtworkCompact(hasLyrics = false))
        assertTrue(audioArtworkCompact(hasLyrics = true))
    }
}
