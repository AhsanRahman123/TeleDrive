package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.AppStoragePaths
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * vc191 S8 (vc190 test Note 16): ONLINE lyrics lookup — the fallthrough for
 * audio whose file carries NO embedded lyrics (and no sidecar / companion
 * `.lrc`). The embedded path in [EmbeddedLyrics] is untouched and always
 * wins; this layer is only ever consulted after it produced nothing.
 *
 * Order of truth:
 * 1. embedded / sidecar / companion lyrics (existing vc189 paths, unchanged)
 * 2. the on-disk cache of a previous online fetch (no network)
 * 3. online sources behind [OnlineLyricsSource], tried IN ORDER until one
 *    returns a match (vc209, Pranto's vc208 Note 4 — multiple sources with
 *    fallback): LRCLIB first, then NetEase Cloud Music, then KuGou. All
 *    three are free, keyless, plain HTTPS GETs, and all serve SYNCED (LRC
 *    timestamped) lyrics, which feed the existing synced display exactly
 *    like embedded SYLT/LRC text does. (Musixmatch and Genius were
 *    evaluated and rejected: both need an API key/token, and Musixmatch's
 *    free tier carries no synced lyrics at all. QQ Music's public search
 *    answered once from this network and then returned empty result sets,
 *    and its lyric endpoint stayed unproven — not wired. See the vc209
 *    slice note for the per-source evidence.)
 *
 * vc210 additions:
 * - The user controls the source set himself in Settings (his explicit
 *   ask): each source can be enabled/disabled and the try-order changed;
 *   the choice persists in UserPreferences and [OnlineLyricsLookup.lookup]
 *   honours it via [LyricsSourcePrefs] (cache and label behaviour are
 *   unchanged — the cache is still consulted first).
 * - Two more keyless sources, added only after LIVE tests from the build
 *   network returned correct lyrics (2026-12-06): QQ Music via a
 *   DIFFERENT path than vc209 tried (smartbox search + the
 *   fcg_query_lyric_new lyric endpoint — synced LRC, repeatable across
 *   runs), and Lyrics.ovh (plain UNSYNCED lyrics only; it enters through
 *   the model's existing plain-lyrics path and is labelled like every
 *   other source, so it is tried last).
 * - Every query passes through [LyricsQuerySanitizer] first: field logs
 *   showed lookups built from raw filename-derived metadata — BOM /
 *   zero-width prefixes, underscores instead of spaces, bracketed
 *   download junk like "(MP3_320K)" / "(Official Visualiser)" — which
 *   plausibly caused some NoMatch outcomes (effect size unproven until
 *   the phone test).
 *
 * Fetched lyrics are always labelled with their source (see
 * [OnlineLyricsOutcome.Found.sourceLabel]) and are never presented as
 * embedded. No match, offline, or a source error all settle to an honest
 * terminal outcome — never a fabricated or partially scraped substitute.
 */

/** What to look up: a track title, an artist (may be blank), a duration. */
data class LyricsQuery(
    val track: String,
    val artist: String = "",
    val durationSeconds: Int? = null
) {
    val isBlank: Boolean get() = track.isBlank()

    /**
     * vc200 Item 3: prefer the file's own tag identity over the
     * filename-derived one. A tagged title replaces the derived track and
     * a tagged artist replaces the derived artist; a field the tags do
     * not carry keeps the filename derivation, and the duration (which
     * tags here do not supply) always survives.
     */
    fun withTagIdentity(identity: TagIdentity?): LyricsQuery {
        if (identity == null || identity.isEmpty) return this
        return copy(
            track = identity.title?.trim()?.takeIf { it.isNotBlank() } ?: track,
            artist = identity.artist?.trim()?.takeIf { it.isNotBlank() } ?: artist
        )
    }

    companion object {
        /**
         * Derives a query from a file/entry name — the only identity the
         * player reliably has (DriveFile carries no artist/title tags).
         * Handles the shapes his YouTube-sourced library actually uses:
         * "Artist - Title.ext", "01 - Artist - Title.ext", "Title.ext",
         * and strips bracketed upload junk ("(Official Video)", "[HD]").
         */
        fun fromFileName(fileName: String, durationMs: Long? = null): LyricsQuery {
            var base = fileName.substringAfterLast('/').substringAfterLast('\\')
                .substringBeforeLast('.', fileName.substringAfterLast('/').substringAfterLast('\\'))
                .trim()
            base = base.replace(Regex("""^\d{1,3}\s*[-._]\s*"""), "") // leading track number
            base = stripBracketJunk(base)
            val parts = base.split(Regex("""\s+-\s+"""), limit = 3)
                .map { it.trim() }.filter { it.isNotEmpty() }
            val (artist, track) = when {
                parts.size >= 3 -> parts[1] to parts[2]
                parts.size == 2 -> parts[0] to parts[1]
                else -> "" to (parts.firstOrNull() ?: "")
            }
            return LyricsQuery(
                track = track,
                artist = artist,
                durationSeconds = durationMs?.let { (it / 1000).toInt() }?.takeIf { it > 0 }
            )
        }

        private val JUNK_WORDS = listOf(
            "official", "video", "audio", "lyric", "lyrics", "hd", "4k", "mv",
            "music video", "visualizer", "remaster", "remastered"
        )

        private fun stripBracketJunk(name: String): String {
            val bracketed = Regex("""[\(\[]([^\(\)\[\]]*)[\)\]]""")
            return bracketed.replace(name) { match ->
                val inner = match.groupValues[1].lowercase()
                if (JUNK_WORDS.any { inner.contains(it) }) " " else match.value
            }.replace(Regex("""\s+"""), " ").trim()
        }
    }
}

