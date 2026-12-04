package com.drdisagree.teledrive.core.media

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.SafeLog
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure PiP aspect-ratio maths (Int pairs, no android.util.Rational, so
 * it is unit-testable on the plain JVM).
 *
 * The system rejects any PiP ratio outside 1:2.39 .. 2.39:1, so
 * out-of-range ratios clamp to the bound instead of throwing.
 */
object PipAspectRatio {

    const val MIN_RATIO = 1f / 2.39f
    const val MAX_RATIO = 2.39f

    /** The clamped (width, height) for a video of [width]x[height], or null when it has no size. */
    fun clamped(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val value = width.toFloat() / height
        return when {
            value < MIN_RATIO -> 100 to 239
            value > MAX_RATIO -> 239 to 100
            else -> width to height
        }
    }

    /** Ratio equality by value: 1920x1080 and 1280x720 are the SAME ratio. */
    fun sameRatio(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean =
        a.first.toLong() * b.second.toLong() == b.first.toLong() * a.second.toLong()

    /**
     * vc203 Notes 10-11: the DISPLAYED size of a video — coded size
     * with the pixel aspect ratio applied AND the container's
     * rotation metadata honoured. A 90/270-degree rotation swaps the
     * axes: a phone recording coded 1920x1080 with rotation 90 IS a
     * 1080x1920 portrait picture. vc202's displaySize applied only
     * the pixel aspect, so every such video published a LANDSCAPE
     * PiP ratio for a portrait picture — and the framework states
     * the published ratio "does not change upon device rotation" and
     * ignores horizontal<->vertical changes while PiP is shown, so
     * the window could never take the portrait shape (or be enlarged
     * as one) for the whole PiP session. Returns null for no size.
     */
    fun displayedSize(
        width: Int,
        height: Int,
        pixelWidthHeightRatio: Float,
        rotationDegrees: Int
    ): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val displayWidth = (width * pixelWidthHeightRatio)
            .let { kotlin.math.round(it).toInt() }.coerceAtLeast(1)
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return if (normalized == 90 || normalized == 270) {
            height to displayWidth
        } else {
            displayWidth to height
        }
    }

    /**
     * vc203 Note 10: the value that may legally go into
     * PictureInPictureParams.setExpandedAspectRatio, or null when
     * none may. The API contract (android.app.PictureInPictureParams
     * .Builder, API 33): the expanded ratio "must NOT be between
     * 2.39:1 and 1:2.39 (inclusive)" — expanded PiP is the Android TV
     * / large-screen mode for content MORE extreme than the normal
     * PiP range, gated on FEATURE_EXPANDED_PICTURE_IN_PICTURE. vc202
     * passed the CLAMPED ratio — by construction always inside the
     * normal range, i.e. always an illegal expanded value, for every
     * video in both orientations. The only legal use is the true,
     * unclamped displayed ratio of content outside the normal range
     * (e.g. 21:9+ or 9:21+); for ordinary content — landscape AND
     * portrait alike — no expanded ratio is set at all, and phone
     * PiP resize (pinch / double-tap, driven by the normal ratio and
     * the publish discipline) is identical for both orientations.
     */
    fun expandedRatio(width: Int, height: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val value = width.toFloat() / height
        return if (value < MIN_RATIO || value > MAX_RATIO) width to height else null
    }

    /**
     * vc206: the ONE mapping from a video's coded size to the ratio
     * that may be published to the system — displayed size (pixel
     * aspect + rotation honoured) composed with the legal-band
     * clamp. This is exactly the composition the publish path
     * performs (MediaPlayer's toRational produces the displayed
     * size; [clamped] is applied in PipController), pinned end to
     * end so a test can prove, for every orientation class, that
     * the published value is inside 1:2.39 .. 2.39:1 and is the
     * intended shape — e.g. a 9:16 portrait video publishes
     * 1080x1920 (0.5625, inside the band, unclamped), and a taller
     * than 1:2.39 video publishes the closest legal 100x239 with
     * the picture letterboxed by the player, never an illegal
     * value the system would reject.
     */
    fun publishedSize(
        width: Int,
        height: Int,
        pixelWidthHeightRatio: Float,
        rotationDegrees: Int
    ): Pair<Int, Int>? {
        val displayed = displayedSize(width, height, pixelWidthHeightRatio, rotationDegrees)
            ?: return null
        return clamped(displayed.first, displayed.second)
    }

