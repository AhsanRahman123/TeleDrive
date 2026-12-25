package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265 player-UI slice failing checks (written before the fix, red on
 * vc263 41de678d): mini bar had no Next, no audio mini-bar switch, edge
 * arrows floated over audio lyrics, lyrics word sweep was binary with
 * SemiBold-only active line (re-wrap ghosting), queue had no current-row
 * identity contract, source picker had no honest badges / Aa scale.
 */
class PlayerUiVc265Test {

    @Test
    fun miniBarHasPreviousPlayNextCloseInOrder() {
        assertEquals(
            listOf(
                MiniControl.PREVIOUS,
                MiniControl.PLAY_PAUSE,
                MiniControl.NEXT,
                MiniControl.CLOSE
            ),
            miniBarControls()
        )
        // Full readable title: two lines, never one truncated line.
        assertEquals(2, MINI_TITLE_MAX_LINES)
        // Normal seek thumb: a round thumb, not a tall line crossing
        // above and below the track.
        assertTrue(miniSeekThumbIsNormal(widthDp = 20f, heightDp = 20f))
        assertFalse(miniSeekThumbIsNormal(widthDp = 4f, heightDp = 44f))
    }

    @Test
    fun twoSwitchesAreIndependentAllFourCombos() {
        // Audio parked: only the audio switch decides.
        assertEquals(
            ParkedSurface.MINI_BAR,
            parkedSurface(isAudio = true, videoFloatingOn = true, audioMiniBarOn = true)
        )
        assertEquals(
            ParkedSurface.MINI_BAR,
            parkedSurface(isAudio = true, videoFloatingOn = false, audioMiniBarOn = true)
        )
        assertEquals(
            ParkedSurface.HIDDEN_PLAYING,
            parkedSurface(isAudio = true, videoFloatingOn = true, audioMiniBarOn = false)
        )
        assertEquals(
            ParkedSurface.HIDDEN_PLAYING,
            parkedSurface(isAudio = true, videoFloatingOn = false, audioMiniBarOn = false)
        )
        // Video parked: floating window wins when on, whatever the
        // audio switch says; off falls to the bar, which the audio
        // switch can still hide.
        assertEquals(
            ParkedSurface.FLOATING_VIDEO,
            parkedSurface(isAudio = false, videoFloatingOn = true, audioMiniBarOn = true)
        )
        assertEquals(
            ParkedSurface.FLOATING_VIDEO,
            parkedSurface(isAudio = false, videoFloatingOn = true, audioMiniBarOn = false)
        )
        assertEquals(
            ParkedSurface.MINI_BAR,
            parkedSurface(isAudio = false, videoFloatingOn = false, audioMiniBarOn = true)
        )
        assertEquals(
            ParkedSurface.HIDDEN_PLAYING,
            parkedSurface(isAudio = false, videoFloatingOn = false, audioMiniBarOn = false)
        )
        // Hidden still plays and keeps an obvious return path
        // (notification / reopening the file); it is never stopped.
        assertTrue(parkedSurfaceKeepsPlaying(ParkedSurface.HIDDEN_PLAYING))
        assertTrue(parkedSurfaceHasReturnPath(ParkedSurface.HIDDEN_PLAYING))
    }

    @Test
    fun audioPagesNeverShowEdgeArrowsVideoUnchanged() {
        // Cover / lyrics / queue are all audio pages: no corner arrows.
        for (view in AltView.entries) {
            assertFalse(audioSideArrowsVisible(isAudioPage = true, controlsVisible = true))
            assertTrue(view.name.isNotEmpty())
        }
        assertFalse(audioSideArrowsVisible(isAudioPage = true, controlsVisible = false))
        // Video / other viewers keep their existing rule untouched.
        assertTrue(audioSideArrowsVisible(isAudioPage = false, controlsVisible = true))
        assertFalse(audioSideArrowsVisible(isAudioPage = false, controlsVisible = false))
        // In-zip audio entries likewise; video entries unchanged.
        assertFalse(archiveAudioSideArrowsVisible(isAudioEntry = true, controlsVisible = true))
        assertTrue(archiveAudioSideArrowsVisible(isAudioEntry = false, controlsVisible = true))
    }