/**
 * vc210 (log-driven): a CONSERVATIVE cleanup of the track/artist strings a
 * lookup is built from. Field logs showed queries carrying raw
 * filename-derived junk — a BOM prefix ("\ufeffthe weekend…"), underscores
 * instead of spaces, and bracketed download suffixes ("(MP3_320K)",
 * "(Official Visualiser)") — none of which a lyrics source can match.
 *
 * The rules are deliberately narrow, and a string that is already clean
 * comes out byte-identical:
 * 1. invisible characters are removed (BOM U+FEFF, zero-width space /
 *    non-joiner / joiner, word joiner, soft hyphen);
 * 2. a bracketed segment — `(...)` or `[...]` — is dropped ONLY when its
 *    text names download/quality/uploader junk (see [BRACKET_JUNK]):
 *    "official", "video"/"visualiser", "lyric(s)", "hd"/"4k", format or
 *    bitrate tokens ("mp3", "320k", "kbps", "flac"…), a URL, or
 *    "download". A legit parenthetical — "(Live)", "(Acoustic)",
 *    "(feat. …)", "(Remix)" — does NOT match any of those and is kept;
 * 3. underscores become spaces (a filename artefact; real titles in the
 *    log-derived queries do not carry them);
 * 4. whitespace runs collapse to one space and the ends are trimmed.
 *
 * Nothing else is touched: no case changes, no punctuation stripping, no
 * trailing-suffix guessing outside brackets.
 */
object LyricsQuerySanitizer {

    fun sanitize(query: LyricsQuery): LyricsQuery =
        query.copy(
            track = sanitizeText(query.track),
            artist = sanitizeText(query.artist)
        )

    fun sanitizeText(value: String): String {
        var text = value.filterNot { it in INVISIBLE_CHARS }
        text = BRACKETED.replace(text) { match ->
            val inner = match.groupValues[1].replace('_', ' ').lowercase()
            if (BRACKET_JUNK.any { inner.contains(it) }) " " else match.value
        }
        text = text.replace('_', ' ')
        return text.replace(Regex("""\s+"""), " ").trim()
    }

    private val INVISIBLE_CHARS = setOf(
        '\uFEFF', // byte order mark
        '\u200B', // zero width space
        '\u200C', // zero width non-joiner
        '\u200D', // zero width joiner
        '\u2060', // word joiner
        '\u00AD' // soft hyphen
    )

    private val BRACKETED = Regex("""[\(\[]([^\(\)\[\]]*)[\)\]]""")

    /**
     * Substrings that mark a bracketed segment as download junk. Kept
     * narrow on purpose: every entry was either seen in the field log or
     * is the same class as [LyricsQuery.JUNK_WORDS]; a plain word like
     * "live", "remix" or "acoustic" must never appear here.
     */
    private val BRACKET_JUNK = listOf(
        "official", "video", "visualiser", "visualizer", "lyric", "lyrics",
        "hd", "4k", "mv", "music video", "audio",
        "mp3", "flac", "wav", "kbps", "320k", "256k", "128k",
        "download", "www.", ".com", ".net", ".io"
    )
}

/**
 * vc210: the user's own source control (Settings → Playback → Online
 * lyrics sources). The persisted form is deliberately plain data so the
 * shared model needs no media imports: the try-order is the source
 * LABELS joined with commas ("" = the default order below) and the
 * disabled set is a set of labels. Parsing is forgiving in exactly one
 * direction: unknown labels are dropped, and any known label missing
 * from a stored order is appended in default order — so a source added
 * by a later build appears (enabled, last) instead of vanishing.
 */
object LyricsSourcePrefs {

    /** Every known source label, in the built-in fallback order. */
    val DEFAULT_ORDER: List<String> =
        listOf("LRCLIB", "NetEase", "KuGou", "QQ Music", "Lyrics.ovh")

    fun parseOrder(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return DEFAULT_ORDER
        val parsed = stored.split(',')
            .map { it.trim() }
            .filter { it in DEFAULT_ORDER }
            .distinct()
        return parsed + DEFAULT_ORDER.filter { it !in parsed }
    }

    fun serializeOrder(order: List<String>): String =
        parseOrder(order.joinToString(",")).joinToString(",")

    /**
     * vc211: the labels the in-player source picker may offer — the
     * user's saved order with the disabled labels removed, nothing else.
     * This is the ONLY prefs input the manual per-song pick consults;
     * the pick itself never writes order/disabled back.
     */
    fun enabledLabels(order: List<String>, disabled: Set<String>): List<String> =
        parseOrder(order.joinToString(",")).filter { it !in disabled }

    /**
     * The effective source list for one lookup: [sources] filtered to the
     * enabled labels and reordered to [order]. Sources whose label is not
     * known to [DEFAULT_ORDER] keep their relative order at the end.
     */
    fun orderedEnabled(
        sources: List<OnlineLyricsSource>,
        order: List<String>,
        disabled: Set<String>
    ): List<OnlineLyricsSource> {
        val enabled = sources.filter { it.label !in disabled }
        val byLabel = enabled.groupBy { it.label }
        val ordered = order.flatMap { label -> byLabel[label].orEmpty() }
        val rest = enabled.filter { it.label !in order }
        return ordered + rest
    }
}

