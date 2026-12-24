package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.WidgetFaceTone
import com.drdisagree.teledrive.domain.model.WidgetPlacement

/**
 * Pure logic for the transfer-widget family (Clean Card, Capsule,
 * Pranto Island): the sixteen preset colours, face tones, honest
 * counts, plain-words headlines, the Island's dot/announce/live/
 * done states, and the drag/snap geometry. Everything here is
 * decided without Compose so the worst cases (huge counts, long
 * stage words, every colour on every face) are pinned by tests.
 *
 * Ported from the PC/shared family (slice D, 2026-12-24). The one
 * deliberate difference: the summary facts carry Android's batch
 * count percent (vc234: done/total items, never the unfinished-
 * only byte ratio that sat at 0% through most of a large batch),
 * while byte totals remain for the ETA and the panel totals line.
 */

/** One preset colour: plain name plus ARGB. */
data class WidgetPresetColour(val name: String, val argb: Int)

/**
 * The sixteen presets in the approved order (colour mock
 * 2026-12-24). Index is what [WidgetColourSpec.preset] stores;
 * never reorder — saved choices point at these positions.
 */
val WIDGET_PRESET_COLOURS: List<WidgetPresetColour> = listOf(
    WidgetPresetColour("Orange", 0xFFF97316.toInt()),
    WidgetPresetColour("Amber", 0xFFF59E0B.toInt()),
    WidgetPresetColour("Yellow", 0xFFEAB308.toInt()),
    WidgetPresetColour("Lime", 0xFF84CC16.toInt()),
    WidgetPresetColour("Green", 0xFF16A34A.toInt()),
    WidgetPresetColour("Teal", 0xFF0D9488.toInt()),
    WidgetPresetColour("Cyan", 0xFF0891B2.toInt()),
    WidgetPresetColour("Blue", 0xFF2563EB.toInt()),
    WidgetPresetColour("Indigo", 0xFF4F46E5.toInt()),
    WidgetPresetColour("Purple", 0xFF9333EA.toInt()),
    WidgetPresetColour("Pink", 0xFFDB2777.toInt()),
    WidgetPresetColour("Red", 0xFFDC2626.toInt()),
    WidgetPresetColour("Brown", 0xFF92400E.toInt()),
    WidgetPresetColour("Slate", 0xFF475569.toInt()),
    WidgetPresetColour("Black", 0xFF1C1917.toInt()),
    WidgetPresetColour("White", 0xFFFFFFFF.toInt())
)

/** The accent colour a spec resolves to (own colour or preset). */
fun widgetAccentArgb(spec: WidgetColourSpec): Int =
    if (spec.preset < 0) {
        if (spec.customArgb != 0) {
            spec.customArgb
        } else {
            WIDGET_PRESET_COLOURS[7].argb
        }
    } else {
        WIDGET_PRESET_COLOURS[spec.preset.coerceIn(0, 15)].argb
    }

/** The fade's second colour, or the accent itself when no fade. */
fun widgetFadeArgb(spec: WidgetColourSpec): Int =
    if (spec.fadeArgb != 0) spec.fadeArgb else widgetAccentArgb(spec)

fun widgetHasFade(spec: WidgetColourSpec): Boolean =
    spec.fadeArgb != 0 && spec.fadeArgb != widgetAccentArgb(spec)

/** Resolved face colours as ARGB ints (Compose-free, testable). */
data class WidgetFaceColours(
    val faceArgb: Int,
    val textArgb: Int,
    val mutedArgb: Int,
    val accentArgb: Int,
    val fadeArgb: Int,
    val darkFace: Boolean,
    /** Gradient partner of [faceArgb] (two-colour fade paints
     *  the whole face, not just a chip). Equals [faceArgb]
     *  when no fade is chosen. */
    val faceFadeArgb: Int = faceArgb
)

