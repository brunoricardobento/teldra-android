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
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What a player puts in the picture-in-picture window.
 *
 * @param playing the video is running (or waiting for data), so leaving the app keeps it on screen.
 * @param pause stops the video when the window is closed.
 * @param close closes the video for good when the window is closed; without it, the video only pauses.
 * @param toggle set by players without a media session (VLC): adds a play/pause button to the window.
 */
class PipVideo(
    val ratio: Rational,
    val playing: Boolean,
    val pause: () -> Unit,
    val toggle: (() -> Unit)? = null,
    val close: (() -> Unit)? = null,
)

/**
 * A FLAG_SECURE window shows as black in picture-in-picture, so app lock and screenshot blocking
 * withdraw the feature.
 */
class PipController(context: Context) {

    private val supported =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private val _inPipMode = MutableStateFlow(false)
    val inPipMode: StateFlow<Boolean> = _inPipMode.asStateFlow()

    private val _available = MutableStateFlow(false)
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private var activity: Activity? = null
    private var video: PipVideo? = null
    private var owner: Any? = null
    private var secureWindow = false

    /** Leaving the app on purpose for another player: do not follow it with a floating window. */
    private var held = false

    private val toggleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            video?.toggle?.invoke()
        }
    }

    fun attach(activity: Activity) {
        this.activity?.let(::detach)
        this.activity = activity
        ContextCompat.registerReceiver(
            activity, toggleReceiver, IntentFilter(ACTION_TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        refresh()
    }

    fun detach(activity: Activity) {
        if (this.activity !== activity) return
        runCatching { activity.unregisterReceiver(toggleReceiver) }
        this.activity = null
    }

    /** Several composed pages publish here, so only the owner of the current video may clear it. */
    fun offerVideo(owner: Any, video: PipVideo?) {
        if (video == null) {
            if (this.owner != owner) return
            this.owner = null
        } else {
            this.owner = owner
        }
        this.video = video
        refresh()
    }

    fun setSecureWindow(secure: Boolean) {
        secureWindow = secure
        refresh()
    }

    /** Call right before opening another app; [release] undoes it when the user comes back. */
    fun hold() {
        held = true
        refresh()
    }

    fun release() {
        if (!held) return
        held = false
        refresh()
    }

    /** [dismissed]: the user closed the floating window instead of going back to the app. */
    fun onModeChanged(inPip: Boolean, dismissed: Boolean) {
        _inPipMode.value = inPip
        if (!inPip && dismissed) video?.let { it.pause(); it.close?.invoke() }
    }

    /** The user is leaving the app: only a running video goes to the floating window. */
    fun enterOnLeave(activity: Activity) {
        if (!activity.isInPictureInPictureMode && autoEnter) enter(activity)
    }

    fun enter(activity: Activity): Boolean {
        if (!_available.value) return false
        val current = video ?: return false
        return runCatching {
            activity.enterPictureInPictureMode(params(activity, current))
        }.getOrDefault(false)
    }

    private val autoEnter: Boolean
        get() = _available.value && !held && video?.playing == true

    private fun refresh() {
        _available.value = supported && !secureWindow && video != null
        val host = activity ?: return
        if (!supported) return
        runCatching { host.setPictureInPictureParams(params(host, video)) }
    }

    private fun params(context: Context, video: PipVideo?): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (video != null) builder.setAspectRatio(video.ratio.clampedForPip())
        builder.setActions(if (video?.toggle != null) listOf(toggleAction(context, video.playing)) else emptyList())
        // Gesture navigation on Android 12+ goes home without a reliable onUserLeaveHint.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(autoEnter)
        return builder.build()
    }

    private fun toggleAction(context: Context, playing: Boolean): RemoteAction {
        val label = context.getString(if (playing) R.string.music_pause else R.string.music_play)
        return RemoteAction(
            Icon.createWithResource(
                context, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            label,
            label,
            PendingIntent.getBroadcast(
                context, 0, Intent(ACTION_TOGGLE).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE
            ),
        )
    }

    private companion object {
        const val ACTION_TOGGLE = "com.drdisagree.teledrive.PIP_TOGGLE"
    }
}

/** The system rejects anything outside 1:2.39 to 2.39:1 with an exception. */
private fun Rational.clampedForPip(): Rational {
    val value = numerator.toFloat() / denominator
    return when {
        value < MIN_PIP_RATIO -> Rational(100, 239)
        value > MAX_PIP_RATIO -> Rational(239, 100)
        else -> this
    }
}

private const val MIN_PIP_RATIO = 1f / 2.39f
private const val MAX_PIP_RATIO = 2.39f
