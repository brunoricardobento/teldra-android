package com.drdisagree.teledrive.core.music

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.google.android.gms.cast.MediaQueueItem
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

/**
 * Pequeno servidor HTTP na rede local para o Chromecast, a Android TV ou o Nest
 * Mini irem buscar as músicas ao telemóvel: o recetor do Google só sabe abrir
 * endereços http, e as músicas do Teldra vêm do Telegram (em partes, às vezes
 * cifradas) ou de uma cópia local. Cada pedido «/<chave>/<id do ficheiro>» é
 * servido pela mesma fonte do leitor ([MusicDataSourceFactory]), com Range para
 * o recetor poder saltar no tempo.
 *
 * A chave aleatória muda a cada arranque da app, para mais ninguém na rede
 * conseguir pedir ficheiros.
 */
@UnstableApi
class CastStreamServer(
    private val fileRepository: FileRepository,
    private val dataSourceFactory: MusicDataSourceFactory,
    private val context: android.content.Context,
) {
    // A servir a TV com o ecrã bloqueado: o processador e o Wi-Fi não podem adormecer.
    private val wake by lazy {
        context.getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "teldra:servir-tv").apply { setReferenceCounted(false) }
    }
    private val wifi by lazy {
        @Suppress("DEPRECATION")
        context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            ?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "teldra:servir-tv")?.apply { setReferenceCounted(false) }
    }
    private val serving = java.util.concurrent.atomic.AtomicInteger(0)
    private val releaser = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "teldra-cast-locks").apply { isDaemon = true } }
    private var releaseTask: java.util.concurrent.ScheduledFuture<*>? = null

    @Synchronized private fun holdLocks() {
        releaseTask?.cancel(false); releaseTask = null
        runCatching { if (!wake.isHeld) wake.acquire(60 * 60 * 1000L) }
        runCatching { wifi?.let { if (!it.isHeld) it.acquire() } }
    }

    /** Larga os locks 2 min depois do último pedido (a TV pede aos bocados, com pausas). */
    @Synchronized private fun scheduleRelease() {
        if (serving.get() > 0) return
        releaseTask?.cancel(false)
        releaseTask = releaser.schedule({
            synchronized(this) {
                if (serving.get() == 0) {
                    runCatching { if (wake.isHeld) wake.release() }
                    runCatching { wifi?.let { if (it.isHeld) it.release() } }
                }
            }
        }, 2, java.util.concurrent.TimeUnit.MINUTES)
    }
    private val token = UUID.randomUUID().toString().replace("-", "")
    private var server: ServerSocket? = null
    /** Hora do último pedido válido do recetor (para avisar quando a TV não chega ao telemóvel). */
    @Volatile var lastRequestAtMs: Long = 0L
        private set

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "teldra-cast").apply { isDaemon = true } }

    /** Endereço da música para o recetor, ou null se o telemóvel não estiver numa rede local. */
    fun urlFor(fileId: String, fileName: String): String? {
        val ip = lanAddress() ?: return null
        return build(ip, fileId, fileName)
    }

    /** Endereço só dentro do telemóvel (para o leitor VLC interno). */
    fun localUrlFor(fileId: String, fileName: String): String = build("127.0.0.1", fileId, fileName)

    @Synchronized
    private fun build(host: String, fileId: String, fileName: String): String {
        val socket = server ?: ServerSocket(0).also { s ->
            server = s
            pool.execute { accept(s) }
        }
        val ext = fileName.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.let { ".$it" }.orEmpty()
        return "http://$host:${socket.localPort}/$token/${Uri.encode(fileId)}$ext"
    }

    /** Where the picture can start at or before [atMs]; null when this film cannot be converted. Reads the file: off the main thread. */
    fun convertedStartUs(fileId: String, audio: Int, trackId: Int, atMs: Long): Long? = runCatching {
        com.drdisagree.teledrive.core.cast.SoundConverter(dataSourceFactory, MusicDataSourceFactory.uriFor(fileId), audio, trackId).startUs(atMs)
    }.onFailure { com.drdisagree.teledrive.presentation.preview.CastLog.i(context, "conversão do som impossível: ${it.message}") }.getOrNull()

    /** The film from [startUs] on, with its picture and the sound of track [audio] (number [trackId] in the file) converted to AAC. */
    fun convertedUrlFor(fileId: String, audio: Int, trackId: Int, startUs: Long, totalMs: Long): String? =
        urlFor("$fileId$CONVERTED${audio}x${trackId}_${startUs}_$totalMs", "x.mp4")

    /** Whether [address] is this video, sent by this run of the app in any form. */
    fun isUrlOf(address: String?, fileId: String): Boolean {
        val name = address?.substringAfter("/$token/", "")?.takeIf { it.isNotEmpty() }?.let(Uri::decode) ?: return false
        return name.startsWith(fileId) && name.substring(fileId.length).let { it.isEmpty() || it.startsWith(".") || it.startsWith(CONVERTED) }
    }

    /** A text track of the video on the TV, filled in later (see CastVideo). */
    fun slotUrlFor(key: String): String? = urlFor(SLOT + key, "x.vtt")

    fun insideTextOf(fileId: String, trackId: Int) =
        com.drdisagree.teledrive.core.cast.InsideText(dataSourceFactory, MusicDataSourceFactory.uriFor(fileId), trackId)

    private var converting: Socket? = null

    /** Made while it is sent: no size and no ranges. The TV may ask twice; the last request wins. */
    private fun serveConverted(client: Socket, out: OutputStream, method: String, fileId: String, audio: Int, trackId: Int, startUs: Long, totalMs: Long) {
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nAccept-Ranges: none\r\nCache-Control: no-cache\r\n" +
                "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.flush()
        if (method == "HEAD") return
        synchronized(this) { converting.also { converting = client } }?.let { runCatching { it.close() } }
        val log = com.drdisagree.teledrive.presentation.preview.CastLog
        try {
            log.i(context, "a converter só o som (faixa ${audio + 1}) desde ${startUs / 1_000_000} s")
            com.drdisagree.teledrive.core.cast.SoundConverter(dataSourceFactory, MusicDataSourceFactory.uriFor(fileId), audio, trackId).write(startUs, totalMs, out)
            out.flush()
            log.i(context, "conversão do som chegou ao fim")
        } catch (e: java.net.SocketException) {
            // The TV closed the connection: it stopped, or jumped to another point.
        } catch (e: Throwable) {
            log.i(context, "conversão do som falhou: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
        } finally {
            synchronized(this) { if (converting === client) converting = null }
        }
    }

    /** Uma legenda convertida para WebVTT, só dentro do telemóvel (leitor normal com atraso, VLC). */
    fun localSubtitleUrlFor(fileId: String, delayMs: Long = 0L): String = localUrlFor(vttId(fileId, delayMs), "x.vtt")

    /** O que cada vídeo enviado a uma TV DLNA leva nos cabeçalhos: o tipo com o nome que ela conhece e a legenda. */
    private class DlnaHead(val mime: String, val srtUrl: String?)
    private val dlnaHeads = java.util.concurrent.ConcurrentHashMap<String, DlnaHead>()

    /** Endereço de um vídeo para uma TV DLNA (as respostas levam os cabeçalhos DLNA; as do Chromecast não mudam). */
    fun dlnaUrlFor(fileId: String, fileName: String, mime: String, srtUrl: String?): String? {
        dlnaHeads[fileId] = DlnaHead(mime, srtUrl)
        return urlFor(fileId + DLNA, fileName)
    }

    /** Legenda em SRT (o único formato que as TVs DLNA mostram). */
    fun srtUrlFor(fileId: String, delayMs: Long = 0L): String? =
        urlFor(fileId + (if (delayMs != 0L) "$DELAY$delayMs" else "") + SRT, "x.srt")

    /**
     * Files sent to the Chromecast under the MP4 name: its receiver does not know Matroska, but reads
     * the .mkv when the codecs fit (same as the PC version).
     */
    private val sentAsMp4 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun announceAsMp4(fileId: String, on: Boolean) { if (on) sentAsMp4.add(fileId) else sentAsMp4.remove(fileId) }

    private fun vttId(fileId: String, delayMs: Long, line: Int = 88) =
        fileId + (if (delayMs != 0L) "$DELAY$delayMs" else "") + (if (line != 88) "$LINE$line" else "") + VTT

    private fun accept(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            pool.execute {
                serving.incrementAndGet(); holdLocks()
                try { runCatching { client.use(::handle) } } finally { serving.decrementAndGet(); scheduleRelease() }
            }
        }
    }

    private fun handle(client: Socket) {
        client.soTimeout = 30_000
        val input = BufferedInputStream(client.getInputStream())
        val out = BufferedOutputStream(client.getOutputStream(), 64 * 1024)
        val requestLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty().substringBefore('?').trimStart('/').split('/')
        if (path.size != 2 || path[0] != token || (method != "GET" && method != "HEAD")) {
            android.util.Log.w("TeldraCast", "pedido recusado: $requestLine de ${client.inetAddress?.hostAddress}")
            return status(out, "404 Not Found")
        }
        lastRequestAtMs = System.currentTimeMillis()
        android.util.Log.i("TeldraCast", "$method ${path[1]} range=${headers["range"]} de ${client.inetAddress?.hostAddress}")
        val asked = Uri.decode(path[1]).let { id ->
            // Tira a extensão que se juntou ao endereço (só serve para o recetor reconhecer o tipo).
            val dot = id.lastIndexOf('.')
            if (dot > 0 && id.length - dot <= 6) id.substring(0, dot) else id
        }
        CONVERTED_ID.matchEntire(asked)?.let { m ->
            val (id, audio, trackId, startUs, totalMs) = m.destructured
            return serveConverted(client, out, method, id, audio.toInt(), trackId.toInt(), startUs.toLong(), totalMs.toLong())
        }
        if (asked.startsWith(SLOT)) {
            val text = com.drdisagree.teledrive.core.cast.CastVideo.slot(asked.removePrefix(SLOT)) ?: return status(out, "404 Not Found")
            return sendText(out, method, text, "text/vtt")
        }
        if (asked.endsWith(SRT)) {
            val id = asked.removeSuffix(SRT)
            val cut = id.lastIndexOf(DELAY)
            val delay = if (cut > 0) id.substring(cut + DELAY.length).toLongOrNull() else null
            return serveVtt(out, if (delay != null) id.substring(0, cut) else id, method, delay ?: 0L, srt = true)
        }
        val fileId = asked.removeSuffix(DLNA)
        val dlna = if (asked.endsWith(DLNA)) dlnaHeads[fileId] else null
        if (fileId.endsWith(VTT)) {
            var id = fileId.removeSuffix(VTT)
            // Altura das deixas («~l<NN>», posição escolhida no menu das legendas).
            val lineCut = id.lastIndexOf(LINE)
            val line = if (lineCut > 0) id.substring(lineCut + LINE.length).toIntOrNull() else null
            if (line != null) id = id.substring(0, lineCut)
            val cut = id.lastIndexOf(DELAY)
            val delay = if (cut > 0) id.substring(cut + DELAY.length).toLongOrNull() else null
            return serveVtt(out, if (delay != null) id.substring(0, cut) else id, method, delay ?: 0L, line ?: 88)
        }
        val file = info(fileId) ?: return status(out, "404 Not Found")
        val total = file.size
        val mime = dlna?.mime ?: "video/mp4".takeIf { fileId in sentAsMp4 } ?: CastMime.of(file.name).takeIf { !it.startsWith("audio/") && !it.startsWith("video/") }
            ?: file.mime.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
            ?: CastMime.of(file.name)

        var start = 0L
        var end = total - 1
        val range = headers["range"]
        val partial = range != null && range.startsWith("bytes=")
        if (partial) {
            val spec = range!!.removePrefix("bytes=").substringBefore(',')
            val a = spec.substringBefore('-').trim()
            val b = spec.substringAfter('-', "").trim()
            if (a.isEmpty() && b.isNotEmpty()) {
                start = (total - b.toLong()).coerceAtLeast(0)
            } else {
                start = a.toLongOrNull() ?: 0
                if (b.isNotEmpty()) end = minOf(b.toLong(), total - 1)
            }
            if (start >= total || start > end) {
                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush(); return
            }
        }
        val length = end - start + 1
        val head = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: $length\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (partial) append("Content-Range: bytes $start-$end/$total\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            if (dlna != null) {
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: ${com.drdisagree.teledrive.core.dlna.Dlna.FEATURES}\r\n")
                dlna.srtUrl?.let { append("CaptionInfo.sec: $it\r\n") }
            }
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray())
        if (method == "HEAD") { out.flush(); return }

        val source = dataSourceFactory.createDataSource()
        try {
            source.open(
                DataSpec.Builder()
                    .setUri(MusicDataSourceFactory.uriFor(fileId))
                    .setPosition(start)
                    .setLength(length)
                    .build()
            )
            val buffer = ByteArray(64 * 1024)
            var left = length
            while (left > 0) {
                val n = source.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, n)
                left -= n
            }
            out.flush()
        } finally {
            runCatching { source.close() }
        }
    }

    /** Tamanho do ficheiro (0 se não se souber). */
    fun sizeOf(fileId: String): Long = runCatching { info(fileId)?.size }.getOrNull() ?: 0L

    /**
     * Lê [length] bytes a partir de [start] e deita-os fora: a cache do Telegram fica com
     * esse pedaço, e a TV (ou o VLC) depois lê-o depressa. [keepGoing] recebe o que já se
     * leu e devolve false para parar. Devolve os bytes lidos.
     */
    fun prefetch(fileId: String, start: Long, length: Long, keepGoing: (Long) -> Boolean): Long {
        val source = dataSourceFactory.createDataSource()
        var done = 0L
        try {
            source.open(DataSpec.Builder().setUri(MusicDataSourceFactory.uriFor(fileId)).setPosition(start).setLength(length).build())
            val buffer = ByteArray(256 * 1024)
            while (done < length && keepGoing(done)) {
                val n = source.read(buffer, 0, minOf(buffer.size.toLong(), length - done).toInt())
                if (n == C.RESULT_END_OF_INPUT) break
                done += n
            }
            keepGoing(done)
        } catch (e: Exception) {
            android.util.Log.w("TeldraCast", "pré-leitura falhou: ${e.message}")
        } finally {
            runCatching { source.close() }
        }
        return done
    }

    private fun serveVtt(out: OutputStream, fileId: String, method: String, delayMs: Long = 0L, line: Int = 88, srt: Boolean = false) {
        val text = runCatching { webVttOf(fileId) }.getOrNull() ?: return status(out, "404 Not Found")
        val vtt = com.drdisagree.teledrive.core.video.shiftWebVtt(text, delayMs)
        if (srt) sendText(out, method, com.drdisagree.teledrive.core.dlna.Dlna.vttToSrt(vtt), "text/srt")
        else sendText(out, method, com.drdisagree.teledrive.core.video.placeWebVtt(vtt, line), "text/vtt")
    }

    /** A subtitle file as WebVTT, or null when it cannot be read. Off the main thread. */
    fun webVttOf(fileId: String): String? {
        val local = com.drdisagree.teledrive.core.video.VideoSubtitleChoices.localUri(fileId)
        val bytes = if (local != null) {
            // Legenda escolhida no telemóvel (o tamanho vê-se antes de ler: pode ser um ficheiro qualquer).
            context.contentResolver.openInputStream(local)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_SUBTITLE) return null
                }
                buf.toByteArray()
            }
        } else readSubtitle(fileId)
        return bytes?.let { toWebVtt(decodeText(it)) }
    }

    private fun sendText(out: OutputStream, method: String, text: String, type: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray()
        )
        if (method != "HEAD") out.write(body)
        out.flush()
    }

    private fun readSubtitle(fileId: String): ByteArray? {
        val file = info(fileId) ?: return null
        if (file.size > MAX_SUBTITLE) return null
        val source = dataSourceFactory.createDataSource()
        return try {
            source.open(DataSpec.Builder().setUri(MusicDataSourceFactory.uriFor(fileId)).build())
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = source.read(chunk, 0, chunk.size)
                if (n == C.RESULT_END_OF_INPUT) break
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        } finally {
            runCatching { source.close() }
        }
    }

    private class Info(val name: String, val size: Long, val mime: String)

    /** Nome, tamanho e tipo: do disco do Telegram, ou do Google Drive para os ids «gd:…». */
    private fun info(fileId: String): Info? {
        if (fileId.startsWith(com.drdisagree.teledrive.core.gdrive.GDriveApi.ID_PREFIX)) {
            val api = org.koin.core.context.GlobalContext.get().get<com.drdisagree.teledrive.core.gdrive.GDriveApi>()
            val item = runCatching { api.get(fileId.removePrefix(com.drdisagree.teledrive.core.gdrive.GDriveApi.ID_PREFIX)) }.getOrNull() ?: return null
            return Info(item.name, item.size ?: 0L, item.mimeType)
        }
        val file = runBlocking { fileRepository.getFile(fileId) } ?: return null
        return Info(file.name, file.sizeBytes, file.mimeType)
    }

    private fun status(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private companion object {
        const val MAX_SUBTITLE = 4 * 1024 * 1024
        const val VTT = "~vtt"
        const val SRT = "~srt"
        const val DLNA = "~tv"
        const val DELAY = "~d"
        const val LINE = "~l"
        const val CONVERTED = "~c"
        val CONVERTED_ID = Regex("(.+)~c(\\d+)x(\\d+)_(\\d+)_(\\d+)")
        const val SLOT = "slot~"

        /** UTF-8 (com ou sem BOM) ou, se não for válido, Windows-1252 (legendas antigas). */
        fun decodeText(bytes: ByteArray): String =
            runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
                .getOrElse { String(bytes, charset("windows-1252")) }
                .removePrefix("\uFEFF")

        /** SRT → WebVTT: cabeçalho e vírgula dos milissegundos trocada por ponto. */
        fun toWebVtt(text: String): String {
            val t = text.replace("\r\n", "\n")
            if (t.trimStart().startsWith("WEBVTT")) return t
            return "WEBVTT\n\n" + t.replace(Regex("(\\d{1,2}:\\d{2}:\\d{2}),(\\d{3})"), "$1.$2")
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return null
        }
    }

    /** IPv4 do telemóvel na rede local (Wi-Fi ou Ethernet), preferindo o Wi-Fi. */
    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("eth")) 1 else 2 }
            .flatMap { ni -> ni.inetAddresses.toList().map { ni to it } }
            .let { all ->
                // Primeiro um IP privado (192.168…, 10…, 172.16…); senão qualquer IPv4 (redes pouco comuns).
                all.firstOrNull { (_, a) -> a is Inet4Address && a.isSiteLocalAddress }
                    ?: all.firstOrNull { (_, a) -> a is Inet4Address && !a.isLinkLocalAddress }
            }
            ?.second?.hostAddress
    }.getOrNull()
}

