package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DiscardingOutputStream
import com.drdisagree.teledrive.core.files.HashAccumulator
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * vc282: parts upload concurrently (PARALLEL_LANES) so one
 * large file uses several TDLib uploads/connections instead
 * of the single lane that stalls on phone (original Android
 * stalls identically; PC smooth is environment). Staging
 * stays sequential in index order so the whole-file hasher
 * sees parts in order; at most lanes+1 scratch parts exist.
 * Recorded parts are skipped, so resume keeps its part size.
 */
class PartUploader(
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val filePartDao: FilePartDao,
    private val manifestCodec: ManifestCodec,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val thumbnailStore: ThumbnailStore,
    private val dispatchers: DispatcherProvider,
    private val apkIconUploader: ApkIconUploader
) {

    fun upload(
        entity: FileEntity,
        source: File,
        chatId: Long,
        manifest: RemoteFileManifest,
        encrypt: Boolean,
        thumbnailPath: String? = null,
        checkControl: (suspend () -> Unit)? = null,
        iconUploadAttempted: Boolean = false,
        lanes: Int = FileParts.PARALLEL_LANES
    ): Flow<PartUploadEvent> = channelFlow {
        val totalSize = source.length()
        val done = filePartDao.partsOf(entity.id)
            .filter { it.messageId != null }
            .associateBy { it.partIndex }
            .toMutableMap()
        // Resume keeps the recorded slice size (legacy 512 MiB
        // splits never re-slice); fresh large files use the
        // parallel part size.
        // Infer slice from a non-tail recorded part: index>0
        // gives offset/index exactly even when only the small
        // remainder finished first (parallel completion).
        val partSize = done.values
            .firstOrNull { it.partIndex > 0 }
            ?.let { it.plainOffset / it.partIndex }
            ?: done.values.firstOrNull()?.plainSize
                ?.takeIf { done.size > 1 || it < totalSize }
            ?: FileParts.partSizeFor(totalSize)
        val partCount = FileParts.countFor(totalSize, partSize)
        // Validate recorded slices before uploading anything:
        // stale/wrong geometry must fail here, not after a
        // whole re-upload wedges the row.
        for (part in done.values) {
            if (part.partIndex !in 0 until partCount ||
                part.plainOffset !=
                    FileParts.offsetOf(part.partIndex, partSize) ||
                part.plainSize !=
                    FileParts.sizeOf(part.partIndex, totalSize, partSize)
            ) throw PartSourceChangedException()
        }
        val uploadedBefore = done.values.sumOf { it.plainSize }
        send(PartUploadEvent.Progress(uploadedBefore))
        val hasher = if (done.isEmpty()) HashAccumulator() else null
        val pending = (0 until partCount).filter { !done.containsKey(it) }
        // Legacy 512 MiB parts stay single-lane (scratch bound).
        val laneCount = (if (partSize > FileParts.PARALLEL_PART_SIZE) {
            1
        } else {
            lanes.coerceIn(1, 6)
        }).coerceAtMost(maxOf(1, pending.size))

        val progressMutex = Mutex()
        val inFlight = mutableMapOf<Int, Long>()
        var completedBytes = uploadedBefore
        var highWater = uploadedBefore
        suspend fun emitProgress() {
            progressMutex.withLock {
                val total = completedBytes + inFlight.values.sum()
                if (total > highWater) highWater = total
                trySend(PartUploadEvent.Progress(highWater))
            }
        }

        data class Staged(
            val index: Int,
            val scratch: File,
            val partHash: String
        )

        val stagedChannel = Channel<Staged>(1)
        coroutineScope {
            // Producer: stage in index order (hasher order),
            // bounded scratch by channel capacity + workers.
            val producer = launch(dispatchers.io) {
                try {
                    if (encrypt && pending.isNotEmpty()) {
                        trySend(PartUploadEvent.Sealing(pending.first()))
                    }
                    for (index in pending) {
                        val scratch = File(
                            scratchDir(), "${entity.id}.${index}.part"
                        )
                        val partHasher = HashAccumulator()
                        writePart(
                            source,
                            FileParts.offsetOf(index, partSize),
                            FileParts.sizeOf(index, totalSize, partSize),
                            scratch,
                            encrypt,
                            hasher,
                            partHasher
                        )
                        stagedChannel.send(
                            Staged(
                                index,
                                scratch,
                                partHasher.result()
                                    ?: error("Could not calculate part hash")
                            )
                        )
                    }
                } finally {
                    stagedChannel.close()
                }
            }
            val workers = (0 until laneCount).map {
                launch {
                    for (staged in stagedChannel) {
                        val index = staged.index
                        val scratch = staged.scratch
                        val plainOffset =
                            FileParts.offsetOf(index, partSize)
                        val plainSize =
                            FileParts.sizeOf(index, totalSize, partSize)
                        try {
                            checkControl?.invoke()
                            val iconFileId =
                                if (index == 0 && !iconUploadAttempted) {
                                    apkIconUploader.uploadIconIfApk(
                                        entity, chatId, encrypt,
                                        checkControl
                                    )
                                } else null
                            val partManifest = manifest.copy(
                                version = RemoteFileManifest.PART_VERSION,
                                partCount = partCount,
                                partIndex = index,
                                partOffset = plainOffset,
                                partSize = plainSize,
                                iconFileId = if (index == 0) {
                                    iconFileId ?: manifest.iconFileId
                                } else null,
                                partHash = staged.partHash
                            )
                            val partName = if (encrypt) {
                                FileParts.nameFor(entity.id, index)
                            } else {
                                FileParts.nameFor(entity.name, index)
                            }
                            var stored: FilePartEntity? = null
                            telegramClient.uploadDocument(
                                chatId = chatId,
                                localPath = scratch.absolutePath,
                                fileName = partName,
                                mimeType = if (encrypt) {
                                    OCTET_STREAM
                                } else entity.mimeType,
                                caption = manifestCodec.encode(
                                    partManifest, encrypt
                                ),
                                thumbnailPath = if (index == 0) {
                                    thumbnailPath
                                } else null
                            ).collect { event ->
                                when (event) {
                                    is TelegramUploadEvent.Started -> Unit
                                    is TelegramUploadEvent.Waiting -> Unit
                                    // vc284: split rows already carry
                                    // the Normal marker from the executor.
                                    is TelegramUploadEvent.Route -> Unit
                                    is TelegramUploadEvent.Progress -> {
                                        progressMutex.withLock {
                                            inFlight[index] =
                                                event.transferredBytes
                                                    .coerceAtMost(plainSize)
                                        }
                                        emitProgress()
                                    }
                                    is TelegramUploadEvent.Completed -> {
                                        val document = event.document
                                        val row = FilePartEntity(
                                            fileId = entity.id,
                                            partIndex = index,
                                            chatId = document.chatId,
                                            messageId = document.messageId,
                                            remoteFileId =
                                                document.remoteFileId,
                                            remoteUniqueId =
                                                document.uniqueFileId,
                                            plainOffset = plainOffset,
                                            plainSize = plainSize,
                                            storedSize = scratch.length(),
                                            uploadedAt =
                                                System.currentTimeMillis(),
                                            plainHash = staged.partHash
                                        )
                                        // Record before reporting done:
                                        // sibling failure must not orphan
                                        // a landed part message.
                                        withContext(NonCancellable) {
                                            filePartDao.upsert(row)
                                        }
                                        stored = row
                                    }
                                }
                            }
                            val part = stored
                                ?: error("Part ${index + 1} did not finish")
                            progressMutex.withLock {
                                done[index] = part
                                inFlight.remove(index)
                                completedBytes += plainSize
                            }
                            emitProgress()
                            trySend(
                                PartUploadEvent.PartDone(index, partCount)
                            )
                        } finally {
                            withContext(NonCancellable + dispatchers.io) {
                                scratch.delete()
                            }
                        }
                    }
                }
            }
            try {
                producer.join()
                workers.forEach { it.join() }
            } catch (error: Throwable) {
                producer.cancel()
                workers.forEach { it.cancel() }
                withContext(NonCancellable) {
                    producer.join()
                    workers.forEach { it.join() }
                }
                // Drain staged scratch so cancel leaves nothing.
                withContext(NonCancellable + dispatchers.io) {
                    for (index in pending) {
                        File(scratchDir(), "${entity.id}.${index}.part")
                            .delete()
                    }
                }
                throw error
            }
        }

        if (source.length() != totalSize) {
            throw PartSourceChangedException()
        }
        val completedParts = done.values.sortedBy { it.partIndex }
        val contentHash = hasher?.result()
            ?: withContext(dispatchers.io) {
                hashResumedSource(
                    source, completedParts, partCount,
                    manifest.contentHash, partSize
                )
            }
        send(PartUploadEvent.Completed(completedParts, contentHash))
    }

    suspend fun discardParts(fileId: String) {
        val parts = filePartDao.partsOf(fileId)
        for ((chatId, group) in parts.groupBy { it.chatId }) {
            if (chatId == null) continue
            val messageIds = group.mapNotNull { it.messageId }
            if (messageIds.isEmpty()) continue
            runCatching { telegramClient.deleteMessages(chatId, messageIds) }
                .onFailure { SafeLog.w(TAG, "Could not drop ${messageIds.size} orphan parts", it) }
        }
        filePartDao.deleteFor(listOf(fileId))
    }

    private fun writePart(
        source: File,
        plainOffset: Long,
        plainSize: Long,
        target: File,
        encrypt: Boolean,
        hasher: HashAccumulator?,
        partHasher: HashAccumulator
    ) {
        target.parentFile?.mkdirs()
        source.inputStream().use { input ->
            skipExactly(input, plainOffset)
            val ranged = RangeInputStream(input, plainSize)
            val partHashed = partHasher.wrap(ranged)
            val hashed = hasher?.wrap(partHashed) ?: partHashed
            target.outputStream().buffered().use { output ->
                if (encrypt) {
                    val key = wrappedKeyRepository.getOrCreate(CryptoKeys.CONTENT)
                    streamCrypto.encryptStream(key, hashed, output)
                } else {
                    hashed.copyTo(output)
                }
            }
            if (ranged.bytesRead != plainSize) throw PartSourceChangedException()
        }
    }

    private fun skipExactly(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() == -1) throw PartSourceChangedException()
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun hashResumedSource(
        source: File,
        parts: List<FilePartEntity>,
        expectedPartCount: Int,
        expectedContentHash: String?,
        partSize: Long = FileParts.PART_SIZE
    ): String? {
        if (parts.size != expectedPartCount) throw PartSourceChangedException()
        val checkWholeHash = expectedContentHash != null || parts.all { it.plainHash != null }
        if (!checkWholeHash && parts.none { it.plainHash != null }) return null

        val wholeHasher = if (checkWholeHash) HashAccumulator() else null
        val totalSize = source.length()
        var offset = 0L
        source.inputStream().use { input ->
            parts.sortedBy { it.partIndex }.forEachIndexed { index, part ->
                val expectedSize = FileParts.sizeOf(index, totalSize, partSize)
                if (part.partIndex != index || part.plainOffset != offset ||
                    part.plainSize != expectedSize
                ) throw PartSourceChangedException()

                val range = RangeInputStream(input, expectedSize)
                val wholeInput = wholeHasher?.wrap(range) ?: range
                val partHasher = part.plainHash?.let { HashAccumulator() }
                val hashedInput = partHasher?.wrap(wholeInput) ?: wholeInput
                val copied = hashedInput.copyTo(DiscardingOutputStream)
                if (copied != expectedSize ||
                    (part.plainHash != null && partHasher?.result() != part.plainHash)
                ) throw PartSourceChangedException()
                offset += copied
            }
        }
        if (offset != totalSize) throw PartSourceChangedException()
        val actualWholeHash = wholeHasher?.result()
        if (expectedContentHash != null && actualWholeHash != expectedContentHash) {
            throw PartSourceChangedException()
        }
        return actualWholeHash
    }

    private fun scratchDir(): File = File(storagePaths.cacheDir, SCRATCH_DIR).apply { mkdirs() }

    private companion object {
        const val TAG = "PartUploader"
        const val SCRATCH_DIR = "parts"
        const val OCTET_STREAM = "application/octet-stream"
    }
}

internal class PartSourceChangedException : IllegalStateException("Source file does not match the previously uploaded parts")
