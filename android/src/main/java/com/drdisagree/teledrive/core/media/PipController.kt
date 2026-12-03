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
     * The in-PiP playback actions, in display order: previous (only
     * when the player has one), play/pause (always), next (only when
     * the player has one). Phones cap PiP at 3 custom actions, and
     * play/pause is the one that must never be crowded out.
     */
    fun actionSelection(hasPrevious: Boolean, hasNext: Boolean): List<PipPlaybackAction> =
        buildList {
            if (hasPrevious) add(PipPlaybackAction.PREVIOUS)
            add(PipPlaybackAction.PLAY_PAUSE)
            if (hasNext) add(PipPlaybackAction.NEXT)
        }
}

/** A playback control the user can tap inside the PiP window. */
enum class PipPlaybackAction { PLAY_PAUSE, NEXT, PREVIOUS }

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

    // In-PiP playback actions (RemoteActions), offered by the live player.
    private var playbackOwner: Any? = null
    private var playbackPlaying = false
    private var playbackHasNext = false
    private var playbackHasPrevious = false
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
        handler: (PipPlaybackAction) -> Unit
    ) {
        playbackOwner = owner
        playbackPlaying = playing
        playbackHasNext = hasNext
        playbackHasPrevious = hasPrevious
        actionHandler = handler
        publishParamsIfChanged()
    }

    fun clearPlayback(owner: Any) {
        if (playbackOwner !== owner) return
        playbackOwner = null
        actionHandler = null
        publishParamsIfChanged()
    }

    /** Stage bounds from the current video owner, for sourceRectHint. */
    fun offerSourceRect(owner: Any, rect: Rect?) {
        if (this.owner !== owner) return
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
        if (!ratioChanged && !autoEnterChanged && !actionsChanged) return
        // Nothing offered and nothing published: no params to maintain.
        if (clamped == null && publishedRatio == null && !autoEnterChanged && !actionsChanged) return
        runCatching { activity.setPictureInPictureParams(buildParams(ratio)) }
            .onSuccess {
                publishedRatio = clamped
                publishedAutoEnter = autoEnter
                publishedActionsKey = actions
            }
    }

    /** Fingerprint of the currently offered in-PiP actions; null = no actions. */
    private fun actionsKey(): String? {
        if (actionHandler == null) return null
        return "$playbackPlaying|$playbackHasPrevious|$playbackHasNext"
    }

    private fun buildRemoteActions(): List<RemoteAction> {
        if (actionHandler == null) return emptyList()
        return PipPolicy.actionSelection(playbackHasPrevious, playbackHasNext).map { action ->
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

    private fun buildParams(ratio: Rational?): PictureInPictureParams {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && clamped != null) {
            // Android 13+: declaring an expanded aspect ratio is what
            // tells the system this PiP supports the expanded state.
            builder.setExpandedAspectRatio(Rational(clamped.first, clamped.second))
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
        const val ACTION_PLAY_PAUSE = "com.drdisagree.teledrive.PIP_PLAY_PAUSE"
        const val ACTION_NEXT = "com.drdisagree.teledrive.PIP_NEXT"
        const val ACTION_PREVIOUS = "com.drdisagree.teledrive.PIP_PREVIOUS"
        const val REQUEST_PLAY_PAUSE = 71
        const val REQUEST_NEXT = 72
        const val REQUEST_PREVIOUS = 73
    }
}
