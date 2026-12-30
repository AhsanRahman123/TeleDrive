package com.drdisagree.teledrive.presentation.channels

import androidx.compose.foundation.layout.fillMaxHeight
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.UiBreathing
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.DriveChannel
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.resolve
import com.drdisagree.teledrive.presentation.components.BlockingProgressDialog
import com.drdisagree.teledrive.presentation.components.ChannelAvatar
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.channels_channel_container
import com.drdisagree.teledrive.resources.channels_create_one_teledrive_store
import com.drdisagree.teledrive.resources.channels_creates_private_channel_account
import com.drdisagree.teledrive.resources.channels_delete_confirm_hint
import com.drdisagree.teledrive.resources.channels_delete_message
import com.drdisagree.teledrive.resources.channels_delete_telegram
import com.drdisagree.teledrive.resources.channels_delete_title
import com.drdisagree.teledrive.resources.channels_drive_actions
import com.drdisagree.teledrive.resources.channels_drive_name
import com.drdisagree.teledrive.resources.channels_look_drives
import com.drdisagree.teledrive.resources.channels_new_drive
import com.drdisagree.teledrive.resources.channels_no_drives_yet
import com.drdisagree.teledrive.resources.channels_open_drive
import com.drdisagree.teledrive.resources.channels_rename_drive
import com.drdisagree.teledrive.resources.channels_renames_channel_telegram_well
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_create
import com.drdisagree.teledrive.resources.common_delete_forever
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_storage_channels
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelsScreen(
    onBack: () -> Unit,
    viewModel: ChannelsViewModel = koinViewModel()
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val working by viewModel.working.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DriveChannel?>(null) }
    var deleteTarget by remember { mutableStateOf<DriveChannel?>(null) }

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    working?.let { BlockingProgressDialog(message = it.resolve()) }

    if (showCreate) {
        ChannelNameDialog(
            title = stringResource(Res.string.channels_new_drive),
            description = stringResource(Res.string.channels_creates_private_channel_account),
            confirmLabel = stringResource(Res.string.common_create),
            onConfirm = { label ->
                showCreate = false
                viewModel.create(label)
            },
            onDismiss = { showCreate = false }
        )
    }

    // vc240 item 17: dialogs resolve their channel from the LIVE list
    // by id, so counts/name never come from a stale snapshot.
    renameTarget?.let { snapshot ->
        val channel = channels.firstOrNull { it.chatId == snapshot.chatId } ?: snapshot
        ChannelNameDialog(
            title = stringResource(Res.string.channels_rename_drive),
            description = stringResource(Res.string.channels_renames_channel_telegram_well),
            confirmLabel = stringResource(Res.string.common_rename),
            initialValue = channel.label,
            onConfirm = { label ->
                renameTarget = null
                viewModel.rename(channel.chatId, label)
            },
            onDismiss = { renameTarget = null }
        )
    }

    deleteTarget?.let { snapshot ->
        val channel = channels.firstOrNull { it.chatId == snapshot.chatId } ?: snapshot
        DeleteChannelDialog(
            channel = channel,
            onConfirm = {
                deleteTarget = null
                viewModel.deleteRemotely(channel.chatId)
            },
            onDismiss = { deleteTarget = null }
        )
    }

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = { Text(stringResource(Res.string.common_storage_channels)) },
                navigationIcon = {
                    TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_back)
                        )
                    }
                },
                actions = {
                    TooltipIconButton(tooltip = stringResource(Res.string.channels_look_drives), onClick = viewModel::refresh) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(Res.string.channels_look_drives)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                icon = {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(Res.string.channels_new_drive)
                    )
                },
                text = { Text(stringResource(Res.string.channels_new_drive)) }
            )
        }
    ) { padding ->
        if (channels.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.CloudQueue,
                title = stringResource(Res.string.channels_no_drives_yet),
                description = stringResource(Res.string.channels_create_one_teledrive_store),
                modifier = Modifier.padding(padding)
            )
            return@Scaffold
        }

        val keyboard = rememberKeyboardCollection(listState)
        val shortcuts = CollectionShortcuts(
            onDelete = { index ->
                if (channels.size > 1) channels.getOrNull(index)?.let { deleteTarget = it }
            },
            onRename = { index -> channels.getOrNull(index)?.let { renameTarget = it } },
            onBack = onBack
        )
        // vc260: same latent viewport bug as Transfers — the Box (list,
        // scroll pill, scrollbar) starts below the TopAppBar instead of
        // running under it with only contentPadding carrying the inset.
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
                LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                        .padding(end = 10.dp)
                .keyboardCollection(keyboard, channels.size, shortcuts),
            // Explicit: Scaffold top inset is on the Box, not repeated.
            // vc280 Note 86: top derives from the small scroll pill;
            // bottom now carries the bottom-nav inset + FAB/bubble
            // clearance (UiBreathing) — the old 96 dp ignored the nav
            // pill, so the last drive could rest under it.
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(layoutDirection) + 16.dp,
                end = padding.calculateEndPadding(layoutDirection) + 16.dp,
                top = UiBreathing.scrollPillTopClearanceDp().dp,
                bottom = padding.calculateBottomPadding() +
                    UiBreathing.listBottomClearanceDp(
                        bottomBarInsetDp =
                            LocalBottomBarInset.current.value.toInt(),
                        bubbleClearanceDp =
                            transferBubbleDockClearanceNow().value.toInt()
                    ).dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(channels, key = { _, it -> it.chatId }) { index, channel ->
                ChannelRow(
                    channel = channel,
                    number = index + 1,
                    onOpen = { viewModel.switchTo(channel.chatId) },
                    onRename = { renameTarget = channel },
                    onDelete = { deleteTarget = channel },
                    canDelete = channels.size > 1,
                    actionsFocusable = keyboard.current == index,
                    modifier = Modifier
                        .keyboardCollectionItem(keyboard, index)
                        .animateItem(
                        fadeInSpec = tween(ROW_FADE_MS),
                        fadeOutSpec = tween(ROW_FADE_MS),
                        placementSpec = spring(
                            stiffness = Spring.StiffnessMediumLow,
                            visibilityThreshold = IntOffset.VisibilityThreshold
                        )
                    )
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
    }
}