    @Test
    fun swipeToChangePreservedBothDirectionsAllViews() {
        // Removing arrows must not remove swipe: horizontal pager swipe
        // stays enabled on every audio view, both directions.
        for (view in AltView.entries) {
            assertTrue(swipeToChangeEnabled(view, SwipeDirection.NEXT))
            assertTrue(swipeToChangeEnabled(view, SwipeDirection.PREVIOUS))
        }
        // No conflict: lyrics scrolling is vertical, seek dragging is
        // consumed by the seek bar; neither is a horizontal page swipe.
        // The production pager gate itself: audio pages swipe, both
        // routes (Files pager + in-zip overlay).
        assertTrue(
            pagerUserScrollEnabled(
                PreviewContent.StreamedMedia("f1", isAudio = true)
            )
        )
        assertTrue(
            archivePagerUserScrollEnabled(
                ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 0)
            )
        )
        assertFalse(gestureChangesSong(GestureKind.LYRICS_VERTICAL_SCROLL))
        assertFalse(gestureChangesSong(GestureKind.SEEK_DRAG))
        assertTrue(gestureChangesSong(GestureKind.HORIZONTAL_SWIPE))
    }

    @Test
    fun wordSweepIsPartialInsideTheWord() {
        // Word 1000..2000ms: half sung at 1500, none before, full after.
        assertEquals(0f, lyricWordSweepFraction(1000L, 2000L, 900L), 0.001f)
        assertEquals(0.5f, lyricWordSweepFraction(1000L, 2000L, 1500L), 0.001f)
        assertEquals(1f, lyricWordSweepFraction(1000L, 2000L, 2100L), 0.001f)
        // Degenerate timings never divide by zero or overshoot.
        assertEquals(1f, lyricWordSweepFraction(1000L, 1000L, 1000L), 0.001f)
        assertEquals(0f, lyricWordSweepFraction(1000L, 1000L, 999L), 0.001f)
    }

    @Test
    fun lyricsLineHeightInvariantAndStableKeys() {
        // Every line renders at the same weight, so becoming current
        // cannot re-wrap the line taller (the ghosting mechanism);
        // current is told apart by colour/alpha, past/future grey.
        assertEquals(
            lyricsLineFontWeight(isCurrent = true),
            lyricsLineFontWeight(isCurrent = false)
        )
        assertTrue(lyricsLineAlpha(isCurrent = true) > lyricsLineAlpha(isCurrent = false))
        // Stable identity across recompositions and position changes.
        assertEquals(
            lyricsLineKey(index = 3, timeMs = 42000L, text = "Dracula"),
            lyricsLineKey(index = 3, timeMs = 42000L, text = "Dracula")
        )
        assertFalse(
            lyricsLineKey(3, 42000L, "Dracula") ==
                lyricsLineKey(4, 42000L, "Dracula")
        )
        // Focus area ~37% of the viewport, scroll lead included.
        assertEquals(0.37f, LYRICS_FOCUS_FRACTION, 0.001f)
        assertEquals(-370, lyricsScrollOffsetPx(viewportHeightPx = 1000))
    }

    @Test
    fun aaTextScaleStepsLiveAndClamps() {
        assertEquals(1.0f, lyricsTextScaleStep(0.85f, +1), 0.001f)
        assertEquals(1.15f, lyricsTextScaleStep(1.0f, +1), 0.001f)
        assertEquals(0.85f, lyricsTextScaleStep(1.0f, -1), 0.001f)
        assertEquals(0.85f, lyricsTextScaleStep(0.85f, -1), 0.001f)
        assertEquals(
            LYRICS_TEXT_SCALES.last(),
            lyricsTextScaleStep(LYRICS_TEXT_SCALES.last(), +1),
            0.001f
        )
        assertEquals("100%", lyricsTextScaleLabel(1.0f))
        assertEquals("85%", lyricsTextScaleLabel(0.85f))
    }

    @Test
    fun sourceBadgesAreHonest() {
        assertEquals(
            LyricsSourceBadge.WORD_BY_WORD,
            lyricsBadge(synced = true, hasWordTimings = true, found = true)
        )
        assertEquals(
            LyricsSourceBadge.SYNCED,
            lyricsBadge(synced = true, hasWordTimings = false, found = true)
        )
        assertEquals(
            LyricsSourceBadge.PLAIN_TEXT,
            lyricsBadge(synced = false, hasWordTimings = false, found = true)
        )
        assertEquals(
            LyricsSourceBadge.NOT_FOUND,
            lyricsBadge(synced = false, hasWordTimings = false, found = false)
        )
        assertEquals("WORD BY WORD", lyricsBadgeLabel(LyricsSourceBadge.WORD_BY_WORD))
        assertEquals("SYNCED", lyricsBadgeLabel(LyricsSourceBadge.SYNCED))
        assertEquals("PLAIN TEXT", lyricsBadgeLabel(LyricsSourceBadge.PLAIN_TEXT))
        assertEquals("Not found", lyricsBadgeLabel(LyricsSourceBadge.NOT_FOUND))
    }

    @Test
    fun queueHighlightIdentityAndNowPlayingPill() {
        // Exactly one current row, and it is the header/art/lyrics song.
        assertTrue(queueRowIsCurrent(index = 3, currentIndex = 3))
        assertFalse(queueRowIsCurrent(index = 2, currentIndex = 3))
        assertTrue(
            queueIdentityMatches(
                queueCurrentIndex = 3,
                headerIndex = 3,
                artworkIndex = 3,
                lyricsIndex = 3
            )
        )
        assertFalse(
            queueIdentityMatches(
                queueCurrentIndex = 3,
                headerIndex = 4,
                artworkIndex = 3,
                lyricsIndex = 3
            )
        )
        // Pill appears only when the current row scrolled out of view.
        assertFalse(
            queueNowPlayingPillVisible(
                currentIndex = 3, firstVisibleIndex = 0, lastVisibleIndex = 9
            )
        )
        assertTrue(
            queueNowPlayingPillVisible(
                currentIndex = 3, firstVisibleIndex = 10, lastVisibleIndex = 19
            )
        )
        assertTrue(
            queueNowPlayingPillVisible(
                currentIndex = 30, firstVisibleIndex = 0, lastVisibleIndex = 9
            )
        )
        assertEquals(
            "Attention" to "Charlie Puth",
            queueRowTitleArtist("Charlie Puth - Attention.mp3")
        )
        assertEquals("Boss Bitch" to "", queueRowTitleArtist("Boss Bitch.m4a"))
        // Locked queue: row taps do not switch songs; unlocked they do.
        assertFalse(queueRowTapStartsSong(locked = true))
        assertTrue(queueRowTapStartsSong(locked = false))
    }

    @Test
    fun coverWashReadableInEveryTheme() {
        // Wash strength is bounded so text stays readable light, dark
        // and transparent; transparent keeps the least wash.
        for (dark in listOf(true, false)) {
            val alpha = coverWashAlpha(darkTheme = dark, transparentTheme = false)
            assertTrue(alpha in 0.15f..0.65f)
        }
        assertTrue(
            coverWashAlpha(darkTheme = false, transparentTheme = true) <=
                coverWashAlpha(darkTheme = false, transparentTheme = false)
        )
    }

    // ---- Metrolist expressive pieces on shared surfaces ----

    @Test
    fun miniCoverProgressRingFraction() {
        assertEquals(0f, miniProgressFraction(0L, 200_000L), 0.001f)
        assertEquals(0.25f, miniProgressFraction(50_000L, 200_000L), 0.001f)
        assertEquals(1f, miniProgressFraction(250_000L, 200_000L), 0.001f)
        // Unknown duration: empty ring, never a fake full one.
        assertEquals(0f, miniProgressFraction(50_000L, 0L), 0.001f)
        assertEquals(90f, miniProgressRingSweepDegrees(0.25f), 0.001f)
    }

    @Test
    fun giantPlayPillIsLabelled() {
        assertEquals("Play", playPillLabel(isPlaying = false))
        assertEquals("Pause", playPillLabel(isPlaying = true))
    }

    @Test
    fun queueFilterChipsKeepOriginalIndices() {
        // All: identity. Up next: after current. Played: before current.
        assertEquals(
            listOf(0, 1, 2, 3, 4),
            queueFilterIndices(itemCount = 5, currentIndex = 2, filter = QueueFilter.ALL)
        )
        assertEquals(
            listOf(3, 4),
            queueFilterIndices(itemCount = 5, currentIndex = 2, filter = QueueFilter.UP_NEXT)
        )
        assertEquals(
            listOf(0, 1),
            queueFilterIndices(itemCount = 5, currentIndex = 2, filter = QueueFilter.PLAYED)
        )
        // Edges: first song has no Played, last has no Up next.
        assertTrue(queueFilterIndices(5, 0, QueueFilter.PLAYED).isEmpty())
        assertTrue(queueFilterIndices(5, 4, QueueFilter.UP_NEXT).isEmpty())
        assertEquals("All", queueFilterLabel(QueueFilter.ALL))
        assertEquals("Up next", queueFilterLabel(QueueFilter.UP_NEXT))
        assertEquals("Played", queueFilterLabel(QueueFilter.PLAYED))
    }
}
