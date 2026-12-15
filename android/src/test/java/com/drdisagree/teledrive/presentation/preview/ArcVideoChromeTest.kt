package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.ARGB_BLACK
import com.drdisagree.teledrive.domain.model.ARGB_WHITE
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import com.drdisagree.teledrive.domain.model.glyphReadsOnAnyScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc237 Arc video defects, pinned:
 *  - portrait pill centre buttons (prev / play / next) each get a
 *    full-size equal cell — the Next speck cannot recur;
 *  - chrome ink/backing pairs read over a pure white frame AND a pure
 *    black frame in Dark, Light and glass, for every explicit icon
 *    colour (the white-on-light-pill / white-on-white-panel washouts);
 *  - shared Arc sheet container/ink pairing reads in every form (the
 *    white-text-on-white-sheet washout on both players).
 */
class ArcVideoChromeTest {

    private fun argb(color: Color): Long = color.toArgb().toLong() and 0xFFFFFFFFL

    // ---- Portrait pill: prev AND next at full size ---------------------

    @Test fun portraitPillCentreButtonsAreFullSizeAndEqual() {
        // 360dp portrait phone, pill inside 16dp side margins.
        val cell = arcPillCentreButtonWidthDp(pillWidthDp = 328f, landscape = false)
        assertTrue("portrait centre cell $cell dp", cell >= 48f)
        assertEquals(71.33f, cell, 0.1f)
        // Narrow 320dp phone still clears the 48dp floor for all three.
        val narrow = arcPillCentreButtonWidthDp(pillWidthDp = 288f, landscape = false)
        assertTrue("narrow portrait centre cell $narrow dp", narrow >= 48f)
        // Landscape: five centre buttons in a 58%-width pill (806dp screen).
        val land = arcPillCentreButtonWidthDp(pillWidthDp = 806f * 0.58f, landscape = true)
        assertTrue("landscape centre cell $land dp", land >= 48f)
    }

    // ---- Chrome contrast over white and black scenes -------------------

    @Test fun arcVideoChromeReadsOnWhiteAndBlackInEveryTheme() {
        val schemes = listOf(lightColorScheme(), darkColorScheme())
        for (scheme in schemes) {
            for (theme in PlayerTheme.entries) {
                for (pill in listOf(true, false)) {
                    for (icon in PlayerIconColor.entries) {
                        val chrome = arcVideoChrome(
                            PlayerTokens.forModeAndPill(theme, pill, scheme),
                            icon
                        )
                        val t = chrome.tokens
                        val where = "theme=$theme pill=$pill icon=$icon scheme=$scheme"
                        // Pill glyph on pill backing, both scene extremes.
                        assertTrue(
                            "glyph on pill $where",
                            glyphReadsOnAnyScene(argb(chrome.glyph), argb(t.surface))
                        )
                        // Free-standing glyphs on the scrim plateaus.
                        assertTrue(
                            "glyph on top scrim $where",
                            glyphReadsOnAnyScene(argb(chrome.glyph), argb(t.scrimTop))
                        )
                        assertTrue(
                            "glyph on bottom scrim $where",
                            glyphReadsOnAnyScene(argb(chrome.glyph), argb(t.scrimBottom))
                        )
                        // Title / times (secondary ink) on the scrims.
                        assertTrue(
                            "secondary on top scrim $where",
                            glyphReadsOnAnyScene(argb(t.secondary), argb(t.scrimTop))
                        )
                        assertTrue(
                            "secondary on bottom scrim $where",
                            glyphReadsOnAnyScene(argb(t.secondary), argb(t.scrimBottom))
                        )
                        // More-panel ink + active accent on the opaque panel.
                        assertEquals("panel opaque $where", 1f, chrome.panel.alpha, 0.001f)
                        assertTrue(
                            "glyph on panel $where",
                            argbContrastRatio(argb(chrome.glyph), argb(chrome.panel)) >= 4.5
                        )
                        assertTrue(
                            "accent label on panel $where",
                            argbContrastRatio(argb(chrome.accent), argb(chrome.panel)) >= 4.5
                        )
                        // Active accent icon over the bottom scrim: graphic
                        // tier (>= 3.5) at the worst scene extreme.
                        for (scene in listOf(ARGB_WHITE, ARGB_BLACK)) {
                            val behind = compositeArgbOver(argb(t.scrimBottom), scene)
                            assertTrue(
                                "accent icon on scrim $where scene=$scene",
                                argbContrastRatio(argb(chrome.accent), behind) >= 3.5
                            )
                        }
                        // vc238 portrait rail discs: volume/camera sit
                        // on discSurface + border past the scrim fade,
                        // so glyph and active accent must read on the
                        // disc itself over both scene extremes.
                        assertTrue("disc alpha floor $where", t.discSurface.alpha >= 0.88f)
                        assertTrue(
                            "glyph on rail disc $where",
                            glyphReadsOnAnyScene(argb(chrome.glyph), argb(t.discSurface))
                        )
                        for (scene in listOf(ARGB_WHITE, ARGB_BLACK)) {
                            val behindDisc = compositeArgbOver(argb(t.discSurface), scene)
                            assertTrue(
                                "accent on rail disc $where scene=$scene",
                                argbContrastRatio(argb(chrome.accent), behindDisc) >= 3.5
                            )
                        }
                        // Backing floors + visible border on both extremes.
                        assertTrue("pill alpha floor $where", t.surface.alpha >= 0.82f)
                        assertTrue("top scrim floor $where", t.scrimTop.alpha >= 0.78f)
                        assertTrue("bottom scrim floor $where", t.scrimBottom.alpha >= 0.82f)
                        assertTrue("border present $where", t.border.alpha >= 0.35f)
                    }
                }
            }
        }
    }

