package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_archive_corrupt
import com.drdisagree.teledrive.resources.preview_archive_encrypted
import com.drdisagree.teledrive.resources.preview_archive_failed
import com.drdisagree.teledrive.resources.preview_archive_multi_disk
import com.drdisagree.teledrive.resources.preview_archive_not_zip
import com.drdisagree.teledrive.resources.preview_archive_split
import com.drdisagree.teledrive.resources.preview_epub_drm
import com.drdisagree.teledrive.resources.preview_fetch_failed
import com.drdisagree.teledrive.core.archive.ArchiveErrorKind
import com.drdisagree.teledrive.core.archive.ArchiveException
import com.drdisagree.teledrive.core.archive.LocalArchiveFormat
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.archive.localArchiveReader
import com.drdisagree.teledrive.core.archive.ZipArchiveReader
import com.drdisagree.teledrive.core.media.BufferedMediaByteSource
import com.drdisagree.teledrive.core.media.LocalFileByteSource
import com.drdisagree.teledrive.core.media.MediaByteSource
import com.drdisagree.teledrive.core.media.TelegramMediaByteSource
import com.drdisagree.teledrive.resources.preview_no_copy_available
import com.drdisagree.teledrive.resources.preview_no_preview_for_type
import com.drdisagree.teledrive.resources.preview_only_zip
import com.drdisagree.teledrive.resources.preview_read_failed
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.ApkIconExtractor
import com.drdisagree.teledrive.core.media.MediaPart
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.entity.CacheEntryEntity
import com.drdisagree.teledrive.data.local.entity.CacheEntryType
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import net.lingala.zip4j.ZipFile
import java.io.File

