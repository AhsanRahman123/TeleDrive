package com.drdisagree.teledrive.core.files

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.math.roundToInt

/**
 * Pure text transforms applied where preview text is produced (normal files in
 * PreviewContentResolver, archive entries in PreviewViewModel), so the viewer itself
 * never changes: formatted/cleaned text is still shown by the existing text view.
 * Every transform is total — on any parse problem it returns its input unchanged,
 * because a preview must never fail just because formatting did.
 */

private val prettyJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

/** Pretty-prints [raw] JSON with two-space indent; returns [raw] unchanged when it does not parse. */
fun prettyPrintJson(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return raw
    return try {
        val element: JsonElement = Json.parseToJsonElement(trimmed)
        prettyJson.encodeToString(element)
    } catch (failure: Exception) {
        raw
    }
}

private sealed interface XmlToken {
    data class Misc(val text: String) : XmlToken // declaration, comment, CDATA, doctype
    data class Open(val raw: String, val name: String, val selfClosing: Boolean) : XmlToken
    data class Close(val name: String) : XmlToken
    data class Text(val text: String) : XmlToken
}

private fun tokenizeXml(raw: String): List<XmlToken>? {
    val tokens = mutableListOf<XmlToken>()
    var index = 0
    while (index < raw.length) {
        if (raw[index] == '<') {
            when {
                raw.startsWith("<!--", index) -> {
                    val end = raw.indexOf("-->", index + 4)
                    if (end < 0) return null
                    tokens += XmlToken.Misc(raw.substring(index, end + 3))
                    index = end + 3
                }
                raw.startsWith("<![CDATA[", index) -> {
                    val end = raw.indexOf("]]>", index + 9)
                    if (end < 0) return null
                    tokens += XmlToken.Misc(raw.substring(index, end + 3))
                    index = end + 3
                }
                raw.startsWith("<?", index) -> {
                    val end = raw.indexOf("?>", index + 2)
                    if (end < 0) return null
                    tokens += XmlToken.Misc(raw.substring(index, end + 2).trim())
                    index = end + 2
                }
                raw.startsWith("<!", index) -> {
                    val end = raw.indexOf('>', index + 2)
                    if (end < 0) return null
                    tokens += XmlToken.Misc(raw.substring(index, end + 1))
                    index = end + 1
                }
                raw.startsWith("</", index) -> {
                    val end = raw.indexOf('>', index + 2)
                    if (end < 0) return null
                    tokens += XmlToken.Close(raw.substring(index + 2, end).trim())
                    index = end + 1
                }
                else -> {
                    val end = raw.indexOf('>', index + 1)
                    if (end < 0) return null
                    val inside = raw.substring(index + 1, end)
                    val selfClosing = inside.trimEnd().endsWith('/')
                    val name = inside.trim().trimEnd('/').split(' ', '\t', '\n', '\r').firstOrNull()
                        ?: return null
                    if (name.isEmpty()) return null
                    tokens += XmlToken.Open("<$inside>", name, selfClosing)
                    index = end + 1
                }
            }
        } else {
            val next = raw.indexOf('<', index)
            val end = if (next < 0) raw.length else next
            tokens += XmlToken.Text(raw.substring(index, end))
            index = end
        }
    }
    return tokens
}

/**
 * Indents [raw] XML with two spaces per depth level. Text-only elements stay on one
 * line (`<a>text</a>`); comments, CDATA, declarations and self-closing tags keep their
 * own line. Returns [raw] unchanged when the markup cannot be tokenized.
 */
fun prettyPrintXml(raw: String): String {
    val tokens = tokenizeXml(raw) ?: return raw
    if (tokens.none { it is XmlToken.Open }) return raw
    val lines = mutableListOf<String>()
    var depth = 0
    var i = 0
    fun indent(): String = "  ".repeat(depth.coerceAtLeast(0))
    while (i < tokens.size) {
        when (val token = tokens[i]) {
            is XmlToken.Misc -> {
                lines += indent() + token.text.trim()
                i++
            }
            is XmlToken.Text -> {
                val text = token.text.trim()
                if (text.isNotEmpty()) lines += indent() + text
                i++
            }
            is XmlToken.Close -> {
                depth--
                lines += indent() + "</${token.name}>"
                i++
            }
            is XmlToken.Open -> {
                if (token.selfClosing) {
                    lines += indent() + token.raw
                    i++
                } else {
                    val next = tokens.getOrNull(i + 1)
                    val after = tokens.getOrNull(i + 2)
                    if (next is XmlToken.Text && after is XmlToken.Close && after.name == token.name) {
                        // Text-only element: keep it on one line, text unbroken.
                        lines += indent() + token.raw + next.text.trim() + "</${token.name}>"
                        i += 3
                    } else if (next is XmlToken.Close && next.name == token.name) {
                        lines += indent() + token.raw + "</${token.name}>"
                        i += 2
                    } else {
                        lines += indent() + token.raw
                        depth++
                        i++
                    }
                }
            }
        }
    }
    return lines.joinToString("\n")
}

/** True for the MIME types whose preview text gets pretty-printed as JSON. */
fun isJsonMime(mimeType: String): Boolean = mimeType == "application/json"

/** True for the MIME types whose preview text gets pretty-printed as XML (HTML excluded: it has its own viewer). */
fun isXmlMime(mimeType: String): Boolean =
    (mimeType == "application/xml" || mimeType.endsWith("+xml")) &&
        mimeType != "application/xhtml+xml"

/**
 * The one dispatch every text-preview producer runs: pretty-print JSON/XML, clean
 * subtitles, pass everything else through untouched. A formatted result that balloons
 * far past its source (pathological nesting) falls back to the raw text.
 */
