package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Jump controls for long lists. vc235 item 16: one tap reaches the TRUE
 * first/last item, paged or not. In a paged list the loaded count is only
 * the last loaded page, so the down arrow keeps scrolling to the new last
 * item as pages land until pagination ends (or the count stops growing),
 * showing a spinner in the pill while it works. Callers with paging pass
 * [totalItemCount]/[endOfPaginationReached] from their LazyPagingItems;
 * plain lists keep the old single-scroll behaviour.
 */
@Composable
fun DesktopScrollEdgeControls(
    state: LazyListState,
    modifier: Modifier = Modifier,
    totalItemCount: () -> Int = { state.layoutInfo.totalItemsCount },
    endOfPaginationReached: () -> Boolean = { true }
) {
    val scope = rememberCoroutineScope()
    var jumping by remember { mutableStateOf(false) }
    ScrollEdgeControlRow(
        modifier = modifier,
        jumping = jumping,
        onTop = {
            scope.launch {
                if (totalItemCount() > 0) state.scrollToItem(0)
            }
        },
        onBottom = {
            if (!jumping) scope.launch {
                jumping = true
                try {
                    jumpToTrueEnd(
                        totalItemCount = totalItemCount,
                        endOfPaginationReached = endOfPaginationReached,
                        scrollToItem = { state.scrollToItem(it) }
                    )
                } finally {
                    jumping = false
                }
            }
        }
    )
}

@Composable
fun DesktopScrollEdgeControls(
    state: LazyGridState,
    modifier: Modifier = Modifier,
    totalItemCount: () -> Int = { state.layoutInfo.totalItemsCount },
    endOfPaginationReached: () -> Boolean = { true }
) {
    val scope = rememberCoroutineScope()
    var jumping by remember { mutableStateOf(false) }
    ScrollEdgeControlRow(
        modifier = modifier,
        jumping = jumping,
        onTop = {
            scope.launch {
                if (totalItemCount() > 0) state.scrollToItem(0)
            }
        },
        onBottom = {
            if (!jumping) scope.launch {
                jumping = true
                try {
                    jumpToTrueEnd(
                        totalItemCount = totalItemCount,
                        endOfPaginationReached = endOfPaginationReached,
                        scrollToItem = { state.scrollToItem(it) }
                    )
                } finally {
                    jumping = false
                }
            }
        }
    )
}

@Composable
fun DesktopScrollEdgeControls(
    state: ScrollState,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    ScrollEdgeControlRow(
        modifier = modifier,
        jumping = false,
        onTop = { scope.launch { state.animateScrollTo(0) } },
        onBottom = { scope.launch { state.animateScrollTo(state.maxValue) } }
    )
}

/**
 * Scroll to the last loaded item, wait for the next page, repeat until
 * pagination ends. Stops when the count stops growing (a stalled page must
 * not spin forever) and is capped so a pathological list cannot loop.
 * Returns the final index landed on, or -1 for an empty list. Pure enough
 * to unit-test with fakes via [waitForPage].
 */
internal suspend fun jumpToTrueEnd(
    totalItemCount: () -> Int,
    endOfPaginationReached: () -> Boolean,
    scrollToItem: suspend (Int) -> Unit,
    waitForPage: suspend () -> Unit = { delay(JUMP_PAGE_WAIT_MS) }
): Int {
    var lastCount = totalItemCount()
    if (lastCount <= 0) return -1
    scrollToItem(lastCount - 1)
    var rounds = 0
    while (!endOfPaginationReached() && rounds < JUMP_MAX_ROUNDS) {
        rounds++
        waitForPage()
        val count = totalItemCount()
        if (count <= lastCount) {
            // One more wait: a slow page is not a finished list.
            waitForPage()
            val recount = totalItemCount()
            if (recount <= lastCount) break
            lastCount = recount
        } else {
            lastCount = count
        }
        scrollToItem(lastCount - 1)
    }
    // Final exact landing on the true last item, fully visible.
    scrollToItem(lastCount - 1)
    return lastCount - 1
}

private const val JUMP_PAGE_WAIT_MS = 350L
private const val JUMP_MAX_ROUNDS = 200

@Composable
private fun ScrollEdgeControlRow(
    modifier: Modifier,
    jumping: Boolean,
    onTop: () -> Unit,
    onBottom: () -> Unit
) {
    Row(
        modifier = modifier
            .zIndex(2f)
            .clip(RoundedCornerShape(24.dp))
            // vc189 Note 15: genuinely translucent glass, not a white veil.
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(24.dp)
            ),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onTop) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = "Go to first item",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        if (jumping) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp).padding(end = 4.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        IconButton(onClick = onBottom, enabled = !jumping) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "Go to last item",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
