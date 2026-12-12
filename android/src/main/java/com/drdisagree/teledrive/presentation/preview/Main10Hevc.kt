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
 *
 * vc191 S14 supersedes the vc189 ordering/watchdog design above: selection
 * is now profile-aware and decided before prepare() (local probe) or at
 * track selection (streamed) — see [decideHevcRoute] — the watchdog remains
 * only as a safety net for a decoder that advertises Main 10 yet renders
 * no frame, and all player diagnostics go through SafeLog under
 * [PlayerPlaybackLog.TAG]. Full diagnosis: D-hevc.md in the vc191 round dir.
 */

/** Media3 C.ColorTransfer values mirrored as ints to stay dependency-free here. */
const val COLOR_TRANSFER_ST2084 = 6 // C.COLOR_TRANSFER_ST2084 (PQ)
const val COLOR_TRANSFER_HLG = 7 // C.COLOR_TRANSFER_HLG

/**
 * True when [codecs] is an HEVC RFC 6381 string with profile_idc 2 (Main 10),
 * e.g. "hvc1.2.4.L120…" / "hev1.2.…", or when the mime is HEVC and the
 * colour transfer is a 10-bit HDR transfer (PQ/HLG).
 */
fun isMain10Hevc(
    codecs: String?,
    mimeType: String? = null,
    colorTransfer: Int? = null,
    profileIsMain10: Boolean = false
): Boolean {
    val c = codecs?.trim()?.lowercase().orEmpty()
    if (c.startsWith("hvc1.") || c.startsWith("hev1.")) {
        val parts = c.split('.')
        // parts[1] is profile_idc: 1 = Main, 2 = Main 10.
        if (parts.getOrNull(1)?.toIntOrNull() == 2) return true
    }
    val isHevc = mimeType?.lowercase()?.contains("hevc") == true ||
        mimeType?.lowercase() == "video/dolby-vision" ||
        c.startsWith("hvc1") || c.startsWith("hev1")
    if (!isHevc) return false
    // vc191 S14: a platform-reported Main 10 profile (e.g. a MediaExtractor
    // probe of a local file) is a direct 10-bit signal — vc189 missed SDR
    // Main 10 whenever the codecs string was absent, because its only other
    // branch required an HDR transfer and SDR Dexter rips have none.
    if (profileIsMain10) return true
    if (colorTransfer == COLOR_TRANSFER_ST2084 || colorTransfer == COLOR_TRANSFER_HLG) {
        return true
    }
    return false
}

/**
 * Minimal decoder descriptor for pure ordering/selection.
 * [supportsMain10] is the VERIFIED capability (the decoder's advertised
 * profile levels include an HEVC Main 10 profile) — vc189 carried only
 * name + software flag and therefore ordered blind.
 */
data class DecoderCandidate(
    val name: String,
    val isSoftware: Boolean,
    val supportsMain10: Boolean = false
)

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

// ---------------------------------------------------------------------------
// vc191 S14: profile-aware HEVC route decision (pure, host-tested).
//
// The decision is computed from the device's decoder inventory BEFORE
// prepare() when the format is already known (local-file probe) and
// immediately at track selection for streamed media — never first after a
// failure. Rules for a Main 10 stream:
//   1. a hardware decoder that VERIFIES Main 10 wins (full speed);
//   2. otherwise a software decoder that VERIFIES Main 10 (the only way to
//      get picture on 8-bit-only hardware, e.g. itel S23 / Unisoc T606);
//   3. otherwise NO_MAIN10_DECODER — the honest error path, logged, instead
//      of a silent black screen.
// [forceSoftware] is the watchdog's second chance: a hardware decoder that
// advertised Main 10 but rendered no frame is not trusted again.
// ---------------------------------------------------------------------------

enum class HevcPlaybackRoute {
    DEFAULT, HARDWARE_MAIN10, SOFTWARE_MAIN10,

    /** vc235 item 3: no platform decoder verifies Main 10, but the bundled
     * NextLib FFmpeg extension renderer does — it must get its chance
     * before any honest-error surface. */
    SOFTWARE_EXTENSION_MAIN10,
    NO_MAIN10_DECODER
}

fun decideHevcRoute(
    isMain10: Boolean,
    candidates: List<DecoderCandidate>,
    forceSoftware: Boolean = false,
    softwareExtensionAvailable: Boolean = false
): HevcPlaybackRoute {
    if (!isMain10) return HevcPlaybackRoute.DEFAULT
    val softwareMain10 = candidates.firstOrNull { it.isSoftware && it.supportsMain10 }
    if (!forceSoftware) {
        if (candidates.any { !it.isSoftware && it.supportsMain10 }) {
            return HevcPlaybackRoute.HARDWARE_MAIN10
        }
    }
    if (softwareMain10 != null) return HevcPlaybackRoute.SOFTWARE_MAIN10
    // vc235 item 3: the bundled NextLib FFmpeg renderer is a real Main-10
    // decoder even though it never appears in the MediaCodec inventory.
    // It outranks the honest error in every case, forced or not.
    if (softwareExtensionAvailable) return HevcPlaybackRoute.SOFTWARE_EXTENSION_MAIN10
    return HevcPlaybackRoute.NO_MAIN10_DECODER
}

