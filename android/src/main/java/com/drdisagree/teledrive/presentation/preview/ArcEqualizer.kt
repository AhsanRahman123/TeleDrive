package com.drdisagree.teledrive.presentation.preview

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * vc237: Arc equalizer engine, split out of the sheet so every platform
 * audio-effect call sits behind a seam ([ArcEqualizerEffectFactory]) that
 * unit tests can fake with a failing factory.
 *
 * Why this exists: tapping Equalizer on the Arc audio player crashed the
 * app on a real device (itel S23, Android 12, vc236 verdict). The sheet
 * read `bandLevelRange` / `numberOfBands` straight off the platform
 * [Equalizer] during composition with no guard, and the preset list was a
 * second vertically-scrolling container nested inside the sheet's
 * vertically-scrolling column, which Compose rejects at measure time with
 * an IllegalStateException whenever the device reports presets. Either
 * path kills the app the moment the sheet opens.
 *
 * The contract now: [ArcEqualizerController.attach] and every mutator
 * NEVER throw. Any platform failure (effect missing, invalid audio
 * session, constructor/setter/enable/release throwing) degrades to an
 * honest [ArcEqualizerSnapshot]: the sheet still opens and either shows
 * the unavailable message or disables just the failing part. No control
 * is ever shown working when its effect is not.
 */

/** Seam over the platform [Equalizer]; every call may throw on real devices. */
internal interface ArcEqEffect {
    val numberOfBands: Int

    /** Two entries: [minLevel, maxLevel] in millibels. */
    val bandLevelRange: ShortArray
    fun getBandLevel(band: Int): Short
    fun setBandLevel(band: Int, level: Short)
    fun getCenterFreqHz(band: Int): Int
    val numberOfPresets: Int
    fun getPresetName(preset: Int): String
    fun usePreset(preset: Int)
    fun setEnabled(enabled: Boolean)
    fun release()
}

/** Seam over the platform BassBoost / Virtualizer strength effects. */
internal interface ArcStrengthEffect {
    fun setStrength(strength: Short)
    fun setEnabled(enabled: Boolean)
    fun release()
}

/** Creates the platform effects for one audio session. May throw. */
internal interface ArcEqualizerEffectFactory {
    fun createEqualizer(sessionId: Int): ArcEqEffect
    fun createBassBoost(sessionId: Int): ArcStrengthEffect
    fun createVirtualizer(sessionId: Int): ArcStrengthEffect
}

internal enum class ArcEqualizerUnavailable {
    NONE,

    /** No live player session yet (session id 0): start playback first. */
    NO_SESSION,

    /** The device refused the effect: not available on this device. */
    EFFECT_FAILED
}

/**
 * Everything the sheet renders, read once from the effects by the
 * controller so composition itself never touches a platform effect.
 */
internal data class ArcEqualizerSnapshot(
    val available: Boolean,
    val unavailable: ArcEqualizerUnavailable,
    val enabled: Boolean,
    val minLevel: Short,
    val maxLevel: Short,
    val bandFreqsHz: List<Int>,
    val bandLevels: List<Short>,
    val presetNames: List<String>,
    val presetIndex: Int,
    val bassAvailable: Boolean,
    val bassStrength: Short,
    val virtualizerAvailable: Boolean,
    val virtualizerStrength: Short
) {
    companion object {
        fun unavailable(
            reason: ArcEqualizerUnavailable,
            enabled: Boolean = false
        ): ArcEqualizerSnapshot = ArcEqualizerSnapshot(
            available = false,
            unavailable = reason,
            enabled = enabled,
            minLevel = 0,
            maxLevel = 0,
            bandFreqsHz = emptyList(),
            bandLevels = emptyList(),
            presetNames = emptyList(),
            presetIndex = -1,
            bassAvailable = false,
            bassStrength = 0,
            virtualizerAvailable = false,
            virtualizerStrength = 0
        )
    }
}

/**
 * Holds the user's equalizer settings plus the live effects for the
 * current audio session. Settings survive session changes; effects do
 * not: a new session releases the old effects first, then re-attaches
 * and re-applies the settings. Re-attaching the same session is a no-op
 * (no double-attach). All entry points are synchronized and never throw.
 */
