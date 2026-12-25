package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.activeLyricIndex
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * vc265 speed rules: the ytm-rs speed mechanisms (frame-budget states,
 * tiny cached cover blur, cached lyric layout, latency-corrected
 * never-backwards lyric clock, hard cache budgets + generation
 * counters) adapted to Compose beside the Limusic look.
 *
 * Pranto's decision 2026-12-25: the app is not being sold and GPL-3.0
 * reuse is accepted, so ytm-rs code may be reused directly where it
 * fits. Its engine is Rust + egui immediate mode; none of it drops
 * into a retained Compose player, so the mechanisms are rebuilt here
 * in own Kotlin (fighting piece rebuilt, reason: language/UI model),
 * with the behaviour numbers taken from the study
 * (ytm-rs-study-2026-12-25/report.md section 4). No ytm-rs source,
 * shader, preset or asset text is copied in this file.
 *
 * Pure logic only (no Android/Compose types) so host tests pin the
 * exact functions the player surfaces call.
 */

// ---- (1) Frame-budget states: repaint on demand ----

/**
 * How much drawing a player surface may do right now.
 * [positionPollMs] is the truth-poll interval; null = do not poll
 * position at all in this state. [stateCheckMs] is a slow play-state
 * check that never touches position (paused mini bar noticing a
 * notification resume); assigning unchanged state draws nothing.
 */
enum class PlayerFrameBudget(
    val targetFps: Int,
    val positionPollMs: Long?,
    val stateCheckMs: Long? = null
) {
    /** Hidden/background: zero drawing, zero polling. */
    HIDDEN(0, null),

    /** Visible but paused: zero drawing; no position poll. */
    PAUSED(0, null, stateCheckMs = 1_000L),

    /** Buffering: a slow truth poll for the spinner/readout. */
    BUFFERING(4, 250L),

    /** Mini bar while browsing: cheap seek/readout updates. */
    BROWSING(2, 500L),

    /** Full player, no lyric word filling: medium updates. */
    PLAYER(10, 100L),

    /** Full smoothness only while a lyric word is filling. The truth
     * poll stays 100 ms; frames between polls are extrapolated by
     * [LyricsPositionClock] and redraw only the active lyric line. */
    LYRIC_FILL(60, 100L)
}

fun playerFrameBudget(
    visible: Boolean,
    playing: Boolean,
    buffering: Boolean,
    lyricWordFilling: Boolean,
    miniBar: Boolean
): PlayerFrameBudget = when {
    !visible -> PlayerFrameBudget.HIDDEN
    buffering -> PlayerFrameBudget.BUFFERING
    !playing -> PlayerFrameBudget.PAUSED
    miniBar -> PlayerFrameBudget.BROWSING
    lyricWordFilling -> PlayerFrameBudget.LYRIC_FILL
    else -> PlayerFrameBudget.PLAYER
}

// ---- (4) Latency-corrected, never-backwards lyric position clock ----

/** Extrapolation between truth polls never runs more than this far
 * ahead of the last truth, so a stalled feed freezes the sweep
 * instead of racing ahead of the voice. */
const val LYRICS_EXTRAPOLATION_CAP_MS = 250L

/** Truth further than this from the displayed position is a seek or a
 * stall recovery: snap. Inside it, jitter never moves the sweep
 * backwards — the display holds until truth catches up. */
const val LYRICS_SNAP_THRESHOLD_MS = 250L

/**
 * Named output-latency allowance subtracted from the player position
 * before lyrics see it. ExoPlayer's position already tracks the
 * rendered stream and no per-device output latency is measured yet,
 * so this ships at zero rather than a guessed lag that would make
 * wired playback late; raise it only from a measurement.
 */
const val LYRICS_OUTPUT_LATENCY_ALLOWANCE_MS = 0L

/**
 * Presentation-lead compensation (Metrolist piece, adapted): a frame
 * rendered now reaches the eye about one frame later, so while
 * playing the sweep is rendered this far ahead and lands on screen
 * when the voice is heard. Scaled by playback speed, hard-capped;
 * never applied while paused, where the sweep settles on the truth.
 */
const val LYRICS_PRESENTATION_LEAD_MS = 17L
const val LYRICS_PRESENTATION_LEAD_CAP_MS = 120L

