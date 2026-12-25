package com.drdisagree.teledrive.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextLayoutResult

/**
 * vc238 item 15 — registration seam for the app-owned TXT/MD
 * selection (the PDF vc227 single-owner pattern, ported).
 *
 * vc237 left selection to the framework SelectionContainer inside
 * the zoom transform: handles ballooned with zoom, the floating
 * ActionMode toolbar was stale, header-overlapping and polluted by
 * framework-injected items (Read aloud / Open in app flicker), a tap
 * on empty space inside the giant TXT node never cleared, MD copy
 * joined nodes with injected newlines and included the truncated
 * notice.
 *
 * Now every rendered text node registers itself with the host
 * (DocZoomSurface for small documents, LargeTextPreview for large)
 * through [LocalSelectableTextHost]: its plain [text], the exact
 * [separatorBefore] that precedes it in a copy, its live layout and
 * its coordinates. The host owns the selection range, highlight,
 * constant-size handles, toolbar pill and magnifier — all in screen
 * space, outside the transform. With no host provided (update
 * dialog, desktop), registration is a no-op and rendering is
 * byte-identical to before.
 */
class SelectableTextNode(
    val id: Long,
    val text: String,
    val separatorBefore: String,
    // vc265 document Find: which large-text chunk this node belongs
    // to (null on the small-document route), so a find match can be
    // mapped to the composed nodes of its chunk for highlighting.
    val tag: Any? = null
) {
    var layout: TextLayoutResult? = null
    var coordinates: LayoutCoordinates? = null

    /** Last root position, to spot scroll/pan movement. */
    var lastRootPosition: Offset? = null
}

interface SelectableTextHost {
    fun register(node: SelectableTextNode)
    fun unregister(node: SelectableTextNode)
    fun layoutChanged(node: SelectableTextNode)
}

val LocalSelectableTextHost = compositionLocalOf<SelectableTextHost?> { null }

/**
 * The exact separator preceding the next registered node in a copy:
 * "" for a single-node TXT and for large-text chunks (concatenation
 * is the document), "\n" between Markdown lines, "\n\n" after a
 * blank line. Set by the rendering parent; default "\n".
 */
val LocalSelectableSeparator = compositionLocalOf { "\n" }

/** vc265: the large-text chunk index for nodes composed inside. */
val LocalSelectableNodeTag = compositionLocalOf<Any?> { null }

private var nextSelectableNodeId = 1L

/**
 * Registers the calling text node with the selection host, if any.
 * Returns the modifier to apply to the Text (position tracking) and
 * the onTextLayout callback to forward. Both are inert without a
 * host.
 */
@Composable
fun rememberSelectableTextNode(
    text: String
): Pair<Modifier, (TextLayoutResult) -> Unit> {
    val host = LocalSelectableTextHost.current
    val separator = LocalSelectableSeparator.current
    val tag = LocalSelectableNodeTag.current
    val node = remember(text, separator, host, tag) {
        if (host == null) {
            null
        } else {
            SelectableTextNode(nextSelectableNodeId++, text, separator, tag)
        }
    }
    DisposableEffect(node, host) {
        if (node != null && host != null) {
            host.register(node)
            onDispose { host.unregister(node) }
        } else {
            onDispose { }
        }
    }
    if (node == null || host == null) {
        return Modifier to {}
    }
    val modifier = Modifier.onGloballyPositioned { coordinates ->
        node.coordinates = coordinates
        // Movement (large-text scroll, document pan) must redraw the
        // screen-space overlay or highlight/handles/pill stay behind
        // while the text moves under them: coordinates are not
        // snapshot state, so the host version is the invalidation.
        val position = coordinates.positionInRoot()
        if (node.lastRootPosition != position) {
            node.lastRootPosition = position
            host.layoutChanged(node)
        }
    }
    val onLayout: (TextLayoutResult) -> Unit = { layout ->
        if (node.layout !== layout) {
            node.layout = layout
            host.layoutChanged(node)
        }
    }
    return modifier to onLayout
}

/** Provides [separator] for the selectable nodes composed inside. */
@Composable
fun SelectableSeparator(separator: String, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSelectableSeparator provides separator,
        content = content
    )
}
