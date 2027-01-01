package com.drdisagree.teledrive.presentation.preview

import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.cast.Cast
import com.drdisagree.teledrive.presentation.music.musicString
import androidx.media3.cast.MediaRouteButton
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Cast
import androidx.media3.datasource.DefaultDataSource
import com.drdisagree.teledrive.core.music.MusicDataSourceFactory
import com.drdisagree.teledrive.core.video.RoutingDataSourceFactory
import com.drdisagree.teledrive.core.video.SidecarSubtitles
import com.drdisagree.teledrive.core.video.toSubtitleConfigurations
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.PipVideo
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.presentation.platform.rememberIsTv
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_retry
import com.drdisagree.teledrive.resources.player_codec_unsupported
import com.drdisagree.teledrive.resources.player_playback_failed
import com.drdisagree.teledrive.resources.player_unlock_controls
import android.content.Context
import android.view.LayoutInflater
import androidx.compose.runtime.key
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.components.glass.LocalLiquidGlass
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.video.VideoSubtitleChoices
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.core.video.VideoQueueControls
import com.drdisagree.teledrive.core.video.VideoSessionService
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * PlayerView renders only the video; controls are Compose so they follow the theme and window
 * insets.
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaPlayer(
    content: PreviewContent,
    title: String,
    fileId: String,
    sizeBytes: Long = 0L,
    dataSourceFactory: TelegramDataSourceFactory,
    isActivePage: Boolean,
    controlsVisible: Boolean = true,
    controlsHeld: Boolean = false,
    allowBackgroundPlayback: Boolean = false,
    preferredAudioLanguage: String = "",
    preferredSubtitleLanguage: String = "",
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    session: PlayerSession = remember { PlayerSession() },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val docked = LocalVideoDocked.current
    val dockSession = LocalDockSession.current
    // Vídeo e música não tocam ao mesmo tempo: ao mostrar o vídeo, a música fica em pausa.
    val musicToPause = koinInject<com.drdisagree.teledrive.core.music.MusicController>()
    LaunchedEffect(isActivePage) { if (isActivePage) musicToPause.pause() }
    val sidecarSubtitles = koinInject<SidecarSubtitles>()
    val musicDataSourceFactory = koinInject<MusicDataSourceFactory>()
    val activePage by rememberUpdatedState(isActivePage)
    val notifyControls by rememberUpdatedState(onControlsVisibilityChanged)
    val audioLanguage by rememberUpdatedState(preferredAudioLanguage)
    val subtitleLanguage by rememberUpdatedState(preferredSubtitleLanguage)

    val playHereNow = LocalPlayHere.current
    val holder = remember(content) { mutableStateOf<ExoPlayer?>(null) }
    val player = holder.value
    val castServer = koinInject<CastStreamServer>()
    val sourceMaker = remember(content) { mutableStateOf<(suspend () -> androidx.media3.exoplayer.source.MediaSource)?>(null) }
    var builtSubsVersion by remember(content) { mutableIntStateOf(0) }
    var builtDelay by remember(content) { mutableStateOf(0L) }
    val externalSub = remember(content) { mutableStateOf<ExternalSubtitle?>(null) }
    val subsVersions by VideoSubtitleChoices.versions.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { VideoSubtitleChoices.loadStyle(context) }
    val subStyle by VideoSubtitleChoices.style.collectAsStateWithLifecycle()
    val subsVersion = subsVersions[fileId] ?: 0
    val failedDecoders = remember(content) { mutableSetOf<String>() }

    LaunchedEffect(holder, isActivePage) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    .filterNot { it.name in failedDecoders }
            }
        // Teldra: do Telegram lê até 10 min à frente, como no PC (limitado a 160 MB de memória),
        // para a pausa «A carregar…» poder juntar ~60 s; no telemóvel fica como estava.
        val loadControl = if (content is PreviewContent.StreamedMedia) DefaultLoadControl.Builder()
            .setTargetBufferBytes(STREAM_BUFFER_BYTES.toInt())
            .setBufferDurationsMs(30_000, 600_000, 2_500, 5_000)
            .build()
        else DefaultLoadControl.Builder()
            .setTargetBufferBytes(MAX_BUFFER_BYTES)
            .build()
        val builder = ExoPlayer.Builder(context, renderers).setLoadControl(loadControl)
        // Legendas em ficheiro à parte na mesma pasta («Filme.srt», «Filme.pt.srt»…),
        // as escolhidas à mão e o atraso (VideoSubtitleChoices).
        builtSubsVersion = VideoSubtitleChoices.versions.value[fileId] ?: 0
        builtDelay = VideoSubtitleChoices.delayMs(fileId)
        val sidecarFiles = sidecarSubtitles.find(fileId)
        val sidecars = sidecarFiles.toSubtitleConfigurations(builtDelay) { sub, ms -> castServer.localSubtitleUrlFor(sub.fileId, ms) }
        holder.value = builder.build().apply {
            externalSub.value = ExternalSubtitle(this).also { it.wanted = sidecarFiles.firstOrNull()?.fileId; addListener(it) }
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(audioLanguage.ifEmpty { null })
                .setPreferredTextLanguage(subtitleLanguage.ifEmpty { null })
                // Com legenda ao lado do vídeo, mostra-a logo (desliga-se no botão das legendas).
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleLanguage.isEmpty() && sidecars.isEmpty())
                .build()
            val telegramFactory = when (content) {
                is PreviewContent.StreamedMedia -> if (content.parts.isNotEmpty()) {
                    dataSourceFactory.createParted(
                        parts = content.parts,
                        encrypted = content.encrypted
                    )
                } else {
                    dataSourceFactory.create(content.remoteFileId)
                }
                else -> null
            }
            val uri = when (content) {
                is PreviewContent.LocalMedia -> Uri.fromFile(File(content.path))
                is PreviewContent.StreamedMedia -> Uri.parse("telegram://stream")
                else -> null
            }
            if (uri != null) {
                val routing = RoutingDataSourceFactory(
                    telegram = telegramFactory,
                    other = DefaultDataSource.Factory(context, musicDataSourceFactory),
                )
                val meta = androidx.media3.common.MediaMetadata.Builder().setTitle(title).setDisplayTitle(title).build()
                val item = MediaItem.Builder().setUri(uri).setSubtitleConfigurations(sidecars).setMediaMetadata(meta).build()
                // The connection to the TV was lost with this film on it: it goes on from there.
                val from = com.drdisagree.teledrive.core.cast.CastVideo.run { if (videoId == fileId) lastMs else 0L }
                setMediaSource(DefaultMediaSourceFactory(routing).createMediaSource(item), from)
                // Para voltar a montar o vídeo com outras legendas (juntadas à mão ou com atraso).
                sourceMaker.value = {
                    val subs = sidecarSubtitles.find(fileId).toSubtitleConfigurations(
                        VideoSubtitleChoices.delayMs(fileId)
                    ) { sub, ms -> castServer.localSubtitleUrlFor(sub.fileId, ms) }
                    DefaultMediaSourceFactory(routing).createMediaSource(
                        MediaItem.Builder().setUri(uri).setSubtitleConfigurations(subs).setMediaMetadata(meta).build()
                    )
                }
            }
            prepare()
            // A TV já mostra este vídeo (leitor refeito a meio da transmissão): fica em pausa.
            playWhenReady = playHereNow || !tvShowingFile(castServer, fileId)
        }
    }

    DisposableEffect(holder) {
        onDispose { holder.value?.release() }
    }

    DisposableEffect(player, isActivePage) {
        if (!isActivePage) player?.pause()
        onDispose { }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !backgroundAllowed) {
                player?.pause()
            }
            if (event == Lifecycle.Event.ON_START) VideoSessionService.wake(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Teldra: os vídeos da pasta como uma lista (Anterior / Seguinte / Stop), notificação
    // igual à da música, temporizador, e no fim de um vídeo passa ao seguinte.
    val playlist = LocalVideoPlaylist.current
    val playlistNow by rememberUpdatedState(playlist)
    val isAudioContent = when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }
    DisposableEffect(player, isActivePage) {
        if (player == null || !isActivePage) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_ENDED || player.repeatMode != Player.REPEAT_MODE_OFF) return
                // Acabou cedo demais (o telemóvel não lê o vídeo): não salta para o seguinte,
                // o vídeo passa para o VLC (ver endedTooSoon mais abaixo).
                if (endedTooSoon(player)) return
                if (session.sleep == SleepTimer.EndOfTrack) {
                    session.sleep = SleepTimer.Off
                } else {
                    playlistNow?.takeIf { it.hasNext }?.next?.invoke()
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    // Vídeo com codec que o telemóvel não tem: abre logo no VLC interno.
    var useVlc by remember(content) { mutableStateOf(false) }
    // Vídeos que o Chromecast não descodifica (Xvid/DivX em .avi…): transmitir pelo VLC, que converte.
    var vlcCastPicker by remember(content) { mutableStateOf(false) }
    // Trocar a faixa de áudio na TV: o recetor do Google não troca faixas num ficheiro
    // normal, por isso o Teldra passa a transmitir pelo VLC (para o mesmo aparelho).
    var vlcHandoff by remember(content) { mutableStateOf<Triple<String, Long, Int>?>(null) }
    val castThroughVlc = { device: String, at: Long, audio: Int ->
        runCatching { Cast.getSingletonInstance(context).endCurrentSession(true) }
        player?.pause()
        vlcHandoff = Triple(device, at, audio)
        vlcCastPicker = true
        useVlc = true
    }

    // Chromecast: o vídeo (e as legendas ao lado dele) vai para a TV; o telemóvel fica de comando.
    val castState = rememberVideoCast(
        fileId, title, player, isActivePage,
        // An .mkv the Chromecast cannot play as it is goes through VLC, with the audio track heard now.
        onNeedsVlc = { device, at, audio -> castThroughVlc(device, at, audio) },
    )
    // Legenda juntada ou atraso mudado: volta a montar o vídeo no mesmo ponto (espera um
    // pouco, para vários toques no atraso contarem como um).
    LaunchedEffect(player, subsVersion, castState.active) {
        val current = player ?: return@LaunchedEffect
        // On the TV this would download the film again, for nobody to see: it waits for the end of the casting.
        if (subsVersion == builtSubsVersion || castState.active) return@LaunchedEffect
        delay(700)
        val maker = sourceMaker.value ?: return@LaunchedEffect
        val at = current.currentPosition
        val wasPlaying = current.playWhenReady
        val source = maker()
        val delayNow = VideoSubtitleChoices.delayMs(fileId)
        // The same delay: what changed is a subtitle chosen by hand, and it is the one to show.
        val added = VideoSubtitleChoices.added(fileId).firstOrNull()?.fileId?.takeIf { delayNow == builtDelay }
        builtDelay = delayNow
        externalSub.value?.beforeReopening(added)
        current.setMediaSource(source, at)
        current.prepare()
        current.playWhenReady = wasPlaying
        builtSubsVersion = subsVersion
    }
    LaunchedEffect(player, isActivePage, session.sleep) {
        val current = player ?: return@LaunchedEffect
        val timer = session.sleep as? SleepTimer.At ?: return@LaunchedEffect
        if (!isActivePage) return@LaunchedEffect
        delay((timer.stopAtMs - System.currentTimeMillis()).coerceAtLeast(0))
        if (castState.active) castState.pause() else current.pause()
        session.sleep = SleepTimer.Off
    }
    // A transmitir: o leitor do Teldra passa a comandar a TV (sem o leitor local por cima).
    val castUi = castState.active
    // The card of the phone's player. Casting there is another one, for the TV (CastKeepAliveService).
    DisposableEffect(player, isActivePage, isAudioContent, castUi, useVlc) {
        if (player == null || !isActivePage || isAudioContent || castUi || useVlc) return@DisposableEffect onDispose { }
        val notification = VideoSessionService.open(
            context, player,
            VideoQueueControls(
                hasPrevious = { playlistNow?.hasPrevious == true },
                hasNext = { playlistNow?.hasNext == true },
                previous = { playlistNow?.previous?.invoke() },
                next = { playlistNow?.next?.invoke() },
                close = { playlistNow?.close?.invoke() },
            )
        )
        onDispose { VideoSessionService.close(notification) }
    }
    // Until the TV has the film (or while it waits for data), this screen still has work to do.
    val tvHasIt = castState.loaded && (castState.tv != null || castState.accepted) && !castState.guard.loading
    LaunchedEffect(castUi, tvHasIt, dockSession) { if (dockSession >= 0) VideoDock.setCasting(dockSession, castUi, tvHasIt) }
    DisposableEffect(castUi, isActivePage) {
        if (isActivePage) CastScreen.videoCasting = castUi
        onDispose { if (isActivePage) CastScreen.videoCasting = false }
    }
    val streamGuard = com.drdisagree.teledrive.core.video.rememberStreamGuard(
        player = player,
        fileId = fileId,
        fileName = title,
        sizeBytes = sizeBytes,
        streamed = content is PreviewContent.StreamedMedia,
        active = isActivePage,
        maxBufferBytes = STREAM_BUFFER_BYTES,
    )
    val pauseHere = { streamGuard.cancelLoading(); player?.pause(); Unit }
    DisposableEffect(player, session, isActivePage) {
        val unregister = if (player != null && isActivePage) session.onPauseLocal(pauseHere) else null
        onDispose { unregister?.invoke() }
    }

    val audioOnly = when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }

    var interactionTick by remember { mutableIntStateOf(0) }
    var castMenuOpen by remember { mutableStateOf(false) }
    var locked by remember(content) { mutableStateOf(false) }
    var lockHintVisible by remember(content) { mutableStateOf(false) }
    val visibleControls by rememberUpdatedState(controlsVisible)
    LaunchedEffect(castUi, useVlc) { if (castUi || useVlc) locked = false }
    DisposableEffect(locked, docked, isActivePage) {
        if (isActivePage) CastScreen.locked = locked && !docked
        onDispose { if (isActivePage) CastScreen.locked = false }
    }
    // Locked: Back only shows the button that unlocks.
    BackHandler(enabled = locked && !docked && isActivePage) { lockHintVisible = true }
    var resizeMode by session::resizeMode
    LaunchedEffect(player) { player?.setPlaybackSpeed(session.speed) }
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    // Playing or waiting for data: leaving the app then keeps the video in a floating window.
    var running by remember(player) { mutableStateOf(player?.playWhenReady == true) }
    var sized by remember(player) { mutableStateOf((player?.videoSize?.width ?: 0) > 0) }
    var videoRatio by remember(player) {
        mutableStateOf(player?.videoSize?.toRational())
    }
    var decoderFailed by remember(player) { mutableStateOf(false) }
    val castNeedsConversion = needsConversionForCast(title)
    if (!audioOnly && isActivePage && !useVlc) VideoCastScreenEffect()
    // Aviso no próprio leitor, 5 s (o toast era rápido demais para ler).
    var compatNotice by remember(content) { mutableStateOf(false) }
    LaunchedEffect(decoderFailed) {
        if (decoderFailed) useVlc = true
        if (decoderFailed && !audioOnly) {
            compatNotice = true
            delay(5000)
            compatNotice = false
        }
    }
    var playbackFailed by remember(player) { mutableStateOf(false) }
    var knownTracks by remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onEvents(player: Player, events: Player.Events) {
                running = player.playWhenReady &&
                        (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                sized = videoSize.width > 0 && videoSize.height > 0
                videoRatio = videoSize.toRational()
            }

            override fun onTracksChanged(tracks: Tracks) {
                // On the TV the phone's player is stopped and knows nothing: the list stays.
                if (!tracks.isEmpty || !castState.active) knownTracks = tracks
                if (tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                    !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
                ) {
                    player.pause()
                    decoderFailed = true
                }
                // Ficheiro de vídeo em que o telemóvel só encontra o som: vai para o VLC.
                if (!isAudioContent && !tracks.isEmpty && tracks.containsType(C.TRACK_TYPE_AUDIO) &&
                    !tracks.containsType(C.TRACK_TYPE_VIDEO)
                ) {
                    player.pause()
                    decoderFailed = true
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Pedido do Bruno: um vídeo que o telemóvel não lê dava 1 s de som e a lista
                // saltava para o seguinte. Agora pára e abre no VLC (como o PC).
                if (playbackState == Player.STATE_ENDED && !isAudioContent && endedTooSoon(player)) {
                    decoderFailed = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                when (error.errorCode) {
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                        decoderFailed = true
                    }

                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> {
                        val decoder = error.failedDecoderName()
                        if (decoder != null && failedDecoders.add(decoder)) {
                            player.prepare()
                        } else {
                            decoderFailed = true
                        }
                    }

                    else -> playbackFailed = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(
        controlsVisible, controlsHeld, castMenuOpen, playing, interactionTick, activePage, audioOnly
    ) {
        if (!controlsVisible || controlsHeld || castMenuOpen || !playing || !activePage || audioOnly) {
            return@LaunchedEffect
        }
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        notifyControls(false)
    }

    LaunchedEffect(locked, lockHintVisible) {
        if (!locked) {
            lockHintVisible = false
            return@LaunchedEffect
        }
        if (!lockHintVisible) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        lockHintVisible = false
    }

    val pipController = koinInject<PipController>()
    val inPipMode by pipController.inPipMode.collectAsStateWithLifecycle()
    val pipAvailable by pipController.available.collectAsStateWithLifecycle()

    val pipOwner = remember { Any() }
    DisposableEffect(pipController, pipOwner, player, videoRatio, activePage, audioOnly, useVlc, running, streamGuard.loading, castUi) {
        // On the TV there is nothing to float: only the picture of the casting icon.
        val ratio = videoRatio.takeIf { activePage && !audioOnly && !useVlc && !castUi }
        pipController.offerVideo(
            pipOwner,
            ratio?.let { PipVideo(it, playing = running || streamGuard.loading, pause = pauseHere, close = {
                VideoSessionService.closeCurrent()
                if (dockSession >= 0) VideoDock.close(dockSession) else playlistNow?.close?.invoke()
            }) }
        )
        onDispose { }
    }

    DisposableEffect(Unit) { onDispose { pipController.offerVideo(pipOwner, null) } }

    val activity = LocalActivity.current
    val glass = LocalLiquidGlass.current
    DisposableEffect(activity, playing, activePage, audioOnly) {
        val window = activity?.window
        val holding = playing && activePage && !audioOnly
        if (holding) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (holding) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < LIGHT_LUMINANCE
    val stageColor = when {
        audioOnly -> ComposeColor.Transparent
        darkTheme -> ComposeColor.Black
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val tv = rememberIsTv()
    val stageFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    var focusPlayOnShow by remember { mutableStateOf(false) }
    LaunchedEffect(tv, isActivePage, controlsVisible, player) {
        if (!tv || !isActivePage || player == null) return@LaunchedEffect
        if (!controlsVisible) {
            runCatching { stageFocus.requestFocus() }
        } else if (focusPlayOnShow) {
            focusPlayOnShow = false
            withFrameNanos { }
            runCatching { playFocus.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(stageColor)
            .focusRequester(stageFocus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interactionTick++
                val current = player ?: return@onPreviewKeyEvent false
                val action = RemoteKeys.playerAction(
                    event.nativeKeyEvent.keyCode,
                    controlsVisible = visibleControls || locked
                ) ?: return@onPreviewKeyEvent false
                when (action) {
                    RemoteAction.TOGGLE_PLAY ->
                        if (current.isPlaying) current.pause() else current.play()

                    RemoteAction.PLAY -> current.play()
                    RemoteAction.PAUSE -> current.pause()
                    RemoteAction.SEEK_BACK -> current.seekTo(
                        (current.currentPosition - SEEK_STEP_MS).coerceAtLeast(0)
                    )

                    RemoteAction.SEEK_FORWARD -> current.seekTo(
                        (current.currentPosition + SEEK_STEP_MS)
                            .coerceAtMost(current.duration.coerceAtLeast(0))
                    )

                    RemoteAction.SHOW_CONTROLS -> {
                        focusPlayOnShow = true
                        notifyControls(true)
                    }
                }
                true
            }
            .focusable()
    ) {
        if (audioOnly && player != null) {
            AudioStage(
                player = player,
                fallbackTitle = title,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (!audioOnly && player != null) {
            key(glass) {
                AndroidView(
                    factory = { viewContext ->
                        createPlayerView(viewContext, glass).apply {
                            useController = false
                            this.player = player
                            setBackgroundColor(Color.TRANSPARENT)
                            setShutterBackgroundColor(Color.TRANSPARENT)
                        }
                    },
                    update = { view ->
                        view.player = player
                        // Aspeto das legendas escolhido no menu (o mesmo vai para a TV).
                        view.subtitleView?.apply {
                            setApplyEmbeddedFontSizes(false)
                            setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subStyle.scale)
                            setStyle(
                                androidx.media3.ui.CaptionStyleCompat(
                                    subStyle.foreground,
                                    subStyle.backgroundArgb,
                                    Color.TRANSPARENT,
                                    if (subStyle.outline) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                                    Color.BLACK,
                                    null
                                )
                            )
                            // Posição escolhida no menu (12 = topo, 94 = fundo, como no PC).
                            setBottomPaddingFraction(subStyle.bottomFraction)
                        }
                        view.resizeMode = when (resizeMode) {
                            PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (!audioOnly && !sized) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(stageColor)
            ) {
                AsyncImage(
                    model = ThumbnailModel(fileId),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (useVlc && !audioOnly) {
            // O telemóvel não abre este vídeo: passa para o leitor VLC do Teldra.
            LaunchedEffect(Unit) { player?.pause() }
            VlcVideoPlayer(
                fileId = fileId, isActivePage = isActivePage, modifier = Modifier.matchParentSize(),
                openCastPicker = vlcCastPicker && vlcHandoff == null,
                castTo = vlcHandoff?.first, startAtMs = vlcHandoff?.second ?: 0L, audioIndex = vlcHandoff?.third ?: -1,
                convertsPicture = vlcHandoff != null && !castState.h264,
                onControlsVisibilityChanged = { notifyControls(it) },
                session = session,
            )
            AnimatedVisibility(
                visible = compatNotice,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            ) {
                Text(
                    musicString(R.string.video_unsupported_to_vlc),
                    color = ComposeColor.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .background(ComposeColor.Black.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
        } else if (decoderFailed || playbackFailed) {
            Column(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                    .padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(
                        if (decoderFailed) {
                            Res.string.player_codec_unsupported
                        } else {
                            Res.string.player_playback_failed
                        }
                    ),
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!audioOnly) {
                    Button(
                        onClick = { useVlc = true },
                        modifier = Modifier.padding(top = 20.dp),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(musicString(R.string.video_open_vlc))
                    }
                }
                if (playbackFailed && player != null) {
                    Button(
                        onClick = {
                            playbackFailed = false
                            player.prepare()
                            player.play()
                        },
                        modifier = Modifier.padding(top = 20.dp),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(Res.string.common_retry))
                    }
                }
            }
        }
        if (!inPipMode && !useVlc && !docked && !castUi) {
            PlayerGestureArea(
                // Arrastar para baixo no meio encolhe o vídeo para a janela no canto da app.
                onSwipeDown = if (audioOnly) null else ({
                    val dockId = dockSession
                    if (dockId >= 0) VideoDock.dock(dockId)
                    else {
                        val host = activity
                        if (host == null || !pipAvailable || !pipController.enter(host)) playlistNow?.close?.invoke()
                    }
                }),
                onTap = {
                    if (locked) {
                        lockHintVisible = !lockHintVisible
                    } else {
                        notifyControls(!visibleControls)
                    }
                },
                onAdjustStart = { if (visibleControls) notifyControls(false) },
                dragEnabled = !locked && !audioOnly,
                chromeVisible = controlsVisible,
                modifier = Modifier.matchParentSize()
            )
        }
        if (player != null) {
            PlayerControls(
                player = player,
                session = session,
                visible = controlsVisible &&
                        !castUi &&
                        !useVlc &&
                        !locked &&
                        !inPipMode &&
                        !docked &&
                        !decoderFailed &&
                        !playbackFailed,
                audioOnly = audioOnly,
                resizeMode = resizeMode,
                onCycleResizeMode = { resizeMode = resizeMode.next() },
                onInteraction = { interactionTick++ },
                onEnterPip = activity
                    ?.takeIf { pipAvailable }
                    ?.let { host -> { pipController.enter(host) } },
                onLock = {
                    locked = true
                    lockHintVisible = true
                    notifyControls(false)
                },
                onPreferredAudioLanguage = onPreferredAudioLanguage,
                onPreferredSubtitleLanguage = onPreferredSubtitleLanguage,
                playFocusRequester = playFocus,
                playlist = playlist,
                videoId = fileId.takeIf { !audioOnly },
                castButton = when {
                    audioOnly -> null
                    castNeedsConversion -> ({
                        IconButton(onClick = { vlcCastPicker = true; useVlc = true }) {
                            Icon(Icons.Filled.Cast, contentDescription = musicString(R.string.video_vlc_cast))
                        }
                    })
                    // Sem os serviços do Google continua a haver as TVs DLNA.
                    else -> ({ TeldraCastButton(videoOnly = true, dlna = true, onMenuOpenChanged = { castMenuOpen = it }) })
                },
            )
        }
        if (!useVlc && !docked && !castUi) StreamGuardOverlay(streamGuard, Modifier.matchParentSize())
        // Barra de progresso fina no fundo enquanto o vídeo toca (como no YouTube).
        if (player != null && !audioOnly && !useVlc && !castUi && !inPipMode && (docked || !controlsVisible)) {
            ThinVideoProgress(
                position = { player.currentPosition.coerceAtLeast(0) },
                duration = { player.duration.takeIf { it > 0 } ?: 0L },
                withNavigationPadding = !docked,
            )
        }
        if (locked && !docked) {
            AnimatedVisibility(
                visible = lockHintVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .navigationBarsPadding()
                    .padding(start = 24.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        locked = false
                        lockHintVisible = false
                        notifyControls(true)
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = ComposeColor.Black.copy(alpha = LOCK_ALPHA),
                        contentColor = ComposeColor.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = stringResource(Res.string.player_unlock_controls)
                    )
                }
            }
        }
        if (castUi && !useVlc) {
            val audioWord = musicString(R.string.video_audio_track)
            val audioLabels = remember(knownTracks, audioWord) {
                knownTracks.playerTracks(C.TRACK_TYPE_AUDIO, audioWord).map { it.label }
            }
            VideoCastOverlay(
                castState, Modifier.matchParentSize(), fileId = fileId,
                audioTracks = if (castState.tv != null) emptyList() else audioLabels,
                currentAudio = castState.audio ?: 0, session = session,
                playlist = playlist, docked = docked || inPipMode,
                onAudio = { index -> castState.pickAudio(index) },
            )
        }
        if (docked && player != null && !useVlc) {
            DockedVideoControls(
                playing = if (castUi) castState.playing else playing,
                onTogglePlay = {
                    if (castUi) castState.togglePlay()
                    else if (player.isPlaying) player.pause() else player.play()
                },
            )
        }
    }
}

/** Embedded cover art is used when present, with the track tags falling back to the file name. */
@Composable
private fun AudioStage(player: Player, fallbackTitle: String, modifier: Modifier = Modifier) {
    var metadata by remember(player) { mutableStateOf(player.mediaMetadata) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                metadata = mediaMetadata
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val artwork = remember(metadata) {
        metadata.artworkData?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            modifier = Modifier.size(ARTWORK_SIZE)
        ) {
            if (artwork != null) {
                Image(
                    bitmap = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AUDIO_ICON_SIZE)
                    )
                }
            }
        }
        Text(
            text = metadata.title?.toString() ?: fallbackTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 24.dp)
        )
        metadata.artist?.toString()?.let { artist ->
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        metadata.albumTitle?.toString()?.let { album ->
            Text(
                text = album,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

private fun VideoSize.toRational(): Rational? =
    if (width > 0 && height > 0) Rational(width, height) else null

private const val CONTROLLER_TIMEOUT_MS = 3_000L
private const val SEEK_STEP_MS = 10_000L
private const val MAX_BUFFER_BYTES = 32 * 1024 * 1024
/** Never more than a third of what the system lets the app use. */
private val STREAM_BUFFER_BYTES = minOf(160L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 3)
private const val LOCK_ALPHA = 0.7f
private const val LIGHT_LUMINANCE = 0.5f

private val AUDIO_ICON_SIZE = 96.dp

private val ARTWORK_SIZE = 260.dp

@OptIn(UnstableApi::class)
private fun PlaybackException.failedDecoderName(): String? =
    generateSequence<Throwable>(this) { it.cause }
        .firstNotNullOfOrNull { cause ->
            when (cause) {
                is MediaCodecRenderer.DecoderInitializationException -> cause.codecInfo?.name
                is MediaCodecDecoderException -> cause.codecInfo?.name
                else -> null
            }
        }

private fun createPlayerView(context: Context, textureSurface: Boolean): PlayerView =
    if (textureSurface) {
        LayoutInflater.from(context).inflate(R.layout.texture_player_view, null) as PlayerView
    } else {
        PlayerView(context)
    }

/** O vídeo acabou muito antes do fim (ou logo no início): o telemóvel não o conseguiu ler. */
private fun endedTooSoon(player: Player): Boolean {
    val duration = player.duration
    val position = player.currentPosition
    return if (duration != C.TIME_UNSET && duration > 0) position < duration * 0.9 else position < 5_000
}
