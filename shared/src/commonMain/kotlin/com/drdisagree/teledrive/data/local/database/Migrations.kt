package com.drdisagree.teledrive.data.local.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * vc284 fast-upload engagement marker: nullable route text on
 * transfers ("FAST:<lanes>" / "NORMAL:<code>" / "ENABLING").
 * Existing rows get null (route unknown for past attempts);
 * no row is touched, moved or deleted.
 */
val MIGRATION_26_27 = object : Migration(26, 27) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `transfers` ADD COLUMN `uploadRoute` TEXT"
        )
    }
}

/**
 * vc262 folder-open hotfix: chatId-leading composite indexes on files.
 * Every section query filters by chatId (folder children and decoration
 * aggregates also by folderId; Home/Trash by trashedAt), but files had
 * no chatId index, so each query scanned the whole table and the
 * recursive count CTEs starved the Room executor — on a large library
 * no section painted inside the 15 s load timeout. Index-only change:
 * no row is touched, moved or deleted.
 */
val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_chatId_folderId` " +
                "ON `files` (`chatId`, `folderId`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_chatId_trashedAt` " +
                "ON `files` (`chatId`, `trashedAt`)"
        )
    }
}

/**
 * vc252 safety round: linking-scan checkpoints plus the one-time
 * stale-vc251-queue heal marker. No file, channel, copy or queued job
 * is deleted by this migration; the repository quarantine pauses
 * before any network work on first launch.
 */
val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `backup_queue_state` ADD COLUMN `healedVc252At` INTEGER"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `backup_scan_state` (" +
                "`backupChatId` INTEGER NOT NULL, " +
                "`cursorMessageId` INTEGER NOT NULL, " +
                "`scannedCount` INTEGER NOT NULL, " +
                "`complete` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`backupChatId`))"
        )
    }
}

/**
 * vc251 backup fix: durable pause/quarantine state, backup access
 * state, non-editable-caption flag, and one outbox row per
 * (file, backup) across job types. The stale vc250 queue is deduped
 * here in SQL (oldest row kept) so no duplicate can survive upgrade;
 * the repository quarantine then pauses before any network work.
 * No file, channel or copy is deleted by this migration.
 */
val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `storage_channels` ADD COLUMN `backupAccess` " +
                "TEXT NOT NULL DEFAULT 'OK'"
        )
        connection.execSQL(
            "ALTER TABLE `storage_channels` ADD COLUMN `backupAccessReason` TEXT"
        )
        connection.execSQL(
            "ALTER TABLE `backup_links` ADD COLUMN `captionEditable` " +
                "INTEGER NOT NULL DEFAULT 1"
        )
        connection.execSQL(
            "DELETE FROM `backup_outbox` WHERE `id` NOT IN (" +
                "SELECT MIN(`id`) FROM `backup_outbox` " +
                "GROUP BY `sourceFileId`, `backupChatId`)"
        )
        connection.execSQL(
            "DROP INDEX IF EXISTS `index_backup_outbox_sourceFileId_backupChatId_jobType`"
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                "`index_backup_outbox_sourceFileId_backupChatId` " +
                "ON `backup_outbox` (`sourceFileId`, `backupChatId`)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `backup_queue_state` (" +
                "`id` INTEGER NOT NULL, `paused` INTEGER NOT NULL, " +
                "`healedAt` INTEGER, `healMessage` TEXT, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
    }
}

