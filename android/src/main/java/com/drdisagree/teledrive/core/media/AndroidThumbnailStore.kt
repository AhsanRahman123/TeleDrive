package com.drdisagree.teledrive.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.Urls
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailPolicyDao
import com.drdisagree.teledrive.data.local.dao.ThumbnailJobDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailPolicyEntity
import com.drdisagree.teledrive.data.local.entity.ThumbnailJobEntity
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.thumbnailWorkerCount
import com.drdisagree.teledrive.domain.model.ThumbnailPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onJoin
import kotlinx.coroutines.coroutineScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking

/**
 * Cache files are sealed when thumbnail encryption is on, so private media never sits readable in
 * the cache.
 */
class AndroidThumbnailStore(
    private val context: Context,
    private val fileDao: FileDao,
    private val thumbnailDao: ThumbnailDao,
    private val telegramClient: TelegramClient,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val settingsRepository: SettingsRepository,
    private val thumbnailPolicyDao: ThumbnailPolicyDao,
    private val thumbnailJobDao: ThumbnailJobDao
) : ThumbnailStore {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // vc244 slice B: priority lanes + per-file single-flight replace
    // the shared FIFO Semaphore(3). Visible tiles (on-demand) jump
    // queued background/upload work; remote fetches are deadline-
    // bounded inside generate().
    // vc278 Note 51: parallel generation (was serial 1: "107 waiting,
    // 1 generating"). Workers below feed this gate; on-demand tiles
    // still jump the background lane inside it.
    private val workerCount =
        thumbnailWorkerCount(Runtime.getRuntime().availableProcessors())
    private val generationGate =
        ThumbnailGenerationGate(permits = workerCount + 2, scope = jobScope)
    // Running background workers by fileId, so pause/cancel of one
    // item actually stops its generation (they were no-ops before).
    private val activeWorkers =
        java.util.concurrent.ConcurrentHashMap<String, Job>()

    // vc235 item 18: kinds that cannot produce a thumbnail must not retry a
    // ranged fetch on every tile bind. Proven no-thumbnail failures rest
    // for an hour in memory; an explicit generateNow (Thumbnail Manager)
    // always retries. vc244: a remote-fetch TIMEOUT never rests.
    private val failureRest = ThumbnailFailureRest()

    // Background timeouts reschedule with backoff instead of burning
    // one of the job's durable attempts (see ThumbnailTimeoutBackoff).
    private val timeoutBackoff = ThumbnailTimeoutBackoff()
    private val jobWakeups = Channel<Unit>(Channel.CONFLATED)

    // Global queue pause (C1): mirrors DesktopThumbnailStore. The durable truth is the
    // thumbnail_policies QUEUE/GLOBAL/PAUSED row checked via isQueuePaused(); this flag
    // additionally lets pauseAllJobs() stop the loop without waiting for the next fetch.
    @Volatile
    private var schedulingPaused = false
    private val _activeJobs = MutableStateFlow<Set<String>>(emptySet())
    private val consumerLock = Any()
    private var queueConsumer: Job? = null

    init {
        ensureQueueConsumer()
        jobWakeups.trySend(Unit)
    }

    private fun ensureQueueConsumer() {
        synchronized(consumerLock) {
            if (queueConsumer?.isActive == true) return
            queueConsumer = jobScope.launch {
                for (ignored in jobWakeups) processPendingJobs()
            }
        }
    }

    override fun observeActiveJobs(): Flow<Set<String>> = _activeJobs.asStateFlow()

    override suspend fun pauseAllJobs() {
        schedulingPaused = true
        // Stop the loop promptly instead of letting it fetch the next job, and wait for
        // the in-flight generation to unwind (Desktop joins its cancelled jobs the same
        // way) so callers can safely touch the cache afterwards. The job row being
        // generated stays queued and is retried when the queue resumes.
        val consumer = synchronized(consumerLock) { queueConsumer }
        consumer?.cancel()
        consumer?.join()
    }

    override suspend fun resumeQueue() {
        schedulingPaused = false
        ensureQueueConsumer()
        jobWakeups.trySend(Unit)
    }

    override suspend fun pauseJobs(fileIds: List<String>) {
        // The pause policy row (written by the repository) keeps the
        // job out of nextReady; cancelling the worker stops the
        // generation already running. The row stays queued.
        fileIds.forEach { activeWorkers[it]?.cancel() }
    }

    override suspend fun cancelJobs(fileIds: List<String>) {
        // Repository already deleted the durable rows; stop any
        // generation still running for them.
        fileIds.forEach { activeWorkers[it]?.cancel() }
    }

    override suspend fun cancelAllJobs() {
        activeWorkers.values.forEach { it.cancel() }
    }

    override suspend fun retryJobs(fileIds: List<String>) {
        // Rows were reset in the database by the caller; just wake the loop so it
        // re-evaluates the queue (it may have exited while the queue was empty).
        jobWakeups.trySend(Unit)
    }

    override suspend fun thumbnailBytes(fileId: String): ByteArray? {
        if (!settingsRepository.preferences.first().linkPreviews && isNote(fileId)) {
            thumbnailDao.delete(fileId)
            return null
        }
        readCachedThumbnail(fileId)?.let { return it }
        // On-demand generation follows the official app: a file with no explicit
        // thumbnail policy generates (and caches) its thumbnail the first time it
        // is shown. Only an explicit MANUAL_ONLY rule — set by the user in the
        // Thumbnail Manager for this file or an ancestor folder — suppresses
        // automatic generation; generateNow() remains available for those files.
        // Files that arrived by sync have no policy row at all, and treating
        // "no rule" as MANUAL_ONLY left them on the placeholder icon forever.
        val resolvedPolicy = thumbnailPolicyDao.effectivePolicy(fileId)
            ?.let { runCatching { ThumbnailPolicy.valueOf(it) }.getOrNull() }
        if (resolvedPolicy == ThumbnailPolicy.MANUAL_ONLY) return null
        if (failureRest.isResting(fileId, System.currentTimeMillis())) {
            return null
        }
        return generationGate.run(fileId, ThumbnailLane.ON_DEMAND) {
            generate(fileId)
        }.bytesOrNull()
    }

    override suspend fun generateNow(fileId: String): ByteArray? {
        if (!settingsRepository.preferences.first().linkPreviews && isNote(fileId)) {
            return null
        }
        readCachedThumbnail(fileId)?.let { return it }
        return generationGate.run(fileId, ThumbnailLane.ON_DEMAND) {
            generate(fileId)
        }.bytesOrNull()
    }

    override suspend fun enqueueAfterUpload(fileId: String) {
        val inherited = thumbnailPolicyDao.effectivePolicy(fileId)
            ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
        if (inherited == ThumbnailPolicy.MANUAL_ONLY) return
        val now = System.currentTimeMillis()
        thumbnailPolicyDao.upsert(
            ThumbnailPolicyEntity(
                targetType = TARGET_FILE,
                targetId = fileId,
                policy = ThumbnailPolicy.AUTOMATIC.name,
                changedAt = now
            )
        )
        thumbnailJobDao.enqueue(
            ThumbnailJobEntity(fileId = fileId, queuedAt = now, force = false)
        )
        jobWakeups.trySend(Unit)
    }

    override suspend fun enqueueManual(fileId: String) {
        thumbnailJobDao.enqueue(
            ThumbnailJobEntity(
                fileId = fileId,
                queuedAt = System.currentTimeMillis(),
                force = true
            )
        )
        jobWakeups.trySend(Unit)
    }

    override suspend fun enqueueManual(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val timestamp = System.currentTimeMillis()
        fileIds.distinct().chunked(JOB_INSERT_BATCH_SIZE).forEach { batch ->
            thumbnailJobDao.enqueue(
                batch.map { id ->
                    ThumbnailJobEntity(
                        fileId = id,
                        queuedAt = timestamp,
                        force = true
                    )
                }
            )
            jobWakeups.trySend(Unit)
        }
    }

    override suspend fun enqueueAutomatic(fileId: String) {
        thumbnailJobDao.enqueue(
            ThumbnailJobEntity(
                fileId = fileId,
                queuedAt = System.currentTimeMillis(),
                force = false
            )
        )
        jobWakeups.trySend(Unit)
    }

    override suspend fun enqueueAutomatic(fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val timestamp = System.currentTimeMillis()
        fileIds.distinct().chunked(JOB_INSERT_BATCH_SIZE).forEach { batch ->
            thumbnailJobDao.enqueue(
                batch.map { id ->
                    ThumbnailJobEntity(
                        fileId = id,
                        queuedAt = timestamp,
                        force = false
                    )
                }
            )
            jobWakeups.trySend(Unit)
        }
    }

    private suspend fun processPendingJobs() = coroutineScope {
        // vc278 Note 51: up to workerCount jobs generate at once and
        // the queue count visibly drops. The old loop took nextReady(1)
        // and awaited it — serial however large the queue, and one
        // slow remote fetch froze all 107 behind it.
        while (true) {
            if (schedulingPaused || thumbnailPolicyDao.isQueuePaused()) {
                activeWorkers.values.forEach { it.cancel() }
                return@coroutineScope
            }
            val freeSlots = workerCount - activeWorkers.size
            if (freeSlots > 0) {
                val now = System.currentTimeMillis()
                val ready = thumbnailJobDao.nextReady(
                    workerCount * 4, now, MAX_BACKGROUND_ATTEMPTS
                ).filter { !activeWorkers.containsKey(it.fileId) }
                if (ready.isEmpty() && activeWorkers.isEmpty()) {
                    val nextAttemptAt =
                        thumbnailJobDao.nextQueuedAt(MAX_BACKGROUND_ATTEMPTS)
                            ?: return@coroutineScope
                    delay(
                        (nextAttemptAt - System.currentTimeMillis())
                            .coerceIn(1L, BACKGROUND_RETRY_DELAY_MS)
                    )
                    continue
                }
                for (job in ready.take(freeSlots)) {
                    lateinit var worker: Job
                    worker = launch {
                        try {
                            processOneJob(job)
                        } catch (cancelled: CancellationException) {
                            // Pause/cancel of this item, or pause-all:
                            // the durable row stays for resume, unless
                            // cancel already deleted it.
                            throw cancelled
                        } finally {
                            activeWorkers.remove(job.fileId, worker)
                            _activeJobs.update { it - job.fileId }
                            jobWakeups.trySend(Unit)
                        }
                    }
                    activeWorkers[job.fileId] = worker
                    // A worker that finished before registration still
                    // unregisters (invokeOnCompletion fires at once).
                    worker.invokeOnCompletion {
                        activeWorkers.remove(job.fileId, worker)
                    }
                }
            }
            if (activeWorkers.isEmpty()) {
                // Everything ready was skipped inside processOneJob
                // synchronously-fast; avoid a busy spin.
                delay(50L)
            } else {
                // Wait for at least one worker to finish, then refill.
                val snapshot = activeWorkers.values.toList()
                kotlinx.coroutines.selects.select {
                    snapshot.forEach { worker ->
                        worker.onJoin { }
                    }
                }
            }
        }
    }

    private suspend fun processOneJob(job: ThumbnailJobEntity) {
        val entity = fileDao.byId(job.fileId)
        if (entity == null || entity.trashedAt != null) {
            thumbnailJobDao.delete(job.fileId)
            return
        }
        val cached = thumbnailDao.byFileId(job.fileId)?.let { File(it.path).exists() } == true
        if (cached || (!job.force && effectivePolicy(job.fileId) != ThumbnailPolicy.AUTOMATIC)) {
            thumbnailJobDao.delete(job.fileId)
            return
        }
        _activeJobs.update { it + job.fileId }
        val result = try {
            generationGate.run(job.fileId, ThumbnailLane.BACKGROUND) {
                generate(job.fileId)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ThumbnailGenerateResult.NoThumbnail
        }
        if (result is ThumbnailGenerateResult.Bytes) {
            timeoutBackoff.clear(job.fileId)
            thumbnailJobDao.delete(job.fileId)
            return
        }
        if (result == ThumbnailGenerateResult.TimedOut) {
            val backoffMs = timeoutBackoff.onTimeout(job.fileId)
            if (backoffMs != null) {
                thumbnailJobDao.reschedule(
                    job.fileId,
                    System.currentTimeMillis() + backoffMs
                )
                return
            }
        }
        val retryAt = System.currentTimeMillis() + BACKGROUND_RETRY_DELAY_MS
        thumbnailJobDao.recordAttempt(job.fileId, retryAt)
        if (job.attempts + 1 >= MAX_BACKGROUND_ATTEMPTS) {
            timeoutBackoff.clear(job.fileId)
            thumbnailJobDao.delete(job.fileId)
        }
    }

    private suspend fun readCachedThumbnail(fileId: String): ByteArray? {
        val cached = thumbnailDao.byFileId(fileId) ?: return null
        val file = File(cached.path)
        if (!file.exists()) {
            thumbnailDao.delete(fileId)
            return null
        }
        val now = System.currentTimeMillis()
        if (now - cached.lastAccessAt >= LRU_TOUCH_INTERVAL_MS) {
            thumbnailDao.touch(fileId, now)
        }
        val raw = file.readBytes()
        return if (cached.encrypted) {
            runCatching { streamCrypto.decryptBytes(thumbnailKey(), raw) }.getOrNull()
        } else raw
    }

    private suspend fun effectivePolicy(fileId: String): ThumbnailPolicy =
        thumbnailPolicyDao.effectivePolicy(fileId)
            ?.let { runCatching { ThumbnailPolicy.valueOf(it) }.getOrNull() }
            ?: ThumbnailPolicy.MANUAL_ONLY

    override suspend fun cacheUploadedThumbnail(
        fileId: String,
        temporaryPath: String
    ): Boolean {
        val existing = thumbnailDao.byFileId(fileId)
        if (existing != null) {
            if (File(existing.path).exists()) return true
            thumbnailDao.delete(fileId)
        }

        val inherited = thumbnailPolicyDao.effectivePolicy(fileId)
            ?.let { stored -> runCatching { ThumbnailPolicy.valueOf(stored) }.getOrNull() }
        if (inherited == ThumbnailPolicy.MANUAL_ONLY) return false

        val temporary = File(temporaryPath)
        if (!temporary.isFile || temporary.length() == 0L) return false
        val jpegBytes = runCatching { temporary.readBytes() }.getOrNull() ?: return false
        val encrypt = settingsRepository.preferences.first().encryptThumbnails
        val stored = if (encrypt) {
            streamCrypto.encryptBytes(thumbnailKey(), jpegBytes)
        } else jpegBytes
        val dir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
        val target = File(dir, "$fileId.thumb")
        if (!runCatching { target.writeBytes(stored) }.isSuccess) return false

        val now = System.currentTimeMillis()
        thumbnailDao.upsert(
            ThumbnailEntity(
                fileId = fileId,
                path = target.absolutePath,
                encrypted = encrypt,
                width = MAX_DIMENSION,
                height = MAX_DIMENSION,
                sizeBytes = stored.size.toLong(),
                generatedAt = now,
                lastAccessAt = now
            )
        )
        thumbnailPolicyDao.upsert(
            ThumbnailPolicyEntity(
                targetType = TARGET_FILE,
                targetId = fileId,
                policy = ThumbnailPolicy.AUTOMATIC.name,
                changedAt = now
            )
        )
        ThumbnailChangeNotifier.notifyChanged(fileId, stored.size.toLong(), now, encrypt)
        return true
    }

    override suspend fun uploadThumbnailFile(fileId: String): File? {
        if (!settingsRepository.preferences.first().linkPreviews && isNote(fileId)) return null
        // vc189 Note 17 §5.1.4: thumbnail generation is decoration — a throw
        // from generate() (e.g. APK icon decoding) must degrade to "no
        // thumbnail", never escape into the executor's preparation zone and
        // kill the upload. Cancellation still propagates.
        val bytes = readCachedThumbnail(fileId)
            ?: try {
                // Upload decoration is background lane, and its
                // no-cache generation single-flights separately from
                // a caching generation for the same file.
                generationGate.run("$fileId#upload", ThumbnailLane.BACKGROUND) {
                    generate(fileId, cacheResult = false)
                }.bytesOrNull()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                com.drdisagree.teledrive.core.common.SafeLog.w(
                    "AndroidThumbnailStore",
                    "Upload thumbnail generation failed for $fileId; uploading without one.",
                    error
                )
                null
            }
            ?: return null
        val dir = File(context.cacheDir, "upload-thumbs").apply { mkdirs() }
        val target = File(dir, "$fileId.jpg")
        return runCatching {
            target.writeBytes(bytes)
            target
        }.getOrNull()
    }

    private suspend fun isNote(fileId: String): Boolean =
        fileDao.byId(fileId)?.let { MimeTypes.isText(it.mimeType) } == true

    private suspend fun generate(
        fileId: String,
        cacheResult: Boolean = true
    ): ThumbnailGenerateResult {
        val entity = fileDao.byId(fileId) ?: return ThumbnailGenerateResult.NoThumbnail
        var timedOut = false
        // One remote budget for the whole generation: ranged reads,
        // link preview and the icon/Telegram fallback share it, so
        // a permit is never held for stacked remote waits.
        val remoteDeadlineAtMs =
            System.currentTimeMillis() + THUMBNAIL_REMOTE_DEADLINE_MS
        val bitmap = entity.localPath?.let { path ->
            val file = File(path)
            when {
                !file.exists() -> null
                MimeTypes.isText(entity.mimeType) -> {
                    when (val link = linkThumbnail(file, remoteDeadlineAtMs)) {
                        is ThumbnailDeadlineResult.Found -> link.value
                        ThumbnailDeadlineResult.Missing -> decodeTextPreview(file)
                        ThumbnailDeadlineResult.TimedOut -> {
                            // The link fetch timed out; the local
                            // text preview is still an honest thumb.
                            decodeTextPreview(file).also {
                                if (it == null) timedOut = true
                            }
                        }
                    }
                }
                else -> decodeThumbnail(file, entity.mimeType)
            }
        } ?: when (val ranged = remoteRangedBitmap(entity, remoteDeadlineAtMs)) {
            is ThumbnailDeadlineResult.Found -> ranged.value
            ThumbnailDeadlineResult.Missing -> null
            ThumbnailDeadlineResult.TimedOut -> {
                timedOut = true
                null
            }
        }

        val jpegBytes = if (bitmap != null) {
            ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
                bitmap.recycle()
                output.toByteArray()
            }
        } else {
            // One deadline for the whole remote fallback (icon, then
            // Telegram's thumbnail), so a permit is never held for
            // two stacked remote waits.
            when (
                val remote = withThumbnailRemoteDeadline(
                    (remoteDeadlineAtMs - System.currentTimeMillis())
                        .coerceAtLeast(1L)
                ) {
                    val iconFileId = entity.iconFileId
                    if (iconFileId != null) {
                        fetchIconBytes(entity, iconFileId)
                            ?: fetchRemoteThumbnail(entity)
                    } else {
                        fetchRemoteThumbnail(entity)
                    }
                }
            ) {
                is ThumbnailDeadlineResult.Found -> remote.value
                ThumbnailDeadlineResult.Missing -> null
                ThumbnailDeadlineResult.TimedOut -> {
                    timedOut = true
                    null
                }
            }
        } ?: run {
            val result = if (timedOut) {
                ThumbnailGenerateResult.TimedOut
            } else {
                ThumbnailGenerateResult.NoThumbnail
            }
            // Only a proven no-thumbnail rests for an hour.
            failureRest.record(fileId, result, System.currentTimeMillis())
            return result
        }
        failureRest.record(
            fileId,
            ThumbnailGenerateResult.Bytes(jpegBytes),
            System.currentTimeMillis()
        )

        if (cacheResult) {
            val encrypt = settingsRepository.preferences.first().encryptThumbnails
            val stored = if (encrypt) {
                streamCrypto.encryptBytes(thumbnailKey(), jpegBytes)
            } else jpegBytes

            val dir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
            val target = File(dir, "$fileId.thumb")
            runCatching { target.writeBytes(stored) }
                .onFailure { return ThumbnailGenerateResult.Bytes(jpegBytes) }

            val now = System.currentTimeMillis()
            thumbnailDao.upsert(
                ThumbnailEntity(
                    fileId = fileId,
                    path = target.absolutePath,
                    encrypted = encrypt,
                    width = MAX_DIMENSION,
                    height = MAX_DIMENSION,
                    sizeBytes = stored.size.toLong(),
                    generatedAt = now,
                    lastAccessAt = now
                )
            )
            ThumbnailChangeNotifier.notifyChanged(fileId, stored.size.toLong(), now, encrypt)
        }
        return ThumbnailGenerateResult.Bytes(jpegBytes)
    }

    private suspend fun linkThumbnail(
        file: File,
        deadlineAtMs: Long
    ): ThumbnailDeadlineResult<Bitmap> {
        if (file.length() > LINK_NOTE_LIMIT) return ThumbnailDeadlineResult.Missing
        if (!settingsRepository.preferences.first().linkPreviews) {
            return ThumbnailDeadlineResult.Missing
        }
        val url = Urls.sole(file.readText()) ?: return ThumbnailDeadlineResult.Missing
        return withThumbnailRemoteDeadline(
            (deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
        ) {
            val imagePath = telegramClient
                .linkPreview(Urls.normalize(url), withImage = true)
                ?.imagePath
            imagePath?.let { File(it).takeIf { f -> f.exists() } }
                ?.let(::decodeImageThumbnail)
        }
    }

    private fun decodeThumbnail(file: File, mimeType: String): Bitmap? = runCatching {
        when {
            MimeTypes.isImage(mimeType) -> decodeImageThumbnail(file)
            MimeTypes.isVideo(mimeType) -> decodeVideoThumbnail(file)
            // vc189 (Note 36): audio files thumbnail from their EMBEDDED
            // COVER ART, through this same generator — same queue, same
            // cache, same lifecycle (generate once, persist, cleared from
            // Free up space -> Thumbnails) as every other kind. No embedded
            // art -> null -> the row keeps its proper audio placeholder;
            // a picture is never fabricated.
            MimeTypes.isAudio(mimeType) -> decodeAudioArtwork(file)
            MimeTypes.isApk(mimeType, file.name) -> decodeApkIcon(file)
            MimeTypes.isPdf(mimeType) ||
                file.name.endsWith(".pdf", ignoreCase = true) -> decodePdfFirstPage(file)
            MimeTypes.isArchive(mimeType) ||
                file.name.endsWith(".cbz", ignoreCase = true) ||
                file.name.endsWith(".zip", ignoreCase = true) ||
                file.name.endsWith(".xapk", ignoreCase = true) ->
                decodeArchiveCover(file)
            else -> null
        }
    }.getOrNull()

    /**
     * The embedded cover art of a local audio file (vc189, Note 36), via
     * the platform metadata retriever on the local file — the local-file
     * route the sections' generator already uses for video frames. The
     * picture bytes are decoded as-is; the caller's JPEG write and the
     * manager's size accounting treat them like any other thumbnail.
     */
    private fun decodeAudioArtwork(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.embeddedPicture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (failure: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeApkIcon(file: File): Bitmap? {
        val bitmapFromPm = runCatching {
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(file.absolutePath, 0)
            val appInfo = info?.applicationInfo
            if (appInfo != null) {
                appInfo.sourceDir = file.absolutePath
                appInfo.publicSourceDir = file.absolutePath
                val drawable = appInfo.loadIcon(pm)
                if (drawable != null) {
                    return@runCatching drawableToBitmap(drawable)
                }
            }
            null
        }.getOrNull()

        if (bitmapFromPm != null) return bitmapFromPm

        val bytes = ApkIconExtractor.extractIconBytes(file) ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else MAX_DIMENSION
        val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else MAX_DIMENSION
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun decodeImageThumbnail(file: File): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createImageThumbnail(file, Size(MAX_DIMENSION, MAX_DIMENSION), null)
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val sample = maxOf(
                1,
                maxOf(options.outWidth, options.outHeight) / MAX_DIMENSION
            )
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }

    private fun decodeVideoThumbnail(file: File): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createVideoThumbnail(file, Size(MAX_DIMENSION, MAX_DIMENSION), null)
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.frameAtTime
            } finally {
                retriever.release()
            }
        }

    /** vc235 item 18: PDF first page, rendered page-at-a-time, capped. */
    private fun decodePdfFirstPage(file: File): Bitmap? {
        val descriptor = ParcelFileDescriptor.open(
            file, ParcelFileDescriptor.MODE_READ_ONLY
        )
        return try {
            val renderer = PdfRenderer(descriptor)
            try {
                if (renderer.pageCount == 0) return null
                val page = renderer.openPage(0)
                try {
                    val scale = MAX_DIMENSION.toFloat() /
                        maxOf(page.width, page.height).coerceAtLeast(1)
                    val width = (page.width * scale).toInt().coerceIn(1, MAX_DIMENSION)
                    val height = (page.height * scale).toInt().coerceIn(1, MAX_DIMENSION)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                } finally {
                    page.close()
                }
            } finally {
                renderer.close()
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { descriptor.close() }
        }
    }

    /**
     * vc235 item 18: archive/CBZ/XAPK cover = first image entry inside,
     * read from the local file only (entry bytes capped). No cover image
     * means no thumbnail — never a fabricated picture.
     */
    private fun decodeArchiveCover(file: File): Bitmap? = runCatching {
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList()
                .filter { !it.isDirectory }
                .sortedBy { it.name.lowercase() }
            val cover = entries.firstOrNull { entry ->
                val lower = entry.name.lowercase()
                (lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") || lower.endsWith(".webp")) &&
                    entry.size in 1..MAX_COVER_BYTES
            } ?: return@runCatching null
            val bytes = zip.getInputStream(cover).use { it.readBytes() }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()

    /** vc235 item 18: text first-page preview from the head of the file. */
    private fun decodeTextPreview(file: File): Bitmap? = runCatching {
        val head = file.inputStream().use { input ->
            val buffer = ByteArray(TEXT_HEAD_BYTES)
            val read = input.read(buffer)
            if (read <= 0) return@runCatching null
            String(buffer, 0, read, Charsets.UTF_8)
        }
        val lines = head.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .take(TEXT_PREVIEW_LINES)
        if (lines.isEmpty()) return@runCatching null
        val bitmap = Bitmap.createBitmap(
            MAX_DIMENSION, MAX_DIMENSION, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 28f
        }
        lines.forEachIndexed { index, line ->
            canvas.drawText(line.take(42), 24f, 52f + index * 38f, paint)
        }
        bitmap
    }.getOrNull()

    /**
     * vc235 items 14/18: remote video/audio thumbnail from RANGED reads
     * only (WebM documents have no Telegram thumbnail). The retriever reads
     * through a byte-budgeted MediaDataSource over TelegramMediaByteSource
     * with primeFromStart=false, so no whole-file download ever starts;
     * past the budget reads fail and the tile keeps its placeholder.
     * Encrypted and split files are skipped (their bytes are not plain).
     */
    private fun remoteRangedBitmap(
        entity: FileEntity,
        deadlineAtMs: Long
    ): ThumbnailDeadlineResult<Bitmap> {
        val remoteFileId = entity.remoteFileId
            ?: return ThumbnailDeadlineResult.Missing
        if (entity.isEncrypted || entity.partCount > 1) {
            return ThumbnailDeadlineResult.Missing
        }
        val isVideo = MimeTypes.isVideo(entity.mimeType)
        val isAudio = MimeTypes.isAudio(entity.mimeType)
        if (!isVideo && !isAudio) return ThumbnailDeadlineResult.Missing
        // vc244: the retriever is blocking, so the deadline lives in
        // the data source: reads fail fast once it passes instead of
        // each waiting out the byte source's own coverage timeout.
        val source = TelegramMediaByteSource(
            telegramClient = telegramClient,
            remoteFileId = remoteFileId,
            chatId = entity.chatId,
            messageId = entity.messageId,
            primeFromStart = false
        )
        val retriever = MediaMetadataRetriever()
        val bitmap = try {
            retriever.setDataSource(
                RangedMediaDataSource(source, entity.sizeBytes, deadlineAtMs)
            )
            if (isVideo) {
                retriever.getFrameAtTime(
                    1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: retriever.frameAtTime
            } else {
                retriever.embeddedPicture?.let { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
        return when {
            bitmap != null -> ThumbnailDeadlineResult.Found(bitmap)
            System.currentTimeMillis() >= deadlineAtMs ->
                ThumbnailDeadlineResult.TimedOut
            else -> ThumbnailDeadlineResult.Missing
        }
    }

    /**
     * Blocking bridge for MediaMetadataRetriever: each readAt is one ranged
     * Telegram read, counted against [RANGED_THUMBNAIL_BUDGET_BYTES].
     */
    private class RangedMediaDataSource(
        private val source: TelegramMediaByteSource,
        private val totalSize: Long,
        private val deadlineAtMs: Long
    ) : MediaDataSource() {
        private var fetchedBytes = 0L

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= totalSize) return -1
            if (fetchedBytes + size > RANGED_THUMBNAIL_BUDGET_BYTES) return -1
            val remainingMs = deadlineAtMs - System.currentTimeMillis()
            if (remainingMs <= 0) return -1
            val bytes = runCatching {
                runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(remainingMs) {
                        source.read(position, size)
                    }
                }
            }.getOrNull() ?: return -1
            if (bytes.isEmpty()) return -1
            fetchedBytes += bytes.size
            bytes.copyInto(buffer, offset, 0, minOf(bytes.size, size))
            return minOf(bytes.size, size)
        }

        override fun getSize(): Long = totalSize

        override fun close() = Unit
    }

    // Shared helpers: cancellation (including the remote-deadline
    // timeout) propagates instead of reading as "no thumbnail" —
    // the old runCatching here swallowed the timeout and rested
    // the tile for an hour after one slow fetch.
    private suspend fun fetchIconBytes(entity: FileEntity, iconFileId: String): ByteArray? =
        fetchThumbnailIconBytes(telegramClient, iconFileId) { rawBytes ->
            if (entity.isEncrypted) {
                val key = wrappedKeyRepository.get(CryptoKeys.CONTENT)
                    ?: return@fetchThumbnailIconBytes null
                runCatching { streamCrypto.decryptBytes(key, rawBytes) }.getOrNull()
            } else {
                rawBytes
            }
        }

    private suspend fun fetchRemoteThumbnail(entity: FileEntity): ByteArray? {
        val chatId = entity.chatId ?: return null
        val messageId = entity.messageId ?: return null
        if (MimeTypes.isText(entity.mimeType) &&
            !settingsRepository.preferences.first().linkPreviews
        ) return null
        return fetchRemoteThumbnailBytes(telegramClient, chatId, messageId)
    }

    private fun thumbnailKey(): ByteArray =
        wrappedKeyRepository.getOrCreate(CryptoKeys.THUMBNAIL)

    companion object {
        private const val LINK_NOTE_LIMIT = 8L * 1024
        private const val MAX_DIMENSION = 512
        private const val JPEG_QUALITY = 82
        private const val MAX_BACKGROUND_ATTEMPTS = 3
        private const val BACKGROUND_RETRY_DELAY_MS = 5_000L
        private const val JOB_INSERT_BATCH_SIZE = 250
        private const val LRU_TOUCH_INTERVAL_MS = 5 * 60 * 1_000L
        private const val TARGET_FILE = "FILE"
        private const val MAX_COVER_BYTES = 8L * 1024L * 1024L
        private const val TEXT_HEAD_BYTES = 8192
        private const val TEXT_PREVIEW_LINES = 12
        /** Hard cap on ranged bytes for one remote thumbnail (item 14). */
        private const val RANGED_THUMBNAIL_BUDGET_BYTES = 8L * 1024L * 1024L

    }
}
