package com.drdisagree.teledrive.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.desktop.BuildInfo
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import com.drdisagree.teledrive.desktop.files.DesktopFileRevealer
import com.drdisagree.teledrive.presentation.platform.BackupFileActions
import com.drdisagree.teledrive.presentation.platform.DeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.DeviceOwnerGate
import com.drdisagree.teledrive.presentation.platform.FilePicker
import com.drdisagree.teledrive.presentation.platform.FileSharer
import com.drdisagree.teledrive.presentation.platform.FolderPicker
import com.drdisagree.teledrive.presentation.platform.LocalAppIcon
import com.drdisagree.teledrive.presentation.platform.LocalBackupFileActions
import com.drdisagree.teledrive.presentation.platform.LocalAppVersion
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.LocalDeviceOwnerGate
import com.drdisagree.teledrive.presentation.platform.LocalDownloadLocationConfigurable
import com.drdisagree.teledrive.presentation.platform.LocalFilePicker
import com.drdisagree.teledrive.presentation.platform.LocalFileRevealer
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFolderPicker
import com.drdisagree.teledrive.presentation.platform.LocalMultiFilePicker
import com.drdisagree.teledrive.presentation.platform.LocalPermissionRequester
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.LocalPlatformScreens
import com.drdisagree.teledrive.presentation.platform.LocalSystemScreens
import com.drdisagree.teledrive.presentation.platform.LocalTelegramLinkOpener
import com.drdisagree.teledrive.presentation.platform.LocalUrlOpener
import com.drdisagree.teledrive.presentation.platform.MultiFilePicker
import com.drdisagree.teledrive.presentation.platform.PermissionRequester
import com.drdisagree.teledrive.presentation.platform.PickResult
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.SystemScreens
import com.drdisagree.teledrive.presentation.platform.UrlOpener
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.ic_launcher
import org.jetbrains.compose.resources.painterResource
import org.koin.compose.koinInject
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import javax.swing.JFileChooser
import kotlin.concurrent.thread

