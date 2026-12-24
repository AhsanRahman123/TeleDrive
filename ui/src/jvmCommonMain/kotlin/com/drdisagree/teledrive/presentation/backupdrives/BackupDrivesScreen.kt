package com.drdisagree.teledrive.presentation.backupdrives

import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.rememberLoadTimedOut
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
import com.drdisagree.teledrive.domain.repository.BackupStage
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.navigation.transferBubbleDockClearanceNow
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
    // vc260: Loading… must not spin forever (vc259 wedge).
    var loadRetryKey by remember { mutableStateOf(0) }
    val loadTimedOut = rememberLoadTimedOut(
        loading = mainDrives == null || backupDrives == null,
        retryKey = loadRetryKey
    )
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
                        "backup drives stay exactly as they are, checking " +
                        "progress is kept, and nothing in your main drives " +
                        "is touched. Resume or Sync now can queue the " +
                        "work again later."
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
                    // vc252: reserve the transfer-bubble dock clearance
                    // like every other list the bubble floats over, so
                    // the last card can scroll fully clear of the
                    // bubble and the nav pill.
                    bottom = space.xl + padding.calculateBottomPadding() +
                        LocalBottomBarInset.current +
                        transferBubbleDockClearanceNow()
                ),
                verticalArrangement = Arrangement.spacedBy(space.md)
            ) {
                item(key = "queue", contentType = "queue") {
                    QueueCard(
                        queue = queue,
                        busy = BackupDrivesViewModel.KEY_RESUME in busy,
                        onPause = viewModel::pauseQueue,
                        onResume = viewModel::resumeQueue,
                        onCancel = { confirmCancelQueue = true }
                    )
                }
                item(key = "adopt", contentType = "adopt") {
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

                item(key = "main-header", contentType = "header") { SectionHeader("Main Drives") }
                val mains = mainDrives
                when {
                    mains == null && loadTimedOut -> item(key = "main-load-failed") {
                        LoadFailedRow(onRetry = {
                            loadRetryKey++
                            viewModel.retryLoad()
                        })
                    }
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
                    else -> items(mains, key = { "main:${it.chatId}" }, contentType = { "main" }) { drive ->
                        MainDriveCard(
                            drive = drive,
                            backupCount = backupDrives.orEmpty()
                                .count { it.backupOfChatId == drive.chatId },
                            creating = "create:${drive.chatId}" in busy,
                            onCreateBackup = { viewModel.createBackupDrive(drive.chatId) }
                        )
                    }
                }

                item(key = "backup-header", contentType = "header") { SectionHeader("Backup Drives") }
                val backups = backupDrives
                when {
                    backups == null && loadTimedOut -> item(key = "backup-load-failed") {
                        LoadFailedRow(onRetry = {
                            loadRetryKey++
                            viewModel.retryLoad()
                        })
                    }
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
                        item(key = "backup:${drive.chatId}", contentType = "backup") {
                            BackupDriveCard(
                                drive = drive,
                                queue = queue,
                                expanded = expandedChatId == drive.chatId,
                                syncing = "sync:${drive.chatId}" in busy,
                                onSyncNow = { viewModel.syncNow(drive.chatId) },
                                onPause = viewModel::pauseQueue,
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
                                    key = { "link:${drive.chatId}:${it.sourceFileId}" },
                                    contentType = { "link" }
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
            // vc258: draggable scrollbar (Backup lists).
            DesktopVerticalScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
            )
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
private fun LoadFailedRow(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = space.lg),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        Text(
            "This is taking too long to open. Your files are safe — try again.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(space.sm))
        Button(onClick = onRetry) { Text("Retry") }
    }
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
        queue.floodWaitSeconds != null ->
            "Telegram flood wait — ${queue.floodWaitSeconds}s left"
        queue.stage == BackupStage.SYNCING_MAIN ->
            "Checking main drive for new files"
        queue.stage == BackupStage.CHECKING_EXISTING ->
            "Checking existing copies"
        queue.stage == BackupStage.QUEUEING_MISSING ->
            "Queueing missing files"
        queue.stage == BackupStage.COPYING -> "Copying missing files"
        queue.running -> "Syncing"
        queue.pending > 0 -> "Waiting"
        else -> "Idle"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // vc252: reserve the circular bubble's width on the
                // right so queue text wraps fully visible instead of
                // running clipped behind the bubble (vc251 screenshot).
                .padding(
                    start = space.lg,
                    top = space.lg,
                    bottom = space.lg,
                    end = space.lg + 76.dp
                )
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
                        maxLines = 2,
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
            // vc252 truthful stage line: what is happening, on which
            // drive, and counts with a total only when it is known.
            val stageLine = when {
                queue.paused -> null
                queue.stage == BackupStage.SYNCING_MAIN ->
                    buildString {
                        append("Checking the main drive for new files")
                        queue.stageDriveTitle?.let { append(" before $it") }
                        append(", so files uploaded from another device ")
                        append("are backed up too. Nothing is copied yet.")
                    }
                queue.stage == BackupStage.CHECKING_EXISTING ->
                    buildString {
                        append("Checking existing copies")
                        queue.stageDriveTitle?.let { append(" in $it") }
                        append(": ${queue.checkedCount} checked")
                        if (queue.linkedThisRun > 0) {
                            append(", ${queue.linkedThisRun} linked so far")
                        }
                        append(". Nothing is re-copied.")
                    }
                queue.stage == BackupStage.QUEUEING_MISSING ||
                    queue.stage == BackupStage.COPYING ->
                    buildString {
                        append("Copying missing files")
                        queue.stageDriveTitle?.let { append(" to $it") }
                        val total = queue.copyTotal
                        if (total != null && total > 0) {
                            val left = (total - queue.copyDone).coerceAtLeast(0)
                            append(": ${queue.copyDone} of $total done, $left left")
                        }
                        append(".")
                    }
                else -> null
            }
            stageLine?.let { line ->
                Spacer(Modifier.height(space.xs))
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!queue.paused && queue.floodWaitSeconds != null) {
                Spacer(Modifier.height(space.xs))
                Text(
                    buildString {
                        append(queue.floodWaitReason ?: "Telegram flood wait.")
                        append(" ${queue.floodWaitSeconds}s left.")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            queue.notice?.takeIf { it.isNotBlank() }?.let { notice ->
                Spacer(Modifier.height(space.xs))
                Text(
                    notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            queue.healMessage?.takeIf { it.isNotBlank() }?.let { heal ->
                Spacer(Modifier.height(space.xs))
                Text(
                    heal,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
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
                    maxLines = 4,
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
                    // vc252: Pause is always tappable while unpaused —
                    // enqueueing, waiting, checking or copying.
                    FilledTonalButton(onClick = onPause) {
                        Icon(Icons.Filled.Pause, contentDescription = null)
                        Spacer(Modifier.width(space.xs))
                        Text("Pause", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onCancel,
                    enabled = queue.running || queue.paused || queue.pending > 0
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
    onToggleFiles: () -> Unit,
    onPause: () -> Unit = {}
) {
    val checkingThis = !queue.paused &&
        queue.stage == BackupStage.CHECKING_EXISTING &&
        queue.stageDriveChatId == drive.chatId
    val syncingMainThis = !queue.paused &&
        queue.stage == BackupStage.SYNCING_MAIN &&
        queue.stageDriveChatId == drive.chatId
    val activeThis = !queue.paused && queue.running &&
        queue.stageDriveChatId == drive.chatId
    val status = when {
        drive.unmatched ->
            "Needs attention — could not match to a main drive"
        drive.needsAttention -> "Needs attention"
        syncingMainThis -> "Checking main drive for new files…"
        checkingThis -> "Checking existing copies…"
        // vc257: an unchecked main outranks the pending labels —
        // the card must say not-checked, never imply Behind (or a
        // plain paused/syncing state) while PC uploads may be
        // missing from the index. Pending counts stay in the
        // detail line below.
        drive.mainUnchecked ->
            "Not checked yet — main drive may have new files"
        drive.pendingJobs > 0 && queue.running && !queue.paused -> "Syncing…"
        drive.pendingJobs > 0 && queue.paused -> "Paused — ${drive.pendingJobs} waiting"
        drive.mainFiles == null -> "Not counted yet"
        drive.caughtUp -> "Caught up"
        // vc252: Behind is claimed only after the linking scan
        // proved those files missing. Before that, existing copies
        // may simply not be linked yet.
        drive.notCheckedYet && drive.scanChecked > 0 ->
            "Checking paused — linked so far below"
        drive.notCheckedYet -> "Not checked yet"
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
                    when {
                        // vc257: an unmatched backup claims no counts.
                        drive.unmatched ->
                            append(
                                "No main drive matched this backup by " +
                                    "title, so no counts are shown. Adopt " +
                                    "existing backups again, or create a " +
                                    "new backup drive."
                            )
                        mainFiles == null ->
                            append("${drive.linkedFiles} files backed up · main count not known yet")
                        drive.mainUnchecked ->
                            append(
                                "${drive.linkedFiles} of $mainFiles linked so far · " +
                                    "main drive not checked for new files yet"
                            )
                        drive.notCheckedYet ->
                            append(
                                "${drive.linkedFiles} of $mainFiles linked so far · " +
                                    "existing copies not fully checked yet"
                            )
                        else ->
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
                // vc257: Sync stays tappable on needs-attention /
                // unmatched drives so the tap explains the problem
                // instead of doing nothing silently.
                FilledTonalButton(
                    onClick = onSyncNow,
                    enabled = !syncing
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
                if (activeThis) {
                    // vc257: Pause one tap from the progress surface
                    // itself, not only from the queue card.
                    FilledTonalButton(onClick = onPause) {
                        Icon(Icons.Filled.Pause, contentDescription = null)
                        Spacer(Modifier.width(space.xs))
                        Text("Pause", maxLines = 1)
                    }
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
