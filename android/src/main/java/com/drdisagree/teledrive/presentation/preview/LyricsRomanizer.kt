package com.drdisagree.teledrive.presentation.preview

import android.icu.text.Transliterator

/**
 * vc215: the platform romanization engine behind the lyrics sheet's
 * Latin-script readings — Android's bundled ICU transliterators
 * (android.icu, API 24+; the app's minSdk is 26). One cached
 * [Transliterator] per script; any failure (missing rules on a given
 * build, an exception mid-transform) returns null and the line simply
 * shows no reading — a wrong or half-broken reading is never shown.
 *
 * Transform ids:
 * - Chinese: "Han-Latin" — ICU's Han reading (Mandarin pinyin with
 *   tone marks).
 * - Korean: "Hangul-Latin" — Revised-Romanization-style output.
 * - Japanese: "Any-Latin" — ICU routes the line through its Japanese
 *   transforms (kana → Hepburn-style Latin; kanji through the Han
 *   reading). Kanji readings can therefore follow the Mandarin-based
 *   Han table rather than a Japanese dictionary reading — the known
 *   limit of the platform engine, stated in the round report; kana,
 *   which carries most sung Japanese lines, reads correctly.
 *
 * Display-time only: the stored lyrics are never rewritten.
 */
object LyricsRomanizer {

    private val cache = mutableMapOf<LyricsScript, Transliterator?>()

    /** The Latin-script reading of [text], or null when unavailable. */
    fun romanize(text: String, script: LyricsScript): String? {
        val transliterator = synchronized(cache) {
            if (script in cache) {
                cache[script]
            } else {
                create(script).also { cache[script] = it }
            }
        } ?: return null
        return try {
            // Transliterator instances are not documented thread-safe;
            // the transform is short and the lock is uncontended in
            // practice (readings are computed once per song).
            synchronized(transliterator) {
                transliterator.transliterate(text)
            }?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        }
    }

    private fun create(script: LyricsScript): Transliterator? = try {
        Transliterator.getInstance(
            when (script) {
                LyricsScript.CHINESE -> "Han-Latin"
                LyricsScript.KOREAN -> "Hangul-Latin"
                LyricsScript.JAPANESE -> "Any-Latin"
            }
        )
    } catch (t: Throwable) {
        null
    }
}
