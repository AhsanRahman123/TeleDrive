package com.drdisagree.teledrive.core.media

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc191 S8: online lyrics lookup — LRCLIB parsing, match selection,
 * labelling, cache key/hit, and the lookup state machine, all against
 * recorded-shape fixtures. No live network: sources are fakes and the
 * LRCLIB payloads below are literal response bodies.
 */
class OnlineLyricsTest {

    // ---- recorded LRCLIB fixtures (response shapes per lrclib.net/docs) ----

    private val searchJson = """
        [
          {
            "id": 3396222,
            "name": "Yellow",
            "trackName": "Yellow",
            "artistName": "Coldplay",
            "albumName": "Parachutes",
            "duration": 269.0,
            "instrumental": false,
            "plainLyrics": "Look at the stars\nLook how they shine for you",
            "syncedLyrics": "[00:00.00] Look at the stars\n[00:05.50] Look how they shine for you"
          },
          {
            "id": 111,
            "name": "Yellow (Live)",
            "trackName": "Yellow",
            "artistName": "Coldplay",
            "albumName": "Live 2012",
            "duration": 341.0,
            "instrumental": false,
            "plainLyrics": "Live words",
            "syncedLyrics": "[00:01.00] Live words"
          }
        ]
    """.trimIndent()

    private val getJson = """
        {
          "id": 3396222,
          "trackName": "Yellow",
          "artistName": "Coldplay",
          "duration": 269.0,
          "plainLyrics": "Look at the stars\nLook how they shine for you",
          "syncedLyrics": "[00:00.00] Look at the stars\n[00:05.50] Look how they shine for you"
        }
    """.trimIndent()

    private val plainOnlyJson = """
        [
          {
            "trackName": "Obscure Song",
            "artistName": "Nobody",
            "duration": 180.0,
            "plainLyrics": "first line\nsecond line",
            "syncedLyrics": null
          }
        ]
    """.trimIndent()

    // ---- LRCLIB parsing ----

    @Test
    fun searchResponseParsesSyncedAndPlain() {
        val candidates = LrcLibLyricsParser.parseSearchResponse(searchJson)
        assertEquals(2, candidates.size)
        val first = candidates[0]
        assertEquals("Yellow", first.trackName)
        assertEquals("Coldplay", first.artistName)
        assertEquals(269.0, first.durationSeconds!!, 0.001)
        val content = first.toContent()!!
        assertTrue("synced text must stay synced", content.synced)
        assertEquals(2, content.lines.size)
        assertEquals(0L, content.lines[0].timeMs)
        assertEquals(5500L, content.lines[1].timeMs)
        assertEquals("Look at the stars", content.lines[0].text)
    }

    @Test
    fun getResponseParsesSingleObject() {
        val candidate = LrcLibLyricsParser.parseGetResponse(getJson)!!
        assertEquals("Yellow", candidate.trackName)
        assertTrue(candidate.toContent()!!.synced)
    }

    @Test
    fun plainOnlyCandidateYieldsUnsyncedContent() {
        val candidate = LrcLibLyricsParser.parseSearchResponse(plainOnlyJson).single()
        val content = candidate.toContent()!!
        assertFalse(content.synced)
        assertEquals(listOf("first line", "second line"), content.lines.map { it.text })
        assertTrue(content.lines.all { it.timeMs == null })
    }

    @Test
    fun malformedPayloadsParseToNothing() {
        assertTrue(LrcLibLyricsParser.parseSearchResponse("not json").isEmpty())
        assertTrue(LrcLibLyricsParser.parseSearchResponse("{}").isEmpty())
        assertTrue(LrcLibLyricsParser.parseSearchResponse("[{\"trackName\":\"X\"}]").isEmpty())
        assertNull(LrcLibLyricsParser.parseGetResponse("[]"))
        assertNull(LrcLibLyricsParser.parseGetResponse("{\"error\":\"not found\"}"))
    }

    // ---- match selection / duration disambiguation ----

    @Test
    fun selectPrefersDurationClosestToQuery() {
        val candidates = LrcLibLyricsParser.parseSearchResponse(searchJson)
        val query = LyricsQuery(track = "Yellow", artist = "Coldplay", durationSeconds = 270)
        val match = LrcLibMatch.select(candidates, query)!!
        assertEquals(269.0, match.durationSeconds!!, 0.001)
        assertTrue(match.syncedLyrics!!.contains("shine for you"))
    }

    @Test
    fun selectWithoutDurationTakesExactNameMatch() {
        val candidates = LrcLibLyricsParser.parseSearchResponse(searchJson)
        val match = LrcLibMatch.select(candidates, LyricsQuery("Yellow", "Coldplay"))!!
        assertEquals("Yellow", match.trackName)
    }

    @Test
    fun selectRejectsFarOffDurationWithDifferentName() {
        val candidates = listOf(
            OnlineLyricsCandidate(
                trackName = "Some Other Song",
                artistName = "Coldplay",
                durationSeconds = 600.0,
                plainLyrics = "words"
            )
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 200)
        assertNull(LrcLibMatch.select(candidates, query))
    }

    /**
     * vc257: an EXACT title/artist match whose duration is far from the
     * file's is a different recording (live/extended/radio cut) whose
     * intro differs — its synced lines land early or late against this
     * file. It must be rejected even though the name matches exactly;
     * before vc257 the far-duration rejection only fired when the title
     * ALSO mismatched, so this candidate was accepted.
     */
    @Test
    fun selectRejectsExactTitleCandidateWithFarOffDuration() {
        val candidates = listOf(
            OnlineLyricsCandidate(
                trackName = "Yellow",
                artistName = "Coldplay",
                durationSeconds = 341.0,
                syncedLyrics = "[00:01.00] Live words"
            )
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 269)
        assertNull(LrcLibMatch.select(candidates, query))
    }

