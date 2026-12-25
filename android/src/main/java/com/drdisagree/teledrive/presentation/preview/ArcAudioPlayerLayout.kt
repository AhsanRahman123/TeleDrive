package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.domain.model.argbContrastRatio
import kotlin.math.max

/**
 * vc237: Arc's seek geometry (blueprint §1/§2) — a 20 dp round thumb on
 * a 4 dp track. The stock Material3 slider's expressive default (a tall
 * vertical-bar thumb on a thick track with a stop dot) is what Pranto's
 * vc236 screenshots showed; the Arc audio seek never uses it.
 */
internal const val ARC_AUDIO_SEEK_THUMB_DP = 20f
internal const val ARC_AUDIO_SEEK_TRACK_DP = 4f

/** vc237: landscape is simply wider than tall (Arc's two-column form). */
internal fun arcAudioIsLandscape(widthDp: Float, heightDp: Float): Boolean =
    widthDp > heightDp

/**
 * vc237: the landscape cover size for its left-hand half. Arc's
 * landscape reference (1612x720 px at 2x) puts a ~239 dp square cover
 * centred in the left half with breathing room above and below, never
 * stretched to the full height and never dropped: the size is the
 * smaller of the half's width (less 16 dp margins) and its height
 * (less 24 dp of vertical breathing room), floored at zero so a
 * degenerate split-screen pane cannot produce a negative size.
 */
internal fun arcAudioLandscapeCoverDp(availableWidthDp: Float, availableHeightDp: Float): Float =
    minOf(availableWidthDp - 32f, availableHeightDp - 24f).coerceAtLeast(0f)

/**
 * vc237: the Arc audio stage colour, opaque and guaranteed against the
 * chrome ink. The vc235 form composited a translucent artwork tint
 * over the token stage, so a dark player on a light app theme (or the
 * reverse) washed the white/black chrome out over a mid-tone stage —
 * Pranto's dark-theme screenshots sit on a taupe stage where white
 * secondary text is weak. Here the tint is composited over black
 * (light ink) or white (dark ink) instead, with the dark form's
 * channels capped so the stage stays dark whatever the artwork: white
 * ink always reads at well over 4.5:1, black ink likewise on the pale
 * light form. The glass pill keeps its translucent token surface over
 * this stage, so glass still reads as glass.
 */
internal fun arcAudioBackground(content: Color, accent: Color, accentDark: Color): Color =
    if (content.luminance() > 0.5f) {
        // Dark stage: accentDark at 55% over black, channels capped at
        // 0.25 so even a white artwork cannot lift the stage into the
        // mid-tones (the real accentDark is accent x 0.45, so the cap
        // only bites for out-of-contract inputs).
        val maxChannel = max(accentDark.red, max(accentDark.green, accentDark.blue))
        val scale = if (maxChannel > 0f) minOf(0.55f, 0.25f / maxChannel) else 0.55f
        Color(
            red = accentDark.red * scale,
            green = accentDark.green * scale,
            blue = accentDark.blue * scale,
            alpha = 1f
        )
    } else {
        // Light stage: accent at 18% over white — every channel stays
        // at or above 0.82, so black ink always reads.
        Color(
            red = 0.82f + accent.red * 0.18f,
            green = 0.82f + accent.green * 0.18f,
            blue = 0.82f + accent.blue * 0.18f,
            alpha = 1f
        )
    }

/**
 * vc237: Arc's active-state blue, blended toward white on a dark stage
 * or black on a light one until it reads at 4.5:1 on the actual stage.
 * Raw [ArcAccent] is only ~3:1 on both stage extremes, which is weak
 * for the 12 sp Timer/Speed labels it colours; the hue survives the
 * blend, the wash-out does not.
 */
internal fun arcAudioReadableAccent(background: Color): Color {
    val backgroundArgb = background.toArgb().toLong() and 0xFFFFFFFFL
    fun contrast(color: Color): Double =
        argbContrastRatio(color.toArgb().toLong() and 0xFFFFFFFFL, backgroundArgb)
    if (contrast(ArcAccent) >= 4.5) return ArcAccent
    val target = if (background.luminance() > 0.5f) Color.Black else Color.White
    for (step in 1..20) {
        val candidate = lerp(ArcAccent, target, step / 20f)
        if (contrast(candidate) >= 4.5) return candidate
    }
    return target
}

