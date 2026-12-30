package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FileListSkeleton
import com.drdisagree.teledrive.presentation.components.FiltersStrip
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.components.MediaGridSkeleton
import com.drdisagree.teledrive.presentation.components.SlimFilterChip
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.platform.FileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import com.drdisagree.teledrive.presentation.search.SearchScreen
import com.drdisagree.teledrive.presentation.search.SearchViewModel
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc280 integrator evidence at phone width 360x806: Note 86
 * breathing rows with the collapsed filter strip, slim chips
 * expanded, a genuine held pressed pill (feedback follows the
 * pill, never a rectangular box), Note 74 opening skeletons,
 * and Note 65 folder-scoped search staying inside the open
 * folder. Screenshots to Pictures/vc280-evidence.
 */
class Vc280EvidenceUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc280-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun driveFile(id: String, name: String) = DriveFile(
        id = id, folderId = "scope-1", name = name, sizeBytes = 400_042,
        mimeType = "video/mp4", category = FileCategory.VIDEO,
        localPath = null, contentHash = null, chatId = 101,
        messageId = 1, remoteFileId = "remote",
        remoteUniqueId = "unique", backupState = BackupState.BACKED_UP,
        isHidden = false, isArchived = false, isFavorite = false,
        isEncrypted = false, width = 1024, height = 1024,
        durationMs = null, trashedAt = null, createdAt = 1_000,
        modifiedAt = 1_000, addedAt = 1_000
    )

    private fun driveFolder(
        id: String,
        name: String,
        parentId: String?
    ) = DriveFolder(
        id = id, parentId = parentId, name = name,
        isHidden = false, isArchived = false, isFavorite = false,
        trashedAt = null, createdAt = 1_000, modifiedAt = 1_000,
        fileCount = 12
    )

    @Test
    fun breathingStripChipsAndPressedPill() {
        var collapsed by mutableStateOf(true)
        var videosSelected by mutableStateOf(true)
        composeRule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Text(
                            "Pranto Drive 2",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 12.dp
                            )
                        )
                        FiltersStrip(
                            collapsed = collapsed,
                            onToggle = { collapsed = !collapsed },
                            activeLabel = "Videos · 1,204"
                        )
                        if (!collapsed) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 2.dp)
                            ) {
                                SlimFilterChip(
                                    selected = false,
                                    onClick = {},
                                    label = "All 4,774"
                                )
                                Spacer(Modifier.size(6.dp))
                                SlimFilterChip(
                                    selected = videosSelected,
                                    onClick = {
                                        videosSelected = !videosSelected
                                    },
                                    label = "Videos 1,204"
                                )
                                Spacer(Modifier.size(6.dp))
                                SlimFilterChip(
                                    selected = false,
                                    onClick = {},
                                    label = "Photos 2,031"
                                )
                            }
                        }
                        FolderRow(
                            number = 1,
                            folder = driveFolder(
                                "moved", "Moved folders (new parent)", null
                            ),
                            onClick = {}
                        )
                        FolderRow(
                            number = 2,
                            folder = driveFolder(
                                "long",
                                "A very long folder name that must " +
                                    "ellipsize cleanly at phone width",
                                null
                            ),
                            onClick = {}
                        )
                        FileListItem(
                            number = 3,
                            file = driveFile(
                                "f1", "pasted-image-2026-12-21.webp"
                            ),
                            selected = false,
                            selectionMode = false,
                            onClick = {},
                            onLongClick = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Show filters").assertIsDisplayed()
        composeRule.onNodeWithText("Videos · 1,204").assertIsDisplayed()
        composeRule.waitForIdle()
        shot("01-breathing-collapsed.png")
        // Expand: slim chips appear (reverse path of the strip).
        composeRule.onNodeWithText("Show filters")
            .performTouchInput { click(center) }
        composeRule.onNodeWithText("Hide filters").assertIsDisplayed()
        composeRule.onNodeWithText("Videos 1,204").assertIsDisplayed()
        composeRule.waitForIdle()
        shot("02-breathing-expanded.png")
        // Genuine held pressed frame on the pill chip: hold the
        // pointer down with the clock under test control and
        // capture while still held, so the pressed feedback
        // following the pill shape is what the screenshot shows.
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Videos 1,204")
            .performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(160)
        shot("03-pressed-pill.png")
        composeRule.onNodeWithText("Videos 1,204")
            .performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse("chip tap toggled selection off", videosSelected)
        // Collapse again: strip names the active filter once more.
        composeRule.onNodeWithText("Hide filters")
            .performTouchInput { click(center) }
        composeRule.onNodeWithText("Show filters").assertIsDisplayed()
        composeRule.waitForIdle()
        shot("04-breathing-collapsed-again.png")
    }

    @Test
    fun openingSkeletonsListAndGrid() {
        composeRule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Text(
                            "Opening folder…",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                        Box(Modifier.fillMaxWidth().height(380.dp)) {
                            FileListSkeleton(rows = 5, reducedMotion = true)
                        }
                        Box(Modifier.fillMaxWidth().height(360.dp)) {
                            MediaGridSkeleton(
                                columns = 3, rows = 3, reducedMotion = true
                            )
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithTag("file-list-skeleton")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("media-grid-skeleton")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        shot("05-skeletons.png")
    }

    private inline fun <reified T : Any> lenient(): T =
        Proxy.newProxyInstance(
            T::class.java.classLoader, arrayOf(T::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "toString" -> "Lenient<${T::class.java.simpleName}>"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as T

    @Test
    fun folderScopedSearchStaysInsideFolder() {
        val settings = object : SettingsRepository {
            override val preferences: Flow<UserPreferences> = emptyFlow()
            override val cachedBrowsingState: String = ""
            override suspend fun update(
                transform: (UserPreferences) -> UserPreferences
            ) = Unit
            override suspend fun getTelegramCredentials():
                TelegramCredentials? = null
            override suspend fun setTelegramCredentials(
                credentials: TelegramCredentials
            ) = Unit
            override suspend fun hasStoredTelegramCredentials() = false
            override suspend fun clearTelegramCredentials() = Unit
        }
        val scope = driveFolder("scope-1", "Holiday videos", null)
        val child = driveFolder("child-1", "sparkle clips", "scope-1")
        val elsewhere = driveFolder("other-1", "sparkle elsewhere", null)
        val file = driveFile("f1", "sparkle-day.mp4")
        val lastSpec = AtomicReference<FileQuerySpec?>()
        val delegate = lenient<FileRepository>()
        val repository = object : FileRepository by delegate {
            override fun observeFiles(
                spec: FileQuerySpec
            ): Flow<List<DriveFile>> {
                lastSpec.set(spec)
                return flowOf(listOf(file))
            }

            override fun searchFolders(
                nameQuery: String,
                showHidden: Boolean,
                showArchived: Boolean,
                allDrives: Boolean,
                sortField: FileSortField,
                sortDirection: SortDirection
            ): Flow<List<DriveFolder>> =
                flowOf(listOf(child, elsewhere))

            override fun observeAllFolders(): Flow<List<DriveFolder>> =
                flowOf(listOf(scope, child, elsewhere))
        }
        val transfers = lenient<TransferRepository>()
        val viewModel = SearchViewModel(
            SavedStateHandle(
                mapOf<String, Any?>(
                    "searchFolderId" to "scope-1",
                    "searchFolderName" to "Holiday videos"
                )
            ),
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
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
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
        // Header and idle empty-state both name the scope.
        assertTrue(
            composeRule.onAllNodesWithText("Search in Holiday videos")
                .fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.waitForIdle()
        shot("06-search-scoped-idle.png")
        viewModel.setQuery("sparkle")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("sparkle-day.mp4")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("sparkle clips").assertIsDisplayed()
        composeRule.onNodeWithText("sparkle-day.mp4").assertIsDisplayed()
        composeRule.onNodeWithText("sparkle elsewhere")
            .assertDoesNotExist()
        val spec = lastSpec.get()
        assertTrue("a file query ran", spec != null)
        assertEquals("scope-1", spec!!.folderId)
        assertTrue("scoped to folder", spec.filterByFolder)
        assertTrue("whole subtree", spec.folderSubtree)
        assertFalse("never all drives when scoped", spec.allDrives)
        composeRule.waitForIdle()
        shot("07-search-scoped-results.png")
    }
}
