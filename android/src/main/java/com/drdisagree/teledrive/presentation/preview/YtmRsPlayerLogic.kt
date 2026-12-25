package com.drdisagree.teledrive.presentation.preview

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * vc265 YTM-RS style — the pure decisions behind the ytm-rs player
 * experience inside Pranto Drive, kept free of Compose so unit tests
 * pin the exact functions the screens call.
 *
 * Licence: ytm-rs is GPL-3.0. Pranto decided 2026-12-25 that Pranto
 * Drive is not sold, ever, and accepted GPL-3.0, so ytm-rs mechanisms
 * are reused directly where they fit (his own drive files only; no
 * YouTube catalogue, sign-in, streaming, radio or account surfaces).
 * Adapted from ytm-rs (grapedjuice/ytm-rs, GPL-3.0) and its Android
 * ports: the lyric clock (src/ui/lyric_prefs.rs `Clock`), the karaoke
 * sweep constants (src/ui/karaoke.rs), the animation speed factor and
 * easings (src/theme.rs), the phone chrome geometry
 * (src/ui/mobile.rs), and the frame-budget states (src/ui/mod.rs).
 * Original copyright notices stay with the upstream project; this
 * file is GPL-3.0 like the rest of the app (see LICENSE).
 */

/** Settings label, exactly as Pranto named the style. */
const val YTM_RS_STYLE_LABEL = "YTM-RS"

// ---- Tabs (mobile.rs: Up next | Lyrics | Related swap cover area) ----

enum class YtmRsTab { Art, UpNext, Lyrics, Related }

/**
 * The tab row under the player cluster, exactly as in Pranto's
 * recording. Related is adapted to his own files: the other songs in
 * the current queue/folder ("You might also like"), never a YouTube
 * catalogue. Comments do not exist in Pranto Drive, so no such tab.
 */
fun ytmRsTabs(): List<YtmRsTab> =
    listOf(YtmRsTab.UpNext, YtmRsTab.Lyrics, YtmRsTab.Related)

fun ytmRsTabLabel(tab: YtmRsTab): String = when (tab) {
    YtmRsTab.Art -> "Cover"
    YtmRsTab.UpNext -> "Up next"
    YtmRsTab.Lyrics -> "Lyrics"
    YtmRsTab.Related -> "Related"
}

/** Related rows: every queue entry except the one playing, with the
 * original queue index kept so a tap starts that exact file. */
fun ytmRsRelatedIndices(queueSize: Int, currentIndex: Int): List<Int> =
    (0 until queueSize).filter { it != currentIndex }

/** Lyrics neighbour dimming by distance from the active line
 * (video: neighbours dimmed by distance, past lines fade at top). */
fun ytmRsLyricLineAlpha(distance: Int, synced: Boolean): Float = when {
    !synced || distance == 0 -> 1f
    distance == 1 -> 0.55f
    distance == 2 -> 0.42f
    else -> 0.32f
}

/** Collapse: a downward drag past this distance closes to the mini
 * bar; shorter drags spring back (video: finger-following, no bounce). */
const val YTM_RS_COLLAPSE_THRESHOLD_DP = 120f

fun ytmRsCollapseOnRelease(dragDp: Float): Boolean =
    dragDp >= YTM_RS_COLLAPSE_THRESHOLD_DP

/** Tap a tab to open it in the cover's place; tap the open tab again
 * to put the cover back (mobile.rs player tabs). */
fun ytmRsTabAfterTap(current: YtmRsTab, tapped: YtmRsTab): YtmRsTab =
    if (current == tapped) YtmRsTab.Art else tapped

// ---- Motion (theme.rs: every written duration runs at 0.65x) ----

/** theme.rs SPEED: UI transitions run at this fraction of the time
 * they are written with. Lyrics keep their own timing. */
const val YTM_RS_ANIM_SPEED_FACTOR = 0.65f

/** Panel tab switch: source writes 0.45 s (293 ms at the 0.65
 * factor), but Pranto's recording shows a 100-200 ms fade with the
 * cover ghost visible one 10 fps frame — the video is the standard,
 * so 180 ms. */
const val YTM_RS_PANEL_FADE_MS = 180

/** Now Playing panel open/close (nowplaying.rs): 0.6 s written. */
const val YTM_RS_NP_PANEL_MS = 390

/** Cover colour cross-fade on track change, measured in Pranto's
 * recording at ~1.0 s (magenta -> slate, 0:28-0:30). */
const val YTM_RS_COLOUR_FADE_MS = 1000

/** Overflow menu fade/scale from the corner, ~200 ms in the video. */
const val YTM_RS_MENU_MS = 200

/** Cover tap glyph overlay: ~100 ms in, ~600 ms hold, then out. */
const val YTM_RS_COVER_GLYPH_IN_MS = 100
const val YTM_RS_COVER_GLYPH_HOLD_MS = 600

