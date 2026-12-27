package com.drdisagree.teledrive.presentation.music

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.R
import kotlin.math.abs
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.subtitle
import com.drdisagree.teledrive.core.security.AppLockManager
import org.koin.compose.koinInject

/**
 * Envolve a app inteira: minileitor fixo no fundo enquanto houver música e o ecrã
 * «A tocar» por cima de tudo quando se abre (toque no minileitor ou ao escolher
 * uma música).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun MusicOverlay(content: @Composable () -> Unit) {
    val music = koinInject<MusicController>()
    val state by music.state.collectAsStateWithLifecycle()
    val expandedRequested by music.expanded.collectAsStateWithLifecycle()
    // Com a app trancada (bloqueio biométrico) não se mostra o que está a tocar.
    val locked by koinInject<AppLockManager>().locked.collectAsStateWithLifecycle()
    val live by music.live.collectAsStateWithLifecycle()
    // Arranque do zero: sem minileitor até haver multimédia viva (a tocar ou em pausa).
    // Vídeo em ecrã inteiro: o leitor do vídeo já tem os comandos (sem barras por cima).
    val videoFull = com.drdisagree.teledrive.presentation.preview.VideoDock.fullScreenVideo
    val showMini = state.hasMedia && live && !locked && !videoFull
    val expanded = expandedRequested && !locked
    LaunchedEffect(Unit) { music.connect() }

    ProvideMusicLanguage {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .weight(1f)
                        .then(if (showMini || com.drdisagree.teledrive.presentation.preview.CastBar.shown) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)
                ) { content() }
                // Vídeo ou foto ainda na TV depois de fechar o leitor.
                if (!videoFull) com.drdisagree.teledrive.presentation.preview.CastMiniBar(withNavigationPadding = !showMini, musicShown = showMini, onOpenMusic = { music.connect(); music.setExpanded(true) })
                if (showMini) {
                    MiniPlayer(
                        title = state.current?.title.orEmpty(),
                        subtitle = state.current?.subtitle().orEmpty(),
                        artwork = rememberArtwork(state.artworkData),
                        fileId = state.current?.id,
                        isPlaying = state.isPlaying,
                        casting = state.casting,
                        progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f,
                        onOpen = { music.setExpanded(true) },
                        onPlayPause = music::togglePlay,
                        onPrevious = music::previous,
                        onNext = music::next,
                        onStop = music::stop,
                        onSeekBy = music::seekBy,
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded && state.hasMedia,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                // Regra do Bruno (igual no PC): a tocar, fechar minimiza para o minileitor;
                // em pausa, fechar fecha a música (a sessão fica gravada para «Retomar»).
                // A tocar no Chromecast nunca se para ao sair: fica o minileitor com os comandos.
                val close = {
                    if (!state.isPlaying && !state.playWhenReady && !state.casting) music.stop()
                    music.setExpanded(false)
                }
                BackHandler { close() }
                NowPlayingScreen(state = state, music = music, onClose = close)
            }
        }
    }
}

/**
 * Minileitor em baixo, com as cores do Teldra do PC: capa, título, e Anterior /
 * Tocar-Pausa (azul) / Seguinte. Deslizar para o lado para a música e fecha-o.
 */
@Composable
private fun MiniPlayer(
    title: String,
    subtitle: String,
    artwork: Bitmap?,
    fileId: String?,
    isPlaying: Boolean,
    /** On the TV there is no Stop: it would be the same as «Parar a transmissão». */
    casting: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onSeekBy: (Long) -> Unit = {},
) {
    val rewind = rememberHoldRepeat { onSeekBy(-HOLD_SEEK_MS) }
    val forward = rememberHoldRepeat { onSeekBy(HOLD_SEEK_MS) }
    var drag by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(drag, label = "minileitor")
    val swipeLabel = musicString(R.string.music_swipe_to_stop)
    Surface(color = TeldraColors.bg2, contentColor = TeldraColors.text, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(TeldraColors.border))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val threshold = constraints.maxWidth * 0.35f
                Column(
                    Modifier
                        .graphicsLayer {
                            translationX = shown
                            alpha = 1f - (abs(shown) / constraints.maxWidth).coerceIn(0f, 0.8f)
                        }
                        .semantics { stateDescription = swipeLabel }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (abs(drag) > threshold) onStop()
                                    drag = 0f
                                },
                                onDragCancel = { drag = 0f },
                            ) { change, amount -> change.consume(); drag += amount }
                        }
                ) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        color = TeldraColors.accent,
                        trackColor = TeldraColors.bg3,
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpen)
                            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    ) {
                        Cover(artwork, fileId, size = 44.dp, corner = 8.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (subtitle.isNotEmpty()) {
                                Text(subtitle, fontSize = 12.sp, color = TeldraColors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { rewind.tap(onPrevious) }, interactionSource = rewind.source) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = musicString(R.string.music_previous))
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(TeldraColors.accent2)
                                .border(BorderStroke(1.dp, TeldraColors.accent), RoundedCornerShape(9.dp))
                                .clickable(onClick = onPlayPause),
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = musicString(if (isPlaying) R.string.music_pause else R.string.music_play),
                                tint = Color.White,
                            )
                        }
                        if (!casting) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(TeldraColors.stop)
                                    .border(BorderStroke(1.dp, TeldraColors.stopBorder), RoundedCornerShape(9.dp))
                                    .clickable(onClick = onStop),
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = musicString(R.string.music_stop), tint = Color.White)
                            }
                        }
                        IconButton(onClick = { forward.tap(onNext) }, interactionSource = forward.source) {
                            Icon(Icons.Filled.SkipNext, contentDescription = musicString(R.string.music_next))
                        }
                    }
                }
            }
        }
    }
}

/** Capa: a embutida no ficheiro (lida pelo leitor), senão a miniatura do Teldra, senão o disco azul-roxo do PC. */
@Composable
internal fun Cover(artwork: Bitmap?, fileId: String?, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(corner)
    val base = modifier.size(size).clip(shape)
    if (artwork != null) {
        Image(artwork.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = base)
        return
    }
    Box(base.background(TeldraColors.disc), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(size / 2))
        if (fileId != null) {
            AsyncImage(model = ThumbnailModel(fileId), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun rememberArtwork(data: ByteArray?): Bitmap? = remember(data) {
    data?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
}

/** Cor média da capa (para o fundo do ecrã «A tocar»), sem precisar da biblioteca Palette. */
internal fun averageColor(bitmap: Bitmap): Color {
    val one = Bitmap.createScaledBitmap(bitmap, 1, 1, true)
    val argb = one.getPixel(0, 0)
    return Color(argb)
}

internal fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