class LyricsPositionClock(
    private val extrapolationCapMs: Long = LYRICS_EXTRAPOLATION_CAP_MS,
    private val snapThresholdMs: Long = LYRICS_SNAP_THRESHOLD_MS,
    private val outputLatencyAllowanceMs: Long = LYRICS_OUTPUT_LATENCY_ALLOWANCE_MS,
    private val presentationLeadMs: Long = LYRICS_PRESENTATION_LEAD_MS
) {
    private var anchorMs = 0L
    private var anchorNowMs = 0L
    private var playing = false
    private var speed = 1f
    private var lastDisplayMs = 0L
    private var hasTruth = false

    fun reset(positionMs: Long = 0L, nowMs: Long = 0L) {
        anchorMs = positionMs.coerceAtLeast(0L)
        anchorNowMs = nowMs
        playing = false
        speed = 1f
        lastDisplayMs = anchorMs
        hasTruth = false
    }

    /**
     * Feed one truth sample from the player. [seek] marks an explicit
     * seek (snap even when small); pausing also snaps, so the sweep
     * settles on the audible truth instead of an extrapolation.
     */
    fun onTruth(
        positionMs: Long,
        nowMs: Long,
        playing: Boolean,
        speed: Float = 1f,
        seek: Boolean = false
    ) {
        val corrected = (positionMs - outputLatencyAllowanceMs).coerceAtLeast(0L)
        val predicted = if (hasTruth) displayMs(nowMs) else corrected
        val snap = seek || !playing || !hasTruth ||
            abs(corrected - predicted) > snapThresholdMs
        anchorMs = corrected
        anchorNowMs = nowMs
        this.playing = playing
        this.speed = if (speed > 0f) speed else 1f
        hasTruth = true
        if (snap) lastDisplayMs = corrected
    }

    /** Display position at [nowMs]: extrapolated, capped, monotonic. */
    fun displayMs(nowMs: Long): Long {
        if (!hasTruth) return lastDisplayMs
        val shown = if (!playing) {
            anchorMs
        } else {
            val elapsedMs = (nowMs - anchorNowMs).coerceAtLeast(0L)
            val mediaElapsed = minOf(
                (elapsedMs * speed).toLong(),
                extrapolationCapMs
            )
            val leadMs = minOf(
                (presentationLeadMs * speed).toLong(),
                LYRICS_PRESENTATION_LEAD_CAP_MS
            ).coerceAtLeast(0L)
            anchorMs + mediaElapsed + leadMs
        }
        if (shown > lastDisplayMs) lastDisplayMs = shown
        return lastDisplayMs
    }
}

// ---- (5) Hard cache budgets + generation counters ----

/**
 * LRU cache with hard entry AND byte budgets. A single value larger
 * than the whole byte budget is rejected, never stored. Thread-safe:
 * player caches are read in composition and written after decode.
 */
class BoundedCache<K, V>(
    private val maxEntries: Int,
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes = 0L

    var evictions: Long = 0L
        private set

    val size: Int get() = synchronized(this) { map.size }
    val currentBytes: Long get() = synchronized(this) { bytes }

    fun get(key: K): V? = synchronized(this) { map[key] }

    /** True when stored; false when the value alone busts the budget. */
    fun put(key: K, value: V): Boolean = synchronized(this) {
        val valueBytes = sizeOf(value).coerceAtLeast(0L)
        map.remove(key)?.let { bytes -= sizeOf(it).coerceAtLeast(0L) }
        if (maxEntries <= 0 || valueBytes > maxBytes) return false
        map[key] = value
        bytes += valueBytes
        while (map.size > maxEntries || bytes > maxBytes) {
            val eldest = map.entries.firstOrNull() ?: break
            // The just-put entry is most-recently used, so it is only
            // eldest when it is the sole entry — already budget-checked.
            map.remove(eldest.key)
            bytes -= sizeOf(eldest.value).coerceAtLeast(0L)
            evictions++
        }
        true
    }

    fun clear() = synchronized(this) {
        map.clear()
        bytes = 0L
    }

    /** Keys eldest-first (eviction order), for tests/diagnostics. */
    fun keysSnapshot(): List<K> = synchronized(this) { map.keys.toList() }
}

/**
 * Song-change generation: work started for an older generation
 * (cover decode, palette, lyric load) is stale and must be dropped
 * instead of landing on the new song.
 */
class GenerationGate {
    private val generation = AtomicLong(0L)

    fun next(): Long = generation.incrementAndGet()
    fun current(): Long = generation.get()
    fun isCurrent(candidate: Long): Boolean = candidate == generation.get()
    fun invalidate(): Long = generation.incrementAndGet()
}

// ---- (2) Tiny blurred cover wash, bounded cover decode ----

/** The cover wash is blurred at this size once per song and stretched
 * behind the player — never a full-screen full-resolution blur. */
const val COVER_WASH_MAX_EDGE_PX = 64

/** Cover decode bound: the largest cover slot is about 360 dp wide,
 * so 1024 px covers his phone's density with headroom. */
const val ARTWORK_MAX_EDGE_PX = 1024

const val COVER_WASH_CACHE_MAX_ENTRIES = 8
const val COVER_WASH_CACHE_MAX_BYTES = 256L * 1024L
const val PALETTE_CACHE_MAX_ENTRIES = 32
const val PALETTE_CACHE_MAX_BYTES = 64L * 1024L

