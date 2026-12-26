package com.drdisagree.teledrive.core.media

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc215: the five new online lyrics sources (Limusic, Unison,
 * LyricsPlus, Lrc.Red, YouTube), the word-timing model they feed
 * (enhanced-LRC parsing/serialising), the prefs migration that
 * appends them below the user's existing order, and the per-source
 * time budget. Fixtures are REAL response bodies captured from the
 * live services during the round's admission tests (2026-12-07),
 * trimmed to the first lines/hits; no live network here.
 */
class OnlineLyricsVc215Test {

    private val limusicJson = """
{"video_id": "ZD6rXLXZOEI", "origin": "boidu", "revision": 990, "lines": [{"time_ms": 14157, "end_time_ms": 14962, "text": "white shirt", "words": [{"text": "white ", "start_ms": 14157, "end_ms": 14509}, {"text": "shirt", "start_ms": 14515, "end_ms": 14962}], "agent": "v1"}, {"time_ms": 15330, "end_time_ms": 17688, "text": "now red my bloody nose", "words": [{"text": "now ", "start_ms": 15330, "end_ms": 15599}, {"text": "red ", "start_ms": 15702, "end_ms": 16047}, {"text": "my ", "start_ms": 16198, "end_ms": 16547}, {"text": "bloo", "start_ms": 16630, "end_ms": 17037}, {"text": "dy ", "start_ms": 17098, "end_ms": 17315}, {"text": "nose", "start_ms": 17315, "end_ms": 17688}], "agent": "v1"}]}
    """.trimIndent()
    private val unisonJson = """
{"success": true, "data": {"id": 12423, "videoId": "9qnqYL0eNNI", "song": "Yellow", "artist": "Coldplay", "album": "Parachutes", "lyrics": "<tt><body><div><p begin=\"0:33.642\" end=\"0:35.909\" itunes:key=\"L1\" ttm:agent=\"v1\" composer:groupId=\"g1\" composer:instanceIdx=\"0\" composer:templateLineIdx=\"0\"><span begin=\"0:33.642\" end=\"0:33.958\">Look</span> <span begin=\"0:33.958\" end=\"0:34.278\">at</span> <span begin=\"0:34.278\" end=\"0:34.577\">the</span> <span begin=\"0:34.577\" end=\"0:35.909\">stars</span></p><p begin=\"0:36.381\" end=\"0:40.029\" itunes:key=\"L2\" ttm:agent=\"v1\" composer:groupId=\"g1\" composer:instanceIdx=\"0\" composer:templateLineIdx=\"1\"><span begin=\"0:36.381\" end=\"0:36.697\">Look</span> <span begin=\"0:36.697\" end=\"0:37.045\">how</span> <span begin=\"0:37.045\" end=\"0:37.362\">they</span> <span begin=\"0:37.362\" end=\"0:38.079\">shine</span> <span begin=\"0:38.079\" end=\"0:39.129\">for</span> <span begin=\"0:39.129\" end=\"0:40.029\">you</span></p></div></body></tt>", "format": "ttml", "language": "en", "syncType": "richsync", "score": 4, "effectiveScore": 1, "voteCount": 4, "confidence": "medium", "hidden": false, "submitter": {"keyId": "a0056c300d2bf3ee4f720e27804c45e862b5af9f7050fab35d3a60750eae4740", "reputation": 1, "displayName": "AKoreanDumpling", "tier": null, "level": 2, "levelProgress": 0.16, "badgeCount": 4, "topBadge": {"key": "verified-contributor", "name": "Verified Contributor", "tier": 1}, "featured": [{"key": "first-responder", "name": "First Responder", "tier": 1}, {"key": "early-adopter", "name": "Early Adopter"}], "avatarUrl": "https://cdn.discordapp.com/avatars/1225339458182709252/5cd2c3b6f70c5e6032c0f23b4bc08640.png?size=128"}, "fulfilled": {"demand": 1, "requestCount": 1, "fulfilledAt": 1791655266}, "createdAt": 1791655266, "userVote": null, "matchedBy": "song_artist"}}
    """.trimIndent()
    private val lyricsPlusJson = """
{"type": "Word", "metadata": {"source": "QQ Music", "songWriters": [], "leadingSilence": "0.000", "agents": {"voice1": {"type": "person", "name": "Lyrics by", "alias": "v1"}}, "songParts": [{"name": "", "time": 2248, "duration": 190946}]}, "lyrics": [{"time": 2248, "duration": 1391, "text": "Finneas O'Connell/Billie Eilish O'Connell/Khalid Robinson", "syllabus": [{"time": 2248, "duration": 107, "text": "Finneas"}, {"time": 2355, "duration": 107, "text": " "}, {"time": 2462, "duration": 107, "text": "O'Connell"}, {"time": 2569, "duration": 107, "text": "/"}, {"time": 2676, "duration": 107, "text": "Billie"}, {"time": 2783, "duration": 107, "text": " "}, {"time": 2890, "duration": 107, "text": "Eilish"}, {"time": 2997, "duration": 107, "text": " "}, {"time": 3104, "duration": 107, "text": "O'Connell"}, {"time": 3211, "duration": 107, "text": "/"}, {"time": 3318, "duration": 107, "text": "Khalid"}, {"time": 3425, "duration": 107, "text": " "}, {"time": 3532, "duration": 107, "text": "Robinson"}], "element": {"key": "", "singer": "v1", "songPartIndex": 0}}, {"time": 5488, "duration": 732, "text": "Billie Eilish/Khalid：", "syllabus": [{"time": 5488, "duration": 196, "text": "Billie "}, {"time": 5684, "duration": 208, "text": "Eilish/"}, {"time": 5892, "duration": 328, "text": "Khalid："}], "element": {"key": "", "singer": "v1", "songPartIndex": 0}}, {"time": 21023, "duration": 1591, "text": "Thought I found a way", "syllabus": [{"time": 21023, "duration": 223, "text": "Thought "}, {"time": 21246, "duration": 226, "text": "I "}, {"time": 21472, "duration": 286, "text": "found "}, {"time": 21758, "duration": 271, "text": "a "}, {"time": 22029, "duration": 585, "text": "way"}], "element": {"key": "", "singer": "v1", "songPartIndex": 0}}]}
    """.trimIndent()
    private val lyricsPlusIdolJson = """
{"type": "Word", "metadata": {"source": "Apple", "sourceUrl": "https://lrc.red/s/JPP302300335", "title": "Idol", "artist": "YOASOBI", "album": "E-SIDE 3", "songWriters": ["Konnie Aoki", "Ayase"], "agents": {"v1": {"type": "person", "name": "", "alias": "v1"}}, "songParts": [{"name": "", "time": 571, "duration": 11260, "divIndex": 0}, {"name": "", "time": 11831, "duration": 2502, "divIndex": 1}, {"name": "", "time": 17145, "duration": 11547, "divIndex": 2}, {"name": "", "time": 28692, "duration": 11533, "divIndex": 3}, {"name": "", "time": 40225, "duration": 14512, "divIndex": 4}, {"name": "", "time": 54737, "duration": 23288, "divIndex": 5}, {"name": "", "time": 78592, "duration": 22448, "divIndex": 6}, {"name": "", "time": 101040, "duration": 23133, "divIndex": 7}, {"name": "", "time": 124911, "duration": 25222, "divIndex": 8}, {"name": "", "time": 151252, "duration": 13494, "divIndex": 9}, {"name": "", "time": 164746, "duration": 29195, "divIndex": 10}], "language": "en", "totalDuration": "3:33.234"}, "lyrics": [{"time": 571, "duration": 2460, "text": "Couldn't beat her smile, it stirred up all the media", "syllabus": [{"time": 571, "duration": 263, "text": "Couldn't "}, {"time": 834, "duration": 262, "text": "beat "}, {"time": 1096, "duration": 263, "text": "her "}, {"time": 1359, "duration": 262, "text": "smile, "}, {"time": 1621, "duration": 151, "text": "it "}, {"time": 1772, "duration": 151, "text": "stirred "}, {"time": 1923, "duration": 151, "text": "up "}, {"time": 2074, "duration": 151, "text": "all "}, {"time": 2225, "duration": 151, "text": "the "}, {"time": 2376, "duration": 655, "text": "media"}], "element": {"key": "L1", "singer": "v1", "songPartIndex": 0}}]}
    """.trimIndent()
    private val lrcRedSearchJson = """
{"hits": [{"isrc": "USUM71804190", "title": "Lovely (Bonus Track)", "artist": "Billie Eilish, Khalid", "album": "dont smile at me (Expanded Edition)", "year": 2018, "duration": 200.187, "cover": "https://lrc.red/s/USUM71804190.webp"}, {"isrc": "BEP692000079", "title": "Lovely (Billie Eilish cover)", "artist": "Aqua Riyaz", "album": "Lovely (Billie Eilish cover) - Single", "year": 2022, "duration": 198.621, "cover": "https://lrc.red/s/BEP692000079.webp"}]}
    """.trimIndent()
    private val lrcRedLrc = """
[ti:Lovely (Bonus Track)]
[ar:Billie Eilish, Khalid]
[al:dont smile at me (Expanded Edition)]
[length:03:20]

[00:20.78]<00:20.78>Thought <00:21.09>I <00:21.36>found <00:21.63>a <00:21.93>way <00:22.69>
[00:24.82]<00:24.82>Thought <00:25.24>I <00:25.51>found <00:25.78>a <00:26.06>way <00:26.60>out <00:27.11>
[00:27.03]<00:27.03>(Found) <00:28.51>
    """.trimIndent()
    private val youTubeSearchJson = """
{"contents": {"musicShelfRenderer": {"contents": [{"musicResponsiveListItemRenderer": {"overlay": {"musicItemThumbnailOverlayRenderer": {"background": {"verticalGradient": {"gradientLayerColors": ["3422552064", "3422552064"]}}, "content": {"musicPlayButtonRenderer": {"playNavigationEndpoint": {"clickTrackingParams": "CO8CEMjeAiITCMai2czOv5gDFdDY5wMdHSAJ-MoBBE6QRxg=", "watchEndpoint": {"videoId": "MMfpp0-lnw4", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_ATV"}}}}, "playIcon": {"iconType": "PLAY_ARROW"}, "pauseIcon": {"iconType": "PAUSE"}, "iconColor": 4294967295, "backgroundColor": 0, "activeBackgroundColor": 0, "loadingIndicatorColor": 14745645, "playingIcon": {"iconType": "VOLUME_UP"}, "iconLoadingColor": 0, "activeScaleFactor": 1, "buttonSize": "MUSIC_PLAY_BUTTON_SIZE_SMALL", "rippleTarget": "MUSIC_PLAY_BUTTON_RIPPLE_TARGET_SELF", "accessibilityPlayData": {"accessibilityData": {"label": "Play lovely - Billie Eilish"}}, "accessibilityPauseData": {"accessibilityData": {"label": "Pause lovely - Billie Eilish"}}}}, "contentPosition": "MUSIC_ITEM_THUMBNAIL_OVERLAY_CONTENT_POSITION_CENTERED", "displayStyle": "MUSIC_ITEM_THUMBNAIL_OVERLAY_DISPLAY_STYLE_PERSISTENT"}}, "flexColumns": [{"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "lovely", "navigationEndpoint": {"clickTrackingParams": "CN8CEOFnGAAiEwjGotnMzr-YAxXQ2OcDHR0gCfiaAQMQ9CTKAQROkEcY", "watchEndpoint": {"videoId": "MMfpp0-lnw4", "playerParams": "0gcJCTsC0OBS9m0t", "watchEndpointMusicSupportedConfigs": {"watchEndpointMusicConfig": {"musicVideoType": "MUSIC_VIDEO_TYPE_ATV"}}}}}]}, "displayPriority": "MUSIC_RESPONSIVE_LIST_ITEM_COLUMN_DISPLAY_PRIORITY_HIGH"}}, {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Billie Eilish", "navigationEndpoint": {"clickTrackingParams": "CN8CEOFnGAAiEwjGotnMzr-YAxXQ2OcDHR0gCfjKAQROkEcY", "browseEndpoint": {"browseId": "UCERrDZ8oN0U_n9MphMKERcg", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}}}}}, {"text": " & "}, {"text": "Khalid", "navigationEndpoint": {"clickTrackingParams": "CN8CEOFnGAAiEwjGotnMzr-YAxXQ2OcDHR0gCfjKAQROkEcY", "browseEndpoint": {"browseId": "UCnfeNQJ7TgUCPCBD0q5Zh-Q", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ARTIST"}}}}}, {"text": " • "}, {"text": "lovely", "navigationEndpoint": {"clickTrackingParams": "CN8CEOFnGAAiEwjGotnMzr-YAxXQ2OcDHR0gCfjKAQROkEcY", "browseEndpoint": {"browseId": "MPREb_6HPBhVgaSYO", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ALBUM"}}}}}, {"text": " • "}, {"text": "3:21"}]}, "displayPriority": "MUSIC_RESPONSIVE_LIST_ITEM_COLUMN_DISPLAY_PRIORITY_HIGH"}}, {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "4.5B plays"}]}, "displayPriority": "MUSIC_RESPONSIVE_LIST_ITEM_COLUMN_DISPLAY_PRIORITY_HIGH"}}], "playlistItemData": {"videoId": "MMfpp0-lnw4"}, "flexColumnDisplayStyle": "MUSIC_RESPONSIVE_LIST_ITEM_FLEX_COLUMN_DISPLAY_STYLE_TWO_LINE_STACK", "itemHeight": "MUSIC_RESPONSIVE_LIST_ITEM_HEIGHT_TALL"}}]}}}
    """.trimIndent()
    private val youTubeNextJson = """
{"contents": {"tabs": [{"tabRenderer": {"endpoint": {"browseEndpoint": {"browseId": "MPLYt_6HPBhVgaSYO-1"}}}}]}}
    """.trimIndent()
    private val youTubeBrowseJson = """
{"contents": {"x": {"timedLyricsData": [{"lyricLine": "♪", "cueRange": {"startTimeMilliseconds": "0", "endTimeMilliseconds": "20870", "metadata": {"id": "0"}}}, {"lyricLine": "Thought I found a way", "cueRange": {"startTimeMilliseconds": "20870", "endTimeMilliseconds": "22530", "metadata": {"id": "1"}}}, {"lyricLine": "Thought I found a way out (found)", "cueRange": {"startTimeMilliseconds": "24990", "endTimeMilliseconds": "28270", "metadata": {"id": "2"}}}]}}}
    """.trimIndent()

