package com.drdisagree.teledrive.core.music

import kotlin.math.pow
import kotlinx.serialization.Serializable

/** Preferências do leitor de música (gravadas nas definições da app). */
@Serializable
data class MusicSettings(
    /** Transição suave entre músicas, em segundos (0 = desligada). */
    val crossfadeSec: Int = 0,
    /** Sem pausa entre faixas do mesmo álbum (desliga o crossfade nesses casos). */
    val gaplessAlbums: Boolean = true,
    /** Volume nivelado pelo ReplayGain das etiquetas. */
    val normalizeVolume: Boolean = false,
    /** Carregar a música seguinte antes do fim da atual, para não haver cortes. */
    val preloadNext: Boolean = true,
    /** «Disponível offline»: só descarregar em Wi-Fi. */
    val offlineWifiOnly: Boolean = true,
    /** «Disponível offline»: espaço máximo no telemóvel, em MB. */
    val offlineLimitMb: Int = 4096,
    /** Fundo do ecrã «A tocar» com a cor da capa. */
    val coverColorBackground: Boolean = true,
    /** Músicas que nunca entram no aleatório. */
    val shuffleExcluded: Set<String> = emptySet(),
) {
    val crossfadeMs: Long get() = crossfadeSec.coerceIn(0, MAX_CROSSFADE_SEC) * 1000L

    /** Duração da transição entre [from] e [to], tendo em conta álbuns sem pausas. */
    fun transitionMs(from: MusicTrack?, to: MusicTrack?): Long {
        if (from == null || to == null) return 0L
        val sameAlbum = from.album != null && from.album == to.album && from.folder == to.folder &&
            (to.trackNumber ?: 0) == (from.trackNumber ?: -2) + 1
        return if (gaplessAlbums && sameAlbum) 0L else crossfadeMs
    }

    /** Fator de volume (0..1) para o ReplayGain; nunca aumenta para lá de 1 (evita distorção). */
    fun gainFactor(track: MusicTrack): Float {
        if (!normalizeVolume) return 1f
        val db = track.replayGainDb ?: return 1f
        val f = 10.0.pow(db / 20.0).toFloat()
        return f.coerceIn(0.05f, 1f)
    }

    companion object { const val MAX_CROSSFADE_SEC = 12 }
}
