package com.drdisagree.teledrive.data.local

import androidx.room.RoomRawQuery
import com.drdisagree.teledrive.data.local.FileQueryBuilder.build
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection

/** Raw queries, because Room's compile-time queries cannot express every sort option. */
object FileQueryBuilder {

    private fun coveringColumn(spec: FileQuerySpec): String? = when {
        spec.favoritesOnly -> "isFavorite"
        spec.availableOfflineOnly -> "isAvailableOffline"
        spec.archivedOnly -> "isArchived"
        spec.hiddenOnly -> "isHidden"
        else -> null
    }

    private fun folderTree(name: String, column: String): String =
        "$name(id) AS (" +
                "SELECT id FROM folders WHERE $column = 1 " +
                "UNION " +
                "SELECT folders.id FROM folders " +
                "JOIN $name ON folders.parentId = $name.id)"

    private fun notUnder(name: String): String =
        " AND (folderId IS NULL OR folderId NOT IN (SELECT id FROM $name))"

    /**
     * vc253: list rows must never carry heavy/unbounded text columns.
     * Android reads query results through a ~2 MB CursorWindow; one row
     * with a multi-MB manifestExtra/remoteBase/name (or thousands of
     * ordinary rows plus a few fat ones) made the Drive 2 root list
     * (4,774 rows) crash with "Couldn't read row 712, col 0 from
     * CursorWindow" on the refresh after a trash. List/paging observation
     * therefore projects manifestExtra/remoteBase away entirely (no list
     * surface reads them; full rows load by id) and caps every other
     * unbounded text column. Caps are far above any real value, so
     * display and actions are unchanged for genuine data.
     */
    const val LIST_PROJECTION: String =
        "id, folderId, substr(name, 1, 2048) AS name, sizeBytes, " +
            "substr(mimeType, 1, 256) AS mimeType, category, " +
            "substr(localPath, 1, 4096) AS localPath, " +
            "substr(contentHash, 1, 512) AS contentHash, chatId, messageId, " +
            "substr(remoteFileId, 1, 4096) AS remoteFileId, " +
            "substr(remoteUniqueId, 1, 4096) AS remoteUniqueId, backupState, " +
            "isHidden, isArchived, isFavorite, isAvailableOffline, isEncrypted, " +
            "width, height, durationMs, trashedAt, preTrashFolderId, " +
            "pendingPublish, partCount, substr(iconFileId, 1, 4096) AS iconFileId, " +
            "createdAt, modifiedAt, addedAt, NULL AS manifestExtra, " +
            "NULL AS remoteBase, publishAttempts, " +
            "substr(lastPublishError, 1, 512) AS lastPublishError, publishParked"

    fun build(spec: FileQuerySpec): RoomRawQuery = query(LIST_PROJECTION, spec)

    fun buildIds(spec: FileQuerySpec): RoomRawQuery = query("id", spec)