@Composable
private fun ChannelRow(
    channel: DriveChannel,
    number: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    canDelete: Boolean,
    actionsFocusable: Boolean,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val container by animateColorAsState(
        targetValue = if (channel.isActive) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(CONTAINER_FADE_MS),
        label = stringResource(Res.string.channels_channel_container)
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .clickable(enabled = !channel.isActive, role = Role.Button, onClick = onOpen)
            .focusable(enabled = channel.isActive)
            .semantics { selected = channel.isActive }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        ChannelAvatar(channel = channel, number = number)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp)
        ) {
            Text(
                text = channel.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = channelSubtitle(channel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        AnimatedVisibility(
            visible = channel.isActive,
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(Res.string.channels_open_drive),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Box {
            TooltipIconButton(
                tooltip = stringResource(Res.string.channels_drive_actions),
                onClick = { showMenu = true },
                modifier = Modifier.focusProperties { canFocus = actionsFocusable }
            ) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(Res.string.channels_drive_actions)
                )
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.common_rename)) },
                    leadingIcon = {
                        Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null)
                    },
                    onClick = {
                        showMenu = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.channels_delete_telegram)) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                    enabled = canDelete,
                    onClick = {
                        showMenu = false
                        onDelete()
                    }
                )
            }
        }
    }
}

private fun channelSubtitle(channel: DriveChannel): String = buildString {
    val count = if (channel.isIndexed) channel.fileCount else channel.remoteFileCount
    append(if (count == 1) "1 file" else "$count files")
    if (channel.isIndexed) {
        append(" · ")
        append(Formatters.bytes(channel.storedBytes))
    } else {
        append(" · opens on first use")
    }
    if (channel.backupFolders.isNotEmpty()) {
        append(" · ")
        append(
            if (channel.backupFolders.size == 1) {
                "1 backup folder"
            } else {
                "${channel.backupFolders.size} backup folders"
            }
        )
    }
}

/**
 * Deleting destroys every file in the drive, so the name has to be typed; a tap is too easy by
 * accident.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteChannelDialog(
    channel: DriveChannel,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var typed by remember { mutableStateOf("") }
    val matches = typed.trim().equals(channel.displayName, ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.channels_delete_title, channel.displayName)) },
        text = {
            Column {
                Text(
                    // vc240 item 2: an unindexed drive's local count is 0
                    // by construction — the dialog must state the REMOTE
                    // count that will actually be destroyed, and must
                    // not claim a stored size it has not measured.
                    text = if (channel.isIndexed) {
                        stringResource(
                            Res.string.channels_delete_message,
                            channelDeleteFileCount(channel),
                            Formatters.bytes(channel.storedBytes)
                        )
                    } else {
                        "The channel and all ${channelDeleteFileCount(channel)} files " +
                            "in it are deleted from Telegram for good. " +
                            "This cannot be undone."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = {
                        Text(
                            stringResource(
                                Res.string.channels_delete_confirm_hint,
                                channel.displayName
                            )
                        )
                    },
                    singleLine = true,
                    isError = typed.isNotEmpty() && !matches,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                enabled = matches,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text(stringResource(Res.string.common_delete_forever)) }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) { Text(stringResource(Res.string.common_cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChannelNameDialog(
    title: String,
    description: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initialValue: String = ""
) {
    var label by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(Res.string.channels_drive_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(label.trim()) },
                shapes = ButtonDefaults.shapes(),
                enabled = label.isNotBlank()
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes()
            ) { Text(stringResource(Res.string.common_cancel)) }
        }
    )
}

private const val ROW_FADE_MS = 180
private const val CONTAINER_FADE_MS = 220


/**
 * vc240 item 2: files a channel delete actually destroys — the indexed
 * count for an indexed drive, the remote count for one never opened
 * (whose local index, and therefore [DriveChannel.fileCount], is 0).
 */
internal fun channelDeleteFileCount(channel: DriveChannel): Int =
    if (channel.isIndexed) channel.fileCount else channel.remoteFileCount
