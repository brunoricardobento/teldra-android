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
    /** Na sugestão: codec exato («HEVC (H.265) · 10 bits · 1080p · MKV») e MP4 estimado. */
    var heavyFormat by mutableStateOf<String?>(null)
    var heavyEstimate by mutableStateOf<VideoEstimate?>(null)
    /** Depois de «Continuar já», não volta a pausar sozinho até esta hora (90 s, como no PC). */
    var cooldownUntil = 0L
    var resumeNow: (() -> Unit)? = null
    /** Stops the read-ahead that would resume the video by itself. */
    var cancel: (() -> Unit)? = null

    /** The user (or another app) paused: «A carregar…» must not start the video again. */
    fun cancelLoading() {
        if (!loading) return
        cancel?.invoke()
        loading = false
    }
    val coolingDown: Boolean get() = System.currentTimeMillis() < cooldownUntil

    /** «Continuar já»: retoma e não volta a pausar sozinho durante 90 s. */
    fun continueNow() {
        cooldownUntil = System.currentTimeMillis() + CONTINUE_COOLDOWN_MS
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

private const val LIGHT_BPS = 5e6

/** Tamanho aproximado da versão leve (H.264) feita no Teldra do PC; mesma base da conta do PC (conversao-video.js). */
data class VideoEstimate(val bytes: Long, val original: Long, val bigger: Boolean, val compressesBetter: Boolean)

object VideoFormatInfo {
    private val NAMES = mapOf(
        "hevc" to "HEVC (H.265)", "avc" to "H.264", "av01" to "AV1", "x-vnd.on2.vp9" to "VP9", "x-vnd.on2.vp8" to "VP8",
        "mp4v-es" to "Xvid/DivX", "mpeg2" to "MPEG-2", "3gpp" to "H.263", "wvc1" to "VC-1", "x-ms-wmv" to "WMV",
    )
    private val FACTOR = mapOf("hevc" to 1.25, "av01" to 1.4, "x-vnd.on2.vp9" to 1.2, "mp4v-es" to 0.85, "mpeg2" to 0.6, "3gpp" to 0.9, "wvc1" to 0.9, "x-ms-wmv" to 0.9)
    private val AUDIO_BPS = mapOf("mp4a-latm" to 160e3, "mpeg" to 192e3, "opus" to 128e3, "vorbis" to 160e3, "ac3" to 448e3, "eac3" to 640e3, "vnd.dts" to 1509e3, "true-hd" to 3000e3, "flac" to 900e3)
    private val BETTER = setOf("hevc", "av01", "x-vnd.on2.vp9")

    private fun key(mime: String?) = mime?.substringAfter('/')?.lowercase().orEmpty()

    fun describe(player: Player, fileName: String): String? {
        val exo = player as? androidx.media3.exoplayer.ExoPlayer ?: return null
        val v = exo.videoFormat ?: return null
        val k = key(v.sampleMimeType)
        val parts = mutableListOf(NAMES[k] ?: k.uppercase().ifEmpty { "?" })
        val bits = v.colorInfo?.lumaBitdepth ?: androidx.media3.common.Format.NO_VALUE
        if (bits != androidx.media3.common.Format.NO_VALUE && bits != 8) parts += "$bits bits"
        if (v.height > 0) parts += if (v.height >= 2000) "4K" else "${v.height}p"
        fileName.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 }?.let { parts += it.uppercase() }
        return parts.joinToString(" · ")
    }

    fun estimate(player: Player, sizeBytes: Long): VideoEstimate? {
        val exo = player as? androidx.media3.exoplayer.ExoPlayer ?: return null
        val v = exo.videoFormat ?: return null
        val d = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: return null
        if (sizeBytes <= 0) return null
        val k = key(v.sampleMimeType)
        val a = key(exo.audioFormat?.sampleMimeType)
        val audioOrig = if (a.isEmpty()) 0.0 else AUDIO_BPS[a] ?: 192e3
        val total = sizeBytes * 8 / d
        val imageOrig = maxOf(total * 0.3, total - audioOrig)
        val h = if (v.height > 0) v.height else 1080
        val cap = when { h <= 480 -> 2.5e6; h <= 720 -> 5e6; h <= 1080 -> 9e6; h <= 1440 -> 16e6; else -> 30e6 }
        // «🐢 Criar versão leve» do PC: H.264 a ~5 Mbps, no máximo 1080p (nunca mais do que o original).
        val image = minOf(imageOrig * (FACTOR[k] ?: 1.0), maxOf(cap, imageOrig), LIGHT_BPS)
        val audio = when { a.isEmpty() -> 0.0; a == "mp4a-latm" || a == "mpeg" -> AUDIO_BPS[a]!!; else -> 192e3 }
        val bytes = ((image + audio) * d / 8 * 1.01).toLong()
        return VideoEstimate(bytes, sizeBytes, bytes > sizeBytes * 1.05, k in BETTER)
    }
}

