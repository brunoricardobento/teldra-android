package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.drdisagree.teledrive.presentation.music.TeldraColors
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.cast.Cast
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.dlna.DlnaCast
import com.drdisagree.teledrive.core.dlna.DlnaDevice
import com.drdisagree.teledrive.core.dlna.DlnaItem
import com.drdisagree.teledrive.core.dlna.DlnaState
import com.drdisagree.teledrive.core.music.CastMime
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.core.video.SidecarSubtitles
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_unlock_controls
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.music.musicString
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.runtime.collectAsState
import com.drdisagree.teledrive.core.video.VideoSubtitleChoices
import com.drdisagree.teledrive.core.cast.CastFilm
import com.drdisagree.teledrive.core.cast.CastSubtitle
import com.drdisagree.teledrive.core.cast.CastVideo
import org.koin.compose.koinInject

/** Estado da transmissão de um vídeo para a TV / Chromecast. */
@Stable
class VideoCastState {
    var session by mutableStateOf<CastSession?>(null)
    var loaded by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    /** TV DLNA (Samsung, LG…) com este vídeo; exclui a ligação do Google Cast. */
    var tv by mutableStateOf<DlnaDevice?>(null)
    /** O vídeo está na TV DLNA mas não arranca: o mais certo é ela estar a pedir autorização. */
    var checkTv by mutableStateOf(false)
    /** Legendas do vídeo na TV DLNA (id, nome) e a escolhida (null = sem legendas). */
    var tvSubs by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var tvSub by mutableStateOf<String?>(null)
    /** Muda a legenda na TV DLNA: ela só a lê ao abrir, por isso o vídeo volta a abrir no mesmo ponto. */
    var pickTvSub: (String?) -> Unit = {}

    /** Este vídeo está (ou está a ir) para uma TV: o telemóvel é o comando. */
    val active: Boolean get() = session != null || tv != null
    val casting: Boolean get() = active && loaded
    val deviceName: String get() = tv?.name ?: session?.castDevice?.friendlyName.orEmpty()

    private val tvPlayer get() = DlnaCast.now.value?.player

    fun togglePlay() { if (tv != null) tvPlayer?.togglePlay() else client?.togglePlayback() }
    /** Where the video was sent from, and whether VLC already took over because the TV refused it. */
    var startMs = 0L
    var fellBack = false
    /** The TV accepted the video: an error seen from here on is about this one. */
    var accepted = false
    fun pause() { if (tv != null) { if (playing) tvPlayer?.togglePlay() } else client?.pause() }
    fun changeVolume(up: Boolean) {
        if (tv != null) tvPlayer?.changeVolume(if (up) 2 else -2)
        else com.drdisagree.teledrive.core.music.CastRemote.changeVolume(up)
    }
    /** The sound track chosen on the cast screen (null: the one heard on the phone). */
    var audio by mutableStateOf<Int?>(null)
    /** The phone is converting the sound, and only the sound. */
    var convertingSound by mutableStateOf(false)
    /** The picture is H.264, so converting the sound is enough. */
    var h264 = false
    var pickAudio: (Int) -> Unit = {}
    /** The subtitles that can go to the Chromecast: files, and tracks inside the film. */
    var fileSubs by mutableStateOf<List<CastSubtitle>>(emptyList())
    var insideSubs by mutableStateOf<List<CastSubtitle>>(emptyList())
    /** What the phone's player knew of the film before it was stopped to free its memory. */
    var tracks: androidx.media3.common.Tracks? = null
    var totalMs = 0L
    /** VLC takes over: the phone's player does not open the film again. */
    var toVlc = false
    fun seekTo(ms: Long) {
        if (tv != null) tvPlayer?.seek(ms) else if (!CastFilm.seek(client, ms)) client?.seek(MediaSeekOptions.Builder().setPosition(ms).build())
        positionMs = ms
    }
    fun stop(context: android.content.Context) {
        if (tv != null) DlnaCast.stop(context) else com.drdisagree.teledrive.core.music.CastRemote.endSession()
    }
    val client: RemoteMediaClient? get() = session?.remoteMediaClient
    /** A TV engasga (o Telegram não acompanha): pausa, lê ~60 s à frente e retoma. */
    val guard = com.drdisagree.teledrive.core.video.StreamGuardState()
}

/**
 * A TV ligada já está a mostrar este ficheiro (o leitor do telemóvel foi refeito a meio da
 * transmissão: ecrã refeito, linha do ficheiro atualizada pela sincronização…). Nesse caso o
 * leitor do telemóvel abre em pausa, em vez de tocar o filme ao mesmo tempo que a TV.
 */
internal fun tvShowingFile(server: CastStreamServer, fileId: String): Boolean = DlnaCast.now.value?.fileId == fileId || runCatching {
    val session = com.google.android.gms.cast.framework.CastContext.getSharedInstance()
        ?.sessionManager?.currentCastSession ?: return false
    if (!session.isConnected && !session.isConnecting && !session.isSuspended) return false
    // Connecting again: the TV has not said what it is playing yet, but it was this.
    if (!session.isConnected && CastVideo.videoId == fileId) return true
    val client = session.remoteMediaClient ?: return CastVideo.videoId == fileId
    if (!client.hasMediaSession() && CastVideo.videoId == fileId) return true
    showingOnTv(server, client, fileId)
}.getOrDefault(false)

private fun showingOnTv(server: CastStreamServer, client: RemoteMediaClient?, fileId: String): Boolean =
    client != null && client.hasMediaSession() && client.playerState != MediaStatus.PLAYER_STATE_IDLE &&
        (CastFilm.on(client)?.fileId == fileId || server.isUrlOf(client.mediaInfo?.contentId, fileId))

private fun currentCast(): CastSession? = runCatching {
    com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
}.getOrNull()?.takeIf { it.isConnected }

/** The film is on the TV: the phone keeps the point, but not the megabytes it had read ahead. */
private fun Player.rest() { pause(); stop() }