fun formatPreviewText(raw: String, mimeType: String): String {
    val formatted = when {
        MimeTypes.isSubtitle(mimeType) -> subtitleToCleanText(raw)
        isJsonMime(mimeType) -> prettyPrintJson(raw)
        isXmlMime(mimeType) -> prettyPrintXml(raw)
        else -> return raw
    }
    return if (formatted.length > raw.length * 4 + 1024 && formatted.length > 64 * 1024) raw else formatted
}

private val SUBTITLE_TAG_PATTERN = Regex("<[^>]+>")
private val VTT_BLOCK_HEADER = Regex("^(NOTE|STYLE|REGION)(\\s.*)?$")

/**
 * Turns raw SRT/VTT subtitle source into clean readable text: the WEBVTT header and
 * NOTE/STYLE/REGION blocks are dropped, cue-index and timing (`-->`) lines are dropped,
 * inline tags are stripped, and cues are separated by exactly one blank line.
 */
fun subtitleToCleanText(raw: String): String {
    val cues = mutableListOf<String>()
    var current = mutableListOf<String>()
    fun flush() {
        if (current.isNotEmpty()) {
            cues += current.joinToString("\n")
            current = mutableListOf()
        }
    }
    var inVttBlock = false
    // True once the current cue's timing line has been seen: lines before it in a
    // block are a VTT cue identifier (or header metadata) and are not cue text.
    var inCue = false
    for (lineRaw in raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
        val line = lineRaw.trim()
        when {
            line.startsWith("WEBVTT") -> Unit
            VTT_BLOCK_HEADER.matches(line) -> {
                flush()
                inCue = false
                inVttBlock = true
            }
            line.isEmpty() -> {
                inVttBlock = false
                inCue = false
                flush()
            }
            inVttBlock -> Unit
            line.contains("-->") -> {
                // A timing line starts a new cue (and ends any cue whose file
                // omitted the blank-line separator).
                flush()
                inCue = true
            }
            line.all { it.isDigit() } -> Unit // SRT cue index
            !inCue -> Unit // VTT cue identifier / header metadata before the timing line
            else -> current += SUBTITLE_TAG_PATTERN.replace(line, "").trim()
        }
    }
    flush()
    return cues.filter { it.isNotBlank() }.joinToString("\n\n")
}

/**
 * Whether [bytes] look like readable text: no NUL byte and no C0 control
 * characters other than tab / LF / CR / FF. This is the classic text-vs-binary
 * heuristic (the same family `grep -I` uses), applied to a bounded head of a
 * file whose name and MIME carry no type — an extension-less `README` is the
 * motivating case. High bytes are accepted either way: UTF-8 and Latin-1 text
 * both stay readable, and the preview decodes as UTF-8 with replacement.
 * An empty input counts as text (an empty file honestly shows an empty viewer).
 */
fun looksLikeText(bytes: ByteArray): Boolean {
    for (byte in bytes) {
        val value = byte.toInt() and 0xFF
        if (value == 0) return false
        if (value < 0x20 && value != 0x09 && value != 0x0A && value != 0x0D && value != 0x0C) {
            return false
        }
        if (value == 0x7F) return false
    }
    return true
}

/**
 * B2 safe-WebView navigation policy: no navigation is ever allowed out of the loaded
 * document — only the initial about:blank / data load itself passes. Everything else
 * (http, https, file, intent, …) is refused.
 *
 * Round 3 A10: same-document fragment navigations (`about:blank#section`, produced by
 * tapping an in-page anchor such as a checklist's table-of-contents link) are also
 * allowed — they never leave the loaded document, they only scroll within it. Before
 * this, every anchor tap was classified as a forbidden external navigation.
 */
fun htmlNavigationAllowed(url: String?): Boolean {
    val value = url?.trim()?.lowercase() ?: return false
    return value == "about:blank" || value.startsWith("about:blank#") ||
        value.startsWith("data:text/html")
}

/**
 * Round 3 A10 subresource policy for the HTML viewer: the only subresources a preview
 * page may load are ones already inside the document itself — `data:` URLs (inline
 * images/styles the file carries) and `about:` placeholders. Every http/https/file/
 * content subresource is refused (the Android client answers it with an empty
 * response), so a previewed file cannot reach the network or the filesystem through
 * an `<img>`, `<link>`, `<script src>` or CSS `url(...)` even though scripts now run.
 */
fun htmlSubresourceAllowed(url: String?): Boolean {
    val value = url?.trim()?.lowercase() ?: return false
    return value.startsWith("data:") || value.startsWith("about:")
}

/**
 * Round 3 A10: the HTML viewer's WebView settings, as pure values so host tests can
 * pin the security posture (the settings themselves are applied by the Android
 * `HtmlPreview`, which is not host-testable).
 *
 * What changed from the vc181 safe mode and why: JavaScript and DOM storage are ON,
 * because the field failure was a real-world checklist page whose items are rendered
 * and whose checkboxes are driven by its inline script — with scripts off only the
 * static top of such a page ever appears and its checkboxes are dead. Everything
 * that gives a page a route OUT of the WebView stays OFF: no file access, no content
 * access, no file-URL access in either direction, network loads blocked, no
 * JavaScript interface is ever registered (there is no field for one here on
 * purpose), windows cannot be opened, and navigation/subresources stay governed by
 * [htmlNavigationAllowed] / [htmlSubresourceAllowed]. A script can therefore only
 * rearrange its own page; it cannot read files, reach the network, or call app code.
 */
