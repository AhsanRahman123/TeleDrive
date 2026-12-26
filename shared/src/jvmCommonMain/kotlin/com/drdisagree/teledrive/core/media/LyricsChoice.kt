package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.AppStoragePaths
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * vc258: one pickable lyrics candidate for the source picker — the
 * ranked, assessed form of an [OnlineLyricsCandidate], carrying
 * everything the picker row shows and everything applying it needs
 * (cleaned content now, raw text for the cache/choice record).
 */
data class LyricsCandidateOption(
    val sourceLabel: String,
    val trackName: String,
    val artistName: String,
    val durationSeconds: Double?,
    val synced: Boolean,
    /** First real lines, for the picker row preview. */
    val previewLines: List<String>,
    val content: LyricsContent,
    val syncedText: String?,
    val plainText: String?,
    val credit: String?,
    val fingerprint: String,
    /** Automatic-selection verdict; manual pick may override it. */
    val acceptable: Boolean,
    /** Machine reasons: title / artist / duration / filler / empty. */
    val rejectReasons: List<String>,
    val hadJunk: Boolean,
    val identityVerified: Boolean,
    val score: Double,
    /** vc263 ranking keys, mirroring [LyricsCandidateScorer.rank]. */
    val identityTier: Int = 0,
    val durationGapSeconds: Double? = null
) {
    /** vc263 ~2 s gap bucket; unknown duration last. */
    val durationGapBucket: Int
        get() = durationGapSeconds?.let { (it / 2.0).toInt() }
            ?: Int.MAX_VALUE
}

/**
 * vc263: picker candidate order = automatic selection order
 * (acceptable, identity tier, duration-gap bucket unknown-last,
 * quality score), so the merged multi-source list cannot put a
 * clean wrong cut above the correct-duration candidate.
 */
val LYRICS_CANDIDATE_OPTION_ORDER: Comparator<LyricsCandidateOption> =
    compareByDescending<LyricsCandidateOption> { it.acceptable }
        // vc265: duration bucket outranks identity tier, as in rank().
        .thenBy { it.durationGapBucket }
        .thenByDescending { it.identityTier }
        .thenByDescending { it.score }
        .thenBy { it.durationGapSeconds ?: Double.MAX_VALUE }

internal fun LyricsCandidateAssessment.toOption(sourceLabel: String): LyricsCandidateOption {
    val cleaned = content ?: LyricsContent(emptyList(), synced = false)
    return LyricsCandidateOption(
        sourceLabel = sourceLabel,
        // Bug-hunt H3: unverified identity is unknown, never the
        // query echoed as the matched recording.
        trackName = candidate.trackName.takeIf { candidate.identityVerified }
            ?: "",
        artistName = candidate.artistName.takeIf { candidate.identityVerified }
            ?: "",
        durationSeconds = candidate.durationSeconds
            .takeIf { candidate.identityVerified },
        synced = cleaned.synced,
        previewLines = cleaned.lines.take(2).map { it.text },
        content = cleaned,
        // vc265: a demoted-to-plain candidate applies/caches as plain;
        // its drifting synced text is not stored to resurrect later.
        syncedText = if (demotedToPlain) null else candidate.syncedLyrics,
        // Demoted plain text itself is stored, so applying/caching
        // it can never resurrect the unproven timings or store an
        // empty entry that delete-and-refetches every play.
        plainText = if (demotedToPlain) {
            cleaned.plainText
        } else {
            candidate.plainLyrics
        },
        credit = candidate.credit,
        fingerprint = fingerprint ?: lyricsFingerprint(cleaned),
        acceptable = acceptable,
        rejectReasons = rejectReasons,
        hadJunk = quality?.hadJunk == true,
        identityVerified = candidate.identityVerified,
        score = score,
        identityTier = identityTier,
        durationGapSeconds = durationGapSeconds
    )
}

/** Source label recorded for lyrics that come from the file itself. */
const val LYRICS_SOURCE_FILE = "file"

/** vc265 choice-store version. Pre-vc265 records decode as 0. */
const val LYRICS_CHOICE_VERSION = 1

