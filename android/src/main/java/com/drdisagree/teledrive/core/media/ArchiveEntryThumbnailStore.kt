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
import com.drdisagree.teledrive.core.archive.ArchiveThumbOutcome
import com.drdisagree.teledrive.core.archive.ArchiveThumbRoute
import com.drdisagree.teledrive.core.archive.ArchiveThumbRunCounter
import com.drdisagree.teledrive.core.archive.ArchiveThumbnailProgressStore
import com.drdisagree.teledrive.core.archive.PriorityPermitGate
import com.drdisagree.teledrive.core.archive.archiveThumbFailureIsSkipped
import com.drdisagree.teledrive.core.archive.archiveThumbRateBytesPerSecond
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
import java.util.concurrent.atomic.AtomicLong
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
    val modifiedAtMillis: Long,
    /**
     * vc240: the entry's data offset in the archive file (ZIP local
     * header offset), or -1 when the listing does not carry it (7z,
     * local listings). The batch planner sweeps in offset order so the
     * TDLib download prefix keeps growing forward instead of restarting
     * on every kind-grouped backward jump.
     */
    val dataOffset: Long = -1L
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
    val currentEntrySizeBytes: Long = 0L,
    /** vc240 funnel counts; done + failed + skipped + left == total at every publish. */
    val failed: Int = 0,
    val skipped: Int = 0,
    val listingTotal: Int = 0,
    val autoMode: Boolean = false,
    val pausing: Boolean = false,
    val currentWillFinish: Boolean = false,
    val queuedBehindArchiveId: String = "",
    val wireBytesPulled: Long = 0L,
    val rateBytesPerSecond: Long = 0L
) {
    val settled: Int get() = done + failed + skipped
    val left: Int get() = (total - settled).coerceAtLeast(0)
}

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
    val candidates = entries.mapNotNull { ref ->
        val cacheKey = ArchiveEntryThumbnailPolicy.cacheKey(
            archiveFileId = archiveFileId,
            entryIndex = ref.entryIndex,
            sizeBytes = ref.sizeBytes,
            compressedBytes = ref.compressedBytes,
            modifiedAtMillis = ref.modifiedAtMillis
        )
        if (isCached(cacheKey)) return@mapNotNull null
        val route = ArchiveEntryThumbnailPolicy.routeByListing(
            ref.entryName, ref.sizeBytes, isDirectory = false
        )
        if (route == ArchiveThumbRoute.INELIGIBLE) return@mapNotNull null
        if (mode == ArchiveBatchMode.AUTO) {
            // vc240: AUTO takes the auto-eligible set only (video at most
            // the 50 MiB ceiling, partial posters included under it);
            // bigger entries are named in the header, not silently absent.
            if (!ArchiveEntryThumbnailPolicy.isAutoEligibleByListing(
                    ref.entryName, ref.sizeBytes, isDirectory = false
                )
            ) {
                return@mapNotNull null
            }
            if (isFailed(cacheKey)) return@mapNotNull null
        }
        ArchiveBatchTarget(
            ref = ref,
            cacheKey = cacheKey,
            partial = route != ArchiveThumbRoute.WHOLE
        )
    }
    // vc240 (speed C): visible rows first, then ONE forward sweep in
    // archive data-offset order (listing index as proxy when offsets are
    // unavailable) — no kind grouping, whose backward jumps restarted
    // the TDLib download and threw away its prefix. Inside a small
    // lookahead window, cheap-first (expected wire) so the count climbs
    // fast without breaking locality.
    val visible = candidates
        .filter { it.ref.entryIndex in visibleRank }
        .sortedBy { visibleRank[it.ref.entryIndex] }
    val rest = candidates.filter { it.ref.entryIndex !in visibleRank }
    val useOffsets = rest.isNotEmpty() && rest.all { it.ref.dataOffset >= 0L }
    fun sweepKey(target: ArchiveBatchTarget): Long =
        if (useOffsets) target.ref.dataOffset else target.ref.entryIndex.toLong()
    fun expectedWire(target: ArchiveBatchTarget): Long {
        val ref = target.ref
        val deliberate = mode == ArchiveBatchMode.SELECTION
        return when {
            ArchiveEntryThumbnailPolicy.isAudioEntryName(ref.entryName) ->
                ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(
                    deliberate, ref.sizeBytes, audio = true
                )
            target.partial -> ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(
                deliberate, ref.sizeBytes, audio = false
            )
            ref.compressedBytes > 0L -> ref.compressedBytes
            else -> ref.sizeBytes
        }
    }
    val swept = rest
        .sortedWith(compareBy<ArchiveBatchTarget>({ sweepKey(it) }, { it.ref.entryIndex }))
        .chunked(PLAN_LOOKAHEAD_WINDOW)
        .flatMap { window ->
            window.sortedWith(
                compareBy<ArchiveBatchTarget>({ expectedWire(it) }, { sweepKey(it) })
            )
        }
    return visible + swept
}

