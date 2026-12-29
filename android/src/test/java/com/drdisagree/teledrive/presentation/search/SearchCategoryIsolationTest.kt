package com.drdisagree.teledrive.presentation.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.drdisagree.teledrive.core.files.BrowsingState
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.files.FileClipboard
import java.lang.reflect.Proxy
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * vc244 fault 6: a Home category tile (Documents / Audio / Archives)
 * opens Search with that category, but the plain Search query persisted
 * from an earlier session was restored on top of it — category AND the
 * stale text matched nothing, so the section read "No results" while
 * the files sat right there.
 *
 * The isolation contract under test:
 *  - opened WITH a route category: query starts empty, the category is
 *    seeded at construction, results are the section's files, and the
 *    persisted plain query is neither restored nor overwritten —
 *    typing (or clearing) inside the section leaves it untouched;
 *  - opened WITHOUT one (plain Search): the persisted query restores
 *    exactly as before and typing still writes back (two-way door);
 *  - an unknown category name falls back to plain Search behaviour.
 *
 * The fake repository applies nameQuery AND categories together, the
 * same conjunction the production query issues, so a restored stale
 * query really would empty these results.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchCategoryIsolationTest {

    // viewModelScope needs a Main; a dedicated single thread this class
    // owns (the TransfersSortMemoryTest pattern), never the fork's
    // shared pools. Debounces run in real time against it.
    private val mainDispatcher: ExecutorCoroutineDispatcher =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainDispatcher.close()
    }

    private val files = listOf(
        file("zip", "backup.zip", FileCategory.ARCHIVE),
        file("pdf", "report.pdf", FileCategory.DOCUMENT),
        file("mp3", "song.mp3", FileCategory.AUDIO),
        file("jpg", "photo.jpg", FileCategory.IMAGE)
    )

    private fun file(id: String, name: String, category: FileCategory) = DriveFile(
        id = id,
        folderId = null,
        name = name,
        sizeBytes = 1L,
        mimeType = "application/octet-stream",
        category = category,
        localPath = null,
        contentHash = null,
        chatId = null,
        messageId = null,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.NONE,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )

    private class FakeSettings(savedQuery: String?) : SettingsRepository {
        val state = MutableStateFlow(
            UserPreferences(
                browsingState = BrowsingState.put("", "search.query", savedQuery)
            )
        )
        override val preferences: Flow<UserPreferences> = state
        override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
            state.value = transform(state.value)
        }
        override suspend fun getTelegramCredentials(): TelegramCredentials? = null
        override suspend fun setTelegramCredentials(credentials: TelegramCredentials) = Unit
        override suspend fun hasStoredTelegramCredentials(): Boolean = false
        override suspend fun clearTelegramCredentials() = Unit

        fun persistedQuery(): String? =
            BrowsingState.get(state.value.browsingState, "search.query")
    }

    private inline fun <reified T : Any> lenient(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            when (method.name) {
                "toString" -> "Lenient<${T::class.java.simpleName}>"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as T

    private fun fileRepository(): FileRepository {
        val delegate = lenient<FileRepository>()
        return object : FileRepository by delegate {
            override fun observeFiles(spec: FileQuerySpec): Flow<List<DriveFile>> =
                flowOf(
                    files.filter { file ->
                        val nameQuery = spec.nameQuery
                        (spec.categories.isEmpty() || file.category in spec.categories) &&
                            (nameQuery.isNullOrBlank() ||
                                file.name.contains(nameQuery, ignoreCase = true))
                    }
                )

            override fun searchFolders(
                nameQuery: String,
                showHidden: Boolean,
                showArchived: Boolean,
                allDrives: Boolean,
                sortField: FileSortField,
                sortDirection: SortDirection
            ): Flow<List<DriveFolder>> = flowOf(emptyList())
        }
    }

    /** A constructed VM plus the handles that keep its flows subscribed. */
    private inner class Harness(category: String?, savedQuery: String? = "txt") {
        val settings = FakeSettings(savedQuery)
        private val transfers = lenient<TransferRepository>()
        private val repository = fileRepository()
        val viewModel = SearchViewModel(
            SavedStateHandle(mapOf<String, Any?>("category" to category)),
            repository,
            lenient<TrashRepository>(),
            transfers,
            MakeAvailableOfflineUseCase(repository, transfers),
            FileClipboard(),
            settings
        )
        private val store = ViewModelStore().apply { put("search", viewModel) }
        private val scope = CoroutineScope(Dispatchers.Default + Job())
        private val collector = scope.launch { viewModel.uiState.collect { } }

        val state: SearchUiState get() = viewModel.uiState.value

        suspend fun await(description: String, condition: () -> Boolean) {
            val deadline = System.currentTimeMillis() + 8_000
            while (!condition()) {
                if (System.currentTimeMillis() > deadline) {
                    fail(
                        "Timed out waiting for $description; state=$state " +
                            "persisted=${settings.persistedQuery()}"
                    )
                }
                delay(25)
            }
        }

        suspend fun close() {
            collector.cancel()
            scope.cancel()
            store.clear()
            // Let the cancelled viewModelScope children finish on Main
            // while it is still installed; completing after resetMain
            // throws in the completion handler and pollutes the suite.
            delay(250)
        }
    }

    @Test
    fun `category sections ignore the persisted plain query`() = runBlocking {
        val expected = mapOf(
            FileCategory.ARCHIVE to "zip",
            FileCategory.DOCUMENT to "pdf",
            FileCategory.AUDIO to "mp3"
        )
        for ((category, expectedId) in expected) {
            val harness = Harness(category.name)
            try {
                harness.await("$category results") {
                    harness.state.results.map { it.id } == listOf(expectedId) &&
                        !harness.state.searching
                }
                assertEquals("$category query", "", harness.state.query)
                assertEquals("$category filter", category, harness.state.filters.category)
                // Past the 600 ms write-back debounce: the saved plain
                // query must still be exactly what it was.
                delay(900)
                assertEquals("$category persisted", "txt", harness.settings.persistedQuery())
                assertEquals("$category query after debounce", "", harness.state.query)
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun `plain search still restores the persisted query`() = runBlocking {
        val harness = Harness(category = null)
        try {
            harness.await("restored query") { harness.state.query == "txt" }
            assertNull(harness.state.filters.category)
            delay(900)
            assertEquals("txt", harness.settings.persistedQuery())
        } finally {
            harness.close()
        }
    }

    @Test
    fun `typing and clearing inside a category never overwrite the persisted query`() =
        runBlocking {
            val harness = Harness(FileCategory.ARCHIVE.name)
            try {
                harness.await("archive results") {
                    harness.state.results.map { it.id } == listOf("zip")
                }
                harness.viewModel.setQuery("backup")
                harness.await("typed query applied") {
                    harness.state.query == "backup" &&
                        harness.state.results.map { it.id } == listOf("zip")
                }
                delay(900)
                assertEquals("txt", harness.settings.persistedQuery())

                // Clearing inside the section must not erase the plain
                // Search memory either (two-way door stays shut both ways).
                harness.viewModel.setQuery("")
                harness.await("cleared query applied") { harness.state.query == "" }
                delay(900)
                assertEquals("txt", harness.settings.persistedQuery())
            } finally {
                harness.close()
            }
        }

    @Test
    fun `plain search typing still writes back and clearing still erases`() = runBlocking {
        val harness = Harness(category = null)
        try {
            harness.await("restored query") { harness.state.query == "txt" }
            harness.viewModel.setQuery("photo")
            harness.await("write-back") { harness.settings.persistedQuery() == "photo" }
            harness.viewModel.setQuery("")
            harness.await("erase") { harness.settings.persistedQuery() == null }
            assertTrue(harness.state.query.isEmpty())
        } finally {
            harness.close()
        }
    }

    @Test
    fun `unknown category name falls back to plain search restore`() = runBlocking {
        val harness = Harness(category = "NOPE")
        try {
            harness.await("restored query") { harness.state.query == "txt" }
            assertNull(harness.state.filters.category)
        } finally {
            harness.close()
        }
    }
}
