package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc273 slice A: island UI/motion/customize proofs. */
class IslandVc273Test {

    // Point 3: expanded stays expanded across track change.
    @Test fun trackChangeNeverCollapses() {
        val open = IslandExpansion(expanded = true, customizeOpen = true)
        assertEquals(open, open.onTrackChanged())
        assertTrue(open.onTrackChanged().expanded)
        assertTrue(open.onTrackChanged().customizeOpen)
    }

    // Point 9: idle only; any touch/song change resets.
    @Test fun idleClockResetsOnTouch() {
        val clock = IslandIdleClock(0L)
        assertFalse(clock.shouldClose(7_999L, 8, true, false, false))
        assertTrue(clock.shouldClose(8_000L, 8, true, false, false))
        clock.touch(7_500L) // touch just before deadline
        assertFalse(clock.shouldClose(8_000L, 8, true, false, false))
        assertFalse(clock.shouldClose(15_499L, 8, true, false, false))
        assertTrue(clock.shouldClose(15_500L, 8, true, false, false))
        // Customize open / TalkBack / Off never auto-close.
        assertFalse(clock.shouldClose(999_999L, 8, true, true, false))
        assertFalse(clock.shouldClose(999_999L, 8, true, false, true))
        assertFalse(clock.shouldClose(999_999L, 0, true, false, false))
        assertFalse(clock.shouldClose(999_999L, 8, false, false, false))
    }

    // Point 6: slider owns its gesture, slow or fast.
    @Test fun sliderOwnershipBlocksPageSwipe() {
        val own = IslandGestureOwnership()
        assertTrue(own.bodySwipeAllowed(1_000L))
        own.onSliderDown(1_000L) // finger lands on seek bar
        assertFalse(own.bodySwipeAllowed(1_000L))
        // vc278: still owned until the finger lifts, however
        // long the drag lasts; release frees the next gesture.
        assertFalse(own.bodySwipeAllowed(2_000L))
        own.onSliderUp(2_000L)
        assertTrue(own.bodySwipeAllowed(2_000L))
    }

    // Point 2: bounce/speed extremes visibly differ.
    @Test fun bounceAndSpeedExtremesDiffer() {
        val calm = IslandSettings.DEFAULT.copy(
            bouncePercent = 0f, speedMultiplier = 0.5f
        )
        val wild = IslandSettings.DEFAULT.copy(
            bouncePercent = 90f, speedMultiplier = 2.5f
        )
        assertEquals(1f, calm.dampingRatio, 0.001f) // no overshoot
        assertTrue(wild.dampingRatio < 0.3f) // clear overshoot
        assertTrue(calm.stiffness < 150f)
        assertTrue(wild.stiffness > 1_500f)
        assertTrue(wild.stiffness / calm.stiffness > 10f)
        val mid = IslandSettings.DEFAULT.copy(
            bouncePercent = 32f, speedMultiplier = 1f
        )
        assertEquals(380f, mid.stiffness, 1f)
    }

    // Point 12: numeric readouts with units.
    @Test fun sliderReadoutsCarryUnits() {
        assertEquals("48dp", islandSliderReadout(48f, "dp"))
        assertEquals("85%", islandSliderReadout(85.4f, "%"))
        assertEquals("1.5x", islandSliderReadout(1.5f, "x", 1))
        assertEquals("8s", islandAutoCollapseReadout(8))
        assertEquals("Off", islandAutoCollapseReadout(0))
    }

    // Point 13: picker math round-trips, shades, hex display.
    @Test fun pickerMathRoundTrips() {
        val yellow = 0xFFFADD00L
        val hsv = islandArgbToHsv(yellow)
        assertEquals(yellow, islandHsvToArgb(hsv))
        assertEquals("#FADD00", islandHexDisplay(yellow))
        val shades = islandShadeStrip(yellow)
        assertEquals(10, shades.size)
        // Light to dark: luminance strictly falls.
        val lums = shades.map { islandContrastRatio(it, 0xFF000000L) }
        assertTrue(lums.zipWithNext().all { (a, b) -> a > b })
        // Every shade keeps the chosen hue.
        shades.forEach { shade ->
            val h = islandArgbToHsv(shade).hue
            assertTrue(
                kotlin.math.abs(h - hsv.hue) < 3f ||
                    islandArgbToHsv(shade).saturation < 0.05f
            )
        }
        // Alpha percent.
        val half = islandWithAlphaPercent(yellow, 50f)
        assertEquals(50f, islandAlphaPercent(half), 1f)
        assertEquals("#FADD00", islandHexDisplay(half))
    }

    // Guardian fix: Background transparency x Liquid
    // opacity multiply; 100%/100% is full alpha (the old
    // replace + 0.9 stop bled rows through and left the
    // Background Transparency slider dead).
    @Test fun surfaceAlphaMultipliesElementAndLiquid() {
        assertEquals(1f, islandSurfaceAlpha(1f, 100f), 0.001f)
        assertEquals(0.5f, islandSurfaceAlpha(0.5f, 100f), 0.001f)
        // vc278 Note 59: liquid is frost with a readable
        // floor, not a second transparency slider.
        assertTrue(islandSurfaceAlpha(1f, 50f) >= 0.85f)
        assertTrue(islandSurfaceAlpha(0.5f, 50f) >= 0.42f)
        assertTrue(islandSurfaceAlpha(1f, 35f) >= 0.75f)
        // Picker alpha percent feeds the same multiply.
        val halfPink = islandWithAlphaPercent(0xFFE91E63L, 50f)
        assertEquals(
            0.5f,
            islandSurfaceAlpha(
                islandAlphaPercent(halfPink) / 100f, 100f
            ),
            0.01f
        )
    }

