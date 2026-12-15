package com.drdisagree.teledrive.presentation.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import com.drdisagree.teledrive.core.files.TextLinkRange
import com.drdisagree.teledrive.core.files.textLinkUrlAt

/**
 * vc214 (item 1) — a Material3 [Text] whose links are STYLED SPANS
 * ONLY (no `LinkAnnotation`), with tap-to-open provided by an
 * OBSERVE-ONLY tap observer. See TextLinks.kt (LinkTextPolicy) for
 * the root cause: a LinkAnnotation installs the foundation text
 * layer's own press-gesture detector on the text node, which competes
 * with SelectionContainer's long-press selection detector on the same
 * pointer stream — over link spans the link detector starved
 * selection on Pranto's phone, so link text could never be selected
 * or copied.
 *
 * The observer below runs in the Initial pointer pass and NEVER
 * consumes a pointer change, so it cannot starve selection, the
 * surrounding scroll, or pinch: it only REMEMBERS a qualifying tap
 * (single pointer, released before the long-press timeout, never
 * moved beyond touch slop). On release it maps the down position
 * through the text layout to a character offset and resolves it
 * against [links] — the same ranges and normalized URLs the vc212
 * LinkAnnotation.Clickable listener opened. A long-press therefore
 * belongs entirely to the SelectionContainer (handles + Copy /
 * Select-all toolbar), on plain and link text alike.
 */
@Composable
fun LinkTapText(
    text: AnnotatedString,
    links: List<TextLinkRange>,
    style: TextStyle,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified
) {
    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tapModifier = if (links.isEmpty()) {
        Modifier
    } else {
        Modifier.pointerInput(links) {
            awaitPointerEventScope {
                while (true) {
                    val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                    val down = downEvent.changes.firstOrNull { it.changedToDown() }
                        ?: continue
                    val downPosition = down.position
                    val downTime = down.uptimeMillis
                    var cancelled = false
                    var upTime: Long? = null
                    while (upTime == null && !cancelled) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        for (change in event.changes) {
                            if (change.id != down.id) {
                                // A second pointer (pinch) cancels the tap.
                                if (change.changedToDown()) cancelled = true
                                continue
                            }
                            when {
                                change.changedToUp() -> upTime = change.uptimeMillis
                                (change.position - downPosition).getDistance() >
                                    viewConfiguration.touchSlop -> cancelled = true
                            }
                        }
                    }
                    val releasedAt = upTime
                    if (!cancelled && releasedAt != null &&
                        releasedAt - downTime < viewConfiguration.longPressTimeoutMillis
                    ) {
                        val layout = layoutResult
                        if (layout != null) {
                            val offset = layout.getOffsetForPosition(downPosition)
                            textLinkUrlAt(links, offset)?.let(onOpenUrl)
                        }
                    }
                }
            }
        }
    }
    // vc238 item 15: register with the app-owned selection host
    // when one is provided (inert otherwise).
    val (selectableModifier, onSelectableLayout) =
        rememberSelectableTextNode(text.text)
    Text(
        text = text,
        style = style,
        color = color,
        modifier = modifier.then(tapModifier).then(selectableModifier),
        onTextLayout = {
            layoutResult = it
            onSelectableLayout(it)
        }
    )
}