object HtmlWebViewPolicy {
    const val JAVA_SCRIPT_ENABLED = true
    const val DOM_STORAGE_ENABLED = true
    const val ALLOW_FILE_ACCESS = false
    const val ALLOW_CONTENT_ACCESS = false
    const val ALLOW_FILE_ACCESS_FROM_FILE_URLS = false
    const val ALLOW_UNIVERSAL_ACCESS_FROM_FILE_URLS = false
    const val BLOCK_NETWORK_LOADS = true
    const val JAVA_SCRIPT_CAN_OPEN_WINDOWS_AUTOMATICALLY = false
    const val SUPPORT_MULTIPLE_WINDOWS = false
    const val MEDIA_PLAYBACK_REQUIRES_USER_GESTURE = true
    const val LOAD_WITH_OVERVIEW_MODE = true
    const val USE_WIDE_VIEW_PORT = true

    /**
     * vc210 item 3 (zoom cut-off): zoom support is ON. Until vc209 the only
     * zoom was `textZoom` from the shared +/− pill; at 300% a page whose
     * layout is wider than the screen (fixed-width tables/code, a wide
     * viewport meta) reflows its text but the wide parts sit off the right
     * edge with no way to reach them, because a WebView with zoom support
     * off never offers pinch/double-tap zoom or zoomed panning. With
     * support on, the built-in controls enabled and their on-screen
     * buttons hidden ([DISPLAY_ZOOM_CONTROLS] false — the +/− pill is the
     * visible zoom UI), the user can pinch out to fit the whole width,
     * pinch in, and pan to every part of the zoomed page in both axes.
     * The pill is untouched: it still sets `textZoom` via
     * [textZoomPercentForScale] from the same persisted scale.
     */
    const val SUPPORT_ZOOM = true
    const val BUILT_IN_ZOOM_CONTROLS = true
    const val DISPLAY_ZOOM_CONTROLS = false
}

/**
 * vc209 item 6a: where a tap on a link inside the previewed HTML document goes.
 * Until vc209 EVERY navigation out of the document was refused, so a real
 * http(s) link in a previewed page was simply dead. Now the three outcomes
 * are decided here, as a pure function, and the Android client only executes
 * the decision (an `ACTION_VIEW` intent for [EXTERNAL], letting the WebView
 * handle [INTERNAL], swallowing [BLOCKED]).
 */
enum class HtmlLinkDecision {
    /** Same-document navigation only: the WebView handles it itself (initial load, fragment jumps). */
    INTERNAL,

    /** Handed to the OS: opened by the default browser / mail / dialer app via `ACTION_VIEW`. */
    EXTERNAL,

    /** Neither loaded nor handed out: the tap is consumed and nothing happens. */
    BLOCKED
}

/**
 * vc209 item 6a: the link-routing decision for the HTML viewer.
 *
 * - [HtmlLinkDecision.EXTERNAL] — `http:`/`https:` (a real web link leaves
 *   the preview for the default browser), `mailto:` and `tel:` (the mail /
 *   dialer app). Scheme matching is case-insensitive and ignores surrounding
 *   whitespace, like [htmlNavigationAllowed].
 * - [HtmlLinkDecision.INTERNAL] — exactly the set [htmlNavigationAllowed]
 *   already allowed: the initial `about:blank` / `data:text/html` load and
 *   same-document fragment jumps (`about:blank#section`). A fragment on a
 *   FOREIGN origin (`https://…#section`) is NOT internal — it leaves the
 *   document, so it is external.
 * - [HtmlLinkDecision.BLOCKED] — everything else (`file:`, `content:`,
 *   `intent:`, `javascript:`, unknown schemes, null/blank): the safe-mode
 *   posture is unchanged for these; they are never loaded and never handed
 *   to another app.
 */
object HtmlLinkRouting {
    fun decide(url: String?): HtmlLinkDecision {
        val value = url?.trim()?.lowercase() ?: return HtmlLinkDecision.BLOCKED
        if (value.isEmpty()) return HtmlLinkDecision.BLOCKED
        return when {
            htmlNavigationAllowed(value) -> HtmlLinkDecision.INTERNAL
            value.startsWith("http://") || value.startsWith("https://") ||
                value.startsWith("mailto:") || value.startsWith("tel:") ->
                HtmlLinkDecision.EXTERNAL
            else -> HtmlLinkDecision.BLOCKED
        }
    }
}

/**
 * vc209 item 1a: how the HTML viewer's WebView renders, as pure values so
 * host tests can pin them (the view itself is not host-testable).
 *
 * The vc208 field deaths (dense single-file HTML "apps", ~100–115 KB,
 * hundreds of script-driven cards, textZoom 126–157%): the app died DURING
 * scrolling/interaction inside the one live WebView — once with the system
 * crash dialog, twice silently to a black frame. The vc189 lifecycle
 * hardening (quiesce-then-destroy on release, `onRenderProcessGone`
 * returning true) was already in place and the deaths are NOT on entry
 * switches, so the remaining credible pressure is the hardware-accelerated
 * compositor: a dense DOM at >100% text zoom produces very large raster
 * tiles, and on a low-end GPU that is native memory the app process dies
 * with — no Java exception, matching the silent black-frame signature.
 * INFERENCE, not proof (no tombstone was captured): the mitigation is to
 * render this viewer in a SOFTWARE layer, which bounds the raster to one
 * view-sized bitmap instead of a tile grid over the whole page. Scrolling
 * a dense page gets slower; the app staying alive is the priority.
 *
 * vc210 item 2 — that inference is now REFUTED for the crashes that
 * followed, and the software layer is removed. Every death in the vc209
 * log (2026-12-05 20:28–20:30 ×4 on vc208, 23:33:39 on vc209 WITH the
 * software layer already active) is the same Java exception —
 * `IllegalStateException: LayoutNode should be attached to an owner` on
 * the main thread inside `View.draw`/`dispatchDraw` through Compose
 * AndroidView-interop frames — not a native/GPU death, so GPU tile
 * memory did not cause them and the software layer could not prevent
 * them. What it provably did do is make the viewer "very laggy, very
 * slow, very unresponsive" (user report on vc209): a software layer
 * re-rasters a whole view-sized bitmap on the CPU per scroll frame.
 * With the interop lifecycle fixed at its cause (see
 * [HtmlTeardownPolicy] / [HtmlInteropPolicy]) the WebView returns to
 * the default HARDWARE layer — GPU-composited scrolling, stable AND
 * fast; no code or log evidence remains against hardware raster.
 */
