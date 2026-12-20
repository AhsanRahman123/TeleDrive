package com.drdisagree.teledrive.presentation.backupdrives

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.repository.BackupDriveInfo
import com.drdisagree.teledrive.domain.repository.BackupLinkInfo
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.theme.space
import org.koin.compose.viewmodel.koinViewModel

/**
 * vc250 Backup Drives (Pranto's design 2026-12-18): a separate Backup
 * section — main drives, the backup drives that mirror them, and the
 * clone queue. Deleting here only ever removes the copy inside a backup
 * drive; the main drive is never touched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupDrivesScreen(
    viewModel: BackupDrivesViewModel = koinViewModel()
) {
    val mainDrives by viewModel.mainDrives.collectAsStateWithLifecycle()
    val backupDrives by viewModel.backupDrives.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val expandedChatId by viewModel.expandedChatId.collectAsStateWithLifecycle()
    val expandedLinks by viewModel.expandedLinks.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var confirmCancelQueue by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Pair<Long, BackupLinkInfo>?>(null) }

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    if (confirmCancelQueue) {
        AlertDialog(
            onDismissRequest = { confirmCancelQueue = false },
            title = { Text("Cancel pending backup jobs?") },
            text = {
                Text(
                    "Only the waiting jobs are removed and the queue stays " +
                        "paused. Files, channels and copies already in " +
                        "backup drives stay exactly as they are, and " +
                        "nothing in your main drives is touched. " +
                        "Sync now can queue the work again later."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancelQueue = false
                    viewModel.cancelQueue()
                }) { Text("Cancel pending jobs", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelQueue = false }) {
                    Text("Keep jobs", maxLines = 1)
                }
            }
        )
    }

    deleteTarget?.let { (backupChatId, link) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove from backup?") },
            text = {
                Text(
                    "\"${link.name}\" is deleted from this backup drive only. " +
                        "The original in your main drive stays untouched."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    viewModel.deleteClone(backupChatId, link)
                }) { Text("Remove copy", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Keep", maxLines = 1)
                }
            }
        )
    }

    val listState = rememberLazyListState()
    val lifted by rememberToolbarLift(listState)

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    Text(
                        "Backup Drives",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(top = padding.calculateTopPadding())
                    .padding(horizontal = space.lg),
                contentPadding = PaddingValues(
                    top = space.sm,
                    bottom = space.xl + padding.calculateBottomPadding() +
                        LocalBottomBarInset.current
                ),
                verticalArrangement = Arrangement.spacedBy(space.md)
            ) {
                item(key = "queue") {
                    QueueCard(
                        queue = queue,
                        busy = BackupDrivesViewModel.KEY_QUEUE in busy,
                        onPause = viewModel::pauseQueue,
                        onResume = viewModel::resumeQueue,
                        onCancel = { confirmCancelQueue = true }
                    )
                }
                item(key = "adopt") {
                    OutlinedButton(
                        onClick = viewModel::adoptExisting,
                        enabled = BackupDrivesViewModel.KEY_ADOPT !in busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (BackupDrivesViewModel.KEY_ADOPT in busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(space.sm))
                        }
                        Text(
                            "Adopt existing backups",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                item(key = "main-header") { SectionHeader("Main Drives") }
                val mains = mainDrives
                when {
                    mains == null -> item(key = "main-loading") { LoadingRow() }
                    mains.isEmpty() -> item(key = "main-empty") {
                        EmptyCard(
                            icon = Icons.Filled.CloudQueue,
                            title = "No main drives yet",
                            description = "Your Pranto Drive channels will appear " +
                                "here. Create or open a drive first, then add a " +
                                "backup drive for it."
                        )
                    }
                    else -> items(mains, key = { "main:${it.chatId}" }) { drive ->
                        MainDriveCard(
                            drive = drive,
                            backupCount = backupDrives.orEmpty()
                                .count { it.backupOfChatId == drive.chatId },
                            creating = "create:${drive.chatId}" in busy,
                            onCreateBackup = { viewModel.createBackupDrive(drive.chatId) }
                        )
                    }
                }

                item(key = "backup-header") { SectionHeader("Backup Drives") }
                val backups = backupDrives
                when {
                    backups == null -> item(key = "backup-loading") { LoadingRow() }
                    backups.isEmpty() -> item(key = "backup-empty") {
                        EmptyCard(
                            icon = Icons.Filled.Backup,
                            title = "No backup drives yet",
                            description = "Create a backup drive for a main drive " +
                                "above, or adopt an existing backup channel. " +
                                "Files are copied across automatically."
                        )
                    }
                    else -> backups.forEach { drive ->
                        item(key = "backup:${drive.chatId}") {
                            BackupDriveCard(
                                drive = drive,
                                queue = queue,
                                expanded = expandedChatId == drive.chatId,
                                syncing = "sync:${drive.chatId}" in busy,
                                onSyncNow = { viewModel.syncNow(drive.chatId) },
                                onToggleFiles = { viewModel.toggleExpanded(drive.chatId) }
                            )
                        }
                        if (expandedChatId == drive.chatId) {
                            val links = expandedLinks
                                ?.takeIf { it.first == drive.chatId }?.second
                            when {
                                links == null -> item(key = "links-loading:${drive.chatId}") {
                                    LoadingRow()
                                }
                                links.isEmpty() -> item(key = "links-empty:${drive.chatId}") {
                                    EmptyCard(
                                        icon = Icons.Filled.Backup,
                                        title = "No backed-up files yet",
                                        description = "Press Sync now and copies of " +
                                            "the main drive's files will appear here."
                                    )
                                }
                                else -> items(
                                    links,
                                    key = { "link:${drive.chatId}:${it.sourceFileId}" }
                                ) { link ->
                                    LinkRow(
                                        link = link,
                                        deleting = "delete:${link.sourceFileId}" in busy,
                                        onDelete = { deleteTarget = drive.chatId to link }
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

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = space.sm)
            .semantics { heading() }
    )
}

@Composable
private fun LoadingRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = space.lg),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(space.md))
        Text("Loading…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun EmptyCard(icon: ImageVector, title: String, description: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(space.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(space.sm))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(space.xs))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QueueCard(
    queue: BackupQueueState,
    busy: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val status = when {
        queue.quarantined -> "Paused — old queue cleaned"
        queue.paused -> "Paused"
        queue.running -> "Syncing"
        queue.pending > 0 -> "Waiting"
        else -> "Idle"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(space.lg)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (queue.running && !queue.paused) {
                        Icons.Filled.Sync
                    } else {
                        Icons.Filled.Backup
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Backup queue",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(space.sm))
            Text(
                "${queue.pending} pending · ${queue.doneThisRun} done this run",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            queue.healMessage?.takeIf { it.isNotBlank() }?.let { heal ->
                Spacer(Modifier.height(space.xs))
                Text(
                    heal,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            queue.currentLabel?.takeIf { it.isNotBlank() }?.let { label ->
                Spacer(Modifier.height(space.xs))
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            queue.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                Spacer(Modifier.height(space.xs))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(space.md))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(space.sm),
                verticalArrangement = Arrangement.spacedBy(space.sm)
            ) {
                if (queue.paused) {
                    FilledTonalButton(onClick = onResume, enabled = !busy) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(space.xs))
                        Text("Resume", maxLines = 1)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onPause,
                        enabled = !busy && (queue.running || queue.pending > 0)
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = null)
                        Spacer(Modifier.width(space.xs))
                        Text("Pause", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !busy && (queue.running || queue.paused || queue.pending > 0)
                ) {
                    Text("Cancel pending jobs", maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun MainDriveCard(
    drive: BackupDriveInfo,
    backupCount: Int,
    creating: Boolean,
    onCreateBackup: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(space.lg)
        ) {
            Text(
                drive.title.ifBlank { "Main drive" },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(space.xs))
            Text(
                buildString {
                    val mainFiles = drive.mainFiles
                    if (mainFiles == null) {
                        append("Not counted yet — open this drive once to count its files")
                    } else {
                        append("$mainFiles file${if (mainFiles == 1) "" else "s"}")
                    }
                    append(" · ")
                    append(
                        when (backupCount) {
                            0 -> "No backup drive yet"
                            1 -> "1 backup drive"
                            else -> "$backupCount backup drives"
                        }
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(space.md))
            Button(
                onClick = onCreateBackup,
                enabled = !creating,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (creating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(space.sm))
                }
                Text(
                    if (backupCount > 0) {
                        "Create another backup drive"
                    } else {
                        "Create backup drive"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupDriveCard(
    drive: BackupDriveInfo,
    queue: BackupQueueState,
    expanded: Boolean,
    syncing: Boolean,
    onSyncNow: () -> Unit,
    onToggleFiles: () -> Unit
) {
    val status = when {
        drive.needsAttention -> "Needs attention"
        drive.pendingJobs > 0 && queue.running && !queue.paused -> "Syncing…"
        drive.pendingJobs > 0 && queue.paused -> "Paused — ${drive.pendingJobs} waiting"
        drive.mainFiles == null -> "Not counted yet"
        drive.caughtUp -> "Caught up"
        (drive.behindBy ?: 0) > 0 -> "Behind by ${drive.behindBy}"
        drive.pendingJobs > 0 -> "Waiting to sync"
        drive.failedJobs > 0 -> "Needs attention — ${drive.failedJobs} failed"
        else -> "Checking…"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(space.lg)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        drive.title.ifBlank { "Backup drive" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "Backup of ${drive.backupOfTitle?.ifBlank { null } ?: "unknown main drive"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (drive.caughtUp) {
                    Spacer(Modifier.width(space.sm))
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = "Caught up",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(space.sm))
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                buildString {
                    val mainFiles = drive.mainFiles
                    if (mainFiles == null) {
                        append("${drive.linkedFiles} files backed up · main count not known yet")
                    } else {
                        append("${drive.linkedFiles} of $mainFiles files backed up")
                    }
                    if (drive.pendingJobs > 0) append(" · ${drive.pendingJobs} pending")
                    if (drive.failedJobs > 0) {
                        append(" · ${drive.failedJobs} failed — needs attention")
                    }
                    drive.accessReason?.takeIf { drive.needsAttention }?.let {
                        append(" · $it")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (drive.failedJobs > 0 || drive.needsAttention) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(space.md))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(space.sm),
                verticalArrangement = Arrangement.spacedBy(space.sm)
            ) {
                FilledTonalButton(
                    onClick = onSyncNow,
                    enabled = !syncing && !drive.needsAttention
                ) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Filled.Sync, contentDescription = null)
                    }
                    Spacer(Modifier.width(space.xs))
                    Text("Sync now", maxLines = 1)
                }
                OutlinedButton(onClick = onToggleFiles) {
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(space.xs))
                    Text(if (expanded) "Hide files" else "View files", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LinkRow(
    link: BackupLinkInfo,
    deleting: Boolean,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = space.lg),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = space.md, top = space.sm, bottom = space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    link.name.ifBlank { "Untitled file" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    buildString {
                        if (link.folderPath.isNotBlank()) {
                            append(link.folderPath)
                            append(" · ")
                        }
                        append(Formatters.bytes(link.sizeBytes))
                        if (link.state.isNotBlank()) {
                            append(" · ")
                            append(link.state)
                        }
                        if (link.orphaned) append(" · original missing")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (link.orphaned) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (deleting) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = space.md)
                        .size(20.dp),
                    strokeWidth = 2.dp
                )
            } else {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete copy of ${link.name} from backup"
                    )
                }
            }
        }
    }
}
