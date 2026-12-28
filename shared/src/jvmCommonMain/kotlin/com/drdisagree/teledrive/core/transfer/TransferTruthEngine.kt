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
 * Rules: speed from byte history sampled on update/tick (never on
 * event arrival alone), no movement for 2.5 s means no speed on
 * every surface at the same tick, Finishing is a latched phase
 * with speed 0 and no ETA, aggregate percent is a single
 * high-water latch, aggregate speed is the SUM of per-file speeds
 * so a completion can never spike it.
 */
enum class TransferPhase {
    PREPARING,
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
    val totalBytes: Long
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
    val waitingStage: TransferStage? = null
) {
    val totalCount: Int get() = doneCount + leftCount
}

class TransferTruthEngine {

    private class Track {
        val samples = mutableListOf<Pair<Long, Long>>() // (now, bytes)
        var lastBytes: Long = -1L
        var lastChangeAt: Long = 0L
        var emaSpeed: Long = 0L
        var finishingLatched: Boolean = false
    }

    private val tracks = mutableMapOf<String, Track>()
    private var percentLatch: Int = 0
    // Guardian fix: ids of the batch the latch belongs to. A
    // disjoint new batch (worker early-returned on empty, so
    // no idle update reset the latch) starts from its own raw
    // percent instead of inheriting a stale 100%.
    private var latchBatchIds: Set<String> = emptySet()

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
        batchCompletedBytes: Long = 0L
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

        val doneBytes = unfinished.sumOf { it.transferredBytes } +
            batchCompletedBytes
        val totalBytes = unfinished.sumOf { it.sizeBytes } +
            batchCompletedBytes
        val rawPercent = if (totalBytes > 0L) {
            (doneBytes.coerceIn(0L, totalBytes) * 100L / totalBytes).toInt()
        } else {
            0
        }
        val batchIds = unfinished.map { it.id }.toSet()
        if (leftCount <= 0 && unfinished.isEmpty()) {
            percentLatch = 0
            latchBatchIds = emptySet()
        } else if (
            latchBatchIds.isNotEmpty() && batchIds.isNotEmpty() &&
            batchIds.intersect(latchBatchIds).isEmpty()
        ) {
            percentLatch = rawPercent
            latchBatchIds = batchIds
        } else {
            if (rawPercent > percentLatch) {
                percentLatch = rawPercent
            }
            latchBatchIds = latchBatchIds + batchIds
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
            aggregatePercent = percentLatch,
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
                    it == TransferStage.PREPARING
            }
        )
    }

    private fun truthFor(row: TransferTask, nowMillis: Long): TransferTruth {
        val track = tracks.getOrPut(row.id) { Track() }
        if (row.state != TransferState.RUNNING) {
            track.finishingLatched = false
            track.emaSpeed = 0L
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
            phase == TransferPhase.WAITING_TELEGRAM ||
            phase == TransferPhase.CONNECTING ||
            phase == TransferPhase.FLOOD_WAIT
        ) {
            track.emaSpeed = 0L
            0L
        } else {
            measuredSpeed(track, nowMillis)
        }
        val percent = when {
            row.sizeBytes <= 0L -> 0
            bytesComplete -> 100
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
            totalBytes = row.sizeBytes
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

    private fun measuredSpeed(track: Track, nowMillis: Long): Long {
        if (nowMillis - track.lastChangeAt >= STALE_MS) {
            track.emaSpeed = 0L
            return 0L
        }
        val samples = track.samples
        if (samples.size < 2) return track.emaSpeed
        val (firstAt, firstBytes) = samples.first()
        val (lastAt, lastBytes) = samples.last()
        val dt = lastAt - firstAt
        if (dt < MIN_HISTORY_MS) return track.emaSpeed
        val moved = lastBytes - firstBytes
        val sample = if (moved > 0L) moved * 1_000L / dt else 0L
        track.emaSpeed = if (track.emaSpeed == 0L) {
            sample
        } else {
            (track.emaSpeed + sample) / 2L
        }
        return track.emaSpeed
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

        private const val WINDOW_MS = 4_000L
        private const val MIN_HISTORY_MS = 1_000L
        private const val STALE_MS = 2_500L
        private const val FINISHING_QUIET_MS = 5_000L
        private const val NO_RECENT_MS = 15_000L
    }
}

/** vc275 Note 5: size-band priorities, small files first. */
object UploadPriority {

    /** TDLib preliminary-upload priority (1..32, higher earlier). */
    fun tdlibPriority(sizeBytes: Long): Int = when {
        sizeBytes <= 1L * 1024 * 1024 -> 32
        sizeBytes <= 10L * 1024 * 1024 -> 30
        sizeBytes <= 100L * 1024 * 1024 -> 24
        sizeBytes <= 500L * 1024 * 1024 -> 18
        else -> 16
    }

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
