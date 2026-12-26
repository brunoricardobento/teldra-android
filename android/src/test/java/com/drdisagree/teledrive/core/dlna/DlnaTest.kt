package com.drdisagree.teledrive.core.dlna

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uma TV Samsung falsa: descrição em /dmr e comandos UPnP. [locked]: quantas vezes recusa o Play (705). */
private class FakeTv(private val locked: Int = 0) : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val location = "http://127.0.0.1:${server.localPort}/dmr"
    val actions: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile var state = "STOPPED"
    @Volatile var position = "00:00:05"
    @Volatile private var refused = 0
    @Volatile var metadata = ""

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { break }
                s.use {
                    val input = it.getInputStream().bufferedReader(Charsets.UTF_8)
                    var length = 0
                    val first = input.readLine().orEmpty()
                    var action = ""
                    while (true) {
                        val l = input.readLine() ?: break
                        if (l.isEmpty()) break
                        if (l.startsWith("Content-Length:", true)) length = l.substringAfter(':').trim().toInt()
                        if (l.startsWith("SOAPACTION:", true)) action = l.substringAfter('#').trim('"', ' ')
                    }
                    // O corpo dos testes só tem ASCII: um carácter é um byte.
                    val body = CharArray(length).also { b -> var n = 0; while (n < length) { val r = input.read(b, n, length - n); if (r < 0) break; n += r } }.concatToString()
                    val (code, text) = if (first.startsWith("GET")) 200 to description(location) else answer(action, body)
                    val data = text.toByteArray()
                    it.getOutputStream().run {
                        write("HTTP/1.1 $code X\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray() + data); flush()
                    }
                }
            }
        }
    }

    private fun answer(action: String, body: String): Pair<Int, String> {
        if (!action.startsWith("Get")) actions += action
        return when (action) {
            "SetAVTransportURI" -> { metadata = body; state = "STOPPED"; 200 to "<ok/>" }
            "Play" -> if (refused < locked) { refused++; 500 to "<errorCode>705</errorCode><errorDescription>Transport is locked</errorDescription>" }
            else { state = "PLAYING"; 200 to "<ok/>" }
            "Pause" -> { state = "PAUSED_PLAYBACK"; 200 to "<ok/>" }
            "Stop" -> { state = "STOPPED"; 200 to "<ok/>" }
            "GetTransportInfo" -> 200 to "<CurrentTransportState>$state</CurrentTransportState>"
            "GetPositionInfo" -> 200 to "<TrackDuration>01:00:00</TrackDuration><RelTime>$position</RelTime>"
            "GetProtocolInfo" -> 200 to "<Sink>http-get:*:video/mp4:*,http-get:*:video/x-mkv:*</Sink>"
            else -> 200 to "<ok/>"
        }
    }

    override fun close() = server.close()
}

