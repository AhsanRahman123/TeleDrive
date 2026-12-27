package com.drdisagree.teledrive.presentation.island

/**
 * vc271 island core (SOLID-PLAN slice 2): pure activity model,
 * priority/preferred resolution, satellite bubble, mode machine
 * and the clamped customization settings object. No Compose, no
 * Android — unit-tested directly. Android-only file; PC island
 * is a later round and must not import this.
 */

enum class IslandActivityKind(val priority: Int) {
    FINISH_ALERT(90),
    MEDIA(60),
    TRANSFERS(50),
    SLEEP_TIMER(40)
}

enum class IslandMode { HIDDEN, COMPACT, WIDE, EXPANDED }

data class IslandActivity(
    val kind: IslandActivityKind,
    val arrivedAtMillis: Long = 0L
)

data class IslandResolution(
    val mode: IslandMode,
    /** Activity shown in the pill / card. Null when HIDDEN. */
    val primary: IslandActivityKind?,
    /** Second activity in the satellite bubble, if any. */
    val bubble: IslandActivityKind?,
    /** Page order for dots + sideways swipe in the card. */
    val pages: List<IslandActivityKind>
)

/**
 * Resolve what the island shows. Rules (plan): finish/alert
 * transient pre-empts; otherwise the user's last tapped activity
 * (preferred) wins while it is still live; then priority; then
 * arrival. The runner-up becomes the satellite bubble when the
 * bubble is enabled. Sleep timer rides with media and never
 * takes the pill alone.
 */
fun resolveIsland(
    activities: List<IslandActivity>,
    preferred: IslandActivityKind? = null,
    expanded: Boolean = false,
    bubbleEnabled: Boolean = true,
    mediaEnabled: Boolean = true,
    transfersEnabled: Boolean = true
): IslandResolution {
    val live = activities
        .filter { activity ->
            when (activity.kind) {
                IslandActivityKind.MEDIA -> mediaEnabled
                IslandActivityKind.TRANSFERS -> transfersEnabled
                else -> true
            }
        }
        .distinctBy { it.kind }
    val pillCandidates = live.filter {
        it.kind != IslandActivityKind.SLEEP_TIMER
    }
    if (pillCandidates.isEmpty()) {
        return IslandResolution(IslandMode.HIDDEN, null, null, emptyList())
    }
    val alert = pillCandidates.firstOrNull {
        it.kind == IslandActivityKind.FINISH_ALERT
    }
    val sorted = pillCandidates.sortedWith(
        compareByDescending<IslandActivity> { it.kind.priority }
            .thenBy { it.arrivedAtMillis }
    )
    val primary = when {
        alert != null -> alert.kind
        preferred != null && pillCandidates.any { it.kind == preferred } ->
            preferred
        else -> sorted.first().kind
    }
    val pages = buildList {
        add(primary)
        sorted.forEach { if (it.kind != primary) add(it.kind) }
    }.filter { it != IslandActivityKind.FINISH_ALERT || it == primary }
    // vc273 extra 9: satellite bubble REMOVED — one island.
    // bubbleEnabled is kept only so old stored settings and
    // imports still parse; it never produces a bubble again.
    @Suppress("UNUSED_EXPRESSION") bubbleEnabled
    val bubble: IslandActivityKind? = null
    val mode = when {
        expanded -> IslandMode.EXPANDED
        primary == IslandActivityKind.FINISH_ALERT -> IslandMode.WIDE
        else -> IslandMode.COMPACT
    }
    return IslandResolution(mode, primary, bubble, pages)
}

/** Next page for a sideways swipe; wraps, never sticks. */
fun islandSwipePage(
    pages: List<IslandActivityKind>,
    current: IslandActivityKind,
    forward: Boolean
): IslandActivityKind {
    if (pages.size < 2) return current
    val index = pages.indexOf(current).coerceAtLeast(0)
    val next = if (forward) {
        (index + 1) % pages.size
    } else {
        (index - 1 + pages.size) % pages.size
    }
    return pages[next]
}

enum class IslandAppearance { WHITE, LIGHT, MATERIAL, AMOLED, CUSTOM }

/**
 * Customization subset (approved choice). Every value clamps on
 * construction through [clamped] — a slider, an imported file or
 * a stale stored value can never push the island into the notch
 * or header: vertical offset range is inside reserved space only.
 */
