package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.dao.PendingDeleteDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.data.local.database.inImmediateTransaction
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.repository.FileBase
import com.drdisagree.teledrive.data.repository.FileManifestPublisher
import com.drdisagree.teledrive.data.repository.FolderStateSynchronizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Rows keep their flag until the caption is accepted, so a failed edit is retried rather than
 * reverted by the next sync.
 */
class PublishOutboxDrainer(
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val pendingDeleteDao: PendingDeleteDao,
    private val telegramClient: TelegramClient,
    private val manifestPublisher: FileManifestPublisher,
    private val folderStateSynchronizer: FolderStateSynchronizer,
    private val tombstoneDao: FolderTombstoneDao,
    private val database: TeleDriveDatabase,
    /** vc191 S1: wrong-chatId self-heal; nullable so existing callers/tests keep compiling. */
    private val chatHealer: ManifestChatHealer? = null,
    /** vc193: replace-post escalation for proven-uneditable posts; nullable like [chatHealer]. */
    private val postReplacer: ManifestPostReplacer? = null,
    private val backupDrives: com.drdisagree.teledrive.domain.repository.BackupDriveRepository? = null,
    /** vc253: bulk caption publish yields to active uploads; nullable for tests. */
    private val transferDao: TransferDao? = null
) {

    /**
     * vc253: true while this drain started with a bulk backlog. Replace-post
     * / empty-caption repair (download + re-upload per file) is deferred in
     * bulk drains so a mass queue cannot eat storage/network/battery;
     * the row records the failure as before and a later small drain (or
     * the user's per-file Retry) runs the corridor.
     */
    @Volatile
    private var bulkDrain: Boolean = false

    /** Test seam: shorten the upload-yield bound/poll. Production defaults stand. */
    internal var uploadYieldMs: Long = UPLOAD_YIELD_MS
    internal var uploadYieldPollMs: Long = UPLOAD_YIELD_POLL_MS

    /** vc189 Note 1: richer drain result so the worker can tell progress from a stall. */
    data class DrainOutcome(
        val drained: Boolean,
        val published: Int,
        val total: Int,
        val permanentFailures: Int = 0,
        /**
         * vc194: rows dead-lettered by the empty-caption repair (no post
         * at the row's address, no usable local copy), counted SEPARATELY
         * from [permanentFailures]: they did not fail a publish — their
         * bytes exist nowhere the app can reach, and each one is named in
         * the log at the moment it is dead-lettered.
         */
        val deadLettered: Int = 0,
        /**
         * vc195: per-reason stop counts for this drain (the
         * [ManifestPostReplacer] REASON_* buckets), aggregated thread-safely
         * while publishes run in parallel. Defaulted so existing
         * constructions keep compiling with their current semantics.
         */
        val stopReasons: Map<String, Int> = emptyMap()
    ) {
        val madeProgress: Boolean get() = published > 0
    }

    suspend fun drain(
        isStopped: () -> Boolean,
        onProgress: suspend (published: Int, total: Int) -> Unit = { _, _ -> },
        onWaiting: suspend (secondsLeft: Int) -> Unit = {}
    ): Boolean = drainOutcome(isStopped, onProgress, onWaiting).drained

    suspend fun drainOutcome(
        isStopped: () -> Boolean,
        onProgress: suspend (published: Int, total: Int) -> Unit = { _, _ -> },
        onWaiting: suspend (secondsLeft: Int) -> Unit = {}
    ): DrainOutcome {
        var lastPublished = 0
        var lastTotal = 0
        // vc190 Note 9 fix 5: log all three counts at drain start. The banner
        // counts every pending row while the fetch skips dead-lettered ones,
        // so logging only the pending total made "129 pending / 0 fetchable"
        // invisible in logs. Fetchable = pending - failed (the attempt cap
        // partitions the pending set exactly).
        // vc199: pendingPublishCount() now excludes parked rows and
        // failedPublishCount() includes them, so the vc190 arithmetic no
        // longer holds — the fetchable and parked counts are read
        // explicitly, and a parked file is accounted for by name in the
        // log, never silently invisible.
        val pendingAtStart = fileDao.pendingPublishCount()
        val failedAtStart = fileDao.failedPublishCount()
        val fetchableAtStart = fileDao.fetchablePublishCount()
        val parkedAtStart = fileDao.parkedPublishCount()
        SafeLog.d(
            TAG,
            "Drain started: $pendingAtStart files pending " +
                "($fetchableAtStart fetchable, " +
                "$failedAtStart failed/dead-lettered, " +
                "$parkedAtStart parked) and " +
                "${folderDao.pendingPublishCount()} folders pending"
        )
        val result = drainOutbox(
            isStopped = isStopped,
            onProgress = { publishedNow, total ->
                lastPublished = publishedNow
                lastTotal = total
                onProgress(publishedNow, total)
            },
            onWaiting = onWaiting
        )
        // vc195: report the TRUE stop reasons with counts. Dead-lettered
        // rows carry their one true reason (no post at the row's address
        // and no usable local copy); every other stop is named by its own
        // bucket — never lumped under the dead-letter explanation.
        val summaryParts = mutableListOf(
            "Drain finished: drained=${result.drained}",
            "published $lastPublished of $lastTotal"
        )
        if (result.deadLettered > 0) {
            summaryParts += "dead-lettered ${result.deadLettered} (no post at the " +
                "row's address and no usable local copy)"
        }
        if (result.permanentFailures > 0) {
            summaryParts += "permanent publish failures: ${result.permanentFailures}"
        }
        if (result.stopReasons.isNotEmpty()) {
            summaryParts += "stop reasons: " + result.stopReasons.entries
                .sortedBy { it.key }
                .joinToString(", ") { "${it.key}: ${it.value}" }
        }
        SafeLog.d(TAG, summaryParts.joinToString(", "))
        return DrainOutcome(
            drained = result.drained,
            published = lastPublished,
            total = lastTotal,
            permanentFailures = result.permanentFailures,
            deadLettered = result.deadLettered,
            stopReasons = result.stopReasons
        )
    }

    private data class DrainResult(
        val drained: Boolean,
        val permanentFailures: Int = 0,
        val deadLettered: Int = 0,
        /** vc195: snapshot of the per-reason stop counts at drain end. */
        val stopReasons: Map<String, Int> = emptyMap()
    )

    private suspend fun drainOutbox(
        isStopped: () -> Boolean,
        onProgress: suspend (published: Int, total: Int) -> Unit,
        onWaiting: suspend (secondsLeft: Int) -> Unit
    ): DrainResult {
        // vc195: per-drain stop-reason counts. Publishes run in parallel,
        // so the recorder is backed by a ConcurrentHashMap of atomic
        // counters, threaded through the batch like healProbes.
        val stopReasonCounts = ConcurrentHashMap<String, AtomicInteger>()
        val stopReasonRecorder: (String) -> Unit = { reason ->
            stopReasonCounts.computeIfAbsent(reason) { AtomicInteger(0) }.incrementAndGet()
        }
        fun stopReasonSnapshot(): Map<String, Int> =
            stopReasonCounts.entries
                .map { it.key to it.value.get() }
                .filter { it.second > 0 }
                .sortedBy { it.first }
                .toMap()
        bulkDrain = fileDao.pendingPublishCount() > BULK_DRAIN_THRESHOLD
        // vc253 first-open quarantine, before any caption edit: seal
        // path-only rows locally (see quarantinePathOnlyRows). On the
        // 2026-12-21 phone state this removes ~4,282 obsolete rows in
        // seconds with zero Telegram edits; genuine rows stay pending.
        val quarantined = quarantinePathOnlyRows()
        if (quarantined > 0) {
            onProgress(quarantined, quarantined + fileDao.pendingPublishCount())
        }
        // vc253: publish the folders index before file captions. The
        // folder tree (folders.json) is authoritative for rebuilds
        // (caption "fid" + this index; caption "p" is legacy fallback),
        // it is one small upload, and a stale index must never wait
        // behind a bulk file backlog. A failed push does not block the
        // file phase; the end-of-drain folder phase retries and the
        // drained verdict still accounts for it.
        runFolderPhase()
        // vc189 Note 1 fix 6: a failing delete group no longer blocks the file
        // phase. Deletes are idempotent and stay queued for the next drain.
        replayDeletes(isStopped)
        if (isStopped()) return DrainResult(drained = false, stopReasons = stopReasonSnapshot())

        val published = AtomicInteger(quarantined)
        var permanentFailures = 0
        var deadLetteredTotal = 0
        var deferredTotal = 0
        // One attempt per row per drain: a row that failed (or was deferred)
        // is not re-fetched and re-attempted inside the same drain, so its
        // attempt counter grows by at most one per drain and the loop always
        // terminates even when nothing in a batch could be published.
        val attempted = mutableSetOf<String>()
        // vc191 S1 / vc192: (file, other-chat) pairs already probed by the
        // self-heal in THIS drain. A miss is cached here so a drain never
        // re-probes the same pair; the set dies with the drain, so the next
        // drain may probe again (a channel can gain the message in between).
        // vc192: a row's own-chat probe is never cached here — verifying it
        // is per-row evidence and the TDLib load the publish retry needs.
        // The set's identity also keys the healer's once-per-drain
        // candidate-sources log line.
        val healProbes = java.util.Collections.synchronizedSet(mutableSetOf<Pair<String, Long>>())
        // vc190 Note 9 fix 3 (deadline half): a soft per-drain deadline safely
        // under WorkManager's ~10-minute run limit. Batches of slow 45 s
        // timeouts must end the drain with a recorded outcome (the worker
        // then retries / re-kicks) instead of being killed mid-batch.
        val drainStartedMs = System.currentTimeMillis()
        val deadlineExceeded = {
            System.currentTimeMillis() - drainStartedMs >= DRAIN_DEADLINE_MS
        }
        // vc190 Note 9 fix 2b: one dead-letter revival per drain (see below).
        var revivedDeadLetter = false
        while (true) {
            if (isStopped() || deadlineExceeded()) {
                return DrainResult(false, permanentFailures, deadLetteredTotal, stopReasonSnapshot())
            }
            // vc253 upload priority: a bulk caption backlog yields the
            // network to active uploads. Pending rows are durable, so
            // waiting (bounded) and resuming loses nothing; small
            // backlogs still publish immediately.
            if (!awaitUploadWindow(isStopped, deadlineExceeded)) {
                return DrainResult(false, permanentFailures, deadLetteredTotal, stopReasonSnapshot())
            }
            val fetched = fileDao.pendingPublish(BATCH_SIZE)
            val batch = fetched.filter { it.id !in attempted }
            if (batch.isEmpty()) {
                // vc190 Note 9 fix 2b: the drain STARTED with an empty fetch
                // while rows are still pending, so every pending row is
                // dead-lettered (attempts at the cap). Reset the counters
                // once and refetch within this drain instead of parking the
                // queue forever; the revived rows get a fresh set of
                // attempts, and rows that fail permanently again are
                // re-recorded as before. The attempted.isEmpty() guard is
                // load-bearing: without it the fallback would also fire
                // mid-drain, the moment this drain's own failures push the
                // last rows to the cap, and no row would ever rest in the
                // dead-letter / Home failed-items surface.
                if (fetched.isEmpty() && attempted.isEmpty() && !revivedDeadLetter &&
                    fileDao.pendingPublishCount() > 0
                ) {
                    revivedDeadLetter = true
                    SafeLog.w(
                        TAG,
                        "Drain fallback: ${fileDao.pendingPublishCount()} files pending " +
                            "but none fetchable (all dead-lettered); resetting failed " +
                            "attempts and refetching once"
                    )
                    fileDao.resetFailedPublishAttempts()
                    continue
                }
                break
            }
            attempted += batch.map { it.id }
            onProgress(published.get(), published.get() + fileDao.pendingPublishCount())
            val batchResult = publishBatch(
                batch, published, isStopped, onProgress, onWaiting, deadlineExceeded,
                healProbes, stopReasonRecorder
            )
            permanentFailures += batchResult.permanentFailures
            deadLetteredTotal += batchResult.deadLettered
            deferredTotal += batchResult.deferred
            if (batchResult.stopDrain) {
                return DrainResult(false, permanentFailures, deadLetteredTotal, stopReasonSnapshot())
            }
        }

        val foldersDrained = runFolderPhase()
        return DrainResult(
            drained = foldersDrained && permanentFailures == 0 &&
                deferredTotal == 0 && deadLetteredTotal == 0,
            permanentFailures = permanentFailures,
            deadLettered = deadLetteredTotal,
            stopReasons = stopReasonSnapshot()
        )
    }

    /**
     * vc253 first-open quarantine of obsolete path-only publish rows.
     *
     * A folder move/rename used to mark every descendant pendingPublish
     * because the caption carries a folder path ("p"). The caption also
     * carries the folder id ("fid"), sync resolves fid first, and the
     * folders index (folders.json) carries the tree — so for a row whose
     * name/folder/hidden/archived/favorite/trashedAt still equal the
     * last-published baseline ([FileEntity.remoteBase], adopted only
     * after an accepted publish or a sync adoption of the manifest),
     * the only stale caption field is "p". Rewriting that caption is
     * pure waste: seal the row locally, no Telegram edit.
     *
     * Genuine rows are kept pending and publish normally: any baseline
     * difference (rename, move of the file itself, trash/restore, flag
     * change), no baseline (unknown — never guess), split files
     * (caption repair owns those), and local-only rows. Durable and
     * idempotent: sealed rows leave the pending set in chunked writes;
     * a crash mid-scan simply re-runs the scan next drain. Nothing is
     * deleted; the local DB state stays authoritative and the next
     * natural change to a sealed file republishes its caption whole.
     *
     * Returns the number sealed.
     */
    private suspend fun quarantinePathOnlyRows(): Int {
        var sealed = 0
        var kept = 0
        var afterAddedAt = Long.MIN_VALUE
        var afterId = ""
        while (true) {
            val batch = fileDao.pendingPublishRefs(afterAddedAt, afterId, QUARANTINE_BATCH)
            if (batch.isEmpty()) break
            afterAddedAt = batch.last().addedAt
            afterId = batch.last().id
            val pathOnly = batch.filter { row ->
                row.chatId != null && row.messageId != null && row.partCount <= 1 &&
                    FileBase.fromText(row.remoteBase)?.let { it == FileBase.of(row) } == true
            }
            kept += batch.size - pathOnly.size
            pathOnly.map { it.id }.chunked(SQL_BATCH).forEach { ids ->
                fileDao.clearPendingPublishBatch(ids)
                sealed += ids.size
            }
            if (batch.size < QUARANTINE_BATCH) break
        }
        if (sealed > 0 || kept > BULK_DRAIN_THRESHOLD) {
            SafeLog.w(
                TAG,
                "vc253 publish quarantine: sealed $sealed path-only rows " +
                    "(folder tree/index authoritative, zero caption edits), " +
                    "kept $kept genuine rows pending, nothing deleted"
            )
        }
        return sealed
    }

    /**
     * vc253: push the folders index if dirty. Returns true when no
     * folder publish remains. Bounded pushes with the snapshot guard:
     * a folder edit landing during the push keeps the flag for the
     * next pass instead of being silently cleared.
     */
    private suspend fun runFolderPhase(): Boolean {
        if (folderDao.pendingPublishCount() == 0) return true
        SafeLog.d(
            TAG,
            "Folder phase started: ${folderDao.pendingPublishCount()} folders pending"
        )
        repeat(MAX_FOLDER_PUSHES) {
            if (folderDao.pendingPublishCount() == 0) return true
            val before = folderSnapshot()
            val pushed = runCatching { folderStateSynchronizer.push() }
                .onFailure { SafeLog.w(TAG, "Folder state push failed", it) }
                .isSuccess
            if (!pushed) return false
            database.inImmediateTransaction {
                if (folderSnapshot() == before) folderDao.clearPendingPublish()
            }
        }
        return folderDao.pendingPublishCount() == 0
    }

    /**
     * vc253 upload priority. While a bulk backlog (> [BULK_DRAIN_THRESHOLD]
     * genuine rows) and an upload is active, wait in short polls up to
     * [UPLOAD_YIELD_MS] per batch window. Returns false when the drain
     * should stop for now (upload still running after the bound, stop
     * requested, or deadline) — the durable queue resumes next drain,
     * so no pending change is lost and uploads keep the network.
     */
    private suspend fun awaitUploadWindow(
        isStopped: () -> Boolean,
        deadlineExceeded: () -> Boolean
    ): Boolean {
        val dao = transferDao ?: return true
        if (fileDao.pendingPublishCount() <= BULK_DRAIN_THRESHOLD) return true
        if (dao.activeUploadCount() == 0) return true
        SafeLog.d(TAG, "Bulk publish yielding to active upload")
        var waitedMs = 0L
        while (dao.activeUploadCount() > 0) {
            if (isStopped() || deadlineExceeded()) return false
            if (waitedMs >= uploadYieldMs) return false
            delay(uploadYieldPollMs.milliseconds)
            waitedMs += uploadYieldPollMs
        }
        SafeLog.d(TAG, "Upload finished; bulk publish resuming")
        return true
    }

    private data class BatchResult(
        val stopDrain: Boolean,
        val permanentFailures: Int = 0,
        val deferred: Int = 0,
        val deadLettered: Int = 0
    )

    /**
     * Publishes one batch with up to [MAX_PARALLEL_PUBLISHES] caption edits in flight at
     * once. Everything on the publish path already tolerates concurrent callers: the
     * manifest publisher is stateless per file, the Telegram pacer serializes edit starts
     * and holds an account-wide flood deadline, and [clearIfUnchanged] seals each file
     * inside its own transaction. Per-file outcomes (vc189 Note 1): success — including
     * "caption already correct" — seals and clears the row, a short rate limit waits and
     * retries the same file (bounded per file per drain, vc190 Note 9), a synthetic
     * 408 timeout is transient and stops the drain without burning an attempt, a
     * permanent rejection is recorded on that row alone
     * (attempt counter + last error, dead-lettered at the cap) and never blocks the
     * rest of the batch, and only a transient failure or an over-long rate limit stops
     * the drain with unstarted files still flagged for the next run.
     */
    private suspend fun publishBatch(
        batch: List<FileEntity>,
        published: AtomicInteger,
        isStopped: () -> Boolean,
        onProgress: suspend (published: Int, total: Int) -> Unit,
        onWaiting: suspend (secondsLeft: Int) -> Unit,
        deadlineExceeded: () -> Boolean = { false },
        healProbes: MutableSet<Pair<String, Long>> = mutableSetOf(),
        stopReasonRecorder: (String) -> Unit = {}
    ): BatchResult = coroutineScope {
        val slots = Semaphore(MAX_PARALLEL_PUBLISHES)
        // Only drain-wide conditions (transient failure, over-long rate limit,
        // stop request) may set this — never a single file's permanent failure.
        val aborted = AtomicBoolean(false)
        val deferred = AtomicInteger(0)
        val permanentFailures = AtomicInteger(0)
        val deadLettered = AtomicInteger(0)
        val publishedAtStart = published.get()
        val progressLock = Mutex()

        suspend fun reportProgress() {
            val done = published.incrementAndGet()
            progressLock.withLock { onProgress(done, done + fileDao.pendingPublishCount()) }
        }

        val jobs = batch.map { entity ->
            async {
                slots.withPermit {
                    // vc190 Note 9 fix 3: inline rate-limit waits for this
                    // file in this drain are bounded (count and total), so a
                    // standing FLOOD_WAIT cannot loop one file forever.
                    var inlineWaits = 0
                    var inlineWaitedSeconds = 0
                    while (true) {
                        if (aborted.get() || isStopped()) return@withPermit
                        if (deadlineExceeded()) {
                            aborted.set(true)
                            return@withPermit
                        }
                        if (!awaitInteractionWindow(isStopped)) {
                            aborted.set(true)
                            return@withPermit
                        }
                        // vc190 Note 9 fix 4 (drainer half): the publisher
                        // catches only TelegramException; any other throw
                        // (resolver/codec/DAO) used to escape the batch and
                        // kill the worker as a silent failure. Record it as
                        // this drain's transient abort instead — no attempt
                        // burn, the worker-level catch remains the backstop.
                        val result = try {
                            manifestPublisher.publish(entity)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SafeLog.w(
                                TAG,
                                "Caption publish threw for ${entity.id} " +
                                    "(message ${entity.messageId}); stopping this " +
                                    "drain without recording a permanent failure",
                                e
                            )
                            aborted.set(true)
                            return@withPermit
                        }
                        when (result) {
                            is AppResult.Success -> {
                                clearIfUnchanged(entity, accepted = true)
                                reportProgress()
                                return@withPermit
                            }
                            is AppResult.Failure -> {
                                val error = result.error
                                if (error is AppError.RateLimited) {
                                    if (error.retryAfterSeconds > INLINE_WAIT_LIMIT ||
                                        inlineWaits >= MAX_INLINE_WAITS_PER_FILE ||
                                        inlineWaitedSeconds + error.retryAfterSeconds >
                                        MAX_INLINE_WAIT_SECONDS_PER_FILE ||
                                        !waitOut(error.retryAfterSeconds + 1, isStopped, onWaiting)
                                    ) {
                                        aborted.set(true)
                                        return@withPermit
                                    }
                                    inlineWaits++
                                    inlineWaitedSeconds += error.retryAfterSeconds + 1
                                    // Waited out: loop retries the same file.
                                } else if (isTimeout(error)) {
                                    // vc190 Note 9 fix 1: the synthetic 408
                                    // is the app's own 45 s request timeout,
                                    // not a server rejection. It is transient:
                                    // stop this drain (backoff/re-kick will
                                    // retry) and never burn a publish attempt.
                                    SafeLog.w(
                                        TAG,
                                        "Caption publish timed out for ${entity.id} " +
                                            "(message ${entity.messageId}); treating " +
                                            "as transient and stopping this drain: $error"
                                    )
                                    aborted.set(true)
                                    return@withPermit
                                } else if (error is AppError.TelegramError &&
                                    error.code == FileManifestPublisher.LOCAL_ONLY_CODE
                                ) {
                                    // No channel message yet: keep the row
                                    // pending (it publishes once the upload
                                    // lands) but do not block this drain.
                                    SafeLog.d(
                                        TAG,
                                        "Deferring publish for local-only file ${entity.id}"
                                    )
                                    deferred.incrementAndGet()
                                    return@withPermit
                                } else if (isNotModified(error)) {
                                    // Caption already correct (publisher also
                                    // maps this, belt-and-braces): seal the row.
                                    clearIfUnchanged(entity, accepted = true)
                                    reportProgress()
                                    return@withPermit
                                } else if (isPermanent(error)) {
                                    // vc191 S1 / vc192 self-heal: the two
                                    // proven healable rejections first get ONE
                                    // heal attempt per row per drain — probe
                                    // the candidate chats (own chat first)
                                    // for the message carrying this file's
                                    // manifest, caption-search if no probe
                                    // matches, re-point the row when a home
                                    // is proven, retry the publish once. Only
                                    // when no chat carries the manifest (or
                                    // the healed retry also fails) does the
                                    // row fall through to failure recording.
                                    // vc199: set when the heal/repair corridor
                                    // was actually entered (a healer is wired)
                                    // and returned its Failed verdict for this
                                    // drain — the corridor-judged class the
                                    // cap park below keys on.
                                    var corridorFailed = false
                                    // vc199: set when the corridor proved the
                                    // terminal produced-nothing class; the
                                    // park is written below, AFTER the
                                    // failure recording (see Parked).
                                    var parkAfterRecord = false
                                    if (error is AppError.TelegramError &&
                                        ChatHealDecision.isHealableFailure(
                                            error.code, error.message
                                        )
                                    ) {
                                        when (healAndRepublish(entity, healProbes, stopReasonRecorder)) {
                                            HealAttemptOutcome.Published -> {
                                                reportProgress()
                                                return@withPermit
                                            }
                                            HealAttemptOutcome.DeadLettered -> {
                                                // vc194: the empty-caption repair
                                                // already dead-lettered this row
                                                // (by name) — count it separately
                                                // and do NOT record a publish
                                                // failure on top of it.
                                                deadLettered.incrementAndGet()
                                                return@withPermit
                                            }
                                            HealAttemptOutcome.Parked -> {
                                                parkAfterRecord = true
                                            }
                                            HealAttemptOutcome.Failed -> {
                                                corridorFailed = chatHealer != null
                                            }
                                        }
                                    }
                                    // vc189 Note 1 fix 1+3: isolate the failure
                                    // to this row. It stays pending with its
                                    // baseline intact, the failure is recorded
                                    // on the row (attempt counter + last error;
                                    // at the cap the pending query deprioritises
                                    // it into the Home failed-items surface),
                                    // and every other file in the batch proceeds.
                                    SafeLog.w(
                                        TAG,
                                        "Caption publish permanently rejected for " +
                                            "${entity.id} (message ${entity.messageId}); " +
                                            "recording the failure and continuing: $error"
                                    )
                                    fileDao.recordPublishFailure(entity.id, error.toString())
                                    permanentFailures.incrementAndGet()
                                    // vc199 Trigger B: the corridor proved
                                    // the terminal produced-nothing class —
                                    // park the row durably NOW, after the
                                    // failure recording, so the park reason
                                    // is the row's final recorded error and
                                    // no later drain ever fetches it again.
                                    if (parkAfterRecord) {
                                        fileDao.parkPublish(
                                            entity.id,
                                            "vc199: parked — the post at this file's address " +
                                                "could not be downloaded on any route (no " +
                                                "bytes ever arrived); the server-side copy " +
                                                "is not deliverable"
                                        )
                                        SafeLog.w(
                                            TAG,
                                            "Caption publish parked '${entity.name}' " +
                                                "(${entity.id}): the verification download " +
                                                "produced nothing and no byte ever moved on " +
                                                "any route; automatic publishing will not " +
                                                "retry this file — it waits for a per-file " +
                                                "user action (Retry now, Replace from a " +
                                                "local copy, or Remove)"
                                        )
                                    }
                                    // vc199 Trigger A: the attempt cap reached
                                    // on a corridor-judged failure (the
                                    // heal/repair corridor was entered with
                                    // a wired healer and returned Failed in
                                    // this same drain — e.g. a verification
                                    // mismatch class) parks the row durably
                                    // instead of leaving it to the revival
                                    // fallback. Plain permanent rejections
                                    // that never entered the corridor keep
                                    // the exact vc198 behaviour, and a
                                    // healer-less drainer never parks.
                                    if (corridorFailed) {
                                        val row = fileDao.byId(entity.id)
                                        if (row != null && row.pendingPublish &&
                                            !row.publishParked &&
                                            row.publishAttempts >= MAX_PUBLISH_ATTEMPTS
                                        ) {
                                            fileDao.parkPublish(
                                                entity.id,
                                                "vc199: parked — publish failed terminally " +
                                                    "through the heal/repair corridor " +
                                                    "($MAX_PUBLISH_ATTEMPTS attempts)"
                                            )
                                            SafeLog.w(
                                                TAG,
                                                "Caption publish parked '${entity.name}' " +
                                                    "(${entity.id}): the attempt cap was " +
                                                    "reached on a corridor-judged failure; " +
                                                    "automatic publishing will not retry " +
                                                    "this file — it waits for a per-file " +
                                                    "user action (Retry now, Replace from " +
                                                    "a local copy, or Remove)"
                                            )
                                        }
                                    }
                                    return@withPermit
                                } else {
                                    aborted.set(true)
                                    return@withPermit
                                }
                            }
                        }
                    }
                }
            }
        }
        jobs.awaitAll()
        // A batch in which every file was deferred (local-only, nothing could
        // be published) must stop the drain: the rows stay pending, so
        // refetching the batch would spin forever. The scheduler retries
        // later; once the upload lands, the publish proceeds normally.
        val madeProgress = published.get() > publishedAtStart
        BatchResult(
            stopDrain = aborted.get() || isStopped() ||
                (deferred.get() > 0 && !madeProgress && permanentFailures.get() == 0),
            permanentFailures = permanentFailures.get(),
            deferred = deferred.get(),
            deadLettered = deadLettered.get()
        )
    }

    /** "Caption already correct" wording on a Telegram error (see publisher). */
    private fun isNotModified(error: AppError): Boolean =
        error is AppError.TelegramError &&
            FileManifestPublisher.isNotModified(error.code, error.message)

    /**
     * Publishing one manifest ends in a `files`-table write, and every such
     * write invalidates the paging source behind the Files/Gallery lists,
     * forcing a visible-list reload on the main thread. While the user is
     * scrolling or a folder/tab change is settling (PublishInteractionGate),
     * wait for a quiet window instead of landing that reload mid-gesture.
     * Fails open after [MAX_INTERACTION_WAIT_MS] so interaction can delay a
     * drain but never starve it.
     */
    private suspend fun awaitInteractionWindow(isStopped: () -> Boolean): Boolean {
        var waitedMs = 0L
        while (PublishInteractionGate.isBusy()) {
            if (isStopped()) return false
            if (waitedMs >= MAX_INTERACTION_WAIT_MS) return true
            delay(INTERACTION_POLL_MS.milliseconds)
            waitedMs += INTERACTION_POLL_MS
        }
        return true
    }

    private suspend fun waitOut(
        seconds: Int,
        isStopped: () -> Boolean,
        onWaiting: suspend (Int) -> Unit
    ): Boolean {
        var left = seconds
        while (left > 0) {
            if (isStopped()) return false
            onWaiting(left)
            val step = minOf(left, WAIT_TICK_SECONDS)
            delay((step * 1000L).milliseconds)
            left -= step
        }
        return true
    }

    /** The ways one heal attempt for a row can end (vc194; vc199 adds [Parked]). */
    private enum class HealAttemptOutcome {
        /** The row published (healed retry, vc193 replace-post, or vc194 widened repair). */
        Published,

        /**
         * vc194: the empty-caption repair proved the file's bytes exist
         * nowhere reachable and the row was dead-lettered (by name). The
         * caller counts it separately and records NO publish failure.
         */
        DeadLettered,

        /**
         * vc199: the repair corridor proved the terminal produced-nothing
         * class (a post at the row's address whose bytes no route could
         * obtain, no byte ever moving). The caller records the original
         * permanent failure exactly as for [Failed] and THEN parks the
         * row durably — the park write comes after the failure recording
         * so the park's reason is the row's final recorded error.
         */
        Parked,

        /** Nothing landed; the caller records the original permanent failure as before. */
        Failed
    }

    /**
     * vc191 S1 / vc192: one self-heal attempt for a healable rejection.
     * Probes via [ManifestChatHealer] (bounded, per-drain miss cache in
     * [healProbes]); on any proven outcome — verified in place, re-pointed,
     * or found by caption search — retries the publish exactly once against
     * the outcome's row (the ORIGINAL row for verified-in-place: the probe
     * loaded the message into TDLib's local DB, so the same address can now
     * accept the edit) and seals it on success. A healed retry rejected
     * with the same healable 400 escalates once to replace-post (vc193,
     * see [replacePost]). A [HealResult.NotFound] outcome — the manifest
     * exists nowhere — widens once to the vc194 empty-caption repair (see
     * [repairNotFoundRow]): the row's bytes may still sit at its own
     * address under an empty caption. Any other failure — probe error, a
     * differently-rejected retry — returns [HealAttemptOutcome.Failed] and
     * the caller records the original permanent failure as before. Never
     * loops: this runs once per row per drain, inside the row's single
     * attempt, and no caption edit is ever retried beyond the one healed
     * retry above.
     */
    private suspend fun healAndRepublish(
        entity: FileEntity,
        healProbes: MutableSet<Pair<String, Long>>,
        stopReasonRecorder: (String) -> Unit = {}
    ): HealAttemptOutcome {
        val healer = chatHealer ?: return HealAttemptOutcome.Failed
        val healed = when (
            val outcome = try {
                healer.heal(entity, healProbes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(TAG, "Heal attempt threw for ${entity.id}; recording the failure", e)
                return HealAttemptOutcome.Failed
            }
        ) {
            is HealResult.VerifiedInPlace -> outcome.entity
            is HealResult.Repointed -> outcome.entity
            is HealResult.RepointedBySearch -> outcome.entity
            HealResult.NotFound -> return repairNotFoundRow(entity, stopReasonRecorder)
        }
        val retry = try {
            manifestPublisher.publish(healed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Healed publish threw for ${healed.id} (chat ${healed.chatId}); " +
                    "recording the failure",
                e
            )
            return HealAttemptOutcome.Failed
        }
        return when (retry) {
            is AppResult.Success -> {
                clearIfUnchanged(healed, accepted = true)
                SafeLog.w(
                    TAG,
                    "Heal succeeded for ${healed.id}: published at chat " +
                        "${healed.chatId}, message ${healed.messageId} " +
                        "(row was chat ${entity.chatId}, message ${entity.messageId})"
                )
                HealAttemptOutcome.Published
            }
            is AppResult.Failure -> {
                SafeLog.w(
                    TAG,
                    "Healed publish still rejected for ${healed.id} " +
                        "(chat ${healed.chatId}): ${retry.error}"
                )
                // vc193 replace-post escalation: the heal just PROVED the
                // manifest post present (verified in place / re-pointed /
                // found by search) and the retry was still rejected with
                // the same healable 400 — the proven permanently-uneditable
                // pattern (Telegram-level proof, 2026-12-02). No caption
                // edit can ever land on such a post, so the post itself is
                // replaced with a fresh upload. ONLY that exact pattern
                // escalates: a rate limit, a timeout, or any other retry
                // failure falls through to the normal failure recording.
                val retryError = retry.error
                if (retryError is AppError.TelegramError &&
                    ChatHealDecision.isHealableFailure(retryError.code, retryError.message) &&
                    bulkDrain
                ) {
                    // vc253: replace-post downloads + re-uploads the file.
                    // In a bulk drain that eats storage/network/battery
                    // per row; defer it — the failure is recorded as
                    // before and a later small drain runs the corridor.
                    SafeLog.w(
                        TAG,
                        "Replace-post deferred for ${healed.id} during bulk drain"
                    )
                    HealAttemptOutcome.Failed
                } else if (retryError is AppError.TelegramError &&
                    ChatHealDecision.isHealableFailure(retryError.code, retryError.message) &&
                    replacePost(healed, stopReasonRecorder)
                ) {
                    HealAttemptOutcome.Published
                } else {
                    HealAttemptOutcome.Failed
                }
            }
        }
    }

    /**
     * vc194: one widened-repair attempt for a row whose heal just proved
     * its manifest exists NOWHERE (the empty-caption family: the content
     * post's manifest caption never landed, so no probe or caption search
     * can find it, and the publish edit is rejected). Runs inside the
     * row's single drain attempt — no extra parallelism, flood pacing
     * untouched, and NO further caption-edit attempt: the replacer's
     * [ManifestPostReplacer.repairEmptyCaption] owns the ordered safety
     * contract (probe own address → download-verify: size + SHA-256 for
     * hashed rows, the vc195 address+size+name triple with a computed-hash
     * heal for hash-less rows → vc193 replace-post tail; else local-copy
     * upload; else dead-letter). vc195: the replacer reports each stop
     * through [stopReasonRecorder] (REASON_* buckets), aggregated for the
     * "Drain finished" summary.
     * A [ReplacePostResult.DeadLettered] outcome is written to the row
     * HERE (the drainer owns failure-state writes, as with
     * `recordPublishFailure`) and reported as
     * [HealAttemptOutcome.DeadLettered] so the caller counts it in the
     * drain summary separately from permanent publish failures.
     */
    private suspend fun repairNotFoundRow(
        entity: FileEntity,
        stopReasonRecorder: (String) -> Unit = {}
    ): HealAttemptOutcome {
        if (bulkDrain) {
            // vc253: same bulk deferral as replace-post — the repair
            // downloads the file to verify it. Recorded as a normal
            // failure for this drain; a small drain runs the corridor.
            SafeLog.w(TAG, "Empty-caption repair deferred for ${entity.id} during bulk drain")
            return HealAttemptOutcome.Failed
        }
        val replacer = postReplacer ?: return HealAttemptOutcome.Failed
        val outcome = try {
            replacer.repairEmptyCaption(entity, onStopReason = stopReasonRecorder) { replaced ->
                clearIfUnchanged(replaced, accepted = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Empty-caption repair threw for ${entity.id} " +
                    "('${entity.name}'); recording the failure",
                e
            )
            return HealAttemptOutcome.Failed
        }
        return when (outcome) {
            ReplacePostResult.Replaced -> {
                SafeLog.w(
                    TAG,
                    "Empty-caption repair published ${entity.id} " +
                        "('${entity.name}') on a fresh manifested post; row sealed"
                )
                HealAttemptOutcome.Published
            }
            ReplacePostResult.DeadLettered -> {
                fileDao.markPublishDeadLetter(
                    entity.id,
                    "vc194 empty-caption repair: no document post at the row's " +
                        "address and no usable local copy — the file's bytes " +
                        "exist nowhere the app can reach"
                )
                SafeLog.w(
                    TAG,
                    "Empty-caption repair dead-lettered '${entity.name}' " +
                        "(${entity.id}); counted separately in the drain summary"
                )
                // vc199: dead-lettering is a terminal verdict — park the
                // row durably in the same pass so neither the drainer's
                // revival fallback nor Sync now can resurrect it; only a
                // per-file user action (or a fresh edit) lifts the park.
                // The flag-only write keeps the vc194 dead-letter reason
                // above as the row's recorded error (W4/R7 pin it).
                fileDao.parkPublishOnly(entity.id)
                HealAttemptOutcome.DeadLettered
            }
            ReplacePostResult.DownloadProducedNothing -> {
                // vc199 Trigger B (the EP26 shape, reports 73–75): a post
                // IS at the row's address but its bytes could not be
                // obtained on managed, direct or clear-and-retry, and no
                // byte ever moved. The park itself is written by the
                // caller (see HealAttemptOutcome.Parked) AFTER it records
                // this failure, so the park reason stays the row's final
                // recorded error; the failure accounting here is exactly
                // vc198's (attempt +1, counted as a permanent failure) —
                // only the row's future fetchability changes, starting
                // with the very next drain.
                SafeLog.w(
                    TAG,
                    "Empty-caption repair proved the terminal class for " +
                        "'${entity.name}' (${entity.id}): the verification " +
                        "download produced nothing and no byte ever moved " +
                        "on any route; the caller parks the row durably"
                )
                HealAttemptOutcome.Parked
            }
            ReplacePostResult.SkippedMultiPart -> HealAttemptOutcome.Failed
            ReplacePostResult.Failed -> HealAttemptOutcome.Failed
        }
    }

    /**
     * vc193: one replace-post attempt for a row whose post is proven
     * present yet permanently uneditable. Runs inside the row's single
     * drain attempt (no extra parallelism, flood pacing untouched). The
     * replacer owns the safety ordering — content, fresh upload, read-back
     * verification, re-point, seal (via [clearIfUnchanged]), old-post
     * delete last — and reports [ReplacePostResult.Replaced] only when
     * the row is sealed on the verified new post. Any other outcome
     * returns false and the caller records the original permanent failure
     * exactly as before; the row and the old post stay as they were.
     */
    private suspend fun replacePost(
        healed: FileEntity,
        stopReasonRecorder: (String) -> Unit = {}
    ): Boolean {
        val replacer = postReplacer ?: return false
        val outcome = try {
            replacer.replace(healed, onStopReason = stopReasonRecorder) { replaced ->
                clearIfUnchanged(replaced, accepted = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post escalation threw for ${healed.id} " +
                    "('${healed.name}'); recording the failure",
                e
            )
            return false
        }
        return when (outcome) {
            ReplacePostResult.Replaced -> {
                SafeLog.w(
                    TAG,
                    "Replace-post escalation published ${healed.id} " +
                        "('${healed.name}') on a fresh post; row sealed"
                )
                true
            }
            ReplacePostResult.SkippedMultiPart -> false
            ReplacePostResult.Failed -> false
            // Only repairEmptyCaption can return DeadLettered /
            // DownloadProducedNothing; replace() never does. Mapped to
            // false defensively.
            ReplacePostResult.DeadLettered -> false
            ReplacePostResult.DownloadProducedNothing -> false
        }
    }

    private suspend fun clearIfUnchanged(published: FileEntity, accepted: Boolean) {
        database.inImmediateTransaction {
            val current = fileDao.byId(published.id) ?: return@inImmediateTransaction
            if (accepted && published.messageId != null) {
                fileDao.setRemoteBase(published.id, FileBase.of(published).toText())
                fileDao.resetPublishFailure(published.id)
            }
            // vc189 Note 1 fix 5: compare only the fields the publisher owns.
            // The old whole-row `==` let an unrelated concurrent rewrite (sync
            // reconciliation touching remoteFileId/addedAt-adjacent fields)
            // silently veto the clear, re-sending an identical caption forever.
            val unchanged = publisherOwnedFieldsEqual(current, published)
            if (unchanged) {
                fileDao.clearPendingPublish(published.id)
            } else if (accepted) {
                SafeLog.d(
                    TAG,
                    "Clear deferred for ${published.id}: a publisher-owned field " +
                        "changed while its caption was being published"
                )
            }
        }
        if (accepted && published.trashedAt == null) {
            // vc250: move/rename/restore caption is durable; mirror it
            // into backup clones (never a delete clone).
            // vc253: a trash caption never enqueues backup work.
            runCatching { backupDrives?.enqueueForFile(published.id) }
        }
    }

    /**
     * Exactly the manifest-relevant fields [FileManifestPublisher] sends:
     * [FileBase] (name, folder, hidden/archived/favourite, trashedAt) plus the
     * content hash and dimensions carried in the manifest.
     */
    private fun publisherOwnedFieldsEqual(current: FileEntity, published: FileEntity): Boolean =
        FileBase.of(current) == FileBase.of(published) &&
            current.contentHash == published.contentHash &&
            current.width == published.width &&
            current.height == published.height &&
            current.durationMs == published.durationMs

    private suspend fun folderSnapshot() = Pair(
        folderDao.allFoldersAnyOwner().map { it.copy(pendingPublish = false) }.sortedBy { it.id },
        tombstoneDao.all().sortedBy { it.id }
    )

    /**
     * Deleting a message that is already gone is accepted, so replaying after a crash costs
     * nothing.
     */
    private suspend fun replayDeletes(isStopped: () -> Boolean) {
        while (true) {
            if (isStopped()) return
            val batch = pendingDeleteDao.oldest(BATCH_SIZE)
            if (batch.isEmpty()) return

            var clearedAnyGroup = false
            for ((chatId, pending) in batch.groupBy { it.chatId }) {
                if (isStopped()) return
                val messageIds = pending.map { it.messageId }
                try {
                    telegramClient.deleteMessages(chatId, messageIds)
                } catch (e: TelegramException) {
                    if (e.code !in PERMANENT_CODES) {
                        // vc189 Note 1 fix 6: this group stays queued for the
                        // next drain, but it must not block other groups or
                        // the file phase -- deletes are idempotent.
                        SafeLog.w(
                            TAG,
                            "Replaying ${messageIds.size} deletes failed; " +
                                "leaving this group queued and continuing",
                            e
                        )
                        continue
                    }
                    SafeLog.w(TAG, "Dropping unrepeatable delete: ${e.message}")
                }
                fileDao.deleteByIds(pending.map { it.fileId })
                pendingDeleteDao.clear(chatId, messageIds)
                clearedAnyGroup = true
            }
            // If no group cleared, the next fetch would return the same batch:
            // one pass per drain is enough, the next drain retries them.
            if (!clearedAnyGroup) return
        }
    }

    /** A rejected edit never succeeds on retry, unlike a rate limit or an outage. */
    private fun isPermanent(error: AppError): Boolean =
        error is AppError.TelegramError && error.code in PERMANENT_CODES

    /**
     * vc190 Note 9 fix 1: code 408 here is synthetic — both TDLib clients set
     * `REQUEST_TIMEOUT_CODE = 408` when Telegram does not answer within 45 s.
     * That is a local stall, not a server rejection, so it must never enter
     * the permanent band even though 408 sits inside 400..499 numerically.
     * Genuine server 400s (MESSAGE_ID_INVALID etc.) are unaffected.
     */
    private fun isTimeout(error: AppError): Boolean =
        error is AppError.TelegramError && error.code == TIMEOUT_CODE

    private companion object {
        const val TAG = "PublishOutbox"
        const val BATCH_SIZE = 100
        const val MAX_PARALLEL_PUBLISHES = 4
        const val INLINE_WAIT_LIMIT = 900
        const val WAIT_TICK_SECONDS = 15
        const val MAX_FOLDER_PUSHES = 3
        /** Keep in sync with the literal cap in FileDao's pending/failed queries. */
        const val MAX_PUBLISH_ATTEMPTS = 3
        const val INTERACTION_POLL_MS = 200L
        const val MAX_INTERACTION_WAIT_MS = 30_000L
        val PERMANENT_CODES = 400..499
        /** Synthetic local request-timeout code (see [isTimeout]). */
        const val TIMEOUT_CODE = 408
        /** vc190 Note 9 fix 3: per-file inline rate-limit wait bounds, per drain. */
        const val MAX_INLINE_WAITS_PER_FILE = 3
        const val MAX_INLINE_WAIT_SECONDS_PER_FILE = 120
        /** Soft drain deadline, safely under WorkManager's ~10-minute limit. */
        const val DRAIN_DEADLINE_MS = 420_000L
        /** vc253: above this pending count a drain is "bulk" (upload yield + replace defer). */
        const val BULK_DRAIN_THRESHOLD = 20
        const val QUARANTINE_BATCH = 500
        const val SQL_BATCH = 400
        const val UPLOAD_YIELD_MS = 120_000L
        const val UPLOAD_YIELD_POLL_MS = 5_000L
    }
}
