package com.drdisagree.teledrive.core.media

/**
 * The WIRE-byte budget for ONE partial-fetch poster (vc191, S12 — the fix for
 * the vc190 Note 14 field failure, see D-poster.md).
 *
 * Why this exists: the vc189 budget counted LOGICAL bytes at the range-reader
 * layer, while the layers underneath pulled far more from Telegram — the
 * buffered source rounds every miss up to a 512 KiB chunk (one-slot buffer,
 * evicted on every seek), and the Telegram source translates every range
 * request into a TDLib DownloadFile with limit 0 (to end of file) that
 * nothing cancelled. A 1.3 GB in-zip MKV poster burned ~190 MB in a minute
 * without the 32 MiB logical counter ever tripping.
 *
 * This budget is charged with bytes ACTUALLY pulled from the underlying
 * Telegram source (the buffered source's pulled-bytes delta, measured inside
 * the archive session's serialized range-read), so chunk rounding and
 * seek-restart re-fetches are all counted. One instance is created per
 * poster (per thumbnail cache key) PER LEDGER and KEPT by the store across
 * the attempts that share that ledger: a retry continues from the amount
 * already spent; it never silently resets the accounting. Once the budget
 * is exhausted it stays exhausted for the life of the instance, and every
 * later charge is refused before any read is issued.
 *
 * vc200: the store keeps TWO ledgers per poster — the automatic/lazy one
 * at the policy's 32 MiB cap (this class's original S12 discipline,
 * unchanged) and a separate deliberate one for the SELECTION Generate
 * action at the policy's larger deliberate cap. Sharing ONE ledger across
 * modes is what poisoned the deliberate tap in the field (vc194): wire
 * bytes burned by unprompted attempts left the user's explicit Generate
 * starting from an exhausted budget, refused with zero reads. The class
 * semantics are unchanged — per-instance accumulation, terminal
 * exhaustion — only the store's choice of instance is now mode-aware.
 *
 * Hard stop: the first charge that crosses the budget — and [settle], which
 * the store calls when the poster attempt ends for ANY reason — fires the
 * [abortAction] exactly once. The archive session wires that action to
 * cancelling the file's active TDLib download, so a download-to-EOF started
 * by a ranged read never outlives the poster attempt that started it.
 *
 * Overshoot bound: a charge is applied AFTER its read returns (the pulled
 * size is only known then), so the total can cross the budget by at most
 * the one in-flight chunk that crossed it (the buffered source's 512 KiB
 * chunk) — plus whatever the already-running TDLib download pulls in the
 * brief window before the cancel lands, which is exactly why the cancel is
 * fired synchronously from the crossing charge.
 *
 * Thread-safe: charges happen under the archive session's read mutex, but
 * the store may settle from another thread, so all state is lock-guarded.
 */
class PosterWireBudget(
    val budgetBytes: Long,
    abortAction: () -> Unit = {}
) {

    private val lock = Any()

    private var abortAction: () -> Unit = abortAction

    private var charged: Long = 0L
    private var exhausted: Boolean = false
    private var abortFired: Boolean = false

    /** Wire bytes charged so far, across every range and every attempt sharing this budget. */
    val wireBytes: Long
        get() = synchronized(lock) { charged }

    /** True once the budget has been crossed; an exhausted budget never recovers. */
    val isExhausted: Boolean
        get() = synchronized(lock) { exhausted }

    /**
     * The session's cancel hook for the underlying download, installed when
     * the budget is bound to a live byte source (the budget is created by
     * the store, which does not know the Telegram file). Rebound on every
     * attempt, before its first read.
     */
    fun bindAbortAction(action: () -> Unit) {
        synchronized(lock) { abortAction = action }
    }

    /**
     * Marks the start of a new attempt sharing this budget: the abort may
     * fire again for this attempt (the previous attempt's [settle] already
     * cancelled its downloads; this attempt's reads start new ones). The
     * charged total and the exhausted flag are NOT reset — that is the
     * whole point of sharing one budget across attempts.
     */
    fun beginAttempt() {
        synchronized(lock) { abortFired = false }
    }

    /**
     * Charges [bytes] of wire traffic. Returns false when the budget is (or
     * with this charge becomes) exhausted — the caller must then refuse the
     * poster with the BUDGET outcome and issue no further reads. A crossing
     * charge fires the abort action (outside the lock, exactly once).
     */
    fun charge(bytes: Long): Boolean {
        if (bytes <= 0L) return synchronized(lock) { !exhausted }
        var fireAbort = false
        val allowed = synchronized(lock) {
            if (exhausted) {
                false
            } else {
                charged += bytes
                if (charged > budgetBytes) {
                    exhausted = true
                    if (!abortFired) {
                        abortFired = true
                        fireAbort = true
                    }
                    false
                } else {
                    true
                }
            }
        }
        if (fireAbort) abortAction()
        return allowed
    }

    /**
     * Ends this poster attempt: fires the abort action exactly once (unless
     * exhaustion already fired it), cancelling any download the attempt's
     * ranged reads started. Does NOT exhaust the budget — a later attempt
     * for the same poster may still spend what remains.
     */
    fun settle() {
        var fireAbort = false
        synchronized(lock) {
            if (!abortFired) {
                abortFired = true
                fireAbort = true
            }
        }
        if (fireAbort) abortAction()
    }
}