/** Wash bitmap size for a cover: downscale to the tiny bound,
 * preserve aspect, never upscale. */
fun coverWashSize(
    sourceWidth: Int,
    sourceHeight: Int,
    maxEdge: Int = COVER_WASH_MAX_EDGE_PX
): Pair<Int, Int> {
    if (sourceWidth <= 0 || sourceHeight <= 0) return 1 to 1
    val longest = maxOf(sourceWidth, sourceHeight)
    if (longest <= maxEdge) return sourceWidth to sourceHeight
    val scale = maxEdge.toFloat() / longest.toFloat()
    return maxOf(1, (sourceWidth * scale).roundToInt()) to
        maxOf(1, (sourceHeight * scale).roundToInt())
}

/** BitmapFactory inSampleSize (power of two) bounding a cover decode. */
fun artworkDecodeSampleSize(
    sourceWidth: Int,
    sourceHeight: Int,
    maxEdge: Int = ARTWORK_MAX_EDGE_PX
): Int {
    if (sourceWidth <= 0 || sourceHeight <= 0) return 1
    var sample = 1
    while (maxOf(sourceWidth, sourceHeight) / (sample * 2) >= maxEdge) {
        sample *= 2
    }
    // One more step when even the sampled size still busts the bound
    // by a wide margin (3000px -> sample 2 = 1500px is over 1024).
    if (maxOf(sourceWidth, sourceHeight) / sample > maxEdge && sample < 64) {
        sample *= 2
    }
    return sample
}

/**
 * Separable box blur over ARGB pixels, edge-clamped. Runs once per
 * song on the tiny wash bitmap (at most 64x64), so its cost is
 * bounded by construction; the result is cached per song.
 */
fun boxBlurArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    passes: Int = 2
): IntArray {
    if (width <= 0 || height <= 0 || pixels.size < width * height) {
        return pixels.copyOf()
    }
    if (radius <= 0 || passes <= 0) return pixels.copyOf(width * height)
    var current = pixels.copyOf(width * height)
    repeat(passes) {
        current = boxBlurPass(current, width, height, radius, horizontal = true)
        current = boxBlurPass(current, width, height, radius, horizontal = false)
    }
    return current
}

private fun boxBlurPass(
    src: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean
): IntArray {
    val out = IntArray(src.size)
    val window = radius * 2 + 1
    for (y in 0 until height) {
        for (x in 0 until width) {
            var a = 0; var r = 0; var g = 0; var b = 0
            for (offset in -radius..radius) {
                val sx = if (horizontal) (x + offset).coerceIn(0, width - 1) else x
                val sy = if (horizontal) y else (y + offset).coerceIn(0, height - 1)
                val px = src[sy * width + sx]
                a += (px ushr 24) and 0xFF
                r += (px ushr 16) and 0xFF
                g += (px ushr 8) and 0xFF
                b += px and 0xFF
            }
            out[y * width + x] =
                ((a / window) shl 24) or ((r / window) shl 16) or
                    ((g / window) shl 8) or (b / window)
        }
    }
    return out
}

// ---- (3) Cached lyric layout, visible-line sweep ----

data class LyricWordLayout(
    val text: String,
    val startMs: Long,
    /** Sweep boundary: the word's own end, else the next word's
     * start, else the next line's start, else start+1 (the same
     * fallback the renderer has always used; never an estimated
     * timing presented as the source's). */
    val endMs: Long,
    val charStart: Int,
    val charEnd: Int
)

data class LyricLineLayout(
    val index: Int,
    val text: String,
    val words: List<LyricWordLayout>,
    val estimatedBytes: Long,
    /** vc270: the line's own interval, so a line-synced line
     * (no word timings — most sources) sweeps across its
     * interval in every style, not only word-timed lines. */
    val startMs: Long? = null,
    val nextStartMs: Long? = null
)

/** Build the per-song layout once: word char ranges in the rendered
 * line text, so a frame only moves the fill edge — no re-shape,
 * re-wrap or string rebuild per frame. */
fun buildLyricLineLayouts(lines: List<LyricLine>): List<LyricLineLayout> =
    lines.mapIndexed { index, line ->
        val words = line.words.orEmpty()
        var charCursor = 0
        val wordLayouts = words.mapIndexed { wordIndex, word ->
            val end = word.endMs
                ?: words.getOrNull(wordIndex + 1)?.startMs
                ?: lines.getOrNull(index + 1)?.timeMs
                ?: (word.startMs + 1L)
            val layout = LyricWordLayout(
                text = word.text,
                startMs = word.startMs,
                endMs = maxOf(end, word.startMs),
                charStart = charCursor,
                charEnd = charCursor + word.text.length
            )
            charCursor += word.text.length
            layout
        }
        LyricLineLayout(
            index = index,
            text = if (words.isEmpty()) line.text else words.joinToString("") { it.text },
            words = wordLayouts,
            estimatedBytes = 64L + line.text.length * 2L + wordLayouts.size * 48L,
            startMs = line.timeMs,
            nextStartMs = lines.getOrNull(index + 1)?.timeMs
        )
    }