    @Test fun perElementColoursPersistAndReset() {
        var s = IslandSettings.DEFAULT
            .withColor(IslandColorElement.DOT, 0xFFE91E63L)
            .withColor(IslandColorElement.PROGRESS, 0xFF009688L)
            .withColor(IslandColorElement.BUTTONS, 0xFFFF9800L)
            .copy(opacityPercent = 72f, cardWidthPercent = 85f,
                cardScalePercent = 65f)
            .withRecent(0xFFE91E63L)
            .withRecent(0xFF009688L)
            .withRecent(0xFFE91E63L)
        val back = IslandSettings.fromJson(s.toJson())
        assertEquals(s.clamped(), back)
        assertEquals(0xFFE91E63L, islandColors(back).dot)
        assertEquals(0xFF009688L, islandColors(back).progress)
        assertEquals(0xFFFF9800L, islandColors(back).buttons)
        assertEquals(
            listOf(0xFFE91E63L, 0xFF009688L), back.recentColors
        )
        // Reset one element, then all.
        s = s.resetColor(IslandColorElement.DOT)
        assertEquals(
            IslandSettings.DEFAULT.dotArgb, s.dotArgb
        )
        val all = s.resetAllColors()
        assertEquals(IslandAppearance.WHITE, all.appearance)
        assertEquals(
            IslandSettings.DEFAULT.progressArgb, all.progressArgb
        )
        // Clamps: opacity/card sizes never break layout.
        val clamped = IslandSettings(
            opacityPercent = 5f, cardWidthPercent = 10f,
            cardScalePercent = 500f
        ).clamped()
        assertEquals(35f, clamped.opacityPercent, 0.01f)
        // vc278 Note 57 floor.
        assertEquals(80f, clamped.cardWidthPercent, 0.01f)
        assertEquals(100f, clamped.cardScalePercent, 0.01f)
    }

    // Extra 7: invisible-text contrast guard.
    @Test fun contrastGuardCatchesInvisibleText() {
        assertTrue(islandContrastTooLow(0xFF000000L, 0xFF000000L))
        assertTrue(islandContrastTooLow(0xFFFFFFFFL, 0xFFFFF3E0L))
        assertFalse(islandContrastTooLow(0xFF111111L, 0xFFFFFFFFL))
        assertEquals(
            0xFF111111L, islandReadableTextOn(0xFFFFFFFFL)
        )
        assertEquals(
            0xFFFFFFFFL, islandReadableTextOn(0xFF000000L)
        )
    }

    // Extra 9: satellite bubble is gone for good.
    @Test fun noSatelliteBubbleEver() {
        val res = resolveIsland(
            activities = listOf(
                IslandActivity(IslandActivityKind.MEDIA, 1L),
                IslandActivity(IslandActivityKind.TRANSFERS, 2L)
            ),
            bubbleEnabled = true
        )
        assertNull(res.bubble)
        assertFalse(IslandSettings.DEFAULT.bubbleEnabled)
        assertFalse(
            IslandSettings(bubbleEnabled = true)
                .clamped().bubbleEnabled
        )
    }

    // Point 7: compact card minimum is proven, content scales.
    @Test fun cardMinSizeScalesContent() {
        val min = islandCardMetrics(
            screenWidthDp = 360f, screenHeightDp = 806f,
            cardMarginDp = 12f, cardWidthPercent = 55f,
            cardScalePercent = 60f, compact = false
        )
        // vc278 Note 57: min card stays slider-usable.
        assertTrue(min.widthDp >= 240f)
        assertTrue(min.transportDp >= 40f) // tap target floor
        assertTrue(min.playDp >= 44f)
        assertTrue(min.titleSp >= 13f)
        val full = islandCardMetrics(
            360f, 806f, 12f, 100f, 100f, compact = false
        )
        assertTrue(full.widthDp > min.widthDp)
        assertTrue(full.playDp > min.playDp)
        // Landscape cap still respected at max scale.
        val land = islandCardMetrics(
            806f, 360f, 12f, 100f, 100f, compact = true
        )
        assertTrue(land.maxHeightDp <= 340f)
        assertTrue(land.widthDp <= 560f)
    }

    // Point 8: tiny dot, full tap area.
    @Test fun hiddenDotTapArea() {
        assertTrue(IslandHiddenDot.VISUAL_DP <= 12f)
        assertTrue(IslandHiddenDot.TAP_DP >= 48f)
    }

    // Extras: title never cut mid-word.
    @Test fun titleEllipsisIsWordSafe() {
        val out = islandEllipsizeWords(
            "Emon Ekta Tumi Chai Imon Pore", 18
        )
        assertTrue(out.endsWith("\u2026"))
        assertFalse(out.contains("Cha\u2026"))
        assertEquals(
            "Short title", islandEllipsizeWords("Short title", 34)
        )
    }
}
