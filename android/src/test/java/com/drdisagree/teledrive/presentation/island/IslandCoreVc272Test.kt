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
        // vc275: speed truth lives in TransferTruthEngine.
        val engine =
            com.drdisagree.teledrive.core.transfer.TransferTruthEngine()
        fun row(bytes: Long, at: Long) =
            com.drdisagree.teledrive.domain.model.TransferTask(
                id = "a",
                type = com.drdisagree.teledrive.domain.model
                    .TransferType.UPLOAD,
                fileId = "a", displayName = "f",
                sizeBytes = 10_000_000L, transferredBytes = bytes,
                state = com.drdisagree.teledrive.domain.model
                    .TransferState.RUNNING,
                priority = 0, errorMessage = null,
                speedBytesPerSecond = 0L, createdAt = 0L,
                updatedAt = at, completedAt = null
            )
        assertEquals(
            0L,
            engine.update(listOf(row(0, 0)), 0, 1, 0)
                .aggregateSpeedBytesPerSecond
        )
        assertTrue(
            engine.update(listOf(row(1_000_000, 1_000)), 0, 1, 1_000)
                .aggregateSpeedBytesPerSecond > 0L
        )
        // vc276 Note 49: frozen bytes decay the sustained
        // average including the gap, never claim burst speed.
        val frozen = engine.update(
            listOf(row(1_000_000, 1_000)), 0, 1, 3_600
        ).aggregateSpeedBytesPerSecond
        assertTrue(frozen in 200_000L..400_000L)
    }
    @Test fun displayNameDecodes() {
        assertEquals("\$bijoy", islandDisplayName("%24bijoy"))
        assertEquals("Are You Ok", islandDisplayName("Are_You_Ok"))
    }
}
