package com.drdisagree.teledrive.presentation.platform

import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import android.content.Context
import android.os.Build
import android.os.Environment
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.view.View
import android.view.ViewParent
import android.view.Window
import android.util.LruCache
import android.os.storage.StorageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.drdisagree.teledrive.core.files.FolderSelectionCount
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.core.files.countFolderSelection
import com.drdisagree.teledrive.core.files.folderSizeBytes
import com.drdisagree.teledrive.core.files.minimalFolderRoots
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.picker_folder_mode_title
import com.drdisagree.teledrive.resources.picker_files_mode_title
import com.drdisagree.teledrive.resources.picker_storage_internal
import com.drdisagree.teledrive.resources.picker_search_files
import com.drdisagree.teledrive.resources.picker_show_hidden
import com.drdisagree.teledrive.resources.picker_select_all
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.picker_sort
import com.drdisagree.teledrive.resources.picker_sort_name
import com.drdisagree.teledrive.resources.picker_sort_size
import com.drdisagree.teledrive.resources.picker_sort_modified
import com.drdisagree.teledrive.resources.picker_sort_type
import com.drdisagree.teledrive.resources.picker_filter_all
import com.drdisagree.teledrive.resources.picker_filter_files
import com.drdisagree.teledrive.resources.picker_filter_folders
import com.drdisagree.teledrive.resources.picker_filter_images
import com.drdisagree.teledrive.resources.picker_filter_videos
import com.drdisagree.teledrive.resources.picker_filter_audio
import com.drdisagree.teledrive.resources.picker_filter_documents
import com.drdisagree.teledrive.resources.picker_filter_archives
import com.drdisagree.teledrive.resources.picker_filter_other
import com.drdisagree.teledrive.resources.picker_selected_count
import com.drdisagree.teledrive.resources.picker_choose_files
import com.drdisagree.teledrive.resources.picker_select_current_folder
import com.drdisagree.teledrive.resources.picker_no_items
import com.drdisagree.teledrive.resources.picker_access_required
import com.drdisagree.teledrive.resources.picker_access_summary
import com.drdisagree.teledrive.resources.picker_grant_access
import com.drdisagree.teledrive.resources.picker_use_android_picker
import com.drdisagree.teledrive.resources.common_cancel
import org.jetbrains.compose.resources.stringResource
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay

private data class UploadStorageRoot(
    val name: String,
    val path: String,
    val removable: Boolean
)

private enum class UploadPickerSort {
    NAME, SIZE, MODIFIED, TYPE
}

internal enum class UploadPickerFilter {
    ALL, FILES, FOLDERS, IMAGES, VIDEOS, AUDIO, DOCUMENTS, ARCHIVES, APKS, OTHER
}

internal data class UploadPickerEntry(
    val file: File,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
    /** vc209 Note 1: set only for universal-search results — the containing
     *  folder's absolute path, shown so same-named matches are distinguishable. */
    val parentPathLabel: String? = null
)