/** Back on the phone at [ms]. */
private fun Player.wake(ms: Long, play: Boolean) {
    seekTo(ms)
    if (playbackState == Player.STATE_IDLE) prepare()
    if (play) play() else pause()
}

/**
 * Liga o vídeo aberto ao Chromecast: quando se escolhe um aparelho no botão de
 * transmitir, o vídeo (e as legendas que estão ao lado dele, convertidas para
 * WebVTT) passa para a TV na posição em que estava, e o telemóvel fica como
 * comando. Ao desligar, o vídeo continua no telemóvel onde a TV ia.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun rememberVideoCast(
    fileId: String,
    title: String,
    player: Player?,
    isActivePage: Boolean,
    /** Ficheiros fora do disco do Telegram (Google Drive): nome e legendas (id, nome). */
    fileName: String? = null,
    subtitles: List<Pair<String, String>>? = null,
    /** Outro leitor (VLC): posição, pausa e retomar no telemóvel. */
    localPosition: (() -> Long)? = null,
    onLocalPause: (() -> Unit)? = null,
    onLocalResume: ((Long) -> Unit)? = null,
    /** The Chromecast cannot play this .mkv as it is: (device, position, sound track) to cast it through VLC. */
    onNeedsVlc: ((String, Long, Int) -> Unit)? = null,
): VideoCastState {
    val context = LocalContext.current
    val state = remember(fileId) { VideoCastState() }
    val server = koinInject<CastStreamServer>()
    val files = koinInject<FileRepository>()
    val sidecars = koinInject<SidecarSubtitles>()
    val active by rememberUpdatedState(isActivePage)
    val localPlayer by rememberUpdatedState(player)
    val position by rememberUpdatedState(localPosition)
    val pause by rememberUpdatedState(onLocalPause)
    val resume by rememberUpdatedState(onLocalResume)
    val cast = remember { runCatching { Cast.getSingletonInstance(context) }.getOrNull() }
    // «Reproduzir neste aparelho»: toca no telemóvel mesmo com a TV ligada; só vai para a
    // TV se se escolher um aparelho neste ecrã.
    val playHere = LocalPlayHere.current
    val res = com.drdisagree.teledrive.presentation.music.musicResources()
    val needsVlc by rememberUpdatedState(onNeedsVlc)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    /** Where to load from, when it is not the position of the phone's player. */
    var reloadAt by remember(fileId) { mutableStateOf<Long?>(null) }

    DisposableEffect(cast, fileId) {
        if (cast == null) return@DisposableEffect onDispose { }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, sessionId: String) {
                CastScreen.changing = false
                if (active) state.session = session
            }
            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
                if (active && !playHere) state.session = session
                // Voltou a ligar a meio do filme: o telemóvel continua acordado a servir o vídeo.
                if (state.loaded) com.drdisagree.teledrive.core.music.CastKeepAliveService.start(context, session.castDevice?.friendlyName, google = true)
            }
            // Só volta a tocar no telemóvel quando se pára de transmitir (botão Cast, «Parar a
            // transmissão»). Ligação perdida (ecrã desligado, Wi-Fi a poupar energia, rede a
            // falhar): a TV continua a tocar sozinha, por isso o telemóvel fica em pausa.
            override fun onSessionEnded(session: CastSession, error: Int) =
                stopped(handBack = error == com.google.android.gms.cast.CastStatusCodes.SUCCESS)
            override fun onSessionSuspended(session: CastSession, reason: Int) {
                // Suspensa = o Cast tenta voltar a ligar sozinho (onSessionResumed); o
                // telemóvel continua de comando e não toca o filme ao mesmo tempo que a TV.
                CastLog.i(context, "ligação à TV suspensa (motivo $reason); o vídeo continua na TV")
            }
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) { CastScreen.changing = false; reloadAt = null }
            override fun onSessionEnding(session: CastSession) {}
            override fun onSessionResuming(session: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) = stopped(handBack = false)

            fun stopped(handBack: Boolean) {
                val asked = com.drdisagree.teledrive.core.music.CastRemote.stopping
                com.drdisagree.teledrive.core.music.CastRemote.stopping = false
                CastLog.i(context, "ligação à TV acabou (pedido: $asked, sem erro: $handBack, aos ${state.positionMs / 1000} s)")
                // Stopped from the lock screen: ready at the same point, without playing by itself.
                val onScreen = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                com.drdisagree.teledrive.core.music.CastKeepAliveService.stop(context)
                // O Teldra está a trocar de modo na TV: não volta a tocar no telemóvel.
                if (state.loaded && !com.drdisagree.teledrive.core.music.CastHandoff.reconnecting && com.drdisagree.teledrive.core.music.CastHandoff.owner.let { it == null || it == com.drdisagree.teledrive.core.music.CastMode.VIDEO }) {
                    if (state.tv != null) {
                        // A DLNA TV took over and already has the video.
                    } else if (CastScreen.changing) {
                        // On the way to another device: it goes on there from the same point.
                        reloadAt = state.positionMs
                        localPlayer?.wake(state.positionMs, play = false)
                    } else if ((handBack || asked) && onScreen) {
                        resume?.invoke(state.positionMs) ?: localPlayer?.wake(state.positionMs, play = true)
                    } else {
                        // Fica pronto no ponto onde a TV ia, mas parado: quem quiser carrega no Play.
                        CastLog.i(context, "ligação à TV perdida; o telemóvel fica em pausa")
                        localPlayer?.wake(state.positionMs, play = false)
                    }
                } else if (state.tv == null && !state.toVlc) localPlayer?.let { p ->
                    // Stopped half way through loading: the phone takes the film back.
                    if (p.playbackState == Player.STATE_IDLE && p.playerError == null) p.wake(state.positionMs.takeIf { it > 0 } ?: p.currentPosition, play = false)
                }
                if (!com.drdisagree.teledrive.core.music.CastHandoff.reconnecting) {
                    CastFilm.clear()
                    // Lost, not stopped: the point stays known, in case the same video goes back to the TV.
                    if (handBack || asked) CastVideo.end()
                }
                state.session = null
                if (state.tv == null) state.loaded = false
            }
        }
        cast.addSessionManagerListener(listener)
        // Já estava ligado a um aparelho (escolhido noutro ecrã): usa essa ligação.
        runCatching {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
        }.getOrNull()?.takeIf { it.isConnected && active && !playHere }?.let { state.session = it }
        onDispose { cast.removeSessionManagerListener(listener) }
    }
    // A página passa a ser a visível (o vídeo abriu depois da foto, ou deslizou-se): usa a
    // ligação que já existe; com a TV noutro modo sem ligação (VLC), volta a ligar.
    LaunchedEffect(isActivePage) {
        if (!isActivePage || playHere || state.session != null || cast == null) return@LaunchedEffect
        val current = runCatching {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
        }.getOrNull()?.takeIf { it.isConnected }
        if (current != null) { state.session = current; return@LaunchedEffect }
        if (com.drdisagree.teledrive.core.music.CastHandoff.tvInUse) {
            com.drdisagree.teledrive.core.music.CastHandoff.claim(context, com.drdisagree.teledrive.core.music.CastMode.VIDEO)
            if (com.drdisagree.teledrive.core.music.CastHandoff.ensureSession(context)) {
                state.session = runCatching {
                    com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
                }.getOrNull()?.takeIf { it.isConnected }
            }
        }
    }

    // Legenda juntada à mão ou atraso mudado a transmitir: volta a carregar no mesmo ponto.
    val subsVersions by VideoSubtitleChoices.versions.collectAsState()
    val subsVersion = subsVersions[fileId] ?: 0
    var loadedSubsVersion by remember(fileId) { mutableStateOf(subsVersion) }
    var reloadTick by remember(fileId) { mutableStateOf(0) }
    var forceSound by remember(fileId) { mutableStateOf(false) }
    val trackWord = musicString(R.string.video_subs_subtitle)
    /** The files that go with the video: the ones added by hand first. Only these kinds can be converted. */
    suspend fun findFileSubs(): List<CastSubtitle> {
        val chosen = VideoSubtitleChoices.added(fileId).map { it.name to CastSubtitle(it.fileId, 0, it.label, it.language) }
        val rest = subtitles?.map { (id, n) -> n to CastSubtitle(id, 0, n, n.substringBeforeLast('.').substringAfterLast('.', "").takeIf { it.length in 2..3 }) }
            ?: sidecars.find(fileId).map { it.name to CastSubtitle(it.fileId, 0, it.label, it.language) }
        return (chosen + rest).filter { it.first.endsWith(".srt", true) || it.first.endsWith(".vtt", true) }
            .map { it.second }.distinctBy { it.fileId }.take(MAX_CAST_SUBS)
    }
    /** What the phone's player knows of the film; it takes a moment after opening the file. */
    suspend fun knowTracks(): androidx.media3.common.Tracks? {
        if (state.tracks == null) state.tracks = kotlinx.coroutines.withTimeoutOrNull(8_000) {
            while (localPlayer?.currentTracks?.isEmpty != false) delay(200)
            localPlayer?.currentTracks
        }
        localPlayer?.duration?.takeIf { it > 0 }?.let { state.totalMs = it }
        return state.tracks
    }
    /** The TV already has this video: the phone becomes its remote control, without starting it again. */
    suspend fun attach(client: RemoteMediaClient) {
        pause?.invoke() ?: localPlayer?.pause()
        state.positionMs = CastVideo.lastMs
        CastFilm.on(client)?.let { film ->
            state.audio = film.audio
            state.h264 = true
            state.convertingSound = true
        }
        state.accepted = true
        state.loaded = true
        state.fileSubs = findFileSubs()
        if (localPlayer != null) {
            knowTracks()?.let { tracks ->
                state.insideSubs = tracks.insideSubtitles(trackWord).first
                state.h264 = tracks.castSource(state.audio).h264
                if (state.audio == null) state.audio = 0
            }
            if (state.casting) localPlayer?.rest()
        }
    }
    val reloadFrom = { ms: Long ->
        reloadAt = ms
        state.loaded = false
        reloadTick++
    }
    /** The TV refused a video that looked fine: first only the sound is converted, then everything. */
    val fallBack = {
        val convert = needsVlc
        if (!state.convertingSound && state.h264 && !forceSound) {
            CastLog.i(context, "a TV recusou o ficheiro original; converto só o som")
            forceSound = true
            reloadFrom(state.startMs)
        } else if (!state.fellBack && convert != null) {
            state.fellBack = true
            state.loaded = false
            state.toVlc = true
            CastLog.i(context, "a TV recusou o vídeo; vai pelo VLC")
            convert(state.deviceName, state.startMs, state.audio ?: 0)
        }
    }
    state.pickAudio = { index ->
        if (index != (state.audio ?: 0)) {
            state.audio = index
            reloadFrom(state.positionMs)
        }
    }
    var newestSub by remember(fileId) { mutableStateOf(VideoSubtitleChoices.added(fileId).firstOrNull()?.fileId) }
    LaunchedEffect(subsVersion) {
        val newest = VideoSubtitleChoices.added(fileId).firstOrNull()?.fileId
        val added = newest != null && newest != newestSub
        newestSub = newest
        if (subsVersion == loadedSubsVersion || !state.loaded) return@LaunchedEffect
        if (state.tv == null) {
            // Chromecast: only the subtitle changes, and only if there is one to show.
            loadedSubsVersion = subsVersion
            state.fileSubs = findFileSubs()
            if (added) state.fileSubs.firstOrNull { it.fileId == newest }?.let { CastVideo.choose(it) }
            CastVideo.look(VideoSubtitleChoices.delayMs(fileId), VideoSubtitleChoices.style.value.line)
            return@LaunchedEffect
        }
        // A DLNA TV only reads the subtitle when it opens the video.
        if (!added && state.tvSub == null) return@LaunchedEffect
        delay(800)
        reloadAt = state.positionMs
        state.loaded = false
        reloadTick++
    }

    // TV DLNA: o vídeo que está nela é este, ou ela foi escolhida com este vídeo à vista.
    val tv by DlnaCast.selected.collectAsState()
    val onTv by DlnaCast.now.collectAsState()
    val tvAtOpen = remember(fileId) { DlnaCast.selected.value }
    LaunchedEffect(tv, onTv?.fileId, isActivePage, reloadTick) {
        val device = tv
        val mine = onTv?.fileId == fileId
        if (device == null || (!mine && !isActivePage)) {
            if (state.tv == null) return@LaunchedEffect
            // A transmissão acabou, ou a TV passou para outro vídeo.
            val ended = device == null
            state.tv = null; state.loaded = false; state.checkTv = false; reloadAt = null
            if (!ended) return@LaunchedEffect
            val last = DlnaCast.lastStatus
            when {
                DlnaCast.stoppedByUser -> if (state.session == null && active) resume?.invoke(state.positionMs) ?: localPlayer?.wake(state.positionMs, play = true)
                last?.state == DlnaState.FAILED -> {
                    val msg = if (last.checkTv) res.getString(R.string.cast_dlna_check) else res.getString(R.string.video_cast_failed, last.error.orEmpty())
                    CastLog.i(context, msg, toast = true)
                    localPlayer?.wake(state.positionMs, play = false)
                }
                else -> localPlayer?.wake(state.positionMs, play = false)
            }
            return@LaunchedEffect
        }
        // «Reproduzir neste aparelho»: só vai para a TV se ela for escolhida neste ecrã.
        if (playHere && device === tvAtOpen) return@LaunchedEffect
        if (mine && reloadAt == null) {
            // Reabrir o leitor de um vídeo que já está na TV: fica como comando, sem recomeçar.
            if (state.tv == null) {
                pause?.invoke() ?: localPlayer?.pause()
                state.tvSubs = tvSubtitles(fileId, subtitles, sidecars)
                state.tvSub = DlnaCast.now.value?.subtitleId
            }
            state.tv = device; state.loaded = true
            return@LaunchedEffect
        }
        if (!isActivePage) return@LaunchedEffect
        val from = reloadAt ?: state.positionMs.takeIf { state.active && state.loaded } ?: position?.invoke() ?: localPlayer?.currentPosition ?: 0L
        val again = reloadAt != null
        pause?.invoke() ?: localPlayer?.pause()
        state.tv = device; state.loaded = false; state.positionMs = from
        val file = if (fileName != null) null else files.getFile(fileId)
        val name = fileName ?: file?.name ?: return@LaunchedEffect
        val known = state.tvSubs.map { it.first }.toSet()
        val subs = tvSubtitles(fileId, subtitles, sidecars)
        // Da primeira vez, e quando se junta uma legenda, mostra-se a primeira; senão fica a escolhida.
        if (!again || subs.firstOrNull()?.first.let { it != null && it !in known }) state.tvSub = subs.firstOrNull()?.first
        state.tvSubs = subs
        loadedSubsVersion = VideoSubtitleChoices.versions.value[fileId] ?: 0
        val srt = state.tvSub?.let { server.srtUrlFor(it, VideoSubtitleChoices.delayMs(fileId)) }
        val mime = DlnaCast.mimeFor((file?.mimeType?.takeIf { it.startsWith("video/") } ?: CastMime.of(name)).takeIf { it.startsWith("video/") } ?: "video/mp4")
        val url = server.dlnaUrlFor(fileId, name, mime, srt)
        if (url == null) {
            CastLog.i(context, res.getString(R.string.video_cast_no_network), toast = true)
            DlnaCast.stop(context)
            return@LaunchedEffect
        }
        CastLog.i(context, "TV DLNA ${device.name}: $name ($mime, legenda: ${srt != null})")
        reloadAt = null
        CastScreen.changing = false
        state.loaded = true
        localPlayer?.rest()
        DlnaCast.load(context, fileId, DlnaItem(url, mime, title, srt), from, state.tvSub)
        com.drdisagree.teledrive.core.permissions.askBatteryOnceForCasting(context)
    }
    state.pickTvSub = { id ->
        if (id != state.tvSub) {
            state.tvSub = id
            reloadAt = state.positionMs
            state.loaded = false
            reloadTick++
        }
    }
    LaunchedEffect(onTv?.player, onTv?.fileId == fileId) {
        val current = onTv?.takeIf { it.fileId == fileId } ?: return@LaunchedEffect
        current.player.status.collect { s ->
            state.positionMs = s.positionMs
            state.durationMs = s.durationMs
            state.playing = s.state == DlnaState.PLAYING || s.state == DlnaState.LOADING
            state.buffering = s.state == DlnaState.LOADING
            state.checkTv = s.checkTv
        }
    }

    // Aparelho escolhido: carrega o vídeo nele.
    LaunchedEffect(state.session, isActivePage, reloadTick) {
        val first = state.session ?: return@LaunchedEffect
        if (!isActivePage || (state.loaded && state.tv == null)) return@LaunchedEffect
        // The screen was made again (notification, locked phone) while the TV went on: wait for the TV
        // to say what it is playing, instead of sending the film again from the start.
        if (reloadAt == null && state.tv == null && CastVideo.videoId == fileId) {
            runCatching { first.remoteMediaClient?.requestStatus() }
            state.positionMs = CastVideo.lastMs
            state.durationMs = CastVideo.totalMs
            for (i in 1..20) {
                val client = (currentCast() ?: first).remoteMediaClient
                if (client != null && showingOnTv(server, client, fileId)) { attach(client); return@LaunchedEffect }
                // It answered, and it is not playing this any more.
                if (i > 4 && client?.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_IDLE) break
                delay(250)
            }
        }
        // Coming from a DLNA TV: go on from where it was.
        val tvAt = state.positionMs.takeIf { state.tv != null && state.loaded }
        loadedSubsVersion = subsVersion
        DlnaCast.stop(context)  // uma TV de cada vez
        // Um só dono da TV: a foto, a música ou o VLC que lá estavam param por completo.
        com.drdisagree.teledrive.core.music.CastHandoff.claim(context, com.drdisagree.teledrive.core.music.CastMode.VIDEO, first.castDevice?.friendlyName)
        // Dá tempo ao leitor de música de largar o aparelho, se lá estava.
        delay(1200)
        // A troca pode ter voltado a ligar ao aparelho: usa sempre a ligação de agora.
        val session = runCatching {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
        }.getOrNull()?.takeIf { it.isConnected } ?: first.takeIf { it.isConnected } ?: return@LaunchedEffect
        val name = fileName ?: files.getFile(fileId)?.name ?: return@LaunchedEffect
        val fileMime = if (fileName != null) "" else files.getFile(fileId)?.mimeType.orEmpty()
        CastLog.i(context, "sessão com ${session.castDevice?.friendlyName}; a preparar $name")
        val url = server.urlFor(fileId, name) ?: run {
            CastLog.i(context, res.getString(R.string.video_cast_no_network), toast = true)
            return@LaunchedEffect
        }
        // Reabrir o leitor de um vídeo que já está na TV (pela barra «A transmitir para…»):
        // fica como comando, sem voltar a carregar nem recomeçar.
        val already = session.remoteMediaClient
        if (reloadAt == null && already != null && showingOnTv(server, already, fileId)) { attach(already); return@LaunchedEffect }
        val mkv = isMkv(name)
        val convert = needsVlc
        val here = position?.invoke() ?: localPlayer?.currentPosition ?: 0L
        // The connection was lost and the phone's player is new: go on from where the TV was.
        val before = CastVideo.lastMs.takeIf { CastVideo.videoId == fileId && here < 5_000 && it > here }
        val at = reloadAt ?: tvAt ?: before ?: here
        var plan = CastPlan.DIRECT
        var audio = 0
        var audioId = 0
        var shownInside: CastSubtitle? = null
        if (localPlayer != null) {
            val tracks = knowTracks()
            if (tracks != null) {
                val source = tracks.castSource(state.audio)
                audio = source.audio
                audioId = source.audioId
                tracks.insideSubtitles(trackWord).let { (all, shown) -> state.insideSubs = all; shownInside = shown }
                state.audio = audio
                state.h264 = source.h264
                plan = source.plan(name, session.castDevice?.modelName.orEmpty())
                if (plan == CastPlan.DIRECT && forceSound && source.h264 && source.audioMime != null) plan = CastPlan.SOUND
                CastLog.i(context, "$source, ${session.castDevice?.modelName.orEmpty()}: $plan")
            }
        }
        val total = state.totalMs
        // Before the TV asks for the film: the phone must not hold, nor go on reading, its own copy.
        localPlayer?.rest()
        val firstStart = if (plan == CastPlan.SOUND) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { server.convertedStartUs(fileId, audio, audioId, at) } else null
        if (plan == CastPlan.VLC || (plan == CastPlan.SOUND && firstStart == null)) {
            if (convert != null) {
                reloadAt = null
                state.toVlc = true
                convert(session.castDevice?.friendlyName.orEmpty(), at, audio)
                return@LaunchedEffect
            }
            plan = CastPlan.DIRECT
        }
        state.convertingSound = plan == CastPlan.SOUND
        server.announceAsMp4(fileId, mkv)
        state.fileSubs = findFileSubs()
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, title) }
        val mime = if (mkv) "video/mp4" else fileMime.takeIf { it.startsWith("video/") } ?: CastMime.of(name)
        fun loadRequest(address: String, type: String, texts: List<MediaTrack>, fromMs: Long, shown: LongArray, lengthMs: Long, play: Boolean = true): MediaLoadRequestData {
            val info = MediaInfo.Builder(address)
                .setContentUrl(address)
                .setContentType(type)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setMetadata(meta)
                .setMediaTracks(texts)
                .setTextTrackStyle(VideoSubtitleChoices.style.value.toCast())
                .apply { if (lengthMs > 0) setStreamDuration(lengthMs) }
                .build()
            return MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(play)
                .setCurrentTime(fromMs)
                .apply { if (shown.isNotEmpty()) setActiveTrackIds(shown) }
                .build()
        }
        fun convertedFilm(startUs: Long) = server.convertedUrlFor(fileId, audio, audioId, startUs, total)?.let {
            com.drdisagree.teledrive.core.cast.ConvertedFilm(fileId, audio, startUs, total, it)
        }
        val film = firstStart?.takeIf { plan == CastPlan.SOUND }?.let(::convertedFilm)
        // The same video again from another point: a jump in a converted film, or another subtitle on a
        // TV that only takes them with the video. It does not need this screen.
        var again: (suspend (Long) -> Boolean)? = null
        again = { ms ->
            val next = if (film == null) null else {
                val startUs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { server.convertedStartUs(fileId, audio, audioId, ms) }
                startUs?.let(::convertedFilm)
            }
            if (film != null && next == null) false else {
                val (texts, shown) = CastVideo.tracks(next?.offsetMs ?: 0L)
                val remote = currentCast()?.remoteMediaClient
                if (remote == null || CastVideo.videoId != fileId) false else {
                    CastLog.i(context, "volta a carregar aos ${ms / 1000} s (legenda: ${shown.isNotEmpty()})")
                    val play = remote.playerState != MediaStatus.PLAYER_STATE_PAUSED
                    if (next != null) {
                        CastFilm.started(next, ms, again!!)
                        remote.load(loadRequest(next.url, "video/mp4", texts, 0L, shown, (total - next.offsetMs).takeIf { total > 0 } ?: 0L, play))
                    } else remote.load(loadRequest(url, mime, texts, ms, shown, total, play))
                    true
                }
            }
        }
        val reopening = CastVideo.videoId == fileId
        CastVideo.begin(
            context, server, fileId, session.castDevice?.friendlyName.orEmpty(), session.castDevice?.modelName.orEmpty(),
            VideoSubtitleChoices.delayMs(fileId), VideoSubtitleChoices.style.value.line, { currentCast()?.remoteMediaClient }, checkNotNull(again),
        )
        CastVideo.totalMs = total
        CastVideo.lastMs = at
        // The first time, the subtitle the phone is showing; after that, whatever was chosen.
        if (!reopening) CastVideo.select(shownInside ?: state.fileSubs.firstOrNull())
        val (tracks, firstText) = CastVideo.tracks(film?.offsetMs ?: 0L)
        val request = if (film != null) loadRequest(film.url, "video/mp4", tracks, 0L, firstText, (total - film.offsetMs).takeIf { total > 0 } ?: 0L)
            else loadRequest(url, mime, tracks, at, firstText, total)
        if (film != null) CastFilm.started(film, at, checkNotNull(again)) else CastFilm.clear()
        val client = session.remoteMediaClient ?: run {
            CastLog.i(context, res.getString(R.string.video_cast_failed, "sem cliente de media"), toast = true)
            return@LaunchedEffect
        }
        val sentAt = System.currentTimeMillis()
        state.startMs = at
        state.fellBack = false
        state.accepted = false
        com.drdisagree.teledrive.core.music.CastRemote.stopping = false
        CastLog.i(context, "load: ${request.mediaInfo?.contentId} (${request.mediaInfo?.contentType}, ${tracks.size} faixas de texto, legenda: ${CastVideo.subtitle?.label ?: "nenhuma"})")
        // Nunca deixar a app cair por causa do Cast (ex.: mensagem acima de 512 KB).
        val pending = try { client.load(request) } catch (e: Exception) {
            CastLog.i(context, res.getString(R.string.video_cast_failed, e.message.orEmpty()), toast = true)
            return@LaunchedEffect
        }
        pending.setResultCallback { r ->
            val st = r.status
            CastLog.i(context, "load terminou: ${st.statusCode} ${st.statusMessage.orEmpty()}")
            val replaced = st.statusCode == com.google.android.gms.cast.CastStatusCodes.REPLACED || st.statusCode == com.google.android.gms.cast.CastStatusCodes.CANCELED
            if (!st.isSuccess && !replaced && convert != null) fallBack()
            else if (st.isSuccess) state.accepted = true
            else if (!st.isSuccess) {
                CastLog.i(context, res.getString(R.string.video_cast_failed, "${st.statusCode} ${st.statusMessage.orEmpty()}".trim()), toast = true)
            }
        }
        val reloading = reloadAt != null
        reloadAt = null
        if (!reloading) pause?.invoke()
        state.loaded = true
        com.drdisagree.teledrive.core.music.CastKeepAliveService.start(context, session.castDevice?.friendlyName, google = true)
        com.drdisagree.teledrive.core.permissions.askBatteryOnceForCasting(context)
        // A TV não pediu nada ao telemóvel: rede local bloqueada (permissão ou router).
        delay(15_000)
        if (state.session === session && server.lastRequestAtMs < sentAt) {
            val hint = if (hasLocalNetworkAccess(context)) R.string.video_cast_unreachable else R.string.video_cast_need_permission
            CastLog.i(context, res.getString(hint), toast = true)
        }
    }

    // Aspeto das legendas mudado no menu: muda também na TV.
    val subStyle by VideoSubtitleChoices.style.collectAsState()
    LaunchedEffect(subStyle, state.casting) {
        if (!state.casting) return@LaunchedEffect
        CastVideo.look(VideoSubtitleChoices.delayMs(fileId), subStyle.line)
    }
    // The height is part of the text; the size and the colours are a setting of the TV.
    LaunchedEffect(subStyle.copy(line = 0), state.casting) {
        if (state.casting) state.client?.setTextTrackStyle(subStyle.toCast())
    }

    // Why the TV gave up, for the casting log.
    DisposableEffect(state.session) {
        val client = state.client
        val watch = object : RemoteMediaClient.Callback() {
            private var last = ""
            override fun onStatusUpdated() {
                val c = client ?: return
                val now = "TV: estado ${c.playerState}, motivo ${c.idleReason}"
                if (now != last) { last = now; CastLog.i(context, now) }
            }
            override fun onMediaError(error: com.google.android.gms.cast.MediaError) {
                CastLog.i(context, "TV: erro ${error.type.orEmpty()} ${error.detailedErrorCode ?: ""} ${error.reason.orEmpty()}")
            }
        }
        client?.registerCallback(watch)
        onDispose { client?.unregisterCallback(watch) }
    }

    // Posição e estado vindos da TV.
    LaunchedEffect(state.casting) {
        var everPlayed = false
        val stall = com.drdisagree.teledrive.core.video.StallDetector()
        var prefetchJob: kotlinx.coroutines.Job? = null
        val guard = state.guard
        while (state.casting) {
            state.client?.let { c ->
                // Closing, the TV already answers 0: the last known point is the one that counts.
                if (CastVideo.changing && c.playerState != MediaStatus.PLAYER_STATE_PLAYING) {
                    // Loading again at the same point, for a subtitle: the TV says 0 meanwhile.
                    state.positionMs = CastVideo.lastMs
                } else if (c.hasMediaSession() && c.playerState != MediaStatus.PLAYER_STATE_IDLE) {
                    state.positionMs = CastFilm.positionMs(c) ?: c.approximateStreamPosition
                    state.durationMs = (CastFilm.film?.takeIf { it.fileId == fileId && it.totalMs > 0 }?.totalMs ?: c.streamDuration).coerceAtLeast(0)
                } else CastFilm.target?.let { state.positionMs = it }
                if (state.accepted && !everPlayed && c.playerState == MediaStatus.PLAYER_STATE_IDLE && c.idleReason == MediaStatus.IDLE_REASON_ERROR) fallBack()
                state.playing = c.playerState == MediaStatus.PLAYER_STATE_PLAYING ||
                    c.playerState == MediaStatus.PLAYER_STATE_BUFFERING
                state.buffering = c.playerState == MediaStatus.PLAYER_STATE_BUFFERING
                // Pausa automática antes de engasgar (como no PC): a TV ficou sem vídeo
                // guardado durante 2 s seguidos depois de já ter tocado.
                val now = System.currentTimeMillis()
                if (c.playerState == MediaStatus.PLAYER_STATE_PLAYING) everPlayed = true
                val stalled = stall.update(now, state.positionMs,
                    waiting = c.playerState == MediaStatus.PLAYER_STATE_BUFFERING && CastFilm.target == null && !CastVideo.changing, playing = everPlayed)
                if (!guard.loading && stalled && !guard.coolingDown && !fileId.contains('~')) {
                    c.pause()
                    guard.loading = true
                    guard.percent = 0
                    val at = state.positionMs
                    val total = state.durationMs
                    prefetchJob = launch {
                        val ok = com.drdisagree.teledrive.core.video.prefetchAhead(guard, server, fileId, at, total)
                        if (ok && guard.loading) { guard.loading = false; c.play() }
                    }
                    guard.resumeNow = { prefetchJob?.cancel(); c.play() }
                }
            }
            delay(500)
        }
        prefetchJob?.cancel()
        guard.loading = false
    }
    return state
}