/**
 * vc263: the chosen colour PAINTS the face. Light tone mixes the
 * colour into white, dark tone mixes it into near-black, and a
 * two-colour fade gradients the whole face between the two
 * tints. Words are chosen (and the tint deepened if needed) for
 * WCAG AA contrast on both gradient ends; the ring/bar accent
 * is pushed until it reads against the painted face. AUTO
 * follows the app theme. A white/black preset accent on a
 * same-tone face would vanish, so the accent is nudged to a
 * readable slate/near-white in that one clash (face choice wins).
 */
fun widgetFaceColours(
    spec: WidgetColourSpec,
    appDarkTheme: Boolean
): WidgetFaceColours {
    val darkFace = when (spec.tone) {
        WidgetFaceTone.AUTO -> appDarkTheme
        WidgetFaceTone.LIGHT -> false
        WidgetFaceTone.DARK -> true
    }
    var accent = widgetAccentArgb(spec)
    var fade = widgetFadeArgb(spec)
    if (!darkFace && accent == 0xFFFFFFFF.toInt()) {
        accent = 0xFF475569.toInt()
        if (fade == 0xFFFFFFFF.toInt()) fade = accent
    }
    if (darkFace && accent == 0xFF1C1917.toInt()) {
        accent = 0xFFF8FAFC.toInt()
        if (fade == 0xFF1C1917.toInt()) fade = accent
    }
    val base = if (darkFace) 0xFF10141B.toInt() else 0xFFFFFFFF.toInt()
    val darkText = 0xFF14202E.toInt()
    val lightText = 0xFFF3F6FB.toInt()
    // Deepen the tint toward the base until words read at AA on
    // both gradient ends. Starts visibly painted; only extreme
    // colours (yellow on light, white on dark) need extra steps.
    var mix = if (darkFace) 0.66f else 0.76f
    var face = mixArgb(accent, base, mix)
    var faceFade = mixArgb(fade, base, mix)
    fun bestTextContrast(): Double = maxOf(
        minOf(
            contrastRatioArgb(darkText, face),
            contrastRatioArgb(darkText, faceFade)
        ),
        minOf(
            contrastRatioArgb(lightText, face),
            contrastRatioArgb(lightText, faceFade)
        )
    )
    while (bestTextContrast() < 4.5 && mix < 0.97f) {
        mix += 0.05f
        face = mixArgb(accent, base, mix)
        faceFade = mixArgb(fade, base, mix)
    }
    val text = if (
        minOf(
            contrastRatioArgb(darkText, face),
            contrastRatioArgb(darkText, faceFade)
        ) >= minOf(
            contrastRatioArgb(lightText, face),
            contrastRatioArgb(lightText, faceFade)
        )
    ) {
        darkText
    } else {
        lightText
    }
    // Muted words: text softened toward the face, kept readable.
    var mutedMix = 0.34f
    var muted = mixArgb(text, face, mutedMix)
    while (
        minOf(
            contrastRatioArgb(muted, face),
            contrastRatioArgb(muted, faceFade)
        ) < 3.0 && mutedMix > 0.05f
    ) {
        mutedMix -= 0.06f
        muted = mixArgb(text, face, mutedMix)
    }
    // Ring/bar accent must read against the painted face.
    val pushTarget = if (darkFace) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    var readableAccent = accent
    var steps = 0
    while (contrastRatioArgb(readableAccent, face) < 2.8 && steps < 10) {
        readableAccent = mixArgb(readableAccent, pushTarget, 0.14f)
        steps++
    }
    var readableFade = fade
    steps = 0
    while (contrastRatioArgb(readableFade, faceFade) < 2.8 && steps < 10) {
        readableFade = mixArgb(readableFade, pushTarget, 0.14f)
        steps++
    }
    return WidgetFaceColours(
        faceArgb = face,
        textArgb = text,
        mutedArgb = muted,
        accentArgb = readableAccent,
        fadeArgb = readableFade,
        darkFace = darkFace,
        faceFadeArgb = faceFade
    )
}

