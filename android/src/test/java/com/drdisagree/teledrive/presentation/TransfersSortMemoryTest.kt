package com.drdisagree.teledrive.presentation

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import com.drdisagree.teledrive.domain.model.BatchEnqueueOutcome
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.presentation.transfers.TransfersViewModel
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Wait budget for this file's DataStore round-trip assertions, and the
 * dispatcher isolation that makes the budget meaningful.
 *
 * History: these waits intermittently burned exactly their full bound
 * in CI (5_000 ms, then 30_000 ms after a previous change raised the
 * bound — the burn simply grew to fill it), with the victim rotating
 * between the DataStore test files from run to run. The JUnit XML from
 * the failing runs rules out a store defect and rules out general
 * runner slowness: in the same class, same JVM, seconds apart,
 * functionally identical round trips complete in 0.005–0.017 s while
 * one wait starves for its whole bound, and the rest of the ~700-test
 * suite runs at full speed throughout. What the starved waits share
 * is that the value they await is delivered by coroutines running on
 * JVM-wide shared dispatcher pools — DataStore's write actor and data
 * flow on Dispatchers.IO, the ViewModel's writes on Dispatchers.Main —
 * pools that every other test in the fork also queues work on. A wait
 * whose delivery depends on those pools measures the fork's pool
 * weather, not the store.
 *
 * The fix is isolation, not a bigger budget: the store's scope and
 * Dispatchers.Main (installed in setUp) now run on two single-thread
 * dispatchers this class owns and closes in tearDown, so the whole
 * round trip — ViewModel launch, DataStore actor, file write, flow
 * read — executes on threads no other test can starve. The bound is
 * back to the original 5_000 ms: a healthy round trip measures
 * ~0.015 s, so 5 s is headroom, not a target. Every assertion is as
 * it was; only the dispatchers the work runs on changed.
 */
private const val STORE_ROUND_TRIP_TIMEOUT_MS = 5_000L

/**
 * Pins the Transfers sort memory: the chosen sort is written to the same
 * DataStore-backed preferences store that already persists the Files and
 * Gallery sorts, and a fresh screen/ViewModel restores it.
 */
class TransfersSortMemoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    // Dedicated threads owned by this class (see the note on
    // STORE_ROUND_TRIP_TIMEOUT_MS): Main and the DataStore scope run
    // here, never on the fork's shared Dispatchers.IO / test-Main.
    private val mainDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val storeDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        Dispatchers.resetMain()
        mainDispatcher.close()
        storeDispatcher.close()
    }

    @Test
    fun defaultSortOrderIsPriorityWhenNothingStored() = runBlocking {
        val settings = newSettingsRepository()

        assertEquals("PRIORITY", settings.preferences.first().transfersSortOrder)

        val viewModel = TransfersViewModel(FakeTransferRepository, settings)
        assertEquals("PRIORITY", viewModel.sortOrder.value)
    }

    @Test
    fun sortOrderChangeIsWrittenToTheStore() = runBlocking {
        val settings = newSettingsRepository()
        val viewModel = TransfersViewModel(FakeTransferRepository, settings)

        viewModel.setSortOrder("NAME")

        val stored = withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
            settings.preferences.first { it.transfersSortOrder == "NAME" }
        }
        assertEquals("NAME", stored.transfersSortOrder)
    }

    @Test
    fun freshViewModelRestoresTheStoredSortOrder() = runBlocking {
        val settings = newSettingsRepository()
        settings.update { it.copy(transfersSortOrder = "NEWEST") }

        // A new ViewModel over the same store stands in for re-entering the
        // Transfers screen (or relaunching the app): the sort comes back.
        val viewModel = TransfersViewModel(FakeTransferRepository, settings)
        val restored = withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
            viewModel.sortOrder.first { it == "NEWEST" }
        }
        assertEquals("NEWEST", restored)
    }

    @Test
    fun storedSortOrderSurvivesAFreshRepositoryOverTheSameStore() = runBlocking {
        val store = newStore()
        val writer = SettingsRepositoryImpl(store, IdentityCipher)
        writer.update { it.copy(transfersSortOrder = "OLDEST") }

        // SettingsRepositoryImpl is stateless: a second instance can only see
        // the value if it round-tripped through the DataStore file.
        val reader = SettingsRepositoryImpl(store, IdentityCipher)
        assertEquals("OLDEST", reader.preferences.first().transfersSortOrder)

        val viewModel = TransfersViewModel(FakeTransferRepository, reader)
        val restored = withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
            viewModel.sortOrder.first { it == "OLDEST" }
        }
        assertEquals("OLDEST", restored)
    }

    private fun newStore() = PreferenceDataStoreFactory.createWithPath(
        scope = CoroutineScope(storeDispatcher + SupervisorJob()).also { scopes += it }
    ) {
        // The file must not exist yet: DataStore treats a pre-created empty
        // file as corrupt.
        File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
    }

    private fun newSettingsRepository(): SettingsRepository =
        SettingsRepositoryImpl(newStore(), IdentityCipher)

    private object IdentityCipher : CredentialCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }

    private object FakeTransferRepository : TransferRepository {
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

        override suspend fun uploadQueueGeneration(): Long = 0L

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
}
