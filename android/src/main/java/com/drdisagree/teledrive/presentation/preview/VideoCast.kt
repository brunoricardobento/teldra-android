package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.cast.Cast
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.music.CastMime
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.video.SidecarSubtitles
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
import org.koin.compose.koinInject

/** Estado da transmissão de um vídeo para a TV / Chromecast. */
@Stable
class VideoCastState {
    var session by mutableStateOf<CastSession?>(null)
    var loaded by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    val casting: Boolean get() = session != null && loaded
    val deviceName: String get() = session?.castDevice?.friendlyName.orEmpty()
    val client: RemoteMediaClient? get() = session?.remoteMediaClient
    /** A TV engasga (o Telegram não acompanha): pausa, lê ~60 s à frente e retoma. */
    val guard = com.drdisagree.teledrive.core.video.StreamGuardState()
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

    DisposableEffect(cast, fileId) {
        if (cast == null) return@DisposableEffect onDispose { }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, sessionId: String) { if (active) state.session = session }
            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) { if (active && !playHere) state.session = session }
            override fun onSessionEnded(session: CastSession, error: Int) = stopped()
            override fun onSessionSuspended(session: CastSession, reason: Int) = stopped()
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) {}
            override fun onSessionEnding(session: CastSession) {}
            override fun onSessionResuming(session: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) {}

            fun stopped() {
                com.drdisagree.teledrive.core.music.CastKeepAliveService.stop(context)
                if (state.loaded) {
                    resume?.invoke(state.positionMs) ?: localPlayer?.let { p -> p.seekTo(state.positionMs); p.play() }
                }
                state.session = null
                state.loaded = false
            }
        }
        cast.addSessionManagerListener(listener)
        // Já estava ligado a um aparelho (escolhido noutro ecrã): usa essa ligação.
        runCatching {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance()?.sessionManager?.currentCastSession
        }.getOrNull()?.takeIf { it.isConnected && active && !playHere }?.let { state.session = it }
        onDispose { cast.removeSessionManagerListener(listener) }
    }

    // Legenda juntada à mão ou atraso mudado a transmitir: volta a carregar no mesmo ponto.
    val subsVersions by VideoSubtitleChoices.versions.collectAsState()
    val subsVersion = subsVersions[fileId] ?: 0
    var loadedSubsVersion by remember(fileId) { mutableStateOf(subsVersion) }
    var reloadAt by remember(fileId) { mutableStateOf<Long?>(null) }
    var reloadTick by remember(fileId) { mutableStateOf(0) }
    LaunchedEffect(subsVersion) {
        if (subsVersion == loadedSubsVersion || !state.loaded) return@LaunchedEffect
        delay(800)
        reloadAt = state.positionMs
        state.loaded = false
        reloadTick++
    }

    // Aparelho escolhido: carrega o vídeo nele.
    LaunchedEffect(state.session, isActivePage, reloadTick) {
        val session = state.session ?: return@LaunchedEffect
        if (!isActivePage || state.loaded) return@LaunchedEffect
        loadedSubsVersion = subsVersion
        val delayMs = VideoSubtitleChoices.delayMs(fileId)
        // Dá tempo ao leitor de música de largar o aparelho, se lá estava.
        delay(1200)
        val name = fileName ?: files.getFile(fileId)?.name ?: return@LaunchedEffect
        val fileMime = if (fileName != null) "" else files.getFile(fileId)?.mimeType.orEmpty()
        CastLog.i(context, "sessão com ${session.castDevice?.friendlyName}; a preparar $name")
        val url = server.urlFor(fileId, name) ?: run {
            CastLog.i(context, res.getString(R.string.video_cast_no_network), toast = true)
            return@LaunchedEffect
        }
        // (id, nome do ficheiro, nome mostrado, língua); o recetor só mostra WebVTT (o .srt é convertido).
        val chosen = VideoSubtitleChoices.added(fileId).map { listOf(it.fileId, it.name, it.label, it.language) }
        val subs = (subtitles?.let { list -> chosen + list.map { (id, n) -> listOf(id, n, n, n.substringBeforeLast('.').substringAfterLast('.', "").takeIf { it.length in 2..3 }) } }
            ?: sidecars.find(fileId).map { listOf(it.fileId, it.name, it.label, it.language) })
            .filter { it[1]!!.endsWith(".srt", true) || it[1]!!.endsWith(".vtt", true) }
            .map { Triple(it[0]!!, it[2]!!, it[3]) }
        val tracks = subs.mapIndexedNotNull { i, (subId, label, lang) ->
            val vtt = server.subtitleUrlFor(subId, delayMs) ?: return@mapIndexedNotNull null
            MediaTrack.Builder(i + 1L, MediaTrack.TYPE_TEXT)
                .setName(label)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(vtt)
                .setContentType("text/vtt")
                .setLanguage(lang ?: "und")
                .build()
        }
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, title) }
        val mime = fileMime.takeIf { it.startsWith("video/") } ?: CastMime.of(name)
        val info = MediaInfo.Builder(url)
            .setContentUrl(url)
            .setContentType(mime)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setMetadata(meta)
            .setMediaTracks(tracks)
            .setTextTrackStyle(VideoSubtitleChoices.style.value.toCast())
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(reloadAt ?: position?.invoke() ?: localPlayer?.currentPosition ?: 0L)
            .apply { if (tracks.isNotEmpty()) setActiveTrackIds(longArrayOf(1L)) }
            .build()
        val client = session.remoteMediaClient ?: run {
            CastLog.i(context, res.getString(R.string.video_cast_failed, "sem cliente de media"), toast = true)
            return@LaunchedEffect
        }
        val sentAt = System.currentTimeMillis()
        CastLog.i(context, "load: $url (${mime}, ${tracks.size} legendas)")
        client.load(request).setResultCallback { r ->
            val st = r.status
            CastLog.i(context, "load terminou: ${st.statusCode} ${st.statusMessage.orEmpty()}")
            if (!st.isSuccess) {
                CastLog.i(context, res.getString(R.string.video_cast_failed, "${st.statusCode} ${st.statusMessage.orEmpty()}".trim()), toast = true)
            }
        }
        val reloading = reloadAt != null
        reloadAt = null
        if (!reloading) pause?.invoke() ?: localPlayer?.pause()
        state.loaded = true
        com.drdisagree.teledrive.core.music.CastKeepAliveService.start(context, session.castDevice?.friendlyName, google = true)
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
        if (state.casting) state.client?.setTextTrackStyle(subStyle.toCast())
    }

    // Posição e estado vindos da TV.
    LaunchedEffect(state.casting) {
        var everPlayed = false
        var bufferingSince = 0L
        var prefetchJob: kotlinx.coroutines.Job? = null
        val guard = state.guard
        while (state.casting) {
            state.client?.let { c ->
                state.positionMs = c.approximateStreamPosition
                state.durationMs = c.streamDuration.coerceAtLeast(0)
                state.playing = c.playerState == MediaStatus.PLAYER_STATE_PLAYING ||
                    c.playerState == MediaStatus.PLAYER_STATE_BUFFERING
                // Pausa automática antes de engasgar (como no PC): a TV ficou sem vídeo
                // guardado durante 2 s seguidos depois de já ter tocado.
                val now = System.currentTimeMillis()
                when (c.playerState) {
                    MediaStatus.PLAYER_STATE_PLAYING -> { everPlayed = true; bufferingSince = 0L }
                    MediaStatus.PLAYER_STATE_BUFFERING -> if (bufferingSince == 0L) bufferingSince = now
                    else -> bufferingSince = 0L
                }
                if (!guard.loading && everPlayed && bufferingSince > 0 && now - bufferingSince >= com.drdisagree.teledrive.core.video.STALL_MS &&
                    !guard.coolingDown && !fileId.contains('~')
                ) {
                    bufferingSince = 0L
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

/** Ecrã do vídeo enquanto está na TV: o telemóvel serve de comando. */
@Composable
fun VideoCastOverlay(
    state: VideoCastState,
    modifier: Modifier = Modifier,
    fileId: String? = null,
    /** Faixas de áudio do ficheiro; com mais de uma, aparece «Faixa de áudio». */
    audioTracks: List<String> = emptyList(),
    currentAudio: Int = 0,
    onAudio: ((Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    var scrub by remember { mutableStateOf<Float?>(null) }
    var showSubs by remember { mutableStateOf(false) }
    var showAudio by remember { mutableStateOf(false) }
    Box(modifier.fillMaxSize().background(Color(0xF00D1117)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Icon(Icons.Filled.Cast, contentDescription = null, tint = Color(0xFF3B9EFF), modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                musicString(R.string.video_casting_to, state.deviceName),
                color = Color(0xFFE6EDF6), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Slider(
                value = scrub ?: state.positionMs.toFloat(),
                onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let { v ->
                        state.client?.seek(MediaSeekOptions.Builder().setPosition(v.toLong()).build())
                        state.positionMs = v.toLong()
                    }
                    scrub = null
                },
                valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatClock(scrub?.toLong() ?: state.positionMs), color = Color(0xFF8B9BB4))
                Text(formatClock(state.durationMs), color = Color(0xFF8B9BB4))
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconButton(onClick = {
                    state.client?.seek(MediaSeekOptions.Builder().setPosition((state.positionMs - 10_000).coerceAtLeast(0)).build())
                }) { Icon(Icons.Filled.Replay10, contentDescription = null, tint = Color.White) }
                FilledIconButton(onClick = { state.client?.togglePlayback() }, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = musicString(if (state.playing) R.string.music_pause else R.string.music_play),
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = {
                    state.client?.seek(MediaSeekOptions.Builder().setPosition(state.positionMs + 10_000).build())
                }) { Icon(Icons.Filled.Forward10, contentDescription = null, tint = Color.White) }
            }
            Spacer(Modifier.height(20.dp))
            if (audioTracks.size > 1 && onAudio != null) {
                OutlinedButton(onClick = { showAudio = true }) {
                    Icon(Icons.Filled.Audiotrack, contentDescription = null)
                    Text("  " + musicString(R.string.video_audio_track))
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (fileId != null) {
                    OutlinedButton(onClick = { showSubs = true }) {
                        Icon(Icons.Filled.Subtitles, contentDescription = null)
                        Text("  " + musicString(R.string.video_subs_title))
                    }
                }
                OutlinedButton(onClick = {
                    runCatching { Cast.getSingletonInstance(context).endCurrentSession(true) }
                }) { Text(musicString(R.string.video_stop_casting)) }
            }
        }
    }

    if (showAudio && onAudio != null) {
        AudioTrackSheet(audioTracks, currentAudio, hint = musicString(R.string.video_audio_via_vlc), onPick = { i ->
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
        val client = state.client
        val textTracks = client?.mediaInfo?.mediaTracks.orEmpty().filter { it.type == MediaTrack.TYPE_TEXT }
        val active = client?.mediaStatus?.activeTrackIds?.toSet().orEmpty()
        SubtitleSheet(
            tracks = textTracks.map { t ->
                SubtitleTrackOption(t.name ?: t.language ?: "${t.id}", t.id in active) {
                    client?.setActiveMediaTracks(longArrayOf(t.id)); showSubs = false
                }
            },
            offSelected = textTracks.isNotEmpty() && textTracks.none { it.id in active },
            onOff = { client?.setActiveMediaTracks(longArrayOf()); showSubs = false },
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

/** O aspeto das legendas para o recetor do Chromecast. */
internal fun com.drdisagree.teledrive.core.video.SubtitleStyle.toCast(): com.google.android.gms.cast.TextTrackStyle =
    com.google.android.gms.cast.TextTrackStyle().apply {
        fontScale = scale * com.drdisagree.teledrive.core.video.SubtitleStyle.TV_FACTOR
        foregroundColor = foreground
        backgroundColor = com.drdisagree.teledrive.core.video.SubtitleStyle.BACKGROUNDS[background.coerceIn(0, 2)]
        edgeType = if (background == 0) com.google.android.gms.cast.TextTrackStyle.EDGE_TYPE_OUTLINE else com.google.android.gms.cast.TextTrackStyle.EDGE_TYPE_NONE
        edgeColor = 0xFF000000.toInt()
        windowType = com.google.android.gms.cast.TextTrackStyle.WINDOW_TYPE_NONE
    }
