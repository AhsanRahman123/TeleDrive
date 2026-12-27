package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/** vc271 slice 2 checks: priority, bubble, preferred, alert
 * pre-emption, settings clamping, export/import round-trip. */
class IslandCoreVc271Test {

    @Test
    fun mediaPlusTransferMediaPillNoSatelliteBubble() {
        val resolved = resolveIsland(
            listOf(
                IslandActivity(IslandActivityKind.TRANSFERS, 1),
                IslandActivity(IslandActivityKind.MEDIA, 2)
            )
        )
        assertEquals(IslandMode.COMPACT, resolved.mode)
        assertEquals(IslandActivityKind.MEDIA, resolved.primary)
        // vc273 extra 9: satellite bubble removed, one island;
        // transfers stays reachable as the second page.
        assertNull(resolved.bubble)
        assertEquals(
            listOf(IslandActivityKind.MEDIA, IslandActivityKind.TRANSFERS),
            resolved.pages
        )
    }

    @Test
    fun preferredPageBecomesPrimaryNoBubble() {
        val resolved = resolveIsland(
            listOf(
                IslandActivity(IslandActivityKind.MEDIA, 1),
                IslandActivity(IslandActivityKind.TRANSFERS, 2)
            ),
            preferred = IslandActivityKind.TRANSFERS,
            expanded = true
        )
        assertEquals(IslandMode.EXPANDED, resolved.mode)
        assertEquals(IslandActivityKind.TRANSFERS, resolved.primary)
        assertNull(resolved.bubble)
        assertEquals(
            listOf(IslandActivityKind.TRANSFERS, IslandActivityKind.MEDIA),
            resolved.pages
        )
    }

    @Test
    fun finishAlertPreemptsThenReturns() {
        val during = resolveIsland(
            listOf(
                IslandActivity(IslandActivityKind.MEDIA, 1),
                IslandActivity(IslandActivityKind.FINISH_ALERT, 5)
            ),
            preferred = IslandActivityKind.MEDIA
        )
        assertEquals(IslandMode.WIDE, during.mode)
        assertEquals(IslandActivityKind.FINISH_ALERT, during.primary)
        val after = resolveIsland(
            listOf(IslandActivity(IslandActivityKind.MEDIA, 1)),
            preferred = IslandActivityKind.MEDIA
        )
        assertEquals(IslandActivityKind.MEDIA, after.primary)
        assertNull(after.bubble)
    }

    @Test
    fun idleHiddenAndSleepNeverAlone() {
        assertEquals(
            IslandMode.HIDDEN,
            resolveIsland(emptyList()).mode
        )
        assertEquals(
            IslandMode.HIDDEN,
            resolveIsland(
                listOf(IslandActivity(IslandActivityKind.SLEEP_TIMER))
            ).mode
        )
    }

    @Test
    fun disabledActivityAndBubbleOff() {
        val resolved = resolveIsland(
            listOf(
                IslandActivity(IslandActivityKind.MEDIA),
                IslandActivity(IslandActivityKind.TRANSFERS)
            ),
            bubbleEnabled = false,
            transfersEnabled = false
        )
        assertEquals(IslandActivityKind.MEDIA, resolved.primary)
        assertNull(resolved.bubble)
        assertEquals(1, resolved.pages.size)
    }

    @Test
    fun swipeWrapsBothDirections() {
        val pages = listOf(
            IslandActivityKind.MEDIA, IslandActivityKind.TRANSFERS
        )
        assertEquals(
            IslandActivityKind.TRANSFERS,
            islandSwipePage(pages, IslandActivityKind.MEDIA, true)
        )
        assertEquals(
            IslandActivityKind.TRANSFERS,
            islandSwipePage(pages, IslandActivityKind.MEDIA, false)
        )
    }

    @Test
    fun settingsClampOutOfRange() {
        val clamped = IslandSettings(
            pillThicknessDp = 200f,
            verticalOffsetDp = -50f,
            bouncePercent = 500f,
            speedMultiplier = 99f,
            autoCollapseSeconds = 9999
        ).clamped()
        assertEquals(60f, clamped.pillThicknessDp, 0.001f)
        assertEquals(0f, clamped.verticalOffsetDp, 0.001f)
        assertEquals(90f, clamped.bouncePercent, 0.001f)
        assertEquals(2.5f, clamped.speedMultiplier, 0.001f)
        assertEquals(60, clamped.autoCollapseSeconds)
    }

    @Test
    fun exportImportRoundTripAndUnknownKeysIgnored() {
        val original = IslandSettings(
            appearance = IslandAppearance.MATERIAL,
            pillThicknessDp = 52f,
            bouncePercent = 74f,
            speedMultiplier = 1.9f,
            bubbleEnabled = false
        )
        assertEquals(original, IslandSettings.fromJson(original.toJson()))
        val withUnknown = IslandSettings.fromJson(
            "{\"futureKey\":123,\"pillThicknessDp\":9999}"
        )
        assertEquals(60f, withUnknown.pillThicknessDp, 0.001f)
        assertEquals(
            IslandSettings.DEFAULT.bouncePercent,
            withUnknown.bouncePercent, 0.001f
        )
    }

    @Test
    fun invalidImportRejectedValidAccepted() {
        assertNull(IslandSettings.tryFromJson("hello world"))
        assertNull(IslandSettings.tryFromJson(""))
        assertNull(IslandSettings.tryFromJson("{\"unrelated\":1}"))
        assertNotNull(
            IslandSettings.tryFromJson(
                IslandSettings.DEFAULT.toJson()
            )
        )
    }
}
