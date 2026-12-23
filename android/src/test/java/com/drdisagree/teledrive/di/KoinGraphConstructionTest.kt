package com.drdisagree.teledrive.di

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.drdisagree.teledrive.core.archive.ArchiveDownloadQueueControl
import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.archive.ArchiveDownloadReporter
import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.core.logging.DebugLogRecorder
import com.drdisagree.teledrive.core.media.OnlineLyricsCache
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.permissions.PermissionChecker
import com.drdisagree.teledrive.core.power.PowerMonitor
import com.drdisagree.teledrive.core.publish.ManifestPostReplacer
import com.drdisagree.teledrive.core.publish.ParkedPublishActions
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.repository.FileManifestPublisher
import com.drdisagree.teledrive.core.security.AppLockManager
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.core.transfer.UploadCopyCleanupService
import com.drdisagree.teledrive.core.update.UpdateChecker
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.PendingUploadCleanupDao
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.data.repository.LocalDataWiper
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.BackupDriveRepository
import com.drdisagree.teledrive.domain.repository.BackupRepository
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.ExclusionRepository
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.ProxyRepository
import com.drdisagree.teledrive.domain.repository.NoOpRecentHistoryRepository
import com.drdisagree.teledrive.domain.repository.RecentHistoryRepository
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.StorageExplorerRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TelegramAuthRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.useCaseModule
import com.drdisagree.teledrive.presentation.AppViewModel
import com.drdisagree.teledrive.presentation.channels.ChannelsViewModel
import com.drdisagree.teledrive.presentation.collection.CollectionViewModel
import com.drdisagree.teledrive.presentation.di.sharedUiModule
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.FilesViewModel
import com.drdisagree.teledrive.presentation.files.FilesWorkspaceViewModel
import com.drdisagree.teledrive.presentation.gallery.GalleryViewModel
import com.drdisagree.teledrive.presentation.home.HomeViewModel
import com.drdisagree.teledrive.presentation.note.NoteEditorViewModel
import com.drdisagree.teledrive.presentation.onboarding.OnboardingViewModel
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.StandardFolderPaths
import com.drdisagree.teledrive.presentation.preview.PreviewContentResolver
import com.drdisagree.teledrive.presentation.preview.PreviewViewModel
import com.drdisagree.teledrive.presentation.proxy.ProxyViewModel
import com.drdisagree.teledrive.presentation.search.SearchViewModel
import com.drdisagree.teledrive.presentation.recent.RecentViewModel
import com.drdisagree.teledrive.presentation.settings.ExclusionsViewModel
import com.drdisagree.teledrive.presentation.settings.StorageByKindViewModel
import com.drdisagree.teledrive.presentation.settings.SettingsViewModel
import com.drdisagree.teledrive.presentation.transfers.TransfersViewModel
import com.drdisagree.teledrive.presentation.trash.TrashViewModel
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * vc194 Item 1 regression gate: RUNTIME construction of the whole
 * [sharedUiModule] graph — every screen ViewModel/factory and singleton the
 * Files / Gallery / Preview / player / selection paths can reach.
 *
 * Why this exists alongside [AppModulesTest] (Koin `verify`): verify()
 * passed through vc191–vc193 while the shipped app crashed on any file press
 * with "No definition found for type 'java.util.List'" — Koin's static
 * verifier does not model the `List<OnlineLyricsSource>` constructor
 * parameter of [OnlineLyricsLookup] (injected into [PreviewViewModel]), so
 * the missing definition was invisible to it. Only actually calling `get()`
 * on each definition reproduces the phone's composition-time construction.
 *
 * Dependencies that live OUTSIDE sharedUiModule (repositories, DAOs, platform
 * services — the Android/desktop modules' job, covered by verify) are
 * supplied here as lenient test doubles, the runtime analogue of verify's
 * extraTypes: interfaces get dynamic proxies returning inert defaults, and
 * the few concrete classes get real instances over those doubles. Every
 * definition INSIDE sharedUiModule is the production one, constructed for
 * real — that is the seam under test.
 */
class KoinGraphConstructionTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun everySharedUiDefinitionConstructsAtRuntime() {
        val app = graphApplication()
        val koin = app.koin
        // Constructed ViewModels are put in a store and cleared before the
        // test ends, so no viewModelScope coroutine outlives the test and
        // leaks into other test classes sharing this JVM.
        val viewModelStore = ViewModelStore()

        // Singletons reachable from the file/media screens.
        assertNotNull(koin.get<RemoteArchiveService>())
        assertNotNull(koin.get<LocalArchiveService>())
        assertNotNull(koin.get<PreviewContentResolver>())
        assertNotNull(koin.get<OnlineLyricsCache>())
        assertNotNull(koin.get<OnlineLyricsSource>())
        assertNotNull(koin.get<FileClipboard>())

        // The vc193 crash chain, constructed exactly as composition does:
        // PreviewViewModel (factory) -> OnlineLyricsLookup (singleton)
        // -> List<OnlineLyricsSource> (previously undefined).
        val lookup = koin.get<OnlineLyricsLookup>()
        val sources = OnlineLyricsLookup::class.java.getDeclaredField("sources")
            .apply { isAccessible = true }
            .get(lookup) as List<*>
        assertEquals(
            "OnlineLyricsLookup must be wired with the vc215 sources in fallback order",
            listOf(
                "LRCLIB", "NetEase", "KuGou", "QQ Music", "Lyrics.ovh",
                "Limusic", "Unison", "LyricsPlus", "Lrc.Red", "YouTube"
            ),
            sources.map { (it as OnlineLyricsSource).label }
        )

        // Every ViewModel factory in the module.
        viewModelStore.put("AppViewModel", koin.get<AppViewModel>())
        viewModelStore.put("PreviewViewModel", koin.get<PreviewViewModel>())
        viewModelStore.put("ChannelsViewModel", koin.get<ChannelsViewModel>())
        viewModelStore.put("CollectionViewModel", koin.get<CollectionViewModel>())
        viewModelStore.put("FilesViewModel", koin.get<FilesViewModel>())
        viewModelStore.put("FilesWorkspaceViewModel", koin.get<FilesWorkspaceViewModel>())
        viewModelStore.put("GalleryViewModel", koin.get<GalleryViewModel>())
        viewModelStore.put("HomeViewModel", koin.get<HomeViewModel>())
        viewModelStore.put("OnboardingViewModel", koin.get<OnboardingViewModel>())
        viewModelStore.put("NoteEditorViewModel", koin.get<NoteEditorViewModel>())
        viewModelStore.put("ProxyViewModel", koin.get<ProxyViewModel>())
        viewModelStore.put("SearchViewModel", koin.get<SearchViewModel>())
        viewModelStore.put("SettingsViewModel", koin.get<SettingsViewModel>())
        viewModelStore.put("ExclusionsViewModel", koin.get<ExclusionsViewModel>())
        viewModelStore.put("TransfersViewModel", koin.get<TransfersViewModel>())
        viewModelStore.put("TrashViewModel", koin.get<TrashViewModel>())
        viewModelStore.put("StorageByKindViewModel", koin.get<StorageByKindViewModel>())
        viewModelStore.put("RecentViewModel", koin.get<RecentViewModel>())

        viewModelStore.clear()
        app.close()
    }

    private fun graphApplication(): KoinApplication = koinApplication {
        modules(graphStubModule, useCaseModule, sharedUiModule)
    }

    private companion object {

        /** Inert default for a proxy method, by return type. */
        fun defaultFor(type: Class<*>): Any? = when {
            type == Void.TYPE -> null
            type == Boolean::class.javaPrimitiveType || type == Boolean::class.java -> false
            type == Byte::class.javaPrimitiveType || type == Byte::class.java -> 0.toByte()
            type == Short::class.javaPrimitiveType || type == Short::class.java -> 0.toShort()
            type == Int::class.javaPrimitiveType || type == Int::class.java -> 0
            type == Long::class.javaPrimitiveType || type == Long::class.java -> 0L
            type == Float::class.javaPrimitiveType || type == Float::class.java -> 0f
            type == Double::class.javaPrimitiveType || type == Double::class.java -> 0.0
            type == Char::class.javaPrimitiveType || type == Char::class.java -> 0.toChar()
            type == String::class.java -> ""
            type == File::class.java ->
                File(System.getProperty("java.io.tmpdir"), "koin-graph-test")
            type == CoroutineDispatcher::class.java -> Dispatchers.Unconfined
            StateFlow::class.java.isAssignableFrom(type) -> MutableStateFlow<Any?>(null)
            SharedFlow::class.java.isAssignableFrom(type) -> MutableSharedFlow<Any?>()
            Flow::class.java.isAssignableFrom(type) -> emptyFlow<Any?>()
            List::class.java.isAssignableFrom(type) -> emptyList<Any?>()
            Set::class.java.isAssignableFrom(type) -> emptySet<Any?>()
            Map::class.java.isAssignableFrom(type) -> emptyMap<Any?, Any?>()
            type.isEnum -> type.enumConstants.firstOrNull()
            type.isInterface -> lenientProxy(type)
            else -> null
        }

        fun lenientProxy(type: Class<*>): Any = Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type)
        ) { _, method, _ ->
            when (method.name) {
                "toString" -> "Lenient<${type.simpleName}>"
                "hashCode" -> 0
                "equals" -> false
                else -> defaultFor(method.returnType)
            }
        }

        inline fun <reified T : Any> lenient(): T = lenientProxy(T::class.java) as T
    }

    /** Settings fake whose preferences flow actually emits (several VM inits
     *  collect / first() it during construction). */
    private class FakeSettingsRepository : SettingsRepository {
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

    private val graphStubModule = module {
        single { SavedStateHandle(
            mapOf<String, Any?>(
                "fileId" to "file-1",
                "type" to "FAVORITES",
                "folderId" to "folder-1",
                "focusFileId" to null,
                "title" to "Album",
                "localPath" to "/tmp/koin-graph-test",
                "displayName" to "file-1",
                "section" to "general",
                "category" to null,
                "tab" to null,
                "sharedText" to null,
                "initialFilter" to "ALL"
            )
        ) }
        single<AppStoragePaths> { lenient() }
        single<SettingsRepository> { FakeSettingsRepository() }
        single<RecentHistoryRepository> { NoOpRecentHistoryRepository }
        single<SettingsBackupRepository> { lenient() }
        // Hand fake for the one method a ViewModel init calls with an
        // exhaustive when over AppResult (NoteEditorViewModel.load): a
        // lenient proxy returns null there, which throws
        // NoWhenBranchMatchedException inside viewModelScope and leaks as
        // an uncaught exception into other test classes.
        single<FileRepository> {
            val delegate = lenient<FileRepository>()
            object : FileRepository by delegate {
                override suspend fun readNote(fileId: String): AppResult<String> =
                    AppResult.Failure(AppError.NetworkUnavailable)
            }
        }
        single<TrashRepository> { lenient() }
        single<TransferRepository> { lenient() }
        single<CacheRepository> { lenient() }
        single<StorageExplorerRepository> { lenient() }
        single<SyncRepository> { lenient() }
        single<MediaMetadataExtractor> { lenient() }
        // Same exhaustive-when trap as FileRepository.readNote:
        // SettingsViewModel's init calls getCurrentUser().
        single<TelegramAuthRepository> {
            val delegate = lenient<TelegramAuthRepository>()
            object : TelegramAuthRepository by delegate {
                override suspend fun getCurrentUser(): AppResult<com.drdisagree.teledrive.core.telegram.TelegramUser> =
                    AppResult.Failure(AppError.NetworkUnavailable)
            }
        }
        single<BackupRepository> { lenient() }
        single<BackupDriveRepository> { lenient() }
        single<ChannelRepository> { lenient() }
        single<ExclusionRepository> { lenient() }
        single<ProxyRepository> { lenient() }
        single<KeyBackupRepository> { lenient() }
        single<TelegramClient> { lenient() }
        single<FileImporter> { lenient() }
        single<PendingShare> { lenient() }
        single<NetworkMonitor> { lenient() }
        single<PermissionChecker> { lenient() }
        single<PowerMonitor> { lenient() }
        single { FolderPathResolver(get(), get(), get()) }
        single<FolderTombstoneDao> { lenient() }
        single<DownloadWriter> { lenient() }
        single<DispatcherProvider> { lenient() }
        single<WrappedKeyRepository> { lenient() }
        single<CacheDao> { lenient() }
        single<FilePartDao> { lenient() }
        single<FileDao> { lenient() }
        single<FolderDao> { lenient() }
        single<PendingUploadCleanupDao> { lenient() }
        single<PlatformCapabilities> { lenient() }
        single<StandardFolderPaths> { lenient() }
        single<ArchiveDownloadReporter> { lenient() }
        single<MaintenanceScheduler> { lenient() }
        single<TransferScheduler> { lenient() }
        single<LocalDataWiper> { lenient() }
        single<PublishScheduler> { lenient() }
        single { StreamCrypto() }
        single { ArchiveDownloadQueueControl() }
        single { ActiveChannel(get()) }
        single { AppLockManager(get()) }
        single { UpdateChecker("koin-graph-test") }
        single { DebugLogRecorder(get()) }
        single { UploadCopyCleanupService(get(), get(), get(), get(), get()) }
        // vc199: FilesViewModel also takes ParkedPublishActions; its
        // graph (replacer -> publisher -> codec) must resolve from the
        // stubs above (lenient TelegramClient/FileDao/FilePartDao, real
        // FolderPathResolver/StreamCrypto, lenient WrappedKeyRepository).
        single { ManifestCodec(get(), get()) }
        single { FileManifestPublisher(get(), get(), get(), get()) }
        single { ManifestPostReplacer(get(), get(), get(), get()) }
        single { ParkedPublishActions(get(), get()) }
    }
}
