package com.drdisagree.teledrive.data.local

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.drdisagree.teledrive.core.telegram.TelegramProxyType
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.data.local.entity.ProxyEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailPolicyEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailJobEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopDatabaseTest {

    private fun openDatabase(file: File): TeleDriveDatabase =
        Room.databaseBuilder<TeleDriveDatabase>(name = file.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

    @Test
    fun `proxy row survives a round trip`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            val proxy = ProxyEntity(
                id = "p1",
                label = "Test",
                type = TelegramProxyType.SOCKS5,
                host = "127.0.0.1",
                port = 1080,
                addedAt = 42L
            )
            database.proxyDao().upsert(proxy)
            assertEquals(listOf(proxy), database.proxyDao().all())
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums exclude empty folders and folders with documents only`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "empty-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Empty album",
                    createdAt = 10L,
                    modifiedAt = 20L
                )
            )
            database.folderDao().upsert(
                FolderEntity(
                    id = "documents-only",
                    chatId = 7L,
                    parentId = null,
                    name = "Documents only",
                    createdAt = 10L,
                    modifiedAt = 30L
                )
            )
            database.fileDao().upsert(
                FileEntity(
                    id = "document",
                    folderId = "documents-only",
                    name = "notes.pdf",
                    sizeBytes = 100L,
                    mimeType = "application/pdf",
                    category = FileCategory.DOCUMENT,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    createdAt = 10L,
                    modifiedAt = 30L,
                    addedAt = 30L
                )
            )

            // Note 45: neither the empty folder nor the documents-only folder
            // holds media, so neither takes an album tile in any section.
            val allCategories = listOf(
                FileCategory.IMAGE.name,
                FileCategory.VIDEO.name,
                FileCategory.AUDIO.name
            )
            val albums = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = allCategories
                )
                .first()

            assertEquals(0, albums.size)

            // Files separation: the same empty folder is still listed by the
            // Files folder query (FolderDao children), untouched by Note 45.
            val filesChildren = database.folderDao()
                .observeChildrenWithCountsScoped(
                    parentId = null,
                    chatId = 7L,
                    showHidden = false,
                    showArchived = false
                )
                .first()
            assertEquals(
                setOf("empty-album", "documents-only"),
                filesChildren.map { it.folder.id }.toSet()
            )
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums group media and exclude the empty album`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "media-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Media album",
                    createdAt = 10L,
                    modifiedAt = 40L
                )
            )
            database.folderDao().upsert(
                FolderEntity(
                    id = "empty-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Empty album",
                    createdAt = 10L,
                    modifiedAt = 20L
                )
            )
            database.fileDao().upsert(
                FileEntity(
                    id = "photo",
                    folderId = "media-album",
                    name = "photo.jpg",
                    sizeBytes = 1200L,
                    mimeType = "image/jpeg",
                    category = FileCategory.IMAGE,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    width = 800,
                    height = 600,
                    createdAt = 10L,
                    modifiedAt = 40L,
                    addedAt = 40L
                )
            )

            val albums = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = listOf(
                        FileCategory.IMAGE.name,
                        FileCategory.VIDEO.name,
                        FileCategory.AUDIO.name
                    )
                )
                .first()

            // Note 45: only the media album is listed; the empty album is gone.
            assertEquals(1, albums.size)
            assertEquals("media-album", albums.single().folderId)
            assertEquals(1, albums.single().itemCount)
            assertEquals("photo", albums.single().coverFileId)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums include audio folders with the audio file as cover`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "music-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Music album",
                    createdAt = 10L,
                    modifiedAt = 50L
                )
            )
            database.fileDao().upsert(
                FileEntity(
                    id = "song",
                    folderId = "music-album",
                    name = "song.mp3",
                    sizeBytes = 3000L,
                    mimeType = "audio/mpeg",
                    category = FileCategory.AUDIO,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    durationMs = 180_000L,
                    createdAt = 10L,
                    modifiedAt = 50L,
                    addedAt = 50L
                )
            )

            val albums = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = listOf(
                        FileCategory.IMAGE.name,
                        FileCategory.VIDEO.name,
                        FileCategory.AUDIO.name
                    )
                )
                .first()

            assertEquals(1, albums.size)
            assertEquals("music-album", albums.single().folderId)
            assertEquals(1, albums.single().itemCount)
            assertEquals("song", albums.single().coverFileId)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums hide empty albums per section`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            fun folder(id: String, name: String, modifiedAt: Long) = FolderEntity(
                id = id,
                chatId = 7L,
                parentId = null,
                name = name,
                createdAt = 10L,
                modifiedAt = modifiedAt
            )

            fun media(
                id: String,
                folderId: String,
                category: FileCategory,
                mimeType: String,
                modifiedAt: Long
            ) = FileEntity(
                id = id,
                folderId = folderId,
                name = id,
                sizeBytes = 100L,
                mimeType = mimeType,
                category = category,
                localPath = null,
                contentHash = null,
                chatId = 7L,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState = BackupState.NONE,
                createdAt = 10L,
                modifiedAt = modifiedAt,
                addedAt = modifiedAt
            )

            database.folderDao().upsert(folder("empty-album", "Empty album", 20L))
            database.folderDao().upsert(folder("music-album", "Music album", 50L))
            database.folderDao().upsert(folder("photo-album", "Photo album", 60L))
            database.folderDao().upsert(folder("mixed-album", "Mixed album", 70L))
            database.fileDao().upsert(
                media("song-old", "music-album", FileCategory.AUDIO, "audio/mpeg", 40L)
            )
            database.fileDao().upsert(
                media("song-new", "music-album", FileCategory.AUDIO, "audio/mpeg", 50L)
            )
            database.fileDao().upsert(
                media("photo", "photo-album", FileCategory.IMAGE, "image/jpeg", 60L)
            )
            database.fileDao().upsert(
                media("mixed-photo", "mixed-album", FileCategory.IMAGE, "image/jpeg", 70L)
            )
            database.fileDao().upsert(
                media("mixed-song", "mixed-album", FileCategory.AUDIO, "audio/mpeg", 80L)
            )
            database.fileDao().upsert(
                media("mixed-clip", "mixed-album", FileCategory.VIDEO, "video/mp4", 90L)
            )

            suspend fun albumsFor(vararg categories: FileCategory) = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = categories.map { it.name }
                )
                .first()
                .associateBy { it.folderId }

            // All/root: every album with media of any type; the empty album
            // is excluded, counts and covers span all three types.
            val all = albumsFor(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO)
            assertEquals(setOf("music-album", "photo-album", "mixed-album"), all.keys)
            assertEquals(2, all.getValue("music-album").itemCount)
            assertEquals("song-new", all.getValue("music-album").coverFileId)
            assertEquals(3, all.getValue("mixed-album").itemCount)
            assertEquals("mixed-clip", all.getValue("mixed-album").coverFileId)

            // Photos: the audio-only album is empty here and must not appear;
            // the mixed album's count/cover are over its images alone.
            val photos = albumsFor(FileCategory.IMAGE)
            assertEquals(setOf("photo-album", "mixed-album"), photos.keys)
            assertEquals(1, photos.getValue("mixed-album").itemCount)
            assertEquals("mixed-photo", photos.getValue("mixed-album").coverFileId)

            // Videos: only the mixed album, with its single clip as cover.
            val videos = albumsFor(FileCategory.VIDEO)
            assertEquals(setOf("mixed-album"), videos.keys)
            assertEquals(1, videos.getValue("mixed-album").itemCount)
            assertEquals("mixed-clip", videos.getValue("mixed-album").coverFileId)

            // Audio: the photo-only album is empty here and must not appear.
            val audio = albumsFor(FileCategory.AUDIO)
            assertEquals(setOf("music-album", "mixed-album"), audio.keys)
            assertEquals(2, audio.getValue("music-album").itemCount)
            assertEquals(1, audio.getValue("mixed-album").itemCount)
            assertEquals("mixed-song", audio.getValue("mixed-album").coverFileId)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums cover is the first item per section`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            fun folder(id: String, name: String, modifiedAt: Long) = FolderEntity(
                id = id,
                chatId = 7L,
                parentId = null,
                name = name,
                createdAt = 10L,
                modifiedAt = modifiedAt
            )

            fun media(
                id: String,
                folderId: String,
                category: FileCategory,
                mimeType: String,
                modifiedAt: Long
            ) = FileEntity(
                id = id,
                folderId = folderId,
                name = id,
                sizeBytes = 100L,
                mimeType = mimeType,
                category = category,
                localPath = null,
                contentHash = null,
                chatId = 7L,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState = BackupState.NONE,
                createdAt = 10L,
                modifiedAt = modifiedAt,
                addedAt = modifiedAt
            )

            // Note 48: FIRST is the album view's default ordering
            // (modifiedAt DESC, id ASC — the first tile on opening the
            // album). In "firsts-album" the first item overall is a video;
            // per section the first photo / first audio are later items.
            database.folderDao().upsert(folder("firsts-album", "Firsts album", 90L))
            database.folderDao().upsert(folder("clips-album", "Clips album", 90L))
            database.folderDao().upsert(folder("tunes-album", "Tunes album", 90L))
            database.fileDao().upsert(
                media("firsts-song", "firsts-album", FileCategory.AUDIO, "audio/mpeg", 70L)
            )
            database.fileDao().upsert(
                media("firsts-photo", "firsts-album", FileCategory.IMAGE, "image/jpeg", 80L)
            )
            database.fileDao().upsert(
                media("firsts-clip", "firsts-album", FileCategory.VIDEO, "video/mp4", 90L)
            )
            database.fileDao().upsert(
                media("clips-old", "clips-album", FileCategory.VIDEO, "video/mp4", 50L)
            )
            database.fileDao().upsert(
                media("clips-first", "clips-album", FileCategory.VIDEO, "video/mp4", 90L)
            )
            database.fileDao().upsert(
                media("tunes-old", "tunes-album", FileCategory.AUDIO, "audio/mpeg", 50L)
            )
            database.fileDao().upsert(
                media("tunes-first", "tunes-album", FileCategory.AUDIO, "audio/mpeg", 90L)
            )

            suspend fun albumsFor(vararg categories: FileCategory) = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = categories.map { it.name }
                )
                .first()
                .associateBy { it.folderId }

            // All/root: the first item overall is the video, so the tile
            // wears the video's poster — not the later photo or song.
            val all = albumsFor(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO)
            assertEquals("firsts-clip", all.getValue("firsts-album").coverFileId)
            assertEquals("clips-first", all.getValue("clips-album").coverFileId)
            assertEquals("tunes-first", all.getValue("tunes-album").coverFileId)

            // Photos: the same album's cover is its first photo, even
            // though a video precedes it in the All ordering.
            val photos = albumsFor(FileCategory.IMAGE)
            assertEquals("firsts-photo", photos.getValue("firsts-album").coverFileId)

            // Videos: the cover is the first video, not a later one.
            val videos = albumsFor(FileCategory.VIDEO)
            assertEquals("firsts-clip", videos.getValue("firsts-album").coverFileId)
            assertEquals("clips-first", videos.getValue("clips-album").coverFileId)

            // Audio: the cover is the first audio (its cover art).
            val audio = albumsFor(FileCategory.AUDIO)
            assertEquals("firsts-song", audio.getValue("firsts-album").coverFileId)
            assertEquals("tunes-first", audio.getValue("tunes-album").coverFileId)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums cover breaks modifiedAt ties like the album view`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            fun media(id: String, modifiedAt: Long) = FileEntity(
                id = id,
                folderId = "videos-album",
                name = id,
                sizeBytes = 100L,
                mimeType = "video/mp4",
                category = FileCategory.VIDEO,
                localPath = null,
                contentHash = null,
                chatId = 7L,
                messageId = null,
                remoteFileId = null,
                remoteUniqueId = null,
                backupState = BackupState.NONE,
                createdAt = 10L,
                modifiedAt = modifiedAt,
                addedAt = modifiedAt
            )

            database.folderDao().upsert(
                FolderEntity(
                    id = "videos-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Videos",
                    createdAt = 10L,
                    modifiedAt = 100L
                )
            )
            // Regression (Note 48): two ordinary videos sharing one
            // modifiedAt, inserted in reverse id order. The album view's
            // default ordering (modifiedAt DESC, id ASC) shows clip-a
            // first; the pre-Note-48 cover subquery had no tie-break, so
            // its pick among the ties was scan order (clip-b) and the tile
            // was not the first item's thumbnail.
            database.fileDao().upsert(media("clip-b", 100L))
            database.fileDao().upsert(media("clip-a", 100L))

            val albums = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = listOf(
                        FileCategory.IMAGE.name,
                        FileCategory.VIDEO.name,
                        FileCategory.AUDIO.name
                    )
                )
                .first()

            assertEquals(1, albums.size)
            assertEquals(2, albums.single().itemCount)
            assertEquals("clip-a", albums.single().coverFileId)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `thumbnail policy chooses the nearest folder rule and then file override`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "parent",
                    chatId = 7L,
                    parentId = null,
                    name = "Parent",
                    createdAt = 1L,
                    modifiedAt = 1L
                )
            )
            database.folderDao().upsert(
                FolderEntity(
                    id = "child",
                    chatId = 7L,
                    parentId = "parent",
                    name = "Child",
                    createdAt = 1L,
                    modifiedAt = 1L
                )
            )
            database.fileDao().upsert(
                FileEntity(
                    id = "photo",
                    folderId = "child",
                    name = "photo.jpg",
                    sizeBytes = 1024L,
                    mimeType = "image/jpeg",
                    category = FileCategory.IMAGE,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    createdAt = 1L,
                    modifiedAt = 1L,
                    addedAt = 1L
                )
            )
            val policies = database.thumbnailPolicyDao()
            policies.upsert(
                ThumbnailPolicyEntity("FOLDER", "parent", "AUTOMATIC", 1L)
            )
            assertEquals("AUTOMATIC", policies.effectivePolicy("photo"))

            policies.upsert(
                ThumbnailPolicyEntity("FOLDER", "child", "MANUAL_ONLY", 2L)
            )
            assertEquals("MANUAL_ONLY", policies.effectivePolicy("photo"))

            policies.upsert(
                ThumbnailPolicyEntity("FILE", "photo", "AUTOMATIC", 3L)
            )
            assertEquals("AUTOMATIC", policies.effectivePolicy("photo"))
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `thumbnail jobs are durable database rows`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            val job = ThumbnailJobEntity(
                fileId = "photo",
                queuedAt = 123L,
                attempts = 1,
                force = true
            )
            database.thumbnailJobDao().enqueue(job)

            assertEquals(listOf(job), database.thumbnailJobDao().next(10))
            assertEquals(1, database.thumbnailJobDao().count())

            database.thumbnailJobDao().recordAttempt("photo", 456L)
            assertEquals(2, database.thumbnailJobDao().next(1).single().attempts)
            database.thumbnailJobDao().delete("photo")
            assertEquals(0, database.thumbnailJobDao().count())
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `thumbnail folder inventory reports per-file cache bytes`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "album",
                    chatId = 7L,
                    parentId = null,
                    name = "Album",
                    createdAt = 1L,
                    modifiedAt = 1L
                )
            )
            database.fileDao().upsert(
                FileEntity(
                    id = "photo",
                    folderId = "album",
                    name = "photo.jpg",
                    sizeBytes = 4096L,
                    mimeType = "image/jpeg",
                    category = FileCategory.IMAGE,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    createdAt = 1L,
                    modifiedAt = 1L,
                    addedAt = 1L
                )
            )
            database.thumbnailDao().upsert(
                ThumbnailEntity(
                    fileId = "photo",
                    path = "/cache/photo.thumb",
                    encrypted = true,
                    width = 512,
                    height = 512,
                    sizeBytes = 12_345L,
                    generatedAt = 10L,
                    lastAccessAt = 20L
                )
            )

            val rows = database.thumbnailDao().filesInFolder(
                    "album",
                    "MANUAL_ONLY",
                    "ALL",
                    "ALL",
                    "ALL",
                    "",
                    "NAME_ASC",
                    60,
                    0
                )
            assertEquals(1, rows.size)
            assertEquals("photo", rows.single().fileId)
            assertEquals(12_345L, rows.single().thumbnailSizeBytes)
            assertEquals(4096L, rows.single().fileSizeBytes)
            assertEquals(true, rows.single().encrypted)
            assertEquals(false, rows.single().isTrashed)

            database.fileDao().upsert(
                FileEntity(
                    id = "trashed-photo",
                    folderId = null,
                    name = "trashed-photo.jpg",
                    sizeBytes = 2048L,
                    mimeType = "image/jpeg",
                    category = FileCategory.IMAGE,
                    localPath = null,
                    contentHash = null,
                    chatId = 7L,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null,
                    backupState = BackupState.NONE,
                    trashedAt = 50L,
                    preTrashFolderId = "album",
                    createdAt = 1L,
                    modifiedAt = 1L,
                    addedAt = 1L
                )
            )
            database.thumbnailDao().upsert(
                ThumbnailEntity(
                    fileId = "trashed-photo",
                    path = "/cache/trashed-photo.thumb",
                    encrypted = false,
                    width = 512,
                    height = 512,
                    sizeBytes = 4096L,
                    generatedAt = 30L,
                    lastAccessAt = 40L
                )
            )

            val trashed = database.thumbnailDao()
                .filesInFolder(
                    "album",
                    "MANUAL_ONLY",
                    "ALL",
                    "ALL",
                    "ALL",
                    "",
                    "NAME_ASC",
                    60,
                    0
                )
                .single { it.fileId == "trashed-photo" }
            assertEquals(true, trashed.isTrashed)
            assertEquals("album", trashed.folderId)
            assertEquals(16_441L, database.thumbnailDao().folderAggregates().single().totalBytes)
            assertEquals(0L, database.thumbnailDao().unfiledAggregate().totalBytes)
            assertEquals(
                listOf("photo", "trashed-photo"),
                database.thumbnailDao()
                    .cachedFilePathsInFolderTreePage("album", null, 60)
                    .map { it.fileId }
                    .sorted()
            )
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `gallery albums carry total bytes and latest added for the Note 46 sorts`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            database.folderDao().upsert(
                FolderEntity(
                    id = "media-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Media album",
                    createdAt = 10L,
                    modifiedAt = 40L
                )
            )
            database.folderDao().upsert(
                FolderEntity(
                    id = "empty-album",
                    chatId = 7L,
                    parentId = null,
                    name = "Empty album",
                    createdAt = 15L,
                    modifiedAt = 20L
                )
            )
            database.fileDao().upsertAll(
                listOf(
                    FileEntity(
                        id = "photo",
                        folderId = "media-album",
                        name = "photo.jpg",
                        sizeBytes = 1200L,
                        mimeType = "image/jpeg",
                        category = FileCategory.IMAGE,
                        localPath = null,
                        contentHash = null,
                        chatId = 7L,
                        messageId = null,
                        remoteFileId = null,
                        remoteUniqueId = null,
                        backupState = BackupState.NONE,
                        createdAt = 10L,
                        modifiedAt = 40L,
                        addedAt = 25L
                    ),
                    FileEntity(
                        id = "clip",
                        folderId = "media-album",
                        name = "clip.mp4",
                        sizeBytes = 800L,
                        mimeType = "video/mp4",
                        category = FileCategory.VIDEO,
                        localPath = null,
                        contentHash = null,
                        chatId = 7L,
                        messageId = null,
                        remoteFileId = null,
                        remoteUniqueId = null,
                        backupState = BackupState.NONE,
                        createdAt = 10L,
                        modifiedAt = 30L,
                        addedAt = 35L
                    )
                )
            )

            val allCategories = listOf(
                FileCategory.IMAGE.name,
                FileCategory.VIDEO.name,
                FileCategory.AUDIO.name
            )
            val albums = database.fileDao()
                .observeAlbumsScoped(
                    showHidden = false,
                    showArchived = false,
                    chatId = 7L,
                    categories = allCategories
                )
                .first()
            val media = albums.single { it.folderId == "media-album" }
            val empty = albums.single { it.folderId == "empty-album" }

            assertEquals(2, media.itemCount)
            assertEquals(2000L, media.totalBytes)
            assertEquals(40L, media.latestAt)
            assertEquals(35L, media.latestAddedAt)
            assertEquals(0, empty.itemCount)
            assertEquals(0L, empty.totalBytes)
            assertEquals(20L, empty.latestAt)
            assertEquals(15L, empty.latestAddedAt)
        } finally {
            database.close()
            file.delete()
        }
    }

    @Test
    fun `raw file query runs against an empty database`() = runBlocking {
        val file = File.createTempFile("teledrive", ".db")
        val database = openDatabase(file)
        try {
            val ids = database.fileDao().idList(FileQueryBuilder.buildIds(FileQuerySpec()))
            assertTrue(ids.isEmpty())
        } finally {
            database.close()
            file.delete()
        }
    }
}
