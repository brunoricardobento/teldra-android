package com.drdisagree.teledrive.core.music

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.repository.FileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** O que o ecrã «A tocar» e o minileitor mostram. */
data class MusicUiState(
    val current: MusicTrack? = null,
    val artworkData: ByteArray? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    /** Mandado tocar (pode estar ainda a carregar, sobretudo no Chromecast). */
    val playWhenReady: Boolean = false,
    /** A música está a tocar no Chromecast (ou noutro aparelho da rede). */
    val casting: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val speed: Float = 1f,
    /** A fila «A seguir» (ainda por tocar). */
    val upNext: List<MusicTrack> = emptyList(),
    /** O resto da lista depois da fila, pela ordem em que vai tocar. */
    val nextFromList: List<MusicTrack> = emptyList(),
    val sleepTimer: SleepTimer = SleepTimer.Off,
    val error: String? = null,
    /** Posição da música atual na lista (1…total). */
    val index: Int = 0,
    val total: Int = 0,
) {
    val hasMedia: Boolean get() = current != null
}

/**
 * Ponte entre a app e o [MusicPlaybackService] (MediaController do Media3).
 * Um só por app (Koin single); liga-se ao serviço na primeira utilização.
 */
@UnstableApi
class MusicController(
    private val context: Context,
    private val store: MusicStore,
    private val fileRepository: FileRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var connecting = false

    private val _state = MutableStateFlow(MusicUiState())
    val state: StateFlow<MusicUiState> = _state.asStateFlow()

    init {
        // Regra do Bruno: um só dono da TV; a música larga-a quando outro modo a pede.
        CastHandoff.install(context)
        CastHandoff.musicRelease = { releaseTv() }
        CastHandoff.onFree = {
            // A TV ficou livre: o minileitor da música volta (em pausa, como estava).
            if (store.tvTaken.value) {
                store.tvTaken.value = false
                scope.launch { delay(800); if (store.videoCastScreens.value == 0 && store.live) connect() }
            } else if (controller == null && store.sessionLive.value) {
                // The music goes on on the phone: its controls have to be there.
                scope.launch { delay(800); if (controller == null && store.videoCastScreens.value == 0) connect() }
            }
        }
        scope.launch { store.sleepTimer.collect { refresh() } }
        scope.launch { store.queue.collect { refresh() } }
        scope.launch {
            // Bateria (13/12): a posição só se atualiza com um ecrã a mostrá-la (o Compose
            // deixa de recolher com a app em segundo plano ou o ecrã apagado).
            while (isActive) {
                val watched = _state.subscriptionCount.value > 0
                delay(if (watched) 250 else 2_000)
                if (watched && controller?.isPlaying == true) refreshPosition()
            }
        }
    }

    /** Pedido para abrir o ecrã «A tocar» (ao tocar uma música ou pela notificação). */
    private val _expanded = MutableStateFlow(false)
    val expanded: StateFlow<Boolean> = _expanded.asStateFlow()
    fun setExpanded(open: Boolean) { _expanded.value = open }

    /** Caminho da pasta no disco («/Música/Álbum»), para as listas .m3u8 e os .lrc. */
    suspend fun folderPathOf(folderId: String?): String {
        val names = ArrayList<String>()
        var id = folderId
        var guard = 0
        while (id != null && guard++ < 64) {
            val folder = fileRepository.getFolder(id) ?: break
            names += folder.name
            id = folder.parentId
        }
        return "/" + names.asReversed().joinToString("/")
    }

    /** Toca a música aberta na pré-visualização, com as outras músicas da mesma lista. */
    fun playFromPreview(files: List<DriveFile>, startId: String, localOnly: Boolean = false) {
        val start = files.firstOrNull { it.id == startId } ?: return
        if (store.localOnly != localOnly) {
            // Muda entre «na TV» e «neste aparelho»: a ligação nova faz o serviço refazer o leitor.
            store.localOnly = localOnly
            controller?.let { it.removeListener(listener); it.release() }
            controller = null
        }
        scope.launch {
            val path = folderPathOf(start.folderId)
            playFiles(files, path, startId, expand = true)
        }
    }

    /** Liga-se ao serviço (se houver uma sessão gravada, o minileitor aparece logo). */
    fun connect() = withController { }

    /**
     * Ecrã de vídeo com o botão de transmitir aberto/fechado. Com a música parada, o
     * leitor de música larga a ligação (e o Chromecast) até o ecrã fechar; depois de uma
     * foto volta a ligar-se e o minileitor reaparece onde estava, depois de um vídeo não
     * (ver [pause]).
     */
    fun videoCastScreen(open: Boolean) {
        val playing = controller?.isPlaying == true
        store.videoCastScreen(open)
        if (open && !playing) {
            controller?.let { it.removeListener(listener); it.release() }
            controller = null
            _state.value = MusicUiState()
        } else if (!open && store.videoCastScreens.value == 0) {
            scope.launch {
                kotlinx.coroutines.delay(800)
                // O vídeo (ou a foto) continua na TV depois de fechar o leitor: o leitor de
                // música só volta quando a TV acabar, senão tomava o Chromecast.
                while (store.videoCastScreens.value == 0 && tvShowingVideo()) kotlinx.coroutines.delay(3000)
                if (store.videoCastScreens.value == 0 && store.live) connect()
            }
        }
    }

    /**
     * Uma foto vai para a TV com a música a tocar: a música pára e o leitor de música
     * larga o Chromecast (senão tomava a ligação e a app caía).
     */
    suspend fun yieldCastToScreen() {
        val c = controller ?: return
        if (!c.playWhenReady && !c.isPlaying) return
        c.pause()
        kotlinx.coroutines.delay(400)
        // Volta a contar o ecrã aberto, agora com a música parada: o serviço larga o leitor.
        store.videoCastScreen(false)
        videoCastScreen(true)
    }

    private fun tvShowingVideo(): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val client = com.google.android.gms.cast.framework.CastContext.getSharedInstance()
            ?.sessionManager?.currentCastSession?.takeIf { it.isConnected }?.remoteMediaClient ?: return false
        val type = client.mediaInfo?.metadata?.mediaType
        client.hasMediaSession() &&
            (type == com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MOVIE || type == com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_PHOTO) &&
            client.playerState != com.google.android.gms.cast.MediaStatus.PLAYER_STATE_IDLE
    }.getOrDefault(false)

    // ------------------------------------------------------------ mandar tocar

    /**
     * Toca [files] (normalmente as músicas da pasta aberta) a começar em [startId].
     * As outras do mesmo sítio ficam na lista, para «seguinte» e aleatório.
     */
    fun playFiles(files: List<DriveFile>, folderPath: String, startId: String?, shuffle: Boolean? = null, expand: Boolean = false) {
        val tracks = files.filter(MusicItems::isMusic).map { MusicItems.fromFile(it, folderPath) }
        playTracks(tracks, startId, shuffle, expand)
    }

    fun playTracks(tracks: List<MusicTrack>, startId: String?, shuffle: Boolean? = null, expand: Boolean = false) {
        if (tracks.isEmpty()) return
        val start = tracks.indexOfFirst { it.id == startId }.coerceAtLeast(0)
        // Pedido do Bruno: com o minileitor à vista (minimizado), uma música nova troca-se
        // ali mesmo, sem abrir o ecrã «A tocar» (nem por uma fração de segundo).
        val keepMinimized = _state.value.hasMedia && _live.value && !_expanded.value
        val open = expand && !keepMinimized
        scope.launch {
            makeRoomForMusic()
            withController { c ->
                store.setQueue(emptyList())
                if (shuffle != null) c.shuffleModeEnabled = shuffle
                c.setMediaItems(tracks.map(MusicItems::toMediaItem), start, C.TIME_UNSET)
                c.prepare()
                c.play()
                // O ecrã «A tocar» só abre quando a música começa de facto.
                if (open) _expanded.value = true
            }
        }
    }

    /**
     * Pedido do Bruno: com um vídeo aberto (no ecrã ou no canto), abrir uma música
     * fecha o vídeo e toca a música. Espera que o ecrã do vídeo largue o leitor.
     */
    /** Outro modo pediu a TV: a música pára e solta o Chromecast (o serviço adormece). */
    private suspend fun releaseTv() {
        controller?.let { c -> if (c.playWhenReady || c.isPlaying) { c.pause(); delay(400) } }
        store.tvTaken.value = true
        controller?.let { it.removeListener(listener); it.release() }
        controller = null
        _state.value = MusicUiState()
        // Espera que o serviço solte de facto o CastPlayer (e que a ligação à TV volte, em
        // CastHandoff.claim): só depois o modo seguinte manda o seu pedido.
        kotlinx.coroutines.withTimeoutOrNull(3_000) { store.sessionLive.first { !it } }
    }

    private suspend fun makeRoomForMusic() {
        store.tvTaken.value = false
        store.requestCloseVideos()
        if (store.videoCastScreens.value > 0) {
            val closed = kotlinx.coroutines.withTimeoutOrNull(3000) { store.videoCastScreens.first { it == 0 } }
            // Um ecrã que não avisou que fechou deixava a música bloqueada para sempre.
            if (closed == null) { android.util.Log.w("TeldraCast", "ecrãs de vídeo por fechar: ${store.videoCastScreens.value}"); store.resetVideoCastScreens() }
        }
        android.util.Log.i("TeldraCast", "música pede a TV (dono: ${CastHandoff.owner ?: "-"}, TV em uso: ${CastHandoff.tvInUse})")
        // A TV estava com uma foto, um vídeo ou o VLC: desliga-os antes de a música ir.
        if (CastHandoff.tvInUse && CastHandoff.owner != CastMode.MUSIC && !store.localOnly) {
            CastHandoff.claim(context, CastMode.MUSIC)
            CastHandoff.ensureSession(context)
        }
    }

    /** «Tocar a seguir»: entra logo depois da música atual. */
    fun playNext(tracks: List<MusicTrack>) = insert(tracks, MusicStore.Insert.NEXT)

    /** «Adicionar à fila»: entra no fim da fila «A seguir» (antes do resto da lista). */
    fun addToQueue(tracks: List<MusicTrack>) = insert(tracks, MusicStore.Insert.END)

    private fun insert(tracks: List<MusicTrack>, how: MusicStore.Insert) {
        if (tracks.isEmpty()) return
        withController { c ->
            if (c.mediaItemCount == 0) { playTracks(tracks, null); return@withController }
            val queue = store.queue.value
            val index = when {
                c.shuffleModeEnabled -> c.mediaItemCount       // a ordem aleatória põe-nas no sítio certo
                how == MusicStore.Insert.NEXT -> c.currentMediaItemIndex + 1
                else -> (c.currentMediaItemIndex + 1 + queue.size).coerceAtMost(c.mediaItemCount)
            }
            store.pendingInsert = how
            val ids = tracks.map { it.id }
            store.setQueue(if (how == MusicStore.Insert.NEXT) ids + queue else queue + ids)
            c.addMediaItems(index, tracks.map(MusicItems::toMediaItem))
            store.pendingInsert = MusicStore.Insert.END
        }
    }

    fun removeFromUpNext(position: Int) = withController { c ->
        val target = upcomingIndices(c).getOrNull(position) ?: return@withController
        val id = c.getMediaItemAt(target).mediaId
        store.setQueue(store.queue.value.toMutableList().apply { remove(id) })
        c.removeMediaItem(target)
    }

    /** Arrastar na fila «A seguir» (só sem aleatório; com aleatório a ordem é a do aleatório). */
    fun moveInUpNext(from: Int, to: Int) = withController { c ->
        if (c.shuffleModeEnabled) return@withController
        val base = c.currentMediaItemIndex + 1
        val q = store.queue.value
        if (from !in q.indices || to !in q.indices) return@withController
        c.moveMediaItem(base + from, base + to)
        store.setQueue(q.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Salta para a n-ésima música do que vem a seguir (fila + lista). */
    fun jumpTo(position: Int) = withController { c ->
        val target = upcomingIndices(c).getOrNull(position) ?: return@withController
        val skippedQueue = store.queue.value.size.coerceAtMost(position)
        store.setQueue(store.queue.value.drop(skippedQueue))
        c.seekTo(target, 0)
        c.play()
    }

    /** Pausa a música (abrir um vídeo: vídeo e música não tocam ao mesmo tempo, regra do Bruno). */
    fun pause() {
        // Bruno's rule: closing the video leaves everything stopped, so the music does not come
        // back by itself, neither to the bar nor to the media card. The list stays saved.
        if (store.videoCastScreens.value > 0) {
            store.live = false
            _live.value = false
        }
        // Connecting only to pause would take over the TV, and the pause would go to the film on it.
        if (controller == null && !store.sessionLive.value) return
        val c = controller
        val remote = c != null && runCatching { c.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false)
        if ((c == null || remote) && tvShowingVideo()) return
        withController {
            if (it.isPlaying || it.playWhenReady) it.pause()
            if (!remote) scope.launch { makeRoomForVideo(it) }
        }
    }

    /**
     * The screen of the video was counted while the music still played, so the music player stayed
     * open, with its card next to the one of the video. Now that it is paused, it closes.
     */
    private suspend fun makeRoomForVideo(paused: MediaController) {
        delay(400)
        if (store.videoCastScreens.value == 0 || controller !== paused || paused.playWhenReady) return
        paused.removeListener(listener)
        paused.release()
        controller = null
        _live.value = false
        _state.value = MusicUiState()
        store.videoTookOver()
    }
    fun togglePlay() = withController { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    fun next() = withController { it.seekToNext() }
    /** Como no Spotify: depois de 3 s recomeça a música; antes disso vai para a anterior. */
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun setShuffle(on: Boolean) = withController { it.shuffleModeEnabled = on }
    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    fun setSpeed(speed: Float) = withController { it.setPlaybackSpeed(speed) }
    /** Recuar/avançar rápido (manter premido Anterior/Seguinte). */
    fun seekBy(deltaMs: Long) = withController { c ->
        val end = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        c.seekTo((c.currentPosition + deltaMs).coerceIn(0, end))
    }
    fun stop() = withController { c ->
        // No Chromecast, limpar a lista do telemóvel não para a TV: manda parar lá também.
        if (runCatching { c.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false)) {
            runCatching {
                @Suppress("DEPRECATION")
                com.google.android.gms.cast.framework.CastContext.getSharedInstance()
                    ?.sessionManager?.currentCastSession?.remoteMediaClient?.stop()
            }
        }
        c.stop(); c.clearMediaItems(); store.setQueue(emptyList())
    }

    fun setSleepTimer(timer: SleepTimer) = store.setSleepTimer(timer)
    fun sleepInMinutes(minutes: Int) = store.setSleepTimer(SleepTimer.inMinutes(System.currentTimeMillis(), minutes))

    fun excludedFromShuffle(): Set<String> = store.settings.value.shuffleExcluded

    /** Transição suave entre músicas (segundos; 0 = desligada) e álbuns sem pausas. */
    val settings get() = store.settings

    fun setCrossfade(seconds: Int) = store.updateSettings { it.copy(crossfadeSec = seconds.coerceIn(0, MusicSettings.MAX_CROSSFADE_SEC)) }

    fun setGaplessAlbums(on: Boolean) = store.updateSettings { it.copy(gaplessAlbums = on) }

    fun setExcludedFromShuffle(trackId: String, excluded: Boolean) = store.updateSettings { s ->
        s.copy(shuffleExcluded = if (excluded) s.shuffleExcluded + trackId else s.shuffleExcluded - trackId)
    }

    // ------------------------------------------------------------ estado

    private fun upcomingIndices(c: Player): List<Int> {
        val out = ArrayList<Int>()
        val timeline = c.currentTimeline
        if (timeline.isEmpty) return out
        var idx = c.currentMediaItemIndex
        val repeat = if (c.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else c.repeatMode
        while (out.size < timeline.windowCount - 1) {
            idx = timeline.getNextWindowIndex(idx, repeat, c.shuffleModeEnabled)
            if (idx == C.INDEX_UNSET || idx == c.currentMediaItemIndex) break
            out += idx
        }
        return out
    }

    /**
     * De que música são as etiquetas que o leitor tem (título, artista, capa). Ao trocar
     * de música (Tocar, Aleatório, Pôr na fila) o leitor ainda pode ter as da anterior:
     * até chegarem as novas, mostra-se o que a lista sabe da música nova.
     */
    private var metadataStale = false
    private var lastItemId: String? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val id = player.currentMediaItem?.mediaId
            if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) metadataStale = false
            else if (id != lastItemId && lastItemId != null) metadataStale = true
            lastItemId = id
            refresh()
            // Parado e sem músicas (Stop, deslizar o minileitor ou a notificação):
            // larga o serviço para ele poder fechar e a app sair da memória.
            if (player.mediaItemCount == 0 && player.playbackState == Player.STATE_IDLE) scope.launch {
                // Leaving the TV, the list is empty for a moment and then comes back on the phone.
                delay(EMPTY_MS)
                val now = controller
                if (now != null && now.mediaItemCount == 0 && now.playbackState == Player.STATE_IDLE) release()
            }
        }
    }

    private fun release() {
        val c = controller ?: return
        controller = null
        c.removeListener(listener)
        c.release()
        _live.value = false
        _expanded.value = false
        _state.value = MusicUiState()
    }

    /**
     * Já tocou alguma coisa desde que a app abriu (ou o serviço já estava a tocar).
     * A app aberta do zero não mostra o minileitor com a última música gravada; só
     * com multimédia viva, a tocar ou em pausa (pedido do Bruno).
     */
    private val _live = MutableStateFlow(false)
    val live: StateFlow<Boolean> = _live.asStateFlow()

    private fun refresh() {
        val c = controller ?: return
        val remote = runCatching { c.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false)
        if (remote && c.mediaItemCount > 0 && !tvShowingVideo()) CastHandoff.mark(CastMode.MUSIC)
        if (remote && tvShowingVideo()) {
            // A TV mostra um vídeo ou uma foto (não música): o leitor de música via o
            // Chromecast e mostrava o vídeo no minileitor (barra duplicada). Fica vazio.
            _live.value = false
            _state.value = MusicUiState(sleepTimer = store.sleepTimer.value)
            return
        }
        if ((c.isPlaying || c.playWhenReady) && c.mediaItemCount > 0) _live.value = true
        val item = c.currentMediaItem
        val upcoming = upcomingIndices(c).map { MusicItems.trackOf(c.getMediaItemAt(it)) }
        val queued = store.queue.value.size.coerceAtMost(upcoming.size)
        val liveOk = !metadataStale
        val current = item?.let { MusicItems.trackOf(it, if (liveOk) c.mediaMetadata else null) }
        current?.let(store::rememberTags)
        _state.value = MusicUiState(
            current = current,
            artworkData = if (liveOk) c.mediaMetadata.artworkData else item?.mediaMetadata?.artworkData,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            playWhenReady = c.playWhenReady,
            casting = runCatching { c.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false),
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: (item?.mediaMetadata?.durationMs ?: 0),
            shuffle = c.shuffleModeEnabled,
            repeat = when (c.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                else -> RepeatMode.OFF
            },
            speed = c.playbackParameters.speed,
            upNext = upcoming.take(queued),
            nextFromList = upcoming.drop(queued),
            sleepTimer = store.sleepTimer.value,
            error = c.playerError?.localizedMessage,
            index = c.currentMediaItemIndex + 1,
            total = c.mediaItemCount,
        )
    }

    private fun refreshPosition() {
        val c = controller ?: return
        _state.value = _state.value.copy(
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: _state.value.durationMs,
        )
    }

    private fun withController(action: (MediaController) -> Unit) {
        controller?.let { action(it); return }
        pending += action
        if (connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull() ?: run { pending.clear(); return@addListener }
            controller = c
            c.addListener(listener)
            val todo = pending.toList(); pending.clear()
            todo.forEach { it(c) }
            refresh()
        }, ContextCompat.getMainExecutor(context))
    }
}

private const val EMPTY_MS = 2_000L

/** Para os ecrãs: texto «artista · álbum» de uma música. */
fun MusicTrack.subtitle(): String = listOfNotNull(artist?.takeIf { it.isNotBlank() }, album?.takeIf { it.isNotBlank() })
    .joinToString(" · ")

