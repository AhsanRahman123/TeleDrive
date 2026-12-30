package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.drdisagree.teledrive.core.publish.PublishInteractionGate
import com.drdisagree.teledrive.presentation.components.DesktopHorizontalScrollbar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VisibilityOff
import com.drdisagree.teledrive.presentation.components.ActionMenu
import com.drdisagree.teledrive.presentation.components.MenuAction
import com.drdisagree.teledrive.resources.common_make_available_offline
import com.drdisagree.teledrive.resources.common_organize
import com.drdisagree.teledrive.resources.common_remove_from_offline
import com.drdisagree.teledrive.resources.common_storage_actions
import com.drdisagree.teledrive.resources.files_archive
import com.drdisagree.teledrive.resources.files_copy
import com.drdisagree.teledrive.resources.files_copy_here
import com.drdisagree.teledrive.resources.files_copy_to
import com.drdisagree.teledrive.resources.files_new_folder
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.preview_remove_favorites
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.components.galleryGridColumnsForWindow
import com.drdisagree.teledrive.presentation.files.FolderPickerHost
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.resources.files_move_to
import com.drdisagree.teledrive.resources.files_move_here
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import com.drdisagree.teledrive.presentation.components.SlimFilterChip
import com.drdisagree.teledrive.presentation.components.UiBreathing
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.koin.compose.viewmodel.koinViewModel
import androidx.window.core.layout.WindowSizeClass
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_add_favorites
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_create
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_copy_link
import com.drdisagree.teledrive.resources.common_link_copied
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_free_space
import com.drdisagree.teledrive.resources.files_delete_local
import com.drdisagree.teledrive.resources.files_delete_local_copies
import com.drdisagree.teledrive.resources.files_only_files_verified_telegram
import com.drdisagree.teledrive.resources.collection_favorites_title
import com.drdisagree.teledrive.resources.collection_offline_title
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_rename_file
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_select_range
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.presentation.properties.PropertiesDialog
import com.drdisagree.teledrive.presentation.properties.SelectionTitleWithSize
import com.drdisagree.teledrive.resources.common_select
import com.drdisagree.teledrive.resources.common_share
import com.drdisagree.teledrive.resources.common_upload
import com.drdisagree.teledrive.resources.date_days_ago
import com.drdisagree.teledrive.resources.date_today
import com.drdisagree.teledrive.resources.date_yesterday
import com.drdisagree.teledrive.resources.gallery_albums_appear_organise_media
import com.drdisagree.teledrive.resources.gallery_favorite_media_hint
import com.drdisagree.teledrive.resources.gallery_no_albums
import com.drdisagree.teledrive.resources.app_no_results
import com.drdisagree.teledrive.resources.app_nothing_matches_search
import com.drdisagree.teledrive.resources.gallery_no_favorite_media
import com.drdisagree.teledrive.resources.gallery_no_media
import com.drdisagree.teledrive.resources.gallery_no_photos
import com.drdisagree.teledrive.resources.gallery_no_videos
import com.drdisagree.teledrive.resources.gallery_no_audio
import com.drdisagree.teledrive.resources.gallery_photos_appear_here
import com.drdisagree.teledrive.resources.gallery_videos_appear_here
import com.drdisagree.teledrive.resources.gallery_audio_appear_here
import com.drdisagree.teledrive.resources.gallery_new_album
import com.drdisagree.teledrive.resources.gallery_filter_backed_up
import com.drdisagree.teledrive.resources.gallery_filter_no_thumbnail
import com.drdisagree.teledrive.resources.gallery_filter_with_thumbnail
import com.drdisagree.teledrive.resources.gallery_filter_not_backed_up
import com.drdisagree.teledrive.resources.gallery_view_grid
import com.drdisagree.teledrive.resources.gallery_view_list
import com.drdisagree.teledrive.resources.gallery_search_hint
import com.drdisagree.teledrive.resources.gallery_search_hint_albums
import com.drdisagree.teledrive.resources.gallery_search_hint_photos
import com.drdisagree.teledrive.resources.gallery_search_hint_songs
import com.drdisagree.teledrive.resources.gallery_search_hint_songs_folders
import com.drdisagree.teledrive.resources.gallery_search_hint_videos
import com.drdisagree.teledrive.resources.gallery_audio_mode_all
import com.drdisagree.teledrive.resources.gallery_audio_mode_folders
import com.drdisagree.teledrive.resources.gallery_audio_no_folder_match
import com.drdisagree.teledrive.resources.gallery_audio_no_folders
import com.drdisagree.teledrive.resources.gallery_audio_no_folders_hint
import com.drdisagree.teledrive.resources.gallery_audio_play_all
import com.drdisagree.teledrive.resources.gallery_audio_play_all_subfolders
import com.drdisagree.teledrive.resources.gallery_audio_shuffle
import com.drdisagree.teledrive.resources.gallery_audio_shuffle_subfolders
import com.drdisagree.teledrive.resources.gallery_audio_songs_here
import com.drdisagree.teledrive.resources.gallery_audio_subfolders
import com.drdisagree.teledrive.domain.model.AudioGalleryMode
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.PlayArrow
import com.drdisagree.teledrive.resources.gallery_shuffle_all
import com.drdisagree.teledrive.resources.gallery_tab_all
import com.drdisagree.teledrive.resources.gallery_tab_audio
import com.drdisagree.teledrive.resources.gallery_tab_photos
import com.drdisagree.teledrive.resources.gallery_tab_videos
import com.drdisagree.teledrive.resources.gallery_clear_filters
import com.drdisagree.teledrive.resources.gallery_clear_search
import com.drdisagree.teledrive.resources.files_queued_for_download
import com.drdisagree.teledrive.resources.snackbar_view_transfers
import com.drdisagree.teledrive.resources.gallery_photos_videos_appear_here
import com.drdisagree.teledrive.resources.gallery_title
import com.drdisagree.teledrive.resources.info_details
import com.drdisagree.teledrive.resources.nav_gallery
import com.drdisagree.teledrive.resources.preview_share_chooser_title
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.common.DayBucket
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.components.RefreshAction
import com.drdisagree.teledrive.presentation.components.RefreshableContent
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FileInfoSheet
import com.drdisagree.teledrive.presentation.components.FileGridItem
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.onDesktopContextClick
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FileListSkeleton
import com.drdisagree.teledrive.presentation.components.MediaGridSkeleton
import com.drdisagree.teledrive.presentation.components.ErrorState
import com.drdisagree.teledrive.presentation.components.rememberLoadTimedOut
import com.drdisagree.teledrive.presentation.components.InlineLoading
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.presentation.components.PagingAppendLoading
import com.drdisagree.teledrive.presentation.components.searchShowsLoading
import com.drdisagree.teledrive.presentation.components.pagingAppendShowsLoading
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.pinchZoom
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.presentation.common.rememberPosition

