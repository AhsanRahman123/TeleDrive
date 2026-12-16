package com.drdisagree.teledrive.presentation.preview

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.media3.exoplayer.ExoPlayer
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PlayerTopRowButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc240 stock-video glass tray, composition-level proof over a real
 * idle ExoPlayer (the AudioPlayerLayoutSmokeTest precedent): the
 * default ten controls sit in exactly two fixed portrait rows inside
 * one tray, every custom pin stays visible without scrolling, and
 * the merged loop cycles on tap and reverses on long-press.
 * Landscape geometry is pinned by the shared PlayerTrayTest maths;
 * the phone run is the landscape proof.
 */
class StockTraySmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun composeVideoSurface(
        topRowButtons: String = "",
        playerTheme: PlayerTheme = PlayerTheme.DARK,
        pillEnabled: Boolean = true
    ) {
        composeRule.activity.requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                val session = remember { PlayerSession() }
                Box(modifier = Modifier.fillMaxSize()) {
                    PlayerControls(
                        player = player,
                        session = session,
                        visible = true,
                        audioOnly = false,
                        resizeMode = PlayerResizeMode.FIT,
                        onCycleResizeMode = {},
                        onInteraction = {},
                        onEnterPip = {},
                        queueItems = listOf("One", "Two"),
                        currentQueueIndex = 0,
                        playerTheme = playerTheme,
                        pillEnabled = pillEnabled,
                        topRowButtons = topRowButtons
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun boundsOf(tag: String): Rect =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun defaultTrayIsTwoFixedRowsAllInside() {
        composeVideoSurface()
        composeRule.onNodeWithTag(STOCK_TRAY_TAG).assertIsDisplayed()
        val tray = boundsOf(STOCK_TRAY_TAG)
        val tops = mutableSetOf<Float>()
        PlayerTopRowButton.entries
            .filter { it in com.drdisagree.teledrive.domain.model.PlayerTopRowCodec.DEFAULT }
            .forEach { button ->
                val bounds = boundsOf(stockTrayButtonTag(button))
                tops += bounds.top
                assertTrue(
                    "$button $bounds outside tray $tray",
                    bounds.left >= tray.left - 1f && bounds.right <= tray.right + 1f &&
                        bounds.top >= tray.top - 1f && bounds.bottom <= tray.bottom + 1f
                )
            }
        assertEquals("default tray rows", 2, tops.size)
    }

    @Test
    fun loopTapCyclesAndLongPressReverses() {
        composeVideoSurface()
        val loopTag = stockTrayButtonTag(PlayerTopRowButton.LOOP)
        composeRule.onNodeWithContentDescription("Loop off").assertIsDisplayed()
        composeRule.onNodeWithTag(loopTag).performClick()
        composeRule.onNodeWithContentDescription("Loop all").assertIsDisplayed()
        composeRule.onNodeWithTag(loopTag).performClick()
        composeRule.onNodeWithContentDescription("Loop one").assertIsDisplayed()
        composeRule.onNodeWithTag(loopTag).performClick()
        composeRule.onNodeWithContentDescription("Loop off").assertIsDisplayed()
        // Long-press walks the same cycle backwards.
        composeRule.onNodeWithTag(loopTag).performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Loop one").assertIsDisplayed()
        composeRule.onNodeWithTag(loopTag).performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Loop all").assertIsDisplayed()
    }

    @Test
    fun everyPinStaysVisibleInTray() {
        composeVideoSurface(
            topRowButtons = PlayerTopRowButton.entries.joinToString(",") { it.name }
        )
        val tray = boundsOf(STOCK_TRAY_TAG)
        PlayerTopRowButton.entries.forEach { button ->
            val bounds = boundsOf(stockTrayButtonTag(button))
            assertTrue(
                "$button $bounds outside tray $tray",
                bounds.left >= tray.left - 1f && bounds.right <= tray.right + 1f &&
                    bounds.top >= tray.top - 1f && bounds.bottom <= tray.bottom + 1f
            )
        }
    }

    @Test
    fun lightGlassTrayRenders() {
        composeVideoSurface(playerTheme = PlayerTheme.LIGHT, pillEnabled = true)
        composeRule.onNodeWithTag(STOCK_TRAY_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(stockTrayButtonTag(PlayerTopRowButton.MORE))
            .assertIsDisplayed()
    }
}
