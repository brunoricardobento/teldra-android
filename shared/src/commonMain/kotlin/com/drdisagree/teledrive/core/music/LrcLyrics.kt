package com.drdisagree.teledrive.core.music

/**
 * Letras sincronizadas no formato .lrc (ficheiro com o mesmo nome da música, ao
 * lado dela, ou letra embutida SYLT/USLT já convertida para texto).
 *
 * Aceita várias marcas por linha («[00:12.00][01:30.50]Refrão»), o cabeçalho
 * [offset:±ms] e linhas sem marca (letra não sincronizada).
 */
class LrcLyrics private constructor(
    val lines: List<Line>,
    val synced: Boolean,
) {
    data class Line(val timeMs: Long, val text: String)

    /** Índice da linha a mostrar em [positionMs], ou -1 antes da primeira. */
    fun indexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0; var hi = lines.lastIndex; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    companion object {
        private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val TAG = Regex("""^\[([a-zA-Z]+):(.*)]$""")

        /** Caminho do .lrc que acompanha [audioPath]. */
        fun sidecarPath(audioPath: String): String = audioPath.substringBeforeLast('.') + ".lrc"

        fun parse(text: String): LrcLyrics {
            var offset = 0L
            val timed = ArrayList<Line>()
            val plain = ArrayList<String>()
            for (raw in text.removePrefix("﻿").lineSequence()) {
                val line = raw.trimEnd()
                if (line.isBlank()) continue
                val stamps = TIME.findAll(line).toList()
                if (stamps.isEmpty() || stamps.first().range.first != 0) {
                    val tag = TAG.matchEntire(line.trim())
                    if (tag != null) {
                        if (tag.groupValues[1].equals("offset", true)) offset = tag.groupValues[2].trim().toLongOrNull() ?: 0L
                        continue
                    }
                    plain += line.trim()
                    continue
                }
                var end = 0
                for (m in stamps) { if (m.range.first == end) end = m.range.last + 1 else break }
                val content = line.substring(end).trim()
                for (m in stamps) {
                    if (m.range.last >= end) break
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val frac = m.groupValues[3]
                    val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
                    timed += Line(min * 60_000 + sec * 1000 + ms, content)
                }
            }
            return if (timed.isNotEmpty()) {
                // offset positivo = a letra aparece mais cedo (convenção do formato)
                LrcLyrics(timed.map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) }.sortedBy { it.timeMs }, true)
            } else {
                LrcLyrics(plain.map { Line(0, it) }, false)
            }
        }
    }
}
