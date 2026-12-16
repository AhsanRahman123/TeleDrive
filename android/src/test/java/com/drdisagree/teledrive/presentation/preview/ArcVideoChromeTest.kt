package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc237/vc239 Arc video chrome, pinned:
 *  - portrait pill centre buttons (prev / play / next) each get a
 *    full-size equal cell — the Next speck cannot recur;
 *  - More/AB panel + shared sheet ink/backing pairs read in Dark,
 *    Light and glass for every explicit icon colour (the
 *    white-on-light-panel / white-on-white-sheet washouts). The
 *    picture chrome itself is fixed Arc-dark since vc239 and is
 *    pinned in ArcVideoExactMatchTest (whisper caps, bright-frame
 *    contrast, landscape nav insets, Night Mode absence).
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

    // ---- Panel contrast in every form -------------------------------

    @Test fun arcVideoPanelReadsInEveryTheme() {
        val schemes = listOf(lightColorScheme(), darkColorScheme())
        for (scheme in schemes) {
            for (theme in PlayerTheme.entries) {
                for (pill in listOf(true, false)) {
                    for (icon in PlayerIconColor.entries) {
                        val chrome = arcVideoChrome(
                            PlayerTokens.forModeAndPill(theme, pill, scheme),
                            icon
                        )
                        val where = "theme=$theme pill=$pill icon=$icon scheme=$scheme"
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
                        // Panel secondary ink (AB hint) on the panel.
                        val secondaryShown = compositeArgbOver(
                            argb(chrome.tokens.secondary), argb(chrome.panel)
                        )
                        assertTrue(
                            "secondary on panel $where",
                            argbContrastRatio(secondaryShown, argb(chrome.panel)) >= 4.5
                        )
                    }
                }
            }
        }
    }

    @Test fun explicitWhiteIconsOnLightGlassFallBackToReadableInk() {
        // Pranto's vc236 light screenshots: white icon colour + light
        // glass panel. The guard must substitute dark panel ink.
        // (Picture chrome is fixed white since vc239 regardless.)
        val chrome = arcVideoChrome(
            PlayerTokens.forModeAndPill(PlayerTheme.LIGHT, true, lightColorScheme()),
            PlayerIconColor.WHITE
        )
        assertEquals(Color.Black, chrome.glyph)
        assertTrue(argbContrastRatio(argb(chrome.glyph), argb(chrome.panel)) >= 4.5)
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
