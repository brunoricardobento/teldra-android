package com.drdisagree.teledrive.core.music

import kotlinx.serialization.Serializable

/**
 * Posição guardada por ficheiro para áudios longos (audiolivros, podcasts, aulas):
 * ao voltar a abrir, continua onde ficou e com a mesma velocidade.
 * Músicas normais (curtas) recomeçam do início, como em qualquer leitor.
 */
@Serializable
data class ResumePositions(
    val entries: Map<String, Entry> = emptyMap(),
) {
    @Serializable
    data class Entry(val positionMs: Long, val speed: Float = 1f, val updatedAt: Long)

    fun startFor(track: MusicTrack): Long {
        val e = entries[track.id] ?: return 0L
        val d = track.durationMs ?: return e.positionMs
        // quase no fim = ouvido até ao fim: recomeça
        return if (d - e.positionMs < FINISHED_MARGIN_MS) 0L else e.positionMs
    }

    fun speedFor(track: MusicTrack): Float = entries[track.id]?.speed ?: 1f

    fun record(track: MusicTrack, positionMs: Long, speed: Float, nowMs: Long): ResumePositions {
        if (!isLong(track)) return this
        val next = entries + (track.id to Entry(positionMs, speed, nowMs))
        val trimmed = if (next.size <= MAX_ENTRIES) next
        else next.entries.sortedByDescending { it.value.updatedAt }.take(MAX_ENTRIES).associate { it.key to it.value }
        return copy(entries = trimmed)
    }

    companion object {
        const val LONG_AUDIO_MS = 20 * 60_000L
        const val FINISHED_MARGIN_MS = 30_000L
        const val MAX_ENTRIES = 500
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

        fun isLong(track: MusicTrack): Boolean = (track.durationMs ?: 0L) >= LONG_AUDIO_MS
    }
}