object HtmlRenderPolicy {
    /** Render the preview WebView in a software layer (see above). */
    const val SOFTWARE_LAYER = false

    /**
     * How many times a dead renderer is replaced by a fresh WebView in
     * place before the viewer gives up and shows its "renderer gone"
     * fallback text. One recreation covers the field case (a single
     * renderer death on a heavy page); the bound exists so a page that
     * kills every renderer it gets cannot loop recreations forever.
     */
    const val MAX_RENDERER_RECREATIONS = 1
}

/**
 * vc209 item 6b: the HTML viewer's text-selection contract, as pure values.
 * Android WebView starts its native text selection (handles + the floating
 * Cut/Copy/Paste/Select-all toolbar) from a long-press ONLY when the press
 * actually reaches the WebView and is not consumed on the way: the view
 * must be long-clickable, and no `OnLongClickListener` returning true may
 * be installed on it (such a listener swallows the press the selection
 * start hangs off). `HtmlPreview` therefore pins long-clickable ON — and
 * no parent of the HTML branch (pager, chrome overlay, side arrows, zoom
 * pill) installs a long-press consumer over the page area either
 * (verified by inspection of PreviewScreen / LocalPreviewScreen for
 * vc209).
 *
 * vc214 (item 1-HTML) — the contract is NARROWED for anchors only, on
 * field evidence that overrules vc212's disposition: on Pranto's phone
 * WebView build a long-press on an ANCHOR yields no copyable selection
 * at all (the build routes an anchor long-press to the hit-test /
 * long-click path and never starts Blink's text selection on the link
 * text), while the CI emulator's build starts selection on the same
 * press. WebView exposes no setting that forces selection mode on
 * anchors, so the app now installs ONE long-click listener whose
 * consumption is scoped to exactly the broken case:
 * [LONG_CLICK_CONSUMES_NON_ANCHOR_PRESSES] stays false — a press on
 * plain text (or an image, or an input) returns false and reaches the
 * WebView's native selection start exactly as in vc209 — while an
 * anchor hit ([ANCHOR_LONG_PRESS_SELECTS_LINK_TEXT]) runs
 * [htmlAnchorSelectionScript] to establish a DOM selection over the
 * anchor's text, which is what makes Chromium raise its native
 * selection handles + toolbar (Copy included) on builds that would
 * otherwise show nothing. A TAP on an anchor never reaches this
 * listener (a tap is not a long-press) and keeps the vc209
 * [HtmlLinkRouting] behaviour byte-for-byte.
 */
object HtmlSelectionPolicy {
    const val LONG_CLICKABLE = true

    /** vc214: the one scoped long-click listener described above IS installed. */
    const val LONG_CLICK_LISTENER_INSTALLED = true

    /** vc214: the listener consumes ONLY anchor hits; every other press returns false unconsumed. */
    const val LONG_CLICK_CONSUMES_NON_ANCHOR_PRESSES = false

    /** vc214: an anchor long-press establishes a DOM selection over the anchor's text. */
    const val ANCHOR_LONG_PRESS_SELECTS_LINK_TEXT = true

    /**
     * vc218 (item D): an anchor long-press ALSO copies the anchor's URL
     * (the hit test's extra data) straight to the clipboard, with a
     * "Link copied" toast as the visible confirmation. Field evidence
     * on vc217 (Pranto's phone): the vc214 DOM selection DOES appear
     * (highlight) but his WebView build never raises the ActionMode
     * toolbar for a programmatic DOM selection, so there was no Copy
     * action to press — the exact ceiling the vc214 report flagged as
     * phone-owed. This copy path never depends on the ActionMode: it
     * runs inside the same scoped anchor branch of the same listener,
     * alongside (not instead of) the DOM selection, so if a build DOES
     * raise the toolbar the selection + Copy still work as in vc214,
     * and plain-text long-presses are untouched (they never enter the
     * anchor branch). A tap never reaches the long-press path, so
     * tap-to-open routing is unchanged.
     */
    const val ANCHOR_LONG_PRESS_COPIES_LINK_URL = true
}

/** Escapes [value] for embedding inside a single-quoted JavaScript string literal. */
private fun jsSingleQuoted(value: String): String = buildString(value.length + 8) {
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '\'' -> append("\\'")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(ch)
        }
    }
}

