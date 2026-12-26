package com.drdisagree.teledrive.core.dlna

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI

/**
 * TVs DLNA (Samsung, LG, Sony…): descrição, procura e comandos. Sem nada do Android,
 * para se testar com uma TV falsa (DlnaTest). Igual ao src/transmitir.js do PC.
 */
data class DlnaDevice(
    val udn: String,
    val name: String,
    val ip: String,
    /** Endereço da descrição (na Samsung, http://IP:9197/dmr). */
    val location: String,
    val avTransport: String,
    val avType: String,
    val rendering: String? = null,
    val renderingType: String? = null,
    val connection: String? = null,
    val connectionType: String? = null,
)

/** A TV recusou um comando. [code] é o código UPnP (705 = «Transport is locked»). */
class DlnaError(val code: Int, message: String) : IOException(message)

/** O que se manda para a TV. */
data class DlnaItem(val url: String, val mime: String, val title: String, val srtUrl: String? = null)

object Dlna {
    const val SAMSUNG_PORT = 9197
    const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    private const val SSDP_IP = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:service:AVTransport:1",
        "urn:schemas-upnp-org:device:MediaRenderer:1",
    )

    /** O mesmo formato com outro nome: a Samsung só conhece o .mkv como video/x-mkv. */
    private val SAME_MIME = listOf(
        listOf("video/x-matroska", "video/x-mkv", "video/matroska", "video/mkv"),
        listOf("video/x-msvideo", "video/avi", "video/x-avi", "video/msvideo", "video/x-divx"),
        listOf("video/mp2t", "video/vnd.dlna.mpeg-tts", "video/mpeg"),
    )

    /** Só IPv4 de redes privadas (10.x, 172.16-31.x, 192.168.x), sem zeros à esquerda. */
    fun isPrivateIpv4(ip: String): Boolean {
        val p = ip.split('.')
        if (p.size != 4 || p.any { it.isEmpty() || it.length > 3 || !it.all { c -> c in '0'..'9' } || (it.length > 1 && it[0] == '0') }) return false
        val n = p.map { it.toInt() }
        if (n.any { it > 255 }) return false
        return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
    }

    /** O endereço da descrição tem de ser http e estar no mesmo [ip]. */
    fun validLocation(ip: String, url: String): Boolean =
        runCatching { URI(url.trim()).let { it.scheme.equals("http", true) && it.host == ip && it.userInfo == null } }.getOrDefault(false)

    private fun tag(xml: String, name: String): String? =
        Regex("<(?:[\\w.-]+:)?$name(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[\\w.-]+:)?$name>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim()?.let(::unescape)

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun unescape(s: String) =
        s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /** Lê a descrição de um aparelho; null se não for um que reproduza (sem AVTransport). */
    fun parseDevice(xml: String, location: String): DlnaDevice? {
        val host = runCatching { URI(location).host }.getOrNull() ?: return null
        val services = Regex("<service>([\\s\\S]*?)</service>", RegexOption.IGNORE_CASE).findAll(xml).toList()
        fun find(kind: String) = services.firstOrNull { tag(it.value, "serviceType").orEmpty().contains(":service:$kind:") }
        // Os comandos vão sempre para o próprio aparelho, nunca para um endereço de fora.
        fun control(m: MatchResult?): String? = tag(m?.value.orEmpty(), "controlURL")
            ?.let { runCatching { URI(location).resolve(it).toString() }.getOrNull() }
            ?.takeIf { runCatching { URI(it).host == host && it.startsWith("http://") }.getOrDefault(false) }
        val av = find("AVTransport") ?: return null
        val avUrl = control(av) ?: return null
        // O nome e o UDN do aparelho que tem o serviço (pode vir dentro de outro).
        fun lastBefore(name: String) = Regex("<$name>([\\s\\S]*?)</$name>", RegexOption.IGNORE_CASE)
            .findAll(xml.substring(0, av.range.first)).lastOrNull()?.groupValues?.get(1)?.trim()?.let(::unescape)
        val rc = find("RenderingControl")
        val cm = find("ConnectionManager")
        return DlnaDevice(
            udn = lastBefore("UDN")?.takeIf { it.isNotBlank() } ?: location,
            name = lastBefore("friendlyName")?.takeIf { it.isNotBlank() } ?: host,
            ip = host,
            location = location,
            avTransport = avUrl,
            avType = tag(av.value, "serviceType").orEmpty(),
            rendering = control(rc),
            renderingType = rc?.let { tag(it.value, "serviceType") },
            connection = control(cm),
            connectionType = cm?.let { tag(it.value, "serviceType") },
        )
    }

    /** Lê a descrição em [location]. Lança IOException se não responder, null se não for uma TV. */
    fun describe(location: String, timeoutMs: Int = 3000): DlnaDevice? {
        val r = DlnaHttp.request(location, timeoutMs = timeoutMs)
        if (r.code != 200) throw IOException("HTTP ${r.code}")
        return parseDevice(r.body, location)
    }

    /** Endereço da descrição numa resposta SSDP. */
    fun locationOf(answer: String): String? =
        answer.lineSequence().firstOrNull { it.startsWith("location:", true) }?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http://", true) }

    /** Placas com IPv4 de rede privada (Wi-Fi, Ethernet). */
    fun lanInterfaces(): List<Pair<NetworkInterface, Inet4Address>> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { ni to it } }
    }.getOrDefault(emptyList())

    /** Pergunta à rede por esta placa durante [ms]; [found] recebe cada descrição nova. Bloqueia. */
    fun search(ni: NetworkInterface, address: Inet4Address, ms: Long, found: (String) -> Unit) {
        val seen = HashSet<String>()
        MulticastSocket(InetSocketAddress(address, 0)).use { s ->
            s.networkInterface = ni
            s.timeToLive = 4
            s.soTimeout = 250
            val start = System.nanoTime()
            val sendAt = ArrayDeque(listOf(0L, 700L, 1800L))
            val buffer = ByteArray(8192)
            while (true) {
                val now = (System.nanoTime() - start) / 1_000_000
                if (now >= ms) break
                if (sendAt.isNotEmpty() && now >= sendAt.first()) {
                    sendAt.removeFirst()
                    for (st in SEARCH_TARGETS) {
                        val q = "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_IP:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n\r\n".toByteArray()
                        s.send(DatagramPacket(q, q.size, InetAddress.getByName(SSDP_IP), SSDP_PORT))
                    }
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try { s.receive(packet) } catch (_: SocketTimeoutException) { continue }
                val loc = locationOf(String(packet.data, 0, packet.length, Charsets.UTF_8)) ?: continue
                // A descrição tem de estar em quem respondeu.
                if (validLocation(packet.address.hostAddress.orEmpty(), loc) && seen.add(loc)) found(loc)
            }
        }
    }

    fun mimeFor(mime: String, accepted: Set<String>): String {
        if (accepted.isEmpty() || mime in accepted) return mime
        return SAME_MIME.firstOrNull { mime in it }?.firstOrNull { it in accepted } ?: mime
    }

    fun didl(item: DlnaItem): String {
        val srt = item.srtUrl?.let(::escape)
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:sec=\"http://www.sec.co.kr/\">" +
            "<item id=\"teldra\" parentID=\"0\" restricted=\"1\"><dc:title>${escape(item.title)}</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"http-get:*:${item.mime}:$FEATURES\">${escape(item.url)}</res>" +
            (if (srt != null) "<sec:CaptionInfoEx sec:type=\"srt\">$srt</sec:CaptionInfoEx><res protocolInfo=\"http-get:*:text/srt:*\">$srt</res>" else "") +
            "</item></DIDL-Lite>"
    }

    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, (s / 60) % 60, s % 60)
    }

    fun parseClock(t: String?): Long {
        val m = Regex("^(\\d+):(\\d{1,2}):(\\d{1,2})").find(t.orEmpty()) ?: return 0L
        val (h, min, s) = m.destructured
        return ((h.toLong() * 60 + min.toLong()) * 60 + s.toLong()) * 1000
    }

    /** WebVTT → SRT (o único formato de legenda que as TVs DLNA mostram). */
    fun vttToSrt(vtt: String): String {
        val time = Regex("(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})[.,](\\d{3})")
        val out = StringBuilder()
        var n = 0
        for (block in vtt.replace("\r\n", "\n").split(Regex("\n[ \t]*\n"))) {
            val lines = block.split('\n')
            val at = lines.indexOfFirst { it.contains("-->") }
            if (at < 0) continue
            val times = time.findAll(lines[at]).take(2).map { m ->
                "%02d:%s:%s,%s".format(java.util.Locale.ROOT, m.groupValues[1].toIntOrNull() ?: 0, m.groupValues[2], m.groupValues[3], m.groupValues[4])
            }.toList()
            val text = lines.drop(at + 1).joinToString("\n") { it.replace(Regex("</?(?![biuBIU]>)[^>]*>"), "") }.trim()
            if (times.size < 2 || text.isEmpty()) continue
            out.append(++n).append("\r\n").append(times[0]).append(" --> ").append(times[1]).append("\r\n")
                .append(text.replace("\n", "\r\n")).append("\r\n\r\n")
        }
        return out.toString()
    }

    internal fun field(xml: String, name: String) = tag(xml, name)
}

