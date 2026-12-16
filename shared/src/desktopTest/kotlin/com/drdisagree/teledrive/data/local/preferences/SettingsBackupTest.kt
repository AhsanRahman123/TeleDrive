package com.drdisagree.teledrive.data.local.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.data.repository.SettingsBackupRepositoryImpl
import com.drdisagree.teledrive.domain.repository.ExtraSettingsStores
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc235 item 21: the backup format and the repository round-trip.
 * Export -> wipe/change -> import must restore exactly, credentials must
 * never travel, and a wrong/damaged/newer file must change nothing.
 */
class SettingsBackupTest {

    @Test
    fun `codec round-trips every value type exactly`() {
        val preferences = mapOf(
            "flag" to SettingsBackup.Value.Bool(false),
            "count" to SettingsBackup.Value.IntValue(0),
            "big" to SettingsBackup.Value.LongValue(9_000_000_000L),
            "scale" to SettingsBackup.Value.FloatValue(1.25f),
            "precise" to SettingsBackup.Value.DoubleValue(0.1),
            "name" to SettingsBackup.Value.StringValue("0"),
            "tags" to SettingsBackup.Value.StringSetValue(setOf("b", "a")),
            "future_key_from_item_8" to SettingsBackup.Value.StringValue("#FF8800")
        )
        val extra = mapOf(
            "player_subtitle_appearance" to mapOf(
                "text_scale" to SettingsBackup.Value.FloatValue(1.5f)
            )
        )
        val json = SettingsBackup.encode(preferences, extra, 1234L, "2.3.5")
        val decoded = SettingsBackup.decode(json)
        assertTrue(decoded is SettingsBackup.DecodeResult.Ok)
        val contents = (decoded as SettingsBackup.DecodeResult.Ok).contents
        assertEquals(preferences, contents.preferences)
        assertEquals(extra, contents.extraStores)
        assertEquals(1234L, contents.exportedAtEpochMs)
        assertEquals("2.3.5", contents.appVersion)
        assertEquals(0, contents.skippedCount)
    }

    @Test
    fun `codec never encodes credentials and refuses them on decode`() {
        val json = SettingsBackup.encode(
            mapOf(
                PreferenceKeys.API_ID_ENCRYPTED.name to SettingsBackup.Value.StringValue("secret"),
                PreferenceKeys.API_HASH_ENCRYPTED.name to SettingsBackup.Value.StringValue("secret"),
                "theme" to SettingsBackup.Value.StringValue("DARK")
            ),
            emptyMap(),
            1L,
            "x"
        )
        assertFalse(json.contains("secret"))
        assertFalse(json.contains("api_id_enc"))

        val handEdited = """
            {"format":"${SettingsBackup.FORMAT_ID}","formatVersion":1,
             "preferences":{
               "api_hash_enc":{"type":"string","value":"planted"},
               "theme":{"type":"string","value":"LIGHT"},
               "mystery":{"type":"wat","value":1}}}
        """.trimIndent()
        val contents = (SettingsBackup.decode(handEdited)
            as SettingsBackup.DecodeResult.Ok).contents
        assertEquals(setOf("theme"), contents.preferences.keys)
        assertEquals(2, contents.skippedCount)
    }

    @Test
    fun `codec rejects wrong damaged and newer files`() {
        assertEquals(
            SettingsBackup.DecodeError.NotABackup,
            (SettingsBackup.decode("not json") as SettingsBackup.DecodeResult.Failed).error
        )
        assertEquals(
            SettingsBackup.DecodeError.NotABackup,
            (SettingsBackup.decode("""{"format":"something-else"}""")
                as SettingsBackup.DecodeResult.Failed).error
        )
        val newer = SettingsBackup.encode(emptyMap(), emptyMap(), 1L, "x")
            .replace("\"formatVersion\": 1", "\"formatVersion\": 99")
        assertEquals(
            SettingsBackup.DecodeError.UnsupportedVersion(99),
            (SettingsBackup.decode(newer) as SettingsBackup.DecodeResult.Failed).error
        )
    }