    /** True when [ratio]'s value lies inside the system's legal PiP band (inclusive). */
    fun isInLegalBand(ratio: Pair<Int, Int>): Boolean {
        if (ratio.first <= 0 || ratio.second <= 0) return false
        val value = ratio.first.toFloat() / ratio.second
        return value in MIN_RATIO..MAX_RATIO
    }
}

/**
 * vc203 Notes 11 + 12-addendum: the pure seek maths and labels the
 * PiP rewind / fast-forward RemoteActions and the main player's
 * transport buttons share. The step is ALWAYS the player's
 * double-tap seek interval setting (UserPreferences
 * .doubleTapSeekSeconds, sanitised to >= 1 by the same rule the
 * double-tap gesture uses): preset 5 shows and jumps 5, preset 10
 * shows and jumps 10, a custom value shows and jumps that value.
 * Nothing here carries a fixed 10.
 */
object PipSeek {

    /** The RemoteAction title for a PiP seek action: the set value, verbatim. */
    fun title(forward: Boolean, seekSeconds: Int): String {
        val seconds = seekSeconds.coerceAtLeast(1)
        return if (forward) "Forward $seconds" else "Rewind $seconds"
    }

    /** Where a seek of [seekSeconds] lands, clamped to [0, durationMs] when the duration is known. */
    fun targetMs(positionMs: Long, durationMs: Long, seekSeconds: Int, forward: Boolean): Long {
        val stepMs = seekSeconds.coerceAtLeast(1).toLong() * 1_000L
        val raw = if (forward) positionMs + stepMs else positionMs - stepMs
        val floored = raw.coerceAtLeast(0L)
        return if (durationMs > 0L) floored.coerceAtMost(durationMs) else floored
    }
}

/**
 * Pure PiP decisions (vc202 W7, note 12).
 *
 * Why this exists: AOSP computes the PiP window's bounds — the default
 * size AND the maximum the user can expand to — from the aspect ratio
 * the app currently publishes, and a PictureInPictureParams update
 * carrying a changed aspect ratio recomputes the bounds toward the
 * default size. So params must be maintained with discipline: publish
 * once per GENUINE ratio change, never re-publish an unchanged ratio
 * (a stream re-reporting the same picture at another coded size is not
 * a change), and never rebuild them per playback/state tick.
 */
object PipPolicy {

    /** PiP may be entered only when every condition holds. */
    fun shouldEnter(
        userEnabled: Boolean,
        systemSupported: Boolean,
        secureWindow: Boolean,
        hasVideo: Boolean
    ): Boolean = userEnabled && systemSupported && !secureWindow && hasVideo

    /** True only when [next] genuinely differs from what was last published. */
    fun shouldPublish(previous: Pair<Int, Int>?, next: Pair<Int, Int>?): Boolean = when {
        previous == null && next == null -> false
        previous == null || next == null -> true
        else -> !PipAspectRatio.sameRatio(previous, next)
    }

    /**
     * vc205 (report 84 note 8): a sourceRectHint may only be ACCEPTED
     * from the full-screen layout. The hint is, by the API contract,
     * the video rect in the activity's window for the enter/exit
     * transition — the bounds the system anchors those animations
     * (and the window's resting position) to. While PiP is up, the
     * stage IS the PiP window, so every layout pass during a user
     * resize reports the PiP window's own small rect; storing it
     * meant the next params publish (e.g. a play/pause actions
     * update) carried a PiP-sized, PiP-positioned hint, and the
     * window parked/anchored oddly at the edges. Freeze the last
     * full-screen hint for the whole PiP session; fresh full-screen
     * rects are accepted again the moment PiP exits, which is also
     * the exit-animation update the docs describe.
     */
    fun shouldAcceptSourceRect(inPipMode: Boolean): Boolean = !inPipMode

