package com.drdisagree.teledrive.core.video

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.drdisagree.teledrive.core.media.MediaCard
import com.drdisagree.teledrive.presentation.MainActivity

/**
 * O que o leitor de vídeo sabe fazer com a lista de vídeos da pasta (Anterior,
 * Seguinte, Stop), para a notificação e os auscultadores fazerem o mesmo.
 */
class VideoQueueControls(
    val hasPrevious: () -> Boolean,
    val hasNext: () -> Boolean,
    val previous: () -> Unit,
    val next: () -> Unit,
    val close: () -> Unit,
)

/** O leitor visto de fora: Anterior/Seguinte mudam de vídeo, Stop fecha o leitor. */
@UnstableApi
private class VideoSessionPlayer(player: Player, private val queue: VideoQueueControls) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
        .add(Player.COMMAND_SEEK_TO_NEXT)
        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        .add(Player.COMMAND_SEEK_TO_PREVIOUS)
        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        .add(Player.COMMAND_STOP)
        .build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    override fun hasNextMediaItem(): Boolean = queue.hasNext()
    override fun hasPreviousMediaItem(): Boolean = queue.hasPrevious()
    override fun seekToNext() { if (queue.hasNext()) queue.next() }
    override fun seekToNextMediaItem() = seekToNext()
    override fun seekToPrevious() {
        if (currentPosition > RESTART_MS || !queue.hasPrevious()) seekTo(0) else queue.previous()
    }
    override fun seekToPreviousMediaItem() = seekToPrevious()
    override fun stop() {
        pause()
        // Swiped away with the app out of sight, the screen only closes on return: the card goes now.
        Handler(Looper.getMainLooper()).post { VideoSessionService.closeCurrent() }
        queue.close()
    }

    private companion object { const val RESTART_MS = 3_000L }
}

/**
 * Notificação do leitor de vídeo, igual à da música (a do Media3): título, Anterior,
 * Pausa e Seguinte, também no ecrã bloqueado e nos auscultadores Bluetooth. O
 * leitor vive no ecrã do vídeo; este serviço só mostra o MediaSession dele.
 *
 * Não tem intent-filter de MediaSessionService: o recetor dos botões multimédia
 * só aceita um serviço (o da música).
 */
@UnstableApi
class VideoSessionService : MediaSessionService() {

    private val card by lazy { MediaCard(this, MediaCard.VIDEO) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Media3 holds the card in place for 10 minutes after a pause (foreground service), and
        // Android does not let that one be swiped away. Paused, it is let go at once.
        setForegroundServiceTimeoutMs(0)
        setMediaNotificationProvider(card)
        card.start()
        current?.let { attach(it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (card.swipedWhilePlaying(intent, current?.player)) return START_STICKY
        current?.let { attach(it) }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun attach(session: MediaSession) {
        runCatching { if (!isSessionAdded(session)) addSession(session) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    override fun onTaskRemoved(rootIntent: Intent?) {
        current?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        card.stop()
        sessions.toList().forEach { runCatching { removeSession(it) } }
        val pending = current
        val app = applicationContext
        super.onDestroy()
        MediaCard.note("video service closed, video open: ${pending != null}")
        // Um vídeo novo abriu enquanto o serviço fechava: volta a abrir. With the app out of sight
        // Android refuses it, and the card comes back when the app does (see [wake]).
        if (pending != null) runCatching { app.startService(Intent(app, VideoSessionService::class.java)) }
    }

    companion object {
        private var current: MediaSession? = null
        private var instance: VideoSessionService? = null
        private var counter = 0

        /** Mostra a notificação do vídeo que está a tocar. */
        fun open(context: Context, player: Player, queue: VideoQueueControls): MediaSession? = runCatching {
            val openApp = PendingIntent.getActivity(
                context, 7,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val session = MediaSession.Builder(context, VideoSessionPlayer(player, queue))
                .setId("teldra-video-${++counter}")
                .setSessionActivity(openApp)
                .build()
            current = session
            MediaCard.note("video opened, service running: ${instance != null}")
            val service = instance
            if (service != null) service.attach(session)
            else context.startService(Intent(context, VideoSessionService::class.java))
            session
        }.getOrNull()

        /** The video is on screen again: its card has to be there, even if Android closed the service meanwhile. */
        fun wake(context: Context) {
            if (current == null) return
            val service = instance
            if (service != null) service.card.restore()
            else runCatching { context.startService(Intent(context, VideoSessionService::class.java)) }
        }

        /** Takes the card of the open video away, with the app out of sight. */
        fun closeCurrent() = close(current)

        /** O ecrã do vídeo fechou (ou passou a outro vídeo). */
        fun close(session: MediaSession?) {
            session ?: return
            instance?.let { service -> runCatching { service.removeSession(session) } }
            if (current === session) {
                current = null
                instance?.stopSelf()
            }
            runCatching { session.release() }
        }
    }
}