/**
 * The plain facts every widget face renders, mapped by the
 * platform shell from its own transfer summary. Counts are exact
 * (database aggregates on Android), never capped-list sizes.
 *
 * [progress] is the batch count fraction (done / total items)
 * and [hasProgress] says whether a percent means anything right
 * now — idle shows no percent, never a stale 100%.
 * [activeCount] is running + queued (work in motion or lined
 * up); [runningCount] is only rows actually running.
 */
data class WidgetSummaryFacts(
    val activeCount: Int = 0,
    val runningCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    /** Finished in the current batch (the done chip / All done). */
    val doneCount: Int = 0,
    val uploadingRunning: Int = 0,
    val downloadingRunning: Int = 0,
    val progress: Float = 0f,
    val hasProgress: Boolean = false,
    /** Unfinished byte totals (queue included) for ETA/totals. */
    val transferredBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSecond: Long = 0,
    val uploadSpeedBytesPerSecond: Long = 0,
    val downloadSpeedBytesPerSecond: Long = 0,
    /** Plain stage word ("Preparing…") while no bytes move. */
    val stageLabel: String? = null
) {
    val percent: Int get() = (progress.coerceIn(0f, 1f) * 100).toInt()
    val anyCancellable: Boolean
        get() = activeCount > 0 || pausedCount > 0
}

/**
 * Honest counts, one consistent set on every face: active means
 * actually running (never queued work dressed as running),
 * waiting is the queue, done/failed/paused are their own facts.
 */
data class WidgetCounts(
    val active: Int,
    val waiting: Int,
    val done: Int,
    val failed: Int,
    val paused: Int
)

fun widgetCounts(facts: WidgetSummaryFacts): WidgetCounts = WidgetCounts(
    active = facts.runningCount,
    waiting = facts.queuedCount,
    done = facts.doneCount,
    failed = facts.failedCount,
    paused = facts.pausedCount
)

/** Chips for the Clean Card: only facts that exist, labelled. */
fun widgetChips(facts: WidgetSummaryFacts): List<String> {
    val counts = widgetCounts(facts)
    return buildList {
        if (counts.active > 0) add("${counts.active} active")
        if (counts.waiting > 0) add("${counts.waiting} waiting")
        if (counts.paused > 0) add("${counts.paused} paused")
        if (counts.done > 0) add("${counts.done} done")
        if (counts.failed > 0) add("${counts.failed} failed")
    }
}

/** Seconds left at the live speed, or null when unknowable. */
fun widgetEtaSeconds(facts: WidgetSummaryFacts): Long? {
    val speed = facts.speedBytesPerSecond
    val remaining = facts.totalBytes - facts.transferredBytes
    if (speed <= 0 || remaining <= 0) return null
    return (remaining + speed - 1) / speed
}

/** Plain-words time left: "about 40 sec left", never "00:00:40". */
fun etaPlainWords(seconds: Long?): String? = when {
    seconds == null -> null
    seconds < 5 -> "almost done"
    seconds < 60 -> "about $seconds sec left"
    seconds < 3600 -> {
        val minutes = (seconds + 30) / 60
        if (minutes <= 1L) "about 1 min left" else "about $minutes min left"
    }
    else -> {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        if (minutes == 0L) {
            "about $hours h left"
        } else {
            "about $hours h $minutes min left"
        }
    }
}

/** What kind of moment the widgets are describing. */
enum class WidgetMoment {
    UPLOADING,
    DOWNLOADING,
    BOTH_WAYS,
    WAITING_STAGE,
    WAITING_QUEUE,
    PAUSED,
    ALL_DONE,
    FAILED,
    IDLE
}

