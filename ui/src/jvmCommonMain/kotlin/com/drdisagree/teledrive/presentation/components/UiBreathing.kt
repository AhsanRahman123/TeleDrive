package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * vc280 Note 86: a surface's filter-bar collapsed state, remembered
 * per surface in the persisted BrowsingState (same codec and warm
 * cache seeding as [rememberRememberedSort]). No stored choice means
 * collapsed — the list gets the screen first. Mirrors
 * `remember { mutableStateOf(true) }` usage:
 * `var filtersCollapsed by rememberFiltersCollapsed("files")`
 */
@Composable
fun rememberFiltersCollapsed(surface: String): MutableState<Boolean> {
    val settingsRepository = koinInject<SettingsRepository>()
    val scope = rememberCoroutineScope()
    val seeded = settingsRepository.cachedBrowsingState
        ?.let { SortMemory.filtersCollapsed(it, surface) }
        ?: true
    val state = remember(surface) {
        object : MutableState<Boolean> {
            private val inner = mutableStateOf(seeded)
            var touched = false
            override var value: Boolean
                get() = inner.value
                set(newValue) {
                    touched = true
                    inner.value = newValue
                    scope.launch {
                        settingsRepository.update { prefs ->
                            prefs.copy(
                                browsingState = SortMemory.putFiltersCollapsed(
                                    prefs.browsingState, surface, newValue
                                )
                            )
                        }
                    }
                }
            override fun component1(): Boolean = value
            override fun component2(): (Boolean) -> Unit = { value = it }

            fun restore(restored: Boolean) {
                if (!touched) inner.value = restored
            }
        }
    }
    LaunchedEffect(surface) {
        val raw = settingsRepository.preferences.firstOrNull()?.browsingState ?: ""
        state.restore(SortMemory.filtersCollapsed(raw, surface))
    }
    return state
}

/**
 * vc280 Note 86: the one slim strip that puts a surface's filters
 * away and brings them back. Collapsed, it still names the active
 * filter ([activeLabel]) so a narrowed list never looks unfiltered.
 * The whole strip is one pill-shaped tap target — pressed feedback
 * follows the pill, never a rectangular box.
 */
@Composable
fun FiltersStrip(
    collapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    activeLabel: String? = null
) {
    Row(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(50.dp))
            .clickable(role = Role.Button) { onToggle() }
            .height(UiBreathing.ChipTouchHeightDp.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (collapsed) "Show filters" else "Hide filters",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
        )
        Icon(
            imageVector = if (collapsed) {
                Icons.Filled.ExpandMore
            } else {
                Icons.Filled.ExpandLess
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        if (collapsed && !activeLabel.isNullOrBlank()) {
            Text(
                text = activeLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Light expand/collapse for a filter bar under [FiltersStrip]. */
@Composable
fun AnimatedFilterBar(
    collapsed: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = !collapsed,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        content()
    }
}

/**
 * vc280 Note 86: slim filter chip — 28 dp visual pill (Material's
 * FilterChip is 32 dp with heavier padding) inside a 40 dp touch
 * height. Selected keeps the check + filled container he knows;
 * pressed feedback is clipped to the pill shape. [label] is plain
 * text so every chip reads the same size; [trailingIcon] is for the
 * few menu-style chips (Type selector).
 */
@Composable
fun SlimFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .height(UiBreathing.ChipTouchHeightDp.dp)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(UiBreathing.ChipVisualHeightDp.dp)
                .clip(RoundedCornerShape(50.dp))
                .background(container)
                .then(
                    if (selected) {
                        Modifier
                    } else {
                        Modifier.border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(50.dp)
                        )
                    }
                )
                .clickable(role = Role.Checkbox) { onClick() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (selected && leadingIcon == null) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(14.dp)
                )
            }
            leadingIcon?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = content,
                maxLines = 1,
                softWrap = false
            )
            trailingIcon?.invoke()
        }
    }
}
