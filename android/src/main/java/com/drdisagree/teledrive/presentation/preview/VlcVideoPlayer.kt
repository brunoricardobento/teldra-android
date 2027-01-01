package com.drdisagree.teledrive.presentation.preview

import android.net.Uri
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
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
import androidx.activity.compose.BackHandler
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
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.PipVideo
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.video.SidecarSubtitles
import com.drdisagree.teledrive.core.video.VideoQueueControls
import com.drdisagree.teledrive.core.video.VideoSessionService
import com.drdisagree.teledrive.core.video.VlcCardPlayer
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.music.musicString
import kotlinx.coroutines.delay
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.runtime.collectAsState
import com.drdisagree.teledrive.core.video.VideoSubtitleChoices
import androidx.compose.runtime.mutableIntStateOf
import com.drdisagree.teledrive.presentation.music.TeldraColors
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
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    /** Transmitir logo para este aparelho (nome), a partir de [startAtMs], com a faixa de áudio [audioIndex]. */
    castTo: String? = null,
    /** The reason for the handoff was the picture, not the sound. */
    convertsPicture: Boolean = false,
    startAtMs: Long = 0L,
    audioIndex: Int = -1,
    /** Mostra/esconde a barra de cima do ecrã (título) junto com os botões do VLC. */
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    session: PlayerSession? = null,
) {
    val context = LocalContext.current
    // Vídeo e música não tocam ao mesmo tempo: ao mostrar o vídeo, a música fica em pausa.
    val musicToPause = koinInject<com.drdisagree.teledrive.core.music.MusicController>()
    LaunchedEffect(isActivePage) { if (isActivePage) musicToPause.pause() }
    val server = koinInject<CastStreamServer>()
    val playHereVlc = LocalPlayHere.current
    val files = koinInject<FileRepository>()
    val sidecars = koinInject<SidecarSubtitles>()

    val libVlc = remember {
        // Aspeto das legendas do menu (tamanho, cor, fundo): o VLC só o lê ao abrir o vídeo.
        VideoSubtitleChoices.loadStyle(context)
        val st = VideoSubtitleChoices.style.value
        LibVLC(
            context.applicationContext,
            arrayListOf(
                "--no-drop-late-frames", "--no-skip-frames", "--sub-autodetect-file",
                "--freetype-rel-fontsize=${(16f / st.scale).toInt().coerceIn(6, 30)}",
                "--freetype-color=${st.color and 0xFFFFFF}",
                "--freetype-background-color=0",
                "--freetype-background-opacity=${(st.backgroundArgb ushr 24) and 0xFF}",
                "--freetype-outline-thickness=${if (st.outline) 4 else 0}",
                // Transmitir com o VLC: converte só o que o Chromecast não lê (Xvid/DivX…), em qualidade média.
                "--sout-chromecast-conversion-quality=1",
                // Before converting the picture VLC asks whether it may; with nobody to answer, it gives up.
                "--sout-chromecast-show-perf-warning=0",
            )
        )
    }
    val vlcCast = rememberVlcCast(libVlc, isActivePage)
    var castTarget by remember { mutableStateOf<org.videolan.libvlc.RendererItem?>(null) }
    // The device VLC takes over from the Chromecast button; once found, it is a cast like any other.
    var wanted by remember { mutableStateOf(castTo) }
    var showPicker by remember { mutableStateOf(openCastPicker) }
    var mediaName by remember { mutableStateOf<String?>(null) }
    val player = remember { MediaPlayer(libVlc) }
    var layout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var moreControls by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var vlcSpeed by remember { mutableStateOf(1f) }
    var showSpeeds by remember { mutableStateOf(false) }
    val activity = androidx.activity.compose.LocalActivity.current
    var rotation by remember(activity) { mutableStateOf(PlayerRotation.of(activity?.requestedOrientation)) }
    var unlockHint by remember { mutableStateOf(false) }
    val notifyChrome by androidx.compose.runtime.rememberUpdatedState(onControlsVisibilityChanged)
    var subsOn by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var controlsTick by remember { mutableIntStateOf(0) }
    var castMenuOpen by remember { mutableStateOf(false) }
    val playlist = LocalVideoPlaylist.current
    val playlistNow by androidx.compose.runtime.rememberUpdatedState(playlist)
    // Pausa automática antes de engasgar (como no PC e no leitor normal).
    val guard = remember(fileId) { com.drdisagree.teledrive.core.video.StreamGuardState() }
    var vlcBufferingSince by remember { mutableLongStateOf(0L) }
    var everPlayed by remember(fileId) { mutableStateOf(false) }
    val activeNow by androidx.compose.runtime.rememberUpdatedState(isActivePage)
    // No fim, passa ao vídeo seguinte da pasta (como a música), menos a transmitir.
    DisposableEffect(player) {
        player.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.EncounteredError ->
                    if (castTarget != null) CastLog.i(context, context.getString(R.string.video_cast_failed, "VLC"), toast = true)
                MediaPlayer.Event.Playing -> { if (castTarget != null && !everPlayed) CastLog.i(context, "VLC: a tocar na TV"); ended = false; everPlayed = true }
                MediaPlayer.Event.Buffering ->
                    if (e.buffering < 100f) { if (vlcBufferingSince == 0L) vlcBufferingSince = System.currentTimeMillis() }
                    else vlcBufferingSince = 0L
                MediaPlayer.Event.EndReached -> {
                    ended = true
                    if (activeNow && castTarget == null) playlistNow?.takeIf { it.hasNext }?.next?.invoke()
                }
            }
        }
        onDispose { player.setEventListener(null) }
    }

    // Android destroys the surface when the app leaves the screen and VLC lets go of it, so it is
    // attached again on every return (otherwise only the sound comes back). Not in PiP: no stop there.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val preferences by koinInject<com.drdisagree.teledrive.domain.repository.SettingsRepository>().preferences.collectAsState(null)
    DisposableEffect(layout, lifecycleOwner) {
        val l = layout ?: return@DisposableEffect onDispose { }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> { player.attachViews(l, null, true, false); VideoSessionService.wake(context) }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (castTarget == null && preferences?.backgroundPlayback != true) { guard.cancelLoading(); player.pause() }
                    player.detachViews()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); player.detachViews() }
    }
    DisposableEffect(Unit) {
        onDispose {
            player.stop()
            player.release()
            libVlc.release()
        }
    }

    // Outro modo pede a TV: o VLC deixa de transmitir.
    DisposableEffect(Unit) {
        val stop: () -> Unit = { castTarget = null }
        com.drdisagree.teledrive.core.music.CastHandoff.vlcStop = stop
        onDispose { if (com.drdisagree.teledrive.core.music.CastHandoff.vlcStop === stop) com.drdisagree.teledrive.core.music.CastHandoff.vlcStop = null }
    }
    // Com um aparelho escolhido, o VLC vai buscar o vídeo pelo IP da rede local e manda-o para a TV.
    LaunchedEffect(fileId, castTarget) {
        val name = fileName ?: files.getFile(fileId)?.name ?: return@LaunchedEffect
        mediaName = name
        val target = castTarget
        // Um só dono da TV: a foto, o vídeo ou a música que lá estavam param por completo.
        if (target != null) com.drdisagree.teledrive.core.music.CastHandoff.claim(context, com.drdisagree.teledrive.core.music.CastMode.VLC, com.drdisagree.teledrive.core.music.castFriendlyName(target.name))
        server.announceAsMp4(fileId, false)
        val at = player.time.takeIf { it > 0 } ?: startAtMs
        if (player.isPlaying || player.media != null) player.stop()
        player.setRenderer(target)
        val url = if (target != null) server.urlFor(fileId, name) ?: server.localUrlFor(fileId, name) else server.localUrlFor(fileId, name)
        CastLog.i(context, if (target != null) "VLC a transmitir para ${target.displayName}: $url" else "VLC no telemóvel")
        val media = Media(libVlc, Uri.parse(url))
        if (at > 0) media.addOption(":start-time=${at / 1000}")
        if (audioIndex >= 0) media.addOption(":audio-track=$audioIndex")
        media.setHWDecoderEnabled(true, false)
        val subs = subtitles?.let { list -> VideoSubtitleChoices.added(fileId).map { it.fileId to it.name } + list }
            ?: sidecars.find(fileId).map { it.fileId to it.name }
        subs.forEachIndexed { i, (id, subName) ->
            media.addSlave(IMedia.Slave(IMedia.Slave.Type.Subtitle, if (i == 0) 4 else 3, subtitleUrl(server, id, subName)))
        }
        player.setMedia(media)
        media.release()
        // A TV (Chromecast) já mostra este vídeo: o VLC do telemóvel não toca ao mesmo tempo.
        val onScreen = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        if (target != null || (wanted == null && onScreen && isActivePage && (playHereVlc || !tvShowingFile(server, fileId)))) player.play()
        player.setSpuDelay(VideoSubtitleChoices.delayMs(fileId) * 1000)
    }
    // Atraso das legendas (também no que vai para a TV pelo VLC).
    val subsVersions by VideoSubtitleChoices.versions.collectAsState()
    LaunchedEffect(subsVersions[fileId]) { player.setSpuDelay(VideoSubtitleChoices.delayMs(fileId) * 1000) }
    var showSubs by remember { mutableStateOf(false) }
    var showAudio by remember { mutableStateOf(false) }
    // Vindo do Chromecast para trocar a faixa de áudio: escolhe sozinho o mesmo aparelho.
    LaunchedEffect(wanted, vlcCast.renderers.size) {
        val castTo = wanted
        if (castTo == null || castTarget != null) return@LaunchedEffect
        CastLog.i(context, "VLC procura «$castTo»; encontrados: ${vlcCast.renderers.joinToString { it.name }}")
        vlcCast.renderers.firstOrNull { com.drdisagree.teledrive.core.music.isSameCastDevice(it.name, castTo) }
            ?.let { castTarget = it; wanted = null; showPicker = false; return@LaunchedEffect }
        delay(8000)
        if (castTarget == null) showPicker = true
    }
    LaunchedEffect(isActivePage) { if (!isActivePage && castTarget == null) player.pause() }

    // The same floating window as the normal player, with its own pause button.
    val pipController = koinInject<PipController>()
    val inPipMode by pipController.inPipMode.collectAsState()
    val pipOwner = remember { Any() }
    val pipDock = LocalDockSession.current
    var videoRatio by remember(fileId) { mutableStateOf<android.util.Rational?>(null) }
    val pauseHere = { if (castTarget == null) { guard.cancelLoading(); player.pause() } }
    DisposableEffect(isActivePage, castTarget, videoRatio, playing, guard.loading) {
        val ratio = videoRatio.takeIf { isActivePage && castTarget == null }
        pipController.offerVideo(
            pipOwner,
            ratio?.let {
                PipVideo(
                    it, playing = playing || guard.loading, pause = pauseHere,
                    toggle = { if (player.isPlaying || guard.loading) pauseHere() else player.play() },
                    close = { if (pipDock >= 0) VideoDock.close(pipDock) else playlistNow?.close?.invoke() },
                )
            }
        )
        onDispose { }
    }
    DisposableEffect(Unit) { onDispose { pipController.offerVideo(pipOwner, null) } }
    DisposableEffect(session, isActivePage) {
        val unregister = if (isActivePage) session?.onPauseLocal(pauseHere) else null
        onDispose { unregister?.invoke() }
    }
    // A transmitir pelo VLC: serviço em primeiro plano + locks, para o Android não matar a app com o ecrã bloqueado.
    DisposableEffect(castTarget) {
        val t = castTarget
        val remote = if (t == null) null else object : com.drdisagree.teledrive.core.music.VlcRemote {
            override fun now() = com.drdisagree.teledrive.core.music.CastNowPlaying(mediaName.orEmpty(), player.isPlaying, player.time.coerceAtLeast(0), player.length.coerceAtLeast(0))
            override fun togglePlay() { if (player.isPlaying) player.pause() else player.play() }
            override fun seekTo(ms: Long) { player.setTime(ms) }
            override fun stop() { castTarget = null; com.drdisagree.teledrive.core.music.CastHandoff.released(com.drdisagree.teledrive.core.music.CastMode.VLC) }
        }
        com.drdisagree.teledrive.core.music.CastRemote.vlc = remote
        if (t != null) com.drdisagree.teledrive.core.music.CastKeepAliveService.start(context, t.displayName ?: t.name)
        if (t != null) com.drdisagree.teledrive.core.permissions.askBatteryOnceForCasting(context)
        onDispose {
            if (com.drdisagree.teledrive.core.music.CastRemote.vlc === remote) com.drdisagree.teledrive.core.music.CastRemote.vlc = null
            if (t != null) com.drdisagree.teledrive.core.music.CastKeepAliveService.stop(context)
        }
    }
    if (isActivePage) VideoCastScreenEffect()

    LaunchedEffect(Unit) {
        val stall = com.drdisagree.teledrive.core.video.StallDetector()
        var prefetchJob: kotlinx.coroutines.Job? = null
        while (true) {
            playing = player.isPlaying
            position = player.time.coerceAtLeast(0)
            length = player.length.coerceAtLeast(0)
            if (videoRatio == null && playing) videoRatio = player.videoRatio()
            // O VLC continua «a tocar» enquanto espera por dados: o sinal é o Buffering < 100 %.
            val stalled = !guard.loading && stall.update(
                System.currentTimeMillis(), position,
                waiting = vlcBufferingSince > 0 && !ended, playing = everPlayed,
            )
            if (stalled && !guard.coolingDown && length > 0) {
                vlcBufferingSince = 0L
                player.pause()
                guard.loading = true
                guard.percent = 0
                val at = position
                val total = length
                prefetchJob = launch {
                    val ok = com.drdisagree.teledrive.core.video.prefetchAhead(guard, server, fileId, at, total)
                    if (ok && guard.loading) { guard.loading = false; player.play() }
                }
                guard.cancel = { prefetchJob?.cancel() }
                guard.resumeNow = { prefetchJob?.cancel(); player.play() }
            }
            delay(400)
        }
    }
    LaunchedEffect(controls, playing, controlsTick, castMenuOpen, castTarget) {
        // Casting, the phone is the remote: the buttons stay.
        if (castTarget == null && controls && playing && scrub == null && !castMenuOpen) { delay(3500); controls = false }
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

    // The media card of the phone, as in the normal player. Casting, the card is the one of the TV.
    val card = remember {
        VlcCardPlayer(
            position = { player.time },
            onPlay = { if (!guard.loading) player.play() },
            onPause = pauseHere,
            onSeek = { player.setTime(it) },
        )
    }
    LaunchedEffect(mediaName, playing, guard.loading, length) {
        card.update(mediaName.orEmpty().substringBeforeLast('.'), playing || guard.loading, length)
    }
    val onPhone = isActivePage && castTarget == null && wanted == null && castState?.casting != true
    DisposableEffect(onPhone) {
        val open = if (!onPhone) null else VideoSessionService.open(
            context, card,
            VideoQueueControls(
                hasPrevious = { playlistNow?.hasPrevious == true },
                hasNext = { playlistNow?.hasNext == true },
                previous = { playlistNow?.previous?.invoke() },
                next = { playlistNow?.next?.invoke() },
                close = { playlistNow?.close?.invoke() },
            )
        )
        onDispose { VideoSessionService.close(open) }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (locked) unlockHint = !unlockHint else { controls = !controls; controlsTick++ }
            }
    ) {
        AndroidView(factory = { VLCVideoLayout(it).also { v -> layout = v } }, modifier = Modifier.fillMaxSize())

        val docked = LocalVideoDocked.current
        // In the system's floating window only the picture shows.
        val bare = docked || inPipMode
        // A barra de cima do ecrã (título, voltar) acompanha sempre os botões do VLC:
        // antes cada uma tinha o seu estado e os botões ficavam escondidos por baixo dela.
        LaunchedEffect(controls, docked, locked) { notifyChrome(controls && !docked && !locked) }
        LaunchedEffect(castTarget) { if (castTarget != null) locked = false }
        DisposableEffect(locked, docked) {
            CastScreen.locked = locked && !docked
            onDispose { CastScreen.locked = false }
        }
        BackHandler(enabled = locked && !docked && isActivePage) { unlockHint = true }
        LaunchedEffect(unlockHint) { if (unlockHint) { delay(3000); unlockHint = false } }
        if (!inPipMode && (docked || !controls)) {
            ThinVideoProgress(position = { position }, duration = { length }, withNavigationPadding = !docked)
        }
        if (docked && !inPipMode) {
            DockedVideoControls(playing = playing, onTogglePlay = { if (player.isPlaying) player.pause() else player.play() })
        }
        if (locked && unlockHint && !bare) {
            VlcRoundButton(Icons.Filled.LockOpen, null, Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) {
                locked = false; unlockHint = false; controls = true; controlsTick++
            }
        }
        if (controls && !bare && !locked) {
            // Pedido do Bruno: a MESMA barra de botões do leitor normal (mesma posição, ordem,
            // ícones e «mais/menos» à direita). O que o VLC não tem (PiP, enquadrar, repetir,
            // temporizador) fica de fora; «VLC» à esquerda diz em que modo está.
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = TOP_BAR_HEIGHT, start = 12.dp, end = 12.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.Top,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
                    androidx.compose.foundation.layout.FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                            ExtraControl(moreControls) {
                                ControlButton(
                                    icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    description = musicString(R.string.video_vlc_mute),
                                    active = muted,
                                    onClick = { controlsTick++; muted = !muted; player.setVolume(if (muted) 0 else 100) },
                                )
                            }
                            ControlButton(
                                icon = if (castTarget != null) Icons.Filled.CastConnected else Icons.Filled.Cast,
                                description = musicString(R.string.video_vlc_cast),
                                active = castTarget != null,
                                onClick = { controlsTick++; showPicker = true },
                            )
                            if (castEnabled) {
                                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
                                    TeldraCastButton(videoOnly = true, dlna = true, onMenuOpenChanged = { castMenuOpen = it })
                                }
                            }
                            if (castTarget == null) ControlButton(
                                icon = Icons.Filled.Lock,
                                description = musicString(R.string.video_vlc_lock),
                                onClick = { locked = true; controls = false; unlockHint = true },
                            )
                            ExtraControl(moreControls) {
                                ControlButton(
                                    icon = rotation.icon,
                                    description = rotation.description,
                                    active = rotation != PlayerRotation.AUTO,
                                    onClick = {
                                        controlsTick++
                                        rotation = rotation.next()
                                        activity?.requestedOrientation = rotation.orientation
                                    },
                                )
                            }
                            ExtraControl(moreControls) {
                                ControlButton(
                                    icon = Icons.Filled.SlowMotionVideo,
                                    description = musicString(R.string.video_vlc_speed),
                                    active = vlcSpeed != 1f,
                                    onClick = { controlsTick++; showSpeeds = true },
                                )
                            }
                            ControlButton(
                                icon = if (subsOn) Icons.Filled.Subtitles else Icons.Filled.SubtitlesOff,
                                description = musicString(R.string.video_subs_title),
                                active = subsOn,
                                onClick = { controlsTick++; showSubs = true },
                            )
                            if (player.audioTracks.orEmpty().count { it.id >= 0 } > 1) {
                                ControlButton(
                                    icon = Icons.Filled.Audiotrack,
                                    description = musicString(R.string.video_audio_track),
                                    onClick = { controlsTick++; showAudio = true },
                                )
                            }
                            Text("VLC", color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = 4.dp))
                        }
                    }
                }
                ControlButton(
                    icon = if (moreControls) Icons.Filled.ChevronRight else Icons.Filled.ChevronLeft,
                    description = musicString(R.string.video_vlc_more),
                    onClick = { controlsTick++; moreControls = !moreControls },
                )
            }
            // Teldra: a mesma caixa de controlos do leitor normal e da música.
            TeldraVideoBar(
                onTogglePlay = { if (player.isPlaying) player.pause() else player.play() },
                onSeekBy = { delta -> player.setTime((player.time + delta).coerceIn(0, length.coerceAtLeast(0))) },
                onStop = {
                    player.pause()
                    playlist?.close?.invoke() ?: player.setTime(0)
                },
                playing = playing,
                ended = ended,
                waiting = false,
                position = scrub?.toLong() ?: position,
                duration = length,
                onScrub = { f -> scrub = f * length; controlsTick++ },
                onScrubEnd = { scrub?.let { player.setTime(it.toLong()) }; scrub = null },
                playlist = playlist,
                onInteraction = { controlsTick++ },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        castState?.takeIf { it.casting }?.let { VideoCastOverlay(it, Modifier.matchParentSize(), fileId = fileId) }
        StreamGuardOverlay(guard, Modifier.matchParentSize())
        castTarget?.let { t ->
            Column(
                Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(musicString(R.string.video_casting_to, t.displayName ?: t.name), color = Color.White)
                Text(musicString(if (convertsPicture) R.string.video_vlc_cast_picture else R.string.video_vlc_cast_hint), color = Color.White.copy(alpha = 0.7f), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                androidx.compose.material3.TextButton(onClick = { castTarget = null; com.drdisagree.teledrive.core.music.CastHandoff.released(com.drdisagree.teledrive.core.music.CastMode.VLC) }) {
                    Text(musicString(R.string.video_stop_casting))
                }
            }
        }
    }

    if (showSpeeds) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showSpeeds = false }) {
            Text(
                musicString(R.string.video_vlc_speed),
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
            SPEEDS.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                        .clickable { vlcSpeed = option; player.setRate(option); showSpeeds = false }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                ) {
                    androidx.compose.material3.RadioButton(selected = vlcSpeed == option, onClick = null)
                    Text(speedLabel(option), modifier = Modifier.padding(start = 16.dp))
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding().padding(bottom = 16.dp))
        }
    }
    if (showAudio) {
        val tracks = player.audioTracks.orEmpty().filter { it.id >= 0 }
        AudioTrackSheet(
            tracks = tracks.map { it.name ?: "${it.id}" },
            current = tracks.indexOfFirst { it.id == player.audioTrack }.coerceAtLeast(0),
            onPick = { i -> tracks.getOrNull(i)?.let { player.setAudioTrack(it.id) }; showAudio = false },
            onDismiss = { showAudio = false },
        )
    }

    if (showSubs) {
        val folderSubs by androidx.compose.runtime.produceState(emptyList<com.drdisagree.teledrive.core.video.SidecarSubtitle>(), fileId) {
            value = sidecars.inFolder(fileId)
        }
        val tracks = player.spuTracks.orEmpty().filter { it.id >= 0 }
        val selected = player.spuTrack
        val addToPlayer = { sub: com.drdisagree.teledrive.core.video.SidecarSubtitle ->
            player.addSlave(IMedia.Slave.Type.Subtitle, Uri.parse(subtitleUrl(server, sub.fileId, sub.name)), true)
            subsOn = true
            showSubs = false
        }
        SubtitleSheet(
            tracks = tracks.map { t ->
                val name = t.name ?: "${t.id}"
                val ext = Regex("\\.(srt|vtt|ass|ssa|sub)\\b", RegexOption.IGNORE_CASE).containsMatchIn(name) ||
                    (folderSubs + VideoSubtitleChoices.added(fileId)).any { name.contains(it.label, ignoreCase = true) }
                SubtitleTrackOption(name, subsOn && t.id == selected, external = ext) {
                    player.setSpuTrack(t.id); subsOn = true; showSubs = false
                }
            },
            offSelected = !subsOn || selected < 0,
            onOff = { player.setSpuTrack(-1); subsOn = false; showSubs = false },
            inFolder = folderSubs,
            onAdd = { sub -> VideoSubtitleChoices.add(fileId, sub); addToPlayer(sub) },
            onPickFromPhone = { uri -> VideoSubtitleChoices.addLocal(context, fileId, uri)?.let { addToPlayer(it) } },
            delayMs = subsVersions.let { VideoSubtitleChoices.delayMs(fileId) },
            onDelay = { ms -> VideoSubtitleChoices.setDelay(fileId, ms) },
            onDismiss = { showSubs = false },
            styleHint = musicString(R.string.video_subs_vlc_style),
        )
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
                        androidx.compose.material3.TextButton(onClick = { castTarget = r; wanted = null; showPicker = false }, modifier = Modifier.fillMaxWidth()) {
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

/** As legendas escolhidas no telemóvel vão pelo servidor local em WebVTT; as outras como estão. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun subtitleUrl(server: CastStreamServer, id: String, name: String): String =
    if (VideoSubtitleChoices.isLocal(id)) server.localSubtitleUrlFor(id) else server.localUrlFor(id, name)

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Shape of the picture as shown (square pixels, rotation applied); null while VLC does not know it. */
private fun MediaPlayer.videoRatio(): android.util.Rational? {
    val track = runCatching { currentVideoTrack }.getOrNull() ?: return null
    if (track.width <= 0 || track.height <= 0) return null
    val width = if (track.sarNum > 0 && track.sarDen > 0) track.width * track.sarNum / track.sarDen else track.width
    // Orientations from LeftTop on are turned by 90 degrees.
    return if (track.orientation >= IMedia.VideoTrack.Orientation.LeftTop) android.util.Rational(track.height, width)
    else android.util.Rational(width, track.height)
}

/** Botão redondo como os do leitor normal (fundo escuro, contorno). */
@Composable
private fun VlcRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String?,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    androidx.compose.material3.IconButton(
        onClick = onClick,
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (active) TeldraColors.accentSoft else TeldraColors.bg2.copy(alpha = 0.85f),
            contentColor = if (active) TeldraColors.accentText else TeldraColors.text,
        ),
        modifier = modifier.border(1.dp, if (active) TeldraColors.accent else TeldraColors.border, androidx.compose.foundation.shape.CircleShape),
    ) { Icon(icon, contentDescription = label) }
}
