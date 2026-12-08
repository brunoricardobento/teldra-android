package com.drdisagree.teledrive.presentation.music

import android.graphics.Bitmap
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
    val showMini = state.hasMedia && !locked
    val expanded = expandedRequested && !locked
    LaunchedEffect(Unit) { music.connect() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .then(if (showMini) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)
            ) { content() }
            if (showMini) {
                MiniPlayer(
                    title = state.current?.title.orEmpty(),
                    subtitle = state.current?.subtitle().orEmpty(),
                    artwork = rememberArtwork(state.artworkData),
                    fileId = state.current?.id,
                    isPlaying = state.isPlaying,
                    progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f,
                    onOpen = { music.setExpanded(true) },
                    onPlayPause = music::togglePlay,
                    onNext = music::next,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded && state.hasMedia,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            BackHandler { music.setExpanded(false) }
            NowPlayingScreen(state = state, music = music, onClose = { music.setExpanded(false) })
        }
    }
}

@Composable
private fun MiniPlayer(
    title: String,
    subtitle: String,
    artwork: Bitmap?,
    fileId: String?,
    isPlaying: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Cover(artwork, fileId, size = 44.dp, corner = 8.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onPlayPause) {
                    Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (isPlaying) "Pausa" else "Tocar")
                }
                IconButton(onClick = onNext) { Icon(Icons.Filled.SkipNext, contentDescription = "Seguinte") }
            }
        }
    }
}

/** Capa: a embutida no ficheiro (lida pelo leitor), senão a miniatura do Teldra, senão uma nota. */
@Composable
internal fun Cover(artwork: Bitmap?, fileId: String?, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(corner)
    val base = modifier.size(size).clip(shape)
    when {
        artwork != null -> Image(artwork.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = base)
        fileId != null -> Box(base.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
            AsyncImage(model = ThumbnailModel(fileId), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        else -> Box(base.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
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
