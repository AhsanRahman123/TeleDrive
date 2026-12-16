package com.drdisagree.teledrive.data.local.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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

/** vc241: backup import must never wedge, half-apply, or move drives. */
class Vc241BackupSafetyTest {

    @Test
    fun `decode never throws on planted crash shapes`() {
        // Each of these crashed the old .jsonPrimitive access.
        val shapes = listOf(
            """{"format":{},"formatVersion":1,"preferences":{}}""",
            """{"format":[],"formatVersion":{},"preferences":{}}""",
            """{"format":"${SettingsBackup.FORMAT_ID}","formatVersion":[],"preferences":{}}""",
            """{"format":"${SettingsBackup.FORMAT_ID}","formatVersion":1,
               "exportedAtEpochMs":{},"appVersion":[],
               "preferences":{"theme":{"type":{},"value":"DARK"},
                              "grid":{"type":"int","value":{}}}}""",
            """{"format":"${SettingsBackup.FORMAT_ID}","formatVersion":1,
               "preferences":{},"extraStores":[]}""",
            """{"format":"${SettingsBackup.FORMAT_ID}","formatVersion":1,
               "preferences":{},"extraStores":{"s":"nope"}}""",
            "", "   ", "null", "[]", "{\"format\":"
        )
        shapes.forEach { shape ->
            // Must return a result, never throw.
            SettingsBackup.decode(shape)
        }
        val empty = SettingsBackup.decode("") as SettingsBackup.DecodeResult.Failed
        assertTrue(empty.error is SettingsBackup.DecodeError.Malformed)
        val damagedExtra = SettingsBackup.decode(shapes[4])
        assertTrue(damagedExtra is SettingsBackup.DecodeResult.Failed)
        val skippedStore = (SettingsBackup.decode(shapes[5])
            as SettingsBackup.DecodeResult.Ok).contents
        assertEquals(1, skippedStore.skippedCount)
    }

    @Test
    fun `decode refuses entry floods whole`() {
        val many = buildString {
            append("""{"format":"${SettingsBackup.FORMAT_ID}","formatVersion":1,"preferences":{""")
            repeat(SettingsBackup.MAX_ENTRIES + 1) { i ->
                if (i > 0) append(',')
                append(""""k$i":{"type":"int","value":1}""")
            }
            append("}}")
        }
        assertTrue(SettingsBackup.decode(many) is SettingsBackup.DecodeResult.Failed)
    }

    @Test
    fun `wrong drive backup warns and never moves the channel`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope)
            val repo = SettingsBackupRepositoryImpl(store, FakeExtra(), FakePaths())
            store.edit {
                it[longPreferencesKey("storage_chat_id")] = 111L
                it[booleanPreferencesKey("onboarding_complete")] = true
                it[stringPreferencesKey("theme")] = "LIGHT"
            }
            val foreign = SettingsBackup.encode(
                mapOf(
                    "storage_chat_id" to SettingsBackup.Value.LongValue(999L),
                    "onboarding_complete" to SettingsBackup.Value.Bool(false),
                    "theme" to SettingsBackup.Value.StringValue("DARK")
                ),
                emptyMap(), 1L, "x"
            )
            val preview = repo.preview(foreign)
            assertTrue(preview is SettingsBackupRepository.PreviewResult.Ready)
            assertTrue(
                (preview as SettingsBackupRepository.PreviewResult.Ready)
                    .preview.differentDrive
            )
            val result = repo.import(foreign)
            assertTrue(result is SettingsBackupRepository.ImportResult.Done)
            val summary = (result as SettingsBackupRepository.ImportResult.Done).summary
            assertTrue(summary.differentDrive)
            assertEquals(1, summary.restoredCount)
            val prefs = store.data.first()
            assertEquals(111L, prefs[longPreferencesKey("storage_chat_id")])
            assertEquals(true, prefs[booleanPreferencesKey("onboarding_complete")])
            assertEquals("DARK", prefs[stringPreferencesKey("theme")])

            // A backup with no channel must not delete the current one.
            val noChannel = SettingsBackup.encode(
                mapOf("theme" to SettingsBackup.Value.StringValue("LIGHT")),
                emptyMap(), 1L, "x"
            )
            repo.import(noChannel)
            assertEquals(
                111L,
                store.data.first()[longPreferencesKey("storage_chat_id")]
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `extra store failure rolls the main store back`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope)
            val extra = FakeExtra(failRestore = true)
            val repo = SettingsBackupRepositoryImpl(store, extra, FakePaths())
            store.edit { it[stringPreferencesKey("theme")] = "LIGHT" }
            val json = SettingsBackup.encode(
                mapOf("theme" to SettingsBackup.Value.StringValue("DARK")),
                mapOf("s" to mapOf("k" to SettingsBackup.Value.IntValue(1))),
                1L, "x"
            )
            val result = repo.import(json)
            assertTrue(result is SettingsBackupRepository.ImportResult.Failed)
            val failure = (result as SettingsBackupRepository.ImportResult.Failed).failure
            assertTrue(failure is SettingsBackupRepository.ImportFailure.Io)
            assertTrue(
                (failure as SettingsBackupRepository.ImportFailure.Io).nothingChanged
            )
            // Not half-applied: theme is back to what it was.
            assertEquals("LIGHT", store.data.first()[stringPreferencesKey("theme")])
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `undo restores previous settings and clears imported extra stores`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = newStore(scope)
            val extra = FakeExtra()
            val repo = SettingsBackupRepositoryImpl(store, extra, FakePaths())
            store.edit { it[stringPreferencesKey("theme")] = "LIGHT" }
            val json = SettingsBackup.encode(
                mapOf("theme" to SettingsBackup.Value.StringValue("DARK")),
                mapOf("newstore" to mapOf("k" to SettingsBackup.Value.IntValue(1))),
                1L, "x"
            )
            val done = repo.import(json) as SettingsBackupRepository.ImportResult.Done
            assertTrue(done.summary.canUndo)
            assertEquals("DARK", store.data.first()[stringPreferencesKey("theme")])
            assertTrue(repo.restorePrevious())
            assertEquals("LIGHT", store.data.first()[stringPreferencesKey("theme")])
            assertEquals(emptyMap<String, SettingsBackup.Value>(), extra.data["newstore"])
            assertFalse(repo.restorePrevious())
        } finally {
            scope.cancel()
        }
    }

    private fun newStore(scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(scope = scope) {
            File(
                Files.createTempDirectory("vc241-backup-test").toFile(),
                "settings.preferences_pb"
            ).toOkioPath()
        }

    private class FakeExtra(
        private val failRestore: Boolean = false
    ) : ExtraSettingsStores {
        val data = mutableMapOf<String, Map<String, SettingsBackup.Value>>()
        private var restoreCalls = 0
        override suspend fun snapshot() = data.toMap()
        override suspend fun restore(
            stores: Map<String, Map<String, SettingsBackup.Value>>
        ): Int {
            restoreCalls++
            // Fail the import apply once; the rollback must succeed.
            if (failRestore && restoreCalls == 1) error("planted extra failure")
            var written = 0
            stores.forEach { (name, entries) ->
                data[name] = entries
                written += entries.size
            }
            return written
        }
    }

    private class FakePaths : AppStoragePaths {
        private val root = Files.createTempDirectory("vc241-backup-paths").toFile()
        override val filesDir: File = File(root, "files").apply { mkdirs() }
        override val cacheDir: File = File(root, "cache").apply { mkdirs() }
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }
}
