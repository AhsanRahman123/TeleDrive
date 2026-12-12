package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 4 + note4 matrix (deliberately updated): the dark glass
 * (TRANSPARENT) values are pinned byte-identical under their new home —
 * DARK + pill ON in [PlayerTokens.forModeAndPill] — the LIGHT glass is
 * asserted as their full mirror (same alpha structure, light surfaces,
 * dark content), pill OFF resolves to the protected plain mode tokens,
 * and the Note 32 icon-colour precedence is pinned.
 */
class PlayerTransparentThemeTest {
    @Test fun transparentMapsToItsVariant() {
        assertEquals(PlayerTokenVariant.TRANSPARENT, PlayerTheme.TRANSPARENT.toPlayerTokenVariant())
    }

    @Test fun transparentTokensAreTranslucent() {
        val scheme = lightColorScheme()
        val t = PlayerTokens.forTheme(PlayerTheme.TRANSPARENT, scheme)
        // vc235 item 4: glass is surface-backed strongly enough to read
        // on white and black scenes, while staying translucent.
        assertTrue(t.surface.alpha in 0.5f..0.9f)
        assertEquals(Color.White, t.content)
        // Protected: Dark/Light byte-identical values.
        val dark = PlayerTokens.forTheme(PlayerTheme.DARK, scheme)
        assertEquals(Color.Black.copy(alpha = 0.55f), dark.scrimTop)
        assertEquals(Color.Black.copy(alpha = 0.65f), dark.scrimBottom)
        assertEquals(scheme.surfaceContainerHigh, PlayerTokens.forTheme(PlayerTheme.LIGHT, scheme).surface)
    }

    /** Dark glass pinned exactly (vc235 item 4 alphas): DARK + pill ON. */
    @Test fun darkGlassValuesPinnedUnderMatrixHome() {
        val scheme = lightColorScheme()
        val glass = PlayerTokens.forModeAndPill(PlayerTheme.DARK, pillEnabled = true, scheme)
        assertEquals(Color.Black.copy(alpha = 0.55f), glass.scrimTop)
        assertEquals(Color.Black.copy(alpha = 0.60f), glass.scrimBottom)
        assertEquals(Color.Black.copy(alpha = 0.58f), glass.surface)
        assertEquals(Color.White, glass.content)
        assertEquals(Color.White.copy(alpha = 0.85f), glass.secondary)
        assertEquals(scheme.surfaceContainerLow.copy(alpha = 0.55f), glass.stageBackground)
        // And identical to the legacy TRANSPARENT resolution.
        assertEquals(PlayerTokens.forTheme(PlayerTheme.TRANSPARENT, scheme), glass)
    }

    /** Light glass mirrors the dark glass's alpha structure, on light surfaces. */
    @Test fun lightGlassMirrorsDarkGlassAlphaStructure() {
        val scheme = lightColorScheme()
        val darkGlass = PlayerTokens.forModeAndPill(PlayerTheme.DARK, pillEnabled = true, scheme)
        val lightGlass = PlayerTokens.forModeAndPill(PlayerTheme.LIGHT, pillEnabled = true, scheme)
        assertEquals(darkGlass.scrimTop.alpha, lightGlass.scrimTop.alpha, 0.001f)
        assertEquals(darkGlass.scrimBottom.alpha, lightGlass.scrimBottom.alpha, 0.001f)
        assertEquals(darkGlass.surface.alpha, lightGlass.surface.alpha, 0.001f)
        assertEquals(darkGlass.secondary.alpha, lightGlass.secondary.alpha, 0.001f)
        assertEquals(darkGlass.stageBackground.alpha, lightGlass.stageBackground.alpha, 0.001f)
        // Light surfaces, dark content — the full counterpart, not a lesser variant.
        assertEquals(Color.White.copy(alpha = 0.58f), lightGlass.surface)
        assertEquals(Color.Black, lightGlass.content)
        assertEquals(Color.Black.copy(alpha = 0.85f), lightGlass.secondary)
        assertEquals(darkGlass.accent, lightGlass.accent)
        assertEquals(darkGlass.sheetContainer, lightGlass.sheetContainer)
    }

    /** Pill OFF = the mode's plain tokens, byte-identical to before the matrix. */
    @Test fun pillOffResolvesToPlainModeTokens() {
        val scheme = lightColorScheme()
        assertEquals(
            PlayerTokens.forTheme(PlayerTheme.DARK, scheme),
            PlayerTokens.forModeAndPill(PlayerTheme.DARK, pillEnabled = false, scheme)
        )
        assertEquals(
            PlayerTokens.forTheme(PlayerTheme.LIGHT, scheme),
            PlayerTokens.forModeAndPill(PlayerTheme.LIGHT, pillEnabled = false, scheme)
        )
        // A legacy TRANSPARENT reaching the token layer still gets the dark glass.
        assertEquals(
            PlayerTokens.forTheme(PlayerTheme.TRANSPARENT, scheme),
            PlayerTokens.forModeAndPill(PlayerTheme.TRANSPARENT, pillEnabled = false, scheme)
        )
    }

    /** vc189 Note 32 precedence: explicit Black/White wins; THEME_DEFAULT defers. */
    @Test fun iconColorPrecedence() {
        assertNull(PlayerIconColor.THEME_DEFAULT.glyphColorOrNull())
        assertEquals(Color.Black, PlayerIconColor.BLACK.glyphColorOrNull())
        assertEquals(Color.White, PlayerIconColor.WHITE.glyphColorOrNull())
    }
}
