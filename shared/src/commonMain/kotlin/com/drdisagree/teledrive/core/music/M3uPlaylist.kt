package com.drdisagree.teledrive.core.music

/**
 * Listas de reprodução guardadas como ficheiros .m3u8 no próprio disco, para serem
 * as mesmas no telemóvel e no Teldra do PC (e abrirem no VLC, foobar2000, etc.).
 *
 * Os caminhos são gravados relativos à pasta da lista, com «/», em UTF-8.
 */
object M3uPlaylist {

    data class Entry(val path: String, val title: String? = null, val durationSec: Int? = null)

    fun write(playlistPath: String, tracks: List<MusicTrack>): String = buildString {
        append("#EXTM3U\n")
        val base = playlistPath.substringBeforeLast('/', "")
        for (t in tracks) {
            val secs = t.durationMs?.let { (it / 1000).toInt() } ?: -1
            val label = listOfNotNull(t.artist?.takeIf { it.isNotBlank() }, t.title).joinToString(" - ")
            append("#EXTINF:").append(secs).append(',').append(label.replace('\n', ' ')).append('\n')
            append(relativize(base, t.path)).append('\n')
        }
    }

    fun parse(playlistPath: String, text: String): List<Entry> {
        val base = playlistPath.substringBeforeLast('/', "")
        val out = ArrayList<Entry>()
        var pendingTitle: String? = null
        var pendingDuration: Int? = null
        for (raw in text.removePrefix("﻿").lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val body = line.substring(8)
                    pendingDuration = body.substringBefore(',').trim().substringBefore(' ').toIntOrNull()?.takeIf { it >= 0 }
                    pendingTitle = body.substringAfter(',', "").trim().ifEmpty { null }
                }
                line.startsWith("#") -> Unit
                else -> {
                    out += Entry(resolve(base, decodeFileUrl(line)), pendingTitle, pendingDuration)
                    pendingTitle = null; pendingDuration = null
                }
            }
        }
        return out
    }

    /** Liga as entradas às músicas do índice; as que já não existem ficam de fora. */
    fun match(entries: List<Entry>, byPath: Map<String, MusicTrack>): List<MusicTrack> {
        val lower = byPath.mapKeys { it.key.lowercase() }
        return entries.mapNotNull { byPath[it.path] ?: lower[it.path.lowercase()] }
    }

    internal fun resolve(base: String, ref: String): String {
        val r = ref.replace('\\', '/')
        if (r.contains("://")) return r
        val parts = ArrayList<String>()
        if (!r.startsWith("/")) parts.addAll(base.split('/').filter { it.isNotEmpty() })
        for (seg in r.split('/')) when (seg) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts += seg
        }
        return "/" + parts.joinToString("/")
    }

    internal fun relativize(base: String, path: String): String {
        val b = base.split('/').filter { it.isNotEmpty() }
        val p = path.split('/').filter { it.isNotEmpty() }
        var common = 0
        while (common < b.size && common < p.size - 1 && b[common] == p[common]) common++
        return (List(b.size - common) { ".." } + p.drop(common)).joinToString("/")
    }

    private fun decodeFileUrl(s: String): String {
        if (!s.startsWith("file:", ignoreCase = true)) return s
        val noScheme = s.substringAfter(':').trimStart('/')
        return "/" + percentDecode(noScheme)
    }

    private fun percentDecode(s: String): String {
        val bytes = ArrayList<Byte>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 <= s.lastIndex) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { bytes += v.toByte(); i += 3; continue }
            }
            bytes.addAll(c.toString().encodeToByteArray().toList())
            i++
        }
        return bytes.toByteArray().decodeToString()
    }
}
