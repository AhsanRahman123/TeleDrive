package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType

/**
 * vc275 (Notes 4+11+12): ONE transfer truth. Row, island, bubble
 * and notification all render this snapshot instead of recomputing
 * speed/ETA/percent/label with four private meters (the proven
 * cause of island-vs-row disagreement and fake frozen speeds).
 *
 * Rules: speed is the SUSTAINED rate over a trailing window
 * including stall gaps (vc276 Note 49: burst speed extrapolated
 * over the whole file was the false 17 m ETA), so speed/ETA stay
 * present and honest through a gap instead of blanking;
 * Finishing is a latched phase with speed 0 and no ETA;
 * aggregate percent is the raw true byte percent over the DB
 * totals plus pending-import bytes (vc276 Note 48: the vc275
 * high-water latch over a growing denominator was the false
 * 100%), capped at 99 whenever anything is left — bytes,
 * picked files, or a bytes-complete file still finishing
 * (guardian defect 1: "100% · 4/5 done · 1 left"); 100 only
 * at leftCount=0;
 * aggregate speed is the SUM of per-file speeds so a completion
 * can never spike it.
 */
enum class TransferPhase {
    PREPARING,
    WAITING_SLOT,
    WAITING_TELEGRAM,
    CONNECTING,
    FLOOD_WAIT,
    RUNNING,
    FINISHING,
    NO_RECENT_PROGRESS,
    QUEUED,
    PAUSED,
    FAILED,
    COMPLETED,
    CANCELED
}

data class TransferTruth(
    val id: String,
    val phase: TransferPhase,
    val percent: Int,
    val speedBytesPerSecond: Long,
    val etaSeconds: Long?,
    val transferredBytes: Long,
    val totalBytes: Long,
    /** vc276: ms since this row's bytes last changed (0 while moving). */
    val noMovementMs: Long = 0L
)

data class TransferTruthSnapshot(
    val perTransfer: Map<String, TransferTruth> = emptyMap(),
    val aggregatePercent: Int = 0,
    val aggregateSpeedBytesPerSecond: Long = 0L,
    val aggregateEtaSeconds: Long? = null,
    val doneCount: Int = 0,
    val leftCount: Int = 0,
    val runningCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val currentName: String? = null,
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val anyFinishing: Boolean = false,
    val waitingStage: TransferStage? = null,
    /** vc276: a running row moved bytes before but not recently. */
    val anyStalled: Boolean = false
) {
    val totalCount: Int get() = doneCount + leftCount
}

class TransferTruthEngine {

    private class Track {
        val samples = mutableListOf<Pair<Long, Long>>() // (now, bytes)
        var lastBytes: Long = -1L
        var lastChangeAt: Long = 0L
        var hasMoved: Boolean = false
        var finishingLatched: Boolean = false
    }

    private val tracks = mutableMapOf<String, Track>()

    // Guardian: row (composition) and snapshot (worker) share
    // tracks; both entry points hold the same monitor.
    @Synchronized
    fun updateRow(row: TransferTask, nowMillis: Long): TransferTruth =
        truthFor(row, nowMillis)

