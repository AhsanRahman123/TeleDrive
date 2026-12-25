package com.drdisagree.teledrive.presentation.preview

/**
 * vc265 player-UI slice: the pure decisions behind the Limusic-style
 * whole music player surfaces (Now Playing / lyrics / queue / mini bar /
 * two floating switches), kept free of Compose so unit tests pin the
 * exact functions the screens call. Clean-room: behaviours re-implemented
 * from Pranto's video and test notes; no Limusic code or assets.
 */

// ---- Mini bar ----

/** Mini-bar transport, in order. vc263 shipped without NEXT. */
enum class MiniControl { PREVIOUS, PLAY_PAUSE, NEXT, CLOSE }

fun miniBarControls(): List<MiniControl> = listOf(
    MiniControl.PREVIOUS,
    MiniControl.PLAY_PAUSE,
    MiniControl.NEXT,
    MiniControl.CLOSE
)

/** The mini title reads in full over two lines, never one truncated line. */
const val MINI_TITLE_MAX_LINES = 2

/**
 * A normal seek thumb is roughly round. vc263's Material default rendered
 * as a tall line crossing above and below the track; the mini bar now
 * draws its own round thumb and this predicate pins that shape.
 */
fun miniSeekThumbIsNormal(widthDp: Float, heightDp: Float): Boolean =
    widthDp >= 16f && heightDp <= widthDp * 1.25f

// ---- Two independent floating switches ----

/** Where a parked track shows, given the two Playback switches. */
enum class ParkedSurface { FLOATING_VIDEO, MINI_BAR, HIDDEN_PLAYING }

/**
 * The two switches are independent and plainly named in Settings:
 * "Video floating window" and "Audio mini bar".
 *
 *  - Audio parked: the audio switch alone decides bar vs hidden.
 *  - Video parked: floating window on = floating window (whatever the
 *    audio switch says); off = it continues as a bar, and the audio
 *    switch can still hide that bar.
 *  - Hidden is hide-while-playing, never stop: playback continues and
 *    the return path (notification / reopening the file) stays.
 *
 * Changing one switch therefore never changes the other surface.
 */
fun parkedSurface(
    isAudio: Boolean,
    videoFloatingOn: Boolean,
    audioMiniBarOn: Boolean
): ParkedSurface = when {
    isAudio -> if (audioMiniBarOn) ParkedSurface.MINI_BAR
        else ParkedSurface.HIDDEN_PLAYING
    videoFloatingOn -> ParkedSurface.FLOATING_VIDEO
    audioMiniBarOn -> ParkedSurface.MINI_BAR
    else -> ParkedSurface.HIDDEN_PLAYING
}

fun parkedSurfaceKeepsPlaying(surface: ParkedSurface): Boolean = true

/** Every parked surface keeps an obvious way back to the full player. */
fun parkedSurfaceHasReturnPath(surface: ParkedSurface): Boolean = true

// ---- Edge arrows vs swipe (Pranto, 2026-12-25 08:18) ----

/**
 * Audio pages (cover / lyrics / queue, every style) never show the
 * viewer's circular corner arrows: previous/next already live in the
 * transport, and the arrows covered lyrics and invited accidental song
 * changes. Video and other viewers keep their existing chrome rule
 * untouched.
 */
fun audioSideArrowsVisible(isAudioPage: Boolean, controlsVisible: Boolean): Boolean =
    !isAudioPage && controlsVisible

/** In-zip twin: audio entries no arrows, video entries unchanged. */
fun archiveAudioSideArrowsVisible(
    isAudioEntry: Boolean,
    controlsVisible: Boolean
): Boolean = !isAudioEntry && controlsVisible

enum class SwipeDirection { NEXT, PREVIOUS }

enum class GestureKind { HORIZONTAL_SWIPE, LYRICS_VERTICAL_SCROLL, SEEK_DRAG }