/** Header show/hide (nowplaying.rs): 0.3 s written. */
const val YTM_RS_HEADER_MS = 195

/** Header extras on hover/focus: 0.2 s written. */
const val YTM_RS_HEADER_EXTRAS_MS = 130

/** Pressed glyph alpha on phone buttons (mobile.rs): 0.55. */
const val YTM_RS_PRESS_ALPHA = 0.55f

/** theme.rs ease_out: cubic, fast start, no overshoot. */
fun ytmRsEaseOut(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val inv = 1f - x
    return 1f - inv * inv * inv
}

/** theme.rs ease_in_out: cubic S-curve. */
fun ytmRsEaseInOut(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) {
        4f * x * x * x
    } else {
        val inv = -2f * x + 2f
        1f - inv * inv * inv / 2f
    }
}

/**
 * Panel tab cross-fade, incoming side (nowplaying.rs): the new panel
 * fades in over the last 65% of the switch, eased out.
 * `ease_out((w - 0.35) / 0.65)`.
 */
fun ytmRsPanelIncomingAlpha(progress: Float): Float =
    ytmRsEaseOut(((progress - 0.35f) / 0.65f).coerceIn(0f, 1f))

/**
 * Panel tab cross-fade, outgoing side (nowplaying.rs): the old panel
 * fades out over the first 55% of the switch with a smoothstep,
 * `x*x*(3-2x)` where x falls 1 -> 0 across that span.
 */
