package com.drdisagree.teledrive.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.data.local.preferences.SettingsBackup
import com.drdisagree.teledrive.domain.repository.ExtraSettingsStores
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * vc235 item 21: generic dump/restore of the DataStore settings store.
 *
 * Generic on purpose: settings, customisation (item 8) and remembered
 * state (item 20, Recent) all land in this one store, and a hand-kept
 * field list would silently stop covering them the day another feature
 * adds a key. The only keys held back are the encrypted Telegram
 * credentials ([SettingsBackup.EXCLUDED_KEYS]).
 */
class SettingsBackupRepositoryImpl(
    private val dataStore: DataStore<Preferences>,
    private val extraStores: ExtraSettingsStores,
    private val storagePaths: AppStoragePaths
) : SettingsBackupRepository {

    override suspend fun export(
        appVersion: String
    ): SettingsBackupRepository.ExportSummary {
        val now = System.currentTimeMillis()
        val preferences = dataStore.data.first().asMap()
            .mapNotNull { (key, value) ->
                if (key.name in SettingsBackup.EXCLUDED_KEYS) {
                    null
                } else {
                    toBackupValue(value)?.let { key.name to it }
                }
            }
            .toMap()
        val extra = extraStores.snapshot()
        val json = SettingsBackup.encode(
            preferences = preferences,
            extraStores = extra,
            exportedAtEpochMs = now,
            appVersion = appVersion
        )
        return SettingsBackupRepository.ExportSummary(
            settingCount = preferences.size + extra.values.sumOf { it.size },
            extraStoreCount = extra.size,
            json = json,
            suggestedFileName = suggestedFileName(now)
        )
    }

    override suspend fun exportToShareFile(appVersion: String): String? {
        val summary = export(appVersion)
        return withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(storagePaths.cacheDir, "settings-backup").apply { mkdirs() }
                // One rolling share file: a stale backup must never be
                // shareable by accident after a newer export.
                dir.listFiles()?.forEach { it.delete() }
                val file = File(dir, summary.suggestedFileName)
                file.writeText(summary.json)
                file.absolutePath
            }.getOrNull()
        }
    }

    override suspend fun import(
        json: String
    ): SettingsBackupRepository.ImportResult {
        val contents = when (val decoded = SettingsBackup.decode(json)) {
            is SettingsBackup.DecodeResult.Ok -> decoded.contents
            is SettingsBackup.DecodeResult.Failed -> return SettingsBackupRepository.ImportResult.Failed(
                when (val error = decoded.error) {
                    SettingsBackup.DecodeError.NotABackup ->
                        SettingsBackupRepository.ImportFailure.NotABackup
                    is SettingsBackup.DecodeError.UnsupportedVersion ->
                        SettingsBackupRepository.ImportFailure.UnsupportedVersion(error.foundVersion)
                    is SettingsBackup.DecodeError.Malformed ->
                        SettingsBackupRepository.ImportFailure.Malformed(error.detail)
                }
            )
        }
        return try {
            var removed = 0
            dataStore.edit { mutable ->
                // Exact restore: clear everything the backup does not carry,
                // except the excluded credentials, which import never touches.
                val currentKeys = mutable.asMap().keys.map { it.name }
                currentKeys.forEach { name ->
                    if (name !in SettingsBackup.EXCLUDED_KEYS &&
                        name !in contents.preferences
                    ) {
                        mutable.remove(stringPreferencesKey(name))
                        removed++
                    }
                }
                contents.preferences.forEach { (name, value) ->
                    writeValue(mutable, name, value)
                }
            }
            val extraWritten = extraStores.restore(contents.extraStores)
            SettingsBackupRepository.ImportResult.Done(
                SettingsBackupRepository.ImportSummary(
                    restoredCount = contents.preferences.size + extraWritten,
                    skippedCount = contents.skippedCount,
                    removedCount = removed,
                    exportedAtEpochMs = contents.exportedAtEpochMs,
                    appVersion = contents.appVersion
                )
            )
        } catch (e: Exception) {
            SettingsBackupRepository.ImportResult.Failed(
                SettingsBackupRepository.ImportFailure.Io(
                    e.message ?: "the settings store could not be written"
                )
            )
        }
    }

    private fun suggestedFileName(nowEpochMs: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(nowEpochMs))
        return "pranto-drive-settings-$stamp.json"
    }

    private fun toBackupValue(value: Any): SettingsBackup.Value? = when (value) {
        is Boolean -> SettingsBackup.Value.Bool(value)
        is Int -> SettingsBackup.Value.IntValue(value)
        is Long -> SettingsBackup.Value.LongValue(value)
        is Float -> SettingsBackup.Value.FloatValue(value)
        is Double -> SettingsBackup.Value.DoubleValue(value)
        is String -> SettingsBackup.Value.StringValue(value)
        is Set<*> -> value.filterIsInstance<String>()
            .takeIf { it.size == value.size }
            ?.let { SettingsBackup.Value.StringSetValue(it.toSet()) }
        else -> null
    }

    private fun writeValue(
        mutable: androidx.datastore.preferences.core.MutablePreferences,
        name: String,
        value: SettingsBackup.Value
    ) {
        when (value) {
            is SettingsBackup.Value.Bool -> mutable[booleanPreferencesKey(name)] = value.value
            is SettingsBackup.Value.IntValue -> mutable[intPreferencesKey(name)] = value.value
            is SettingsBackup.Value.LongValue -> mutable[longPreferencesKey(name)] = value.value
            is SettingsBackup.Value.FloatValue -> mutable[floatPreferencesKey(name)] = value.value
            is SettingsBackup.Value.DoubleValue -> mutable[doublePreferencesKey(name)] = value.value
            is SettingsBackup.Value.StringValue -> mutable[stringPreferencesKey(name)] = value.value
            is SettingsBackup.Value.StringSetValue ->
                mutable[stringSetPreferencesKey(name)] = value.value
        }
    }
}