/**
 * vc214: the script [HtmlSelectionPolicy.ANCHOR_LONG_PRESS_SELECTS_LINK_TEXT]
 * runs when a long-press lands on an anchor and selects the anchor's
 * CONTENTS with the DOM selection API, the same selection a native
 * long-press on plain text produces, so Chromium's own selection UI
 * (handles, floating toolbar with Copy) takes over from there.
 * Returns a diagnostic string; a page with no matching anchor is a
 * no-op (`'no-anchor'`).
 *
 * vc219 (item C) — WHICH anchor gets selected is reworked. The vc214
 * script trusted the press point first (`elementFromPoint`) and fell
 * back to the FIRST anchor in document order whose `href` equalled
 * the hit test's extra. Field evidence on vc218 (Pranto's phone):
 * "sometimes copying one link makes highlighted another" — the
 * clipboard (copied from the WebView hit test's extra, the pressed
 * link's resolved URL) was correct, but the highlight landed on a
 * different link. Two divergence paths existed in that script:
 *  1. The point path and the copy path are independent sources of
 *     truth: any disagreement between the recorded DOWN point /
 *     `elementFromPoint` and the WebView's own hit test (which uses
 *     the finger's position when the long-press fires, after any
 *     roll/drift, and its own content transform — on vc218's broken
 *     inset layout the page sat horizontally offset/clipped, which
 *     widened exactly this gap) selects a neighbour of the pressed
 *     link while the clipboard gets the pressed link's URL.
 *  2. The fallback's `.find(...)` returns the first-in-document
 *     anchor with the pressed href. Bookmark pages — the field case —
 *     are dense with DUPLICATE hrefs (the same profile/page linked
 *     two or three times in a row), so the fallback highlights an
 *     earlier twin of the pressed link.
 * The vc219 script therefore makes the hit test's [href] the IDENTITY
 * of the pressed link (the same value the clipboard receives — the
 * highlight and the copy can no longer name different URLs):
 * the anchor under the press point is used only when its resolved
 * href EQUALS [href]; otherwise the candidates are exactly the
 * anchors whose href equals [href], and the press point only
 * DISAMBIGUATES among those duplicates — the candidate whose
 * bounding-rect centre is nearest the point wins (the pressed twin,
 * not the first twin). With a null [href] (no hit-test extra) the
 * point's anchor is used as in vc214. [cssX]/[cssY] are CSS pixels,
 * the coordinate space `document.elementFromPoint` and
 * `getBoundingClientRect` share.
 */
fun htmlAnchorSelectionScript(cssX: Float, cssY: Float, href: String?): String {
    val hrefLiteral = href?.let { "'${jsSingleQuoted(it)}'" } ?: "null"
    return "(()=>{" +
        "let a=null;" +
        "const el=document.elementFromPoint($cssX,$cssY);" +
        "const pa=(el&&el.closest)?el.closest('a'):null;" +
        "if(pa&&($hrefLiteral===null||pa.href===$hrefLiteral))a=pa;" +
        "if(!a&&$hrefLiteral!==null){" +
        "const cands=[...document.querySelectorAll('a')].filter(l=>l.href===$hrefLiteral);" +
        "let bd=Infinity;" +
        "for(const l of cands){" +
        "const r=l.getBoundingClientRect();" +
        "const dx=r.left+r.width/2-$cssX;const dy=r.top+r.height/2-$cssY;" +
        "const d=dx*dx+dy*dy;if(d<bd){bd=d;a=l;}" +
        "}" +
        "}" +
        "if(!a)a=pa;" +
        "if(!a)return 'no-anchor';" +
        "const s=window.getSelection();s.removeAllRanges();" +
        "const r=document.createRange();r.selectNodeContents(a);s.addRange(r);" +
        "return 'selected:'+s.toString().length" +
        "})()"
}

/**
 * vc208: the WebView `textZoom` percent for the shared text-preview scale —
 * the same persisted scale the TXT viewer's zoom buttons step (0.7×–3.0×,
 * clamped by `clampTextPreviewScale` in the ui module's TextZoom.kt), so an
 * HTML page and a text file set to the same size really are the same size.
 * The percent range below is exactly that clamp expressed in percent
 * (0.7× → 70, 3.0× → 300); an out-of-range scale (a stale persisted value)
 * is coerced to the same ends the buttons stop at. Pure, so host tests pin
 * the mapping (TextPreviewsTest). vc210: this still only sets the page's
 * text size from the pill; pinch zoom is a separate reachability aid on
 * top of it ([HtmlWebViewPolicy.SUPPORT_ZOOM]) and never writes this
 * scale, so buttons and pinch cannot disagree about the persisted value.
 */
fun textZoomPercentForScale(scale: Float): Int =
    (scale * 100).roundToInt().coerceIn(70, 300)

/**
 * vc210 (rewritten from vc189 Note 21): one step of the WebView teardown
 * the Android `HtmlPreview` runs when its composable leaves composition,
 * as pure data so host tests can pin the ORDER (the Android application
 * of the steps is not host-testable — the same reason
 * [HtmlWebViewPolicy] is pinned as values). See [HtmlTeardownPolicy] for
 * why the vc189 sequence (blank load, manual detach, client swap) is
 * gone: it started work and rearranged the view hierarchy in the middle
 * of the pager's disposal, which is the vc208/vc209 crash class.
 */
enum class HtmlReleaseStep {
    /**
     * vc210: surrender input focus FIRST. The field repro needs the page
     * to have been interacted with (a tap gives the WebView focus and
     * starts its internal focus/selection/IME state); view-only visits
     * never crash. A still-focused WebView keeps focus-driven layout and
     * draw work aimed at the interop LayoutNode while Compose detaches
     * that node for the page switch.
     */
    CLEAR_FOCUS,

    /** Stop any load in flight before anything else touches the view. */
    STOP_LOADING,

    /**
     * Halt JS execution and rendering callbacks on the CURRENT document.
     * This replaces the vc189 blank load (see [HtmlTeardownPolicy]):
     * pausing starts no new work, a load does.
     */
    PAUSE,

