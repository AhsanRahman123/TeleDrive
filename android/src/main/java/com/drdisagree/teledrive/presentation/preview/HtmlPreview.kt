package com.drdisagree.teledrive.presentation.preview

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.MotionEvent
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.drdisagree.teledrive.core.files.HtmlInteropPolicy
import com.drdisagree.teledrive.presentation.common.LocalShowSnackbarMessage
import com.drdisagree.teledrive.core.files.HtmlLoadedDocumentTracker
import com.drdisagree.teledrive.core.files.HtmlLinkDecision
import com.drdisagree.teledrive.core.files.HtmlLinkRouting
import com.drdisagree.teledrive.core.files.HtmlReleaseStep
import com.drdisagree.teledrive.core.files.HtmlRenderPolicy
import com.drdisagree.teledrive.core.files.HtmlRepaintPolicy
import com.drdisagree.teledrive.core.files.HtmlSelectionPolicy
import com.drdisagree.teledrive.core.files.HtmlTeardownPolicy
import com.drdisagree.teledrive.core.files.HtmlWebViewPolicy
import com.drdisagree.teledrive.core.files.htmlAnchorSelectionScript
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
 * vc189 Note 21 teardown (SUPERSEDED by vc210 below): the release then
 * executed a quiesce-then-destroy sequence — stop, load `about:blank`,
 * pause, manual detach, client swap, destroy. vc210's log analysis (see
 * the vc210 paragraph below) showed that sequence starting a navigation
 * and rearranging the view hierarchy during the pager's disposal, and it
 * was replaced. Interactivity is untouched throughout: scripts and DOM
 * storage stay exactly as [HtmlWebViewPolicy] pins them.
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
 * - 1a rendering: per [HtmlRenderPolicy] the WebView then rendered in a
 *   SOFTWARE layer (vc210: removed — see the vc210 paragraph below; the
 *   inference behind it is refuted by the vc209 log's actual signature),
 *   and a renderer death now recreates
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
 *
 * vc210 (the vc209 log's REAL crash signature — five identical
 * `IllegalStateException: LayoutNode should be attached to an owner`
 * deaths on the main thread inside View.draw/dispatchDraw through
 * AndroidView-interop frames, repro: interact with the page, then switch
 * files in the pager):
 * - Release starts NOTHING and removes NOTHING (see
 *   [HtmlTeardownPolicy]): the vc189 release loaded `about:blank` and
 *   manually detached the view in the middle of the pager's disposal of
 *   the interop node, and never cleared the focus the interaction had
 *   given the WebView. The new sequence is clear-focus → stop → pause →
 *   clear download listener → destroy, real client installed throughout.
 * - Client callbacks never write Compose state synchronously
 *   ([HtmlInteropPolicy.DEFER_CALLBACK_STATE_CHANGES]): the
 *   renderer-gone recreation/fallback decision is posted to the view's
 *   queue, so no recomposition can dispose this AndroidView in the
 *   middle of the traversal that delivered the callback.
 * - `update` touches the view only while it is attached to a window and
 *   only writes textZoom on a real change
 *   ([HtmlInteropPolicy.UPDATE_REQUIRES_ATTACHED_VIEW] /
 *   [HtmlInteropPolicy.UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM]).
 * - Speed: the vc209 SOFTWARE layer is gone ([HtmlRenderPolicy]) — the
 *   log proves the deaths were the Compose owner exception above, not
 *   GPU raster, and the software layer's CPU re-raster per scroll frame
 *   was the reported lag. The WebView is back on a HARDWARE layer.
 * - Zoom reachability: built-in zoom is enabled with its on-screen
 *   buttons hidden ([HtmlWebViewPolicy.SUPPORT_ZOOM] and companions), so
 *   at the pill's 300% textZoom the user can pinch out to fit the page
 *   width and pan to every part of it; the pill and the shared persisted
 *   scale are unchanged.
 *
 * vc211 (the vc210 build STILL crashed on ARRIVAL at any HTML — three
 * identical deaths 2026-12-06 02:19–02:23, retraced exactly against the
 * rebuilt vc210 mapping): the place phase, not teardown. The retraced
 * stack places a pager page whose ROOT node is this composable's
 * Column (in the in-zip overlay the Html branch's page root is
 * HtmlPreview itself; no Box frames intervene) and a direct child of
 * that Column is already detached (owner == null at
 * Column.placeHelper). The relayout is draw-triggered
 * (dispatchDraw → measureAndLayout → remeasureAndRelayoutIfNeeded,
 * with a LayoutNode.replace inside the loop), and the pager
 * subcomposes the arriving page during its measure pass. The one
 * app-level snapshot write executed inside that subcomposition was
 * the factory's `loadedHtml = html`: `loadedHtml` was snapshot state
 * read by AndroidView's `update` under snapshot observation during
 * layout, so the factory write invalidated a layout-phase read and
 * forced a second relayout within the same draw, restructuring the
 * just-created interop subtree while the first pass's MeasuredPage
 * still placed it. Fix: the loaded-document bookkeeping now lives in
 * [HtmlLoadedDocumentTracker], a plain non-snapshot holder
 * ([HtmlInteropPolicy.FACTORY_WRITES_SNAPSHOT_STATE] = false) — the
 * factory and `update` share it without ever touching the snapshot
 * system. Everything vc210 won stays: hardware layer, native pinch
 * zoom, the start-nothing/remove-nothing teardown, posted callback
 * state changes, attached-only update.
 *
 * vc214 (item 1-HTML, additive only): the selection contract gains ONE
 * scoped long-click listener — see [HtmlSelectionPolicy] and the
 * registration in the factory below. It consumes anchor hits only and
 * selects the anchor's text through the DOM selection API; every other
 * long-press returns false unconsumed, and the load/update/teardown
 * logic is byte-identical to vc212.
 *
 * vc218 (item D, additive only, inside the same scoped listener): the
 * vc214 ceiling the vc214 report flagged as phone-owed is CONFIRMED on
 * vc217 — on Pranto's phone the anchor DOM selection appears but his
 * WebView build never raises the ActionMode toolbar for it, so there
 * is still no Copy to press (plain-text selection in the same viewer
 * raises a working toolbar, so the gap is specific to the
 * programmatic anchor selection). The anchor branch of the existing
 * listener therefore ALSO copies the hit test's URL straight to the
 * clipboard and shows a "Link copied" toast
 * ([HtmlSelectionPolicy.ANCHOR_LONG_PRESS_COPIES_LINK_URL]) — a copy
 * path that never depends on the ActionMode. The DOM selection still
 * runs exactly as in vc214 (builds that do raise the toolbar keep it),
 * non-anchor presses still return false, taps still route through
 * vc209 link routing, and the load/update/teardown logic is
 * byte-identical to vc212.
 *
 * vc219 (items B+C, selection layer only): the vc218 call-site inset
 * is removed in PreviewScreen (item B — full-width vc217 geometry
 * restored; nothing changes in this file for it). For item C
 * ("sometimes copying one link makes highlighted another"), the
 * scoped listener now also records ACTION_MOVE points (the hit test
 * reads the finger's resting position, not its DOWN position), and
 * [htmlAnchorSelectionScript] treats the hit test's extra as the
 * pressed link's identity — the same value the clipboard receives —
 * using the press point only to disambiguate duplicate-href anchors.
 * Load/update/teardown logic remains byte-identical to vc212.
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
    // text. vc210: pinch zoom is additionally enabled for reachability
    // (HtmlWebViewPolicy.SUPPORT_ZOOM) but never writes this scale.
    textScale: Float = 1f,
    // vc240: host-overlay seam only — the host shows its loading
    // overlay until the page reports finished. No viewer behaviour
    // changes; default keeps every existing call identical.
    onPageFinished: () -> Unit = {},
    // vc265 document Find seam only: registration into the host
    // toolbar (null = no find button). Search/highlight/clear run
    // as injected scripts (HtmlFind.kt); load, update, teardown,
    // link routing and selection are untouched.
    findRegistrar: DocFindRegistrar? = null
) {
    // The html most recently handed to the WebView: the AndroidView factory runs
    // once per view, so a new document arriving in the same composition slot (the
    // in-zip pager reuses the slot for the next entry) must be loaded explicitly —
    // before this, the first document stayed on screen for every later one.
    // vc211: tracked in a plain NON-snapshot holder, never in snapshot
    // state (HtmlInteropPolicy.FACTORY_WRITES_SNAPSHOT_STATE). The
    // factory runs during the pager's measure-phase subcomposition of
    // an arriving page; the old snapshot write there (`loadedHtml =
    // html`) invalidated the snapshot-observed reads AndroidView's
    // `update` makes of the same state and forced a second relayout
    // inside the same dispatchDraw, in which the just-created interop
    // subtree was restructured while the pager's first pass still
    // placed it — the vc210 arrival crash (LayoutNode owner null at
    // Column.placeHelper under MeasuredPage.place). A plain holder
    // cannot invalidate anything, in either direction.
    val loadedDocument = remember { HtmlLoadedDocumentTracker() }
    // vc231: the link-copy confirmation shows on the host screen's
    // swipe-dismissable snackbar, not a Toast. Captured updated-state
    // because the WebView long-click callback outlives recompositions.
    val showSnackbarMessage = rememberUpdatedState(LocalShowSnackbarMessage.current)
    val pageFinishedCallback = rememberUpdatedState(onPageFinished)
    // vc265 Find: the live WebView in a plain non-snapshot holder
    // (the vc211 factory rule — no snapshot write in the factory).
    val findWebView = remember { arrayOfNulls<WebView>(1) }
    val findController = remember { DocFindController() }
    val findResearch = remember { arrayOfNulls<() -> Unit>(1) }
    var rendererGoneForFind by remember { mutableStateOf(false) }
    DisposableEffect(findRegistrar, findController, rendererGoneForFind) {
        if (!rendererGoneForFind) findRegistrar?.register(findController)
        onDispose {
            findRegistrar?.unregister(findController)
            findController.close()
        }
    }
    LaunchedEffect(findController) {
        var current = -1
        var total = 0
        var searchToken = 0
        fun search(query: String) {
            val webView = findWebView[0]
            if (query.isBlank() || webView == null ||
                !webView.isAttachedToWindow
            ) {
                total = 0
                current = -1
                findController.publish(0, -1)
                if (webView?.isAttachedToWindow == true) {
                    webView.evaluateJavascript(htmlFindClearScript(), null)
                }
                return
            }
            val token = ++searchToken
            findController.publish(total, current, searching = true)
            webView.evaluateJavascript(htmlFindSearchScript(query)) { result ->
                if (token != searchToken) return@evaluateJavascript
                total = result?.trim()?.toIntOrNull() ?: 0
                current = if (total > 0) 0 else -1
                findController.publish(total, current)
            }
        }
        findController.onQueryChanged = { search(it) }
        findController.onOpened = {
            if (findController.query.isNotBlank()) {
                search(findController.query)
            }
        }
        findController.onStep = { delta ->
            current = docFindStepIndex(current, total, delta)
            findController.publish(total, current)
            val webView = findWebView[0]
            if (current >= 0 && webView?.isAttachedToWindow == true) {
                webView.evaluateJavascript(
                    htmlFindRevealScript(current), null
                )
            }
        }
        findController.onClosed = {
            searchToken++
            total = 0
            current = -1
            findController.publish(0, -1)
            val webView = findWebView[0]
            if (webView?.isAttachedToWindow == true) {
                webView.evaluateJavascript(htmlFindClearScript(), null)
            }
        }
        // Page-finished re-search hook, read by the client below
        // through this holder-shaped callback.
        findResearch[0] = {
            if (findController.open &&
                findController.query.isNotBlank()
            ) {
                search(findController.query)
            }
        }
    }
    // SF-3: set when the WebView's renderer dies. The view must NOT be
    // destroyed inside the callback — it is still in composition and a later
    // update could load into the destroyed view. Instead the flag removes
    // the AndroidView from composition, and onRelease does the destroy.
    var rendererGone by remember { mutableStateOf(false) }
    // vc265: a dead renderer unregisters Find (no dead button).
    LaunchedEffect(rendererGone) { rendererGoneForFind = rendererGone }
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
                    // vc265 Find seam: plain-holder write only.
                    findWebView[0] = this
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    // vc210 item 2: HARDWARE layer per HtmlRenderPolicy —
                    // vc209's software layer is removed (it did not stop
                    // the LayoutNode-owner deaths in the vc209 log, which
                    // are a Compose interop lifecycle crash, not GPU
                    // raster, and its CPU re-raster per scroll frame was
                    // the reported lag). Explicitly set so no inherited
                    // layer type can silently change the policy.
                    if (HtmlRenderPolicy.SOFTWARE_LAYER) {
                        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    } else {
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    }
                    // vc209 item 6b: long-clickable, and deliberately NO
                    // setOnLongClickListener anywhere in this file — a
                    // consuming listener would swallow the long-press the
                    // WebView's native text selection starts from
                    // (HtmlSelectionPolicy).
                    isLongClickable = HtmlSelectionPolicy.LONG_CLICKABLE
                    // vc214 (item 1-HTML): the vc209 note above is
                    // narrowed for anchors only — see HtmlSelectionPolicy.
                    // On Pranto's phone WebView build an anchor
                    // long-press never starts Blink's text selection (the
                    // CI emulator's build does; his verdict overrules
                    // vc212's no-defect disposition), so ONE scoped
                    // listener is now registered. Purely additive
                    // registration: nothing about the load, update or
                    // teardown logic changes. The touch listener only
                    // RECORDS the press point and returns false for every
                    // event (no gesture is intercepted or consumed); the
                    // long-click listener consumes an anchor hit only —
                    // it establishes a DOM selection over the anchor's
                    // text via htmlAnchorSelectionScript, the selection
                    // Chromium's native handles + Copy toolbar hang off —
                    // and returns false for every other hit, so a
                    // plain-text long-press reaches the WebView's native
                    // selection start exactly as in vc209. A tap never
                    // reaches either listener's long-press path and
                    // keeps the vc209 link routing unchanged.
                    if (HtmlSelectionPolicy.LONG_CLICK_LISTENER_INSTALLED) {
                        var lastPressViewX = -1f
                        var lastPressViewY = -1f
                        setOnTouchListener { _, event ->
                            // vc219 (item C): record the finger's
                            // position on MOVE as well as DOWN. The
                            // WebView's own hit test (whose extra the
                            // clipboard copies) is taken where the
                            // finger rests when the long-press fires;
                            // a DOWN-only record let a small finger
                            // roll between DOWN and the long-press
                            // timeout point the DOM selection script
                            // at a neighbouring link in dense lists.
                            // Still records only, returns false for
                            // every event — nothing is intercepted.
                            if (event.actionMasked == MotionEvent.ACTION_DOWN ||
                                event.actionMasked == MotionEvent.ACTION_MOVE
                            ) {
                                lastPressViewX = event.x
                                lastPressViewY = event.y
                            }
                            false
                        }
                        setOnLongClickListener { view ->
                            val webView = view as WebView
                            val hit = webView.hitTestResult
                            if (hit?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE &&
                                HtmlSelectionPolicy.ANCHOR_LONG_PRESS_SELECTS_LINK_TEXT
                            ) {
                                @Suppress("DEPRECATION")
                                val scale = webView.scale
                                val cssX = if (scale > 0f) lastPressViewX / scale else -1f
                                val cssY = if (scale > 0f) lastPressViewY / scale else -1f
                                webView.evaluateJavascript(
                                    htmlAnchorSelectionScript(cssX, cssY, hit.extra),
                                    null
                                )
                                // vc218 (item D): the direct copy path —
                                // see the header KDoc. The hit test's
                                // extra IS the anchor's resolved URL;
                                // copying it here gives a working Copy
                                // for links on builds that never raise
                                // the ActionMode for the programmatic
                                // selection above. The message card is
                                // the visible confirmation the toolbar
                                // would have provided.
                                if (HtmlSelectionPolicy.ANCHOR_LONG_PRESS_COPIES_LINK_URL) {
                                    val linkUrl = hit.extra?.trim().orEmpty()
                                    if (linkUrl.isNotEmpty()) {
                                        val clipboard = context.getSystemService(
                                            Context.CLIPBOARD_SERVICE
                                        ) as? ClipboardManager
                                        clipboard?.setPrimaryClip(
                                            ClipData.newPlainText("link", linkUrl)
                                        )
                                        showSnackbarMessage.value?.invoke("Link copied")
                                    }
                                }
                                true
                            } else {
                                HtmlSelectionPolicy.LONG_CLICK_CONSUMES_NON_ANCHOR_PRESSES
                            }
                        }
                    }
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
                    // vc210 item 3: built-in zoom controls ON (pinch and
                    // double-tap zoom, with two-axis panning of the zoomed
                    // page) but their on-screen buttons hidden — the +/−
                    // pill stays the visible zoom UI. Together with
                    // LOAD_WITH_OVERVIEW_MODE / USE_WIDE_VIEW_PORT above,
                    // a page wider than the screen at 300% textZoom can be
                    // pinched out to fit and panned to every edge: no
                    // content is cut off unreachable.
                    settings.builtInZoomControls = HtmlWebViewPolicy.BUILT_IN_ZOOM_CONTROLS
                    settings.displayZoomControls = HtmlWebViewPolicy.DISPLAY_ZOOM_CONTROLS
                    // vc208: the shared text scale as the page's text size,
                    // stepped by the +/− pill; pinch zoom (above) changes
                    // only the viewport zoom, never this persisted scale.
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
                            // vc210: the state write is POSTED, never done
                            // synchronously in this callback
                            // (HtmlInteropPolicy.DEFER_CALLBACK_STATE_CHANGES)
                            // — this callback can be delivered in the middle
                            // of a draw/layout traversal, and a synchronous
                            // write would schedule the recomposition that
                            // disposes this AndroidView inside that very
                            // traversal (the LayoutNode-owner crash class).
                            // Posted to the view: while composed it runs
                            // right after the traversal; if the view has
                            // already been detached by a page switch, the
                            // action never runs and the (gone) composition
                            // is correctly left alone.
                            view?.post {
                                if (rendererRecreations < HtmlRenderPolicy.MAX_RENDERER_RECREATIONS) {
                                    rendererRecreations++
                                } else {
                                    rendererGone = true
                                }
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
                            // vc210: only invalidate a view that is still
                            // attached — invalidating a detaching view is
                            // draw work aimed at a node Compose may already
                            // have detached (the same crash class).
                            if (HtmlRepaintPolicy.INVALIDATE_ON_PAGE_FINISHED &&
                                view?.isAttachedToWindow == true
                            ) {
                                view.invalidate()
                            }
                            // vc240: tell the host the page landed so its
                            // loading overlay can lift (posted, never a
                            // snapshot write inside the callback itself).
                            view?.post {
                                pageFinishedCallback.value()
                                // vc265: a finished (re)load re-runs
                                // an open Find on the new document.
                                findResearch[0]?.invoke()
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
                    // vc211: plain-holder write only — no snapshot state
                    // is written anywhere in this factory (see the
                    // loadedDocument declaration above).
                    loadedDocument.markLoaded(html)
                    loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                }
            },
            update = { webView ->
                // vc210 (HtmlInteropPolicy): update can be invoked while
                // the pager is disposing this page. Loading into — or
                // re-zooming — a view that is no longer attached to a
                // window posts layout/draw work for an interop node
                // Compose may already have detached, so a detached view
                // is left completely alone; its onRelease destroys it.
                if (!HtmlInteropPolicy.UPDATE_REQUIRES_ATTACHED_VIEW ||
                    webView.isAttachedToWindow
                ) {
                    // vc208: a scale change from the zoom buttons
                    // re-applies to the live view (no reload — textZoom
                    // reflows in place). vc210: only on a REAL change —
                    // re-assigning the same percent on every
                    // recomposition forced a WebView layout pass each
                    // time (UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM).
                    val targetTextZoom = textZoomPercentForScale(textScale)
                    if (!HtmlInteropPolicy.UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM ||
                        webView.settings.textZoom != targetTextZoom
                    ) {
                        webView.settings.textZoom = targetTextZoom
                    }
                    if (!rendererGone && loadedDocument.needsLoad(html)) {
                        loadedDocument.markLoaded(html)
                        webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                    }
                }
            },
            onRelease = { webView ->
                if (findWebView[0] === webView) findWebView[0] = null
                // vc210: start-nothing, remove-nothing teardown, in the
                // exact order HtmlTeardownPolicy pins (host-tested as data
                // in TextPreviewsTest). The vc189 sequence loaded
                // `about:blank` (a NEW navigation whose layout/draw work
                // is posted into the next traversal) and manually removed
                // the view from the parent the AndroidView holder owns —
                // both in the middle of the pager's disposal of this
                // interop node, and neither cleared the focus an
                // interaction had given the view; the vc208/vc209 log
                // signature is a LayoutNode drawn after exactly such a
                // disposal. Now: focus is surrendered first, loads are
                // stopped, the CURRENT document is paused (no new load),
                // the download listener is cleared, and destroy() meets a
                // focus-free, stopped, paused view — with the REAL client
                // still installed (no swap: no load is started here, so
                // the vc188 swap-first window does not reopen, and a late
                // renderer death is still handled by the real client's
                // onRenderProcessGone). Detachment from the parent is the
                // AndroidView holder's own job and is not second-guessed.
                // Every step is synchronous and safe on a dead renderer.
                for (step in HtmlTeardownPolicy.RELEASE_STEPS) {
                    when (step) {
                        HtmlReleaseStep.CLEAR_FOCUS -> webView.clearFocus()
                        HtmlReleaseStep.STOP_LOADING -> webView.stopLoading()
                        HtmlReleaseStep.PAUSE -> webView.onPause()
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
