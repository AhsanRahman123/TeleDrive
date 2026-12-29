package com.drdisagree.teledrive.presentation.preview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.message_download_queued
import com.drdisagree.teledrive.resources.files_copied_all
import com.drdisagree.teledrive.resources.message_moved_count
import com.drdisagree.teledrive.resources.message_moved_to_trash
import com.drdisagree.teledrive.resources.message_renamed
import com.drdisagree.teledrive.resources.message_upload_queued
import com.drdisagree.teledrive.resources.preview_added_favorites
import com.drdisagree.teledrive.resources.preview_archive_downloading_selected
import com.drdisagree.teledrive.resources.preview_archive_entries_saved
import com.drdisagree.teledrive.resources.preview_archive_entry_failed
import com.drdisagree.teledrive.resources.preview_archive_entry_saved
import com.drdisagree.teledrive.resources.preview_archive_entry_saving
import com.drdisagree.teledrive.resources.preview_archive_failed
import com.drdisagree.teledrive.resources.preview_archive_folder_empty
import com.drdisagree.teledrive.resources.preview_archive_local_only
import com.drdisagree.teledrive.resources.preview_archive_none_saved
import com.drdisagree.teledrive.resources.preview_archived
import com.drdisagree.teledrive.resources.preview_hidden
import com.drdisagree.teledrive.resources.preview_local_copy_removed
import com.drdisagree.teledrive.resources.preview_nothing_to_remove
import com.drdisagree.teledrive.resources.preview_removed_favorites
import com.drdisagree.teledrive.resources.preview_unarchived
import com.drdisagree.teledrive.resources.preview_unhidden
import com.drdisagree.teledrive.core.files.DeleteConsentRequest
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.core.archive.ArchiveDownloadQueueControl
import com.drdisagree.teledrive.core.archive.ArchiveDownloadReporter
import com.drdisagree.teledrive.core.archive.ArchiveErrorKind
import com.drdisagree.teledrive.core.archive.ArchiveException
import com.drdisagree.teledrive.core.archive.LocalArchiveFormat
import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.EmbeddedLyrics
import com.drdisagree.teledrive.core.media.LocalFileByteSource
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.media.InMemoryLyricsChoiceStore
import com.drdisagree.teledrive.core.media.LYRICS_SOURCE_FILE
import com.drdisagree.teledrive.core.media.LyricsCandidateOption
import com.drdisagree.teledrive.core.media.LYRICS_CANDIDATE_OPTION_ORDER
import com.drdisagree.teledrive.core.media.LYRICS_CHOICE_VERSION
import com.drdisagree.teledrive.core.media.LyricsChoiceRecord
import com.drdisagree.teledrive.core.media.LyricsChoiceSnapshot
import com.drdisagree.teledrive.core.media.LyricsChoiceStore
import com.drdisagree.teledrive.core.media.LyricsJunkFilter
import com.drdisagree.teledrive.core.media.LyricsQualityAssessment
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsOutcome
import com.drdisagree.teledrive.core.media.lyricsFingerprint
import com.drdisagree.teledrive.core.media.lyricsSongKey
import com.drdisagree.teledrive.core.media.MediaByteSource
import java.io.File
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFilePath
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.LinkMetadata
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.NoOpRecentHistoryRepository
import com.drdisagree.teledrive.domain.repository.RecentHistoryRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.navigation.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val contentResolver: PreviewContentResolver,
    private val remoteArchiveService: RemoteArchiveService,
    private val localArchiveService: LocalArchiveService,
    private val archiveDownloadReporter: ArchiveDownloadReporter,
    // vc188 Note 4: bulk pause/cancel control for the download queue below,
    // written by TransferRepositoryImpl's Pause all / Cancel all / Resume
    // all. Defaulted so existing direct constructions (tests) keep
    // compiling; in production Koin injects the transferEngineModule
    // singleton, the same instance the repository writes.
    private val archiveQueueControl: ArchiveDownloadQueueControl = ArchiveDownloadQueueControl(),
    // vc191 S8: online lyrics lookup (LRCLIB + cache-dir cache), consulted
    // ONLY when the embedded/sidecar read found nothing. Defaulted to the
    // disabled (no-network) lookup so direct constructions in tests keep
    // their exact pre-S8 behaviour; in production Koin injects the
    // production singleton registered in SharedUiModule.
    private val onlineLyricsLookup: OnlineLyricsLookup = OnlineLyricsLookup.disabled(),
    // vc235 item 23: opened files feed the Recent section. Defaulted to
    // the no-op so direct constructions (tests) record nothing; Koin
    // injects the DataStore-backed store in production.
    private val recentHistory: RecentHistoryRepository = NoOpRecentHistoryRepository,
    // vc257: probes an archive/local temp file's real duration for the
    // online lyrics query (the Files route already carries
    // file.durationMs; the temp-file routes carried none, so their
    // lookups skipped LRCLIB's exact get and all duration ranking and
    // a wrong recording's lyrics could win). Nullable + defaulted so
    // direct constructions (tests) keep the old durationless query;
    // in production Koin injects the platform extractor already bound
    // for ingest (AndroidMediaMetadataExtractor /
    // DesktopMediaMetadataExtractor).
    private val mediaMetadataExtractor: MediaMetadataExtractor? = null,
    // vc258: per-song lyrics choice/rejection record (app files in
    // production via Koin; in-memory default keeps direct test
    // constructions working exactly as before).
    private val lyricsChoiceStore: LyricsChoiceStore = InMemoryLyricsChoiceStore()
) : ViewModel() {

    private val route: Route.Preview = savedStateHandle.toRoute()

    /**
     * vc265: the file this viewer was opened on, known before the
     * queue loads. The Android viewer claims it as the full-player
     * surface on entry so expanding the floating window hides it
     * at once instead of overlaying the Opening frame.
     */
    val routeFileId: String get() = route.fileId

    private val _targetCategory = MutableStateFlow<FileCategory?>(null)

    /** Category of the opened file, published as soon as it loads
     * (before the queue is ready) so a video open can show its
     * dark stage instead of a white Opening screen. */
    val targetCategory: StateFlow<FileCategory?> = _targetCategory.asStateFlow()

    private val _uiState = MutableStateFlow(PreviewUiState())
    val uiState: StateFlow<PreviewUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _infoTarget = MutableStateFlow<DriveFile?>(null)
    val infoTarget: StateFlow<DriveFile?> = _infoTarget.asStateFlow()

    // vc191 S2 (Note 1): the info target's Drive folder path, derived from
    // the folder ancestry (DriveFilePath) when the sheet is opened.
    private val _infoFolderPath = MutableStateFlow<String?>(null)
    val infoFolderPath: StateFlow<String?> = _infoFolderPath.asStateFlow()

    private val _archiveInfoTarget = MutableStateFlow<ArchiveEntryInfo?>(null)
    val archiveInfoTarget: StateFlow<ArchiveEntryInfo?> = _archiveInfoTarget.asStateFlow()

    private val contentCache = mutableMapOf<String, StateFlow<PreviewContent>>()

    /** vc238 item 13: per-file retry generations for failed preview fetches. */
    private val previewRetryGenerations = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Retry a failed preview fetch in place (the Failed Retry action). */
    fun retryPreview(fileId: String) {
        previewRetryGenerations.update { generations ->
            generations + (fileId to ((generations[fileId] ?: 0) + 1))
        }
    }

    /** The in-flight in-zip preview extraction (initial open or a pager step), if any. */
    private var archivePreviewJob: Job? = null

    /**
     * The pager position the user last settled on, as reported by
     * [onArchivePreviewPageSelected] (vc184 A4). The published preview's
     * position ([PreviewUiState.archivePreviewPosition]) only moves when a
     * load lands, so this is the record of where the user actually IS — the
     * settled-page repair ([repairSettledArchivePage]) compares the two.
     */
    private var archivePagerSettledPosition: Int = -1

    /**
     * The Files-viewer page the user last settled on, as reported by
     * [onViewerPageSettled] (vc189 Note 6). Held in the SavedStateHandle —
     * page AND the file id at that page — so the place survives process
     * death behind a pushed destination (e.g. the note editor): on
     * recreation the screen resolves the id inside the republished files
     * list instead of falling back to the opened file's index.
     */
    val settledViewerPage: Int?
        get() = savedStateHandle[KEY_VIEWER_SETTLED_PAGE]

    val settledViewerFileId: String?
        get() = savedStateHandle[KEY_VIEWER_SETTLED_FILE_ID]

    fun onViewerPageSettled(page: Int) {
        val fileId = _uiState.value.files.getOrNull(page)?.id ?: return
        savedStateHandle[KEY_VIEWER_SETTLED_PAGE] = page
        savedStateHandle[KEY_VIEWER_SETTLED_FILE_ID] = fileId
        recordRecentOpen(fileId)
        // vc244 latest-wins promotion: a page whose fetch was
        // superseded and re-parked behind another page shows QUEUED.
        // Settling back on it re-resolves, and the fresh latest-wins
        // gate call supersedes whatever is ahead of it (joining the
        // parked entry if it is still alive) — the current page
        // never waits behind an abandoned one. Normal fetching/
        // content settles do not re-resolve.
        val content = contentCache[fileId]?.value
        if (content is PreviewContent.DownloadProgress &&
            content.stage == PreviewFetchStage.QUEUED
        ) {
            retryPreview(fileId)
        }
    }

    /** vc235 item 23: the last file this viewer recorded, so settling on
     * the same page repeatedly writes the history once, not per settle. */
    private var lastRecordedRecentId: String? = null

    private fun recordRecentOpen(fileId: String) {
        if (fileId == lastRecordedRecentId) return
        lastRecordedRecentId = fileId
        viewModelScope.launch {
            runCatching { recentHistory.recordOpened(fileId) }
        }
    }

    /**
     * The pending video autoplay for a settled-on placeholder (vc184 A5):
     * launched when a video placeholder is published, cancelled by ANY
     * superseding publish/load/dismiss, and fires the ordinary Play path
     * only if the same placeholder is still the published page when the
     * settle delay elapses — a page merely passed during a swipe is gone
     * long before that and never starts extracting.
     */
    private var archiveVideoAutoplayJob: Job? = null

    /** Archive format label ("ZIP", "CBZ", "7Z", …) per file id, as last resolved. */
    private val archiveFormats = mutableMapOf<String, String>()

    /** A local archive copy a [LocalArchiveService] extraction can read, per file id. */
    private data class LocalArchiveSource(val path: String, val format: LocalArchiveFormat)

    private val localArchives = mutableMapOf<String, LocalArchiveSource>()

    init {
        viewModelScope.launch {
            // vc193 Item 1c: this load runs uncaught in viewModelScope — a
            // tangled row (foreign chatId, dead folderId) that makes the file
            // or sibling load throw would kill the whole process on open.
            // Degrade to the same closed state a missing target already uses.
            try {
                loadInitial()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(closed = true) }
            }
        }
    }

    private suspend fun loadInitial() {
            val target = fileRepository.getFile(route.fileId)
            if (target == null) {
                _uiState.update { it.copy(closed = true) }
                return
            }
            _targetCategory.value = target.category
            val prefs = settingsRepository.preferences.first()
            val categories = route.categories
                ?.split(CATEGORY_SEPARATOR)
                ?.mapNotNull { name -> runCatching { FileCategory.valueOf(name) }.getOrNull() }
                .orEmpty()
            val queueKind = FileKind.fromName(route.kind)
            val sortField = route.sortField
                ?.let { name -> runCatching { FileSortField.valueOf(name) }.getOrNull() }
            // vc273 point 15: a huge remembered queue rides the route
            // as a marker (see PreviewSequence.routeOrderedFileIds).
            // Resolved here to the exact ids; unresolved (process
            // death lost the memory) fails closed below instead of
            // walking the sort-only query over every file.
            val resolvedOrderedIds = resolveRouteOrderedIds(route.orderedFileIds)
            val queueMarkerUnresolved = resolvedOrderedIds == null
            val spec = when {
                queueMarkerUnresolved -> FileQuerySpec(
                    folderId = target.folderId,
                    filterByFolder = true,
                    categories = bareRouteQueueCategories(target.category),
                    showHidden = target.isHidden,
                    showArchived = target.isArchived,
                    sortField = prefs.sortField,
                    sortDirection = prefs.sortDirection
                )

                sortField != null -> FileQuerySpec(
                    folderId = route.folderId,
                    filterByFolder = route.filterByFolder,
                    folderSubtree = route.folderSubtree,
                    categories = queueKind?.categories ?: categories,
                    extensions = queueKind?.extensions.orEmpty(),
                    excludeExtensions = queueKind?.excludeExtensions.orEmpty(),
                    nameQuery = route.nameQuery,
                    favoritesOnly = route.favoritesOnly,
                    availableOfflineOnly = route.availableOfflineOnly,
                    backedUpOnly = route.backedUpOnly,
                    notBackedUpOnly = route.notBackedUpOnly,
                    missingThumbnailOnly = route.missingThumbnailOnly,
                    withThumbnailOnly = route.withThumbnailOnly,
                    extension = route.extension,
                    minSizeBytes = route.minSizeBytes,
                    maxSizeBytes = route.maxSizeBytes,
                    modifiedAfter = route.modifiedAfter,
                    modifiedBefore = route.modifiedBefore,
                    hiddenOnly = route.hiddenOnly,
                    archivedOnly = route.archivedOnly,
                    showHidden = route.hiddenOnly || route.showHidden || target.isHidden,
                    showArchived = route.archivedOnly || route.showArchived || target.isArchived,
                    sortField = sortField,
                    sortDirection = if (route.sortDescending) {
                        SortDirection.DESCENDING
                    } else {
                        SortDirection.ASCENDING
                    }
                )

                route.mediaOnly -> FileQuerySpec(
                    categories = listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO),
                    showHidden = target.isHidden,
                    showArchived = target.isArchived,
                    sortField = prefs.sortField,
                    sortDirection = prefs.sortDirection
                )

                else -> FileQuerySpec(
                    folderId = target.folderId,
                    filterByFolder = true,
                    // vc238 item 6: a bare route (mini/floating/
                    // notification/Transfers reopen, no sequence carried)
                    // fails CLOSED: a media target scopes to its category
                    // in its folder; a non-media target keeps the mixed
                    // folder listing. Listing routes never reach here
                    // without their sort/categories/ordered ids.
                    categories = if (isBarePreviewRoute(route)) {
                        bareRouteQueueCategories(target.category)
                    } else {
                        emptyList()
                    },
                    showHidden = target.isHidden,
                    showArchived = target.isArchived,
                    sortField = prefs.sortField,
                    sortDirection = prefs.sortDirection
                )
            }
            // vc235 item 23: an explicit ordered queue (Recent) walks
            // exactly the ids the listing showed, in that order.
            val orderedIds = resolvedOrderedIds.orEmpty()
            val siblings = if (orderedIds.isNotEmpty()) {
                val byId = fileRepository.filesByIds(orderedIds).associateBy { it.id }
                orderedIds.mapNotNull { byId[it] }
                    .filter { it.trashedAt == null }
            } else {
                fileRepository.observeFiles(spec).first()
            }
            // vc235 items 12/17: enforce scope at switch time.
            val scoped = enforceQueueScope(
                files = siblings,
                targetId = target.id,
                kind = queueKind,
                categories = when {
                    route.mediaOnly ->
                        listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO)
                    queueMarkerUnresolved || isBarePreviewRoute(route) ->
                        bareRouteQueueCategories(target.category)
                    else -> categories
                }
            )
            val ordered = if (scoped.any { it.id == target.id }) scoped else listOf(target)
            recordRecentOpen(target.id)
            // Note 37: a shuffle entry point (Gallery audio Shuffle all) marks
            // the route; the queue starts at the opened file, rest shuffled.
            val files = applyShuffleQueue(ordered, target.id, route.shuffleQueue)
            // vc238 item 6: remember this exact queue so a background
            // park/reopen (mini/floating/notification/Transfers) walks
            // the original sequence instead of a re-derived wider one.
            PreviewQueueMemory.remember(files.map { it.id })
            _uiState.update {
                it.copy(
                    files = files,
                    initialIndex = files.indexOfFirst { file -> file.id == target.id }
                        .coerceAtLeast(0),
                    ready = true
                )
            }
    }

    // ---- Note 37: embedded lyrics --------------------------------------
    // The lyrics view consumes lyrics from whichever source the playback
    // metadata provides: a library file's own tags (local original, or the
    // Telegram copy via partial ranged reads), an extracted archive entry's
    // temp file, a sidecar .lrc beside a local file, or — once S13's in-zip
    // tag read lands — loadLyricsFromText with the entry's cached metadata.

    private companion object {
        /**
         * vc203: archive-entry text preview read cap (see loadArchivePreview's
         * PREVIEW_TEXT branch). vc210: raised 10 MiB → 32 MiB, matching
         * PreviewContentResolver.TEXT_LIMIT — it bounds the in-memory read
         * (past it the viewer shows the truncated notice), never the entry:
         * a text entry of any size now opens (see ArchiveSelection's vc210 note).
         */
        const val ARCHIVE_TEXT_PREVIEW_LIMIT = 32 * 1024 * 1024
        const val LYRICS_HEAD_BYTES = 1_048_576
        const val LYRICS_MAX_TAG_BYTES = 16_777_216
        const val LYRICS_MAX_SIDECAR_BYTES = 524_288
        /** vc270 hard ceiling for any lyrics load/search. */
        const val LYRICS_LOAD_TIMEOUT_MS = 12_000L
    }

    private val _lyricsState = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val lyricsState: StateFlow<LyricsState> = _lyricsState.asStateFlow()
    private var lyricsKey: String? = null
    private var lyricsJob: Job? = null
    // vc270 instant replay: settled lyrics per song key, LRU-capped.
    // Reopening a song this session shows its lyrics in the first
    // frame — no Loading, no re-search. Remembered picks already
    // persist on disk; this covers the automatic/embedded settles.
    private val lyricsMemoryCache =
        object : LinkedHashMap<String, LyricsState>(32, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, LyricsState>
            ): Boolean = size > 32
        }
    private var lyricsPrefetchJob: Job? = null
    private var lyricsPrefetchedKey: String? = null
    // vc265 generation counter: a stale lyrics load (previous song,
    // superseded search) can never publish over the current one.
    private val lyricsGeneration =
        com.drdisagree.teledrive.core.media.GenerationCounter()

    /**
     * vc258: retained per-song lyrics session. Before vc258 the online
     * query was captured ONLY when the online fallthrough ran, so a
     * song whose embedded/sidecar lyrics won had no query, no source
     * label and no picker at all (the SHEESH bug). Now the base query
     * and the embedded candidate are retained in every outcome, the
     * remembered choice/rejections load with the song, and the picker
     * is reachable from every state.
     */
    private var lyricsBaseQuery: LyricsQuery? = null
    private var lyricsEmbeddedAssessment: LyricsQualityAssessment? = null
    /**
     * Guardian fix: the RAW embedded content, retained so re-settle
     * (reject / search again / undo / refused restore) re-assesses
     * the original junk verdict. Re-settling with the CLEANED content
     * lost the filler verdict — SHEESH junk cleans to one real line,
     * which is not filler-dominated, so Wrong lyrics resurrected the
     * junk as "From file" instead of refetching online.
     */
    private var lyricsEmbeddedRaw: LyricsContent? = null
    private var lyricsSongKeyValue: String? = null
    private var lyricsChoiceRecord: LyricsChoiceRecord? = null
    private var lyricsCurrentSource: String? = null
    private var lyricsCurrentFingerprint: String? = null
    // vc265 matched-recording provenance for the picker label.
    private var lyricsMatchedTrack: String? = null
    private var lyricsMatchedArtist: String? = null
    private var lyricsMatchedDurationSeconds: Double? = null
    private var lyricsDurationGapSeconds: Double? = null
    private var lyricsSyncedProven: Boolean = false
    private var lyricsDemotedToPlain: Boolean = false
    private val _lyricsPerSongOffsetMs = MutableStateFlow(0L)
    /** vc265 per-song constant-shift offset (positive = earlier). */
    val lyricsPerSongOffsetMs: StateFlow<Long> =
        _lyricsPerSongOffsetMs.asStateFlow()
    private var lyricsCandidatesJob: Job? = null
    private var lyricsPickerTrack: String = ""
    private var lyricsPickerArtist: String = ""
    private var lyricsLastSearchQuery: LyricsQuery? = null

    private val _lyricsPickerState = MutableStateFlow(LyricsPickerUiState())
    val lyricsPickerState: StateFlow<LyricsPickerUiState> =
        _lyricsPickerState.asStateFlow()

    /** Publish a lyrics state and refresh the picker around it. */
    private fun publishLyricsState(state: LyricsState) {
        _lyricsState.value = state
        refreshLyricsPicker()
    }

    /** vc273 point 18a: plain stage words while lyrics load. */
    private fun setLyricsLoadingStage(label: String) {
        if (_lyricsState.value is LyricsState.Loading) {
            _lyricsPickerState.value = _lyricsPickerState.value.copy(
                loadingStageLabel = label
            )
        }
    }

    private fun refreshLyricsPicker() {
        val state = _lyricsState.value
        val options = lyricsSourceOptions.value
        _lyricsPickerState.value = _lyricsPickerState.value.copy(
            originLabel = lyricsSourceEntryLabel(state),
            syncKindLabel = (state as? LyricsState.Found)
                ?.let { lyricsSyncKindLabel(it.content) },
            hasFileLyrics = lyricsEmbeddedAssessment?.usable == true,
            fileLyricsIsCurrent = lyricsCurrentSource == LYRICS_SOURCE_FILE,
            sourceOptions = options,
            allSourcesDisabled = options.isEmpty(),
            queryTrack = lyricsPickerTrack,
            queryArtist = lyricsPickerArtist,
            canUndo = lyricsChoiceRecord?.previous != null,
            hasCurrentLyrics = state is LyricsState.Found,
            matchedTrack = lyricsMatchedTrack,
            matchedArtist = lyricsMatchedArtist,
            matchedDurationSeconds = lyricsMatchedDurationSeconds,
            durationGapSeconds = lyricsDurationGapSeconds,
            syncedProven = lyricsSyncedProven,
            demotedToPlain = lyricsDemotedToPlain,
            perSongOffsetMs = _lyricsPerSongOffsetMs.value
        )
    }

    private fun resetLyricsSession() {
        lyricsBaseQuery = null
        lyricsEmbeddedAssessment = null
        lyricsEmbeddedRaw = null
        lyricsSongKeyValue = null
        lyricsChoiceRecord = null
        lyricsCurrentSource = null
        lyricsCurrentFingerprint = null
        lyricsMatchedTrack = null
        lyricsMatchedArtist = null
        lyricsMatchedDurationSeconds = null
        lyricsDurationGapSeconds = null
        lyricsSyncedProven = false
        lyricsDemotedToPlain = false
        _lyricsPerSongOffsetMs.value = 0L
        lyricsCandidatesJob?.cancel()
        lyricsPickerTrack = ""
        lyricsPickerArtist = ""
        lyricsLastSearchQuery = null
        _lyricsPickerState.value = LyricsPickerUiState(
            sourceOptions = lyricsSourceOptions.value,
            allSourcesDisabled = lyricsSourceOptions.value.isEmpty()
        )
    }

    /** Lyrics for a library audio file (Files / Gallery / Search playback). */
    fun loadLyrics(file: DriveFile) {
        if (file.category != FileCategory.AUDIO) {
            clearLyrics()
            return
        }
        // vc273 point 18f: voice messages / instrumentals settle
        // to honest None at once — no Loading screen, no online
        // search burned on every queue pass. The picker keeps the
        // filename identity so a manual search still works.
        if (!lyricsAttemptWorthwhile(file.name, file.durationMs, file.mimeType)) {
            if (lyricsKey == file.id &&
                _lyricsState.value is LyricsState.None
            ) {
                return
            }
            lyricsKey = file.id
            lyricsGeneration.next()
            resetLyricsSession()
            lyricsJob?.cancel()
            val query = LyricsQuery.fromFileName(file.name, file.durationMs)
            lyricsBaseQuery = query
            lyricsPickerTrack = query.track
            lyricsPickerArtist = query.artist
            publishLyricsState(LyricsState.None)
            return
        }
        startLyricsLoad(file.id) {
            val source = contentResolver.lyricsByteSource(file)
                ?: return@startLyricsLoad LyricsState.Unavailable
            readLyrics(
                source,
                file.localPath?.let { sidecarLyricsText(it) },
                LyricsQuery.fromFileName(file.name, file.durationMs),
                // vc265 Files-route duration probe fallback: a local
                // copy with no stored duration is probed (only when
                // the online fallthrough is reached). A streamed file
                // with no local copy cannot be probed without
                // downloading it; it stays durationless and its synced
                // candidates are demoted, never proven.
                durationProbe = file.localPath?.let { path ->
                    { probedDurationMs(path, file.name) }
                }
            )
        }
    }

    /** Lyrics for an extracted archive entry played from its temp file. */
    fun loadLyricsForPath(key: String, path: String, displayName: String? = null) {
        startLyricsLoad(key) {
            val source = runCatching { LocalFileByteSource(File(path)) }.getOrNull()
                ?: return@startLyricsLoad LyricsState.Unavailable
            // vc191 S8: an archive entry plays from a temp file whose name
            // is not the song's — the lookup identity is the ENTRY name.
            // vc257: the query also carries the temp file's probed
            // duration (see [probedDurationMs]), like the Files route
            // carries file.durationMs.
            readLyrics(
                source,
                sidecarLyricsText(path),
                LyricsQuery.fromFileName(displayName ?: File(path).name),
                durationProbe = { probedDurationMs(path, displayName) }
            )
        }
    }

    /**
     * The archive-entry form of [loadLyricsForPath] (vc189 Note 37 glue,
     * S17): [companionLyricsText] supplies the text of the same-name `.lrc`
     * COMPANION ENTRY inside the same archive (the Android side resolves it
     * through `ArchiveEntryThumbnailStore.syncedLyricsText`, which reads
     * only that small entry — never a whole-archive download). The
     * companion text enters [readLyrics] in the sidecar slot, so the
     * priority is exactly the local-file one: embedded synced lyrics in
     * the audio file itself first, then the companion `.lrc`, then
     * embedded plain lyrics. A null companion (no `.lrc` entry, or it
     * could not be read) leaves the temp-file flow untouched, including
     * the on-disk sidecar check beside the temp file. The supplier is
     * invoked inside the lyrics job, so its CancellationException
     * propagates as job cancellation, never as a swallowed failure.
     */
    fun loadLyricsForPath(
        key: String,
        path: String,
        displayName: String? = null,
        companionLyricsText: suspend () -> String?
    ) {
        startLyricsLoad(key) {
            val source = runCatching { LocalFileByteSource(File(path)) }.getOrNull()
                ?: return@startLyricsLoad LyricsState.Unavailable
            readLyrics(
                source,
                companionLyricsText() ?: sidecarLyricsText(path),
                LyricsQuery.fromFileName(displayName ?: File(path).name),
                // vc257: probed temp-file duration, as in the plain
                // overload above.
                durationProbe = { probedDurationMs(path, displayName) }
            )
        }
    }

    /**
     * The seam for S13's in-zip tag read (Note 36/37): lyrics text delivered
     * with an archive entry's cached metadata enters the same state the
     * local reads produce, so the lyrics view needs no second path.
     * vc258: it settles through the same session flow as every route —
     * remembered choice first, junk-filtered embedded next, picker
     * always available — instead of settling embedded-or-none with no
     * query retained.
     */
    fun loadLyricsFromText(key: String, text: String?) {
        startLyricsLoad(key) {
            settleLyrics(text?.let { LyricsContent.fromText(it) }, query = null)
        }
    }

    /**
     * vc191 S8: the in-zip tag-read seam WITH a lookup identity — when the
     * in-zip tag read finds no embedded lyrics ([text] null/unparseable),
     * the same online fallthrough as the local paths runs instead of
     * settling straight into None. vc258: embedded text no longer
     * short-circuits the session either; the query is retained so the
     * source can always be changed.
     */
    fun loadLyricsFromText(key: String, text: String?, query: LyricsQuery) {
        startLyricsLoad(key) {
            settleLyrics(text?.let { LyricsContent.fromText(it) }, query = query)
        }
    }

    fun clearLyrics() {
        lyricsJob?.cancel()
        lyricsKey = null
        resetLyricsSession()
        publishLyricsState(LyricsState.Idle)
    }

    private fun startLyricsLoad(key: String, loader: suspend () -> LyricsState) {
        if (lyricsKey == key && _lyricsState.value !is LyricsState.Idle) return
        lyricsKey = key
        val generation = lyricsGeneration.next()
        // vc258: a fresh song starts with a fresh session — no query,
        // embedded candidate, choice record or candidates can leak
        // from the previous song into this one's picker.
        resetLyricsSession()
        lyricsJob?.cancel()
        // vc270: instant replay from the session cache.
        val cached = synchronized(lyricsMemoryCache) { lyricsMemoryCache[key] }
        if (cached is LyricsState.Found) {
            publishLyricsState(cached)
        } else {
            publishLyricsState(LyricsState.Loading)
            setLyricsLoadingStage(LYRICS_STAGE_READING_FILE)
        }
        lyricsJob = viewModelScope.launch {
            // vc270 hard ceiling: lyrics can never load forever.
            // At the deadline the honest None settles and the
            // source picker / retry stay reachable in every style.
            val result = withTimeoutOrNull(LYRICS_LOAD_TIMEOUT_MS) {
                runCatching { loader() }.getOrElse { LyricsState.None }
            } ?: LyricsState.None
            if (result is LyricsState.Found) {
                synchronized(lyricsMemoryCache) {
                    lyricsMemoryCache[key] = result
                }
            }
            if (lyricsKey == key && lyricsGeneration.isCurrent(generation)) {
                // A cached instant replay is only replaced by a
                // fresh Found; a slow revalidation settling None
                // never blanks lyrics already on screen.
                if (cached is LyricsState.Found && result !is LyricsState.Found) {
                    return@launch
                }
                publishLyricsState(result)
            }
        }
    }

    /**
     * vc270 prefetch: while the current song plays, warm the
     * online cache for the NEXT queue song so its lyrics are
     * instant on arrival. Identity-first filename query (the
     * same identity the load starts from; tag identity can only
     * refine it). Publishes nothing, touches no session state,
     * one prefetch at a time, failures are silent.
     */
    fun prefetchLyrics(file: DriveFile) {
        if (file.category != FileCategory.AUDIO) return
        if (!lyricsAttemptWorthwhile(file.name, file.durationMs, file.mimeType)) {
            return
        }
        if (lyricsPrefetchedKey == file.id || lyricsKey == file.id) return
        lyricsPrefetchedKey = file.id
        lyricsPrefetchJob?.cancel()
        lyricsPrefetchJob = viewModelScope.launch {
            runCatching {
                val prefs = settingsRepository.preferences.first()
                withTimeoutOrNull(LYRICS_LOAD_TIMEOUT_MS) {
                    onlineLyricsLookup.lookup(
                        LyricsQuery.fromFileName(file.name, file.durationMs),
                        sourceOrder = com.drdisagree.teledrive.core.media
                            .LyricsSourcePrefs.parseOrder(prefs.lyricsSourceOrder),
                        disabledSources = prefs.lyricsDisabledSources
                    )
                }
            }
        }
    }

    /**
     * vc200 Item 3 seam (same pattern as [loadLyricsFromText]): a lyrics
     * load over a caller-supplied byte source, so tests can drive
     * [readLyrics] with a source whose embedded read fails and prove the
     * online fallthrough still runs.
     */
    fun loadLyricsFromSource(
        key: String,
        source: MediaByteSource,
        sidecarText: String? = null,
        query: LyricsQuery
    ) {
        startLyricsLoad(key) { readLyrics(source, sidecarText, query) }
    }

    private suspend fun readLyrics(
        source: MediaByteSource,
        sidecarText: String?,
        query: LyricsQuery? = null,
        // vc257: supplies the temp file's probed duration, invoked
        // ONLY when the online fallthrough is actually reached and the
        // query has no duration yet — a file whose embedded/sidecar
        // lyrics win never pays for the probe.
        durationProbe: (suspend () -> Long?)? = null
    ): LyricsState {
        // vc200 Item 3: the embedded read is ISOLATED. Before this round
        // any exception inside the source.use block propagated out of
        // readLyrics into startLyricsLoad's runCatching, which settled
        // the whole load as LyricsState.None — the online fallthrough
        // below never ran, so one bad tag read silently disabled online
        // lyrics for that file. A failed embedded read now just means
        // "no embedded lyrics": the sidecar and the online lookup still
        // get their turn. Cancellation still propagates as cancellation.
        val (embedded, tagIdentity) = try {
            withContext(Dispatchers.IO) {
                source.use { src ->
                    var head = src.read(0, LYRICS_HEAD_BYTES)
                    // An ID3 tag can extend past the first window (large cover
                    // art before the lyrics frame); its declared end bounds one
                    // wider ranged read — still partial, never the whole file.
                    val tagEnd = id3TagEnd(head)
                    if (tagEnd != null && tagEnd > head.size) {
                        head = src.read(0, tagEnd.coerceAtMost(LYRICS_MAX_TAG_BYTES))
                    }
                    var parsed = EmbeddedLyrics.parse(head)
                    var identity = EmbeddedLyrics.parseTagIdentity(head)
                    if ((parsed == null || identity.isEmpty) &&
                        EmbeddedLyrics.looksLikeMp4(head)
                    ) {
                        // MP4 metadata may sit in a moov atom at the file tail.
                        val size = src.size()
                        if (size > head.size) {
                            val tailStart = size - minOf(size, LYRICS_HEAD_BYTES.toLong())
                            val tail = src.read(tailStart, LYRICS_HEAD_BYTES)
                            if (parsed == null) parsed = EmbeddedLyrics.parse(tail)
                            if (identity.isEmpty) identity = EmbeddedLyrics.parseTagIdentity(tail)
                        }
                    }
                    parsed to identity
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SafeLog.w("PreviewLyrics", "embedded lyrics read failed; falling through to online", failure)
            null to null
        }
        val sidecar = sidecarText?.let { LyricsContent.fromText(it) }
        val best = when {
            embedded?.synced == true -> embedded
            sidecar != null -> sidecar
            else -> embedded
        }
        // vc200 Item 3: the lookup identity prefers the file's own tags
        // (read from the same head bytes above) over the filename-derived
        // query — his files are tagged, their names often are not
        // "Artist - Title".
        val effectiveQuery = query?.withTagIdentity(tagIdentity)
        return settleLyrics(best, effectiveQuery, durationProbe)
    }

    /**
     * vc258 session settle, in load order:
     * 1. remembered manual choice for this song (file or online text);
     * 2. embedded/sidecar/companion lyrics, junk-cleaned — unless they
     *    are filler-dominated or the user rejected them, in which case
     *    the online sources get their turn automatically ("From file"
     *    stays in the picker either way);
     * 3. online cache, then automatic sources (inside the lookup),
     *    excluding rejected fingerprints;
     * 4. usable embedded text as the last resort, else honest None.
     * The base query + embedded candidate are retained throughout, so
     * the picker works from every settled state.
     */
    private suspend fun settleLyrics(
        embeddedRaw: LyricsContent?,
        query: LyricsQuery?,
        durationProbe: (suspend () -> Long?)? = null,
        extraRejected: Set<String> = emptySet()
    ): LyricsState {
        val assessment = embeddedRaw?.let { LyricsJunkFilter.assess(it) }
        lyricsEmbeddedAssessment = assessment
        lyricsEmbeddedRaw = embeddedRaw
        var effectiveQuery = query
        lyricsBaseQuery = effectiveQuery
        val songKey = lyricsSongKey(
            lyricsKey,
            effectiveQuery ?: LyricsQuery(track = "")
        )
        lyricsSongKeyValue = songKey
        var record = runCatching { lyricsChoiceStore.get(songKey) }.getOrNull()
        lyricsChoiceRecord = record
        _lyricsPerSongOffsetMs.value = record?.perSongOffsetMs ?: 0L
        val rejected = (record?.rejectedFingerprints?.toSet() ?: emptySet()) +
            extraRejected
        lyricsPickerTrack = record?.editedTrack ?: effectiveQuery?.track ?: ""
        lyricsPickerArtist = record?.editedArtist ?: effectiveQuery?.artist ?: ""

        val embeddedCleaned = assessment?.cleanedContent
        val embeddedFingerprint = embeddedCleaned?.let { lyricsFingerprint(it) }

        // 1. Remembered manual choice.
        if (record?.sourceLabel == LYRICS_SOURCE_FILE && embeddedCleaned != null) {
            return foundFromFile(embeddedCleaned)
        }
        // vc265: revalidate an old remembered synced pick on serve.
        // Demoted once to a re-search; the old pick stays in the undo
        // slot (marked manualOverride so undo restores it for real
        // instead of demoting in a loop).
        if (record != null && record.needsRevalidationDemotion(effectiveQuery)) {
            SafeLog.w(
                "PreviewLyrics",
                "remembered pick demoted source=${record.sourceLabel} " +
                    "matched='${record.matchedTrack ?: "unknown"}' " +
                    "matchedDuration=${record.matchedDurationSeconds ?: "unknown"} " +
                    "queryDuration=${effectiveQuery?.durationSeconds ?: "unknown"} " +
                    "version=${record.version} reason=revalidation"
            )
            val demoted = record.copy(
                sourceLabel = null,
                fingerprint = null,
                syncedText = null,
                plainText = null,
                version = LYRICS_CHOICE_VERSION,
                perSongOffsetMs = 0L,
                previous = record.snapshot().copy(
                    version = LYRICS_CHOICE_VERSION,
                    manualOverride = true
                )
            )
            saveLyricsChoice(demoted)
            record = demoted
            _lyricsPerSongOffsetMs.value = 0L
        }
        val rememberedRecord = record
        val remembered = rememberedRecord?.rememberedContent()
        if (rememberedRecord?.sourceLabel != null && remembered != null &&
            rememberedRecord.fingerprint !in rejected
        ) {
            val record = rememberedRecord
            lyricsCurrentSource = record.sourceLabel
            lyricsCurrentFingerprint = record.fingerprint
                ?: lyricsFingerprint(remembered)
            lyricsMatchedTrack = record.matchedTrack
            lyricsMatchedArtist = record.matchedArtist
            lyricsMatchedDurationSeconds = record.matchedDurationSeconds
            lyricsDurationGapSeconds = run {
                val matched = record.matchedDurationSeconds
                val duration = effectiveQuery?.durationSeconds
                if (matched != null && duration != null) {
                    kotlin.math.abs(matched - duration.toDouble())
                } else {
                    null
                }
            }
            lyricsSyncedProven = remembered.synced &&
                (record.version >= LYRICS_CHOICE_VERSION ||
                    record.manualOverride)
            lyricsDemotedToPlain = false
            SafeLog.w(
                "PreviewLyrics",
                "remembered pick served source=${record.sourceLabel} " +
                    "matched='${record.matchedTrack ?: "unknown"}' " +
                    "gapMs=${lyricsDurationGapSeconds?.let { (it * 1000).toLong() } ?: "unknown"} " +
                    "synced=${remembered.synced} " +
                    "perSongOffsetMs=${record.perSongOffsetMs}"
            )
            return LyricsState.Found(
                content = remembered,
                origin = LyricsOrigin.ONLINE,
                sourceLabel = "Lyrics from ${record.sourceLabel}",
                matchedTrack = record.matchedTrack,
                matchedArtist = record.matchedArtist,
                matchedDurationSeconds = record.matchedDurationSeconds,
                durationGapSeconds = lyricsDurationGapSeconds,
                syncedProven = lyricsSyncedProven
            )
        }

        // 2. Embedded SYNCED, unless junk-dominated or rejected.
        // vc271: embedded PLAIN lyrics used to win here, before
        // the online search ever ran — so real songs with plain
        // tags showed unsynced lyrics forever and the synced
        // sources were never asked (Pranto vc270: "lyrics plain
        // unsynced"). Plain embedded text is now the fallback
        // at step 4; the online synced search runs first. A
        // remembered "From file" choice above still wins, and
        // the picker still offers the file text.
        if (embeddedCleaned != null && embeddedCleaned.synced &&
            assessment?.fillerDominated != true &&
            embeddedFingerprint !in rejected
        ) {
            return foundFromFile(embeddedCleaned)
        }

        // 3. Online. vc257: fill a missing duration from the temp-file
        // probe so the archive/local lookup gets LRCLIB's exact get
        // and the duration ranking/rejection the Files route had.
        if (effectiveQuery != null && effectiveQuery.durationSeconds == null &&
            durationProbe != null
        ) {
            val probedSeconds = durationProbe()
                ?.let { (it / 1000).toInt() }?.takeIf { it > 0 }
            if (probedSeconds != null) {
                effectiveQuery = effectiveQuery.copy(durationSeconds = probedSeconds)
                lyricsBaseQuery = effectiveQuery
            }
        }
        if (effectiveQuery != null && !effectiveQuery.isBlank) {
            setLyricsLoadingStage(LYRICS_STAGE_SEARCHING_ONLINE)
            val online = onlineLyricsOrNone(effectiveQuery, rejected)
            if (online is LyricsState.Found) return online
        }

        // 4. Last resort: usable embedded text the user has not
        // rejected (junk-dominated but real lines beat nothing, and
        // the picker can still change it).
        if (embeddedCleaned != null && embeddedFingerprint !in rejected) {
            return foundFromFile(embeddedCleaned)
        }
        lyricsCurrentSource = null
        lyricsCurrentFingerprint = null
        return LyricsState.None
    }

    private fun foundFromFile(content: LyricsContent): LyricsState {
        lyricsCurrentSource = LYRICS_SOURCE_FILE
        lyricsCurrentFingerprint = lyricsFingerprint(content)
        return LyricsState.Found(
            content = content,
            origin = LyricsOrigin.EMBEDDED,
            sourceLabel = "From file"
        )
    }

    /**
     * vc257: the temp file's real duration via the platform metadata
     * extractor (Android: MediaMetadataRetriever — the same probe
     * ingest uses; the entry/display name supplies the MIME type the
     * extractor routes on, since a temp file's own name may carry no
     * extension). Null when no extractor is wired, the probe fails, or
     * it cannot answer — the lookup then runs durationless exactly as
     * before vc257, never with a guessed length.
     */
    private suspend fun probedDurationMs(path: String, displayName: String?): Long? {
        val extractor = mediaMetadataExtractor ?: return null
        return try {
            withContext(Dispatchers.IO) {
                extractor.extract(
                    File(path),
                    MimeTypes.fromFileName(displayName ?: File(path).name)
                ).durationMs
            }?.takeIf { it > 0 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            SafeLog.w("PreviewLyrics", "duration probe failed; lookup runs durationless", failure)
            null
        }
    }

    /**
     * vc191 S8: the online fallthrough. A found fetch is labelled with its
     * source and marked [LyricsOrigin.ONLINE]; no match, offline, or a
     * source error all settle into the same honest [LyricsState.None] the
     * embedded-only build showed — never a substitute.
     */
    private suspend fun onlineLyricsOrNone(
        query: LyricsQuery,
        rejectedFingerprints: Set<String> = emptySet()
    ): LyricsState {
        val earlyKey = lyricsKey
        // vc210: the user's Settings source control (order + disabled
        // set) is read fresh for every lookup, so a change in Settings
        // applies to the next song without an app restart.
        val prefs = settingsRepository.preferences.first()
        return when (val outcome = onlineLyricsLookup.lookup(
            query,
            sourceOrder = com.drdisagree.teledrive.core.media.LyricsSourcePrefs
                .parseOrder(prefs.lyricsSourceOrder),
            disabledSources = prefs.lyricsDisabledSources,
            rejectedFingerprints = rejectedFingerprints,
            onEarlyFound = { early ->
                // vc270 plain-first: show the best held candidate
                // now; the proven synced result upgrades it when
                // the race settles. Only while this song is still
                // the loading one.
                if (lyricsKey == earlyKey &&
                    _lyricsState.value is LyricsState.Loading
                ) {
                    setLyricsLoadingStage(LYRICS_STAGE_CHECKING_MATCH)
                    publishLyricsState(
                        LyricsState.Found(
                            content = early.content,
                            origin = LyricsOrigin.ONLINE,
                            sourceLabel = "Lyrics from ${early.sourceLabel}",
                            matchedTrack = early.matchedTrack,
                            matchedArtist = early.matchedArtist,
                            matchedDurationSeconds = early.matchedDurationSeconds,
                            durationGapSeconds = early.durationGapSeconds,
                            syncedProven = early.syncedProven,
                            demotedToPlain = early.demotedToPlain
                        )
                    )
                }
            }
        )) {
            is OnlineLyricsOutcome.Found -> {
                lyricsCurrentSource = outcome.sourceLabel
                lyricsCurrentFingerprint = outcome.fingerprint
                    ?: lyricsFingerprint(outcome.content)
                lyricsMatchedTrack = outcome.matchedTrack
                lyricsMatchedArtist = outcome.matchedArtist
                lyricsMatchedDurationSeconds = outcome.matchedDurationSeconds
                lyricsDurationGapSeconds = outcome.durationGapSeconds
                lyricsSyncedProven = outcome.syncedProven
                lyricsDemotedToPlain = outcome.demotedToPlain
                LyricsState.Found(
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
            }
            OnlineLyricsOutcome.NoMatch, OnlineLyricsOutcome.Failed -> LyricsState.None
        }
    }

    /**
     * vc211: the source labels the lyrics view's picker may offer — the
     * Settings → Playback → "Online lyrics sources" control's enabled
     * set, in the user's saved order (vc210 prefs, read live).
     * vc258: Eagerly, because the picker state derives from it even
     * before any UI collects this flow directly.
     */
    val lyricsSourceOptions: StateFlow<List<String>> = settingsRepository.preferences
        .map { prefs ->
            com.drdisagree.teledrive.core.media.LyricsSourcePrefs.enabledLabels(
                order = com.drdisagree.teledrive.core.media.LyricsSourcePrefs
                    .parseOrder(prefs.lyricsSourceOrder),
                disabled = prefs.lyricsDisabledSources
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The edited manual-search query: edited identity, song duration. */
    private fun editedLyricsQuery(track: String, artist: String): LyricsQuery =
        LyricsQuery(
            track = track.trim(),
            artist = artist.trim(),
            durationSeconds = lyricsBaseQuery?.durationSeconds
        )

    private fun currentLyricsSnapshot(): LyricsChoiceSnapshot {
        val state = _lyricsState.value as? LyricsState.Found
        val content = state?.content
        return LyricsChoiceSnapshot(
            sourceLabel = lyricsCurrentSource,
            editedTrack = lyricsPickerTrack.takeIf { it.isNotBlank() },
            editedArtist = lyricsPickerArtist.takeIf { it.isNotBlank() },
            fingerprint = lyricsCurrentFingerprint,
            syncedText = content?.takeIf { it.synced }
                ?.let { LyricsContent.enhancedLrcText(it.lines) },
            plainText = content?.takeIf { !it.synced }?.plainText,
            credit = content?.credit,
            version = LYRICS_CHOICE_VERSION,
            matchedTrack = lyricsMatchedTrack,
            matchedArtist = lyricsMatchedArtist,
            matchedDurationSeconds = lyricsMatchedDurationSeconds,
            queryDurationSeconds = lyricsBaseQuery?.durationSeconds,
            perSongOffsetMs = _lyricsPerSongOffsetMs.value,
            manualOverride = true
        )
    }

    /** Persist [record] as this song's choice and refresh the picker. */
    private suspend fun saveLyricsChoice(record: LyricsChoiceRecord) {
        lyricsChoiceRecord = record
        runCatching { lyricsChoiceStore.put(record) }
        refreshLyricsPicker()
    }

    /**
     * vc211/vc258: manual per-song source pick. Refetches the CURRENT
     * song from [sourceLabel] only with the (possibly edited)
     * identity — including when embedded lyrics are showing, which
     * vc257 could not do at all. A miss is the honest
     * [LyricsState.NotFoundOnSource]; a disabled source is refused and
     * the current lyrics stand. A found pick is remembered per song
     * with the previous choice kept for undo. The persisted Settings
     * order/disabled prefs are never written.
     */
    fun fetchLyricsFromSource(
        sourceLabel: String,
        track: String = lyricsPickerTrack,
        artist: String = lyricsPickerArtist
    ) {
        val key = lyricsKey ?: return
        if (lyricsBaseQuery == null && track.isBlank()) return
        lyricsPickerTrack = track
        lyricsPickerArtist = artist
        val query = editedLyricsQuery(track, artist)
        val previous = currentLyricsSnapshot()
        val rejected = lyricsChoiceRecord?.rejectedFingerprints?.toSet()
            ?: emptySet()
        lyricsJob?.cancel()
        publishLyricsState(LyricsState.Loading)
        lyricsJob = viewModelScope.launch {
            val prefs = settingsRepository.preferences.first()
            val enabled = com.drdisagree.teledrive.core.media.LyricsSourcePrefs.enabledLabels(
                order = com.drdisagree.teledrive.core.media.LyricsSourcePrefs
                    .parseOrder(prefs.lyricsSourceOrder),
                disabled = prefs.lyricsDisabledSources
            )
            if (sourceLabel !in enabled) {
                // Refused: restore what was showing (re-settle), never
                // fetch from a source the user turned off.
                val restored = runCatching {
                    settleLyrics(
                        lyricsEmbeddedRaw,
                        lyricsBaseQuery
                    )
                }.getOrElse { LyricsState.None }
                if (lyricsKey == key) publishLyricsState(restored)
                return@launch
            }
            val outcome = try {
                withTimeoutOrNull(LYRICS_LOAD_TIMEOUT_MS) {
                    onlineLyricsLookup.lookupFromSource(query, sourceLabel, rejected)
                } ?: OnlineLyricsOutcome.Failed
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                OnlineLyricsOutcome.Failed
            }
            if (lyricsKey != key) return@launch
            if (outcome is OnlineLyricsOutcome.Found) {
                lyricsCurrentSource = outcome.sourceLabel
                lyricsCurrentFingerprint = outcome.fingerprint
                    ?: lyricsFingerprint(outcome.content)
                val songKey = lyricsSongKeyValue ?: return@launch
                saveLyricsChoice(
                    LyricsChoiceRecord(
                        songKey = songKey,
                        sourceLabel = outcome.sourceLabel,
                        editedTrack = track.trim().takeIf { it.isNotBlank() },
                        editedArtist = artist.trim().takeIf { it.isNotBlank() },
                        fingerprint = lyricsCurrentFingerprint,
                        syncedText = outcome.content.takeIf { it.synced }
                            ?.let { LyricsContent.enhancedLrcText(it.lines) },
                        plainText = outcome.content.takeIf { !it.synced }?.plainText,
                        credit = outcome.content.credit,
                        rejectedFingerprints = rejected.toList(),
                        previous = previous,
                        version = LYRICS_CHOICE_VERSION,
                        matchedTrack = outcome.matchedTrack,
                        matchedArtist = outcome.matchedArtist,
                        matchedDurationSeconds = outcome.matchedDurationSeconds,
                        queryDurationSeconds = query.durationSeconds,
                        // vc265: manual source change resets per-song offset.
                        perSongOffsetMs = 0L,
                        manualOverride = true
                    )
                )
                _lyricsPerSongOffsetMs.value = 0L
                lyricsMatchedTrack = outcome.matchedTrack
                lyricsMatchedArtist = outcome.matchedArtist
                lyricsMatchedDurationSeconds = outcome.matchedDurationSeconds
                lyricsDurationGapSeconds = outcome.durationGapSeconds
                lyricsSyncedProven = outcome.syncedProven
                lyricsDemotedToPlain = outcome.demotedToPlain
            }
            publishLyricsState(lyricsStateForManualOutcome(outcome, sourceLabel))
        }
    }

    /**
     * vc258: candidate list for the picker — one source, or every
     * enabled source merged and ranked when [sourceLabel] is null.
     * Nothing is applied or cached; picking a row does that.
     */
    fun searchLyricsCandidates(
        sourceLabel: String?,
        track: String,
        artist: String
    ) {
        val key = lyricsKey ?: return
        lyricsPickerTrack = track
        lyricsPickerArtist = artist
        val query = editedLyricsQuery(track, artist)
        lyricsLastSearchQuery = query
        val rejected = lyricsChoiceRecord?.rejectedFingerprints?.toSet()
            ?: emptySet()
        lyricsCandidatesJob?.cancel()
        _lyricsPickerState.value = _lyricsPickerState.value.copy(
            candidatesLoading = true,
            candidates = emptyList(),
            candidatesSourceLabel = sourceLabel ?: "All sources",
            queryTrack = track,
            queryArtist = artist
        )
        lyricsCandidatesJob = viewModelScope.launch {
            val labels = if (sourceLabel != null) {
                listOf(sourceLabel)
            } else {
                val prefs = settingsRepository.preferences.first()
                com.drdisagree.teledrive.core.media.LyricsSourcePrefs.enabledLabels(
                    order = com.drdisagree.teledrive.core.media.LyricsSourcePrefs
                        .parseOrder(prefs.lyricsSourceOrder),
                    disabled = prefs.lyricsDisabledSources
                )
            }
            val merged = mutableListOf<LyricsCandidateOption>()
            // vc270: candidate search is parallel across sources
            // under one hard deadline — never an endless Searching…
            val perSource = withTimeoutOrNull(LYRICS_LOAD_TIMEOUT_MS) {
                coroutineScope {
                    labels.map { label ->
                        async {
                            runCatching {
                                onlineLyricsLookup.searchCandidates(
                                    query, label, rejected
                                )
                            }.getOrDefault(emptyList())
                        }
                    }.map { it.await() }
                }
            } ?: emptyList()
            if (lyricsKey != key) return@launch
            perSource.forEach { merged += it }
            if (lyricsKey != key) return@launch
            val ranked = merged
                .distinctBy { it.fingerprint }
                .sortedWith(LYRICS_CANDIDATE_OPTION_ORDER)
                .take(30)
            _lyricsPickerState.value = _lyricsPickerState.value.copy(
                candidatesLoading = false,
                candidates = ranked
            )
            refreshLyricsPicker()
        }
    }

    /** vc258: apply a picked candidate immediately and remember it. */
    fun pickLyricsCandidate(option: LyricsCandidateOption) {
        val key = lyricsKey ?: return
        val songKey = lyricsSongKeyValue ?: return
        val previous = currentLyricsSnapshot()
        val rejected = lyricsChoiceRecord?.rejectedFingerprints?.toSet()
            ?: emptySet()
        lyricsCurrentSource = option.sourceLabel
        lyricsCurrentFingerprint = option.fingerprint
        lyricsMatchedTrack = option.trackName.takeIf { it.isNotBlank() }
        lyricsMatchedArtist = option.artistName.takeIf { it.isNotBlank() }
        lyricsMatchedDurationSeconds = option.durationSeconds
        lyricsDurationGapSeconds = option.durationGapSeconds
        publishLyricsState(
            LyricsState.Found(
                content = option.content,
                origin = LyricsOrigin.ONLINE,
                sourceLabel = "Lyrics from ${option.sourceLabel}",
                matchedTrack = option.trackName.takeIf { it.isNotBlank() },
                matchedArtist = option.artistName.takeIf { it.isNotBlank() },
                matchedDurationSeconds = option.durationSeconds,
                durationGapSeconds = option.durationGapSeconds
            )
        )
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            saveLyricsChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = option.sourceLabel,
                    editedTrack = lyricsPickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = lyricsPickerArtist.takeIf { it.isNotBlank() },
                    fingerprint = option.fingerprint,
                    syncedText = option.syncedText
                        ?: option.content.takeIf { it.synced }
                            ?.let { LyricsContent.enhancedLrcText(it.lines) },
                    plainText = option.plainText
                        ?: option.content.takeIf { !it.synced }?.plainText,
                    credit = option.credit,
                    rejectedFingerprints = (rejected - option.fingerprint).toList(),
                    previous = previous,
                    version = LYRICS_CHOICE_VERSION,
                    matchedTrack = option.trackName.takeIf { it.isNotBlank() },
                    matchedArtist = option.artistName.takeIf { it.isNotBlank() },
                    matchedDurationSeconds = option.durationSeconds,
                    queryDurationSeconds = lyricsBaseQuery?.durationSeconds,
                    identityVerified = option.identityVerified,
                    perSongOffsetMs = 0L,
                    manualOverride = true
                )
            )
            _lyricsPerSongOffsetMs.value = 0L
            val cacheQuery = lyricsLastSearchQuery ?: lyricsBaseQuery
            if (cacheQuery != null && lyricsKey == key) {
                runCatching { onlineLyricsLookup.cacheCandidate(cacheQuery, option) }
            }
            refreshLyricsPicker()
        }
    }

    /** vc258: pick the file's own lyrics explicitly (un-rejects them). */
    fun pickFileLyrics() {
        val cleaned = lyricsEmbeddedAssessment?.cleanedContent ?: return
        val songKey = lyricsSongKeyValue ?: return
        val previous = currentLyricsSnapshot()
        val fingerprint = lyricsFingerprint(cleaned)
        val rejected = (lyricsChoiceRecord?.rejectedFingerprints?.toSet()
            ?: emptySet()) - fingerprint
        publishLyricsState(foundFromFile(cleaned))
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            saveLyricsChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = LYRICS_SOURCE_FILE,
                    editedTrack = lyricsPickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = lyricsPickerArtist.takeIf { it.isNotBlank() },
                    fingerprint = fingerprint,
                    rejectedFingerprints = rejected.toList(),
                    previous = previous,
                    version = LYRICS_CHOICE_VERSION,
                    perSongOffsetMs = 0L,
                    manualOverride = true
                )
            )
            _lyricsPerSongOffsetMs.value = 0L
            refreshLyricsPicker()
        }
    }

    /**
     * vc258 "Wrong lyrics": reject what is showing for this song,
     * delete its cache entry, and refetch excluding it — the rejected
     * text is never served again for this song. Undo restores it.
     */
    fun rejectCurrentLyrics() {
        val key = lyricsKey ?: return
        val songKey = lyricsSongKeyValue ?: return
        val fingerprint = lyricsCurrentFingerprint ?: return
        val previous = currentLyricsSnapshot()
        val rejected = (lyricsChoiceRecord?.rejectedFingerprints?.toSet()
            ?: emptySet()) + fingerprint
        lyricsJob?.cancel()
        publishLyricsState(LyricsState.Loading)
        lyricsJob = viewModelScope.launch {
            saveLyricsChoice(
                LyricsChoiceRecord(
                    songKey = songKey,
                    sourceLabel = null,
                    editedTrack = lyricsPickerTrack.takeIf { it.isNotBlank() },
                    editedArtist = lyricsPickerArtist.takeIf { it.isNotBlank() },
                    rejectedFingerprints = rejected.toList(),
                    previous = previous,
                    version = LYRICS_CHOICE_VERSION,
                    perSongOffsetMs = 0L
                )
            )
            _lyricsPerSongOffsetMs.value = 0L
            lyricsBaseQuery?.let { base ->
                runCatching { onlineLyricsLookup.removeCached(base) }
            }
            val result = runCatching {
                settleLyrics(
                    lyricsEmbeddedRaw,
                    lyricsBaseQuery
                )
            }.getOrElse { LyricsState.None }
            if (lyricsKey == key) publishLyricsState(result)
        }
    }

    /**
     * vc258 "Search again": fresh automatic search — cache cleared,
     * current lyrics excluded for this run only (not a rejection).
     */
    fun searchAgainLyrics() {
        val key = lyricsKey ?: return
        val currentFingerprint = lyricsCurrentFingerprint
        lyricsJob?.cancel()
        publishLyricsState(LyricsState.Loading)
        lyricsJob = viewModelScope.launch {
            lyricsBaseQuery?.let { base ->
                runCatching { onlineLyricsLookup.removeCached(base) }
            }
            // A remembered manual choice would win the re-settle; clear
            // it for this run by settling with the current excluded and
            // no manual source, keeping rejections + undo intact.
            val record = lyricsChoiceRecord
            if (record?.sourceLabel != null) {
                saveLyricsChoice(
                    record.copy(
                        sourceLabel = null,
                        fingerprint = null,
                        syncedText = null,
                        plainText = null,
                        version = LYRICS_CHOICE_VERSION,
                        perSongOffsetMs = 0L,
                        previous = currentLyricsSnapshot()
                    )
                )
            }
            val result = runCatching {
                settleLyrics(
                    lyricsEmbeddedRaw,
                    lyricsBaseQuery,
                    extraRejected = setOfNotNull(currentFingerprint)
                )
            }.getOrElse { LyricsState.None }
            if (lyricsKey == key) publishLyricsState(result)
        }
    }

    /** vc258: undo the last lyrics change (two-way: undo again redoes). */
    fun undoLyricsChoice() {
        val key = lyricsKey ?: return
        val record = lyricsChoiceRecord ?: return
        val previous = record.previous ?: return
        val current = currentLyricsSnapshot()
        val rejected = (record.rejectedFingerprints.toSet() -
            setOfNotNull(previous.fingerprint))
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            val restored = previous.toRecord(
                songKey = record.songKey,
                rejectedFingerprints = rejected.toList()
            ).copy(previous = current)
            saveLyricsChoice(restored)
            val result = runCatching {
                settleLyrics(
                    lyricsEmbeddedRaw,
                    lyricsBaseQuery
                )
            }.getOrElse { LyricsState.None }
            if (lyricsKey == key) publishLyricsState(result)
        }
    }

    /** vc258: the picker action bundle every player surface wires. */
    val lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(
        onPickFileLyrics = { pickFileLyrics() },
        onPickSource = { label, track, artist ->
            fetchLyricsFromSource(label, track, artist)
        },
        onSearchCandidates = { label, track, artist ->
            searchLyricsCandidates(label, track, artist)
        },
        onPickCandidate = { option -> pickLyricsCandidate(option) },
        onRejectCurrent = { rejectCurrentLyrics() },
        onSearchAgain = { searchAgainLyrics() },
        onUndo = { undoLyricsChoice() },
        onSetPerSongOffsetMs = { setLyricsPerSongOffsetMs(it) }
    )

    /**
     * vc265 per-song constant-shift offset. Positive = lyrics earlier
     * (existing global convention). Persisted on the song's choice
     * record so it survives cache clears; reset when the source is
     * changed by hand. It shifts every line by the same amount — it
     * cannot fix drift that grows through the song.
     */
    fun setLyricsPerSongOffsetMs(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-30_000L, 30_000L)
        _lyricsPerSongOffsetMs.value = clamped
        val songKey = lyricsSongKeyValue ?: return
        val record = lyricsChoiceRecord
        // Bug-hunt H2/M1: nudging timing must never lock the
        // current (possibly unproven/wrong-cut) lyrics in forever.
        // The record keeps its version and manualOverride exactly;
        // an automatic pick is remembered WITHOUT manualOverride
        // and at version 0 unless its sync was proven, so
        // revalidation can still demote it next play. The offset
        // itself survives on the record either way.
        val updated = if (record != null) {
            record.copy(perSongOffsetMs = clamped)
        } else {
            val snapshot = currentLyricsSnapshot()
            LyricsChoiceRecord(
                songKey = songKey,
                sourceLabel = snapshot.sourceLabel,
                editedTrack = snapshot.editedTrack,
                editedArtist = snapshot.editedArtist,
                fingerprint = snapshot.fingerprint,
                syncedText = snapshot.syncedText,
                plainText = snapshot.plainText,
                credit = snapshot.credit,
                version = if (lyricsSyncedProven) {
                    LYRICS_CHOICE_VERSION
                } else {
                    0
                },
                matchedTrack = snapshot.matchedTrack,
                matchedArtist = snapshot.matchedArtist,
                matchedDurationSeconds = snapshot.matchedDurationSeconds,
                queryDurationSeconds = snapshot.queryDurationSeconds,
                identityVerified = snapshot.matchedTrack != null,
                perSongOffsetMs = clamped,
                manualOverride = false
            )
        }
        // Never cancel an in-flight lyrics load for a timing nudge.
        viewModelScope.launch { saveLyricsChoice(updated) }
        refreshLyricsPicker()
    }

    /** The declared end of an ID3v2 tag in [head], or null when there is none. */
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

    /** A same-name `.lrc` beside a local audio file, read bounded. */
    private fun sidecarLyricsText(audioPath: String): String? {
        val audio = File(audioPath)
        val lrc = File(audio.parentFile, audio.nameWithoutExtension + ".lrc")
        if (!lrc.exists()) return null
        return runCatching {
            val length = minOf(lrc.length(), LYRICS_MAX_SIDECAR_BYTES.toLong()).toInt()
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

    val backgroundPlayback: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.backgroundPlayback }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * vc200 Item 8: the in-player Background playback switch writes the
     * SAME [com.drdisagree.teledrive.domain.model.UserPreferences.backgroundPlayback]
     * the Settings page writes — one source of truth, two surfaces.
     */
    fun setBackgroundPlayback(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(backgroundPlayback = enabled) }
        }
    }

    val pictureInPicture: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.pictureInPicture }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /**
     * vc202 W7 (note 12): the in-player Picture-in-picture switch writes
     * the SAME [com.drdisagree.teledrive.domain.model.UserPreferences.pictureInPicture]
     * MainActivity observes to arm/disarm PiP — one source of truth.
     */
    fun setPictureInPicture(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(pictureInPicture = enabled) }
        }
    }

    /** vc238: the floating-window switch (initial ON). */
    val floatingWindow: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.floatingWindow }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /**
     * vc238: the in-player Floating window switch writes the SAME
     * [com.drdisagree.teledrive.domain.model.UserPreferences.floatingWindow]
     * Settings > Playback writes — one source of truth, two surfaces.
     */
    fun setFloatingWindow(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(floatingWindow = enabled) }
        }
    }

    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice. */
    val showLyrics: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.showLyrics }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** The in-player Lyrics switch writes the SAME UserPreferences value. */
    fun setShowLyrics(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(showLyrics = enabled) }
        }
    }

    /** vc203 (report 82 note 15): the persisted lyrics sync offset. */
    val lyricsSyncOffsetMs: StateFlow<Long> = settingsRepository.preferences
        .map { it.lyricsSyncOffsetMs }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /**
     * vc265 effective display offset = global + per-song. Player
     * surfaces should use THIS for highlight position and tap-line
     * seek (line start - effective offset); the global stepper keeps
     * writing [lyricsSyncOffsetMs] alone.
     */
    val lyricsEffectiveOffsetMs: StateFlow<Long> = combine(
        settingsRepository.preferences.map { it.lyricsSyncOffsetMs }
            .distinctUntilChanged(),
        _lyricsPerSongOffsetMs
    ) { global, perSong -> global + perSong }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** The More sheet's lyrics sync offset stepper writes the SAME value. */
    fun setLyricsSyncOffsetMs(offsetMs: Long) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(lyricsSyncOffsetMs = offsetMs) }
        }
    }

    /** vc265: Aa lyrics text-size scale + queue Autoplay toggle. */
    val lyricsTextScale: StateFlow<Float> = settingsRepository.preferences
        .map { it.lyricsTextScale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1.0f)

    fun setLyricsTextScale(scale: Float) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(lyricsTextScale = scale) }
        }
    }

    /** vc278 Note 52: lyrics weight/font, same prefs Settings edits. */
    val lyricsFontWeight: StateFlow<String> = settingsRepository.preferences
        .map { it.lyricsFontWeight }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "SemiBold")

    val lyricsFontFamily: StateFlow<String> = settingsRepository.preferences
        .map { it.lyricsFontFamily }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "Sans")

    /** vc278 Note 20: persisted shuffle/repeat-all (seed + write-through). */
    val playbackShuffle: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.playbackShuffle }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val playbackRepeatAll: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.playbackRepeatAll }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setPlaybackModes(shuffle: Boolean, repeatAll: Boolean) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(playbackShuffle = shuffle, playbackRepeatAll = repeatAll)
            }
        }
    }

    val queueAutoplay: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.queueAutoplay }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val adaptColorsToArtwork: StateFlow<Boolean> =
        settingsRepository.preferences
            .map { it.adaptColorsToArtwork }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setQueueAutoplay(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(queueAutoplay = enabled) }
        }
    }

    /** vc215: the romanization language toggles (Settings → Playback);
     * the lyrics sheet reads them to add Latin-script readings. */
    val lyricsRomanizationLanguages: StateFlow<Set<String>> =
        settingsRepository.preferences
            .map { it.lyricsRomanizationLanguages }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val previewBackgroundMode: StateFlow<PreviewBackgroundMode> = settingsRepository.preferences
        .map { it.previewBackgroundMode }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            PreviewBackgroundMode.THEME
        )

    /** vc242: bottom thumbnail filmstrip in the image viewer (default on). */
    val imageFilmstripEnabled: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.imageFilmstripEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** The viewer overflow toggle writes the SAME preference Settings writes. */
    fun setImageFilmstripEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(imageFilmstripEnabled = enabled) }
        }
    }

    val playerTheme: StateFlow<PlayerTheme> = settingsRepository.preferences
        .map { it.playerTheme }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            PlayerTheme.DARK
        )

    /** vc216: the selectable audio-player UI ("" = stock player). */
    val playerStyle: StateFlow<String> = settingsRepository.preferences
        .map { it.playerStyle }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** vc235: the selectable video-player UI ("" = stock player). */
    val videoPlayerStyle: StateFlow<String> = settingsRepository.preferences
        .map { it.videoPlayerStyle }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** vc189 Note 31: persisted transport-pill on/off for the unified player. */
    val playerPillEnabled: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.playerPillEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** vc189 Note 32: persisted player icon-colour choice. */
    val playerIconColor: StateFlow<PlayerIconColor> = settingsRepository.preferences
        .map { it.playerIconColor }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            PlayerIconColor.THEME_DEFAULT
        )

    /** vc189 Note 24: persisted double-tap seek interval (seconds, >=1). */
    val doubleTapSeekSeconds: StateFlow<Int> = settingsRepository.preferences
        .map { it.doubleTapSeekSeconds.coerceAtLeast(1) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 10)

    /** vc235 items 4/7/8/9: player customisation preferences. */
    val playerBackingStrength: StateFlow<PlayerBackingStrength> = settingsRepository.preferences
        .map { it.playerBackingStrength }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlayerBackingStrength.SOFT)

    val playerCustomColors: StateFlow<String> = settingsRepository.preferences
        .map { it.playerCustomColors }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val playerTopRowButtons: StateFlow<String> = settingsRepository.preferences
        .map { it.playerTopRowButtons }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val playerPinchZoomEnabled: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.playerPinchZoomEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val playerPinchZoomKeepOpen: StateFlow<Boolean> = settingsRepository.preferences
        .map { it.playerPinchZoomKeepOpen }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setDoubleTapSeekSeconds(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(doubleTapSeekSeconds = seconds.coerceAtLeast(1)) }
        }
    }

    val preferredAudioLanguage: StateFlow<String> = settingsRepository.preferences
        .map { it.preferredAudioLanguage }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val preferredSubtitleLanguage: StateFlow<String> = settingsRepository.preferences
        .map { it.preferredSubtitleLanguage }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    fun setPreferredAudioLanguage(language: String) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(preferredAudioLanguage = language) }
        }
    }

    fun setPreferredSubtitleLanguage(language: String) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(preferredSubtitleLanguage = language) }
        }
    }

    /**
     * Follows the row and transfer queue, so a download started from the
     * Download-to-view gate shows progress and the viewer switches when it
     * lands. A file that can already render or play is NEVER replaced by the
     * transfer's progress (vc184 A3, [viewerContentDuringTransfer]): a
     * background download runs behind the viewer, it does not hijack it —
     * before this, tapping Download while a video played swapped the player
     * for a "Preparing… 0 B" screen until the transfer ended.
     */
    /** vc247: neighbour pages peek cached terminal content, never forced Loading. */
    fun cachedContent(fileId: String): PreviewContent? =
        contentCache[fileId]?.value?.takeIf { it !is PreviewContent.Loading }

    fun contentFor(file: DriveFile): StateFlow<PreviewContent> =
        contentCache.getOrPut(file.id) {
            // vc184 MF-2: resolution is keyed on the file only (see
            // resolvedPreviewContentFlow) — a transfer progress tick must
            // repaint the gate's DownloadProgress via the downstream
            // overlay, never restart the uncached resolve (full EPUB/DOCX
            // extraction / archive listing on every tick).
            resolvedPreviewContentFlow(
                fileFlow = fileRepository.observeFile(file.id).map { it ?: file },
                incomingFlow = transferRepository.observeActiveForFile(file.id),
                resolve = { latest -> contentResolver.resolve(latest) },
                retryFlow = previewRetryGenerations
                    .map { generations -> generations[file.id] ?: 0 }
                    .distinctUntilChanged()
            )
                .onEach { content ->
                    if (content is PreviewContent.Archive) {
                        archiveFormats[file.id] = content.format
                    }
                    if (content is PreviewContent.Archive && content.remote) {
                        // A listing that turned remote (upload landed, local
                        // copy freed) must not keep extracting from a stale
                        // local path remembered by an earlier local listing.
                        localArchives.remove(file.id)
                        _uiState.update {
                            it.copy(archiveListings = it.archiveListings + (file.id to content.entries))
                        }
                    }
                    // A local listing is tappable (vc181 B10 for 7z/TAR;
                    // vc241 for ZIP/CBZ, whose rows were dead before): its
                    // entries extract from the local copy via
                    // LocalArchiveService, so the listing is stored and the
                    // local source remembered for every local format.
                    if (content is PreviewContent.Archive && !content.remote) {
                        val format = LocalArchiveFormat.fromArchiveLabel(content.format)
                        val localPath = file.localPath
                            ?.takeIf { java.io.File(it).exists() }
                        if (format != null && localPath != null) {
                            localArchives[file.id] = LocalArchiveSource(localPath, format)
                            _uiState.update {
                                it.copy(
                                    archiveListings = it.archiveListings +
                                        (file.id to content.entries)
                                )
                            }
                        }
                    }
                }
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5_000),
                    PreviewContent.Loading(name = file.name)
                )
        }

    /**
     * vc260 slice D: terminal content for a background queue advance,
     * collected directly — never through collectAsStateWithLifecycle,
     * which pauses while the activity is stopped and was one leg of
     * the background next-song stall. While this ViewModel lives the
     * shared [contentFor] cache is the source (so the page the pager
     * later syncs to shows the same resolved content, and a
     * pre-resolved next track returns instantly). After the preview
     * is left and this ViewModel is cleared — the parked case — the
     * contentFor StateFlow is frozen, so resolution falls back to
     * the resolver in the caller's (controller) scope; without this
     * a parked queue could advance exactly once, to the pre-resolved
     * track, and then hang on a dead flow.
     */
    suspend fun terminalContentForAdvance(file: DriveFile): PreviewContent {
        // cachedContent also surfaces DownloadProgress; an advance
        // must wait for a truly terminal state, never swap on it.
        cachedContent(file.id)?.takeIf { it.isTerminalForAdvance() }
            ?.let { return it }
        return if (viewModelScope.isActive) {
            contentFor(file).first { it.isTerminalForAdvance() }
        } else {
            contentResolver.resolve(file).first { it.isTerminalForAdvance() }
        }
    }

    fun observeFile(fileId: String): Flow<DriveFile?> = fileRepository.observeFile(fileId)

    /**
     * Returns the physical parent folder for the currently viewed item.
     * Items in the drive root use the Files label.
     */
    suspend fun parentFolderName(file: DriveFile): String =
        file.folderId?.let { fileRepository.getFolder(it)?.name } ?: "Files"

    fun download(file: DriveFile) {
        viewModelScope.launch {
            when (val result = transferRepository.enqueueDownload(file.id)) {
                is AppResult.Success -> _messages.tryEmit(UiText.Resource(Res.string.message_download_queued))
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    /**
     * One accepted in-ZIP download request. Requests run strictly one at a time, in
     * acceptance order, through [drainArchiveDownloadQueue]: ranged reads on one
     * archive fileId share one Telegram window, so extractions of the same archive
     * must stay serialised even though starting them is no longer blocked (ported
     * from PC 1.6.24 note 2 — the old code early-returned while any download ran,
     * which silently dropped the tap for the whole duration of a download).
     */
    private sealed interface ArchiveDownloadRequest {
        val file: DriveFile

        /**
         * The archive queue control's cancel generation captured when this
         * request was enqueued (vc188 Note 4). A bulk Cancel all that lands
         * after this moment makes the request stale — the drain loop drops
         * it and a batch aborts its remaining steps — while a request
         * enqueued after the cancel carries the new generation and runs.
         */
        val enqueuedGeneration: Long

        /** A single entry, saved flat like a tap-download. */
        data class Single(
            override val file: DriveFile,
            val step: ArchiveDownloadStep,
            val displayName: String,
            val sizeBytes: Long,
            override val enqueuedGeneration: Long
        ) : ArchiveDownloadRequest {
            /**
             * The QUEUED Transfers record created at acceptance (vc189
             * Note 28), completed by the acceptance coroutine in
             * [enqueueArchiveDownload] and awaited by the run path before
             * it starts. A null value means the reporter tracks nothing at
             * acceptance — the run path then falls back to begin-at-start
             * exactly as before.
             */
            val recordId: CompletableDeferred<String?> = CompletableDeferred()
        }

        /** A Download-selected batch: [plan] steps over the listing snapshot [listing]. */
        data class Batch(
            override val file: DriveFile,
            val listing: List<ArchiveEntry>,
            val plan: List<ArchiveDownloadStep>,
            override val enqueuedGeneration: Long
        ) : ArchiveDownloadRequest {
            /** Queued Transfers records at acceptance, aligned with [plan] by index (vc189 Note 28). */
            val recordIds: CompletableDeferred<List<String?>> = CompletableDeferred()
        }
    }

    /**
     * Abandons a request's queued record(s) (vc189 Note 28). The ids are
     * awaited through the request's deferred, which the acceptance
     * coroutine completes only AFTER the insert has landed — so the
     * abandon write can never precede the insert it terminates, without
     * holding any lock while waiting (holding the acceptance mutex here
     * would deadlock against the acceptance coroutine that needs it to
     * complete the deferred). Safe to call from non-suspending teardown
     * paths.
     */
    private fun abandonRequestRecords(request: ArchiveDownloadRequest) {
        archiveAcceptanceScope.launch {
            when (request) {
                is ArchiveDownloadRequest.Single ->
                    archiveDownloadReporter.abandonQueued(
                        runCatching { request.recordId.await() }.getOrNull()
                    )
                is ArchiveDownloadRequest.Batch ->
                    runCatching { request.recordIds.await() }.getOrNull()
                        ?.forEach { archiveDownloadReporter.abandonQueued(it) }
            }
        }
    }

    private val archiveDownloadQueue = ArrayDeque<ArchiveDownloadRequest>()
    private var archiveDownloadProcessor: Job? = null

    /**
     * The single serialisation gate for EVERY archive extraction of this
     * viewer — queued downloads AND previews (MF-1, report 54 second pass,
     * ported with the fix, not the pre-fix design). [RemoteArchiveService]
     * has no internal lock and all extractions of one archive share the one
     * TDLib window for its fileId, so two extractions must never run at once
     * on either axis:
     *  - the queue processor [Mutex.lock]s the gate before running a request,
     *    so a download waits while a preview extraction is in flight;
     *  - a preview load [Mutex.lock]s the gate as the first step of its job
     *    (see loadArchivePreview), so it can never run concurrently with a
     *    download either; the entry points keep their existing busy-index
     *    refusals, so a preview tap while a download runs is still dropped
     *    exactly as before — the gate closes the race where a just-tapped
     *    preview had launched but not yet marked anything.
     * Each download holder passes a unique owner token, preview loads share
     * [archivePreviewBusyOwner], and the busy index is only ever cleared by
     * its owner ([clearArchiveBusy]), so one extraction's teardown can no
     * longer wipe the other's busy mark. Preview loads claim their busy mark
     * at registration time — before their job starts, hence before/independently
     * of gate acquisition (MF-1) — so a load waiting on the gate behind a
     * download is visible (busy/loading) instead of silently popping in when
     * the download finishes, and it never claims a download-owned mark.
     */
    private val archiveExtractionMutex = Mutex()
    private var archiveBusyOwner: Any? = null
    private val archiveBusyLock = Any()

    /** Marks [entryIndex] busy on behalf of [owner] (the gate holder). */
    private fun markArchiveBusy(owner: Any, entryIndex: Int) {
        synchronized(archiveBusyLock) { archiveBusyOwner = owner }
        _uiState.update { it.copy(archiveEntryBusyIndex = entryIndex) }
    }

    /** Clears the busy index only if [owner] is the one who set it. */
    private fun clearArchiveBusy(owner: Any) {
        val owns = synchronized(archiveBusyLock) {
            if (archiveBusyOwner === owner) {
                archiveBusyOwner = null
                true
            } else {
                false
            }
        }
        if (owns) _uiState.update { it.copy(archiveEntryBusyIndex = null) }
    }

    /**
     * The busy-owner token for preview loads (second-pass MF-1). Downloads
     * each own a unique token; preview loads share this one, because a
     * superseding preview load must be able to take over the previous preview
     * load's busy claim (the superseded load's teardown is identity-guarded
     * and never clears it), while NO preview-side teardown — dismiss,
     * pager settle-back, video placeholder — may ever clear a busy mark that
     * belongs to a download, and vice versa. All preview-side clears go
     * through [clearArchiveBusy] with this token.
     */
    private val archivePreviewBusyOwner = Any()

    /**
     * Claims the busy index for a preview load on behalf of
     * [archivePreviewBusyOwner], unless a download currently owns it (a load
     * waiting on the extraction gate behind that download must not steal or
     * later clear the download's mark). Returns true when the preview side
     * owns the busy index after the call.
     */
    private fun claimArchivePreviewBusy(entryIndex: Int): Boolean {
        val owns = synchronized(archiveBusyLock) {
            if (archiveBusyOwner == null || archiveBusyOwner === archivePreviewBusyOwner) {
                archiveBusyOwner = archivePreviewBusyOwner
                true
            } else {
                false
            }
        }
        if (owns) _uiState.update { it.copy(archiveEntryBusyIndex = entryIndex) }
        return owns
    }

    /**
     * Serialises acceptance (vc189 Note 28): queued-record creation is a
     * suspending Room insert, so it runs as its own coroutine; this mutex
     * keeps concurrent taps in tap order — records created, deferreds
     * completed, message emitted — instead of interleaving at the insert's
     * suspension points.
     */
    private val archiveEnqueueMutex = Mutex()

    /**
     * The scope acceptance record-creation runs on (vc189 Note 28).
     * Deliberately NOT [viewModelScope]: that scope's dispatcher is the
     * main thread, which the extraction gate's holder may be occupying
     * (a local file copy, a slow read) at the very moment a download is
     * accepted — the record must still be created promptly, and the run
     * path awaits it through the request's deferred. The scope is never
     * cancelled: its jobs are single Room inserts that finish in
     * milliseconds, and cancelling it from [onCleared] could strand an
     * insert between the row write and the deferred completion.
     */
    private val archiveAcceptanceScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Accepts a download request (vc189 Note 28 — record-at-acceptance):
     * the request is queued behind any running request as before, and its
     * Transfers record is created at acceptance, as a QUEUED row, exactly
     * like the app's normal downloads; the start message is emitted only
     * after that record exists (the message carries the View -> Transfers
     * action — the vc180 instant-View behaviour — and it must never claim
     * a download the transfer system has not received). The previous
     * design created the record only when a request actually started, so
     * a request held by the extraction gate or the bulk pause latch — or
     * discarded when this viewer went away — was invisible in Transfers
     * for its whole life despite the toast. A reporter that creates no
     * queued record leaves the request untracked at acceptance and the
     * run path falls back to begin-at-start, as before.
     */
    private fun enqueueArchiveDownload(request: ArchiveDownloadRequest, startedMessage: UiText) {
        // The add and the processor liveness check are one locked step with the
        // drain loop's exit decision, so a request can never land in the gap
        // between the processor seeing an empty queue and it finishing.
        synchronized(archiveDownloadQueue) {
            archiveDownloadQueue.addLast(request)
            if (archiveDownloadProcessor?.isActive != true) {
                archiveDownloadProcessor = viewModelScope.launch { drainArchiveDownloadQueue() }
            }
        }
        publishArchiveQueueDepth()
        archiveAcceptanceScope.launch {
            archiveEnqueueMutex.withLock {
                // A reporter whose beginQueued throws must not strand the
                // request: completing with nulls degrades it to the old
                // begin-at-start path instead of parking the run path on
                // a deferred that would never complete.
                when (request) {
                    is ArchiveDownloadRequest.Single -> {
                        request.recordId.complete(
                            runCatching {
                                archiveDownloadReporter.beginQueued(
                                    request.displayName, request.sizeBytes
                                )
                            }.getOrNull()
                        )
                    }
                    is ArchiveDownloadRequest.Batch -> {
                        request.recordIds.complete(
                            request.plan.map { step ->
                                val stepEntry = request.listing[step.entryIndex]
                                runCatching {
                                    archiveDownloadReporter.beginQueued(
                                        archiveEntryDisplayName(stepEntry),
                                        stepEntry.sizeBytes
                                    )
                                }.getOrNull()
                            }
                        )
                    }
                }
                _messages.tryEmit(startedMessage)
            }
        }
    }

    private fun publishArchiveQueueDepth() {
        val depth = synchronized(archiveDownloadQueue) { archiveDownloadQueue.size }
        _uiState.update { it.copy(archiveQueuedDownloads = depth) }
    }

    /**
     * Viewer teardown (vc189 Note 28): the in-memory queue dies with this
     * ViewModel, so any request still queued at this point will never run.
     * Its acceptance-time QUEUED record is abandoned to CANCELLED — the
     * download the user was told about ends in an honest terminal state
     * instead of vanishing (the pre-fix behaviour) or lingering as a
     * phantom QUEUED row no processor will ever pick up. A request the
     * processor is currently running is NOT in the deque; its own catches
     * terminate its record as the scope cancellation lands.
     * [ArchiveDownloadReporter.abandonQueued] is non-suspending (the
     * tracker writes on its own scope), so it is safe to call here.
     */
    override fun onCleared() {
        val stranded = synchronized(archiveDownloadQueue) {
            val copy = archiveDownloadQueue.toList()
            archiveDownloadQueue.clear()
            copy
        }
        stranded.forEach { request -> abandonRequestRecords(request) }
        super.onCleared()
    }

    /** Runs queued requests one at a time until the queue is empty. */
    private suspend fun drainArchiveDownloadQueue() {
        while (true) {
            // Bulk gate (vc188 Note 4), consulted between requests, never
            // mid-extraction — the running request is stopped through the
            // extraction registry exactly as before. The HEAD request's
            // enqueue-time generation decides: a bulk Cancel all that
            // landed after it was enqueued makes awaitProceed return false
            // and the request is dropped (its acceptance-time QUEUED
            // record is abandoned by the drop below — vc189 Note 28);
            // Pause all parks the processor here with the
            // request still queued, in order, until Resume all releases
            // the latch. Only this loop removes from the deque and
            // enqueues only append, so the head seen here is the head the
            // drop below removes. A per-record stop touches neither the
            // latch nor the generation, so it never reaches this gate.
            val headGeneration = synchronized(archiveDownloadQueue) {
                archiveDownloadQueue.firstOrNull()?.enqueuedGeneration
            }
            if (headGeneration != null &&
                !archiveQueueControl.awaitProceed(headGeneration)
            ) {
                val dropped = synchronized(archiveDownloadQueue) {
                    archiveDownloadQueue.removeFirstOrNull()
                }
                // vc189 Note 28: the dropped request has carried a QUEUED
                // Transfers record since acceptance; abandon it so the row
                // lands CANCELLED instead of lingering as phantom QUEUED.
                dropped?.let { abandonRequestRecords(it) }
                publishArchiveQueueDepth()
                continue
            }
            val request = synchronized(archiveDownloadQueue) {
                val next = archiveDownloadQueue.removeFirstOrNull()
                if (next == null) archiveDownloadProcessor = null
                next
            } ?: return
            publishArchiveQueueDepth()
            // Per-request isolation (MF-2): one request failing outside its
            // own inner catches must never kill the processor and strand the
            // requests still queued behind it. The failure is surfaced and
            // the loop CONTINUES with the next request; only a cancellation
            // of the processor's own context propagates.
            val owner = Any()
            try {
                // MF-1: hold the extraction gate for the whole request, so a
                // download never runs concurrently with a preview extraction
                // (it waits here until the preview finishes).
                archiveExtractionMutex.lock(owner)
                try {
                    // Re-check after the gate wait above: waiting on this
                    // mutex behind a preview extraction is an unbounded
                    // suspension, and a bulk Cancel all that landed during
                    // it must still drop this request instead of starting
                    // it. (A batch re-checks per step as well; a single has
                    // no later check point.)
                    if (!archiveQueueControl.isCancelledSince(request.enqueuedGeneration)) {
                        when (request) {
                            is ArchiveDownloadRequest.Single -> runArchiveSingleDownload(request, owner)
                            is ArchiveDownloadRequest.Batch -> runArchiveBatchDownload(request, owner)
                        }
                    } else {
                        // vc189 Note 28: dropped by the post-gate re-check —
                        // its queued record(s) are abandoned like the drain
                        // loop's own drop above, never left QUEUED.
                        abandonRequestRecords(request)
                    }
                } finally {
                    archiveExtractionMutex.unlock(owner)
                }
            } catch (failure: CancellationException) {
                if (!currentCoroutineContext().isActive) throw failure
                _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
            } catch (failure: Exception) {
                _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
            }
        }
    }

    /**
     * Downloads just the entry at [entryIndex] in the stored listing out of a remotely listed
     * ZIP, saved to Downloads like a normal download. Identity is the listing index, never the
     * entry value, so duplicate names each download their own bytes. A listing that came from a
     * local-only copy has no remote source to extract from, so it gets a clear message instead
     * of a failure. While another download is running this one queues behind it instead of
     * being dropped (ported from PC 1.6.24 note 2).
     */
    fun downloadArchiveEntry(file: DriveFile, entryIndex: Int) {
        val listing = _uiState.value.archiveListings[file.id]
        if (listing == null) {
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_local_only))
            return
        }
        val entry = listing.getOrNull(entryIndex) ?: return
        if (entry.isDirectory) return
        // Occurrence counts only non-directory entries with this name before this index -
        // the same rule RemoteArchiveService uses to pick the entry, so both sides agree.
        val occurrence = archiveEntryOccurrence(listing, entryIndex)
        if (occurrence < 0) return
        val displayName = archiveEntryDisplayName(entry)
        enqueueArchiveDownload(
            request = ArchiveDownloadRequest.Single(
                file = file,
                step = ArchiveDownloadStep(entryIndex, entry.name, occurrence),
                displayName = displayName,
                sizeBytes = entry.sizeBytes,
                enqueuedGeneration = archiveQueueControl.currentGeneration()
            ),
            startedMessage = UiText.Resource(
                Res.string.preview_archive_entry_saving, displayName
            )
        )
    }

    /** Runs one queued single-entry download; see [downloadArchiveEntry]. */
    private suspend fun runArchiveSingleDownload(
        request: ArchiveDownloadRequest.Single,
        owner: Any
    ) {
        val file = request.file
        val step = request.step
        markArchiveBusy(owner, step.entryIndex)
        // Report-only Transfers history record: created QUEUED at acceptance
        // (vc189 Note 28), flipped to RUNNING here, completed/failed/stopped
        // alongside the extraction's own outcome. The record start lives
        // INSIDE the try (MF-2): it is a suspending Room write, and a throw
        // from it must land in the catches below (every reporter call
        // tolerates the record id) instead of escaping and killing the
        // queue processor.
        var recordId: String? = null
        try {
            // vc189 Note 28: a record created QUEUED at acceptance is
            // flipped to RUNNING here; only a request the reporter left
            // untracked at acceptance takes the old begin-at-start path.
            // A flip that does not land means the user stopped this row
            // from Transfers while it queued (pause/cancel): the download
            // does not run — the finally below still releases the busy
            // mark, and no message is emitted, exactly like a per-record
            // stop of a running download.
            recordId = try {
                request.recordId.await()
            } catch (failure: CancellationException) {
                // Cancelled while waiting for the acceptance record: the
                // finally below only knows a null id, so abandon through
                // the deferred here before propagating.
                abandonRequestRecords(request)
                throw failure
            }
            if (recordId != null) {
                if (!archiveDownloadReporter.start(recordId)) return
            } else {
                recordId = archiveDownloadReporter.begin(request.displayName, request.sizeBytes)
            }
            // The extraction runs as a CHILD job registered under this record, so a
            // stop from Transfers cancels only this extraction while the queue
            // processor stays alive to run the next request — the same discipline
            // the batch path uses per step. (Pre-queue this path attached the
            // whole launch job; with a queue that would have killed the processor.)
            val savedPath = coroutineScope {
                // vc206: the extraction child runs on Dispatchers.IO —
                // this drain runs in viewModelScope (main thread), and the
                // extraction is the same blocking/runBlocking work as the
                // preview path's (see loadArchivePreview): on the main
                // thread it wedged the UI for the whole solid-block decode.
                val stepJob = async(Dispatchers.IO) {
                    val local = localArchives[file.id]
                    if (local != null) {
                        localArchiveService.extractEntry(
                            file = file,
                            localPath = local.path,
                            format = local.format,
                            entryIndex = step.entryIndex,
                            entryName = step.entryName,
                            onProgress = { done ->
                                archiveDownloadReporter.progress(recordId, done)
                            },
                            // vc241: a Transfers stop / cancel actually
                            // stops the local extraction within one chunk.
                            shouldAbort = { coroutineContext[Job]?.isActive != true }
                        )
                    } else if (archiveFormats[file.id] == "7Z") {
                        // vc189 (Note 2): remote 7z downloads by listing index.
                        remoteArchiveService.extractEntryByIndex(
                            file,
                            step.entryIndex,
                            onProgress = { done ->
                                archiveDownloadReporter.progress(recordId, done)
                            }
                        )
                    } else {
                        remoteArchiveService.extractEntry(
                            file,
                            step.entryName,
                            step.occurrence,
                            onProgress = { done ->
                                archiveDownloadReporter.progress(recordId, done)
                            }
                        )
                    }
                }
                archiveDownloadReporter.attach(recordId, stepJob)
                stepJob.await()
            }
            archiveDownloadReporter.complete(recordId, savedPath)
            _messages.tryEmit(
                UiText.Resource(Res.string.preview_archive_entry_saved, request.displayName)
            )
        } catch (failure: CancellationException) {
            // vc183 ITEM 1: pass the cause through — a registry stop lands
            // CANCELLED, an internal byte-source timeout lands FAILED.
            archiveDownloadReporter.ownerStopped(recordId, failure)
            if (!currentCoroutineContext().isActive) {
                // Real teardown of the queue processor itself: keep propagating.
                // (A per-record stop from Transfers leaves this context active and
                // falls through, so the queue continues with the next request.)
                throw failure
            }
        } catch (failure: ArchiveException) {
            archiveDownloadReporter.fail(recordId, failure.message)
            _messages.tryEmit(UiText.Plain(failure.message ?: "Could not extract this file."))
        } catch (failure: Exception) {
            archiveDownloadReporter.fail(recordId, null)
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
        } catch (failure: Error) {
            // vc203: per-entry isolation for Errors too (see
            // loadArchivePreview) — a decoder OutOfMemoryError fails
            // THIS download with a message, never the queue processor.
            archiveDownloadReporter.fail(recordId, null)
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
        } finally {
            // vc189 Note 28: if the record never got flipped to RUNNING
            // (the start write itself failed), it is still QUEUED here and
            // is abandoned; in every normal outcome the row is already
            // terminal and this conditional write is a no-op.
            archiveDownloadReporter.abandonQueued(recordId)
            clearArchiveBusy(owner)
        }
    }

    /**
     * Downloads the entry currently open in the in-zip viewer (vc182), through
     * the exact same [downloadArchiveEntry] path as a list-row download — so
     * the instant "saving" message and the Transfers record behave identically.
     * The download runs in viewModelScope, not in the preview load job, and
     * [dismissArchivePreview] only releases the busy slot for a preview load,
     * so dismissing the overlay mid-download lets the download complete.
     */
    fun downloadCurrentArchiveEntry() {
        val state = _uiState.value
        val fileId = state.archivePreviewFileId ?: return
        val entryIndex = state.archivePreview?.entryIndex ?: return
        val file = state.files.firstOrNull { it.id == fileId } ?: return
        downloadArchiveEntry(file, entryIndex)
    }

    /** Opens the Info sheet for the entry currently open in the in-zip viewer (vc182). */
    fun showArchiveEntryInfo() {
        val state = _uiState.value
        val fileId = state.archivePreviewFileId ?: return
        val entryIndex = state.archivePreview?.entryIndex ?: return
        val file = state.files.firstOrNull { it.id == fileId } ?: return
        val entry = state.archiveListings[fileId]?.getOrNull(entryIndex) ?: return
        _archiveInfoTarget.update {
            ArchiveEntryInfo(
                entry = entry,
                archiveName = file.name,
                archiveFormat = archiveFormats[fileId].orEmpty()
            )
        }
    }

    fun dismissArchiveEntryInfo() = _archiveInfoTarget.update { null }

    /** The ZIP viewer's remembered sort (its own pair in preferences, like the gallery's). */
    val archiveSort: StateFlow<Pair<FileSortField, SortDirection>> =
        settingsRepository.preferences
            .map { it.archiveSortField to it.archiveSortDirection }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                FileSortField.NAME to SortDirection.ASCENDING
            )

    fun setArchiveSort(field: FileSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(archiveSortField = field, archiveSortDirection = direction)
            }
        }
    }

    /**
     * Routes a tap on an archive file row: images open in the image viewer, audio
     * and video play, text reads in place — each after the same verified
     * extraction a download performs — and everything else downloads. In
     * selection mode the screen toggles selection instead and never calls this.
     */
    fun onArchiveEntryTap(file: DriveFile, entryIndex: Int) {
        val listing = _uiState.value.archiveListings[file.id]
        val entry = listing?.getOrNull(entryIndex)
        if (entry == null || entry.isDirectory) {
            downloadArchiveEntry(file, entryIndex)
            return
        }
        if (_uiState.value.archiveEntryBusyIndex != null &&
            archiveEntryTapAction(entry) != ArchiveEntryTapAction.DOWNLOAD
        ) {
            // Never a silent dead tap while an extraction runs.
            _messages.tryEmit(
                UiText.Plain(
                    "An extraction is running — this file opens when it finishes."
                )
            )
            return
        }
        when (archiveEntryTapAction(entry)) {
            ArchiveEntryTapAction.PREVIEW_IMAGE,
            ArchiveEntryTapAction.PLAY_AUDIO,
            ArchiveEntryTapAction.PLAY_VIDEO,
            ArchiveEntryTapAction.PREVIEW_TEXT,
            ArchiveEntryTapAction.PREVIEW_PDF,
            ArchiveEntryTapAction.PREVIEW_DOCUMENT -> previewArchiveEntry(file, entryIndex)
            ArchiveEntryTapAction.DOWNLOAD -> {
                // Unpreviewable kind: say so, and extract it — the tap is
                // never dead and never a silent download.
                _messages.tryEmit(
                    UiText.Plain(
                        "No preview for this file type — extracting " +
                            "${archiveEntryDisplayName(entry)}…"
                    )
                )
                downloadArchiveEntry(file, entryIndex)
            }
        }
    }

    /**
     * Extracts the entry at [entryIndex] to a verified temp file (never Downloads) and
     * publishes it as the in-archive preview. Since vc210 no entry is refused by size:
     * extraction is streamed, and each viewer's bounded mechanism bounds the cost.
     */
    fun previewArchiveEntry(file: DriveFile, entryIndex: Int) {
        if (_uiState.value.archiveEntryBusyIndex != null) return
        val listing = _uiState.value.archiveListings[file.id]
        if (listing == null) {
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_local_only))
            return
        }
        val entry = listing.getOrNull(entryIndex) ?: return
        if (entry.isDirectory) return
        val action = archiveEntryTapAction(entry)
        if (action == ArchiveEntryTapAction.DOWNLOAD) {
            downloadArchiveEntry(file, entryIndex)
            return
        }
        // vc210: no size refusal remains here. The pre-vc210 blocks that
        // refused text entries over 10 MiB, documents over 20 MiB and PDFs
        // over 50 MiB with "too large to preview here … Download it
        // instead" are gone: the archiveEntry*Previewable predicates are
        // type-only now (extraction is streamed to a temp file, and each
        // viewer's own bounded mechanism — page-at-a-time PDF rendering,
        // char-capped document extraction, the bounded text read below —
        // is what actually bounds the cost).
        // vc183: ONE unified sequence for every previewable type (video
        // included), in display order — a direct list tap on a video is a
        // deliberate open, so it extracts and plays immediately (with the
        // vc181 preflight inside loadArchivePreview), but it publishes its
        // position in the unified sequence so swipe and the player's
        // prev/next can cross to neighbouring images/text/etc. and back.
        // A CBZ reads as a comic: image pages only, in natural path order —
        // not the archive list's sort. Any other tap inside a CBZ (a text file,
        // say) keeps the plain ZIP pager behaviour.
        val pagerIndices = if (archiveFormats[file.id] == "CBZ" &&
            action == ArchiveEntryTapAction.PREVIEW_IMAGE
        ) {
            comicPageSequence(listing)
        } else {
            archiveUnifiedPreviewIndices(
                listing,
                archiveSort.value.first,
                archiveSort.value.second
            )
        }
        loadArchivePreview(
            file = file,
            entryIndex = entryIndex,
            pagerIndices = pagerIndices,
            pagerPosition = archivePreviewPagerPosition(pagerIndices, entryIndex)
        )
    }

    /**
     * Publishes a video placeholder page at [pagerPosition] in [pagerIndices]
     * (vc183): the publish itself extracts nothing — no preflight, no temp
     * file. Used when a swipe or a prev/next step settles on a video. The
     * extraction follows on its own once the page has stayed settled
     * (vc184 A5, [scheduleArchiveVideoAutoplay]), or immediately on the
     * placeholder's Play tap ([playCurrentArchiveVideo]) — both run the one
     * extraction path. Any in-flight preview load is superseded
     * (cancelled); the previous preview's temp is deleted only after the
     * placeholder is published.
     */
    private fun publishArchiveVideoPlaceholder(
        file: DriveFile,
        entryIndex: Int,
        pagerIndices: List<Int>,
        pagerPosition: Int
    ) {
        val listing = _uiState.value.archiveListings[file.id] ?: return
        val entry = listing.getOrNull(entryIndex) ?: return
        archivePreviewJob?.cancel()
        archivePreviewJob = null
        // vc184 A4: settling on a video page settles the repair record too.
        archivePagerSettledPosition = pagerPosition
        val previous = _uiState.value.archivePreview
        _uiState.update {
            it.copy(
                archivePreview = ArchiveEntryPreview.VideoPlaceholder(
                    name = archiveEntryDisplayName(entry),
                    entryIndex = entryIndex,
                    sizeBytes = entry.sizeBytes
                ),
                archivePreviewEntries = pagerIndices,
                archivePreviewPosition = pagerPosition,
                archivePreviewFileId = file.id,
                archiveVideoQueue = pagerIndices,
                archiveVideoQueuePosition = pagerPosition,
                archivePreviewLoading = false,
                archivePreviewLoadingName = null
            )
        }
        // MF-1: release only the preview side's own busy claim — a running
        // download's busy mark (its own owner token) survives publishing a
        // placeholder over it.
        clearArchiveBusy(archivePreviewBusyOwner)
        if (previous != null && previous.entryIndex != entryIndex) {
            deleteArchivePreviewTemp(previous)
        }
        scheduleArchiveVideoAutoplay(entryIndex, pagerPosition)
    }

    /**
     * vc184 A5 — autoplay on settle: when the pager settles on a video, the
     * entry extracts and playback starts on its own (the published Video is
     * played by the player with playWhenReady, exactly as after a Play tap).
     * The placeholder stays up as the loading state while extraction runs.
     *
     * "Settles" is enforced by time + identity, through the SAME supersede
     * seam as every other in-zip load (A4): the pending autoplay is a plain
     * job that any superseding publish, load or dismissal cancels, and when
     * the settle delay elapses it re-checks that the published page is still
     * THIS placeholder at THIS position before delegating to
     * [playCurrentArchiveVideo] — the one production extraction path, with
     * its busy-slot refusal and free-space preflight intact. A video page
     * merely passed during a fast swipe is superseded within a frame or
     * two, far inside the delay, so it never starts extracting; swiping
     * away while extraction runs is the ordinary load supersede.
     */
    private fun scheduleArchiveVideoAutoplay(entryIndex: Int, pagerPosition: Int) {
        archiveVideoAutoplayJob?.cancel()
        archiveVideoAutoplayJob = viewModelScope.launch {
            delay(ARCHIVE_VIDEO_AUTOPLAY_SETTLE_MS)
            val state = _uiState.value
            val placeholder = state.archivePreview as? ArchiveEntryPreview.VideoPlaceholder
                ?: return@launch
            if (placeholder.entryIndex != entryIndex) return@launch
            if (state.archivePreviewPosition != pagerPosition) return@launch
            if (archivePagerSettledPosition != pagerPosition) return@launch
            playCurrentArchiveVideo()
        }
    }

    /** Cancels a pending settle autoplay; every superseding action calls this. */
    private fun cancelArchiveVideoAutoplay() {
        archiveVideoAutoplayJob?.cancel()
        archiveVideoAutoplayJob = null
    }

    /** Deliberate Play on a video placeholder page: extract + play that entry. */
    fun playCurrentArchiveVideo() {
        val state = _uiState.value
        val placeholder = state.archivePreview as? ArchiveEntryPreview.VideoPlaceholder ?: return
        if (archivePreviewJob?.isActive != true && state.archiveEntryBusyIndex != null) return
        val fileId = state.archivePreviewFileId ?: return
        val file = state.files.firstOrNull { it.id == fileId } ?: return
        loadArchivePreview(
            file = file,
            entryIndex = placeholder.entryIndex,
            pagerIndices = state.archivePreviewEntries,
            pagerPosition = state.archivePreviewPosition
        )
    }

    /**
     * Extracts [entryIndex] to a verified temp file and publishes it as the in-archive
     * preview at [pagerPosition] in [pagerIndices]. Shared by the initial tap-open and
     * by pager steps: a step keeps the current preview (and position) published until
     * the new entry has landed, then swaps and deletes the previous temp file. A new
     * load supersedes an in-flight preview load — fast swipes cancel the extraction
     * they leave behind (the archive service deletes its partial temp on failure,
     * cancellation included) and only the last page swiped to is published.
     *
     * vc183 superseded-load discipline: the job is created LAZY, registered as
     * [archivePreviewJob] BEFORE it starts, and every publish in it — success,
     * step-failure resync and error message alike — is guarded by
     * [archivePreviewLoadMayPublish] on job identity. A superseded load
     * publishes nothing (see PreviewUiState for the false-corruption story).
     */
    private fun loadArchivePreview(
        file: DriveFile,
        entryIndex: Int,
        pagerIndices: List<Int>,
        pagerPosition: Int,
        videoQueuePosition: Int? = null
    ) {
        val listing = _uiState.value.archiveListings[file.id] ?: return
        val entry = listing.getOrNull(entryIndex) ?: return
        val action = archiveEntryTapAction(entry)
        if (action == ArchiveEntryTapAction.DOWNLOAD) return
        // vc184 A4: a load started for a page IS a settle on that page (list
        // tap, pager step, placeholder Play, or the settled-page repair), so
        // the repair's settled record follows it even when the pager's own
        // emission for this position was already consumed.
        archivePagerSettledPosition = pagerPosition
        // vc184 A5: a real load supersedes any pending settle autoplay.
        cancelArchiveVideoAutoplay()
        val occurrence = archiveEntryOccurrence(listing, entryIndex)
        if (occurrence < 0) return
        val displayName = archiveEntryDisplayName(entry)
        archivePreviewJob?.cancel()
        val previous = _uiState.value.archivePreview
        // MF-1 gate owner for this load: the job below holds the extraction
        // gate for its whole extraction, so a queued download can never run
        // concurrently with it (the queue processor locks the same mutex).
        // A superseding load cancels this job first; its finally releases
        // the gate and the replacement's lock() then proceeds — preview vs
        // preview serialisation stays the existing job-cancellation one.
        val gateOwner = Any()
        // MF-1 (second pass): register this load's busy/loading state NOW,
        // before the job starts — not inside the job after lock acquisition.
        // A load that must wait on the gate behind a running download is
        // therefore visible while it waits (archivePreviewLoading, and the
        // busy index whenever the preview side owns it) instead of sitting
        // invisible and popping in unprompted when the download finishes.
        // The claim goes through the owner discipline: if a download owns
        // the busy index, the claim leaves it untouched (the load still gets
        // its loading state), and this load's teardown will only ever clear
        // a preview-owned mark.
        claimArchivePreviewBusy(entryIndex)
        _uiState.update {
            it.copy(
                archivePreviewLoading = true,
                archivePreviewLoadingName = displayName
            )
        }
        val job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            // If this job is cancelled while waiting for the gate, lock()
            // throws before the try is entered and nothing is held. The gate
            // is the job's FIRST step; the vc183 publish guard below is
            // complementary — the gate serialises against downloads, the
            // guard serialises publishes against superseding preview loads.
            archiveExtractionMutex.lock(gateOwner)
            try {
            val myJob = currentCoroutineContext()[Job]
            val isCurrentLoad = {
                archivePreviewLoadMayPublish(archivePreviewJob === myJob)
            }
            // Re-claim the busy mark now that the gate is held: while this
            // load waited, a download may have owned and then released the
            // index, so the extraction that is actually starting re-marks
            // its own entry (a no-op if the registration claim still holds).
            if (isCurrentLoad()) claimArchivePreviewBusy(entryIndex)
            try {
                // vc206 ROOT-CAUSE FIX (vc205 field note 6 — ANR on entry
                // open): everything from here to the preview build runs on
                // Dispatchers.IO, NEVER on this scope's main thread. Before
                // this, the extraction below ran inline in this
                // viewModelScope (main-thread) job: for a local 7z that is a
                // fully blocking solid-block decode (Commons Compress
                // decompresses-and-discards the whole block prefix before
                // the tapped entry, with no suspension point at all), and
                // for a remote 7z the byte channel bridges its suspending
                // reads with runBlocking — an adapter whose documented
                // precondition is a background IO thread. Either way the
                // main thread was occupied for the whole decode, so the
                // spinner froze, input timed out and Android raised the
                // ANR dialog. The publish itself stays below, on the main
                // thread, behind the same isCurrentLoad guard as before.
                // The local reader additionally gets this job's liveness
                // as its abort probe, polled between copy chunks, so a
                // superseded or dismissed load stops promptly once entry
                // data is flowing. (The one phase no probe can reach is
                // the library's own prefix skip inside
                // SevenZFile.getInputStream — Commons Compress offers no
                // hook into it; it is bounded by the block prefix, runs
                // on the IO thread, and its output is discarded by the
                // supersede guard / temp cleanup if the load was
                // abandoned meanwhile. The UI never waits on it.)
                val preview = withContext(Dispatchers.IO) {
                if (action == ArchiveEntryTapAction.PLAY_VIDEO) {
                    val tempDir = java.io.File(
                        System.getProperty("java.io.tmpdir") ?: "."
                    )
                    val freeBytes = tempDir.usableSpace
                    if (!archiveVideoFitsInFreeSpace(entry.sizeBytes, freeBytes)) {
                        throw ArchiveException(
                            ArchiveErrorKind.INSUFFICIENT_SPACE,
                            "There is not enough free space to play this video here. " +
                                "It needs about " +
                                com.drdisagree.teledrive.presentation.common.Formatters
                                    .bytes(entry.sizeBytes) +
                                " but only " +
                                com.drdisagree.teledrive.presentation.common.Formatters
                                    .bytes(freeBytes) +
                                " is free. Download it instead."
                        )
                    }
                }
                val local = localArchives[file.id]
                val temp = if (local != null) {
                    localArchiveService.extractEntryToTempFile(
                        local.path,
                        local.format,
                        entryIndex,
                        entry.name,
                        shouldAbort = { myJob?.isActive != true }
                    )
                } else if (archiveFormats[file.id] == "7Z") {
                    // vc189 (Note 2): a remote 7z extracts by listing index —
                    // the 7z backend has no name+occurrence route.
                    remoteArchiveService.extractEntryToTempFileByIndex(file, entryIndex)
                } else {
                    remoteArchiveService.extractEntryToTempFile(file, entry.name, occurrence)
                }
                // A superseded load that finished anyway (a non-suspending
                // local extraction can outrun cancellation) publishes
                // nothing and deletes its own temp.
                if (!isCurrentLoad()) {
                    temp.delete()
                    return@withContext null
                }
                // vc241: one shared kind dispatch for this route and the
                // local-archive browser (ArchiveEntryPreviewBuilder.kt).
                val built = buildArchiveEntryPreview(action, entry, entryIndex, temp)
                if (!isCurrentLoad()) {
                    deleteArchiveEntryPreviewTemp(built)
                    return@withContext null
                }
                built
                }
                // vc206: back on the main thread — the publish guard is
                // re-checked here, on the thread that owns
                // archivePreviewJob, before anything is published. A load
                // superseded while its extraction ran on IO publishes
                // nothing and deletes its own temp, exactly as before.
                if (preview == null) return@launch
                if (!isCurrentLoad()) {
                    deleteArchiveEntryPreviewTemp(preview)
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        archivePreview = preview,
                        archivePreviewEntries = pagerIndices,
                        archivePreviewPosition = pagerPosition,
                        archivePreviewFileId = file.id,
                        archiveVideoQueue = pagerIndices,
                        archiveVideoQueuePosition = pagerPosition
                    )
                }
                if (previous != null && previous.entryIndex != entryIndex) {
                    deleteArchivePreviewTemp(previous)
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: DocumentPreviewException) {
                if (isCurrentLoad()) {
                    _uiState.update { it.withArchivePreviewStepFailure() }
                    _messages.tryEmit(UiText.Plain(failure.message ?: "Could not read this file."))
                }
            } catch (failure: ArchiveException) {
                // Same error semantics as individual open, and only from the
                // current load: a superseded load's failure (e.g. a transient
                // read failure racing its cancellation) publishes nothing.
                if (isCurrentLoad()) {
                    _uiState.update { it.withArchivePreviewStepFailure() }
                    _messages.tryEmit(UiText.Plain(failure.message ?: "Could not extract this file."))
                }
            } catch (failure: Exception) {
                if (isCurrentLoad()) {
                    _uiState.update { it.withArchivePreviewStepFailure() }
                    _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
                }
            } catch (failure: Error) {
                // vc203: the last line of defence for entry open — an
                // Error (OutOfMemoryError from a decoder allocation or a
                // large entry's preview build, StackOverflowError from a
                // pathological document) is not an Exception and escaped
                // every catch above, killing the process (the vc202 7z
                // entry-open force-close). It now lands exactly like an
                // extraction failure: this entry shows an error, the
                // archive stays open, the app lives. (CancellationException
                // is an Exception and is rethrown by the first catch, so
                // nothing cancellable is swallowed here.)
                if (isCurrentLoad()) {
                    _uiState.update { it.withArchivePreviewStepFailure() }
                    _messages.tryEmit(UiText.Resource(Res.string.preview_archive_failed))
                }
            } finally {
                if (archivePreviewJob === currentCoroutineContext()[Job]) {
                    // MF-1: clear the busy index only through the
                    // owner-checked path (this load's claim is the preview
                    // token; a download's mark is never cleared here), and
                    // always drop the preview loading state.
                    clearArchiveBusy(archivePreviewBusyOwner)
                    _uiState.update {
                        it.copy(
                            archivePreviewLoading = false,
                            archivePreviewLoadingName = null
                        )
                    }
                }
            }
            } finally {
                archiveExtractionMutex.unlock(gateOwner)
            }
        }
        archivePreviewJob = job
        // vc184 A4: every load that ends — landed, failed, superseded or
        // cancelled — re-checks the settled page. A load that was interrupted
        // mid-flight (superseded by a later switch, or cancelled by a swipe
        // back through the published page) used to be the settled page's ONLY
        // chance: the pager's settle emission that started it was already
        // consumed, so nothing ever re-asked for that page and it stayed on
        // its loading/blank state forever. The repair restarts the settled
        // page's load whenever no load is running and the settled page is
        // not the published one. A genuinely FAILED load completes normally
        // (no CancellationException) and is NOT retried here — its step
        // failure already resynced the pager to the published page, whose
        // position is by then the settled one, so the repair no-ops.
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException) repairSettledArchivePage()
        }
        job.start()
    }

    /**
     * The settled-page guarantee (vc184 A4): if the user has settled on a
     * pager page that is not the published preview, and no preview load is
     * running, start that page's load now (a video page gets its placeholder,
     * exactly as a fresh step would). Called when an interrupted load
     * completes; the guards make it a no-op in every healthy state — preview
     * closed, settled == published, a newer load already running, or the
     * settled position outside the open sequence. The step itself keeps the
     * existing busy-slot refusal, so a download-owned busy mark still resyncs
     * instead of extracting.
     */
    private fun repairSettledArchivePage() {
        val state = _uiState.value
        if (state.archivePreview == null) return
        val settled = archivePagerSettledPosition
        if (settled < 0 || settled == state.archivePreviewPosition) return
        if (settled !in state.archivePreviewEntries.indices) return
        if (archivePreviewJob?.isActive == true) return
        viewModelScope.launch {
            // Re-check inside the launched step: state may have moved on
            // (a fresh step, a publish, a dismissal) since the completion
            // handler read it.
            val current = _uiState.value
            if (current.archivePreview == null) return@launch
            if (archivePagerSettledPosition != settled) return@launch
            if (settled == current.archivePreviewPosition) return@launch
            if (archivePreviewJob?.isActive == true) return@launch
            stepArchivePreview(settled - current.archivePreviewPosition)
        }
    }

    /**
     * The in-zip preview pager settled on [position]: steps the preview to that page,
     * extracting its entry on demand. Settling back on the page already shown while a
     * step is still extracting abandons that step, so its result cannot yank the pager
     * away afterwards. Positions are pager positions, not listing indices.
     */
    fun onArchivePreviewPageSelected(position: Int) {
        val state = _uiState.value
        if (state.archivePreview == null) return
        // vc184 A4: record where the user settled BEFORE any branch — the
        // settle-back branch below cancels the in-flight load, and the
        // settled-page repair needs to know the user's final position was
        // reported here even when this call starts no load itself.
        archivePagerSettledPosition = position
        if (position == state.archivePreviewPosition) {
            if (archivePreviewJob?.isActive == true) {
                archivePreviewJob?.cancel()
                archivePreviewJob = null
                // MF-1: settling back abandons the in-flight preview load,
                // so its preview-owned busy claim is released — but a busy
                // mark owned by a running download is left untouched.
                clearArchiveBusy(archivePreviewBusyOwner)
                _uiState.update {
                        it.copy(
                            archivePreviewLoading = false,
                            archivePreviewLoadingName = null
                        )
                    }
                // vc184 A5: if the abandoned load was the autoplay
                // extraction of the placeholder the user has settled BACK
                // onto, settling here is a fresh landing — re-arm the
                // settle autoplay so the video still starts on its own.
                val placeholder =
                    state.archivePreview as? ArchiveEntryPreview.VideoPlaceholder
                if (placeholder != null) {
                    scheduleArchiveVideoAutoplay(placeholder.entryIndex, position)
                }
            }
            return
        }
        stepArchivePreview(position - state.archivePreviewPosition)
    }

    /**
     * Steps the in-zip preview by [delta] pages (negative = previous), clamped to the
     * pager sequence with no wrap-around. A step is refused while a list-side archive
     * extraction (download / batch) owns the busy slot; an in-flight preview load is
     * superseded instead, so rapid swiping lands on the last page swiped to.
     */
    fun stepArchivePreview(delta: Int) {
        val state = _uiState.value
        if (state.archivePreview == null || delta == 0) return
        val target = archivePreviewPagerTarget(
            state.archivePreviewEntries.size,
            state.archivePreviewPosition,
            delta
        ) ?: return
        if (archivePreviewJob?.isActive != true && state.archiveEntryBusyIndex != null) {
            // Refused: a list-side extraction owns the busy slot. Signal the refusal
            // so the pager snaps back to the published page instead of staying
            // settled on the unpublished one, showing loading forever.
            _uiState.update { it.withArchivePreviewStepFailure() }
            return
        }
        val fileId = state.archivePreviewFileId ?: return
        val file = state.files.firstOrNull { it.id == fileId } ?: return
        // vc183/vc184 A5: settling/stepping onto a video page publishes its
        // placeholder first; the extraction starts once the page has stayed
        // settled (autoplay) or on the placeholder's Play tap — a page
        // merely passed during a swipe is superseded before either can run.
        // A direct list tap extracts immediately, as before.
        val listing = state.archiveListings[fileId]
        if (listing != null &&
            archivePagerPageIsVideo(listing, state.archivePreviewEntries, target)
        ) {
            publishArchiveVideoPlaceholder(
                file = file,
                entryIndex = state.archivePreviewEntries[target],
                pagerIndices = state.archivePreviewEntries,
                pagerPosition = target
            )
        } else {
            loadArchivePreview(
                file = file,
                entryIndex = state.archivePreviewEntries[target],
                pagerIndices = state.archivePreviewEntries,
                pagerPosition = target
            )
        }
    }

    /**
     * Steps the open in-zip video (or video placeholder) by [delta] pages in
     * the UNIFIED sequence (vc183) — the player's SkipPrevious/SkipNext
     * buttons now follow the same sequence as the swipe pager, so they can
     * step onto an image, text, PDF or another video (a video target lands
     * on its placeholder, never on an extraction). Before vc183 this stepped
     * a video-only queue, which is why video->image switching failed in the
     * field. Playback finishing does NOT auto-advance.
     */
    fun stepArchiveVideo(delta: Int) {
        val preview = _uiState.value.archivePreview
        if (preview !is ArchiveEntryPreview.Video &&
            preview !is ArchiveEntryPreview.VideoPlaceholder
        ) return
        stepArchivePreview(delta)
    }

    /** Deletes an in-archive preview's temp file (text previews hold no file). */
    private fun deleteArchivePreviewTemp(preview: ArchiveEntryPreview) {
        when (preview) {
            is ArchiveEntryPreview.Image -> java.io.File(preview.path).delete()
            is ArchiveEntryPreview.Audio -> java.io.File(preview.path).delete()
            is ArchiveEntryPreview.Pdf -> java.io.File(preview.path).delete()
            is ArchiveEntryPreview.Video -> java.io.File(preview.path).delete()
            is ArchiveEntryPreview.VideoPlaceholder -> Unit
            is ArchiveEntryPreview.Text -> Unit
        }
    }

    /** Closes the in-archive preview and deletes its temp file (text previews hold no file). */
    fun dismissArchivePreview() {
        val preview = _uiState.value.archivePreview
        archivePreviewJob?.cancel()
        archivePreviewJob = null
        archivePagerSettledPosition = -1
        cancelArchiveVideoAutoplay()
        _uiState.update {
            it.copy(
                archivePreview = null,
                archivePreviewEntries = emptyList(),
                archivePreviewPosition = -1,
                archivePreviewFileId = null,
                archiveVideoQueue = emptyList(),
                archiveVideoQueuePosition = -1,
                archivePreviewLoading = false,
                archivePreviewLoadingName = null
            )
        }
        // MF-1: only the preview side's own busy claim is released here, via
        // the owner-checked path. A list-side download running behind the
        // overlay keeps its busy state — including when a preview load was
        // in flight but merely WAITING on the extraction gate behind that
        // download (the old raw `if (previewLoadInFlight) null` write wiped
        // the download's mark in exactly that window).
        clearArchiveBusy(archivePreviewBusyOwner)
        preview?.let(::deleteArchivePreviewTemp)
    }

    /**
     * Downloads every entry in a multi-selection — directly selected files plus the full
     * contents of selected folders — one at a time through the same verified extraction
     * path as a single download (sequential on purpose: the ranged reads share one
     * Telegram source discipline and must not be parallelized). A failure is reported
     * per entry and does NOT stop the rest of the selection; the completion message
     * reports how many files were saved.
     */
    fun downloadArchiveSelection(
        file: DriveFile,
        entryIndices: Set<Int>,
        folderPaths: Set<String>
    ) {
        val listing = _uiState.value.archiveListings[file.id]
        if (listing == null) {
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_local_only))
            return
        }
        val plan = planArchiveSelectionDownloads(listing, entryIndices, folderPaths)
        if (plan.isEmpty()) {
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_folder_empty))
            return
        }
        // While another download is running this batch queues behind it instead of
        // being dropped (ported from PC 1.6.24 note 2); its start message fires
        // now, at acceptance (note 5). A 1-entry batch uses the single-entry
        // message, matching its completion-message behaviour.
        enqueueArchiveDownload(
            request = ArchiveDownloadRequest.Batch(
                file, listing, plan,
                enqueuedGeneration = archiveQueueControl.currentGeneration()
            ),
            startedMessage = if (plan.size == 1) {
                UiText.Resource(
                    Res.string.preview_archive_entry_saving,
                    archiveEntryDisplayName(listing[plan.first().entryIndex])
                )
            } else {
                UiText.Resource(Res.string.preview_archive_downloading_selected, plan.size)
            }
        )
    }

    /**
     * vc241: Extract all — every entry of the stored listing, structure
     * recreated under Downloads, through the same queued batch path (honest
     * done/total progress, per-entry failure isolation, Transfers records,
     * cancel) as Download selected. Works for remote and local listings
     * alike; an empty archive says so instead of queueing nothing silently.
     */
    fun extractAllArchiveEntries(file: DriveFile) {
        val listing = _uiState.value.archiveListings[file.id]
        if (listing == null) {
            _messages.tryEmit(UiText.Resource(Res.string.preview_archive_local_only))
            return
        }
        val plan = planArchiveExtractAll(listing)
        if (plan.isEmpty()) {
            _messages.tryEmit(UiText.Plain("This archive is empty — nothing to extract."))
            return
        }
        enqueueArchiveDownload(
            request = ArchiveDownloadRequest.Batch(
                file, listing, plan,
                enqueuedGeneration = archiveQueueControl.currentGeneration()
            ),
            startedMessage = UiText.Resource(
                Res.string.preview_archive_downloading_selected, plan.size
            )
        )
    }

    /**
     * vc241: Cancel beside the batch progress — the same bulk cancel
     * Transfers' Cancel all writes: queued archive downloads drop and a
     * running batch stops between entries (the entry in flight finishes or
     * is stopped from its Transfers row). Future taps enqueue under the new
     * generation and run normally.
     */
    fun cancelArchiveDownloads() {
        archiveQueueControl.cancelAll()
        _messages.tryEmit(
            UiText.Plain("Cancelling extraction — the current file will finish, the rest will not start.")
        )
    }

    /** Runs one queued Download-selected batch; see [downloadArchiveSelection]. */
    private suspend fun runArchiveBatchDownload(
        request: ArchiveDownloadRequest.Batch,
        owner: Any
    ) {
        val file = request.file
        val listing = request.listing
        val plan = request.plan
        var saved = 0
        // vc189 Note 28: the acceptance-time queued records for all steps.
        val queuedIds = try {
            request.recordIds.await()
        } catch (failure: CancellationException) {
            // Cancelled while waiting for the acceptance records: abandon
            // them through the deferred before propagating (the batch
            // try/finally below was never entered).
            abandonRequestRecords(request)
            throw failure
        }
        _uiState.update { it.copy(archiveBatchProgress = ArchiveBatchProgress(0, plan.size)) }
        var cancelled = false
        try {
            for ((stepIndex, step) in plan.withIndex()) {
                // Bulk gate (vc188 Note 4), consulted between steps, never
                // mid-extraction: Pause all parks the batch here until
                // Resume all; a bulk Cancel all that landed after this
                // batch was enqueued aborts the remaining steps — they
                // never start, their queued records are abandoned by the
                // finally below, and the completion message reports only
                // what was actually saved. A per-record stop of one step
                // touches neither the latch nor the generation, so the
                // batch continues past it exactly as before (see the step
                // catch below).
                if (!archiveQueueControl.awaitProceed(request.enqueuedGeneration)) {
                    cancelled = true
                    break
                }
                markArchiveBusy(owner, step.entryIndex)
                val stepEntry = listing[step.entryIndex]
                // MF-2: the record start inside the per-step try, like the
                // single path — a throwing Room write fails THIS step
                // through the catches below (recordId still null, tolerated
                // by every reporter call) and the batch/queue continues,
                // instead of escaping.
                var recordId: String? = null
                try {
                    // vc189 Note 28: flip this step's acceptance-time
                    // QUEUED record to RUNNING; begin-at-start only when
                    // the reporter left the step untracked at acceptance.
                    // A flip that does not land means the user stopped
                    // this step's row from Transfers while it queued: the
                    // step is skipped (not saved, no message), like a
                    // per-record stop of a running step.
                    recordId = queuedIds.getOrNull(stepIndex)
                    val mayRun = if (recordId != null) {
                        archiveDownloadReporter.start(recordId)
                    } else {
                        recordId = archiveDownloadReporter.begin(
                            archiveEntryDisplayName(stepEntry),
                            stepEntry.sizeBytes
                        )
                        true
                    }
                    if (mayRun) {

                    // The extraction runs as a CHILD job registered under this step's
                    // record, so a stop from Transfers cancels only this step's job
                    // while this batch coroutine stays alive to continue with the rest.
                    val savedPath = coroutineScope {
                        // vc206: IO dispatcher, same reason as the single
                        // download path above — never extract on the main
                        // thread this drain runs on.
                        val stepJob = async(Dispatchers.IO) {
                            val local = localArchives[file.id]
                            if (local != null) {
                                localArchiveService.extractEntry(
                                    file = file,
                                    localPath = local.path,
                                    format = local.format,
                                    entryIndex = step.entryIndex,
                                    entryName = step.entryName,
                                    subFolderPath = step.subFolderPath.ifBlank { null },
                                    onProgress = { done ->
                                        archiveDownloadReporter.progress(recordId, done)
                                    },
                                    shouldAbort = {
                                        coroutineContext[Job]?.isActive != true
                                    }
                                )
                            } else if (archiveFormats[file.id] == "7Z") {
                                // vc189 (Note 2): remote 7z downloads by listing index.
                                remoteArchiveService.extractEntryByIndex(
                                    file = file,
                                    entryIndex = step.entryIndex,
                                    subFolderPath = step.subFolderPath.ifBlank { null },
                                    onProgress = { done ->
                                        archiveDownloadReporter.progress(recordId, done)
                                    }
                                )
                            } else {
                                remoteArchiveService.extractEntry(
                                    file = file,
                                    entryName = step.entryName,
                                    occurrence = step.occurrence,
                                    subFolderPath = step.subFolderPath.ifBlank { null },
                                    onProgress = { done ->
                                        archiveDownloadReporter.progress(recordId, done)
                                    }
                                )
                            }
                        }
                        archiveDownloadReporter.attach(recordId, stepJob)
                        stepJob.await()
                    }
                    archiveDownloadReporter.complete(recordId, savedPath)
                    saved++
                    }
                } catch (failure: CancellationException) {
                    // vc183 ITEM 1: pass the cause through — a registry stop
                    // lands CANCELLED, an internal byte-source timeout lands
                    // FAILED. The batch loop's per-record discrimination
                    // depends on the reader's cancellation surfacing here.
                    archiveDownloadReporter.ownerStopped(recordId, failure)
                    if (currentCoroutineContext().isActive) {
                        // Per-record stop from Transfers: the repository already wrote
                        // CANCELLED or PAUSED for this record. No failure message, not
                        // counted as saved — the batch continues with the next step.
                    } else {
                        // Real teardown of the batch itself: keep propagating.
                        throw failure
                    }
                } catch (failure: ArchiveException) {
                    archiveDownloadReporter.fail(recordId, failure.message)
                    _messages.tryEmit(
                        UiText.Resource(
                            Res.string.preview_archive_entry_failed,
                            archiveEntryDisplayName(listing[step.entryIndex]),
                            failure.message ?: "unknown error"
                        )
                    )
                } catch (failure: Exception) {
                    archiveDownloadReporter.fail(recordId, null)
                    _messages.tryEmit(
                        UiText.Resource(
                            Res.string.preview_archive_entry_failed,
                            archiveEntryDisplayName(listing[step.entryIndex]),
                            "unknown error"
                        )
                    )
                } catch (failure: Error) {
                    // vc203: per-entry isolation for Errors too — this
                    // step fails, the batch continues, the app lives.
                    archiveDownloadReporter.fail(recordId, null)
                    _messages.tryEmit(
                        UiText.Resource(
                            Res.string.preview_archive_entry_failed,
                            archiveEntryDisplayName(listing[step.entryIndex]),
                            "unknown error"
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        archiveBatchProgress = ArchiveBatchProgress(
                            (it.archiveBatchProgress?.done ?: 0) + 1,
                            plan.size
                        )
                    )
                }
            }
        } finally {
            // vc189 Note 28: abandon every step record that is still
            // QUEUED — the steps that never started (bulk abort, teardown,
            // a failed start write). Started steps' rows are RUNNING or
            // terminal here, so the conditional writes leave them alone.
            // Routed through abandonRequestRecords so it also covers a
            // batch cancelled before its ids were awaited above.
            abandonRequestRecords(request)
            clearArchiveBusy(owner)
            _uiState.update { it.copy(archiveBatchProgress = null) }
        }
        when {
            // vc241 fixer (same class as the local browser): a cancelled
            // batch reports cancelled + saved of total, never a plain
            // success/none-saved message that hides the cancel.
            cancelled -> _messages.tryEmit(
                UiText.Plain("Extraction cancelled. $saved of ${plan.size} saved.")
            )
            saved == 0 -> _messages.tryEmit(
                UiText.Resource(Res.string.preview_archive_none_saved)
            )
            plan.size == 1 -> _messages.tryEmit(
                UiText.Resource(
                    Res.string.preview_archive_entry_saved,
                    archiveEntryDisplayName(listing[plan.first().entryIndex])
                )
            )
            else -> _messages.tryEmit(
                UiText.Resource(Res.string.preview_archive_entries_saved, saved)
            )
        }
    }

    fun upload(file: DriveFile) {
        viewModelScope.launch {
            when (val result = transferRepository.enqueueUpload(file.id)) {
                is AppResult.Success -> _messages.tryEmit(UiText.Resource(Res.string.message_upload_queued))
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    // vc277 (Notes 82/2): picker folders follow the remembered Files sort.
    suspend fun childFolders(parentId: String?): List<DriveFolder> {
        val prefs = settingsRepository.preferences.first()
        return fileRepository.observeFolders(
            parentId = parentId,
            showHidden = true,
            showArchived = true,
            sortField = prefs.sortField,
            sortDirection = prefs.sortDirection
        ).first()
    }

    suspend fun createFolderIn(parentId: String?, name: String): DriveFolder? =
        (fileRepository.createFolder(parentId, name) as? AppResult.Success)?.value

    fun copyTo(file: DriveFile, targetFolderId: String?) {
        viewModelScope.launch {
            when (val result = fileRepository.copyFiles(listOf(file.id), targetFolderId)) {
                is AppResult.Success ->
                    _messages.tryEmit(UiText.Resource(Res.string.files_copied_all, result.value))
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun moveTo(file: DriveFile, targetFolderId: String?, currentIndex: Int) {
        if (file.folderId == targetFolderId) return
        viewModelScope.launch {
            when (val result = fileRepository.moveFiles(listOf(file.id), targetFolderId)) {
                is AppResult.Success -> {
                    val moveResult = previewAfterMove(
                        currentFiles = _uiState.value.files,
                        movedFile = file,
                        currentIndex = currentIndex
                    )
                    if (moveResult.closeViewer) {
                        // No media remains in this viewer sequence; return to its caller.
                        _uiState.update {
                            it.copy(
                                files = emptyList(),
                                initialIndex = 0,
                                closed = true
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                files = moveResult.files,
                                initialIndex = moveResult.initialIndex,
                                ready = true,
                                closed = false
                            )
                        }
                    }
                    _messages.tryEmit(
                        UiText.Resource(Res.string.message_moved_count, result.value)
                    )
                }
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    private val _deleteConsentRequests =
        MutableSharedFlow<DeleteConsentRequest>(extraBufferCapacity = 1)
    val deleteConsentRequests = _deleteConsentRequests.asSharedFlow()
    private var pendingLocalCopyId: String? = null

    fun freeUpSpace(file: DriveFile) {
        removeLocalCopy(file.id)
    }

    fun retryLocalCopyRemoval() {
        pendingLocalCopyId?.let(::removeLocalCopy)
    }

    private suspend fun refreshFile(fileId: String) {
        val updated = fileRepository.getFiles(listOf(fileId)).firstOrNull() ?: return
        _uiState.update { state ->
            state.copy(files = state.files.map { if (it.id == fileId) updated else it })
        }
    }

    private fun removeLocalCopy(fileId: String) {
        viewModelScope.launch {
            when (val result = fileRepository.deleteLocalCopy(listOf(fileId))) {
                is AppResult.Success -> {
                    val consent = result.value.consentRequest
                    if (consent != null) {
                        pendingLocalCopyId = fileId
                        _deleteConsentRequests.tryEmit(consent)
                    } else {
                        pendingLocalCopyId = null
                        _messages.tryEmit(
                            if (result.value.deletedCount > 0) {
                                UiText.Resource(Res.string.preview_local_copy_removed)
                            } else {
                                UiText.Resource(Res.string.preview_nothing_to_remove)
                            }
                        )
                    }
                    refreshFile(fileId)
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun setFavorite(file: DriveFile, favorite: Boolean) {
        viewModelScope.launch {
            fileRepository.setFilesFavorite(listOf(file.id), favorite)
            refreshFile(file.id)
            _messages.tryEmit(
                if (favorite) UiText.Resource(Res.string.preview_added_favorites) else UiText.Resource(
                    Res.string.preview_removed_favorites
                )
            )
        }
    }

    fun setHidden(file: DriveFile, hidden: Boolean) {
        viewModelScope.launch {
            fileRepository.setFilesHidden(listOf(file.id), hidden)
            refreshFile(file.id)
            _messages.tryEmit(
                if (hidden) UiText.Resource(Res.string.preview_hidden) else UiText.Resource(
                    Res.string.preview_unhidden
                )
            )
        }
    }

    fun setArchived(file: DriveFile, archived: Boolean) {
        viewModelScope.launch {
            fileRepository.setFilesArchived(listOf(file.id), archived)
            refreshFile(file.id)
            _messages.tryEmit(
                if (archived) UiText.Resource(Res.string.preview_archived) else UiText.Resource(
                    Res.string.preview_unarchived
                )
            )
        }
    }

    fun rename(file: DriveFile, newName: String) {
        viewModelScope.launch {
            when (val result = fileRepository.renameFile(file.id, newName)) {
                is AppResult.Success -> {
                    refreshFile(file.id)
                    _messages.tryEmit(UiText.Resource(Res.string.message_renamed))
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun moveToTrash(file: DriveFile) {
        viewModelScope.launch {
            // vc253: a failed trash must not claim success or crash.
            val result = try {
                trashRepository.moveFilesToTrash(listOf(file.id))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(UiText.Plain(e.message ?: "Could not move to trash"))
                return@launch
            }
            if (result is AppResult.Failure) {
                _messages.tryEmit(result.error.toUiText())
                return@launch
            }
            _messages.tryEmit(UiText.Resource(Res.string.message_moved_to_trash))
            val remaining = _uiState.value.files.filterNot { it.id == file.id }
            if (remaining.isEmpty()) {
                _uiState.update { it.copy(closed = true) }
            } else {
                _uiState.update { it.copy(files = remaining) }
            }
        }
    }

    val textScale: StateFlow<Float> = settingsRepository.preferences
        .map { it.textPreviewScale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1f)

    fun setTextScale(scale: Float) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(textPreviewScale = scale) }
        }
    }

    /** The ZIP list's persisted thumbnail size step (vc184 P7, shared setting). */
    val archiveThumbnailSize: StateFlow<com.drdisagree.teledrive.domain.model.ThumbnailSize> =
        settingsRepository.preferences
            .map { it.archiveThumbnailSize }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                com.drdisagree.teledrive.domain.model.ThumbnailSize.MEDIUM
            )

    fun setArchiveThumbnailSize(size: com.drdisagree.teledrive.domain.model.ThumbnailSize) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(archiveThumbnailSize = size) }
        }
    }

    private val linkCache = mutableMapOf<String, LinkMetadata?>()

    suspend fun linkPreview(url: String): LinkMetadata? =
        linkCache.getOrPut(url) { fileRepository.linkPreview(url) }

    fun showInfo(file: DriveFile) {
        viewModelScope.launch {
            val resolved = fileRepository.getFile(file.id) ?: file
            _infoFolderPath.update {
                DriveFilePath.folderPath(
                    resolved.folderId,
                    fileRepository.observeAllFolders().first().associateBy { it.id }
                )
            }
            _infoTarget.update { resolved }
        }
    }

    fun dismissInfo() {
        _infoTarget.update { null }
        _infoFolderPath.update { null }
    }
}

/**
 * How long a video page must remain the settled, published page before its
 * autoplay extraction starts (vc184 A5). A page passed during a fling is
 * superseded within a frame or two; 450 ms of stillness is a landing, not a
 * pass — and it is short enough that a deliberate landing starts promptly.
 */
private const val ARCHIVE_VIDEO_AUTOPLAY_SETTLE_MS = 450L

/** vc189 Note 6: SavedStateHandle keys for the viewer's settled-page record. */
private const val KEY_VIEWER_SETTLED_PAGE = "viewer-settled-page"
private const val KEY_VIEWER_SETTLED_FILE_ID = "viewer-settled-file-id"
