package com.drdisagree.teledrive.core.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc263 never-repeat gate row (lyrics sync regression vc257 -> vc262):
 * duration closeness beats quality bonuses inside an identity tier,
 * the bounded fetch window must not truncate away the
 * duration-correct hit, a repeated-chorus embedded lyric is not
 * junk, and the active-line clock switches exactly on the line
 * timestamps at offset 0. Cache version bump requires this fixture
 * green plus one phone song line-switch check at 0.0 offset.
 */
class LyricsSyncVc263Test {

    private val query = LyricsQuery("Song", "Artist", 269)

    private fun lrc(lines: List<Pair<Int, String>>): String =
        lines.joinToString("\n") { (seconds, text) ->
            "[%02d:%02d.00]%s".format(seconds / 60, seconds % 60, text)
        }

    // Correct recording (269 s): synced, some caption filler, a
    // repeated chorus (few unique lines), coverage ~0.85.
    private val correctText: String = run {
        val chorus = listOf("Chorus one", "Chorus two", "Chorus three", "Chorus four")
        val lines = mutableListOf<Pair<Int, String>>()
        var at = 10
        repeat(11) { index ->
            lines += at to chorus[index % chorus.size]
            at += 11
            if (index < 9) {
                lines += at to "[music]"
                at += 11
            }
        }
        // Last real line at 228 s: coverage 228/269 ~ 0.85.
        lines[lines.lastIndex] = 228 to lines.last().second
        lrc(lines)
    }

    // Wrong cut (278 s, gap 9): clean, 20 unique lines, full
    // coverage, timestamps shifted +6 s against the correct cut.
    private val wrongCutText: String = lrc(
        (0 until 20).map { index ->
            (16 + index * 13).coerceAtMost(269) to "Clean unique line ${index + 1}"
        }
    )

    private fun candidate(
        duration: Double?,
        text: String,
        artist: String = "Artist"
    ) = OnlineLyricsCandidate(
        trackName = "Song",
        artistName = artist,
        durationSeconds = duration,
        syncedLyrics = text
    )

    @Test
    fun correctDurationBeatsCleanWrongCutAndUnknownDuration() {
        val correct = candidate(269.0, correctText)
        val wrongCut = candidate(278.0, wrongCutText)
        val unknown = candidate(null, wrongCutText.replace("Clean", "Other"))
        assertEquals(
            correct,
            LrcLibMatch.select(listOf(wrongCut, unknown, correct), query)
        )
    }

    @Test
    fun qualityOnlyBreaksNearEqualGaps() {
        val correct = candidate(269.0, correctText)
        // Gap 1 s (near-equal): the clean candidate wins on quality.
        val cleanNear = candidate(270.0, wrongCutText)
        assertEquals(
            cleanNear,
            LrcLibMatch.select(listOf(correct, cleanNear), query)
        )
        // Gap 3 s (> 2 s difference): quality must not outweigh
        // duration closeness.
        val cleanFar = candidate(272.0, wrongCutText)
        assertEquals(
            correct,
            LrcLibMatch.select(listOf(cleanFar, correct), query)
        )
    }

    @Test
    fun unknownDurationRanksBelowEveryKnownGap() {
        // vc265: known gap inside the 5 s gate still beats unknown;
        // a gap-9 known candidate is now rejected outright.
        val weakKnownGapFour = candidate(273.0, correctText)
        val cleanUnknown = candidate(null, wrongCutText)
        assertEquals(
            weakKnownGapFour,
            LrcLibMatch.select(listOf(cleanUnknown, weakKnownGapFour), query)
        )
    }

    @Test
    fun fetchWindowKeepsDurationCorrectHitRankedFourthByIdentity() = runBlocking {
        // Three exact-identity wrong cuts (278 s) outrank the
        // duration-correct hit (269 s, artist missing) on identity
        // alone; the bounded fetch window must still fetch it.
        val searchJson = """
            {"result":{"songs":[
              {"id":1,"name":"Song","ar":[{"name":"Artist"}],"dt":278000},
              {"id":2,"name":"Song","ar":[{"name":"Artist"}],"dt":278000},
              {"id":3,"name":"Song","ar":[{"name":"Artist"}],"dt":278000},
              {"id":4,"name":"Song","ar":[],"dt":269000}
            ]}}
        """.trimIndent()
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = get(url, emptyMap())
            override suspend fun get(url: String, headers: Map<String, String>): String? =
                when {
                    url.contains("/api/cloudsearch/pc") -> searchJson
                    url.contains("/api/song/lyric") ->
                        """{"lrc":{"lyric":"[00:10.00]Line one\n[00:14.00]Line two"}}"""
                    else -> null
                }
        }
        val candidates = NetEaseSource(fetcher).search(query)
        assertTrue(
            "duration-correct hit must survive truncation: $candidates",
            candidates.any { it.durationSeconds == 269.0 }
        )
    }

    @Test
    fun lrcRedDurationWindowPickSurvivesTruncation() = runBlocking {
        val searchJson = """
            {"hits":[
              {"isrc":"WRONG1","title":"Song","artist":"Artist","duration":278.0},
              {"isrc":"WRONG2","title":"Song","artist":"Artist","duration":278.0},
              {"isrc":"WRONG3","title":"Song","artist":"Artist","duration":278.0},
              {"isrc":"RIGHT1","title":"Song","artist":"","duration":269.0}
            ]}
        """.trimIndent()
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = get(url, emptyMap())
            override suspend fun get(url: String, headers: Map<String, String>): String? =
                if (url.contains("search.json")) {
                    searchJson
                } else {
                    "[00:10.00]Line one\n[00:14.00]Line two"
                }
        }
        val candidates = LrcRedSource(fetcher).search(query)
        assertTrue(
            "Lrc.Red duration-window pick must be a candidate: $candidates",
            candidates.any { it.durationSeconds == 269.0 }
        )
    }

    @Test
    fun repeatedChorusEmbeddedSyncedIsNotJunkDominated() {
        val chorus = lrc(
            (0 until 16).map { index ->
                (10 + index * 8) to if (index % 2 == 0) "Chorus A" else "Chorus B"
            }
        )
        val assessment = LyricsJunkFilter.assess(LyricsContent.fromText(chorus)!!)
        assertTrue(assessment.usable)
        assertFalse(
            "repeated chorus must win over online, not fall through",
            assessment.fillerDominated
        )
        // True junk still falls through: caption-dominated content.
        val junk = lrc(
            (0 until 14).map { index ->
                (10 + index * 8) to if (index < 12) "[music]" else "One real line"
            }
        )
        assertTrue(
            LyricsJunkFilter.assess(LyricsContent.fromText(junk)!!).fillerDominated
        )
    }

    @Test
    fun activeLineSwitchesExactlyOnTimestampsAtOffsetZero() {
        val content = LyricsContent.fromText(
            "[00:10.00]First\n[00:14.00]Second\n[00:18.00]Third"
        )!!
        assertTrue(content.synced)
        var positionMs = 0L
        while (positionMs <= 20_000L) {
            val expected = when {
                positionMs < 10_000L -> -1
                positionMs < 14_000L -> 0
                positionMs < 18_000L -> 1
                else -> 2
            }
            assertEquals(
                "position ${positionMs}ms",
                expected,
                activeLyricIndex(content.lines, positionMs)
            )
            positionMs += 250L
        }
    }

    @Test
    fun cacheVersionBumpedToFour() {
        assertEquals(4, OnlineLyricsCacheKey.VERSION)
    }
}
