package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsCandidateOption
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.OnlineLyricsOutcome

/** Where a [LyricsState.Found] payload came from — online lyrics are labelled, never passed off as embedded. */
enum class LyricsOrigin {
    /** From the file itself (embedded tags), a sidecar `.lrc`, or an in-zip companion `.lrc`. */
    EMBEDDED,

    /** Fetched online (vc191 S8) after the file itself yielded no lyrics. */
    ONLINE
}

/**
 * Note 37: state of the lyrics read for the audio now playing.
 * [None] means the file was read, carries no lyrics, and (vc191 S8) the
 * online lookup also found none / could not run; [Unavailable] means
 * no plaintext byte source exists (e.g. an encrypted remote copy) — the two
 * are never conflated in the UI.
 */
sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState

    /**
     * [sourceLabel] is the honest UI marker for online lyrics, e.g.
     * "Lyrics from LRCLIB"; it is null for embedded lyrics, which need
     * no marker. [origin] defaults to [LyricsOrigin.EMBEDDED] so every
     * pre-S8 construction keeps its exact meaning.
     */
    data class Found(
        val content: LyricsContent,
        val origin: LyricsOrigin = LyricsOrigin.EMBEDDED,
        val sourceLabel: String? = null,
        /** vc265 matched-recording label seam for player UI. */
        val matchedTrack: String? = null,
        val matchedArtist: String? = null,
        val matchedDurationSeconds: Double? = null,
        val durationGapSeconds: Double? = null,
        val syncedProven: Boolean = false,
        val demotedToPlain: Boolean = false
    ) : LyricsState

    data object None : LyricsState
    data object Unavailable : LyricsState

    /**
     * vc211: the honest end state of a MANUAL per-song source pick (the
     * lyrics view's source picker): the user asked for [sourceLabel]
     * specifically, so a miss is reported against THAT source — never
     * silently replaced by another source's result. [failed] separates
     * "the source answered and had nothing" (false) from "the source
     * could not be reached / errored" (true); the UI words them
     * differently and both keep the picker one tap away.
     */
    data class NotFoundOnSource(
        val sourceLabel: String,
        val failed: Boolean = false
    ) : LyricsState
}

/**
 * vc211: a manual-pick outcome as a lyrics state. A found fetch is
 * labelled with the source that actually served it; a miss/error keeps
 * the PICKED label (that is the source the user must hear about), in
 * [LyricsState.NotFoundOnSource]. Pure decision, unit-tested.
 */
fun lyricsStateForManualOutcome(
    outcome: OnlineLyricsOutcome,
    pickedSourceLabel: String
): LyricsState = when (outcome) {
    is OnlineLyricsOutcome.Found -> LyricsState.Found(
        content = outcome.content,
        origin = LyricsOrigin.ONLINE,
        sourceLabel = "Lyrics from ${outcome.sourceLabel}",
        matchedTrack = outcome.matchedTrack,
        matchedArtist = outcome.matchedArtist,
        matchedDurationSeconds = outcome.matchedDurationSeconds,
        durationGapSeconds = outcome.durationGapSeconds,
        syncedProven = outcome.syncedProven,
        demotedToPlain = outcome.demotedToPlain
    )
    OnlineLyricsOutcome.NoMatch ->
        LyricsState.NotFoundOnSource(pickedSourceLabel, failed = false)
    OnlineLyricsOutcome.Failed ->
        LyricsState.NotFoundOnSource(pickedSourceLabel, failed = true)
}

/**
 * vc200 Item 9: the audio player's stage is the lyrics' home — the
 * content the stage renders inline, or null when the stage must show
 * artwork/title only (and reserve NO space for lyrics, so a track with
 * no lyrics leaves no empty void). Pure decision, unit-tested.
 */
fun stageLyricsContent(state: LyricsState?): LyricsContent? =
    (state as? LyricsState.Found)?.content

/** Whether the stage's inline lyrics region exists at all for [state]. */
fun stageShowsLyrics(state: LyricsState?): Boolean = stageLyricsContent(state) != null

/**
 * vc202 W2 note 3(d): the same stage decision with the user's persisted
 * show/hide lyrics choice applied. Hidden lyrics reserve NO stage space,
 * exactly like a track with no lyrics — the artwork block centres in the
 * full stage again. The lyrics themselves are untouched: showing them
 * again brings the same content back.
 */
