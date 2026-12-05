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
    const val SUPPORT_ZOOM = false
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
 */
object HtmlRenderPolicy {
    /** Render the preview WebView in a software layer (see above). */
    const val SOFTWARE_LAYER = true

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
 * start hangs off). `HtmlPreview` therefore pins long-clickable ON and
 * installs NO long-click listener at all — and no parent of the HTML
 * branch (pager, chrome overlay, side arrows, zoom pill) installs a
 * long-press consumer over the page area either (verified by inspection
 * of PreviewScreen / LocalPreviewScreen for vc209).
 */
object HtmlSelectionPolicy {
    const val LONG_CLICKABLE = true
    const val CONSUMING_LONG_CLICK_LISTENER_INSTALLED = false
}

/**
 * vc208: the WebView `textZoom` percent for the shared text-preview scale —
 * the same persisted scale the TXT viewer's zoom buttons step (0.7×–3.0×,
 * clamped by `clampTextPreviewScale` in the ui module's TextZoom.kt), so an
 * HTML page and a text file set to the same size really are the same size.
 * The percent range below is exactly that clamp expressed in percent
 * (0.7× → 70, 3.0× → 300); an out-of-range scale (a stale persisted value)
 * is coerced to the same ends the buttons stop at. Pure, so host tests pin
 * the mapping (TextPreviewsTest). Pinch zoom stays OFF — this only sets the
 * page's initial text size, it does not touch [HtmlWebViewPolicy.SUPPORT_ZOOM].
 */
fun textZoomPercentForScale(scale: Float): Int =
    (scale * 100).roundToInt().coerceIn(70, 300)

/**
 * vc189 Note 21: one step of the WebView teardown the Android `HtmlPreview`
 * runs when its composable leaves composition, as pure data so host tests can
 * pin the ORDER (the Android application of the steps is not host-testable —
 * the same reason [HtmlWebViewPolicy] is pinned as values).
 *
 * Since vc188 Note 14 every in-zip HTML switch destroys the old WebView
 * (`key(entryIndex)`), and the vc188 teardown was a bare synchronous
 * `destroy()` with the client swapped to a bare `WebViewClient()` FIRST —
 * whose default `onRenderProcessGone` returns false, which crashes the whole
 * app if the renderer dies in that window, and which meets a renderer still
 * busy with the page's scripts/storage/compositor work after the user has
 * interacted with the page (the field crash: tick a checkbox, then switch).
 */
enum class HtmlReleaseStep {
    /** Stop any load in flight before anything else touches the view. */
    STOP_LOADING,

    /**
     * Load a blank page while the REAL client is still installed: ends the
     * document's scripts, timers and pending DOM work, gives the storage
     * layer a clean page to flush against, and a renderer death during this
     * quiesce is still handled by the real client's `onRenderProcessGone`.
     */
    LOAD_BLANK,

    /** Halt JS execution and rendering callbacks on the now-blank view. */
    PAUSE,

    /** Detach from the parent so `destroy()` meets a detached view. */
    DETACH_FROM_PARENT,

    /**
     * Only once the page is blank and paused may the client be swapped for
     * the bare one whose unhandled renderer-gone would crash the app — by
     * now no renderer work remains to die noisily.
     */
    SWAP_CLIENT,

    /** Null the download listener so no tap path outlives the view. */
    CLEAR_DOWNLOAD_LISTENER,

    /** Destroy last, on a quiescent, detached view. */
    DESTROY
}

/**
 * vc189 Note 21: the quiesce-then-destroy teardown contract for `HtmlPreview`,
 * plus the ghost-flicker repaint contract. See [HtmlReleaseStep].
 */
object HtmlTeardownPolicy {
    /** The blank page loaded to quiesce the document before destroy. */
    const val QUIESCE_URL = "about:blank"

    /** The exact release sequence `HtmlPreview.onRelease` executes, in order. */
    val RELEASE_STEPS: List<HtmlReleaseStep> = listOf(
        HtmlReleaseStep.STOP_LOADING,
        HtmlReleaseStep.LOAD_BLANK,
        HtmlReleaseStep.PAUSE,
        HtmlReleaseStep.DETACH_FROM_PARENT,
        HtmlReleaseStep.SWAP_CLIENT,
        HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER,
        HtmlReleaseStep.DESTROY
    )
}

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