    /**
     * vc205 (report 84 note 8): while PiP is up, a params publish
     * that DROPS the aspect ratio must be deferred, never sent. A
     * PictureInPictureParams built with no aspect ratio leaves the
     * system to fall back to its default PiP bounds — an expanded
     * window snaps back toward the default size — and the follow-up
     * publish restoring the ratio recomputes the bounds again. Such
     * null-ratio states arise transiently when an offer is cleared
     * and re-offered around a state flip (the vc203 effects did
     * exactly this on every play/pause and ratio re-report). Outside
     * PiP the same publish is harmless and goes out at once; the
     * deferred state is flushed when PiP exits (see
     * PipController.onModeChanged).
     */
    fun shouldDeferNullRatioPublish(inPipMode: Boolean, nextRatio: Pair<Int, Int>?): Boolean =
        inPipMode && nextRatio == null

    /**
     * vc206 (report 87 note 2 — the last-chance portrait fix): while
     * PiP is up, a ratio CHANGE is never published either. vc205
     * deferred only ratio-less publishes; a genuine change still
     * went out live. The portrait-only publish that can occur
     * mid-PiP is exactly such a change: for the common streamed
     * phone recording (coded landscape, rotation metadata 90/270)
     * the size arrives first and the track's rotation arrives
     * after — possibly after PiP entry — so the offered ratio
     * flips landscape -> portrait mid-session; a pixel-aspect
     * correction re-report does the same for coded-portrait
     * files. On the AOSP shell a mid-PiP ratio publish recomputes
     * the window's bounds toward the default size and rebuilds
     * the pinch min/max constraints (PipTouchHandler
     * .updateMinMaxSize is driven by ratio changes); the
     * framework's own stance is that the published ratio "does
     * not change upon device rotation" and orientation-class
     * changes are not applied while PiP is shown. Landscape
     * content never produces this publish (its ratio is stable
     * from the first size report), which is why landscape resize
     * worked from vc205 and portrait did not. The entry ratio is
     * therefore frozen for the whole PiP session: publishes that
     * must still flow (playback actions, auto-enter eligibility)
     * are built with the ENTRY ratio, and the pending ratio is
     * flushed by the normal publish path the moment PiP exits
     * (PipController.onModeChanged). Outside PiP nothing is
     * frozen — pre-entry publishes go out as before, so the
     * ratio PiP enters with is the latest true displayed ratio.
     */
    fun shouldFreezeRatioChange(
        inPipMode: Boolean,
        published: Pair<Int, Int>?,
        next: Pair<Int, Int>?
    ): Boolean =
        inPipMode && published != null && next != null &&
            !PipAspectRatio.sameRatio(published, next)

    /**
     * The in-PiP playback actions, in display order. The system
     * truncates the list to Activity.getMaxNumPictureInPictureActions()
     * — 3 on phones — and play/pause is the one that must never be
     * crowded out, so the selection is built to the cap, never over it.
     *
     * vc203 Note 11: when the player offers seek (every video player
     * does), rewind / fast-forward take the two side slots —
     * [REWIND, PLAY_PAUSE, FAST_FORWARD] — and previous/next give
     * way. That is the trade modern players make in PiP (YouTube's
     * PiP likewise drops track-skipping when slots are scarce): seek
     * works on every video, including the single-file case where
     * prev/next do not exist, while prev/next remain one tap away in
     * the full player. Without seek offered, the vc202 selection is
     * unchanged: previous (only when the player has one), play/pause
     * (always), next (only when the player has one).
     */
    fun actionSelection(
        hasPrevious: Boolean,
        hasNext: Boolean,
        hasSeek: Boolean = false
    ): List<PipPlaybackAction> =
        if (hasSeek) {
            listOf(
                PipPlaybackAction.REWIND,
                PipPlaybackAction.PLAY_PAUSE,
                PipPlaybackAction.FAST_FORWARD
            )
        } else {
            buildList {
                if (hasPrevious) add(PipPlaybackAction.PREVIOUS)
                add(PipPlaybackAction.PLAY_PAUSE)
                if (hasNext) add(PipPlaybackAction.NEXT)
            }
        }
}

/** A playback control the user can tap inside the PiP window. */
enum class PipPlaybackAction { PLAY_PAUSE, NEXT, PREVIOUS, REWIND, FAST_FORWARD }

/**
 * A FLAG_SECURE window shows as black in picture-in-picture, so app lock and screenshot blocking
 * withdraw the feature.
 */
