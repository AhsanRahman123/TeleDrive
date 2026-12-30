package com.drdisagree.teledrive.core.transfer

/**
 * vc278 (Note 83): upload evidence, not upload blame.
 *
 * vc277 showed "Telegram is limiting this account's upload
 * speed... Telegram Premium lifts it" while Pranto's status
 * bar showed real 6.2/6.0 MB/s bursts with zero between and
 * a 1.2 MB/s average. The banner's only trigger was a real
 * TDLib updateSpeedLimitNotification, but the wording
 * claimed more than that signal proves (that every pause is
 * Telegram's, that Premium lifts it, that the app is not
 * involved) and showed no timestamp, count, or magnitude,
 * so he could not check it. The gap/sample diagnostics that
 * could have settled it were SafeLog.d, which the exported
 * log only contains when debug logging was already on.
 *
 * This recorder is the evidence chain the log reads:
 * every speed-limit signal with its time and the read-only
 * premium_*_speedup option value, every no-movement gap
 * over [GAP_MS] between byte increases (histogram, longest,
 * total), the peak interval rate beside the average (burst
 * vs sustained, in numbers), and network-type declarations
 * (each one reopens every TDLib connection). The banner
 * text below states only what those records prove; with no
 * signal recorded there is no Telegram blame to show.
 *
 * TDLib exposes no part size, DC, session, or connection
 * count to the app, and no writable speed/connection option
 * exists (premium_upload_speedup is read-only), so those
 * fields are recorded as unavailable, never invented.
 */
class UploadEvidenceRecorder {

    data class Gap(
        val gapMs: Long,
        val endedAtMs: Long,
        /** Age of the newest upload signal at gap end, or null if none ever. */
        val lastUploadSignalAgeMs: Long?,
        val networkDeclarations: Int,
        /** vc281: true while the stall is still ongoing. */
        val ongoing: Boolean = false,
        /** vc281: upload signals since this transfer last moved. */
        val uploadSignalsSinceIncrease: Int = 0
    )

    data class Snapshot(
        val uploadSignals: Int,
        val downloadSignals: Int,
        val lastUploadSignalAtMs: Long?,
        val lastDownloadSignalAtMs: Long?,
        val premiumUploadSpeedup: Long?,
        val premiumDownloadSpeedup: Long?,
        val gaps: Int,
        val gapHistogram: Map<String, Int>,
        val longestGapMs: Long,
        val totalGapMs: Long,
        val peakBytesPerSecond: Long,
        val averageBytesPerSecond: Long,
        val progressEvents: Long,
        val networkDeclarations: Int,
        val lastNetworkDeclarationAtMs: Long?,
        // vc283: per-transfer attribution. The old snapshot mixed
        // every live transfer into one aggregate, so a split upload
        // finishing beside a small one credited/blamed both.
        val partsDone: Int = 0,
        val partsTotal: Int = 0,
        val lastPartIndex: Int = -1,
        val movedBytes: Long = 0L,
        val spanMs: Long = 0L
    ) {
        /** One exportable log line; every field is measured or explicitly unknown. */
        fun summaryLine(nowMs: Long): String {
            fun age(atMs: Long?): String =
                atMs?.let { (nowMs - it).coerceAtLeast(0L).toString() }
                    ?: "never"
            val hist = GAP_BUCKETS.joinToString(",") { bucket ->
                "$bucket=${gapHistogram[bucket] ?: 0}"
            }
            return "UPLOAD_EVIDENCE" +
                " uploadSignals=$uploadSignals" +
                " lastUploadSignalAgeMs=${age(lastUploadSignalAtMs)}" +
                " downloadSignals=$downloadSignals" +
                " lastDownloadSignalAgeMs=${age(lastDownloadSignalAtMs)}" +
                " premiumUploadSpeedup=${premiumUploadSpeedup ?: "unknown"}" +
                " premiumDownloadSpeedup=${premiumDownloadSpeedup ?: "unknown"}" +
                " gapsOver${GAP_MS}ms=$gaps" +
                " gapHistogram[$hist]" +
                " longestGapMs=$longestGapMs" +
                " totalGapMs=$totalGapMs" +
                " peakBytesPerSecond=$peakBytesPerSecond" +
                " averageBytesPerSecond=$averageBytesPerSecond" +
                " progressEvents=$progressEvents" +
                " networkDeclarations=$networkDeclarations" +
                " lastNetworkDeclarationAgeMs=${age(lastNetworkDeclarationAtMs)}" +
                " partsDone=$partsDone" +
                " partsTotal=$partsTotal" +
                " lastPartIndex=$lastPartIndex" +
                " movedBytes=$movedBytes" +
                " spanMs=$spanMs" +
                " partSizeDcSessions=not-exposed-by-tdlib"
        }
    }

