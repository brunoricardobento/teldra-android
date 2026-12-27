package com.drdisagree.teledrive.presentation.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.R
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.cast.Cast
import androidx.media3.cast.MediaRouteButton
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicUiState
import com.drdisagree.teledrive.core.music.RepeatMode
import com.drdisagree.teledrive.core.music.ResumePositions
import com.drdisagree.teledrive.core.music.SleepTimer

private enum class Panel { NONE, QUEUE, LYRICS, SLEEP, SPEED }

/**
 * Ecrã «A tocar», com o aspeto do leitor do Teldra do PC: zona da capa em
 * azul-escuro, capa com o degradê azul-roxo, e por baixo a caixa de controlos
 * com a barra de tempo e os botões Anterior / Pausa (azul) / Stop (vermelho) /
 * Seguinte, e Lista, Aleatório, Repetir, Letra e Temporizador.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlayingScreen(state: MusicUiState, music: MusicController, onClose: () -> Unit) {
    val artwork = rememberArtwork(state.artworkData)
    var panel by remember { mutableStateOf(Panel.NONE) }
    val track = state.current ?: return
    val fileName = track.path.substringAfterLast('/')

    Surface(Modifier.fillMaxSize(), color = TeldraColors.bg, contentColor = TeldraColors.text) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
            // Cabeçalho: como a barra do leitor no PC.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (state.total > 1) "$fileName (${state.index}/${state.total})" else fileName,
                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                CastButton()
                IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = musicString(R.string.music_close)) }
            }

            val wide = wideLayout()
            val stage: @Composable (Modifier) -> Unit = { mod ->
                // Zona da capa
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = mod
                        .clip(RoundedCornerShape(11.dp))
                        .background(TeldraColors.stage)
                        .padding(if (wide) 12.dp else 20.dp),
                ) {
                    if (panel == Panel.LYRICS) {
                        LyricsPanel(track = track, positionMs = state.positionMs, onSeek = music::seekTo, modifier = Modifier.weight(1f))
                    } else {
                        SwipeableCover(Modifier.weight(1f), onNext = music::next, onPrevious = music::previous) { side ->
                            Cover(artwork, track.id, size = side, corner = 14.dp)
                        }
                    }
                    Spacer(Modifier.height(if (wide) 8.dp else 14.dp))
                    Text(track.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val who = listOfNotNull(track.artist, track.album).joinToString(" — ")
                    if (who.isNotEmpty()) Text(who, color = TeldraColors.muted, fontSize = 13.5.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.total > 1) {
                        Text(musicString(R.string.music_track_of, state.index, state.total), color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            val controls: @Composable (Modifier) -> Unit = { mod ->
                Controls(state = state, track = track, music = music, wide = wide, panel = panel, onPanel = { panel = it }, onClose = onClose, modifier = mod)
            }
            if (wide) {
                // Deitado: capa à esquerda, controlos (com nomes) à direita.
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    Spacer(Modifier.width(10.dp))
                    controls(Modifier.weight(1.2f).verticalScroll(rememberScrollState()))
                }
            } else {
                stage(Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                controls(Modifier.fillMaxWidth())
            }
        }
    }

    when (panel) {
        Panel.QUEUE -> QueueSheet(state = state, music = music, excluded = music.excludedFromShuffle(), onDismiss = { panel = Panel.NONE })
        Panel.SLEEP -> SleepTimerSheet(current = state.sleepTimer, music = music, onDismiss = { panel = Panel.NONE })
        Panel.SPEED -> SpeedSheet(current = state.speed, music = music, onPick = { music.setSpeed(it); panel = Panel.NONE }, onDismiss = { panel = Panel.NONE })
        else -> Unit
    }
}

/**
 * Caixa de controlos (.p-controls do PC). Ao alto os botões só têm o ícone
 * (os nomes não cabiam); deitado mostram também o nome.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Controls(
    state: MusicUiState,
    track: com.drdisagree.teledrive.core.music.MusicTrack,
    music: MusicController,
    wide: Boolean,
    panel: Panel,
    onPanel: (Panel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(TeldraColors.bg3)
            .border(BorderStroke(1.dp, TeldraColors.border), RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        SeekBar(positionMs = state.positionMs, durationMs = state.durationMs, onSeek = music::seekTo)
        val lyricsLoader = org.koin.compose.koinInject<com.drdisagree.teledrive.core.music.LyricsLoader>()
        val hasLyrics by androidx.compose.runtime.produceState(false, track.id) { value = lyricsLoader.hasLrc(track) }
        LaunchedEffect(hasLyrics, track.id) { if (!hasLyrics && panel == Panel.LYRICS) onPanel(Panel.NONE) }

        val playLabel = musicString(if (state.isPlaying) R.string.music_pause else R.string.music_play)
        // Manter premido Anterior/Seguinte recua/avança rápido; tocar muda de música.
        val rewind = rememberHoldRepeat { music.seekBy(-HOLD_SEEK_MS) }
        val forward = rememberHoldRepeat { music.seekBy(HOLD_SEEK_MS) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CtrlButton(Icons.Filled.SkipPrevious, musicString(R.string.music_previous), wide, { rewind.tap(music::previous) }, Modifier.weight(1f), interactionSource = rewind.source)
            CtrlButton(
                if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, playLabel, wide, music::togglePlay,
                Modifier.weight(1f), kind = TeldraButtonKind.PLAY, bold = true,
            )
            // On the TV, stopping is «Parar a transmissão», in the cast button.
            if (!state.casting) CtrlButton(Icons.Filled.Stop, musicString(R.string.music_stop), wide, { music.stop(); onClose() }, Modifier.weight(1f), kind = TeldraButtonKind.STOP, bold = true)
            CtrlButton(Icons.Filled.SkipNext, musicString(R.string.music_next), wide, { forward.tap(music::next) }, Modifier.weight(1f), interactionSource = forward.source)
        }

        val repeatLabel = musicString(
            when (state.repeat) {
                RepeatMode.OFF -> R.string.music_repeat_off
                RepeatMode.ALL -> R.string.music_repeat_all
                RepeatMode.ONE -> R.string.music_repeat_one
            }
        )
        val queueLabel = musicString(R.string.music_queue).let { if (state.total > 1) "$it (${state.total})" else it }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            CtrlButton(Icons.AutoMirrored.Filled.QueueMusic, queueLabel, wide, { onPanel(Panel.QUEUE) }, kind = TeldraButtonKind.ON)
            CtrlButton(Icons.Filled.Shuffle, musicString(R.string.music_shuffle), wide, { music.setShuffle(!state.shuffle) },
                kind = if (state.shuffle) TeldraButtonKind.ON else TeldraButtonKind.NORMAL)
            CtrlButton(if (state.repeat == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, repeatLabel, wide, music::cycleRepeat,
                kind = if (state.repeat != RepeatMode.OFF) TeldraButtonKind.ON else TeldraButtonKind.NORMAL)
            // Letra: o botão só aparece quando há um .lrc com o mesmo nome (pedido do Bruno).
            if (hasLyrics) {
                CtrlButton(Icons.Filled.Lyrics, musicString(R.string.music_lyrics), wide, { onPanel(if (panel == Panel.LYRICS) Panel.NONE else Panel.LYRICS) },
                    kind = if (panel == Panel.LYRICS) TeldraButtonKind.ON else TeldraButtonKind.NORMAL)
            }
            CtrlButton(Icons.Filled.Bedtime, musicString(R.string.music_sleep_timer), wide, { onPanel(Panel.SLEEP) },
                kind = if (state.sleepTimer != SleepTimer.Off) TeldraButtonKind.ON else TeldraButtonKind.NORMAL)
            if (ResumePositions.isLong(track) || state.speed != 1f) {
                TeldraButton(onClick = { onPanel(Panel.SPEED) }) { TeldraButtonText(formatSpeed(state.speed)) }
            }
        }
    }
}

/** Botão com ícone; o nome aparece só quando há espaço ([showLabel]), senão fica como descrição. */
@Composable
private fun CtrlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: TeldraButtonKind = TeldraButtonKind.NORMAL,
    bold: Boolean = false,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
) {
    TeldraButton(onClick = onClick, kind = kind, modifier = modifier, interactionSource = interactionSource) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        if (showLabel) {
            Spacer(Modifier.width(4.dp))
            TeldraButtonText(label, bold = bold)
        }
    }
}