    @Test fun explicitWhiteIconsOnLightGlassFallBackToReadableInk() {
        // Pranto's vc236 light screenshots: white icon colour + light
        // glass pill/panel. The guard must substitute dark ink.
        val chrome = arcVideoChrome(
            PlayerTokens.forModeAndPill(PlayerTheme.LIGHT, true, lightColorScheme()),
            PlayerIconColor.WHITE
        )
        assertEquals(Color.Black, chrome.glyph)
        assertTrue(glyphReadsOnAnyScene(argb(chrome.glyph), argb(chrome.tokens.surface)))
        // Mirror: black icons on dark glass fall back to white.
        val dark = arcVideoChrome(
            PlayerTokens.forModeAndPill(PlayerTheme.DARK, true, darkColorScheme()),
            PlayerIconColor.BLACK
        )
        assertEquals(Color.White, dark.glyph)
    }

    // ---- Shared Arc sheets: container/ink pairing ----------------------

    @Test fun arcSheetInkReadsOnSheetSurfaceInEveryForm() {
        val schemes = listOf(lightColorScheme(), darkColorScheme())
        for (scheme in schemes) {
            for (theme in PlayerTheme.entries) {
                for (pill in listOf(true, false)) {
                    val sheet = arcSheetTokens(
                        PlayerTokens.forModeAndPill(theme, pill, scheme)
                    )
                    val where = "theme=$theme pill=$pill scheme=$scheme"
                    assertTrue(
                        "sheet content $where",
                        argbContrastRatio(argb(sheet.content), argb(sheet.sheetContainer)) >= 4.5
                    )
                    assertTrue(
                        "sheet secondary $where",
                        argbContrastRatio(argb(sheet.secondary), argb(sheet.sheetContainer)) >= 4.5
                    )
                    assertTrue(
                        "sheet accent text $where",
                        argbContrastRatio(
                            argb(arcSheetAccent(sheet)), argb(sheet.sheetContainer)
                        ) >= 4.5
                    )
                }
            }
        }
    }
}