    private class Track {
        var lastBytes: Long = -1L
        var lastIncreaseAtMs: Long = 0L
        var firstBytes: Long = -1L
        var firstAtMs: Long = 0L
        var signalsAtLastIncrease: Int = 0
        var ongoingReported: Boolean = false
        // Seeded by begin() before any progress event:
        // the first byte increase sets the baseline
        // instead of recording preparation/sealing time
        // as a completed gap (an ongoing gap already
        // reported still closes normally).
        var seededOnly: Boolean = false
        // vc283 per-transfer counters (mirror of the globals,
        // attributed to this key only).
        var gaps: Int = 0
        var gapHistogram: MutableMap<String, Int> = mutableMapOf()
        var longestGapMs: Long = 0L
        var totalGapMs: Long = 0L
        var peakBytesPerSecond: Long = 0L
        var progressEvents: Long = 0L
        var partsDone: Int = 0
        var partsTotal: Int = 0
        var lastPartIndex: Int = -1
        var lastPartAtMs: Long = 0L
    }

    private var uploadSignals = 0
    private var downloadSignals = 0
    private var lastUploadSignalAtMs: Long? = null
    private var lastDownloadSignalAtMs: Long? = null
    private var premiumUploadSpeedup: Long? = null
    private var premiumDownloadSpeedup: Long? = null
    private var gaps = 0
    private val gapHistogram = mutableMapOf<String, Int>()
    private var longestGapMs = 0L
    private var totalGapMs = 0L
    private var peakBytesPerSecond = 0L
    private var progressEvents = 0L
    private var networkDeclarations = 0
    private var lastNetworkDeclarationAtMs: Long? = null
    private val tracks = mutableMapOf<String, Track>()

    /** Returns the running count for that direction (1 = first signal this session). */
    @Synchronized
    fun recordSignal(isUpload: Boolean, atMs: Long): Int =
        if (isUpload) {
            uploadSignals++
            lastUploadSignalAtMs = atMs
            uploadSignals
        } else {
            downloadSignals++
            lastDownloadSignalAtMs = atMs
            downloadSignals
        }

    @Synchronized
    fun recordSpeedup(isUpload: Boolean, speedup: Long?) {
        if (speedup == null) return
        if (isUpload) premiumUploadSpeedup = speedup
        else premiumDownloadSpeedup = speedup
    }

    @Synchronized
    fun recordNetworkDeclaration(atMs: Long) {
        networkDeclarations++
        lastNetworkDeclarationAtMs = atMs
    }

