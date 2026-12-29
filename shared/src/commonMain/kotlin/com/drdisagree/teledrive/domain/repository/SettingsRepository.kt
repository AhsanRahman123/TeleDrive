package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.model.migrateCacheLimitOnce
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface SettingsRepository {

    val preferences: Flow<UserPreferences>

    /**
     * vc277 guardian fix (first-paint sort flip): the last BrowsingState
     * this process has already read or written, synchronously readable
     * so a sort surface can seed its remembered sort before first paint
     * instead of painting the default and flipping when the async
     * DataStore read lands. Null only on a truly cold process that has
     * not read preferences yet — that first surface still restores
     * async (named limit in the vc277 gate).
     */
    val cachedBrowsingState: String? get() = null

    suspend fun update(transform: (UserPreferences) -> UserPreferences)

    /**
     * vc243: run the one-time cache-limit clamp (stored 1024 -> 256)
     * and persist it. Returns true when the limit was clamped, so the
     * caller can enforce the new limit straight away. Safe to call on
     * every startup and from the cleanup worker: after the first run
     * it is a no-op and never overrides a limit the user raised later.
     */
    suspend fun migrateCacheLimitOnce(): Boolean {
        val result = migrateCacheLimitOnce(preferences.first())
        if (result.changed) {
            update { migrateCacheLimitOnce(it).preferences }
        }
        return result.clamped
    }

    /** Stored encrypted; returns null until onboarding configures them. */
    suspend fun getTelegramCredentials(): TelegramCredentials?

    suspend fun setTelegramCredentials(credentials: TelegramCredentials)

    /** True when credentials are stored, regardless of whether they can be decrypted. */
    suspend fun hasStoredTelegramCredentials(): Boolean

    suspend fun clearTelegramCredentials()
}
