package com.drdisagree.teledrive.core.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265 sync-matching fixtures (Pranto: official-audio files sync,
 * normal YouTube-video files drift). Evidence pair:
 * hidden_files/player-limusic-round-2026-12-25/evidence/.
 */
class LyricsSyncVc265Test {

    private fun lrc(prefix: String): String =
        (0 until 12).joinToString("\n") { i ->
            val at = 10 + i * 12
            "[%02d:%02d.00]%s line %d".format(at / 60, at % 60, prefix, i + 1)
        }

    private fun plain(prefix: String): String =
        (0 until 12).joinToString("\n") { "$prefix plain line ${it + 1}" }

    private fun candidate(
        track: String = "Song",
        artist: String = "Artist",
        duration: Double?,
        synced: String? = lrc("Synced"),
        plainText: String? = null
    ) = OnlineLyricsCandidate(
        trackName = track,
        artistName = artist,
        durationSeconds = duration,
        plainLyrics = plainText,
        syncedLyrics = synced
    )

    @Test
    fun exactWrongCutGap9LosesToTier1CorrectGap0() {
        val query = LyricsQuery("Song", "Artist", 180)
        val exactWrongCut = candidate(duration = 189.0)
        // Strong-but-not-exact identity, correct duration.
        val tier1Correct = candidate(
            track = "Song (Japanese ver)",
            duration = 180.0,
            synced = lrc("Correct")
        )
        val ranked = LyricsCandidateScorer.rank(
            listOf(exactWrongCut, tier1Correct), query
        )
        assertEquals(tier1Correct, ranked.first().candidate)
        assertFalse(ranked.last().acceptable)
        assertTrue("duration" in ranked.last().rejectReasons)
    }

    @Test
    fun nightcoreQueryVsOriginalGap6RejectedSynced() {
        val query = LyricsQuery("Song (Nightcore)", "Artist", 161)
        val original = candidate(duration = 167.0)
        val assessment = LyricsCandidateScorer.assess(original, query)
        assertTrue(assessment.variantMismatch)
        assertFalse(assessment.acceptable)
        assertTrue("variant" in assessment.rejectReasons)
        // Within 2 s the same pair is acceptable synced.
        val close = candidate(duration = 162.5)
        assertTrue(LyricsCandidateScorer.assess(close, query).acceptable)
        assertTrue(LyricsCandidateScorer.assess(close, query).syncedProven)
    }

    @Test
    fun unknownQueryDurationServesSyncedUnproven() {
        // vc271 (Pranto vc270 video): unproven synced is served
        // synced, never stripped to plain. Only a KNOWN drifting
        // gap demotes. syncedProven stays false (honest label).
        val query = LyricsQuery("Song", "Artist", null)
        val both = candidate(duration = 180.0, plainText = plain("Both"))
        val assessment = LyricsCandidateScorer.assess(both, query)
        assertTrue(assessment.acceptable)
        assertFalse(assessment.demotedToPlain)
        assertTrue(assessment.content!!.synced)
        assertFalse(assessment.syncedProven)
        val syncedOnly = LyricsCandidateScorer.assess(
            candidate(duration = 180.0), query
        )
        assertTrue(syncedOnly.acceptable)
        assertFalse(syncedOnly.demotedToPlain)
        assertTrue(syncedOnly.content!!.synced)
        assertFalse(syncedOnly.syncedProven)
    }

    @Test
    fun rememberedGap18PickDemotedOldVersionOnly() {
        val query = LyricsQuery("Song", "Artist", 180)
        val old = LyricsChoiceRecord(
            songKey = "id:1",
            sourceLabel = "LRCLIB",
            fingerprint = "fp",
            syncedText = lrc("Old"),
            version = 0,
            matchedTrack = "Song",
            matchedArtist = "Artist",
            matchedDurationSeconds = 198.0
        )
        assertTrue(old.needsRevalidationDemotion(query))
        // Undo-restored (manualOverride, current version) serves.
        val restored = old.copy(
            version = LYRICS_CHOICE_VERSION,
            manualOverride = true
        )
        assertFalse(restored.needsRevalidationDemotion(query))
        // Old plain pick serves (no timestamps to drift).
        val oldPlain = old.copy(syncedText = null, plainText = plain("Old"))
        assertFalse(oldPlain.needsRevalidationDemotion(query))
        // vc271: old synced with unknown matched duration is
        // unproven, served synced — only known drift demotes.
        val oldUnknown = old.copy(matchedDurationSeconds = null)
        assertFalse(oldUnknown.needsRevalidationDemotion(query))
    }

