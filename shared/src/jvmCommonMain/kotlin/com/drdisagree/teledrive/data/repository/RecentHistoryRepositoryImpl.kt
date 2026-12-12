package com.drdisagree.teledrive.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.drdisagree.teledrive.domain.model.RecentState
import com.drdisagree.teledrive.domain.model.RecentStateCodec
import com.drdisagree.teledrive.domain.repository.RecentHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * vc235 item 23: Recent history in the DataStore settings store, under one
 * key. Living in the settings store is deliberate — the item 21 backup
 * carries it as remembered state, and import restores it exactly.
 */
class RecentHistoryRepositoryImpl(
    private val dataStore: DataStore<Preferences>
) : RecentHistoryRepository {

    override fun observe(): Flow<RecentState> = dataStore.data
        .map { prefs -> RecentStateCodec.decode(prefs[KEY]) }
        .distinctUntilChanged()

    override suspend fun recordOpened(fileId: String) {
        if (fileId.isBlank()) return
        update { it.recordOpened(fileId, System.currentTimeMillis()) }
    }

    override suspend fun dismiss(fileIds: Collection<String>) {
        if (fileIds.isEmpty()) return
        update { it.dismiss(fileIds, System.currentTimeMillis()) }
    }

    override suspend fun clear() {
        update { it.cleared(System.currentTimeMillis()) }
    }

    override suspend fun restore(state: RecentState) {
        dataStore.edit { mutable -> mutable[KEY] = RecentStateCodec.encode(state) }
    }

    private suspend fun update(transform: (RecentState) -> RecentState) {
        dataStore.edit { mutable ->
            val current = RecentStateCodec.decode(mutable[KEY])
            mutable[KEY] = RecentStateCodec.encode(transform(current))
        }
    }

    companion object {
        val KEY = stringPreferencesKey("recent_history_v1")
    }
}
