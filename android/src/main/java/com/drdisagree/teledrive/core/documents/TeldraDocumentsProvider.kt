package com.drdisagree.teledrive.core.documents

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.OsConstants
import android.webkit.MimeTypeMap
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.music.MusicDataSourceFactory
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext

/**
 * O disco do Telegram do Teldra no seletor de ficheiros do Android: qualquer app
 * (Word, editores de PDF, galerias, o «Ficheiros» do sistema…) pode abrir,
 * editar, gravar, criar, mudar o nome e apagar ficheiros do Teldra, como no
 * Explorador do PC.
 *
 * Abrir para ler usa a cópia local se existir; senão lê do Telegram aos
 * bocados, sem descarregar tudo (ficheiro «virtual» do StorageManager).
 * Gravar escreve numa cópia local e, ao fechar, o Teldra guarda a versão nova
 * no mesmo sítio e com o mesmo nome e envia-a; a antiga vai para a reciclagem.
 *
 * Identificadores: «root», «d:<pasta>», «f:<ficheiro>».
 */
@UnstableApi
class TeldraDocumentsProvider : DocumentsProvider() {

    private val koin get() = GlobalContext.get()
    private val files: FileRepository get() = koin.get()
    private val trash: TrashRepository get() = koin.get()
    private val transfers: TransferRepository get() = koin.get()
    private val sources: MusicDataSourceFactory get() = koin.get()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioThread by lazy { HandlerThread("teldra-documentos").apply { start() } }
    private val ioHandler by lazy { Handler(ioThread.looper) }

    /** Depois de gravar, o ficheiro passa a ter outro id: as apps que guardaram o antigo continuam a dar com ele. */
    private val redirects = ConcurrentHashMap<String, String>()

    override fun onCreate(): Boolean = true

    private fun authority() = "${context!!.packageName}.documents"

