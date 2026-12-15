package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** vc238 slice B items 7 + 10: More-grid state truth, mirror geometry. */
class ArcMoreTruthTest {

    @Test
    fun abRepeatActiveOnlyWithBothPointsAndBAfterA() {
        assertFalse(abRepeatActive(-1L, -1L))
        assertFalse(abRepeatActive(5_000L, -1L))
        assertFalse(abRepeatActive(5_000L, 5_000L))
        assertFalse(abRepeatActive(5_000L, 4_000L))
        assertTrue(abRepeatActive(5_000L, 9_000L))
    }

    @Test
    fun abSetBSpeaksWhenInvalid() {
        assertFalse(abSetBEnabled(-1L, 10_000L))
        assertEquals("Set A first, then set B after it.", abSetBHint(-1L, 10_000L))
        assertFalse(abSetBEnabled(5_000L, 5_000L))
        assertTrue(abSetBHint(5_000L, 3_000L)!!.contains("after A"))
        assertTrue(abSetBEnabled(5_000L, 5_001L))
        assertNull(abSetBHint(5_000L, 9_000L))
    }

    @Test
    fun loopCycleClearsDualState() {
        assertEquals(ArcLoopMode.ALL, nextArcLoopMode(repeatAll = false, repeatOne = false))
        assertEquals(ArcLoopMode.ONE, nextArcLoopMode(repeatAll = true, repeatOne = false))
        assertEquals(ArcLoopMode.OFF, nextArcLoopMode(repeatAll = false, repeatOne = true))
        // The pre-vc238 dual state: one tap clears both, never persists.
        assertEquals(ArcLoopMode.OFF, nextArcLoopMode(repeatAll = true, repeatOne = true))
        assertEquals(ArcLoopMode.ALL, toggledRepeatAll(repeatAll = true, repeatOne = true))
        assertEquals(ArcLoopMode.OFF, toggledRepeatAll(repeatAll = true, repeatOne = false))
        assertEquals(ArcLoopMode.ALL, toggledRepeatAll(repeatAll = false, repeatOne = true))
    }

    @Test
    fun shuffleCapabilityNeedsAQueue() {
        assertFalse(arcShuffleCapable(0))
        assertFalse(arcShuffleCapable(1))
        assertTrue(arcShuffleCapable(2))
    }

    @Test
    fun speedStepperRoundsToExactTenths() {
        var speed = 1f
        repeat(3) { speed = steppedArcSpeed(speed, +1) }
        assertEquals(1.3f, speed, 0.0001f)
        assertEquals("1.3x", speedLabel(speed))
        assertEquals(0.25f, steppedArcSpeed(0.3f, -1), 0.0001f)
        assertEquals(4f, steppedArcSpeed(4f, +1), 0.0001f)
        assertEquals(1.25f, steppedArcSpeed(1.25f, 0), 0.0001f)
    }

    @Test
    fun customSpeedOutOfRangeIsRejectedNotClamped() {
        assertEquals(1.5f, parseCustomSpeed("1.5")!!, 0.0001f)
        assertEquals(0.25f, parseCustomSpeed("0.25")!!, 0.0001f)
        assertEquals(4f, parseCustomSpeed("4")!!, 0.0001f)
        assertNull(parseCustomSpeed("4.5"))
        assertNull(parseCustomSpeed("0.1"))
        assertNull(parseCustomSpeed("0"))
        assertNull(parseCustomSpeed("-2"))
        assertNull(parseCustomSpeed("abc"))
        assertNull(parseCustomSpeed(""))
    }

    @Test
    fun timerRadioRemembersArmedPreset() {
        assertTrue(
            arcTimerPresetSelected(
                presetMinutes = 30, armedPresetMinutes = 30,
                deadlineMs = 123L, endOfTrackSelected = false
            )
        )
        assertFalse(
            arcTimerPresetSelected(
                presetMinutes = 15, armedPresetMinutes = 30,
                deadlineMs = 123L, endOfTrackSelected = false
            )
        )
        // Custom minutes: no preset radio claims it.
        assertFalse(
            arcTimerPresetSelected(
                presetMinutes = 30, armedPresetMinutes = 0,
                deadlineMs = 123L, endOfTrackSelected = false
            )
        )
        // Fired / turned off / end-of-track: preset no longer selected.
        assertFalse(
            arcTimerPresetSelected(
                presetMinutes = 30, armedPresetMinutes = 30,
                deadlineMs = 0L, endOfTrackSelected = false
            )
        )
        assertFalse(
            arcTimerPresetSelected(
                presetMinutes = 30, armedPresetMinutes = 30,
                deadlineMs = 123L, endOfTrackSelected = true
            )
        )
    }

    @Test
    fun mirroredPinchKeepsFocalPointAndPanDirection() {
        // Mirror mapping: screenX = -scale * pictureX + offsetX.
        // The pinch focal invariant must hold under that mapping, and a
        // rightward drag must move the picture rightward.
        val state = PinchZoomState(scale = 2f, offsetX = 40f, offsetY = 0f)
        val centroid = 120f
        val pan = 10f
        val next = pinchZoomTransform(
            state = state,
            centroidX = centroid, centroidY = 0f,
            panX = pan, panY = 0f, zoomChange = 1.25f,
            stageWidth = 1000f, stageHeight = 600f,
            contentWidth = 1000f, contentHeight = 600f
        )
        val pictureUnderCentroidBefore = (state.offsetX - centroid) / state.scale
        val screenAfter = -next.scale * pictureUnderCentroidBefore + next.offsetX
        assertEquals(centroid + pan, screenAfter, 0.01f)

        val panned = pinchZoomPan(
            state = state, panX = 30f, panY = 0f,
            stageWidth = 1000f, stageHeight = 600f,
            contentWidth = 1000f, contentHeight = 600f
        )
        assertEquals(state.offsetX + 30f, panned.offsetX, 0.01f)
    }

    @Test
    fun missingByDesignLabelsStayAbsentFromArcLayouts() {
        val roots = listOf(
            File("src/main/java/com/drdisagree/teledrive/presentation/preview"),
            File("android/src/main/java/com/drdisagree/teledrive/presentation/preview")
        )
        val dir = roots.firstOrNull { it.isDirectory }
            ?: error("Arc layout sources not found from ${File(".").absolutePath}")
        // ArcMoreTruth.kt owns the absent-label list itself; every
        // other Arc source must not offer those labels.
        val arcSources = dir.listFiles { f ->
            f.name.startsWith("Arc") && f.extension == "kt" &&
                f.name != "ArcMoreTruth.kt"
        }
            .orEmpty()
        assertTrue("Arc sources found", arcSources.isNotEmpty())
        for (file in arcSources) {
            val text = file.readText()
            for (label in ARC_ABSENT_LABELS) {
                assertFalse(
                    "${file.name} must not offer dead label '$label'",
                    text.contains("\"$label\"")
                )
            }
        }
    }
}
