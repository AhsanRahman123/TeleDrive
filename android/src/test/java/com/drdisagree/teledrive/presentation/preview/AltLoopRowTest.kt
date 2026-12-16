package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc240 LOOP slice: merged 3-state loop button (Classic / M3 Expressive /
 * Immersive utility + queue pills), speed in the second loop position,
 * whole rows visible without scrolling at 360dp portrait and landscape,
 * >=48dp touch targets (Classic 44/46dp visuals kept).
 *
 * The toggle simulation below mirrors AltAudioPlayer's real toggle
 * semantics exactly: toggleAll flips repeatAll and clears repeatOne when
 * turning all on; toggleOne flips repeatOne and clears repeatAll when
 * turning one on. loopCycleToggles is the production plan the merged
 * buttons execute, so reaching the target mode here is the seam proof.
 */
class AltLoopRowTest {

    private data class LoopState(val all: Boolean, val one: Boolean)

    private fun toggleAll(s: LoopState): LoopState {
        val all = !s.all
        return LoopState(all = all, one = if (all && s.one) false else s.one)
    }

    private fun toggleOne(s: LoopState): LoopState {
        val one = !s.one
        return LoopState(all = if (one) false else s.all, one = one)
    }

    private fun applyPlan(s: LoopState, reverse: Boolean): LoopState =
        loopCycleToggles(s.all, s.one, reverse).fold(s) { acc, toggle ->
            when (toggle) {
                AltLoopToggle.REPEAT_ALL -> toggleAll(acc)
                AltLoopToggle.REPEAT_ONE -> toggleOne(acc)
            }
        }

    private fun modeOf(s: LoopState): AltLoopMode = altLoopMode(s.all, s.one)

    // ---- cycle table -------------------------------------------------

    @Test
    fun tapCycleIsOffAllOneOff() {
        assertEquals(AltLoopMode.ALL, nextLoopMode(all = false, one = false, reverse = false))
        assertEquals(AltLoopMode.ONE, nextLoopMode(all = true, one = false, reverse = false))
        assertEquals(AltLoopMode.OFF, nextLoopMode(all = false, one = true, reverse = false))
    }

    @Test
    fun longPressCycleIsOffOneAllOff() {
        assertEquals(AltLoopMode.ONE, nextLoopMode(all = false, one = false, reverse = true))
        assertEquals(AltLoopMode.ALL, nextLoopMode(all = false, one = true, reverse = true))
        assertEquals(AltLoopMode.OFF, nextLoopMode(all = true, one = false, reverse = true))
    }

    @Test
    fun dualTrueReadsAsLoopOneAndNeverPersists() {
        assertEquals(AltLoopMode.ONE, altLoopMode(all = true, one = true))
        assertEquals(AltLoopMode.OFF, nextLoopMode(all = true, one = true, reverse = false))
        assertEquals(AltLoopMode.ALL, nextLoopMode(all = true, one = true, reverse = true))
    }

    @Test
    fun togglePlanReachesTargetFromEveryInputBothDirections() {
        val inputs = listOf(
            LoopState(all = false, one = false),
            LoopState(all = true, one = false),
            LoopState(all = false, one = true),
            LoopState(all = true, one = true)
        )
        for (input in inputs) {
            for (reverse in listOf(false, true)) {
                val target = nextLoopMode(input.all, input.one, reverse)
                val landed = applyPlan(input, reverse)
                assertEquals(
                    "from $input reverse=$reverse must land on $target, landed $landed",
                    target, modeOf(landed)
                )
                assertFalse("never both true: $landed", landed.all && landed.one)
            }
        }
    }

