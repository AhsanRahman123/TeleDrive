package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_retry
import com.drdisagree.teledrive.resources.loading_elapsed_seconds
import com.drdisagree.teledrive.resources.loading_percent
import com.drdisagree.teledrive.resources.loading_stage_buffering
import com.drdisagree.teledrive.resources.loading_stage_decoding
import com.drdisagree.teledrive.resources.loading_stage_extracting
import com.drdisagree.teledrive.resources.loading_stage_loading_more
import com.drdisagree.teledrive.resources.loading_stage_opening
import com.drdisagree.teledrive.resources.loading_stage_rendering
import com.drdisagree.teledrive.resources.loading_stage_searching
import com.drdisagree.teledrive.resources.loading_stage_working
import com.drdisagree.teledrive.resources.preview_progress_bytes
import com.drdisagree.teledrive.resources.preview_progress_speed
import com.drdisagree.teledrive.resources.preview_stage_copying
import com.drdisagree.teledrive.resources.preview_stage_decrypting
import com.drdisagree.teledrive.resources.preview_stage_fetching
import com.drdisagree.teledrive.resources.preview_stage_queued
import com.drdisagree.teledrive.resources.preview_stage_reading
import com.drdisagree.teledrive.resources.preview_stage_retrying
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * vc240 loading-everywhere: the ONE loading model + component every
 * surface shares (Pranto, 2026-12-16: every place with no loading screen
 * gets one; switching files anywhere must always tell loading).
 *
 * Before this, [LoadingState] was a bare spinner with no payload and
 * each surface invented (or forgot) its own: neighbour pager pages and
 * Trash rendered blank, an archive switch kept showing the old entry
 * (its loading flag was set but never rendered), image decode and the
 * HTML host were blank, Expressive/Immersive had no buffering sign,
 * the stock spinner hid with the chrome, mini/floating showed no
 * state, thumbnails were blank tiles, and paging-append / search
 * debounce said nothing. All of those now render this component (or
 * its inline/buffering forms) from this one state shape.
 *
 * Rules baked in here, so no call site can break them:
 * - plain stage words, always (never a bare unexplained spinner);
 * - the file/entry name when there is one, so a switch acknowledges
 *   WHAT is loading, not just that something is;
 * - a percent ONLY with a true total in a byte-moving stage, never
 *   pinned at 100 while bytes remain, never an invented denominator;
 * - anti-flash: 120 ms show delay + 300 ms minimum visible, EXCEPT a
 *   switch acknowledgement, which is immediate (name + spinner the
 *   moment he swipes/taps — he must see the app heard him);
 * - back is never trapped: this component installs no back handler,
 *   and hosts compose their header/back above [FileLoadingOverlay];
 * - themes come from MaterialTheme only; landscape-short heights get
 *   the compact form; reduced motion gets a still sign, not a spin.
 */
enum class LoadingStage {
    OPENING, QUEUED, FETCHING, RETRYING, COPYING, DECRYPTING, READING,
    EXTRACTING, DECODING, RENDERING, BUFFERING, SEARCHING, LOADING_MORE, WORKING
}

/** Plain words for every stage; exhaustive, so a new stage cannot ship wordless. */
fun loadingStageLabelRes(stage: LoadingStage): StringResource = when (stage) {
    LoadingStage.OPENING -> Res.string.loading_stage_opening
    LoadingStage.QUEUED -> Res.string.preview_stage_queued
    LoadingStage.FETCHING -> Res.string.preview_stage_fetching
    LoadingStage.RETRYING -> Res.string.preview_stage_retrying
    LoadingStage.COPYING -> Res.string.preview_stage_copying
    LoadingStage.DECRYPTING -> Res.string.preview_stage_decrypting
    LoadingStage.READING -> Res.string.preview_stage_reading
    LoadingStage.EXTRACTING -> Res.string.loading_stage_extracting
    LoadingStage.DECODING -> Res.string.loading_stage_decoding
    LoadingStage.RENDERING -> Res.string.loading_stage_rendering
    LoadingStage.BUFFERING -> Res.string.loading_stage_buffering
    LoadingStage.SEARCHING -> Res.string.loading_stage_searching
    LoadingStage.LOADING_MORE -> Res.string.loading_stage_loading_more
    LoadingStage.WORKING -> Res.string.loading_stage_working
}

