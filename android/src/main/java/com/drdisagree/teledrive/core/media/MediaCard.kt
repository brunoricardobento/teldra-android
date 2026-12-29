package com.drdisagree.teledrive.core.media

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.drdisagree.teledrive.core.common.SafeLog
import com.google.common.collect.ImmutableList

/**
 * The media card of the video and music players: held in place while it plays, free to be swiped
 * away when paused (which stops the player).
 *
 * It is posted anew each time the screen is turned off or unlocked (see [LockWatch]). Paused, it is
 * taken out and put back. During playback it can't be taken out, so it moves to the other of its
 * two numbers, which Android takes for a card it has not seen.
 */
@UnstableApi
class MediaCard(private val service: MediaSessionService, private val firstId: Int) : MediaNotification.Provider {

    private val base = DefaultMediaNotificationProvider(service)
    private val notifications = service.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val lock = LockWatch(service, ::renew)
    private var id = firstId

    fun start() = lock.start()

    fun stop() {
        main.removeCallbacksAndMessages(null)
        lock.stop()
    }

    /**
     * True when [intent] says that the card was swiped away during playback. That must not stop
     * the player: the card comes back instead.
     */
    fun swipedWhilePlaying(intent: Intent?, player: Player?): Boolean {
        if (intent?.getBooleanExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, false) != true || player?.running != true) return false
        note("$firstId swiped while playing")
        service.triggerNotificationUpdate()
        return true
    }

    private fun shown() = runCatching { notifications.activeNotifications.firstOrNull { it.id == id } }.getOrNull()

    /** Puts the card back when it is gone and there is still something open. */
    fun restore() {
        if (shown() != null) return
        note("$firstId missing, posted again (sessions: ${service.sessions.size})")
        service.triggerNotificationUpdate()
    }

    private fun renew() {
        val shown = shown() ?: return restore()
        if (shown.notification.flags and HELD == 0) {
            note("$firstId renewed, paused")
            notifications.cancel(id)
            main.postDelayed(service::triggerNotificationUpdate, GAP_MS)
        } else {
            note("$firstId renewed, playing")
            val old = id
            id = if (old == firstId) firstId + 1 else firstId
            service.triggerNotificationUpdate()
            main.postDelayed({ if (old != id) notifications.cancel(old) }, GAP_MS)
        }
    }

    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification = mine(
        mediaSession,
        base.createNotification(mediaSession, mediaButtonPreferences, actionFactory) {
            onNotificationChangedCallback.onNotificationChanged(mine(mediaSession, it))
        },
    )

    private fun mine(session: MediaSession, made: MediaNotification): MediaNotification {
        val n = made.notification
        n.flags = if (session.player.running) n.flags or Notification.FLAG_ONGOING_EVENT
            else n.flags and Notification.FLAG_ONGOING_EVENT.inv()
        return MediaNotification(id, n)
    }

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
        base.handleCustomCommand(session, action, extras)

    override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo = base.notificationChannelInfo

    private val Player.running: Boolean
        get() = playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

    companion object {
        const val VIDEO = 1101
        const val MUSIC = 1201
        private const val GAP_MS = 500L
        private const val HELD = Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_ONGOING_EVENT

        /** For «Debug logging» in the settings. No titles. */
        fun note(message: String) = SafeLog.d("TeldraCard", message)

        /** Takes away the card [firstId], whichever of its two numbers it has. */
        fun clear(context: Context, firstId: Int) {
            val notifications = context.getSystemService(NotificationManager::class.java)
            notifications.cancel(firstId)
            notifications.cancel(firstId + 1)
        }

        /**
         * A paused card is not tied to the app, so it outlives it when the phone closes the app in
         * the background, with nothing behind it. An app that is just starting owns no card.
         */
        fun clearLeftovers(context: Context) = runCatching { listOf(VIDEO, MUSIC).forEach { clear(context, it) } }
    }
}