/** vc250 Backup Drives: channel kind/backup-of plus light backup index + outbox. */
val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `storage_channels` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'MAIN'"
        )
        connection.execSQL(
            "ALTER TABLE `storage_channels` ADD COLUMN `backupOfChatId` INTEGER"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `backup_links` (" +
                "`sourceFileId` TEXT NOT NULL, " +
                "`backupChatId` INTEGER NOT NULL, " +
                "`sourceChatId` INTEGER NOT NULL, " +
                "`cloneFileId` TEXT, " +
                "`cloneMessageId` INTEGER, " +
                "`cloneRemoteUniqueId` TEXT, " +
                "`name` TEXT NOT NULL, " +
                "`folderPath` TEXT NOT NULL, " +
                "`sizeBytes` INTEGER NOT NULL, " +
                "`contentHash` TEXT, " +
                "`mirroredBase` TEXT, " +
                "`state` TEXT NOT NULL, " +
                "`attempts` INTEGER NOT NULL, " +
                "`lastError` TEXT, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`sourceFileId`, `backupChatId`))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_backup_links_backupChatId_state` " +
                "ON `backup_links` (`backupChatId`, `state`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_backup_links_sourceChatId` " +
                "ON `backup_links` (`sourceChatId`)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `backup_link_parts` (" +
                "`sourceFileId` TEXT NOT NULL, " +
                "`backupChatId` INTEGER NOT NULL, " +
                "`partIndex` INTEGER NOT NULL, " +
                "`cloneMessageId` INTEGER, " +
                "`cloneRemoteUniqueId` TEXT, " +
                "PRIMARY KEY(`sourceFileId`, `backupChatId`, `partIndex`))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_backup_link_parts_backupChatId` " +
                "ON `backup_link_parts` (`backupChatId`)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `backup_outbox` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`sourceFileId` TEXT NOT NULL, " +
                "`backupChatId` INTEGER NOT NULL, " +
                "`jobType` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`attempts` INTEGER NOT NULL)"
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                "`index_backup_outbox_sourceFileId_backupChatId_jobType` " +
                "ON `backup_outbox` (`sourceFileId`, `backupChatId`, `jobType`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_backup_outbox_backupChatId` " +
                "ON `backup_outbox` (`backupChatId`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_backup_outbox_createdAt` " +
                "ON `backup_outbox` (`createdAt`)"
        )
    }
}

/** vc199: durable publish park (see FileEntity.publishParked). */
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `files` ADD COLUMN `publishParked` INTEGER NOT NULL DEFAULT 0")
    }
}

/** vc189 Note 1: per-row publish-failure state for dead-lettering poison rows. */
val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `files` ADD COLUMN `publishAttempts` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `files` ADD COLUMN `lastPublishError` TEXT")
    }
}

val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `files` ADD COLUMN `remoteBase` TEXT")
    }
}

val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `file_parts` ADD COLUMN `plainHash` TEXT")
    }
}

/** vc188 Note 6 §3: durable pending-cleanup records for upload working copies. */
val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_upload_cleanups` (" +
                "`fileId` TEXT NOT NULL, " +
                "`localPath` TEXT NOT NULL, " +
                "`expectedSizeBytes` INTEGER NOT NULL, " +
                "`contentHash` TEXT, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`attempts` INTEGER NOT NULL, " +
                "`lastAttemptAt` INTEGER, " +
                "`lastOutcome` TEXT NOT NULL, " +
                "`blocked` INTEGER NOT NULL, " +
                "`blockedSizeBytes` INTEGER, " +
                "PRIMARY KEY(`fileId`))"
        )
    }
}

val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS thumbnail_policies (" +
                "targetType TEXT NOT NULL, " +
                "targetId TEXT NOT NULL, " +
                "policy TEXT NOT NULL, " +
                "changedAt INTEGER NOT NULL, " +
                "PRIMARY KEY(targetType, targetId))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_thumbnail_policies_targetId " +
                "ON thumbnail_policies(targetId)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS thumbnail_jobs (" +
                "fileId TEXT NOT NULL PRIMARY KEY, " +
                "queuedAt INTEGER NOT NULL, " +
                "attempts INTEGER NOT NULL, " +
                "force INTEGER NOT NULL)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_thumbnail_jobs_queuedAt " +
                "ON thumbnail_jobs(queuedAt)"
        )
    }
}

val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `files` ADD COLUMN `manifestExtra` TEXT")
        connection.execSQL("ALTER TABLE `folders` ADD COLUMN `extra` TEXT")
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `backup_records` ADD COLUMN `chatId` INTEGER")
        connection.execSQL(
            "UPDATE `backup_records` SET `chatId` = " +
                    "(SELECT `chatId` FROM `files` WHERE `files`.`id` = `backup_records`.`fileId`)"
        )
        connection.execSQL("DROP INDEX IF EXISTS `index_backup_records_sourcePath`")
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_backup_records_sourcePath_chatId` " +
                    "ON `backup_records` (`sourcePath`, `chatId`)"
        )
    }
}

