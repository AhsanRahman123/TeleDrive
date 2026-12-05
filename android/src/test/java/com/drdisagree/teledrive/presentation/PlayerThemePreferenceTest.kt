package com.drdisagree.teledrive.presentation

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.data.local.preferences.PreferenceKeys
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.preview.PlayerTokenVariant
import com.drdisagree.teledrive.presentation.preview.PlayerTokens
import com.drdisagree.teledrive.presentation.preview.toPlayerTokenVariant
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Wait budget for this file's DataStore round-trip assertions.
 *
 * The original 5_000 ms proved to be a CI-runner latency budget, not a
 * correctness bound: across two consecutive CI runs on identical app
 * code, exactly one DataStore round-trip test per run timed out at
 * exactly 5_000 ms, with the victim rotating between files
 * (TransfersSortMemoryTest in one run, TransferBubbleLogicTest in
 * the next — same PreferenceDataStoreFactory + withTimeout pattern
 * as here). A store defect would fail the same test
 * deterministically; a rotating single victim is the signature of
 * contended disk IO on the shared runner (DataStore persists
 * through okio file writes, and the unit-test job runs ~700
 * tests). 30_000 ms is 6x the observed failure point: a healthy
 * store on a loaded runner passes with room, and a genuinely wedged
 * store (the value never lands) still fails. Only the wait budget
 * changed — every assertion is as it was.
 */
private const val STORE_ROUND_TRIP_TIMEOUT_MS = 30_000L

/**
 * Pins the player-theme preference (design-system spec §7, Slice 9 ledger):
 * default DARK, DataStore round-trip through [SettingsRepositoryImpl],
 * unknown stored values fall back to the default, toggling touches no
 * other preference field, and the preference resolves to the matching
 * [PlayerTokens] variant.
 */
class PlayerThemePreferenceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    @Test
    fun defaultIsDarkWhenNothingStored() = runBlocking {
        val settings = newSettingsRepository()

        assertEquals(PlayerTheme.DARK, settings.preferences.first().playerTheme)
        assertEquals(PlayerTheme.DARK, UserPreferences().playerTheme)
    }

    @Test
    fun themeChangeIsWrittenToTheStore() = runBlocking {
        val settings = newSettingsRepository()

        settings.update { it.copy(playerTheme = PlayerTheme.LIGHT) }

        val stored = withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
            settings.preferences.first { it.playerTheme == PlayerTheme.LIGHT }
        }
        assertEquals(PlayerTheme.LIGHT, stored.playerTheme)
    }

    @Test
    fun storedThemeSurvivesAFreshRepositoryOverTheSameStore() = runBlocking {
        val store = newStore()
        val writer = SettingsRepositoryImpl(store, IdentityCipher)
        writer.update { it.copy(playerTheme = PlayerTheme.LIGHT) }

        // SettingsRepositoryImpl is stateless: a second instance can only see
        // the value if it round-tripped through the DataStore file.
        val reader = SettingsRepositoryImpl(store, IdentityCipher)
        assertEquals(PlayerTheme.LIGHT, reader.preferences.first().playerTheme)
    }

    @Test
    fun toggleRoundTripsDarkLightDark() = runBlocking {
        val settings = newSettingsRepository()

        settings.update { it.copy(playerTheme = PlayerTheme.LIGHT) }
        assertEquals(PlayerTheme.LIGHT, settings.preferences.first().playerTheme)

        settings.update { it.copy(playerTheme = PlayerTheme.DARK) }
        assertEquals(PlayerTheme.DARK, settings.preferences.first().playerTheme)
    }

    /**
     * vc189 note4 matrix migration (deliberate): a stored pre-matrix
     * TRANSPARENT resolves to DARK + pill ON — the dark glass the user
     * had been seeing — and the new pill/icon-colour prefs round-trip.
     */
    @Test
    fun storedTransparentMigratesToDarkPlusPillOn() = runBlocking {
        val store = newStore()
        store.edit { it[PreferenceKeys.PLAYER_THEME] = "TRANSPARENT" }

        val settings = SettingsRepositoryImpl(store, IdentityCipher)
        val prefs = settings.preferences.first()
        assertEquals(PlayerTheme.DARK, prefs.playerTheme)
        assertEquals(true, prefs.playerPillEnabled)
    }

    @Test
    fun pillAndIconColorRoundTrip() = runBlocking {
        val settings = newSettingsRepository()
        assertEquals(true, settings.preferences.first().playerPillEnabled)
        assertEquals(
            com.drdisagree.teledrive.domain.model.PlayerIconColor.THEME_DEFAULT,
            settings.preferences.first().playerIconColor
        )

        settings.update {
            it.copy(
                playerPillEnabled = false,
                playerIconColor = com.drdisagree.teledrive.domain.model.PlayerIconColor.WHITE
            )
        }
        val prefs = settings.preferences.first {
            !it.playerPillEnabled &&
                it.playerIconColor == com.drdisagree.teledrive.domain.model.PlayerIconColor.WHITE
        }
        assertEquals(false, prefs.playerPillEnabled)
    }

    @Test
    fun unknownStoredValueFallsBackToDark() = runBlocking {
        val store = newStore()
        store.edit { it[PreferenceKeys.PLAYER_THEME] = "PURPLE" }

        val settings = SettingsRepositoryImpl(store, IdentityCipher)
        assertEquals(PlayerTheme.DARK, settings.preferences.first().playerTheme)
    }

    @Test
    fun changingThemeLeavesOtherPreferencesUntouched() = runBlocking {
        val settings = newSettingsRepository()
        settings.update {
            it.copy(
                transfersSortOrder = "NAME",
                streamBeforeDownload = false,
                previewBackgroundMode = PreviewBackgroundMode.BLACK
            )
        }

        settings.update { it.copy(playerTheme = PlayerTheme.LIGHT) }

        val prefs = settings.preferences.first()
        assertEquals(PlayerTheme.LIGHT, prefs.playerTheme)
        assertEquals("NAME", prefs.transfersSortOrder)
        assertEquals(false, prefs.streamBeforeDownload)
        assertEquals(PreviewBackgroundMode.BLACK, prefs.previewBackgroundMode)
    }

    @Test
    fun preferenceResolvesToMatchingTokenVariant() {
        assertEquals(PlayerTokenVariant.DARK, PlayerTheme.DARK.toPlayerTokenVariant())
        assertEquals(PlayerTokenVariant.LIGHT, PlayerTheme.LIGHT.toPlayerTokenVariant())

        val scheme = lightColorScheme()
        val dark = PlayerTokens.forTheme(PlayerTheme.DARK, scheme)
        assertEquals(Color.White, dark.content)
        assertEquals(Color.Black.copy(alpha = 0.5f), dark.scrimTop)
        assertEquals(Color.Black.copy(alpha = 0.55f), dark.scrimBottom)

        val light = PlayerTokens.forTheme(PlayerTheme.LIGHT, scheme)
        assertEquals(scheme.onSurface, light.content)
        assertEquals(scheme.onSurfaceVariant, light.secondary)
        assertEquals(scheme.surfaceContainerHigh, light.surface)
    }

    private fun newStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        ) {
            // The file must not exist yet: DataStore treats a pre-created empty
            // file as corrupt.
            File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
        }

    private fun newSettingsRepository(): SettingsRepository =
        SettingsRepositoryImpl(newStore(), IdentityCipher)

    private object IdentityCipher : CredentialCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }
}
