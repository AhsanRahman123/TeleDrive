package com.drdisagree.teledrive.presentation.preview

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.data.local.preferences.PreferenceKeys
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc235: Arc player-theme routing predicates and the videoPlayerStyle
 * preference round-trip. The DataStore harness mirrors
 * PlayerThemePreferenceTest, including its dedicated single-thread
 * dispatcher so the round trip never queues on the fork's shared
 * Dispatchers.IO pool.
 */
class ArcPlayerStyleTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    private val storeDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        storeDispatcher.close()
    }

    // ---- Audio routing: Arc is an alternate style, stock is not ----

    @Test
    fun `arc audio style is alternate`() {
        assertEquals("ARC", PlayerStyle.ARC)
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.ARC))
        assertTrue(PlayerStyle.isAlternate("ARC"))
    }

    @Test
    fun `existing audio styles keep their routing`() {
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.CLASSIC))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.M3_EXPRESSIVE))
        assertTrue(PlayerStyle.isAlternate(PlayerStyle.IMMERSIVE))
        assertFalse(PlayerStyle.isAlternate(PlayerStyle.STOCK))
        assertFalse(PlayerStyle.isAlternate(""))
        assertFalse(PlayerStyle.isAlternate("not-a-style"))
    }

    // ---- Video routing: only ARC selects the Arc video player ----

    @Test
    fun `only arc selects the arc video player`() {
        assertEquals("", PlayerStyle.VIDEO_STOCK)
        assertEquals("ARC", PlayerStyle.VIDEO_ARC)
        assertTrue(PlayerStyle.isArcVideo(PlayerStyle.VIDEO_ARC))
        assertTrue(PlayerStyle.isArcVideo("ARC"))
        assertFalse(PlayerStyle.isArcVideo(PlayerStyle.VIDEO_STOCK))
        assertFalse(PlayerStyle.isArcVideo(""))
        assertFalse(PlayerStyle.isArcVideo(PlayerStyle.CLASSIC))
        assertFalse(PlayerStyle.isArcVideo("not-a-style"))
    }

    // ---- Preference: default stock, round-trips, independent of audio ----

    @Test
    fun videoPlayerStyleDefaultsToStock() = runBlocking {
        assertEquals("", UserPreferences().videoPlayerStyle)
        assertEquals("", newSettingsRepository().preferences.first().videoPlayerStyle)
    }

    @Test
    fun videoPlayerStyleRoundTripsThroughTheStore() = runBlocking {
        val store = newStore()
        val writer = SettingsRepositoryImpl(store, IdentityCipher)

        writer.update { it.copy(videoPlayerStyle = PlayerStyle.VIDEO_ARC) }
        val stored = withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
            writer.preferences.first { it.videoPlayerStyle == PlayerStyle.VIDEO_ARC }
        }
        assertEquals(PlayerStyle.VIDEO_ARC, stored.videoPlayerStyle)
        // The audio style is a separate preference and stays stock.
        assertEquals("", stored.playerStyle)

        // A fresh repository over the same store can only see the value if
        // it round-tripped through the DataStore file.
        val reader = SettingsRepositoryImpl(store, IdentityCipher)
        assertEquals(
            PlayerStyle.VIDEO_ARC,
            reader.preferences.first().videoPlayerStyle
        )

        writer.update { it.copy(videoPlayerStyle = PlayerStyle.VIDEO_STOCK) }
        assertEquals("", writer.preferences.first().videoPlayerStyle)
    }

    @Test
    fun audioAndVideoStylesRoundTripIndependently() = runBlocking {
        val settings = newSettingsRepository()

        settings.update {
            it.copy(playerStyle = PlayerStyle.ARC, videoPlayerStyle = PlayerStyle.VIDEO_ARC)
        }
        val both = settings.preferences.first {
            it.playerStyle == PlayerStyle.ARC &&
                it.videoPlayerStyle == PlayerStyle.VIDEO_ARC
        }
        assertEquals(PlayerStyle.ARC, both.playerStyle)
        assertEquals(PlayerStyle.VIDEO_ARC, both.videoPlayerStyle)

        settings.update { it.copy(playerStyle = PlayerStyle.CLASSIC) }
        val after = settings.preferences.first()
        assertEquals(PlayerStyle.CLASSIC, after.playerStyle)
        assertEquals(PlayerStyle.VIDEO_ARC, after.videoPlayerStyle)
    }

    @Test
    fun videoPlayerStyleKeyIsThePersistedName() {
        assertEquals("video_player_style", PreferenceKeys.VIDEO_PLAYER_STYLE.name)
    }

    private fun newStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(storeDispatcher + SupervisorJob()).also { scopes += it }
        ) {
            File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
        }

    private fun newSettingsRepository(): SettingsRepository =
        SettingsRepositoryImpl(newStore(), IdentityCipher)

    private object IdentityCipher : CredentialCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }

    private companion object {
        const val STORE_ROUND_TRIP_TIMEOUT_MS = 5_000L
    }
}