    /**
     * One progress observation for [key] (a transfer id).
     * Returns the [Gap] when bytes resume after more than
     * [GAP_MS] without an increase; same-byte repeats never
     * reset the gap clock, so a frozen counter cannot hide
     * its own stall. vc281: a same-byte repeat past the
     * threshold also returns the gap ONCE while it is
     * still ongoing (with the upload signals recorded
     * since this transfer last moved), so a stall that
     * never resumes still leaves evidence in the log.
     */
    @Synchronized
    fun recordProgress(
        key: String,
        transferredBytes: Long,
        nowMs: Long
    ): Gap? {
        progressEvents++
        val track = tracks.getOrPut(key) { Track() }
        track.progressEvents++
        if (track.firstBytes < 0L) {
            track.firstBytes = transferredBytes
            track.firstAtMs = nowMs
            track.lastBytes = transferredBytes
            track.lastIncreaseAtMs = nowMs
            track.signalsAtLastIncrease = uploadSignals
            return null
        }
        if (transferredBytes <= track.lastBytes) {
            val stalledMs = nowMs - track.lastIncreaseAtMs
            if (stalledMs > GAP_MS && !track.ongoingReported) {
                track.ongoingReported = true
                return Gap(
                    gapMs = stalledMs,
                    endedAtMs = nowMs,
                    lastUploadSignalAgeMs = lastUploadSignalAtMs
                        ?.let { (nowMs - it).coerceAtLeast(0L) },
                    networkDeclarations = networkDeclarations,
                    ongoing = true,
                    uploadSignalsSinceIncrease =
                        uploadSignals - track.signalsAtLastIncrease
                )
            }
            return null
        }
        if (track.seededOnly && !track.ongoingReported) {
            track.seededOnly = false
            track.lastBytes = transferredBytes
            track.lastIncreaseAtMs = nowMs
            track.signalsAtLastIncrease = uploadSignals
            return null
        }
        track.seededOnly = false
        val deltaBytes = transferredBytes - track.lastBytes
        val deltaMs = nowMs - track.lastIncreaseAtMs
        var gap: Gap? = null
        if (deltaMs > GAP_MS) {
            gaps++
            totalGapMs += deltaMs
            if (deltaMs > longestGapMs) longestGapMs = deltaMs
            val bucket = bucketOf(deltaMs)
            gapHistogram[bucket] = (gapHistogram[bucket] ?: 0) + 1
            track.gaps++
            track.totalGapMs += deltaMs
            if (deltaMs > track.longestGapMs) {
                track.longestGapMs = deltaMs
            }
            track.gapHistogram[bucket] =
                (track.gapHistogram[bucket] ?: 0) + 1
            gap = Gap(
                gapMs = deltaMs,
                endedAtMs = nowMs,
                lastUploadSignalAgeMs = lastUploadSignalAtMs
                    ?.let { (nowMs - it).coerceAtLeast(0L) },
                networkDeclarations = networkDeclarations,
                ongoing = false,
                uploadSignalsSinceIncrease =
                    uploadSignals - track.signalsAtLastIncrease
            )
        } else if (deltaMs in PEAK_MIN_MS..GAP_MS) {
            val rate = deltaBytes * 1_000L / deltaMs
            if (rate > peakBytesPerSecond) peakBytesPerSecond = rate
            if (rate > track.peakBytesPerSecond) {
                track.peakBytesPerSecond = rate
            }
        }
        track.lastBytes = transferredBytes
        track.lastIncreaseAtMs = nowMs
        track.signalsAtLastIncrease = uploadSignals
        track.ongoingReported = false
        return gap
    }

    /**
     * Guardian minor: seed a track when an upload starts,
     * so a stall with ZERO progress events still has a
     * clock. [checkOngoingGap] (polled by the executor's
     * existing stall watchdog) reports it once past
     * [GAP_MS]; without this, only a same-byte repeat
     * event could surface an ongoing gap, and a transfer
     * that never emitted at all left no evidence.
     * Re-beginning an existing track keeps its clock.
     */
    @Synchronized
    fun begin(key: String, nowMs: Long) {
        val track = tracks.getOrPut(key) { Track() }
        if (track.firstBytes < 0L) {
            track.firstBytes = 0L
            track.firstAtMs = nowMs
            track.lastBytes = 0L
            track.lastIncreaseAtMs = nowMs
            track.signalsAtLastIncrease = uploadSignals
            track.seededOnly = true
        }
    }

    /** Ongoing gap for [key] right now, reported once per stall. */
    @Synchronized
    fun checkOngoingGap(key: String, nowMs: Long): Gap? {
        val track = tracks[key] ?: return null
        if (track.firstBytes < 0L || track.ongoingReported) {
            return null
        }
        val stalledMs = nowMs - track.lastIncreaseAtMs
        if (stalledMs <= GAP_MS) return null
        track.ongoingReported = true
        return Gap(
            gapMs = stalledMs,
            endedAtMs = nowMs,
            lastUploadSignalAgeMs = lastUploadSignalAtMs
                ?.let { (nowMs - it).coerceAtLeast(0L) },
            networkDeclarations = networkDeclarations,
            ongoing = true,
            uploadSignalsSinceIncrease =
                uploadSignals - track.signalsAtLastIncrease
        )
    }

    /**
     * vc283: one finished split part for [key]. Per-part evidence
     * was debug-level only, so an exported log could not show
     * which part stalled or whether parts finished at all.
     */
    @Synchronized
    fun recordPart(
        key: String,
        partIndex: Int,
        partCount: Int,
        nowMs: Long
    ) {
        val track = tracks.getOrPut(key) { Track() }
        track.partsDone++
        if (partCount > 0) track.partsTotal = partCount
        track.lastPartIndex = partIndex
        track.lastPartAtMs = nowMs
    }

    @Synchronized
    fun hasTrack(key: String): Boolean = tracks.containsKey(key)

