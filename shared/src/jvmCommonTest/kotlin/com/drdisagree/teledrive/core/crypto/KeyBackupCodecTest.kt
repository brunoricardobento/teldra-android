package com.drdisagree.teledrive.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyBackupCodecTest {

    private val codec = KeyBackupCodec(PassphraseKdf(), StreamCrypto())
    private val contentKey = ByteArray(32) { (it * 3).toByte() }

    @Test
    fun `round trip with correct passphrase`() {
        val blob = codec.encode(contentKey, "correct horse".toCharArray(), hint = null)
        assertArrayEquals(contentKey, codec.decode(blob, "correct horse".toCharArray()))
    }

    @Test
    fun `wrong passphrase returns null`() {
        val blob = codec.encode(contentKey, "correct horse".toCharArray(), hint = null)
        assertNull(codec.decode(blob, "wrong".toCharArray()))
    }

    @Test
    fun `hint is readable without passphrase`() {
        val blob = codec.encode(contentKey, "pw".toCharArray(), hint = "favorite color")
        assertEquals("favorite color", codec.readInfo(blob)?.hint)
    }

    @Test
    fun `missing hint reads as null`() {
        val blob = codec.encode(contentKey, "pw".toCharArray(), hint = null)
        assertNull(codec.readInfo(blob)?.hint)
    }

    @Test
    fun `decode with hint still works`() {
        val blob = codec.encode(contentKey, "pw".toCharArray(), hint = "some hint")
        assertArrayEquals(contentKey, codec.decode(blob, "pw".toCharArray()))
    }

    @Test
    fun `garbage blob returns null`() {
        assertNull(codec.decode(ByteArray(64) { 1 }, "pw".toCharArray()))
    }

    /** Cópia TDKB v2 como o TeleDrive 1.8 a grava (KeyBackupCodec do Mahmud0808). */
    private fun v2(scope: Int, phrase: String, hint: String, iterations: Int = 600_000): ByteArray {
        val kdf = PassphraseKdf()
        val salt = kdf.newSalt()
        val sealed = StreamCrypto().encryptBytes(kdf.deriveKey(phrase.toCharArray(), salt, iterations), contentKey)
        val h = hint.toByteArray()
        return java.nio.ByteBuffer.allocate(4 + 2 + 4 + 16 + 2 + h.size + sealed.size)
            .put(byteArrayOf(0x54, 0x44, 0x4B, 0x42)).put(2).put(scope.toByte())
            .putInt(iterations).put(salt).putShort(h.size.toShort()).put(h).put(sealed).array()
    }

    @Test
    fun `reads TeleDrive 1_8 drive key backup (v2, scope 1)`() {
        val blob = v2(1, "frase", "dica")
        assertArrayEquals(contentKey, codec.decode(blob, "frase".toCharArray()))
        assertEquals("dica", codec.readInfo(blob)?.hint)
        assertTrue(codec.isDriveKey(blob))
        assertTrue(codec.readInfo(blob)!!.driveKey)
    }

    @Test
    fun `reads TeleDrive 1_8 shared key backup (v2, scope 0)`() {
        val blob = v2(0, "frase", "")
        assertArrayEquals(contentKey, codec.decode(blob, "frase".toCharArray()))
        assertFalse(codec.isDriveKey(blob))
        assertNull(codec.readInfo(blob)?.hint)
    }

    @Test
    fun `still writes version 1`() {
        val blob = codec.encode(contentKey, "pw".toCharArray(), hint = null)
        assertEquals(1.toByte(), blob[4])
        assertFalse(codec.isDriveKey(blob))
    }

    @Test
    fun `unknown version or scope is refused`() {
        val bad = v2(1, "frase", "").also { it[5] = 7 }
        assertNull(codec.decode(bad, "frase".toCharArray()))
        val v3 = v2(0, "frase", "").also { it[4] = 3 }
        assertNull(codec.decode(v3, "frase".toCharArray()))
    }
}
