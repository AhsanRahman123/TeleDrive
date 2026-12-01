package com.drdisagree.teledrive.presentation.note

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

fun TextFieldValue.apply(action: MarkdownAction, placeholder: String, url: String): TextFieldValue =
    when (action) {
        is MarkdownAction.Wrap -> wrap(action.prefix, action.suffix, placeholder)
        is MarkdownAction.LinePrefix -> prefixLine(action.prefix)
        MarkdownAction.Link -> wrapLink(placeholder, url)
    }

/**
 * vc189 (Note 5): wrap is a TOGGLE, and an empty selection never inserts a
 * placeholder word. Before this fix an empty selection inserted the literal
 * word "text" between the markers (the link placeholder was reused for every
 * wrap action).
 *
 * - Empty selection: insert both markers and park the caret BETWEEN them, so
 *   the user types the word that gets formatted.
 * - Selection already wrapped (markers just outside it, or included in it):
 *   remove the markers — pressing Bold on bold text un-bolds it.
 * - Otherwise: wrap the selection and keep it selected.
 */
private fun TextFieldValue.wrap(
    prefix: String,
    suffix: String,
    @Suppress("UNUSED_PARAMETER") placeholder: String
): TextFieldValue {
    val start = selection.min
    val end = selection.max
    if (start == end) {
        val updated = text.replaceRange(start, start, "$prefix$suffix")
        return copy(text = updated, selection = TextRange(start + prefix.length))
    }
    val selected = text.substring(start, end)
    // Toggle off, markers included in the selection (e.g. "**bold**").
    if (selected.length > prefix.length + suffix.length &&
        selected.startsWith(prefix) && selected.endsWith(suffix)
    ) {
        val inner = selected.substring(prefix.length, selected.length - suffix.length)
        return copy(
            text = text.replaceRange(start, end, inner),
            selection = TextRange(start, start + inner.length)
        )
    }
    // Toggle off, markers immediately outside the selection.
    val hasPrefix = start >= prefix.length &&
        text.substring(start - prefix.length, start) == prefix
    val hasSuffix = end + suffix.length <= text.length &&
        text.substring(end, end + suffix.length) == suffix
    if (hasPrefix && hasSuffix) {
        val updated = text
            .removeRange(end, end + suffix.length)
            .removeRange(start - prefix.length, start)
        return copy(
            text = updated,
            selection = TextRange(start - prefix.length, end - prefix.length)
        )
    }
    val updated = text.replaceRange(start, end, "$prefix$selected$suffix")
    val selStart = start + prefix.length
    return copy(text = updated, selection = TextRange(selStart, selStart + selected.length))
}

private fun TextFieldValue.wrapLink(placeholder: String, url: String): TextFieldValue {
    val selected = text.substring(selection.min, selection.max)
    val label = selected.ifEmpty { placeholder }
    val markup = "[$label]($url)"
    val updated = text.replaceRange(selection.min, selection.max, markup)
    val urlStart = selection.min + label.length + 3
    return copy(text = updated, selection = TextRange(urlStart, urlStart + url.length))
}

/** Marks the whole line, so the caret can sit anywhere within it. */
private fun TextFieldValue.prefixLine(prefix: String): TextFieldValue {
    val lineStart = text.lastIndexOf('\n', (selection.min - 1).coerceAtLeast(0))
        .let { if (it < 0) 0 else it + 1 }
    if (text.startsWith(prefix, lineStart)) {
        val updated = text.removeRange(lineStart, lineStart + prefix.length)
        return copy(
            text = updated,
            selection = TextRange((selection.min - prefix.length).coerceAtLeast(lineStart))
        )
    }
    val updated = text.replaceRange(lineStart, lineStart, prefix)
    return copy(text = updated, selection = TextRange(selection.min + prefix.length))
}
