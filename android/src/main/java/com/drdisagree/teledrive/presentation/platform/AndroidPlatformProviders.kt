package com.drdisagree.teledrive.presentation.platform

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.BuildConfig
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.files.BrowsingState
import com.drdisagree.teledrive.core.files.DocumentTreePaths
import com.drdisagree.teledrive.core.files.StandardBackupFolder
import com.drdisagree.teledrive.core.permissions.manifestPermission
import com.drdisagree.teledrive.core.permissions.openAllFilesAccess
import com.drdisagree.teledrive.core.permissions.openAppSettings
import com.drdisagree.teledrive.core.permissions.openBatteryOptimization
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.applock.requireDeviceOwner
import com.drdisagree.teledrive.presentation.common.openFileWithChooser
import com.drdisagree.teledrive.presentation.common.openLink
import com.drdisagree.teledrive.presentation.common.shareLocalFiles
import com.drdisagree.teledrive.presentation.platform.AndroidUploadPickerDialog
import com.drdisagree.teledrive.core.transfer.FastUploadController
import com.drdisagree.teledrive.presentation.platform.LocalDisplayRefreshRateController
import com.drdisagree.teledrive.presentation.platform.LocalFastUploadController
import com.drdisagree.teledrive.presentation.platform.LocalTransferBubblePreference
import com.drdisagree.teledrive.presentation.transfers.AndroidTransferBubbleStore
import com.drdisagree.teledrive.presentation.transfers.TransferWidgetOverlay
import androidx.compose.foundation.layout.Box
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.io.File