    /** Null the download listener so no tap path outlives the view. */
    CLEAR_DOWNLOAD_LISTENER,

    /** Destroy last, on a focus-free, stopped, paused view. */
    DESTROY
}

/**
 * vc210: the teardown contract for `HtmlPreview`, rewritten at the cause
 * of the vc208/vc209 `LayoutNode should be attached to an owner` deaths.
 *
 * What the log PROVES (vc209 log, five identical crashes — 2026-12-05
 * 20:28–20:30 ×4 and 23:33:39): a Java `IllegalStateException` from a
 * Compose LayoutNode owner check, on the main thread, inside
 * `View.draw`/`ViewGroup.dispatchDraw` recursion through
 * AndroidView-interop frames (`AndroidComposeView` → interop holder →
 * LayoutNode draw), i.e. a Compose node was DRAWN after it had been
 * detached from its owner. It is not a renderer-process death (that path
 * is handled and returns true), not a native crash, and not GPU memory.
 *
 * What the code shows the vc189 release did wrong for exactly that
 * signature (the mechanism linking them is INFERENCE, labelled as such):
 * `onRelease` ran DURING the pager's disposal of the page, while the
 * interop holder was detaching the WebView's LayoutNode, and it
 * (a) started a NEW navigation — `loadUrl("about:blank")` — whose
 *     page-started/layout/invalidate work is posted into the very next
 *     draw traversal, which can then reach the already-detached node;
 * (b) manually removed the view from its parent, second-guessing the
 *     AndroidView holder that owns that parentage and tracks it for
 *     measure/layout/draw of the interop node; and
 * (c) never cleared focus, though the repro requires interaction
 *     (focus) and a focused view keeps requesting traversals.
 * The vc210 release therefore starts NOTHING and removes NOTHING: it
 * clears focus, stops loads, pauses the current document, clears the
 * download listener, and destroys — with the REAL WebViewClient still
 * installed through `destroy()` (no client swap: no new load is started
 * during release, so the vc188 swap-first crash window does not reopen,
 * and any late renderer death is still handled by the real client's
 * `onRenderProcessGone`, which returns true).
 */
object HtmlTeardownPolicy {
    /** The exact release sequence `HtmlPreview.onRelease` executes, in order. */
    val RELEASE_STEPS: List<HtmlReleaseStep> = listOf(
        HtmlReleaseStep.CLEAR_FOCUS,
        HtmlReleaseStep.STOP_LOADING,
        HtmlReleaseStep.PAUSE,
        HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER,
        HtmlReleaseStep.DESTROY
    )
}

/**
 * vc210: the AndroidView-interop discipline around the HTML WebView, as
 * pure values so host tests can pin them (the Android application is not
 * host-testable). Both rules exist because WebViewClient callbacks and
 * Compose `update` can fire while a draw/layout traversal or a disposal
 * is in flight — the crash signature above is a node drawn after detach:
 *
 * - [DEFER_CALLBACK_STATE_CHANGES]: a client callback
 *   (`onRenderProcessGone`) must not write Compose snapshot state
 *   synchronously — that schedules a recomposition that can dispose the
 *   AndroidView in the middle of the traversal that delivered the
 *   callback. The state change is posted to the view's message queue
 *   instead, so it lands after the current traversal completes; on a
 *   view that has already been detached the posted action simply never
 *   runs, which is also correct (its composition is gone).
 * - [UPDATE_REQUIRES_ATTACHED_VIEW]: `update` must not load a document
 *   into, or re-zoom, a WebView that is not attached to a window — a
 *   load started on a detaching view posts the same layout/draw work
 *   into a traversal of a node that may already be detached.
 * - [UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM]: re-assigning the same textZoom
 *   on every recomposition forces a WebView layout pass each time;
 *   `update` compares first and only writes on a real change.
 */
object HtmlInteropPolicy {
    const val DEFER_CALLBACK_STATE_CHANGES = true
    const val UPDATE_REQUIRES_ATTACHED_VIEW = true
    const val UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM = true

    /**
     * vc211: the AndroidView factory must NOT write Compose snapshot
     * state. The retraced vc210 arrival crash (2026-12-06 02:19:30,
     * in-zip pager) places a page whose root is HtmlPreview's Column
     * during a draw-triggered `measureAndLayout`; the pager's
     * SubcomposeLayout subcomposes the arriving page DURING that
     * measure pass, so a factory that writes snapshot state (the old
     * `loadedHtml = html`) invalidates snapshot-observed layout-phase
     * reads (AndroidView `update` reads the same state) and forces a
     * second remeasure/relayout inside the same dispatchDraw — the
     * pass in which the just-created interop subtree is restructured
     * while the first pass's MeasuredPage still places it, placing a
     * child whose LayoutNode owner is already null. The loaded-document
     * bookkeeping therefore lives in [HtmlLoadedDocumentTracker], a
     * plain non-snapshot holder: writes from the factory and reads
     * from `update` never touch the snapshot system.
     */
    const val FACTORY_WRITES_SNAPSHOT_STATE = false

    /** vc211: see [FACTORY_WRITES_SNAPSHOT_STATE]. */
    const val LOADED_DOCUMENT_TRACKED_OUTSIDE_SNAPSHOT = true
}

/**
 * vc211: which document a live HTML WebView has been handed, tracked
 * WITHOUT Compose snapshot state (see
 * [HtmlInteropPolicy.FACTORY_WRITES_SNAPSHOT_STATE]). The AndroidView
 * factory runs once per view, so a new document arriving in the same
 * composition slot must be loaded explicitly by `update`; this tracker
 * is the comparison both sides share. It is a plain class on purpose:
 * reads and writes must never invalidate a snapshot observation, in
 * either direction, at any point in a measure/layout/draw traversal.
 */
