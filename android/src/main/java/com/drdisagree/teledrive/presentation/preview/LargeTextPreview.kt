package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.presentation.common.scaledBy
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_truncated_download_view
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/**
 * vc209 (1b) — the large-text renderer. Used ONLY when [isLargeText] says
 * the content is large; small text keeps the exact pre-vc209 single-Text
 * path in the callers, untouched.
 *
 * How it removes the vc208 Death-4 ANR (frozen spinner, ~24 s main-thread
 * block on a 1.1 MB log):
 *  - the split into chunks runs on [Dispatchers.Default], never on the
 *    main thread — while it runs, a spinner is shown and, because the
 *    main thread is free, the spinner actually animates;
 *  - the chunks render in a [LazyColumn], so Compose only composes and
 *    measures the chunks around the viewport. The first frame costs one
 *    ~8 K-char chunk's text layout instead of the whole document's, and
 *    scrolling lays out one bounded chunk at a time — no single
 *    main-thread pass is proportional to the document size anymore.
 *
 * Behaviour parity with the small-file path, by construction:
 *  - same body text style, scaled by the SAME shared text scale through
 *    the SAME `.scaledBy(textScale)` application the small path uses, so
 *    the zoom buttons and the pinch settle act identically;
 *  - the caller's pinch modifiers wrap the list exactly as they wrapped
 *    the scrolling column (input, then transform);
 *  - plain text goes through [LinkedText] per chunk, so links stay
 *    tappable (a URL split by a chunk boundary — only possible at the
 *    hard cap inside one >16 K-char line — renders as plain text in the
 *    affected chunk; every other link works as before);
 *  - markdown goes through [MarkdownText] per chunk, so a markdown
 *    construct spanning a chunk boundary renders as its literal text in
 *    that chunk instead of formatted — accepted for large files, whose
 *    previous behaviour was an ANR, and impossible below the threshold;
 *  - the truncated notice, when set, is the same string in the same
 *    style, as the list's last item.
 *
 * [renderLinks] = false mirrors the in-archive overlay's plain `Text`
 * rendering (no link annotation there today either).
 */
@Composable
fun LargeTextPreview(
    text: String,
    isMarkdown: Boolean,
    truncated: Boolean,
    textScale: Float,
    pinch: TextPinchModifiers,
    contentPadding: PaddingValues,
    onOpenUrl: (String) -> Unit,
    renderLinks: Boolean = true,
    modifier: Modifier = Modifier
) {
    var chunks by remember(text) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(text) {
        chunks = withContext(Dispatchers.Default) { splitLargeText(text) }
    }
    val ready = chunks
    if (ready == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val plainStyle = MaterialTheme.typography.bodySmall
        .copy(fontFamily = FontFamily.Monospace)
        .copy(color = MaterialTheme.colorScheme.onSurface)
        .scaledBy(textScale)
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .then(pinch.input)
            .then(pinch.transform),
        contentPadding = contentPadding
    ) {
        items(ready) { chunk ->
            // vc212 (vc211 Note 3): selection WITHOUT regressing the
            // vc209 ANR fix — each bounded chunk gets its OWN
            // SelectionContainer (DocumentTextSelectionPolicy), so
            // selection state/layout stay per chunk and lazy
            // composition is untouched; there is never one giant
            // selectable Text over the whole document. Honest limit:
            // on this large path the toolbar's Select all covers the
            // chunk the selection started in, not the whole document.
            SelectionContainer {
                when {
                    isMarkdown -> MarkdownText(
                        text = chunk,
                        textScale = textScale,
                        onOpenUrl = onOpenUrl
                    )
                    renderLinks -> LinkedText(
                        text = chunk,
                        style = plainStyle,
                        linkColor = linkColor,
                        onOpenUrl = onOpenUrl
                    )
                    else -> Text(text = chunk, style = plainStyle)
                }
            }
        }
        if (truncated) {
            item {
                Text(
                    text = stringResource(Res.string.preview_truncated_download_view),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
