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
 * vc219 — whether a settled in-zip AUDIO entry renders the alternate
 * (Limusic-style) player: the archive twin of [altPlayerOwnsChrome].
 * True only for [ArchiveEntryPreview.Audio] under an alternate style;
 * every other entry type, and audio under the stock style, returns
 * false and keeps the stock in-zip player exactly as before. Pure, so
 * the scoping is unit-pinned — this one function decides BOTH the
 * overlay's player branch and its header suppression, so the two can
 * never disagree (the vc218 rule: the style renders its own coherent
 * header, the host's stock header stands down).
 */
fun archiveEntryUsesAltPlayer(preview: ArchiveEntryPreview, playerStyle: String): Boolean =
    preview is ArchiveEntryPreview.Audio && PlayerStyle.isAlternate(playerStyle)

/**
 * vc235 — whether the Arc VIDEO player owns the chrome of a settled
 * Files-pager page: true only when the page is VIDEO (not audio) and
 * the Arc video theme is selected. The video twin of
 * [altPlayerOwnsChrome]: Arc renders its own header (back / queue /
 * filename / file actions), so PreviewScreen suppresses its stock
 * TopAppBar and the side arrows (Arc carries its own prev/next) on
 * those pages only. Stock video, audio under any style, and every
 * other content type return false and keep today's chrome exactly.
 * Pure, so the scoping is unit-pinned — this one function decides
 * BOTH the layout branch's chrome ownership and the host suppression,
 * so the two can never disagree (the vc218 rule).
 */
fun arcVideoOwnsChrome(content: PreviewContent?, videoPlayerStyle: String): Boolean {
    if (!PlayerStyle.isArcVideo(videoPlayerStyle)) return false
    return when (content) {
        is PreviewContent.LocalMedia -> !content.isAudio
        is PreviewContent.StreamedMedia -> !content.isAudio
        else -> false
    }
}

/**
 * vc235 — the archive twin of [arcVideoOwnsChrome]: true only for a
 * settled in-zip VIDEO entry under the Arc video theme. The overlay
 * header and side arrows stand down on those entries only; the
 * VideoPlaceholder loading state keeps its header (no player yet).
 */
fun archiveEntryUsesArcVideo(preview: ArchiveEntryPreview, videoPlayerStyle: String): Boolean =
    preview is ArchiveEntryPreview.Video && PlayerStyle.isArcVideo(videoPlayerStyle)

/**
 * vc237 — whether the Arc AUDIO player owns the chrome of a settled
 * Files-pager page: true only when the page is AUDIO and the Arc audio
 * theme is selected. Arc's now-playing screen carries no edge side
 * arrows (blueprint §2: cover swipe and the pill prev/next change
 * track), so the viewer's file-stepper arrows — which floated
 * half-clipped over the cover in portrait and stranded at the left
 * edge in landscape in Pranto's vc236 screenshots — stand down on
 * those pages only, exactly as they already do for Arc video. The
 * stock header needs no extra gate here: altPlayerOwnsChrome already
 * suppresses it for every alternate audio style, Arc included. Stock
 * audio, the Limusic styles, video under any theme, and every other
 * content type return false and keep today's chrome exactly.
 */
fun arcAudioOwnsChrome(content: PreviewContent?, playerStyle: String): Boolean {
    if (playerStyle != PlayerStyle.ARC) return false
    return when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }
}

/**
 * vc237 — the archive twin of [arcAudioOwnsChrome]: true only for a
 * settled in-zip AUDIO entry under the Arc audio theme, so the overlay
 * side arrows stand down there too (the Files-route rule).
 */
fun archiveEntryUsesArcAudio(preview: ArchiveEntryPreview, playerStyle: String): Boolean =
    preview is ArchiveEntryPreview.Audio && playerStyle == PlayerStyle.ARC

/**
 * vc219 — the in-zip alt player's Previous step over the overlay
 * sequence: one entry back, wrapping to the last entry only under
 * repeat-all — the Files pager's onPreviousFile rule (PreviewScreen)
 * restated over pager indices for the overlay's callbacks. Null = no
 * previous entry exists; since vc238 item 12 the press itself is
 * never a no-op — the engine restarts the current entry instead (see
 * TransportPrevious.kt). Delegates to the shared queue rule so the
 * archive and Files routes cannot drift.
 */
fun archivePlayerPreviousTarget(position: Int, pageCount: Int, repeatAll: Boolean): Int? =
    previousQueueTarget(position, pageCount, repeatAll, shuffleHistoryTop = null)

/**
 * vc219 — the in-zip alt player's Next / advance-on-finish step: one
 * entry forward, wrapping to the first entry only under repeat-all —
 * the Files pager's onNextFile rule restated over pager indices.
 * Null = playback ends at the last entry.
 */
fun archivePlayerNextTarget(position: Int, pageCount: Int, repeatAll: Boolean): Int? =
    nextQueueTarget(position, pageCount, shuffle = false, repeatAll, candidate = 0)

/**
 * vc219 — the in-zip alt player's shuffle step: [candidate] is a draw
 * from [0, pageCount - 1); draws at or after the current position
 * shift up by one so the current entry is never its own successor —
 * the Files pager's exact mapping. Null when there is nothing to
 * shuffle to (zero or one entries).
 */
fun archivePlayerShuffleTarget(position: Int, pageCount: Int, candidate: Int): Int? {
    if (pageCount <= 1) return null
    return nextQueueTarget(position, pageCount, shuffle = true, repeatAll = false, candidate)
}