data class IslandSettings(
    val appearance: IslandAppearance = IslandAppearance.WHITE,
    val pillWidthDp: Float = 220f,
    val backgroundArgb: Long = 0xFFFFFFFFL,
    val tintArgb: Long = 0xFFE8EAF6L,
    val accentArgb: Long = 0xFF3F51B5L,
    val textArgb: Long = 0xFF111111L,
    val outlineArgb: Long = 0xFFBDBDBDL,
    val preferredPage: String = "media",
    val settingsVersion: Int = 2,
    val albumTint: Boolean = true,
    val pillThicknessDp: Float = 48f,
    val cardMarginDp: Float = 12f,
    val cornerRadiusDp: Float = 28f,
    val verticalOffsetDp: Float = 6f,
    val bouncePercent: Float = 32f,
    val speedMultiplier: Float = 1f,
    val autoCollapseSeconds: Int = 8,
    val bubbleEnabled: Boolean = false,
    // vc273: liquid transparency (cheap alpha, no blur),
    // expanded-card size, per-element colours, recents.
    val opacityPercent: Float = 100f,
    val cardWidthPercent: Float = 100f,
    val cardScalePercent: Float = 100f,
    val dotArgb: Long = 0xFF111111L,
    val progressArgb: Long = 0xFF3F51B5L,
    val buttonsArgb: Long = 0xFF3F51B5L,
    val recentColorsCsv: String = "",
    val hapticsEnabled: Boolean = true,
    val hideInLandscape: Boolean = false,
    val mediaActivityEnabled: Boolean = true,
    val transfersActivityEnabled: Boolean = true,
    val sleepTimerEnabled: Boolean = true
) {
    fun clamped(): IslandSettings = copy(
        pillThicknessDp = pillThicknessDp.coerceIn(40f, 60f),
        pillWidthDp = pillWidthDp.coerceIn(140f, 320f),
        cardMarginDp = cardMarginDp.coerceIn(10f, 24f),
        cornerRadiusDp = cornerRadiusDp.coerceIn(12f, 40f),
        // Notch-safe: reserved space starts below status bar +
        // notch; offset only moves inside it, never above.
        verticalOffsetDp = verticalOffsetDp.coerceIn(0f, 24f),
        bouncePercent = bouncePercent.coerceIn(0f, 90f),
        speedMultiplier = speedMultiplier.coerceIn(0.5f, 2.5f),
        autoCollapseSeconds = autoCollapseSeconds.coerceIn(0, 60),
        opacityPercent = opacityPercent.coerceIn(35f, 100f),
        cardWidthPercent = cardWidthPercent.coerceIn(55f, 100f),
        cardScalePercent = cardScalePercent.coerceIn(60f, 100f),
        bubbleEnabled = false
    )

    /** Recent picker colours, most recent first. */
    val recentColors: List<Long>
        get() = recentColorsCsv.split(',')
            .mapNotNull { it.trim().toLongOrNull() }

    fun withRecent(color: Long): IslandSettings = copy(
        recentColorsCsv = islandPushRecent(recentColors, color)
            .joinToString(",")
    )

    /**
     * Spring damping from bounce (vc273 point 2): extremes
     * must FEEL different. 0% = critically damped (no
     * overshoot at all); 90% = damping 0.235, a clear visible
     * overshoot like Material Island's resting spring.
     * vc272 clamped at 0.35 and the morph read the same.
     */
    val dampingRatio: Float
        get() = (1f - bouncePercent.coerceIn(0f, 90f) / 100f * 0.85f)
            .coerceIn(0.2f, 1f)

    /**
     * Spring stiffness from speed (vc273 point 2): exponential
     * map so the ends are unmistakable — 0.5x is a slow soft
     * morph (~105), 1x is the reference 380, 2.5x snaps
     * (~1950). vc272's linear 190..950 read as one speed.
     */
    val stiffness: Float
        get() {
            val m = speedMultiplier.coerceIn(0.5f, 2.5f)
            return 380f * Math.pow(m.toDouble(), 1.8).toFloat()
        }

    fun toJson(): String = buildString {
        append("{")
        append("\"appearance\":\"${appearance.name}\",")
        append("\"albumTint\":$albumTint,")
        append("\"pillWidthDp\":$pillWidthDp,")
        append("\"backgroundArgb\":$backgroundArgb,")
        append("\"tintArgb\":$tintArgb,")
        append("\"accentArgb\":$accentArgb,")
        append("\"textArgb\":$textArgb,")
        append("\"outlineArgb\":$outlineArgb,")
        append("\"preferredPage\":\"$preferredPage\",")
        append("\"settingsVersion\":$settingsVersion,")
        append("\"pillThicknessDp\":$pillThicknessDp,")
        append("\"cardMarginDp\":$cardMarginDp,")
        append("\"cornerRadiusDp\":$cornerRadiusDp,")
        append("\"verticalOffsetDp\":$verticalOffsetDp,")
        append("\"bouncePercent\":$bouncePercent,")
        append("\"speedMultiplier\":$speedMultiplier,")
        append("\"autoCollapseSeconds\":$autoCollapseSeconds,")
        append("\"bubbleEnabled\":$bubbleEnabled,")
        append("\"hapticsEnabled\":$hapticsEnabled,")
        append("\"hideInLandscape\":$hideInLandscape,")
        append("\"mediaActivityEnabled\":$mediaActivityEnabled,")
        append("\"transfersActivityEnabled\":$transfersActivityEnabled,")
        append("\"sleepTimerEnabled\":$sleepTimerEnabled,")
        append("\"opacityPercent\":$opacityPercent,")
        append("\"cardWidthPercent\":$cardWidthPercent,")
        append("\"cardScalePercent\":$cardScalePercent,")
        append("\"dotArgb\":$dotArgb,")
        append("\"progressArgb\":$progressArgb,")
        append("\"buttonsArgb\":$buttonsArgb,")
        append("\"recentColorsCsv\":\"$recentColorsCsv\"")
        append("}")
    }

    companion object {
        val DEFAULT = IslandSettings()

        /**
         * vc271 guardian fix: strict import for the panel —
         * null when the text is not island settings at all
         * (no known key), so the panel can say so instead of
         * silently resetting everything to defaults.
         */
        fun tryFromJson(json: String): IslandSettings? {
            val knownKeys = listOf(
                "appearance", "albumTint", "pillThicknessDp",
                "cardMarginDp", "cornerRadiusDp",
                "verticalOffsetDp", "bouncePercent",
                "speedMultiplier", "autoCollapseSeconds",
                "bubbleEnabled", "hapticsEnabled",
                "hideInLandscape", "mediaActivityEnabled", "pillWidthDp",
                "backgroundArgb", "preferredPage",
                "transfersActivityEnabled", "sleepTimerEnabled",
                "opacityPercent", "cardWidthPercent",
                "cardScalePercent", "dotArgb", "progressArgb",
                "buttonsArgb", "recentColorsCsv"
            )
            val trimmed = json.trim()
            if (!trimmed.startsWith("{") ||
                knownKeys.none { key -> trimmed.contains("\"$key\"") }
            ) {
                return null
            }
            return fromJson(json)
        }

        /** Forgiving import: unknown keys ignored, bad values
         * fall back per-field, result always clamped. */
        fun fromJson(json: String): IslandSettings {
            fun floatOf(key: String, fallback: Float): Float =
                Regex("\"$key\"\\s*:\\s*(-?[0-9.]+)")
                    .find(json)?.groupValues?.get(1)?.toFloatOrNull()
                    ?: fallback
            fun intOf(key: String, fallback: Int): Int =
                Regex("\"$key\"\\s*:\\s*(-?[0-9]+)")
                    .find(json)?.groupValues?.get(1)?.toIntOrNull()
                    ?: fallback
            fun boolOf(key: String, fallback: Boolean): Boolean =
                Regex("\"$key\"\\s*:\\s*(true|false)")
                    .find(json)?.groupValues?.get(1)?.toBooleanStrictOrNull()
                    ?: fallback
            fun longOf(key: String, fallback: Long): Long =
                Regex("\"$key\"\\s*:\\s*(-?[0-9]+)")
                    .find(json)?.groupValues?.get(1)?.toLongOrNull()
                    ?: fallback
            val version = intOf("settingsVersion", 1)
            val appearanceRaw = Regex("\"appearance\"\\s*:\\s*\"([A-Z]+)\"")
                .find(json)?.groupValues?.get(1)
                ?.let { name ->
                    IslandAppearance.entries.firstOrNull { it.name == name }
                } ?: DEFAULT.appearance
            // vc272: vc271 stored AMOLED/MATERIAL only; his order
            // is white-based first, so old settings migrate to
            // WHITE once (other values kept). Re-picking dark in
            // vc272 stores version 2 and is honoured.
            val appearance = if (version < 2) {
                IslandAppearance.WHITE
            } else {
                appearanceRaw
            }
            return IslandSettings(
                appearance = appearance,
                albumTint = boolOf("albumTint", DEFAULT.albumTint),
                pillWidthDp = floatOf("pillWidthDp", DEFAULT.pillWidthDp),
                backgroundArgb = longOf("backgroundArgb", DEFAULT.backgroundArgb),
                tintArgb = longOf("tintArgb", DEFAULT.tintArgb),
                accentArgb = longOf("accentArgb", DEFAULT.accentArgb),
                textArgb = longOf("textArgb", DEFAULT.textArgb),
                outlineArgb = longOf("outlineArgb", DEFAULT.outlineArgb),
                preferredPage = Regex("\"preferredPage\"\\s*:\\s*\"(media|transfers)\"")
                    .find(json)?.groupValues?.get(1) ?: DEFAULT.preferredPage,
                settingsVersion = 2,
                pillThicknessDp = floatOf(
                    "pillThicknessDp", DEFAULT.pillThicknessDp
                ),
                cardMarginDp = floatOf("cardMarginDp", DEFAULT.cardMarginDp),
                cornerRadiusDp = floatOf(
                    "cornerRadiusDp", DEFAULT.cornerRadiusDp
                ),
                verticalOffsetDp = floatOf(
                    "verticalOffsetDp", DEFAULT.verticalOffsetDp
                ),
                bouncePercent = floatOf(
                    "bouncePercent", DEFAULT.bouncePercent
                ),
                speedMultiplier = floatOf(
                    "speedMultiplier", DEFAULT.speedMultiplier
                ),
                autoCollapseSeconds = intOf(
                    "autoCollapseSeconds", DEFAULT.autoCollapseSeconds
                ),
                bubbleEnabled = boolOf("bubbleEnabled", DEFAULT.bubbleEnabled),
                hapticsEnabled = boolOf(
                    "hapticsEnabled", DEFAULT.hapticsEnabled
                ),
                hideInLandscape = boolOf(
                    "hideInLandscape", DEFAULT.hideInLandscape
                ),
                mediaActivityEnabled = boolOf(
                    "mediaActivityEnabled", DEFAULT.mediaActivityEnabled
                ),
                transfersActivityEnabled = boolOf(
                    "transfersActivityEnabled",
                    DEFAULT.transfersActivityEnabled
                ),
                sleepTimerEnabled = boolOf(
                    "sleepTimerEnabled", DEFAULT.sleepTimerEnabled
                ),
                opacityPercent = floatOf(
                    "opacityPercent", DEFAULT.opacityPercent
                ),
                cardWidthPercent = floatOf(
                    "cardWidthPercent", DEFAULT.cardWidthPercent
                ),
                cardScalePercent = floatOf(
                    "cardScalePercent", DEFAULT.cardScalePercent
                ),
                dotArgb = longOf("dotArgb", DEFAULT.dotArgb),
                progressArgb = longOf(
                    "progressArgb", DEFAULT.progressArgb
                ),
                buttonsArgb = longOf(
                    "buttonsArgb", DEFAULT.buttonsArgb
                ),
                recentColorsCsv = Regex(
                    "\"recentColorsCsv\"\\s*:\\s*\"([0-9,\\-]*)\""
                ).find(json)?.groupValues?.get(1)
                    ?: DEFAULT.recentColorsCsv
            ).clamped()
        }
    }
}