    @Synchronized
    fun update(
        rows: List<TransferTask>,
        doneCount: Int,
        leftCount: Int,
        nowMillis: Long,
        batchCompletedBytes: Long = 0L,
        // vc276 (Note 48): authoritative DB byte totals. When
        // present (>= 0) they own the aggregate denominator;
        // the caller row list (filtered/capped/paused-excluded)
        // only feeds per-file truth and can never move percent.
        aggregateDoneBytes: Long = -1L,
        aggregateTotalBytes: Long = -1L,
        // Picked files still preparing: their bytes/count are
        // in the denominator from pick time, so percent can
        // never claim 100 before the last picked file starts.
        pendingBytes: Long = 0L,
        pendingCount: Int = 0
    ): TransferTruthSnapshot {
        val unfinished = rows.filter {
            it.state == TransferState.RUNNING ||
                it.state == TransferState.QUEUED ||
                it.state == TransferState.PAUSED
        }
        val perTransfer = rows.associate { it.id to truthFor(it, nowMillis) }
        // Forget tracks for rows that left unfinished work, so a
        // later retry baselines fresh (pre-existing bytes are
        // never speed).
        val liveIds = unfinished.map { it.id }.toSet()
        tracks.keys.retainAll(liveIds)

        val doneBytes = if (aggregateDoneBytes >= 0L) {
            aggregateDoneBytes
        } else {
            unfinished.sumOf { it.transferredBytes } +
                batchCompletedBytes
        }
        val totalBytes = (if (aggregateTotalBytes >= 0L) {
            aggregateTotalBytes
        } else {
            unfinished.sumOf { it.sizeBytes } + batchCompletedBytes
        }) + pendingBytes.coerceAtLeast(0L)
        val remainingBytes =
            (totalBytes - doneBytes).coerceAtLeast(0L)
        // Raw true percent, no latch. Guardian defect 1: cap
        // at 99 whenever leftCount>0 — including the finishing
        // case where every byte is done but send/finishing/
        // pacer wait remains. 100 only when nothing is left,
        // no bytes remain and no picked file is preparing.
        val rawPercent = if (totalBytes > 0L) {
            (doneBytes.coerceIn(0L, totalBytes) * 100L / totalBytes)
                .toInt()
        } else {
            0
        }
        val aggregatePercent = when {
            rawPercent < 100 -> rawPercent
            leftCount > 0 || remainingBytes > 0L ||
                pendingCount > 0 -> 99
            else -> 100
        }
        val aggregateSpeed = perTransfer.values
            .sumOf { it.speedBytesPerSecond }
        val remaining = (totalBytes - doneBytes).coerceAtLeast(0L)
        val current = unfinished
            .filter { it.state == TransferState.RUNNING }
            .sortedWith(
                compareByDescending<TransferTask> { it.priority }
                    .thenBy { it.createdAt }
            )
            .firstOrNull()
        return TransferTruthSnapshot(
            perTransfer = perTransfer,
            aggregatePercent = aggregatePercent,
            aggregateSpeedBytesPerSecond = aggregateSpeed,
            aggregateEtaSeconds = etaSeconds(remaining, aggregateSpeed),
            doneCount = doneCount,
            leftCount = leftCount,
            runningCount = unfinished.count {
                it.state == TransferState.RUNNING
            },
            queuedCount = unfinished.count {
                it.state == TransferState.QUEUED
            },
            pausedCount = unfinished.count {
                it.state == TransferState.PAUSED
            },
            failedCount = rows.count { it.state == TransferState.FAILED },
            currentName = current?.displayName,
            doneBytes = doneBytes,
            totalBytes = totalBytes,
            anyFinishing = perTransfer.values.any {
                it.phase == TransferPhase.FINISHING
            },
            waitingStage = current?.stage?.takeIf {
                it == TransferStage.WAITING_TELEGRAM ||
                    it == TransferStage.CONNECTING ||
                    it == TransferStage.FLOOD_WAIT ||
                    it == TransferStage.WAITING_SLOT ||
                    it == TransferStage.PREPARING
            },
            anyStalled = perTransfer.values.any {
                it.phase == TransferPhase.NO_RECENT_PROGRESS ||
                    (it.noMovementMs >= STALLED_MS &&
                        it.transferredBytes > 0L &&
                        it.phase == TransferPhase.RUNNING)
            }
        )
    }

