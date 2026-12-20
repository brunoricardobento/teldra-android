package com.drdisagree.teledrive.core.gdrive

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InputStream

/** Lê um ficheiro do Google Drive para o ExoPlayer, o VLC e o Chromecast (com saltos por Range). */
@UnstableApi
class GDriveDataSource(private val api: GDriveApi, private val id: String) : BaseDataSource(true) {
    private var stream: InputStream? = null
    private var uri: Uri? = null
    private var left: Long = C.LENGTH_UNSET.toLong()

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val size = runCatching { api.get(id).size }.getOrNull()
        val length = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length
        else size?.let { it - dataSpec.position } ?: C.LENGTH_UNSET.toLong()
        if (size != null && dataSpec.position >= size) throw IOException("Position beyond the end of the file")
        stream = api.open(id, dataSpec.position, length.takeIf { it != C.LENGTH_UNSET.toLong() })
        left = length
        transferStarted(dataSpec)
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val want = if (left == C.LENGTH_UNSET.toLong()) length else minOf(left, length.toLong()).toInt()
        val n = stream?.read(buffer, offset, want) ?: throw IOException("Fonte fechada")
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (left != C.LENGTH_UNSET.toLong()) left -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try { stream?.close() } finally {
            if (stream != null) transferEnded()
            stream = null
            uri = null
        }
    }
}
