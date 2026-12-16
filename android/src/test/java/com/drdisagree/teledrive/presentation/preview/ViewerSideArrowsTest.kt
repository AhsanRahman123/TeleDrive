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

    // ---- vc209 ITEM 3: page-kind scoping ----

    @Test
    fun `side arrows never appear on an archive list page`() {
        // The vc208 scope defect: arrows composed over the archive
        // landing and folder-list pages, on top of tappable rows, where
        // no file is open. The list kind loses to BOTH chrome states.
        assertFalse(sideArrowsVisible(SideArrowsPageKind.ARCHIVE_LIST, controlsVisible = true))
        assertFalse(sideArrowsVisible(SideArrowsPageKind.ARCHIVE_LIST, controlsVisible = false))
    }

    @Test
    fun `side arrows on viewer pages keep the vc208 chrome rule`() {
        // A Files file page and an archive ENTRY page are both "a file
        // is open in a viewer": the arrows remain exactly the chrome
        // visibility there — vc208 behaviour, unchanged.
        for (kind in listOf(SideArrowsPageKind.FILE_VIEWER, SideArrowsPageKind.ARCHIVE_ENTRY)) {
            assertTrue(sideArrowsVisible(kind, controlsVisible = true))
            assertFalse(sideArrowsVisible(kind, controlsVisible = false))
        }
    }

    @Test
    fun `only archive content maps to the list page kind`() {
        // The Files pager gate reads the settled page's own resolved
        // content: only PreviewContent.Archive renders a list instead of
        // a viewer. Loading is a viewer page — its file IS open and
        // resolving, so it must not lose its arrows mid-load.
        assertEquals(
            SideArrowsPageKind.ARCHIVE_LIST,
            sideArrowsPageKind(PreviewContent.Archive(entries = emptyList(), format = "ZIP"))
        )
        assertEquals(
            SideArrowsPageKind.FILE_VIEWER,
            sideArrowsPageKind(PreviewContent.Loading())
        )
        assertEquals(
            SideArrowsPageKind.FILE_VIEWER,
            sideArrowsPageKind(PreviewContent.Pdf(path = "/tmp/a.pdf"))
        )
        assertEquals(
            SideArrowsPageKind.FILE_VIEWER,
            sideArrowsPageKind(PreviewContent.Html(text = "<p>x</p>", truncated = false))
        )
        assertEquals(
            SideArrowsPageKind.FILE_VIEWER,
            sideArrowsPageKind(PreviewContent.Image(model = "cover.jpg"))
        )
    }

    // ---- vc218 ITEM A (D19): the alt player owns its pages' chrome ----

    @Test
    fun `alt player owns chrome only on alternate-style audio pages`() {
        val audioLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp3", isAudio = true)
        val audioStreamed = PreviewContent.StreamedMedia(remoteFileId = "1", isAudio = true)
        val videoLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp4", isAudio = false)
        val videoStreamed = PreviewContent.StreamedMedia(remoteFileId = "2", isAudio = false)

        for (style in listOf(PlayerStyle.CLASSIC, PlayerStyle.M3_EXPRESSIVE, PlayerStyle.IMMERSIVE)) {
            assertTrue(altPlayerOwnsChrome(audioLocal, style))
            assertTrue(altPlayerOwnsChrome(audioStreamed, style))
            // A video page under an alternate style is NOT the alt audio
            // player — its stock header stays.
            assertFalse(altPlayerOwnsChrome(videoLocal, style))
            assertFalse(altPlayerOwnsChrome(videoStreamed, style))
            assertFalse(altPlayerOwnsChrome(PreviewContent.Loading(), style))
            assertFalse(altPlayerOwnsChrome(PreviewContent.Image(model = "cover.jpg"), style))
            assertFalse(altPlayerOwnsChrome(PreviewContent.Pdf(path = "/tmp/a.pdf"), style))
        }
        // The stock style never hands its chrome over, on any page.
        for (content in listOf(audioLocal, audioStreamed, videoLocal, PreviewContent.Loading())) {
            assertFalse(altPlayerOwnsChrome(content, PlayerStyle.STOCK))
        }
        assertFalse(altPlayerOwnsChrome(null, PlayerStyle.CLASSIC))
    }

    // ---- vc235: the Arc video player owns its pages' chrome ----

    @Test
    fun `arc video owns chrome only on arc-style video pages`() {
        val videoLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp4", isAudio = false)
        val videoStreamed = PreviewContent.StreamedMedia(remoteFileId = "2", isAudio = false)
        val audioLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp3", isAudio = true)
        val audioStreamed = PreviewContent.StreamedMedia(remoteFileId = "1", isAudio = true)

        assertTrue(arcVideoOwnsChrome(videoLocal, PlayerStyle.VIDEO_ARC))
        assertTrue(arcVideoOwnsChrome(videoStreamed, PlayerStyle.VIDEO_ARC))
        // Audio pages are never Arc video, whatever the video theme.
        assertFalse(arcVideoOwnsChrome(audioLocal, PlayerStyle.VIDEO_ARC))
        assertFalse(arcVideoOwnsChrome(audioStreamed, PlayerStyle.VIDEO_ARC))
        assertFalse(arcVideoOwnsChrome(PreviewContent.Loading(), PlayerStyle.VIDEO_ARC))
        assertFalse(arcVideoOwnsChrome(PreviewContent.Image(model = "cover.jpg"), PlayerStyle.VIDEO_ARC))
        assertFalse(arcVideoOwnsChrome(PreviewContent.Pdf(path = "/tmp/a.pdf"), PlayerStyle.VIDEO_ARC))
        assertFalse(arcVideoOwnsChrome(null, PlayerStyle.VIDEO_ARC))
        // Stock (and any unknown value) never hands chrome over.
        for (style in listOf(PlayerStyle.VIDEO_STOCK, PlayerStyle.CLASSIC, "arc")) {
            assertFalse(arcVideoOwnsChrome(videoLocal, style))
            assertFalse(arcVideoOwnsChrome(videoStreamed, style))
        }
    }

    @Test
    fun `archive arc video only for video entries under the arc theme`() {
        val video = ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 2)
        assertTrue(archiveEntryUsesArcVideo(video, PlayerStyle.VIDEO_ARC))
        assertFalse(archiveEntryUsesArcVideo(video, PlayerStyle.VIDEO_STOCK))
        // The placeholder is a loading state with no player yet — its
        // header stays even under Arc.
        assertFalse(
            archiveEntryUsesArcVideo(
                ArchiveEntryPreview.VideoPlaceholder("b.mp4", 3, 4096L),
                PlayerStyle.VIDEO_ARC
            )
        )
        for (preview in listOf(
            ArchiveEntryPreview.Image("a.jpg", "/tmp/a.jpg", 0),
            ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 1),
            ArchiveEntryPreview.Text("a.txt", "hello", 4),
            ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 5)
        )) {
            assertFalse(archiveEntryUsesArcVideo(preview, PlayerStyle.VIDEO_ARC))
        }
    }

    // ---- vc237: the Arc audio player owns its pages' chrome ----

    @Test
    fun `arc audio owns chrome only on arc-style audio pages`() {
        val audioLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp3", isAudio = true)
        val audioStreamed = PreviewContent.StreamedMedia(remoteFileId = "1", isAudio = true)
        val videoLocal = PreviewContent.LocalMedia(path = "/tmp/a.mp4", isAudio = false)
        val videoStreamed = PreviewContent.StreamedMedia(remoteFileId = "2", isAudio = false)

        assertTrue(arcAudioOwnsChrome(audioLocal, PlayerStyle.ARC))
        assertTrue(arcAudioOwnsChrome(audioStreamed, PlayerStyle.ARC))
        // Video pages are never Arc audio, whatever the audio theme.
        assertFalse(arcAudioOwnsChrome(videoLocal, PlayerStyle.ARC))
        assertFalse(arcAudioOwnsChrome(videoStreamed, PlayerStyle.ARC))
        assertFalse(arcAudioOwnsChrome(PreviewContent.Loading(), PlayerStyle.ARC))
        assertFalse(arcAudioOwnsChrome(PreviewContent.Image(model = "cover.jpg"), PlayerStyle.ARC))
        assertFalse(arcAudioOwnsChrome(PreviewContent.Pdf(path = "/tmp/a.pdf"), PlayerStyle.ARC))
        assertFalse(arcAudioOwnsChrome(null, PlayerStyle.ARC))
        // Stock and the Limusic styles keep the edge arrows exactly.
        for (style in listOf(
            PlayerStyle.STOCK,
            PlayerStyle.CLASSIC,
            PlayerStyle.M3_EXPRESSIVE,
            PlayerStyle.IMMERSIVE,
            "arc"
        )) {
            assertFalse(arcAudioOwnsChrome(audioLocal, style))
            assertFalse(arcAudioOwnsChrome(audioStreamed, style))
        }
    }

    @Test
    fun `archive arc audio only for audio entries under the arc theme`() {
        val audio = ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 1)
        assertTrue(archiveEntryUsesArcAudio(audio, PlayerStyle.ARC))
        assertFalse(archiveEntryUsesArcAudio(audio, PlayerStyle.STOCK))
        assertFalse(archiveEntryUsesArcAudio(audio, PlayerStyle.CLASSIC))
        for (preview in listOf(
            ArchiveEntryPreview.Image("a.jpg", "/tmp/a.jpg", 0),
            ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 2),
            ArchiveEntryPreview.Text("a.txt", "hello", 4),
            ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 5)
        )) {
            assertFalse(archiveEntryUsesArcAudio(preview, PlayerStyle.ARC))
        }
    }

    // ---- vc209 ITEM 3: ONE pair on archive entry pages ----

    @Test
    fun `the header step pair is suppressed wherever it could render on an entry page`() {
        // Wherever the overlay header itself would show for a multi-entry
        // archive, the edge arrows are active (same visibility rule, and
        // a step exists at every position of a 2+ sequence) — so the
        // header pair must yield: one pair per screen, the edge pair.
        val previews: List<ArchiveEntryPreview> = listOf(
            ArchiveEntryPreview.Image("a.jpg", "/tmp/a.jpg", 0),
            ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 1),
            ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 2),
            ArchiveEntryPreview.VideoPlaceholder("b.mp4", 3, 4096L),
            ArchiveEntryPreview.Text("a.txt", "hello", 4),
            ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 5)
        )
        for (preview in previews) {
            for (controls in listOf(true, false)) {
                for (count in 2..5) {
                    for (position in 0 until count) {
                        if (archiveOverlayHeaderVisible(preview, controls)) {
                            assertFalse(
                                "header pair must yield to the edge pair for $preview " +
                                    "controls=$controls position=$position/$count",
                                archiveHeaderStepPairVisible(preview, controls, position, count)
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `the header step pair is not suppressed when the edge arrows are inactive`() {
        // Media entry with controls hidden: the header itself is hidden
        // by archiveOverlayHeaderVisible, so this rule is not what hides
        // the pair there — it must not claim otherwise.
        val video = ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 0)
        assertTrue(
            archiveHeaderStepPairVisible(
                video, overlayControlsVisible = false, pagerPosition = 0, pagerCount = 3
            )
        )
        // A single-entry archive has no edge step at all, so nothing is
        // suppressed by this rule (the call site's pagerCount > 1 gate
        // still keeps the pair off screen there, as before).
        val pdf = ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 0)
        assertTrue(
            archiveHeaderStepPairVisible(
                pdf, overlayControlsVisible = true, pagerPosition = 0, pagerCount = 1
            )
        )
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