    private fun truthFor(row: TransferTask, nowMillis: Long): TransferTruth {
        val track = tracks.getOrPut(row.id) { Track() }
        if (row.state != TransferState.RUNNING) {
            track.finishingLatched = false
            track.hasMoved = false
            track.samples.clear()
            track.lastBytes = row.transferredBytes
            track.lastChangeAt = nowMillis
        } else {
            if (track.lastBytes < 0L) {
                // First sight baselines: pre-existing bytes are
                // never counted as movement.
                track.lastBytes = row.transferredBytes
                track.lastChangeAt = nowMillis
                track.samples += nowMillis to row.transferredBytes
            } else if (row.transferredBytes > track.lastBytes) {
                if (!track.hasMoved) {
                    track.hasMoved = true
                    // Preparation/wait before the first byte is
                    // not movement time: re-baseline one second
                    // before the first observed byte so speed
                    // reads full from the first seconds (Note 49
                    // emergency upload), not diluted by waiting.
                    val baseline = track.samples.firstOrNull()
                    if (baseline != null && track.samples.size == 1) {
                        track.samples[0] =
                            (nowMillis - FIRST_BYTE_CREDIT_MS)
                                .coerceAtLeast(baseline.first) to
                                baseline.second
                    }
                }
                track.lastBytes = row.transferredBytes
                track.lastChangeAt = nowMillis
                track.samples += nowMillis to row.transferredBytes
            }
            // Keep the trailing window plus one older anchor.
            val cutoff = nowMillis - WINDOW_MS
            while (track.samples.size > 2 &&
                track.samples[1].first < cutoff
            ) {
                track.samples.removeAt(0)
            }
        }

        val bytesComplete = row.sizeBytes > 0L &&
            row.transferredBytes >= row.sizeBytes
        val nearEndQuiet = row.state == TransferState.RUNNING &&
            (row.type == TransferType.UPLOAD ||
                row.type == TransferType.BACKUP) &&
            row.sizeBytes > 0L &&
            row.transferredBytes * 10L >= row.sizeBytes * 9L &&
            nowMillis - maxOf(row.updatedAt, track.lastChangeAt) >
            FINISHING_QUIET_MS
        if (row.state == TransferState.RUNNING &&
            (bytesComplete || nearEndQuiet ||
                row.stage == TransferStage.FINISHING)
        ) {
            track.finishingLatched = true
        }

        val phase = phaseFor(row, track, nowMillis)
        val speed = if (
            row.state != TransferState.RUNNING ||
            phase == TransferPhase.FINISHING ||
            phase == TransferPhase.PREPARING ||
            phase == TransferPhase.WAITING_SLOT ||
            phase == TransferPhase.WAITING_TELEGRAM ||
            phase == TransferPhase.CONNECTING ||
            phase == TransferPhase.FLOOD_WAIT
        ) {
            0L
        } else {
            measuredSpeed(track, nowMillis)
        }
        val percent = when {
            row.sizeBytes <= 0L -> 0
            // vc280: 100 only when truly finished; bytes up
            // but message not settled reads Finishing at 99.
            row.state == TransferState.COMPLETED -> 100
            else -> (row.transferredBytes.coerceAtLeast(0L) * 100L /
                row.sizeBytes).toInt().coerceIn(0, 99)
        }
        return TransferTruth(
            id = row.id,
            phase = phase,
            percent = percent,
            speedBytesPerSecond = speed,
            etaSeconds = etaSeconds(
                (row.sizeBytes - row.transferredBytes).coerceAtLeast(0L),
                speed
            ),
            transferredBytes = row.transferredBytes,
            totalBytes = row.sizeBytes,
            noMovementMs = if (
                row.state == TransferState.RUNNING && track.hasMoved
            ) {
                (nowMillis - track.lastChangeAt).coerceAtLeast(0L)
            } else {
                0L
            }
        )
    }

    private fun phaseFor(
        row: TransferTask,
        track: Track,
        nowMillis: Long
    ): TransferPhase = when (row.state) {
        TransferState.QUEUED -> TransferPhase.QUEUED
        TransferState.PAUSED -> TransferPhase.PAUSED
        TransferState.FAILED -> TransferPhase.FAILED
        TransferState.COMPLETED -> TransferPhase.COMPLETED
        TransferState.CANCELLED -> TransferPhase.CANCELED
        TransferState.RUNNING -> when {
            track.finishingLatched -> TransferPhase.FINISHING
            row.stage == TransferStage.PREPARING ->
                TransferPhase.PREPARING
            row.stage == TransferStage.WAITING_SLOT ->
                TransferPhase.WAITING_SLOT
            row.stage == TransferStage.WAITING_TELEGRAM ->
                TransferPhase.WAITING_TELEGRAM
            row.stage == TransferStage.CONNECTING ->
                TransferPhase.CONNECTING
            row.stage == TransferStage.FLOOD_WAIT ->
                TransferPhase.FLOOD_WAIT
            row.stage == TransferStage.FINISHING ->
                TransferPhase.FINISHING
            row.stage != null -> TransferPhase.PREPARING
            row.transferredBytes == 0L &&
                (row.type == TransferType.UPLOAD ||
                    row.type == TransferType.BACKUP) ->
                TransferPhase.WAITING_TELEGRAM
            nowMillis - maxOf(row.updatedAt, track.lastChangeAt) >
                NO_RECENT_MS -> TransferPhase.NO_RECENT_PROGRESS
            else -> TransferPhase.RUNNING
        }
    }

