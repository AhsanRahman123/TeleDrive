package com.drdisagree.teledrive.presentation.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.files.TextLinkRange
import com.drdisagree.teledrive.core.files.Urls

/** Renders the pure [MarkdownBlock]/[MarkdownInline] model; unrecognized text stays as written. */
@Composable
fun MarkdownText(
    text: String,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    textScale: Float = 1f
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val quoteColor = MaterialTheme.colorScheme.onSurfaceVariant

    // vc210 (TXT/MD smoothness): the block parse is pure and depends only
    // on [text], so it is remembered across recompositions. Before this,
    // EVERY recomposition of a markdown surface — each zoom settle, each
    // parent state change, each lazily-recomposed chunk in the large-text
    // list — re-ran the full parse (and the per-line inline parse in
    // MarkdownLine below) on the main thread. The parse result is now
    // computed once per distinct text; only text layout re-runs when the
    // scale changes, which is the minimum a font-size zoom requires.
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    Column(modifier = modifier.fillMaxWidth()) {
        // vc238 item 15: exact copy separators — first block none,
        // a blank line makes the next separator a blank line, every
        // other block boundary is one newline (the source line break).
        var separator = ""
        blocks.forEach { block ->
            SelectableSeparator(separator) {
                MarkdownBlockView(block, textScale, linkColor, quoteColor, onOpenUrl)
            }
            separator = if (block is MarkdownBlock.Blank) "\n\n" else "\n"
        }
    }
}

/** Block markers nest, so a quote's content is rendered by recursion on its inner text. */
@Composable
private fun MarkdownBlockView(
    block: MarkdownBlock,
    textScale: Float,
    linkColor: Color,
    quoteColor: Color,
    onOpenUrl: (String) -> Unit,
    quoted: Boolean = false,
    depth: Int = 0
) {
    val body = MaterialTheme.typography.bodyMedium.let {
        if (quoted) it.copy(fontStyle = FontStyle.Italic, color = quoteColor) else it
    }

    when (block) {
        MarkdownBlock.Blank -> Spacer(Modifier.height(8.dp))

        is MarkdownBlock.CodeFence -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp)
        ) {
            val codeText = block.lines.joinToString("\n")
            val (selectableModifier, onSelectableLayout) =
                rememberSelectableTextNode(codeText)
            Text(
                text = codeText,
                style = MaterialTheme.typography.bodySmall
                    .copy(fontFamily = FontFamily.Monospace)
                    .scaledBy(textScale),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = selectableModifier,
                onTextLayout = onSelectableLayout
            )
        }

        is MarkdownBlock.Quote -> Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .width(QUOTE_BAR_WIDTH)
                    .heightIn(min = QUOTE_BAR_MIN_HEIGHT)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                // vc210: same remember discipline as the top level — a
                // quote's inner parse is a pure function of its text.
                val innerBlocks = remember(block.text) { parseMarkdownBlocks(block.text) }
                var innerSeparator: String? = null
                innerBlocks.forEach { inner ->
                    val sep = innerSeparator
                    if (sep == null) {
                        // First inner block inherits the quote's separator.
                        MarkdownBlockView(inner, textScale, linkColor, quoteColor, onOpenUrl, quoted = true, depth = depth + 1)
                    } else {
                        SelectableSeparator(sep) {
                            MarkdownBlockView(inner, textScale, linkColor, quoteColor, onOpenUrl, quoted = true, depth = depth + 1)
                        }
                    }
                    innerSeparator = if (inner is MarkdownBlock.Blank) "\n\n" else "\n"
                }
            }
        }

        is MarkdownBlock.Bullet -> Row(
            modifier = Modifier.padding(start = 8.dp + NESTED_INDENT * block.depth)
        ) {
            Text(
                text = bulletFor(block.depth),
                style = body.scaledBy(textScale),
                color = if (quoted) quoteColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(vertical = 2.dp)
            )
            Spacer(Modifier.width(8.dp))
            MarkdownBlockView(
                classifyMarkdownLine(block.text), textScale, linkColor, quoteColor,
                onOpenUrl, quoted, depth + 1
            )
        }

        is MarkdownBlock.Numbered -> Row(
            modifier = Modifier.padding(start = 8.dp + NESTED_INDENT * block.depth)
        ) {
            Text(
                text = "${block.number}.",
                style = body.scaledBy(textScale),
                color = if (quoted) quoteColor else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(vertical = 2.dp)
            )
            Spacer(Modifier.width(8.dp))
            MarkdownBlockView(
                classifyMarkdownLine(block.text), textScale, linkColor, quoteColor,
                onOpenUrl, quoted, depth + 1
            )
        }

        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            MarkdownLine(block.text, style.scaledBy(textScale), linkColor, onOpenUrl)
        }

        is MarkdownBlock.Paragraph ->
            if (depth >= MAX_BLOCK_DEPTH) {
                MarkdownLine(block.text, body.scaledBy(textScale), linkColor, onOpenUrl)
            } else {
                // A paragraph can still carry a nested block marker (e.g. inside a
                // bullet's text): re-classify once so nesting keeps working.
                val inner = classifyMarkdownLine(block.text)
                if (inner is MarkdownBlock.Paragraph || inner is MarkdownBlock.Blank) {
                    MarkdownLine(block.text, body.scaledBy(textScale), linkColor, onOpenUrl)
                } else {
                    MarkdownBlockView(inner, textScale, linkColor, quoteColor, onOpenUrl, quoted, depth + 1)
                }
            }
    }
}

