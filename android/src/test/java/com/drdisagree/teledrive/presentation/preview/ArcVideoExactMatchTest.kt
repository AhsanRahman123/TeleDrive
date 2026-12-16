package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.ARGB_BLACK
import com.drdisagree.teledrive.domain.model.ARGB_WHITE
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * vc239 slice A: Arc video exact-match (diagnosis
 * vc238-arc-video-opacity-diagnosis.md) + Night Mode removal.
 * Arc video chrome is fixed dark in every form: no scrim plateau,
 * whisper gradient caps only, white outline glyphs + shadow,
 * translucent pill. Sheets/More keep their forms (ArcVideoChromeTest).
 */
class ArcVideoExactMatchTest {

    private fun argb(color: Color): Long = color.toArgb().toLong() and 0xFFFFFFFFL

    // ---- Pixel alpha caps: no fog, no plateau, either orientation ----

    @Test
    fun whisperGradientCapsAndNoPlateau() {
        // Caps from the diagnosis: top 0.32 over 72dp, bottom 0.38
        // over 132dp, both orientations, all forms. A restored 0.83
        // plateau scrim (planted) must turn this red.
        assertTrue("top cap", ArcVideoExact.whisperTopAlpha <= 0.32f)
        assertTrue("bottom cap", ArcVideoExact.whisperBottomAlpha <= 0.38f)
        assertEquals(72f, ArcVideoExact.whisperTopHeightDp, 0.001f)
        assertEquals(132f, ArcVideoExact.whisperBottomHeightDp, 0.001f)
        for (fromTop in listOf(true, false)) {
            val cap = if (fromTop) 0.32f else 0.38f
            val height = if (fromTop) 72f else 132f
            var previous = Float.MAX_VALUE
            var d = 0f
            while (d <= height + 40f) {
                val alpha = ArcVideoExact.whisperAlphaAt(fromTop, d)
                assertTrue("alpha $alpha <= cap $cap at $d fromTop=$fromTop", alpha <= cap + 0.001f)
                assertTrue("strictly fading, no plateau at $d fromTop=$fromTop",
                    d == 0f || d > height || alpha < previous)
                if (d >= height) assertEquals("zero past whisper $d", 0f, alpha, 0.001f)
                previous = alpha
                d += 4f
            }
        }
        // Mid-frame is untouched in both orientations: portrait
        // 360x806 and landscape 806x360, sampled at 50% height.
        for (height in listOf(806f, 360f)) {
            val mid = height / 2f
            assertEquals(0f, ArcVideoExact.whisperAlphaAt(true, mid), 0.001f)
            assertEquals(0f, ArcVideoExact.whisperAlphaAt(false, height - mid), 0.001f)
        }
    }

    @Test
    fun sampledRowsStayNearBareFrameOutsideWhisper() {
        // Diagnosis pixel test, pure-math form: composite the whisper
        // over white / mid-grey / black frames at 10/25/50/75/90%
        // height; outside the whisper bands the row must equal the
        // bare frame, inside it may darken by at most the cap.
        val frames = listOf(ARGB_WHITE, 0xFF808080L, ARGB_BLACK)
        for ((width, height) in listOf(360f to 806f, 806f to 360f)) {
            for (fraction in listOf(0.10f, 0.25f, 0.50f, 0.75f, 0.90f)) {
                val y = height * fraction
                val alpha = maxOf(
                    ArcVideoExact.whisperAlphaAt(true, y),
                    ArcVideoExact.whisperAlphaAt(false, height - y)
                )
                val cap = when {
                    y < 72f -> 0.32f
                    height - y < 132f -> 0.38f
                    else -> 0f
                }
                assertTrue(
                    "row y=$y h=$height alpha=$alpha cap=$cap",
                    alpha <= cap + 0.001f
                )
                for (frame in frames) {
                    val shown = compositeArgbOver(
                        (alpha * 255).toLong() shl 24, frame
                    )
                    if (cap == 0f) assertEquals("bare frame row", frame, shown)
                }
            }
            assertTrue(width > 0f)
        }
    }

