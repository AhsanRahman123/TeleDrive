package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
            Text(
                text = "Lyrics source · Wrong lyrics?",
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = picker.originLabel,
                style = MaterialTheme.typography.labelMedium,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.ArrowDropDown,
            contentDescription = "Change lyrics source",
            tint = secondaryColor
        )
    }
}

@Composable
internal fun LyricsSourcePicker(
    picker: LyricsPickerUiState,
    actions: LyricsPickerActions,
    contentColor: Color,
    secondaryColor: Color,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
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
            item {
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
            if (picker.allSourcesDisabled) {
                item {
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
                item {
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
                item {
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
                item {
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
                item {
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
            item {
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
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artist") },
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
            items(picker.sourceOptions) { label ->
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
                item {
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
                item {
                    Text(
                        text = "No candidates found. Edit the title or artist " +
                            "above and search again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
            items(picker.candidates) { option ->
                CandidateRow(
                    option = option,
                    contentColor = contentColor,
                    secondaryColor = secondaryColor
                ) {
                    actions.onPickCandidate(option)
                    onClose()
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
            text = listOf(option.trackName, option.artistName)
                .filter { it.isNotBlank() }
                .joinToString(" — "),
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = candidateMeta(option),
            style = MaterialTheme.typography.labelMedium,
            color = secondaryColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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
