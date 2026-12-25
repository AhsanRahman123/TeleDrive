package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.compose.koinInject

/**
 * vc219: the in-zip route proof for "player styles everywhere".
 * ArchiveEntryPreviewOverlay is composed DIRECTLY (it is internal for
 * this), fed a settled AUDIO entry over a real local WAV — the exact
 * shape an extracted in-zip song takes (LocalMedia over a temp file).
 *
 * - With an alternate style picked, the overlay must render the alt
 *   shell (its queue button tag exists in all three styles), its own
 *   header must stand down (the overlay's stock header — identified by
 *   its Download action — is NOT composed), and the shell's queue must
 *   be wired to the overlay pager: tapping the third queue entry must
 *   arrive at onPageSelected as index 2.
 * - With the stock style, the same entry must render the stock player
 *   (its "Sleep timer" chip), no alt shell, and the overlay header
 *   present — the pre-vc219 behaviour, byte for byte.
 *
 * The pure decision both branches read (archiveEntryUsesAltPlayer) is
 * pinned separately by ArchiveAltPlayerPolicyTest.
 */
class ArchiveAltPlayerRouteTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val queueNames = listOf("First Song.mp3", "Second Song.mp3", "Third Song.mp3")

    /** A 30-second silent WAV — long enough that no track-end event
     * can fire during a test and masquerade as a queue step. */
    private fun wavFixture(): File {
        val dir = composeRule.activity.cacheDir
        val file = File(dir, "vc219-route-fixture.wav")
        if (file.exists() && file.length() > 0L) return file
        val sampleRate = 44_100
        val seconds = 30
        val pcmBytes = sampleRate * seconds * 2 // 16-bit mono silence
        FileOutputStream(file).use { out ->
            fun ascii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
            fun u32(v: Int) = repeat(4) { out.write(v shr (8 * it) and 0xFF) }
            fun u16(v: Int) = repeat(2) { out.write(v shr (8 * it) and 0xFF) }
            ascii("RIFF"); u32(36 + pcmBytes); ascii("WAVE")
            ascii("fmt "); u32(16); u16(1); u16(1)
            u32(sampleRate); u32(sampleRate * 2); u16(2); u16(16)
            ascii("data"); u32(pcmBytes)
            out.write(ByteArray(pcmBytes))
        }
        return file
    }

    @Composable
    private fun OverlayHost(
        preview: ArchiveEntryPreview,
        pagerPosition: Int,
        playerStyle: String,
        selections: MutableList<Int>
    ) {
        // The production screens obtain the factory exactly this way;
        // for a LocalMedia entry it is never actually used (only
        // streamed content touches it), but the overlay's signature
        // requires the instance.
        val factory = koinInject<TelegramDataSourceFactory>()
        MaterialTheme {
            ArchiveEntryPreviewOverlay(
                preview = preview,
                pagerCount = queueNames.size,
                pagerPosition = pagerPosition,
                pagerResyncCount = 0,
                onPageSelected = { selections += it },
                dataSourceFactory = factory,
                onDismiss = {},
                playerStyle = playerStyle,
                queueItems = queueNames
            )
        }
    }

    @Test(timeout = 300_000)
    fun archiveAudio_alternateStyle_rendersAltShellAndQueueStepsThePager() {
        val wav = wavFixture()
        val selections = Collections.synchronizedList(mutableListOf<Int>())
        val preview = ArchiveEntryPreview.Audio(
            name = "Second Song.mp3", path = wav.absolutePath, entryIndex = 1
        )
        composeRule.setContent {
            OverlayHost(
                preview = preview,
                pagerPosition = 1,
                playerStyle = PlayerStyle.CLASSIC,
                selections = selections
            )
        }
        // The alt shell is composed (the queue affordance exists in
        // every alternate style; the stock player has no such tag).
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithTag(ALT_QUEUE_BUTTON_TAG)
                .fetchSemanticsNodes().size == 1
        }
        // The overlay's stock header stands down while the alt player
        // owns the screen: its Download action is not composed.
        composeRule.onAllNodesWithContentDescription("Download").assertCountEquals(0)
        // The pager's settle flow reports the current page once at
        // composition; that is the host's own echo, not a queue step —
        // drain it before asserting on the tap.
        composeRule.waitForIdle()
        selections.clear()
        // Queue wiring: open the queue, tap the third entry, and the
        // overlay must be asked for pager page 2 — the same
        // onPageSelected path its header steppers and side arrows use.
        composeRule.onNodeWithTag(ALT_QUEUE_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("Third Song").performClick() // vc265 queue rows show cleaned titles
        composeRule.waitForIdle()
        assertEquals(listOf(2), selections.toList())
    }

    @Test(timeout = 300_000)
    fun archiveAudio_stockStyle_rendersStockPlayerAndKeepsOverlayHeader() {
        val wav = wavFixture()
        val selections = Collections.synchronizedList(mutableListOf<Int>())
        val preview = ArchiveEntryPreview.Audio(
            name = "Second Song.mp3", path = wav.absolutePath, entryIndex = 1
        )
        composeRule.setContent {
            OverlayHost(
                preview = preview,
                pagerPosition = 1,
                playerStyle = PlayerStyle.STOCK,
                selections = selections
            )
        }
        // The stock player is composed: its controls carry the
        // "Sleep timer" chip the alternate styles do not render.
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodesWithText("Sleep timer", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithText("Sleep timer", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        // No alt shell anywhere, and the overlay header (with its
        // Download action) is present exactly as before vc219.
        composeRule.onAllNodesWithTag(ALT_QUEUE_BUTTON_TAG).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Download").assertCountEquals(1)
    }
}
