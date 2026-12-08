package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import java.util.Collections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc224 ITEM 3 — the media pager header redesign (approved composition:
 * back | filename + "folder · position/count" with the full remaining
 * width | Download | 3-dot overflow).
 *
 * vc225 ITEM 2 amendment: for IMAGE files the header Download is gone
 * (moved to the image bottom control bar); VIDEO files keep the
 * header Download because the video player has no such bottom bar
 * and no bar may be invented for it.
 *
 * The bar under test is [PreviewPagerTopBar], the pure extraction of
 * PreviewScreen's TopAppBar (same composition and callbacks, composed
 * here directly so the header can be asserted in isolation — on the
 * real screen the on-image side arrows legitimately carry the
 * "Previous file"/"Next file" descriptions too, which would make the
 * header assertions ambiguous).
 *
 * Pinned here:
 *  1. The header carries NO Previous/Next buttons any more (the
 *     vc186 header pair is gone; stepping lives on the side arrows
 *     and on swipe).
 *  2. Info is NOT a top-bar icon; it is the first item of the opened
 *     overflow menu, and tapping it fires the info callback (the same
 *     callback PreviewScreen wires to viewModel.showInfo(currentFile)).
 *  3. The filename gets the full remaining title width: with the
 *     header pair and the Info/Edit icons gone, a moderately long name
 *     that the old bar truncated now lays out un-ellipsized, and the
 *     title node spans more than 55% of the bar width.
 *  4. The on-image side arrows (ViewerSideArrows, untouched by this
 *     slice) still step the pager: tapping › fires the next callback.
 *  5. The text-file Edit action rides in the overflow menu (second
 *     item, after Info) and fires the same onEditNote arguments
 *     PreviewScreen passed before.
 */
class PagerHeaderLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun fixtureFile(
        name: String,
        mimeType: String = "image/jpeg",
        category: FileCategory = FileCategory.IMAGE
    ) = DriveFile(
        id = "file-1",
        folderId = "folder-1",
        name = name,
        sizeBytes = 1024L,
        mimeType = mimeType,
        category = category,
        localPath = null,
        contentHash = null,
        chatId = 100L,
        messageId = 200L,
        remoteFileId = "remote-file-1",
        remoteUniqueId = "unique-file-1",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0,
        modifiedAt = 0,
        addedAt = 0
    )

    @Composable
    private fun BarHost(
        file: DriveFile,
        infoCalls: MutableList<String>,
        editCalls: MutableList<Pair<String, String>>
    ) {
        MaterialTheme {
            PreviewPagerTopBar(
                currentFile = file,
                subtitle = "Holiday 2026 · 2/9",
                onBack = {},
                onEditNote = { id, title -> editCalls += id to title },
                onShowInfo = { infoCalls += file.id },
                onDownload = {},
                onToggleFavorite = {},
                onOpenContainingFolder = {},
                onShareCopy = {},
                onCopy = {},
                onMove = {},
                onUpload = {},
                onFreeUpSpace = {},
                onToggleHidden = {},
                onToggleArchived = {},
                onRename = {},
                onDelete = {}
            )
        }
    }

    @Test(timeout = 120_000)
    fun header_hasNoPrevNextButtons_andInfoLivesInOverflowMenu() {
        val infoCalls = Collections.synchronizedList(mutableListOf<String>())
        val editCalls =
            Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        composeRule.setContent {
            BarHost(
                file = fixtureFile("IMG_20261208_174201.jpg"),
                infoCalls = infoCalls,
                editCalls = editCalls
            )
        }
        composeRule.waitForIdle()
        // (1) No header Previous/Next steppers.
        composeRule.onAllNodesWithContentDescription("Previous file")
            .assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Next file")
            .assertCountEquals(0)
        // (2a) Info is not a top-bar icon: no node carries its
        // content description while the menu is closed.
        composeRule.onAllNodesWithContentDescription("File info")
            .assertCountEquals(0)
        // vc225 ITEM 2: the image header no longer shows Download at
        // all — it moved into the image viewer's bottom control bar
        // (pinned by ViewerDownloadPlacementTest). The bar is back +
        // title/count + 3-dot only.
        composeRule.onAllNodesWithContentDescription("Download")
            .assertCountEquals(0)
        composeRule.onNodeWithContentDescription("More actions").assertExists()
        // (2b) Open the overflow: "File info" is the first menu item,
        // and tapping it fires the info callback exactly once.
        composeRule.onNodeWithContentDescription("More actions").performClick()
        composeRule.waitForIdle()
        val menuTexts = composeRule.onAllNodesWithText("File info")
            .fetchSemanticsNodes()
        assertEquals(1, menuTexts.size)
        // First-item proof: no other known menu label sits above it.
        val infoTop = menuTexts.single().boundsInRoot.top
        listOf("Add to favorites", "Open containing folder", "Copy to", "Move to")
            .forEach { label ->
                composeRule.onAllNodesWithText(label).fetchSemanticsNodes()
                    .forEach { node ->
                        assertTrue(
                            "$label must not be above File info in the menu",
                            node.boundsInRoot.top >= infoTop
                        )
                    }
            }
        composeRule.onNodeWithText("File info").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("file-1"), infoCalls.toList())
    }

    @Test(timeout = 120_000)
    fun header_videoFile_keepsHeaderDownload() {
        // vc225 ITEM 2 exception: video pages have no bottom control
        // bar of the image kind, so the header Download stays.
        val infoCalls = Collections.synchronizedList(mutableListOf<String>())
        val editCalls =
            Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        composeRule.setContent {
            BarHost(
                file = fixtureFile(
                    name = "clip.mp4",
                    mimeType = "video/mp4",
                    category = FileCategory.VIDEO
                ),
                infoCalls = infoCalls,
                editCalls = editCalls
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Download").assertExists()
        composeRule.onNodeWithContentDescription("More actions").assertExists()
    }

    @Test(timeout = 120_000)
    fun header_longFilename_getsFullTitleWidth() {
        val infoCalls = Collections.synchronizedList(mutableListOf<String>())
        val editCalls =
            Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        // A moderate name (~34 chars): at titleMedium in a 360dp-wide
        // bar the old header (back + ‹ + › + Download + Info + ⋮)
        // truncated this; the redesigned bar must lay it out whole.
        val name = "Sunset at Cox's Bazar beach 04.jpg"
        composeRule.setContent {
            Box(modifier = Modifier.width(360.dp)) {
                BarHost(
                    file = fixtureFile(name),
                    infoCalls = infoCalls,
                    editCalls = editCalls
                )
            }
        }
        composeRule.waitForIdle()
        val titleNode = composeRule.onNodeWithText(name)
        titleNode.assertExists()
        // (3) The title node spans >55% of the 360dp bar width — the
        // space the removed header pair and Info/Edit icons used to
        // take now belongs to the filename.
        val barWidthPx = with(composeRule.density) { 360.dp.toPx() }
        val titleWidthPx = titleNode.fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            "title width $titleWidthPx must exceed 55% of bar width $barWidthPx",
            titleWidthPx > barWidthPx * 0.55f
        )
    }

    @Test(timeout = 120_000)
    fun header_textFile_editActionLivesInOverflowMenu() {
        val infoCalls = Collections.synchronizedList(mutableListOf<String>())
        val editCalls =
            Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        composeRule.setContent {
            BarHost(
                file = fixtureFile(
                    name = "shopping-list.txt",
                    mimeType = "text/plain",
                    category = FileCategory.OTHER
                ),
                infoCalls = infoCalls,
                editCalls = editCalls
            )
        }
        composeRule.waitForIdle()
        // Edit is not a top-bar icon any more.
        composeRule.onAllNodesWithContentDescription("Edit text")
            .assertCountEquals(0)
        composeRule.onNodeWithContentDescription("More actions").performClick()
        composeRule.waitForIdle()
        // Info still precedes Edit in the menu.
        val infoTop = composeRule.onNodeWithText("File info")
            .fetchSemanticsNode().boundsInRoot.top
        val editTop = composeRule.onNodeWithText("Edit text")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("Edit must sit below Info in the menu", editTop > infoTop)
        // Same onEditNote arguments as the old icon: (file id, name
        // without extension).
        composeRule.onNodeWithText("Edit text").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("file-1" to "shopping-list"), editCalls.toList())
    }

    @Test(timeout = 120_000)
    fun sideArrows_stillStepThePager() {
        val steps = Collections.synchronizedList(mutableListOf<Int>())
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    ViewerSideArrows(
                        visible = true,
                        hasPrevious = true,
                        hasNext = true,
                        onPrevious = { steps += -1 },
                        onNext = { steps += 1 }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // (4) The on-image › arrow still fires the next step, and ‹ the
        // previous step — header removal did not touch this surface.
        composeRule.onNodeWithContentDescription("Next file").performClick()
        composeRule.onNodeWithContentDescription("Previous file").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1, -1), steps.toList())
    }
}