/**
 * The shared loading state. [transferredBytes]/[totalBytes] are shown
 * only when both are real; [speedBytesPerSec] only once bytes truly
 * move; [elapsedMs] only when the caller truly measures it.
 * [cancellable]/[retryable] show their buttons only when the host
 * also passes the matching action — never a dead button.
 */
data class FileLoadingState(
    val stage: LoadingStage,
    val name: String? = null,
    val transferredBytes: Long? = null,
    val totalBytes: Long? = null,
    val speedBytesPerSec: Long? = null,
    val elapsedMs: Long? = null,
    val cancellable: Boolean = false,
    val retryable: Boolean = false
) {
    /** True-total percent, or null. 100 only when every byte has landed. */
    fun percentOrNull(): Int? {
        val total = totalBytes ?: return null
        val done = transferredBytes ?: return null
        if (total <= 0L) return null
        if (stage != LoadingStage.FETCHING && stage != LoadingStage.RETRYING) return null
        if (done >= total) return 100
        if (done <= 0L) return 0
        return ((done * 100L) / total).toInt().coerceIn(0, 99)
    }

    fun fractionOrNull(): Float? = percentOrNull()?.let { it / 100f }
}

/** Anti-flash timings (vc240 spec). */
const val LOADING_SHOW_DELAY_MS: Long = 120L
const val LOADING_MIN_VISIBLE_MS: Long = 300L

/**
 * Pure anti-flash rule, pinned by FileLoadingTest: hidden inside the
 * show delay (unless [immediate], a switch acknowledgement), never
 * flashes for a load that finishes inside the delay, and once shown
 * stays at least [LOADING_MIN_VISIBLE_MS].
 */
fun loadingVisibleAt(
    startedAtMs: Long,
    nowMs: Long,
    doneAtMs: Long?,
    immediate: Boolean
): Boolean {
    val shownFrom = if (immediate) startedAtMs else startedAtMs + LOADING_SHOW_DELAY_MS
    if (doneAtMs != null && doneAtMs < shownFrom) return false
    if (nowMs < shownFrom) return false
    if (doneAtMs == null) return true
    return nowMs < maxOf(doneAtMs, shownFrom + LOADING_MIN_VISIBLE_MS)
}

/**
 * Compose form of [loadingVisibleAt] for overlay hosts that stay
 * mounted across the load. [key] restarts the clock for a new switch
 * target, so switching A->B->C acknowledges each name in turn.
 */
@Composable
fun rememberLoadingVisible(
    loading: Boolean,
    immediate: Boolean = false,
    key: Any? = Unit,
    showDelayMs: Long = LOADING_SHOW_DELAY_MS
): Boolean {
    var visible by remember(key) { mutableStateOf(false) }
    var shownAtMs by remember(key) { mutableLongStateOf(-1L) }
    LaunchedEffect(loading, immediate, key, showDelayMs) {
        if (loading) {
            if (!visible) {
                if (!immediate) delay(showDelayMs)
                visible = true
                shownAtMs = System.currentTimeMillis()
            }
        } else if (visible) {
            val remain = LOADING_MIN_VISIBLE_MS - (System.currentTimeMillis() - shownAtMs)
            if (remain > 0) delay(remain)
            visible = false
            shownAtMs = -1L
        }
    }
    return visible
}

/** True when the user asked the system for reduced motion (host-provided). */
val LocalReducedMotion = compositionLocalOf { false }

// ---- vc240 gap predicates: one rule per audit gap, used by the hosts ----

/** Neighbour pager page: its own name + spinner, never a blank slide. */
fun neighbourPageShowsLoading(isSettledPage: Boolean): Boolean = !isSettledPage

