package com.drdisagree.teledrive.presentation.preview

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc265 YTM-RS composition proof, modelled on ArcPlayerStylesSmokeTest:
 * the layout is a pure renderer over AltPlayerState/Actions, so it
 * composes without a player at phone width (360x800) and landscape.
 * Evidence screenshots land in Pictures/ytmrs-evidence.
 */
class YtmRsPlayerSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var playPause = 0
        var next = 0
        var previous = 0
        var seeks = mutableListOf<Long>()
        var seeksAndPlay = mutableListOf<Long>()
        var queuePicks = mutableListOf<Int>()
    }

    private fun lyrics(): LyricsState = LyricsState.Found(
        content = LyricsContent(
            lines = listOf(
                LyricLine(20_000L, "First line here"),
                LyricLine(
                    28_000L,
                    "Daylight makes me feel like Dracula",
                    words = listOf(
                        LyricWord(28_000L, 28_600L, "Daylight "),
                        LyricWord(28_600L, 29_000L, "makes "),
                        LyricWord(29_000L, 29_300L, "me "),
                        LyricWord(29_300L, 29_700L, "feel "),
                        LyricWord(29_700L, 30_000L, "like "),
                        LyricWord(30_000L, 31_000L, "Dracula")
                    )
                ),
                LyricLine(34_000L, "In the end, I hope it's you and me"),
                LyricLine(40_000L, "Another line after that")
            ),
            synced = true
        ),
        origin = LyricsOrigin.ONLINE,
        sourceLabel = "Lyrics from LRCLIB"
    )

    private fun state(
        title: String = "Dracula (feat. JENNIE)",
        isPlaying: Boolean = false
    ): AltPlayerState = AltPlayerState(
        isPlaying = isPlaying,
        ended = false,
        buffering = false,
        positionMs = 30_400L,
        durationMs = 209_000L,
        bufferedMs = 90_000L,
        title = title,
        artist = "Tame Impala",
        album = "",
        artwork = null,
        accent = Color(0xFF5B7DA6),
        accentDark = Color(0xFF24344A),
        shuffle = false,
        repeatAll = false,
        repeatOne = false,
        speed = 1f,
        volume = 0.8f,
        sleepDeadlineMs = 0L,
        backgroundPlayback = false,
        queueItems = listOf(
            "Tame Impala - Dracula.mp3",
            "Eminem - Rap God.mp3",
            "Eminem - Godzilla.mp3"
        ),
        currentQueueIndex = 0,
        folderName = "Tina Kitsune",
        hasPrevious = true,
        hasNext = true,
        lyricsState = lyrics(),
        lyricsPositionMs = 30_400L,
        lyricsSyncOffsetMs = 0L,
        lyricsVisibleEnabled = true,
        isFavourite = false
    )

    private fun actions(counter: Counter, tokens: PlayerTokens) =
        AltPlayerActions(
            onPlayPause = { counter.playPause++ },
            onNext = { counter.next++ },
            onPrevious = { counter.previous++ },
            onSeekTo = { counter.seeks += it },
            onSeekToAndPlay = { counter.seeksAndPlay += it },
            onSeekBy = { },
            onToggleShuffle = { },
            onToggleRepeatAll = { },
            onToggleRepeatOne = { },
            onSetSpeed = { },
            onSetVolume = { },
            onSetSleepTimerMinutes = { },
            onClearSleepTimer = { },
            onToggleBackgroundPlayback = { },
            onBack = { },
            onSelectQueueItem = { counter.queuePicks += it },
            onLyricsSourcePick = { },
            lyricsSourceOptions = emptyList(),
            lyricsRomanizationLanguages = emptySet(),
            playerTheme = PlayerTheme.DARK,
            tokens = tokens,
            onToggleFavourite = { }
        )

    private fun composeYtmRs(
        counter: Counter,
        size: DpSize = DpSize(360.dp, 800.dp),
        light: Boolean = false,
        title: String = "Dracula (feat. JENNIE)"
    ) {
        composeRule.setContent {
            MaterialTheme(
                colorScheme = if (light) lightColorScheme() else darkColorScheme()
            ) {
                val tokens = playerTokens(PlayerTheme.DARK, true)
                Box(modifier = Modifier.size(size)) {
                    AltPlayerYtmRs(state(title), actions(counter, tokens))
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun nowPlayingRendersAndPlayFires() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-player").assertIsDisplayed()
        composeRule.onNodeWithText("Dracula (feat. JENNIE)").assertIsDisplayed()
        composeRule.onNodeWithTag("ytmrs-tab-Lyrics").assertIsDisplayed()
        composeRule.onNodeWithTag("ytmrs-tab-UpNext").assertIsDisplayed()
        composeRule.onNodeWithTag("ytmrs-play").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.playPause)
        saveEvidenceScreenshot("ytmrs-now-playing-dark.png")
    }

    @Test
    fun lyricsTabShowsKaraokeAndTapAgainReturnsCover() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-tab-Lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Daylight makes me feel like Dracula",
            substring = true
        ).assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-lyrics-dark.png")
        // Reverse path: tapping the open tab puts the cover back.
        composeRule.onNodeWithTag("ytmrs-tab-Lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ytmrs-play").assertIsDisplayed()
    }

    @Test
    fun upNextTabShowsQueueAndRowTapPicks() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-tab-UpNext").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("queue-row-current").assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-queue-dark.png")
        composeRule.onNodeWithTag("queue-row-1").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1), counter.queuePicks)
    }

    @Test
    fun relatedTabListsOtherQueueFilesAndTapPicks() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-tab-Related").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("You might also like").assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-related-dark.png")
        composeRule.onNodeWithTag("ytmrs-related-1").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1), counter.queuePicks)
    }

    @Test
    fun overflowMenuCarriesPrantoFeatures() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ytmrs-more-menu").assertIsDisplayed()
        composeRule.onNodeWithText("Lyrics source").assertIsDisplayed()
        composeRule.onNodeWithText("Sleep timer").assertIsDisplayed()
        composeRule.onNodeWithText("Equalizer").assertIsDisplayed()
        composeRule.onNodeWithText("Background playback").assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-menu-dark.png")
    }

    @Test
    fun seekTapCommitsSeek() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithTag("ytmrs-seek").performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()
        assertTrue("seek committed: ${counter.seeks}", counter.seeks.isNotEmpty())
        val target = counter.seeks.last()
        assertTrue(target in 80_000L..130_000L)
    }

    @Test
    fun lightThemeAndLandscapeRender() {
        val counter = Counter()
        composeYtmRs(counter, light = true)
        composeRule.onNodeWithTag("ytmrs-player").assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-now-playing-light.png")
    }

    @Test
    fun landscapeRenders() {
        val counter = Counter()
        composeYtmRs(counter, size = DpSize(800.dp, 360.dp))
        composeRule.onNodeWithTag("ytmrs-player").assertIsDisplayed()
        composeRule.onNodeWithTag("ytmrs-play").assertIsDisplayed()
        saveEvidenceScreenshot("ytmrs-landscape.png")
    }

    private fun saveEvidenceScreenshot(name: String) {
        val bitmap: Bitmap =
            composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("evidence $name captured", bitmap.width > 0)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "ytmrs-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(file.exists() && file.length() > 0)
        println("YtmRs[screenshot] $name path=${file.absolutePath}")
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ytmrs-evidence")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            )!!
            resolver.openOutputStream(uri)!!.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    }

    /**
     * vc270: header count "1/3 Tina Kitsune" (exact format), and
     * tapping a synced lyric line seeks AND plays that part.
     */
    @Test
    fun headerCountAndTapLyricLineSeeksAndPlays() {
        val counter = Counter()
        composeYtmRs(counter)
        composeRule.onNodeWithText("1/3 Tina Kitsune").assertIsDisplayed()
        composeRule.onNodeWithTag("ytmrs-tab-Lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Another line after that", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(40_000L), counter.seeksAndPlay)
        saveEvidenceScreenshot("ytmrs-lyrics-tap-count.png")
    }
}
