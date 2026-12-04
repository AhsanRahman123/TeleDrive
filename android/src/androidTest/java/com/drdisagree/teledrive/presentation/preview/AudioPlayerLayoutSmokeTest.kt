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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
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
 *     bounds — the no-overlap property, on a real layout pass. The
 *     band's measured TOTAL height must equal AUDIO_CONTROLS_BAND_DP
 *     (padding included — the contract in AudioPlayerLayout.kt), and
 *     the lyrics region must ABUT the band (no overlap, no gap beyond
 *     dp→px rounding).
 *  2. The 8 chips of note 13 exist and appear in his exact order,
 *     measured by ON-SCREEN POSITION in two passes: the chips visible
 *     before scrolling, then — after swiping the row left — the chips
 *     visible at the end of the row. (Semantics boundsInRoot is the
 *     CLIPPED bounds: a chip scrolled fully out of the row's viewport
 *     reports an empty rect at 0,0, so a single-pass sort by left edge
 *     cannot order off-screen chips — the first CI run proved exactly
 *     that, with the three off-screen chips reporting left=0.0 while
 *     the five visible chips ascended in the correct order.)
 *  3. A screenshot bitmap of the composed surface is captured and
 *     saved, non-blank in size.
 *
 * Every assertion message carries a full dump of all region and chip
 * bounds, so one CI run settles every question at once.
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
        val dump = regionDump()

        // The band's measured TOTAL height is the fixed contract
        // constant, padding included. (First CI run: the height
        // modifier sat inside the band's vertical padding, so the real
        // band was 228dp against the stage's 208dp reserve and the
        // lyrics region reached 10dp into the chips row — this pin is
        // what catches that class directly, even before any overlap.)
        val density = composeRule.density.density
        val expectedBandPx = AUDIO_CONTROLS_BAND_DP * density
        assertTrue(
            "band height ${band.height} != AUDIO_CONTROLS_BAND_DP px $expectedBandPx | $dump",
            abs(band.height - expectedBandPx) <= 2f
        )
        // Each fixed region keeps its fixed height on screen.
        assertTrue(
            "chips height ${chips.height} != ${AUDIO_CHIPS_REGION_DP * density} | $dump",
            abs(chips.height - AUDIO_CHIPS_REGION_DP * density) <= 2f
        )
        assertTrue(
            "transport height ${transport.height} != ${AUDIO_TRANSPORT_REGION_DP * density} | $dump",
            abs(transport.height - AUDIO_TRANSPORT_REGION_DP * density) <= 2f
        )
        assertTrue(
            "seek height ${seek.height} != ${AUDIO_SEEK_REGION_DP * density} | $dump",
            abs(seek.height - AUDIO_SEEK_REGION_DP * density) <= 2f
        )

        // The lyrics region sits entirely above the whole band and each
        // of its three fixed regions.
        assertTrue("lyrics $lyrics vs band $band | $dump", lyrics.bottom <= band.top)
        assertTrue("lyrics $lyrics vs chips $chips | $dump", lyrics.bottom <= chips.top)
        assertTrue("lyrics $lyrics vs transport $transport | $dump", lyrics.bottom <= transport.top)
        assertTrue("lyrics $lyrics vs seek $seek | $dump", lyrics.bottom <= seek.top)

        // …and it ABUTS the band: the calculated layout is gapless, so
        // a reserve larger than the band (a silent gap) fails here just
        // as an overlap does (2px tolerance for dp→px rounding only).
        assertTrue(
            "lyrics bottom ${lyrics.bottom} does not abut band top ${band.top} | $dump",
            abs(lyrics.bottom - band.top) <= 2f
        )

        // The band's own regions are sequential too: chips above
        // transport above seek, inside the band.
        assertTrue("chips $chips vs transport $transport | $dump", chips.bottom <= transport.top)
        assertTrue("transport $transport vs seek $seek | $dump", transport.bottom <= seek.top)
        assertTrue("chips inside band | $dump", chips.top >= band.top && chips.bottom <= band.bottom)
        assertTrue("seek inside band | $dump", seek.top >= band.top && seek.bottom <= band.bottom)

        // The lyrics region has real height (it is a dedicated region,
        // not a collapsed strip).
        assertTrue("lyrics region height ${lyrics.height} | $dump", lyrics.height > 100f)
    }

    @Test
    fun chipsRowCarriesExactlyNote13sEightInOrder() {
        composeAudioSurface()

        val expected = audioChipOrder()
        assertEquals(8, expected.size)

        // Pass 1: the chips on screen before any scrolling. Their
        // clipped left edges must strictly ascend in note 13's order,
        // and the first chip of the row must be the leftmost thing on
        // screen. (A chip scrolled fully out of the viewport reports
        // an empty bounds rect, so only chips with real on-screen area
        // take part in a pass — see visibleChips.)
        val firstPass = visibleChips()
        assertChipPassOrder("before scrolling", firstPass)
        assertEquals(
            "first chip on screen before scrolling | ${regionDump()}",
            AudioChip.LYRICS,
            firstPass.first().first
        )

        // Scroll the row to its end and measure again: the tail chips
        // must now be on screen, still strictly ascending in note 13's
        // order, with BACKGROUND_PLAYBACK among them.
        repeat(3) {
            composeRule.onNodeWithTag(AUDIO_CHIPS_ROW_TAG)
                .performTouchInput { swipeLeft() }
            composeRule.waitForIdle()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            visibleChips().any { it.first == AudioChip.BACKGROUND_PLAYBACK }
        }
        val secondPass = visibleChips()
        assertChipPassOrder("after scrolling to the end", secondPass)
        assertTrue(
            "last chip on screen after scrolling | ${regionDump()}",
            secondPass.any { it.first == AudioChip.BACKGROUND_PLAYBACK }
        )

        // Every one of the 8 chips was on screen in at least one pass
        // (existence in the semantics tree alone is not enough — a
        // chip the row could never scroll to would fail here).
        val seen = (firstPass + secondPass).map { it.first }.toSet()
        assertEquals("chips seen on screen across both passes | ${regionDump()}", expected.toSet(), seen)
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

    /**
     * The chips currently ON SCREEN (non-empty clipped bounds), in
     * note 13's declared order, each with its bounds. Chips scrolled
     * fully out of the row's viewport report an empty rect (left=0,
     * width=0) and are excluded — they are measured in the other pass
     * instead. A partially visible chip keeps its true clipped left
     * edge, which still orders correctly: chips are sequential and
     * non-overlapping, so the clipped left edges of the chips with
     * real on-screen area strictly increase along the row.
     */
    private fun visibleChips(): List<Pair<AudioChip, Bounds>> =
        audioChipOrder().map { chip -> chip to boundsOf(audioChipTag(chip)) }
            .filter { (_, bounds) -> bounds.width > 0f && bounds.height > 0f }

    /**
     * One measurement pass: the visible chips' on-screen left edges
     * must strictly ascend in note 13's order — equivalently, sorting
     * the visible chips by left edge changes nothing. If the app
     * emitted two chips swapped, their left edges would invert and
     * this fails.
     */
    private fun assertChipPassOrder(passName: String, pass: List<Pair<AudioChip, Bounds>>) {
        assertTrue("no chips on screen $passName | ${regionDump()}", pass.isNotEmpty())
        val byLeft = pass.sortedBy { it.second.left }.map { it.first }
        assertEquals(
            "chips on screen $passName, left-to-right: ${pass.map { (chip, b) -> chip to b.left }} | ${regionDump()}",
            pass.map { it.first },
            byLeft
        )
        pass.zipWithNext().forEach { (a, b) ->
            assertTrue(
                "chip left edges must strictly ascend $passName: ${a.first}@${a.second.left} then ${b.first}@${b.second.left} | ${regionDump()}",
                a.second.left < b.second.left
            )
        }
    }

    /** Full bounds dump of every region and chip, for failure messages. */
    private fun regionDump(): String {
        val regions = listOf(
            "lyrics" to AUDIO_LYRICS_REGION_TAG,
            "band" to AUDIO_CONTROLS_BAND_TAG,
            "chips" to AUDIO_CHIPS_ROW_TAG,
            "transport" to AUDIO_TRANSPORT_REGION_TAG,
            "seek" to AUDIO_SEEK_REGION_TAG
        ).joinToString(separator = "; ") { (name, tag) -> "$name=${boundsOf(tag)}" }
        val chips = audioChipOrder().joinToString(separator = "; ") { chip ->
            "$chip=${boundsOf(audioChipTag(chip))}"
        }
        return "regions[$regions] chips[$chips]"
    }

    private fun boundsOf(tag: String): Bounds {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        assertTrue("node with tag $tag exists", node != null)
        val rect = node!!.boundsInRoot
        return Bounds(rect.left, rect.top, rect.right, rect.bottom)
    }

    private data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }
}