fun widgetMoment(facts: WidgetSummaryFacts): WidgetMoment = when {
    facts.uploadingRunning > 0 && facts.downloadingRunning > 0 ->
        WidgetMoment.BOTH_WAYS
    facts.uploadingRunning > 0 -> WidgetMoment.UPLOADING
    facts.downloadingRunning > 0 -> WidgetMoment.DOWNLOADING
    facts.stageLabel != null && facts.activeCount > 0 ->
        WidgetMoment.WAITING_STAGE
    facts.queuedCount > 0 -> WidgetMoment.WAITING_QUEUE
    facts.pausedCount > 0 -> WidgetMoment.PAUSED
    facts.failedCount > 0 && facts.activeCount == 0 ->
        WidgetMoment.FAILED
    facts.doneCount > 0 && facts.activeCount == 0 ->
        WidgetMoment.ALL_DONE
    else -> WidgetMoment.IDLE
}

/** Title + one plain subtitle line for a face. */
data class WidgetHeadline(val title: String, val subtitle: String)

/**
 * Headline words. [speedLabel] and [etaLabel] are pre-formatted
 * by the caller; the title names the direction and the chips
 * carry the exact counts — no invented number.
 */
fun widgetHeadline(
    facts: WidgetSummaryFacts,
    speedLabel: String?,
    etaLabel: String?
): WidgetHeadline {
    val counts = widgetCounts(facts)
    val percent = "${facts.percent}%"
    fun movingSubtitle(): String = listOfNotNull(
        percent.takeIf { facts.hasProgress },
        speedLabel,
        etaLabel
    ).joinToString(" · ").ifEmpty { "Starting…" }
    return when (widgetMoment(facts)) {
        WidgetMoment.UPLOADING ->
            WidgetHeadline("Uploading", movingSubtitle())
        WidgetMoment.DOWNLOADING ->
            WidgetHeadline("Downloading", movingSubtitle())
        WidgetMoment.BOTH_WAYS ->
            WidgetHeadline("Upload + Download", movingSubtitle())
        WidgetMoment.WAITING_STAGE -> WidgetHeadline(
            title = facts.stageLabel ?: "Waiting…",
            subtitle = if (facts.hasProgress) {
                "Starts again by itself · $percent"
            } else {
                "Starts again by itself"
            }
        )
        WidgetMoment.WAITING_QUEUE -> WidgetHeadline(
            title = "Waiting to start",
            subtitle = "${counts.waiting} waiting · starts by itself"
        )
        WidgetMoment.PAUSED -> WidgetHeadline(
            title = "Paused",
            subtitle = if (facts.hasProgress) {
                "$percent · tap play to continue"
            } else {
                "Tap play to continue"
            }
        )
        WidgetMoment.ALL_DONE -> WidgetHeadline(
            title = "All done",
            subtitle = "${counts.done} done · nothing waiting"
        )
        WidgetMoment.FAILED -> WidgetHeadline(
            title = if (counts.failed == 1) {
                "1 file could not finish"
            } else {
                "${counts.failed} files could not finish"
            },
            subtitle = if (counts.done > 0) {
                "${counts.done} done · tap Retry for the ${counts.failed}"
            } else {
                "Tap Retry to try again"
            }
        )
        WidgetMoment.IDLE -> WidgetHeadline(
            title = "Transfers",
            subtitle = "Nothing moving right now"
        )
    }
}

/** Pranto Island faces: dot at rest, stretch to announce, live
 *  pill while work moves, All done, then melt back to the dot. */
enum class IslandFace {
    DOT,
    ANNOUNCE,
    LIVE,
    DONE,
    PANEL
}

/**
 * Island state machine as a pure decision. [announceUntilMs] is
 * set when activity starts (stretch announcement), [doneUntilMs]
 * when the last work finishes (All done, then melt). A paused
 * or failed set is not "activity": the island rests as a dot
 * with the panel one tap away, it does not nag.
 */
