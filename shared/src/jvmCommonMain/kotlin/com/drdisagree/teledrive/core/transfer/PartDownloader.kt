package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyUnavailableException
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.DiscardingOutputStream
import com.drdisagree.teledrive.core.files.HashAccumulator
import com.drdisagree.teledrive.core.files.PartialDownload
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import java.io.File
import java.util.concurrent.atomic.AtomicLongArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider

/**
 * The partly built file is kept between attempts, so a download resumes from the part it reached.
 *
 * vc280 download engine: parts are fetched through a parallel window
 * ([MAX_PARALLEL_PARTS] in flight) while a single joiner appends them into
 * place strictly in index order as each becomes ready. The old engine
 * fetched one part, stopped the network to copy+hash 512 MB into place,
 * freed it, then started the next part — a zero-speed gap at every part
 * boundary and only one part's worth of Telegram pacing in flight. Now the
 * join of part N overlaps the download of parts N+1.. and several parts
 * move at once, so the aggregate can beat the single-part pacing band
 * whenever the line allows it and never idles at a boundary.
 *
 * Progress is real received bytes: bytes already verified in the target
 * (resume) plus, per remaining part, the bytes TDLib reports for that part
 * capped at its plain size (a joined part counts its full plain size).
 * The emitted total is monotonic; 100% is only reachable when every part
 * has joined, and [PartDownloadEvent.Completed] fires after the last join.
 * Per-part SHA-256 is verified during the join exactly as before, and a
 * failed part truncates the target back to the last verified part, so
 * resume + integrity semantics are unchanged.
 */
