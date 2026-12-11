package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc225 ITEM 2 — Download placement (PreviewScreen / ZoomableImage).
 *
 * The image viewer's Download action moved out of the pager header
 * into the image bottom control bar (zoom-in / zoom-out / rotate /
 * mirror). These tests compose the shared bottom-bar component the
 * way the pager does and pin the placement:
 *
 *  - with an onDownload callback the Download action exists in the
 *    bar and fires the callback when tapped;
 *  - without one (hosts that have no download action, e.g. the
 *    local-file viewer) no Download button is invented;
 *  - with downloadEnabled = false (a download already running) the
 *    button is present but does not fire.
 *
 * (The header side is pinned by PagerHeaderLayoutTest: an IMAGE
 * file's header now shows no Download node at all, while a VIDEO
 * file's header keeps it.)
 */
@RunWith(AndroidJUnit4::class)
class ViewerDownloadPlacementTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun bitmap(): Bitmap =
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

    @Test(timeout = 120_000)
    fun bottomBar_showsDownload_andClickFires_whenOnDownloadGiven() {
        val clicks = AtomicInteger(0)
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(
                    model = bitmap(),
                    contentDescription = "test image",
                    onDownload = { clicks.incrementAndGet() }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Download")
            .assertCountEquals(1)
        // vc230: the zoom buttons are gone, replaced by the zoom
        // slider above the bar; the bar's other controls stay.
        composeRule.onAllNodesWithContentDescription("Zoom in").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Zoom out").assertCountEquals(0)
        composeRule.onNodeWithTag(ZOOM_SLIDER_TAG).assertExists()
        composeRule.onNodeWithContentDescription("Rotate clockwise").assertExists()
        composeRule.onNodeWithContentDescription("Mirror horizontally").assertExists()
        composeRule.onNodeWithContentDescription("Download").performClick()
        composeRule.waitForIdle()
        assertEquals("download tap must fire the callback", 1, clicks.get())
    }

    @Test(timeout = 120_000)
    fun bottomBar_hasNoDownload_whenNoDownloadAction() {
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(
                    model = bitmap(),
                    contentDescription = "test image"
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Download")
            .assertCountEquals(0)
        composeRule.onNodeWithTag(ZOOM_SLIDER_TAG).assertExists()
    }

    @Test(timeout = 120_000)
    fun bottomBar_downloadDisabled_whenDownloadBusy() {
        val clicks = AtomicInteger(0)
        composeRule.setContent {
            MaterialTheme {
                ZoomableImage(
                    model = bitmap(),
                    contentDescription = "test image",
                    onDownload = { clicks.incrementAndGet() },
                    downloadEnabled = false
                )
            }
        }
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithContentDescription("Download")
        node.assertExists()
        // A disabled button swallows the click: perform the click
        // attempt (it may itself be rejected by the test framework
        // for a disabled node — either way the callback must not
        // fire).
        runCatching { node.performClick() }
        composeRule.waitForIdle()
        assertEquals(0, clicks.get())
    }
}