fun stageLyricsContent(state: LyricsState?, lyricsVisible: Boolean): LyricsContent? =
    if (lyricsVisible) stageLyricsContent(state) else null

/** Whether the stage's inline lyrics region exists, honouring [lyricsVisible]. */
fun stageShowsLyrics(state: LyricsState?, lyricsVisible: Boolean): Boolean =
    stageLyricsContent(state, lyricsVisible) != null

/**
 * vc202 W2 note 3(a): the seek target for tapping lyric line [index], or
 * null when the tap must not seek. Only synced lyrics seek, to the tapped
 * line's own real timestamp — untimed lyrics have no timestamps and
 * timings are never estimated (Note 37 hard rule), so their taps return
 * null and do nothing.
 */
fun lyricSeekTargetMs(content: LyricsContent, index: Int): Long? {
    if (!content.synced) return null
    return content.lines.getOrNull(index)?.timeMs
}

/**
 * vc202 W2 note 3(b): whether the lyrics view is currently following the
 * playback position (auto-scroll) or the user has taken control of the
 * scroll. State: just [suspended]. Transitions: a genuine user scroll
 * suspends following; an explicit tap on the return-to-current-line
 * affordance, a tap on a line to seek, or a new track/content resumes
 * it. Invariant: an advancing active line NEVER clears a suspension —
 * auto-scroll must not fight a user who is reading ahead or behind.
 * Liveness: while not suspended and a synced active line exists, the
 * view scrolls to that line.
 */
data class LyricsFollowState(val suspended: Boolean = false)

/** A genuine user scroll of the lyrics list: following suspends. */
fun lyricsFollowOnUserScroll(state: LyricsFollowState): LyricsFollowState =
    state.copy(suspended = true)

/** The user tapped the return-to-current-line affordance: following resumes. */
fun lyricsFollowOnReturnToCurrentLine(state: LyricsFollowState): LyricsFollowState =
    state.copy(suspended = false)

/** The user tapped a line to seek: that line becomes current, following resumes. */
fun lyricsFollowOnLineSeek(state: LyricsFollowState): LyricsFollowState =
    state.copy(suspended = false)

/** Whether auto-scroll to the active line may run right now. */
fun lyricsShouldAutoScroll(state: LyricsFollowState, synced: Boolean, activeIndex: Int): Boolean =
    synced && !state.suspended && activeIndex >= 0

/**
 * vc212 (vc211 Note 5 tweak): the honest interaction set for UNSYNCED
 * lyrics. Lyrics.ovh (and embedded USLT / plain sidecars) serve plain
 * text with no timestamps, so tap-to-jump is impossible — timings are
 * never fabricated (Note 37 hard rule) and [lyricSeekTargetMs] stays
 * null for every unsynced line. What plain text CAN honestly offer is
 * what this describes: the whole text as ONE selectable block (so a
 * long-press selects across lines and the platform selection toolbar
 * offers Copy / Select all) inside a freely scrollable region.
 * [selectableText] is the content's own plain text, line-for-line —
 * no timestamps are added, removed lines are never invented.
 */
data class UnsyncedLyricsInteraction(
    val selectableText: String,
    val scrollable: Boolean = true,
    val selectable: Boolean = true
)

/**
 * vc212: the unsynced interaction for [content], or null when the
 * content is SYNCED — synced lyrics keep their existing per-line
 * rendering (highlight, auto-scroll, tap-a-line-to-jump) untouched and
 * never take this path. Pure decision, unit-tested.
 */
fun unsyncedLyricsInteraction(content: LyricsContent): UnsyncedLyricsInteraction? {
    if (content.synced) return null
    return UnsyncedLyricsInteraction(selectableText = content.plainText)
}

/** Whether the return-to-current-line affordance should be offered. */
fun lyricsShouldShowReturnToCurrentLine(
    state: LyricsFollowState,
    synced: Boolean,
    activeIndex: Int
): Boolean = synced && state.suspended && activeIndex >= 0

/**
 * vc215: a script the romanization option (Limusic's "Lyrics
 * romanization") can read, with the code it is persisted under in
 * [com.drdisagree.teledrive.domain.model.UserPreferences.lyricsRomanizationLanguages].
 */
