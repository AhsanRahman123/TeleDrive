package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.media.LyricsCandidateOption
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar

/**
 * vc258: the ONE lyrics-source entry + picker, shared by the stock
 * lyrics sheet and every alternate look (Classic / Expressive /
 * Immersive / Arc) so the behaviour cannot drift between surfaces.
 *
 * The entry row is ALWAYS visible in the lyrics view — embedded,
 * online, cached, none, loading, unavailable — because vc257 only
 * showed a small tappable label for online lyrics and nothing at all
 * for embedded junk (the SHEESH bug). Tapping it opens the picker:
 * From file, Wrong lyrics, Search again, Undo, editable title/artist
 * manual search, per-source candidate lists, and an honest message
 * when every online source is disabled in Settings.
 */

/** vc270: player text-field colours from the sheet's own content
 * colours — theme defaults rendered dark-on-dark inside alt-style
 * dark sheets (invisible Title/Artist text). Text, label, hint,
 * border and cursor all follow the surface they sit on. */
@Composable
internal fun playerTextFieldColors(
    contentColor: Color,
    secondaryColor: Color
) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = contentColor,
    unfocusedTextColor = contentColor,
    disabledTextColor = secondaryColor,
    cursorColor = contentColor,
    focusedLabelColor = secondaryColor,
    unfocusedLabelColor = secondaryColor,
    focusedPlaceholderColor = secondaryColor,
    unfocusedPlaceholderColor = secondaryColor,
    focusedBorderColor = secondaryColor,
    unfocusedBorderColor = secondaryColor.copy(alpha = 0.6f)
)

internal const val LYRICS_SOURCE_ENTRY_TAG = "lyrics-source-entry"
internal const val LYRICS_SOURCE_PICKER_TAG = "lyrics-source-picker"

@Composable
internal fun LyricsSourceEntryRow(
    picker: LyricsPickerUiState,
    contentColor: Color,
    secondaryColor: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .testTag(LYRICS_SOURCE_ENTRY_TAG),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // vc273 point 18c: full, untruncated labels — the row
            // wraps instead of ellipsising beside the Aa control,
            // and the sync kind (Word/Line/Plain) rides with the
            // source on the playing lyrics.
            Text(
                text = "Lyrics source \u00b7 Wrong lyrics?",
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 2
            )
            Text(
                text = picker.syncKindLabel?.let { kind ->
                    "${picker.originLabel} \u00b7 $kind"
                } ?: picker.originLabel,
                style = MaterialTheme.typography.labelMedium,
                color = secondaryColor,
                maxLines = 2
            )
        }
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = "Change lyrics source",
            tint = secondaryColor
        )
    }
}

/**
 * vc273 point 18a: loading with stage words and a spinner — never
 * a silent empty (purple) screen. Shared by every lyrics surface.
 */
