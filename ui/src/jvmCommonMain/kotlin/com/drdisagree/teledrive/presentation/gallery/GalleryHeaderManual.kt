package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * vc233 — Gallery header, manual control only. vc232 hid the header stack
 * (tabs, search, filter chips, Advanced filters panel) on scroll down and
 * brought it back on scroll up; the user rejected that: scrolling up
 * recreated the space problem. Now HE puts the header away with one tap on
 * the labelled strip under it, and it stays away until he taps the strip
 * again. This state deliberately has no scroll input at all — scrolling
 * the grid either direction, reaching the top, or switching Gallery tabs
 * cannot move the header; only [toggle] / [updateCollapsed] can.
 *
 * The header stays composed at all times — only its reported height and
 * placement animate — so filter choices, the advanced panel's expanded
 * state and text-field contents survive collapse/expand untouched.
 */
class GalleryHeaderManualState(
    initialCollapsed: Boolean = false,
    private val onCollapsedChange: (Boolean) -> Unit = {}
) {
    var collapsed by mutableStateOf(initialCollapsed)
        private set

    fun updateCollapsed(value: Boolean) {
        if (collapsed == value) return
        collapsed = value
        onCollapsedChange(value)
    }

    fun toggle() = updateCollapsed(!collapsed)
}

/**
 * The collapsible Gallery header: [content] (the tabs/search/chips/panel
 * stack) slides up out of its own space as one stack when [collapsed] —
 * measured at full height, reported height = full × fraction, placed
 * shifted up by exactly the hidden part and clipped, so the grid below
 * grows smoothly in the same frames with no jump and no cut-off first row
 * on return. At fraction 0 the stack leaves the semantics tree (invisible
 * controls are not announced or tappable) while staying composed, so its
 * state is preserved.
 *
 * Under the stack sits the control strip, always visible: expanded it
 * reads "Hide filters and search"; collapsed it is the only part of the
 * header left and reads "Show filters and search". While collapsed with a
 * search/filter actively narrowing the results ([hasActiveFilters]) the
 * strip also shows a filled dot and "Filters on", so a narrowed grid is
 * never mistaken for the whole library.
 *
 * [collapsed] is null only while the persisted choice is still loading;
 * the first known value is applied without animation, so returning to a
 * collapsed Gallery does not replay the slide. Every later change — which
 * can only come from tapping the strip — animates.
 */
@Composable
fun GalleryCollapsibleHeader(
    collapsed: Boolean?,
    onToggle: () -> Unit,
    hasActiveFilters: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isCollapsed = collapsed == true
    val fraction = remember { Animatable(1f) }
    var appliedInitialValue by remember { mutableStateOf(false) }
    LaunchedEffect(collapsed) {
        val value = collapsed ?: return@LaunchedEffect
        val target = if (value) 0f else 1f
        if (!appliedInitialValue) {
            appliedInitialValue = true
            fraction.snapTo(target)
        } else {
            fraction.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = HEADER_SLIDE_DURATION_MS,
                    easing = FastOutSlowInEasing
                )
            )
        }
    }
    Column(modifier = modifier) {
        val slideModifier = Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val reportedHeight = (placeable.height * fraction.value).roundToInt()
                    .coerceIn(0, placeable.height)
                layout(placeable.width, reportedHeight) {
                    placeable.placeRelative(0, -(placeable.height - reportedHeight))
                }
            }
            .then(
                if (fraction.value <= 0f) Modifier.clearAndSetSemantics { } else Modifier
            )
        Box(modifier = Modifier.fillMaxWidth().then(slideModifier)) {
            content()
        }
        GalleryHeaderControlStrip(
            collapsed = isCollapsed,
            hasActiveFilters = hasActiveFilters,
            onToggle = onToggle
        )
    }
}

@Composable
private fun GalleryHeaderControlStrip(
    collapsed: Boolean,
    hasActiveFilters: Boolean,
    onToggle: () -> Unit
) {
    val label = if (collapsed) "Show filters and search" else "Hide filters and search"
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HEADER_STRIP_HEIGHT)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = label }
                .testTag(GALLERY_HEADER_STRIP_TAG)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (collapsed && hasActiveFilters) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .testTag(GALLERY_HEADER_FILTERS_ON_TAG)
                )
                Text(
                    text = "Filters on",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 6.dp, end = 10.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (collapsed) {
                    Icons.Filled.KeyboardArrowDown
                } else {
                    Icons.Filled.KeyboardArrowUp
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(20.dp)
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

const val GALLERY_HEADER_STRIP_TAG = "gallery-header-strip"
const val GALLERY_HEADER_FILTERS_ON_TAG = "gallery-header-filters-on"

private val HEADER_STRIP_HEIGHT = 40.dp
private const val HEADER_SLIDE_DURATION_MS = 250
