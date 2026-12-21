package com.drdisagree.teledrive.data.local.database

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import com.drdisagree.teledrive.data.local.dao.BackupDao
import com.drdisagree.teledrive.data.local.dao.BackupLinkDao
import com.drdisagree.teledrive.data.local.dao.BackupOutboxDao
import com.drdisagree.teledrive.data.local.dao.BackupQueueStateDao
import com.drdisagree.teledrive.data.local.dao.BackupScanStateDao
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.ExclusionDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.ProxyDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.dao.PendingDeleteDao
import com.drdisagree.teledrive.data.local.dao.PendingUploadCleanupDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailPolicyDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailJobDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupLinkPartEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.BackupQueueStateEntity
import com.drdisagree.teledrive.data.local.entity.BackupScanStateEntity
import com.drdisagree.teledrive.data.local.entity.BackupRecordEntity
import com.drdisagree.teledrive.data.local.entity.BackupSessionEntity
import com.drdisagree.teledrive.data.local.entity.CacheEntryEntity
import com.drdisagree.teledrive.data.local.entity.ExclusionEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.ProxyEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.FolderTombstoneEntity
import com.drdisagree.teledrive.data.local.entity.PendingDeleteEntity
import com.drdisagree.teledrive.data.local.entity.PendingUploadCleanupEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailPolicyEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailJobEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity

@Database(
    entities = [
        FileEntity::class,
        FolderEntity::class,
        TransferEntity::class,
        BackupSessionEntity::class,
        BackupRecordEntity::class,
        ExclusionEntity::class,
        ThumbnailEntity::class,
        CacheEntryEntity::class,
        StorageChannelEntity::class,
        PendingDeleteEntity::class,
        PendingUploadCleanupEntity::class,
        FilePartEntity::class,
        ProxyEntity::class,
        FolderTombstoneEntity::class,
        ThumbnailPolicyEntity::class,
        ThumbnailJobEntity::class,
        BackupLinkEntity::class,
        BackupLinkPartEntity::class,
        BackupOutboxEntity::class,
        BackupQueueStateEntity::class,
        BackupScanStateEntity::class
    ],
    version = 25,
    exportSchema = true
)
@ConstructedBy(TeleDriveDatabaseConstructor::class)
abstract class TeleDriveDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao
    abstract fun folderDao(): FolderDao
    abstract fun transferDao(): TransferDao
    abstract fun backupDao(): BackupDao
    abstract fun exclusionDao(): ExclusionDao
    abstract fun thumbnailDao(): ThumbnailDao
    abstract fun thumbnailPolicyDao(): ThumbnailPolicyDao
    abstract fun thumbnailJobDao(): ThumbnailJobDao
    abstract fun cacheDao(): CacheDao
    abstract fun storageChannelDao(): StorageChannelDao
    abstract fun pendingDeleteDao(): PendingDeleteDao
    abstract fun pendingUploadCleanupDao(): PendingUploadCleanupDao
    abstract fun filePartDao(): FilePartDao
    abstract fun proxyDao(): ProxyDao
    abstract fun folderTombstoneDao(): FolderTombstoneDao
    abstract fun backupLinkDao(): BackupLinkDao
    abstract fun backupOutboxDao(): BackupOutboxDao
    abstract fun backupQueueStateDao(): BackupQueueStateDao
    abstract fun backupScanStateDao(): BackupScanStateDao

    companion object {
        const val NAME = "teledrive.db"
    }
}
