package com.drdisagree.teledrive.core.media

import java.security.MessageDigest
import java.text.Normalizer

/**
 * vc263 (lyrics sync regression vc257 -> vc262): duration closeness
 * is restored as the priority inside an identity tier. vc258's
 * weighted score let quality/coverage bonuses (up to ~28) outweigh
 * duration closeness (max penalty 11), so a clean wrong cut 8-10 s
 * off — or with unknown duration — beat the correct-duration
 * candidate and every line landed late with wrong intervals.
 * Ranking is now (acceptable, identity tier, known-gap bucket with
 * unknown last, quality score): quality only breaks near-equal
 * gaps (same ~2 s bucket), never a >2 s gap difference. Embedded
 * lyrics fall through only for true junk (boilerplate/caption
 * dominated), not repeated-chorus unique-line heuristics.
 *
 * vc258: lyrics content quality + candidate identity scoring.
 *
 * The vc257 phone test (SHEESH by BABYMONSTER) showed junk lyrics —
 * "This is AI generated content" plus repeated [음악] caption lines —
 * with no way to change source. Two holes made that possible and
 * permanent: match selection never looked at the CONTENT (any candidate
 * whose duration was close enough won, whatever its text said), and
 * identity was ranking-only (a wrong song with a close duration could
 * win; Hangul titles normalised to empty and matched everything).
 *
 * This file is the pure decision layer that closes both:
 * - [LyricsJunkFilter] strips ONLY exact whole-line boilerplate at the
 *   edges and exact whole-line caption tags from closed lists. It can
 *   never delete a real line: no substring matching, section tags like
 *   [Chorus]/[Verse] are not in the lists, and content that would be
 *   emptied is reported unusable instead of returned blank.
 * - [LyricsQuality] measures filler ratio / unique real lines so a
 *   filler-dominated candidate loses to a clean one (and embedded junk
 *   falls through to online instead of winning forever).
 * - [LyricsCandidateScorer] requires title identity, rejects a known
 *   dissimilar artist, keeps the vc257 duration rules (known gap > 10 s
 *   rejected, unknown duration ranks last), and ranks by identity +
 *   quality + coverage. Self-certifying candidates (Lyrics.ovh /
 *   Limusic, whose identity fields are copied from the query) score as
 *   UNVERIFIED identity — usable, but never as an exact match.
 */

/**
 * Unicode-aware normalised comparison form: lowercase, diacritics
 * folded, every letter/number kept (Hangul, kana, Han, Cyrillic…),
 * everything else collapsed to single spaces. vc258 replaces the old
 * `[^a-z0-9]` form, under which a Hangul title normalised to "" and
 * therefore "matched" every other Hangul title and collided in the
 * cache key.
 */
internal fun normalizeLyricsText(value: String): String {
    val folded = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    val out = StringBuilder(folded.length)
    var lastWasSpace = true
    for (c in folded) {
        if (c.isLetterOrDigit()) {
            out.append(c)
            lastWasSpace = false
        } else if (!lastWasSpace) {
            out.append(' ')
            lastWasSpace = true
        }
    }
    return out.toString().trim()
}

/** Similarity of two track/artist strings, 0.0–1.0, on normalised text. */
internal fun lyricsTextSimilarity(a: String, b: String): Double {
    val na = normalizeLyricsText(stripFeaturing(a))
    val nb = normalizeLyricsText(stripFeaturing(b))
    if (na.isEmpty() || nb.isEmpty()) return 0.0
    if (na == nb) return 1.0
    val joinedA = na.replace(" ", "")
    val joinedB = nb.replace(" ", "")
    if (joinedA == joinedB) return 1.0
    val tokensA = na.split(' ').toSet()
    val tokensB = nb.split(' ').toSet()
    val intersection = tokensA.intersect(tokensB).size
    val union = tokensA.union(tokensB).size
    val jaccard = if (union == 0) 0.0 else intersection.toDouble() / union
    // Containment ("Sheesh" inside "Sheesh Japanese ver") is a strong
    // same-song signal, scaled by how much extra the longer side adds.
    val smaller = minOf(tokensA.size, tokensB.size)
    val larger = maxOf(tokensA.size, tokensB.size)
    val containment = if (intersection == smaller && smaller > 0) {
        0.65 + 0.35 * (smaller.toDouble() / larger)
    } else {
        0.0
    }
    val charSimilarity = levenshteinRatio(joinedA, joinedB)
    return maxOf(jaccard, containment, charSimilarity)
}