/**
 * Botão de transmitir (Chromecast, Android TV, Nest Mini). No Android 17+ pede
 * também o acesso à rede local: é por aí que o aparelho vai buscar as músicas.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun CastButton() {
    val context = LocalContext.current
    val cast = remember { runCatching { Cast.getSingletonInstance(context) }.getOrNull() }
    if (cast == null || cast.castContextLoadFailure != null) return
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED &&
            !localNetworkAsked
        ) {
            localNetworkAsked = true
            ask.launch(LOCAL_NETWORK)
        }
    }
    CompositionLocalProvider(LocalContentColor provides TeldraColors.text) {
        com.drdisagree.teledrive.presentation.preview.TeldraCastButton()
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
private var localNetworkAsked = false

internal fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${"%.2f".format(speed).trimEnd('0').replace('.', ',')}×"

/** Deslizar a capa para o lado muda de música. */
@Composable
private fun SwipeableCover(modifier: Modifier, onNext: () -> Unit, onPrevious: () -> Unit, content: @Composable (Dp) -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "capa")
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val threshold = constraints.maxWidth * 0.25f
        val side = minOf(maxWidth, maxHeight, 300.dp)
        Box(
            Modifier
                .graphicsLayer { translationX = shown; alpha = 1f - (kotlin.math.abs(shown) / (threshold * 3)).coerceIn(0f, 0.6f) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                drag < -threshold -> onNext()
                                drag > threshold -> onPrevious()
                            }
                            drag = 0f
                        },
                        onDragCancel = { drag = 0f },
                    ) { change, amount -> change.consume(); drag += amount }
                }
        ) { content(side) }
    }
}

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    val shownPos = dragging?.let { (it * durationMs).toLong() } ?: positionMs
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(formatTime(shownPos), color = TeldraColors.muted, fontSize = 12.sp)
        Slider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { onSeek((it * durationMs).toLong()) }; dragging = null },
            enabled = durationMs > 0,
            colors = SliderDefaults.colors(
                thumbColor = TeldraColors.accent,
                activeTrackColor = TeldraColors.accent,
                inactiveTrackColor = TeldraColors.border,
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(if (durationMs > 0) formatTime(durationMs) else "--:--", color = TeldraColors.muted, fontSize = 12.sp)
    }
}

