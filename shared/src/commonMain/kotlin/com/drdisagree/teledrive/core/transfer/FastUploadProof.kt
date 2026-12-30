package com.drdisagree.teledrive.core.transfer

/**
 * vc283 fast-upload proof: pure decision logic shared by the Android
 * manager and its tests. The native engine (grammers, second login,
 * media-only lanes) lives Android-side; everything that decides
 * whether it may run, whether a resume blob still names the same
 * file, and whether the proof passed or must be killed lives here
 * so it is testable without a phone or an account.
 */
object FastUploadProof {

    /** Honest Devices-list name declared in initConnection. */
    const val DEVICE_MODEL: String = "Pranto Drive Upload"

    val LANE_CHOICES: List<Int> = listOf(1, 2, 4, 8)

    fun sanitizeLanes(lanes: Int): Int =
        if (lanes in LANE_CHOICES) lanes else 4

    /**
     * Why fast upload must not run right now, or null when it may.
     * Every non-null reason is a hard disable: the upload falls back
     * to the untouched TDLib path, never a silent bypass.
     */
    enum class BlockReason {
        DISABLED,
        PROXY_ON,
        NO_SESSION,
        ACCOUNT_MISMATCH,
        NATIVE_MISSING
    }

    fun blockReason(
        enabled: Boolean,
        proxyEnabled: Boolean,
        hasSession: Boolean,
        boundUserId: Long?,
        currentUserId: Long?,
        nativeAvailable: Boolean
    ): BlockReason? = when {
        !enabled -> BlockReason.DISABLED
        // The native lanes do not honour the app proxy; running
        // them would silently bypass it. Hard-disable instead.
        proxyEnabled -> BlockReason.PROXY_ON
        !nativeAvailable -> BlockReason.NATIVE_MISSING
        !hasSession -> BlockReason.NO_SESSION
        // Account binding: a session created for one account must
        // never upload as another. Switch kills the raw session.
        boundUserId == null || currentUserId == null ||
            boundUserId != currentUserId -> BlockReason.ACCOUNT_MISMATCH
        else -> null
    }

    /**
     * Resume identity: a persisted part bitmap is only reused when
     * it still names the same file going to the same chat with the
     * same persisted random_id. Any drift discards the resume and
     * starts a fresh file_id (parts on the server simply expire).
     */
    data class ResumeIdentity(
        val sizeBytes: Long,
        val mtimeMs: Long,
        val fileName: String,
        val chatId: Long,
        val randomId: Long
    )

    fun resumeMatches(
        stored: ResumeIdentity?,
        current: ResumeIdentity
    ): Boolean = stored != null && stored == current &&
        stored.randomId != 0L

    // ---------------------------------------------------------------
    // Sustained ABAB test protocol + kill bars (Watcher2 gate rows).
    //
    // Same file, same account, same network, alternating order so a
    // warming network cannot fake a win: raw-1, raw-8, raw-8, raw-1
    // (and the same shape for TDLib baseline runs). File must be
    // large enough for a sustained rate, not a burst: at least
    // 256 MiB, and each run's rate is acked bytes over wall time.
    // ---------------------------------------------------------------

    const val MIN_PROOF_FILE_BYTES: Long = 256L * 1024 * 1024

    /** 8-lane median below this is a kill, whatever 1-lane did. */
    const val KILL_FLOOR_BYTES_PER_SECOND: Long = 4L * 1024 * 1024

    /** 8 lanes must at least double the 1-lane median. */
    const val KILL_RATIO: Double = 2.0

    enum class ProofVerdict { PASS, KILL, INCONCLUSIVE }

    fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2
        }
    }

    /**
     * [rawOneLaneBps] and [rawEightLaneBps] are per-run sustained
     * rates from the ABAB protocol. Safety failures (revoked
     * session, account mismatch, proxy bypass, duplicate message,
     * TDLib fallback broken) kill immediately regardless of speed:
     * pass them in [safetyFailure].
     */
    fun verdict(
        fileBytes: Long,
        rawOneLaneBps: List<Long>,
        rawEightLaneBps: List<Long>,
        safetyFailure: Boolean = false
    ): ProofVerdict {
        if (safetyFailure) return ProofVerdict.KILL
        if (fileBytes < MIN_PROOF_FILE_BYTES) {
            return ProofVerdict.INCONCLUSIVE
        }
        if (rawOneLaneBps.size < 2 || rawEightLaneBps.size < 2) {
            return ProofVerdict.INCONCLUSIVE
        }
        val one = median(rawOneLaneBps) ?: return ProofVerdict.INCONCLUSIVE
        val eight = median(rawEightLaneBps) ?: return ProofVerdict.INCONCLUSIVE
        if (eight < KILL_FLOOR_BYTES_PER_SECOND) return ProofVerdict.KILL
        if (one > 0 && eight < one * KILL_RATIO) return ProofVerdict.KILL
        return ProofVerdict.PASS
    }
}