    @Test
    fun `repository export then import restores exactly and keeps credentials`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope)
            val extra = FakeExtraStores()
            val repository = SettingsBackupRepositoryImpl(store, extra, FakePaths())
            store.edit { mutable ->
                mutable[booleanPreferencesKey("player_pill_enabled")] = false
                mutable[intPreferencesKey("grid_size")] = 5
                mutable[longPreferencesKey("storage_chat_id")] = 4242L
                mutable[floatPreferencesKey("text_preview_scale")] = 1.4f
                mutable[stringPreferencesKey("theme")] = "DARK"
                mutable[stringSetPreferencesKey("backup_folders")] = setOf("/a", "/b")
                mutable[PreferenceKeys.API_HASH_ENCRYPTED] = "keep-me"
            }
            extra.data["player_subtitle_appearance"] =
                mapOf("text_scale" to SettingsBackup.Value.FloatValue(1.5f))

            val exported = repository.export("2.3.5")
            assertEquals(6, exported.settingCount) // vc241: channel is a marker, not a setting
            assertFalse(exported.json.contains("keep-me"))

            // Change everything, add a setting the backup does not carry.
            store.edit { mutable ->
                mutable[stringPreferencesKey("theme")] = "LIGHT"
                mutable[intPreferencesKey("grid_size")] = 2
                mutable[stringPreferencesKey("brand_new_setting")] = "gone after import"
            }
            extra.data["player_subtitle_appearance"] =
                mapOf("text_scale" to SettingsBackup.Value.FloatValue(0.5f))

            val result = repository.import(exported.json)
            assertTrue(result is SettingsBackupRepository.ImportResult.Done)
            val summary = (result as SettingsBackupRepository.ImportResult.Done).summary
            assertEquals(6, summary.restoredCount)
            assertEquals(1, summary.removedCount)

            val prefs = store.data.first()
            assertEquals("DARK", prefs[stringPreferencesKey("theme")])
            assertEquals(5, prefs[intPreferencesKey("grid_size")])
            assertEquals(4242L, prefs[longPreferencesKey("storage_chat_id")])
            assertEquals(1.4f, prefs[floatPreferencesKey("text_preview_scale")])
            assertEquals(false, prefs[booleanPreferencesKey("player_pill_enabled")])
            assertEquals(setOf("/a", "/b"), prefs[stringSetPreferencesKey("backup_folders")])
            assertEquals(null, prefs[stringPreferencesKey("brand_new_setting")])
            assertEquals("keep-me", prefs[PreferenceKeys.API_HASH_ENCRYPTED])
            assertEquals(
                SettingsBackup.Value.FloatValue(1.5f),
                extra.data["player_subtitle_appearance"]?.get("text_scale")
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `repository import of a wrong file changes nothing`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope)
            val repository = SettingsBackupRepositoryImpl(store, FakeExtraStores(), FakePaths())
            store.edit { it[stringPreferencesKey("theme")] = "DARK" }
            val result = repository.import("""{"hello":"world"}""")
            assertTrue(result is SettingsBackupRepository.ImportResult.Failed)
            assertEquals(
                SettingsBackupRepository.ImportFailure.NotABackup,
                (result as SettingsBackupRepository.ImportResult.Failed).failure
            )
            assertEquals("DARK", store.data.first()[stringPreferencesKey("theme")])
        } finally {
            scope.cancel()
        }
    }

    private fun newStore(scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(scope = scope) {
            File(
                Files.createTempDirectory("settings-backup-test").toFile(),
                "settings.preferences_pb"
            ).toOkioPath()
        }

    private class FakeExtraStores : ExtraSettingsStores {
        val data = mutableMapOf<String, Map<String, SettingsBackup.Value>>()
        override suspend fun snapshot() = data.toMap()
        override suspend fun restore(
            stores: Map<String, Map<String, SettingsBackup.Value>>
        ): Int {
            var written = 0
            stores.forEach { (name, entries) ->
                data[name] = entries
                written += entries.size
            }
            return written
        }
    }

    private class FakePaths : AppStoragePaths {
        private val root = Files.createTempDirectory("settings-backup-paths").toFile()
        override val filesDir: File = File(root, "files").apply { mkdirs() }
        override val cacheDir: File = File(root, "cache").apply { mkdirs() }
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }
}
