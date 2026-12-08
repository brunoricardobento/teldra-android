package com.drdisagree.teledrive.core.music

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.common.C
import kotlin.random.Random

/**
 * Ordem aleatória do ExoPlayer feita com o [FairShuffle] do Teldra (sem repetir e
 * sem o mesmo artista seguido). [shuffled] guarda os índices da lista pela ordem
 * de reprodução.
 *
 * Músicas acrescentadas com «Tocar a seguir»/«Adicionar à fila» entram logo a
 * seguir à posição [anchor] da ordem (a música atual), pela ordem em que foram
 * acrescentadas, em vez de irem parar a um sítio ao acaso.
 */
@UnstableApi
class FairShuffleOrder private constructor(
    private val shuffled: IntArray,
    private val random: Random,
    private val anchor: () -> Int,
) : ShuffleOrder {

    private val indexInShuffled = IntArray(shuffled.size).also { inv ->
        shuffled.forEachIndexed { pos, idx -> inv[idx] = pos }
    }

    override fun getLength(): Int = shuffled.size

    override fun getNextIndex(index: Int): Int {
        val pos = indexInShuffled[index] + 1
        return if (pos < shuffled.size) shuffled[pos] else C.INDEX_UNSET
    }

    override fun getPreviousIndex(index: Int): Int {
        val pos = indexInShuffled[index] - 1
        return if (pos >= 0) shuffled[pos] else C.INDEX_UNSET
    }

    override fun getLastIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.last()

    override fun getFirstIndex(): Int = if (shuffled.isEmpty()) C.INDEX_UNSET else shuffled.first()

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val shiftedOld = shuffled.map { if (it >= insertionIndex) it + insertionCount else it }
        val newOnes = (insertionIndex until insertionIndex + insertionCount).toList()
        if (shiftedOld.isEmpty()) {
            return FairShuffleOrder(newOnes.toIntArray(), random, anchor)
        }
        val currentIdx = anchor()
        val at = if (currentIdx in shuffled.indices) {
            val shiftedCurrent = if (currentIdx >= insertionIndex) currentIdx + insertionCount else currentIdx
            shiftedOld.indexOf(shiftedCurrent) + 1
        } else {
            shiftedOld.size
        }
        val result = shiftedOld.toMutableList().apply { addAll(at, newOnes) }
        return FairShuffleOrder(result.toIntArray(), random, anchor)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val count = indexToExclusive - indexFrom
        val result = shuffled.filter { it < indexFrom || it >= indexToExclusive }
            .map { if (it >= indexToExclusive) it - count else it }
        return FairShuffleOrder(result.toIntArray(), random, anchor)
    }

    override fun cloneAndClear(): ShuffleOrder = FairShuffleOrder(IntArray(0), random, anchor)

    companion object {
        /**
         * Ordem nova para [tracks]; [currentIndex] (se houver) fica em primeiro, para a
         * música que está a tocar não mudar ao ligar o aleatório.
         */
        fun create(
            tracks: List<MusicTrack>,
            currentIndex: Int?,
            excluded: Set<String>,
            anchor: () -> Int,
            random: Random = Random.Default,
        ): FairShuffleOrder {
            val firstId = currentIndex?.let { tracks.getOrNull(it)?.id }
            val order = FairShuffle.order(tracks, excluded, random, first = firstId)
            val byId = HashMap<String, ArrayDeque<Int>>()
            tracks.forEachIndexed { i, t -> byId.getOrPut(t.id) { ArrayDeque() }.addLast(i) }
            val indices = order.mapNotNull { byId[it.id]?.removeFirstOrNull() }.toMutableList()
            // As excluídas continuam na lista (para se poderem escolher à mão): vão para o fim.
            val taken = indices.toSet()
            val missing = tracks.indices.filter { it !in taken }
            indices += missing
            return FairShuffleOrder(indices.toIntArray(), random, anchor)
        }
    }
}