/** Original local files are always plaintext; only remote copies and caches are ever encrypted. */
class PreviewContentResolver(
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val cacheDao: CacheDao,
    private val filePartDao: FilePartDao,
    private val settingsRepository: SettingsRepository,
    private val dispatchers: DispatcherProvider,
    private val remoteArchiveService: RemoteArchiveService
) {

    /**
     * Note 37: a ranged byte source over a file's plaintext bytes for the
     * embedded-lyrics reader — the local original when one exists (local
     * originals are always plaintext), otherwise the Telegram copy read with
     * partial ranges only (primeFromStart = false: never a whole-file
     * download for a tag read). Encrypted remote copies yield null: their
     * bytes are ciphertext and the lyrics reader does not decrypt.
     * The caller owns closing the source.
     */
    fun lyricsByteSource(file: DriveFile): MediaByteSource? {
        val localPath = file.localPath?.takeIf { File(it).exists() }
        if (localPath != null) {
            return runCatching { LocalFileByteSource(File(localPath)) }.getOrNull()
        }
        val remoteFileId = file.remoteFileId ?: return null
        if (file.isEncrypted) return null
        return TelegramMediaByteSource(
            telegramClient = telegramClient,
            remoteFileId = remoteFileId,
            chatId = file.chatId,
            messageId = file.messageId,
            primeFromStart = false
        )
    }

    fun resolve(file: DriveFile): Flow<PreviewContent> = channelFlow {
        // channelFlow: fetch progress arrives from the gate's
        // forwarding coroutine, so emissions must be channel-safe
        // across coroutines (plain flow{} emit invariant). Checker
        // fix: every terminal emission (Loading, content, Failed,
        // READING, RequiresDownload, StreamedMedia) uses suspending
        // send() — trySend ignored failure, and with the default
        // 64-slot buffer filled by forwarded progress the terminal
        // emission was dropped, sticking the viewer on progress with
        // no Retry. Progress alone may trySend/drop.
        send(PreviewContent.Loading(name = file.name))
        val localPath = file.localPath?.takeIf { File(it).exists() }
        if (localPath != null) {
            val content = fromLocal(file, localPath)
            // A ZIP with BOTH copies keeps its (identical) local listing, but is marked
            // remote: entry extraction re-lists the online copy and picks by name +
            // occurrence in the same central-directory order, so its rows are tappable
            // (and its entry thumbnails generate through the remote store).
            // A local-ONLY archive stays remote = false and extracts from the
            // local copy (vc241 — its rows were dead before).
            send(
                if (content is PreviewContent.Archive &&
                    (content.format == "ZIP" || content.format == "CBZ" ||
                        content.format == "7Z") &&
                    file.hasRemoteCopy
                ) {
                    content.copy(remote = true)
                } else {
                    content
                }
            )
            return@channelFlow
        }

        val remoteFileId = file.remoteFileId
        if (!file.hasRemoteCopy || remoteFileId == null) {
            send(PreviewContent.Failed(Res.string.preview_no_copy_available))
            return@channelFlow
        }

        // A ZIP with no local copy is browsed straight from its online copy with ranged reads;
        // the whole archive is never downloaded just to list it.
        if (isZipFile(file)) {
            send(remoteArchive(file))
            return@channelFlow
        }

        // vc189 (Note 2): a remote-only 7z browses the same way — the service
        // reads its header through ranged reads and lists it from there.
        if (isSevenZFile(file)) {
            send(remoteArchive(file, formatLabel = "7Z"))
            return@channelFlow
        }

        val prefs = settingsRepository.preferences.first()
        val isMedia = file.category == FileCategory.VIDEO || file.category == FileCategory.AUDIO
        val parts = if (isMedia) filePartDao.partsOf(file.id) else emptyList()

        if (prefs.streamBeforeDownload && isMedia && parts.isNotEmpty()) {
            val mediaParts = parts.mapNotNull { part ->
                part.remoteFileId?.let {
                    MediaPart(it, part.plainOffset, part.plainSize, part.chatId, part.messageId)
                }
            }
            if (mediaParts.size == parts.size &&
                (!file.isEncrypted || wrappedKeyRepository.exists(CryptoKeys.CONTENT))
            ) {
                send(
                    PreviewContent.StreamedMedia(
                        remoteFileId = remoteFileId,
                        isAudio = file.category == FileCategory.AUDIO,
                        parts = mediaParts,
                        encrypted = file.isEncrypted,
                        chatId = file.chatId,
                        messageId = file.messageId
                    )
                )
                return@channelFlow
            }
        }

        if (prefs.streamBeforeDownload && isMedia && parts.isEmpty()) {
            if (!file.isEncrypted) {
                send(
                    PreviewContent.StreamedMedia(
                        remoteFileId = remoteFileId,
                        isAudio = file.category == FileCategory.AUDIO,
                        chatId = file.chatId,
                        messageId = file.messageId
                    )
                )
                return@channelFlow
            }

            if (wrappedKeyRepository.exists(CryptoKeys.CONTENT)) {
                send(
                    PreviewContent.StreamedMedia(
                        remoteFileId = remoteFileId,
                        isAudio = file.category == FileCategory.AUDIO,
                        parts = listOf(
                            MediaPart(
                                remoteFileId,
                                0,
                                file.sizeBytes,
                                file.chatId,
                                file.messageId
                            )
                        ),
                        encrypted = true,
                        chatId = file.chatId,
                        messageId = file.messageId
                    )
                )
                return@channelFlow
            }
        }

        // vc210 (Notes 21 + 10a): every viewable type is fetched on open, at
        // any size — the fetch reports DownloadProgress while it runs, so a
        // large file opens slowly instead of refusing. The old ~10 MiB
        // auto-fetch caps made a remote copy refuse where the identical
        // local copy (which has never had a size gate) opened fine, and
        // they are what bounced a just-uploaded large image out of
        // Transfers' "View in Pranto Drive" into the Download-to-view gate
        // once its local upload copy was gone. Only types with no viewer
        // at all keep the gate (see isAutoFetchable).
        val autoFetchable = isAutoFetchable(
            mimeType = file.mimeType,
            category = file.category,
            fileName = file.name,
            sizeBytes = file.sizeBytes
        )
        if (!autoFetchable) {
            send(PreviewContent.RequiresDownload(file.sizeBytes))
            return@channelFlow
        }

        // vc238 item 13: the fetch runs through the hardened corridor
        // (PreviewFetch.kt) — stage progress immediately, byte-progress
        // watchdog, direct fallback, both-zero clear+retry, one
        // foreground fetch single-flighted per file. A failure is a
        // plain message with a Retry action, never an endless
        // "Preparing 0 B".
        var fetched = false
        val cached = fetchToCache(file) { progress ->
            fetched = true
            // Progress may drop (the next tick supersedes it); only
            // terminal emissions below use suspending send().
            trySend(
                PreviewContent.DownloadProgress(
                    transferred = progress.transferred,
                    total = progress.total,
                    stage = progress.stage,
                    speedBytesPerSec = progress.speedBytesPerSec,
                    elapsedMs = progress.elapsedMs
                )
            )
        }
        if (cached == null) {
            send(
                PreviewContent.Failed(
                    Res.string.preview_fetch_failed,
                    retryable = true
                )
            )
        } else {
            // READING only after a real fetch: a cache hit goes
            // straight to content, so the cached HTML success path
            // emits exactly what it emitted before item 13.
            if (fetched) {
                send(
                    PreviewContent.DownloadProgress(
                        transferred = file.sizeBytes,
                        total = file.sizeBytes,
                        stage = PreviewFetchStage.READING
                    )
                )
            }
            send(fromLocal(file, cached.absolutePath))
        }
    }
        .catch { failure ->
            // vc244: a superseded/cancelled fetch is not a failure
            // the live collector should see as Failed. fetchToCache
            // re-parks superseded fetches itself; anything reaching
            // here as cancellation is the collector leaving.
            if (failure is kotlinx.coroutines.CancellationException ||
                failure is PreviewFetchSupersededException
            ) {
                throw failure
            }
            SafeLog.w(TAG, "Preview failed", failure)
            emit(PreviewContent.Failed(Res.string.preview_fetch_failed, retryable = true))
        }
        .flowOn(dispatchers.io)

    private fun isZipFile(file: DriveFile): Boolean {
        // An EPUB/OOXML file is a ZIP container on the inside, and a stored or
        // Telegram-declared MIME of application/zip for one must NOT route it
        // to the archive browser: it is a document, exactly as the in-zip
        // route treats a same-named archive entry (vc183 item 4).
        if (isDocumentPreviewType(file.mimeType, file.name)) return false
        return file.mimeType == "application/zip" ||
            file.extension.equals("zip", ignoreCase = true) ||
            isCbzFile(file)
    }

    /** A CBZ is a ZIP of comic pages: it browses and extracts through the ZIP machinery. */
    private fun isCbzFile(file: DriveFile): Boolean =
        file.mimeType == "application/vnd.comicbook+zip" ||
            file.extension.equals("cbz", ignoreCase = true)

    /** A remote 7z (vc189): browsed from its online copy like a ZIP, labelled "7Z". */
    private fun isSevenZFile(file: DriveFile): Boolean =
        file.mimeType == "application/x-7z-compressed" ||
            file.extension.equals("7z", ignoreCase = true)

    private suspend fun remoteArchive(
        file: DriveFile,
        formatLabel: String? = null
    ): PreviewContent = try {
        val entries = remoteArchiveService.listEntries(file).map { entry ->
            ArchiveEntry(
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                compressedBytes = entry.compressedBytes,
                isDirectory = entry.isDirectory,
                modifiedAtMillis = entry.modifiedAtMillis,
                dataOffset = entry.localHeaderOffset
            )
        }
        PreviewContent.Archive(
            entries,
            formatLabel ?: if (isCbzFile(file)) "CBZ" else "ZIP",
            remote = true
        )
    } catch (failure: ArchiveException) {
        when (failure.kind) {
            ArchiveErrorKind.ENCRYPTED_FILE ->
                PreviewContent.Failed(Res.string.preview_archive_encrypted)
            ArchiveErrorKind.SPLIT_FILE ->
                PreviewContent.Failed(Res.string.preview_archive_split)
            ArchiveErrorKind.NO_REMOTE_COPY ->
                PreviewContent.Failed(Res.string.preview_no_copy_available)
            ArchiveErrorKind.NOT_A_ZIP ->
                PreviewContent.Failed(Res.string.preview_archive_not_zip)
            ArchiveErrorKind.MULTI_DISK ->
                PreviewContent.Failed(Res.string.preview_archive_multi_disk)
            ArchiveErrorKind.CORRUPT ->
                PreviewContent.Failed(Res.string.preview_archive_corrupt)
            else -> PreviewContent.Failed(
                Res.string.preview_archive_failed,
                messageText = failure.message
            )
        }
    } catch (failure: Exception) {
        SafeLog.w(TAG, "Could not list remote ZIP", failure)
        PreviewContent.Failed(Res.string.preview_archive_failed)
    }

    /**
     * Preview an arbitrary saved local file (vc181: a completed Transfers row
     * with no drive file id, e.g. an in-zip download). The mime/category are
     * derived from [displayName] alone, then the exact same local dispatch as
     * the Files preview runs. A stale path whose file was deleted fails
     * cleanly with [Res.string.preview_no_copy_available] instead of crashing
     * or hanging in a renderer.
     */
    fun resolveLocalPath(path: String, displayName: String): Flow<PreviewContent> = flow {
        emit(PreviewContent.Loading(name = displayName))
        if (!File(path).exists()) {
            emit(PreviewContent.Failed(Res.string.preview_no_copy_available))
            return@flow
        }
        val mimeType = MimeTypes.fromFileName(displayName)
        emit(
            fromLocal(
                mimeType = mimeType,
                category = FileCategory.fromMimeType(mimeType),
                fileName = displayName,
                path = path
            )
        )
    }
        .catch { failure ->
            SafeLog.w(TAG, "Local preview failed", failure)
            emit(PreviewContent.Failed(Res.string.preview_fetch_failed, retryable = true))
        }
        .flowOn(dispatchers.io)

    private suspend fun fromLocal(file: DriveFile, path: String): PreviewContent =
        fromLocal(
            mimeType = file.mimeType,
            category = file.category,
            fileName = file.name,
            path = path
        )

    // The dispatch itself is the pure [previewDispatch] seam below; this
    // function only maps each kind to its content builder.
    private suspend fun fromLocal(
        mimeType: String,
        category: FileCategory,
        fileName: String,
        path: String
    ): PreviewContent = when (previewDispatch(mimeType, category, fileName)) {
        PreviewDispatch.IMAGE -> PreviewContent.Image(File(path))
        PreviewDispatch.VIDEO -> PreviewContent.LocalMedia(path, isAudio = false)
        PreviewDispatch.AUDIO -> PreviewContent.LocalMedia(path, isAudio = true)
        PreviewDispatch.PDF -> PreviewContent.Pdf(path)
        PreviewDispatch.HTML -> readHtml(path)
        PreviewDispatch.DOCUMENT -> readDocumentText(path, mimeType, fileName)
        PreviewDispatch.TEXT -> readText(path, mimeType)
        PreviewDispatch.ARCHIVE -> readArchive(mimeType, path)
        PreviewDispatch.APK -> readApk(path)
        PreviewDispatch.UNSUPPORTED ->
            // X1 (vc186): a file no name/MIME signal classifies — above all an
            // extension-less README — still opens when its BYTES are plainly
            // text. The sniff is bounded (one head read) and conservative
            // (any NUL/control byte keeps the honest Unsupported page), so
            // genuinely typeless binaries are unchanged.
            if (looksLikeTextFile(path)) {
                readText(path, "text/plain")
            } else {
                PreviewContent.Unsupported(Res.string.preview_no_preview_for_type, path)
            }
    }

    /** Bounded head sniff for the typeless-file text fallback in [fromLocal]. */
    private fun looksLikeTextFile(path: String): Boolean = runCatching {
        val head = File(path).inputStream().use { stream ->
            val buffer = ByteArray(TEXT_SNIFF_BYTES)
            var read = 0
            while (read < buffer.size) {
                val count = stream.read(buffer, read, buffer.size - read)
                if (count <= 0) break
                read += count
            }
            buffer.copyOf(read)
        }
        com.drdisagree.teledrive.core.files.looksLikeText(head)
    }.getOrDefault(false)

    private fun readApk(path: String): PreviewContent = runCatching {
        val file = File(path)
        val iconBytes = ApkIconExtractor.extractIconBytes(file)
        if (iconBytes != null) {
            PreviewContent.Image(iconBytes)
        } else {
            PreviewContent.Unsupported(Res.string.preview_no_preview_for_type, path)
        }
    }.getOrElse { PreviewContent.Unsupported(Res.string.preview_no_preview_for_type, path) }

    /** Reads up to [limit] bytes of [path] as UTF-8 text; the flag marks a longer file. */
    private fun readTextBytes(path: String, limit: Int = TEXT_LIMIT): Pair<String, Boolean> {
        val target = File(path)
        val truncated = target.length() > limit
        val bytes = target.inputStream().use { stream ->
            val buffer = ByteArray(limit)
            var read = 0
            while (read < limit) {
                val count = stream.read(buffer, read, limit - read)
                if (count <= 0) break
                read += count
            }
            buffer.copyOf(read)
        }
        return String(bytes, Charsets.UTF_8) to truncated
    }

    private fun readText(path: String, mimeType: String): PreviewContent = runCatching {
        val (raw, truncated) = readTextBytes(path)
        PreviewContent.PlainText(
            com.drdisagree.teledrive.core.files.formatPreviewText(raw, mimeType),
            truncated
        )
    }.getOrElse { PreviewContent.Failed(Res.string.preview_read_failed, retryable = true) }

    /**
     * EPUB (Tier 1) and OOXML files extract to plain text on this IO flow. A DRM'd
     * EPUB gets its own honest message; an unparseable document keeps "Open with…".
     * Legacy .doc/.xls/.ppt never reach here — they are not OOXML and stay Unsupported.
     *
     * vc184 A1: the extraction receives the SAME [mimeType]/[fileName] pair the
     * dispatch above classified on. It previously re-derived the format from
     * the on-disk path's extension alone, so a correctly classified document
     * whose byte source carried a different (or no) extension — a synthesised
     * preview-cache name, a producer-named local copy — extracted as Failed
     * and landed on "No preview for this file type" even though the dispatch
     * had reached the document branch.
     */
    private fun readDocumentText(
        path: String,
        mimeType: String,
        fileName: String
    ): PreviewContent =
        when (val extraction = extractDocumentText(File(path), mimeType, fileName)) {
            is DocumentExtraction.Text ->
                PreviewContent.PlainText(extraction.text, extraction.truncated)
            DocumentExtraction.DrmProtected ->
                PreviewContent.Failed(Res.string.preview_epub_drm)
            DocumentExtraction.Failed ->
                PreviewContent.Unsupported(Res.string.preview_no_preview_for_type, path)
        }

    /**
     * HTML goes to the safe viewer as a raw string — no formatting transform applies.
     *
     * Round 3 A10: HTML gets its own read budget instead of the plain-text
     * [TEXT_LIMIT]. A real-world HTML page carries its CSS and scripts inline, so
     * 256 KiB cut a long checklist page off part-way down — the viewer faithfully
     * rendered everything it was handed, and everything past the cap never existed
     * as far as it was concerned. The budget is [HTML_PREVIEW_LIMIT] (10 MiB);
     * past it the viewer still shows the truncated notice via
     * [PreviewContent.Html.truncated] — a bounded read, never a refusal:
     * the page opens and shows everything up to the budget. (vc210: the
     * remote auto-fetch gate no longer caps HTML by size either, so a
     * larger remote HTML file is fetched whole and read at this budget,
     * exactly like a local one.)
     */
    private fun readHtml(path: String): PreviewContent = runCatching {
        val (raw, truncated) = readTextBytes(path, HTML_LIMIT)
        PreviewContent.Html(raw, truncated)
    }.getOrElse { PreviewContent.Failed(Res.string.preview_read_failed, retryable = true) }

    private suspend fun readLocalZip(path: String, format: String = "ZIP"): PreviewContent {
        // zip4j first, exactly as before: every archive it can list today keeps the
        // identical listing, including its timestamp handling.
        val zip4jListing = runCatching {
            ZipFile(path).fileHeaders.map { header ->
                ArchiveEntry(
                    name = header.fileName,
                    sizeBytes = header.uncompressedSize,
                    compressedBytes = header.compressedSize,
                    isDirectory = header.isDirectory,
                    // zip4j exposes the entry time as Java epoch millis; anything
                    // non-positive is "no timestamp" for sorting purposes.
                    modifiedAtMillis = header.lastModifiedTime.coerceAtLeast(0L)
                )
            }
        }.getOrNull()
        if (zip4jListing != null) {
            // vc241: honest cap — a huge local ZIP shows its first entries
            // with the truncation notice instead of building an unbounded
            // list (the ranged reader refuses past the same count).
            return PreviewContent.Archive(
                entries = zip4jListing.take(MAX_LOCAL_ARCHIVE_ENTRIES),
                format = format,
                truncated = zip4jListing.size > MAX_LOCAL_ARCHIVE_ENTRIES
            )
        }

        // Fallback to the app's own ranged reader. zip4j refuses to even LIST an
        // archive when any entry uses a compression method it does not implement —
        // it throws ZipException("Unknown compression method") while parsing the
        // central directory — even though the archive is perfectly valid. That hits
        // ZIPs containing Deflate64, BZip2, LZMA or PPMd entries, all of which
        // ZArchiver's 7-Zip engine offers when creating ZIP archives, so one such
        // entry used to make the whole archive unopenable here. ZipArchiveReader
        // records the method per entry and only refuses such an entry when it is
        // actually extracted, so the archive opens and its other entries stay usable.
        return try {
            PreviewContent.Archive(localZipEntriesViaReader(path), format)
        } catch (failure: ArchiveException) {
            when (failure.kind) {
                ArchiveErrorKind.NOT_A_ZIP ->
                    PreviewContent.Failed(Res.string.preview_archive_not_zip, retryable = true)
                ArchiveErrorKind.MULTI_DISK ->
                    PreviewContent.Failed(Res.string.preview_archive_multi_disk, retryable = true)
                ArchiveErrorKind.CORRUPT ->
                    PreviewContent.Failed(Res.string.preview_archive_corrupt, retryable = true)
                else -> PreviewContent.Failed(
                    Res.string.preview_archive_failed,
                    messageText = failure.message,
                    retryable = true
                )
            }
        } catch (failure: Exception) {
            SafeLog.w(TAG, "Could not list local ZIP", failure)
            PreviewContent.Failed(Res.string.preview_archive_failed, retryable = true)
        }
    }

    private suspend fun readArchive(mimeType: String, path: String): PreviewContent =
        when (mimeType) {
            "application/zip" -> readLocalZip(path)

            // A CBZ is listed by the exact ZIP listers (zip4j, then the app's own
            // reader); only the format label differs, which is what switches the
            // viewer to the comic pager sequence.
            "application/vnd.comicbook+zip" -> readLocalZip(path, format = "CBZ")

            // Listing delegates to the local readers (vc181 B10): the entries
            // produced are exactly the ones the open-coded listing produced,
            // and the same readers now also extract for preview/download.
            "application/x-7z-compressed" -> try {
                val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
                    .listListing(File(path))
                PreviewContent.Archive(
                    entries = listing.entries,
                    format = LocalArchiveFormat.SEVEN_Z.archiveLabel,
                    truncated = listing.truncated
                )
            } catch (failure: ArchiveException) {
                // vc241: name the true cause (password / unsupported codec /
                // corruption) instead of one generic failure, with Retry.
                PreviewContent.Failed(
                    Res.string.preview_archive_failed,
                    messageText = failure.message,
                    retryable = true
                )
            } catch (failure: Exception) {
                SafeLog.w(TAG, "Could not list local 7z", failure)
                PreviewContent.Failed(Res.string.preview_archive_failed, retryable = true)
            }

            "application/x-tar" -> readTar(path, compressed = false)
            "application/x-compressed-tar" -> readTar(path, compressed = true)

            else -> PreviewContent.Unsupported(Res.string.preview_only_zip, path)
        }

    private fun readTar(path: String, compressed: Boolean): PreviewContent = runCatching {
        val format = if (compressed) {
            LocalArchiveFormat.TAR_COMPRESSED
        } else {
            LocalArchiveFormat.TAR
        }
        val listing = localArchiveReader(format).listListing(File(path))
        PreviewContent.Archive(
            entries = listing.entries,
            format = format.archiveLabel,
            truncated = listing.truncated
        )
    }.getOrElse {
        SafeLog.w(TAG, "Could not read TAR archive metadata", it)
        PreviewContent.Failed(Res.string.preview_archive_failed, retryable = true)
    }

    /**
     * vc238 item 13: one foreground preview fetch at a time,
     * single-flighted per file (PreviewFetchGate). The gate scope is
     * the resolver's own so a joined fetch survives one collector
     * leaving; it is cancelled when the last interested collector
     * leaves, so a swiped-away page cannot wedge the next file.
     */
    private val fetchGate = PreviewFetchGate(
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + dispatchers.io
        )
    )

    private suspend fun fetchToCache(
        file: DriveFile,
        onProgress: suspend (PreviewFetchProgress) -> Unit
    ): File? {
        val previewDir = File(storagePaths.cacheDir, "previews").apply { mkdirs() }
        val target = File(previewDir, "${file.id}-${file.name}")
        if (target.exists() && target.length() > 0) {
            // A non-empty cache file is only reused when it is the WHOLE file:
            // a truncated copy left by an interrupted earlier fetch otherwise
            // stayed cached forever and every later preview extracted from
            // the wrong (short) content object — an EPUB whose container.xml
            // was cut off read as "No preview for this file type" and a DOCX
            // with a cut document.xml extracted to blank text (vc183 item 4).
            if (file.sizeBytes <= 0 || target.length() == file.sizeBytes) {
                cacheDao.touch(target.absolutePath, System.currentTimeMillis())
                return target
            }
            // A partial copy is deleted INSIDE the gate below, never
            // here: a second resolve for the same file arriving while
            // the first is mid-copy must not delete the file being
            // written (single-flight starts at the gate).
        }

        val remoteFileId = file.remoteFileId ?: return null
        // vc238 item 13: through the gate (one foreground fetch,
        // per-file single-flight) and the watchdog corridor
        // (managed -> direct fallback -> both-zero clear + retry ->
        // Failed). Before this, the raw managed flow was collected
        // with no bound: Progress(0) plus silence hung the preview
        // forever.
        // vc244 latest-wins: the first attempt is the page the user
        // just opened, so it supersedes any abandoned page's fetch.
        // If THIS page is then superseded by a newer one, it
        // re-parks behind the current fetch (latestWins = false,
        // QUEUED stage, never Failed) so swiping back finds it done
        // or running; the parked entry dies with this collector
        // (WhileSubscribed grace) if the user never returns.
        var latestWins = true
        while (true) {
            try {
                return fetchGate.run(
                    key = file.id,
                    totalBytes = file.sizeBytes,
                    onProgress = onProgress,
                    latestWins = latestWins
                ) { emitProgress ->
                // A joined/queued fetch may find the cache already filled
                // by the fetch it waited behind.
                if (target.exists() && target.length() > 0 &&
                    (file.sizeBytes <= 0 || target.length() == file.sizeBytes)
                ) {
                    cacheDao.touch(target.absolutePath, System.currentTimeMillis())
                    return@run target
                }
                // Partial copy from an interrupted fetch: remove it now,
                // inside the gate, before the corridor refills it.
                if (target.exists()) target.delete()
                val outcome = previewFetchWithWatchdog(
                    totalBytes = file.sizeBytes,
                    attempt = { managed ->
                        telegramClient.downloadDocument(
                            remoteFileId = remoteFileId,
                            chatId = if (managed) file.chatId else null,
                            messageId = if (managed) file.messageId else null,
                            // vc244: foreground page at top priority,
                            // managed and direct routes alike.
                            queuePriority = PREVIEW_FOREGROUND_QUEUE_PRIORITY
                        )
                    },
                    clearManaged = {
                        telegramClient.removeManagedDownload(
                            remoteFileId,
                            file.chatId,
                            file.messageId
                        )
                    },
                    onProgress = emitProgress
                )
                val tdlibPath = (outcome as? PreviewFetchOutcome.Completed)?.localPath
                val source = tdlibPath?.let(::File)?.takeIf { it.exists() }
                    ?: return@run null
                emitProgress(
                    PreviewFetchProgress(
                        stage = if (file.isEncrypted) {
                            PreviewFetchStage.DECRYPTING
                        } else {
                            PreviewFetchStage.COPYING
                        },
                        transferred = file.sizeBytes,
                        total = file.sizeBytes,
                        speedBytesPerSec = null,
                        elapsedMs = 0L
                    )
                )
                copyFetchedToCache(file, source, target, remoteFileId)
                }
            } catch (superseded: PreviewFetchSupersededException) {
                latestWins = false
                onProgress(
                    PreviewFetchProgress(
                        stage = PreviewFetchStage.QUEUED,
                        transferred = 0L,
                        total = file.sizeBytes,
                        speedBytesPerSec = null,
                        elapsedMs = 0L
                    )
                )
            }
        }
    }

    private suspend fun copyFetchedToCache(
        file: DriveFile,
        source: File,
        target: File,
        remoteFileId: String
    ): File? {
        val success = runCatching {
            if (file.isEncrypted) {
                val key = wrappedKeyRepository.get(CryptoKeys.CONTENT)
                    ?: error("Encryption key missing")
                source.inputStream().buffered().use { input ->
                    target.outputStream().buffered().use { output ->
                        streamCrypto.decryptStream(key, input, output)
                    }
                }
            } else {
                source.copyTo(target, overwrite = true)
            }
        }.isSuccess

        if (!success) {
            target.delete()
            return null
        }
        runCatching { telegramClient.deleteLocalCopy(file.remoteFileId ?: return@runCatching) }
        val now = System.currentTimeMillis()
        cacheDao.upsert(
            CacheEntryEntity(
                path = target.absolutePath,
                fileId = file.id,
                type = CacheEntryType.PREVIEW,
                sizeBytes = target.length(),
                encrypted = false,
                createdAt = now,
                lastAccessAt = now
            )
        )
        return target
    }

    companion object {
        private const val TAG = "PreviewContent"

        /**
         * Largest text read into the viewer as one string: 32 MiB
         * (vc210, raised from 256 KiB). This is a bounded READ, not a
         * size refusal: a larger text file still opens, showing the
         * first 32 MiB with the truncated notice. The wall it protects
         * is real — [PreviewContent.PlainText] carries the whole text
         * as a single String (≈2 bytes/char on the JVM, plus the
         * pretty-print and chunk copies), so the read must stop
         * somewhere a phone heap (largeHeap is on) can hold several
         * copies. Layout is no longer the constraint: vc209's chunked
         * large-text renderer (LargeTextPreview) lays out bounded
         * chunks in a LazyColumn, so 32 MiB renders progressively.
         * Public only so host tests can pin the value.
         */
        const val TEXT_LIMIT = 32 * 1024 * 1024

        /** Head size for the typeless-file text sniff (X1): one small read, never the whole file. */
        private const val TEXT_SNIFF_BYTES = 8 * 1024
        /**
         * Largest HTML document read whole for the viewer: 10 MiB.
         * Like [TEXT_LIMIT] this bounds the in-memory read (the viewer
         * carries the page as one String), never the file: a larger
         * HTML file opens truncated with its notice. Public only so
         * host tests can pin the value.
         */
        const val HTML_PREVIEW_LIMIT = 10L * 1024 * 1024

        private const val HTML_LIMIT = 10 * 1024 * 1024

        /** vc241: local listing cap, ranged-ZIP-reader parity (200k). */
        private const val MAX_LOCAL_ARCHIVE_ENTRIES = 200_000
    }
}