    private val unisonMissJson = """
        {"success":false,"error":"Lyrics not found","code":"NOT_FOUND","hint":"Couldn't find lyrics for this. Try a different search, or be the first to submit them."}
    """.trimIndent()

    // ---- word-timing model -------------------------------------------------

    @Test
    fun enhancedLrcParsesWordTags() {
        val content = LyricsContent.fromText(lrcRedLrc)
        assertNotNull(content)
        assertTrue(content!!.synced)
        val line = content.lines.first { it.text.startsWith("Thought I found a way") }
        val words = line.words
        assertNotNull(words)
        assertEquals("Thought ", words!![0].text)
        assertEquals(20_780L, words[0].startMs)
        assertEquals(21_090L, words[1].startMs)
        // eLRC semantics: a word runs to the next tag.
        assertEquals(21_090L, words[0].endMs)
    }

    @Test
    fun plainLrcHasNoFabricatedWords() {
        val content = LyricsContent.fromText("[00:01.00]Hello world\n[00:02.00]I <3 this song")
        assertNotNull(content)
        assertTrue(content!!.lines.all { it.words == null })
        assertEquals("I <3 this song", content.lines[1].text)
    }

    @Test
    fun enhancedLrcTextRoundTripsWordTimings() {
        val lines = listOf(
            LyricLine(1_000L, "One two", listOf(LyricWord(1_000L, 1_400L, "One "), LyricWord(1_400L, 2_000L, "two"))),
            LyricLine(3_000L, "Three")
        )
        val parsed = LyricsContent.fromText(LyricsContent.enhancedLrcText(lines))
        assertNotNull(parsed)
        assertEquals(lines[0].words, parsed!!.lines[0].words)
        assertEquals("One two", parsed.lines[0].text)
        assertNull(parsed.lines[1].words)
    }