/** vc272 resolved island colours (ARGB). White-based first. */
data class IslandColors(
    val background: Long, val tint: Long, val accent: Long,
    val text: Long, val outline: Long,
    // vc273 per-element: dot / progress / buttons. Presets
    // derive them; CUSTOM uses his picked colours.
    val dot: Long = text, val progress: Long = accent,
    val buttons: Long = accent
)
fun islandColors(s: IslandSettings): IslandColors = when (s.appearance) {
    IslandAppearance.WHITE -> IslandColors(
        0xFFFFFFFFL, 0xFFE8EAF6L, 0xFF3F51B5L, 0xFF111111L, 0xFFBDBDBDL)
    IslandAppearance.LIGHT -> IslandColors(
        0xFFF3EFFF, 0xFFE1D7FFL, 0xFF6A4CFFL, 0xFF1B1533L, 0xFFC9BFFF)
    IslandAppearance.MATERIAL -> IslandColors(
        0xFF3B3648L, 0xFF4A4458L, 0xFFD0BCFFL, 0xFFFFFFFFL, 0xFF625B71L)
    IslandAppearance.AMOLED -> IslandColors(
        0xFF000000L, 0xFF1A1A1AL, 0xFFFFFFFFL, 0xFFFFFFFFL, 0xFF444444L)
    IslandAppearance.CUSTOM -> IslandColors(
        s.backgroundArgb, s.tintArgb, s.accentArgb, s.textArgb,
        s.outlineArgb, s.dotArgb, s.progressArgb, s.buttonsArgb)
}