/**
 * vc235 Arc audio now-playing layout (blueprint §2), a pure view over the
 * same [AltPlayerState]/[AltPlayerActions] snapshot the other alternate
 * styles consume. Artwork-tinted background, square cover (swipe =
 * previous/next track), Add/Timer/Equalizer/Speed action row, ±10 s seek
 * row, and the five-cell 50 dp pill transport. Surfaces and content come
 * from [PlayerTokens] so Dark/Light/glass keep working; the stage colour
 * itself is [arcAudioBackground] so the chrome ink is guaranteed in
 * every theme pairing. Controls never auto-hide (the alternate styles'
 * standing rule).
 *
 * vc237: landscape is Arc's two-column form — cover centred in the left
 * half, title/artist/action row/seek/pill in the right column — instead
 * of the portrait column squeezed until the cover collapsed to zero
 * height and the controls stretched full-width (Pranto's vc236
 * landscape screenshots). Arc carries no edge side arrows on this
 * screen; the host suppresses the viewer's file-stepper arrows here
 * (arcAudioOwnsChrome), leaving cover swipe and the pill prev/next.
 */
@Composable
internal fun ArcAudioPlayerLayout(
    state: AltPlayerState,
    actions: AltPlayerActions,
    modifier: Modifier = Modifier
) {
    val tokens = actions.tokens
    val content = tokens.content
    val secondary = tokens.secondary
    val background = arcAudioBackground(content, state.accent, state.accentDark)
    val activeTint = arcAudioReadableAccent(background)
    // vc237: ink for the sheet content this layout owns directly (the
    // overflow header row and the lyrics body). The shared scaffold
    // container is form-normalised (light form = light sheet, dark
    // form = dark sheet), so its ink pairs by form, not by the player
    // chrome ink: the light-plain form's content is the app scheme's
    // onSurface, which is near-white over a dark app scheme and washed
    // out on the light sheet. Black on the light form, white on the
    // dark form, always reads on the normalised container.
    val sheetContent = if (tokens.lightForm) Color.Black else Color.White
    val sheetSecondary = sheetContent.copy(alpha = 0.7f)

    var showQueueSheet by remember { mutableStateOf(false) }
    var showTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showOverflowSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    // vc258: overflow-sheet lyrics-source open signal.
    var lyricsPickerSignal by remember { mutableStateOf(0) }
    var showSyncOffset by remember { mutableStateOf(false) }

    // vc238 item 10: re-attach an enabled equalizer when the audio
    // session changes under it (player rebuild).
    LaunchedEffect(state.audioSessionId) {
        if (ArcEqualizer.enabled && state.audioSessionId != 0) {
            ArcEqualizer.attach(state.audioSessionId)
        }
    }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val sleepRemaining = rememberSleepRemainingText(state.sleepDeadlineMs)
    val timerArmed = state.sleepDeadlineMs > 0L || state.endOfSongTimer

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(background)
            .testTag("arc-audio-root")
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = arcAudioIsLandscape(maxWidth.value, maxHeight.value)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
            ) {
                // Top row: collapse, queue, (spacer), favourite, overflow.
                ArcAudioTopRow(
                    state = state,
                    actions = actions,
                    content = content,
                    activeTint = activeTint,
                    onQueue = { showQueueSheet = true },
                    onOverflow = { showOverflowSheet = true }
                )

                if (landscape) {
                    // Arc landscape: cover centred in the left half,
                    // the whole control stack in the right column at
                    // portrait content width (~332 dp on Pranto's
                    // phone, matching Arc's 399-726 dp column).
                    // vc257: the volume row added 48dp (44 + spacer)
                    // to this stack, which pushed the 50dp pill
                    // ~21dp below the fold at 800x360 (semantics
                    // height 28.95dp — clipped, not squashed). The
                    // landscape stack therefore runs compact —
                    // bottom padding 16->12, spacers 12/8/4 -> 4/2/2,
                    // artist padding 2->0, action-cell padding
                    // 6->2, volume row 44->40 — reclaiming 36dp so
                    // the full stack fits under the header at
                    // 360dp tall with ~15dp to spare and centres;
                    // portrait spacing is untouched, and a shorter
                    // split-screen pane still scrolls.
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .testTag("arc-audio-landscape")
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            val coverSize = arcAudioLandscapeCoverDp(
                                maxWidth.value, maxHeight.value
                            ).dp
                            ArcAudioCover(
                                state = state,
                                actions = actions,
                                tokens = tokens,
                                secondary = secondary,
                                size = coverSize
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 16.dp)
                                // A short split-screen pane scrolls the
                                // stack instead of squashing the pill;
                                // at full landscape height nothing
                                // scrolls and the stack centres.
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center
                        ) {
                            ArcAudioTitleArtist(
                                state = state,
                                content = content,
                                secondary = secondary,
                                background = background,
                                horizontalPadding = 0.dp,
                                artistVerticalPadding = 0.dp
                            )
                            Spacer(Modifier.height(4.dp))
                            ArcAudioActionRow(
                                state = state,
                                content = content,
                                activeTint = activeTint,
                                sleepRemaining = sleepRemaining,
                                timerArmed = timerArmed,
                                showFavorites = actions.onToggleFavourite != null,
                                onAdd = { showAddSheet = true },
                                onTimer = { showTimerSheet = true },
                                onEqualizer = { showEqualizerSheet = true },
                                onSpeed = { showSpeedSheet = true },
                                cellVerticalPadding = 2.dp
                            )
                            Spacer(Modifier.height(2.dp))
                            ArcAudioSeek(
                                state = state,
                                actions = actions,
                                content = content,
                                secondary = secondary,
                                scrubMs = scrubMs,
                                onScrubChange = { scrubMs = it }
                            )
                            // vc257: visible volume slider in the
                            // landscape stack too, at 40dp so the
                            // stack fits 360dp tall (see above; this
                            // column still scrolls on short panes
                            // instead of squashing the pill).
                            ArcVolumeRow(
                                volume = state.volume,
                                onSetVolume = { actions.onSetVolume(it) },
                                accent = activeTint,
                                content = content,
                                secondary = secondary,
                                height = 40.dp
                            )
                            Spacer(Modifier.height(2.dp))
                            ArcAudioPill(
                                state = state,
                                actions = actions,
                                tokens = tokens,
                                content = content,
                                activeTint = activeTint
                            )
                        }
                    }
                } else {
                    // Cover: square, ~16 dp side margins, shrinks with
                    // the space left over on short screens. Swipe
                    // left/right changes track.
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        val coverSize = minOf(maxWidth, maxHeight)
                        ArcAudioCover(
                            state = state,
                            actions = actions,
                            tokens = tokens,
                            secondary = secondary,
                            size = coverSize
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    ArcAudioTitleArtist(
                        state = state,
                        content = content,
                        secondary = secondary,
                        background = background,
                        horizontalPadding = 16.dp
                    )

                    Spacer(Modifier.height(12.dp))
                    ArcAudioActionRow(
                        state = state,
                        content = content,
                        activeTint = activeTint,
                        sleepRemaining = sleepRemaining,
                        timerArmed = timerArmed,
                        showFavorites = actions.onToggleFavourite != null,
                        onAdd = { showAddSheet = true },
                        onTimer = { showTimerSheet = true },
                        onEqualizer = { showEqualizerSheet = true },
                        onSpeed = { showSpeedSheet = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Spacer(Modifier.height(8.dp))
                    ArcAudioSeek(
                        state = state,
                        actions = actions,
                        content = content,
                        secondary = secondary,
                        scrubMs = scrubMs,
                        onScrubChange = { scrubMs = it },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    // vc257: visible volume slider in the portrait
                    // stack (the cover above is weight(1f) and
                    // absorbs its height), same state as the
                    // overflow sheet's slider.
                    ArcVolumeRow(
                        volume = state.volume,
                        onSetVolume = { actions.onSetVolume(it) },
                        accent = activeTint,
                        content = content,
                        secondary = secondary,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    ArcAudioPill(
                        state = state,
                        actions = actions,
                        tokens = tokens,
                        content = content,
                        activeTint = activeTint,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp)
                    )
                }
            }
        }

        if (showQueueSheet) {
            ArcQueueSheet(
                tokens = tokens,
                items = state.queueItems,
                currentIndex = state.currentQueueIndex,
                shuffle = state.shuffle,
                repeatAll = state.repeatAll,
                onToggleShuffle = { actions.onToggleShuffle() },
                onToggleRepeatAll = { actions.onToggleRepeatAll() },
                onSelect = { actions.onSelectQueueItem(it) },
                onDismiss = { showQueueSheet = false },
                // vc257: volume reachable while the sheet is open.
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) },
                autoplay = state.queueAutoplay,
                onAutoplayChange = { actions.onSetQueueAutoplay(it) },
                isPlaying = state.isPlaying
            )
        }
        if (showTimerSheet) {
            ArcTimerSheet(
                tokens = tokens,
                deadlineMs = state.sleepDeadlineMs,
                endOfTrackSelected = state.endOfSongTimer,
                endLabel = "End of the song",
                onPickMinutes = { minutes ->
                    actions.onSetEndOfSongTimer(false)
                    actions.onSetSleepTimerMinutes(minutes)
                },
                onPickEndOfTrack = {
                    actions.onClearSleepTimer()
                    actions.onSetEndOfSongTimer(true)
                },
                onTurnOff = {
                    actions.onClearSleepTimer()
                    actions.onSetEndOfSongTimer(false)
                },
                onDismiss = { showTimerSheet = false },
                armedPresetMinutes = state.sleepTimerPresetMinutes,
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) }
            )
        }
        if (showSpeedSheet) {
            ArcSpeedSheet(
                tokens = tokens,
                speed = state.speed,
                onSetSpeed = { actions.onSetSpeed(it) },
                onDismiss = { showSpeedSheet = false },
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) }
            )
        }
        if (showEqualizerSheet) {
            ArcEqualizerSheet(
                tokens = tokens,
                audioSessionId = state.audioSessionId,
                onDismiss = { showEqualizerSheet = false },
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) }
            )
        }
        if (showAddSheet) {
            ArcAddToPlaylistSheet(
                tokens = tokens,
                isFavourite = state.isFavourite,
                onToggleFavourite = actions.onToggleFavourite,
                onDismiss = { showAddSheet = false },
                volume = state.volume,
                onSetVolume = { actions.onSetVolume(it) }
            )
        }
        if (showLyricsSheet) {
            ArcSheetScaffold(
                tokens,
                "Lyrics",
                onDismiss = { showLyricsSheet = false },
                // vc257: volume reachable while the lyrics sheet
                // covers the player's slider — pinned header row,
                // same state; the lyrics body below shrinks under
                // the scaffold's height cap instead of overlapping.
                header = {
                    ArcVolumeRow(
                        volume = state.volume,
                        onSetVolume = { actions.onSetVolume(it) },
                        accent = arcSheetAccent(arcSheetTokens(tokens)),
                        content = sheetContent,
                        secondary = sheetSecondary,
                        modifier = Modifier.padding(start = 27.dp, end = 16.dp)
                    )
                }
            ) {
                AltLyricsBody(
                    state = state,
                    actions = actions,
                    contentColor = sheetContent,
                    secondaryColor = sheetSecondary,
                    // vc238 item 11: min(480, available) — the fixed
                    // 480 dp body clipped in a 360 dp landscape window.
                    modifier = Modifier.height(
                        arcLyricsSheetHeightDp(
                            LocalConfiguration.current.screenHeightDp
                        ).dp
                    ),
                    pickerOpenSignal = lyricsPickerSignal
                )
            }
        }
        if (showOverflowSheet) {
            // vc238 item 11: the track-title row is the pinned header
            // and the 56 dp rows scroll under it with a height cap —
            // in landscape they clipped and overlapped (volume slider
            // over the Lyrics row) when nothing scrolled.
            ArcSheetScaffold(
                tokens,
                null,
                onDismiss = { showOverflowSheet = false },
                bodyScrollable = true,
                header = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(start = 27.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.title,
                            fontSize = 18.sp,
                            color = sheetContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("arc-overflow-title")
                        )
                        if (actions.onShowInfo != null) {
                            IconButton(onClick = {
                                showOverflowSheet = false
                                actions.onShowInfo?.invoke()
                            }) {
                                Icon(Icons.Filled.Info, "Properties", tint = sheetContent)
                            }
                        }
                    }
                }
            ) {
                if (actions.onToggleFavourite != null) {
                    ArcSheetRow(
                        tokens,
                        Icons.Filled.PlaylistAdd,
                        if (state.isFavourite == true) {
                            "Remove from Favorites"
                        } else {
                            "Favorites"
                        },
                        testTag = "arc-overflow-favorites",
                        onClick = {
                            showOverflowSheet = false
                            showAddSheet = true
                        }
                    )
                }
                if (actions.onRename != null) {
                    ArcSheetRow(tokens, Icons.Filled.Edit, "Rename", onClick = {
                        showOverflowSheet = false
                        actions.onRename?.invoke()
                    })
                }
                if (actions.onShare != null) {
                    ArcSheetRow(tokens, Icons.Filled.Share, "Share", onClick = {
                        showOverflowSheet = false
                        actions.onShare?.invoke()
                    })
                }
                if (actions.onDelete != null) {
                    ArcSheetRow(tokens, Icons.Filled.Delete, "Delete", onClick = {
                        showOverflowSheet = false
                        actions.onDelete?.invoke()
                    })
                }
                if (state.lyricsState != null) {
                    ArcSheetRow(
                        tokens, Icons.Filled.Lyrics, "Lyrics",
                        testTag = "arc-overflow-lyrics",
                        onClick = {
                        showOverflowSheet = false
                        showLyricsSheet = true
                        }
                    )
                    // vc238 item 10: lyrics show/hide + sync offset,
                    // the same rows the other styles carry. Single-fire:
                    // the row toggles, the switch only displays.
                    ArcSheetRow(
                        tokens = tokens,
                        icon = null,
                        label = "Show lyrics",
                        onClick = {
                            actions.onSetLyricsVisible(!state.lyricsVisibleEnabled)
                        },
                        trailing = {
                            Switch(
                                checked = state.lyricsVisibleEnabled,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ArcAccent
                                )
                            )
                        }
                    )
                    ArcSheetRow(
                        tokens = tokens,
                        icon = null,
                        label = "Lyrics sync offset (all songs)",
                        onClick = { showSyncOffset = !showSyncOffset },
                        trailing = {
                            Text(
                                text = lyricsSyncOffsetLabel(state.lyricsGlobalOffsetMs),
                                fontSize = 14.sp,
                                color = sheetSecondary
                            )
                        }
                    )
                    if (showSyncOffset) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 27.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(onClick = {
                                actions.onSetLyricsSyncOffsetMs(
                                    clampLyricsSyncOffsetMs(
                                        state.lyricsGlobalOffsetMs - 500L
                                    )
                                )
                            }) { Text("-0.5s", color = sheetContent) }
                            TextButton(onClick = {
                                actions.onSetLyricsSyncOffsetMs(
                                    clampLyricsSyncOffsetMs(
                                        state.lyricsGlobalOffsetMs -
                                            LYRICS_SYNC_OFFSET_STEP_MS
                                    )
                                )
                            }) { Text("-0.1s", color = sheetContent) }
                            Text(
                                text = lyricsSyncOffsetLabel(state.lyricsGlobalOffsetMs),
                                fontSize = 16.sp,
                                color = sheetContent,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                actions.onSetLyricsSyncOffsetMs(
                                    clampLyricsSyncOffsetMs(
                                        state.lyricsGlobalOffsetMs +
                                            LYRICS_SYNC_OFFSET_STEP_MS
                                    )
                                )
                            }) { Text("+0.1s", color = sheetContent) }
                            TextButton(onClick = {
                                actions.onSetLyricsSyncOffsetMs(
                                    clampLyricsSyncOffsetMs(
                                        state.lyricsGlobalOffsetMs + 500L
                                    )
                                )
                            }) { Text("+0.5s", color = sheetContent) }
                        }
                        if (state.lyricsGlobalOffsetMs != 0L) {
                            TextButton(
                                onClick = { actions.onSetLyricsSyncOffsetMs(0L) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 27.dp)
                            ) { Text("Reset offset", color = sheetContent) }
                        }
                    }
                    // vc258: lyrics source from the overflow sheet,
                    // every state — opens the lyrics sheet picker.
                    ArcSheetRow(
                        tokens = tokens,
                        icon = Icons.Filled.Lyrics,
                        label = "Lyrics source · Wrong lyrics?",
                        testTag = "arc-overflow-lyrics-source",
                        onClick = {
                            showOverflowSheet = false
                            lyricsPickerSignal++
                            showLyricsSheet = true
                        },
                        trailing = {
                            Text(
                                text = actions.lyricsPickerState.originLabel,
                                fontSize = 14.sp,
                                color = sheetSecondary,
                                maxLines = 1
                            )
                        }
                    )
                }
                ArcSheetRow(
                    tokens = tokens,
                    icon = null,
                    label = "Background playback",
                    testTag = "arc-overflow-background",
                    onClick = { actions.onToggleBackgroundPlayback() },
                    trailing = {
                        // Single-fire: the row toggles; the switch only
                        // displays (both firing cancelled the toggle).
                        Switch(
                            checked = state.backgroundPlayback,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(checkedThumbColor = ArcAccent)
                        )
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("arc-overflow-volume")
                        .padding(horizontal = 27.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeDown, null,
                        tint = sheetContent, modifier = Modifier.size(24.dp)
                    )
                    ArcSheetSlider(
                        value = state.volume,
                        onValueChange = { actions.onSetVolume(it) },
                        valueRange = 0f..1f,
                        accent = arcSheetAccent(tokens),
                        inactive = sheetSecondary.copy(alpha = 0.4f),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp, null,
                        tint = sheetContent, modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

/** Top row: collapse, queue, (spacer), favourite, overflow. */
@Composable
private fun ArcAudioTopRow(
    state: AltPlayerState,
    actions: AltPlayerActions,
    content: Color,
    activeTint: Color,
    onQueue: () -> Unit,
    onOverflow: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { actions.onBack() }) {
            Icon(Icons.Filled.ExpandMore, "Collapse", tint = content)
        }
        if (state.queueItems.isNotEmpty()) {
            IconButton(
                onClick = onQueue,
                modifier = Modifier.testTag("arc-audio-queue-btn")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.QueueMusic, "Playing queue",
                    tint = content
                )
            }
        }
        // vc270: header file count in the top row's empty centre.
        fileCountLabel(
            state.currentQueueIndex, state.queueItems.size, state.folderName
        )?.let { countLabel ->
            Text(
                text = countLabel,
                style = MaterialTheme.typography.labelMedium,
                color = content.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    .testTag("file-count-label")
            )
        } ?: Spacer(Modifier.weight(1f))
        if (actions.onToggleFavourite != null) {
            IconButton(onClick = { actions.onToggleFavourite?.invoke() }) {
                Icon(
                    if (state.isFavourite == true) {
                        Icons.Filled.Favorite
                    } else {
                        Icons.Filled.FavoriteBorder
                    },
                    contentDescription = "Favourite",
                    tint = if (state.isFavourite == true) activeTint else content
                )
            }
        }
        IconButton(
            onClick = onOverflow,
            modifier = Modifier.testTag("arc-audio-overflow")
        ) {
            Icon(Icons.Filled.MoreVert, "More", tint = content)
        }
    }
}

