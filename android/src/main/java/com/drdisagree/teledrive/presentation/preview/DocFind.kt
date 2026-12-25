package com.drdisagree.teledrive.presentation.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_find
import com.drdisagree.teledrive.resources.preview_find_close
import com.drdisagree.teledrive.resources.preview_find_hint
import com.drdisagree.teledrive.resources.preview_find_next
import com.drdisagree.teledrive.resources.preview_find_previous
import java.text.Normalizer
import org.jetbrains.compose.resources.stringResource

/**
 * vc265 — document Find for every document viewer (PDF, HTML,
 * TXT/code, Markdown, large text, EPUB/OOXML extracted text, and
 * the in-archive text/HTML/PDF entries), on every route that hosts
 * them (Files pager, archive overlay, local viewer).
 *
 * Shape follows the reference MD find box: a search button in the
 * host toolbar opens an inline find box in that toolbar — query
 * field, truthful 1-based count ("1 of 14", never "0 of 14" while
 * a match is highlighted), Previous/Next (up/down), close. The
 * settled document page registers its [DocFindController] into the
 * host bar exactly as it registers go-to-top/bottom
 * (DocScrollChrome); a page with no document registers nothing, so
 * no dead button is ever composed.
 *
 * Matching is Bengali-safe (bengali_text_handling skill): both
 * sides are matched on NFC-normalised COPIES — the document text
 * is never rewritten — so composed কো and decomposed ক+ে+া find
 * each other; only ZWSP/BOM are stripped (ZWNJ/ZWJ are writing and
 * stay); hyphen/space variants fold together (well-known = well
 * known = well–known, a line break counts as a space); Bengali
 * digits fold with ASCII digits; case folds. Returned ranges are
 * offsets into the ORIGINAL text and always span whole grapheme
 * clusters, so a conjunct like ক্ষ is highlighted whole, never
 * sliced mid-cluster.
 */

/** One match: [start, end) offsets into the searched original text. */
data class DocFindMatch(val start: Int, val end: Int)

/** Truthful 1-based count label; "0 of 0" only when nothing matches. */
fun docFindLabel(currentIndex: Int, total: Int): String =
    if (total <= 0 || currentIndex < 0) "0 of 0" else "${currentIndex + 1} of $total"

/** Previous/Next index with wrap at both ends; -1 when no matches. */
fun docFindStepIndex(current: Int, total: Int, delta: Int): Int {
    if (total <= 0) return -1
    if (current < 0) return if (delta < 0) total - 1 else 0
    return ((current + delta) % total + total) % total
}

/**
 * A normalised copy of [text] plus, per normalised char, the
 * original [start, end) span it came from. Segmentation is by
 * grapheme-ish cluster (base + combining marks + ZWJ/ZWNJ joins),
 * NFC is applied per cluster, so a match boundary can never land
 * inside a cluster: the mapped original range always covers whole
 * clusters. Hyphen/space runs collapse to one space whose span
 * covers the whole run.
 */
internal class DocFindNormalised(
    val text: String,
    private val starts: IntArray,
    private val ends: IntArray
) {
    fun originalRange(normStart: Int, normEnd: Int): DocFindMatch =
        DocFindMatch(starts[normStart], ends[normEnd - 1])
}

private fun isFindSpaceOrHyphen(ch: Char): Boolean =
    ch.isWhitespace() || ch == '\u00a0' || ch == '-' ||
        ch in '\u2010'..'\u2015' || ch == '\u2212'

private fun foldFindChar(ch: Char): Char = when {
    ch in '\u09e6'..'\u09ef' -> '0' + (ch - '\u09e6') // Bengali digits
    else -> ch.lowercaseChar()
}

