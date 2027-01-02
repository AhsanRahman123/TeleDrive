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

    // vc292: documented sample api_id shipped in Telegram's
    // open-source code, server-limited. Class only, never log
    // the user's actual id/hash.
    const val SAMPLE_API_ID: Int = 17349
    fun apiIdIsSample(apiId: Int): Boolean = apiId == SAMPLE_API_ID

    val LANE_CHOICES: List<Int> = listOf(1, 2, 4, 8)

    fun sanitizeLanes(lanes: Int): Int =
        if (lanes in LANE_CHOICES) lanes else 4

    /**
     * vc290 official pacing: 4 upload connections free,
     * 8 Premium, 16 parts in flight total. vc289 ran the
     * user's 8-lane setting on a free account (32 in flight)
     * and hit repeated FLOOD_WAIT whole-file freezes.
     * Setting respected within the cap.
     */
    // vc293 Telegraph parity (seen in patched Telegraph
    // FileUploadOperation): 8 upload connections, 16 parts
    // in flight (window 2), 512 KiB parts, continuous on
    // Pranto's free account. vc289 tested 8x4=32, vc290-292
    // 4x4=16; 8x2=16 was never tested. Connection count is
    // a client choice; in-flight budget stays 16.
    fun cappedLanes(requested: Int, isPremium: Boolean): Int =
        sanitizeLanes(requested).coerceAtMost(8)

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
        val floodWaits: Int,
        // vc286 appended DONE fields (0/empty on old outcomes):
        // pipelined window per connection, media endpoints the
        // config offered, per-lane ack/latency/reconnect stats.
        val windowPerConnection: Int = 0,
        val endpointCount: Int = 0,
        val laneStats: String = "",
        // vc288/vc289 appended DONE field: endpoint tier, the
        // endpoint tier the lanes actually used ("" on old).
        val endpointKind: String = ""
    )

    /**
     * DONE fields are '|'-separated: the media endpoint is
     * "ip:port", so ':' splitting shifted every later field.
     */
    fun parseDone(outcome: String): DoneOutcome? {
        if (!outcome.startsWith("DONE|")) return null
        val f = outcome.removePrefix("DONE|").split("|")
        if (f.size != 7 && f.size != 10 && f.size != 11) return null
        return DoneOutcome(
            rawMessageId = f[0].toLongOrNull() ?: return null,
            dcId = f[1].toIntOrNull() ?: return null,
            mediaEndpoint = f[2].takeIf { it.isNotEmpty() }
                ?: return null,
            ackedBytes = f[3].toLongOrNull() ?: return null,
            elapsedMs = f[4].toLongOrNull() ?: return null,
            lanes = f[5].toIntOrNull() ?: return null,
            floodWaits = f[6].toIntOrNull() ?: return null,
            windowPerConnection = if (f.size >= 10) {
                f[7].toIntOrNull() ?: return null
            } else {
                0
            },
            endpointCount = if (f.size >= 10) {
                f[8].toIntOrNull() ?: return null
            } else {
                0
            },
            laneStats = if (f.size >= 10) f[9] else "",
            endpointKind = if (f.size == 11) f[10] else ""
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

    // ---------------------------------------------------------------
    // vc284: engagement is visible. vc283 failed Pranto's phone
    // test (4 and 8 lanes both ~1.2 MB/s with freezes) and the
    // UI could not say whether the fast lane ever engaged:
    // every decline was silent. The route marker is persisted
    // on the transfer row ("FAST:<lanes>", "NORMAL:<code>",
    // "ENABLING") and read by row, island, and notification,
    // so Fast vs Normal-with-reason is always on screen.
    // ---------------------------------------------------------------

    const val ROUTE_ENABLING: String = "ENABLING"
    const val ROUTE_MAIN_SESSION: String = "MAIN_SESSION"

    fun routeFast(lanes: Int): String = "FAST:${sanitizeLanes(lanes)}"

    /**
     * vc286: marker emitted only after lane sockets are live,
     * naming the ACTUAL live lane count (never sanitized to the
     * requested choice), the pipelined window per connection,
     * and the real in-flight ceiling capped by parts remaining
     * (guardian D2): "FAST:<alive>w<window>i<inFlight>", e.g.
     * FAST:4w4i16 = 4 lanes, 16 parts in flight; a 2-part
     * resume is FAST:2w4i2, never 8 or 16 in flight.
     */
    fun routeFastLive(
        lanesAlive: Int,
        windowPerConnection: Int,
        inFlightCap: Int = lanesAlive * windowPerConnection,
        endpointKind: String = "",
        cappedFrom: Int = 0,
        waitingLanes: Int = 0,
        floodSeconds: Long = 0,
        floodPremium: Boolean = false,
        apiClass: String? = null
    ): String {
        val alive = lanesAlive.coerceAtLeast(1)
        val window = windowPerConnection.coerceAtLeast(1)
        val inFlight = inFlightCap.coerceIn(1, alive * window)
        // vc288: ":main" / ":media" names the endpoint tier
        // the lanes really used; absent on older routes.
        val kind = endpointKind.takeIf {
            it == "main" || it == "media" || it == "thisdc" ||
                it == "session" || it == "hostname" ||
                // vc291: bound temp key lanes, named truthfully.
                it == "main-temp" || it == "media-temp" ||
                it == "thisdc-temp" || it == "session-temp" ||
                it == "hostname-temp"
        }
        // vc290 suffixes: ";cap8" = setting 8 capped by the
        // free-account official limit; ";wait2" = 2 lanes in
        // flood backoff while the rest keep sending.
        val suffix = buildString {
            if (cappedFrom > alive) append(";cap$cappedFrom")
            if (waitingLanes > 0) append(";wait$waitingLanes")
            // vc292 exact flood error: ;fw15 = FLOOD_WAIT_15,
            // ;fpw15 = FLOOD_PREMIUM_WAIT_15 (different
            // documented mechanisms, never collapsed).
            if (floodSeconds > 0) append(
                if (floodPremium) ";fpw$floodSeconds"
                else ";fw$floodSeconds"
            )
            // vc293: api class explicit both ways; absence
            // (older routes / unknown) stays silent, never
            // guessed. Class only, value never shown.
            when (apiClass) {
                "sample" -> append(";sampleapi")
                "own" -> append(";ownapi")
            }
        }
        return "FAST:${alive}w${window}i$inFlight" +
            (if (kind != null) ":$kind" else "") + suffix
    }

    fun routeNormal(code: String): String = "NORMAL:$code"

    /** Plain words for every decline code; never the raw code. */
    fun routeReason(code: String): String {
        // vc289: endpoint decline carries diagnostic counts so
        // the marker itself distinguishes the build and shape:
        // native-no-upload-endpoint[home5.this2.total40...]
        if (code.startsWith("native-no-upload-endpoint[")) {
            val diag = code.substringAfter("[")
                .substringBefore("]")
            fun field(name: String): String =
                Regex("(?:^|\\.)$name(-?\\d+)")
                    .find(diag)?.groupValues?.get(1) ?: "?"
            return "no fast upload server was offered for " +
                "this account (vc289 home DC ${field("home")}, " +
                "server DC ${field("this")}, main " +
                "${field("main")} media ${field("media")} of " +
                "${field("total")} servers, session " +
                "${field("sess")})"
        }
        return plainReason(code)
    }

    fun plainReason(code: String): String = when (code) {
        "proxy", "proxy_on", "proxy-on" -> "proxy is on"
        "encryption" -> "encryption is on"
        "already-split" -> "this file was already split into parts"
        "split-part", "split-parts" -> "sent in parts"
        "fast-off", "disabled" -> "fast upload is off"
        "small" -> "small file"
        "too-large" -> "file is over the account limit"
        "native_missing", "native-missing" ->
            "fast upload engine is not available on this phone"
        "no_session", "no-session" -> "second login is not set up yet"
        "needs-password" -> "second login needs your 2FA password"
        "account_unknown", "account-unknown" ->
            "could not confirm the account just now"
        "account-mismatch", "account_mismatch" ->
            "second login was for another account"
        "session-unready" -> "second login session is not ready"
        "enable-failed", "qr-failed" ->
            "second login setup did not finish"
        "no-file" -> "file is missing"
        "auth-unknown" -> "could not check the second login just now"
        "revoked" -> "second login was revoked"
        "unauthenticated" -> "second login is signed out"
        "open-failed" -> "second login could not open"
        // vc287: native engine declines, named one by one.
        // vc286 collapsed every native "ERROR:<code>" to the
        // code "ERROR", so the marker read the generic
        // "fast lane did not run" and hid the real cause.
        "native-channel-not-found" ->
            "fast lane could not find this drive channel"
        "native-unsupported-chat-id" ->
            "fast lane does not support this chat"
        "native-get-dialogs", "native-get-dialogs-timeout",
        "native-dialogs-not-modified" ->
            "fast lane could not list chats to find the channel"
        "native-get-config", "native-get-config-timeout" ->
            "fast lane could not get Telegram server settings"
        "native-no-media-only-endpoint",
        "native-no-upload-endpoint" ->
            "no fast upload server was offered for this account"
        "native-no-auth-key", "native-session",
        "native-bad-session-blob" ->
            "second login session is damaged, set it up again"
        "native-lane-connect", "native-lane-connect-timeout",
        "native-no-live-lanes" ->
            "fast lane could not connect to the upload server"
        "native-lane-init", "native-lane-init-timeout" ->
            "upload server refused the fast lane sign-in"
        // vc291: temp key generation/bind declines, named.
        "native-temp-key-connect", "native-temp-key-connect-timeout",
        "native-temp-key-gen", "native-temp-key-gen-timeout",
        "native-temp-key-bind", "native-temp-key-bind-timeout",
        "native-temp-key-init", "native-temp-key-init-timeout" ->
            "fast lane could not set up its temp key (vc291)"
        "native-lane-step", "native-lane-panicked",
        "native-lane-connect-panicked" ->
            "fast lane connection broke"
        "native-part", "native-part-rejected",
        "native-part-timeout", "native-parts-incomplete" ->
            "upload server did not accept the file parts"
        "native-flood-wait-exhausted", "native-flood-wait-too-long" ->
            "Telegram asked the fast lane to wait too long"
        "native-send-media", "native-send-media-timeout",
        "native-send-media-no-message-id" ->
            "fast lane could not finish sending the file"
        "native-stat", "native-open", "native-read",
        "native-read-part" -> "fast lane could not read the file"
        "native-cancelled" -> "fast lane was cancelled"
        "native-timeout" -> "fast lane timed out"
        "native-not-open", "native-jvm", "native-callback",
        "native-runtime" -> "fast upload engine did not start"
        "native-no-user", "native-migrate-loop",
        "native-password-check", "native-password-hash-invalid" ->
            "second login check did not finish"
        else -> "fast lane did not run"
    }

    /**
     * vc287: route code for a fast-lane fallback reason.
     * Native outcomes arrive as "ERROR:<CODE>[:detail]" and
     * must keep their code ("native-channel-not-found"),
     * never collapse to "ERROR" (vc286 masking bug: every
     * native decline rendered the generic label). Kotlin
     * decline codes pass through unchanged.
     */
    fun fallbackRouteCode(reason: String): String {
        val trimmed = reason.trim()
        if (!trimmed.startsWith("ERROR:")) {
            return trimmed.ifEmpty { "enable-failed" }
        }
        val raw = trimmed.removePrefix("ERROR:")
            .substringBefore(":")
            .trim()
        // PART_<index> and trailing _<digits> are detail, not
        // distinct causes.
        val base = raw.replace(Regex("^PART_\\d+$"), "PART")
            .replace(Regex("_\\d+$"), "")
        if (base.isEmpty()) return "enable-failed"
        val route = "native-" + base.lowercase().replace("_", "-")
        if (base == "NO_UPLOAD_ENDPOINT") {
            val diag = trimmed.substringAfter("diag=", "")
                .takeWhile {
                    it.isLetterOrDigit() || it == '.' || it == '-'
                }
            if (diag.isNotEmpty()) return "$route[$diag]"
        }
        return route
    }

    /** Marker text for row/island/notification, null = no marker. */
    fun routeLabel(route: String?): String? = when {
        route == null -> null
        route == ROUTE_MAIN_SESSION ->
            "Main session upload \u00b7 vc294"
        route == ROUTE_ENABLING ->
            "Fast upload \u2014 setting up second login\u2026"
        route.startsWith("FAST:") -> {
            val body = route.removePrefix("FAST:")
            val lanes = body.substringBefore("w").toIntOrNull()
            val window = body.substringAfter("w", "")
                .substringBefore("i").toIntOrNull()
            // Guardian D2 in-flight ceiling; absent on routes
            // persisted before it existed (lanes x window then).
            val inFlight = body.substringAfter("i", "")
                .substringBefore(":").toIntOrNull()
            val kindSuffix = when (
                body.substringAfter(":", "").substringBefore(";")
            ) {
                "main" -> " \u00b7 main server"
                "media" -> " \u00b7 media server"
                "thisdc" -> " \u00b7 server DC"
                "session" -> " \u00b7 session server"
                "hostname" -> " \u00b7 named server"
                // vc291 temp key lanes (official PFS shape).
                "main-temp" -> " \u00b7 main server"
                "media-temp" -> " \u00b7 media server"
                "thisdc-temp" -> " \u00b7 server DC"
                "session-temp" -> " \u00b7 session server"
                "hostname-temp" -> " \u00b7 named server"
                else -> ""
            }
            val cappedFrom = Regex(";cap(\\d+)").find(body)
                ?.groupValues?.get(1)?.toIntOrNull()
            val waiting = Regex(";wait(\\d+)").find(body)
                ?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val capSuffix = if (cappedFrom != null && lanes != null &&
                cappedFrom > lanes
            ) " \u00b7 capped from $cappedFrom" else ""
            val waitSuffix = if (waiting > 0) {
                " \u00b7 $waiting lane${if (waiting == 1) "" else "s"} waiting"
            } else ""
            // vc293: exact flood error FIRST in the label.
            // vc292 put it after "Fast upload - temp key" and
            // every surface prepended its own long wait phrase,
            // so phone-width truncation hid it on island, row
            // and notification in Pranto's vc292 video.
            val tempSuffix = if (
                body.substringAfter(":", "").substringBefore(";")
                    .endsWith("-temp")
            ) " \u00b7 temp key" else ""
            val floodPremiumSec = Regex(";fpw(\\d+)").find(body)
                ?.groupValues?.get(1)?.toLongOrNull()
            val floodSec = Regex(";fw(\\d+)").find(body)
                ?.groupValues?.get(1)?.toLongOrNull()
            val floodToken = when {
                floodPremiumSec != null ->
                    "FLOOD_PREMIUM_WAIT_$floodPremiumSec"
                floodSec != null -> "FLOOD_WAIT_$floodSec"
                else -> null
            }
            val apiSuffix = when {
                ";sampleapi" in body -> " \u00b7 sample api id"
                ";ownapi" in body -> " \u00b7 own api id"
                else -> ""
            }
            val head = if (floodToken != null) {
                "$floodToken$apiSuffix \u00b7 Fast upload$tempSuffix"
            } else {
                "Fast upload$tempSuffix$apiSuffix"
            }
            when {
                lanes == null -> head
                window == null || (window <= 1 && inFlight == null) ->
                    head + " \u00b7 $lanes lanes$kindSuffix" +
                        capSuffix + waitSuffix
                else -> head + " \u00b7 $lanes lanes \u00b7 " +
                    "${inFlight ?: lanes * window} in flight" +
                    kindSuffix + capSuffix + waitSuffix
            }
        }
        route.startsWith("NORMAL:") ->
            "Normal upload \u2014 " +
                routeReason(route.removePrefix("NORMAL:"))
        else -> null
    }

    /**
     * vc293: compose a surface's stage/base text with the
     * route marker. During a flood wait the marker already
     * leads with the exact FLOOD token; prepending the long
     * plain wait phrase pushed that token past phone-width
     * truncation on island and row (vc292 video). Flood
     * marker stands alone; otherwise stage then marker.
     */
    /**
     * vc293 checker D1xD2: flood label state. An ack from a
     * non-waiting lane must never clear the token while any
     * lane still waits (partial flood); the label clears
     * only when waiting reaches zero (native resume signal
     * onWait(0, left)). Retained token re-emits with the
     * updated waiting count as lanes resume one by one.
     */
    class FloodLabelState {
        var seconds: Long = 0
            private set
        var premium: Boolean = false
            private set
        var waiting: Int = 0
            private set
        val active: Boolean get() = seconds > 0 && waiting > 0

        /** Returns true = emit flood route, false = resumed. */
        fun onWait(
            waitSeconds: Long,
            isPremium: Boolean,
            waitingLanes: Int
        ): Boolean {
            if (waitSeconds > 0) {
                seconds = waitSeconds
                premium = isPremium
                waiting = waitingLanes.coerceAtLeast(1)
                return true
            }
            waiting = waitingLanes.coerceAtLeast(0)
            if (waiting == 0) seconds = 0
            return active
        }

        /** Acks never clear the label while lanes wait. */
        fun onAck(): Boolean = active
    }

    fun composeStageRoute(
        stageLabel: String?,
        routeLabel: String?
    ): String? = when {
        routeLabel == null -> stageLabel
        routeLabel.startsWith("FLOOD_") -> routeLabel
        stageLabel.isNullOrEmpty() -> routeLabel
        else -> "$stageLabel \u00b7 $routeLabel"
    }

    /**
     * Why a large file splits into TDLib parts instead of taking
     * the whole-file fast lane, named at preparation time so the
     * row can say it instead of silently splitting (audit
     * suspect 1: encryption/proxy on = 4x32 MiB parts, freeze
     * pattern identical to vc282). Null = no named blocker.
     */
    fun splitNormalReason(
        alreadySplit: Boolean,
        encrypt: Boolean,
        proxyEnabled: Boolean,
        fastEnabled: Boolean,
        overAccountLimit: Boolean
    ): String? = when {
        alreadySplit -> "already-split"
        encrypt -> "encryption"
        proxyEnabled -> "proxy"
        !fastEnabled -> "fast-off"
        overAccountLimit -> "too-large"
        else -> null
    }

    fun isPasswordNeeded(step: String): Boolean =
        step.contains("SESSION_PASSWORD_NEEDED")

    enum class QrAction { CONFIRM, WAIT, RETRY_FRESH, GIVE_UP }

    /**
     * vc284 QR enable machine. vc283 confirmed exactly one
     * token: one false during Reconnecting wiped the session,
     * and a rotated token was never re-confirmed, so enable
     * burned to the deadline and wiped. Here: a new token
     * value always confirms (rotation included), the same
     * token waits, a failed confirm retries with a fresh
     * token, and only [maxConfirmAttempts] failed confirms
     * give up. Token values are compared, never logged.
     */
    class QrEnableMachine(private val maxConfirmAttempts: Int = 5) {
        private var lastToken: String? = null
        private var failedConfirms: Int = 0

        fun onToken(token: String): QrAction =
            if (token == lastToken) {
                QrAction.WAIT
            } else {
                lastToken = token
                QrAction.CONFIRM
            }

        fun onConfirmResult(accepted: Boolean): QrAction {
            if (accepted) return QrAction.WAIT
            failedConfirms++
            // Force the next exported token to confirm even if
            // the server hands back the same value.
            lastToken = null
            return if (failedConfirms >= maxConfirmAttempts) {
                QrAction.GIVE_UP
            } else {
                QrAction.RETRY_FRESH
            }
        }
    }
}
