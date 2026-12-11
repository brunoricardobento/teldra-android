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
            val list = json.decodeFromString(FileList.serializer(), getJson(url, auth.accessToken()))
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

    /** Envia [file]: substitui o conteúdo de [replaceId] ou cria um ficheiro novo em [parentId]. */
    fun upload(file: File, name: String, parentId: String?, replaceId: String? = null, mime: String = "application/octet-stream"): GDriveItem {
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
        c.setRequestProperty("X-Upload-Content-Length", file.length().toString())
        c.outputStream.use { it.write(meta.toByteArray()) }
        if (c.responseCode !in 200..299) throw GDriveException(c.responseCode, c.errorStream?.bufferedReader()?.readText()?.take(300).orEmpty())
        val location = c.getHeaderField("Location") ?: throw GDriveException(500, "Sem endereço de envio")
        val up = URL(location).openConnection() as HttpURLConnection
        up.requestMethod = "PUT"
        up.doOutput = true
        up.connectTimeout = 30_000
        up.readTimeout = 120_000
        up.setFixedLengthStreamingMode(file.length())
        up.setRequestProperty("Content-Type", mime)
        file.inputStream().use { input -> up.outputStream.use { input.copyTo(it, 256 * 1024) } }
        val code = up.responseCode
        val text = (if (code in 200..299) up.inputStream else up.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) throw GDriveException(code, text.take(300))
        return json.decodeFromString(GDriveItem.serializer(), text).also { cache[it.id] = it }
    }

    fun createFolder(parentId: String, name: String): GDriveItem {
        val body = """{"name":${quote(name)},"mimeType":"${GDriveItem.FOLDER}","parents":["$parentId"]}"""
        return json.decodeFromString(GDriveItem.serializer(), send("POST", "$API/files?supportsAllDrives=true&fields=$FIELDS", body))
            .also { cache[it.id] = it }
    }

    fun rename(id: String, name: String): GDriveItem =
        json.decodeFromString(GDriveItem.serializer(), send("PATCH", "$API/files/${enc(id)}?supportsAllDrives=true&fields=$FIELDS", """{"name":${quote(name)}}"""))
            .also { cache[it.id] = it }

    /** Para o Lixo do Drive (recuperável durante 30 dias). */
    fun trash(id: String) {
        send("PATCH", "$API/files/${enc(id)}?supportsAllDrives=true&fields=id", """{"trashed":true}""")
        cache.remove(id)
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