class PipController(context: Context) {

    private val appContext = context.applicationContext

    private val supported =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private val _inPipMode = MutableStateFlow(false)
    val inPipMode: StateFlow<Boolean> = _inPipMode.asStateFlow()

    private val _available = MutableStateFlow(false)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private var aspectRatio: Rational? = null
    private var owner: Any? = null
    private var secureWindow = false

    /** vc202 W7: the user's PiP toggle (UserPreferences.pictureInPicture); default on. */
    private var userEnabled = true

    private var activityRef: WeakReference<Activity>? = null

    /** The clamped ratio last pushed to the system via setPictureInPictureParams / enter. */
    private var publishedRatio: Pair<Int, Int>? = null

    /** The auto-enter eligibility last pushed with [publishedRatio]. */
    private var publishedAutoEnter: Boolean? = null

    /** The actions fingerprint last pushed with [publishedRatio]. */
    private var publishedActionsKey: String? = null

    /** vc206: the pending (frozen) in-PiP ratio last logged, so the freeze is logged once per value. */
    private var loggedFrozenRatio: Pair<Int, Int>? = null

    // In-PiP playback actions (RemoteActions), offered by the live player.
    private var playbackOwner: Any? = null
    private var playbackPlaying = false
    private var playbackHasNext = false
    private var playbackHasPrevious = false
    /** vc203 Note 11: the offered seek step in seconds; 0 = no seek actions. */
    private var playbackSeekSeconds = 0
    private var actionHandler: ((PipPlaybackAction) -> Unit)? = null

    /** Window bounds of the video stage, for the PiP transition hint. */
    private var sourceRect: Rect? = null