internal fun docFindNormalise(text: String): DocFindNormalised {
    val out = StringBuilder(text.length)
    val starts = ArrayList<Int>(text.length)
    val ends = ArrayList<Int>(text.length)
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        // ZWSP / BOM are copy noise, stripped from the copy only.
        if (ch == '\u200b' || ch == '\ufeff') {
            i++
            continue
        }
        if (isFindSpaceOrHyphen(ch)) {
            // One folded space per run (spaces, hyphens, line
            // breaks, NBSP in any mix), spanning the whole run.
            var j = i + 1
            while (j < text.length && isFindSpaceOrHyphen(text[j])) j++
            out.append(' ')
            starts.add(i)
            ends.add(j)
            i = j
            continue
        }
        // One cluster: base char plus following combining marks,
        // nukta/vowel signs, and ZWJ/ZWNJ-joined continuations.
        var j = i + 1
        while (j < text.length) {
            val next = text[j]
            val type = Character.getType(next)
            val joins = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt() ||
                next == '\u200c' || next == '\u200d'
            if (joins) {
                j++
                // A ZWJ/ZWNJ also pulls the following base in.
                if ((next == '\u200c' || next == '\u200d') && j < text.length) j++
            } else {
                break
            }
        }
        val cluster = Normalizer.normalize(text.substring(i, j), Normalizer.Form.NFC)
        for (c in cluster) {
            out.append(foldFindChar(c))
            starts.add(i)
            ends.add(j)
        }
        i = j
    }
    return DocFindNormalised(
        out.toString(),
        starts.toIntArray(),
        ends.toIntArray()
    )
}

/**
 * All non-overlapping matches of [query] in [text], in order, as
 * original-text ranges. An empty/blank query matches nothing (it
 * is a substring of everything). Leading/trailing space or hyphen
 * in the query is ignored.
 */
fun docFindMatches(text: String, query: String): List<DocFindMatch> {
    if (text.isEmpty()) return emptyList()
    val needle = docFindNormalise(query).text.trim(' ')
    if (needle.isEmpty()) return emptyList()
    val haystack = docFindNormalise(text)
    val matches = ArrayList<DocFindMatch>()
    var from = 0
    while (true) {
        val at = haystack.text.indexOf(needle, from)
        if (at < 0) break
        matches += haystack.originalRange(at, at + needle.length)
        from = at + needle.length
    }
    return matches
}

/**
 * The searchable corpus of a small document: its rendered nodes
 * joined by their exact separators (the copy join), with a map
 * from corpus offsets back to node ranges for the highlight.
 */
class DocFindNodeCorpus internal constructor(
    val text: String,
    private val spans: List<Span>
) {
    internal data class Span(
        val nodeId: Long,
        val corpusStart: Int,
        val textLength: Int
    )

    data class NodeRange(val nodeId: Long, val start: Int, val end: Int)

    /** The node ranges a corpus [match] touches, in document order. */
    fun nodeRanges(match: DocFindMatch): List<NodeRange> {
        val ranges = ArrayList<NodeRange>()
        for (span in spans) {
            val spanEnd = span.corpusStart + span.textLength
            val from = maxOf(match.start, span.corpusStart)
            val to = minOf(match.end, spanEnd)
            if (to > from) {
                ranges += NodeRange(
                    span.nodeId,
                    from - span.corpusStart,
                    to - span.corpusStart
                )
            }
        }
        return ranges
    }
}

fun docFindNodeCorpus(nodes: List<SelectableNodeText>): DocFindNodeCorpus {
    val out = StringBuilder()
    val spans = ArrayList<DocFindNodeCorpus.Span>(nodes.size)
    var first = true
    for (node in nodes) {
        if (!first) out.append(node.separatorBefore)
        first = false
        spans += DocFindNodeCorpus.Span(node.id, out.length, node.text.length)
        out.append(node.text)
    }
    return DocFindNodeCorpus(out.toString(), spans)
}

/**
 * The searchable corpus of a large document: its chunk texts
 * joined by one newline (chunks already end at line boundaries in
 * the normal case; the joiner only ever folds to a space), with a
 * map from a corpus match to its chunk + chunk-local offsets.
 */
class DocFindChunkCorpus internal constructor(
    val text: String,
    private val chunkStarts: IntArray,
    private val chunkLengths: IntArray
) {
    data class Located(
        val chunkIndex: Int,
        val localStart: Int,
        val localEnd: Int
    )

    fun locate(match: DocFindMatch): Located {
        var index = chunkStarts.binarySearch(match.start)
        if (index < 0) index = -index - 2
        index = index.coerceIn(0, maxOf(0, chunkStarts.size - 1))
        val localStart = (match.start - chunkStarts[index])
            .coerceIn(0, chunkLengths[index])
        val localEnd = (match.end - chunkStarts[index])
            .coerceIn(localStart, chunkLengths[index])
        return Located(index, localStart, localEnd)
    }
}

