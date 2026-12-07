package com.drdisagree.teledrive.core.files

/**
 * vc214 — the pure link model for the TXT/MD document viewers, plus the
 * pure policies for this round's three text fixes. Everything here is
 * plain data/functions so host tests can pin the contracts (the Compose
 * application itself is not host-testable — the vc212 pattern).
 *
 * ITEM 1 (link copy) root cause, from the AndroidX ui-text source of
 * the Compose generation this app ships (BOM 2026.09.00 / CMP 1.12):
 * a `Text` carrying a [androidx.compose.ui.text.LinkAnnotation] gets a
 * link press-gesture detector installed on the text itself (the
 * foundation text layer resolves link taps through its own
 * `detectTapGestures`-family detector whenever link annotations are
 * present), while text selection is driven by a SEPARATE long-press
 * detector that `SelectionContainer` registers per selectable
 * (`detectDragGesturesAfterLongPressWithObserver` in CoreText). The
 * two detectors compete for the same pointer stream on the same node:
 * over PLAIN text only the selection detector is present, so
 * long-press selects (vc212 field-proven); over a LINK span the link
 * detector is in the stream too, and on Pranto's phone it wins the
 * long-press — selection never engages on link text (vc214 field
 * exhibits: all-link TXT standalone + in-archive, mixed TXT where only
 * the pink link fails, MD identical). The official docs present
 * LinkAnnotation + SelectionContainer as compatible, but the field
 * evidence on this device/version is decisive, so the mechanism here
 * removes the competition instead of negotiating with it:
 *
 *  - links are rendered as STYLED SPANS ONLY (colour + underline —
 *    byte-identical rendering), carrying NO LinkAnnotation, so the
 *    text node installs no press detector at all and the selection
 *    detector owns long-press everywhere, plain or link text alike;
 *  - tap-to-open is provided by an OBSERVE-ONLY tap observer layered
 *    on the text: it watches the pointer stream in the Initial pass
 *    and NEVER consumes a change, so it cannot starve selection,
 *    scrolling or pinch; on a qualifying tap (quick, within touch
 *    slop) it maps the tap position through the text layout to a
 *    character offset and resolves it against [textLinkRanges].
 *
 * [textLinkRanges] reproduces the vc212 annotation ranges EXACTLY:
 * the same [Urls.PATTERN] matches, the same trailing-punctuation trim
 * ('.', ',', ';', ':'), the same [Urls.normalize] — so the URL a tap
 * opens is byte-identical to what LinkAnnotation.Clickable opened.
 */

/** One tappable link span in a document: [start]..[end] (end exclusive)
 *  are character offsets into the source text; [url] is the NORMALIZED
 *  URL a tap opens (exactly what the vc212 annotation listener got). */
data class TextLinkRange(val start: Int, val end: Int, val url: String)

/**
 * The link ranges of [text], in document order. Mirrors the vc212
 * `annotateLinks` walk: for each [Urls.PATTERN] match, the value is
 * trimmed of trailing '.', ',', ';', ':'; the range covers only the
 * trimmed URL (the trimmed punctuation stays plain text after it),
 * and the stored URL is [Urls.normalize] of the trimmed value.
 */
fun textLinkRanges(text: String): List<TextLinkRange> =
    Urls.PATTERN.findAll(text).map { match ->
        val url = match.value.trimEnd('.', ',', ';', ':')
        TextLinkRange(
            start = match.range.first,
            end = match.range.first + url.length,
            url = Urls.normalize(url)
        )
    }.toList()

/** The normalized URL whose span contains [offset], or null. An
 *  offset exactly at a span's end is NOT inside it (the character
 *  there is the first plain character after the link), matching the
 *  annotation hit-test the platform performed before. */
fun textLinkUrlAt(ranges: List<TextLinkRange>, offset: Int): String? =
    ranges.firstOrNull { offset >= it.start && offset < it.end }?.url

/** vc214 item 1: the link/selection contract, as pure values. */
object LinkTextPolicy {
    /** Links carry NO LinkAnnotation — no press detector on the text node. */
    const val LINKS_ARE_LINK_ANNOTATIONS = false

    /** Links are styled spans (colour + underline), rendering unchanged. */
    const val LINKS_ARE_STYLED_SPANS = true

