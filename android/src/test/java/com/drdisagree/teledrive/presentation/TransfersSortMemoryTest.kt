package com.drdisagree.teledrive.presentation

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.data.repository.SettingsRepositoryImpl
import com.drdisagree.teledrive.domain.model.TransferSection
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.presentation.transfers.TransfersViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
 * Wait budget for this file's DataStore round-trip assertions.
 *
 * The original 5_000 ms proved to be a CI-runner latency budget, not a
 * correctness bound: across two consecutive CI runs on identical app
 * code, exactly one DataStore round-trip test per run timed out at
 * exactly 5_000 ms, with the victim rotating between files (this file
 * in one run, TransferBubbleLogicTest in the next). A store defect
 * would fail the same test deterministically; a rotating single
 * victim is the signature of contended disk IO on the shared runner
 * (DataStore persists through okio file writes, and the unit-test job
 * runs ~700 tests). 30_000 ms is 6x the observed failure point: a
 * healthy store on a loaded runner passes with room, and a genuinely
 * wedged store (the value never lands) still fails. Only the wait
 * budget changed — every assertion is as it was.
 */
private const val STORE_ROUND_TRIP_TIMEOUT_MS = 30_000L

/**
 * Pins the Transfers sort memory: the chosen sort is written to the same
 * DataStore-backed preferences store that already persists the Files and
 * Gallery sorts, and a fresh screen/ViewModel restores it.
 */
class TransfersSortMemoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        Dispatchers.resetMain()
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
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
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

        override suspend fun enqueuePendingUploads(): AppResult<Int> = AppResult.Success(0)

        override suspend fun enqueueBackupBatch(
            fileIds: List<String>,
            sessionId: String
        ): AppResult<Int> = AppResult.Success(0)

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