    // ---- Limusic -------------------------------------------------------------

    @Test
    fun limusicParsesWordTimedAnswer() {
        val synced = LimusicLyricsParser.parseAnswer(limusicJson)
        assertNotNull(synced)
        val content = LyricsContent.fromText(synced!!)
        assertNotNull(content)
        val line = content!!.lines.first { it.text.contains("white shirt") }
        assertNotNull(line.words)
        assertEquals(14_157L, line.words!![0].startMs)
    }

    @Test
    fun limusicInstrumentalParsesToNothing() {
        assertNull(LimusicLyricsParser.parseAnswer("""{"instrumental":true,"lines":[]}"""))
    }

    @Test
    fun limusicNeverAsksWithoutADuration() = runBlocking {
        val source = LimusicSource(LyricsHttpFetcher { fail("network must not be called"); null })
        assertTrue(source.search(LyricsQuery("Lovely", "Billie Eilish")).isEmpty())
        Unit
    }

    // ---- Unison --------------------------------------------------------------

    @Test
    fun unisonParsesTtmlAnswerWithSubmitterCredit() = runBlocking {
        val source = UnisonSource(LyricsHttpFetcher { unisonJson })
        val candidates = source.search(LyricsQuery("Yellow", "Coldplay", 269))
        assertEquals(1, candidates.size)
        val candidate = candidates.single()
        assertEquals("Unison submission by AKoreanDumpling", candidate.credit)
        val content = candidate.toContent()
        assertNotNull(content)
        assertTrue(content!!.synced)
        assertTrue(content.lines.any { it.words != null })
        assertEquals(candidate.credit, content.credit)
    }

