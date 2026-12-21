package com.drdisagree.teledrive.core.gdrive

import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Um ficheiro ou pasta do Google Drive. */
@Serializable
data class GDriveItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long? = null,
    val modifiedTime: String? = null,
    val parents: List<String>? = null,
    val webViewLink: String? = null,
    val shortcutDetails: Shortcut? = null,
) {
    @Serializable
    data class Shortcut(val targetId: String? = null, val targetMimeType: String? = null)

    /** Atalhos de pasta comportam-se como pastas; os de ficheiro abrem o ficheiro de destino. */
    val targetId: String get() = shortcutDetails?.targetId ?: id
    val targetMime: String get() = shortcutDetails?.targetMimeType ?: mimeType
    val isFolder: Boolean get() = targetMime == FOLDER
    /** Documentos, folhas e apresentações do Google: não se descarregam, abrem-se no Google. */
    val isGoogleDoc: Boolean get() = targetMime.startsWith("application/vnd.google-apps.") && !isFolder
    val extension: String get() = name.substringAfterLast('.', "").lowercase()

    companion object { const val FOLDER = "application/vnd.google-apps.folder" }
}

@Serializable
private data class FileList(val files: List<GDriveItem> = emptyList(), val nextPageToken: String? = null)

/**
 * Pedidos à API do Google Drive (v3) com a conta de [GDriveAuth]. Sem bibliotecas
 * extra: HttpURLConnection, como no resto do Teldra Android.
 *
 * Guarda os metadados dos ficheiros vistos ([cached]) para o leitor, o servidor do
 * Chromecast/VLC e o seletor de ficheiros saberem o nome e o tamanho sem novo pedido.
 */
class GDriveApi(private val auth: GDriveAuth) {

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, GDriveItem>()

    fun cached(id: String): GDriveItem? = cache[id]

    /** Última lista vista de cada pasta: o ecrã mostra-a logo e atualiza por baixo. */
    private val folderLists = ConcurrentHashMap<String, List<GDriveItem>>()

    fun cachedList(folderId: String): List<GDriveItem>? = folderLists[folderId]

    /** Algo mudou no Drive por esta app: a próxima lista de cada pasta vem da Internet. */
    private fun forgetLists() = folderLists.clear()