/**
 * Swipe-to-change is preserved on every audio view in both directions:
 * removing the arrows removes no gesture. The pager owns horizontal
 * swipes; lyrics scrolling is vertical and the seek bar consumes its
 * own drag, so neither conflicts with a page swipe.
 */
internal fun swipeToChangeEnabled(view: AltView, direction: SwipeDirection): Boolean = true

fun gestureChangesSong(kind: GestureKind): Boolean =
    kind == GestureKind.HORIZONTAL_SWIPE

// ---- Lyrics rendering ----

/**
 * Fraction of one word already sung, for the partial-word fill sweep.
 * Word timings are the source's own; a degenerate (zero-length) word is
 * sung exactly from its start instant, never a division by zero.
 */
fun lyricWordSweepFraction(startMs: Long, endMs: Long, positionMs: Long): Float {
    if (endMs <= startMs) return if (positionMs >= startMs) 1f else 0f
    return ((positionMs - startMs).toFloat() / (endMs - startMs).toFloat())
        .coerceIn(0f, 1f)
}

/** Current line sits in the focus area, ~37% down the lyrics viewport. */
const val LYRICS_FOCUS_FRACTION = 0.37f

/**
 * scrollOffset for animateScrollToItem so the current line lands in the
 * focus area instead of flush at the top (scroll lead: the line is
 * brought into view before it is sung, with past lines above it).
 */
fun lyricsScrollOffsetPx(viewportHeightPx: Int): Int =
    -(viewportHeightPx * LYRICS_FOCUS_FRACTION).toInt()

/**
 * Every lyric line renders at ONE weight. vc263 made only the current
 * line SemiBold, so each line change re-wrapped the incoming/outgoing
 * lines at a different height — the visible ghosting/overlap. Current
 * vs past/future is told by colour and alpha only, so line height is
 * invariant across line changes.
 */
fun lyricsLineFontWeight(isCurrent: Boolean): String = "SemiBold"

/** Group alpha: current full strength, past/future greyed as a group. */
fun lyricsLineAlpha(isCurrent: Boolean): Float = if (isCurrent) 1f else 0.45f

/** Stable LazyColumn key: identity survives recomposition/position. */
fun lyricsLineKey(index: Int, timeMs: Long?, text: String): String =
    "lyric-$index-${timeMs ?: -1L}-${text.hashCode()}"

/** Aa text-size steps (Limusic's 85% / 100% / 115%, plus one larger). */
val LYRICS_TEXT_SCALES: List<Float> = listOf(0.85f, 1.0f, 1.15f, 1.3f)

fun lyricsTextScaleStep(current: Float, deltaSteps: Int): Float {
    val index = LYRICS_TEXT_SCALES.indices.minByOrNull {
        kotlin.math.abs(LYRICS_TEXT_SCALES[it] - current)
    } ?: 1
    return LYRICS_TEXT_SCALES[(index + deltaSteps)
        .coerceIn(0, LYRICS_TEXT_SCALES.lastIndex)]
}

fun lyricsTextScaleLabel(scale: Float): String =
    "${kotlin.math.round(scale * 100f).toInt()}%"

// ---- Lyrics source badges ----

/** Honest capability badge for a lyrics source/candidate. */
enum class LyricsSourceBadge { WORD_BY_WORD, SYNCED, PLAIN_TEXT, NOT_FOUND }

fun lyricsBadge(
    synced: Boolean,
    hasWordTimings: Boolean,
    found: Boolean
): LyricsSourceBadge = when {
    !found -> LyricsSourceBadge.NOT_FOUND
    synced && hasWordTimings -> LyricsSourceBadge.WORD_BY_WORD
    synced -> LyricsSourceBadge.SYNCED
    else -> LyricsSourceBadge.PLAIN_TEXT
}

fun lyricsBadgeLabel(badge: LyricsSourceBadge): String = when (badge) {
    LyricsSourceBadge.WORD_BY_WORD -> "WORD BY WORD"
    LyricsSourceBadge.SYNCED -> "SYNCED"
    LyricsSourceBadge.PLAIN_TEXT -> "PLAIN TEXT"
    LyricsSourceBadge.NOT_FOUND -> "Not found"
}