/** The viewer a normal-route local file is dispatched to (see [previewDispatch]). */
enum class PreviewDispatch {
    IMAGE, VIDEO, AUDIO, PDF, HTML, DOCUMENT, TEXT, ARCHIVE, APK, UNSUPPORTED
}

/**
 * Whether a file is an EPUB/OOXML document for preview purposes, by its stored
 * MIME **or by its file name** — the same name-based classification the in-zip
 * route has always used (`archiveEntryTapAction` keys off
 * `MimeTypes.fromFileName(entry.name)` alone).
 *
 * vc183 item 4: the normal route previously trusted the stored MIME alone,
 * but that MIME is not reliable for these formats — `MimeTypes.resolve`
 * prefers a declared MIME over the filename, and EPUB/OOXML are ZIP
 * containers, so a Telegram- or client-declared `application/zip` (or another
 * container-ish value) is exactly what such a file can carry. With the stored
 * MIME alone, the normal dispatch then sent the file to the archive branch
 * (or to Unsupported) and the document viewer was never reached, while the
 * identical file inside a ZIP — classified by name — previewed fine.
 */
fun isDocumentPreviewType(mimeType: String, fileName: String): Boolean {
    if (MimeTypes.isEpub(mimeType) || MimeTypes.isOoxml(mimeType)) return true
    val byName = MimeTypes.fromFileName(fileName)
    return MimeTypes.isEpub(byName) || MimeTypes.isOoxml(byName)
}