/** vc240: cheap-first lookahead window inside the offset sweep (see planner). */
internal const val PLAN_LOOKAHEAD_WINDOW: Int = 16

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

    // vc240 (speed D): the pipeline gates. ONE network extractor (the
    // session is one pipe; TDLib keeps one download per file) + TWO
    // decode workers, so decode/JPEG of entry N overlaps the transfer of
    // N+1 instead of the batch awaiting one whole fetch at a time.
    // Lazy visible rows take the priority lane and preempt queued batch
    // work, never an in-flight transfer.
    private val networkGate = PriorityPermitGate(permits = 1)
    private val decodeGate = PriorityPermitGate(permits = 2)

    /** vc240: fetch phases, for cancel/pause truth and the >50% scroll-away rule. */
    private enum class FetchPhase { QUEUED, NETWORK, DECODE }
    private val fetchPhases = ConcurrentHashMap<String, FetchPhase>()
    private val fetchTickets = ConcurrentHashMap<String, PriorityPermitGate.Ticket>()
    private val fetchProgress = ConcurrentHashMap<String, () -> Double>()
    private val fetchNetworkStartedAt = ConcurrentHashMap<String, Long>()
    private val fetchArchives = ConcurrentHashMap<String, String>()

    // vc240 (speed E): fetches past half transferred when their last row
    // leaves land in the cache instead of being cancelled and restarted
    // from byte 0 on re-scroll (pay-once).
    private val landInCacheKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
        reason: String,
        archiveId: String = ""
    ) {
        failureReasons[cacheKey] = reason
        SafeLog.w(TAG, "Archive thumbnail failed [$reason]")
        failedKeys += cacheKey
        flow.value = ArchiveThumbState.Failed
        // vc240: count at the funnel, whoever produced the settle.
        if (archiveId.isNotEmpty()) {
            settleAtFunnel(
                archiveId, cacheKey,
                if (archiveThumbFailureIsSkipped(reason)) {
                    ArchiveThumbOutcome.SKIPPED
                } else {
                    ArchiveThumbOutcome.FAILED
                }
            )
        }
    }

    /** vc240: the Ready funnel — publishes the state and counts the settle once. */
    private fun publishReady(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        file: File,
        archiveId: String
    ) {
        flow.value = ArchiveThumbState.Ready(file)
        settleAtFunnel(archiveId, cacheKey, ArchiveThumbOutcome.DONE)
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
        val counter: ArchiveThumbRunCounter,
        val listingTotal: Int
    ) {
        val targetsByKey: Map<String, ArchiveBatchTarget> =
            targets.associateBy { it.cacheKey }
        val planIndexByKey: Map<String, Int> =
            targets.withIndex().associate { (index, target) -> target.cacheKey to index }

        @Volatile var pauseRequested: Boolean = false
        @Volatile var cancelRequested: Boolean = false
        @Volatile var job: kotlinx.coroutines.Job? = null

        /** Keys the producer has launched and not yet seen settle. */
        val launchedKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Live visible-row ranks for reprioritising queued targets (speed E). */
        @Volatile var visibleRank: Map<Int, Int> = emptyMap()

        /** Measured wire bytes pulled for this run (funnel-accounted per fetch). */
        val wireBytesPulled = AtomicLong(0L)

        @Volatile var activeStartedAtMillis: Long = 0L
        @Volatile var accumulatedActiveMillis: Long = 0L
        @Volatile var pauseBeganAtMillis: Long = 0L

        fun activeMillis(now: Long): Long {
            val segment = if (activeStartedAtMillis > 0L) {
                (now - activeStartedAtMillis).coerceAtLeast(0L)
            } else {
                0L
            }
            return accumulatedActiveMillis + segment
        }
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
    /** vc245: archives the user cancelled; AUTO never restarts them. */
    private val cancelledArchives: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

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
                status = ArchiveThumbJobMachine.transition(snapshot.status, event),
                // vc240: START/RESUME reset the stall clock — before, a
                // resume from STALLED re-stalled within one watchdog tick
                // because lastProgressAtMillis never moved.
                lastProgressAtMillis = if (
                    event == ArchiveThumbJobEvent.START ||
                    event == ArchiveThumbJobEvent.RESUME
                ) {
                    System.currentTimeMillis()
                } else {
                    snapshot.lastProgressAtMillis
                },
                queuedBehindArchiveId = if (event == ArchiveThumbJobEvent.START) {
                    ""
                } else {
                    snapshot.queuedBehindArchiveId
                }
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
            currentEntrySizeBytes = currentEntrySizeBytes,
            failed = failed,
            skipped = skipped,
            listingTotal = listingTotal,
            autoMode = autoMode,
            pausing = pausing,
            currentWillFinish = currentWillFinish,
            queuedBehindArchiveId = queuedBehindArchiveId,
            wireBytesPulled = wireBytesPulled,
            rateBytesPerSecond = rateBytesPerSecond
        )

    /**
     * vc240: republishes [context]'s snapshot from its funnel counter and
     * measured wire/rate, preserving status/current-entry unless [change]
     * overrides them. The one publish shape for settle, wire, current
     * file, pause and queue updates, so header and notification always
     * read the same counts.
     */
    private fun publishRun(
        context: BatchRunContext,
        change: (ArchiveThumbJobSnapshot) -> ArchiveThumbJobSnapshot = { it }
    ) {
        val now = System.currentTimeMillis()
        updateProgress(context.archiveFile.id) { snapshot ->
            change(
                snapshot.copy(
                    done = context.counter.done,
                    failed = context.counter.failed,
                    skipped = context.counter.skipped,
                    total = context.counter.total,
                    listingTotal = context.listingTotal,
                    autoMode = context.mode == ArchiveBatchMode.AUTO,
                    pausing = context.pauseRequested &&
                        snapshot.status == ArchiveThumbJobStatus.RUNNING,
                    wireBytesPulled = context.wireBytesPulled.get(),
                    rateBytesPerSecond = archiveThumbRateBytesPerSecond(
                        context.wireBytesPulled.get(), context.activeMillis(now)
                    )
                )
            )
        }
    }

    /**
     * vc240: the settlement funnel. Every fetch settle for a key in a
     * run's target set counts exactly once in that run — batch pipeline,
     * lazy row and selection alike — so the header can never sit at 0
     * while row thumbnails land (the vc239 NAVELLA shape). A settle
     * after INCOMPLETE can complete the run; a settle after CANCELLED
     * still counts (the current file finishing is the truth the header
     * promised).
     */
    private fun settleAtFunnel(archiveId: String, cacheKey: String, outcome: ArchiveThumbOutcome) {
        val contexts = synchronized(batchLock) {
            runsByArchive.values.filter { it.archiveFile.id == archiveId }
        }
        for (context in contexts) {
            if (context.counter.settle(cacheKey, outcome)) {
                publishRun(context) { snapshot ->
                    snapshot.copy(
                        lastProgressAtMillis = System.currentTimeMillis(),
                        status = if (
                            context.counter.isComplete &&
                            snapshot.status == ArchiveThumbJobStatus.INCOMPLETE
                        ) {
                            ArchiveThumbJobStatus.COMPLETED
                        } else {
                            snapshot.status
                        }
                    )
                }
            }
        }
    }

    /** vc240: measured wire accounting for one fetch, charged to runs owning [cacheKey]. */
    private fun accountWire(archiveId: String, cacheKey: String, wireBytes: Long) {
        if (wireBytes <= 0L) return
        val contexts = synchronized(batchLock) {
            runsByArchive.values.filter {
                it.archiveFile.id == archiveId && it.counter.contains(cacheKey)
            }
        }
        for (context in contexts) {
            context.wireBytesPulled.addAndGet(wireBytes)
            publishRun(context) { snapshot ->
                // Wire flowing is progress: the stall watchdog must not
                // call an honest long transfer stalled.
                snapshot.copy(lastProgressAtMillis = System.currentTimeMillis())
            }
        }
    }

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
        // The listing gate (vc240 route): images and small videos fetch
        // whole; video over 8 MiB and audio fetch partial (ranged,
        // budget-bounded, never whole). Only a video above even the
        // partial ceiling is refused here, with its own tag.
        val route = ArchiveEntryThumbnailPolicy.routeByListing(
            entryName, sizeBytes, isDirectory = false
        )
        if (route == ArchiveThumbRoute.INELIGIBLE) {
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
            markFailed(cacheKey, flow, reason, archiveFile.id)
            return
        }
        // vc240 archive switch: one extractor pipe means a lazy fetch
        // for the archive just opened would queue behind the previous
        // archive's lazy fetch — but opening B supersedes A's session
        // anyway, so A's unpinned lazy fetches are dropped back to
        // Placeholder (retryable, never Failed) and B proceeds at once.
        // Batch targets are pinned (forcedKeys) and never dropped here:
        // a running generation keeps its pipe, B's rows take the
        // priority lane behind the current transfer.
        for ((otherKey, otherArchive) in fetchArchives) {
            if (otherArchive != archiveFile.id && otherKey !in forcedKeys) {
                synchronized(requestLock) { inFlight[otherKey] }?.cancel()
            }
        }
        startOrJoinFetch(cacheKey, archiveFile, entryIndex, priority = PRIORITY_LAZY)
    }

    /**
     * Starts the fetch for [cacheKey], or joins the one already in
     * flight (single-flight: lazy + batch on one key = one wire fetch).
     * vc240: joining at a higher [priority] boosts the queued fetch's
     * network ticket — a visible row preempts queued batch work, never
     * an in-flight transfer.
     */
    private fun startOrJoinFetch(
        cacheKey: String,
        archiveFile: DriveFile,
        entryIndex: Int,
        priority: Int = PRIORITY_BATCH
    ): Deferred<Unit> {
        val deferred = synchronized(requestLock) {
            val existing = inFlight[cacheKey]
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                scope.async { fetch(cacheKey, archiveFile, entryIndex, priority) }
                    .also {
                        inFlight[cacheKey] = it
                        fetchArchives[cacheKey] = archiveFile.id
                    }
            }
        }
        fetchTickets[cacheKey]?.boost(priority)
        return deferred
    }

    /**
     * vc240 (speed E): live visible rows reprioritise [archiveId]'s run:
     * queued targets whose rows are visible jump the producer queue and
     * their network tickets boost to the lazy lane. In-flight transfers
     * are never interrupted.
     */
    fun updateVisibleEntries(archiveId: String, visibleEntryIndices: List<Int>) {
        val context = synchronized(batchLock) { runsByArchive[archiveId] } ?: return
        val rank = visibleEntryIndices.withIndex()
            .associate { (index, entryIndex) -> entryIndex to index }
        context.visibleRank = rank
        for (target in context.targets) {
            if (target.ref.entryIndex in rank) {
                fetchTickets[target.cacheKey]?.boost(PRIORITY_LAZY)
            }
        }
    }

    /** Runs [block] holding the single network-extractor permit (vc240 pipeline). */
    private suspend fun <T> withNetworkPermit(priority: Int, block: suspend () -> T): T {
        val ticket = networkGate.acquireTicket(priority)
        try {
            ticket.await()
            return block()
        } finally {
            ticket.release()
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
        // vc245: cancelled means cancelled. Reopening the archive
        // (AUTO) must not restart generation; only a deliberate
        // SELECTION run clears the cancelled mark.
        if (mode == ArchiveBatchMode.AUTO && archiveFile.id in cancelledArchives) {
            return 0
        }
        if (mode == ArchiveBatchMode.SELECTION) {
            cancelledArchives -= archiveFile.id
        }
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
        // vc240: an existing live run owns this archive's work. AUTO
        // never duplicates itself; an INCOMPLETE remainder is superseded
        // by the fresh plan (next visit retries); SELECTION supersedes
        // any earlier run of THIS archive (never another archive's).
        synchronized(batchLock) {
            val existing = runsByArchive[archiveFile.id]
            val existingStatus = progressStore.snapshot(archiveFile.id)?.status
            if (existing != null && mode == ArchiveBatchMode.AUTO &&
                existingStatus != null && existingStatus.isActive
            ) {
                return 0
            }
            if (existing != null) {
                existing.job?.cancel()
                queuedRuns.remove(existing)
                if (activeRun === existing) activeRun = null
                runsByArchive.remove(archiveFile.id)
            }
        }
        if (targets.isEmpty()) {
            // Nothing to generate: clear any terminal snapshot so a
            // stale INCOMPLETE/CANCELLED line does not outlive the work
            // it described (lazy settles may have finished it since).
            val status = progressStore.snapshot(archiveFile.id)?.status
            if (status != null && !status.isActive) {
                progressStore.remove(archiveFile.id)
                generationByArchiveState.value =
                    progressStore.all().mapValues { it.value.toGeneration() }
            }
            return 0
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

        // vc240: CUMULATIVE, ELIGIBLE-ONLY progress. The total is this
        // mode's eligible set: already-settled eligible entries start in
        // done/failed/skipped (split, not merged into done), targets are
        // the left remainder, and ineligible or AUTO-excluded entries
        // never inflate the total (the vc239 defect: any cached JPEG or
        // stale failure among non-targets counted). The header names the
        // automatic subset against listingTotal instead.
        val targetKeys = targets.mapTo(HashSet()) { it.cacheKey }
        var baseDone = 0
        var baseFailed = 0
        var baseSkipped = 0
        for (ref in entries) {
            val key = ArchiveEntryThumbnailPolicy.cacheKey(
                archiveFileId = archiveFile.id,
                entryIndex = ref.entryIndex,
                sizeBytes = ref.sizeBytes,
                compressedBytes = ref.compressedBytes,
                modifiedAtMillis = ref.modifiedAtMillis
            )
            if (key in targetKeys) continue
            val modeEligible = if (mode == ArchiveBatchMode.AUTO) {
                ArchiveEntryThumbnailPolicy.isAutoEligibleByListing(
                    ref.entryName, ref.sizeBytes, isDirectory = false
                )
            } else {
                ArchiveEntryThumbnailPolicy.routeByListing(
                    ref.entryName, ref.sizeBytes, isDirectory = false
                ) != ArchiveThumbRoute.INELIGIBLE
            }
            if (!modeEligible) continue
            val cached = cacheFile(key)
            when {
                cached.isFile && cached.length() > 0L -> baseDone += 1
                mode == ArchiveBatchMode.AUTO && key in failedKeys -> {
                    val tag = failureReason(key).orEmpty()
                    if (archiveThumbFailureIsSkipped(tag)) baseSkipped += 1 else baseFailed += 1
                }
            }
        }
        val counter = ArchiveThumbRunCounter(
            total = baseDone + baseFailed + baseSkipped + targets.size,
            baseDone = baseDone,
            baseFailed = baseFailed,
            baseSkipped = baseSkipped,
            targetKeys = targetKeys
        )
        // vc210: the run becomes a per-archive job. It starts now when no
        // other archive's run is active, otherwise it QUEUES behind that
        // run (named in its snapshot, vc240 speed H) and starts by itself
        // when the active run settles.
        val context = BatchRunContext(
            archiveFile = archiveFile,
            mode = mode,
            targets = targets,
            counter = counter,
            listingTotal = entries.size
        )
        context.visibleRank = visibleEntryIndices.withIndex()
            .associate { (rank, entryIndex) -> entryIndex to rank }
        val queuedBehind = synchronized(batchLock) {
            runsByArchive[archiveFile.id] = context
            val active = activeRun
            if (active == null) {
                activeRun = context
                ""
            } else {
                queuedRuns.addLast(context)
                active.archiveFile.id
            }
        }
        val startNow = queuedBehind.isEmpty()
        if (startNow) context.activeStartedAtMillis = System.currentTimeMillis()
        publishProgress(
            ArchiveThumbJobSnapshot(
                archiveId = archiveFile.id,
                done = baseDone,
                failed = baseFailed,
                skipped = baseSkipped,
                total = counter.total,
                status = if (startNow) {
                    ArchiveThumbJobStatus.RUNNING
                } else {
                    ArchiveThumbJobStatus.QUEUED
                },
                lastProgressAtMillis = System.currentTimeMillis(),
                listingTotal = entries.size,
                autoMode = mode == ArchiveBatchMode.AUTO,
                queuedBehindArchiveId = queuedBehind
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
                // vc240: COMPLETED only when the funnel settled the whole
                // eligible total. A placeholder remainder ends INCOMPLETE
                // with its honest left count — never a silent vanish.
                context.pauseRequested = false
                if (progressStore.snapshot(context.archiveFile.id)?.status ==
                    ArchiveThumbJobStatus.PAUSED
                ) {
                    transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.RESUME)
                }
                if (context.counter.isComplete) {
                    transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.COMPLETE)
                } else {
                    transitionProgress(
                        context.archiveFile.id, ArchiveThumbJobEvent.FINISH_INCOMPLETE
                    )
                }
                publishRun(context) { snapshot ->
                    snapshot.copy(currentEntryName = "", currentEntrySizeBytes = 0L)
                }
            } catch (cancelled: CancellationException) {
                transitionProgress(context.archiveFile.id, ArchiveThumbJobEvent.CANCEL)
                throw cancelled
            } finally {
                for (target in context.targets) {
                    forcedKeys -= target.cacheKey
                    deliberatePartialKeys -= target.cacheKey
                }
                context.launchedKeys.clear()
                val status = progressStore.snapshot(context.archiveFile.id)?.status
                val next = synchronized(batchLock) {
                    if (activeRun === context) activeRun = null
                    // INCOMPLETE keeps its context so Resume / lazy settles
                    // can finish the remainder; CANCELLED with a finishing
                    // current file keeps its funnel registration until
                    // that settle counts (cancelGeneration's watcher owns
                    // the removal — this finally must not race it).
                    val keepForFunnel = status == ArchiveThumbJobStatus.INCOMPLETE ||
                        (status == ArchiveThumbJobStatus.CANCELLED &&
                            progressStore.snapshot(context.archiveFile.id)
                                ?.currentWillFinish == true)
                    if (!keepForFunnel &&
                        runsByArchive[context.archiveFile.id] === context
                    ) {
                        runsByArchive.remove(context.archiveFile.id)
                    }
                    if (activeRun == null) {
                        queuedRuns.removeFirstOrNull()?.also { activeRun = it }
                    } else {
                        null
                    }
                }
                synchronized(batchLock) {
                    if (activeRun == null) generationState.value = null
                }
                if (next != null) {
                    next.activeStartedAtMillis = System.currentTimeMillis()
                    transitionProgress(next.archiveFile.id, ArchiveThumbJobEvent.START)
                    publishRun(next)
                    launchRun(next)
                }
            }
        }
        context.job = job
        job.start()
    }

    /**
     * The supervised batch loop: passes over the run's unsettled targets
     * until every target is settled or honestly deferred (INCOMPLETE).
     * REQUEUE: entries left on Placeholder (session superseded
     * mid-flight) get further passes while a pass keeps settling new
     * work, bounded by [MAX_BATCH_PASSES].
     */
    private suspend fun runBatchLoop(context: BatchRunContext) {
        var passTargets = context.targets.filter { !context.counter.isSettled(it.cacheKey) }
        var pass = 0
        while (passTargets.isNotEmpty() && pass < MAX_BATCH_PASSES) {
            pass += 1
            val settledBeforePass = context.counter.settled
            runBatchPass(context, passTargets)
            if (context.counter.settled == settledBeforePass && pass > 1) break
            passTargets = context.targets.filter { target ->
                !context.counter.isSettled(target.cacheKey) &&
                    states[target.cacheKey]?.value is ArchiveThumbState.Placeholder
            }
        }
    }

    /**
     * One producer pass (vc240 speed D): launches up to
     * [PIPELINE_LAUNCH_WIDTH] target fetches into the pipeline (1 network
     * extractor + 2 decode workers inside [fetch]) instead of awaiting
     * one whole fetch at a time, so decode of entry N overlaps transfer
     * of N+1 and one slow head target cannot freeze the counter (lazy
     * settles count at the funnel regardless). Supervision:
     * - PAUSE: no new launches; in-flight fetches settle (header reads
     *   "pausing — finishing current file"), then the loop parks PAUSED.
     * - PER-TARGET DEADLINE: a fetch in NETWORK/DECODE longer than
     *   [BATCH_TARGET_TIMEOUT_MS] is cancelled and settled
     *   STALL_TIMEOUT; the run moves on.
     * - Visible rows reprioritise the pending queue live (speed E).
     */
    private suspend fun runBatchPass(
        context: BatchRunContext,
        targets: List<ArchiveBatchTarget>
    ) {
        val archiveFile = context.archiveFile
        val pending = ArrayDeque(targets)
        val launched = mutableMapOf<String, Deferred<Unit>>()
        var lastVisibleRank: Map<Int, Int>? = null
        fun reorderPending() {
            if (context.visibleRank === lastVisibleRank) return
            lastVisibleRank = context.visibleRank
            val rank = context.visibleRank
            val sorted = pending.sortedWith(
                compareBy<ArchiveBatchTarget>(
                    { rank[it.ref.entryIndex] ?: Int.MAX_VALUE },
                    { context.planIndexByKey[it.cacheKey] ?: Int.MAX_VALUE }
                )
            )
            pending.clear()
            pending.addAll(sorted)
        }
        while (pending.isNotEmpty() || launched.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (context.pauseRequested && launched.isEmpty()) {
                // Park truthfully: PAUSED only once nothing is in flight.
                context.pauseBeganAtMillis = System.currentTimeMillis()
                if (context.activeStartedAtMillis > 0L) {
                    context.accumulatedActiveMillis +=
                        context.pauseBeganAtMillis - context.activeStartedAtMillis
                    context.activeStartedAtMillis = 0L
                }
                transitionProgress(archiveFile.id, ArchiveThumbJobEvent.PAUSE)
                publishRun(context)
                while (context.pauseRequested) {
                    currentCoroutineContext().ensureActive()
                    delay(PAUSE_POLL_MS)
                }
                context.activeStartedAtMillis = System.currentTimeMillis()
                transitionProgress(archiveFile.id, ArchiveThumbJobEvent.RESUME)
                publishRun(context)
                continue
            }
            if (context.pauseRequested && launched.isNotEmpty()) {
                // Pause truth: only the file actually transferring (and
                // decodes) finishes; gate-queued launches go back to
                // pending instead of draining the whole pipeline width.
                val requeue = mutableListOf<ArchiveBatchTarget>()
                val iterator = launched.entries.iterator()
                while (iterator.hasNext()) {
                    val (cacheKey, deferred) = iterator.next()
                    val waitersNow = synchronized(requestLock) { waiters[cacheKey] ?: 0 }
                    // vc245: pause means pause — every launched fetch
                    // is cancelled and requeued, not just gate-queued
                    // ones, so the count stops advancing.
                    if (waitersNow == 0 && cacheKey !in landInCacheKeys) {
                        deferred.cancel()
                        iterator.remove()
                        context.launchedKeys -= cacheKey
                        context.targetsByKey[cacheKey]?.let { requeue += it }
                    }
                }
                // Back to the front, plan order preserved.
                for (target in requeue.asReversed()) pending.addFirst(target)
                lastVisibleRank = null
            }
            if (!context.pauseRequested) {
                reorderPending()
                while (launched.size < PIPELINE_LAUNCH_WIDTH && pending.isNotEmpty()) {
                    val target = pending.removeFirst()
                    if (context.counter.isSettled(target.cacheKey)) continue
                    when (states[target.cacheKey]?.value) {
                        is ArchiveThumbState.Ready -> {
                            settleAtFunnel(
                                archiveFile.id, target.cacheKey, ArchiveThumbOutcome.DONE
                            )
                            continue
                        }
                        is ArchiveThumbState.Failed -> {
                            val tag = failureReason(target.cacheKey).orEmpty()
                            settleAtFunnel(
                                archiveFile.id, target.cacheKey,
                                if (archiveThumbFailureIsSkipped(tag)) {
                                    ArchiveThumbOutcome.SKIPPED
                                } else {
                                    ArchiveThumbOutcome.FAILED
                                }
                            )
                            continue
                        }
                        else -> Unit
                    }
                    val priority = if (target.ref.entryIndex in context.visibleRank) {
                        PRIORITY_LAZY
                    } else {
                        PRIORITY_BATCH
                    }
                    launched[target.cacheKey] = startOrJoinFetch(
                        target.cacheKey, archiveFile, target.ref.entryIndex, priority
                    )
                    context.launchedKeys += target.cacheKey
                }
            }
            // Poll completions + per-target deadline.
            val now = System.currentTimeMillis()
            val finishedKeys = mutableListOf<String>()
            for ((cacheKey, deferred) in launched) {
                if (deferred.isCompleted) {
                    finishedKeys += cacheKey
                    continue
                }
                val startedAt = fetchNetworkStartedAt[cacheKey] ?: continue
                if (now - startedAt > BATCH_TARGET_TIMEOUT_MS &&
                    states[cacheKey]?.value is ArchiveThumbState.Placeholder
                ) {
                    deferred.cancel()
                    states[cacheKey]?.let { flow ->
                        markFailed(cacheKey, flow, "STALL_TIMEOUT", archiveFile.id)
                    }
                    SafeLog.w(
                        TAG,
                        "Archive thumbnail target exceeded ${BATCH_TARGET_TIMEOUT_MS}ms; " +
                            "marked STALL_TIMEOUT and the run continues"
                    )
                    finishedKeys += cacheKey
                }
            }
            for (cacheKey in finishedKeys) {
                launched.remove(cacheKey)
                context.launchedKeys -= cacheKey
                // Persisted-ledger write-through (vc209/vc210 rules):
                // transient failures never persist.
                when (states[cacheKey]?.value) {
                    is ArchiveThumbState.Failed -> {
                        val tag = failureReason(cacheKey).orEmpty()
                        if (!archiveFailureTagIsTransient(tag)) {
                            persistFailedKey(archiveFile.id, cacheKey)
                        }
                    }
                    is ArchiveThumbState.Ready -> unpersistFailedKey(archiveFile.id, cacheKey)
                    else -> Unit
                }
            }
            if (pending.isNotEmpty() || launched.isNotEmpty()) {
                delay(PRODUCER_POLL_MS)
            }
        }
    }

    /**
     * Pauses [archiveId]'s run truthfully (vc240): the snapshot reads
     * pausing ("finishing current file") while in-flight fetches settle,
     * and PAUSED only once the producer actually parks. No new target
     * starts after the request. A queued run has nothing to pause.
     */
    fun pauseGeneration(archiveId: String) {
        val context = synchronized(batchLock) { runsByArchive[archiveId] } ?: return
        val status = progressStore.snapshot(archiveId)?.status ?: return
        if (status != ArchiveThumbJobStatus.RUNNING) return
        context.pauseRequested = true
        publishRun(context)
    }

    /**
     * Resumes [archiveId]'s paused, stalled or incomplete run (vc240):
     * a pausing run simply un-requests the pause; a parked loop is
     * released; an ended loop (INCOMPLETE remainder) relaunches from the
     * unsettled targets. The stall clock resets on resume.
     */
    fun resumeGeneration(archiveId: String) {
        val context = synchronized(batchLock) { runsByArchive[archiveId] } ?: return
        val status = progressStore.snapshot(archiveId)?.status ?: return
        if (context.pauseRequested && status == ArchiveThumbJobStatus.RUNNING) {
            context.pauseRequested = false
            publishRun(context) { snapshot ->
                snapshot.copy(lastProgressAtMillis = System.currentTimeMillis())
            }
            return
        }
        if (!ArchiveThumbJobMachine.canResume(status)) return
        context.pauseRequested = false
        // Re-pin targets for the relaunched loop (launchRun's finally
        // unpinned them when the previous loop ended).
        for (target in context.targets) {
            if (!context.counter.isSettled(target.cacheKey)) {
                forcedKeys += target.cacheKey
                if (context.mode == ArchiveBatchMode.SELECTION) {
                    deliberatePartialKeys += target.cacheKey
                }
            }
        }
        transitionProgress(archiveId, ArchiveThumbJobEvent.RESUME)
        publishRun(context)
        val job = context.job
        if (job == null || !job.isActive) {
            val startNow = synchronized(batchLock) {
                if (activeRun == null || activeRun === context) {
                    activeRun = context
                    true
                } else {
                    if (context !in queuedRuns) queuedRuns.addLast(context)
                    false
                }
            }
            if (startNow) {
                context.activeStartedAtMillis = System.currentTimeMillis()
                launchRun(context)
            } else {
                // Queued behind the active run again: say so, and park
                // the status back to QUEUED via a fresh snapshot.
                val behind = synchronized(batchLock) { activeRun?.archiveFile?.id.orEmpty() }
                publishRun(context) { snapshot ->
                    snapshot.copy(
                        status = ArchiveThumbJobStatus.QUEUED,
                        queuedBehindArchiveId = behind
                    )
                }
            }
        }
    }

    /**
     * Stops [archiveId]'s batch run truthfully (vc240): queued and
     * gate-waiting targets are dropped, no new target starts, and a
     * target already transferring finishes into the cache — the
     * snapshot says so ([ArchiveThumbJobSnapshot.currentWillFinish])
     * and its settle still counts at the funnel. Lazy row generation
     * after cancel is per-row demand and does not resurrect the run.
     */
    fun cancelGeneration(archiveId: String) {
        val context = synchronized(batchLock) {
            runsByArchive.remove(archiveId)?.also {
                queuedRuns.remove(it)
                if (activeRun === it) activeRun = null
            }
        }
        cancelledArchives += archiveId
        if (context != null) {
            context.cancelRequested = true
            context.pauseRequested = false
            // vc245: cancelled means cancelled — every in-flight
            // fetch for this archive is cancelled now, whatever its
            // phase, and pins are dropped so nothing keeps pulling.
            val currentWillFinish = false
            for (target in context.targets) {
                forcedKeys -= target.cacheKey
                synchronized(requestLock) { inFlight[target.cacheKey] }?.cancel()
            }
            context.job?.cancel()
            transitionProgress(archiveId, ArchiveThumbJobEvent.CANCEL)
            publishRun(context) { snapshot ->
                snapshot.copy(
                    status = ArchiveThumbJobStatus.CANCELLED,
                    currentWillFinish = currentWillFinish,
                    pausing = false
                )
            }
            // The cancelled context leaves runsByArchive, but its
            // in-flight settle must still count: keep a funnel-only
            // registration until the current file lands.
            if (currentWillFinish) {
                synchronized(batchLock) { runsByArchive[archiveId] = context }
                scope.launch {
                    // Bounded watch: remove the registration once every
                    // target fetch has settled (or after the deadline).
                    val deadline = System.currentTimeMillis() + BATCH_TARGET_TIMEOUT_MS
                    while (System.currentTimeMillis() < deadline) {
                        val anyInFlight = context.targets.any { target ->
                            synchronized(requestLock) {
                                inFlight[target.cacheKey]?.isCompleted == false
                            }
                        }
                        if (!anyInFlight) break
                        delay(PRODUCER_POLL_MS)
                    }
                    synchronized(batchLock) {
                        if (runsByArchive[archiveId] === context) {
                            runsByArchive.remove(archiveId)
                        }
                    }
                }
            }
        } else {
            transitionProgress(archiveId, ArchiveThumbJobEvent.CANCEL)
        }
        synchronized(batchLock) {
            if (activeRun == null) generationState.value = null
        }
        val next = synchronized(batchLock) {
            if (activeRun == null) {
                queuedRuns.removeFirstOrNull()?.also { activeRun = it }
            } else {
                null
            }
        }
        if (next != null) {
            next.activeStartedAtMillis = System.currentTimeMillis()
            transitionProgress(next.archiveFile.id, ArchiveThumbJobEvent.START)
            publishRun(next)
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
     * The stall watchdog: flips a RUNNING job with no funnel settle, no
     * current-file change and no wire flow for the threshold (strictly
     * above the per-target deadline, vc240) to STALLED. Resume resets
     * the clock, so a resumed run cannot re-stall inside one tick.
     */
    internal fun superviseGeneration(nowMillis: Long = System.currentTimeMillis()) {
        for ((archiveId, snapshot) in progressStore.all()) {
            if (archiveThumbStallDetected(snapshot, nowMillis)) {
                SafeLog.w(
                    TAG,
                    "Archive thumbnail generation stalled for $archiveId at " +
                        "${snapshot.settled}/${snapshot.total}; surfacing STALLED"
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
            withNetworkPermit(PRIORITY_LAZY) {
                val session = sessionFor(archiveFile)
                val info = session.entries().getOrNull(entryIndex)
                    ?: return@withNetworkPermit ArchiveLyricsResult.Unavailable("INELIGIBLE")
                if (session.isSevenZ || !ArchiveEntryThumbnailPolicy.isAudioEligible(info)) {
                    return@withNetworkPermit ArchiveLyricsResult.Unavailable("PARTIAL_UNSUPPORTED")
                }
                val reader = session.entryRangeReader(
                    info, ArchiveEntryThumbnailPolicy.AUDIO_DELIBERATE_BUDGET_BYTES
                ) ?: return@withNetworkPermit ArchiveLyricsResult.Unavailable("PARTIAL_UNSUPPORTED")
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
            withNetworkPermit(PRIORITY_LAZY) {
                val session = sessionFor(archiveFile)
                val entries = session.entries()
                val lrcIndex = ArchiveLyricsSupport.lrcEntryIndex(entries, entryName)
                thumbsDir.mkdirs()
                if (lrcIndex == null) {
                    runCatching { sidecar.writeText("", Charsets.UTF_8) }
                    return@withNetworkPermit null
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
     * Drops one waiter for [cacheKey]; when the last waiter goes away the
     * fetch is cancelled, so scrolling past a row costs no download —
     * EXCEPT (vc240 speed E) a fetch already past half transferred (or in
     * decode): it lands in the cache instead of restarting from byte 0
     * on re-scroll. A force-generate-pinned fetch is likewise immune.
     */
    fun release(cacheKey: String) {
        synchronized(requestLock) {
            val remaining = (waiters[cacheKey] ?: 0) - 1
            if (remaining > 0) {
                waiters[cacheKey] = remaining
                return
            }
            waiters.remove(cacheKey)
            if (cacheKey in forcedKeys || cacheKey in landInCacheKeys) return
            val progress = runCatching { fetchProgress[cacheKey]?.invoke() }.getOrNull() ?: 0.0
            if (fetchPhases[cacheKey] == FetchPhase.DECODE || progress >= 0.5) {
                landInCacheKeys += cacheKey
                return
            }
            inFlight.remove(cacheKey)?.cancel()
        }
    }

    /**
     * One thumbnail fetch through the vc240 pipeline: NETWORK phase under
     * the single extractor permit (priority lane for lazy rows), then
     * DECODE under one of two decode permits so the next transfer starts
     * while this entry decodes. Partial retriever grabs interleave reads
     * and decode, so they hold the network permit throughout; DEFLATE
     * window posters release it before the local decode. Every settle
     * counts at the funnel; measured wire is accounted at network
     * release, while this fetch is the only network holder.
     */
    private suspend fun fetch(
        cacheKey: String,
        archiveFile: DriveFile,
        entryIndex: Int,
        priority: Int
    ) {
        val flow = stateFlow(cacheKey)
        val target = cacheFile(cacheKey)
        if (target.isFile && target.length() > 0L) {
            publishReady(cacheKey, flow, target, archiveFile.id)
            return
        }
        fetchPhases[cacheKey] = FetchPhase.QUEUED
        fetchProgress[cacheKey] = { 0.0 }
        val networkTicket = networkGate.acquireTicket(priority)
        fetchTickets[cacheKey] = networkTicket
        var usedSession: ArchiveThumbnailSession? = null
        var wireBaseline = 0L
        var wireAccounted = false
        fun releaseNetwork() {
            val session = usedSession
            if (!wireAccounted && session != null) {
                wireAccounted = true
                accountWire(
                    archiveFile.id, cacheKey,
                    (session.totalPulledBytes() - wireBaseline).coerceAtLeast(0L)
                )
            }
            networkTicket.release()
        }
        try {
            networkTicket.await()
            fetchPhases[cacheKey] = FetchPhase.NETWORK
            fetchNetworkStartedAt[cacheKey] = System.currentTimeMillis()
            // Current-file truth + stall heartbeat for the owning run.
            synchronized(batchLock) { runsByArchive[archiveFile.id] }?.let { context ->
                val runStatus = progressStore.snapshot(archiveFile.id)?.status
                if (runStatus == ArchiveThumbJobStatus.RUNNING) {
                    context.targetsByKey[cacheKey]?.let { targetRef ->
                        publishRun(context) { snapshot ->
                            snapshot.copy(
                                currentEntryName = targetRef.ref.entryName,
                                currentEntrySizeBytes = targetRef.ref.sizeBytes,
                                lastProgressAtMillis = System.currentTimeMillis()
                            )
                        }
                    }
                }
            }
            wireBaseline = synchronized(sessionLock) {
                if (sessionArchiveId == archiveFile.id) session?.totalPulledBytes() ?: 0L else 0L
            }
            val session = sessionFor(archiveFile)
            usedSession = session
            val info = session.entries().getOrNull(entryIndex)
            // A superseded/cancelled fetch whose blocking read returned
            // anyway must settle Placeholder, never Failed.
            currentCoroutineContext().ensureActive()
            // The parsed record is the authority: route by kind/size
            // (vc240), with the record-only refusals (encrypted, method)
            // settled as skipped before a single entry byte is read.
            val route = if (info == null) {
                ArchiveThumbRoute.INELIGIBLE
            } else {
                ArchiveEntryThumbnailPolicy.routeByListing(
                    info.name, info.sizeBytes, info.isDirectory, sevenZ = session.isSevenZ
                )
            }
            val refusal = when {
                info == null -> "INELIGIBLE"
                info.isEncrypted -> "INELIGIBLE:encrypted"
                info.method != ArchiveEntryThumbnailPolicy.METHOD_STORED &&
                    info.method != ArchiveEntryThumbnailPolicy.METHOD_DEFLATE ->
                    "INELIGIBLE:method"
                route == ArchiveThumbRoute.INELIGIBLE -> when {
                    ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name) &&
                        info.sizeBytes >
                        ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES ->
                        "OVER_CAP"
                    session.isSevenZ -> "PARTIAL_UNSUPPORTED"
                    else -> "INELIGIBLE"
                }
                route == ArchiveThumbRoute.PARTIAL_AUDIO && session.isSevenZ ->
                    "PARTIAL_UNSUPPORTED"
                else -> null
            }
            if (info == null || refusal != null) {
                markFailed(cacheKey, flow, refusal ?: "INELIGIBLE", archiveFile.id)
                return
            }
            when (route) {
                ArchiveThumbRoute.PARTIAL_VIDEO, ArchiveThumbRoute.PARTIAL_AUDIO -> {
                    fetchPartialThumbnail(
                        cacheKey, flow, session, info,
                        audio = route == ArchiveThumbRoute.PARTIAL_AUDIO,
                        archiveId = archiveFile.id,
                        releaseNetwork = { releaseNetwork() }
                    )
                }
                ArchiveThumbRoute.WHOLE -> {
                    fetchWholeThumbnail(
                        cacheKey, flow, session, info, target, archiveFile.id,
                        releaseNetwork = { releaseNetwork() }
                    )
                }
                ArchiveThumbRoute.INELIGIBLE -> Unit // refused above
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (oom: OutOfMemoryError) {
            // vc202: an OOM is this entry's remembered failure, never a
            // process kill escaping into the batch scope.
            markFailed(cacheKey, flow, "OOM", archiveFile.id)
        } catch (failure: Exception) {
            if (isSupersededSessionFailure(usedSession, failure)) {
                flow.value = ArchiveThumbState.Placeholder
            } else {
                markFailed(
                    cacheKey, flow, archiveExtractFailureTag(failure), archiveFile.id
                )
            }
        } finally {
            releaseNetwork()
            fetchPhases.remove(cacheKey)
            fetchTickets.remove(cacheKey)
            fetchProgress.remove(cacheKey)
            fetchNetworkStartedAt.remove(cacheKey)
            fetchArchives.remove(cacheKey)
            landInCacheKeys -= cacheKey
        }
        // Persisted-ledger write-through at the fetch funnel (vc210):
        // transient failures never persist.
        if (flow.value is ArchiveThumbState.Failed) {
            val tag = failureReason(cacheKey).orEmpty()
            if (!archiveFailureTagIsTransient(tag)) {
                persistFailedKey(archiveFile.id, cacheKey)
            }
        }
    }

    /**
     * Whole-entry path (images, small videos, 7z): extract under the
     * network permit, then decode under a decode permit with the network
     * already released (ZIP). 7z keeps extract+decode together under the
     * deadline and both permits — solid blocks are sequential by nature.
     */
    private suspend fun fetchWholeThumbnail(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        session: ArchiveThumbnailSession,
        info: com.drdisagree.teledrive.core.archive.ZipEntryInfo,
        target: File,
        archiveId: String,
        releaseNetwork: () -> Unit
    ) {
        val isVideo = ArchiveEntryThumbnailPolicy.isVideoEntryName(info.name)
        thumbsDir.mkdirs()
        if (isVideo && !ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(
                info.sizeBytes, thumbsDir.usableSpace
            )
        ) {
            markFailed(cacheKey, flow, "FREE_SPACE", archiveId)
            return
        }
        val temp = File(
            thumbsDir,
            "$TEMP_PREFIX$cacheKey-thumb${thumbnailTempExtension(info.name)}"
        )
        fetchProgress[cacheKey] = {
            if (info.sizeBytes > 0L) {
                (temp.length().toDouble() / info.sizeBytes).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
        }
        try {
            var failureReason: String? = null
            val bitmap: Bitmap?
            if (session.isSevenZ) {
                val decodeTicket = decodeGate.acquireTicket(PRIORITY_BATCH)
                try {
                    decodeTicket.await()
                    fetchPhases[cacheKey] = FetchPhase.DECODE
                    val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
                        session.extractEntry(
                            info, temp,
                            sevenZMaxMemoryLimitKiB =
                                ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
                        )
                        DecodedFrame(
                            if (isVideo) decodeVideoThumbnail(temp) else decodeThumbnail(temp)
                        )
                    }
                    bitmap = when {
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
                    publishWholeBitmap(cacheKey, flow, bitmap, failureReason, target, archiveId)
                } finally {
                    decodeTicket.release()
                }
                return
            }
            // ZIP: extraction is the network phase (not under the decode
            // deadline, vc189 Note 19); decode overlaps the next transfer.
            session.extractEntry(
                info, temp,
                sevenZMaxMemoryLimitKiB =
                    ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
            )
            releaseNetwork()
            fetchPhases[cacheKey] = FetchPhase.DECODE
            fetchProgress[cacheKey] = { 1.0 }
            val decodeTicket = decodeGate.acquireTicket(PRIORITY_BATCH)
            try {
                decodeTicket.await()
                bitmap = if (isVideo) {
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
                } else {
                    decodeThumbnail(temp).also {
                        if (it == null) failureReason = "DECODE_NULL"
                    }
                }
                publishWholeBitmap(cacheKey, flow, bitmap, failureReason, target, archiveId)
            } finally {
                decodeTicket.release()
            }
        } finally {
            temp.delete()
        }
    }

    private suspend fun publishWholeBitmap(
        cacheKey: String,
        flow: MutableStateFlow<ArchiveThumbState>,
        bitmap: Bitmap?,
        failureReason: String?,
        target: File,
        archiveId: String
    ) {
        if (bitmap == null) {
            markFailed(cacheKey, flow, failureReason ?: "DECODE_NULL", archiveId)
            return
        }
        try {
            currentCoroutineContext().ensureActive()
        } catch (cancelled: CancellationException) {
            bitmap.recycle()
            throw cancelled
        }
        if (!writeJpeg(bitmap, target)) {
            markFailed(cacheKey, flow, "WRITE_FAILED", archiveId)
            return
        }
        publishReady(cacheKey, flow, target, archiveId)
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
        audio: Boolean,
        archiveId: String,
        releaseNetwork: () -> Unit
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
                // vc240: sized by kind/size — audio head 2/8 MiB, video
                // >8 MiB head8+tail4 AUTO, >500 MiB proven ledgers.
                ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(
                    deliberate, info.sizeBytes, audio
                )
            )
        }
        wireBudget.beginAttempt()
        try {
            fetchPartialThumbnailWithBudget(
                cacheKey, flow, session, info, audio, wireBudget, archiveId, releaseNetwork
            )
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
        wireBudget: com.drdisagree.teledrive.core.media.PosterWireBudget,
        archiveId: String,
        releaseNetwork: () -> Unit
    ) {
        fetchProgress[cacheKey] = {
            if (wireBudget.budgetBytes > 0L) {
                (wireBudget.wireBytes.toDouble() / wireBudget.budgetBytes).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
        }
        if (wireBudget.isExhausted) {
            markFailed(cacheKey, flow, "PARTIAL_BUDGET", archiveId)
            return
        }
        val reader = session.entryRangeReader(info, wireBudget)
        if (reader == null) {
            // Defensive: the caller already refused 7z sessions; a null here
            // is the same refusal arriving by the other door.
            markFailed(cacheKey, flow, "PARTIAL_UNSUPPORTED", archiveId)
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
            fetchPartialPosterFromWindows(cacheKey, flow, reader, info, archiveId, releaseNetwork)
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
                markFailed(cacheKey, flow, adapterTag ?: "TIMEOUT", archiveId)
                return
            }
            outcome.bitmap == null -> {
                // No artwork is a REAL outcome for audio (the file simply
                // carries none) — it gets its own tag, never a fake picture.
                markFailed(
                    cacheKey, flow,
                    adapterTag ?: if (audio) "NO_ART" else "DECODE_NULL",
                    archiveId
                )
                return
            }
            else -> outcome.bitmap
        }
        publishPartialBitmap(cacheKey, flow, bitmap, archiveId)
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
        bitmap: Bitmap,
        archiveId: String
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
            markFailed(cacheKey, flow, "WRITE_FAILED", archiveId)
            return
        }
        posterWireBudgets.remove(cacheKey)
        deliberatePosterWireBudgets.remove(cacheKey)
        publishReady(cacheKey, flow, target, archiveId)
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
        info: com.drdisagree.teledrive.core.archive.ZipEntryInfo,
        archiveId: String,
        releaseNetwork: () -> Unit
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
                    // vc240: head 8 + tail 4 MiB for the >8 MiB class,
                    // proven 64/32 windows above 500 MiB.
                    val (headBytes, tailBytes) =
                        ArchiveEntryThumbnailPolicy.posterWindowBytes(info.sizeBytes)
                    var windowWritten = 0L
                    fetchProgress[cacheKey] = {
                        (windowWritten.toDouble() / (headBytes + tailBytes))
                            .coerceIn(0.0, 1.0)
                    }
                    reader.copyHeadAndTailTo(headBytes, tailBytes) { offset, bytes, start, count ->
                        sparse.seek(offset)
                        sparse.write(bytes, start, count)
                        windowWritten += count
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
                    },
                    archiveId
                )
                return
            } catch (failure: ArchiveException) {
                // vc210 (item f): cause-chain tag, as in fetch().
                markFailed(cacheKey, flow, archiveExtractFailureTag(failure), archiveId)
                return
            }
            if (written <= 0L) {
                markFailed(cacheKey, flow, "DECODE_NULL", archiveId)
                return
            }
            // vc240 pipeline: windows are local now — release the
            // network extractor before decoding so the next transfer
            // overlaps this decode.
            releaseNetwork()
            fetchPhases[cacheKey] = FetchPhase.DECODE
            fetchProgress[cacheKey] = { 1.0 }
            val decodeTicket = decodeGate.acquireTicket(PRIORITY_BATCH)
            try {
                decodeTicket.await()
                val outcome = runWithVideoFetchTimeout(videoFetchTimeoutMs) {
                    DecodedFrame(decodeVideoThumbnail(temp))
                }
                when {
                    outcome == null -> markFailed(cacheKey, flow, "TIMEOUT", archiveId)
                    outcome.bitmap == null ->
                        markFailed(cacheKey, flow, "DECODE_NULL", archiveId)
                    else -> publishPartialBitmap(cacheKey, flow, outcome.bitmap, archiveId)
                }
            } finally {
                decodeTicket.release()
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
        /** vc240 pipeline lanes: lazy visible rows preempt queued batch work. */
        private const val PRIORITY_BATCH = 0
        private const val PRIORITY_LAZY = 1

        /**
         * vc240: producer launch width — 1 network + 2 decode in flight,
         * plus queued tickets the priority lane can reorder. Bounded so a
         * huge archive does not park thousands of coroutines on the gate.
         */
        private const val PIPELINE_LAUNCH_WIDTH = 8

        /** vc240: producer poll for completions/deadline/pause. */
        private const val PRODUCER_POLL_MS: Long = 50L
        private const val JPEG_QUALITY = 82
        private const val TEMP_PREFIX = "extract-"
        private const val TEMP_ORPHAN_MIN_AGE_MS = 60_000L
        private const val PART_SUFFIX = ".part"
        private const val JPEG_SUFFIX = ".jpg"
        private const val MAX_TEMP_EXTENSION_LENGTH = 16

        /** vc209: file prefix of the per-archive persisted-failure sidecars in thumbsDir. */
        private const val PERSISTED_FAILED_PREFIX = "genfail-"

        /**
         * vc210: the batch loop's per-target deadline — see runBatchPass.
         * vc240: strictly BELOW the stall watchdog's 240 s threshold, so
         * a stuck target settles STALL_TIMEOUT before the run is called
         * stalled. The slowest honest AUTO target (50 MiB ceiling) needs
         * ~100 s at a poor 0.5 MB/s, so 180 s only fires when truly stuck.
         */
        private const val BATCH_TARGET_TIMEOUT_MS: Long = 180_000L

        /** vc210: requeue passes over superseded (Placeholder) targets before the run settles. */
        private const val MAX_BATCH_PASSES: Int = 3

        /** vc210: how often a paused batch loop re-checks its pause flag. */
        private const val PAUSE_POLL_MS: Long = 200L

        /** vc210: the stall watchdog's tick (the threshold it enforces is 240 s, vc240). */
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