    // ---- Fixed Arc-dark chrome tokens --------------------------------

    @Test
    fun fixedChromeTokensMatchArc() {
        assertEquals(Color.White, ArcVideoExact.glyph)
        assertEquals(0.60f, ArcVideoExact.filename.alpha, 0.001f)
        assertEquals(13f, ArcVideoExact.filenameSp, 0.001f)
        assertEquals(0.65f, ArcVideoExact.times.alpha, 0.001f)
        assertEquals(13f, ArcVideoExact.timesSp, 0.001f)
        // Translucent pill: black alpha ~0.52, radius 14, divider 0.15.
        assertEquals(Color.Black.copy(alpha = 0.52f), ArcVideoExact.pill)
        assertEquals(14f, ArcVideoExact.pillRadiusDp, 0.001f)
        assertEquals(0.15f, ArcVideoExact.divider.alpha, 0.001f)
        // Thin seek: 2dp track, 18dp plain thumb, inactive white 0.4.
        assertEquals(2f, ArcVideoExact.seekTrackDp, 0.001f)
        assertEquals(18f, ArcVideoExact.seekThumbDp, 0.001f)
        assertEquals(0.40f, ArcVideoExact.seekInactive.alpha, 0.001f)
        // Icon shadow + control/rail geometry.
        assertEquals(0.45f, ArcVideoExact.iconShadow.alpha, 0.001f)
        assertEquals(52f, ArcVideoExact.controlPitchDp, 0.001f)
        assertEquals(44f, ArcVideoExact.railPitchDp, 0.001f)
        assertEquals(28f, ArcVideoExact.railTopDp, 0.001f)
    }

    @Test
    fun brightFrameGlyphAndAccentReadWithShadowAndWhisper() {
        // Worst case: pure white frame. The glyph edge sits on its
        // black 0.45 shadow over the whisper-darkened frame; that
        // effective backing must give >= 3:1 for white and accent.
        for (whisper in listOf(ArcVideoExact.whisperTopAlpha, ArcVideoExact.whisperBottomAlpha)) {
            val darkened = compositeArgbOver((whisper * 255).toLong() shl 24, ARGB_WHITE)
            val shadowed = compositeArgbOver(argb(ArcVideoExact.iconShadow), darkened)
            assertTrue(
                "white glyph on bright frame whisper=$whisper",
                argbContrastRatio(ARGB_WHITE, shadowed) >= 3.0
            )
            assertTrue(
                "accent glyph on bright frame whisper=$whisper",
                argbContrastRatio(argb(ArcVideoExact.accent), shadowed) >= 3.0
            )
            // Filename/times grey carries the same text shadow, so
            // its edge reads against the shadowed backing.
            val filenameShown = compositeArgbOver(argb(ArcVideoExact.filename), darkened)
            assertTrue(
                "filename on bright frame whisper=$whisper",
                argbContrastRatio(filenameShown, shadowed) >= 3.0
            )
            val timesShown = compositeArgbOver(argb(ArcVideoExact.times), darkened)
            assertTrue(
                "times on bright frame whisper=$whisper",
                argbContrastRatio(timesShown, shadowed) >= 3.0
            )
        }
        // Dark frame: white glyph and grey filename read directly.
        assertTrue(argbContrastRatio(ARGB_WHITE, ARGB_BLACK) >= 4.5)
        val filenameOnBlack = compositeArgbOver(argb(ArcVideoExact.filename), ARGB_BLACK)
        assertTrue(argbContrastRatio(filenameOnBlack, ARGB_BLACK) >= 4.5)
        // Pill translucency: frame colour shows through (not opaque,
        // not white in any form).
        val pillOnWhite = compositeArgbOver(argb(ArcVideoExact.pill), ARGB_WHITE)
        val pillOnBlack = compositeArgbOver(argb(ArcVideoExact.pill), ARGB_BLACK)
        assertTrue("pill shows frame", pillOnWhite != pillOnBlack)
        assertTrue(
            "white transport glyph on pill over white frame",
            argbContrastRatio(ARGB_WHITE, pillOnWhite) >= 3.0
        )
    }

