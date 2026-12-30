package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.common.plainTextViewerStyle
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.presentation.components.SingleShareKind
import com.drdisagree.teledrive.presentation.components.planSingleShare
import com.drdisagree.teledrive.core.telegram.telegramMessageLink
import com.drdisagree.teledrive.core.files.TextArrowInsetPolicy
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.LinkMetadata
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.ThumbnailSize
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.SelectableSeparator
import com.drdisagree.teledrive.presentation.common.LocalShowSnackbarMessage
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import com.drdisagree.teledrive.presentation.components.LocalReducedMotion
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.common.normalizeUrl
import com.drdisagree.teledrive.presentation.common.scaledBy
import com.drdisagree.teledrive.presentation.common.soleUrlOf
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.components.ArchiveEntryInfoSheet
import com.drdisagree.teledrive.presentation.components.DOWNLOADED_CONTENT_DESCRIPTION
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.files.FolderPickerHost
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.KindPlaceholder
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.FileInfoSheet
import com.drdisagree.teledrive.presentation.components.FileLoading
import com.drdisagree.teledrive.presentation.components.FileLoadingOverlay
import com.drdisagree.teledrive.presentation.components.FileLoadingState
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.presentation.components.InlineLoading
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.archiveSwitchShowsLoading
import com.drdisagree.teledrive.presentation.components.htmlHostShowsLoading
import com.drdisagree.teledrive.presentation.components.neighbourPageShowsLoading
import com.drdisagree.teledrive.presentation.components.rememberLoadingVisible
import com.drdisagree.teledrive.presentation.components.SelectionBarRow
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.archiveSelectionProperties
import com.drdisagree.teledrive.presentation.components.SelectionCheckbox
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.FileTypePlaceholder
import com.drdisagree.teledrive.presentation.components.typeLabelFontSizeSp
import com.drdisagree.teledrive.presentation.components.typePlaceholderIconSizeDp
import com.drdisagree.teledrive.presentation.transfers.MediaViewerPresence
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.media.ThumbnailModel
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobStatus
import com.drdisagree.teledrive.core.archive.isActive
import com.drdisagree.teledrive.core.media.ArchiveBatchMode
import com.drdisagree.teledrive.core.media.ArchiveEntryThumbnailStore
import com.drdisagree.teledrive.core.media.ArchiveThumbnailEntryRef
import com.drdisagree.teledrive.core.media.ArchiveThumbState
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_pause
import com.drdisagree.teledrive.resources.common_resume
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_collapse
import com.drdisagree.teledrive.resources.common_copy_link
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_link_copied
import com.drdisagree.teledrive.resources.files_copy_here
import com.drdisagree.teledrive.resources.files_search
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.picker_selected_count
import com.drdisagree.teledrive.resources.preview_archive_download_selected
import com.drdisagree.teledrive.resources.preview_filmstrip_hide
import com.drdisagree.teledrive.resources.preview_filmstrip_show
import com.drdisagree.teledrive.resources.preview_archive_downloads_queued
import com.drdisagree.teledrive.resources.preview_archive_entry_saving
import com.drdisagree.teledrive.resources.files_copy_to
import com.drdisagree.teledrive.resources.files_move_here
import com.drdisagree.teledrive.resources.files_move_to
import com.drdisagree.teledrive.resources.common_expand
import com.drdisagree.teledrive.resources.common_free_space
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_rename_file
import com.drdisagree.teledrive.resources.common_upload
import com.drdisagree.teledrive.resources.file_count
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_unhide
import com.drdisagree.teledrive.resources.folder_count
import com.drdisagree.teledrive.resources.item_count
import com.drdisagree.teledrive.resources.note_edit_action
import com.drdisagree.teledrive.resources.search_open_folder
import com.drdisagree.teledrive.resources.preview_add_favorites
import com.drdisagree.teledrive.resources.player_play
import com.drdisagree.teledrive.resources.preview_archive
import com.drdisagree.teledrive.resources.preview_archive_format_title
import com.drdisagree.teledrive.resources.preview_archive_packed_summary
import com.drdisagree.teledrive.resources.preview_archive_packed_summary_saved
import com.drdisagree.teledrive.resources.preview_chevron
import com.drdisagree.teledrive.resources.preview_thumbnail_big
import com.drdisagree.teledrive.resources.preview_thumbnail_medium
import com.drdisagree.teledrive.resources.preview_thumbnail_size
import com.drdisagree.teledrive.resources.preview_thumbnail_small
import com.drdisagree.teledrive.resources.preview_confirm_trash_file_message
import com.drdisagree.teledrive.resources.preview_download_view
import com.drdisagree.teledrive.resources.preview_archive_empty
import com.drdisagree.teledrive.resources.preview_archive_extract_all
import com.drdisagree.teledrive.resources.preview_archive_local_hint
import com.drdisagree.teledrive.resources.preview_archive_no_matches
import com.drdisagree.teledrive.resources.preview_archive_remote_hint
import com.drdisagree.teledrive.resources.preview_file_info
import com.drdisagree.teledrive.resources.preview_next
import com.drdisagree.teledrive.resources.preview_previous
import com.drdisagree.teledrive.resources.preview_move_to_trash
import com.drdisagree.teledrive.resources.preview_no_preview
import com.drdisagree.teledrive.resources.preview_open_with
import com.drdisagree.teledrive.resources.preview_open_with_failed
import com.drdisagree.teledrive.resources.preview_remove_favorites
import com.drdisagree.teledrive.resources.preview_requires_download
import com.drdisagree.teledrive.resources.common_share
import com.drdisagree.teledrive.resources.preview_share_chooser_title
import com.drdisagree.teledrive.resources.preview_share_copy
import com.drdisagree.teledrive.resources.preview_truncated_download_view
import com.drdisagree.teledrive.resources.preview_unarchive
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    onBack: () -> Unit,
    onEditNote: (String, String) -> Unit,
    // vc191 S2 (Note 7): "Open containing folder" for the viewed file —
    // (folderId, fileId), routed by the NavHost to Route.Files(folderId,
    // fileId), the exact seam Search's existing action uses.
    onOpenContainingFolder: (String?, String) -> Unit,
    viewModel: PreviewViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val showLyrics by viewModel.showLyrics.collectAsStateWithLifecycle()
    val lyricsSyncOffsetMs by viewModel.lyricsSyncOffsetMs.collectAsStateWithLifecycle()
    // Bug-hunt H2: players highlight/tap-seek with the EFFECTIVE
    // offset (global + per-song); the global alone goes to the
    // More-sheet stepper so it never double-counts the per-song part.
    val lyricsEffectiveOffsetMs by viewModel.lyricsEffectiveOffsetMs
        .collectAsStateWithLifecycle()
    val lyricsTextScale by viewModel.lyricsTextScale.collectAsStateWithLifecycle()
    val lyricsFontWeight by viewModel.lyricsFontWeight.collectAsStateWithLifecycle()
    val lyricsFontFamily by viewModel.lyricsFontFamily.collectAsStateWithLifecycle()
    val playbackShuffle by viewModel.playbackShuffle.collectAsStateWithLifecycle()
    val playbackRepeatAll by viewModel.playbackRepeatAll.collectAsStateWithLifecycle()
    val queueAutoplay by viewModel.queueAutoplay.collectAsStateWithLifecycle()
    val adaptColorsToArtwork by viewModel.adaptColorsToArtwork.collectAsStateWithLifecycle()
    val lyricsSourceOptions by viewModel.lyricsSourceOptions.collectAsStateWithLifecycle()
    val lyricsPickerState by viewModel.lyricsPickerState.collectAsStateWithLifecycle()
    val lyricsRomanizationLanguages by viewModel.lyricsRomanizationLanguages.collectAsStateWithLifecycle()
    val infoTarget by viewModel.infoTarget.collectAsStateWithLifecycle()
    val infoFolderPath by viewModel.infoFolderPath.collectAsStateWithLifecycle()
    val archiveInfoTarget by viewModel.archiveInfoTarget.collectAsStateWithLifecycle()
    val backgroundPlayback by viewModel.backgroundPlayback.collectAsStateWithLifecycle()
    val pictureInPicture by viewModel.pictureInPicture.collectAsStateWithLifecycle()
    val floatingWindow by viewModel.floatingWindow.collectAsStateWithLifecycle()
    val preferredAudioLanguage by viewModel.preferredAudioLanguage.collectAsStateWithLifecycle()
    val preferredSubtitleLanguage by
    viewModel.preferredSubtitleLanguage.collectAsStateWithLifecycle()
    val storedTextScale by viewModel.textScale.collectAsStateWithLifecycle()
    val archiveThumbnailSize by viewModel.archiveThumbnailSize.collectAsStateWithLifecycle()
    val archiveSort by viewModel.archiveSort.collectAsStateWithLifecycle()
    val previewBackgroundMode by viewModel.previewBackgroundMode.collectAsStateWithLifecycle()
    val imageFilmstripEnabled by viewModel.imageFilmstripEnabled.collectAsStateWithLifecycle()
    val playerTheme by viewModel.playerTheme.collectAsStateWithLifecycle()
    val playerStyle by viewModel.playerStyle.collectAsStateWithLifecycle()
    val videoPlayerStyle by viewModel.videoPlayerStyle.collectAsStateWithLifecycle()
    val playerPillEnabled by viewModel.playerPillEnabled.collectAsStateWithLifecycle()
    val playerIconColor by viewModel.playerIconColor.collectAsStateWithLifecycle()
    val doubleTapSeekSeconds by viewModel.doubleTapSeekSeconds.collectAsStateWithLifecycle()
    val playerBackingStrength by viewModel.playerBackingStrength.collectAsStateWithLifecycle()
    val playerCustomColors by viewModel.playerCustomColors.collectAsStateWithLifecycle()
    val playerTopRowButtons by viewModel.playerTopRowButtons.collectAsStateWithLifecycle()
    val playerPinchZoomEnabled by viewModel.playerPinchZoomEnabled.collectAsStateWithLifecycle()
    val playerPinchZoomKeepOpen by viewModel.playerPinchZoomKeepOpen.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val shareChooserTitle = stringResource(Res.string.preview_share_chooser_title)
    val dataSourceFactory = koinInject<TelegramDataSourceFactory>()
    // vc265 video-switch fix: claimed here, before the queue is
    // ready, so expanding the floating window hides it at once
    // instead of overlaying the Opening frame, and a switch target
    // is claimed the moment the pager moves to it (below) — the
    // switched-away player is then superseded and released, never
    // parked into a floating window over the resolving target.
    // See BackgroundPlaybackController.noteFullPlayerClaimed.
    val backgroundController = koinInject<BackgroundPlaybackController>()
    val targetCategory by viewModel.targetCategory.collectAsStateWithLifecycle()
    var claimedFileId by remember { mutableStateOf<String?>(null) }
    val latestClaimedFileId by rememberUpdatedState(claimedFileId)
    SideEffect {
        // Bug-hunt H6: claim only for audio/video. Opening a
        // photo/PDF/text over a parked song/video keeps the
        // mini/floating surface visible as the return path.
        // Expanding the parked playback itself claims at once.
        if (claimedFileId == null &&
            viewerClaimAllowed(
                category = targetCategory,
                isParkedOwnFile =
                    backgroundController.parked?.fileId ==
                        viewModel.routeFileId
            )
        ) {
            claimedFileId = viewModel.routeFileId
            backgroundController.noteFullPlayerClaimed(viewModel.routeFileId)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            // Identity-checked in the controller: leaving while a
            // switch target resolves clears its claim (nothing
            // parked, no floating conjured over the listing);
            // leaving a playing player already parked + cleared
            // in MediaPlayer's dispose, so this is a no-op there.
            latestClaimedFileId?.let(backgroundController::noteFullPlayerGone)
        }
    }
    // vc189 Note 37 glue (S17): the same Koin-singleton archive store the
    // archive list uses for entry thumbnails — here it also resolves the
    // in-zip `.lrc` companion entry for the lyrics of a playing entry.
    val archiveThumbnailStore = koinInject<ArchiveEntryThumbnailStore>()

    var renameTarget by remember { mutableStateOf<DriveFile?>(null) }
    var deleteTarget by remember { mutableStateOf<DriveFile?>(null) }
    var copyTarget by remember { mutableStateOf<DriveFile?>(null) }
    var moveTarget by remember { mutableStateOf<DriveFile?>(null) }

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.retryLocalCopyRemoval()
    }

    // The archive list (when the current pager page shows one) registers its internal
    // step-back here: it consumes a back press for search / selection / folder steps
    // and returns false when it is already at the zip root with nothing active.
    var archiveBackHandler by remember { mutableStateOf<(() -> Boolean)?>(null) }

    // vc260 slice C: the settled Pdf/PlainText page registers its
    // go-to-top/bottom actions here (the archiveBackHandler
    // pattern, identity-checked unregister) and the top bar below
    // shows them in its empty action space. HTML/media/list pages
    // register nothing, so the buttons exist only on documents.
    var docGoToActions by remember { mutableStateOf<DocGoToActions?>(null) }
    val docGoToRegistrar = remember {
        docGoToRegistrar({ docGoToActions }, { docGoToActions = it })
    }
    // vc265 document Find: the settled document page registers
    // its controller here (same pattern); the top bar shows the
    // search button / inline find box only while one is registered.
    var docFindController by remember { mutableStateOf<DocFindController?>(null) }
    val docFindRegistrar = remember {
        docFindRegistrar({ docFindController }, { docFindController = it })
    }

    // The ONE step-back for this screen, used by the top-bar back arrow, the in-zip
    // preview's back arrow and the system back button (BackHandler below) alike, so
    // they can never drift apart. It walks the viewer's internal state in the
    // priority order archiveBackStep() encodes: close an open in-zip preview first,
    // then let the archive list clear its search, exit selection mode, or go up one
    // in-zip folder level — and only leave the viewer when nothing internal consumed
    // the press. For non-archive previews no handler is registered and no preview is
    // open, so this is exactly the old plain onBack().
    val stepBack: () -> Unit = {
        if (state.archivePreview != null || state.archivePreviewLoading) {
            viewModel.dismissArchivePreview()
        } else if (archiveBackHandler?.invoke() != true) {
            onBack()
        }
    }
    BackHandler { stepBack() }

    // vc188 Note 8: claim viewer presence for this screen's whole composition,
    // so the transfer widget hides completely while any page of this viewer —
    // including the in-zip entry overlay, which lives inside this screen — is
    // showing, and returns only when the viewer is exited to the file lists.
    DisposableEffect(Unit) {
        val presenceToken = MediaViewerPresence.acquire()
        onDispose { MediaViewerPresence.release(presenceToken) }
    }

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)
    // vc231: plain one-off messages from deep children (HTML link copy,
    // archive thumbnail generation, copy-link, "Open with…" failure)
    // show on this screen's swipe-dismissable snackbar instead of an
    // android.widget.Toast, which could never be swiped away. Same
    // words, standard short duration, newest replaces whatever is up.
    val messageScope = rememberCoroutineScope()
    val showSnackbarMessage: (String) -> Unit = remember(snackbarHostState, messageScope) {
        { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            messageScope.launch {
                snackbarHostState.showSnackbar(
                    message = message,
                    duration = SnackbarDuration.Short
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        viewModel.deleteConsentRequests.collect { request ->
            deleteConsentLauncher.launch(IntentSenderRequest.Builder(request).build())
        }
    }
    LaunchedEffect(state.closed) {
        if (state.closed) onBack()
    }

    // vc278 Note 83/19 (Opening flash): anti-flash delay —
    // a resolve that lands quickly never paints an Opening
    // page at all; the stage colour below is what shows.
    var openingVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.ready) {
        if (!state.ready) {
            kotlinx.coroutines.delay(300L)
            openingVisible = true
        } else {
            openingVisible = false
        }
    }
    if (!state.ready) {
        // vc265 + vc278: audio AND video open/expand show the
        // player's dark stage, never a white Opening screen
        // (audio fell through to the white LoadingState).
        // Other kinds keep the themed loading screen.
        if (targetCategory == FileCategory.VIDEO ||
            targetCategory == FileCategory.AUDIO
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeColor.Black)
            ) {
                if (openingVisible) {
                    FileLoading(
                        state = FileLoadingState(
                            stage = LoadingStage.OPENING
                        ),
                        contentColor = ComposeColor.White
                    )
                }
            }
        } else if (openingVisible) {
            LoadingState()
        } else {
            Box(modifier = Modifier.fillMaxSize())
        }
        return
    }
    if (state.files.isEmpty()) {
        onBack()
        return
    }

    val previewScope = rememberCoroutineScope()
    // vc189 Note 6: the last initial index this composition lineage has
    // applied. Saveable so it survives the composition being disposed and
    // recreated when a destination (the note editor) is pushed over the
    // viewer and popped back — the reseat effect below must not fire again
    // for the same published index on that return, or the pager snaps back
    // to the opened file instead of staying on the page he swiped to.
    var appliedInitialIndex by rememberSaveable { mutableIntStateOf(-1) }
    val pagerState = rememberPagerState(
        // After process death the settled-page record in the ViewModel's
        // saved state is the place to reopen on (resolved by file id, so a
        // shifted list still lands on the same file); otherwise the file
        // the viewer was opened on, exactly as before.
        initialPage = (
            viewerSettledPageIndex(viewModel.settledViewerFileId, state.files.map { it.id })
                ?: state.initialIndex
            ).coerceIn(0, state.files.lastIndex),
        pageCount = { state.files.size }
    )
    // vc265: claim the pager's current target as the full-player
    // surface the moment the pager moves to it — next/previous,
    // swipe, queue pick and filmstrip all move currentPage, and it
    // flips mid-animation, before the old page disposes and long
    // before the target's content resolves. A cancelled swipe
    // flips it back and re-claims the original file. SideEffect
    // (not LaunchedEffect) so the claim is recorded in this same
    // composition pass, ahead of the pager children's disposal.
    val pagerTargetFile = state.files.getOrNull(pagerState.currentPage)
    val archivePreviewOpen = state.archivePreview != null
    SideEffect {
        // While the in-zip overlay is open it owns the claim (its
        // entry id, below); the pager claim resumes on dismiss.
        val targetId = pagerTargetFile?.id
        if (!archivePreviewOpen && targetId != null &&
            claimedFileId != targetId
        ) {
            if (viewerClaimAllowed(
                    category = pagerTargetFile.category,
                    isParkedOwnFile =
                        backgroundController.parked?.fileId == targetId
                )
            ) {
                claimedFileId = targetId
                backgroundController.noteFullPlayerClaimed(targetId)
            } else if (claimedFileId != null) {
                // Bug-hunt H6: paging from media to a photo/PDF/text
                // releases the old claim so the parked mini/floating
                // surface returns instead of hiding behind the
                // non-media viewer. Paging back re-claims above.
                claimedFileId?.let(backgroundController::noteFullPlayerGone)
                claimedFileId = null
            }
        }
    }
    LaunchedEffect(state.files, state.initialIndex) {
        if (state.ready && state.files.isNotEmpty() &&
            shouldApplyViewerInitialIndex(appliedInitialIndex, state.initialIndex)
        ) {
            appliedInitialIndex = state.initialIndex
            val nextPage = state.initialIndex.coerceIn(0, state.files.lastIndex)
            if (pagerState.currentPage != nextPage) pagerState.scrollToPage(nextPage)
        }
    }
    // vc189 Note 6: report settled pages so the ViewModel can keep the
    // process-death record above current.
    LaunchedEffect(pagerState) {
        // vc239 slice B: the settled page, not the halfway-flipping
        // currentPage — the record is where the viewer reopens.
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page -> viewModel.onViewerPageSettled(page) }
    }
    // vc186 A11: the header Previous/Next buttons step the same linear
    // sequence the pager counter below shows (currentPage + 1 / size) — no
    // shuffle, no repeat wrap, disabled at the ends, mirroring the desktop
    // viewer's header buttons and the pager's own end behaviour. They work
    // on every file type because they drive the pager itself, which also
    // gives a guaranteed path past a page whose gestures trap swipes.
    val stepViewerPage: (Int) -> Unit = { delta ->
        viewerStepTarget(pagerState.currentPage, state.files.size, delta)?.let { target ->
            previewScope.launch { pagerState.animateScrollToPage(target) }
        }
    }
    // vc239 slice B: one chrome owner — the settled page owns the
    // header title/counter/actions, content resolution and the zoom
    // pill at every frame of a transition (viewerChromeOwnerPage);
    // currentPage still drives arrow stepping so rapid steps queue.
    val chromeOwnerPage = viewerChromeOwnerPage(pagerState.settledPage, state.files.size)
    val pagedFile = state.files[chromeOwnerPage]
    // The pager holds a snapshot, so the open row is read live and edits made elsewhere show at
    // once.
    val liveFile by viewModel.observeFile(pagedFile.id)
        .collectAsStateWithLifecycle(initialValue = pagedFile)
    val currentFile = liveFile ?: pagedFile
    // vc188 Note 14: the settled page's resolved content, from the same
    // cached contentFor flow the pager's page composable collects — it
    // drives the pager's userScrollEnabled below (HTML pages lock swipe so
    // scrolling inside the WebView can never switch files; the header
    // Previous/Next step above is programmatic and keeps working).
    // vc228: PDF pages lock the same way, so a selection-handle drag can
    // never slide the view to the neighbouring file (see
    // pagerUserScrollEnabled).
    val settledContent by viewModel.contentFor(currentFile)
        .collectAsStateWithLifecycle()
    var previewFolderName by remember { mutableStateOf("Files") }
    LaunchedEffect(currentFile.id, currentFile.folderId) {
        previewFolderName = viewModel.parentFolderName(currentFile)
    }
    // vc270: prefetch the next queue song's lyrics while this
    // one plays, once this song's lyrics have settled.
    LaunchedEffect(chromeOwnerPage, lyricsState) {
        if (lyricsState is LyricsState.Found || lyricsState is LyricsState.None) {
            state.files.getOrNull(chromeOwnerPage + 1)
                ?.takeIf { it.category == FileCategory.AUDIO }
                ?.let { viewModel.prefetchLyrics(it) }
        }
    }

    val immersive = currentFile.category == FileCategory.IMAGE ||
            currentFile.category == FileCategory.VIDEO
    var chromeVisible by remember { mutableStateOf(true) }
    val playerSession = remember {
        PlayerSession().apply {
            subtitleAppearance = SubtitleAppearanceStore.load(context)
            // vc278 Note 20: shuffle/repeat write through to prefs.
            onPlaybackModesChanged = { shuffle, repeatAll ->
                viewModel.setPlaybackModes(shuffle, repeatAll)
            }
        }
    }
    // vc278 Note 20: seed persisted modes once prefs load (and follow
    // later external changes); own write-through lands as same value.
    LaunchedEffect(playbackShuffle, playbackRepeatAll) {
        playerSession.seedPlaybackModes(playbackShuffle, playbackRepeatAll)
    }
    val previewQueue = remember(state.files) { state.files.map { it.name } }

    // vc260 slice D: controller-owned background advance. This screen
    // registers the queue handler (files, session, terminal-content
    // resolver); the controller executes it in its own scope on
    // ENDED / notification / MediaSession / mini Next-Previous, so
    // HOME, screen-off and parked all advance without pager frames
    // or lifecycle collection. The handler is deliberately not
    // unregistered on disposal — a parked track advances through it
    // after this screen is gone — and every request re-validates it
    // against the live player identity. (backgroundController is
    // injected at the top of this screen for the vc265 claim.)
    val lifecycleOwner = LocalLifecycleOwner.current
    val advanceFiles = state.files
    val advanceState = remember(advanceFiles) {
        QueueAdvanceState(chromeOwnerPage)
    }
    // While the pager is the truth (no advance in flight, no pending
    // sync), the settled page is the queue position. During a
    // background advance the handler moves first; this must not
    // drag it back to the unsynced page.
    LaunchedEffect(chromeOwnerPage) {
        // vc278 (Note 7): a foreign pending target (dead pager)
        // must not freeze this queue's position sync.
        val pending = backgroundController.pendingPagerFileId
        if (!backgroundController.advancePending &&
            (pending == null || !pendingPagerBelongsToQueue(
                pending, advanceFiles.map { it.id }.toSet()
            ))
        ) {
            advanceState.currentIndex = chromeOwnerPage
        }
    }
    val advanceHandler = remember(
        advanceFiles, advanceState, playerSession, backgroundPlayback
    ) {
        QueueAdvanceHandler(
            queueFileIds = advanceFiles.map { it.id }.toSet(),
            currentFileId = {
                advanceFiles.getOrNull(advanceState.currentIndex)?.id
            },
            advance = { direction ->
                executeQueueAdvance(
                    direction = direction,
                    files = advanceFiles,
                    state = advanceState,
                    session = playerSession,
                    controller = backgroundController,
                    // Application context: the handler outlives this
                    // screen while parked, an activity context must not.
                    context = context.applicationContext,
                    dataSourceFactory = dataSourceFactory,
                    resolveContent = { file ->
                        viewModel.terminalContentForAdvance(file)
                    },
                    isStarted = {
                        lifecycleOwner.lifecycle.currentState
                            .isAtLeast(Lifecycle.State.STARTED)
                    },
                    syncPager = { index, animate ->
                        previewScope.launch {
                            if (animate) {
                                pagerState.animateScrollToPage(index)
                            } else {
                                pagerState.scrollToPage(index)
                            }
                        }
                    },
                    // Toggle OFF foreground advance: no FGS start.
                    backgroundToggleOn = backgroundPlayback,
                    // Bug-hunt H1: live Autoplay read at track end.
                    queueAutoplay = { viewModel.queueAutoplay.value }
                )
            },
            // Pre-resolve the predicted next track while this one
            // plays, only under the background toggle (the case that
            // needs it); shuffle is unpredictable and skipped inside.
            preResolveNext = if (backgroundPlayback) {
                {
                    preResolvePredictedNext(
                        files = advanceFiles,
                        state = advanceState,
                        session = playerSession,
                        controller = backgroundController,
                        resolveContent = { file ->
                            viewModel.terminalContentForAdvance(file)
                        }
                    )
                }
            } else {
                null
            },
            hasNext = {
                val index = advanceState.currentIndex
                index < advanceFiles.lastIndex ||
                    (playerSession.shuffle && advanceFiles.size > 1) ||
                    (playerSession.repeatAll && advanceFiles.size > 1)
            },
            hasPrevious = {
                // Previous always works (restart fallback), so the
                // notification/session action is offered whenever an
                // audio queue handler is live.
                advanceFiles.isNotEmpty()
            },
            queueAutoplay = { viewModel.queueAutoplay.value }
        )
    }
    DisposableEffect(advanceHandler) {
        backgroundController.registerAdvanceHandler(advanceHandler)
        // No unregister: parked advance outlives this screen (see
        // BackgroundPlaybackController.registerAdvanceHandler).
        onDispose { }
    }
    // Predicted-next warming also follows shuffle/repeat changes and
    // page settles while a track plays.
    LaunchedEffect(
        chromeOwnerPage,
        playerSession.shuffle,
        playerSession.repeatAll,
        backgroundPlayback
    ) {
        if (backgroundPlayback) backgroundController.preResolvePredictedNext()
    }
    // Pending pager sync: an advance that landed while stopped left
    // the pager on the old page. On ON_START (and once on first
    // composition, for a screen recreated over a pending target)
    // scroll straight to the playing file; its page reclaims the
    // same player from the transferred parked record.
    val syncPendingPager: () -> Unit = {
        val pendingFileId = backgroundController.pendingPagerFileId
        if (pendingFileId != null) {
            val index = advanceFiles.indexOfFirst { it.id == pendingFileId }
            if (index >= 0) {
                backgroundController.consumePendingPagerTarget()
                if (pagerState.currentPage != index) {
                    previewScope.launch { pagerState.scrollToPage(index) }
                }
            }
            // vc278: not in this queue = foreign pending from a
            // dead pager; drop it so it cannot hide the island
            // or freeze later queue sync. Never scroll this
            // pager to a foreign index.
            if (!pendingPagerBelongsToQueue(
                    pendingFileId,
                    advanceFiles.map { it.id }.toSet()
                )
            ) {
                backgroundController.consumePendingPagerTarget()
            }
        }
    }
    DisposableEffect(lifecycleOwner, advanceFiles) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) syncPendingPager()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(advanceFiles) { syncPendingPager() }
    val inPipMode by koinInject<PipController>().inPipMode.collectAsStateWithLifecycle()
    val chromeShown = (chromeVisible || !immersive) && !inPipMode

    val view = LocalView.current
    val activity = LocalActivity.current
    val configuration = LocalConfiguration.current

    // vc242 filmstrip: scope = images of this viewer sequence only,
    // selection = settled (chrome-owner) page, visibility rides the
    // same chromeShown state as top bar/arrows/slider/bar (instant,
    // tap-toggle together, PiP hides it). No strip in the archive
    // overlay (PC parity, held-back) or for a single image, and then
    // the inset is 0 so controls sit at the exact vc241 position.
    val filmstripEntries = remember(state.files) { filmstripEntries(state.files) }
    val filmstripIndexByPagerPage = remember(filmstripEntries, state.files.size) {
        IntArray(state.files.size) { -1 }.also { map ->
            filmstripEntries.forEachIndexed { stripIndex, entry ->
                if (entry.pagerIndex in map.indices) map[entry.pagerIndex] = stripIndex
            }
        }
    }
    val selectedStripIndex = filmstripIndexByPagerPage.getOrElse(chromeOwnerPage) { -1 }
    val settledIsImage = MimeTypes.isImage(currentFile.mimeType)
    val filmstripShown = filmstripVisible(
        settingEnabled = imageFilmstripEnabled,
        chromeShown = chromeShown,
        settledIsImage = settledIsImage,
        entryCount = filmstripEntries.size,
        archivePreviewOpen = state.archivePreview != null
    )
    // Landscape / short height gets 44dp thumbs (chrome budget).
    val filmstripLandscape = if (configuration.screenHeightDp > 0) {
        configuration.screenHeightDp < 500
    } else {
        configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    }
    val filmstripThumbSize = filmstripThumbDp(filmstripLandscape).dp
    val bottomChromeInset = filmstripBottomInsetDp(filmstripShown, filmstripLandscape).dp
    val filmstripDensity = LocalDensity.current
    val filmstripListState = rememberLazyListState(
        // Open already at the selected thumb, centred by the auto-centre
        // driver without a slide from the start (deviation D2).
        initialFirstVisibleItemIndex = selectedStripIndex.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = with(filmstripDensity) {
            filmstripCenterOffsetPx(
                viewportPx = (configuration.screenWidthDp - 32).coerceAtLeast(0).dp.roundToPx(),
                itemPx = filmstripThumbSize.roundToPx()
            )
        }
    )
    val filmstripReducedMotion = LocalReducedMotion.current
    var filmstripJumpJob by remember { mutableStateOf<Job?>(null) }
    val onFilmstripSelect: (FilmstripEntry) -> Unit = remember(
        pagerState, previewScope, filmstripReducedMotion
    ) {
        { entry ->
            when (filmstripJumpMode(pagerState.currentPage, entry.pagerIndex)) {
                // Tap current: true no-op — no chrome toggle, no
                // zoom/rotate/flip reset.
                FilmstripJump.NONE -> Unit
                FilmstripJump.ANIMATE -> {
                    filmstripJumpJob?.cancel()
                    filmstripJumpJob = previewScope.launch {
                        if (filmstripReducedMotion) {
                            pagerState.scrollToPage(entry.pagerIndex)
                        } else {
                            pagerState.animateScrollToPage(entry.pagerIndex)
                        }
                    }
                }
                // Far jump lands in one frame, never flies through
                // dozens of pages resolving neighbours.
                FilmstripJump.INSTANT -> {
                    filmstripJumpJob?.cancel()
                    filmstripJumpJob = previewScope.launch {
                        pagerState.scrollToPage(entry.pagerIndex)
                    }
                }
            }
        }
    }
    FilmstripAutoCenter(
        listState = filmstripListState,
        selectedIndex = selectedStripIndex,
        selectedFileId = filmstripEntries.getOrNull(selectedStripIndex)?.file?.id,
        visible = filmstripShown,
        thumbSize = filmstripThumbSize
    )

    // vc269: image chrome hides itself after a calm idle (the vc263
    // recording's persistent slider+toolbar+filmstrip stack over every
    // image). Any touch anywhere in the viewer resets the idle clock
    // (observer on the root Box below, Initial pass, never consumes);
    // tap still toggles at once, paging while hidden never resurrects
    // chrome, and video/audio/doc chrome keeps its own locked rules.
    var chromeInteractionTick by remember { mutableLongStateOf(0L) }
    val imageDialogOpen = infoTarget != null || deleteTarget != null ||
        renameTarget != null
    LaunchedEffect(
        chromeVisible,
        settledIsImage,
        imageDialogOpen,
        state.archivePreview,
        chromeOwnerPage,
        chromeInteractionTick
    ) {
        if (shouldAutoHideImageChrome(
                settledIsImage = settledIsImage,
                chromeVisible = chromeVisible,
                dialogOpen = imageDialogOpen,
                archivePreviewOpen = state.archivePreview != null
            )
        ) {
            delay(IMAGE_CHROME_AUTO_HIDE_MS)
            chromeVisible = false
        }
    }

    LaunchedEffect(chromeShown, activity, configuration.orientation) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chromeShown) controller.show(WindowInsetsCompat.Type.systemBars())
        else controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            WindowInsetsControllerCompat(window, view)
                .show(WindowInsetsCompat.Type.systemBars())
            if (activity?.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            if (window.attributes.screenBrightness >= 0f) {
                window.attributes = window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = {
            // The preview draws edge to edge and this scaffold takes no window insets, so
            // without this padding the snackbar sits under the system navigation bar and
            // its lower half (and its action) is cut off. Respect the navigation-bar inset
            // so the whole message is visible.
            SwipeDismissSnackbarHost(
                snackbarHostState,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    // vc269: clear the whole bottom chrome stack on an
                    // image page, so a favourite message never covers
                    // the filmstrip/slider/toolbar (vc242 tray seam).
                    .padding(
                        bottom = if (settledIsImage && chromeShown) {
                            imageSnackbarBottomPaddingDp(
                                filmstripShown = filmstripShown,
                                isLandscape = filmstripLandscape
                            ).dp
                        } else {
                            0.dp
                        }
                    )
            )
        }
    ) { _ ->
        CompositionLocalProvider(LocalShowSnackbarMessage provides showSnackbarMessage) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // vc269 auto-hide idle clock: observe every touch in
                // the Initial pass without consuming it, so gestures,
                // taps and chrome presses all count as activity.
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
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 0,
                // vc188 Note 14: false only while the settled page is HTML
                // (see pagerUserScrollEnabled); every other page — and any
                // page still loading — swipes exactly as before.
                // vc228: false also while the settled page is a PDF.
                userScrollEnabled = pagerUserScrollEnabled(settledContent),
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (immersive && previewBackgroundMode == PreviewBackgroundMode.BLACK) {
                            ComposeColor.Black
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        }
                    ),
                key = { state.files[it].id }
            ) { page ->
                val file = state.files[page]
                // vc238 item 13 + vc239 slice B: only the settled
                // (chrome-owner) page resolves. A composed neighbour
                // starts no competing fetch and renders BLANK — never
                // a spinner sliding over the loaded page, never a
                // second zoom pill — until it settles and its fetch
                // starts (the resolver gate serialises the rest).
                val content = if (viewerPageShowsChrome(page, pagerState.settledPage, state.files.size)) {
                    val collected by viewModel.contentFor(file)
                        .collectAsStateWithLifecycle()
                    collected
                } else {
                    // vc240: the neighbour page acknowledges the switch
                    // with its own name + spinner as it slides in —
                    // never a blank page (vc239's blank is superseded
                    // by Pranto's loading-everywhere order).
                    viewModel.cachedContent(file.id) ?: PreviewContent.Loading(name = file.name)
                }
                PreviewPage(
                    loadLinkMetadata = { url -> viewModel.linkPreview(url) },
                    storedTextScale = storedTextScale,
                    onTextScaleChange = viewModel::setTextScale,
                    archiveThumbnailSize = archiveThumbnailSize,
                    onArchiveThumbnailSizeChange = viewModel::setArchiveThumbnailSize,
                    file = file,
                    content = content,
                    isActivePage = viewerPageShowsChrome(page, pagerState.settledPage, state.files.size),
                    previewBackgroundMode = previewBackgroundMode,
                    playerTheme = playerTheme,
                    playerStyle = playerStyle,
                    videoPlayerStyle = videoPlayerStyle,
                    playerPillEnabled = playerPillEnabled,
                    playerIconColor = playerIconColor,
                    playerBackingStrength = playerBackingStrength,
                    playerCustomColors = playerCustomColors,
                    playerTopRowButtons = playerTopRowButtons,
                    playerPinchZoomEnabled = playerPinchZoomEnabled,
                    playerPinchZoomKeepOpen = playerPinchZoomKeepOpen,
                    doubleTapSeekSeconds = doubleTapSeekSeconds,
                    onDoubleTapSeekSecondsChange = viewModel::setDoubleTapSeekSeconds,
                    dataSourceFactory = dataSourceFactory,
                    onDownload = { viewModel.download(file) },
                    onRetryPreview = { viewModel.retryPreview(file.id) },
                    // vc230 amendment: exactly the overflow menu's
                    // actions for this page's file — trash goes
                    // through the same confirm dialog (deleteTarget)
                    // and moveToTrash (neighbour shows next, viewer
                    // closes if it was the last file, restorable
                    // from Trash), info opens the same FileInfoSheet
                    // via showInfo, favourite toggles via setFavorite.
                    onMoveToTrash = { deleteTarget = file },
                    // vc235 Arc: share / rename reach the Arc layouts
                    // through the same host actions the overflow menu
                    // uses (shareFile chooser, RenameDialog target).
                    onShare = { shareFile(context, file, shareChooserTitle, showSnackbarMessage) },
                    onRename = { renameTarget = file },
                    onShowInfo = { viewModel.showInfo(file) },
                    onToggleFavorite = {
                        viewModel.setFavorite(file, !file.isFavorite)
                    },
                    // vc238 item 12: Previous/Next navigation targets
                    // come from the shared queue rules. Previous pops
                    // the shuffle history first (return to the file
                    // actually played before), then linear, then the
                    // repeat-all wrap; the engine seam decides restart
                    // vs navigate before this is ever called. Next and
                    // auto-advance are the same step, and a shuffle
                    // step pushes the file it leaves onto the history.
                    onPreviousFile = {
                        // vc260 slice D: audio Previous goes through
                        // the controller advance (same lambda the
                        // notification/session/mini use); video and
                        // every other type keep the pager step.
                        val handled = file.category == FileCategory.AUDIO &&
                            backgroundController.requestPrevious().let {
                                it == AdvanceRequestResult.ACCEPTED ||
                                    it == AdvanceRequestResult.ALREADY_PENDING
                            }
                        if (!handled) {
                            val target = playerSession.previousFileTarget(
                                current = page,
                                count = state.files.size,
                                repeatAll = playerSession.repeatAll
                            )
                            if (target != null) previewScope.launch { pagerState.animateScrollToPage(target) }
                        }
                    },
                    onNextFile = {
                        // vc260 slice D: audio Next is the controller
                        // advance (same-player swap + pager sync);
                        // shuffle history is pushed once, inside the
                        // advance, only after the swap lands.
                        val handled = file.category == FileCategory.AUDIO &&
                            backgroundController.requestNext().let {
                                it == AdvanceRequestResult.ACCEPTED ||
                                    it == AdvanceRequestResult.ALREADY_PENDING
                            }
                        if (!handled) {
                            val target = nextQueueTarget(
                                position = page,
                                count = state.files.size,
                                shuffle = playerSession.shuffle,
                                repeatAll = playerSession.repeatAll,
                                candidate = if (state.files.size > 1) {
                                    Random.nextInt(state.files.size - 1)
                                } else {
                                    0
                                }
                            )
                            if (target != null) {
                                if (playerSession.shuffle && state.files.size > 1) {
                                    playerSession.pushShuffleHistory(page)
                                }
                                previewScope.launch { pagerState.animateScrollToPage(target) }
                            }
                        }
                    },
                    hasPreviousFile = page > 0 ||
                            (playerSession.repeatAll && state.files.size > 1) ||
                            playerSession.hasShuffleHistory(page, state.files.size),
                    hasNextFile = page < state.files.lastIndex ||
                            (playerSession.shuffle && state.files.size > 1) ||
                            (playerSession.repeatAll && state.files.size > 1),
                    queueItems = previewQueue,
                    // vc278 Note 20: Now-Playing truth is the advance
                    // handler's live index for audio (it moves when
                    // the swap lands), the page otherwise.
                    currentQueueIndex = if (
                        file.category == FileCategory.AUDIO
                    ) {
                        queueCurrentIndexTruth(
                            pageIndex = page,
                            advanceIndex = advanceState.currentIndex
                        )
                    } else {
                        page
                    },
                    folderName = previewFolderName,
                    onSelectQueueItem = { index ->
                        // vc260 slice D: a queue pick mid-advance would
                        // fight the swap for the pager/player; the
                        // advance settles in moments, then picks work.
                        if (index in state.files.indices &&
                            !backgroundController.advancePending
                        ) {
                            // vc238 item 12: a queue pick while shuffle
                            // is on leaves this file the same way a
                            // shuffle Next does — Previous returns here.
                            if (playerSession.shuffle && index != page) {
                                playerSession.pushShuffleHistory(page)
                            }
                            previewScope.launch { pagerState.animateScrollToPage(index) }
                        }
                    },
                    onPlaybackFinished = onNextFileForPage@{
                        // vc260 slice D: audio ENDED is the controller
                        // advance — the root fix. It runs without
                        // pager frames or lifecycle collection, so
                        // HOME/screen-off/parked advance identically;
                        // the pager syncs on ON_START. Video ENDED
                        // keeps the pager step, untouched.
                        val handled = file.category == FileCategory.AUDIO &&
                            backgroundController.requestAdvance(
                                AdvanceDirection.FINISHED
                            ) != AdvanceRequestResult.NO_HANDLER
                        // Bug-hunt H1: Autoplay OFF also stops the
                        // pager fallback for audio (video paging is
                        // not the queue switch's business).
                        val autoplayStopsHere =
                            file.category == FileCategory.AUDIO &&
                                !queueAutoplay
                        if (!handled && !autoplayStopsHere) {
                            val target = nextQueueTarget(
                                position = page,
                                count = state.files.size,
                                shuffle = playerSession.shuffle,
                                repeatAll = playerSession.repeatAll,
                                candidate = if (state.files.size > 1) {
                                    Random.nextInt(state.files.size - 1)
                                } else {
                                    0
                                }
                            )
                            if (target != null) {
                                if (playerSession.shuffle && state.files.size > 1) {
                                    playerSession.pushShuffleHistory(page)
                                }
                                previewScope.launch { pagerState.animateScrollToPage(target) }
                            }
                        }
                    },
                    chromeVisible = chromeVisible,
                    bottomChromeInset = bottomChromeInset,
                    allowBackgroundPlayback = backgroundPlayback,
                    onBackgroundPlaybackChange = viewModel::setBackgroundPlayback,
                    allowPictureInPicture = pictureInPicture,
                    onPictureInPictureChange = viewModel::setPictureInPicture,
                    floatingWindow = floatingWindow,
                    onFloatingWindowChange = viewModel::setFloatingWindow,
                    preferredAudioLanguage = preferredAudioLanguage,
                    preferredSubtitleLanguage = preferredSubtitleLanguage,
                    onPreferredAudioLanguage = viewModel::setPreferredAudioLanguage,
                    onPreferredSubtitleLanguage = viewModel::setPreferredSubtitleLanguage,
                    onToggleChrome = { chromeVisible = !chromeVisible },
                    onChromeRequested = { visible -> chromeVisible = visible },
                    playerSession = playerSession,
                    onArchiveEntryDownload = { entryIndex -> viewModel.downloadArchiveEntry(file, entryIndex) },

                    onArchiveEntryTap = { entryIndex -> viewModel.onArchiveEntryTap(file, entryIndex) },
                    onArchiveExtractAll = { viewModel.extractAllArchiveEntries(file) },
                    onArchiveCancelBatch = viewModel::cancelArchiveDownloads,
                    onArchiveDownloadSelected = { entries, folders ->
                        viewModel.downloadArchiveSelection(file, entries, folders)
                    },
                    archiveEntryBusyIndex = state.archiveEntryBusyIndex,
                    archiveBatchProgress = state.archiveBatchProgress,
                    archiveQueuedDownloads = state.archiveQueuedDownloads,
                    archiveSortField = archiveSort.first,
                    archiveSortDirection = archiveSort.second,
                    onArchiveSortChange = viewModel::setArchiveSort,
                    onRegisterArchiveBackStep = { handler -> archiveBackHandler = handler },
                    goToRegistrar = docGoToRegistrar,
                    findRegistrar = docFindRegistrar,
                    onBack = stepBack,
                    lyricsState = lyricsState,
                    onLoadLyrics = viewModel::loadLyrics,
                    lyricsVisible = showLyrics,
                    onLyricsVisibleChange = viewModel::setShowLyrics,
                    lyricsSyncOffsetMs = lyricsEffectiveOffsetMs,
                    lyricsGlobalOffsetMs = lyricsSyncOffsetMs,
                    onLyricsSyncOffsetChange = viewModel::setLyricsSyncOffsetMs,
                    lyricsTextScale = lyricsTextScale,
                    lyricsFontWeight = lyricsFontWeight,
                    lyricsFontFamily = lyricsFontFamily,
                    onLyricsTextScaleChange = viewModel::setLyricsTextScale,
                    queueAutoplay = queueAutoplay,
                    onQueueAutoplayChange = viewModel::setQueueAutoplay,
                    adaptColorsToArtwork = adaptColorsToArtwork,
                    lyricsSourceOptions = lyricsSourceOptions,
                    onLyricsSourcePick = viewModel::fetchLyricsFromSource,
                    lyricsPickerState = lyricsPickerState,
                    lyricsPickerActions = viewModel.lyricsPickerActions,
                    lyricsRomanizationLanguages = lyricsRomanizationLanguages
                )
            }

            // vc208 NAV: in-viewer Previous/Next side arrows over the
            // pager, wired to the SAME stepViewerPage action as the header
            // < > pair (viewerStepTarget, linear, no wrap — NOT the media
            // player's shuffle/repeat skip callbacks the pages receive).
            // Visibility is chromeShown itself, the state the TopAppBar
            // below already follows: image/video pages show and hide the
            // arrows with their tap-to-toggle chrome, every other page
            // type keeps its chrome (and so its arrows) on screen, and PiP
            // hides both. Composed only while visible (ViewerSideArrows),
            // so a hidden arrow can never eat a zoom or pan gesture.
            // vc209 ITEM 3: page-kind gate — when the settled page is an
            // archive landing/folder LIST (PreviewContent.Archive) no file
            // is open in a viewer, so the arrows are not composed there at
            // all (they overlapped the list's tappable rows, vc208 field
            // test §4.1); the TopAppBar pair below stays on those pages —
            // it is Drive navigation. Viewer pages are unchanged.
            ViewerSideArrows(
                // vc235: Arc video carries its own prev/next in its
                // pill transport — the edge arrows would overlap it.
                // vc237: Arc audio likewise (cover swipe + pill
                // prev/next; Arc has no edge arrows on now-playing).
                // vc265 (Pranto 08:18): audio pages never show the
                // corner arrows in any style/view — transport already
                // carries previous/next and swipe still changes song.
                // Video/other viewers keep their rule untouched.
                visible = sideArrowsVisible(sideArrowsPageKind(settledContent), chromeShown) &&
                    audioSideArrowsVisible(
                        isAudioPage = settledContent.isAudioMedia(),
                        controlsVisible = true
                    ) &&
                    !arcVideoOwnsChrome(settledContent, videoPlayerStyle) &&
                    !arcAudioOwnsChrome(settledContent, playerStyle),
                hasPrevious = viewerHasPreviousFile(pagerState.currentPage),
                hasNext = viewerHasNextFile(pagerState.currentPage, state.files.size),
                onPrevious = { stepViewerPage(-1) },
                onNext = { stepViewerPage(1) },
                verticalOffset = filmstripArrowOffsetDp(
                    isLandscape = filmstripLandscape,
                    stripVisible = filmstripShown,
                    trayHeightDp = filmstripTrayHeightDp(filmstripLandscape)
                ).dp
            )

            // vc242 filmstrip tray: bottommost chrome row, overlay
            // sibling above the pager (touches starting on the tray are
            // the strip's — drag scrolls it only, never turns the page
            // or pans a zoomed picture). Instant show/hide with the
            // rest of the bottom chrome; scroll place retained.
            if (filmstripShown) {
                ImageFilmstrip(
                    entries = filmstripEntries,
                    selectedIndex = selectedStripIndex,
                    listState = filmstripListState,
                    isLandscape = filmstripLandscape,
                    onSelect = onFilmstripSelect,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            // vc218 ITEM A (D19): on alternate-style AUDIO pages the alt
            // player renders its own header, so the stock file-preview
            // TopAppBar is suppressed for those pages ONLY (the pure
            // altPlayerOwnsChrome gate — stock audio and every other
            // content type keep this bar byte-for-byte).
            AnimatedVisibility(
                visible = chromeShown && !altPlayerOwnsChrome(settledContent, playerStyle) &&
                    !arcVideoOwnsChrome(settledContent, videoPlayerStyle),
                enter = slideInVertically { height -> -height } + fadeIn(),
                exit = slideOutVertically { height -> -height } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                PreviewPagerTopBar(
                    docGoTo = docGoToActions,
                    docFind = docFindController,
                    currentFile = currentFile,
                    subtitle = fileCountLabel(chromeOwnerPage, state.files.size, previewFolderName) ?: previewFolderName,
                    onBack = stepBack,
                    onEditNote = onEditNote,
                    onShowInfo = { viewModel.showInfo(currentFile) },
                    onDownload = { viewModel.download(currentFile) },
                    onToggleFavorite = {
                        viewModel.setFavorite(currentFile, !currentFile.isFavorite)
                    },
                    // vc191 S2 (Note 7): "Open containing folder" — the
                    // same action (same string, same Route.Files(folderId,
                    // fileId) navigation) the Search selection menu already
                    // offers. Like Search, it is not offered for archived
                    // files; a root file's folderId is null, which the
                    // route reads as the Drive root.
                    onOpenContainingFolder = if (!currentFile.isArchived) {
                        {
                            onOpenContainingFolder(
                                currentFile.folderId,
                                currentFile.id
                            )
                        }
                    } else {
                        null
                    },
                    onShareCopy = { shareFile(context, currentFile, shareChooserTitle, showSnackbarMessage) },
                    onCopy = { copyTarget = currentFile },
                    onMove = { moveTarget = currentFile },
                    onUpload = { viewModel.upload(currentFile) },
                    onFreeUpSpace = { viewModel.freeUpSpace(currentFile) },
                    onToggleHidden = {
                        viewModel.setHidden(currentFile, !currentFile.isHidden)
                    },
                    onToggleArchived = {
                        viewModel.setArchived(currentFile, !currentFile.isArchived)
                    },
                    onRename = { renameTarget = currentFile },
                    onDelete = { deleteTarget = currentFile },
                    // vc242: two-way filmstrip toggle on image pages
                    // only, writing the same preference as Settings.
                    filmstripEnabled = if (settledIsImage) imageFilmstripEnabled else null,
                    onToggleFilmstrip = if (settledIsImage) {
                        { viewModel.setImageFilmstripEnabled(!imageFilmstripEnabled) }
                    } else {
                        null
                    }
                )
            }
            // vc240: first entry open — extraction runs before any
            // preview exists, so the loading screen stands over the
            // archive list with the entry's name and a reachable back
            // (stepBack cancels the load, staying on the list).
            if (state.archivePreview == null &&
                archiveSwitchShowsLoading(state.archivePreviewLoading, hasCurrentPreview = false)
            ) {
                FileLoadingOverlay(
                    state = FileLoadingState(
                        stage = LoadingStage.EXTRACTING,
                        name = state.archivePreviewLoadingName,
                        cancellable = true
                    ),
                    // Below the header band: the top-bar back stays
                    // visible and tappable above the loading scrim.
                    modifier = Modifier.padding(top = PreviewTopBarHeight),
                    onCancel = stepBack
                )
            }
            state.archivePreview?.let { preview ->
                // vc265: claim the published entry before the overlay
                // recomposes, so an entry switch supersedes the old
                // entry's player instead of parking it into the
                // floating window over the new entry.
                val entryClaimId = archiveEntryPlaybackId(
                    state.archivePreviewFileId, preview.entryIndex, preview.name
                )
                SideEffect {
                    if (claimedFileId != entryClaimId) {
                        if (archiveViewerClaimAllowed(preview)) {
                            claimedFileId = entryClaimId
                            backgroundController
                                .noteFullPlayerClaimed(entryClaimId)
                        } else if (claimedFileId != null) {
                            // H6: image/text/PDF entry releases the
                            // claim; parked surface returns.
                            claimedFileId?.let(
                                backgroundController::noteFullPlayerGone
                            )
                            claimedFileId = null
                        }
                    }
                }
                ArchiveEntryPreviewOverlay(
                    archiveFileId = state.archivePreviewFileId,
                    preview = preview,
                    archiveLoading = state.archivePreviewLoading,
                    archiveLoadingName = state.archivePreviewLoadingName,
                    pagerCount = state.archivePreviewEntries.size.coerceAtLeast(1),
                    pagerPosition = state.archivePreviewPosition.coerceAtLeast(0),
                    archiveFolderName = previewFolderName,
                    pagerResyncCount = state.archivePreviewResyncCount,
                    onPageSelected = viewModel::onArchivePreviewPageSelected,
                    onStepVideo = viewModel::stepArchiveVideo,
                    storedTextScale = storedTextScale,
                    onTextScaleChange = viewModel::setTextScale,
                    videoQueuePosition = state.archiveVideoQueuePosition,
                    videoQueueLastIndex = state.archiveVideoQueue.lastIndex,
                    onPlayVideo = viewModel::playCurrentArchiveVideo,
                    onDownload = viewModel::downloadCurrentArchiveEntry,
                    onInfo = viewModel::showArchiveEntryInfo,
                    onShare = {
                        shareArchiveEntryPreview(
                            context = context,
                            preview = preview,
                            chooserTitle = shareChooserTitle,
                            onFailureMessage = showSnackbarMessage
                        )
                    },
                    // vc191 S2 (Note 7): an in-zip entry's Drive-side
                    // containing folder is the archive file's own folder —
                    // the same action, name and navigation as the main
                    // viewer's. Null when the archive file is not an
                    // (unarchived) Drive file in this pager's list.
                    onOpenContainingFolder = state.archivePreviewFileId
                        ?.let { fileId -> state.files.firstOrNull { it.id == fileId } }
                        ?.takeIf { !it.isArchived }
                        ?.let { archiveFile ->
                            {
                                onOpenContainingFolder(
                                    archiveFile.folderId,
                                    archiveFile.id
                                )
                            }
                        },
                    // Not gated on the busy index (vc183 N8): the overlay's
                    // Download queues behind a running extraction in the
                    // ViewModel instead of being disabled/dropped.
                    playerTheme = playerTheme,
                    playerPillEnabled = playerPillEnabled,
                    playerIconColor = playerIconColor,
                    playerBackingStrength = playerBackingStrength,
                    playerCustomColors = playerCustomColors,
                    playerTopRowButtons = playerTopRowButtons,
                    playerPinchZoomEnabled = playerPinchZoomEnabled,
                    playerPinchZoomKeepOpen = playerPinchZoomKeepOpen,
                    doubleTapSeekSeconds = doubleTapSeekSeconds,
                    onDoubleTapSeekSecondsChange = viewModel::setDoubleTapSeekSeconds,
                    dataSourceFactory = dataSourceFactory,
                    onDismiss = stepBack,
                    allowBackgroundPlayback = backgroundPlayback,
                    onBackgroundPlaybackChange = viewModel::setBackgroundPlayback,
                    allowPictureInPicture = pictureInPicture,
                    onPictureInPictureChange = viewModel::setPictureInPicture,
                    floatingWindow = floatingWindow,
                    onFloatingWindowChange = viewModel::setFloatingWindow,
                    lyricsVisible = showLyrics,
                    onLyricsVisibleChange = viewModel::setShowLyrics,
                    lyricsSyncOffsetMs = lyricsEffectiveOffsetMs,
                    lyricsGlobalOffsetMs = lyricsSyncOffsetMs,
                    onLyricsSyncOffsetChange = viewModel::setLyricsSyncOffsetMs,
                    lyricsTextScale = lyricsTextScale,
                    lyricsFontWeight = lyricsFontWeight,
                    lyricsFontFamily = lyricsFontFamily,
                    onLyricsTextScaleChange = viewModel::setLyricsTextScale,
                    queueAutoplay = queueAutoplay,
                    onQueueAutoplayChange = viewModel::setQueueAutoplay,
                    adaptColorsToArtwork = adaptColorsToArtwork,
                    playbackShuffle = playbackShuffle,
                    playbackRepeatAll = playbackRepeatAll,
                    onPlaybackModesChange = viewModel::setPlaybackModes,
                    lyricsSourceOptions = lyricsSourceOptions,
                    onLyricsSourcePick = viewModel::fetchLyricsFromSource,
                    lyricsPickerState = lyricsPickerState,
                    lyricsPickerActions = viewModel.lyricsPickerActions,
                    lyricsRomanizationLanguages = lyricsRomanizationLanguages,
                    // vc219: the player style reaches the overlay, with
                    // the pager's entry names (the archive listing read
                    // at the pager's own indices) as the alt player's
                    // queue labels.
                    playerStyle = playerStyle,
                    videoPlayerStyle = videoPlayerStyle,
                    queueItems = archiveQueueItems(
                        listingNames = state.archivePreviewFileId
                            ?.let { fileId -> state.archiveListings[fileId] }
                            ?.map { it.name }
                            ?: emptyList(),
                        pagerIndices = state.archivePreviewEntries
                    ),
                    lyricsState = lyricsState,
                    // vc189 Note 37 glue (S17): the in-zip `.lrc` companion
                    // leg. The playing entry's identity — archive file from
                    // archivePreviewFileId, listing entry at its index —
                    // is resolved here, where both are in state; the store
                    // reads only the companion entry (sidecar-cached), and
                    // a null result leaves the temp-file lyrics flow
                    // untouched. Without a resolvable archive/listing the
                    // plain temp-file load runs exactly as before.
                    onLoadArchiveLyrics = { audioPreview ->
                        val lyricsKey = "archive-${audioPreview.entryIndex}"
                        val archiveFile = state.archivePreviewFileId?.let { fileId ->
                            state.files.firstOrNull { it.id == fileId }
                        }
                        val listingEntry = archiveFile?.let { file ->
                            state.archiveListings[file.id]
                                ?.getOrNull(audioPreview.entryIndex)
                        }
                        if (archiveFile != null && listingEntry != null) {
                            viewModel.loadLyricsForPath(
                                lyricsKey,
                                audioPreview.path,
                                displayName = listingEntry.name
                            ) {
                                archiveThumbnailStore.syncedLyricsText(
                                    archiveFile = archiveFile,
                                    entryIndex = audioPreview.entryIndex,
                                    entryName = listingEntry.name,
                                    sizeBytes = listingEntry.sizeBytes,
                                    compressedBytes = listingEntry.compressedBytes,
                                    modifiedAtMillis = listingEntry.modifiedAtMillis
                                )
                            }
                        } else {
                            viewModel.loadLyricsForPath(lyricsKey, audioPreview.path)
                        }
                    }
                )
                // vc278 Note 72: remote archive image view gets the
                // same thumbnail strip as the main viewer (setting
                // was ON, strip absent). Real entry thumbs from the
                // archive store; tap jumps the archive pager. Sits
                // above the overlay's bottom controls.
                val stripListing = state.archivePreviewFileId
                    ?.let { state.archiveListings[it] }
                    .orEmpty()
                val stripArchiveFile = state.archivePreviewFileId
                    ?.let { fileId -> state.files.firstOrNull { it.id == fileId } }
                if (stripArchiveFile != null && archiveImageStripVisible(
                        settingEnabled = imageFilmstripEnabled,
                        previewIsImage = preview is ArchiveEntryPreview.Image,
                        imageCount = archiveImageStripPositions(
                            state.archivePreviewEntries,
                            stripListing.map { it.name }
                        ).size
                    )
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .padding(bottom = 76.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        ArchiveImageStripRow(
                            listing = stripListing,
                            pagerIndices = state.archivePreviewEntries,
                            pagerPosition = state.archivePreviewPosition,
                            onSelectPosition = { position ->
                                if (position != state.archivePreviewPosition) {
                                    viewModel.onArchivePreviewPageSelected(position)
                                }
                            }
                        ) { entry, entryIndex ->
                            ArchiveEntryThumbnail(
                                store = archiveThumbnailStore,
                                archiveFile = stripArchiveFile,
                                entryIndex = entryIndex,
                                entryName = entry.name,
                                sizeBytes = entry.sizeBytes,
                                compressedBytes = entry.compressedBytes,
                                cacheKey = ArchiveEntryThumbnailPolicy.cacheKey(
                                    archiveFileId = stripArchiveFile.id,
                                    entryIndex = entryIndex,
                                    sizeBytes = entry.sizeBytes,
                                    compressedBytes = entry.compressedBytes,
                                    modifiedAtMillis = entry.modifiedAtMillis
                                ),
                                placeholder = { ArchiveStripPlaceholder(entry.name) }
                            )
                        }
                    }
                }
            }
        }
        }
    }

    renameTarget?.let { file ->
        RenameDialog(
            title = stringResource(Res.string.common_rename_file),
            initialValue = file.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = {
                viewModel.rename(file, it)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }
    deleteTarget?.let { file ->
        ConfirmDialog(
            title = stringResource(Res.string.preview_move_to_trash),
            message = stringResource(Res.string.preview_confirm_trash_file_message, file.name),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                viewModel.moveToTrash(file)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }

    copyTarget?.let { file ->
        FolderPickerHost(
            title = stringResource(Res.string.files_copy_to),
            confirmLabel = stringResource(Res.string.files_copy_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            memoryKey = "preview.copy",
            onConfirm = { target ->
                viewModel.copyTo(file, target)
                copyTarget = null
            },
            onDismiss = { copyTarget = null }
        )
    }
    moveTarget?.let { file ->
        FolderPickerHost(
            title = stringResource(Res.string.files_move_to),
            confirmLabel = stringResource(Res.string.files_move_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            memoryKey = "preview.move",
            onConfirm = { target ->
                viewModel.moveTo(file, target, pagerState.currentPage)
                moveTarget = null
            },
            onDismiss = { moveTarget = null }
        )
    }
    infoTarget?.let { file ->
        FileInfoSheet(
            file = file,
            onDismiss = viewModel::dismissInfo,
            folderPath = infoFolderPath
        )
    }
    archiveInfoTarget?.let { info ->
        ArchiveEntryInfoSheet(info = info, onDismiss = viewModel::dismissArchiveEntryInfo)
    }
}

/**
 * vc224 ITEM 3 — the media pager's top bar, extracted from [PreviewScreen]
 * as a pure extraction (same composition, same callbacks; the overflow
 * menu's expanded state, previously hoisted in PreviewScreen, was used
 * only by this bar and now lives here) so the header layout is testable
 * in isolation (PagerHeaderLayoutTest).
 *
 * Approved composition (Pranto, vc224): back arrow | filename +
 * "folder · position/count" taking the FULL remaining width | Download
 * (where it showed before, image/video files) | 3-dot overflow menu.
 * The header Previous/Next IconButtons (vc186 A11) are REMOVED — file
 * stepping stays on the big on-image side arrows (ViewerSideArrows) and
 * on swipe, which were already wired to the same step action. Info
 * moves into the overflow menu as its FIRST item (same
 * Res.string.preview_file_info label, same onShowInfo call), and the
 * text-file Edit action moves with it as the second item (same
 * Res.string.note_edit_action label, same onEditNote call) — no action
 * is lost. The vc222 downloaded tick beside the filename is unchanged.
 * The bar itself is still composed by PreviewScreen under the same
 * AnimatedVisibility chromeShown gate, so tap-to-hide/unhide behaviour
 * is untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewPagerTopBar(
    // vc260 slice C: go-to-top/bottom on settled Pdf/PlainText
    // pages only (registered by the page); null elsewhere.
    docGoTo: DocGoToActions? = null,
    // vc265 document Find on settled document pages only.
    docFind: DocFindController? = null,
    currentFile: DriveFile,
    subtitle: String,
    onBack: () -> Unit,
    onEditNote: (String, String) -> Unit,
    onShowInfo: () -> Unit,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenContainingFolder: (() -> Unit)?,
    onShareCopy: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onUpload: () -> Unit,
    onFreeUpSpace: () -> Unit,
    onToggleHidden: () -> Unit,
    onToggleArchived: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    filmstripEnabled: Boolean? = null,
    onToggleFilmstrip: (() -> Unit)? = null
) {
    var showOverflow by remember { mutableStateOf(false) }
    // vc224 item 5: Copy link plumbing — the link exists only when the
    // current file's stored refs convert to a valid t.me/c link.
    val clipboardManager = LocalClipboardManager.current
    // vc231: the copy confirmation shows on the host screen's
    // swipe-dismissable snackbar, not a Toast.
    val showSnackbarMessage = LocalShowSnackbarMessage.current
    val linkCopiedMessage = stringResource(Res.string.common_link_copied)
    val currentTelegramLink = telegramMessageLink(currentFile.chatId, currentFile.messageId)
    TopAppBar(
        title = {
          if (docFind != null && docFind.open) {
            // vc265: the inline find box takes the toolbar row.
            DocFindBar(docFind)
          } else {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        currentFile.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    // vc222: the same downloaded-presence marker
                    // as the thumbnail badge, beside the pager's
                    // file name — presence is hasLocalCopy only.
                    if (currentFile.hasLocalCopy) {
                        Icon(
                            imageVector = Icons.Filled.DownloadDone,
                            contentDescription = DOWNLOADED_CONTENT_DESCRIPTION,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
          }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.common_back)
                )
            }
        },
        actions = {
            // vc260 slice C: document go-to-top/bottom in the
            // bar's empty action space (Pdf/PlainText settled
            // pages only; the title ellipsises, nothing cramps —
            // document pages carry no other header icon but ⋮).
            if (docFind == null || !docFind.open) {
                docFind?.let { DocFindButton(it) }
                docGoTo?.let { DocGoToButtons(it) }
            }
            // vc183 item 8: a top-bar Download beside the menu, matching
            // the in-zip viewer's Download+Info pair (vc182 item 3).
            // This top bar is the ONE viewer chrome for photos and
            // videos alike — the same PreviewScreen serves files
            // opened from Files and from Gallery, and the video
            // player's own control row sits directly under this bar —
            // so this single button covers every viewer surface.
            // It routes through viewModel.download, the exact path
            // the overflow menu's Download item and the Files list's
            // download action use (enqueueDownload: a real transfer
            // with a Transfers record and the download-queued
            // snackbar with its View action). Like the list action
            // (SelectionCapabilities.canDownload), it is offered
            // whenever the file is an image or a video, even when a
            // local copy already exists: enqueueDownload then queues
            // a fresh download of the remote copy (deduplicated
            // against an unfinished transfer for the same file).
            // vc225 ITEM 2: for IMAGE files this header button is
            // GONE — the action moved into the image viewer's bottom
            // control bar (ZoomableImage's zoom/rotate/mirror set,
            // wired in PreviewPage below, same onDownload path).
            // VIDEO keeps its header button: a video page has no
            // such bottom bar (its surface is the media player), and
            // no bar is invented for it. Header for images is now
            // back + title/count + 3-dot only.
            if (showsViewerDownloadButton(currentFile.category) &&
                currentFile.category == FileCategory.VIDEO
            ) {
                IconButton(onClick = onDownload) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = stringResource(Res.string.common_download)
                    )
                }
            }
            Box {
                IconButton(onClick = { showOverflow = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(Res.string.common_actions)
                    )
                }
                DropdownMenu(
                    expanded = showOverflow,
                    onDismissRequest = { showOverflow = false }
                ) {
                    // vc224 ITEM 3: Info is the FIRST overflow item —
                    // it lived as a standalone top-bar icon before,
                    // crowding the filename; same string resource and
                    // same showInfo path, now reached from the menu.
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.preview_file_info)) },
                        onClick = {
                            showOverflow = false
                            onShowInfo()
                        }
                    )
                    // vc224 item 5: Copy link, right after Info — only
                    // when the current file has a valid Telegram link.
                    if (currentTelegramLink != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.common_copy_link)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Link,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showOverflow = false
                                clipboardManager.setText(AnnotatedString(currentTelegramLink))
                                showSnackbarMessage?.invoke(linkCopiedMessage)
                            }
                        )
                    }
                    // vc224 ITEM 3: the text-file Edit action follows
                    // Info in the menu — it was a text-only top-bar
                    // IconButton before; same string resource and same
                    // onEditNote call.
                    if (MimeTypes.isText(currentFile.mimeType)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.note_edit_action)) },
                            onClick = {
                                showOverflow = false
                                onEditNote(
                                    currentFile.id,
                                    currentFile.name.substringBeforeLast('.')
                                )
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (currentFile.isFavorite) stringResource(Res.string.preview_remove_favorites)
                                else stringResource(Res.string.preview_add_favorites)
                            )
                        },
                        onClick = {
                            showOverflow = false
                            onToggleFavorite()
                        }
                    )
                    // vc242: show/hide the thumbnail strip without
                    // leaving the picture (image pages only; label
                    // names the tap's direction, two-way).
                    filmstripEnabled?.let { stripEnabled ->
                        onToggleFilmstrip?.let { toggleStrip ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (stripEnabled) {
                                            stringResource(Res.string.preview_filmstrip_hide)
                                        } else {
                                            stringResource(Res.string.preview_filmstrip_show)
                                        }
                                    )
                                },
                                onClick = {
                                    showOverflow = false
                                    toggleStrip()
                                }
                            )
                        }
                    }
                    // vc191 S2 (Note 7): "Open containing folder" — the
                    // caller supplies the action only when it applies
                    // (not offered for archived files).
                    if (onOpenContainingFolder != null) {
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(Res.string.search_open_folder))
                            },
                            onClick = {
                                showOverflow = false
                                onOpenContainingFolder()
                            }
                        )
                    }
                    if (currentFile.hasLocalCopy) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.preview_share_copy)) },
                            onClick = {
                                showOverflow = false
                                onShareCopy()
                            }
                        )
                    }
                    if (currentFile.hasRemoteCopy && !currentFile.hasLocalCopy) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.common_download)) },
                            onClick = {
                                showOverflow = false
                                onDownload()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.files_copy_to)) },
                        onClick = {
                            showOverflow = false
                            onCopy()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.files_move_to)) },
                        onClick = {
                            showOverflow = false
                            onMove()
                        }
                    )
                    if (!currentFile.hasRemoteCopy) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.common_upload)) },
                            onClick = {
                                showOverflow = false
                                onUpload()
                            }
                        )
                    }
                    if (currentFile.hasRemoteCopy && currentFile.hasLocalCopy) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.common_free_space)) },
                            onClick = {
                                showOverflow = false
                                onFreeUpSpace()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (currentFile.isHidden) stringResource(Res.string.files_unhide)
                                else stringResource(Res.string.files_hide)
                            )
                        },
                        onClick = {
                            showOverflow = false
                            onToggleHidden()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (currentFile.isArchived) stringResource(Res.string.preview_unarchive)
                                else stringResource(Res.string.preview_archive)
                            )
                        },
                        onClick = {
                            showOverflow = false
                            onToggleArchived()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.common_rename)) },
                        onClick = {
                            showOverflow = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.common_move_trash)) },
                        onClick = {
                            showOverflow = false
                            onDelete()
                        }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            // vc214 ghost-bleed fix: this bar is an overlay over the
            // full-bleed pager (Scaffold contentWindowInsets = 0), so
            // at alpha 0.92 the page/list beneath showed through at
            // 8% — the field "ghosting" in the header band (measured
            // 0.076 effective alpha in the NAVELLA.zip exhibit, an
            // exact match for 1 - 0.92). Opaque surface: nothing
            // under the bar can show through it.
            containerColor = MaterialTheme.colorScheme.surface
        )
    )
}

/**
 * vc269: an image page still resolving (settled or neighbour sliding
 * in) shows the file's own cached thumbnail fitted as the page, with
 * a compact delayed progress pill only if resolution truly takes
 * time — never the full-screen Opening page between images. No
 * thumbnail yet = the plain viewer background, still no Opening
 * words. Consumes no taps; chrome composes above it as usual.
 */
@Composable
internal fun ImageLoadingBackdrop(
    file: DriveFile,
    stage: LoadingStage,
    blackBackground: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (blackBackground) {
                    ComposeColor.Black
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                }
            )
            .testTag(IMAGE_LOADING_BACKDROP_TAG),
        contentAlignment = Alignment.Center
    ) {
        if (file.hasLocalCopy || file.hasRemoteCopy) {
            AsyncImage(
                model = ThumbnailModel(file.id, 0L),
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        val showPill = rememberLoadingVisible(
            loading = true,
            immediate = false,
            key = file.id,
            showDelayMs = 600L
        )
        if (showPill) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh
                            .copy(alpha = 0.88f)
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                InlineLoading(stage = stage)
            }
        }
    }
}

internal const val IMAGE_LOADING_BACKDROP_TAG = "imageLoadingBackdrop"

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PreviewPage(
    file: DriveFile,
    content: PreviewContent,
    isActivePage: Boolean,
    previewBackgroundMode: PreviewBackgroundMode,
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerStyle: String = PlayerStyle.STOCK,
    /** vc235: the Settings video-player theme ("" = stock, "ARC"). */
    videoPlayerStyle: String = "",
    playerPillEnabled: Boolean = true,
    playerIconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    playerBackingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    playerCustomColors: String = "",
    playerTopRowButtons: String = "",
    playerPinchZoomEnabled: Boolean = true,
    playerPinchZoomKeepOpen: Boolean = true,
    doubleTapSeekSeconds: Int = 10,
    onDoubleTapSeekSecondsChange: (Int) -> Unit = {},
    dataSourceFactory: TelegramDataSourceFactory,
    onDownload: () -> Unit,
    /** vc238 item 13: retry a failed preview fetch in place. */
    onRetryPreview: () -> Unit = {},
    // vc230 amendment: the image bottom bar's trash / info /
    // favourite actions — the host wires the same actions the
    // overflow menu uses (see the PreviewPage call site).
    onMoveToTrash: () -> Unit = {},
    onShowInfo: () -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    /** vc235 Arc host actions; null hides the Arc control. */
    onShare: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onPreviousFile: () -> Unit,
    onNextFile: () -> Unit,
    hasPreviousFile: Boolean,
    hasNextFile: Boolean,
    queueItems: List<String>,
    currentQueueIndex: Int,
    onSelectQueueItem: (Int) -> Unit,
    onPlaybackFinished: () -> Unit,
    chromeVisible: Boolean,
    bottomChromeInset: Dp = 0.dp,
    allowBackgroundPlayback: Boolean,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    allowPictureInPicture: Boolean = true,
    onPictureInPictureChange: (Boolean) -> Unit = {},
    // vc238: floating window switch, threaded to the video player.
    floatingWindow: Boolean = true,
    onFloatingWindowChange: (Boolean) -> Unit = {},
    preferredAudioLanguage: String,
    preferredSubtitleLanguage: String,
    onPreferredAudioLanguage: (String) -> Unit,
    onPreferredSubtitleLanguage: (String) -> Unit,
    onToggleChrome: () -> Unit,
    onChromeRequested: (Boolean) -> Unit,
    loadLinkMetadata: suspend (String) -> LinkMetadata?,
    playerSession: PlayerSession,
    storedTextScale: Float,
    onTextScaleChange: (Float) -> Unit,
    archiveThumbnailSize: ThumbnailSize = ThumbnailSize.MEDIUM,
    onArchiveThumbnailSizeChange: (ThumbnailSize) -> Unit = {},
    onArchiveEntryDownload: (Int) -> Unit,
    onArchiveEntryTap: (Int) -> Unit,
    onArchiveDownloadSelected: (Set<Int>, Set<String>) -> Unit,
    onArchiveExtractAll: () -> Unit = {},
    onArchiveCancelBatch: () -> Unit = {},
    archiveEntryBusyIndex: Int?,
    archiveBatchProgress: ArchiveBatchProgress?,
    archiveQueuedDownloads: Int = 0,
    archiveSortField: FileSortField,
    archiveSortDirection: SortDirection,
    onArchiveSortChange: (FileSortField, SortDirection) -> Unit,
    onRegisterArchiveBackStep: ((() -> Boolean)?) -> Unit = {},
    // vc260 slice C: settled-page go-to registration (top bar).
    goToRegistrar: DocGoToRegistrar? = null,
    // vc265: settled-page document Find registration (top bar).
    findRegistrar: DocFindRegistrar? = null,
    /** vc218: back affordance for the alternate player's own header. */
    onBack: () -> Unit = {},
    /** Note 37: embedded-lyrics state + loader for this page's audio file. */
    lyricsState: LyricsState? = null,
    onLoadLyrics: (DriveFile) -> Unit = {},
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice + writer. */
    lyricsVisible: Boolean = true,
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    lyricsSyncOffsetMs: Long = 0L,
    lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    onLyricsSyncOffsetChange: (Long) -> Unit = {},
    lyricsTextScale: Float = 1.0f,
    lyricsFontWeight: String = "SemiBold",
    lyricsFontFamily: String = "Sans",
    onLyricsTextScaleChange: (Float) -> Unit = {},
    queueAutoplay: Boolean = true,
    onQueueAutoplayChange: (Boolean) -> Unit = {},
    adaptColorsToArtwork: Boolean = true,
    /** vc211: the lyrics view's manual source picker (enabled labels + pick). */
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    /** vc215: romanization language toggles, threaded to the player. */
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    /** vc270: folder/album name for the header file count. */
    folderName: String = ""
) {
    // One state for the screen's life: re-creating it on save would leave the gesture writing to a
    // state nothing renders.
    var textScale by remember { mutableFloatStateOf(storedTextScale) }
    LaunchedEffect(storedTextScale) {
        if (storedTextScale != textScale) textScale = storedTextScale
    }
    // vc186 A7: during a pinch only a transient factor (and pan) changes,
    // applied to the text column as a graphicsLayer transform — the same
    // transform-only update the image viewer's zoom uses, so a gesture frame
    // costs a draw, not a measurement. The old handler wrote textScale on
    // every frame, re-measuring and re-laying-out the whole document (every
    // Text restyled via scaledBy) per pointer event, which is why text zoom
    // lagged while image zoom did not. On release the accumulated factor is
    // committed once through settledTextScale and exactly one re-layout at
    // the final size happens.
    // vc188 Notes 1/2/3: the pinch itself now lives in the shared holder
    // (TextPinch.kt) — atomic settle, guarded accumulation (deadband +
    // pointer-count transition events ignored), cancel-safe reset in a
    // finally, centroid anchoring and a clamped pan — and the in-zip
    // overlay's Text branch uses the very same holder, so both routes
    // pinch identically and settle into this same textScale.
    val textPinch = rememberTextPinchModifiers(
        key = file.id,
        currentScale = { textScale },
        onSettle = { textScale = it }
    )
    // vc237: the small-document browser zoom (DocZoom.kt) — a persistent
    // transform over the fixed layout, so pinch/pan never re-wrap a line
    // and the selection inside rides it glued. textScale stays the base
    // text size the document opens at; textPinch above now serves only
    // the large-text renderer, whose lazy chunks cannot transform-pan
    // (see DocZoom.kt's honest limit).
    val docZoom = rememberDocZoomState(key = file.id, baseScale = textScale)
    // vc260 slice C: this page's go-to registration. DocZoom
    // branches (small text + saved-link card) register here;
    // LargeText/Pdf register themselves through the same
    // registrar. Only the settled (chrome-owner) page registers,
    // and unregister is identity-checked, so a neighbour page can
    // never clear the settled page's buttons.
    val pageScope = rememberCoroutineScope()
    val docZoomGoToActions = remember(docZoom, pageScope) {
        DocGoToActions(
            goToTop = { docZoom.goToTop(pageScope) },
            goToBottom = { docZoom.goToBottom(pageScope) }
        )
    }
    val docZoomBranch = content is PreviewContent.PlainText &&
        (soleUrlOf(content.text) != null || !isLargeText(content.text))
    DisposableEffect(isActivePage, docZoomBranch, goToRegistrar, docZoomGoToActions) {
        if (isActivePage && docZoomBranch) {
            goToRegistrar?.register(docZoomGoToActions)
        }
        onDispose { goToRegistrar?.unregister(docZoomGoToActions) }
    }
    // Written once the pinch settles, not on every frame of the gesture.
    LaunchedEffect(textScale) {
        if (textScale != storedTextScale) {
            delay(TEXT_SCALE_SAVE_DELAY_MS.milliseconds)
            onTextScaleChange(textScale)
        }
    }
    when (content) {
        // vc240: every page tells loading — the settled page and the
        // neighbour sliding in alike (switch acknowledgement: name +
        // spinner immediately, never a blank slide).
        // vc265: a video page loads on the player's dark stage, so
        // switching videos never flashes a white Opening screen
        // between two full-screen videos.
        is PreviewContent.Loading -> if (
            imageLoadingStyle(MimeTypes.isImage(file.mimeType)) ==
            ImageLoadingStyle.THUMBNAIL_BACKDROP
        ) {
            // vc269: an image still resolving shows its own thumbnail
            // as the page — never the full-screen Opening page
            // flashing between images on a swipe.
            ImageLoadingBackdrop(
                file = file,
                stage = content.stage,
                blackBackground =
                    previewBackgroundMode == PreviewBackgroundMode.BLACK
            )
        } else if (file.category == FileCategory.VIDEO ||
            file.category == FileCategory.AUDIO
        ) {
            // vc270: a resolving video page shows its own poster
            // thumbnail as the page, exactly like images — never
            // the full-screen Opening page between switches.
            // vc278 Note 19: audio pages the same (cover backdrop,
            // AUDIO_LOADING) — Next never flashes white Opening.
            ImageLoadingBackdrop(
                file = file,
                stage = content.stage,
                blackBackground = true
            )
        } else {
            FileLoading(
                state = FileLoadingState(
                    stage = content.stage,
                    name = content.name ?: file.name
                )
            )
        }
        // vc238 item 13 corridor, now on the shared component: stage
        // words immediately, percent only while bytes truly move
        // toward a known total, true speed/elapsed where they exist.
        is PreviewContent.DownloadProgress -> FileLoading(
            state = FileLoadingState(
                stage = when (content.stage) {
                    PreviewFetchStage.QUEUED -> LoadingStage.QUEUED
                    PreviewFetchStage.FETCHING -> LoadingStage.FETCHING
                    PreviewFetchStage.RETRYING -> LoadingStage.RETRYING
                    PreviewFetchStage.COPYING -> LoadingStage.COPYING
                    PreviewFetchStage.DECRYPTING -> LoadingStage.DECRYPTING
                    PreviewFetchStage.READING -> LoadingStage.READING
                },
                name = file.name,
                transferredBytes = content.transferred,
                totalBytes = content.total,
                speedBytesPerSec = content.speedBytesPerSec,
                elapsedMs = content.elapsedMs
            ),
            // vc265: video progress on the dark stage, as Loading.
            modifier = if (file.category == FileCategory.VIDEO ||
                file.category == FileCategory.AUDIO
            ) {
                Modifier.background(ComposeColor.Black)
            } else {
                Modifier
            },
            contentColor = if (file.category == FileCategory.VIDEO ||
                file.category == FileCategory.AUDIO
            ) {
                ComposeColor.White
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )

        is PreviewContent.Image -> ZoomableImage(
            model = content.model,
            contentDescription = file.name,
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (previewBackgroundMode == PreviewBackgroundMode.BLACK) {
                        ComposeColor.Black
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    }
                ),
            controlsVisible = chromeVisible,
            onTap = onToggleChrome,
            // vc225 ITEM 2: Download in the bottom control bar —
            // the same onDownload (viewModel.download →
            // enqueueDownload) the header button used to fire.
            onDownload = if (showsViewerDownloadButton(file.category)) {
                onDownload
            } else {
                null
            },
            onMoveToTrash = onMoveToTrash,
            onShowInfo = onShowInfo,
            isFavorite = file.isFavorite,
            onToggleFavorite = onToggleFavorite,
            bottomChromeInset = bottomChromeInset
        )

        is PreviewContent.LocalMedia,
        is PreviewContent.StreamedMedia -> {
            // Note 37: kick the embedded-lyrics read for this page's audio.
            val isAudioContent = when (content) {
                is PreviewContent.LocalMedia -> content.isAudio
                is PreviewContent.StreamedMedia -> content.isAudio
                else -> false
            }
            // vc200 Item 3: gated to the ACTIVE page. Before this round an
            // adjacent composed audio page also fired loadLyrics, and
            // startLyricsLoad cancels the previous job on key change — a
            // neighbouring page could cancel/replace the playing page's
            // lyrics load before its online lookup ever settled.
            LaunchedEffect(file.id, isAudioContent, isActivePage) {
                if (isAudioContent && isActivePage) onLoadLyrics(file)
            }
            // vc216: the Player-style branch — audio pages render the
            // chosen alternate (Limusic-style) player instead of the stock
            // player when the user picked one in Settings. The stock call
            // below is unchanged and remains the default.
            if (isAudioContent && PlayerStyle.isAlternate(playerStyle)) {
                AltAudioPlayer(
                    style = playerStyle,
                    content = content,
                    title = file.name,
                    fileId = file.id,
                    dataSourceFactory = dataSourceFactory,
                    isActivePage = isActivePage,
                    onPreviousFile = onPreviousFile,
                    onNextFile = onNextFile,
                    hasPreviousFile = hasPreviousFile,
                    hasNextFile = hasNextFile,
                    queueItems = queueItems,
                    currentQueueIndex = currentQueueIndex,
                    folderName = folderName,
                    onSelectQueueItem = onSelectQueueItem,
                    onPlaybackFinished = onPlaybackFinished,
                    allowBackgroundPlayback = allowBackgroundPlayback,
                    onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                    onBack = onBack,
                    // vc235 Arc host actions (Files route): the same
                    // overflow-menu actions the header offers.
                    isFavourite = file.isFavorite,
                    onToggleFavourite = onToggleFavorite,
                    onShare = onShare,
                    onShowInfo = onShowInfo,
                    onRename = onRename,
                    onDelete = onMoveToTrash,
                    playerTheme = playerTheme,
                    playerPillEnabled = playerPillEnabled,
                    playerBackingStrength = playerBackingStrength,
                    playerCustomColors = playerCustomColors,
                    doubleTapSeekSeconds = doubleTapSeekSeconds,
                    onDoubleTapSeekSecondsChange = onDoubleTapSeekSecondsChange,
                    onLyricsVisibleChange = onLyricsVisibleChange,
                    onLyricsSyncOffsetChange = onLyricsSyncOffsetChange,
                    session = playerSession,
                    lyricsState = lyricsState,
                    lyricsVisible = lyricsVisible,
                    lyricsSyncOffsetMs = lyricsSyncOffsetMs,
                    lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
                    lyricsTextScale = lyricsTextScale,
                    lyricsFontWeight = lyricsFontWeight,
                    lyricsFontFamily = lyricsFontFamily,
                    onLyricsTextScaleChange = onLyricsTextScaleChange,
                    queueAutoplay = queueAutoplay,
                    onQueueAutoplayChange = onQueueAutoplayChange,
                    adaptColorsToArtwork = adaptColorsToArtwork,
                    lyricsSourceOptions = lyricsSourceOptions,
                    onLyricsSourcePick = onLyricsSourcePick,
                    lyricsPickerState = lyricsPickerState,
                    lyricsPickerActions = lyricsPickerActions,
                    lyricsRomanizationLanguages = lyricsRomanizationLanguages
                )
            } else {
                // vc280: the player's failure surface can open the
                // local copy in another app. Streamed-only files
                // pass null (no local HTTP server to hand another
                // app — held back) and keep Retry + Download.
                val playerContext = LocalContext.current
                val openWithTitle = stringResource(Res.string.preview_open_with)
                val openFailedMessage =
                    stringResource(Res.string.preview_open_with_failed)
                val showSnackbarMessage = LocalShowSnackbarMessage.current
                val localCopyPath = remember(file.id, file.localPath) {
                    file.localPath?.takeIf { path ->
                        path.startsWith("content://") ||
                            path.startsWith("file://") ||
                            runCatching { File(path).isFile }
                                .getOrDefault(false)
                    }
                }
                MediaPlayer(
                    content = content,
                    title = file.name,
                    fileId = file.id,
                    dataSourceFactory = dataSourceFactory,
                    isActivePage = isActivePage,
                    onPreviousFile = onPreviousFile,
                    onNextFile = onNextFile,
                    hasPreviousFile = hasPreviousFile,
                    hasNextFile = hasNextFile,
                    queueItems = queueItems,
                    currentQueueIndex = currentQueueIndex,
                    onSelectQueueItem = onSelectQueueItem,
                    onPlaybackFinished = onPlaybackFinished,
                    controlsVisible = chromeVisible,
                    allowBackgroundPlayback = allowBackgroundPlayback,
                    onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                    allowPictureInPicture = allowPictureInPicture,
                    onPictureInPictureChange = onPictureInPictureChange,
                    floatingWindow = floatingWindow,
                    onFloatingWindowChange = onFloatingWindowChange,
                    previewBackgroundMode = previewBackgroundMode,
                    playerTheme = playerTheme,
                    playerPillEnabled = playerPillEnabled,
                    playerIconColor = playerIconColor,
                    playerBackingStrength = playerBackingStrength,
                    playerCustomColors = playerCustomColors,
                    playerTopRowButtons = playerTopRowButtons,
                    playerPinchZoomEnabled = playerPinchZoomEnabled,
                    playerPinchZoomKeepOpen = playerPinchZoomKeepOpen,
                    preferredAudioLanguage = preferredAudioLanguage,
                    preferredSubtitleLanguage = preferredSubtitleLanguage,
                    onPreferredAudioLanguage = onPreferredAudioLanguage,
                    onPreferredSubtitleLanguage = onPreferredSubtitleLanguage,
                    onControlsVisibilityChanged = onChromeRequested,
                    doubleTapSeekSeconds = doubleTapSeekSeconds,
                    onDoubleTapSeekSecondsChange = onDoubleTapSeekSecondsChange,
                    onDownload = onDownload,
                    onOpenOther = localCopyPath?.let { path ->
                        {
                            openFileWith(
                                context = playerContext,
                                displayName = file.name,
                                localPath = path,
                                mimeType = file.mimeType,
                                chooserTitle = openWithTitle,
                                failureMessage = openFailedMessage,
                                onFailureMessage = {
                                    showSnackbarMessage?.invoke(it)
                                }
                            )
                        }
                    },
                    // vc235 Arc video theme + host actions (Files
                    // route); stock ignores the callbacks.
                    videoPlayerStyle = videoPlayerStyle,
                    onBack = onBack,
                    isFavourite = file.isFavorite,
                    onToggleFavourite = onToggleFavorite,
                    onShare = onShare,
                    onShowInfo = onShowInfo,
                    onRename = onRename,
                    onDelete = onMoveToTrash,
                    session = playerSession,
                    lyricsState = if (isAudioContent) lyricsState else null,
                    lyricsVisible = lyricsVisible,
                    onLyricsVisibleChange = onLyricsVisibleChange,
                    lyricsSyncOffsetMs = lyricsSyncOffsetMs,
                    lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
                    onLyricsSyncOffsetChange = onLyricsSyncOffsetChange,
                    lyricsTextScale = lyricsTextScale,
                    lyricsFontWeight = lyricsFontWeight,
                    lyricsFontFamily = lyricsFontFamily,
                    onLyricsTextScaleChange = onLyricsTextScaleChange,
                    queueAutoplay = queueAutoplay,
                    onQueueAutoplayChange = onQueueAutoplayChange,
                    lyricsSourceOptions = lyricsSourceOptions,
                    onLyricsSourcePick = onLyricsSourcePick,
                    lyricsPickerState = lyricsPickerState,
                    lyricsPickerActions = lyricsPickerActions,
                    lyricsRomanizationLanguages = lyricsRomanizationLanguages
                )
            }
        }

        // vc218 ITEM B: the pager is full-bleed under this screen's
        // opaque TopAppBar (PreviewTopBarHeight below the status
        // bar) — the PDF viewer's Engine row clears exactly that.
        // vc260 slice C: chromeTopPadding carries status + bar so
        // the first page and the scrollbar track clear both.
        is PreviewContent.Pdf -> PdfPreview(
            path = content.path,
            chromeTopPadding = with(LocalDensity.current) {
                WindowInsets.statusBars.getTop(this).toDp()
            } + PreviewTopBarHeight,
            goToRegistrar = if (isActivePage) goToRegistrar else null,
            findRegistrar = if (isActivePage) findRegistrar else null
        )
        // vc208: HTML gets the SAME zoom buttons as TXT (Pranto's ask) —
        // same pill, same bottom-end placement, same textScale state and
        // persistence as the PlainText branch below; HtmlPreview applies
        // the scale as the WebView's textZoom. Pinch zoom stays off.
        is PreviewContent.Html -> Box(modifier = Modifier.fillMaxSize()) {
            // vc219 (item B): NO side-arrow inset on this route — the
            // vc218 item-E inset is REMOVED at Pranto's order ("make it
            // like before"). His vc218 phone test showed the narrowed
            // WebView viewport breaking real pages: link text clipped
            // mid-word at the right edge at 136% zoom, a bookmarks page
            // squeezed into the left ~60% with a mid-screen scrollbar,
            // and his exam-HTML cards crushed with body text clipped at
            // the left edge. The WebView gets the full width again,
            // exactly the vc217 geometry (call shape as in 9722f07e);
            // the ‹ › arrows overlay the page edges as they did then.
            HtmlHostWithLoading(
                html = content.text,
                truncated = content.truncated,
                textScale = textScale,
                name = file.name,
                findRegistrar = if (isActivePage) findRegistrar else null
            )
            TextZoomButtons(
                scale = textScale,
                onZoomIn = { textScale = textZoomIn(textScale) },
                onZoomOut = { textScale = textZoomOut(textScale) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(space.lg)
            )
        }
        is PreviewContent.PlainText -> Box(modifier = Modifier.fillMaxSize()) {
            if (soleUrlOf(content.text) != null) {
                val url = normalizeUrl(soleUrlOf(content.text).orEmpty())
                val linkContext = LocalContext.current
                // vc237: the saved-link card zooms/pans on the same
                // transform surface as the document below.
                DocZoomSurface(
                    state = docZoom,
                    contentPadding = previewDocPagePadding(),
                    topInsetPx = docTopInsetPx(PreviewTopBarHeight),
                    bottomInsetPx = docBottomInsetPx()
                ) {
                    SavedLink(
                        textScale = textScale,
                        url = url,
                        onOpen = { openUrl(linkContext, url) },
                        loadMetadata = loadLinkMetadata
                    )
                }
            } else if (isLargeText(content.text)) {
                // vc209 (1b): large text renders chunked in a lazy list
                // (LargeTextPreview) instead of one giant Text whose layout
                // blocked the main thread into the vc208 Death-4 ANR.
                // vc237 honest limit: this route keeps the font-settle
                // pinch — lazy chunks cannot transform-pan without
                // revealing uncomposed blank space (DocZoom.kt header).
                val largeLinkContext = LocalContext.current
                LargeTextPreview(
                    text = content.text,
                    isMarkdown = MimeTypes.isMarkdown(file.mimeType, file.name),
                    fileName = file.name,
                    truncated = content.truncated,
                    textScale = textScale,
                    pinch = textPinch,
                    contentPadding = previewTextContentPadding(),
                    onOpenUrl = { url -> openUrl(largeLinkContext, url) },
                    topInsetPx = docTopInsetPx(PreviewTopBarHeight),
                    bottomInsetPx = docBottomInsetPx(),
                    goToRegistrar = if (isActivePage) goToRegistrar else null,
                    findRegistrar = if (isActivePage) findRegistrar else null
                )
            } else {
                val linkContext = LocalContext.current
                // vc237: browser-grade zoom — the document is laid out
                // once at the viewport width and pinch/pan transform it
                // as-is (no reflow, same line breaks at every zoom).
                // vc238 item 15: app-owned selection in screen space
                // (DocSelection) — long-press word selection, constant
                // handles, own Copy / Select-all pill, highlight glued
                // through the zoom.
                DocZoomSurface(
                    state = docZoom,
                    contentPadding = previewDocPagePadding(),
                    topInsetPx = docTopInsetPx(PreviewTopBarHeight),
                    bottomInsetPx = docBottomInsetPx(),
                    findRegistrar = if (isActivePage) findRegistrar else null
                ) {
                    // vc238 item 15: app-owned selection (DocSelection);
                    // the truncated notice is not a selectable node.
                    Column {
                        if (MimeTypes.isMarkdown(file.mimeType, file.name)) {
                            MarkdownText(
                                text = content.text,
                                textScale = textScale,
                                onOpenUrl = { url -> openUrl(linkContext, url) }
                            )
                        } else {
                            SelectableSeparator("") {
                                LinkedText(
                                    text = content.text,
                                    style = plainTextViewerStyle(file.name, textScale),
                                    linkColor = MaterialTheme.colorScheme.primary,
                                    onOpenUrl = { url -> openUrl(linkContext, url) }
                                )
                            }
                        }
                        if (content.truncated) {
                            Text(
                                text = stringResource(Res.string.preview_truncated_download_view),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            // vc184 P5 zoom pill, vc237 split: the large-text route steps
            // the persisted base text size (its pinch settles there too);
            // every other text surface here (plain text/code, Markdown,
            // EPUB/OOXML extraction, subtitles, JSON/XML pretty-print,
            // saved-link card) steps the DocZoom transform, showing the
            // total (base x transform) — pinch and pill never disagree.
            if (isLargeText(content.text) && soleUrlOf(content.text) == null) {
                TextZoomButtons(
                    scale = textScale,
                    onZoomIn = { textScale = largeTextLadderTotal(textScale, true) },
                    onZoomOut = { textScale = largeTextLadderTotal(textScale, false) },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(space.lg),
                    roundPercent = true,
                    onPercentTap = { textScale = 1f }
                )
            } else {
                DocZoomButtons(
                    state = docZoom,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(space.lg)
                )
            }
        }

        is PreviewContent.Archive -> ArchiveList(
            archive = content,
            archiveFile = if (content.remote) file else null,
            busyEntryIndex = archiveEntryBusyIndex,
            batchProgress = archiveBatchProgress,
            queuedDownloads = archiveQueuedDownloads,
            onEntryTap = onArchiveEntryTap,
            onEntryDownload = onArchiveEntryDownload,
            onDownloadSelected = onArchiveDownloadSelected,
            onExtractAll = onArchiveExtractAll,
            onCancelBatch = onArchiveCancelBatch,
            // vc241: local listing -> bounded local image thumbnails from
            // the device copy; remote listings keep the remote store.
            localThumbnailSource = if (!content.remote) {
                val format = com.drdisagree.teledrive.core.archive.LocalArchiveFormat
                    .fromArchiveLabel(content.format)
                val localPath = file.localPath?.takeIf { java.io.File(it).exists() }
                if (format != null && localPath != null) {
                    LocalArchiveThumbSource(localPath, format)
                } else {
                    null
                }
            } else {
                null
            },
            sortField = archiveSortField,
            sortDirection = archiveSortDirection,
            onSortChange = onArchiveSortChange,
            thumbnailSize = archiveThumbnailSize,
            onThumbnailSizeChange = onArchiveThumbnailSizeChange,
            registerBackStep = onRegisterArchiveBackStep,
            isActivePage = isActivePage,
            // vc260 slice C: this host's list sits full-bleed
            // under the opaque top bar — pill/scrollbar start
            // below status + bar.
            scrollChromeTopInset = with(LocalDensity.current) {
                WindowInsets.statusBars.getTop(this).toDp()
            } + PreviewTopBarHeight
        )
        // vc235 items 13/14: kind card from metadata, nothing downloaded
        // by opening; Download is his explicit tap.
        is PreviewContent.RequiresDownload -> KindPlaceholder(
            file = file,
            description = stringResource(
                Res.string.preview_requires_download,
                Formatters.bytes(content.sizeBytes)
            ),
            actionLabel = stringResource(Res.string.common_download),
            onAction = onDownload
        )

        is PreviewContent.Unsupported -> {
            val localPath = content.localPath
            val context = LocalContext.current
            val openWithTitle = stringResource(Res.string.preview_open_with)
            val openFailedMessage = stringResource(Res.string.preview_open_with_failed)
            val showSnackbarMessage = LocalShowSnackbarMessage.current
            KindPlaceholder(
                file = file,
                description = stringResource(content.reasonRes),
                actionLabel = when {
                    localPath != null -> openWithTitle
                    !file.hasLocalCopy -> stringResource(Res.string.common_download)
                    else -> null
                },
                onAction = when {
                    localPath != null -> ({
                        openFileWith(
                            context = context,
                            displayName = file.name,
                            localPath = localPath,
                            mimeType = file.mimeType,
                            chooserTitle = openWithTitle,
                            failureMessage = openFailedMessage,
                            onFailureMessage = { showSnackbarMessage?.invoke(it) }
                        )
                    })
                    !file.hasLocalCopy -> onDownload
                    else -> null
                }
            )
        }

        is PreviewContent.Failed -> ErrorState(
            message = content.messageText ?: stringResource(content.messageRes),
            // vc238 item 13: a fetch failure offers Retry in place.
            onRetry = if (content.retryable) onRetryPreview else null
        )
    }
}

/**
 * vc240 HTML host overlay: the frozen HtmlPreview internals are
 * untouched; the HOST shows name + "Drawing the page…" over the blank
 * WebView until the page reports finished, then lifts it (300 ms
 * minimum visible, so a fast page does not flash). Zoom buttons and
 * headers are composed by callers after this, so they stay reachable
 * above the overlay; system back is never intercepted.
 */
@Composable
internal fun HtmlHostWithLoading(
    html: String,
    truncated: Boolean,
    textScale: Float,
    name: String?,
    modifier: Modifier = Modifier,
    findRegistrar: DocFindRegistrar? = null
) {
    var pageFinished by remember(html) { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxSize()) {
        HtmlPreview(
            html = html,
            truncated = truncated,
            textScale = textScale,
            onPageFinished = { pageFinished = true },
            findRegistrar = findRegistrar
        )
        val showLoading = rememberLoadingVisible(
            loading = htmlHostShowsLoading(pageFinished),
            immediate = false, // vc247: no guaranteed Preparing flash on cached revisit
            key = html
        )
        if (showLoading) {
            FileLoadingOverlay(
                state = FileLoadingState(stage = LoadingStage.RENDERING, name = name),
                scrim = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
            )
        }
    }
}

/**
 * An archive entry opened in place: the verified temp extraction shown with the app's own
 * image viewer / audio player / text view. Read-only; closing deletes the temp file.
 *
 * The content sits in the same HorizontalPager the Files viewer uses: swiping steps
 * through the zip's previewable entries (the view model extracts each page on demand
 * and publishes it as the current preview), a page that is not the current preview yet
 * shows the preview's own loading state, and the current page keeps its exact previous
 * rendering — zoomable image, audio player, scrolling text.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ArchiveEntryPreviewOverlay(
    preview: ArchiveEntryPreview,
    // vc240: a switch is extracting the incoming entry; its name is
    // acknowledged over the old entry until it lands.
    archiveLoading: Boolean = false,
    archiveLoadingName: String? = null,
    // vc240 item 5: identity anchor for entry playback/resume.
    archiveFileId: String? = null,
    pagerCount: Int,
    pagerPosition: Int,
    pagerResyncCount: Int,
    /** vc270: containing folder/archive name for the header count. */
    archiveFolderName: String = "",
    onPageSelected: (Int) -> Unit,
    onStepVideo: (Int) -> Unit = {},
    videoQueuePosition: Int = -1,
    videoQueueLastIndex: Int = -1,
    onPlayVideo: () -> Unit = {},
    onDownload: () -> Unit = {},
    onInfo: () -> Unit = {},
    // vc241: Share the open entry (extracted temp / text). Null hides it.
    onShare: (() -> Unit)? = null,
    // vc191 S2 (Note 7): opens the containing folder of the archive file
    // itself (see the call site); null hides the action.
    onOpenContainingFolder: (() -> Unit)? = null,
    storedTextScale: Float = 1f,
    onTextScaleChange: (Float) -> Unit = {},
    downloadBusy: Boolean = false,
    playerTheme: PlayerTheme = PlayerTheme.DARK,
    playerPillEnabled: Boolean = true,
    playerIconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    playerBackingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    playerCustomColors: String = "",
    playerTopRowButtons: String = "",
    playerPinchZoomEnabled: Boolean = true,
    playerPinchZoomKeepOpen: Boolean = true,
    doubleTapSeekSeconds: Int = 10,
    onDoubleTapSeekSecondsChange: (Int) -> Unit = {},
    dataSourceFactory: TelegramDataSourceFactory,
    onDismiss: () -> Unit,
    /** vc219: the Settings player style and the pager's queue labels —
     * a settled AUDIO entry renders the same alternate (Limusic-style)
     * player the Files and local routes render when a style is picked
     * (archiveEntryUsesAltPlayer decides; stock stays the default). */
    playerStyle: String = PlayerStyle.STOCK,
    /** vc235: the Settings video-player theme ("" = stock, "ARC"). */
    videoPlayerStyle: String = "",
    queueItems: List<String> = emptyList(),
    /** vc200 Item 8: the same background-playback preference the main
     * viewer passes — the in-zip player previously got the default
     * (false) regardless of the Settings toggle. */
    allowBackgroundPlayback: Boolean = false,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    allowPictureInPicture: Boolean = true,
    onPictureInPictureChange: (Boolean) -> Unit = {},
    // vc238: floating window switch, threaded to the video player.
    floatingWindow: Boolean = true,
    onFloatingWindowChange: (Boolean) -> Unit = {},
    /** vc202 W2 note 3(d): the persisted show/hide lyrics choice + writer. */
    lyricsVisible: Boolean = true,
    onLyricsVisibleChange: (Boolean) -> Unit = {},
    lyricsSyncOffsetMs: Long = 0L,
    lyricsGlobalOffsetMs: Long = lyricsSyncOffsetMs,
    onLyricsSyncOffsetChange: (Long) -> Unit = {},
    lyricsTextScale: Float = 1.0f,
    lyricsFontWeight: String = "SemiBold",
    lyricsFontFamily: String = "Sans",
    onLyricsTextScaleChange: (Float) -> Unit = {},
    queueAutoplay: Boolean = true,
    onQueueAutoplayChange: (Boolean) -> Unit = {},
    adaptColorsToArtwork: Boolean = true,
    /** vc211: the lyrics view's manual source picker (enabled labels + pick). */
    lyricsSourceOptions: List<String> = emptyList(),
    onLyricsSourcePick: (String) -> Unit = {},
    lyricsPickerState: LyricsPickerUiState = LyricsPickerUiState(),
    lyricsPickerActions: LyricsPickerActions = LyricsPickerActions(),
    /** vc215: romanization language toggles, threaded to the player. */
    lyricsRomanizationLanguages: Set<String> = emptySet(),
    playbackShuffle: Boolean = false,
    playbackRepeatAll: Boolean = false,
    onPlaybackModesChange: (Boolean, Boolean) -> Unit = { _, _ -> },
    /** Note 37: lyrics state for the in-zip audio branch (null hides the chip). */
    lyricsState: LyricsState? = null,
    /**
     * Note 37 glue (S17): loads lyrics for a playing in-zip audio entry —
     * the caller composes the temp-file read with the archive's `.lrc`
     * companion lookup. Suspends because the companion lookup is a store
     * read; invoked from the audio branch's LaunchedEffect.
     */
    onLoadArchiveLyrics: suspend (ArchiveEntryPreview.Audio) -> Unit = {}
) {
    // vc238 item 12: one session for the overlay's whole life, not
    // per entry — remember(preview) reset shuffle/repeat (and would
    // reset the shuffle history) on every entry change, so shuffle
    // only ever worked for a single step. Closing the overlay
    // discards it, exactly like the Files pager's session.
    val overlaySession = remember {
        PlayerSession().apply {
            onPlaybackModesChanged = onPlaybackModesChange
        }
    }
    LaunchedEffect(playbackShuffle, playbackRepeatAll) {
        overlaySession.seedPlaybackModes(playbackShuffle, playbackRepeatAll)
    }
    // vc191 S2: the in-zip header overflow's expanded state (hoisted so the
    // remember call is unconditional).
    var showArchiveOverflow by remember { mutableStateOf(false) }
    // vc186 A3: the in-zip surfaces own a real controls-visibility state.
    // Before this, the in-zip MediaPlayer calls passed neither
    // controlsVisible nor onControlsVisibilityChanged, so the player used
    // its defaults — a constant `true` and a no-op callback — and a tap
    // (which notifies !visible) could never hide anything: "hide controls"
    // was broken in in-zip video (and audio, and the image viewer's own
    // control row, which also got the defaults). Now every in-zip media
    // surface shares this state and tap toggles it, like the main viewer.
    var overlayControlsVisible by remember { mutableStateOf(true) }
    // vc184 P5: the in-zip text viewer shares the normal viewer's persisted
    // text scale (and its save path), so a size set in either place is the
    // size in both. Buttons step it.
    // vc188 Note 5: the Text branch below now wires the SAME shared pinch
    // holder the normal route uses (rememberTextPinchModifiers), settling
    // into this same overlayTextScale — before this, the branch had no
    // pinch modifier at all and two-finger gestures were never collected.
    var overlayTextScale by remember { mutableFloatStateOf(storedTextScale) }
    LaunchedEffect(storedTextScale) {
        if (storedTextScale != overlayTextScale) overlayTextScale = storedTextScale
    }
    LaunchedEffect(overlayTextScale) {
        if (overlayTextScale != storedTextScale) {
            delay(TEXT_SCALE_SAVE_DELAY_MS.milliseconds)
            onTextScaleChange(overlayTextScale)
        }
    }
    // vc237: the in-zip small-document browser zoom (DocZoom.kt), hoisted
    // here so the zoom pill below the pager steps the same state the
    // Text branch renders. Keyed by entry (switching entries returns to
    // fit); overlayTextScale stays the base text size. The large-entry
    // route keeps the font-settle pinch (DocZoom.kt honest limit) and
    // HTML entries keep stepping overlayTextScale exactly as before.
    val overlayDocZoom = rememberDocZoomState(
        key = (preview as? ArchiveEntryPreview.Text)?.entryIndex ?: -1,
        baseScale = overlayTextScale
    )
    // vc260 slice C: the settled document entry registers its
    // go-to-top/bottom into this overlay's header (the Files
    // route's pattern, separate holder — the Files top bar under
    // the overlay keeps its own page's registration).
    var overlayGoToActions by remember { mutableStateOf<DocGoToActions?>(null) }
    val overlayGoToRegistrar = remember {
        docGoToRegistrar({ overlayGoToActions }, { overlayGoToActions = it })
    }
    // vc265 document Find in the overlay header (same pattern).
    var overlayFindController by remember {
        mutableStateOf<DocFindController?>(null)
    }
    val overlayFindRegistrar = remember {
        docFindRegistrar(
            { overlayFindController }, { overlayFindController = it }
        )
    }
    val overlayScope = rememberCoroutineScope()
    val overlayDocZoomGoToActions = remember(overlayDocZoom, overlayScope) {
        DocGoToActions(
            goToTop = { overlayDocZoom.goToTop(overlayScope) },
            goToBottom = { overlayDocZoom.goToBottom(overlayScope) }
        )
    }
    val overlayDocZoomBranch = preview is ArchiveEntryPreview.Text &&
        !preview.isHtml && !isLargeText(preview.text)
    DisposableEffect(overlayDocZoomBranch, overlayGoToRegistrar, overlayDocZoomGoToActions) {
        if (overlayDocZoomBranch) {
            overlayGoToRegistrar.register(overlayDocZoomGoToActions)
        }
        onDispose { overlayGoToRegistrar.unregister(overlayDocZoomGoToActions) }
    }
    val pagerState = rememberPagerState(
        initialPage = pagerPosition,
        pageCount = { pagerCount }
    )
    // A settled swipe is reported once; the view model extracts that entry and only
    // then moves pagerPosition, so this also scrolls the pager if a step was refused
    // or the user swiped back to the page already shown.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page -> onPageSelected(page) }
    }
    // vc212: a settled HTML entry is composed directly in the overlay
    // Box below, not inside the pager (see the Box body) — while it is
    // settled the pager is not composed at all, so the resync effect
    // must not drive a pager that does not exist; when a non-HTML entry
    // settles again the pager is recomposed and this effect (re-keyed
    // on the flag) resyncs it to the published position as before.
    val overlayHtmlDirect = archiveHtmlComposedDirectly(preview)
    // vc240: host-overlay state for the direct HTML route; keyed by
    // entry so each document starts un-finished again.
    var htmlPageFinished by remember(preview.entryIndex) { mutableStateOf(false) }
    // Keyed on the resync count as well as the position: a failed or refused step
    // never changes pagerPosition, so the count is what re-runs this effect and
    // scrolls the pager back to the published page after such a step.
    LaunchedEffect(pagerPosition, pagerResyncCount, overlayHtmlDirect) {
        if (!overlayHtmlDirect &&
            pagerState.currentPage != pagerPosition && !pagerState.isScrollInProgress
        ) {
            pagerState.scrollToPage(pagerPosition)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // vc212: smart-cast form of the overlayHtmlDirect gate (the
        // gate function decides; this cast only recovers the Text
        // fields for the composition below and is null exactly when
        // the gate is false).
        val directHtmlEntry = (preview as? ArchiveEntryPreview.Text)
            ?.takeIf { it.isHtml && overlayHtmlDirect }
        if (directHtmlEntry != null) {
            // vc212: a settled HTML entry is composed DIRECTLY here —
            // the standalone Files route's Box host shape, which is
            // phone-verified for arrival, interaction and copy — and
            // never inside the pager. The retraced vc211 in-archive
            // interaction crashes (16:05–16:09, five LayoutNode-owner
            // deaths) all place a detached child of HtmlPreview's
            // Column under the pager's MeasuredPage.place, after a
            // recomposition removed the FOCUSED WebView's AndroidView
            // and the removal's focus relocation
            // (rootViewRequestFocus → Compose focus search →
            // remeasureSync) placed the pager's stale measured page.
            // With no pager there is no MeasuredPage to re-place, and
            // an entry switch removes the WebView by plain
            // recomposition — the Files route's proven path. Keyed by
            // entry exactly as the old in-pager branch was (vc188
            // Note 14), so each document still gets a fresh WebView.
            // No swipe is lost: the pager already refused user scroll
            // on HTML entries, and stepping stays on the header /
            // side-arrow onPageSelected path composed below.
            key(directHtmlEntry.entryIndex) {
                // vc219 (item B): NO side-arrow inset here either —
                // the vc218 item-E inset is removed at Pranto's order
                // (see the standalone route above for the field
                // evidence). The vc212 composition shape (direct in
                // this Box, keyed by entry, no pager) is unchanged and
                // the call is back to its exact vc217 shape.
                HtmlPreview(
                    html = directHtmlEntry.text,
                    truncated = directHtmlEntry.truncated,
                    textScale = overlayTextScale,
                    onPageFinished = { htmlPageFinished = true },
                    findRegistrar = overlayFindRegistrar
                )
            }
        } else {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            // vc188 Note 14: same rule as the Files pager — an HTML entry
            // locks user swipe (its WebView scrolls itself); the overlay's
            // header steppers and the resync scroll-back below are
            // programmatic and are not gated by this flag.
            // vc228: a PDF entry locks the same way (same PdfPreview,
            // same selection) — see archivePagerUserScrollEnabled.
            userScrollEnabled = archivePagerUserScrollEnabled(preview),
            modifier = Modifier.fillMaxSize()
        ) { page ->
            if (neighbourPageShowsLoading(
                    isSettledPage = viewerPageShowsChrome(page, pagerPosition, pagerCount)
                )
            ) {
                // vc240: neighbour entry acknowledges the switch with
                // its own name + spinner as it slides in, never blank;
                // the zoom pill and header below are composed once,
                // outside the pager.
                FileLoading(
                    state = FileLoadingState(
                        stage = LoadingStage.EXTRACTING,
                        name = queueItems.getOrNull(page)
                    )
                )
            } else {
                when (preview) {
                    is ArchiveEntryPreview.Image -> ZoomableImage(
                        model = File(preview.path),
                        contentDescription = preview.name,
                        modifier = Modifier.fillMaxSize(),
                        controlsVisible = overlayControlsVisible,
                        onTap = {
                            overlayControlsVisible =
                                toggledControlsVisible(overlayControlsVisible)
                        },
                        // vc225 ITEM 2: this host shares the same
                        // bottom control bar, so its Download moves
                        // here too (out of the overlay header below),
                        // keeping the header's !downloadBusy gating.
                        onDownload = onDownload,
                        downloadEnabled = !downloadBusy,
                        // vc230 amendment: File info joins this bar
                        // too — the same entry-info action the overlay
                        // header carries. Trash/favourite have no
                        // in-archive action (the ZIP is never
                        // modified), so they are not invented here.
                        onShowInfo = onInfo
                    )

                    is ArchiveEntryPreview.Audio -> {
                        // Note 37: in-zip lyrics — the entry already plays
                        // from an extracted temp file, so its tag block is
                        // read from that file's head, never a re-download.
                        // Note 37 glue (S17): the load is composed by the
                        // caller with the same-name `.lrc` companion entry
                        // inside the archive (synced source when present,
                        // embedded synced lyrics still win — the priority
                        // the ViewModel's reader already implements).
                        LaunchedEffect(preview.entryIndex, preview.path) {
                            onLoadArchiveLyrics(preview)
                        }
                        // vc219: the Player-style branch reaches the
                        // in-zip route too — a settled audio entry
                        // renders the chosen alternate player, wired to
                        // the overlay pager's own sequence exactly the
                        // way the Files route wires its pager (linear
                        // step, shuffle draw, repeat-all wrap, the
                        // pager's names as the queue), through the same
                        // onPageSelected path the header steppers and
                        // side arrows already use.
                        // vc238 item 12: ONE step wiring for both the
                        // alternate and stock calls — the stock in-zip
                        // audio player previously received no transport
                        // callbacks at all, so its Previous/Next were
                        // dead buttons and it never auto-advanced.
                        // Previous pops the shuffle history; a shuffle
                        // Next/auto-advance pushes the entry it leaves.
                        val stepToNextEntry: () -> Unit = {
                            val target = nextQueueTarget(
                                position = pagerPosition,
                                count = pagerCount,
                                shuffle = overlaySession.shuffle,
                                repeatAll = overlaySession.repeatAll,
                                candidate = if (pagerCount > 1) {
                                    Random.nextInt(pagerCount - 1)
                                } else {
                                    0
                                }
                            )
                            if (target != null) {
                                if (overlaySession.shuffle && pagerCount > 1) {
                                    overlaySession.pushShuffleHistory(pagerPosition)
                                }
                                onPageSelected(target)
                            }
                        }
                        // Bug-hunt H1: track-end honours queue
                        // Autoplay; manual Next (stepToNextEntry)
                        // always works. Repeat-one loops in-player.
                        val finishedEntry: () -> Unit = {
                            if (queueAutoplay) stepToNextEntry()
                        }
                        val stepToPreviousEntry: () -> Unit = {
                            overlaySession.previousFileTarget(
                                current = pagerPosition,
                                count = pagerCount,
                                repeatAll = overlaySession.repeatAll
                            )?.let(onPageSelected)
                        }
                        val selectArchiveEntry: (Int) -> Unit = { index ->
                            if (index in 0 until pagerCount) {
                                // vc238 item 12: a queue pick while
                                // shuffle is on leaves this entry the
                                // same way a shuffle Next does.
                                if (overlaySession.shuffle &&
                                    index != pagerPosition
                                ) {
                                    overlaySession.pushShuffleHistory(
                                        pagerPosition
                                    )
                                }
                                onPageSelected(index)
                            }
                        }
                        val archiveHasPrevious = pagerPosition > 0 ||
                            (overlaySession.repeatAll && pagerCount > 1) ||
                            overlaySession.hasShuffleHistory(pagerPosition, pagerCount)
                        val archiveHasNext = pagerPosition < pagerCount - 1 ||
                            (overlaySession.shuffle && pagerCount > 1) ||
                            (overlaySession.repeatAll && pagerCount > 1)
                        if (archiveEntryUsesAltPlayer(preview, playerStyle)) {
                            AltAudioPlayer(
                                style = playerStyle,
                                content = PreviewContent.LocalMedia(
                                    preview.path,
                                    isAudio = true
                                ),
                                title = preview.name,
                                fileId = archiveEntryPlaybackId(archiveFileId, preview.entryIndex, preview.name),
                                dataSourceFactory = dataSourceFactory,
                                isActivePage = true,
                                onPreviousFile = stepToPreviousEntry,
                                onNextFile = stepToNextEntry,
                                hasPreviousFile = archiveHasPrevious,
                                hasNextFile = archiveHasNext,
                                queueItems = queueItems,
                                currentQueueIndex = pagerPosition,
                                folderName = archiveFolderName,
                                onSelectQueueItem = selectArchiveEntry,
                                onPlaybackFinished = finishedEntry,
                                allowBackgroundPlayback = allowBackgroundPlayback,
                                onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                                onBack = onDismiss,
                                // vc235 Arc: archive entries have no
                                // favourite/share/rename/delete record;
                                // info is the one host action that
                                // exists here (ArchiveEntryInfoSheet).
                                onShowInfo = onInfo,
                                playerTheme = playerTheme,
                                playerPillEnabled = playerPillEnabled,
                                playerBackingStrength = playerBackingStrength,
                                playerCustomColors = playerCustomColors,
                                doubleTapSeekSeconds = doubleTapSeekSeconds,
                                onDoubleTapSeekSecondsChange = onDoubleTapSeekSecondsChange,
                                onLyricsVisibleChange = onLyricsVisibleChange,
                                onLyricsSyncOffsetChange = onLyricsSyncOffsetChange,
                                session = overlaySession,
                                lyricsState = lyricsState,
                                lyricsVisible = lyricsVisible,
                                lyricsSyncOffsetMs = lyricsSyncOffsetMs,
                                lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
                            lyricsTextScale = lyricsTextScale,
                            lyricsFontWeight = lyricsFontWeight,
                            lyricsFontFamily = lyricsFontFamily,
                            onLyricsTextScaleChange =
                                onLyricsTextScaleChange,
                            queueAutoplay = queueAutoplay,
                            onQueueAutoplayChange = onQueueAutoplayChange,
                                adaptColorsToArtwork =
                                    adaptColorsToArtwork,
                                lyricsSourceOptions = lyricsSourceOptions,
                                onLyricsSourcePick = onLyricsSourcePick,
                                lyricsPickerState = lyricsPickerState,
                                lyricsPickerActions = lyricsPickerActions,
                                lyricsRomanizationLanguages = lyricsRomanizationLanguages
                            )
                        } else {
                        MediaPlayer(
                            content = PreviewContent.LocalMedia(preview.path, isAudio = true),
                            title = preview.name,
                            fileId = archiveEntryPlaybackId(archiveFileId, preview.entryIndex, preview.name),
                            dataSourceFactory = dataSourceFactory,
                            isActivePage = true,
                            onPreviousFile = stepToPreviousEntry,
                            onNextFile = stepToNextEntry,
                            hasPreviousFile = archiveHasPrevious,
                            hasNextFile = archiveHasNext,
                            queueItems = queueItems,
                            currentQueueIndex = pagerPosition,
                                folderName = archiveFolderName,
                            onSelectQueueItem = selectArchiveEntry,
                            onPlaybackFinished = finishedEntry,
                            controlsVisible = overlayControlsVisible,
                            onControlsVisibilityChanged = { overlayControlsVisible = it },
                            allowBackgroundPlayback = allowBackgroundPlayback,
                            onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                            allowPictureInPicture = allowPictureInPicture,
                            onPictureInPictureChange = onPictureInPictureChange,
                            floatingWindow = floatingWindow,
                            onFloatingWindowChange = onFloatingWindowChange,
                            playerTheme = playerTheme,
                            playerPillEnabled = playerPillEnabled,
                            playerIconColor = playerIconColor,
                            playerBackingStrength = playerBackingStrength,
                            playerCustomColors = playerCustomColors,
                            playerTopRowButtons = playerTopRowButtons,
                            playerPinchZoomEnabled = playerPinchZoomEnabled,
                            playerPinchZoomKeepOpen = playerPinchZoomKeepOpen,
                            doubleTapSeekSeconds = doubleTapSeekSeconds,
                            onDoubleTapSeekSecondsChange = onDoubleTapSeekSecondsChange,
                            onDownload = onDownload,
                            videoPlayerStyle = videoPlayerStyle,
                            onBack = onDismiss,
                            onShowInfo = onInfo,
                            session = overlaySession,
                            lyricsState = lyricsState,
                            lyricsVisible = lyricsVisible,
                            onLyricsVisibleChange = onLyricsVisibleChange,
                            lyricsSyncOffsetMs = lyricsSyncOffsetMs,
                            lyricsGlobalOffsetMs = lyricsGlobalOffsetMs,
                            onLyricsSyncOffsetChange = onLyricsSyncOffsetChange,
                            // vc268 guardian HIGH-2 remainder: stock
                            // branch gets the same Aa/Autoplay values
                            // and writers as the Alt branch above;
                            // without them MediaPlayer defaults (1.0f /
                            // true / {}) made both controls dead in
                            // archive songs. Adapt-colours has no
                            // stock surface.
                            lyricsTextScale = lyricsTextScale,
                            lyricsFontWeight = lyricsFontWeight,
                            lyricsFontFamily = lyricsFontFamily,
                            onLyricsTextScaleChange = onLyricsTextScaleChange,
                            queueAutoplay = queueAutoplay,
                            onQueueAutoplayChange = onQueueAutoplayChange,
                            lyricsSourceOptions = lyricsSourceOptions,
                            onLyricsSourcePick = onLyricsSourcePick,
                            lyricsPickerState = lyricsPickerState,
                            lyricsPickerActions = lyricsPickerActions,
                            lyricsRomanizationLanguages = lyricsRomanizationLanguages
                        )
                        }
                    }

                    // vc218 ITEM B: the in-archive header band is
                    // 56.dp below the status bar (48.dp back button +
                    // 2 x 4.dp vertical padding) and opaque (vc214) —
                    // the PDF viewer's Engine row clears exactly that.
                    is ArchiveEntryPreview.Pdf -> PdfPreview(
                        path = preview.path,
                        // vc260 slice C: status + overlay header.
                        chromeTopPadding = with(LocalDensity.current) {
                            WindowInsets.statusBars.getTop(this).toDp()
                        } + ArchiveOverlayHeaderHeight,
                        goToRegistrar = overlayGoToRegistrar,
                        findRegistrar = overlayFindRegistrar
                    )

                    // In-archive video (vc181 B11): the audio branch with
                    // isAudio = false — the same existing player, fed the
                    // verified temp extraction as a plain local file.
                    is ArchiveEntryPreview.Video -> MediaPlayer(
                        content = PreviewContent.LocalMedia(preview.path, isAudio = false),
                        title = preview.name,
                        fileId = archiveEntryPlaybackId(archiveFileId, preview.entryIndex, preview.name),
                        dataSourceFactory = dataSourceFactory,
                        isActivePage = true,
                        // Prev/next step through the archive's video queue
                        // (vc182) via the player's existing SkipPrevious /
                        // SkipNext buttons — not the swipe pager, which
                        // videos stay out of. No onPlaybackFinished: finishing
                        // a video does not auto-advance.
                        // vc238 item 12: the targets come from the shared
                        // queue rules (shuffle history pop, repeat-all
                        // wrap, shuffle draw with history push) exactly
                        // like audio; a plain linear step keeps the
                        // onStepVideo path, wrap/shuffle/history land
                        // through onPageSelected on the same unified
                        // sequence (vc183).
                        onPreviousFile = {
                            val target = overlaySession.previousFileTarget(
                                current = pagerPosition,
                                count = pagerCount,
                                repeatAll = overlaySession.repeatAll
                            )
                            when {
                                target == null -> Unit
                                target == pagerPosition - 1 -> onStepVideo(-1)
                                else -> onPageSelected(target)
                            }
                        },
                        onNextFile = {
                            val target = nextQueueTarget(
                                position = pagerPosition,
                                count = pagerCount,
                                shuffle = overlaySession.shuffle,
                                repeatAll = overlaySession.repeatAll,
                                candidate = if (pagerCount > 1) {
                                    Random.nextInt(pagerCount - 1)
                                } else {
                                    0
                                }
                            )
                            if (target != null) {
                                if (overlaySession.shuffle && pagerCount > 1) {
                                    overlaySession.pushShuffleHistory(pagerPosition)
                                }
                                if (target == pagerPosition + 1) {
                                    onStepVideo(+1)
                                } else {
                                    onPageSelected(target)
                                }
                            }
                        },
                        hasPreviousFile = pagerPosition > 0 ||
                            (overlaySession.repeatAll && pagerCount > 1) ||
                            overlaySession.hasShuffleHistory(pagerPosition, pagerCount),
                        hasNextFile = pagerPosition < pagerCount - 1 ||
                            (overlaySession.shuffle && pagerCount > 1) ||
                            (overlaySession.repeatAll && pagerCount > 1),
                        queueItems = queueItems,
                        currentQueueIndex = pagerPosition,
                                folderName = archiveFolderName,
                        onSelectQueueItem = { index ->
                            if (index in 0 until pagerCount) {
                                if (overlaySession.shuffle &&
                                    index != pagerPosition
                                ) {
                                    overlaySession.pushShuffleHistory(
                                        pagerPosition
                                    )
                                }
                                onPageSelected(index)
                            }
                        },
                        // vc186 A3: the actual fix for "hide controls broken
                        // in in-zip videos" — real visibility state in, real
                        // change callback out (see overlayControlsVisible).
                        controlsVisible = overlayControlsVisible,
                        onControlsVisibilityChanged = { overlayControlsVisible = it },
                        allowBackgroundPlayback = allowBackgroundPlayback,
                        onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                        allowPictureInPicture = allowPictureInPicture,
                        onPictureInPictureChange = onPictureInPictureChange,
                        floatingWindow = floatingWindow,
                        onFloatingWindowChange = onFloatingWindowChange,
                        playerTheme = playerTheme,
                        playerPillEnabled = playerPillEnabled,
                        playerIconColor = playerIconColor,
                        playerBackingStrength = playerBackingStrength,
                        playerCustomColors = playerCustomColors,
                        playerTopRowButtons = playerTopRowButtons,
                        playerPinchZoomEnabled = playerPinchZoomEnabled,
                        playerPinchZoomKeepOpen = playerPinchZoomKeepOpen,
                        doubleTapSeekSeconds = doubleTapSeekSeconds,
                        onDoubleTapSeekSecondsChange = onDoubleTapSeekSecondsChange,
                        onDownload = onDownload,
                        // vc235 Arc video theme; host actions stay
                        // null on this route except info (see the
                        // audio branch above).
                        videoPlayerStyle = videoPlayerStyle,
                        onBack = onDismiss,
                        onShowInfo = onInfo,
                        session = overlaySession
                    )

                    is ArchiveEntryPreview.VideoPlaceholder -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(previewContentPadding()),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // vc183/vc184 A5: a settled-on video page shows this
                        // placeholder as its loading state — extraction (with
                        // the free-space preflight) starts on its own once
                        // the page has stayed settled, and Play remains as
                        // the tap that starts it immediately.
                        Text(
                            text = preview.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = Formatters.bytes(preview.sizeBytes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = space.sm, bottom = 20.dp)
                        )
                        // vc208: this placeholder IS the video entry's
                        // loading state (extraction starts on settle, or on
                        // Play), but it rendered as a static screen — name,
                        // size, Play, nothing moving — so a loading entry
                        // looked stuck ("will it load or will it not?").
                        // The spinner + label are part of this state, so
                        // they show exactly while the placeholder is the
                        // published preview and disappear when the Video
                        // state (or an error) replaces it. No timer, no
                        // extraction change — presentation only.
                        // vc240: shared inline form, plain stage words.
                        InlineLoading(
                            stage = LoadingStage.EXTRACTING,
                            modifier = Modifier.padding(bottom = 20.dp)
                        )
                        Button(onClick = onPlayVideo) {
                            Text(text = stringResource(Res.string.player_play))
                        }
                    }

                    is ArchiveEntryPreview.Text -> if (preview.isHtml) {
                        // vc212: unreachable for a settled entry — an HTML
                        // entry is composed directly in the overlay Box
                        // (see overlayHtmlDirect above) and the pager is
                        // not composed at all. Kept so the pager's `when`
                        // stays exhaustive over the same branch shape if
                        // the host policy ever changes.
                        // The WebView scrolls itself; it must not sit inside the
                        // scrolling text column below.
                        // vc188 Note 14: keyed by entry, so each document gets
                        // a fresh WebView (factory load, onRelease destroy)
                        // instead of reloading into the previous entry's
                        // WebView in this reused slot — no old document can
                        // ghost over the new one, and a stale rendererGone
                        // flag from a dead entry can never block this one.
                        key(preview.entryIndex) {
                            // vc208: the shared overlay text scale reaches
                            // the in-archive HTML viewer too (its zoom
                            // buttons are the Text ones below, now shown
                            // for HTML entries as well).
                            HtmlPreview(
                                html = preview.text,
                                truncated = preview.truncated,
                                textScale = overlayTextScale,
                                findRegistrar = overlayFindRegistrar
                            )
                        }
                    } else {
                        // vc188 Note 5: the shared pinch holder, keyed by
                        // entry. vc237: it now serves only the large-entry
                        // renderer below; small entries zoom on the
                        // DocZoomSurface transform (overlayDocZoom).
                        val entryPinch = rememberTextPinchModifiers(
                            key = preview.entryIndex,
                            currentScale = { overlayTextScale },
                            onSettle = { overlayTextScale = it }
                        )
                        // vc209 (1b): this overlay route is the one the
                        // vc208 Death-4 ANR actually travelled (side-arrow
                        // into the 1.1 MB teledrive-log.txt inside the ZIP):
                        // extraction ran on Dispatchers.IO, then the whole
                        // string was laid out as ONE Text in the scrolling
                        // Column below on the main thread. Large entries
                        // now take the same chunked lazy renderer as the
                        // Files route; small entries take the DocZoom
                        // surface below.
                        if (isLargeText(preview.text)) {
                            val largeOverlayContext = LocalContext.current
                            LargeTextPreview(
                                text = preview.text,
                                isMarkdown = preview.isMarkdown,
                                truncated = preview.truncated,
                                textScale = overlayTextScale,
                                pinch = entryPinch,
                                contentPadding = previewTextContentPadding(
                                    ArchiveOverlayHeaderHeight
                                ),
                                onOpenUrl = { url -> openUrl(largeOverlayContext, url) },
                                // The overlay's small path renders plain
                                // text with a bare Text (no link annotation);
                                // markdown ignores this flag (its own
                                // branch renders first, as above).
                                renderLinks = false,
                                topInsetPx = docTopInsetPx(ArchiveOverlayHeaderHeight),
                                bottomInsetPx = docBottomInsetPx(),
                                goToRegistrar = overlayGoToRegistrar,
                                findRegistrar = overlayFindRegistrar
                            )
                        } else {
                        val overlayContext = LocalContext.current
                        // vc237: same browser-grade transform zoom as
                        // the Files route — fixed layout, pinch/pan
                        // transform, selection glued inside the layer.
                        DocZoomSurface(
                            state = overlayDocZoom,
                            contentPadding = previewDocPagePadding(),
                            topInsetPx = docTopInsetPx(ArchiveOverlayHeaderHeight),
                            bottomInsetPx = docBottomInsetPx(),
                            findRegistrar = overlayFindRegistrar
                        ) {
                        // vc212: in-archive small documents get the
                        // same selection as the Files route — copy OUT
                        // of an archive document is Pranto's study
                        // workflow (editing inside the archive is
                        // impossible and accepted).
                        // vc214 (item 1): plain text here now goes
                        // through LinkedText, exactly like the Files
                        // route — before this it was a bare Text, so
                        // in-archive TXT links were not tappable at
                        // all and the two routes behaved differently;
                        // both now carry styled-span links with the
                        // observe-only tap observer.
                        // vc238 item 15: app-owned selection; notice
                        // outside selection, exact copy separators.
                        Column {
                            if (preview.isMarkdown) {
                                MarkdownText(
                                    text = preview.text,
                                    textScale = overlayTextScale,
                                    onOpenUrl = { url -> openUrl(overlayContext, url) }
                                )
                            } else {
                                SelectableSeparator("") {
                                    LinkedText(
                                        text = preview.text,
                                        style = plainTextViewerStyle(preview.name, overlayTextScale),
                                        linkColor = MaterialTheme.colorScheme.primary,
                                        onOpenUrl = { url -> openUrl(overlayContext, url) }
                                    )
                                }
                            }
                            if (preview.truncated) {
                                Text(
                                    text = stringResource(Res.string.preview_truncated_download_view),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        }
                        }
                    }
                }
            }
        }
        } // vc212: else — non-HTML entries keep the pager host above.
        // vc240 HTML host overlay: sibling over the direct HTML route
        // only; the vc212 composition shape above is unchanged, and
        // the side arrows + header composed below stay reachable.
        if (directHtmlEntry != null) {
            val showHtmlLoading = rememberLoadingVisible(
                loading = htmlHostShowsLoading(htmlPageFinished),
                immediate = false, // vc247: no guaranteed Preparing flash on cached revisit
                key = directHtmlEntry.entryIndex
            )
            if (showHtmlLoading) {
                FileLoadingOverlay(
                    state = FileLoadingState(
                        stage = LoadingStage.RENDERING,
                        name = directHtmlEntry.name
                    ),
                    scrim = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                )
            }
        }
        // vc240 archive switch: the incoming entry's name + stage over
        // the old entry (the flag the ViewModel always set but no UI
        // rendered). Arrows + header below compose after this, so
        // back/stepping stay reachable; system back is untouched.
        if (archiveSwitchShowsLoading(archiveLoading, hasCurrentPreview = true)) {
            FileLoadingOverlay(
                state = FileLoadingState(
                    stage = LoadingStage.EXTRACTING,
                    name = archiveLoadingName
                )
            )
        }
        // vc208 NAV: in-viewer Previous/Next side arrows over the overlay
        // pager, stepping through the SAME onPageSelected path the header
        // < > pair and a settled swipe use (viewerStepTarget, linear, no
        // wrap). Visibility follows the header's own rule —
        // archiveOverlayHeaderVisible: media entries show/hide the arrows
        // with overlayControlsVisible, every other entry keeps them
        // always. That is what gives PDF entries working arrows at last:
        // a PDF entry's header never hides, so its arrows are always
        // composed while it is settled, and because they are small edge
        // targets composed only while visible, they never consume the
        // PDF page's own pan/pinch gestures.
        // vc209 ITEM 3: this overlay exists only while an entry preview
        // is open (the call site gates on state.archivePreview != null),
        // so its page kind is ARCHIVE_ENTRY — a file IS open here, and the
        // arrows keep the vc208 rule. The archive landing/folder-list
        // pages live in the Files pager underneath, never in this
        // overlay, and are gated there (sideArrowsPageKind).
        ViewerSideArrows(
            // vc235: Arc video carries its own prev/next — no edge
            // arrows over it (the Files-route rule, archive twin).
            // vc237: Arc audio likewise (cover swipe + pill prev/next).
            visible = sideArrowsVisible(
                SideArrowsPageKind.ARCHIVE_ENTRY,
                archiveOverlayHeaderVisible(preview, overlayControlsVisible)
            ) && !archiveEntryUsesArcVideo(preview, videoPlayerStyle) &&
                !archiveEntryUsesArcAudio(preview, playerStyle) &&
                // vc265: in-zip audio entries likewise never show
                // corner arrows (transport + swipe remain).
                archiveAudioSideArrowsVisible(
                    isAudioEntry = preview is ArchiveEntryPreview.Audio,
                    controlsVisible = true
                ),
            hasPrevious = viewerHasPreviousFile(pagerPosition),
            hasNext = viewerHasNextFile(pagerPosition, pagerCount),
            onPrevious = {
                viewerStepTarget(pagerPosition, pagerCount, -1)?.let(onPageSelected)
            },
            onNext = {
                viewerStepTarget(pagerPosition, pagerCount, 1)?.let(onPageSelected)
            }
        )
        // vc208: HTML text entries get the zoom buttons too (before this
        // they were excluded — the WebView had no zoom at all).
        // vc237 split, mirroring the Files route: HTML and large entries
        // step the persisted base text size; small document entries step
        // the DocZoom transform, showing the total.
        if (preview is ArchiveEntryPreview.Text) {
            if (!preview.isHtml && !isLargeText(preview.text)) {
                DocZoomButtons(
                    state = overlayDocZoom,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(space.lg)
                )
            } else {
                TextZoomButtons(
                    scale = overlayTextScale,
                    onZoomIn = {
                        overlayTextScale = if (isLargeText(preview.text)) {
                            largeTextLadderTotal(overlayTextScale, true)
                        } else {
                            textZoomIn(overlayTextScale)
                        }
                    },
                    onZoomOut = {
                        overlayTextScale = if (isLargeText(preview.text)) {
                            largeTextLadderTotal(overlayTextScale, false)
                        } else {
                            textZoomOut(overlayTextScale)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(space.lg),
                    // Large text only: HTML keeps today's pill exactly.
                    roundPercent = isLargeText(preview.text),
                    onPercentTap = if (isLargeText(preview.text)) {
                        { overlayTextScale = 1f }
                    } else {
                        null
                    }
                )
            }
        }
        // vc188 Note 10: the header hides and returns with the overlay's
        // controls, exactly like the normal route's TopAppBar follows
        // chromeShown — media entries follow overlayControlsVisible, other
        // entries always keep the header (archiveOverlayHeaderVisible). The
        // align modifier moves to the wrapper, mirroring the normal route.
        // vc219: on an alternate-style AUDIO entry the alt player renders
        // its own header (back included, wired to onDismiss), so this
        // stock header stands down — the same altPlayerOwnsChrome rule
        // the Files route applies to its TopAppBar, decided by the same
        // archiveEntryUsesAltPlayer call that picks the player branch.
        AnimatedVisibility(
            visible = archiveOverlayHeaderVisible(preview, overlayControlsVisible) &&
                !archiveEntryUsesAltPlayer(preview, playerStyle) &&
                !archiveEntryUsesArcVideo(preview, videoPlayerStyle),
            enter = slideInVertically { height -> -height } + fadeIn(),
            exit = slideOutVertically { height -> -height } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
        Surface(
            // vc214 ghost-bleed fix: same overlay-over-content geometry as the
            // main preview bar above — opaque, so an in-zip entry's content can
            // never bleed through this header band at 8%.
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    // Top-only insets (vc182): the full systemBars padding also
                    // added the bottom navigation inset, making this band tall
                    // enough to cover the media player's own top control row
                    // (statusBarsPadding + the 64dp top bar) — the player's
                    // Fit/subtitles/PiP/Lock/⋮ row rendered greyed underneath
                    // this surface and its taps were eaten by it.
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top))
                    .padding(horizontal = space.xs, vertical = space.xs)
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(Res.string.common_back)
                    )
                }
                val overlayFind = overlayFindController
                if (overlayFind != null && overlayFind.open) {
                    DocFindBar(
                        overlayFind,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preview.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (pagerCount > 1) {
                        Text(
                            text = fileCountLabel(
                                pagerPosition, pagerCount, archiveFolderName
                            ) ?: "${pagerPosition + 1}/$pagerCount",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                }
                // vc186 A11: Previous/Next entry in the in-zip header too —
                // same linear sequence as the counter under the name, same
                // end behaviour (disabled, no wrap), stepping through the
                // same onPageSelected path a settled swipe uses.
                // vc209 ITEM 3: on entry pages this pair duplicates the
                // edge pair exactly (same sequence, same step path), and
                // the screen showed both at once (vc208 field test §4.1).
                // Pranto's chosen pair is the edge-centred one, so the
                // header pair is suppressed whenever the edge arrows are
                // active (archiveHeaderStepPairVisible); it returns only
                // if the edge arrows ever become inactive on an entry
                // page. Archive LIST pages are unaffected — this header
                // exists only over an open entry, and the Files top bar's
                // pair there is Drive navigation and stays.
                if (pagerCount > 1 && archiveHeaderStepPairVisible(
                        preview, overlayControlsVisible, pagerPosition, pagerCount
                    )
                ) {
                    IconButton(
                        onClick = {
                            viewerStepTarget(pagerPosition, pagerCount, -1)
                                ?.let(onPageSelected)
                        },
                        enabled = viewerHasPreviousFile(pagerPosition)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = stringResource(Res.string.preview_previous)
                        )
                    }
                    IconButton(
                        onClick = {
                            viewerStepTarget(pagerPosition, pagerCount, 1)
                                ?.let(onPageSelected)
                        },
                        enabled = viewerHasNextFile(pagerPosition, pagerCount)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(Res.string.preview_next)
                        )
                    }
                }
                // vc260 slice C: document go-to-top/bottom. On a
                // document entry (Pdf/Text, the only ones that
                // register) back + title + go-to pair + download +
                // info + share + overflow would cramp the title to
                // nothing on a phone, so download/info/share move
                // into the overflow for exactly those entries —
                // same actions, same gating, one tap deeper.
                // Media entries keep their header icons unchanged.
                val docGoTo = overlayGoToActions
                // vc265: Find registers on HTML entries too (no
                // go-to there) — the same anti-cramp move applies.
                val docHeader = docGoTo != null || overlayFind != null
                if (overlayFind == null || !overlayFind.open) {
                    overlayFind?.let { DocFindButton(it) }
                    if (docGoTo != null) {
                        DocGoToButtons(docGoTo)
                    }
                }
                // vc225 ITEM 2: for IMAGE entries the overlay
                // header's Download icon is removed — the action now
                // sits in ZoomableImage's bottom control bar (same
                // onDownload, same !downloadBusy gating). Non-image
                // entries have no such bar, so their header button
                // stays exactly as before (document entries: in the
                // overflow below, vc260 slice C).
                if (!docHeader && preview !is ArchiveEntryPreview.Image) {
                    IconButton(onClick = onDownload, enabled = !downloadBusy) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = stringResource(Res.string.common_download)
                        )
                    }
                }
                if (!docHeader) {
                    IconButton(onClick = onInfo) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = stringResource(Res.string.preview_file_info)
                        )
                    }
                    if (onShare != null) {
                        IconButton(onClick = onShare) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = stringResource(Res.string.common_share)
                            )
                        }
                    }
                }
                // vc191 S2 (Note 7): the in-zip header had no file menu at
                // all; this overflow carries the one Drive-side file action
                // that applies to an entry preview — "Open containing
                // folder" of the archive file. vc260 slice C: on
                // document entries it also carries download/info/
                // share (moved out of the cramped header row), so
                // it shows whenever either applies.
                if (onOpenContainingFolder != null || docHeader) {
                    Box {
                        IconButton(onClick = { showArchiveOverflow = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(Res.string.common_actions)
                            )
                        }
                        DropdownMenu(
                            expanded = showArchiveOverflow,
                            onDismissRequest = { showArchiveOverflow = false }
                        ) {
                            if (docHeader) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(Res.string.common_download))
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Download,
                                            contentDescription = null
                                        )
                                    },
                                    enabled = !downloadBusy,
                                    onClick = {
                                        showArchiveOverflow = false
                                        onDownload()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(Res.string.preview_file_info))
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Info,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showArchiveOverflow = false
                                        onInfo()
                                    }
                                )
                                if (onShare != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(Res.string.common_share))
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.Share,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showArchiveOverflow = false
                                            onShare()
                                        }
                                    )
                                }
                            }
                            if (onOpenContainingFolder != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(stringResource(Res.string.search_open_folder))
                                    },
                                    onClick = {
                                        showArchiveOverflow = false
                                        onOpenContainingFolder()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * How the archive kind reads in prose (vc191 S10 rider): the format labels
 * are upper-case codes ("7Z"), but the footer sentence names the kind the
 * way the user writes it ("This 7z is stored online…"). Kinds without a
 * special prose form keep their label.
 */
internal fun archiveKindDisplayName(format: String): String = when (format) {
    "7Z" -> "7z"
    else -> format
}

/**
 * Previews draw edge to edge under the toolbar and system bars, so scrollable ones pad themselves.
 */
@Composable
private fun previewContentPadding(): PaddingValues =
    WindowInsets.systemBars
        .asPaddingValues()
        .add(horizontal = space.lg, top = PreviewTopBarHeight + space.sm, bottom = space.lg)

/**
 * vc214 (item 5): the TEXT routes' padding — the ViewerSideArrows
 * band ([TextArrowInsetPolicy], 48dp) on each side, so text lines
 * never run beneath the ‹ › arrows (Pranto's 110%-zoom screenshots
 * showed the circles covering line starts/ends). The inset is
 * permanent for text routes — it does not follow chrome visibility,
 * so showing/hiding the arrows never reflows the text. The arrows
 * themselves are untouched (size, hitbox, show/hide).
 *
 * vc218: the horizontal value is [TextArrowInsetPolicy.textInsetDp]
 * ALONE (52dp = 48dp band + 4dp breathing margin). vc214 added it on
 * top of space.lg (64dp per side), which double-counted the band —
 * it is already measured from the screen edge — and left a thin
 * centred "banana" column (Pranto's vc217 verdict: centred is good,
 * the width was not). Do NOT re-add space.lg here.
 */
@Composable
private fun previewTextContentPadding(
    headerHeight: Dp = PreviewTopBarHeight
): PaddingValues =
    WindowInsets.systemBars
        .asPaddingValues()
        .add(
            horizontal = TextArrowInsetPolicy.textInsetDp().dp,
            top = headerHeight + space.sm,
            // vc259: clear the zoom pill so last lines are never
            // covered by it.
            bottom = 96.dp
        )

/**
 * vc260 slice C: DocZoom in-layer padding is page margins ONLY
 * (arrow band horizontally, a breath top/bottom). Header and
 * nav+pill clearance moved into the clamp insets
 * ([docTopInsetPx]/[docBottomInsetPx]) — inside the scaled layer
 * the old header padding shrank with zoom and top lines slid
 * under the opaque bar at 70%.
 */
@Composable
internal fun previewDocPagePadding(): PaddingValues = PaddingValues(
    start = TextArrowInsetPolicy.textInsetDp().dp,
    end = TextArrowInsetPolicy.textInsetDp().dp,
    top = space.sm,
    bottom = space.lg
)

/** Status bar + host bar height, px — the DocZoom top inset. */
@Composable
internal fun docTopInsetPx(barHeight: Dp): Float =
    WindowInsets.statusBars.getTop(LocalDensity.current) +
        with(LocalDensity.current) { barHeight.toPx() }

/** Navigation bar + zoom-pill clearance, px — the bottom inset. */
@Composable
internal fun docBottomInsetPx(): Float =
    WindowInsets.navigationBars.getBottom(LocalDensity.current) +
        with(LocalDensity.current) { DocZoomPillClearance.toPx() }

@Composable
internal fun ArchiveList(
    archive: PreviewContent.Archive,
    archiveFile: DriveFile? = null,
    busyEntryIndex: Int? = null,
    batchProgress: ArchiveBatchProgress? = null,
    queuedDownloads: Int = 0,
    onEntryTap: (Int) -> Unit = {},
    onEntryDownload: (Int) -> Unit = {},
    onDownloadSelected: (Set<Int>, Set<String>) -> Unit = { _, _ -> },
    // vc241: Extract all + batch Cancel + local thumbnails. All default
    // off/null so existing callers keep their exact behaviour; the local
    // routes pass them. (Number-pills slice: ArchiveRow itself is touched
    // only by the localThumbnail slot below — no trailing-area change.)
    onExtractAll: (() -> Unit)? = null,
    onCancelBatch: (() -> Unit)? = null,
    localThumbnailSource: LocalArchiveThumbSource? = null,
    // vc241: the device-storage browser's host already insets below its
    // header, so it passes plain padding instead of the Files route's
    // top-bar clearance (which would double-pad the list).
    listContentPadding: PaddingValues = previewContentPadding(),
    sortField: FileSortField = FileSortField.NAME,
    sortDirection: SortDirection = SortDirection.ASCENDING,
    onSortChange: (FileSortField, SortDirection) -> Unit = { _, _ -> },
    thumbnailSize: ThumbnailSize = ThumbnailSize.MEDIUM,
    onThumbnailSizeChange: (ThumbnailSize) -> Unit = {},
    registerBackStep: ((() -> Boolean)?) -> Unit = {},
    isActivePage: Boolean = true,
    // vc260 slice C: host header band over the list top (Files:
    // status + top bar, full-bleed; local: 0, its stage already
    // sits below the header). The go-to pill and the scrollbar
    // track start below it instead of under the opaque bar.
    scrollChromeTopInset: Dp = 0.dp
) {
    var query by remember(archive) { mutableStateOf("") }
    var expanded by remember(archive) { mutableStateOf(emptySet<String>()) }
    var selectedEntries by remember(archive) { mutableStateOf(emptySet<Int>()) }
    var selectedFolders by remember(archive) { mutableStateOf(emptySet<String>()) }
    var rangeBaseEntries by remember(archive) { mutableStateOf<Set<Int>?>(null) }
    var rangeBaseFolders by remember(archive) { mutableStateOf<Set<String>?>(null) }
    var showSortMenu by remember(archive) { mutableStateOf(false) }
    var showArchiveMenu by remember(archive) { mutableStateOf(false) }
    var showProperties by remember(archive) { mutableStateOf(false) }
    // vc205 (report 84 note 5): the in-archive search gets a clear
    // affordance — a search icon button in the header row toggles the
    // search field below. The field also stays visible while a query is
    // active, so an applied filter never loses its editor (and the
    // back-step's CLEAR_SEARCH still lands on a visible field).
    var searchVisible by remember(archive) { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(searchVisible) {
        if (searchVisible) searchFocusRequester.requestFocus()
    }
    // vc231: archive-list messages show on the host screen's
    // swipe-dismissable snackbar, not a Toast.
    val showSnackbarMessage = LocalShowSnackbarMessage.current

    val filtering = query.isNotBlank()
    // Filtering is purely local over the loaded listing; indices always refer to the
    // FULL listing, so a row's identity survives filtering and re-sorting.
    val visibleIndices = remember(archive, query) {
        if (filtering) archiveFilterIndices(archive.entries, query) else archive.entries.indices.toSet()
    }
    val root = remember(archive, visibleIndices) {
        buildArchiveTreeIndexed(
            archive.entries.mapIndexedNotNull { index, entry ->
                if (index in visibleIndices) IndexedArchiveEntry(index, entry) else null
            }
        )
    }
    // Mirrors SearchViewModel: when the results change, the selection is pruned to what
    // still matches — a selection cannot outlive the result set it was made from.
    LaunchedEffect(query) {
        if (filtering) {
            selectedEntries = pruneArchiveSelection(selectedEntries, visibleIndices)
            selectedFolders = selectedFolders intersect allFolderPaths(root)
        }
    }
    val effectiveExpanded = if (filtering) allFolderPaths(root) else expanded
    val rows = remember(root, effectiveExpanded, sortField, sortDirection) {
        flattenArchive(root, effectiveExpanded, sortField, sortDirection)
    }
    val files = remember(archive) { archive.entries.filterNot { it.isDirectory } }
    val folderCount = remember(archive) { countFolders(buildArchiveTree(archive.entries)) }
    val originalBytes = remember(files) { files.sumOf { it.sizeBytes } }
    val storedBytes = remember(files) { files.sumOf { it.compressedBytes } }
    val saved = remember(originalBytes, storedBytes) {
        if (originalBytes <= 0) 0 else (100 - storedBytes * 100 / originalBytes).toInt()
    }
    val selectionMode = selectedEntries.isNotEmpty() || selectedFolders.isNotEmpty()
    val busy = busyEntryIndex != null
    val listState = rememberLazyListState()
    // vc182 item 6: on-demand entry thumbnails through the remote store.
    // vc241: local listings extract bounded image thumbnails locally
    // instead (LocalArchiveThumbnails.kt). The store holds per-key state entirely
    // outside this list's UI state; rows ask it individually as they compose.
    val thumbnailStore = if (archiveFile != null) {
        koinInject<ArchiveEntryThumbnailStore>()
    } else {
        null
    }
    // vc189 (Note 33): the force-generate run's progress, shown in the header
    // card while the archive's thumbnails generate.
    // vc210 (Note 16): PER-ARCHIVE — this screen reads only ITS archive's
    // snapshot from the store's per-archive map. The pre-vc210 code rendered
    // the one global run here, so archive A's "178/257" was drawn on every
    // other archive's header (the NAVELLA screenshot: 111 files, "/257").
    val generationProgress = thumbnailStore?.let { store ->
        val byArchive by store.generationProgressByArchive.collectAsStateWithLifecycle()
        archiveFile?.id?.let { byArchive[it] }
    }

    // vc189 (Notes 33+34): the unified thumbnail system in this viewer.
    // Every non-directory listing entry as a batch ref, built once per
    // archive — the AUTO pass takes the whole listing as its candidate set,
    // the selection Generate takes the selected subset.
    val allThumbnailRefs = remember(archive) {
        archive.entries.mapIndexedNotNull { index, entry ->
            if (entry.isDirectory) {
                null
            } else {
                ArchiveThumbnailEntryRef(
                    entryIndex = index,
                    entryName = entry.name,
                    sizeBytes = entry.sizeBytes,
                    compressedBytes = entry.compressedBytes,
                    modifiedAtMillis = entry.modifiedAtMillis,
                    dataOffset = entry.dataOffset
                )
            }
        }
    }

    // Note 34: opening the archive starts the AUTO batch — visible rows
    // first (snapshotted from the list's first laid-out frame), then the
    // rest in the background, in the store's own scope so leaving the
    // viewer never kills it. Cap-bound and cancellable by design (the
    // planner's AUTO rules); cached entries are skipped at zero reads, so
    // re-opening a generated archive costs nothing.
    LaunchedEffect(archiveFile?.id, thumbnailStore) {
        val store = thumbnailStore ?: return@LaunchedEffect
        val file = archiveFile ?: return@LaunchedEffect
        val visibleItemIndices = snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.map { it.index }
        }.first { it.isNotEmpty() }
        // LazyColumn item 0 is the header card; rows follow it in order.
        val visibleEntryIndices = visibleItemIndices.mapNotNull { itemIndex ->
            rows.getOrNull(itemIndex - 1)?.node?.entryIndex
        }
        // vc209 (ITEM 1c): batch PLANNING is O(entries) disk/CPU work —
        // one SHA-256 cache key plus one cache-file stat per entry, plus
        // the persisted-failure sidecar read — and LaunchedEffect runs on
        // the main dispatcher, so planning a large archive at open time
        // was main-thread work in the list's first frames. Planning now
        // runs on IO; the batch itself already lived in the store's IO
        // scope. (The SELECTION Generate call below keeps its synchronous
        // form: it is one deliberate tap and its toast needs the queued
        // count immediately.)
        withContext(Dispatchers.IO) {
            store.generateBatch(
                file, allThumbnailRefs, ArchiveBatchMode.AUTO, visibleEntryIndices
            )
        }
    }

    // vc240 (speed E): scrolling reprioritises queued thumbnail targets
    // live — visible rows jump the producer queue and boost their
    // network tickets; in-flight transfers are never interrupted.
    LaunchedEffect(archiveFile?.id, thumbnailStore) {
        val store = thumbnailStore ?: return@LaunchedEffect
        val file = archiveFile ?: return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.map { it.index }
        }.collect { visibleItemIndices ->
            val visibleEntryIndices = visibleItemIndices.mapNotNull { itemIndex ->
                rows.getOrNull(itemIndex - 1)?.node?.entryIndex
            }
            if (visibleEntryIndices.isNotEmpty()) {
                store.updateVisibleEntries(file.id, visibleEntryIndices)
            }
        }
    }

    // Note 33 (selection-based Generate, the Gallery/Files shape): the
    // selected entries — folders expanded through the same selection plan
    // the download action uses — generate on demand. Large selections are
    // confirmed first with their cost stated plainly (see the dialog
    // below); the selection clears when a run starts, mirroring Files.
    var pendingGenerateRefs by remember(archive) {
        mutableStateOf<List<ArchiveThumbnailEntryRef>?>(null)
    }
    val runSelectedGenerate: (List<ArchiveThumbnailEntryRef>) -> Unit = { refs ->
        val store = thumbnailStore
        val file = archiveFile
        if (store != null && file != null) {
            val queued = store.generateBatch(file, refs, ArchiveBatchMode.SELECTION)
            selectedEntries = emptySet()
            selectedFolders = emptySet()
            showSnackbarMessage?.invoke(
                if (queued > 0) {
                    "Generating $queued missing thumbnails…"
                } else {
                    "No eligible missing thumbnails were found in the selection."
                }
            )
        }
    }
    val requestSelectedGenerate: () -> Unit = {
        val indices = planArchiveSelectionDownloads(
            archive.entries, selectedEntries, selectedFolders
        ).map { it.entryIndex }.toSet()
        val refs = allThumbnailRefs.filter { it.entryIndex in indices }
        if (refs.isEmpty()) {
            showSnackbarMessage?.invoke(
                "No eligible thumbnails were found in the selection."
            )
        } else {
            // The cost confirmation gate: any partial-class entry (over the
            // 500 MiB whole-entry cap) or a heavy total (>100 MiB of
            // whole-entry fetches) is stated BEFORE anything is fetched.
            val partialCount = refs.count {
                it.sizeBytes > ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
            }
            val totalBytes = refs.sumOf { it.sizeBytes }
            if (partialCount > 0 || totalBytes > 100L * 1024 * 1024) {
                pendingGenerateRefs = refs
            } else {
                runSelectedGenerate(refs)
            }
        }
    }

    // This list's internal steps of the screen's shared step-back (see PreviewScreen):
    // the preview step is handled one level up, so the decision here starts at the
    // search step. Returns true when a step consumed the press; false at the zip root
    // with nothing active, letting the press leave the viewer.
    val handleArchiveBackStep: () -> Boolean = {
        when (
            archiveBackStep(
                hasPreview = false,
                searchActive = query.isNotBlank(),
                selectionActive = selectionMode,
                hasExpandedFolder = expanded.isNotEmpty()
            )
        ) {
            ArchiveBackStep.CLEAR_SEARCH -> {
                query = ""
                true
            }
            ArchiveBackStep.EXIT_SELECTION -> {
                selectedEntries = emptySet()
                selectedFolders = emptySet()
                true
            }
            ArchiveBackStep.COLLAPSE_FOLDER -> {
                val target = deepestExpandedArchiveFolder(expanded)
                if (target == null) {
                    false
                } else {
                    expanded = expanded - target
                    true
                }
            }
            else -> false
        }
    }
    val currentArchiveBackStep by rememberUpdatedState(handleArchiveBackStep)
    DisposableEffect(isActivePage) {
        if (isActivePage) {
            registerBackStep { currentArchiveBackStep() }
            onDispose { registerBackStep(null) }
        } else {
            onDispose { }
        }
    }

    // The main browser's drag selection, on the shared helper: long-press paints a range
    // from a snapshot taken at drag start (base ± range), with edge auto-scroll.
    // LazyColumn item 0 is the header card and the last item is the hint, so the
    // list-index → row translation lives in applyArchiveDragRange /
    // archiveDragAnchorSelected (ArchiveNode.kt), shared by both callbacks.
    val dragSelect = rememberDragSelect(
        listState = listState,
        onStart = {
            rangeBaseEntries = selectedEntries
            rangeBaseFolders = selectedFolders
        },
        isSelected = { listIndex ->
            archiveDragAnchorSelected(rows, listIndex, selectedEntries, selectedFolders)
        },
        onRange = { range, shouldSelect ->
            val painted = applyArchiveDragRange(
                rows = rows,
                listRange = range,
                baseEntries = rangeBaseEntries ?: selectedEntries,
                baseFolders = rangeBaseFolders ?: selectedFolders,
                shouldSelect = shouldSelect
            )
            selectedEntries = painted.entries
            selectedFolders = painted.folders
        },
        onEnd = {
            rangeBaseEntries = null
            rangeBaseFolders = null
        },
        resolveNearestVisibleItem = true
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            // vc241: drag selection on local listings too — it was remote-only,
            // so a local archive could not select anything at all.
            modifier = Modifier.fillMaxSize().then(dragSelect),
            contentPadding = listContentPadding,
            verticalArrangement = Arrangement.spacedBy(space.xs)
        ) {
            item {
                Card(
                    // vc188 slice 12 (spec §3.3): cards take the large
                    // (16dp) radius app-wide; content and actions unchanged.
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = space.md)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(
                                    Res.string.preview_archive_format_title,
                                    archive.format
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { searchVisible = !searchVisible }) {
                                Icon(
                                    Icons.Filled.Search,
                                    contentDescription = stringResource(Res.string.files_search)
                                )
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = stringResource(Res.string.files_sort)
                                    )
                                }
                                SortMenu(
                                    expanded = showSortMenu,
                                    current = sortField,
                                    direction = sortDirection,
                                    onDismiss = { showSortMenu = false },
                                    onSelect = { field, direction ->
                                        showSortMenu = false
                                        onSortChange(field, direction)
                                    },
                                    fields = ARCHIVE_SORT_FIELDS
                                )
                            }
                            // vc189 (Note 33, selection-based form): the
                            // archive viewer's own ⋮ menu, carrying the
                            // Generate thumbnails action the Gallery/Files
                            // sections have — in those sections the action
                            // lives in the SELECTION menu and generates for
                            // the selected set, so here it acts on this
                            // viewer's current selection too (the selection
                            // bar below carries the same action). With
                            // nothing selected it prompts for a selection —
                            // Gallery/Files simply have no such action
                            // outside selection mode; the prompt is this
                            // viewer's equivalent. Generate is remote-only
                            // (local archives have no entry-thumbnail
                            // store); vc241 Extract all shows wherever the
                            // caller wires it, local archives included.
                            if ((thumbnailStore != null && archiveFile != null) ||
                                onExtractAll != null
                            ) {
                                Box {
                                    IconButton(onClick = { showArchiveMenu = true }) {
                                        Icon(
                                            Icons.Filled.MoreVert,
                                            contentDescription = stringResource(
                                                Res.string.common_actions
                                            )
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showArchiveMenu,
                                        onDismissRequest = { showArchiveMenu = false }
                                    ) {
                                        if (onExtractAll != null) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            Res.string.preview_archive_extract_all
                                                        )
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Filled.Download,
                                                        contentDescription = null
                                                    )
                                                },
                                                enabled = files.isNotEmpty(),
                                                onClick = {
                                                    showArchiveMenu = false
                                                    onExtractAll()
                                                }
                                            )
                                        }
                                        if (thumbnailStore != null && archiveFile != null) {
                                        DropdownMenuItem(
                                            text = { Text("Generate thumbnails") },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Filled.Image,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                showArchiveMenu = false
                                                if (selectionMode) {
                                                    requestSelectedGenerate()
                                                } else {
                                                    showSnackbarMessage?.invoke(
                                                        "Select entries first — Generate " +
                                                            "thumbnails works on your " +
                                                            "selection, like in Files " +
                                                            "and Gallery."
                                                    )
                                                }
                                            }
                                        )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = buildString {
                                append(
                                    pluralStringResource(
                                        Res.plurals.file_count,
                                        files.size,
                                        files.size
                                    )
                                )
                                if (folderCount > 0) {
                                    append(", ")
                                    append(
                                        pluralStringResource(
                                            Res.plurals.folder_count,
                                            folderCount,
                                            folderCount
                                        )
                                    )
                                }
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = space.xs)
                        )
                        Text(
                            // vc240 item 16: stored==0 with real content
                            // means packed size unknown (compressed TAR),
                            // never "0 B stored · 100% saved".
                            text = if (storedBytes == 0L && originalBytes > 0) {
                                "${Formatters.bytes(originalBytes)} unpacked · packed size unknown"
                            } else if (saved > 0) {
                                stringResource(
                                    Res.string.preview_archive_packed_summary_saved,
                                    Formatters.bytes(storedBytes),
                                    Formatters.bytes(originalBytes),
                                    saved
                                )
                            } else {
                                stringResource(
                                    Res.string.preview_archive_packed_summary,
                                    Formatters.bytes(storedBytes),
                                    Formatters.bytes(originalBytes)
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                        if (archive.truncated) {
                            Text(
                                text = "Showing the first ${archive.entries.size} entries. " +
                                    "This archive has more.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        // vc205: shown when the header's search button
                        // toggles it on, and for as long as a query is
                        // active (filtering) — same query state and
                        // archiveFilterIndices wiring as before.
                        if (searchVisible || filtering) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                placeholder = { Text(stringResource(Res.string.files_search)) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Search, contentDescription = null)
                                },
                                trailingIcon = if (filtering) {
                                    {
                                        IconButton(onClick = { query = "" }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(Res.string.common_cancel)
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = space.md)
                                    .focusRequester(searchFocusRequester)
                            )
                        }
                        // vc184 P7: Big / Medium / Small thumbnail switcher
                        // for the ZIP contents list, mirroring the Gallery's
                        // size controls. The choice is persisted (shared
                        // UserPreferences.archiveThumbnailSize), so it is the
                        // same in every archive and on the next visit. Only
                        // the row slot changes — thumbnail decode stays at
                        // the policy's fixed bounded target.
                        // vc185: the label gets its own line and the three
                        // chips share the card's full width by weight. The
                        // old single Row measured the chips in order with
                        // only the leftover width, so on phone widths the
                        // last chip (Big) was starved to a sliver and its
                        // label wrapped vertically ("B"/"i"/"g").
                        Column(modifier = Modifier.padding(top = space.md)) {
                            Text(
                                text = stringResource(Res.string.preview_thumbnail_size),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(space.sm),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = space.sm)
                            ) {
                                for (size in ThumbnailSize.entries) {
                                    FilterChip(
                                        selected = thumbnailSize == size,
                                        onClick = { onThumbnailSizeChange(size) },
                                        modifier = Modifier.weight(1f),
                                        label = {
                                            Text(
                                                text = stringResource(
                                                    when (size) {
                                                        ThumbnailSize.SMALL ->
                                                            Res.string.preview_thumbnail_small
                                                        ThumbnailSize.MEDIUM ->
                                                            Res.string.preview_thumbnail_medium
                                                        ThumbnailSize.BIG ->
                                                            Res.string.preview_thumbnail_big
                                                    }
                                                ),
                                                maxLines = 1,
                                                softWrap = false,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    )
                                }
                            }
                        }
                        if (batchProgress != null) {
                            LinearProgressIndicator(
                                progress = {
                                    if (batchProgress.total > 0) {
                                        batchProgress.done.toFloat() / batchProgress.total
                                    } else {
                                        0f
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = space.md)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(
                                        Res.string.preview_archive_entry_saving,
                                        "${batchProgress.done}/${batchProgress.total}"
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = space.xs)
                                        .weight(1f)
                                )
                                // vc241: cancel beside the honest counts —
                                // the reverse path for Extract all /
                                // Download selected, in place.
                                if (onCancelBatch != null) {
                                    TextButton(onClick = onCancelBatch) {
                                        Text(stringResource(Res.string.common_cancel))
                                    }
                                }
                            }
                        }
                        if (generationProgress != null &&
                            (generationProgress.status.isActive ||
                                generationProgress.left > 0 ||
                                generationProgress.currentWillFinish)
                        ) {
                            // vc240: funnel counts — done/failed/skipped/left
                            // always sum to the eligible total, counted from
                            // batch + lazy settles alike, so the header can
                            // never contradict the rows. Terminal remainder
                            // (INCOMPLETE/CANCELLED with left) stays visible
                            // instead of vanishing as if finished.
                            if (generationProgress.settled == 0 &&
                                generationProgress.status == ArchiveThumbJobStatus.RUNNING
                            ) {
                                // No settled work yet: indeterminate, so the
                                // track's stop-dot cannot read as "full".
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = space.md)
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = {
                                        if (generationProgress.total > 0) {
                                            generationProgress.settled.toFloat() /
                                                generationProgress.total
                                        } else {
                                            0f
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = space.md)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = buildString {
                                        append(
                                            when {
                                                generationProgress.pausing ->
                                                    "Pausing — finishing current file… "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.QUEUED &&
                                                    generationProgress.queuedBehindArchiveId
                                                        .isNotEmpty() ->
                                                    "Thumbnail generation queued behind " +
                                                        "another archive… "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.QUEUED ->
                                                    "Thumbnail generation queued… "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.PAUSED ->
                                                    "Thumbnail generation paused "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.STALLED ->
                                                    "Thumbnail generation stalled "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.INCOMPLETE ->
                                                    "Thumbnails partly generated — " +
                                                        "will retry on next visit "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.CANCELLED &&
                                                    generationProgress.currentWillFinish ->
                                                    "Thumbnail generation cancelled — " +
                                                        "current file will still finish "
                                                generationProgress.status ==
                                                    ArchiveThumbJobStatus.CANCELLED ->
                                                    "Thumbnail generation cancelled "
                                                else -> "Generating thumbnails… "
                                            }
                                        )
                                        append(
                                            "${generationProgress.done}/" +
                                                "${generationProgress.total}"
                                        )
                                        if (generationProgress.failed > 0) {
                                            append(" • ${generationProgress.failed} failed")
                                        }
                                        if (generationProgress.skipped > 0) {
                                            append(" • ${generationProgress.skipped} skipped")
                                        }
                                        append(" • ${generationProgress.left} left")
                                        if (generationProgress.autoMode &&
                                            generationProgress.listingTotal >
                                            generationProgress.total
                                        ) {
                                            append(
                                                " • ${generationProgress.total} of " +
                                                    "${generationProgress.listingTotal} " +
                                                    "can generate automatically"
                                            )
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = space.xs)
                                        .weight(1f)
                                )
                                if (archiveFile != null) {
                                    if (generationProgress.status ==
                                        ArchiveThumbJobStatus.RUNNING &&
                                        !generationProgress.pausing
                                    ) {
                                        TextButton(
                                            onClick = {
                                                thumbnailStore?.pauseGeneration(archiveFile.id)
                                            }
                                        ) {
                                            Text(stringResource(Res.string.common_pause))
                                        }
                                    }
                                    if (generationProgress.pausing ||
                                        generationProgress.status ==
                                        ArchiveThumbJobStatus.PAUSED ||
                                        generationProgress.status ==
                                        ArchiveThumbJobStatus.STALLED ||
                                        generationProgress.status ==
                                        ArchiveThumbJobStatus.INCOMPLETE
                                    ) {
                                        TextButton(
                                            onClick = {
                                                thumbnailStore?.resumeGeneration(archiveFile.id)
                                            }
                                        ) {
                                            Text(stringResource(Res.string.common_resume))
                                        }
                                    }
                                    if (generationProgress.status.isActive) {
                                        TextButton(
                                            onClick = {
                                                thumbnailStore?.cancelGeneration(archiveFile.id)
                                            }
                                        ) {
                                            Text(stringResource(Res.string.common_cancel))
                                        }
                                    }
                                }
                            }
                            // Current file + measured wire pulled and rate:
                            // the honest cost of the running generation.
                            if (generationProgress.currentEntryName.isNotBlank() ||
                                generationProgress.wireBytesPulled > 0L
                            ) {
                                Text(
                                    text = buildString {
                                        if (generationProgress.currentEntryName.isNotBlank()) {
                                            append(generationProgress.currentEntryName)
                                            append(" • ")
                                            append(
                                                Formatters.bytes(
                                                    generationProgress.currentEntrySizeBytes
                                                )
                                            )
                                        }
                                        if (generationProgress.wireBytesPulled > 0L) {
                                            if (isNotEmpty()) append(" • ")
                                            append(
                                                Formatters.bytes(
                                                    generationProgress.wireBytesPulled
                                                )
                                            )
                                            append(" pulled")
                                            if (generationProgress.rateBytesPerSecond > 0L) {
                                                append(" • ")
                                                append(
                                                    Formatters.bytes(
                                                        generationProgress.rateBytesPerSecond
                                                    )
                                                )
                                                append("/s")
                                            }
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = space.xs)
                                )
                            }
                        }
                        if (queuedDownloads > 0) {
                            // Downloads tapped while an extraction runs are
                            // queued in the ViewModel, not dropped (vc183 N8,
                            // ported from PC 1.6.24 note 2); the header says
                            // how many are waiting, in the same small-line
                            // style as the batch progress above.
                            Text(
                                text = stringResource(
                                    Res.string.preview_archive_downloads_queued,
                                    queuedDownloads
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = space.xs)
                            )
                        }
                    }
                }
            }
            // vc241: number = position in the currently visible flattened
            // rows (folders included), recomputed live on expand/collapse,
            // in-archive search and sort — never entryIndex+1.
            itemsIndexed(
                rows,
                key = { _, row -> archiveRowKey(row) }
            ) { index, row ->
                val entryIndex = row.node.entryIndex
                val selected = if (row.node.isDirectory) {
                    row.node.path in selectedFolders
                } else {
                    entryIndex != null && entryIndex in selectedEntries
                }
                ArchiveRow(
                    row = row,
                    number = index + 1,
                    thumbnailSize = thumbnailSize,
                    thumbnailStore = thumbnailStore,
                    archiveFile = archiveFile,
                    // vc241 ROOT CAUSE of the dead local rows: this gate
                    // was `archive.remote && ...`, and ArchiveRow only
                    // installs its click handler when canDownload — so
                    // every file row of a local archive was literally
                    // not clickable, with no extract button either. Local
                    // entries extract from the device copy through the
                    // same callbacks, so every file row is actionable.
                    canDownload = archiveFileRowActionable(row.node.isDirectory),
                    localThumbnail = if (thumbnailStore == null &&
                        localThumbnailSource != null && entryIndex != null &&
                        !row.node.isDirectory &&
                        localArchiveThumbEligible(row.node.name, row.node.sizeBytes)
                    ) {
                        { onLoadedChange ->
                            LocalArchiveEntryThumbnail(
                                source = localThumbnailSource,
                                entryIndex = entryIndex,
                                entryName = archive.entries[entryIndex].name,
                                sizeBytes = row.node.sizeBytes,
                                compressedBytes = row.node.compressedBytes,
                                modifiedAtMillis = row.node.modifiedAtMillis,
                                placeholder = { ArchiveRowGenericIcon(row, thumbnailSize) },
                                onLoadedChange = onLoadedChange
                            )
                        }
                    } else {
                        null
                    },
                    isBusy = busyEntryIndex != null && busyEntryIndex == entryIndex,
                    selectionMode = selectionMode,
                    selected = selected,
                    onFileClick = {
                        if (busy) return@ArchiveRow
                        if (selectionMode) {
                            entryIndex?.let {
                                selectedEntries = toggleArchiveSelection(selectedEntries, it)
                            }
                        } else {
                            entryIndex?.let(onEntryTap)
                        }
                    },
                    onDownloadClick = {
                        // No busy gate (vc183 N8): a download tapped while an
                        // extraction runs queues in the ViewModel instead of
                        // being silently dropped. Row taps that would PREVIEW
                        // still wait while busy, exactly as before.
                        entryIndex?.let(onEntryDownload)
                    },
                    onToggleSelection = {
                        if (row.node.isDirectory) {
                            selectedFolders = if (row.node.path in selectedFolders) {
                                selectedFolders - row.node.path
                            } else {
                                selectedFolders + row.node.path
                            }
                        } else {
                            entryIndex?.let {
                                selectedEntries = toggleArchiveSelection(selectedEntries, it)
                            }
                        }
                    },
                    onToggle = {
                        if (selectionMode) {
                            selectedFolders = if (row.node.path in selectedFolders) {
                                selectedFolders - row.node.path
                            } else {
                                selectedFolders + row.node.path
                            }
                        } else {
                            expanded = if (row.node.path in expanded) {
                                expanded - row.node.path
                            } else {
                                expanded + row.node.path
                            }
                        }
                    }
                )
            }
            if (rows.isEmpty()) {
                item {
                    // vc241: honest empty states — an empty archive and a
                    // search with no matches previously showed header +
                    // footer with nothing between.
                    Text(
                        text = stringResource(
                            if (filtering) {
                                Res.string.preview_archive_no_matches
                            } else {
                                Res.string.preview_archive_empty
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = space.lg)
                    )
                }
            }
            item {
                Text(
                    text = if (archive.remote) {
                        // vc191 S10 rider: the footer names the archive kind
                        // actually being browsed (a 7z no longer says ZIP).
                        stringResource(
                            Res.string.preview_archive_remote_hint,
                            archiveKindDisplayName(archive.format)
                        )
                    } else {
                        // vc241: local rows work now — the old footer told
                        // the user to download an archive already on the
                        // device.
                        stringResource(
                            Res.string.preview_archive_local_hint,
                            archiveKindDisplayName(archive.format)
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = space.lg, bottom = 96.dp)
                )
            }
        }

        // vc189 Note 26: the go-to-top / go-to-bottom pill every other long
        // list has, now for in-zip browsing too. It reuses the shared
        // DesktopScrollEdgeControls, so it inherits Note 15's translucent
        // glass (content underneath stays visible/readable through it) and
        // the same always-present show behaviour and jump actions, wired to
        // this list's own scroll state.
        DesktopScrollEdgeControls(
            state = listState,
            modifier = Modifier.align(Alignment.TopEnd)
                .padding(end = 14.dp, top = scrollChromeTopInset + 8.dp)
        )

        // vc258: draggable scrollbar for archive/zip listings. The
        // thumb lives in the rightmost 6 dp; the chevron pill ends
        // 14 dp from the edge, so they never overlap visually.
        DesktopVerticalScrollbar(
            state = listState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                .padding(top = scrollChromeTopInset)
                .navigationBarsPadding()
        )

        // The touch selection action bar, mirroring the main browser's: a floating
        // surface above the system navigation bar. The zip viewer is read-only, so
        // Select all and Download selected are its only actions.
        if (selectionMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = space.sm)
                    .navigationBarsPadding()
                    .padding(bottom = space.sm),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp
            ) {
                // vc191 Note 12: the shared selection-bar row
                // (components/SelectionBar.kt). The old hand-rolled Row gave
                // the count Text weight(1f) with no maxLines — measured into
                // the leftover slot after the buttons, it soft-wrapped one
                // character per line — and the button labels had no
                // single-line guard, so "Download selected" stacked inside
                // its squeezed slot. Now the count and every label get
                // intrinsic width, single-line, and the row scrolls sideways
                // on narrow screens instead of crushing.
                SelectionBarRow(
                    countText = stringResource(
                        Res.string.picker_selected_count,
                        selectedEntries.size + selectedFolders.size
                    ) + " · " + Formatters.bytes(
                        remember(archive, selectedEntries, selectedFolders) {
                            archiveSelectionProperties(
                                archiveName = archiveFile?.name,
                                entries = archive.entries,
                                selectedEntryIndices = selectedEntries,
                                selectedFolderPaths = selectedFolders
                            ).totalBytes
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = space.sm, vertical = 6.dp)
                ) {
                    IconButton(
                        onClick = {
                            selectedEntries = emptySet()
                            selectedFolders = emptySet()
                        }
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(Res.string.common_cancel)
                        )
                    }
                    TextButton(
                        onClick = {
                            val all = selectAllArchiveVisible(
                                rows,
                                ArchiveSelectionSet(selectedEntries, selectedFolders)
                            )
                            selectedEntries = all.entryIndices
                            selectedFolders = all.folderPaths
                        }
                    ) {
                        Text(
                            stringResource(Res.string.common_select_all),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    // vc189 (Note 33): Generate thumbnails for the
                    // selection, in the selection bar — the Gallery/Files
                    // placement (their selection menus carry this action).
                    // Remote archives only, like every thumbnail action here.
                    if (thumbnailStore != null && archiveFile != null) {
                        TextButton(onClick = { requestSelectedGenerate() }) {
                            Icon(
                                Icons.Filled.Image,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Generate",
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                    TextButton(onClick = { showProperties = true }) {
                        Text(
                            text = "Properties",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        // Always enabled while shown (vc183 N8): the batch
                        // queues behind any running extraction in the
                        // ViewModel instead of the tap being dropped.
                        onClick = {
                            val entries = selectedEntries
                            val folders = selectedFolders
                            selectedEntries = emptySet()
                            selectedFolders = emptySet()
                            onDownloadSelected(entries, folders)
                        }
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(Res.string.preview_archive_download_selected),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }

        if (showProperties && selectionMode) {
            PropertiesDialog(
                properties = remember(archive, selectedEntries, selectedFolders) {
                    archiveSelectionProperties(
                        archiveName = archiveFile?.name,
                        entries = archive.entries,
                        selectedEntryIndices = selectedEntries,
                        selectedFolderPaths = selectedFolders
                    )
                },
                onDismiss = { showProperties = false }
            )
        }

        // vc189 (Note 33): the cost confirmation for a large selection
        // Generate, in the app's standard AlertDialog shape (Files' folder
        // conflict dialog is the pattern). Shown only when the selection
        // crosses the gate in requestSelectedGenerate; the text states the
        // real cost model honestly — whole-entry fetches for the under-cap
        // entries (paid once, then cached for good), and for the large
        // videos PARTIAL FETCH ONLY: small ranged reads, never the file.
        pendingGenerateRefs?.let { refs ->
            val partialRefs = refs.filter {
                it.sizeBytes > ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
            }
            val wholeBytes = refs.sumOf { it.sizeBytes } -
                partialRefs.sumOf { it.sizeBytes }
            AlertDialog(
                onDismissRequest = { pendingGenerateRefs = null },
                title = { Text("Generate thumbnails") },
                text = {
                    Text(
                        buildString {
                            append(
                                "Generate thumbnails for ${refs.size} selected " +
                                    "entries (${Formatters.bytes(refs.sumOf { it.sizeBytes })} " +
                                    "in total)?\n\n"
                            )
                            if (wholeBytes > 0) {
                                append(
                                    "Entries up to 500 MB are fetched once " +
                                        "(${Formatters.bytes(wholeBytes)}) and then " +
                                        "stay cached.\n\n"
                                )
                            }
                            if (partialRefs.isNotEmpty()) {
                                append(
                                    "${partialRefs.size} large video(s) " +
                                        "(${Formatters.bytes(partialRefs.sumOf { it.sizeBytes })}) " +
                                        "are NOT downloaded: only small ranged " +
                                        "reads (up to ~32 MB each) grab a frame."
                                )
                            }
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            pendingGenerateRefs = null
                            runSelectedGenerate(refs)
                        }
                    ) { Text("Generate") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingGenerateRefs = null }) {
                        Text(stringResource(Res.string.common_cancel))
                    }
                }
            )
        }
    }
}

/** The main browser's sort keys that archive entries carry metadata for. */
private val ARCHIVE_SORT_FIELDS = listOf(
    FileSortField.NAME,
    FileSortField.SIZE,
    FileSortField.DATE_MODIFIED,
    FileSortField.TYPE
)

/**
 * vc241: the archive row's generic slot icon, extracted so the local
 * thumbnail's placeholder is the identical icon the row always showed.
 */
@Composable
internal fun ArchiveRowGenericIcon(row: ArchiveRowState, thumbnailSize: ThumbnailSize) {
    val node = row.node
    if (node.isDirectory) {
        Icon(
            imageVector = if (row.expanded) {
                Icons.Outlined.FolderOpen
            } else {
                Icons.Outlined.Folder
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp)
        )
    } else {
        // No thumbnail for this entry: the placeholder names the type
        // (jpg, pdf, mp4, ...) under the category icon, like every
        // other no-thumbnail placeholder in the app. vc189 Note 18:
        // icon and label sizes come from the shared TypeLabelSizing
        // rule keyed on this row's slot size.
        FileTypePlaceholder(
            name = node.name,
            mimeType = MimeTypes.fromFileName(node.name),
            category = FileCategory.fromMimeType(MimeTypes.fromFileName(node.name)),
            iconSize = typePlaceholderIconSizeDp(thumbnailSize.slotDp.toFloat()).dp,
            labelSize = (typeLabelFontSizeSp(thumbnailSize.slotDp.toFloat()) ?: 12f).sp,
            showLabel = typeLabelFontSizeSp(thumbnailSize.slotDp.toFloat()) != null
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArchiveRow(
    row: ArchiveRowState,
    number: Int,
    thumbnailSize: ThumbnailSize = ThumbnailSize.MEDIUM,
    onToggle: () -> Unit,
    thumbnailStore: ArchiveEntryThumbnailStore? = null,
    archiveFile: DriveFile? = null,
    modifier: Modifier = Modifier,
    canDownload: Boolean = false,
    isBusy: Boolean = false,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onFileClick: () -> Unit = {},
    onDownloadClick: () -> Unit = {},
    onToggleSelection: () -> Unit = {},
    // vc241: local-archive thumbnail content for the slot below (null =
    // generic icon / remote store, exactly as before). Thumbnail slot only;
    // no name/size/trailing-area change (number-pills slice stays clear).
    // The slot receives the row's loaded reporter so a local thumbnail
    // reports exactly like the remote store path (onLoadedChange).
    localThumbnail: (@Composable (onLoadedChange: (Boolean) -> Unit) -> Unit)? = null
) {
    val node = row.node
    val chevronRotation by animateFloatAsState(
        targetValue = if (row.expanded) 180f else 0f,
        animationSpec = tween(CHEVRON_ROTATE_MS),
        label = stringResource(Res.string.preview_chevron)
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = INDENT_STEP * row.depth)
            .clip(MaterialTheme.shapes.large)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            )
            .then(
                when {
                    // combinedClickable with an explicit no-op long-click, like every
                    // other row under the shared drag-select helper (the main browser's
                    // FileListItem/FolderRow and the helper's own pointer tests): the
                    // long-press that starts drag selection is absorbed here as a
                    // long-click, so it cannot ALSO complete as a click on release.
                    // A plain clickable has no long-press handling — the press that
                    // started the drag fired onToggle/onFileClick when the finger
                    // lifted, toggling a second row's selection on top of the range
                    // the drag had painted.
                    node.isDirectory -> Modifier.combinedClickable(
                        role = Role.Button,
                        onClick = { onToggle() },
                        onLongClick = {}
                    )
                    canDownload -> Modifier.combinedClickable(
                        role = Role.Button,
                        onClick = { onFileClick() },
                        onLongClick = {}
                    )
                    else -> Modifier
                }
            )
            .padding(horizontal = space.md, vertical = space.md)
    ) {
        if (selectionMode || selected) {
            SelectionCheckbox(
                checked = selected,
                onClick = onToggleSelection,
                modifier = Modifier.padding(end = space.xs)
            )
        }
        // vc182 item 6: for image entries of a remote archive, the slot shows
        // a real thumbnail once the store has one; until then (and on any failure)
        // it shows exactly the generic icon it always showed. The key is derived
        // from this row's own listing identity only — no list-level state.
        // vc183 item 6: the slot grows 40dp -> 56dp (field request: the vc182
        // thumbnails were right, just small). Nothing else in the row moves —
        // same paddings, same text column, same trailing size/download column;
        // the taller slot simply sets the row height instead of the text
        // column's 48dp minimum. ZIP and CBZ rows share this code path, so
        // both get the bigger slot.
        val entryIndex = node.entryIndex
        val thumbnailKey = remember(
            archiveFile?.id, entryIndex, node.sizeBytes, node.compressedBytes, node.modifiedAtMillis
        ) {
            val file = archiveFile
            // vc188 (Note 9): video entries join image entries on the thumbnail
            // path — the policy's retriever-supported set and caps decide; the
            // store fetches a poster frame instead of a decode. Everything else
            // about the slot (fallback icon, lifecycle) is unchanged.
            if (file != null && entryIndex != null && !node.isDirectory &&
                (ArchiveEntryThumbnailPolicy.isImageEntryName(node.name) ||
                    ArchiveEntryThumbnailPolicy.isVideoEntryName(node.name) ||
                    // vc189 (Note 36): audio entries join the thumbnail path
                    // for their embedded cover art (partial fetch in the store).
                    ArchiveEntryThumbnailPolicy.isAudioEntryName(node.name))
            ) {
                ArchiveEntryThumbnailPolicy.cacheKey(
                    archiveFileId = file.id,
                    entryIndex = entryIndex,
                    sizeBytes = node.sizeBytes,
                    compressedBytes = node.compressedBytes,
                    modifiedAtMillis = node.modifiedAtMillis
                )
            } else {
                null
            }
        }
        val genericIcon: @Composable () -> Unit = {
            ArchiveRowGenericIcon(row, thumbnailSize)
        }
        var realThumbnail by remember(thumbnailKey, node.path, entryIndex) {
            mutableStateOf(false)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                // vc184 P7: the slot follows the persisted switcher step
                // (Small 40dp / Medium 56dp / Big 80dp) instead of the fixed
                // vc183 56dp. The generic icon inside keeps its own 20dp.
                .size(thumbnailSize.slotDp.dp)
                // vc188 slice 12 (Note 13 / spec §3.3): the tile is the
                // rounded-rectangle medium (12dp) tile of the §4 row system,
                // not the old circle — same slot size, same backgrounds.
                .clip(MaterialTheme.shapes.medium)
                .background(
                    if (node.isDirectory) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    }
                )
        ) {
            if (thumbnailKey != null && thumbnailStore != null && archiveFile != null &&
                entryIndex != null
            ) {
                ArchiveEntryThumbnail(
                    store = thumbnailStore,
                    archiveFile = archiveFile,
                    entryIndex = entryIndex,
                    entryName = node.name,
                    sizeBytes = node.sizeBytes,
                    compressedBytes = node.compressedBytes,
                    cacheKey = thumbnailKey,
                    placeholder = genericIcon,
                    onLoadedChange = { realThumbnail = it }
                )
            } else if (localThumbnail != null) {
                // vc241: bounded local image thumbnail (placeholder inside
                // is the same generic icon until extraction lands). Its
                // loaded report drives realThumbnail, same as remote.
                localThumbnail { loaded -> realThumbnail = loaded }
            } else {
                genericIcon()
            }
            // vc241: same pill/corner map as FileThumbnail. Folder shows
            // "N Folder" (fit permitting); file placeholder number-only
            // top-left; real thumb bottom-left "N Kind", duration omitted
            // (unknown in archive). Slot 40/56/80 rescales via tileDp.
            NumberPillOverlay(
                number = number,
                kindLabel = if (node.isDirectory) "Folder" else FileKind.of(
                    node.name,
                    MimeTypes.fromFileName(node.name),
                    FileCategory.fromMimeType(MimeTypes.fromFileName(node.name))
                ).label,
                tileDp = thumbnailSize.slotDp.toFloat(),
                realThumbnail = node.isDirectory || realThumbnail,
                placeholderNumberOnly = !node.isDirectory && !realThumbnail
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                // Keep the row's height identical with and without the 48.dp
                // selection checkbox, so flipping selection mode never resizes rows.
                .defaultMinSize(minHeight = 48.dp)
                .padding(start = space.md)
        ) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (node.isDirectory) {
                    val items = node.children.size
                    val label = pluralStringResource(Res.plurals.item_count, items, items)
                    "$label · ${Formatters.bytes(node.sizeBytes)}"
                } else {
                    Formatters.bytes(node.sizeBytes)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        if (node.isDirectory) {
            Icon(
                imageVector = Icons.Filled.ExpandMore,
                contentDescription = if (row.expanded) stringResource(Res.string.common_collapse) else stringResource(
                    Res.string.common_expand
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(chevronRotation)
            )
        } else if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Text(
                text = Formatters.bytes(node.compressedBytes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (canDownload && !selectionMode) {
                IconButton(onClick = onDownloadClick) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = stringResource(Res.string.common_download)
                    )
                }
            }
        }
    }
}

/**
 * One archive row's thumbnail (vc182 item 6): asks [ArchiveEntryThumbnailStore]
 * for this entry's thumbnail while composed and releases the request on dispose,
 * so a row that scrolls off cancels its fetch if nobody else waits on it. Shows
 * [placeholder] (the row's generic icon) until the thumbnail is ready, and keeps
 * showing it on failure. Crossfade is disabled for these rows: the global image
 * loader fades in, which reads as flicker in a fast-scrolling list.
 */
@Composable
private fun ArchiveEntryThumbnail(
    store: ArchiveEntryThumbnailStore,
    archiveFile: DriveFile,
    entryIndex: Int,
    entryName: String,
    sizeBytes: Long,
    compressedBytes: Long,
    cacheKey: String,
    placeholder: @Composable () -> Unit,
    onLoadedChange: (Boolean) -> Unit = {}
) {
    val state by store.state(cacheKey).collectAsStateWithLifecycle()
    var loadFailed by remember(cacheKey) { mutableStateOf(false) }
    LaunchedEffect(cacheKey) {
        store.request(cacheKey, archiveFile, entryIndex, entryName, sizeBytes, compressedBytes)
    }
    DisposableEffect(cacheKey) {
        onDispose { store.release(cacheKey) }
    }
    val readyFile = (state as? ArchiveThumbState.Ready)?.file
    LaunchedEffect(readyFile, loadFailed) {
        onLoadedChange(readyFile != null && !loadFailed)
    }
    if (readyFile != null && !loadFailed) {
        val context = LocalContext.current
        AsyncImage(
            model = remember(readyFile) {
                ImageRequest.Builder(context)
                    .data(readyFile)
                    .crossfade(false)
                    .build()
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = { loadFailed = true },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        placeholder()
    }
}

private const val CHEVRON_ROTATE_MS = 220
private val INDENT_STEP = 16.dp

internal fun openFileWith(
    context: Context,
    displayName: String,
    localPath: String,
    mimeType: String,
    chooserTitle: String,
    failureMessage: String,
    // vc231: the failure shows on the caller's swipe-dismissable
    // snackbar, not a Toast.
    onFailureMessage: (String) -> Unit
) {
    runCatching {
        val uri = when {
            localPath.startsWith("content://") || localPath.startsWith("file://") ->
                Uri.parse(localPath)
            else -> FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(localPath)
            )
        }
        val resolvedMimeType = MimeTypes.resolve(displayName, mimeType)
            .takeUnless { it == MimeTypes.GENERIC }
            ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, displayName, uri)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }.onFailure {
        onFailureMessage(failureMessage)
    }
}

/**
 * vc241: share the open archive entry. Media/PDF previews already hold a
 * verified extracted temp file — share that file (FileProvider, cache-path)
 * under the entry's real name and mime. Text/document previews share their
 * text. A video placeholder has no bytes yet: honest message, never a dead
 * tap. Any platform failure speaks on the snackbar.
 */
internal fun shareArchiveEntryPreview(
    context: Context,
    preview: ArchiveEntryPreview,
    chooserTitle: String,
    onFailureMessage: (String) -> Unit
) {
    runCatching {
        val intent = when (preview) {
            is ArchiveEntryPreview.Image -> shareEntryFileIntent(context, preview.name, preview.path)
            is ArchiveEntryPreview.Audio -> shareEntryFileIntent(context, preview.name, preview.path)
            is ArchiveEntryPreview.Pdf -> shareEntryFileIntent(context, preview.name, preview.path)
            is ArchiveEntryPreview.Video -> shareEntryFileIntent(context, preview.name, preview.path)
            is ArchiveEntryPreview.Text -> Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, preview.text)
                putExtra(Intent.EXTRA_TITLE, preview.name)
            }
            is ArchiveEntryPreview.VideoPlaceholder -> {
                onFailureMessage("Play or download this video first, then share it.")
                return
            }
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }.onFailure {
        onFailureMessage("Could not share ${preview.name}")
    }
}

private fun shareEntryFileIntent(context: Context, name: String, path: String): Intent {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        File(path)
    )
    return Intent(Intent.ACTION_SEND).apply {
        type = MimeTypes.resolve(name, MimeTypes.fromFileName(name))
            .takeUnless { it == MimeTypes.GENERIC } ?: "*/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newUri(context.contentResolver, name, uri)
    }
}

/**
 * vc238 item 8: player Share never ends in silence. The decision is
 * [planSingleShare] (the selection-share planner's doctrine): a local
 * copy that exists shares as a file via FileProvider with the resolved
 * mime and ClipData (receivers that read the clip grant get access); a
 * remote-only file shares its t.me/c link as text; anything else, and
 * any platform failure, speaks on the snackbar instead of returning
 * silently (the old `localPath ?: return`).
 */
private fun shareFile(
    context: Context,
    file: DriveFile,
    chooserTitle: String,
    onFailureMessage: (String) -> Unit
) {
    val localExists = file.localPath?.let { path ->
        path.startsWith("content://") || path.startsWith("file://") ||
            runCatching { File(path).isFile }.getOrDefault(false)
    } ?: false
    val plan = planSingleShare(file, localExists)
    runCatching {
        when (plan.kind) {
            SingleShareKind.FILE -> {
                val path = plan.localPath ?: error("file plan without a path")
                val uri = when {
                    path.startsWith("content://") || path.startsWith("file://") ->
                        Uri.parse(path)
                    else -> FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        File(path)
                    )
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = plan.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TITLE, file.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                }
                context.startActivity(Intent.createChooser(intent, chooserTitle))
            }
            SingleShareKind.LINK -> {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, plan.link)
                    putExtra(Intent.EXTRA_TITLE, file.name)
                }
                context.startActivity(Intent.createChooser(intent, chooserTitle))
            }
            SingleShareKind.UNAVAILABLE ->
                onFailureMessage(plan.failureMessage ?: "Could not share ${file.name}")
        }
    }.onFailure {
        onFailureMessage("Could not share ${file.name}")
    }
}

val PreviewTopBarHeight = 64.dp

/** In-archive overlay header band below the status bar (48dp button + 2x4dp). */
val ArchiveOverlayHeaderHeight = 56.dp

/**
 * Zoom-pill clearance over the viewport bottom: 16dp pill padding
 * + 48dp pill + 16dp breathing gap. With the navigation inset it
 * forms the document bottom inset (clamp, scrollbar track).
 */
val DocZoomPillClearance = 80.dp

/**
 * vc183 item 8: which viewer pages carry the top-bar Download button — photos
 * and videos only, the two surfaces the field ask names. Every other preview
 * type keeps its chrome exactly as before (its Download stays where it already
 * lives: the overflow menu, the RequiresDownload empty state, and so on).
 */
internal fun showsViewerDownloadButton(category: FileCategory): Boolean =
    category == FileCategory.IMAGE || category == FileCategory.VIDEO

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }
}

private const val TEXT_SCALE_SAVE_DELAY_MS = 400L