    /** vc283: evidence for one transfer only, never the aggregate. */
    @Synchronized
    fun snapshotFor(key: String): Snapshot {
        val track = tracks[key]
        val moved = if (track != null && track.firstBytes >= 0L &&
            track.lastBytes > track.firstBytes
        ) {
            track.lastBytes - track.firstBytes
        } else {
            0L
        }
        val span = if (track != null && moved > 0L) {
            track.lastIncreaseAtMs - track.firstAtMs
        } else {
            0L
        }
        return Snapshot(
            uploadSignals = uploadSignals,
            downloadSignals = downloadSignals,
            lastUploadSignalAtMs = lastUploadSignalAtMs,
            lastDownloadSignalAtMs = lastDownloadSignalAtMs,
            premiumUploadSpeedup = premiumUploadSpeedup,
            premiumDownloadSpeedup = premiumDownloadSpeedup,
            gaps = track?.gaps ?: 0,
            gapHistogram = track?.gapHistogram?.toMap() ?: emptyMap(),
            longestGapMs = track?.longestGapMs ?: 0L,
            totalGapMs = track?.totalGapMs ?: 0L,
            peakBytesPerSecond = track?.peakBytesPerSecond ?: 0L,
            averageBytesPerSecond =
                if (span > 0L) moved * 1_000L / span else 0L,
            progressEvents = track?.progressEvents ?: 0L,
            networkDeclarations = networkDeclarations,
            lastNetworkDeclarationAtMs = lastNetworkDeclarationAtMs,
            partsDone = track?.partsDone ?: 0,
            partsTotal = track?.partsTotal ?: 0,
            lastPartIndex = track?.lastPartIndex ?: -1,
            movedBytes = moved,
            spanMs = span
        )
    }

    @Synchronized
    fun forget(key: String) {
        tracks.remove(key)
    }

    @Synchronized
    fun snapshot(): Snapshot {
        var movedBytes = 0L
        var spanMs = 0L
        for (track in tracks.values) {
            if (track.firstBytes >= 0L && track.lastBytes > track.firstBytes) {
                movedBytes += track.lastBytes - track.firstBytes
                spanMs = maxOf(spanMs, track.lastIncreaseAtMs - track.firstAtMs)
            }
        }
        return Snapshot(
            uploadSignals = uploadSignals,
            downloadSignals = downloadSignals,
            lastUploadSignalAtMs = lastUploadSignalAtMs,
            lastDownloadSignalAtMs = lastDownloadSignalAtMs,
            premiumUploadSpeedup = premiumUploadSpeedup,
            premiumDownloadSpeedup = premiumDownloadSpeedup,
            gaps = gaps,
            gapHistogram = gapHistogram.toMap(),
            longestGapMs = longestGapMs,
            totalGapMs = totalGapMs,
            peakBytesPerSecond = peakBytesPerSecond,
            averageBytesPerSecond =
                if (spanMs > 0L) movedBytes * 1_000L / spanMs else 0L,
            progressEvents = progressEvents,
            networkDeclarations = networkDeclarations,
            lastNetworkDeclarationAtMs = lastNetworkDeclarationAtMs
        )
    }

    companion object {
        /** The one recorder every client, executor, and surface reads. */
        val shared: UploadEvidenceRecorder = UploadEvidenceRecorder()

        /** No byte increase for longer than this is a recorded gap. */
        const val GAP_MS: Long = 3_000L

        private const val PEAK_MIN_MS: Long = 100L

        val GAP_BUCKETS: List<String> =
            listOf("3-5s", "5-10s", "10-20s", "20-60s", "60s+")

        fun bucketOf(gapMs: Long): String = when {
            gapMs < 5_000L -> "3-5s"
            gapMs < 10_000L -> "5-10s"
            gapMs < 20_000L -> "10-20s"
            gapMs < 60_000L -> "20-60s"
            else -> "60s+"
        }
    }
}

/**
 * Truthful waiting text when bytes are not moving. vc280:
 * the Telegram/Premium blame banner is removed entirely
 * (2026-12-30 proof: original app sustained full line
 * speed on the same account; the stall was our engine).
 * Signal records stay in the exported log as evidence;
 * the row itself only states the measured pause.
 */
fun noMovementText(noMovementMs: Long): String {
    val seconds = (noMovementMs.coerceAtLeast(0L)) / 1_000L
    return "No movement for ${seconds}s."
}
