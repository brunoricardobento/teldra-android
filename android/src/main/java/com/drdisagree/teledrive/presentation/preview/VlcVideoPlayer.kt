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
) {
    val context = LocalContext.current
    val server = koinInject<CastStreamServer>()
    val files = koinInject<FileRepository>()
    val sidecars = koinInject<SidecarSubtitles>()

    val libVlc = remember { LibVLC(context.applicationContext, arrayListOf("--no-drop-late-frames", "--no-skip-frames", "--sub-autodetect-file")) }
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

    LaunchedEffect(fileId) {
        val name = fileName ?: files.getFile(fileId)?.name ?: return@LaunchedEffect
        val media = Media(libVlc, Uri.parse(server.localUrlFor(fileId, name)))
        media.setHWDecoderEnabled(true, false)
        val subs = subtitles ?: sidecars.find(fileId).map { it.fileId to it.name }
        subs.forEachIndexed { i, (id, subName) ->
            media.addSlave(IMedia.Slave(IMedia.Slave.Type.Subtitle, if (i == 0) 4 else 3, server.localUrlFor(id, subName)))
        }
        player.setMedia(media)
        media.release()
        if (isActivePage) player.play()
    }

    LaunchedEffect(isActivePage) { if (!isActivePage) player.pause() }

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
    if (castEnabled && isActivePage) VideoCastScreenEffect()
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
    }
}

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
