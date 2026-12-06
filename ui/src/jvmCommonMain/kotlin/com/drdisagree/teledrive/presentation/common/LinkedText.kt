package com.drdisagree.teledrive.presentation.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import com.drdisagree.teledrive.core.files.Urls

private val URL_PATTERN = Urls.PATTERN

const val URL_TAG = "url"

fun urlsIn(text: String): List<String> = Urls.all(text)

fun soleUrlOf(text: String): String? = Urls.sole(text)

/**
 * vc212: this used to be a `ClickableText`. `ClickableText` does NOT
 * participate in Compose text selection — inside a `SelectionContainer`
 * it stays unselectable, which is exactly the vc211 field defect (TXT
 * had no selection at all). It is now a plain Material3 [Text] whose
 * URLs are [LinkAnnotation.Clickable] annotations: a tap still opens
 * the link (the annotation's listener), while a long-press starts the
 * standard selection (handles + Copy / Select-all toolbar) when an
 * ancestor `SelectionContainer` provides it. Rendering (spans, colours,
 * underline) is unchanged.
 */
@Composable
fun LinkedText(
    text: String,
    style: TextStyle,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val annotated = remember(text, linkColor, onOpenUrl) {
        annotateLinks(text, linkColor, onOpenUrl)
    }
    Text(
        text = annotated,
        style = style,
        modifier = modifier
    )
}

private fun annotateLinks(
    text: String,
    linkColor: Color,
    onOpenUrl: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    URL_PATTERN.findAll(text).forEach { match ->
        append(text.substring(cursor, match.range.first))
        val url = match.value.trimEnd('.', ',', ';', ':')
        val normalized = normalizeUrl(url)
        withLink(
            LinkAnnotation.Clickable(
                tag = normalized,
                styles = TextLinkStyles(
                    style = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    )
                ),
                linkInteractionListener = { onOpenUrl(normalized) }
            )
        ) {
            append(url)
        }
        cursor = match.range.first + url.length
    }
    append(text.substring(cursor))
}

fun normalizeUrl(url: String): String = Urls.normalize(url)
