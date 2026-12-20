package com.drdisagree.teledrive.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.io.encoding.Base64

/**
 * 20/12: o código de recuperação feito no Teldra do PC (cifra.js codificarCopia, com o código no
 * lugar da frase) abre no telemóvel, escrito com traços e minúsculas.
 */
class KeyCodesPcTest {

    private val codec = KeyBackupCodec(PassphraseKdf(), StreamCrypto())

    // Gerado com o PC: chave i*13+5, código 7KQ2M9XA4BCDEFGH0123JKMN.
    private val pcBlob = Base64.Default.decode(
        "VERLQgEABLrwl0bMAdMqXAjy5RjK9KgkawAADa7xjJxKCYu319MR/9DLhqeNMxXvbJWPOw6hrKilNBjJX+e8znLJhtuHviCRIFD2jgAI2uOSKda2fi34"
    )
    private val pcKey = ByteArray(32) { (it * 13 + 5).toByte() }

    @Test
    fun `pc recovery code opens on the phone`() {
        val typed = KeyCodes.normalize("7kq2-m9xa-4bcd-efgh-0123-jkmn")
        assertEquals("7KQ2M9XA4BCDEFGH0123JKMN", typed)
        assertArrayEquals(pcKey, codec.decode(pcBlob, typed.toCharArray()))
        assertNull(codec.decode(pcBlob, "7KQ2M9XA4BCDEFGH0123JKMP".toCharArray()))
    }

    @Test
    fun `codes use the same alphabet and grouping as the pc`() {
        val code = KeyCodes.newCode(KeyCodes.TRANSFER_LENGTH)
        assertEquals(8, code.length)
        assertEquals(code, KeyCodes.normalize(code))
        assertEquals(2, KeyCodes.display(code).split('-').size)
        assertEquals("ABCD0111", KeyCodes.normalize("ab-cd ol i1"))
    }
}