enum class LyricsScript(val preferenceCode: String) {
    CHINESE("zh"),
    JAPANESE("ja"),
    KOREAN("ko")
}

/**
 * vc215: the script one lyrics line is written in, or null for Latin /
 * other scripts (which never get a reading). Kana anywhere makes the
 * line Japanese (kanji in a Japanese line are read as Japanese);
 * Hangul makes it Korean; Han characters with no kana make it
 * Chinese. A kanji-only Japanese line is therefore read as Chinese —
 * the known limit of a per-line heuristic with no dictionary, stated
 * rather than hidden.
 */
fun lyricsScriptOf(text: String): LyricsScript? {
    var hasKana = false
    var hasHangul = false
    var hasHan = false
    for (c in text) {
        when (c) {
            in '\uAC00'..'\uD7A3', in '\u1100'..'\u11FF' -> hasHangul = true
            in '\u3040'..'\u30FF' -> hasKana = true
            in '\u4E00'..'\u9FFF', in '\u3400'..'\u4DBF' -> hasHan = true
        }
    }
    return when {
        hasHangul -> LyricsScript.KOREAN
        hasKana -> LyricsScript.JAPANESE
        hasHan -> LyricsScript.CHINESE
        else -> null
    }
}

/**
 * vc215: the Latin-script reading to show under each of [content]'s
 * lines — one entry per line, null where no reading is shown. A line
 * gets a reading only when its script is one of [enabledLanguages]
 * (the user's per-language toggles) and [transliterate] — the
 * platform engine, injected so this decision stays host-testable —
 * returns a real reading for it. A "reading" that comes back
 * identical to the line (the engine left the script untouched) is
 * suppressed: printing the same line twice is not a romanization.
 * Pure display data: the content itself is never modified.
 */
fun lyricsRomanizations(
    content: LyricsContent,
    enabledLanguages: Set<String>,
    transliterate: (String, LyricsScript) -> String?
): List<String?> {
    if (enabledLanguages.isEmpty()) return content.lines.map { null }
    return content.lines.map { line ->
        val script = lyricsScriptOf(line.text) ?: return@map null
        if (script.preferenceCode !in enabledLanguages) return@map null
        transliterate(line.text, script)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != line.text.trim() }
    }
}

/**
 * vc258: everything the lyrics-source picker renders, in one value the
 * ViewModel (or the local-route controller) publishes. The picker is
 * reachable in EVERY lyrics state — embedded, online, cached, none,
 * loading, unavailable, no-candidates — and when every online source
 * is disabled in Settings it still opens and says so plainly.
 */
data class LyricsPickerUiState(
    /** "From file" / "Lyrics from LRCLIB" / "None yet" / "Loading…". */
    val originLabel: String = "None yet",
    val hasFileLyrics: Boolean = false,
    val fileLyricsIsCurrent: Boolean = false,
    /** Enabled online source labels, Settings order. */
    val sourceOptions: List<String> = emptyList(),
    val allSourcesDisabled: Boolean = false,
    /** Editable manual-search identity, prefilled from the song. */
    val queryTrack: String = "",
    val queryArtist: String = "",
    val candidates: List<LyricsCandidateOption> = emptyList(),
    val candidatesLoading: Boolean = false,
    /** Source the candidate list came from; null = not searched yet. */
    val candidatesSourceLabel: String? = null,
    val canUndo: Boolean = false,
    val hasCurrentLyrics: Boolean = false,
    /** vc265: matched recording + gap for the label under the source. */
    val matchedTrack: String? = null,
    val matchedArtist: String? = null,
    val matchedDurationSeconds: Double? = null,
    val durationGapSeconds: Double? = null,
    val syncedProven: Boolean = false,
    val demotedToPlain: Boolean = false,
    /**
     * vc265 per-song constant-shift offset (positive = lyrics
     * earlier). Label it constant-shift only in UI: it fixes an
     * intro shift, never growing drift. Effective display offset =
     * global + this.
     */
    val perSongOffsetMs: Long = 0,
    /**
     * vc273 point 18c: "Word-synced" / "Line-synced" / "Plain text"
     * for the lyrics now showing, null when none. Shown beside the
     * source label, untruncated, on the playing lyrics.
     */
    val syncKindLabel: String? = null,
    /**
     * vc273 point 18a: what the loader is doing right now, in plain
     * words ("Reading lyrics from the file…", "Searching online
     * sources…"). Loading is never a silent empty screen.
     */
    val loadingStageLabel: String = LYRICS_STAGE_READING_FILE
)

