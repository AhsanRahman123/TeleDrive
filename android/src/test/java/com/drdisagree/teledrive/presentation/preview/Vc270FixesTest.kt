package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsCandidateScorer
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.OnlineLyricsCandidate
import com.drdisagree.teledrive.presentation.transfers.widgetChromeBottomDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc270 failing checks, written before the fixes (Pranto vc269 test
 * 2026-12-26): widgets ghost/flicker, YTM-RS + Metrolist synced-lyric
 * animated sweep and tap-line play missing, video mini shows a round
 * thumbnail instead of the playing video, audio mini has no (x) hide.
 */
class Vc270FixesTest {

    // ---- 1. Widgets: transient chrome must not move the widget ----

    @Test
    fun widgetChromeBottomIgnoresSnackbarAndKeyboard() {
        // vc260 stable pair cleared nav + mini + selection only. A
        // snackbar toast or the keyboard opening must never teleport
        // the bubble/strip (the vc269 ghost/flicker).
        assertEquals(88f, widgetChromeBottomDp(miniVisible = false, selectionLiftDp = 0f), 0.01f)
        assertEquals(88f + 112f, widgetChromeBottomDp(miniVisible = true, selectionLiftDp = 0f), 0.01f)
        assertEquals(88f + 64f, widgetChromeBottomDp(miniVisible = false, selectionLiftDp = 64f), 0.01f)
        assertEquals(
            88f + 112f + 64f,
            widgetChromeBottomDp(miniVisible = true, selectionLiftDp = 64f),
            0.01f
        )
    }

    // ---- 2/5. Animated sync sweep for line-synced lyrics ----

    @Test
    fun ytmRsLineSweepAnimatesAcrossLineInterval() {
        val line = LyricLine(10_000L, "summa lumma dooma lumma")
        // Before the line: untouched. Mid-line: half lit. At the next
        // line: fully lit. The fill must move every frame between.
        assertEquals(0f, ytmRsLineSweepFraction(line, 14_000L, 9_999L), 0.001f)
        assertEquals(0.25f, ytmRsLineSweepFraction(line, 14_000L, 11_000L), 0.001f)
        assertEquals(0.5f, ytmRsLineSweepFraction(line, 14_000L, 12_000L), 0.001f)
        assertEquals(1f, ytmRsLineSweepFraction(line, 14_000L, 14_000L), 0.001f)
        // Fast verse: 400ms lines still sweep, never jump whole.
        val fast = LyricLine(20_000L, "uh summa-lumma")
        val early = ytmRsLineSweepFraction(fast, 20_400L, 20_100L)
        val late = ytmRsLineSweepFraction(fast, 20_400L, 20_300L)
        assertTrue(early in 0.2f..0.3f)
        assertTrue(late in 0.7f..0.8f)
        // Last line (no next start): sung from its start, no divide-by-zero.
        assertEquals(1f, ytmRsLineSweepFraction(line, null, 10_000L), 0.001f)
        assertEquals(0f, ytmRsLineSweepFraction(LyricLine(null, "plain"), null, 10_000L), 0.001f)
    }

    @Test
    fun ytmRsLineSweepUsesWordTimingsWhenPresent() {
        val line = LyricLine(
            10_000L,
            "one two",
            words = listOf(
                LyricWord(10_000L, 11_000L, "one "),
                LyricWord(11_000L, 12_000L, "two")
            )
        )
        // Halfway through word one: a quarter of the characters lit.
        assertEquals(2f / 7f, ytmRsLineSweepFraction(line, 14_000L, 10_500L), 0.02f)
        assertEquals(1f, ytmRsLineSweepFraction(line, 14_000L, 12_000L), 0.001f)
    }

    @Test
    fun metrolistLineSweepAnimatesAcrossLineInterval() {
        val line = LyricLine(10_000L, "summa lumma dooma lumma")
        assertEquals(0f, metrolistLineSweepFraction(line, 14_000L, 9_999L), 0.001f)
        assertEquals(0.5f, metrolistLineSweepFraction(line, 14_000L, 12_000L), 0.001f)
        assertEquals(1f, metrolistLineSweepFraction(line, 14_000L, 14_000L), 0.001f)
    }

    // ---- Tap a lyric line: seek lands even before duration is known ----

    @Test
    fun seekClampWorksWithUnknownDuration() {
        assertEquals(28_000L, altSeekClampMs(28_000L, durationMs = 0L))
        assertEquals(0L, altSeekClampMs(-5L, durationMs = 0L))
        assertEquals(60_000L, altSeekClampMs(90_000L, durationMs = 60_000L))
        assertEquals(28_000L, altSeekClampMs(28_000L, durationMs = 60_000L))
    }

