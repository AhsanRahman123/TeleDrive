package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.domain.model.BatchEnqueueOutcome
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferSort
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.TransferTypeFilter
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc241: the ViewModel pages each section with a growing window, search and
 * filter reset the window, and hasMore follows the SQL matched total — the
 * 200-row cap no longer hides rows. (SQL itself is covered by
 * TransfersPagingTest in :shared.)
 */
class TransfersPagingViewModelTest {

    private val scope = CoroutineScope(Dispatchers.Default + Job())

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun task(i: Int, name: String = "file-$i.bin") = TransferTask(
        id = "t-$i",
        type = TransferType.DOWNLOAD,
        fileId = null,
        displayName = name,
        sizeBytes = 100,
        transferredBytes = 0,
        state = TransferState.QUEUED,
        priority = 0,
        errorMessage = null,
        speedBytesPerSecond = 0,
        createdAt = i.toLong(),
        updatedAt = i.toLong(),
        completedAt = null
    )

    private class FakeSettings : SettingsRepository {
        private val state = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = state
        override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
            state.value = transform(state.value)
        }
        override suspend fun getTelegramCredentials(): TelegramCredentials? = null
        override suspend fun setTelegramCredentials(credentials: TelegramCredentials) = Unit
        override suspend fun hasStoredTelegramCredentials(): Boolean = false
        override suspend fun clearTelegramCredentials() = Unit
    }

    private class FakeTransfers(
        val rows: MutableStateFlow<List<TransferTask>>
    ) : TransferRepository {
        private fun matching(
            section: TransferSection,
            search: String,
            filter: TransferTypeFilter
        ): List<TransferTask> = rows.value.filter { task ->
            val inSection = when (section) {
                TransferSection.ACTIVE ->
                    task.state == TransferState.QUEUED || task.state == TransferState.RUNNING
                TransferSection.PAUSED -> task.state == TransferState.PAUSED
                TransferSection.FAILED -> task.state == TransferState.FAILED
                TransferSection.COMPLETED -> task.state == TransferState.COMPLETED
            }
            inSection && (search.isBlank() ||
                task.displayName.contains(search, ignoreCase = true))
        }

        override fun observeSectionPage(
            section: TransferSection,
            search: String,
            filter: TransferTypeFilter,
            sort: TransferSort,
            limit: Int
        ): Flow<List<TransferTask>> =
            if (search == "boom") {
                kotlinx.coroutines.flow.flow { throw IllegalStateException("db gone") }
            } else {
                rows.map { matching(section, search, filter).take(limit) }
            }

        override fun observeSectionMatchCount(
            section: TransferSection,
            search: String,
            filter: TransferTypeFilter
        ): Flow<Int> = rows.map { matching(section, search, filter).size }

        override fun observeSection(
            section: TransferSection,
            limit: Int
        ): Flow<List<TransferTask>> = flowOf(emptyList())

        override fun observeSectionCount(section: TransferSection): Flow<Int> = flowOf(0)
        override fun observeActiveCount(): Flow<Int> = flowOf(0)
        override fun observeActiveForFile(fileId: String): Flow<TransferTask?> = flowOf(null)
        override fun observeActiveDownloads(): Flow<List<TransferTask>> = flowOf(emptyList())
        override suspend fun enqueueUpload(fileId: String, priority: Int): AppResult<String> =
            AppResult.Success(fileId)
        override suspend fun uploadQueueGeneration(): Long = 0
        override suspend fun enqueueUploadForGeneration(
            fileId: String,
            generation: Long
        ): AppResult<Boolean> = AppResult.Success(true)
        override suspend fun enqueuePendingUploads(): AppResult<BatchEnqueueOutcome> =
            AppResult.Success(BatchEnqueueOutcome())
        override suspend fun enqueueBackupBatch(
            fileIds: List<String>,
            sessionId: String
        ): AppResult<BatchEnqueueOutcome> = AppResult.Success(BatchEnqueueOutcome())
        override suspend fun enqueueDownload(fileId: String, priority: Int): AppResult<String> =
            AppResult.Success(fileId)
        override suspend fun pause(id: String) = Unit
        override suspend fun resume(id: String) = Unit
        override suspend fun cancel(id: String) = Unit
        override suspend fun cancelForFiles(fileIds: List<String>) = Unit
        override suspend fun retry(id: String) = Unit
        override suspend fun setPriority(id: String, priority: Int) = Unit
        override suspend fun pauseAll() = Unit
        override suspend fun resumeAll() = Unit
        override suspend fun cancelAll() = Unit
        override suspend fun clearFinished() = Unit
        override suspend fun recoverOrphanedTransfers() = Unit
    }

    private fun viewModel(rows: MutableStateFlow<List<TransferTask>>): TransfersViewModel {
        val vm = TransfersViewModel(FakeTransfers(rows), FakeSettings())
        scope.launch { vm.uiState.collect { } }
        return vm
    }

    private suspend fun awaitState(
        vm: TransfersViewModel,
        condition: (TransfersUiState) -> Boolean
    ): TransfersUiState = withTimeout(10_000) {
        while (!condition(vm.uiState.value)) delay(10)
        vm.uiState.value
    }

    @Test
    fun `loadMore grows the window until every row is reachable`() = runBlocking {
        val rows = MutableStateFlow((0 until 450).map { task(it) })
        val vm = viewModel(rows)

        var state = awaitState(vm) { it.active.size == 200 }
        assertEquals(450, state.activeTotal)
        assertTrue(state.activeHasMore)

        vm.loadMore(TransferSection.ACTIVE)
        state = awaitState(vm) { it.active.size == 400 }
        assertTrue(state.activeHasMore)

        vm.loadMore(TransferSection.ACTIVE)
        state = awaitState(vm) { it.active.size == 450 }
        assertFalse(state.activeHasMore)
        assertEquals(450, state.active.map { it.id }.toSet().size)
        assertEquals("t-449", state.active.last().id)
    }

    @Test
    fun `search reaches beyond the first page and resets the window`() = runBlocking {
        val rows = MutableStateFlow(
            (0 until 300).map { task(it) } + task(999, name = "needle.mkv")
        )
        val vm = viewModel(rows)
        awaitState(vm) { it.active.size == 200 }
        vm.loadMore(TransferSection.ACTIVE)
        awaitState(vm) { it.active.size == 301 }

        vm.setSearchQuery("needle")
        val state = awaitState(vm) { it.activeTotal == 1 }
        assertEquals(listOf("t-999"), state.active.map { it.id })
        assertFalse(state.activeHasMore)

        vm.setSearchQuery("")
        val cleared = awaitState(vm) { it.activeTotal == 301 }
        // Window was reset by the query change, not left at 400.
        assertEquals(200, cleared.active.size)
        assertTrue(cleared.activeHasMore)
    }

    @Test
    fun `a failed query shows an error and the next query recovers`() = runBlocking {
        val rows = MutableStateFlow((0 until 5).map { task(it) })
        val vm = viewModel(rows)
        awaitState(vm) { it.active.size == 5 }

        vm.setSearchQuery("boom")
        val failed = awaitState(vm) { it.error != null }
        assertEquals("db gone", failed.error)

        // The catch is per query: clearing the search loads again instead
        // of leaving the screen frozen on the error forever.
        vm.setSearchQuery("")
        val recovered = awaitState(vm) { it.error == null && it.active.size == 5 }
        assertEquals(5, recovered.activeTotal)
    }

    @Test
    fun `empty table is loaded and not an error`() = runBlocking {
        val vm = viewModel(MutableStateFlow(emptyList()))
        val state = awaitState(vm) { !it.loading }
        assertEquals(0, state.activeTotal)
        assertEquals(null, state.error)
        assertFalse(state.activeHasMore)
    }
}