fun docFindChunkCorpus(chunks: List<String>): DocFindChunkCorpus {
    val out = StringBuilder()
    val starts = IntArray(chunks.size)
    val lengths = IntArray(chunks.size)
    chunks.forEachIndexed { index, chunk ->
        if (index > 0) out.append('\n')
        starts[index] = out.length
        lengths[index] = chunk.length
        out.append(chunk)
    }
    return DocFindChunkCorpus(out.toString(), starts, lengths)
}

/**
 * The cell range a PDF page-text [match] covers. pageText inserts
 * '\n' between lines (PdfSelectionModel), so text offsets and
 * cell indices differ by the line count before them; the mapping
 * is rebuilt from the model's line starts.
 */
internal fun pdfFindCellRange(model: PdfTextModel, match: DocFindMatch): IntRange? {
    if (model.isEmpty) return null
    // textIndex -> cellIndex, -1 for the inserted line breaks.
    val cellOfText = IntArray(model.pageText.length) { -1 }
    var textIndex = 0
    model.lineStarts.forEachIndexed { line, cellStart ->
        if (line > 0) textIndex++ // the inserted '\n'
        val cellEnd = if (line + 1 < model.lineStarts.size) {
            model.lineStarts[line + 1]
        } else {
            model.cells.size
        }
        for (cell in cellStart until cellEnd) {
            if (textIndex < cellOfText.size) cellOfText[textIndex] = cell
            textIndex++
        }
    }
    var first = -1
    var last = -1
    for (i in match.start until minOf(match.end, cellOfText.size)) {
        val cell = cellOfText[i]
        if (cell >= 0) {
            if (first < 0) first = cell
            last = cell
        }
    }
    return if (first < 0) null else first..last
}

/**
 * One document page's Find state + viewer callbacks, registered
 * into the host toolbar. The host bar drives [setQuery]/[step]/
 * [close]; the viewer publishes [total]/[current] back through
 * [publish] and reveals the current match itself.
 */
class DocFindController {
    var open by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var total by mutableIntStateOf(0)
        private set
    var current by mutableIntStateOf(-1)
        private set
    var searching by mutableStateOf(false)
        private set

    val label: String get() = docFindLabel(current, total)

    var onQueryChanged: (String) -> Unit = {}
    var onStep: (Int) -> Unit = {}
    var onClosed: () -> Unit = {}
    var onOpened: () -> Unit = {}

    fun openFind() {
        if (open) return
        open = true
        onOpened()
    }

    fun updateQuery(value: String) {
        query = value
        onQueryChanged(value)
    }

    fun step(delta: Int) {
        if (total > 0) onStep(delta)
    }

    fun close() {
        if (!open) return
        open = false
        onClosed()
    }

    fun publish(total: Int, current: Int, searching: Boolean = false) {
        this.total = total
        this.current = if (total <= 0) -1 else current.coerceIn(0, total - 1)
        this.searching = searching
    }
}

class DocFindRegistrar(
    private val onRegister: (DocFindController) -> Unit,
    private val onUnregister: (DocFindController) -> Unit
) {
    fun register(controller: DocFindController) = onRegister(controller)
    fun unregister(controller: DocFindController) = onUnregister(controller)
}

/** Host-side registrar bound to a state holder (the go-to shape). */
fun docFindRegistrar(
    current: () -> DocFindController?,
    set: (DocFindController?) -> Unit
): DocFindRegistrar = DocFindRegistrar(
    onRegister = { set(it) },
    onUnregister = { if (current() === it) set(null) }
)

/** The toolbar search button; composed only where a document registered. */
@Composable
internal fun DocFindButton(controller: DocFindController) {
    IconButton(
        onClick = { controller.openFind() },
        modifier = Modifier.testTag("doc-find-open")
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = stringResource(Res.string.preview_find)
        )
    }
}

/**
 * The inline find box that replaces the toolbar's title/actions
 * while open: field, 1-based count, Previous, Next, close. Enter
 * steps to the next match. Width-bounded so the count and buttons
 * never clip on a narrow phone or in landscape.
 */
