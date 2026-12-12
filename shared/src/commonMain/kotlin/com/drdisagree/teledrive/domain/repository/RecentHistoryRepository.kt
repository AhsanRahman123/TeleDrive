package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.domain.model.RecentState
import kotlinx.coroutines.flow.Flow

/**
 * vc235 item 23: the Recent section's opened-history store. Backed by the
 * DataStore settings store, so the item 21 settings backup carries it as
 * remembered state and clearing it is a settings write, not a file delete.
 */
interface RecentHistoryRepository {

    fun observe(): Flow<RecentState>

    /** Records that [fileId] was opened now; re-opening moves it to front. */
    suspend fun recordOpened(fileId: String)

    /** Removes files from Recent until they are opened or re-added. */
    suspend fun dismiss(fileIds: Collection<String>)

    /** Clears opened history and hides everything added up to now. */
    suspend fun clear()

    /** Restores a previous state wholesale — the Undo behind clear/dismiss. */
    suspend fun restore(state: RecentState)
}

/** For direct constructions (tests) that must not record anything. */
object NoOpRecentHistoryRepository : RecentHistoryRepository {
    override fun observe(): Flow<RecentState> =
        kotlinx.coroutines.flow.flowOf(RecentState())

    override suspend fun recordOpened(fileId: String) = Unit
    override suspend fun dismiss(fileIds: Collection<String>) = Unit
    override suspend fun clear() = Unit
    override suspend fun restore(state: RecentState) = Unit
}
