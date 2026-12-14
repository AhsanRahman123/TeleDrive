package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc237 defect 1: tapping Equalizer on the Arc audio player crashed the
 * app on a real device. These tests drive [ArcEqualizerController] with
 * a fake effect factory whose every platform call can be made to fail
 * the way a real device fails it, and prove opening the equalizer (and
 * every control in it) never throws and reports unavailable honestly
 * instead of leaving dead controls pretending to work.
 */
class ArcEqualizerTest {

    private class FakeEqEffect : ArcEqEffect {
        var bands = 5
        var range = shortArrayOf(-1500, 1500)
        val levels = ShortArray(16)
        var presets = listOf("Flat", "Rock", "Pop")
        var enabledValue = false
        var released = false
        var failNumberOfBands = false
        var failSetEnabled = false
        var failSetBand: Int? = null
        var failUsePreset = false
        var failRelease = false

        override val numberOfBands: Int
            get() {
                if (failNumberOfBands) throw IllegalStateException("no bands")
                return bands
            }
        override val bandLevelRange: ShortArray get() = range
        override fun getBandLevel(band: Int): Short = levels[band]
        override fun setBandLevel(band: Int, level: Short) {
            if (failSetBand == band) throw IllegalStateException("band refused")
            levels[band] = level
        }

        override fun getCenterFreqHz(band: Int): Int = 60 shl band
        override val numberOfPresets: Int get() = presets.size
        override fun getPresetName(preset: Int): String = presets[preset]
        override fun usePreset(preset: Int) {
            if (failUsePreset) throw IllegalStateException("preset refused")
            for (band in levels.indices) levels[band] = (preset * 100).toShort()
        }

        override fun setEnabled(enabled: Boolean) {
            if (failSetEnabled) throw IllegalStateException("enable refused")
            enabledValue = enabled
        }

        override fun release() {
            released = true
            if (failRelease) throw IllegalStateException("release refused")
        }
    }

    private class FakeStrengthEffect : ArcStrengthEffect {
        var strengthValue: Short = 0
        var enabledValue = false
        var released = false
        var failSetStrength = false
        var failSetEnabled = false

        override fun setStrength(strength: Short) {
            if (failSetStrength) throw IllegalStateException("strength refused")
            this.strengthValue = strength
        }

        override fun setEnabled(enabled: Boolean) {
            if (failSetEnabled) throw IllegalStateException("enable refused")
            enabledValue = enabled
        }

        override fun release() {
            released = true
        }
    }

    private class FakeFactory : ArcEqualizerEffectFactory {
        var failCreateEqualizer: Throwable? = null
        var failCreateBass = false
        var failCreateVirtualizer = false
        var equalizerCreates = 0
        val equalizers = mutableListOf<FakeEqEffect>()
        val bassBoosts = mutableListOf<FakeStrengthEffect>()
        val virtualizers = mutableListOf<FakeStrengthEffect>()
        var nextEq: (FakeEqEffect) -> Unit = {}
        var nextBass: (FakeStrengthEffect) -> Unit = {}

        override fun createEqualizer(sessionId: Int): ArcEqEffect {
            equalizerCreates++
            failCreateEqualizer?.let { throw it }
            return FakeEqEffect().also {
                nextEq(it)
                equalizers += it
            }
        }

        override fun createBassBoost(sessionId: Int): ArcStrengthEffect {
            if (failCreateBass) throw UnsupportedOperationException("no bass")
            return FakeStrengthEffect().also {
                nextBass(it)
                bassBoosts += it
            }
        }

        override fun createVirtualizer(sessionId: Int): ArcStrengthEffect {
            if (failCreateVirtualizer) {
                throw UnsupportedOperationException("no virtualizer")
            }
            return FakeStrengthEffect().also { virtualizers += it }
        }
    }

    @Test
    fun `opening equalizer when effect creation throws reports unavailable`() {
        val factory = FakeFactory().apply {
            failCreateEqualizer = RuntimeException("effect not available")
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertFalse(snapshot.available)
        assertEquals(
            ArcEqualizerUnavailable.EFFECT_FAILED, snapshot.unavailable
        )
        assertTrue(snapshot.bandLevels.isEmpty())
        assertFalse(snapshot.bassAvailable)
        assertFalse(snapshot.virtualizerAvailable)
    }

    @Test
    fun `opening equalizer when creation throws an Error still does not crash`() {
        val factory = FakeFactory().apply {
            failCreateEqualizer = UnsatisfiedLinkError("vendor audio stack")
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertFalse(snapshot.available)
        assertEquals(
            ArcEqualizerUnavailable.EFFECT_FAILED, snapshot.unavailable
        )
    }

    @Test
    fun `failed attach is not cached so reopening retries`() {
        val factory = FakeFactory().apply {
            failCreateEqualizer = RuntimeException("transient")
        }
        val controller = ArcEqualizerController(factory)
        assertFalse(controller.attach(42).available)

        factory.failCreateEqualizer = null
        val snapshot = controller.attach(42)

        assertTrue(snapshot.available)
        assertEquals(2, factory.equalizerCreates)
    }

    @Test
    fun `no session reports start playback and creates nothing`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(0)

        assertFalse(snapshot.available)
        assertEquals(ArcEqualizerUnavailable.NO_SESSION, snapshot.unavailable)
        assertEquals(0, factory.equalizerCreates)
    }

    @Test
    fun `healthy attach exposes bands presets and strength effects`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertTrue(snapshot.available)
        assertEquals(ArcEqualizerUnavailable.NONE, snapshot.unavailable)
        assertEquals(5, snapshot.bandLevels.size)
        assertEquals(5, snapshot.bandFreqsHz.size)
        assertEquals(listOf("Flat", "Rock", "Pop"), snapshot.presetNames)
        assertTrue(snapshot.bassAvailable)
        assertTrue(snapshot.virtualizerAvailable)
        assertFalse(snapshot.enabled)
    }