/**
 * The normal-route preview dispatch, pure so host tests can pin it.
 *
 * Branch order: image -> video -> audio -> pdf -> html -> document -> text ->
 * archive -> apk -> unsupported. The DOCUMENT branch deliberately sits
 * BEFORE text and archive (vc183 item 4): an EPUB's MIME ends in `+zip` and
 * an OOXML file is a ZIP of XML, so under the old order (text -> archive ->
 * document) any stored MIME that read as text or archive captured the file
 * first and the document branch was unreachable for it — a remote EPUB
 * landed on "No preview for this file type" and a DOCX that was captured by
 * the text branch (or extracted to an empty string) opened blank. Every
 * other type keeps its original relative order and outcome: a real `.zip`
 * (name-derived MIME `application/zip`, not a document type) still archives,
 * a CBZ still archives, and legacy `.doc`/`.xls`/`.ppt` are not OOXML and
 * stay unsupported.
 */
fun previewDispatch(
    mimeType: String,
    category: FileCategory,
    fileName: String
): PreviewDispatch = when {
    MimeTypes.isImage(mimeType) || category == FileCategory.IMAGE -> PreviewDispatch.IMAGE
    MimeTypes.isVideo(mimeType) || category == FileCategory.VIDEO -> PreviewDispatch.VIDEO
    MimeTypes.isAudio(mimeType) || category == FileCategory.AUDIO -> PreviewDispatch.AUDIO
    MimeTypes.isPdf(mimeType) -> PreviewDispatch.PDF
    MimeTypes.isHtml(mimeType) || MimeTypes.isHtml(MimeTypes.fromFileName(fileName)) ->
        PreviewDispatch.HTML
    isDocumentPreviewType(mimeType, fileName) -> PreviewDispatch.DOCUMENT
    // X1 (vc186): the TEXT branch also trusts the file NAME, like the
    // document branch above learned to in vc183 — a .txt/.md whose stored
    // MIME is generic (a common Telegram/SAF declared value) is still text.
    // Extension-less names stay UNSUPPORTED here on purpose: only the
    // byte sniff in fromLocal may promote those, never a guess.
    MimeTypes.isText(mimeType) || MimeTypes.isText(MimeTypes.fromFileName(fileName)) ->
        PreviewDispatch.TEXT
    MimeTypes.isArchive(mimeType) || category == FileCategory.ARCHIVE -> PreviewDispatch.ARCHIVE
    MimeTypes.isApk(mimeType, fileName) -> PreviewDispatch.APK
    else -> PreviewDispatch.UNSUPPORTED
}