@OptIn(FlowPreview::class)
@Composable
fun AndroidUploadPickerDialog(
    context: Context,
    folderMode: Boolean,
    // vc254: folderMode + multiFolderMode = tick several folders to upload.
    multiFolderMode: Boolean = false,
    preferredRefreshRate: Float?,
    showHiddenFiles: Boolean,
    onShowHiddenFilesChange: (Boolean) -> Unit,
    accessRefreshToken: Int,
    onRequestStorageAccess: () -> Unit,
    onUseAndroidPicker: () -> Unit,
    onFilesSelected: (List<String>) -> Unit,
    onFolderSelected: (String) -> Unit,
    onFoldersSelected: (List<String>) -> Unit = {},
    onDismiss: () -> Unit,
    // vc277 (Notes 82/2/64): per-picker memory — last folder, sort field
    // + direction, filter, view and scroll resume until he changes them,
    // surviving restart. [rememberedState] is the persisted BrowsingState
    // snapshot at open; [onRememberState] writes key/value pairs back
    // into it atomically (null removes a key).
    memorySurface: String = "picker.file",
    rememberedState: String = "",
    onRememberState: (Map<String, String?>) -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    // vc277: seed every remembered choice from the persisted snapshot
    // once, at open. Before this the picker always started at the
    // storage root, Name ascending, top of the list — choosing
    // "Date modified" was forgotten on the very next open.
    val initialMemory = remember { rememberedState }
    val initialSort = remember {
        SortMemory.sort(initialMemory, memorySurface)?.let { (field, direction) ->
            UploadPickerSort.entries.firstOrNull { it.name == field }
                ?.let { it to (direction == "DESCENDING") }
        }
    }
    val initialPlace = remember {
        SortMemory.place(initialMemory, memorySurface)?.let { remembered ->
            // Deleted/moved meanwhile: land in the nearest existing
            // parent instead of a blank/unreadable folder.
            var candidate: File? = File(remembered)
            while (candidate != null && !candidate.isDirectory) {
                candidate = candidate.parentFile
            }
            candidate?.absolutePath
        }
    }
    val initialScroll = remember { SortMemory.scroll(initialMemory, memorySurface) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var currentPath by remember { mutableStateOf(initialPlace) }
    var entries by remember { mutableStateOf(emptyList<UploadPickerEntry>()) }
    var loading by remember { mutableStateOf(false) }
    var unreadable by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(initialSort?.first ?: UploadPickerSort.NAME) }
    var descending by remember { mutableStateOf(initialSort?.second ?: false) }
    var filter by remember {
        mutableStateOf(
            SortMemory.place(initialMemory, "$memorySurface.filter")
                ?.let { name -> UploadPickerFilter.entries.firstOrNull { it.name == name } }
                ?: UploadPickerFilter.ALL
        )
    }
    var sortExpanded by remember { mutableStateOf(false) }
    var filterExpanded by remember { mutableStateOf(false) }
    var gridView by remember {
        mutableStateOf(SortMemory.place(initialMemory, "$memorySurface.grid") == "1")
    }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchingStorage by remember { mutableStateOf(false) }

    val roots = remember(context, refreshToken, accessRefreshToken) {
        discoverUploadStorageRoots(context)
    }
    val currentRoot = roots.firstOrNull { root ->
        currentPath == root.path || currentPath?.startsWith(root.path.trimEnd('/') + "/") == true
    }
    val hasStorageAccess = remember(context, refreshToken, accessRefreshToken) {
        canBrowseAllFiles(context)
    }
    // vc209 Note 1 (universal format search): a non-ALL type filter at a storage
    // root searches that whole storage recursively instead of filtering just the
    // root folder. Anywhere else — or with the filter cleared — browsing is the
    // unchanged folder load below.
    val searchMode = filter != UploadPickerFilter.ALL &&
        currentRoot != null && currentPath != null && currentPath == currentRoot.path

    val parentPath = remember(currentPath, currentRoot) {
        val path = currentPath ?: return@remember null
        val root = currentRoot?.path ?: return@remember null
        if (path == root) null else File(path).parentFile?.absolutePath?.takeIf {
            it == root || it.startsWith(root.trimEnd('/') + "/")
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshToken++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(roots, hasStorageAccess) {
        val path = currentPath
        val stillOnMountedVolume = path != null && roots.any { root ->
            path == root.path || path.startsWith(root.path.trimEnd('/') + "/")
        }
        if (!stillOnMountedVolume) {
            currentPath = roots.firstOrNull()?.path
            selectedPaths = emptySet()
            search = ""
        }
    }

    LaunchedEffect(currentPath, showHiddenFiles, search, sort, descending, filter, refreshToken, hasStorageAccess) {
        val path = currentPath ?: run {
            entries = emptyList()
            unreadable = false
            loading = false
            return@LaunchedEffect
        }
        if (!hasStorageAccess) {
            entries = emptyList()
            unreadable = false
            loading = false
            return@LaunchedEffect
        }
        if (searchMode) {
            // The universal-search effect below owns `entries` in this mode.
            loading = false
            return@LaunchedEffect
        }
        loading = true
        unreadable = false
        val loadResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val directory = File(path)
                require(directory.isDirectory && directory.canRead()) { "This folder cannot be read." }
                directory.listFiles().orEmpty()
                    .asSequence()
                    .filter { file -> showHiddenFiles || !isUploadPickerHidden(file) }
                    .filter { file ->
                        search.isBlank() || file.name.contains(search.trim(), ignoreCase = true)
                    }
                    .map { file ->
                        UploadPickerEntry(
                            file = file,
                            isDirectory = file.isDirectory,
                            size = if (file.isFile) file.length().coerceAtLeast(0L) else 0L,
                            modified = file.lastModified()
                        )
                    }
                    .filter { entry -> matchesUploadPickerFilter(entry, filter) }
                    .toList()
                    .sortedWith(uploadPickerComparator(sort, descending))
            }.fold(
                onSuccess = { files -> files to false },
                onFailure = { emptyList<UploadPickerEntry>() to true }
            )
        }
        entries = loadResult.first
        unreadable = loadResult.second
        loading = false
    }

    // vc209 Note 1: recursive whole-storage search. Keyed on everything that can
    // change the result set, so changing the filter, leaving/switching the root,
    // toggling hidden files or closing the dialog cancels the running walk (this
    // effect's coroutine is cancelled, the producer job with it, and the walk
    // polls its isCancelled flag). Batches arrive over a channel and are appended
    // on the main thread — one state write per batch, never per file — so first
    // matches show while the walk is still running.
    LaunchedEffect(searchMode, currentPath, filter, showHiddenFiles, search, sort, descending, refreshToken, hasStorageAccess) {
        if (!searchMode || !hasStorageAccess) {
            searchingStorage = false
            return@LaunchedEffect
        }
        val rootPath = currentPath ?: return@LaunchedEffect
        searchingStorage = true
        unreadable = false
        entries = emptyList()
        val channel = kotlinx.coroutines.channels.Channel<List<UploadPickerSearchHit>>(
            kotlinx.coroutines.channels.Channel.UNLIMITED
        )
        val producer = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                searchUploadPickerStorage(
                    root = File(rootPath),
                    showHiddenFiles = showHiddenFiles,
                    matches = { file ->
                        val entry = UploadPickerEntry(
                            file = file,
                            isDirectory = file.isDirectory,
                            size = if (file.isFile) file.length().coerceAtLeast(0L) else 0L,
                            modified = file.lastModified()
                        )
                        matchesUploadPickerFilter(entry, filter) &&
                            (search.isBlank() || file.name.contains(search.trim(), ignoreCase = true))
                    },
                    isCancelled = { !isActive },
                    onBatch = { batch -> channel.trySend(batch) }
                )
            } finally {
                channel.close()
            }
        }
        for (batch in channel) {
            val newEntries = batch.map { hit ->
                UploadPickerEntry(
                    file = hit.file,
                    isDirectory = hit.file.isDirectory,
                    size = if (hit.file.isFile) hit.file.length().coerceAtLeast(0L) else 0L,
                    modified = hit.file.lastModified(),
                    parentPathLabel = hit.parentPath
                )
            }
            entries = (entries + newEntries).sortedWith(uploadPickerComparator(sort, descending))
        }
        producer.join()
        searchingStorage = false
    }

    val selectableEntries = if (multiFolderMode) entries.filter { it.isDirectory } else entries
    val allVisibleSelected = selectableEntries.isNotEmpty() &&
        selectableEntries.all { it.file.absolutePath in selectedPaths }

    // vc254 preview counting: off the UI thread, cancellable, honest progress.
    var selectionCount by remember { mutableStateOf<FolderSelectionCount?>(null) }
    var counting by remember { mutableStateOf(false) }
    var countCancelled by remember { mutableStateOf(false) }
    var countJob by remember { mutableStateOf<Job?>(null) }
    val countScope = rememberCoroutineScope()
    var countToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(multiFolderMode, selectedPaths) {
        val token = ++countToken
        countJob?.cancel()
        if (!multiFolderMode || selectedPaths.isEmpty()) {
            selectionCount = null
            counting = false
            countCancelled = false
            return@LaunchedEffect
        }
        countCancelled = false
        counting = true
        val paths = selectedPaths.toList()
        val job = countScope.launch(Dispatchers.IO) {
            val result = countFolderSelection(
                paths,
                isCancelled = { !isActive },
                onProgress = { progress ->
                    launch(Dispatchers.Main) {
                        if (token == countToken) selectionCount = progress
                    }
                }
            )
            launch(Dispatchers.Main) {
                if (token == countToken) {
                    if (result != null) selectionCount = result
                    counting = false
                }
            }
        }
        countJob = job
    }

    fun toggleEntry(entry: UploadPickerEntry) {
        val path = entry.file.absolutePath
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val pickerScope = rememberCoroutineScope()
    fun resetPickerScroll() {
        pickerScope.launch {
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
        }
        onRememberState(mapOf(SortMemory.scrollKey(memorySurface) to "0,0"))
    }

    fun openEntry(entry: UploadPickerEntry) {
        currentPath = entry.file.absolutePath
        resetPickerScroll()
        // vc254: multi-folder selection survives navigation (pick a folder,
        // open another, tick more; parent+child overlap is deduped later).
        if (!multiFolderMode) selectedPaths = emptySet()
        search = ""
    }

    // Row tap semantics: a folder opens only when nothing is selected (folder mode
    // never has a selection, so there it always opens). While a selection is active,
    // tapping any row — folder or file — toggles it instead, so an item can be
    // un-selected without being navigated into. The row's "Open" button always opens
    // (UploadPickerListItem's onOpen), regardless of the selection.
    fun entryTap(entry: UploadPickerEntry) {
        if (multiFolderMode) {
            // Tick with the checkbox or long-press; once something is ticked,
            // tapping a folder toggles it. "Open" always navigates.
            if (entry.isDirectory && selectedPaths.isNotEmpty()) toggleEntry(entry)
            else if (entry.isDirectory) openEntry(entry)
            return
        }
        if (entry.isDirectory && (folderMode || selectedPaths.isEmpty())) {
            openEntry(entry)
        } else if (!folderMode) {
            toggleEntry(entry)
        }
    }

    // vc277: write every remembered choice back as it changes, so
    // closing the picker (or force-stopping the app) loses nothing.
    LaunchedEffect(sort, descending, filter, gridView, currentPath) {
        onRememberState(
            mapOf(
                SortMemory.sortKey(memorySurface) to
                    "${sort.name}|${if (descending) "DESCENDING" else "ASCENDING"}",
                SortMemory.placeKey("$memorySurface.filter") to filter.name,
                SortMemory.placeKey("$memorySurface.grid") to if (gridView) "1" else "0",
                SortMemory.placeKey(memorySurface) to currentPath
            )
        )
    }

    // vc277: restore the remembered scroll once the remembered folder's
    // entries have loaded (only there — a different folder starts at
    // its top), then keep writing the place back, debounced.
    var scrollRestored by remember { mutableStateOf(false) }
    LaunchedEffect(entries.isNotEmpty(), loading, currentPath) {
        if (scrollRestored || loading || entries.isEmpty()) return@LaunchedEffect
        if (currentPath != initialPlace) {
            scrollRestored = true
            return@LaunchedEffect
        }
        val (index, offset) = initialScroll ?: (0 to 0)
        val target = index.coerceIn(0, entries.lastIndex)
        listState.scrollToItem(target, offset)
        gridState.scrollToItem(target, offset)
        scrollRestored = true
    }
    LaunchedEffect(listState, gridState, gridView, scrollRestored) {
        if (!scrollRestored) return@LaunchedEffect
        snapshotFlow {
            if (gridView) {
                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            } else {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
        }.distinctUntilChanged().debounce(400.milliseconds).collect { (index, offset) ->
            onRememberState(
                mapOf(
                    SortMemory.scrollKey(memorySurface) to
                        "${index.coerceAtLeast(0)},${offset.coerceAtLeast(0)}"
                )
            )
        }
    }
    // vc210 Note 9: jump-to-top / jump-to-bottom pill for the universal-search
    // results, reusing the Files screen's pill (DesktopScrollEdgeControls:
    // translucent row, top button animateScrollToItem(0), bottom button
    // animateScrollToItem(last)). The scroll-edge pairs are read through
    // derivedStateOf (the Files screen's own reading pattern) so scrolling
    // does not recompose the whole dialog; whether the pill is shown at all
    // is the host-tested rule in UploadPickerScrollEdge.kt — search results
    // only, and only when they actually scroll (results that fit on one
    // screen show no pill, and unfiltered browsing is untouched).
    val listScrollEdges by remember {
        derivedStateOf { listState.canScrollBackward to listState.canScrollForward }
    }
    val gridScrollEdges by remember {
        derivedStateOf { gridState.canScrollBackward to gridState.canScrollForward }
    }
    val showListScrollPill = uploadPickerScrollPillVisible(
        searchMode, listScrollEdges.first, listScrollEdges.second
    )
    val showGridScrollPill = uploadPickerScrollPillVisible(
        searchMode, gridScrollEdges.first, gridScrollEdges.second
    )
    var dragBase by remember { mutableStateOf<Set<String>?>(null) }

    // The same long-press drag-painting the Files screen uses (#64), shared via
    // rememberDragSelect: a long-press anchors on a row, then dragging paints the whole
    // range (starting on a selected row erases instead), with edge auto-scroll. The helper
    // consumes nothing before the long-press lands, so taps, checkboxes and ordinary
    // scrolling are untouched. Painting is snapshot-based: rows that fall out of the range
    // mid-drag return to their pre-drag state. Folder mode is single-choice, so these
    // modifiers are only attached in file mode.
    val listDragSelect = rememberDragSelect(
        listState = listState,
        onStart = { dragBase = selectedPaths },
        isSelected = { index ->
            entries.getOrNull(index)?.let { it.file.absolutePath in selectedPaths } == true
        },
        onRange = { range, shouldSelect ->
            val base = dragBase ?: selectedPaths
            val paths = range.mapNotNull { entries.getOrNull(it) }
                .filter { !multiFolderMode || it.isDirectory }
                .map { it.file.absolutePath }
            selectedPaths = if (shouldSelect) base + paths else base - paths.toSet()
        },
        onEnd = { dragBase = null },
        resolveNearestVisibleItem = true,
        processReleasePosition = true
    )
    val gridDragSelect = rememberDragSelect(
        gridState = gridState,
        onStart = { dragBase = selectedPaths },
        isSelected = { index ->
            entries.getOrNull(index)?.let { it.file.absolutePath in selectedPaths } == true
        },
        onRange = { range, shouldSelect ->
            val base = dragBase ?: selectedPaths
            val paths = range.mapNotNull { entries.getOrNull(it) }
                .filter { !multiFolderMode || it.isDirectory }
                .map { it.file.absolutePath }
            selectedPaths = if (shouldSelect) base + paths else base - paths.toSet()
        },
        onEnd = { dragBase = null },
        resolveNearestVisibleItem = true,
        // Same opt-in the list above already had: this surface's drags keep painting
        // the row under the lift point. (It previously received this behaviour from
        // the helper's touch-wide release handling, now an explicit per-caller opt-in
        // again, so making it explicit here changes nothing for the picker.)
        processReleasePosition = true
    )

    fun navigateBack() {
        if (parentPath != null) {
            currentPath = parentPath
            resetPickerScroll()
            if (!multiFolderMode) selectedPaths = emptySet()
            search = ""
        } else {
            onDismiss()
        }
    }

    BackHandler(enabled = true) { navigateBack() }

    Dialog(
        // System back is delivered to the dialog window and arrives here, not at the
        // activity-level BackHandler above, so route it through the same step-up logic
        // as the top bar arrow: one folder level at a time, dismiss only at a root.
        onDismissRequest = { navigateBack() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ApplyPreferredRefreshRateToDialogWindow(preferredRefreshRate)
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { navigateBack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (parentPath == null) "Close" else "Up"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (multiFolderMode) "Choose folders to upload"
                            else stringResource(if (folderMode) Res.string.picker_folder_mode_title else Res.string.picker_files_mode_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            currentPath ?: stringResource(Res.string.picker_storage_internal),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                }

                if (roots.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        roots.forEach { root ->
                            FilterChip(
                                selected = currentRoot?.path == root.path,
                                onClick = {
                                    currentPath = root.path
                                    resetPickerScroll()
                                    if (!multiFolderMode) selectedPaths = emptySet()
                                    search = ""
                                },
                                label = { Text(root.name, maxLines = 1) },
                                leadingIcon = {
                                    Icon(
                                        if (root.removable) Icons.Filled.Storage else Icons.Filled.Folder,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                if (!hasStorageAccess) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                stringResource(Res.string.picker_access_required),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(Res.string.picker_access_summary),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onRequestStorageAccess, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(Res.string.picker_grant_access))
                            }
                            OutlinedButton(onClick = onUseAndroidPicker, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(Res.string.picker_use_android_picker))
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        singleLine = true,
                        placeholder = { Text(stringResource(Res.string.picker_search_files)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) }
                    )

                    // vc277 (Note 69): two fitted rows instead of one
                    // horizontally scrolling row that clipped
                    // "Show hidden" to "en" at phone width. Every
                    // label is whole (maxLines 1, no wrap) and the
                    // sort/filter menus are opaque — the old menus
                    // ghosted the list through them.
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = showHiddenFiles,
                            onClick = { onShowHiddenFilesChange(!showHiddenFiles) },
                            label = {
                                Text(
                                    stringResource(Res.string.picker_show_hidden),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                        Box {
                            TextButton(onClick = { filterExpanded = true }) {
                                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(filterLabel(filter), maxLines = 1, softWrap = false)
                            }
                            DropdownMenu(
                                expanded = filterExpanded,
                                onDismissRequest = { filterExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surface,
                                shadowElevation = 8.dp
                            ) {
                                UploadPickerFilter.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(filterLabel(option), maxLines = 1, softWrap = false) },
                                        leadingIcon = if (option == filter) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        onClick = { filter = option; filterExpanded = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { gridView = !gridView }) {
                            Icon(
                                if (gridView) Icons.Filled.List else Icons.Filled.GridView,
                                contentDescription = if (gridView) "List view" else "Grid view"
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            TextButton(onClick = { sortExpanded = true }) {
                                Text(
                                    stringResource(Res.string.picker_sort) + ": " + sortLabel(sort),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            DropdownMenu(
                                expanded = sortExpanded,
                                onDismissRequest = { sortExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surface,
                                shadowElevation = 8.dp
                            ) {
                                UploadPickerSort.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(sortLabel(option), maxLines = 1, softWrap = false) },
                                        leadingIcon = if (option == sort) {
                                            { Icon(Icons.Filled.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                        onClick = { sort = option; sortExpanded = false }
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { descending = !descending }) {
                            Text(
                                if (descending) "↓ Descending" else "↑ Ascending",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (!folderMode || multiFolderMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (multiFolderMode) {
                                    if (selectedPaths.size == 1) "1 folder selected"
                                    else "${selectedPaths.size} folders selected"
                                } else {
                                    stringResource(Res.string.picker_selected_count, selectedPaths.size)
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (multiFolderMode && selectedPaths.isNotEmpty()) {
                                TextButton(onClick = { selectedPaths = emptySet() }) {
                                    Text("Clear")
                                }
                            }
                            TextButton(onClick = {
                                selectedPaths = if (allVisibleSelected) {
                                    selectedPaths - selectableEntries.map { it.file.absolutePath }.toSet()
                                } else {
                                    selectedPaths + selectableEntries.map { it.file.absolutePath }
                                }
                            }) {
                                Icon(Icons.Filled.Checklist, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (allVisibleSelected) stringResource(Res.string.common_clear_selection) else stringResource(Res.string.picker_select_all))
                            }
                        }
                    }

                    if (searchingStorage && entries.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp))
                            Text(
                                "Searching entire storage…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    when {
                        searchingStorage && entries.isEmpty() -> Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    "Searching entire storage…",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        loading -> Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                        unreadable -> Box(
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("This location cannot be read. Try another storage location or use the Android picker.")
                        }
                        entries.isEmpty() -> Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center
                        ) { Text(stringResource(Res.string.picker_no_items), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        gridView -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Adaptive(minSize = 156.dp),
                                modifier = Modifier.fillMaxSize()
                                    .then(if (folderMode && !multiFolderMode) Modifier else gridDragSelect),
                                // vc210 Note 9: in search mode the results pill
                                // floats TopEnd over this grid (same anchor and
                                // offsets as Files), so the top content padding
                                // grows to UPLOAD_PICKER_SCROLL_PILL_TOP_CLEARANCE
                                // and the first row rests fully clear of it.
                                // Outside search mode there is no pill and the
                                // padding is the previous 12.dp, unchanged.
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    start = 12.dp,
                                    top = if (searchMode) UPLOAD_PICKER_SCROLL_PILL_TOP_CLEARANCE else 12.dp,
                                    end = 12.dp,
                                    bottom = 12.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(entries, key = { _, it -> it.file.absolutePath }) { index, entry ->
                                    UploadPickerGridItem(
                                        entry = entry,
                                        number = index + 1,
                                        selected = entry.file.absolutePath in selectedPaths,
                                        showSelection = !folderMode || (multiFolderMode && entry.isDirectory),
                                        onClick = { entryTap(entry) },
                                        onToggle = { toggleEntry(entry) }
                                    )
                                }
                            }
                            if (showGridScrollPill) {
                                DesktopScrollEdgeControls(
                                    state = gridState,
                                    modifier = Modifier.align(Alignment.TopEnd)
                                        .padding(end = 14.dp, top = 8.dp)
                                )
                            }
                            // vc258: draggable scrollbar (upload picker grid).
                            DesktopVerticalScrollbar(
                                state = gridState,
                                modifier = Modifier.align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                            )
                        }
                        else -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize()
                                    .then(if (folderMode && !multiFolderMode) Modifier else listDragSelect),
                                // vc210 Note 9: same top clearance as the grid
                                // branch above — 64.dp in search mode so the
                                // first result row rests clear of the pill,
                                // the previous 6.dp outside search mode.
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    start = 12.dp,
                                    top = if (searchMode) UPLOAD_PICKER_SCROLL_PILL_TOP_CLEARANCE else 6.dp,
                                    end = 12.dp,
                                    bottom = 6.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                itemsIndexed(entries, key = { _, it -> it.file.absolutePath }) { index, entry ->
                                    UploadPickerListItem(
                                        entry = entry,
                                        number = index + 1,
                                        selected = entry.file.absolutePath in selectedPaths,
                                        showSelection = !folderMode || (multiFolderMode && entry.isDirectory),
                                        onClick = { entryTap(entry) },
                                        onOpen = { openEntry(entry) },
                                        onToggle = { toggleEntry(entry) }
                                    )
                                }
                            }
                            if (showListScrollPill) {
                                DesktopScrollEdgeControls(
                                    state = listState,
                                    modifier = Modifier.align(Alignment.TopEnd)
                                        .padding(end = 14.dp, top = 8.dp)
                                )
                            }
                            // vc258: draggable scrollbar (upload picker list).
                            DesktopVerticalScrollbar(
                                state = listState,
                                modifier = Modifier.align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                            )
                        }
                    }

                    if (multiFolderMode && selectedPaths.isEmpty()) {
                        Text(
                            "Tick folders to upload several at once, or open one " +
                                "folder and tap Use this folder.",
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (multiFolderMode && selectedPaths.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (counting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp))
                            }
                            Text(
                                when {
                                    countCancelled -> "Counting cancelled — upload still works."
                                    selectionCount == null -> "Counting files…"
                                    else -> {
                                        val c = selectionCount!!
                                        buildString {
                                            append(if (counting) "Counting… " else "")
                                            append("${c.files} files · ${formatUploadBytes(c.bytes)}")
                                            append(" · ${c.folders} folders")
                                            if (c.emptyFiles > 0) {
                                                append(" · ${c.emptyFiles} empty files skipped")
                                            }
                                            if (c.unreadable > 0) {
                                                append(" · ${c.unreadable} unreadable")
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (counting) {
                                TextButton(onClick = {
                                    countJob?.cancel()
                                    counting = false
                                    countCancelled = true
                                }) { Text("Stop counting") }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onUseAndroidPicker,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(Res.string.picker_use_android_picker), maxLines = 1) }

                        Button(
                            onClick = {
                                if (multiFolderMode && selectedPaths.isNotEmpty()) {
                                    onFoldersSelected(minimalFolderRoots(selectedPaths.toList()))
                                } else if (folderMode) {
                                    currentPath?.let(onFolderSelected)
                                } else {
                                    val selected = selectedPaths.toList().sortedBy { it.length }
                                    val minimal = mutableListOf<String>()
                                    selected.forEach { path ->
                                        if (minimal.none { parent ->
                                                path == parent || path.startsWith(parent.trimEnd('/') + "/")
                                            }
                                        ) minimal += path
                                    }
                                    if (minimal.isNotEmpty()) onFilesSelected(minimal)
                                }
                            },
                            enabled = if (folderMode) currentPath != null else selectedPaths.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (multiFolderMode && selectedPaths.isNotEmpty()) {
                                    if (selectedPaths.size == 1) "Upload 1 folder"
                                    else "Upload ${selectedPaths.size} folders"
                                } else {
                                    stringResource(
                                        if (folderMode) Res.string.picker_select_current_folder
                                        else Res.string.picker_choose_files
                                    )
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplyPreferredRefreshRateToDialogWindow(refreshRate: Float?) {
    val view = LocalView.current
    // Resolve on each composition rather than remembering null: a dialog's view can be attached
    // to its Window after the first composition.
    var parent: ViewParent? = view.parent
    var dialogWindow: Window? = null
    while (parent != null && dialogWindow == null) {
        if (parent is DialogWindowProvider) {
            dialogWindow = parent.window
        }
        parent = (parent as? View)?.parent
    }

    SideEffect {
        if (refreshRate != null && dialogWindow != null) {
            val attributes = dialogWindow.attributes
            if (kotlin.math.abs(attributes.preferredRefreshRate - refreshRate) > 0.01f) {
                attributes.preferredRefreshRate = refreshRate
                dialogWindow.attributes = attributes
            }
        }
    }
}

/**
 * vc189 Note 16: a folder row's calculated size, computed off the UI thread
 * and cached. The cache key carries the folder's own last-modified stamp —
 * adding or removing a direct child bumps it, so a changed folder recomputes
 * while an untouched one is served instantly on revisit. The walk itself is
 * the app's shared [folderSizeBytes] (allocated bytes, the Note 13 ruler).
 */
@Composable
private fun rememberUploadPickerFolderSize(entry: UploadPickerEntry): Long? {
    if (!entry.isDirectory) return null
    val cached = UploadPickerFolderSizeCache.get(entry.file)
    val size by produceState<Long?>(
        initialValue = cached,
        key1 = entry.file.absolutePath,
        key2 = entry.modified
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching { folderSizeBytes(entry.file) }.getOrNull()
            }
            value?.let { UploadPickerFolderSizeCache.put(entry.file, it) }
        }
    }
    return size
}

private object UploadPickerFolderSizeCache {
    private const val MAX_ENTRIES = 256

    private val cache = object : LruCache<String, Long>(MAX_ENTRIES) {}

    private fun key(file: File): String = "${file.absolutePath}|${file.lastModified()}"

    fun get(file: File): Long? = cache.get(key(file))

    fun put(file: File, sizeBytes: Long) {
        cache.put(key(file), sizeBytes)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UploadPickerListItem(
    entry: UploadPickerEntry,
    number: Int,
    selected: Boolean,
    showSelection: Boolean,
    onClick: () -> Unit,
    onOpen: () -> Unit,
    onToggle: () -> Unit
) {
    // vc189 Note 16: folder rows show their calculated size once it is ready,
    // in the same metadata line and style as a file's size.
    val folderSize = rememberUploadPickerFolderSize(entry)
    // In file mode the row is combinedClickable with a no-op long-click: the container's
    // drag-select gesture owns long-presses, and combinedClickable keeps a long-press
    // release from also firing the row click (the same arrangement as Files rows).
    // Folder mode keeps the plain clickable it has always had.
    val rowClick = if (showSelection) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = {})
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Row(
        modifier = Modifier.fillMaxWidth().then(rowClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showSelection) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
        }
        Box(modifier = Modifier.size(54.dp)) {
            UploadPickerPreview(
                entry = entry,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            NumberPillOverlay(
                number = number,
                kindLabel = if (entry.isDirectory) "Folder" else "File",
                tileDp = 54f,
                realThumbnail = true,
                placeholderNumberOnly = false,
                // Video play icon owns BottomEnd (22dp + 4dp padding):
                // the pill fits beside it, never under it.
                reservedEndDp = 24f
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.file.name.ifBlank { entry.file.absolutePath },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                buildString {
                    if (entry.isDirectory) {
                        append("Folder")
                        folderSize?.let { append(" · ").append(formatUploadBytes(it)) }
                    } else {
                        append(formatUploadBytes(entry.size))
                    }
                    if (entry.modified > 0L) append(" · ").append(formatUploadDate(entry.modified))
                    if (!entry.isDirectory) append(" · ").append(entry.file.extension.ifBlank { "file" }.uppercase())
                    entry.parentPathLabel?.let { append(" · ").append(it) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.isDirectory) {
            // "Open" always navigates, even while a selection is active; only the
            // row tap itself switches to toggling during a selection.
            TextButton(onClick = onOpen) { Text("Open") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UploadPickerGridItem(
    entry: UploadPickerEntry,
    number: Int,
    selected: Boolean,
    showSelection: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit
) {
    // See UploadPickerListItem: combinedClickable in file mode so drag-select owns
    // long-presses without the release also firing the card click.
    val cardClick = if (showSelection) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = {})
    } else {
        Modifier.clickable(onClick = onClick)
    }
    // vc189 Note 16: same calculated folder size as the list rows.
    val folderSize = rememberUploadPickerFolderSize(entry)
    Card(
        modifier = Modifier.fillMaxWidth().then(cardClick)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().height(132.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                UploadPickerPreview(entry = entry, modifier = Modifier.fillMaxSize())
                NumberPillOverlay(
                    number = number,
                    kindLabel = if (entry.isDirectory) "Folder" else "File",
                    tileDp = 96f,
                    tileWidthDp = 240f,
                    realThumbnail = true,
                    placeholderNumberOnly = false,
                    reservedEndDp = 22f
                )
                if (showSelection) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggle() },
                        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)
                    )
                }
            }
            Text(
                entry.file.name.ifBlank { entry.file.absolutePath },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (entry.isDirectory) {
                    if (folderSize != null) "Folder · ${formatUploadBytes(folderSize)}" else "Folder"
                } else {
                    formatUploadBytes(entry.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            entry.parentPathLabel?.let { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun UploadPickerPreview(
    entry: UploadPickerEntry,
    modifier: Modifier = Modifier
) {
    val extension = entry.file.extension.lowercase()
    val video = extension in uploadPickerVideoExtensions
    val isPreviewable = extension in uploadPickerImageExtensions || video
    val thumbnail by produceState<Bitmap?>(
        initialValue = null,
        key1 = entry.file.absolutePath,
        key2 = entry.modified,
        key3 = entry.size
    ) {
        value = if (isPreviewable && !entry.isDirectory) {
            withContext(Dispatchers.IO) { cachedUploadPickerThumbnail(entry.file) }
        } else {
            null
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail!!.asImageBitmap(),
                contentDescription = entry.file.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                contentDescription = null,
                tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(30.dp)
            )
        }
        if (video) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "Video",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(22.dp)
            )
        }
    }
}

private val uploadPickerImageExtensions = setOf(
    "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff", "avif"
)

private val uploadPickerVideoExtensions = setOf(
    "mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp", "mpeg", "mpg", "ts", "m2ts"
)

private object UploadPickerPreviewCache {
    private const val MAX_CACHE_KB = 8 * 1024

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun getOrCreate(file: File): Bitmap? {
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        cache.get(key)?.let { return it }

        val decoded = createUploadPickerThumbnail(file) ?: return null
        cache.put(key, decoded)
        return decoded
    }
}

private fun cachedUploadPickerThumbnail(file: File): Bitmap? =
    UploadPickerPreviewCache.getOrCreate(file)

private fun createUploadPickerThumbnail(file: File): Bitmap? = runCatching {
    when (file.extension.lowercase()) {
        in uploadPickerVideoExtensions -> {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                fun frameAt(timeUs: Long): Bitmap? =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            480,
                            480
                        )
                    } else {
                        retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )
                    }
                val frame = frameAt(1_000_000L) ?: frameAt(0L)
                frame?.let(::scaleUploadPickerBitmap)
            } finally {
                runCatching { retriever.release() }
            }
        }
        in uploadPickerImageExtensions -> decodeUploadPickerImage(file)
        else -> null
    }
}.getOrNull()

private fun decodeUploadPickerImage(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 480 || bounds.outHeight / sampleSize > 480) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null

    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                postRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                postRotate(270f)
                postScale(-1f, 1f)
            }
        }
    }
    val oriented = if (matrix.isIdentity) decoded else {
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }
    }
    return scaleUploadPickerBitmap(oriented)
}

private fun scaleUploadPickerBitmap(bitmap: Bitmap): Bitmap {
    val maxDimension = 480
    val largestSide = maxOf(bitmap.width, bitmap.height)
    if (largestSide <= maxDimension) return bitmap
    val ratio = maxDimension.toFloat() / largestSide
    val scaled = Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).toInt().coerceAtLeast(1),
        (bitmap.height * ratio).toInt().coerceAtLeast(1),
        true
    )
    if (scaled !== bitmap) bitmap.recycle()
    return scaled
}

private fun discoverUploadStorageRoots(context: Context): List<UploadStorageRoot> {
    val roots = mutableListOf<UploadStorageRoot>()
    val internal = Environment.getExternalStorageDirectory().absolutePath
    roots += UploadStorageRoot("Internal storage", internal, removable = false)

    val manager = context.getSystemService(StorageManager::class.java)
    manager?.storageVolumes.orEmpty().forEach { volume ->
        if (!volume.isRemovable) return@forEach
        val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volume.directory?.absolutePath
        } else {
            volume.uuid?.let { "/storage/$it" }
        } ?: return@forEach
        if (roots.none { it.path.equals(path, ignoreCase = true) } && File(path).isDirectory) {
            val label = runCatching { volume.getDescription(context) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: "SD card"
            roots += UploadStorageRoot(label, path, removable = true)
        }
    }
    return roots
}

private fun canBrowseAllFiles(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

internal fun matchesUploadPickerFilter(
    entry: UploadPickerEntry,
    filter: UploadPickerFilter
): Boolean {
    val extension = entry.file.extension.lowercase()
    return when (filter) {
        UploadPickerFilter.ALL -> true
        UploadPickerFilter.FILES -> !entry.isDirectory
        UploadPickerFilter.FOLDERS -> entry.isDirectory
        UploadPickerFilter.IMAGES -> extension in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff", "avif", "svg")
        UploadPickerFilter.VIDEOS -> extension in setOf("mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp", "mpeg", "mpg", "ts", "m2ts")
        UploadPickerFilter.AUDIO -> extension in setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "aiff")
        UploadPickerFilter.DOCUMENTS -> extension in setOf("pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "odt", "csv", "epub")
        UploadPickerFilter.ARCHIVES -> extension in setOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "iso")
        // vc224 item 4: APKs get their own filter. The classification is
        // the app's own (MimeTypes.isApk): a local file whose name ends
        // in .apk. An .apk is a zip by container, but ARCHIVES above is
        // an extension list that has never included it — the APK does
        // not move into Archives; it stays in ALL and FILES as before.
        UploadPickerFilter.APKS -> extension == "apk"
        UploadPickerFilter.OTHER -> !entry.isDirectory && extension !in setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff", "avif", "svg",
            "mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp", "mpeg", "mpg", "ts", "m2ts",
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "aiff",
            "pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "odt", "csv", "epub",
            "zip", "7z", "rar", "tar", "gz", "bz2", "xz", "iso",
            // vc224 item 4: "apk" joins the named sets, so OTHER — the
            // complement of every named type set — excludes it, exactly
            // as it excludes every other named type. Deliberate, and
            // pinned by UploadPickerFilterTest.
            "apk"
        )
    }
}

private fun uploadPickerComparator(sort: UploadPickerSort, descending: Boolean): Comparator<UploadPickerEntry> =
    Comparator { left, right ->
        val folderOrder = when {
            left.isDirectory && !right.isDirectory -> -1
            !left.isDirectory && right.isDirectory -> 1
            else -> 0
        }
        if (folderOrder != 0) return@Comparator folderOrder
        val result = when (sort) {
            UploadPickerSort.NAME -> left.file.name.compareTo(right.file.name, ignoreCase = true)
            UploadPickerSort.SIZE -> left.size.compareTo(right.size)
            UploadPickerSort.MODIFIED -> left.modified.compareTo(right.modified)
            UploadPickerSort.TYPE -> left.file.extension.compareTo(right.file.extension, ignoreCase = true)
        }
        if (descending) -result else result
    }

@Composable
private fun sortLabel(sort: UploadPickerSort): String = stringResource(
    when (sort) {
        UploadPickerSort.NAME -> Res.string.picker_sort_name
        UploadPickerSort.SIZE -> Res.string.picker_sort_size
        UploadPickerSort.MODIFIED -> Res.string.picker_sort_modified
        UploadPickerSort.TYPE -> Res.string.picker_sort_type
    }
)

@Composable
private fun filterLabel(filter: UploadPickerFilter): String =
    // vc224 item 4: the APKs label is a literal, deliberately. Three CI
    // runs proved the compose-resources generator never emits an
    // accessor for a picker_filter_apk* string added to strings.xml
    // (the string is present, the generator tasks execute, every
    // neighbouring accessor — old and newly added alike — resolves;
    // this one alone does not, under two names and two positions in
    // the file). Root cause not isolated; this picker is an
    // Android-only surface, so the label is hardcoded here rather than
    // blocking the round on a codegen anomaly.
    if (filter == UploadPickerFilter.APKS) "APKs"
    else stringResource(
        when (filter) {
            UploadPickerFilter.ALL -> Res.string.picker_filter_all
            UploadPickerFilter.FILES -> Res.string.picker_filter_files
            UploadPickerFilter.FOLDERS -> Res.string.picker_filter_folders
            UploadPickerFilter.IMAGES -> Res.string.picker_filter_images
            UploadPickerFilter.VIDEOS -> Res.string.picker_filter_videos
            UploadPickerFilter.AUDIO -> Res.string.picker_filter_audio
            UploadPickerFilter.DOCUMENTS -> Res.string.picker_filter_documents
            UploadPickerFilter.ARCHIVES -> Res.string.picker_filter_archives
            UploadPickerFilter.APKS -> Res.string.picker_filter_archives // unreachable, kept exhaustive
            UploadPickerFilter.OTHER -> Res.string.picker_filter_other
        }
    )

/**
 * vc210 Note 9: top content padding for the search-results list/grid so its
 * first row rests fully clear of the scroll edge pill — the picker's twin of
 * the Files screen's FILES_SCROLL_PILL_TOP_CLEARANCE (64.dp, vc209 ITEM 9),
 * with the same derivation: the pill (DesktopScrollEdgeControls) is anchored
 * Alignment.TopEnd over the results with padding(top = 8.dp, end = 14.dp),
 * and its footprint is two default Material 3 IconButtons side by side —
 * 48 dp tall. Its bottom edge therefore floats 8 + 48 = 56 dp below the
 * results' top edge; 64 dp clears it with the same 8 dp of air the pill's
 * own top offset uses. Applied only in search mode (the only mode with a
 * pill); browsing keeps its previous top padding.
 */
private val UPLOAD_PICKER_SCROLL_PILL_TOP_CLEARANCE = 64.dp

private fun formatUploadBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit++
    } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format(Locale.getDefault(), "%.1f %s", value, units[unit])
}

private fun formatUploadDate(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