    // ---- Landscape top row: rotate clears the gesture strip ----------

    @Test
    fun landscapeTopRowInsetsClearNavStripBothDirections() {
        val width = 806f
        val button = 48f
        // Rotation A: gesture strip on the right (nav end inset 48).
        val (startA, endA) = ArcVideoExact.topRowInsetsDp(
            landscape = true, navStartDp = 0f, navEndDp = 48f
        )
        val rotateRightEdgeA = width - endA
        assertTrue(
            "rotate fully left of right strip: edge=$rotateRightEdgeA",
            rotateRightEdgeA <= width - 48f
        )
        assertTrue("rotate reachable width", rotateRightEdgeA - button >= width - 48f - endA)
        assertEquals(12f, startA, 0.001f)
        // Rotation B: strip on the left (nav start inset 48); back
        // clears it and rotate keeps the plain 12dp end inset.
        val (startB, endB) = ArcVideoExact.topRowInsetsDp(
            landscape = true, navStartDp = 48f, navEndDp = 0f
        )
        assertTrue("back fully right of left strip: start=$startB", startB >= 48f)
        assertEquals(12f, endB, 0.001f)
        // Both strips reported (some devices): both sides inset.
        val (startC, endC) = ArcVideoExact.topRowInsetsDp(true, 24f, 24f)
        assertEquals(36f, startC, 0.001f)
        assertEquals(36f, endC, 0.001f)
        // Portrait unchanged: plain 12dp both sides.
        val (startP, endP) = ArcVideoExact.topRowInsetsDp(false, 0f, 48f)
        assertEquals(12f, startP, 0.001f)
        assertEquals(12f, endP, 0.001f)
    }

    // ---- Night Mode: gone everywhere in Arc players ------------------

    @Test
    fun nightModeAbsentFromArcPlayersAndSession() {
        val roots = listOf(
            File("src/main/java/com/drdisagree/teledrive/presentation/preview"),
            File("android/src/main/java/com/drdisagree/teledrive/presentation/preview")
        )
        val dir = roots.firstOrNull { it.isDirectory }
            ?: error("preview sources not found from ${File(".").absolutePath}")
        // Video + audio Arc layouts, the stage overlay owner and the
        // session state: no cell, no slider, no dim state anywhere.
        // A re-added Night cell (planted) must turn this red.
        for (name in listOf(
            "ArcVideoPlayerLayout.kt",
            "ArcAudioPlayerLayout.kt",
            "MediaPlayer.kt",
            "PlayerSession.kt"
        )) {
            val text = File(dir, name).readText()
            for (needle in listOf("Night Mode", "nightDim", "arcNightDim")) {
                assertFalse("$name must not contain '$needle'", text.contains(needle))
            }
        }
    }

    @Test
    fun moreGridReflowsWithoutNightCell() {
        // 13 cells after removal (was 14 with Night): rows 4/4/4/1,
        // last row spacer-filled to the same 4-column width, no hole
        // where Night sat (row 1 keeps Background/Floating/EQ/Timer
        // contiguous — pinned by the androidTest cell inventory).
        val rows = arcMoreGridRowSizes(cellCount = 13, columns = 4)
        assertEquals(listOf(4, 4, 4, 1), rows)
        assertEquals(listOf(4, 4, 4, 2), arcMoreGridRowSizes(14, 4))
        assertEquals(emptyList<Int>(), arcMoreGridRowSizes(0, 4))
        assertTrue(abs(rows.sum() - 13) == 0)
    }
}
