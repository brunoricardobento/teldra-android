package com.drdisagree.teledrive.core.music

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.drdisagree.teledrive.presentation.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Serviço do leitor de música do Teldra: continua a tocar com o ecrã desligado e
 * dá os controlos do ecrã bloqueado, da notificação, dos auscultadores Bluetooth,
 * do Android Auto e do relógio (tudo vem do MediaSession do Media3).
 *
 * A fila «A seguir», o temporizador e as definições vivem no [MusicStore]
 * (mesmo processo); o [MusicController] é quem a app usa para mandar tocar.
 */
@UnstableApi
class MusicPlaybackService : MediaSessionService() {

    private val store: MusicStore by inject()
    private val dataSourceFactory: MusicDataSourceFactory by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val castServer: CastStreamServer by inject()

    /** O leitor do telemóvel. */
    private lateinit var player: ExoPlayer

    /**
     * O leitor que o MediaSession usa: o do telemóvel ou, a transmitir, o Chromecast
     * (o CastPlayer passa a lista e a posição de um para o outro). O «stop» que vem
     * de fora (notificação deslizada em pausa, botão Stop) fecha o serviço.
     */
    private lateinit var sp: Player
    private var session: MediaSession? = null
    private var lastShuffleItems: List<String> = emptyList()

    override fun onCreate() {
        super.onCreate()
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)          // tirar os auscultadores pausa
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        sp = buildSessionPlayer(player)
        sp.addListener(listener)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OPEN_NOW_PLAYING)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, sp)
            .setId("teldra-musica")
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        restoreSession()
        scope.launch { tickLoop() }
    }

    private fun buildSessionPlayer(local: ExoPlayer): Player {
        val withCast: Player = runCatching {
            val remote = RemoteCastPlayer.Builder(this)
                .setMediaItemConverter(TeldraCastConverter(castServer))
                .build()
            CastPlayer.Builder(this).setLocalPlayer(local).setRemotePlayer(remote).build()
        }.getOrElse { local }                  // sem serviços Google: só o telemóvel
        return object : ForwardingPlayer(withCast) {
            override fun stop() {
                super.stop()
                onStopRequested()
            }
        }
    }

    /** Parado de fora: grava a sessão para «Retomar», limpa a lista e fecha o serviço. */
    private fun onStopRequested() {
        saveSession()
        sp.clearMediaItems()
        store.setQueue(emptyList())
        stopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Fechar a app pelos recentes com a música em pausa fecha também o serviço.
        if (!sp.playWhenReady || sp.mediaItemCount == 0) {
            saveSession()
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveSession()
        scope.cancel()
        session?.run {
            player.release()          // o do MediaSession: CastPlayer (larga também o ExoPlayer)
            release()
        }
        session = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- estado

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem ?: return
            val queue = store.queue.value
            if (queue.isNotEmpty() && queue.first() == mediaItem.mediaId) store.setQueue(queue.drop(1))

            // «Nunca tocar no aleatório»: salta quando lá chega sozinho.
            if (sp.shuffleModeEnabled && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                mediaItem.mediaId in store.settings.value.shuffleExcluded && sp.hasNextMediaItem()
            ) {
                sp.seekToNextMediaItem()
                return
            }

            val track = MusicItems.trackOf(mediaItem)
            store.recordPlay(track.id)
            if (ResumePositions.isLong(track)) {
                val start = store.resume.startFor(track)
                if (start > 0 && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) sp.seekTo(start)
                sp.setPlaybackSpeed(store.resume.speedFor(track))
            } else if (sp.playbackParameters.speed != 1f) {
                sp.setPlaybackSpeed(1f)
            }
            if (store.sleepTimer.value == SleepTimer.EndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                endSleepTimer()
            }
            applyVolume()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) applyFairShuffle()
            saveSession()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            // Lista nova (não um simples acrescento): baralha outra vez com o aleatório justo.
            if (sp.shuffleModeEnabled && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                val ids = items().map { it.mediaId }
                val appendedOnly = lastShuffleItems.isNotEmpty() && ids.containsAll(lastShuffleItems)
                if (!appendedOnly) applyFairShuffle()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                recordPosition()
                saveSession()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Com «no fim desta música», o ExoPlayer pausa sozinho no fim da faixa.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) endSleepTimer()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = applyVolume()
    }

    private fun items(): List<MediaItem> = (0 until sp.mediaItemCount).map { sp.getMediaItemAt(it) }

    private fun applyFairShuffle() {
        val tracks = items().map { MusicItems.trackOf(it) }
        lastShuffleItems = tracks.map { it.id }
        val current = sp.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET }
        player.setShuffleOrder(
            FairShuffleOrder.create(tracks, current, store.settings.value.shuffleExcluded, anchor = ::insertAnchor)
        )
    }

    /**
     * Onde entram, no aleatório, as músicas acrescentadas: logo a seguir à atual
     * («Tocar a seguir») ou a seguir à última da fila «A seguir».
     */
    private fun insertAnchor(): Int {
        var idx = sp.currentMediaItemIndex
        if (store.pendingInsert == MusicStore.Insert.NEXT) return idx
        val timeline = sp.currentTimeline
        repeat(store.queue.value.size) {
            val next = timeline.getNextWindowIndex(idx, Player.REPEAT_MODE_OFF, true)
            if (next == C.INDEX_UNSET) return idx
            idx = next
        }
        return idx
    }

    private suspend fun tickLoop() {
        var ticks = 0
        while (scope.isActive) {
            delay(500)
            val timer = store.sleepTimer.value
            player.pauseAtEndOfMediaItems = timer == SleepTimer.EndOfTrack
            if (timer is SleepTimer.At && timer.shouldStop(System.currentTimeMillis(), trackEnded = false)) {
                sp.pause()
                endSleepTimer()
            }
            applyVolume()
            if (++ticks % 20 == 0 && sp.isPlaying) {   // a cada 10 s
                recordPosition()
                saveSession()
            }
        }
    }

    private fun endSleepTimer() {
        store.setSleepTimer(SleepTimer.Off)
        player.pauseAtEndOfMediaItems = false
        applyVolume()
    }

    private fun applyVolume() {
        val item = sp.currentMediaItem
        val track = item?.let { MusicItems.trackOf(it) }
        val remaining = if (sp.duration == C.TIME_UNSET) null else sp.duration - sp.currentPosition
        val sleep = store.sleepTimer.value.volumeAt(System.currentTimeMillis(), remaining)
        val gain = track?.let { store.settings.value.gainFactor(it) } ?: 1f
        player.volume = (sleep * gain).coerceIn(0f, 1f)
    }

    private fun recordPosition() {
        val item = sp.currentMediaItem ?: return
        store.recordPosition(MusicItems.trackOf(item), sp.currentPosition, sp.playbackParameters.speed)
    }

    private fun saveSession() {
        if (!::sp.isInitialized || sp.mediaItemCount == 0) return
        store.saveSession(
            SavedSession(
                tracks = items().map { MusicItems.trackOf(it) },
                index = sp.currentMediaItemIndex.coerceAtLeast(0),
                positionMs = sp.currentPosition.coerceAtLeast(0),
                shuffle = sp.shuffleModeEnabled,
                repeat = when (sp.repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    else -> RepeatMode.OFF
                },
                queuedAfterCurrent = store.queue.value.size,
                queue = store.queue.value,
            )
        )
    }

    private fun restoreSession() {
        val saved = store.loadSession() ?: return
        if (saved.tracks.isEmpty()) return
        sp.setMediaItems(saved.tracks.map(MusicItems::toMediaItem), saved.index.coerceIn(0, saved.tracks.lastIndex), saved.positionMs)
        sp.repeatMode = saved.repeat.toPlayer()
        sp.shuffleModeEnabled = saved.shuffle
        store.setQueue(saved.queue)
        sp.prepare()                                  // pronto, mas sem tocar
    }

    // ---------------------------------------------------------------- sessão

    private inner class SessionCallback : MediaSession.Callback {

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map(MusicItems::withUri).toMutableList())

        /** «Retomar» a partir dos controlos do sistema depois de a app ter sido fechada. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = store.loadSession()
            return if (saved == null || saved.tracks.isEmpty()) {
                Futures.immediateFailedFuture(UnsupportedOperationException("Nada para retomar"))
            } else {
                Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(
                        saved.tracks.map(MusicItems::toMediaItem),
                        saved.index.coerceIn(0, saved.tracks.lastIndex),
                        saved.positionMs
                    )
                )
            }
        }
    }

    companion object {
        const val ACTION_OPEN_NOW_PLAYING = "io.github.brunoricardobento.teldra.ABRIR_A_TOCAR"
    }
}

fun RepeatMode.toPlayer(): Int = when (this) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
}