class HtmlLoadedDocumentTracker {
    private var loadedDocument: String? = null

    /** Record that [html] is the document the view now holds. */
    fun markLoaded(html: String) {
        loadedDocument = html
    }

    /** True when [html] is not the document the view currently holds. */
    fun needsLoad(html: String): Boolean = loadedDocument != html
}

/**
 * vc212: WHERE a settled in-archive HTML entry is composed, as pure
 * values so host tests can pin them (the Android composition is not
 * host-testable).
 *
 * The vc211 field crashes (2026-12-06 16:05:44 / 16:07:02 / 16:07:47 /
 * 16:08:19 / 16:09:05, five `LayoutNode should be attached to an owner`
 * deaths, retraced exactly against the vc211 mapping, map-id 5e65621f)
 * all place a detached direct child of HtmlPreview's Column under the
 * archive pager's `MeasuredPage.place`. In three of the five stacks the
 * removal that detached the child is visible in the tail: a
 * recomposition removed the AndroidView node
 * (Recomposer.applyChanges → UiApplier.remove → LayoutNode.detach →
 * AndroidComposeView.removeAndroidView), and because the WebView held
 * View focus from the interaction (long-press selection, copy, link
 * tap), `ViewGroup.removeViewInternal` called
 * `View.rootViewRequestFocus`; the resulting Compose focus search
 * synchronously force-remeasured an ancestor
 * (TwoDimensionalFocusSearch → remeasureSync → forceRemeasure),
 * running a nested measureAndLayout that placed the pager page from
 * its STALE measured result — the page whose AndroidView child had
 * just been detached. The other two stacks reach the same place
 * through dispatchDraw's remeasureAndRelayoutIfNeeded loop after the
 * same kind of restructure.
 *
 * Both preconditions are properties of the PAGER host shape, not of
 * the WebView: (1) the pager retains a measured page whose placeables
 * can be re-placed after a recomposition removed its content, and
 * (2) the archive overlay additionally swaps a page's content by
 * recomposition (its `page != pagerPosition` gate republishes
 * LoadingState over the settled page) instead of letting the pager's
 * own measure pass retire the page. The standalone Files route —
 * HtmlPreview composed directly in a Box — has neither precondition
 * and is phone-verified perfect for arrival, interaction and copy in
 * vc211. So a settled in-archive HTML entry is composed the same way:
 * directly in the overlay's Box, keyed by entry index, NEVER inside
 * the overlay's HorizontalPager. No swipe behaviour is lost: the
 * pager already refused user scroll on HTML entries
 * (archivePagerUserScrollEnabled), and entry stepping stays on the
 * overlay's header/side-arrow path (onPageSelected), which is not
 * pager-composed. Non-HTML entries keep the pager exactly as before.
 */
object HtmlArchiveHostPolicy {
    /** A settled in-archive HTML entry is composed inside the pager. */
    const val HTML_COMPOSED_INSIDE_PAGER = false

    /** A settled in-archive HTML entry is composed directly in the overlay Box. */
    const val HTML_COMPOSED_DIRECTLY_IN_OVERLAY = true
}

/**
 * vc214 (item 3): the in-archive TEXT read budget, split by entry kind.
 *
 * Field defect: Pranto's real `bookmarks.html` inside NAVELLA.zip —
 * 17,507,361 bytes unpacked (3,467,797 packed; CRC32-verified bridge
 * extraction, see the vc214 slice report) — opens as a completely white
 * page in the archive host: viewer chrome present, no crash, content
 * never appears. Small in-archive HTMLs work, and the same file class
 * works OUTSIDE the zip. The two routes feed the identical
 * `HtmlPreview` / `loadDataWithBaseURL` call; tracing both producers
 * shows exactly ONE difference for this file: the standalone route's
 * HTML reader (`PreviewContentResolver.readHtml`) caps the document at
 * its dedicated HTML budget of 10 MiB and shows the truncated notice
 * past it, while the in-archive producer read text entries at the
 * generic 32 MiB text budget and handed the WebView the whole
 * 17.5 MB string. A 17.5 MB `loadDataWithBaseURL` payload dies
 * silently in his phone's WebView build — no error, no renderer-gone
 * callback the app can see, just a blank committed page — while the
 * ≤10 MiB documents the standalone route produces render fine (the
 * standalone route is the phone-verified reference for "working").
 *
 * Fix, inside the in-archive load path only: an HTML entry is read at
 * the SAME budget the standalone HTML route uses, so an in-archive
 * HTML document is byte-for-byte the class of document the proven
 * route hands the WebView, with the truncated flag (and its on-screen
 * notice) set past the budget exactly as outside the zip. Non-HTML
 * text entries keep the 32 MiB budget untouched. The values duplicate
 * `PreviewContentResolver.HTML_PREVIEW_LIMIT` /
 * `PreviewViewModel.ARCHIVE_TEXT_PREVIEW_LIMIT` (different modules)
 * and are pinned equal by the host tests.
 */
object HtmlArchiveLoadPolicy {
    /** In-archive HTML read budget — equals the standalone HTML route's budget. */
    const val HTML_READ_LIMIT_BYTES = 10 * 1024 * 1024

    /** In-archive non-HTML text read budget — the pre-vc214 budget, unchanged. */
    const val TEXT_READ_LIMIT_BYTES = 32 * 1024 * 1024
}

