package com.drdisagree.teledrive.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.drdisagree.teledrive.core.files.TextLinkRange
import com.drdisagree.teledrive.core.files.Urls
import com.drdisagree.teledrive.core.files.textLinkRanges

const val URL_TAG = "url"

fun urlsIn(text: String): List<String> = Urls.all(text)

fun soleUrlOf(text: String): String? = Urls.sole(text)

/**
 * vc212: this used to be a `ClickableText`, which does not participate
 * in Compose text selection; it became a Material3 `Text` with
 * `LinkAnnotation.Clickable` annotations inside a `SelectionContainer`.
 *
 * vc214 (item 1): field-proven on Pranto's phone, the LinkAnnotation
 * form still starved selection ON THE LINK SPANS — plain text selects
 * and copies, link text never engages selection (all-link TXT, mixed
 * TXT where only the pink link fails, MD identical). Root cause: the
 * foundation text layer installs its own press-gesture detector for
 * link annotations on the text node, competing with the
 * SelectionContainer's long-press detector on the same pointer stream
 * (see LinkTextPolicy in TextLinks.kt). This is now a [LinkTapText]:
 * links are styled spans only (same colour + underline rendering),
 * tap-to-open rides an observe-only tap observer that never consumes
 * a pointer change, and long-press selection is owned by the
 * SelectionContainer everywhere — plain and link text alike. The
 * ranges and normalized URLs a tap opens come from the pure
 * [textLinkRanges], byte-identical to the vc212 annotation walk.
 */
@Composable
fun LinkedText(
    text: String,
    style: TextStyle,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val links = remember(text) { textLinkRanges(text) }
    val annotated = remember(text, linkColor) {
        annotateLinks(text, links, linkColor)
    }
    LinkTapText(
        text = annotated,
        links = links,
        style = style,
        onOpenUrl = onOpenUrl,
        modifier = modifier
    )
}

private fun annotateLinks(
    text: String,
    links: List<TextLinkRange>,
    linkColor: Color
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (link in links) {
        append(text.substring(cursor, link.start))
        val index = pushStyle(
            SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
        )
        append(text.substring(link.start, link.end))
        pop(index)
        cursor = link.end
    }
    append(text.substring(cursor))
}

fun normalizeUrl(url: String): String = Urls.normalize(url)
