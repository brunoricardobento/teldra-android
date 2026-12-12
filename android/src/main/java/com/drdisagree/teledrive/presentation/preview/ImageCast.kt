package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.CastMime
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import org.koin.compose.koinInject

/**
 * Fotos na TV: com um Chromecast ligado (botão de transmitir no topo), a foto que
 * está aberta aparece na TV, e ao deslizar para a seguinte a TV acompanha.
 * As fotos vêm do telemóvel pelo servidor da rede local, como os vídeos.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ImageCastEffect(fileId: String, name: String, active: Boolean) {
    // «Reproduzir neste aparelho»: não usa a ligação que já existia (só a que se escolher aqui).
    val playHere = LocalPlayHere.current
    val dockSession = LocalDockSession.current
    val context = LocalContext.current
    val server = koinInject<CastStreamServer>()
    val music = koinInject<com.drdisagree.teledrive.core.music.MusicController>()
    val castContext = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() } ?: return
    var session by remember { mutableStateOf(if (playHere) null else castContext.sessionManager.currentCastSession?.takeIf { it.isConnected }) }
    if (active) VideoCastScreenEffect()

    DisposableEffect(castContext) {
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(s: CastSession, sessionId: String) { session = s }
            override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) { if (!playHere) session = s }
            override fun onSessionEnded(s: CastSession, error: Int) { session = null }
            override fun onSessionSuspended(s: CastSession, reason: Int) { session = null }
            override fun onSessionStarting(s: CastSession) {}
            override fun onSessionStartFailed(s: CastSession, error: Int) {}
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionResuming(s: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(s: CastSession, error: Int) {}
        }
        castContext.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
        onDispose { castContext.sessionManager.removeSessionManagerListener(listener, CastSession::class.java) }
    }

    LaunchedEffect(session, fileId, active) {
        if (!active || playHere) return@LaunchedEffect
        val s = session ?: run {
            // A TV estava com outro modo (ex.: o VLC, que deixa cair esta ligação): volta a
            // ligar ao mesmo aparelho; quando ligar, este efeito corre outra vez.
            if (com.drdisagree.teledrive.core.music.CastHandoff.tvInUse) {
                com.drdisagree.teledrive.core.music.CastHandoff.claim(context, com.drdisagree.teledrive.core.music.CastMode.PHOTO)
                if (com.drdisagree.teledrive.core.music.CastHandoff.ensureSession(context)) {
                    session = castContext.sessionManager.currentCastSession?.takeIf { it.isConnected }
                }
            }
            return@LaunchedEffect
        }
        // Um só dono da TV: o vídeo, a música ou o VLC que lá estavam param por completo.
        com.drdisagree.teledrive.core.music.CastHandoff.claim(context, com.drdisagree.teledrive.core.music.CastMode.PHOTO, s.castDevice?.friendlyName)
        music.yieldCastToScreen()
        // A troca pode ter voltado a ligar ao aparelho: usa sempre a ligação de agora.
        val live = castContext.sessionManager.currentCastSession?.takeIf { it.isConnected } ?: return@LaunchedEffect
        val url = server.urlFor(fileId, name) ?: return@LaunchedEffect
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_PHOTO).apply { putString(MediaMetadata.KEY_TITLE, name) }
        val info = MediaInfo.Builder(url)
            .setContentUrl(url)
            .setContentType(CastMime.of(name).takeIf { it.startsWith("image/") } ?: "image/jpeg")
            .setStreamType(MediaInfo.STREAM_TYPE_NONE)
            .setMetadata(meta)
            .build()
        CastLog.i(context, "foto para a TV: $name")
        try {
            live.remoteMediaClient?.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
        } catch (e: Exception) {
            CastLog.i(context, "foto não foi para a TV: ${e.message}", toast = true)
            return@LaunchedEffect
        }
        // Fechar o visor com a foto na TV: tocar na barra «A transmitir para…» volta a abri-lo nesta foto.
        if (dockSession >= 0) VideoDock.setCastingPhoto(dockSession, fileId)
    }
}
