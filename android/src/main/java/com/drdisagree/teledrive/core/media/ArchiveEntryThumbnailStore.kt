package com.drdisagree.teledrive.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size
import com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
import com.drdisagree.teledrive.core.archive.ArchiveException
import com.drdisagree.teledrive.core.archive.ArchiveThumbnailSession
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.domain.model.DriveFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout

/**
 * Runs [block] under a [timeoutMs] deadline for a video thumbnail fetch
 * (vc188): a deadline expiry is converted to null — the caller treats null as
 * a fetch FAILURE (remembered, placeholder kept) — while a genuine external
 * cancellation (the row scrolled away, the fetch's Deferred was cancelled)
 * propagates as [CancellationException] and is never converted, so a
 * scroll-away stays retryable. Keeping the two apart is what stops a timed-out
 * row from re-downloading on every recomposition and a scrolled-away row from
 * being poisoned as failed. Internal so the distinction is pinned by tests.
 */
internal suspend fun <T> runWithVideoFetchTimeout(
    timeoutMs: Long,
    block: suspend () -> T
): T? = try {
    withTimeout(timeoutMs) { block() }
} catch (timeout: TimeoutCancellationException) {
    null
}

/** Per-key thumbnail state for one archive entry; the generic row icon covers Placeholder and Failed. */
sealed interface ArchiveThumbState {
    data object Placeholder : ArchiveThumbState
    data class Ready(val file: File) : ArchiveThumbState
    data object Failed : ArchiveThumbState
}

/**
 * One archive entry a force-generate run considers (vc189, Note 33): the
 * listing's own values for the entry, exactly as a row would pass them to
 * [ArchiveEntryThumbnailStore.request].
 */
data class ArchiveThumbnailEntryRef(
    val entryIndex: Int,
    val entryName: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val modifiedAtMillis: Long
)

/** Progress of a force-generate run: [done] of [total] targets settled. */
data class ArchiveThumbnailGeneration(val done: Int, val total: Int)

/**
 * On-demand thumbnails for entries of REMOTE ZIP/CBZ archives (vc182 item 6).
 *
 * Deliberately unlike [AndroidThumbnailStore]: no Room rows, no durable queue, no
 * warm-up or enumeration pass of any kind. A thumbnail is fetched only when a row
 * for that exact entry asks via [request], and all state is per cache key in
 * memory — nothing here ever flows through the preview screen's UI state, so
 * scrolling, searching and selecting in the archive list are untouched.
 *
 * Fetches run on Dispatchers.IO under a Semaphore(3), deduped per key, and are
 * cancelled when their last waiter releases the key (the row left composition).
 * Extractions for one archive share a single [ArchiveThumbnailSession], so the
 * central directory is parsed once per archive, not once per row. Only the most
 * recent archive's session is kept: opening another archive's session closes the
 * previous one (bounded memory — one open byte source — at the cost of a rare
 * re-parse if the user swipes back and forth between two archives).
 *
 * vc188 (Note 9): video entries of remote archives get a poster frame through
 * the same machinery — same session, same cache dir, same JPEG/LRU contract —
 * gated by the policy's video rules (retriever-supported extension, size cap).
 * A video fetch additionally preflights free space for its whole-entry
 * extraction temp. Local-only archives never reach this store (the preview
 * passes no archive file for them), for video exactly as for images.
 *
 * vc189 (Note 33): [generateAll] is the explicit force-generate action the
 * zip viewer's menu mirrors from Gallery/Files — whole-archive, immediate,
 * pinned against scroll-away cancellation, and retrying remembered failures
 * under the same policy. The lazy per-row path above is unchanged.
 *
 * vc189 (Note 2): 7z sessions run through this same store unchanged; the one
 * 7z-specific guard is that an IMAGE fetch from a 7z session runs under the
 * fetch deadline too, because a solid block can make one image extraction
 * cost like a video's. ZIP image fetches keep the vc182 behaviour.
 *
 * vc189 (Note 19): the video cap is 200 MiB uncompressed-only (policy), and
 * the 30 s deadline now wraps ONLY the frame grab — a local operation — never
 * the network extraction (a 50 MiB entry alone is ~17 s of transfer at
 * 3 MB/s, so the vc188 whole-fetch timeout silently killed exactly the
 * posters it was meant to allow). Extraction keeps the byte source's own
 * per-range patience and scroll-away cancellation. Every Failed transition
 * records a reason tag (see [failureReason]) and logs one SafeLog.w line, so
 * a field report can name the drop point instead of just showing an icon.
 *
 * Generated JPEGs live in cacheDir/archive-thumbs/<key>.jpg under a hard 32 MiB
 * LRU cap. Failures are remembered for the process session only and never
 * retried until the app restarts; a failure leaves the row on its generic icon.
 * Two failures are NOT remembered, because they say nothing about the entry:
 * a fetch whose session was superseded mid-flight when another archive was
 * opened (the closed-session race), and a Ready key whose cache file was
 * evicted or externally cleared — both stay retryable and refetch on the next
 * request.
 */
