package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/**
 * Os vídeos da pasta aberta como uma lista, à maneira do leitor de música:
 * Anterior / Seguinte (no ecrã, na notificação e nos auscultadores), Stop fecha
 * o leitor, e no fim de um vídeo passa ao seguinte.
 */
@Immutable
class VideoPlaylist(
    val position: Int,
    val total: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val previous: () -> Unit,
    val next: () -> Unit,
    val close: () -> Unit,
)

val LocalVideoPlaylist = compositionLocalOf<VideoPlaylist?> { null }
