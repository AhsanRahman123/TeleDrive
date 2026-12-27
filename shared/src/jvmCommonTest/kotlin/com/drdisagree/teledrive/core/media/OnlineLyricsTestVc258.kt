package com.drdisagree.teledrive.core.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc258 planted tests: junk filtering, identity scoring, unicode
 * normalisation, rejection and cache v3. Each case is shaped like the
 * reported SHEESH failure or a named hole in the vc257 matching:
 * boilerplate + repeated caption tags served as lyrics, wrong-title /
 * artist-only candidates accepted, Hangul titles matching everything,
 * rejected lyrics re-served from cache forever.
 */
class OnlineLyricsTestVc258 {

    private val cleanLines = (1..16).joinToString("\n") { "Real lyric line number $it" }

    private fun candidate(
        track: String = "SHEESH",
        artist: String = "BABYMONSTER",
        duration: Double? = 170.0,
        plain: String? = cleanLines,
        synced: String? = null,
        identityVerified: Boolean = true
    ) = OnlineLyricsCandidate(
        trackName = track,
        artistName = artist,
        durationSeconds = duration,
        plainLyrics = plain,
        syncedLyrics = synced,
        identityVerified = identityVerified
    )

    private val sheeshQuery = LyricsQuery("SHEESH", "BABYMONSTER", 170)

    // ---- junk filtering ----

    @Test
    fun sheeshShapedJunkIsFillerDominated() {
        val junk = buildString {
            appendLine("This is AI generated content")
            repeat(12) { appendLine("[음악]") }
            append("One real line")
        }
        val assessment = LyricsJunkFilter.assess(LyricsContent.fromText(junk)!!)
        assertTrue(assessment.strippedBoilerplate)
        assertTrue(assessment.strippedCaptionTags)
        assertTrue("junk-dominated embedded must fall through", assessment.fillerDominated)
        assertEquals(listOf("One real line"), assessment.cleanedContent!!.lines.map { it.text })
    }

    @Test
    fun junkOnlyContentIsUnusableNotEmptiedSuccess() {
        val junk = "This is AI generated content\n[음악]\n[music]\n[applause]"
        val assessment = LyricsJunkFilter.assess(LyricsContent.fromText(junk)!!)
        assertFalse(assessment.usable)
        assertNull(assessment.cleanedContent)
        assertTrue(assessment.fillerDominated)
    }

    @Test
    fun boilerplateStrippedOnlyAtEdgesAndNeverAsSubstring() {
        val text = buildString {
            appendLine("This is AI generated content")
            appendLine("We sing this is ai generated content together")
            appendLine("[Chorus]")
            appendLine("Sing it loud")
            appendLine("[Verse 1]")
            appendLine("This is AI generated content")
        }
        val cleaned = LyricsJunkFilter.assess(LyricsContent.fromText(text)!!)
            .cleanedContent!!.lines.map { it.text }
        assertEquals(
            listOf(
                "We sing this is ai generated content together",
                "[Chorus]",
                "Sing it loud",
                "[Verse 1]"
            ),
            cleaned
        )
    }

    @Test
    fun captionTagStrippedWholeLineAndInline() {
        val text = "[음악]\n[음악] begins the song\nReal line\n(music)"
        val cleaned = LyricsJunkFilter.assess(LyricsContent.fromText(text)!!)
            .cleanedContent!!.lines.map { it.text }
        // vc273 point 18b: inline caption tags strip too.
        assertEquals(listOf("begins the song", "Real line"), cleaned)
    }

    @Test
    fun cleanLyricsUntouched() {
        val assessment = LyricsJunkFilter.assess(LyricsContent.fromText(cleanLines)!!)
        assertFalse(assessment.hadJunk)
        assertFalse(assessment.fillerDominated)
        assertEquals(16, assessment.realLines)
    }

    // ---- identity scoring ----

    @Test
    fun wrongTitleRejectedEvenWhenArtistAndDurationMatch() {
        val wrong = candidate(track = "Completely Different Song")
        val assessment = LyricsCandidateScorer.assess(wrong, sheeshQuery)
        assertFalse(assessment.acceptable)
        assertTrue("title" in assessment.rejectReasons)
        assertNull(LrcLibMatch.select(listOf(wrong), sheeshQuery))
    }

    @Test
    fun artistOnlyMatchRejected() {
        // Same artist, wrong song: the old duration-only acceptance
        // would have served this.
        val wrong = candidate(track = "Batter Up")
        assertFalse(LyricsCandidateScorer.assess(wrong, sheeshQuery).acceptable)
    }

    @Test
    fun knownDissimilarArtistRejected() {
        val wrong = candidate(artist = "Some Other Group Entirely")
        val assessment = LyricsCandidateScorer.assess(wrong, sheeshQuery)
        assertFalse(assessment.acceptable)
        assertTrue("artist" in assessment.rejectReasons)
    }

    @Test
    fun featuringAndVariousArtistsAllowed() {
        val feat = candidate(artist = "BABYMONSTER feat. Someone")
        assertTrue(LyricsCandidateScorer.assess(feat, sheeshQuery).acceptable)
        val various = candidate(artist = "Various Artists")
        assertTrue(LyricsCandidateScorer.assess(various, sheeshQuery).acceptable)
    }

    @Test
    fun fillerDominatedCandidateLosesToCleanOne() {
        val junk = candidate(
            plain = "This is AI generated content\n" + "[음악]\n".repeat(10) + "One line"
        )
        val clean = candidate()
        val selected = LrcLibMatch.select(listOf(junk, clean), sheeshQuery)
        assertEquals(clean, selected)
        assertNull(LrcLibMatch.select(listOf(junk), sheeshQuery))
    }