private fun bulletFor(depth: Int): String = when (depth % 3) {
    0 -> "•"
    1 -> "◦"
    else -> "▪"
}

@Composable
private fun MarkdownLine(
    line: String,
    style: TextStyle,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // vc210: the inline parse + AnnotatedString build is a pure function
    // of the line and the link colour — remember it so a zoom settle (the
    // style changes, the spans do not) does not re-parse every line.
    val parsed = remember(line, linkColor) {
        inlineMarkdown(line, linkColor)
    }
    val onSurface = MaterialTheme.colorScheme.onSurface
    // vc212: this was a ClickableText, which never participates in
    // Compose text selection — inside a SelectionContainer it stayed
    // unselectable (the vc211 MD defect).
    // vc214 (item 1): the vc212 LinkAnnotation.Clickable form still
    // starved selection on the link spans themselves (field-proven:
    // MD links never engage long-press selection, plain MD text does).
    // A LinkTapText keeps the same rendering (colour + underline spans)
    // with NO LinkAnnotation: tap-to-open rides an observe-only tap
    // observer resolved against the link ranges collected during the
    // build (annotated-string coordinates), and long-press selection
    // is owned by the ancestor SelectionContainer everywhere.
    LinkTapText(
        text = parsed.first,
        links = parsed.second,
        style = style,
        color = style.color.takeOrElse { onSurface },
        onOpenUrl = onOpenUrl,
        modifier = modifier.padding(vertical = 2.dp)
    )
}

private fun Color.takeOrElse(fallback: () -> Color): Color =
    if (this == Color.Unspecified) fallback() else this

/**
 * vc214: returns the annotated line AND its link ranges in
 * ANNOTATED-string coordinates (markdown syntax is stripped during
 * the build, so source-line offsets would be wrong). The ranges feed
 * [LinkTapText]'s observe-only tap observer; the spans are styled
 * exactly as the vc212 LinkAnnotation styles rendered them.
 */
private fun inlineMarkdown(
    line: String,
    linkColor: Color
): Pair<AnnotatedString, List<TextLinkRange>> {
    val ranges = mutableListOf<TextLinkRange>()
    val annotated = buildAnnotatedString {
        appendInline(parseMarkdownInline(line), linkColor, ranges)
    }
    return annotated to ranges
}

/** Styles nest, so wrapped text renders its parsed children; code stays as written. */
private fun AnnotatedString.Builder.appendInline(
    nodes: List<MarkdownInline>,
    linkColor: Color,
    ranges: MutableList<TextLinkRange>
) {
    for (node in nodes) {
        when (node) {
            is MarkdownInline.Text -> appendPlain(node.text, linkColor, ranges)
            is MarkdownInline.Link -> {
                val normalized = Urls.normalize(node.url)
                val start = length
                withStyle(linkSpanStyle(linkColor)) {
                    appendInline(node.children, linkColor, ranges)
                }
                ranges.add(TextLinkRange(start, length, normalized))
            }
            is MarkdownInline.Bold ->
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendInline(node.children, linkColor, ranges)
                }
            is MarkdownInline.Strike ->
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    appendInline(node.children, linkColor, ranges)
                }
            is MarkdownInline.Code ->
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(node.text) }
            is MarkdownInline.Italic ->
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendInline(node.children, linkColor, ranges)
                }
        }
    }
}