/** vc214: the read budget the in-archive text producer applies to an entry. */
fun archiveTextReadLimitBytes(isHtml: Boolean): Int =
    if (isHtml) HtmlArchiveLoadPolicy.HTML_READ_LIMIT_BYTES
    else HtmlArchiveLoadPolicy.TEXT_READ_LIMIT_BYTES

/**
 * vc212: the pure gate the archive overlay calls — true when the
 * settled entry is an HTML text entry and must therefore be composed
 * directly (see [HtmlArchiveHostPolicy]), false for every other entry
 * type, which keeps the pager host.
 */
fun archiveHtmlComposedDirectly(isHtmlTextEntry: Boolean): Boolean =
    isHtmlTextEntry && HtmlArchiveHostPolicy.HTML_COMPOSED_DIRECTLY_IN_OVERLAY &&
        !HtmlArchiveHostPolicy.HTML_COMPOSED_INSIDE_PAGER

/**
 * vc189 Note 21 (ghost-flicker): the checklist progress header ghost-flickers
 * between its pre-tick and post-tick states while scrolling — stale
 * compositor tiles inside the ONE live WebView, exposed because nothing
 * opaque sits behind the raster and nothing forces a clean repaint after
 * the page (and its localStorage restore) commits. The fix contract: the
 * WebView and its wrapping column carry an opaque background, and the
 * client forces exactly one full invalidate when a page finishes.
 */
object HtmlRepaintPolicy {
    const val OPAQUE_BACKGROUND = true
    const val INVALIDATE_ON_PAGE_FINISHED = true
}

/**
 * vc212 (vc211 Note 3): the text-selection contract for the TXT/MD
 * document viewers, as pure values so host tests can pin them (the
 * Compose application is not host-testable — the same reason
 * [HtmlSelectionPolicy] is pinned as values).
 *
 * Pranto's requirement: every document viewer gets the standard
 * Android text selection — long-press, selection handles, the floating
 * toolbar with Select all and Copy — including documents inside
 * archives (copy OUT; editing inside an archive is impossible and
 * accepted). On vc211 TXT/MD had NO selection at all: the text was
 * rendered with `ClickableText`, which does not participate in Compose
 * selection, and nothing wrapped it in a `SelectionContainer`.
 *
 * The ANR fence (vc209): the 1.1 MB TXT ANR was one giant main-thread
 * Text layout, fixed by the chunked lazy renderer. Selection must
 * therefore NEVER be one selectable Text over the whole document:
 * [SELECTION_PER_CHUNK_CONTAINER] — the large renderer wraps EACH
 * bounded chunk (≤16 K chars, see LargeTextChunks) in its own
 * `SelectionContainer`, so selection state and layout stay per-chunk
 * and lazy composition is untouched. The honest consequence:
 * [SELECT_ALL_SPANS_WHOLE_DOCUMENT] is true only on the small-file
 * single-Text path (one container around the whole document); on the
 * chunked path Select all covers the current chunk — the standard
 * toolbar's Select all acts on its own container.
 */
object DocumentTextSelectionPolicy {
    /** Selection rides per-chunk containers on the chunked renderer. */
    const val SELECTION_PER_CHUNK_CONTAINER = true

    /** A single selectable Text over a whole large document is forbidden (vc209 ANR). */
    const val SINGLE_GIANT_SELECTABLE_TEXT = false

    /** Small documents: one container around the whole document, Select all = whole document. */
    const val SELECT_ALL_SPANS_WHOLE_DOCUMENT_SMALL = true

    /** Large documents: Select all is honestly per-chunk (the toolbar acts on its container). */
    const val SELECT_ALL_SPANS_WHOLE_DOCUMENT_LARGE = false

    /** In-archive TXT/MD uses the same preview code paths, so copy-out rides the same containers. */
    const val IN_ARCHIVE_SELECTION_SAME_PATH = true
}

/**
 * vc212: the PDF text-selection ceiling, as pure values (see the
 * PdfPageText model in the Android preview package for the text model
 * itself). The viewer's BUILT-IN engine is the framework `PdfRenderer`,
 * which before Android 15 (API 35) exposes ONLY bitmap rendering and
 * link rectangles — no page text at all. API 35 added
 * `PdfRenderer.Page.getTextContents()` (the same Android V feature set
 * the viewer's link support already gates on), so on the built-in
 * engine a real text layer exists exactly there.
 *
 * vc213: the viewer gained a second, bundled engine — PDFium
 * (io.legere:pdfiumandroid, Apache-2.0) — whose FPDFText layer
 * extracts the document's own text at EVERY API level the library
 * supports (min API 24). With the PDFium engine selected, selection
 * is therefore obtainable below API 35 too. On either engine the
 * text is the document's own — never faked (no OCR, no invented
 * text), and a scanned book with no text layer yields no segments
 * on both engines.
 */
object PdfTextSelectionPolicy {
    /** First API level whose PdfRenderer exposes page text (`getTextContents`).
     * This gates the BUILT-IN engine's text path only (vc213). */
    const val TEXT_CONTENTS_MIN_SDK = 35 // Build.VERSION_CODES.VANILLA_ICE_CREAM

    /** Whether the current build bundles any PDF text-extraction library.
     * vc213: true — the bundled PDFium engine carries FPDFText. */
    const val BUNDLED_TEXT_EXTRACTION_LIBRARY = true

    /** Whether the bundled engine's text layer works at every API level
     * (no API gate, unlike the built-in engine's API-35 text path). */
    const val BUNDLED_TEXT_EXTRACTION_ALL_API_LEVELS = true

    /** Selection, where it exists, is per page (the text model is per page). */
    const val SELECTION_PER_PAGE = true
}
