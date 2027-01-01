package com.drdisagree.teledrive.core.music

import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultCastPlayerTransferCallback
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlayerTransferState
import androidx.media3.common.util.UnstableApi

/**
 * O Chromecast recusa mensagens com mais de 512 KB (relatório do Bruno, 12/12: a app caía
 * ao ligar a TV com uma fila grande de músicas). Para a TV vai só uma janela da fila à
 * volta da atual; o resto fica no telemóvel.
 */
@UnstableApi
object CastQueueWindow {
    const val BEFORE = 10
    const val AFTER = 40

    /** A janela de [items] à volta de [index]: (itens, novo índice). */
    fun <T> window(items: List<T>, index: Int, before: Int = BEFORE, after: Int = AFTER): Pair<List<T>, Int> {
        if (items.size <= before + after + 1) return items to index
        val i = index.coerceIn(0, items.lastIndex)
        val from = (i - before).coerceAtLeast(0)
        val to = (i + after + 1).coerceAtMost(items.size)
        return items.subList(from, to) to (i - from)
    }

    /** Ao passar para a TV, só a janela; ao voltar para o telemóvel, tudo como está. */
    val transfer = CastPlayer.TransferCallback { source, target ->
        val toTv = runCatching { target.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false) ||
            target is androidx.media3.cast.RemoteCastPlayer
        if (!toTv) {
            // A film or a photo of another screen: the phone's music player has nothing to do with it.
            if (PlayerTransferState.fromPlayer(source).mediaItems.any { isFromTv(it.mediaId) }) return@TransferCallback
            DefaultCastPlayerTransferCallback().transferState(source, target)
            return@TransferCallback
        }
        val state = PlayerTransferState.fromPlayer(source)
        val all = state.mediaItems.filter { it.localConfiguration != null }
        if (all.isEmpty()) return@TransferCallback
        var before = BEFORE
        var after = AFTER
        while (true) {
            val (items, index) = window(all, state.currentMediaItemIndex.coerceAtLeast(0), before, after)
            try {
                state.buildUpon().setMediaItems(items).setCurrentMediaItemIndex(index).build().setToPlayer(target)
                return@TransferCallback
            } catch (e: IllegalArgumentException) {
                android.util.Log.w("TeldraCast", "fila grande demais para a TV (${items.size}): ${e.message}")
                if (before + after <= 1) return@TransferCallback
                before /= 2; after /= 2
            }
        }
    }
}

/** Para a TV, mandar tocar uma lista grande manda só a janela (e nunca deixa a app cair). */
@UnstableApi
internal fun Player.isRemote(): Boolean =
    runCatching { deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE }.getOrDefault(false)

@UnstableApi
internal fun windowedSet(items: List<MediaItem>, startIndex: Int, startPositionMs: Long, set: (List<MediaItem>, Int, Long) -> Unit) {
    var before = CastQueueWindow.BEFORE
    var after = CastQueueWindow.AFTER
    while (true) {
        val (w, i) = CastQueueWindow.window(items, if (startIndex == C.INDEX_UNSET) 0 else startIndex, before, after)
        try { set(w, i, startPositionMs); return } catch (e: IllegalArgumentException) {
            android.util.Log.w("TeldraCast", "lista grande demais para a TV (${w.size}): ${e.message}")
            if (before + after <= 1) return
            before /= 2; after /= 2
        }
    }
}
