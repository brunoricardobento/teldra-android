package com.drdisagree.teledrive.core.video

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Legendas escolhidas à mão para cada vídeo (de outra pasta com outro nome, ou do
 * telemóvel) e o atraso das legendas. Servem o leitor do telemóvel, o VLC e o
 * Chromecast ao mesmo tempo. Ficam até a app fechar.
 */
object VideoSubtitleChoices {
    private val added = ConcurrentHashMap<String, List<SidecarSubtitle>>()
    private val delays = ConcurrentHashMap<String, Long>()
    private val localUris = ConcurrentHashMap<String, Uri>()
    private val counter = AtomicInteger()

    private val _versions = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Muda quando se junta uma legenda ou se acerta o atraso de um vídeo (id → versão). */
    val versions: StateFlow<Map<String, Int>> = _versions.asStateFlow()

    fun added(videoId: String): List<SidecarSubtitle> = added[videoId].orEmpty()
    fun delayMs(videoId: String): Long = delays[videoId] ?: 0L
    fun localUri(subtitleId: String): Uri? = localUris[subtitleId]
    fun isLocal(subtitleId: String): Boolean = subtitleId.startsWith(LOCAL_PREFIX)

    /** Junta uma legenda (passa a ser a primeira, a que se mostra). */
    fun add(videoId: String, subtitle: SidecarSubtitle) {
        added[videoId] = listOf(subtitle) + added(videoId).filter { it.fileId != subtitle.fileId }
        bump(videoId)
    }

    /** Legenda escolhida no telemóvel (seletor de ficheiros do Android). */
    fun addLocal(context: Context, videoId: String, uri: Uri): SidecarSubtitle? {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "legenda.srt"
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = SidecarSubtitles.MIME[ext] ?: return null
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val id = "$LOCAL_PREFIX${counter.incrementAndGet()}"
        localUris[id] = uri
        val sub = SidecarSubtitle(id, name, mime, null, name.substringBeforeLast('.'))
        add(videoId, sub)
        return sub
    }

    fun setDelay(videoId: String, ms: Long) {
        if (delayMs(videoId) == ms) return
        if (ms == 0L) delays.remove(videoId) else delays[videoId] = ms
        bump(videoId)
    }

    private fun bump(videoId: String) = _versions.update { it + (videoId to ((it[videoId] ?: 0) + 1)) }

    const val LOCAL_PREFIX = "local~"
}

/**
 * Atrasa (ou adianta, com valor negativo) as horas das deixas de uma legenda WebVTT.
 * Só mexe nas linhas «00:01:02.345 --> 00:01:04.000»; o texto fica igual.
 */
fun shiftWebVtt(vtt: String, delayMs: Long): String {
    if (delayMs == 0L) return vtt
    val time = Regex("(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})\\.(\\d{3})")
    return vtt.lineSequence().joinToString("\n") { line ->
        if (!line.contains("-->")) line
        else time.replace(line) { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val ms = ((h * 60 + m.groupValues[2].toLong()) * 60 + m.groupValues[3].toLong()) * 1000 + m.groupValues[4].toLong()
            val t = (ms + delayMs).coerceAtLeast(0)
            "%02d:%02d:%02d.%03d".format(t / 3_600_000, (t / 60_000) % 60, (t / 1000) % 60, t % 1000)
        }
    }
}