    @Test
    fun durationGapOverTenSecondsStillRejected() {
        // vc265: drifting SYNCED-only is rejected outright; plain
        // text has no timestamps to drift and stays as the held
        // fallback (plain-over-drifting, never dead).
        val syncedOnly = candidate(
            duration = 185.0,
            plain = null,
            synced = (1..16).joinToString("\n") {
                "[00:%02d.00] Real lyric line number %d".format(it, it)
            }
        )
        val assessment = LyricsCandidateScorer.assess(syncedOnly, sheeshQuery)
        assertFalse(assessment.acceptable)
        assertTrue("duration" in assessment.rejectReasons)
        val plainFar = LyricsCandidateScorer.assess(
            candidate(duration = 185.0), sheeshQuery
        )
        assertTrue(plainFar.acceptable)
        assertFalse(plainFar.syncedProven)
    }

    @Test
    fun unknownDurationRanksBelowKnownCloseDuration() {
        val unknown = candidate(duration = null)
        val known = candidate(duration = 169.0)
        val ranked = LyricsCandidateScorer.rank(listOf(unknown, known), sheeshQuery)
        assertEquals(known, ranked.first().candidate)
    }

    @Test
    fun selfCertifyingCandidateNeverScoresAsExactMatch() {
        val selfCertified = candidate(identityVerified = false)
        val verified = candidate()
        val selfAssessment = LyricsCandidateScorer.assess(selfCertified, sheeshQuery)
        val verifiedAssessment = LyricsCandidateScorer.assess(verified, sheeshQuery)
        assertTrue(selfAssessment.score < verifiedAssessment.score)
        assertNull("self-certified duration is unproven", selfAssessment.durationGapSeconds)
    }

    // ---- unicode normalisation ----

    @Test
    fun hangulTitlesDoNotCollideOrMatchEverything() {
        assertNotEquals(normalizeLyricsText("사랑"), normalizeLyricsText("이별"))
        assertTrue(lyricsTextSimilarity("사랑 노래", "이별 노래") < 1.0)
        assertEquals(1.0, lyricsTextSimilarity("사랑", "사랑"), 0.0)
        assertNotEquals(
            OnlineLyricsCacheKey.of(LyricsQuery("사랑", "가수", 170)),
            OnlineLyricsCacheKey.of(LyricsQuery("이별", "가수", 170))
        )
    }

    @Test
    fun cacheVersionBumpedToThree() {
        // vc263 bumped v3 -> v4; vc265 bumped v4 -> v5 (5s gate,
        // plain-over-drifting, matched-metadata revalidation).
        assertEquals(5, OnlineLyricsCacheKey.VERSION)
    }

    // ---- rejection + cache ----

    @Test
    fun rejectedFingerprintNeverReselected() {
        val clean = candidate()
        val fingerprint = LyricsCandidateScorer.assess(clean, sheeshQuery).fingerprint!!
        assertNull(
            LrcLibMatch.select(listOf(clean), sheeshQuery, setOf(fingerprint))
        )
    }

    @Test
    fun junkCacheEntryIsMissAndDeleted() = runBlocking {
        val cache = InMemoryOnlineLyricsCache()
        val key = OnlineLyricsCacheKey.of(sheeshQuery)
        cache.put(
            key,
            CachedOnlineLyrics(
                sourceLabel = "LRCLIB",
                plainText = "This is AI generated content\n[음악]\n[음악]\n[음악]",
                syncedText = null,
                credit = null
            )
        )
        var sourceCalls = 0
        val source = object : OnlineLyricsSource {
            override val label = "LRCLIB"
            override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
                sourceCalls++
                return listOf(candidate())
            }
        }
        val lookup = OnlineLyricsLookup(cache, listOf(source))
        val outcome = lookup.lookup(sheeshQuery)
        assertTrue(outcome is OnlineLyricsOutcome.Found)
        assertEquals("junk cache must refetch", 1, sourceCalls)
        assertFalse(
            (outcome as OnlineLyricsOutcome.Found).content.plainText
                .contains("AI generated")
        )
    }

    @Test
    fun rejectedLyricsNotResuppliedFromCacheOrSource() = runBlocking {
        val cache = InMemoryOnlineLyricsCache()
        val wrong = candidate(plain = (1..16).joinToString("\n") { "Wrong line $it" })
        val right = candidate()
        val source = object : OnlineLyricsSource {
            override val label = "LRCLIB"
            override suspend fun search(query: LyricsQuery) = listOf(wrong, right)
        }
        val lookup = OnlineLyricsLookup(cache, listOf(source))
        val first = lookup.lookup(sheeshQuery) as OnlineLyricsOutcome.Found
        val rejected = setOf(first.fingerprint!!)
        val second = lookup.lookup(sheeshQuery, rejectedFingerprints = rejected) as OnlineLyricsOutcome.Found
        assertNotEquals(first.fingerprint, second.fingerprint)
        assertTrue(second.content.plainText.contains("Real lyric line"))
    }

    @Test
    fun choiceStoreRoundTripAndSongKeys() = runBlocking {
        val store = InMemoryLyricsChoiceStore()
        val key = lyricsSongKey("file-1", sheeshQuery)
        assertEquals("id:file-1", key)
        assertNotEquals(
            lyricsSongKey(null, LyricsQuery("사랑", "가수", 170)),
            lyricsSongKey(null, LyricsQuery("이별", "가수", 170))
        )
        store.put(
            LyricsChoiceRecord(
                songKey = key,
                sourceLabel = "LRCLIB",
                fingerprint = "abc",
                rejectedFingerprints = listOf("def")
            )
        )
        val loaded = store.get(key)!!
        assertEquals("LRCLIB", loaded.sourceLabel)
        assertEquals(listOf("def"), loaded.rejectedFingerprints)
    }
}