/** As legendas que uma TV DLNA pode mostrar (id, nome): as juntas à mão primeiro, depois as da pasta. */
private suspend fun tvSubtitles(fileId: String, given: List<Pair<String, String>>?, sidecars: SidecarSubtitles): List<Pair<String, String>> {
    val chosen = VideoSubtitleChoices.added(fileId).map { Triple(it.fileId, it.name, it.label) }
    val rest = given?.map { (id, n) -> Triple(id, n, n) } ?: sidecars.find(fileId).map { Triple(it.fileId, it.name, it.label) }
    return (chosen + rest).filter { it.second.endsWith(".srt", true) || it.second.endsWith(".vtt", true) }
        .distinctBy { it.first }.map { it.first to it.third }
}

/** Ecrã do vídeo enquanto está na TV: o telemóvel serve de comando. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoCastOverlay(
    state: VideoCastState,
    modifier: Modifier = Modifier,
    fileId: String? = null,
    /** Faixas de áudio do ficheiro; com mais de uma, aparece «Faixa de áudio». */
    audioTracks: List<String> = emptyList(),
    currentAudio: Int = 0,
    onAudio: ((Int) -> Unit)? = null,
    /** Vídeos da pasta: Anterior/Seguinte na barra. */
    playlist: VideoPlaylist? = null,
    /** Encolhido na janela do canto: só o ícone e a barra de progresso fina. */
    docked: Boolean = false,
    /** For the sleep timer. */
    session: PlayerSession? = null,
) {
    val context = LocalContext.current
    val res = com.drdisagree.teledrive.presentation.music.musicResources()
    var scrub by remember { mutableStateOf<Float?>(null) }
    var showSubs by remember { mutableStateOf(false) }
    var showAudio by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    DisposableEffect(locked, docked) {
        CastScreen.locked = locked && !docked
        onDispose { CastScreen.locked = false }
    }
    // Pedido do Bruno: a transmitir fica o leitor do Teldra (sem ecrã por cima): no lugar
    // da imagem o ícone e «A transmitir para…», em baixo os botões do leitor a comandar a
    // TV (o Stop vermelho pára a transmissão) e as legendas no botão de cima.
    if (docked) {
        Box(modifier.fillMaxSize().background(TeldraColors.bg), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Cast, contentDescription = null, tint = TeldraColors.accent, modifier = Modifier.size(36.dp))
            ThinVideoProgress(position = { state.positionMs }, duration = { state.durationMs }, withNavigationPadding = false)
        }
        return
    }
    Box(modifier.fillMaxSize().background(TeldraColors.stage)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
        ) {
            Icon(Icons.Filled.Cast, contentDescription = null, tint = TeldraColors.accent, modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(14.dp))
            Text(
                musicString(R.string.video_casting_to, state.deviceName),
                color = TeldraColors.text, textAlign = TextAlign.Center,
            )
            if (state.convertingSound && state.tv == null) {
                Spacer(Modifier.height(6.dp))
                Text(musicString(R.string.video_cast_sound), color = TeldraColors.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            if (state.checkTv) {
                Spacer(Modifier.height(10.dp))
                Text(musicString(R.string.cast_dlna_check), color = TeldraColors.accentText, textAlign = TextAlign.Center)
            }
        }
        if (locked) {
            // Swallows every touch, so nothing changes on the TV until it is unlocked.
            Box(
                Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                }
            )
            Box(Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) {
                CastTopButton(Icons.Filled.LockOpen, org.jetbrains.compose.resources.stringResource(Res.string.player_unlock_controls)) { locked = false }
            }
            return@Box
        }
        // Below the title bar, like the buttons of the normal player: under it they could not be seen.
        FlowRow(
            // Close together: with the sound track button there are seven, and they fit in one row.
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .padding(top = TOP_BAR_HEIGHT, start = 12.dp, end = 12.dp).fillMaxWidth(),
        ) {
            CastTopButton(Icons.AutoMirrored.Filled.VolumeDown, musicString(R.string.cast_dlna_volume_down)) { state.changeVolume(false) }
            CastTopButton(Icons.AutoMirrored.Filled.VolumeUp, musicString(R.string.cast_dlna_volume_up)) { state.changeVolume(true) }
            if (session != null) {
                CastTopButton(Icons.Filled.Bedtime, musicString(R.string.music_sleep_timer), active = session.sleep != SleepTimer.Off) { showSleep = true }
            }
            CastTopButton(Icons.Filled.Lock, musicString(R.string.video_vlc_lock)) { locked = true }
            if (audioTracks.size > 1 && onAudio != null) {
                CastTopButton(Icons.Filled.Audiotrack, musicString(R.string.video_audio_track)) { showAudio = true }
            }
            if (fileId != null) {
                CastTopButton(Icons.Filled.Subtitles, musicString(R.string.video_subs_title)) { showSubs = true }
            }
            TeldraCastButton(videoOnly = true, dlna = true)
        }
        TeldraVideoBar(
            onTogglePlay = { state.togglePlay() },
            onSeekBy = { delta ->
                val to = (state.positionMs + delta).coerceIn(0L, state.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                state.seekTo(to)
            },
            // Stopping is in the cast button («Parar a transmissão»).
            onStop = null,
            playing = state.playing && !state.buffering,
            ended = false,
            waiting = state.buffering || !state.loaded,
            position = scrub?.let { (it * state.durationMs).toLong() } ?: state.positionMs,
            duration = state.durationMs,
            onScrub = { scrub = it },
            onScrubEnd = {
                scrub?.let { f ->
                    state.seekTo((f * state.durationMs).toLong())
                }
                scrub = null
            },
            playlist = playlist,
            onInteraction = {},
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showSleep && session != null) SleepTimerSheet(session, endOfVideo = false) { showSleep = false }

    if (showAudio && onAudio != null) {
        AudioTrackSheet(audioTracks, currentAudio, hint = if (state.h264) null else musicString(R.string.video_audio_via_vlc), onPick = { i ->
            showAudio = false
            if (i != currentAudio) onAudio(i)
        }, onDismiss = { showAudio = false })
    }

    if (showSubs && fileId != null) {
        val sidecarRepo = org.koin.compose.koinInject<SidecarSubtitles>()
        val folderSubs by androidx.compose.runtime.produceState(emptyList<com.drdisagree.teledrive.core.video.SidecarSubtitle>(), fileId) {
            value = sidecarRepo.inFolder(fileId)
        }
        val versions by VideoSubtitleChoices.versions.collectAsState()
        val delayNow = versions.let { VideoSubtitleChoices.delayMs(fileId) }
        val chosen = CastVideo.subtitle
        val option = { sub: CastSubtitle -> SubtitleTrackOption(sub.label, sub == chosen, external = sub.fileId != null) {
            if (sub.fileId == null) CastLog.i(context, res.getString(R.string.video_cast_inside_wait), toast = true)
            CastVideo.choose(sub); showSubs = false
        } }
        SubtitleSheet(
            tracks = if (state.tv != null) state.tvSubs.map { (id, label) ->
                SubtitleTrackOption(label, id == state.tvSub, external = true) { state.pickTvSub(id); showSubs = false }
            } else state.insideSubs.map(option) + state.fileSubs.map(option),
            offSelected = if (state.tv != null) state.tvSub == null else chosen == null,
            onOff = { if (state.tv != null) state.pickTvSub(null) else CastVideo.choose(null); showSubs = false },
            inFolder = folderSubs,
            onAdd = { sub -> VideoSubtitleChoices.add(fileId, sub); showSubs = false },
            onPickFromPhone = { uri -> VideoSubtitleChoices.addLocal(context, fileId, uri); showSubs = false },
            delayMs = delayNow,
            onDelay = { ms -> VideoSubtitleChoices.setDelay(fileId, ms) },
            onDismiss = { showSubs = false },
        )
    }
    // «A carregar… X%» com «Continuar já» (a TV está em pausa enquanto o telemóvel lê à frente).
    StreamGuardOverlay(state.guard, modifier.fillMaxSize())
}

private fun formatClock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private const val MAX_CAST_SUBS = 8
/** O aspeto das legendas para o recetor do Chromecast (o mesmo cálculo do PC). */
internal fun com.drdisagree.teledrive.core.video.SubtitleStyle.toCast(): com.google.android.gms.cast.TextTrackStyle =
    com.google.android.gms.cast.TextTrackStyle().apply {
        fontScale = (scale * com.drdisagree.teledrive.core.video.SubtitleStyle.TV_FACTOR).coerceIn(0.4f, 2f)
        foregroundColor = foreground
        backgroundColor = backgroundArgb
        edgeType = if (outline) com.google.android.gms.cast.TextTrackStyle.EDGE_TYPE_OUTLINE else com.google.android.gms.cast.TextTrackStyle.EDGE_TYPE_NONE
        edgeColor = 0xFF000000.toInt()
        windowType = com.google.android.gms.cast.TextTrackStyle.WINDOW_TYPE_NONE
    }

/** Botão redondo da fila de cima (como os do leitor do Teldra). */
@Composable
private fun CastTopButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (active) TeldraColors.accentSoft else TeldraColors.bg2.copy(alpha = 0.85f),
            contentColor = if (active) TeldraColors.accentText else TeldraColors.text,
        ),
        modifier = Modifier.size(44.dp).border(1.dp, TeldraColors.border, androidx.compose.foundation.shape.CircleShape),
    ) { Icon(icon, contentDescription = label) }
}

/** O vídeo à vista está a transmitir: o ecrã não esconde os botões do Android (pedido do Bruno). */
object CastScreen {
    var videoCasting by mutableStateOf(false)
    /** The cast screen is locked: the title bar goes away too. */
    var locked by mutableStateOf(false)
    /** Going from one device to another: the video must not come back to the phone in between. */
    @Volatile var changing = false
}
