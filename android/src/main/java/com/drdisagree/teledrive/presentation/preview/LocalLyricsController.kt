package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.EmbeddedLyrics
import com.drdisagree.teledrive.core.media.LYRICS_SOURCE_FILE
import com.drdisagree.teledrive.core.media.LocalFileByteSource
import com.drdisagree.teledrive.core.media.LyricsCandidateOption
import com.drdisagree.teledrive.core.media.LYRICS_CANDIDATE_OPTION_ORDER
import com.drdisagree.teledrive.core.media.LyricsChoiceRecord
import com.drdisagree.teledrive.core.media.LyricsChoiceSnapshot
import com.drdisagree.teledrive.core.media.LyricsChoiceStore
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.LyricsJunkFilter
import com.drdisagree.teledrive.core.media.LyricsQualityAssessment
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.LyricsSourcePrefs
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsOutcome
import com.drdisagree.teledrive.core.media.lyricsFingerprint
import com.drdisagree.teledrive.core.media.lyricsSongKey
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * vc258: lyrics session for the LOCAL file route, which previously
 * passed no lyrics state at all (no lyrics, no source option — the
 * missing-option bug on that route). Mirrors PreviewViewModel's
 * session semantics exactly: remembered choice > junk-cleaned
 * embedded (unless filler-dominated/rejected) > cache > automatic
 * online, picker reachable from every state, wrong-lyrics rejection
 * and undo remembered per song in app files.
 */