private fun stripFeaturing(value: String): String {
    val lower = value.lowercase()
    for (marker in listOf(" feat.", " feat ", " ft.", " ft ", " featuring ", "(feat", "[feat")) {
        val index = lower.indexOf(marker)
        if (index > 0) return value.substring(0, index)
    }
    return value
}

private fun levenshteinRatio(a: String, b: String): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    val maxLen = maxOf(a.length, b.length)
    // Bounded: identity strings are short; a huge string is not a title.
    if (maxLen > 200) return 0.0
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(
                previous[j] + 1,
                current[j - 1] + 1,
                previous[j - 1] + cost
            )
        }
        val swap = previous
        previous = current
        current = swap
    }
    return 1.0 - previous[b.length].toDouble() / maxLen
}

/** What the junk filter found in one lyrics payload. */
data class LyricsQualityAssessment(
    /** Content with junk lines removed; null when nothing real remains. */
    val cleanedContent: LyricsContent?,
    val totalLines: Int,
    val fillerLines: Int,
    val realLines: Int,
    val uniqueRealLines: Int,
    val strippedBoilerplate: Boolean,
    val strippedCaptionTags: Boolean,
    /** Lines stripped as boilerplate/caption junk (blanks excluded). */
    val junkLines: Int = 0,
    /**
     * vc273 point 18b: lines carrying an INLINE caption tag
     * ("...where is your [music] dad?") — auto-caption prose, the
     * Papaoutai shape. The tags are stripped from the cleaned
     * text; a payload where they recur is caption-dominated.
     */
    val captionTagLines: Int = 0
) {
    val fillerRatio: Double
        get() = if (totalLines == 0) 1.0 else fillerLines.toDouble() / totalLines

    /** At least one real line survived cleaning. */
    val usable: Boolean get() = cleanedContent != null && realLines > 0

    /**
     * True-junk-dominated (vc263): nothing real survives, or the
     * stripped boilerplate/caption junk is at least as much as the
     * real content. Such content must never win over a clean
     * candidate, and embedded junk like this falls through to the
     * online sources (staying pickable as "From file").
     *
     * Deliberately NOT the vc258 unique-line heuristics: a
     * repeated-chorus song (few unique lines, many repeats) is real
     * lyrics, and judging it filler-dominated made correct embedded
     * synced lyrics fall through to a wrong-cut online candidate.
     * Blank separator lines are not junk either.
     */
    val fillerDominated: Boolean
        get() = !usable || (junkLines > 0 && junkLines >= realLines) ||
            (captionTagLines >= 3 && captionTagLines * 3 >= totalLines)

    /** True when cleaning removed something (shown as a quality flag). */
    val hadJunk: Boolean get() = strippedBoilerplate || strippedCaptionTags
}

object LyricsJunkFilter {

    /**
     * Exact whole-line boilerplate (normalised form), stripped only at
     * the very start/end of the lyrics. Closed list on purpose: a real
     * lyric line that merely CONTAINS these words is never touched.
     */
    private val BOILERPLATE_LINES = setOf(
        "this is ai generated content",
        "this is an ai generated content",
        "ai generated content",
        "this content is ai generated",
        "this is ai generated",
        "generated by ai",
        "ai generated lyrics",
        "these lyrics are ai generated",
        "this song is ai generated",
        "lyrics generated by ai"
    )

    /**
     * Exact whole-line caption tags (the line is ONLY the tag, in
     * brackets or parentheses). Closed list: section tags such as
     * [Chorus], [Verse], [Bridge], [Intro], [Outro] are deliberately
     * absent and always kept.
     */
    private val CAPTION_TAGS = setOf(
        "음악", "music", "applause", "박수", "cheering", "환호",
        "laughter", "laughing", "웃음", "instrumental", "간주",
        "silence", "crowd cheering", "audience applause", "♪", "♫"
    )

