package com.drdisagree.teledrive.core.gdrive

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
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
import com.drdisagree.teledrive.R
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/**
 * O Google Drive do Teldra no seletor de ficheiros do Android: qualquer app pode
 * abrir, editar e gravar ficheiros do Drive (o Drive guarda as versões antigas),
 * criar pastas e ficheiros, mudar o nome e mandar para o Lixo do Drive.
 *
 * Ler não descarrega o ficheiro todo (lê aos bocados, com Range). Gravar escreve
 * numa cópia local e envia-a ao fechar, para o mesmo ficheiro do Drive.
 *
 * Identificadores: «g:<id do Drive>»; a raiz é «g:root» (O meu disco).
 */
class GDriveDocumentsProvider : DocumentsProvider() {

    private val koin get() = GlobalContext.get()
    private val api: GDriveApi get() = koin.get()
    private val auth: GDriveAuth get() = koin.get()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioThread by lazy { HandlerThread("teldra-gdrive").apply { start() } }
    private val ioHandler by lazy { Handler(ioThread.looper) }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: ROOT_COLUMNS)
        if (GlobalContext.getOrNull() == null || !auth.account.value.signedIn) return c
        c.newRow().apply {
            add(Root.COLUMN_ROOT_ID, "gdrive")
            add(Root.COLUMN_DOCUMENT_ID, ROOT)
            add(Root.COLUMN_TITLE, "Google Drive")
            add(Root.COLUMN_SUMMARY, auth.account.value.email ?: context!!.getString(R.string.app_name))
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_SEARCH)
            add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return c
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        if (documentId == ROOT) {
            c.newRow().apply {
                add(Document.COLUMN_DOCUMENT_ID, ROOT)
                add(Document.COLUMN_DISPLAY_NAME, "Google Drive")
                add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                add(Document.COLUMN_FLAGS, Document.FLAG_DIR_SUPPORTS_CREATE)
            }
        } else {
            add(c, item(documentId))
        }
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        val parent = if (parentDocumentId == ROOT) "root" else item(parentDocumentId).targetId
        runCatching { api.list(parent) }.getOrElse { throw FileNotFoundException(it.message) }
            .filterNot { it.isGoogleDoc }
            .forEach { add(c, it) }
        c.setNotificationUri(context!!.contentResolver, DocumentsContract.buildChildDocumentsUri(authority(context!!), parentDocumentId))
        return c
    }

    override fun querySearchDocuments(rootId: String, query: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DOC_COLUMNS)
        runCatching { api.search(query) }.getOrDefault(emptyList()).filterNot { it.isGoogleDoc }.take(200).forEach { add(c, it) }
        return c
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val item = item(documentId)
        if (item.isFolder || item.isGoogleDoc) throw FileNotFoundException(documentId)
        val writing = mode.contains('w') || mode.contains('a')
        if (!writing) {
            val sm = context!!.getSystemService(StorageManager::class.java)
            return sm.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, Reader(item), ioHandler)
        }
        val dir = File(context!!.cacheDir, "gdrive-gravar/${UUID.randomUUID()}").apply { mkdirs() }
        val work = File(dir, item.name.replace('/', '_'))
        if (!mode.contains('t') && (mode.contains('r') || mode.contains('a'))) {
            runCatching { api.download(item.targetId, work) }.getOrElse { throw FileNotFoundException(it.message) }
        } else {
            work.createNewFile()
        }
        val before = work.lastModified() to work.length()
        return ParcelFileDescriptor.open(work, ParcelFileDescriptor.parseMode(mode), ioHandler) { error ->
            val changed = (work.lastModified() to work.length()) != before || mode.contains('t') || mode == "w"
            if (error == null && changed) {
                scope.launch {
                    runCatching { api.upload(work, item.name, null, replaceId = item.targetId, mime = item.mimeType) }
                    dir.deleteRecursively()
                    item.parents?.firstOrNull()?.let(::notifyFolder)
                }
            } else {
                dir.deleteRecursively()
            }
        }
    }

    private inner class Reader(private val item: GDriveItem) : ProxyFileDescriptorCallback() {
        private var stream: InputStream? = null
        private var position = -1L

        override fun onGetSize(): Long = item.size ?: 0L

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            try {
                if (stream == null || offset != position) {
                    runCatching { stream?.close() }
                    stream = api.open(item.targetId, offset)
                    position = offset
                }
                var done = 0
                while (done < size) {
                    val n = stream!!.read(data, done, size - done)
                    if (n < 0) break
                    done += n
                }
                position += done
                return done
            } catch (e: Exception) {
                runCatching { stream?.close() }
                stream = null
                throw ErrnoException("onRead", OsConstants.EIO)
            }
        }

        override fun onRelease() {
            runCatching { stream?.close() }
            stream = null
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = if (parentDocumentId == ROOT) "root" else item(parentDocumentId).targetId
        val created = runCatching {
            if (mimeType == Document.MIME_TYPE_DIR) api.createFolder(parent, displayName)
            else {
                val name = if (displayName.contains('.')) displayName
                else MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.let { "$displayName.$it" } ?: displayName
                val empty = File.createTempFile("vazio", null, context!!.cacheDir)
                try { api.upload(empty, name, parent, mime = mimeType) } finally { empty.delete() }
            }
        }.getOrElse { throw FileNotFoundException(it.message) }
        notifyFolder(parent)
        return "g:${created.id}"
    }

    override fun deleteDocument(documentId: String) {
        val item = item(documentId)
        runCatching { api.trash(item.id) }.getOrElse { throw FileNotFoundException(it.message) }
        item.parents?.firstOrNull()?.let(::notifyFolder)
    }

    override fun renameDocument(documentId: String, displayName: String): String? {
        val item = item(documentId)
        runCatching { api.rename(item.id, displayName) }.getOrElse { throw FileNotFoundException(it.message) }
        item.parents?.firstOrNull()?.let(::notifyFolder)
        return null
    }

    override fun getDocumentType(documentId: String): String =
        if (documentId == ROOT) Document.MIME_TYPE_DIR
        else item(documentId).let { if (it.isFolder) Document.MIME_TYPE_DIR else it.targetMime }

    private fun item(documentId: String): GDriveItem =
        runCatching { api.get(documentId.removePrefix("g:")) }.getOrElse { throw FileNotFoundException(documentId) }

    private fun notifyFolder(driveFolderId: String) {
        val ctx = context ?: return
        ctx.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(authority(ctx), "g:$driveFolderId"), null)
    }

    private fun add(c: MatrixCursor, it: GDriveItem) {
        c.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, "g:${it.id}")
            add(Document.COLUMN_DISPLAY_NAME, it.name)
            add(Document.COLUMN_MIME_TYPE, if (it.isFolder) Document.MIME_TYPE_DIR else it.targetMime)
            add(
                Document.COLUMN_FLAGS,
                if (it.isFolder) Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
                else Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
            )
            add(Document.COLUMN_SIZE, it.size)
            add(Document.COLUMN_LAST_MODIFIED, it.modifiedTime?.let { t -> runCatching { Instant.parse(t).toEpochMilli() }.getOrNull() })
        }
    }

    companion object {
        private const val ROOT = "g:root"

        fun authority(context: Context) = "${context.packageName}.gdrive"

        /** URI do ficheiro do Drive para abrir noutra app (com leitura e escrita). */
        fun uriFor(context: Context, driveId: String): Uri = DocumentsContract.buildDocumentUri(authority(context), "g:$driveId")

        private val ROOT_COLUMNS = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY,
            Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES,
        )
        private val DOC_COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )
    }
}
