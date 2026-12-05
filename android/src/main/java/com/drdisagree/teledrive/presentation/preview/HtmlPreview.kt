package com.drdisagree.teledrive.presentation.preview

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.drdisagree.teledrive.core.files.HtmlLinkDecision
import com.drdisagree.teledrive.core.files.HtmlLinkRouting
import com.drdisagree.teledrive.core.files.HtmlReleaseStep
import com.drdisagree.teledrive.core.files.HtmlRenderPolicy
import com.drdisagree.teledrive.core.files.HtmlRepaintPolicy
import com.drdisagree.teledrive.core.files.HtmlSelectionPolicy
import com.drdisagree.teledrive.core.files.HtmlTeardownPolicy
import com.drdisagree.teledrive.core.files.HtmlWebViewPolicy
import com.drdisagree.teledrive.core.files.htmlSubresourceAllowed
import com.drdisagree.teledrive.core.files.textZoomPercentForScale
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_html_renderer_gone
import com.drdisagree.teledrive.resources.preview_html_safe_mode
import com.drdisagree.teledrive.resources.preview_truncated_download_view
import java.io.ByteArrayInputStream

/**
 * HTML rendering (round 3 A10 rework of the vc181 safe viewer).
 *
 * The page's own inline scripts RUN ([HtmlWebViewPolicy.JAVA_SCRIPT_ENABLED]) with
 * DOM storage, because real-world pages — the field case was a 52-item checklist
 * whose items render and whose checkboxes are driven by an inline script — only
 * ever showed their static top portion with scripts off. Every route out of the
 * WebView stays closed, exactly as in the vc181 safe mode: file/content access off,
 * file-URL access off in both directions, network loads blocked, subresources
 * answered with an empty response unless they are `data:`/`about:` (see
 * [htmlSubresourceAllowed]), navigations decided by [HtmlLinkRouting] (the
 * initial load and same-document fragment jumps stay inside; real links out
 * leave via the browser — vc209 item 6a below), download links
 * swallowed, windows cannot open, and NO JavaScript interface is registered — a
 * script can only rearrange its own page.
 *
 * Tap safety: the previous client overrode only `shouldOverrideUrlLoading`, which
 * left three tap-time paths unhandled — a renderer-process death crashed the whole
 * app (the platform contract when `onRenderProcessGone` is not handled), a download
 * link made the WebView attempt a load itself, and fragment/relative taps against
 * the null base URL bypassed the navigation callback. All three are closed below,
 * and the WebView is destroyed when the composable leaves composition (the Files
 * pager disposes pages aggressively) so no load can outlive its view.
 *
 * vc189 Note 21 teardown: since vc188 Note 14 (`key(entryIndex)` in the in-zip
 * pager) EVERY switch away from an HTML entry destroys its WebView, and the
 * vc188 release was a bare synchronous `destroy()` with a bare `WebViewClient()`
 * swapped in first — if the page had been interacted with (a ticked checkbox:
 * pending JS, a localStorage flush, compositor frames in flight), destroy met a
 * busy renderer, and a renderer death in the swap→destroy window hit the bare
 * client's default `onRenderProcessGone` (returns false ⇒ app crash). The
 * release below therefore executes [HtmlTeardownPolicy.RELEASE_STEPS] in order:
 * stop, load `about:blank` and pause WITH THE REAL CLIENT STILL INSTALLED (a
 * death during quiesce is still handled), detach, and only then swap the
 * client, clear the download listener and destroy a quiescent view.
 * Interactivity is untouched: scripts and DOM storage stay exactly as
 * [HtmlWebViewPolicy] pins them.
 *
 * vc189 Note 21 ghost-flicker: a ticked checklist's progress header could show
 * its pre-tick and post-tick states in alternating tiles while scrolling —
 * stale compositor tiles inside the one live WebView. Per [HtmlRepaintPolicy]
 * the WebView and its column carry the opaque surface colour (nothing shows
 * through a stale raster) and the client forces one full `invalidate()` when
 * a page finishes, so the committed document — ticks restored from
 * localStorage included — repaints clean instead of scrolling stale tiles
 * into view.
 *
 * vc209 items 1a/6a/6b (the vc208 field deaths were DURING scrolling and
 * checkbox taps inside the one live WebView — not on entry switches, and
 * with the vc189 lifecycle hardening already in place):
 * - 1a rendering: per [HtmlRenderPolicy] the WebView renders in a SOFTWARE
 *   layer, bounding its raster to one view-sized bitmap instead of a
 *   hardware tile grid over a dense >100%-zoom DOM (the inferred native
 *   memory pressure behind the silent black-frame deaths; see the policy's
 *   KDoc for the proven/inferred split), and a renderer death now recreates
 *   the WebView in place once ([HtmlRenderPolicy.MAX_RENDERER_RECREATIONS])
 *   before falling back to the renderer-gone text.
 * - 6a links: `shouldOverrideUrlLoading` executes [HtmlLinkRouting.decide] —
 *   http(s)/mailto/tel taps open in the default external app via
 *   `ACTION_VIEW`; fragment/same-document navigation stays inside; every
 *   other scheme stays blocked exactly as before.
 * - 6b selection: per [HtmlSelectionPolicy] the WebView is explicitly
 *   long-clickable and NO long-click listener is installed on it, so a
 *   long-press reaches the WebView's own selection start (handles +
 *   Cut/Copy/Paste toolbar) unconsumed.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreview(
    html: String,
    truncated: Boolean = false,
    modifier: Modifier = Modifier,
    // vc208: the shared persisted text scale (the TXT viewer's zoom-button
    // scale), applied as the WebView's textZoom percent via
    // textZoomPercentForScale — at creation and whenever it changes, so the
    // HTML zoom buttons step the page exactly like the TXT buttons step
    // text. Pinch zoom stays off (HtmlWebViewPolicy.SUPPORT_ZOOM untouched).
    textScale: Float = 1f
) {
    // The html most recently handed to the WebView: the AndroidView factory runs
    // once per view, so a new document arriving in the same composition slot (the
    // in-zip pager reuses the slot for the next entry) must be loaded explicitly —
    // before this, the first document stayed on screen for every later one.
    var loadedHtml by remember { mutableStateOf<String?>(null) }
    // SF-3: set when the WebView's renderer dies. The view must NOT be
    // destroyed inside the callback — it is still in composition and a later
    // update could load into the destroyed view. Instead the flag removes
    // the AndroidView from composition, and onRelease does the destroy.
    var rendererGone by remember { mutableStateOf(false) }
    // vc209 item 1a: before giving up to the flag above, a dead renderer is
    // first replaced in place — the count keys the AndroidView below, so
    // incrementing it removes the dead view (onRelease destroys it) and
    // composes a fresh one that reloads the same document. Bounded by
    // HtmlRenderPolicy.MAX_RENDERER_RECREATIONS so a page that kills every
    // renderer cannot loop recreations forever; the next death after the
    // bound lands on the rendererGone fallback text as before.
    var rendererRecreations by remember { mutableIntStateOf(0) }
    // vc189 Note 21 ghost fix: one opaque surface colour behind and inside the
    // WebView, so a stale compositor tile can never show a second state
    // through a transparent gap (HtmlRepaintPolicy.OPAQUE_BACKGROUND).
    val surfaceColor = MaterialTheme.colorScheme.surface
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(surfaceColor)
    ) {
        Text(
            text = stringResource(Res.string.preview_html_safe_mode),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (truncated) {
            Text(
                text = stringResource(Res.string.preview_truncated_download_view),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (rendererGone) {
            Text(
                text = stringResource(Res.string.preview_html_renderer_gone),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        } else {
        // vc209 item 1a: keyed by the recreation count — see
        // rendererRecreations above. A count change disposes the dead view
        // through the same onRelease teardown and composes its replacement.
        key(rendererRecreations) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    // vc209 item 1a: software layer per HtmlRenderPolicy —
                    // the raster is bounded to one view-sized bitmap instead
                    // of a hardware tile grid over the whole dense page.
                    if (HtmlRenderPolicy.SOFTWARE_LAYER) {
                        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    }
                    // vc209 item 6b: long-clickable, and deliberately NO
                    // setOnLongClickListener anywhere in this file — a
                    // consuming listener would swallow the long-press the
                    // WebView's native text selection starts from
                    // (HtmlSelectionPolicy).
                    isLongClickable = HtmlSelectionPolicy.LONG_CLICKABLE
                    // vc189 Note 21 ghost fix: opaque background on the view
                    // itself (HtmlRepaintPolicy.OPAQUE_BACKGROUND).
                    if (HtmlRepaintPolicy.OPAQUE_BACKGROUND) {
                        setBackgroundColor(surfaceColor.toArgb())
                    }
                    settings.javaScriptEnabled = HtmlWebViewPolicy.JAVA_SCRIPT_ENABLED
                    settings.domStorageEnabled = HtmlWebViewPolicy.DOM_STORAGE_ENABLED
                    settings.allowFileAccess = HtmlWebViewPolicy.ALLOW_FILE_ACCESS
                    settings.allowContentAccess = HtmlWebViewPolicy.ALLOW_CONTENT_ACCESS
                    settings.allowFileAccessFromFileURLs =
                        HtmlWebViewPolicy.ALLOW_FILE_ACCESS_FROM_FILE_URLS
                    settings.allowUniversalAccessFromFileURLs =
                        HtmlWebViewPolicy.ALLOW_UNIVERSAL_ACCESS_FROM_FILE_URLS
                    settings.blockNetworkLoads = HtmlWebViewPolicy.BLOCK_NETWORK_LOADS
                    settings.javaScriptCanOpenWindowsAutomatically =
                        HtmlWebViewPolicy.JAVA_SCRIPT_CAN_OPEN_WINDOWS_AUTOMATICALLY
                    settings.setSupportMultipleWindows(HtmlWebViewPolicy.SUPPORT_MULTIPLE_WINDOWS)
                    settings.mediaPlaybackRequiresUserGesture =
                        HtmlWebViewPolicy.MEDIA_PLAYBACK_REQUIRES_USER_GESTURE
                    settings.loadWithOverviewMode = HtmlWebViewPolicy.LOAD_WITH_OVERVIEW_MODE
                    settings.useWideViewPort = HtmlWebViewPolicy.USE_WIDE_VIEW_PORT
                    settings.setSupportZoom(HtmlWebViewPolicy.SUPPORT_ZOOM)
                    // vc208: button zoom only — the shared text scale as the
                    // page's text size; SUPPORT_ZOOM above stays false, so
                    // no pinch gesture can change it behind the buttons.
                    settings.textZoom = textZoomPercentForScale(textScale)
                    // vc209 item 6a: execute HtmlLinkRouting's pure decision.
                    // INTERNAL lets the WebView navigate (returns false);
                    // EXTERNAL hands the URL to the default browser / mail /
                    // dialer app and consumes the tap (returns true);
                    // BLOCKED consumes the tap and does nothing, exactly the
                    // pre-vc209 refusal for every non-document scheme.
                    fun routeNavigation(url: String?): Boolean =
                        when (HtmlLinkRouting.decide(url)) {
                            HtmlLinkDecision.INTERNAL -> false
                            HtmlLinkDecision.EXTERNAL -> {
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url?.trim()))
                                    )
                                } catch (failure: ActivityNotFoundException) {
                                    // No app can take this link: swallow the
                                    // tap rather than letting the WebView try
                                    // to load the URL itself.
                                }
                                true
                            }
                            HtmlLinkDecision.BLOCKED -> true
                        }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = routeNavigation(request?.url?.toString())

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            url: String?
                        ): Boolean = routeNavigation(url)

                        /**
                         * Subresources follow [htmlSubresourceAllowed]: only what
                         * the document already carries (`data:`/`about:`) loads;
                         * anything else gets an empty response instead of a fetch.
                         * The main-frame loadData document itself never passes
                         * through here.
                         */
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val url = request?.url?.toString()
                            return if (htmlSubresourceAllowed(url)) {
                                null
                            } else {
                                WebResourceResponse(
                                    "text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))
                                )
                            }
                        }

                        /**
                         * A dead renderer must never take the app with it: consume
                         * the event and drop the WebView (the platform crashes the
                         * whole app when this is left unhandled). The preview is
                         * gone, but the app — and the file list behind it — lives.
                         */
                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            // Do not destroy here (SF-3): the view is still
                            // composed. vc209 item 1a: first recreate in
                            // place — bumping the count re-keys the
                            // AndroidView, composition removes the dead view
                            // (onRelease destroys it; every teardown step is
                            // a safe no-op on a dead renderer) and composes
                            // a fresh WebView that reloads the document.
                            // Only once the recreation bound is spent does
                            // the flag swap in the fallback text instead.
                            if (rendererRecreations < HtmlRenderPolicy.MAX_RENDERER_RECREATIONS) {
                                rendererRecreations++
                            } else {
                                rendererGone = true
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            // vc189 Note 21 ghost fix: one forced full repaint
                            // of the committed document (its DOMContentLoaded
                            // localStorage restore included), so pre-restore
                            // tiles are not left for scrolling to expose
                            // (HtmlRepaintPolicy.INVALIDATE_ON_PAGE_FINISHED).
                            if (HtmlRepaintPolicy.INVALIDATE_ON_PAGE_FINISHED) {
                                view?.invalidate()
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            // Defence in depth alongside shouldOverrideUrlLoading:
                            // a main-frame load that is not the document itself or
                            // a fragment jump inside it is stopped immediately.
                            // vc209 item 6a: the test is the routing decision, so
                            // an EXTERNAL load that somehow reached here (a
                            // redirect chain the override never saw) is stopped
                            // too — the intent hand-off happens only in
                            // routeNavigation, never twice.
                            if (url != null && HtmlLinkRouting.decide(url) != HtmlLinkDecision.INTERNAL) {
                                view?.stopLoading()
                            }
                            super.onPageStarted(view, url, favicon)
                        }
                    }
                    // Tapping a download link is a no-op, not a navigation attempt
                    // the WebView would otherwise try to load on its own.
                    setDownloadListener { _, _, _, _, _ -> }
                    loadedHtml = html
                    loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                }
            },
            update = { webView ->
                // vc208: a scale change from the zoom buttons re-applies to
                // the live view (no reload — textZoom reflows in place).
                webView.settings.textZoom = textZoomPercentForScale(textScale)
                if (!rendererGone && loadedHtml != html) {
                    loadedHtml = html
                    webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                }
            },
            onRelease = { webView ->
                // vc189 Note 21: quiesce-then-destroy, in the exact order
                // HtmlTeardownPolicy pins (host-tested as data in
                // TextPreviewsTest). The blank load and the pause run while
                // the REAL client above is still installed, so a renderer
                // death during quiesce is handled by its onRenderProcessGone
                // instead of the bare client's default (false ⇒ app crash);
                // destroy then meets a blank, paused, detached view — the
                // same quiescent condition that made the passive
                // view-and-switch path safe all along. No step suspends or
                // waits on a callback: if the renderer is already dead every
                // step is still a safe no-op on the way to destroy().
                for (step in HtmlTeardownPolicy.RELEASE_STEPS) {
                    when (step) {
                        HtmlReleaseStep.STOP_LOADING -> webView.stopLoading()
                        HtmlReleaseStep.LOAD_BLANK ->
                            webView.loadUrl(HtmlTeardownPolicy.QUIESCE_URL)
                        HtmlReleaseStep.PAUSE -> webView.onPause()
                        HtmlReleaseStep.DETACH_FROM_PARENT ->
                            (webView.parent as? ViewGroup)?.removeView(webView)
                        HtmlReleaseStep.SWAP_CLIENT ->
                            webView.webViewClient = WebViewClient()
                        HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER ->
                            webView.setDownloadListener(null)
                        HtmlReleaseStep.DESTROY -> webView.destroy()
                    }
                }
            }
        )
        } // key(rendererRecreations)
        }
    }
}
