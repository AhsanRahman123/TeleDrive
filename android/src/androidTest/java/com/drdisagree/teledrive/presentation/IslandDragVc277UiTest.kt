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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.transfers.TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers.TransferProgressCounts
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc277 DRAG (Notes 42/62/44/45): the red dot drags directly,
 * the place persists in IslandSettings, tap opens the card
 * at the dragged place, collapse returns the dot there,
 * drag clamps above the bottom nav, and Customize reset
 * returns the default anchor. Coordinate touches only;
 * screenshots to Pictures/vc277-evidence.
 */
class IslandDragVc277UiTest {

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
    fun clearDragPlace() {
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(autoCollapseSeconds = 0)
        )
    }

    private fun shot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc277-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun host() {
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
    }

    private fun dragDotBy(dx: Float, dy: Float) {
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput {
                down(center)
                moveBy(Offset(dx / 3f, dy / 3f), 60L)
                moveBy(Offset(dx / 3f, dy / 3f), 60L)
                moveBy(Offset(dx / 3f, dy / 3f), 60L)
                up()
            }
        composeRule.waitForIdle()
    }

    @Test
    fun dotDragsPersistsOpensThereAndResets() {
        host()
        val dot = composeRule.onNodeWithTag("island-hidden-dot")
        dot.assertIsDisplayed()
        val before = dot.fetchSemanticsNode().boundsInRoot
        shot("01-dot-default.png")

        // Drag down-left: the dot follows and stays there,
        // and a drag is never also a tap (no card opens).
        dragDotBy(-240f, 700f)
        val after = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "dot did not move left: $before -> $after",
            after.center.x < before.center.x - 150f
        )
        assertTrue(
            "dot did not move down: $before -> $after",
            after.center.y > before.center.y + 400f
        )
        assertTrue(
            "drag place not persisted",
            IslandSettingsStore.settings.value.dragPlaced
        )
        shot("02-dot-dragged.png")

        // Tap opens the card at the dragged place (morph
        // from the dot), collapse returns the dot there.
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { click(center) }
        composeRule.onNodeWithText("No transfers running")
            .assertIsDisplayed()
        val card = composeRule
            .onNodeWithTag("transfer-island-expanded")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "card not at dragged place: dot=$after card=$card",
            card.center.y > before.center.y + 200f
        )
        shot("03-card-at-dragged-place.png")
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        val back = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "dot did not return to dragged place: $after -> $back",
            kotlin.math.abs(back.center.x - after.center.x) < 60f &&
                kotlin.math.abs(back.center.y - after.center.y) < 60f
        )
        shot("04-dot-back-at-place.png")

        // Customize reset path returns the default anchor.
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("island-idle-customize")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("island-set-reset-position")
            .performScrollTo()
        composeRule.waitForIdle()
        shot("05-customize-reset-position.png")
        composeRule.onNodeWithTag("island-set-reset-position")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(
            "reset did not clear drag place",
            !IslandSettingsStore.settings.value.dragPlaced
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        val reset = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "dot not back at default anchor: $before -> $reset",
            kotlin.math.abs(reset.center.x - before.center.x) < 60f &&
                kotlin.math.abs(reset.center.y - before.center.y) < 80f
        )
        shot("06-dot-reset-default.png")
    }

    @Test
    fun dragClampsAboveBottomNavAndInsideSides() {
        host()
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        val root = composeRule.onRoot()
            .fetchSemanticsNode().boundsInRoot
        // Fling far past the bottom-right corner.
        dragDotBy(4_000f, 6_000f)
        val dot = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        // Bottom nav reserve is 88dp; density from root width
        // (360dp wide fixture).
        val density = root.width / 360f
        assertTrue(
            "dot covers bottom nav: dot=$dot root=$root",
            dot.bottom <= root.bottom - 88f * density + 2f
        )
        assertTrue(
            "dot off right edge: dot=$dot root=$root",
            dot.right <= root.right + 2f
        )
        shot("07-dot-clamped-bottom-right.png")
        // And far past the top-left: clear of status/notch.
        dragDotBy(-4_000f, -6_000f)
        val top = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "dot in status/notch zone: dot=$top root=$root",
            top.top >= root.top + 20f * density
        )
        assertTrue(
            "dot off left edge: dot=$top root=$root",
            top.left >= root.left - 2f
        )
        shot("08-dot-clamped-top-left.png")
    }
}
