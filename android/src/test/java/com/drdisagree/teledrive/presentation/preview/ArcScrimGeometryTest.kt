package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 slice A item 4: landscape Arc video fog. The portrait scrims
 * (210dp top / 300dp bottom) overlap across a ~360dp landscape frame
 * and wash the whole picture. Landscape gets its own geometry:
 * plateau only over the chrome, a short fade, and a guaranteed
 * zero-alpha middle band. Portrait geometry stays byte-identical.
 */
class ArcScrimGeometryTest {

    @Test
    fun portraitGeometryIsByteIdentical() {
        for (height in listOf(640f, 800f, 915f)) {
            val g = arcScrimGeometry(
                isLandscape = false,
                maxHeightDp = height,
                statusInsetDp = 24f,
                navInsetDp = 48f
            )
            assertEquals(210f, g.topHeightDp, 0.001f)
            assertEquals(0.72f, g.topPlateauFraction, 0.001f)
            assertEquals(0.88f, g.topPlateauAlphaScale, 0.001f)
            assertEquals(300f, g.bottomHeightDp, 0.001f)
            assertEquals(0.30f, g.bottomFadeFraction, 0.001f)
            assertEquals(0.92f, g.bottomPlateauAlphaScale, 0.001f)
        }
    }

    @Test
    fun landscapeLeavesClearMiddleBand() {
        // Phone landscape heights x inset combinations (gesture nav,
        // 3-button nav, cutout status bar).
        for (height in listOf(360f, 393f, 400f, 480f)) {
            for (status in listOf(0f, 20f, 24f, 32f)) {
                for (nav in listOf(0f, 24f, 48f)) {
                    val g = arcScrimGeometry(true, height, status, nav)
                    val where = "h=$height status=$status nav=$nav g=$g"
                    assertTrue(
                        "clear band $where",
                        g.topHeightDp + g.bottomHeightDp <= height - 20f + 0.01f
                    )
                    // Plateau still covers the chrome: top bar ends at
                    // status+61, bottom block is 192dp over the nav inset.
                    assertTrue(
                        "top plateau covers chrome $where",
                        g.topHeightDp * g.topPlateauFraction >= status + 61f - 0.01f
                    )
                    assertTrue(
                        "bottom plateau covers chrome $where",
                        g.bottomHeightDp * (1f - g.bottomFadeFraction) >=
                            nav + 192f - 0.01f
                    )
                    assertTrue("top stop in (0,1) $where", g.topPlateauFraction in 0.005f..0.995f)
                    assertTrue(
                        "bottom stop in (0,1) $where",
                        g.bottomFadeFraction in 0.005f..0.995f
                    )
                    // Alpha floors/scales unchanged: readability is the
                    // plateau's job, the fog was geometry, not alpha.
                    assertEquals(0.88f, g.topPlateauAlphaScale, 0.001f)
                    assertEquals(0.92f, g.bottomPlateauAlphaScale, 0.001f)
                }
            }
        }
    }

    @Test
    fun landscapeMiddleBandAlphaIsZero() {
        // 360dp landscape, status 24, gesture nav 0: between the
        // scrims there is a band of at least 20dp where combined
        // alpha is exactly 0 — the picture shows at full opacity
        // and true colour there, shadow only backs the chrome.
        val g = arcScrimGeometry(true, 360f, 24f, 0f)
        val bandTop = g.topHeightDp
        val bandBottom = 360f - g.bottomHeightDp
        assertTrue("clear band exists", bandBottom > bandTop)
        assertTrue(
            "clear band ${bandBottom - bandTop}dp >= 20",
            bandBottom - bandTop >= 20f - 0.01f
        )
    }

    @Test
    fun landscapeShrinksFadesNeverPlateaus() {
        // Tight frame: fades give way first; plateau heights (the
        // chrome backing) are preserved exactly.
        val g = arcScrimGeometry(true, 360f, 24f, 48f)
        assertEquals(24f + 68f, g.topHeightDp * g.topPlateauFraction, 0.5f)
        assertEquals(
            48f + 196f,
            g.bottomHeightDp * (1f - g.bottomFadeFraction),
            0.5f
        )
        assertTrue(g.topHeightDp + g.bottomHeightDp <= 360f - 20f + 0.01f)
    }
}
