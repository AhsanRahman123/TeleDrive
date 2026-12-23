package com.drdisagree.teledrive.core.media

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

class TelegramMediaByteSource(
    private val telegramClient: TelegramClient,
    private val remoteFileId: String,
    private val chatId: Long? = null,
    private val messageId: Long? = null,
    /**
     * Streaming callers prime an unbounded download from byte 0 on first use. Ranged readers
     * (the ZIP archive service) must NOT: they pass false and let [awaitAvailable] request the
     * exact offset each read needs, so no whole-file download is ever started for them.
     */
    private val primeFromStart: Boolean = true
) : MediaByteSource {

    private var fileId: Int = 0
    private var totalSize: Long = -1

    /**
     * Set once TDLib's "downloading completed" claim for this file has proven false
     * (vc181 A3): a just-uploaded file keeps a Full local reference to the in-place
     * original the app deleted after the upload, so the claim — and the prefix fields
     * reported with it — can never serve a read. From then on only a verified local
     * copy or a real partial-download state counts as coverage.
     */
    private var completedClaimBroken: Boolean = false

    /** The stale-state eviction (DeleteFile via the client) is a one-time repair. */
    private var evictionAttempted: Boolean = false

    override suspend fun size(): Long {
        resolve()
        return totalSize
    }

    override suspend fun read(position: Long, count: Int): ByteArray {
        resolve()
        val toRead = minOf(count.toLong(), totalSize - position)
        if (toRead <= 0) return ByteArray(0)
        readDownloaded(fileId, position, toRead)?.let { return it }
        awaitAvailable(position, toRead)
        return try {
            telegramClient.readFilePart(fileId, position, toRead)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // The state TDLib reported did not yield bytes. Evict the stale download
            // state like downloadDocument() does ONLY when a re-fetched file info
            // proves the claim broken (see readFailureProvesStaleState): a transient
            // failure on a healthy partial or a verified completed copy must not
            // DeleteFile a good local copy. Either way, force the ranged download
            // for exactly this range through awaitAvailable and read once more. A
            // second failure is real and propagates unchanged.
            if (readFailureProvesStaleState()) {
                evictStaleCompleted()
            }
            awaitAvailable(position, toRead)
            telegramClient.readFilePart(fileId, position, toRead)
        }
    }

    private suspend fun readDownloaded(
        fileId: Int,
        position: Long,
        count: Long
    ): ByteArray? = runCatching {
        telegramClient.readFilePart(fileId, position, count).takeIf { it.isNotEmpty() }
    }.getOrNull()

    private suspend fun resolve() {
        if (totalSize >= 0) return
        val info = telegramClient.resolveFile(remoteFileId, chatId, messageId)
        fileId = info.fileId
        totalSize = info.sizeBytes
        if (!info.isDownloadingCompleted && primeFromStart) {
            telegramClient.requestFileRange(fileId, 0, 0)
        }
    }

    private suspend fun awaitAvailable(readPosition: Long, count: Long) {
        var info = telegramClient.getFileInfo(fileId)
        if (info.isDownloadingCompleted && !completedClaimBroken && !localCopyVerified(info)) {
            // Claimed completed, but the claimed local copy is not on disk at the
            // claimed size — the readyPath() check every other consumer applies.
            // The claim is the stale upload-origin reference: evict it and fall
            // through to a real ranged download instead of trusting covers().
            evictStaleCompleted()
            info = telegramClient.getFileInfo(fileId)
        }
        if (covers(info, readPosition, count)) return

        val downloading = info.isDownloadingCompleted || info.isDownloadingActive
        if (completedClaimBroken ||
            !downloading ||
            readPosition < info.downloadOffset ||
            readPosition > info.downloadOffset + info.downloadedPrefixSize
        ) {
            telegramClient.requestFileRange(fileId, readPosition, 0)
        }
        // Seeded from the pre-loop state so a cancel landing between the
        // pre-loop check and the first recheck is still seen as a
        // transition. One re-request per active-to-inactive transition:
        // a request that never activates (offline) is not re-issued every
        // recheck, it times out exactly as before vc259.
        var sawActiveDownload = info.isDownloadingActive
        withTimeout(BUFFER_TIMEOUT_MS.milliseconds) {
            while (true) {
                val current = telegramClient.getFileInfo(fileId)
                if (covers(current, readPosition, count)) break
                if (current.isDownloadingActive) sawActiveDownload = true
                // vc259 self-heal: TDLib downloads are per-file with no
                // ownership, so another reader of the same file closing
                // (the lyrics head reader after its 1 MiB) cancels the
                // download this read is waiting on. The pre-loop request
                // check cannot see a cancel that lands after entry, and
                // without this the read blocks the full buffer timeout
                // (~24 s into a 320 kbps song = the 1 MiB lyrics head).
                // If the bytes are still missing and nothing is
                // downloading, ask again; a healthy active download is
                // never re-requested, and intentional cancels still win
                // once no read is waiting (poster budget / archive abort
                // fire after their read settles, not during this wait).
                if (sawActiveDownload && !current.isDownloadingActive &&
                    (!current.isDownloadingCompleted || completedClaimBroken)
                ) {
                    telegramClient.requestFileRange(fileId, readPosition, 0)
                    // Wait to see this request activate before another
                    // cancel can earn a further re-request; a request
                    // that never activates is not spammed every recheck.
                    sawActiveDownload = false
                }
                withTimeoutOrNull(RECHECK_INTERVAL_MS.milliseconds) {
                    telegramClient.fileUpdates(fileId).first { covers(it, readPosition, count) }
                }
            }
        }
    }

    private fun covers(info: TelegramFileInfo, readPosition: Long, count: Long): Boolean {
        if (info.isDownloadingCompleted) {
            // Once the completed claim has proven false for this file, the prefix
            // fields reported alongside it are equally untrustworthy: only a local
            // copy verified on disk counts, never the claim itself.
            return !completedClaimBroken || localCopyVerified(info)
        }
        val start = info.downloadOffset
        val end = start + info.downloadedPrefixSize
        return readPosition >= start && readPosition + count <= end
    }

    /**
     * readyPath()-style verification of a claimed local copy: the path must exist as
     * a file at exactly the claimed size. TDLib keeps reporting a completed copy
     * after its backing file is removed, so the bytes must still be on disk.
     */
    private fun localCopyVerified(info: TelegramFileInfo): Boolean {
        val path = info.localPath?.takeIf { it.isNotBlank() } ?: return false
        val candidate = File(path)
        if (!candidate.isFile) return false
        return info.sizeBytes <= 0 || candidate.length() == info.sizeBytes
    }

    /**
     * Whether a failed final read proves the reported state stale enough to evict.
     * Proven broken means: the claimed local copy does not verify on disk AND
     * either TDLib claims completion for it, or there is no local copy on disk to
     * verify at all (path null/blank or not a file — the H2 shape, whose reads fail
     * despite reported coverage until eviction). A copy that verifies, and an
     * existing partial copy that simply has not finished, are both healthy: the
     * retry must go ahead without evicting either.
     */
    private suspend fun readFailureProvesStaleState(): Boolean {
        val info = runCatching { telegramClient.getFileInfo(fileId) }.getOrNull() ?: return false
        if (localCopyVerified(info)) return false
        if (info.isDownloadingCompleted) return true
        val path = info.localPath?.takeIf { it.isNotBlank() } ?: return true
        return !File(path).isFile
    }

    /**
     * Evicts the stale download state (the client's DeleteFile, the same eviction
     * downloadDocument() applies to a claimed-completed file before downloading) and
     * marks the completed claim broken for this source. Best-effort and one-time:
     * the ranged request in awaitAvailable is the actual repair, so an eviction
     * failure must not mask it.
     */
    private suspend fun evictStaleCompleted() {
        completedClaimBroken = true
        if (evictionAttempted) return
        evictionAttempted = true
        runCatching { telegramClient.deleteLocalCopy(remoteFileId) }
    }

    /**
     * Cancels the file's active TDLib download WITHOUT closing this source
     * (vc191, S12): a ranged read's [awaitAvailable] starts a DownloadFile
     * with limit 0 — to end of file — and only a cancel stops it once the
     * reader has what it needs. The partial-poster wire budget calls this
     * when the budget is exhausted and when the poster attempt settles, so
     * a download-to-EOF never outlives the grab that started it. The source
     * stays usable: the next read re-requests the range it needs.
     */
    fun cancelActiveDownload() {
        if (fileId != 0) {
            runCatching { runBlocking { telegramClient.cancelFileDownload(fileId) } }
        }
    }

    override fun close() {
        cancelActiveDownload()
    }

    private companion object {
        const val BUFFER_TIMEOUT_MS = 30_000L
        const val RECHECK_INTERVAL_MS = 500L
    }
}
