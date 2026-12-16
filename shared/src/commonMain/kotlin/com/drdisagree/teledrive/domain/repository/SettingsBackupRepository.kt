package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.data.local.preferences.SettingsBackup

/**
 * vc235 item 21: export/import of all settings, customisation and
 * remembered state as one versioned JSON file (see [SettingsBackup]).
 */
interface SettingsBackupRepository {

    /** What an export contains, counted before the file is written anywhere. */
    data class ExportSummary(
        val settingCount: Int,
        val extraStoreCount: Int,
        val json: String,
        val suggestedFileName: String
    )

    /** What an import actually did, counted honestly for the confirmation. */
    data class ImportSummary(
        val restoredCount: Int,
        val skippedCount: Int,
        /** Settings that existed before and were removed because the backup
         * does not carry them (import restores exactly, it does not merge). */
        val removedCount: Int,
        val exportedAtEpochMs: Long,
        val appVersion: String,
        /** vc241: the backup was made for a different storage drive.
         * Settings were imported; the current drive was kept. */
        val differentDrive: Boolean = false,
        /** vc241: [restorePrevious] can undo this import. */
        val canUndo: Boolean = false
    )

    /** vc241: what the confirm dialog needs before anything is applied. */
    data class ImportPreview(
        val contents: SettingsBackup.Contents,
        val differentDrive: Boolean
    )

    sealed interface PreviewResult {
        data class Ready(val preview: ImportPreview) : PreviewResult
        data class Failed(val failure: ImportFailure) : PreviewResult
    }

    /** Why an import did not happen; nothing was changed. */
    sealed interface ImportFailure {
        data object NotABackup : ImportFailure
        data class UnsupportedVersion(val foundVersion: Int) : ImportFailure
        data class Malformed(val detail: String) : ImportFailure
        /** [nothingChanged] is false only if even the rollback failed. */
        data class Io(val message: String, val nothingChanged: Boolean = true) : ImportFailure
    }

    sealed interface ImportResult {
        data class Done(val summary: ImportSummary) : ImportResult
        data class Failed(val failure: ImportFailure) : ImportResult
    }

    /** Builds the backup JSON from the live stores. Writes nothing. */
    suspend fun export(appVersion: String): ExportSummary

    /**
     * Writes the backup to a cache file the platform share sheet can send.
     * Returns the file path, or null when the write failed.
     */
    suspend fun exportToShareFile(appVersion: String): String?

    /**
     * Restores [json] exactly: every current setting the backup does not
     * carry is removed, every value it carries replaces the current one.
     * Encrypted Telegram credentials and login state are never touched.
     * A file that fails validation changes nothing at all.
     */
    suspend fun import(json: String): ImportResult

    /** vc241: validate + wrong-drive check, applying nothing. */
    suspend fun preview(json: String): PreviewResult

    /** vc241: undo the last successful import in this session. */
    suspend fun restorePrevious(): Boolean
}

/**
 * The platform's extra key/value stores beyond the main DataStore settings
 * store (Android: subtitle appearance and playback resume positions in
 * SharedPreferences). Desktop has none and binds [NoOpExtraSettingsStores].
 */
interface ExtraSettingsStores {

    suspend fun snapshot(): Map<String, Map<String, SettingsBackup.Value>>

    /**
     * Replaces each named store's contents with [stores]. Stores the backup
     * does not name are left alone (they may belong to a newer feature);
     * returns how many values were written.
     */
    suspend fun restore(stores: Map<String, Map<String, SettingsBackup.Value>>): Int
}

object NoOpExtraSettingsStores : ExtraSettingsStores {
    override suspend fun snapshot(): Map<String, Map<String, SettingsBackup.Value>> = emptyMap()
    override suspend fun restore(
        stores: Map<String, Map<String, SettingsBackup.Value>>
    ): Int = 0
}
