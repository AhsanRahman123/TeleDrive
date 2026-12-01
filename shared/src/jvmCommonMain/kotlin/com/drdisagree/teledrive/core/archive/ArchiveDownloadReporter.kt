package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reports in-ZIP downloads into Transfers history as report-only
 * [TransferType.ARCHIVE_DOWNLOAD] rows.
 *
 * The extraction itself is owned by the archive viewer (PreviewViewModel); this
 * surface only mirrors its lifecycle into a transfer row. Every method tolerates
 * a null record id as a no-op, so an untracked download (see
 * [NoOpArchiveDownloadReporter], and [begin] returning null when its insert
 * fails) flows through the exact same call sites.
 */
interface ArchiveDownloadReporter {

    /** Starts a RUNNING history record; null means this download is untracked. */
    suspend fun begin(displayName: String, sizeBytes: Long): String?

    /**
     * Creates the history record as QUEUED at ACCEPTANCE time (vc189
     * Note 28), before the download has started: a tapped in-ZIP download
     * must be visible in Transfers from the moment it is accepted, exactly
     * like the app's normal downloads, instead of appearing only when its
     * extraction eventually starts (a queued request used to be invisible
     * for as long as any gate — a running preview extraction, the bulk
     * pause latch — held it, and vanished entirely if the viewer went away
     * first). Null means this download is untracked, as with [begin]; the
     * caller then falls back to [begin] at start time. The default keeps
     * reporters that predate queued records (the no-op reporter, test
     * fakes) on the old begin-at-start behaviour.
     */
    suspend fun beginQueued(displayName: String, sizeBytes: Long): String? = null

    /**
     * Marks a record created by [beginQueued] as actually started (the
     * conditional QUEUED -> RUNNING flip) and reports whether the download
     * may proceed: false means the row is no longer QUEUED — the user
     * paused or cancelled this download from Transfers while it waited —
     * and the caller must NOT run it. Called instead of [begin] when the
     * request already carries a queued record. The default (reporters
     * without queued records) always proceeds.
     */
    suspend fun start(recordId: String?): Boolean = true

    /**
     * Terminates a still-QUEUED record whose request will never start
     * (dropped by a bulk cancel, aborted with its batch, or abandoned when
     * its viewer went away), so an accepted download never lingers as a
     * phantom QUEUED row. Non-suspending and best-effort: safe to call from
     * teardown paths that cannot suspend. Default no-op.
     */
    fun abandonQueued(recordId: String?) = Unit

    /** Registers the extraction [job] so Transfers can stop this record. */
    fun attach(recordId: String?, job: Job)

    /** Non-suspend progress callback; implementations throttle the actual writes. */
    fun progress(recordId: String?, transferredBytes: Long)

    suspend fun complete(recordId: String?, localPath: String)

    suspend fun fail(recordId: String?, message: String?)

    /**
     * The extraction's owner stopped (its coroutine was cancelled). The transfer
     * repository may already have written PAUSED/CANCELLED for this record; only
     * a row that is still RUNNING is terminated here.
     *
     * [cause] distinguishes WHY the extraction stopped (vc183): a stop initiated
     * through [ArchiveExtractionJobs] (the user pausing/cancelling from
     * Transfers) keeps the CANCELLED outcome, as does an ordinary owner
     * cancellation (teardown). An internal
     * [kotlinx.coroutines.TimeoutCancellationException] from the byte source —
     * a stop nobody asked for — is a delivery failure and lands FAILED. A null
     * [cause] keeps the historical CANCELLED outcome for callers that cannot
     * say why they stopped.
     */
    suspend fun ownerStopped(recordId: String?, cause: CancellationException? = null)
}

/** Reporter for surfaces that do not write Transfers history (desktop this round). */
object NoOpArchiveDownloadReporter : ArchiveDownloadReporter {
    override suspend fun begin(displayName: String, sizeBytes: Long): String? = null
    override fun attach(recordId: String?, job: Job) = Unit
    override fun progress(recordId: String?, transferredBytes: Long) = Unit
    override suspend fun complete(recordId: String?, localPath: String) = Unit
    override suspend fun fail(recordId: String?, message: String?) = Unit
    override suspend fun ownerStopped(recordId: String?, cause: CancellationException?) = Unit
}

/**
 * The honest archive speed (vc181 A2): a cumulative average over the whole
 * extraction — total bytes over total elapsed since begin() — published only
 * once a full second has elapsed (0 before that, which the UI renders as no
 * speed). The old per-write window divided a 256 KiB inflater burst by the
 * 1–8 ms the burst took to decompress and displayed up to 250 MB/s; a
 * cumulative average can never exceed the true average rate.
 */
object ArchiveProgressMath {

    const val SPEED_FLOOR_MS = 1_000L

    fun speedBytesPerSecond(transferredBytes: Long, startedAtMillis: Long, nowMillis: Long): Long {
        val elapsed = nowMillis - startedAtMillis
        if (elapsed < SPEED_FLOOR_MS || transferredBytes <= 0L) return 0L
        return transferredBytes * 1_000L / elapsed
    }
}

