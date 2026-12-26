package com.drdisagree.teledrive.core.dlna

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class DlnaState { LOADING, PLAYING, PAUSED, ENDED, FAILED }

data class DlnaStatus(
    val state: DlnaState = DlnaState.LOADING,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** A TV recebeu o vídeo e não arranca: o mais certo é estar a pedir autorização no ecrã. */
    val checkTv: Boolean = false,
    val error: String? = null,
)

/**
 * Um vídeo numa TV DLNA, do envio ao fim. A Samsung só reproduz depois de se aceitar o
 * telemóvel no ecrã dela; até lá responde 705 ao Play, ou fica parada ou «em transição».
 * Por isso repete-se o Play durante algum tempo, em vez de dar logo erro.
 *
 * [scope] tem de correr fora do fio do ecrã (os comandos bloqueiam).
 */
class DlnaPlayer(
    private val client: DlnaClient,
    private val scope: CoroutineScope,
    private val pollMs: Long = 1000,
    private val retryMs: Long = 4000,
    private val checkTvMs: Long = 8000,
    private val giveUpMs: Long = 120_000,
) {
    private val _status = MutableStateFlow(DlnaStatus())
    val status: StateFlow<DlnaStatus> = _status.asStateFlow()

    private var job: Job? = null
    @Volatile private var holdPositionUntil = 0L

    private fun now() = System.nanoTime() / 1_000_000

    @Synchronized
    fun load(item: DlnaItem, startMs: Long) {
        val before = job
        before?.cancel()
        _status.value = DlnaStatus(positionMs = startMs)
        job = scope.launch {
            before?.join()
            _status.value = DlnaStatus(positionMs = startMs)
            try {
                run(item, startMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                fail(e.message)
            }
        }
    }

    private fun fail(message: String?) = _status.update { it.copy(state = DlnaState.FAILED, error = message) }

    private suspend fun run(item: DlnaItem, startMs: Long) {
        try { client.stop() } catch (_: DlnaError) { /* já estava parada */ }
        client.setUri(item)
        val startedAt = now()
        var lastPlay = startedAt - retryMs
        var stopped = true
        var played = false
        var seekTo = startMs.takeIf { it > 2000 }
        var silent = 0
        var stops = 0
        while (currentCoroutineContext().isActive) {
            if (!played && stopped && now() - lastPlay >= retryMs) {
                lastPlay = now()
                // 701 e 705: ainda não pode (à espera de autorização); tenta-se outra vez.
                try { client.play() } catch (e: DlnaError) { if (e.code != 701 && e.code != 705) throw e }
            }
            delay(pollMs)
            val state: String
            val at: Pair<Long, Long>
            try {
                state = client.transport()
                at = client.position()
                silent = 0
            } catch (e: IOException) {
                if (++silent >= 8) throw e
                continue
            }
            stopped = state == "STOPPED" || state == "NO_MEDIA_PRESENT"
            if (state == "PLAYING") {
                played = true
                seekTo?.let { ms ->
                    seekTo = null
                    holdPositionUntil = now() + 3000
                    try { client.seek(ms) } catch (_: DlnaError) { holdPositionUntil = 0L }
                }
            }
            if (played && stopped) {
                // Duas vezes seguidas: durante um salto a TV pode dizer «parada» por um instante.
                if (++stops >= 2) { _status.update { it.copy(state = DlnaState.ENDED, checkTv = false) }; return }
                continue
            }
            stops = 0
            val waited = now() - startedAt
            if (!played && waited >= giveUpMs) return _status.update { it.copy(state = DlnaState.FAILED, checkTv = true, error = null) }
            _status.update {
                it.copy(
                    state = when (state) {
                        "PLAYING" -> DlnaState.PLAYING
                        "PAUSED_PLAYBACK" -> DlnaState.PAUSED
                        else -> DlnaState.LOADING
                    },
                    positionMs = if (!played || now() < holdPositionUntil) it.positionMs else at.first,
                    durationMs = if (at.second > 0) at.second else it.durationMs,
                    checkTv = !played && waited >= checkTvMs,
                )
            }
        }
    }

    private fun command(block: () -> Unit) { scope.launch { try { block() } catch (_: IOException) { /* a leitura do estado mostra o que ficou */ } } }

    fun togglePlay() {
        val playing = _status.value.state == DlnaState.PLAYING
        command { if (playing) client.pause() else client.play() }
    }

    fun seek(ms: Long) {
        holdPositionUntil = now() + 2000
        _status.update { it.copy(positionMs = ms) }
        command { client.seek(ms) }
    }

    fun changeVolume(delta: Int) = command { client.changeVolume(delta) }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        command { client.stop() }
    }
}