/**
 * The square cover (blueprint §2: 1:1, ~12 dp corners). Swipe left =
 * next track, swipe right = previous — Arc's cover pager, and the
 * reason this screen needs no edge side arrows.
 */
@Composable
private fun ArcAudioCover(
    state: AltPlayerState,
    actions: AltPlayerActions,
    tokens: PlayerTokens,
    secondary: Color,
    size: Dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.surface)
            .testTag("arc-audio-artwork")
            .pointerInput(state.hasNext) {
                var dragTotal = 0f
                val threshold = 64.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragEnd = {
                        when {
                            dragTotal <= -threshold && state.hasNext ->
                                actions.onNext()
                            // vc238 item 12: swipe-right is Previous,
                            // which always works (restart fallback) —
                            // never gated on a previous file existing.
                            dragTotal >= threshold ->
                                actions.onPrevious()
                        }
                        dragTotal = 0f
                    },
                    onDragCancel = { dragTotal = 0f }
                ) { change, dragAmount ->
                    change.consume()
                    dragTotal += dragAmount
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (state.artwork != null) {
            Image(
                bitmap = state.artwork,
                contentDescription = state.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Filled.MusicNote, null,
                tint = secondary,
                modifier = Modifier.size(
                    (size.value * 0.4f).coerceAtMost(96f).dp
                )
            )
        }
    }
}