    // ------------------------------------------------------------------ consultas

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: ROOT_COLUMNS)
        if (GlobalContext.getOrNull() == null) return c
        c.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT)
            add(Root.COLUMN_DOCUMENT_ID, ROOT)
            add(Root.COLUMN_TITLE, context!!.getString(R.string.app_name))
            add(Root.COLUMN_SUMMARY, "Telegram")
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_SEARCH)
            add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return c
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        runBlocking {
            when {
                documentId == ROOT -> addRoot(c)
                documentId.startsWith("d:") -> files.getFolder(documentId.drop(2))?.let { addFolder(c, it) }
                    ?: throw FileNotFoundException(documentId)
                else -> fileOf(documentId)?.let { addFile(c, it) } ?: throw FileNotFoundException(documentId)
            }
        }
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        val folderId = folderIdOf(parentDocumentId)
        runBlocking {
            files.observeFolders(folderId, showHidden = false, showArchived = false).first().forEach { addFolder(c, it) }
            files.observeFiles(FileQuerySpec(folderId = folderId, filterByFolder = true)).first().forEach { addFile(c, it) }
        }
        c.setNotificationUri(context!!.contentResolver, DocumentsContract.buildChildDocumentsUri(authority(), parentDocumentId))
        return c
    }

    override fun querySearchDocuments(rootId: String, query: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        runBlocking {
            files.observeFiles(FileQuerySpec(nameQuery = query)).first().take(200).forEach { addFile(c, it) }
        }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = runBlocking {
        if (parentDocumentId == ROOT) return@runBlocking true
        val target = folderIdOf(parentDocumentId) ?: return@runBlocking true
        var folder: String? = when {
            documentId.startsWith("d:") -> files.getFolder(documentId.drop(2))?.parentId
            else -> fileOf(documentId)?.folderId
        }
        var guard = 0
        while (folder != null && guard++ < 64) {
            if (folder == target) return@runBlocking true
            folder = files.getFolder(folder)?.parentId
        }
        false
    }

    // ------------------------------------------------------------------ abrir

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = runBlocking { fileOf(documentId) } ?: throw FileNotFoundException(documentId)
        val writing = mode.contains('w') || mode.contains('a')
        if (!writing) {
            file.localPath?.let { File(it) }?.takeIf { it.canRead() }?.let {
                return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            val sm = context!!.getSystemService(StorageManager::class.java)
            return sm.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, RemoteReader(file), ioHandler)
        }

        // Gravar: numa cópia de trabalho; ao fechar, guarda-se a versão nova.
        val work = workFile(file.name)
        if (!mode.contains('t') && (mode.contains('r') || mode.contains('a'))) copyContent(file, work, signal)
        else work.createNewFile()
        val before = work.lastModified() to work.length()
        return ParcelFileDescriptor.open(work, ParcelFileDescriptor.parseMode(mode), ioHandler) { error ->
            val changed = (work.lastModified() to work.length()) != before || mode.contains('t') || mode == "w"
            if (error == null && changed) scope.launch { commit(file, work) } else work.delete()
        }
    }

    /** Lê do Telegram aos bocados, pela mesma fonte do leitor (partes, cifra, cópia local). */
    private inner class RemoteReader(private val file: DriveFile) : ProxyFileDescriptorCallback() {
        private var source: DataSource? = null
        private var position = -1L

        override fun onGetSize(): Long = file.sizeBytes

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            try {
                if (source == null || offset != position) {
                    source?.close()
                    source = sources.createDataSource().also {
                        it.open(DataSpec.Builder().setUri(MusicDataSourceFactory.uriFor(file.id)).setPosition(offset).build())
                    }
                    position = offset
                }
                var done = 0
                while (done < size) {
                    val n = source!!.read(data, done, size - done)
                    if (n == C.RESULT_END_OF_INPUT) break
                    done += n
                }
                position += done
                return done
            } catch (e: Exception) {
                runCatching { source?.close() }
                source = null
                throw ErrnoException("onRead", OsConstants.EIO)
            }
        }

        override fun onRelease() {
            runCatching { source?.close() }
            source = null
        }
    }

    private fun copyContent(file: DriveFile, target: File, signal: CancellationSignal?) {
        file.localPath?.let { File(it) }?.takeIf { it.canRead() }?.let { it.copyTo(target, overwrite = true); return }
        val src = sources.createDataSource()
        try {
            src.open(DataSpec.Builder().setUri(MusicDataSourceFactory.uriFor(file.id)).build())
            target.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    signal?.throwIfCanceled()
                    val n = src.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(buf, 0, n)
                }
            }
        } finally {
            runCatching { src.close() }
        }
    }

    /** Versão nova: a antiga sai (reciclagem se já estava no Telegram), a nova fica com o mesmo nome e é enviada. */
    private suspend fun commit(old: DriveFile, work: File) {
        if (old.messageId == null) trash.deleteFilesPermanently(listOf(old.id)) else trash.moveFilesToTrash(listOf(old.id))
        when (val r = files.importLocalFile(work.absolutePath, old.folderId, old.name)) {
            is AppResult.Success -> {
                redirects[old.id] = r.value.id
                transfers.enqueueUpload(r.value.id)
                notifyFolder(old.folderId)
            }
            is AppResult.Failure -> Unit
        }
    }

    // ------------------------------------------------------------------ criar / mudar

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String = runBlocking {
        val folderId = folderIdOf(parentDocumentId)
        val result = if (mimeType == Document.MIME_TYPE_DIR) {
            when (val r = files.createFolder(folderId, displayName)) {
                is AppResult.Success -> "d:${r.value.id}"
                is AppResult.Failure -> throw FileNotFoundException("createFolder")
            }
        } else {
            val name = withExtension(displayName, mimeType)
            val work = workFile(name).apply { createNewFile() }
            when (val r = files.importLocalFile(work.absolutePath, folderId, name)) {
                is AppResult.Success -> "f:${r.value.id}"
                is AppResult.Failure -> throw FileNotFoundException("import")
            }
        }
        notifyFolder(folderId)
        result
    }

    override fun deleteDocument(documentId: String) {
        runBlocking {
            if (documentId.startsWith("d:")) {
                val f = files.getFolder(documentId.drop(2))
                trash.moveFolderToTrash(documentId.drop(2))
                notifyFolder(f?.parentId)
            } else {
                val f = fileOf(documentId) ?: return@runBlocking
                trash.moveFilesToTrash(listOf(f.id))
                notifyFolder(f.folderId)
            }
        }
    }

    override fun renameDocument(documentId: String, displayName: String): String? {
        runBlocking {
            if (documentId.startsWith("d:")) {
                files.renameFolder(documentId.drop(2), displayName)
                notifyFolder(files.getFolder(documentId.drop(2))?.parentId)
            } else {
                val f = fileOf(documentId) ?: return@runBlocking
                files.renameFile(f.id, displayName)
                notifyFolder(f.folderId)
            }
        }
        return null
    }

    override fun getDocumentType(documentId: String): String = when {
        documentId == ROOT || documentId.startsWith("d:") -> Document.MIME_TYPE_DIR
        else -> runBlocking { fileOf(documentId)?.mimeType } ?: "application/octet-stream"
    }

    // ------------------------------------------------------------------ apoio

    private suspend fun fileOf(documentId: String): DriveFile? {
        var id = documentId.removePrefix("f:")
        var guard = 0
        while (guard++ < 16) id = redirects[id] ?: break
        return files.getFile(id)?.takeIf { it.trashedAt == null }
    }

    private fun folderIdOf(documentId: String): String? = if (documentId == ROOT) null else documentId.removePrefix("d:")

    private fun workFile(name: String): File {
        val dir = File(context!!.filesDir, "documentos/${UUID.randomUUID()}").apply { mkdirs() }
        return File(dir, name.replace('/', '_'))
    }

    private fun withExtension(name: String, mime: String): String {
        if (name.contains('.')) return name
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: return name
        return "$name.$ext"
    }

    private fun notifyFolder(folderId: String?) {
        val doc = folderId?.let { "d:$it" } ?: ROOT
        context?.contentResolver?.notifyChange(DocumentsContract.buildChildDocumentsUri(authority(), doc), null)
    }

    private fun addRoot(c: MatrixCursor) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, ROOT)
            add(Document.COLUMN_DISPLAY_NAME, context!!.getString(R.string.app_name))
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_FLAGS, Document.FLAG_DIR_SUPPORTS_CREATE)
            add(Document.COLUMN_SIZE, null)
            add(Document.COLUMN_LAST_MODIFIED, null)
        }
    }

    private fun addFolder(c: MatrixCursor, f: DriveFolder) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "d:${f.id}")
            add(Document.COLUMN_DISPLAY_NAME, f.name)
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_FLAGS, Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME)
            add(Document.COLUMN_SIZE, null)
            add(Document.COLUMN_LAST_MODIFIED, f.modifiedAt)
        }
    }

    private fun addFile(c: MatrixCursor, f: DriveFile) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "f:${f.id}")
            add(Document.COLUMN_DISPLAY_NAME, f.name)
            add(Document.COLUMN_MIME_TYPE, f.mimeType.ifBlank { "application/octet-stream" })
            add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME)
            add(Document.COLUMN_SIZE, f.sizeBytes)
            add(Document.COLUMN_LAST_MODIFIED, f.modifiedAt)
        }
    }

    private companion object {
        const val ROOT = "root"
        val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY,
            Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES,
        )
        val DOC_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
    }
}
