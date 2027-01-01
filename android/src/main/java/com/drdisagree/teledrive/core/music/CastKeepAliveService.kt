package com.drdisagree.teledrive.core.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.media.LockWatch
import com.drdisagree.teledrive.core.media.MediaCard
import com.drdisagree.teledrive.presentation.MainActivity

/**
 * Enquanto um vídeo está a ser transmitido para a TV: serviço em primeiro plano com
 * notificação, mais um wake lock e um Wi-Fi lock. Assim o Android (e o ColorOS, o
 * MIUI…) não mata a app nem adormece o Wi-Fi com o ecrã bloqueado, e a TV continua a
 * ir buscar o vídeo ao telemóvel. The notification is the media card of the system, with the
 * title, the bar and the buttons, all of them for the TV.
 *
 * A música não precisa disto: o serviço do leitor já fica em primeiro plano a tocar, e
 * o servidor da rede local ([CastStreamServer]) segura os seus próprios locks a servir.
 */
class CastKeepAliveService : Service() {

    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var sessions: com.google.android.gms.cast.framework.SessionManager? = null

    /** Transmissão pelo Chromecast (Google): o serviço fecha sozinho quando a ligação acaba, mesmo com o ecrã do vídeo fechado. */
    private val sessionListener = object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
        override fun onSessionEnded(session: com.google.android.gms.cast.framework.CastSession, error: Int) {
            if (CastHandoff.reconnecting) return
            if (CastRemote.stopping || error == com.google.android.gms.cast.CastStatusCodes.SUCCESS) com.drdisagree.teledrive.core.cast.CastVideo.end()
            stopSelf()
        }
        override fun onSessionSuspended(session: com.google.android.gms.cast.framework.CastSession, reason: Int) {}
        override fun onSessionStarting(session: com.google.android.gms.cast.framework.CastSession) {}
        override fun onSessionStarted(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) {}
        override fun onSessionStartFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
        override fun onSessionEnding(session: com.google.android.gms.cast.framework.CastSession) {}
        override fun onSessionResuming(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) {}
        override fun onSessionResumed(session: com.google.android.gms.cast.framework.CastSession, wasSuspended: Boolean) {}
        override fun onSessionResumeFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private var device = ""
    private var media: MediaSession? = null
    private var volume: VolumeProvider? = null
    private var title = ""
    private var length = -1L
    private var playing: Boolean? = null
    private val lock = LockWatch(this, ::renew)
    private var id = NOTIFICATION
    private var started = false
    private val clock = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { com.drdisagree.teledrive.core.cast.CastVideo.tick(); refresh(); clock.postDelayed(this, 1_000) }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.cast_keepalive_channel), NotificationManager.IMPORTANCE_LOW))
        media = MediaSession(this, "teldra-tv").apply {
            setCallback(object : MediaSession.Callback() {
                // The system also calls these by itself: they must not undo what is already so.
                override fun onPlay() { if (CastRemote.now()?.playing == false) toggle() }
                override fun onPause() { if (CastRemote.now()?.playing == true) toggle() }
                override fun onSeekTo(pos: Long) = CastRemote.seekTo(pos)
                override fun onRewind() = CastRemote.seekBy(-STEP_MS)
                override fun onFastForward() = CastRemote.seekBy(STEP_MS)
                override fun onStop() = CastRemote.stop(this@CastKeepAliveService)
                override fun onCustomAction(action: String, extras: android.os.Bundle?) = command(action)
            })
            isActive = true
        }
        session = media
        lock.start()
        clock.post(tick)
    }

    private fun show() {
        ServiceCompat.startForeground(
            this, id, notification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        started = true
    }

    /** The card moves to its other number, which Android takes for one it has not seen (see [LockWatch]). */
    private fun renew() {
        if (!started) return
        val old = id
        id = if (old == NOTIFICATION) NOTIFICATION + 1 else NOTIFICATION
        runCatching { show() }
        getSystemService(NotificationManager::class.java).cancel(old)
        MediaCard.note("casting card renewed")
    }

    private fun toggle() { CastRemote.togglePlay(); clock.postDelayed({ refresh() }, 300) }

    private fun command(action: String) {
        when (action) {
            ACTION_TOGGLE -> toggle()
            ACTION_BACK -> CastRemote.seekBy(-STEP_MS)
            ACTION_FORWARD -> CastRemote.seekBy(STEP_MS)
            ACTION_STOP -> CastRemote.stop(this)
        }
    }

    /** Keeps the card (title, bar, buttons) and the volume in step with the TV. */
    private fun refresh() {
        val media = media ?: return
        val now = CastRemote.now() ?: return
        refreshVolume(media)
        val changed = now.title != title || now.durationMs != length || now.playing != playing
        if (now.title != title || now.durationMs != length) {
            title = now.title
            length = now.durationMs
            media.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.cast_keepalive_title, device.ifEmpty { "TV" }))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, if (length > 0) length else -1L)
                    .build()
            )
        }
        playing = now.playing
        media.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD
                )
                .addCustomAction(ACTION_BACK, "-10 s", R.drawable.teldra_cast_back10)
                .addCustomAction(ACTION_FORWARD, "+10 s", R.drawable.teldra_cast_forward10)
                .addCustomAction(ACTION_STOP, getString(R.string.video_stop_casting), R.drawable.teldra_cast_stop)
                .setState(if (now.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, now.positionMs, if (now.playing) 1f else 0f)
                .build()
        )
        if (changed) getSystemService(NotificationManager::class.java).notify(id, notification())
    }

    /** With a remote volume the phone's keys change the TV, also with the screen locked. */
    private fun refreshVolume(media: MediaSession) {
        if (!CastRemote.hasVolume) {
            if (volume != null) {
                volume = null
                media.setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            }
            return
        }
        val now = CastRemote.volume()
        val control = if (now != null) VolumeProvider.VOLUME_CONTROL_ABSOLUTE else VolumeProvider.VOLUME_CONTROL_RELATIVE
        val known = volume?.takeIf { it.volumeControl == control }
        if (known != null) {
            if (now != null && known.currentVolume != now) known.currentVolume = now
            return
        }
        val provider = object : VolumeProvider(control, CastRemote.VOLUME_STEPS, now ?: (CastRemote.VOLUME_STEPS / 2)) {
            override fun onAdjustVolume(direction: Int) {
                if (direction == 0) return
                CastRemote.changeVolume(up = direction > 0)
                clock.postDelayed({ refresh() }, 200)
            }
            override fun onSetVolumeTo(volume: Int) { CastRemote.setVolume(volume); currentVolume = volume }
        }
        volume = provider
        media.setPlaybackToRemote(provider)
    }

    private fun action(icon: Int, label: String, action: String): Notification.Action = Notification.Action.Builder(
        Icon.createWithResource(this, icon), label,
        PendingIntent.getService(
            this, action.hashCode(), Intent(this, CastKeepAliveService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    ).build()

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 50, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val to = getString(R.string.cast_keepalive_title, device.ifEmpty { "TV" })
        val running = playing != false
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifEmpty { to })
            .setContentText(if (title.isEmpty()) getString(R.string.cast_keepalive_text) else to)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(action(R.drawable.teldra_cast_back10, "-10 s", ACTION_BACK))
            .addAction(
                if (running) action(R.drawable.teldra_cast_pause, getString(R.string.music_pause), ACTION_TOGGLE)
                else action(R.drawable.teldra_cast_play, getString(R.string.music_play), ACTION_TOGGLE)
            )
            .addAction(action(R.drawable.teldra_cast_forward10, "+10 s", ACTION_FORWARD))
            .addAction(action(R.drawable.teldra_cast_stop, getString(R.string.video_stop_casting), ACTION_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(media?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { command(it); return START_NOT_STICKY }
        val next = intent?.getStringExtra(EXTRA_DEVICE).orEmpty()
        if (next != device) { device = next; length = -1L }
        show()
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "teldra:transmitir")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        }
        if (wifi == null) {
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifi = applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(mode, "teldra:transmitir")
                ?.apply { setReferenceCounted(false); acquire() }
        }
        if (intent?.getBooleanExtra(EXTRA_GOOGLE, false) == true && sessions == null) {
            sessions = runCatching { com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager }.getOrNull()
            sessions?.addSessionManagerListener(sessionListener, com.google.android.gms.cast.framework.CastSession::class.java)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        lock.stop()
        clock.removeCallbacksAndMessages(null)
        if (session === media) session = null
        runCatching { media?.release() }
        media = null
        runCatching { sessions?.removeSessionManagerListener(sessionListener, com.google.android.gms.cast.framework.CastSession::class.java) }
        sessions = null
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        wake = null; wifi = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "teldra_transmitir"
        private const val EXTRA_DEVICE = "aparelho"
        private const val ACTION_STOP = "parar"
        private const val ACTION_TOGGLE = "tocar"
        private const val ACTION_BACK = "recuar"
        private const val ACTION_FORWARD = "avancar"
        /** This one and the next. */
        private const val NOTIFICATION = 51
        private const val STEP_MS = 10_000L

        private var session: MediaSession? = null

        /** The phone's volume keys with the app open. False: nothing to do with the TV. */
        fun volumeKey(up: Boolean): Boolean {
            if (!CastRemote.hasVolume) return false
            val open = session?.takeIf { it.controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE }
            if (open != null) open.controller.adjustVolume(if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else CastRemote.changeVolume(up)
            return true
        }
        private const val EXTRA_GOOGLE = "google"

        fun start(context: Context, device: String?, google: Boolean = false) {
            runCatching {
                ContextCompat.startForegroundService(
                    context, Intent(context, CastKeepAliveService::class.java).putExtra(EXTRA_DEVICE, device).putExtra(EXTRA_GOOGLE, google)
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CastKeepAliveService::class.java)) }
        }
    }
}
