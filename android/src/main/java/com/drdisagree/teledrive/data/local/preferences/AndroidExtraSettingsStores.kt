package com.drdisagree.teledrive.data.local.preferences

import android.content.Context
import android.content.SharedPreferences
import com.drdisagree.teledrive.domain.repository.ExtraSettingsStores

/**
 * vc235 item 21: the Android-only key/value stores that hold settings and
 * remembered state outside the main DataStore store — subtitle appearance
 * (customisation) and per-file playback resume positions (remembered
 * state). Store names match the SharedPreferences files the player code
 * already uses; this class only reads/writes them generically.
 */
class AndroidExtraSettingsStores(context: Context) : ExtraSettingsStores {

    private val appContext = context.applicationContext

    override suspend fun snapshot(): Map<String, Map<String, SettingsBackup.Value>> =
        STORE_NAMES.associateWith { name ->
            preferences(name).all.mapNotNull { (key, value) ->
                toBackupValue(value)?.let { key to it }
            }.toMap()
        }.filterValues { it.isNotEmpty() }

    override suspend fun restore(
        stores: Map<String, Map<String, SettingsBackup.Value>>
    ): Int {
        var written = 0
        stores.forEach { (name, entries) ->
            if (name !in STORE_NAMES) return@forEach
            val editor = preferences(name).edit().clear()
            entries.forEach { (key, value) ->
                if (writeValue(editor, key, value)) written++
            }
            // vc241: commit, not apply — the import rollback can only
            // work if a failed write is known now, not lost async.
            check(editor.commit()) { "the $name settings could not be written" }
        }
        return written
    }

    private fun preferences(name: String): SharedPreferences =
        appContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun toBackupValue(value: Any?): SettingsBackup.Value? = when (value) {
        is Boolean -> SettingsBackup.Value.Bool(value)
        is Int -> SettingsBackup.Value.IntValue(value)
        is Long -> SettingsBackup.Value.LongValue(value)
        is Float -> SettingsBackup.Value.FloatValue(value)
        is String -> SettingsBackup.Value.StringValue(value)
        is Set<*> -> value.filterIsInstance<String>()
            .takeIf { it.size == value.size }
            ?.let { SettingsBackup.Value.StringSetValue(it.toSet()) }
        else -> null
    }

    private fun writeValue(
        editor: SharedPreferences.Editor,
        key: String,
        value: SettingsBackup.Value
    ): Boolean = when (value) {
        is SettingsBackup.Value.Bool -> { editor.putBoolean(key, value.value); true }
        is SettingsBackup.Value.IntValue -> { editor.putInt(key, value.value); true }
        is SettingsBackup.Value.LongValue -> { editor.putLong(key, value.value); true }
        is SettingsBackup.Value.FloatValue -> { editor.putFloat(key, value.value); true }
        // SharedPreferences has no Double; a double in an Android store can
        // only come from a hand-edited file, and guessing a narrowing would
        // restore a different value than the file carries.
        is SettingsBackup.Value.DoubleValue -> false
        is SettingsBackup.Value.StringValue -> { editor.putString(key, value.value); true }
        is SettingsBackup.Value.StringSetValue -> { editor.putStringSet(key, value.value); true }
    }

    companion object {
        /** Must match PlaybackResumeStore.PREFS and SubtitleAppearanceStore.PREFS. */
        val STORE_NAMES = listOf("player_subtitle_appearance", "video_playback_resume")
    }
}
