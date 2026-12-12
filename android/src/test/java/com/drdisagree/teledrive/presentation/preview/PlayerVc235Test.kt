package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.ARGB_BLACK
import com.drdisagree.teledrive.domain.model.ARGB_WHITE
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import com.drdisagree.teledrive.domain.model.glyphReadsOnAnyScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc235 items 3/4/5/9 host tests: the contrast guarantee across the whole
 * theme x pill x backing matrix, pinch-zoom transform math, the verified
 * speed committer, and the NextLib Main-10 route/recovery decisions.
 */
class PlayerVc235Test {

    private fun argb(color: Color): Long = color.toArgb().toLong() and 0xFFFFFFFFL

    // ---- item 4: contrast guarantee -------------------------------------

    @Test fun everyThemePillBackingComboReadsOnWhiteAndBlack() {
        val schemes = listOf(lightColorScheme(), darkColorScheme())
        for (scheme in schemes) {
            for (theme in PlayerTheme.entries) {
                for (pill in listOf(true, false)) {
                    for (backing in PlayerBackingStrength.entries) {
                        val tokens = PlayerTokens.forModeAndPill(theme, pill, scheme, backing)
                        val where = "$theme pill=$pill backing=$backing scheme=$scheme"
                        assertTrue(
                            "content on disc $where",
                            glyphReadsOnAnyScene(argb(tokens.content), argb(tokens.discSurface))
                        )
                        assertTrue(
                            "content on surface $where",
                            glyphReadsOnAnyScene(argb(tokens.content), argb(tokens.surface))
                        )
                        assertTrue(
                            "content on top scrim $where",
                            glyphReadsOnAnyScene(argb(tokens.content), argb(tokens.scrimTop))
                        )
                        assertTrue(
                            "content on bottom scrim $where",
                            glyphReadsOnAnyScene(argb(tokens.content), argb(tokens.scrimBottom))
                        )
                        // Active state: glyph on near-opaque accent.
                        assertTrue(
                            "onAccent $where",
                            argbContrastRatio(argb(tokens.onAccent), argb(tokens.accent)) >= 4.5
                        )
                        // Glass stays glass: translucent, never a solid block
                        // (plain light surface is the one opaque form).
                        if (pill) {
                            assertTrue("glass translucent $where", tokens.surface.alpha < 0.95f)
                            assertTrue("glass present $where", tokens.surface.alpha > 0.4f)
                        }
                    }
                }
            }
        }
    }

    @Test fun explicitIconColourIsGuardedAgainstTheTrap() {
        val scheme = lightColorScheme()
        // Black icon requested on dark glass: must fall back, not vanish.
        val darkGlass = PlayerTokens.forModeAndPill(PlayerTheme.DARK, true, scheme)
        val guarded = guardedGlyphColor(Color.Black, darkGlass.discSurface, darkGlass.content)
        assertTrue(glyphReadsOnAnyScene(argb(guarded), argb(darkGlass.discSurface)))
        // White icon on light glass: same guard the other way.
        val lightGlass = PlayerTokens.forModeAndPill(PlayerTheme.LIGHT, true, scheme)
        val guardedLight = guardedGlyphColor(Color.White, lightGlass.discSurface, lightGlass.content)
        assertTrue(glyphReadsOnAnyScene(argb(guardedLight), argb(lightGlass.discSurface)))
    }

    @Test fun customColoursCannotRecreateTheTrap() {
        val scheme = darkColorScheme()
        // Hostile picks: white surface + white icon in the dark form.
        val custom = mapOf(
            "dark.surface" to ARGB_WHITE,
            "dark.icon" to ARGB_WHITE,
            "dark.accent" to ARGB_WHITE
        )
        val tokens = PlayerTokens.forModeAndPill(
            PlayerTheme.DARK, true, scheme, PlayerBackingStrength.SOFT, custom
        )
        assertTrue(glyphReadsOnAnyScene(argb(tokens.content), argb(tokens.discSurface)))
        assertTrue(argbContrastRatio(argb(tokens.onAccent), argb(tokens.accent)) >= 4.5)
        assertTrue(tokens.surface.alpha <= 0.88f)
    }

    @Test fun autoFollowsAppScheme() {
        assertEquals(
            PlayerTheme.LIGHT,
            resolvePlayerTheme(PlayerTheme.AUTO, lightColorScheme())
        )
        assertEquals(
            PlayerTheme.DARK,
            resolvePlayerTheme(PlayerTheme.AUTO, darkColorScheme())
        )
        assertEquals(
            PlayerTheme.DARK,
            resolvePlayerTheme(PlayerTheme.TRANSPARENT, lightColorScheme())
        )
    }

    // ---- item 9: pinch zoom math -----------------------------------------

    @Test fun pinchKeepsFocalPointUnderCentroid() {
        val stageW = 1000f
        val stageH = 600f
        // Centroid off-centre; picture point under it must stay under it.
        val centroidX = 200f
        val centroidY = -100f
        val result = pinchZoomTransform(
            state = PinchZoomState.Identity,
            centroidX = centroidX,
            centroidY = centroidY,
            panX = 0f,
            panY = 0f,
            zoomChange = 2f,
            stageWidth = stageW,
            stageHeight = stageH,
            contentWidth = stageW,
            contentHeight = stageH
        )
        assertEquals(2f, result.scale, 0.001f)
        // Picture point p (stage-centre coords at scale 1) renders at
        // p*scale + offset; the point that was under the centroid is
        // p = centroid, so centroid*2 + offset must equal centroid.
        assertEquals(centroidX, centroidX * result.scale + result.offsetX, 0.5f)
        assertEquals(centroidY, centroidY * result.scale + result.offsetY, 0.5f)
    }

