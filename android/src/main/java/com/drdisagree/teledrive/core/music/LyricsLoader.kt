package com.drdisagree.teledrive.core.music

import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.domain.repository.FileRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * Procura a letra de uma música: um .lrc com o mesmo nome na mesma pasta do disco
 * (ex.: «01 Faixa.mp3» → «01 Faixa.lrc»). Sem serviços de letras externos.
 * Guarda em memória as já lidas (e as que não existem) durante a sessão.
 */
class LyricsLoader(
    private val fileRepository: FileRepository,
    private val mediaSourceFactory: MediaSourceFactory,
) {
    private val cache = ConcurrentHashMap<String, LrcLyrics?>()
    private val none = LrcLyrics.parse("")

    suspend fun load(track: MusicTrack): LrcLyrics? {
        cache[track.id]?.let { return it.takeIf { l -> l.lines.isNotEmpty() } }
        val result = runCatching { find(track) }.getOrNull()
        cache[track.id] = result ?: none
        return result
    }

    /** Há um .lrc com o mesmo nome na pasta da música (sem o descarregar). */
    suspend fun hasLrc(track: MusicTrack): Boolean = runCatching {
        cache[track.id]?.let { return it.lines.isNotEmpty() }
        val audio = fileRepository.getFile(track.id) ?: return false
        fileRepository.fileIdsNamed(audio.folderId, audio.name.substringBeforeLast('.') + ".lrc").isNotEmpty()
    }.getOrDefault(false)

    private suspend fun find(track: MusicTrack): LrcLyrics? {
        val audio = fileRepository.getFile(track.id) ?: return null
        val lrcName = audio.name.substringBeforeLast('.') + ".lrc"
        val lrcId = fileRepository.fileIdsNamed(audio.folderId, lrcName).firstOrNull() ?: return null
        val lrc = fileRepository.getFile(lrcId) ?: return null
        if (lrc.sizeBytes > MAX_BYTES) return null
        val bytes = lrc.localPath?.let { java.io.File(it).takeIf { f -> f.canRead() }?.readBytes() }
            ?: mediaSourceFactory.sourceFor(lrc)?.use { src -> readAll(src) }
            ?: return null
        val text = decode(bytes)
        return LrcLyrics.parse(text).takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun readAll(src: com.drdisagree.teledrive.core.media.MediaByteSource): ByteArray {
        val size = src.size().coerceAtMost(MAX_BYTES)
        val out = java.io.ByteArrayOutputStream(size.toInt())
        var pos = 0L
        while (pos < size) {
            val chunk = src.read(pos, (size - pos).coerceAtMost(64 * 1024L).toInt())
            if (chunk.isEmpty()) break
            out.write(chunk)
            pos += chunk.size
        }
        return out.toByteArray()
    }

    /** UTF-8 (com ou sem BOM) ou, se não for válido, Windows-1252 (ficheiros antigos). */
    private fun decode(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
        return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { String(bytes, charset("windows-1252")) }
    }

    private companion object { const val MAX_BYTES = 512 * 1024L }
}