/** Normalised comparison form: lowercase, punctuation collapsed to spaces. */
internal fun normalizeLyricsText(value: String): String =
    value.lowercase()
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .trim()
        .replace(Regex("""\s+"""), " ")

/** One candidate from an online source; either text may be absent. */
data class OnlineLyricsCandidate(
    val trackName: String,
    val artistName: String,
    val durationSeconds: Double? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
) {
    /**
     * The candidate's lyrics as display content: SYNCED text first (the
     * primary online route — it feeds the existing highlight/auto-scroll
     * display), plain text only when no synced text exists. Synced text
     * that fails to parse as timed lines is never relabelled synced.
     */
    fun toContent(): LyricsContent? {
        syncedLyrics?.takeIf { it.isNotBlank() }
            ?.let { LyricsContent.fromText(it) }
            ?.takeIf { it.synced }
            ?.let { return it }
        val plain = plainLyrics?.takeIf { it.isNotBlank() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
            ?: return null
        return LyricsContent.fromText(plain)
    }
}

/** One keyless online lyrics source. Implementations never throw. */
interface OnlineLyricsSource {
    /** Human-facing source name used for the honest UI label, e.g. "LRCLIB". */
    val label: String

    /** Raw candidates for [query]; empty on no match / offline / error. */
    suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate>
}

/** Plain HTTPS GET; null on any non-200 (404 = no match) or I/O failure. */
fun interface LyricsHttpFetcher {
    suspend fun get(url: String): String?

    /**
     * GET with extra request headers (some keyless sources — NetEase —
     * answer only requests carrying their web client's Referer). The
     * default ignores the headers; the production fetcher applies them.
     */
    suspend fun get(url: String, headers: Map<String, String>): String? = get(url)
}

/** The app's existing HTTP stack for one-off GETs: HttpURLConnection, as in UpdateChecker. */
object UrlConnectionLyricsFetcher : LyricsHttpFetcher {
    override suspend fun get(url: String): String? = fetch(url, emptyMap())

    override suspend fun get(url: String, headers: Map<String, String>): String? =
        fetch(url, headers)

    private suspend fun fetch(url: String, headers: Map<String, String>): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    // LRCLIB asks API clients for a descriptive User-Agent.
                    setRequestProperty("User-Agent", "TeleDrive (lyrics lookup; lrclib.net client)")
                    headers.forEach { (name, value) -> setRequestProperty(name, value) }
                }
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    connection.inputStream.bufferedReader().use { it.readText() }
                        .takeIf { it.length <= MAX_RESPONSE_BYTES }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }

    private const val TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
}

// ---- LRCLIB ---------------------------------------------------------------

/**
 * Pure LRCLIB response parsing (https://lrclib.net/docs): `/api/get`
 * returns one track object, `/api/search` an array of them; each carries
 * `trackName`, `artistName`, `duration` (seconds), `plainLyrics` and
 * `syncedLyrics`. Malformed payloads parse to nothing — never a guess.
 */
object LrcLibLyricsParser {

    fun parseSearchResponse(jsonText: String): List<OnlineLyricsCandidate> =
        runCatching {
            val array = Json.parseToJsonElement(jsonText).jsonArray
            array.mapNotNull { element -> element as? JsonObject } .mapNotNull(::candidate)
        }.getOrDefault(emptyList())

    fun parseGetResponse(jsonText: String): OnlineLyricsCandidate? =
        runCatching {
            candidate(Json.parseToJsonElement(jsonText).jsonObject)
        }.getOrNull()

    private fun candidate(obj: JsonObject): OnlineLyricsCandidate? {
        fun text(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        val track = text("trackName") ?: return null
        val plain = text("plainLyrics")
        val synced = text("syncedLyrics")
        if (plain == null && synced == null) return null
        return OnlineLyricsCandidate(
            trackName = track,
            artistName = text("artistName") ?: "",
            durationSeconds = obj["duration"]?.jsonPrimitive?.doubleOrNull,
            plainLyrics = plain,
            syncedLyrics = synced
        )
    }
}

/**
 * Match selection over LRCLIB candidates: exact normalised track (and
 * artist, when the query has one) first, then the closest duration —
 * LRCLIB durations are the track lengths, so a far-off duration means a
 * different recording (live/remix) and is rejected when the query's
 * duration is known and the gap is large.
 */
object LrcLibMatch {

    /** Largest duration gap (seconds) still accepted as the same recording. */
    const val MAX_DURATION_GAP_SECONDS = 20.0