    /**
     * Sustained rate over the trailing [WINDOW_MS] including
     * stall gaps: bytes moved inside the window divided by the
     * window span actually observed (shorter at the start, so
     * the first seconds read full speed). During a gap the
     * numerator freezes and the span keeps growing, so speed
     * decays truthfully and ETA lengthens — never blank, never
     * burst-extrapolated. Zero only before any movement.
     */
    private fun measuredSpeed(track: Track, nowMillis: Long): Long {
        val samples = track.samples
        if (samples.size < 2 || !track.hasMoved) return 0L
        val windowStart = nowMillis - WINDOW_MS
        val first = samples.first()
        val anchorAt: Long
        val anchorBytes: Long
        if (first.first >= windowStart) {
            anchorAt = first.first
            anchorBytes = first.second
        } else {
            // Interpolate bytes at the window start between the
            // anchor sample and the next one.
            var i = 0
            while (i < samples.size - 1 &&
                samples[i + 1].first < windowStart
            ) {
                i++
            }
            val (aAt, aBytes) = samples[i]
            val (bAt, bBytes) = samples[i + 1]
            anchorAt = windowStart
            anchorBytes = if (bAt > aAt) {
                aBytes + (bBytes - aBytes) *
                    (windowStart - aAt) / (bAt - aAt)
            } else {
                bBytes
            }
        }
        val moved = track.lastBytes - anchorBytes
        val span = nowMillis - anchorAt
        if (moved <= 0L || span <= 0L) return 0L
        return moved * 1_000L / span
    }

    private fun etaSeconds(remaining: Long, speed: Long): Long? {
        if (speed <= 0L || remaining <= 0L) return null
        var eta = (remaining + speed - 1L) / speed
        if (eta > 60L) {
            // Round up to calm 5 s steps above a minute.
            eta = ((eta + 4L) / 5L) * 5L
        }
        return eta
    }

    companion object {
        /** The one engine every surface renders (vc275). */
        val shared: TransferTruthEngine = TransferTruthEngine()

        private const val WINDOW_MS = 30_000L
        private const val FIRST_BYTE_CREDIT_MS = 1_000L
        private const val STALLED_MS = 5_000L
        private const val FINISHING_QUIET_MS = 5_000L
        private const val NO_RECENT_MS = 15_000L
    }
}

/**
 * Upload priorities. Claim order favours small files (vc275
 * Note 5). TDLib preliminary priority: strict size bands
 * (vc275: big 16 behind every smaller upload 24-32) made a
 * big file move only in gaps, but vc276's ONE shared
 * priority went too far the other way — TDLib documents
 * equal priority as FIFO ("the first one for which
 * preliminaryUploadFile was called will be uploaded
 * first"), so a small file admitted by the byte gate to
 * overtake still queued inside TDLib behind every large
 * file issued before it. vc277: every large file stays
 * equal (no large file starves another) and a small file
 * sits exactly one step above, so it overtakes queued
 * large files and finishes in seconds; the bounded gap
 * in a running big file is the small file's own size,
 * never an open-ended wait. Internal decoration uploads
 * (folder state, index snapshot, key backup) run at the
 * lowest priority, never above user bytes.
 */
object UploadPriority {

    /** TDLib preliminary-upload priority for large user files. */
    const val USER_TDLIB_PRIORITY: Int = 24

    /** One step above large files, for small-file overtake. */
    const val SMALL_TDLIB_PRIORITY: Int = USER_TDLIB_PRIORITY + 1

    /** At or below this, a file overtakes inside TDLib too. */
    const val SMALL_FILE_BYTES: Long = 10L * 1024 * 1024

    /** Lowest TDLib priority for internal decoration uploads. */
    const val INTERNAL_TDLIB_PRIORITY: Int = 1

    fun tdlibPriority(sizeBytes: Long): Int =
        if (sizeBytes in 1..SMALL_FILE_BYTES) {
            SMALL_TDLIB_PRIORITY
        } else {
            USER_TDLIB_PRIORITY
        }

    fun internalTdlibPriority(): Int = INTERNAL_TDLIB_PRIORITY

    /**
     * App claim priority for uploads. Kept in 1..5 so a user's
     * explicit download reorder (which moves priority by steps
     * around its own values) is not silently inverted within
     * downloads; uploads only jump queued bigger uploads and
     * priority-0 backup rows.
     */
    fun claimPriority(sizeBytes: Long): Int = when {
        sizeBytes <= 1L * 1024 * 1024 -> 5
        sizeBytes <= 10L * 1024 * 1024 -> 4
        sizeBytes <= 100L * 1024 * 1024 -> 3
        sizeBytes <= 500L * 1024 * 1024 -> 2
        else -> 1
    }
}
