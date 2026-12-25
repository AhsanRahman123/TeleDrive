package com.drdisagree.teledrive.presentation.preview

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc265 YTM-RS style: failing checks written before the style existed
 * (red on c10fcf92 — no YTM_RS value, no clock, no motion constants).
 * The motion/clock numbers are ytm-rs's own (GPL-3.0, Pranto accepted
 * the licence 2026-12-25; notices kept in YtmRsPlayerLogic.kt):
 * theme SPEED 0.65 x written durations, panel tab fade 0.45 s written,
 * Now Playing panel 0.6 s written, karaoke sweep lead 0.1 / ratio 1.6,
 * lyric clock snap past 250 ms and never backwards.
 */
class YtmRsPlayerStyleTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()
    private val storeDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        storeDispatcher.close()
    }

    // ---- Style identity: exactly "YTM-RS" in Settings, alternate route ----

    @Test
    fun ytmRsStyleExistsAndIsAlternate() {
        assertEquals("YTM_RS", PlayerStyle.YTM_RS)
        assertEquals("YTM-RS", YTM_RS_STYLE_LABEL)
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.YTM_RS))
        assertTrue(PlayerStyle.isAlternate("YTM_RS"))
        // Existing styles and stock keep their routing, untouched.
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.CLASSIC))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.M3_EXPRESSIVE))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.IMMERSIVE))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.ARC))
        assertFalse(PlayerStyle.isAlternate(PlayerStyle.STOCK))
        assertFalse(PlayerStyle.isAlternate("YTM-RS"))
        assertFalse(PlayerStyle.isAlternate("not-a-style"))
        // YTM-RS is an audio style only; it never selects a video player.
        assertFalse(PlayerStyle.isArcVideo(PlayerStyle.YTM_RS))
    }

    @Test
    fun ytmRsSelectAndSwitchBackPersist() = runBlocking {
        assertEquals("", UserPreferences().playerStyle)
        val store = newStore()
        val writer = SettingsRepositoryImpl(store, IdentityCipher)
        writer.update { it.copy(playerStyle = PlayerStyle.YTM_RS) }
        val stored = withTimeout(5_000L) {
            writer.preferences.first { it.playerStyle == PlayerStyle.YTM_RS }
        }
        assertEquals(PlayerStyle.YTM_RS, stored.playerStyle)
        // A fresh repository over the same store only sees it if it
        // really round-tripped through the DataStore file.
        val reader = SettingsRepositoryImpl(store, IdentityCipher)
        assertEquals(PlayerStyle.YTM_RS, reader.preferences.first().playerStyle)
        // Switch back to another style and to stock: both persist.
        writer.update { it.copy(playerStyle = PlayerStyle.CLASSIC) }
        assertEquals(
            PlayerStyle.CLASSIC,
            writer.preferences.first { it.playerStyle == PlayerStyle.CLASSIC }
                .playerStyle
        )
        writer.update { it.copy(playerStyle = PlayerStyle.STOCK) }
        assertEquals("", writer.preferences.first().playerStyle)
        // Selecting YTM-RS never touches the video style.
        writer.update { it.copy(playerStyle = PlayerStyle.YTM_RS) }
        assertEquals("", writer.preferences.first().videoPlayerStyle)
    }

    // ---- Tabs: Up next | Lyrics swap the cover area, tap again = cover ----

    @Test
    fun ytmRsTabsSwapAndReverse() {
        assertEquals(
            listOf(YtmRsTab.UpNext, YtmRsTab.Lyrics, YtmRsTab.Related),
            ytmRsTabs()
        )
        assertEquals("Up next", ytmRsTabLabel(YtmRsTab.UpNext))
        assertEquals("Lyrics", ytmRsTabLabel(YtmRsTab.Lyrics))
        assertEquals("Related", ytmRsTabLabel(YtmRsTab.Related))
        // Related = his other queue files, original indices kept.
        assertEquals(listOf(0, 2, 3), ytmRsRelatedIndices(4, 1))
        assertEquals(emptyList<Int>(), ytmRsRelatedIndices(1, 0))
        assertEquals(emptyList<Int>(), ytmRsRelatedIndices(0, 0))
        // Distance dimming + collapse threshold (video-measured).
        assertEquals(1f, ytmRsLyricLineAlpha(0, true), 0f)
        assertTrue(ytmRsLyricLineAlpha(1, true) > ytmRsLyricLineAlpha(3, true))
        assertEquals(1f, ytmRsLyricLineAlpha(5, false), 0f)
        assertTrue(ytmRsCollapseOnRelease(120f))
        assertTrue(!ytmRsCollapseOnRelease(60f))
        assertEquals(1000, YTM_RS_COLOUR_FADE_MS)
        assertEquals(200, YTM_RS_MENU_MS)
        // Tap a tab from cover: it opens. Tap the open tab: cover returns.
        assertEquals(YtmRsTab.Lyrics, ytmRsTabAfterTap(YtmRsTab.Art, YtmRsTab.Lyrics))
        assertEquals(YtmRsTab.Art, ytmRsTabAfterTap(YtmRsTab.Lyrics, YtmRsTab.Lyrics))
        assertEquals(YtmRsTab.UpNext, ytmRsTabAfterTap(YtmRsTab.Lyrics, YtmRsTab.UpNext))
        assertEquals(YtmRsTab.Art, ytmRsTabAfterTap(YtmRsTab.UpNext, YtmRsTab.UpNext))
    }

    // ---- Lyric clock: never backwards, ease, snap past 250 ms ----

    @Test
    fun lyricClockNeverStepsBackWhilePlaying() {
        val clock = YtmRsLyricClock()
        val a = clock.tick(posMs = 10_000L, playing = true, nowMs = 100_000L, speed = 1f)
        val b = clock.tick(posMs = 10_000L, playing = true, nowMs = 100_016L, speed = 1f)
        val c = clock.tick(posMs = 9_990L, playing = true, nowMs = 100_032L, speed = 1f)
        assertTrue(b >= a)
        assertTrue(c >= b)
        // A seek snaps at once, in either direction.
        assertEquals(
            50_000L,
            clock.tick(posMs = 50_000L, playing = true, nowMs = 100_050L, speed = 1f)
        )
        assertEquals(
            5_000L,
            clock.tick(posMs = 5_000L, playing = true, nowMs = 100_066L, speed = 1f)
        )
    }

    @Test
    fun lyricClockKeepsUpAtSpeedAndPausesStill() {
        val clock = YtmRsLyricClock()
        var shown = 0L
        // 600 frames at 60 fps, song running at 2x: shown tracks truth.
        for (i in 0 until 600) {
            val tMs = i * 16L
            shown = clock.tick(
                posMs = 10_000L + tMs * 2L,
                playing = true,
                nowMs = 100_000L + tMs,
                speed = 2f
            )
        }
        val truth = 10_000L + 599L * 16L * 2L
        assertTrue("shown=$shown truth=$truth", kotlin.math.abs(truth - shown) < 40L)
        // Paused: the shown position is the position, no drift.
        assertEquals(
            truth,
            clock.tick(posMs = truth, playing = false, nowMs = 200_000L, speed = 2f)
        )
    }

    @Test
    fun extrapolatedPositionIsCappedAndLatencyCorrected() {
        // 100 ms publish, extrapolated by wall time, capped at 250 ms.
        assertEquals(10_100L, ytmRsExtrapolatedMs(10_000L, elapsedMs = 100L, speed = 1f))
        assertEquals(10_250L, ytmRsExtrapolatedMs(10_000L, elapsedMs = 900L, speed = 1f))
        assertEquals(10_200L, ytmRsExtrapolatedMs(10_000L, elapsedMs = 100L, speed = 2f))
        // Latency: output buffer + 10 ms device period + limiter lookahead.
        assertEquals(50L, ytmRsLyricLatencyMs(bufferMs = 40L, limiterLookaheadMs = 0L))
        assertEquals(65L, ytmRsLyricLatencyMs(bufferMs = 40L, limiterLookaheadMs = 15L))
        assertEquals(10L, ytmRsLyricLatencyMs(bufferMs = 0L, limiterLookaheadMs = 0L))
    }

    // ---- Word sweep: lead 10% of the word, over 1.6x its duration ----

    @Test
    fun wordSweepFollowsYtmRsLeadAndRatio() {
        // Word 1000..2000 (dur 1000): p = (e + 100) / 1600.
        assertEquals(0f, ytmRsWordSweepP(startMs = 1000L, endMs = 2000L, posMs = 900L), 0.001f)
        assertEquals(
            (0f + 100f) / 1600f,
            ytmRsWordSweepP(1000L, 2000L, 1000L), 0.001f
        )
        assertEquals(
            (500f + 100f) / 1600f,
            ytmRsWordSweepP(1000L, 2000L, 1500L), 0.001f
        )
        assertEquals(1f, ytmRsWordSweepP(1000L, 2000L, 2600L), 0.001f)
        // Fast word (Rap God pace, 120 ms): still partial mid-word.
        val mid = ytmRsWordSweepP(1000L, 1120L, 1060L)
        assertTrue(mid > 0f && mid < 1f)
        // Degenerate word never divides by zero.
        assertEquals(1f, ytmRsWordSweepP(1000L, 1000L, 1000L), 0.001f)
        assertEquals(0f, ytmRsWordSweepP(1000L, 1000L, 999L), 0.001f)
        // Gradient ramp edges move across the word box as p goes 0 -> 1.
        val (lo0, hi0) = ytmRsSweepRamp(0f)
        val (lo1, hi1) = ytmRsSweepRamp(1f)
        assertTrue(lo1 > lo0 && hi1 > hi0)
        assertTrue(hi0 > lo0)
    }

    // ---- Motion constants: written durations x 0.65, cubic easings ----

    @Test
    fun motionConstantsMatchYtmRs() {
        assertEquals(0.65f, YTM_RS_ANIM_SPEED_FACTOR, 0.001f)
        // Panel tab switch: video-measured 100-200 ms fade.
        assertEquals(180, YTM_RS_PANEL_FADE_MS)
        // Now Playing panel open/close: 600 ms written -> 390 ms.
        assertEquals(390, YTM_RS_NP_PANEL_MS)
        // Header show/hide 300 -> 195; extras 200 -> 130.
        assertEquals(195, YTM_RS_HEADER_MS)
        assertEquals(130, YTM_RS_HEADER_EXTRAS_MS)
        // Pressed glyph alpha (mobile.rs buttons): 0.55.
        assertEquals(0.55f, YTM_RS_PRESS_ALPHA, 0.001f)
        // Cubic ease-out: endpoints exact, fast start, no overshoot.
        assertEquals(0f, ytmRsEaseOut(0f), 0.001f)
        assertEquals(1f, ytmRsEaseOut(1f), 0.001f)
        assertEquals(0.875f, ytmRsEaseOut(0.5f), 0.001f)
        assertTrue(ytmRsEaseOut(0.25f) > 0.25f)
        // Panel cross-fade: incoming waits for the first 35%, outgoing
        // is gone by 55% (nowplaying.rs tab switch).
        assertEquals(0f, ytmRsPanelIncomingAlpha(0.2f), 0.001f)
        assertEquals(1f, ytmRsPanelIncomingAlpha(1f), 0.001f)
        assertEquals(1f, ytmRsPanelOutgoingAlpha(0f), 0.001f)
        assertEquals(0f, ytmRsPanelOutgoingAlpha(0.55f), 0.001f)
        assertEquals(0f, ytmRsPanelOutgoingAlpha(1f), 0.001f)
    }

    // ---- Frame budget + cache budgets + generation counters ----

    @Test
    fun frameBudgetStatesMatchYtmRs() {
        assertEquals(0, ytmRsFrameIntervalMs(YtmRsFrameState.PausedOrHidden))
        assertEquals(250, ytmRsFrameIntervalMs(YtmRsFrameState.Buffering))
        assertEquals(100, ytmRsFrameIntervalMs(YtmRsFrameState.BrowseStill))
        assertEquals(33, ytmRsFrameIntervalMs(YtmRsFrameState.NowPlaying))
        assertEquals(16, ytmRsFrameIntervalMs(YtmRsFrameState.LyricSweep))
        // The state picker: sweep only while a word is filling.
        assertEquals(
            YtmRsFrameState.PausedOrHidden,
            ytmRsFrameState(playing = false, buffering = false, lyricSweeping = true, nowPlaying = true)
        )
        assertEquals(
            YtmRsFrameState.LyricSweep,
            ytmRsFrameState(playing = true, buffering = false, lyricSweeping = true, nowPlaying = true)
        )
        assertEquals(
            YtmRsFrameState.NowPlaying,
            ytmRsFrameState(playing = true, buffering = false, lyricSweeping = false, nowPlaying = true)
        )
        assertEquals(
            YtmRsFrameState.Buffering,
            ytmRsFrameState(playing = true, buffering = true, lyricSweeping = false, nowPlaying = true)
        )
    }

    @Test
    fun glassAndBackdropBudgetsAreBounded() {
        // Backdrop art is a 64x64 texture, once per song.
        assertEquals(64, YTM_RS_BACKDROP_PX)
        assertEquals(64L * 64L * 4L, ytmRsBackdropBytes())
        // Glass blur starts at half resolution over the panel region only:
        // a 360x800dp panel at density 2 is 720x1600 px -> 360x800 texels.
        assertEquals(
            360L * 800L * 4L,
            ytmRsGlassTextureBytes(panelWidthPx = 720, panelHeightPx = 1600)
        )
        assertTrue(
            ytmRsGlassTextureBytes(720, 1600) < 2L * 1024L * 1024L
        )
        // Hard cache budgets exist and are the ytm-rs numbers.
        assertEquals(64L * 1024L * 1024L, YTM_RS_TEXTURE_BUDGET_BYTES)
        assertEquals(32L * 1024L * 1024L, YTM_RS_ENCODED_BUDGET_BYTES)
    }

    @Test
    fun generationCounterDropsStaleWork() {
        val gen = YtmRsGeneration()
        val first = gen.next()
        assertTrue(gen.isCurrent(first))
        val second = gen.next()
        assertFalse(gen.isCurrent(first))
        assertTrue(gen.isCurrent(second))
    }

    // ---- Mini geometry (mobile.rs): 64dp bar, 48 cover, 2dp progress ----

    @Test
    fun miniGeometryMatchesMobileRs() {
        assertEquals(64f, YTM_RS_MINI_HEIGHT_DP, 0.001f)
        assertEquals(48f, YTM_RS_MINI_COVER_DP, 0.001f)
        assertEquals(8f, YTM_RS_MINI_COVER_RADIUS_DP, 0.001f)
        assertEquals(2f, YTM_RS_MINI_PROGRESS_DP, 0.001f)
        assertEquals(48f, YTM_RS_TOUCH_TARGET_DP, 0.001f)
        // Player cluster under the cover/panel (mobile.rs PLAYER_H).
        assertEquals(268f, YTM_RS_PLAYER_CLUSTER_DP, 0.001f)
        // Big white circle play: 68dp diameter, 72dp target.
        assertEquals(68f, YTM_RS_PLAY_CIRCLE_DP, 0.001f)
    }

    private fun newStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(storeDispatcher + SupervisorJob()).also { scopes += it }
        ) {
            File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
        }

    private object IdentityCipher : CredentialCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }
}
