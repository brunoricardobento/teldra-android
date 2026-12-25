package com.drdisagree.teledrive.core.music

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** Uma lista .m3u8 guardada no disco. */
data class PlaylistFile(val file: DriveFile, val path: String) {
    val title: String get() = file.name.substringBeforeLast('.')
}

/** O que o separador Música mostra. */
data class MusicLibraryState(
    val loading: Boolean = true,
    val library: MusicLibrary = MusicLibrary(emptyList()),
    /** Pastas com música, pelo caminho («/Música/Álbum»), com as músicas por ordem de nome. */
    val folders: List<Pair<String, List<MusicTrack>>> = emptyList(),
    val playlists: List<PlaylistFile> = emptyList(),
    val recent: List<MusicTrack> = emptyList(),
    val mostPlayed: List<MusicTrack> = emptyList(),
)

/**
 * Junta as músicas do disco ativo (índice local, sem rede) com as etiquetas que o
 * leitor já leu de cada ficheiro, as listas .m3u8 e o histórico.
 */
class MusicLibraryRepository(
    private val fileRepository: FileRepository,
    private val transferRepository: TransferRepository,
    private val mediaSourceFactory: MediaSourceFactory,
    private val store: MusicStore,
    private val appContext: android.content.Context,
) {
    private val folderPaths = ConcurrentHashMap<String, String>()

    /**
     * One library for the music service and the Music tab: with tens of thousands of songs, each
     * extra copy costs tens of MB.
     */
    private val shared: Flow<MusicLibraryState> = flow { emitAll(build()) }
        .shareIn(
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
            replay = 1
        )

    fun observe(): Flow<MusicLibraryState> = shared

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun build(): Flow<MusicLibraryState> {
        // Os .m3u8 não têm categoria própria: procuram-se pelo nome.
        val audio = fileRepository.observeAudio(FileQuerySpec(categories = listOf(FileCategory.AUDIO), sortField = FileSortField.NAME))
        val lists = fileRepository.observeFiles(FileQuerySpec(nameQuery = ".m3u", sortField = FileSortField.NAME))
        // Bateria (13/12): o índice muda muitas vezes seguidas (sincronização, envios) e o
        // Room repete listas iguais; só se refaz a biblioteca quando muda de facto, e no
        // máximo uma vez a cada 2 s (a primeira vez logo).
        var first = true
        return combine(audio, lists, store.tags, store.history) { songs, playlistFiles, tags, history ->
            LibraryInputs(songs, playlistFiles, tags, history)
        }.distinctUntilChanged()
            .debounce { if (first) { first = false; 0L } else 2_000L }
            .conflate()
            .map { (songs, playlistFiles, tags, history) ->
            val tracks = songs.map { f ->
                val base = MusicItems.fromRow(f, pathOf(f.folderId))
                tags[f.id]?.let { t -> base.mergeTags(t) } ?: base
            }
            val byId = tracks.associateBy { it.id }
            MusicLibraryState(
                loading = false,
                library = MusicLibrary(tracks),
                folders = tracks.groupBy { it.folder }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
                    .map { (k, v) -> k to v.sortedWith(compareBy<MusicTrack>({ it.trackNumber ?: Int.MAX_VALUE }, { it.path.lowercase() })) },
                playlists = playlistFiles
                    .filter { !it.isTrashed && it.extension.lowercase() in setOf("m3u", "m3u8") }
                    .map { PlaylistFile(it, pathOf(it.folderId).trimEnd('/') + "/" + it.name) },
                recent = history.recent(30).mapNotNull(byId::get),
                mostPlayed = history.mostPlayed(30).mapNotNull(byId::get),
            )
        }
    }

    private data class LibraryInputs<A, B, C, D>(val songs: A, val playlistFiles: B, val tags: C, val history: D)

    /** Lê uma lista .m3u8 e devolve as músicas que ainda existem no disco. */
    suspend fun open(playlist: PlaylistFile, all: List<MusicTrack>): List<MusicTrack> {
        val bytes = playlist.file.localPath?.let { File(it).takeIf(File::canRead)?.readBytes() }
            ?: mediaSourceFactory.sourceFor(playlist.file)?.use { src ->
                val size = src.size().coerceAtMost(4L * 1024 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var pos = 0L
                while (pos < size) {
                    val chunk = src.read(pos, (size - pos).coerceAtMost(64 * 1024L).toInt())
                    if (chunk.isEmpty()) break
                    out.write(chunk); pos += chunk.size
                }
                out.toByteArray()
            } ?: return emptyList()
        val entries = M3uPlaylist.parse(playlist.path, bytes.decodeToString())
        return M3uPlaylist.match(entries, all.associateBy { it.path })
    }

    /**
     * Grava [tracks] como «[name].m3u8» na pasta /Listas do disco (cria-a se faltar)
     * e põe-na na fila de envio para o Telegram. Assim a lista aparece também no PC.
     */
    suspend fun save(name: String, tracks: List<MusicTrack>): Boolean {
        val clean = name.trim().replace(Regex("""[\\/:*?"<>|]"""), "_").ifEmpty { return false }
        val folderId = ensureFolder(PLAYLIST_FOLDER) ?: return false
        val playlistPath = "/$PLAYLIST_FOLDER/$clean.m3u8"
        val dir = File(appContext.filesDir, "musica/listas").apply { mkdirs() }
        val local = File(dir, "$clean.m3u8")
        local.writeText(M3uPlaylist.write(playlistPath, tracks))
        val imported = fileRepository.importLocalFile(local.absolutePath, folderId, "$clean.m3u8")
        val file = (imported as? AppResult.Success)?.value ?: return false
        transferRepository.enqueueUpload(file.id)
        return true
    }

    private suspend fun ensureFolder(name: String): String? {
        fileRepository.observeFoldersOnce(null).firstOrNull { it.name.equals(name, true) && !it.isTrashed }?.let { return it.id }
        return (fileRepository.createFolder(null, name) as? AppResult.Success)?.value?.id
    }

    private suspend fun pathOf(folderId: String?): String {
        folderId ?: return "/"
        folderPaths[folderId]?.let { return it }
        val names = ArrayList<String>()
        var id: String? = folderId
        var guard = 0
        while (id != null && guard++ < 64) {
            val folder = fileRepository.getFolder(id) ?: break
            names += folder.name
            id = folder.parentId
        }
        return ("/" + names.asReversed().joinToString("/")).also { folderPaths[folderId] = it }
    }

    companion object { const val PLAYLIST_FOLDER = "Listas" }
}

private suspend fun FileRepository.observeFoldersOnce(parentId: String?) =
    observeFolders(parentId, showHidden = true, showArchived = true).first()

/** Etiquetas lidas do ficheiro (guardadas pelo leitor) por cima do que vem do índice. */
internal fun MusicTrack.mergeTags(t: MusicTrack): MusicTrack = copy(
    title = t.title.takeIf { it.isNotBlank() && t.title != MusicTrack.fileTitle(t.path) } ?: title,
    artist = t.artist ?: artist,
    album = t.album ?: album,
    albumArtist = t.albumArtist ?: albumArtist,
    genre = t.genre ?: genre,
    trackNumber = t.trackNumber ?: trackNumber,
    year = t.year ?: year,
    durationMs = durationMs ?: t.durationMs,
)