class ArchiveEntryThumbnailStore private constructor(
    private val thumbsDir: File,
    private val remoteArchiveService: RemoteArchiveService,
    private val videoFetchTimeoutMs: Long = VIDEO_FETCH_TIMEOUT_MS
) {

    constructor(context: Context, remoteArchiveService: RemoteArchiveService) : this(
        File(context.cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME),
        remoteArchiveService
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchSemaphore = Semaphore(MAX_CONCURRENT_FETCHES)

    private val states = ConcurrentHashMap<String, MutableStateFlow<ArchiveThumbState>>()
    private val failedKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // vc189 (Note 19): why each failed key failed — one short tag per key
    // (OVER_CAP, FREE_SPACE, TIMEOUT, DECODE_NULL, WRITE_FAILED,
    // EXTRACT:<kind>, INELIGIBLE[:<detail>]). Internal/test-visible so a
    // failure is diagnosable without scraping log output.
    private val failureReasons = ConcurrentHashMap<String, String>()

    /** The recorded failure reason for [cacheKey], or null when it never failed. */
    internal fun failureReason(cacheKey: String): String? = failureReasons[cacheKey]

    /**
     * The single funnel for every remembered-failure transition (vc189):
     * records the reason, logs it once, remembers the key, publishes Failed.
     */
    private fun markFailed(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        reason: String
    ) {
        failureReasons[cacheKey] = reason
        SafeLog.w(TAG, "Archive thumbnail failed [$reason]")
        failedKeys += cacheKey
        flow.value = ArchiveThumbState.Failed
    }

    // In-flight fetches and their waiter counts, guarded by requestLock. A fetch
    // is cancelled when its waiter count drops back to zero.
    private val requestLock = Any()
    private val inFlight = mutableMapOf<String, Deferred<Unit>>()
    private val waiters = mutableMapOf<String, Int>()

    // vc189 (Note 33): keys a force-generate run is fetching. A pinned fetch is
    // NOT cancelled when its last row waiter releases — the run owns it until
    // it settles, which is what makes force-generate immune to the scroll-away
    // restarts the lazy path suffers from.
    private val forcedKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val generationState = MutableStateFlow<ArchiveThumbnailGeneration?>(null)

    /** The running force-generate run's progress, or null when idle (vc189, Note 33). */
    val generationProgress: StateFlow<ArchiveThumbnailGeneration?> =
        generationState.asStateFlow()

    // The single live session (most recent archive only), guarded by sessionLock.
    private val sessionLock = Any()
    private var session: ArchiveThumbnailSession? = null
    private var sessionArchiveId: String? = null

    private val writesSinceEvictionCheck = AtomicInteger(0)

    init {
        // Extraction temps live inside thumbsDir and are deleted in a finally on
        // every fetch; only a process death mid-fetch can orphan one. Sweep those
        // here, once, at store creation (first archive open) instead of extending
        // the application startup sweep, which only covers cacheDir root files.
        scope.launch {
            runCatching {
                // The age threshold keeps this sweep from ever eating a temp that a
                // fetch started moments ago (the sweep and the first fetches race on
                // the IO dispatcher): a live temp is written continuously, so only a
                // temp untouched for the whole threshold can be an orphan.
                val cutoff = System.currentTimeMillis() - TEMP_ORPHAN_MIN_AGE_MS
                thumbsDir.listFiles()
                    ?.filter {
                        it.isFile && it.lastModified() < cutoff &&
                            (it.name.startsWith(TEMP_PREFIX) || it.name.endsWith(PART_SUFFIX))
                    }
                    ?.forEach { it.delete() }
            }
        }
    }

    /** The observable state for [cacheKey]; the initial value already reflects the disk cache. */
    fun state(cacheKey: String): StateFlow<ArchiveThumbState> = stateFlow(cacheKey).asStateFlow()

    /**
     * Asks for the thumbnail of the entry at [entryIndex] in [archiveFile]'s listing.
     * [entryName], [sizeBytes] and [compressedBytes] are the listing's own values
     * for that entry: the listing-level eligibility pre-check runs on them
     * synchronously, before any session is opened, so an ineligible row (wrong
     * kind, over the size cap) causes zero byte-source reads. Pairs with [release].
     */
    fun request(
        cacheKey: String,
        archiveFile: DriveFile,
        entryIndex: Int,
        entryName: String,
        sizeBytes: Long,
        compressedBytes: Long
    ) {
        val flow = stateFlow(cacheKey)
        synchronized(requestLock) {
            waiters[cacheKey] = (waiters[cacheKey] ?: 0) + 1
        }
        if (flow.value is ArchiveThumbState.Ready) {
            val cached = cacheFile(cacheKey)
            if (cached.isFile && cached.length() > 0L) {
                // Cache hit: refresh the LRU timestamp, no fetch, no reads.
                cached.setLastModified(System.currentTimeMillis())
                return
            }
            // Ready in memory but the file is gone (LRU-evicted, or the cache
            // was cleared externally): fall through to the fetch path instead
            // of stranding the row on the generic icon for this process.
        }
        if (cacheKey in failedKeys) {
            flow.value = ArchiveThumbState.Failed
            return
        }
        if (!ArchiveEntryThumbnailPolicy.isEligibleByListing(
                entryName, sizeBytes, compressedBytes, isDirectory = false
            )
        ) {
            // vc189: an over-cap video is the proven primary poster drop, so
            // it gets its own tag instead of the generic ineligible one.
            val reason = if (
                ArchiveEntryThumbnailPolicy.isVideoEntryName(entryName) &&
                sizeBytes > ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
            ) {
                "OVER_CAP"
            } else {
                "INELIGIBLE"
            }
            markFailed(cacheKey, flow, reason)
            return
        }
        startOrJoinFetch(cacheKey, archiveFile, entryIndex)
    }

    /** Starts the fetch for [cacheKey], or joins the one already in flight. */
    private fun startOrJoinFetch(
        cacheKey: String,
        archiveFile: DriveFile,
        entryIndex: Int
    ): Deferred<Unit> = synchronized(requestLock) {
        val existing = inFlight[cacheKey]
        if (existing != null && !existing.isCompleted) {
            existing
        } else {
            scope.async { fetch(cacheKey, archiveFile, entryIndex) }
                .also { inFlight[cacheKey] = it }
        }
    }

    /**
     * FORCE-GENERATE-NOW for one archive (vc189, Note 33 — the zip viewer's
     * "Generate thumbnails" action, mirroring the Gallery/Files action):
     * starts fetching EVERY eligible entry of [archiveFile] immediately —
     * not when its row happens to compose — and returns how many entries
     * were queued (0 = nothing eligible was missing).
     *
     * How this differs from the lazy row path it rescues:
     * - Not composition-gated: entries below the fold generate too, so the
     *   whole archive fills in instead of one screenful at a time.
     * - Pinned: a target's fetch survives every row scroll-away (see
     *   [forcedKeys]) instead of being cancelled and restarted from zero.
     * - Retrying: a target whose earlier lazy attempt was remembered as
     *   Failed has that failure cleared first, so the sometimes-never rows
     *   (one transient error or decode failure, remembered for the whole
     *   process) get their second chance — under the SAME policy limits:
     *   eligibility is re-checked from the listing values, and an entry the
     *   policy refuses is never a target.
     * - Images run before videos (each kind in listing order): a poster
     *   extraction holds the session for its whole download, so running the
     *   archive's one big video first would starve every photo behind it.
     *
     * Already-cached entries are not targets. Progress is published on
     * [generationProgress] until the run settles.
     */
    fun generateAll(
        archiveFile: DriveFile,
        entries: List<ArchiveThumbnailEntryRef>
    ): Int {
        val targets = entries
            .filter { ref ->
                ArchiveEntryThumbnailPolicy.isEligibleByListing(
                    ref.entryName, ref.sizeBytes, ref.compressedBytes, isDirectory = false
                )
            }
            .map { ref ->
                ref to ArchiveEntryThumbnailPolicy.cacheKey(
                    archiveFileId = archiveFile.id,
                    entryIndex = ref.entryIndex,
                    sizeBytes = ref.sizeBytes,
                    compressedBytes = ref.compressedBytes,
                    modifiedAtMillis = ref.modifiedAtMillis
                )
            }
            .filter { (_, cacheKey) ->
                val cached = cacheFile(cacheKey)
                !(cached.isFile && cached.length() > 0L)
            }
            .sortedBy { (ref, _) ->
                if (ArchiveEntryThumbnailPolicy.isVideoEntryName(ref.entryName)) 1 else 0
            }
        if (targets.isEmpty()) return 0

        // Rescue pass: clear remembered failures so gave-up entries retry,
        // and pin every target against scroll-away cancellation for the run.
        for ((_, cacheKey) in targets) {
            if (failedKeys.remove(cacheKey)) {
                failureReasons.remove(cacheKey)
                states[cacheKey]?.let { flow ->
                    if (flow.value is ArchiveThumbState.Failed) {
                        flow.value = ArchiveThumbState.Placeholder
                    }
                }
            }
            forcedKeys += cacheKey
        }

        generationState.value = ArchiveThumbnailGeneration(done = 0, total = targets.size)
        scope.launch {
            var done = 0
            try {
                for ((ref, cacheKey) in targets) {
                    try {
                        startOrJoinFetch(cacheKey, archiveFile, ref.entryIndex).await()
                    } catch (cancelled: CancellationException) {
                        break
                    }
                    done++
                    generationState.value =
                        ArchiveThumbnailGeneration(done = done, total = targets.size)
                }
            } finally {
                for ((_, cacheKey) in targets) {
                    forcedKeys -= cacheKey
                }
                generationState.value = null
            }
        }
        return targets.size
    }

    /**
     * Drops one waiter for [cacheKey]; when the last waiter goes away the fetch
     * (if still running) is cancelled, so scrolling past a row costs no download.
     * A force-generate-pinned fetch is the one exception (vc189, Note 33): the
     * run owns it until it settles, so a scroll-away cannot restart it.
     */
    fun release(cacheKey: String) {
        synchronized(requestLock) {
            val remaining = (waiters[cacheKey] ?: 0) - 1
            if (remaining > 0) {
                waiters[cacheKey] = remaining
                return
            }
            waiters.remove(cacheKey)
            if (cacheKey !in forcedKeys) {
                inFlight.remove(cacheKey)?.cancel()
            }
        }
    }

    private suspend fun fetch(cacheKey: String, archiveFile: DriveFile, entryIndex: Int) {
        val flow = stateFlow(cacheKey)
        val target = cacheFile(cacheKey)
        if (target.isFile && target.length() > 0L) {
            flow.value = ArchiveThumbState.Ready(target)
            return
        }
        var usedSession: ArchiveThumbnailSession? = null
        try {
            fetchSemaphore.withPermit {
                val session = sessionFor(archiveFile)
                usedSession = session
                val info = session.entries().getOrNull(entryIndex)
                if (info == null || !ArchiveEntryThumbnailPolicy.isEligible(info)) {
                    val reason = when {
                        info == null -> "INELIGIBLE"
                        ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name) &&
                            info.sizeBytes > ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES ->
                            "OVER_CAP"
                        info.isEncrypted -> "INELIGIBLE:encrypted"
                        info.method != ArchiveEntryThumbnailPolicy.METHOD_STORED &&
                            info.method != ArchiveEntryThumbnailPolicy.METHOD_DEFLATE ->
                            "INELIGIBLE:method"
                        else -> "INELIGIBLE"
                    }
                    markFailed(cacheKey, flow, reason)
                    return@withPermit
                }
                // The session's parsed record is the authority on the entry's
                // kind, not the row's claim.
                val isVideo = ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name)
                // The cache dir must exist BEFORE the video preflight below
                // reads its usable space: File.getUsableSpace() on a directory
                // that does not exist yet is 0, so on a fresh (or externally
                // cleared) cache dir every video fetch would fail the
                // preflight and be remembered as Failed without ever reaching
                // extraction — including one whose session is then superseded
                // mid-flight, which must stay retryable instead.
                thumbsDir.mkdirs()
                if (isVideo && !ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(
                        info.sizeBytes, thumbsDir.usableSpace
                    )
                ) {
                    // No room for the whole-entry extraction temp (which lives
                    // in thumbsDir — hence THIS directory's space, not the
                    // playback temp dir's): fail before extracting anything.
                    markFailed(cacheKey, flow, "FREE_SPACE")
                    return@withPermit
                }
                // The temp carries the entry's real extension, like the pager's
                // createEntryTempFile: the video frame APIs key off the file
                // they open, while image decode sniffs content, so one naming
                // serves both kinds. The name still starts with TEMP_PREFIX,
                // so the orphan sweep and its age threshold keep covering it.
                val temp = File(
                    thumbsDir,
                    "$TEMP_PREFIX$cacheKey-thumb${thumbnailTempExtension(info.name)}"
                )
                try {
                    var failureReason: String? = null
                    val bitmap = if (isVideo) {
                        // vc189 (Note 19): extraction is NOT under the fetch
                        // deadline any more — it is a whole-entry Telegram
                        // download whose only bounds are the byte source's
                        // per-range patience and scroll-away cancellation.
                        session.extractEntry(info, temp)
                        // The 30 s deadline covers ONLY the frame grab (a
                        // local operation). The wrapper distinguishes a
                        // deadline expiry (null outcome -> TIMEOUT) from a
                        // decode that returned no frame (DECODE_NULL); a real
                        // scroll-away still cancels out through the helper as
                        // CancellationException, never as either failure.
                        val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
                            DecodedFrame(decodeVideoThumbnail(temp))
                        }
                        when {
                            outcome == null -> {
                                failureReason = "TIMEOUT"
                                null
                            }
                            outcome.bitmap == null -> {
                                failureReason = "DECODE_NULL"
                                null
                            }
                            else -> outcome.bitmap
                        }
                    } else if (session.isSevenZ) {
                        // vc189 (Note 2): extracting one entry of a solid 7z
                        // can mean decompressing its whole block, so — unlike
                        // ZIP image fetches, which keep today's unbounded-but-
                        // tiny behaviour — a 7z image fetch runs under the
                        // same deadline as a video frame grab, extract incl.
                        val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
                            session.extractEntry(info, temp)
                            DecodedFrame(decodeThumbnail(temp))
                        }
                        when {
                            outcome == null -> {
                                failureReason = "TIMEOUT"
                                null
                            }
                            outcome.bitmap == null -> {
                                failureReason = "DECODE_NULL"
                                null
                            }
                            else -> outcome.bitmap
                        }
                    } else {
                        session.extractEntry(info, temp)
                        decodeThumbnail(temp).also {
                            if (it == null) failureReason = "DECODE_NULL"
                        }
                    }
                    if (bitmap == null) {
                        markFailed(cacheKey, flow, failureReason ?: "DECODE_NULL")
                        return@withPermit
                    }
                    // Frame-grabs (and, in principle, decodes) are blocking and
                    // non-cancellable: if the row scrolled away while one ran,
                    // do not write a JPEG nobody is waiting for.
                    try {
                        currentCoroutineContext().ensureActive()
                    } catch (cancelled: CancellationException) {
                        bitmap.recycle()
                        throw cancelled
                    }
                    if (!writeJpeg(bitmap, target)) {
                        markFailed(cacheKey, flow, "WRITE_FAILED")
                        return@withPermit
                    }
                } finally {
                    temp.delete()
                }
                flow.value = ArchiveThumbState.Ready(target)
                evictIfNeededThrottled()
            }
        } catch (cancelled: CancellationException) {
            // Not a failure: the row scrolled away. The key stays retryable.
            throw cancelled
        } catch (failure: Exception) {
            if (isSupersededSessionFailure(usedSession, failure)) {
                // Not a failure: opening another archive closed this fetch's
                // session underneath it. The key stays retryable — the next
                // request reopens this archive's session and fetches afresh —
                // instead of being marked Failed for the whole process.
                flow.value = ArchiveThumbState.Placeholder
            } else {
                // vc189: extraction/session failures carry their kind so the
                // log names the drop point (ArchiveException kinds are the
                // archive vocabulary; anything else reports its class name).
                val reason = if (failure is ArchiveException) {
                    "EXTRACT:${failure.kind}"
                } else {
                    "EXTRACT:${failure.javaClass.simpleName}"
                }
                markFailed(cacheKey, flow, reason)
            }
        }
    }

    /**
     * Whether [failure] came from [candidate] having been closed because a
     * different archive's session replaced it. The session-identity check is
     * the primary signal: it catches every superseded failure regardless of
     * the exception type it surfaced as (the session's own `check(!closed)`
     * IllegalStateException when the fetch had not started extracting, or an
     * I/O failure from reading the closed byte source mid-extraction). The
     * closed-session message check is defence in depth for a session closed
     * without a replacement ever being installed.
     */
    private fun isSupersededSessionFailure(
        candidate: ArchiveThumbnailSession?,
        failure: Exception
    ): Boolean {
        if (candidate != null && synchronized(sessionLock) { session !== candidate }) {
            return true
        }
        return failure is IllegalStateException &&
            failure.message?.contains("closed", ignoreCase = true) == true
    }

    /**
     * The session for [archiveFile], opened on first use. Switching archives
     * closes the previous session (see class doc); racing opens for the same
     * archive converge on one session.
     */
    private suspend fun sessionFor(archiveFile: DriveFile): ArchiveThumbnailSession {
        synchronized(sessionLock) {
            session?.takeIf { sessionArchiveId == archiveFile.id }?.let { return it }
        }
        val opened = remoteArchiveService.openThumbnailSession(archiveFile)
        synchronized(sessionLock) {
            val current = session
            if (current != null && sessionArchiveId == archiveFile.id) {
                opened.close()
                return current
            }
            current?.close()
            session = opened
            sessionArchiveId = archiveFile.id
            return opened
        }
    }

    private fun decodeThumbnail(file: File): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createImageThumbnail(
                file,
                Size(
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX,
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX
                ),
                null
            )
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val sample = maxOf(
                1,
                maxOf(options.outWidth, options.outHeight) /
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX
            )
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }
    }.getOrNull()

    /**
     * One poster frame for a video entry (vc188), at the archive decode target
     * (256 px — NOT the gallery store's 512). The mechanism mirrors
     * [AndroidThumbnailStore]'s video decode on API >= Q; below Q it follows
     * the upload picker's retriever pattern (frame at 1 s first — first frames
     * are frequently black — falling back to time 0, OPTION_CLOSEST_SYNC).
     * Any null/exception is the caller's ordinary decode failure: placeholder
     * + type label, remembered for the process session. vc189 (Note 19): a
     * swallowed exception is LOGGED before returning null — vc188's silent
     * runCatching made decode failures indistinguishable from the cap and
     * timeout drops in the field.
     */
    private fun decodeVideoThumbnail(file: File): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createVideoThumbnail(
                file,
                Size(
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX,
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX
                ),
                null
            )
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        FRAME_TIME_US,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX,
                        ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX
                    ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else {
                    retriever.getFrameAtTime(
                        FRAME_TIME_US,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                }
                // Invariant: no cached JPEG larger than the decode target per
                // side — the unscaled fallbacks above can return full frames.
                frame?.let { scaleDownToThumbnailTarget(it) }
            } finally {
                runCatching { retriever.release() }
            }
        }
    } catch (failure: Exception) {
        SafeLog.w(TAG, "Video poster decode threw for ${file.name}", failure)
        null
    }

    /** Scales [bitmap] down to at most the decode target per side; returns it unchanged when already small. */
    private fun scaleDownToThumbnailTarget(bitmap: Bitmap): Bitmap {
        val target = ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= target) return bitmap
        val scale = target.toFloat() / largest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            maxOf(1, (bitmap.width * scale).toInt()),
            maxOf(1, (bitmap.height * scale).toInt()),
            true
        )
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    /**
     * The extraction temp's extension for [entryName]: the entry's own
     * extension, alphanumerics only, length-capped like
     * RemoteArchiveService.createEntryTempFile; ".tmp" when there is none.
     */
    private fun thumbnailTempExtension(entryName: String): String {
        val raw = entryName.substringAfterLast('/').substringAfterLast('\\')
            .substringAfterLast('.', "")
        val clean = raw.filter { it.isLetterOrDigit() }
        return if (clean.isNotEmpty() && clean.length <= MAX_TEMP_EXTENSION_LENGTH) {
            ".$clean"
        } else {
            ".tmp"
        }
    }

    /** Writes [bitmap] as JPEG q82 to [target] via a temp file + rename, so readers never see a partial file. */
    private fun writeJpeg(bitmap: Bitmap, target: File): Boolean {
        val part = File(thumbsDir, target.name + PART_SUFFIX)
        return try {
            val written = part.outputStream().buffered().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            }
            if (!written) {
                false
            } else {
                if (target.exists()) target.delete()
                part.renameTo(target)
            }
        } catch (failure: Exception) {
            false
        } finally {
            bitmap.recycle()
            part.delete()
        }
    }

    /**
     * Enforces the disk cap, checked only every few successful writes (never per
     * row): evicts least-recently-modified thumbnails until the dir is back
     * under [MAX_CACHE_BYTES].
     */
    private fun evictIfNeededThrottled() {
        if (writesSinceEvictionCheck.incrementAndGet() % EVICTION_CHECK_EVERY_WRITES != 0) return
        runCatching {
            val files = thumbsDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(JPEG_SUFFIX) }
                ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_CACHE_BYTES) return
            for (victim in files.sortedBy { it.lastModified() }) {
                if (total <= MAX_CACHE_BYTES) break
                val length = victim.length()
                if (victim.delete()) {
                    total -= length
                    // Keep memory and disk in agreement: a Ready key whose
                    // file was just evicted goes back to Placeholder, so the
                    // next request for a visible row refetches it instead of
                    // returning early on a Ready that points at nothing.
                    val victimKey = victim.name.removeSuffix(JPEG_SUFFIX)
                    states[victimKey]?.let { flow ->
                        if (flow.value is ArchiveThumbState.Ready) {
                            flow.value = ArchiveThumbState.Placeholder
                        }
                    }
                }
            }
        }
    }

    private fun stateFlow(cacheKey: String): MutableStateFlow<ArchiveThumbState> =
        states.computeIfAbsent(cacheKey) {
            val file = cacheFile(cacheKey)
            MutableStateFlow(
                when {
                    cacheKey in failedKeys -> ArchiveThumbState.Failed
                    file.isFile && file.length() > 0L -> ArchiveThumbState.Ready(file)
                    else -> ArchiveThumbState.Placeholder
                }
            )
        }

    private fun cacheFile(cacheKey: String): File = File(thumbsDir, "$cacheKey$JPEG_SUFFIX")

    /** Wraps a decode result so a timeout (null outcome) differs from a null frame. */
    private class DecodedFrame(val bitmap: Bitmap?)

    companion object {
        private const val TAG = "ArchiveThumbs"
        private const val MAX_CONCURRENT_FETCHES = 3
        private const val JPEG_QUALITY = 82
        private const val TEMP_PREFIX = "extract-"
        private const val TEMP_ORPHAN_MIN_AGE_MS = 60_000L
        private const val PART_SUFFIX = ".part"
        private const val JPEG_SUFFIX = ".jpg"
        private const val EVICTION_CHECK_EVERY_WRITES = 8
        private const val MAX_CACHE_BYTES = 32L * 1024 * 1024
        private const val MAX_TEMP_EXTENSION_LENGTH = 16

        /** Poster-frame position for the pre-Q retriever path: 1 second in, in microseconds. */
        private const val FRAME_TIME_US = 1_000_000L

        /**
         * Deadline for a video entry's frame grab ONLY (vc188: whole fetch;
         * vc189 Note 19: rescoped to the decode step, because the extraction
         * half is a network download the deadline was never sized for). 30 s
         * is the codebase's existing per-range patience on Telegram
         * (TelegramMediaByteSource's buffer timeout). The frame APIs are
         * blocking, so the deadline is judged when the decode call returns —
         * it bounds the failure decision, it does not pre-empt the codec.
         */
        const val VIDEO_FETCH_TIMEOUT_MS: Long = 30_000L

        /** Test seam: build a store over an explicit cache dir instead of a Context. */
        internal fun forCacheDir(
            cacheDir: File,
            remoteArchiveService: RemoteArchiveService,
            videoFetchTimeoutMs: Long = VIDEO_FETCH_TIMEOUT_MS
        ): ArchiveEntryThumbnailStore = ArchiveEntryThumbnailStore(
            File(cacheDir, ArchiveEntryThumbnailPolicy.CACHE_DIR_NAME),
            remoteArchiveService,
            videoFetchTimeoutMs
        )
    }
}
