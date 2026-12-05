package com.drdisagree.teledrive.presentation.preview

/**
 * Pure viewer logic shared by the Files viewer, the in-zip viewer and the
 * local-file viewer (vc186 round 3: A3, A7, A11). Kept free of Compose state
 * so the unit tests pin the exact functions the screens call.
 */

/**
 * A3 — the standing tap-to-toggle rule: one tap hides the player controls,
 * the next tap shows them again, on every player surface and route. Every
 * surface keeps its visibility in a real state and routes its tap through
 * this function; a surface that passes a constant `true` and a no-op
 * callback to the player (the old in-zip wiring) can never hide anything.
 */
fun toggledControlsVisible(current: Boolean): Boolean = !current

/**
 * vc188 Note 10 — whether the in-zip overlay's header shows for [preview]:
 * media entries (image / audio / video) follow the overlay's controls state,
 * so the header hides and returns together with the controls those surfaces
 * toggle; every other entry type keeps its header unconditionally. The guard
 * matters because the controls state is an unkeyed remember that persists
 * across entry switches — without it, hiding controls on a video and then
 * swiping to a text/PDF entry would strand that entry headerless, with no
 * tap surface that could bring the header back.
 */
fun archiveOverlayHeaderVisible(
    preview: ArchiveEntryPreview,
    overlayControlsVisible: Boolean
): Boolean = when (preview) {
    is ArchiveEntryPreview.Image,
    is ArchiveEntryPreview.Audio,
    is ArchiveEntryPreview.Video -> overlayControlsVisible
    else -> true
}

/**
 * A11 — the linear header step: the page a Previous/Next header press moves
 * to, or null when the press is a no-op (already at that end, or an empty
 * sequence). Deliberately linear — no shuffle, no repeat wrap: the header
 * buttons walk the same sequence the pager counter shows (e.g. 5/47), and
 * the pager itself does not wrap at the ends either. (The media player's
 * own Skip buttons keep their separate shuffle/repeat behaviour; these
 * helpers are only for the header buttons and the in-zip step.)
 */
fun viewerStepTarget(currentPage: Int, pageCount: Int, delta: Int): Int? {
    if (pageCount <= 0 || delta == 0) return null
    val target = currentPage + delta
    return target.takeIf { it in 0 until pageCount }
}

/** A11 — header Previous enablement: mirrors the pager's start end. */
fun viewerHasPreviousFile(currentPage: Int): Boolean = currentPage > 0

/** A11 — header Next enablement: mirrors the pager's finish end. */
fun viewerHasNextFile(currentPage: Int, pageCount: Int): Boolean =
    pageCount > 0 && currentPage < pageCount - 1

/**
 * vc188 Note 14 — whether the Files pager's settled page accepts user
 * swipe. False ONLY for a settled HTML page: the HTML page is a raw
 * WebView that scrolls internally in the View world and never takes part
 * in the Compose gesture arbitration the other page types were hand-fitted
 * with in vc186 (PDF spends-drag, text pinch), so every diagonal scroll
 * inside it leaked its horizontal drift to the pager and switched files by
 * itself. With user scrolling off for that page, only the header
 * Previous/Next buttons (A11, programmatic `animateScrollToPage` — not
 * gated by `userScrollEnabled`) switch files, and the WebView's own touch
 * path (checkbox taps, in-page anchors, its own scroll) is untouched.
 *
 * The input is the settled page's own [PreviewContent] — the exact value
 * `PreviewViewModel.contentFor` resolved for `pagerState.currentPage` and
 * the same value the pager's page composable branches on — never a
 * parallel guess from the file name or category. Still-[PreviewContent.Loading]
 * (type not yet known) and every other settled type keep swiping enabled,
 * so no page can be trapped by a type that has not resolved yet.
 */
fun pagerUserScrollEnabled(content: PreviewContent): Boolean =
    content !is PreviewContent.Html

/**
 * vc188 Note 14 — the in-zip pager's twin of [pagerUserScrollEnabled]:
 * false ONLY when the settled entry preview is an HTML text entry, keyed
 * on the same [ArchiveEntryPreview.Text.isHtml] flag the overlay's own
 * page `when` branches on to choose the WebView. Every other entry type
 * (including plain/markdown text) keeps swiping enabled.
 */
fun archivePagerUserScrollEnabled(preview: ArchiveEntryPreview): Boolean =
    !(preview is ArchiveEntryPreview.Text && preview.isHtml)

/**
 * vc208 NAV — whether the viewer's in-content Previous/Next side arrows
 * (ViewerSideArrows) show. Pranto's rule (2026-12-05): the arrows are part
 * of the viewer's chrome, not a separate layer — one tap shows them
 * together with the surface's other controls, one tap hides them. So the
 * arrows' visibility IS the calling surface's own controls/chrome
 * visibility, passed through unchanged: the Files pager passes its
 * chromeShown (chromeVisible, or always-on for non-immersive pages, and
 * never in PiP), the in-zip overlay passes archiveOverlayHeaderVisible for
 * its settled entry (overlayControlsVisible on media entries, always-on
 * for the rest — so a PDF entry, whose header never hides, always offers
 * its arrows). There is deliberately no second state and no auto-hide
 * timer of their own: whatever state drives the surface's header/controls
 * drives the arrows, so the two can never disagree.
 *
 * Composition contract (enforced in ViewerSideArrows): when this returns
 * false the arrows are not composed at all — hidden arrows take no
 * touches and cannot interfere with zoom/pan gestures.
 */
fun sideArrowsVisible(controlsVisible: Boolean): Boolean = controlsVisible

/**
 * A7 (text viewers) — the scale a pinch settles into when the gesture ends.
 * During the gesture only a transient graphicsLayer transform changes (see
 * PreviewPage), so no text is re-measured per frame; on release the gesture's
 * accumulated factor is committed once, through the same clamp the buttons
 * and the persisted preference use, and exactly one re-layout happens.
 */
fun settledTextScale(currentScale: Float, transientFactor: Float): Float =
    clampTextPreviewScale(currentScale * transientFactor)