/**
 * vc272 transfer truth: speed derived from byte deltas only.
 * No byte movement for >1.5s = speed 0 (never a claimed speed
 * beside a frozen percent). Pure; unit-tested.
 *
 * vc273: samples are taken over a real window, not per
 * recomposition. The old version divided each recomposition's
 * byte delta by the few milliseconds since the previous one,
 * so the island speed spiked, collapsed to 0 between TDLib
 * events, and read "waiting" while bytes were moving. Now a
 * sample only lands once [WINDOW_MS] has elapsed, and the
 * published speed is an exponential average of window samples,
 * so it moves like LocalSend's: steady while bytes flow, and
 * honestly 0 after [STALE_MS] with no movement.
 */
class IslandTransferTruth {
    private var windowBytes = -1L
    private var windowAt = 0L
    private var lastMoveAt = 0L
    private var lastSeenBytes = -1L
    private var speed = 0L

    fun update(transferredBytes: Long, nowMillis: Long): Long {
        if (windowBytes < 0L || transferredBytes < windowBytes) {
            // First sight, or the batch shrank (cancel/clear):
            // re-baseline, claim no speed from the jump.
            windowBytes = transferredBytes; windowAt = nowMillis
            lastSeenBytes = transferredBytes; lastMoveAt = nowMillis
            speed = 0L; return 0L
        }
        if (transferredBytes > lastSeenBytes) {
            lastSeenBytes = transferredBytes
            lastMoveAt = nowMillis
        }
        val dt = nowMillis - windowAt
        if (dt >= WINDOW_MS) {
            val moved = transferredBytes - windowBytes
            val sample = if (moved > 0L) moved * 1000L / dt else 0L
            speed = if (speed == 0L) {
                sample
            } else {
                // EMA: new window counts half, so one coarse
                // TDLib step cannot double or halve the readout.
                (speed + sample) / 2L
            }
            windowBytes = transferredBytes; windowAt = nowMillis
        }
        if (nowMillis - lastMoveAt > STALE_MS) speed = 0L
        return speed
    }

    private companion object {
        const val WINDOW_MS = 500L
        const val STALE_MS = 1_500L
    }
}

/**
 * vc273: the displayed batch percent never walks backwards.
 * Adding a second batch grows the byte total, so the raw ratio
 * drops (32% -> 18% in the vc272 recording) even though no
 * work was undone. While work is continuous the display holds
 * its high-water mark and catches up as bytes land; it resets
 * only when the queue goes idle. Pure; unit-tested.
 */
class MonotonicTransferPercent {
    private var highWater = 0f

    fun update(rawProgress: Float, hasWork: Boolean): Float {
        if (!hasWork) {
            highWater = 0f
            return rawProgress.coerceIn(0f, 1f)
        }
        val clamped = rawProgress.coerceIn(0f, 1f)
        if (clamped > highWater) highWater = clamped
        return highWater
    }
}

/** Display decode: %24bijoy -> $bijoy, underscores -> spaces. */
fun islandDisplayName(raw: String): String {
    val decoded = Regex("%([0-9A-Fa-f]{2})").replace(raw) {
        it.groupValues[1].toInt(16).toChar().toString()
    }
    return decoded.replace('_', ' ').trim()
}