    fun select(candidates: List<OnlineLyricsCandidate>, query: LyricsQuery): OnlineLyricsCandidate? {
        val usable = candidates.filter { it.toContent() != null }
        if (usable.isEmpty()) return null
        val queryTrack = normalizeLyricsText(query.track)
        val queryArtist = normalizeLyricsText(query.artist)
        fun durationGap(candidate: OnlineLyricsCandidate): Double {
            val queryDuration = query.durationSeconds ?: return 0.0
            val candidateDuration = candidate.durationSeconds ?: return 0.0
            return kotlin.math.abs(candidateDuration - queryDuration.toDouble())
        }
        val ranked = usable.sortedWith(
            compareByDescending<OnlineLyricsCandidate> {
                normalizeLyricsText(it.trackName) == queryTrack
            }.thenByDescending {
                queryArtist.isEmpty() || normalizeLyricsText(it.artistName) == queryArtist
            }.thenBy { durationGap(it) }
        )
        val best = ranked.first()
        if (query.durationSeconds != null && best.durationSeconds != null &&
            durationGap(best) > MAX_DURATION_GAP_SECONDS &&
            normalizeLyricsText(best.trackName) != queryTrack
        ) {
            return null
        }
        return best
    }
}

/** LRCLIB source: `/api/get` (exact, duration-aware) then `/api/search`. */
class LrcLibSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "LRCLIB"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        exactGet(query)?.let { return listOf(it) }
        val url = buildString {
            append("$BASE_URL/api/search?track_name=")
            append(encode(query.track))
            if (query.artist.isNotBlank()) {
                append("&artist_name=")
                append(encode(query.artist))
            }
        }
        val body = fetcher.get(url) ?: return emptyList()
        return LrcLibLyricsParser.parseSearchResponse(body)
    }

    private suspend fun exactGet(query: LyricsQuery): OnlineLyricsCandidate? {
        if (query.artist.isBlank() || query.durationSeconds == null) return null
        val url = "$BASE_URL/api/get?track_name=${encode(query.track)}" +
            "&artist_name=${encode(query.artist)}&duration=${query.durationSeconds}"
        val body = fetcher.get(url) ?: return null
        return LrcLibLyricsParser.parseGetResponse(body)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://lrclib.net"
    }
}

// ---- NetEase Cloud Music ----------------------------------------------------

/** One NetEase song hit: the numeric id is the lyric endpoint's key. */
data class NetEaseSongHit(
    val id: Long,
    val name: String,
    val artistName: String,
    val durationSeconds: Double? = null
)

/**
 * Pure NetEase response parsing. Search (`/api/cloudsearch/pc`):
 * `result.songs[]` each carry `id`, `name`, `ar[]` (artists, `name` each;
 * the legacy `artists` key is accepted too) and `dt` (duration, ms).
 * Lyric (`/api/song/lyric`): `lrc.lyric` is the timestamped LRC text.
 * Malformed payloads parse to nothing — never a guess.
 */
object NetEaseLyricsParser {

    fun parseSearchResponse(jsonText: String): List<NetEaseSongHit> =
        runCatching {
            val songs = Json.parseToJsonElement(jsonText).jsonObject["result"]
                ?.jsonObject?.get("songs")?.jsonArray ?: return emptyList()
            songs.mapNotNull { element -> (element as? JsonObject)?.let(::hit) }
        }.getOrDefault(emptyList())

