package com.drdisagree.teledrive.core.music

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.drdisagree.teledrive.domain.model.AudioRow
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.serialization.json.Json

/** Conversões entre as músicas do Teldra, os ficheiros do disco e os MediaItem do Media3. */
object MusicItems {
    private const val EXTRA_TRACK = "teldra.track"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun isMusic(file: DriveFile): Boolean =
        !file.isTrashed && (file.category == FileCategory.AUDIO || MusicTrack.isAudio(file.name))

    /**
     * [folderPath] é o caminho da pasta no disco («/Música/Álbum»); serve para as
     * listas .m3u8 e para encontrar o .lrc e a capa ao lado da música.
     */
    fun fromFile(file: DriveFile, folderPath: String): MusicTrack = track(file.id, file.name, file.durationMs, folderPath)

    fun fromRow(row: AudioRow, folderPath: String): MusicTrack = track(row.id, row.name, row.durationMs, folderPath)

    private fun track(id: String, name: String, durationMs: Long?, folderPath: String) = MusicTrack(
        id = id,
        path = folderPath.trimEnd('/') + "/" + name,
        durationMs = durationMs,
    )

    fun toMediaItem(track: MusicTrack): MediaItem {
        val extras = Bundle().apply { putString(EXTRA_TRACK, json.encodeToString(MusicTrack.serializer(), track)) }
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setAlbumArtist(track.albumArtist)
            .setGenre(track.genre)
            .setTrackNumber(track.trackNumber)
            .setDiscNumber(track.discNumber)
            .setRecordingYear(track.year)
            .setDurationMs(track.durationMs)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(MusicDataSourceFactory.uriFor(track.id))
            .setMediaMetadata(meta)
            .build()
    }

    /**
     * A música de um MediaItem. As etiquetas lidas do próprio ficheiro pelo
     * ExoPlayer (título, artista, álbum) ganham às que vinham do índice.
     */
    fun trackOf(item: MediaItem, live: MediaMetadata? = null): MusicTrack {
        val base = item.mediaMetadata.extras?.getString(EXTRA_TRACK)
            ?.let { runCatching { json.decodeFromString(MusicTrack.serializer(), it) }.getOrNull() }
            ?: MusicTrack(id = item.mediaId, path = item.mediaMetadata.title?.toString() ?: item.mediaId)
        val m = live ?: return base
        return base.copy(
            title = m.title?.toString()?.takeIf { it.isNotBlank() } ?: base.title,
            artist = m.artist?.toString()?.takeIf { it.isNotBlank() } ?: base.artist,
            album = m.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: base.album,
            albumArtist = m.albumArtist?.toString()?.takeIf { it.isNotBlank() } ?: base.albumArtist,
            genre = m.genre?.toString()?.takeIf { it.isNotBlank() } ?: base.genre,
            trackNumber = m.trackNumber ?: base.trackNumber,
            year = m.recordingYear ?: m.releaseYear ?: base.year,
        )
    }

    /** Devolve ao MediaItem vindo de outro processo (Android Auto, relógio) o URI que o ExoPlayer precisa. */
    fun withUri(item: MediaItem): MediaItem {
        val id = MusicBrowseTree.trackIdOf(item.mediaId)
        return if (item.localConfiguration != null && id == item.mediaId) item
        else item.buildUpon().setMediaId(id).setUri(MusicDataSourceFactory.uriFor(id)).build()
    }
}
