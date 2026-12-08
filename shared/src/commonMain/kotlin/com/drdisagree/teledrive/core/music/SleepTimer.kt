package com.drdisagree.teledrive.core.music

/**
 * Temporizador para dormir: para ao fim de X minutos ou no fim da música atual,
 * baixando o volume devagar nos últimos [fadeMs].
 */
sealed interface SleepTimer {
    data object Off : SleepTimer
    data class At(val stopAtMs: Long, val fadeMs: Long = DEFAULT_FADE_MS) : SleepTimer
    data object EndOfTrack : SleepTimer

    companion object {
        const val DEFAULT_FADE_MS = 30_000L
        val PRESETS_MIN = listOf(5, 10, 15, 30, 45, 60, 90)

        fun inMinutes(nowMs: Long, minutes: Int) = At(nowMs + minutes * 60_000L)
    }
}

/** Volume (0..1) a aplicar agora; 0 quando já devia ter parado. */
fun SleepTimer.volumeAt(nowMs: Long, trackRemainingMs: Long?): Float = when (this) {
    SleepTimer.Off -> 1f
    is SleepTimer.At -> fade(stopAtMs - nowMs, fadeMs)
    SleepTimer.EndOfTrack -> trackRemainingMs?.let { fade(it, 10_000L) } ?: 1f
}

/** Verdadeiro quando o leitor deve parar agora. */
fun SleepTimer.shouldStop(nowMs: Long, trackEnded: Boolean): Boolean = when (this) {
    SleepTimer.Off -> false
    is SleepTimer.At -> nowMs >= stopAtMs
    SleepTimer.EndOfTrack -> trackEnded
}

private fun fade(remainingMs: Long, fadeMs: Long): Float = when {
    remainingMs <= 0 -> 0f
    remainingMs >= fadeMs -> 1f
    else -> remainingMs.toFloat() / fadeMs
}
