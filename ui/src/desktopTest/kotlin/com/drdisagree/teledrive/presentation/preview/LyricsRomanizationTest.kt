package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc215: the romanization decision layer — script detection on real
 * CJK lyric lines and the per-line reading assembly. The platform
 * transliteration itself (Android ICU) is injected; here a fake
 * stands in, and the real engine is pinned by the instrumented
 * LyricsRomanizerInstrumentedTest on the emulator.
 */
class LyricsRomanizationTest {

    // Real lines from his catalogue's songs.
    private val japaneseLine = "笑顔で虜にしていくみんな" // YOASOBI — Idol
    private val koreanLine = "보고 싶다 이렇게 말하니까 더 보고 싶다" // BTS — Spring Day
    private val chineseLine = "天青色等烟雨 而我在等你" // Jay Chou — 青花瓷
    private val englishLine = "Thought I found a way"

    @Test
    fun scriptDetectionOnRealLines() {
        assertEquals(LyricsScript.JAPANESE, lyricsScriptOf(japaneseLine))
        assertEquals(LyricsScript.KOREAN, lyricsScriptOf(koreanLine))
        assertEquals(LyricsScript.CHINESE, lyricsScriptOf(chineseLine))
        assertNull(lyricsScriptOf(englishLine))
        assertNull(lyricsScriptOf(""))
        // Kana anywhere makes the line Japanese even with kanji.
        assertEquals(LyricsScript.JAPANESE, lyricsScriptOf("君の笑顔"))
        // Latin + one CJK run still classifies by the CJK run.
        assertEquals(LyricsScript.KOREAN, lyricsScriptOf("I miss you 보고 싶다"))
    }

    private fun contentOf(vararg lines: String): LyricsContent =
        LyricsContent.fromText(
            lines.mapIndexed { i, text -> "[00:0$i.00]$text" }.joinToString("\n")
        )!!

    private val fakeTransliterator: (String, LyricsScript) -> String? = { text, script ->
        when (script) {
            LyricsScript.JAPANESE -> "egao de toriko ni shite iku minna"
            LyricsScript.KOREAN -> "bogo sipda ireoke malhanikka deo bogo sipda"
            LyricsScript.CHINESE -> "tian qing se deng yan yu er wo zai deng ni"
        }.takeIf { text.isNotBlank() }
    }

    @Test
    fun readingsAppearOnlyForEnabledLanguages() {
        val content = contentOf(japaneseLine, koreanLine, chineseLine, englishLine)
        val readings = lyricsRomanizations(content, setOf("ko"), fakeTransliterator)
        assertEquals(4, readings.size)
        assertNull(readings[0]) // Japanese not enabled
        assertEquals("bogo sipda ireoke malhanikka deo bogo sipda", readings[1])
        assertNull(readings[2]) // Chinese not enabled
        assertNull(readings[3]) // English never gets a reading
    }

    @Test
    fun allEnabledLanguagesGetReadings() {
        val content = contentOf(japaneseLine, koreanLine, chineseLine)
        val readings = lyricsRomanizations(content, setOf("zh", "ja", "ko"), fakeTransliterator)
        assertEquals("egao de toriko ni shite iku minna", readings[0])
        assertEquals("bogo sipda ireoke malhanikka deo bogo sipda", readings[1])
        assertEquals("tian qing se deng yan yu er wo zai deng ni", readings[2])
    }

    @Test
    fun noLanguagesEnabledMeansNoReadingsAndNoEngineCalls() {
        val content = contentOf(koreanLine)
        var calls = 0
        val readings = lyricsRomanizations(content, emptySet()) { _, _ -> calls++; "x" }
        assertEquals(listOf(null), readings)
        assertEquals(0, calls)
    }

    @Test
    fun anUnchangedReadingIsSuppressed() {
        // An engine that hands the line back untouched (it could not
        // read the script) must not print the same line twice.
        val content = contentOf(koreanLine)
        val readings = lyricsRomanizations(content, setOf("ko")) { text, _ -> text }
        assertEquals(listOf(null), readings)
    }

    @Test
    fun aNullReadingIsSuppressed() {
        val content = contentOf(chineseLine)
        val readings = lyricsRomanizations(content, setOf("zh")) { _, _ -> null }
        assertEquals(listOf(null), readings)
    }
}
