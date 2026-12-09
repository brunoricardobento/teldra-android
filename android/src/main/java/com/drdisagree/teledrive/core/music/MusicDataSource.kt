package com.drdisagree.teledrive.core.music

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import com.drdisagree.teledrive.core.media.MediaPart
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.domain.repository.FileRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking

/**
 * Fonte de bytes do leitor de música: o URI «teldra-music://<id do ficheiro>» é
 * resolvido só quando o ExoPlayer abre a faixa, para uma fila de 500 músicas não
 * obrigar a ler 500 ficheiros à partida.
 *
 * Usa a cópia local quando existe («Disponível offline» ou já descarregada);
 * senão lê do Telegram em partes, decifrando se for preciso.
 */
@UnstableApi
class MusicDataSourceFactory(
    private val fileRepository: FileRepository,
    private val filePartDao: FilePartDao,
    private val telegram: TelegramDataSourceFactory,
    private val gdrive: com.drdisagree.teledrive.core.gdrive.GDriveApi,
) : DataSource.Factory {

    override fun createDataSource(): DataSource = MusicDataSource()

    private inner class MusicDataSource : DataSource {
        private val listeners = ArrayList<TransferListener>()
        private var delegate: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            listeners += transferListener
            delegate?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val fileId = fileIdOf(dataSpec.uri) ?: throw IOException("URI de música inválido: ${dataSpec.uri}")
            val (source, localUri) = runBlocking { resolve(fileId) } ?: throw IOException("Ficheiro indisponível: $fileId")
            listeners.forEach(source::addTransferListener)
            delegate = source
            val spec = if (localUri != null) dataSpec.buildUpon().setUri(localUri).build() else dataSpec
            return source.open(spec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate?.read(buffer, offset, length) ?: throw IOException("Fonte fechada")

        override fun getUri(): Uri? = delegate?.uri

        override fun close() {
            try { delegate?.close() } finally { delegate = null }
        }
    }

    /** A fonte e, para cópias locais, o URI do ficheiro que ela deve abrir. */
    private suspend fun resolve(fileId: String): Pair<DataSource, Uri?>? {
        if (fileId.startsWith(com.drdisagree.teledrive.core.gdrive.GDriveApi.ID_PREFIX)) {
            return com.drdisagree.teledrive.core.gdrive.GDriveDataSource(gdrive, fileId.removePrefix(com.drdisagree.teledrive.core.gdrive.GDriveApi.ID_PREFIX)) to null
        }
        val file = fileRepository.getFile(fileId) ?: return null
        file.localPath?.let { path ->
            val local = File(path)
            if (local.canRead()) return FileDataSource() to Uri.fromFile(local)
        }
        val remote = file.remoteFileId ?: return null
        val stored = filePartDao.partsOf(file.id)
        val parts = stored.mapNotNull { p -> p.remoteFileId?.let { MediaPart(it, p.plainOffset, p.plainSize) } }
        if (parts.size != stored.size) return null
        val factory = when {
            parts.isNotEmpty() -> telegram.createParted(parts, file.isEncrypted)
            file.isEncrypted -> telegram.createParted(listOf(MediaPart(remote, 0, file.sizeBytes)), true)
            else -> telegram.create(remote)
        }
        return factory.createDataSource() to null
    }

    companion object {
        const val SCHEME = "teldra-music"

        fun uriFor(fileId: String): Uri = Uri.Builder().scheme(SCHEME).authority("file").appendPath(fileId).build()

        fun fileIdOf(uri: Uri): String? = if (uri.scheme == SCHEME) uri.lastPathSegment else null
    }
}
