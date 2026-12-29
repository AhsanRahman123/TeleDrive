package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.common.plainTextViewerStyle
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.SelectableSeparator
import com.drdisagree.teledrive.presentation.common.LocalShowSnackbarMessage
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.presentation.common.scaledBy
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.FileLoading
import com.drdisagree.teledrive.presentation.components.FileLoadingState
import com.drdisagree.teledrive.presentation.transfers.MediaViewerPresence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.preview_no_preview
import com.drdisagree.teledrive.resources.preview_no_preview_for_type
import com.drdisagree.teledrive.resources.preview_open_with
import com.drdisagree.teledrive.resources.preview_open_with_failed
import com.drdisagree.teledrive.resources.preview_truncated_download_view
import org.jetbrains.compose.resources.stringResource
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import org.koin.compose.koinInject

/**
 * vc181: the in-app viewer for a saved local file that has no drive file row
 * (a completed Transfers archive row). Deliberately thin — no pager, no
 * overflow menu, no DB actions — it resolves the path through
 * [PreviewContentResolver.resolveLocalPath] and renders exactly the content
 * kinds that resolver can produce for a local file, reusing the Files
 * viewer's own components. vc241: an archive saved as the file itself IS
 * browsed here now (LocalArchiveBrowser — same list/overlay as Files);
 * only unknown types fall back to Unsupported with "Open with…".
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalPreviewScreen(
    localPath: String,
    displayName: String,
    onBack: () -> Unit
) {
    // vc188 Note 8: same viewer-presence claim as PreviewScreen — this screen
    // is a media viewer too, so the transfer widget hides while it is open.
    DisposableEffect(Unit) {
        val presenceToken = MediaViewerPresence.acquire()
        onDispose { MediaViewerPresence.release(presenceToken) }
    }
    val resolver = koinInject<PreviewContentResolver>()
    val dataSourceFactory = koinInject<TelegramDataSourceFactory>()
    // vc189 Note 7 addendum + Notes 4/24 reach: this route shares MediaPlayer/
    // PlayerControls/PlayerGestureArea wholesale (no own control composables),
    // so the Note 7 slimming, Note 23 portrait raise and Note 25 zones already
    // flow through. What did NOT reach it was the persisted playerTheme and
    // doubleTapSeekSeconds — it called MediaPlayer with the DARK/10s defaults.
    // Wire the same persisted preferences the main route consumes.
    val settingsRepository = koinInject<SettingsRepository>()
    // vc258: local-route lyrics session (this route previously passed
    // no lyrics state at all — no lyrics, no source option).
    val onlineLyricsLookup =
        koinInject<com.drdisagree.teledrive.core.media.OnlineLyricsLookup>()
    val lyricsChoiceStore =
        koinInject<com.drdisagree.teledrive.core.media.LyricsChoiceStore>()
    val mediaMetadataExtractor =
        koinInject<com.drdisagree.teledrive.core.media.MediaMetadataExtractor>()
    val localPrefs by settingsRepository.preferences
        .collectAsStateWithLifecycle(initialValue = UserPreferences())
    val localScope = rememberCoroutineScope()
    val localLyrics = remember {
        LocalLyricsController(
            scope = localScope,
            lookup = onlineLyricsLookup,
            choiceStore = lyricsChoiceStore,
            settingsRepository = settingsRepository,
            mediaMetadataExtractor = mediaMetadataExtractor
        )
    }
    val localLyricsState by localLyrics.lyricsState.collectAsStateWithLifecycle()
    val localLyricsPicker by localLyrics.pickerState.collectAsStateWithLifecycle()
    val localPerSongOffsetMs by localLyrics.perSongOffsetMs
        .collectAsStateWithLifecycle()
    // vc231: this route had no message surface at all — its "Link
    // copied" / "Open with…" failure confirmations were Toasts. It now
    // owns the same swipe-dismissable snackbar host as PreviewScreen.
    val snackbarHostState = remember { SnackbarHostState() }
    val showSnackbarMessage: (String) -> Unit = remember(snackbarHostState, localScope) {
        { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            localScope.launch {
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short
                )
            }
        }
    }
    val context = LocalContext.current
    val playerSession = remember {
        PlayerSession().apply {
            subtitleAppearance = SubtitleAppearanceStore.load(context)
            onPlaybackModesChanged = { shuffle, repeatAll ->
                localScope.launch {
                    settingsRepository.update {
                        it.copy(
                            playbackShuffle = shuffle,
                            playbackRepeatAll = repeatAll
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(localPrefs.playbackShuffle, localPrefs.playbackRepeatAll) {
        playerSession.seedPlaybackModes(
            localPrefs.playbackShuffle, localPrefs.playbackRepeatAll
        )
    }
    // vc241: Retry on a failed resolve re-runs it in place.
    var resolveGeneration by remember(localPath, displayName) {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    val content by remember(localPath, displayName, resolveGeneration) {
        resolver.resolveLocalPath(localPath, displayName)
    }.collectAsStateWithLifecycle(initialValue = PreviewContent.Loading(name = displayName))
    LaunchedEffect(content) {
        val current = content
        if (current is PreviewContent.LocalMedia && current.isAudio) {
            localLyrics.load(current.path, displayName)
        }
    }
    // vc241: archive entry preview open -> host header stands down (the
    // overlay has its own); header back steps inside the archive first.
    var archiveEntryOpen by remember(localPath) { mutableStateOf(false) }
    var archiveBackAction by remember(localPath) {
        mutableStateOf<(() -> Unit)?>(null)
    }
    // vc186 A3: same tap-to-toggle wiring as the other viewer routes. This
    // screen previously called MediaPlayer / ZoomableImage with their
    // default controlsVisible = true and a no-op change callback, so a tap
    // here could never hide the player controls either.
    var controlsVisible by remember { mutableStateOf(true) }
    // vc237: this route's document zoom — the same DocZoom transform the
    // Files and in-zip routes use, over the same persisted base text
    // size. Before this the local PlainText branch was a bare Text: no
    // selection, no links, no markdown, no zoom, and no large-text
    // chunking. The pinch holder serves only the large-text renderer
    // (DocZoom.kt honest limit), settling into the persisted scale.
    val localDocZoom = rememberDocZoomState(
        key = localPath,
        baseScale = localPrefs.textPreviewScale
    )
    // vc260 slice C: settled Pdf/PlainText go-to registration
    // into this screen's top bar (the archiveBackHandler pattern).
    // The stage below already sits under status + bar, so the
    // document top inset is 0 here; the bottom inset is nav +
    // zoom pill, as on the other routes.
    var localGoToActions by remember { mutableStateOf<DocGoToActions?>(null) }
    val localGoToRegistrar = remember {
        docGoToRegistrar({ localGoToActions }, { localGoToActions = it })
    }
    // vc265 document Find registration into this screen's top bar.
    var localFindController by remember {
        mutableStateOf<DocFindController?>(null)
    }
    val localFindRegistrar = remember {
        docFindRegistrar(
            { localFindController }, { localFindController = it }
        )
    }
    val localDocZoomGoToActions = remember(localDocZoom, localScope) {
        DocGoToActions(
            goToTop = { localDocZoom.goToTop(localScope) },
            goToBottom = { localDocZoom.goToBottom(localScope) }
        )
    }
    val localContent = content
    val localDocZoomBranch = localContent is PreviewContent.PlainText &&
        !isLargeText(localContent.text)
    DisposableEffect(localDocZoomBranch, localGoToRegistrar, localDocZoomGoToActions) {
        if (localDocZoomBranch) {
            localGoToRegistrar.register(localDocZoomGoToActions)
        }
        onDispose { localGoToRegistrar.unregister(localDocZoomGoToActions) }
    }
    val localTextPinch = rememberTextPinchModifiers(
        key = localPath,
        currentScale = { localPrefs.textPreviewScale },
        onSettle = { next ->
            localScope.launch {
                settingsRepository.update { it.copy(textPreviewScale = next) }
            }
        }
    )

    // vc189 Note 30: the header must hide and return WITH the player
    // controls, exactly like the main media route (PreviewScreen): there
    // the TopAppBar is an AnimatedVisibility overlay driven by the SAME
    // chromeVisible state the player controls consume — one state, one
    // auto-hide timer (MediaPlayer's), no separate header state. This
    // route previously rendered its header as a Scaffold topBar:
    // unconditional, outside controlsVisible, and it also inset the stage
    // below the bar. Now the header is the same kind of overlay here, the
    // stage is full-bleed like the main route, and non-media content
    // (which keeps the header, mirroring the main route's
    // `chromeVisible || !immersive`) gets top padding instead.
    val immersive = content is PreviewContent.LocalMedia || content is PreviewContent.Image
    val headerShown = (controlsVisible || !immersive) && !archiveEntryOpen
    // vc269: same image-chrome auto-hide as the main route (local
    // single image has no filmstrip; slider+toolbar still stacked).
    var chromeInteractionTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controlsVisible, content, archiveEntryOpen, chromeInteractionTick) {
        if (shouldAutoHideImageChrome(
                settledIsImage = content is PreviewContent.Image,
                chromeVisible = controlsVisible,
                dialogOpen = false,
                archivePreviewOpen = archiveEntryOpen
            )
        ) {
            delay(IMAGE_CHROME_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }
    val localView = LocalView.current
    val localActivity = LocalActivity.current
    LaunchedEffect(headerShown, localActivity) {
        val window = localActivity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, localView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (headerShown) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(localActivity) {
        onDispose {
            val window = localActivity?.window ?: return@onDispose
            WindowInsetsControllerCompat(window, localView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    CompositionLocalProvider(LocalShowSnackbarMessage provides showSnackbarMessage) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        val now = System.currentTimeMillis()
                        if (now - chromeInteractionTick > 500L) {
                            chromeInteractionTick = now
                        }
                    }
                }
            }
    ) {
        Box(
            modifier = if (immersive || archiveEntryOpen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 64.dp)
            }
        ) {
            when (val current = content) {
                is PreviewContent.Loading -> FileLoading(
                    state = FileLoadingState(
                        stage = current.stage,
                        name = current.name ?: displayName
                    )
                )
                is PreviewContent.DownloadProgress -> FileLoading(
                    state = FileLoadingState(
                        stage = current.stage.toLoadingStage(),
                        name = displayName,
                        transferredBytes = current.transferred,
                        totalBytes = current.total,
                        speedBytesPerSec = current.speedBytesPerSec,
                        elapsedMs = current.elapsedMs
                    )
                )

                is PreviewContent.Image -> ZoomableImage(
                    model = current.model,
                    contentDescription = displayName,
                    modifier = Modifier.fillMaxSize(),
                    controlsVisible = controlsVisible,
                    onTap = { controlsVisible = toggledControlsVisible(controlsVisible) }
                )

                // vc216: the Player-style branch reaches this route too —
                // a local audio file renders the chosen alternate player.
                // vc238 item 12: this route is a single file with no
                // queue, so no transport callbacks are wired — Previous
                // still always works through the engines' shared seam
                // (restart current), and Next stays glyph-dimmed.
                is PreviewContent.LocalMedia -> if (
                    current.isAudio && PlayerStyle.isAlternate(localPrefs.playerStyle)
                ) {
                    AltAudioPlayer(
                        style = localPrefs.playerStyle,
                        content = current,
                        title = displayName,
                        fileId = "local-$displayName",
                        dataSourceFactory = dataSourceFactory,
                        isActivePage = true,
                        allowBackgroundPlayback = localPrefs.backgroundPlayback,
                        onBackgroundPlaybackChange = { enabled ->
                            localScope.launch {
                                settingsRepository.update {
                                    it.copy(backgroundPlayback = enabled)
                                }
                            }
                        },
                        onBack = onBack,
                        playerTheme = localPrefs.playerTheme,
                        playerPillEnabled = localPrefs.playerPillEnabled,
                        playerBackingStrength = localPrefs.playerBackingStrength,
                        playerCustomColors = localPrefs.playerCustomColors,
                        doubleTapSeekSeconds = localPrefs.doubleTapSeekSeconds,
                        onDoubleTapSeekSecondsChange = { seconds ->
                            localScope.launch {
                                settingsRepository.update {
                                    it.copy(doubleTapSeekSeconds = seconds.coerceAtLeast(1))
                                }
                            }
                        },
                        onLyricsVisibleChange = { enabled ->
                            localScope.launch {
                                settingsRepository.update { it.copy(showLyrics = enabled) }
                            }
                        },
                        onLyricsSyncOffsetChange = { offset ->
                            localScope.launch {
                                settingsRepository.update {
                                    it.copy(lyricsSyncOffsetMs = offset)
                                }
                            }
                        },
                        lyricsVisible = localPrefs.showLyrics,
                        lyricsSyncOffsetMs = localPrefs.lyricsSyncOffsetMs + localPerSongOffsetMs,
                        lyricsGlobalOffsetMs = localPrefs.lyricsSyncOffsetMs,
                        lyricsState = localLyricsState,
                        lyricsSourceOptions = localLyricsPicker.sourceOptions,
                        onLyricsSourcePick = { label ->
                            localLyrics.actions.onPickSource(
                                label,
                                localLyricsPicker.queryTrack,
                                localLyricsPicker.queryArtist
                            )
                        },
                        lyricsPickerState = localLyricsPicker,
                        lyricsPickerActions = localLyrics.actions,
                        lyricsRomanizationLanguages =
                            localPrefs.lyricsRomanizationLanguages,
                        // vc267 HIGH-2: Aa / Autoplay / adapt-colours
                        // were the player defaults here — dead controls.
                        lyricsTextScale = localPrefs.lyricsTextScale,
                        lyricsFontWeight = localPrefs.lyricsFontWeight,
                        lyricsFontFamily = localPrefs.lyricsFontFamily,
                        onLyricsTextScaleChange = { scale ->
                            localScope.launch {
                                settingsRepository.update {
                                    it.copy(lyricsTextScale = scale)
                                }
                            }
                        },
                        queueAutoplay = localPrefs.queueAutoplay,
                        onQueueAutoplayChange = { enabled ->
                            localScope.launch {
                                settingsRepository.update {
                                    it.copy(queueAutoplay = enabled)
                                }
                            }
                        },
                        adaptColorsToArtwork = localPrefs.adaptColorsToArtwork,
                        session = playerSession
                    )
                } else MediaPlayer(
                    content = current,
                    title = displayName,
                    fileId = "local-$displayName",
                    dataSourceFactory = dataSourceFactory,
                    isActivePage = true,
                    controlsVisible = controlsVisible,
                    onControlsVisibilityChanged = { controlsVisible = it },
                    playerTheme = localPrefs.playerTheme,
                    playerPillEnabled = localPrefs.playerPillEnabled,
                    playerIconColor = localPrefs.playerIconColor,
                    playerBackingStrength = localPrefs.playerBackingStrength,
                    playerCustomColors = localPrefs.playerCustomColors,
                    playerTopRowButtons = localPrefs.playerTopRowButtons,
                    playerPinchZoomEnabled = localPrefs.playerPinchZoomEnabled,
                    playerPinchZoomKeepOpen = localPrefs.playerPinchZoomKeepOpen,
                    doubleTapSeekSeconds = localPrefs.doubleTapSeekSeconds,
                    onDoubleTapSeekSecondsChange = { seconds ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(doubleTapSeekSeconds = seconds.coerceAtLeast(1))
                            }
                        }
                    },
                    // vc200 Item 8: this route previously called
                    // MediaPlayer with the default allowBackgroundPlayback
                    // = false — the Settings toggle never reached it.
                    allowBackgroundPlayback = localPrefs.backgroundPlayback,
                    onBackgroundPlaybackChange = { enabled ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(backgroundPlayback = enabled)
                            }
                        }
                    },
                    // vc202 W7 (note 12): the same PiP preference, so the
                    // local player's More-sheet switch writes the one
                    // source of truth too.
                    allowPictureInPicture = localPrefs.pictureInPicture,
                    onPictureInPictureChange = { enabled ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(pictureInPicture = enabled)
                            }
                        }
                    },
                    // vc238: floating window switch, same persisted
                    // value Settings > Playback shows.
                    floatingWindow = localPrefs.floatingWindow,
                    onFloatingWindowChange = { enabled ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(floatingWindow = enabled)
                            }
                        }
                    },
                    // vc202 W2 note 3(d): the same persisted lyrics choice
                    // reaches this route too (it has no lyricsState, so
                    // this only keeps the player contract uniform).
                    lyricsVisible = localPrefs.showLyrics,
                    onLyricsVisibleChange = { enabled ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(showLyrics = enabled)
                            }
                        }
                    },
                    // vc203 (report 82 note 15): the same persisted
                    // lyrics sync offset reaches this route too.
                    lyricsSyncOffsetMs = localPrefs.lyricsSyncOffsetMs + localPerSongOffsetMs,
                    lyricsGlobalOffsetMs = localPrefs.lyricsSyncOffsetMs,
                    onLyricsSyncOffsetChange = { offsetMs ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(lyricsSyncOffsetMs = offsetMs)
                            }
                        }
                    },
                    lyricsState = localLyricsState,
                    lyricsSourceOptions = localLyricsPicker.sourceOptions,
                    onLyricsSourcePick = { label ->
                        localLyrics.actions.onPickSource(
                            label,
                            localLyricsPicker.queryTrack,
                            localLyricsPicker.queryArtist
                        )
                    },
                    lyricsPickerState = localLyricsPicker,
                    lyricsPickerActions = localLyrics.actions,
                    lyricsRomanizationLanguages =
                        localPrefs.lyricsRomanizationLanguages,
                    // vc267 HIGH-2: Aa / Autoplay were the player
                    // defaults here — dead controls. (Stock chrome has
                    // no adapt-colours surface; Alt carries that pref.)
                    lyricsTextScale = localPrefs.lyricsTextScale,
                    lyricsFontWeight = localPrefs.lyricsFontWeight,
                    lyricsFontFamily = localPrefs.lyricsFontFamily,
                    onLyricsTextScaleChange = { scale ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(lyricsTextScale = scale)
                            }
                        }
                    },
                    queueAutoplay = localPrefs.queueAutoplay,
                    onQueueAutoplayChange = { enabled ->
                        localScope.launch {
                            settingsRepository.update {
                                it.copy(queueAutoplay = enabled)
                            }
                        }
                    },
                    // vc235 Arc video theme; host file actions stay
                    // null on this route (no DriveFile record), back
                    // is this screen's own close action.
                    videoPlayerStyle = localPrefs.videoPlayerStyle,
                    onBack = onBack,
                    session = playerSession
                )

                // vc218 ITEM B: this stage already sits below the
                // header (statusBars inset + 64.dp top padding above,
                // which also consumes the status inset), so the PDF
                // viewer's Engine row needs no extra chrome clearance.
                is PreviewContent.Pdf -> PdfPreview(
                    path = current.path,
                    chromeTopPadding = 0.dp,
                    goToRegistrar = localGoToRegistrar,
                    findRegistrar = localFindRegistrar
                )

                // vc208: the local HTML view gets the same zoom pill as
                // every other route, stepping the same persisted
                // textPreviewScale (read from localPrefs, written through
                // settingsRepository like this screen's other preferences).
                is PreviewContent.Html -> Box(modifier = Modifier.fillMaxSize()) {
                    HtmlHostWithLoading(
                        html = current.text,
                        truncated = current.truncated,
                        textScale = localPrefs.textPreviewScale,
                        name = displayName,
                        findRegistrar = localFindRegistrar
                    )
                    TextZoomButtons(
                        scale = localPrefs.textPreviewScale,
                        onZoomIn = {
                            val next = textZoomIn(localPrefs.textPreviewScale)
                            localScope.launch {
                                settingsRepository.update { it.copy(textPreviewScale = next) }
                            }
                        },
                        onZoomOut = {
                            val next = textZoomOut(localPrefs.textPreviewScale)
                            localScope.launch {
                                settingsRepository.update { it.copy(textPreviewScale = next) }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(space.lg)
                    )
                }

                // vc237: the local document viewer reaches parity with
                // the Files route — browser-grade transform zoom (fixed
                // layout, no reflow), app-owned word selection with
                // handles + Copy pill glued through the zoom (vc238
                // item 15), tappable links, markdown rendering, and
                // the chunked large-text renderer for big files.
                is PreviewContent.PlainText -> Box(modifier = Modifier.fillMaxSize()) {
                    val isMarkdown = MimeTypes.isMarkdown(
                        MimeTypes.fromFileName(displayName),
                        displayName
                    )
                    if (isLargeText(current.text)) {
                        LargeTextPreview(
                            text = current.text,
                            isMarkdown = isMarkdown,
                            fileName = displayName,
                            truncated = current.truncated,
                            textScale = localPrefs.textPreviewScale,
                            pinch = localTextPinch,
                            contentPadding = PaddingValues(
                                start = space.lg, end = space.lg,
                                top = space.lg, bottom = 96.dp
                            ),
                            onOpenUrl = { url -> openLocalUrl(context, url) },
                            topInsetPx = 0f,
                            bottomInsetPx = docBottomInsetPx(),
                            goToRegistrar = localGoToRegistrar,
                            findRegistrar = localFindRegistrar
                        )
                    } else {
                        // Single-page route: this surface is the one
                        // chrome owner (viewerPageShowsChrome 0 of 1).
                        DocZoomSurface(
                            state = localDocZoom,
                            // Page margins only (slice C); clearance
                            // is the insets. No side arrows here.
                            contentPadding = PaddingValues(
                                start = space.lg, end = space.lg,
                                top = space.sm, bottom = space.lg
                            ),
                            topInsetPx = 0f,
                            bottomInsetPx = docBottomInsetPx(),
                            findRegistrar = localFindRegistrar
                        ) {
                            // vc238 item 15: app-owned selection;
                            // notice outside selection.
                            Column {
                                if (isMarkdown) {
                                    MarkdownText(
                                        text = current.text,
                                        textScale = localPrefs.textPreviewScale,
                                        onOpenUrl = { url -> openLocalUrl(context, url) }
                                    )
                                } else {
                                    SelectableSeparator("") {
                                        LinkedText(
                                            text = current.text,
                                            style = plainTextViewerStyle(
                                                displayName,
                                                localPrefs.textPreviewScale
                                            ),
                                            linkColor = MaterialTheme.colorScheme.primary,
                                            onOpenUrl = { url -> openLocalUrl(context, url) }
                                        )
                                    }
                                }
                                if (current.truncated) {
                                    Text(
                                        text = stringResource(Res.string.preview_truncated_download_view),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (isLargeText(current.text)) {
                        TextZoomButtons(
                            scale = localPrefs.textPreviewScale,
                            onZoomIn = {
                                val next = largeTextLadderTotal(localPrefs.textPreviewScale, true)
                                localScope.launch {
                                    settingsRepository.update { it.copy(textPreviewScale = next) }
                                }
                            },
                            onZoomOut = {
                                val next = largeTextLadderTotal(localPrefs.textPreviewScale, false)
                                localScope.launch {
                                    settingsRepository.update { it.copy(textPreviewScale = next) }
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(space.lg),
                            roundPercent = true,
                            onPercentTap = {
                                localScope.launch {
                                    settingsRepository.update {
                                        it.copy(textPreviewScale = 1f)
                                    }
                                }
                            }
                        )
                    } else {
                        DocZoomButtons(
                            state = localDocZoom,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(space.lg)
                        )
                    }
                }

                is PreviewContent.Unsupported -> LocalUnsupported(
                    localPath = current.localPath,
                    displayName = displayName,
                    reason = stringResource(current.reasonRes)
                )

                // vc241: browse the archive in place — rows preview by
                // kind and extract, exactly like the Files route.
                is PreviewContent.Archive -> LocalArchiveBrowser(
                    archive = current,
                    localPath = localPath,
                    displayName = displayName,
                    prefs = localPrefs,
                    onPrefsChange = { transform ->
                        localScope.launch { settingsRepository.update(transform) }
                    },
                    dataSourceFactory = dataSourceFactory,
                    onBack = onBack,
                    showSnackbarMessage = showSnackbarMessage,
                    onEntryOpenChange = { archiveEntryOpen = it },
                    onBackActionChange = { archiveBackAction = it }
                )

                // Neither can be produced by resolveLocalPath; render them
                // as Unsupported rather than crashing if that ever changes.
                is PreviewContent.StreamedMedia,
                is PreviewContent.RequiresDownload -> LocalUnsupported(
                    localPath = localPath,
                    displayName = displayName,
                    reason = stringResource(Res.string.preview_no_preview_for_type)
                )

                is PreviewContent.Failed -> ErrorState(
                    message = current.messageText ?: stringResource(current.messageRes),
                    onRetry = if (current.retryable) {
                        { resolveGeneration++ }
                    } else {
                        null
                    }
                )
            }
        }

        // vc189 Note 30: same overlay header + slide/fade as the main route
        // (PreviewScreen's AnimatedVisibility TopAppBar), driven by the
        // same controlsVisible state as the player controls below it.
        AnimatedVisibility(
            // vc235: Arc video renders its own header on this route
            // too, so the stock bar stands down for it only.
            visible = headerShown &&
                !arcVideoOwnsChrome(content, localPrefs.videoPlayerStyle),
            enter = slideInVertically { height -> -height } + fadeIn(),
            exit = slideOutVertically { height -> -height } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopAppBar(
                title = {
                    val localFind = localFindController
                    if (localFind != null && localFind.open) {
                        DocFindBar(localFind)
                    } else {
                        Text(
                            text = displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                },
                actions = {
                    // vc260 slice C: document go-to-top/bottom in
                    // the bar's empty action space (Pdf/PlainText
                    // only, registered by the settled content).
                    // vc265: Find button beside it on documents.
                    val localFind = localFindController
                    if (localFind == null || !localFind.open) {
                        localFind?.let { DocFindButton(it) }
                        localGoToActions?.let { DocGoToButtons(it) }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            // vc241: inside an archive, header back steps
                            // (close preview / clear search / collapse)
                            // before leaving the screen.
                            if (content is PreviewContent.Archive) {
                                archiveBackAction?.invoke() ?: onBack()
                            } else {
                                onBack()
                            }
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_back)
                        )
                    }
                }
            )
        }
        SwipeDismissSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                // vc269: clear slider+toolbar on the image page.
                .padding(
                    bottom = if (content is PreviewContent.Image && controlsVisible) {
                        imageSnackbarBottomPaddingDp(
                            filmstripShown = false,
                            isLandscape = false
                        ).dp
                    } else {
                        0.dp
                    }
                )
        )
    }
    }
}

@Composable
internal fun LocalUnsupported(
    localPath: String?,
    displayName: String,
    reason: String
) {
    val context = LocalContext.current
    val openWithTitle = stringResource(Res.string.preview_open_with)
    val openFailedMessage = stringResource(Res.string.preview_open_with_failed)
    val showSnackbarMessage = LocalShowSnackbarMessage.current
    EmptyState(
        icon = Icons.Outlined.Description,
        title = stringResource(Res.string.preview_no_preview),
        description = reason,
        actionLabel = if (localPath != null) openWithTitle else null,
        onAction = if (localPath != null) {
            {
                openFileWith(
                    context = context,
                    displayName = displayName,
                    localPath = localPath,
                    mimeType = MimeTypes.fromFileName(displayName),
                    chooserTitle = openWithTitle,
                    failureMessage = openFailedMessage,
                    onFailureMessage = { showSnackbarMessage?.invoke(it) }
                )
            }
        } else {
            null
        }
    )
}

/** vc237: open a document link from the local route (PreviewScreen's openUrl twin). */
private fun openLocalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        // No browser/handler installed: the tap simply does nothing,
        // matching a dead link rather than crashing the viewer.
    }
}
