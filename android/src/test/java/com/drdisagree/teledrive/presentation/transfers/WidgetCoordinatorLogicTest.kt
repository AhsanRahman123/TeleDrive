package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.WidgetFaceTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc263 widget redo: coordinator geometry, arbitration, morph
 * sequencing, face-painting colour and settings state. These pin
 * the exact vc262 recording failures: 336dp bars on a 360dp phone,
 * hide X pushed off-screen, widgets resting in the 3-button nav
 * zone, all three landing on each other, ghosting alpha, colour
 * that never paints the face, and Settings hiding the hidden state.
 */
class WidgetCoordinatorLogicTest {

    // itel S23 portrait: 360dp wide, status 24, 3-button nav 48,
    // app chrome: top bar zone 56 below status, bottom nav pill
    // zone 88 above the system nav inset.
    private fun phoneSafe() = widgetSafeRect(
        windowWidthDp = 360f, windowHeightDp = 800f,
        insetLeftDp = 0f, insetTopDp = 24f,
        insetRightDp = 0f, insetBottomDp = 48f,
        chromeTopDp = 56f, chromeBottomDp = 88f
    )

    @Test
    fun `safe rect excludes status, 3-button nav and app chrome`() {
        val safe = phoneSafe()
        assertEquals(0f, safe.left, 0.001f)
        assertEquals(80f, safe.top, 0.001f)
        assertEquals(360f, safe.right, 0.001f)
        // 800 - 48 system nav - 88 nav pill zone: nothing rests
        // in the bottom bar, ever.
        assertEquals(664f, safe.bottom, 0.001f)
        // Keyboard open: IME inset replaces the nav inset.
        val keyboard = widgetSafeRect(
            360f, 800f, 0f, 24f, 0f, 300f,
            chromeTopDp = 56f, chromeBottomDp = 88f
        )
        assertTrue(keyboard.bottom <= 800f - 300f)
        // Landscape with side cutout + side nav.
        val landscape = widgetSafeRect(
            800f, 360f, 48f, 0f, 48f, 0f,
            chromeTopDp = 48f, chromeBottomDp = 0f
        )
        assertEquals(48f, landscape.left, 0.001f)
        assertEquals(752f, landscape.right, 0.001f)
        assertEquals(360f, landscape.bottom, 0.001f)
    }

    @Test
    fun `per-kind widths are not 336dp bars on a 360dp phone`() {
        val safeWidth = phoneSafe().width
        for (kind in TransferWidgetKind.entries) {
            for (form in WidgetForm.entries) {
                val width = widgetFaceWidthDp(kind, form, safeWidth)
                assertTrue(
                    "$kind $form width $width must leave margins",
                    width <= safeWidth - 24f
                )
            }
        }
        // Idle is quiet and small, never the big Nothing card.
        assertTrue(
            widgetFaceWidthDp(
                TransferWidgetKind.CLEAN_CARD,
                WidgetForm.IDLE_MINIMAL, safeWidth
            ) <= 232f
        )
        assertTrue(
            widgetFaceWidthDp(
                TransferWidgetKind.CAPSULE,
                WidgetForm.IDLE_MINIMAL, safeWidth
            ) <= 200f
        )
        assertTrue(
            widgetFaceWidthDp(
                TransferWidgetKind.ISLAND,
                WidgetForm.IDLE_MINIMAL, safeWidth
            ) <= 128f
        )
        // Active faces are content-width, panel keeps side margins.
        assertTrue(
            widgetFaceWidthDp(
                TransferWidgetKind.CAPSULE, WidgetForm.ACTIVE, safeWidth
            ) < 336f
        )
        assertEquals(328f, widgetPanelWidthDp(safeWidth), 0.001f)
        assertEquals(480f, widgetPanelWidthDp(900f), 0.001f)
    }