/** Archive switch: incoming entry acknowledged over (or instead of) the old. */
fun archiveSwitchShowsLoading(loading: Boolean, hasCurrentPreview: Boolean): Boolean = loading

/** Image decode: loading until the picture lands or honestly fails. */
fun imageDecodeShowsLoading(decoded: Boolean, failed: Boolean): Boolean = !decoded && !failed

/** HTML host overlay (viewer internals frozen): until the page finishes. */
fun htmlHostShowsLoading(pageFinished: Boolean): Boolean = !pageFinished

/** Trash first load: a loading screen, not a blank grid or a false empty. */
fun trashShowsLoading(loading: Boolean, itemCount: Int): Boolean = loading && itemCount == 0

/**
 * Player buffering, initial included: before first READY the player IS
 * loading, even if no STATE_BUFFERING transition was ever delivered
 * (the alt-audio miss). An error replaces buffering with its surface.
 */
fun playerShowsBuffering(playbackBuffering: Boolean, ready: Boolean, error: String?): Boolean =
    error == null && (playbackBuffering || !ready)

/** Stock buffering sign must not hide with the chrome. */
fun stockBufferingVisible(buffering: Boolean, chromeVisible: Boolean): Boolean = buffering

/** Mini/floating: buffering spinner, or the error words when it failed. */
fun miniShowsLoading(buffering: Boolean, error: String?): Boolean = buffering || error != null

/** Thumbnail slot: type placeholder until the real thumbnail lands. */
fun thumbnailShowsPlaceholder(loaded: Boolean, failed: Boolean): Boolean = !loaded

/**
 * vc244: thumbnail slot loading sign. Shown only while a fetch is
 * truly running (a copy exists, nothing landed, not failed) — a
 * failed tile keeps its placeholder with no spinner, so loading and
 * failed never look the same.
 */
fun thumbnailShowsLoadingIndicator(
    loaded: Boolean,
    failed: Boolean,
    hasCopy: Boolean
): Boolean = hasCopy && !loaded && !failed

/** Paging append: the list says it is loading more at its end. */
fun pagingAppendShowsLoading(appendLoading: Boolean, itemCount: Int): Boolean = appendLoading

/**
 * Search: typing already tells loading (the debounce window included);
 * a blank query with no filters is not a search and says nothing.
 */
fun searchShowsLoading(
    query: String,
    filtersActive: Boolean,
    searching: Boolean,
    debouncePending: Boolean
): Boolean {
    if (query.isBlank() && !filtersActive) return false
    return searching || debouncePending
}