internal class ArcEqualizerController(
    private val factory: ArcEqualizerEffectFactory
) {
    // vc238 item 10: compose state, so the More/action cells tint from
    // the live value instead of a stale read (audio cell never lit).
    private var enabled: Boolean by mutableStateOf(false)
    private var presetIndex: Int = -1
    private var bandLevels: ShortArray = ShortArray(0)
    private var bassStrength: Short = 0
    private var virtualizerStrength: Short = 0

    private var equalizer: ArcEqEffect? = null
    private var bassBoost: ArcStrengthEffect? = null
    private var virtualizer: ArcStrengthEffect? = null
    private var attachedSession: Int = 0
    private var minLevel: Short = 0
    private var maxLevel: Short = 0
    private var bandFreqsHz: List<Int> = emptyList()
    private var presetNames: List<String> = emptyList()

    /** The on/off state the Arc video overflow cell highlights. */
    val isEnabled: Boolean
        @Synchronized get() = enabled

    /**
     * Attach to [sessionId] (the actual player's audio session) and
     * return what the sheet should show. Never throws: session 0 and
     * every platform failure come back as an unavailable snapshot.
     * A failed attach is not cached, so reopening the sheet retries.
     */
    @Synchronized
    fun attach(sessionId: Int): ArcEqualizerSnapshot {
        if (sessionId == 0) {
            releaseLocked()
            return ArcEqualizerSnapshot.unavailable(
                ArcEqualizerUnavailable.NO_SESSION, enabled
            )
        }
        if (attachedSession == sessionId && equalizer != null) {
            return snapshotLocked()
        }
        releaseLocked()

        val eq = try {
            factory.createEqualizer(sessionId)
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            return ArcEqualizerSnapshot.unavailable(
                ArcEqualizerUnavailable.EFFECT_FAILED, enabled
            )
        }
        // From here the effect exists; any failure must release it rather
        // than leak it half-configured (the old code leaked exactly here
        // when enabling threw before the field was assigned).
        try {
            val bands = eq.numberOfBands
            val range = eq.bandLevelRange
            require(bands in 1..MAX_BANDS) { "band count $bands" }
            require(range.size >= 2 && range[0] < range[1]) { "band range" }
            minLevel = range[0]
            maxLevel = range[1]
            bandFreqsHz = (0 until bands).map { band ->
                runEffectCatching { eq.getCenterFreqHz(band) }.getOrDefault(0)
            }
            if (bandLevels.size != bands) {
                bandLevels = ShortArray(bands) { band ->
                    runEffectCatching { eq.getBandLevel(band) }
                        .getOrDefault(0.toShort()).coerceIn(minLevel, maxLevel)
                }
            } else {
                for (band in 0 until bands) {
                    val level = bandLevels[band].coerceIn(minLevel, maxLevel)
                    bandLevels[band] = level
                    runEffectCatching { eq.setBandLevel(band, level) }
                }
            }
            val presets = runEffectCatching { eq.numberOfPresets }
                .getOrDefault(0).coerceIn(0, MAX_PRESETS)
            presetNames = (0 until presets).map { preset ->
                runEffectCatching { eq.getPresetName(preset) }
                    .getOrNull()?.takeIf { it.isNotBlank() }
                    ?: "Preset ${preset + 1}"
            }
            if (presetIndex >= presets) presetIndex = -1
            eq.setEnabled(enabled)
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            runEffectCatching { eq.release() }
            bandFreqsHz = emptyList()
            presetNames = emptyList()
            return ArcEqualizerSnapshot.unavailable(
                ArcEqualizerUnavailable.EFFECT_FAILED, enabled
            )
        }
        equalizer = eq
        attachedSession = sessionId
        val bass = createStrengthEffect { factory.createBassBoost(sessionId) }
        bassBoost = if (bass != null && configureStrength(bass, bassStrength)) {
            bass
        } else {
            null
        }
        val virt = createStrengthEffect { factory.createVirtualizer(sessionId) }
        virtualizer = if (virt != null && configureStrength(virt, virtualizerStrength)) {
            virt
        } else {
            null
        }
        return snapshotLocked()
    }

    /** Flip on/off. A failing part is released and reported unavailable. */
    @Synchronized
    fun applyEnabled(value: Boolean): ArcEqualizerSnapshot {
        val eq = equalizer ?: return unavailableSnapshotLocked()
        try {
            eq.setEnabled(value)
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            // The switch cannot be honoured; drop the effects and say so
            // instead of showing a state the device never accepted.
            releaseLocked()
            return ArcEqualizerSnapshot.unavailable(
                ArcEqualizerUnavailable.EFFECT_FAILED, enabled
            )
        }
        enabled = value
        bassBoost = bassBoost?.takeIf { setStrengthEnabled(it, value) }
        virtualizer = virtualizer?.takeIf { setStrengthEnabled(it, value) }
        return snapshotLocked()
    }

    /**
     * Move one band. On failure the stored level is left unchanged, so
     * the slider the sheet draws from the snapshot snaps back to the
     * truth instead of pretending the new level stuck.
     */
    @Synchronized
    fun setBand(band: Int, level: Short): ArcEqualizerSnapshot {
        val eq = equalizer ?: return unavailableSnapshotLocked()
        if (band !in bandLevels.indices) return snapshotLocked()
        val coerced = level.coerceIn(minLevel, maxLevel)
        try {
            eq.setBandLevel(band, coerced)
            bandLevels[band] = coerced
            presetIndex = -1
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
        }
        return snapshotLocked()
    }

    @Synchronized
    fun setBass(strength: Short): ArcEqualizerSnapshot {
        bassBoost = setStrength(bassBoost, strength) { bassStrength = it }
        return snapshotLocked()
    }

    @Synchronized
    fun setVirtualizer(strength: Short): ArcEqualizerSnapshot {
        virtualizer = setStrength(virtualizer, strength) {
            virtualizerStrength = it
        }
        return snapshotLocked()
    }

    /** Apply a preset; the selection only moves if the device accepted it. */
    @Synchronized
    fun applyPreset(preset: Int): ArcEqualizerSnapshot {
        val eq = equalizer ?: return unavailableSnapshotLocked()
        if (preset !in presetNames.indices) return snapshotLocked()
        try {
            eq.usePreset(preset)
            presetIndex = preset
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
        }
        // Read the levels back either way so the sliders show the device
        // state even if the preset only partially applied before failing.
        for (band in bandLevels.indices) {
            runEffectCatching { eq.getBandLevel(band) }.getOrNull()?.let {
                bandLevels[band] = it.coerceIn(minLevel, maxLevel)
            }
        }
        return snapshotLocked()
    }

    /** Release every effect. Settings are kept for the next attach. */
    @Synchronized
    fun release() {
        releaseLocked()
    }

    private fun createStrengthEffect(
        create: () -> ArcStrengthEffect
    ): ArcStrengthEffect? = try {
        create()
    } catch (t: Throwable) {
        rethrowIfVirtualMachineError(t)
        null
    }

    /** True when the effect accepted strength + enabled and may be kept. */
    private fun configureStrength(effect: ArcStrengthEffect, strength: Short): Boolean {
        return try {
            effect.setStrength(strength)
            effect.setEnabled(enabled)
            true
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            runEffectCatching { effect.release() }
            false
        }
    }

    private fun setStrengthEnabled(effect: ArcStrengthEffect, value: Boolean): Boolean {
        return try {
            effect.setEnabled(value)
            true
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            runEffectCatching { effect.release() }
            false
        }
    }

    /**
     * Set a strength effect, returning the effect to keep (null when it
     * failed and was released, so the sheet disables that slider).
     */
    private fun setStrength(
        effect: ArcStrengthEffect?,
        strength: Short,
        store: (Short) -> Unit
    ): ArcStrengthEffect? {
        if (effect == null) return null
        val coerced = strength.toInt().coerceIn(0, MAX_STRENGTH).toShort()
        return try {
            effect.setStrength(coerced)
            store(coerced)
            effect
        } catch (t: Throwable) {
            rethrowIfVirtualMachineError(t)
            runEffectCatching { effect.release() }
            null
        }
    }

    private fun releaseLocked() {
        runEffectCatching { equalizer?.release() }
        runEffectCatching { bassBoost?.release() }
        runEffectCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        attachedSession = 0
        bandFreqsHz = emptyList()
        presetNames = emptyList()
    }

    private fun unavailableSnapshotLocked(): ArcEqualizerSnapshot =
        ArcEqualizerSnapshot.unavailable(
            if (attachedSession == 0) ArcEqualizerUnavailable.NO_SESSION
            else ArcEqualizerUnavailable.EFFECT_FAILED,
            enabled
        )

    private fun snapshotLocked(): ArcEqualizerSnapshot {
        if (equalizer == null) return unavailableSnapshotLocked()
        return ArcEqualizerSnapshot(
            available = true,
            unavailable = ArcEqualizerUnavailable.NONE,
            enabled = enabled,
            minLevel = minLevel,
            maxLevel = maxLevel,
            bandFreqsHz = bandFreqsHz,
            bandLevels = bandLevels.toList(),
            presetNames = presetNames,
            presetIndex = presetIndex,
            bassAvailable = bassBoost != null,
            bassStrength = bassStrength,
            virtualizerAvailable = virtualizer != null,
            virtualizerStrength = virtualizerStrength
        )
    }

    private companion object {
        const val MAX_BANDS = 64
        const val MAX_PRESETS = 64
        const val MAX_STRENGTH = 1000
    }
}

