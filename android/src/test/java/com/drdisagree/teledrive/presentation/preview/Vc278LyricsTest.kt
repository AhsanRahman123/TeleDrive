package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc278 LYRICS slice red tests (Notes 19,20,21,43,52,67,78), written
 * before the fix on base e7978c7a: only Metrolist had the glyph-mask
 * line animation on a frame clock (line-synced songs in every other
 * style updated at 100-250ms poll rate and jumped), M3 Expressive's
 * lyrics card shared the flexible height equally with the artwork so
 * it was squeezed blank/clipped, there was no lyrics size/weight/font
 * settings section, shuffle/repeat lived only in a per-screen session,
 * audio track changes slid the pager over a white Opening page, the
 * alt sleep sheet's custom row was unreachable (no scroll/IME inset),
 * and island/notification metadata was the raw filename.
 */
class Vc278LyricsTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File(path),
            File("android/$path"),
            File("../$path")
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("missing source $path from ${File(".").absolutePath}")
    }

    private fun preview(name: String): String = source(
        "src/main/java/com/drdisagree/teledrive/presentation/preview/$name"
    )

    // ---- Note 52/43: Metrolist animation in EVERY style -------------

    @Test
    fun everyPlayerStyleUsesMetrolistGlyphMaskAnimation() {
        val styles = listOf(
            PlayerStyle.STOCK,
            PlayerStyle.CLASSIC,
            PlayerStyle.M3_EXPRESSIVE,
            PlayerStyle.IMMERSIVE,
            PlayerStyle.ARC,
            PlayerStyle.YTM_RS,
            PlayerStyle.METROLIST
        )
        styles.forEach { style ->
            assertEquals(
                "style $style",
                LyricsAnimationKind.METROLIST_GLYPH_MASK,
                lyricsAnimationForStyle(style)
            )
        }
    }

    @Test
    fun sharedLyricsLinesRunFrameClockGlyphMaskNotPollSweep() {
        val controls = preview("PlayerControls.kt")
        // The one shared synced-lyrics surface (stock sheet + Classic /
        // M3 / Immersive / Arc through AltLyricsBody) must drive the
        // Metrolist clock + glyph mask, not the old poll-rate sweep.
        assertTrue(controls.contains("MetrolistLyricsClock"))
        assertTrue(controls.contains("MetrolistGlyphMaskLine"))
        assertTrue(controls.contains("withFrameMillis"))
    }

    @Test
    fun ytmRsLyricsUseGlyphMaskWithoutScaleJump() {
        val ytm = preview("AltPlayerYtmRs.kt")
        assertTrue(ytm.contains("MetrolistGlyphMaskLine"))
        // The 0.95 line-scale animation re-wrapped/jumped lines.
        assertFalse(ytm.contains("ytmRsLineScale"))
    }

    @Test
    fun metrolistKeepsItsOwnClockInputs() {
        // Locked sync: Metrolist feeds the shared lines the same poll
        // truth + speed it always did; no timing constants change.
        val metro = preview("AltPlayerMetrolist.kt")
        assertTrue(metro.contains("state.lyricsPositionMs"))
        val logic = preview("MetrolistPlayerLogic.kt")
        assertTrue(logic.contains("SNAP_MS = 250L"))
        assertTrue(logic.contains("EXTRAPOLATION_CAP_MS = 250L"))
    }

    // ---- Note 52: M3 Expressive lyrics visible/scrollable -----------

    @Test
    fun expressiveLyricsCardGetsRealHeightWhenOpen() {
        // At phone height with the card open the artwork must shrink
        // so the lyrics region keeps a scrollable majority.
        assertTrue(expressiveArtworkHeightDp(800, cardOpen = true)!! <= 200)
        assertTrue(expressiveArtworkHeightDp(640, cardOpen = true)!! <= 160)
        // Closed card: artwork keeps its flexible region (null = flex).
        assertEquals(null, expressiveArtworkHeightDp(800, cardOpen = false))
        val expressive = preview("AltPlayerExpressive.kt")
        assertTrue(expressive.contains("expressiveArtworkHeightDp"))
        assertTrue(expressive.contains("expressive-lyrics-card"))
    }

    // ---- Note 52: lyrics settings (size/weight/font/sources) --------

    @Test
    fun lyricsWeightAndFontChoicesSanitize() {
        assertEquals(
            listOf("Normal", "Medium", "SemiBold", "Bold"),
            LYRICS_FONT_WEIGHT_CHOICES
        )
        assertEquals(600, lyricsFontWeightValue("SemiBold"))
        assertEquals(600, lyricsFontWeightValue("garbage")) // unknown falls back to SemiBold default
        assertEquals(
            listOf("Sans", "Serif", "Mono", "Cursive"),
            LYRICS_FONT_FAMILY_CHOICES
        )
        assertEquals("Serif", sanitizeLyricsFontFamily("Serif"))
        assertEquals("Sans", sanitizeLyricsFontFamily("Comic Sans MS"))
    }

    @Test
    fun lyricsSettingsSectionExistsWithSizeWeightFontSources() {
        val settings = source(
            "../ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/" +
                "presentation/settings/SettingsSectionScreen.kt"
        )
        assertTrue(settings.contains("Lyrics appearance"))
        assertTrue(settings.contains("lyricsFontWeight"))
        assertTrue(settings.contains("lyricsFontFamily"))
        assertTrue(settings.contains("lyricsTextScale"))
        // Sources control stays in the same Playback section.
        assertTrue(settings.contains("settings_lyrics_sources"))
    }

    // ---- Note 19: no white Opening flash / stale metadata -----------

    @Test
    fun audioLoadingNeverShowsWhiteOpeningPage() {
        val screen = preview("PreviewScreen.kt")
        assertTrue(screen.contains("FileCategory.AUDIO"))
        assertTrue(
            screen.contains("audioLoadingBackdrop") ||
                screen.contains("AUDIO_LOADING")
        )
    }

    @Test
    fun audioAdvanceSyncsPagerInPlaceWithoutSlide() {
        val advance = preview("BackgroundAdvance.kt")
        assertTrue(advance.contains("advancePagerAnimate"))
        assertFalse(advancePagerAnimate(isAudio = true))
        assertTrue(advancePagerAnimate(isAudio = false))
    }

    @Test
    fun trackDisplayMetadataPrefersTagsOverFilename() {
        assertEquals(
            "Real Title" to "Real Artist",
            resolveTrackDisplay("Real Title", "Real Artist", "file.mp3")
        )
        assertEquals(
            "Song Name" to "The Artist",
            resolveTrackDisplay(null, null, "The Artist - Song Name.opus")
        )
        assertEquals(
            "plain name" to "",
            resolveTrackDisplay("", "  ", "plain name.flac")
        )
        // A title tag with no artist tag still splits a raw pair.
        assertEquals(
            "Song" to "Artist",
            resolveTrackDisplay("Artist - Song", null, "x.mp3")
        )
    }

    // ---- Note 20: shuffle/repeat persist, queue truth ---------------

    @Test
    fun shuffleRepeatPersistThroughPreferences() {
        val prefs = source(
            "../shared/src/commonMain/kotlin/com/drdisagree/teledrive/" +
                "domain/model/UserPreferences.kt"
        )
        assertTrue(prefs.contains("playbackShuffle"))
        assertTrue(prefs.contains("playbackRepeatAll"))
        val session = preview("PlayerSession.kt")
        assertTrue(session.contains("onPlaybackModesChanged"))
    }

    @Test
    fun queueCurrentRowIsAdvanceTruthNotPageGuess() {
        assertEquals(3, queueCurrentIndexTruth(pageIndex = 2, advanceIndex = 3))
        assertEquals(2, queueCurrentIndexTruth(pageIndex = 2, advanceIndex = -1))
        assertEquals(0, queueCurrentIndexTruth(pageIndex = 0, advanceIndex = 0))
    }

    // ---- Note 67: sleep custom duration reachable audio+video -------

    @Test
    fun altSleepSheetCustomRowIsReachable() {
        val common = preview("AltPlayerCommon.kt")
        val sheet = common.substringAfter("fun AltSleepTimerSheet")
            .substringBefore("fun AltSpeedSheet")
        assertTrue(sheet.contains("verticalScroll"))
        assertTrue(sheet.contains("imePadding"))
        assertTrue(sheet.contains("sleep-custom-minutes"))
        // Stock (audio+video) and Arc sheets already carry custom;
        // they must keep it.
        assertTrue(preview("PlayerControls.kt").contains("Custom minutes"))
        assertTrue(preview("ArcPlayerSheets.kt").contains("Custom minutes"))
    }

    @Test
    fun sleepCustomParseBounds() {
        assertEquals(7, parseSleepTimerMinutes("7"))
        assertEquals(null, parseSleepTimerMinutes("0"))
        assertEquals(null, parseSleepTimerMinutes("1441"))
        assertEquals(1440, parseSleepTimerMinutes("1440"))
    }

    // ---- Note 78: metadata title/artist everywhere ------------------

    @Test
    fun parkedAndActiveCarryDisplayMetadataSeam() {
        val bg = preview("BackgroundPlayback.kt")
        assertTrue(bg.contains("displayTitle"))
        assertTrue(bg.contains("displayArtist"))
        val advance = preview("BackgroundAdvance.kt")
        assertTrue(advance.contains("resolveTrackDisplay"))
    }
}
