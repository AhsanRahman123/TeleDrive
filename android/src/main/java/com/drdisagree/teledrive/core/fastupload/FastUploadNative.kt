package com.drdisagree.teledrive.core.fastupload

import com.drdisagree.teledrive.core.common.SafeLog

/**
 * vc283: JNI bridge to the Rust grammers engine
 * (native/fastupload, libfastupload.so, arm64-v8a proof build).
 *
 * JNI is the evidenced UniFFI equivalent here: the surface is seven
 * blocking calls, and UniFFI would add a JNA runtime + generated
 * bindings for no extra safety. Blocking calls run on IO; progress
 * arrives through [Progress] from native lane threads.
 *
 * The QR login token returned by [nativeExportLoginToken] is
 * internal only: callers pass it straight to TDLib
 * confirmQrCodeAuthentication. It is never shown, logged, or
 * opened as a deeplink. The session blob is the raw session's own
 * auth key material: callers store it Keystore-encrypted only.
 */
object FastUploadNative {

    interface Progress {
        fun onAcked(ackedBytes: Long, totalBytes: Long, partIndex: Int, totalParts: Int)
        fun onResumeState(json: String)
        fun onWait(seconds: Long, premium: Boolean, waitingLanes: Int, totalLanes: Int)

        /**
         * vc286: fired once after every lane socket connect+init
         * resolved, with the ACTUAL live lane count. The FAST
         * marker is emitted from here, never before sockets live.
         */
        fun onLanesLive(
            lanesAlive: Int,
            lanesRequested: Int,
            windowPerConnection: Int,
            inFlightCap: Int,
            endpointKind: String
        )
    }

    val available: Boolean by lazy {
        runCatching {
            System.loadLibrary("fastupload")
            nativeVersion().isNotEmpty()
        }.onFailure {
            SafeLog.w(TAG, "FAST_UPLOAD native unavailable: ${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    external fun nativeVersion(): String

    /** Opens (or creates) the raw session; returns its blob or null. */
    external fun nativeOpen(
        session: ByteArray?,
        apiId: Int,
        apiHash: String,
        deviceModel: String,
        systemVersion: String,
        appVersion: String,
        initParams: String
    ): ByteArray?

    external fun nativeSessionBytes(): ByteArray?

    /** TOKEN:<base64url> | SUCCESS:<userId> | ERROR:<name> */
    external fun nativeExportLoginToken(): String

    /** YES:<userId> | NO | REVOKED:<name> | ERROR:<name> */
    external fun nativeAuthorizedUser(): String

    external fun nativeLogout(): String

    /**
     * vc284 2FA: SRP password check for the parked second
     * login. Password is passed straight through, never
     * stored or logged. SUCCESS:<userId> | ERROR:<name>
     * (PASSWORD_HASH_INVALID = wrong password).
     */
    external fun nativeCheckPassword(password: String): String

    external fun nativeClose()

    external fun nativeCancelUpload()

    /**
     * DONE|<messageId>|<dcId>|<endpoint>|<ackedBytes>|
     * <elapsedMs>|<lanesAcked>|<floodWaits>|<windowPerConnection>|
     * <endpointCount>|<laneStats>|<endpointKind media/main>
     * (pipe-separated) | ERROR:<name>
     */
    external fun nativeUpload(
        path: String,
        tdlibChatId: Long,
        caption: String,
        mimeType: String,
        fileName: String,
        lanes: Int,
        premium: Boolean,
        resumeJson: String,
        randomId: Long,
        mtimeMs: Long,
        callback: Progress
    ): String

    private const val TAG = "FastUpload"
}