/**
 * Run one platform effect call, swallowing device failures (including
 * [LinkageError] from a broken vendor audio stack) but never hiding a
 * dying VM.
 */
private inline fun <T> runEffectCatching(block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (t: Throwable) {
        rethrowIfVirtualMachineError(t)
        Result.failure(t)
    }
}

private fun rethrowIfVirtualMachineError(t: Throwable) {
    if (t is VirtualMachineError) throw t
}

/** Real platform effects. Constructors throw on unsupported devices. */
private object PlatformArcEqualizerEffectFactory : ArcEqualizerEffectFactory {
    override fun createEqualizer(sessionId: Int): ArcEqEffect =
        PlatformEqEffect(sessionId)

    override fun createBassBoost(sessionId: Int): ArcStrengthEffect =
        PlatformBassBoost(sessionId)

    override fun createVirtualizer(sessionId: Int): ArcStrengthEffect =
        PlatformVirtualizer(sessionId)
}

private class PlatformEqEffect(sessionId: Int) : ArcEqEffect {
    private val eq = Equalizer(0, sessionId)
    override val numberOfBands: Int get() = eq.numberOfBands.toInt()
    override val bandLevelRange: ShortArray get() = eq.bandLevelRange
    override fun getBandLevel(band: Int): Short = eq.getBandLevel(band.toShort())
    override fun setBandLevel(band: Int, level: Short) =
        eq.setBandLevel(band.toShort(), level)

