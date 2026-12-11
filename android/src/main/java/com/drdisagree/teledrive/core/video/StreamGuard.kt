package com.drdisagree.teledrive.core.video

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/**
 * Teldra: vídeos pesados para a ligação ao Telegram.
 *
 * - Mede quantos segundos de vídeo chegam por segundo (e daí a velocidade em MB/s,
 *   guardada para o próximo vídeo).
 * - Antes de começar, se o vídeo precisar de mais do que a última velocidade medida,
 *   avisa uma vez.
 * - A tocar, se a descarga não acompanhar e o que está guardado à frente estiver a
 *   acabar, pausa sozinho («A carregar… X%») e retoma com ~60 s guardados (menos se a
 *   ligação já estiver a recuperar). «Continuar já» desliga isto para este vídeo.
 * - Se parar duas vezes, sugere uma vez por ficheiro a versão leve (no Teldra do PC).
 */
@Stable
class StreamGuardState {
    var loading by mutableStateOf(false)
    var percent by mutableIntStateOf(0)
    /** Aviso antes de começar: (MB/s precisos, MB/s medidos). */
    var warning by mutableStateOf<Pair<Float, Float>?>(null)
    var suggestLight by mutableStateOf(false)
    internal var disabled = false
    internal var resumeNow: (() -> Unit)? = null

    /** «Continuar já»: retoma e não volta a pausar sozinho neste vídeo. */
    fun continueNow() {
        disabled = true
        loading = false
        resumeNow?.invoke()
    }
}

object StreamSpeed {
    private const val PREFS = "teldra_streaming"

    fun load(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("bytes_s", 0L)

    fun save(context: Context, bytesPerSecond: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("bytes_s", bytesPerSecond).apply()
    }

    /** true na primeira vez para este ficheiro (a sugestão da versão leve aparece uma vez). */
    fun firstSuggestion(context: Context, fileId: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val done = prefs.getStringSet("sugeridos", emptySet()).orEmpty()
        if (fileId in done) return false
        prefs.edit().putStringSet("sugeridos", (done + fileId).toList().takeLast(500).toSet()).apply()
        return true
    }
}

private const val TARGET_MS = 60_000L
private const val SHORT_TARGET_MS = 12_000L
private const val LOW_MS = 6_000L

@Composable
fun rememberStreamGuard(
    player: Player?,
    fileId: String,
    sizeBytes: Long,
    streamed: Boolean,
    active: Boolean,
    maxBufferBytes: Long,
): StreamGuardState {
    val context = LocalContext.current
    val state = remember(fileId) { StreamGuardState() }
    LaunchedEffect(player, streamed, active, sizeBytes) {
        val p = player ?: return@LaunchedEffect
        if (!streamed || !active || sizeBytes <= 0) return@LaunchedEffect
        state.resumeNow = { p.play() }
        var warned = false
        var wasReady = false
        var stalls = 0
        // Janela de medição: (relógio, posição guardada até onde).
        var sampleAt = 0L
        var sampleBuffered = -1L
        var fill = -1.0               // segundos de vídeo que chegam por segundo
        var lastSaved = 0L
        var pausedByUs = false
        while (true) {
            delay(500)
            val duration = p.duration
            if (duration == C.TIME_UNSET || duration <= 0) continue
            val bytesPerSecond = sizeBytes * 1000.0 / duration          // o que o vídeo gasta
            val now = System.currentTimeMillis()
            val pos = p.currentPosition
            val buffered = p.bufferedPosition
            val ahead = (buffered - pos).coerceAtLeast(0)
            val remaining = (duration - pos).coerceAtLeast(0)
            if (p.playbackState == Player.STATE_READY) wasReady = true

            if (!warned) {
                warned = true
                val known = StreamSpeed.load(context)
                if (known > 0 && bytesPerSecond > known * 0.95) {
                    state.warning = (bytesPerSecond / 1_048_576).toFloat() to (known / 1_048_576f)
                }
            }

            // Medição: só enquanto carrega e não está no teto do buffer.
            val capMs = (maxBufferBytes * 0.9 / bytesPerSecond * 1000).toLong()
            if (p.isLoading && ahead < capMs - 2_000 && buffered < duration - 500) {
                if (sampleBuffered < 0) { sampleAt = now; sampleBuffered = buffered }
                else if (now - sampleAt >= 4_000) {
                    val gained = (buffered - sampleBuffered).coerceAtLeast(0)
                    val f = gained.toDouble() / (now - sampleAt)
                    fill = if (fill < 0) f else fill * 0.6 + f * 0.4
                    sampleAt = now; sampleBuffered = buffered
                    if (now - lastSaved > 10_000) {
                        lastSaved = now
                        StreamSpeed.save(context, (fill * bytesPerSecond).toLong())
                    }
                }
            } else {
                sampleBuffered = -1L
            }

            val target = minOf(
                if (fill >= 1.2) SHORT_TARGET_MS else TARGET_MS,
                capMs.coerceAtLeast(SHORT_TARGET_MS),
                remaining
            ).coerceAtLeast(1)

            if (state.loading) {
                // Carregou-se em Play à mão: conta como «Continuar já».
                if (p.playWhenReady && !pausedByUs) { state.continueNow(); continue }
                pausedByUs = false
                state.percent = (ahead * 100 / target).toInt().coerceIn(0, 100)
                if (ahead >= target || buffered >= duration - 500) {
                    state.loading = false
                    p.play()
                }
                continue
            }
            if (state.disabled || !p.playWhenReady) continue
            val rebuffering = wasReady && p.playbackState == Player.STATE_BUFFERING
            val draining = fill in 0.0..0.95 && ahead < LOW_MS && remaining > ahead + 1_000
            if (rebuffering || draining) {
                stalls++
                pausedByUs = true
                p.pause()
                state.percent = (ahead * 100 / target).toInt().coerceIn(0, 100)
                state.loading = true
                if (stalls >= 2 && StreamSpeed.firstSuggestion(context, fileId)) state.suggestLight = true
            }
        }
    }
    return state
}