/**
 * The full loading screen: name, plain stage, honest progress, and
 * Cancel/Retry only when they truly work. Fits portrait and
 * landscape-short heights (compact + scrollable), every theme via
 * MaterialTheme, still sign under reduced motion.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileLoading(
    state: FileLoadingState,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    reducedMotion: Boolean = LocalReducedMotion.current
) {
    val stageText = stringResource(loadingStageLabelRes(state.stage))
    val percent = state.percentOrNull()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxHeight < 360.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = if (compact) 16.dp else 32.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = listOfNotNull(state.name, stageText).joinToString(". ")
                }
                .testTag("file-loading"),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                state.name?.takeIf { it.isNotBlank() }?.let { name ->
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(if (compact) space.sm else space.md))
                }
                if (reducedMotion) {
                    // Still sign: no spin, no wave. Determinate ring only
                    // with a true percent; otherwise the hourglass + words.
                    if (percent != null) {
                        CircularProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.size(if (compact) 40.dp else 56.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.HourglassEmpty,
                            contentDescription = null,
                            modifier = Modifier.size(if (compact) 32.dp else 44.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    LoadingIndicator(modifier = Modifier.size(if (compact) 40.dp else 56.dp))
                }
                Spacer(Modifier.height(if (compact) space.sm else space.md))
                Text(
                    text = stageText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center
                )
                if (percent != null && state.transferredBytes != null && state.totalBytes != null) {
                    Spacer(Modifier.height(space.md))
                    if (reducedMotion) {
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearWavyProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(space.sm))
                    Text(
                        text = stringResource(Res.string.loading_percent, percent) +
                            " · " + stringResource(
                                Res.string.preview_progress_bytes,
                                Formatters.bytes(state.transferredBytes),
                                Formatters.bytes(state.totalBytes)
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center
                    )
                } else if (state.transferredBytes != null && (state.totalBytes ?: 0L) > 0L) {
                    // Bytes known but stage not byte-moving (queued/copying/
                    // reading): true counts, no percent, indeterminate bar.
                    Spacer(Modifier.height(space.md))
                    if (reducedMotion) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(space.sm))
                    Text(
                        text = stringResource(
                            Res.string.preview_progress_bytes,
                            Formatters.bytes(state.transferredBytes),
                            Formatters.bytes(state.totalBytes ?: 0L)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center
                    )
                }
                val speed = state.speedBytesPerSec
                val elapsed = state.elapsedMs
                if (speed != null && speed > 0L) {
                    Spacer(Modifier.height(space.xs))
                    Text(
                        text = stringResource(
                            Res.string.preview_progress_speed,
                            Formatters.bytes(speed),
                            ((elapsed ?: 0L) / 1000L).toString()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                } else if (elapsed != null && elapsed >= 1000L) {
                    Spacer(Modifier.height(space.xs))
                    Text(
                        text = stringResource(Res.string.loading_elapsed_seconds, (elapsed / 1000L).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                }
                val showCancel = state.cancellable && onCancel != null
                val showRetry = state.retryable && onRetry != null
                if (showCancel || showRetry) {
                    Spacer(Modifier.height(space.lg))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(space.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showCancel) {
                            OutlinedButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(Res.string.common_cancel))
                            }
                        }
                        if (showRetry) {
                            Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(Res.string.common_retry))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Loading over existing content (archive switch over the old entry,
 * HTML host over the blank WebView): a scrim makes clear the old
 * content is not the current file. Consumes content taps so the old
 * file cannot be acted on mid-switch; the host composes its header /
 * back / side arrows AFTER this overlay, so back stays reachable,
 * and system back is never intercepted here.
 */
@Composable
fun FileLoadingOverlay(
    state: FileLoadingState,
    modifier: Modifier = Modifier,
    scrim: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
    onCancel: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { }
            .testTag("file-loading-overlay")
    ) {
        FileLoading(state = state, onCancel = onCancel, onRetry = onRetry)
    }
}

/** Small inline form: list-end append, search row, mini-player. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InlineLoading(
    stage: LoadingStage,
    modifier: Modifier = Modifier,
    name: String? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    reducedMotion: Boolean = LocalReducedMotion.current
) {
    Row(
        modifier = modifier
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = name ?: ""
            }
            .testTag("inline-loading"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.sm)
    ) {
        if (reducedMotion) {
            Icon(
                imageVector = Icons.Filled.HourglassEmpty,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        } else {
            LoadingIndicator(modifier = Modifier.size(22.dp))
        }
        Text(
            text = name?.takeIf { it.isNotBlank() }
                ?: stringResource(loadingStageLabelRes(stage)),
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Centred buffering pill over a player stage. Never consumes taps:
 * tap-to-show-chrome and gestures keep working under it, and it shows
 * whether or not the chrome is visible.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BufferingPill(
    modifier: Modifier = Modifier,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    reducedMotion: Boolean = LocalReducedMotion.current
) {
    Row(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                RoundedCornerShape(50)
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("buffering-pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(space.sm)
    ) {
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 260.dp)
            )
            if (onRetry != null) {
                Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.common_retry))
                }
            }
        } else {
            if (reducedMotion) {
                Icon(
                    imageVector = Icons.Filled.HourglassEmpty,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            } else {
                LoadingIndicator(modifier = Modifier.size(26.dp))
            }
            Text(
                text = stringResource(Res.string.loading_stage_buffering),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** List-end paging-append footer: "Loading more…" centred, full width. */
@Composable
fun PagingAppendLoading(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        InlineLoading(stage = LoadingStage.LOADING_MORE)
    }
}
