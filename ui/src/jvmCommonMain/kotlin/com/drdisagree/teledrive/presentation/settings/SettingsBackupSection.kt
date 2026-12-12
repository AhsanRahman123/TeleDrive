package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.data.local.preferences.SettingsBackup
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.platform.BackupFileActions
import com.drdisagree.teledrive.presentation.platform.LocalAppVersion
import com.drdisagree.teledrive.presentation.platform.LocalBackupFileActions
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.settings_backup_export
import com.drdisagree.teledrive.resources.settings_backup_export_canceled
import com.drdisagree.teledrive.resources.settings_backup_export_counting
import com.drdisagree.teledrive.resources.settings_backup_export_subtitle
import com.drdisagree.teledrive.resources.settings_backup_exported
import com.drdisagree.teledrive.resources.settings_backup_import
import com.drdisagree.teledrive.resources.settings_backup_import_action
import com.drdisagree.teledrive.resources.settings_backup_import_canceled
import com.drdisagree.teledrive.resources.settings_backup_import_confirm_exported_on
import com.drdisagree.teledrive.resources.settings_backup_import_confirm_message
import com.drdisagree.teledrive.resources.settings_backup_import_confirm_title
import com.drdisagree.teledrive.resources.settings_backup_import_not_a_backup
import com.drdisagree.teledrive.resources.settings_backup_import_subtitle
import com.drdisagree.teledrive.resources.settings_backup_share
import com.drdisagree.teledrive.resources.settings_backup_share_failed
import com.drdisagree.teledrive.resources.settings_backup_share_subtitle
import com.drdisagree.teledrive.resources.settings_backup_subtitle
import com.drdisagree.teledrive.resources.settings_backup_title
import com.drdisagree.teledrive.resources.settings_backup_working
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * vc235 item 21: Settings backup — export every setting, customisation and
 * remembered place to one file, share it, or import it back exactly.
 * Lives in Settings → Advanced. The rows say what is happening while it
 * happens, and every failure says plainly that nothing was changed.
 */
