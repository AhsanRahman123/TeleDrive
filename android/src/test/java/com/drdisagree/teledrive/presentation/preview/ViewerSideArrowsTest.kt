package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc208 NAV: the pure rule behind the in-viewer Previous/Next side arrows
 * (ViewerSideArrows). The arrows are viewer chrome, not a separate layer:
 * they show exactly when the surface's own controls/header show and hide
 * when they hide (Pranto, 2026-12-05 — one tap shows everything, one tap
 * hides everything), and they step with the header buttons' linear
 * viewerStepTarget semantics (no wrap). The composable half — not
 * composed at all while hidden, so hidden arrows take no touches — is a
 * composition behaviour and is argued in the slice note, not here.
 */
class ViewerSideArrowsTest {

    // ---- Visibility: the arrows ARE the controls' visibility ----

    @Test
    fun `side arrows are visible exactly when the surface controls are`() {
        assertTrue(sideArrowsVisible(controlsVisible = true))
        assertFalse(sideArrowsVisible(controlsVisible = false))
    }

    @Test
    fun `a tap toggles the side arrows together with the controls`() {
        // The surfaces route their tap through toggledControlsVisible and
        // feed the result to both their controls and the arrows, so the
        // two can never drift: hidden controls always mean hidden arrows.
        var controlsVisible = true
        repeat(4) {
            controlsVisible = toggledControlsVisible(controlsVisible)
            assertEquals(controlsVisible, sideArrowsVisible(controlsVisible))
        }
    }

    // ---- In-zip overlay: the header rule decides, per entry type ----

    @Test
    fun `in-zip side arrows follow the controls state on media entries`() {
        val media = listOf(
            ArchiveEntryPreview.Image("a.jpg", "/tmp/a.jpg", 0),
            ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 1),
            ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 2)
        )
        for (preview in media) {
            assertTrue(
                sideArrowsVisible(archiveOverlayHeaderVisible(preview, overlayControlsVisible = true))
            )
            assertFalse(
                sideArrowsVisible(archiveOverlayHeaderVisible(preview, overlayControlsVisible = false))
            )
        }
    }

    @Test
    fun `in-zip PDF entries always have their side arrows`() {
        // The headline complaint: a PDF entry inside an archive trapped
        // the user — no usable sibling navigation. A PDF entry's header
        // never hides (archiveOverlayHeaderVisible), so its arrows are
        // composed whatever the persisted controls state says — even the
        // state left over from hiding controls on a previous video entry.
        val pdf = ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 4)
        assertTrue(
            sideArrowsVisible(archiveOverlayHeaderVisible(pdf, overlayControlsVisible = true))
        )
        assertTrue(
            sideArrowsVisible(archiveOverlayHeaderVisible(pdf, overlayControlsVisible = false))
        )
        // Same for the other non-media entries, matching their headers.
        val text = ArchiveEntryPreview.Text("a.txt", "hello", 3)
        val placeholder = ArchiveEntryPreview.VideoPlaceholder("b.mp4", 5, 4096L)
        for (preview in listOf(text, placeholder)) {
            assertTrue(
                sideArrowsVisible(archiveOverlayHeaderVisible(preview, overlayControlsVisible = false))
            )
        }
    }

    // ---- Stepping: same linear semantics as the header pair ----

    @Test
    fun `side arrow enablement matches where a step target exists`() {
        // The composable enables each arrow from viewerHasPreviousFile /
        // viewerHasNextFile and steps via viewerStepTarget, exactly like
        // the header < > pair — so an arrow is tappable precisely when a
        // step exists, and disabled (never wrapping) at the ends.
        for (count in 1..8) {
            for (page in 0 until count) {
                assertEquals(
                    viewerStepTarget(page, count, -1) != null,
                    viewerHasPreviousFile(page)
                )
                assertEquals(
                    viewerStepTarget(page, count, 1) != null,
                    viewerHasNextFile(page, count)
                )
            }
        }
    }

    @Test
    fun `a single file sequence offers no side arrow step`() {
        // ViewerSideArrows composes nothing when neither side has a file,
        // mirroring the header pair being omitted for a single file.
        assertFalse(viewerHasPreviousFile(0))
        assertFalse(viewerHasNextFile(0, 1))
        assertFalse(viewerHasNextFile(0, 0))
    }

    @Test
    fun `side arrow steps walk the counter sequence without wrapping`() {
        // Left from page 4 of 47 lands on 3, right on 5 — the same pages
        // the header buttons reach — and the ends are no-ops, so a
        // disabled arrow's callback can never wrap the sequence.
        assertEquals(3, viewerStepTarget(currentPage = 4, pageCount = 47, delta = -1))
        assertEquals(5, viewerStepTarget(currentPage = 4, pageCount = 47, delta = 1))
        assertEquals(null, viewerStepTarget(currentPage = 0, pageCount = 47, delta = -1))
        assertEquals(null, viewerStepTarget(currentPage = 46, pageCount = 47, delta = 1))
    }
}
