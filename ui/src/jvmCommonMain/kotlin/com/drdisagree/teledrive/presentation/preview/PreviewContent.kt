package com.drdisagree.teledrive.presentation.preview

import org.jetbrains.compose.resources.StringResource
import com.drdisagree.teledrive.presentation.components.LoadingStage
import com.drdisagree.teledrive.core.media.MediaPart
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.TransferTask
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/** vc240: one fetch-stage -> plain loading-stage mapping, both routes. */
fun PreviewFetchStage.toLoadingStage(): LoadingStage = when (this) {
    PreviewFetchStage.QUEUED -> LoadingStage.QUEUED
    PreviewFetchStage.FETCHING -> LoadingStage.FETCHING
    PreviewFetchStage.RETRYING -> LoadingStage.RETRYING
    PreviewFetchStage.COPYING -> LoadingStage.COPYING
    PreviewFetchStage.DECRYPTING -> LoadingStage.DECRYPTING
    PreviewFetchStage.READING -> LoadingStage.READING
}

sealed interface PreviewContent {

    /**
     * vc240: loading carries its payload — the file [name] being opened
     * and the plain [stage] — so a switch acknowledges WHAT is loading
     * instead of a bare spinner (or, on a neighbour page, blank).
     */
    data class Loading(
        val name: String? = null,
        val stage: LoadingStage = LoadingStage.OPENING
    ) : PreviewContent

    /**
     * vc238 item 13: stage-bearing fetch progress. [stage] is emitted
     * immediately at every transition (queued / fetching / retrying /
     * copying / decrypting / reading) so the screen never sits on an
     * unexplained "Preparing 0 B"; [speedBytesPerSec] is null until
     * bytes have truly moved. Defaults keep the transfer-overlay
     * construction (viewerContentDuringTransfer) unchanged.
     */
    data class DownloadProgress(
        val transferred: Long,
        val total: Long,
        val stage: PreviewFetchStage = PreviewFetchStage.FETCHING,
        val speedBytesPerSec: Long? = null,
        val elapsedMs: Long = 0L
    ) : PreviewContent

    /** [model] is a file path or a ByteArray, both renderable by Coil. */
    data class Image(val model: Any) : PreviewContent

    data class LocalMedia(val path: String, val isAudio: Boolean) : PreviewContent

    data class StreamedMedia(
        val remoteFileId: String,
        val isAudio: Boolean,
        val parts: List<MediaPart> = emptyList(),
        val encrypted: Boolean = false,
        val chatId: Long? = null,
        val messageId: Long? = null
    ) : PreviewContent

    data class Pdf(val path: String) : PreviewContent

    data class PlainText(val text: String, val truncated: Boolean) : PreviewContent

    /**
     * An HTML document carried as a string (never a path/URL), so the Android safe
     * viewer can load it with no base URL, no JavaScript and no network access.
     * Desktop has no WebView: its screen renders this as plain text instead.
     */
    data class Html(val text: String, val truncated: Boolean) : PreviewContent

    /** [remote] means the listing came from the online copy: entries can be downloaded one by one. */
    data class Archive(
        val entries: List<ArchiveEntry>,
        val format: String,
        val remote: Boolean = false,
        /** vc240 item 16: the listing hit its cap; more entries exist. */
        val truncated: Boolean = false
    ) : PreviewContent

    data class RequiresDownload(val sizeBytes: Long) : PreviewContent

    /** Optional local source lets desktop open formats without an in-app renderer externally. */
    data class Unsupported(
        val reasonRes: StringResource,
        val localPath: String? = null
    ) : PreviewContent

    /** [messageText], when set, is a specific plain-language failure that wins over [messageRes]. */
    data class Failed(
        val messageRes: StringResource,
        val messageText: String? = null,
        /** vc238 item 13: a fetch failure the user can retry in place. */
        val retryable: Boolean = false
    ) : PreviewContent
}

/**
 * vc260 slice D: content an advance can act on — anything except the
 * two in-progress states. DownloadProgress is not terminal: a track
 * still downloading must finish (or fail) before the swap, exactly
 * as the pager path waited for the resolved page.
 */
fun PreviewContent.isTerminalForAdvance(): Boolean =
    this !is PreviewContent.Loading && this !is PreviewContent.DownloadProgress

/**
 * What the viewer shows for a file while a background transfer for that same
 * file is active (vc184 A3). The transfer overlay exists for ONE case: the
 * Download-to-view gate — the file cannot render at all yet
 * ([PreviewContent.RequiresDownload]), the user tapped Download on that gate,
 * and the viewer follows the transfer's progress until the local copy lands
 * and the resolved content replaces the gate.
 *
 * Every renderable content passes through UNCHANGED. Before vc184 the active
 * transfer replaced the resolved content unconditionally, so tapping Download
 * in the video viewer (vc183 item 8) swapped the playing video for a stuck
 * "Preparing… 0 B" progress screen for the whole life of the transfer — the
 * download hijacked the player it was supposed to run behind. A background
 * download must never take over a viewer that can already show/play the file.
 * Pure, so the contract is host-testable.
 */
fun viewerContentDuringTransfer(
    resolved: PreviewContent,
    incoming: TransferTask?
): PreviewContent =
    if (incoming != null && resolved is PreviewContent.RequiresDownload) {
        PreviewContent.DownloadProgress(
            transferred = incoming.transferredBytes,
            total = incoming.sizeBytes
        )
    } else {
        resolved
    }

/**
 * The viewer's content pipeline (vc184 MF-2): resolution is keyed on the
 * FILE only, and the transfer overlay is applied downstream.
 *
 * Before this, [PreviewViewModel.contentFor] flatMapLatest-ed over the
 * (file, transfer) pair, so every transfer progress emission — about once
 * a second for the life of a download — restarted [resolve]. Resolution
 * is uncached and, for documents and archives, runs a full EPUB/DOCX
 * extraction or archive listing on every restart. Here the resolve flow
 * is collected once per distinct file; progress ticks only re-run the
 * cheap [viewerContentDuringTransfer] overlay, so the Download-to-view
 * gate still repaints its DownloadProgress on every tick (and renderable
 * content still passes through unhijacked) without re-resolving.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun resolvedPreviewContentFlow(
    fileFlow: Flow<DriveFile>,
    incomingFlow: Flow<TransferTask?>,
    resolve: (DriveFile) -> Flow<PreviewContent>,
    // vc238 item 13: bumping the generation re-runs resolve for the
    // same file — the Retry action on a failed preview fetch.
    retryFlow: Flow<Int> = flowOf(0)
): Flow<PreviewContent> = combine(
    combine(fileFlow.distinctUntilChanged(), retryFlow.distinctUntilChanged()) { file, _ -> file }
        .flatMapLatest { latest -> resolve(latest) }
        // vc247: once terminal content landed, a re-resolve (revisit,
        // row change, retry) refreshes silently behind it — Loading
        // never blanks cached content again (double-loading root).
        .scan(null as PreviewContent?) { previous, next ->
            if (next is PreviewContent.Loading &&
                previous != null && previous !is PreviewContent.Loading &&
                previous !is PreviewContent.DownloadProgress
            ) previous else next
        }
        .map { it ?: PreviewContent.Loading() },
    incomingFlow
        .map { transfer -> transfer?.takeIf { it.type.isIncoming } }
        .distinctUntilChanged()
) { resolved, incoming -> viewerContentDuringTransfer(resolved, incoming) }
