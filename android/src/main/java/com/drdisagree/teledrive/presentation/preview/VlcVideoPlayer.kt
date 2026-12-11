package com.drdisagree.teledrive.presentation.preview

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.video.SidecarSubtitles
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.music.musicString
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Leitor VLC dentro do Teldra, para os vídeos que o telemóvel não sabe abrir
 * (codecs como HEVC 10 bits, AC3/DTS no vídeo, RMVB, AVI antigos…). O VLC lê o
 * ficheiro pelo servidor local do Teldra (127.0.0.1), por isso funciona tanto
 * com cópias locais como com ficheiros no Telegram, cifrados ou em partes, e
 * junta as legendas que estão ao lado do vídeo.
 */
@Composable
fun VlcVideoPlayer(
    fileId: String,
    isActivePage: Boolean,
    modifier: Modifier = Modifier,
    /** Para ficheiros fora do disco do Telegram (Google Drive): nome e legendas (id, nome). */
    fileName: String? = null,
    subtitles: List<Pair<String, String>>? = null,
    /** Abrir logo a lista de aparelhos para transmitir (vídeos que o Chromecast não lê sozinho). */
    openCastPicker: Boolean = false,
) {
    val context = LocalContext.current
    val server = koinInject<CastStreamServer>()
    val files = koinInject<FileRepository>()
    val sidecars = koinInject<SidecarSubtitles>()

    val libVlc = remember {
        LibVLC(
            context.applicationContext,
            arrayListOf(
                "--no-drop-late-frames", "--no-skip-frames", "--sub-autodetect-file",
                // Transmitir com o VLC: converte só o que o Chromecast não lê (Xvid/DivX…), em qualidade média.
                "--sout-chromecast-conversion-quality=1",
            )
        )
    }
    val vlcCast = rememberVlcCast(libVlc, isActivePage)
    var castTarget by remember { mutableStateOf<org.videolan.libvlc.RendererItem?>(null) }
    var showPicker by remember { mutableStateOf(openCastPicker) }
    var mediaName by remember { mutableStateOf<String?>(null) }
    val player = remember { MediaPlayer(libVlc) }
    var layout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var controls by remember { mutableStateOf(true) }
    var subsOn by remember { mutableStateOf(true) }

    DisposableEffect(layout) {
        val l = layout ?: return@DisposableEffect onDispose { }
        player.attachViews(l, null, true, false)
        onDispose { player.detachViews() }
    }
    DisposableEffect(Unit) {
        onDispose {
            player.stop()
            player.release()
            libVlc.release()
        }
    }

    // Com um aparelho escolhido, o VLC vai buscar o vídeo pelo IP da rede local e manda-o para a TV.
    LaunchedEffect(fileId, castTarget) {
        val name = fileName ?: files.getFile(fileId)?.name ?: return@LaunchedEffect
        mediaName = name
        val target = castTarget
        val at = player.time.takeIf { it > 0 } ?: 0L
        if (player.isPlaying || player.media != null) player.stop()
        player.setRenderer(target)
        val url = if (target != null) server.urlFor(fileId, name) ?: server.localUrlFor(fileId, name) else server.localUrlFor(fileId, name)
        CastLog.i(context, if (target != null) "VLC a transmitir para ${target.displayName}: $url" else "VLC no telemóvel")
        val media = Media(libVlc, Uri.parse(url))
        if (at > 0) media.addOption(":start-time=${at / 1000}")
        media.setHWDecoderEnabled(true, false)
        val subs = subtitles ?: sidecars.find(fileId).map { it.fileId to it.name }
        subs.forEachIndexed { i, (id, subName) ->
            media.addSlave(IMedia.Slave(IMedia.Slave.Type.Subtitle, if (i == 0) 4 else 3, server.localUrlFor(id, subName)))
        }
        player.setMedia(media)
        media.release()
        if (isActivePage || target != null) player.play()
    }

    LaunchedEffect(isActivePage) { if (!isActivePage && castTarget == null) player.pause() }
    // A transmitir pelo VLC: serviço em primeiro plano + locks, para o Android não matar a app com o ecrã bloqueado.
    DisposableEffect(castTarget) {
        val t = castTarget
        if (t != null) com.drdisagree.teledrive.core.music.CastKeepAliveService.start(context, t.displayName ?: t.name)
        onDispose { if (t != null) com.drdisagree.teledrive.core.music.CastKeepAliveService.stop(context) }
    }
    if (isActivePage) VideoCastScreenEffect()

    LaunchedEffect(Unit) {
        while (true) {
            playing = player.isPlaying
            position = player.time.coerceAtLeast(0)
            length = player.length.coerceAtLeast(0)
            delay(400)
        }
    }
    LaunchedEffect(controls, playing) {
        if (controls && playing) { delay(3500); controls = false }
    }

    // Chromecast (só para os vídeos do Google Drive; os do Telegram já o têm no leitor normal).
    val castEnabled = fileName != null && remember {
        runCatching { androidx.media3.cast.Cast.getSingletonInstance(context).castContextLoadFailure == null }.getOrDefault(false)
    }
    val castState = if (castEnabled) rememberVideoCast(
        fileId = fileId,
        title = fileName.orEmpty().substringBeforeLast('.'),
        player = null,
        isActivePage = isActivePage,
        fileName = fileName,
        subtitles = subtitles,
        localPosition = { player.time.coerceAtLeast(0) },
        onLocalPause = { player.pause() },
        onLocalResume = { ms -> player.setTime(ms); player.play() },
    ) else null

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controls = !controls }
    ) {
        AndroidView(factory = { VLCVideoLayout(it).also { v -> layout = v } }, modifier = Modifier.fillMaxSize())

        if (controls) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp),
            ) {
                Text("VLC", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 8.dp))
                IconButton(onClick = { showPicker = true }) {
                    Icon(
                        if (castTarget != null) Icons.Filled.CastConnected else Icons.Filled.Cast,
                        contentDescription = musicString(R.string.video_vlc_cast),
                        tint = Color.White,
                    )
                }
                if (castEnabled) {
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
                        androidx.media3.cast.MediaRouteButton()
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                IconButton(onClick = { player.setTime((player.time - 10_000).coerceAtLeast(0)) }) {
                    Icon(Icons.Filled.Replay10, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                FilledIconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = musicString(if (playing) R.string.music_pause else R.string.music_play),
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = { player.setTime(player.time + 10_000) }) {
                    Icon(Icons.Filled.Forward10, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Slider(
                    value = scrub ?: position.toFloat(),
                    onValueChange = { scrub = it },
                    onValueChangeFinished = { scrub?.let { player.setTime(it.toLong()) }; scrub = null },
                    valueRange = 0f..length.coerceAtLeast(1).toFloat(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(scrub?.toLong() ?: position), color = Color.White)
                    Box(Modifier.weight(1f))
                    IconButton(onClick = {
                        subsOn = !subsOn
                        val tracks = player.spuTracks
                        if (!subsOn) player.setSpuTrack(-1)
                        else tracks?.firstOrNull { it.id >= 0 }?.let { player.setSpuTrack(it.id) }
                    }) {
                        Icon(if (subsOn) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionDisabled, contentDescription = null, tint = Color.White)
                    }
                    Text(clock(length), color = Color.White.copy(alpha = 0.7f))
                }
            }
        }
        castState?.takeIf { it.casting }?.let { VideoCastOverlay(it, Modifier.matchParentSize()) }
        castTarget?.let { t ->
            Column(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp)
                    .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(musicString(R.string.video_casting_to, t.displayName ?: t.name), color = Color.White)
                Text(musicString(R.string.video_vlc_cast_hint), color = Color.White.copy(alpha = 0.7f), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                androidx.compose.material3.TextButton(onClick = { castTarget = null }) {
                    Text(musicString(R.string.video_stop_casting))
                }
            }
        }
    }

    if (showPicker) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(musicString(R.string.video_vlc_cast)) },
            text = {
                Column {
                    Text(musicString(R.string.video_vlc_cast_hint), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
                    if (vlcCast.renderers.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(musicString(R.string.video_vlc_searching), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    vlcCast.renderers.forEach { r ->
                        androidx.compose.material3.TextButton(onClick = { castTarget = r; showPicker = false }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Cast, contentDescription = null)
                            Text(r.displayName ?: r.name, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                if (castTarget != null) androidx.compose.material3.TextButton(onClick = { castTarget = null; showPicker = false }) {
                    Text(musicString(R.string.video_stop_casting))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showPicker = false }) { Text(musicString(R.string.music_cancel)) }
            },
        )
    }
}

/** Aparelhos de transmissão encontrados pelo VLC na rede local (Chromecast, Android TV…). */
class VlcCastState {
    val renderers = androidx.compose.runtime.mutableStateListOf<org.videolan.libvlc.RendererItem>()
}

@Composable
private fun rememberVlcCast(libVlc: LibVLC, active: Boolean): VlcCastState {
    val context = LocalContext.current
    val state = remember { VlcCastState() }
    DisposableEffect(libVlc, active) {
        if (!active) return@DisposableEffect onDispose { }
        val wifi = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("teldra-vlc-cast")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val discoverers = runCatching {
            org.videolan.libvlc.RendererDiscoverer.list(libVlc).map { d ->
                org.videolan.libvlc.RendererDiscoverer(libVlc, d.name).apply {
                    setEventListener { e ->
                        when (e.type) {
                            org.videolan.libvlc.RendererDiscoverer.Event.ItemAdded ->
                                e.item?.let { item -> if (state.renderers.none { it.name == item.name }) state.renderers += item }
                            org.videolan.libvlc.RendererDiscoverer.Event.ItemDeleted ->
                                e.item?.let { item -> state.renderers.removeAll { it.name == item.name } }
                        }
                    }
                    start()
                }
            }
        }.getOrElse { CastLog.i(context, "VLC: sem procura de aparelhos (${it.message})"); emptyList() }
        onDispose {
            discoverers.forEach { runCatching { it.stop(); it.release() } }
            runCatching { lock?.release() }
        }
    }
    return state
}

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