/**
 * Whether a remote-only file is fetched automatically on open instead of
 * showing the Download-to-view gate (PreviewContent.RequiresDownload).
 *
 * vc210 (Notes 21 + 10a): the decision is by TYPE only — size no longer
 * gates any viewable type. The pre-vc210 caps (10 MiB images/text/APK,
 * 50 MiB PDF, 20 MiB EPUB/OOXML, mirroring the old in-zip caps) refused
 * remote copies of files that open without any size check from a local
 * copy, and they bounced Transfers' "View in Pranto Drive" for a
 * just-uploaded large image into this gate. Each viewable type's cost
 * is bounded by its viewer, not by the file's byte size:
 *  - images decode through Coil/Telephoto, downsampled to the display
 *    size — file bytes never become a full-size bitmap;
 *  - PDFs render page-at-a-time from the fetched file (the PdfPreview
 *    page/tile caches carry their own byte budgets);
 *  - EPUB/OOXML extraction output is already char-capped
 *    (DOCUMENT_TEXT_MAX_CHARS / EPUB_TEXT_MAX_CHARS);
 *  - text is read through the bounded [PreviewContentResolver.TEXT_LIMIT]
 *    read and rendered by vc209's chunked large-text renderer;
 *  - vc235 item 14: APK/XAPK are NOT auto-fetched. Their "preview" is only
 *    an icon, and fetching a 182 MB package to show that icon huge was the
 *    reported bug. They show the kind card (item 13) instantly from
 *    metadata; Download is his explicit tap. A local APK still previews.
 * The fetch itself reports DownloadProgress, so a very large file opens
 * slowly rather than not at all. Types with no viewer (and media, which
 * is streamed or gated by its own earlier route in resolve()) still
 * return false, exactly as before. [sizeBytes] is kept in the signature
 * for the existing call site and host tests; it no longer decides.
 * Pure and side-effect free so host tests can pin the type matrix.
 */
