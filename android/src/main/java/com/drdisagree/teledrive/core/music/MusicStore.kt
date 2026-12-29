package com.drdisagree.teledrive.core.music

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Tudo o que o leitor de música guarda no telemóvel, em JSON dentro de
 * files/musica/: definições, fila para retomar, posições de áudios longos e
 * histórico. Partilhado (Koin single) entre o serviço de reprodução e o ecrã.
 */
class MusicStore(context: Context) {

    private val dir = File(context.filesDir, "musica").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private val _settings = MutableStateFlow(read("definicoes.json", MusicSettings.serializer()) ?: MusicSettings())
    val settings: StateFlow<MusicSettings> = _settings.asStateFlow()

    private val _sleepTimer = MutableStateFlow<SleepTimer>(SleepTimer.Off)
    /** O temporizador não se grava: ao reabrir a app começa sempre desligado. */
    val sleepTimer: StateFlow<SleepTimer> = _sleepTimer.asStateFlow()

    var resume: ResumePositions = read("posicoes.json", ResumePositions.serializer()) ?: ResumePositions()
        private set

    private val _history = MutableStateFlow(read("historico.json", ListeningHistory.serializer()) ?: ListeningHistory())
    val history: StateFlow<ListeningHistory> = _history.asStateFlow()

    /** Etiquetas lidas de cada música quando tocou (artista, álbum…), para a biblioteca. */
    private val _tags = MutableStateFlow(read("etiquetas.json", TagCache.serializer())?.tracks ?: emptyMap())
    val tags: StateFlow<Map<String, MusicTrack>> = _tags.asStateFlow()

    fun rememberTags(track: MusicTrack) {
        if (track.artist == null && track.album == null && track.genre == null) return
        if (_tags.value[track.id] == track) return
        val next = _tags.value + (track.id to track)
        _tags.value = next
        write("etiquetas.json", TagCache.serializer(), TagCache(next))
    }

    fun updateSettings(change: (MusicSettings) -> MusicSettings) {
        val next = change(_settings.value)
        _settings.value = next
        write("definicoes.json", MusicSettings.serializer(), next)
    }

    fun setSleepTimer(timer: SleepTimer) { _sleepTimer.value = timer }

    /** Quantos ecrãs de vídeo com o botão de transmitir estão abertos (o vídeo tem prioridade no Chromecast). */
    private val _videoCastScreens = MutableStateFlow(0)
    val videoCastScreens: StateFlow<Int> = _videoCastScreens.asStateFlow()
    fun videoCastScreen(open: Boolean) = _videoCastScreens.update { (it + if (open) 1 else -1).coerceAtLeast(0) }
    fun resetVideoCastScreens() { _videoCastScreens.value = 0 }

    /** Outro modo (foto, vídeo, VLC) tomou a TV: o leitor de música larga o Chromecast. */
    val tvTaken = MutableStateFlow(false)

    /** A video opened over the music, which is now paused: the music player closes, and its card with it. */
    private val _videoTakesOver = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val videoTakesOver: kotlinx.coroutines.flow.SharedFlow<Unit> = _videoTakesOver
    fun videoTookOver() { _videoTakesOver.tryEmit(Unit) }

    /** O serviço da música tem o leitor (e o CastPlayer) montado. */
    val sessionLive = MutableStateFlow(false)

    /** Pedido para fechar os vídeos abertos (a música vai começar: vídeo e música não coexistem). */
    private val _closeVideos = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val closeVideos: kotlinx.coroutines.flow.SharedFlow<Unit> = _closeVideos
    fun requestCloseVideos() { _closeVideos.tryEmit(Unit) }

    /**
     * «Reproduzir neste aparelho»: o leitor de música toca só no telemóvel, mesmo com
     * a TV ligada (sem o CastPlayer). Volta a false na próxima música aberta normalmente.
     */
    @Volatile var localOnly: Boolean = false

    /** Ids das músicas da fila «A seguir» que ainda não tocaram, pela ordem. */
    private val _queue = MutableStateFlow<List<String>>(emptyList())
    val queue: StateFlow<List<String>> = _queue.asStateFlow()

    fun setQueue(ids: List<String>) { _queue.value = ids }

    enum class Insert { NEXT, END }

    /** Como entra a próxima música acrescentada (lido pela ordem aleatória). */
    @Volatile var pendingInsert: Insert = Insert.END

    fun saveSession(session: SavedSession) = write("sessao.json", SavedSession.serializer(), session)

    /**
     * Something is playing or paused, or was before a video took its place. Only then does the
     * restored list get a media card: a saved list alone shows nothing until it is asked to play.
     */
    @Volatile var live: Boolean = false

    fun loadSession(): SavedSession? {
        val saved = read("sessao.json", SavedSession.serializer())?.onlyMusic() ?: return null
        // Bateria (13/12): de 10 em 10 s só se grava onde se vai (ficheiro pequeno); a lista
        // inteira só quando muda. O sítio mais recente ganha, se for da mesma música.
        val place = read("sessao-posicao.json", SavedPlace.serializer()) ?: return saved
        val sameTrack = saved.tracks.getOrNull(place.index)?.id == place.trackId
        return if (sameTrack) saved.copy(index = place.index, positionMs = place.positionMs) else saved
    }

    fun savePlace(place: SavedPlace) = write("sessao-posicao.json", SavedPlace.serializer(), place)

    fun recordPosition(track: MusicTrack, positionMs: Long, speed: Float) {
        val next = resume.record(track, positionMs, speed, System.currentTimeMillis())
        if (next !== resume) {
            resume = next
            write("posicoes.json", ResumePositions.serializer(), next)
        }
    }

    fun recordPlay(trackId: String) {
        val next = _history.value.record(trackId, System.currentTimeMillis())
        _history.value = next
        write("historico.json", ListeningHistory.serializer(), next)
    }

    private fun <T> read(name: String, serializer: KSerializer<T>): T? = runCatching {
        File(dir, name).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(serializer, it) }
    }.getOrNull()

    private fun <T> write(name: String, serializer: KSerializer<T>, value: T) {
        runCatching {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(json.encodeToString(serializer, value))
            tmp.renameTo(File(dir, name))
        }
    }
}

@Serializable
data class TagCache(val tracks: Map<String, MusicTrack> = emptyMap())

/** Só o sítio onde se vai (música e posição), gravado com frequência. */
@Serializable
data class SavedPlace(val trackId: String, val index: Int, val positionMs: Long)

/** A lista que estava a tocar, para «retomar onde ficaste» depois de fechar a app. */
@Serializable
data class SavedSession(
    val tracks: List<MusicTrack>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    /** Quantas músicas a seguir à atual vieram da fila «A seguir». */
    val queuedAfterCurrent: Int = 0,
    val queue: List<String> = emptyList(),
) {
    /** Without what is not music (see [isFromTv]), which older versions saved; null when nothing is left. */
    fun onlyMusic(): SavedSession? {
        if (tracks.none { isFromTv(it.id) }) return this
        val kept = tracks.filterNot { isFromTv(it.id) }
        if (kept.isEmpty()) return null
        val same = tracks.getOrNull(index)?.takeUnless { isFromTv(it.id) }
        return copy(
            tracks = kept,
            index = if (same == null) 0 else tracks.take(index).count { !isFromTv(it.id) },
            positionMs = if (same == null) 0 else positionMs,
        )
    }
}

/**
 * The music player also sees the films and photos that other screens put on the TV. Those come back
 * with the address they were served from as id (or «tv:»), and no file of the drive has one like it.
 */
fun isFromTv(id: String): Boolean = "://" in id || id.startsWith("tv:")