internal class LocalLyricsController(
    private val scope: CoroutineScope,
    private val lookup: OnlineLyricsLookup,
    private val choiceStore: LyricsChoiceStore,
    private val settingsRepository: SettingsRepository,
    private val mediaMetadataExtractor: MediaMetadataExtractor? = null
) {
    private val _lyricsState = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()

    private val _pickerState = MutableStateFlow(LyricsPickerUiState())
    val pickerState: StateFlow<LyricsPickerUiState> = _pickerState.asStateFlow()

    /** Bug-hunt H2: this song's timing offset (positive = earlier).
     * Effective display offset = global pref + this. */
    private val _perSongOffsetMs = MutableStateFlow(0L)
    val perSongOffsetMs: StateFlow<Long> = _perSongOffsetMs.asStateFlow()

    private var loadKey: String? = null
    private var job: Job? = null
    private var candidatesJob: Job? = null
    private var baseQuery: LyricsQuery? = null
    private var embeddedAssessment: LyricsQualityAssessment? = null
    /** Guardian fix: raw embedded content for re-settle (see
     * PreviewViewModel.lyricsEmbeddedRaw — cleaned content loses the
     * filler verdict and resurrects junk on reject/search-again). */
    private var embeddedRawContent: LyricsContent? = null
    private var songKeyValue: String? = null
    private var choiceRecord: LyricsChoiceRecord? = null
    private var currentSource: String? = null
    private var currentFingerprint: String? = null
    private var pickerTrack: String = ""
    private var pickerArtist: String = ""
    private var lastSearchQuery: LyricsQuery? = null
    private var sourceOptions: List<String> = emptyList()

    val actions: LyricsPickerActions = LyricsPickerActions(
        onPickFileLyrics = { pickFileLyrics() },
        onPickSource = { label, track, artist -> fetchFromSource(label, track, artist) },
        onSearchCandidates = { label, track, artist ->
            searchCandidates(label, track, artist)
        },
        onPickCandidate = { option -> pickCandidate(option) },
        onRejectCurrent = { rejectCurrent() },
        onSearchAgain = { searchAgain() },
        onUndo = { undo() },
        onSetPerSongOffsetMs = { setPerSongOffsetMs(it) }
    )

    private fun setPerSongOffsetMs(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-30_000L, 30_000L)
        _perSongOffsetMs.value = clamped
        val songKey = songKeyValue ?: return
        val record = choiceRecord
        // Preserve version/manualOverride: a timing nudge never
        // locks possibly-unproven lyrics in (bug-hunt H2/M1).
        val updated = record?.copy(perSongOffsetMs = clamped)
            ?: LyricsChoiceRecord(
                songKey = songKey,
                sourceLabel = currentSource,
                fingerprint = currentFingerprint,
                perSongOffsetMs = clamped,
                manualOverride = false
            )
        scope.launch { saveChoice(updated) }
        refreshPicker()
    }

    fun load(path: String, displayName: String) {
        val key = "local-$path"
        if (loadKey == key && _lyricsState.value !is LyricsState.Idle) return
        loadKey = key
        resetSession()
        publish(LyricsState.Loading)
        job?.cancel()
        job = scope.launch {
            // vc270 hard ceiling: never endless Loading.
            val result = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                runCatching { readAndSettle(path, displayName) }
                    .getOrElse { LyricsState.None }
            } ?: LyricsState.None
            if (loadKey == key) publish(result)
        }
    }

    private suspend fun readAndSettle(path: String, displayName: String): LyricsState {
        val (embedded, identity) = try {
            withContext(Dispatchers.IO) {
                LocalFileByteSource(File(path)).use { src ->
                    var head = src.read(0, HEAD_BYTES)
                    val tagEnd = id3TagEnd(head)
                    if (tagEnd != null && tagEnd > head.size) {
                        head = src.read(0, tagEnd.coerceAtMost(MAX_TAG_BYTES))
                    }
                    var parsed = EmbeddedLyrics.parse(head)
                    var tagIdentity = EmbeddedLyrics.parseTagIdentity(head)
                    if ((parsed == null || tagIdentity.isEmpty) &&
                        EmbeddedLyrics.looksLikeMp4(head)
                    ) {
                        val size = src.size()
                        if (size > head.size) {
                            val tailStart = size - minOf(size, HEAD_BYTES.toLong())
                            val tail = src.read(tailStart, HEAD_BYTES)
                            if (parsed == null) parsed = EmbeddedLyrics.parse(tail)
                            if (tagIdentity.isEmpty) {
                                tagIdentity = EmbeddedLyrics.parseTagIdentity(tail)
                            }
                        }
                    }
                    parsed to tagIdentity
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            null to null
        }
        val sidecar = sidecarText(path)?.let { LyricsContent.fromText(it) }
        val best = when {
            embedded?.synced == true -> embedded
            sidecar != null -> sidecar
            else -> embedded
        }
        var query = LyricsQuery.fromFileName(displayName).withTagIdentity(identity)
        if (query.durationSeconds == null) {
            val probedMs = mediaMetadataExtractor?.let { extractor ->
                runCatching {
                    withContext(Dispatchers.IO) {
                        extractor.extract(File(path), MimeTypes.fromFileName(displayName))
                            .durationMs
                    }
                }.getOrNull()
            }
            val seconds = probedMs?.let { (it / 1000).toInt() }?.takeIf { it > 0 }
            if (seconds != null) query = query.copy(durationSeconds = seconds)
        }
        return settle(best, query)
    }

    private suspend fun settle(
        embeddedRaw: LyricsContent?,
        query: LyricsQuery?,
        extraRejected: Set<String> = emptySet()
    ): LyricsState {
        val assessment = embeddedRaw?.let { LyricsJunkFilter.assess(it) }
        embeddedAssessment = assessment
        embeddedRawContent = embeddedRaw
        baseQuery = query
        val songKey = lyricsSongKey(loadKey, query ?: LyricsQuery(track = ""))
        songKeyValue = songKey
        val record = runCatching { choiceStore.get(songKey) }.getOrNull()
        choiceRecord = record
        _perSongOffsetMs.value = record?.perSongOffsetMs ?: 0L
        val rejected = (record?.rejectedFingerprints?.toSet() ?: emptySet()) +
            extraRejected
        pickerTrack = record?.editedTrack ?: query?.track ?: ""
        pickerArtist = record?.editedArtist ?: query?.artist ?: ""
        sourceOptions = enabledLabels()

        val embeddedCleaned = assessment?.cleanedContent
        val embeddedFingerprint = embeddedCleaned?.let { lyricsFingerprint(it) }

        if (record?.sourceLabel == LYRICS_SOURCE_FILE && embeddedCleaned != null) {
            return foundFromFile(embeddedCleaned)
        }
        val remembered = record?.rememberedContent()
        if (record?.sourceLabel != null && remembered != null &&
            record.fingerprint !in rejected
        ) {
            currentSource = record.sourceLabel
            currentFingerprint = record.fingerprint ?: lyricsFingerprint(remembered)
            return LyricsState.Found(
                remembered, LyricsOrigin.ONLINE,
                "Lyrics from ${record.sourceLabel}"
            )
        }
        if (embeddedCleaned != null && assessment?.fillerDominated != true &&
            embeddedFingerprint !in rejected
        ) {
            return foundFromFile(embeddedCleaned)
        }
        if (query != null && !query.isBlank) {
            val prefs = settingsRepository.preferences.first()
            when (val outcome = lookup.lookup(
                query,
                sourceOrder = LyricsSourcePrefs.parseOrder(prefs.lyricsSourceOrder),
                // vc271 approved: skip NetEase on Android
                // (unofficial API, never backbone). PC
                // wiring untouched.
                disabledSources = prefs.lyricsDisabledSources + "NetEase",
                rejectedFingerprints = rejected
            )) {
                is OnlineLyricsOutcome.Found -> {
                    currentSource = outcome.sourceLabel
                    currentFingerprint = outcome.fingerprint
                        ?: lyricsFingerprint(outcome.content)
                    return LyricsState.Found(
                        outcome.content, LyricsOrigin.ONLINE,
                        "Lyrics from ${outcome.sourceLabel}"
                    )
                }
                OnlineLyricsOutcome.NoMatch, OnlineLyricsOutcome.Failed -> Unit
            }
        }
        if (embeddedCleaned != null && embeddedFingerprint !in rejected) {
            return foundFromFile(embeddedCleaned)
        }
        currentSource = null
        currentFingerprint = null
        return LyricsState.None
    }

    private fun foundFromFile(content: LyricsContent): LyricsState {
        currentSource = LYRICS_SOURCE_FILE
        currentFingerprint = lyricsFingerprint(content)
        return LyricsState.Found(content, LyricsOrigin.EMBEDDED, "From file")
    }

    private suspend fun enabledLabels(): List<String> {
        val prefs = settingsRepository.preferences.first()
        return LyricsSourcePrefs.enabledLabels(
            order = LyricsSourcePrefs.parseOrder(prefs.lyricsSourceOrder),
            disabled = prefs.lyricsDisabledSources + "NetEase"
        )
    }

    private fun editedQuery(track: String, artist: String): LyricsQuery =
        LyricsQuery(track.trim(), artist.trim(), baseQuery?.durationSeconds)

    private fun currentSnapshot(): LyricsChoiceSnapshot {
        val content = (_lyricsState.value as? LyricsState.Found)?.content
        return LyricsChoiceSnapshot(
            sourceLabel = currentSource,
            editedTrack = pickerTrack.takeIf { it.isNotBlank() },
            editedArtist = pickerArtist.takeIf { it.isNotBlank() },
            fingerprint = currentFingerprint,
            syncedText = content?.takeIf { it.synced }
                ?.let { LyricsContent.enhancedLrcText(it.lines) },
            plainText = content?.takeIf { !it.synced }?.plainText,
            credit = content?.credit
        )
    }

    private suspend fun saveChoice(record: LyricsChoiceRecord) {
        choiceRecord = record
        runCatching { choiceStore.put(record) }
        refreshPicker()
    }

    private fun fetchFromSource(label: String, track: String, artist: String) {
        val key = loadKey ?: return
        pickerTrack = track
        pickerArtist = artist
        val query = editedQuery(track, artist)
        val previous = currentSnapshot()
        val rejected = choiceRecord?.rejectedFingerprints?.toSet() ?: emptySet()
        job?.cancel()
        publish(LyricsState.Loading)
        job = scope.launch {
            if (label !in enabledLabels()) {
                val restored = runCatching {
                    settle(embeddedRawContent, baseQuery)
                }.getOrElse { LyricsState.None }
                if (loadKey == key) publish(restored)
                return@launch
            }
            val outcome = try {
                lookup.lookupFromSource(query, label, rejected)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                OnlineLyricsOutcome.Failed
            }
            if (loadKey != key) return@launch
            if (outcome is OnlineLyricsOutcome.Found) {
                currentSource = outcome.sourceLabel
                currentFingerprint = outcome.fingerprint
                    ?: lyricsFingerprint(outcome.content)
                songKeyValue?.let { songKey ->
                    saveChoice(
                        LyricsChoiceRecord(
                            songKey = songKey,
                            sourceLabel = outcome.sourceLabel,
                            editedTrack = track.trim().takeIf { it.isNotBlank() },
                            editedArtist = artist.trim().takeIf { it.isNotBlank() },
                            fingerprint = currentFingerprint,
                            syncedText = outcome.content.takeIf { it.synced }
                                ?.let { LyricsContent.enhancedLrcText(it.lines) },
                            plainText = outcome.content.takeIf { !it.synced }?.plainText,
                            credit = outcome.content.credit,
                            rejectedFingerprints = rejected.toList(),
                            previous = previous
                        )
                    )
                }
            }
            publish(lyricsStateForManualOutcome(outcome, label))
        }
    }

    private fun searchCandidates(label: String?, track: String, artist: String) {
        val key = loadKey ?: return
        pickerTrack = track
        pickerArtist = artist
        val query = editedQuery(track, artist)
        lastSearchQuery = query
        val rejected = choiceRecord?.rejectedFingerprints?.toSet() ?: emptySet()
        candidatesJob?.cancel()
        _pickerState.value = _pickerState.value.copy(
            candidatesLoading = true,
            candidates = emptyList(),
            candidatesSourceLabel = label ?: "All sources",
            queryTrack = track,
            queryArtist = artist
        )
        candidatesJob = scope.launch {
            val labels = if (label != null) listOf(label) else enabledLabels()
            val merged = mutableListOf<LyricsCandidateOption>()
            for (sourceLabel in labels) {
                if (loadKey != key) return@launch
                merged += runCatching {
                    lookup.searchCandidates(query, sourceLabel, rejected)
                }.getOrDefault(emptyList())
            }
            if (loadKey != key) return@launch
            _pickerState.value = _pickerState.value.copy(
                candidatesLoading = false,
                // vc271 slice 8 (Android picker): timing kind
                // orders within acceptable candidates —
                // Word > Line > Plain, plain never offered as
                // if equal. Shared comparator untouched (PC
                // behaviour identical).
                candidates = merged.distinctBy { it.fingerprint }
                    .sortedWith(
                        compareByDescending<LyricsCandidateOption> {
                            it.acceptable
                        }.thenByDescending { option ->
                            when {
                                option.content.lines.any {
                                    !it.words.isNullOrEmpty()
                                } -> 2
                                option.synced -> 1
                                else -> 0
                            }
                        }.then(LYRICS_CANDIDATE_OPTION_ORDER)
                    )
                    .take(30)
            )
            refreshPicker()
        }
    }

    private fun pickCandidate(option: LyricsCandidateOption) {
        val songKey = songKeyValue ?: return
        val previous = currentSnapshot()
        val rejected = choiceRecord?.rejectedFingerprints?.toSet() ?: emptySet()
        currentSource = option.sourceLabel
        currentFingerprint = option.fingerprint
        publish(
            LyricsState.Found(
                option.content, LyricsOrigin.ONLINE,
                "Lyrics from ${option.sourceLabel}"
            )
        )
        job?.cancel()
        job = scope.launch {
            saveChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = option.sourceLabel,
                    editedTrack = pickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = pickerArtist.takeIf { it.isNotBlank() },
                    fingerprint = option.fingerprint,
                    syncedText = option.syncedText
                        ?: option.content.takeIf { it.synced }
                            ?.let { LyricsContent.enhancedLrcText(it.lines) },
                    plainText = option.plainText
                        ?: option.content.takeIf { !it.synced }?.plainText,
                    credit = option.credit,
                    rejectedFingerprints = (rejected - option.fingerprint).toList(),
                    previous = previous
                )
            )
            (lastSearchQuery ?: baseQuery)?.let { cacheQuery ->
                runCatching { lookup.cacheCandidate(cacheQuery, option) }
            }
            refreshPicker()
        }
    }

    private fun pickFileLyrics() {
        val cleaned = embeddedAssessment?.cleanedContent ?: return
        val songKey = songKeyValue ?: return
        val previous = currentSnapshot()
        val fingerprint = lyricsFingerprint(cleaned)
        val rejected = (choiceRecord?.rejectedFingerprints?.toSet() ?: emptySet()) -
            fingerprint
        publish(foundFromFile(cleaned))
        job?.cancel()
        job = scope.launch {
            saveChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = LYRICS_SOURCE_FILE,
                    editedTrack = pickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = pickerArtist.takeIf { it.isNotBlank() },
                    fingerprint = fingerprint,
                    rejectedFingerprints = rejected.toList(),
                    previous = previous
                )
            )
            refreshPicker()
        }
    }

    private fun rejectCurrent() {
        val key = loadKey ?: return
        val songKey = songKeyValue ?: return
        val fingerprint = currentFingerprint ?: return
        val previous = currentSnapshot()
        val rejected = (choiceRecord?.rejectedFingerprints?.toSet() ?: emptySet()) +
            fingerprint
        job?.cancel()
        publish(LyricsState.Loading)
        job = scope.launch {
            saveChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = null,
                    editedTrack = pickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = pickerArtist.takeIf { it.isNotBlank() },
                    rejectedFingerprints = rejected.toList(),
                    previous = previous
                )
            )
            baseQuery?.let { runCatching { lookup.removeCached(it) } }
            val result = runCatching {
                settle(embeddedRawContent, baseQuery)
            }.getOrElse { LyricsState.None }
            if (loadKey == key) publish(result)
        }
    }

    private fun searchAgain() {
        val key = loadKey ?: return
        val fingerprint = currentFingerprint
        job?.cancel()
        publish(LyricsState.Loading)
        job = scope.launch {
            baseQuery?.let { runCatching { lookup.removeCached(it) } }
            val record = choiceRecord
            if (record?.sourceLabel != null) {
                saveChoice(
                    record.copy(
                        sourceLabel = null,
                        fingerprint = null,
                        syncedText = null,
                        plainText = null,
                        previous = currentSnapshot()
                    )
                )
            }
            val result = runCatching {
                settle(
                    embeddedRawContent, baseQuery,
                    extraRejected = setOfNotNull(fingerprint)
                )
            }.getOrElse { LyricsState.None }
            if (loadKey == key) publish(result)
        }
    }

    private fun undo() {
        val key = loadKey ?: return
        val record = choiceRecord ?: return
        val previous = record.previous ?: return
        val current = currentSnapshot()
        val rejected = record.rejectedFingerprints.toSet() -
            setOfNotNull(previous.fingerprint)
        job?.cancel()
        job = scope.launch {
            saveChoice(
                previous.toRecord(record.songKey, rejected.toList())
                    .copy(previous = current)
            )
            val result = runCatching {
                settle(embeddedRawContent, baseQuery)
            }.getOrElse { LyricsState.None }
            if (loadKey == key) publish(result)
        }
    }

    private fun publish(state: LyricsState) {
        _lyricsState.value = state
        refreshPicker()
    }

    private fun refreshPicker() {
        _pickerState.value = _pickerState.value.copy(
            originLabel = lyricsSourceEntryLabel(_lyricsState.value),
            syncKindLabel = (_lyricsState.value as? LyricsState.Found)
                ?.let { lyricsSyncKindLabel(it.content) },
            loadingStageLabel = if (
                _lyricsState.value is LyricsState.Loading
            ) {
                LYRICS_STAGE_SEARCHING_ONLINE
            } else {
                _pickerState.value.loadingStageLabel
            },
            hasFileLyrics = embeddedAssessment?.usable == true,
            fileLyricsIsCurrent = currentSource == LYRICS_SOURCE_FILE,
            sourceOptions = sourceOptions,
            allSourcesDisabled = sourceOptions.isEmpty(),
            queryTrack = pickerTrack,
            queryArtist = pickerArtist,
            canUndo = choiceRecord?.previous != null,
            hasCurrentLyrics = _lyricsState.value is LyricsState.Found,
            perSongOffsetMs = _perSongOffsetMs.value
        )
    }

    private fun resetSession() {
        baseQuery = null
        embeddedAssessment = null
        embeddedRawContent = null
        songKeyValue = null
        choiceRecord = null
        currentSource = null
        currentFingerprint = null
        candidatesJob?.cancel()
        pickerTrack = ""
        pickerArtist = ""
        lastSearchQuery = null
        _perSongOffsetMs.value = 0L
        _pickerState.value = LyricsPickerUiState()
    }

    private fun sidecarText(audioPath: String): String? {
        val audio = File(audioPath)
        val lrc = File(audio.parentFile, audio.nameWithoutExtension + ".lrc")
        if (!lrc.exists()) return null
        return runCatching {
            val length = minOf(lrc.length(), MAX_SIDECAR_BYTES.toLong()).toInt()
            val bytes = ByteArray(length)
            lrc.inputStream().use { input ->
                var read = 0
                while (read < length) {
                    val n = input.read(bytes, read, length - read)
                    if (n < 0) break
                    read += n
                }
                String(bytes.copyOf(read), Charsets.UTF_8)
            }
        }.getOrNull()
    }

    private fun id3TagEnd(head: ByteArray): Int? {
        if (head.size < 10) return null
        if (head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() ||
            head[2] != '3'.code.toByte()
        ) return null
        val size = ((head[6].toInt() and 0x7F) shl 21) or
            ((head[7].toInt() and 0x7F) shl 14) or
            ((head[8].toInt() and 0x7F) shl 7) or
            (head[9].toInt() and 0x7F)
        return 10 + size
    }

    private companion object {
        const val HEAD_BYTES = 1_048_576
        const val MAX_TAG_BYTES = 16_777_216
        const val MAX_SIDECAR_BYTES = 524_288
    }
}