/**
 * vc258: the remembered per-song lyrics choice. Stored in app files
 * (never cacheDir — a cache clear must not resurrect wrong lyrics or
 * forget the user's pick). [sourceLabel] is [LYRICS_SOURCE_FILE] or an
 * online source label; null means no manual choice, only rejections.
 * Online choices carry their text so reopening the song restores the
 * exact picked lyrics with no network. [previous] is the undo slot:
 * the choice that was live before the last change.
 */
@Serializable
data class LyricsChoiceRecord(
    val songKey: String,
    val sourceLabel: String? = null,
    val editedTrack: String? = null,
    val editedArtist: String? = null,
    val fingerprint: String? = null,
    val syncedText: String? = null,
    val plainText: String? = null,
    val credit: String? = null,
    val rejectedFingerprints: List<String> = emptyList(),
    val previous: LyricsChoiceSnapshot? = null,
    /** vc265: 0 = pre-vc265 record (revalidated on serve). */
    val version: Int = 0,
    /** vc265 provenance of the matched recording. */
    val matchedTrack: String? = null,
    val matchedArtist: String? = null,
    val matchedDurationSeconds: Double? = null,
    val queryDurationSeconds: Int? = null,
    val identityVerified: Boolean = true,
    /**
     * vc265 per-song constant-shift offset, existing sign convention
     * (positive = lyrics earlier). Fixes a constant intro shift only;
     * it cannot fix growing drift. Reset on manual source change.
     */
    val perSongOffsetMs: Long = 0,
    /** True when the user deliberately picked/restored this record. */
    val manualOverride: Boolean = false
) {
    fun snapshot(): LyricsChoiceSnapshot = LyricsChoiceSnapshot(
        sourceLabel = sourceLabel,
        editedTrack = editedTrack,
        editedArtist = editedArtist,
        fingerprint = fingerprint,
        syncedText = syncedText,
        plainText = plainText,
        credit = credit,
        version = version,
        matchedTrack = matchedTrack,
        matchedArtist = matchedArtist,
        matchedDurationSeconds = matchedDurationSeconds,
        queryDurationSeconds = queryDurationSeconds,
        identityVerified = identityVerified,
        perSongOffsetMs = perSongOffsetMs,
        manualOverride = manualOverride
    )

    /**
     * vc265 revalidation on serve. An old (version 0) remembered
     * SYNCED pick is demoted to a one-time re-search when its matched
     * metadata cannot prove it fits this file under the current gate
     * (gap > 5 s, variant mismatch > 2 s, or matched duration
     * unknown). Plain, current-version, and deliberately
     * picked/restored (manualOverride) records serve as-is. The
     * caller keeps this record in the undo slot when demoting.
     */
    fun needsRevalidationDemotion(query: LyricsQuery?): Boolean {
        if (version >= LYRICS_CHOICE_VERSION || manualOverride) return false
        if (sourceLabel == null || sourceLabel == LYRICS_SOURCE_FILE) return false
        val content = rememberedContent() ?: return false
        if (!content.synced) return false
        // vc271: unknown duration is unproven, not drifting —
        // only a known gap beyond the gate demotes.
        if (query == null) return false
        val assessment = LyricsCandidateScorer.assess(
            OnlineLyricsCandidate(
                trackName = matchedTrack ?: editedTrack ?: query.track,
                artistName = matchedArtist ?: editedArtist ?: query.artist,
                durationSeconds = matchedDurationSeconds,
                plainLyrics = plainText,
                syncedLyrics = syncedText,
                credit = credit,
                identityVerified = identityVerified &&
                    matchedTrack != null
            ),
            query
        )
        return assessment.demotedToPlain || !assessment.acceptable
    }

    /** The remembered online content, junk-cleaned; null for file/none. */
    fun rememberedContent(): LyricsContent? {
        if (sourceLabel == null || sourceLabel == LYRICS_SOURCE_FILE) return null
        val raw = OnlineLyricsCandidate(
            trackName = "",
            artistName = "",
            plainLyrics = plainText,
            syncedLyrics = syncedText,
            credit = credit
        ).toContent() ?: return null
        return LyricsJunkFilter.assess(raw).cleanedContent
    }
}