    @Test
    fun `hide target is inside bounds at every snap slot`() {
        val safe = phoneSafe()
        for (kind in TransferWidgetKind.entries) {
            for (form in listOf(
                WidgetForm.IDLE_MINIMAL, WidgetForm.ACTIVE,
                WidgetForm.PAUSED, WidgetForm.FAILED, WidgetForm.PANEL
            )) {
                val width = widgetFaceWidthDp(kind, form, safe.width)
                val height = 64f
                // Every legal resting slot: corners, centre, edges.
                for ((cx, cy) in listOf(
                    0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f,
                    0.5f to 0.5f, 0f to 0.5f, 1f to 0.5f
                )) {
                    val anchor = widgetAnchorFor(kind, cx, cy)
                    val (x, y) = widgetTopLeftForAnchor(
                        kind, anchor, width, height, safe
                    )
                    val rect = WidgetRectDp(x, y, x + width, y + height)
                    assertTrue(
                        "$kind $form $cx,$cy rect $rect inside $safe",
                        safe.containsRect(rect)
                    )
                    val hide = hideButtonRectDp(rect)
                    assertTrue(
                        "$kind $form hide $hide inside $rect",
                        rect.containsRect(hide)
                    )
                    assertTrue(hide.width >= 48f && hide.height >= 48f)
                    assertTrue(hide.right <= 360f)
                }
            }
        }
    }

    @Test
    fun `snap zones are per-kind identity zones`() {
        val safe = phoneSafe()
        // Island dragged to the bottom still snaps to the top zone.
        val island = snapWidgetToZone(
            TransferWidgetKind.ISLAND, 100f, 600f, 200f, 56f, safe
        )
        assertEquals(safe.top + WIDGET_MARGIN_DP, island.second, 0.001f)
        // Card dragged to the top still snaps to the bottom zone.
        val card = snapWidgetToZone(
            TransferWidgetKind.CLEAN_CARD, 20f, 90f, 300f, 80f, safe
        )
        assertEquals(
            safe.bottom - WIDGET_MARGIN_DP - 80f, card.second, 0.001f
        )
        // Capsule snaps to a side edge, keeping its height place.
        val capsuleLeft = snapWidgetToZone(
            TransferWidgetKind.CAPSULE, 40f, 300f, 240f, 64f, safe
        )
        assertEquals(safe.left + WIDGET_MARGIN_DP, capsuleLeft.first, 0.001f)
        assertEquals(300f, capsuleLeft.second, 0.001f)
        val capsuleRight = snapWidgetToZone(
            TransferWidgetKind.CAPSULE, 200f, 300f, 240f, 64f, safe
        )
        assertEquals(
            safe.right - WIDGET_MARGIN_DP - 240f,
            capsuleRight.first, 0.001f
        )
        // Legacy centre fractions migrate to the nearest legal slot:
        // an island saved at the bottom returns to the top zone.
        val legacy = widgetAnchorFor(TransferWidgetKind.ISLAND, 0.5f, 0.95f)
        assertEquals(WidgetEdge.TOP, legacy.edge)
        val legacyCard = widgetAnchorFor(
            TransferWidgetKind.CLEAN_CARD, 0.5f, 0.05f
        )
        assertEquals(WidgetEdge.BOTTOM, legacyCard.edge)
    }

