package com.drdisagree.teledrive.core.music

/**
 * Biblioteca por Artista, Álbum e Género, montada a partir das etiquetas das
 * músicas que estão no índice local (não precisa de rede).
 */
class MusicLibrary(tracks: List<MusicTrack>) {

    data class Album(val title: String, val artist: String?, val year: Int?, val tracks: List<MusicTrack>)
    data class Artist(val name: String, val albums: List<Album>) {
        val trackCount: Int get() = albums.sumOf { it.tracks.size }
    }

    val tracks: List<MusicTrack> = tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

    private val byId by lazy { this.tracks.associateBy { it.id } }

    fun track(id: String): MusicTrack? = byId[id]

    val albums: List<Album> = tracks
        .groupBy { (it.album?.trim()?.ifEmpty { null } ?: it.folder.substringAfterLast('/').ifEmpty { UNKNOWN }) to it.groupArtist?.lowercase() }
        .map { (key, list) ->
            Album(
                title = key.first,
                artist = list.firstNotNullOfOrNull { it.groupArtist },
                year = list.mapNotNull { it.year }.minOrNull(),
                tracks = list.sortedWith(compareBy<MusicTrack>({ it.discNumber ?: 1 }, { it.trackNumber ?: Int.MAX_VALUE }, { it.path })),
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

    val artists: List<Artist> = albums
        .groupBy { it.artist?.lowercase() ?: "" }
        .map { (_, list) -> Artist(list.first().artist ?: UNKNOWN, list.sortedWith(compareBy({ it.year ?: Int.MAX_VALUE }, { it.title }))) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    val genres: Map<String, List<MusicTrack>> = tracks
        .flatMap { t -> splitGenres(t.genre).map { it to t } }
        .groupBy({ it.first }, { it.second })
        .toSortedMap(String.CASE_INSENSITIVE_ORDER)

    /** Pesquisa simples sem acentos nem maiúsculas em título, artista e álbum. */
    fun search(query: String): List<MusicTrack> {
        val q = normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        return tracks.filter { t ->
            val hay = normalize(listOfNotNull(t.title, t.artist, t.albumArtist, t.album, t.path.substringAfterLast('/')).joinToString(" "))
            words.all { it in hay }
        }
    }

    companion object {
        const val UNKNOWN = "Desconhecido"

        internal fun splitGenres(g: String?): List<String> =
            g?.split(';', '/', ',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinctBy { it.lowercase() } ?: emptyList()

        private val ACCENTS = mapOf(
            'á' to 'a', 'à' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'é' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e',
            'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i', 'ó' to 'o', 'ò' to 'o', 'ô' to 'o', 'õ' to 'o', 'ö' to 'o',
            'ú' to 'u', 'ù' to 'u', 'û' to 'u', 'ü' to 'u', 'ç' to 'c', 'ñ' to 'n',
        )

        fun normalize(s: String): String = s.lowercase().map { ACCENTS[it] ?: it }.joinToString("")
    }
}

/** «Ouvidas recentemente» e «Mais tocadas», gravadas no aparelho. */
@kotlinx.serialization.Serializable
data class ListeningHistory(val plays: List<Play> = emptyList()) {
    @kotlinx.serialization.Serializable
    data class Play(val trackId: String, val atMs: Long)

    fun record(trackId: String, atMs: Long): ListeningHistory =
        copy(plays = (listOf(Play(trackId, atMs)) + plays).take(MAX))

    fun recent(limit: Int = 50): List<String> = plays.map { it.trackId }.distinct().take(limit)

    fun mostPlayed(limit: Int = 50): List<String> =
        plays.groupingBy { it.trackId }.eachCount().entries.sortedByDescending { it.value }.take(limit).map { it.key }

    companion object { const val MAX = 2000 }
}