    private fun query(projection: String, spec: FileQuerySpec): RoomRawQuery {
        val where = StringBuilder("trashedAt IS NULL")
        val args = mutableListOf<Any>()
        val trees = mutableListOf<String>()
        var subtreeRootId: String? = null

        val chatId = spec.chatId
        if (chatId != null) {
            where.append(" AND chatId = ?")
            args.add(chatId)
        }

        val folderId = spec.folderId
        if (spec.filterByFolder && spec.folderSubtree && folderId != null) {
            // vc235 item 17: the kind filter gathers the whole subtree.
            trees += "subtree_folders(id) AS (" +
                    "SELECT id FROM folders WHERE id = ? " +
                    "UNION " +
                    "SELECT folders.id FROM folders " +
                    "JOIN subtree_folders ON folders.parentId = subtree_folders.id)"
            // CTE arguments bind before WHERE arguments in SQLite, so this
            // arg must be inserted at the head once all trees are known;
            // remember it and prepend below.
            subtreeRootId = folderId
            where.append(" AND folderId IN (SELECT id FROM subtree_folders)")
        } else if (spec.filterByFolder && !spec.folderSubtree) {
            if (folderId == null) {
                where.append(" AND folderId IS NULL")
            } else {
                where.append(" AND folderId = ?")
                args.add(folderId)
            }
        }
        // filterByFolder + subtree + null folder = the whole library: no
        // folder clause at all.
        if (spec.categories.isNotEmpty()) {
            where.append(" AND category IN (${spec.categories.joinToString(",") { "?" }})")
            args.addAll(spec.categories.map { it.name })
        }
        spec.nameQuery?.takeIf { it.isNotBlank() }?.let {
            where.append(" AND name LIKE ? ESCAPE '\\'")
            args.add("%${escapeLike(it)}%")
        }
        spec.extension?.takeIf { it.isNotBlank() }?.let {
            where.append(" AND name LIKE ? ESCAPE '\\'")
            args.add("%.${escapeLike(it)}")
        }
        val anyExtensions = spec.extensions.filter { it.isNotBlank() }
        if (anyExtensions.isNotEmpty()) {
            where.append(
                " AND (" + anyExtensions.joinToString(" OR ") {
                    "name LIKE ? ESCAPE '\\'"
                } + ")"
            )
            anyExtensions.forEach { args.add("%.${escapeLike(it)}") }
        }
        spec.excludeExtensions.filter { it.isNotBlank() }.forEach {
            where.append(" AND name NOT LIKE ? ESCAPE '\\'")
            args.add("%.${escapeLike(it)}")
        }
        spec.minSizeBytes?.let {
            where.append(" AND sizeBytes >= ?")
            args.add(it)
        }
        spec.maxSizeBytes?.let {
            where.append(" AND sizeBytes <= ?")
            args.add(it)
        }
        spec.modifiedAfter?.let {
            where.append(" AND modifiedAt >= ?")
            args.add(it)
        }
        spec.modifiedBefore?.let {
            where.append(" AND modifiedAt <= ?")
            args.add(it)
        }
        if (spec.backedUpOnly) where.append(" AND backupState = 'BACKED_UP'")
        if (spec.notBackedUpOnly) where.append(" AND backupState != 'BACKED_UP'")
        if (spec.favoritesOnly) where.append(" AND isFavorite = 1")
        if (spec.availableOfflineOnly) where.append(" AND isAvailableOffline = 1")
        if (spec.missingThumbnailOnly) {
            // "No thumbnail" separation: a file counts as having a thumbnail only when a
            // generated/cached row exists in the thumbnails table. This covers both
            // never-generated and generation-failed items — the model does not record a
            // durable distinction between those two for files whose jobs expired.
            where.append(" AND id NOT IN (SELECT fileId FROM thumbnails)")
        }
        if (spec.withThumbnailOnly) {
            // "With thumbnail" separation: the exact inverse of the filter above — a
            // generated/cached row exists in the thumbnails table for the file.
            where.append(" AND id IN (SELECT fileId FROM thumbnails)")
        }
        if (spec.hiddenOnly) where.append(" AND isHidden = 1")
        if (spec.archivedOnly) where.append(" AND isArchived = 1")
        coveringColumn(spec)?.let { column ->
            trees += folderTree("covering_folders", column)
            where.append(notUnder("covering_folders"))
        }
        if (!spec.showHidden) {
            where.append(" AND isHidden = 0")
            trees += folderTree("hidden_folders", "isHidden")
            where.append(notUnder("hidden_folders"))
        }
        if (!spec.showArchived) {
            where.append(" AND isArchived = 0")
            trees += folderTree("archived_folders", "isArchived")
            where.append(notUnder("archived_folders"))
        }

        val orderColumn = when (spec.sortField) {
            FileSortField.NAME -> "name COLLATE NOCASE"
            FileSortField.SIZE -> "sizeBytes"
            FileSortField.DATE_MODIFIED -> "modifiedAt"
            FileSortField.DATE_ADDED -> "addedAt"
            FileSortField.TYPE -> "mimeType"
            FileSortField.BACKUP_STATUS -> "backupState"
            FileSortField.DURATION -> "durationMs"
        }
        val direction = when (spec.sortDirection) {
            SortDirection.ASCENDING -> "ASC"
            SortDirection.DESCENDING -> "DESC"
        }

        subtreeRootId?.let { args.add(0, it) }
        val prefix = if (trees.isEmpty()) "" else "WITH RECURSIVE ${trees.joinToString(", ")} "
        val sql = prefix + "SELECT $projection FROM files WHERE $where " +
                "ORDER BY $orderColumn $direction, id ASC"
        return RoomRawQuery(sql) { statement ->
            args.forEachIndexed { index, value ->
                when (value) {
                    is String -> statement.bindText(index + 1, value)
                    is Long -> statement.bindLong(index + 1, value)
                    is Int -> statement.bindLong(index + 1, value.toLong())
                    else -> error("Unsupported query argument: $value")
                }
            }
        }
    }

    private fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
