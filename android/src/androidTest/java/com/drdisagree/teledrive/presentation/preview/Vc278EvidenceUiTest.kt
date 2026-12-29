package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.presentation.settings.CacheManagerScreen
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * vc278 integrator evidence at phone width 360x806: the shared
 * Metrolist lyrics line (Notes 19/52) with tap-a-line seek, and
 * the real Cache Manager storage screen (Notes 50/51) composed
 * against the app Koin graph on the emulator. Picker and island
 * pressed pill/card shots live in Vc277EvidenceUiTest and
 * Vc278IslandEvidenceUiTest. Screenshots to Pictures/vc278-evidence.
 */
class Vc278EvidenceUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc278-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    @Test
    fun lyricsMetrolistLineAndTapSeek() {
        val content = LyricsContent(
            lines = listOf(
                LyricLine(0L, "Shunnosthan jure thake nirobota"),
                LyricLine(10_000L, "second line waits below"),
                LyricLine(20_000L, "third line keeps the place")
            ),
            synced = true
        )
        var seekedTo = -1L
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(Color(0xFF101014))
                ) {
                    LyricsLines(
                        content = content,
                        positionMs = 4_000L,
                        tokens = playerTokens(PlayerTheme.DARK, true),
                        playerTheme = PlayerTheme.DARK,
                        onSeekToLine = { seekedTo = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Shunnosthan jure thake nirobota", substring = true
        ).assertIsDisplayed()
        shot("06-lyrics-metrolist-line.png")
        composeRule.onNodeWithText(
            "second line waits below", substring = true
        ).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(10_000L, seekedTo)
    }

    @Test
    fun storageCacheManagerRealScreen() {
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(width = 360.dp, height = 806.dp)) {
                    CacheManagerScreen(onBack = {})
                }
            }
        }
        composeRule.onNodeWithText("Free up space")
            .assertIsDisplayed()
        // vc278 guardian: all four segments whole inside the
        // phone width — Copies/Queue must not run off the
        // right edge (the old scrolling row clipped them).
        val rootBounds = composeRule.onRoot()
            .fetchSemanticsNode().boundsInRoot
        listOf("Cache", "Thumbnails", "Copies", "Queue")
            .forEach { label ->
                val node = composeRule.onNodeWithText(label)
                node.assertIsDisplayed()
                val bounds = node.fetchSemanticsNode().boundsInRoot
                org.junit.Assert.assertTrue(
                    "segment $label inside width: " +
                        "bounds=$bounds root=$rootBounds",
                    bounds.left >= rootBounds.left &&
                        bounds.right <= rootBounds.right - 12f
                )
            }
        // Let the measured summary land before the shot; the
        // measuring card is also a true state, never a fake total.
        Thread.sleep(3_000)
        composeRule.waitForIdle()
        shot("07-storage-cache-manager.png")
    }
}