    @Test
    fun youtubeOriginalGap18DemotesToPlainVariantGap1Wins() {
        // Nightcore file (161 s): YouTube original (179 s, gap 18)
        // with timed+plain, vs a nightcore candidate gap 1 synced.
        val query = LyricsQuery("Song (Nightcore)", "Artist", 161)
        val youtubeOriginal = candidate(
            duration = 179.0,
            synced = lrc("Official"),
            plainText = plain("Official")
        )
        val variant = candidate(
            track = "Song (Nightcore)",
            duration = 162.0,
            synced = lrc("Nightcore")
        )
        val ranked = LyricsCandidateScorer.rank(
            listOf(youtubeOriginal, variant), query
        )
        assertEquals(variant, ranked.first().candidate)
        assertTrue(ranked.first().syncedProven)
        val demoted = ranked.last()
        assertTrue(demoted.acceptable)
        assertTrue(demoted.demotedToPlain)
        assertFalse(demoted.content!!.synced)
    }

    @Test
    fun plainOverDriftingAndUnknownBelowKnown() {
        val query = LyricsQuery("Song", "Artist", 180)
        val driftingBoth = candidate(
            duration = 187.5,
            plainText = plain("VideoRip")
        )
        val a = LyricsCandidateScorer.assess(driftingBoth, query)
        assertTrue(a.demotedToPlain)
        assertFalse(a.content!!.synced)
        val unknown = candidate(duration = null, synced = lrc("Unknown"))
        val known = candidate(duration = 184.0, synced = lrc("Known"))
        val ranked = LyricsCandidateScorer.rank(listOf(unknown, known), query)
        assertEquals(known, ranked.first().candidate)
    }

    @Test
    fun cacheRevalidationServesUnprovenSyncedRejectsDrifting() {
        // vc271: cached unproven synced serves (no delete-and-
        // refetch plain loop); a known drifting gap rejects.
        val query = LyricsQuery("Song", "Artist", 180)
        val noMetadata = CachedOnlineLyrics(
            sourceLabel = "LRCLIB",
            syncedText = lrc("Cached")
        )
        assertTrue(noMetadata.revalidatedContent(query)!!.synced)
        val wrongCut = CachedOnlineLyrics(
            sourceLabel = "LRCLIB",
            syncedText = lrc("Cached"),
            matchedTrack = "Song",
            matchedArtist = "Artist",
            matchedDurationSeconds = 198.0
        )
        assertNull(wrongCut.revalidatedContent(query))
        val proven = wrongCut.copy(matchedDurationSeconds = 181.0)
        assertTrue(proven.revalidatedContent(query)!!.synced)
        val plainCached = CachedOnlineLyrics(
            sourceLabel = "LRCLIB",
            plainText = plain("Cached")
        )
        assertFalse(plainCached.revalidatedContent(query)!!.synced)
    }