/**
 * vc219 — the in-zip alt player's queue labels: the pager's entry
 * names, in pager order. [listingNames] is the archive's full listing
 * (one name per listing index); [pagerIndices] is the overlay's pager
 * sequence over that listing. An out-of-range index (a listing that
 * changed under the open overlay) drops out instead of throwing.
 */
fun archiveQueueItems(listingNames: List<String>, pagerIndices: List<Int>): List<String> =
    pagerIndices.mapNotNull { listingNames.getOrNull(it) }

/**
 * A3 — the standing tap-to-toggle rule: one tap hides the player controls,
 * the next tap shows them again, on every player surface and route. Every
 * surface keeps its visibility in a real state and routes its tap through
 * this function; a surface that passes a constant `true` and a no-op
 * callback to the player (the old in-zip wiring) can never hide anything.
 */
fun toggledControlsVisible(current: Boolean): Boolean = !current

/**
 * vc239 slice B — one chrome owner for the viewer pagers. During a
 * swipe or animated step the pager composes BOTH pages and
 * currentPage flips at the halfway threshold, which used to show
 * two zoom pills, a neighbour spinner over loaded text and a title
 * swapping mid-motion. The SETTLED page owns all chrome — header
 * title/counter, content resolution, zoom pill, selection overlay —
 * at every frame; a neighbour page is blank (never a spinner) until
 * it settles and becomes the owner. The Files pager, the in-zip
 * pager (settled = the published entry position) and the single-page
 * local route (owner 0 of 1) all read these two functions, so the
 * routes cannot disagree. Side arrows and header steppers keep
 * their existing currentPage stepping (rapid steps still queue).
 */
fun viewerChromeOwnerPage(settledPage: Int, pageCount: Int): Int =
    if (pageCount <= 0) 0 else settledPage.coerceIn(0, pageCount - 1)

/** True only for the one settled page that owns chrome/content. */
fun viewerPageShowsChrome(page: Int, settledPage: Int, pageCount: Int): Boolean =
    pageCount > 0 && page == viewerChromeOwnerPage(settledPage, pageCount)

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
 * vc228 — a settled PDF page locks the same way, on Pranto's order after
 * his vc227 phone recording: the vc227 selection itself worked, but a
 * sideways handle drag's horizontal drift leaked to the pager and slid
 * the view toward the neighbouring file mid-selection. PDF now behaves
 * exactly like HTML here — the file stays on screen until the ‹ › side
 * arrows (the same programmatic step) switch it. The PDF page's own
 * pan/pinch-zoom and the vc227 selection layer live inside the page and
 * are untouched by this flag.
 *
 * vc237 — a settled document (PlainText: TXT/MD/code/extracted text)
 * page locks the same way. Its browser-grade zoom (DocZoom.kt) pans in
 * both axes while zoomed and its selection handles drag sideways across
 * lines; both would leak horizontal drift to the pager exactly as the
 * PDF handle drag did. The side arrows (whose band the text padding
 * already reserves) and header steppers remain the file switch.
 *
 * The input is the settled page's own [PreviewContent] — the exact value
 * `PreviewViewModel.contentFor` resolved for the settled chrome-owner
 * page (vc239 slice B) and
 * the same value the pager's page composable branches on — never a
 * parallel guess from the file name or category. Still-[PreviewContent.Loading]
 * (type not yet known) and every other settled type keep swiping enabled,
 * so no page can be trapped by a type that has not resolved yet.
 */
fun pagerUserScrollEnabled(content: PreviewContent): Boolean =
    content !is PreviewContent.Html && content !is PreviewContent.Pdf &&
        content !is PreviewContent.PlainText

/**
 * vc188 Note 14 — the in-zip pager's twin of [pagerUserScrollEnabled]:
 * false for a settled text entry (HTML or document), keyed on the same
 * [ArchiveEntryPreview.Text] type the overlay's own page `when` branches
 * on. Every other entry type keeps swiping enabled.
 *
 * vc228 — an in-zip PDF entry locks the same way as its Files-route twin
 * above: it renders the same PdfPreview with the same vc227 selection,
 * so the same handle-drag drift would switch entries mid-selection.
 *
 * vc237 — an in-zip document (non-HTML Text) entry locks the same way
 * as its Files-route PlainText twin: same DocZoom pan, same selection
 * handles, same drift.
 */
fun archivePagerUserScrollEnabled(preview: ArchiveEntryPreview): Boolean =
    preview !is ArchiveEntryPreview.Text &&
        preview !is ArchiveEntryPreview.Pdf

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

/**
 * vc270 (Pranto 2026-12-26): the header file count, exact format
 * "1/168 Tina Kitsune" — position/total, then the folder/album
 * name. Position is the file's place in the list it was opened
 * from (album folder, files folder, filtered list), so next/
 * previous/swipe/shuffle steps land on a file and the count
 * shows that file's true place; total is that list's size.
 * Null when there is no sequence (total <= 0); a blank folder
 * name leaves just "1/168". Out-of-range positions clamp.
 */
fun fileCountLabel(positionIndex: Int, total: Int, folderName: String): String? {
    if (total <= 0) return null
    val position = positionIndex.coerceIn(0, total - 1) + 1
    val folder = folderName.trim()
    return if (folder.isEmpty()) "$position/$total" else "$position/$total $folder"
}