    /** vc265: the automatic synced duration gate is pinned at 5 seconds. */
    @Test
    fun selectDurationBoundIsFiveSeconds() {
        fun candidate(duration: Double) = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = duration,
            syncedLyrics = "[00:01.00] words"
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 269)
        assertEquals(
            274.0,
            LrcLibMatch.select(listOf(candidate(274.0)), query)!!.durationSeconds!!,
            0.001
        )
        assertNull(LrcLibMatch.select(listOf(candidate(274.5)), query))
        assertNull(LrcLibMatch.select(listOf(candidate(263.5)), query))
    }

    /**
     * vc257: a candidate with NO known duration (QQ Music / Lyrics.ovh
     * never carry one) is unproven, not a perfect match — before vc257
     * its gap counted as 0.0, so it beat a known close-duration
     * candidate for the same title.
     */
    @Test
    fun selectUnknownDurationLosesToKnownCloseDuration() {
        val unknown = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = null,
            syncedLyrics = "[00:01.00] unknown-length words"
        )
        val knownClose = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = 270.0,
            syncedLyrics = "[00:01.00] known-length words"
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 269)
        val match = LrcLibMatch.select(listOf(unknown, knownClose), query)!!
        assertEquals(270.0, match.durationSeconds!!, 0.001)
    }

    /** vc257: among title matches the smallest duration gap wins. */
    @Test
    fun selectPrefersSmallestDurationGapAmongTitleMatches() {
        fun candidate(duration: Double) = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = duration,
            syncedLyrics = "[00:01.00] words"
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 269)
        val match = LrcLibMatch.select(
            listOf(candidate(275.0), candidate(268.0), candidate(272.0)),
            query
        )!!
        assertEquals(268.0, match.durationSeconds!!, 0.001)
    }

    /**
     * vc257: an unknown-duration candidate is still usable when every
     * known-duration candidate is a far-off (wrong) recording — it is
     * unproven, not proven wrong.
     */
    @Test
    fun selectFallsBackToUnknownDurationWhenKnownIsFarOff() {
        val farKnown = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = 341.0,
            syncedLyrics = "[00:01.00] live words"
        )
        val unknown = OnlineLyricsCandidate(
            trackName = "Yellow",
            artistName = "Coldplay",
            durationSeconds = null,
            syncedLyrics = "[00:01.00] unknown-length words"
        )
        val query = LyricsQuery("Yellow", "Coldplay", durationSeconds = 269)
        val match = LrcLibMatch.select(listOf(farKnown, unknown), query)!!
        assertNull(match.durationSeconds)
    }

    @Test
    fun selectReturnsNullForNoUsableCandidates() {
        assertNull(LrcLibMatch.select(emptyList(), LyricsQuery("Yellow")))
        assertNull(
            LrcLibMatch.select(
                listOf(OnlineLyricsCandidate("Yellow", "Coldplay")),
                LyricsQuery("Yellow")
            )
        )
    }

    // ---- query derivation from file names ----

    @Test
    fun queryFromYouTubeStyleNames() {
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", 269),
            LyricsQuery.fromFileName("Coldplay - Yellow (Official Video).mp3", 269_000)
        )
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", null),
            LyricsQuery.fromFileName("01 - Coldplay - Yellow.mp3")
        )
        assertEquals(
            LyricsQuery("Just A Title", "", null),
            LyricsQuery.fromFileName("Just A Title.flac")
        )
        assertEquals(
            LyricsQuery("Song", "Artist", null),
            LyricsQuery.fromFileName("Artist - Song [HD].m4a")
        )
    }

    // ---- vc200 Item 3: tag identity preference ----

    @Test
    fun tagIdentityReplacesFilenameDerivedTrackAndArtist() {
        val derived = LyricsQuery.fromFileName("01 - Wrong Name - Garbage Title.mp3", 269_000)
        val preferred = derived.withTagIdentity(TagIdentity("Yellow", "Coldplay"))
        assertEquals(LyricsQuery("Yellow", "Coldplay", 269), preferred)
    }

    @Test
    fun tagIdentityFillsOnlyTheFieldsItCarries() {
        val derived = LyricsQuery("Filename Title", "Filename Artist", 100)
        assertEquals(
            LyricsQuery("Tag Title", "Filename Artist", 100),
            derived.withTagIdentity(TagIdentity(title = "Tag Title"))
        )
        assertEquals(
            LyricsQuery("Filename Title", "Tag Artist", 100),
            derived.withTagIdentity(TagIdentity(artist = "Tag Artist"))
        )
        assertEquals(derived, derived.withTagIdentity(TagIdentity()))
        assertEquals(derived, derived.withTagIdentity(null))
        assertEquals(derived, derived.withTagIdentity(TagIdentity("  ", "")))
    }

    // ---- vc200 Item 3: lookup observability (a field log must prove invocation) ----

    @Test
    fun lookupLogsStartCandidateCountsAndOutcome() = runBlocking {
        val lines = mutableListOf<String>()
        val previousSink = com.drdisagree.teledrive.core.common.SafeLog.sink
        com.drdisagree.teledrive.core.common.SafeLog.sink =
            com.drdisagree.teledrive.core.common.LogSink { _, tag, message, _ ->
                if (tag == OnlineLyricsLookup.TAG) lines += message
            }
        try {
            val source = FakeSource { LrcLibLyricsParser.parseSearchResponse(searchJson) }
            OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
                .lookup(LyricsQuery("Yellow", "Coldplay", 270))
            val noMatchSource = FakeSource { emptyList() }
            OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(noMatchSource))
                .lookup(LyricsQuery("Nope", "Nobody"))
        } finally {
            com.drdisagree.teledrive.core.common.SafeLog.sink = previousSink
        }
        assertTrue(lines.any { it.startsWith("lookup start") && it.contains("track='Yellow'") })
        assertTrue(lines.any { it.contains("candidates=2") })
        assertTrue(lines.any { it.startsWith("lookup outcome=Found") && it.contains("LRCLIB") })
        assertTrue(lines.any { it == "lookup outcome=NoMatch" })
    }

    // ---- cache key + hit logic ----

    @Test
    fun cacheKeyIsStableAcrossCaseAndPunctuation() {
        val a = OnlineLyricsCacheKey.of(LyricsQuery("Yellow!", "Coldplay", 269))
        val b = OnlineLyricsCacheKey.of(LyricsQuery("yellow", "COLDPLAY", 269))
        assertEquals(a, b)
        assertNotEquals(a, OnlineLyricsCacheKey.of(LyricsQuery("Yellow", "Coldplay", 341)))
        assertNotEquals(a, OnlineLyricsCacheKey.of(LyricsQuery("Yellow", "Coldplay", null)))
        assertNotEquals(a, OnlineLyricsCacheKey.of(LyricsQuery("Yellow", "Other", 269)))
    }

    /**
     * vc257: the cache key is versioned, so lyrics fetched under the
     * pre-vc257 match rules (which could cache a wrong recording's
     * synced lines for this exact query, permanently) are refetched
     * once instead of served forever. The legacy key below is the
     * pre-vc257 formula, recomputed literally.
     */
    @Test
    fun cacheKeyVersionedSoPreVc257EntriesAreRefetched() = runBlocking {
        val query = LyricsQuery("Yellow", "Coldplay", 269)
        val legacyRaw = "yellow\u0001coldplay\u0001269"
        val legacyKey = java.security.MessageDigest.getInstance("SHA-256")
            .digest(legacyRaw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertNotEquals(legacyKey, OnlineLyricsCacheKey.of(query))

        val cache = InMemoryOnlineLyricsCache()
        cache.put(
            legacyKey,
            CachedOnlineLyrics(
                sourceLabel = "LRCLIB",
                syncedText = "[00:01.00] wrong-version cached line"
            )
        )
        var sourceCalls = 0
        val source = object : OnlineLyricsSource {
            override val label = "LRCLIB"
            override suspend fun search(q: LyricsQuery): List<OnlineLyricsCandidate> {
                sourceCalls++
                return listOf(
                    OnlineLyricsCandidate(
                        trackName = "Yellow",
                        artistName = "Coldplay",
                        durationSeconds = 269.0,
                        syncedLyrics = "[00:01.00] refetched line"
                    )
                )
            }
        }
        val outcome = OnlineLyricsLookup(cache, listOf(source)).lookup(query)
        assertEquals("a pre-vc257 cache entry must not be served", 1, sourceCalls)
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("refetched line", found.content.lines.single().text)
        // The refetch is cached under the versioned key: a second
        // lookup is a cache hit again.
        OnlineLyricsLookup(cache, listOf(source)).lookup(query)
        assertEquals(1, sourceCalls)
    }

    @Test
    fun fileCacheRoundTripsAndHitsWithoutSource() = runBlocking {
        val dir = Files.createTempDirectory("lyrics-cache-test").toFile()
        try {
            val cache = FileOnlineLyricsCache(File(dir, "lyrics"))
            val query = LyricsQuery("Yellow", "Coldplay", 269)
            val key = OnlineLyricsCacheKey.of(query)
            assertNull(cache.get(key))
            cache.put(
                key,
                CachedOnlineLyrics(
                    sourceLabel = "LRCLIB",
                    syncedText = "[00:01.00] cached line",
                    plainText = "cached line",
                    // vc265: synced cache entries carry matched
                    // metadata and are revalidated on serve.
                    matchedTrack = "Yellow",
                    matchedArtist = "Coldplay",
                    matchedDurationSeconds = 269.0,
                    queryDurationSeconds = 269
                )
            )
            val hit = cache.get(key)!!
            assertEquals("LRCLIB", hit.sourceLabel)
            assertTrue(hit.toContent()!!.synced)

            var sourceCalls = 0
            val counting = object : OnlineLyricsSource {
                override val label = "LRCLIB"
                override suspend fun search(q: LyricsQuery): List<OnlineLyricsCandidate> {
                    sourceCalls++
                    return emptyList()
                }
            }
            val outcome = OnlineLyricsLookup(cache, listOf(counting)).lookup(query)
            assertEquals(0, sourceCalls)
            val found = outcome as OnlineLyricsOutcome.Found
            assertEquals("LRCLIB", found.sourceLabel)
            assertTrue(found.content.synced)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- the lookup state machine ----

    private class FakeSource(
        override val label: String = "LRCLIB",
        val behaviour: (LyricsQuery) -> List<OnlineLyricsCandidate>
    ) : OnlineLyricsSource {
        var calls = 0
        override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
            calls++
            return behaviour(query)
        }
    }

    @Test
    fun lookupFetchesSelectsLabelsAndCaches() = runBlocking {
        val cache = InMemoryOnlineLyricsCache()
        val source = FakeSource { LrcLibLyricsParser.parseSearchResponse(searchJson) }
        val lookup = OnlineLyricsLookup(cache, listOf(source))
        val query = LyricsQuery("Yellow", "Coldplay", 270)

        val first = lookup.lookup(query) as OnlineLyricsOutcome.Found
        assertEquals("LRCLIB", first.sourceLabel)
        assertTrue("online synced is the primary route", first.content.synced)
        assertEquals(1, source.calls)

        // Second lookup of the same song: cache hit, no network.
        val second = lookup.lookup(query) as OnlineLyricsOutcome.Found
        assertEquals(1, source.calls)
        assertEquals(first.content, second.content)
        assertEquals("LRCLIB", second.sourceLabel)
    }

    @Test
    fun lookupPlainOnlyMatchIsFoundUnsynced() = runBlocking {
        val source = FakeSource { LrcLibLyricsParser.parseSearchResponse(plainOnlyJson) }
        val outcome = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
            .lookup(LyricsQuery("Obscure Song", "Nobody", 181))
        val found = outcome as OnlineLyricsOutcome.Found
        assertFalse(found.content.synced)
        assertEquals("LRCLIB", found.sourceLabel)
    }

    @Test
    fun lookupNoMatchAndBlankQuerySettleAsNoMatch() = runBlocking {
        val source = FakeSource { emptyList() }
        val lookup = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
        assertEquals(OnlineLyricsOutcome.NoMatch, lookup.lookup(LyricsQuery("Nope", "Nobody")))
        assertEquals(OnlineLyricsOutcome.NoMatch, lookup.lookup(LyricsQuery("  ")))
        assertEquals(1, source.calls) // blank query never reaches a source
    }

    @Test
    fun lookupSourceErrorSettlesAsFailedNotCrash() = runBlocking {
        val source = FakeSource { throw IllegalStateException("planted failure: offline") }
        val outcome = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
            .lookup(LyricsQuery("Yellow", "Coldplay", 269))
        assertEquals(OnlineLyricsOutcome.Failed, outcome)
    }

    @Test
    fun lookupPropagatesCancellation() = runBlocking {
        val source = FakeSource { throw CancellationException("cancelled") }
        try {
            OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
                .lookup(LyricsQuery("Yellow", "Coldplay", 269))
            fail("cancellation must propagate, not settle as Failed")
        } catch (expected: CancellationException) {
            // expected
        }
    }

    @Test
    fun disabledLookupNeverFetches() = runBlocking {
        assertEquals(
            OnlineLyricsOutcome.NoMatch,
            OnlineLyricsLookup.disabled().lookup(LyricsQuery("Yellow", "Coldplay", 269))
        )
    }

    // ---- vc209: NetEase fixtures (shapes recorded live 2026-12-05) ----

    private val netEaseSearchJson = """
        {
          "result": {
            "songs": [
              {
                "id": 17177324,
                "name": "Yellow",
                "ar": [{"id": 11127, "name": "Coldplay"}],
                "al": {"id": 146376, "name": "Parachutes"},
                "dt": 266773
              },
              {
                "id": 999,
                "name": "Yellow (Live)",
                "artists": [{"id": 11127, "name": "Coldplay"}],
                "dt": 341000
              }
            ],
            "songCount": 2
          },
          "code": 200
        }
    """.trimIndent()

    private val netEaseLyricJson = """
        {
          "lrc": {
            "version": 81,
            "lyric": "[00:00.000] Look at the stars\n[00:05.500] Look how they shine for you"
          },
          "code": 200
        }
    """.trimIndent()

    @Test
    fun netEaseSearchParsesHitsWithIdArtistAndDuration() {
        val hits = NetEaseLyricsParser.parseSearchResponse(netEaseSearchJson)
        assertEquals(2, hits.size)
        assertEquals(17177324L, hits[0].id)
        assertEquals("Yellow", hits[0].name)
        assertEquals("Coldplay", hits[0].artistName)
        assertEquals(266.773, hits[0].durationSeconds!!, 0.001)
        // legacy `artists` key is accepted too
        assertEquals("Coldplay", hits[1].artistName)
        assertEquals(341.0, hits[1].durationSeconds!!, 0.001)
    }

    @Test
    fun netEaseLyricParsesTimestampedLrc() {
        val lyric = NetEaseLyricsParser.parseLyricResponse(netEaseLyricJson)!!
        val content = LyricsContent.fromText(lyric)!!
        assertTrue(content.synced)
        assertEquals(5500L, content.lines[1].timeMs)
        assertTrue(NetEaseLyricsParser.parseSearchResponse("not json").isEmpty())
        assertNull(NetEaseLyricsParser.parseLyricResponse("{}"))
        assertNull(NetEaseLyricsParser.parseLyricResponse("{\"lrc\":{\"lyric\":\"  \"}}"))
    }

    @Test
    fun netEaseSourceSearchesThenFetchesLyricWithReferer() = runBlocking {
        val requested = mutableListOf<Pair<String, Map<String, String>>>()
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = get(url, emptyMap())
            override suspend fun get(url: String, headers: Map<String, String>): String? {
                requested += url to headers
                return when {
                    url.contains("/api/cloudsearch/pc") -> netEaseSearchJson
                    url.contains("/api/song/lyric") -> netEaseLyricJson
                    else -> null
                }
            }
        }
        val candidates = NetEaseSource(fetcher).search(LyricsQuery("Yellow", "Coldplay", 267))
        assertTrue(candidates.isNotEmpty())
        val first = candidates.first()
        assertEquals("Yellow", first.trackName)
        assertEquals("Coldplay", first.artistName)
        assertTrue(first.toContent()!!.synced)
        assertTrue(requested.first().first.startsWith("https://music.163.com/api/cloudsearch/pc"))
        assertTrue(requested.any { it.first.contains("/api/song/lyric?id=17177324") })
        assertTrue(
            "NetEase requests must carry the web Referer",
            requested.all { it.second["Referer"] == "https://music.163.com" }
        )
        val offline = NetEaseSource(LyricsHttpFetcher { null })
        assertTrue(offline.search(LyricsQuery("Yellow", "Coldplay")).isEmpty())
    }

    // ---- vc209: KuGou fixtures (shapes recorded live 2026-12-05) ----

    private val kuGouSearchJson = """
        {
          "status": 200,
          "info": "OK",
          "candidates": [
            {
              "id": "864057453",
              "accesskey": "3E8EA97AFD1520CE9D1A9B267F35AFA4",
              "singer": "Coldplay",
              "song": "Yellow",
              "duration": 269035
            }
          ]
        }
    """.trimIndent()

    // content = Base64 of "[ti:Yellow]\n[ar:Coldplay]\n[00:00.00]Look at the
    // stars\n[00:05.50]Look how they shine for you"
    private val kuGouDownloadJson = """
        {
          "status": 200,
          "fmt": "lrc",
          "charset": "utf8",
          "content": "W3RpOlllbGxvd10KW2FyOkNvbGRwbGF5XQpbMDA6MDAuMDBdTG9vayBhdCB0aGUgc3RhcnMKWzAwOjA1LjUwXUxvb2sgaG93IHRoZXkgc2hpbmUgZm9yIHlvdQ=="
        }
    """.trimIndent()

    @Test
    fun kuGouSearchParsesRefsAndDownloadDecodesBase64Lrc() {
        val refs = KuGouLyricsParser.parseSearchResponse(kuGouSearchJson)
        assertEquals(1, refs.size)
        assertEquals("864057453", refs[0].id)
        assertEquals("3E8EA97AFD1520CE9D1A9B267F35AFA4", refs[0].accessKey)
        assertEquals(269.035, refs[0].durationSeconds!!, 0.001)
        val lrc = KuGouLyricsParser.parseDownloadResponse(kuGouDownloadJson)!!
        assertTrue(lrc.contains("[00:05.50]Look how they shine for you"))
        val content = LyricsContent.fromText(lrc)!!
        assertTrue(content.synced)
        assertEquals(2, content.lines.size)
        assertTrue(KuGouLyricsParser.parseSearchResponse("{}").isEmpty())
        assertNull(KuGouLyricsParser.parseDownloadResponse("{\"content\":\"\"}"))
        assertNull(KuGouLyricsParser.parseDownloadResponse("not json"))
    }

    @Test
    fun kuGouSourceSearchesThenDownloadsLrc() = runBlocking {
        val requested = mutableListOf<String>()
        val fetcher = LyricsHttpFetcher { url ->
            requested += url
            when {
                url.contains("/search?") -> kuGouSearchJson
                url.contains("/download?") -> kuGouDownloadJson
                else -> null
            }
        }
        val candidates = KuGouSource(fetcher).search(LyricsQuery("Yellow", "Coldplay", 269))
        assertEquals(1, candidates.size)
        assertEquals("Yellow", candidates[0].trackName)
        assertTrue(candidates[0].toContent()!!.synced)
        assertTrue(requested[0].startsWith("https://lyrics.kugou.com/search"))
        assertTrue(requested[1].contains("accesskey=3E8EA97AFD1520CE9D1A9B267F35AFA4"))
        assertTrue(requested[1].contains("fmt=lrc"))
        val offline = KuGouSource(LyricsHttpFetcher { null })
        assertTrue(offline.search(LyricsQuery("Yellow", "Coldplay")).isEmpty())
    }

    // ---- vc209: multi-source fallback (vc208 Note 4) ----

    @Test
    fun lookupFallsBackToSecondSourceAndLabelsIt() = runBlocking {
        val first = FakeSource(label = "LRCLIB") { emptyList() }
        val second = FakeSource(label = "NetEase") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(first, second)
        ).lookup(LyricsQuery("Yellow", "Coldplay", 270))
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("the winning source's label is carried for the UI", "NetEase", found.sourceLabel)
        assertTrue(found.content.synced)
        assertEquals(1, first.calls)
        assertEquals(1, second.calls)
    }

    @Test
    fun lookupFallsBackWhenFirstSourceErrors() = runBlocking {
        val first = FakeSource(label = "LRCLIB") { throw IllegalStateException("planted: offline") }
        val second = FakeSource(label = "KuGou") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(first, second)
        ).lookup(LyricsQuery("Yellow", "Coldplay", 270))
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("KuGou", found.sourceLabel)
    }

    @Test
    fun lookupStopsAtFirstHitAndCachesFallbackResult() = runBlocking {
        val cache = InMemoryOnlineLyricsCache()
        val first = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val second = FakeSource(label = "NetEase") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val lookup = OnlineLyricsLookup(cache, listOf(first, second))
        val query = LyricsQuery("Yellow", "Coldplay", 270)
        assertEquals("LRCLIB", (lookup.lookup(query) as OnlineLyricsOutcome.Found).sourceLabel)
        assertEquals(0, second.calls)
        // Repeat play: cache hit — neither source is consulted again.
        assertEquals("LRCLIB", (lookup.lookup(query) as OnlineLyricsOutcome.Found).sourceLabel)
        assertEquals(1, first.calls)
        assertEquals(0, second.calls)
    }

    @Test
    fun lookupAllSourcesMissSettlesAsHonestNoMatch() = runBlocking {
        val sources = listOf(
            FakeSource(label = "LRCLIB") { emptyList() },
            FakeSource(label = "NetEase") { emptyList() },
            FakeSource(label = "KuGou") { emptyList() }
        )
        val outcome = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), sources)
            .lookup(LyricsQuery("Nope", "Nobody"))
        assertEquals(OnlineLyricsOutcome.NoMatch, outcome)
        assertTrue(sources.all { it.calls == 1 })
    }

    // ---- vc210: query sanitiser (log-driven) ----

    @Test
    fun sanitizerStripsBomAndZeroWidthChars() {
        assertEquals(
            LyricsQuery("Blinding Lights", "the weeknd"),
            LyricsQuerySanitizer.sanitize(
                LyricsQuery("\uFEFFBlinding Lights", "\uFEFFthe weeknd")
            )
        )
        assertEquals(
            "Yellow",
            LyricsQuerySanitizer.sanitizeText("Yel\u200Blow\u200D")
        )
    }

    @Test
    fun sanitizerNormalisesUnderscoresAndDropsBracketedDownloadJunk() {
        assertEquals(
            LyricsQuery("Back In Black", "AC DC"),
            LyricsQuerySanitizer.sanitize(
                LyricsQuery("Back_In_Black (MP3_320K)", "AC_DC")
            )
        )
        assertEquals(
            "Starboy",
            LyricsQuerySanitizer.sanitizeText("Starboy (Official Visualiser)")
        )
        assertEquals(
            "Song",
            LyricsQuerySanitizer.sanitizeText("Song [www.example.com] (HD)")
        )
    }

    @Test
    fun sanitizerLeavesCleanAndLegitParentheticalStringsUntouched() {
        // Already-clean strings come out byte-identical.
        for (clean in listOf(
            "Yellow",
            "Don't Stop Me Now",
            "Song (Live)",
            "Song (Acoustic Version)",
            "Song (feat. Someone)",
            "Song (Remix)",
            "Baba Yetu (From \"Civilization IV\")"
        )) {
            assertEquals(clean, LyricsQuerySanitizer.sanitizeText(clean))
        }
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", 269),
            LyricsQuerySanitizer.sanitize(LyricsQuery("Yellow", "Coldplay", 269))
        )
    }

    @Test
    fun sanitizerCollapsesWhitespaceAndCanEmptyAJunkOnlyTitle() {
        assertEquals("a b", LyricsQuerySanitizer.sanitizeText("  a   b  "))
        assertEquals("", LyricsQuerySanitizer.sanitizeText("(MP3_320K)"))
    }

    @Test
    fun lookupSanitisesQueryBeforeSourcesAndCache() = runBlocking {
        var seen: LyricsQuery? = null
        val source = FakeSource { q ->
            seen = q
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
            .lookup(LyricsQuery("\uFEFFYellow (MP3_320K)", "Coldplay"))
        assertTrue(outcome is OnlineLyricsOutcome.Found)
        assertEquals(LyricsQuery("Yellow", "Coldplay"), seen)
    }

    // ---- vc210: user source control (order + enabled set) ----

    @Test
    fun sourcePrefsParseOrderForgivingly() {
        assertEquals(LyricsSourcePrefs.DEFAULT_ORDER, LyricsSourcePrefs.parseOrder(null))
        assertEquals(LyricsSourcePrefs.DEFAULT_ORDER, LyricsSourcePrefs.parseOrder(""))
        // Stored order wins; unknown labels drop; missing known labels are
        // appended in default order (a later build's new source appears).
        // vc215: the appended tail is the vc215 five, below the vc210 five —
        // the append rule itself is unchanged from vc210.
        assertEquals(
            listOf(
                "KuGou", "LRCLIB", "NetEase", "QQ Music", "Lyrics.ovh",
                "Limusic", "Unison", "LyricsPlus", "Lrc.Red", "YouTube"
            ),
            LyricsSourcePrefs.parseOrder("KuGou, Bogus ,LRCLIB")
        )
        assertEquals(
            "KuGou,LRCLIB,NetEase,QQ Music,Lyrics.ovh,Limusic,Unison,LyricsPlus,Lrc.Red,YouTube",
            LyricsSourcePrefs.serializeOrder(listOf("KuGou", "LRCLIB"))
        )
    }

    @Test
    fun lookupHonoursDisabledSourcesAndCustomOrder() = runBlocking {
        val lrcLib = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val kuGou = FakeSource(label = "KuGou") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val lookup = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(lrcLib, kuGou))
        val query = LyricsQuery("Yellow", "Coldplay", 270)

        // LRCLIB disabled: KuGou wins and is labelled.
        val disabledOutcome = lookup.lookup(query, disabledSources = setOf("LRCLIB"))
        assertEquals(
            "KuGou",
            (disabledOutcome as OnlineLyricsOutcome.Found).sourceLabel
        )
        assertEquals(0, lrcLib.calls)
        assertEquals(1, kuGou.calls)

        // Reordered: KuGou tried first even though LRCLIB is enabled.
        val reordered = lookup.lookup(
            LyricsQuery("Yellow", "Coldplay", 271),
            sourceOrder = listOf("KuGou", "LRCLIB")
        )
        assertEquals("KuGou", (reordered as OnlineLyricsOutcome.Found).sourceLabel)

        // Everything disabled: honest NoMatch, no source consulted.
        val callsBefore = lrcLib.calls + kuGou.calls
        val none = lookup.lookup(
            LyricsQuery("Yellow", "Coldplay", 272),
            disabledSources = setOf("LRCLIB", "KuGou")
        )
        assertEquals(OnlineLyricsOutcome.NoMatch, none)
        assertEquals(callsBefore, lrcLib.calls + kuGou.calls)
    }

    // ---- vc210: QQ Music fixtures (shapes recorded live 2026-12-06) ----

    private val qqSearchJson = """
        {
          "code": 0,
          "data": {
            "song": {
              "count": 2,
              "itemlist": [
                {"docid": "2156514", "id": "2156514", "mid": "000Z74wD1h9F10",
                 "name": "Yellow", "singer": "Coldplay"},
                {"docid": "253750515", "id": "253750515", "mid": "002Vj0HY4ZUCfL",
                 "name": "Yellow(Coldplay)[Fingerstyle]", "singer": "Daniel Padim"}
              ],
              "name": "song", "order": 0, "type": 1
            }
          },
          "subcode": 0
        }
    """.trimIndent()

    private val qqLyricJson = """
        {
          "retcode": 0, "code": 0, "subcode": 0,
          "lyric": "[ti:Yellow]\n[ar:Coldplay]\n[00:33.58]Look at the stars\n[00:36.30]Look how they shine for you"
        }
    """.trimIndent()

    @Test
    fun qqSearchParsesHitsAndLyricParsesLrc() {
        val hits = QQMusicLyricsParser.parseSearchResponse(qqSearchJson)
        assertEquals(2, hits.size)
        assertEquals("000Z74wD1h9F10", hits[0].mid)
        assertEquals("Yellow", hits[0].name)
        assertEquals("Coldplay", hits[0].singer)
        val lyric = QQMusicLyricsParser.parseLyricResponse(qqLyricJson)!!
        val content = LyricsContent.fromText(lyric)!!
        assertTrue(content.synced)
        assertEquals("Look at the stars", content.lines[0].text)
        assertEquals(33580L, content.lines[0].timeMs)
        // Unknown songmid: retcode 1101, no lyric field — an honest miss.
        assertNull(QQMusicLyricsParser.parseLyricResponse("{\"retcode\":1101,\"code\":1101}"))
        assertTrue(QQMusicLyricsParser.parseSearchResponse("not json").isEmpty())
        assertTrue(QQMusicLyricsParser.parseSearchResponse("{}").isEmpty())
    }

    @Test
    fun qqSourceSearchesSmartboxThenFetchesLyricWithReferer() = runBlocking {
        val requested = mutableListOf<Pair<String, Map<String, String>>>()
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = get(url, emptyMap())
            override suspend fun get(url: String, headers: Map<String, String>): String? {
                requested += url to headers
                return when {
                    url.contains("smartbox_new.fcg") -> qqSearchJson
                    url.contains("fcg_query_lyric_new.fcg") -> qqLyricJson
                    else -> null
                }
            }
        }
        val candidates = QQMusicSource(fetcher).search(LyricsQuery("Yellow", "Coldplay"))
        assertTrue(candidates.isNotEmpty())
        assertEquals("Yellow", candidates.first().trackName)
        assertTrue(candidates.first().toContent()!!.synced)
        assertTrue(requested.first().first.startsWith("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg"))
        assertTrue(requested.any { it.first.contains("songmid=000Z74wD1h9F10") })
        assertTrue(requested.all { it.second["Referer"]?.startsWith("https://y.qq.com") == true })
        val offline = QQMusicSource(LyricsHttpFetcher { null })
        assertTrue(offline.search(LyricsQuery("Yellow", "Coldplay")).isEmpty())
    }

    // ---- vc210: Lyrics.ovh fixtures (shapes recorded live 2026-12-06) ----

    private val lyricsOvhJson = """
        {"lyrics": "Hey Jude, don't make it bad.\nTake a sad song and make it better."}
    """.trimIndent()

    @Test
    fun lyricsOvhParsesPlainLyricsAndRejectsErrorBody() {
        val plain = LyricsOvhParser.parseResponse(lyricsOvhJson)!!
        assertTrue(plain.startsWith("Hey Jude"))
        assertNull(LyricsOvhParser.parseResponse("{\"error\": \"No lyrics found\"}"))
        assertNull(LyricsOvhParser.parseResponse("not json"))
        assertNull(LyricsOvhParser.parseResponse("{\"lyrics\": \"  \"}"))
    }

    @Test
    fun lyricsOvhSourceReturnsPlainUnsyncedCandidate() = runBlocking {
        val requested = mutableListOf<String>()
        val fetcher = LyricsHttpFetcher { url ->
            requested += url
            lyricsOvhJson
        }
        val candidates = LyricsOvhSource(fetcher)
            .search(LyricsQuery("Hey Jude", "The Beatles"))
        assertEquals(1, candidates.size)
        val content = candidates.single().toContent()!!
        assertFalse("Lyrics.ovh is plain-only and must stay unsynced", content.synced)
        assertEquals(2, content.lines.size)
        assertEquals(
            "https://api.lyrics.ovh/v1/The%20Beatles/Hey%20Jude",
            requested.single()
        )
        // No artist -> the endpoint has no title-only form -> no fetch.
        val noArtist = LyricsOvhSource(fetcher).search(LyricsQuery("Hey Jude", ""))
        assertTrue(noArtist.isEmpty())
        assertEquals(1, requested.size)
    }

    @Test
    fun lookupFallsBackToLyricsOvhLabelledAndUnsynced() = runBlocking {
        val syncedMiss = FakeSource(label = "LRCLIB") { emptyList() }
        val ovh = FakeSource(label = "Lyrics.ovh") {
            listOf(
                OnlineLyricsCandidate(
                    trackName = "Hey Jude",
                    artistName = "The Beatles",
                    plainLyrics = "Hey Jude, don't make it bad."
                )
            )
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(syncedMiss, ovh)
        ).lookup(LyricsQuery("Hey Jude", "The Beatles"))
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("Lyrics.ovh", found.sourceLabel)
        assertFalse(found.content.synced)
    }

    @Test
    fun lrcLibSourceUsesGetThenSearchAndParsesBodies() = runBlocking {
        val requested = mutableListOf<String>()
        val fetcher = LyricsHttpFetcher { url ->
            requested += url
            when {
                url.contains("/api/get") -> getJson
                url.contains("/api/search") -> searchJson
                else -> null
            }
        }
        val source = LrcLibSource(fetcher)
        val exact = source.search(LyricsQuery("Yellow", "Coldplay", 269))
        assertEquals(1, exact.size)
        assertTrue(requested.single().startsWith("https://lrclib.net/api/get"))

        requested.clear()
        val searched = source.search(LyricsQuery("Yellow", "Coldplay", null))
        assertEquals(2, searched.size)
        assertTrue(requested.single().startsWith("https://lrclib.net/api/search"))

        val offline = LrcLibSource(LyricsHttpFetcher { null })
        assertTrue(offline.search(LyricsQuery("Yellow", "Coldplay", 269)).isEmpty())
    }

    // ---- vc211: manual per-song source pick (lyrics view picker) ----

    @Test
    fun manualLookupQueriesOnlyThePickedSourceAndLabelsIt() = runBlocking {
        val lrcLib = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val netEase = FakeSource(label = "NetEase") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(lrcLib, netEase)
        ).lookupFromSource(LyricsQuery("Yellow", "Coldplay", 270), "NetEase")
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("the picked source's label is carried for the UI", "NetEase", found.sourceLabel)
        assertTrue(found.content.synced)
        assertEquals("the unpicked source must not be consulted at all", 0, lrcLib.calls)
        assertEquals(1, netEase.calls)
    }

    @Test
    fun manualLookupMissDoesNotFallBackToOtherSources() = runBlocking {
        // PLANTED-FAILURE PIN: the picked source misses while another
        // source HAS the song. If the manual path silently fell back,
        // this would come back Found (LRCLIB) — the user's pick must
        // stand: an honest NoMatch for the picked source instead.
        val picked = FakeSource(label = "NetEase") { emptyList() }
        val wouldMatch = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(wouldMatch, picked)
        ).lookupFromSource(LyricsQuery("Yellow", "Coldplay", 270), "NetEase")
        assertEquals(OnlineLyricsOutcome.NoMatch, outcome)
        assertEquals(1, picked.calls)
        assertEquals("no fallback: the matching source is never queried", 0, wouldMatch.calls)
    }

    @Test
    fun manualLookupErrorSettlesFailedWithoutFallback() = runBlocking {
        val picked = FakeSource(label = "KuGou") { throw IllegalStateException("planted: offline") }
        val wouldMatch = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(wouldMatch, picked)
        ).lookupFromSource(LyricsQuery("Yellow", "Coldplay", 270), "KuGou")
        assertEquals(OnlineLyricsOutcome.Failed, outcome)
        assertEquals(0, wouldMatch.calls)
    }

    @Test
    fun manualLookupIgnoresGlobalOrderAndDisabledPrefs() = runBlocking {
        // PLANTED-FAILURE PIN (prefs): the same prefs that make the
        // AUTOMATIC lookup skip NetEase entirely must not stop a manual
        // pick of NetEase, and the manual path takes no prefs at all —
        // there is nothing for it to write back to.
        val lrcLib = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val netEase = FakeSource(label = "NetEase") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val lookup = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(lrcLib, netEase))
        val query = LyricsQuery("Yellow", "Coldplay", 270)

        val automatic = lookup.lookup(query, disabledSources = setOf("NetEase"))
        assertEquals("LRCLIB", (automatic as OnlineLyricsOutcome.Found).sourceLabel)
        assertEquals(0, netEase.calls)

        val manual = lookup.lookupFromSource(query, "NetEase")
        assertEquals("NetEase", (manual as OnlineLyricsOutcome.Found).sourceLabel)
        assertEquals(1, netEase.calls)
        assertEquals("the manual pick never re-queries the automatic winner", 1, lrcLib.calls)
    }

    @Test
    fun manualLookupBypassesCacheAndRefetchesFromPickedSource() = runBlocking {
        // The cache already holds LRCLIB's result for this song (an
        // automatic lookup put it there). A manual pick of NetEase is
        // an explicit refetch: NetEase is queried and ITS result is
        // what comes back, labelled NetEase — the cached LRCLIB entry
        // must not be served under a NetEase pick.
        val cache = InMemoryOnlineLyricsCache()
        val lrcLib = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val netEase = FakeSource(label = "NetEase") {
            listOf(
                OnlineLyricsCandidate(
                    trackName = "Yellow",
                    artistName = "Coldplay",
                    plainLyrics = "NetEase words"
                )
            )
        }
        val lookup = OnlineLyricsLookup(cache, listOf(lrcLib, netEase))
        val query = LyricsQuery("Yellow", "Coldplay", 270)
        assertEquals("LRCLIB", (lookup.lookup(query) as OnlineLyricsOutcome.Found).sourceLabel)
        assertEquals(1, lrcLib.calls)

        val manual = lookup.lookupFromSource(query, "NetEase") as OnlineLyricsOutcome.Found
        assertEquals("NetEase", manual.sourceLabel)
        assertEquals("NetEase words", manual.content.lines.first().text)
        assertEquals(1, netEase.calls)
        assertEquals("the refetch must not touch the unpicked source", 1, lrcLib.calls)

        // The manual fetch populated the shared cache under the usual
        // key: the entry now on disk is NetEase's, labelled truthfully.
        val cached = cache.get(OnlineLyricsCacheKey.of(query))!!
        assertEquals("NetEase", cached.sourceLabel)
        assertEquals("NetEase words", cached.plainText)
    }

    @Test
    fun manualFetchServesSameSongAfterwardsButOtherSongsKeepGlobalOrder() = runBlocking {
        // Documented cache choice: after a manual fetch, an AUTOMATIC
        // lookup of the SAME song is served the manual entry from cache
        // (no network, true label); a DIFFERENT song's automatic lookup
        // still follows the global order from the first source.
        val cache = InMemoryOnlineLyricsCache()
        val lrcLib = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val netEase = FakeSource(label = "NetEase") {
            listOf(
                OnlineLyricsCandidate(
                    trackName = "Yellow",
                    artistName = "Coldplay",
                    plainLyrics = "NetEase words"
                )
            )
        }
        val lookup = OnlineLyricsLookup(cache, listOf(lrcLib, netEase))
        val songA = LyricsQuery("Yellow", "Coldplay", 270)
        lookup.lookupFromSource(songA, "NetEase")
        assertEquals(1, netEase.calls)

        val again = lookup.lookup(songA) as OnlineLyricsOutcome.Found
        assertEquals("NetEase", again.sourceLabel)
        assertEquals("cache serves it — no source is re-queried", 1, netEase.calls)
        assertEquals(0, lrcLib.calls)

        val songB = LyricsQuery("Yellow", "Coldplay", 341)
        val other = lookup.lookup(songB) as OnlineLyricsOutcome.Found
        assertEquals("LRCLIB", other.sourceLabel)
        assertEquals(1, lrcLib.calls)
    }

    @Test
    fun manualLookupUnknownLabelAndBlankQueryAreHonestNoMatch() = runBlocking {
        val source = FakeSource(label = "LRCLIB") {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val lookup = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
        assertEquals(
            OnlineLyricsOutcome.NoMatch,
            lookup.lookupFromSource(LyricsQuery("Yellow", "Coldplay", 270), "Musixmatch")
        )
        assertEquals(
            OnlineLyricsOutcome.NoMatch,
            lookup.lookupFromSource(LyricsQuery("  "), "LRCLIB")
        )
        assertEquals("neither case reaches a source", 0, source.calls)
    }

    @Test
    fun manualLookupSanitisesQueryLikeTheAutomaticPath() = runBlocking {
        var seen: LyricsQuery? = null
        val source = FakeSource(label = "NetEase") { q ->
            seen = q
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val outcome = OnlineLyricsLookup(InMemoryOnlineLyricsCache(), listOf(source))
            .lookupFromSource(LyricsQuery("\uFEFFYellow (MP3_320K)", "Coldplay"), "NetEase")
        assertTrue(outcome is OnlineLyricsOutcome.Found)
        assertEquals(LyricsQuery("Yellow", "Coldplay"), seen)
    }

    @Test
    fun enabledLabelsAreExactlyThePickerContents() {
        // Default prefs: every source, in the built-in order.
        assertEquals(
            LyricsSourcePrefs.DEFAULT_ORDER,
            LyricsSourcePrefs.enabledLabels(LyricsSourcePrefs.DEFAULT_ORDER, emptySet())
        )
        // The user's saved order wins; disabled labels drop out.
        // vc215: labels missing from the saved order are appended by
        // parseOrder (enabled), so the vc215 five appear at the end.
        assertEquals(
            listOf(
                "KuGou", "LRCLIB", "Lyrics.ovh",
                "Limusic", "Unison", "LyricsPlus", "Lrc.Red", "YouTube"
            ),
            LyricsSourcePrefs.enabledLabels(
                listOf("KuGou", "LRCLIB", "NetEase", "QQ Music", "Lyrics.ovh"),
                setOf("NetEase", "QQ Music")
            )
        )
        // A stored order string round-trips through parseOrder first.
        // vc215: the appended vc215 labels are enabled picker entries too.
        assertEquals(
            listOf(
                "NetEase", "LRCLIB", "KuGou", "Lyrics.ovh",
                "Limusic", "Unison", "LyricsPlus", "Lrc.Red", "YouTube"
            ),
            LyricsSourcePrefs.enabledLabels(
                LyricsSourcePrefs.parseOrder("NetEase,LRCLIB"),
                setOf("QQ Music")
            )
        )
        // Everything disabled: the picker is empty (and the UI hides it).
        assertEquals(
            emptyList<String>(),
            LyricsSourcePrefs.enabledLabels(
                LyricsSourcePrefs.DEFAULT_ORDER,
                LyricsSourcePrefs.DEFAULT_ORDER.toSet()
            )
        )
    }

    // ---- vc270: staggered-parallel race, deadline, plain-first ----

    private fun slowSource(
        label: String,
        delayMs: Long,
        result: () -> List<OnlineLyricsCandidate>
    ): OnlineLyricsSource = object : OnlineLyricsSource {
        override val label: String = label
        override suspend fun search(
            query: LyricsQuery
        ): List<OnlineLyricsCandidate> {
            kotlinx.coroutines.delay(delayMs)
            return result()
        }
    }

    @Test
    fun lookupRacesSourcesInParallelNotSerial() = runBlocking {
        // Three slow sources: serial would take ~1800ms, the
        // staggered race (100ms stagger) settles near the slowest
        // needed source, well under serial.
        val sources = listOf(
            slowSource("LRCLIB", 600) { emptyList() },
            slowSource("NetEase", 600) { emptyList() },
            slowSource("KuGou", 600) {
                LrcLibLyricsParser.parseSearchResponse(searchJson)
            }
        )
        val started = System.nanoTime()
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), sources, staggerMs = 100
        ).lookup(LyricsQuery("Yellow", "Coldplay", 270))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(
            "KuGou",
            (outcome as OnlineLyricsOutcome.Found).sourceLabel
        )
        assertTrue(
            "parallel race ${elapsedMs}ms must beat serial 1800ms",
            elapsedMs < 1_400
        )
    }

    @Test
    fun lookupDeadlineSettlesHonestFailedNeverForever() = runBlocking {
        val sources = listOf(
            slowSource("LRCLIB", 5_000) {
                LrcLibLyricsParser.parseSearchResponse(searchJson)
            }
        )
        val started = System.nanoTime()
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), sources,
            perSourceBudgetMs = 5_000, overallBudgetMs = 400, staggerMs = 0
        ).lookup(LyricsQuery("Yellow", "Coldplay", 270))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(OnlineLyricsOutcome.Failed, outcome)
        assertTrue("deadline ${elapsedMs}ms", elapsedMs < 2_000)
    }

    @Test
    fun lookupEarlyPlainThenProvenUpgrade() = runBlocking {
        // First source: plain-only candidate (held, shown early).
        // Second: proven synced (final upgrade).
        val plain = FakeSource(label = "Lyrics.ovh") {
            listOf(
                OnlineLyricsCandidate(
                    trackName = "Yellow",
                    artistName = "Coldplay",
                    durationSeconds = 270.0,
                    plainLyrics = (1..16).joinToString("\n") { "Yellow line number $it shining bright" }
                )
            )
        }
        val proven = slowSource("LRCLIB", 1_500) {
            LrcLibLyricsParser.parseSearchResponse(searchJson)
        }
        val early = mutableListOf<OnlineLyricsOutcome.Found>()
        val outcome = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(), listOf(plain, proven),
            staggerMs = 50
        ).lookup(
            LyricsQuery("Yellow", "Coldplay", 270),
            sourceOrder = listOf("Lyrics.ovh", "LRCLIB"),
            onEarlyFound = { early += it }
        )
        assertTrue("plain shown early", early.isNotEmpty())
        assertTrue("early is plain", !early.first().content.synced)
        val found = outcome as OnlineLyricsOutcome.Found
        assertEquals("LRCLIB", found.sourceLabel)
        assertTrue("final upgraded to synced", found.content.synced)
    }
}