@Composable
private fun DayHeaderRow(dayStartMillis: Long, modifier: Modifier = Modifier) {
    Text(
        text = when (val bucket = Formatters.dayBucket(dayStartMillis)) {
            DayBucket.Today -> stringResource(Res.string.date_today)
            DayBucket.Yesterday -> stringResource(Res.string.date_yesterday)
            is DayBucket.DaysAgo -> stringResource(Res.string.date_days_ago, bucket.days)
            is DayBucket.Absolute -> bucket.text
        },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .semantics { heading() }
            .padding(start = space.xs, top = space.md, bottom = space.xs)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryTabSelector(
    selected: GalleryTab,
    onSelect: (GalleryTab) -> Unit
) {
    // Demo-3 segmented form (spec §5.4): the same segmented control family
    // the Files view control uses (Slice 3). Tab semantics are unchanged —
    // every segment calls the same onSelect(tab) -> GalleryViewModel.setTab,
    // with the same GalleryTab.entries order and label resources.
    // vc190 Note 4 / fix-ci1: the row keeps its scoped SegmentedButtons —
    // in CMP material3 1.12.0-alpha03 those are the ONLY SegmentedButton
    // overloads (there is no standalone one; the first Note 4 attempt used
    // standalone calls in a plain Row and did not compile). Inside the row
    // each segment carries weight(1f) (library implementation), so the five
    // segments divide the row's own measured width equally — at full screen
    // width that was ~65 dp per segment and "Albums" ellipsised to "Albu…".
    // The row is therefore given an explicit 500 dp width inside a
    // horizontally scrollable Row: (500 + 4) / 5 ≈ 100 dp per segment,
    // which covers a segment's full content budget from the library tokens
    // (12+12 dp content padding + 18 dp selected-check icon + 8 dp icon
    // spacing, both always reserved by the segment content measure policy,
    // + ~50 dp for the widest label at labelLarge), so no label truncates
    // in the selected or unselected state; the outer Row scrolls instead.
    // The scroll is horizontal-only, so it does not fight the screen's
    // vertical scrolling or pull gestures.
    // vc240 item 17: the selected segment scrolls into view — the
    // 500dp row in a narrower viewport could leave it off-screen.
    val scrollState = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(selected) {
        val segmentPx = with(density) { (500.dp / GalleryTab.entries.size).toPx() }
        val index = GalleryTab.entries.indexOf(selected).coerceAtLeast(0)
        val target = galleryTabScrollTarget(
            selectedIndex = index,
            segmentPx = segmentPx.toInt(),
            viewportPx = scrollState.viewportSize,
            maxScrollPx = scrollState.maxValue
        )
        if (target != null) scrollState.animateScrollTo(target)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = space.lg, vertical = space.sm)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.width(500.dp)) {
            GalleryTab.entries.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = GalleryTab.entries.size
                    ),
                    label = {
                        Text(
                            text = stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<MediaAlbum>,
    columns: Int,
    viewMode: ViewMode,
    bottomPadding: Dp,
    onOpenAlbum: (MediaAlbum) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    selectionMode: Boolean,
    selectedAlbumIds: Set<String>,
    onToggleAlbum: (String) -> Unit,
    onStartRange: () -> Unit,
    onRange: (IntRange, Boolean) -> Unit,
    onEndRange: () -> Unit,
    shortcuts: CollectionShortcuts,
    emptyTitle: String? = null,
    emptyDescription: String? = null,
    /** vc265: card badge label; Albums default unchanged, audio
     * folder cards pass null (no "N Album" badge). */
    cardKindLabel: String? = "Album"
) {
    if (albums.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.PhotoLibrary,
            title = emptyTitle ?: stringResource(Res.string.gallery_no_albums),
            description = emptyDescription
                ?: stringResource(Res.string.gallery_albums_appear_organise_media)
        )
        return
    }
    // Mirrors FilesScreen's touchRangeSelection: on touch platforms the
    // container drag-select owns the long-press (it paints the range), so the
    // card's own long-click must not also toggle; on desktop it toggles, like
    // the Files rows. Either way the card's combinedClickable absorbs the
    // long-press so no click fires on release — a plain clickable let the
    // release click unselect the album the hold had just selected.
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    val onAlbumLongClick: (MediaAlbum) -> Unit = { album ->
        if (!touchRangeSelection) album.folderId?.let(onToggleAlbum)
    }
    if (viewMode == ViewMode.LIST) {
        val listState = rememberLazyListState()
        val albumDragSelect = rememberDragSelect(
            listState = listState,
            onStart = onStartRange,
            isSelected = { index ->
                albums.getOrNull(index)?.folderId?.let(selectedAlbumIds::contains) == true
            },
            onRange = onRange,
            onEnd = onEndRange
        )
        val keyboard = rememberKeyboardCollection(listState)
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 10.dp)
                .then(albumDragSelect)
                .keyboardCollection(keyboard, albums.size, shortcuts),
            // vc280 Note 86: first row clear of the small scroll pill.
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = UiBreathing.scrollPillTopClearanceDp().dp,
                bottom = 12.dp + bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listItemsIndexed(
                albums,
                key = { _, album -> album.folderId ?: UNFILED_ALBUM_KEY },
                contentType = { _, _ -> "album" }
            ) { index, album ->
                AlbumListItem(
                    album = album,
                    number = index + 1,
                    onClick = {
                        val folderId = album.folderId
                        if (selectionMode && folderId != null) onToggleAlbum(folderId)
                        else onOpenAlbum(album)
                    },
                    onLongClick = { onAlbumLongClick(album) },
                    selectionMode = selectionMode,
                    selected = album.folderId?.let(selectedAlbumIds::contains) == true,
                    onSelectionChange = album.folderId?.let { id -> { checked ->
                        if (checked != (id in selectedAlbumIds)) onToggleAlbum(id)
                    } },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                )
            }
            }
            DesktopScrollEdgeControls(
                state = listState,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
            )
            DesktopVerticalScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }
    } else {
        val gridState = rememberLazyGridState()
        val albumDragSelect = rememberDragSelect(
            gridState = gridState,
            onStart = onStartRange,
            isSelected = { index ->
                albums.getOrNull(index)?.folderId?.let(selectedAlbumIds::contains) == true
            },
            onRange = onRange,
            onEnd = onEndRange
        )
        val keyboard = rememberKeyboardCollection(gridState, columns)
        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 10.dp)
                .then(albumDragSelect)
                .keyboardCollection(keyboard, albums.size, shortcuts)
                .pinchZoom(onZoomIn = onZoomIn, onZoomOut = onZoomOut),
            // vc280 Note 86: first row clear of the small scroll pill.
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = UiBreathing.scrollPillTopClearanceDp().dp,
                bottom = 12.dp + bottomPadding
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(
                albums,
                key = { _, album -> album.folderId ?: UNFILED_ALBUM_KEY },
                contentType = { _, _ -> "album" }
            ) { index, album ->
                AlbumCard(
                    album = album,
                    number = index + 1,
                    kindLabel = cardKindLabel,
                    onClick = {
                        val folderId = album.folderId
                        if (selectionMode && folderId != null) onToggleAlbum(folderId)
                        else onOpenAlbum(album)
                    },
                    onLongClick = { onAlbumLongClick(album) },
                    selectionMode = selectionMode,
                    selected = album.folderId?.let(selectedAlbumIds::contains) == true,
                    onSelectionChange = album.folderId?.let { id -> { checked ->
                        if (checked != (id in selectedAlbumIds)) onToggleAlbum(id)
                    } },
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                )
            }
            }
            DesktopScrollEdgeControls(
                state = gridState,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp)
            )
            DesktopVerticalScrollbar(
                state = gridState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
        }
    }
}

