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
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobEvent
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobMachine
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobSnapshot
import com.drdisagree.teledrive.core.archive.ArchiveThumbJobStatus
import com.drdisagree.teledrive.core.archive.ArchiveThumbnailProgressStore
import com.drdisagree.teledrive.core.archive.archiveExtractFailureTag
import com.drdisagree.teledrive.core.archive.archiveFailureTagIsTransient
import com.drdisagree.teledrive.core.archive.archiveThumbStallDetected
import com.drdisagree.teledrive.core.archive.isActive
import com.drdisagree.teledrive.core.archive.ArchiveLyricsSupport
import com.drdisagree.teledrive.core.archive.ArchiveThumbnailSession
import com.drdisagree.teledrive.core.archive.EmbeddedLyricsParser
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.domain.model.DriveFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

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

/**
 * Progress of a batch generation run: [done] of [total] targets settled, for
 * archive [archiveId]. vc210 (Notes 15, 16, 19, 20): the snapshot is keyed
 * per archive (see [ArchiveEntryThumbnailStore.generationProgressByArchive]),
 * carries the job's [status] (queued / running / paused / stalled /
 * completed / cancelled) and names the entry being generated right now —
 * [currentEntryName] + [currentEntrySizeBytes] are what the system
 * notification shows, because the cost of a generation is judged from the
 * current file's name and size ("it could be a 1 GB file").
 */
data class ArchiveThumbnailGeneration(
    val done: Int,
    val total: Int,
    val archiveId: String = "",
    val status: ArchiveThumbJobStatus = ArchiveThumbJobStatus.RUNNING,
    val currentEntryName: String = "",
    val currentEntrySizeBytes: Long = 0L
)

/**
 * The result of an in-zip embedded-lyrics read (vc189, Note 37): [Found]
 * carries the lyrics text exactly as embedded (timestamps included when
 * the file carries them — sync parsing is the player's job); [None] is
 * the explicit, persisted "this file has no embedded lyrics" (never a
 * fabricated or online-fetched substitute); [Unavailable] names why the
 * read could not run, with the store's usual reason tags.
 */
sealed interface ArchiveLyricsResult {
    data class Found(val text: String) : ArchiveLyricsResult
    data object None : ArchiveLyricsResult
    data class Unavailable(val reason: String) : ArchiveLyricsResult
}

/**
 * Which trigger a thumbnail batch run serves (vc189, Notes 33+34 — the two
 * triggers share ONE batch entry point, [ArchiveEntryThumbnailStore.generateBatch]):
 * - [AUTO]: the unprompted pass when an archive opens. Cap-bound and
 *   conservative by design: whole-entry-eligible entries at most
 *   [ArchiveEntryThumbnailPolicy.AUTO_BATCH_MAX_ENTRY_BYTES] each, no
 *   partial-fetch class, no retry of remembered failures, visible rows
 *   first, cancellable at any time.
 * - [SELECTION]: Pranto's deliberate select-and-Generate (the Gallery/Files
 *   shape). The selected set IS the target set: remembered failures are
 *   retried, there is no per-entry size ceiling beyond the policy itself,
 *   and selected entries in the >500 MiB partial class generate by PARTIAL
 *   FETCH ONLY — never a whole-entry download (his hard rule).
 */
internal enum class ArchiveBatchMode { AUTO, SELECTION }

/** One planned batch target: its listing ref, its stable cache key, and whether it is a partial-fetch poster. */
internal data class ArchiveBatchTarget(
    val ref: ArchiveThumbnailEntryRef,
    val cacheKey: String,
    val partial: Boolean
)

/**
 * Plans one batch run (vc189, Notes 33+34): the pure target-selection and
 * ordering half of the batch system, separated from the store so the rules
 * are host-testable without Android. [entries] is the candidate set (AUTO:
 * the whole listing; SELECTION: the selected refs). Rules, in order:
 * already-cached entries are never targets (pay-once: a generated
 * thumbnail is served from the disk cache forever after); ineligible
 * entries are never targets; AUTO additionally drops the partial class,
 * entries above the auto ceiling, and remembered failures (a failure is
 * the selection trigger's rescue job, not the unprompted pass's); ordering
 * is visible rows first (in the order [visibleEntryIndices] gives), then
 * images before videos (a poster extraction holds the archive session for
 * its whole transfer, so photos must not starve behind it), partial-fetch
 * posters last, then listing order.
 */