/**
 * Title (22 sp, centred, marquee when long — blueprint §2) over artist
 * (14 sp, centred, ellipsised). vc237: the marquee is clipped to the
 * padded content bounds with a soft stage-coloured fade at both edges,
 * so a long title scrolls inside the column instead of being cut hard
 * at the screen edges (Pranto's vc236 screenshots); a short title stays
 * centred because the box centres its wrap-content text.
 */
@Composable
private fun ArcAudioTitleArtist(
    state: AltPlayerState,
    content: Color,
    secondary: Color,
    background: Color,
    horizontalPadding: Dp,
    // vc257: landscape passes 0 so its stack fits 360dp tall.
    artistVerticalPadding: Dp = 2.dp
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .clipToBounds()
            // Edge fades: stage colour melting to transparent, so the
            // scrolling title dissolves at the column edge instead of
            // being sliced. Over a short centred title they cover only
            // empty stage and are invisible. Drawn, not laid out, so
            // they can never inflate the title box.
            .drawWithContent {
                drawContent()
                val fadeWidth = 20.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(background, Color.Transparent),
                        startX = 0f,
                        endX = fadeWidth
                    ),
                    size = Size(fadeWidth, size.height)
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, background),
                        startX = size.width - fadeWidth,
                        endX = size.width
                    ),
                    topLeft = Offset(size.width - fadeWidth, 0f),
                    size = Size(fadeWidth, size.height)
                )
            }
            .testTag("arc-audio-title"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = state.title,
            fontSize = 22.sp,
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.playerMarquee(state.isPlaying)
        )
    }
    Text(
        text = state.artist.ifBlank { state.album }.ifBlank { " " },
        fontSize = 14.sp,
        color = secondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = horizontalPadding,
                vertical = artistVerticalPadding
            )
    )
}