@Composable
internal fun LyricsLoadingMessage(
    stageLabel: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("lyrics-loading"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.CircularProgressIndicator(
            color = contentColor,
            strokeWidth = 2.dp,
            modifier = Modifier.size(22.dp).padding(end = 12.dp)
        )
        Column {
            Text(
                text = "Loading lyrics",
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor
            )
            Text(
                text = stageLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
internal fun LyricsSourcePicker(
    picker: LyricsPickerUiState,
    actions: LyricsPickerActions,
    contentColor: Color,
    secondaryColor: Color,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** vc265: per-song timing offset (positive = lyrics earlier),
     * shown and stepped at the bottom of the picker. */
    timingOffsetMs: Long = 0L,
    onTimingOffsetChange: ((Long) -> Unit)? = null
) {
    var track by remember(picker.queryTrack, picker.queryArtist) {
        mutableStateOf(picker.queryTrack)
    }
    var artist by remember(picker.queryTrack, picker.queryArtist) {
        mutableStateOf(picker.queryArtist)
    }
    val listState = rememberLazyListState()
    Box(modifier = modifier.testTag(LYRICS_SOURCE_PICKER_TAG)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "picker-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Lyrics source",
                            style = MaterialTheme.typography.titleMedium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Now: ${picker.originLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = onClose) { Text("Back") }
                }
            }
            // vc265: Automatic — the app picks the best source and
            // says which one is showing; tapping re-runs the automatic
            // search. Playback never stops for a source switch.
            item(key = "picker-row-1") {
                PickerRow(
                    label = "Automatic",
                    detail = "Showing ${picker.originLabel}",
                    contentColor = contentColor,
                    secondaryColor = secondaryColor
                ) {
                    actions.onSearchAgain()
                    onClose()
                }
            }
            if (picker.allSourcesDisabled) {
                item(key = "picker-row-2") {
                    Text(
                        text = "All online lyrics sources are off in Settings. " +
                            "Turn one on in Settings → Playback → Online lyrics " +
                            "sources to search online.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                    )
                }
            }
            if (picker.hasFileLyrics) {
                item(key = "picker-row-3") {
                    PickerRow(
                        label = if (picker.fileLyricsIsCurrent) {
                            "▶  From file"
                        } else {
                            "From file"
                        },
                        detail = "Lyrics inside this file",
                        contentColor = contentColor,
                        secondaryColor = secondaryColor
                    ) {
                        actions.onPickFileLyrics()
                        onClose()
                    }
                }
            }
            if (picker.hasCurrentLyrics) {
                item(key = "picker-row-4") {
                    PickerRow(
                        label = "Wrong lyrics — find another",
                        detail = "Never show these lyrics for this song again",
                        contentColor = contentColor,
                        secondaryColor = secondaryColor
                    ) {
                        actions.onRejectCurrent()
                        onClose()
                    }
                }
                item(key = "picker-row-5") {
                    PickerRow(
                        label = "Search again",
                        detail = "Fresh automatic search for this song",
                        contentColor = contentColor,
                        secondaryColor = secondaryColor
                    ) {
                        actions.onSearchAgain()
                        onClose()
                    }
                }
            }
            if (picker.canUndo) {
                item(key = "picker-row-6") {
                    PickerRow(
                        label = "Undo last change",
                        detail = "Bring back the previous lyrics",
                        contentColor = contentColor,
                        secondaryColor = secondaryColor
                    ) {
                        actions.onUndo()
                        onClose()
                    }
                }
            }
            item(key = "picker-row-7") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Search with a different name",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor
                    )
                    OutlinedTextField(
                        value = track,
                        onValueChange = { track = it },
                        label = { Text("Title") },
                        colors = playerTextFieldColors(contentColor, secondaryColor),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artist") },
                        colors = playerTextFieldColors(contentColor, secondaryColor),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    TextButton(
                        onClick = {
                            actions.onSearchCandidates(null, track, artist)
                        },
                        enabled = !picker.allSourcesDisabled &&
                            track.isNotBlank() && !picker.candidatesLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Search all sources")
                    }
                }
            }
            items(picker.sourceOptions, key = { "source-$it" }) { label ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = track.isNotBlank()) {
                                actions.onSearchCandidates(label, track, artist)
                            }
                            .padding(vertical = 12.dp)
                    )
                    if (picker.candidatesSourceLabel == label &&
                        picker.candidates.isEmpty() &&
                        !picker.candidatesLoading
                    ) {
                        LyricsBadgeChip(
                            badge = LyricsSourceBadge.NOT_FOUND,
                            secondaryColor = secondaryColor
                        )
                    }
                    TextButton(
                        onClick = {
                            actions.onPickSource(label, track, artist)
                            onClose()
                        },
                        enabled = track.isNotBlank()
                    ) {
                        Text("Use")
                    }
                }
            }
            if (picker.candidatesLoading) {
                item(key = "picker-row-8") {
                    Text(
                        text = "Searching…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            } else if (picker.candidatesSourceLabel != null &&
                picker.candidates.isEmpty()
            ) {
                item(key = "picker-row-9") {
                    Text(
                        text = "No candidates found. Edit the title or artist " +
                            "above and search again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
            items(picker.candidates, key = { "candidate-${it.fingerprint}" }) { option ->
                CandidateRow(
                    option = option,
                    contentColor = contentColor,
                    secondaryColor = secondaryColor
                ) {
                    actions.onPickCandidate(option)
                    onClose()
                }
            }
            // Bug-hunt H2: timing offset for THIS song only (the
            // More sheet's stepper is the all-songs one). Positive
            // moves the lyrics earlier against the vocal; same sign
            // convention. Shown only when lyrics are showing —
            // there is nothing to shift otherwise, and a stepper
            // with no song behind it would be a dead control.
            if (onTimingOffsetChange != null && picker.hasCurrentLyrics) {
                item(key = "picker-row-10") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Timing offset (this song)",
                                style = MaterialTheme.typography.bodyLarge,
                                color = contentColor,
                                maxLines = 1
                            )
                            Text(
                                text = "Only this song. Positive shows lyrics earlier",
                                style = MaterialTheme.typography.bodyMedium,
                                color = secondaryColor,
                                maxLines = 1
                            )
                        }
                        TextButton(
                            onClick = {
                                onTimingOffsetChange(
                                    clampLyricsSyncOffsetMs(
                                        timingOffsetMs -
                                            LYRICS_SYNC_OFFSET_STEP_MS
                                    )
                                )
                            }
                        ) { Text("−") }
                        Text(
                            text = lyricsSyncOffsetLabel(timingOffsetMs),
                            style = MaterialTheme.typography.bodyLarge,
                            color = contentColor,
                            maxLines = 1
                        )
                        TextButton(
                            onClick = {
                                onTimingOffsetChange(
                                    clampLyricsSyncOffsetMs(
                                        timingOffsetMs +
                                            LYRICS_SYNC_OFFSET_STEP_MS
                                    )
                                )
                            }
                        ) { Text("+") }
                    }
                }
            }
        }
        // vc258: draggable scrollbar on the picker list too.
        DesktopVerticalScrollbar(
            state = listState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun PickerRow(
    label: String,
    detail: String,
    contentColor: Color,
    secondaryColor: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = secondaryColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CandidateRow(
    option: LyricsCandidateOption,
    contentColor: Color,
    secondaryColor: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 24.dp, vertical = 10.dp)
    ) {
        Text(
            // Bug-hunt H3: unverified identity reads as unknown,
            // never as the file's own name echoed back.
            text = listOf(option.trackName, option.artistName)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
                .ifBlank { "Unknown match" },
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            LyricsBadgeChip(
                badge = lyricsBadge(
                    synced = option.synced,
                    hasWordTimings = option.content.lines.any {
                        !it.words.isNullOrEmpty()
                    },
                    found = true
                ),
                secondaryColor = secondaryColor
            )
            Text(
                text = candidateMeta(option),
                style = MaterialTheme.typography.labelMedium,
                color = secondaryColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        option.previewLines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal fun candidateMeta(option: LyricsCandidateOption): String {
    val parts = mutableListOf(option.sourceLabel)
    option.durationSeconds?.let { seconds ->
        val total = seconds.toInt()
        parts += "%d:%02d".format(total / 60, total % 60)
    }
    parts += if (option.synced) "Synced" else "Plain"
    if (!option.identityVerified) parts += "Source didn't name the song"
    if (option.hadJunk) parts += "Junk lines removed"
    for (reason in option.rejectReasons) {
        parts += when (reason) {
            "title" -> "May be a different song"
            "artist" -> "Different artist"
            "duration" -> "Different length"
            "filler" -> "Mostly filler"
            else -> reason
        }
    }
    return parts.joinToString(" · ")
}


/** vc265: honest capability badge chip (WORD BY WORD / SYNCED /
 * PLAIN TEXT / Not found), derived from the candidate's own timings. */
@Composable
internal fun LyricsBadgeChip(
    badge: LyricsSourceBadge,
    secondaryColor: Color
) {
    Text(
        text = lyricsBadgeLabel(badge),
        style = MaterialTheme.typography.labelSmall,
        color = secondaryColor,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(secondaryColor.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
