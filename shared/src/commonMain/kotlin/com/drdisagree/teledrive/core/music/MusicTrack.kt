package com.drdisagree.teledrive.core.music

import kotlinx.serialization.Serializable

/**
 * Uma música do disco (Telegram ou, mais tarde, Drive), vista pelo leitor do Teldra.
 *
 * [id] é o identificador estável do ficheiro no índice local; [path] é o caminho
 * dentro do disco («/Música/Álbum/01 Faixa.mp3»), usado pelas listas .m3u8 e para
 * encontrar o .lrc ao lado. As etiquetas vêm do próprio ficheiro e podem faltar.
 */
@Serializable
data class MusicTrack(
    val id: String,
    val path: String,
    val title: String = fileTitle(path),
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    /** Ganho ReplayGain da faixa em dB, quando as etiquetas o trazem. */
    val replayGainDb: Float? = null,
) {
    /** Pasta do ficheiro, sem barra final («/Música/Álbum»). */
    val folder: String get() = path.substringBeforeLast('/', "")

    /** Artista usado para agrupar: o do álbum quando existe, senão o da faixa. */
    val groupArtist: String? get() = (albumArtist ?: artist)?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        fun fileTitle(path: String): String =
            path.substringAfterLast('/').substringBeforeLast('.').ifBlank { path }

        val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "ape", "alac", "aiff", "aif", "mka"
        )

        fun isAudio(path: String): Boolean =
            path.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
    }
}

enum class RepeatMode { OFF, ALL, ONE }