    fun parseLyricResponse(jsonText: String): String? =
        runCatching {
            val lrc = Json.parseToJsonElement(jsonText).jsonObject["lrc"]?.jsonObject
            (lrc?.get("lyric") as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun hit(obj: JsonObject): NetEaseSongHit? {
        fun text(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        val id = (obj["id"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.toLongOrNull() ?: return null
        val name = text("name") ?: return null
        val artists = (obj["ar"] ?: obj["artists"])?.jsonArray
        val artist = artists?.firstOrNull()
            ?.let { (it as? JsonObject)?.get("name") }
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            ?: ""
        val durationMs = (obj["dt"] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
        return NetEaseSongHit(id, name, artist, durationMs?.let { it / 1000.0 })
    }
}

/**
 * NetEase Cloud Music source (vc209): the plain, keyless web API the
 * open-source clients use — `GET /api/cloudsearch/pc` to find the song,
 * then `GET /api/song/lyric?id=…&lv=-1&kv=-1&tv=-1` for its timestamped
 * LRC. Both endpoints answer a plain HTTP client with NO key/login when
 * the request carries the web client's Referer (verified live from this
 * network 2026-12-05: search + lyric for "Yellow" / Coldplay). The newer
 * `weapi` family needs AES/RSA-encrypted POST bodies and is NOT used.
 * Lyrics are fetched for at most the first [MAX_LYRIC_FETCHES] search
 * hits, so one lookup stays bounded; hits whose lyric fetch comes back
 * empty simply drop out.
 */
class NetEaseSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "NetEase"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val keyword = listOf(query.artist, query.track)
            .filter { it.isNotBlank() }.joinToString(" ")
        val searchUrl = "$BASE_URL/api/cloudsearch/pc?type=1&s=${encode(keyword)}" +
            "&offset=0&limit=10&total=true"
        val body = fetcher.get(searchUrl, HEADERS) ?: return emptyList()
        val hits = NetEaseLyricsParser.parseSearchResponse(body)
        val candidates = mutableListOf<OnlineLyricsCandidate>()
        for (hit in hits.take(MAX_LYRIC_FETCHES)) {
            val lyricUrl = "$BASE_URL/api/song/lyric?id=${hit.id}&lv=-1&kv=-1&tv=-1"
            val lyricBody = fetcher.get(lyricUrl, HEADERS) ?: continue
            val lyric = NetEaseLyricsParser.parseLyricResponse(lyricBody) ?: continue
            candidates += OnlineLyricsCandidate(
                trackName = hit.name,
                artistName = hit.artistName,
                durationSeconds = hit.durationSeconds,
                syncedLyrics = lyric
            )
        }
        return candidates
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://music.163.com"
        const val MAX_LYRIC_FETCHES = 3

        /** The web client's identity: without the Referer the plain API
         *  answers an encrypted/empty body instead of JSON. */
        val HEADERS: Map<String, String> = mapOf(
            "Referer" to "https://music.163.com",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        )
    }
}

// ---- KuGou ------------------------------------------------------------------

/** One KuGou lyric candidate reference: id + accesskey unlock the LRC. */
data class KuGouLyricRef(
    val id: String,
    val accessKey: String,
    val song: String,
    val singer: String,
    val durationSeconds: Double? = null
)

/**
 * Pure KuGou response parsing. Lyric search (`lyrics.kugou.com/search`):
 * `candidates[]` each carry `id`, `accesskey`, `song`, `singer` and
 * `duration` (ms). Lyric download (`lyrics.kugou.com/download`, fmt=lrc):
 * `content` is the LRC text Base64-encoded (charset utf8). Malformed
 * payloads parse to nothing — never a guess.
 */
object KuGouLyricsParser {

    fun parseSearchResponse(jsonText: String): List<KuGouLyricRef> =
        runCatching {
            val candidates = Json.parseToJsonElement(jsonText).jsonObject["candidates"]
                ?.jsonArray ?: return emptyList()
            candidates.mapNotNull { element -> (element as? JsonObject)?.let(::ref) }
        }.getOrDefault(emptyList())

    fun parseDownloadResponse(jsonText: String): String? =
        runCatching {
            val content = (Json.parseToJsonElement(jsonText).jsonObject["content"]
                as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
            val decoded = kotlin.io.encoding.Base64.decode(content)
                .decodeToString()
            decoded.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun ref(obj: JsonObject): KuGouLyricRef? {
        fun text(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        val id = text("id") ?: return null
        val accessKey = text("accesskey") ?: return null
        val durationMs = (obj["duration"] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
        return KuGouLyricRef(
            id = id,
            accessKey = accessKey,
            song = text("song") ?: "",
            singer = text("singer") ?: "",
            durationSeconds = durationMs?.let { it / 1000.0 }
        )
    }
}

/**
 * KuGou source (vc209): the keyless two-step lyric API used by ViMusic /
 * ArchiveTune and other open-source clients — `GET lyrics.kugou.com/search
 * ?ver=1&man=yes&client=pc&keyword=…` lists lyric candidates, then
 * `GET lyrics.kugou.com/download?ver=1&client=pc&id=…&accesskey=…&fmt=lrc`
 * returns the timestamped LRC Base64-encoded. No key, no login, no special
 * headers (verified live from this network 2026-12-05: search + download
 * for "Yellow" / Coldplay returned a real synced LRC). Downloads are
 * attempted for at most the first [MAX_DOWNLOADS] candidates.
 */
class KuGouSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "KuGou"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val keyword = listOf(query.artist, query.track)
            .filter { it.isNotBlank() }.joinToString(" ")
        val searchUrl = "$BASE_URL/search?ver=1&man=yes&client=pc&keyword=${encode(keyword)}"
        val body = fetcher.get(searchUrl) ?: return emptyList()
        val refs = KuGouLyricsParser.parseSearchResponse(body)
        val candidates = mutableListOf<OnlineLyricsCandidate>()
        for (ref in refs.take(MAX_DOWNLOADS)) {
            val downloadUrl = "$BASE_URL/download?ver=1&client=pc&id=${encode(ref.id)}" +
                "&accesskey=${encode(ref.accessKey)}&fmt=lrc&charset=utf8"
            val downloadBody = fetcher.get(downloadUrl) ?: continue
            val lrc = KuGouLyricsParser.parseDownloadResponse(downloadBody) ?: continue
            candidates += OnlineLyricsCandidate(
                trackName = ref.song,
                artistName = ref.singer,
                durationSeconds = ref.durationSeconds,
                syncedLyrics = lrc
            )
        }
        return candidates
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://lyrics.kugou.com"
        const val MAX_DOWNLOADS = 3
    }
}

// ---- QQ Music ---------------------------------------------------------------

/** One QQ Music song hit: the songmid is the lyric endpoint's key. */
data class QQSongHit(
    val mid: String,
    val name: String,
    val singer: String
)

/**
 * Pure QQ Music response parsing. Smartbox search
 * (`c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg`): `data.song.itemlist[]`
 * each carry `mid`, `name`, `singer`. Lyric
 * (`c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg`, nobase64=1):
 * `lyric` is the timestamped LRC text; an unknown mid answers
 * `retcode:1101` with NO `lyric` field. Malformed payloads parse to
 * nothing — never a guess.
 */
object QQMusicLyricsParser {

    fun parseSearchResponse(jsonText: String): List<QQSongHit> =
        runCatching {
            val songs = Json.parseToJsonElement(jsonText).jsonObject["data"]
                ?.jsonObject?.get("song")?.jsonObject?.get("itemlist")?.jsonArray
                ?: return emptyList()
            songs.mapNotNull { element -> (element as? JsonObject)?.let(::hit) }
        }.getOrDefault(emptyList())

    fun parseLyricResponse(jsonText: String): String? =
        runCatching {
            val root = Json.parseToJsonElement(jsonText).jsonObject
            (root["lyric"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun hit(obj: JsonObject): QQSongHit? {
        fun text(key: String): String? =
            (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        val mid = text("mid") ?: return null
        val name = text("name") ?: return null
        return QQSongHit(mid, name, text("singer") ?: "")
    }
}

/**
 * QQ Music source (vc210 retry of the vc209 rejection, via DIFFERENT
 * endpoints): vc209 tried the legacy client_search_cp search (HTTP
 * 500/empty) and the musicu search (answered once, then empty). This
 * source uses the smartbox suggestion endpoint for search —
 * `GET c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=…&format=json` —
 * and the documented lyric endpoint
 * `GET c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=…&format=json&nobase64=1`,
 * both with the y.qq.com Referer. LIVE-VERIFIED from this network
 * 2026-12-06: correct synced LRC for "Yellow"/Coldplay, "bad guy"/Billie
 * Eilish and "Hey Jude"/The Beatles; smartbox and lyric responses were
 * byte-identical across repeated calls; an unknown songmid answers
 * retcode 1101 with no lyric (an honest miss). Smartbox carries no
 * duration, so match selection leans on the exact name/artist match.
 * Lyrics are fetched for at most the first [MAX_LYRIC_FETCHES] hits.
 */
class QQMusicSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "QQ Music"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val keyword = listOf(query.artist, query.track)
            .filter { it.isNotBlank() }.joinToString(" ")
        val searchUrl = "$BASE_URL/splcloud/fcgi-bin/smartbox_new.fcg" +
            "?key=${encode(keyword)}&format=json"
        val body = fetcher.get(searchUrl, SEARCH_HEADERS) ?: return emptyList()
        val hits = QQMusicLyricsParser.parseSearchResponse(body)
        val candidates = mutableListOf<OnlineLyricsCandidate>()
        for (hit in hits.take(MAX_LYRIC_FETCHES)) {
            val lyricUrl = "$BASE_URL/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
                "?songmid=${encode(hit.mid)}&format=json&nobase64=1"
            val lyricBody = fetcher.get(lyricUrl, LYRIC_HEADERS) ?: continue
            val lyric = QQMusicLyricsParser.parseLyricResponse(lyricBody) ?: continue
            candidates += OnlineLyricsCandidate(
                trackName = hit.name,
                artistName = hit.singer,
                syncedLyrics = lyric
            )
        }
        return candidates
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://c.y.qq.com"
        const val MAX_LYRIC_FETCHES = 3

        val SEARCH_HEADERS: Map<String, String> = mapOf(
            "Referer" to "https://y.qq.com/"
        )
        val LYRIC_HEADERS: Map<String, String> = mapOf(
            "Referer" to "https://y.qq.com/portal/player.html"
        )
    }
}

// ---- Lyrics.ovh ---------------------------------------------------------------

/**
 * Pure Lyrics.ovh response parsing: a hit is `{"lyrics": "line\nline…"}`;
 * a miss is HTTP 404 with `{"error": "No lyrics found"}` (the fetcher
 * already turns non-200 into null, and an `error` body parses to null
 * here too). The service carries NO timestamps — the text is plain.
 */
object LyricsOvhParser {

    fun parseResponse(jsonText: String): String? =
        runCatching {
            val root = Json.parseToJsonElement(jsonText).jsonObject
            (root["lyrics"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()
}

/**
 * Lyrics.ovh source (vc210): `GET api.lyrics.ovh/v1/{artist}/{title}`,
 * keyless, exact-match by artist + title. It serves PLAIN (unsynced)
 * lyrics only, so its candidates carry [OnlineLyricsCandidate.plainLyrics]
 * and flow through the model's existing plain path — the display shows
 * them untimed and labelled "Lyrics.ovh", never as synced. LIVE-VERIFIED
 * from this network 2026-12-06: correct lyrics for "Hey Jude"/The
 * Beatles, "Bad Guy"/Billie Eilish, "Yellow"/Coldplay and
 * "Back In Black"/"AC/DC" (a slash in the artist name works once
 * path-encoded); a nonexistent song answers 404. Because it is plain-only
 * and exact-match, it is wired LAST in the fallback order. An artist is
 * required — the endpoint has no title-only form.
 */
class LyricsOvhSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "Lyrics.ovh"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank || query.artist.isBlank()) return emptyList()
        val url = "$BASE_URL/v1/${encodePath(query.artist)}/${encodePath(query.track)}"
        val body = fetcher.get(url) ?: return emptyList()
        val lyrics = LyricsOvhParser.parseResponse(body) ?: return emptyList()
        return listOf(
            OnlineLyricsCandidate(
                trackName = query.track,
                artistName = query.artist,
                plainLyrics = lyrics
            )
        )
    }

    /** Path-segment encoding: URLEncoder is form encoding (space = '+'). */
    private fun encodePath(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    companion object {
        const val BASE_URL = "https://api.lyrics.ovh"
    }
}

// ---- Cache ------------------------------------------------------------------

/**
 * Cache identity for one lookup: normalised track + artist + the exact
 * duration second (or "nodur"). Two different recordings of the same song
 * (different durations) are different keys; case/punctuation variants of
 * the same query share one.
 */
object OnlineLyricsCacheKey {
    fun of(query: LyricsQuery): String {
        val raw = buildString {
            append(normalizeLyricsText(query.track))
            append('')
            append(normalizeLyricsText(query.artist))
            append('')
            append(query.durationSeconds?.toString() ?: "nodur")
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/** A cached online fetch, in its raw source form (synced preferred on read). */
@Serializable
data class CachedOnlineLyrics(
    val sourceLabel: String,
    val syncedText: String? = null,
    val plainText: String? = null
) {
    fun toContent(): LyricsContent? =
        OnlineLyricsCandidate(
            trackName = "",
            artistName = "",
            plainLyrics = plainText,
            syncedLyrics = syncedText
        ).toContent()
}

interface OnlineLyricsCache {
    suspend fun get(key: String): CachedOnlineLyrics?
    suspend fun put(key: String, entry: CachedOnlineLyrics)
}

/** Test / disabled-lookup cache: process memory only. */
class InMemoryOnlineLyricsCache : OnlineLyricsCache {
    private val entries = mutableMapOf<String, CachedOnlineLyrics>()
    private val mutex = Mutex()

    override suspend fun get(key: String): CachedOnlineLyrics? =
        mutex.withLock { entries[key] }

    override suspend fun put(key: String, entry: CachedOnlineLyrics) {
        mutex.withLock { entries[key] = entry }
    }
}

/**
 * The production cache: one small JSON file per song under
 * `<app cacheDir>/lyrics/`. Living under the app cache dir is the point —
 * it is counted by StorageInspector with the other caches and cleared by
 * the system's / the app's cache clearing, exactly like the thumbnail and
 * staging caches that already live there. Only successful fetches are
 * cached; a no-match is re-asked next play (the source may gain the song).
 */
class FileOnlineLyricsCache(private val dir: File) : OnlineLyricsCache {

    /** Koin-visible wiring (the NoteStore pattern): paths arrive as the
     *  defined [AppStoragePaths] type, the directory is derived inside. */
    constructor(storagePaths: AppStoragePaths) : this(File(storagePaths.cacheDir, DIR_NAME))

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    override suspend fun get(key: String): CachedOnlineLyrics? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(dir, "$key.json")
            if (!file.isFile) return@withLock null
            runCatching {
                json.decodeFromString(CachedOnlineLyrics.serializer(), file.readText(Charsets.UTF_8))
            }.getOrNull()?.takeIf { it.toContent() != null }
        }
    }

    override suspend fun put(key: String, entry: CachedOnlineLyrics) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    dir.mkdirs()
                    File(dir, "$key.json")
                        .writeText(json.encodeToString(CachedOnlineLyrics.serializer(), entry), Charsets.UTF_8)
                }.onFailure { SafeLog.w(TAG, "Lyrics cache write failed", it) }
            }
        }
    }

    companion object {
        const val TAG = "OnlineLyricsCache"
        const val DIR_NAME = "lyrics"
    }
}

// ---- Lookup -----------------------------------------------------------------

/** Terminal outcomes of an online lookup — every lookup settles into one. */
sealed interface OnlineLyricsOutcome {
    data class Found(val content: LyricsContent, val sourceLabel: String) : OnlineLyricsOutcome
    data object NoMatch : OnlineLyricsOutcome
    data object Failed : OnlineLyricsOutcome
}

/**
 * The lookup state machine, in code order:
 * cache hit → [OnlineLyricsOutcome.Found] (no network);
 * otherwise each source in order → first selected match wins →
 * cached → Found; sources exhausted → NoMatch; a source throwing (other
 * than cancellation, which propagates) → Failed. A blank query is an
 * immediate NoMatch. The caller (PreviewViewModel) only invokes this when
 * the embedded/sidecar read found nothing, which is what makes the
 * "embedded always wins" invariant hold.
 */
class OnlineLyricsLookup(
    private val cache: OnlineLyricsCache,
    private val sources: List<OnlineLyricsSource>
) {
    suspend fun lookup(
        query: LyricsQuery,
        sourceOrder: List<String> = LyricsSourcePrefs.DEFAULT_ORDER,
        disabledSources: Set<String> = emptySet()
    ): OnlineLyricsOutcome {
        // vc210: the query is sanitised before anything else uses it —
        // cache key included — so the raw and cleaned forms of the same
        // song share one cache entry and one source query.
        val cleanQuery = LyricsQuerySanitizer.sanitize(query)
        // vc210: the user's Settings source control — the saved order and
        // disabled set decide which of the wired sources run, and in
        // which order. Defaults reproduce the vc209 behaviour exactly.
        val effectiveSources =
            LyricsSourcePrefs.orderedEnabled(sources, sourceOrder, disabledSources)
        // vc200 Item 3 observability: before this round the lookup logged
        // ONLY source failures, so a field log could not distinguish
        // "lookup never ran" from "lookup ran and found nothing" — the
        // vc194 log mine read as zero attempts in 9,099 lines. Every
        // lookup now leaves a start line, a per-source candidate count
        // and an outcome line under this TAG, so a future field log
        // PROVES invocation.
        SafeLog.w(
            TAG,
            "lookup start track='${cleanQuery.track}' artist='${cleanQuery.artist}' " +
                "duration=${cleanQuery.durationSeconds?.toString() ?: "unknown"}s " +
                "sources=${effectiveSources.size}"
        )
        if (cleanQuery != query) {
            SafeLog.w(
                TAG,
                "lookup query sanitised from track='${query.track}' artist='${query.artist}'"
            )
        }
        if (cleanQuery.isBlank) {
            SafeLog.w(TAG, "lookup outcome=NoMatch reason=blank-query")
            return OnlineLyricsOutcome.NoMatch
        }
        val key = OnlineLyricsCacheKey.of(cleanQuery)
        cache.get(key)?.let { cached ->
            cached.toContent()?.let {
                SafeLog.w(TAG, "lookup outcome=Found source=${cached.sourceLabel} via=cache")
                return OnlineLyricsOutcome.Found(it, cached.sourceLabel)
            }
        }
        if (effectiveSources.isEmpty()) {
            SafeLog.w(TAG, "lookup outcome=NoMatch reason=no-sources")
            return OnlineLyricsOutcome.NoMatch
        }
        var anyError = false
        for (source in effectiveSources) {
            val candidates = try {
                source.search(cleanQuery)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SafeLog.w(TAG, "Lyrics source ${source.label} failed", failure)
                anyError = true
                continue
            }
            SafeLog.w(TAG, "source ${source.label} candidates=${candidates.size}")
            val match = LrcLibMatch.select(candidates, cleanQuery) ?: continue
            val content = match.toContent() ?: continue
            cache.put(
                key,
                CachedOnlineLyrics(
                    sourceLabel = source.label,
                    syncedText = match.syncedLyrics,
                    plainText = match.plainLyrics
                )
            )
            SafeLog.w(
                TAG,
                "lookup outcome=Found source=${source.label} " +
                    "matched='${match.trackName}' by '${match.artistName}' synced=${content.synced}"
            )
            return OnlineLyricsOutcome.Found(content, source.label)
        }
        val outcome = if (anyError) OnlineLyricsOutcome.Failed else OnlineLyricsOutcome.NoMatch
        SafeLog.w(TAG, "lookup outcome=$outcome")
        return outcome
    }

    /**
     * vc211: the MANUAL per-song source pick from the player's lyrics
     * view (Pranto's approved shape: "Lyrics: LRCLIB" label → picker →
     * refetch from THAT source). Deliberately unlike [lookup]:
     * - EXACTLY ONE source is queried — the one named by [sourceLabel].
     *   There is NO fallback: a miss on the picked source is an honest
     *   [OnlineLyricsOutcome.NoMatch] for that source, even when another
     *   source would have matched (his pick, his result).
     * - The persisted global order/disabled prefs are NOT consulted here
     *   at all (the picker only offers enabled labels — see
     *   [LyricsSourcePrefs.enabledLabels]) and are NEVER written: a
     *   manual pick is per-song and leaves Settings untouched.
     * - The cache is NOT read first: a pick is an explicit refetch, and
     *   a cache hit could be a different source's result, which would
     *   mislabel what the user asked for. A successful manual fetch IS
     *   written to the shared cache under the usual key, so a later
     *   AUTOMATIC lookup of THIS SAME song returns the manually fetched
     *   entry (labelled with its true source) without network; other
     *   songs' keys are untouched, so their automatic lookups still
     *   follow the global order exactly.
     * An unknown [sourceLabel] (no wired source carries it) settles as
     * NoMatch; a source throwing (other than cancellation, which
     * propagates) settles as Failed — never a silent substitute.
     */
    suspend fun lookupFromSource(
        query: LyricsQuery,
        sourceLabel: String
    ): OnlineLyricsOutcome {
        val cleanQuery = LyricsQuerySanitizer.sanitize(query)
        SafeLog.w(
            TAG,
            "manual lookup start track='${cleanQuery.track}' artist='${cleanQuery.artist}' " +
                "source='$sourceLabel'"
        )
        if (cleanQuery.isBlank) {
            SafeLog.w(TAG, "manual lookup outcome=NoMatch reason=blank-query")
            return OnlineLyricsOutcome.NoMatch
        }
        val source = sources.firstOrNull { it.label == sourceLabel } ?: run {
            SafeLog.w(TAG, "manual lookup outcome=NoMatch reason=unknown-source source='$sourceLabel'")
            return OnlineLyricsOutcome.NoMatch
        }
        val candidates = try {
            source.search(cleanQuery)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SafeLog.w(TAG, "Lyrics source ${source.label} failed (manual pick)", failure)
            SafeLog.w(TAG, "manual lookup outcome=Failed source=${source.label}")
            return OnlineLyricsOutcome.Failed
        }
        SafeLog.w(TAG, "manual source ${source.label} candidates=${candidates.size}")
        val match = LrcLibMatch.select(candidates, cleanQuery)
        val content = match?.toContent()
        if (match == null || content == null) {
            SafeLog.w(TAG, "manual lookup outcome=NoMatch source=${source.label}")
            return OnlineLyricsOutcome.NoMatch
        }
        cache.put(
            OnlineLyricsCacheKey.of(cleanQuery),
            CachedOnlineLyrics(
                sourceLabel = source.label,
                syncedText = match.syncedLyrics,
                plainText = match.plainLyrics
            )
        )
        SafeLog.w(
            TAG,
            "manual lookup outcome=Found source=${source.label} " +
                "matched='${match.trackName}' by '${match.artistName}' synced=${content.synced}"
        )
        return OnlineLyricsOutcome.Found(content, source.label)
    }

    companion object {
        const val TAG = "OnlineLyricsLookup"

        /** No sources, no disk: every lookup is an honest NoMatch, no network. */
        fun disabled(): OnlineLyricsLookup =
            OnlineLyricsLookup(InMemoryOnlineLyricsCache(), emptyList())

        /**
         * Production wiring: the cache-dir file cache + the keyless
         * sources in fallback order: LRCLIB, NetEase, KuGou (vc209), then
         * QQ Music and Lyrics.ovh (vc210, live-verified — see their class
         * docs). The user's Settings order/disabled choices are applied
         * per lookup, not baked in here.
         */
        fun production(storagePaths: AppStoragePaths): OnlineLyricsLookup =
            OnlineLyricsLookup(
                cache = FileOnlineLyricsCache(File(storagePaths.cacheDir, FileOnlineLyricsCache.DIR_NAME)),
                sources = listOf(
                    LrcLibSource(), NetEaseSource(), KuGouSource(),
                    QQMusicSource(), LyricsOvhSource()
                )
            )
    }
}
