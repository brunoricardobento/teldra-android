package com.drdisagree.teledrive.core.music

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.drdisagree.teledrive.R

/**
 * A árvore de navegação que o Android Auto (e outros controladores, como o relógio)
 * mostram: Recentes, Mais tocadas, Listas, Artistas, Álbuns, Pastas e Músicas.
 *
 * Os ids das pastas da árvore são «cat:…», «album:…», «artist:…», «folder:…»,
 * «list:…». Uma música mostrada dentro de uma pasta tem o id «<pasta>|<música>»:
 * ao tocá-la, toca a pasta toda a partir dela (como no separador Música).
 */
class MusicBrowseTree(private val context: Context) {

    @Volatile var state: MusicLibraryState = MusicLibraryState()

    /** Listas .m3u8 já lidas (a leitura precisa do disco; faz-se uma vez por lista). */
    val openedLists = java.util.concurrent.ConcurrentHashMap<String, List<MusicTrack>>()

    fun root(): MediaItem = folder(ROOT, context.getString(R.string.app_name), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    fun children(parentId: String): List<MediaItem> {
        val s = state
        val lib = s.library
        return when {
            parentId == ROOT -> listOf(
                folder(CAT_RECENT, str(R.string.music_recently_played), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folder(CAT_MOST, str(R.string.music_most_played), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folder(CAT_LISTS, str(R.string.music_tab_playlists), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                folder(CAT_ARTISTS, str(R.string.music_tab_artists), MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                folder(CAT_ALBUMS, str(R.string.music_tab_albums), MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                folder(CAT_FOLDERS, str(R.string.music_tab_folders), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folder(CAT_SONGS, str(R.string.music_tab_songs), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            )
            parentId == CAT_ARTISTS -> lib.artists.map {
                folder("artist:${it.name}", it.name, MediaMetadata.MEDIA_TYPE_ARTIST)
            }
            parentId == CAT_ALBUMS -> lib.albums.map {
                folder("album:${albumKey(it)}", it.title, MediaMetadata.MEDIA_TYPE_ALBUM, subtitle = it.artist)
            }
            parentId == CAT_FOLDERS -> s.folders.map { (path, _) ->
                folder("folder:$path", path.substringAfterLast('/').ifEmpty { str(R.string.music_root) }, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, subtitle = path)
            }
            parentId == CAT_LISTS -> s.playlists.map {
                folder("list:${it.path}", it.title, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            parentId.startsWith("artist:") -> {
                val artist = lib.artists.firstOrNull { it.name == parentId.removePrefix("artist:") }
                artist?.albums.orEmpty().map {
                    folder("album:${albumKey(it)}", it.title, MediaMetadata.MEDIA_TYPE_ALBUM, subtitle = it.artist)
                }
            }
            else -> tracksOf(parentId).orEmpty().map { playable(parentId, it) }
        }
    }

    /** As músicas de uma pasta da árvore, pela ordem em que tocam. */
    fun tracksOf(parentId: String): List<MusicTrack>? {
        val s = state
        return when {
            parentId == CAT_RECENT -> s.recent
            parentId == CAT_MOST -> s.mostPlayed
            parentId == CAT_SONGS -> s.library.tracks
            parentId.startsWith("album:") -> s.library.albums.firstOrNull { albumKey(it) == parentId.removePrefix("album:") }?.tracks
            parentId.startsWith("folder:") -> s.folders.firstOrNull { it.first == parentId.removePrefix("folder:") }?.second
            parentId.startsWith("list:") -> openedLists[parentId.removePrefix("list:")]
            else -> null
        }
    }

    fun search(query: String): List<MediaItem> =
        state.library.search(query).take(MAX_SEARCH).map { playable(CAT_SONGS, it) }

    fun track(id: String): MusicTrack? = state.library.tracks.firstOrNull { it.id == id }

    fun item(mediaId: String): MediaItem? {
        if (mediaId == ROOT) return root()
        if ('|' in mediaId) {
            val parent = mediaId.substringBefore('|')
            val t = track(mediaId.substringAfter('|')) ?: return null
            return playable(parent, t)
        }
        return children(ROOT).firstOrNull { it.mediaId == mediaId }
            ?: track(mediaId)?.let(MusicItems::toMediaItem)
    }

    private fun playable(parentId: String, t: MusicTrack): MediaItem {
        val base = MusicItems.toMediaItem(t)
        return base.buildUpon().setMediaId("$parentId|${t.id}").build()
    }

    private fun folder(id: String, title: String, type: Int, subtitle: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build()
            )
            .build()

    private fun str(id: Int) = context.getString(id)

    companion object {
        const val ROOT = "root"
        const val CAT_RECENT = "cat:recent"
        const val CAT_MOST = "cat:most"
        const val CAT_LISTS = "cat:lists"
        const val CAT_ARTISTS = "cat:artists"
        const val CAT_ALBUMS = "cat:albums"
        const val CAT_FOLDERS = "cat:folders"
        const val CAT_SONGS = "cat:songs"
        private const val MAX_SEARCH = 100

        fun albumKey(a: MusicLibrary.Album) = "${a.artist.orEmpty()}\u0001${a.title}"

        /** O id da música dentro de um id da árvore («<pasta>|<música>»). */
        fun trackIdOf(mediaId: String) = mediaId.substringAfter('|')
        fun parentOf(mediaId: String): String? = mediaId.substringBefore('|', "").ifEmpty { null }
    }
}