    @Test
    fun `arbitration never lets the three rest on each other`() {
        val safe = phoneSafe()
        // All three requested at exactly the same spot (the vc262
        // recording stack) plus a FAB obstacle bottom-right.
        val same = WidgetRectDp(60f, 300f, 300f, 364f)
        val fab = WidgetRectDp(360f - 88f, safe.bottom - 88f, 348f, safe.bottom)
        val placed = arbitrateWidgetRects(
            requested = TransferWidgetKind.entries.associateWith { same },
            safe = safe,
            obstacles = listOf(fab),
            priority = listOf(
                TransferWidgetKind.ISLAND,
                TransferWidgetKind.CAPSULE,
                TransferWidgetKind.CLEAN_CARD
            )
        )
        val rects = placed.values.toList()
        for (rect in rects) {
            assertTrue("inside safe: $rect", safe.containsRect(rect))
            assertFalse("clear of FAB: $rect", rect.intersects(fab))
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertFalse(
                    "no overlap ${rects[i]} vs ${rects[j]}",
                    rects[i].intersects(rects[j])
                )
            }
        }
        // Deterministic: same input, same placement.
        val again = arbitrateWidgetRects(
            requested = TransferWidgetKind.entries.associateWith { same },
            safe = safe,
            obstacles = listOf(fab),
            priority = listOf(
                TransferWidgetKind.ISLAND,
                TransferWidgetKind.CAPSULE,
                TransferWidgetKind.CLEAN_CARD
            )
        )
        assertEquals(placed, again)
        // A panel-sized request still fits inside the safe rect.
        val panel = arbitrateWidgetRects(
            requested = mapOf(
                TransferWidgetKind.CAPSULE to
                    WidgetRectDp(16f, 100f, 16f + 328f, 100f + 520f)
            ),
            safe = safe,
            obstacles = emptyList(),
            priority = listOf(TransferWidgetKind.CAPSULE)
        ).getValue(TransferWidgetKind.CAPSULE)
        assertTrue(safe.containsRect(panel))
    }

    @Test
    fun `one panel at a time`() {
        var open: TransferWidgetKind? = null
        open = toggleWidgetPanel(open, TransferWidgetKind.CAPSULE)
        assertEquals(TransferWidgetKind.CAPSULE, open)
        // Opening another closes the first by construction.
        open = toggleWidgetPanel(open, TransferWidgetKind.ISLAND)
        assertEquals(TransferWidgetKind.ISLAND, open)
        open = toggleWidgetPanel(open, TransferWidgetKind.ISLAND)
        assertEquals(null, open)
    }

    @Test
    fun `morph background is opaque and words wait for the shape`() {
        for (progress in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            assertEquals(
                1f, widgetMorphBackgroundAlpha(progress), 0.001f
            )
        }
        // Panel words absent through most of the morph.
        assertEquals(0f, widgetMorphWordsAlpha(0f), 0.001f)
        assertEquals(0f, widgetMorphWordsAlpha(0.5f), 0.001f)
        assertEquals(0f, widgetMorphWordsAlpha(0.69f), 0.001f)
        assertEquals(1f, widgetMorphWordsAlpha(1f), 0.001f)
        // Face words leave fast, never crossfade at equal alpha.
        assertEquals(1f, widgetMorphFaceWordsAlpha(0f), 0.001f)
        assertEquals(0f, widgetMorphFaceWordsAlpha(0.5f), 0.001f)
        for (progress in listOf(0.1f, 0.2f, 0.3f, 0.4f)) {
            assertTrue(
                widgetMorphFaceWordsAlpha(progress) +
                    widgetMorphWordsAlpha(progress) <= 1.001f
            )
        }
        // Reduced motion swaps (nearly) instantly.
        assertTrue(widgetMorphDurationMs(reducedMotion = true, expanding = true) <= 100L)
        assertTrue(widgetMorphDurationMs(reducedMotion = false, expanding = true) in 300L..450L)
        assertTrue(
            widgetMorphDurationMs(reducedMotion = false, expanding = false) <
                widgetMorphDurationMs(reducedMotion = false, expanding = true)
        )
    }

    @Test
    fun `form follows honest state with quiet idle`() {
        assertEquals(
            WidgetForm.IDLE_MINIMAL,
            widgetFormFor(0, 0, 0, 0, panelOpen = false, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.ACTIVE,
            widgetFormFor(3, 0, 0, 0, panelOpen = false, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.PAUSED,
            widgetFormFor(0, 2, 0, 0, panelOpen = false, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.FAILED,
            widgetFormFor(0, 0, 1, 0, panelOpen = false, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.DONE,
            widgetFormFor(0, 0, 0, 4, panelOpen = false, hidden = false, doneTransient = true)
        )
        // Done settles back to quiet idle, never a big empty card.
        assertEquals(
            WidgetForm.IDLE_MINIMAL,
            widgetFormFor(0, 0, 0, 4, panelOpen = false, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.PANEL,
            widgetFormFor(3, 0, 0, 0, panelOpen = true, hidden = false, doneTransient = false)
        )
        assertEquals(
            WidgetForm.HIDDEN,
            widgetFormFor(3, 0, 0, 0, panelOpen = true, hidden = true, doneTransient = false)
        )
    }

    @Test
    fun `corner tab carries status identity not just the name`() {
        val active = widgetTabLabel(
            TransferWidgetKind.CAPSULE, active = 3, paused = 0,
            failed = 0, done = 0, percent = 42, hasProgress = true,
            uploading = true, downloading = false
        )
        assertTrue(active.contains("Capsule"))
        assertTrue(active.contains("3"))
        assertTrue(active.contains("42%"))
        val paused = widgetTabLabel(
            TransferWidgetKind.CLEAN_CARD, active = 0, paused = 2,
            failed = 0, done = 0, percent = 0, hasProgress = false,
            uploading = false, downloading = false
        )
        assertTrue(paused.contains("Paused"))
        assertTrue(paused.contains("2"))
        val failed = widgetTabLabel(
            TransferWidgetKind.ISLAND, active = 0, paused = 0,
            failed = 2, done = 0, percent = 0, hasProgress = false,
            uploading = false, downloading = false
        )
        assertTrue(failed.contains("failed"))
        val idle = widgetTabLabel(
            TransferWidgetKind.ISLAND, active = 0, paused = 0,
            failed = 0, done = 0, percent = 0, hasProgress = false,
            uploading = false, downloading = false
        )
        assertTrue(idle.contains("Island"))
        assertTrue(idle.length > "Island".length)
    }

    @Test
    fun `settings label says hidden out loud`() {
        assertEquals(
            "Off",
            widgetSettingsStateLabel(
                enabled = false, hidden = true, form = WidgetForm.HIDDEN
            )
        )
        val hidden = widgetSettingsStateLabel(
            enabled = true, hidden = true, form = WidgetForm.HIDDEN
        )
        assertTrue(hidden.contains("Hidden"))
        assertTrue(hidden.contains("Show"))
        assertTrue(
            widgetSettingsStateLabel(true, false, WidgetForm.ACTIVE)
                .contains("moving")
        )
        assertTrue(
            widgetSettingsStateLabel(true, false, WidgetForm.IDLE_MINIMAL)
                .contains("quiet")
        )
    }

    @Test
    fun `chosen colour paints the face with readable words`() {
        for (preset in 0..15) {
            for (tone in WidgetFaceTone.entries) {
                for (appDark in listOf(false, true)) {
                    val colours = widgetFaceColours(
                        WidgetColourSpec(preset = preset, tone = tone),
                        appDarkTheme = appDark
                    )
                    // Face is painted, not plain white/near-black,
                    // except the white/black presets whose face is
                    // honestly that colour family.
                    if (preset !in listOf(14, 15)) {
                        assertTrue(
                            "preset $preset tone $tone face painted",
                            colours.faceArgb != 0xFFFFFFFF.toInt() &&
                                colours.faceArgb != 0xFF171B22.toInt()
                        )
                    }
                    // Words readable on the painted face (WCAG AA).
                    assertTrue(
                        "preset $preset tone $tone dark=$appDark text contrast " +
                            contrastRatioArgb(colours.textArgb, colours.faceArgb),
                        contrastRatioArgb(colours.textArgb, colours.faceArgb) >= 4.5
                    )
                    assertTrue(
                        contrastRatioArgb(colours.mutedArgb, colours.faceArgb) >= 3.0
                    )
                    // Ring/bar accent visible against the face.
                    assertTrue(
                        "preset $preset accent contrast",
                        contrastRatioArgb(colours.accentArgb, colours.faceArgb) >= 2.5
                    )
                    // Background fully opaque at every frame.
                    assertEquals(
                        0xFF, (colours.faceArgb ushr 24) and 0xFF
                    )
                }
            }
        }
        // Two-colour fade paints a gradient face: both ends tinted.
        val fade = widgetFaceColours(
            WidgetColourSpec(preset = 7, fadeArgb = 0xFFDB2777.toInt()),
            appDarkTheme = false
        )
        assertTrue(fade.faceArgb != fade.faceFadeArgb)
        assertTrue(
            contrastRatioArgb(fade.textArgb, fade.faceFadeArgb) >= 4.5
        )
    }

    @Test
    fun `talkback description is one clear sentence`() {
        val active = widgetContentDescription(
            TransferWidgetKind.CAPSULE, WidgetForm.ACTIVE,
            active = 3, paused = 0, failed = 0,
            percent = 42, hasProgress = true
        )
        assertTrue(active.contains("Capsule"))
        assertTrue(active.contains("3"))
        assertTrue(active.contains("42 percent"))
        val hidden = widgetContentDescription(
            TransferWidgetKind.ISLAND, WidgetForm.HIDDEN,
            active = 0, paused = 2, failed = 0,
            percent = 0, hasProgress = false
        )
        assertTrue(hidden.contains("hidden", ignoreCase = true))
        assertTrue(hidden.contains("2"))
    }
}
