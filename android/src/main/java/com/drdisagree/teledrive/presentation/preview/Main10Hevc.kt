package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Note 3 — pure Main-10 HEVC detection + decoder ordering + first-frame
 * watchdog state machine (no Android deps, host-testable).
 *
 * The shipped APK has NO software video renderer (CI FFmpeg is audio-only;
 * Media3 decoder_ffmpeg has no video renderer), so all video decode goes
 * through hardware-first MediaCodec. A hardware decoder that accepts
 * Main 10 but outputs black never throws, so error-driven fallback never
 * fires. The watchdog converts that silent black into the existing
 * failedDecoders retry, once, with a software-preferring selector.
 *
 * Performance honesty: AOSP software HEVC at 720p Main 10 on a Unisoc
 * T606 is borderline-viable (possible judder on high-bitrate/60fps);
 * this is NOT a promise for 1080p/4K Main 10 — those should reach the
 * codec-unsupported surface with the Download action.
 */

/** Media3 C.ColorTransfer values mirrored as ints to stay dependency-free here. */
const val COLOR_TRANSFER_ST2084 = 6 // C.COLOR_TRANSFER_ST2084 (PQ)
const val COLOR_TRANSFER_HLG = 7 // C.COLOR_TRANSFER_HLG

/**
 * True when [codecs] is an HEVC RFC 6381 string with profile_idc 2 (Main 10),
 * e.g. "hvc1.2.4.L120…" / "hev1.2.…", or when the mime is HEVC and the
 * colour transfer is a 10-bit HDR transfer (PQ/HLG).
 */
fun isMain10Hevc(codecs: String?, mimeType: String? = null, colorTransfer: Int? = null): Boolean {
    val c = codecs?.trim()?.lowercase().orEmpty()
    if (c.startsWith("hvc1.") || c.startsWith("hev1.")) {
        val parts = c.split('.')
        // parts[1] is profile_idc: 1 = Main, 2 = Main 10.
        if (parts.getOrNull(1)?.toIntOrNull() == 2) return true
    }
    val isHevc = mimeType?.lowercase()?.contains("hevc") == true ||
        c.startsWith("hvc1") || c.startsWith("hev1")
    if (isHevc && (colorTransfer == COLOR_TRANSFER_ST2084 || colorTransfer == COLOR_TRANSFER_HLG)) {
        return true
    }
    return false
}

/** Minimal decoder descriptor for pure ordering (name + software flag). */
data class DecoderCandidate(val name: String, val isSoftware: Boolean)

/** Name heuristic for API < 29 where isSoftwareOnly is unavailable. */
fun isSoftwareDecoderName(name: String): Boolean =
    name.startsWith("c2.android.") || name.startsWith("OMX.google.", ignoreCase = true)

/**
 * Software-first ordering for the stage-2 rebuild: software decoders first,
 * relative order otherwise preserved. Applied ONLY to video/hevc lists by
 * the caller; other mime lists must be passed through unchanged there.
 */
fun orderDecodersForMain10(infos: List<DecoderCandidate>): List<DecoderCandidate> =
    infos.filter { it.isSoftware } + infos.filterNot { it.isSoftware }

/** Pure first-frame watchdog: armed per stage, trips at most once per stage. */
enum class WatchdogAction { NONE, REBUILD_SOFTWARE, SHOW_CODEC_ERROR }

class FirstFrameWatchdog {
    /** 0 = stage 1 (hardware), 1 = stage 2 (software), 2 = exhausted. */
    var stage: Int = 0
        private set
    var firstFrameRendered: Boolean = false
        private set

    fun onFirstFrame() {
        firstFrameRendered = true
    }

    /** Called when the 8s window elapses. User-paused playback must not call this. */
    fun onTimeout(): WatchdogAction {
        if (firstFrameRendered) return WatchdogAction.NONE
        return when (stage) {
            0 -> { stage = 1; WatchdogAction.REBUILD_SOFTWARE }
            else -> { stage = 2; WatchdogAction.SHOW_CODEC_ERROR }
        }
    }
}

const val FIRST_FRAME_WATCHDOG_MS = 8_000L
