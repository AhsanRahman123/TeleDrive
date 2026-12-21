package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.publish.ManifestChatHealer
import com.drdisagree.teledrive.core.publish.ManifestPostReplacer
import com.drdisagree.teledrive.core.publish.ParkedPublishActions
import com.drdisagree.teledrive.core.telegram.TelegramSession
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.domain.repository.BackupDriveRepository
import com.drdisagree.teledrive.domain.repository.BackupRepository
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.ExclusionRepository
import com.drdisagree.teledrive.domain.repository.DuplicateManagerRepository
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.PropertiesRepository
import com.drdisagree.teledrive.domain.repository.ProxyRepository
import com.drdisagree.teledrive.domain.repository.RecentHistoryRepository
import com.drdisagree.teledrive.domain.repository.SettingsBackupRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TelegramAuthRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.StorageExplorerRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val repositoryModule = module {
    singleOf(::ManifestCodec)
    singleOf(::ActiveChannel)
    singleOf(::ChannelOwnership)
    singleOf(::FolderOwnershipRepair)
    singleOf(::MediaCategoryRepair)
    singleOf(::FileManifestPublisher)
    singleOf(::ManifestChatHealer)
    singleOf(::ManifestPostReplacer)
    singleOf(::ParkedPublishActions)
    singleOf(::FolderPathResolver)
    singleOf(::FolderMerger)
    singleOf(::IndexSnapshot)
    singleOf(::FolderStateSynchronizer)
    singleOf(::SettingsRepositoryImpl) bind SettingsRepository::class
    // vc235 items 21/23. SettingsBackupRepositoryImpl also needs the
    // platform ExtraSettingsStores binding (Android: SharedPreferences
    // stores; desktop: NoOp) from the platform module.
    singleOf(::SettingsBackupRepositoryImpl) bind SettingsBackupRepository::class
    singleOf(::RecentHistoryRepositoryImpl) bind RecentHistoryRepository::class
    singleOf(::FileRepositoryImpl) bind FileRepository::class
    singleOf(::TrashRepositoryImpl) bind TrashRepository::class
    singleOf(::PropertiesRepositoryImpl) bind PropertiesRepository::class
    singleOf(::TransferRepositoryImpl) bind TransferRepository::class
    singleOf(::BackupRepositoryImpl) bind BackupRepository::class
    singleOf(::BackupDriveRepositoryImpl) bind BackupDriveRepository::class
    singleOf(::ExclusionRepositoryImpl) bind ExclusionRepository::class
    singleOf(::TelegramAuthRepositoryImpl) bind TelegramAuthRepository::class
    singleOf(::TelegramSession)
    singleOf(::ProxyRepositoryImpl) bind ProxyRepository::class
    singleOf(::SyncRepositoryImpl) bind SyncRepository::class
    singleOf(::ChannelRepositoryImpl) bind ChannelRepository::class
    singleOf(::CacheRepositoryImpl) bind CacheRepository::class
    singleOf(::StorageExplorerRepositoryImpl) bind StorageExplorerRepository::class
    singleOf(::DuplicateManagerRepositoryImpl) bind DuplicateManagerRepository::class
    singleOf(::KeyBackupRepositoryImpl) bind KeyBackupRepository::class
}