/** Action row: Favorites / Timer / Equalizer / Speed, equal cells.
 * Favorites is hidden on routes that cannot favourite (archive/local). */
@Composable
private fun ArcAudioActionRow(
    state: AltPlayerState,
    content: Color,
    activeTint: Color,
    sleepRemaining: String?,
    timerArmed: Boolean,
    showFavorites: Boolean,
    onAdd: () -> Unit,
    onTimer: () -> Unit,
    onEqualizer: () -> Unit,
    onSpeed: () -> Unit,
    modifier: Modifier = Modifier,
    // vc257: landscape passes 2dp so its stack fits 360dp tall;
    // the cell stays ~47dp, a full touch target.
    cellVerticalPadding: Dp = 6.dp
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showFavorites) {
            ArcActionCell(
                icon = Icons.Filled.PlaylistAdd,
                label = "Favorites",
                tint = if (state.isFavourite == true) activeTint else content,
                modifier = Modifier.weight(1f),
                verticalPadding = cellVerticalPadding
            ) { onAdd() }
        }
        ArcActionCell(
            icon = Icons.Filled.Timer,
            label = when {
                sleepRemaining != null -> sleepRemaining
                state.endOfSongTimer -> "End"
                else -> "Timer"
            },
            tint = if (timerArmed) activeTint else content,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-timer"),
            verticalPadding = cellVerticalPadding
        ) { onTimer() }
        ArcActionCell(
            // Arc's Equalizer glyph is sliders (blueprint §2), not
            // equalizer bars.
            icon = Icons.Filled.Tune,
            label = "Equalizer",
            // vc238 item 10: tint from the live EQ state.
            tint = if (ArcEqualizer.enabled) activeTint else content,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-eq"),
            verticalPadding = cellVerticalPadding
        ) { onEqualizer() }
        ArcActionCell(
            icon = Icons.Filled.Speed,
            label = if (state.speed != 1f) speedLabel(state.speed) else "Speed",
            tint = if (state.speed != 1f) activeTint else content,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-speed"),
            verticalPadding = cellVerticalPadding
        ) { onSpeed() }
    }
}

