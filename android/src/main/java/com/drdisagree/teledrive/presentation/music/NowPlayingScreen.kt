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
                IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.music_close)) }
            }

            // Zona da capa
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(TeldraColors.stage)
                    .padding(20.dp),
            ) {
                if (panel == Panel.LYRICS) {
                    LyricsPanel(track = track, positionMs = state.positionMs, onSeek = music::seekTo, modifier = Modifier.weight(1f))
                } else {
                    SwipeableCover(Modifier.weight(1f), onNext = music::next, onPrevious = music::previous) {
                        Cover(artwork, track.id, size = 260.dp, corner = 14.dp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(track.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val who = listOfNotNull(track.artist, track.album).joinToString(" — ")
                if (who.isNotEmpty()) Text(who, color = TeldraColors.muted, fontSize = 13.5.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.total > 1) {
                    Text(stringResource(R.string.music_track_of, state.index, state.total), color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            // Caixa de controlos (.p-controls)
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(TeldraColors.bg3)
                    .border(BorderStroke(1.dp, TeldraColors.border), RoundedCornerShape(11.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                SeekBar(positionMs = state.positionMs, durationMs = state.durationMs, onSeek = music::seekTo)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    TeldraButton(onClick = music::previous, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.SkipPrevious, null, Modifier.size(18.dp)); TeldraButtonText(stringResource(R.string.music_previous))
                    }
                    TeldraButton(onClick = music::togglePlay, kind = TeldraButtonKind.PLAY, modifier = Modifier.weight(1f)) {
                        Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                        TeldraButtonText(stringResource(if (state.isPlaying) R.string.music_pause else R.string.music_play), bold = true)
                    }
                    TeldraButton(onClick = { music.stop(); onClose() }, kind = TeldraButtonKind.STOP, modifier = Modifier.weight(0.8f)) {
                        Icon(Icons.Filled.Stop, null, Modifier.size(18.dp)); TeldraButtonText(stringResource(R.string.music_stop), bold = true)
                    }
                    TeldraButton(onClick = music::next, modifier = Modifier.weight(1f)) {
                        TeldraButtonText(stringResource(R.string.music_next)); Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    TeldraButton(onClick = { panel = Panel.QUEUE }, kind = TeldraButtonKind.ON) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(18.dp))
                        TeldraButtonText(if (state.total > 1) "${stringResource(R.string.music_queue)} (${state.total})" else stringResource(R.string.music_queue))
                    }
                    TeldraButton(onClick = { music.setShuffle(!state.shuffle) }, kind = if (state.shuffle) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        Icon(Icons.Filled.Shuffle, stringResource(R.string.music_shuffle), Modifier.size(18.dp))
                    }
                    TeldraButton(onClick = music::cycleRepeat, kind = if (state.repeat != RepeatMode.OFF) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        Icon(
                            if (state.repeat == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            stringResource(
                                when (state.repeat) {
                                    RepeatMode.OFF -> R.string.music_repeat_off
                                    RepeatMode.ALL -> R.string.music_repeat_all
                                    RepeatMode.ONE -> R.string.music_repeat_one
                                }
                            ),
                            Modifier.size(18.dp),
                        )
                    }
                    TeldraButton(onClick = { panel = if (panel == Panel.LYRICS) Panel.NONE else Panel.LYRICS }, kind = if (panel == Panel.LYRICS) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        Icon(Icons.Filled.Lyrics, stringResource(R.string.music_lyrics), Modifier.size(18.dp))
                    }
                    TeldraButton(onClick = { panel = Panel.SLEEP }, kind = if (state.sleepTimer != SleepTimer.Off) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        Icon(Icons.Filled.Bedtime, stringResource(R.string.music_sleep_timer), Modifier.size(18.dp))
                    }
                    if (ResumePositions.isLong(track) || state.speed != 1f) {
                        TeldraButton(onClick = { panel = Panel.SPEED }) { TeldraButtonText(formatSpeed(state.speed)) }
                    }
                }
            }
        }
    }

    when (panel) {
        Panel.QUEUE -> QueueSheet(state = state, music = music, excluded = music.excludedFromShuffle(), onDismiss = { panel = Panel.NONE })
        Panel.SLEEP -> SleepTimerSheet(current = state.sleepTimer, music = music, onDismiss = { panel = Panel.NONE })
        Panel.SPEED -> SpeedSheet(current = state.speed, onPick = { music.setSpeed(it); panel = Panel.NONE }, onDismiss = { panel = Panel.NONE })
        else -> Unit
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
        MediaRouteButton()
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
private var localNetworkAsked = false

internal fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${"%.2f".format(speed).trimEnd('0').replace('.', ',')}×"

/** Deslizar a capa para o lado muda de música. */
@Composable
private fun SwipeableCover(modifier: Modifier, onNext: () -> Unit, onPrevious: () -> Unit, content: @Composable () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "capa")
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val threshold = constraints.maxWidth * 0.25f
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
        ) { content() }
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

