package com.drdisagree.teledrive.presentation.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.archive.ArchiveException
import com.drdisagree.teledrive.core.archive.LocalArchiveFormat
import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.presentation.components.ArchiveEntryInfoSheet
import com.drdisagree.teledrive.presentation.components.FileLoadingOverlay
import com.drdisagree.teledrive.presentation.components.FileLoadingState
import com.drdisagree.teledrive.presentation.components.LoadingStage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * vc241: the archive browser for an archive opened straight from device
 * storage (LocalPreviewScreen — a completed Transfers archive row, an
 * extracted archive entry, any saved file with no DriveFile). Before this,
 * that route rendered "No preview" + Open-with for every archive: the rows
 * did not even exist. It now renders the SAME [ArchiveList] and
 * [ArchiveEntryPreviewOverlay] as the Files route — search, sort, folder
 * expand/collapse, drag selection, thumbnails, preview by kind, extract
 * single/selected/folder/all with honest counts and Cancel, share/info —
 * extracting from the local copy through [LocalArchiveService].
 */
@Composable
internal fun LocalArchiveBrowser(
    archive: PreviewContent.Archive,
    localPath: String,
    displayName: String,
    prefs: UserPreferences,
    onPrefsChange: ((UserPreferences) -> UserPreferences) -> Unit,
    dataSourceFactory: TelegramDataSourceFactory,
    onBack: () -> Unit,
    showSnackbarMessage: (String) -> Unit,
    // vc241: the host hides its own header while an entry preview is open
    // (the overlay carries its own), and routes its header back through
    // the browser's step-back instead of leaving the screen outright.
    onEntryOpenChange: (Boolean) -> Unit = {},
    onBackActionChange: ((() -> Unit)?) -> Unit = {}
) {
    val format = LocalArchiveFormat.fromArchiveLabel(archive.format)
    if (format == null) {
        // A format label this build cannot extract locally: honest
        // unsupported + Open with, never dead rows.
        LocalUnsupported(localPath, displayName, "No preview for this archive type.")
        return
    }
    val localArchiveService = koinInject<LocalArchiveService>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listing = archive.entries

    var preview by remember(localPath) { mutableStateOf<ArchiveEntryPreview?>(null) }
    var pagerIndices by remember(localPath) { mutableStateOf<List<Int>>(emptyList()) }
    var pagerPosition by remember(localPath) { mutableIntStateOf(-1) }
    var pagerResync by remember(localPath) { mutableIntStateOf(0) }
    var loadingName by remember(localPath) { mutableStateOf<String?>(null) }
    var busyEntryIndex by remember(localPath) { mutableStateOf<Int?>(null) }
    var batchProgress by remember(localPath) { mutableStateOf<ArchiveBatchProgress?>(null) }
    var queuedDownloads by remember(localPath) { mutableIntStateOf(0) }
    var infoTarget by remember(localPath) { mutableStateOf<ArchiveEntryInfo?>(null) }
    var archiveBackStep by remember(localPath) { mutableStateOf<(() -> Boolean)?>(null) }

    var previewJob by remember(localPath) { mutableStateOf<Job?>(null) }
    var autoplayJob by remember(localPath) { mutableStateOf<Job?>(null) }
    var downloadChain by remember(localPath) { mutableStateOf<Job?>(null) }
    var downloadGeneration by remember(localPath) { mutableIntStateOf(0) }

    val currentPreview by androidx.compose.runtime.rememberUpdatedState(preview)
    val currentPreviewJob by androidx.compose.runtime.rememberUpdatedState(previewJob)
    val currentAutoplayJob by androidx.compose.runtime.rememberUpdatedState(autoplayJob)
    DisposableEffect(localPath) {
        onDispose {
            currentPreviewJob?.cancel()
            currentAutoplayJob?.cancel()
            currentPreview?.let(::deleteArchiveEntryPreviewTemp)
        }
    }

    fun dismissPreview() {
        previewJob?.cancel()
        previewJob = null
        autoplayJob?.cancel()
        autoplayJob = null
        val closing = preview
        preview = null
        pagerIndices = emptyList()
        pagerPosition = -1
        loadingName = null
        if (busyEntryIndex != null && downloadChain?.isActive != true) {
            busyEntryIndex = null
        }
        closing?.let(::deleteArchiveEntryPreviewTemp)
    }

    fun loadPreview(entryIndex: Int, indices: List<Int>, position: Int) {
        val entry = listing.getOrNull(entryIndex) ?: return
        val action = archiveEntryTapAction(entry)
        if (action == ArchiveEntryTapAction.DOWNLOAD) return
        autoplayJob?.cancel()
        previewJob?.cancel()
        busyEntryIndex = entryIndex
        loadingName = archiveEntryDisplayName(entry)
        val previous = preview
        lateinit var job: Job
        job = scope.launch {
            try {
                val built = withContext(Dispatchers.IO) {
                    if (action == ArchiveEntryTapAction.PLAY_VIDEO) {
                        val freeBytes = File(
                            System.getProperty("java.io.tmpdir") ?: "."
                        ).usableSpace
                        if (!archiveVideoFitsInFreeSpace(entry.sizeBytes, freeBytes)) {
                            throw ArchiveException(
                                com.drdisagree.teledrive.core.archive.ArchiveErrorKind
                                    .INSUFFICIENT_SPACE,
                                "There is not enough free space to play this video here. " +
                                    "Extract it instead."
                            )
                        }
                    }
                    val temp = localArchiveService.extractEntryToTempFile(
                        localPath, format, entryIndex, entry.name,
                        shouldAbort = { job.isActive.not() }
                    )
                    if (!job.isActive) {
                        temp.delete()
                        return@withContext null
                    }
                    buildArchiveEntryPreview(action, entry, entryIndex, temp)
                }
                if (built == null || !job.isActive) {
                    built?.let(::deleteArchiveEntryPreviewTemp)
                    return@launch
                }
                preview = built
                pagerIndices = indices
                pagerPosition = position
                // The replaced preview's temp goes now — also on a
                // same-index reload, whose new temp is a different file.
                if (previous != null && previous !== built) {
                    deleteArchiveEntryPreviewTemp(previous)
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ArchiveException) {
                if (job.isActive) {
                    pagerResync++
                    showSnackbarMessage(
                        failure.message ?: "Could not extract this file."
                    )
                }
            } catch (failure: DocumentPreviewException) {
                if (job.isActive) {
                    pagerResync++
                    showSnackbarMessage(failure.message ?: "Could not read this file.")
                }
            } catch (failure: Throwable) {
                if (job.isActive) {
                    pagerResync++
                    showSnackbarMessage("Could not open this entry.")
                }
            } finally {
                if (previewJob === job) {
                    previewJob = null
                    loadingName = null
                    if (downloadChain?.isActive != true) busyEntryIndex = null
                }
            }
        }
        previewJob = job
    }

    fun publishVideoPlaceholder(entryIndex: Int, indices: List<Int>, position: Int) {
        val entry = listing.getOrNull(entryIndex) ?: return
        previewJob?.cancel()
        previewJob = null
        loadingName = null
        val previous = preview
        preview = ArchiveEntryPreview.VideoPlaceholder(
            name = archiveEntryDisplayName(entry),
            entryIndex = entryIndex,
            sizeBytes = entry.sizeBytes
        )
        pagerIndices = indices
        pagerPosition = position
        previous?.let(::deleteArchiveEntryPreviewTemp)
        // Autoplay on settle, same 450 ms discipline as the Files route: a
        // page merely passed during a fast swipe never starts extracting.
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            delay(450)
            val current = preview as? ArchiveEntryPreview.VideoPlaceholder
            if (current?.entryIndex == entryIndex && pagerPosition == position) {
                loadPreview(entryIndex, indices, position)
            }
        }
    }

    fun downloadPlan(plan: List<ArchiveDownloadStep>, singleName: String? = null) {
        if (plan.isEmpty()) {
            showSnackbarMessage("Nothing to extract — the selection is empty.")
            return
        }
        val generation = downloadGeneration
        val previous = downloadChain
        val wasQueued = previous?.isActive == true
        if (wasQueued) queuedDownloads++
        showSnackbarMessage(
            if (plan.size == 1) {
                "Extracting ${singleName ?: archiveEntryDisplayName(listing[plan.first().entryIndex])}…"
            } else {
                "Extracting ${plan.size} files…"
            }
        )
        lateinit var job: Job
        job = scope.launch {
            // vc241 fixer: saved/started live outside the try so the
            // cancellation path can report honestly. Cancel bumps the
            // generation AND cancels this job, and the reader's abort
            // probe throws CancellationException — the old catch gated
            // its message on generation equality, which cancel had
            // just broken, so no saved count was ever reported.
            var saved = 0
            var started = false
            try {
                previous?.join()
                if (generation != downloadGeneration) return@launch
                started = true
                if (plan.size > 1) batchProgress = ArchiveBatchProgress(0, plan.size)
                for ((stepIndex, step) in plan.withIndex()) {
                    if (generation != downloadGeneration) break
                    busyEntryIndex = step.entryIndex
                    try {
                        withContext(Dispatchers.IO) {
                            localArchiveService.extractEntryToDownloads(
                                localPath = localPath,
                                format = format,
                                entryIndex = step.entryIndex,
                                entryName = step.entryName,
                                subFolderPath = step.subFolderPath.ifBlank { null },
                                shouldAbort = {
                                    job.isActive.not() ||
                                        generation != downloadGeneration
                                }
                            )
                        }
                        saved++
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Throwable) {
                        // Per-entry isolation: one bad entry never stops
                        // the rest, and its reason is named.
                        showSnackbarMessage(
                            "Could not save ${archiveEntryDisplayName(listing[step.entryIndex])}: " +
                                (failure.message ?: "unknown error")
                        )
                    }
                    if (plan.size > 1) {
                        batchProgress = ArchiveBatchProgress(stepIndex + 1, plan.size)
                    }
                }
                when {
                    generation != downloadGeneration ->
                        showSnackbarMessage(localExtractionCancelledMessage(saved, plan.size))
                    saved == 0 ->
                        showSnackbarMessage("None of the selected files could be saved.")
                    plan.size == 1 ->
                        showSnackbarMessage(
                            "Saved ${singleName ?: archiveEntryDisplayName(listing[plan.first().entryIndex])} to Downloads"
                        )
                    else -> showSnackbarMessage("Saved $saved files to Downloads")
                }
            } catch (failure: CancellationException) {
                // Only the plan that actually started reports its count;
                // a queued plan dropped by the same cancel stays silent
                // instead of overwriting with "0 of N".
                if (started) {
                    showSnackbarMessage(localExtractionCancelledMessage(saved, plan.size))
                }
                throw failure
            } finally {
                // Decrement what THIS plan added: by finally-time the
                // previous chain has finished, so re-checking its
                // isActive here never decremented and the queued count
                // stuck on screen.
                if (wasQueued) queuedDownloads--
                if (downloadChain === job) {
                    downloadChain = null
                    batchProgress = null
                    if (previewJob?.isActive != true) busyEntryIndex = null
                }
            }
        }
        downloadChain = job
    }

    fun openEntry(entryIndex: Int) {
        val entry = listing.getOrNull(entryIndex) ?: return
        if (entry.isDirectory) return
        val action = archiveEntryTapAction(entry)
        if (action == ArchiveEntryTapAction.DOWNLOAD) {
            // No in-app preview for this kind: extract it, and say so —
            // never a dead tap.
            showSnackbarMessage(
                "No preview for this file type — extracting ${archiveEntryDisplayName(entry)}…"
            )
            downloadPlan(
                planArchiveDownloads(listing, listOf(entryIndex)),
                singleName = archiveEntryDisplayName(entry)
            )
            return
        }
        val indices = if (archive.format == "CBZ" &&
            action == ArchiveEntryTapAction.PREVIEW_IMAGE
        ) {
            comicPageSequence(listing)
        } else {
            archiveUnifiedPreviewIndices(
                listing, prefs.archiveSortField, prefs.archiveSortDirection
            )
        }
        loadPreview(
            entryIndex, indices, archivePreviewPagerPosition(indices, entryIndex)
        )
    }

    val stepBack: () -> Unit = {
        when {
            preview != null || loadingName != null -> dismissPreview()
            archiveBackStep?.invoke() == true -> Unit
            else -> onBack()
        }
    }
    BackHandler { stepBack() }
    androidx.compose.runtime.LaunchedEffect(preview != null || loadingName != null) {
        onEntryOpenChange(preview != null || loadingName != null)
    }
    // stepBack captures current state; re-register it every recomposition
    // so the host header never calls a stale closure.
    androidx.compose.runtime.SideEffect { onBackActionChange(stepBack) }
    DisposableEffect(Unit) {
        onDispose {
            onBackActionChange(null)
            onEntryOpenChange(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ArchiveList(
            archive = archive,
            archiveFile = null,
            busyEntryIndex = busyEntryIndex,
            batchProgress = batchProgress,
            queuedDownloads = queuedDownloads,
            onEntryTap = { entryIndex ->
                if (busyEntryIndex == null) {
                    openEntry(entryIndex)
                } else {
                    // Never a silent dead tap while an extraction runs.
                    showSnackbarMessage(
                        "An extraction is running — this file opens when it finishes."
                    )
                }
            },
            onEntryDownload = { entryIndex ->
                downloadPlan(
                    planArchiveDownloads(listing, listOf(entryIndex)),
                    singleName = listing.getOrNull(entryIndex)
                        ?.let(::archiveEntryDisplayName)
                )
            },
            onDownloadSelected = { entries, folders ->
                downloadPlan(planArchiveSelectionDownloads(listing, entries, folders))
            },
            onExtractAll = {
                if (archive.truncated) {
                    showSnackbarMessage(
                        "This archive has more entries than can be listed here — " +
                            "extracting the ${listing.size} shown."
                    )
                }
                downloadPlan(planArchiveExtractAll(listing))
            },
            onCancelBatch = {
                // Reverse path: queued plans drop, the running extraction
                // aborts within one chunk, counts already saved stay saved.
                downloadGeneration++
                downloadChain?.cancel()
                batchProgress = null
                queuedDownloads = 0
                showSnackbarMessage("Cancelling extraction…")
            },
            localThumbnailSource = LocalArchiveThumbSource(localPath, format),
            listContentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp
            ),
            sortField = prefs.archiveSortField,
            sortDirection = prefs.archiveSortDirection,
            onSortChange = { field, direction ->
                onPrefsChange {
                    it.copy(archiveSortField = field, archiveSortDirection = direction)
                }
            },
            thumbnailSize = prefs.archiveThumbnailSize,
            onThumbnailSizeChange = { size ->
                onPrefsChange { it.copy(archiveThumbnailSize = size) }
            },
            registerBackStep = { handler -> archiveBackStep = handler },
            isActivePage = true,
            // vc260 slice C: this host's stage already sits below
            // status + header, so the list pill/scrollbar need no
            // extra top inset (the Files host passes status + bar).
            scrollChromeTopInset = 0.dp
        )

        if (preview == null && loadingName != null) {
            FileLoadingOverlay(
                state = FileLoadingState(
                    stage = LoadingStage.EXTRACTING,
                    name = loadingName,
                    cancellable = true
                ),
                modifier = Modifier.padding(top = PreviewTopBarHeight),
                onCancel = { dismissPreview() }
            )
        }

        preview?.let { current ->
            ArchiveEntryPreviewOverlay(
                preview = current,
                archiveLoading = loadingName != null,
                archiveLoadingName = loadingName,
                archiveFileId = "local-$localPath",
                pagerCount = pagerIndices.size.coerceAtLeast(1),
                pagerPosition = pagerPosition.coerceAtLeast(0),
                pagerResyncCount = pagerResync,
                onPageSelected = { position ->
                    if (position == pagerPosition) return@ArchiveEntryPreviewOverlay
                    val entryIndex = pagerIndices.getOrNull(position)
                        ?: return@ArchiveEntryPreviewOverlay
                    val entry = listing.getOrNull(entryIndex)
                        ?: return@ArchiveEntryPreviewOverlay
                    if (archiveEntryTapAction(entry) ==
                        ArchiveEntryTapAction.PLAY_VIDEO
                    ) {
                        publishVideoPlaceholder(entryIndex, pagerIndices, position)
                    } else {
                        loadPreview(entryIndex, pagerIndices, position)
                    }
                },
                onStepVideo = { delta ->
                    val target = pagerPosition + delta
                    val entryIndex = pagerIndices.getOrNull(target)
                        ?: return@ArchiveEntryPreviewOverlay
                    val entry = listing.getOrNull(entryIndex)
                        ?: return@ArchiveEntryPreviewOverlay
                    if (archiveEntryTapAction(entry) ==
                        ArchiveEntryTapAction.PLAY_VIDEO
                    ) {
                        publishVideoPlaceholder(entryIndex, pagerIndices, target)
                    } else {
                        loadPreview(entryIndex, pagerIndices, target)
                    }
                },
                onPlayVideo = {
                    val placeholder = preview as? ArchiveEntryPreview.VideoPlaceholder
                    if (placeholder != null) {
                        loadPreview(placeholder.entryIndex, pagerIndices, pagerPosition)
                    }
                },
                onDownload = {
                    val entryIndex = preview?.entryIndex
                    if (entryIndex != null) {
                        downloadPlan(
                            planArchiveDownloads(listing, listOf(entryIndex)),
                            singleName = listing.getOrNull(entryIndex)
                                ?.let(::archiveEntryDisplayName)
                        )
                    }
                },
                onInfo = {
                    val entryIndex = preview?.entryIndex
                    val entry = entryIndex?.let { listing.getOrNull(it) }
                    if (entry != null) {
                        infoTarget = ArchiveEntryInfo(
                            entry = entry,
                            archiveName = displayName,
                            archiveFormat = archive.format
                        )
                    }
                },
                onShare = {
                    preview?.let {
                        shareArchiveEntryPreview(
                            context = context,
                            preview = it,
                            chooserTitle = "Share",
                            onFailureMessage = showSnackbarMessage
                        )
                    }
                },
                storedTextScale = prefs.textPreviewScale,
                onTextScaleChange = { scale ->
                    onPrefsChange { it.copy(textPreviewScale = scale) }
                },
                playerTheme = prefs.playerTheme,
                playerPillEnabled = prefs.playerPillEnabled,
                playerIconColor = prefs.playerIconColor,
                playerBackingStrength = prefs.playerBackingStrength,
                playerCustomColors = prefs.playerCustomColors,
                playerTopRowButtons = prefs.playerTopRowButtons,
                playerPinchZoomEnabled = prefs.playerPinchZoomEnabled,
                playerPinchZoomKeepOpen = prefs.playerPinchZoomKeepOpen,
                doubleTapSeekSeconds = prefs.doubleTapSeekSeconds,
                onDoubleTapSeekSecondsChange = { seconds ->
                    onPrefsChange {
                        it.copy(doubleTapSeekSeconds = seconds.coerceAtLeast(1))
                    }
                },
                dataSourceFactory = dataSourceFactory,
                onDismiss = { dismissPreview() },
                playerStyle = prefs.playerStyle,
                videoPlayerStyle = prefs.videoPlayerStyle,
                queueItems = archiveQueueItems(listing.map { it.name }, pagerIndices),
                allowBackgroundPlayback = prefs.backgroundPlayback,
                onBackgroundPlaybackChange = { enabled ->
                    onPrefsChange { it.copy(backgroundPlayback = enabled) }
                },
                allowPictureInPicture = prefs.pictureInPicture,
                onPictureInPictureChange = { enabled ->
                    onPrefsChange { it.copy(pictureInPicture = enabled) }
                },
                floatingWindow = prefs.floatingWindow,
                onFloatingWindowChange = { enabled ->
                    onPrefsChange { it.copy(floatingWindow = enabled) }
                },
                lyricsVisible = prefs.showLyrics,
                onLyricsVisibleChange = { enabled ->
                    onPrefsChange { it.copy(showLyrics = enabled) }
                },
                lyricsSyncOffsetMs = prefs.lyricsSyncOffsetMs,
                onLyricsSyncOffsetChange = { offset ->
                    onPrefsChange { it.copy(lyricsSyncOffsetMs = offset) }
                },
                // vc267 HIGH-2: without these the overlay defaults
                // (autoplay on, Aa 100%, adapt on) won — the queue
                // Autoplay switch and Aa stepper were dead here and a
                // finished song always advanced past a global OFF.
                lyricsTextScale = prefs.lyricsTextScale,
                lyricsFontWeight = prefs.lyricsFontWeight,
                lyricsFontFamily = prefs.lyricsFontFamily,
                onLyricsTextScaleChange = { scale ->
                    onPrefsChange { it.copy(lyricsTextScale = scale) }
                },
                queueAutoplay = prefs.queueAutoplay,
                onQueueAutoplayChange = { enabled ->
                    onPrefsChange { it.copy(queueAutoplay = enabled) }
                },
                adaptColorsToArtwork = prefs.adaptColorsToArtwork,
                playbackShuffle = prefs.playbackShuffle,
                playbackRepeatAll = prefs.playbackRepeatAll,
                onPlaybackModesChange = { shuffle, repeatAll ->
                    onPrefsChange {
                        it.copy(
                            playbackShuffle = shuffle,
                            playbackRepeatAll = repeatAll
                        )
                    }
                }
            )
            // vc278 Note 72: image thumbnail strip in the archive
            // viewer, gated by the same filmstrip setting as the
            // main image viewer.
            if (archiveImageStripVisible(
                    settingEnabled = prefs.imageFilmstripEnabled,
                    previewIsImage = current is ArchiveEntryPreview.Image,
                    imageCount = archiveImageStripPositions(
                        pagerIndices, listing.map { it.name }
                    ).size
                )
            ) {
                ArchiveImageStrip(
                    listing = listing,
                    pagerIndices = pagerIndices,
                    pagerPosition = pagerPosition,
                    source = LocalArchiveThumbSource(localPath, format),
                    onSelectPosition = { position ->
                        val entryIndex = pagerIndices.getOrNull(position)
                        if (entryIndex != null && position != pagerPosition) {
                            loadPreview(entryIndex, pagerIndices, position)
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    infoTarget?.let { info ->
        ArchiveEntryInfoSheet(info = info, onDismiss = { infoTarget = null })
    }
}

/** Honest cancel report: what actually landed, of what was asked. */
internal fun localExtractionCancelledMessage(saved: Int, total: Int): String =
    "Extraction cancelled. $saved of $total saved."
