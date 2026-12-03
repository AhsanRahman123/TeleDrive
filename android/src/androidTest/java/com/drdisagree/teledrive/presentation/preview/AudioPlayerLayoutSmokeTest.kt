package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc203 (report 82 notes 12–13) — INSTRUMENTED layout proof for the
 * restored audio player. Self-contained: fixture state/data only, no
 * network, no Telegram login. An idle ExoPlayer (no media item) drives
 * the REAL production composables, composed exactly as MediaPlayer's
 * root composes them for audio: the AudioStage (artwork region +
 * dedicated lyrics region, reserving the fixed controls band) with
 * PlayerControls over it (chips row, transport, seek — each in its
 * fixed region of the fixed-height band).
 *
 * Asserts:
 *  1. The lyrics region and every control region (chips row, transport
 *     region, seek region, the whole band) have non-intersecting
 *     bounds — the no-overlap property, on a real layout pass.
 *  2. The 8 chips of note 13 exist and appear in his exact order
 *     (by their on-screen left edges).
 *  3. A screenshot bitmap of the composed surface is captured and
 *     saved, non-blank in size.
 *
 * Run by CI's emulator job via connectedDebugAndroidTest with this
 * fully-qualified class name.
 */
@RunWith(AndroidJUnit4::class)
class AudioPlayerLayoutSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixtureLyrics = LyricsContent.fromText(
        "[00:01.00]First fixture line\n" +
            "[00:05.50]Second fixture line\n" +
            "[00:12.00]Third fixture line\n" +
            "[00:20.00]Fourth fixture line\n" +
            "[00:31.00]Fifth fixture line"
    )!!

    private fun composeAudioSurface() {
        composeRule.setContent {
            MaterialTheme {
                val context = androidx.compose.ui.platform.LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                val session = remember { PlayerSession() }
                val tokens = playerTokens(PlayerTheme.DARK, true)
                Box(modifier = Modifier.fillMaxSize()) {
                    // Production shape (MediaPlayer root, audio branch):
                    // the stage fills the screen and reserves exactly
                    // the fixed band; the controls overlay carries the
                    // band at the bottom.
                    AudioStage(
                        player = player,
                        fallbackTitle = "Fixture Song",
                        tokens = tokens,
                        playerTheme = PlayerTheme.DARK,
                        lyricsState = LyricsState.Found(fixtureLyrics),
                        lyricsVisible = true,
                        lyricsSyncOffsetMs = 0L,
                        bottomReserve = AUDIO_CONTROLS_BAND_DP.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                    PlayerControls(
                        player = player,
                        session = session,
                        visible = true,
                        audioOnly = true,
                        resizeMode = PlayerResizeMode.FIT,
                        onCycleResizeMode = {},
                        onInteraction = {},
                        playerTheme = PlayerTheme.DARK,
                        lyricsState = LyricsState.Found(fixtureLyrics),
                        lyricsVisible = true,
                        onLyricsVisibleChange = {},
                        queueItems = listOf("Fixture Song"),
                        currentQueueIndex = 0
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun lyricsRegionNeverIntersectsAnyControlRegion() {
        composeAudioSurface()

        val lyrics = boundsOf(AUDIO_LYRICS_REGION_TAG)
        val band = boundsOf(AUDIO_CONTROLS_BAND_TAG)
        val chips = boundsOf(AUDIO_CHIPS_ROW_TAG)
        val transport = boundsOf(AUDIO_TRANSPORT_REGION_TAG)
        val seek = boundsOf(AUDIO_SEEK_REGION_TAG)

        // The lyrics region sits entirely above the whole band and each
        // of its three fixed regions.
        assertTrue("lyrics $lyrics vs band $band", lyrics.bottom <= band.top)
        assertTrue("lyrics $lyrics vs chips $chips", lyrics.bottom <= chips.top)
        assertTrue("lyrics $lyrics vs transport $transport", lyrics.bottom <= transport.top)
        assertTrue("lyrics $lyrics vs seek $seek", lyrics.bottom <= seek.top)

        // The band's own regions are sequential too: chips above
        // transport above seek, inside the band.
        assertTrue("chips $chips vs transport $transport", chips.bottom <= transport.top)
        assertTrue("transport $transport vs seek $seek", transport.bottom <= seek.top)
        assertTrue("chips inside band", chips.top >= band.top && chips.bottom <= band.bottom)
        assertTrue("seek inside band", seek.top >= band.top && seek.bottom <= band.bottom)

        // The lyrics region has real height (it is a dedicated region,
        // not a collapsed strip).
        assertTrue("lyrics region height ${lyrics.height}", lyrics.height > 100f)
    }

    @Test
    fun chipsRowCarriesExactlyNote13sEightInOrder() {
        composeAudioSurface()

        val expected = audioChipOrder()
        assertEquals(8, expected.size)
        val leftEdges = expected.map { chip ->
            val bounds = boundsOf(audioChipTag(chip))
            chip to bounds.left
        }
        // Every chip exists (boundsOf fails otherwise) and the left
        // edges strictly increase in note 13's order.
        val sorted = leftEdges.sortedBy { it.second }.map { it.first }
        assertEquals("chips on screen left-to-right: $leftEdges", expected, sorted)
    }

    @Test
    fun screenshotOfTheComposedSurfaceIsCaptured() {
        composeAudioSurface()

        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("bitmap width ${bitmap.width}", bitmap.width > 0)
        assertTrue("bitmap height ${bitmap.height}", bitmap.height > 0)
        val out = File(
            composeRule.activity.getExternalFilesDir(null),
            "audio-player-layout-smoke.png"
        )
        FileOutputStream(out).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue("screenshot saved: ${out.absolutePath}", out.exists() && out.length() > 0)
    }

    private fun boundsOf(tag: String): Bounds {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        assertTrue("node with tag $tag exists", node != null)
        val rect = node!!.boundsInRoot
        return Bounds(rect.left, rect.top, rect.right, rect.bottom)
    }

    private data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val height: Float get() = bottom - top
    }
}