    @Test fun pinchClampsScaleAndResetIsExact() {
        val zoomed = pinchZoomTransform(
            PinchZoomState.Identity, 0f, 0f, 0f, 0f, 10f,
            1000f, 600f, 1000f, 600f
        )
        assertEquals(PINCH_ZOOM_MAX_SCALE, zoomed.scale, 0.001f)
        val back = pinchZoomTransform(
            zoomed, 100f, 50f, 0f, 0f, 0.01f,
            1000f, 600f, 1000f, 600f
        )
        assertEquals(PinchZoomState.Identity, back)
        assertFalse(back.isZoomed)
    }

    @Test fun panBoundsKeepPictureCoveringStage() {
        val state = PinchZoomState(scale = 2f, offsetX = 0f, offsetY = 0f)
        val panned = pinchZoomPan(state, 5000f, -5000f, 1000f, 600f, 1000f, 600f)
        // Scaled content 2000x1200 in 1000x600 stage: max offset 500/300.
        assertEquals(500f, panned.offsetX, 0.001f)
        assertEquals(-300f, panned.offsetY, 0.001f)
    }

    @Test fun letterboxAxisStaysCentred() {
        // 16:9 picture FIT in a square stage: content 1000x562.5.
        val (contentW, contentH) = displayedContentSize(
            1000f, 1000f, 1920, 1080, PlayerResizeMode.FIT
        )
        assertEquals(1000f, contentW, 0.5f)
        assertEquals(562.5f, contentH, 0.5f)
        // Zoom 1.5: scaled height 843 < stage 1000, so Y stays centred.
        val result = pinchZoomTransform(
            PinchZoomState.Identity, 0f, 300f, 0f, 200f, 1.5f,
            1000f, 1000f, contentW, contentH
        )
        assertEquals(0f, result.offsetY, 0.001f)
    }

    // ---- item 5: verified speed commit -----------------------------------

    @Test fun speedCommitVerifiesReadBack() {
        var session = 1f
        var player = 1f
        val committer = SpeedCommitter(
            writeSession = { session = it },
            writePlayer = { value -> player = value; player }
        )
        val result = committer.commit(1.5f)
        assertTrue(result.applied)
        assertEquals(1.5f, session, 0.001f)
        assertEquals(1.5f, player, 0.001f)
    }

    @Test fun speedCommitRetriesOnceThenRevertsSessionToTruth() {
        var session = 1f
        var writes = 0
        val flaky = SpeedCommitter(
            writeSession = { session = it },
            writePlayer = { value ->
                writes++
                if (writes == 1) 1f else value
            }
        )
        assertTrue(flaky.commit(2f).applied)
        assertEquals(2, writes)

        session = 1f
        val dead = SpeedCommitter(
            writeSession = { session = it },
            writePlayer = { 1f }
        )
        val result = dead.commit(2f)
        assertFalse(result.applied)
        // Label must show what is actually playing, never the dead request.
        assertEquals(1f, session, 0.001f)
        assertEquals(1f, result.actual, 0.001f)
    }

    // ---- item 3: Main-10 route + recovery --------------------------------

    @Test fun extensionOutranksNoDecoderError() {
        val eightBitOnly = listOf(
            DecoderCandidate("c2.qti.hevc.decoder", isSoftware = false, supportsMain10 = false)
        )
        assertEquals(
            HevcPlaybackRoute.NO_MAIN10_DECODER,
            decideHevcRoute(isMain10 = true, candidates = eightBitOnly)
        )
        assertEquals(
            HevcPlaybackRoute.SOFTWARE_EXTENSION_MAIN10,
            decideHevcRoute(
                isMain10 = true,
                candidates = eightBitOnly,
                softwareExtensionAvailable = true
            )
        )
    }

    @Test fun hardwareMain10StillWinsOverExtension() {
        val hardware = listOf(
            DecoderCandidate("c2.qti.hevc.decoder", isSoftware = false, supportsMain10 = true)
        )
        assertEquals(
            HevcPlaybackRoute.HARDWARE_MAIN10,
            decideHevcRoute(
                isMain10 = true,
                candidates = hardware,
                softwareExtensionAvailable = true
            )
        )
        // Forced software (watchdog) goes to the extension, not the error.
        assertEquals(
            HevcPlaybackRoute.SOFTWARE_EXTENSION_MAIN10,
            decideHevcRoute(
                isMain10 = true,
                candidates = hardware,
                forceSoftware = true,
                softwareExtensionAvailable = true
            )
        )
        assertEquals(
            HevcPlaybackRoute.DEFAULT,
            decideHevcRoute(
                isMain10 = false,
                candidates = hardware,
                softwareExtensionAvailable = true
            )
        )
    }

    @Test fun decoderRecoveryRebuildsOnceOnly() {
        assertEquals(
            DecoderRecoveryAction.REBUILD_PREFER_EXTENSION,
            decoderRecoveryAction(alreadyRecovered = false)
        )
        assertEquals(
            DecoderRecoveryAction.SHOW_CODEC_ERROR,
            decoderRecoveryAction(alreadyRecovered = true)
        )
    }

    @Test fun compositeAndContrastHelpers() {
        // 50% black over white is mid grey; white on it is ~3.9:1.
        val grey = compositeArgbOver(0x80000000L, ARGB_WHITE)
        val ratio = argbContrastRatio(ARGB_WHITE, grey)
        assertTrue(ratio in 3.5..4.5)
        assertEquals(21.0, argbContrastRatio(ARGB_BLACK, ARGB_WHITE), 0.1)
    }
}
