package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandCoreVc272Test {
    @Test fun whiteFirstAndOldImportMigrates() {
        assertEquals(IslandAppearance.WHITE, IslandSettings.DEFAULT.appearance)
        val old = IslandSettings.fromJson(
            """{"appearance":"AMOLED","pillThicknessDp":52}"""
        )
        assertEquals(IslandAppearance.WHITE, old.appearance)
        assertEquals(52f, old.pillThicknessDp, 0.01f)
        val dark = IslandSettings.fromJson(
            """{"appearance":"AMOLED","settingsVersion":2}"""
        )
        assertEquals(IslandAppearance.AMOLED, dark.appearance)
    }
    @Test fun customColoursAndPageRoundTrip() {
        val s = IslandSettings.DEFAULT.copy(
            appearance = IslandAppearance.CUSTOM,
            backgroundArgb = 0xFF112233L, accentArgb = 0xFF445566L,
            preferredPage = "transfers", pillWidthDp = 180f
        )
        val back = IslandSettings.fromJson(s.toJson())
        assertEquals(s, back)
        assertEquals(0xFF112233L, islandColors(back).background)
    }
    @Test fun clampsNeverBreakLayout() {
        val s = IslandSettings(
            pillWidthDp = 999f, cardMarginDp = 0f
        ).clamped()
        assertEquals(320f, s.pillWidthDp, 0.01f)
        assertTrue(s.cardMarginDp >= 10f)
    }
    @Test fun speedFromByteDeltasOnly() {
        val truth = IslandTransferTruth()
        assertEquals(0L, truth.update(0L, 0L))
        assertEquals(1_000_000L, truth.update(1_000_000L, 1_000L))
        // Frozen bytes: after 1.5s speed must be 0, never claimed.
        assertEquals(0L, truth.update(1_000_000L, 3_000L))
        assertTrue(truth.update(2_000_000L, 4_000L) > 0L)
    }
    @Test fun displayNameDecodes() {
        assertEquals("\$bijoy", islandDisplayName("%24bijoy"))
        assertEquals("Are You Ok", islandDisplayName("Are_You_Ok"))
    }
}