    // ---- Source choice prefers word-timed (animated) sync ----

    @Test
    fun wordTimedCandidateOutranksLineOnlyTwin() {
        val query = LyricsQuery("Song", "Artist", 180)
        val lineOnly = OnlineLyricsCandidate(
            trackName = "Song",
            artistName = "Artist",
            durationSeconds = 180.0,
            plainLyrics = "one two\nthree four",
            syncedLyrics = "[00:10.00]one two\n[00:14.00]three four"
        )
        val wordTimed = OnlineLyricsCandidate(
            trackName = "Song",
            artistName = "Artist",
            durationSeconds = 180.0,
            plainLyrics = "one two\nthree four",
            syncedLyrics = "[00:10.00]<00:10.00>one <00:11.00>two\n" +
                "[00:14.00]<00:14.00>three <00:15.00>four"
        )
        val ranked = LyricsCandidateScorer.rank(listOf(lineOnly, wordTimed), query)
        assertTrue(ranked.first().content!!.lines.any { it.words != null })
    }

    // ---- 4. Audio mini (x) hide: playback continues, way back ----

    @Test
    fun miniBarHideKeepsParkedPlaybackAndShowsAgain() {
        val controller = BackgroundPlaybackController()
        var released = false
        var playing = true
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "song-1",
                title = "Song.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { playing },
                play = { playing = true },
                pause = { playing = false },
                release = { released = true }
            )
        )
        assertFalse(controller.miniBarHidden)
        controller.hideMiniBar()
        assertTrue(controller.miniBarHidden)
        // Hide is not stop: the parked player is untouched.
        assertTrue(controller.parked != null)
        assertFalse(released)
        assertTrue(playing)
        controller.showMiniBar()
        assertFalse(controller.miniBarHidden)
        // A new park (next song / re-park) starts visible again.
        controller.hideMiniBar()
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "song-2",
                title = "Next.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { true },
                play = { },
                pause = { },
                release = { }
            )
        )
        assertFalse(controller.miniBarHidden)
        // Stop clears the hidden state too.
        controller.hideMiniBar()
        controller.stopParked()
        assertFalse(controller.miniBarHidden)
        assertTrue(controller.parked == null)
    }

    @Test
    fun fileCountLabelMatchesExactFormat() {
        // Pranto 2026-12-26 example, exact: "1/168 Tina Kitsune".
        assertEquals("1/168 Tina Kitsune", fileCountLabel(0, 168, "Tina Kitsune"))
        assertEquals("3/42 Album", fileCountLabel(2, 42, "Album"))
        assertEquals("42/42 Album", fileCountLabel(41, 42, "Album"))
        assertEquals("1/1 Album", fileCountLabel(0, 1, "Album"))
        // No folder name on the route: count alone, no dangling space.
        assertEquals("3/42", fileCountLabel(2, 42, ""))
        assertEquals("3/42", fileCountLabel(2, 42, "  "))
        // No sequence: no count invented.
        assertNull(fileCountLabel(0, 0, "Album"))
        assertNull(fileCountLabel(0, -1, "Album"))
        // Stale index after a filter shrink clamps, never "9/4".
        assertEquals("4/4 Album", fileCountLabel(8, 4, "Album"))
        assertEquals("1/4 Album", fileCountLabel(-2, 4, "Album"))
    }

    @Test
    fun sharedLyricsSweepAnimatesLineSyncedLines() {
        // Stock/Limusic/Expressive/Immersive/Arc share LyricsLines.
        val layouts = buildLyricLineLayouts(
            listOf(
                LyricLine(10_000L, "0123456789"),
                LyricLine(14_000L, "next line here")
            )
        )
        assertEquals(0f, lyricSweepCharPosition(layouts[0], 9_000L), 0.01f)
        assertEquals(2.5f, lyricSweepCharPosition(layouts[0], 11_000L), 0.01f)
        assertEquals(5f, lyricSweepCharPosition(layouts[0], 12_000L), 0.01f)
        assertEquals(10f, lyricSweepCharPosition(layouts[0], 14_000L), 0.01f)
        // Last line fills fully from its start.
        assertEquals(
            layouts[1].text.length.toFloat(),
            lyricSweepCharPosition(layouts[1], 14_000L), 0.01f
        )
    }
}
