package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.space

/**
 * vc191 Note 12 — the shared layout for the floating touch selection bars
 * (Files, in-zip preview; the same row shape any future surface must use).
 *
 * Root cause of the text crush this replaces: each bar was a hand-rolled
 * fixed [Row] whose text children either carried `weight(1f)` (the in-zip
 * count text — a weighted Text is measured into whatever slot is left after
 * the buttons, and with no maxLines it soft-wrapped one character per line)
 * or were split into equal weighted slots (the Files actions — a label
 * wider than its slot wrapped/stacked inside it). No text in a selection
 * bar may ever be weight-measured or slot-measured again:
 *
 * - The count text gets its intrinsic width: no weight, single line,
 *   no soft wrap.
 * - Every action gets at least [SELECTION_BAR_ACTION_MIN_WIDTH] and sizes
 *   to its label: single line, no soft wrap.
 * - The row itself scrolls horizontally when the intrinsic widths exceed
 *   the bar (narrow screen, large font scale, long count); when everything
 *   fits, the scroll is a no-op. Space is never taken back by squeezing a
 *   label — the standing no-compacting rule.
 */

/** Minimum width of one icon-over-label selection-bar action. */
val SELECTION_BAR_ACTION_MIN_WIDTH = 64.dp

/**
 * The count text of a selection bar ("3 selected"). Intrinsic width only:
 * never weighted, never wrapping.
 */
@Composable
fun SelectionBarCountText(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(horizontal = space.sm)
    )
}

/**
 * One icon-over-label action of a selection bar (the Files bar's
 * Select all / Download / Trash / More shape). The label is single-line
 * and non-wrapping at its intrinsic width, floored by
 * [SELECTION_BAR_ACTION_MIN_WIDTH] so short labels keep a comfortable
 * tap target.
 */
@Composable
fun SelectionBarAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .widthIn(min = SELECTION_BAR_ACTION_MIN_WIDTH)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = space.xs, vertical = space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(21.dp),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        )
    }
}

/**
 * The bar's row: [countText] at intrinsic width, then [actions] at their
 * intrinsic widths, scrolling horizontally instead of crushing when the
 * total exceeds the available width. Callers place their own text buttons
 * inside [actions]; their labels must be single-line non-wrapping
 * (`maxLines = 1, softWrap = false`) so they too size to content.
 */
@Composable
fun SelectionBarRow(
    countText: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        content = {
            SelectionBarCountText(countText)
            actions()
        }
    )
}