    @Test
    fun unisonMissParsesToNothing() {
        assertNull(UnisonLyricsParser.parseResponse(unisonMissJson))
    }

    @Test
    fun unisonCreditSurvivesTheCache() = runBlocking {
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            listOf(UnisonSource(LyricsHttpFetcher { unisonJson }))
        )
        val query = LyricsQuery("Yellow", "Coldplay", 269)
        val first = lookup.lookup(query)
        assertTrue(first is OnlineLyricsOutcome.Found)
        assertEquals(
            "Unison submission by AKoreanDumpling",
            (first as OnlineLyricsOutcome.Found).content.credit
        )
        val second = lookup.lookup(query)
        assertTrue(second is OnlineLyricsOutcome.Found)
        assertEquals(
            "Unison submission by AKoreanDumpling",
            (second as OnlineLyricsOutcome.Found).content.credit
        )
    }

    // ---- LyricsPlus ------------------------------------------------------------

    @Test
    fun lyricsPlusParsesKpoeWordTimings() {
        val candidate = LyricsPlusLyricsParser.parseResponse(lyricsPlusJson)
        assertNotNull(candidate)
        val content = candidate!!.toContent()
        assertNotNull(content)
        val line = content!!.lines.first { it.text == "Thought I found a way" }
        assertNotNull(line.words)
        assertEquals(21_023L, line.words!![0].startMs)
    }

    @Test
    fun lyricsPlusReadsTheMatchedTracksLength() {
        val candidate = LyricsPlusLyricsParser.parseResponse(lyricsPlusIdolJson)
        assertNotNull(candidate)
        assertEquals(213.234, candidate!!.durationSeconds!!, 0.001)
    }

    // ---- Lrc.Red -----------------------------------------------------------------

    @Test
    fun lrcRedPicksTheClosestHitInsideTolerance() {
        val hits = LrcRedLyricsParser.parseSearchResponse(lrcRedSearchJson)
        assertEquals(2, hits.size)
        assertEquals("USUM71804190", LrcRedLyricsParser.pickHit(hits, 200)?.isrc)
        // A length far from every filed cut rejects them all (Limusic's rule).
        assertNull(LrcRedLyricsParser.pickHit(hits, 150))
        // No known length: the first hit stands.
        assertEquals("USUM71804190", LrcRedLyricsParser.pickHit(hits, null)?.isrc)
    }

    @Test
    fun lrcRedServesTheLyricFileVerbatim() = runBlocking {
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = get(url, emptyMap())
            override suspend fun get(url: String, headers: Map<String, String>): String? =
                if (url.contains("search.json")) lrcRedSearchJson else lrcRedLrc
        }
        val candidates = LrcRedSource(fetcher)
            .search(LyricsQuery("Lovely", "Billie Eilish, Khalid", 200))
        assertEquals(1, candidates.size)
        assertEquals(lrcRedLrc, candidates.single().syncedLyrics)
    }

    // ---- YouTube Music -------------------------------------------------------------

    @Test
    fun youTubeParsersReadTheInnertubeShapes() {
        val hits = YouTubeLyricsParser.parseSearchResponse(youTubeSearchJson)
        assertEquals(1, hits.size)
        assertEquals("MMfpp0-lnw4", hits[0].videoId)
        assertEquals("lovely", hits[0].title)
        assertTrue(hits[0].artist.contains("Billie Eilish"))
        assertEquals(201.0, hits[0].durationSeconds!!, 0.001)
        assertEquals("MPLYt_6HPBhVgaSYO-1", YouTubeLyricsParser.parseLyricsBrowseId(youTubeNextJson))
        val lines = YouTubeLyricsParser.parseTimedLyrics(youTubeBrowseJson)
        assertEquals(3, lines.size)
        assertEquals("Thought I found a way", lines[1].text)
        assertEquals(20_870L, lines[1].timeMs)
    }

    @Test
    fun youTubeSourceRunsSearchNextBrowse() = runBlocking {
        val fetcher = object : LyricsHttpFetcher {
            override suspend fun get(url: String): String? = null
            override suspend fun post(url: String, body: String, headers: Map<String, String>): String? =
                when {
                    url.contains("/search") -> youTubeSearchJson
                    url.contains("/next") -> youTubeNextJson
                    url.contains("/browse") -> youTubeBrowseJson
                    else -> null
                }
        }
        val candidates = YouTubeMusicSource(fetcher)
            .search(LyricsQuery("Lovely", "Billie Eilish", 200))
        assertEquals(1, candidates.size)
        val content = candidates.single().toContent()
        assertNotNull(content)
        assertTrue(content!!.synced)
        assertTrue(content.lines.any { it.text == "Thought I found a way" })
    }

    // ---- prefs migration -------------------------------------------------------------

    @Test
    fun newSourcesAppendBelowAnExistingOrder() {
        val order = LyricsSourcePrefs.parseOrder("QQ Music,LRCLIB")
        assertEquals(
            listOf(
                "QQ Music", "LRCLIB", "Unison", "Limusic", "LyricsPlus",
                "Lrc.Red", "NetEase", "KuGou", "YouTube", "Lyrics.ovh"
            ),
            order
        )
        // vc271: a fresh install's default is synced-first —
        // word-timed sources on top, plain-only Lyrics.ovh last.
        assertEquals(
            listOf("Unison", "Limusic", "LyricsPlus", "Lrc.Red", "LRCLIB"),
            LyricsSourcePrefs.parseOrder("").take(5)
        )
        assertEquals(
            "Lyrics.ovh",
            LyricsSourcePrefs.parseOrder("").last()
        )
        // A stored order identical to the pre-vc271 default was
        // never a user choice: it migrates to synced-first.
        assertEquals(
            LyricsSourcePrefs.DEFAULT_ORDER,
            LyricsSourcePrefs.parseOrder(
                "LRCLIB,NetEase,KuGou,QQ Music,Lyrics.ovh," +
                    "Limusic,Unison,LyricsPlus,Lrc.Red,YouTube"
            )
        )
        // Serialising a parsed order is a fixed point.
        assertEquals(order, LyricsSourcePrefs.parseOrder(LyricsSourcePrefs.serializeOrder(order)))
    }

    // ---- per-source budget (Limusic stability lesson) ---------------------------------

    private class HangingSource(override val label: String) : OnlineLyricsSource {
        override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
            delay(10_000)
            return emptyList()
        }
    }

    @Test
    fun aStalledSourceCannotHoldBackTheWalk() = runBlocking {
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            listOf(HangingSource("Stalled"), UnisonSource(LyricsHttpFetcher { unisonJson })),
            perSourceBudgetMs = 150
        )
        val outcome = lookup.lookup(LyricsQuery("Yellow", "Coldplay", 269))
        assertTrue(outcome is OnlineLyricsOutcome.Found)
        assertEquals("Unison", (outcome as OnlineLyricsOutcome.Found).sourceLabel)
    }

    @Test
    fun aStalledOnlySourceSettlesAsFailedNotForever() = runBlocking {
        val lookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            listOf(HangingSource("Stalled")),
            perSourceBudgetMs = 150
        )
        assertEquals(
            OnlineLyricsOutcome.Failed,
            lookup.lookup(LyricsQuery("Yellow", "Coldplay", 269))
        )
    }
}