/**
 * HTTP simples por socket: o Android bloqueia o http sem cifra nas ligações normais, e as
 * TVs DLNA não têm outro. Assim não é preciso abrir essa regra para a app toda.
 */
internal object DlnaHttp {
    class Response(val code: Int, val body: String)

    private const val MAX = 1024 * 1024

    fun request(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), body: String? = null, timeoutMs: Int = 5000): Response {
        val u = URI(url)
        val port = if (u.port > 0) u.port else 80
        val path = (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
        val data = body?.toByteArray(Charsets.UTF_8)
        Socket().use { s ->
            s.connect(InetSocketAddress(u.host, port), timeoutMs)
            s.soTimeout = timeoutMs
            val head = buildString {
                append("$method $path HTTP/1.1\r\nHost: ${u.host}:$port\r\nConnection: close\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (data != null) append("Content-Length: ${data.size}\r\n")
                append("\r\n")
            }
            s.getOutputStream().run { write(head.toByteArray(Charsets.UTF_8) + (data ?: ByteArray(0))); flush() }
            val input = s.getInputStream().buffered()
            val status = line(input) ?: throw IOException("sem resposta")
            val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("resposta inválida")
            var length = -1
            var chunked = false
            while (true) {
                val l = line(input) ?: break
                if (l.isEmpty()) break
                val value = l.substringAfter(':', "").trim()
                when (l.substringBefore(':').lowercase()) {
                    "content-length" -> length = value.toIntOrNull() ?: -1
                    "transfer-encoding" -> chunked = value.contains("chunked", true)
                }
            }
            val out = ByteArrayOutputStream()
            if (chunked) {
                while (true) {
                    val size = line(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: break
                    if (size <= 0) break
                    copy(input, out, size)
                    line(input)
                }
            } else copy(input, out, length)
            return Response(code, out.toString("UTF-8"))
        }
    }

    /** Copia [count] bytes, ou até ao fim se for negativo. */
    private fun copy(input: InputStream, out: ByteArrayOutputStream, count: Int) {
        val buffer = ByteArray(8192)
        var left = if (count < 0) Int.MAX_VALUE else count
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size, left))
            if (n < 0) return
            out.write(buffer, 0, n)
            left -= n
            if (out.size() > MAX) throw IOException("resposta grande demais")
        }
    }

    private fun line(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) throw IOException("linha grande demais")
        }
    }
}