    fun assess(content: LyricsContent): LyricsQualityAssessment {
        val lines = content.lines
        if (lines.isEmpty()) {
            return LyricsQualityAssessment(null, 0, 0, 0, 0, false, false)
        }
        val keep = BooleanArray(lines.size) { true }
        var strippedBoilerplate = false
        var strippedCaptionTags = false
        var junkLines = 0

        // Boilerplate: consecutive exact matches at each edge only.
        var start = 0
        while (start < lines.size && isBoilerplate(lines[start].text)) {
            keep[start] = false
            strippedBoilerplate = true
            junkLines++
            start++
        }
        var end = lines.lastIndex
        while (end >= start && isBoilerplate(lines[end].text)) {
            keep[end] = false
            strippedBoilerplate = true
            junkLines++
            end--
        }
        // Caption tags: whole-line only, anywhere.
        for (index in lines.indices) {
            if (keep[index] && isCaptionTag(lines[index].text)) {
                keep[index] = false
                strippedCaptionTags = true
                junkLines++
            }
        }

        // vc273 point 18b: inline caption tags anywhere in a line
        // are stripped (closed tag list only — [Chorus] and real
        // bracketed words survive), the line is counted as caption
        // prose, and its word timings are dropped because the text
        // changed under them (line timing stays).
        var captionTagLines = 0
        val cleanedLines = lines.mapIndexed { index, line ->
            if (!keep[index]) return@mapIndexed line
            val stripped = stripInlineCaptionTags(line.text)
            if (stripped != line.text) {
                captionTagLines++
                strippedCaptionTags = true
                line.copy(
                    text = stripped,
                    words = null
                )
            } else {
                line
            }
        }
        val keptLines = cleanedLines.filterIndexed { index, _ -> keep[index] }
            .filter { it.text.isNotBlank() }
        val filler = lines.size - keptLines.size
        val uniqueReal = keptLines
            .map { normalizeLyricsText(it.text) }
            .filter { it.isNotEmpty() }
            .toSet().size
        return LyricsQualityAssessment(
            cleanedContent = if (keptLines.isEmpty()) {
                null
            } else {
                content.copy(lines = keptLines)
            },
            totalLines = lines.size,
            fillerLines = filler,
            realLines = keptLines.size,
            uniqueRealLines = uniqueReal,
            strippedBoilerplate = strippedBoilerplate,
            strippedCaptionTags = strippedCaptionTags,
            junkLines = junkLines,
            captionTagLines = captionTagLines
        )
    }

    /**
     * Remove inline `[music]` / `(applause)`-style caption tags
     * (closed list) from a line, collapsing the gap. A line that is
     * only a tag becomes blank and is dropped by the caller.
     */
    private fun stripInlineCaptionTags(text: String): String {
        var result = text
        for (tag in CAPTION_TAGS) {
            result = result.replace("[$tag]", " ", ignoreCase = true)
            result = result.replace("($tag)", " ", ignoreCase = true)
        }
        if (result == text) return text
        return result.replace(Regex("\\s+"), " ").trim()
            .replace(" ,", ",").replace(" .", ".")
            .replace(" ?", "?").replace(" !", "!")
    }

    private fun isBoilerplate(text: String): Boolean =
        normalizeLyricsText(text) in BOILERPLATE_LINES

    private fun isCaptionTag(text: String): Boolean {
        val trimmed = text.trim()
        val inner = when {
            trimmed.length >= 2 && trimmed.first() == '[' && trimmed.last() == ']' ->
                trimmed.substring(1, trimmed.lastIndex)
            trimmed.length >= 2 && trimmed.first() == '(' && trimmed.last() == ')' ->
                trimmed.substring(1, trimmed.lastIndex)
            else -> trimmed
        }.trim().lowercase()
        return inner in CAPTION_TAGS
    }
}

/**
 * Stable fingerprint of a lyrics payload (its cleaned real lines), so
 * "wrong lyrics" rejection survives refetch and the same wrong text
 * from another source is recognised too.
 */
