package com.drdisagree.teledrive.presentation.properties

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.PropertiesTypeBucket
import com.drdisagree.teledrive.domain.model.SelectionProperties
import com.drdisagree.teledrive.domain.model.propertiesExactBytes
import com.drdisagree.teledrive.domain.model.propertiesPercentLabel
import com.drdisagree.teledrive.domain.repository.PropertiesRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.chartColor
import com.drdisagree.teledrive.presentation.theme.ChartPalette
import com.drdisagree.teledrive.presentation.theme.harmonizedWithPrimary
import com.drdisagree.teledrive.presentation.theme.space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * vc255 universal Properties (Solid Explorer behaviour parity from
 * Pranto's recording): Information / Content / File types / Top 20 for
 * any selection, counted instantly from the local index. Full-screen
 * dialog over the list; Back returns with the selection untouched.
 * Content rows are plainly non-tappable — this screen is proof of what
 * is selected, and opening from here would lose that selection context.
 */
@Composable
fun PropertiesDialog(
    fileIds: Set<String>,
    folderIds: Set<String>,
    onDismiss: () -> Unit
) {
    val repository = koinInject<PropertiesRepository>()
    var properties by remember(fileIds, folderIds) {
        mutableStateOf<SelectionProperties?>(null)
    }
    var failed by remember(fileIds, folderIds) { mutableStateOf(false) }
    var attempt by remember(fileIds, folderIds) { mutableIntStateOf(0) }

    LaunchedEffect(fileIds, folderIds, attempt) {
        failed = false
        try {
            properties = withContext(Dispatchers.IO) {
                repository.selectionProperties(fileIds, folderIds)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            val current = properties
            when {
                current != null -> PropertiesContent(
                    properties = current,
                    onBack = onDismiss
                )

                failed -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(space.lg),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Properties could not be counted.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(space.sm))
                    Text(
                        "Your selection is unchanged.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(space.lg))
                    Button(onClick = { attempt++ }) { Text("Try again") }
                    Spacer(Modifier.height(space.sm))
                    Button(onClick = onDismiss) { Text("Back") }
                }

                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(space.lg),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(space.md))
                    Text(
                        "Counting…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Precomputed-model host (archive viewer entries live in memory). */
@Composable
fun PropertiesDialog(
    properties: SelectionProperties,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            PropertiesContent(properties = properties, onBack = onDismiss)
        }
    }
}

private val PROPERTIES_TABS = listOf("Information", "Content", "File types", "Top 20")

/** Pure content, rendered directly by the vc255 screenshot proof. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PropertiesContent(
    properties: SelectionProperties,
    onBack: () -> Unit,
    initialTab: Int = 0
) {
    var tab by remember(properties) { mutableIntStateOf(initialTab) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = space.sm, vertical = space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = properties.single?.name ?: "${properties.selectedCount} items",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Properties · ${Formatters.bytes(properties.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = space.md) {
            PROPERTIES_TABS.forEachIndexed { index, label ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    text = {
                        Text(
                            label.uppercase(),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }
        when (tab) {
            0 -> InformationTab(properties)
            1 -> ContentTab(properties)
            2 -> FileTypesTab(properties)
            else -> TopFilesTab(properties)
        }
    }
}

@Composable
private fun InformationTab(properties: SelectionProperties) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = space.lg),
        verticalArrangement = Arrangement.spacedBy(space.sm)
    ) {
        item {
            Spacer(Modifier.height(space.md))
            PropertiesDonut(properties)
            Spacer(Modifier.height(space.md))
        }
        item {
            InfoRow("Location", properties.locationLabel)
            properties.parentLabel?.let { InfoRow("Parent folder", it) }
            InfoRow(
                "Size",
                "${Formatters.bytes(properties.totalBytes)} " +
                    "(${propertiesExactBytes(properties.totalBytes)} B)"
            )
            InfoRow("Selected", selectedLabel(properties))
            InfoRow("Folders", propertiesExactBytes(properties.recursiveFolders))
            InfoRow("Files", propertiesExactBytes(properties.recursiveFiles))
            if (properties.missingCount > 0) {
                InfoRow(
                    "No longer in the index",
                    "${properties.missingCount} selected item" +
                        if (properties.missingCount == 1) "" else "s"
                )
            }
            val oldest = properties.oldestModifiedAt
            val newest = properties.newestModifiedAt
            if (oldest != null && newest != null && oldest > 0) {
                InfoRow(
                    "Modified",
                    if (oldest == newest) {
                        Formatters.date(oldest)
                    } else {
                        "${Formatters.date(oldest)} – ${Formatters.date(newest)}"
                    }
                )
            }
        }
        if (properties.drives.size > 1) {
            item {
                Spacer(Modifier.height(space.sm))
                Text("By drive", style = MaterialTheme.typography.titleMedium)
            }
            items(properties.drives, key = { it.chatId ?: -1L }) { drive ->
                InfoRow(
                    drive.driveName,
                    "${Formatters.bytes(drive.selectedBytes)} · " +
                        "${propertiesExactBytes(drive.selectedFiles)} files · " +
                        propertiesPercentLabel(drive.selectedBytes, properties.totalBytes)
                )
            }
        }
        properties.single?.let { single ->
            item {
                Spacer(Modifier.height(space.sm))
                Text("Details", style = MaterialTheme.typography.titleMedium)
                if (!single.isFolder) {
                    InfoRow("Type", single.mimeType ?: "Unknown")
                }
                if (single.createdAt > 0) InfoRow("Created", Formatters.date(single.createdAt))
                if (single.modifiedAt > 0) {
                    InfoRow("Modified", Formatters.date(single.modifiedAt))
                }
                single.addedAt?.takeIf { it > 0 }?.let {
                    InfoRow("Added to drive", Formatters.date(it))
                }
                if (single.width != null && single.height != null) {
                    InfoRow("Dimensions", "${single.width} × ${single.height}")
                }
                single.durationMs?.takeIf { it > 0 }?.let {
                    InfoRow("Duration", durationLabel(it))
                }
                if (single.partCount > 1) {
                    InfoRow("Telegram parts", single.partCount.toString())
                }
                if (!single.isFolder) {
                    InfoRow(
                        "SHA-256",
                        single.contentHash ?: "Not recorded"
                    )
                }
                val flags = buildList {
                    if (single.isFavorite) add("Favorite")
                    if (single.isHidden) add("Hidden")
                    if (single.isArchived) add("Archived")
                    if (single.isAvailableOffline) add("Available offline")
                    if (single.isEncrypted) add("Encrypted")
                    if (single.hasLocalCopy) add("Copy on this device")
                    if (single.trashedAt != null) add("In Trash")
                }
                if (flags.isNotEmpty()) InfoRow("State", flags.joinToString(", "))
            }
        }
        item { Spacer(Modifier.height(space.xl)) }
    }
}

private fun selectedLabel(properties: SelectionProperties): String {
    val parts = mutableListOf<String>()
    if (properties.selectedFolders > 0) {
        parts += "${properties.selectedFolders} folder" +
            if (properties.selectedFolders == 1) "" else "s"
    }
    if (properties.selectedFiles > 0) {
        parts += "${properties.selectedFiles} file" +
            if (properties.selectedFiles == 1) "" else "s"
    }
    return parts.joinToString(", ").ifEmpty { "0 items" }
}

private fun durationLabel(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(128.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

private data class DonutSlice(val label: String, val bytes: Long, val color: Color)

@Composable
private fun PropertiesDonut(properties: SelectionProperties) {
    val selectionColor = MaterialTheme.colorScheme.primary
    val restColor = MaterialTheme.colorScheme.surfaceVariant
    val singleDrive = properties.singleDrive
    val slices: List<DonutSlice>
    val total: Long
    if (singleDrive != null) {
        // Honest cloud donut: this selection against the rest of its drive.
        // No invented free-space slice — Telegram drives have no quota here.
        total = singleDrive.driveTotalBytes
        slices = listOf(
            DonutSlice("In this selection", properties.totalBytes, selectionColor),
            DonutSlice(
                "Rest of ${singleDrive.driveName}",
                (total - properties.totalBytes).coerceAtLeast(0),
                restColor
            )
        )
    } else {
        // Mixed drives (or no drive total): share by file type instead.
        total = properties.totalBytes
        slices = properties.types.map { slice ->
            DonutSlice(
                slice.bucket.label,
                slice.sizeBytes,
                bucketColor(slice.bucket)
            )
        }.ifEmpty {
            listOf(DonutSlice("In this selection", properties.totalBytes, selectionColor))
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(132.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 22.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                if (total <= 0L) {
                    drawArc(
                        color = restColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke)
                    )
                } else {
                    var start = -90f
                    for (slice in slices) {
                        if (slice.bytes <= 0L) continue
                        val sweep = (slice.bytes.toFloat() / total.toFloat()) * 360f
                        drawArc(
                            color = slice.color,
                            startAngle = start,
                            sweepAngle = sweep.coerceAtLeast(1.5f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke)
                        )
                        start += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    Formatters.bytes(properties.totalBytes),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                Text(
                    "${propertiesExactBytes(properties.recursiveFiles)} files",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.width(space.lg))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(space.sm)
        ) {
            for (slice in slices) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(slice.color, CircleShape)
                    )
                    Spacer(Modifier.width(space.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            slice.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${Formatters.bytes(slice.bytes)} · " +
                                propertiesPercentLabel(slice.bytes, total),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun bucketColor(bucket: PropertiesTypeBucket): Color = when (bucket) {
    PropertiesTypeBucket.IMAGES -> FileCategory.IMAGE.chartColor()
    PropertiesTypeBucket.VIDEOS -> FileCategory.VIDEO.chartColor()
    PropertiesTypeBucket.AUDIO -> FileCategory.AUDIO.chartColor()
    PropertiesTypeBucket.DOCUMENTS -> FileCategory.DOCUMENT.chartColor()
    PropertiesTypeBucket.ARCHIVES -> FileCategory.ARCHIVE.chartColor()
    PropertiesTypeBucket.OTHER -> ChartPalette.Slate.harmonizedWithPrimary()
}

private fun categoryIcon(category: FileCategory?): ImageVector = when (category) {
    FileCategory.IMAGE -> Icons.Filled.Image
    FileCategory.VIDEO -> Icons.Filled.Movie
    FileCategory.AUDIO -> Icons.Filled.MusicNote
    FileCategory.DOCUMENT -> Icons.Filled.Description
    FileCategory.ARCHIVE -> Icons.Filled.Archive
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@Composable
private fun ContentTab(properties: SelectionProperties) {
    if (properties.content.isEmpty()) {
        EmptyTabText("Nothing selected.")
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = space.lg),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        item { Spacer(Modifier.height(space.sm)) }
        items(properties.content, key = { (if (it.isFolder) "d:" else "f:") + it.id }) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.isFolder) {
                        Icons.Filled.Folder
                    } else {
                        categoryIcon(item.category)
                    },
                    contentDescription = null,
                    tint = if (item.isFolder) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        item.category?.chartColor()
                            ?: MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        item.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.isFolder) {
                            "${propertiesExactBytes(item.fileCount)} ${if (item.fileCount == 1L) "file" else "files"} | " +
                                Formatters.bytes(item.sizeBytes)
                        } else {
                            "1 file | ${Formatters.bytes(item.sizeBytes)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Text(
                    propertiesPercentLabel(item.sizeBytes, properties.totalBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(Modifier.height(space.xl)) }
    }
}

@Composable
private fun FileTypesTab(properties: SelectionProperties) {
    if (properties.types.isEmpty()) {
        EmptyTabText("No files in this selection.")
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = space.lg),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        item { Spacer(Modifier.height(space.sm)) }
        items(properties.types, key = { it.bucket.name }) { slice ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(bucketColor(slice.bucket), CircleShape)
                )
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(slice.bucket.label, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${propertiesExactBytes(slice.fileCount)} ${if (slice.fileCount == 1L) "file" else "files"} | " +
                            Formatters.bytes(slice.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    propertiesPercentLabel(slice.sizeBytes, properties.totalBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(Modifier.height(space.xl)) }
    }
}

@Composable
private fun TopFilesTab(properties: SelectionProperties) {
    if (properties.topFiles.isEmpty()) {
        EmptyTabText("No files in this selection.")
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = space.lg),
        verticalArrangement = Arrangement.spacedBy(space.xs)
    ) {
        item { Spacer(Modifier.height(space.sm)) }
        items(properties.topFiles, key = { it.id }) { file ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = categoryIcon(file.category),
                    contentDescription = null,
                    tint = file.category.chartColor(),
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        file.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            Formatters.bytes(file.sizeBytes),
                            file.location
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    propertiesPercentLabel(file.sizeBytes, properties.totalBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(Modifier.height(space.xl)) }
    }
}

@Composable
private fun EmptyTabText(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(space.lg),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Live selection total for selection headers: recursive, overlaps once,
 * debounced so drag-select never waits on counting. Null until the first
 * true number lands — never a placeholder 0.
 */
@Composable
fun rememberSelectionTotalBytes(
    fileIds: Set<String>,
    folderIds: Set<String>
): Long? {
    val repository = koinInject<PropertiesRepository>()
    var total by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(fileIds, folderIds) {
        if (fileIds.isEmpty() && folderIds.isEmpty()) {
            total = null
            return@LaunchedEffect
        }
        delay(90)
        try {
            total = withContext(Dispatchers.IO) {
                repository.selectionTotalBytes(fileIds, folderIds)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last true number rather than flashing a wrong one.
        }
    }
    return total
}

/**
 * Selection header title: "13 selected" with the live total size under
 * it, like Solid. The size line's space is reserved so the bar never
 * jumps when the number lands.
 */
@Composable
fun SelectionTitleWithSize(
    count: Int,
    fileIds: Set<String>,
    folderIds: Set<String>,
    countText: String
) {
    val total = rememberSelectionTotalBytes(fileIds, folderIds)
    Column {
        Text(
            text = countText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = total?.let { Formatters.bytes(it) } ?: " ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}
