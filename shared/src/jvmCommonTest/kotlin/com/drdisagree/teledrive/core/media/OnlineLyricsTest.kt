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
                    plainText = "cached line"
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
}