class ArchiveDownloadTracker(
    private val transferDao: TransferDao,
    private val jobs: ArchiveExtractionJobs
) : ArchiveDownloadReporter {

    /**
     * Test seam (vc181 A2): the clock the throttle and speed math read. Production
     * uses the system clock. Integration note (vc181): the seam is a settable
     * property, not a secondary constructor — a Function0 constructor parameter
     * made Koin's singleOf binding overload-ambiguous and tripped the
     * AppModulesTest Koin verify reflection over this class.
     */
    var nowMillis: () -> Long = System::currentTimeMillis

    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Last WRITTEN progress sample per record; the throttle compares against it. */
    private data class ProgressSample(
        val sizeBytes: Long,
        var lastWrittenBytes: Long,
        var lastWrittenAtMillis: Long,
        /** Immutable begin() timestamp; the cumulative-average speed divides by it. */
        val startedAtMillis: Long
    )

    private val samples = ConcurrentHashMap<String, ProgressSample>()

    /** Serializes progress writes per record so launched writes cannot land out of order. */
    private val writeMutexes = ConcurrentHashMap<String, Mutex>()

    override suspend fun begin(displayName: String, sizeBytes: Long): String? =
        insert(displayName, sizeBytes, TransferState.RUNNING, trackProgress = true)

    override suspend fun beginQueued(displayName: String, sizeBytes: Long): String? =
        insert(displayName, sizeBytes, TransferState.QUEUED, trackProgress = false)

    /**
     * Shared record insert for [begin] and [beginQueued]. The progress
     * sample is registered only for a record that is already running: a
     * QUEUED record gets its sample at [start], so its cumulative-average
     * speed is measured from the extraction's start, not from acceptance.
     */
    private suspend fun insert(
        displayName: String,
        sizeBytes: Long,
        state: TransferState,
        trackProgress: Boolean
    ): String? {
        val now = nowMillis()
        val id = UUID.randomUUID().toString()
        val entity = TransferEntity(
            id = id,
            type = TransferType.ARCHIVE_DOWNLOAD,
            fileId = null,
            displayName = displayName,
            localPath = null,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            telegramFileId = null,
            sizeBytes = sizeBytes,
            transferredBytes = 0,
            state = state,
            createdAt = now,
            updatedAt = now
        )
        return try {
            transferDao.upsert(entity)
            if (trackProgress) {
                samples[id] = ProgressSample(sizeBytes, 0L, now, startedAtMillis = now)
            }
            id
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // A history failure must never block the download itself.
            null
        }
    }

    override suspend fun start(recordId: String?): Boolean {
        if (recordId == null) return true
        // Conditional flip, like the terminal writes (vc183 MF-2): if the
        // repository paused/cancelled the queued row before this request
        // started, the flip applies 0 rows, the row keeps the user's
        // outcome, and the caller is told not to run the download at all —
        // a stop the user tapped on the queued row is honoured, not
        // silently overridden by an extraction that saves the file anyway.
        return try {
            val now = nowMillis()
            val row = transferDao.byId(recordId) ?: return false
            samples[recordId] =
                ProgressSample(row.sizeBytes, 0L, now, startedAtMillis = now)
            transferDao.setRunningIfQueued(recordId, now) > 0
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // A history failure must never block the download itself.
            true
        }
    }

    override fun abandonQueued(recordId: String?) {
        if (recordId == null) return
        // Fire-and-forget on the write scope: the callers (queue drop,
        // batch abort, viewer teardown) cannot suspend, and the write is
        // conditional on the row still being QUEUED, so a late landing can
        // never touch a row that started or was terminated meanwhile.
        writeScope.launch {
            try {
                transferDao.setCancelledIfQueued(recordId, nowMillis())
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                // Best-effort history write.
            } finally {
                samples.remove(recordId)
                writeMutexes.remove(recordId)
            }
        }
    }

    override fun attach(recordId: String?, job: Job) {
        if (recordId == null) return
        jobs.register(recordId, job)
    }

    override fun progress(recordId: String?, transferredBytes: Long) {
        if (recordId == null) return
        val now = nowMillis()
        val sample = samples.getOrPut(recordId) {
            // No begin() sample (should not happen): last write at the epoch, so
            // the first progress call flushes immediately.
            ProgressSample(
                sizeBytes = -1L,
                lastWrittenBytes = 0L,
                lastWrittenAtMillis = 0L,
                startedAtMillis = now
            )
        }
        val speed: Long
        synchronized(sample) {
            // Non-advancing samples carry no new information. Dropping them here,
            // before any launch, makes the launched write sequence strictly
            // increasing by construction — the old code launched one unordered
            // coroutine per sample, so a smaller value could land after a larger
            // one and the displayed progress jumped backwards.
            if (transferredBytes <= sample.lastWrittenBytes) return
            val elapsed = now - sample.lastWrittenAtMillis
            val advanced = transferredBytes - sample.lastWrittenBytes
            val shouldWrite = elapsed >= PROGRESS_MIN_INTERVAL_MS ||
                advanced >= PROGRESS_MIN_ADVANCE_BYTES ||
                (sample.sizeBytes >= 0 && transferredBytes == sample.sizeBytes)
            if (!shouldWrite) return
            speed = ArchiveProgressMath.speedBytesPerSecond(
                transferredBytes,
                sample.startedAtMillis,
                now
            )
            sample.lastWrittenBytes = transferredBytes
            sample.lastWrittenAtMillis = now
        }
        val mutex = writeMutexes.getOrPut(recordId) { Mutex() }
        writeScope.launch {
            // Serialized per record; together with the drop above and the DAO's
            // MAX guard, a written row's transferredBytes can never regress.
            mutex.withLock {
                try {
                    transferDao.updateProgress(recordId, transferredBytes, speed, now)
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    // Progress is best-effort; the row's terminal write still lands.
                }
            }
        }
    }

    override suspend fun complete(recordId: String?, localPath: String) {
        if (recordId == null) return
        // Terminal writes are cancellation-proof (vc183): they are usually
        // invoked from the extraction coroutine, and when that coroutine has
        // been cancelled a plain suspend DAO call throws CancellationException
        // before writing, leaving the row RUNNING forever ("No recent
        // progress") — the stop then appears to have done nothing.
        // NonCancellable lets the write land from the cancelled coroutine.
        //
        // The write itself is a CONDITIONAL update (second-pass MF-2): it
        // applies only where the row is still RUNNING, atomically in the SQL,
        // so a PAUSED/CANCELLED the transfer repository wrote at any moment —
        // including between any earlier read and this write — is never
        // overwritten. The old read(RUNNING)-then-write sequence had exactly
        // that overwrite window; there is no read here anymore.
        withContext(NonCancellable) {
            try {
                transferDao.setCompletedIfRunning(recordId, localPath, nowMillis())
            } catch (failure: Exception) {
                // Best-effort: the file is saved either way.
            } finally {
                jobs.unregister(recordId)
                jobs.consumeRegistryCancel(recordId)
                samples.remove(recordId)
                writeMutexes.remove(recordId)
            }
        }
    }

    override suspend fun fail(recordId: String?, message: String?) {
        if (recordId == null) return
        // Cancellation-proof and conditional, like complete() (vc183 MF-2):
        // a failure reported from an already-cancelled extraction coroutine
        // must still land, but only over a row that is still RUNNING.
        withContext(NonCancellable) {
            try {
                transferDao.setFailedIfRunning(
                    recordId,
                    TransferState.FAILED,
                    message,
                    nowMillis()
                )
            } catch (failure: Exception) {
                // Best-effort history write.
            } finally {
                jobs.unregister(recordId)
                jobs.consumeRegistryCancel(recordId)
                samples.remove(recordId)
                writeMutexes.remove(recordId)
            }
        }
    }

    override suspend fun ownerStopped(recordId: String?, cause: CancellationException?) {
        if (recordId == null) return
        // Cancellation-proof and conditional, like complete(): this is
        // normally called from the extraction coroutine's own
        // CancellationException catch, i.e. from a context that is already
        // cancelled (vc183), and its write must land — but only over a row
        // that is still RUNNING (MF-2). In particular the internal-timeout
        // FAILED below can no longer overwrite a PAUSED a concurrent Pause
        // tap wrote while this call was on its way to the DAO.
        withContext(NonCancellable) {
            try {
                val registryStop = jobs.wasCancelledViaRegistry(recordId)
                when {
                    // A Transfers stop (the repository normally already
                    // wrote PAUSED/CANCELLED; a still-RUNNING row becomes
                    // CANCELLED), a caller that cannot name its cause, and
                    // ordinary owner teardown all keep the historical
                    // CANCELLED outcome.
                    registryStop || cause == null || cause !is TimeoutCancellationException ->
                        transferDao.setStateIfRunning(
                            recordId,
                            TransferState.CANCELLED,
                            nowMillis()
                        )
                    // Nobody asked for this stop: the byte source's own
                    // delivery deadline fired. That is a failure, not a
                    // user cancellation.
                    else -> transferDao.setFailedIfRunning(
                        recordId,
                        TransferState.FAILED,
                        "Telegram did not deliver the file in time. Try again.",
                        nowMillis()
                    )
                }
            } catch (failure: Exception) {
                // Best-effort history write.
            } finally {
                jobs.unregister(recordId)
                jobs.consumeRegistryCancel(recordId)
                samples.remove(recordId)
                writeMutexes.remove(recordId)
            }
        }
    }

    private companion object {
        const val PROGRESS_MIN_INTERVAL_MS = 250L
        const val PROGRESS_MIN_ADVANCE_BYTES = 256L * 1024
    }
}