const val LYRICS_STAGE_READING_FILE = "Reading lyrics from the file…"
const val LYRICS_STAGE_SEARCHING_ONLINE = "Searching online sources…"
const val LYRICS_STAGE_CHECKING_MATCH = "Checking the best match…"

/** vc273 point 18c: the honest sync kind of [content]. */
fun lyricsSyncKindLabel(content: LyricsContent): String = when {
    !content.synced -> "Plain text"
    content.lines.any { !it.words.isNullOrEmpty() } -> "Word-synced"
    else -> "Line-synced"
}

/**
 * vc273 point 18f: whether an automatic lyrics attempt is worth
 * making for this file at all. Voice messages, recordings and
 * instrumentals burned a full online search (and a Loading screen)
 * on every queue pass. Conservative: a real song name always
 * attempts; only clear voice/recording/instrumental signals skip.
 * Embedded lyrics are unaffected for instrumentals (the caller
 * still reads the file; this gates the online attempt + loading
 * state for voice-like files).
 */
fun lyricsAttemptWorthwhile(
    fileName: String,
    durationMs: Long?,
    mimeType: String = ""
): Boolean {
    val base = fileName.substringBeforeLast('.').lowercase().trim()
    if (base.isEmpty()) return false
    val voiceSignals = listOf(
        "voice message", "voice note", "voicemail", "audio message",
        "recording", "voice_", "voice-", "aud-", "aud_", "ptt-",
        "ptt_", "whatsapp audio", "telegram audio"
    )
    if (voiceSignals.any { base.contains(it) }) return false
    if (base.contains("instrumental")) return false
    // Short opus/ogg with a generic or numeric name is a voice
    // message shape, not a song (songs carry a real title).
    val shortVoiceShape = (durationMs ?: Long.MAX_VALUE) <= 90_000L &&
        (mimeType.contains("opus") || mimeType.contains("ogg") ||
            base.endsWith(".opus")) &&
        (base.all { it.isDigit() || it in " -_." } ||
            base in setOf("audio", "voice", "message", "untitled"))
    if (shortVoiceShape) return false
    return true
}

/** vc258: picker callbacks; every audio route wires the real ones. */
data class LyricsPickerActions(
    val onPickFileLyrics: () -> Unit = {},
    /** Refetch from one source with the (possibly edited) identity. */
    val onPickSource: (sourceLabel: String, track: String, artist: String) -> Unit =
        { _, _, _ -> },
    /** List candidates from one source, or all enabled when null. */
    val onSearchCandidates: (sourceLabel: String?, track: String, artist: String) -> Unit =
        { _, _, _ -> },
    val onPickCandidate: (LyricsCandidateOption) -> Unit = {},
    /** Wrong lyrics: reject current, refetch excluding it. */
    val onRejectCurrent: () -> Unit = {},
    /** Fresh automatic search (cache cleared, current excluded once). */
    val onSearchAgain: () -> Unit = {},
    val onUndo: () -> Unit = {},
    /** vc265: set this song's constant-shift offset (positive = earlier). */
    val onSetPerSongOffsetMs: (Long) -> Unit = {}
)

/**
 * vc258: the always-visible source entry's label for any state. Pure
 * decision, host-tested across the full state x origin matrix: there
 * is no state in which the entry is absent or unlabelled.
 */
fun lyricsSourceEntryLabel(state: LyricsState?): String = when (state) {
    null -> "None yet"
    LyricsState.Idle -> "None yet"
    LyricsState.Loading -> "Loading…"
    LyricsState.None -> "None yet"
    LyricsState.Unavailable -> "None yet"
    is LyricsState.NotFoundOnSource -> "None yet"
    is LyricsState.Found -> state.sourceLabel
        ?: if (state.origin == LyricsOrigin.ONLINE) "Lyrics from online" else "From file"
}

/** vc258: the entry exists in every state, including null-route audio. */
fun lyricsSourceEntryVisible(state: LyricsState?): Boolean = true