    @Test
    fun togglePlanMatchesArcSequenceForNormalStates() {
        // Arc's proven sequence, per spec.
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ALL),
            loopCycleToggles(all = false, one = false, reverse = false)
        )
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ALL, AltLoopToggle.REPEAT_ONE),
            loopCycleToggles(all = true, one = false, reverse = false)
        )
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ONE),
            loopCycleToggles(all = false, one = true, reverse = false)
        )
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ONE),
            loopCycleToggles(all = false, one = false, reverse = true)
        )
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ALL),
            loopCycleToggles(all = false, one = true, reverse = true)
        )
        assertEquals(
            listOf(AltLoopToggle.REPEAT_ALL),
            loopCycleToggles(all = true, one = false, reverse = true)
        )
    }

    @Test
    fun threeTapsAndThreeLongPressesReturnToOff() {
        var s = LoopState(all = false, one = false)
        repeat(3) { s = applyPlan(s, reverse = false) }
        assertEquals(AltLoopMode.OFF, modeOf(s))
        repeat(3) { s = applyPlan(s, reverse = true) }
        assertEquals(AltLoopMode.OFF, modeOf(s))
    }

    @Test
    fun stateIsNeverCarriedByColourAlone() {
        // Distinct spoken state + instruction per mode; Loop one also has
        // its own glyph / pill label in the layouts (source checks below).
        assertEquals("Loop off", altLoopLabel(AltLoopMode.OFF))
        assertEquals("Loop all", altLoopLabel(AltLoopMode.ALL))
        assertEquals("Loop one", altLoopLabel(AltLoopMode.ONE))
        assertEquals(
            "Loop off. Tap for loop all, long-press for loop one",
            altLoopContentDescription(AltLoopMode.OFF)
        )
        assertEquals(
            "Loop all. Tap for loop one, long-press to turn loop off",
            altLoopContentDescription(AltLoopMode.ALL)
        )
        assertEquals(
            "Loop one. Tap to turn loop off, long-press for loop all",
            altLoopContentDescription(AltLoopMode.ONE)
        )
    }

    // ---- More sheet two-way sync (same toggles, same state) ----------

    @Test
    fun moreSheetTogglesAndMergedButtonAlwaysAgree() {
        // Sheet: Repeat all on from Loop one -> Loop all, one row off.
        var s = toggleAll(LoopState(all = false, one = true))
        assertEquals(AltLoopMode.ALL, modeOf(s))
        // Sheet: Repeat one on from Loop all -> Loop one, all row off.
        s = toggleOne(s)
        assertEquals(AltLoopMode.ONE, modeOf(s))
        // Sheet: turning the active row off -> Loop off.
        s = toggleOne(s)
        assertEquals(AltLoopMode.OFF, modeOf(s))
        s = toggleAll(s)
        assertEquals(AltLoopMode.ALL, modeOf(s))
        s = toggleAll(s)
        assertEquals(AltLoopMode.OFF, modeOf(s))
        // Button cycle writes through the same toggles, so the sheet rows
        // (bound to state.repeatAll / state.repeatOne) must reflect it.
        s = applyPlan(s, reverse = false)
        assertTrue(s.all); assertFalse(s.one)
        s = applyPlan(s, reverse = false)
        assertFalse(s.all); assertTrue(s.one)
        s = applyPlan(s, reverse = false)
        assertFalse(s.all); assertFalse(s.one)
    }

    // ---- row geometry ------------------------------------------------

    @Test
    fun classicRowFits360PortraitAndLandscapeCapped() {
        // 360 portrait, 24dp page padding each side -> 312 available.
        assertTrue(altClassicRowFits(availableWidthDp = 312f))
        assertTrue(altClassicRowTouchGapDp(availableWidthDp = 312f) >= 0f)
        // Landscape ~800 wide -> 752 available, cluster capped, not stretched.
        assertTrue(altClassicRowFits(availableWidthDp = 752f))
        assertEquals(
            altClassicRowTouchGapDp(availableWidthDp = ALT_CLASSIC_ROW_MAX_WIDTH_DP),
            altClassicRowTouchGapDp(availableWidthDp = 752f),
            0.001f
        )
        // Six controls, 44dp squares + 46dp speed circle visuals, 48 touch.
        assertEquals(6, ALT_CLASSIC_VISUAL_WIDTHS_DP.size)
        assertTrue(ALT_CLASSIC_VISUAL_WIDTHS_DP.all { it <= ALT_LOOP_TOUCH_DP })
        assertEquals(48f, ALT_LOOP_TOUCH_DP, 0.001f)
    }

    @Test
    fun classicPlantedSeventhControlGoesRed() {
        val planted = ALT_CLASSIC_VISUAL_WIDTHS_DP + 44f
        assertFalse(
            "a 7th control must not fit 312dp at 48dp touch",
            altClassicRowFits(availableWidthDp = 312f, visualWidthsDp = planted)
        )
    }

    @Test
    fun expressiveSixSlotsClear48TouchAt360() {
        // 312 available, six weight slots, 3dp gaps.
        val slot = altExpressiveSlotWidthDp(availableWidthDp = 312f, slotCount = 6)
        assertEquals(49.5f, slot, 0.001f)
        assertTrue(slot >= 48f)
        // Landscape slots only widen.
        assertTrue(altExpressiveSlotWidthDp(availableWidthDp = 752f, slotCount = 6) > slot)
        // Planted 7th slot drops under 48dp touch (the old row's defect).
        assertTrue(altExpressiveSlotWidthDp(availableWidthDp = 312f, slotCount = 7) < 48f)
    }

    @Test
    fun immersiveUtilityAndQueuePillsFit() {
        // Utility: 4 glyphs, 48 touch, visual gap preserved, centred in 320.
        assertTrue(altImmersiveUtilityWidthDp(controlCount = 4) <= 320f)
        assertEquals(48f, ALT_LOOP_TOUCH_DP, 0.001f)
        // Queue pills at 360 with 52dp side padding -> 256 available;
        // longest loop label must fit beside Shuffle.
        assertTrue(
            altImmersiveQueuePillsFit(
                availableWidthDp = 256f,
                labels = listOf("Shuffle", "Loop one")
            )
        )
        assertTrue(
            altImmersiveQueuePillsFit(
                availableWidthDp = 256f,
                labels = listOf("Shuffle", "Loop off")
            )
        )
        // The old three-pill row is the clipped defect: it must not fit.
        assertFalse(
            altImmersiveQueuePillsFit(
                availableWidthDp = 256f,
                labels = listOf("Shuffle", "Repeat all", "Repeat one")
            )
        )
    }

    // ---- layout source contract --------------------------------------

    private fun previewSource(name: String): String {
        val roots = listOf(
            File("src/main/java/com/drdisagree/teledrive/presentation/preview"),
            File("android/src/main/java/com/drdisagree/teledrive/presentation/preview")
        )
        val dir = roots.firstOrNull { it.isDirectory }
            ?: error("preview sources not found from ${File(".").absolutePath}")
        return File(dir, name).readText()
    }

    private fun assertOrder(source: String, vararg markers: String) {
        var previous = -1
        for (marker in markers) {
            val index = source.indexOf(marker, previous + 1)
            assertTrue("marker '$marker' missing or out of order", index > previous)
            previous = index
        }
    }

    @Test
    fun classicRowOrderMergedAndNeverScrolls() {
        val classic = previewSource("AltPlayerClassic.kt")
        assertFalse("Classic bottom row must not scroll", classic.contains("horizontalScroll"))
        assertOrder(
            classic,
            "ALT_TIMER_BUTTON_TAG",
            "ALT_LOOP_BUTTON_TAG",
            "ALT_SPEED_BUTTON_TAG",
            "ALT_LYRICS_BUTTON_TAG",
            "Icons.Filled.Shuffle",
            "ALT_QUEUE_BUTTON_TAG"
        )
        // One merged button: no separate Repeat all / Repeat one squares.
        assertFalse(classic.contains("\"Repeat all\""))
        assertFalse(classic.contains("\"Repeat one\""))
        assertTrue(classic.contains("Icons.Filled.RepeatOne"))
    }

    @Test
    fun expressiveRowOrderSpeedInSecondLoopPosition() {
        val expressive = previewSource("AltPlayerExpressive.kt")
        // Timer | Shuffle | Loop | Speed | Lyrics | Queue
        assertOrder(
            expressive,
            "ALT_TIMER_BUTTON_TAG",
            "Icons.Filled.Shuffle",
            "ALT_LOOP_BUTTON_TAG",
            "ALT_SPEED_BUTTON_TAG",
            "ALT_LYRICS_BUTTON_TAG",
            "ALT_QUEUE_BUTTON_TAG"
        )
        assertFalse(expressive.contains("\"Repeat all\""))
        assertFalse(expressive.contains("\"Repeat one\""))
        assertTrue(expressive.contains("Icons.Filled.RepeatOne"))
    }

    @Test
    fun immersiveUtilityAndQueuePillsMergedSpeedStaysInDock() {
        val immersive = previewSource("AltPlayerImmersive.kt")
        assertFalse(immersive.contains("\"Repeat all\""))
        assertFalse(immersive.contains("\"Repeat one\""))
        assertTrue(immersive.contains("Icons.Filled.RepeatOne"))
        // Queue pill carries the state label itself.
        assertTrue(immersive.contains("altLoopLabel("))
        // Speed exists once, in the dock capsule.
        assertEquals(
            1,
            immersive.split("ALT_SPEED_BUTTON_TAG").size - 1
        )
        // Both merged surfaces carry the loop tag (utility + queue pill);
        // they are never on screen together (Player view vs Queue view).
        assertEquals(
            2,
            immersive.split("ALT_LOOP_BUTTON_TAG").size - 1
        )
    }

    @Test
    fun moreSheetKeepsBothToggleRowsBoundToSameState() {
        val common = previewSource("AltPlayerCommon.kt")
        assertTrue(
            common.contains(
                "AltMoreToggleRow(\"Repeat all\", state.repeatAll) { actions.onToggleRepeatAll() }"
            )
        )
        assertTrue(
            common.contains(
                "AltMoreToggleRow(\"Repeat one\", state.repeatOne) { actions.onToggleRepeatOne() }"
            )
        )
        assertTrue(common.contains("ALT_LOOP_BUTTON_TAG"))
    }
}
