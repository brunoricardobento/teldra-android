package com.drdisagree.teledrive.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import kotlin.io.encoding.Base64

/**
 * 20/12: pedir a chave a outro aparelho. O mesmo vetor está no PC (tests/recuperacao-chave.test.js):
 * a resposta abaixo foi selada pelo Teldra do PC para a chave privada 0x1f…1f.
 */
class KeyRequestPcTest {

    private val priv = ByteArray(32) { 0x1f }
    private val pub = "BGv4XV/oRZixDKYZnsCczX013NcZX90dx3N6DGcAbvJRuVLyXuwd7tH8oZGDiZBGY1fTFK37fpdguNmvyPOala0="
    private val pcReply = "#teldra-keyreply 123 ok\n" +
        "BIHu/mP/8KkGRfsJFnT/QU3xNKlWgYU08QHv7DldHCxqJowDYiJW0tqj8GveIB01JBTdDm1HACaLeNCkZEFeRfFl/moK/0oSe/BkkiGCwYimDUgTi+1HucUztVkcesm0YsXk4JVRyZltRRQDGrbzn89mdrFMTK8ie8XeP6kBvPtdSUBacob1pod55miArweYy/Z1WNtza63V8CZ0Y73/0tBaU7CAhcgsksEC6rOL7RSvKjgGBF7omBL1fdxQV2CUCH7HL13eQgWIgSaL7216PpFnbvZtOgkUzLrf3jjO4HAX+Ig+nnp2VuniFAzVURkI9A=="

    @Test
    fun `reply sealed on the pc opens on the phone`() {
        assertEquals("7087", KeyRequest.confirmationCode(Base64.Default.decode(pub)))
        val reply = KeyRequest.parseReply(pcReply)
        assertNotNull(reply)
        assertEquals(123L, reply!!.requestId)
        assertTrue(reply.accepted)
        val keys = KeyRequest.open(KeyRequest.privateFromScalar(priv), reply.blob!!)
        assertEquals(listOf("teldra", "teledrive"), keys.map { it.scope })
        assertArrayEquals(ByteArray(32) { 7 }, keys[0].key)
        assertArrayEquals(ByteArray(32) { 9 }, keys[1].key)
    }

    @Test
    fun `request and reply round trip, only the requester opens it`() {
        val pair = KeyRequest.newKeyPair()
        val raw = KeyRequest.encodePublic(pair.public as ECPublicKey)
        assertEquals(65, raw.size)
        val text = KeyRequest.requestText(1_800_000_000_000, raw)
        assertTrue(text.startsWith("#teldra-keyrequest android 1800000000000\n"))
        val req = KeyRequest.parseRequest(text)!!
        assertEquals("android", req.device)
        assertArrayEquals(raw, req.publicKey)
        val key = ByteArray(32) { (it * 3).toByte() }
        val sealed = KeyRequest.seal(req.publicKey, listOf(KeyRequest.GivenKey(KeyCodes.SCOPE_TELDRA, key)))
        val parsed = KeyRequest.parseReply(KeyRequest.replyText(55, sealed))!!
        assertArrayEquals(key, KeyRequest.open(pair.private as ECPrivateKey, parsed.blob!!).single().key)
        val other = KeyRequest.newKeyPair()
        assertTrue(runCatching { KeyRequest.open(other.private as ECPrivateKey, parsed.blob!!) }.isFailure)
        val no = KeyRequest.parseReply(KeyRequest.replyText(55, null))!!
        assertFalse(no.accepted)
        assertNull(KeyRequest.parseRequest("#teldra-keyrequest pc 1\nAAAA"))
    }

    /** O PC responde com o número do Telegram; o TDLib guarda-o × 2^20 (bug de 20/12: o Aceitar no PC não chegava). */
    @Test
    fun replyUsesTelegramMessageNumber() {
        val tdlibId = 4321L shl 20
        assertEquals(4321L, KeyRequest.serverMessageId(tdlibId))
        val pcReply = KeyRequest.parseReply("#teldra-keyreply 4321 no")!!
        assertEquals(KeyRequest.serverMessageId(tdlibId), pcReply.requestId)
    }
}