// ---- Queue ----

fun queueRowIsCurrent(index: Int, currentIndex: Int): Boolean =
    index == currentIndex

/** Queue highlight, header, artwork and lyrics name the same song. */
fun queueIdentityMatches(
    queueCurrentIndex: Int,
    headerIndex: Int,
    artworkIndex: Int,
    lyricsIndex: Int
): Boolean =
    queueCurrentIndex == headerIndex &&
        queueCurrentIndex == artworkIndex &&
        queueCurrentIndex == lyricsIndex

/** "Now Playing" pill: only while the current row is scrolled away. */
fun queueNowPlayingPillVisible(
    currentIndex: Int,
    firstVisibleIndex: Int,
    lastVisibleIndex: Int
): Boolean =
    currentIndex >= 0 &&
        (currentIndex < firstVisibleIndex || currentIndex > lastVisibleIndex)

/** Locked queue protects against accidental row taps switching songs. */
fun queueRowTapStartsSong(locked: Boolean): Boolean = !locked

// ---- Cover colour wash ----

/**
 * Strength of the cover-driven background wash. Bounded so title,
 * artist, seek and transport stay readable in light and dark themes;
 * the transparent theme keeps the least wash so its see-through
 * character survives. Accent ink itself is contrast-guarded at the
 * call site (ensureReadableArgb).
 */
fun coverWashAlpha(darkTheme: Boolean, transparentTheme: Boolean): Float = when {
    transparentTheme -> 0.18f
    darkTheme -> 0.45f
    else -> 0.35f
}

/**
 * Queue row title/artist from a file name: "Artist - Title.ext" splits,
 * anything else is title-only. Never invents an artist.
 */
fun queueRowTitleArtist(fileName: String): Pair<String, String> {
    val base = fileName.substringBeforeLast('.', fileName).trim()
    val sep = base.indexOf(" - ")
    return if (sep > 0) {
        base.substring(sep + 3).trim() to base.substring(0, sep).trim()
    } else {
        base to ""
    }
}

// ---- Metrolist expressive pieces on shared surfaces ----
// Borrowed narrowly (metrolist-study-2026-12-25/report.md): floating
// pill mini player with cover progress ring, giant labelled Play
// pill, queue filter chips. Not a fourth style and not Metrolist's
// customization depth; inside a style, that style's own standard
// wins (Classic/Immersive/Arc keep their transports untouched).

/** Cover progress-ring fill for the mini player. Unknown duration
 * is an empty ring, never a fake full one. */
fun miniProgressFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) {
        0f
    } else {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

fun miniProgressRingSweepDegrees(fraction: Float): Float =
    fraction.coerceIn(0f, 1f) * 360f

/** The giant transport pill carries its word, not only a glyph. */
fun playPillLabel(isPlaying: Boolean): String =
    if (isPlaying) "Pause" else "Play"

/**
 * Queue filter chips, adapted honestly: Metrolist's Familiar/Popular/
 * Discover need recommendation data Pranto Drive does not have, so
 * the chips filter by queue position instead. Indices returned are
 * ORIGINAL queue indices — identity, highlight and tap-to-play never
 * renumber.
 */
enum class QueueFilter { ALL, UP_NEXT, PLAYED }

fun queueFilterLabel(filter: QueueFilter): String = when (filter) {
    QueueFilter.ALL -> "All"
    QueueFilter.UP_NEXT -> "Up next"
    QueueFilter.PLAYED -> "Played"
}

fun queueFilterIndices(
    itemCount: Int,
    currentIndex: Int,
    filter: QueueFilter
): List<Int> = when (filter) {
    QueueFilter.ALL -> (0 until itemCount).toList()
    QueueFilter.UP_NEXT ->
        ((currentIndex + 1) until itemCount).toList()
    QueueFilter.PLAYED ->
        (0 until currentIndex.coerceIn(0, itemCount)).toList()
}
