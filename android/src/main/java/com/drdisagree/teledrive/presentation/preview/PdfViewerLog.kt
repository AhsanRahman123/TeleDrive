package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.domain.model.PdfEngine

/**
 * vc219 — the PDF viewer's voice in the app log.
 *
 * vc218 field forensics (report 135) found the viewer logged
 * NOTHING: Pranto's exported log for his "none of those engines
 * are working" session contained zero PDF-viewer entries, so a
 * dead tile pipeline, a swallowed render failure and a stale
 * session were all indistinguishable from the outside. Every line
 * here goes through [SafeLog] (the app-log store a log export
 * reads), at `w` for the lifecycle/failure lines so they land in
 * an export even with verbose logging off — the same posture
 * PlayerPlaybackLog takes for the audio player. No file names,
 * paths or page content are ever logged: engine, page index,
 * bucket and exception class/message only.
 */
internal object PdfViewerLog {
    const val TAG = "PdfViewer"

    fun sessionOpened(engine: PdfEngine, pageCount: Int) {
        SafeLog.w(TAG, "session opened engine=$engine pages=$pageCount")
    }

    fun sessionOpenFailed(engine: PdfEngine, throwable: Throwable) {
        SafeLog.w(TAG, "session open FAILED engine=$engine", throwable)
    }

    fun baseRenderFailed(engine: PdfEngine, pageIndex: Int, throwable: Throwable) {
        SafeLog.w(TAG, "base render failed engine=$engine page=$pageIndex", throwable)
    }

    fun tileRenderFailed(engine: PdfEngine, pageIndex: Int, throwable: Throwable) {
        SafeLog.w(TAG, "tile render failed engine=$engine page=$pageIndex", throwable)
    }

    fun textExtractionFailed(engine: PdfEngine, throwable: Throwable) {
        SafeLog.w(TAG, "text extraction failed engine=$engine", throwable)
    }

    fun linksExtractionFailed(engine: PdfEngine, throwable: Throwable) {
        SafeLog.w(TAG, "link extraction failed engine=$engine", throwable)
    }

    /** A tile pass for one page fully landed — the zoom-sharpness
     * proof line: if a field log shows opens but never this line
     * after a zoom, the tile pipeline is dead on that device. */
    fun tilePassCompleted(engine: PdfEngine, pageIndex: Int, bucketTenths: Int) {
        SafeLog.w(
            TAG,
            "tile pass complete engine=$engine page=$pageIndex bucket=$bucketTenths"
        )
    }

    /** A motion-ended (sync-fill) tile pass begins — sparse by
     * construction (one line per settle, not per gesture frame).
     * Paired with [tilePassEnd], a field log can show a pass that
     * began but never completed, and on which page it stalled. */
    fun tilePassBegin(engine: PdfEngine, bucketTenths: Int, pages: Int) {
        SafeLog.w(TAG, "tile pass begin engine=$engine bucket=$bucketTenths pages=$pages")
    }

    /** A sync-fill pass finished executing: per page, whether its
     * tile set is complete and how many tiles landed of how many
     * expected. */
    fun tilePassEnd(
        engine: PdfEngine,
        pageIndex: Int,
        complete: Boolean,
        tiles: Int,
        expected: Int
    ) {
        SafeLog.w(
            TAG,
            "tile pass end engine=$engine page=$pageIndex complete=$complete " +
                "tiles=$tiles/$expected"
        )
    }

    /** The tile ledger refused a VISIBLE page's set — the page
     * keeps its base render this pass. A refusal line in a field
     * log is the difference between "tiles are broken" and "the
     * budget arithmetic refused this set". */
    fun tileAdmissionRefused(
        engine: PdfEngine,
        pageIndex: Int,
        bytes: Long,
        reservedBytes: Long
    ) {
        SafeLog.w(
            TAG,
            "tile admission REFUSED engine=$engine page=$pageIndex " +
                "setBytes=$bytes ledgerReserved=$reservedBytes"
        )
    }

    /** The tile run loop abandoned a page's run at its token gate
     * (the page's live state was missing, or its token no longer
     * matched the pass plan's) — every tile of that run goes
     * unpublished, so this line is the fingerprint of a pass that
     * executed but produced nothing. */
    fun tileGateBreak(
        engine: PdfEngine,
        pageIndex: Int,
        reason: String,
        liveGeneration: Int,
        planGeneration: Int
    ) {
        SafeLog.w(
            TAG,
            "tile gate break engine=$engine page=$pageIndex reason=$reason " +
                "liveGen=$liveGeneration planGen=$planGeneration"
        )
    }

    /** The sync-fill flush recycled tiles unpublished (page state
     * gone, or every tile stale against the live token). */
    fun tileFlushRejected(engine: PdfEngine, pageIndex: Int, count: Int, reason: String) {
        SafeLog.w(
            TAG,
            "tile flush rejected engine=$engine page=$pageIndex count=$count reason=$reason"
        )
    }

    /** The drained cache clear of a closing session was skipped
     * because a successor session already owns the caches (see the
     * open effect in PdfPreview) — recorded so a field log can
     * prove the clear did not wipe the new session's renders. */
    fun drainedClearSkipped(engine: PdfEngine) {
        SafeLog.w(TAG, "drained cache clear skipped for superseded engine=$engine")
    }
}
