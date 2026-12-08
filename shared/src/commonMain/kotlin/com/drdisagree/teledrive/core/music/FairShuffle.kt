package com.drdisagree.teledrive.core.music

import kotlin.random.Random

/**
 * Aleatório «justo»: uma volta completa sem repetir músicas e sem o mesmo artista
 * seguido sempre que isso for possível.
 *
 * Algoritmo: agrupa por artista, baralha cada grupo e espalha as músicas de cada
 * artista ao longo da volta com um desvio aleatório (ideia do «balanced shuffle»),
 * depois corrige os vizinhos iguais que ainda sobrem. Músicas em [excluded]
 * («nunca tocar no aleatório») ficam fora da ordem.
 */
object FairShuffle {

    fun order(
        tracks: List<MusicTrack>,
        excluded: Set<String> = emptySet(),
        random: Random = Random.Default,
        first: String? = null,
    ): List<MusicTrack> {
        val pool = tracks.filter { it.id !in excluded || it.id == first }
        if (pool.size <= 1) return pool

        val byArtist = pool.groupBy { it.groupArtist?.lowercase() ?: "\u0000${it.folder}" }
        val placed = ArrayList<Pair<Double, MusicTrack>>(pool.size)
        for ((_, group) in byArtist) {
            val shuffled = group.shuffled(random)
            val n = shuffled.size
            val start = random.nextDouble() / n
            shuffled.forEachIndexed { i, track ->
                val jitter = (random.nextDouble() - 0.5) * (0.5 / n)
                placed += (start + i.toDouble() / n + jitter) to track
            }
        }
        val result = placed.sortedBy { it.first }.map { it.second }.toMutableList()
        separateNeighbours(result)

        if (first != null) {
            val idx = result.indexOfFirst { it.id == first }
            if (idx > 0) result.add(0, result.removeAt(idx))
        }
        return result
    }

    /** Troca vizinhos do mesmo artista com a primeira música mais à frente que não o seja. */
    internal fun separateNeighbours(list: MutableList<MusicTrack>) {
        fun key(t: MusicTrack) = t.groupArtist?.lowercase()
        for (i in 1 until list.size) {
            val k = key(list[i]) ?: continue
            if (k != key(list[i - 1])) continue
            val j = (i + 1 until list.size).firstOrNull { key(list[it]) != k } ?: continue
            val tmp = list[i]; list[i] = list[j]; list[j] = tmp
        }
    }
}
