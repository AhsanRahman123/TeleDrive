package com.drdisagree.teledrive.core.fastupload

import android.content.Context
import android.os.Build
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.core.telegram.UploadWaitReason
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import com.drdisagree.teledrive.core.transfer.FastUploadProof
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * vc283 fast-upload proof manager (Android).
 *
 * One tap (the Settings toggle) enables a second Telegram login
 * with its OWN auth key, confirmed by QR from the existing TDLib
 * session. Uploads then run over parallel media-only lanes in the
 * Rust engine and finish with a raw sendMedia; TDLib reconciles
 * the landed message and stays the source of truth.
 *
 * Fallback contract: any failure before sendMedia returns
 * [Result.UseTdlib] and the untouched TDLib path runs. A failure
 * after sendMedia may have landed never re-sends through TDLib
 * (that would duplicate); it reconciles or fails honestly.
 * Revocation, account switch, proxy use, and logout all kill the
 * raw session. The TDLib auth key is never read or reused.
 */
class FastUploadManager(
    context: Context,
    cipher: CredentialCipher,
    private val settingsRepository: SettingsRepository
) {
    private val store = FastUploadSessionStore(context, cipher)
    private val appContext = context.applicationContext

    /** One fast upload at a time: parts queue here, lanes do the work. */
    private val uploadMutex = Mutex()
    private val enableMutex = Mutex()

    /**
     * vc283 guardian D2: session generation. Logout/wipe bumps
     * it; any persist/saveResume captured under an older
     * generation is a no-op, so an in-flight upload finishing
     * after disableAndLogout/wipeSession cannot resurrect the
     * wiped session blob or resume state.
     */
    private val sessionGuard = SessionGenerationGuard()

    /**
     * vc284 guardian D1: nativeOpen replaces the Rust engine
     * and quits its pool, so reopening under running lanes
     * (second concurrent large upload, toggle off/on during
     * an upload) killed the first upload. Track which bound
     * session the engine is already open for; openEngine is
     * a no-op for that session. Reset on wipe/close.
     */
    private val engineTracker = EngineOpenTracker()
    private val engineMutex = Mutex()

    /** TDLib-side callbacks, supplied by TdLibTelegramClient. */
    class Host(
        val confirmQr: suspend (String) -> Boolean,
        val currentUserId: suspend () -> Long?,
        val getDocument: suspend (Long, Long) -> RemoteDocument?,
        // vc290: official pacing cap needs the account tier.
        // Unknown/false = free cap, never over-parallel.
        val isPremium: suspend () -> Boolean = { false }
    )

    sealed interface Result {
        /** Fast lane did not run; caller uses the TDLib path. */
        data class UseTdlib(val reason: String) : Result

        /** Fast lane owns this upload; collect its events. */
        data class Fast(
            val events: Flow<TelegramUploadEvent>,
            val lanes: Int
        ) : Result
    }

    /**
     * vc284: visible second-login state for Settings. vc283
     * had none: toggle on said nothing, setup hid inside the
     * first upload, and every decline was silent.
     */
    private val _loginState =
        MutableStateFlow<FastUploadLoginState>(
            FastUploadLoginState.NotEnabled
        )
    val loginState: StateFlow<FastUploadLoginState> =
        _loginState.asStateFlow()

    /** Why setup ended the way it did; reason is a marker code. */
    sealed interface EnableOutcome {
        data object Ready : EnableOutcome
        data object NeedsPassword : EnableOutcome
        data class Failed(val code: String) : EnableOutcome
        data class Blocked(val code: String) : EnableOutcome
    }

    /** Re-derive visible state from prefs + stored session. */
    suspend fun refreshLoginState() {
        if (_loginState.value is FastUploadLoginState.Enabling ||
            _loginState.value is FastUploadLoginState.NeedsPassword
        ) {
            return
        }
        val prefs = settingsRepository.preferences.first()
        _loginState.value = when {
            !prefs.fastUploadEnabled ->
                FastUploadLoginState.NotEnabled
            prefs.proxyEnabled -> FastUploadLoginState.Blocked(
                "Proxy is on \u2014 fast upload cannot run " +
                    "while a proxy is on"
            )
            !FastUploadNative.available ->
                FastUploadLoginState.Blocked(
                    "Fast upload engine is not available " +
                        "on this phone"
                )
            store.hasSession() && store.needsPassword() ->
                FastUploadLoginState.NeedsPassword(null)
            store.hasSession() && store.boundUserId() != null ->
                FastUploadLoginState.Ready
            else -> FastUploadLoginState.NotEnabled
        }
    }

    suspend fun tryUpload(
        host: Host,
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String,
        onEnabling: suspend (Int) -> Unit = {}
    ): Result {
        val prefs = settingsRepository.preferences.first()
        val file = File(localPath)
        if (!file.isFile) return Result.UseTdlib("no-file")
        // Small files keep the TDLib path (thumbnail parity, no
        // proof value); the stall lives on large uploads.
        if (file.length() <= MIN_FAST_BYTES) return Result.UseTdlib("small")
        // Split pieces stay on the TDLib part path: entering the
        // fast lane would serialize them on the upload mutex and
        // contaminate the proof (HIGH4).
        if (FastUploadProof.isSplitPart(caption, fileName)) {
            return Result.UseTdlib("split-part")
        }
        val currentUserId = runCatching { host.currentUserId() }.getOrNull()
        val block = FastUploadProof.blockReason(
            enabled = prefs.fastUploadEnabled,
            proxyEnabled = prefs.proxyEnabled,
            hasSession = store.hasSession(),
            boundUserId = store.boundUserId(),
            currentUserId = currentUserId,
            nativeAvailable = FastUploadNative.available
        )
        when (block) {
            null, FastUploadProof.BlockReason.NO_SESSION -> {
                // Validate/repair the stored session, or create
                // the second login. vc284: setup is visible
                // (onEnabling stage + Settings state) and every
                // outcome names itself; failure falls back to
                // TDLib, never blocks the upload.
                when (val outcome = ensureEnabled(host, onEnabling)) {
                    EnableOutcome.Ready -> Unit
                    EnableOutcome.NeedsPassword ->
                        return Result.UseTdlib("needs-password")
                    is EnableOutcome.Failed ->
                        return Result.UseTdlib(outcome.code)
                    is EnableOutcome.Blocked ->
                        return Result.UseTdlib(outcome.code)
                }
            }
            FastUploadProof.BlockReason.ACCOUNT_MISMATCH -> {
                // Account switch kills the raw session immediately.
                SafeLog.w(TAG, "FAST_UPLOAD account mismatch: raw session wiped")
                wipeSession()
                _loginState.value = FastUploadLoginState.Failed(
                    "Second login was for another account; " +
                        "set it up again"
                )
                return Result.UseTdlib("account-mismatch")
            }
            else -> {
                if (block == FastUploadProof.BlockReason.PROXY_ON) {
                    _loginState.value = FastUploadLoginState.Blocked(
                        "Proxy is on \u2014 fast upload cannot " +
                            "run while a proxy is on"
                    )
                }
                return Result.UseTdlib(block.name.lowercase())
            }
        }
        val lanes = FastUploadProof.sanitizeLanes(prefs.fastUploadLanes)
        return Result.Fast(
            fastUploadFlow(host, chatId, file, fileName, mimeType, caption, lanes),
            lanes
        )
    }

    /**
     * Create the second login: native exports a QR login token,
     * TDLib confirms it internally (token never shown/logged/opened
     * as a deeplink), native polls until SUCCESS and binds the
     * session to the current account.
     */
    suspend fun ensureEnabled(
        host: Host,
        onEnabling: suspend (Int) -> Unit = {},
        eager: Boolean = false
    ): EnableOutcome = enableMutex.withLock {
        // Eager re-tap while Ready must not reopen/replace the
        // native engine under a running fast upload.
        if (eager &&
            _loginState.value is FastUploadLoginState.Ready &&
            store.hasSession() && !store.needsPassword()
        ) {
            return EnableOutcome.Ready
        }
        var generation = sessionGuard.current()
        if (!FastUploadNative.available) {
            _loginState.value = FastUploadLoginState.Blocked(
                "Fast upload engine is not available on this phone"
            )
            return EnableOutcome.Blocked("native_missing")
        }
        // Eager toggle-on races the DataStore write: wait
        // briefly for the preference to land instead of
        // reading the old off value and doing nothing.
        var prefs = settingsRepository.preferences.first()
        if (eager && !prefs.fastUploadEnabled) {
            var waited = 0
            while (!prefs.fastUploadEnabled && waited < 20) {
                delay(100)
                waited++
                prefs = settingsRepository.preferences.first()
            }
        }
        if (!prefs.fastUploadEnabled) {
            _loginState.value = FastUploadLoginState.NotEnabled
            return EnableOutcome.Blocked("disabled")
        }
        if (prefs.proxyEnabled) {
            _loginState.value = FastUploadLoginState.Blocked(
                "Proxy is on \u2014 fast upload cannot run " +
                    "while a proxy is on"
            )
            return EnableOutcome.Blocked("proxy")
        }
        val currentUserId = try {
            host.currentUserId()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            null
        } ?: run {
            _loginState.value = FastUploadLoginState.Failed(
                "Could not confirm the account just now \u2014 " +
                    "check the connection and try again"
            )
            return EnableOutcome.Failed("account_unknown")
        }
        if (store.hasSession()) {
            val bound = store.boundUserId()
            val blob = store.loadSession()
            when {
                // Corrupt store (undecryptable blob / lost
                // binding): wipe and re-enable fresh below.
                bound == null || blob == null -> {
                    SafeLog.w(TAG, "FAST_UPLOAD corrupt session store: wiped")
                    generation = wipeSession()
                }
                bound != currentUserId -> generation = wipeSession()
                !openEngine() -> {
                    // Unopenable blob = corrupt: wipe, re-enable.
                    SafeLog.w(TAG, "FAST_UPLOAD session unopenable: wiped, re-enabling")
                    generation = wipeSession()
                }
                else -> when (val auth = authorizedState()) {
                    is AuthState.Authorized -> {
                        if (auth.userId == currentUserId) {
                            persistSession(currentUserId, generation)
                            store.setNeedsPassword(false)
                            _loginState.value =
                                FastUploadLoginState.Ready
                            return EnableOutcome.Ready
                        }
                        generation = wipeSession()
                    }
                    is AuthState.Revoked, AuthState.Unauthorized -> {
                        // Revoked/dead/unauthenticated: wipe and
                        // re-enable fresh below (HIGH2). A parked
                        // 2FA session reads Unauthorized here only
                        // before password entry; the password path
                        // below keeps it, and submitPassword uses
                        // the parked session directly.
                        if (store.needsPassword() ||
                            _loginState.value is
                            FastUploadLoginState.NeedsPassword
                        ) {
                            _loginState.value =
                                FastUploadLoginState
                                    .NeedsPassword(null)
                            return EnableOutcome.NeedsPassword
                        }
                        SafeLog.w(TAG, "FAST_UPLOAD session revoked/dead: wiped, re-enabling")
                        generation = wipeSession()
                    }
                    AuthState.Unknown -> {
                        // vc284 guardian D2: a parked 2FA
                        // session can read Unknown, not only
                        // Unauthorized; without this check the
                        // password prompt hid behind a generic
                        // failure and setup looped.
                        if (store.needsPassword() ||
                            _loginState.value is
                            FastUploadLoginState.NeedsPassword
                        ) {
                            _loginState.value =
                                FastUploadLoginState
                                    .NeedsPassword(null)
                            return EnableOutcome.NeedsPassword
                        }
                        // Transient (timeout/network): keep the
                        // session, fall back this time (HIGH3).
                        SafeLog.w(TAG, "FAST_UPLOAD session check unknown: keeping session")
                        _loginState.value = FastUploadLoginState.Failed(
                            "Could not check the second login " +
                                "just now \u2014 try again"
                        )
                        return EnableOutcome.Failed("session-unready")
                    }
                }
            }
        }
        val credentials = settingsRepository.getTelegramCredentials()
            ?: run {
                _loginState.value = FastUploadLoginState.Failed(
                    "Telegram sign-in details are missing"
                )
                return EnableOutcome.Failed("enable-failed")
            }
        val opened = withContext(Dispatchers.IO) {
            FastUploadNative.nativeOpen(
                null,
                credentials.apiId,
                credentials.apiHash,
                declaredDeviceModel(),
                systemVersion(),
                appVersion(),
                initParams()
            )
        } ?: run {
            _loginState.value = FastUploadLoginState.Failed(
                "Second login could not start"
            )
            return EnableOutcome.Failed("enable-failed")
        }
        // D2: a logout/wipe during nativeOpen makes this save
        // stale; never resurrect the blob, abort the enable.
        if (!sessionGuard.runIfCurrent(generation) {
                store.saveSession(opened, currentUserId)
            }
        ) {
            SafeLog.w(TAG, "FAST_UPLOAD enable superseded by wipe: aborted")
            engineTracker.markClosed()
            runCatching { FastUploadNative.nativeClose() }
            return EnableOutcome.Failed("enable-failed")
        }
        engineTracker.markOpen(currentUserId)
        SafeLog.w(TAG, "FAST_UPLOAD enabling second login (device=${declaredDeviceModel()})")
        // vc284 QR machine: confirm every new token value
        // (rotation re-confirms), one false confirm retries
        // with a fresh token instead of wiping, only repeated
        // failures give up. Setup is visible the whole time.
        val machine = FastUploadProof.QrEnableMachine()
        var attempt = 0
        _loginState.value = FastUploadLoginState.Enabling(0)
        onEnabling(0)
        val deadline = System.currentTimeMillis() + ENABLE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val step = withContext(Dispatchers.IO) {
                FastUploadNative.nativeExportLoginToken()
            }
            persistSession(currentUserId, generation)
            when {
                step.startsWith("TOKEN:") -> {
                    val token = step.removePrefix("TOKEN:")
                    when (machine.onToken(token)) {
                        FastUploadProof.QrAction.CONFIRM -> {
                            attempt++
                            _loginState.value =
                                FastUploadLoginState.Enabling(attempt)
                            onEnabling(attempt)
                            // Internal only: straight into
                            // TDLib confirm, never shown/logged.
                            val accepted = try {
                                host.confirmQr(
                                    "tg://login?token=" + token
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                false
                            }
                            SafeLog.w(
                                TAG,
                                "FAST_UPLOAD qr confirm " +
                                    "attempt=$attempt accepted=$accepted"
                            )
                            when (machine.onConfirmResult(accepted)) {
                                FastUploadProof.QrAction.GIVE_UP -> {
                                    SafeLog.w(
                                        TAG,
                                        "FAST_UPLOAD qr confirm " +
                                            "failed repeatedly: wiped"
                                    )
                                    wipeSession()
                                    _loginState.value =
                                        FastUploadLoginState.Failed(
                                            "Second login setup " +
                                                "did not finish " +
                                                "\u2014 try again " +
                                                "when Telegram is " +
                                                "connected"
                                        )
                                    return EnableOutcome.Failed(
                                        "qr-failed"
                                    )
                                }
                                FastUploadProof.QrAction.RETRY_FRESH ->
                                    delay(1_500)
                                else -> delay(1_000)
                            }
                        }
                        else -> delay(1_000)
                    }
                }
                step.startsWith("SUCCESS:") -> {
                    val userId = step.removePrefix("SUCCESS:").toLongOrNull()
                    if (!FastUploadProof.qrSuccessMatches(userId, currentUserId)) {
                        // SUCCESS must name exactly this account;
                        // 0/missing/other is not proof of binding.
                        SafeLog.w(TAG, "FAST_UPLOAD qr success id mismatch: wiped")
                        wipeSession()
                        _loginState.value = FastUploadLoginState.Failed(
                            "Second login came back for another " +
                                "account \u2014 set it up again"
                        )
                        return EnableOutcome.Failed("account-mismatch")
                    }
                    persistSession(currentUserId, generation)
                    store.setNeedsPassword(false)
                    SafeLog.w(TAG, "FAST_UPLOAD second login ready")
                    _loginState.value = FastUploadLoginState.Ready
                    return EnableOutcome.Ready
                }
                FastUploadProof.isPasswordNeeded(step) -> {
                    // vc284 2FA: park, keep the session, prompt
                    // in Settings. vc283 wiped here, so 2FA
                    // accounts could never enable.
                    SafeLog.w(
                        TAG,
                        "FAST_UPLOAD qr needs 2FA password: " +
                            "parked for prompt"
                    )
                    persistSession(currentUserId, generation)
                    store.setNeedsPassword(true)
                    _loginState.value =
                        FastUploadLoginState.NeedsPassword(null)
                    return EnableOutcome.NeedsPassword
                }
                step.startsWith("ERROR:") -> {
                    SafeLog.w(TAG, "FAST_UPLOAD qr step failed: ${step.take(80)}")
                    delay(1_000)
                }
                else -> delay(1_000)
            }
        }
        SafeLog.w(TAG, "FAST_UPLOAD qr enable timed out: fallback")
        wipeSession()
        _loginState.value = FastUploadLoginState.Failed(
            "Second login setup timed out \u2014 try again"
        )
        EnableOutcome.Failed("qr-failed")
    }

    /**
     * vc284 2FA prompt path: password goes straight to the
     * native SRP check, never stored or logged. Wrong password
     * keeps the parked session and the prompt; success binds
     * Ready. Returns the outcome for the caller.
     */
    suspend fun submitPassword(
        host: Host,
        password: String
    ): EnableOutcome = enableMutex.withLock {
        val currentUserId = try {
            host.currentUserId()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            null
        } ?: return EnableOutcome.Failed("account_unknown")
        if (!store.hasSession() || store.boundUserId() != currentUserId) {
            _loginState.value = FastUploadLoginState.NotEnabled
            return EnableOutcome.Failed("no_session")
        }
        if (!openEngine()) {
            _loginState.value = FastUploadLoginState.Failed(
                "Second login could not open \u2014 set it up again"
            )
            return EnableOutcome.Failed("open-failed")
        }
        _loginState.value = FastUploadLoginState.Enabling(0)
        val result = withContext(Dispatchers.IO) {
            FastUploadNative.nativeCheckPassword(password)
        }
        when {
            result.startsWith("SUCCESS:") -> {
                val userId =
                    result.removePrefix("SUCCESS:").toLongOrNull()
                if (!FastUploadProof.qrSuccessMatches(
                        userId, currentUserId
                    )
                ) {
                    wipeSession()
                    _loginState.value = FastUploadLoginState.Failed(
                        "Second login came back for another " +
                            "account \u2014 set it up again"
                    )
                    return EnableOutcome.Failed("account-mismatch")
                }
                persistSession(
                    currentUserId, sessionGuard.current()
                )
                store.setNeedsPassword(false)
                SafeLog.w(TAG, "FAST_UPLOAD second login ready (2FA)")
                _loginState.value = FastUploadLoginState.Ready
                EnableOutcome.Ready
            }
            result.contains("PASSWORD_HASH_INVALID") -> {
                SafeLog.w(TAG, "FAST_UPLOAD 2FA password rejected")
                _loginState.value = FastUploadLoginState.NeedsPassword(
                    "Wrong password \u2014 try again"
                )
                EnableOutcome.NeedsPassword
            }
            else -> {
                SafeLog.w(
                    TAG,
                    "FAST_UPLOAD 2FA check failed: ${result.take(80)}"
                )
                _loginState.value = FastUploadLoginState.NeedsPassword(
                    "Password check did not finish \u2014 try again"
                )
                EnableOutcome.NeedsPassword
            }
        }
    }

    /**
     * Dual logout half: raw auth.logOut, CHECKED with retries,
     * then wipe. TDLib logout is the caller's. A failed raw
     * logout is logged honestly (session may live server-side
     * until revoked in Devices); local wipe happens regardless.
     */
    suspend fun disableAndLogout() {
        // D2: invalidate FIRST, before the logout retries, so
        // any in-flight persist/saveResume from a running
        // upload becomes a no-op and cannot resurrect the
        // session this logout is about to wipe.
        sessionGuard.invalidate()
        var loggedOut = !store.hasSession()
        if (FastUploadNative.available && store.hasSession()) {
            repeat(LOGOUT_ATTEMPTS) { attempt ->
                if (loggedOut) return@repeat
                val result = runCatching {
                    if (!openEngine()) return@runCatching "ERROR:OPEN"
                    withContext(Dispatchers.IO) {
                        FastUploadNative.nativeLogout()
                    }
                }.getOrElse { "ERROR:${it.javaClass.simpleName}" }
                loggedOut = result == "OK" ||
                    result.contains("AUTH_KEY_UNREGISTERED") ||
                    result.contains("SESSION_REVOKED")
                SafeLog.w(
                    TAG,
                    "FAST_UPLOAD raw logout attempt=${attempt + 1} " +
                        "result=$result ok=$loggedOut"
                )
                if (!loggedOut && attempt < LOGOUT_ATTEMPTS - 1) {
                    delay(1_000)
                }
            }
        }
        wipeSession()
        _loginState.value = FastUploadLoginState.NotEnabled
        SafeLog.w(
            TAG,
            "FAST_UPLOAD disabled, raw session wiped, " +
                "server logout confirmed=$loggedOut"
        )
    }

    fun hasBoundSession(): Boolean = store.hasSession()

    /** vc285 recheck/remove outcome for the detail sheet. */
    sealed interface DetailActionOutcome {
        data class Done(val enable: EnableOutcome) :
            DetailActionOutcome

        /** Fast lanes are running; never disturb them. */
        data object BusyUploading : DetailActionOutcome

        /** Setup already running; wait for it to land. */
        data object BusyEnabling : DetailActionOutcome
    }

    /**
     * vc285: re-verify the second login from the detail
     * sheet. Unlike the vc284 row tap (eager enableNow,
     * which early-returns when Ready and changed nothing
     * on screen), this runs the real check: stored session
     * opened (tracker no-op if already open, so lanes are
     * never reopened under), native authorized-user check,
     * account binding compared. Missing/revoked session is
     * set up fresh; every outcome names itself in
     * [loginState]. While fast lanes run, the login is
     * provably in use, so recheck defers by name instead
     * of touching the engine.
     */
    suspend fun recheck(host: Host): DetailActionOutcome {
        if (uploadMutex.isLocked) {
            return DetailActionOutcome.BusyUploading
        }
        if (_loginState.value is FastUploadLoginState.Enabling) {
            return DetailActionOutcome.BusyEnabling
        }
        return DetailActionOutcome.Done(
            ensureEnabled(host, eager = false)
        )
    }

    /**
     * vc285: remove the second login from the detail sheet
     * (checked raw logout + wipe, same as dual logout).
     * Refuses by name while fast lanes run or setup is in
     * flight, so removal can never kill an upload or race
     * a half-created session. Caller turns the toggle off;
     * re-enable is toggle-on / sheet "Set up".
     */
    suspend fun removeLogin(): DetailActionOutcome {
        if (uploadMutex.isLocked) {
            return DetailActionOutcome.BusyUploading
        }
        if (_loginState.value is FastUploadLoginState.Enabling) {
            return DetailActionOutcome.BusyEnabling
        }
        return enableMutex.withLock {
            if (uploadMutex.isLocked) {
                return@withLock DetailActionOutcome.BusyUploading
            }
            disableAndLogout()
            DetailActionOutcome.Done(EnableOutcome.Ready)
        }
    }

    private fun fastUploadFlow(
        host: Host,
        chatId: Long,
        file: File,
        fileName: String,
        mimeType: String,
        caption: String,
        lanes: Int
    ): Flow<TelegramUploadEvent> = channelFlow {
        // D2: captured before queueing; a logout/wipe while
        // queued or running makes every persist below stale.
        val generation = sessionGuard.current()
        // Queued behind another fast upload is a visible waiting
        // state, never silence (HIGH4). Distinct reason (D1):
        // the stall watchdog must not kill a healthy queue wait
        // longer than 180 s at concurrency >= 2.
        trySend(
            TelegramUploadEvent.Waiting(
                UploadWaitReason.QueuedBehindFastUpload
            )
        )
        uploadMutex.withLock {
            // Recheck inside the mutex: prefs may have changed
            // while this part queued (toggle off, proxy on, lane
            // count changed). Stale prefs must not run lanes.
            val prefsNow = settingsRepository.preferences.first()
            if (!prefsNow.fastUploadEnabled) {
                throw FastUploadFallbackException("disabled")
            }
            if (prefsNow.proxyEnabled) {
                throw FastUploadFallbackException("proxy-on")
            }
            // vc295 Telegraph premium route: 8 upload connections
            // regardless of saved pref (premium patch parity).
            val requestedLanes = 8
            val isPremium = runCatching { host.isPremium() }
                .getOrDefault(false)
            val lanes = FastUploadProof.cappedLanes(
                requestedLanes, isPremium
            )
            val currentUserId = runCatching { host.currentUserId() }.getOrNull()
                // Transient unknown account: fall back, no wipe.
                ?: throw FastUploadFallbackException("account-unknown")
            if (store.boundUserId() != currentUserId) {
                wipeSession()
                throw FastUploadFallbackException("account-mismatch")
            }
            if (!openEngine()) throw FastUploadFallbackException("open-failed")
            when (val auth = authorizedState()) {
                is AuthState.Revoked -> {
                    SafeLog.w(TAG, "FAST_UPLOAD session revoked (${auth.name}): wiped, fallback")
                    wipeSession()
                    throw FastUploadFallbackException("revoked")
                }
                is AuthState.Authorized -> {
                    if (auth.userId != currentUserId) {
                        wipeSession()
                        throw FastUploadFallbackException("account-mismatch")
                    }
                }
                AuthState.Unauthorized -> {
                    SafeLog.w(TAG, "FAST_UPLOAD session unauthenticated: wiped, fallback")
                    wipeSession()
                    throw FastUploadFallbackException("unauthenticated")
                }
                // Transient: keep session, fall back this time.
                AuthState.Unknown -> throw FastUploadFallbackException("auth-unknown")
            }
            persistSession(currentUserId, generation)

            val resumeKey = resumeKey(chatId, fileName, file.length(), caption)
            val storedResume = store.loadResume(resumeKey)
            val storedIdentity = storedResume?.let { parseResumeIdentity(it) }
            val identity = FastUploadProof.chooseIdentity(
                stored = storedIdentity,
                sizeBytes = file.length(),
                mtimeMs = file.lastModified(),
                fileName = fileName,
                chatId = chatId,
                freshRandomId = newRandomId()
            )
            val resumeJson = if (
                FastUploadProof.resumeMatches(storedIdentity, identity)
            ) {
                storedResume.orEmpty()
            } else {
                if (storedResume != null) store.clearResume(resumeKey)
                ""
            }
            SafeLog.w(
                TAG,
                "FAST_UPLOAD start lanes=$lanes requested=$requestedLanes " +
                    "premium=$isPremium bytes=${file.length()} " +
                    "resume=${resumeJson.isNotEmpty()}"
            )
            trySend(TelegramUploadEvent.Waiting(UploadWaitReason.Connecting))
            val progressChannel = Channel<TelegramUploadEvent>(Channel.UNLIMITED)
            val relay = launch {
                for (event in progressChannel) trySend(event)
            }
            var liveRoute: Triple<Int, Int, Int>? = null
            var liveKind = ""
            // vc293 checker D1xD2: flood label follows waiting
            // state, never ack (partial-lane acks would erase
            // the token sub-second; stale label after resume
            // would hide row speed).
            val floodLabel = FastUploadProof.FloodLabelState()
            // vc293 api_id class only (sample vs own, explicit
            // both ways; null = credentials unknown), the
            // value itself never logged or shown.
            val apiClass = settingsRepository
                .getTelegramCredentials()?.apiId?.let {
                    if (FastUploadProof.apiIdIsSample(it)) {
                        "sample"
                    } else {
                        "own"
                    }
                }
            SafeLog.w(TAG, "FAST_UPLOAD apiIdClass=" +
                (apiClass ?: "unknown"))
            val callback = object : FastUploadNative.Progress {
                override fun onAcked(
                    ackedBytes: Long,
                    totalBytes: Long,
                    partIndex: Int,
                    totalParts: Int
                ) {
                    floodLabel.onAck()
                    progressChannel.trySend(
                        TelegramUploadEvent.Progress(ackedBytes, totalBytes)
                    )
                }

                override fun onResumeState(json: String) {
                    // Native echoes identity; keep ours authoritative.
                    // D2: stale generation (wiped mid-upload)
                    // must not resurrect resume state.
                    sessionGuard.runIfCurrent(generation) {
                        store.saveResume(resumeKey, json)
                    }
                }

                override fun onLanesLive(
                    lanesAlive: Int,
                    lanesRequested: Int,
                    windowPerConnection: Int,
                    inFlightCap: Int,
                    endpointKind: String
                ) {
                    // vc286: marker only after sockets live,
                    // naming actual live lanes + the real
                    // in-flight ceiling (guardian D2: capped by
                    // parts remaining, never lanes x window
                    // when fewer parts than that are left).
                    SafeLog.w(
                        TAG,
                        "FAST_UPLOAD lanes live alive=$lanesAlive " +
                            "requested=$lanesRequested " +
                            "window=$windowPerConnection " +
                            "inFlight=$inFlightCap " +
                            "endpointKind=$endpointKind"
                    )
                    liveRoute = Triple(lanesAlive, windowPerConnection, inFlightCap)
                    liveKind = endpointKind
                    progressChannel.trySend(
                        TelegramUploadEvent.Route(
                            FastUploadProof.routeFastLive(
                                lanesAlive,
                                windowPerConnection,
                                inFlightCap,
                                endpointKind,
                                cappedFrom = requestedLanes,
                                apiClass = apiClass
                            )
                        )
                    )
                }

                override fun onWait(
                    seconds: Long,
                    premium: Boolean,
                    waitingLanes: Int,
                    totalLanes: Int
                ) {
                    SafeLog.w(
                        TAG,
                        "FAST_UPLOAD flood wait seconds=$seconds " +
                            "premium=$premium waiting=$waitingLanes/$totalLanes"
                    )
                    // vc290: one lane in flood backoff is not a
                    // whole-file wait while other lanes send.
                    // Only when every lane waits does the row
                    // show the flood-wait state; otherwise the
                    // marker names the waiting lane count.
                    val floodActive = floodLabel.onWait(
                        seconds, premium, waitingLanes
                    )
                    liveRoute?.let { (alive, window, cap) ->
                        progressChannel.trySend(
                            TelegramUploadEvent.Route(
                                FastUploadProof.routeFastLive(
                                    alive, window, cap, liveKind,
                                    cappedFrom = requestedLanes,
                                    waitingLanes =
                                        floodLabel.waiting,
                                    floodSeconds = if (floodActive) {
                                        floodLabel.seconds
                                    } else {
                                        0
                                    },
                                    floodPremium =
                                        floodLabel.premium,
                                    apiClass = apiClass
                                )
                            )
                        )
                    }
                    if (seconds > 0 && totalLanes > 0 &&
                        waitingLanes >= totalLanes
                    ) {
                        progressChannel.trySend(
                            TelegramUploadEvent.Waiting(
                                UploadWaitReason.FloodWait(seconds)
                            )
                        )
                    }
                }
            }
            val outcome = try {
                coroutineScope {
                    val running = async(Dispatchers.IO) {
                        FastUploadNative.nativeUpload(
                        file.absolutePath,
                        chatId,
                        caption,
                        mimeType,
                        fileName,
                        lanes,
                        isPremium,
                        resumeJson,
                        identity.randomId,
                        identity.mtimeMs,
                        callback
                        )
                    }
                    // Pause/cancel must reach the native lanes
                    // while the blocking JNI call is in flight.
                    val cancelHook = currentCoroutineContext()
                        .let { ctx ->
                            ctx[kotlinx.coroutines.Job]
                                ?.invokeOnCompletion { cause ->
                                    if (cause is CancellationException) {
                                        FastUploadNative
                                            .nativeCancelUpload()
                                    }
                                }
                        }
                    try {
                        running.await()
                    } finally {
                        cancelHook?.dispose()
                    }
                }
            } catch (cancelled: CancellationException) {
                FastUploadNative.nativeCancelUpload()
                throw cancelled
            } finally {
                progressChannel.close()
                relay.join()
            }
            persistSession(currentUserId, generation)
            if (!outcome.startsWith("DONE|")) {
                SafeLog.w(TAG, "FAST_UPLOAD failed: ${outcome.take(120)}")
                if (outcome.contains("AUTH_KEY_UNREGISTERED") ||
                    outcome.contains("SESSION_REVOKED")
                ) {
                    wipeSession()
                }
                if (outcome.contains("SEND_MEDIA")) {
                    // May have landed: never duplicate via TDLib.
                    throw IllegalStateException(
                        "Fast upload send outcome unknown: $outcome"
                    )
                }
                throw FastUploadFallbackException(outcome)
            }
            val done = FastUploadProof.parseDone(outcome)
                ?: throw IllegalStateException(
                    "Fast upload done unparsable: ${outcome.take(120)}"
                )
            val messageId = done.rawMessageId
            SafeLog.w(
                TAG,
                "FAST_UPLOAD done rawMessageId=$messageId " +
                    "tdlibMessageId=${FastUploadProof.tdlibMessageId(messageId)} " +
                    "dc=${done.dcId} mediaEndpoint=${done.mediaEndpoint} " +
                    "acked=${done.ackedBytes} elapsedMs=${done.elapsedMs} " +
                    "lanesAcked=${done.lanes} floodWaits=${done.floodWaits} " +
                    "window=${done.windowPerConnection} " +
                    "endpoints=${done.endpointCount} " +
                    "endpointKind=${done.endpointKind} " +
                    "laneStats=${done.laneStats}"
            )
            trySend(TelegramUploadEvent.Waiting(UploadWaitReason.Finishing))
            // Reconcile with TDLib: only its document completes us.
            val document = reconcile(host, chatId, messageId, file.length())
                ?: throw IllegalStateException(
                    "Fast upload landed (message $messageId) but TDLib " +
                        "did not surface it; not re-sending"
                )
            sessionGuard.runIfCurrent(generation) {
                store.clearResume(resumeKey)
            }
            trySend(
                TelegramUploadEvent.Progress(file.length(), file.length())
            )
            trySend(TelegramUploadEvent.Completed(document))
        }
    }

    private suspend fun reconcile(
        host: Host,
        chatId: Long,
        rawMessageId: Long,
        sizeBytes: Long
    ): RemoteDocument? {
        // TDLib ids are raw << 20; verify the surfaced document
        // is exactly the landed message, never a neighbour.
        val tdlibId = FastUploadProof.tdlibMessageId(rawMessageId)
        repeat(RECONCILE_ATTEMPTS) {
            if (!currentCoroutineContext().isActive) return null
            val document = runCatching { host.getDocument(chatId, tdlibId) }
                .getOrNull()
            if (document != null &&
                FastUploadProof.reconcileMatches(
                    document.chatId, document.messageId,
                    document.sizeBytes, chatId, rawMessageId, sizeBytes
                )
            ) {
                return document
            }
            if (document != null) {
                SafeLog.w(
                    TAG,
                    "FAST_UPLOAD reconcile mismatch " +
                        "docChat=${document.chatId} " +
                        "docMsg=${document.messageId} " +
                        "docSize=${document.sizeBytes} " +
                        "wantMsg=$tdlibId wantSize=$sizeBytes"
                )
            }
            delay(RECONCILE_DELAY_MS)
        }
        return null
    }

    private sealed interface AuthState {
        data class Authorized(val userId: Long) : AuthState
        data class Revoked(val name: String) : AuthState
        /** Native NO: session exists but is not logged in. */
        data object Unauthorized : AuthState
        data object Unknown : AuthState
    }

    private suspend fun authorizedState(): AuthState {
        val raw = withContext(Dispatchers.IO) {
            FastUploadNative.nativeAuthorizedUser()
        }
        return when {
            raw.startsWith("YES:") ->
                raw.removePrefix("YES:").toLongOrNull()
                    ?.let { AuthState.Authorized(it) } ?: AuthState.Unknown
            raw.startsWith("REVOKED:") ->
                AuthState.Revoked(raw.removePrefix("REVOKED:"))
            raw == "NO" -> AuthState.Unauthorized
            else -> AuthState.Unknown
        }
    }

    private suspend fun authorizedUserId(): Long? =
        (authorizedState() as? AuthState.Authorized)?.userId

    private suspend fun openEngine(): Boolean =
        engineMutex.withLock {
            if (!FastUploadNative.available) return false
            val bound = store.boundUserId() ?: return false
            // D1: already open for this bound session: never
            // nativeOpen again, it replaces the Rust engine
            // and quits the pool under running lanes.
            if (engineTracker.isOpenFor(bound)) return true
            val credentials =
                settingsRepository.getTelegramCredentials()
                    ?: return false
            val blob = store.loadSession() ?: return false
            val opened = withContext(Dispatchers.IO) {
                FastUploadNative.nativeOpen(
                    blob,
                    credentials.apiId,
                    credentials.apiHash,
                    declaredDeviceModel(),
                    systemVersion(),
                    appVersion(),
                    initParams()
                )
            }
            if (opened == null) {
                engineTracker.markClosed()
                return false
            }
            // Wiped while nativeOpen ran: do not leave an
            // engine open for a session that no longer exists.
            if (store.boundUserId() != bound ||
                !store.hasSession()
            ) {
                engineTracker.markClosed()
                runCatching { FastUploadNative.nativeClose() }
                return false
            }
            engineTracker.markOpen(bound)
            true
        }

    private fun persistSession(boundUserId: Long, generation: Long) {
        if (!FastUploadNative.available) return
        runCatching {
            FastUploadNative.nativeSessionBytes()?.let { blob ->
                // D2: check-and-write is atomic under the guard
                // lock; a wipe that already bumped the
                // generation makes this save a no-op instead of
                // resurrecting the wiped blob.
                sessionGuard.runIfCurrent(generation) {
                    store.saveSession(blob, boundUserId)
                }
            }
        }
    }

    /** Returns the new generation after the wipe. */
    private fun wipeSession(): Long {
        // Bump + delete atomically first: no stale persist can
        // slip between invalidation and the store wipe.
        val generation = sessionGuard.invalidateAndRun { store.wipe() }
        engineTracker.markClosed()
        if (FastUploadNative.available) {
            runCatching { FastUploadNative.nativeClose() }
        }
        return generation
    }

    /**
     * vc293 truthful identity parity: official Android
     * declares the real manufacturer+model and "SDK <int>"
     * (research-pc-identity.md). We declared an invented
     * device name and "Android <release>", matching neither
     * official shape. Declare the real phone, truthfully;
     * no PC/desktop impersonation. Fallback keeps the old
     * honest app name if Build fields are blank.
     */
    fun declaredDeviceModel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isEmpty() -> FastUploadProof.DEVICE_MODEL
            manufacturer.isEmpty() ||
                model.startsWith(manufacturer, ignoreCase = true) ->
                model
            else -> "$manufacturer $model"
        }
    }

    private fun systemVersion(): String =
        "SDK ${Build.VERSION.SDK_INT}"

    private fun appVersion(): String = runCatching {
        val info = appContext.packageManager
            .getPackageInfo(appContext.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrNull() ?: "vc295"


    // vc295 Telegraph initConnection params parity: keys in
    // construction order data/installer/package_id (non-empty
    // only), tz_offset number, perf_cat number. Encoded for
    // native as tz|perf|installer|package|data; data is the
    // SHA-256 hex of our own signing certificate.
    private fun initParams(): String = runCatching {
        val tz = (java.util.TimeZone.getDefault().rawOffset +
            java.util.TimeZone.getDefault().dstSavings) / 1000
        val perf = when {
            Runtime.getRuntime().availableProcessors() >= 8 -> 3
            Runtime.getRuntime().availableProcessors() >= 4 -> 2
            else -> 1
        }
        val installer = runCatching {
            appContext.packageManager
                .getInstallSourceInfo(appContext.packageName)
                .installingPackageName
        }.getOrNull().orEmpty()
        val cert = runCatching {
            val info = appContext.packageManager.getPackageInfo(
                appContext.packageName,
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            )
            val sig = info.signingInfo?.apkContentsSigners
                ?.firstOrNull()?.toByteArray()
            if (sig == null) "" else java.security.MessageDigest
                .getInstance("SHA-256").digest(sig)
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
        "$tz|$perf|$installer|${appContext.packageName}|$cert"
    }.getOrDefault("0|2||${appContext.packageName}|")

    private fun newRandomId(): Long {
        val random = SecureRandom()
        var value = 0L
        while (value == 0L) value = random.nextLong()
        return value
    }

    private fun resumeKey(
        chatId: Long,
        fileName: String,
        size: Long,
        caption: String
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$chatId|$fileName|$size|$caption".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun parseResumeIdentity(
        json: String
    ): FastUploadProof.ResumeIdentity? {
        fun longField(name: String): Long? =
            Regex("\"$name\":(-?\\d+)").find(json)
                ?.groupValues?.getOrNull(1)?.toLongOrNull()
        val name = Regex("\"name\":\"((?:\\\\.|[^\"\\\\])*)\"").find(json)
            ?.groupValues?.getOrNull(1)
            ?.replace("\\\"", "\"")?.replace("\\\\", "\\")
            ?: return null
        return FastUploadProof.ResumeIdentity(
            sizeBytes = longField("size") ?: return null,
            mtimeMs = longField("mtime") ?: return null,
            fileName = name,
            chatId = longField("chatId") ?: return null,
            randomId = longField("randomId") ?: return null
        )
    }

    companion object {
        private const val TAG = "FastUpload"
        private const val MIN_FAST_BYTES: Long = 10L * 1024 * 1024
        private const val ENABLE_TIMEOUT_MS: Long = 120_000
        private const val RECONCILE_ATTEMPTS: Int = 30
        private const val LOGOUT_ATTEMPTS: Int = 3
        private const val RECONCILE_DELAY_MS: Long = 1_000
    }
}

/** Fast lane declined before sendMedia; caller runs the TDLib path. */
class FastUploadFallbackException(val reason: String) :
    Exception("fast-upload fallback: $reason")

/**
 * vc283 guardian D2: generation guard for the raw session.
 * [invalidate]/[invalidateAndRun] bump the generation under
 * the same lock that [runIfCurrent] holds while writing, so
 * check-and-write vs bump-and-delete can never interleave:
 * a writer captured before a wipe either writes fully before
 * the wipe deletes it, or sees the new generation and no-ops.
 */
internal class SessionGenerationGuard {
    private val lock = Any()
    private var generation: Long = 0L

    fun current(): Long = synchronized(lock) { generation }

    fun invalidate(): Long = synchronized(lock) { ++generation }

    fun invalidateAndRun(block: () -> Unit): Long =
        synchronized(lock) {
            val next = ++generation
            block()
            next
        }

    /** Runs [block] only if [captured] is still current. */
    fun runIfCurrent(captured: Long, block: () -> Unit): Boolean =
        synchronized(lock) {
            if (captured != generation) {
                false
            } else {
                block()
                true
            }
        }
}

/**
 * vc284 guardian D1: which bound session the native engine
 * is already open for. nativeOpen replaces the Rust engine
 * and quits its pool, so a second open for the same session
 * must be a no-op while lanes may be running. Wipe/close
 * resets it, so a fresh session always opens for real.
 */
internal class EngineOpenTracker {
    private val lock = Any()
    private var openBoundUserId: Long? = null

    fun isOpenFor(boundUserId: Long): Boolean =
        synchronized(lock) { openBoundUserId == boundUserId }

    fun markOpen(boundUserId: Long) {
        synchronized(lock) { openBoundUserId = boundUserId }
    }

    fun markClosed() {
        synchronized(lock) { openBoundUserId = null }
    }
}