class PartDownloader(
    private val telegramClient: TelegramClient,
    private val filePartDao: FilePartDao,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val dispatchers: DispatcherProvider
) {

    fun download(
        fileId: String,
        encrypted: Boolean,
        target: PartialDownload,
        maxParallelParts: Int = MAX_PARALLEL_PARTS
    ): Flow<PartDownloadEvent> = channelFlow {
        val parts = filePartDao.partsOf(fileId).sortedBy { it.partIndex }
        if (parts.isEmpty()) error("File has no parts on record")

        val resumeFrom = withContext(dispatchers.io) { resumePoint(target, parts) }
        val remaining = parts.drop(resumeFrom.first)
        var written = resumeFrom.second
        send(PartDownloadEvent.Progress(written))
        if (remaining.isEmpty()) {
            send(PartDownloadEvent.Completed(target.token))
            return@channelFlow
        }

        // Per-part received bytes (index into `remaining`), capped when summed.
        // Progress base is the resume prefix only: `written` grows
        // as parts join and must not be added on top of the joined
        // parts' plain sizes (that double-counted every joined part).
        val baseWritten = written
        val received = AtomicLongArray(remaining.size)
        val joined = BooleanArray(remaining.size)
        val progressLock = Any()
        var lastEmitted = written

        fun emitProgress() {
            val total = synchronized(progressLock) {
                var sum = baseWritten
                for (i in remaining.indices) {
                    sum += if (joined[i]) {
                        remaining[i].plainSize
                    } else {
                        received.get(i).coerceIn(0L, remaining[i].plainSize)
                    }
                }
                if (sum <= lastEmitted) return
                lastEmitted = sum
                sum
            }
            // channelFlow's channel is unlimited; trySend never blocks a
            // downloader on a slow collector, so network work is never
            // paced by progress persistence downstream.
            trySend(PartDownloadEvent.Progress(total))
        }

        coroutineScope {
            val window = Semaphore(maxParallelParts.coerceAtLeast(1))
            val downloadedPaths = remaining.map { CompletableDeferred<String>() }

            val fetchers = remaining.mapIndexed { slot, part ->
                async {
                    val remoteFileId = part.remoteFileId
                        ?: error("Part ${part.partIndex + 1} is missing")
                    window.withPermit {
                        var downloaded: String? = null
                        telegramClient.downloadDocument(remoteFileId).collect { event ->
                            when (event) {
                                is TelegramDownloadEvent.Progress -> {
                                    received.set(slot, event.transferredBytes)
                                    emitProgress()
                                }
                                is TelegramDownloadEvent.Completed ->
                                    downloaded = event.localPath
                            }
                        }
                        val source = downloaded?.let(::File)?.takeIf { it.exists() }
                            ?: error("Part ${part.partIndex + 1} did not download")
                        received.set(slot, part.plainSize)
                        emitProgress()
                        downloadedPaths[slot].complete(source.absolutePath)
                    }
                }
            }

            // If any fetcher fails, unblock the joiner with that failure
            // instead of leaving it waiting on a part that will never land.
            launch {
                fetchers.forEachIndexed { slot, fetcher ->
                    fetcher.invokeOnCompletion { error ->
                        if (error != null && error !is CancellationException) {
                            downloadedPaths[slot].completeExceptionally(error)
                        }
                    }
                }
            }

            try {
                for ((slot, part) in remaining.withIndex()) {
                    val source = File(downloadedPaths[slot].await())
                    // Only announce the joining stage when nothing else is
                    // still downloading; while other parts move, progress
                    // keeps climbing and a Joining label would lie.
                    if (fetchers.all { it.isCompleted }) {
                        send(PartDownloadEvent.Joining(part.partIndex))
                    }
                    try {
                        withContext(dispatchers.io) {
                            appendPart(source, target, encrypted, part)
                            if (target.length() != written + part.plainSize) {
                                error("Part ${part.partIndex + 1} was not written completely")
                            }
                        }
                    } catch (error: Throwable) {
                        withContext(NonCancellable + dispatchers.io) {
                            target.truncate(written)
                        }
                        throw error
                    } finally {
                        runCatching {
                            telegramClient.deleteLocalCopy(part.remoteFileId!!)
                        }.onFailure {
                            SafeLog.w(TAG, "Could not free part ${part.partIndex + 1}", it)
                        }
                    }
                    synchronized(progressLock) { joined[slot] = true }
                    written += part.plainSize
                    emitProgress()
                }
            } catch (error: Throwable) {
                // Stop in-flight fetchers and free any part that landed but
                // will not be joined, so a retry resumes from the verified
                // prefix instead of leaking TDLib cache copies.
                fetchers.forEach { it.cancel() }
                withContext(NonCancellable) {
                    runCatching { fetchers.awaitAll() }
                    remaining.forEachIndexed { slot, part ->
                        if (!joined[slot] && downloadedPaths[slot].isCompleted &&
                            !downloadedPaths[slot].isCancelled
                        ) {
                            runCatching {
                                telegramClient.deleteLocalCopy(part.remoteFileId!!)
                            }.onFailure {
                                SafeLog.w(
                                    TAG,
                                    "Could not free part ${part.partIndex + 1}",
                                    it
                                )
                            }
                        }
                    }
                }
                throw error
            }
            fetchers.awaitAll()
        }

        send(PartDownloadEvent.Completed(target.token))
    }

    private fun appendPart(
        source: File,
        target: PartialDownload,
        encrypted: Boolean,
        part: FilePartEntity
    ) {
        val hasher = part.plainHash?.let { HashAccumulator() }
        target.append { output ->
            val hashedOutput = hasher?.wrap(output) ?: output
            val buffered = hashedOutput.buffered()
            if (encrypted) {
                val key = wrappedKeyRepository.get(CryptoKeys.CONTENT)
                    ?: throw KeyUnavailableException(CryptoKeys.CONTENT)
                source.inputStream().buffered().use { input ->
                    streamCrypto.decryptStream(key, input, buffered)
                }
            } else {
                source.inputStream().buffered().use { input -> input.copyTo(buffered) }
            }
            buffered.flush()
        }
        if (part.plainHash != null && hasher?.result() != part.plainHash) {
            throw PartIntegrityException(part.partIndex)
        }
    }

    /** Only whole parts count: a half-written one cannot be trusted and is fetched again. */
    private fun resumePoint(target: PartialDownload, parts: List<FilePartEntity>): Pair<Int, Long> {
        val length = target.length()
        if (length == 0L) return 0 to 0L
        var covered = 0L
        var index = 0
        target.read().use { input ->
            for (part in parts) {
                if (part.partIndex != index || part.plainOffset != covered ||
                    part.plainHash == null || covered + part.plainSize > length
                ) break
                val hasher = HashAccumulator()
                val ranged = RangeInputStream(input, part.plainSize)
                val copied = hasher.wrap(ranged).copyTo(DiscardingOutputStream)
                if (copied != part.plainSize || hasher.result() != part.plainHash) break
                covered += copied
                index++
            }
        }
        if (covered != length) target.truncate(covered)
        return index to covered
    }

    companion object {
        const val TAG = "PartDownloader"

        /** Parts in flight at once; the joiner keeps at most this many
         *  downloaded part copies in the TDLib cache ahead of the join. */
        const val MAX_PARALLEL_PARTS = 4
    }
}

internal class PartIntegrityException(val partIndex: Int) : IllegalStateException("Part ${partIndex + 1} failed SHA-256 verification")