    override fun getCenterFreqHz(band: Int): Int =
        eq.getCenterFreq(band.toShort()) / 1000

    override val numberOfPresets: Int get() = eq.numberOfPresets.toInt()
    override fun getPresetName(preset: Int): String =
        eq.getPresetName(preset.toShort())

    override fun usePreset(preset: Int) = eq.usePreset(preset.toShort())
    override fun setEnabled(enabled: Boolean) {
        eq.enabled = enabled
    }

    override fun release() = eq.release()
}

private class PlatformBassBoost(sessionId: Int) : ArcStrengthEffect {
    private val effect = BassBoost(0, sessionId)
    override fun setStrength(strength: Short) = effect.setStrength(strength)
    override fun setEnabled(enabled: Boolean) {
        effect.enabled = enabled
    }

    override fun release() = effect.release()
}

private class PlatformVirtualizer(sessionId: Int) : ArcStrengthEffect {
    private val effect = Virtualizer(0, sessionId)
    override fun setStrength(strength: Short) = effect.setStrength(strength)
    override fun setEnabled(enabled: Boolean) {
        effect.enabled = enabled
    }

    override fun release() = effect.release()
}

/**
 * One process-wide holder so the Arc audio and video sheets drive the
 * same settings and the same effects.
 */
internal object ArcEqualizer {
    private val controller = ArcEqualizerController(PlatformArcEqualizerEffectFactory)

    val enabled: Boolean get() = controller.isEnabled

    fun attach(sessionId: Int): ArcEqualizerSnapshot = controller.attach(sessionId)

    fun applyEnabled(value: Boolean): ArcEqualizerSnapshot =
        controller.applyEnabled(value)

    fun setBand(band: Int, level: Short): ArcEqualizerSnapshot =
        controller.setBand(band, level)

    fun setBass(strength: Short): ArcEqualizerSnapshot = controller.setBass(strength)

    fun setVirtualizer(strength: Short): ArcEqualizerSnapshot =
        controller.setVirtualizer(strength)

    fun applyPreset(preset: Int): ArcEqualizerSnapshot =
        controller.applyPreset(preset)
}