@Composable
fun ProvideDesktopPlatformActions(content: @Composable () -> Unit) {
    val capabilities = koinInject<PlatformCapabilities>()
    val settingsRepository = koinInject<SettingsRepository>()
    // vc277 (Note 2, PC parity): native pickers reopen in the last
    // folder he left them in, persisted in BrowsingState. Read/write
    // happen on the picker thread, never the UI thread.
    fun rememberedDir(surface: String): File? = runCatching {
        val raw = runBlocking { settingsRepository.preferences.first().browsingState }
        SortMemory.place(raw, surface)
            ?.let { File(it) }
            ?.takeIf { it.isDirectory }
    }.getOrNull()
    fun rememberDir(surface: String, dir: File?) {
        val path = dir?.takeIf { it.isDirectory }?.absolutePath ?: return
        runCatching {
            runBlocking {
                settingsRepository.update { prefs ->
                    prefs.copy(
                        browsingState = SortMemory.putPlace(prefs.browsingState, surface, path)
                    )
                }
            }
        }
    }
    val urlOpener = remember {
        UrlOpener { url ->
            runCatching { Desktop.getDesktop().browse(URI(url)) }
        }
    }
    val folderPicker = remember {
        object : FolderPicker {
            override fun pick(onPicked: (PickResult) -> Unit) {
                thread {
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        rememberedDir("desktop.folder")?.let { currentDirectory = it }
                    }
                    val result = if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        PickResult.Picked(chooser.selectedFile.absolutePath)
                    } else {
                        PickResult.Canceled
                    }
                    rememberDir(
                        "desktop.folder",
                        (result as? PickResult.Picked)?.let { File(it.path) }
                            ?: chooser.currentDirectory
                    )
                    onPicked(result)
                }
            }

            override fun pickMultiple(onPicked: (List<String>) -> Unit) {
                thread {
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        isMultiSelectionEnabled = true
                        rememberedDir("desktop.multifolder")?.let { currentDirectory = it }
                    }
                    val paths = if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        chooser.selectedFiles.orEmpty().map { it.absolutePath }
                    } else {
                        emptyList()
                    }
                    rememberDir(
                        "desktop.multifolder",
                        paths.firstOrNull()?.let { File(it) } ?: chooser.currentDirectory
                    )
                    onPicked(paths)
                }
            }
        }
    }
    val filePicker = remember {
        FilePicker { onPicked ->
            thread {
                val dialog = FileDialog(null as Frame?, "", FileDialog.LOAD)
                rememberedDir("desktop.file")?.let { dialog.directory = it.absolutePath }
                dialog.isVisible = true
                val file = dialog.file
                val result = if (file == null) {
                    PickResult.Canceled
                } else {
                    PickResult.Picked(File(dialog.directory, file).absolutePath)
                }
                if (file != null) rememberDir("desktop.file", File(dialog.directory))
                onPicked(result)
            }
        }
    }
    val multiFilePicker = remember {
        MultiFilePicker { onPicked ->
            thread {
                val dialog = FileDialog(null as Frame?, "", FileDialog.LOAD)
                dialog.isMultipleMode = true
                rememberedDir("desktop.multifile")?.let { dialog.directory = it.absolutePath }
                dialog.isVisible = true
                val files = dialog.files.orEmpty()
                files.firstOrNull()?.parentFile?.let { rememberDir("desktop.multifile", it) }
                onPicked(files.map { it.absolutePath })
            }
        }
    }
    val fileSharer = remember {
        FileSharer { paths, _, _ ->
            paths.firstOrNull()?.let { path ->
                runCatching {
                    Desktop.getDesktop().open(File(path).parentFile)
                }
            }
        }
    }
    val deleteConsentLauncher = remember {
        DeleteConsentLauncher { _, onResult -> onResult(true) }
    }
    val fileRevealer = remember { DesktopFileRevealer() }
    val telegramLinkOpener = remember { DesktopTelegramLinkOpener() }
    val permissionRequester = remember {
        PermissionRequester { _, onDone -> onDone() }
    }
    val systemScreens = remember {
        object : SystemScreens {
            override fun openAppSettings() = Unit
            override fun openAllFilesAccess() = Unit
            override fun openBatteryOptimization() = Unit
        }
    }
    val deviceOwnerGate = remember {
        DeviceOwnerGate { _, _, _, onConfirmed -> onConfirmed() }
    }
    // vc235 item 21: settings backup save/open through the desktop dialogs.
    val backupFileActions = remember {
        object : BackupFileActions {
            override fun saveTextFile(
                suggestedName: String,
                mimeType: String,
                text: String,
                onResult: (BackupFileActions.SaveResult) -> Unit
            ) {
                thread {
                    val dialog = FileDialog(null as Frame?, "", FileDialog.SAVE).apply {
                        file = suggestedName
                    }
                    dialog.isVisible = true
                    val name = dialog.file
                    if (name == null) {
                        onResult(BackupFileActions.SaveResult.Canceled)
                    } else {
                        val result = runCatching {
                            File(dialog.directory, name).writeText(text)
                        }
                        onResult(
                            result.fold(
                                onSuccess = { BackupFileActions.SaveResult.Saved },
                                onFailure = {
                                    BackupFileActions.SaveResult.Failed(
                                        it.message ?: "the backup could not be written"
                                    )
                                }
                            )
                        )
                    }
                }
            }

            override fun openTextFile(
                onResult: (BackupFileActions.OpenResult) -> Unit
            ) {
                thread {
                    val dialog = FileDialog(null as Frame?, "", FileDialog.LOAD)
                    dialog.isVisible = true
                    val name = dialog.file
                    if (name == null) {
                        onResult(BackupFileActions.OpenResult.Canceled)
                    } else {
                        val result = runCatching {
                            val file = File(dialog.directory, name)
                            require(file.length() <= 16L * 1024 * 1024) {
                                "that file is too large to be a settings backup"
                            }
                            BackupFileActions.OpenResult.Opened(file.name, file.readText())
                        }
                        onResult(
                            result.fold(
                                onSuccess = { it },
                                onFailure = {
                                    BackupFileActions.OpenResult.Failed(
                                        it.message ?: "the backup could not be read"
                                    )
                                }
                            )
                        )
                    }
                }
            }
        }
    }

    val appIcon: @Composable (Modifier) -> Unit = { modifier ->
        Image(
            painter = painterResource(Res.drawable.ic_launcher),
            contentDescription = null,
            modifier = modifier
        )
    }

    CompositionLocalProvider(
        LocalAppIcon provides appIcon,
        LocalUrlOpener provides urlOpener,
        LocalTelegramLinkOpener provides telegramLinkOpener,
        LocalFolderPicker provides folderPicker,
        LocalFilePicker provides filePicker,
        LocalMultiFilePicker provides multiFilePicker,
        LocalFileSharer provides fileSharer,
        LocalBackupFileActions provides backupFileActions,
        LocalDeleteConsentLauncher provides deleteConsentLauncher,
        LocalPermissionRequester provides permissionRequester,
        LocalSystemScreens provides systemScreens,
        LocalDeviceOwnerGate provides deviceOwnerGate,
        LocalAppVersion provides BuildInfo.VERSION,
        LocalDownloadLocationConfigurable provides true,
        LocalPlatformScreens provides DesktopPlatformScreens,
        LocalFileRevealer provides fileRevealer,
        LocalPlatformCapabilities provides capabilities,
        content = content
    )
}
