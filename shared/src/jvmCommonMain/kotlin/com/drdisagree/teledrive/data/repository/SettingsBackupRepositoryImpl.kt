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
import com.drdisagree.teledrive.data.local.preferences.PreferenceKeys
import com.drdisagree.teledrive.data.local.preferences.SettingsBackup
import com.drdisagree.teledrive.domain.repository.ExtraSettingsStores
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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

    /** vc241: settings as they were before the last successful import,
     * kept in memory so the import can be undone in this session. */
    @Volatile
    private var previousSnapshot: Snapshot? = null

    private data class Snapshot(
        val preferences: Map<String, SettingsBackup.Value>,
        val extraStores: Map<String, Map<String, SettingsBackup.Value>>,
        val clearExtraStores: Set<String> = emptySet()
    )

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
            settingCount = preferences.keys.count { it !in SettingsBackup.IDENTITY_KEYS } +
                extra.values.sumOf { it.size },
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

    override suspend fun preview(
        json: String
    ): SettingsBackupRepository.PreviewResult {
        val contents = when (val decoded = SettingsBackup.decode(json)) {
            is SettingsBackup.DecodeResult.Ok -> decoded.contents
            is SettingsBackup.DecodeResult.Failed ->
                return SettingsBackupRepository.PreviewResult.Failed(
                    decodeFailure(decoded.error)
                )
        }
        return try {
            SettingsBackupRepository.PreviewResult.Ready(
                SettingsBackupRepository.ImportPreview(
                    contents = contents,
                    differentDrive = isDifferentDrive(contents)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SettingsBackupRepository.PreviewResult.Failed(
                SettingsBackupRepository.ImportFailure.Io(
                    e.message ?: "current settings could not be read"
                )
            )
        }
    }

    override suspend fun import(
        json: String
    ): SettingsBackupRepository.ImportResult {
        val contents = when (val decoded = SettingsBackup.decode(json)) {
            is SettingsBackup.DecodeResult.Ok -> decoded.contents
            is SettingsBackup.DecodeResult.Failed ->
                return SettingsBackupRepository.ImportResult.Failed(
                    decodeFailure(decoded.error)
                )
        }
        // vc241 atomicity: snapshot everything first. The old flow
        // committed the main store, then wrote the extra stores; a
        // failure in between left a half-applied import while the UI
        // said it "could not finish". Now any failure rolls both stores
        // back to the snapshot before the failure is reported.
        val before = try {
            snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SettingsBackupRepository.ImportResult.Failed(
                SettingsBackupRepository.ImportFailure.Io(
                    e.message ?: "current settings could not be read"
                )
            )
        }
        return try {
            val removed = applyPreferences(contents.preferences)
            val extraWritten = extraStores.restore(contents.extraStores)
            val extraTotal = contents.extraStores.values.sumOf { it.size }
            previousSnapshot = before.copy(clearExtraStores = contents.extraStores.keys)
            SettingsBackupRepository.ImportResult.Done(
                SettingsBackupRepository.ImportSummary(
                    restoredCount = contents.preferences.size + extraWritten,
                    // Unknown stores / unrepresentable values are skipped
                    // by the platform restore; count them, never hide them.
                    skippedCount = contents.skippedCount + (extraTotal - extraWritten),
                    removedCount = removed,
                    exportedAtEpochMs = contents.exportedAtEpochMs,
                    appVersion = contents.appVersion,
                    differentDrive = isDifferentDrive(contents, before),
                    canUndo = true
                )
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) { runCatching { rollback(before, contents) } }
            throw e
        } catch (e: Exception) {
            val rolledBack = runCatching { rollback(before, contents) }.isSuccess
            SettingsBackupRepository.ImportResult.Failed(
                SettingsBackupRepository.ImportFailure.Io(
                    message = e.message ?: "the settings store could not be written",
                    nothingChanged = rolledBack
                )
            )
        }
    }

    override suspend fun restorePrevious(): Boolean {
        val snapshot = previousSnapshot ?: return false
        return try {
            applyPreferences(snapshot.preferences)
            // Stores the import touched but the snapshot lacks must be
            // cleared back, not left holding imported values.
            val stores = (snapshot.extraStores.keys + snapshot.clearExtraStores)
                .associateWith { snapshot.extraStores[it].orEmpty() }
            extraStores.restore(stores)
            previousSnapshot = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun decodeFailure(
        error: SettingsBackup.DecodeError
    ): SettingsBackupRepository.ImportFailure = when (error) {
        SettingsBackup.DecodeError.NotABackup ->
            SettingsBackupRepository.ImportFailure.NotABackup
        is SettingsBackup.DecodeError.UnsupportedVersion ->
            SettingsBackupRepository.ImportFailure.UnsupportedVersion(error.foundVersion)
        is SettingsBackup.DecodeError.Malformed ->
            SettingsBackupRepository.ImportFailure.Malformed(error.detail)
    }

    private suspend fun isDifferentDrive(
        contents: SettingsBackup.Contents,
        before: Snapshot? = null
    ): Boolean {
        val backupDrive = contents.storageChatId ?: return false
        val current = (before ?: snapshot()).preferences[
            PreferenceKeys.STORAGE_CHAT_ID.name
        ] as? SettingsBackup.Value.LongValue
        return current?.value != backupDrive
    }

    private suspend fun snapshot(): Snapshot {
        val preferences = dataStore.data.first().asMap()
            .mapNotNull { (key, value) ->
                if (key.name in SettingsBackup.EXCLUDED_KEYS) null
                else toBackupValue(value)?.let { key.name to it }
            }
            .toMap()
        return Snapshot(preferences, extraStores.snapshot())
    }

    /** Exact restore of the main store; preserved keys are never touched. */
    private suspend fun applyPreferences(
        target: Map<String, SettingsBackup.Value>
    ): Int {
        var removed = 0
        dataStore.edit { mutable ->
            val currentKeys = mutable.asMap().keys.map { it.name }
            currentKeys.forEach { name ->
                if (name !in SettingsBackup.PRESERVED_KEYS && name !in target) {
                    mutable.remove(stringPreferencesKey(name))
                    removed++
                }
            }
            target.forEach { (name, value) ->
                if (name !in SettingsBackup.PRESERVED_KEYS) {
                    writeValue(mutable, name, value)
                }
            }
        }
        return removed
    }

    private suspend fun rollback(
        before: Snapshot,
        attempted: SettingsBackup.Contents
    ) {
        applyPreferences(before.preferences)
        val stores = (before.extraStores.keys + attempted.extraStores.keys)
            .associateWith { before.extraStores[it].orEmpty() }
        extraStores.restore(stores)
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