    @Test
    fun `reattaching the same session does not double attach`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)

        controller.attach(42)
        val snapshot = controller.attach(42)

        assertTrue(snapshot.available)
        assertEquals(1, factory.equalizerCreates)
        assertFalse(factory.equalizers.single().released)
    }

    @Test
    fun `session change releases old effects and reapplies settings`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        controller.applyEnabled(true)
        controller.setBand(1, 700)
        controller.setBass(400)

        val snapshot = controller.attach(99)

        assertTrue(snapshot.available)
        assertTrue(factory.equalizers[0].released)
        assertTrue(factory.bassBoosts[0].released)
        assertTrue(factory.virtualizers[0].released)
        assertTrue(snapshot.enabled)
        assertEquals(700.toShort(), snapshot.bandLevels[1])
        assertEquals(700.toShort(), factory.equalizers[1].levels[1])
        assertEquals(400.toShort(), factory.bassBoosts[1].strengthValue)
        assertTrue(factory.equalizers[1].enabledValue)
    }

    @Test
    fun `attaching no session releases the previous session effects`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)

        val snapshot = controller.attach(0)

        assertFalse(snapshot.available)
        assertTrue(factory.equalizers.single().released)
        assertTrue(factory.bassBoosts.single().released)
        assertTrue(factory.virtualizers.single().released)
    }

    @Test
    fun `enable refusing during attach releases the effect and reports unavailable`() {
        val factory = FakeFactory().apply {
            nextEq = { it.failSetEnabled = true }
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertFalse(snapshot.available)
        assertEquals(
            ArcEqualizerUnavailable.EFFECT_FAILED, snapshot.unavailable
        )
        assertTrue(factory.equalizers.single().released)
    }

    @Test
    fun `reading band count refusing during attach reports unavailable`() {
        val factory = FakeFactory().apply {
            nextEq = { it.failNumberOfBands = true }
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertFalse(snapshot.available)
        assertTrue(factory.equalizers.single().released)
    }

    @Test
    fun `degenerate band range reports unavailable instead of crashing the sheet`() {
        val factory = FakeFactory().apply {
            nextEq = { it.range = shortArrayOf(0) }
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertFalse(snapshot.available)
        assertTrue(factory.equalizers.single().released)
    }

    @Test
    fun `bass boost missing disables only bass`() {
        val factory = FakeFactory().apply { failCreateBass = true }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertTrue(snapshot.available)
        assertFalse(snapshot.bassAvailable)
        assertTrue(snapshot.virtualizerAvailable)
        // The dead slider path must not throw or pretend it worked.
        val after = controller.setBass(500)
        assertTrue(after.available)
        assertFalse(after.bassAvailable)
    }

    @Test
    fun `bass refusing its strength during attach is released and disabled`() {
        val factory = FakeFactory().apply {
            nextBass = { it.failSetStrength = true }
        }
        val controller = ArcEqualizerController(factory)

        val snapshot = controller.attach(42)

        assertTrue(snapshot.available)
        assertFalse(snapshot.bassAvailable)
        assertTrue(factory.bassBoosts.single().released)
    }

    @Test
    fun `switch the device refuses reports unavailable and keeps old state`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        factory.equalizers.single().failSetEnabled = true

        val snapshot = controller.applyEnabled(true)

        assertFalse(snapshot.available)
        assertEquals(
            ArcEqualizerUnavailable.EFFECT_FAILED, snapshot.unavailable
        )
        assertFalse(controller.isEnabled)
        assertTrue(factory.equalizers.single().released)
    }

    @Test
    fun `band the device refuses keeps the stored level`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        controller.setBand(2, 300)
        factory.equalizers.single().failSetBand = 2

        val snapshot = controller.setBand(2, 900)

        assertTrue(snapshot.available)
        assertEquals(300.toShort(), snapshot.bandLevels[2])
    }

    @Test
    fun `preset the device refuses does not move the selection`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        assertEquals(1, controller.applyPreset(1).presetIndex)
        factory.equalizers.single().failUsePreset = true

        val snapshot = controller.applyPreset(2)

        assertTrue(snapshot.available)
        assertEquals(1, snapshot.presetIndex)
    }

    @Test
    fun `preset success reads the device levels back`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)

        val snapshot = controller.applyPreset(2)

        assertEquals(2, snapshot.presetIndex)
        assertTrue(snapshot.bandLevels.all { it == 200.toShort() })
    }

    @Test
    fun `bass failing after attach is released and disabled`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        factory.bassBoosts.single().failSetStrength = true

        val snapshot = controller.setBass(600)

        assertTrue(snapshot.available)
        assertFalse(snapshot.bassAvailable)
        assertTrue(factory.bassBoosts.single().released)
    }

    @Test
    fun `release refusing does not block attaching the next session`() {
        val factory = FakeFactory()
        val controller = ArcEqualizerController(factory)
        controller.attach(42)
        factory.equalizers.single().failRelease = true

        val snapshot = controller.attach(99)

        assertTrue(snapshot.available)
        assertEquals(2, factory.equalizerCreates)
    }

    @Test
    fun `controls before any attach report unavailable without throwing`() {
        val controller = ArcEqualizerController(FakeFactory())

        assertFalse(controller.applyEnabled(true).available)
        assertFalse(controller.setBand(0, 100).available)
        assertFalse(controller.setBass(100).available)
        assertFalse(controller.setVirtualizer(100).available)
        assertFalse(controller.applyPreset(0).available)
        controller.release()
    }
}