private fun description(location: String, udn: String = "uuid:tv-1", name: String = "[TV] Samsung Q7 &amp; Co") = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>$name</friendlyName><UDN>$udn</UDN><serviceList>
<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service>
<service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><controlURL>/cm</controlURL></service>
<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/av</controlURL></service>
</serviceList></device></root><!-- $location -->"""

class DlnaTest {
    private val item = DlnaItem("http://127.0.0.1:1/v.mp4", "video/mp4", "Filme", "http://127.0.0.1:1/l.srt")

    private fun play(tv: FakeTv, startMs: Long = 0, giveUpMs: Long = 20_000, checkTvMs: Long = 60_000, test: suspend (DlnaPlayer) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val player = DlnaPlayer(DlnaClient(Dlna.describe(tv.location)!!), scope, pollMs = 30, retryMs = 60, checkTvMs = checkTvMs, giveUpMs = giveUpMs)
            runBlocking { player.load(item, startMs); withTimeout(15_000) { test(player) } }
        } finally { scope.cancel() }
    }

    @Test fun `le a descricao da TV`() {
        val d = Dlna.parseDevice(description("x"), "http://192.168.1.193:9197/dmr")!!
        assertEquals("[TV] Samsung Q7 & Co", d.name)
        assertEquals("uuid:tv-1", d.udn)
        assertEquals("http://192.168.1.193:9197/av", d.avTransport)
        assertEquals("http://192.168.1.193:9197/rc", d.rendering)
    }

    @Test fun `um aparelho sem AVTransport ou com comandos noutro endereco nao serve`() {
        assertNull(Dlna.parseDevice("<root><device><friendlyName>NAS</friendlyName></device></root>", "http://192.168.1.2/d.xml"))
        assertNull(Dlna.parseDevice(description("x").replace("/av<", "http://10.0.0.9/av<"), "http://192.168.1.193:9197/dmr"))
    }

    @Test fun `so aceita IPv4 de redes privadas`() {
        for (ok in listOf("192.168.1.193", "10.0.0.5", "172.16.0.1", "172.31.255.1")) assertTrue(ok, Dlna.isPrivateIpv4(ok))
        for (no in listOf("8.8.8.8", "172.32.0.1", "127.0.0.1", "192.168.1", "192.168.1.256", "192.168.01.5", "192.168.1.5:80", "tv.local", "", "::1")) assertFalse(no, Dlna.isPrivateIpv4(no))
    }

    @Test fun `o endereco completo tem de ser http e do mesmo IP`() {
        assertTrue(Dlna.validLocation("192.168.1.5", "http://192.168.1.5:1234/desc.xml"))
        for (no in listOf("http://192.168.1.6/desc.xml", "https://192.168.1.5/d", "http://192.168.1.5@8.8.8.8/", "file:///x", "")) assertFalse(no, Dlna.validLocation("192.168.1.5", no))
    }

    @Test fun `TV sem resposta da erro`() {
        val port = ServerSocket(0).use { it.localPort }
        assertThrows(IOException::class.java) { Dlna.describe("http://127.0.0.1:$port/dmr", 500) }
    }

    @Test fun `a mesma TV nunca aparece duas vezes e continua guardada`() {
        val d = Dlna.parseDevice(description("x"), "http://192.168.1.193:9197/dmr")!!
        val list = DlnaCast.merge(DlnaCast.merge(emptyList(), DlnaEntry(d, saved = true, online = null)), DlnaEntry(d.copy(ip = "192.168.1.50"), saved = false, online = true))
        assertEquals(1, list.size)
        assertTrue(list[0].saved)
        assertEquals("192.168.1.50", list[0].device.ip)
        assertEquals(2, DlnaCast.merge(list, DlnaEntry(d.copy(udn = "uuid:tv-2"), saved = false, online = true)).size)
    }

    @Test fun `resposta da procura`() {
        assertEquals("http://192.168.1.193:9197/dmr", Dlna.locationOf("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.193:9197/dmr\r\nST: x\r\n\r\n"))
        assertNull(Dlna.locationOf("HTTP/1.1 200 OK\r\n\r\n"))
    }

    @Test fun `o mkv vai com o nome que a TV conhece`() {
        assertEquals("video/x-mkv", Dlna.mimeFor("video/x-matroska", setOf("video/mp4", "video/x-mkv")))
        assertEquals("video/x-matroska", Dlna.mimeFor("video/x-matroska", emptySet()))
    }

    @Test fun `legenda WebVTT passa a SRT`() {
        assertEquals(
            "1\r\n00:00:01,500 --> 00:00:03,000\r\nOlá <i>tu</i>\r\n\r\n2\r\n01:00:00,000 --> 01:00:02,000\r\nFim\r\n\r\n",
            Dlna.vttToSrt("WEBVTT\n\n00:01.500 --> 00:03.000 line:88%\n<c.x>Olá</c> <i>tu</i>\n\n01:00:00.000 --> 01:00:02.000\nFim\n"),
        )
    }

    @Test fun `tempos`() {
        assertEquals("01:02:03", Dlna.clock(3_723_900))
        assertEquals(3_723_000L, Dlna.parseClock("1:02:03.500"))
        assertEquals(0L, Dlna.parseClock("NOT_IMPLEMENTED"))
    }

    @Test fun `insiste no Play ate a TV ser autorizada e so depois salta`() = FakeTv(locked = 3).use { tv ->
        play(tv, startMs = 600_000) { p ->
            p.status.first { it.state == DlnaState.PLAYING }
            while ("Seek" !in tv.actions) kotlinx.coroutines.delay(20)
            assertEquals(4, tv.actions.count { it == "Play" })
            assertTrue(tv.actions.indexOf("Seek") > tv.actions.lastIndexOf("Play"))
            assertTrue(tv.metadata.contains("CaptionInfoEx"))
        }
    }

    @Test fun `TV por autorizar avisa e acaba por desistir`() = FakeTv(locked = Int.MAX_VALUE).use { tv ->
        play(tv, giveUpMs = 800, checkTvMs = 200) { p ->
            assertEquals(DlnaState.LOADING, p.status.first { it.checkTv }.state)
            val last = p.status.first { it.state == DlnaState.FAILED }
            assertTrue(last.checkTv)
            assertNull(last.error)
        }
    }

    @Test fun `fim do video, pausa e parar`() = FakeTv().use { tv ->
        play(tv) { p ->
            p.status.first { it.state == DlnaState.PLAYING && it.positionMs == 5000L && it.durationMs == 3_600_000L }
            p.togglePlay()
            p.status.first { it.state == DlnaState.PAUSED }
            tv.state = "STOPPED"
            assertNotNull(p.status.first { it.state == DlnaState.ENDED })
            val before = tv.actions.count { it == "Stop" }
            p.stop()
            while (tv.actions.count { it == "Stop" } == before) kotlinx.coroutines.delay(20)
        }
    }
}