    /** Tap-to-open observes the pointer stream and never consumes it. */
    const val LINK_TAP_OBSERVE_ONLY = true

    /** Long-press selection is owned by SelectionContainer everywhere. */
    const val SELECTION_OWNS_LONG_PRESS = true
}

/**
 * vc214 item 2 (first-open TXT toolbar): code evidence — the app
 * provided NO TextToolbar anywhere (no `LocalTextToolbar` provider in
 * the tree), so selection menus came from the platform default
 * (`AndroidTextToolbar`): its ActionMode menu is created ONCE, from
 * the callbacks captured at the first `showMenu`, and later shows only
 * `invalidate()` it. On a text file's FIRST open that first creation
 * produced a menu with ONLY "Select all" (Copy missing); after
 * navigating away and back — a fresh composition in a warmed-up
 * process — Copy appeared and worked. A menu whose contents depend on
 * composition history is the defect; the fix makes it deterministic:
 * the app provides its OWN TextToolbar whose menu is REBUILT from the
 * live callbacks on every create AND every prepare, so Copy is
 * offered whenever the selection layer supplies a copy callback —
 * first open included.
 */
object TextToolbarPolicy {
    /** The app provides its own TextToolbar (platform default not used). */
    const val APP_PROVIDED = true

    /** The menu is rebuilt from live callbacks on create and on prepare. */
    const val MENU_REBUILT_ON_CREATE_AND_PREPARE = true

    /** Copy is offered whenever the selection layer supplies its callback. */
    const val COPY_WHENEVER_CALLBACK_PRESENT = true
}

/**
 * vc214 item 5 (side-arrow overlap): the ViewerSideArrows circles are
 * 40dp, offset 8dp (space.sm) from each screen edge — an arrow band of
 * 48dp at each edge, vertically centred. Text routes previously padded
 * their content by only space.lg (16dp) horizontally, so at 110% zoom
 * wrapped lines ran the full width UNDER the circles, covering line
 * starts/ends (Pranto's screenshots). The fix insets the TEXT VIEWPORT
 * by the full arrow band on each side, permanently for text routes:
 * the inset does not depend on chrome visibility, so showing/hiding
 * the arrows never reflows the text, and text can never run beneath
 * an arrow. The arrows themselves (size, hitbox, show/hide) are
 * untouched.
 *
 * vc218 (width correction): vc214 applied the band as EXTRA padding on
 * top of the pre-existing space.lg — `space.lg + textInsetDp()` =
 * 16 + 48 = 64dp per side. That double-counted: the band is already
 * measured FROM the screen edge (it includes the circle's own 8dp
 * edge gap), so a full 16dp on top of it was never needed to clear
 * the arrow — it only narrowed the column (Pranto's vc217 verdict:
 * he likes the centred column, but at 64dp a side it was a thin
 * "banana" with walls of empty space). [textInsetDp] is now the
 * TOTAL per-side inset from the screen edge: the arrow band plus a
 * small breathing margin ([BREATHING_MARGIN_DP] = space.xs, the 4dp
 * grid base) — 52dp per side. The column stays centred and symmetric,
 * text still never enters the arrow band or touches the screen edge,
 * and it is 24dp wider in total than the vc214 column.
 */
object TextArrowInsetPolicy {
    /** Arrow circle diameter (ViewerSideArrows, unchanged). */
    const val ARROW_CIRCLE_DP = 40

    /** Gap between the screen edge and the circle (space.sm, unchanged). */
    const val ARROW_EDGE_GAP_DP = 8

    /** Total band at each edge that text must never enter. */
    const val ARROW_BAND_DP = ARROW_CIRCLE_DP + ARROW_EDGE_GAP_DP

    /**
     * vc218: breathing margin between the arrow circle's inner edge
     * and the text column (space.xs, the spacing grid's 4dp base).
     * Small on purpose — the column should be as wide as clearing
     * the arrows allows, not padded out by a full space.lg again.
     */
    const val BREATHING_MARGIN_DP = 4

    /**
     * The text viewport's TOTAL horizontal inset per side, in dp,
     * measured from the screen edge: arrow band + breathing margin.
     * Callers must use this as the whole side inset, NOT add it on
     * top of another horizontal padding (that was the vc214 banana).
     */
    fun textInsetDp(): Int = ARROW_BAND_DP + BREATHING_MARGIN_DP
}