fun isAutoFetchable(
    mimeType: String,
    category: FileCategory,
    fileName: String,
    sizeBytes: Long
): Boolean =
    MimeTypes.isImage(mimeType) ||
        category == FileCategory.IMAGE ||
        MimeTypes.isText(mimeType) ||
        MimeTypes.isText(MimeTypes.fromFileName(fileName)) ||
        MimeTypes.isPdf(mimeType) ||
        isDocumentPreviewType(mimeType, fileName)

/**
 * Lists a local ZIP file with the app's own ranged [ZipArchiveReader] over a
 * [LocalFileByteSource], instead of zip4j. Only the file tail and the central
 * directory are read, so even a very large archive lists fast. Unlike zip4j, the
 * reader does not reject an archive over an entry's compression method: the
 * method is recorded per entry and only an actual extraction of an unsupported
 * entry is refused (with the specific unsupported-method message). Throws
 * [ArchiveException] with the same kinds the remote listing path produces.
 */
suspend fun localZipEntriesViaReader(path: String): List<ArchiveEntry> {
    val source = BufferedMediaByteSource(LocalFileByteSource(File(path)))
    try {
        return ZipArchiveReader(source).entries().map { entry ->
            ArchiveEntry(
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                compressedBytes = entry.compressedBytes,
                isDirectory = entry.isDirectory,
                modifiedAtMillis = entry.modifiedAtMillis,
                dataOffset = entry.localHeaderOffset
            )
        }
    } finally {
        source.close()
    }
}