/** Tipo MIME pela extensão, para o recetor do Google saber o que vai tocar. */
object CastMime {
    fun of(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "m4b", "aac", "alac" -> "audio/mp4"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "webm", "weba" -> "audio/webm"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "srt" -> "application/x-subrip"
        "vtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        else -> "audio/mpeg"
    }
}

/**
 * Converte as músicas do leitor (URI «teldra-music://») para o Cast: troca o
 * endereço pelo do [CastStreamServer] e põe o tipo MIME. No regresso ao
 * telemóvel volta a pôr o URI do leitor.
 */
@UnstableApi
class TeldraCastConverter(private val server: CastStreamServer) : MediaItemConverter {
    private val base = DefaultMediaItemConverter()

    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        val track = MusicItems.trackOf(mediaItem)
        val name = track.path.substringAfterLast('/')
        val url = server.urlFor(mediaItem.mediaId, name)
        val item = if (url == null) mediaItem else mediaItem.buildUpon()
            .setUri(url)
            .setMimeType(CastMime.of(name))
            .build()
        return asMusic(base.toMediaQueueItem(item))
    }

    /**
     * O conversor do media3 marca tudo como filme (MEDIA_TYPE_MOVIE): a app julgava que a
     * TV mostrava um vídeo e esvaziava o leitor de música (a app caía). Fica «música».
     */
    private fun asMusic(q: MediaQueueItem): MediaQueueItem = runCatching {
        val info = q.media ?: return q
        val old = info.metadata
        val meta = com.google.android.gms.cast.MediaMetadata(com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MUSIC_TRACK)
        old?.keySet()?.forEach { k -> runCatching { old.getString(k)?.let { meta.putString(k, it) } } }
        old?.images?.forEach { meta.addImage(it) }
        val newInfo = com.google.android.gms.cast.MediaInfo.Builder(info.contentId)
            .apply { info.contentUrl?.let { setContentUrl(it) } }
            .setStreamType(info.streamType)
            .setContentType(info.contentType)
            .setMetadata(meta)
            .setStreamDuration(info.streamDuration)
            .apply { info.customData?.let { setCustomData(it) } }
            .apply { info.mediaTracks?.let { setMediaTracks(it) } }
            .build()
        MediaQueueItem.Builder(newInfo)
            .setAutoplay(q.autoplay)
            .setStartTime(q.startTime)
            .setPreloadTime(q.preloadTime)
            .apply { q.customData?.let { setCustomData(it) } }
            .build()
    }.getOrDefault(q)

    /**
     * Também recebe o que outros modos puseram na TV (foto, vídeo, VLC), sem os dados do
     * media3: nunca pode falhar, senão a app caía ao passar desses modos para a música.
     */
    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem = runCatching {
        val item = base.toMediaItem(mediaQueueItem)
        item.buildUpon().setUri(MusicDataSourceFactory.uriFor(item.mediaId)).setMimeType(null).build()
    }.getOrElse { e ->
        android.util.Log.w("TeldraCast", "item da TV que não é música do Teldra: ${e.message}")
        val id = mediaQueueItem.media?.contentId?.takeIf { it.isNotBlank() } ?: "tv:${mediaQueueItem.itemId}"
        MediaItem.Builder().setMediaId(id).setUri(MusicDataSourceFactory.uriFor(id)).build()
    }
}
