package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc237: Arc audio defect pins — the landscape two-column decision and
 * cover sizing (the cover must exist and stay bounded in landscape),
 * the seek geometry (20 dp round thumb on a 4 dp track, never the
 * Material expressive bar), and the stage-ink guarantee (chrome reads
 * on the artwork-tinted stage in every theme pairing, including the
 * dark-player-on-light-app wash-out from Pranto's vc236 screenshots).
 */
class ArcAudioLayoutTest {

    private fun argb(color: Color): Long = color.toArgb().toLong() and 0xFFFFFFFFL

    // ---- Landscape decision ----

    @Test
    fun `landscape is wider than tall`() {
        // Pranto's phone: 360x806 portrait, 806x360 landscape.
        assertFalse(arcAudioIsLandscape(360f, 806f))
        assertTrue(arcAudioIsLandscape(806f, 360f))
        // Square keeps the portrait column (cover on top).
        assertFalse(arcAudioIsLandscape(600f, 600f))
    }

    @Test
    fun `landscape cover is present and bounded`() {
        // Left half of Pranto's landscape below the top row is about
        // 380x264 dp; Arc's reference cover is ~239 dp square.
        val cover = arcAudioLandscapeCoverDp(380f, 264f)
        assertEquals(240f, cover, 0.01f)
        // Never wider than its half (less margins), never taller than
        // the pane (less breathing room) — and never the zero-height
        // collapse of the vc236 portrait column in landscape.
        assertTrue(cover > 200f)
        assertTrue(cover <= 380f - 32f)
        assertTrue(cover <= 264f - 24f)
        // A narrow split-screen half bounds by width instead.
        assertEquals(168f, arcAudioLandscapeCoverDp(200f, 400f), 0.01f)
        // Degenerate panes floor at zero, never negative.
        assertEquals(0f, arcAudioLandscapeCoverDp(20f, 10f), 0.01f)
        assertEquals(0f, arcAudioLandscapeCoverDp(0f, 0f), 0.01f)
    }

    // ---- Seek geometry ----

    @Test
    fun `seek thumb and track match arc and stay bounded`() {
        // Blueprint §1/§2: white oval thumb 20 dp, track 4 dp high.
        assertEquals(20f, ARC_AUDIO_SEEK_THUMB_DP, 0.01f)
        assertEquals(4f, ARC_AUDIO_SEEK_TRACK_DP, 0.01f)
        // The vc236 defect was an oversized vertical bar overlapping
        // the track; the thumb must stay a small round knob.
        assertTrue(ARC_AUDIO_SEEK_THUMB_DP <= 24f)
        assertTrue(ARC_AUDIO_SEEK_TRACK_DP <= 6f)
        assertTrue(ARC_AUDIO_SEEK_THUMB_DP > ARC_AUDIO_SEEK_TRACK_DP)
    }

    // ---- Stage ink guarantee ----

    @Test
    fun `dark stage keeps white chrome readable for any artwork`() {
        // Worst cases: white artwork (accentDark at its lightest) and
        // saturated artwork. The stage must stay dark and opaque.
        for (accent in listOf(Color.White, Color.Red, Color.Yellow, Color.Cyan)) {
            val accentDark = Color(
                red = accent.red * 0.45f,
                green = accent.green * 0.45f,
                blue = accent.blue * 0.45f
            )
            val stage = arcAudioBackground(Color.White, accent, accentDark)
            assertEquals("stage opaque for $accent", 1f, stage.alpha, 0.001f)
            assertTrue(
                "white content on stage for $accent: " +
                    argbContrastRatio(argb(Color.White), argb(stage)),
                argbContrastRatio(argb(Color.White), argb(stage)) >= 4.5
            )
            // Secondary ink is content at 85% alpha over the stage.
            val secondary = compositeArgbOver(
                argb(Color.White.copy(alpha = 0.85f)), argb(stage)
            )
            assertTrue(
                "white secondary on stage for $accent",
                argbContrastRatio(secondary, argb(stage)) >= 4.5
            )
        }
        // Even an out-of-contract accentDark (full white) is capped.
        val capped = arcAudioBackground(Color.White, Color.White, Color.White)
        assertTrue(argbContrastRatio(argb(Color.White), argb(capped)) >= 4.5)
    }

    @Test
    fun `light stage keeps black chrome readable for any artwork`() {
        for (accent in listOf(Color.Black, Color.Red, Color.Blue, Color.Magenta)) {
            val stage = arcAudioBackground(Color.Black, accent, Color.Black)
            assertEquals("stage opaque for $accent", 1f, stage.alpha, 0.001f)
            assertTrue(
                "black content on stage for $accent",
                argbContrastRatio(argb(Color.Black), argb(stage)) >= 4.5
            )
            val secondary = compositeArgbOver(
                argb(Color.Black.copy(alpha = 0.85f)), argb(stage)
            )
            assertTrue(
                "black secondary on stage for $accent",
                argbContrastRatio(secondary, argb(stage)) >= 4.5
            )
        }
    }

    @Test
    fun `active accent reads on both stage extremes`() {
        val darkStage = arcAudioBackground(Color.White, Color.White, Color.White)
        val lightStage = arcAudioBackground(Color.Black, Color.Black, Color.Black)
        for (stage in listOf(darkStage, lightStage, Color.Black, Color.White)) {
            val accent = arcAudioReadableAccent(stage)
            assertTrue(
                "accent on $stage: " +
                    argbContrastRatio(argb(accent), argb(stage)),
                argbContrastRatio(argb(accent), argb(stage)) >= 4.5
            )
        }
    }
}
