package com.drdisagree.teledrive.presentation.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Held in saved state: some devices destroy the activity behind the player, which would reset the
 * list to the top.
 */
class ListPosition(private val state: SavedStateHandle) {

    val index: Int get() = state[KEY_INDEX] ?: 0
    val offset: Int get() = state[KEY_OFFSET] ?: 0

    fun remember(index: Int, offset: Int) {
        state[KEY_INDEX] = index
        state[KEY_OFFSET] = offset
    }

    private companion object {
        const val KEY_INDEX = "list-index"
        const val KEY_OFFSET = "list-offset"
    }
}

/**
 * How long the restore waits for the layout to visibly read the restored
 * pair before write-back goes live anyway (vc189 Note 22). The scroll call
 * itself positions the layout, so the pair normally reads back immediately;
 * the timeout only covers a pair the layout cannot reproduce exactly (e.g.
 * an offset past the end of a shorter item), where the position the user
 * actually occupies is still the right thing to write back — write-back
 * must never stay dead for a whole visit.
 */
private const val RESTORE_SETTLE_TIMEOUT_MS = 1_000L

/**
 * The shared vc189 Note 22 restore: [listRestoreDecision] picks the step,
 * the scroll is performed actively for EVERY stored value — (0, 0)
 * included — and [onRemember] write-back stays silent until the restore
 * has visibly settled (the layout reads the restored pair back, or the
 * settle wait expires after a completed scroll). A foreign starting
 * position (e.g. one a lazy state's own saver restored under a different
 * folder's key) can therefore never be cemented into the store.
 */
@Composable
private fun RestorePositionEffect(
    stateKey: Any,
    itemCount: Int,
    endOfPagination: Boolean,
    target: () -> Pair<Int, Int>,
    currentPosition: () -> Pair<Int, Int>,
    scrollToItem: suspend (index: Int, offset: Int) -> Unit,
    onRemember: (index: Int, offset: Int) -> Unit
) {
    var restored by remember { mutableStateOf(false) }
    val rememberCallback = rememberUpdatedState(onRemember)

    LaunchedEffect(stateKey, itemCount, endOfPagination, restored) {
        if (restored || itemCount == 0) return@LaunchedEffect
        val (targetIndex, targetOffset) = target()
        when (val decision = listRestoreDecision(targetIndex, targetOffset, itemCount, endOfPagination)) {
            ListRestoreDecision.Wait -> Unit
            is ListRestoreDecision.ScrollTo -> {
                scrollToItem(decision.index, decision.offset)
                if (decision.completesRestore) {
                    val expected = decision.index to decision.offset
                    withTimeoutOrNull(RESTORE_SETTLE_TIMEOUT_MS) {
                        snapshotFlow { currentPosition() }.first { it == expected }
                    }
                    restored = true
                }
            }
        }
    }

    LaunchedEffect(stateKey) {
        snapshotFlow { currentPosition() }
            .collect { (index, offset) -> if (restored) rememberCallback.value(index, offset) }
    }
}

/**
 * Each new page is another chance to reach a deep position, and scrolling to the end asks Paging
 * for the next one. [endOfPagination] tells the restore that no more pages are coming, so a
 * position saved in a since-shrunken list clamps to the last item and still completes.
 */
@Composable
fun LazyGridState.rememberPosition(
    position: ListPosition,
    itemCount: Int,
    endOfPagination: Boolean = false
) {
    RestorePositionEffect(
        stateKey = this,
        itemCount = itemCount,
        endOfPagination = endOfPagination,
        target = { position.index to position.offset },
        currentPosition = { firstVisibleItemIndex to firstVisibleItemScrollOffset },
        scrollToItem = { index, offset -> scrollToItem(index, offset) },
        onRemember = { index, offset -> position.remember(index, offset) }
    )
}

/**
 * The same patient restore as [rememberPosition], for a position held in an external store
 * instead of saved state — the Files workspace store, keyed by tab and folder, which has to
 * outlive the folder's own navigation destination. [initial] is the stored position read
 * once when the screen appears; [onRemember] receives the position continuously once the
 * restore has settled, exactly as the saved-state version writes back to its [ListPosition].
 */
@Composable
fun LazyGridState.rememberPosition(
    initial: Pair<Int, Int>,
    itemCount: Int,
    onRemember: (index: Int, offset: Int) -> Unit,
    endOfPagination: Boolean = false
) {
    RestorePositionEffect(
        stateKey = this,
        itemCount = itemCount,
        endOfPagination = endOfPagination,
        target = { initial },
        currentPosition = { firstVisibleItemIndex to firstVisibleItemScrollOffset },
        scrollToItem = { index, offset -> scrollToItem(index, offset) },
        onRemember = onRemember
    )
}

/** vc277: the external-store restore for a LazyColumn (see the grid twin). */
@Composable
fun LazyListState.rememberPosition(
    initial: Pair<Int, Int>,
    itemCount: Int,
    onRemember: (index: Int, offset: Int) -> Unit,
    endOfPagination: Boolean = false
) {
    RestorePositionEffect(
        stateKey = this,
        itemCount = itemCount,
        endOfPagination = endOfPagination,
        target = { initial },
        currentPosition = { firstVisibleItemIndex to firstVisibleItemScrollOffset },
        scrollToItem = { index, offset -> scrollToItem(index, offset) },
        onRemember = onRemember
    )
}

@Composable
fun LazyListState.rememberPosition(
    position: ListPosition,
    itemCount: Int,
    endOfPagination: Boolean = false
) {
    RestorePositionEffect(
        stateKey = this,
        itemCount = itemCount,
        endOfPagination = endOfPagination,
        target = { position.index to position.offset },
        currentPosition = { firstVisibleItemIndex to firstVisibleItemScrollOffset },
        scrollToItem = { index, offset -> scrollToItem(index, offset) },
        onRemember = { index, offset -> position.remember(index, offset) }
    )
}