fun islandFace(
    facts: WidgetSummaryFacts,
    panelOpen: Boolean,
    announceUntilMs: Long,
    doneUntilMs: Long,
    nowMs: Long
): IslandFace = when {
    panelOpen -> IslandFace.PANEL
    facts.activeCount > 0 && nowMs < announceUntilMs ->
        IslandFace.ANNOUNCE
    facts.activeCount > 0 -> IslandFace.LIVE
    nowMs < doneUntilMs && facts.doneCount > 0 -> IslandFace.DONE
    else -> IslandFace.DOT
}

/**
 * Activity start = work appeared where there was none. Used to
 * stretch-announce once, not on every count change.
 */
fun activityStarted(previousActive: Int, currentActive: Int): Boolean =
    previousActive == 0 && currentActive > 0

/** Work finished = active emptied into done (not into pause). */
fun activityFinished(
    previousActive: Int,
    currentActive: Int,
    doneCount: Int
): Boolean = previousActive > 0 && currentActive == 0 && doneCount > 0

/**
 * Words appear only when the shape has settled (Calm Fade /
 * Calm Grow sequencing): text alpha stays 0 through the first
 * half of the morph, then fades in over the rest.
 */
fun settledTextAlpha(expansionProgress: Float): Float {
    val progress = expansionProgress.coerceIn(0f, 1f)
    return ((progress - 0.55f) / 0.45f).coerceIn(0f, 1f)
}

/**
 * Where a hidden widget tucks: the nearest corner of the
 * content area, from its resting anchor. The corner tab sits
 * there; one tap returns the widget to its anchor. Hiding
 * never touches the transfer itself.
 */
fun tuckedCorner(placement: WidgetPlacement): Pair<Float, Float> =
    (if (placement.centreX < 0.5f) 0f else 1f) to
        (if (placement.centreY < 0.5f) 0f else 1f)

/**
 * Panel width: spacious, capped at 480dp, always leaving side
 * margins inside the safe rect (vc263: min(480, safe - 32)).
 */
fun widgetPanelWidthDp(contentWidthDp: Float): Float =
    minOf(480f, (contentWidthDp - 32f).coerceAtLeast(240f))

/** Clean Card active width: capped card, never a full-width bar. */
fun cleanCardWidthDp(contentWidthDp: Float): Float =
    minOf(340f, (contentWidthDp - 32f).coerceAtLeast(240f))

/** Capsule / Island active pill width: content-width, capped. */
fun pillWidthDp(contentWidthDp: Float): Float =
    minOf(300f, (contentWidthDp - 32f).coerceAtLeast(220f))

/**
 * Which widgets may paint right now. The host gate (master
 * switch, viewer open, preferences loaded) is the caller's;
 * this adds the per-widget enabled set. Hidden widgets paint
 * only their corner tab.
 */
fun visibleWidgetKinds(
    gateOpen: Boolean,
    enabled: Set<TransferWidgetKind>
): Set<TransferWidgetKind> = if (gateOpen) enabled else emptySet()

enum class WidgetDragOutcome {
    TAP,
    PERSIST,
    RESTORE,
    NONE
}

/**
 * Click-vs-drag by slop, persist exactly once, cancel restores —
 * the phantom-drag defences, as pure logic. A second [finish]
 * (release and cancel racing) does nothing.
 */
class WidgetDragTracker(
    private val startX: Float,
    private val startY: Float,
    private val slopPx: Float = 16f
) {
    var moved: Boolean = false
        private set
    private var finished = false

    /** True once the drag is live (past slop). */
    fun move(x: Float, y: Float): Boolean {
        if (!moved &&
            kotlin.math.abs(x - startX) + kotlin.math.abs(y - startY) > slopPx
        ) {
            moved = true
        }
        return moved
    }

    fun finish(cancelled: Boolean): WidgetDragOutcome {
        if (finished) return WidgetDragOutcome.NONE
        finished = true
        return when {
            cancelled && moved -> WidgetDragOutcome.RESTORE
            cancelled -> WidgetDragOutcome.NONE
            moved -> WidgetDragOutcome.PERSIST
            else -> WidgetDragOutcome.TAP
        }
    }
}

