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
    val bubble = if (bubbleEnabled) {
        pages.firstOrNull { it != primary }
    } else {
        null
    }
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

enum class IslandAppearance { AMOLED, MATERIAL }

/**
 * Customization subset (approved choice). Every value clamps on
 * construction through [clamped] — a slider, an imported file or
 * a stale stored value can never push the island into the notch
 * or header: vertical offset range is inside reserved space only.
 */
data class IslandSettings(
    val appearance: IslandAppearance = IslandAppearance.AMOLED,
    val albumTint: Boolean = true,
    val pillThicknessDp: Float = 48f,
    val cardMarginDp: Float = 12f,
    val cornerRadiusDp: Float = 28f,
    val verticalOffsetDp: Float = 6f,
    val bouncePercent: Float = 32f,
    val speedMultiplier: Float = 1f,
    val autoCollapseSeconds: Int = 8,
    val bubbleEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val hideInLandscape: Boolean = false,
    val mediaActivityEnabled: Boolean = true,
    val transfersActivityEnabled: Boolean = true,
    val sleepTimerEnabled: Boolean = true
) {
    fun clamped(): IslandSettings = copy(
        pillThicknessDp = pillThicknessDp.coerceIn(40f, 60f),
        cardMarginDp = cardMarginDp.coerceIn(6f, 24f),
        cornerRadiusDp = cornerRadiusDp.coerceIn(12f, 40f),
        // Notch-safe: reserved space starts below status bar +
        // notch; offset only moves inside it, never above.
        verticalOffsetDp = verticalOffsetDp.coerceIn(0f, 24f),
        bouncePercent = bouncePercent.coerceIn(0f, 90f),
        speedMultiplier = speedMultiplier.coerceIn(0.5f, 2.5f),
        autoCollapseSeconds = autoCollapseSeconds.coerceIn(0, 60)
    )

    /** Spring damping from bounce: 0% bounce = critically damped. */
    val dampingRatio: Float
        get() = (1f - bouncePercent.coerceIn(0f, 90f) / 100f)
            .coerceIn(0.35f, 1f)

    /** Spring stiffness from speed (plan base 380). */
    val stiffness: Float
        get() = 380f * speedMultiplier.coerceIn(0.5f, 2.5f)

    fun toJson(): String = buildString {
        append("{")
        append("\"appearance\":\"${appearance.name}\",")
        append("\"albumTint\":$albumTint,")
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
        append("\"sleepTimerEnabled\":$sleepTimerEnabled")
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
                "hideInLandscape", "mediaActivityEnabled",
                "transfersActivityEnabled", "sleepTimerEnabled"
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
            val appearance = Regex("\"appearance\"\\s*:\\s*\"([A-Z]+)\"")
                .find(json)?.groupValues?.get(1)
                ?.let { name ->
                    IslandAppearance.entries.firstOrNull { it.name == name }
                } ?: DEFAULT.appearance
            return IslandSettings(
                appearance = appearance,
                albumTint = boolOf("albumTint", DEFAULT.albumTint),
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
                )
            ).clamped()
        }
    }
}