/** vc214: the link span style — exactly the vc212 TextLinkStyles style
 *  (link colour + underline), now a plain span with no annotation. */
private fun linkSpanStyle(linkColor: Color): SpanStyle =
    SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)

private fun AnnotatedString.Builder.appendPlain(
    segment: String,
    linkColor: Color,
    ranges: MutableList<TextLinkRange>
) {
    var cursor = 0
    Urls.PATTERN.findAll(segment).forEach { match ->
        append(segment.substring(cursor, match.range.first))
        val url = match.value.trimEnd('.', ',', ';', ':')
        val start = length
        withStyle(linkSpanStyle(linkColor)) { append(url) }
        ranges.add(TextLinkRange(start, length, Urls.normalize(url)))
        cursor = match.range.first + url.length
    }
    append(segment.substring(cursor))
}

private inline fun AnnotatedString.Builder.withStyle(
    style: SpanStyle,
    block: () -> Unit
) {
    val index = pushStyle(style)
    block()
    pop(index)
}

/**
 * vc235 item 19: zoom changes size only, never the breathing-room ratio.
 * Line height is ALWAYS explicit and proportional to the scaled font size
 * (an unspecified line height used to fall back to platform leading, whose
 * ratio drifts with size), and leading is never trimmed — the default trim
 * ate the gap at small zooms, which is why 105% felt compact while 132%
 * had a visible gap. Ratio preserved from the style when it has one.
 */
fun TextStyle.scaledBy(scale: Float): TextStyle {
    val ratio = if (fontSize.isSpecified && lineHeight.isSpecified && fontSize.value > 0f) {
        lineHeight.value / fontSize.value
    } else {
        TEXT_LINE_HEIGHT_RATIO
    }
    val scaledFontSize = if (fontSize.isSpecified) fontSize * scale else fontSize
    return copy(
        fontSize = scaledFontSize,
        lineHeight = if (scaledFontSize.isSpecified) {
            scaledFontSize * ratio
        } else {
            lineHeight
        },
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None
        )
    )
}

/** Fallback line-height ratio when a style carries no explicit line height. */
const val TEXT_LINE_HEIGHT_RATIO: Float = 1.5f

/** Pure ratio helper for tests: line height at [scale] for a base size. */
fun textLineHeightSp(baseFontSizeSp: Float, baseLineHeightSp: Float?, scale: Float): Float {
    val ratio = if (baseLineHeightSp != null && baseFontSizeSp > 0f) {
        baseLineHeightSp / baseFontSizeSp
    } else {
        TEXT_LINE_HEIGHT_RATIO
    }
    return baseFontSizeSp * scale * ratio
}

private const val MAX_BLOCK_DEPTH = 6
private val NESTED_INDENT = 16.dp
private val QUOTE_BAR_WIDTH = 3.dp
private val QUOTE_BAR_MIN_HEIGHT = 20.dp


/**
 * vc259 clean text viewer: plain text reads like a document, not a
 * terminal. Reading files (.txt/.md/subtitles/prose) use the
 * proportional body style with a 1.5 line-height ratio that
 * [scaledBy] keeps constant at every zoom; code/log/data files keep
 * monospace, where column alignment is the point. Word-boundary wrap
 * is Compose's default soft wrap; only unbreakable tokens split.
 */
private val MONOSPACE_TEXT_EXTENSIONS = setOf(
    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "json", "xml",
    "log", "sh", "bash", "c", "h", "cpp", "hpp", "cs", "go", "rs",
    "css", "scss", "yml", "yaml", "toml", "ini", "cfg", "conf",
    "gradle", "properties", "sql", "php", "rb", "swift"
)

fun isMonospaceTextFile(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").lowercase() in MONOSPACE_TEXT_EXTENSIONS

@Composable
fun plainTextViewerStyle(fileName: String, textScale: Float): TextStyle {
    val color = MaterialTheme.colorScheme.onSurface
    return if (isMonospaceTextFile(fileName)) {
        MaterialTheme.typography.bodySmall
            .copy(fontFamily = FontFamily.Monospace, color = color)
            .scaledBy(textScale)
    } else {
        // bodyLarge is 16sp/24sp = the 1.5 reading ratio.
        MaterialTheme.typography.bodyLarge
            .copy(color = color)
            .scaledBy(textScale)
    }
}
