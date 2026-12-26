package com.drdisagree.teledrive.presentation.island

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * vc271: Android-only island settings persistence. One flow the
 * island and its in-card customization panel both read, so a
 * change applies live to preview and island identically (they
 * are the same composable). Stored as the export JSON itself.
 */
object IslandSettingsStore {
    private const val PREFS = "island_settings_vc271"
    private const val KEY = "settings_json"

    private val _settings = MutableStateFlow(IslandSettings.DEFAULT)
    val settings: StateFlow<IslandSettings> = _settings
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val stored = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
        if (stored != null) {
            _settings.value = IslandSettings.fromJson(stored)
        }
    }

    fun update(context: Context, next: IslandSettings) {
        val clamped = next.clamped()
        _settings.value = clamped
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, clamped.toJson())
            .apply()
    }

    fun reset(context: Context) = update(context, IslandSettings.DEFAULT)
}