/**
 * 1:1 drag offset from a pointer position reported in the dragged
 * surface's LOCAL coordinates. The surface is translated by the
 * offset itself, so local = screen - translation: feeding the
 * local position straight back made the surface chase the pointer
 * at half speed. Rebuilding the screen position first — local +
 * current translation — makes it follow the pointer exactly.
 */
fun dragOffsetFromLocal(
    start: Float,
    grabLocal: Float,
    currentLocal: Float,
    currentTranslation: Float,
    min: Float,
    max: Float
): Float = (start + (currentLocal + currentTranslation) - (grabLocal + start))
    .coerceIn(min, max.coerceAtLeast(min))

/** Centre fraction of the container for a top-left [offset]. */
fun widgetCentreFraction(
    offset: Float, size: Float, container: Float
): Float = if (container <= 0f) {
    0.5f
} else {
    ((offset + size / 2f) / container).coerceIn(0f, 1f)
}

/** Top-left offset that centres a widget on [centreFraction]. */
fun widgetOffsetForCentre(
    centreFraction: Float,
    container: Float,
    size: Float,
    margin: Float
): Float {
    val max = (container - size - margin).coerceAtLeast(margin)
    return (centreFraction.coerceIn(0f, 1f) * container - size / 2f)
        .coerceIn(margin, max)
}

/** Snapped top-left offset: nearest edge wins, other axis clamped. */
fun snapWidgetOffsetToNearestEdge(
    offsetX: Float,
    offsetY: Float,
    width: Float,
    height: Float,
    containerWidth: Float,
    containerHeight: Float,
    margin: Float
): Pair<Float, Float> {
    val maxX = (containerWidth - width - margin)
        .coerceAtLeast(margin)
    val maxY = (containerHeight - height - margin)
        .coerceAtLeast(margin)
    val centreX = offsetX + width / 2f
    val centreY = offsetY + height / 2f
    val distances = listOf(
        centreX, containerWidth - centreX,
        centreY, containerHeight - centreY
    )
    return when (distances.indices.minByOrNull { distances[it] }) {
        0 -> margin to offsetY.coerceIn(margin, maxY)
        1 -> maxX to offsetY.coerceIn(margin, maxY)
        2 -> offsetX.coerceIn(margin, maxX) to margin
        else -> offsetX.coerceIn(margin, maxX) to maxY
    }
}

fun encodeWidgetAnchor(centreX: Float, centreY: Float): String =
    "${centreX.coerceIn(0f, 1f)},${centreY.coerceIn(0f, 1f)}"

/** "xFraction,yFraction" or null when absent/malformed. */
fun decodeWidgetAnchor(saved: String): Pair<Float, Float>? {
    val parts = saved.split(',').mapNotNull { it.toFloatOrNull() }
    if (parts.size != 2) return null
    if (!parts[0].isFinite() || !parts[1].isFinite()) return null
    return parts[0].coerceIn(0f, 1f) to parts[1].coerceIn(0f, 1f)
}

/**
 * Prefs-echo guard: adopt an incoming persisted anchor only
 * while resting (never dragged, or resting exactly at the last
 * persisted value). Our own persist echo and late emissions
 * never move a widget the user just placed.
 */
fun widgetAnchorOnPersistedEmission(
    current: Pair<Float, Float>?,
    lastPersisted: String?,
    incoming: String,
    userMoved: Boolean
): Pair<Float, Float>? {
    val decoded = decodeWidgetAnchor(incoming)
        ?: return current
    if (incoming == lastPersisted) return current
    val restingAtPersisted = current != null &&
        lastPersisted != null &&
        decodeWidgetAnchor(lastPersisted) == current
    return if (!userMoved || restingAtPersisted) decoded else current
}
