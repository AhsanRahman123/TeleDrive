package com.drdisagree.teledrive.presentation.preview

/**
 * Pure viewer logic shared by the Files viewer, the in-zip viewer and the
 * local-file viewer (vc186 round 3: A3, A7, A11). Kept free of Compose state
 * so the unit tests pin the exact functions the screens call.
 */

/**
 * vc218 ITEM A (D19) — whether the alternate (Limusic-style) audio player
 * owns the chrome of a settled Files-pager page: true only when the page
 * is AUDIO and an alternate player style is selected. On those pages the
 * style renders its own coherent header, so PreviewScreen suppresses its
 * stock file-preview TopAppBar. Every other page — stock audio included,
 * and every other content type under any style — returns false and keeps
 * the stock header exactly as before. Pure, so the scoping is unit-pinned.
 */
fun altPlayerOwnsChrome(content: PreviewContent?, playerStyle: String): Boolean {
    if (!PlayerStyle.isAlternate(playerStyle)) return false
    return when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }
}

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
 * vc212 — whether the archive overlay composes the settled entry
 * DIRECTLY in its Box instead of inside its HorizontalPager. True only
 * for an HTML text entry, keyed on the same
 * [ArchiveEntryPreview.Text.isHtml] flag the overlay's page `when`
 * branches on; the pure policy (and the retraced vc211 crash mechanism
 * behind it) lives in
 * [com.drdisagree.teledrive.core.files.archiveHtmlComposedDirectly].
 * Every other entry type returns false and keeps the pager host
 * exactly as before.
 */
fun archiveHtmlComposedDirectly(preview: ArchiveEntryPreview): Boolean =
    com.drdisagree.teledrive.core.files.archiveHtmlComposedDirectly(
        preview is ArchiveEntryPreview.Text && preview.isHtml
    )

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
 * vc209 ITEM 3 — which kind of page the side arrows would be composed
 * over. vc208 composed them over EVERY pager page, so they also landed on
 * archive landing and folder-LIST pages, where no file is open and the
 * arrows sat on top of tappable rows (Pranto's vc208 field test, video
 * forensics §4.1). The arrows are file steppers: they may exist only
 * where a file is actually open in a viewer.
 */
enum class SideArrowsPageKind {
    /** A file open in the Files pager (image, text, PDF, media, …). */
    FILE_VIEWER,

    /** An archive ENTRY open in the in-zip overlay — a file is open. */
    ARCHIVE_ENTRY,

    /** An archive landing / folder-list page — no file is open. */
    ARCHIVE_LIST
}

/**
 * vc209 ITEM 3 — the page-kind gate on [sideArrowsVisible]: an
 * [SideArrowsPageKind.ARCHIVE_LIST] page never gets side arrows, whatever
 * the chrome state says; viewer pages (a Files file page, an archive
 * entry page) keep the vc208 rule unchanged — the arrows ARE the surface's
 * chrome visibility.
 */
fun sideArrowsVisible(pageKind: SideArrowsPageKind, controlsVisible: Boolean): Boolean =
    pageKind != SideArrowsPageKind.ARCHIVE_LIST && sideArrowsVisible(controlsVisible)

/**
 * vc209 ITEM 3 — the Files pager's page kind for a settled page, from the
 * same resolved [PreviewContent] the pager's own page composable branches
 * on: only [PreviewContent.Archive] renders a list instead of a viewer,
 * so only it maps to [SideArrowsPageKind.ARCHIVE_LIST]. Every other
 * content — including still-[PreviewContent.Loading], whose file IS open
 * and resolving — is a viewer page and keeps its arrows.
 */
fun sideArrowsPageKind(content: PreviewContent): SideArrowsPageKind =
    if (content is PreviewContent.Archive) SideArrowsPageKind.ARCHIVE_LIST
    else SideArrowsPageKind.FILE_VIEWER

/**
 * vc209 ITEM 3 — whether the in-zip overlay's HEADER Previous/Next pair
 * renders. On an entry page the header pair and the edge pair step the
 * exact same sequence through the exact same path, so the screen showed
 * two pairs at once (forensics §4.1). Pranto's chosen pair is the
 * edge-centred one (reachable; the header pair was "very hard to reach
 * and control"), so the header pair is suppressed exactly when the edge
 * arrows are active: the header's own visibility rule holds for this
 * entry AND at least one edge step exists — the same two conditions
 * ViewerSideArrows itself composes on. Where the edge arrows are NOT
 * active this returns true and the header pair keeps its old behaviour
 * (the call site additionally keeps its pagerCount > 1 gate, so a
 * single-entry archive still shows no pair at all). On archive LIST
 * pages nothing here applies: there is no overlay, and the Files top
 * bar's pair there is Drive navigation and stays.
 */
fun archiveHeaderStepPairVisible(
    preview: ArchiveEntryPreview,
    overlayControlsVisible: Boolean,
    pagerPosition: Int,
    pagerCount: Int
): Boolean {
    val edgeArrowsActive = sideArrowsVisible(
        SideArrowsPageKind.ARCHIVE_ENTRY,
        archiveOverlayHeaderVisible(preview, overlayControlsVisible)
    ) && (viewerHasPreviousFile(pagerPosition) || viewerHasNextFile(pagerPosition, pagerCount))
    return !edgeArrowsActive
}

/**
 * A7 (text viewers) — the scale a pinch settles into when the gesture ends.
 * During the gesture only a transient graphicsLayer transform changes (see
 * PreviewPage), so no text is re-measured per frame; on release the gesture's
 * accumulated factor is committed once, through the same clamp the buttons
 * and the persisted preference use, and exactly one re-layout happens.
 */
fun settledTextScale(currentScale: Float, transientFactor: Float): Float =
    clampTextPreviewScale(currentScale * transientFactor)