fun ytmRsPanelOutgoingAlpha(progress: Float): Float {
    val x = ((0.55f - progress) / 0.55f).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/** Incoming panel rises 18dp into place as it fades in. */
const val YTM_RS_PANEL_RISE_DP = 18f

// ---- Frame budget (ui/mod.rs repaint-on-demand states) ----

enum class YtmRsFrameState {
    PausedOrHidden, Buffering, BrowseStill, NowPlaying, LyricSweep
}

/** Repaint interval per state; 0 = draw nothing until an event. */
fun ytmRsFrameIntervalMs(state: YtmRsFrameState): Int = when (state) {
    YtmRsFrameState.PausedOrHidden -> 0
    YtmRsFrameState.Buffering -> 250
    YtmRsFrameState.BrowseStill -> 100
    YtmRsFrameState.NowPlaying -> 33
    YtmRsFrameState.LyricSweep -> 16
}

fun ytmRsFrameState(
    playing: Boolean,
    buffering: Boolean,
    lyricSweeping: Boolean,
    nowPlaying: Boolean
): YtmRsFrameState = when {
    !playing && !buffering -> YtmRsFrameState.PausedOrHidden
    buffering -> YtmRsFrameState.Buffering
    lyricSweeping -> YtmRsFrameState.LyricSweep
    nowPlaying -> YtmRsFrameState.NowPlaying
    else -> YtmRsFrameState.BrowseStill
}

// ---- Lyric clock (lyric_prefs.rs Clock, adapted) ----

/**
 * The lyrics clock: the audio position smoothed so it never steps
 * backwards while playing (the output device takes audio in blocks,
 * so the raw position jumps). Predicts from the last shown value,
 * eases toward the audio position, snaps only past 250 ms of error
 * (a seek or a stall). [speed] is how much song goes by each second.
 */
class YtmRsLyricClock {
    private var shownMs: Long = 0L
    private var wallMs: Long = 0L
    private var playing: Boolean = false
    private var started: Boolean = false

    fun tick(posMs: Long, playing: Boolean, nowMs: Long, speed: Float): Long {
        if (!playing || !this.playing || !started) {
            shownMs = posMs
        } else {
            val dtMs = max(0L, nowMs - wallMs)
            val predicted = shownMs + (dtMs * speed).toLong()
            val err = posMs - predicted
            shownMs = if (abs(err) > YTM_RS_CLOCK_SNAP_MS) {
                posMs
            } else {
                val ease = min(1.0, dtMs / 1000.0 * 6.0)
                max(shownMs, predicted + (err * ease).toLong())
            }
        }
        wallMs = nowMs
        this.playing = playing
        started = true
        return shownMs
    }

    /** A track change / hard seek restarts the clock from truth. */
    fun reset() {
        started = false
        playing = false
        shownMs = 0L
        wallMs = 0L
    }
}

/** Clock snap threshold: error past this is a seek, not jitter. */
const val YTM_RS_CLOCK_SNAP_MS = 250L

/**
 * Position extrapolated between the engine's 100 ms publishes, capped
 * at 250 ms of extrapolation (audio.rs position_smooth).
 */
fun ytmRsExtrapolatedMs(publishedMs: Long, elapsedMs: Long, speed: Float): Long {
    val extrapolated = (max(0L, elapsedMs) * speed).toLong()
    return publishedMs + min(extrapolated, YTM_RS_CLOCK_SNAP_MS)
}

/**
 * Output latency subtracted so lyrics time to what is audible, not
 * what was handed to the device: buffer + 10 ms device period +
 * limiter lookahead (audio.rs lyric_latency).
 */
fun ytmRsLyricLatencyMs(bufferMs: Long, limiterLookaheadMs: Long): Long =
    max(0L, bufferMs) + 10L + max(0L, limiterLookaheadMs)

// ---- Word sweep (karaoke.rs swipe constants) ----

/** Sweep starts 10% of the word's duration ahead of the word. */
const val YTM_RS_SWEEP_LEAD_RATIO = 0.1f

/** Sweep runs over 1.6x the word's duration. */
const val YTM_RS_SWEEP_DURATION_RATIO = 1.6f

/**
 * Sweep progress p for one word: `p = (e + dur * 0.1) / (dur * 1.6)`
 * where e is time since the word started. Before the lead window the
 * word is untouched; a degenerate word is sung from its start.
 */
fun ytmRsWordSweepP(startMs: Long, endMs: Long, posMs: Long): Float {
    val dur = endMs - startMs
    if (dur <= 0L) return if (posMs >= startMs) 1f else 0f
    val e = posMs - startMs
    if (e < -(dur * YTM_RS_SWEEP_LEAD_RATIO).toLong()) return 0f
    val p = (e + dur * YTM_RS_SWEEP_LEAD_RATIO) /
        (dur * YTM_RS_SWEEP_DURATION_RATIO)
    return p.coerceIn(0f, 1f)
}

/**
 * Gradient ramp edges (lo, hi) as fractions of the word box at sweep
 * progress [p]: lo moves -0.2 -> -0.1, hi moves 1.4 -> 1.5 in
 * karaoke.rs's letter-index space; in word-box space the lit edge is
 * the soft band between them, normalised here to the visible box so
 * the fill is a gradient, never a hard character cut.
 */
fun ytmRsSweepRamp(p: Float): Pair<Float, Float> {
    val x = p.coerceIn(0f, 1f)
    val lo = -0.2f + 0.1f * x
    val hi = 1.4f + 0.1f * x
    // Normalise the upstream ramp span onto the word box: the visible
    // lit fraction grows with p, with a soft band of 0.35 of the box.
    val lit = (x * 1.35f - 0.175f).coerceIn(-0.35f, 1f)
    return lit to (lit + 0.35f)
}

// ---- Cache budgets (images.rs / backdrop.rs / shader.rs) ----

/** Backdrop art: one 64x64 blurred texture per song. */
const val YTM_RS_BACKDROP_PX = 64

fun ytmRsBackdropBytes(): Long =
    YTM_RS_BACKDROP_PX.toLong() * YTM_RS_BACKDROP_PX.toLong() * 4L

/**
 * Frosted-glass texture bytes for one panel: dual-Kawase starting at
 * half resolution, only the panel's visible region. A full-screen
 * panel at phone size stays under 2 MB.
 */
fun ytmRsGlassTextureBytes(panelWidthPx: Int, panelHeightPx: Int): Long {
    val w = max(1, panelWidthPx / 2)
    val h = max(1, panelHeightPx / 2)
    return w.toLong() * h.toLong() * 4L
}

/** Hard texture budget with LRU eviction (images.rs). */
const val YTM_RS_TEXTURE_BUDGET_BYTES = 64L * 1024L * 1024L

/** Hard encoded-image byte budget (images.rs). */
const val YTM_RS_ENCODED_BUDGET_BYTES = 32L * 1024L * 1024L

// ---- Generation counters (audio.rs: stale loads/seeks dropped) ----

/** Monotonic generation: work stamped with an old generation is
 * dropped by construction when a newer seek/load/track lands. */
class YtmRsGeneration {
    private var current: Long = 0L

    fun next(): Long {
        current += 1L
        return current
    }

    fun isCurrent(generation: Long): Boolean = generation == current

    fun current(): Long = current
}

// ---- Phone geometry (mobile.rs) ----

/** Mini player bar height. */
const val YTM_RS_MINI_HEIGHT_DP = 64f

/** Mini cover: 48dp, 8dp corners, 12dp from the left edge. */
const val YTM_RS_MINI_COVER_DP = 48f
const val YTM_RS_MINI_COVER_RADIUS_DP = 8f

/** Thin accent progress line on the mini bar's top edge. */
const val YTM_RS_MINI_PROGRESS_DP = 2f

/** Least a finger should have to hit. */
const val YTM_RS_TOUCH_TARGET_DP = 48f

/** The player cluster under the cover/panel (PLAYER_H). */
const val YTM_RS_PLAYER_CLUSTER_DP = 268f

/** Big white circle play button diameter (72dp target). */
const val YTM_RS_PLAY_CIRCLE_DP = 68f

/** Title 21sp bold, artist 15sp, seek times 12.5sp (mobile.rs). */
const val YTM_RS_TITLE_SP = 21f
const val YTM_RS_ARTIST_SP = 15f
const val YTM_RS_TIME_SP = 12.5f
