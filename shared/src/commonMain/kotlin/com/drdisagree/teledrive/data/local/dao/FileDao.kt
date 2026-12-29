package com.drdisagree.teledrive.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Update
import com.drdisagree.teledrive.data.local.entity.AlbumSummary
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.HomeAggregates
import com.drdisagree.teledrive.data.local.entity.LocalCopyRef
import com.drdisagree.teledrive.data.local.entity.ThumbnailEntity
import com.drdisagree.teledrive.domain.model.BackupState
import kotlinx.coroutines.flow.Flow

@Dao
interface FileDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: FileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<FileEntity>)

    @Update
    suspend fun update(file: FileEntity)

    @Query(
        """SELECT * FROM files
            WHERE sizeBytes = :sizeBytes AND chatId IS :chatId
              AND trashedAt IS NULL AND contentHash IS NOT NULL
              AND messageId IS NOT NULL"""
    )
    suspend fun liveMatchesBySize(sizeBytes: Long, chatId: Long?): List<FileEntity>

    @Query(
        """SELECT category, COUNT(*) AS fileCount, SUM(sizeBytes) AS totalBytes
             FROM files
            WHERE chatId IS :chatId AND trashedAt IS NULL
              AND isHidden = 0 AND isArchived = 0
            GROUP BY category
            ORDER BY totalBytes DESC"""
    )
    fun observeUsageByCategory(chatId: Long?): Flow<List<CategoryUsage>>

    /**
     * vc235 item 22: every channel's space by kind in one index aggregate —
     * no channel scan, no download. Hidden/archived count (they occupy the
     * channel); trashed files are split out so the screen can show them as
     * their own line instead of inflating the kept library. chatId NULL
     * rows are local-only files belonging to no channel.
     */
    @Query(
        """SELECT chatId AS chatId, category AS category,
                  SUM(CASE WHEN trashedAt IS NULL THEN 1 ELSE 0 END) AS fileCount,
                  COALESCE(SUM(CASE WHEN trashedAt IS NULL THEN sizeBytes END), 0)
                      AS totalBytes,
                  SUM(CASE WHEN trashedAt IS NOT NULL THEN 1 ELSE 0 END) AS trashedCount,
                  COALESCE(SUM(CASE WHEN trashedAt IS NOT NULL THEN sizeBytes END), 0)
                      AS trashedBytes
             FROM files
            GROUP BY chatId, category"""
    )
    fun observeUsageByChannelAndCategory(): Flow<List<ChannelCategoryUsage>>

    /**
     * A fresh user edit is a new publish attempt: any dead-letter state from an
     * earlier, different change is reset so the row is at full priority again.
     * vc199: a fresh edit also lifts a durable park — the publish payload the
     * park was judging no longer exists once the user changes the file.
     */
    @Query(
        "UPDATE files SET pendingPublish = 1, publishAttempts = 0, lastPublishError = NULL, " +
            "publishParked = 0 " +
            "WHERE id IN (:ids)"
    )
    suspend fun markPendingPublish(ids: List<String>)

    @Query("UPDATE files SET pendingPublish = 1 WHERE folderId IN (:folderIds)")
    suspend fun markPendingPublishInFolders(folderIds: List<String>)

    @Query("UPDATE files SET partCount = :partCount WHERE id = :id")
    suspend fun setPartCount(id: String, partCount: Int)

    @Query(
        "UPDATE files SET pendingPublish = 0, publishAttempts = 0, lastPublishError = NULL, " +
            "publishParked = 0 " +
            "WHERE id = :id"
    )
    suspend fun clearPendingPublish(id: String)

    /**
     * vc199: park a row durably after a terminal publish failure. The row
     * stays pending and visible (it keeps counting in the Home failed-items
     * surface via [failedPublishCount]); only its fetchability changes —
     * [pendingPublish] and every automatic revival skip parked rows. The
     * attempt counter is deliberately NOT touched: the caller owns it (the
     * drainer records the failure that earned the park exactly as before).
     */
    @Query(
        "UPDATE files SET publishParked = 1, lastPublishError = :error " +
            "WHERE id = :id"
    )
    suspend fun parkPublish(id: String, error: String)

    /**
     * vc199: park WITHOUT touching the recorded error — for paths that
     * already wrote the terminal reason themselves (the vc194
     * dead-letter's reason is pinned by W4/R7 and must survive the park).
     */
    @Query("UPDATE files SET publishParked = 1 WHERE id = :id")
    suspend fun parkPublishOnly(id: String)

    /**
     * vc199: the explicit per-file "Retry now" — lift ONE row's park and
     * put it exactly one recorded failure away from the cap (attempts =
     * MAX_PUBLISH_ATTEMPTS - 1, kept in sync with
     * PublishOutboxDrainer.MAX_PUBLISH_ATTEMPTS), so the next drain gives
     * it exactly one fresh attempt through the normal path: success seals
     * and un-parks it, a terminal failure re-parks it in the same drain.
     * Returns the number of rows updated (0 when the row was not parked).
     */
    @Query(
        "UPDATE files SET publishParked = 0, publishAttempts = 2, lastPublishError = NULL " +
            "WHERE id = :id AND pendingPublish = 1 AND publishParked = 1"
    )
    suspend fun unparkPublish(id: String): Int

    @Query(
        "SELECT COUNT(*) FROM files WHERE pendingPublish = 1 AND publishParked = 1"
    )
    suspend fun parkedPublishCount(): Int

    @Query(
        "SELECT COUNT(*) FROM files WHERE pendingPublish = 1 AND publishParked = 1"
    )
    fun observeParkedPublishCount(): Flow<Int>

    /** vc189 Note 1: record one permanent publish failure; the row stays pending. */
    @Query(
        "UPDATE files SET publishAttempts = publishAttempts + 1, lastPublishError = :error " +
            "WHERE id = :id"
    )
    suspend fun recordPublishFailure(id: String, error: String)

    /** A caption was accepted (or already correct): failure state no longer applies. */
    @Query("UPDATE files SET publishAttempts = 0, lastPublishError = NULL WHERE id = :id")
    suspend fun resetPublishFailure(id: String)

    /**
     * vc194: immediate dead-letter for a row proven unrecoverable — the
     * empty-caption repair found no document post at the row's address and
     * no usable local copy, so the file's bytes exist nowhere the app can
     * reach. Attempts jump straight to the cap (3, kept in sync with
     * PublishOutboxDrainer.MAX_PUBLISH_ATTEMPTS) instead of burning three
     * drains re-proving the same absence: the row stays pending and
     * visible in the Home failed-items surface like any dead-lettered row
     * (never silently dropped) and is no longer fetched for automatic
     * publishing.
     */
    @Query(
        "UPDATE files SET publishAttempts = 3, lastPublishError = :error " +
            "WHERE id = :id"
    )
    suspend fun markPublishDeadLetter(id: String, error: String)

    /**
     * Rows at the attempt cap (3, kept in sync with
     * PublishOutboxDrainer.MAX_PUBLISH_ATTEMPTS) are dead-lettered: still
     * pending and counted, but no longer fetched for automatic publishing.
     * vc199: parked rows count here too, whatever their attempt counter —
     * this is the Home "needs attention" surface, and a parked file must
     * never become invisible just because it parked below the cap.
     */
    @Query(
        "SELECT COUNT(*) FROM files WHERE pendingPublish = 1 " +
            "AND (publishAttempts >= 3 OR publishParked = 1)"
    )
    suspend fun failedPublishCount(): Int

    @Query(
        "SELECT COUNT(*) FROM files WHERE pendingPublish = 1 " +
            "AND (publishAttempts >= 3 OR publishParked = 1)"
    )
    fun observeFailedPublishCount(): Flow<Int>

    @Query(
        "SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE pendingPublish = 1 " +
            "AND (publishAttempts >= 3 OR publishParked = 1) " +
            "ORDER BY addedAt ASC, id ASC"
    )
    suspend fun failedPublish(): List<FileEntity>

    /**
     * Manual retry from the Home failed-items surface: back to full priority.
     * vc199: parked rows are EXCLUDED — a durable park is lifted only by the
     * per-file Retry now (or a fresh edit), never by this bulk reset, which
     * is also what Sync now and the drainer's revival fallback call.
     */
    @Query(
        "UPDATE files SET publishAttempts = 0, lastPublishError = NULL " +
            "WHERE pendingPublish = 1 AND publishAttempts >= 3 AND publishParked = 0"
    )
    suspend fun resetFailedPublishAttempts()

    /**
     * vc199: rows still awaiting AUTOMATIC publishing. Parked rows are
     * excluded — they await a user decision, not a drain — so the Home
     * banner and the scheduler-kick gates reach their end state while
     * parked files wait, visibly, in the failed-items surface.
     */
    @Query("SELECT COUNT(*) FROM files WHERE pendingPublish = 1 AND publishParked = 0")
    suspend fun pendingPublishCount(): Int

    /** vc199: rows the next automatic fetch would actually return. */
    @Query(
        "SELECT COUNT(*) FROM files WHERE pendingPublish = 1 AND publishAttempts < 3 " +
            "AND publishParked = 0"
    )
    suspend fun fetchablePublishCount(): Int

    @Query("UPDATE files SET folderId = :to WHERE folderId = :from")
    suspend fun moveAllBetweenFolders(from: String, to: String)

    @Query("UPDATE files SET preTrashFolderId = :to WHERE preTrashFolderId = :from")
    suspend fun retargetTrashedBetweenFolders(from: String, to: String)

    /** Every row whose live or pre-trash folder reference is [folderId]. */
    @Query("SELECT * FROM files WHERE folderId = :folderId OR preTrashFolderId = :folderId")
    suspend fun rowsReferencingFolder(folderId: String): List<FileEntity>

    @Query("SELECT COUNT(*) FROM files WHERE pendingPublish = 1 AND publishParked = 0")
    fun observePendingPublishCount(): Flow<Int>

    /**
     * Deterministic, deprioritised order (vc189 Note 1): dead-lettered rows
     * (attempts at the cap) are skipped entirely, fresher failures sort after
     * never-failed rows, and `addedAt, id` makes retries monotonic.
     * vc199: parked rows are skipped entirely too — the durable park is the
     * one fetch exclusion no automatic path may undo.
     */
    @Query(
        "SELECT * FROM files WHERE pendingPublish = 1 AND publishAttempts < 3 " +
            "AND publishParked = 0 " +
            "ORDER BY publishAttempts ASC, addedAt ASC, id ASC LIMIT :limit"
    )
    suspend fun pendingPublish(limit: Int): List<FileEntity>

    /**
     * vc253 first-open quarantine scan: every unparked pending row in
     * deterministic cursor order, with the list projection plus the
     * (capped) last-published baseline, so the drainer can seal
     * path-only rows locally without loading heavy columns and without
     * issuing caption edits. Cursor pagination (addedAt, id) stays
     * correct while sealed rows leave the pending set mid-scan.
     */
    @Query(
        "SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, substr(remoteBase, 1, 16384) AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE pendingPublish = 1 " +
            "AND publishParked = 0 " +
            "AND (addedAt > :afterAddedAt OR (addedAt = :afterAddedAt AND id > :afterId)) " +
            "ORDER BY addedAt ASC, id ASC LIMIT :limit"
    )
    suspend fun pendingPublishRefs(
        afterAddedAt: Long,
        afterId: String,
        limit: Int
    ): List<FileEntity>

    /** vc253: seal a batch of quarantined path-only rows in one write. */
    @Query(
        "UPDATE files SET pendingPublish = 0, publishAttempts = 0, " +
            "lastPublishError = NULL, publishParked = 0 WHERE id IN (:ids)"
    )
    suspend fun clearPendingPublishBatch(ids: List<String>)

    @Query("SELECT * FROM files WHERE id = :id")
    suspend fun byId(id: String): FileEntity?

    @Query("SELECT * FROM files WHERE id = :id")
    fun observeById(id: String): Flow<FileEntity?>

    @Query("SELECT * FROM files WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<FileEntity>

    /** File → folder index for the vc188 measured cache snapshot. */
    @Query("SELECT id AS id, COALESCE(folderId, preTrashFolderId) AS folderId FROM files")
    suspend fun fileFolderRefs(): List<FileFolderRef>

    @Query("SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE id IN (:ids)")
    fun observeByIds(ids: List<String>): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE localPath = :path AND chatId IS :chatId LIMIT 1")
    suspend fun byLocalPath(path: String, chatId: Long?): FileEntity?

    @Query(
        """SELECT * FROM files
           WHERE trashedAt IS NOT NULL AND name = :name AND sizeBytes = :sizeBytes
             AND chatId IS :chatId"""
    )
    suspend fun trashedMatches(
        name: String,
        sizeBytes: Long,
        chatId: Long?
    ): List<FileEntity>

    /** vc255: any trashed copy of this size (duplicate pre-scan gate). */
    @Query(
        """SELECT id FROM files
           WHERE trashedAt IS NOT NULL AND sizeBytes = :sizeBytes
             AND chatId IS :chatId AND contentHash IS NOT NULL
           LIMIT 1"""
    )
    suspend fun trashedSizeMatches(sizeBytes: Long, chatId: Long?): List<String>

    @RawQuery(observedEntities = [FileEntity::class, FolderEntity::class])
    fun pagingSource(query: RoomRawQuery): PagingSource<Int, FileEntity>

    @RawQuery(observedEntities = [FileEntity::class, FolderEntity::class])
    fun observeList(query: RoomRawQuery): Flow<List<FileEntity>>

    /**
     * vc189 Note 44: variants for specs whose FileQueryBuilder clauses read the
     * thumbnails table (missingThumbnailOnly / withThumbnailOnly). A @RawQuery
     * is invalidated only by writes to its observedEntities, so the plain
     * variants above never refresh when a thumbnail row appears or disappears —
     * a "No thumbnail" listing kept showing items after the tile renderer
     * generated their thumbnails on display. Specs without a thumbnail clause
     * keep the plain variants and their exact previous invalidation behaviour.
     */
    @RawQuery(observedEntities = [FileEntity::class, FolderEntity::class, ThumbnailEntity::class])
    fun pagingSourceWithThumbnails(query: RoomRawQuery): PagingSource<Int, FileEntity>

    @RawQuery(observedEntities = [FileEntity::class, FolderEntity::class, ThumbnailEntity::class])
    fun observeListWithThumbnails(query: RoomRawQuery): Flow<List<FileEntity>>

    @RawQuery
    suspend fun idList(query: RoomRawQuery): List<String>

    @Query(
        """SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files
           WHERE trashedAt IS NULL AND chatId IS :chatId AND isHidden = 0 AND isArchived = 0
           ORDER BY addedAt DESC LIMIT :limit"""
    )
    fun observeRecent(limit: Int, chatId: Long?): Flow<List<FileEntity>>

    @Query(
        """SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files
           WHERE trashedAt IS NULL AND isFavorite = 1 AND chatId IS :chatId
           ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeFavorites(chatId: Long?): Flow<List<FileEntity>>

    @Query("UPDATE files SET chatId = :chatId WHERE chatId IS NULL")
    suspend fun claimUnownedRows(chatId: Long)

    /**
     * vc191 S1 self-heal: re-point ONE row at the chat where its message was
     * proven to live (caption manifest matched the file's own id). Only the
     * chatId changes — messageId and every other field are the file's own.
     */
    @Query("UPDATE files SET chatId = :chatId WHERE id = :id")
    suspend fun repointChat(id: String, chatId: Long)

    /**
     * vc192 search-heal: re-point ONE row at the chat AND message where a
     * caption search proved its manifest lives (the row's messageId was
     * wrong too, so [repointChat] alone cannot fix it).
     */
    @Query("UPDATE files SET chatId = :chatId, messageId = :messageId WHERE id = :id")
    suspend fun repoint(id: String, chatId: Long, messageId: Long)

    /**
     * vc192 heal candidates: every chat any local row points at. The
     * storage-channel registry can miss a drive (upstream #34 shape), but a
     * healthy row's chatId is first-hand evidence the chat exists.
     */
    @Query("SELECT DISTINCT chatId FROM files WHERE chatId IS NOT NULL")
    suspend fun distinctChatIds(): List<Long>

    @Query(
        """SELECT folderId AS folderId, chatId AS chatId FROM files
           WHERE folderId IS NOT NULL AND chatId IS NOT NULL AND trashedAt IS NULL
           GROUP BY folderId, chatId"""
    )
    suspend fun folderOwners(): List<FolderOwner>

    @Query("SELECT COUNT(*) FROM files WHERE trashedAt IS NULL AND chatId IS :chatId")
    suspend fun fileCount(chatId: Long?): Int

    @Query("DELETE FROM files WHERE chatId = :chatId AND localPath IS NULL")
    suspend fun deleteRemoteOnlyInChat(chatId: Long): Int

    @Query(
        """UPDATE files SET chatId = NULL, messageId = NULL, remoteFileId = NULL,
           remoteUniqueId = NULL, backupState = 'NONE' WHERE chatId = :chatId"""
    )
    suspend fun detachChat(chatId: Long): Int

    @Query(
        """SELECT * FROM files
           WHERE name = :name AND sizeBytes = :sizeBytes AND chatId IS :chatId
             AND messageId IS NOT NULL AND localPath IS NULL AND trashedAt IS NULL"""
    )
    suspend fun unlinkedRemoteMatches(
        name: String,
        sizeBytes: Long,
        chatId: Long?
    ): List<FileEntity>

    @Query("SELECT * FROM files WHERE remoteUniqueId IN (:uniqueIds)")
    suspend fun byRemoteUniqueIds(uniqueIds: List<String>): List<FileEntity>

    /** Rows bound to exact channel messages — the primary identity sync matches on. */
    @Query("SELECT * FROM files WHERE chatId = :chatId AND messageId IN (:messageIds)")
    suspend fun byMessageIds(chatId: Long, messageIds: List<Long>): List<FileEntity>

    /** Every row in the chat that is bound to a channel message. */
    @Query("SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, substr(remoteBase, 1, 16384) AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE chatId = :chatId AND messageId IS NOT NULL")
    suspend fun boundRowsInChat(chatId: Long): List<FileEntity>

    data class ChatFileCount(val chatId: Long, val count: Int)

    @Query(
        "SELECT chatId AS chatId, COUNT(*) AS count FROM files " +
            "WHERE chatId IS NOT NULL AND messageId IS NOT NULL AND trashedAt IS NULL " +
            "GROUP BY chatId"
    )
    fun observeBoundCountsByChat(): Flow<List<ChatFileCount>>

    /**
     * One pass for every home screen number: separate observed queries each rescan the table on any
     * write.
     */
    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT COUNT(*) AS total,
                  COALESCE(SUM(CASE WHEN messageId IS NOT NULL THEN sizeBytes END), 0)
                      AS remoteBytes,
                  COALESCE(SUM(CASE WHEN backupState = 'BACKED_UP' THEN 1 END), 0)
                      AS backedUp,
                  COALESCE(SUM(CASE WHEN backupState = 'QUEUED' THEN 1 END), 0) AS queued,
                  COALESCE(SUM(CASE WHEN backupState = 'FAILED' THEN 1 END), 0) AS failed,
                  COALESCE(SUM(
                      CASE WHEN localPath IS NOT NULL AND messageId IS NULL
                                AND backupState IN ('NONE', 'FAILED') THEN 1 END
                  ), 0) AS localOnly,
                  COALESCE(SUM(
                      CASE WHEN localPath IS NOT NULL
                                AND (isAvailableOffline = 1
                                     OR folderId IN (SELECT id FROM offline_folders))
                           THEN sizeBytes END
                  ), 0) AS offlineBytes
           FROM files
           WHERE trashedAt IS NULL AND chatId IS :chatId"""
    )
    fun observeHomeAggregates(chatId: Long?): Flow<HomeAggregates>

    @Query("UPDATE files SET name = :name, modifiedAt = :modifiedAt WHERE id = :id")
    suspend fun rename(id: String, name: String, modifiedAt: Long)

    @Query("UPDATE files SET folderId = :folderId, modifiedAt = :modifiedAt WHERE id IN (:ids)")
    suspend fun move(ids: List<String>, folderId: String?, modifiedAt: Long)

    /**
     * A sync pass must never observe a new folderId without the corresponding dirty flag.
     * Otherwise an old Telegram manifest can immediately reconcile the file back to its
     * previous folder before the publish worker has a chance to run.
     */
    @Transaction
    suspend fun moveAndMarkPendingPublish(
        ids: List<String>,
        folderId: String?,
        modifiedAt: Long
    ) {
        ids.distinct().chunked(400).forEach { batch ->
            move(batch, folderId, modifiedAt)
            markPendingPublish(batch)
        }
    }

    @Query("UPDATE files SET isFavorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<String>, favorite: Boolean)

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT EXISTS(
               SELECT 1 FROM files
               WHERE id = :id
                 AND (isAvailableOffline = 1
                      OR (folderId IS NOT NULL
                          AND folderId IN (SELECT id FROM offline_folders)))
           )"""
    )
    suspend fun isKeptOffline(id: String): Boolean

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT id FROM files
           WHERE id IN (:ids)
             AND (isAvailableOffline = 1
                  OR (folderId IS NOT NULL
                      AND folderId IN (SELECT id FROM offline_folders)))"""
    )
    suspend fun keptOfflineIds(ids: List<String>): List<String>

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT id FROM files
           WHERE localPath IS NULL
             AND messageId IS NOT NULL
             AND trashedAt IS NULL
             AND chatId IS :chatId
             AND (isAvailableOffline = 1
                  OR (folderId IS NOT NULL
                      AND folderId IN (SELECT id FROM offline_folders)))"""
    )
    fun observeAvailableOfflineMissingIds(chatId: Long?): Flow<List<String>>

    @Query("UPDATE files SET contentHash = :contentHash WHERE id = :id")
    suspend fun setContentHash(id: String, contentHash: String)

    @Query("UPDATE files SET isAvailableOffline = :available WHERE id IN (:ids)")
    suspend fun setAvailableOffline(ids: List<String>, available: Boolean)

    @Query("UPDATE files SET isHidden = :hidden WHERE id IN (:ids)")
    suspend fun setHidden(ids: List<String>, hidden: Boolean)

    @Query("UPDATE files SET isArchived = :archived WHERE id IN (:ids)")
    suspend fun setArchived(ids: List<String>, archived: Boolean)

    @Query("UPDATE files SET backupState = :state WHERE id = :id")
    suspend fun setBackupState(id: String, state: BackupState)

    @Query("UPDATE files SET backupState = :state WHERE id IN (:ids)")
    suspend fun setBackupStates(ids: List<String>, state: BackupState)

    /**
     * Only local-only rows are downgraded, so a file is never shown unsaved while its copy is in
     * the channel.
     */
    @Query("UPDATE files SET backupState = :state WHERE id = :id AND messageId IS NULL")
    suspend fun setBackupStateIfLocalOnly(id: String, state: BackupState)

    @Query(
        """UPDATE files SET backupState = 'BACKED_UP'
           WHERE messageId IS NOT NULL
             AND backupState NOT IN ('BACKED_UP', 'UPLOADING')"""
    )
    suspend fun repairBackedUpStates(): Int

    @Query(
        """UPDATE files SET backupState = 'NONE'
           WHERE backupState IN ('QUEUED', 'UPLOADING')
             AND id NOT IN (
                 SELECT fileId FROM transfers
                  WHERE fileId IS NOT NULL
                    AND state IN ('QUEUED', 'RUNNING', 'PAUSED')
             )"""
    )
    suspend fun clearStaleQueuedStates(): Int

    @Query(
        """UPDATE files SET backupState = 'NONE'
           WHERE backupState = 'FAILED'
             AND id NOT IN (
                 SELECT fileId FROM transfers
                  WHERE fileId IS NOT NULL AND state = 'FAILED'
             )"""
    )
    suspend fun clearStaleFailedStates(): Int

    @Query(
        """DELETE FROM files
           WHERE messageId IS NULL AND trashedAt IS NULL
             AND id IN (
                 SELECT fileId FROM transfers
                  WHERE fileId IS NOT NULL
                    AND state = 'CANCELLED'
             )
             AND id NOT IN (
                 SELECT fileId FROM transfers
                  WHERE fileId IS NOT NULL AND state != 'CANCELLED'
             )"""
    )
    suspend fun deleteCancelledBackupEntries(): Int

    @Query(
        """UPDATE files SET chatId = :chatId, messageId = :messageId,
           remoteFileId = :remoteFileId, remoteUniqueId = :remoteUniqueId,
           iconFileId = COALESCE(:iconFileId, iconFileId),
           modifiedAt = CASE WHEN :modifiedAt > 0 THEN :modifiedAt ELSE modifiedAt END,
           backupState = :state WHERE id = :id"""
    )
    suspend fun setRemoteMapping(
        id: String,
        chatId: Long?,
        messageId: Long?,
        remoteFileId: String?,
        remoteUniqueId: String?,
        state: BackupState,
        iconFileId: String? = null,
        // Upload completion stamps the file as modified now, so DATE_MODIFIED
        // sorting puts fresh uploads on top instead of using the source mtime.
        modifiedAt: Long = 0
    )

    @Query(
        """UPDATE files
           SET messageId = NULL, remoteFileId = NULL, remoteUniqueId = NULL,
               backupState = 'NONE'
           WHERE id = :id"""
    )
    suspend fun detachRemote(id: String)

    @Query("UPDATE files SET remoteBase = :remoteBase WHERE id = :id")
    suspend fun setRemoteBase(id: String, remoteBase: String?)

    @Query("UPDATE files SET localPath = :localPath WHERE id = :id")
    suspend fun setLocalPath(id: String, localPath: String?)

    @Query(
        """UPDATE files
           SET trashedAt = :trashedAt,
               preTrashFolderId = folderId,
               folderId = NULL,
               modifiedAt = :trashedAt
           WHERE id IN (:ids)"""
    )
    suspend fun moveToTrash(ids: List<String>, trashedAt: Long)

    /**
     * Trash mutations must become visible to sync as one atomic change. Otherwise a remote
     * reconciliation can observe the trashed row before pendingPublish is set and restore its
     * old folder state from the still-current Telegram manifest.
     */
    @Transaction
    suspend fun moveToTrashAndMarkPendingPublish(ids: List<String>, trashedAt: Long) {
        ids.distinct().chunked(400).forEach { batch ->
            moveToTrash(batch, trashedAt)
            markPendingPublish(batch)
        }
    }

    /** Same atomicity rule as move/trash: the rename and its marker land together. */
    @Transaction
    suspend fun renameAndMarkPendingPublish(id: String, name: String, modifiedAt: Long) {
        rename(id, name, modifiedAt)
        markPendingPublish(listOf(id))
    }

    @Transaction
    suspend fun setFavoriteAndMarkPendingPublish(ids: List<String>, favorite: Boolean) {
        ids.distinct().chunked(400).forEach { batch ->
            setFavorite(batch, favorite)
            markPendingPublish(batch)
        }
    }

    @Transaction
    suspend fun setHiddenAndMarkPendingPublish(ids: List<String>, hidden: Boolean) {
        ids.distinct().chunked(400).forEach { batch ->
            setHidden(batch, hidden)
            markPendingPublish(batch)
        }
    }

    @Transaction
    suspend fun setArchivedAndMarkPendingPublish(ids: List<String>, archived: Boolean) {
        ids.distinct().chunked(400).forEach { batch ->
            setArchived(batch, archived)
            markPendingPublish(batch)
        }
    }

    /**
     * Restoring is a move + un-trash and needs the same atomic visibility as one:
     * a reconcile that observes the restored row before its marker lands treats
     * the still-current manifest as truth and trashes it again. [orphanedIds] are
     * the restored rows whose pre-trash folder no longer exists; they land at the
     * drive root inside the same transaction.
     */
    @Transaction
    suspend fun restoreAndMarkPendingPublish(
        ids: List<String>,
        orphanedIds: List<String>,
        modifiedAt: Long
    ) {
        val distinct = ids.distinct()
        distinct.chunked(400).forEach { batch -> restoreFromTrash(batch) }
        if (orphanedIds.isNotEmpty()) {
            move(orphanedIds.distinct(), null, modifiedAt)
        }
        distinct.chunked(400).forEach { batch -> markPendingPublish(batch) }
    }

    @Transaction
    suspend fun restoreMoveAndMarkPendingPublish(
        id: String,
        folderId: String?,
        modifiedAt: Long
    ) {
        restoreFromTrash(listOf(id))
        move(listOf(id), folderId, modifiedAt)
        markPendingPublish(listOf(id))
    }

    @Query(
        """UPDATE files SET folderId = preTrashFolderId, trashedAt = NULL, preTrashFolderId = NULL
           WHERE id IN (:ids)"""
    )
    suspend fun restoreFromTrash(ids: List<String>)

    @Query(
        """SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files
           WHERE trashedAt IS NOT NULL AND chatId IS :chatId
             AND (preTrashFolderId IS NULL
                  OR preTrashFolderId NOT IN
                     (SELECT id FROM folders WHERE trashedAt IS NOT NULL))
           ORDER BY trashedAt DESC"""
    )
    fun observeTrashRoots(chatId: Long?): Flow<List<FileEntity>>

    @Query(
        """SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files
           WHERE trashedAt IS NOT NULL AND preTrashFolderId IN (:folderIds)
             AND (chatId IS :chatId OR chatId IS NULL)"""
    )
    suspend fun trashedInFolders(folderIds: List<String>, chatId: Long?): List<FileEntity>

    @Query(
        """SELECT preTrashFolderId AS parentId, COUNT(*) AS childCount FROM files
           WHERE trashedAt IS NOT NULL AND preTrashFolderId IN (:folderIds)
             AND (chatId IS :chatId OR chatId IS NULL)
           GROUP BY preTrashFolderId"""
    )
    suspend fun trashedFileCounts(folderIds: List<String>, chatId: Long?): List<TrashChildCount>

    @Query("SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE trashedAt IS NOT NULL AND trashedAt < :threshold")
    suspend fun trashOlderThan(threshold: Long): List<FileEntity>

    @Query("SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE trashedAt IS NOT NULL AND chatId IS :chatId")
    suspend fun trashInChat(chatId: Long?): List<FileEntity>

    @Query("DELETE FROM files WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query(
        """SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, NULL AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files
           WHERE folderId = :folderId AND trashedAt IS NULL
             AND (chatId IS :chatId OR chatId IS NULL)"""
    )
    suspend fun filesInFolder(folderId: String, chatId: Long?): List<FileEntity>

    @Query(
        """SELECT files.id, files.folderId, substr(files.name, 1, 2048) AS name, files.sizeBytes, substr(files.mimeType, 1, 256) AS mimeType, files.category, substr(files.localPath, 1, 4096) AS localPath, substr(files.contentHash, 1, 512) AS contentHash, files.chatId, files.messageId, substr(files.remoteFileId, 1, 4096) AS remoteFileId, substr(files.remoteUniqueId, 1, 4096) AS remoteUniqueId, files.backupState, files.isHidden, files.isArchived, files.isFavorite, files.isAvailableOffline, files.isEncrypted, files.width, files.height, files.durationMs, files.trashedAt, files.preTrashFolderId, files.pendingPublish, files.partCount, substr(files.iconFileId, 1, 4096) AS iconFileId, files.createdAt, files.modifiedAt, files.addedAt, NULL AS manifestExtra, NULL AS remoteBase, files.publishAttempts, substr(files.lastPublishError, 1, 512) AS lastPublishError, files.publishParked FROM files
           JOIN folders ON folders.id = COALESCE(files.folderId, files.preTrashFolderId)
           WHERE files.chatId IS NOT NULL AND folders.chatId IS NOT NULL
             AND files.chatId != folders.chatId"""
    )
    suspend fun strayFiles(): List<FileEntity>

    @Query("UPDATE files SET preTrashFolderId = :folderId WHERE id = :id")
    suspend fun setPreTrashFolder(id: String, folderId: String?)

    @Query("SELECT COUNT(*) FROM files WHERE folderId = :folderId OR preTrashFolderId = :folderId")
    suspend fun countInFolder(folderId: String): Int

    @Query("SELECT id, folderId, substr(name, 1, 2048) AS name, sizeBytes, substr(mimeType, 1, 256) AS mimeType, category, substr(localPath, 1, 4096) AS localPath, substr(contentHash, 1, 512) AS contentHash, chatId, messageId, substr(remoteFileId, 1, 4096) AS remoteFileId, substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, width, height, durationMs, trashedAt, preTrashFolderId, pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, createdAt, modifiedAt, addedAt, NULL AS manifestExtra, substr(remoteBase, 1, 16384) AS remoteBase, publishAttempts, substr(lastPublishError, 1, 512) AS lastPublishError, publishParked FROM files WHERE messageId IS NOT NULL")
    suspend fun filesWithRemote(): List<FileEntity>

    @Query("SELECT localPath FROM files WHERE localPath IS NOT NULL")
    suspend fun allLocalPaths(): List<String>

    /**
     * vc263: local copies whose upload is confirmed — the stranded
     * sweep lists these for clear (never silent-deletes them).
     */
    @Query(
        "SELECT localPath FROM files WHERE localPath IS NOT NULL " +
            "AND backupState = 'BACKED_UP' AND messageId IS NOT NULL " +
            "AND remoteFileId IS NOT NULL"
    )
    suspend fun backedUpLocalPaths(): List<String>

    /**
     * vc278 Note 50: confirmed-upload local copies with their file
     * ids, so auto-clear can respect Available Offline pins and
     * clear the DB path after deleting the app-owned copy.
     */
    @Query(
        "SELECT id, localPath, sizeBytes FROM files WHERE localPath IS NOT NULL " +
            "AND backupState = 'BACKED_UP' AND messageId IS NOT NULL " +
            "AND remoteFileId IS NOT NULL AND trashedAt IS NULL"
    )
    suspend fun backedUpLocalCopyRefs(): List<BackedUpLocalCopyRef>

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT COALESCE(SUM(sizeBytes), 0) FROM files
           WHERE localPath IS NOT NULL
             AND messageId IS NOT NULL
             AND backupState = 'BACKED_UP'
             AND chatId IS :chatId
             AND isAvailableOffline = 0
             AND (folderId IS NULL OR folderId NOT IN (SELECT id FROM offline_folders))"""
    )
    fun observeReclaimableBytes(chatId: Long?): Flow<Long>

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT id FROM files
           WHERE localPath IS NOT NULL
             AND messageId IS NOT NULL
             AND backupState = 'BACKED_UP'
             AND chatId IS :chatId
             AND isAvailableOffline = 0
             AND (folderId IS NULL OR folderId NOT IN (SELECT id FROM offline_folders))"""
    )
    suspend fun reclaimableFileIds(chatId: Long?): List<String>

    @Query(
        """WITH RECURSIVE offline_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN offline_folders ON folders.parentId = offline_folders.id
           )
           SELECT id, localPath FROM files
           WHERE localPath IS NOT NULL
             AND messageId IS NOT NULL
             AND backupState = 'BACKED_UP'
             AND isAvailableOffline = 0
             AND (folderId IS NULL OR folderId NOT IN (SELECT id FROM offline_folders))"""
    )
    suspend fun reclaimableLocalCopies(): List<LocalCopyRef>

    /** A backup scan only walks device folders, so these need queueing by id.
     *  Zero-byte placeholders stay out (structure only). */
    @Query(
        """SELECT id FROM files
           WHERE trashedAt IS NULL
             AND localPath IS NOT NULL
             AND messageId IS NULL
             AND sizeBytes > 0
             AND backupState IN ('NONE', 'FAILED')
             AND chatId IS :chatId"""
    )
    suspend fun localOnlyFileIds(chatId: Long?): List<String>

    @Query(
        """SELECT id FROM files
           WHERE trashedAt IS NULL
             AND messageId IS NULL
             AND sizeBytes > 0
             AND backupState = 'QUEUED'
             AND chatId IS :chatId
             AND id NOT IN (
               SELECT fileId FROM transfers
               WHERE state IN ('QUEUED', 'RUNNING', 'PAUSED')
             )"""
    )
    suspend fun queuedWithoutTransferFileIds(chatId: Long?): List<String>

    /**
     * vc189 Note 45: Gallery Albums lists only albums that contain media OF
     * THE REQUESTED SECTION. The rows are grouped from the files table over
     * [categories] alone, so an album appears iff its count of that section's
     * media type is > 0 — there is deliberately no empty-folder branch (the
     * pre-Note-45 UNION ALL that emitted 0-item tiles for leaf folders with
     * no files at all is gone). Count, latestAt and the cover subquery are
     * all computed over the same [categories] set, so a tile's count text is
     * the per-type count and its cover is a member of that same set (never a
     * pick from an empty set: a listed album has at least one such file).
     * Callers pass the section's categories: Photos = [IMAGE],
     * Videos = [VIDEO], Audio = [AUDIO], All/root = [IMAGE, VIDEO, AUDIO].
     * This query backs ONLY the Gallery albums listing (via
     * FileRepository.observeAlbums); the Files folder listing uses
     * FolderDao's children queries, which are untouched, so empty folders
     * stay fully visible and usable in Files.
     *
     * vc189 Note 48: the cover is the album's FIRST item — literally the
     * first tile the user sees when opening the album without changing
     * sorts. The album view's default ordering is the gallery sort default
     * (UserPreferences.gallerySortField/gallerySortDirection =
     * DATE_MODIFIED/DESCENDING), which FileQueryBuilder renders as
     * `ORDER BY modifiedAt DESC, id ASC`, so the cover subquery orders by
     * exactly that key over the same [categories] set. The `id ASC`
     * tie-break is load-bearing: items that arrive together routinely
     * share a modifiedAt, and without it SQLite's pick among ties is
     * unspecified (scan order), so the cover could be a later tile rather
     * than the first one. Per section: Photos cover = first photo,
     * Videos = first video (its poster frame), Audio = first audio (its
     * embedded cover art), All/root = first item overall.
     */
    @Query(
"""SELECT f.folderId AS folderId,
                  fo.name AS name,
                  COUNT(*) AS itemCount,
                  (SELECT c.id FROM files c
                     WHERE c.folderId IS f.folderId
                       AND c.chatId IS :chatId
                       AND c.trashedAt IS NULL
                       AND c.category IN (:categories)
                       AND (:showHidden = 1 OR c.isHidden = 0)
                       AND (:showArchived = 1 OR c.isArchived = 0)
                     ORDER BY c.modifiedAt DESC, c.id ASC LIMIT 1) AS coverFileId,
                  MAX(f.modifiedAt) AS latestAt,
                  SUM(f.sizeBytes) AS totalBytes,
                  MAX(f.addedAt) AS latestAddedAt
           FROM files f
           LEFT JOIN folders fo ON fo.id = f.folderId
           WHERE f.trashedAt IS NULL AND f.chatId IS :chatId
             AND f.category IN (:categories)
             AND (:showHidden = 1 OR f.isHidden = 0)
             AND (:showArchived = 1 OR f.isArchived = 0)
           GROUP BY f.folderId
           ORDER BY latestAt DESC"""
    )
    fun observeAlbumsScoped(
        showHidden: Boolean,
        showArchived: Boolean,
        chatId: Long?,
        categories: List<String>
    ): Flow<List<AlbumSummary>>

    @Query("SELECT name FROM files WHERE folderId IS :folderId AND trashedAt IS NULL")
    suspend fun namesInFolder(folderId: String?): List<String>

    /**
     * vc190 Note 3 heal pass: stored AUDIO rows that still have a local copy
     * on disk, newest first. Only these can be probed against their container;
     * rows with no local copy are unprovable and are never selected. Bounded
     * by [limit] per run — flipped rows leave the AUDIO set, so repeated runs
     * drain the backlog instead of re-scanning it forever.
     */
    @Query(
        """SELECT * FROM files
           WHERE category = 'AUDIO' AND localPath IS NOT NULL AND trashedAt IS NULL
           ORDER BY addedAt DESC LIMIT :limit"""
    )
    suspend fun audioRowsWithLocalCopy(limit: Int): List<FileEntity>

    @Query(
        """SELECT name FROM files
           WHERE folderId IS :folderId AND trashedAt IS NULL AND id != :excludeId"""
    )
    suspend fun namesInFolderExcluding(folderId: String?, excludeId: String): List<String>

    // ---- vc255 Properties: aggregate/projected only, never full rows ----

    @Query(
        """SELECT id, folderId, substr(name, 1, 512) AS name, sizeBytes,
                  substr(mimeType, 1, 256) AS mimeType, category, chatId,
                  trashedAt, substr(contentHash, 1, 512) AS contentHash,
                  partCount, width, height, durationMs, createdAt,
                  modifiedAt, addedAt, isHidden, isArchived, isFavorite,
                  isAvailableOffline, isEncrypted,
                  (localPath IS NOT NULL) AS hasLocalCopy
             FROM files WHERE id IN (:ids)"""
    )
    suspend fun propertiesFilesByIds(ids: List<String>): List<FilePropertiesRow>

    @Query(
        """SELECT category AS category, COUNT(*) AS fileCount,
                  COALESCE(SUM(sizeBytes), 0) AS totalBytes
             FROM files WHERE id IN (:ids) GROUP BY category"""
    )
    suspend fun propertiesDirectCategories(ids: List<String>): List<PropertiesCategoryRow>

    @Query(
        """SELECT chatId AS chatId, COUNT(*) AS fileCount,
                  COALESCE(SUM(sizeBytes), 0) AS totalBytes
             FROM files WHERE id IN (:ids) GROUP BY chatId"""
    )
    suspend fun propertiesDirectDrives(ids: List<String>): List<PropertiesDriveRow>

    /** Whole-drive indexed totals (non-trashed) for the Properties donut. */
    @Query(
        """SELECT chatId AS chatId, COUNT(*) AS fileCount,
                  COALESCE(SUM(sizeBytes), 0) AS totalBytes
             FROM files
            WHERE chatId IN (:chatIds) AND trashedAt IS NULL
            GROUP BY chatId"""
    )
    suspend fun propertiesDriveTotals(chatIds: List<Long>): List<PropertiesDriveRow>

    /** Files in no drive yet (chatId NULL), whole-index total. */
    @Query(
        """SELECT NULL AS chatId, COUNT(*) AS fileCount,
                  COALESCE(SUM(sizeBytes), 0) AS totalBytes
             FROM files WHERE chatId IS NULL AND trashedAt IS NULL"""
    )
    suspend fun propertiesNoDriveTotal(): PropertiesDriveRow
}

/** Room row for [FileDao.backedUpLocalCopyRefs]. */
data class BackedUpLocalCopyRef(
    val id: String,
    val localPath: String,
    val sizeBytes: Long
)
