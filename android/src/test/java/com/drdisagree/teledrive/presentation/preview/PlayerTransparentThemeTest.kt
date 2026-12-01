package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc189 Note 4: TRANSPARENT variant exists, is translucent, Dark/Light untouched. */
class PlayerTransparentThemeTest {
    @Test fun transparentMapsToItsVariant() {
        assertEquals(PlayerTokenVariant.TRANSPARENT, PlayerTheme.TRANSPARENT.toPlayerTokenVariant())
    }

    @Test fun transparentTokensAreTranslucent() {
        val scheme = lightColorScheme()
        val t = PlayerTokens.forTheme(PlayerTheme.TRANSPARENT, scheme)
        assertTrue(t.scrimTop.alpha < PlayerTokens.forTheme(PlayerTheme.DARK, scheme).scrimTop.alpha)
        assertTrue(t.surface.alpha < 0.35f)
        assertEquals(Color.White, t.content)
        // Protected: Dark/Light byte-identical values.
        val dark = PlayerTokens.forTheme(PlayerTheme.DARK, scheme)
        assertEquals(Color.Black.copy(alpha = 0.5f), dark.scrimTop)
        assertEquals(Color.Black.copy(alpha = 0.55f), dark.scrimBottom)
        assertEquals(scheme.surfaceContainerHigh, PlayerTokens.forTheme(PlayerTheme.LIGHT, scheme).surface)
    }
}
