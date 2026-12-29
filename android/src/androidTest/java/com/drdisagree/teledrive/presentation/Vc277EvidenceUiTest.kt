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
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onNodeWithTag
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
}
