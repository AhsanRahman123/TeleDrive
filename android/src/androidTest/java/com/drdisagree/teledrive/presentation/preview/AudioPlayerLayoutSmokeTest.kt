package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * vc205 (report 84 note 1) — INSTRUMENTED layout proof for the audio player, extended
 * from the vc203 test. vc203's gate composed the stage WITHOUT the top
 * chrome stack, so it never saw the defect Pranto's phone showed: the
 * artwork region started at y=0, the artwork card's top ~100dp hid
 * behind the preview TopAppBar + the controls' top scrim, and only a
 * ~76dp sliver of the photo was visible. This surface therefore
 * composes a top-chrome STAND-IN of the production height (runtime
 * status-bar inset + [AUDIO_TOP_RESERVE_DP]) as an overlay sibling,
 * exactly where PreviewScreen's TopAppBar and PlayerControls' top row
 * sit in production, and pins the artwork card's bounds against it.
 *
 * Asserts:
 *  1. The artwork card is FULLY visible below the top chrome: top at
 *     the chrome's bottom edge (the art is top-anchored in its fixed
 *     region — a FIXED position), height == [AUDIO_ARTWORK_DP],
 *     width == height, bottom at or above the controls band's top,
 *     no intersection with band/chips/transport/seek.
 *  2. The band keeps the vc203 fixed shape: total height ==
 *     [AUDIO_CONTROLS_BAND_DP], each region at its fixed height,
 *     regions sequential inside the band.
 *  3. The 8 chips of note 13 exist and appear in his exact order,
 *     measured by ON-SCREEN POSITION in two passes (vc203 method).
 *  4. More-sheet cycle: tap More (content description of
 *     Res.string.player_more_controls, "More controls") → the sheet
 *     opens with its scrolling list capped at 70% of screen height →
 *     dismiss with Back → the artwork bounds are IDENTICAL (≤1px).
 *  5. Track-change invariance: recomposing with different metadata
 *     (a long two-line title; no lyrics wired — the artwork =
 *     placeholder state throughout, the idle player carries no
 *     embedded art) leaves the artwork bounds identical.
 *  6. Lyrics live ONLY in the lyrics section: no fixture line exists
 *     on the main screen; tapping the Lyrics chip opens the section
 *     and shows the line; with the section's master switch OFF
 *     (lyricsVisible = false) the chip is DISABLED and no line shows.
 *  7. Screenshots of the composed surface (main screen; sheet open)
 *     are captured and saved for the report evidence.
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

    private fun composeAudioSurface(
        fallbackTitle: String = "Fixture Song",
        lyricsVisible: Boolean = true,
        withLyrics: Boolean = true,
        // vc205 gate fix: a test that changes the "track" mid-test
        // drives it through this state instead of calling setContent
        // again (a second setContent on the same activity throws
        // "has already set content").
        titleState: androidx.compose.runtime.MutableState<String>? = null,
        withLyricsState: androidx.compose.runtime.MutableState<Boolean>? = null
    ) {
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                val session = remember { PlayerSession() }
                val tokens = playerTokens(PlayerTheme.DARK, true)
                val lyricsState = if (withLyricsState?.value ?: withLyrics) {
                    LyricsState.Found(fixtureLyrics)
                } else {
                    null
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    // Production shape (MediaPlayer root, audio branch):
                    // the stage fills the screen and reserves exactly
                    // the fixed band at the bottom and the fixed top
                    // reserve below the chrome; the controls overlay
                    // carries the band at the bottom.
                    AudioStage(
                        player = player,
                        fallbackTitle = titleState?.value ?: fallbackTitle,
                        tokens = tokens,
                        playerTheme = PlayerTheme.DARK,
                        bottomReserve = AUDIO_CONTROLS_BAND_DP.dp,
                        topReserve = AUDIO_TOP_RESERVE_DP.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Top-chrome stand-in: an overlay sibling at the
                    // production chrome's height (status-bar inset +
                    // AUDIO_TOP_RESERVE_DP), where PreviewScreen's
                    // TopAppBar + PlayerControls' top action row sit.
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .testTag(TOP_CHROME_TAG)
                    ) {
                        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        Spacer(Modifier.height(AUDIO_TOP_RESERVE_DP.dp))
                    }
                    PlayerControls(
                        player = player,
                        session = session,
                        visible = true,
                        audioOnly = true,
                        resizeMode = PlayerResizeMode.FIT,
                        onCycleResizeMode = {},
                        onInteraction = {},
                        playerTheme = PlayerTheme.DARK,
                        lyricsState = lyricsState,
                        lyricsVisible = lyricsVisible,
                        onLyricsVisibleChange = {},
                        lyricsSyncOffsetMs = 0L,
                        onLyricsSyncOffsetChange = {},
                        queueItems = listOf("Fixture Song"),
                        currentQueueIndex = 0
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun artworkIsFullyVisibleBelowTheTopChrome() {
        composeAudioSurface()

        val art = boundsOf(AUDIO_ARTWORK_TAG)
        val block = boundsOf(AUDIO_ARTWORK_BLOCK_TAG)
        val chrome = boundsOf(TOP_CHROME_TAG)
        val band = boundsOf(AUDIO_CONTROLS_BAND_TAG)
        val chips = boundsOf(AUDIO_CHIPS_ROW_TAG)
        val transport = boundsOf(AUDIO_TRANSPORT_REGION_TAG)
        val seek = boundsOf(AUDIO_SEEK_REGION_TAG)
        val dump = regionDump()
        val density = composeRule.density.density

        // The card's top clears the chrome: at or below the chrome's
        // bottom edge (2px tolerance for dp→px rounding only). This is
        // the pin vc203's gate lacked — on vc203 the card's top sat at
        // ~y=0, ~100dp INSIDE the chrome zone.
        assertTrue(
            "art top ${art.top} is inside the top chrome (chrome bottom ${chrome.bottom}) | $dump",
            art.top >= chrome.bottom - 2f
        )
        // FIXED position: the art is top-anchored in its region, so its
        // top is exactly the chrome's bottom edge — not merely
        // somewhere below it.
        assertTrue(
            "art top ${art.top} != chrome bottom ${chrome.bottom} (fixed position) | $dump",
            abs(art.top - chrome.bottom) <= 2f
        )
        // The whole card is on screen at its one fixed size.
        assertTrue(
            "art height ${art.height} != AUDIO_ARTWORK_DP px ${AUDIO_ARTWORK_DP * density} | $dump",
            abs(art.height - AUDIO_ARTWORK_DP * density) <= 2f
        )
        assertTrue("art not square: $art | $dump", abs(art.width - art.height) <= 2f)
        // …and it never reaches the controls band or any of its regions.
        assertTrue("art $art vs band $band | $dump", art.bottom <= band.top + 2f)
        assertTrue("art $art vs chips $chips | $dump", art.bottom <= chips.top + 2f)
        assertTrue("art $art vs transport $transport | $dump", art.bottom <= transport.top + 2f)
        assertTrue("art $art vs seek $seek | $dump", art.bottom <= seek.top + 2f)

        // Pairwise (design condition: NOTHING overlaps in any state):
        // the whole artwork BLOCK (card + title/artist/album) starts
        // at the card's top (top-anchored), clears the chrome, and
        // ends above the band — so no two of {chrome, card, block,
        // chips, transport, seek} intersect.
        assertTrue(
            "block top ${block.top} != art top ${art.top} (top-anchored) | $dump",
            abs(block.top - art.top) <= 2f
        )
        assertTrue("block $block vs chrome $chrome | $dump", block.top >= chrome.bottom - 2f)
        assertTrue("block $block vs band $band | $dump", block.bottom <= band.top + 2f)
        assertTrue("block $block vs chips $chips | $dump", block.bottom <= chips.top + 2f)
    }

    @Test
    fun bandKeepsItsFixedShapeBelowTheArtwork() {
        composeAudioSurface()

        val band = boundsOf(AUDIO_CONTROLS_BAND_TAG)
        val chips = boundsOf(AUDIO_CHIPS_ROW_TAG)
        val transport = boundsOf(AUDIO_TRANSPORT_REGION_TAG)
        val seek = boundsOf(AUDIO_SEEK_REGION_TAG)
        // vc257: the VOLUME region under seek.
        val volume = boundsOf(AUDIO_VOLUME_REGION_TAG)
        val dump = regionDump()
        val density = composeRule.density.density

        // The band's measured TOTAL height is the fixed contract
        // constant, padding included (the vc203 pin).
        val expectedBandPx = AUDIO_CONTROLS_BAND_DP * density
        assertTrue(
            "band height ${band.height} != AUDIO_CONTROLS_BAND_DP px $expectedBandPx | $dump",
            abs(band.height - expectedBandPx) <= 2f
        )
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
        assertTrue(
            "volume height ${volume.height} != ${AUDIO_VOLUME_REGION_DP * density} | $dump",
            abs(volume.height - AUDIO_VOLUME_REGION_DP * density) <= 2f
        )
        // The band's regions are sequential, inside the band.
        assertTrue("chips $chips vs transport $transport | $dump", chips.bottom <= transport.top)
        assertTrue("transport $transport vs seek $seek | $dump", transport.bottom <= seek.top)
        assertTrue("seek $seek vs volume $volume | $dump", seek.bottom <= volume.top)
        assertTrue("chips inside band | $dump", chips.top >= band.top && chips.bottom <= band.bottom)
        assertTrue("seek inside band | $dump", seek.top >= band.top && seek.bottom <= band.bottom)
        assertTrue("volume inside band | $dump", volume.top >= band.top && volume.bottom <= band.bottom)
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

        // Every one of the 8 chips was on screen in at least one pass.
        val seen = (firstPass + secondPass).map { it.first }.toSet()
        assertEquals("chips seen on screen across both passes | ${regionDump()}", expected.toSet(), seen)

        // Reachability: the LAST chip, scrolled into view, is
        // clickable (a toggle — clicking it is harmless here).
        composeRule.onNodeWithTag(audioChipTag(AudioChip.BACKGROUND_PLAYBACK))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
    }

    /** A text node inside the More sheet's own list subtree only. */
    private fun sheetTextNode(text: String) = composeRule.onNode(
        hasAnyAncestor(hasTestTag(AUDIO_MORE_SHEET_LIST_TAG)) and hasText(text)
    )

    @Test
    fun moreSheetCycleLeavesArtworkBoundsIdentical() {
        composeAudioSurface()
        val before = boundsOf(AUDIO_ARTWORK_TAG)

        // Open the More sheet via its top-row button (content
        // description = Res.string.player_more_controls).
        composeRule.onNodeWithContentDescription(MORE_CONTROLS_DESCRIPTION).performClick()
        composeRule.waitForIdle()

        // The sheet is open: its title shows, and its scrolling list
        // is capped at 70% of the screen height (the vc203 sheet
        // expanded to ~90% on any scroll attempt).
        composeRule.onNodeWithText(MORE_CONTROLS_DESCRIPTION).assertIsDisplayed()
        // vc205: the sheet is a modal OVERLAY — while it is open the
        // layout behind it must not move either (not only after
        // dismissal): the artwork bounds are already identical here.
        assertBoundsIdentical(
            "artwork moved while the More sheet was open",
            before,
            boundsOf(AUDIO_ARTWORK_TAG)
        )
        val list = boundsOf(AUDIO_MORE_SHEET_LIST_TAG)
        // vc205 gate fix: with the modal sheet open there are TWO
        // semantics roots (activity window + sheet window), so
        // onRoot() throws "found 2 nodes". The screen height is the
        // tallest root's height (the activity window).
        val root = composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
            .maxByOrNull { it.boundsInRoot.height }!!.boundsInRoot
        assertTrue(
            "sheet list height ${list.height} exceeds 70% of screen ${root.height} | ${regionDump()}",
            list.height <= root.height * AUDIO_MORE_SHEET_MAX_HEIGHT_FRACTION + 2f
        )
        saveFullScreenScreenshot("audio-player-sheet-open.png")

        // Reachability, FIRST row: "Playback speed" is displayed and
        // clickable — clicking it hands over to the speed sheet.
        // vc205 gate fix: the search is scoped to the sheet's own
        // subtree — the band behind the sheet carries a "Playback
        // speed" CHIP with the same text, and an unscoped text search
        // finds both nodes.
        sheetTextNode("Playback speed").assertIsDisplayed()
        sheetTextNode("Playback speed").performClick()
        composeRule.waitForIdle()
        Espresso.pressBack()
        composeRule.waitForIdle()

        // Reopen and scroll the capped list to its end: the LAST rows
        // (Lyrics toggle, Lyrics sync offset) must be reachable by
        // scrolling inside the sheet — not cut off by the cap.
        composeRule.onNodeWithContentDescription(MORE_CONTROLS_DESCRIPTION).performClick()
        composeRule.waitForIdle()
        // vc205 gate fix: the sheet opens PARTIALLY expanded (its
        // half-height state), so the list's own viewport reaches
        // below the sheet window — expand the sheet first, as a user
        // does (swipe up on its title), then scroll the list with its
        // own scroll semantics (raw swipes on the list are eaten by
        // the sheet's drag handling). performScrollToNode is the
        // deterministic route for the list half.
        composeRule.onNodeWithText(MORE_CONTROLS_DESCRIPTION)
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(AUDIO_MORE_SHEET_LIST_TAG)
            .performScrollToNode(hasText("Lyrics sync offset (all songs)"))
        composeRule.waitForIdle()
        sheetTextNode("Lyrics sync offset (all songs)").assertIsDisplayed()
        // …and the last row is clickable too: clicking hands over to
        // the offset sheet (the More sheet closes, as with the
        // Playback-speed row above) — so the ROW is gone by design;
        // what must show is the offset sheet's own title, unscoped.
        sheetTextNode("Lyrics sync offset (all songs)").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Lyrics sync offset (all songs)").assertIsDisplayed()
        Espresso.pressBack()
        composeRule.waitForIdle()

        // Back on the player: the sheet is gone and the artwork did
        // not move across the whole cycle.
        assertTrue(
            "sheet still open after Back | ${regionDump()}",
            composeRule.onAllNodesWithText(MORE_CONTROLS_DESCRIPTION)
                .fetchSemanticsNodes().isEmpty()
        )
        val after = boundsOf(AUDIO_ARTWORK_TAG)
        assertBoundsIdentical("artwork moved across the More-sheet cycle", before, after)
    }

    @Test
    fun artworkBoundsAreInvariantAcrossTrackChange() {
        // One composition; the "track change" is driven through
        // state (a second setContent on the same activity is illegal).
        val title = androidx.compose.runtime.mutableStateOf("Fixture Song")
        val withLyrics = androidx.compose.runtime.mutableStateOf(true)
        composeAudioSurface(titleState = title, withLyricsState = withLyrics)
        val first = boundsOf(AUDIO_ARTWORK_TAG)

        // A different track: a much longer title that wraps to two
        // lines. The artwork card must not move a pixel.
        title.value = "A Completely Different And Much Longer Track Title " +
            "That Wraps Onto Two Lines For Sure"
        composeRule.waitForIdle()
        val second = boundsOf(AUDIO_ARTWORK_TAG)
        assertBoundsIdentical("artwork moved across a track change", first, second)

        // No lyrics wired at all (the artwork stays the null-artwork
        // placeholder card): still the same fixed bounds.
        title.value = "Fixture Song"
        withLyrics.value = false
        composeRule.waitForIdle()
        val third = boundsOf(AUDIO_ARTWORK_TAG)
        assertBoundsIdentical("artwork moved when lyrics wiring changed", first, third)
    }

    @Test
    fun lyricsLiveOnlyInTheLyricsSection() {
        composeAudioSurface()

        // The main screen carries NO lyrics (vc204 amendment A).
        composeRule.onNodeWithText("First fixture line").assertDoesNotExist()

        // The Lyrics chip opens the lyrics section, which shows them.
        composeRule.onNodeWithTag(audioChipTag(AudioChip.LYRICS)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("First fixture line").assertIsDisplayed()
        // The section's lines are reachable through its own scroll:
        // the last fixture line is displayed too.
        composeRule.onNodeWithText("Fifth fixture line").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("First fixture line").assertDoesNotExist()
    }

    @Test
    fun lyricsChipIsDisabledWhenTheSectionMasterSwitchIsOff() {
        composeAudioSurface(lyricsVisible = false)

        // The chip keeps its exact position (first in the row) but is
        // disabled, and the section does not open.
        composeRule.onNodeWithTag(audioChipTag(AudioChip.LYRICS)).assertIsNotEnabled()
        composeRule.onNodeWithText("First fixture line").assertDoesNotExist()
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
        saveFullScreenScreenshot("audio-player-main-screen.png")
    }

    /** Whole-screen capture (includes popup windows such as the sheet). */
    private fun saveFullScreenScreenshot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation()
            .uiAutomation.takeScreenshot()
        assertTrue("full-screen screenshot $name was captured", bitmap != null)
        val out = File(composeRule.activity.getExternalFilesDir(null), name)
        FileOutputStream(out).use { stream ->
            bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue("screenshot saved: ${out.absolutePath}", out.exists() && out.length() > 0)
    }

    private fun assertBoundsIdentical(what: String, a: Bounds, b: Bounds) {
        assertTrue(
            "$what: $a vs $b | ${regionDump()}",
            abs(a.left - b.left) <= 1f && abs(a.top - b.top) <= 1f &&
                abs(a.right - b.right) <= 1f && abs(a.bottom - b.bottom) <= 1f
        )
    }

    /**
     * The chips currently ON SCREEN (non-empty clipped bounds), in
     * note 13's declared order, each with its bounds. Chips scrolled
     * fully out of the row's viewport report an empty rect (left=0,
     * width=0) and are excluded — they are measured in the other pass
     * instead.
     */
    private fun visibleChips(): List<Pair<AudioChip, Bounds>> =
        audioChipOrder().map { chip -> chip to boundsOf(audioChipTag(chip)) }
            .filter { (_, bounds) -> bounds.width > 0f && bounds.height > 0f }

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
            "art" to AUDIO_ARTWORK_TAG,
            "block" to AUDIO_ARTWORK_BLOCK_TAG,
            "chrome" to TOP_CHROME_TAG,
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


    /**
     * Checker fix: stock seek tap stale closure. A tap fires
     * change+finish in one frame; exactly one seek must commit to
     * near the tapped position (PendingScrub, like Arc), and a
     * second tap near the start seeks back.
     */
    @Test
    fun stockSeekTapCommitsSeek() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val wav = File(context.cacheDir, "stock-seek-fixture.wav")
        writeSilentWav(wav, seconds = 60)
        lateinit var player: ExoPlayer
        composeRule.runOnUiThread {
            player = ExoPlayer.Builder(context).build()
            player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(wav)))
            player.prepare()
        }
        try {
            // ExoPlayer is main-thread only: every read hops there.
            fun durationMs(): Long {
                var value = 0L
                composeRule.runOnUiThread { value = player.duration }
                return value
            }
            fun positionMs(): Long {
                var value = 0L
                composeRule.runOnUiThread { value = player.currentPosition }
                return value
            }
            val deadline = System.currentTimeMillis() + 10_000
            while (durationMs() <= 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
            assertTrue("fixture duration ${durationMs()}", durationMs() > 50_000)
            composeRule.setContent {
                MaterialTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        PlayerControls(
                            player = player,
                            session = remember { PlayerSession() },
                            visible = true,
                            audioOnly = true,
                            resizeMode = PlayerResizeMode.FIT,
                            onCycleResizeMode = {},
                            onInteraction = {},
                            playerTheme = PlayerTheme.DARK,
                            queueItems = listOf("Fixture Song"),
                            currentQueueIndex = 0
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("stock-seek").performTouchInput {
                click(Offset(width * 0.75f, height / 2f))
            }
            composeRule.waitForIdle()
            assertTrue(
                "tap seek position ${positionMs()} near 45s",
                positionMs() in 35_000L..55_000L
            )
            composeRule.onNodeWithTag("stock-seek").performTouchInput {
                click(Offset(width * 0.20f, height / 2f))
            }
            composeRule.waitForIdle()
            assertTrue(
                "tap seek back position ${positionMs()} near 12s",
                positionMs() in 2_000L..22_000L
            )
        } finally {
            composeRule.runOnUiThread { player.release() }
        }
    }

    /** Minimal 8kHz mono 16-bit silent WAV ExoPlayer can prepare. */
    private fun writeSilentWav(file: File, seconds: Int) {
        val sampleRate = 8_000
        val dataSize = sampleRate * seconds * 2
        val out = java.io.BufferedOutputStream(FileOutputStream(file))
        fun writeIntLE(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
            out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
        }
        out.write("RIFF".toByteArray()); writeIntLE(36 + dataSize)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); writeIntLE(16)
        writeShortLE(1); writeShortLE(1)
        writeIntLE(sampleRate); writeIntLE(sampleRate * 2)
        writeShortLE(2); writeShortLE(16)
        out.write("data".toByteArray()); writeIntLE(dataSize)
        out.write(ByteArray(dataSize))
        out.close()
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

    private companion object {
        /** Test-only tag of the top-chrome stand-in column. */
        const val TOP_CHROME_TAG = "audio-top-chrome-standin"

        /** Value of Res.string.player_more_controls in the default locale. */
        const val MORE_CONTROLS_DESCRIPTION = "More controls"
    }
}
