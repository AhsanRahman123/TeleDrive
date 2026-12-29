package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 DRAG (Notes 42/62/44/45): the dot/pill/card move by
 * drag, stay clear of notch/status/bottom nav, and the place
 * is remembered across hide/show, restart and rotation.
 * Pure anchor maths: centre-x + top-y, stored as fractions of
 * the container so rotation maps the same relative place.
 */
class IslandDragVc277Test {

    // 360x806dp at density 2 = 720x1612px; status/notch 48px,
    // bottom nav reserve 176px (88dp), dot 96px (48dp tap).
    private fun bounds(
        islandW: Float = 96f,
        islandH: Float = 96f,
        containerW: Float = 720f,
        containerH: Float = 1612f
    ) = IslandDragBounds(
        containerWidthPx = containerW,
        containerHeightPx = containerH,
        islandWidthPx = islandW,
        islandHeightPx = islandH,
        safeStartPx = 8f,
        safeTopPx = 56f,
        safeEndPx = containerW - 8f,
        bottomLimitPx = containerH - 176f
    )

    @Test
    fun unplacedUsesDefaultAnchor() {
        val anchor = islandDragAnchorFor(
            IslandDragPosition(),
            bounds(),
            defaultAnchor = IslandDragAnchor(360f, 240f)
        )
        assertEquals(360f, anchor.centerXPx, 0.01f)
        assertEquals(240f, anchor.topYPx, 0.01f)
    }

    @Test
    fun placedPositionMapsFromFractions() {
        val anchor = islandDragAnchorFor(
            IslandDragPosition(
                placed = true,
                centerXFraction = 0.25f,
                topYFraction = 0.5f
            ),
            bounds(),
            defaultAnchor = IslandDragAnchor(360f, 240f)
        )
        assertEquals(180f, anchor.centerXPx, 0.01f)
        assertEquals(806f, anchor.topYPx, 0.01f)
    }

    @Test
    fun dragIntoNotchClampsBelowStatusBar() {
        val anchor = islandDragClampAnchor(
            IslandDragAnchor(360f, -500f), bounds()
        )
        assertEquals(56f, anchor.topYPx, 0.01f)
    }

    @Test
    fun dragIntoBottomNavClampsAboveIt() {
        val anchor = islandDragClampAnchor(
            IslandDragAnchor(360f, 99_999f), bounds()
        )
        // bottom limit 1436 - dot height 96
        assertEquals(1340f, anchor.topYPx, 0.01f)
    }

    @Test
    fun dragOffSidesClampsWholeIslandInside() {
        val left = islandDragClampAnchor(
            IslandDragAnchor(-999f, 400f), bounds()
        )
        assertEquals(8f + 48f, left.centerXPx, 0.01f)
        val right = islandDragClampAnchor(
            IslandDragAnchor(99_999f, 400f), bounds()
        )
        assertEquals(720f - 8f - 48f, right.centerXPx, 0.01f)
    }

    @Test
    fun wideCardClampsByItsOwnWidthNotDotWidth() {
        // Expanded card 672px wide dragged to the right edge:
        // centre stops so the card edge stays inside.
        val anchor = islandDragClampAnchor(
            IslandDragAnchor(720f, 400f),
            bounds(islandW = 672f, islandH = 600f)
        )
        assertEquals(720f - 8f - 336f, anchor.centerXPx, 0.01f)
    }

    @Test
    fun islandWiderThanSafeAreaCentresInSafeArea() {
        val anchor = islandDragClampAnchor(
            IslandDragAnchor(0f, 400f),
            bounds(islandW = 800f)
        )
        assertEquals(360f, anchor.centerXPx, 0.01f)
    }

    @Test
    fun islandTallerThanSafeAreaPinsToSafeTop() {
        val anchor = islandDragClampAnchor(
            IslandDragAnchor(360f, 900f),
            bounds(islandH = 2000f)
        )
        assertEquals(56f, anchor.topYPx, 0.01f)
    }

    @Test
    fun rotationKeepsRelativePlace() {
        // Dragged in portrait, read back in landscape
        // (806x360dp): same fractions, clamped inside.
        val position = islandDragPositionFor(
            IslandDragAnchor(180f, 806f), bounds()
        )
        assertTrue(position.placed)
        val landscape = islandDragAnchorFor(
            position,
            bounds(containerW = 1612f, containerH = 720f),
            defaultAnchor = IslandDragAnchor(806f, 120f)
        )
        assertEquals(403f, landscape.centerXPx, 0.01f)
        assertEquals(360f, landscape.topYPx, 0.01f)
    }

    @Test
    fun positionSurvivesSettingsJsonRoundTrip() {
        val settings = IslandSettings.DEFAULT.copy(
            dragPlaced = true,
            dragCenterXFraction = 0.25f,
            dragTopYFraction = 0.5f
        )
        val restored = IslandSettings.fromJson(settings.toJson())
        assertTrue(restored.dragPlaced)
        assertEquals(0.25f, restored.dragCenterXFraction, 0.001f)
        assertEquals(0.5f, restored.dragTopYFraction, 0.001f)
    }

    @Test
    fun oldStoredSettingsDefaultToUnplaced() {
        val restored = IslandSettings.fromJson(
            "{\"appearance\":\"WHITE\",\"settingsVersion\":2}"
        )
        assertFalse(restored.dragPlaced)
    }

    @Test
    fun corruptFractionsClampIntoRange() {
        val restored = IslandSettings.fromJson(
            "{\"dragPlaced\":true,\"dragCenterXFraction\":7.5," +
                "\"dragTopYFraction\":-2.0,\"settingsVersion\":2}"
        )
        assertEquals(1f, restored.dragCenterXFraction, 0.001f)
        assertEquals(0f, restored.dragTopYFraction, 0.001f)
    }

    @Test
    fun resetPositionReturnsToDefaultAnchor() {
        val reset = IslandSettings.DEFAULT.copy(
            dragPlaced = true,
            dragCenterXFraction = 0.1f,
            dragTopYFraction = 0.9f
        ).withDragPositionReset()
        assertFalse(reset.dragPlaced)
    }

    @Test
    fun moveDragSuppressesSwipeForSameGestureOnly() {
        val ownership = IslandMoveOwnership()
        // A swipe that started before any move drag is allowed.
        assertTrue(ownership.swipeAllowed(gestureStartMillis = 100L))
        ownership.onMoveDragStart(nowMillis = 200L)
        // While moving, the body/pill swipe observer stands down.
        assertFalse(ownership.swipeAllowed(gestureStartMillis = 150L))
        ownership.onMoveDragEnd(nowMillis = 300L)
        // The gesture that carried the move never also swipes.
        assertFalse(ownership.swipeAllowed(gestureStartMillis = 150L))
        // A later fresh gesture swipes normally again.
        assertTrue(ownership.swipeAllowed(gestureStartMillis = 400L))
    }
}
