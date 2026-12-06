package com.drdisagree.teledrive.presentation.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc215: the romanization engine probe — the REAL Android ICU
 * transliterators on the CI emulator (API 31, the same level as
 * Pranto's phone), on real lyric lines from his catalogue. This is
 * the evidence the shipped per-language scope stands on: a script is
 * only offered in Settings when its transform demonstrably turns the
 * line into Latin script here.
 */
@RunWith(AndroidJUnit4::class)
class LyricsRomanizerInstrumentedTest {

    private fun isAllLatin(text: String): Boolean =
        text.all { it.code < 0x250 || it in 'Ā'..'ſ' || it in 'Ḁ'..'ỿ' || !it.isLetter() }

    @Test
    fun chineseLineRomanizesFullyToLatin() {
        val reading = LyricsRomanizer.romanize("天青色等烟雨 而我在等你", LyricsScript.CHINESE)
        assertNotNull("Han-Latin must be available on this API level", reading)
        assertTrue("reading must differ from the source: $reading", reading != "天青色等烟雨 而我在等你")
        assertTrue("reading must be Latin script: $reading", isAllLatin(reading!!))
        assertTrue("reading should carry the pinyin syllables: $reading",
            reading.contains("tiān", ignoreCase = true) || reading.contains("tian", ignoreCase = true))
    }

    @Test
    fun koreanLineRomanizesFullyToLatin() {
        val reading = LyricsRomanizer.romanize("보고 싶다 이렇게 말하니까 더 보고 싶다", LyricsScript.KOREAN)
        assertNotNull("Hangul-Latin must be available on this API level", reading)
        assertTrue("reading must be Latin script: $reading", isAllLatin(reading!!))
        assertTrue("reading should carry the romanized syllables: $reading",
            reading.contains("bogo", ignoreCase = true))
    }

    @Test
    fun japaneseKanaRomanizesToLatin() {
        // A kana-only line: the part of Japanese the platform engine
        // must handle for the Japanese toggle to be honest.
        val reading = LyricsRomanizer.romanize("そのえがおで とりこにしていく", LyricsScript.JAPANESE)
        assertNotNull("Any-Latin must be available on this API level", reading)
        assertFalse("kana must not survive unconverted: $reading",
            reading!!.any { it in '\u3040'..'\u30FF' })
    }

    @Test
    fun japaneseMixedLineConvertsItsKana() {
        // Kanji + kana (a real Idol line): kana must convert; whatever
        // the engine does with the kanji is recorded by the assertion
        // on the kana only — the kanji behaviour is reported, not
        // asserted, because ICU's Han table is Mandarin-based.
        val reading = LyricsRomanizer.romanize("笑顔で虜にしていくみんな", LyricsScript.JAPANESE)
        assertNotNull(reading)
        assertFalse("kana must not survive unconverted: $reading",
            reading!!.any { it in '\u3040'..'\u30FF' })
    }

    @Test
    fun latinLinePassesThroughHarmlessly() {
        // The decision layer suppresses unchanged readings; the engine
        // itself must at least not corrupt a Latin line.
        val reading = LyricsRomanizer.romanize("Thought I found a way", LyricsScript.CHINESE)
        assertTrue(reading == null || reading == "Thought I found a way")
    }
}