/**
 * vc235 item 3 runtime recovery (NextLib does not recover by itself): a
 * decoder-class failure, or a first frame that never arrives, rebuilds
 * ONCE with the extension renderer preferred, position preserved by the
 * caller. A second failure is the honest error — never a rebuild loop.
 */
enum class DecoderRecoveryAction { REBUILD_PREFER_EXTENSION, SHOW_CODEC_ERROR }

fun decoderRecoveryAction(alreadyRecovered: Boolean): DecoderRecoveryAction =
    if (alreadyRecovered) DecoderRecoveryAction.SHOW_CODEC_ERROR
    else DecoderRecoveryAction.REBUILD_PREFER_EXTENSION

/** The one decoder a non-DEFAULT [route] selects, or null for DEFAULT/NO_*. */
fun selectedDecoderForRoute(
    route: HevcPlaybackRoute,
    candidates: List<DecoderCandidate>
): DecoderCandidate? = when (route) {
    HevcPlaybackRoute.HARDWARE_MAIN10 ->
        candidates.firstOrNull { !it.isSoftware && it.supportsMain10 }
    HevcPlaybackRoute.SOFTWARE_MAIN10 ->
        candidates.firstOrNull { it.isSoftware && it.supportsMain10 }
    else -> null
}

/**
 * Ordering fed to the MediaCodecSelector for a Main-10 route: the selected
 * decoder first, then the other VERIFIED Main-10 decoders (ExoPlayer's own
 * fallback stays possible among decoders that can actually decode the
 * format). Non-Main-10 decoders are dropped for this content: the renderer
 * would skip them on format support anyway, and keeping them only invites
 * a repeat of the stage-1 black frame. DEFAULT returns the list unchanged.
 */
fun orderDecodersForRoute(
    candidates: List<DecoderCandidate>,
    route: HevcPlaybackRoute
): List<DecoderCandidate> {
    if (route == HevcPlaybackRoute.DEFAULT || route == HevcPlaybackRoute.NO_MAIN10_DECODER) {
        return candidates
    }
    val selected = selectedDecoderForRoute(route, candidates) ?: return candidates
    val otherMain10 = candidates.filter { it.supportsMain10 && it.name != selected.name }
    return listOf(selected) + otherMain10
}

// ---------------------------------------------------------------------------
// vc191 S14: PlayerPlayback log lines (pure formatting, host-tested).
// MediaPlayer writes these through SafeLog (tag [PlayerPlaybackLog.TAG]) at
// W/E level so they reach the exported app log in release builds — vc189
// wrote player diagnostics to logcat only, so his exports had zero lines.
// ---------------------------------------------------------------------------

object PlayerPlaybackLog {
    const val TAG = "PlayerPlayback"

    fun inventoryLine(candidates: List<DecoderCandidate>): String =
        candidates.joinToString(prefix = "hevcDecoders=[", postfix = "]") { c ->
            "${c.name}(${if (c.isSoftware) "software" else "hardware"}" +
                ",main10=${if (c.supportsMain10) "yes" else "no"})"
        }

    fun attemptLine(sourceKind: String, route: HevcPlaybackRoute, candidates: List<DecoderCandidate>): String =
        "attempt source=$sourceKind route=$route ${inventoryLine(candidates)}"

    fun trackLine(
        codecs: String?,
        mimeType: String?,
        colorTransfer: Int?,
        width: Int,
        height: Int,
        isMain10: Boolean
    ): String =
        "track format mime=${mimeType ?: "?"} codecs=${codecs ?: "?"} " +
            "profile=${profileLabel(codecs, isMain10)} transfer=${colorTransfer ?: -1} " +
            "bitDepth=${if (isMain10) 10 else 8} size=${width}x$height main10=$isMain10"

    fun profileLabel(codecs: String?, isMain10: Boolean): String {
        val c = codecs?.trim()?.lowercase().orEmpty()
        if (c.startsWith("hvc1.") || c.startsWith("hev1.")) {
            return when (c.split('.').getOrNull(1)?.toIntOrNull()) {
                1 -> "Main"
                2 -> "Main10"
                else -> "hevc-unknown"
            }
        }
        return if (isMain10) "Main10(inferred)" else "unknown"
    }

    fun decoderLine(decoderName: String, candidate: DecoderCandidate?): String =
        "decoder initialized name=$decoderName " +
            "kind=${when {
                candidate == null -> "unknown"
                candidate.isSoftware -> "software"
                else -> "hardware"
            }} main10Capable=${candidate?.supportsMain10 ?: false}"

    fun errorLine(errorCode: Int, errorName: String, throwable: Throwable): String {
        val chain = generateSequence<Throwable>(throwable) { it.cause }
            .take(6)
            .joinToString(" -> ") { "${it.javaClass.simpleName}: ${it.message ?: "no details"}" }
        return "playback failed code=$errorCode ($errorName) chain=$chain"
    }
}
