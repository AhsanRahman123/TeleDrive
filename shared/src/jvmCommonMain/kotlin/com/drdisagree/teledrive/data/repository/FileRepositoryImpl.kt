package com.drdisagree.teledrive.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.FileNameUtils
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.Markdown
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaClassification
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.ForwardedMessage
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramDocumentCopyRequest
import com.drdisagree.teledrive.core.transfer.FileParts
import com.drdisagree.teledrive.data.local.FileQueryBuilder
import com.drdisagree.teledrive.data.local.OffsetRefreshPagingSource
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.mapper.toDomain
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FolderCopyResult
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.LinkMetadata
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.sortedFolders
import com.drdisagree.teledrive.domain.model.ChannelKindUsage
import com.drdisagree.teledrive.domain.model.StorageSlice
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.usecase.FolderCycleCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import java.io.File
import java.net.URI
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class FileRepositoryImpl(
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val filePartDao: FilePartDao,
    private val publishScheduler: PublishScheduler,
    private val localCopyDeleter: LocalCopyDeleter,
    private val telegramClient: TelegramClient,
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel,
    private val noteStore: NoteStore,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val settingsRepository: SettingsRepository,
    private val fileImporter: FileImporter,
    private val storagePaths: AppStoragePaths,
    private val mediaMetadataExtractor: MediaMetadataExtractor,
    private val backupDrives: com.drdisagree.teledrive.domain.repository.BackupDriveRepository? = null,
    private val storageChannelDao: StorageChannelDao? = null,
    // vc262: only for the invalidation tracker that drives the shared
    // folder-decoration refresh. Nullable so direct constructions in
    // tests keep working; without it decoration refreshes on folder
    // table changes only.
    private val database: com.drdisagree.teledrive.data.local.database.TeleDriveDatabase? = null
) : FileRepository {

    /**
     * Copy operations run here, not in the caller's scope. A copy is launched from a
     * folder screen's own lifetime, and in the per-folder navigation leaving the folder
     * destroys that screen and cancels everything it started — a 57-file copy died
     * mid-flight that way, leaving its forwarded messages behind as label-less orphans.
     * This repository is a singleton, so its scope outlives every screen: the work runs
     * to completion no matter where the user navigates, and a caller that goes away
     * simply never hears the result. The forward pass additionally cleans up after
     * itself under [NonCancellable], so even a cancellation that somehow lands here
     * cannot strand a forwarded message.
     */
    private val operationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private suspend fun <T> runCopyOperation(block: suspend () -> T): T =
        operationScope.async { block() }.await()

    override suspend fun resolveImportFolder(relativePath: String, parentId: String?): String? =
        if (relativePath.isBlank()) {
            parentId
        } else {
            folderPathResolver.resolveOrCreate(relativePath, startParentId = parentId)
        }

    override suspend fun sweepImportOrphans() {
        fileDao.reclaimableLocalCopies()
            .filter { fileImporter.isStaged(it.localPath) }
            .forEach { ref ->
                File(ref.localPath).delete()
                fileDao.setLocalPath(ref.id, null)
            }
        fileImporter.sweepOrphans(fileDao.allLocalPaths().toSet())
    }

    override fun pagedFiles(spec: FileQuerySpec): Flow<PagingData<DriveFile>> =
        activeChannel.observe().flatMapLatest { chatId ->
            Pager(
                config = PagingConfig(
                    // vc273 (point 16): a fast fling through
                    // thousands of files outran 60/120 paging —
                    // blank page mid-scroll, rows popping in
                    // late. A wider window keeps loaded rows
                    // ahead of the finger; rows are light and
                    // thumbnails decode off the scroll path.
                    pageSize = 120,
                    prefetchDistance = 360,
                    enablePlaceholders = false
                ),
                pagingSourceFactory = {
                    // vc189 Note 44: a thumbnail-filtered spec reads the thumbnails
                    // table, so its paging source must observe that table or the
                    // listing never learns a thumbnail was generated/cleared.
                    val query = FileQueryBuilder.build(spec.copy(chatId = chatId))
                    OffsetRefreshPagingSource(
                        if (spec.readsThumbnails()) {
                            fileDao.pagingSourceWithThumbnails(query)
                        } else {
                            fileDao.pagingSource(query)
                        }
                    )
                }
            ).flow.map { paging -> paging.map { it.toDomain() } }
        }

    override fun observeFiles(spec: FileQuerySpec): Flow<List<DriveFile>> =
        activeChannel.observe().flatMapLatest { chatId ->
            // vc189 Note 44: same thumbnail-table observation rule as pagedFiles.
            // vc245: allDrives specs (Copies) span every drive.
            val query = FileQueryBuilder.build(
                if (spec.allDrives) spec.copy(chatId = null) else spec.copy(chatId = chatId)
            )
            val source = if (spec.readsThumbnails()) {
                fileDao.observeListWithThumbnails(query)
            } else {
                fileDao.observeList(query)
            }
            source
                .distinctUntilChanged()
                .map { list -> list.map { it.toDomain() } }
        }

    override suspend fun fileIdsInTree(folderId: String): List<String> {
        val ids = mutableListOf<String>()
        var frontier = listOf(folderId)
        var guard = 0
        val chatId = activeChannel.id()
        while (frontier.isNotEmpty() && guard++ < MAX_FOLDER_DEPTH) {
            for (id in frontier) {
                ids += fileDao.filesInFolder(id, chatId).map { it.id }
            }
            frontier = frontier.flatMap { parent ->
                folderDao.childrenOf(parent, chatId).map { it.id }
            }
        }
        return ids
    }

    override suspend fun fileIds(spec: FileQuerySpec): List<String> =
        fileDao.idList(FileQueryBuilder.buildIds(spec.copy(chatId = activeChannel.id())))

    override fun observeFile(id: String): Flow<DriveFile?> =
        fileDao.observeById(id).map { it?.toDomain() }.distinctUntilChanged()

    override suspend fun getFile(id: String): DriveFile? = fileDao.byId(id)?.toDomain()

    override suspend fun getFiles(ids: List<String>): List<DriveFile> =
        fileDao.byIds(ids).map { it.toDomain() }

    override fun observeRecent(limit: Int): Flow<List<DriveFile>> =
        activeChannel.observe().flatMapLatest { chatId ->
            fileDao.observeRecent(limit, chatId)
                .distinctUntilChanged()
                .map { list -> list.map { it.toDomain() } }
        }

    override fun observeAlbums(
        showHidden: Boolean,
        showArchived: Boolean
    ): Flow<List<MediaAlbum>> = observeAlbums(
        showHidden,
        showArchived,
        listOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO)
    )

    override fun observeAlbums(
        showHidden: Boolean,
        showArchived: Boolean,
        categories: List<FileCategory>
    ): Flow<List<MediaAlbum>> =
        activeChannel.observe().flatMapLatest { chatId ->
            fileDao.observeAlbumsScoped(
                showHidden,
                showArchived,
                chatId,
                categories.map { it.name }
            )
                .distinctUntilChanged()
                .map { list -> list.map { it.toDomain() } }
        }


    /**
     * vc262: recursive folder totals (counts, total size, download
     * state, uploading) as ONE shared, debounced decoration flow per
     * chat. Folder listings paint from direct rows first and merge
     * this in when it lands; nothing gates first paint on it.
     *
     * Refresh is driven by table invalidation (files / folders /
     * transfers) with a 400 ms debounce after the first compute, so a
     * sync write burst coalesces into one aggregate pass instead of
     * four whole-drive recursive CTEs per screen per write. The pass
     * itself is three indexed aggregate scans plus an in-memory tree
     * accumulation (see FolderDecoration.kt), run on Default so the
     * Room query executor stays free for the rows queries.
     */
    private val decorationFlows =
        HashMap<Long?, StateFlow<Map<String, FolderDecoration>>>()

    @OptIn(FlowPreview::class)
    private fun folderDecoration(
        chatId: Long?
    ): StateFlow<Map<String, FolderDecoration>> =
        synchronized(decorationFlows) {
            decorationFlows.getOrPut(chatId) {
                val firstCompute = AtomicBoolean(true)
                decorationInvalidations()
                    .debounce {
                        // First totals land as soon as they compute;
                        // only write bursts are coalesced.
                        if (firstCompute.getAndSet(false)) 0.milliseconds
                        else DECORATION_DEBOUNCE_MS.milliseconds
                    }
                    .scan(emptyMap<String, FolderDecoration>()) { previous, _ ->
                        runCatching {
                            withContext(Dispatchers.Default) {
                                computeFolderDecoration(
                                    folderDao.decorationFolders(chatId),
                                    folderDao.decorationFileAggregates(chatId),
                                    folderDao.decorationUploadingAggregates(chatId)
                                )
                            }
                        }.getOrElse { error ->
                            if (error is CancellationException) throw error
                            SafeLog.w(
                                "FileRepository",
                                "Folder decoration failed; keeping previous totals",
                                error
                            )
                            previous
                        }
                    }
                    .stateIn(
                        operationScope,
                        SharingStarted.WhileSubscribed(DECORATION_KEEP_MS),
                        emptyMap()
                    )
            }
        }

    /**
     * Emits once immediately, then on every files/folders/transfers
     * invalidation. Without a database handle (direct test
     * constructions) it falls back to folder-table changes.
     */
    private fun decorationInvalidations(): Flow<Unit> {
        val db = database
        if (db == null) {
            return folderDao.observeAll().map { }.onStart { emit(Unit) }
        }
        return db.invalidationTracker
            .createFlow("files", "folders", "transfers", emitInitialState = true)
            .map { }
    }

    /** Merge landed decoration into direct rows; rows keep direct counts until then. */
    private fun List<com.drdisagree.teledrive.data.local.dao.FolderWithCount>
        .withDecoration(
            decoration: Map<String, FolderDecoration>,
            showHidden: Boolean,
            showArchived: Boolean
        ): List<DriveFolder> = map { row ->
        val totals = decoration[row.folder.id]
        if (totals == null) {
            row.toDomain()
        } else {
            row.toDomain().copy(
                fileCount = totals.fileCount(showHidden, showArchived),
                folderCount = totals.folderCount(showHidden, showArchived),
                totalSizeBytes = totals.totalSizeBytes,
                downloadState = totals.downloadState,
                uploadingCount = totals.uploadingCount
            )
        }
    }

    /** Favorites keep their old count semantics (see FolderDecoration). */
    private fun List<com.drdisagree.teledrive.data.local.dao.FolderWithCount>
        .withFavoriteDecoration(
            decoration: Map<String, FolderDecoration>
        ): List<DriveFolder> = map { row ->
        val totals = decoration[row.folder.id]
        if (totals == null) {
            row.toDomain()
        } else {
            row.toDomain().copy(
                fileCount = totals.favoriteFileCount,
                folderCount = totals.favoriteFolderCount,
                totalSizeBytes = totals.totalSizeBytes,
                downloadState = totals.downloadState,
                uploadingCount = totals.uploadingCount
            )
        }
    }

    override fun observeFolders(
        parentId: String?,
        showHidden: Boolean,
        showArchived: Boolean,
        sortField: FileSortField,
        sortDirection: SortDirection
    ): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            // vc262: rows (direct counts) paint first; recursive
            // totals merge in from the shared decoration flow, whose
            // StateFlow always has a value, so it never gates rows.
            combine(
                folderDao.observeChildrenRowsScoped(parentId, chatId, showHidden, showArchived),
                folderDecoration(chatId)
            ) { list, decoration ->
                list.withDecoration(decoration, showHidden, showArchived)
            }
                .distinctUntilChanged()
                .map { list -> list.sortedFolders(sortField, sortDirection) }
        }

    override fun searchFolders(
        nameQuery: String,
        showHidden: Boolean,
        showArchived: Boolean,
        allDrives: Boolean,
        sortField: FileSortField,
        sortDirection: SortDirection
    ): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            combine(
                folderDao.observeMatchingRowsScoped(
                    pattern = "%${escapeLike(nameQuery)}%",
                    chatId = chatId,
                    allDrives = allDrives,
                    showHidden = showHidden,
                    showArchived = showArchived,
                    limit = FOLDER_SEARCH_LIMIT
                ),
                folderDecoration(chatId)
            ) { list, decoration ->
                list.withDecoration(decoration, showHidden, showArchived)
            }
                .distinctUntilChanged()
                .map { list -> list.sortedFolders(sortField, sortDirection) }
        }

    override fun observeStorageByCategory(): Flow<List<StorageSlice>> =
        activeChannel.observe().flatMapLatest { chatId ->
            fileDao.observeUsageByCategory(chatId)
                .distinctUntilChanged()
                .map { rows -> rows.map { StorageSlice(it.category, it.fileCount, it.totalBytes) } }
        }

    override fun observeStorageByChannelAndKind(): Flow<List<ChannelKindUsage>> =
        fileDao.observeUsageByChannelAndCategory()
            .distinctUntilChanged()
            .map { rows ->
                rows.map {
                    ChannelKindUsage(
                        chatId = it.chatId,
                        category = it.category,
                        fileCount = it.fileCount,
                        totalBytes = it.totalBytes,
                        trashedCount = it.trashedCount,
                        trashedBytes = it.trashedBytes
                    )
                }
            }

    override fun observeFolder(id: String): Flow<DriveFolder?> =
        folderDao.observeById(id).map { it?.toDomain() }

    override fun observeAllFolders(): Flow<List<DriveFolder>> =
        folderDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getFolder(id: String): DriveFolder? = folderDao.byId(id)?.toDomain()

    override fun observeFavoriteFolders(): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            combine(
                folderDao.observeFavoriteRows(chatId),
                folderDecoration(chatId)
            ) { list, decoration ->
                list.withFavoriteDecoration(decoration)
            }.distinctUntilChanged()
        }

    override fun observeAvailableOfflineFolders(): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            combine(
                folderDao.observeAvailableOfflineRows(chatId),
                folderDecoration(chatId)
            ) { list, decoration ->
                list.withDecoration(decoration, showHidden = false, showArchived = false)
            }.distinctUntilChanged()
        }

    override fun observeAvailableOfflineMissingIds(): Flow<List<String>> =
        activeChannel.observe().flatMapLatest { chatId ->
            fileDao.observeAvailableOfflineMissingIds(chatId)
        }

    override fun observeArchivedFolders(): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            combine(
                folderDao.observeArchivedRows(chatId),
                folderDecoration(chatId)
            ) { list, decoration ->
                // vc262: recursive totals like Files (the old direct
                // counts understated nested archived folders).
                list.withDecoration(decoration, showHidden = false, showArchived = true)
            }.distinctUntilChanged()
        }

    override fun observeHiddenFolders(): Flow<List<DriveFolder>> =
        activeChannel.observe().flatMapLatest { chatId ->
            combine(
                folderDao.observeHiddenRows(chatId),
                folderDecoration(chatId)
            ) { list, decoration ->
                list.withDecoration(decoration, showHidden = true, showArchived = false)
            }.distinctUntilChanged()
        }

    override suspend fun createFolder(parentId: String?, name: String): AppResult<DriveFolder> {
        val sanitized = FileNameUtils.sanitize(name)
        val siblings = folderDao.namesIn(parentId, activeChannel.id())
        if (siblings.any { it.equals(sanitized, ignoreCase = true) }) {
            return AppResult.Failure(AppError.FolderNameTaken)
        }
        val now = System.currentTimeMillis()
        val folder = FolderEntity(
            id = UUID.randomUUID().toString(),
            chatId = activeChannel.id(),
            parentId = parentId,
            name = sanitized,
            createdAt = now,
            modifiedAt = now,
            changedAt = now
        )
        folderDao.upsert(folder)
        markFolderStateDirty()
        return AppResult.Success(folder.toDomain())
    }

    override suspend fun renameFile(id: String, newName: String): AppResult<Unit> {
        val file = fileDao.byId(id) ?: return AppResult.Failure(AppError.NotFound)
        val sanitized = FileNameUtils.sanitize(newName)
        val siblingNames = fileDao.namesInFolderExcluding(file.folderId, id)
        val unique = FileNameUtils.uniqueName(sanitized) { candidate ->
            siblingNames.any { it.equals(candidate, ignoreCase = true) }
        }
        if (unique == file.name) return AppResult.Success(Unit)
        val now = System.currentTimeMillis()
        fileDao.renameAndMarkPendingPublish(id, unique, now)

        file.localPath?.let { path ->
            val localFile = File(path)
            if (localFile.exists()) {
                val renamed = File(localFile.parentFile, unique)
                if (localFile.renameTo(renamed)) {
                    fileDao.setLocalPath(id, renamed.absolutePath)
                }
            }
        }
        publishScheduler.kick()
        return AppResult.Success(Unit)
    }

    override suspend fun renameFolder(id: String, newName: String): AppResult<Unit> {
        val folder = folderDao.byId(id) ?: return AppResult.Failure(AppError.NotFound)
        val sanitized = FileNameUtils.sanitize(newName)
        if (sanitized == folder.name) return AppResult.Success(Unit)
        val siblings = folderDao.namesInExcluding(
            folder.parentId,
            activeChannel.id(),
            id
        )
        if (siblings.any { it.equals(sanitized, ignoreCase = true) }) {
            return AppResult.Failure(AppError.FolderNameTaken)
        }
        folderDao.rename(id, sanitized, System.currentTimeMillis())
        // vc253: folder record + folders index only. Descendant files
        // reference the folder by id (caption "fid"); the caption "p"
        // path is a legacy fallback, not authoritative, and sync
        // resolves fid first. Marking every descendant pendingPublish
        // rewrote thousands of captions for one rename (2026-12-21:
        // 4,583 edits). The folders.json push carries the tree.
        markFolderStateDirty()
        return AppResult.Success(Unit)
    }

    override suspend fun moveFiles(ids: List<String>, targetFolderId: String?): AppResult<Unit> {
        if (targetFolderId != null && folderDao.byId(targetFolderId) == null) {
            return AppResult.Failure(AppError.NotFound)
        }
        if (ids.isEmpty()) return AppResult.Success(Unit)
        fileDao.moveAndMarkPendingPublish(ids, targetFolderId, System.currentTimeMillis())
        publishScheduler.kick()
        return AppResult.Success(Unit)
    }

    override suspend fun copyFiles(
        ids: List<String>,
        targetFolderId: String?
    ): AppResult<Int> = runCopyOperation { copyFilesNow(ids, targetFolderId) }

    private suspend fun copyFilesNow(
        ids: List<String>,
        targetFolderId: String?
    ): AppResult<Int> {
        if (ids.isEmpty()) return AppResult.Success(0)
        if (targetFolderId != null && folderDao.byId(targetFolderId) == null) {
            return AppResult.Failure(AppError.NotFound)
        }
        SafeLog.d(
            TAG,
            "Copy started: ${ids.size} files into folder ${targetFolderId ?: "root"}"
        )

        val existingNames = fileDao.namesInFolder(targetFolderId).toMutableList()
        val localCopies = mutableListOf<FileEntity>()
        val remoteCopies = mutableListOf<PendingRemoteCopy>()
        // vc240 item 10: a local-only copy whose bytes could not be
        // duplicated is a FAILURE, never a recorded ghost with the
        // original size and no file behind it.
        var localCopyError: AppError? = null

        // Prepare records once, preserving the user's selection order and unique names.
        // A remote-backed source already has a durable Telegram copy; duplicating its local
        // cache is unnecessary and can block the UI on large files.
        for (source in fileDao.byIds(ids)) {
            val name = FileNameUtils.uniqueName(source.name) { candidate ->
                existingNames.any { it.equals(candidate, ignoreCase = true) }
            }
            existingNames += name

            val remoteFileId = source.remoteFileId
            val sourceChatId = source.chatId
            val isRemoteBacked = remoteFileId != null && sourceChatId != null
            val localPath = if (isRemoteBacked) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    duplicateLocalCopy(source.localPath, name)
                }
            }
            if (!isRemoteBacked && localPath == null) {
                localCopyError = AppError.NoLocalCopy
                SafeLog.w(TAG, "Copy: local bytes for '${source.name}' unavailable; not recorded")
                continue
            }

            val now = System.currentTimeMillis()
            val copy = source.copy(
                id = UUID.randomUUID().toString(),
                folderId = targetFolderId,
                name = name,
                chatId = null,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState = BackupState.NONE,
                localPath = localPath,
                // A server-side copy does not clone the local cache. Don't carry the source's
                // offline pin over to a new record that has no local bytes yet.
                isAvailableOffline = if (isRemoteBacked) false else source.isAvailableOffline,
                trashedAt = null,
                preTrashFolderId = null,
                // A copy is a new file: it must not inherit the source's published
                // baseline (which describes the source's name/folder) or its dirty
                // flag. A remote copy's caption is written with the copy's own state
                // at creation; a local copy gets its baseline when its upload lands.
                pendingPublish = false,
                remoteBase = null,
                addedAt = now,
                modifiedAt = now
            )

            if (isRemoteBacked) {
                remoteCopies += PendingRemoteCopy(
                    copy = copy,
                    remoteFileId = remoteFileId!!,
                    sourceChatId = sourceChatId!!,
                    sourceMessageId = source.messageId,
                    sourceParts = filePartDao.partsOf(source.id)
                )
            } else {
                localCopies += copy
            }
        }

        // Local-only copies require no Telegram round trip. Persist them together.
        if (localCopies.isNotEmpty()) {
            fileDao.upsertAll(localCopies)
            SafeLog.d(TAG, "Copy: ${localCopies.size} local copies recorded")
        }
        var copied = localCopies.size
        var lastError: AppError? = localCopyError

        // Batch by source chat because a forward cannot mix channels. A copy whose source
        // messages are all known is forwarded inside the chat and relabelled with its own
        // manifest; a copy whose source messages are not all known keeps the one-by-one
        // server-side send.
        for ((chatId, chatCopies) in remoteCopies.groupBy { it.sourceChatId }) {
            val forwardable = mutableListOf<Pair<PendingRemoteCopy, List<Long>>>()
            for (candidate in chatCopies) {
                val messageIds = candidate.forwardMessageIds()
                if (messageIds != null) {
                    forwardable += candidate to messageIds
                } else {
                    when (val result = copyRemote(candidate.copy, candidate.remoteFileId, chatId)) {
                        is AppResult.Success -> {
                            fileDao.upsert(result.value)
                            runCatching { backupDrives?.enqueueForFile(result.value.id) }
                            copied++
                        }
                        is AppResult.Failure -> {
                            lastError = result.error
                            SafeLog.d(
                                TAG,
                                "Copy: '${candidate.copy.name}' failed on the send path: ${result.error}"
                            )
                        }
                    }
                }
            }
            if (forwardable.isNotEmpty()) {
                val (forwardedCount, forwardError) = forwardRemoteCopies(chatId, forwardable)
                copied += forwardedCount
                if (lastError == null) lastError = forwardError
            }
        }

        SafeLog.d(TAG, "Copy finished: $copied of ${ids.size} files copied")
        return if (copied == 0 && lastError != null) {
            AppResult.Failure(lastError)
        } else {
            AppResult.Success(copied)
        }
    }

    override suspend fun copyFolder(
        id: String,
        targetParentId: String?
    ): AppResult<FolderCopyResult> = runCopyOperation { copyFolderNow(id, targetParentId) }

    private suspend fun copyFolderNow(
        id: String,
        targetParentId: String?
    ): AppResult<FolderCopyResult> {
        val channelId = activeChannel.id()
        val root = folderDao.byId(id) ?: return AppResult.Failure(AppError.NotFound)
        if (root.trashedAt != null || (root.chatId != null && root.chatId != channelId)) {
            return AppResult.Failure(AppError.NotFound)
        }

        val targetParent = targetParentId?.let { folderDao.byId(it) }
        if (
            targetParentId != null &&
            (targetParent == null || targetParent.trashedAt != null ||
                (targetParent.chatId != null && targetParent.chatId != channelId))
        ) {
            return AppResult.Failure(AppError.NotFound)
        }
        if (FolderCycleCheck.createsCycle(id, targetParentId, ancestorsOf(targetParentId))) {
            return AppResult.Failure(AppError.FolderInsideItself)
        }

        // Read and validate the whole source tree before creating anything. This preserves empty
        // folders and avoids leaving a half-created tree if a cycle or excessive depth is found.
        val sourceFolders = mutableListOf<Pair<FolderEntity, Int>>()
        val pending = mutableListOf(root to 0)
        val visited = mutableSetOf<String>()
        var cursor = 0
        while (cursor < pending.size) {
            val (folder, depth) = pending[cursor++]
            if (!visited.add(folder.id)) {
                return AppResult.Failure(AppError.FolderInsideItself)
            }
            if (depth > MAX_FOLDER_DEPTH) {
                return AppResult.Failure(
                    AppError.UnsupportedOperation("Folder nesting exceeds the supported copy depth")
                )
            }
            sourceFolders += folder to depth
            val children = folderDao.childrenOf(folder.id, folder.chatId)
            if (children.isNotEmpty() && depth >= MAX_FOLDER_DEPTH) {
                return AppResult.Failure(
                    AppError.UnsupportedOperation("Folder nesting exceeds the supported copy depth")
                )
            }
            children.forEach { child -> pending += child to depth + 1 }
        }

        val copiedFolderIds = mutableMapOf<String, String>()
        val copiedFolders = mutableListOf<Pair<FolderEntity, String>>()
        for ((source, _) in sourceFolders) {
            val destinationParentId = if (source.id == id) {
                targetParentId
            } else {
                copiedFolderIds[source.parentId ?: return AppResult.Failure(AppError.NotFound)]
                    ?: return AppResult.Failure(AppError.NotFound)
            }
            val existingNames = folderDao.namesIn(destinationParentId, channelId)
            val copiedName = FileNameUtils.uniqueName(source.name) { candidate ->
                existingNames.any { it.equals(candidate, ignoreCase = true) }
            }
            val now = System.currentTimeMillis()
            val copy = source.copy(
                id = UUID.randomUUID().toString(),
                chatId = channelId,
                parentId = destinationParentId,
                name = copiedName,
                trashedAt = null,
                preTrashParentId = null,
                pendingPublish = true,
                modifiedAt = now,
                changedAt = now
            )
            folderDao.upsert(copy)
            copiedFolderIds[source.id] = copy.id
            copiedFolders += source to copy.id
        }

        var totalFiles = 0
        var copiedFiles = 0
        for ((source, destinationId) in copiedFolders) {
            val sourceFiles = fileDao.filesInFolder(source.id, channelId)
            totalFiles += sourceFiles.size
            if (sourceFiles.isEmpty()) continue
            when (val result = copyFiles(sourceFiles.map { it.id }, destinationId)) {
                is AppResult.Success -> copiedFiles += result.value
                is AppResult.Failure -> Unit
            }
        }

        // Publish the copied folder metadata and the file manifests with their new folder paths.
        markFolderStateDirty()
        copiedFolders.firstOrNull()?.second?.let { markFolderContentsDirty(it) }

        val copiedFolderCount = copiedFolders.size
        return AppResult.Success(
            FolderCopyResult(
                copiedItems = copiedFolderCount + copiedFiles,
                totalItems = copiedFolderCount + totalFiles
            )
        )
    }

    private data class PendingRemoteCopy(
        val copy: FileEntity,
        val remoteFileId: String,
        val sourceChatId: Long,
        val sourceMessageId: Long?,
        val sourceParts: List<FilePartEntity>
    ) {

        /** Parts the channel copy consists of: the recorded count, or however many part rows exist. */
        val partTotal: Int get() = maxOf(copy.partCount, sourceParts.size)

        /**
         * The source message ids that recreate this file when forwarded, in part order, or
         * null when forwarding cannot recreate it (the message id is unknown, or a split
         * file's parts are not all accounted for in the source chat) and the send-based
         * copy must be used instead.
         */
        fun forwardMessageIds(): List<Long>? {
            if (partTotal <= 1) return sourceMessageId?.let { listOf(it) }
            if (sourceParts.size < partTotal) return null
            val ids = ArrayList<Long>(partTotal)
            for (index in 0 until partTotal) {
                val part = sourceParts.getOrNull(index) ?: return null
                if (part.partIndex != index || part.chatId != sourceChatId) return null
                ids += part.messageId ?: return null
            }
            return ids
        }
    }

    private data class ForwardSlot(
        val candidateIndex: Int,
        val messageId: Long
    )

    /**
     * Forwards every candidate's source messages inside [chatId], relabels each new message
     * with the copy's own manifest, and only then records the copy — with the baseline a
     * successful publish would have sealed, because the caption already carries exactly
     * this copy's state. A candidate whose messages do not all arrive, whose forwarded
     * messages never gain their file identity, or whose relabel fails, is deleted again —
     * by the raw forwarded message ids, whether or not they could ever be read back — and
     * counted as failed, so a copy attempt never leaves behind a message that still claims
     * to be the source file.
     *
     * The forwarded messages' final ids — resolved by the client, because the ids a
     * forward starts with are temporary ones Telegram retires as each send succeeds —
     * are registered in [InFlightForwardedCopies] the moment they land and stay
     * registered until the copy is recorded or the messages are deleted, so a sync
     * running alongside cannot adopt the still caption-less messages as stray root
     * files in between. Every exit path — including cancellation of the operation
     * itself — deletes whatever was forwarded but never recorded before the protection
     * is lifted, so an interrupted copy leaves zero orphan messages behind.
     */
    private suspend fun forwardRemoteCopies(
        chatId: Long,
        forwardable: List<Pair<PendingRemoteCopy, List<Long>>>
    ): Pair<Int, AppError?> {
        var copied = 0
        var lastError: AppError? = null
        SafeLog.d(TAG, "Copy: forwarding ${forwardable.size} files inside chat $chatId")

        val slots = forwardable.flatMapIndexed { candidateIndex, (_, messageIds) ->
            messageIds.map { ForwardSlot(candidateIndex, it) }
        }
        // TDLib forwards at most 100 messages per call and wants their ids strictly
        // increasing, so flatten everything and answer per message id. Only the new
        // message ids are collected here — final ids, resolved by the client, because
        // the ids a forward starts with are temporary ones Telegram retires as each
        // send succeeds. The answer's documents can lag behind the forwards (a
        // just-forwarded file may have no remote identity in it yet), and reading that
        // lag as "not arrived" once failed every copy in an operation. Identities are
        // re-read per candidate below, from the ids themselves.
        val forwardedIds = HashMap<Long, Long>()
        // Final id -> the temporary id the forward started under, when the two differ.
        // Cleanup-only: deletions target both forms, so a message is removed under
        // whichever id it currently lives under; nothing else ever keys on these.
        val temporaryIds = HashMap<Long, Long>()
        val registeredHere = mutableSetOf<Long>()
        // Landed ids that are neither recorded nor deleted yet. The finally block
        // deletes whatever is still in here — under NonCancellable, so the deletion
        // runs even when the operation itself was cancelled — before unregistering.
        val unresolvedIds = mutableSetOf<Long>()
        fun recordLanded(sourceIds: List<Long>, answers: List<ForwardedMessage?>) {
            val landed = mutableListOf<Long>()
            sourceIds.forEachIndexed { index, sourceId ->
                answers.getOrNull(index)?.let { forwarded ->
                    forwardedIds[sourceId] = forwarded.messageId
                    landed += forwarded.messageId
                    forwarded.temporaryMessageId
                        ?.takeIf { it != forwarded.messageId }
                        ?.let { temporaryId ->
                            temporaryIds[forwarded.messageId] = temporaryId
                            unresolvedIds += temporaryId
                        }
                }
            }
            if (landed.isNotEmpty()) {
                InFlightForwardedCopies.register(chatId, landed)
                registeredHere += landed
                unresolvedIds += landed
            }
        }
        // Every id a deletion should target for these messages: the final id each one
        // lives under, plus the temporary id it started under when the two differ.
        fun cleanupIds(ids: List<Long>): List<Long> =
            ids.flatMap { id -> listOfNotNull(id, temporaryIds[id]) }.distinct()
        try {
            for (chunk in slots.chunked(MAX_FORWARD_BATCH)) {
                val chunkIds = chunk.map { it.messageId }.distinct().sorted()
                var chunkError: TelegramException? = null
                val resolved = try {
                    telegramClient.forwardDocuments(chatId, chunkIds)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: TelegramException) {
                    chunkError = error
                    null
                }
                if (resolved != null) {
                    recordLanded(chunkIds, resolved)
                    continue
                }
                if (chunk.map { it.candidateIndex }.distinct().size == 1) {
                    if (lastError == null) lastError = chunkError?.toAppError()
                    continue
                }
                // One bad message can fail the whole call. Retry per candidate so a single
                // unforwardable file does not take the rest of the chunk down with it.
                for ((_, candidateSlots) in chunk.groupBy { it.candidateIndex }) {
                    val ids = candidateSlots.map { it.messageId }.distinct().sorted()
                    try {
                        recordLanded(ids, telegramClient.forwardDocuments(chatId, ids))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: TelegramException) {
                        if (lastError == null) lastError = error.toAppError()
                    }
                }
            }

            for ((candidate, messageIds) in forwardable) {
                val newIds = messageIds.map { forwardedIds[it] }
                if (newIds.any { it == null }) {
                    // The copy is incomplete: remove whatever did arrive — by its raw
                    // forwarded id, read back or not — so it cannot linger in the
                    // channel as an unlabelled orphan.
                    val arrivedIds = newIds.filterNotNull()
                    val arrivedCleanupIds = cleanupIds(arrivedIds)
                    deleteQuietly(chatId, arrivedCleanupIds)
                    unresolvedIds.removeAll(arrivedCleanupIds)
                    InFlightForwardedCopies.unregister(chatId, arrivedIds)
                    if (lastError == null) {
                        lastError = AppError.TelegramError(
                            500,
                            "Telegram could not forward every message"
                        )
                    }
                    SafeLog.d(
                        TAG,
                        "Copy: '${candidate.copy.name}' failed — the forward did not " +
                            "arrive; deleted ${arrivedIds.size} forwarded messages"
                    )
                    continue
                }
                val candidateIds = newIds.filterNotNull()
                val candidateCleanupIds = cleanupIds(candidateIds)

                // The settle re-read: a forwarded message that has not finished
                // sending yet, or whose file has no remote identity yet, is re-read
                // until it settles (bounded), never re-forwarded — forwarding again
                // would duplicate the message, and retry rounds doing exactly that
                // once multiplied the strays that sync then adopted.
                val forwarded = awaitForwardedDocuments(chatId, candidateIds)
                if (forwarded == null) {
                    deleteQuietly(chatId, candidateCleanupIds)
                    unresolvedIds.removeAll(candidateCleanupIds)
                    InFlightForwardedCopies.unregister(chatId, candidateIds)
                    if (lastError == null) {
                        lastError = AppError.TelegramError(
                            500,
                            "Telegram did not confirm the forwarded messages"
                        )
                    }
                    SafeLog.d(
                        TAG,
                        "Copy: '${candidate.copy.name}' failed — forwarded messages " +
                            "never gained an identity; deleted ${candidateIds.size}"
                    )
                    continue
                }

                var relabelError: TelegramException? = null
                val relabelled = try {
                    val manifests = copyPartManifests(candidate)
                    forwarded.forEachIndexed { index, document ->
                        telegramClient.editCaption(
                            chatId,
                            document.messageId,
                            manifestCodec.encode(manifests[index], candidate.copy.isEncrypted)
                        )
                    }
                    true
                } catch (error: CancellationException) {
                    throw error
                } catch (error: TelegramException) {
                    relabelError = error
                    if (lastError == null) lastError = error.toAppError()
                    false
                }
                if (!relabelled) {
                    // The safeguard: a forwarded message that could not be relabelled is
                    // deleted at once, inside the copy operation itself.
                    deleteQuietly(chatId, candidateCleanupIds)
                    unresolvedIds.removeAll(candidateCleanupIds)
                    InFlightForwardedCopies.unregister(chatId, candidateIds)
                    SafeLog.d(
                        TAG,
                        "Copy: '${candidate.copy.name}' failed — relabel failed " +
                            "(${relabelError?.code}: ${relabelError?.message}); " +
                            "deleted ${candidateIds.size} forwarded messages"
                    )
                    continue
                }

                val stored = withRemoteDocument(candidate.copy, forwarded.first()).copy(
                    partCount = if (candidate.partTotal > 1) {
                        candidate.partTotal
                    } else {
                        candidate.copy.partCount
                    },
                    pendingPublish = false,
                    remoteBase = FileBase.of(candidate.copy).toText()
                )
                fileDao.upsert(stored)
                runCatching { backupDrives?.enqueueForFile(stored.id) }
                if (candidate.partTotal > 1) {
                    forwarded.forEachIndexed { index, document ->
                        val sourcePart = candidate.sourceParts[index]
                        filePartDao.upsert(
                            FilePartEntity(
                                fileId = candidate.copy.id,
                                partIndex = index,
                                chatId = document.chatId,
                                messageId = document.messageId,
                                remoteFileId = document.remoteFileId,
                                remoteUniqueId = document.uniqueFileId,
                                plainOffset = sourcePart.plainOffset,
                                plainSize = sourcePart.plainSize,
                                storedSize = document.sizeBytes,
                                uploadedAt = document.dateSeconds.toLong() * 1000L,
                                plainHash = sourcePart.plainHash
                            )
                        )
                    }
                }
                unresolvedIds.removeAll(candidateCleanupIds)
                InFlightForwardedCopies.unregister(chatId, candidateIds)
                copied++
                SafeLog.d(
                    TAG,
                    "Copy: '${candidate.copy.name}' copied as forwarded messages $candidateIds"
                )
            }
        } finally {
            // The in-flight window closes with the operation. Any id still unresolved
            // here belongs to a message that was neither recorded nor deleted above —
            // the operation was cancelled or failed midway. Those messages are deleted
            // BEFORE their protection is lifted, under NonCancellable so the deletion
            // itself cannot be cancelled: an earlier version only unregistered them,
            // and sync adopted the ~53 label-less leftovers of each cancelled copy as
            // stray root files. The registry must never outlive the operation that
            // created it, but it must not outlive the messages either.
            if (unresolvedIds.isNotEmpty()) {
                val stranded = unresolvedIds.toList()
                withContext(NonCancellable) { deleteQuietly(chatId, stranded) }
                SafeLog.d(
                    TAG,
                    "Copy: deleted ${stranded.size} forwarded messages the operation " +
                        "left unprocessed"
                )
            }
            if (registeredHere.isNotEmpty()) {
                InFlightForwardedCopies.unregister(chatId, registeredHere)
            }
        }
        SafeLog.d(TAG, "Copy: forward pass copied $copied of ${forwardable.size} files")
        return copied to lastError
    }

    /**
     * Re-reads forwarded messages until each one is fully settled: its file carries
     * its remote identity AND the message itself has finished sending. The forward
     * answer itself can beat both, so an unsettled message is retried by re-reading
     * the same messages — never by forwarding again, which would create a second copy
     * of each message. Identity alone is not enough: a message still in its sending
     * state refuses the caption edit that relabels it, and every copy once failed on
     * exactly that. The ids are the forwards' FINAL ids — the client resolves the
     * temporary ids a send starts under before returning them — so the message being
     * re-read here is the message that will keep the label. Returns the documents in
     * the order of [messageIds], or null when the bounded wait runs out.
     */
    private suspend fun awaitForwardedDocuments(
        chatId: Long,
        messageIds: List<Long>
    ): List<RemoteDocument>? {
        val found = HashMap<Long, RemoteDocument>()
        val identitySeen = mutableSetOf<Long>()
        val settledSeen = mutableSetOf<Long>()
        var attempts = 0
        while (true) {
            for (messageId in messageIds) {
                if (messageId in found) continue
                telegramClient.getDocument(chatId, messageId)?.let { document ->
                    identitySeen += messageId
                    if (telegramClient.isMessageSettled(chatId, messageId)) {
                        settledSeen += messageId
                        found[messageId] = document
                    }
                }
            }
            if (found.size == messageIds.size) {
                logSettleOutcome(messageIds, identitySeen, settledSeen)
                return messageIds.map { found.getValue(it) }
            }
            if (++attempts > MAX_FORWARD_READ_ATTEMPTS) {
                logSettleOutcome(messageIds, identitySeen, settledSeen)
                return null
            }
            delay(FORWARD_READ_DELAY_MS)
        }
    }

    /**
     * One line per settle wait, naming each forwarded message's final id with what the
     * wait last observed for it: whether its file identity ever appeared, and whether
     * its sending state ever cleared. Two builds failed at this wait with neither fact
     * recorded, which kept the real mechanism at "strongly indicated" for days — this
     * line is what names the next refusal, if there is one.
     */
    private fun logSettleOutcome(
        messageIds: List<Long>,
        identitySeen: Set<Long>,
        settledSeen: Set<Long>
    ) {
        SafeLog.d(
            TAG,
            "Copy: settle wait concluded — " + messageIds.joinToString("; ") { messageId ->
                val identity = if (messageId in identitySeen) {
                    "identity found"
                } else {
                    "identity missing"
                }
                val sending = when {
                    messageId in settledSeen -> "sending state cleared"
                    messageId in identitySeen -> "still sending"
                    else -> "sending state not observed"
                }
                "$messageId: $identity, $sending"
            }
        )
    }

    /**
     * The copy's own manifests, one per channel message: a single manifest for a whole
     * file, or the per-part manifests a split upload writes. Part hashes are reused from
     * the source's parts because the forwarded content is identical.
     */
    private suspend fun copyPartManifests(
        candidate: PendingRemoteCopy
    ): List<RemoteFileManifest> {
        val base = copyManifest(candidate.copy)
        if (candidate.partTotal <= 1) return listOf(base)
        return (0 until candidate.partTotal).map { index ->
            base.copy(
                version = RemoteFileManifest.PART_VERSION,
                partCount = candidate.partTotal,
                partIndex = index,
                // vc282: recorded source slice wins over any
                // recomputed default part size.
                partOffset = candidate.sourceParts.getOrNull(index)
                    ?.plainOffset ?: FileParts.offsetOf(
                        index,
                        FileParts.partSizeFor(candidate.copy.sizeBytes)
                    ),
                partSize = candidate.sourceParts.getOrNull(index)
                    ?.plainSize ?: FileParts.sizeOf(
                        index, candidate.copy.sizeBytes,
                        FileParts.partSizeFor(candidate.copy.sizeBytes)
                    ),
                partHash = candidate.sourceParts.getOrNull(index)?.plainHash
            )
        }
    }

    /** Best-effort removal of forwarded messages a failed copy must not leave behind. */
    private suspend fun deleteQuietly(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        try {
            telegramClient.deleteMessages(chatId, messageIds)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A leftover here is a caption-less orphan, never a second message carrying
            // the source's manifest, so a failed cleanup cannot corrupt the library.
        }
    }

    private fun TelegramException.toAppError(): AppError =
        if (isRateLimit) AppError.RateLimited(retryAfterSeconds ?: 0)
        else AppError.TelegramError(code, message)

    /** The manifest every channel message of a copy carries, whichever way it was created. */
    private suspend fun copyManifest(copy: FileEntity): RemoteFileManifest =
        RemoteFileManifest(
            fileId = copy.id,
            name = copy.name,
            folderPath = folderPathResolver.pathOf(copy.folderId),
            folderId = copy.folderId,
            mimeType = copy.mimeType,
            sizeBytes = copy.sizeBytes,
            contentHash = copy.contentHash,
            hidden = copy.isHidden,
            archived = copy.isArchived,
            favorite = copy.isFavorite,
            encrypted = copy.isEncrypted,
            createdAt = copy.createdAt,
            modifiedAt = copy.modifiedAt,
            width = copy.width,
            height = copy.height,
            durationMs = copy.durationMs
        )

    private suspend fun remoteCopyRequest(
        copy: FileEntity,
        remoteFileId: String
    ): TelegramDocumentCopyRequest {
        return TelegramDocumentCopyRequest(
            remoteFileId = remoteFileId,
            fileName = if (copy.isEncrypted) "${copy.id}.tde" else copy.name,
            mimeType = if (copy.isEncrypted) "application/octet-stream" else copy.mimeType,
            caption = manifestCodec.encode(copyManifest(copy), copy.isEncrypted)
        )
    }

    private fun withRemoteDocument(
        copy: FileEntity,
        document: RemoteDocument
    ): FileEntity = copy.copy(
        chatId = document.chatId,
        messageId = document.messageId,
        remoteFileId = document.remoteFileId,
        remoteUniqueId = document.uniqueFileId,
        backupState = BackupState.BACKED_UP
    )

    private suspend fun copyRemote(
        copy: FileEntity,
        remoteFileId: String,
        chatId: Long
    ): AppResult<FileEntity> = try {
        val request = remoteCopyRequest(copy, remoteFileId)
        val document = telegramClient.copyDocument(
            chatId = chatId,
            remoteFileId = request.remoteFileId,
            fileName = request.fileName,
            mimeType = request.mimeType,
            caption = request.caption
        )
        AppResult.Success(withRemoteDocument(copy, document))
    } catch (error: TelegramException) {
        AppResult.Failure(
            if (error.isRateLimit) AppError.RateLimited(error.retryAfterSeconds ?: 0)
            else AppError.TelegramError(error.code, error.message)
        )
    }

    private fun duplicateLocalCopy(sourcePath: String?, name: String): String? {
        val source = sourcePath?.let(::File)?.takeIf { it.isFile } ?: return null
        val parent = source.parentFile ?: return null
        // The on-disk name only needs to be free in THIS directory; the
        // record keeps the user's copy name (vc240 item 10: a same-name
        // file beside the source used to fail the copy into a ghost).
        val diskName = FileNameUtils.uniqueName(FileNameUtils.sanitize(name)) { candidate ->
            File(parent, candidate).exists()
        }
        val target = File(parent, diskName)
        return runCatching {
            val written = source.copyTo(target, overwrite = false)
            check(written.length() == source.length()) {
                "copied ${written.length()} of ${source.length()} bytes"
            }
            written.absolutePath
        }.getOrElse {
            target.delete()
            null
        }
    }

    override suspend fun moveFolder(id: String, targetParentId: String?): AppResult<Unit> {
        if (FolderCycleCheck.createsCycle(id, targetParentId, ancestorsOf(targetParentId))) {
            return AppResult.Failure(
                AppError.FolderInsideItself
            )
        }
        folderDao.move(id, targetParentId, System.currentTimeMillis())
        // vc253: folder record + folders index only — see renameFolder.
        // A folder move must never enqueue descendant caption edits.
        markFolderStateDirty()
        return AppResult.Success(Unit)
    }

    override fun observeReclaimableBytes(): Flow<Long> =
        activeChannel.observe().flatMapLatest { chatId ->
            fileDao.observeReclaimableBytes(chatId)
        }

    override suspend fun freeUpSpace(): AppResult<LocalCleanup> =
        deleteLocalCopy(fileDao.reclaimableFileIds(activeChannel.id()))

    private suspend fun ancestorsOf(folderId: String?): List<String> {
        val chain = mutableListOf<String>()
        var cursor = folderId
        var guard = 0
        while (cursor != null && guard++ < MAX_FOLDER_DEPTH) {
            chain += cursor
            cursor = folderDao.byId(cursor)?.parentId
        }
        return chain
    }

    /**
     * vc253: copy-folder only. Copied files are new rows whose forwarded
     * posts still need their own captions, so their contents are marked.
     * Folder move/rename must NOT call this (folder-record only, above).
     */
    private suspend fun markFolderContentsDirty(folderId: String) {
        var frontier = listOf(folderId)
        var guard = 0
        while (frontier.isNotEmpty() && guard++ < MAX_FOLDER_DEPTH) {
            fileDao.markPendingPublishInFolders(frontier)
            frontier = frontier.flatMap { parent ->
                folderDao.childrenOf(parent, activeChannel.id()).map { it.id }
            }
        }
        publishScheduler.kick()
    }

    private suspend fun markFolderStateDirty() {
        folderDao.markPendingPublish()
        publishScheduler.kick()
    }

    override suspend fun setFilesAvailableOffline(ids: List<String>, available: Boolean) {
        fileDao.setAvailableOffline(ids, available)
    }

    override suspend fun setFolderAvailableOffline(id: String, available: Boolean) {
        folderDao.setAvailableOffline(id, available)
    }

    override suspend fun setFilesFavorite(ids: List<String>, favorite: Boolean) {
        fileDao.setFavoriteAndMarkPendingPublish(ids, favorite)
        if (ids.isNotEmpty()) publishScheduler.kick()
    }

    override suspend fun setFilesHidden(ids: List<String>, hidden: Boolean) {
        fileDao.setHiddenAndMarkPendingPublish(ids, hidden)
        if (ids.isNotEmpty()) publishScheduler.kick()
    }

    override suspend fun setFilesArchived(ids: List<String>, archived: Boolean) {
        fileDao.setArchivedAndMarkPendingPublish(ids, archived)
        if (ids.isNotEmpty()) publishScheduler.kick()
    }

    override suspend fun setFolderFavorite(id: String, favorite: Boolean) {
        folderDao.setFavorite(id, favorite, System.currentTimeMillis())
        markFolderStateDirty()
    }

    override suspend fun setFolderHidden(id: String, hidden: Boolean) {
        folderDao.setHidden(id, hidden, System.currentTimeMillis())
        markFolderStateDirty()
    }

    override suspend fun setFolderArchived(id: String, archived: Boolean) {
        folderDao.setArchived(id, archived, System.currentTimeMillis())
        markFolderStateDirty()
    }

    override suspend fun importLocalFile(
        localPath: String,
        folderId: String?,
        displayName: String?
    ): AppResult<DriveFile> = importLocalFileInternal(localPath, folderId, displayName, forceNew = false)

    override suspend fun importLocalFileAsNew(
        localPath: String,
        folderId: String?,
        displayName: String?,
        contentHash: String?
    ): AppResult<DriveFile> = importLocalFileInternal(
        localPath, folderId, displayName, forceNew = true, contentHash = contentHash
    )

    private suspend fun importLocalFileInternal(
        localPath: String,
        folderId: String?,
        displayName: String?,
        forceNew: Boolean,
        contentHash: String? = null
    ): AppResult<DriveFile> {
        val source = File(localPath)
        if (!source.exists() || !source.isFile) return AppResult.Failure(AppError.NotFound)
        if (!forceNew) {
            fileDao.byLocalPath(localPath, activeChannel.id())?.takeIf { it.trashedAt == null }?.let {
                return AppResult.Success(it.toDomain())
            }
            reviveTrashedCopy(localPath) { folderId }?.let { return AppResult.Success(it) }
        }

        val name = displayName ?: source.name
        val mime = MimeTypes.fromFileName(name)
        // vc190 Note 3: this path used to stamp category from the name alone
        // and never opened the file, so an MP4 named `.m4a` entered as AUDIO.
        // Probe it like backup registration does: a video track inside an
        // MP4-family audio stamp corrects to VIDEO; genuine audio and
        // unprobeable files keep the stamped pair.
        val media = mediaMetadataExtractor.extract(source, mime)
        val (effectiveMime, effectiveCategory) =
            MediaClassification.correct(mime, media.hasVideoTrack)
        val now = System.currentTimeMillis()
        val entity = FileEntity(
            id = UUID.randomUUID().toString(),
            chatId = activeChannel.id(),
            folderId = folderId,
            name = name,
            sizeBytes = source.length(),
            mimeType = effectiveMime,
            category = effectiveCategory,
            localPath = source.absolutePath,
            contentHash = contentHash,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE,
            width = media.width,
            height = media.height,
            durationMs = media.durationMs,
            createdAt = source.lastModified().takeIf { it > 0 } ?: now,
            modifiedAt = source.lastModified().takeIf { it > 0 } ?: now,
            addedAt = now
        )
        fileDao.upsert(entity)
        return AppResult.Success(entity.toDomain())
    }

    override fun observeFilesByIds(ids: List<String>): Flow<List<DriveFile>> =
        fileDao.observeByIds(ids).map { rows -> rows.map { it.toDomain() } }

    override suspend fun filesByIds(ids: List<String>): List<DriveFile> =
        fileDao.byIds(ids).map { it.toDomain() }

    override suspend fun reconcileLocalCopies(ids: List<String>) {
        val staleIds = withContext(Dispatchers.IO) {
            fileDao.byIds(ids)
                .filter { entity -> entity.localPath?.let { !File(it).exists() } == true }
                .map { it.id }
        }
        staleIds.forEach { fileDao.setLocalPath(it, null) }
    }

    override suspend fun saveNote(
        fileId: String?,
        folderId: String?,
        title: String,
        body: String
    ): AppResult<String> {
        val name = noteStore.fileName(title.ifBlank { fallbackTitle(body) })
        val existing = fileId?.let { fileDao.byId(it) }
        val file = noteStore.write(name, body, existing?.localPath)
        val now = System.currentTimeMillis()

        if (existing == null) {
            return when (val imported = importLocalFile(file.absolutePath, folderId, name)) {
                is AppResult.Success -> AppResult.Success(imported.value.id)
                is AppResult.Failure -> AppResult.Failure(imported.error)
            }
        }

        val chatId = existing.chatId
        val messageId = existing.messageId
        if (chatId != null && messageId != null) {
            runCatching { telegramClient.deleteMessages(chatId, listOf(messageId)) }
        }
        // vc189 (Note 5): the rename to the .md note name must carry the
        // markdown mime/category with it. Before this, a .txt-origin note
        // kept text/plain forever and the viewer rendered its markdown
        // literally. Recompute from the NEW name, exactly like a fresh
        // import does.
        val noteMime = com.drdisagree.teledrive.core.files.NoteFileMetadata.mimeType(name)
        fileDao.upsert(
            existing.copy(
                name = name,
                mimeType = noteMime,
                category = com.drdisagree.teledrive.core.files.NoteFileMetadata.category(name),
                localPath = file.absolutePath,
                sizeBytes = file.length(),
                contentHash = null,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState = BackupState.NONE,
                modifiedAt = now
            )
        )
        return AppResult.Success(existing.id)
    }

    override suspend fun linkPreview(url: String): LinkMetadata? {
        if (!settingsRepository.preferences.first().linkPreviews) return null
        return telegramClient.linkPreview(url, withImage = true)
    }

    override suspend fun readNote(fileId: String): AppResult<String> {
        val entity = fileDao.byId(fileId) ?: return AppResult.Failure(AppError.NotFound)
        entity.localPath?.let(noteStore::read)?.let { return AppResult.Success(it) }
        val fetched = fetchNoteBody(entity) ?: return AppResult.Failure(AppError.NoRemoteCopy)
        return AppResult.Success(fetched)
    }

    private suspend fun fetchNoteBody(entity: FileEntity): String? {
        val remoteFileId = entity.remoteFileId ?: return null
        var downloaded: String? = null
        telegramClient.downloadDocument(remoteFileId).collect { event ->
            if (event is TelegramDownloadEvent.Completed) downloaded = event.localPath
        }
        val source = downloaded?.let(::File)?.takeIf { it.exists() } ?: return null

        val target = File(source.parentFile, "note-${entity.id}.tmp")
        val body = runCatching {
            if (entity.isEncrypted) {
                val key = wrappedKeyRepository.get(CryptoKeys.CONTENT) ?: return null
                source.inputStream().buffered().use { input ->
                    target.outputStream().buffered().use { output ->
                        streamCrypto.decryptStream(key, input, output)
                    }
                }
                target.readText()
            } else {
                source.readText()
            }
        }.getOrNull()
        target.delete()
        return body
    }

    private fun fallbackTitle(body: String): String {
        val trimmed = body.trim()
        val firstLine = trimmed.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val single = trimmed.lineSequence().count { it.isNotBlank() } == 1
        if (single && firstLine.startsWith("http", ignoreCase = true)) {
            runCatching { URI(firstLine).host }.getOrNull()
                ?.removePrefix("www.")
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        return Markdown.plain(firstLine).take(NOTE_TITLE_LIMIT)
    }

    override suspend fun reviveTrashedCopy(
        localPath: String,
        folderId: suspend () -> String?
    ): DriveFile? {
        val source = File(localPath)
        if (!source.exists() || !source.isFile) return null

        val candidates = fileDao.trashedMatches(
            source.name,
            source.length(),
            activeChannel.id()
        )
        if (candidates.isEmpty()) return null

        val localHash = Hashing.sha256(source) ?: return null
        val match = candidates.firstOrNull { it.contentHash == localHash } ?: return null

        val now = System.currentTimeMillis()
        fileDao.restoreMoveAndMarkPendingPublish(match.id, folderId(), now)
        fileDao.setLocalPath(match.id, source.absolutePath)
        publishScheduler.kick()
        return fileDao.byId(match.id)?.toDomain()
    }

    override suspend fun deleteLocalCopy(ids: List<String>): AppResult<LocalCleanup> {
        val kept = fileDao.keptOfflineIds(ids).toSet()
        val candidates = fileDao.byIds(ids - kept).filter { entity ->
            entity.localPath != null &&
                    entity.messageId != null &&
                    entity.remoteFileId != null &&
                    entity.backupState == BackupState.BACKED_UP
        }
        if (candidates.isEmpty()) {
            return AppResult.Success(LocalCleanup(0, keptOffline = kept.size))
        }

        val managedRoots = managedLocalCopyRoots()
        // Keep track of whether TDLib's own cache is safe to remove separately from
        // the database-managed copy. Those two paths do not have to share a storage root.
        val safeCandidates = mutableListOf<Pair<FileEntity, Boolean>>()
        var keptUnmanaged = 0
        var unverifiedCount = 0
        var failedCount = 0

        // The database copy and TDLib cache can be stored in different locations.
        // The app copy is deletable only when its own path is managed. A separate
        // TDLib path outside managed roots must be preserved, not used to block deletion
        // of the safe app copy.
        for (entity in candidates) {
            val localPath = entity.localPath ?: continue
            val remoteFileId = entity.remoteFileId ?: continue
            if (!isWithinManagedRoots(localPath, managedRoots)) {
                keptUnmanaged++
                continue
            }
            val nativeFile = try {
                telegramClient.resolveFile(remoteFileId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (nativeFile == null) {
                unverifiedCount++
                continue
            }

            val nativePath = nativeFile.localPath
            val removeTdlibCache = nativePath.isNullOrBlank() ||
                    isWithinManagedRoots(nativePath, managedRoots)
            if (!removeTdlibCache) {
                keptUnmanaged++
            }
            safeCandidates += entity to removeTdlibCache
        }

        if (safeCandidates.isEmpty()) {
            return AppResult.Success(
                LocalCleanup(
                    0,
                    keptOffline = kept.size,
                    keptUnmanaged = keptUnmanaged,
                    unverifiedCount = unverifiedCount
                )
            )
        }

        val cleanup = localCopyDeleter.delete(safeCandidates.mapNotNull { it.first.localPath })
        if (cleanup.consentRequest != null) {
            return AppResult.Success(
                cleanup.copy(
                    keptOffline = kept.size,
                    keptUnmanaged = keptUnmanaged,
                    unverifiedCount = unverifiedCount
                )
            )
        }

        var cleared = 0
        for ((entity, removeTdlibCache) in safeCandidates) {
            val path = entity.localPath ?: continue
            if (localCopyDeleter.isGone(path)) {
                if (removeTdlibCache) {
                    val remoteFileId = entity.remoteFileId ?: continue
                    val cacheReleased = try {
                        telegramClient.removeManagedDownload(remoteFileId, entity.chatId, entity.messageId)
                        true
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                    if (!cacheReleased) {
                        failedCount++
                        continue
                    }
                }

                // The registered app copy is gone. Clear its database path even when a
                // separate external TDLib path was deliberately left untouched.
                fileDao.setLocalPath(entity.id, null)
                cleared++
            } else {
                failedCount++
            }
        }
        return AppResult.Success(
            LocalCleanup(
                cleared,
                keptOffline = kept.size,
                keptUnmanaged = keptUnmanaged,
                unverifiedCount = unverifiedCount,
                failedCount = failedCount
            )
        )
    }

    private suspend fun managedLocalCopyRoots(): List<File> =
        managedLocalCopyRoots(storagePaths, settingsRepository)

    companion object {
        private const val TAG = "FileRepository"
        private const val MAX_FOLDER_DEPTH = 64
        private const val FOLDER_SEARCH_LIMIT = 200

        /** vc262: write-burst coalescing for folder decoration refresh. */
        private const val DECORATION_DEBOUNCE_MS = 400L

        /** vc262: keep decoration warm across section switches. */
        private const val DECORATION_KEEP_MS = 30_000L
        private const val NOTE_TITLE_LIMIT = 60

        /** TDLib forwards at most 100 messages in one call. */
        private const val MAX_FORWARD_BATCH = 100

        /**
         * How long the copy flow keeps re-reading a forwarded message whose file has
         * no remote identity yet before giving up on that copy: a bounded few seconds,
         * spent re-reading — never re-forwarding.
         */
        private const val MAX_FORWARD_READ_ATTEMPTS = 10
        private const val FORWARD_READ_DELAY_MS = 500L
    }

    private fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}

/** vc189 Note 44: the spec's SQL reads the thumbnails table (FileQueryBuilder). */
private fun FileQuerySpec.readsThumbnails(): Boolean =
    missingThumbnailOnly || withThumbnailOnly