@Composable
fun ProvidePlatformActions(
    onOpenTransfers: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val capabilities = koinInject<PlatformCapabilities>()
    val settingsRepository = koinInject<SettingsRepository>()
    val context = LocalContext.current
    val activity = LocalActivity.current

    val prefs by settingsRepository.preferences.collectAsStateWithLifecycle(UserPreferences())
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val displayRefreshRateController = remember(activity) {
        (activity as? Activity)?.let(::AndroidDisplayRefreshRateController)
    }

    DisposableEffect(displayRefreshRateController, prefs.displayRefreshRate, lifecycleOwner) {
        val applyPreferredRate = {
            displayRefreshRateController?.requestRefreshRate(prefs.displayRefreshRate)
        }
        applyPreferredRate()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) applyPreferredRate()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val darkTheme = when (prefs.theme) {
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }

    val urlOpener = remember(context) { UrlOpener { url -> openLink(context, url) } }
    val telegramLinkOpener = remember(context) { AndroidTelegramLinkOpener(context) }

    var activeFolderPickerCallback by remember { mutableStateOf<((PickResult) -> Unit)?>(null) }
    var activeMultiFolderPickerCallback by remember { mutableStateOf<((List<String>) -> Unit)?>(null) }
    var activeUploadPickerCallback by remember { mutableStateOf<((List<String>) -> Unit)?>(null) }
    var storageAccessRefreshToken by remember { mutableIntStateOf(0) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { storageAccessRefreshToken++ }

    val folderCallback = remember { CallbackHolder<PickResult>() }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val path = uri?.let { DocumentTreePaths.treeToFilePath(context, it) }
        folderCallback.fire(
            when {
                uri == null -> PickResult.Canceled
                path == null -> PickResult.Unreadable
                else -> PickResult.Picked(path)
            }
        )
    }
    val folderPicker = remember {
        object : FolderPicker {
            override fun pick(onPicked: (PickResult) -> Unit) {
                activeFolderPickerCallback = onPicked
            }

            override fun pickMultiple(onPicked: (List<String>) -> Unit) {
                activeMultiFolderPickerCallback = onPicked
            }
        }
    }

    val fileCallback = remember { CallbackHolder<PickResult>() }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val path = uri?.let { DocumentTreePaths.documentToFilePath(context, it) }
        fileCallback.fire(
            when {
                uri == null -> PickResult.Canceled
                path == null -> PickResult.Unreadable
                else -> PickResult.Picked(path)
            }
        )
    }
    val filePicker = remember {
        FilePicker { onPicked ->
            fileCallback.arm(onPicked)
            fileLauncher.launch(arrayOf("*/*"))
        }
    }

    val multiCallback = remember { CallbackHolder<List<String>>() }
    val multiLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> multiCallback.fire(uris.map { it.toString() }) }
    val multiFilePicker = remember {
        MultiFilePicker { onPicked ->
            activeUploadPickerCallback = onPicked
        }
    }

    val fileSharer = remember(context) {
        FileSharer { paths, mimeType, chooserTitle ->
            shareLocalFiles(context, paths, mimeType, chooserTitle)
        }
    }

    // vc235 item 21: settings backup through the system document picker —
    // the user chooses where the file lives and picks it back from there.
    val backupSaveCallback = remember {
        CallbackHolder<BackupFileActions.SaveResult>()
    }
    var pendingBackupText by remember { mutableStateOf<String?>(null) }
    val backupCreateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val text = pendingBackupText
        pendingBackupText = null
        when {
            uri == null -> backupSaveCallback.fire(BackupFileActions.SaveResult.Canceled)
            text == null -> backupSaveCallback.fire(
                BackupFileActions.SaveResult.Failed("nothing to save")
            )
            else -> scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                            stream.write(text.toByteArray(Charsets.UTF_8))
                        } ?: error("the chosen place could not be opened for writing")
                    }
                }
                backupSaveCallback.fire(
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
    val backupOpenCallback = remember {
        CallbackHolder<BackupFileActions.OpenResult>()
    }
    val backupOpenLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            backupOpenCallback.fire(BackupFileActions.OpenResult.Canceled)
        } else {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver
                            .query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor ->
                                if (cursor.moveToFirst()) cursor.getString(0) else null
                            } ?: "settings backup"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                            val buffer = ByteArray(MAX_BACKUP_READ_BYTES + 1)
                            var total = 0
                            while (total < buffer.size) {
                                val read = stream.read(buffer, total, buffer.size - total)
                                if (read < 0) break
                                total += read
                            }
                            buffer.copyOf(total)
                        } ?: error("the chosen file could not be opened")
                        if (bytes.size > MAX_BACKUP_READ_BYTES) {
                            error("that file is too large to be a settings backup")
                        }
                        BackupFileActions.OpenResult.Opened(
                            displayName = name,
                            text = bytes.toString(Charsets.UTF_8)
                        )
                    }
                }
                backupOpenCallback.fire(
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
    val backupFileActions = remember {
        object : BackupFileActions {
            override fun saveTextFile(
                suggestedName: String,
                mimeType: String,
                text: String,
                onResult: (BackupFileActions.SaveResult) -> Unit
            ) {
                pendingBackupText = text
                backupSaveCallback.arm(onResult)
                backupCreateLauncher.launch(suggestedName)
            }

            override fun openTextFile(
                onResult: (BackupFileActions.OpenResult) -> Unit
            ) {
                backupOpenCallback.arm(onResult)
                backupOpenLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
    }

    val fileOpener = remember(context) {
        FileOpener { path, displayName, mimeType ->
            openFileWithChooser(context, path, displayName, mimeType)
        }
    }

    val consentCallback = remember { CallbackHolder<Boolean>() }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        consentCallback.fire(result.resultCode == Activity.RESULT_OK)
    }
    val deleteConsentLauncher = remember {
        DeleteConsentLauncher { request, onResult ->
            consentCallback.arm(onResult)
            consentLauncher.launch(IntentSenderRequest.Builder(request).build())
        }
    }

    val permissionCallback = remember { CallbackHolder<Unit>() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissionCallback.fire(Unit) }
    val permissionRequester = remember {
        PermissionRequester { permissions, onDone ->
            val manifest = permissions.mapNotNull { it.manifestPermission }
            if (manifest.isEmpty()) {
                onDone()
            } else {
                permissionCallback.arm { onDone() }
                permissionLauncher.launch(manifest.toTypedArray())
            }
        }
    }

    val systemScreens = remember(context) {
        object : SystemScreens {
            override fun openAppSettings() = openAppSettings(context)
            override fun openAllFilesAccess() = openAllFilesAccess(context)
            override fun openBatteryOptimization() = openBatteryOptimization(context)
        }
    }

    val deviceOwnerGate = remember(activity) {
        DeviceOwnerGate { title, subtitle, onDenied, onConfirmed ->
            requireDeviceOwner(
                activity = activity as? FragmentActivity,
                title = title,
                subtitle = subtitle,
                onDenied = onDenied,
                onConfirmed = onConfirmed
            )
        }
    }

    val standardFolders = remember {
        StandardBackupFolder.entries.map { StandardFolderOption(it.labelRes, it.path) }
    }
    val appIcon: @Composable (Modifier) -> Unit = { modifier ->
        AsyncImage(
            model = R.mipmap.ic_launcher,
            contentDescription = null,
            modifier = modifier
        )
    }

    val transferBubbleStore = koinInject<AndroidTransferBubbleStore>()
    val fastUploadController = koinInject<FastUploadController>()

    CompositionLocalProvider(
        LocalTransferBubblePreference provides transferBubbleStore,
        LocalDisplayRefreshRateController provides displayRefreshRateController,
        LocalFastUploadController provides fastUploadController,
        LocalAppIcon provides appIcon,
        LocalStandardFolders provides standardFolders,
        LocalUrlOpener provides urlOpener,
        LocalTelegramLinkOpener provides telegramLinkOpener,
        LocalFolderPicker provides folderPicker,
        LocalDownloadLocationConfigurable provides true,
        LocalFilePicker provides filePicker,
        LocalMultiFilePicker provides multiFilePicker,
        LocalFileSharer provides fileSharer,
        LocalBackupFileActions provides backupFileActions,
        LocalFileOpener provides fileOpener,
        LocalDeleteConsentLauncher provides deleteConsentLauncher,
        LocalPermissionRequester provides permissionRequester,
        LocalSystemScreens provides systemScreens,
        LocalDeviceOwnerGate provides deviceOwnerGate,
        LocalAppVersion provides BuildConfig.VERSION_NAME,
        LocalPlatformScreens provides AndroidPlatformScreens,
        LocalPlatformCapabilities provides capabilities
    ) {
        Box {
            content()
            // The floating transfer widget (bubble / bottom strip) floats over the app,
            // exactly like the Windows overlay floats over its window. Tapping it
            // opens the full Transfers screen (vc186 A6) via the activity's
            // destination flow — the same route a transfers notification tap takes.
            TransferWidgetOverlay(transferBubbleStore, onOpenTransfers)
        }

        // vc277: picker memory writes land in the persisted
        // BrowsingState string in one atomic settings update, so a
        // sort/place/scroll change can never clobber a neighbour key.
        val rememberPickerState: (Map<String, String?>) -> Unit = { entries ->
            scope.launch {
                settingsRepository.update { prefs ->
                    var raw = prefs.browsingState
                    entries.forEach { (key, value) -> raw = BrowsingState.put(raw, key, value) }
                    prefs.copy(browsingState = raw)
                }
            }
        }

        activeUploadPickerCallback?.let { callback ->
            TeleDriveTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.dynamicColor,
                accentColor = prefs.accentColor,
                accentLevel = prefs.accentLevel
            ) {
                AndroidUploadPickerDialog(
                    context = context,
                    folderMode = false,
                    preferredRefreshRate = displayRefreshRateController?.resolveSupportedRefreshRate(prefs.displayRefreshRate),
                    showHiddenFiles = prefs.showHiddenFiles,
                    onShowHiddenFilesChange = { value ->
                        scope.launch { settingsRepository.update { it.copy(showHiddenFiles = value) } }
                    },
                    accessRefreshToken = storageAccessRefreshToken,
                    onRequestStorageAccess = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            openAllFilesAccess(context)
                        } else {
                            storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    },
                    onUseAndroidPicker = {
                        activeUploadPickerCallback = null
                        multiCallback.arm(callback)
                        multiLauncher.launch(arrayOf("*/*"))
                    },
                    onFilesSelected = { paths ->
                        activeUploadPickerCallback = null
                        callback(paths)
                    },
                    onFolderSelected = {},
                    onDismiss = {
                        activeUploadPickerCallback = null
                        callback(emptyList())
                    },
                    memorySurface = "picker.file",
                    rememberedState = prefs.browsingState,
                    onRememberState = rememberPickerState
                )
            }
        }

        activeFolderPickerCallback?.let { callback ->
            TeleDriveTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.dynamicColor,
                accentColor = prefs.accentColor,
                accentLevel = prefs.accentLevel
            ) {
                AndroidUploadPickerDialog(
                    context = context,
                    folderMode = true,
                    preferredRefreshRate = displayRefreshRateController?.resolveSupportedRefreshRate(prefs.displayRefreshRate),
                    showHiddenFiles = prefs.showHiddenFiles,
                    onShowHiddenFilesChange = { value ->
                        scope.launch { settingsRepository.update { it.copy(showHiddenFiles = value) } }
                    },
                    accessRefreshToken = storageAccessRefreshToken,
                    onRequestStorageAccess = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            openAllFilesAccess(context)
                        } else {
                            storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    },
                    onUseAndroidPicker = {
                        activeFolderPickerCallback = null
                        folderCallback.arm(callback)
                        folderLauncher.launch(null)
                    },
                    onFilesSelected = {},
                    onFolderSelected = { path ->
                        activeFolderPickerCallback = null
                        callback(PickResult.Picked(path))
                    },
                    onDismiss = {
                        activeFolderPickerCallback = null
                        callback(PickResult.Canceled)
                    },
                    memorySurface = "picker.folder",
                    rememberedState = prefs.browsingState,
                    onRememberState = rememberPickerState
                )
            }
        }

        activeMultiFolderPickerCallback?.let { callback ->
            TeleDriveTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.dynamicColor,
                accentColor = prefs.accentColor,
                accentLevel = prefs.accentLevel
            ) {
                AndroidUploadPickerDialog(
                    context = context,
                    folderMode = true,
                    multiFolderMode = true,
                    preferredRefreshRate = displayRefreshRateController?.resolveSupportedRefreshRate(prefs.displayRefreshRate),
                    showHiddenFiles = prefs.showHiddenFiles,
                    onShowHiddenFilesChange = { value ->
                        scope.launch { settingsRepository.update { it.copy(showHiddenFiles = value) } }
                    },
                    accessRefreshToken = storageAccessRefreshToken,
                    onRequestStorageAccess = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            openAllFilesAccess(context)
                        } else {
                            storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    },
                    onUseAndroidPicker = {
                        // Android's own picker grants one folder tree at a
                        // time; multi-select lives in the custom picker above.
                        activeMultiFolderPickerCallback = null
                        folderCallback.arm { result ->
                            callback(
                                when (result) {
                                    is PickResult.Picked -> listOf(result.path)
                                    else -> emptyList()
                                }
                            )
                        }
                        folderLauncher.launch(null)
                    },
                    onFilesSelected = {},
                    onFolderSelected = { path ->
                        activeMultiFolderPickerCallback = null
                        callback(listOf(path))
                    },
                    onFoldersSelected = { paths ->
                        activeMultiFolderPickerCallback = null
                        callback(paths)
                    },
                    onDismiss = {
                        activeMultiFolderPickerCallback = null
                        callback(emptyList())
                    },
                    memorySurface = "picker.multifolder",
                    rememberedState = prefs.browsingState,
                    onRememberState = rememberPickerState
                )
            }
        }
    }
}

/** vc235 item 21: matches SettingsBackup.MAX_BACKUP_BYTES. */
private const val MAX_BACKUP_READ_BYTES = 16 * 1024 * 1024
