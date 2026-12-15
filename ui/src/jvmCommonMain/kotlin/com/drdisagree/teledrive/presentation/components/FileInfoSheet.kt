package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_close
import com.drdisagree.teledrive.resources.info_added
import com.drdisagree.teledrive.resources.info_backup
import com.drdisagree.teledrive.resources.info_backup_done
import com.drdisagree.teledrive.resources.info_backup_failed
import com.drdisagree.teledrive.resources.info_backup_none
import com.drdisagree.teledrive.resources.info_backup_queued
import com.drdisagree.teledrive.resources.info_backup_uploading
import com.drdisagree.teledrive.resources.info_created
import com.drdisagree.teledrive.resources.info_duration
import com.drdisagree.teledrive.resources.info_encrypted
import com.drdisagree.teledrive.resources.info_extension
import com.drdisagree.teledrive.resources.info_folder_path
import com.drdisagree.teledrive.resources.info_full_path
import com.drdisagree.teledrive.resources.info_local_copy
import com.drdisagree.teledrive.resources.info_modified
import com.drdisagree.teledrive.resources.info_no
import com.drdisagree.teledrive.resources.info_path
import com.drdisagree.teledrive.resources.info_resolution
import com.drdisagree.teledrive.resources.info_sha256
import com.drdisagree.teledrive.resources.info_size
import com.drdisagree.teledrive.resources.info_sync_parked_error
import com.drdisagree.teledrive.resources.info_sync_parked_status
import com.drdisagree.teledrive.resources.info_sync_remove_file
import com.drdisagree.teledrive.resources.info_sync_replace_local
import com.drdisagree.teledrive.resources.info_sync_retry_now
import com.drdisagree.teledrive.resources.info_type
import com.drdisagree.teledrive.resources.info_yes
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFilePath
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.platform.LocalFileRevealer
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileInfoSheet(
    file: DriveFile,
    onDismiss: () -> Unit,
    folderPath: String? = null,
    // vc199: resolution actions for a durably parked publish. Supplied by
    // the Files surface; other surfaces (Gallery) pass none and the
    // parked state still shows — the actions live where files are managed.
    onRetryParked: (() -> Unit)? = null,
    onReplaceParked: (() -> Unit)? = null,
    onRemoveParked: (() -> Unit)? = null
) {
    val fileRevealer = LocalFileRevealer.current
    InfoSheetScaffold(title = file.name, onDismiss = onDismiss) {

            InfoRow(stringResource(Res.string.info_size), Formatters.bytes(file.sizeBytes))
            InfoRow(stringResource(Res.string.info_type), file.mimeType)
            file.extension.takeIf { it.isNotEmpty() }?.let {
                InfoRow(stringResource(Res.string.info_extension), it.uppercase(Locale.ROOT))
            }
            if (file.width != null && file.height != null) {
                InfoRow(stringResource(Res.string.info_resolution), "${file.width} × ${file.height}")
            }
            file.durationMs?.let {
                InfoRow(
                    stringResource(Res.string.info_duration),
                    Formatters.duration(it)
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            InfoRow(stringResource(Res.string.info_created), Formatters.dateTime(file.createdAt))
            InfoRow(stringResource(Res.string.info_modified), Formatters.dateTime(file.modifiedAt))
            InfoRow(stringResource(Res.string.info_added), Formatters.dateTime(file.addedAt))
            // vc191 S2 (Note 1): the file's folder path in the Drive and its
            // full file path (folder path + name). InfoRow's value text wraps,
            // so a long path wraps instead of being truncated.
            folderPath?.takeIf { it.isNotBlank() }?.let {
                InfoRow(stringResource(Res.string.info_folder_path), it)
                InfoRow(
                    stringResource(Res.string.info_full_path),
                    DriveFilePath.fullPath(it, file.name)
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("LOCAL STORAGE LOCATION", style = MaterialTheme.typography.labelLarge)
            InfoRow(
                stringResource(Res.string.info_local_copy),
                stringResource(if (file.hasLocalCopy) Res.string.info_yes else Res.string.info_no)
            )
            file.localPath?.let { path ->
                InfoRow(
                    stringResource(Res.string.info_path),
                    path,
                    monospace = true
                )
                if (fileRevealer != null) {
                    TextButton(onClick = { fileRevealer.reveal(path) }) {
                        Text("Open local file location")
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("TELEGRAM CLOUD BACKUP", style = MaterialTheme.typography.labelLarge)
            InfoRow(
                stringResource(Res.string.info_backup),
                when (file.backupState) {
                    BackupState.BACKED_UP -> stringResource(Res.string.info_backup_done)
                    BackupState.UPLOADING -> stringResource(Res.string.info_backup_uploading)
                    BackupState.QUEUED -> stringResource(Res.string.info_backup_queued)
                    BackupState.FAILED -> stringResource(Res.string.info_backup_failed)
                    BackupState.NONE -> stringResource(Res.string.info_backup_none)
                }
            )
            file.chatId?.let { InfoRow("Storage chat ID", it.toString(), monospace = true) }
            file.messageId?.let { InfoRow("Telegram message ID", it.toString(), monospace = true) }
            file.remoteFileId?.let { InfoRow("Telegram remote file ID", it, monospace = true) }
            InfoRow(
                stringResource(Res.string.info_encrypted),
                stringResource(if (file.isEncrypted) Res.string.info_yes else Res.string.info_no)
            )
            file.contentHash?.let {
                InfoRow(
                    stringResource(Res.string.info_sha256),
                    it,
                    monospace = true
                )
            }

            // vc199: a durably parked publish is stated plainly on the
            // file itself, with the user's three ways out. The section
            // renders wherever this sheet is shown; the action buttons
            // render only where the host supplied them (Files).
            if (file.publishParked) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("SYNC NEEDS ATTENTION", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = stringResource(Res.string.info_sync_parked_status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                file.lastPublishError?.takeIf { it.isNotBlank() }?.let {
                    InfoRow(stringResource(Res.string.info_sync_parked_error), it)
                }
                onRetryParked?.let { action ->
                    TextButton(onClick = action) {
                        Text(stringResource(Res.string.info_sync_retry_now))
                    }
                }
                if (file.hasLocalCopy) {
                    onReplaceParked?.let { action ->
                        TextButton(onClick = action) {
                            Text(stringResource(Res.string.info_sync_replace_local))
                        }
                    }
                }
                onRemoveParked?.let { action ->
                    TextButton(onClick = action) {
                        Text(stringResource(Res.string.info_sync_remove_file))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
    }
}

/**
 * vc238 item 9: the shared info-sheet shell (File / ArchiveEntry /
 * Folder). The body scrolls, so in landscape every row — including the
 * last — is reachable instead of clipped below the sheet; the sheet
 * skips the partially-expanded stop so it never opens half-height with
 * rows hidden; and an explicit Close button sits in the header beside
 * drag-down, scrim tap and Back (ModalBottomSheet's own dismissals).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InfoSheetScaffold(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(Res.string.common_close))
                }
            }
            Spacer(Modifier.height(16.dp))
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                content()
            }
        }
    }
}

@Composable
internal fun InfoRow(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(end = 16.dp)
                .weight(0.35f)
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            modifier = Modifier.weight(0.65f)
        )
    }
}