// Retoma com ~60 s guardados,
// «Continuar já» sem nova pausa durante 90 s.
const val TARGET_MS = 60_000L
private const val SHORT_TARGET_MS = 12_000L
const val CONTINUE_COOLDOWN_MS = 90_000L
/** Só pausa depois de o leitor estar parado à espera de dados este tempo (nunca por estimativa), como no PC. */
const val STALL_MS = 3_000L
/** Folga logo depois de abrir ou de saltar no vídeo (aí é normal esperar). */
const val STALL_GRACE_MS = 3_000L

/**
 * Engasgo a sério: a tocar (não pausado pelo utilizador), parado à espera de dados pelo
 * menos 3 s, fora dos 3 s de folga depois de abrir ou de saltar. O mesmo para o leitor,
 * o Chromecast e o VLC.
 */
class StallDetector {
    private companion object { const val MAX_TICK_MS = 2_500L }

    private var lastPos = -1L
    private var lastAt = 0L
    private var graceUntil = 0L
    private var since = 0L
    private var started = false

    fun reset() { lastPos = -1L; since = 0L; started = false; graceUntil = 0L }

    /** [waiting] = o leitor quer tocar mas está à espera de dados. Devolve true para pausar. */
    fun update(now: Long, positionMs: Long, waiting: Boolean, playing: Boolean): Boolean {
        // The app was asleep: that time was not spent waiting for data.
        if (lastAt > 0 && now - lastAt > MAX_TICK_MS) { since = 0L; graceUntil = now + STALL_GRACE_MS }
        if (playing && !started) { started = true; graceUntil = now + STALL_GRACE_MS }
        // Salto: a posição mudou mais do que o tempo que passou (com margem).
        if (lastPos >= 0 && kotlin.math.abs(positionMs - lastPos) > (now - lastAt) + 2_000) graceUntil = now + STALL_GRACE_MS
        lastPos = positionMs; lastAt = now
        if (!started || !waiting) { since = 0L; return false }
        if (since == 0L) since = maxOf(now, graceUntil)
        if (now - since >= STALL_MS) { since = 0L; return true }
        return false
    }

    /** Para quem não vê a posição a mudar (salto pedido pelo próprio ecrã). */
    fun seeked(now: Long) { graceUntil = now + STALL_GRACE_MS; since = 0L }
}

/**
 * A transmitir ou no VLC (o vídeo vem do servidor da rede local): lê ~60 s à frente
 * do ponto atual, para a cache do Telegram ficar com esse pedaço, e mostra a
 * percentagem. Devolve true se chegou ao fim (false se cancelado).
 */
suspend fun prefetchAhead(
    state: StreamGuardState,
    server: com.drdisagree.teledrive.core.music.CastStreamServer,
    fileId: String,
    positionMs: Long,
    durationMs: Long,
): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val size = server.sizeOf(fileId)
    if (size <= 0 || durationMs <= 0) return@withContext true
    val bytesPerMs = size.toDouble() / durationMs
    val start = (positionMs.coerceIn(0, durationMs) * bytesPerMs).toLong()
    val wanted = minOf((TARGET_MS * bytesPerMs).toLong(), size - start, 300L * 1024 * 1024)
    if (wanted <= 0) return@withContext true
    state.percent = 0
    val ctx = coroutineContext
    val read = server.prefetch(fileId, start, wanted) { done ->
        state.percent = (done * 100 / wanted).toInt().coerceIn(0, 100)
        ctx[kotlinx.coroutines.Job]?.isActive != false && state.loading
    }
    read >= wanted
}

@Composable
fun rememberStreamGuard(
    player: Player?,
    fileId: String,
    fileName: String,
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
        var wasReady = false
        var stalls = 0
        // Janela de medição: (relógio, posição guardada até onde).
        var sampleAt = 0L
        var sampleBuffered = -1L
        var fill = -1.0               // segundos de vídeo que chegam por segundo
        var lastSaved = 0L
        var pausedByUs = false
        val stall = StallDetector()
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

            // Sem avisos nem pausas por estimativa (pedido do Bruno): só quando o leitor está
            // mesmo parado à espera de dados.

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
            if (state.coolingDown || !p.playWhenReady) continue
            if (stall.update(now, pos, waiting = p.playbackState == Player.STATE_BUFFERING, playing = wasReady)) {
                stalls++
                pausedByUs = true
                p.pause()
                state.percent = (ahead * 100 / target).toInt().coerceIn(0, 100)
                state.loading = true
                if (stalls >= 2 && StreamSpeed.firstSuggestion(context, fileId)) {
                    state.heavyFormat = runCatching { VideoFormatInfo.describe(p, fileName) }.getOrNull()
                    state.heavyEstimate = runCatching { VideoFormatInfo.estimate(p, sizeBytes) }.getOrNull()
                    state.suggestLight = true
                }
            }
        }
    }
    return state
}
