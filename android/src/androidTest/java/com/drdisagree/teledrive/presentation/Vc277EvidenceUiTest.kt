package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.platform.AndroidUploadPickerDialog
import com.drdisagree.teledrive.presentation.transfers.TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers.TransferProgressCounts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.SavedStateHandle
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.FolderPickerHost
import com.drdisagree.teledrive.presentation.platform.FileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import com.drdisagree.teledrive.presentation.search.SearchScreen
import com.drdisagree.teledrive.presentation.search.SearchViewModel
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc277 integrator evidence: picker header at phone width
 * with the remembered sort resumed (Notes 82/69), and the
 * pressed island card button feedback following its rounded
 * shape. Screenshots to Pictures/vc277-evidence.
 */
class Vc277EvidenceUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = androidx.test.platform.app
        .InstrumentationRegistry.getInstrumentation()
        .targetContext

    @Before
    fun resetSettings() {
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(autoCollapseSeconds = 0)
        )
    }

    @After
    fun clearSettings() {
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(autoCollapseSeconds = 0)
        )
    }

    private fun shot(name: String, dialog: Boolean = false) {
        val node = if (dialog) composeRule.onNode(isDialog())
            else composeRule.onRoot()
        val bitmap = node.captureToImage().asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc277-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    @Test
    fun pickerHeaderResumesRememberedSort() {
        val instrumentation = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.executeShellCommand(
            "appops set --uid ${context.packageName} " +
                "MANAGE_EXTERNAL_STORAGE allow"
        ).close()
        val remembered = SortMemory.putSort(
            "", "picker.file", "MODIFIED", "DESCENDING"
        )
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(Color.White)
                ) {
                    AndroidUploadPickerDialog(
                        context = context,
                        folderMode = false,
                        preferredRefreshRate = null,
                        showHiddenFiles = false,
                        onShowHiddenFilesChange = {},
                        accessRefreshToken = 0,
                        onRequestStorageAccess = {},
                        onUseAndroidPicker = {},
                        onFilesSelected = {},
                        onFolderSelected = {},
                        onDismiss = {},
                        memorySurface = "picker.file",
                        rememberedState = remembered,
                        onRememberState = {}
                    )
                }
            }
        }
        composeRule.onNodeWithText("Choose files to upload")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Show hidden")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Sort: Date modified")
            .assertIsDisplayed()
        composeRule.onNodeWithText("↓ Descending")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        shot("07-picker-header-remembered-sort.png", dialog = true)
    }

    @Test
    fun pressedCardButtonFeedbackIsRounded() {
        val summary = mutableStateOf(
            TransferBubbleSummary(
                hasUnfinishedWork = false,
                counts = TransferProgressCounts(),
                overallProgress = 0f,
                uploadingActive = 0,
                uploadingSpeedBytesPerSecond = 0L,
                uploadingTransferredBytes = 0L,
                uploadingTotalBytes = 0L,
                downloadingActive = 0,
                downloadingSpeedBytesPerSecond = 0L,
                downloadingTransferredBytes = 0L,
                downloadingTotalBytes = 0L,
                queuedCount = 0,
                pausedCount = 0,
                uploadedTotalBytes = 0L,
                downloadedTotalBytes = 0L,
                anyRunning = false,
                anyQueued = false,
                runningCount = 0,
                stageLabel = null,
                currentName = null,
                truthPercent = 0,
                truthEtaSeconds = null,
                anyFinishing = false
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(Color.White)
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.8f,
                        stiffness = 300f,
                        island = {
                            TransferIsland(
                                summary = summary.value,
                                onOpenTransfers = {}
                            )
                        },
                        content = {
                            Column(Modifier.fillMaxSize()) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .background(Color(0xFFF3EFFF))
                                ) {
                                    Text("Pranto Drive")
                                }
                                Text("Home content row one")
                            }
                        }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        // Pressed card control: feedback follows the rounded
        // button shape, never a rectangular box.
        composeRule.onNodeWithTag("island-idle-customize")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        shot("08-card-button-pressed.png")
        composeRule.onNodeWithTag("island-idle-customize")
            .performTouchInput { up() }
    }

    private fun folder(id: String, parentId: String?, name: String) = DriveFolder(
        id = id, parentId = parentId, name = name,
        isHidden = false, isArchived = false, isFavorite = false,
        trashedAt = null, createdAt = 0L, modifiedAt = 0L
    )

    private fun realSettings(): SettingsRepository =
        org.koin.core.context.GlobalContext.get().get()

    /**
     * vc277 guardian fix: the folder picker answers the tap at once
     * with a loading dialog while the remembered chain validates
     * (held shut here by a gate), then lands in the remembered
     * folder — never invisible, never root-first.
     */
    @Test
    fun folderPickerOpensImmediatelyThenLandsRememberedPlace() {
        val settings = realSettings()
        val original = runBlocking { settings.preferences.first().browsingState }
        runBlocking {
            settings.update { prefs ->
                prefs.copy(
                    browsingState = SortMemory.putPlace(
                        prefs.browsingState, "folderPicker.vc277evidence", "movies"
                    )
                )
            }
        }
        try {
            val gate = CompletableDeferred<Unit>()
            val root = listOf(folder("movies", null, "Movies"))
            val clips = listOf(folder("clips", "movies", "Clips"))
            composeRule.setContent {
                MaterialTheme {
                    Box(
                        Modifier
                            .size(width = 360.dp, height = 806.dp)
                            .background(Color.White)
                    ) {
                        FolderPickerHost(
                            title = "Move to folder",
                            confirmLabel = "Move here",
                            loadChildren = { parentId ->
                                gate.await()
                                if (parentId == null) root else clips
                            },
                            createFolder = { _, _ -> null },
                            onConfirm = {},
                            onDismiss = {},
                            memoryKey = "vc277evidence"
                        )
                    }
                }
            }
            // Immediate: title + Opening + Cancel while validation is
            // still blocked — the tap is never dead.
            composeRule.onNodeWithText("Move to folder").assertIsDisplayed()
            composeRule.onNodeWithText("Opening\u2026").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").assertIsDisplayed()
            shot("11-folder-picker-opening.png", dialog = true)

            gate.complete(Unit)
            composeRule.waitUntil(timeoutMillis = 10_000) {
                composeRule.onAllNodesWithText("Clips")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Movies").assertIsDisplayed()
            composeRule.onNodeWithText("Clips").assertIsDisplayed()
            composeRule.onNodeWithText("Move here").assertIsDisplayed()
            composeRule.waitForIdle()
            shot("12-folder-picker-remembered-place.png", dialog = true)
        } finally {
            runBlocking {
                settings.update { it.copy(browsingState = original) }
            }
        }
    }

    /**
     * vc277 guardian fix: a chain read that never returns falls back
     * to the root picker after the open timeout instead of never
     * opening at all.
     */
    @Test
    fun folderPickerTimeoutFallsBackToRoot() {
        val never = CompletableDeferred<Unit>()
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(Color.White)
                ) {
                    FolderPickerHost(
                        title = "Copy to folder",
                        confirmLabel = "Copy here",
                        loadChildren = { never.await(); emptyList() },
                        createFolder = { _, _ -> null },
                        onConfirm = {},
                        onDismiss = {},
                        memoryKey = "vc277timeout"
                    )
                }
            }
        }
        composeRule.onNodeWithText("Opening\u2026").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("Drive root")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Drive root").assertIsDisplayed()
        composeRule.onNodeWithText("Copy here").assertIsDisplayed()
        composeRule.waitForIdle()
        shot("14-folder-picker-timeout-root.png", dialog = true)
    }

    private inline fun <reified T : Any> lenient(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            when (method.name) {
                "toString" -> "Lenient<${T::class.java.simpleName}>"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as T

    private fun driveFile(id: String, name: String, category: FileCategory) = DriveFile(
        id = id, folderId = null, name = name, sizeBytes = 1L,
        mimeType = "application/octet-stream", category = category,
        localPath = null, contentHash = null, chatId = null, messageId = null,
        remoteFileId = null, remoteUniqueId = null, backupState = BackupState.NONE,
        isHidden = false, isArchived = false, isFavorite = false,
        isEncrypted = false, width = null, height = null, durationMs = null,
        trashedAt = null, createdAt = 0L, modifiedAt = 0L, addedAt = 0L
    )

    /**
     * vc277 guardian rows: Videos opens a list section (not Gallery)
     * and its remembered sort seeds before first paint — the settings
     * flow here never emits, so only the warm-cache seed can put
     * alpha before zebra (NAME ascending; the default is date
     * descending). The audio file must not appear in the section.
     */
    @Test
    fun videosSectionShowsListWithSeededRememberedSort() {
        val remembered = SortMemory.putSort(
            "", "search.VIDEO", "NAME", "ASCENDING"
        )
        val settings = object : SettingsRepository {
            override val preferences: Flow<UserPreferences> = emptyFlow()
            override val cachedBrowsingState: String = remembered
            override suspend fun update(
                transform: (UserPreferences) -> UserPreferences
            ) = Unit
            override suspend fun getTelegramCredentials(): TelegramCredentials? = null
            override suspend fun setTelegramCredentials(
                credentials: TelegramCredentials
            ) = Unit
            override suspend fun hasStoredTelegramCredentials(): Boolean = false
            override suspend fun clearTelegramCredentials() = Unit
        }
        val files = listOf(
            driveFile("z", "zebra.mp4", FileCategory.VIDEO),
            driveFile("a", "alpha.mp4", FileCategory.VIDEO),
            driveFile("s", "song.mp3", FileCategory.AUDIO)
        )
        val firstSpec = AtomicReference<FileQuerySpec?>()
        val delegate = lenient<FileRepository>()
        val repository = object : FileRepository by delegate {
            override fun observeFiles(spec: FileQuerySpec): Flow<List<DriveFile>> {
                firstSpec.compareAndSet(null, spec)
                val matched = files.filter {
                    spec.categories.isEmpty() || it.category in spec.categories
                }
                val sorted = when (spec.sortField) {
                    FileSortField.NAME -> matched.sortedBy { it.name }
                    else -> matched
                }
                return flowOf(
                    if (spec.sortDirection == SortDirection.DESCENDING) {
                        sorted.reversed()
                    } else {
                        sorted
                    }
                )
            }

            override fun searchFolders(
                nameQuery: String,
                showHidden: Boolean,
                showArchived: Boolean,
                allDrives: Boolean,
                sortField: FileSortField,
                sortDirection: SortDirection
            ): Flow<List<DriveFolder>> = flowOf(emptyList())
        }
        val transfers = lenient<TransferRepository>()
        val viewModel = SearchViewModel(
            SavedStateHandle(mapOf<String, Any?>("category" to "VIDEO")),
            repository,
            lenient<TrashRepository>(),
            transfers,
            MakeAvailableOfflineUseCase(repository, transfers),
            FileClipboard(),
            settings
        )
        val capabilities = object : PlatformCapabilities {
            override val supportsAutoBackup = false
            override val requiresPermissions = false
            override val supportsPullToRefresh = false
            override val supportsAppLock = false
            override val supportsScreenCaptureBlocking = false
            override val supportsDynamicColor = false
            override val supportsTouchSelectionActionBar = true
        }
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalPlatformCapabilities provides capabilities,
                    LocalFileSharer provides FileSharer { _, _, _ -> }
                ) {
                    Box(
                        Modifier
                            .size(width = 360.dp, height = 806.dp)
                            .background(Color.White)
                    ) {
                        SearchScreen(
                            onBack = {},
                            onOpenFile = { _, _ -> },
                            onOpenFolder = { _, _ -> },
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("alpha.mp4")
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The Videos chip sits in the horizontally scrolling filter
        // row and may rest off-screen; existence + the VIDEO query
        // spec asserted below pin the section.
        composeRule.onNodeWithText("Videos").assertExists()
        composeRule.onNodeWithText("alpha.mp4").assertIsDisplayed()
        composeRule.onNodeWithText("zebra.mp4").assertIsDisplayed()
        composeRule.onNodeWithText("song.mp3").assertDoesNotExist()
        val alphaTop = composeRule.onNodeWithText("alpha.mp4")
            .fetchSemanticsNode().boundsInRoot.top
        val zebraTop = composeRule.onNodeWithText("zebra.mp4")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("alpha above zebra", alphaTop < zebraTop)
        assertEquals(FileSortField.NAME, firstSpec.get()?.sortField)
        assertEquals(SortDirection.ASCENDING, firstSpec.get()?.sortDirection)
        assertEquals(
            listOf(FileCategory.VIDEO), firstSpec.get()?.categories
        )
        composeRule.waitForIdle()
        shot("13-videos-list-remembered-sort.png")
    }
}