/**
 * Rebuilds the tables since SQLite has RENAME COLUMN only from 3.25 (API 30). Room turns
 * foreign keys on after migrating, so dropping the old tables cascades nothing.
 */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders_new` (`id` TEXT NOT NULL, `chatId` " +
                    "INTEGER, `parentId` TEXT, `name` TEXT NOT NULL, `isHidden` INTEGER NOT " +
                    "NULL, `isArchived` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, " +
                    "`isAvailableOffline` INTEGER NOT NULL, `trashedAt` INTEGER, " +
                    "`preTrashParentId` TEXT, `pendingPublish` INTEGER NOT NULL, `createdAt` " +
                    "INTEGER NOT NULL, `modifiedAt` INTEGER NOT NULL, `changedAt` INTEGER NOT " +
                    "NULL, PRIMARY KEY(`id`), FOREIGN KEY(`parentId`) REFERENCES " +
                    "`folders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        connection.execSQL(
            "INSERT INTO `folders_new` (`id`, `chatId`, `parentId`, `name`, " +
                    "`isHidden`, `isArchived`, `isFavorite`, `isAvailableOffline`, " +
                    "`trashedAt`, `preTrashParentId`, `pendingPublish`, `createdAt`, " +
                    "`modifiedAt`, `changedAt`) SELECT `id`, `chatId`, `parentId`, `name`, " +
                    "`isHidden`, `isArchived`, `isFavorite`, `isPinned`, `trashedAt`, " +
                    "`preTrashParentId`, `pendingPublish`, `createdAt`, `modifiedAt`, " +
                    "`changedAt` FROM `folders`"
        )
        connection.execSQL("DROP TABLE `folders`")
        connection.execSQL("ALTER TABLE `folders_new` RENAME TO `folders`")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_folders_parentId` ON `folders` " +
                    "(`parentId`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_folders_name` ON `folders` (`name`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_folders_chatId` ON `folders` " +
                    "(`chatId`)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `files_new` (`id` TEXT NOT NULL, `folderId` " +
                    "TEXT, `name` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `mimeType` " +
                    "TEXT NOT NULL, `category` TEXT NOT NULL, `localPath` TEXT, `contentHash` " +
                    "TEXT, `chatId` INTEGER, `messageId` INTEGER, `remoteFileId` TEXT, " +
                    "`remoteUniqueId` TEXT, `backupState` TEXT NOT NULL, `isHidden` INTEGER " +
                    "NOT NULL, `isArchived` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, " +
                    "`isAvailableOffline` INTEGER NOT NULL, `isEncrypted` INTEGER NOT NULL, " +
                    "`width` INTEGER, `height` INTEGER, `durationMs` INTEGER, `trashedAt` " +
                    "INTEGER, `preTrashFolderId` TEXT, `pendingPublish` INTEGER NOT NULL, " +
                    "`partCount` INTEGER NOT NULL, `iconFileId` TEXT, `createdAt` INTEGER NOT " +
                    "NULL, `modifiedAt` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY " +
                    "KEY(`id`), FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE " +
                    "NO ACTION ON DELETE SET NULL )"
        )
        connection.execSQL(
            "INSERT INTO `files_new` (`id`, `folderId`, `name`, `sizeBytes`, " +
                    "`mimeType`, `category`, `localPath`, `contentHash`, `chatId`, " +
                    "`messageId`, `remoteFileId`, `remoteUniqueId`, `backupState`, " +
                    "`isHidden`, `isArchived`, `isFavorite`, `isAvailableOffline`, " +
                    "`isEncrypted`, `width`, `height`, `durationMs`, `trashedAt`, " +
                    "`preTrashFolderId`, `pendingPublish`, `partCount`, `iconFileId`, " +
                    "`createdAt`, `modifiedAt`, `addedAt`) SELECT `id`, `folderId`, `name`, " +
                    "`sizeBytes`, `mimeType`, `category`, `localPath`, `contentHash`, " +
                    "`chatId`, `messageId`, `remoteFileId`, `remoteUniqueId`, `backupState`, " +
                    "`isHidden`, `isArchived`, `isFavorite`, `isPinned`, `isEncrypted`, " +
                    "`width`, `height`, `durationMs`, `trashedAt`, `preTrashFolderId`, " +
                    "`pendingPublish`, `partCount`, `iconFileId`, `createdAt`, `modifiedAt`, " +
                    "`addedAt` FROM `files`"
        )
        connection.execSQL("DROP TABLE `files`")
        connection.execSQL("ALTER TABLE `files_new` RENAME TO `files`")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_folderId` ON `files` " +
                    "(`folderId`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_name` ON `files` (`name`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_category` ON `files` " +
                    "(`category`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_backupState` ON `files` " +
                    "(`backupState`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_trashedAt` ON `files` " +
                    "(`trashedAt`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_remoteUniqueId` ON `files` " +
                    "(`remoteUniqueId`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_localPath` ON `files` " +
                    "(`localPath`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_contentHash` ON `files` " +
                    "(`contentHash`)"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_files_pendingPublish` ON `files` " +
                    "(`pendingPublish`)"
        )
    }
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `folder_tombstones` (`id` TEXT NOT NULL, " +
                    "`chatId` INTEGER, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
    }
}

/** modifiedAt only moves on a rename or a move, so it cannot order flag and trash changes. */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE folders ADD COLUMN changedAt INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("UPDATE folders SET changedAt = modifiedAt")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE files ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE folders ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE files ADD COLUMN iconFileId TEXT")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS proxies (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "label TEXT NOT NULL, " +
                    "type TEXT NOT NULL, " +
                    "host TEXT NOT NULL, " +
                    "port INTEGER NOT NULL, " +
                    "username TEXT, " +
                    "password TEXT, " +
                    "secret TEXT, " +
                    "addedAt INTEGER NOT NULL)"
        )
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE transfers ADD COLUMN stage TEXT")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS file_parts (" +
                    "fileId TEXT NOT NULL, " +
                    "partIndex INTEGER NOT NULL, " +
                    "chatId INTEGER, " +
                    "messageId INTEGER, " +
                    "remoteFileId TEXT, " +
                    "remoteUniqueId TEXT, " +
                    "plainOffset INTEGER NOT NULL, " +
                    "plainSize INTEGER NOT NULL, " +
                    "storedSize INTEGER NOT NULL, " +
                    "uploadedAt INTEGER NOT NULL, " +
                    "PRIMARY KEY(fileId, partIndex))"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_file_parts_fileId ON file_parts(fileId)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_file_parts_remoteUniqueId " +
                    "ON file_parts(remoteUniqueId)"
        )
        connection.execSQL("ALTER TABLE files ADD COLUMN partCount INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS pending_deletes (" +
                    "chatId INTEGER NOT NULL, " +
                    "messageId INTEGER NOT NULL, " +
                    "fileId TEXT NOT NULL, " +
                    "PRIMARY KEY(chatId, messageId))"
        )
    }
}

/** Rows start clean: the captions and folder document already describe what is in Telegram. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE files ADD COLUMN pendingPublish INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE folders ADD COLUMN pendingPublish INTEGER NOT NULL DEFAULT 0")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS index_files_pendingPublish " +
                    "ON files(pendingPublish)"
        )
    }
}

/**
 * Existing rows get no owner and are adopted by the first channel that opens, keeping a wiped index
 * in step.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE storage_channels " +
                    "ADD COLUMN defaultsSeeded INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE storage_channels " +
                    "ADD COLUMN remoteFileCount INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE folders ADD COLUMN chatId INTEGER")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_folders_chatId ON folders(chatId)")

        connection.execSQL("ALTER TABLE exclusions ADD COLUMN chatId INTEGER")
        connection.execSQL("DROP INDEX IF EXISTS index_exclusions_type_value")
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS index_exclusions_chatId_type_value " +
                    "ON exclusions(chatId, type, value)"
        )

        connection.execSQL(
            """CREATE TABLE IF NOT EXISTS storage_channels (
                   chatId INTEGER NOT NULL PRIMARY KEY,
                   title TEXT NOT NULL,
                   backupFolders TEXT NOT NULL DEFAULT '',
                   photoPath TEXT,
                   defaultsSeeded INTEGER NOT NULL DEFAULT 0,
                   remoteFileCount INTEGER NOT NULL DEFAULT 0,
                   addedAt INTEGER NOT NULL,
                   lastOpenedAt INTEGER NOT NULL
               )"""
        )
    }
}
