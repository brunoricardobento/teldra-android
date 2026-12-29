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
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.flow.collectLatest
import com.drdisagree.teledrive.core.media.MediaCard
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
class MusicPlaybackService : MediaLibraryService() {

    private val store: MusicStore by inject()
    private val dataSourceFactory: MusicDataSourceFactory by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val castServer: CastStreamServer by inject()
    private val library: MusicLibraryRepository by inject()
    private val tree by lazy { MusicBrowseTree(this) }

    /** O leitor do telemóvel. */
    private lateinit var player: ExoPlayer

    /**
     * O leitor que o MediaSession usa: o do telemóvel ou, a transmitir, o Chromecast
     * (o CastPlayer passa a lista e a posição de um para o outro). O «stop» que vem
     * de fora (notificação deslizada em pausa, botão Stop) fecha o serviço.
     */
    private lateinit var sp: Player
    private var session: MediaLibrarySession? = null
    private var lastShuffleItems: List<String> = emptyList()
    private var lastTrack: MusicTrack? = null
    /** O leitor atual foi feito sem o Chromecast («Reproduzir neste aparelho»). */
    private var sessionLocalOnly = false

    private val card by lazy { MediaCard(this, MediaCard.MUSIC) }

    /**
     * Paused on the phone, the card can be swiped away at once (Media3 holds it for 10 minutes).
     * With the TV that hold stays: it keeps the phone serving the music with the screen off.
     */
    private fun holdCard() =
        setForegroundServiceTimeoutMs(if (sp.isRemote()) DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS else 0)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (session != null && card.swipedWhilePlaying(intent, sp)) return START_STICKY
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(card)
        card.start()
        ensureSession()
        // A biblioteca para o Android Auto: segue o índice do disco ativo.
        scope.launch {
            library.observe().collectLatest { st ->
                tree.state = st
                tree.openedLists.clear()
                session?.notifyChildrenChanged(MusicBrowseTree.ROOT, 7, null)
            }
        }
        // Um ecrã de vídeo com o botão de transmitir aberto: com a música parada, o
        // leitor de música larga o Chromecast (senão mandava a música para a TV em vez
        // do vídeo). Volta quando a app se ligar outra vez.
        scope.launch {
            kotlinx.coroutines.flow.combine(store.videoCastScreens, store.tvTaken) { n, taken -> n > 0 || taken }.collect { busy ->
                if (busy && session != null && !sp.playWhenReady) sleepForVideo()
            }
        }
        scope.launch {
            store.videoTakesOver.collect {
                if (store.videoCastScreens.value > 0 && session != null && !sp.playWhenReady) sleepForVideo()
            }
        }
        scope.launch { tickLoop() }
    }

    /** Cria o leitor e o MediaSession (no arranque, ou de novo depois de dormir por causa de um vídeo). */
    private fun ensureSession(): MediaLibrarySession {
        session?.let { current ->
            if (sessionLocalOnly == store.localOnly) return current
            // «Reproduzir neste aparelho» (ou o contrário): refaz o leitor com/sem Chromecast.
            saveSession()
            sp.removeListener(listener)
            val oldPlayer = sp
            CastHandoff.musicDetach(this, keepTv = false) { oldPlayer.release(); current.release() }
            session = null
        }
        sessionLocalOnly = store.localOnly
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
        holdCard()

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OPEN_NOW_PLAYING)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val s = MediaLibrarySession.Builder(this, sp, SessionCallback())
            .setId("teldra-musica")
            .setSessionActivity(openApp)
            .build()
        session = s
        store.sessionLive.value = true
        restoreSession()
        return s
    }

    /** Grava a sessão e larga o leitor (e com ele o CastPlayer); o serviço fecha. */
    private fun sleepForVideo() {
        android.util.Log.i("TeldraCast", "música larga o Chromecast (vídeo aberto)")
        saveSession()
        session?.let { s ->
            sp.removeListener(listener)
            // Soltar o CastPlayer termina a ligação à TV (Media3): o Teldra volta a ligar ao
            // mesmo aparelho para a foto/vídeo que pediu a TV (CastHandoff.musicDetach).
            CastHandoff.musicDetach(this, keepTv = true) { s.player.release(); s.release() }
        }
        session = null
        store.sessionLive.value = false
        MediaCard.clear(this, MediaCard.MUSIC)
        MediaCard.note("music makes room for a video")
        stopSelf()
    }

    private fun buildSessionPlayer(local: ExoPlayer): Player {
        val withCast: Player = if (sessionLocalOnly) local else runCatching {
            val remote = RemoteCastPlayer.Builder(this)
                .setMediaItemConverter(TeldraCastConverter(castServer))
                .build()
            CastPlayer.Builder(this).setLocalPlayer(local).setRemotePlayer(remote)
                .setTransferCallback(CastQueueWindow.transfer)
                .build()
        }.getOrElse { local }                  // sem serviços Google: só o telemóvel
        return object : ForwardingPlayer(withCast) {
            // A transmitir, a TV só recebe uma janela da lista (limite de 512 KB do Cast).
            override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
                if (!isRemote()) return super.setMediaItems(mediaItems, startIndex, startPositionMs)
                windowedSet(mediaItems, startIndex, startPositionMs) { l, i, p -> super.setMediaItems(l, i, p) }
            }

            override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
                if (!isRemote()) return super.setMediaItems(mediaItems, resetPosition)
                windowedSet(mediaItems, 0, C.TIME_UNSET) { l, i, p -> super.setMediaItems(l, i, p) }
            }

            override fun setMediaItems(mediaItems: MutableList<MediaItem>) {
                if (!isRemote()) return super.setMediaItems(mediaItems)
                windowedSet(mediaItems, 0, C.TIME_UNSET) { l, i, p -> super.setMediaItems(l, i, p) }
            }

            override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {
                try { super.addMediaItems(index, if (isRemote()) mediaItems.take(CastQueueWindow.AFTER) else mediaItems) }
                catch (e: IllegalArgumentException) { android.util.Log.w("TeldraCast", "acrescentar à fila da TV falhou: ${e.message}") }
            }

            override fun addMediaItems(mediaItems: MutableList<MediaItem>) {
                try { super.addMediaItems(if (isRemote()) mediaItems.take(CastQueueWindow.AFTER) else mediaItems) }
                catch (e: IllegalArgumentException) { android.util.Log.w("TeldraCast", "acrescentar à fila da TV falhou: ${e.message}") }
            }

            override fun stop() {
                super.stop()
                onStopRequested()
            }
        }
    }

    /** Parado de fora: grava a sessão para «Retomar», limpa a lista e fecha o serviço. */
    private fun onStopRequested() {
        saveSession()
        store.live = false
        sp.clearMediaItems()
        store.setQueue(emptyList())
        stopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        if (session == null && (store.videoCastScreens.value > 0 || store.tvTaken.value)) {
            android.util.Log.i("TeldraCast", "música recusa ligação (ecrãs de vídeo ${store.videoCastScreens.value}, TV tomada ${store.tvTaken.value})")
            null
        } else ensureSession()

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session == null) { stopSelf(); return }
        // Fechar a app pelos recentes com a música em pausa fecha também o serviço.
        if (!sp.playWhenReady || sp.mediaItemCount == 0) {
            saveSession()
            stopSelf()
        }
    }

    override fun onDestroy() {
        card.stop()
        if (session != null) saveSession()
        runCatching { TeldraMusicWidget.update(this, widgetState().copy(playing = false)) }
        scope.cancel()
        session?.let { s ->
            // O do MediaSession: CastPlayer (larga também o ExoPlayer). Se outro modo tem a
            // TV (ou um ecrã de foto/vídeo está aberto), a ligação volta logo.
            val keepTv = store.tvTaken.value || store.videoCastScreens.value > 0 ||
                (CastHandoff.owner != null && CastHandoff.owner != CastMode.MUSIC)
            CastHandoff.musicDetach(this, keepTv) { s.player.release(); s.release() }
        }
        session = null
        store.sessionLive.value = false
        super.onDestroy()
    }

    // ---------------------------------------------------------------- estado

    private val listener = object : Player.Listener {
        override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) = holdCard()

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

            if (isFromTv(mediaItem.mediaId)) return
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
            // Entrada a subir depois de uma transição automática com crossfade.
            val prev = lastTrack
            fadeInMs = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) store.settings.value.transitionMs(prev, track) / 2 else 0L
            lastTrack = track
            applyVolume()
            pushWidget()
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
            if (isPlaying && sp.currentMediaItem?.let { isFromTv(it.mediaId) } == false) store.live = true
            pushWidget()
            if (!isPlaying) {
                recordPosition()
                saveSession()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Com «no fim desta música», o ExoPlayer pausa sozinho no fim da faixa.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) endSleepTimer()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            applyVolume()
            pushWidget()
        }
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

    /**
     * Bateria (13/12): antes acordava de 100 em 100 ms sempre (também em pausa). Agora 4×/s
     * a tocar, 10×/s só durante uma transição suave (volume a subir/descer) e 1×/s parado.
     */
    private suspend fun tickLoop() {
        var lastSlow = 0L
        var lastSave = 0L
        while (scope.isActive) {
            val playing = session != null && sp.isPlaying
            delay(
                when {
                    !playing -> 1_000L
                    inTransition() -> 100L
                    else -> 250L
                }
            )
            if (session == null) continue
            applyVolume()
            val now = System.currentTimeMillis()
            if (now - lastSlow < 500) continue
            lastSlow = now
            val timer = store.sleepTimer.value
            player.pauseAtEndOfMediaItems = timer == SleepTimer.EndOfTrack
            if (timer is SleepTimer.At && timer.shouldStop(now, trackEnded = false)) {
                sp.pause()
                endSleepTimer()
            }
            if (sp.isPlaying && now - lastSave >= 10_000) {   // a cada 10 s
                lastSave = now
                recordPosition()
                saveSession()
            }
        }
    }

    /** Volume a subir no início ou a descer no fim de uma música (transição suave). */
    private fun inTransition(): Boolean {
        val crossfade = store.settings.value.crossfadeMs
        if (crossfade <= 0) return false
        if (fadeInMs > 0) return true
        val duration = sp.duration
        return duration != C.TIME_UNSET && duration - sp.currentPosition < crossfade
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
        player.volume = (sleep * gain * fadeFactor(track, remaining)).coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------- widget

    private var coverFor: String? = null
    private var coverBitmap: android.graphics.Bitmap? = null

    private fun widgetState(): TeldraMusicWidget.NowPlaying {
        val item = sp.currentMediaItem ?: return TeldraMusicWidget.NowPlaying()
        val track = MusicItems.trackOf(item, sp.mediaMetadata)
        val art = sp.mediaMetadata.artworkData
        val key = item.mediaId + ":" + (art?.size ?: 0)
        if (key != coverFor) {
            coverFor = key
            coverBitmap = art?.let { bytes ->
                runCatching {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= 160) sample *= 2
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                }.getOrNull()
            }
        }
        return TeldraMusicWidget.NowPlaying(track.title, track.artist, sp.isPlaying || sp.playWhenReady, coverBitmap)
    }

    private fun pushWidget() {
        runCatching { TeldraMusicWidget.update(this, widgetState()) }
    }

    /** Duração da entrada a subir da música atual (0 = sem transição). */
    private var fadeInMs = 0L

    /**
     * Transição entre músicas: o fim da atual desce de volume e a seguinte entra a
     * subir (metade do tempo para cada lado). Só a tocar no telemóvel, e nunca entre
     * faixas seguidas do mesmo álbum se «sem pausas» estiver ligado.
     */
    private fun fadeFactor(track: MusicTrack?, remaining: Long?): Float {
        if (track == null || castActive()) return 1f
        val settings = store.settings.value
        if (settings.crossfadeMs <= 0) return 1f
        var f = 1f
        if (fadeInMs > 0) {
            val pos = sp.currentPosition
            if (pos < fadeInMs) f = (pos.toFloat() / fadeInMs).coerceIn(0f, 1f) else fadeInMs = 0
        }
        if (remaining != null && remaining >= 0 && sp.hasNextMediaItem() && !player.pauseAtEndOfMediaItems) {
            val next = runCatching { sp.getMediaItemAt(sp.nextMediaItemIndex) }.getOrNull()?.let { MusicItems.trackOf(it) }
            val half = settings.transitionMs(track, next) / 2
            if (half > 0 && remaining < half) f *= (remaining.toFloat() / half).coerceIn(0f, 1f)
        }
        return f
    }

    /** A transmitir para o Chromecast, o volume do telemóvel não conta. */
    private fun castActive(): Boolean = !sessionLocalOnly && runCatching {
        com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession?.isConnected == true
    }.getOrDefault(false)

    private fun recordPosition() {
        val item = sp.currentMediaItem ?: return
        if (isFromTv(item.mediaId)) return
        store.recordPosition(MusicItems.trackOf(item), sp.currentPosition, sp.playbackParameters.speed)
    }

    /** Assinatura da lista gravada (músicas, ordem, fila, modos): igual = só grava o sítio. */
    private var savedSignature: Int? = null

    private fun saveSession() {
        if (!::sp.isInitialized || session == null || sp.mediaItemCount == 0) return
        val ids = items().map { it.mediaId }
        if (ids.any(::isFromTv)) return               // the TV is showing something else: keep the last list of music
        val signature = listOf(ids, sp.shuffleModeEnabled, sp.repeatMode, store.queue.value).hashCode()
        val index = sp.currentMediaItemIndex.coerceAtLeast(0)
        if (signature == savedSignature) {
            store.savePlace(SavedPlace(ids.getOrNull(index)?.let { MusicItems.trackOf(sp.getMediaItemAt(index)).id } ?: return, index, sp.currentPosition.coerceAtLeast(0)))
            return
        }
        savedSignature = signature
        store.savePlace(SavedPlace(MusicItems.trackOf(sp.getMediaItemAt(index)).id, index, sp.currentPosition.coerceAtLeast(0)))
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
        // Preparing it brings up the media card. With nothing played yet that was a card for a song
        // nobody asked for, on opening the app or closing a video; Play prepares it by itself.
        if (store.live) sp.prepare()
    }

    // ---------------------------------------------------------------- sessão

    private inner class SessionCallback : MediaLibrarySession.Callback {

        /**
         * Android asks whether it may offer the last music after its card is gone. It must not:
         * that is one more card, there also when a video is open, and a card that [MediaCard] puts
         * back would inherit its hidden state. Media3 answers the phone's interface with the
         * commands of its own notification controller, so the library is taken out of those.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (session.isMediaNotificationController(controller)) {
                val all = MediaSession.ConnectionResult.AcceptedResultBuilder(session).build().availableSessionCommands
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        all.buildUpon().remove(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT)).build()
                    )
                    .build()
            }
            val offersLast = controller.packageName == "com.android.systemui" &&
                controller.connectionHints.getBoolean(android.service.media.MediaBrowserService.BrowserRoot.EXTRA_RECENT)
            return if (offersLast) MediaSession.ConnectionResult.reject() else super.onConnect(session, controller)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map(::resolve).toMutableList())

        /**
         * Tocar uma música escolhida numa pasta do Android Auto toca a pasta toda a
         * partir dela (álbum, lista, pasta…), como no separador Música.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val single = mediaItems.singleOrNull()
            val parent = single?.let { MusicBrowseTree.parentOf(it.mediaId) }
            if (single != null && parent != null) {
                val out = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                scope.launch {
                    val tracks = runCatching { tracksFor(parent) }.getOrNull().orEmpty()
                    val id = MusicBrowseTree.trackIdOf(single.mediaId)
                    val index = tracks.indexOfFirst { it.id == id }
                    out.set(
                        if (index >= 0) MediaSession.MediaItemsWithStartPosition(tracks.map(MusicItems::toMediaItem), index, startPositionMs)
                        else MediaSession.MediaItemsWithStartPosition(listOf(resolve(single)), 0, startPositionMs)
                    )
                }
                return out
            }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems.map(::resolve), startIndex, startPositionMs)
            )
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(tree.root(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val out = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            scope.launch {
                if (parentId.startsWith("list:")) runCatching { tracksFor(parentId) }
                val all = tree.children(parentId)
                val from = (page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()
                val to = (from.toLong() + pageSize).coerceAtMost(all.size.toLong()).toInt()
                out.set(LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params))
            }
            return out
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = tree.item(mediaId)
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            session.notifySearchResultChanged(browser, query, tree.search(query).size, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val all = tree.search(query)
            val from = (page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()
            val to = (from.toLong() + pageSize).coerceAtMost(all.size.toLong()).toInt()
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params))
        }

        /** «Retomar» a partir dos controlos do sistema depois de a app ter sido fechada. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = store.loadSession()
            return if (saved == null || saved.tracks.isEmpty()) {
                Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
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

    /** Um MediaItem vindo de fora (Android Auto, relógio) com a música completa e o URI. */
    private fun resolve(item: MediaItem): MediaItem {
        val id = MusicBrowseTree.trackIdOf(item.mediaId)
        return tree.track(id)?.let(MusicItems::toMediaItem) ?: MusicItems.withUri(item)
    }

    /** As músicas de uma pasta da árvore; as listas .m3u8 leem-se do disco na primeira vez. */
    private suspend fun tracksFor(parentId: String): List<MusicTrack> {
        tree.tracksOf(parentId)?.let { return it }
        if (parentId.startsWith("list:")) {
            val path = parentId.removePrefix("list:")
            val playlist = tree.state.playlists.firstOrNull { it.path == path } ?: return emptyList()
            val tracks = library.open(playlist, tree.state.library.tracks)
            tree.openedLists[path] = tracks
            return tracks
        }
        return emptyList()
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