    private var receiverRegistered = false

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = when (intent?.action) {
                ACTION_PLAY_PAUSE -> PipPlaybackAction.PLAY_PAUSE
                ACTION_NEXT -> PipPlaybackAction.NEXT
                ACTION_PREVIOUS -> PipPlaybackAction.PREVIOUS
                ACTION_REWIND -> PipPlaybackAction.REWIND
                ACTION_FAST_FORWARD -> PipPlaybackAction.FAST_FORWARD
                else -> null
            } ?: return
            actionHandler?.invoke(action)
        }
    }

    /** Several composed pages publish here, so only the owner of the current ratio may clear it. */
    fun offerVideo(owner: Any, ratio: Rational?) {
        if (ratio == null) {
            if (this.owner != owner) return
            this.owner = null
            sourceRect = null
        } else {
            this.owner = owner
        }
        aspectRatio = ratio
        refresh()
        publishParamsIfChanged()
    }

    /**
     * The live player offers its playback state so the PiP window can
     * carry working play/pause (and prev/next where the player has
     * them) as RemoteActions. Republishing ACTIONS never recomputes
     * PiP bounds — only an aspect-ratio change does — so state flips
     * are safe while PiP is up.
     */
    fun offerPlayback(
        owner: Any,
        playing: Boolean,
        hasNext: Boolean,
        hasPrevious: Boolean,
        seekSeconds: Int = 0,
        handler: (PipPlaybackAction) -> Unit
    ) {
        playbackOwner = owner
        playbackPlaying = playing
        playbackHasNext = hasNext
        playbackHasPrevious = hasPrevious
        // vc203 Note 11: the step comes from the player's double-tap
        // seek interval setting, sanitised by the same >= 1 rule.
        playbackSeekSeconds = if (seekSeconds > 0) seekSeconds.coerceAtLeast(1) else 0
        actionHandler = handler
        publishParamsIfChanged()
    }

    fun clearPlayback(owner: Any) {
        if (playbackOwner !== owner) return
        playbackOwner = null
        actionHandler = null
        playbackSeekSeconds = 0
        publishParamsIfChanged()
    }

    /** Stage bounds from the current video owner, for sourceRectHint. */
    fun offerSourceRect(owner: Any, rect: Rect?) {
        if (this.owner !== owner) return
        // vc205: freeze the hint while PiP is up — the rects reported
        // then are the PiP window's own bounds, not the full-screen
        // video rect the hint contract requires (PipPolicy
        // .shouldAcceptSourceRect).
        if (!PipPolicy.shouldAcceptSourceRect(_inPipMode.value)) return
        sourceRect = rect
    }

    fun setSecureWindow(secure: Boolean) {
        secureWindow = secure
        refresh()
        publishParamsIfChanged()
    }

    /** vc202 W7: MainActivity feeds the PiP preference here (one source of truth). */
    fun setUserEnabled(enabled: Boolean) {
        if (userEnabled == enabled) return
        userEnabled = enabled
        refresh()
        publishParamsIfChanged()
    }

    /** The host activity registers so params can be maintained while it lives. */
    fun registerActivity(activity: Activity) {
        activityRef = WeakReference(activity)
        registerActionReceiver()
        publishParamsIfChanged()
    }

    fun unregisterActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
            unregisterActionReceiver()
        }
    }

    private fun registerActionReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_PLAY_PAUSE)
            addAction(ACTION_NEXT)
            addAction(ACTION_PREVIOUS)
            addAction(ACTION_REWIND)
            addAction(ACTION_FAST_FORWARD)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext, actionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.onSuccess { receiverRegistered = true }
    }

    private fun unregisterActionReceiver() {
        if (!receiverRegistered) return
        runCatching { appContext.unregisterReceiver(actionReceiver) }
        receiverRegistered = false
    }

    fun onModeChanged(inPip: Boolean) {
        _inPipMode.value = inPip
        // vc206: the mode transitions are part of the PiP evidence
        // trail in the exported app log (see publishParamsIfChanged).
        SafeLog.w(
            TAG,
            "pip mode changed: inPip=$inPip publishedRatio=${publishedRatio.logText()} " +
                "offeredRatio=${aspectRatio.logText()}"
        )
        // vc205: leaving PiP flushes any publish that was deferred
        // while PiP was up (a dropped ratio / disarm must still reach
        // the system once the window is full-screen again, where it
        // can no longer disturb PiP bounds). vc206: the same flush
        // now also delivers a ratio change that was frozen while
        // PiP was up (PipPolicy.shouldFreezeRatioChange) — with
        // inPip now false, nothing is frozen or deferred.
        if (!inPip) publishParamsIfChanged()
    }

    fun enter(activity: Activity): Boolean {
        if (!_available.value) return false
        val ratio = aspectRatio ?: return false
        return runCatching {
            val entered = activity.enterPictureInPictureMode(buildParams(ratio))
            if (entered) {
                publishedRatio = PipAspectRatio.clamped(ratio.numerator, ratio.denominator)
                publishedAutoEnter = autoEnterEligible()
                publishedActionsKey = actionsKey()
                // vc206: record the exact ratio PiP was entered with,
                // so a phone test can be checked against the log: if
                // this line shows the portrait ratio and no publish
                // follows during a resize attempt, the app side is
                // proven and any remaining failure is the shell's.
                SafeLog.w(
                    TAG,
                    "pip entered: offeredRatio=${ratio.logText()} " +
                        "publishedRatio=${publishedRatio.logText()}"
                )
            }
            entered
        }.getOrDefault(false)
    }

    /**
     * Keeps the system-side params current WITHOUT resetting the PiP
     * window: setPictureInPictureParams is called only when the clamped
     * ratio genuinely changed (see [PipPolicy.shouldPublish]) or the
     * auto-enter eligibility flipped. Re-publishing an unchanged ratio
     * mid-PiP is what snapped an expanded window back to default size.
     */
    private fun publishParamsIfChanged() {
        val activity = activityRef?.get() ?: return
        val ratio = aspectRatio
        val clamped = ratio?.let { PipAspectRatio.clamped(it.numerator, it.denominator) }
        val autoEnter = autoEnterEligible()
        val actions = actionsKey()
        val ratioChanged = PipPolicy.shouldPublish(publishedRatio, clamped)
        val autoEnterChanged = publishedAutoEnter != autoEnter
        val actionsChanged = publishedActionsKey != actions
        // vc206: while PiP is up a ratio change is frozen (see
        // PipPolicy.shouldFreezeRatioChange) — the entry ratio
        // stays published for the whole session and the pending
        // ratio flushes on PiP exit. Publishes that must still
        // flow while PiP is up (playback actions, auto-enter
        // eligibility) are built with the ENTRY ratio, so no
        // publish during a PiP session ever carries a ratio the
        // shell could recompute bounds from.
        val frozen = PipPolicy.shouldFreezeRatioChange(_inPipMode.value, publishedRatio, clamped)
        if (frozen && clamped != loggedFrozenRatio) {
            loggedFrozenRatio = clamped
            SafeLog.w(
                TAG,
                "pip ratio change frozen while in pip: publishedRatio=" +
                    "${publishedRatio.logText()} offeredRatio=${clamped.logText()} " +
                    "(flushes on pip exit)"
            )
        }
        if (!frozen) loggedFrozenRatio = null
        val needsPublish = if (frozen) {
            actionsChanged || autoEnterChanged
        } else {
            ratioChanged || autoEnterChanged || actionsChanged
        }
        if (!needsPublish) return
        // vc205: never send a ratio-less params object while PiP is
        // up — it resets the window toward the default bounds (see
        // PipPolicy.shouldDeferNullRatioPublish). The published*
        // bookkeeping is left untouched, so the pending state is
        // re-evaluated (and flushed) on the next publish or on PiP
        // exit.
        if (PipPolicy.shouldDeferNullRatioPublish(_inPipMode.value, clamped)) return
        // Nothing offered and nothing published: no params to maintain.
        if (clamped == null && publishedRatio == null && !autoEnterChanged && !actionsChanged) return
        val effective = if (frozen) publishedRatio else clamped
        val paramsRatio = effective?.let { Rational(it.first, it.second) } ?: ratio
        runCatching {
            activity.setPictureInPictureParams(buildParams(paramsRatio, expandedSource = ratio))
        }.onSuccess {
            // vc206: a frozen publish must NOT advance the ratio
            // bookkeeping — the pending ratio stays pending (and
            // keeps the freeze engaged) until PiP exits.
            if (!frozen) publishedRatio = clamped
            publishedAutoEnter = autoEnter
            publishedActionsKey = actions
            SafeLog.w(
                TAG,
                "pip params published: ratio=${effective.logText()} inPip=${_inPipMode.value} " +
                    "frozen=$frozen actionsChanged=$actionsChanged"
            )
        }
    }

    /** Fingerprint of the currently offered in-PiP actions; null = no actions. */
    private fun actionsKey(): String? {
        if (actionHandler == null) return null
        // vc203 Note 11: the seek step is part of the fingerprint — a
        // settings change (5 -> 10 -> custom) changes the actions'
        // titles and jumps, so it is a genuine actions change and
        // republishes (actions republishing never recomputes PiP
        // bounds; only a ratio change does).
        return "$playbackPlaying|$playbackHasPrevious|$playbackHasNext|$playbackSeekSeconds"
    }

    private fun buildRemoteActions(): List<RemoteAction> {
        if (actionHandler == null) return emptyList()
        return PipPolicy.actionSelection(
            playbackHasPrevious, playbackHasNext, hasSeek = playbackSeekSeconds > 0
        ).map { action ->
            val (iconRes, title, intentAction, requestCode) = when (action) {
                PipPlaybackAction.PLAY_PAUSE -> ActionSpec(
                    if (playbackPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play,
                    if (playbackPlaying) "Pause" else "Play",
                    ACTION_PLAY_PAUSE, REQUEST_PLAY_PAUSE
                )
                PipPlaybackAction.NEXT -> ActionSpec(
                    R.drawable.ic_pip_next, "Next", ACTION_NEXT, REQUEST_NEXT
                )
                PipPlaybackAction.PREVIOUS -> ActionSpec(
                    R.drawable.ic_pip_previous, "Previous", ACTION_PREVIOUS, REQUEST_PREVIOUS
                )
                PipPlaybackAction.REWIND -> ActionSpec(
                    R.drawable.ic_pip_rewind,
                    PipSeek.title(forward = false, seekSeconds = playbackSeekSeconds),
                    ACTION_REWIND, REQUEST_REWIND
                )
                PipPlaybackAction.FAST_FORWARD -> ActionSpec(
                    R.drawable.ic_pip_fast_forward,
                    PipSeek.title(forward = true, seekSeconds = playbackSeekSeconds),
                    ACTION_FAST_FORWARD, REQUEST_FAST_FORWARD
                )
            }
            val intent = Intent(intentAction).setPackage(appContext.packageName)
            val pendingIntent = PendingIntent.getBroadcast(
                appContext, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            RemoteAction(
                Icon.createWithResource(appContext, iconRes),
                title, title, pendingIntent
            )
        }
    }

    private data class ActionSpec(
        val iconRes: Int,
        val title: String,
        val intentAction: String,
        val requestCode: Int
    )

    /** Whether the system may auto-enter PiP for the current state (API 31+ params). */
    private fun autoEnterEligible(): Boolean = PipPolicy.shouldEnter(
        userEnabled = userEnabled,
        systemSupported = supported,
        secureWindow = secureWindow,
        hasVideo = aspectRatio != null
    )

    /**
     * @param ratio the ratio whose CLAMPED value is published as the
     * PiP aspect ratio (while PiP is up and a change is frozen, this
     * is the entry ratio — see publishParamsIfChanged).
     * @param expandedSource the CURRENT offered ratio, used only as
     * the source for the expanded-ratio legality check: the
     * expanded value must be the true ratio of the current content,
     * never the frozen/clamped one.
     */
    private fun buildParams(
        ratio: Rational?,
        expandedSource: Rational? = ratio
    ): PictureInPictureParams {
        val clamped = ratio?.let { PipAspectRatio.clamped(it.numerator, it.denominator) }
        val builder = PictureInPictureParams.Builder()
        if (clamped != null) {
            builder.setAspectRatio(Rational(clamped.first, clamped.second))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+: declare auto-enter eligibility up front (the
            // modern entry path) instead of relying only on the
            // onUserLeaveHint snapshot, and keep resize cross-fades
            // seamless for video content.
            builder.setAutoEnterEnabled(autoEnterEligible())
            builder.setSeamlessResizeEnabled(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && expandedSource != null) {
            // vc203 Note 10: setExpandedAspectRatio takes the TRUE
            // ratio of content MORE extreme than the normal PiP range
            // (its contract forbids values inside 1:2.39..2.39:1, and
            // the mode is a TV / large-screen feature). vc202 passed
            // the clamped ratio — always in-range, always illegal.
            // Ordinary landscape and portrait content now sets no
            // expanded ratio at all; only out-of-range content does,
            // with its unclamped displayed ratio. See
            // PipAspectRatio.expandedRatio.
            PipAspectRatio.expandedRatio(
                expandedSource.numerator, expandedSource.denominator
            )?.let { expanded ->
                builder.setExpandedAspectRatio(Rational(expanded.first, expanded.second))
            }
        }
        sourceRect?.let { builder.setSourceRectHint(it) }
        val actions = buildRemoteActions()
        if (actions.isNotEmpty()) builder.setActions(actions)
        return builder.build()
    }

    private fun refresh() {
        _available.value = PipPolicy.shouldEnter(
            userEnabled = userEnabled,
            systemSupported = supported,
            secureWindow = secureWindow,
            hasVideo = aspectRatio != null
        )
    }

    private companion object {
        const val TAG = "PipController"
        const val ACTION_PLAY_PAUSE = "com.drdisagree.teledrive.PIP_PLAY_PAUSE"
        const val ACTION_NEXT = "com.drdisagree.teledrive.PIP_NEXT"
        const val ACTION_PREVIOUS = "com.drdisagree.teledrive.PIP_PREVIOUS"
        const val ACTION_REWIND = "com.drdisagree.teledrive.PIP_REWIND"
        const val ACTION_FAST_FORWARD = "com.drdisagree.teledrive.PIP_FAST_FORWARD"
        const val REQUEST_PLAY_PAUSE = 71
        const val REQUEST_NEXT = 72
        const val REQUEST_PREVIOUS = 73
        const val REQUEST_REWIND = 74
        const val REQUEST_FAST_FORWARD = 75
    }
}

/** vc206: a ratio as "WxH" for the PiP evidence log lines; sizes only, never content. */
private fun Pair<Int, Int>?.logText(): String =
    if (this == null) "none" else "${first}x$second"

private fun Rational?.logText(): String =
    if (this == null) "none" else "${numerator}x$denominator"