    @Test
    fun lookupHoldsUnprovenForLaterProvenSource() = runBlocking {
        val query = LyricsQuery("Song", "Artist", 180)
        val unproven = object : OnlineLyricsSource {
            override val label = "First"
            override suspend fun search(q: LyricsQuery) =
                listOf(candidate(duration = null, synced = lrc("Unproven")))
        }
        val proven = object : OnlineLyricsSource {
            override val label = "Second"
            override suspend fun search(q: LyricsQuery) =
                listOf(candidate(duration = 180.0, synced = lrc("Proven")))
        }
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(unproven, proven)
        )
        val outcome = lookup.lookup(
            query, sourceOrder = listOf("First", "Second")
        ) as OnlineLyricsOutcome.Found
        assertEquals("Second", outcome.sourceLabel)
        assertTrue(outcome.syncedProven)
        assertEquals(0.0, outcome.durationGapSeconds!!, 0.001)
        // Cache now carries matched metadata and revalidates.
        val cached = lookup.lookup(
            query, sourceOrder = listOf("First", "Second")
        ) as OnlineLyricsOutcome.Found
        assertEquals("Song", cached.matchedTrack)
    }

    @Test
    fun fallbackChainKeepsBestUnprovenNotFirst() = runBlocking {
        // No proven candidate anywhere: first source plain demoted
        // (gap 18), second source unknown-duration synced, third
        // plain with known close duration. vc271: synced beats
        // plain among held candidates — plain only when truly
        // no synced exists.
        val query = LyricsQuery("Song", "Artist", 180)
        fun source(label: String, c: OnlineLyricsCandidate) =
            object : OnlineLyricsSource {
                override val label = label
                override suspend fun search(q: LyricsQuery) = listOf(c)
            }
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            listOf(
                source("First", candidate(duration = 198.0, plainText = plain("Far"))),
                source("Second", candidate(duration = null, synced = lrc("Unknown"))),
                source(
                    "Third",
                    candidate(
                        duration = 181.0, synced = null,
                        plainText = plain("Close")
                    )
                )
            )
        )
        val outcome = lookup.lookup(
            query, sourceOrder = listOf("First", "Second", "Third")
        ) as OnlineLyricsOutcome.Found
        assertEquals("Second", outcome.sourceLabel)
        assertTrue(outcome.content.synced)
    }

    @Test
    fun limusicUnverifiedSyncedServedSyncedHonestMetadataNoCacheLoop() =
        runBlocking {
            // vc271: Limusic's word-timed text is served SYNCED
            // (vc265 plain-demotion made every Limusic result
            // unsynced on the phone). Matched metadata stays
            // honestly unknown (null), syncedProven stays false,
            // and the cached synced entry revalidates next play
            // instead of delete-and-refetch.
            val query = LyricsQuery("Song", "Artist", 180)
            val limusic = object : OnlineLyricsSource {
                override val label = "Limusic"
                override suspend fun search(q: LyricsQuery) = listOf(
                    OnlineLyricsCandidate(
                        trackName = q.track,
                        artistName = q.artist,
                        durationSeconds = q.durationSeconds?.toDouble(),
                        syncedLyrics = lrc("Limusic"),
                        identityVerified = false
                    )
                )
            }
            var searches = 0
            val counting = object : OnlineLyricsSource {
                override val label = "Limusic"
                override suspend fun search(q: LyricsQuery) =
                    limusic.search(q).also { searches++ }
            }
            val lookup = OnlineLyricsLookup(
                InMemoryOnlineLyricsCache(), listOf(counting)
            )
            val outcome = lookup.lookup(
                query, sourceOrder = listOf("Limusic")
            ) as OnlineLyricsOutcome.Found
            assertTrue("unproven sync served synced", outcome.content.synced)
            assertFalse(outcome.demotedToPlain)
            assertFalse(outcome.syncedProven)
            assertNull("matched track unknown, not echoed", outcome.matchedTrack)
            assertNull(outcome.matchedArtist)
            assertNull(outcome.matchedDurationSeconds)
            assertTrue(outcome.content.lines.isNotEmpty())
            // Second play: cache serves the synced entry, no
            // refetch, no delete-every-play loop.
            val cached = lookup.lookup(
                query, sourceOrder = listOf("Limusic")
            ) as OnlineLyricsOutcome.Found
            assertEquals(1, searches)
            assertTrue(cached.content.synced)
            assertNull(cached.matchedTrack)
        }

    @Test
    fun variantMismatchDetection() {
        assertTrue(lyricsVariantMismatch("Song (Nightcore)", "Song"))
        assertTrue(lyricsVariantMismatch("Song", "Song (Live)"))
        assertFalse(lyricsVariantMismatch("Song (Nightcore)", "Song (Nightcore)"))
        assertFalse(lyricsVariantMismatch("Song", "Song"))
        assertFalse(lyricsVariantMismatch("Liverpool Song", "Liverpool Song"))
    }

    @Test
    fun realSongFixtureWordSyncedBeatsPlain() = runBlocking {
        // vc271 fixture from Pranto's vc270 video: Stray Kids
        // "Chk Chk Boom" (2:28) showed plain unsynced from file
        // while ytm-rs word-synced it. Here LRCLIB offers plain
        // only and Unison offers word-timed enhanced LRC with
        // unknown duration: the word-synced candidate must win
        // and stay synced (plain only when no synced exists).
        val query = LyricsQuery("Chk Chk Boom", "Stray Kids", 148)
        val wordLrc = (0 until 12).joinToString("\n") { i ->
            val at = 8 + i * 10
            "[%02d:%02d.00]<%02d:%02d.00>Boom <%02d:%02d.50>chk line %d"
                .format(at / 60, at % 60, at / 60, at % 60, at / 60, at % 60, i + 1)
        }
        fun source(label: String, c: OnlineLyricsCandidate) =
            object : OnlineLyricsSource {
                override val label = label
                override suspend fun search(q: LyricsQuery) = listOf(c)
            }
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            listOf(
                source(
                    "LRCLIB",
                    OnlineLyricsCandidate(
                        trackName = "Chk Chk Boom",
                        artistName = "Stray Kids",
                        durationSeconds = 148.0,
                        plainLyrics = plain("Boom")
                    )
                ),
                source(
                    "Unison",
                    OnlineLyricsCandidate(
                        trackName = "Chk Chk Boom",
                        artistName = "Stray Kids",
                        durationSeconds = null,
                        syncedLyrics = wordLrc
                    )
                )
            )
        )
        val outcome = lookup.lookup(query) as OnlineLyricsOutcome.Found
        assertEquals("Unison", outcome.sourceLabel)
        assertTrue("synced served", outcome.content.synced)
        assertTrue(
            "word timings kept",
            outcome.content.lines.any { !it.words.isNullOrEmpty() }
        )
    }
}
