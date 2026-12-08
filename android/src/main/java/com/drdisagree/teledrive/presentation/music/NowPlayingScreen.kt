package com.drdisagree.teledrive.presentation.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicStore
import com.drdisagree.teledrive.core.music.MusicUiState
import com.drdisagree.teledrive.core.music.RepeatMode
import com.drdisagree.teledrive.core.music.ResumePositions
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.core.music.subtitle
import org.koin.compose.koinInject

private enum class Panel { NONE, QUEUE, LYRICS, SLEEP, SPEED }

/**
 * Ecrã «A tocar»: capa grande com o fundo da cor da capa, deslizar a capa para
 * mudar de música, barra de tempo, aleatório/repetir, e os painéis da fila,
 * letra, temporizador e velocidade.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NowPlayingScreen(state: MusicUiState, music: MusicController, onClose: () -> Unit) {
    val store = koinInject<MusicStore>()
    val settings by store.settings.collectAsStateWithLifecycle()
    val artwork = rememberArtwork(state.artworkData)
    val base = MaterialTheme.colorScheme.surface
    val tint = remember(artwork) { artwork?.let(::averageColor) }
    val top = if (settings.coverColorBackground && tint != null) tint.copy(alpha = 0.85f) else MaterialTheme.colorScheme.surfaceContainerHigh
    var panel by remember { mutableStateOf(Panel.NONE) }
    val track = state.current ?: return

    Surface(Modifier.fillMaxSize(), color = base) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(top, base)))
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Fechar") }
                    Spacer(Modifier.weight(1f))
                    Text("A tocar", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.size(48.dp))
                }

                if (panel == Panel.LYRICS) {
                    LyricsPanel(track = track, positionMs = state.positionMs, onSeek = music::seekTo, modifier = Modifier.weight(1f))
                } else {
                    SwipeableCover(
                        modifier = Modifier.weight(1f),
                        onNext = music::next,
                        onPrevious = music::previous,
                    ) {
                        Cover(artwork, track.id, size = 320.dp, corner = 12.dp, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                    }
                }

                Spacer(Modifier.height(16.dp))
                Column(Modifier.fillMaxWidth()) {
                    Text(track.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = track.subtitle()
                    if (sub.isNotEmpty()) {
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                SeekBar(positionMs = state.positionMs, durationMs = state.durationMs, onSeek = music::seekTo)

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { music.setShuffle(!state.shuffle) }) {
                        Icon(Icons.Filled.Shuffle, contentDescription = "Aleatório", tint = activeTint(state.shuffle))
                    }
                    IconButton(onClick = music::previous, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Anterior", modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(
                        onClick = music::togglePlay,
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(),
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pausa" else "Tocar",
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    IconButton(onClick = music::next, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Seguinte", modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = music::cycleRepeat) {
                        Icon(
                            if (state.repeat == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            contentDescription = when (state.repeat) {
                                RepeatMode.OFF -> "Repetir: não"
                                RepeatMode.ALL -> "Repetir: lista"
                                RepeatMode.ONE -> "Repetir: esta"
                            },
                            tint = activeTint(state.repeat != RepeatMode.OFF),
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { panel = Panel.SLEEP }) {
                        Icon(Icons.Filled.Bedtime, contentDescription = "Temporizador", tint = activeTint(state.sleepTimer != SleepTimer.Off))
                    }
                    if (ResumePositions.isLong(track) || state.speed != 1f) {
                        TextButton(onClick = { panel = Panel.SPEED }) {
                            Icon(Icons.Filled.Speed, contentDescription = null)
                            Text(" ${formatSpeed(state.speed)}")
                        }
                    }
                    IconButton(onClick = { panel = if (panel == Panel.LYRICS) Panel.NONE else Panel.LYRICS }) {
                        Icon(Icons.Filled.Lyrics, contentDescription = "Letra", tint = activeTint(panel == Panel.LYRICS))
                    }
                    IconButton(onClick = { panel = Panel.QUEUE }) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Fila")
                    }
                }
            }
        }
    }

    when (panel) {
        Panel.QUEUE -> QueueSheet(state = state, music = music, excluded = settings.shuffleExcluded, onDismiss = { panel = Panel.NONE })
        Panel.SLEEP -> SleepTimerSheet(current = state.sleepTimer, music = music, onDismiss = { panel = Panel.NONE })
        Panel.SPEED -> SpeedSheet(current = state.speed, onPick = { music.setSpeed(it); panel = Panel.NONE }, onDismiss = { panel = Panel.NONE })
        else -> Unit
    }
}

@Composable
private fun activeTint(active: Boolean): Color =
    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${"%.2f".format(speed).trimEnd('0').replace('.', ',')}×"

/** Deslizar a capa para o lado muda de música (como no Spotify). */
@Composable
private fun SwipeableCover(
    modifier: Modifier,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    content: @Composable () -> Unit,
) {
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
                    ) { change, amount ->
                        change.consume()
                        drag += amount
                    }
                }
        ) { content() }
    }
}

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Slider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek((it * durationMs).toLong()) }
                dragging = null
            },
            enabled = durationMs > 0,
        )
        Row(Modifier.fillMaxWidth()) {
            val shownPos = dragging?.let { (it * durationMs).toLong() } ?: positionMs
            Text(formatTime(shownPos), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.weight(1f))
            Text(if (durationMs > 0) formatTime(durationMs) else "--:--", style = MaterialTheme.typography.labelSmall)
        }
    }
}
