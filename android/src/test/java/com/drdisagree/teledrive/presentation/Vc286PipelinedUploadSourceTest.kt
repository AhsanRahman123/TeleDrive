package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc286 wiring guards: official-parity pipelined upload.
 * Official Telegram Android holds 16 parts of 512 KiB in
 * flight over 4 connections, refilled on ack; vc285 held
 * exactly 1 unacked part per lane (grammers invoke awaited
 * the ack), all lanes on one endpoint, lanes_used reported
 * the requested count, and the FAST marker was emitted
 * before any socket existed.
 */
class Vc286PipelinedUploadSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val lib get() = source("native/fastupload/src/lib.rs")
    private val vendor get() = source(
        "native/vendor/grammers-mtsender/src/sender.rs"
    )
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/FastUploadManager.kt"
    )
    private val client get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "telegram/TdLibTelegramClient.kt"
    )
    private val proof get() = source(
        "shared/src/commonMain/kotlin/com/drdisagree/teledrive/" +
            "core/transfer/FastUploadProof.kt"
    )

    @Test
    fun windowIsFourPerConnectionPipelined() {
        assertTrue(lib.contains("WINDOW_PER_CONNECTION: usize = 4"))
        assertTrue(vendor.contains("pub fn enqueue"))
        assertTrue(lib.contains("enqueue_part(&mut sender"))
        assertTrue(lib.contains("sender.step()"))
        // The ack-bound serial invoke of parts is gone.
        assertFalse(lib.contains("sender\n                                .invoke(&tl::functions::InvokeWithoutUpdates"))
    }

    @Test
    fun endpointSpreadAndActualLanes() {
        assertTrue(lib.contains("endpoints[(lane + attempt) % endpoints.len()]"))
        assertTrue(lib.contains("lanes_used: lanes_acked"))
        assertFalse(lib.contains("lanes_used: lanes,"))
        assertTrue(lib.contains("format_lane_stats"))
        assertTrue(lib.contains("ack_latency_ms"))
        assertTrue(lib.contains("stats.reconnects += 1"))
    }

    @Test
    fun floodRequeuesDelayedPart() {
        assertTrue(lib.contains("delayed.push(part)"))
        assertTrue(lib.contains("retry_at"))
    }

    @Test
    fun markerOnlyAfterSocketsLive() {
        assertTrue(lib.contains("sink.on_lanes_live(\n            live_lanes.len(),"))
        assertTrue(manager.contains("override fun onLanesLive"))
        assertTrue(manager.contains("routeFastLive"))
        // No FAST marker before the flow/sockets in the client.
        assertFalse(client.contains("routeFast(result.lanes)"))
        assertTrue(proof.contains("fun routeFastLive"))
        assertTrue(proof.contains("in flight"))
    }

    @Test
    fun guardianD1ExhaustedRegardlessOfRx() {
        // The part whose RPC error killed the transport has
        // rx == None when the sweep runs; exhaustion must be
        // checked for every in-flight part regardless of rx,
        // or it reconnect-loops past MAX_PART_ATTEMPTS.
        assertTrue(lib.contains("fn sweep_transport_dead"))
        assertTrue(
            lib.contains("sweep_transport_dead(\n                inflight.iter_mut()")
        )
        assertTrue(lib.contains("guardian_d1_exhausted_regardless_of_rx"))
        assertFalse(
            lib.contains(
                "if part.rx.is_some() {\n" +
                    "                    part.attempts += 1;"
            )
        )
    }

    @Test
    fun guardianD2LanesCappedByRemainingQueue() {
        // Lanes cap by parts remaining (resume-aware), not
        // total parts; marker in-flight caps the same way.
        assertTrue(
            lib.contains("pacing(requested_lanes, request.premium, remaining_parts)")
        )
        assertFalse(lib.contains(".min(total_parts.max(1))"))
        assertTrue(
            lib.contains(
                "in_flight.min(live_lanes.len() * window_per_connection)"
            )
        )
        assertTrue(lib.contains("guardian_d2_lanes_capped_by_remaining_queue"))
        assertTrue(manager.contains("inFlightCap"))
        assertTrue(proof.contains("inFlightCap"))
        assertFalse(manager.contains("lanesAlive * windowPerConnection"))
    }

    @Test
    fun versionIsVc287() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 292"))
        assertTrue(gradle.contains("1.5.0-vc292"))
    }
}
