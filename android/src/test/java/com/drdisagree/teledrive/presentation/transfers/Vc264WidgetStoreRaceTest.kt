package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc264 store races: the family migration must be folded and
 * persisted before `loaded` (and before any user edit can
 * land), writes must run one at a time in call order, and a
 * stale DataStore emission must never clobber a newer
 * optimistic value.
 */
class Vc264WidgetStoreRaceTest {

    private class FakeDataStore(
        initial: Preferences
    ) : DataStore<Preferences> {
        val state = MutableStateFlow(initial)
        var emissionGate: CompletableDeferred<Unit>? = null
        var editGate: CompletableDeferred<Unit>? = null
        var editDelayMs: Long = 0
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        override val data: Flow<Preferences> = flow {
            emissionGate?.await()
            emitAll(state)
        }

        override suspend fun updateData(
            transform: suspend (Preferences) -> Preferences
        ): Preferences {
            val now = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { maxOf(it, now) }
            try {
                editGate?.await()
                if (editDelayMs > 0) delay(editDelayMs)
                val next = transform(state.value)
                state.value = next
                return next
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    private fun familyPrefs(): MutablePreferences = mutablePreferencesOf(
        AndroidTransferBubbleStore.KEY_FAMILY_ENABLED to "CAPSULE",
        AndroidTransferBubbleStore.KEY_FAMILY_PLACEMENTS to
            "CAPSULE=0.8,0.7,1"
    )

    @Test
    fun `migration persists before loaded flips`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val fake = FakeDataStore(familyPrefs())
            fake.editGate = CompletableDeferred()
            val store = AndroidTransferBubbleStore(fake, scope)
            delay(300)
            assertFalse(
                "loaded must wait for the migration write",
                store.loaded.value
            )
            fake.editGate!!.complete(Unit)
            withTimeout(5_000) { store.loaded.first { it } }
            assertTrue(store.hidden.value)
            assertNull(
                fake.state.value[
                    AndroidTransferBubbleStore.KEY_FAMILY_ENABLED
                ]
            )
            assertEquals(
                true,
                fake.state.value[AndroidTransferBubbleStore.KEY_HIDDEN]
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `stale emission does not clobber optimistic value`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val fake = FakeDataStore(mutablePreferencesOf())
            val store = AndroidTransferBubbleStore(fake, scope)
            withTimeout(5_000) { store.loaded.first { it } }
            store.setWidgetColor(
                com.drdisagree.teledrive.presentation.platform
                    .TransferWidgetColor.BLUE
            )
            withTimeout(5_000) {
                fake.state.first {
                    it[AndroidTransferBubbleStore.KEY_COLOR] == "BLUE"
                }
            }
            // Snapshot of the prefs as of now; a later landed
            // edit moves the state on, then this snapshot is
            // replayed as a stale emission.
            val stale = mutablePreferencesOf(
                AndroidTransferBubbleStore.KEY_COLOR to "BLUE"
            )
            store.setWidgetColor(
                com.drdisagree.teledrive.presentation.platform
                    .TransferWidgetColor.PURPLE
            )
            withTimeout(5_000) {
                fake.state.first {
                    it[AndroidTransferBubbleStore.KEY_COLOR] == "PURPLE"
                }
            }
            fake.editGate = CompletableDeferred()
            store.setHidden(true)
            assertTrue(store.hidden.value)
            fake.state.value = stale
            delay(300)
            assertTrue(
                "stale emission clobbered the optimistic hide",
                store.hidden.value
            )
            fake.editGate!!.complete(Unit)
            withTimeout(5_000) {
                fake.state.first {
                    it[AndroidTransferBubbleStore.KEY_HIDDEN] == true
                }
            }
            delay(200)
            assertTrue(store.hidden.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `writes are serialized one at a time`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val fake = FakeDataStore(mutablePreferencesOf())
            val store = AndroidTransferBubbleStore(fake, scope)
            withTimeout(5_000) { store.loaded.first { it } }
            fake.editDelayMs = 60
            store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
            store.setHidden(true)
            store.savePosition(10f, 20f)
            store.saveStripPosition(1f, 2f)
            store.setEnabled(false)
            withTimeout(5_000) {
                fake.state.first {
                    it[AndroidTransferBubbleStore.KEY_ENABLED] == false
                }
            }
            assertEquals(
                "edits overlapped: max ${fake.maxInFlight.get()}",
                1, fake.maxInFlight.get()
            )
            assertEquals(
                TransferWidgetStyle.BOTTOM_STRIP.name,
                fake.state.value[AndroidTransferBubbleStore.KEY_STYLE]
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `edit before first emission survives migration`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val fake = FakeDataStore(familyPrefs())
            fake.emissionGate = CompletableDeferred()
            fake.editGate = CompletableDeferred()
            val store = AndroidTransferBubbleStore(fake, scope)
            // User acts before the first emission / migration.
            store.setHidden(false)
            store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
            fake.emissionGate!!.complete(Unit)
            delay(300)
            fake.editGate!!.complete(Unit)
            withTimeout(5_000) { store.loaded.first { it } }
            withTimeout(5_000) {
                fake.state.first {
                    it[AndroidTransferBubbleStore.KEY_STYLE] ==
                        TransferWidgetStyle.BOTTOM_STRIP.name &&
                        it[AndroidTransferBubbleStore.KEY_HIDDEN] == false
                }
            }
            delay(200)
            assertFalse(store.hidden.value)
            assertEquals(
                TransferWidgetStyle.BOTTOM_STRIP, store.style.value
            )
            assertNull(
                fake.state.value[
                    AndroidTransferBubbleStore.KEY_FAMILY_ENABLED
                ]
            )
        } finally {
            scope.cancel()
        }
    }
}