@Serializable
data class LyricsChoiceSnapshot(
    val sourceLabel: String? = null,
    val editedTrack: String? = null,
    val editedArtist: String? = null,
    val fingerprint: String? = null,
    val syncedText: String? = null,
    val plainText: String? = null,
    val credit: String? = null,
    val version: Int = 0,
    val matchedTrack: String? = null,
    val matchedArtist: String? = null,
    val matchedDurationSeconds: Double? = null,
    val queryDurationSeconds: Int? = null,
    val identityVerified: Boolean = true,
    val perSongOffsetMs: Long = 0,
    val manualOverride: Boolean = false
) {
    fun toRecord(
        songKey: String,
        rejectedFingerprints: List<String>
    ): LyricsChoiceRecord = LyricsChoiceRecord(
        songKey = songKey,
        sourceLabel = sourceLabel,
        editedTrack = editedTrack,
        editedArtist = editedArtist,
        fingerprint = fingerprint,
        syncedText = syncedText,
        plainText = plainText,
        credit = credit,
        rejectedFingerprints = rejectedFingerprints,
        version = version,
        matchedTrack = matchedTrack,
        matchedArtist = matchedArtist,
        matchedDurationSeconds = matchedDurationSeconds,
        queryDurationSeconds = queryDurationSeconds,
        identityVerified = identityVerified,
        perSongOffsetMs = perSongOffsetMs,
        manualOverride = manualOverride
    )
}

/**
 * Song identity for the choice record: the file/entry id when the
 * route has one, else normalised query + duration (unicode-aware, so
 * Hangul titles no longer collide).
 */
fun lyricsSongKey(fileId: String?, query: LyricsQuery): String {
    val id = fileId?.trim()?.takeIf { it.isNotEmpty() }
    if (id != null) return "id:$id"
    return "q:" + normalizeLyricsText(query.track) + "|" +
        normalizeLyricsText(query.artist) + "|" +
        (query.durationSeconds?.toString() ?: "nodur")
}

interface LyricsChoiceStore {
    suspend fun get(songKey: String): LyricsChoiceRecord?
    suspend fun put(record: LyricsChoiceRecord)
}

/** Test / unwired store: process memory only. */
class InMemoryLyricsChoiceStore : LyricsChoiceStore {
    private val entries = mutableMapOf<String, LyricsChoiceRecord>()
    private val mutex = Mutex()

    override suspend fun get(songKey: String): LyricsChoiceRecord? =
        mutex.withLock { entries[songKey] }

    override suspend fun put(record: LyricsChoiceRecord) {
        mutex.withLock { entries[record.songKey] = record }
    }
}

/**
 * Production store: one small JSON file per song under
 * `<app filesDir>/lyrics-choices/`. App files, not cache: the user's
 * pick and rejections are user data and must survive cache clears.
 */
class FileLyricsChoiceStore(private val dir: File) : LyricsChoiceStore {

    constructor(storagePaths: AppStoragePaths) :
        this(File(storagePaths.filesDir, DIR_NAME))

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    override suspend fun get(songKey: String): LyricsChoiceRecord? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val file = fileFor(songKey)
                if (!file.isFile) return@withLock null
                runCatching {
                    json.decodeFromString(
                        LyricsChoiceRecord.serializer(),
                        file.readText(Charsets.UTF_8)
                    )
                }.getOrNull()
            }
        }

    override suspend fun put(record: LyricsChoiceRecord) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    dir.mkdirs()
                    fileFor(record.songKey).writeText(
                        json.encodeToString(LyricsChoiceRecord.serializer(), record),
                        Charsets.UTF_8
                    )
                }.onFailure { SafeLog.w(TAG, "Lyrics choice write failed", it) }
            }
        }
    }

    private fun fileFor(songKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(songKey.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json")
    }

    companion object {
        const val TAG = "LyricsChoiceStore"
        const val DIR_NAME = "lyrics-choices"
    }
}