internal fun planArchiveBatchTargets(
    entries: List<ArchiveThumbnailEntryRef>,
    archiveFileId: String,
    mode: ArchiveBatchMode,
    visibleEntryIndices: List<Int>,
    isCached: (String) -> Boolean,
    isFailed: (String) -> Boolean
): List<ArchiveBatchTarget> {
    val visibleRank = visibleEntryIndices.withIndex()
        .associate { (rank, entryIndex) -> entryIndex to rank }
    return entries
        .mapNotNull { ref ->
            val cacheKey = ArchiveEntryThumbnailPolicy.cacheKey(
                archiveFileId = archiveFileId,
                entryIndex = ref.entryIndex,
                sizeBytes = ref.sizeBytes,
                compressedBytes = ref.compressedBytes,
                modifiedAtMillis = ref.modifiedAtMillis
            )
            if (isCached(cacheKey)) return@mapNotNull null
            val whole = ArchiveEntryThumbnailPolicy.isEligibleByListing(
                ref.entryName, ref.sizeBytes, ref.compressedBytes, isDirectory = false
            )
            val partial = !whole && ArchiveEntryThumbnailPolicy.isPartialVideoEligibleByListing(
                ref.entryName, ref.sizeBytes, isDirectory = false
            )
            // Audio cover art (vc189, Note 36) rides the same planner: a
            // partial-fetch target, but a cheap head-read one, so it is NOT
            // subject to the AUTO size ceiling and ranks with the images.
            val audio = !whole && !partial &&
                ArchiveEntryThumbnailPolicy.isAudioEligibleByListing(
                    ref.entryName, ref.sizeBytes, isDirectory = false
                )
            if (!whole && !partial && !audio) return@mapNotNull null
            if (mode == ArchiveBatchMode.AUTO) {
                if (partial) return@mapNotNull null
                if (!audio &&
                    ref.sizeBytes > ArchiveEntryThumbnailPolicy.AUTO_BATCH_MAX_ENTRY_BYTES
                ) {
                    return@mapNotNull null
                }
                if (isFailed(cacheKey)) return@mapNotNull null
            }
            ArchiveBatchTarget(ref = ref, cacheKey = cacheKey, partial = partial)
        }
        .sortedWith(
            compareBy<ArchiveBatchTarget>(
                { visibleRank[it.ref.entryIndex] ?: Int.MAX_VALUE },
                { if (it.partial) 1 else 0 },
                {
                    if (ArchiveEntryThumbnailPolicy.isVideoEntryName(it.ref.entryName)) 1 else 0
                },
                { it.ref.entryIndex }
            )
        )
}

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
 * the same machinery — same session, same cache dir, same JPEG contract —
 * gated by the policy's video rules (retriever-supported extension, size cap).
 * A video fetch additionally preflights free space for its whole-entry
 * extraction temp. Local-only archives never reach this store (the preview
 * passes no archive file for them), for video exactly as for images.
 *
 * vc189 (Note 33): the zip viewer's Generate thumbnails action mirrors
 * Gallery/Files — SELECTION-based: the selected entries generate on demand
 * through the same batch entry point as the automatic pass (see below),
 * pinned against scroll-away cancellation and retrying remembered failures.
 *
 * vc189 (Note 34) — THE UNIFIED LIFECYCLE, the same one Files/Gallery
 * thumbnails live by: generate ONCE, then the thumbnail STAYS. Generated
 * JPEGs are written to the persistent disk cache
 * (cacheDir/archive-thumbs/<stable key>.jpg — the same cache-dir family and
 * the same clear route as the Files/Gallery store: Free up space →
 * Thumbnails deletes this directory too, and the storage snapshot counts
 * it in the Thumbnails bucket). A fresh store instance re-derives Ready
 * from the disk files, so a generated thumbnail survives leaving the
 * archive AND the process dying; it is served with zero byte-source reads
 * on every later visit until the user clears thumbnails. Opening an
 * archive triggers the AUTO batch ([generateBatch]) in this store's own
 * scope — it survives the viewer being left, never refetches a completed
 * entry, and requeues entries whose session was superseded by another
 * archive opening mid-run. The lazy per-row path above is unchanged and
 * shares the same fetches.
 *
 * vc189 (Note 35): the whole-entry video cap is 500 MiB; entries above it
 * (to 2 GiB) generate posters by PARTIAL FETCH ONLY — ranged reads served
 * to the frame grab through a MediaDataSource, bounded by the policy's
 * fetched-bytes budget — never by downloading the whole entry, in any
 * trigger mode. Entries that cannot be frame-grabbed from partial data
 * keep the placeholder with a PARTIAL_* reason tag.
 *
 * vc189 (Note 2): 7z sessions run through this same store unchanged; the one
 * 7z-specific guard is that an IMAGE fetch from a 7z session runs under the
 * fetch deadline too, because a solid block can make one image extraction
 * cost like a video's. ZIP image fetches keep the vc182 behaviour.
 *
 * vc202 (field notes 1+2): two hardening rules now govern every fetch.
 * (1) MEMORY-BOUNDED + FAILURE-CONTAINED: 7z thumbnail extractions run
 * the shared memory ladder CAPPED at its first rung
 * ([ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB]) — a
 * deliberate open may climb to 1536 MiB (vc205), an unprompted batch may not —
 * and an OutOfMemoryError anywhere in a fetch is caught as THAT entry's
 * remembered failure (tag OOM), never allowed to escape as an Error into
 * the batch's Deferred/scope and kill the process (the vc200 field
 * crash: the app died to the home screen mid-batch inside a solid 7z
 * while ZIP thumbnails, whose decoder needs a 32 KiB window, worked).
 * The batch loop additionally contains any other hard failure per
 * target and continues. (2) DEFLATE partial-class video posters are
 * served from a bounded HEAD PREFIX inflated with early stop and
 * decoded locally ([fetchPartialPosterFromPrefix]) instead of the
 * retriever's random-access pattern, which for a tail-index DEFLATE
 * entry costs ~the whole entry in pulled bytes and died at any honest
 * budget — the vc200 deliberate-budget fix's proven residual.
 * vc203: rule (2)'s serve is now head + TAIL windows in one sparse
 * local file ([fetchPartialPosterFromWindows]): the vc202 head-only
 * prefix could never decode a tail-index (moov-at-end) entry — that
 * was the second 1.3 GB zip failure — while the two-window assembly
 * parses like the real file within the same wire budget.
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
 * Generated JPEGs live in cacheDir/archive-thumbs/<key>.jpg and STAY there:
 * there is no size cap and no eviction (vc189 S13b — the pre-existing 32 MiB
 * LRU from vc182 was removed because it silently contradicted the unified
 * lifecycle: pay each fetch once, never again). The only removal path is the
 * user's own clear, Free up space → Thumbnails, which deletes the whole
 * directory; per-entry invalidation is the disk revalidation in [state].
 * Failures are remembered for the process session only and never
 * retried until the app restarts; a failure leaves the row on its generic icon.
 * vc209 (ITEM 5): failures settled by a BATCH run additionally persist in
 * the archive's `genfail-*.txt` sidecar (see [persistedFailedByArchive]),
 * so after a process death the AUTO pass still skips them and the
 * cumulative progress (settled-before + this run's targets) resumes
 * instead of restarting — the vc208 field shape was three process deaths
 * between visits, each resetting "Generating thumbnails…" to a full
 * total. Lazy per-row failures stay process-session-only, as before.
 * Two failures are NOT remembered, because they say nothing about the entry:
 * a fetch whose session was superseded mid-flight when another archive was
 * opened (the closed-session race), and a Ready key whose cache file was
 * externally cleared — both stay retryable and refetch on the next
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

    // vc191 (S12): the per-poster WIRE budget ledger, keyed by thumbnail
    // cache key. One budget per poster for the life of the process: wire
    // bytes spent by every AUTOMATIC/LAZY attempt accumulate in it, so a
    // retry can never reset the accounting and burn a fresh 32 MiB. An
    // entry leaves the map only when its poster succeeds (the disk cache
    // serves it forever after). vc200: the SELECTION rescue no longer
    // draws from this ledger — it has its own deliberate ledger below —
    // because sharing it is exactly what poisoned the deliberate Generate
    // tap in the field (vc194: PARTIAL_BUDGET, zero reads, on a 1.3 GB zip).
    private val posterWireBudgets =
        ConcurrentHashMap<String, com.drdisagree.teledrive.core.media.PosterWireBudget>()

    // vc200: the DELIBERATE (selection Generate) ledgers, kept SEPARATE
    // from [posterWireBudgets]. The vc194 field failure: one shared 32 MiB
    // ledger per key across every attempt and mode meant lazy/automatic
    // attempts (and the retriever's seek-hop chunk re-pulls they pay for)
    // poisoned the ledger, so Pranto's deliberate Generate tap on a 1.3 GB
    // zip started from an exhausted budget and short-circuited to
    // PARTIAL_BUDGET with zero reads. A deliberate attempt now draws only
    // from this map, at the policy's larger deliberate cap; the automatic
    // ledger and its 32 MiB discipline are untouched.
    private val deliberatePosterWireBudgets =
        ConcurrentHashMap<String, com.drdisagree.teledrive.core.media.PosterWireBudget>()

    // vc200: keys whose in-flight fetch belongs to a SELECTION batch run.
    // generateBatch marks them for the run's lifetime (the same lifetime
    // as their forcedKeys pin); fetchPartialThumbnail reads the mark to
    // pick the deliberate ledger. A lazy request() fetch never sets it.
    private val deliberatePartialKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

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

    /**
     * The ACTIVE batch run's progress, or null when no run is active
     * (vc189, Notes 33+34). vc210: kept for the existing callers/tests, but
     * screens must read [generationProgressByArchive] — this flow alone is
     * what let one archive's counter bleed onto every other archive's
     * header in the vc209 field screenshots.
     */
    val generationProgress: StateFlow<ArchiveThumbnailGeneration?> =
        generationState.asStateFlow()

    // vc210 (Notes 15, 16, 19, 20): PER-ARCHIVE job state. Every archive's
    // snapshot lives in the pure progress store under its own id; the map
    // flow below is the Compose/notification view of it. A screen renders
    // only its own archive's snapshot.
    private val progressStore = ArchiveThumbnailProgressStore()
    private val generationByArchiveState =
        MutableStateFlow<Map<String, ArchiveThumbnailGeneration>>(emptyMap())

    /** Every archive's latest generation snapshot, keyed by archive id (vc210). */
    val generationProgressByArchive: StateFlow<Map<String, ArchiveThumbnailGeneration>> =
        generationByArchiveState.asStateFlow()

    /**
     * vc210 (Note 20): the notification seam. The android app wires this to
     * ArchiveThumbnailNotifier (AppNotifications' thumbnails channel);
     * tests leave it null. Called on the store's IO scope whenever a job's
     * snapshot changes materially (start, new current file, pause, resume,
     * stall, settle) — the notifier throttles its own posts.
     */
    @Volatile
    var generationListener: ((ArchiveThumbnailGeneration) -> Unit)? = null

    /**
     * One archive's batch run (vc210): everything needed to pause it,
     * resume it after a pause/stall, and start it when its turn in the
     * queue comes. [settledKeys] and [nextPassTargets] survive a relaunch,
     * so a resumed run continues where it stopped instead of redoing
     * settled work.
     */
    private class BatchRunContext(
        val archiveFile: DriveFile,
        val mode: ArchiveBatchMode,
        val targets: List<ArchiveBatchTarget>,
        val total: Int,
        val baseDone: Int
    ) {
        val settledKeys: MutableSet<String> = mutableSetOf()
        @Volatile var pauseRequested: Boolean = false
        @Volatile var job: kotlinx.coroutines.Job? = null
    }

    // vc210: runs are QUEUED per archive instead of cancelling each other.
    // The store's single archive session (see sessionFor) means two
    // archives can never truly generate at once — a second archive's
    // session would close the first's mid-fetch — so the honest shape is:
    // one ACTIVE run, further runs QUEUED with their own snapshots, each
    // starting by itself when the active run settles. Leaving the archive
    // screen touches none of this: the runs live in the store's scope,
    // and the store is an app-wide singleton.
    private val batchLock = Any()
    private var activeRun: BatchRunContext? = null
    private val queuedRuns = ArrayDeque<BatchRunContext>()
    private val runsByArchive = mutableMapOf<String, BatchRunContext>()

    /** Publishes [snapshot] to the per-archive store, the map flow, the legacy flow and the listener. */
    private fun publishProgress(snapshot: ArchiveThumbJobSnapshot) {
        progressStore.put(snapshot)
        val generation = snapshot.toGeneration()
        generationByArchiveState.value = progressStore.all().mapValues { it.value.toGeneration() }
        synchronized(batchLock) {
            if (activeRun?.archiveFile?.id == snapshot.archiveId) {
                generationState.value =
                    if (snapshot.status.isActive) generation else null
            }
        }
        generationListener?.invoke(generation)
    }

    /** Updates one archive's snapshot through the pure machine/store and republishes it. */
    private fun updateProgress(
        archiveId: String,
        change: (ArchiveThumbJobSnapshot) -> ArchiveThumbJobSnapshot
    ) {
        progressStore.update(archiveId, change)
        progressStore.snapshot(archiveId)?.let { publishProgress(it) }
    }

    private fun transitionProgress(archiveId: String, event: ArchiveThumbJobEvent) {
        updateProgress(archiveId) { snapshot ->
            snapshot.copy(
                status = ArchiveThumbJobMachine.transition(snapshot.status, event)
            )
        }
    }

    private fun ArchiveThumbJobSnapshot.toGeneration(): ArchiveThumbnailGeneration =
        ArchiveThumbnailGeneration(
            done = done,
            total = total,
            archiveId = archiveId,
            status = status,
            currentEntryName = currentEntryName,
            currentEntrySizeBytes = currentEntrySizeBytes
        )

    // The single live session (most recent archive only), guarded by sessionLock.
    private val sessionLock = Any()
    private var session: ArchiveThumbnailSession? = null
    private var sessionArchiveId: String? = null

    // vc209 (ITEM 5): the PERSISTED failed-key ledger, one sidecar file per
    // archive inside thumbsDir (`genfail-<sha256(archiveId)>.txt`, one cache
    // key per line). Before vc209, remembered failures lived only in the
    // in-memory [failedKeys] set: every process death (the vc208 field
    // session crashed three times between archive visits) forgot them, the
    // planner re-queued every failed entry, and the progress line restarted
    // from a full total — "7/26", then "2/26", then "5/26", never finishing.
    // Now a batch run's failures are written through to the archive's
    // sidecar as they settle (on the batch's IO scope), [generateBatch]
    // re-seeds [failedKeys] from the sidecar before planning, and the AUTO
    // planner skips those entries across process restarts exactly as it
    // skips in-process failures. A key whose JPEG exists is never seeded
    // (the disk cache is the success record; a stale sidecar line for a
    // since-generated entry is ignored and dropped on the next rewrite).
    // The sidecar lives in thumbsDir, so the user's Free up space →
    // Thumbnails clear removes it with the JPEGs it describes. SELECTION
    // runs keep their rescue semantics: they clear the target's in-memory
    // AND persisted failure before retrying it.
    private val persistedFailedLock = Any()
    private val persistedFailedByArchive =
        ConcurrentHashMap<String, MutableSet<String>>()

    /** Loads (once per archive per process) the persisted failed keys for [archiveFile]. */
    private fun loadPersistedFailed(archiveFile: DriveFile): MutableSet<String> =
        loadPersistedFailedById(archiveFile.id)

    /**
     * The by-id loader (vc210): [persistFailedKey] also goes through here,
     * so a failure persisted before any batch ever loaded the sidecar
     * cannot shadow the sidecar's existing keys with a fresh empty set
     * (the pre-vc210 persist path created the set empty, and the loader's
     * early return then never read the file for that archive again).
     */
    private fun loadPersistedFailedById(archiveId: String): MutableSet<String> {
        persistedFailedByArchive[archiveId]?.let { return it }
        val loaded = ConcurrentHashMap.newKeySet<String>()
        runCatching {
            val file = persistedFailedFile(archiveId)
            if (file.isFile) {
                file.useLines(Charsets.UTF_8) { lines ->
                    lines.take(MAX_PERSISTED_FAILED_KEYS)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .forEach { loaded += it }
                }
            }
        }
        // A key with a JPEG on disk is a success, whatever the sidecar says.
        loaded.removeIf { key ->
            val cached = cacheFile(key)
            cached.isFile && cached.length() > 0L
        }
        synchronized(persistedFailedLock) {
            return persistedFailedByArchive.getOrPut(archiveId) { loaded }
        }
    }

    /** Records [cacheKey] as a persisted failure of [archiveId] (write-through append). */
    private fun persistFailedKey(archiveId: String, cacheKey: String) {
        val set = loadPersistedFailedById(archiveId)
        if (!set.add(cacheKey)) return
        runCatching {
            thumbsDir.mkdirs()
            persistedFailedFile(archiveId).appendText("$cacheKey\n", Charsets.UTF_8)
        }
    }

    /** Drops [cacheKey] from [archiveId]'s persisted failures, rewriting the sidecar. */
    private fun unpersistFailedKey(archiveId: String, cacheKey: String) {
        val set = persistedFailedByArchive[archiveId] ?: return
        if (!set.remove(cacheKey)) return
        rewritePersistedFailed(archiveId, set)
    }

    private fun rewritePersistedFailed(archiveId: String, keys: Set<String>) {
        runCatching {
            val file = persistedFailedFile(archiveId)
            if (keys.isEmpty()) {
                file.delete()
            } else {
                thumbsDir.mkdirs()
                file.writeText(keys.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
            }
        }
    }

    private fun persistedFailedFile(archiveId: String): File {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(archiveId.toByteArray(Charsets.UTF_8))
        val hash = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return File(thumbsDir, "$PERSISTED_FAILED_PREFIX$hash.txt")
    }

    init {
        // vc210: the stall watchdog — a slow tick over the per-archive
        // snapshots for the life of the process (the store is an app-wide
        // singleton). The per-target deadline is the primary supervision;
        // this flips a wedged RUNNING job to the honest STALLED state.
        scope.launch {
            while (true) {
                delay(WATCHDOG_INTERVAL_MS)
                runCatching { superviseGeneration() }
            }
        }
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

    /**
     * The observable state for [cacheKey]; the initial value already reflects
     * the disk cache. A Ready whose cache file has since vanished — the
     * unified lifecycle's clear route (Free up space → Thumbnails deletes
     * the whole archive-thumbs directory) — is revalidated back
     * to Placeholder here, so the next request or batch pass regenerates it
     * on the same terms instead of serving a Ready that points at nothing.
     */
    fun state(cacheKey: String): StateFlow<ArchiveThumbState> {
        val flow = stateFlow(cacheKey)
        if (flow.value is ArchiveThumbState.Ready) {
            val cached = cacheFile(cacheKey)
            if (!cached.isFile || cached.length() == 0L) {
                flow.value = ArchiveThumbState.Placeholder
            }
        }
        return flow.asStateFlow()
    }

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
                // Cache hit: no fetch, no reads.
                return
            }
            // Ready in memory but the file is gone (the cache was cleared
            // externally): fall through to the fetch path instead
            // of stranding the row on the generic icon for this process.
        }
        if (cacheKey in failedKeys) {
            flow.value = ArchiveThumbState.Failed
            return
        }
        // The listing gate (vc189, Notes 35+36): whole-entry-eligible
        // entries pass as always; a video in the partial-fetch class and an
        // audio entry (cover art by partial fetch) also pass — their fetches
        // are ranged and budget-bounded, never whole-entry. Only a video
        // above even the partial ceiling is refused here, with its own tag.
        val wholeEligible = ArchiveEntryThumbnailPolicy.isEligibleByListing(
            entryName, sizeBytes, compressedBytes, isDirectory = false
        )
        val partialEligible = !wholeEligible &&
            (ArchiveEntryThumbnailPolicy.isPartialVideoEligibleByListing(
                entryName, sizeBytes, isDirectory = false
            ) || ArchiveEntryThumbnailPolicy.isAudioEligibleByListing(
                entryName, sizeBytes, isDirectory = false
            ))
        if (!wholeEligible && !partialEligible) {
            // vc189: an over-cap video is the proven primary poster drop, so
            // it gets its own tag instead of the generic ineligible one.
            val reason = if (
                ArchiveEntryThumbnailPolicy.isVideoEntryName(entryName) &&
                sizeBytes > ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES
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
     * THE batch entry point (vc189, Notes 33+34): starts generating the
     * planned targets of [entries] for [archiveFile] immediately — not when
     * their rows happen to compose — and returns how many entries were
     * queued (0 = nothing eligible was missing, or an AUTO run for this
     * archive is already in flight). Target selection and ordering are the
     * planner's ([planArchiveBatchTargets]); the mode carries the trigger's
     * rules (see [ArchiveBatchMode]).
     *
     * Lifecycle guarantees (the unified system, Note 34):
     * - The run lives in the STORE's scope (the store is an app-wide
     *   singleton), so leaving the archive viewer — even closing the
     *   archive entirely — does not stop it; only [cancelGeneration], a
     *   SELECTION run for the SAME archive, or process death does.
     * - Every target's fetch is PINNED ([forcedKeys]): row scroll-away
     *   cannot cancel and restart it.
     * - Completed entries land in the persistent disk cache and are never
     *   targets again — on re-entry the planner skips them at zero reads.
     * - If another archive's session supersedes this run's session
     *   mid-flight, the affected fetches end back on Placeholder (never
     *   Failed); the run makes ONE requeue pass over exactly those entries
     *   instead of abandoning them or redoing completed work.
     * - SELECTION runs clear remembered failures for their targets first
     *   (the sometimes-never rescue); AUTO runs never retry failures.
     *
     * Progress is published on [generationProgress] until the run settles.
     *
     * vc210 (Notes 15, 16, 19, 20): a run is now a per-archive JOB (see
     * BatchRunContext): opening another archive no longer cancels this
     * run — it QUEUES behind the active run (the store's single session
     * makes true concurrency impossible) and starts by itself when the
     * active run settles. Each job can be paused, resumed and cancelled
     * per archive ([pauseGeneration], [resumeGeneration],
     * [cancelGeneration]), is supervised against stalls (per-target
     * deadline in the loop + [superviseGeneration]'s watchdog), and
     * publishes its own snapshot on [generationProgressByArchive].
     */
    internal fun generateBatch(
        archiveFile: DriveFile,
        entries: List<ArchiveThumbnailEntryRef>,
        mode: ArchiveBatchMode,
        visibleEntryIndices: List<Int> = emptyList()
    ): Int {
        // vc209 (ITEM 5): re-seed remembered failures from the archive's
        // persisted sidecar BEFORE planning, so an AUTO pass after a
        // process death resumes where the last run left off instead of
        // re-queueing entries that already failed (and re-counting them
        // in the progress total).
        for (key in loadPersistedFailed(archiveFile)) {
            failedKeys += key
        }
        val targets = planArchiveBatchTargets(
            entries = entries,
            archiveFileId = archiveFile.id,
            mode = mode,
            visibleEntryIndices = visibleEntryIndices,
            isCached = { cacheKey ->
                val cached = cacheFile(cacheKey)
                cached.isFile && cached.length() > 0L
            },
            isFailed = { cacheKey -> cacheKey in failedKeys }
        )
        if (targets.isEmpty()) return 0

        synchronized(batchLock) {
            val existing = runsByArchive[archiveFile.id]
            if (existing != null && mode == ArchiveBatchMode.AUTO) {
                // The unprompted pass never restarts or duplicates itself:
                // a queued/running/paused run for this archive already owns
                // this work (vc210 — before, this check only saw the ONE
                // global run, and any other archive's run was cancelled to
                // make room, which is part of why runs died mid-way).
                return 0
            }
            if (existing != null) {
                // A SELECTION run supersedes this archive's own earlier run
                // (never another archive's): cancel its loop; its pinned
                // in-flight fetches still settle into the cache.
                existing.job?.cancel()
                queuedRuns.remove(existing)
                if (activeRun === existing) activeRun = null
                runsByArchive.remove(archiveFile.id)
            }
        }

        // Rescue pass (selection trigger only): clear remembered failures so
        // gave-up entries retry. Both modes pin every target against
        // scroll-away cancellation for the run's lifetime.
        for (target in targets) {
            if (mode == ArchiveBatchMode.SELECTION && failedKeys.remove(target.cacheKey)) {
                // vc209: the rescue also clears the PERSISTED failure, so
                // a later AUTO pass does not re-seed (and re-skip) an entry
                // the deliberate tap is about to retry.
                unpersistFailedKey(archiveFile.id, target.cacheKey)
                failureReasons.remove(target.cacheKey)
                states[target.cacheKey]?.let { flow ->
                    if (flow.value is ArchiveThumbState.Failed) {
                        flow.value = ArchiveThumbState.Placeholder
                    }
                }
            }
            forcedKeys += target.cacheKey
            // vc200: a SELECTION run's partial fetches draw the deliberate
            // budget ledger (see deliberatePosterWireBudgets); AUTO runs
            // never mark, so the unprompted path keeps the shared ledger.
            if (mode == ArchiveBatchMode.SELECTION) {
                deliberatePartialKeys += target.cacheKey
            }
        }

        // vc209 (ITEM 5): CUMULATIVE progress. Before vc209 every run
        // published done = 0 and total = this run's remaining targets, so
        // the header line restarted on every visit even when the disk
        // cache had kept earlier work (and the total silently shrank).
        // The published progress now counts the archive's whole eligible
        // set: entries already settled before this run (JPEG on disk, or
        // a remembered/persisted failure the AUTO planner skipped) start
        // in `done`, and `total` is settled-before + this run's targets —
        // the same total on every visit, with done only ever moving
        // forward across visits. Ineligible entries are never counted
        // (the planner's own eligibility rules decide, via the target /
        // settled classification below).
        val targetKeys = targets.mapTo(HashSet()) { it.cacheKey }
        var settledBefore = 0
        for (ref in entries) {
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                archiveFileId = archiveFile.id,
                entryIndex = ref.entryIndex,
                sizeBytes = ref.sizeBytes,
                compressedBytes = ref.compressedBytes,
                modifiedAtMillis = ref.modifiedAtMillis
            )
            if (key in targetKeys) continue
            val cached = cacheFile(key)
            val isSettled = (cached.isFile && cached.length() > 0L) ||
                (mode == ArchiveBatchMode.AUTO && key in failedKeys)
            if (isSettled) settledBefore += 1
        }
        val progressTotal = settledBefore + targets.size
        // vc210: the run becomes a per-archive job. It starts now when no
        // other archive's run is active, otherwise it QUEUES with its own
        // snapshot (the header of its archive shows "Queued" with its own
        // counter) and starts by itself when the active run settles.
        val context = BatchRunContext(
            archiveFile = archiveFile,
            mode = mode,
            targets = targets,
            total = progressTotal,
            baseDone = settledBefore
        )
        val startNow = synchronized(batchLock) {
            runsByArchive[archiveFile.id] = context
            if (activeRun == null) {
                activeRun = context
                true
            } else {
                queuedRuns.addLast(context)
                false
            }
        }
        publishProgress(
            ArchiveThumbJobSnapshot(
                archiveId = archiveFile.id,
                done = settledBefore,
                total = progressTotal,
                status = if (startNow) {
                    ArchiveThumbJobStatus.RUNNING
                } else {
                    ArchiveThumbJobStatus.QUEUED
                },
                lastProgressAtMillis = System.currentTimeMillis()
            )
        )
        if (startNow) launchRun(context)
        return targets.size
    }

    /**
     * Starts (or restarts, after a pause/stall resume) [context]'s loop.
     * The job is created LAZY and registered on the context BEFORE it
     * starts — the pre-vc210 code assigned the job field after launch{},
     * so a cancel landing in that window cancelled nothing and a fast
     * run's finally could clear the NEXT run's progress state.
     */
    private fun launchRun(context: BatchRunContext) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runBatchLoop(context)
                // A pause landing after the last target settled leaves the
                // snapshot PAUSED with no work left; the machine refuses
                // COMPLETE from PAUSED (a parked job must resume first),
                // so resume it in place before completing.
                if (progressStore.snapshot(context.archiveFile.id)?.status ==
                    ArchiveThumbJobStatus.PAUSED
                ) {
                    context.pauseRequested = false
                    transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.RESUME)
                }
                transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.COMPLETE)
            } catch (cancelled: CancellationException) {
                transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.CANCEL)
                throw cancelled
            } finally {
                for (target in context.targets) {
                    forcedKeys -= target.cacheKey
                    deliberatePartialKeys -= target.cacheKey
                }
                val next = synchronized(batchLock) {
                    if (activeRun === context) activeRun = null
                    if (runsByArchive[context.archiveFile.id] === context) {
                        runsByArchive.remove(context.archiveFile.id)
                    }
                    // Promote only into a FREE slot: cancelGeneration may
                    // already have promoted the next run while this job's
                    // cancellation was still landing.
                    if (activeRun == null) {
                        queuedRuns.removeFirstOrNull()?.also { activeRun = it }
                    } else {
                        null
                    }
                }
                // The finished run's snapshot stays in the per-archive
                // store with its terminal status (its archive's header
                // shows the outcome, not another archive's run); the
                // legacy global flow clears when the active run ends.
                synchronized(batchLock) {
                    if (activeRun == null) generationState.value = null
                }
                if (next != null) {
                    transitionProgress(next.archiveFile.id, ArchiveThumbJobEvent.START)
                    launchRun(next)
                }
            }
        }
        context.job = job
        job.start()
    }

    /**
     * The supervised batch loop (vc210): passes over the run's targets
     * until every target is settled or honestly deferred. Supervision
     * rules, replacing the pre-vc210 loop that could freeze silently:
     * - PAUSE: between targets the loop parks while [BatchRunContext.pauseRequested]
     *   is set; the in-flight fetch (pinned) settles into the cache.
     * - PER-TARGET DEADLINE: each target's fetch is awaited with
     *   [BATCH_TARGET_TIMEOUT_MS]. The pre-vc210 loop awaited one fetch
     *   with NO deadline — and whole-entry extraction is deliberately
     *   not under the frame-grab deadline (vc189 Note 19) — so a byte
     *   source that neither delivered nor errored froze the run at its
     *   current count forever (the 178/257 field stall). A timed-out
     *   target is cancelled, remembered as a STALL_TIMEOUT failure
     *   (persisted like any batch failure), and the run moves on.
     * - REQUEUE: entries left on Placeholder (session superseded
     *   mid-flight) get further passes while a pass keeps settling new
     *   work, bounded by [MAX_BATCH_PASSES]; entries still unsettled
     *   after that stay Placeholder for the next visit — the snapshot
     *   completes with done < total rather than claiming them.
     */
    private suspend fun runBatchLoop(context: BatchRunContext) {
        // On a relaunch (resume after the loop died) settled targets are
        // skipped outright; on the first launch settledKeys is empty and
        // this is the full target list, exactly as before.
        var passTargets = context.targets.filter { it.cacheKey !in context.settledKeys }
        var pass = 0
        while (passTargets.isNotEmpty() && pass < MAX_BATCH_PASSES) {
            pass += 1
            val settledBeforePass = context.settledKeys.size
            runBatchPass(context, passTargets)
            if (context.settledKeys.size == settledBeforePass && pass > 1) break
            passTargets = context.targets.filter { target ->
                target.cacheKey !in context.settledKeys &&
                    states[target.cacheKey]?.value is ArchiveThumbState.Placeholder
            }
        }
    }

    /** Parks while [context]'s pause is requested; cancellation still lands immediately. */
    private suspend fun awaitWhilePaused(context: BatchRunContext) {
        while (context.pauseRequested) {
            currentCoroutineContext().ensureActive()
            delay(PAUSE_POLL_MS)
        }
    }

    /**
     * One pass over [targets] of [context]'s run: awaits each target's
     * (shared, pinned) fetch in plan order, under the per-target deadline,
     * and publishes the run's per-archive progress as targets settle. A
     * cancelled run stops between targets — the in-flight fetch itself is
     * pinned and settles into the cache regardless.
     */
    private suspend fun runBatchPass(
        context: BatchRunContext,
        targets: List<ArchiveBatchTarget>
    ) {
        val archiveFile = context.archiveFile
        for (target in targets) {
            currentCoroutineContext().ensureActive()
            awaitWhilePaused(context)
            // vc210 (Note 20): the snapshot names the current file before
            // its fetch starts — the notification and the header both read
            // "which file, how big" from here.
            updateProgress(archiveFile.id) { snapshot ->
                snapshot.copy(
                    currentEntryName = target.ref.entryName,
                    currentEntrySizeBytes = target.ref.sizeBytes
                )
            }
            val fetch = startOrJoinFetch(target.cacheKey, archiveFile, target.ref.entryIndex)
            try {
                val finished = withTimeoutOrNull(BATCH_TARGET_TIMEOUT_MS) { fetch.await() }
                if (finished == null) {
                    // vc210 supervision: the fetch neither settled nor
                    // errored inside the deadline — cancel it, remember
                    // the entry as a STALL_TIMEOUT failure (persisted
                    // below like any batch failure; a SELECTION rescue can
                    // still retry it deliberately), and MOVE ON. The run
                    // can no longer freeze silently on one entry.
                    fetch.cancel()
                    states[target.cacheKey]?.let { flow ->
                        markFailed(target.cacheKey, flow, "STALL_TIMEOUT")
                    }
                    SafeLog.w(
                        TAG,
                        "Archive thumbnail target exceeded ${BATCH_TARGET_TIMEOUT_MS}ms; " +
                            "marked STALL_TIMEOUT and the run continues"
                    )
                }
            } catch (cancelled: CancellationException) {
                // The batch itself being cancelled stops the run; a shared
                // fetch cancelled by a scroll-away that raced this run's pin
                // only leaves its target unsettled — the requeue pass (or
                // the next trigger) retries it, the run goes on.
                if (!currentCoroutineContext().isActive) throw cancelled
            } catch (failure: Throwable) {
                // vc202: belt-and-braces containment at the batch seam.
                // fetch() already converts every Exception and
                // OutOfMemoryError into a per-entry failure, but no Error
                // from any single entry may ever escape this loop and kill
                // the run (and, via the scope's uncaught handler, the
                // app): the entry stays unsettled, the run goes on.
                SafeLog.w(TAG, "Archive thumbnail batch target failed hard", failure)
            }
            // vc209 (ITEM 5): write the settled outcome through to the
            // archive's persisted ledger as it happens (this loop runs on
            // the store's IO scope): a failure becomes a persisted failure
            // the next process's AUTO pass will skip; a success clears any
            // stale persisted line for the key. vc210 (item f): a TRANSIENT
            // failure (an online-read failure — it says nothing about the
            // entry) is NOT persisted, so a bad network minute cannot
            // poison an entry until a deliberate rescue.
            when (states[target.cacheKey]?.value) {
                is ArchiveThumbState.Failed -> {
                    val tag = failureReason(target.cacheKey).orEmpty()
                    if (!archiveFailureTagIsTransient(tag)) {
                        persistFailedKey(archiveFile.id, target.cacheKey)
                    }
                }
                is ArchiveThumbState.Ready -> unpersistFailedKey(archiveFile.id, target.cacheKey)
                else -> Unit
            }
            if (states[target.cacheKey]?.value !is ArchiveThumbState.Placeholder &&
                context.settledKeys.add(target.cacheKey)
            ) {
                updateProgress(archiveFile.id) { snapshot ->
                    snapshot.copy(
                        done = context.baseDone + context.settledKeys.size,
                        lastProgressAtMillis = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    /**
     * Pauses [archiveId]'s run (vc210, Notes 15+19): the loop parks between
     * targets; the in-flight fetch is pinned and settles into the cache.
     * The snapshot keeps the run's counter, so its archive's header and the
     * notification offer Resume. A queued run has nothing to pause.
     */
    fun pauseGeneration(archiveId: String) {
        val context = synchronized(batchLock) { runsByArchive[archiveId] } ?: return
        if (!ArchiveThumbJobMachine.canPause(
                progressStore.snapshot(archiveId)?.status ?: return
            )
        ) {
            return
        }
        context.pauseRequested = true
        transitionProgress(archiveId, ArchiveThumbJobEvent.PAUSE)
    }

    /**
     * Resumes [archiveId]'s paused or stalled run (vc210): a parked loop is
     * released; a loop that ended (a stall the watchdog surfaced, or a
     * pause that outlived its job) is relaunched from the run's remaining
     * targets — settled work is never redone.
     */
    fun resumeGeneration(archiveId: String) {
        val context = synchronized(batchLock) { runsByArchive[archiveId] } ?: return
        val status = progressStore.snapshot(archiveId)?.status ?: return
        if (!ArchiveThumbJobMachine.canResume(status)) return
        context.pauseRequested = false
        transitionProgress(archiveId, ArchiveThumbJobEvent.RESUME)
        val job = context.job
        if (job == null || !job.isActive) {
            // The loop is gone but the run's context survived: relaunch it
            // as the active run when the slot is free, else re-queue it.
            val startNow = synchronized(batchLock) {
                if (activeRun == null || activeRun === context) {
                    activeRun = context
                    true
                } else {
                    if (context !in queuedRuns) queuedRuns.addLast(context)
                    false
                }
            }
            if (startNow) launchRun(context)
        }
    }

    /**
     * Stops [archiveId]'s batch run (vc210: per archive; vc189, Note 34:
     * the automatic pass is cancellable). In-flight fetches are pinned and
     * still settle into the cache; no further targets are started. The
     * run's snapshot keeps its counter with status CANCELLED.
     */
    fun cancelGeneration(archiveId: String) {
        val context = synchronized(batchLock) {
            runsByArchive.remove(archiveId)?.also {
                queuedRuns.remove(it)
                if (activeRun === it) activeRun = null
            }
        }
        context?.job?.cancel()
        transitionProgress(archiveId, ArchiveThumbJobEvent.CANCEL)
        progressStore.snapshot(archiveId)?.let { snapshot ->
            if (snapshot.status == ArchiveThumbJobStatus.CANCELLED) {
                generationByArchiveState.value =
                    progressStore.all().mapValues { it.value.toGeneration() }
            }
        }
        synchronized(batchLock) {
            if (activeRun == null) generationState.value = null
        }
        // Promote the next queued run, if any: cancelling one archive's
        // job must not strand another archive's queued job forever.
        val next = synchronized(batchLock) {
            if (activeRun == null) {
                queuedRuns.removeFirstOrNull()?.also { activeRun = it }
            } else {
                null
            }
        }
        if (next != null) {
            transitionProgress(next.archiveFile.id, ArchiveThumbJobEvent.START)
            launchRun(next)
        }
    }

    /** Stops the ACTIVE run, whichever archive it belongs to (the pre-vc210 call shape). */
    fun cancelGeneration() {
        val activeId = synchronized(batchLock) { activeRun?.archiveFile?.id }
        if (activeId != null) {
            cancelGeneration(activeId)
        } else {
            generationState.value = null
        }
    }

    /**
     * The stall watchdog (vc210): one pass over the per-archive snapshots,
     * flipping a RUNNING job that has made no progress for the threshold
     * to STALLED (honest, resumable) and logging it. The per-target
     * deadline in [runBatchPass] is the primary defence; this is the
     * backstop for a loop that is alive but not settling anything (e.g.
     * parked on the fetch semaphore by lazy fetches that never settle).
     * Called by the app's supervisor wiring and by tests.
     */
    internal fun superviseGeneration(nowMillis: Long = System.currentTimeMillis()) {
        for ((archiveId, snapshot) in progressStore.all()) {
            if (archiveThumbStallDetected(snapshot, nowMillis)) {
                SafeLog.w(
                    TAG,
                    "Archive thumbnail generation stalled for $archiveId at " +
                        "${snapshot.done}/${snapshot.total}; surfacing STALLED"
                )
                transitionProgress(archiveId, ArchiveThumbJobEvent.STALL)
            }
        }
    }

    /**
     * The embedded lyrics of the audio entry at [entryIndex] in [archiveFile]
     * (vc189, Note 37 lyrics leg — the playback metadata seam for archive
     * entries; S14's player lyrics view consumes this result). Read through
     * the SAME partial tag-read path as the entry's cover art
     * ([EmbeddedLyricsParser] over the session's range reader): the tag
     * block only, never a whole-entry download. The result is cached as a
     * sidecar next to the thumbnail JPEG under the same stable key
     * (`<key>.lyrics`; an EMPTY sidecar is the persisted "none"), so it
     * lives and dies with the unified lifecycle — generated once, served
     * from disk afterwards, removed by the same Free up space →
     * Thumbnails clear that removes the art.
     */
    suspend fun embeddedLyrics(
        archiveFile: DriveFile,
        entryIndex: Int,
        entryName: String,
        sizeBytes: Long,
        compressedBytes: Long,
        modifiedAtMillis: Long
    ): ArchiveLyricsResult {
        val cacheKey = ArchiveEntryThumbnailPolicy.cacheKey(
            archiveFileId = archiveFile.id,
            entryIndex = entryIndex,
            sizeBytes = sizeBytes,
            compressedBytes = compressedBytes,
            modifiedAtMillis = modifiedAtMillis
        )
        val sidecar = File(thumbsDir, "$cacheKey.lyrics")
        if (sidecar.isFile) {
            val text = runCatching { sidecar.readText(Charsets.UTF_8) }.getOrNull()
            return if (text.isNullOrBlank()) {
                ArchiveLyricsResult.None
            } else {
                ArchiveLyricsResult.Found(text)
            }
        }
        if (!ArchiveEntryThumbnailPolicy.isAudioEligibleByListing(
                entryName, sizeBytes, isDirectory = false
            )
        ) {
            return ArchiveLyricsResult.Unavailable("INELIGIBLE")
        }
        return try {
            fetchSemaphore.withPermit {
                val session = sessionFor(archiveFile)
                val info = session.entries().getOrNull(entryIndex)
                    ?: return@withPermit ArchiveLyricsResult.Unavailable("INELIGIBLE")
                if (session.isSevenZ || !ArchiveEntryThumbnailPolicy.isAudioEligible(info)) {
                    return@withPermit ArchiveLyricsResult.Unavailable("PARTIAL_UNSUPPORTED")
                }
                val reader = session.entryRangeReader(
                    info, ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES
                ) ?: return@withPermit ArchiveLyricsResult.Unavailable("PARTIAL_UNSUPPORTED")
                val lyrics = try {
                    EmbeddedLyricsParser.extractLyrics(reader)
                } finally {
                    // vc191 (S12): stop any download-to-EOF the tag read
                    // started at the TDLib layer once the read is over.
                    reader.wireBudget?.settle()
                }
                thumbsDir.mkdirs()
                // Persist both outcomes: the text, or the empty "none"
                // marker — a no-lyrics file is never re-read either.
                runCatching { sidecar.writeText(lyrics.orEmpty(), Charsets.UTF_8) }
                if (lyrics.isNullOrBlank()) {
                    ArchiveLyricsResult.None
                } else {
                    ArchiveLyricsResult.Found(lyrics)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val reason = when (failure) {
                is com.drdisagree.teledrive.core.archive.PartialFetchException ->
                    when (failure.failure) {
                        com.drdisagree.teledrive.core.archive.PartialFetchFailure.BUDGET ->
                            "PARTIAL_BUDGET"
                        com.drdisagree.teledrive.core.archive.PartialFetchFailure.SEEK_BACK ->
                            "PARTIAL_SEEK"
                    }
                is ArchiveException -> "EXTRACT:${failure.kind}"
                else -> "EXTRACT:${failure.javaClass.simpleName}"
            }
            ArchiveLyricsResult.Unavailable(reason)
        }
    }

    /**
     * The synced-lyrics companion text for the audio entry at [entryIndex]
     * (vc189, Note 37 .lrc leg): the text of the same-base-name `.lrc`
     * entry in the same archive folder, found by
     * [ArchiveLyricsSupport.lrcEntryIndex] and read through the session's
     * existing entry extraction (a small text entry — ranged reads, never
     * a whole-archive download). Cached as a `<key>.lrc` sidecar under the
     * same lifecycle as the art and the embedded lyrics (an empty sidecar
     * persists "no companion"). Returns null when the archive has no
     * companion or it cannot be read; S14's parser/display consumes the
     * returned text.
     */
    suspend fun syncedLyricsText(
        archiveFile: DriveFile,
        entryIndex: Int,
        entryName: String,
        sizeBytes: Long,
        compressedBytes: Long,
        modifiedAtMillis: Long
    ): String? {
        val cacheKey = ArchiveEntryThumbnailPolicy.cacheKey(
            archiveFileId = archiveFile.id,
            entryIndex = entryIndex,
            sizeBytes = sizeBytes,
            compressedBytes = compressedBytes,
            modifiedAtMillis = modifiedAtMillis
        )
        val sidecar = File(thumbsDir, "$cacheKey.lrc")
        if (sidecar.isFile) {
            return runCatching { sidecar.readText(Charsets.UTF_8) }
                .getOrNull()?.takeIf { it.isNotBlank() }
        }
        return try {
            fetchSemaphore.withPermit {
                val session = sessionFor(archiveFile)
                val entries = session.entries()
                val lrcIndex = ArchiveLyricsSupport.lrcEntryIndex(entries, entryName)
                thumbsDir.mkdirs()
                if (lrcIndex == null) {
                    runCatching { sidecar.writeText("", Charsets.UTF_8) }
                    return@withPermit null
                }
                val temp = File(thumbsDir, "$TEMP_PREFIX$cacheKey-lrc.tmp")
                try {
                    session.extractEntry(entries[lrcIndex], temp)
                    val bytes = temp.readBytes()
                    val text = if (bytes.size <= LRC_MAX_BYTES) {
                        String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
                    } else {
                        null
                    }
                    runCatching { sidecar.writeText(text.orEmpty(), Charsets.UTF_8) }
                    text?.takeIf { it.isNotBlank() }
                } finally {
                    temp.delete()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            null
        }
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
                // The parsed record is the authority (vc189, Notes 35+36):
                // whole-entry eligibility as always; below it, the two
                // partial-fetch classes — a >500 MiB video (poster frame from
                // ranged reads) and an audio entry (embedded cover art from
                // ranged reads) — ZIP sessions only. Everything else fails
                // here with its reason, before a single entry byte is read.
                val wholeEligible = info != null && ArchiveEntryThumbnailPolicy.isEligible(info)
                val partialVideo = info != null && !wholeEligible && !session.isSevenZ &&
                    ArchiveEntryThumbnailPolicy.isPartialVideoEligible(info)
                val partialAudio = info != null && !wholeEligible && !session.isSevenZ &&
                    ArchiveEntryThumbnailPolicy.isAudioEligible(info)
                if (info == null || (!wholeEligible && !partialVideo && !partialAudio)) {
                    val reason = when {
                        info == null -> "INELIGIBLE"
                        ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name) &&
                            info.sizeBytes >
                            ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES ->
                            "OVER_CAP"
                        ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name) &&
                            info.sizeBytes >
                            ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES &&
                            session.isSevenZ ->
                            "PARTIAL_UNSUPPORTED"
                        ArchiveEntryThumbnailPolicy.isAudioEntryName(info.name) &&
                            session.isSevenZ ->
                            "PARTIAL_UNSUPPORTED"
                        info.isEncrypted -> "INELIGIBLE:encrypted"
                        info.method != ArchiveEntryThumbnailPolicy.METHOD_STORED &&
                            info.method != ArchiveEntryThumbnailPolicy.METHOD_DEFLATE ->
                            "INELIGIBLE:method"
                        else -> "INELIGIBLE"
                    }
                    markFailed(cacheKey, flow, reason)
                    return@withPermit
                }
                if (partialVideo || partialAudio) {
                    fetchPartialThumbnail(cacheKey, flow, session, info, audio = partialAudio)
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
                        session.extractEntry(
                            info, temp,
                            sevenZMaxMemoryLimitKiB =
                                ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
                        )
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
                            session.extractEntry(
                                info, temp,
                                sevenZMaxMemoryLimitKiB =
                                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
                            )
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
                        session.extractEntry(
                            info, temp,
                            sevenZMaxMemoryLimitKiB =
                                ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
                        )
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
            }
        } catch (cancelled: CancellationException) {
            // Not a failure: the row scrolled away. The key stays retryable.
            throw cancelled
        } catch (oom: OutOfMemoryError) {
            // vc202 (7z thumbnail crash): an OutOfMemoryError is an Error,
            // NOT an Exception — before this catch it escaped fetch()
            // entirely, failed the batch's Deferred, and surfaced as an
            // uncaught failure in the store scope's launch, killing the
            // process mid-batch (the field crash: app to home screen
            // during "Generating thumbnails… 0/61" inside a solid 7z,
            // while ZIP thumbnails in the same session worked — a ZIP
            // deflate decoder needs a 32 KiB window, an LZMA decoder
            // allocates its whole declared dictionary). A memory failure
            // is a property of THIS entry on THIS device: remember it as
            // this entry's failure and let the batch continue.
            markFailed(cacheKey, flow, "OOM")
        } catch (failure: Exception) {
            if (isSupersededSessionFailure(usedSession, failure)) {
                // Not a failure: opening another archive closed this fetch's
                // session underneath it. The key stays retryable — the next
                // request reopens this archive's session and fetches afresh —
                // instead of being marked Failed for the whole process.
                flow.value = ArchiveThumbState.Placeholder
            } else {
                // vc189: extraction/session failures carry their kind so the
                // log names the drop point. vc210 (item f): the tag comes
                // from archiveExtractFailureTag, which reads the cause
                // chain — the 7z reader wraps memory-limit refusals,
                // unsupported methods, encryption and transient online-read
                // failures all as ArchiveErrorKind.CORRUPT, and logging
                // them all as EXTRACT:CORRUPT (351 field lines) hid that
                // most were not corruption at all.
                markFailed(cacheKey, flow, archiveExtractFailureTag(failure))
            }
        }
        // vc210 (item f): a failure this fetch remembered is written to the
        // archive's persisted sidecar HERE, at the one funnel every fetch
        // (lazy row, AUTO batch, SELECTION batch) passes through — before
        // vc210 only failures a batch loop happened to observe were
        // persisted, so a failure that settled after its batch was
        // cancelled or superseded, or on the lazy path, was re-attempted
        // on every later visit despite vc209's persistence. Transient
        // tags (online-read) are excluded: they say nothing about the
        // entry. A cancelled fetch rethrows above and never reaches here.
        if (flow.value is ArchiveThumbState.Failed) {
            val tag = failureReason(cacheKey).orEmpty()
            if (!archiveFailureTagIsTransient(tag)) {
                persistFailedKey(archiveFile.id, cacheKey)
            }
        }
    }

    /**
     * The partial-fetch poster/artwork path (vc189, Notes 35+36): the frame
     * grab (video) or embedded-picture read (audio) runs against a
     * [ArchiveEntryMediaDataSource] over the session's range reader, so the
     * ONLY archive bytes pulled are the ranges the retriever actually
     * touches, bounded by the policy's budget — charged since vc191 (S12)
     * in WIRE bytes actually pulled from Telegram, shared across every
     * attempt of the poster, with the underlying TDLib download cancelled
     * when the budget is exhausted and when the attempt settles. No extraction
     * temp, no free-space preflight (nothing whole is ever written), and —
     * Pranto's hard rule — no whole-entry fallback: a budget refusal, a
     * seek the inflate cursor cannot serve, or a decode with no result all
     * end as a remembered failure with the adapter's reason tag, and the
     * row keeps its placeholder.
     */
    private suspend fun fetchPartialThumbnail(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        session: ArchiveThumbnailSession,
        info: com.drdisagree.teledrive.core.archive.ZipEntryInfo,
        audio: Boolean
    ) {
        // vc191 (S12): ONE wire budget per poster (per cache key), kept
        // across attempts — a retry spends only what remains, never a
        // fresh budget. An already-exhausted budget settles the attempt
        // immediately as PARTIAL_BUDGET with zero reads.
        // vc200: WHICH ledger is per-mode. A deliberate SELECTION attempt
        // draws its own ledger at the deliberate cap, so an automatic
        // ledger exhausted by earlier lazy attempts can no longer
        // short-circuit the deliberate tap (the vc194 1.3 GB zip failure);
        // automatic/lazy attempts keep the shared 32 MiB ledger exactly
        // as before. The deliberate ledger is itself shared across
        // deliberate attempts of the same poster (never silently reset),
        // and is dropped on success like the automatic one.
        val deliberate = cacheKey in deliberatePartialKeys
        val ledgers = if (deliberate) deliberatePosterWireBudgets else posterWireBudgets
        val wireBudget = ledgers.computeIfAbsent(cacheKey) {
            com.drdisagree.teledrive.core.media.PosterWireBudget(
                ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(deliberate)
            )
        }
        wireBudget.beginAttempt()
        try {
            fetchPartialThumbnailWithBudget(cacheKey, flow, session, info, audio, wireBudget)
        } finally {
            // Whatever the outcome, the attempt is over: cancel any
            // download-to-EOF its ranged reads started at the TDLib layer.
            wireBudget.settle()
        }
    }

    private suspend fun fetchPartialThumbnailWithBudget(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        session: ArchiveThumbnailSession,
        info: com.drdisagree.teledrive.core.archive.ZipEntryInfo,
        audio: Boolean,
        wireBudget: com.drdisagree.teledrive.core.media.PosterWireBudget
    ) {
        if (wireBudget.isExhausted) {
            markFailed(cacheKey, flow, "PARTIAL_BUDGET")
            return
        }
        val reader = session.entryRangeReader(info, wireBudget)
        if (reader == null) {
            // Defensive: the caller already refused 7z sessions; a null here
            // is the same refusal arriving by the other door.
            markFailed(cacheKey, flow, "PARTIAL_UNSUPPORTED")
            return
        }
        if (!audio && info.method == ArchiveEntryThumbnailPolicy.METHOD_DEFLATE) {
            // vc202: a DEFLATE partial-class VIDEO is served from a bounded
            // head prefix instead of the retriever's random-access pattern
            // (see fetchPartialPosterFromWindows for the full reasoning —
            // the vc200 deliberate-budget fix could not cure this class,
            // because serving a tail index through a forward-only inflate
            // costs ~the whole entry in pulled bytes). vc203: the serve
            // assembles head + tail windows into one sparse file, so a
            // tail-index (moov-at-end) entry — the vc202 residual — parses.
            fetchPartialPosterFromWindows(cacheKey, flow, reader, info)
            return
        }
        val dataSource = ArchiveEntryMediaDataSource(reader)
        val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
            DecodedFrame(
                if (audio) {
                    decodePartialAudioArtwork(dataSource)
                } else {
                    decodePartialVideoThumbnail(dataSource)
                }
            )
        }
        val adapterTag = dataSource.failureTag
        val bitmap = when {
            outcome == null -> {
                markFailed(cacheKey, flow, adapterTag ?: "TIMEOUT")
                return
            }
            outcome.bitmap == null -> {
                // No artwork is a REAL outcome for audio (the file simply
                // carries none) — it gets its own tag, never a fake picture.
                markFailed(
                    cacheKey, flow,
                    adapterTag ?: if (audio) "NO_ART" else "DECODE_NULL"
                )
                return
            }
            else -> outcome.bitmap
        }
        publishPartialBitmap(cacheKey, flow, bitmap)
    }

    /**
     * Publishes one grabbed partial-fetch bitmap (vc189 tail, shared by
     * the random-access grab and the vc202 prefix grab): the retriever
     * calls are blocking and non-cancellable, so if the fetch was
     * cancelled while one ran, no JPEG is written for a row nobody waits
     * for (same rule as the whole-entry path); on success the poster is
     * in the persistent disk cache and will never be fetched again, so
     * its wire-budget ledgers can go.
     */
    private suspend fun publishPartialBitmap(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        bitmap: Bitmap
    ) {
        try {
            currentCoroutineContext().ensureActive()
        } catch (cancelled: CancellationException) {
            bitmap.recycle()
            throw cancelled
        }
        thumbsDir.mkdirs()
        val target = cacheFile(cacheKey)
        if (!writeJpeg(bitmap, target)) {
            markFailed(cacheKey, flow, "WRITE_FAILED")
            return
        }
        posterWireBudgets.remove(cacheKey)
        deliberatePosterWireBudgets.remove(cacheKey)
        flow.value = ArchiveThumbState.Ready(target)
    }

    /**
     * The DEFLATE partial-poster serve (vc202 — the real fix for the
     * 1.3 GB zip Generate failure that vc200's deliberate budget did not
     * cure; vc203 — extended from a head-only prefix to head + tail
     * windows): the entry's HEAD window — at most
     * [ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES]
     * uncompressed bytes — and its TAIL window — at most
     * [ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_TAIL_BYTES] — are
     * inflated in ONE forward pass and written AT THEIR TRUE OFFSETS
     * into a SPARSE local temp of the entry's full length, and the frame
     * grab then runs on that LOCAL FILE through the ordinary whole-entry
     * decode ([decodeVideoThumbnail]).
     *
     * Why the random-access path cannot serve this class: the retriever
     * reads a container the way players do — header, then the index
     * (MP4 moov / MKV cues, conventionally at the TAIL), then the frame's
     * samples. A STORED entry serves those as three small ranged reads.
     * A DEFLATE entry's index can only be reached by inflating forward
     * from byte 0 and discarding ~the whole entry on the way, and every
     * discarded byte is charged to the wire budget — so a tail-index
     * DEFLATE poster needs ~its whole compressed size in pulled bytes
     * and dies at ANY honest budget (32 MiB automatic, 128 MiB
     * deliberate alike), or dies earlier on a seek behind the reader's
     * 2 MiB retained window. That is precisely the vc200 field result.
     * What bounded thumbnailers do instead (the FFmpeg discipline: decode
     * forward from the head, stop at the first frame) needs only the
     * head: container headers and the first cluster/GOP live there in
     * every layout a poster can honestly be made from, and a truncated
     * local file is a file the retriever already knows how to fail
     * softly on.
     *
     * vc203 — why windows, and why the vc202 head-only serve was not
     * enough: a head-only file can never carry a tail index, so a
     * moov-at-end MP4 (the standard layout ffmpeg and most muxers
     * write) failed DECODE_NULL by design (proven on a synthetic
     * 97 MiB moov-at-tail DEFLATE entry: the prefix file's frame grab
     * dies with "moov atom not found", while the two-window sparse
     * file yields the identical frame to the full entry). Assembling
     * head + tail at true offsets in a sparse file of the entry's true
     * length makes the container walk exactly like the real file: the
     * parser skips the (zero-filled) middle by the head boxes' own
     * declared sizes and lands on the real index bytes in the tail
     * window; the first frame's samples sit in the head window in this
     * layout. Still honestly excluded, by bound not by oversight: a
     * DEFLATE entry whose compressed size exceeds the poster's wire
     * budget (the inflate pass is charged per pulled byte, as before)
     * fails PARTIAL_BUDGET; an index larger than the tail window, or a
     * first frame whose samples sit in NEITHER window (deep-mid-entry
     * first frame), fails DECODE_NULL. The window inflate is a network
     * extraction, so — per the vc189 Note 19 discipline — it is NOT
     * under the frame-grab deadline; only the local decode is. The temp
     * is always deleted; on disk it allocates only its window blocks
     * (sparse), never the entry's full size.
     */
    private suspend fun fetchPartialPosterFromWindows(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        reader: com.drdisagree.teledrive.core.archive.ZipEntryRangeReader,
        info: com.drdisagree.teledrive.core.archive.ZipEntryInfo
    ) {
        thumbsDir.mkdirs()
        val temp = File(
            thumbsDir,
            "$TEMP_PREFIX$cacheKey-poster${thumbnailTempExtension(info.name)}"
        )
        try {
            val written = try {
                java.io.RandomAccessFile(temp, "rw").use { sparse ->
                    // Sparse assembly: the file's LENGTH is the entry's
                    // true size, but only the window spans are ever
                    // written — the middle stays unallocated holes that
                    // read back as zeros.
                    sparse.setLength(info.sizeBytes)
                    reader.copyHeadAndTailTo(
                        ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES,
                        ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_TAIL_BYTES
                    ) { offset, bytes, start, count ->
                        sparse.seek(offset)
                        sparse.write(bytes, start, count)
                    }
                }
            } catch (refusal: com.drdisagree.teledrive.core.archive.PartialFetchException) {
                markFailed(
                    cacheKey, flow,
                    when (refusal.failure) {
                        com.drdisagree.teledrive.core.archive.PartialFetchFailure.BUDGET ->
                            "PARTIAL_BUDGET"
                        com.drdisagree.teledrive.core.archive.PartialFetchFailure.SEEK_BACK ->
                            "PARTIAL_SEEK"
                    }
                )
                return
            } catch (failure: ArchiveException) {
                // vc210 (item f): cause-chain tag, as in fetch().
                markFailed(cacheKey, flow, archiveExtractFailureTag(failure))
                return
            }
            if (written <= 0L) {
                markFailed(cacheKey, flow, "DECODE_NULL")
                return
            }
            val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
                DecodedFrame(decodeVideoThumbnail(temp))
            }
            when {
                outcome == null -> {
                    markFailed(cacheKey, flow, "TIMEOUT")
                    return
                }
                outcome.bitmap == null -> {
                    markFailed(cacheKey, flow, "DECODE_NULL")
                    return
                }
                else -> publishPartialBitmap(cacheKey, flow, outcome.bitmap)
            }
        } finally {
            temp.delete()
        }
    }

    /**
     * One poster frame for a >500 MiB video entry, grabbed through the
     * ranged [dataSource] (vc189, Note 35): the retriever seeks to the
     * container index and the frame's sample ranges itself — head or tail,
     * wherever they live — and the range reader serves exactly those. The
     * frame position mirrors the whole-entry pre-Q retriever pattern
     * (1 s in, first frame as fallback), scaled to the archive target.
     */
    private fun decodePartialVideoThumbnail(
        dataSource: android.media.MediaDataSource
    ): Bitmap? = try {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(dataSource)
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
            frame?.let { scaleDownToThumbnailTarget(it) }
        } finally {
            runCatching { retriever.release() }
        }
    } catch (failure: Throwable) {
        // vc202: Throwable, not Exception — a decode-side OutOfMemoryError
        // must land here as "no frame", never escape as a process kill.
        SafeLog.w(TAG, "Partial-fetch poster decode threw", failure)
        null
    }

    /**
     * The embedded cover art of an in-zip audio entry, read through the
     * ranged [dataSource] (vc189, Note 36): the retriever parses the
     * metadata (at the file head for the tag formats) and returns the
     * picture bytes it finds; no picture bytes means the file carries no
     * artwork and the caller records NO_ART — a placeholder, never a
     * fabricated image. The art is scaled to the same 256 px target as
     * every archive thumbnail before it is cached.
     */
    private fun decodePartialAudioArtwork(
        dataSource: android.media.MediaDataSource
    ): Bitmap? = try {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(dataSource)
            val picture = retriever.embeddedPicture
            picture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?.let { scaleDownToThumbnailTarget(it) }
            }
        } finally {
            runCatching { retriever.release() }
        }
    } catch (failure: Throwable) {
        // vc202: see decodePartialVideoThumbnail — decode Errors are
        // contained as "no artwork", never a process kill.
        SafeLog.w(TAG, "Partial-fetch artwork decode threw", failure)
        null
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
    } catch (failure: Throwable) {
        // vc202: see decodePartialVideoThumbnail — decode Errors are
        // contained as "no frame", never a process kill.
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
        private const val MAX_TEMP_EXTENSION_LENGTH = 16

        /** vc209: file prefix of the per-archive persisted-failure sidecars in thumbsDir. */
        private const val PERSISTED_FAILED_PREFIX = "genfail-"

        /**
         * vc210: the batch loop's per-target deadline — see runBatchLoop.
         * Matches the stall watchdog's threshold
         * (ARCHIVE_THUMB_STALL_THRESHOLD_MS): the slowest honest AUTO
         * target (50 MiB ceiling) needs ~100 s at a poor 0.5 MB/s, so
         * 180 s only ever fires on a fetch that is truly stuck.
         */
        private const val BATCH_TARGET_TIMEOUT_MS: Long = 180_000L

        /** vc210: requeue passes over superseded (Placeholder) targets before the run settles. */
        private const val MAX_BATCH_PASSES: Int = 3

        /** vc210: how often a paused batch loop re-checks its pause flag. */
        private const val PAUSE_POLL_MS: Long = 200L

        /** vc210: the stall watchdog's tick (the threshold it enforces is 180 s). */
        private const val WATCHDOG_INTERVAL_MS: Long = 30_000L

        /** vc209: a persisted-failure sidecar never legitimately holds more keys than the listing cap. */
        private const val MAX_PERSISTED_FAILED_KEYS = 200_000

        /** A .lrc companion larger than this is not a lyrics file in any real library; it is not read. */
        private const val LRC_MAX_BYTES: Int = 1024 * 1024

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