/**
 * Seek row: −10 s, Arc's seek bar (20 dp round thumb, 4 dp track, no
 * stop dot — blueprint §1/§2), +10 s; elapsed/total times below the bar
 * ends. Scrub commits on release, as the other styles' seek bars do.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArcAudioSeek(
    state: AltPlayerState,
    actions: AltPlayerActions,
    content: Color,
    secondary: Color,
    scrubMs: Long?,
    onScrubChange: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    // vc238: synchronous pending holder. A tap fires onValueChange and
    // onValueChangeFinished before recomposition delivers the new
    // hoisted scrubMs, so finished reading the captured scrubMs saw
    // null and committed no seek (drag worked: recomposition lands
    // while the finger is down). The holder is written by
    // onValueChange itself, so tap and drag each commit exactly once.
    val pendingScrub = remember { PendingScrub() }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { actions.onSeekBy(-10_000L) }) {
                Icon(Icons.Filled.Replay10, "Back 10 seconds", tint = content)
            }
            val duration = state.durationMs
            val shownMs = scrubMs ?: state.positionMs
            val enabled = duration > 0L
            Slider(
                value = if (enabled) {
                    (shownMs.toFloat() / duration).coerceIn(0f, 1f)
                } else {
                    0f
                },
                onValueChange = { fraction ->
                    if (enabled) {
                        val ms = (fraction * duration).toLong()
                        pendingScrub.onValueChange(ms)
                        onScrubChange(ms)
                    }
                },
                onValueChangeFinished = {
                    pendingScrub.finish()?.let { actions.onSeekTo(it) }
                    onScrubChange(null)
                },
                valueRange = 0f..1f,
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = content,
                    activeTrackColor = content,
                    inactiveTrackColor = secondary.copy(alpha = 0.5f),
                    disabledThumbColor = secondary,
                    disabledActiveTrackColor = secondary,
                    disabledInactiveTrackColor = secondary.copy(alpha = 0.4f)
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(ARC_AUDIO_SEEK_THUMB_DP.dp)
                            .clip(CircleShape)
                            .background(if (enabled) content else secondary)
                            .testTag("arc-audio-seek-thumb")
                    )
                },
                track = { sliderState ->
                    val fraction = (
                        (sliderState.value - sliderState.valueRange.start) /
                            (sliderState.valueRange.endInclusive -
                                sliderState.valueRange.start)
                        ).coerceIn(0f, 1f)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ARC_AUDIO_SEEK_TRACK_DP.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (enabled) {
                                        secondary.copy(alpha = 0.5f)
                                    } else {
                                        secondary.copy(alpha = 0.4f)
                                    }
                                )
                        )
                        // The played portion runs to the thumb centre:
                        // the thumb travels inset by half its width at
                        // each end, so the fill does the same.
                        val thumbDp = ARC_AUDIO_SEEK_THUMB_DP.dp
                        val playedWidth = thumbDp / 2 +
                            (maxWidth - thumbDp) * fraction
                        Box(
                            modifier = Modifier
                                .width(playedWidth)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (enabled) content else secondary)
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("arc-audio-seek")
            )
            IconButton(onClick = { actions.onSeekBy(10_000L) }) {
                Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = content)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Aligned to the seek bar's ends: the 48 dp seek-step
                // buttons flank the bar inside this column.
                .padding(horizontal = 48.dp)
        ) {
            Text(
                text = formatArcTime(scrubMs ?: state.positionMs),
                fontSize = 14.sp,
                color = secondary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (state.durationMs > 0L) {
                    formatArcTime(state.durationMs)
                } else {
                    "--:--"
                },
                fontSize = 14.sp,
                color = secondary
            )
        }
    }
}

/**
 * Pill transport: Shuffle | Previous | Play/Pause | Next | Repeat, five
 * equal cells, 2 dp gaps after Shuffle and before Repeat, 16 dp outer
 * corners, 50 dp tall (blueprint §2). The fill is the token surface —
 * glass in the glass forms — and the glyphs the token content, the
 * pairing PlayerTokens guarantees over any scene.
 */
