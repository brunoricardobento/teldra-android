package com.drdisagree.teledrive.core.video

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.drdisagree.teledrive.core.music.MusicDataSourceFactory
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.repository.FileRepository
import kotlinx.coroutines.flow.first

/** Uma legenda em ficheiro à parte, ao lado do vídeo («Filme.srt», «Filme.pt.srt»). */
data class SidecarSubtitle(
    val fileId: String,
    val name: String,
    val mimeType: String,
    val language: String?,
    val label: String,
)

/**
 * Procura as legendas que estão na mesma pasta do vídeo com o mesmo nome:
 * «Filme.mkv» → «Filme.srt», «Filme.pt.srt», «Filme.en.vtt», «Filme.Português.ass»…
 * (o mesmo que o Teldra do PC e o VLC fazem).
 */
class SidecarSubtitles(private val fileRepository: FileRepository) {

    /**
     * As legendas a carregar com o vídeo (regra igual no PC e no Android): as escolhidas
     * à mão ([VideoSubtitleChoices]) e, se na pasta do vídeo houver UMA só legenda, essa,
     * seja qual for o nome. Com duas ou mais, nenhuma entra sozinha: escolhe-se no menu.
     */
    suspend fun find(videoId: String): List<SidecarSubtitle> {
        val chosen = VideoSubtitleChoices.added(videoId)
        val folder = inFolder(videoId)
        val auto = if (folder.size == 1) folder.map { f -> findSameName(videoId).firstOrNull { it.fileId == f.fileId } ?: f } else emptyList()
        return chosen + auto.filter { s -> chosen.none { it.fileId == s.fileId } }
    }

    /** Todas as legendas da pasta do vídeo, com qualquer nome (para escolher à mão). */
    suspend fun inFolder(videoId: String): List<SidecarSubtitle> = runCatching {
        val video = fileRepository.getFile(videoId) ?: return emptyList()
        fileRepository.observeFiles(FileQuerySpec(folderId = video.folderId, filterByFolder = true)).first()
            .mapNotNull { f ->
                val ext = f.name.substringAfterLast('.', "").lowercase()
                val mime = MIME[ext] ?: return@mapNotNull null
                SidecarSubtitle(f.id, f.name, mime, null, f.name.substringBeforeLast('.'))
            }
            .sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    private suspend fun findSameName(videoId: String): List<SidecarSubtitle> = runCatching {
        val video = fileRepository.getFile(videoId) ?: return emptyList()
        val base = video.name.substringBeforeLast('.')
        val siblings = fileRepository.observeFiles(
            FileQuerySpec(folderId = video.folderId, filterByFolder = true, nameQuery = base)
        ).first()
        siblings.mapNotNull { f -> match(base, f) }
            .sortedWith(compareBy({ it.language == null }, { it.label }))
    }.getOrDefault(emptyList())

    private fun match(base: String, f: DriveFile): SidecarSubtitle? {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        val mime = MIME[ext] ?: return null
        if (!f.name.startsWith(base, ignoreCase = true)) return null
        val middle = f.name.substring(base.length, f.name.length - ext.length - 1).trim('.', ' ', '_', '-')
        if (middle.contains('.') && middle.length > 20) return null
        val lang = middle.takeIf { it.isNotEmpty() }?.let(::languageOf)
        val label = when {
            middle.isEmpty() -> ext.uppercase()
            else -> middle
        }
        return SidecarSubtitle(f.id, f.name, mime, lang, label)
    }

    /** «pt», «pt-PT», «por», «portugues» → código de língua; senão null. */
    private fun languageOf(tag: String): String? {
        val t = tag.lowercase().substringAfterLast('.')
        return when {
            t.length == 2 && t.all(Char::isLetter) -> t
            t.matches(Regex("[a-z]{2}[-_][a-z]{2}")) -> t.replace('_', '-')
            t in NAMES -> NAMES[t]
            else -> null
        }
    }

    companion object {
        val MIME = mapOf(
            "srt" to MimeTypes.APPLICATION_SUBRIP,
            "vtt" to MimeTypes.TEXT_VTT,
            "webvtt" to MimeTypes.TEXT_VTT,
            "ass" to MimeTypes.TEXT_SSA,
            "ssa" to MimeTypes.TEXT_SSA,
            "ttml" to MimeTypes.APPLICATION_TTML,
        )
        private val NAMES = mapOf(
            "por" to "pt", "portugues" to "pt", "português" to "pt", "portuguese" to "pt", "pt-br" to "pt-BR",
            "eng" to "en", "english" to "en", "ingles" to "en", "inglês" to "en",
            "spa" to "es", "espanol" to "es", "español" to "es", "spanish" to "es",
            "fre" to "fr", "fra" to "fr", "french" to "fr", "frances" to "fr",
            "ger" to "de", "deu" to "de", "german" to "de", "ita" to "it", "italian" to "it",
        )
    }
}

/** As legendas como SubtitleConfiguration do Media3 (lidas pela fonte do leitor de música). */
@UnstableApi
fun List<SidecarSubtitle>.toSubtitleConfigurations(
    delayMs: Long = 0L,
    /** Endereço da legenda já em WebVTT com o atraso (servidor local); null = sem atraso. */
    delayedUrl: ((SidecarSubtitle, Long) -> String?)? = null,
): List<MediaItem.SubtitleConfiguration> =
    mapIndexed { i, s ->
        val text = s.name.endsWith(".srt", true) || s.name.endsWith(".vtt", true)
        val delayed = if (delayMs != 0L && text) delayedUrl?.invoke(s, delayMs) else null
        val uri = when {
            delayed != null -> Uri.parse(delayed)
            VideoSubtitleChoices.isLocal(s.fileId) -> VideoSubtitleChoices.localUri(s.fileId) ?: MusicDataSourceFactory.uriFor(s.fileId)
            else -> MusicDataSourceFactory.uriFor(s.fileId)
        }
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setId("${s.fileId}#$delayMs")
            .setMimeType(if (delayed != null) MimeTypes.TEXT_VTT else s.mimeType)
            .setLanguage(s.language)
            .setLabel(s.label)
            .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
            .build()
    }

/**
 * Fonte que escolhe pelo esquema do URI: «telegram://» vai para a fonte do vídeo
 * (Telegram em partes, cifrado ou não) e o resto (legendas «teldra-music://»,
 * ficheiros locais) para [other].
 */
@UnstableApi
class RoutingDataSourceFactory(
    private val telegram: DataSource.Factory?,
    private val other: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = Routing()

    private inner class Routing : DataSource {
        private val listeners = ArrayList<TransferListener>()
        private var current: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            listeners += transferListener
        }

        override fun open(dataSpec: DataSpec): Long {
            val factory = if (dataSpec.uri.scheme == "telegram" && telegram != null) telegram else other
            val source = factory.createDataSource()
            listeners.forEach(source::addTransferListener)
            current = source
            return source.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = current?.uri

        override fun close() {
            try { current?.close() } finally { current = null }
        }
    }
}
