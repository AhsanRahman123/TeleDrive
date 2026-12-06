package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 W2 (report 79 note 3): lyrics interaction pure logic —
 * (a) tap-to-seek mapping, (b) free-scroll suspension of auto-scroll
 * with an explicit return-to-current-line resume, (d) the persisted
 * show/hide visibility predicate for the stage region.
 *
 * Modelled on the reference-player pattern (Spotify-style take-control
 * scroll; Cantus/CueWee lyrics views): a genuine user scroll suspends
 * auto-scroll until the user explicitly returns to the current line
 * (or taps a line to seek, or the track changes); auto-scroll never
 * resumes on a timer and never fights the user's scroll.
 */
class LyricsInteractionTest {

    private val synced = LyricsContent.fromText(
        "[00:01.00]One\n[00:05.50]Two\n[00:12.00]Three"
    )!!
    private val unsynced = LyricsContent.fromText("One\nTwo\nThree")!!

    // (a) seek mapping -------------------------------------------------

    @Test
    fun tappingASyncedLineSeeksToItsOwnTimestamp() {
        assertEquals(1_000L, lyricSeekTargetMs(synced, 0))
        assertEquals(5_500L, lyricSeekTargetMs(synced, 1))
        assertEquals(12_000L, lyricSeekTargetMs(synced, 2))
    }

    @Test
    fun tappingAnUnsyncedLineNeverSeeks() {
        // Untimed lyrics carry no timestamps (Note 37 hard rule: timings
        // are never estimated), so a tap has no honest target.
        assertFalse(unsynced.synced)
        assertNull(lyricSeekTargetMs(unsynced, 0))
        assertNull(lyricSeekTargetMs(unsynced, 1))
    }

    @Test
    fun outOfRangeTapsNeverSeek() {
        assertNull(lyricSeekTargetMs(synced, -1))
        assertNull(lyricSeekTargetMs(synced, 3))
        assertNull(lyricSeekTargetMs(synced, Int.MAX_VALUE))
    }

    // (b) free-scroll suspension ---------------------------------------

    @Test
    fun autoScrollFollowsOnlyWhileNotSuspended() {
        val following = LyricsFollowState()
        assertTrue(lyricsShouldAutoScroll(following, synced = true, activeIndex = 1))
        val suspended = lyricsFollowOnUserScroll(following)
        assertFalse(lyricsShouldAutoScroll(suspended, synced = true, activeIndex = 1))
        // The active line moving on must NOT clear the suspension —
        // that is exactly the fight the field note reports.
        assertFalse(lyricsShouldAutoScroll(suspended, synced = true, activeIndex = 2))
    }

    @Test
    fun autoScrollNeedsSyncedLyricsAndAnActiveLine() {
        val following = LyricsFollowState()
        assertFalse(lyricsShouldAutoScroll(following, synced = false, activeIndex = 0))
        assertFalse(lyricsShouldAutoScroll(following, synced = true, activeIndex = -1))
    }

    @Test
    fun returnAffordanceShowsOnlyWhileSuspendedWithAnActiveLine() {
        val following = LyricsFollowState()
        assertFalse(lyricsShouldShowReturnToCurrentLine(following, synced = true, activeIndex = 1))
        val suspended = lyricsFollowOnUserScroll(following)
        assertTrue(lyricsShouldShowReturnToCurrentLine(suspended, synced = true, activeIndex = 1))
        assertFalse(lyricsShouldShowReturnToCurrentLine(suspended, synced = false, activeIndex = 1))
        assertFalse(lyricsShouldShowReturnToCurrentLine(suspended, synced = true, activeIndex = -1))
    }

    @Test
    fun explicitReturnResumesFollowing() {
        val suspended = lyricsFollowOnUserScroll(LyricsFollowState())
        val resumed = lyricsFollowOnReturnToCurrentLine(suspended)
        assertFalse(resumed.suspended)
        assertTrue(lyricsShouldAutoScroll(resumed, synced = true, activeIndex = 1))
        assertFalse(lyricsShouldShowReturnToCurrentLine(resumed, synced = true, activeIndex = 1))
    }

    @Test
    fun tappingALineToSeekAlsoResumesFollowing() {
        // After a seek the tapped line IS the current line, so following
        // resumes (the Cantus/CueWee tap-to-jump behaviour).
        val suspended = lyricsFollowOnUserScroll(LyricsFollowState())
        val afterSeek = lyricsFollowOnLineSeek(suspended)
        assertFalse(afterSeek.suspended)
    }

    // (c) vc212: unsynced interaction (scroll + selection, NO fake sync) --

    @Test
    fun unsyncedLyricsGetOneSelectableScrollableTextBlock() {
        val interaction = unsyncedLyricsInteraction(unsynced)
        assertTrue("unsynced lyrics must take the selectable path", interaction != null)
        // The whole song as ONE block, line-for-line, so selection can
        // span lines and Select-all covers every line.
        assertEquals("One\nTwo\nThree", interaction!!.selectableText)
        assertTrue("unsynced text must be freely scrollable", interaction.scrollable)
        assertTrue("unsynced text must be long-press selectable", interaction.selectable)
    }

    @Test
    fun unsyncedInteractionFabricatesNoTimestamps() {
        val interaction = unsyncedLyricsInteraction(unsynced)!!
        // No LRC tags or timings are invented for the selectable text,
        // and no unsynced line gains a seek target through this path.
        assertFalse(interaction.selectableText.contains("[00:"))
        unsynced.lines.forEachIndexed { index, line ->
            assertNull(line.timeMs)
            assertNull(lyricSeekTargetMs(unsynced, index))
        }
        assertEquals(
            unsynced.lines.map { it.text },
            interaction.selectableText.lines()
        )
    }

    @Test
    fun syncedLyricsNeverTakeTheUnsyncedSelectionPath() {
        // The synced rendering (highlight, auto-scroll, tap-a-line) is
        // protected ground: it must not be rerouted into the plain
        // selectable block, and its seek targets stay intact.
        assertNull(unsyncedLyricsInteraction(synced))
        assertEquals(1_000L, lyricSeekTargetMs(synced, 0))
    }

    // (d) visibility predicate ------------------------------------------

    @Test
    fun hiddenLyricsReserveNoStageSpace() {
        val found = LyricsState.Found(synced)
        assertTrue(stageShowsLyrics(found, lyricsVisible = true))
        assertEquals(synced, stageLyricsContent(found, lyricsVisible = true))
        assertFalse(stageShowsLyrics(found, lyricsVisible = false))
        assertNull(stageLyricsContent(found, lyricsVisible = false))
    }

    @Test
    fun visibilityDoesNotInventLyricsForNonFoundStates() {
        assertFalse(stageShowsLyrics(LyricsState.None, lyricsVisible = true))
        assertFalse(stageShowsLyrics(LyricsState.Loading, lyricsVisible = true))
        assertNull(stageLyricsContent(null, lyricsVisible = true))
    }
}