@Composable
private fun ArcAudioPill(
    state: AltPlayerState,
    actions: AltPlayerActions,
    tokens: PlayerTokens,
    content: Color,
    activeTint: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("arc-audio-pill"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArcPillCell(
            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
            fill = tokens.surface,
            // Shuffle with 0/1 queue items can do nothing.
            enabled = arcShuffleCapable(state.queueItems.size),
            modifier = Modifier.weight(1f),
            onClick = { actions.onToggleShuffle() }
        ) {
            Icon(
                Icons.Filled.Shuffle, "Shuffle",
                tint = if (state.shuffle) activeTint else content,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(2.dp))
        // vc238 item 12: Previous always works (restart fallback), so
        // it is always enabled at full strength — never the greyed,
        // shadowed segment Pranto saw on the first file.
        ArcPillCell(
            shape = RoundedCornerShape(0.dp),
            fill = tokens.surface,
            enabled = true,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-prev"),
            onClick = { actions.onPrevious() }
        ) {
            Icon(
                Icons.Filled.SkipPrevious, "Previous",
                tint = content,
                modifier = Modifier.size(28.dp)
            )
        }
        ArcPillCell(
            shape = RoundedCornerShape(0.dp),
            fill = tokens.surface,
            enabled = true,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-play"),
            onClick = { actions.onPlayPause() }
        ) {
            when {
                state.buffering -> CircularProgressIndicator(
                    color = content,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(24.dp)
                )
                state.ended -> Icon(
                    Icons.Filled.Replay, "Replay",
                    tint = content,
                    modifier = Modifier.size(30.dp)
                )
                state.isPlaying -> Icon(
                    Icons.Filled.Pause, "Pause",
                    tint = content,
                    modifier = Modifier.size(32.dp)
                )
                else -> Icon(
                    Icons.Filled.PlayArrow, "Play",
                    tint = content,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        ArcPillCell(
            shape = RoundedCornerShape(0.dp),
            fill = tokens.surface,
            enabled = state.hasNext,
            modifier = Modifier
                .weight(1f)
                .testTag("arc-audio-next"),
            onClick = { actions.onNext() }
        ) {
            Icon(
                Icons.Filled.SkipNext, "Next",
                // vc238 item 12: a disabled Next dims only its glyph;
                // the segment itself stays full strength.
                tint = if (state.hasNext) content else content.copy(alpha = 0.4f),
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.width(2.dp))
        ArcPillCell(
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            fill = tokens.surface,
            enabled = true,
            modifier = Modifier.weight(1f),
            onClick = {
                // Same off → repeat-all → repeat-one → off cycle as
                // the Classic style's repeat square.
                when {
                    state.repeatOne -> actions.onToggleRepeatOne()
                    state.repeatAll -> {
                        actions.onToggleRepeatAll()
                        actions.onToggleRepeatOne()
                    }
                    else -> actions.onToggleRepeatAll()
                }
            }
        ) {
            Icon(
                if (state.repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                "Repeat",
                tint = if (state.repeatAll || state.repeatOne) {
                    activeTint
                } else {
                    content
                },
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** One Add/Timer/Equalizer/Speed cell: 24 dp icon over a 12 sp label. */
@Composable
private fun ArcActionCell(
    icon: ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 6.dp,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * One cell of the pill transport bar. vc238 item 12: the segment is
 * always full strength — the old whole-cell 0.4 alpha is what made a
 * disabled Previous look greyed and shadowed. A disabled cell dims
 * only its glyph (the caller's tint), never the segment.
 */
@Composable
private fun ArcPillCell(
    shape: RoundedCornerShape,
    fill: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(shape)
            .background(fill)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * vc238: synchronous scrub-commit holder for seek sliders whose
 * displayed value is hoisted to a parent. [onValueChange] records
 * the latest target immediately (no recomposition needed);
 * [finish] returns it exactly once and clears, so a tap (change +
 * finish in one frame) and a drag (many changes, one finish) each
 * commit one seek, and a finish with no change commits nothing.
 */
internal class PendingScrub {
    private var pendingMs: Long? = null

    fun onValueChange(ms: Long) {
        pendingMs = ms
    }

    fun finish(): Long? {
        val target = pendingMs
        pendingMs = null
        return target
    }
}
