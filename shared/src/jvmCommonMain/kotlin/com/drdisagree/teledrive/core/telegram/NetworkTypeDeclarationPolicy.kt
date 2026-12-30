package com.drdisagree.teledrive.core.telegram

/** Network kinds the app declares to TDLib via setNetworkType. */
enum class DeclaredNetworkKind {
    WIFI,
    MOBILE,
    OTHER,
    NONE
}

/** What one network observation should do about declaring. */
sealed interface NetworkDeclarationDecision {

    /** Declare to TDLib now (forces every connection to reopen). */
    data object Declare : NetworkDeclarationDecision

    /** Same as already declared; declare nothing. */
    data object Suppress : NetworkDeclarationDecision

    /** A change is settling; re-observe after [remainingMs]. */
    data class Wait(val remainingMs: Long) : NetworkDeclarationDecision
}

/**
 * vc277 (vc276 upload FAIL, Note 49): when may the app call
 * TDLib setNetworkType?
 *
 * Calling it forces ALL TDLib connections to reopen
 * (core.telegram.org setNetworkType), which kills in-flight
 * upload parts. vc276 declared on every computed class flip
 * from an all-networks callback, so a transient
 * wifi -> none -> wifi flip mid-upload reopened connections
 * twice and compounded Telegram's FLOOD_PREMIUM_WAIT part
 * waits into wait-burst-wait.
 *
 * vc281 (upstream Android watcher shape): seeded silent —
 * the network present when watching starts is not a
 * change and is never force-declared — then only a change
 * that stays true for [SETTLE_MS] (10 s, upstream's
 * settle) declares, once. A flip that returns inside the
 * window declares nothing at all. The Android callback
 * listens to available/lost only; capability churn never
 * reaches this policy.
 */
class NetworkTypeDeclarationPolicy {

    private var declaredKind: DeclaredNetworkKind? = null
    private var declaredKey: String? = null
    private var candidateKind: DeclaredNetworkKind? = null
    private var candidateKey: String? = null
    private var candidateSinceMs: Long = 0L

    // Guardian fix: a declaration that failed to reach
    // TDLib is not the seeded-silent start. The next
    // observation must declare (TDLib never heard the
    // failed one), not suppress as if nothing changed.
    private var retryPending: Boolean = false

    @Synchronized
    fun observe(
        kind: DeclaredNetworkKind,
        networkKey: String?,
        nowMs: Long
    ): NetworkDeclarationDecision {
        if (declaredKind == null) {
            if (retryPending) {
                retryPending = false
                markDeclared(kind, networkKey)
                return NetworkDeclarationDecision.Declare
            }
            // vc281: seed silently. Upstream's watcher
            // records the starting network and reports
            // nothing; forcing an initial declaration
            // reopens every TDLib connection for a network
            // that never changed.
            markDeclared(kind, networkKey)
            return NetworkDeclarationDecision.Suppress
        }
        if (kind == declaredKind && networkKey == declaredKey) {
            clearCandidate()
            return NetworkDeclarationDecision.Suppress
        }
        if (kind != candidateKind || networkKey != candidateKey) {
            candidateKind = kind
            candidateKey = networkKey
            candidateSinceMs = nowMs
            return NetworkDeclarationDecision.Wait(settleMsFor(kind))
        }
        val settledForMs = nowMs - candidateSinceMs
        if (settledForMs < settleMsFor(kind)) {
            return NetworkDeclarationDecision.Wait(settleMsFor(kind) - settledForMs)
        }
        markDeclared(kind, networkKey)
        return NetworkDeclarationDecision.Declare
    }

    /**
     * A forced declaration (start, proxy change): the caller
     * wants connections reopened through the new route even
     * if the type is unchanged. Records the declaration so
     * the callback stays quiet until a real settled change.
     */
    @Synchronized
    fun declareNow(kind: DeclaredNetworkKind, networkKey: String?) {
        retryPending = false
        markDeclared(kind, networkKey)
    }

    /**
     * The declaration failed to reach TDLib: forget it and
     * mark a retry pending, so the next observation
     * declares immediately instead of suppressing a type
     * TDLib never heard. Distinct from the seeded-silent
     * start: only a failure sets [retryPending]. The
     * caller also schedules a recheck, so the retry
     * happens even if no further network callback arrives.
     */
    @Synchronized
    fun reset() {
        declaredKind = null
        declaredKey = null
        retryPending = true
        clearCandidate()
    }

    /**
     * vc281: every change settles the same 10 s upstream
     * waits before reconnecting — loss and arrival alike.
     * The NONE gap inside a wifi -> mobile handover (or a
     * brief drop that returns to the same network) must
     * never be declared: SetNetworkType(None) followed by
     * SetNetworkType(Mobile/WiFi) reopens every TDLib
     * connection twice and kills in-flight upload parts.
     */
    private fun settleMsFor(kind: DeclaredNetworkKind): Long =
        if (kind == DeclaredNetworkKind.NONE) NONE_SETTLE_MS else SETTLE_MS

    private fun markDeclared(kind: DeclaredNetworkKind, networkKey: String?) {
        declaredKind = kind
        declaredKey = networkKey
        clearCandidate()
    }

    private fun clearCandidate() {
        candidateKind = null
        candidateKey = null
        candidateSinceMs = 0L
    }

    companion object {
        /**
         * How long a network change must stay true before it
         * is declared. Long enough to swallow the
         * none/other blips Android reports while the default
         * network hands over, short enough that a real
         * wifi/mobile switch still reconnects promptly.
         */
        const val SETTLE_MS: Long = 10_000L

        /** Sustained-loss window before NONE is declared. */
        const val NONE_SETTLE_MS: Long = 10_000L
    }
}
