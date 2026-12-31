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
        // Current account unknown (transient GetMe failure):
        // fall back this time, NEVER wipe the session (HIGH3).
        ACCOUNT_UNKNOWN,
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
        // Account switch kills the raw session IMMEDIATELY, even
        // when the toggle is off or a proxy is on: a session bound
        // to another account must not sit on disk waiting.
        hasSession && boundUserId != null && currentUserId != null &&
            boundUserId != currentUserId -> BlockReason.ACCOUNT_MISMATCH
        !enabled -> BlockReason.DISABLED
        // The native lanes do not honour the app proxy; running
        // them would silently bypass it. Hard-disable instead.
        proxyEnabled -> BlockReason.PROXY_ON
        !nativeAvailable -> BlockReason.NATIVE_MISSING
        !hasSession -> BlockReason.NO_SESSION
        // Corrupt binding: route through ensureEnabled, which
        // wipes and re-enables fresh (HIGH2), never stuck.
        boundUserId == null -> BlockReason.NO_SESSION
        // Transient unknown account is not a mismatch.
        currentUserId == null -> BlockReason.ACCOUNT_UNKNOWN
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
    ): Boolean = stored != null &&
        // mtimeMs deliberately excluded: encrypted/split staging
        // files are recreated per attempt, so their mtime drifts
        // while the content (named by size+name+chat+caption-keyed
        // resume slot) is identical. Size/name/chat/random_id
        // still pin the identity.
        stored.sizeBytes == current.sizeBytes &&
        stored.fileName == current.fileName &&
        stored.chatId == current.chatId &&
        stored.randomId == current.randomId &&
        stored.randomId != 0L

    /**
     * Identity for this attempt. The stored random_id is reused
     * ONLY when the stored resume still names this exact file;
     * on any mismatch a FRESH random_id is minted (reusing the
     * old one for a different send risks Telegram deduping the
     * new message against the old random_id).
     */
    fun chooseIdentity(
        stored: ResumeIdentity?,
        sizeBytes: Long,
        mtimeMs: Long,
        fileName: String,
        chatId: Long,
        freshRandomId: Long
    ): ResumeIdentity {
        val candidate = ResumeIdentity(
            sizeBytes = sizeBytes,
            mtimeMs = mtimeMs,
            fileName = fileName,
            chatId = chatId,
            randomId = stored?.randomId ?: freshRandomId
        )
        return if (resumeMatches(stored, candidate)) {
            candidate
        } else {
            candidate.copy(randomId = freshRandomId)
        }
    }

    // ---------------------------------------------------------------
    // Reconcile + DONE outcome (guardian defects 1-2).
    // ---------------------------------------------------------------

    /** TDLib message ids are the raw MTProto id shifted by 20. */
    fun tdlibMessageId(rawMessageId: Long): Long = rawMessageId shl 20

    /** A reconciled document must be exactly the landed message. */
    fun reconcileMatches(
        documentChatId: Long,
        documentMessageId: Long,
        documentSizeBytes: Long,
        chatId: Long,
        rawMessageId: Long,
        sizeBytes: Long
    ): Boolean = documentChatId == chatId &&
        documentMessageId == tdlibMessageId(rawMessageId) &&
        documentSizeBytes == sizeBytes

    data class DoneOutcome(
        val rawMessageId: Long,
        val dcId: Int,
        val mediaEndpoint: String,
        val ackedBytes: Long,
        val elapsedMs: Long,
        val lanes: Int,
        val floodWaits: Int
    )

    /**
     * DONE fields are '|'-separated: the media endpoint is
     * "ip:port", so ':' splitting shifted every later field.
     */
    fun parseDone(outcome: String): DoneOutcome? {
        if (!outcome.startsWith("DONE|")) return null
        val f = outcome.removePrefix("DONE|").split("|")
        if (f.size != 7) return null
        return DoneOutcome(
            rawMessageId = f[0].toLongOrNull() ?: return null,
            dcId = f[1].toIntOrNull() ?: return null,
            mediaEndpoint = f[2].takeIf { it.isNotEmpty() }
                ?: return null,
            ackedBytes = f[3].toLongOrNull() ?: return null,
            elapsedMs = f[4].toLongOrNull() ?: return null,
            lanes = f[5].toIntOrNull() ?: return null,
            floodWaits = f[6].toIntOrNull() ?: return null
        )
    }

    /** QR SUCCESS must name exactly the current account. */
    fun qrSuccessMatches(successUserId: Long?, currentUserId: Long): Boolean =
        successUserId != null && successUserId != 0L &&
            successUserId == currentUserId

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

    // ---------------------------------------------------------------
    // Split parts never enter the fast lane (HIGH4): vc282 split
    // pieces (32 MiB) would serialize on the one-upload mutex and
    // contaminate the ABAB proof. Whole files route here instead
    // (executor skips splitting while fast upload is enabled);
    // already-split files keep the TDLib part path.
    // ---------------------------------------------------------------

    /**
     * True when this upload is one piece of a split file, named
     * by its manifest caption: plain "td1:" JSON carries
     * "pc":<partCount> (>1 only for parts; whole-file manifests
     * omit it), encrypted "tde1:" parts carry the ".NNN" part
     * name. A whole file merely named *.001 with no manifest
     * caption is not a split part.
     */
    fun isSplitPart(caption: String, fileName: String): Boolean {
        if (caption.startsWith("td1:")) {
            val pc = Regex("\"pc\":([0-9]+)").find(caption)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            return pc != null && pc > 1
        }
        if (caption.startsWith("tde1:")) {
            return Regex("\\.\\d{3}$").containsMatchIn(fileName)
        }
        return false
    }
}
