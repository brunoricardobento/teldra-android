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
}

/**
 * Liga o vídeo aberto ao Chromecast: quando se escolhe um aparelho no botão de
 * transmitir, o vídeo (e as legendas que estão ao lado dele, convertidas para
 * WebVTT) passa para a TV na posição em que estava, e o telemóvel fica como
 * comando. Ao desligar, o vídeo continua no telemóvel onde a TV ia.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun rememberVideoCast(fileId: String, title: String, player: Player?, isActivePage: Boolean): VideoCastState {
    val context = LocalContext.current
    val state = remember(fileId) { VideoCastState() }
    val server = koinInject<CastStreamServer>()
    val files = koinInject<FileRepository>()
    val sidecars = koinInject<SidecarSubtitles>()
    val active by rememberUpdatedState(isActivePage)
    val localPlayer by rememberUpdatedState(player)
    val cast = remember { runCatching { Cast.getSingletonInstance(context) }.getOrNull() }

    DisposableEffect(cast, fileId) {
        if (cast == null) return@DisposableEffect onDispose { }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, sessionId: String) { if (active) state.session = session }
            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) { if (active) state.session = session }
            override fun onSessionEnded(session: CastSession, error: Int) = stopped()
            override fun onSessionSuspended(session: CastSession, reason: Int) = stopped()
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) {}
            override fun onSessionEnding(session: CastSession) {}
            override fun onSessionResuming(session: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) {}

            fun stopped() {
                if (state.loaded) localPlayer?.let { p -> p.seekTo(state.positionMs); p.play() }
                state.session = null
                state.loaded = false
            }
        }
        cast.addSessionManagerListener(listener)
        onDispose { cast.removeSessionManagerListener(listener) }
    }

    // Aparelho escolhido: carrega o vídeo nele.
    LaunchedEffect(state.session, isActivePage) {
        val session = state.session ?: return@LaunchedEffect
        if (!isActivePage || state.loaded) return@LaunchedEffect
        // Dá tempo ao leitor de música de largar o aparelho, se lá estava.
        delay(1200)
        val file = files.getFile(fileId) ?: return@LaunchedEffect
        val url = server.urlFor(fileId, file.name) ?: return@LaunchedEffect
        val subs = sidecars.find(fileId).filter { it.name.endsWith(".srt", true) || it.name.endsWith(".vtt", true) }
        val tracks = subs.mapIndexedNotNull { i, s ->
            val vtt = server.subtitleUrlFor(s.fileId) ?: return@mapIndexedNotNull null
            MediaTrack.Builder(i + 1L, MediaTrack.TYPE_TEXT)
                .setName(s.label)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(vtt)
                .setContentType("text/vtt")
                .setLanguage(s.language ?: "und")
                .build()
        }
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, title) }
        val mime = file.mimeType.takeIf { it.startsWith("video/") } ?: CastMime.of(file.name)
        val info = MediaInfo.Builder(url)
            .setContentUrl(url)
            .setContentType(mime)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setMetadata(meta)
            .setMediaTracks(tracks)
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(localPlayer?.currentPosition ?: 0L)
            .apply { if (tracks.isNotEmpty()) setActiveTrackIds(longArrayOf(1L)) }
            .build()
        session.remoteMediaClient?.load(request)
        localPlayer?.pause()
        state.loaded = true
    }

    // Posição e estado vindos da TV.
    LaunchedEffect(state.casting) {
        while (state.casting) {
            state.client?.let { c ->
                state.positionMs = c.approximateStreamPosition
                state.durationMs = c.streamDuration.coerceAtLeast(0)
                state.playing = c.playerState == MediaStatus.PLAYER_STATE_PLAYING ||
                    c.playerState == MediaStatus.PLAYER_STATE_BUFFERING
            }
            delay(500)
        }
    }
    return state
}

/** Ecrã do vídeo enquanto está na TV: o telemóvel serve de comando. */
@Composable
fun VideoCastOverlay(state: VideoCastState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var scrub by remember { mutableStateOf<Float?>(null) }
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
            OutlinedButton(onClick = {
                runCatching { Cast.getSingletonInstance(context).endCurrentSession(true) }
            }) { Text(musicString(R.string.video_stop_casting)) }
        }
    }
}

private fun formatClock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
