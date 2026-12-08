package com.drdisagree.teledrive.core.music

import kotlin.random.Random
import kotlinx.serialization.Serializable

/**
 * Fila do leitor de música, sem nada de Android: o serviço de reprodução traduz
 * o estado daqui para o Media3.
 *
 * - [context]: a lista de onde se começou a tocar (pasta, lista .m3u8, álbum…).
 * - [upNext]: a fila «A seguir» do utilizador; toca antes do resto da lista e cada
 *   música sai da fila quando começa a tocar (como no Spotify).
 * - Aleatório: baralha só a ordem da lista ([FairShuffle]); a fila «A seguir» fica
 *   pela ordem que o utilizador escolheu.
 */
class PlayQueue(
    private val random: Random = Random.Default,
) {
    var context: List<MusicTrack> = emptyList(); private set
    private var order: List<Int> = emptyList()     // índices de context pela ordem de reprodução
    private var position: Int = -1                  // posição em order
    private val queue = ArrayList<MusicTrack>()
    var current: MusicTrack? = null; private set
    var playingFromQueue: Boolean = false; private set

    var shuffle: Boolean = false; private set
    var repeat: RepeatMode = RepeatMode.OFF
    var shuffleExcluded: Set<String> = emptySet()

    val upNext: List<MusicTrack> get() = queue.toList()

    /** O que toca depois da atual: primeiro a fila, depois o resto da lista. */
    val comingUp: List<MusicTrack>
        get() = queue + (position + 1 until order.size).map { context[order[it]] }

    fun play(tracks: List<MusicTrack>, startId: String? = null, shuffle: Boolean = this.shuffle) {
        context = tracks
        this.shuffle = shuffle
        val start = tracks.indexOfFirst { it.id == startId }.takeIf { it >= 0 }
        rebuildOrder(startIndex = start)
        position = when {
            order.isEmpty() -> -1
            shuffle -> 0                      // a escolhida (ou uma ao acaso) vai para o início
            else -> start ?: 0
        }
        current = order.getOrNull(position)?.let { context[it] }
        playingFromQueue = false
    }

    fun playNext(track: MusicTrack) { queue.add(0, track) }
    fun addToQueue(track: MusicTrack) { queue.add(track) }
    fun addAllToQueue(tracks: List<MusicTrack>) { queue.addAll(tracks) }
    fun removeFromQueue(index: Int) { if (index in queue.indices) queue.removeAt(index) }
    fun clearQueue() = queue.clear()

    fun moveInQueue(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        queue.add(to, queue.removeAt(from))
    }

    fun setShuffle(on: Boolean) {
        if (on == shuffle) return
        shuffle = on
        val currentIndex = if (playingFromQueue) null else order.getOrNull(position)
        rebuildOrder(startIndex = currentIndex)
        position = if (currentIndex == null) -1 else order.indexOf(currentIndex)
    }

    fun cycleRepeat(): RepeatMode {
        repeat = RepeatMode.entries[(repeat.ordinal + 1) % RepeatMode.entries.size]
        return repeat
    }

    /**
     * Avança. [userAction] = carregou em «seguinte» (com repetir uma, salta na mesma);
     * falso = a música acabou sozinha. Devolve null quando a reprodução acaba.
     */
    fun next(userAction: Boolean = false): MusicTrack? {
        if (repeat == RepeatMode.ONE && !userAction && current != null) return current
        if (queue.isNotEmpty()) {
            current = queue.removeAt(0)
            playingFromQueue = true
            return current
        }
        playingFromQueue = false
        if (order.isEmpty()) return null.also { current = null }
        if (position + 1 < order.size) {
            position++
        } else if (repeat != RepeatMode.OFF) {
            if (shuffle) rebuildOrder(startIndex = null, avoidFirst = order.getOrNull(position))
            position = 0
        } else {
            return null
        }
        current = context[order[position]]
        return current
    }

    /** Recua na lista (a fila «A seguir» já tocada não volta). */
    fun previous(): MusicTrack? {
        if (order.isEmpty()) return current
        if (playingFromQueue) {
            playingFromQueue = false
            if (position < 0) position = 0
        } else if (position > 0) {
            position--
        } else if (repeat == RepeatMode.ALL) {
            position = order.lastIndex
        }
        current = context[order[position]]
        return current
    }

    /** Salta para uma música de [comingUp]; o que fica para trás na fila é descartado. */
    fun jumpTo(comingUpIndex: Int): MusicTrack? {
        if (comingUpIndex < queue.size) {
            repeat(comingUpIndex) { queue.removeAt(0) }
            return next(userAction = true)
        }
        val target = position + 1 + (comingUpIndex - queue.size)
        if (target !in order.indices) return current
        queue.clear()
        position = target
        playingFromQueue = false
        current = context[order[position]]
        return current
    }

    private fun rebuildOrder(startIndex: Int?, avoidFirst: Int? = null) {
        if (!shuffle) {
            order = context.indices.toList()
            return
        }
        val firstId = startIndex?.let { context[it].id }
        var shuffled = FairShuffle.order(context, shuffleExcluded, random, first = firstId)
        if (firstId == null && avoidFirst != null && shuffled.size > 1 && shuffled[0].id == context[avoidFirst].id) {
            shuffled = shuffled.drop(1) + shuffled[0]
        }
        val indexById = context.withIndex().associate { it.value.id to it.index }
        order = shuffled.mapNotNull { indexById[it.id] }
    }

    fun snapshot(positionMs: Long): QueueSnapshot = QueueSnapshot(
        context = context,
        order = order,
        position = position,
        upNext = queue.toList(),
        current = current,
        playingFromQueue = playingFromQueue,
        shuffle = shuffle,
        repeat = repeat,
        positionMs = positionMs,
    )

    fun restore(s: QueueSnapshot) {
        context = s.context
        order = s.order.filter { it in s.context.indices }
        position = s.position.coerceIn(-1, order.lastIndex)
        queue.clear(); queue.addAll(s.upNext)
        current = s.current
        playingFromQueue = s.playingFromQueue
        shuffle = s.shuffle
        repeat = s.repeat
    }
}

/** Estado gravado para «retomar onde ficaste» depois de fechar a app. */
@Serializable
data class QueueSnapshot(
    val context: List<MusicTrack>,
    val order: List<Int>,
    val position: Int,
    val upNext: List<MusicTrack>,
    val current: MusicTrack?,
    val playingFromQueue: Boolean,
    val shuffle: Boolean,
    val repeat: RepeatMode,
    val positionMs: Long,
)