    /** Espaço do Drive: (usado, limite) em bytes; limite -1 = sem limite. */
    fun quota(): Pair<Long, Long> {
        val text = getJson("$API/about?fields=storageQuota", auth.accessToken())
        val q = kotlinx.serialization.json.Json.parseToJsonElement(text)
            .let { (it as kotlinx.serialization.json.JsonObject)["storageQuota"] as kotlinx.serialization.json.JsonObject }
        fun num(k: String) = (q[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
        return (num("usage") ?: 0L) to (num("limit") ?: -1L)
    }

    fun list(folderId: String): List<GDriveItem> =
        query("'${folderId.replace("'", "\\'")}' in parents and trashed = false")
            .also { folderLists[folderId] = it }

    fun sharedWithMe(): List<GDriveItem> = query("sharedWithMe = true and trashed = false")

    fun search(text: String): List<GDriveItem> =
        query("name contains '${text.replace("\\", "\\\\").replace("'", "\\'")}' and trashed = false", limit = 300)

    fun get(id: String): GDriveItem {
        cache[id]?.let { return it }
        val body = getJson("$API/files/${enc(id)}?supportsAllDrives=true&fields=$FIELDS", auth.accessToken())
        return json.decodeFromString(GDriveItem.serializer(), body).also { cache[it.id] = it }
    }

    private fun query(q: String, limit: Int = Int.MAX_VALUE): List<GDriveItem> {
        val out = ArrayList<GDriveItem>()
        var page: String? = null
        do {
            val url = "$API/files?q=${enc(q)}&pageSize=1000&orderBy=folder,name_natural" +
                "&supportsAllDrives=true&includeItemsFromAllDrives=true" +
                "&fields=nextPageToken,files($FIELDS)" + (page?.let { "&pageToken=${enc(it)}" } ?: "")
            // 401 com um token ainda dentro do prazo: a conta foi desligada na Google. Renovar diz porquê.
            val text = try {
                getJson(url, auth.accessToken())
            } catch (e: GDriveException) {
                if (e.code != 401 || !auth.account.value.usable) throw e
                auth.expireAccess()
                getJson(url, auth.accessToken())
            }
            val list = json.decodeFromString(FileList.serializer(), text)
            list.files.forEach { cache[it.id] = it }
            out += list.files
            page = list.nextPageToken
        } while (page != null && out.size < limit)
        return out
    }

    /** Lê o ficheiro a partir de [position] ([length] bytes, ou até ao fim se null). */
    fun open(id: String, position: Long = 0, length: Long? = null): InputStream {
        val c = connect("$API/files/${enc(id)}?alt=media&supportsAllDrives=true")
        if (position > 0 || length != null) {
            c.setRequestProperty("Range", "bytes=$position-" + (length?.let { position + it - 1 } ?: ""))
        }
        val code = c.responseCode
        if (code !in 200..299) throw GDriveException(code, c.errorStream?.bufferedReader()?.readText()?.take(300).orEmpty())
        return c.inputStream
    }

    /** Descarrega para [target] (usado para abrir noutra app e no seletor de ficheiros). */
    fun download(id: String, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".parte")
        open(id).use { input -> tmp.outputStream().use { input.copyTo(it, 256 * 1024) } }
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }

    /**
     * Envia [file]: substitui o conteúdo de [replaceId] ou cria um ficheiro novo em [parentId].
     * Sobe em blocos de 8 MB (como o Teldra PC): uma ligação que cai a meio retoma no último byte
     * que a Google confirmou, em vez de recomeçar do zero. [onProgress] recebe (enviados, total).
     */
    fun upload(
        file: File, name: String, parentId: String?, replaceId: String? = null,
        mime: String = "application/octet-stream", onProgress: ((Long, Long) -> Unit)? = null,
    ): GDriveItem {
        val total = file.length()
        val meta = if (replaceId != null) "{}" else
            """{"name":${quote(name)}""" +
                (parentId?.let { ""","parents":["$it"]""" } ?: "") + "}"
        val start = if (replaceId != null) "$UPLOAD/files/${enc(replaceId)}?uploadType=resumable&supportsAllDrives=true&fields=$FIELDS"
        else "$UPLOAD/files?uploadType=resumable&supportsAllDrives=true&fields=$FIELDS"
        val c = connect(start)
        c.requestMethod = "POST"
        if (replaceId != null) c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.setRequestProperty("X-Upload-Content-Type", mime)
        c.setRequestProperty("X-Upload-Content-Length", total.toString())
        c.outputStream.use { it.write(meta.toByteArray()) }
        if (c.responseCode !in 200..299) throw GDriveException(c.responseCode, c.errorStream?.bufferedReader()?.readText()?.take(300).orEmpty())
        val location = c.getHeaderField("Location") ?: throw GDriveException(500, auth.text(com.drdisagree.teledrive.R.string.gdrive_err_no_upload_url))

        var offset = 0L
        var failures = 0
        val buf = ByteArray(UPLOAD_CHUNK)
        java.io.RandomAccessFile(file, "r").use { raf ->
            while (true) {
                val len = minOf(UPLOAD_CHUNK.toLong(), total - offset).toInt()
                val up = (URL(location).openConnection() as HttpURLConnection).apply {
                    requestMethod = "PUT"
                    doOutput = true
                    connectTimeout = 30_000
                    readTimeout = 120_000
                    setFixedLengthStreamingMode(len.toLong())
                    setRequestProperty("Content-Type", mime)
                    if (total > 0) setRequestProperty("Content-Range", "bytes $offset-${offset + len - 1}/$total")
                }
                val code = try {
                    raf.seek(offset)
                    raf.readFully(buf, 0, len)
                    up.outputStream.use { it.write(buf, 0, len) }
                    up.responseCode
                } catch (e: java.io.IOException) {
                    // Ligação caiu: pergunta à Google até onde chegou e continua daí.
                    if (++failures > UPLOAD_RETRIES) throw e
                    Thread.sleep(1000L * failures)
                    offset = confirmedBytes(location, total) ?: throw e
                    onProgress?.invoke(offset, total)
                    continue
                }
                when {
                    code == 308 -> {
                        offset = rangeEnd(up.getHeaderField("Range")) ?: (offset + len)
                        failures = 0
                        onProgress?.invoke(offset, total)
                    }
                    code in 200..299 -> {
                        onProgress?.invoke(total, total)
                        forgetLists()
                        val text = up.inputStream.bufferedReader().readText()
                        return json.decodeFromString(GDriveItem.serializer(), text).also { cache[it.id] = it }
                    }
                    code >= 500 && ++failures <= UPLOAD_RETRIES -> {
                        Thread.sleep(1000L * failures)
                        offset = confirmedBytes(location, total) ?: offset
                    }
                    else -> throw GDriveException(code, up.errorStream?.bufferedReader()?.readText()?.take(300).orEmpty())
                }
            }
        }
    }

    /** Bytes que a Google já guardou numa sessão de envio (null se não souber). */
    private fun confirmedBytes(location: String, total: Long): Long? = runCatching {
        val q = (URL(location).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 60_000
            setFixedLengthStreamingMode(0)
            setRequestProperty("Content-Range", "bytes */$total")
        }
        q.outputStream.close()
        if (q.responseCode == 308) rangeEnd(q.getHeaderField("Range")) ?: 0L else null
    }.getOrNull()

    /** "bytes=0-8388607" → 8388608 (o byte seguinte a enviar). */
    private fun rangeEnd(range: String?): Long? =
        range?.substringAfterLast('-')?.trim()?.toLongOrNull()?.plus(1)

    fun createFolder(parentId: String, name: String): GDriveItem {
        val body = """{"name":${quote(name)},"mimeType":"${GDriveItem.FOLDER}","parents":["$parentId"]}"""
        return json.decodeFromString(GDriveItem.serializer(), send("POST", "$API/files?supportsAllDrives=true&fields=$FIELDS", body))
            .also { cache[it.id] = it; forgetLists() }
    }

    fun rename(id: String, name: String): GDriveItem =
        json.decodeFromString(GDriveItem.serializer(), send("PATCH", "$API/files/${enc(id)}?supportsAllDrives=true&fields=$FIELDS", """{"name":${quote(name)}}"""))
            .also { cache[it.id] = it; forgetLists() }

    /** Para o Lixo do Drive (recuperável durante 30 dias). */
    fun trash(id: String) {
        send("PATCH", "$API/files/${enc(id)}?supportsAllDrives=true&fields=id", """{"trashed":true}""")
        cache.remove(id)
        forgetLists()
    }

    private fun send(method: String, url: String, body: String): String {
        val c = connect(url)
        c.requestMethod = if (method == "PATCH") "POST" else method
        if (method == "PATCH") c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) throw GDriveException(code, text.take(300))
        return text
    }

    private fun connect(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer ${auth.accessToken()}")
        }

    private fun quote(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FIELDS = "id,name,mimeType,size,modifiedTime,parents,webViewLink,shortcutDetails"
        const val ID_PREFIX = "gd:"
        /** Blocos de envio: múltiplo de 256 KB, como pede a Google (o PC usa o mesmo, UPLOAD_CHUNK em gdrive.js). */
        private const val UPLOAD_CHUNK = 8 * 1024 * 1024
        private const val UPLOAD_RETRIES = 5

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        fun getJson(url: String, token: String): String {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("Authorization", "Bearer $token")
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) throw GDriveException(code, text.take(300))
            return text
        }
    }
}