@Composable
fun SettingsBackupSection() {
    val actions = LocalBackupFileActions.current ?: return
    val repository = koinInject<SettingsBackupRepository>()
    val fileSharer = LocalFileSharer.current
    val appVersion = LocalAppVersion.current
    val scope = rememberCoroutineScope()

    var settingCount by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember {
        mutableStateOf<Pair<String, SettingsBackup.Contents>?>(null)
    }
    var pendingImportName by remember { mutableStateOf("") }

    val workingText = stringResource(Res.string.settings_backup_working)
    val exportedTemplate = stringResource(Res.string.settings_backup_exported, 0)
    val exportCanceledText = stringResource(Res.string.settings_backup_export_canceled)
    val shareFailedText = stringResource(Res.string.settings_backup_share_failed)
    val shareTitle = stringResource(Res.string.settings_backup_share)
    val importCanceledText = stringResource(Res.string.settings_backup_import_canceled)
    val notABackupText = stringResource(Res.string.settings_backup_import_not_a_backup)

    LaunchedEffect(Unit) {
        settingCount = runCatching { repository.export(appVersion).settingCount }.getOrNull()
    }

    fun refreshCount() {
        scope.launch {
            settingCount = runCatching { repository.export(appVersion).settingCount }.getOrNull()
        }
    }

    pendingImport?.let { (text, contents) ->
        val exportedOn = if (contents.exportedAtEpochMs > 0) {
            stringResource(
                Res.string.settings_backup_import_confirm_exported_on,
                Formatters.dateTime(contents.exportedAtEpochMs)
            )
        } else {
            ""
        }
        ConfirmDialog(
            title = stringResource(Res.string.settings_backup_import_confirm_title),
            message = stringResource(
                Res.string.settings_backup_import_confirm_message,
                pendingImportName,
                contents.totalCount,
                exportedOn
            ),
            confirmLabel = stringResource(Res.string.settings_backup_import_action),
            onConfirm = {
                pendingImport = null
                busy = true
                status = workingText
                scope.launch {
                    status = when (val result = repository.import(text)) {
                        is SettingsBackupRepository.ImportResult.Done -> {
                            val skipped = if (result.summary.skippedCount > 0) {
                                ", ${result.summary.skippedCount} entries in the file " +
                                    "could not be used and were skipped"
                            } else {
                                ""
                            }
                            "Settings imported — ${result.summary.restoredCount} restored" +
                                "$skipped. Some screens may need reopening to show the change."
                        }
                        is SettingsBackupRepository.ImportResult.Failed ->
                            importFailureText(result.failure, notABackupText)
                    }
                    busy = false
                    refreshCount()
                }
            },
            onDismiss = {
                pendingImport = null
                status = importCanceledText
            }
        )
    }

    SettingsSectionTitle(stringResource(Res.string.settings_backup_title))
    Text(
        text = stringResource(Res.string.settings_backup_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = space.lg, vertical = 4.dp)
    )
    SettingsGroup {
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_backup_export),
                subtitle = settingCount?.let { count ->
                    stringResource(Res.string.settings_backup_export_subtitle, count)
                } ?: stringResource(Res.string.settings_backup_export_counting),
                onClick = {
                    if (busy) return@SettingsClickRow
                    busy = true
                    status = workingText
                    scope.launch {
                        val summary = runCatching { repository.export(appVersion) }.getOrNull()
                        if (summary == null) {
                            busy = false
                            status = "The backup could not be prepared."
                            return@launch
                        }
                        actions.saveTextFile(
                            suggestedName = summary.suggestedFileName,
                            mimeType = "application/json",
                            text = summary.json
                        ) { result ->
                            busy = false
                            status = when (result) {
                                BackupFileActions.SaveResult.Saved ->
                                    exportedTemplate.replace("0", summary.settingCount.toString())
                                BackupFileActions.SaveResult.Canceled -> exportCanceledText
                                is BackupFileActions.SaveResult.Failed ->
                                    "The backup could not be saved: ${result.message}"
                            }
                        }
                    }
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_backup_share),
                subtitle = stringResource(Res.string.settings_backup_share_subtitle),
                onClick = {
                    if (busy) return@SettingsClickRow
                    busy = true
                    status = workingText
                    scope.launch {
                        val path = repository.exportToShareFile(appVersion)
                        busy = false
                        if (path == null) {
                            status = shareFailedText
                        } else {
                            status = null
                            fileSharer.share(listOf(path), "application/json", shareTitle)
                        }
                    }
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_backup_import),
                subtitle = stringResource(Res.string.settings_backup_import_subtitle),
                onClick = {
                    if (busy) return@SettingsClickRow
                    actions.openTextFile { result ->
                        when (result) {
                            is BackupFileActions.OpenResult.Opened -> {
                                when (val decoded = SettingsBackup.decode(result.text)) {
                                    is SettingsBackup.DecodeResult.Ok -> {
                                        pendingImportName = result.displayName
                                        pendingImport = result.text to decoded.contents
                                    }
                                    is SettingsBackup.DecodeResult.Failed -> {
                                        status = decodeFailureText(
                                            decoded.error,
                                            notABackupText
                                        )
                                    }
                                }
                            }
                            BackupFileActions.OpenResult.Canceled ->
                                status = importCanceledText
                            is BackupFileActions.OpenResult.Failed ->
                                status = "The backup could not be read: ${result.message}"
                        }
                    }
                }
            )
        }
    }
    status?.let { text ->
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = space.lg, vertical = 8.dp)
        )
    }
}

private fun decodeFailureText(
    error: SettingsBackup.DecodeError,
    notABackupText: String
): String = when (error) {
    SettingsBackup.DecodeError.NotABackup -> notABackupText
    is SettingsBackup.DecodeError.UnsupportedVersion ->
        "That backup was made by a newer version of Pranto Drive " +
            "(format ${error.foundVersion}). Update the app, then import again. " +
            "Nothing was changed."
    is SettingsBackup.DecodeError.Malformed ->
        "That backup file is damaged (${error.detail}). Nothing was changed."
}

private fun importFailureText(
    failure: SettingsBackupRepository.ImportFailure,
    notABackupText: String
): String = when (failure) {
    SettingsBackupRepository.ImportFailure.NotABackup -> notABackupText
    is SettingsBackupRepository.ImportFailure.UnsupportedVersion ->
        decodeFailureText(
            SettingsBackup.DecodeError.UnsupportedVersion(failure.foundVersion),
            notABackupText
        )
    is SettingsBackupRepository.ImportFailure.Malformed ->
        decodeFailureText(
            SettingsBackup.DecodeError.Malformed(failure.detail),
            notABackupText
        )
    is SettingsBackupRepository.ImportFailure.Io ->
        "The import could not finish: ${failure.message}"
}