private const val UNFILED_ALBUM_KEY = "__unfiled__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenAlbum: (MediaAlbum) -> Unit = {},
    onOpenAudioFolder: (AudioFolderNode) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenTransfers: () -> Unit = {},
    onViewThumbnailQueue: () -> Unit = {},
    viewModel: GalleryViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val androidLayout = LocalAndroidLayout.current
    val selectionModeEnabled by viewModel.selectionModeEnabled.collectAsStateWithLifecycle()
    val selectionMode = state.selectionMode || selectionModeEnabled
    // Mirrors FilesScreen's touchRangeSelection (and AlbumGrid's above): on
    // touch platforms the container drag-select owns the long-press, so a media
    // row's own long-click must NOT also toggle its item — the toggle races the
    // drag's anchor read (DragSelect reads isSelected(anchor) after onStart) and
    // can flip the anchor before the drag decides select vs unselect, inverting
    // the gesture. Files rows and the album cards already guard this; the media
    // rows were the one surface that did not (vc200 Item 10b audit).
    val touchRangeSelection = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    val media = viewModel.pagedMedia.collectAsLazyPagingItems()
    // vc235 item 15: live numbering over media only (day headers unnumbered),
    // recomputed from the loaded snapshot so sort/filter/move renumber at once.
    val mediaNumbers = remember(media.itemSnapshotList) {
        com.drdisagree.teledrive.presentation.components.mediaOnlyNumbers(
            media.itemSnapshotList.map { item ->
                when (item) {
                    is GalleryListItem.Media -> true
                    is GalleryListItem.DayHeader -> false
                    null -> null
                }
            }
        )
    }
    val shuffleScope = rememberCoroutineScope()
    // Note 37: Shuffle-all belongs to the audio contexts — the Audio tab, and
    // an album view filtered to its audio files.
    // vc263: Audio Folders mode (root cards) and inside one audio folder.
    // vc265: while searching, Folders root shows the global song results
    // (Files-search parity) instead of folder-name matches only; clearing
    // the query returns to the folder cards. Folder jump results can be
    // layered above the song list by the UI round.
    val audioFoldersRoot = state.tab == GalleryTab.AUDIO &&
        !state.isAlbumView && !state.isAudioFolderView &&
        state.audioMode == AudioGalleryMode.FOLDERS &&
        state.filters.searchQuery.isBlank()
    val audioShuffleContext = state.tab == GalleryTab.AUDIO &&
        !state.isAlbumView && !state.isAudioFolderView && !audioFoldersRoot
    val galleryFiltersScrollState = rememberScrollState()
    // The gallery renders exactly the selected column count on every window size;
    // galleryGridColumnsForWindow no longer adds hidden wide-window columns.
    val isWideWindow = currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val mediaGridColumns = galleryGridColumnsForWindow(state.gridSize, isWideWindow)
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    var confirmTrash by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var showMovePicker by remember { mutableStateOf(false) }
    var showCopyPicker by remember { mutableStateOf(false) }
    var showCreateAlbum by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showFolderSortMenu by remember { mutableStateOf(false) }
    var confirmDeleteLocal by remember { mutableStateOf(false) }
    var advancedFiltersExpanded by remember { mutableStateOf(false) }
    // vc233: Gallery header manual collapse. The vc232 scroll-driven
    // auto-hide is gone — scrolling the grid has no say over the header.
    // He taps the labelled strip under the tabs/search/chips/advanced-
    // filters stack to put the whole stack away, taps it again to bring
    // it back exactly as left. The choice is persisted (see
    // GalleryViewModel.galleryHeaderCollapsed), so it holds across
    // leaving and returning to Gallery; null while it loads.
    val persistedHeaderCollapsed by viewModel.galleryHeaderCollapsed
        .collectAsStateWithLifecycle()
    // The tap answers instantly from local state; persistence writes
    // behind it. The stored choice is applied once, when it loads.
    var headerChoiceLoaded by remember { mutableStateOf(false) }
    val headerState = remember {
        GalleryHeaderManualState(
            onCollapsedChange = viewModel::setGalleryHeaderCollapsed
        )
    }
    LaunchedEffect(persistedHeaderCollapsed) {
        val stored = persistedHeaderCollapsed ?: return@LaunchedEffect
        if (!headerChoiceLoaded) {
            headerChoiceLoaded = true
            headerState.updateCollapsed(stored)
        }
    }

    val albumShortcuts = CollectionShortcuts(
        onToggleSelect = { index ->
            state.albums.getOrNull(index)?.folderId?.let(viewModel::toggleAlbumSelection)
        },
        onSelectAll = viewModel::selectAll,
        onDelete = { index ->
            val folderId = state.albums.getOrNull(index)?.folderId
            if (folderId != null) {
                if (!selectionMode) viewModel.toggleAlbumSelection(folderId)
                if (viewModel.hasSelection()) confirmTrash = true
            }
        },
        onCopy = { index ->
            if (!selectionMode) state.albums.getOrNull(index)?.folderId?.let(viewModel::toggleAlbumSelection)
            viewModel.copyToClipboardSelected()
        },
        onCut = { index ->
            if (!selectionMode) state.albums.getOrNull(index)?.folderId?.let(viewModel::toggleAlbumSelection)
            viewModel.cutSelected()
        },
        onPaste = viewModel::paste,
        onNewFolder = { showCreateAlbum = true },
        onClear = if (selectionMode) viewModel::clearSelection else null
    )
    val infoTarget by viewModel.infoTarget.collectAsStateWithLifecycle()
    if (showProperties && state.selectionCount > 0) {
        PropertiesDialog(
            fileIds = state.selection,
            folderIds = state.albumSelection,
            onDismiss = { showProperties = false }
        )
    }
    val infoFolderPath by viewModel.infoFolderPath.collectAsStateWithLifecycle()

    LaunchedEffect(selectionMode) {
        if (!selectionMode) showSelectionOverflow = false
    }
    val snackbarHostState = remember { SnackbarHostState() }
    // vc224 item 5: Copy link plumbing (see SelectionCapabilities).
    val clipboardManager = LocalClipboardManager.current
    val copyLinkScope = rememberCoroutineScope()
    val linkCopiedMessage = stringResource(Res.string.common_link_copied)
    val renameTarget by viewModel.renameTarget.collectAsStateWithLifecycle()
    val fileSharer = LocalFileSharer.current
    val shareChooserTitle = stringResource(Res.string.preview_share_chooser_title)

    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            request.linksText?.let {
                clipboardManager.setText(AnnotatedString(it))
            }
            if (request.paths.isNotEmpty()) {
                fileSharer.share(request.paths, request.mimeType, shareChooserTitle)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.copyLinksRequests.collect { request ->
            if (request.linksText.isNotEmpty()) {
                clipboardManager.setText(AnnotatedString(request.linksText))
            }
            snackbarHostState.showSnackbar(request.message)
        }
    }

    val deleteConsentLauncher = LocalDeleteConsentLauncher.current
    LaunchedEffect(Unit) {
        viewModel.deleteConsentRequests.collect { request ->
            deleteConsentLauncher.launch(request) { granted ->
                if (granted) viewModel.retryLocalCopyRemoval()
            }
        }
    }


    val viewTransfersLabel = stringResource(Res.string.snackbar_view_transfers)
    val isThumbnailQueueMessage: (UiText) -> Boolean = { message ->
        message is UiText.Plain &&
            message.value.startsWith("Added ") &&
            message.value.contains("missing thumbnails to the priority queue")
    }
    CollectSnackbarMessages(
        messages = viewModel.messages,
        hostState = snackbarHostState,
        actionLabel = { message ->
            when {
                isThumbnailQueueMessage(message) -> "View queue"
                message is UiText.Resource &&
                    message.resource == Res.string.files_queued_for_download -> viewTransfersLabel
                else -> null
            }
        },
        onAction = { message ->
            if (isThumbnailQueueMessage(message)) onViewThumbnailQueue()
            else onOpenTransfers()
        }
    )

    if (showMovePicker) {
        FolderPickerHost(
            title = stringResource(Res.string.files_move_to),
            confirmLabel = stringResource(Res.string.files_move_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            memoryKey = "gallery.move",
            onConfirm = { target ->
                showMovePicker = false
                viewModel.moveSelected(target)
            },
            onDismiss = { showMovePicker = false }
        )
    }

    if (showCopyPicker) {
        FolderPickerHost(
            title = stringResource(Res.string.files_copy_to),
            confirmLabel = stringResource(Res.string.files_copy_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            memoryKey = "gallery.copy",
            onConfirm = { target ->
                showCopyPicker = false
                viewModel.copySelected(target)
            },
            onDismiss = { showCopyPicker = false }
        )
    }

    if (showCreateAlbum) {
        RenameDialog(
            title = stringResource(Res.string.gallery_new_album),
            initialValue = "",
            confirmLabel = stringResource(Res.string.common_create),
            onConfirm = { name ->
                showCreateAlbum = false
                viewModel.createAlbum(name)
            },
            onDismiss = { showCreateAlbum = false }
        )
    }

    infoTarget?.let { file ->
        FileInfoSheet(
            file = file,
            onDismiss = viewModel::dismissInfo,
            folderPath = infoFolderPath
        )
    }

    if (confirmDeleteLocal) {
        ConfirmDialog(
            title = stringResource(Res.string.files_delete_local_copies),
            message = stringResource(Res.string.files_only_files_verified_telegram),
            confirmLabel = stringResource(Res.string.files_delete_local),
            destructive = true,
            onConfirm = {
                confirmDeleteLocal = false
                viewModel.deleteLocalCopies()
            },
            onDismiss = { confirmDeleteLocal = false }
        )
    }

    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(
                Res.string.common_confirm_trash_count_title,
                state.selectionCount
            ),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            confirmOnEnter = true,
            onConfirm = {
                confirmTrash = false
                viewModel.trashSelected()
            },
            onDismiss = { confirmTrash = false }
        )
    }

    renameTarget?.let { file ->
        RenameDialog(
            title = stringResource(Res.string.common_rename_file),
            initialValue = file.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissRename
        )
    }

    AppBackHandler(enabled = selectionMode) { viewModel.clearSelection() }

    val mediaListState = rememberSaveable(state.tab, saver = LazyListState.Saver) {
        LazyListState()
    }
    val allSelected by viewModel.allSelected.collectAsStateWithLifecycle()
    val previewSequence by viewModel.previewSequence.collectAsStateWithLifecycle()
    val mediaGridState = rememberSaveable(state.tab, saver = LazyGridState.Saver) {
        LazyGridState()
    }
    val scrolled = if (state.viewMode == ViewMode.LIST) mediaListState else mediaGridState
    if (state.viewMode == ViewMode.LIST) {
        mediaListState.rememberPosition(
            viewModel.listPosition,
            media.itemCount,
            endOfPagination = media.loadState.append.endOfPaginationReached
        )
    } else {
        mediaGridState.rememberPosition(
            viewModel.listPosition,
            media.itemCount,
            endOfPagination = media.loadState.append.endOfPaginationReached
        )
    }
    // Same publish-outbox coordination as Files (F1): while either media
    // list is scrolling, the drainer waits instead of invalidating the
    // paging source mid-gesture. The gate expires on its own after scrolling
    // stops, so nothing has to clear it.
    LaunchedEffect(mediaListState.isScrollInProgress) {
        if (mediaListState.isScrollInProgress) {
            while (mediaListState.isScrollInProgress) {
                PublishInteractionGate.keepBusy()
                delay(1_000)
            }
        }
    }
    LaunchedEffect(mediaGridState.isScrollInProgress) {
        if (mediaGridState.isScrollInProgress) {
            while (mediaGridState.isScrollInProgress) {
                PublishInteractionGate.keepBusy()
                delay(1_000)
            }
        }
    }
    val lifted by rememberToolbarLift(scrolled)

    Scaffold(
        snackbarHost = {
            BottomBarSnackbarHost(
                hostState = snackbarHostState,
                applyInset = !selectionMode
            )
        },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = {
                        SelectionTitleWithSize(
                            count = state.selectionCount,
                            fileIds = state.selection,
                            folderIds = state.albumSelection,
                            countText = stringResource(
                                Res.string.common_selection_count,
                                state.selectionCount
                            )
                        )
                    },
                    navigationIcon = {
                        TooltipIconButton(tooltip = stringResource(Res.string.common_clear_selection), onClick = viewModel::clearSelection) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(Res.string.common_clear_selection)
                            )
                        }
                    },
                    actions = {
                        // vc203 (report 82 note 6): same icon surgery as Files —
                        // the select-all toggle carries DoneAll so the dashed-
                        // square SelectAll glyph belongs to range-fill alone.
                        TooltipIconButton(
                            tooltip = stringResource(if (allSelected) Res.string.common_deselect_all else Res.string.common_select_all),
                            onClick = {
                                if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                            }
                        ) {
                            Icon(
                                imageVector = if (allSelected) {
                                    Icons.Filled.Deselect
                                } else {
                                    Icons.Filled.DoneAll
                                },
                                contentDescription = if (allSelected) {
                                    stringResource(Res.string.common_deselect_all)
                                } else {
                                    stringResource(Res.string.common_select_all)
                                }
                            )
                        }
                        // Range-fill button — the same header pattern as
                        // Files. The commit lives in the VM (vc202 W5): the
                        // fill is planned in ID space over the full ordered
                        // id list of the surface that owns the selection
                        // (the albums list when an album selection is
                        // active, otherwise the media query's ids) and
                        // committed through the same range-session state
                        // the drag uses — complete, no skips, add-only,
                        // idempotent. (vc200 planned it here over
                        // `media.peek`, which silently dropped items in
                        // never-loaded paging pages from the range.)
                        // Disabled below two selected items.
                        TooltipIconButton(
                            tooltip = stringResource(Res.string.common_select_range),
                            enabled = state.selectionCount >= 2,
                            onClick = {
                                if (state.albumSelection.isNotEmpty()) {
                                    viewModel.fillAlbumSelectionBetweenExtremes()
                                } else {
                                    viewModel.fillSelectionBetweenExtremes()
                                }
                            }
                        ) {
                            Icon(
                                Icons.Filled.SelectAll,
                                contentDescription = stringResource(Res.string.common_select_range)
                            )
                        }
                        // Note 12 (spec §5.4, Slice 6 mini-ledger): Download is a
                        // direct selection-toolbar action beside Select all, not
                        // buried in the overflow's Storage submenu. It calls the
                        // same GalleryViewModel.downloadSelected() the overflow
                        // item used to call — takeSelection() snapshots and
                        // clears the selection, album (folder) ids are expanded
                        // via fileRepository.fileIdsInTree, and each file is
                        // enqueued through transferRepository.enqueueDownload.
                        // The visibility gate is the overflow item's gate,
                        // unchanged: a file selection with a remote copy, or
                        // any album selection. Rendering the bar never mutates
                        // the selection set.
                        if (state.selectionCount > 0 &&
                            (state.capabilities.canDownload || state.albumSelection.isNotEmpty())
                        ) {
                            TooltipIconButton(
                                tooltip = stringResource(Res.string.common_download),
                                onClick = viewModel::downloadSelected
                            ) {
                                Icon(
                                    Icons.Filled.Download,
                                    contentDescription = stringResource(Res.string.common_download)
                                )
                            }
                        }
                        if (state.selectionCount > 0) {
                            TooltipIconButton(
                                tooltip = stringResource(Res.string.common_move_trash),
                                onClick = { confirmTrash = true }
                            ) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(Res.string.common_move_trash)
                                )
                            }
                            Box {
                                TooltipIconButton(tooltip = stringResource(Res.string.common_actions), onClick = { showSelectionOverflow = true }) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = stringResource(Res.string.common_actions)
                                )
                            }
                            val storage = buildList {
                                // Download is no longer duplicated here: it is
                                // the direct toolbar action beside Select all
                                // above (Note 12, spec §5.4).
                                if (state.capabilities.canUpload) {
                                    add(
                                        MenuAction(
                                            label = stringResource(Res.string.common_upload),
                                            icon = Icons.Filled.Upload
                                        ) { viewModel.uploadSelected() }
                                    )
                                }
                                if (state.capabilities.canFreeUpSpace || state.albumSelection.isNotEmpty()) {
                                    add(
                                        MenuAction(
                                            label = stringResource(Res.string.common_free_space),
                                            icon = Icons.Filled.CleaningServices
                                        ) { confirmDeleteLocal = true }
                                    )
                                }
                            }
                            val organize = buildList {
                                add(
                                    MenuAction(
                                        label = stringResource(
                                            if (state.allSelectedFavorite) {
                                                Res.string.preview_remove_favorites
                                            } else {
                                                Res.string.common_add_favorites
                                            }
                                        ),
                                        icon = if (state.allSelectedFavorite) {
                                            Icons.Filled.Star
                                        } else {
                                            Icons.Filled.StarOutline
                                        }
                                    ) { viewModel.favoriteSelected(!state.allSelectedFavorite) }
                                )
                                add(
                                    MenuAction(
                                        label = stringResource(
                                            if (state.allSelectedAvailableOffline) {
                                                Res.string.common_remove_from_offline
                                            } else {
                                                Res.string.common_make_available_offline
                                            }
                                        ),
                                        icon = Icons.Filled.OfflinePin
                                    ) { viewModel.setSelectedAvailableOffline(!state.allSelectedAvailableOffline) }
                                )
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.files_hide),
                                        icon = Icons.Filled.VisibilityOff
                                    ) { viewModel.hideSelected(true) }
                                )
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.files_archive),
                                        icon = Icons.Filled.Archive
                                    ) { viewModel.archiveSelected(true) }
                                )
                            }
                            val actions = buildList {
                                add(
                                    MenuAction(
                                        label = "Generate thumbnails",
                                        icon = Icons.Filled.Image
                                    ) { viewModel.generateThumbnailsSelected() }
                                )
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.common_share),
                                        icon = Icons.Filled.Share
                                    ) { viewModel.shareSelected() }
                                )
                                // vc235 item 1: Copy link for any selection.
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.common_copy_link),
                                        icon = Icons.Filled.Link
                                    ) { viewModel.copyLinksSelected() }
                                )
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.files_copy),
                                        icon = Icons.Filled.ContentCopy
                                    ) { showCopyPicker = true }
                                )
                                if (state.selection.size == 1 && state.albumSelection.isEmpty()) {
                                    add(
                                        MenuAction(
                                            label = stringResource(Res.string.info_details),
                                            icon = Icons.Outlined.Info
                                        ) { viewModel.showInfoForSelection() }
                                    )
                                    add(
                                        MenuAction(
                                            label = stringResource(Res.string.common_rename),
                                            icon = Icons.Filled.DriveFileRenameOutline
                                        ) { viewModel.requestRenameSelected() }
                                    )
                                }
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.files_move_to),
                                        icon = Icons.AutoMirrored.Filled.DriveFileMove
                                    ) { showMovePicker = true }
                                )
                                if (storage.isNotEmpty()) {
                                    add(
                                        MenuAction(
                                            label = stringResource(Res.string.common_storage_actions),
                                            icon = Icons.Filled.Storage,
                                            children = storage
                                        )
                                    )
                                }
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.common_organize),
                                        icon = Icons.Filled.Tune,
                                        children = organize
                                    )
                                )
                                if (state.selectionCount > 0) {
                                    add(
                                        MenuAction(
                                            label = "Properties",
                                            icon = Icons.Outlined.Info
                                        ) { showProperties = true }
                                    )
                                }
                                add(
                                    MenuAction(
                                        label = stringResource(Res.string.common_move_trash),
                                        icon = Icons.Filled.DeleteOutline
                                    ) { confirmTrash = true }
                                )
                            }
                            ActionMenu(
                                expanded = showSelectionOverflow,
                                onDismissRequest = { showSelectionOverflow = false },
                                actions = actions
                            )
                            }
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = liftedTopAppBarColors(lifted),
                    title = {
                        Text(
                            text = state.albumTitle ?: stringResource(Res.string.gallery_title),
                            maxLines = if (androidLayout) 1 else Int.MAX_VALUE,
                            overflow = if (androidLayout) TextOverflow.Ellipsis else TextOverflow.Clip
                        )
                    },
                    navigationIcon = {
                        onBack?.let {
                            TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = it) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(Res.string.common_back)
                                )
                            }
                        }
                    },
                    actions = {
                        if (state.tab == GalleryTab.ALBUMS && !state.isAlbumView) {
                            TooltipIconButton(tooltip = stringResource(Res.string.gallery_new_album), onClick = { showCreateAlbum = true }) {
                                Icon(
                                    Icons.Filled.CreateNewFolder,
                                    contentDescription = stringResource(Res.string.gallery_new_album)
                                )
                            }
                        }
                        TooltipIconButton(tooltip = stringResource(Res.string.common_select), onClick = viewModel::startSelectionMode) {
                            Icon(
                                Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = stringResource(Res.string.common_select)
                            )
                        }
                        TooltipIconButton(tooltip = "View thumbnail queue", onClick = onViewThumbnailQueue) {
                            Icon(
                                Icons.Filled.CloudQueue,
                                contentDescription = "View thumbnail queue"
                            )
                        }
                        TooltipIconButton(
                            tooltip = stringResource(if (state.viewMode == ViewMode.GRID) Res.string.gallery_view_list else Res.string.gallery_view_grid),
                            onClick = {
                                viewModel.setViewMode(
                                    if (state.viewMode == ViewMode.GRID) ViewMode.LIST else ViewMode.GRID
                                )
                            }
                        ) {
                            Icon(
                                imageVector = if (state.viewMode == ViewMode.GRID) {
                                    Icons.Filled.ViewList
                                } else {
                                    Icons.Filled.GridView
                                },
                                contentDescription = stringResource(
                                    if (state.viewMode == ViewMode.GRID) {
                                        Res.string.gallery_view_list
                                    } else {
                                        Res.string.gallery_view_grid
                                    }
                                )
                            )
                        }
                        if (state.viewMode == ViewMode.GRID && !androidLayout) {
                            TooltipIconButton(
                                tooltip = "Increase gallery thumbnail size",
                                onClick = {
                                    if (state.tab == GalleryTab.ALBUMS && !state.isAlbumView) {
                                        viewModel.zoomAlbumsIn()
                                    } else {
                                        viewModel.zoomIn()
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Filled.ZoomIn,
                                    contentDescription = "Increase gallery thumbnail size"
                                )
                            }
                            TooltipIconButton(
                                tooltip = "Decrease gallery thumbnail size",
                                onClick = {
                                    if (state.tab == GalleryTab.ALBUMS && !state.isAlbumView) {
                                        viewModel.zoomAlbumsOut()
                                    } else {
                                        viewModel.zoomOut()
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Filled.ZoomOut,
                                    contentDescription = "Decrease gallery thumbnail size"
                                )
                            }
                        }
                        TooltipIconButton(tooltip = stringResource(Res.string.files_sort), onClick = { showSortMenu = true }) {
                            Icon(
                                Icons.AutoMirrored.Filled.Sort,
                                contentDescription = stringResource(Res.string.files_sort)
                            )
                        }
                        if (audioFoldersRoot) {
                            // vc263: folder cards sort by their own pair,
                            // never the Albums pair.
                            AlbumSortMenu(
                                expanded = showSortMenu,
                                current = state.audioFolderSortField,
                                direction = state.audioFolderSortDirection,
                                onDismiss = { showSortMenu = false },
                                onSelect = { field, direction ->
                                    showSortMenu = false
                                    viewModel.setAudioFolderSort(field, direction)
                                }
                            )
                        } else if (state.tab == GalleryTab.ALBUMS && !state.isAlbumView) {
                            // vc189 Note 46: Albums sort over the albums-scoped
                            // field set (incl. Item count) with a visible
                            // direction choice, behind the same single Sort
                            // icon — no new header element.
                            AlbumSortMenu(
                                expanded = showSortMenu,
                                current = state.albumSortField,
                                direction = state.albumSortDirection,
                                onDismiss = { showSortMenu = false },
                                onSelect = { field, direction ->
                                    showSortMenu = false
                                    viewModel.setAlbumSort(field, direction)
                                }
                            )
                        } else {
                            SortMenu(
                                expanded = showSortMenu,
                                current = state.sortField,
                                direction = state.sortDirection,
                                onDismiss = { showSortMenu = false },
                                onSelect = { field, direction ->
                                    showSortMenu = false
                                    viewModel.setSort(field, direction)
                                }
                            )
                        }
                        RefreshAction(refreshing = refreshing, onRefresh = viewModel::refresh)
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            // vc233 manual header: the tab selector, search field, filter
            // chips and Advanced filters panel slide away as one stack
            // only when he taps "Hide filters and search" on the strip
            // under them, and slide back only when he taps the strip
            // again. Scrolling never moves it. The stack stays composed
            // while collapsed, so filter choices, search text and the
            // panel's expanded state are exactly as he left them when it
            // returns. While collapsed, the strip shows "Filters on" if a
            // search/filter is narrowing the results (on Albums, the
            // album search text is the only header input that narrows).
            GalleryCollapsibleHeader(
                collapsed = if (headerChoiceLoaded) headerState.collapsed else null,
                onToggle = {
                    headerChoiceLoaded = true
                    headerState.toggle()
                },
                hasActiveFilters = if (state.tab == GalleryTab.ALBUMS &&
                    !state.isAlbumView
                ) {
                    state.filters.searchQuery.isNotBlank()
                } else {
                    state.hasActiveFilters
                },
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                    if (!state.isAlbumView && !state.isAudioFolderView) {
                        GalleryTabSelector(
                            selected = state.tab,
                            onSelect = viewModel::setTab
                        )
                    }
                    if (state.tab == GalleryTab.AUDIO && !state.isAlbumView &&
                        !state.isAudioFolderView
                    ) {
                        // vc263 All / Folders toggle, Audio tab only.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = space.lg, vertical = space.xs)
                        ) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier.width(220.dp)
                            ) {
                                SegmentedButton(
                                    selected = state.audioMode == AudioGalleryMode.ALL,
                                    onClick = {
                                        viewModel.setAudioMode(AudioGalleryMode.ALL)
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                    label = {
                                        Text(
                                            stringResource(
                                                Res.string.gallery_audio_mode_all
                                            )
                                        )
                                    }
                                )
                                SegmentedButton(
                                    selected =
                                        state.audioMode == AudioGalleryMode.FOLDERS,
                                    onClick = {
                                        viewModel.setAudioMode(
                                            AudioGalleryMode.FOLDERS
                                        )
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                    label = {
                                        Text(
                                            stringResource(
                                                Res.string.gallery_audio_mode_folders
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }

            OutlinedTextField(
                value = state.filters.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = space.lg, vertical = space.xs),
                singleLine = true,
                placeholder = {
                    Text(
                        stringResource(
                            when {
                                state.isAudioFolderView || audioFoldersRoot ->
                                    Res.string.gallery_search_hint_songs_folders
                                state.tab == GalleryTab.AUDIO ->
                                    Res.string.gallery_search_hint_songs
                                state.tab == GalleryTab.ALBUMS && !state.isAlbumView ->
                                    Res.string.gallery_search_hint_albums
                                state.tab == GalleryTab.PHOTOS ->
                                    Res.string.gallery_search_hint_photos
                                state.tab == GalleryTab.VIDEOS ->
                                    Res.string.gallery_search_hint_videos
                                else -> Res.string.gallery_search_hint
                            }
                        )
                    )
                },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null)
                },
                trailingIcon = if (state.filters.searchQuery.isNotEmpty()) {
                    {
                        TooltipIconButton(tooltip = stringResource(Res.string.gallery_clear_search), onClick = { viewModel.setSearchQuery("") }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(Res.string.gallery_clear_search)
                            )
                        }
                    }
                } else null
            )

            if (state.tab != GalleryTab.ALBUMS && !audioFoldersRoot &&
                !state.isAudioFolderView
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(galleryFiltersScrollState)
                    .padding(bottom = space.sm)
                        .padding(horizontal = space.lg, vertical = space.xs),
                    horizontalArrangement = Arrangement.spacedBy(space.sm)
                ) {
                    if (state.isAlbumView) {
                        SlimFilterChip(
                            selected = state.filters.mediaType == GalleryMediaType.ALL,
                            onClick = { viewModel.setMediaTypeFilter(GalleryMediaType.ALL) },
                            label = stringResource(Res.string.gallery_tab_all)
                        )
                        SlimFilterChip(
                            selected = state.filters.mediaType == GalleryMediaType.PHOTOS,
                            onClick = { viewModel.setMediaTypeFilter(GalleryMediaType.PHOTOS) },
                            label = stringResource(Res.string.gallery_tab_photos)
                        )
                        SlimFilterChip(
                            selected = state.filters.mediaType == GalleryMediaType.VIDEOS,
                            onClick = { viewModel.setMediaTypeFilter(GalleryMediaType.VIDEOS) },
                            label = stringResource(Res.string.gallery_tab_videos)
                        )
                    }
                    if (audioShuffleContext) {
                        SlimFilterChip(
                            selected = false,
                            onClick = {
                                shuffleScope.launch {
                                    viewModel.shuffleAllTarget()
                                        ?.let { (id, sequence) -> onOpenFile(id, sequence) }
                                }
                            },
                            label = stringResource(Res.string.gallery_shuffle_all),
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Shuffle,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        )
                    }
                    SlimFilterChip(
                        selected = state.filters.favoritesOnly,
                        onClick = { viewModel.setFavoritesFilter(!state.filters.favoritesOnly) },
                        label = stringResource(Res.string.collection_favorites_title)
                    )
                    SlimFilterChip(
                        selected = state.filters.availableOfflineOnly,
                        onClick = { viewModel.setOfflineFilter(!state.filters.availableOfflineOnly) },
                        label = stringResource(Res.string.collection_offline_title)
                    )
                    SlimFilterChip(
                        selected = state.filters.backedUpOnly,
                        onClick = { viewModel.setBackedUpFilter(!state.filters.backedUpOnly) },
                        label = stringResource(Res.string.gallery_filter_backed_up)
                    )
                    SlimFilterChip(
                        selected = state.filters.notBackedUpOnly,
                        onClick = { viewModel.setNotBackedUpFilter(!state.filters.notBackedUpOnly) },
                        label = stringResource(Res.string.gallery_filter_not_backed_up)
                    )
                    SlimFilterChip(
                        selected = state.filters.missingThumbnailOnly,
                        onClick = { viewModel.setMissingThumbnailFilter(!state.filters.missingThumbnailOnly) },
                        label = stringResource(Res.string.gallery_filter_no_thumbnail)
                    )
                    SlimFilterChip(
                        selected = state.filters.withThumbnailOnly,
                        onClick = { viewModel.setWithThumbnailFilter(!state.filters.withThumbnailOnly) },
                        label = stringResource(Res.string.gallery_filter_with_thumbnail)
                    )
                    SlimFilterChip(
                        selected = advancedFiltersExpanded,
                        onClick = { advancedFiltersExpanded = !advancedFiltersExpanded },
                        label = "Advanced filters"
                    )
                    if (state.hasActiveFilters) {
                        TextButton(onClick = viewModel::clearFilters) {
                            Text(stringResource(Res.string.gallery_clear_filters))
                        }
                    }
                }
                    DesktopHorizontalScrollbar(
                        state = galleryFiltersScrollState,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(8.dp)
                    )
                }
            }

            if (advancedFiltersExpanded && state.tab != GalleryTab.ALBUMS &&
                !audioFoldersRoot && !state.isAudioFolderView
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = space.lg, vertical = space.xs),
                    verticalArrangement = Arrangement.spacedBy(space.sm)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        OutlinedTextField(
                            value = state.filters.extensionQuery,
                            onValueChange = { viewModel.setAdvancedFilters(extension = it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Extension") },
                            placeholder = { Text("jpg") }
                        )
                        OutlinedTextField(
                            value = state.filters.minSizeMb,
                            onValueChange = { viewModel.setAdvancedFilters(minSizeMb = it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = gallerySizeInputInvalid(state.filters.minSizeMb),
                            supportingText = if (gallerySizeInputInvalid(state.filters.minSizeMb)) {
                                { Text("Enter a number of MB, or leave blank") }
                            } else null,
                            label = { Text("Min size (MB)") }
                        )
                        OutlinedTextField(
                            value = state.filters.maxSizeMb,
                            onValueChange = { viewModel.setAdvancedFilters(maxSizeMb = it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = gallerySizeInputInvalid(state.filters.maxSizeMb),
                            supportingText = if (gallerySizeInputInvalid(state.filters.maxSizeMb)) {
                                { Text("Enter a number of MB, or leave blank") }
                            } else null,
                            label = { Text("Max size (MB)") }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(space.sm)) {
                        OutlinedTextField(
                            value = state.filters.modifiedAfterDate,
                            onValueChange = { viewModel.setAdvancedFilters(modifiedAfterDate = it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = galleryDateInputInvalid(state.filters.modifiedAfterDate),
                            supportingText = if (galleryDateInputInvalid(state.filters.modifiedAfterDate)) {
                                { Text("Use YYYY-MM-DD, or leave blank") }
                            } else null,
                            label = { Text("Modified from") },
                            placeholder = { Text("YYYY-MM-DD") }
                        )
                        OutlinedTextField(
                            value = state.filters.modifiedBeforeDate,
                            onValueChange = { viewModel.setAdvancedFilters(modifiedBeforeDate = it) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            isError = galleryDateInputInvalid(state.filters.modifiedBeforeDate),
                            supportingText = if (galleryDateInputInvalid(state.filters.modifiedBeforeDate)) {
                                { Text("Use YYYY-MM-DD, or leave blank") }
                            } else null,
                            label = { Text("Modified to") },
                            placeholder = { Text("YYYY-MM-DD") }
                        )
                    }
                    GallerySortControls(
                        sortField = state.sortField,
                        sortDirection = state.sortDirection,
                        onSortSelected = viewModel::setSort,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Use a file extension, size range in MB, and dates in YYYY-MM-DD format.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            }
            }

            if (state.tab == GalleryTab.ALBUMS && !state.isAlbumView) {
                // vc191 Note 6: the Albums tab gates on its own load
                // (albumsLoaded), not the media gate — it shows this same
                // loading state until the albums pipeline has emitted,
                // exactly as it did when both shared `loaded`.
                if (!state.albumsLoaded) {
                    MediaGridSkeleton()
                    return@Column
                }
                val albumCommandFocusRequester = rememberCollectionCommandFocusRequester()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .collectionCommandShortcuts(
                            focusRequester = albumCommandFocusRequester,
                            onSelectAll = { viewModel.selectAll(); true },
                            onDelete = {
                                if (viewModel.hasSelection()) {
                                    confirmTrash = true
                                    true
                                } else false
                            },
                            onCopy = { if (viewModel.hasSelection()) { viewModel.copyToClipboardSelected(); true } else false },
                            onCut = { if (viewModel.hasSelection()) { viewModel.cutSelected(); true } else false },
                            onPaste = { if (viewModel.hasClipboardItems()) { viewModel.paste(); true } else false },
                            onNewFolder = { showCreateAlbum = true; true }
                        )
                ) {
                    AlbumGrid(
                    albums = state.albums,
                    columns = state.albumGridSize,
                    viewMode = state.viewMode,
                    bottomPadding = padding.calculateBottomPadding() +
                        LocalBottomBarInset.current +
                        transferBubbleDockClearanceNow(),
                    onOpenAlbum = onOpenAlbum,
                    onZoomIn = viewModel::zoomAlbumsIn,
                    onZoomOut = viewModel::zoomAlbumsOut,
                    selectionMode = selectionMode,
                    selectedAlbumIds = state.albumSelection,
                    onToggleAlbum = viewModel::toggleAlbumSelection,
                    onStartRange = viewModel::startAlbumRangeSelection,
                    onRange = { range, shouldSelect ->
                        viewModel.extendAlbumRangeSelection(
                            range.mapNotNull { state.albums.getOrNull(it)?.folderId },
                            shouldSelect
                        )
                    },
                    onEndRange = viewModel::endAlbumRangeSelection,
                    shortcuts = albumShortcuts
                    )
                }
                return@Column
            }


            if (audioFoldersRoot) {
                // vc263 Folders root: nested tree cards (Drive root pinned),
                // flat jump results while searching. Selection reuses the
                // album-selection machinery; opening goes to the audio
                // folder route, never GalleryAlbum.
                if (!state.audioFoldersLoaded) {
                    FileListSkeleton()
                    return@Column
                }
                val tree = state.audioTree
                val query = state.filters.searchQuery
                val searchingFolders = query.isNotBlank()
                val nodes = when {
                    tree == null -> emptyList()
                    searchingFolders -> tree.search(query)
                    else -> sortAudioFolderNodes(
                        tree.roots,
                        state.audioFolderSortField,
                        state.audioFolderSortDirection
                    )
                }
                if (searchingFolders && nodes.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = space.lg, vertical = space.lg)
                    ) {
                        Text(
                            stringResource(
                                Res.string.gallery_audio_no_folder_match, query
                            ),
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = { viewModel.setSearchQuery("") }) {
                            Text(stringResource(Res.string.gallery_clear_search))
                        }
                    }
                    return@Column
                }
                val nodeByCardId = nodes.associateBy { it.folderId }
                AlbumGrid(
                    albums = nodes.map { it.toCardAlbum(searchResult = searchingFolders) },
                    columns = state.albumGridSize,
                    viewMode = state.viewMode,
                    bottomPadding = padding.calculateBottomPadding() +
                        LocalBottomBarInset.current +
                        transferBubbleDockClearanceNow(),
                    onOpenAlbum = { album ->
                        nodeByCardId[album.folderId]?.let(onOpenAudioFolder)
                    },
                    onZoomIn = viewModel::zoomAlbumsIn,
                    onZoomOut = viewModel::zoomAlbumsOut,
                    selectionMode = selectionMode,
                    selectedAlbumIds = state.albumSelection,
                    onToggleAlbum = viewModel::toggleAlbumSelection,
                    onStartRange = viewModel::startAlbumRangeSelection,
                    onRange = { range, shouldSelect ->
                        viewModel.extendAlbumRangeSelection(
                            range.mapNotNull { nodes.getOrNull(it)?.folderId },
                            shouldSelect
                        )
                    },
                    onEndRange = viewModel::endAlbumRangeSelection,
                    shortcuts = albumShortcuts,
                    emptyTitle = stringResource(Res.string.gallery_audio_no_folders),
                    emptyDescription = stringResource(
                        Res.string.gallery_audio_no_folders_hint
                    ),
                    cardKindLabel = audioFolderCardKindLabel()
                )
                return@Column
            }

            // vc265: hoisted so the song list below renders subfolders
            // as a 2-column grid in the SAME vertical scroll (vc263's
            // sideways LazyRow is gone); header stays pinned above.
            val audioFolderTree = if (state.isAudioFolderView) {
                state.audioTree
            } else {
                null
            }
            val audioFolderNode = audioFolderTree?.node(state.audioFolderId)
            val audioFolderChildren = if (state.isAudioFolderView) {
                sortAudioFolderNodes(
                    audioFolderTree?.childrenOf(state.audioFolderId).orEmpty()
                        .filter {
                            state.filters.searchQuery.isBlank() ||
                                it.name.contains(
                                    state.filters.searchQuery,
                                    ignoreCase = true
                                )
                        },
                    state.audioFolderSortField,
                    state.audioFolderSortDirection
                )
            } else {
                emptyList()
            }
            if (state.isAudioFolderView) {
                val tree = audioFolderTree
                val node = audioFolderNode
                val query = state.filters.searchQuery
                val children = audioFolderChildren
                val directCount = node?.directCount ?: 0
                val subtreeOnly = directCount == 0 && children.isNotEmpty()
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = space.lg, vertical = space.xs)
                ) {
                    val crumbs = tree?.breadcrumb(state.audioFolderId).orEmpty()
                    if (crumbs.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            crumbs.forEachIndexed { index, crumb ->
                                if (index > 0) {
                                    Text(
                                        " / ",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        if (index < crumbs.lastIndex) {
                                            onOpenAudioFolder(crumb)
                                        }
                                    }
                                ) {
                                    Text(
                                        crumb.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (node != null && !node.isDriveRoot) {
                        Text(
                            stringResource(
                                Res.string.gallery_audio_songs_here,
                                node.directCount,
                                (node.subtreeCount - node.directCount)
                                    .coerceAtLeast(0)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = space.xs),
                        horizontalArrangement = Arrangement.spacedBy(space.sm)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                shuffleScope.launch {
                                    viewModel.audioFolderPlayTarget(
                                        shuffle = false, subtree = subtreeOnly
                                    )?.let { (id, sequence) ->
                                        onOpenFile(id, sequence)
                                    }
                                }
                            },
                            enabled = audioFolderPlayEnabled(
                                directCount,
                                node?.subtreeCount ?: directCount
                            ),
                            // Guardian visual: half-width pills at
                            // 360dp — default button padding ate
                            // the label.
                            contentPadding = PaddingValues(
                                horizontal = 12.dp
                            )
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (subtreeOnly) {
                                        Res.string
                                            .gallery_audio_play_all_subfolders
                                    } else {
                                        Res.string.gallery_audio_play_all
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                shuffleScope.launch {
                                    viewModel.audioFolderPlayTarget(
                                        shuffle = true, subtree = subtreeOnly
                                    )?.let { (id, sequence) ->
                                        onOpenFile(id, sequence)
                                    }
                                }
                            },
                            enabled = audioFolderPlayEnabled(
                                directCount,
                                node?.subtreeCount ?: directCount
                            ),
                            contentPadding = PaddingValues(
                                horizontal = 12.dp
                            )
                        ) {
                            Icon(
                                Icons.Filled.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (subtreeOnly) {
                                        Res.string
                                            .gallery_audio_shuffle_subfolders
                                    } else {
                                        Res.string.gallery_audio_shuffle
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (children.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(
                                    Res.string.gallery_audio_subfolders
                                ),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Box {
                                TextButton(
                                    onClick = { showFolderSortMenu = true }
                                ) {
                                    Text(stringResource(Res.string.files_sort))
                                }
                                AlbumSortMenu(
                                    expanded = showFolderSortMenu,
                                    current = state.audioFolderSortField,
                                    direction = state.audioFolderSortDirection,
                                    onDismiss = { showFolderSortMenu = false },
                                    onSelect = { field, direction ->
                                        showFolderSortMenu = false
                                        viewModel.setAudioFolderSort(
                                            field, direction
                                        )
                                    }
                                )
                            }
                        }
                        // vc265: subfolder cards render as a 2-column
                        // grid inside the song list's vertical scroll
                        // below — no sideways row, nothing cut off.
                    }
                }
            }

            val mediaIdAt: (Int) -> String? = { index ->
                (media.peek(index) as? GalleryListItem.Media)?.file?.id
            }
            val listDragSelect = rememberDragSelect(
                listState = mediaListState,
                onStart = viewModel::startRangeSelection,
                isSelected = { index -> mediaIdAt(index)?.let(state.selection::contains) == true },
                onRange = { range, shouldSelect ->
                    viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt), shouldSelect)
                },
                onEnd = viewModel::endRangeSelection
            )
            val gridDragSelect = rememberDragSelect(
                gridState = mediaGridState,
                onStart = viewModel::startRangeSelection,
                isSelected = { index -> mediaIdAt(index)?.let(state.selection::contains) == true },
                onRange = { range, shouldSelect ->
                    viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt), shouldSelect)
                },
                onEnd = viewModel::endRangeSelection
            )
            val isMedia: (Int) -> Boolean = { index ->
                index < media.itemCount && media.peek(index) is GalleryListItem.Media
            }
            val listKeyboard = rememberKeyboardCollection(mediaListState, isItem = isMedia)
            val gridKeyboard = rememberKeyboardCollection(mediaGridState, mediaGridColumns, isMedia)
            val selectIfNone: (Int) -> Unit = { index ->
                if (!selectionMode) mediaIdAt(index)?.let(viewModel::toggleSelection)
            }
            val shortcuts = CollectionShortcuts(
                onToggleSelect = { index -> mediaIdAt(index)?.let(viewModel::toggleSelection) },
                onSelectAll = viewModel::selectAll,
                onDelete = { index ->
                    selectIfNone(index)
                    if (viewModel.hasSelection()) confirmTrash = true
                },
                onRename = { index -> mediaIdAt(index)?.let(viewModel::requestRename) },
                onCopy = { index ->
                    selectIfNone(index)
                    viewModel.copyToClipboardSelected()
                },
                onCut = { index ->
                    selectIfNone(index)
                    viewModel.cutSelected()
                },
                onPaste = viewModel::paste,
                onBack = onBack,
                onClear = if (selectionMode) viewModel::clearSelection else null
            )
            val mediaCommandFocusRequester = rememberCollectionCommandFocusRequester()
            Box(modifier = Modifier.fillMaxSize()) {
            RefreshableContent(
                isRefreshing = refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .fillMaxSize()
                    .collectionCommandShortcuts(
                        focusRequester = mediaCommandFocusRequester,
                        onSelectAll = { viewModel.selectAll(); true },
                        onDelete = {
                            if (viewModel.hasSelection()) {
                                confirmTrash = true
                                true
                            } else false
                        },
                        onCopy = { if (viewModel.hasSelection()) { viewModel.copyToClipboardSelected(); true } else false },
                        onCut = { if (viewModel.hasSelection()) { viewModel.cutSelected(); true } else false },
                        onPaste = { if (viewModel.hasClipboardItems()) { viewModel.paste(); true } else false }
                    )
            ) {
                val galleryLoading = media.isInitialLoad || !state.loaded
                // Retry counter (Backup pattern): spinner returns
                // on retry instead of the timed-out error sticking.
                var loadRetryKey by remember { mutableStateOf(0) }
                val galleryLoadTimedOut = rememberLoadTimedOut(
                    galleryLoading, retryKey = loadRetryKey
                )
                when {
                    galleryLoading && galleryLoadTimedOut ->
                        ErrorState(
                            message = "This section is taking too long to open. " +
                                "Your files are safe — try again.",
                            onRetry = {
                                loadRetryKey++
                                media.refresh()
                            }
                        )
                    galleryLoading -> MediaGridSkeleton()

                    // vc190 Note 3: the empty copy names the section the user
                    // is actually in. The effective section is the tab, or —
                    // inside an album, where the tab is stuck at ALL — the
                    // active media-type filter chip. The Albums tab keeps its
                    // own AlbumGrid empty state and never reaches this branch.
                    // vc263: subfolders-only folder — songs section is
                    // absent, not an empty box under the subfolder cards.
                    // vc265: an audio folder with subfolders (or songs
                    // in its subtree) renders the grid+list below even
                    // with zero direct songs — never a false-empty box.
                    // The empty state is only for a loaded, truly
                    // empty folder.
                    media.itemCount == 0 &&
                        (!state.isAudioFolderView ||
                            audioFolderShowsEmpty(
                                loaded = state.loaded &&
                                    state.audioFoldersLoaded,
                                directSongs = audioFolderNode
                                    ?.directCount ?: 0,
                                subfolderCount = audioFolderChildren.size,
                                subtreeSongs = audioFolderNode
                                    ?.subtreeCount ?: 0
                            )) -> {
                        // vc244: under the Favorites filter the section
                        // copy ("No photos — photos appear here after
                        // import") misleads: media exists, none of it is
                        // starred, and starring a FOLDER does not star
                        // the media inside it. Name the filter instead.
                        if (state.filters.searchQuery.isNotBlank() &&
                            !state.searching
                        ) {
                            EmptyState(
                                icon = Icons.Filled.Search,
                                title = stringResource(Res.string.app_no_results),
                                description = stringResource(
                                    Res.string.app_nothing_matches_search
                                )
                            )
                        } else if (state.filters.favoritesOnly) {
                            EmptyState(
                                icon = Icons.Filled.StarOutline,
                                title = stringResource(Res.string.gallery_no_favorite_media),
                                description = stringResource(Res.string.gallery_favorite_media_hint)
                            )
                        } else {
                        val emptyMediaType = if (state.isAlbumView) {
                            state.filters.mediaType
                        } else {
                            when (state.tab) {
                                GalleryTab.PHOTOS -> GalleryMediaType.PHOTOS
                                GalleryTab.VIDEOS -> GalleryMediaType.VIDEOS
                                GalleryTab.AUDIO -> GalleryMediaType.AUDIO
                                else -> GalleryMediaType.ALL
                            }
                        }
                        when (emptyMediaType) {
                            GalleryMediaType.PHOTOS -> EmptyState(
                                icon = Icons.Outlined.Image,
                                title = stringResource(Res.string.gallery_no_photos),
                                description = stringResource(Res.string.gallery_photos_appear_here)
                            )

                            GalleryMediaType.VIDEOS -> EmptyState(
                                icon = Icons.Outlined.VideoFile,
                                title = stringResource(Res.string.gallery_no_videos),
                                description = stringResource(Res.string.gallery_videos_appear_here)
                            )

                            GalleryMediaType.AUDIO -> EmptyState(
                                icon = Icons.Outlined.AudioFile,
                                title = stringResource(Res.string.gallery_no_audio),
                                description = stringResource(Res.string.gallery_audio_appear_here)
                            )

                            GalleryMediaType.ALL -> EmptyState(
                                icon = Icons.Outlined.Photo,
                                title = stringResource(Res.string.gallery_no_media),
                                description = stringResource(Res.string.gallery_photos_videos_appear_here)
                            )
                        }
                        }
                    }

                    state.viewMode == ViewMode.LIST || state.isAudioFolderView ->
                        Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                        state = mediaListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = 10.dp)
                            .keyboardCollection(
                                listKeyboard,
                                media.itemCount,
                                shortcuts,
                                label = stringResource(Res.string.nav_gallery)
                            )
                            .pinchZoom(
                                onZoomIn = viewModel::zoomIn,
                                onZoomOut = viewModel::zoomOut
                            )
                            .then(listDragSelect),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = UiBreathing.scrollPillTopClearanceDp().dp,
                            bottom = 8.dp + padding.calculateBottomPadding() +
                                LocalBottomBarInset.current +
                                transferBubbleDockClearanceNow()
                        )
                    ) {
                        if (state.isAudioFolderView &&
                            audioFolderChildren.isNotEmpty()
                        ) {
                            val rows = audioSubfolderGridRows(
                                audioFolderChildren
                            )
                            items(
                                count = rows.size,
                                key = { rowIndex ->
                                    "audio-subfolders-$rowIndex"
                                },
                                contentType = { "audio-subfolder-row" }
                            ) { rowIndex ->
                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = 4.dp,
                                            vertical = 5.dp
                                        )
                                ) {
                                    rows[rowIndex].forEach { child ->
                                        AlbumCard(
                                            album = child.toCardAlbum(),
                                            number = audioFolderChildren
                                                .indexOf(child) + 1,
                                            kindLabel =
                                                audioFolderCardKindLabel(),
                                            onClick = {
                                                val id = child.folderId
                                                if (selectionMode &&
                                                    id != null
                                                ) {
                                                    viewModel
                                                        .toggleAlbumSelection(
                                                            id
                                                        )
                                                } else {
                                                    onOpenAudioFolder(child)
                                                }
                                            },
                                            onLongClick = {
                                                if (!touchRangeSelection) {
                                                    child.folderId?.let(
                                                        viewModel::
                                                            toggleAlbumSelection
                                                    )
                                                }
                                            },
                                            selectionMode = selectionMode,
                                            selected = child.folderId
                                                ?.let(
                                                    state.albumSelection::
                                                        contains
                                                ) == true,
                                            onSelectionChange = child
                                                .folderId?.let { id ->
                                                    { checked: Boolean ->
                                                        if (checked !=
                                                            (id in state
                                                                .albumSelection)
                                                        ) {
                                                            viewModel
                                                                .toggleAlbumSelection(
                                                                    id
                                                                )
                                                        }
                                                    }
                                                },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rows[rowIndex].size <
                                        AUDIO_SUBFOLDER_COLUMNS
                                    ) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        items(
                            count = media.itemCount,
                            key = media.itemKey { it.key },
                            contentType = { index ->
                                when (media.peek(index)) {
                                    is GalleryListItem.DayHeader -> "day-header"
                                    is GalleryListItem.Media -> "media"
                                    null -> null
                                }
                            }
                        ) { index ->
                            when (val item = media[index]) {
                                is GalleryListItem.DayHeader -> DayHeaderRow(
                                    dayStartMillis = item.dayStartMillis,
                                    modifier = Modifier.then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                                )

                                is GalleryListItem.Media -> {
                                    val file = item.file
                                    var folderLocation by remember(file.id) {
                                        mutableStateOf<String?>(null)
                                    }
                                    LaunchedEffect(file.folderId) {
                                        folderLocation = viewModel.folderPathLabel(file.folderId)
                                    }
                                    FileListItem(
                                        file = file,
                                        number = mediaNumbers.getOrNull(index) ?: (index + 1),
                                        selected = file.id in state.selection,
                                        selectionMode = selectionMode,
                                        location = folderLocation,
                                        onClick = {
                                            if (selectionMode) {
                                                viewModel.toggleSelection(file.id)
                                            } else {
                                                onOpenFile(file.id, previewSequence)
                                            }
                                        },
                                        onLongClick = {
                                            if (!touchRangeSelection) {
                                                viewModel.toggleSelection(file.id)
                                            }
                                        },
                                        onToggleSelection = { viewModel.toggleSelection(file.id) },
                                        modifier = Modifier
                                            .keyboardCollectionItem(listKeyboard, index)
                                            .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                                            .onDesktopContextClick {
                                                viewModel.selectFileForContext(file.id)
                                                showSelectionOverflow = true
                                            }
                                    )
                                }

                                null -> Unit
                            }
                        }
                        // vc240: paging append tells loading at the end.
                        if (pagingAppendShowsLoading(
                                appendLoading = media.loadState.append is LoadState.Loading,
                                itemCount = media.itemCount
                            )
                        ) {
                            item(key = "paging-append-loading") {
                                PagingAppendLoading()
                            }
                        }
                    }
                        DesktopScrollEdgeControls(
                            state = mediaListState,
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp),
                            totalItemCount = { media.itemCount },
                            endOfPaginationReached = {
                                media.loadState.append.endOfPaginationReached
                            }
                        )
                        DesktopVerticalScrollbar(
                            state = mediaListState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                    }

                    else -> Box(modifier = Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                        state = mediaGridState,
                        columns = GridCells.Fixed(mediaGridColumns),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(end = 10.dp)
                            .keyboardCollection(
                                gridKeyboard,
                                media.itemCount,
                                shortcuts,
                                label = stringResource(Res.string.nav_gallery)
                            )
                            .pinchZoom(
                                onZoomIn = viewModel::zoomIn,
                                onZoomOut = viewModel::zoomOut
                            )
                            .then(gridDragSelect),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = UiBreathing.scrollPillTopClearanceDp().dp,
                            bottom = 12.dp + padding.calculateBottomPadding() +
                                LocalBottomBarInset.current +
                                transferBubbleDockClearanceNow()
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            count = media.itemCount,
                            key = media.itemKey { it.key },
                            contentType = { index ->
                                when (media.peek(index)) {
                                    is GalleryListItem.DayHeader -> "day-header"
                                    is GalleryListItem.Media -> "media"
                                    null -> null
                                }
                            },
                            span = { index ->
                                if (media.peek(index) is GalleryListItem.DayHeader) {
                                    GridItemSpan(maxLineSpan)
                                } else {
                                    GridItemSpan(1)
                                }
                            }
                        ) { index ->
                            when (val item = media[index]) {
                                is GalleryListItem.DayHeader -> DayHeaderRow(
                                    dayStartMillis = item.dayStartMillis,
                                    modifier = Modifier.then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                                )

                                is GalleryListItem.Media -> {
                                    val file = item.file
                                    var folderLocation by remember(file.id) {
                                        mutableStateOf<String?>(null)
                                    }
                                    LaunchedEffect(file.folderId) {
                                        folderLocation = viewModel.folderPathLabel(file.folderId)
                                    }
                                    FileGridItem(
                                        file = file,
                                        number = mediaNumbers.getOrNull(index) ?: (index + 1),
                                        selected = file.id in state.selection,
                                        selectionMode = selectionMode,
                                        compact = true,
                                        location = folderLocation,
                                        onToggleSelection = { viewModel.toggleSelection(file.id) },
                                        onClick = {
                                            if (selectionMode) {
                                                viewModel.toggleSelection(file.id)
                                            } else {
                                                onOpenFile(file.id, previewSequence)
                                            }
                                        },
                                        onLongClick = {
                                            if (!touchRangeSelection) {
                                                viewModel.toggleSelection(file.id)
                                            }
                                        },
                                        modifier = Modifier
                                            .keyboardCollectionItem(gridKeyboard, index)
                                            .then(if (LocalAndroidLayout.current) Modifier else Modifier.animateItem())
                                            .onDesktopContextClick {
                                                viewModel.selectFileForContext(file.id)
                                                showSelectionOverflow = true
                                            }
                                    )
                                }

                                null -> Unit
                            }
                        }
                        if (pagingAppendShowsLoading(
                                appendLoading = media.loadState.append is LoadState.Loading,
                                itemCount = media.itemCount
                            )
                        ) {
                            item(
                                key = "paging-append-loading",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                PagingAppendLoading()
                            }
                        }
                    }
                        DesktopScrollEdgeControls(
                            state = mediaGridState,
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 8.dp),
                            totalItemCount = { media.itemCount },
                            endOfPaginationReached = {
                                media.loadState.append.endOfPaginationReached
                            }
                        )
                        DesktopVerticalScrollbar(
                            state = mediaGridState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                    }
                }
            }
            // vc240: searching told from the keystroke, through the
            // debounce, as a tap-through pill over the media — stale
            // results never sit there saying nothing.
            if (searchShowsLoading(
                    query = state.filters.searchQuery,
                    filtersActive = state.hasActiveFilters,
                    searching = state.searching,
                    debouncePending = state.searching
                )
            ) {
                InlineLoading(
                    stage = LoadingStage.SEARCHING,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
            }
        }
    }
}



/**
 * vc240 item 17: scroll offset that centres the selected gallery tab
 * segment, clamped to the scrollable range; null when nothing can
 * scroll (viewport not measured yet or everything already fits).
 */
internal fun galleryTabScrollTarget(
    selectedIndex: Int,
    segmentPx: Int,
    viewportPx: Int,
    maxScrollPx: Int
): Int? {
    if (viewportPx <= 0 || maxScrollPx <= 0 || segmentPx <= 0) return null
    val centre = selectedIndex * segmentPx + segmentPx / 2
    return (centre - viewportPx / 2).coerceIn(0, maxScrollPx)
}

