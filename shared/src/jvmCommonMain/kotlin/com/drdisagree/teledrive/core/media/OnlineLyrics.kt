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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
 * vc215 additions (Pranto's Limusic screenshots, 2026-12-07 — "add all
 * of these lyrics sources in our apps which are missing"):
 * - Five more keyless sources, each admitted only after LIVE tests
 *   from this network returned correct lyrics for his catalogue
 *   (the vc210 admission rule): Limusic (its own word-timed service,
 *   via its designed name fallback), Unison (Better Lyrics' community
 *   database, word-timed TTML), LyricsPlus (Apple Music word-timed
 *   lyrics as KPOE JSON), Lrc.Red (Apple's catalogue by ISRC,
 *   word-timed enhanced LRC) and YouTube (YouTube Music's own timed
 *   lyrics via the innertube chain Limusic runs). They join
 *   [LyricsSourcePrefs.DEFAULT_ORDER] APPENDED below the existing
 *   five, so a stored user order keeps its arrangement.
 * - Word timings are modelled ([LyricWord] on [LyricLine]) and ride
 *   the existing text pipeline as enhanced-LRC word tags, so they
 *   survive the on-disk cache; the player renders the sweep from
 *   them. No word timing is ever fabricated from line timings.
 * - Stability, adopted from Limusic's pipeline (his instruction to
 *   use Limusic for stability): every source in a lookup now has a
 *   per-source time budget ([OnlineLyricsLookup] constructor), so a
 *   stalled source fails and the walk moves on instead of holding
 *   back every answer below it. (Limusic's staggered-parallel starts
 *   were considered and NOT adopted: this walk is sequential by
 *   design — the user's order decides, first match wins.)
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

    /**
     * Every known source label, in the built-in fallback order. vc215:
     * the five vc215 sources are APPENDED below the vc209/vc210 five —
     * a stored user order keeps its arrangement and gains the new
     * labels at the end (enabled), exactly like every earlier addition.
     */
    // vc271 synced-first (ytm-rs/Better Lyrics chain shape):
    // word-timed sources first (Unison = Better Lyrics
    // community TTML, Limusic, LyricsPlus, Lrc.Red), then
    // line-synced (LRCLIB, NetEase, KuGou, QQ Music, YouTube),
    // plain-only Lyrics.ovh LAST. vc270 order put plain-only
    // Lyrics.ovh fifth, ahead of every word-timed source.
    val DEFAULT_ORDER: List<String> =
        listOf(
            "Unison", "Limusic", "LyricsPlus", "Lrc.Red",
            "LRCLIB", "NetEase", "KuGou", "QQ Music", "YouTube",
            "Lyrics.ovh"
        )

    /** The pre-vc271 built-in order, for stored-order migration. */
    private val LEGACY_DEFAULT_ORDER: List<String> =
        listOf(
            "LRCLIB", "NetEase", "KuGou", "QQ Music", "Lyrics.ovh",
            "Limusic", "Unison", "LyricsPlus", "Lrc.Red", "YouTube"
        )

    fun parseOrder(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return DEFAULT_ORDER
        // A stored order identical to the old built-in default
        // was never a user choice: migrate it to synced-first.
        // Any genuinely reordered list is kept exactly.
        val storedList = stored.split(',').map { it.trim() }
            .filter { it in DEFAULT_ORDER }.distinct()
        if (storedList == LEGACY_DEFAULT_ORDER) return DEFAULT_ORDER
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

// vc258: normalizeLyricsText lives in LyricsQuality.kt — unicode-aware
// (the old [^a-z0-9] form erased Hangul titles entirely).

/**
 * vc263: order a source's raw hits BEFORE the bounded lyric-fetch
 * truncation, duration-aware. vc258 ranked by identity only, so
 * the duration-correct hit could fall out of the first-3 window
 * behind exact-identity wrong cuts. Ranking is now (identity
 * tier, known duration-gap bucket with unknown last, identity
 * score) — the same order [LyricsCandidateScorer.rank] applies
 * after fetching — and the fetch window additionally guarantees
 * a place for the best known-duration hit (and for [alsoInclude],
 * Lrc.Red's duration-window pick), so truncation can never drop
 * the one hit whose timestamps fit this recording.
 */
internal fun <T> List<T>.lyricsFetchOrder(
    query: LyricsQuery,
    limit: Int,
    identity: (T) -> Pair<String, String>,
    durationSeconds: (T) -> Double? = { null },
    alsoInclude: T? = null
): List<T> {
    fun titleSimilarity(item: T): Double =
        lyricsTextSimilarity(identity(item).first, query.track)

    fun artistSimilarity(item: T): Double? {
        val artist = identity(item).second
        return if (query.artist.isBlank() || artist.isBlank()) {
            null
        } else {
            lyricsTextSimilarity(artist, query.artist)
        }
    }

    fun identityScore(item: T): Double =
        titleSimilarity(item) * 2.0 + (artistSimilarity(item) ?: 0.5)

    fun gapSeconds(item: T): Double? {
        val queryDuration = query.durationSeconds ?: return null
        val hitDuration = durationSeconds(item) ?: return null
        return kotlin.math.abs(hitDuration - queryDuration.toDouble())
    }

    fun gapBucket(item: T): Int =
        gapSeconds(item)?.let { (it / 2.0).toInt() } ?: Int.MAX_VALUE

    // vc265: duration bucket outranks identity tier in fetch order
    // too (title floor first, so a different song cannot win on
    // duration alone), mirroring LyricsCandidateScorer.rank.
    val rankedIndices = indices.sortedWith(
        compareByDescending<Int> {
            titleSimilarity(this[it]) >= LyricsCandidateScorer.MIN_TITLE_SIMILARITY
        }.thenBy { gapBucket(this[it]) }
            .thenByDescending {
                lyricsIdentityTier(titleSimilarity(this[it]), artistSimilarity(this[it]))
            }
            .thenByDescending { identityScore(this[it]) }
    )
    if (limit <= 0 || rankedIndices.size <= limit) {
        return rankedIndices.map { this[it] }
    }
    val window = rankedIndices.take(limit).toMutableList()
    // Hits that must survive truncation: the caller's pick
    // (Lrc.Red duration window) and the closest known-duration
    // hit that plausibly is this song.
    val mustInclude = mutableListOf<Int>()
    if (alsoInclude != null) {
        val index = indexOfFirst { it === alsoInclude || it == alsoInclude }
        if (index >= 0) mustInclude += index
    }
    indices
        .filter { index ->
            val gap = gapSeconds(this[index])
            gap != null && gap <= LrcLibMatch.MAX_DURATION_GAP_SECONDS &&
                titleSimilarity(this[index]) >=
                LyricsCandidateScorer.MIN_TITLE_SIMILARITY
        }
        .minWithOrNull(
            compareBy<Int> { gapSeconds(this[it]) ?: Double.MAX_VALUE }
                .thenByDescending { identityScore(this[it]) }
        )
        ?.let { if (it !in mustInclude) mustInclude += it }
    for (index in mustInclude) {
        if (index in window) continue
        // Replace the last window slot that is not itself a
        // must-include, keeping the window size bounded.
        val slot = window.indices.lastOrNull { window[it] !in mustInclude }
            ?: break
        window[slot] = index
    }
    val rest = rankedIndices.filter { it !in window }
    return (window + rest).map { this[it] }
}

/** One candidate from an online source; either text may be absent. */
data class OnlineLyricsCandidate(
    val trackName: String,
    val artistName: String,
    val durationSeconds: Double? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
    /**
     * vc215: an attribution line the source's terms ask to be shown
     * with its lyrics (Unison's community submitter credit), carried
     * into [LyricsContent.credit]. Null for every source that asks for
     * nothing beyond the source label itself.
     */
    val credit: String? = null,
    /**
     * vc258: false when [trackName]/[artistName] were copied from the
     * query instead of read from the source (Lyrics.ovh, Limusic) —
     * such identity proves nothing and must never score as an exact
     * match. Duration is likewise unproven for those candidates.
     */
    val identityVerified: Boolean = true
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
            ?.let { return it.copy(credit = credit) }
        val plain = plainLyrics?.takeIf { it.isNotBlank() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
            ?: return null
        return LyricsContent.fromText(plain)?.copy(credit = credit)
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

    /**
     * vc215: POST a text body (YouTube Music's innertube API — the
     * YouTube source — speaks JSON POSTs only). Null on any non-200 or
     * I/O failure, exactly like the GETs. The default returns null so
     * test fakes written against the GET-only contract keep compiling.
     */
    suspend fun post(url: String, body: String, headers: Map<String, String>): String? = null
}

/** The app's existing HTTP stack for one-off GETs: HttpURLConnection, as in UpdateChecker. */
object UrlConnectionLyricsFetcher : LyricsHttpFetcher {
    override suspend fun get(url: String): String? = fetch(url, emptyMap())

    override suspend fun get(url: String, headers: Map<String, String>): String? =
        fetch(url, headers)

    override suspend fun post(url: String, body: String, headers: Map<String, String>): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    doOutput = true
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "TeleDrive (lyrics lookup)")
                    headers.forEach { (name, value) -> setRequestProperty(name, value) }
                }
                try {
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    connection.inputStream.bufferedReader().use { it.readText() }
                        .takeIf { it.length <= MAX_POST_RESPONSE_BYTES }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }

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

    /** vc215: innertube search/browse answers are far larger than a
     *  lyrics file; the POST cap is sized for them, not for downloads. */
    private const val MAX_POST_RESPONSE_BYTES = 8 * 1024 * 1024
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
 * Match selection over one source's candidates: exact normalised track
 * (and artist, when the query has one) first, then the closest
 * duration. Candidate durations are the track lengths, so a far-off
 * duration means a different recording (live/remix/radio cut) whose
 * intro differs from this file's — its synced lines land early or late
 * against the file (vc257: the reported "highlight runs ahead").
 *
 * vc257 rules, replacing the pre-vc257 selection:
 * - A candidate whose KNOWN duration is more than
 *   [MAX_DURATION_GAP_SECONDS] from the query's is rejected outright,
 *   exact title or not. Before vc257 the rejection also required a
 *   title mismatch, so an exact-title live/extended cut was accepted
 *   and its lines ran ahead of the studio file.
 * - A candidate with NO known duration (QQ Music and Lyrics.ovh never
 *   carry one) is unproven, not a perfect match: before vc257 its gap
 *   counted as 0.0, beating known close-duration candidates. It now
 *   ranks below every known-duration candidate in its title/artist
 *   tier, but stays usable when no known candidate survives — unproven
 *   is not proven wrong.
 * - Among title matches the smallest duration gap wins (unchanged).
 */
object LrcLibMatch {

    /**
     * Largest duration gap (seconds) still accepted as the same
     * recording. vc257: tightened from 20 s. The same recording's
     * length as filed by different sources (and as probed from the
     * file) differs by encoding padding, trailing silence and
     * rounding — a second or two, a few at most for a rip with extra
     * silence. A different cut (live applause, extended intro, radio
     * edit) differs by more than that, and 20 s let exactly those
     * through. 10 s keeps generous room for silence/rounding while
     * rejecting cuts whose intro shift would move every line.
     * (Lrc.Red's own pick already trusts only a 5 s window.)
     */
    const val MAX_DURATION_GAP_SECONDS = 5.0

    /** vc265: variant-token mismatch synced gate (nightcore vs original…). */
    const val MAX_VARIANT_GAP_SECONDS = 2.0

    /**
     * vc258: selection is [LyricsCandidateScorer] — title identity is
     * required, a known dissimilar artist rejects, filler-dominated
     * content rejects, and the vc257 duration rules stand (known gap
     * over [MAX_DURATION_GAP_SECONDS] rejected, unknown duration ranks
     * below known). [rejectedFingerprints] are the user's per-song
     * "wrong lyrics" rejections: never re-served.
     */
    fun select(
        candidates: List<OnlineLyricsCandidate>,
        query: LyricsQuery,
        rejectedFingerprints: Set<String> = emptySet()
    ): OnlineLyricsCandidate? =
        LyricsCandidateScorer.rank(candidates, query)
            .firstOrNull {
                it.acceptable && it.fingerprint !in rejectedFingerprints
            }
            ?.candidate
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
        for (hit in hits.lyricsFetchOrder(query, MAX_LYRIC_FETCHES, { it.name to it.artistName }, { it.durationSeconds }).take(MAX_LYRIC_FETCHES)) {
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
        for (ref in refs.lyricsFetchOrder(query, MAX_DOWNLOADS, { it.song to it.singer }, { it.durationSeconds }).take(MAX_DOWNLOADS)) {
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
        for (hit in hits.lyricsFetchOrder(query, MAX_LYRIC_FETCHES, { it.name to it.singer }).take(MAX_LYRIC_FETCHES)) {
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
            // Bug-hunt H3: the source named no song — identity is
            // unknown, never the query echoed back as a match.
            OnlineLyricsCandidate(
                trackName = "",
                artistName = "",
                plainLyrics = lyrics,
                identityVerified = false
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

// ---- vc215 shared helpers ---------------------------------------------------

/**
 * vc215: a lyrics clock string as seconds — "3:21", "3:33.234" (the
 * KPOE totalDuration form), "1:02:03" or a plain number of seconds.
 * Null when the string is not a clock at all.
 */
internal fun parseLyricsClockSeconds(value: String): Double? {
    val text = value.trim()
    if (text.isEmpty()) return null
    if (!text.contains(':')) return text.toDoubleOrNull()
    var total = 0.0
    for (part in text.split(':')) {
        val number = part.trim().toDoubleOrNull() ?: return null
        total = total * 60 + number
    }
    return total.takeIf { it > 0 }
}

/** vc215: a TTML time expression as ms — "12.345s", "0:16.929", "1500ms", "75.3". */
internal fun parseTtmlTimeMs(value: String): Long? {
    val text = value.trim()
    if (text.isEmpty()) return null
    return when {
        text.endsWith("ms") -> text.dropLast(2).toDoubleOrNull()?.let { kotlin.math.round(it).toLong() }
        text.endsWith("s") -> text.dropLast(1).toDoubleOrNull()?.let { kotlin.math.round(it * 1000).toLong() }
        text.contains(':') -> parseLyricsClockSeconds(text)?.let { kotlin.math.round(it * 1000).toLong() }
        else -> text.toDoubleOrNull()?.let { kotlin.math.round(it * 1000).toLong() }
    }
}

/** vc215: the five XML escapes + numeric character references, `&amp;` last. */
internal fun unescapeLyricsXml(text: String): String {
    var out = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
    out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { match ->
        match.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: match.value
    }
    out = Regex("""&#(\d+);""").replace(out) { match ->
        match.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: match.value
    }
    return out.replace("&amp;", "&")
}

/**
 * vc215: TTML lyrics (Better Lyrics' composer dialect — Apple's — is
 * what Unison serves) into timed lines with word timings. A small
 * tokenising parser, not a full XML engine: it walks `<p>` blocks in
 * document order; inside a block, every `<span>` carrying a `begin`
 * starts a word, and the text that follows it (including text inside
 * nested spans, e.g. background-vocal spans) belongs to that word until
 * the next timed span — the flattening rule Limusic's parser documents
 * for the same files. A block with no timed spans is a line-timed line.
 * Malformed input parses to whatever complete lines it contains —
 * never a guess at missing times.
 */
object TtmlLyricsParser {

    private val P_BLOCK = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
    private val TOKEN = Regex("""<span\b([^>]*)>|</span>|<br\s*/>|[^<]+""")
    private val BEGIN_ATTR = Regex("""begin\s*=\s*"([^"]+)"""")
    private val END_ATTR = Regex("""end\s*=\s*"([^"]+)"""")

    fun parseToLines(ttml: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        for (block in P_BLOCK.findAll(ttml)) {
            val attrs = block.groupValues[1]
            val body = block.groupValues[2]
            val lineBegin = BEGIN_ATTR.find(attrs)?.groupValues?.get(1)
                ?.let(::parseTtmlTimeMs)
            val lineEnd = END_ATTR.find(attrs)?.groupValues?.get(1)
                ?.let(::parseTtmlTimeMs)
            val words = mutableListOf<LyricWord>()
            val lineText = StringBuilder()
            var openWordStart: Long? = null
            val openWordText = StringBuilder()
            fun closeWord(endMs: Long?) {
                val start = openWordStart ?: return
                words += LyricWord(start, endMs, openWordText.toString())
                openWordStart = null
                openWordText.clear()
            }
            for (token in TOKEN.findAll(body)) {
                val text = token.value
                when {
                    text.startsWith("<span") -> {
                        val begin = BEGIN_ATTR.find(token.groupValues[1])
                            ?.groupValues?.get(1)?.let(::parseTtmlTimeMs)
                        if (begin != null) {
                            closeWord(begin)
                            openWordStart = begin
                        }
                    }
                    text.startsWith("<br") -> {
                        if (openWordStart != null) openWordText.append(' ')
                        lineText.append(' ')
                    }
                    text.startsWith("<") -> Unit // </span> — flattening ignores it
                    else -> {
                        val chunk = unescapeLyricsXml(text)
                        lineText.append(chunk)
                        if (openWordStart != null) openWordText.append(chunk)
                    }
                }
            }
            closeWord(lineEnd)
            val start = lineBegin ?: words.firstOrNull()?.startMs ?: continue
            val cleaned = lineText.toString().replace(Regex("""\s+"""), " ").trim()
            if (cleaned.isEmpty() && words.isEmpty()) continue
            lines += LyricLine(
                timeMs = start,
                text = cleaned,
                words = words.takeIf { it.isNotEmpty() }?.mapIndexed { index, word ->
                    word.copy(
                        endMs = word.endMs
                            ?: words.getOrNull(index + 1)?.startMs
                            ?: lineEnd
                    )
                }
            )
        }
        return lines.sortedBy { it.timeMs }
    }

    /** The parsed lines as enhanced LRC (the pipeline's text form), or null. */
    fun toSyncedText(ttml: String): String? {
        val lines = parseToLines(ttml)
        if (lines.none { it.timeMs != null }) return null
        return LyricsContent.enhancedLrcText(lines).takeIf { it.isNotBlank() }
    }
}

// ---- Limusic (vc215) --------------------------------------------------------

/**
 * Pure Limusic answer parsing: the service's JSON — `lines[]` with
 * `time_ms` / `end_time_ms` / `text` / `words[]` (`text`, `start_ms`,
 * `end_ms`) — into an enhanced-LRC candidate. An `instrumental: true`
 * answer and an answer with no usable lines parse to null.
 */
object LimusicLyricsParser {

    fun parseAnswer(jsonText: String): String? = runCatching {
        val root = Json.parseToJsonElement(jsonText).jsonObject
        val instrumental = (root["instrumental"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.toBooleanStrictOrNull() ?: false
        if (instrumental) return null
        val array = root["lines"]?.jsonArray ?: return null
        val lines = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            fun long(key: String): Long? =
                (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toLongOrNull()
            fun text(key: String): String? =
                (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val start = long("time_ms") ?: return@mapNotNull null
            val lineText = text("text") ?: ""
            val words = (obj["words"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { w ->
                val word = w as? JsonObject ?: return@mapNotNull null
                val wordStart = (word["time_ms"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.toLongOrNull()
                    ?: (word["start_ms"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNull?.toLongOrNull()
                    ?: return@mapNotNull null
                val wordEnd = (word["end_ms"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.toLongOrNull()
                val wordText = (word["text"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull ?: return@mapNotNull null
                LyricWord(wordStart, wordEnd, wordText)
            }?.takeIf { it.isNotEmpty() }
            LyricLine(start, lineText, words)
        }
        if (lines.isEmpty()) return null
        LyricsContent.enhancedLrcText(lines).takeIf { it.isNotBlank() }
    }.getOrNull()
}

/**
 * Limusic's own lyrics service (vc215, admitted on live tests — see the
 * round report): word-timed lyrics served by `lyrics.limusic.app`,
 * Limusic's backend, which fills itself from Unison and LyricsPlus.
 * The catalogue is FILED BY YouTube video id — but the endpoint's
 * designed name fallback answers a request whose id it doesn't know
 * from the title + artist + duration (whole seconds) instead, which is
 * the only honest key a file player has. The request therefore carries
 * the fixed non-video id [NAME_FALLBACK_ID] plus the name triple, and
 * REQUIRES its duration: without a length the name could be any
 * version of the song, so no request is made at all (Limusic's own
 * client likewise never asks for a track whose length it doesn't
 * know). Live-verified from this network 2026-12-07: the fallback
 * returned the correct word-timed lyrics for "Lovely" / Billie Eilish
 * and real ids for "bad guy" and "Shape of You", repeatably.
 *
 * Stability (Limusic's own lesson, adopted): the service is
 * edge-cached and answers in well under a second when it answers at
 * all, so this source gives up after [TIMEOUT_MS] instead of holding
 * the sequential walk — a stall here must not delay every source
 * below it.
 */
class LimusicSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "Limusic"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val duration = query.durationSeconds ?: return emptyList()
        val url = "$BASE_URL/v1/lyrics/$NAME_FALLBACK_ID" +
            "?title=${encode(query.track)}&artist=${encode(query.artist)}&duration=$duration"
        val body = kotlinx.coroutines.withTimeoutOrNull(TIMEOUT_MS) { fetcher.get(url) }
            ?: return emptyList()
        val synced = LimusicLyricsParser.parseAnswer(body) ?: return emptyList()
        return listOf(
            // Bug-hunt H3: name-fallback identity is unknown — the
            // service named no recording and no duration. Echoing
            // the query fabricated a matched label and let unproven
            // word timings pose as this file's sync; assess() now
            // plain-demotes them.
            OnlineLyricsCandidate(
                trackName = "",
                artistName = "",
                durationSeconds = null,
                syncedLyrics = synced,
                identityVerified = false
            )
        )
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://lyrics.limusic.app"
        const val NAME_FALLBACK_ID = "no-video-id"
        const val TIMEOUT_MS = 6_000L
    }
}

// ---- Unison / Better Lyrics (vc215) -----------------------------------------

/**
 * Pure Unison response parsing: `{success, data}` where data carries
 * `lyrics` + `format` ("ttml" / "lrc" / "plain"), the matched `song` /
 * `artist` / `duration`, and the community `submitter`. A `success:
 * false` body (their 404 shape) parses to null.
 */
object UnisonLyricsParser {

    data class UnisonAnswer(
        val song: String,
        val artist: String,
        val durationSeconds: Double?,
        val syncedLyrics: String?,
        val plainLyrics: String?,
        val credit: String?
    )

    fun parseResponse(jsonText: String): UnisonAnswer? = runCatching {
        val root = Json.parseToJsonElement(jsonText).jsonObject
        val success = (root["success"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.toBooleanStrictOrNull() ?: false
        if (!success) return null
        val data = root["data"]?.jsonObject ?: return null
        fun text(key: String): String? =
            (data[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
        val lyrics = text("lyrics") ?: return null
        val format = text("format") ?: "plain"
        val submitter = (data["submitter"] as? JsonObject)
            ?.get("displayName")
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.isNotBlank() }
        val (synced, plain) = when (format) {
            "ttml" -> TtmlLyricsParser.toSyncedText(lyrics) to null
            "lrc" -> lyrics to null
            else -> null to lyrics
        }
        if (synced == null && plain == null) return null
        UnisonAnswer(
            song = text("song") ?: "",
            artist = text("artist") ?: "",
            durationSeconds = (data["duration"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.doubleOrNull,
            syncedLyrics = synced,
            plainLyrics = plain,
            // Unison's terms ask apps to credit Unison and the person
            // who submitted the lyrics; the source label covers Unison,
            // this line covers the submitter.
            credit = submitter?.let { "Unison submission by $it" }
        )
    }.getOrNull()
}

/**
 * Unison source (vc215, admitted on live tests — see the round
 * report): Better Lyrics' community lyrics database, keyless —
 * `GET unison.betterlyrics.org/lyrics?song=…&artist=…&duration=…`
 * (the by-name route its docs describe for clients without a video
 * id). Answers are mostly word-timed TTML ("richsync"). Live-verified
 * from this network 2026-12-07: correct word-timed lyrics for
 * "Yellow" / Coldplay and "Bohemian Rhapsody" / Queen; honest 404s
 * for the rest of the test set — the community catalogue is real but
 * thin next to the commercial ones, which the report states plainly.
 */
class UnisonSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "Unison"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val url = buildString {
            append("$BASE_URL/lyrics?song=")
            append(encode(query.track))
            append("&artist=")
            append(encode(query.artist))
            if (query.durationSeconds != null) {
                append("&duration=")
                append(query.durationSeconds)
            }
        }
        val body = fetcher.get(url) ?: return emptyList()
        val answer = UnisonLyricsParser.parseResponse(body) ?: return emptyList()
        return listOf(
            OnlineLyricsCandidate(
                trackName = answer.song.ifBlank { query.track },
                artistName = answer.artist.ifBlank { query.artist },
                durationSeconds = answer.durationSeconds,
                plainLyrics = answer.plainLyrics,
                syncedLyrics = answer.syncedLyrics,
                credit = answer.credit
            )
        )
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://unison.betterlyrics.org"
    }
}

// ---- LyricsPlus (vc215) -------------------------------------------------------

/**
 * Pure LyricsPlus (KPOE) response parsing: `{type, metadata, lyrics[]}`
 * where each line carries `time` / `duration` (ms), `text` and a
 * `syllabus[]` of word timings (`time`, `duration`, `text`,
 * `isBackground`). Word lines become enhanced LRC; line-only answers
 * become plain timed LRC. `metadata.totalDuration` ("3:33.234") is the
 * matched track's length — it rides on the candidate so the shared
 * match selection can reject a stray match the way Limusic's client
 * does (its search is known to wander to a same-named track).
 */
object LyricsPlusLyricsParser {

    fun parseResponse(jsonText: String): OnlineLyricsCandidate? = runCatching {
        val root = Json.parseToJsonElement(jsonText).jsonObject
        val meta = root["metadata"]?.jsonObject
        fun metaText(key: String): String? =
            (meta?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        val durationSeconds = metaText("totalDuration")?.let(::parseLyricsClockSeconds)
        val array = root["lyrics"]?.jsonArray ?: return null
        val lines = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            fun num(key: String): Double? =
                (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
            val start = num("time") ?: return@mapNotNull null
            val text = (obj["text"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull ?: ""
            val words = (obj["syllabus"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { s ->
                    val syllable = s as? JsonObject ?: return@mapNotNull null
                    val wordStart = (syllable["time"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.doubleOrNull ?: return@mapNotNull null
                    val wordDuration = (syllable["duration"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.doubleOrNull ?: 0.0
                    val wordText = (syllable["text"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNull ?: return@mapNotNull null
                    LyricWord(
                        startMs = wordStart.toLong(),
                        endMs = (wordStart + wordDuration).toLong(),
                        text = wordText
                    )
                }?.takeIf { it.isNotEmpty() }
            if (text.isBlank() && words == null) return@mapNotNull null
            LyricLine(start.toLong(), text, words)
        }
        if (lines.isEmpty()) return null
        val synced = LyricsContent.enhancedLrcText(lines).takeIf { it.isNotBlank() }
            ?: return null
        OnlineLyricsCandidate(
            trackName = metaText("title") ?: "",
            artistName = metaText("artist") ?: "",
            durationSeconds = durationSeconds,
            syncedLyrics = synced
        )
    }.getOrNull()
}

/**
 * LyricsPlus source (vc215, admitted on live tests — see the round
 * report): the YouLyPlus backend Limusic uses — Apple Music's
 * word-timed lyrics as KPOE JSON, keyless:
 * `GET lyricsplus.binimum.org/v2/lyrics/get?title=…&artist=…&duration=…`.
 * Live-verified from this network 2026-12-07: correct word-timed
 * lyrics for 6/6 test tracks (Billie Eilish ×2, Camila Cabello, BTS
 * ×2, YOASOBI), repeatably. The candidate keeps the query's own
 * track/artist identity (the response's metadata names the matched
 * track only on some answers) and lets its totalDuration speak to
 * match selection.
 */
class LyricsPlusSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "LyricsPlus"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val url = buildString {
            append("$BASE_URL/v2/lyrics/get?title=")
            append(encode(query.track))
            append("&artist=")
            append(encode(query.artist))
            if (query.durationSeconds != null) {
                append("&duration=")
                append(query.durationSeconds)
            }
        }
        val body = fetcher.get(url) ?: return emptyList()
        val candidate = LyricsPlusLyricsParser.parseResponse(body) ?: return emptyList()
        return listOf(
            candidate.copy(
                trackName = candidate.trackName.ifBlank { query.track },
                artistName = candidate.artistName.ifBlank { query.artist }
            )
        )
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://lyricsplus.binimum.org"
    }
}

// ---- Lrc.Red (vc215) ----------------------------------------------------------

/** One Lrc.Red catalogue hit: the ISRC keys the lyric file. */
data class LrcRedHit(
    val isrc: String,
    val title: String,
    val artist: String,
    val durationSeconds: Double? = null
)

/**
 * Pure Lrc.Red parsing. Search (`/search.json?q=…`): `hits[]` carry
 * `isrc`, `title`, `artist`, `duration` (seconds). The lyric itself is
 * the enhanced-LRC file at `/s/<isrc>.lrc` — used verbatim (its
 * `<mm:ss.cc>` word tags are the format [LyricsContent.fromText]
 * reads). Hit picking follows Limusic's rule: with a known track
 * length, the closest hit inside ±5 s wins and anything further out
 * is rejected (the catalogue files several cuts of a song); without
 * a length, the first hit stands.
 */
object LrcRedLyricsParser {

    const val MATCH_TOLERANCE_SECONDS = 5.0

    fun parseSearchResponse(jsonText: String): List<LrcRedHit> = runCatching {
        val hits = Json.parseToJsonElement(jsonText).jsonObject["hits"]?.jsonArray
            ?: return emptyList()
        hits.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            fun text(key: String): String? =
                (obj[key] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.takeIf { it.isNotBlank() }
            val isrc = text("isrc") ?: return@mapNotNull null
            LrcRedHit(
                isrc = isrc,
                title = text("title") ?: "",
                artist = text("artist") ?: "",
                durationSeconds = (obj["duration"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.doubleOrNull
            )
        }
    }.getOrDefault(emptyList())

    fun pickHit(hits: List<LrcRedHit>, durationSeconds: Int?): LrcRedHit? {
        if (hits.isEmpty()) return null
        val ours = durationSeconds?.takeIf { it > 0 }?.toDouble() ?: return hits.first()
        return hits
            .map { hit -> hit to (hit.durationSeconds?.let { kotlin.math.abs(it - ours) } ?: Double.MAX_VALUE) }
            .filter { (_, gap) -> gap <= MATCH_TOLERANCE_SECONDS || gap == Double.MAX_VALUE }
            .minByOrNull { (_, gap) -> gap }
            ?.first
    }
}

/**
 * Lrc.Red source (vc215, admitted on live tests — see the round
 * report): Apple's catalogue keyed by ISRC, word-timed for most
 * popular songs — `GET lrc.red/search.json?q=…` then
 * `GET lrc.red/s/<isrc>.lrc`. Keyless; its terms ask for a
 * descriptive User-Agent naming the app with a link, which the
 * request carries. Live-verified from this network 2026-12-07:
 * correct word-timed lyrics for 5/5 test tracks, repeatably.
 */
class LrcRedSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "Lrc.Red"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val keyword = listOf(query.track, query.artist)
            .filter { it.isNotBlank() }.joinToString(" ")
        val searchBody = fetcher.get("$BASE_URL/search.json?q=${encode(keyword)}", HEADERS)
            ?: return emptyList()
        // vc258: not duration-only any more — the best hits (up to
        // MAX_LYRIC_FETCHES) become candidates and the scorer
        // decides; a hit with no title/artist of its own is marked
        // identity-unverified instead of borrowing the query's.
        // vc263: the fetch order is duration-aware and the
        // duration-window pick (pickHit, ±5 s) is guaranteed a
        // candidate slot, so identity ranking cannot truncate
        // away the cut whose timestamps fit.
        val parsedHits = LrcRedLyricsParser.parseSearchResponse(searchBody)
        val hits = parsedHits
            .lyricsFetchOrder(
                query,
                MAX_LYRIC_FETCHES,
                { it.title to it.artist },
                { it.durationSeconds },
                alsoInclude = LrcRedLyricsParser.pickHit(
                    parsedHits, query.durationSeconds
                )
            )
            .take(MAX_LYRIC_FETCHES)
        val candidates = mutableListOf<OnlineLyricsCandidate>()
        for (hit in hits) {
            val lrc = fetcher.get("$BASE_URL/s/${hit.isrc}.lrc", HEADERS) ?: continue
            candidates += OnlineLyricsCandidate(
                trackName = hit.title.ifBlank { query.track },
                artistName = hit.artist.ifBlank { query.artist },
                durationSeconds = hit.durationSeconds,
                syncedLyrics = lrc,
                identityVerified = hit.title.isNotBlank()
            )
        }
        return candidates
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://lrc.red"
        const val MAX_LYRIC_FETCHES = 3

        /** Lrc.Red's terms: a User-Agent naming the app, with a link. */
        val HEADERS: Map<String, String> = mapOf(
            "User-Agent" to "TeleDrive/1.5.0 (https://github.com/AhsanRahman123/TeleDrive)"
        )
    }
}

// ---- YouTube Music (vc215) ----------------------------------------------------

/** One YouTube Music song-search hit: the video id keys the lyrics chain. */
data class YouTubeSongHit(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSeconds: Double? = null
)

/**
 * Pure YouTube Music (innertube) response parsing. The wire shapes are
 * renderer trees, so every extractor is a deep find over the parsed
 * JSON — the same approach Limusic's innertube models use:
 * - search: `musicResponsiveListItemRenderer` song items carry
 *   `playlistItemData.videoId` and two flex columns (title; then
 *   artist • album • duration as separator-joined runs);
 * - next: the lyrics tab's `browseEndpoint.browseId` starts `MPLYt`;
 * - browse (mobile client): `timedLyricsData[]` entries carry
 *   `lyricLine` + `cueRange.startTimeMilliseconds`;
 * - browse (web client): plain lyrics live in the
 *   `musicDescriptionShelfRenderer` description runs, with the
 *   attribution in its footer runs.
 */
object YouTubeLyricsParser {

    fun parseSearchResponse(jsonText: String): List<YouTubeSongHit> = runCatching {
        val root = Json.parseToJsonElement(jsonText)
        findAll(root, "musicResponsiveListItemRenderer").mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val videoId = (obj["playlistItemData"] as? JsonObject)
                ?.get("videoId")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                ?: deepFindString(obj, "videoId")
                ?: return@mapNotNull null
            val columns = (obj["flexColumns"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { it as? JsonObject } ?: return@mapNotNull null
            fun columnText(index: Int): String? {
                val renderer = columns.getOrNull(index)
                    ?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject
                val runs = (renderer?.get("text") as? JsonObject)
                    ?.get("runs") as? kotlinx.serialization.json.JsonArray
                return runs?.joinToString("") { run ->
                    ((run as? JsonObject)?.get("text") as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNull ?: ""
                }?.takeIf { it.isNotBlank() }
            }
            val title = columnText(0) ?: return@mapNotNull null
            val byline = columnText(1) ?: ""
            val parts = byline.split("•").map { it.trim() }.filter { it.isNotEmpty() }
            val duration = parts.lastOrNull()?.let(::parseLyricsClockSeconds)
            YouTubeSongHit(
                videoId = videoId,
                title = title,
                artist = parts.firstOrNull() ?: "",
                durationSeconds = duration
            )
        }
    }.getOrDefault(emptyList())

    fun parseLyricsBrowseId(jsonText: String): String? = runCatching {
        val root = Json.parseToJsonElement(jsonText)
        findAll(root, "browseEndpoint")
            .mapNotNull { (it as? JsonObject)?.get("browseId") }
            .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            .firstOrNull { it.startsWith("MPLYt") }
    }.getOrNull()

    fun parseTimedLyrics(jsonText: String): List<LyricLine> = runCatching {
        val root = Json.parseToJsonElement(jsonText)
        val lines = mutableListOf<LyricLine>()
        for (data in findAll(root, "timedLyricsData")) {
            val entries = data as? kotlinx.serialization.json.JsonArray ?: continue
            for (entry in entries) {
                val obj = entry as? JsonObject ?: continue
                val text = (obj["lyricLine"] as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull ?: continue
                val start = ((obj["cueRange"] as? JsonObject)
                    ?.get("startTimeMilliseconds")
                    as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull?.toLongOrNull() ?: continue
                lines += LyricLine(start, text)
            }
            if (lines.isNotEmpty()) break
        }
        lines.sortedBy { it.timeMs }
    }.getOrDefault(emptyList())

    fun parsePlainLyrics(jsonText: String): String? = runCatching {
        val root = Json.parseToJsonElement(jsonText)
        val shelf = findAll(root, "musicDescriptionShelfRenderer")
            .firstOrNull() as? JsonObject ?: return null
        fun runsText(key: String): String? {
            val runs = (shelf[key] as? JsonObject)
                ?.get("runs") as? kotlinx.serialization.json.JsonArray ?: return null
            return runs.joinToString("") { run ->
                ((run as? JsonObject)?.get("text") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull ?: ""
            }.takeIf { it.isNotBlank() }
        }
        val description = runsText("description") ?: return null
        val footer = runsText("footer")
        if (footer == null) description else "$description\n\n$footer"
    }.getOrNull()

    /** Every value stored under [key], anywhere in the tree, in document order. */
    internal fun findAll(node: kotlinx.serialization.json.JsonElement, key: String): List<kotlinx.serialization.json.JsonElement> {
        val out = mutableListOf<kotlinx.serialization.json.JsonElement>()
        fun walk(element: kotlinx.serialization.json.JsonElement) {
            when (element) {
                is JsonObject -> {
                    element[key]?.let { out += it }
                    element.values.forEach(::walk)
                }
                is kotlinx.serialization.json.JsonArray -> element.forEach(::walk)
                else -> Unit
            }
        }
        walk(node)
        return out
    }

    private fun deepFindString(node: JsonObject, key: String): String? =
        findAll(node, key)
            .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            .firstOrNull()
}

/**
 * YouTube Music source (vc215, admitted on live tests — see the round
 * report): YouTube Music's own lyrics via its internal (innertube)
 * API, the chain Limusic runs — song search (WEB_REMIX client) →
 * `next` for the lyrics browse id → browse with the IOS_MUSIC mobile
 * client, the only family served the timed-lyrics model; the web
 * client's plain shelf (with YouTube's attribution footer) is the
 * fallback when a song has no timed lyrics. The client identities are
 * YouTube Music's own public app identities, as every open client
 * uses — no account, no key, no user credential of any kind.
 * Live-verified from this network 2026-12-07: the full chain returned
 * correct timed lyrics for "Lovely" / Billie Eilish and "Dynamite" /
 * BTS, the search's top song hit being the right recording both
 * times. Timed lyrics are LINE-synced (YouTube serves no word
 * timings here). Lyrics are fetched for at most the first
 * [MAX_LYRIC_FETCHES] search hits.
 */
class YouTubeMusicSource(
    private val fetcher: LyricsHttpFetcher = UrlConnectionLyricsFetcher
) : OnlineLyricsSource {

    override val label: String = "YouTube"

    override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
        if (query.isBlank) return emptyList()
        val keyword = listOf(query.artist, query.track)
            .filter { it.isNotBlank() }.joinToString(" ")
        val searchBody = fetcher.post(
            "$BASE_URL/search?prettyPrint=false",
            requestBody(WEB_REMIX_CONTEXT) { put("query", kotlinx.serialization.json.JsonPrimitive(keyword)); put("params", kotlinx.serialization.json.JsonPrimitive(SONGS_PARAMS)) },
            WEB_HEADERS
        ) ?: return emptyList()
        val hits = YouTubeLyricsParser.parseSearchResponse(searchBody)
        val candidates = mutableListOf<OnlineLyricsCandidate>()
        for (hit in hits.lyricsFetchOrder(query, MAX_LYRIC_FETCHES, { it.title to it.artist }, { it.durationSeconds }).take(MAX_LYRIC_FETCHES)) {
            val nextBody = fetcher.post(
                "$BASE_URL/next?prettyPrint=false",
                requestBody(WEB_REMIX_CONTEXT) {
                    put("videoId", kotlinx.serialization.json.JsonPrimitive(hit.videoId))
                    put("isAudioOnly", kotlinx.serialization.json.JsonPrimitive(true))
                },
                WEB_HEADERS
            ) ?: continue
            val browseId = YouTubeLyricsParser.parseLyricsBrowseId(nextBody) ?: continue
            val timedBody = fetcher.post(
                "$BASE_URL/browse?prettyPrint=false",
                requestBody(IOS_MUSIC_CONTEXT) {
                    put("browseId", kotlinx.serialization.json.JsonPrimitive(browseId))
                },
                IOS_HEADERS
            )
            val timedLines = timedBody?.let { YouTubeLyricsParser.parseTimedLyrics(it) }
                ?: emptyList()
            if (timedLines.isNotEmpty()) {
                // vc265: YouTube timed lyrics are the official
                // recording's timestamps. They are served synced only
                // under the duration gate; when the hit's duration
                // proves a different cut (or a variant mismatch), also
                // fetch the plain shelf so the scorer can demote to
                // plain instead of serving drifting highlights.
                val queryDuration = query.durationSeconds
                val hitDuration = hit.durationSeconds
                val gap = if (queryDuration != null && hitDuration != null) {
                    kotlin.math.abs(hitDuration - queryDuration.toDouble())
                } else {
                    null
                }
                val gate = if (lyricsVariantMismatch(query.track, hit.title)) {
                    LrcLibMatch.MAX_VARIANT_GAP_SECONDS
                } else {
                    LrcLibMatch.MAX_DURATION_GAP_SECONDS
                }
                val proven = gap != null && gap <= gate
                var plain: String? = null
                if (!proven) {
                    val plainBody = fetcher.post(
                        "$BASE_URL/browse?prettyPrint=false",
                        requestBody(WEB_REMIX_CONTEXT) {
                            put("browseId", kotlinx.serialization.json.JsonPrimitive(browseId))
                        },
                        WEB_HEADERS
                    )
                    plain = plainBody?.let { YouTubeLyricsParser.parsePlainLyrics(it) }
                }
                candidates += OnlineLyricsCandidate(
                    trackName = hit.title,
                    artistName = hit.artist,
                    durationSeconds = hit.durationSeconds,
                    plainLyrics = plain,
                    syncedLyrics = LyricsContent.enhancedLrcText(timedLines)
                )
                continue
            }
            val plainBody = fetcher.post(
                "$BASE_URL/browse?prettyPrint=false",
                requestBody(WEB_REMIX_CONTEXT) {
                    put("browseId", kotlinx.serialization.json.JsonPrimitive(browseId))
                },
                WEB_HEADERS
            ) ?: continue
            val plain = YouTubeLyricsParser.parsePlainLyrics(plainBody) ?: continue
            candidates += OnlineLyricsCandidate(
                trackName = hit.title,
                artistName = hit.artist,
                durationSeconds = hit.durationSeconds,
                plainLyrics = plain
            )
        }
        return candidates
    }

    private fun requestBody(
        context: String,
        fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
    ): String =
        kotlinx.serialization.json.buildJsonObject {
            put("context", Json.parseToJsonElement(context))
            fields()
        }.toString()

    companion object {
        const val BASE_URL = "https://music.youtube.com/youtubei/v1"
        const val MAX_LYRIC_FETCHES = 2

        /** The YouTube Music song-results filter, as the web client sends it. */
        const val SONGS_PARAMS = "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D"

        const val WEB_REMIX_CONTEXT = """{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20260213.01.00","hl":"en","gl":"US"}}"""
        const val IOS_MUSIC_CONTEXT = """{"client":{"clientName":"IOS_MUSIC","clientVersion":"7.01.05","hl":"en","gl":"US","osName":"iOS","osVersion":"18.2.22C152","deviceMake":"Apple","deviceModel":"iPhone16,2"}}"""

        val WEB_HEADERS: Map<String, String> = mapOf(
            "Content-Type" to "application/json",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0",
            "X-YouTube-Client-Name" to "67",
            "X-YouTube-Client-Version" to "1.20260213.01.00",
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://music.youtube.com/"
        )
        val IOS_HEADERS: Map<String, String> = mapOf(
            "Content-Type" to "application/json",
            "User-Agent" to "com.google.ios.youtubemusic/7.01.05 (iPhone16,2; U; CPU iOS 18_2 like Mac OS X;)",
            "X-YouTube-Client-Name" to "26",
            "X-YouTube-Client-Version" to "7.01.05",
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://music.youtube.com/"
        )
    }
}

// ---- Cache ------------------------------------------------------------------

/**
 * Cache identity for one lookup: [VERSION] + normalised track + artist
 * + the exact duration second (or "nodur"). Two different recordings
 * of the same song (different durations) are different keys;
 * case/punctuation variants of the same query share one.
 *
 * vc257: the key is versioned (v2). Pre-vc257 match selection could
 * fetch and cache a wrong recording's synced lyrics under a query's
 * key, and the cache has no expiry — that wrong version would be
 * served forever. Versioning the key orphans every pre-vc257 entry
 * (they stay as inert files in the app cache dir, cleared with the
 * other caches) and each song refetches once under the vc257 rules.
 * Bump [VERSION] again if match selection ever changes what a fetch
 * for the same query may return.
 */
object OnlineLyricsCacheKey {

    /**
     * vc263: v4. vc258's v3 orphaned vc257 entries; v4 orphans
     * vc258-vc262 entries the same way, because vc263 selection
     * (duration priority inside identity tier) can return a
     * different — correct-duration — candidate for the same query
     * than the clean wrong cut vc258's weighted score cached.
     * Each song refetches once.
     */
    // vc265: v5 — 5 s gate, duration-over-tier, variant gate and
    // plain-over-drifting change what a fetch may return; matched
    // metadata is stored and revalidated on serve.
    const val VERSION = 5

    fun of(query: LyricsQuery): String {
        val raw = buildString {
            append("v")
            append(VERSION)
            append('\u0001')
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
    val plainText: String? = null,
    /** vc265 provenance: the matched recording, revalidated on serve. */
    val matchedTrack: String? = null,
    val matchedArtist: String? = null,
    val matchedDurationSeconds: Double? = null,
    val queryDurationSeconds: Int? = null,
    val identityVerified: Boolean = true,
    /** vc215: the source's attribution line, when it carries one.
     *  Absent from every pre-vc215 cache file — the default keeps old
     *  entries readable. Word timings need no field of their own: they
     *  ride inside [syncedText] as enhanced-LRC word tags. */
    val credit: String? = null
) {
    /**
     * vc258: junk filtering applies on cache READ too — boilerplate /
     * caption filler is stripped, and a filler-dominated entry reads
     * as a miss (null) so the lookup refetches instead of re-serving
     * junk forever.
     */
    fun toContent(): LyricsContent? {
        val raw = OnlineLyricsCandidate(
            trackName = "",
            artistName = "",
            plainLyrics = plainText,
            syncedLyrics = syncedText,
            credit = credit
        ).toContent() ?: return null
        val assessment = LyricsJunkFilter.assess(raw)
        return if (assessment.fillerDominated) null else assessment.cleanedContent
    }

    /**
     * vc265 revalidation on serve: a cached SYNCED entry is served
     * only if its stored matched metadata still passes the current
     * gate against [query]. Missing metadata (pre-vc265 shape) is
     * unproven synced — not served; the lookup refetches. Plain
     * entries carry no timestamps and stay servable.
     */
    fun revalidatedContent(query: LyricsQuery): LyricsContent? {
        val content = toContent() ?: return null
        if (!content.synced) return content
        // vc271: unproven synced serves from cache too (the
        // cache key is this song's identity; deleting and
        // refetching the same synced entry every play was the
        // plain-forever loop for identity-unverified sources
        // like Limusic, whose matched metadata is honestly
        // null). A known drifting gap still rejects below.
        val track = matchedTrack ?: return content
        val assessment = LyricsCandidateScorer.assess(
            OnlineLyricsCandidate(
                trackName = track,
                artistName = matchedArtist ?: "",
                durationSeconds = matchedDurationSeconds,
                plainLyrics = plainText,
                syncedLyrics = syncedText,
                credit = credit,
                identityVerified = identityVerified
            ),
            query
        )
        return if (assessment.acceptable &&
            (assessment.syncedProven || !assessment.demotedToPlain)
        ) {
            assessment.content
        } else {
            null
        }
    }

    /** Fingerprint of the cleaned content, or null when unusable. */
    fun fingerprint(): String? = toContent()?.let { lyricsFingerprint(it) }
}

interface OnlineLyricsCache {
    suspend fun get(key: String): CachedOnlineLyrics?
    suspend fun put(key: String, entry: CachedOnlineLyrics)

    /** vc258: delete one entry (wrong-lyrics rejection / search again). */
    suspend fun remove(key: String)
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

    override suspend fun remove(key: String) {
        mutex.withLock { entries.remove(key) }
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
class FileOnlineLyricsCache(
    private val dir: File,
    /** vc265 cache budget (speed standard: hard caps, LRU eviction). */
    private val maxBytes: Long = MAX_CACHE_BYTES,
    private val maxEntries: Int = MAX_CACHE_ENTRIES
) : OnlineLyricsCache {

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
                    evictOverBudget(keepKey = key)
                }.onFailure { SafeLog.w(TAG, "Lyrics cache write failed", it) }
            }
        }
    }

    /**
     * vc265: the lyrics cache is budgeted like every other cache —
     * oldest entries (by write time) are evicted until both the
     * byte and entry caps hold. The just-written entry is kept.
     */
    private fun evictOverBudget(keepKey: String) {
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".json")
        }?.sortedBy { it.lastModified() } ?: return
        var totalBytes = files.sumOf { it.length() }
        var count = files.size
        for (file in files) {
            if (totalBytes <= maxBytes && count <= maxEntries) break
            if (file.name == "$keepKey.json") continue
            val length = file.length()
            if (file.delete()) {
                totalBytes -= length
                count--
            }
        }
    }

    override suspend fun remove(key: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching { File(dir, "$key.json").delete() }
            }
        }
    }

    companion object {
        const val TAG = "OnlineLyricsCache"
        const val DIR_NAME = "lyrics"
        /** vc265 hard caps: 8 MiB / 512 songs, oldest evicted first. */
        const val MAX_CACHE_BYTES = 8L * 1024 * 1024
        const val MAX_CACHE_ENTRIES = 512
    }
}

// ---- Lookup -----------------------------------------------------------------

/** Terminal outcomes of an online lookup — every lookup settles into one. */
sealed interface OnlineLyricsOutcome {
    data class Found(
        val content: LyricsContent,
        val sourceLabel: String,
        /** vc258: fingerprint of [content] for wrong-lyrics rejection. */
        val fingerprint: String? = null,
        /** vc258: the matched candidate's own title/artist, when known. */
        val matchedTrack: String? = null,
        val matchedArtist: String? = null,
        /** vc265 provenance for the matched-recording label. */
        val matchedDurationSeconds: Double? = null,
        val queryDurationSeconds: Int? = null,
        val durationGapSeconds: Double? = null,
        val syncedProven: Boolean = false,
        val demotedToPlain: Boolean = false
    ) : OnlineLyricsOutcome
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
    private val sources: List<OnlineLyricsSource>,
    /**
     * vc215 (Limusic stability lesson): the most ONE source may take in
     * a single lookup, all its requests together. Limusic budgets each
     * provider 10 s for the same reason: a stalled source must never
     * hold back every answer below it — a source that overruns is
     * treated as failed and the walk moves on. 20 s here because our
     * walk is sequential (Limusic's is staggered-parallel): generous
     * enough for the multi-request sources (NetEase/KuGou fetch several
     * files per lookup), finite enough that ten sources cannot stall
     * the lyrics sheet for minutes.
     */
    private val perSourceBudgetMs: Long = DEFAULT_PER_SOURCE_BUDGET_MS,
    /** vc270: hard ceiling for the whole automatic lookup — lyrics
     * can never load forever; the best held candidate (or honest
     * Failed) settles at the deadline. */
    private val overallBudgetMs: Long = DEFAULT_OVERALL_BUDGET_MS,
    /** vc270: sources start staggered-parallel (Limusic's shape):
     * source N starts this long after source N-1 if the walk has
     * not settled, so a slow first source no longer serialises
     * every answer behind it, while an instant first hit still
     * never queries the rest. */
    private val staggerMs: Long = DEFAULT_STAGGER_MS
) {
    suspend fun lookup(
        query: LyricsQuery,
        sourceOrder: List<String> = LyricsSourcePrefs.DEFAULT_ORDER,
        disabledSources: Set<String> = emptySet(),
        /** vc258: per-song wrong-lyrics rejections — never re-served,
         *  from cache or from any source. */
        rejectedFingerprints: Set<String> = emptySet(),
        /** vc270 plain-first: invoked with the best held candidate
         * as soon as one exists, so the player can show plain/
         * unproven lyrics instantly and upgrade when a proven
         * synced candidate lands. Never invoked for the final
         * proven return itself. */
        onEarlyFound: ((OnlineLyricsOutcome.Found) -> Unit)? = null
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
            // vc265: revalidate on serve + never serve a source the
            // user has since disabled.
            val cachedContent = if (cached.sourceLabel in disabledSources) {
                null
            } else {
                cached.revalidatedContent(cleanQuery)
            }
            val cachedFingerprint = cachedContent?.let { lyricsFingerprint(it) }
            if (cachedContent != null && cachedFingerprint !in rejectedFingerprints) {
                logFound(
                    prefix = "lookup",
                    sourceLabel = cached.sourceLabel,
                    match = OnlineLyricsCandidate(
                        trackName = cached.matchedTrack ?: "unknown",
                        artistName = cached.matchedArtist ?: "unknown",
                        durationSeconds = cached.matchedDurationSeconds,
                        identityVerified = cached.identityVerified
                    ),
                    query = cleanQuery,
                    content = cachedContent,
                    viaCache = true
                )
                return OnlineLyricsOutcome.Found(
                    cachedContent, cached.sourceLabel,
                    fingerprint = cachedFingerprint,
                    matchedTrack = cached.matchedTrack,
                    matchedArtist = cached.matchedArtist,
                    matchedDurationSeconds = cached.matchedDurationSeconds,
                    queryDurationSeconds = cleanQuery.durationSeconds,
                    durationGapSeconds = gapSeconds(
                        cached.matchedDurationSeconds, cleanQuery
                    ),
                    syncedProven = cachedContent.synced
                )
            }
            if (cached.sourceLabel !in disabledSources &&
                (cachedContent == null || cachedFingerprint in rejectedFingerprints)
            ) {
                // Junk, rejected, or no-longer-proven synced entry:
                // delete it so it can never be served again, refetch.
                SafeLog.w(
                    TAG,
                    "cache entry dropped source=${cached.sourceLabel} " +
                        "matched='${cached.matchedTrack ?: "unknown"}' " +
                        "reason=revalidation"
                )
                cache.remove(key)
            }
        }
        if (effectiveSources.isEmpty()) {
            SafeLog.w(TAG, "lookup outcome=NoMatch reason=no-sources")
            return OnlineLyricsOutcome.NoMatch
        }
        var held: OnlineLyricsOutcome.Found? = null
        var heldCache: CachedOnlineLyrics? = null
        var heldAssessment: LyricsCandidateAssessment? = null
        val raced = withTimeoutOrNull(overallBudgetMs) {
            coroutineScope {
            var anyError = false
            // vc265 unknown-duration demotion ACROSS sources: a proven
            // synced candidate (known gap within gate) returns at once,
            // respecting source order among proven candidates. An
            // unproven candidate (unknown duration synced, or plain) is
            // HELD while later sources are checked for a proven one —
            // an earlier source's unproven pick must not beat a later
            // source's duration-proven recording.
            // held* live outside the deadline block so a timeout can
            // still settle with the best candidate found so far.
            // vc270 staggered-parallel race: every source is launched
            // with its stagger delay up front; results are consumed
            // in the user's source order, so order-of-truth is
            // unchanged while wall-clock is the slowest NEEDED source,
            // not the sum of all of them.
            val deferreds = effectiveSources.mapIndexed { index, source ->
                async {
                    if (index > 0 && staggerMs > 0) delay(staggerMs * index)
                    runCatching { searchWithBudget(source, cleanQuery) }
                }
            }
            for ((index, source) in effectiveSources.withIndex()) {
                val candidates = try {
                    deferreds[index].await().getOrThrow()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    SafeLog.w(TAG, "Lyrics source ${source.label} failed", failure)
                    anyError = true
                    continue
                }
                SafeLog.w(TAG, "source ${source.label} candidates=${candidates.size}")
                val assessment = LyricsCandidateScorer.rank(candidates, cleanQuery)
                    .firstOrNull {
                        it.acceptable && it.content != null &&
                            it.fingerprint !in rejectedFingerprints
                    } ?: continue
                val match = assessment.candidate
                val content = assessment.content ?: continue
                val entry = CachedOnlineLyrics(
                    sourceLabel = source.label,
                    // Demoted-to-plain caches as plain: the drifting /
                    // unproven synced text must not resurrect from
                    // cache, and the demoted plain text itself is what
                    // is stored (bug-hunt H3: storing neither text made
                    // every play delete-and-refetch the same entry).
                    syncedText = if (assessment.demotedToPlain) null
                        else match.syncedLyrics,
                    plainText = if (assessment.demotedToPlain) {
                        content.plainText
                    } else {
                        match.plainLyrics
                    },
                    // Honest provenance: unverified identity is unknown.
                    matchedTrack = match.trackName.takeIf { match.identityVerified },
                    matchedArtist = match.artistName.takeIf { match.identityVerified },
                    matchedDurationSeconds = match.durationSeconds
                        .takeIf { match.identityVerified },
                    queryDurationSeconds = cleanQuery.durationSeconds,
                    identityVerified = match.identityVerified,
                    credit = match.credit
                )
                val found = OnlineLyricsOutcome.Found(
                    content, source.label,
                    fingerprint = lyricsFingerprint(content),
                    matchedTrack = match.trackName.takeIf { match.identityVerified },
                    matchedArtist = match.artistName.takeIf { match.identityVerified },
                    matchedDurationSeconds = match.durationSeconds
                        .takeIf { match.identityVerified },
                    queryDurationSeconds = cleanQuery.durationSeconds,
                    durationGapSeconds = assessment.durationGapSeconds,
                    syncedProven = assessment.syncedProven,
                    demotedToPlain = assessment.demotedToPlain
                )
                if (assessment.syncedProven) {
                    deferreds.forEach { it.cancel() }
                    cache.put(key, entry)
                    logFound("lookup", source.label, match, cleanQuery, content)
                    return@coroutineScope found
                }
                // vc265 fallback chain (Metrolist study): the whole
                // provider bench is walked for a proven candidate, and
                // the held fallback is the BEST unproven candidate by
                // the same ranking (duration bucket, tier, quality) —
                // not merely the first. A song ends with the best
                // available lyrics, never dead, never drifting synced
                // when an honest plain candidate exists in the chain.
                val currentHeld = heldAssessment
                // vc271: among held (unproven) candidates synced
                // beats plain and word-timed beats line-synced
                // before duration bucket — a close plain text
                // must never beat available synced lyrics.
                fun heldRank(a: LyricsCandidateAssessment): Int = when {
                    a.content?.synced == true &&
                        a.content.lines.any { it.words != null } -> 3
                    a.content?.synced == true -> 2
                    else -> 1
                }
                if (currentHeld == null ||
                    heldRank(assessment) > heldRank(currentHeld) ||
                    (heldRank(assessment) == heldRank(currentHeld) &&
                        (assessment.durationGapBucket <
                            currentHeld.durationGapBucket ||
                            (assessment.durationGapBucket ==
                                currentHeld.durationGapBucket &&
                                (assessment.identityTier >
                                    currentHeld.identityTier ||
                                    (assessment.identityTier ==
                                        currentHeld.identityTier &&
                                        assessment.score >
                                            currentHeld.score)))))
                ) {
                    held = found
                    heldCache = entry
                    heldAssessment = assessment
                    onEarlyFound?.invoke(found)
                    SafeLog.w(
                        TAG,
                        "holding unproven candidate source=${source.label} " +
                            "matched='${match.trackName}' synced=${content.synced} " +
                            "gapMs=${assessment.durationGapSeconds?.let { (it * 1000).toLong() } ?: "unknown"}"
                    )
                }
            }
            if (held != null && heldCache != null) {
                cache.put(key, heldCache)
                SafeLog.w(
                    TAG,
                    "lookup outcome=Found source=${held.sourceLabel} " +
                        "matched='${held.matchedTrack ?: "unknown"}' " +
                        "synced=${held.content.synced} proven=false via=held-fallback"
                )
                return@coroutineScope held
            }
            val outcome = if (anyError) OnlineLyricsOutcome.Failed else OnlineLyricsOutcome.NoMatch
            SafeLog.w(TAG, "lookup outcome=$outcome")
            outcome
            }
        }
        if (raced != null) return raced
        // vc270 deadline: settle honestly with the best held
        // candidate, else Failed (picker/retry stay reachable) —
        // never an endless Loading.
        SafeLog.w(TAG, "lookup outcome=deadline budgetMs=$overallBudgetMs held=${held?.sourceLabel}")
        val heldAtDeadline = held
        val heldCacheAtDeadline = heldCache
        if (heldAtDeadline != null && heldCacheAtDeadline != null) {
            cache.put(key, heldCacheAtDeadline)
            return heldAtDeadline
        }
        return OnlineLyricsOutcome.Failed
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
        sourceLabel: String,
        rejectedFingerprints: Set<String> = emptySet()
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
            searchWithBudget(source, cleanQuery)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SafeLog.w(TAG, "Lyrics source ${source.label} failed (manual pick)", failure)
            SafeLog.w(TAG, "manual lookup outcome=Failed source=${source.label}")
            return OnlineLyricsOutcome.Failed
        }
        SafeLog.w(TAG, "manual source ${source.label} candidates=${candidates.size}")
        val match = LrcLibMatch.select(candidates, cleanQuery, rejectedFingerprints)
        val content = match?.let {
            LyricsCandidateScorer.assess(it, cleanQuery).content
        }
        if (match == null || content == null) {
            SafeLog.w(TAG, "manual lookup outcome=NoMatch source=${source.label}")
            return OnlineLyricsOutcome.NoMatch
        }
        val manualAssessment = LyricsCandidateScorer.assess(match, cleanQuery)
        cache.put(
            OnlineLyricsCacheKey.of(cleanQuery),
            CachedOnlineLyrics(
                sourceLabel = source.label,
                syncedText = if (manualAssessment.demotedToPlain) null
                    else match.syncedLyrics,
                plainText = if (manualAssessment.demotedToPlain) {
                    content.plainText
                } else {
                    match.plainLyrics
                },
                matchedTrack = match.trackName.takeIf { match.identityVerified },
                matchedArtist = match.artistName.takeIf { match.identityVerified },
                matchedDurationSeconds = match.durationSeconds
                    .takeIf { match.identityVerified },
                queryDurationSeconds = cleanQuery.durationSeconds,
                identityVerified = match.identityVerified,
                credit = match.credit
            )
        )
        logFound("manual lookup", source.label, match, cleanQuery, content)
        return OnlineLyricsOutcome.Found(
            content, source.label,
            fingerprint = lyricsFingerprint(content),
            matchedTrack = match.trackName.takeIf { match.identityVerified },
            matchedArtist = match.artistName.takeIf { match.identityVerified },
            matchedDurationSeconds = match.durationSeconds
                .takeIf { match.identityVerified },
            queryDurationSeconds = cleanQuery.durationSeconds,
            durationGapSeconds = manualAssessment.durationGapSeconds,
            syncedProven = manualAssessment.syncedProven,
            demotedToPlain = manualAssessment.demotedToPlain
        )
    }

    /**
     * vc258: ranked candidates from ONE source for the picker's
     * candidate list (manual search with an edited title/artist).
     * Unlike [lookupFromSource] nothing is auto-applied and nothing is
     * cached: the user sees every candidate with its identity/quality
     * flags and picks. Unacceptable candidates (wrong title, filler…)
     * are included, flagged, below the acceptable ones — a manual
     * search exists exactly for when automatic identity is wrong.
     * Rejected fingerprints are excluded entirely.
     */
    suspend fun searchCandidates(
        query: LyricsQuery,
        sourceLabel: String,
        rejectedFingerprints: Set<String> = emptySet()
    ): List<LyricsCandidateOption> {
        val cleanQuery = LyricsQuerySanitizer.sanitize(query)
        if (cleanQuery.isBlank) return emptyList()
        val source = sources.firstOrNull { it.label == sourceLabel } ?: return emptyList()
        val candidates = try {
            searchWithBudget(source, cleanQuery)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SafeLog.w(TAG, "Lyrics source ${source.label} failed (candidate search)", failure)
            return emptyList()
        }
        return LyricsCandidateScorer.rank(candidates, cleanQuery)
            .filter { it.content != null && it.fingerprint !in rejectedFingerprints }
            .take(MAX_CANDIDATE_OPTIONS)
            .map { assessment -> assessment.toOption(source.label) }
    }

    /** vc258: remember a manually picked candidate in the shared cache. */
    suspend fun cacheCandidate(query: LyricsQuery, option: LyricsCandidateOption) {
        val cleanQuery = LyricsQuerySanitizer.sanitize(query)
        cache.put(
            OnlineLyricsCacheKey.of(cleanQuery),
            CachedOnlineLyrics(
                sourceLabel = option.sourceLabel,
                syncedText = option.syncedText,
                plainText = option.plainText,
                matchedTrack = option.trackName.takeIf { option.identityVerified },
                matchedArtist = option.artistName.takeIf { option.identityVerified },
                matchedDurationSeconds = option.durationSeconds
                    .takeIf { option.identityVerified },
                queryDurationSeconds = cleanQuery.durationSeconds,
                identityVerified = option.identityVerified,
                credit = option.credit
            )
        )
    }

    /** vc258: delete the cached entry for [query] (reject / search again). */
    suspend fun removeCached(query: LyricsQuery) {
        cache.remove(OnlineLyricsCacheKey.of(LyricsQuerySanitizer.sanitize(query)))
    }


    /**
     * vc263: one Found line with the numbers that prove sync
     * direction on a phone log — source, matched title/artist,
     * candidate duration, query duration, gap, first line time.
     * A wrong-cut pick shows up as a multi-second gap and a first
     * line shifted against the recording.
     */
    private fun gapSeconds(
        candidateDurationSeconds: Double?,
        query: LyricsQuery
    ): Double? {
        val q = query.durationSeconds ?: return null
        val c = candidateDurationSeconds ?: return null
        return kotlin.math.abs(c - q.toDouble())
    }

    private fun logFound(
        prefix: String,
        sourceLabel: String,
        match: OnlineLyricsCandidate?,
        query: LyricsQuery,
        content: LyricsContent,
        viaCache: Boolean = false
    ) {
        val candidateDurationMs = match
            ?.takeIf { it.identityVerified }
            ?.durationSeconds
            ?.let { (it * 1000).toLong() }
        val queryDurationMs = query.durationSeconds?.let { it * 1000L }
        val gapMs = if (candidateDurationMs != null && queryDurationMs != null) {
            kotlin.math.abs(candidateDurationMs - queryDurationMs)
        } else {
            null
        }
        val firstLineMs = content.lines.firstOrNull { it.timeMs != null }?.timeMs
        SafeLog.w(
            TAG,
            "$prefix outcome=Found source=$sourceLabel " +
                "matched='${match?.trackName ?: "unknown"}' " +
                "by '${match?.artistName ?: "unknown"}' " +
                "candidateDurationMs=${candidateDurationMs ?: "unknown"} " +
                "queryDurationMs=${queryDurationMs ?: "unknown"} " +
                "gapMs=${gapMs ?: "unknown"} " +
                "firstLineMs=${firstLineMs ?: "none"} " +
                "synced=${content.synced}" +
                if (viaCache) " via=cache" else ""
        )
    }

    /** A source that used up its whole per-source budget in one lookup. */
    private class SourceBudgetExceeded(label: String) :
        Exception("Lyrics source $label exceeded the per-source time budget")

    /**
     * vc215: [OnlineLyricsSource.search] under the per-source budget.
     * [withTimeoutOrNull] returning null can only mean the budget
     * elapsed (the interface's return is a non-null list); a real
     * cancellation of the lookup itself still propagates as a
     * [CancellationException] from inside the timeout block.
     */
    private suspend fun searchWithBudget(
        source: OnlineLyricsSource,
        query: LyricsQuery
    ): List<OnlineLyricsCandidate> {
        val result = kotlinx.coroutines.withTimeoutOrNull(perSourceBudgetMs) {
            source.search(query)
        }
        return result ?: throw SourceBudgetExceeded(source.label)
    }

    companion object {
        const val TAG = "OnlineLyricsLookup"

        /** vc215: see the [OnlineLyricsLookup] constructor doc. */
        const val DEFAULT_PER_SOURCE_BUDGET_MS = 10_000L
        const val DEFAULT_OVERALL_BUDGET_MS = 15_000L
        const val DEFAULT_STAGGER_MS = 700L

        /** vc258: candidate-list cap per source in the picker. */
        const val MAX_CANDIDATE_OPTIONS = 20

        /** No sources, no disk: every lookup is an honest NoMatch, no network. */
        fun disabled(): OnlineLyricsLookup =
            OnlineLyricsLookup(InMemoryOnlineLyricsCache(), emptyList())

        /**
         * Production wiring: the cache-dir file cache + the keyless
         * sources in fallback order: LRCLIB, NetEase, KuGou (vc209), then
         * QQ Music and Lyrics.ovh (vc210, live-verified — see their class
         * docs), then the vc215 five (Limusic, Unison, LyricsPlus,
         * Lrc.Red, YouTube — each admitted only after live tests from
         * the build network returned correct lyrics; see their class
         * docs). The user's Settings order/disabled choices are applied
         * per lookup, not baked in here.
         */
        fun production(storagePaths: AppStoragePaths): OnlineLyricsLookup =
            OnlineLyricsLookup(
                cache = FileOnlineLyricsCache(File(storagePaths.cacheDir, FileOnlineLyricsCache.DIR_NAME)),
                sources = listOf(
                    LrcLibSource(), NetEaseSource(), KuGouSource(),
                    QQMusicSource(), LyricsOvhSource(),
                    LimusicSource(), UnisonSource(), LyricsPlusSource(),
                    LrcRedSource(), YouTubeMusicSource()
                )
            )
    }
}