@Composable
internal fun DocFindBar(controller: DocFindController, modifier: Modifier = Modifier) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(controller) { focusRequester.requestFocus() }
    // Back closes Find before it leaves the viewer (every host).
    BackHandler { controller.close() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 96.dp)
        ) {
            BasicTextField(
                value = controller.query,
                onValueChange = { controller.updateQuery(it) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { controller.step(1) }
                ),
                decorationBox = { inner ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        if (controller.query.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.preview_find_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Row(modifier = Modifier.weight(1f)) { inner() }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("doc-find-field")
            )
        }
        Text(
            text = if (controller.searching) "…" else controller.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (controller.total > 0 || controller.query.isEmpty()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
            maxLines = 1,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .testTag("doc-find-count")
        )
        IconButton(
            onClick = { controller.step(-1) },
            enabled = controller.total > 0,
            modifier = Modifier.testTag("doc-find-previous")
        ) {
            Icon(
                Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(Res.string.preview_find_previous)
            )
        }
        IconButton(
            onClick = { controller.step(1) },
            enabled = controller.total > 0,
            modifier = Modifier.testTag("doc-find-next")
        ) {
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(Res.string.preview_find_next)
            )
        }
        IconButton(
            onClick = { controller.close() },
            modifier = Modifier.testTag("doc-find-close")
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(Res.string.preview_find_close)
            )
        }
    }
}

/**
 * One highlight segment in node-corpus coordinates: [tag] is the
 * large-text chunk index (null = the whole small document), and
 * [start]/[end] are offsets into that chunk's (or document's)
 * rendered-node corpus. The overlay resolves segments against the
 * nodes composed right now, so a match in an uncomposed chunk
 * simply draws nothing until its chunk scrolls in.
 */
data class DocFindSegment(
    val tag: Any?,
    val start: Int,
    val end: Int,
    val current: Boolean
)

/**
 * Screen-space find highlights over a [DocSelectionController]'s
 * nodes — the selection overlay's geometry (content origin +
 * transform), drawn under it. All matches light, the current one
 * strong. Never intercepts touches.
 */
@Composable
internal fun DocFindHighlightOverlay(
    selection: DocSelectionController,
    segments: List<DocFindSegment>,
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE") val version = selection.version
    if (segments.isEmpty()) return
    val light = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
    val strong = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
    androidx.compose.foundation.Canvas(modifier = modifier.fillMaxSize()) {
        val ordered = selection.orderedNodes()
        if (ordered.isEmpty()) return@Canvas
        val byTag = ordered.groupBy { it.tag }
        val corpora = HashMap<Any?, DocFindNodeCorpus>()
        val nodesById = ordered.associateBy { it.id }
        // Current last so it paints over neighbouring light matches.
        for (segment in segments.sortedBy { it.current }) {
            val corpus = corpora.getOrPut(segment.tag) {
                docFindNodeCorpus(
                    (byTag[segment.tag] ?: emptyList()).map {
                        SelectableNodeText(it.id, it.text, it.separatorBefore)
                    }
                )
            }
            val ranges = corpus.nodeRanges(
                DocFindMatch(segment.start, segment.end)
            )
            for (range in ranges) {
                val node = nodesById[range.nodeId] ?: continue
                val layout = node.layout ?: continue
                val origin = selection.contentOriginOf(node) ?: continue
                if (range.end <= range.start) continue
                val path = layout.getPathForRange(
                    range.start.coerceIn(0, node.text.length),
                    range.end.coerceIn(0, node.text.length)
                )
                val screenOrigin = selection.screenPointOf(origin)
                val scale = selection.contentScale()
                path.transform(
                    androidx.compose.ui.graphics.Matrix().apply {
                        translate(screenOrigin.x, screenOrigin.y)
                        scale(scale, scale, 1f)
                    }
                )
                drawPath(path, if (segment.current) strong else light)
            }
        }
    }
}

/** Content-space top of a segment's first composed node range, for reveal. */
internal fun docFindSegmentContentTop(
    selection: DocSelectionController,
    segment: DocFindSegment
): Float? {
    val ordered = selection.orderedNodes().filter { it.tag == segment.tag }
    if (ordered.isEmpty()) return null
    val corpus = docFindNodeCorpus(
        ordered.map { SelectableNodeText(it.id, it.text, it.separatorBefore) }
    )
    val range = corpus.nodeRanges(DocFindMatch(segment.start, segment.end))
        .firstOrNull() ?: return null
    val node = ordered.firstOrNull { it.id == range.nodeId } ?: return null
    val layout = node.layout ?: return null
    val origin = selection.contentOriginOf(node) ?: return null
    val at = range.start.coerceIn(0, maxOf(0, node.text.length - 1))
    return origin.y + layout.getBoundingBox(at).top
}