/** Os comandos de uma TV. Todos bloqueiam: chamar fora do fio do ecrã. */
class DlnaClient(val device: DlnaDevice) {
    private var accepted: Set<String>? = null

    private fun soap(url: String, type: String, action: String, args: List<Pair<String, String>>): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$type\">" +
            args.joinToString("") { (k, v) -> "<$k>${Dlna.escape(v)}</$k>" } + "</u:$action></s:Body></s:Envelope>"
        val r = DlnaHttp.request(url, "POST", mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$type#$action\""), body, 8000)
        if (r.code >= 400) throw DlnaError(
            Dlna.field(r.body, "errorCode")?.toIntOrNull() ?: r.code,
            Dlna.field(r.body, "errorDescription")?.takeIf { it.isNotBlank() } ?: "HTTP ${r.code}",
        )
        return r.body
    }

    private fun av(action: String, vararg args: Pair<String, String>) =
        soap(device.avTransport, device.avType, action, listOf("InstanceID" to "0") + args)

    private fun rc(action: String, vararg args: Pair<String, String>): String? {
        val url = device.rendering ?: return null
        return soap(url, device.renderingType ?: return null, action, listOf("InstanceID" to "0", "Channel" to "Master") + args)
    }

    /** Formatos que a TV diz aceitar (vazio = não disse). */
    fun acceptedMimes(): Set<String> = accepted ?: runCatching {
        Dlna.field(soap(device.connection!!, device.connectionType!!, "GetProtocolInfo", emptyList()), "Sink").orEmpty()
            .split(',').mapNotNull { it.split(':').getOrNull(2)?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }.toSet()
    }.getOrDefault(emptySet()).also { accepted = it }

    fun setUri(item: DlnaItem) { av("SetAVTransportURI", "CurrentURI" to item.url, "CurrentURIMetaData" to Dlna.didl(item)) }
    fun play() { av("Play", "Speed" to "1") }
    fun pause() { av("Pause") }
    fun stop() { av("Stop") }
    fun seek(ms: Long) { av("Seek", "Unit" to "REL_TIME", "Target" to Dlna.clock(ms)) }
    fun transport(): String = Dlna.field(av("GetTransportInfo"), "CurrentTransportState").orEmpty()

    /** Posição e duração, em milissegundos. */
    fun position(): Pair<Long, Long> = av("GetPositionInfo").let { Dlna.parseClock(Dlna.field(it, "RelTime")) to Dlna.parseClock(Dlna.field(it, "TrackDuration")) }

    /** Muda o volume (0 a 100) e devolve o novo; null se a TV não o deixar mudar. */
    fun changeVolume(delta: Int): Int? {
        val now = rc("GetVolume")?.let { Dlna.field(it, "CurrentVolume") }?.toIntOrNull() ?: return null
        val next = (now + delta).coerceIn(0, 100)
        rc("SetVolume", "DesiredVolume" to "$next")
        return next
    }
}
