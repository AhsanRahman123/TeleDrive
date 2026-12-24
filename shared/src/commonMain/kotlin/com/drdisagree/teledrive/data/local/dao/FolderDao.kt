package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Update
    suspend fun update(folder: FolderEntity)

    @Query("UPDATE folders SET pendingPublish = 1")
    suspend fun markPendingPublish()

    @Query("UPDATE folders SET pendingPublish = 0")
    suspend fun clearPendingPublish()

    @Query("SELECT COUNT(*) FROM folders WHERE pendingPublish = 1")
    suspend fun pendingPublishCount(): Int

    @Query("UPDATE folders SET parentId = :to, changedAt = :changedAt WHERE parentId = :from")
    suspend fun reparentChildren(from: String, to: String, changedAt: Long)

    @Query(
        """UPDATE folders SET preTrashParentId = :to, changedAt = :changedAt
           WHERE preTrashParentId = :from"""
    )
    suspend fun retargetTrashedChildren(from: String, to: String, changedAt: Long)

    @Query("SELECT COUNT(*) FROM folders WHERE pendingPublish = 1")
    fun observePendingPublishCount(): Flow<Int>

    @Query("SELECT * FROM folders")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun byId(id: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE id = :id")
    fun observeById(id: String): Flow<FolderEntity?>

    @Query(
        """SELECT folders.*,
                  -- vc259: full recursive totals like PC Properties.
                  -- Direct-children counts made a nested folder read
                  -- "6 files" while its tree held far more.
                  -- vc260: +child.chatId (unary plus) is load-bearing:
                  -- without it SQLite picks the chatId index for the
                  -- recursive step and scans every folder in the drive
                  -- for every tree node, so opening a folder took
                  -- minutes on a large library and starved every other
                  -- section's queries. The plus keeps the filter but
                  -- forces the parentId index.
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL AND +child.chatId IS :chatId
                       AND (:showHidden = 1 OR child.isHidden = 0)
                       AND (:showArchived = 1 OR child.isArchived = 0))
                   SELECT COUNT(*) FROM files
                    WHERE files.folderId IN (SELECT id FROM tree)
                      AND files.trashedAt IS NULL
                      AND files.chatId IS :chatId
                      AND (:showHidden = 1 OR files.isHidden = 0)
                      AND (:showArchived = 1 OR files.isArchived = 0)) AS fileCount,
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL AND +child.chatId IS :chatId
                       AND (:showHidden = 1 OR child.isHidden = 0)
                       AND (:showArchived = 1 OR child.isArchived = 0))
                   SELECT COUNT(*) - 1 FROM tree) AS folderCount
             FROM folders
            WHERE parentId IS :parentId AND +chatId IS :chatId AND trashedAt IS NULL
              AND (:showHidden = 1 OR isHidden = 0)
              AND (:showArchived = 1 OR isArchived = 0)
            ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeChildrenWithCountsScoped(
        parentId: String?,
        chatId: Long?,
        showHidden: Boolean,
        showArchived: Boolean
    ): Flow<List<FolderWithCount>>

    @Query(
        """SELECT folders.*,
                  -- vc259: full recursive totals like PC Properties.
                  -- Direct-children counts made a nested folder read
                  -- "6 files" while its tree held far more.
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL AND +child.chatId IS :chatId
                       AND (:showHidden = 1 OR child.isHidden = 0)
                       AND (:showArchived = 1 OR child.isArchived = 0))
                   SELECT COUNT(*) FROM files
                    WHERE files.folderId IN (SELECT id FROM tree)
                      AND files.trashedAt IS NULL
                      AND files.chatId IS :chatId
                      AND (:showHidden = 1 OR files.isHidden = 0)
                      AND (:showArchived = 1 OR files.isArchived = 0)) AS fileCount,
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL AND +child.chatId IS :chatId
                       AND (:showHidden = 1 OR child.isHidden = 0)
                       AND (:showArchived = 1 OR child.isArchived = 0))
                   SELECT COUNT(*) - 1 FROM tree) AS folderCount
             FROM folders
            WHERE chatId IS :chatId AND trashedAt IS NULL
              AND name LIKE :pattern ESCAPE '\'
              AND (:showHidden = 1 OR isHidden = 0)
              AND (:showArchived = 1 OR isArchived = 0)
            ORDER BY name COLLATE NOCASE ASC
            LIMIT :limit"""
    )
    fun observeMatchingWithCountsScoped(
        pattern: String,
        chatId: Long?,
        showHidden: Boolean,
        showArchived: Boolean,
        limit: Int
    ): Flow<List<FolderWithCount>>

    @Query("UPDATE folders SET chatId = :chatId WHERE chatId IS NULL")
    suspend fun claimUnownedRows(chatId: Long)

    @Query(
        """SELECT * FROM folders
           WHERE parentId IS :parentId AND chatId IS :chatId AND trashedAt IS NULL"""
    )
    suspend fun childrenOf(parentId: String?, chatId: Long?): List<FolderEntity>

    @Query(
        """WITH RECURSIVE covering_folders(id) AS (
               SELECT id FROM folders WHERE isFavorite = 1
               UNION
               SELECT folders.id FROM folders
               JOIN covering_folders ON folders.parentId = covering_folders.id
           )
           SELECT folders.*,
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL)
                   SELECT COUNT(*) FROM files
                    WHERE files.folderId IN (SELECT id FROM tree)
                      AND files.trashedAt IS NULL
                      AND files.isHidden = 0 AND files.isArchived = 0) AS fileCount,
                  (WITH RECURSIVE tree(id) AS (
                     SELECT folders.id
                     UNION
                     SELECT child.id FROM folders AS child
                     JOIN tree ON child.parentId = tree.id
                     WHERE child.trashedAt IS NULL)
                   SELECT COUNT(*) - 1 FROM tree) AS folderCount
             FROM folders
            WHERE trashedAt IS NULL AND isFavorite = 1 AND chatId IS :chatId
              AND (parentId IS NULL OR parentId NOT IN (SELECT id FROM covering_folders))
            ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeFavorites(chatId: Long?): Flow<List<FolderWithCount>>

    @Query(
        """WITH RECURSIVE covering_folders(id) AS (
               SELECT id FROM folders WHERE isAvailableOffline = 1
               UNION
               SELECT folders.id FROM folders
               JOIN covering_folders ON folders.parentId = covering_folders.id
           )
           SELECT folders.*,
                  (SELECT COUNT(*) FROM files
                    WHERE files.folderId = folders.id AND files.trashedAt IS NULL
                      AND files.isHidden = 0 AND files.isArchived = 0) AS fileCount,
                  (SELECT COUNT(*) FROM folders AS child
                    WHERE child.parentId = folders.id AND child.trashedAt IS NULL) AS folderCount
             FROM folders
            WHERE trashedAt IS NULL AND isAvailableOffline = 1 AND chatId IS :chatId
              AND (parentId IS NULL OR parentId NOT IN (SELECT id FROM covering_folders))
            ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeAvailableOffline(chatId: Long?): Flow<List<FolderWithCount>>
    @Query(
        """WITH RECURSIVE covering_folders(id) AS (
               SELECT id FROM folders WHERE isArchived = 1
               UNION
               SELECT folders.id FROM folders
               JOIN covering_folders ON folders.parentId = covering_folders.id
           )
           SELECT folders.*,
                  (SELECT COUNT(*) FROM files
                    WHERE files.folderId = folders.id AND files.trashedAt IS NULL) AS fileCount,
                  (SELECT COUNT(*) FROM folders AS child
                    WHERE child.parentId = folders.id AND child.trashedAt IS NULL) AS folderCount
             FROM folders
            WHERE trashedAt IS NULL AND isArchived = 1 AND chatId IS :chatId
              AND (parentId IS NULL OR parentId NOT IN (SELECT id FROM covering_folders))
            ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeArchived(chatId: Long?): Flow<List<FolderWithCount>>
    @Query(
        """WITH RECURSIVE covering_folders(id) AS (
               SELECT id FROM folders WHERE isHidden = 1
               UNION
               SELECT folders.id FROM folders
               JOIN covering_folders ON folders.parentId = covering_folders.id
           )
           SELECT folders.*,
                  (SELECT COUNT(*) FROM files
                    WHERE files.folderId = folders.id AND files.trashedAt IS NULL) AS fileCount,
                  (SELECT COUNT(*) FROM folders AS child
                    WHERE child.parentId = folders.id AND child.trashedAt IS NULL) AS folderCount
             FROM folders
            WHERE trashedAt IS NULL AND isHidden = 1 AND chatId IS :chatId
              AND (parentId IS NULL OR parentId NOT IN (SELECT id FROM covering_folders))
            ORDER BY name COLLATE NOCASE ASC"""
    )
    fun observeHidden(chatId: Long?): Flow<List<FolderWithCount>>

    @Query(
        """SELECT name FROM folders
           WHERE parentId IS :parentId AND chatId IS :chatId AND trashedAt IS NULL"""
    )
    suspend fun namesIn(parentId: String?, chatId: Long?): List<String>

    @Query(
        """SELECT name FROM folders
           WHERE parentId IS :parentId AND chatId IS :chatId
             AND trashedAt IS NULL AND id != :excludeId"""
    )
    suspend fun namesInExcluding(
        parentId: String?,
        chatId: Long?,
        excludeId: String
    ): List<String>

    @Query(
        "UPDATE folders SET name = :name, modifiedAt = :modifiedAt, changedAt = :modifiedAt WHERE id = :id"
    )
    suspend fun rename(id: String, name: String, modifiedAt: Long)

    @Query(
        """UPDATE folders SET parentId = :parentId, modifiedAt = :modifiedAt, changedAt = :modifiedAt
           WHERE id = :id"""
    )
    suspend fun move(id: String, parentId: String?, modifiedAt: Long)

    @Query("UPDATE folders SET isFavorite = :favorite, changedAt = :changedAt WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, changedAt: Long)

    @Query("UPDATE folders SET isAvailableOffline = :available WHERE id = :id")
    suspend fun setAvailableOffline(id: String, available: Boolean)

    @Query("UPDATE folders SET isHidden = :hidden, changedAt = :changedAt WHERE id = :id")
    suspend fun setHidden(id: String, hidden: Boolean, changedAt: Long)

    @Query("UPDATE folders SET isArchived = :archived, changedAt = :changedAt WHERE id = :id")
    suspend fun setArchived(id: String, archived: Boolean, changedAt: Long)

    @Query(
        """UPDATE folders SET trashedAt = :trashedAt, preTrashParentId = parentId, parentId = NULL,
                  changedAt = :trashedAt
           WHERE id = :id"""
    )
    suspend fun moveToTrash(id: String, trashedAt: Long)

    @Query(
        """UPDATE folders SET parentId = preTrashParentId, trashedAt = NULL, preTrashParentId = NULL,
                  changedAt = :changedAt
           WHERE id = :id"""
    )
    suspend fun restoreFromTrash(id: String, changedAt: Long)

    @Query(
        """SELECT * FROM folders
           WHERE trashedAt IS NOT NULL AND chatId IS :chatId
             AND (preTrashParentId IS NULL
                  OR preTrashParentId NOT IN
                     (SELECT id FROM folders WHERE trashedAt IS NOT NULL))
           ORDER BY trashedAt DESC"""
    )
    fun observeTrashRoots(chatId: Long?): Flow<List<FolderEntity>>

    @Query(
        """SELECT * FROM folders
           WHERE trashedAt IS NOT NULL AND preTrashParentId IN (:parentIds)
             AND chatId IS :chatId"""
    )
    suspend fun trashedChildrenOf(parentIds: List<String>, chatId: Long?): List<FolderEntity>

    @Query(
        """SELECT preTrashParentId AS parentId, COUNT(*) AS childCount FROM folders
           WHERE trashedAt IS NOT NULL AND preTrashParentId IN (:parentIds)
             AND chatId IS :chatId
           GROUP BY preTrashParentId"""
    )
    suspend fun trashedFolderCounts(parentIds: List<String>, chatId: Long?): List<TrashChildCount>

    @Query(
        """SELECT child.* FROM folders AS child
           JOIN folders AS parent ON child.parentId = parent.id
           WHERE child.trashedAt IS NULL AND parent.trashedAt IS NOT NULL
             AND child.chatId IS :chatId"""
    )
    suspend fun untrashedChildrenOfTrashed(chatId: Long?): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE trashedAt IS NOT NULL AND trashedAt < :threshold")
    suspend fun trashOlderThan(threshold: Long): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE trashedAt IS NOT NULL AND chatId IS :chatId")
    suspend fun trashInChat(chatId: Long?): List<FolderEntity>

    @Query("SELECT COUNT(*) FROM folders WHERE parentId = :id OR preTrashParentId = :id")
    suspend fun childCount(id: String): Int

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM folders WHERE chatId IS :chatId")
    suspend fun allFolders(chatId: Long?): List<FolderEntity>

    @Query("SELECT * FROM folders")
    suspend fun allFoldersAnyOwner(): List<FolderEntity>

    @Query(
        """WITH RECURSIVE child_folders(id) AS (
               SELECT id FROM folders WHERE id = :folderId
               UNION ALL
               SELECT folders.id FROM folders
               JOIN child_folders ON folders.parentId = child_folders.id
           )
           SELECT id FROM child_folders"""
    )
    suspend fun folderIdsInTree(folderId: String): List<String>

    @Query("UPDATE folders SET chatId = :chatId WHERE id = :id")
    suspend fun setChatId(id: String, chatId: Long?)

    /**
     * Recursive per-folder totals: for every folder in the drive, the sum of
     * files.sizeBytes over the folder itself and all descendant folders.
     * Trashed files and trashed folders are excluded (matching the counts).
     * UNION (not UNION ALL) keeps a parent cycle from recursing forever.
     */
    @Query(
        """WITH RECURSIVE folder_tree(rootId, id) AS (
               SELECT id, id FROM folders WHERE chatId IS :chatId AND trashedAt IS NULL
               UNION
               SELECT folder_tree.rootId, child.id FROM folders AS child
               JOIN folder_tree ON child.parentId = folder_tree.id
               WHERE child.trashedAt IS NULL
           )
           SELECT folder_tree.rootId AS folderId,
                  COALESCE(SUM(files.sizeBytes), 0) AS totalBytes
             FROM folder_tree
             LEFT JOIN files ON files.folderId = folder_tree.id
               AND files.trashedAt IS NULL AND files.chatId IS :chatId
            GROUP BY folder_tree.rootId"""
    )
    fun observeFolderTotalSizes(chatId: Long?): Flow<List<FolderTotalSize>>

    @Query(
        """WITH RECURSIVE folder_tree(rootId, id) AS (
               SELECT id, id FROM folders WHERE chatId IS :chatId AND trashedAt IS NULL
               UNION
               SELECT folder_tree.rootId, child.id FROM folders AS child
               JOIN folder_tree ON child.parentId = folder_tree.id
               WHERE child.trashedAt IS NULL
           )
           SELECT folder_tree.rootId AS folderId,
                  COALESCE(SUM(files.sizeBytes), 0) AS totalBytes
             FROM folder_tree
             LEFT JOIN files ON files.folderId = folder_tree.id
               AND files.trashedAt IS NULL AND files.chatId IS :chatId
            GROUP BY folder_tree.rootId"""
    )
    suspend fun folderTotalSizes(chatId: Long?): List<FolderTotalSize>

    /**
     * vc224: ONE recursive query returning, for every folder, the number of
     * non-trashed files in its whole subtree (totalFiles) and how many of
     * them have a recorded local copy (localFiles, localPath IS NOT NULL —
     * the exact predicate the vc222 file badge reads). Same folder_tree CTE
     * shape as observeFolderTotalSizes: a single Room query over indexed
     * folderId/parentId columns, observed once per screen and joined in
     * memory by folder id — no per-row queries and no disk I/O during
     * scroll. Room re-emits when files/folders change, so badges flip live
     * as downloads complete or local copies are deleted. UNION (not UNION
     * ALL) keeps a parent cycle from recursing forever.
     */
    @Query(
        """WITH RECURSIVE folder_tree(rootId, id) AS (
               SELECT id, id FROM folders WHERE chatId IS :chatId AND trashedAt IS NULL
               UNION
               SELECT folder_tree.rootId, child.id FROM folders AS child
               JOIN folder_tree ON child.parentId = folder_tree.id
               WHERE child.trashedAt IS NULL
           )
           SELECT folder_tree.rootId AS folderId,
                  COUNT(files.id) AS totalFiles,
                  COALESCE(SUM(CASE WHEN files.localPath IS NOT NULL THEN 1 ELSE 0 END), 0) AS localFiles
             FROM folder_tree
             LEFT JOIN files ON files.folderId = folder_tree.id
               AND files.trashedAt IS NULL AND files.chatId IS :chatId
            GROUP BY folder_tree.rootId"""
    )
    fun observeFolderDownloadCounts(chatId: Long?): Flow<List<FolderDownloadCounts>>

    @Query(
        """WITH RECURSIVE folder_tree(rootId, id) AS (
               SELECT id, id FROM folders WHERE chatId IS :chatId AND trashedAt IS NULL
               UNION
               SELECT folder_tree.rootId, child.id FROM folders AS child
               JOIN folder_tree ON child.parentId = folder_tree.id
               WHERE child.trashedAt IS NULL
           )
           SELECT folder_tree.rootId AS folderId,
                  COUNT(files.id) AS totalFiles,
                  COALESCE(SUM(CASE WHEN files.localPath IS NOT NULL THEN 1 ELSE 0 END), 0) AS localFiles
             FROM folder_tree
             LEFT JOIN files ON files.folderId = folder_tree.id
               AND files.trashedAt IS NULL AND files.chatId IS :chatId
            GROUP BY folder_tree.rootId"""
    )
    suspend fun folderDownloadCounts(chatId: Long?): List<FolderDownloadCounts>

    /**
     * vc259: files still uploading into each folder's subtree, so a
     * folder row can say "uploading N" instead of presenting a
     * partial landed count as the final truth mid-upload.
     */
    @Query(
        """WITH RECURSIVE folder_tree(rootId, id) AS (
               SELECT id, id FROM folders WHERE chatId IS :chatId AND trashedAt IS NULL
               UNION
               SELECT folder_tree.rootId, child.id FROM folders AS child
               JOIN folder_tree ON child.parentId = folder_tree.id
               WHERE child.trashedAt IS NULL
           )
           SELECT folder_tree.rootId AS folderId,
                  COUNT(DISTINCT transfers.id) AS uploadingFiles
             FROM folder_tree
             JOIN files ON files.folderId = folder_tree.id
               AND files.trashedAt IS NULL AND files.chatId IS :chatId
             JOIN transfers ON transfers.fileId = files.id
               AND transfers.type IN ('UPLOAD', 'BACKUP')
               AND transfers.state IN ('QUEUED', 'RUNNING', 'PAUSED')
            GROUP BY folder_tree.rootId"""
    )
    fun observeFolderUploadingCounts(chatId: Long?): Flow<List<FolderUploadingCounts>>

    // ---- vc255 Properties: aggregate/projected only, never full rows ----

    @Query(
        """SELECT id, parentId, preTrashParentId, substr(name, 1, 512) AS name,
                  chatId, trashedAt, isHidden, isArchived, isFavorite,
                  isAvailableOffline, createdAt, modifiedAt
             FROM folders WHERE id IN (:ids)"""
    )
    suspend fun propertiesFoldersByIds(ids: List<String>): List<FolderPropertiesRow>

    /**
     * Recursive aggregate per selected root. A live root's tree stops at
     * trashed child folders and excludes trashed files (they are in Trash,
     * matching the Files folder size); a trashed root covers its whole
     * trashed subtree. UNION keeps a parent cycle from recursing forever.
     * Callers pass disjoint minimal roots for totals, or every selected
     * folder for the Content tab (each root grouped separately).
     */
    @Query(
        """WITH RECURSIVE tree(rootId, id, rootTrashed) AS (
               SELECT id, id, (trashedAt IS NOT NULL) FROM folders
                WHERE id IN (:rootIds)
               UNION
               SELECT tree.rootId, child.id, tree.rootTrashed
                 FROM folders AS child
                 JOIN tree ON child.parentId = tree.id
                           OR child.preTrashParentId = tree.id
                WHERE tree.rootTrashed = 1 OR child.trashedAt IS NULL
           )
           SELECT tree.rootId AS rootId,
                  COUNT(DISTINCT files.id) AS fileCount,
                  COUNT(DISTINCT tree.id) AS folderCount,
                  COALESCE(SUM(files.sizeBytes), 0) AS totalBytes,
                  MIN(files.modifiedAt) AS oldestModifiedAt,
                  MAX(files.modifiedAt) AS newestModifiedAt
             FROM tree
             LEFT JOIN files ON files.folderId = tree.id
               AND (tree.rootTrashed = 1 OR files.trashedAt IS NULL)
            GROUP BY tree.rootId"""
    )
    suspend fun propertiesTreeAggregates(rootIds: List<String>): List<FolderTreeAggregate>

    @Query(
        """WITH RECURSIVE tree(rootId, id, rootTrashed) AS (
               SELECT id, id, (trashedAt IS NOT NULL) FROM folders
                WHERE id IN (:rootIds)
               UNION
               SELECT tree.rootId, child.id, tree.rootTrashed
                 FROM folders AS child
                 JOIN tree ON child.parentId = tree.id
                           OR child.preTrashParentId = tree.id
                WHERE tree.rootTrashed = 1 OR child.trashedAt IS NULL
           )
           SELECT files.category AS category,
                  COUNT(*) AS fileCount,
                  COALESCE(SUM(files.sizeBytes), 0) AS totalBytes
             FROM tree
             JOIN files ON files.folderId = tree.id
               AND (tree.rootTrashed = 1 OR files.trashedAt IS NULL)
            GROUP BY files.category"""
    )
    suspend fun propertiesTreeCategories(rootIds: List<String>): List<PropertiesCategoryRow>

    @Query(
        """WITH RECURSIVE tree(rootId, id, rootTrashed) AS (
               SELECT id, id, (trashedAt IS NOT NULL) FROM folders
                WHERE id IN (:rootIds)
               UNION
               SELECT tree.rootId, child.id, tree.rootTrashed
                 FROM folders AS child
                 JOIN tree ON child.parentId = tree.id
                           OR child.preTrashParentId = tree.id
                WHERE tree.rootTrashed = 1 OR child.trashedAt IS NULL
           )
           SELECT files.chatId AS chatId,
                  COUNT(*) AS fileCount,
                  COALESCE(SUM(files.sizeBytes), 0) AS totalBytes
             FROM tree
             JOIN files ON files.folderId = tree.id
               AND (tree.rootTrashed = 1 OR files.trashedAt IS NULL)
            GROUP BY files.chatId"""
    )
    suspend fun propertiesTreeDrives(rootIds: List<String>): List<PropertiesDriveRow>

    @Query(
        """WITH RECURSIVE tree(rootId, id, rootTrashed) AS (
               SELECT id, id, (trashedAt IS NOT NULL) FROM folders
                WHERE id IN (:rootIds)
               UNION
               SELECT tree.rootId, child.id, tree.rootTrashed
                 FROM folders AS child
                 JOIN tree ON child.parentId = tree.id
                           OR child.preTrashParentId = tree.id
                WHERE tree.rootTrashed = 1 OR child.trashedAt IS NULL
           )
           SELECT files.id AS id, substr(files.name, 1, 512) AS name,
                  files.sizeBytes AS sizeBytes, files.category AS category,
                  files.folderId AS folderId, files.chatId AS chatId
             FROM tree
             JOIN files ON files.folderId = tree.id
               AND (tree.rootTrashed = 1 OR files.trashedAt IS NULL)
            ORDER BY files.sizeBytes DESC, files.name COLLATE NOCASE ASC
            LIMIT :limit"""
    )
    suspend fun propertiesTreeTopFiles(
        rootIds: List<String>,
        limit: Int
    ): List<PropertiesTopFileRow>
}
