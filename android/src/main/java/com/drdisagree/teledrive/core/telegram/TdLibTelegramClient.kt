package com.drdisagree.teledrive.core.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Base64
import android.os.Build
import com.drdisagree.teledrive.BuildConfig
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.fastupload.FastUploadFallbackException
import com.drdisagree.teledrive.core.fastupload.FastUploadManager
import com.drdisagree.teledrive.core.transfer.FastUploadProof
import com.drdisagree.teledrive.core.files.MimeTypes
import android.webkit.MimeTypeMap
import com.drdisagree.teledrive.domain.model.Country
import com.drdisagree.teledrive.domain.model.LinkMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds

class TdLibTelegramClient(
    private val context: Context,
    private val databaseKeyProvider: TdlibDatabaseKeyProvider,
    private val pacer: TelegramPacer,
    // vc283: second-login fast-upload proof beside TDLib. Default
    // null keeps direct constructions (tests) on the TDLib path.
    private val fastUploadManager: FastUploadManager? = null
) : TelegramClient {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clientMutex = Mutex()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var credentials: TelegramCredentials? = null

    @Volatile
    private var parametersReady = false

    @Volatile
    private var databaseDropped = false
    private var clientGeneration = 0

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Uninitialized)
    override val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    private val _connectionState = MutableStateFlow(TelegramConnectionState.CONNECTING)
    override val connectionState: StateFlow<TelegramConnectionState> =
        _connectionState.asStateFlow()

    private val updates = MutableSharedFlow<TdApi.Object>(
        extraBufferCapacity = 4096,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    // vc280: send-terminal updates ride their own flow.
    // The general updates flow is DROP_OLDEST under a
    // progress flood, so a SendSucceeded queued behind
    // thousands of UpdateFile events could be dropped and
    // the row would hang at Finishing (vc273 family).
    // Terminal events are rare; this buffer cannot fill
    // with progress, so completion is never eaten.
    private val sendTerminalUpdates =
        MutableSharedFlow<TdApi.Object>(
            extraBufferCapacity = 1024,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

    // vc276 (Note 49): Telegram premium speed-limit notices
    // were only logged inside the download collector, so an
    // upload-only session never knew. Surface both directions.
    // vc277: a notice expires (SpeedLimitNotice.TTL_MS). The
    // vc276 replay=1 Boolean latched one signal forever and
    // replayed it to every Transfers visit, long after the
    // limit window it described had passed.
    private val _speedLimitNotifications =
        MutableStateFlow<SpeedLimitNotice?>(null)
    override val speedLimitNotifications: Flow<SpeedLimitNotice?> =
        _speedLimitNotifications.asStateFlow()
    @Volatile
    private var speedLimitExpiryJob: Job? = null

    @Volatile
    private var networkCallbackRegistered = false

    // Guardian defect 2 + vc277: last network type actually
    // declared to TDLib (class name; a fresh TdApi instance
    // is built per computation), plus the settled-change
    // policy. SetNetworkType forces every TDLib connection
    // to reopen, so the callback declares only a change
    // that stays true through the settle window; transient
    // none/other/wifi flips during a default-network
    // handover declare nothing and cannot kill in-flight
    // upload parts mid-transfer.
    @Volatile
    private var lastDeclaredNetworkType: String? = null
    private val networkTypeMutex = Mutex()
    private val networkDeclarationPolicy =
        NetworkTypeDeclarationPolicy()
    @Volatile
    private var networkRecheckJob: Job? = null
    private val ownWrites = OwnWrites()

    /**
     * vc275: live preliminary-upload sessions, value = bytes are
     * moving. Lets a waiting row say how many other files are
     * sending first instead of a generic wait.
     */
    private val uploadSessions =
        java.util.concurrent.ConcurrentHashMap<Any, Boolean>()

    override suspend fun start(credentials: TelegramCredentials) {
        registerNetworkCallback()
        clientMutex.withLock {
            this.credentials = credentials
            val failed = _authState.value is TelegramAuthState.Failed
            if (client == null || failed || _authState.value == TelegramAuthState.Closed) {
                if (failed) {
                    client?.let { stale -> runCatching { stale.send(TdApi.Close()) { } } }
                    client = null
                }
                _authState.value = TelegramAuthState.Initializing
                parametersReady = false
                client = createClient()
            }
        }
    }

    private fun createClient(): Client {
        runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
        val generation = ++clientGeneration
        return Client.create(
            { update -> handleUpdate(generation, update) },
            { throwable -> SafeLog.e(TAG, "Update handler error", throwable) },
            { throwable -> SafeLog.e(TAG, "TDLib exception", throwable) }
        )
    }

    private fun handleUpdate(generation: Int, update: TdApi.Object) {
        if (update is TdApi.UpdateSpeedLimitNotification) {
            // Real Telegram signal, never an app inference:
            // the server answered a file part with
            // FLOOD_PREMIUM_WAIT_X (repeat the part after X
            // seconds; no Premium subscription). TDLib waits
            // inside the upload, which is the burst-then-
            // frozen byte pattern; the app cannot remove the
            // wait, only avoid compounding it and report it
            // truthfully while it is fresh.
            val receivedAtMs = System.currentTimeMillis()
            val signalCount = com.drdisagree.teledrive.core.transfer
                .UploadEvidenceRecorder.shared
                .recordSignal(update.isUpload, receivedAtMs)
            val notice = SpeedLimitNotice(
                isUpload = update.isUpload,
                receivedAtMs = receivedAtMs,
                signalCount = signalCount
            )
            _speedLimitNotifications.value = notice
            speedLimitExpiryJob?.cancel()
            speedLimitExpiryJob = scope.launch {
                delay(SpeedLimitNotice.TTL_MS.milliseconds)
                if (_speedLimitNotifications.value == notice) {
                    _speedLimitNotifications.value = null
                }
            }
            SafeLog.w(
                "TransferDiagnostics",
                "TELEGRAM_SPEED_LIMIT direction=" +
                    (if (update.isUpload) "UPLOAD" else "DOWNLOAD") +
                    " atMs=${notice.receivedAtMs}" +
                    " activeUploadSessions=${uploadSessions.size}" +
                    " movingUploadSessions=" +
                    uploadSessions.values.count { it }
            )
            // Prove the limit's magnitude on device instead
            // of guessing it: TDLib exposes the expected
            // Premium speed-up as a read-only option.
            scope.launch {
                val optionName = if (update.isUpload) {
                    "premium_upload_speedup"
                } else {
                    "premium_download_speedup"
                }
                val speedup = runCatching {
                    send<TdApi.OptionValue>(TdApi.GetOption(optionName))
                }.getOrNull()
                val speedupValue = (speedup as? TdApi.OptionValueInteger)
                    ?.value
                com.drdisagree.teledrive.core.transfer
                    .UploadEvidenceRecorder.shared
                    .recordSpeedup(update.isUpload, speedupValue)
                // vc278: the banner shows the magnitude TDLib
                // itself reports, not a bare Premium claim.
                if (speedupValue != null &&
                    _speedLimitNotifications.value?.receivedAtMs ==
                    notice.receivedAtMs
                ) {
                    _speedLimitNotifications.value =
                        notice.copy(premiumSpeedup = speedupValue)
                }
                SafeLog.w(
                    "TransferDiagnostics",
                    "TELEGRAM_SPEED_LIMIT_SPEEDUP option=$optionName" +
                        " value=" + when (speedup) {
                            is TdApi.OptionValueInteger -> speedup.value
                            is TdApi.OptionValueBoolean -> speedup.value
                            else -> "unknown"
                        } + " " + com.drdisagree.teledrive.core.transfer
                        .UploadEvidenceRecorder.shared
                        .snapshot()
                        .summaryLine(System.currentTimeMillis())
                )
            }
        }
        if (update is TdApi.UpdateMessageSendSucceeded) {
            ownWrites.wroteCaption(update.message.id, update.message.content.captionText().orEmpty())
        }
        if (update is TdApi.UpdateMessageSendSucceeded ||
            update is TdApi.UpdateMessageSendFailed
        ) {
            sendTerminalUpdates.tryEmit(update)
        }
        updates.tryEmit(update)
        when (update) {
            is TdApi.UpdateAuthorizationState ->
                handleAuthorizationState(generation, update.authorizationState)

            is TdApi.UpdateConnectionState -> if (generation == clientGeneration) {
                _connectionState.value = when (update.state) {
                    is TdApi.ConnectionStateWaitingForNetwork ->
                        TelegramConnectionState.WAITING_FOR_NETWORK

                    is TdApi.ConnectionStateConnecting,
                    is TdApi.ConnectionStateConnectingToProxy -> TelegramConnectionState.CONNECTING

                    is TdApi.ConnectionStateUpdating -> TelegramConnectionState.UPDATING
                    else -> TelegramConnectionState.READY
                }
            }
        }
    }

    private fun handleAuthorizationState(generation: Int, state: TdApi.AuthorizationState) {
        SafeLog.d(TAG, "Auth state ${state::class.simpleName} gen=$generation/$clientGeneration")
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters ->
                scope.launch { sendTdlibParameters() }

            is TdApi.AuthorizationStateWaitPhoneNumber ->
                _authState.value = TelegramAuthState.WaitingForPhoneNumber

            is TdApi.AuthorizationStateWaitCode -> {
                val info = state.codeInfo
                _authState.value = TelegramAuthState.WaitingForCode(
                    phoneNumber = info.phoneNumber,
                    channel = info.type.toChannel(),
                    codeLength = info.type.codeLength(),
                    resendTimeoutSeconds = info.timeout
                )
            }

            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> {
                SafeLog.d(TAG, "QR login token refreshed")
                _authState.value = TelegramAuthState.WaitingForQrScan(state.link)
            }

            is TdApi.AuthorizationStateWaitEmailAddress ->
                _authState.value = TelegramAuthState.WaitingForEmailAddress

            is TdApi.AuthorizationStateWaitEmailCode -> {
                val info = state.codeInfo
                _authState.value = TelegramAuthState.WaitingForEmailCode(
                    emailPattern = info.emailAddressPattern,
                    codeLength = info.length.takeIf { it > 0 }
                )
            }

            is TdApi.AuthorizationStateWaitPassword ->
                _authState.value = TelegramAuthState.WaitingForPassword(
                    state.passwordHint?.takeIf { it.isNotEmpty() }
                )

            is TdApi.AuthorizationStateWaitRegistration ->
                _authState.value = TelegramAuthState.RegistrationRequired

            is TdApi.AuthorizationStateReady ->
                _authState.value = TelegramAuthState.Ready

            is TdApi.AuthorizationStateLoggingOut ->
                _authState.value = TelegramAuthState.LoggingOut

            is TdApi.AuthorizationStateClosing ->
                _authState.value = TelegramAuthState.Initializing

            is TdApi.AuthorizationStateClosed -> {
                if (generation == clientGeneration) {
                    client = null
                    parametersReady = false
                    _authState.value = TelegramAuthState.Closed
                }
            }

            else -> SafeLog.w(TAG, "Unhandled authorization state: ${state::class.simpleName}")
        }
    }

    private suspend fun sendTdlibParameters() {
        val creds = credentials ?: return
        var activeClient = client
        var waitedMs = 0
        while (activeClient == null && waitedMs < CLIENT_WAIT_LIMIT_MS) {
            delay(CLIENT_WAIT_STEP_MS.milliseconds)
            waitedMs += CLIENT_WAIT_STEP_MS.toInt()
            activeClient = client
        }
        if (activeClient == null) {
            _authState.value = TelegramAuthState.Failed("Telegram client did not start")
            return
        }
        val base = File(context.filesDir, "tdlib")
        val parameters = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = File(base, "db").absolutePath
            filesDirectory = File(base, "files").absolutePath
            databaseEncryptionKey = databaseKeyProvider.databaseKey()
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = creds.apiId
            apiHash = creds.apiHash
            systemLanguageCode = Locale.getDefault().toLanguageTag()
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = BuildConfig.VERSION_NAME
        }
        activeClient.send(parameters) { result ->
            if (result is TdApi.Error) {
                SafeLog.e(TAG, "SetTdlibParameters failed: ${result.code}")
                if (result.code == WRONG_DATABASE_KEY_CODE && !databaseDropped) {
                    databaseDropped = true
                    SafeLog.w(TAG, "Dropping a session database this device cannot open")
                    base.deleteRecursively()
                    scope.launch { sendTdlibParameters() }
                } else {
                    _authState.value = TelegramAuthState.Failed(result.message)
                }
            } else {
                parametersReady = true
                // vc281 (upstream watcher shape): seed the
                // network declaration silently. No forced
                // initial SetNetworkType — that reopens
                // every TDLib connection for a network that
                // never changed. Only a settled available/
                // lost change declares, after 10 s.
                scope.launch { seedNetworkDeclaration() }
            }
        }
    }


    /**
     * TDLib answers a queued request only when it reconnects, which can be never, so every request
     * has a deadline.
     */
    private suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T {
        val activeClient = client ?: throw TelegramException(500, "Telegram client not started")
        return sendVia(activeClient, function)
    }

    private suspend fun <T : TdApi.Object> sendVia(
        target: Client,
        function: TdApi.Function<T>
    ): T {
        return withTimeoutOrNull(REQUEST_TIMEOUT_MS.milliseconds) {
            suspendCancellableCoroutine { continuation ->
                target.send(function) { result ->
                    if (result is TdApi.Error) {
                        continuation.resumeWithException(
                            TelegramException.from(result.code, result.message)
                        )
                    } else {
                        @Suppress("UNCHECKED_CAST")
                        continuation.resume(result as T)
                    }
                }
            }
        } ?: throw TelegramException(
            REQUEST_TIMEOUT_CODE,
            "Telegram did not answer ${function::class.java.simpleName}"
        ).also { SafeLog.w(TAG, "Request timed out: ${function::class.java.simpleName}") }
    }

    override suspend fun countries(): List<Country> =
        send(TdApi.GetCountries()).countries
            .filterNot { it.isHidden }
            .flatMap { info ->
                info.callingCodes.map { code ->
                    Country(
                        isoCode = info.countryCode,
                        name = info.name,
                        callingCode = code
                    )
                }
            }
            .sortedBy { it.name }

    override suspend fun detectedCountryCode(): String? =
        send(TdApi.GetCountryCode()).text.takeIf { it.isNotBlank() }

    override suspend fun submitPhoneNumber(phoneNumber: String) {
        send(
            TdApi.SetAuthenticationPhoneNumber(
                phoneNumber,
                TdApi.PhoneNumberAuthenticationSettings()
            )
        )
    }

    override suspend fun requestQrCodeAuthentication() {
        send(TdApi.RequestQrCodeAuthentication(LongArray(0)))
    }

    /**
     * vc283: confirm the fast-upload second login from this
     * authorized session. The link is internal only: passed
     * straight to TDLib, never shown, logged, or deeplinked.
     */
    override suspend fun confirmQrCodeAuthentication(link: String): Boolean =
        runCatching {
            send(TdApi.ConfirmQrCodeAuthentication(link))
            true
        }.onFailure {
            SafeLog.w(TAG, "FAST_UPLOAD qr confirm failed")
        }.getOrDefault(false)

    override suspend fun restartAuthentication() {
        val current = credentials ?: return
        runCatching { send(TdApi.Close()) }
        withTimeoutOrNull(CLOSE_WAIT_LIMIT_MS.milliseconds) {
            _authState.first { it == TelegramAuthState.Closed }
        }
        clientMutex.withLock {
            client = null
            parametersReady = false
        }
        File(context.filesDir, "tdlib").deleteRecursively()
        start(current)
    }

    override suspend fun submitEmailAddress(email: String) {
        send(TdApi.SetAuthenticationEmailAddress(email))
    }

    override suspend fun submitEmailCode(code: String) {
        send(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code)))
    }

    override suspend fun submitCode(code: String) {
        send(TdApi.CheckAuthenticationCode(code))
    }

    override suspend fun submitPassword(password: String) {
        send(TdApi.CheckAuthenticationPassword(password))
    }

    override suspend fun resendCode() {
        send(TdApi.ResendAuthenticationCode(null))
    }

    /**
     * Signing out is local: a client that never started or a silent server must not leave the
     * account stuck.
     */
    override suspend fun logout() {
        // vc283 dual logout: the fast-upload second session must
        // not survive sign-out. Raw logout + wipe first, while the
        // account binding is still knowable.
        runCatching { fastUploadManager?.disableAndLogout() }
        runCatching { send(TdApi.LogOut()) }
            .onFailure { SafeLog.w(TAG, "Remote sign out failed, dropping session locally") }
        runCatching { send(TdApi.Close()) }
        withTimeoutOrNull(CLOSE_WAIT_LIMIT_MS.milliseconds) {
            _authState.first { it == TelegramAuthState.Closed }
        }
        clientMutex.withLock {
            client = null
            credentials = null
            _authState.value = TelegramAuthState.Closed
        }
        File(context.filesDir, "tdlib").deleteRecursively()
    }

    override suspend fun getCurrentUser(): TelegramUser {
        val user = send(TdApi.GetMe())
        return TelegramUser(
            id = user.id,
            firstName = user.firstName,
            lastName = user.lastName,
            username = user.usernames?.editableUsername?.takeIf { it.isNotEmpty() }
                ?: user.usernames?.activeUsernames?.firstOrNull(),
            phoneNumber = user.phoneNumber,
            isPremium = user.isPremium
        )
    }

    private val storageChatMutex = Mutex()

    /** Replaces every TDLib proxy, so one removed here cannot keep being used. */
    override suspend fun applyProxy(proxy: TelegramProxy?) {
        if (client == null) return
        awaitAuthorizedOrParameters()
        runCatching {
            val existing = send<TdApi.Proxies>(TdApi.GetProxies())
            existing.proxies.forEach { send<TdApi.Ok>(TdApi.RemoveProxy(it.id)) }
        }
        if (proxy == null) {
            runCatching { send<TdApi.Ok>(TdApi.DisableProxy()) }
            return
        }
        send<TdApi.Proxy>(
            TdApi.AddProxy(proxy.host, proxy.port, true, proxy.toTdType())
        )
    }

    override suspend fun testProxy(proxy: TelegramProxy) {
        val request = TdApi.TestProxy(
            proxy.host,
            proxy.port,
            proxy.toTdType(),
            PROXY_TEST_DC,
            PROXY_TEST_TIMEOUT_SECONDS
        )
        val active = client?.takeIf { parametersReady } ?: throw TelegramException(
            PROXY_NEEDS_CLIENT_CODE,
            "Telegram is not initialized yet"
        )
        awaitAuthorizedOrParameters()
        sendVia(active, request)
    }

    /**
     * TDLib keeps its existing sockets; re-declaring the network type forces them through the new
     * route.
     */
    override suspend fun reconnect() {
        if (client == null || !parametersReady) return
        // Forced declaration (proxy change forces a fresh
        // route; vc281 removed the forced start one). Records
        // the declaration in the policy so the callback
        // stays quiet until a real settled change.
        networkTypeMutex.withLock {
            val (kind, key) = currentNetworkKindAndKey()
            networkDeclarationPolicy.declareNow(kind, key)
            declareNetworkTypeLocked(kind, "forced")
        }
    }

    /** vc281: record the starting network without declaring it. */
    private suspend fun seedNetworkDeclaration() {
        if (client == null || !parametersReady) return
        networkTypeMutex.withLock {
            val (kind, key) = currentNetworkKindAndKey()
            networkDeclarationPolicy.observe(
                kind, key, System.currentTimeMillis()
            )
            lastDeclaredNetworkType =
                kind.toTdNetworkType().javaClass.name
        }
    }

    /**
     * vc281 callback path (available/lost only): declares
     * only a change that stays true through the 10 s
     * settle window, so SetNetworkType cannot reopen
     * every TDLib connection (and kill in-flight upload
     * parts) for a network that never really changed.
     */
    private suspend fun declareNetworkTypeIfChanged() {
        if (client == null || !parametersReady) return
        networkTypeMutex.withLock {
            if (client == null || !parametersReady) return
            val (kind, key) = currentNetworkKindAndKey()
            val typeName = kind.toTdNetworkType().javaClass.name
            if (typeName == lastDeclaredNetworkType &&
                networkRecheckJob?.isActive != true
            ) {
                // Fast path only when no change is settling:
                // a same-type NEW network must still reach
                // the policy and declare once settled.
                val decision = networkDeclarationPolicy.observe(
                    kind, key, System.currentTimeMillis()
                )
                if (decision == NetworkDeclarationDecision.Suppress) {
                    logNetworkSuppressed(kind, key)
                    return
                }
                handleNetworkDecision(decision, kind)
                return
            }
            val decision = networkDeclarationPolicy.observe(
                kind, key, System.currentTimeMillis()
            )
            handleNetworkDecision(decision, kind)
        }
    }

    /** Caller holds [networkTypeMutex]. */
    private suspend fun handleNetworkDecision(
        decision: NetworkDeclarationDecision,
        kind: DeclaredNetworkKind
    ) {
        when (decision) {
            NetworkDeclarationDecision.Declare -> {
                networkRecheckJob?.cancel()
                declareNetworkTypeLocked(kind, "settled-change")
            }
            NetworkDeclarationDecision.Suppress -> {
                networkRecheckJob?.cancel()
                logNetworkSuppressed(kind, null)
            }
            is NetworkDeclarationDecision.Wait -> {
                // Re-observe once the change has had time to
                // settle; a flip back before then cancels
                // this through the Suppress path above.
                networkRecheckJob?.cancel()
                networkRecheckJob = scope.launch {
                    delay(decision.remainingMs.milliseconds)
                    declareNetworkTypeIfChanged()
                }
                SafeLog.d(
                    "TransferDiagnostics",
                    "NETWORK_TYPE_SETTLING kind=$kind" +
                        " remainingMs=${decision.remainingMs}" +
                        " atMs=${System.currentTimeMillis()}"
                )
            }
        }
    }

    private fun logNetworkSuppressed(
        kind: DeclaredNetworkKind,
        key: String?
    ) {
        SafeLog.d(
            "TransferDiagnostics",
            "NETWORK_TYPE_SUPPRESSED kind=$kind key=$key" +
                " declared=$lastDeclaredNetworkType" +
                " atMs=${System.currentTimeMillis()}"
        )
    }

    /** Caller holds [networkTypeMutex]. */
    private suspend fun declareNetworkTypeLocked(
        kind: DeclaredNetworkKind,
        reason: String
    ) {
        val type = kind.toTdNetworkType()
        runCatching { send<TdApi.Ok>(TdApi.SetNetworkType(type)) }
            .onSuccess {
                lastDeclaredNetworkType = type.javaClass.name
                com.drdisagree.teledrive.core.transfer
                    .UploadEvidenceRecorder.shared
                    .recordNetworkDeclaration(System.currentTimeMillis())
                SafeLog.d(
                    "TransferDiagnostics",
                    "NETWORK_TYPE_DECLARED kind=$kind" +
                        " reason=$reason" +
                        " atMs=${System.currentTimeMillis()}" +
                        " activeUploadSessions=" +
                        uploadSessions.size
                )
            }
            .onFailure {
                // Guardian fix: reset marks a retry pending
                // (next observation declares), and a
                // scheduled recheck makes that retry happen
                // even if no network callback arrives. The
                // delay matches the settle window, so a
                // persistently failing declaration retries
                // at most once per settle, never in a loop.
                networkDeclarationPolicy.reset()
                networkRecheckJob?.cancel()
                networkRecheckJob = scope.launch {
                    delay(
                        NetworkTypeDeclarationPolicy.SETTLE_MS
                            .milliseconds
                    )
                    declareNetworkTypeIfChanged()
                }
                SafeLog.w(TAG, "Could not force a reconnect", it)
            }
    }

    private fun DeclaredNetworkKind.toTdNetworkType():
        TdApi.NetworkType = when (this) {
        DeclaredNetworkKind.WIFI -> TdApi.NetworkTypeWiFi()
        DeclaredNetworkKind.MOBILE -> TdApi.NetworkTypeMobile()
        DeclaredNetworkKind.OTHER -> TdApi.NetworkTypeOther()
        DeclaredNetworkKind.NONE -> TdApi.NetworkTypeNone()
    }

    /**
     * vc276 (Note 49) + vc277: declare the network type when
     * the DEFAULT network really changes (WiFi/mobile
     * switch), as TDLib requires, so its reconnect is not
     * delayed by a stale type mid-upload. Default-network
     * callback only: vc276's empty NetworkRequest matched
     * every network, so any network's available/lost event
     * recomputed the type from a possibly-transient
     * activeNetwork and declared the flip at once.
     */
    private fun registerNetworkCallback() {
        if (networkCallbackRegistered) return
        val manager =
            context.getSystemService(ConnectivityManager::class.java)
                ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        scope.launch {
                            declareNetworkTypeIfChanged()
                        }
                    }

                    override fun onLost(network: Network) {
                        scope.launch {
                            declareNetworkTypeIfChanged()
                        }
                    }
                }
            )
        }.onSuccess {
            // vc280: latch only once registration really
            // succeeded. Latching before the attempt meant
            // one failed registration (or a missing
            // ConnectivityManager) left the watcher dead
            // for the whole process: TDLib kept a stale
            // network type after every drop and uploads
            // stalled on dead sockets. A later start()
            // now retries registration.
            networkCallbackRegistered = true
        }.onFailure {
            SafeLog.w(TAG, "Network callback registration failed", it)
        }
    }

    /**
     * The default network's kind plus a stable identity key
     * (its handle), so a same-type switch to a different
     * network is still a change worth declaring once
     * settled, while churn on the same network is not.
     */
    private fun currentNetworkKindAndKey():
        Pair<DeclaredNetworkKind, String?> {
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return DeclaredNetworkKind.OTHER to null
        val network = manager.activeNetwork
            ?: return DeclaredNetworkKind.NONE to null
        val capabilities = manager.getNetworkCapabilities(network)
            ?: return DeclaredNetworkKind.NONE to null
        val kind = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                DeclaredNetworkKind.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                DeclaredNetworkKind.MOBILE
            else -> DeclaredNetworkKind.OTHER
        }
        return kind to network.networkHandle.toString()
    }

    private fun TelegramProxy.toTdType(): TdApi.ProxyType = when (type) {
        TelegramProxyType.SOCKS5 -> TdApi.ProxyTypeSocks5(username.orEmpty(), password.orEmpty())
        TelegramProxyType.MTPROTO -> TdApi.ProxyTypeMtproto(mtprotoSecret(secret.orEmpty()))
        TelegramProxyType.HTTP ->
            TdApi.ProxyTypeHttp(username.orEmpty(), password.orEmpty(), false)
    }

    /**
     * Shared links carry base64url secrets while TDLib expects hex, so anything not hex is
     * re-encoded.
     */
    private fun mtprotoSecret(raw: String): String {
        val secret = raw.trim()
        val isHex = secret.isNotEmpty() &&
                secret.length % 2 == 0 &&
                secret.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (isHex) return secret.lowercase()
        return runCatching {
            Base64.decode(secret, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault(secret)
    }

    /**
     * Proxy calls are accepted before sign in, since without a route there is nothing to sign in
     * through.
     */
    private suspend fun awaitAuthorizedOrParameters() {
        if (_authState.value == TelegramAuthState.Ready) return
        withTimeoutOrNull(PROXY_READY_WAIT_MS.milliseconds) {
            authState.first { it != TelegramAuthState.Initializing }
        }
    }

    override suspend fun getLimits(): TelegramLimits =
        TelegramLimits.forPremium(getCurrentUser().isPremium)

    override suspend fun ensureStorageChat(knownChatId: Long?): Long =
        storageChatMutex.withLock {
            awaitAuthorized()
            knownChatId?.let { candidate ->
                if (isStorageChat(candidate)) {
                    runCatching {
                        val chat = send<TdApi.Chat>(TdApi.GetChat(candidate))
                        SafeLog.d(TAG, "Using drive '${chat.title}' #$candidate")
                    }
                    return@withLock candidate
                }
            }
            repeat(DISCOVERY_ATTEMPTS) { attempt ->
                findStorageChat()?.let { return@withLock it }
                if (attempt < DISCOVERY_ATTEMPTS - 1) delay(DISCOVERY_RETRY_MS.milliseconds)
            }
            val chat = send(
                TdApi.CreateNewSupergroupChat(
                    STORAGE_CHAT_TITLE,
                    false,
                    true,
                    STORAGE_CHAT_MARKER,
                    null,
                    0,
                    false
                )
            )
            SafeLog.d(TAG, "Created a new storage channel")
            chat.id
        }

    override suspend fun createStorageChannel(label: String): StorageChannel {
        awaitAuthorized()
        val title = driveTitle(label)
        val chat = send(
            TdApi.CreateNewSupergroupChat(
                title,
                false,
                true,
                STORAGE_CHAT_MARKER,
                null,
                0,
                false
            )
        )
        SafeLog.d(TAG, "Created an additional storage channel")
        return StorageChannel(chatId = chat.id, title = title, documentCount = 0)
    }

    override suspend fun createBackupChannel(title: String): StorageChannel {
        awaitAuthorized()
        // Exact title, and the backup marker instead of the storage
        // marker: a backup channel must never be discovered as a drive,
        // but listAdoptableBackupChannels finds it by this description.
        val chat = send(
            TdApi.CreateNewSupergroupChat(
                title,
                false,
                true,
                BACKUP_CHAT_MARKER,
                null,
                0,
                false
            )
        )
        SafeLog.d(TAG, "Created a backup channel")
        return StorageChannel(chatId = chat.id, title = title, documentCount = 0)
    }

    override suspend fun editDocument(
        chatId: Long,
        messageId: Long,
        localPath: String,
        caption: String
    ): RemoteDocument {
        awaitAuthorized()
        val edited = paced {
            send<TdApi.Message>(
                TdApi.EditMessageMedia(
                    chatId,
                    messageId,
                    null,
                    TdApi.InputMessageDocument(
                        TdApi.InputFileLocal(localPath),
                        null,
                        true,
                        TdApi.FormattedText(caption, emptyArray())
                    )
                )
            )
        }
        return edited.toRemoteDocument()
            ?: throw TelegramException(500, "Edited message is not a document")
    }

    override suspend fun linkPreview(url: String, withImage: Boolean): LinkMetadata? = runCatching {
        awaitAuthorized()
        val preview = send<TdApi.LinkPreview>(
            TdApi.GetLinkPreview(TdApi.FormattedText(url, emptyArray()), null)
        )
        LinkMetadata(
            url = url,
            siteName = preview.siteName.takeIf { it.isNotEmpty() },
            title = preview.title.takeIf { it.isNotEmpty() },
            description = preview.description?.text?.takeIf { it.isNotEmpty() },
            imagePath = if (withImage) previewImagePath(preview) else null
        )
    }.getOrNull()

    private suspend fun previewImagePath(preview: TdApi.LinkPreview): String? {
        val photo = when (val type = preview.type) {
            is TdApi.LinkPreviewTypeArticle -> type.photo
            is TdApi.LinkPreviewTypePhoto -> type.photo
            else -> null
        } ?: return null
        val size = photo.sizes.lastOrNull() ?: return null
        val local = size.photo.local
        if (local?.isDownloadingCompleted == true) return local.path
        val file = send<TdApi.File>(
            TdApi.DownloadFile(size.photo.id, PREVIEW_PRIORITY, 0, 0, true)
        )
        return file.local?.path?.takeIf { it.isNotEmpty() }
    }

    override suspend fun renameStorageChannel(chatId: Long, label: String): String {
        awaitAuthorized()
        val title = driveTitle(label)
        send<TdApi.Ok>(TdApi.SetChatTitle(chatId, title))
        return title
    }

    override suspend fun fetchChannelPhoto(chatId: Long): String? {
        awaitAuthorized()
        val chat = send<TdApi.Chat>(TdApi.GetChat(chatId))
        val photo = chat.photo?.small ?: return null
        photo.local?.path?.takeIf { it.isNotEmpty() && File(it).exists() }?.let { return it }
        val downloaded = send<TdApi.File>(
            TdApi.DownloadFile(photo.id, PHOTO_PRIORITY, 0, 0, true)
        )
        return downloaded.local?.path?.takeIf { it.isNotEmpty() && File(it).exists() }
    }

    override suspend fun chatExists(chatId: Long): Boolean? = try {
        awaitAuthorized()
        val chat = send<TdApi.Chat>(TdApi.GetChat(chatId))
        val type = chat.type as? TdApi.ChatTypeSupergroup
        if (type == null) {
            true
        } else {
            val status = send<TdApi.Supergroup>(TdApi.GetSupergroup(type.supergroupId)).status
            if (status is TdApi.ChatMemberStatusLeft || status is TdApi.ChatMemberStatusBanned) {
                false
            } else {
                send<TdApi.SupergroupFullInfo>(TdApi.GetSupergroupFullInfo(type.supergroupId))
                true
            }
        }
    } catch (e: TelegramException) {
        if (e.code == 400) false else null
    }

    override suspend fun deleteStorageChannel(chatId: Long) {
        awaitAuthorized()
        send<TdApi.Ok>(TdApi.DeleteChat(chatId))
        SafeLog.d(TAG, "Deleted a storage channel")
    }

    override suspend fun listBackupChannels(): List<BackupChannelInfo> {
        awaitAuthorized()
        return backupChannelCandidates()
            .mapNotNull { chatId -> backupChannelInfo(chatId) }
            .sortedBy { it.title }
            .also { SafeLog.d(TAG, "Found ${it.size} backup channels") }
    }

    override suspend fun listAdoptableBackupChannels(): List<BackupChannelInfo> {
        awaitAuthorized()
        return backupChannelCandidates()
            .mapNotNull { chatId -> backupChannelInfo(chatId, adoptable = true) }
            .sortedBy { it.title }
            .also { SafeLog.d(TAG, "Found ${it.size} adoptable backup channels") }
    }

    /**
     * Candidates for both backup listings: a "Backup" title search plus
     * every chat in the main and archive lists. The chat lists are what
     * find a `#teledrive-backup` channel whose title carries no "Backup"
     * for the search to hit.
     */
    private suspend fun backupChannelCandidates(): LinkedHashSet<Long> {
        val candidates = LinkedHashSet<Long>()
        runCatching { send(TdApi.SearchChats("Backup", CHAT_SEARCH_LIMIT)) }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        // vc251: server search too — a backup channel this account
        // administers but has not opened/synced locally (different
        // creator among the owner's accounts) may be absent from the
        // local chat list while still joined on the server.
        runCatching { send(TdApi.SearchChatsOnServer("Backup", CHAT_SEARCH_LIMIT)) }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        runCatching { send(TdApi.SearchChatsOnServer("TeleDrive", CHAT_SEARCH_LIMIT)) }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        for (chatList in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            loadEveryChat(chatList)
            runCatching { send(TdApi.GetChats(chatList, CHAT_LIST_LIMIT)) }
                .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        }
        return candidates
    }

    /**
     * [adoptable] false is leave-eligibility (see [listBackupChannels]):
     * backup title, another member and another administrator remain.
     * [adoptable] true is adoption discovery (see
     * [listAdoptableBackupChannels]): backup title OR the
     * `#teledrive-backup` description, private channel, creator or
     * administrator, no storage marker, and no member/administrator
     * count requirement. The channel check itself is shared: anything
     * that is not a channel is rejected before either rule runs.
     */
    private suspend fun backupChannelInfo(
        chatId: Long,
        adoptable: Boolean = false
    ): BackupChannelInfo? =
        runCatching {
            val chat = send<TdApi.Chat>(TdApi.GetChat(chatId))
            // Leave-eligibility needs the backup title, so it can reject
            // before the extra fetches; an adoptable channel may qualify
            // by its description alone, so that check waits for fullInfo.
            if (!adoptable && !isBackupChannelTitle(chat.title)) return@runCatching null
            val type = chat.type as? TdApi.ChatTypeSupergroup ?: return@runCatching null
            if (!type.isChannel) return@runCatching null
            val supergroup = send<TdApi.Supergroup>(TdApi.GetSupergroup(type.supergroupId))
            val fullInfo = send<TdApi.SupergroupFullInfo>(
                TdApi.GetSupergroupFullInfo(type.supergroupId)
            )
            val isCreator = supergroup.status is TdApi.ChatMemberStatusCreator
            val isCreatorOrAdministrator = isCreator ||
                supergroup.status is TdApi.ChatMemberStatusAdministrator
            // vc243 hardening: prove another ADMINISTRATOR remains, not
            // just another member. Fail closed: if the administrator
            // list cannot be read, the channel is not offered. Adoption
            // has no count requirement, so there the count is reported
            // as read (0 when unreadable) and never gates the result.
            val administratorCount = runCatching {
                send<TdApi.ChatAdministrators>(
                    TdApi.GetChatAdministrators(chatId)
                ).administrators.size
            }.getOrDefault(0)
            val hasStorageMarker = fullInfo.description.contains(STORAGE_CHAT_MARKER)
            val isPrivate = supergroup.usernames?.activeUsernames.isNullOrEmpty()
            val markedBackup = isBackupChannelTitle(chat.title) ||
                fullInfo.description.contains(BACKUP_CHAT_MARKER)
            // vc251: a marked backup this account cannot administer is
            // still reported (accessible=false) so it is listed as
            // needs-attention instead of silently missing. The leave
            // listing (adoptable=false) keeps its strict eligibility.
            val accessReason = when {
                !adoptable -> null
                !isCreatorOrAdministrator ->
                    "This account is not an administrator of this backup channel"
                !isPrivate -> "This backup channel is not private"
                else -> null
            }
            val eligible = if (adoptable) {
                markedBackup && !hasStorageMarker
            } else {
                backupChannelEligible(
                    title = chat.title,
                    hasStorageMarker = hasStorageMarker,
                    isChannel = true,
                    isPrivate = isPrivate,
                    isCreatorOrAdministrator = isCreatorOrAdministrator,
                    memberCount = fullInfo.memberCount,
                    administratorCount = administratorCount
                )
            }
            if (!eligible) {
                null
            } else {
                BackupChannelInfo(
                    chatId = chatId,
                    title = chat.title,
                    memberCount = fullInfo.memberCount,
                    isCreator = isCreator,
                    administratorCount = administratorCount,
                    accessible = accessReason == null,
                    accessReason = accessReason
                )
            }
        }.getOrNull()

    override suspend fun leaveBackupChannel(chatId: Long): Boolean {
        awaitAuthorized()
        // Re-verify at action time: a channel that stopped qualifying
        // (marker appeared, members left, title changed) is not touched.
        val info = backupChannelInfo(chatId) ?: return false
        SafeLog.d(TAG, "Leaving backup channel ${info.title} (${info.memberCount} members)")
        // Forget local history first (local-only: revoke=false deletes
        // nothing on the server), then leave. Other admins and the
        // channel itself stay exactly as they are. vc243: only ask
        // TDLib to forget history when the chat says it can be deleted
        // for self only; otherwise LeaveChat alone is the safe path
        // and the freed figure stays honest (measured, may be 0).
        val canForgetLocally = runCatching {
            send<TdApi.Chat>(TdApi.GetChat(chatId)).canBeDeletedOnlyForSelf
        }.getOrDefault(false)
        if (canForgetLocally) {
            runCatching {
                send<TdApi.Ok>(TdApi.DeleteChatHistory(chatId, true, false))
            }.onFailure {
                SafeLog.w(TAG, "Forgetting backup channel history failed", it)
            }
        }
        return runCatching {
            send<TdApi.Ok>(TdApi.LeaveChat(chatId))
            true
        }.onFailure {
            SafeLog.w(TAG, "Leaving backup channel failed", it)
        }.getOrDefault(false)
    }



    private fun driveTitle(label: String): String {
        val trimmed = label.trim()
            .removePrefix(STORAGE_CHAT_TITLE)
            .trim()
            .take(MAX_LABEL_LENGTH)
        return if (trimmed.isEmpty()) STORAGE_CHAT_TITLE else "$STORAGE_CHAT_TITLE $trimmed"
    }

    private fun isDriveTitle(title: String): Boolean =
        title == STORAGE_CHAT_TITLE || title.startsWith("$STORAGE_CHAT_TITLE ")

    private suspend fun awaitAuthorized() {
        if (_authState.value == TelegramAuthState.Ready) return
        withTimeoutOrNull(AUTH_WAIT_MS.milliseconds) {
            authState.first { it == TelegramAuthState.Ready }
        }
    }

    /**
     * Also adopts an own private channel with the drive title whose description never took, and
     * writes the marker back.
     */
    override suspend fun listStorageChannels(knownChatIds: List<Long>): List<StorageChannel> {
        awaitAuthorized()

        val known = validateCandidates(knownChatIds.toSet())
        val knownIds = known.map { it.chatId }.toSet()

        val candidates = LinkedHashSet<Long>()
        runCatching { send(TdApi.SearchChatsOnServer(STORAGE_CHAT_TITLE, CHAT_SEARCH_LIMIT)) }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        for (chatList in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            loadEveryChat(chatList)
            runCatching { send(TdApi.GetChats(chatList, CHAT_LIST_LIMIT)) }
                .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        }
        val discovered = validateCandidates(
            candidates.filterNot { it in knownIds }.toSet()
        )
        return (known + discovered)
            .sortedByDescending { it.documentCount }
            .also { found ->
                SafeLog.d(TAG, "Discovered ${found.size} drives, ${known.size} already known")
            }
    }

    private suspend fun validateCandidates(candidates: Set<Long>): List<StorageChannel> =
        candidates.mapNotNull { chatId ->
            runCatching {
                val chat = send<TdApi.Chat>(TdApi.GetChat(chatId))
                val type = chat.type as? TdApi.ChatTypeSupergroup ?: return@runCatching null
                if (!type.isChannel || !isDriveTitle(chat.title) || isBackupChannelTitle(chat.title)) return@runCatching null
                if (!isOwnPrivateChannel(type.supergroupId)) return@runCatching null
                StorageChannel(
                    chatId = chatId,
                    title = chat.title,
                    photoPath = chat.photo?.small?.local?.path?.takeIf { it.isNotEmpty() },
                    documentCount = documentCount(chatId)
                )
            }.getOrNull()
        }

    /** User files only: the folder state and key backup documents are not counted. */
    private suspend fun documentCount(chatId: Long): Int = runCatching {
        val total = searchCount(chatId, "")
        val internal = INTERNAL_DOCUMENT_NAMES.sumOf { name -> searchCount(chatId, name) }
        (total - internal).coerceAtLeast(0)
    }.getOrDefault(0)

    private suspend fun searchCount(chatId: Long, query: String): Int = send(
        TdApi.SearchChatMessages(
            chatId,
            null,
            query,
            null,
            0,
            0,
            1,
            TdApi.SearchMessagesFilterDocument()
        )
    ).totalCount

    private suspend fun isStorageChat(chatId: Long): Boolean = runCatching {
        val chat = send(TdApi.GetChat(chatId))
        SafeLog.d(TAG, "Validating stored storage chat")
        val type = chat.type as? TdApi.ChatTypeSupergroup ?: return@runCatching false
        if (!type.isChannel) return@runCatching false
        val fullInfo = send(TdApi.GetSupergroupFullInfo(type.supergroupId))
        if (fullInfo.description.contains(STORAGE_CHAT_MARKER)) return@runCatching true
        if (!isDriveTitle(chat.title)) return@runCatching false
        if (!isOwnPrivateChannel(type.supergroupId)) return@runCatching false
        writeMarker(chatId, fullInfo.description)
        true
    }.onFailure { SafeLog.d(TAG, "Stored storage chat rejected: ${it.message}") }
        .getOrDefault(false)

    private suspend fun isOwnPrivateChannel(supergroupId: Long): Boolean = runCatching {
        val supergroup = send(TdApi.GetSupergroup(supergroupId))
        supergroup.status is TdApi.ChatMemberStatusCreator &&
                supergroup.usernames?.activeUsernames.isNullOrEmpty()
    }.getOrDefault(false)

    private suspend fun writeMarker(chatId: Long, description: String) {
        if (description.contains(STORAGE_CHAT_MARKER)) return
        val updated = if (description.isBlank()) {
            STORAGE_CHAT_MARKER
        } else {
            description + MARKER_SEPARATOR + STORAGE_CHAT_MARKER
        }
        runCatching { send(TdApi.SetChatDescription(chatId, updated)) }
            .onSuccess { SafeLog.d(TAG, "Restored storage marker on existing channel") }
            .onFailure { SafeLog.w(TAG, "Could not restore storage marker", it) }
    }

    /**
     * Server search finds the channel before the local chat list has synced, as happens right after
     * sign in.
     */
    private suspend fun findStorageChat(): Long? {
        val candidates = LinkedHashSet<Long>()

        runCatching { send(TdApi.SearchChatsOnServer(STORAGE_CHAT_TITLE, CHAT_SEARCH_LIMIT)) }
            .onFailure { SafeLog.d(TAG, "Server chat search failed: ${it.message}") }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        runCatching { send(TdApi.SearchChats(STORAGE_CHAT_TITLE, CHAT_SEARCH_LIMIT)) }
            .onFailure { SafeLog.d(TAG, "Local chat search failed: ${it.message}") }
            .getOrNull()?.chatIds?.forEach { candidates.add(it) }

        matchStorageChat(candidates)?.let { return it }

        for (chatList in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            loadEveryChat(chatList)
            runCatching { send(TdApi.GetChats(chatList, CHAT_LIST_LIMIT)) }
                .onFailure { SafeLog.d(TAG, "Chat list read failed: ${it.message}") }
                .getOrNull()?.chatIds?.forEach { candidates.add(it) }
        }
        SafeLog.d(TAG, "Storage chat scan checked ${candidates.size} chats")
        return matchStorageChat(candidates) ?: adoptStorageChat(candidates)
    }

    /**
     * Filtering by title first keeps full info requests to a handful, instead of hundreds that
     * would trip flood limits.
     */
    private suspend fun matchStorageChat(chatIds: Collection<Long>): Long? {
        val titled = chatIds.mapNotNull { chatId ->
            runCatching {
                val chat = send(TdApi.GetChat(chatId))
                val type = chat.type as? TdApi.ChatTypeSupergroup ?: return@runCatching null
                if (!type.isChannel || chat.title != STORAGE_CHAT_TITLE) {
                    null
                } else {
                    chatId to type.supergroupId
                }
            }.getOrNull()
        }
        if (titled.isEmpty()) return null
        SafeLog.d(TAG, "Found ${titled.size} channels named like the drive")

        val marked = titled.filter { (_, supergroupId) -> hasStorageMarker(supergroupId) }
        val usable = marked.ifEmpty {
            titled.filter { (_, supergroupId) -> isOwnPrivateChannel(supergroupId) }
        }
        val chosen = usable.minByOrNull { it.second } ?: return null
        if (marked.isEmpty()) {
            val fullInfo = runCatching { send(TdApi.GetSupergroupFullInfo(chosen.second)) }
                .getOrNull()
            writeMarker(chosen.first, fullInfo?.description.orEmpty())
        }
        return chosen.first
    }

    private suspend fun hasStorageMarker(supergroupId: Long): Boolean = runCatching {
        send(TdApi.GetSupergroupFullInfo(supergroupId)).description
            .contains(STORAGE_CHAT_MARKER)
    }.onFailure { SafeLog.d(TAG, "Channel description unavailable: ${it.message}") }
        .getOrDefault(false)

    /**
     * TDLib loads pages in the background and answers 404 once done, so each page needs a moment to
     * land.
     */
    private suspend fun loadEveryChat(chatList: TdApi.ChatList) {
        var page = 0
        while (page++ < MAX_CHAT_LIST_PAGES) {
            val loaded = runCatching { send(TdApi.LoadChats(chatList, CHAT_LIST_PAGE)) }
            if (loaded.isFailure) {
                SafeLog.d(TAG, "Chat list page $page ended: ${loaded.exceptionOrNull()?.message}")
                return
            }
            delay(CHAT_LIST_SETTLE_MS.milliseconds)
        }
    }

    /** Only an own private channel with the drive title is adopted. */
    private suspend fun adoptStorageChat(chatIds: Collection<Long>): Long? {
        for (chatId in chatIds) {
            val adopted = runCatching {
                val chat = send(TdApi.GetChat(chatId))
                if (chat.title != STORAGE_CHAT_TITLE) return@runCatching null
                val type = chat.type as? TdApi.ChatTypeSupergroup ?: return@runCatching null
                if (!type.isChannel) return@runCatching null
                if (!isOwnPrivateChannel(type.supergroupId)) return@runCatching null
                val fullInfo = send(TdApi.GetSupergroupFullInfo(type.supergroupId))
                writeMarker(chatId, fullInfo.description)
                SafeLog.d(TAG, "Adopted existing storage channel")
                chatId
            }.getOrNull()
            if (adopted != null) return adopted
        }
        return null
    }

    override fun uploadDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String,
        thumbnailPath: String?
    ): Flow<TelegramUploadEvent> = flow {
        // vc283: fast lane first when enabled/eligible; any
        // pre-sendMedia decline falls back to the untouched TDLib
        // direct-send path below. Internal uploads never fast-lane.
        val manager = fastUploadManager
        var fastEvents: Flow<TelegramUploadEvent>? = null
        if (manager != null) {
            val host = FastUploadManager.Host(
                confirmQr = { link -> confirmQrCodeAuthentication(link) },
                currentUserId = {
                    runCatching { getCurrentUser().id }.getOrNull()
                },
                getDocument = { c, m -> getDocument(c, m) },
                isPremium = {
                    runCatching { getCurrentUser().isPremium }
                        .getOrDefault(false)
                }
            )
            // vc284: engagement named before bytes. Setup emits
            // ENABLING route + stage per QR attempt; the verdict
            // emits FAST:<lanes> or NORMAL:<plain code>, which
            // the executor persists on the row.
            when (val result = manager.tryUpload(
                host, chatId, localPath, fileName, mimeType, caption,
                onEnabling = { attempt ->
                    emit(
                        TelegramUploadEvent.Route(
                            FastUploadProof.ROUTE_ENABLING
                        )
                    )
                    emit(
                        TelegramUploadEvent.Waiting(
                            UploadWaitReason.EnablingFastUpload(attempt)
                        )
                    )
                }
            )) {
                is FastUploadManager.Result.Fast -> {
                    // vc286: no FAST marker here. It is emitted
                    // by the manager only after lane sockets are
                    // live, naming the actual live lane count;
                    // a decline before that flips to Normal.
                    fastEvents = result.events
                }
                is FastUploadManager.Result.UseTdlib -> {
                    SafeLog.w(TAG, "FAST_UPLOAD tdlib path: ${result.reason}")
                    emit(
                        TelegramUploadEvent.Route(
                            FastUploadProof.routeNormal(result.reason)
                        )
                    )
                }
            }
        }
        if (fastEvents != null) {
            try {
                fastEvents.collect { emit(it) }
                return@flow
            } catch (fallback: FastUploadFallbackException) {
                SafeLog.w(TAG, "FAST_UPLOAD fallback: ${fallback.message}")
                // Marker flips to Normal with the plain reason
                // before TDLib restarts from byte zero. vc287:
                // keep the native ERROR code; vc286 cut it at
                // the first colon and every native decline
                // rendered the generic "fast lane did not run".
                emit(
                    TelegramUploadEvent.Route(
                        FastUploadProof.routeNormal(
                            FastUploadProof.fallbackRouteCode(
                                fallback.reason
                            )
                        )
                    )
                )
            }
        }
        uploadDocumentImpl(
            chatId, localPath, fileName, mimeType, caption,
            thumbnailPath, internal = false
        ).collect { emit(it) }
    }

    override fun uploadInternalDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): Flow<TelegramUploadEvent> = uploadDocumentImpl(
        chatId, localPath, fileName, mimeType, caption,
        thumbnailPath = null, internal = true
    )

    private fun uploadDocumentImpl(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String,
        thumbnailPath: String?,
        internal: Boolean
    ): Flow<TelegramUploadEvent> = callbackFlow<TelegramUploadEvent> {
        // vc281 (Android original = source of truth):
        // direct send, exactly the upstream shape — the
        // local file rides inside SendMessage
        // (InputFileLocal) and TDLib moves the bytes as
        // part of sending that one message. No preliminary
        // lane, no size-band priority, no second request
        // competing with the send. The vc273 hang defects
        // stay designed out by UploadSessionMatcher:
        // terminal/progress updates are buffered and
        // replayed after registration (no dropped
        // completion), one inbox coroutine owns the
        // matcher, and the executor stall watchdog bounds
        // every wait.
        val thumbnail = thumbnailPath?.let {
            TdApi.InputThumbnail(TdApi.InputFileLocal(it), THUMBNAIL_EDGE, THUMBNAIL_EDGE)
        }
        val matcher = UploadSessionMatcher<RemoteDocument?>(chatId)
        val inbox = Channel<UploadMatcherEvent<RemoteDocument?>>(
            Channel.UNLIMITED
        )
        val subscribed = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Unit>()

        // Guardian fix: the session (consumer, collector and
        // the issuing driver) lives in its OWN scope, not the
        // flow scope. Cancelling the flow sends CancelRequested
        // through the matcher and keeps the consumer/collector
        // alive to execute DeleteLanded; a SendMessage
        // still in flight at cancel time still
        // registers, and the matcher cancels/deletes the late
        // registration instead of orphaning/duplicating it.
        val sessionScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default
        )
        val finished =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val cancelRequested =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val sentMessageId =
            java.util.concurrent.atomic.AtomicLong(0L)
        val sentFileId =
            java.util.concurrent.atomic.AtomicInteger(-1)
        val lastUploadedBytes =
            java.util.concurrent.atomic.AtomicLong(0L)
        var progressLogged = false
        val sessionKey = Any()
        uploadSessions[sessionKey] = false

        fun aheadCount(): Int =
            uploadSessions.entries.count { it.key !== sessionKey && it.value }

        val consumer = sessionScope.launch {
            for (event in inbox) {
                for (effect in matcher.onEvent(event)) {
                    when (effect) {
                        is UploadMatcherEffect.Progress -> {
                            lastUploadedBytes.set(effect.transferredBytes)
                            if (effect.transferredBytes > 0L) {
                                uploadSessions[sessionKey] = true
                            }
                            if (!progressLogged &&
                                effect.transferredBytes > 0L
                            ) {
                                progressLogged = true
                                SafeLog.d(
                                    TAG,
                                    "Upload progress started: " +
                                        "file=$fileName " +
                                        "uploaded=${effect.transferredBytes} " +
                                        "total=${effect.totalBytes}"
                                )
                            }
                            trySend(
                                TelegramUploadEvent.Progress(
                                    effect.transferredBytes,
                                    effect.totalBytes
                                )
                            )
                        }
                        is UploadMatcherEffect.Ready -> ready.complete(Unit)
                        is UploadMatcherEffect.Completed -> {
                            finished.set(true)
                            val document = effect.payload
                            if (document != null) {
                                SafeLog.d(
                                    TAG,
                                    "Upload completed: file=$fileName " +
                                        "messageId=${document.messageId}"
                                )
                                trySend(
                                    TelegramUploadEvent.Completed(document)
                                )
                                close()
                            } else {
                                SafeLog.w(
                                    TAG,
                                    "Upload failed: file=$fileName sent " +
                                        "message is not a document"
                                )
                                close(
                                    TelegramException(
                                        500, "Sent message is not a document"
                                    )
                                )
                            }
                        }
                        is UploadMatcherEffect.Failed -> {
                            finished.set(true)
                            SafeLog.w(
                                TAG,
                                "Upload send failed: file=$fileName " +
                                    "error=${effect.code}: ${effect.message}"
                            )
                            close(
                                TelegramException.from(
                                    effect.code, effect.message
                                )
                            )
                        }
                        is UploadMatcherEffect.CancelFile -> {
                            // Direct send: cancelling the file
                            // means deleting its pending
                            // message. If SendMessage has not
                            // returned yet, the late
                            // MessageRegistered deletes it.
                            val pendingId = sentMessageId.get()
                            if (pendingId != 0L) {
                                client?.send(
                                    TdApi.DeleteMessages(
                                        chatId,
                                        longArrayOf(pendingId),
                                        true
                                    )
                                ) { }
                            }
                        }
                        is UploadMatcherEffect.DeleteMessage ->
                            client?.send(
                                TdApi.DeleteMessages(
                                    chatId,
                                    longArrayOf(effect.messageId),
                                    true
                                )
                            ) { }
                        is UploadMatcherEffect.DeleteLanded ->
                            client?.send(
                                TdApi.DeleteMessages(
                                    chatId,
                                    longArrayOf(effect.messageId),
                                    true
                                )
                            ) { }
                        is UploadMatcherEffect.Canceled -> {
                            finished.set(true)
                            cancelRequested.set(true)
                            // Wake anything parked on ready so it
                            // reaches its cancel
                            // check instead of hanging.
                            ready.complete(Unit)
                            close()
                        }
                    }
                }
            }
        }

        // vc280: terminal updates collected from their own
        // flow (never dropped under progress flood); both
        // subscriptions must land before the driver issues
        // anything, so no completion can precede listening.
        val terminalSubscribed = CompletableDeferred<Unit>()
        val terminalCollector = sessionScope.launch {
            sendTerminalUpdates
                .onSubscription { terminalSubscribed.complete(Unit) }
                .collect { update ->
                    when (update) {
                        is TdApi.UpdateMessageSendSucceeded ->
                            inbox.trySend(
                                UploadMatcherEvent.SendSucceeded(
                                    chatId = update.message.chatId,
                                    oldMessageId = update.oldMessageId,
                                    newMessageId = update.message.id,
                                    payload =
                                        update.message.toRemoteDocument()
                                )
                            )
                        is TdApi.UpdateMessageSendFailed ->
                            inbox.trySend(
                                UploadMatcherEvent.SendFailed(
                                    chatId = update.message.chatId,
                                    oldMessageId = update.oldMessageId,
                                    code = update.error.code,
                                    message = update.error.message
                                )
                            )
                        else -> Unit
                    }
                }
        }
        val collector = sessionScope.launch {
            updates.onSubscription { subscribed.complete(Unit) }
                .collect { update ->
                    when (update) {
                        is TdApi.UpdateFile -> {
                            val total = update.file.size
                                .takeIf { it > 0 }
                                ?: update.file.expectedSize
                            inbox.trySend(
                                UploadMatcherEvent.FileProgress(
                                    fileId = update.file.id,
                                    uploadedBytes =
                                        update.file.remote
                                            ?.uploadedSize ?: 0L,
                                    totalBytes = total,
                                    isUploadingCompleted =
                                        update.file.remote
                                            ?.isUploadingCompleted == true
                                )
                            )
                        }
                        // Terminal updates arrive on
                        // sendTerminalUpdates (vc280).
                        else -> Unit
                    }
                }
        }

        // vc275: while bytes are not moving, name the wait from
        // what the app actually knows (connection state, how many
        // other uploads are moving first). A changed reason is
        // life for the watchdog; the same reason is not.
        val waitReporter = sessionScope.launch {
            var lastReason: UploadWaitReason? = null
            while (!ready.isCompleted && lastUploadedBytes.get() == 0L) {
                val reason: UploadWaitReason =
                    if (_connectionState.value !=
                        TelegramConnectionState.READY
                    ) {
                        UploadWaitReason.Connecting
                    } else {
                        UploadWaitReason.QueuedInTelegram(aheadCount())
                    }
                if (reason != lastReason) {
                    lastReason = reason
                    trySend(TelegramUploadEvent.Waiting(reason))
                }
                delay(5_000L.milliseconds)
            }
        }

        // vc275: if progress goes quiet near full size, recheck
        // the file once in a while so a sparse final UpdateFile
        // cannot strand readiness (Defect B family).
        val rechecker = sessionScope.launch {
            while (!ready.isCompleted) {
                delay(30_000L.milliseconds)
                val fileId = sentFileId.get().takeIf { it >= 0 } ?: continue
                if (ready.isCompleted) break
                val current = runCatching {
                    send(TdApi.GetFile(fileId))
                }.getOrNull() ?: continue
                inbox.trySend(
                    UploadMatcherEvent.FileProgress(
                        fileId = current.id,
                        uploadedBytes =
                            current.remote?.uploadedSize ?: 0L,
                        totalBytes = current.size.takeIf { it > 0 }
                            ?: current.expectedSize,
                        isUploadingCompleted =
                            current.remote?.isUploadingCompleted == true
                    )
                )
            }
        }

        val driver = sessionScope.launch {
            try {
                subscribed.await()
                terminalSubscribed.await()
                val sizeBytes = runCatching { File(localPath).length() }
                    .getOrDefault(-1L)
                SafeLog.d(
                    TAG,
                    "Upload issued: chatId=$chatId file=$fileName " +
                        "size=$sizeBytes mime=$mimeType " +
                        "internal=$internal directSend=true " +
                        "connection=${_connectionState.value} " +
                        "ahead=${aheadCount()}"
                )
                if (cancelRequested.get()) return@launch
                // vc281: upstream Android direct send. The
                // local file is the message content; TDLib
                // uploads it as part of sending this one
                // message (newer upstream carries an
                // ownSend sendingId in MessageSendOptions;
                // the tree in hand sends plain, and the
                // matcher correlates by pending message id
                // either way). Internal decoration takes
                // the same path — it defers behind the user
                // outgoing lane before it ever gets here,
                // so it needs no priority of its own.
                val content = TdApi.InputMessageDocument(
                    TdApi.InputFileLocal(localPath),
                    thumbnail,
                    true,
                    TdApi.FormattedText(caption, emptyArray())
                )
                val floodSeconds = pacer.floodWaitSeconds
                if (floodSeconds > 0) {
                    trySend(
                        TelegramUploadEvent.Waiting(
                            UploadWaitReason.FloodWait(
                                floodSeconds.toLong()
                            )
                        )
                    )
                }
                val pending: TdApi.Message = paced {
                    send(
                        TdApi.SendMessage(
                            chatId, null, null, null, null, content
                        )
                    )
                }
                sentMessageId.set(pending.id)
                val pendingFileId =
                    (pending.content as? TdApi.MessageDocument)
                        ?.document?.document?.id
                if (pendingFileId != null) {
                    sentFileId.set(pendingFileId)
                    inbox.trySend(
                        UploadMatcherEvent.FileRegistered(
                            pendingFileId, sizeBytes
                        )
                    )
                }
                trySend(TelegramUploadEvent.Started(pending.id))
                // Registration is just another inbox event:
                // a terminal update that already arrived is
                // replayed by the matcher.
                inbox.trySend(
                    UploadMatcherEvent.MessageRegistered(pending.id)
                )
                SafeLog.d(
                    TAG,
                    "Upload send accepted: file=$fileName " +
                        "messageId=${pending.id} " +
                        "sendingState=" +
                        "${pending.sendingState?.javaClass?.simpleName ?: "sent"} " +
                        "tdlibFileId=${sentFileId.get()}"
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: TelegramException) {
                if (!finished.get()) close(error)
            }
        }
        @Suppress("UNUSED_EXPRESSION") driver

        awaitClose {
            uploadSessions.remove(sessionKey)
            waitReporter.cancel()
            rechecker.cancel()
            if (!finished.get()) {
                // Real cancel path: through the matcher, with
                // the consumer/collector kept alive so a late
                // registration or landed success is deleted.
                cancelRequested.set(true)
                inbox.trySend(UploadMatcherEvent.CancelRequested)
                sessionScope.launch {
                    delay(60_000L.milliseconds)
                    terminalCollector.cancel()
                    collector.cancel()
                    consumer.cancel()
                    inbox.close()
                    sessionScope.cancel()
                }
            } else {
                terminalCollector.cancel()
                collector.cancel()
                consumer.cancel()
                inbox.close()
                sessionScope.cancel()
            }
        }
    // vc276 (Note 49): progress is state, not events. A
    // conflated buffer keeps only the latest bytes, so a slow
    // executor collector can lag but never freeze-then-jump
    // from dropped progress. Terminal effects are emitted
    // last by the matcher, so conflation cannot eat them.
    }.buffer(capacity = Channel.CONFLATED)

    override suspend fun copyDocument(
        chatId: Long,
        remoteFileId: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): RemoteDocument {
        val content = TdApi.InputMessageDocument(
            TdApi.InputFileRemote(remoteFileId),
            null,
            false,
            TdApi.FormattedText(caption, emptyArray())
        )
        val subscribed = CompletableDeferred<Unit>()
        val pendingMessageId = CompletableDeferred<Long>()

        val sent = coroutineScope {
            val outcome = async {
                withTimeoutOrNull(COPY_TIMEOUT_MS.milliseconds) {
                    updates.onSubscription { subscribed.complete(Unit) }.first { update ->
                        val pendingId = pendingMessageId.await()
                        (update is TdApi.UpdateMessageSendSucceeded &&
                                update.oldMessageId == pendingId) ||
                                (update is TdApi.UpdateMessageSendFailed &&
                                        update.oldMessageId == pendingId)
                    }
                }
            }
            subscribed.await()
            val pending: TdApi.Message =
                paced { send(TdApi.SendMessage(chatId, null, null, null, null, content)) }
            pendingMessageId.complete(pending.id)
            outcome.await() ?: pending
        }
        return when (sent) {
            is TdApi.UpdateMessageSendSucceeded ->
                sent.message.toRemoteDocument()
                    ?: throw TelegramException(500, "Copied message is not a document")

            is TdApi.UpdateMessageSendFailed ->
                throw TelegramException.from(sent.error.code, sent.error.message)

            is TdApi.Message -> sent.toRemoteDocument()
                ?: throw TelegramException(500, "Copy did not complete")

            else -> throw TelegramException(500, "Copy did not complete")
        }
    }

    /**
     * Copies 2-10 documents in a single Telegram album request. Every item keeps its own
     * manifest caption, and completion updates are correlated by their pending message IDs.
     */
    override suspend fun copyDocuments(
        chatId: Long,
        documents: List<TelegramDocumentCopyRequest>
    ): List<TelegramDocumentCopyResult> {
        if (documents.isEmpty()) return emptyList()
        if (documents.size == 1) {
            return super<TelegramClient>.copyDocuments(chatId, documents)
        }
        require(documents.size in 2..10) { "Telegram albums support 2 to 10 documents" }

        val contents = documents.map { request ->
            TdApi.InputMessageDocument(
                TdApi.InputFileRemote(request.remoteFileId),
                null,
                false,
                TdApi.FormattedText(request.caption, emptyArray())
            )
        }.toTypedArray()

        val subscribed = CompletableDeferred<Unit>()
        val events = Channel<TdApi.Object>(Channel.UNLIMITED)
        val collector = scope.launch {
            updates.onSubscription { subscribed.complete(Unit) }.collect { event ->
                events.send(event)
            }
        }

        try {
            withTimeoutOrNull(COPY_TIMEOUT_MS.milliseconds) { subscribed.await() }
                ?: throw TelegramException(REQUEST_TIMEOUT_CODE, "Telegram update listener did not start")

            val pending = paced {
                send<TdApi.Messages>(
                    TdApi.SendMessageAlbum(chatId, null, null, null, contents)
                )
            }.messages.toList()

            if (pending.size != documents.size) {
                val error = TelegramException(
                    500,
                    "Telegram returned ${pending.size} album messages for ${documents.size} documents"
                )
                return documents.map { TelegramDocumentCopyResult(error = error) }
            }

            val pendingIds = pending.mapTo(mutableSetOf()) { it.id }
            val completed = mutableMapOf<Long, RemoteDocument>()
            val failures = mutableMapOf<Long, TelegramException>()

            val allFinished = withTimeoutOrNull(COPY_TIMEOUT_MS.milliseconds) {
                while (completed.size + failures.size < pendingIds.size) {
                    when (val event = events.receive()) {
                        is TdApi.UpdateMessageSendSucceeded -> {
                            if (event.oldMessageId in pendingIds) {
                                val document = event.message.toRemoteDocument()
                                if (document == null) {
                                    failures[event.oldMessageId] = TelegramException(
                                        500,
                                        "Telegram album item was not returned as a document"
                                    )
                                } else {
                                    completed[event.oldMessageId] = document
                                }
                            }
                        }

                        is TdApi.UpdateMessageSendFailed -> {
                            if (event.oldMessageId in pendingIds) {
                                failures[event.oldMessageId] = TelegramException.from(
                                    event.error.code,
                                    event.error.message
                                )
                            }
                        }
                    }
                }
                true
            } != null

            val timeout = if (allFinished) null else {
                TelegramException(REQUEST_TIMEOUT_CODE, "Telegram did not finish copying the album")
            }

            return pending.map { message ->
                completed[message.id]?.let { document ->
                    TelegramDocumentCopyResult(document = document)
                } ?: TelegramDocumentCopyResult(
                    error = failures[message.id] ?: timeout
                        ?: TelegramException(500, "Telegram album item has no completion result")
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: TelegramException) {
            return documents.map { TelegramDocumentCopyResult(error = error) }
        } catch (error: Exception) {
            val wrapped = TelegramException(500, error.message ?: "Telegram album copy failed")
            return documents.map { TelegramDocumentCopyResult(error = wrapped) }
        } finally {
            collector.cancel()
            events.close()
        }
    }

    /**
     * Forwards messages into the destination chat as clean copies (send_copy;
     * the same chat for the two-argument form, which delegates here): Telegram
     * duplicates them server-side, with no forward header and — via remove_caption — no
     * caption, so a copy never carries its source's manifest even briefly. The answer lists
     * the new messages in the order the ids were passed; a slot Telegram left empty becomes
     * null.
     *
     * The answer's ids are NOT final: a message that is still sending lives under a
     * temporary id, and when its send succeeds Telegram retires that id and re-issues the
     * message under its final server id — UpdateMessageSendSucceeded carries the mapping
     * (oldMessageId -> message.id). Everything a caller does with the answer keys on the
     * message id (registering the message as in-flight, re-reading it until it settles,
     * editing its caption), so the mapping is resolved here first, the same way
     * copyDocument and copyDocuments already resolve it for their sends. A message the
     * answer already shows as sent keeps its id — it is final. A still-sending one is
     * followed through the send updates, bounded by FORWARD_RESOLVE_TIMEOUT_MS. A forward
     * whose send fails, or whose final id does not arrive in time, counts as not arrived
     * (null slot) and is deleted here under its temporary id — the only id it is known
     * by — because the caller never learns that id and could not clean the message up.
     */
    override suspend fun forwardDocuments(
        fromChatId: Long,
        toChatId: Long,
        messageIds: List<Long>
    ): List<ForwardedMessage?> {
        if (messageIds.isEmpty()) return emptyList()

        val subscribed = CompletableDeferred<Unit>()
        val events = Channel<TdApi.Object>(Channel.UNLIMITED)
        val collector = scope.launch {
            updates.onSubscription { subscribed.complete(Unit) }.collect { event ->
                events.send(event)
            }
        }

        try {
            withTimeoutOrNull(COPY_TIMEOUT_MS.milliseconds) { subscribed.await() }
                ?: throw TelegramException(REQUEST_TIMEOUT_CODE, "Telegram update listener did not start")

            val forwarded = paced {
                send<TdApi.Messages>(
                    TdApi.ForwardMessages(
                        toChatId,
                        null,
                        fromChatId,
                        messageIds.toLongArray(),
                        null,
                        true,
                        true
                    )
                )
            }
            val messages = forwarded.messages

            val slots = arrayOfNulls<ForwardedMessage>(messageIds.size)
            // Temporary id -> slot index, for the forwards still sending in the answer.
            val pending = HashMap<Long, Int>()
            messages.forEachIndexed { index, message ->
                if (index >= messageIds.size) return@forEachIndexed
                if (message.sendingState == null) {
                    slots[index] = ForwardedMessage(message.id, message.toRemoteDocument())
                } else {
                    pending[message.id] = index
                }
            }

            var timeouts = 0
            var failures = 0
            if (pending.isNotEmpty()) {
                var interrupted: CancellationException? = null
                val allResolved = try {
                    withTimeoutOrNull(FORWARD_RESOLVE_TIMEOUT_MS.milliseconds) {
                        while (pending.isNotEmpty()) {
                            when (val event = events.receive()) {
                                is TdApi.UpdateMessageSendSucceeded -> {
                                    val index = pending.remove(event.oldMessageId)
                                    if (index != null) {
                                        val finalMessage = event.message
                                        slots[index] = ForwardedMessage(
                                            messageId = finalMessage.id,
                                            document = finalMessage.toRemoteDocument(),
                                            temporaryMessageId = event.oldMessageId
                                                .takeIf { it != finalMessage.id }
                                        )
                                    }
                                }

                                is TdApi.UpdateMessageSendFailed -> {
                                    if (pending.remove(event.oldMessageId) != null) {
                                        failures++
                                        deleteForwardsQuietly(toChatId, listOf(event.oldMessageId))
                                    }
                                }
                            }
                        }
                        true
                    } != null
                } catch (error: CancellationException) {
                    interrupted = error
                    false
                }
                if (!allResolved) {
                    if (interrupted == null) timeouts = pending.size
                    val leftovers = pending.keys.toList()
                    pending.clear()
                    if (leftovers.isNotEmpty()) {
                        // Under NonCancellable: this also runs when the wait itself was
                        // cancelled, so an operation interrupted mid-resolution still
                        // leaves no forwards behind that nobody can name.
                        withContext(NonCancellable) {
                            deleteForwardsQuietly(toChatId, leftovers)
                        }
                    }
                    if (interrupted != null) throw interrupted
                }
            }

            SafeLog.d(
                TAG,
                "Forward: resolved ${slots.count { it != null }} of ${messageIds.size} " +
                    "forwarded ids to final ids ($timeouts timed out, $failures failed)"
            )
            return slots.toList()
        } finally {
            collector.cancel()
            events.close()
        }
    }

    /**
     * Best-effort removal of forwarded messages that count as not arrived (their send
     * failed, or their final id never resolved). The caller never learns the temporary
     * ids such messages live under, so the deletion has to happen here; a failure is
     * swallowed because the message is either already gone or still sending under an id
     * Telegram is about to retire.
     */
    private suspend fun deleteForwardsQuietly(chatId: Long, temporaryIds: List<Long>) {
        try {
            deleteMessages(chatId, temporaryIds)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Best effort only — see the doc above.
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun downloadDocument(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?,
        queuePriority: Int
    ): Flow<TelegramDownloadEvent> = callbackFlow<TelegramDownloadEvent> {
        val useManagedQueue = chatId != null && messageId != null
        val subscribed = CompletableDeferred<Unit>()
        val downloadedFileId = CompletableDeferred<Int>()
        val downloadCompleted = java.util.concurrent.atomic.AtomicBoolean(false)

        val job = launch {
            // vc278: speed-limit signals are recorded once, timed,
            // in handleUpdate; a second untimed copy here made the
            // exported log double-count them.
            updates.onSubscription { subscribed.complete(Unit) }
                .filterIsInstance<TdApi.UpdateFile>()
                .filter { it.file.id == downloadedFileId.await() }
                .collect { update ->
                    val local = update.file.local
                    val readyPath = update.file.readyPath()
                    if (readyPath != null) {
                        downloadCompleted.set(true)
                        trySend(TelegramDownloadEvent.Completed(readyPath, update.file.size))
                        close()
                    } else {
                        trySend(
                            TelegramDownloadEvent.Progress(
                                local?.downloadedSize ?: 0,
                                update.file.size.takeIf { it > 0 }
                                    ?: update.file.expectedSize
                            )
                        )
                    }
                }
        }

        subscribed.await()
        val file: TdApi.File = remoteFile(remoteFileId, chatId, messageId)
        val fileId = file.id
        downloadedFileId.complete(fileId)

        file.readyPath()?.let { path ->
            downloadCompleted.set(true)
            trySend(TelegramDownloadEvent.Completed(path, file.size))
            close()
        }

        var resumer: kotlinx.coroutines.Job? = null
        if (!isClosedForSend) {
            if (useManagedQueue) {
                if (file.local?.isDownloadingCompleted == true) {
                    runCatching {
                        send<TdApi.Ok>(TdApi.RemoveFileFromDownloads(fileId, true))
                    }
                }
                ensureManagedDownload(fileId, chatId!!, messageId!!, queuePriority)
                val current = send<TdApi.File>(TdApi.GetFile(fileId))
                current.readyPath()?.let { path ->
                    downloadCompleted.set(true)
                    trySend(TelegramDownloadEvent.Completed(path, current.size))
                    close()
                }
                if (!isClosedForSend) {
                    // vc280: same as desktop — the managed list alone was
                    // the only download request this branch ever made,
                    // unlike the original app (and the direct branch
                    // below), which issues an explicit DownloadFile and
                    // re-issues it when the file goes inactive. Issue the
                    // same explicit request and run the same resumer,
                    // while the managed entry keeps queue persistence
                    // and pause/remove semantics.
                    runCatching {
                        send<TdApi.File>(
                            TdApi.DownloadFile(
                                fileId, queuePriority.coerceIn(1, 32), 0, 0, false
                            )
                        )
                    }
                    resumer = launchDownloadResumer(fileId, queuePriority)
                }
            } else {
                if (file.local?.isDownloadingCompleted == true) {
                    send<TdApi.Ok>(TdApi.DeleteFile(fileId))
                }
                // vc244: the direct branch honours the caller's
                // queuePriority (foreground preview passes 32;
                // default callers still get 16 as before).
                val started: TdApi.File =
                    send(TdApi.DownloadFile(fileId, queuePriority.coerceIn(1, 32), 0, 0, false))
                started.readyPath()?.let { path ->
                    downloadCompleted.set(true)
                    trySend(TelegramDownloadEvent.Completed(path, started.size))
                    close()
                }

                resumer = launchDownloadResumer(fileId, queuePriority)
            }
        }

        awaitClose {
            resumer?.cancel()
            job.cancel()
            if (!useManagedQueue) {
                // Legacy requests are owned by this flow; managed-queue requests remain
                // registered in TDLib when the observer pauses or the app is restarted.
                client?.send(TdApi.CancelDownloadFile(fileId, true)) { }
            } else {
                // vc280: stop the explicit DownloadFile request this flow
                // issued so Pause really stops movement; the managed entry
                // and the bytes already downloaded stay for resume, and
                // re-attaching re-issues the request. Never on the
                // completion path: awaitClose can run while the collector
                // is still finalizing the completed copy.
                if (!downloadCompleted.get()) {
                    client?.send(TdApi.CancelDownloadFile(fileId, false)) { }
                }
            }
        }
    }.buffer(capacity = 64)

    /**
     * vc280: the original app's stall recovery, shared by the managed and
     * direct branches — every [DOWNLOAD_RESUME_INTERVAL_MS], if the file is
     * neither complete nor actively downloading, re-issue DownloadFile so a
     * stalled/paused native entry starts moving again instead of sitting
     * at a frozen percent until the watchdog fails the row.
     */
    private fun CoroutineScope.launchDownloadResumer(
        fileId: Int,
        queuePriority: Int
    ): Job = launch {
        while (true) {
            delay(DOWNLOAD_RESUME_INTERVAL_MS)
            val current = runCatching {
                send<TdApi.File>(TdApi.GetFile(fileId))
            }.getOrNull() ?: continue
            if (current.local?.isDownloadingCompleted == true) break
            if (current.local?.isDownloadingActive != true) {
                runCatching {
                    send<TdApi.File>(
                        TdApi.DownloadFile(
                            fileId, queuePriority.coerceIn(1, 32), 0, 0, false
                        )
                    )
                }.onFailure {
                    SafeLog.w(TAG, "Download restart of file $fileId failed", it)
                }
            }
        }
    }

    /**
     * TDLib reorders an already-listed file when AddFileToDownloads is called again. Its
     * implementation removes the old queue entry without deleting cache data, then re-adds it
     * with the supplied priority. This refreshes ordering after restart/resume while retaining
     * downloaded bytes.
     */
    private suspend fun ensureManagedDownload(
        fileId: Int,
        chatId: Long,
        messageId: Long,
        priority: Int
    ) {
        send<TdApi.File>(
            TdApi.AddFileToDownloads(fileId, chatId, messageId, priority.coerceIn(1, 32))
        )
        // Attaching IS the resume signal (vc186 A2): a re-attached entry can
        // still carry is_paused from an earlier Pause all / per-row pause, and
        // nothing else in the resume path clears it — Resume all re-queues
        // the Room rows and restarts the worker, and this attach is where the
        // native entry must actually start moving again. Best effort: the
        // entry was just added, and an already-active entry treats the
        // toggle as a no-op.
        try {
            send<TdApi.Ok>(TdApi.ToggleDownloadIsPaused(fileId, false))
        } catch (_: TelegramException) {
            // The download was still added; TDLib may drive it regardless.
        }
    }

    override suspend fun fetchThumbnail(chatId: Long, messageId: Long): ByteArray? {
        val message = runCatching { send(TdApi.GetMessage(chatId, messageId)) }.getOrNull()
            ?: return null

        val (thumbnailFile, miniThumbnail) = when (val content = message.content) {
            is TdApi.MessageDocument ->
                content.document.thumbnail?.file to content.document.minithumbnail?.data

            is TdApi.MessageAudio ->
                content.audio.albumCoverThumbnail?.file to
                    content.audio.albumCoverMinithumbnail?.data

            is TdApi.MessageVideo ->
                content.video.thumbnail?.file to content.video.minithumbnail?.data

            is TdApi.MessageAnimation ->
                content.animation.thumbnail?.file to content.animation.minithumbnail?.data

            is TdApi.MessageVideoNote ->
                content.videoNote.thumbnail?.file to content.videoNote.minithumbnail?.data

            is TdApi.MessagePhoto -> {
                val photo = content.photo
                val preferredSize = photo.sizes
                    .filter { size ->
                        size.width > 0 && size.height > 0 &&
                            maxOf(size.width, size.height) <= THUMBNAIL_EDGE
                    }
                    .maxByOrNull { size -> size.width.toLong() * size.height }
                    ?: photo.sizes.minByOrNull { size -> size.width.toLong() * size.height }
                preferredSize?.photo to photo.minithumbnail?.data
            }

            else -> return null
        }

        thumbnailFile?.let { thumbnail ->
            val downloaded = runCatching {
                send(TdApi.DownloadFile(thumbnail.id, THUMBNAIL_PRIORITY, 0, 0, true))
            }.getOrNull()
            val path = downloaded?.readyPath()
                ?: downloaded?.local?.path?.takeIf { it.isNotEmpty() && File(it).exists() }
            if (path != null) {
                runCatching { File(path).readBytes() }.getOrNull()?.let { return it }
            }
        }
        return miniThumbnail
    }

    private suspend fun remoteFile(remoteFileId: String): TdApi.File {
        // Let TDLib resolve the typed remote ID first (document, audio, video, photo, sticker, etc.).
        try {
            return send(TdApi.GetRemoteFile(remoteFileId, null))
        } catch (genericFailure: TelegramException) {
            // Older TDLib paths may still require an explicit media type. Retain the typed
            // fallbacks that were already used by the Android preview build.
            val fileTypes = listOf(
                TdApi.FileTypeDocument(),
                TdApi.FileTypeVideo(),
                TdApi.FileTypeAudio(),
                TdApi.FileTypePhoto(),
                TdApi.FileTypeAnimation(),
                TdApi.FileTypeSticker(),
                TdApi.FileTypeVideoNote(),
                TdApi.FileTypeVoiceNote()
            )
            for (fileType in fileTypes) {
                try {
                    return send(TdApi.GetRemoteFile(remoteFileId, fileType))
                } catch (_: TelegramException) {
                    // Try the next known TDLib file type.
                }
            }
            throw genericFailure
        }
    }

    override suspend fun resolveFile(remoteFileId: String): TelegramFileInfo =
        remoteFile(remoteFileId).toInfo()

    private suspend fun remoteFile(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ): TdApi.File {
        // A managed download must reference the exact file object attached to its source message.
        // Resolving the stored remote ID first can produce a valid TDLib file ID that AddFileToDownloads
        // then rejects as unrelated to the supplied chat/message ("Message has no specified file").
        if (chatId != null && messageId != null) {
            val messageFile = try {
                send<TdApi.Message>(TdApi.GetMessage(chatId, messageId)).mediaFile()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (messageFile != null && !messageFile.remote?.id.isNullOrBlank()) {
                SafeLog.d(
                    TAG,
                    "Resolved download file from source message chat=$chatId message=$messageId"
                )
                return messageFile
            }
        }

        // Legacy records may not retain source-message identifiers. Resolve those by remote ID.
        return remoteFile(remoteFileId)
    }

    private fun TdApi.Message.mediaFile(): TdApi.File? = when (val body = content) {
        is TdApi.MessageDocument -> body.document.document
        is TdApi.MessageAudio -> body.audio.audio
        is TdApi.MessageVoiceNote -> body.voiceNote.voice
        is TdApi.MessageVideo -> body.video.video
        is TdApi.MessageVideoNote -> body.videoNote.video
        is TdApi.MessageAnimation -> body.animation.animation
        is TdApi.MessageSticker -> body.sticker.sticker
        is TdApi.MessagePhoto -> body.photo.sizes.maxByOrNull { it.photo.size }?.photo
        else -> null
    }

    override suspend fun resolveFile(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ): TelegramFileInfo = remoteFile(remoteFileId, chatId, messageId).toInfo()

    override suspend fun getFileInfo(fileId: Int): TelegramFileInfo =
        send(TdApi.GetFile(fileId)).toInfo()

    override suspend fun requestFileRange(fileId: Int, offset: Long, limit: Long) {
        send(TdApi.DownloadFile(fileId, STREAM_PRIORITY, offset, limit, false))
    }

    override suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray =
        send(TdApi.ReadFilePart(fileId, offset, count)).data

    override suspend fun cancelFileDownload(fileId: Int) {
        send(TdApi.CancelDownloadFile(fileId, false))
    }

    override suspend fun updateManagedDownloadPriority(
        remoteFileId: String,
        chatId: Long,
        messageId: Long,
        priority: Int
    ) {
        val file = remoteFile(remoteFileId, chatId, messageId)
        send<TdApi.File>(
            TdApi.AddFileToDownloads(file.id, chatId, messageId, priority.coerceIn(1, 32))
        )
    }

    override suspend fun pauseManagedDownload(remoteFileId: String) {
        pauseManagedDownload(remoteFile(remoteFileId))
    }

    /**
     * vc186 A2: pause the entry the download was actually added under.
     * [downloadDocument] adds managed downloads under the file object
     * attached to the source message (see the note on
     * [remoteFile] with chat/message ids: resolving the stored remote id
     * alone can produce a valid but DIFFERENT TDLib file id). The old
     * single-id implementation resolved that other id here, so
     * ToggleDownloadIsPaused landed on a file with no download-list entry
     * and the real entry kept downloading — Pause all / Cancel all changed
     * only the Room rows in the field, exactly as before vc184. Desktop is
     * unaffected: its download path resolves by remote id too, so its
     * single-id pause/remove already target the right entry.
     */
    override suspend fun pauseManagedDownload(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ) {
        pauseManagedDownload(remoteFile(remoteFileId, chatId, messageId))
    }

    private suspend fun pauseManagedDownload(file: TdApi.File) {
        send<TdApi.Ok>(TdApi.ToggleDownloadIsPaused(file.id, true))
    }

    override suspend fun removeManagedDownload(remoteFileId: String) {
        removeManagedDownload(remoteFile(remoteFileId))
    }

    /** vc186 A2: the cancel-side twin of the source-aware pause above. */
    override suspend fun removeManagedDownload(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ) {
        removeManagedDownload(remoteFile(remoteFileId, chatId, messageId))
    }

    private suspend fun removeManagedDownload(file: TdApi.File) {
        evictManagedDownloadCache(
            removeFromDownloadList = {
                send<TdApi.Ok>(TdApi.RemoveFileFromDownloads(file.id, true))
            },
            // Always issue DeleteFile as well: legacy DownloadFile caches may have no managed
            // download-list entry, in which case RemoveFileFromDownloads can be a no-op.
            deleteFromCache = {
                send<TdApi.Ok>(TdApi.DeleteFile(file.id))
            },
            cacheStillPresent = {
                val remaining = send<TdApi.File>(TdApi.GetFile(file.id))
                val path = remaining.local?.path
                !path.isNullOrEmpty() && File(path).isFile
            }
        )
    }

    override suspend fun clearDownloadedFiles() {
        if (client == null) {
            File(File(context.filesDir, "tdlib"), "files").deleteRecursively()
            return
        }
        send(TdApi.OptimizeStorage(0, 0, 0, 0, ALL_FILE_TYPES, null, null, false, 0))
    }

    override suspend fun enforceStorageLimit(maxBytes: Long) {
        // No live client: TDLib is not running, so its pile cannot grow
        // right now; the next cleanup run with a client enforces the limit.
        // Never delete TDLib's files directly from here.
        if (client == null) return
        send(TdApi.OptimizeStorage(maxBytes, 0, 0, 0, ALL_FILE_TYPES, null, null, false, 0))
    }

    /**
     * vc263: TDLib's own pile accounting (logical ruler). Null when
     * no client is live — the caller falls back to the allocated
     * bound and logs both.
     */
    override suspend fun storageStatisticsBytes(): Long? {
        if (client == null) return null
        return runCatching {
            send<TdApi.StorageStatistics>(TdApi.GetStorageStatistics(0)).size
        }.getOrNull()
    }

    override suspend fun deleteLocalCopy(remoteFileId: String) {
        send(TdApi.DeleteFile(remoteFile(remoteFileId).id))
    }

    override fun fileUpdates(fileId: Int): Flow<TelegramFileInfo> =
        updates.filterIsInstance<TdApi.UpdateFile>()
            .filter { it.file.id == fileId }
            .map { it.file.toInfo() }

    /**
     * Search rather than getChatHistory: history answers from TDLib's cache, which on a fresh
     * session is nearly empty.
     */
    override suspend fun fetchDocuments(
        chatId: Long,
        fromMessageId: Long,
        limit: Int
    ): RemoteDocumentPage {
        if (fromMessageId == 0L) {
            runCatching { send<TdApi.Ok>(TdApi.OpenChat(chatId)) }
        }

        var found = searchMessages(chatId, fromMessageId, limit)
        var attempts = 0
        while (fromMessageId == 0L && found.messages.isEmpty() && attempts++ < HISTORY_RETRIES) {
            delay(HISTORY_RETRY_MS.milliseconds)
            found = searchMessages(chatId, fromMessageId, limit)
        }

        val documents = found.messages.mapNotNull { it.toRemoteDocument() }
        val oldest = found.messages.lastOrNull()?.id ?: 0L
        SafeLog.d(
            TAG,
            "Page from=$fromMessageId messages=${found.messages.size} " +
                    "mapped=${documents.size} next=$oldest"
        )
        return RemoteDocumentPage(
            documents = documents,
            nextFromMessageId = if (found.messages.isEmpty()) 0L else oldest
        )
    }

    private suspend fun searchMessages(
        chatId: Long,
        fromMessageId: Long,
        limit: Int
    ): TdApi.FoundChatMessages = send(
        TdApi.SearchChatMessages(
            chatId,
            null,
            "",
            null,
            fromMessageId,
            0,
            limit,
            null
        )
    )

    override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? =
        runCatching { send(TdApi.GetMessage(chatId, messageId)).toRemoteDocument() }
            .getOrNull()

    /** vc192: caption text search for the publish self-heal (see TelegramClient). */
    override suspend fun searchDocumentsByCaption(
        chatId: Long,
        query: String
    ): List<RemoteDocument> = runCatching {
        send<TdApi.FoundChatMessages>(
            TdApi.SearchChatMessages(
                chatId,
                null,
                query,
                null,
                0,
                0,
                CAPTION_SEARCH_LIMIT,
                null
            )
        ).messages.mapNotNull { it.toRemoteDocument() }
    }.getOrDefault(emptyList())

    /** vc257: same search, but failure throws (see TelegramClient):
     * the backup probe must never read a flood/transient error as
     * "no copy exists" and forward a duplicate. */
    override suspend fun searchDocumentsByCaptionOrThrow(
        chatId: Long,
        query: String
    ): List<RemoteDocument> = send<TdApi.FoundChatMessages>(
        TdApi.SearchChatMessages(
            chatId,
            null,
            query,
            null,
            0,
            0,
            CAPTION_SEARCH_LIMIT,
            null
        )
    ).messages.mapNotNull { it.toRemoteDocument() }

    override suspend fun isMessageSettled(chatId: Long, messageId: Long): Boolean =
        runCatching { send(TdApi.GetMessage(chatId, messageId)) }
            .getOrNull()
            ?.takeIf { it.chatId == chatId && it.sendingState == null } != null

    override suspend fun editCaption(chatId: Long, messageId: Long, caption: String) {
        ownWrites.wroteCaption(messageId, caption)
        pacer.pacedEdit {
            withRateLimitRetry {
                send(
                    TdApi.EditMessageCaption(
                        chatId,
                        messageId,
                        null,
                        TdApi.FormattedText(caption, emptyArray()),
                        false
                    )
                )
            }
        }
    }

    override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        ownWrites.deleted(messageIds)
        messageIds.chunked(DELETE_BATCH).forEach { batch ->
            paced { send(TdApi.DeleteMessages(chatId, batch.toLongArray(), true)) }
        }
    }

    override fun messageChanges(chatId: Long): Flow<MessageChange> = updates.mapNotNull { update ->
        when (update) {
            is TdApi.UpdateNewMessage -> update.message
                .takeIf { it.chatId == chatId && it.sendingState == null }
                ?.takeUnless { ownWrites.isOwnContent(it.id, it.content.captionText()) }
                ?.let { MessageChange.Updated(it.id) }

            is TdApi.UpdateMessageContent ->
                if (update.chatId == chatId &&
                    !ownWrites.isOwnContent(update.messageId, update.newContent.captionText())
                ) {
                    MessageChange.Updated(update.messageId)
                } else {
                    null
                }

            is TdApi.UpdateDeleteMessages ->
                if (update.chatId == chatId && update.isPermanent && !update.fromCache) {
                    ownWrites.deletedElsewhere(update.messageIds.toList())
                        .takeIf { it.isNotEmpty() }
                        ?.let { MessageChange.Deleted(it) }
                } else {
                    null
                }

            else -> null
        }
    }

    override suspend fun openChat(chatId: Long) {
        send<TdApi.Ok>(TdApi.OpenChat(chatId))
    }

    override suspend fun closeChat(chatId: Long) {
        send<TdApi.Ok>(TdApi.CloseChat(chatId))
    }

    private fun TdApi.MessageContent.captionText(): String? = when (this) {
        is TdApi.MessageDocument -> caption?.text
        is TdApi.MessageAudio -> caption?.text
        is TdApi.MessageVideo -> caption?.text
        is TdApi.MessagePhoto -> caption?.text
        is TdApi.MessageAnimation -> caption?.text
        else -> null
    }

    /**
     * A flood wait applies to the whole account, so every message-creating call waits behind one
     * pacer.
     */
    private suspend fun <T> paced(block: suspend () -> T): T =
        pacer.paced { withRateLimitRetry(block) }

    private suspend fun <T> withRateLimitRetry(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: TelegramException) {
                if (!e.isRateLimit || attempt++ >= RATE_LIMIT_RETRIES) throw e
                pacer.recordFloodWait(e.retryAfterSeconds ?: RATE_LIMIT_FALLBACK_SECONDS)
                delay(
                    (((e.retryAfterSeconds
                        ?: RATE_LIMIT_FALLBACK_SECONDS) + 1) * 1000L).milliseconds
                )
            }
        }
    }

    private fun TdApi.File.toInfo(): TelegramFileInfo = TelegramFileInfo(
        fileId = id,
        sizeBytes = size.takeIf { it > 0 } ?: expectedSize,
        localPath = local?.path?.takeIf { it.isNotEmpty() },
        isDownloadingCompleted = local?.isDownloadingCompleted == true,
        isDownloadingActive = local?.isDownloadingActive == true,
        canBeDeleted = local?.canBeDeleted == true,
        downloadOffset = local?.downloadOffset ?: 0,
        downloadedPrefixSize = local?.downloadedPrefixSize ?: 0
    )

    private fun TdApi.Message.toRemoteDocument(): RemoteDocument? = when (val body = content) {
        is TdApi.MessageDocument -> remoteDocument(
            file = body.document.document,
            fileName = body.document.fileName,
            mimeType = body.document.mimeType,
            caption = body.caption?.text.orEmpty(),
            miniThumbnail = body.document.minithumbnail?.data
        )

        is TdApi.MessageAudio -> remoteDocument(
            file = body.audio.audio,
            fileName = body.audio.fileName,
            mimeType = body.audio.mimeType,
            caption = body.caption?.text.orEmpty(),
            miniThumbnail = body.audio.albumCoverMinithumbnail?.data,
            durationMs = body.audio.duration.takeIf { it > 0 }
                ?.times(1000L)
        )

        is TdApi.MessageVideo -> remoteDocument(
            file = body.video.video,
            fileName = body.video.fileName,
            mimeType = body.video.mimeType,
            caption = body.caption?.text.orEmpty(),
            miniThumbnail = body.video.minithumbnail?.data,
            durationMs = body.video.duration.takeIf { it > 0 }
                ?.times(1000L),
            width = body.video.width.takeIf { it > 0 },
            height = body.video.height.takeIf { it > 0 }
        )

        is TdApi.MessageVoiceNote -> remoteDocument(
            file = body.voiceNote.voice,
            fileName = "voice_note_$id.ogg",
            mimeType = body.voiceNote.mimeType,
            caption = "",
            miniThumbnail = null
        )

        is TdApi.MessageVideoNote -> remoteDocument(
            file = body.videoNote.video,
            fileName = "video_note_$id.mp4",
            mimeType = "video/mp4",
            caption = "",
            miniThumbnail = body.videoNote.minithumbnail?.data
        )

        is TdApi.MessageAnimation -> remoteDocument(
            file = body.animation.animation,
            fileName = body.animation.fileName,
            mimeType = body.animation.mimeType,
            caption = body.caption?.text.orEmpty(),
            miniThumbnail = body.animation.minithumbnail?.data
        )

        is TdApi.MessageSticker -> {
            val sticker = body.sticker
            val (extension, mimeType) = when (sticker.format) {
                is TdApi.StickerFormatTgs -> "tgs" to "application/x-tgsticker"
                is TdApi.StickerFormatWebm -> "webm" to "video/webm"
                else -> "webp" to "image/webp"
            }
            remoteDocument(
                file = sticker.sticker,
                fileName = "sticker_$id.$extension",
                mimeType = mimeType,
                caption = "",
                miniThumbnail = null
            )
        }

        is TdApi.MessagePhoto -> body.photo.sizes.maxByOrNull { it.photo.size }?.let { size ->
            remoteDocument(
                file = size.photo,
                fileName = "photo_$id.jpg",
                mimeType = "image/jpeg",
                caption = body.caption?.text.orEmpty(),
                miniThumbnail = body.photo.minithumbnail?.data
            )
        }

        else -> null
    }

    private fun TdApi.Message.remoteDocument(
        file: TdApi.File,
        fileName: String,
        mimeType: String,
        caption: String,
        miniThumbnail: ByteArray?,
        durationMs: Long? = null,
        width: Int? = null,
        height: Int? = null
    ): RemoteDocument? {
        val remote = file.remote ?: return null
        if (remote.id.isNullOrEmpty()) return null

        // Some Telegram media variants omit fileName or MIME metadata. Keep a useful original
        // extension where possible so playback, categorization and external opening can identify it.
        val normalizedName = fileName
            .trim()
            .takeIf { it.isNotEmpty() && it != "." }
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?: run {
                val extension = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(mimeType.substringBefore(';').trim().lowercase())
                "telegram_file_$id" + extension?.let { ".$it" }.orEmpty()
            }
        val normalizedMimeType = MimeTypes.resolve(normalizedName, mimeType)

        return RemoteDocument(
            chatId = chatId,
            messageId = id,
            remoteFileId = remote.id,
            uniqueFileId = remote.uniqueId,
            fileName = normalizedName,
            mimeType = normalizedMimeType,
            sizeBytes = file.size.takeIf { it > 0 } ?: file.expectedSize,
            caption = caption,
            dateSeconds = date,
            miniThumbnail = miniThumbnail,
            durationMs = durationMs,
            width = width,
            height = height
        )
    }

    private fun TdApi.AuthenticationCodeType.toChannel(): CodeDeliveryChannel = when (this) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> CodeDeliveryChannel.TELEGRAM_APP
        is TdApi.AuthenticationCodeTypeSms -> CodeDeliveryChannel.SMS
        is TdApi.AuthenticationCodeTypeSmsWord -> CodeDeliveryChannel.SMS_WORD
        is TdApi.AuthenticationCodeTypeSmsPhrase -> CodeDeliveryChannel.SMS_PHRASE
        is TdApi.AuthenticationCodeTypeCall -> CodeDeliveryChannel.CALL
        is TdApi.AuthenticationCodeTypeFlashCall -> CodeDeliveryChannel.FLASH_CALL
        is TdApi.AuthenticationCodeTypeMissedCall -> CodeDeliveryChannel.MISSED_CALL
        is TdApi.AuthenticationCodeTypeFragment -> CodeDeliveryChannel.FRAGMENT
        is TdApi.AuthenticationCodeTypeFirebaseAndroid -> CodeDeliveryChannel.FIREBASE
        else -> CodeDeliveryChannel.OTHER
    }

    private fun TdApi.AuthenticationCodeType.codeLength(): Int? = when (this) {
        is TdApi.AuthenticationCodeTypeTelegramMessage -> length
        is TdApi.AuthenticationCodeTypeSms -> length
        is TdApi.AuthenticationCodeTypeCall -> length
        is TdApi.AuthenticationCodeTypeMissedCall -> length
        is TdApi.AuthenticationCodeTypeFragment -> length
        is TdApi.AuthenticationCodeTypeFirebaseAndroid -> length
        else -> null
    }

    companion object {
        private const val TAG = "TdLibTelegramClient"
        /**
         * vc263: OptimizeStorage fileTypes=null EXCLUDES thumbnails,
         * profile photos, stickers and wallpapers — those stayed in
         * tdlib/files, measured in the pile, surviving every clear.
         * The explicit list names every type TDLib can hold, so a
         * clear frees exactly the measured pile.
         */
        private val ALL_FILE_TYPES: Array<TdApi.FileType> = arrayOf(
            TdApi.FileTypeNone(),
            TdApi.FileTypeAnimation(),
            TdApi.FileTypeAudio(),
            TdApi.FileTypeDocument(),
            TdApi.FileTypeNotificationSound(),
            TdApi.FileTypePhoto(),
            TdApi.FileTypePhotoStory(),
            TdApi.FileTypeProfilePhoto(),
            TdApi.FileTypeSecret(),
            TdApi.FileTypeSecretThumbnail(),
            TdApi.FileTypeSecure(),
            TdApi.FileTypeSelfDestructingPhoto(),
            TdApi.FileTypeSelfDestructingVideo(),
            TdApi.FileTypeSelfDestructingVideoNote(),
            TdApi.FileTypeSelfDestructingVoiceNote(),
            TdApi.FileTypeSticker(),
            TdApi.FileTypeThumbnail(),
            TdApi.FileTypeUnknown(),
            TdApi.FileTypeVideo(),
            TdApi.FileTypeVideoNote(),
            TdApi.FileTypeVideoStory(),
            TdApi.FileTypeVoiceNote(),
            TdApi.FileTypeWallpaper()
        )
        private const val WRONG_DATABASE_KEY_CODE = 401
 const val CLIENT_WAIT_LIMIT_MS = 5_000
        private const val REQUEST_TIMEOUT_MS = 45_000L
        private const val PROXY_TEST_DC = 2
        private const val PROXY_NEEDS_CLIENT_CODE = 401
        private const val PROXY_TEST_TIMEOUT_SECONDS = 20.0
        private const val PROXY_READY_WAIT_MS = 10_000L
        private const val REQUEST_TIMEOUT_CODE = 408
        private const val COPY_TIMEOUT_MS = 30_000L
        private const val FORWARD_RESOLVE_TIMEOUT_MS = 10_000L
        private const val CLIENT_WAIT_STEP_MS = 10L
        private const val DOWNLOAD_RESUME_INTERVAL_MS = 15_000L
        private const val THUMBNAIL_PRIORITY = 8
        private const val THUMBNAIL_EDGE = 320
        private const val DELETE_BATCH = 100
        private const val RATE_LIMIT_RETRIES = 5
        private const val RATE_LIMIT_FALLBACK_SECONDS = 5
        private const val STREAM_PRIORITY = 32
        private val MARKER_SEPARATOR = System.lineSeparator()
        private const val DISCOVERY_ATTEMPTS = 8
        private const val DISCOVERY_RETRY_MS = 1_500L
        private const val AUTH_WAIT_MS = 30_000L
        private const val CHAT_SEARCH_LIMIT = 50
        private const val CHAT_LIST_SETTLE_MS = 150L
        private const val CHAT_LIST_PAGE = 100
        private const val CHAT_LIST_LIMIT = 1_000
        private const val MAX_CHAT_LIST_PAGES = 50
        private val INTERNAL_DOCUMENT_NAMES = listOf(
            "teledrive.folders.json",
            "teledrive.keybackup"
        )
        private const val HISTORY_RETRIES = 3
        /** vc192: caption-search page size for the publish self-heal. */
        private const val CAPTION_SEARCH_LIMIT = 20
        private const val HISTORY_RETRY_MS = 400L
        private const val PHOTO_PRIORITY = 16
        private const val MAX_LABEL_LENGTH = 48
        private const val STORAGE_CHAT_TITLE = "TeleDrive"
        private const val CLOSE_WAIT_LIMIT_MS = 5_000L
        private const val PREVIEW_PRIORITY = 1
        const val STORAGE_CHAT_MARKER = "#teledrive-storage"
        private const val BACKUP_CHAT_MARKER = "#teledrive-backup"
    }
}

/**
 * TDLib keeps reporting a completed copy after its cache file is removed, so the bytes must still
 * be on disk.
 */
private fun TdApi.File.readyPath(): String? {
    val local = this.local ?: return null
    if (!local.isDownloadingCompleted) return null
    val path = local.path
    if (path.isNullOrEmpty()) return null

    val candidate = File(path)
    if (!candidate.isFile) return null

    val expectedBytes = size.takeIf { it > 0 } ?: expectedSize
    if (expectedBytes > 0 && candidate.length() != expectedBytes) return null

    return path
}
