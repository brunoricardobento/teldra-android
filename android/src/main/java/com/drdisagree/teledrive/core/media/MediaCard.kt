package com.drdisagree.teledrive.core.media

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList

/**
 * The media card of the video and music players: held in place while it plays, free to be swiped
 * away when paused (which stops the player).
 *
 * On the lock screen Android only hides a swiped card: it does not tell the app, and does not show
 * that card again. So each time the screen is turned off or unlocked the card is posted anew.
 * Paused, it is taken out and put back. During playback it can't be taken out, so it moves to the
 * other of its two numbers, which Android takes for a card it has not seen. Not for music
 * ([renewed] false): Android offers to resume it, and a card taken out stays there as an old one.
 */
@UnstableApi
class MediaCard(private val service: MediaSessionService, private val firstId: Int, private val renewed: Boolean) : MediaNotification.Provider {

    private val base = DefaultMediaNotificationProvider(service)
    private val notifications = service.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var id = firstId

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = renew()
    }

    fun start() {
        if (!renewed) return
        val events = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        ContextCompat.registerReceiver(service, screen, events, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        runCatching { service.unregisterReceiver(screen) }
    }

    /**
     * True when [intent] says that the card was swiped away during playback. That must not stop
     * the player: the card comes back instead.
     */
    fun swipedWhilePlaying(intent: Intent?, player: Player?): Boolean {
        if (intent?.getBooleanExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, false) != true || player?.running != true) return false
        service.triggerNotificationUpdate()
        return true
    }

    private fun renew() {
        val shown = runCatching { notifications.activeNotifications.firstOrNull { it.id == id } }.getOrNull() ?: return
        if (shown.notification.flags and HELD == 0) {
            notifications.cancel(id)
            main.postDelayed(service::triggerNotificationUpdate, GAP_MS)
        } else {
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
    }
}
