package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.dlna.DlnaCast
import com.drdisagree.teledrive.core.dlna.DlnaNow
import com.drdisagree.teledrive.core.dlna.DlnaState
import com.drdisagree.teledrive.core.music.MusicStore
import com.drdisagree.teledrive.presentation.music.TeldraButton
import com.drdisagree.teledrive.presentation.music.TeldraButtonKind
import com.drdisagree.teledrive.presentation.music.TeldraColors
import com.drdisagree.teledrive.presentation.music.musicString
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

private class CastNow(val device: String, val title: String, val playing: Boolean, val music: Boolean, val photo: Boolean = false)

/**
 * Fechar o leitor de vídeo ou de fotos não para a TV: enquanto o Chromecast estiver
 * a mostrar um vídeo ou uma foto do Teldra, fica esta barra em baixo com
 * «A transmitir para …», Pausa e Stop (o Stop é que para a TV).
 */
@Composable
fun CastMiniBar(withNavigationPadding: Boolean, musicShown: Boolean = false, onOpenMusic: () -> Unit = {}) {
    val context = LocalContext.current
    val store = koinInject<MusicStore>()
    val screens by store.videoCastScreens.collectAsStateWithLifecycle()
    val onTv by DlnaCast.now.collectAsStateWithLifecycle()
    val tv = onTv
    if (tv != null) {
        if (screens == 0 || VideoDock.leavingId != null) DlnaMiniBar(tv, withNavigationPadding)
        return
    }
    val castContext = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() } ?: return
    var now by remember { mutableStateOf<CastNow?>(null) }
    // Bateria (13/12): só se pergunta à TV o que está a mostrar com uma ligação aberta.
    var connected by remember { mutableStateOf(castContext.sessionManager.currentCastSession?.isConnected == true) }
    androidx.compose.runtime.DisposableEffect(castContext) {
        val listener = object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
            override fun onSessionStarted(s: com.google.android.gms.cast.framework.CastSession, id: String) { connected = true }
            override fun onSessionResumed(s: com.google.android.gms.cast.framework.CastSession, was: Boolean) { connected = true }
            override fun onSessionEnded(s: com.google.android.gms.cast.framework.CastSession, error: Int) { connected = false; now = null }
            override fun onSessionSuspended(s: com.google.android.gms.cast.framework.CastSession, reason: Int) {}
            override fun onSessionStarting(s: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionStartFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) {}
            override fun onSessionEnding(s: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionResuming(s: com.google.android.gms.cast.framework.CastSession, id: String) {}
            override fun onSessionResumeFailed(s: com.google.android.gms.cast.framework.CastSession, error: Int) {}
        }
        castContext.sessionManager.addSessionManagerListener(listener, com.google.android.gms.cast.framework.CastSession::class.java)
        onDispose { castContext.sessionManager.removeSessionManagerListener(listener, com.google.android.gms.cast.framework.CastSession::class.java) }
    }
    LaunchedEffect(castContext, connected) {
        if (!connected) { now = null; return@LaunchedEffect }
        while (true) {
            val session = castContext.sessionManager.currentCastSession?.takeIf { it.isConnected }
            val client = session?.remoteMediaClient
            val info = client?.mediaInfo
            val type = info?.metadata?.mediaType
            // Também a música: se o minileitor da música não estiver à vista, a barra fica
            // com Pausa e Stop, e tocar nela reabre o leitor.
            now = if (client != null && client.hasMediaSession() && type != null &&
                client.playerState != MediaStatus.PLAYER_STATE_IDLE
            ) {
                CastNow(
                    session.castDevice?.friendlyName.orEmpty(),
                    info.metadata?.getString(MediaMetadata.KEY_TITLE).orEmpty(),
                    client.playerState == MediaStatus.PLAYER_STATE_PLAYING || client.playerState == MediaStatus.PLAYER_STATE_BUFFERING,
                    music = type != MediaMetadata.MEDIA_TYPE_MOVIE && type != MediaMetadata.MEDIA_TYPE_PHOTO,
                    photo = type == MediaMetadata.MEDIA_TYPE_PHOTO,
                )
            } else null
            delay(1000)
        }
    }
    val cast = now ?: return
    if (!cast.music && screens > 0 && VideoDock.leavingId == null) return   // o ecrã do vídeo está aberto: já tem os comandos
    if (cast.music && musicShown) return     // o minileitor da música já tem os comandos
    CastBar.Showing()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(TeldraColors.bg2)
            .then(when {
                cast.music -> Modifier.clickable { onOpenMusic() }
                VideoDock.leavingId != null -> Modifier.clickable { VideoDock.expand() }
                // Vídeo na TV: tocar reabre o leitor dele (pedido do Bruno).
                !cast.photo && !VideoDock.lastCastPhoto && VideoDock.lastCast != null -> Modifier.clickable { VideoDock.reopenCast() }
                // Foto na TV: tocar reabre o visor nessa foto, para continuar a trocar (pedido do Bruno).
                cast.photo && VideoDock.lastCastPhoto && VideoDock.lastCast != null -> Modifier.clickable { VideoDock.reopenCast() }
                else -> Modifier
            })
            .then(if (withNavigationPadding) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(Icons.Filled.Cast, contentDescription = null, tint = TeldraColors.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(cast.title, color = TeldraColors.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(musicString(R.string.video_casting_to, cast.device), color = TeldraColors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val client = castContext.sessionManager.currentCastSession?.remoteMediaClient
        // Fotos: sem Tocar/Pausa (não fazem sentido), só parar a transmissão.
        if (!cast.photo) {
            TeldraButton(onClick = { client?.togglePlayback() }, kind = TeldraButtonKind.PLAY) {
                Icon(if (cast.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = musicString(if (cast.playing) R.string.music_pause else R.string.music_play), modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(6.dp))
        }
        TeldraButton(onClick = { com.drdisagree.teledrive.core.music.CastRemote.endSession(); now = null }, kind = TeldraButtonKind.STOP) {
            Icon(Icons.Filled.Stop, contentDescription = musicString(R.string.video_stop_casting), modifier = Modifier.size(20.dp))
        }
    }
}

/** O mesmo para um vídeo numa TV DLNA. Enquanto ela não arranca, a barra diz para a autorizar no ecrã dela. */
@Composable
private fun DlnaMiniBar(tv: DlnaNow, withNavigationPadding: Boolean) {
    val context = LocalContext.current
    val status by tv.player.status.collectAsStateWithLifecycle()
    CastBar.Showing()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(TeldraColors.bg2)
            .then(when {
                VideoDock.leavingId != null -> Modifier.clickable { VideoDock.expand() }
                !VideoDock.lastCastPhoto && VideoDock.lastCast != null -> Modifier.clickable { VideoDock.reopenCast() }
                else -> Modifier
            })
            .then(if (withNavigationPadding) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(Icons.Filled.Cast, contentDescription = null, tint = TeldraColors.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tv.title, color = TeldraColors.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (status.checkTv) musicString(R.string.cast_dlna_check) else musicString(R.string.video_casting_to, tv.device.name),
                color = TeldraColors.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        val playing = status.state == DlnaState.PLAYING
        TeldraButton(onClick = { tv.player.togglePlay() }, kind = TeldraButtonKind.PLAY) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = musicString(if (playing) R.string.music_pause else R.string.music_play), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(6.dp))
        TeldraButton(onClick = { DlnaCast.stop(context) }, kind = TeldraButtonKind.STOP) {
            Icon(Icons.Filled.Stop, contentDescription = musicString(R.string.video_stop_casting), modifier = Modifier.size(20.dp))
        }
    }
}

/** The bar is on the screen: it already leaves room for Android's buttons, and the app above it must not. */
object CastBar {
    private var count by mutableIntStateOf(0)
    val shown: Boolean get() = count > 0

    @Composable
    internal fun Showing() = DisposableEffect(Unit) { count++; onDispose { count-- } }
}