/** Stable identity of one song's lyrics for cache keying. */
fun lyricSongKey(lines: List<LyricLine>): String {
    var hash = lines.size.toLong()
    for (line in lines) {
        hash = hash * 31L + (line.timeMs ?: -1L)
        hash = hash * 31L + line.text.hashCode()
        hash = hash * 31L + (line.words?.size ?: 0)
    }
    return "lyrics-${lines.size}-$hash"
}

/** Text-size bucket (0.05 steps) so tiny scale jitter shares a layout. */
fun lyricTextScaleBucket(scale: Float): Int = (scale * 20f).roundToInt()

data class LyricLayoutKey(
    val songKey: String,
    val widthPx: Int,
    val textScaleBucket: Int
)

/**
 * Bounded per-song lyric layout cache, keyed by song/width/text-size.
 * Rotation or an Aa change builds one new layout; the old one is
 * evicted by budget, not kept forever.
 */
class LyricLayoutCache(
    maxEntries: Int = 4,
    maxBytes: Long = 2L * 1024L * 1024L
) {
    private val cache = BoundedCache<LyricLayoutKey, List<LyricLineLayout>>(
        maxEntries = maxEntries,
        maxBytes = maxBytes,
        sizeOf = { layouts -> layouts.sumOf { it.estimatedBytes } }
    )

    var builds: Long = 0L
        private set
    var hits: Long = 0L
        private set

    val size: Int get() = cache.size
    val currentBytes: Long get() = cache.currentBytes

    /** The layout and whether it was a cache hit. */
    fun getOrBuild(
        key: LyricLayoutKey,
        lines: List<LyricLine>
    ): Pair<List<LyricLineLayout>, Boolean> {
        cache.get(key)?.let {
            hits++
            return it to true
        }
        val built = buildLyricLineLayouts(lines)
        builds++
        cache.put(key, built)
        return built to false
    }
}

/**
 * Fractional character position of the sweep fill edge in [layout] at
 * [positionMs]: 0 before the first word, charEnd after the last,
 * proportional inside the word being sung. The renderer maps this to
 * an x coordinate through the line's cached text layout and clips
 * the lit copy there — sub-word fill with no per-frame text work.
 */
fun lyricSweepCharPosition(layout: LyricLineLayout, positionMs: Long): Float {
    val words = layout.words
    if (words.isEmpty()) {
        // vc270 line-synced sweep: fill travels the line's own
        // interval [start, next start). Last line fills fully.
        val start = layout.startMs ?: return 0f
        if (positionMs < start) return 0f
        val next = layout.nextStartMs ?: return layout.text.length.toFloat()
        if (next <= start) return layout.text.length.toFloat()
        val fraction = (positionMs - start).toFloat() / (next - start).toFloat()
        return fraction.coerceIn(0f, 1f) * layout.text.length
    }
    var edge = 0f
    for (word in words) {
        when {
            positionMs < word.startMs -> return edge
            positionMs >= word.endMs -> edge = word.charEnd.toFloat()
            else -> {
                val span = (word.endMs - word.startMs).coerceAtLeast(1L)
                val fraction = (positionMs - word.startMs).toFloat() / span.toFloat()
                return word.charStart +
                    fraction.coerceIn(0f, 1f) * (word.charEnd - word.charStart)
            }
        }
    }
    return edge
}

/** True while a word of the active line is actually filling — the
 * only state allowed full frame rate. */
fun lyricWordFillingAt(lines: List<LyricLine>, positionMs: Long): Boolean {
    val index = activeLyricIndex(lines, positionMs)
    if (index < 0) return false
    val words = lines[index].words ?: return false
    for (wordIndex in words.indices) {
        val word = words[wordIndex]
        val end = word.endMs
            ?: words.getOrNull(wordIndex + 1)?.startMs
            ?: lines.getOrNull(index + 1)?.timeMs
            ?: (word.startMs + 1L)
        if (positionMs >= word.startMs && positionMs < end) return true
    }
    return false
}

/** Next word start after [positionMs], so the frame ticker can sleep
 * until a fill actually begins instead of spinning. */
fun nextLyricWordStartMs(lines: List<LyricLine>, positionMs: Long): Long? {
    var best: Long? = null
    for (line in lines) {
        val words = line.words ?: continue
        for (word in words) {
            if (word.startMs > positionMs &&
                (best == null || word.startMs < best)
            ) {
                best = word.startMs
            }
        }
    }
    return best
}
