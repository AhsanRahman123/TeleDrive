package com.drdisagree.teledrive.presentation.components

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.rememberPosition
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_create
import com.drdisagree.teledrive.resources.common_drive_root
import com.drdisagree.teledrive.resources.common_folder_name
import com.drdisagree.teledrive.resources.common_no_subfolders
import com.drdisagree.teledrive.resources.common_one_level
import com.drdisagree.teledrive.resources.files_new_folder
import com.drdisagree.teledrive.resources.loading_stage_opening
import org.jetbrains.compose.resources.stringResource

/**
 * vc277 guardian fix: the folder picker opens at once in this loading
 * state while the host validates the remembered folder chain — the
 * tap is answered immediately (title, spinner, working Cancel), then
 * the real picker lands in the remembered place. Before this the host
 * rendered nothing until validation finished, so a slow chain read
 * looked like a dead tap.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderPickerLoadingDialog(
    title: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(Res.string.loading_stage_opening),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) { Text(stringResource(Res.string.common_cancel)) }
        }
    )
}

/** Navigating into a folder does not select it; confirming targets the folder being shown. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderPickerDialog(
    title: String,
    confirmLabel: String,
    childrenOf: (String?) -> List<DriveFolder>,
    nameOf: (String) -> String,
    excludedFolderIds: Set<String> = emptySet(),
    onCreateFolder: (suspend (parentId: String?, name: String) -> DriveFolder?)? = null,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
    // vc277 (Notes 82/2): reopen where he left this picker — the folder
    // chain from the root (validated by the host, so a deleted folder
    // lands in its parent) and the scroll place inside it. Every move
    // is reported through [onPlaceChange] for persistence.
    initialPath: List<String> = emptyList(),
    initialScroll: Pair<Int, Int> = 0 to 0,
    onPlaceChange: (path: List<String>, index: Int, offset: Int) -> Unit = { _, _, _ -> }
) {
    var path by remember { mutableStateOf(initialPath) }
    val currentId: String? = path.lastOrNull()
    var naming by remember { mutableStateOf(false) }
    val children = childrenOf(currentId).filterNot { it.id in excludedFolderIds }
    val listState = remember { LazyListState() }
    listState.rememberPosition(
        initial = initialScroll,
        itemCount = children.size,
        onRemember = { index, offset -> onPlaceChange(path, index, offset) },
        endOfPagination = true
    )
    // Navigating to another folder starts at its top (the remembered
    // scroll belongs to the folder he left the picker in).
    var firstFolder by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(currentId) {
        if (firstFolder) {
            firstFolder = false
        } else {
            listState.scrollToItem(0)
            onPlaceChange(path, 0, 0)
        }
    }

    // vc259: back = one folder level, everywhere. System back/gesture
    // and dialog dismiss go to the parent folder while deep; only at
    // the picker root do they close the picker. Cancel still closes.
    val goBackOneLevel: () -> Unit = {
        if (path.isNotEmpty()) path = path.dropLast(1) else onDismiss()
    }
    AppBackHandler(enabled = currentId != null) { goBackOneLevel() }
    AlertDialog(
        onDismissRequest = goBackOneLevel,
        modifier = Modifier.backspaceUp(if (path.isNotEmpty()) ({ path = path.dropLast(1) }) else null),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (currentId != null) {
                    IconButton(onClick = { path = path.dropLast(1) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_one_level)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(title, modifier = Modifier.weight(1f))
                if (onCreateFolder != null) {
                    IconButton(onClick = { naming = true }) {
                        Icon(
                            Icons.Filled.CreateNewFolder,
                            contentDescription = stringResource(Res.string.files_new_folder)
                        )
                    }
                }
            }
        },
        text = {
            // vc259: list fills the sheet between breadcrumb and the
            // pinned buttons; no 280 dp box with dead space below.
            // vc261: the dialog also hugs — height follows the
            // folder count (capped), so one folder is not a tall
            // sheet of empty space under a single row.
            Column(
                modifier = Modifier.height(
                    folderPickerColumnHeightDp(children.size).dp
                )
            ) {
                Row(
                    modifier = Modifier.padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = currentId?.let(nameOf) ?: stringResource(Res.string.common_drive_root),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (children.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(Res.string.common_no_subfolders),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val keyboard = rememberKeyboardCollection(listState)
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 10.dp)
                                .keyboardCollection(keyboard, children.size)
                        ) {
                        itemsIndexed(children, key = { _, it -> it.id }) { index, folder ->
                            Row(
                                modifier = Modifier
                                    .keyboardCollectionItem(keyboard, index)
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) { path = path + folder.id }
                                    // vc280 Note 86: breathing picker row
                                    // (52 dp icon box + 12 dp vertical).
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(
                                        UiBreathing.FolderPickerIconBoxDp.dp
                                    ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(
                                            UiBreathing.FolderPickerIconDp.dp
                                        )
                                    )
                                    NumberPillOverlay(
                                        number = index + 1,
                                        kindLabel = "Folder",
                                        tileDp = UiBreathing
                                            .FolderPickerIconBoxDp.toFloat(),
                                        realThumbnail = true,
                                        placeholderNumberOnly = false
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        }
                        DesktopVerticalScrollbar(
                            state = listState,
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentId) },
                shapes = ButtonDefaults.shapes()
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) { Text(stringResource(Res.string.common_cancel)) }
        }
    )

    if (naming && onCreateFolder != null) {
        var name by remember { mutableStateOf("") }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(Res.string.files_new_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.common_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            // vc259: land inside the new folder, ready
                            // for Move here / Copy here. Failure stays
                            // put (message from the caller), no phantom
                            // navigation.
                            val created = onCreateFolder(currentId, name.trim())
                            if (created != null) {
                                path = path + created.id
                                naming = false
                            }
                        }
                    },
                    enabled = name.isNotBlank(),
                    shapes = ButtonDefaults.shapes()
                ) { Text(stringResource(Res.string.common_create)) }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { naming = false },
                    shapes = ButtonDefaults.shapes()
                ) { Text(stringResource(Res.string.common_cancel)) }
            }
        )
    }
}
/**
 * Picker sheet height: breadcrumb + one 76 dp row per folder
 * (vc280 Note 86 breathing row: 52 dp icon box + 12 dp padding),
 * capped at 560 dp (the list then scrolls and fills the whole
 * section), floored so the empty state still reads as a sheet.
 * [extraDp] covers fixed rows a picker variant adds (quick
 * chips, path line, SAF button). Pure, pinned by tests.
 */
fun folderPickerColumnHeightDp(childCount: Int, extraDp: Float = 36f): Float {
    val rows = childCount.coerceAtLeast(0) * 76f
    return (extraDp + rows).coerceIn(160f, 560f)
}
