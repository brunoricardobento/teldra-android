package com.drdisagree.teledrive.core.music

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.MainActivity

/**
 * Enquanto um vídeo está a ser transmitido para a TV: serviço em primeiro plano com
 * notificação, mais um wake lock e um Wi-Fi lock. Assim o Android (e o ColorOS, o
 * MIUI…) não mata a app nem adormece o Wi-Fi com o ecrã bloqueado, e a TV continua a
 * ir buscar o vídeo ao telemóvel.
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
        override fun onSessionEnded(session: com.google.android.gms.cast.framework.CastSession, error: Int) { if (!CastHandoff.reconnecting) stopSelf() }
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val device = intent?.getStringExtra(EXTRA_DEVICE).orEmpty()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.cast_keepalive_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 50, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.cast_keepalive_title, device.ifEmpty { "TV" }))
            .setContentText(getString(R.string.cast_keepalive_text))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(
            this, 51, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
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