fun lyricsFingerprint(content: LyricsContent): String {
    val assessment = LyricsJunkFilter.assess(content)
    val lines = assessment.cleanedContent?.lines ?: content.lines
    val raw = lines.joinToString("\u0001") { normalizeLyricsText(it.text) }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** One candidate after identity + quality assessment. */
data class LyricsCandidateAssessment(
    val candidate: OnlineLyricsCandidate,
    val content: LyricsContent?,
    val quality: LyricsQualityAssessment?,
    val titleSimilarity: Double,
    val artistSimilarity: Double?,
    val durationGapSeconds: Double?,
    /** Acceptable for AUTOMATIC selection (manual pick may override). */
    val acceptable: Boolean,
    val rejectReasons: List<String>,
    val score: Double,
    val fingerprint: String?,
    /** vc265: synced AND duration-proven (known gap within gate). */
    val syncedProven: Boolean = false,
    /** vc265: synced text existed but would drift; plain served instead. */
    val demotedToPlain: Boolean = false,
    /** vc265: variant token (nightcore/live/remix…) on one side only. */
    val variantMismatch: Boolean = false
) {
    /** vc263 identity tier: 2 exact, 1 strong, 0 weak/unverified. */
    val identityTier: Int
        get() = lyricsIdentityTier(titleSimilarity, artistSimilarity)

    /**
     * vc263 duration-gap bucket (~2 s wide); unknown duration is
     * last, below every known accepted gap. Quality ([score]) only
     * breaks ties inside one bucket, so it can never outweigh a
     * >2 s gap difference.
     */
    val durationGapBucket: Int
        get() = durationGapSeconds?.let { (it / 2.0).toInt() }
            ?: Int.MAX_VALUE
}

/**
 * vc263: coarse identity tier for ranking. Exact title+artist is
 * tier 2; a strong containment/variant match ("Song (Japanese
 * ver)") is tier 1; anything merely above the acceptance floor —
 * including self-certifying identity, scored 0.5 — is tier 0.
 * Duration priority applies INSIDE a tier, so a different song
 * with a lucky duration never beats the right song, and quality
 * bonuses never beat duration closeness within the tier.
 */
internal fun lyricsIdentityTier(
    titleSimilarity: Double,
    artistSimilarity: Double?
): Int = when {
    titleSimilarity >= 0.95 &&
        (artistSimilarity == null || artistSimilarity >= 0.95) -> 2
    titleSimilarity >= 0.65 &&
        (artistSimilarity == null || artistSimilarity >= 0.5) -> 1
    else -> 0
}

/** vc265 variant tokens: a different cut of the song, not just a title decoration. */
internal val LYRICS_VARIANT_TOKENS = listOf(
    "nightcore", "sped up", "spedup", "slowed", "reverb", "live", "remix"
)

internal fun lyricsVariantTokensIn(title: String): Set<String> {
    val normalized = " " + normalizeLyricsText(title) + " "
    return LYRICS_VARIANT_TOKENS.filter { token ->
        normalized.contains(" $token ")
    }.toSet()
}

/** True when exactly one side carries a variant token the other lacks. */
fun lyricsVariantMismatch(queryTrack: String, candidateTrack: String): Boolean {
    val queryTokens = lyricsVariantTokensIn(queryTrack)
    val candidateTokens = lyricsVariantTokensIn(candidateTrack)
    return queryTokens != candidateTokens &&
        (queryTokens.isNotEmpty() || candidateTokens.isNotEmpty()) &&
        !(queryTokens.containsAll(candidateTokens) &&
            candidateTokens.containsAll(queryTokens))
}

object LyricsCandidateScorer {

    /** Title identity floor for automatic acceptance. */
    const val MIN_TITLE_SIMILARITY = 0.5

    /** Below this, two known artists are different artists. */
    const val MIN_ARTIST_SIMILARITY = 0.34

    private val VARIOUS_ARTISTS = setOf(
        "various artists", "various", "va", "soundtrack", "ost"
    )

    fun assess(
        candidate: OnlineLyricsCandidate,
        query: LyricsQuery
    ): LyricsCandidateAssessment {
        val rawContent = candidate.toContent()
        var quality = rawContent?.let { LyricsJunkFilter.assess(it) }
        var content = quality?.cleanedContent
        val reasons = mutableListOf<String>()
        var demotedToPlain = false

        val durationGap: Double? = if (candidate.identityVerified) {
            val queryDuration = query.durationSeconds
            val candidateDuration = candidate.durationSeconds
            if (queryDuration != null && candidateDuration != null) {
                kotlin.math.abs(candidateDuration - queryDuration.toDouble())
            } else {
                null
            }
        } else {
            // Self-certifying duration (Limusic echoes the query's) is
            // unproven, exactly like an unknown duration.
            null
        }
        // vc265 sync-matching (evidence: official-audio timestamps
        // served to a normal-video cut drift by the intro/offset;
        // a sped-up cut drifts increasingly — no constant fixes it):
        // - automatic SYNCED acceptance needs a known gap <= 5 s;
        // - a variant-token mismatch (nightcore query vs original
        //   candidate, live vs studio…) needs a known gap <= 2 s;
        // - beyond that, plain text is served instead of drifting
        //   synced text when the candidate carries plain text
        //   (plain-over-drifting); synced-only is rejected.
        // - unknown duration (either side, or unverified identity
        //   like Limusic's name fallback echoing the query) is
        //   UNPROVEN: bug-hunt H3 — unproven synced is never served
        //   as sync. It is plain-demoted (the candidate's plain
        //   text, or the synced lines stripped of their timings),
        //   ranked below every known-duration candidate, and the
        //   lookup walk holds it while later sources are checked
        //   for a proven candidate. Honest plain text over
        //   timestamps that may belong to another cut.
        val variantMismatch = candidate.identityVerified &&
            lyricsVariantMismatch(query.track, candidate.trackName)
        val syncedContent = content?.takeIf { it.synced }
        if (syncedContent != null) {
            val gate = if (variantMismatch) {
                LrcLibMatch.MAX_VARIANT_GAP_SECONDS
            } else {
                LrcLibMatch.MAX_DURATION_GAP_SECONDS
            }
            val drifting = durationGap != null && durationGap > gate
            val unproven = durationGap == null
            // vc271 (Pranto vc270 video: ours plain unsynced on
            // every real song while ytm-rs word-syncs the same
            // songs): unproven synced is SERVED synced. The
            // vc265 demotion stripped timestamps whenever the
            // duration gap was unknown — which is every
            // word-timed source whose identity/duration the
            // payload does not carry (Limusic always, Unison/
            // LyricsPlus often) and every durationless file.
            // Identity floors above still reject wrong songs,
            // a KNOWN drifting gap still demotes to plain, and
            // the lookup still holds unproven candidates while
            // later sources are checked for a proven one.
            // Plain only when truly no synced exists.
            if (drifting) {
                val plainRaw = candidate.plainLyrics
                    ?.takeIf { it.isNotBlank() }
                    ?.let { LyricsContent.fromText(it) }
                    ?.takeIf { !it.synced }
                    ?.copy(credit = candidate.credit)
                    // Unproven synced-only: derive plain text from
                    // the synced lines themselves (timings and word
                    // timings stripped, never shown as sync).
                    ?: null
                val plainQuality = plainRaw?.let { LyricsJunkFilter.assess(it) }
                val plainCleaned = plainQuality?.cleanedContent
                if (plainCleaned != null && plainQuality?.usable == true &&
                    !plainQuality.fillerDominated
                ) {
                    content = plainCleaned
                    quality = plainQuality
                    demotedToPlain = true
                } else if (drifting) {
                    reasons += if (variantMismatch) "variant" else "duration"
                }
            }
        }
        val syncedProven = content?.synced == true &&
            durationGap != null &&
            durationGap <= if (variantMismatch) {
                LrcLibMatch.MAX_VARIANT_GAP_SECONDS
            } else {
                LrcLibMatch.MAX_DURATION_GAP_SECONDS
            }

        val titleSimilarity: Double
        val artistSimilarity: Double?
        if (candidate.identityVerified) {
            titleSimilarity = lyricsTextSimilarity(candidate.trackName, query.track)
            if (titleSimilarity < MIN_TITLE_SIMILARITY) reasons += "title"
            artistSimilarity = when {
                query.artist.isBlank() || candidate.artistName.isBlank() -> null
                normalizeLyricsText(candidate.artistName) in VARIOUS_ARTISTS ||
                    normalizeLyricsText(query.artist) in VARIOUS_ARTISTS -> null
                else -> lyricsTextSimilarity(candidate.artistName, query.artist)
            }
            if (artistSimilarity != null && artistSimilarity < MIN_ARTIST_SIMILARITY) {
                reasons += "artist"
            }
        } else {
            // Identity copied from the query proves nothing; score it
            // neutral and flag it, never as an exact match.
            titleSimilarity = 0.5
            artistSimilarity = null
        }

        if (content == null || quality?.usable != true) {
            reasons += "empty"
        } else if (quality.fillerDominated) {
            reasons += "filler"
        }

        val coverageBonus = coverageBonus(content, query)
        // vc270: word/syllable timings are what the animated sync
        // sweep runs on. Between equally proven candidates (same
        // duration bucket and identity tier — ranking order above
        // score), prefer the word-timed one so the sweep actually
        // arrives instead of a static line highlight. The bonus
        // lives inside score only: it can never outrank a better
        // duration bucket or identity tier.
        val wordTimedBonus = if (
            content?.synced == true &&
            content.lines.any { !it.words.isNullOrEmpty() }
        ) {
            6.0
        } else {
            0.0
        }
        val score = titleSimilarity * 40.0 +
            (artistSimilarity ?: 0.5) * 20.0 +
            (if (content?.synced == true) 8.0 else 0.0) +
            wordTimedBonus +
            (1.0 - (quality?.fillerRatio ?: 1.0)) * 10.0 +
            minOf(quality?.uniqueRealLines ?: 0, 20) / 20.0 * 5.0 +
            coverageBonus -
            // vc265: unknown duration is unproven and ranks below
            // EVERY known accepted gap (max 5 s), never above.
            (durationGap ?: 6.0)

        return LyricsCandidateAssessment(
            candidate = candidate,
            content = content,
            quality = quality,
            titleSimilarity = titleSimilarity,
            artistSimilarity = artistSimilarity,
            durationGapSeconds = durationGap,
            acceptable = reasons.isEmpty(),
            rejectReasons = reasons,
            score = score,
            fingerprint = content?.let { lyricsFingerprint(it) },
            syncedProven = syncedProven,
            demotedToPlain = demotedToPlain,
            variantMismatch = variantMismatch
        )
    }

    /**
     * Ranked best-first (vc265): acceptable, then known duration-gap
     * bucket ascending with unknown last, THEN identity tier, then
     * quality score. Duration bucket outranks identity tier: an
     * exact-identity wrong cut (gap 9, now rejected outright for
     * synced; demoted to plain when plain exists) must never beat a
     * strong-identity correct-duration candidate. The title floor
     * in [assess] still guards against a different song winning on
     * duration alone.
     */
    fun rank(
        candidates: List<OnlineLyricsCandidate>,
        query: LyricsQuery
    ): List<LyricsCandidateAssessment> =
        candidates.map { assess(it, query) }
            .sortedWith(
                compareByDescending<LyricsCandidateAssessment> { it.acceptable }
                    .thenBy { it.durationGapBucket }
                    .thenByDescending { it.identityTier }
                    .thenByDescending { it.score }
                    .thenBy { it.durationGapSeconds ?: Double.MAX_VALUE }
            )

    private fun coverageBonus(content: LyricsContent?, query: LyricsQuery): Double {
        if (content == null || !content.synced) return 0.0
        val duration = query.durationSeconds?.takeIf { it > 0 } ?: return 0.0
        val lastMs = content.lines.mapNotNull { it.timeMs }.maxOrNull() ?: return 0.0
        val coverage = lastMs / (duration * 1000.0)
        return 5.0 * (1.0 - minOf(kotlin.math.abs(1.0 - coverage), 1.0))
    }
}
